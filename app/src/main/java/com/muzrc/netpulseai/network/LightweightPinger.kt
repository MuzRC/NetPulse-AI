package com.muzrc.netpulseai.network

import android.content.Context
import androidx.annotation.StringRes
import com.muzrc.netpulseai.R
import com.muzrc.netpulseai.data.DnsPreset
import com.muzrc.netpulseai.data.DnsPresets
import com.muzrc.netpulseai.data.PingProtocol
import com.muzrc.netpulseai.util.LocaleManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

data class PingResult(
    val targetIp: String,
    val success: Boolean,
    val latencyMs: Int,
    val bytesSent: Long,
    val bytesReceived: Long,
    val errorMessage: String? = null
) {
    val totalBytes: Long get() = bytesSent + bytesReceived
}

data class DnsBenchmarkResult(
    val preset: DnsPreset,
    val latencyMs: Int,
    val reachable: Boolean
)

/**
 * Ultra-Lightweight Ping Engine (Pure Kotlin / java.net):
 * - UDP Zero-Payload/Minimal DNS Root Query (17-byte payload to port 53)
 * - Lightweight TCP SYN Handshake to port 53
 * - Supports 5-IP Auto Multi-DNS Failover (1.2s fast timeout) & One-Tap Benchmark
 */
class LightweightPinger(private val context: Context? = null) {

    companion object {
        private const val DNS_PORT = 53
        private const val DEFAULT_TIMEOUT_MS = 1200
        private const val TCP_FALLBACK_TIMEOUT_MS = 1000
        private const val BENCHMARK_TIMEOUT_MS = 1200
        private const val UDP_IP_HEADER_BYTES = 28L
        private const val TCP_HANDSHAKE_ESTIMATE_BYTES = 120L

        /**
         * Minimal RFC 1035 DNS Root Query packet (17 bytes):
         * Most DNS resolvers reply promptly for accurate RTT measurement
         * while keeping total traffic under ~90 bytes per ping.
         */
        private fun buildMinimalDnsQuery(txId: Int): ByteArray {
            return byteArrayOf(
                ((txId shr 8) and 0xFF).toByte(),
                (txId and 0xFF).toByte(),
                0x01, 0x00, // Standard query, Recursion Desired
                0x00, 0x01, // QDCOUNT = 1
                0x00, 0x00, // ANCOUNT = 0
                0x00, 0x00, // NSCOUNT = 0
                0x00, 0x00, // ARCOUNT = 0
                0x00,       // QNAME = root "."
                0x00, 0x02, // QTYPE = NS
                0x00, 0x01  // QCLASS = IN
            )
        }
    }

    private fun locString(@StringRes resId: Int, fallback: String): String {
        return context?.let { LocaleManager.localizedContext(it).getString(resId) } ?: fallback
    }

    suspend fun pingWithFailover(
        targetIps: List<String>,
        protocol: PingProtocol,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS
    ): PingResult = withContext(Dispatchers.IO) {
        val candidates = if (targetIps.isNotEmpty()) targetIps else DnsPresets.autoFailoverTargets
        var lastResult: PingResult? = null
        var totalSent = 0L
        var totalRecv = 0L

        for (ip in candidates) {
            val result = pingSingle(ip, protocol, timeoutMs)
            totalSent += result.bytesSent
            totalRecv += result.bytesReceived
            if (result.success) {
                return@withContext result.copy(
                    bytesSent = totalSent,
                    bytesReceived = totalRecv
                )
            }
            lastResult = result
        }

        return@withContext (lastResult ?: PingResult(
            targetIp = candidates.first(),
            success = false,
            latencyMs = -1,
            bytesSent = totalSent,
            bytesReceived = totalRecv,
            errorMessage = locString(R.string.err_ping_all_timeout, "All target servers timed out.")
        )).copy(
            bytesSent = totalSent,
            bytesReceived = totalRecv
        )
    }

    suspend fun pingSingle(
        ip: String,
        protocol: PingProtocol,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS
    ): PingResult = withContext(Dispatchers.IO) {
        when (protocol) {
            PingProtocol.UDP_LIGHTWEIGHT -> {
                val udpResult = pingUdpDns(ip, timeoutMs)
                if (udpResult.success) {
                    udpResult
                } else {
                    // Fast TCP fallback if local ISP/router filters UDP root queries
                    val tcpFallback = pingTcpPort53(ip, minOf(timeoutMs, TCP_FALLBACK_TIMEOUT_MS))
                    if (tcpFallback.success) {
                        tcpFallback.copy(
                            bytesSent = udpResult.bytesSent + tcpFallback.bytesSent,
                            bytesReceived = udpResult.bytesReceived + tcpFallback.bytesReceived
                        )
                    } else {
                        udpResult
                    }
                }
            }
            PingProtocol.TCP_SYN -> pingTcpPort53(ip, timeoutMs)
        }
    }

    /**
     * Concurrent One-Tap DNS Benchmark across all curated DNS presets.
     * Sorts results with lowest latency (fastest) at the top.
     */
    suspend fun benchmarkAllDns(
        protocol: PingProtocol,
        timeoutMs: Int = BENCHMARK_TIMEOUT_MS
    ): List<DnsBenchmarkResult> = coroutineScope {
        val jobs = DnsPresets.allPresets.map { preset ->
            async(Dispatchers.IO) {
                val first = pingSingle(preset.primaryIp, protocol, timeoutMs)
                if (first.success) {
                    DnsBenchmarkResult(
                        preset = preset,
                        latencyMs = first.latencyMs,
                        reachable = true
                    )
                } else {
                    val second = pingSingle(preset.secondaryIp, protocol, timeoutMs)
                    DnsBenchmarkResult(
                        preset = preset,
                        latencyMs = if (second.success) second.latencyMs else Int.MAX_VALUE,
                        reachable = second.success
                    )
                }
            }
        }
        jobs.awaitAll().sortedWith(
            compareByDescending<DnsBenchmarkResult> { it.reachable }
                .thenBy { it.latencyMs }
        )
    }

    private fun pingUdpDns(ip: String, timeoutMs: Int): PingResult {
        val txId = ((System.nanoTime() xor ip.hashCode().toLong()) and 0xFFFFL).toInt()
        val payload = buildMinimalDnsQuery(txId)
        val sentBytes = payload.size.toLong() + UDP_IP_HEADER_BYTES

        return try {
            DatagramSocket().use { socket ->
                socket.soTimeout = timeoutMs
                val address = InetAddress.getByName(ip)
                val sendPacket = DatagramPacket(payload, payload.size, address, DNS_PORT)
                val recvBuf = ByteArray(512)
                val recvPacket = DatagramPacket(recvBuf, recvBuf.size)

                val startNs = System.nanoTime()
                socket.send(sendPacket)
                socket.receive(recvPacket)
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)

                val recvBytes = recvPacket.length.toLong() + UDP_IP_HEADER_BYTES
                PingResult(
                    targetIp = ip,
                    success = true,
                    latencyMs = elapsedMs,
                    bytesSent = sentBytes,
                    bytesReceived = recvBytes
                )
            }
        } catch (e: Exception) {
            PingResult(
                targetIp = ip,
                success = false,
                latencyMs = -1,
                bytesSent = sentBytes,
                bytesReceived = 0L,
                errorMessage = e.message ?: locString(R.string.err_ping_udp_timeout, "UDP Timeout")
            )
        }
    }

    private fun pingTcpPort53(ip: String, timeoutMs: Int): PingResult {
        return try {
            Socket().use { socket ->
                socket.setSoLinger(true, 0)
                val startNs = System.nanoTime()
                socket.connect(InetSocketAddress(ip, DNS_PORT), timeoutMs)
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)

                PingResult(
                    targetIp = ip,
                    success = true,
                    latencyMs = elapsedMs,
                    bytesSent = TCP_HANDSHAKE_ESTIMATE_BYTES / 2,
                    bytesReceived = TCP_HANDSHAKE_ESTIMATE_BYTES / 2
                )
            }
        } catch (e: Exception) {
            PingResult(
                targetIp = ip,
                success = false,
                latencyMs = -1,
                bytesSent = 60L,
                bytesReceived = 0L,
                errorMessage = e.message ?: locString(R.string.err_ping_tcp_timeout, "TCP Timeout")
            )
        }
    }
}
