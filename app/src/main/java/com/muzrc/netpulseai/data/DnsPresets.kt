package com.muzrc.netpulseai.data

enum class DnsCategory(val label: String) {
    SPEED("Kelajuan & Latency Rendah"),
    PRIVACY_SECURITY("Privasi & Sekatan Iklan/Malware"),
    STABILITY("Kestabilan & Laluan Sandaran")
}

data class DnsPreset(
    val id: String,
    val name: String,
    val primaryIp: String,
    val secondaryIp: String,
    val category: DnsCategory,
    val description: String
)

object DnsPresets {
    const val AUTO_FAILOVER_ID = "auto_failover"
    const val CUSTOM_DNS_ID = "custom_ip"

    val allPresets: List<DnsPreset> = listOf(
        // 1. Kelajuan & Latency Rendah (Nod Dekat MY/SG)
        DnsPreset(
            id = "cloudflare",
            name = "Cloudflare",
            primaryIp = "1.1.1.1",
            secondaryIp = "1.0.0.1",
            category = DnsCategory.SPEED,
            description = "Nod Anycast terpantas di KL & Singapura untuk elak lag."
        ),
        DnsPreset(
            id = "google",
            name = "Google Public DNS",
            primaryIp = "8.8.8.8",
            secondaryIp = "8.8.4.4",
            category = DnsCategory.SPEED,
            description = "Paling stabil dan konsisten sebagai penanda aras talian."
        ),
        DnsPreset(
            id = "nextdns",
            name = "NextDNS",
            primaryIp = "45.90.28.0",
            secondaryIp = "45.90.30.0",
            category = DnsCategory.SPEED,
            description = "Pelayan moden ringan dengan nod responsif di Asia Tenggara."
        ),
        DnsPreset(
            id = "gcore",
            name = "Gcore DNS",
            primaryIp = "95.85.95.85",
            secondaryIp = "2.56.220.2",
            category = DnsCategory.SPEED,
            description = "Rangkaian edge berlatensi rendah di Asia Pasifik untuk waktu puncak."
        ),
        DnsPreset(
            id = "mullvad",
            name = "Mullvad DNS",
            primaryIp = "194.242.2.2",
            secondaryIp = "194.242.2.3",
            category = DnsCategory.SPEED,
            description = "Pelayan Anycast global bebas log dan laluan bersih."
        ),

        // 2. Privasi & Sekatan Iklan / Malware
        DnsPreset(
            id = "cloudflare_malware",
            name = "Cloudflare Malware Block",
            primaryIp = "1.1.1.2",
            secondaryIp = "1.0.0.2",
            category = DnsCategory.PRIVACY_SECURITY,
            description = "Kelajuan Cloudflare dengan penapisan automatik malware & phishing."
        ),
        DnsPreset(
            id = "quad9",
            name = "Quad9 Secure",
            primaryIp = "9.9.9.9",
            secondaryIp = "149.112.112.112",
            category = DnsCategory.PRIVACY_SECURITY,
            description = "Keselamatan tinggi menapis domain berbahaya dengan laluan pantas."
        ),
        DnsPreset(
            id = "adguard",
            name = "AdGuard DNS",
            primaryIp = "94.140.14.14",
            secondaryIp = "94.140.15.15",
            category = DnsCategory.PRIVACY_SECURITY,
            description = "Menyekat iklan dan penjejak; serasi untuk pengguna AdGuard."
        ),
        DnsPreset(
            id = "adguard_family",
            name = "AdGuard Family",
            primaryIp = "94.140.14.15",
            secondaryIp = "94.140.15.16",
            category = DnsCategory.PRIVACY_SECURITY,
            description = "Sekatan iklan, penjejak dan kandungan dewasa di peringkat rangkaian."
        ),
        DnsPreset(
            id = "controld",
            name = "Control D",
            primaryIp = "76.76.2.0",
            secondaryIp = "76.76.10.0",
            category = DnsCategory.PRIVACY_SECURITY,
            description = "Pelayan DNS moden pantas di rantau Asia Pasifik."
        ),
        DnsPreset(
            id = "comodo",
            name = "Comodo Secure DNS",
            primaryIp = "8.26.56.26",
            secondaryIp = "8.20.247.20",
            category = DnsCategory.PRIVACY_SECURITY,
            description = "Pelayan keselamatan klasik untuk menapis tapak web hasad."
        ),

        // 3. Kestabilan & Laluan Sandaran
        DnsPreset(
            id = "opendns",
            name = "OpenDNS Cisco",
            primaryIp = "208.67.222.222",
            secondaryIp = "208.67.220.220",
            category = DnsCategory.STABILITY,
            description = "Infrastruktur rangkaian Cisco yang kukuh semasa kesesakan."
        ),
        DnsPreset(
            id = "cleanbrowsing",
            name = "CleanBrowsing",
            primaryIp = "185.228.168.9",
            secondaryIp = "185.228.169.9",
            category = DnsCategory.STABILITY,
            description = "Rangkaian Anycast global yang stabil untuk sambungan konsisten."
        ),
        DnsPreset(
            id = "yandex",
            name = "Yandex DNS",
            primaryIp = "77.88.8.8",
            secondaryIp = "77.88.8.1",
            category = DnsCategory.STABILITY,
            description = "Infrastruktur pelayan besar untuk laluan sandaran antarabangsa."
        ),
        DnsPreset(
            id = "verisign",
            name = "Verisign Public DNS",
            primaryIp = "64.6.64.6",
            secondaryIp = "64.6.65.6",
            category = DnsCategory.STABILITY,
            description = "Pelayan teras internet berfokuskan kestabilan tanpa pengalihan."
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
