package com.minehost.mobile.core.server

import android.content.Context
import android.net.Uri
import com.minehost.mobile.core.db.ServerEntity
import com.minehost.mobile.core.jvm.JavaRuntime
import com.minehost.mobile.core.jvm.RuntimeManager
import com.minehost.mobile.core.model.InstallSpec
import com.minehost.mobile.core.model.InstallType
import com.minehost.mobile.core.model.LaunchSpec
import com.minehost.mobile.core.model.ResolvedBuild
import com.minehost.mobile.core.model.ServerBuild
import com.minehost.mobile.core.model.ServerSoftware
import com.minehost.mobile.core.model.ServerStatus
import com.minehost.mobile.core.net.Network
import com.minehost.mobile.core.provider.ProviderRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import java.io.File
import java.util.jar.JarFile
import java.util.jar.Manifest

data class PreparedArtifact(
    val file: File,
    val installType: InstallType,
    val updated: ServerEntity,
    val alreadyPresent: Boolean,
)

object JarInspector {
    fun manifest(jar: File): Manifest? = runCatching {
        JarFile(jar).use { it.manifest }
    }.getOrNull()

    fun mainClass(jar: File): String? =
        manifest(jar)?.mainAttributes?.getValue("Main-Class")?.trim()?.takeIf { it.isNotEmpty() }

    fun attribute(jar: File, name: String): String? =
        manifest(jar)?.mainAttributes?.getValue(name)?.trim()?.takeIf { it.isNotEmpty() }

    fun verify(jar: File): Boolean = runCatching {
        JarFile(jar).use { file ->
            file.entries().asSequence().take(100).forEach { entry ->
                if (!entry.isDirectory) file.getInputStream(entry).use { it.read() }
            }
        }
        true
    }.getOrDefault(false)
}

class ServerInstaller(
    private val context: Context,
    private val files: ServerFiles,
    private val providers: ProviderRegistry,
    private val runtimes: RuntimeManager,
) {
    suspend fun ensureArtifact(
        server: ServerEntity,
        onProgress: suspend (String, Float?) -> Unit,
    ): PreparedArtifact = withContext(Dispatchers.IO) {
        val software = ServerSoftware.fromKey(server.software)
        var updated = server
        var resolved: ResolvedBuild? = null
        var installType = server.installType

        if (server.downloadUrl.isBlank()) {
            val build = providers.resolve(software, server.mcVersion, server.buildId)
            resolved = build
            installType = build.installType
            updated = updated.copy(
                downloadUrl = build.downloadUrl,
                expectedSha256 = build.sha256 ?: "",
                installType = build.installType,
                javaMajor = build.javaMajor,
            )
        }

        val target = if (installType == InstallType.JAR) files.installedJar(server.id) else files.installerJar(server.id)
        val present = target.isFile && target.length() > 1024 && JarInspector.verify(target)
        if (present) {
            return@withContext PreparedArtifact(target, installType, updated, alreadyPresent = true)
        }

        val url = resolved?.downloadUrl ?: updated.downloadUrl
        if (url.isBlank()) throw IllegalStateException("No download URL is available for this build")
        onProgress("Downloading ${target.name}…", 0f)
        val downloaded = Network.download(url, target, updated.expectedSha256.ifBlank { null }) { done, total ->
            onProgress(
                "Downloading ${software.displayName} ${server.mcVersion}…",
                if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null,
            )
        }
        if (installType == InstallType.JAR) {
            val main = JarInspector.mainClass(downloaded)
                ?: throw IllegalStateException("The downloaded server JAR has no Main-Class")
            files.markInstalled(server.id, software)
            updated = updated.copy(
                installedAt = System.currentTimeMillis(),
                installedBytes = downloaded.length(),
                status = ServerStatus.STOPPED,
                statusDetail = "Installed · $main",
            )
        }
        onProgress("Download complete", 1f)
        PreparedArtifact(downloaded, installType, updated, alreadyPresent = false)
    }

    fun installerSpec(server: ServerEntity, runtime: JavaRuntime): InstallSpec {
        val installer = files.installerJar(server.id)
        val main = JarInspector.mainClass(installer)
            ?: throw IllegalStateException("The installer JAR has no Main-Class")
        return InstallSpec(
            serverId = server.id,
            serverName = server.name,
            directory = files.directory(server).absolutePath,
            javaHome = runtime.home.absolutePath,
            javaMajor = server.javaMajor,
            libJvm = runtime.libJvm.absolutePath,
            installerJar = installer.absolutePath,
            mainClass = main,
            args = listOf("--installServer"),
            initLog = files.initLog(server.id).absolutePath,
        )
    }

    fun isInstalled(server: ServerEntity): Boolean {
        if (server.installType == InstallType.JAR) return files.installedJar(server.id).isFile
        return findForgeArgs(server.id) != null || findUniversalJar(server.id) != null
    }

    fun markInstalled(server: ServerEntity) {
        files.markInstalled(server.id, ServerSoftware.fromKey(server.software))
        val bytes = files.directorySize(files.directory(server))
        File(files.directory(server), ".minehost-installed").writeText(
            "${server.software}\n${server.mcVersion}\n${server.buildId}\n${System.currentTimeMillis()}\n",
        )
        // A marker with the resulting directory size is enough for the UI.
        File(files.directory(server), ".minehost-size").writeText(bytes.toString())
    }

    fun installedSize(serverId: Long): Long =
        File(files.directory(serverId), ".minehost-size").readText().trim().toLongOrNull() ?: 0

    fun findForgeArgs(serverId: Long): File? {
        val libraries = File(files.directory(serverId), "libraries")
        if (!libraries.isDirectory) return null
        return libraries.walkTopDown()
            .filter { it.isFile && it.name == "unix_args.txt" }
            .sortedByDescending { it.lastModified() }
            .firstOrNull()
    }

    fun findUniversalJar(serverId: Long): File? {
        val dir = files.directory(serverId)
        return dir.walkTopDown().maxDepth(4)
            .filter { it.isFile && it.name.contains("universal", ignoreCase = true) && it.extension == "jar" }
            .maxByOrNull { it.lastModified() }
    }

    suspend fun importPlugin(uri: Uri): String = withContext(Dispatchers.IO) {
        val name = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && index >= 0) cursor.getString(index) else null
        } ?: "plugin-${System.currentTimeMillis()}.jar"
        if (!name.endsWith(".jar", ignoreCase = true)) throw IllegalArgumentException("Select a .jar plugin file")
        name
    }
}

class LaunchPlanner(private val files: ServerFiles, private val installer: ServerInstaller) {

    fun plan(server: ServerEntity, runtime: JavaRuntime): LaunchSpec {
        val software = ServerSoftware.fromKey(server.software)
        val dir = files.directory(server)
        var mainClass: String
        var classpath = listOf<String>()
        var args = emptyList<String>()
        var jvmOptions = parseFlags(server.jvmFlags)

        if (software == ServerSoftware.FORGE || software == ServerSoftware.NEOFORGE) {
            val argsFile = installer.findForgeArgs(server.id)
            if (argsFile != null) {
                val tokens = tokenizeArgs(argsFile.readText())
                    .filterNot { it.startsWith("@") || it == "%*" }
                if (tokens.isEmpty()) error("Forge argument file is empty")
                mainClass = tokens.last()
                jvmOptions = jvmOptions + tokens.dropLast(1)
                classpath = listOf(files.installedJar(server.id).absolutePath)
            } else {
                val universal = installer.findUniversalJar(server.id)
                    ?: error("Forge installation is incomplete. Reinstall the server.")
                mainClass = JarInspector.mainClass(universal)
                    ?: error("No main class in Forge universal JAR")
                classpath = listOf(universal.absolutePath)
                args = listOf("nogui")
            }
        } else {
            val jar = files.installedJar(server.id)
            if (!jar.isFile) error("Server JAR is missing")
            mainClass = JarInspector.mainClass(jar)
                ?: error("No Main-Class found in ${jar.name}")
            classpath = listOf(jar.absolutePath)
            if (software != ServerSoftware.VANILLA) {
                args = listOf("--nogui")
            } else {
                args = listOf("nogui")
            }
        }

        return LaunchSpec(
            serverId = server.id,
            serverName = server.name,
            software = software.key,
            version = server.mcVersion,
            directory = dir.absolutePath,
            javaHome = runtime.home.absolutePath,
            javaMajor = server.javaMajor,
            libJvm = runtime.libJvm.absolutePath,
            mainClass = mainClass,
            classpath = classpath,
            jvmOptions = jvmOptions.distinct(),
            args = args,
            ramMb = server.ramMb,
            port = server.port,
            maxPlayers = server.maxPlayers,
            waitForThreads = true,
            initLog = files.initLog(server.id).absolutePath,
            consoleLog = files.consoleLog(server.id).absolutePath,
        )
    }

    fun parseFlags(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            Network.json.decodeFromString<List<String>>(raw)
        }.getOrElse {
            raw.split(Regex("\\s+")).filter { it.startsWith("-") }
        }.filterNot { it.contains("AlwaysPreTouch") }
    }

    private fun tokenizeArgs(text: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var escaped = false
        for (char in text) {
            when {
                escaped -> {
                    current.append(char)
                    escaped = false
                }
                char == '\\' -> escaped = true
                quote != null && char == quote -> quote = null
                quote == null && (char == '"' || char == '\'') -> quote = char
                quote == null && char.isWhitespace() -> {
                    if (current.isNotEmpty()) {
                        result.add(current.toString())
                        current.setLength(0)
                    }
                }
                char == '#' && quote == null && current.isEmpty() -> {
                    // Comment line; skip to end of line.
                }
                else -> current.append(char)
            }
        }
        if (current.isNotEmpty()) result.add(current.toString())
        return result
    }
}
