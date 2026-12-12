package com.minehost.mobile.core.model

/**
 * Java requirements for Minecraft server releases. Providers that publish
 * exact requirements (Paper, Leaf, vanilla meta) override this, but the wizard
 * and offline installs still need a reliable fallback.
 */
object JavaRequirements {
    fun forMinecraft(version: String): Int {
        val clean = version.trim().removePrefix("v")
        val yearVersion = Regex("^(\\d{2})\\.").find(clean)?.groupValues?.get(1)?.toIntOrNull()
        if (yearVersion != null && yearVersion >= 26) return 25

        val parts = clean.split('.', '-', '+')
        val major = parts.getOrNull(0)?.toIntOrNull() ?: return 21
        val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
        val patch = parts.getOrNull(2)?.toIntOrNull() ?: 0
        if (major != 1) return 25
        return when {
            minor <= 16 -> 8
            minor <= 19 -> 17
            minor == 20 && patch < 5 -> 17
            else -> 21
        }
    }

    fun supportedMajors(): List<Int> = listOf(8, 17, 21, 25)
}
