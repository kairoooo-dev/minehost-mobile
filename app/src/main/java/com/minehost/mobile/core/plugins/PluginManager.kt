package com.minehost.mobile.core.plugins

import android.content.Context
import android.net.Uri
import com.minehost.mobile.core.db.ServerEntity
import com.minehost.mobile.core.net.Network
import com.minehost.mobile.core.server.ServerFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import java.io.File
import java.net.URLEncoder
import java.util.jar.JarFile

enum class PluginSource { MODRINTH, HANGAR, LOCAL }

data class InstalledPlugin(
    val file: File,
    val name: String,
    val version: String,
    val main: String?,
    val authors: List<String>,
    val description: String?,
    val apiVersion: String?,
    val enabled: Boolean,
    val sizeBytes: Long,
    val source: PluginSource = PluginSource.LOCAL,
    val projectId: String? = null,
    val versionId: String? = null,
    val updateAvailable: Boolean = false,
)

data class DiscoverPlugin(
    val id: String,
    val source: PluginSource,
    val title: String,
    val slug: String,
    val description: String,
    val author: String,
    val iconUrl: String?,
    val downloads: Long,
    val versions: List<String> = emptyList(),
    val externalOnly: Boolean = false,
)

@Serializable
data class PluginSourceRecord(
    val installer: String,
    val projectId: String,
    val slug: String,
    val versionId: String,
    val versionName: String,
    val fileName: String,
    val title: String,
)

class PluginManager(
    private val context: Context,
    private val files: ServerFiles,
) {
    private val yaml = Yaml(SafeConstructor(LoaderOptions()))

    fun installed(serverId: Long): List<InstalledPlugin> {
        val dir = files.plugins(serverId)
        val sources = readSources(serverId)
        return dir.listFiles()?.filter { it.isFile && (it.name.endsWith(".jar") || it.name.endsWith(".jar.disabled")) }
            ?.map { file -> readPlugin(file, sources[file.name]) }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()
    }

    fun readPlugin(file: File, record: PluginSourceRecord? = null): InstalledPlugin {
        val enabled = file.name.endsWith(".jar") && !file.name.endsWith(".disabled")
        val metadata = readMetadata(file)
        val name = metadata["name"]?.toString() ?: file.name.removeSuffix(".disabled").removeSuffix(".jar")
        val version = metadata["version"]?.toString() ?: "?"
        val main = metadata["main"]?.toString()
        val authors = when (val author = metadata["authors"] ?: metadata["author"]) {
            is List<*> -> author.mapNotNull { it?.toString() }
            null -> emptyList()
            else -> listOf(author.toString())
        }
        return InstalledPlugin(
            file = file,
            name = name,
            version = version,
            main = main,
            authors = authors,
            description = metadata["description"]?.toString(),
            apiVersion = metadata["api-version"]?.toString(),
            enabled = enabled,
            sizeBytes = file.length(),
            source = when (record?.installer) {
                "modrinth" -> PluginSource.MODRINTH
                "hangar" -> PluginSource.HANGAR
                else -> PluginSource.LOCAL
            },
            projectId = record?.projectId,
            versionId = record?.versionId,
        )
    }

    private fun readMetadata(file: File): Map<*, *> {
        return runCatching {
            JarFile(file).use { jar ->
                val entry = jar.getEntry("paper-plugin.yml") ?: jar.getEntry("plugin.yml") ?: jar.getEntry("bungee.yml")
                    ?: return emptyMap<String, Any>()
                val text = jar.getInputStream(entry).bufferedReader().use { it.readText() }
                val parsed = yaml.load<Any?>(text)
                if (parsed is Map<*, *>) parsed else emptyMap<String, Any>()
            }
        }.getOrDefault(emptyMap<String, Any>())
    }

    private fun readSources(serverId: Long): Map<String, PluginSourceRecord> {
        val file = File(files.plugins(serverId), ".minehost-plugins.json")
        if (!file.isFile) return emptyMap()
        return runCatching {
            Network.json.decodeFromString<Map<String, PluginSourceRecord>>(file.readText())
        }.getOrDefault(emptyMap())
    }

    private fun writeSources(serverId: Long, sources: Map<String, PluginSourceRecord>) {
        File(files.plugins(serverId), ".minehost-plugins.json").writeText(
            Network.json.encodeToString(
                kotlinx.serialization.builtins.MapSerializer(
                    String.serializer(),
                    PluginSourceRecord.serializer(),
                ),
                sources,
            ),
        )
    }

    suspend fun setEnabled(serverId: Long, plugin: InstalledPlugin, enabled: Boolean): File = withContext(Dispatchers.IO) {
        val target = if (enabled) {
            File(plugin.file.parentFile, plugin.file.name.removeSuffix(".disabled"))
        } else {
            File(plugin.file.parentFile, plugin.file.name.removeSuffix(".disabled") + ".disabled")
        }
        if (plugin.file.absolutePath == target.absolutePath) return@withContext plugin.file
        if (!plugin.file.renameTo(target)) throw IllegalStateException("Could not rename ${plugin.file.name}")
        val sources = readSources(serverId).toMutableMap()
        sources.remove(plugin.file.name)?.let { sources[target.name] = it }
        writeSources(serverId, sources)
        target
    }

    suspend fun delete(serverId: Long, plugin: InstalledPlugin): Boolean = withContext(Dispatchers.IO) {
        val sources = readSources(serverId).toMutableMap()
        sources.remove(plugin.file.name)
        writeSources(serverId, sources)
        plugin.file.delete()
    }

    suspend fun importJar(serverId: Long, uri: Uri): InstalledPlugin = withContext(Dispatchers.IO) {
        val displayName = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && index >= 0) cursor.getString(index) else null
        } ?: "plugin-${System.currentTimeMillis()}.jar"
        val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").let {
            if (it.endsWith(".jar", true)) it else "$it.jar"
        }
        val target = File(files.plugins(serverId), safeName)
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { input.copyTo(it) }
        } ?: throw IllegalStateException("Could not read the selected file")
        readPlugin(target)
    }

    suspend fun searchModrinth(query: String, minecraftVersion: String, limit: Int = 20): List<DiscoverPlugin> =
        withContext(Dispatchers.IO) {
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            val facets = URLEncoder.encode("[[\"project_type:plugin\"],[\"versions:$minecraftVersion\"]]", "UTF-8")
            val root = Network.getJsonObject("https://api.modrinth.com/v2/search?query=$encodedQuery&limit=$limit&facets=$facets")
            root["hits"]?.jsonArray?.mapNotNull { element ->
                val hit = element.jsonObject
                val id = hit["project_id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val versions = hit["versions"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
                DiscoverPlugin(
                    id = id,
                    source = PluginSource.MODRINTH,
                    title = hit["title"]?.jsonPrimitive?.contentOrNull ?: "Unknown",
                    slug = hit["slug"]?.jsonPrimitive?.contentOrNull ?: id,
                    description = hit["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    author = hit["author"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    iconUrl = hit["icon_url"]?.jsonPrimitive?.contentOrNull,
                    downloads = hit["downloads"]?.jsonPrimitive?.longOrNull ?: 0,
                    versions = versions,
                )
            } ?: emptyList()
        }

    suspend fun searchHangar(query: String, minecraftVersion: String, limit: Int = 20): List<DiscoverPlugin> =
        withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val root = Network.getJsonObject("https://hangar.papermc.io/api/v1/projects?limit=$limit&offset=0&q=$encoded")
            root["result"]?.jsonArray?.mapNotNull { element ->
                val project = element.jsonObject
                val namespace = project["namespace"]?.jsonObject
                val slug = namespace?.get("slug")?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val supported = project["supportedPlatforms"]?.jsonObject?.get("PAPER")?.jsonArray
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
                DiscoverPlugin(
                    id = project["id"]?.jsonPrimitive?.intOrNull?.toString() ?: slug,
                    source = PluginSource.HANGAR,
                    title = project["name"]?.jsonPrimitive?.contentOrNull ?: slug,
                    slug = slug,
                    description = project["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    author = namespace?.get("owner")?.jsonPrimitive?.contentOrNull.orEmpty(),
                    iconUrl = project["avatarUrl"]?.jsonPrimitive?.contentOrNull,
                    downloads = project["stats"]?.jsonObject?.get("downloads")?.jsonPrimitive?.longOrNull ?: 0,
                    versions = supported,
                    externalOnly = false,
                )
            } ?: emptyList()
        }

    suspend fun installModrinth(server: ServerEntity, projectId: String, title: String): InstalledPlugin =
        withContext(Dispatchers.IO) {
            val game = URLEncoder.encode("[\"${server.mcVersion}\"]", "UTF-8")
            val loaders = URLEncoder.encode("[\"paper\",\"purpur\",\"folia\",\"spigot\",\"bukkit\"]", "UTF-8")
            val versions = Network.getJson("https://api.modrinth.com/v2/project/$projectId/version?game_versions=$game&loaders=$loaders").jsonArray
            val version = versions.firstOrNull()?.jsonObject
                ?: throw IllegalStateException("No compatible Modrinth build for Minecraft ${server.mcVersion}")
            val file = version["files"]?.jsonArray?.map { it.jsonObject }
                ?.firstOrNull { it["primary"]?.jsonPrimitive?.contentOrNull == "true" }
                ?: version["files"]?.jsonArray?.firstOrNull()?.jsonObject
                ?: throw IllegalStateException("This plugin version has no downloadable file")
            val url = file["url"]?.jsonPrimitive?.contentOrNull
                ?: throw IllegalStateException("This plugin version has no download URL")
            val fileName = file["filename"]?.jsonPrimitive?.contentOrNull ?: "${title.replace(' ', '-')}.jar"
            val safe = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").let { if (it.endsWith(".jar")) it else "$it.jar" }
            val target = File(files.plugins(server.id), safe)
            val sha = file["hashes"]?.jsonObject?.get("sha512")?.jsonPrimitive?.contentOrNull
            Network.download(url, target, expectedSha256 = null)
            if (sha != null) {
                // Modrinth publishes SHA-512; verify it as a second integrity check.
                val actual = java.security.MessageDigest.getInstance("SHA-512").digest(target.readBytes())
                    .joinToString("") { "%02x".format(it) }
                if (!actual.equals(sha, ignoreCase = true)) {
                    target.delete()
                    throw IllegalStateException("Plugin checksum verification failed")
                }
            }
            val record = PluginSourceRecord(
                installer = "modrinth",
                projectId = projectId,
                slug = projectId,
                versionId = version["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                versionName = version["version_number"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                fileName = safe,
                title = title,
            )
            val sources = readSources(server.id).toMutableMap()
            sources[safe] = record
            writeSources(server.id, sources)
            readPlugin(target, record)
        }

    suspend fun installHangar(server: ServerEntity, slug: String, title: String): InstalledPlugin =
        withContext(Dispatchers.IO) {
            val root = Network.getJsonObject("https://hangar.papermc.io/api/v1/projects/${URLEncoder.encode(slug, "UTF-8")}/versions?limit=12")
            val versions = root["result"]?.jsonArray?.map { it.jsonObject } ?: emptyList()
            if (versions.isEmpty()) throw IllegalStateException("No versions found on Hangar")
            var chosen: JsonObject? = null
            var chosenUrl: String? = null
            for (version in versions) {
                val downloads = version["downloads"]?.jsonObject ?: continue
                val platform = downloads["PAPER"]?.jsonObject ?: continue
                val direct = platform["downloadUrl"]?.jsonPrimitive?.contentOrNull
                if (direct.isNullOrBlank()) continue
                val supports = version["platformDependencies"]?.jsonObject?.get("PAPER")?.jsonArray
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
                if (supports.isEmpty() || server.mcVersion in supports) {
                    chosen = version
                    chosenUrl = direct
                    break
                }
            }
            if (chosen == null) {
                val any = versions.firstOrNull { it["downloads"]?.jsonObject?.get("PAPER")?.jsonObject?.get("externalUrl") != null }
                val external = any?.get("downloads")?.jsonObject?.get("PAPER")?.jsonObject?.get("externalUrl")
                    ?.jsonPrimitive?.contentOrNull
                throw IllegalStateException(
                    if (external != null) "This Hangar release links to an external download: $external"
                    else "No direct Hangar download is compatible with Minecraft ${server.mcVersion}",
                )
            }
            val versionId = chosen["id"]?.jsonPrimitive?.intOrNull?.toString().orEmpty()
            val versionName = chosen["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val fileName = "${title.replace(Regex("[^A-Za-z0-9._-]"), "_")}-$versionName.jar"
            val target = File(files.plugins(server.id), fileName)
            Network.download(chosenUrl!!, target)
            val record = PluginSourceRecord(
                installer = "hangar",
                projectId = slug,
                slug = slug,
                versionId = versionId,
                versionName = versionName,
                fileName = fileName,
                title = title,
            )
            val sources = readSources(server.id).toMutableMap()
            sources[fileName] = record
            writeSources(server.id, sources)
            readPlugin(target, record)
        }

    suspend fun update(server: ServerEntity, plugin: InstalledPlugin): InstalledPlugin = withContext(Dispatchers.IO) {
        val record = readSources(server.id)[plugin.file.name]
            ?: throw IllegalStateException("No update source is recorded for ${plugin.name}")
        val fresh = when (record.installer) {
            "modrinth" -> installModrinth(server, record.projectId, record.title)
            "hangar" -> installHangar(server, record.slug, record.title)
            else -> throw IllegalStateException("This plugin was installed locally and has no update source")
        }
        if (fresh.file.absolutePath != plugin.file.absolutePath) {
            plugin.file.delete()
            val sources = readSources(server.id).toMutableMap()
            sources.remove(plugin.file.name)
            writeSources(server.id, sources)
        }
        fresh
    }

    suspend fun checkUpdates(server: ServerEntity): List<InstalledPlugin> = withContext(Dispatchers.IO) {
        val installed = installed(server.id)
        val sources = readSources(server.id)
        installed.map { plugin ->
            val record = sources[plugin.file.name] ?: return@map plugin
            if (record.installer != "modrinth") return@map plugin
            val latestId = runCatching {
                val game = URLEncoder.encode("[\"${server.mcVersion}\"]", "UTF-8")
                val loaders = URLEncoder.encode("[\"paper\",\"purpur\",\"folia\",\"spigot\",\"bukkit\"]", "UTF-8")
                Network.getJson("https://api.modrinth.com/v2/project/${record.projectId}/version?game_versions=$game&loaders=$loaders")
                    .jsonArray.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
            }.getOrNull()
            if (latestId != null && latestId != record.versionId) plugin.copy(updateAvailable = true) else plugin
        }
    }
}
