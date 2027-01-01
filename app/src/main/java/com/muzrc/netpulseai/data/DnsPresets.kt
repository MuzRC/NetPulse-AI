package com.muzrc.netpulseai.data

import android.content.Context
import androidx.annotation.StringRes
import com.muzrc.netpulseai.R
import com.muzrc.netpulseai.util.LocaleManager

enum class DnsCategory(
    val label: String,
    @StringRes val labelRes: Int
) {
    PRIMARY_MYSG("Primary MY / SG (Lowest Ping)", R.string.dns_cat_primary_mysg),
    BACKUP_ROUTES("Backup Routes (Telco Alternatives)", R.string.dns_cat_backup)
}

data class DnsPreset(
    val id: String,
    val name: String,
    val primaryIp: String,
    val secondaryIp: String,
    val category: DnsCategory,
    val description: String,
    @StringRes val descriptionRes: Int,
    val dotHostname: String? = null
)

object DnsPresets {
    const val AUTO_FAILOVER_ID = "auto_failover"
    const val CUSTOM_DNS_ID = "custom_ip"
    const val MAX_AUTO_TRY_SERVERS = 3
    const val MAX_DOT_AUTO_TRY_HOSTS = 3

    val allPresets: List<DnsPreset> = listOf(
        // 1. Primary MY / SG (Lowest Ping)
        DnsPreset(
            id = "cloudflare",
            name = "Cloudflare",
            primaryIp = "1.1.1.1",
            secondaryIp = "1.0.0.1",
            category = DnsCategory.PRIMARY_MYSG,
            description = "Fastest Anycast ping node in KL & Singapore to minimize lag.",
            descriptionRes = R.string.dns_desc_cloudflare,
            dotHostname = "one.one.one.one"
        ),
        DnsPreset(
            id = "google",
            name = "Google Public DNS",
            primaryIp = "8.8.8.8",
            secondaryIp = "8.8.4.4",
            category = DnsCategory.PRIMARY_MYSG,
            description = "Most stable and consistent global benchmark ping server.",
            descriptionRes = R.string.dns_desc_google,
            dotHostname = "dns.google"
        ),
        DnsPreset(
            id = "quad9",
            name = "Quad9",
            primaryIp = "9.9.9.9",
            secondaryIp = "149.112.112.112",
            category = DnsCategory.PRIMARY_MYSG,
            description = "Stable Singapore Anycast route for reliable keep-alive pings.",
            descriptionRes = R.string.dns_desc_quad9,
            dotHostname = "dns.quad9.net"
        ),
        DnsPreset(
            id = "opendns",
            name = "OpenDNS Cisco",
            primaryIp = "208.67.222.222",
            secondaryIp = "208.67.220.220",
            category = DnsCategory.PRIMARY_MYSG,
            description = "Reliable Cisco Anycast route in Singapore during congestion.",
            descriptionRes = R.string.dns_desc_opendns,
            dotHostname = null
        ),
        DnsPreset(
            id = "nextdns",
            name = "NextDNS",
            primaryIp = "45.90.28.0",
            secondaryIp = "45.90.30.0",
            category = DnsCategory.PRIMARY_MYSG,
            description = "Lightweight resolver with responsive Southeast Asia ping nodes.",
            descriptionRes = R.string.dns_desc_nextdns,
            dotHostname = "dns.nextdns.io"
        ),

        // 2. Backup Routes (Telco Alternatives)
        DnsPreset(
            id = "adguard",
            name = "AdGuard DNS",
            primaryIp = "94.140.14.14",
            secondaryIp = "94.140.15.15",
            category = DnsCategory.BACKUP_ROUTES,
            description = "Alternative Singapore route for ping & keep-alive (no ad-blocking).",
            descriptionRes = R.string.dns_desc_adguard,
            dotHostname = "unfiltered.adguard-dns.com"
        ),
        DnsPreset(
            id = "controld",
            name = "Control D",
            primaryIp = "76.76.2.0",
            secondaryIp = "76.76.10.0",
            category = DnsCategory.BACKUP_ROUTES,
            description = "Modern Asia Pacific Anycast route as a telco alternative.",
            descriptionRes = R.string.dns_desc_controld,
            dotHostname = "p0.freedns.controld.com"
        ),
        DnsPreset(
            id = "gcore",
            name = "Gcore DNS",
            primaryIp = "95.85.95.85",
            secondaryIp = "2.56.220.2",
            category = DnsCategory.BACKUP_ROUTES,
            description = "Low-latency Asia Pacific edge route for peak hours.",
            descriptionRes = R.string.dns_desc_gcore,
            dotHostname = null
        ),
        DnsPreset(
            id = "cleanbrowsing",
            name = "CleanBrowsing",
            primaryIp = "185.228.168.9",
            secondaryIp = "185.228.169.9",
            category = DnsCategory.BACKUP_ROUTES,
            description = "Stable global Anycast fallback route when primary paths stall.",
            descriptionRes = R.string.dns_desc_cleanbrowsing,
            dotHostname = "security-filter-dns.cleanbrowsing.org"
        )
    )

    // Lean 3-server MY/SG Anycast failover: Cloudflare, Google, Cloudflare Security (1.1.1.2)
    val autoFailoverTargets: List<String> = listOf(
        "1.1.1.1",
        "8.8.8.8",
        "1.1.1.2"
    )

    // Lean 3-host DoT (port 853) failover matching autoFailoverTargets
    val dotFailoverHosts: List<String> = listOf(
        "one.one.one.one",
        "dns.google",
        "security.cloudflare-dns.com"
    )

    private val ipv4Regex = Regex(
        "^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$"
    )

    // RFC-safe DNS hostname check (rejects schemes, spaces, and raw IPv4 literals)
    private val dotHostnameRegex = Regex(
        "^(?=.{4,253}$)([a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\\.)+[a-zA-Z]{2,63}$"
    )

    fun findById(id: String): DnsPreset? = allPresets.firstOrNull { it.id == id }

    fun findByIp(ip: String): DnsPreset? {
        val trimmed = ip.trim()
        return allPresets.firstOrNull { it.primaryIp == trimmed || it.secondaryIp == trimmed }
    }

    fun resolveDotHostForIp(ip: String): String? {
        val trimmed = ip.trim()
        if (trimmed == "1.1.1.2" || trimmed == "1.0.0.2") {
            return "security.cloudflare-dns.com"
        }
        return findByIp(trimmed)?.dotHostname
    }

    fun displayNameFor(selectedId: String, customIp: String): String {
        return when (selectedId) {
            AUTO_FAILOVER_ID -> "Auto Multi-DNS Failover"
            CUSTOM_DNS_ID -> "Custom ($customIp)"
            else -> findById(selectedId)?.name ?: "Auto Multi-DNS Failover"
        }
    }

    fun displayNameFor(context: Context, selectedId: String, customIp: String): String {
        val loc = LocaleManager.localizedContext(context)
        return when (selectedId) {
            AUTO_FAILOVER_ID -> loc.getString(R.string.dns_auto_failover)
            CUSTOM_DNS_ID -> loc.getString(R.string.dns_custom_format, customIp)
            else -> findById(selectedId)?.name ?: loc.getString(R.string.dns_auto_failover)
        }
    }

    fun resolveTargetIps(selectedId: String, customIp: String): List<String> {
        return when (selectedId) {
            AUTO_FAILOVER_ID -> autoFailoverTargets
            CUSTOM_DNS_ID -> {
                val trimmed = customIp.trim()
                if (isValidIpv4(trimmed)) listOf(trimmed, "1.1.1.1") else autoFailoverTargets
            }
            else -> {
                val preset = findById(selectedId)
                if (preset != null) listOf(preset.primaryIp, preset.secondaryIp)
                else autoFailoverTargets
            }
        }
    }

    fun resolveDotHostname(selectedId: String, customDotHostname: String): String? {
        val cleanCustom = customDotHostname.trim().lowercase()
        val hasValidCustom = isValidDotHostname(cleanCustom)
        return when (selectedId) {
            CUSTOM_DNS_ID -> if (hasValidCustom) cleanCustom else null
            "nextdns" -> {
                if (hasValidCustom && cleanCustom.endsWith(".dns.nextdns.io")) cleanCustom
                else "dns.nextdns.io"
            }
            else -> findById(selectedId)?.dotHostname
        }
    }

    /**
     * Ordered list of candidate DoT (port 853) hostnames for Private DNS switching.
     * Capped to MAX_DOT_AUTO_TRY_HOSTS (3) to avoid prolonged probing delays.
     */
    fun resolveDotCandidates(
        selectedId: String,
        customDotHostname: String,
        preferredIp: String? = null
    ): List<String> {
        val ordered = LinkedHashSet<String>()
        val cleanCustom = customDotHostname.trim().lowercase()
        val hasValidCustom = isValidDotHostname(cleanCustom)

        when (selectedId) {
            CUSTOM_DNS_ID -> {
                if (hasValidCustom) ordered.add(cleanCustom)
            }
            AUTO_FAILOVER_ID -> {
                preferredIp?.let { resolveDotHostForIp(it) }?.let { ordered.add(it) }
            }
            else -> {
                resolveDotHostname(selectedId, cleanCustom)?.let { ordered.add(it) }
                preferredIp?.let { resolveDotHostForIp(it) }?.let { ordered.add(it) }
            }
        }

        ordered.addAll(dotFailoverHosts)
        return ordered.take(MAX_DOT_AUTO_TRY_HOSTS)
    }

    fun isValidIpv4(ip: String): Boolean = ipv4Regex.matches(ip.trim())

    fun isValidDotHostname(hostname: String): Boolean {
        val trimmed = hostname.trim().lowercase()
        if (trimmed.isEmpty() || isValidIpv4(trimmed)) return false
        return dotHostnameRegex.matches(trimmed)
    }
}
