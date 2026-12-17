package com.muzrc.netpulseai.data

import android.content.Context
import androidx.annotation.StringRes
import com.muzrc.netpulseai.R
import com.muzrc.netpulseai.util.LocaleManager

enum class DnsCategory(
    val label: String,
    @StringRes val labelRes: Int
) {
    SPEED("Speed & Low Latency", R.string.dns_cat_speed),
    PRIVACY_SECURITY("Privacy & Ad/Malware Blocking", R.string.dns_cat_privacy),
    STABILITY("Stability & Backup Routes", R.string.dns_cat_stability)
}

data class DnsPreset(
    val id: String,
    val name: String,
    val primaryIp: String,
    val secondaryIp: String,
    val category: DnsCategory,
    val description: String,
    @StringRes val descriptionRes: Int
)

object DnsPresets {
    const val AUTO_FAILOVER_ID = "auto_failover"
    const val CUSTOM_DNS_ID = "custom_ip"

    val allPresets: List<DnsPreset> = listOf(
        // 1. Speed & Low Latency (Nearby MY/SG Nodes)
        DnsPreset(
            id = "cloudflare",
            name = "Cloudflare",
            primaryIp = "1.1.1.1",
            secondaryIp = "1.0.0.1",
            category = DnsCategory.SPEED,
            description = "Fastest Anycast nodes in KL & Singapore to minimize lag.",
            descriptionRes = R.string.dns_desc_cloudflare
        ),
        DnsPreset(
            id = "google",
            name = "Google Public DNS",
            primaryIp = "8.8.8.8",
            secondaryIp = "8.8.4.4",
            category = DnsCategory.SPEED,
            description = "Most stable and consistent global benchmark server.",
            descriptionRes = R.string.dns_desc_google
        ),
        DnsPreset(
            id = "nextdns",
            name = "NextDNS",
            primaryIp = "45.90.28.0",
            secondaryIp = "45.90.30.0",
            category = DnsCategory.SPEED,
            description = "Modern lightweight resolver with responsive Southeast Asia nodes.",
            descriptionRes = R.string.dns_desc_nextdns
        ),
        DnsPreset(
            id = "gcore",
            name = "Gcore DNS",
            primaryIp = "95.85.95.85",
            secondaryIp = "2.56.220.2",
            category = DnsCategory.SPEED,
            description = "Low-latency Asia Pacific edge network for peak hours.",
            descriptionRes = R.string.dns_desc_gcore
        ),
        DnsPreset(
            id = "mullvad",
            name = "Mullvad DNS",
            primaryIp = "194.242.2.2",
            secondaryIp = "194.242.2.3",
            category = DnsCategory.SPEED,
            description = "No-log global Anycast resolver with clean routing.",
            descriptionRes = R.string.dns_desc_mullvad
        ),

        // 2. Privacy & Ad/Malware Blocking
        DnsPreset(
            id = "cloudflare_malware",
            name = "Cloudflare Malware Block",
            primaryIp = "1.1.1.2",
            secondaryIp = "1.0.0.2",
            category = DnsCategory.PRIVACY_SECURITY,
            description = "Cloudflare speed with automatic malware & phishing filtering.",
            descriptionRes = R.string.dns_desc_cloudflare_malware
        ),
        DnsPreset(
            id = "quad9",
            name = "Quad9 Secure",
            primaryIp = "9.9.9.9",
            secondaryIp = "149.112.112.112",
            category = DnsCategory.PRIVACY_SECURITY,
            description = "High security blocking malicious domains with fast routing.",
            descriptionRes = R.string.dns_desc_quad9
        ),
        DnsPreset(
            id = "adguard",
            name = "AdGuard DNS",
            primaryIp = "94.140.14.14",
            secondaryIp = "94.140.15.15",
            category = DnsCategory.PRIVACY_SECURITY,
            description = "Blocks ads and trackers; ideal for AdGuard users.",
            descriptionRes = R.string.dns_desc_adguard
        ),
        DnsPreset(
            id = "adguard_family",
            name = "AdGuard Family",
            primaryIp = "94.140.14.15",
            secondaryIp = "94.140.15.16",
            category = DnsCategory.PRIVACY_SECURITY,
            description = "Network-level blocking of ads, trackers, and adult content.",
            descriptionRes = R.string.dns_desc_adguard_family
        ),
        DnsPreset(
            id = "controld",
            name = "Control D",
            primaryIp = "76.76.2.0",
            secondaryIp = "76.76.10.0",
            category = DnsCategory.PRIVACY_SECURITY,
            description = "Fast modern DNS resolver in the Asia Pacific region.",
            descriptionRes = R.string.dns_desc_controld
        ),
        DnsPreset(
            id = "comodo",
            name = "Comodo Secure DNS",
            primaryIp = "8.26.56.26",
            secondaryIp = "8.20.247.20",
            category = DnsCategory.PRIVACY_SECURITY,
            description = "Classic security resolver filtering malicious websites.",
            descriptionRes = R.string.dns_desc_comodo
        ),

        // 3. Stability & Backup Routes
        DnsPreset(
            id = "opendns",
            name = "OpenDNS Cisco",
            primaryIp = "208.67.222.222",
            secondaryIp = "208.67.220.220",
            category = DnsCategory.STABILITY,
            description = "Reliable Cisco network infrastructure during congestion.",
            descriptionRes = R.string.dns_desc_opendns
        ),
        DnsPreset(
            id = "cleanbrowsing",
            name = "CleanBrowsing",
            primaryIp = "185.228.168.9",
            secondaryIp = "185.228.169.9",
            category = DnsCategory.STABILITY,
            description = "Stable global Anycast network for consistent connections.",
            descriptionRes = R.string.dns_desc_cleanbrowsing
        ),
        DnsPreset(
            id = "yandex",
            name = "Yandex DNS",
            primaryIp = "77.88.8.8",
            secondaryIp = "77.88.8.1",
            category = DnsCategory.STABILITY,
            description = "Large server infrastructure for international backup routing.",
            descriptionRes = R.string.dns_desc_yandex
        ),
        DnsPreset(
            id = "verisign",
            name = "Verisign Public DNS",
            primaryIp = "64.6.64.6",
            secondaryIp = "64.6.65.6",
            category = DnsCategory.STABILITY,
            description = "Stability-focused core internet resolver with no redirection.",
            descriptionRes = R.string.dns_desc_verisign
        )
    )

    val autoFailoverTargets: List<String> = listOf("1.1.1.1", "8.8.8.8", "9.9.9.9")

    private val ipv4Regex = Regex(
        "^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$"
    )

    fun findById(id: String): DnsPreset? = allPresets.firstOrNull { it.id == id }

    fun displayNameFor(selectedId: String, customIp: String): String {
        return when (selectedId) {
            AUTO_FAILOVER_ID -> "Auto Multi-DNS Failover"
            CUSTOM_DNS_ID -> "Custom ($customIp)"
            else -> findById(selectedId)?.name ?: "Cloudflare"
        }
    }

    fun displayNameFor(context: Context, selectedId: String, customIp: String): String {
        val loc = LocaleManager.localizedContext(context)
        return when (selectedId) {
            AUTO_FAILOVER_ID -> loc.getString(R.string.dns_auto_failover)
            CUSTOM_DNS_ID -> loc.getString(R.string.dns_custom_format, customIp)
            else -> findById(selectedId)?.name ?: "Cloudflare"
        }
    }

    fun resolveTargetIps(selectedId: String, customIp: String): List<String> {
        return when (selectedId) {
            AUTO_FAILOVER_ID -> autoFailoverTargets
            CUSTOM_DNS_ID -> {
                val trimmed = customIp.trim()
                if (isValidIpv4(trimmed)) listOf(trimmed, "1.1.1.1") else listOf("1.1.1.1", "8.8.8.8")
            }
            else -> {
                val preset = findById(selectedId)
                if (preset != null) listOf(preset.primaryIp, preset.secondaryIp)
                else autoFailoverTargets
            }
        }
    }

    fun isValidIpv4(ip: String): Boolean = ipv4Regex.matches(ip.trim())
}
