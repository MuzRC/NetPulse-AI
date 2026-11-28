package com.muzrc.netpulseai.network

import com.muzrc.netpulseai.data.DnsPreset
import com.muzrc.netpulseai.data.DnsPresets
import com.muzrc.netpulseai.data.PingProtocol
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
 * Enjin Ping Ultra-Ringan (Pure Kotlin / java.net):
 * - UDP Zero-Payload/Minimal DNS Root Query (17 bait payload ke port 53)
 * - TCP SYN Handshake ringan ke port 53
 * - Sokongan Auto Multi-DNS Failover & Ujian Semua DNS sekali tekan
 */
class LightweightPinger {

    companion object {
        private const val DNS_PORT = 53
        private const val DEFAULT_TIMEOUT_MS = 1600
        private const val UDP_IP_HEADER_BYTES = 28L
        private const val TCP_HANDSHAKE_ESTIMATE_BYTES = 120L

        /**
         * Paket DNS Root Query minimum (17 bait sah mengikut RFC 1035):
         * Hampir semua pelayan DNS membalas segera supaya RTT sebenar dapat diukur tepat
         * sambil mengekalkan saiz trafik keseluruhan bawah ~90 bait setiap ping.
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
            errorMessage = "Semua pelayan sasaran timeout."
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
                    // Sandaran TCP jika ISP/Router tempatan menapis UDP root query
                    val tcpFallback = pingTcpPort53(ip, timeoutMs)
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
     * Ujian Penanda Aras Serentak (One-Tap DNS Benchmark) ke semua 15 pelayan DNS.
     * Menyusun keputusan daripada latency paling rendah (terpantas) di bahagian atas.
     */
    suspend fun benchmarkAllDns(
        protocol: PingProtocol,
        timeoutMs: Int = 1500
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
                errorMessage = e.message ?: "UDP Timeout"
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
                errorMessage = e.message ?: "TCP Timeout"
            )
        }
    }
}
