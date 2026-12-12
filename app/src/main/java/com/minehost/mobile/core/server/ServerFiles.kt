package com.minehost.mobile.core.server

import com.minehost.mobile.core.db.ServerEntity
import com.minehost.mobile.core.model.ServerStatus
import com.minehost.mobile.core.model.ServerSoftware
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Properties

class ServerFiles(private val root: File) {

    fun directory(server: ServerEntity): File = File(root, "servers/${server.id}").apply { mkdirs() }
    fun directory(serverId: Long): File = File(root, "servers/$serverId")
    fun plugins(serverId: Long): File = File(directory(serverId), "plugins").apply { mkdirs() }
    fun logs(serverId: Long): File = File(directory(serverId), "logs").apply { mkdirs() }
    fun backupDir(serverId: Long): File = File(directory(serverId), "backups").apply { mkdirs() }
    fun consoleLog(serverId: Long): File = File(logs(serverId), "console.log")
    fun initLog(serverId: Long): File = File(logs(serverId), "jvm-init.log")

    fun writeServerProperties(server: ServerEntity) {
        val dir = directory(server)
        dir.mkdirs()
        val properties = Properties().apply {
            setProperty("server-port", server.port.toString())
            setProperty("server-ip", "")
            setProperty("max-players", server.maxPlayers.toString())
            setProperty("online-mode", server.onlineMode.toString())
            setProperty("difficulty", server.difficulty)
            setProperty("gamemode", server.gameMode)
            setProperty("level-name", "world")
            setProperty("level-seed", server.seed)
            setProperty("view-distance", server.viewDistance.toString())
            setProperty("simulation-distance", server.simulationDistance.toString())
            setProperty("motd", server.motd.replace('\n', ' '))
            setProperty("pvp", server.pvp.toString())
            setProperty("allow-nether", server.nether.toString())
            setProperty("allow-end", server.end.toString())
            setProperty("enable-command-block", server.commandBlocks.toString())
            setProperty("allow-flight", server.allowFlight.toString())
            setProperty("enable-status", "true")
            setProperty("enable-query", "false")
            setProperty("enable-rcon", "false")
            setProperty("spawn-protection", "0")
            setProperty("enforce-secure-profile", "false")
            setProperty("white-list", "false")
            setProperty("difficulty", server.difficulty)
        }
        val file = File(dir, "server.properties")
        file.outputStream().buffered().use { output ->
            output.write("#Minecraft server properties\n".toByteArray())
            properties.stringPropertyNames().sorted().forEach { key ->
                output.write("$key=${properties.getProperty(key)}\n".toByteArray())
            }
        }
    }

    fun writeEula(server: ServerEntity) {
        val file = File(directory(server), "eula.txt")
        file.writeText(
            """
            #By changing the setting below to TRUE you are indicating your agreement to the Minecraft EULA.
            #https://aka.ms/MinecraftEULA
            eula=${server.eulaAccepted}
            """.trimIndent() + "\n",
        )
    }

    fun installedJar(serverId: Long): File = File(directory(serverId), "server.jar")
    fun installerJar(serverId: Long): File = File(directory(serverId), "installer.jar")

    fun markInstalled(serverId: Long, software: ServerSoftware) {
        File(directory(serverId), ".minehost-install").writeText(
            "${software.key}\n${System.currentTimeMillis()}\n",
        )
    }

    fun lanAddress(): String {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
            val sorted = interfaces.sortedByDescending { interfacePriority(it.name) }
            for (iface in sorted) {
                val ip = iface.inetAddresses.toList()
                    .filterIsInstance<Inet4Address>()
                    .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
                    ?.hostAddress
                if (ip != null) return@runCatching ip
            }
            null
        }.getOrNull() ?: "127.0.0.1"
    }

    private fun interfacePriority(name: String): Int {
        val n = name.lowercase()
        return when {
            n.contains("wlan") || n.contains("wifi") || n.contains("wi-fi") -> 3
            n.contains("eth") -> 2
            n.startsWith("en") -> 2
            n.contains("rmnet") || n.contains("ccmni") || n.contains("usb") ||
                n.contains("tun") || n.contains("ppp") || n.contains("vpn") -> 0
            else -> 1
        }
    }

    fun directorySize(dir: File): Long {
        if (!dir.exists()) return 0
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun deleteDirectory(serverId: Long): Boolean {
        val dir = directory(serverId)
        return !dir.exists() || dir.deleteRecursively()
    }
}
