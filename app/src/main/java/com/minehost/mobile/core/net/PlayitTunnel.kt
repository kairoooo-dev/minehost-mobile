package com.minehost.mobile.core.net

import com.minehost.mobile.core.db.ServerEntity
import com.minehost.mobile.core.model.ServerSoftware
import com.minehost.mobile.core.server.ServerFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * Installs Playit Companion, the playit.gg plugin/mod, into a server folder.
 *
 * playit.gg is a tunnel: the plugin only makes outgoing connections, so the
 * server becomes reachable even when the phone sits behind carrier-grade NAT.
 * After a restart the server prints a claim link in its console. Once the link
 * is claimed, the console also prints a public name such as
 * `quiet-hill.joinmc.link`, and friends join with that name from any network.
 * The player does not need to be on the same Wi-Fi.
 */
object PlayitTunnel {
    private const val VERSIONS_URL = "https://api.modrinth.com/v2/project/playit-companion/version"
    private const val FILE_PREFIX = "playit_companion"

    private val claimRegex = Regex("""https://playit\.gg/claim/[A-Za-z0-9]+""")
    // The console may print the name with a port, for example
    // "abc-def.joinmc.link:25565". Keep the port, because the tunnel port is
    // not always 25565 and a player must type it to connect.
    private val addressRegex = Regex("""\b[a-z0-9][a-z0-9-]{1,40}\.(?:joinmc\.link|playit\.gg)(?::\d{2,5})?\b""")

    /** The claim link printed once the plugin starts. */
    fun claimLink(line: String): String? = claimRegex.find(line)?.value

    /** The public address printed after the agent is claimed. */
    fun publicAddress(line: String): String? = addressRegex.find(line)?.value

    private fun loaderFor(software: ServerSoftware): String = when (software) {
        ServerSoftware.FABRIC -> "fabric"
        ServerSoftware.FORGE -> "forge"
        ServerSoftware.NEOFORGE -> "neoforge"
        else -> "paper"
    }

    fun targetDirectory(files: ServerFiles, server: ServerEntity): File {
        val software = ServerSoftware.fromKey(server.software)
        val dir = if (software.supportsPlugins) {
            File(files.directory(server), "plugins")
        } else {
            File(files.directory(server), "mods")
        }
        dir.mkdirs()
        return dir
    }

    fun isInstalled(files: ServerFiles, server: ServerEntity): Boolean =
        targetDirectory(files, server).listFiles()
            ?.any { it.name.startsWith(FILE_PREFIX) && it.name.endsWith(".jar") } == true

    /** Downloads the matching Playit Companion jar and returns the saved file. */
    suspend fun install(files: ServerFiles, server: ServerEntity): File = withContext(Dispatchers.IO) {
        val loader = loaderFor(ServerSoftware.fromKey(server.software))
        val all: JsonArray = Network.getJson(VERSIONS_URL).jsonArray
        val entries = all.map { it.jsonObject }
        fun loadsThis(value: Map<String, kotlinx.serialization.json.JsonElement>) =
            value["loaders"]?.jsonArray?.any { it.jsonPrimitive.contentOrNull == loader } == true
        fun supportsVersion(value: Map<String, kotlinx.serialization.json.JsonElement>) =
            value["game_versions"]?.jsonArray?.any { it.jsonPrimitive.contentOrNull == server.mcVersion } == true

        val pick = entries.firstOrNull { loadsThis(it) && supportsVersion(it) }
            ?: entries.firstOrNull { loadsThis(it) }
            ?: throw IllegalStateException("Modrinth has no Playit Companion build for $loader")

        val url = pick["files"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("url")?.jsonPrimitive?.contentOrNull
            ?: throw IllegalStateException("This Playit Companion build has no download")
        val fileName = pick["files"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("filename")?.jsonPrimitive?.contentOrNull
            ?: "$FILE_PREFIX-$loader.jar"
        val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")

        val target = File(targetDirectory(files, server), safeName)
        Network.download(url, target)
        target
    }
}
