package com.minehost.mobile.core.server

import com.minehost.mobile.core.db.ServerEntity
import com.minehost.mobile.core.model.ServerSoftware
import com.minehost.mobile.core.net.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * Bedrock Edition clients speak a completely different protocol, so they cannot
 * join a Java server directly. Geyser translates Bedrock <-> Java and Floodgate
 * lets Bedrock players authenticate without a Java account.
 *
 * Native Bedrock server engines (PocketMine, Nukkit, ...) ship glibc-only native
 * code and cannot run under Android's bionic libc, so this plugin bridge is the
 * only reliable way to offer Bedrock on a phone.
 */
class CrossplayManager(private val files: ServerFiles) {

    data class Installed(val geyser: File, val floodgate: File)

    fun isInstalled(serverId: Long): Boolean {
        val dir = files.plugins(serverId)
        return File(dir, GEYSER_FILE).isFile && File(dir, FLOODGATE_FILE).isFile
    }

    /**
     * Downloads Geyser and Floodgate from GeyserMC's official download API if
     * they are missing. Files are verified against the SHA-256 the API publishes.
     */
    suspend fun ensureInstalled(
        server: ServerEntity,
        onProgress: suspend (String, Float?) -> Unit = { _, _ -> },
    ): Installed = withContext(Dispatchers.IO) {
        require(ServerSoftware.fromKey(server.software).supportsPlugins) {
            "${server.software} cannot load Geyser or Floodgate plugins"
        }
        val dir = files.plugins(server.id).apply { mkdirs() }
        val geyser = File(dir, GEYSER_FILE)
        val floodgate = File(dir, FLOODGATE_FILE)

        if (!geyser.isFile || geyser.length() < 1024) {
            downloadLatest("geyser", "Geyser (Bedrock bridge)", geyser, onProgress)
        }
        if (!floodgate.isFile || floodgate.length() < 1024) {
            downloadLatest("floodgate", "Floodgate (Bedrock login)", floodgate, onProgress)
        }
        Installed(geyser, floodgate)
    }

    /** Removes the bridge plugins that MineHost installed. */
    suspend fun remove(serverId: Long) = withContext(Dispatchers.IO) {
        val dir = files.plugins(serverId)
        listOf(GEYSER_FILE, FLOODGATE_FILE).forEach { runCatching { File(dir, it).delete() } }
        Unit
    }

    private suspend fun downloadLatest(
        project: String,
        label: String,
        target: File,
        onProgress: suspend (String, Float?) -> Unit,
    ) {
        onProgress("Downloading $label…", null)
        val build = Network.getJsonObject(
            "https://download.geysermc.org/v2/projects/$project/versions/latest/builds/latest",
        )
        val sha256 = build["downloads"]?.jsonObject
            ?.get("spigot")?.jsonObject
            ?.get("sha256")?.jsonPrimitive?.contentOrNull
        Network.download(
            url = "https://download.geysermc.org/v2/projects/$project/versions/latest/builds/latest/downloads/spigot",
            destination = target,
            expectedSha256 = sha256,
            onProgress = { done, total ->
                onProgress(
                    "Downloading $label…",
                    if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null,
                )
            },
        )
    }

    companion object {
        const val GEYSER_FILE = "Geyser-Spigot.jar"
        const val FLOODGATE_FILE = "floodgate-spigot.jar"

        /** Default Bedrock UDP port used by Geyser. */
        const val BEDROCK_PORT = 19132
    }
}
