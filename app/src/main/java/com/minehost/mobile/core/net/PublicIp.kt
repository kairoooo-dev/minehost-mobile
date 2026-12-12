package com.minehost.mobile.core.net

/**
 * Detects the public IPv4 address as seen from the internet. This is the
 * address friends use, but it is not automatically reachable: the phone sits
 * behind the carrier/router NAT, so a TCP port still needs forwarding or a
 * tunnel.
 */
object PublicIp {
    private val ipv4 = Regex("^(?:(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)$")

    @Volatile
    private var cached: Pair<String, Long>? = null

    private val endpoints = listOf(
        "https://api.ipify.org",
        "https://checkip.amazonaws.com",
        "https://icanhazip.com",
        "https://ifconfig.me/ip",
    )

    suspend fun fetch(force: Boolean = false): String? {
        val now = System.currentTimeMillis()
        val snapshot = cached
        if (!force && snapshot != null && now - snapshot.second < 5 * 60_000) return snapshot.first
        for (endpoint in endpoints) {
            val value = runCatching { Network.getText(endpoint).trim() }.getOrNull()
            if (value != null && ipv4.matches(value)) {
                cached = value to now
                return value
            }
        }
        return null
    }

    /** 100.64.0.0/10 is shared address space used by carrier-grade NAT. */
    fun isCarrierGradeNat(ip: String?): Boolean {
        val first = ip?.substringBefore('.')?.toIntOrNull() ?: return false
        val second = ip?.substringAfter('.', "")?.substringBefore('.')?.toIntOrNull() ?: return false
        return first == 100 && second in 64..127
    }

    /** True when the address is globally routable, not private, loopback or CGNAT. */
    fun isPubliclyRoutable(ip: String?): Boolean {
        if (ip == null || !ipv4.matches(ip)) return false
        val octets = ip.split('.').mapNotNull { it.toIntOrNull() }
        if (octets.size != 4) return false
        val a = octets[0]
        val b = octets[1]
        return when {
            a == 0 || a == 10 || a == 127 -> false
            a == 169 && b == 254 -> false
            a == 172 && b in 16..31 -> false
            a == 192 && b == 168 -> false
            a == 100 && b in 64..127 -> false
            a >= 224 -> false
            else -> true
        }
    }
}
