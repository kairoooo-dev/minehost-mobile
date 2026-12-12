package com.minehost.mobile.core.model

import kotlinx.serialization.Serializable

enum class ServerSoftware(
    val key: String,
    val displayName: String,
    val tagline: String,
    val isModLoader: Boolean = false,
    /** Uses Paperclip, whose Java check rejects non-GA builds such as *-internal. */
    val usesPaperclip: Boolean = false,
    /** Bukkit-family servers can load Geyser/Floodgate, so Bedrock crossplay is possible. */
    val supportsPlugins: Boolean = false,
) {
    PAPER("paper", "Paper", "The most popular high-performance Spigot fork", false, true, true),
    PURPUR("purpur", "Purpur", "Paper with deep configuration and performance options", false, true, true),
    FOLIA("folia", "Folia", "Regionised multithreaded Paper", false, true, true),
    LEAF("leaf", "Leaf", "A modern, lightweight Paper fork", false, true, true),
    PUFFERFISH("pufferfish", "Pufferfish", "Aggressively optimised Paper build", false, true, true),
    SPIGOT("spigot", "Spigot", "Classic Bukkit-compatible server", false, false, true),
    VANILLA("vanilla", "Vanilla", "Mojang's official server"),
    FABRIC("fabric", "Fabric", "Lightweight mod loader", true),
    FORGE("forge", "Forge", "The original Minecraft mod loader", true),
    NEOFORGE("neoforge", "NeoForge", "Modern community mod loader", true);

    companion object {
        fun fromKey(key: String): ServerSoftware =
            entries.firstOrNull { it.key == key } ?: PAPER
    }
}

enum class ServerStatus(val label: String) {
    NOT_INSTALLED("Not installed"),
    INSTALLING("Installing"),
    STOPPED("Stopped"),
    STARTING("Starting"),
    RUNNING("Running"),
    STOPPING("Stopping"),
    ERROR("Error");

    val isBusy: Boolean get() = this == INSTALLING || this == STARTING || this == STOPPING
}

enum class InstallType {
    JAR,
    FORGE_INSTALLER,
    NEOFORGE_INSTALLER,
}

@Serializable
data class MinecraftVersion(
    val id: String,
    val javaMajor: Int,
    val channel: String = "release",
    val supported: Boolean = true,
    val note: String? = null,
)

@Serializable
data class ServerBuild(
    val id: String,
    val label: String,
    val channel: String = "stable",
    val javaMajor: Int,
    val downloadUrl: String? = null,
    val sha256: String? = null,
    val installType: InstallType = InstallType.JAR,
    val jvmFlags: List<String> = emptyList(),
    val note: String? = null,
)

@Serializable
data class ResolvedBuild(
    val javaMajor: Int,
    val downloadUrl: String,
    val sha256: String? = null,
    val installType: InstallType = InstallType.JAR,
    val jvmFlags: List<String> = emptyList(),
    val fileName: String,
)

@Serializable
data class LaunchSpec(
    val serverId: Long,
    val serverName: String,
    val software: String,
    val version: String,
    val directory: String,
    val javaHome: String,
    val javaMajor: Int,
    val libJvm: String,
    val mainClass: String,
    val classpath: List<String>,
    val jvmOptions: List<String> = emptyList(),
    val args: List<String> = emptyList(),
    val ramMb: Int,
    val port: Int,
    val maxPlayers: Int,
    val waitForThreads: Boolean = true,
    val initLog: String,
    val consoleLog: String,
)

@Serializable
data class InstallSpec(
    val serverId: Long,
    val serverName: String,
    val directory: String,
    val javaHome: String,
    val javaMajor: Int,
    val libJvm: String,
    val installerJar: String,
    val mainClass: String,
    val args: List<String> = listOf("--installServer"),
    val initLog: String,
)
