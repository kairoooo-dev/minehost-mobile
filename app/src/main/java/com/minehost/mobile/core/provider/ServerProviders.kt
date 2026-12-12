package com.minehost.mobile.core.provider

import com.minehost.mobile.core.model.InstallType
import com.minehost.mobile.core.model.JavaRequirements
import com.minehost.mobile.core.model.MinecraftVersion
import com.minehost.mobile.core.model.ResolvedBuild
import com.minehost.mobile.core.model.ServerBuild
import com.minehost.mobile.core.model.ServerSoftware
import com.minehost.mobile.core.net.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.util.concurrent.ConcurrentHashMap

interface ServerProvider {
    val software: ServerSoftware
    suspend fun listVersions(): List<MinecraftVersion>
    suspend fun listBuilds(minecraftVersion: String): List<ServerBuild>
    suspend fun resolve(minecraftVersion: String, buildId: String): ResolvedBuild
}

object Versions {
    private val token = Regex("(\\d+)|([A-Za-z]+)")
    fun compare(a: String, b: String): Int {
        val left = token.findAll(a).map { it.value }.toList()
        val right = token.findAll(b).map { it.value }.toList()
        for (i in 0 until maxOf(left.size, right.size)) {
            val l = left.getOrNull(i) ?: "0"
            val r = right.getOrNull(i) ?: "0"
            val ln = l.toIntOrNull()
            val rn = r.toIntOrNull()
            val result = when {
                ln != null && rn != null -> ln.compareTo(rn)
                ln != null -> 1
                rn != null -> -1
                else -> l.compareTo(r, ignoreCase = true)
            }
            if (result != 0) return result
        }
        return 0
    }

    fun isStable(id: String): Boolean {
        val lower = id.lowercase()
        return !lower.contains("pre") && !lower.contains("rc") && !lower.contains("snapshot") &&
            !lower.contains("alpha") && !lower.contains("beta") && !lower.contains("experimental")
    }

    fun sortDescending(ids: Iterable<String>): List<String> = ids.distinct().sortedWith { a, b -> compare(b, a) }

    fun fileName(url: String): String = url.substringAfterLast('/').substringBefore('?').ifBlank { "server.jar" }
}

private class MemoryCache {
    private data class Entry(val value: Any?, val at: Long)
    private val map = ConcurrentHashMap<String, Entry>()
    suspend fun <T> get(key: String, ttlMs: Long = 10 * 60_000, load: suspend () -> T): T {
        val existing = map[key]
        if (existing != null && System.currentTimeMillis() - existing.at < ttlMs) {
            @Suppress("UNCHECKED_CAST")
            return existing.value as T
        }
        val value = load()
        map[key] = Entry(value, System.currentTimeMillis())
        return value
    }
}

private val cache = MemoryCache()

class PaperLikeProvider(
    override val software: ServerSoftware,
    private val baseUrl: String,
    private val project: String,
) : ServerProvider {

    override suspend fun listVersions(): List<MinecraftVersion> = cache.get("$project-versions") {
        val root = Network.getJsonObject("$baseUrl/projects/$project")
        val versions = root["versions"]?.jsonObject ?: JsonObject(emptyMap())
        val ids = versions.values.flatMap { it.jsonArray }.mapNotNull { it.jsonPrimitive.contentOrNull }
            .filter { Versions.isStable(it) }
        Versions.sortDescending(ids).map { id ->
            MinecraftVersion(id = id, javaMajor = JavaRequirements.forMinecraft(id))
        }
    }

    override suspend fun listBuilds(minecraftVersion: String): List<ServerBuild> = cache.get("$project-$minecraftVersion-builds") {
        val detail = withContext(Dispatchers.IO) {
            runCatching { Network.getJsonObject("$baseUrl/projects/$project/versions/$minecraftVersion") }.getOrNull()
        }
        val java = detail?.get("version")?.jsonObject?.get("java")?.jsonObject
            ?.get("version")?.jsonObject?.get("minimum")?.jsonPrimitive?.intOrNull
            ?: JavaRequirements.forMinecraft(minecraftVersion)
        val flags = detail?.get("version")?.jsonObject?.get("java")?.jsonObject
            ?.get("flags")?.jsonObject?.get("recommended")?.jsonArray
            ?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()

        val builds = Network.getJson("$baseUrl/projects/$project/versions/$minecraftVersion/builds").jsonArray
        val result = builds.mapNotNull { element ->
            val build = element.jsonObject
            val channel = build["channel"]?.jsonPrimitive?.contentOrNull ?: "UNKNOWN"
            if (channel != "STABLE" && channel != "RECOMMENDED") return@mapNotNull null
            val download = build["downloads"]?.jsonObject?.get("server:default")?.jsonObject
                ?: build["downloads"]?.jsonObject?.entries?.firstOrNull()?.value?.jsonObject
                ?: return@mapNotNull null
            val url = download["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val sha = download["checksums"]?.jsonObject?.get("sha256")?.jsonPrimitive?.contentOrNull
            val id = build["id"]?.jsonPrimitive?.intOrNull?.toString() ?: return@mapNotNull null
            ServerBuild(
                id = id,
                label = "Build #$id · ${channel.lowercase().replaceFirstChar { it.uppercase() }}",
                channel = channel.lowercase(),
                javaMajor = java,
                downloadUrl = url,
                sha256 = sha,
                jvmFlags = flags,
            )
        }.sortedWith { a, b -> (b.id.toIntOrNull() ?: 0).compareTo(a.id.toIntOrNull() ?: 0) }
        if (result.isEmpty()) {
            // Some versions only have experimental builds. Never pretend otherwise.
            throw IllegalStateException("No stable $project build is available for $minecraftVersion")
        }
        result
    }

    override suspend fun resolve(minecraftVersion: String, buildId: String): ResolvedBuild {
        val build = listBuilds(minecraftVersion).firstOrNull { it.id == buildId }
            ?: throw IllegalStateException("Build $buildId is no longer available")
        return ResolvedBuild(
            javaMajor = build.javaMajor,
            downloadUrl = build.downloadUrl ?: error("Missing download URL"),
            sha256 = build.sha256,
            installType = InstallType.JAR,
            jvmFlags = build.jvmFlags,
            fileName = Versions.fileName(build.downloadUrl),
        )
    }
}

class PurpurProvider : ServerProvider {
    override val software = ServerSoftware.PURPUR
    private val base = "https://api.purpurmc.org/v2/purpur"

    override suspend fun listVersions(): List<MinecraftVersion> = cache.get("purpur-versions") {
        val root = Network.getJsonObject(base)
        val ids = root["versions"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
        Versions.sortDescending(ids.filter(Versions::isStable)).map {
            MinecraftVersion(it, JavaRequirements.forMinecraft(it))
        }
    }

    override suspend fun listBuilds(minecraftVersion: String): List<ServerBuild> = cache.get("purpur-$minecraftVersion-builds") {
        val root = Network.getJsonObject("$base/$minecraftVersion")
        val builds = root["builds"]?.jsonObject?.get("all")?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
            ?: emptyList()
        builds.reversed().map { id ->
            ServerBuild(
                id = id,
                label = "Build #$id",
                javaMajor = JavaRequirements.forMinecraft(minecraftVersion),
                downloadUrl = "$base/$minecraftVersion/$id/download",
            )
        }
    }

    override suspend fun resolve(minecraftVersion: String, buildId: String): ResolvedBuild = ResolvedBuild(
        javaMajor = JavaRequirements.forMinecraft(minecraftVersion),
        downloadUrl = "$base/$minecraftVersion/$buildId/download",
        installType = InstallType.JAR,
        fileName = "purpur-$minecraftVersion-$buildId.jar",
    )
}

class VanillaProvider : ServerProvider {
    override val software = ServerSoftware.VANILLA
    private val manifest = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"

    private suspend fun versionEntry(id: String): JsonObject {
        val root = Network.getJsonObject(manifest)
        val versions = root["versions"]?.jsonArray ?: JsonArray(emptyList())
        val entry = versions.map { it.jsonObject }.firstOrNull {
            it["id"]?.jsonPrimitive?.contentOrNull == id
        } ?: throw IllegalArgumentException("Minecraft $id is not in Mojang's manifest")
        return Network.getJsonObject(entry["url"]!!.jsonPrimitive.content)
    }

    override suspend fun listVersions(): List<MinecraftVersion> = cache.get("vanilla-versions") {
        val root = Network.getJsonObject(manifest)
        root["versions"]?.jsonArray?.map { it.jsonObject }
            ?.filter { it["type"]?.jsonPrimitive?.contentOrNull == "release" }
            ?.mapNotNull { it["id"]?.jsonPrimitive?.contentOrNull }
            ?.map { MinecraftVersion(it, JavaRequirements.forMinecraft(it)) }
            ?: emptyList()
    }

    override suspend fun listBuilds(minecraftVersion: String): List<ServerBuild> {
        val meta = versionEntry(minecraftVersion)
        val java = meta["javaVersion"]?.jsonObject?.get("majorVersion")?.jsonPrimitive?.intOrNull
            ?: JavaRequirements.forMinecraft(minecraftVersion)
        val server = meta["downloads"]?.jsonObject?.get("server")?.jsonObject
        val url = server?.get("url")?.jsonPrimitive?.contentOrNull
            ?: throw IllegalStateException("Mojang does not publish a server for $minecraftVersion")
        val sha = server["sha1"]?.jsonPrimitive?.contentOrNull
        return listOf(
            ServerBuild(
                id = "official",
                label = "Official Mojang server",
                javaMajor = java,
                downloadUrl = url,
                sha256 = null,
                note = if (sha != null) "SHA-1 ${sha.take(12)}… (verified by Mojang launcher metadata)" else null,
            ),
        )
    }

    override suspend fun resolve(minecraftVersion: String, buildId: String): ResolvedBuild {
        val build = listBuilds(minecraftVersion).first()
        return ResolvedBuild(
            javaMajor = build.javaMajor,
            downloadUrl = build.downloadUrl!!,
            installType = InstallType.JAR,
            fileName = Versions.fileName(build.downloadUrl),
        )
    }
}

class FabricProvider : ServerProvider {
    override val software = ServerSoftware.FABRIC
    private val meta = "https://meta.fabricmc.net/v2"

    override suspend fun listVersions(): List<MinecraftVersion> = cache.get("fabric-versions") {
        val array = Network.getJson(meta + "/versions/game").jsonArray
        array.map { it.jsonObject }
            .filter { it["stable"]?.jsonPrimitive?.booleanOrNull == true }
            .mapNotNull { obj ->
                val id = obj["version"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                MinecraftVersion(id, JavaRequirements.forMinecraft(id))
            }
    }

    override suspend fun listBuilds(minecraftVersion: String): List<ServerBuild> = cache.get("fabric-$minecraftVersion-builds") {
        val array = Network.getJson(meta + "/versions/loader").jsonArray
        val java = JavaRequirements.forMinecraft(minecraftVersion)
        array.map { it.jsonObject }
            .filter { it["stable"]?.jsonPrimitive?.booleanOrNull != false }
            .mapNotNull { it["version"]?.jsonPrimitive?.contentOrNull }
            .take(25)
            .map { loader ->
                ServerBuild(
                    id = loader,
                    label = "Fabric Loader $loader",
                    javaMajor = java,
                    downloadUrl = "$meta/versions/loader/$minecraftVersion/$loader/server/jar",
                    note = "Fabric launcher JAR (~1 MB); dependencies download on first start",
                )
            }
    }

    override suspend fun resolve(minecraftVersion: String, buildId: String): ResolvedBuild = ResolvedBuild(
        javaMajor = JavaRequirements.forMinecraft(minecraftVersion),
        downloadUrl = "$meta/versions/loader/$minecraftVersion/$buildId/server/jar",
        installType = InstallType.JAR,
        fileName = "fabric-server-$minecraftVersion-$buildId.jar",
    )
}

class ForgeProvider : ServerProvider {
    override val software = ServerSoftware.FORGE
    private val promotions = "https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json"
    private val maven = "https://maven.minecraftforge.net/net/minecraftforge/forge"

    private suspend fun promos(): Map<String, String> = cache.get("forge-promos") {
        val root = Network.getJsonObject(promotions)
        root["promos"]?.jsonObject?.mapNotNull { (key, value) ->
            value.jsonPrimitive.contentOrNull?.let { key to it }
        }?.toMap() ?: emptyMap()
    }

    override suspend fun listVersions(): List<MinecraftVersion> = cache.get("forge-versions") {
        val versions = promos().keys.mapNotNull { it.substringBeforeLast('-').takeIf { _ -> it.endsWith("-recommended") || it.endsWith("-latest") } }
        Versions.sortDescending(versions).map { id ->
            MinecraftVersion(id, JavaRequirements.forMinecraft(id))
        }
    }

    override suspend fun listBuilds(minecraftVersion: String): List<ServerBuild> {
        val promos = promos()
        val recommended = promos["$minecraftVersion-recommended"]
        val latest = promos["$minecraftVersion-latest"]
        val builds = linkedSetOf<String>().apply {
            recommended?.let(::add)
            latest?.let(::add)
        }
        if (builds.isEmpty()) throw IllegalStateException("Forge has no build for $minecraftVersion")
        return builds.map { forgeVersion ->
            val installer = "$maven/$minecraftVersion-$forgeVersion/forge-$minecraftVersion-$forgeVersion-installer.jar"
            ServerBuild(
                id = forgeVersion,
                label = "$forgeVersion${if (forgeVersion == recommended) " · Recommended" else " · Latest"}",
                javaMajor = JavaRequirements.forMinecraft(minecraftVersion),
                downloadUrl = installer,
                installType = InstallType.FORGE_INSTALLER,
                note = "Installer runs on-device; libraries download from Forge Maven",
            )
        }
    }

    override suspend fun resolve(minecraftVersion: String, buildId: String): ResolvedBuild = ResolvedBuild(
        javaMajor = JavaRequirements.forMinecraft(minecraftVersion),
        downloadUrl = "$maven/$minecraftVersion-$buildId/forge-$minecraftVersion-$buildId-installer.jar",
        installType = InstallType.FORGE_INSTALLER,
        fileName = "forge-$minecraftVersion-$buildId-installer.jar",
    )
}

class NeoForgeProvider : ServerProvider {
    override val software = ServerSoftware.NEOFORGE
    private val metadata = "https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml"
    private val legacyMetadata = "https://maven.neoforged.net/releases/net/neoforged/forge/maven-metadata.xml"

    private suspend fun allVersions(): List<Pair<String, String>> = cache.get("neoforge-versions") {
        val modern = parseVersions(Network.getText(metadata))
        val legacy = runCatching { parseVersions(Network.getText(legacyMetadata)) }.getOrDefault(emptyList())
        (modern.map { version -> version to neoforgeMinecraft(version) } +
            legacy.map { version -> version to "1.20.1" })
            .filter { (version, _) -> Versions.isStable(version) }
    }

    private fun parseVersions(xml: String): List<String> =
        Regex("<version>([^<]+)</version>").findAll(xml).map { it.groupValues[1].trim() }.toList()

    private fun neoforgeMinecraft(version: String): String {
        val prefix = version.substringBefore("+").split('.').take(2).joinToString(".")
        return if (prefix.startsWith("20.") || prefix.startsWith("21.")) "1.$prefix" else prefix
    }

    override suspend fun listVersions(): List<MinecraftVersion> = cache.get("neoforge-mc-versions") {
        val grouped = allVersions().groupBy({ it.second }, { it.first })
        Versions.sortDescending(grouped.keys).map { mc ->
            MinecraftVersion(mc, JavaRequirements.forMinecraft(mc))
        }
    }

    override suspend fun listBuilds(minecraftVersion: String): List<ServerBuild> {
        val versions = allVersions().filter { it.second == minecraftVersion }.map { it.first }
            .sortedWith { a, b -> Versions.compare(b, a) }.take(12)
        if (versions.isEmpty()) throw IllegalStateException("NeoForge has no stable build for $minecraftVersion")
        return versions.map { version ->
            val legacy = minecraftVersion == "1.20.1"
            val artifact = if (legacy) "forge" else "neoforge"
            ServerBuild(
                id = version,
                label = version,
                javaMajor = JavaRequirements.forMinecraft(minecraftVersion),
                downloadUrl = "https://maven.neoforged.net/releases/net/neoforged/$artifact/$version/$artifact-$version-installer.jar",
                installType = InstallType.NEOFORGE_INSTALLER,
                note = "Installer runs on-device; libraries download from NeoForged Maven",
            )
        }
    }

    override suspend fun resolve(minecraftVersion: String, buildId: String): ResolvedBuild {
        val legacy = minecraftVersion == "1.20.1"
        val artifact = if (legacy) "forge" else "neoforge"
        return ResolvedBuild(
            javaMajor = JavaRequirements.forMinecraft(minecraftVersion),
            downloadUrl = "https://maven.neoforged.net/releases/net/neoforged/$artifact/$buildId/$artifact-$buildId-installer.jar",
            installType = InstallType.NEOFORGE_INSTALLER,
            fileName = "$artifact-$buildId-installer.jar",
        )
    }
}

class SpigotProvider : ServerProvider {
    override val software = ServerSoftware.SPIGOT
    private val manifest = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"

    override suspend fun listVersions(): List<MinecraftVersion> = cache.get("spigot-versions") {
        val root = Network.getJsonObject(manifest)
        root["versions"]?.jsonArray?.map { it.jsonObject }
            ?.filter { it["type"]?.jsonPrimitive?.contentOrNull == "release" }
            ?.mapNotNull { it["id"]?.jsonPrimitive?.contentOrNull }
            ?.filter { Versions.compare(it, "1.8") >= 0 }
            ?.map { MinecraftVersion(it, JavaRequirements.forMinecraft(it)) }
            ?: emptyList()
    }

    override suspend fun listBuilds(minecraftVersion: String): List<ServerBuild> {
        val url = "https://download.getbukkit.org/spigot/spigot-$minecraftVersion.jar"
        if (!Network.headExists(url)) {
            throw IllegalStateException("No Spigot build is published for $minecraftVersion")
        }
        return listOf(
            ServerBuild(
                id = "latest",
                label = "Latest Spigot build",
                javaMajor = JavaRequirements.forMinecraft(minecraftVersion),
                downloadUrl = url,
                note = "Official Spigot artifact mirrored by GetBukkit",
            ),
        )
    }

    override suspend fun resolve(minecraftVersion: String, buildId: String): ResolvedBuild = ResolvedBuild(
        javaMajor = JavaRequirements.forMinecraft(minecraftVersion),
        downloadUrl = "https://download.getbukkit.org/spigot/spigot-$minecraftVersion.jar",
        installType = InstallType.JAR,
        fileName = "spigot-$minecraftVersion.jar",
    )
}

class PufferfishProvider : ServerProvider {
    override val software = ServerSoftware.PUFFERFISH
    private val ci = "https://ci.pufferfish.host"
    private val artifactRegex = Regex("pufferfish-paperclip-(\\d+\\.\\d+(?:\\.\\d+)?)-R[\\d.]+.*\\.jar")

    private data class PufferBuild(
        val minecraft: String,
        val build: Int,
        val job: String,
        val path: String,
        val timestamp: Long,
    )

    private suspend fun builds(): List<PufferBuild> = cache.get("pufferfish-builds", ttlMs = 15 * 60_000) {
        val root = Network.getJsonObject("$ci/api/json?tree=jobs[name]")
        val jobs = root["jobs"]?.jsonArray?.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }
            ?.filter { it.startsWith("Pufferfish-") && !it.contains("Purpur") }
            ?: emptyList()
        jobs.flatMap { job ->
            val data = Network.getJsonObject(
                "$ci/job/$job/api/json?tree=builds[number,result,timestamp,artifacts[fileName,relativePath]]",
            )
            data["builds"]?.jsonArray?.flatMap { element ->
                val build = element.jsonObject
                if (build["result"]?.jsonPrimitive?.contentOrNull != "SUCCESS") return@flatMap emptyList()
                val artifacts = build["artifacts"]?.jsonArray ?: return@flatMap emptyList()
                artifacts.mapNotNull { artifactElement ->
                    val artifact = artifactElement.jsonObject
                    val name = artifact["fileName"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val match = artifactRegex.find(name) ?: return@mapNotNull null
                    PufferBuild(
                        minecraft = match.groupValues[1],
                        build = build["number"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null,
                        job = job,
                        path = artifact["relativePath"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                        timestamp = build["timestamp"]?.jsonPrimitive?.longOrNull ?: 0,
                    )
                }
            } ?: emptyList()
        }.sortedByDescending { it.timestamp }

    }

    override suspend fun listVersions(): List<MinecraftVersion> = cache.get("pufferfish-versions") {
        builds().map { it.minecraft }.distinct()
            .sortedWith { a, b -> Versions.compare(b, a) }
            .map { MinecraftVersion(it, JavaRequirements.forMinecraft(it)) }
    }

    override suspend fun listBuilds(minecraftVersion: String): List<ServerBuild> {
        val found = builds().filter { it.minecraft == minecraftVersion }
        if (found.isEmpty()) throw IllegalStateException("Pufferfish has no build for $minecraftVersion")
        return found.sortedByDescending { it.build }.take(20).map {
            ServerBuild(
                id = it.build.toString(),
                label = "Build #${it.build} · ${it.job}",
                javaMajor = JavaRequirements.forMinecraft(minecraftVersion),
                downloadUrl = "$ci/job/${it.job}/${it.build}/artifact/${it.path}",
                note = "Community Jenkins build",
            )
        }
    }

    override suspend fun resolve(minecraftVersion: String, buildId: String): ResolvedBuild {
        val build = builds().firstOrNull { it.minecraft == minecraftVersion && it.build.toString() == buildId }
            ?: throw IllegalStateException("Pufferfish build $buildId is no longer available")
        return ResolvedBuild(
            javaMajor = JavaRequirements.forMinecraft(minecraftVersion),
            downloadUrl = "$ci/job/${build.job}/${build.build}/artifact/${build.path}",
            installType = InstallType.JAR,
            fileName = Versions.fileName(build.path),
        )
    }
}

class ProviderRegistry {
    private val paperProjects = mapOf(
        ServerSoftware.PAPER to PaperLikeProvider(ServerSoftware.PAPER, "https://fill.papermc.io/v3", "paper"),
        ServerSoftware.FOLIA to PaperLikeProvider(ServerSoftware.FOLIA, "https://fill.papermc.io/v3", "folia"),
        ServerSoftware.LEAF to PaperLikeProvider(ServerSoftware.LEAF, "https://dl.leafmc.one/v3", "leaf"),
    )

    private val providers: Map<ServerSoftware, ServerProvider> = buildMap {
        putAll(paperProjects)
        put(ServerSoftware.PURPUR, PurpurProvider())
        put(ServerSoftware.PUFFERFISH, PufferfishProvider())
        put(ServerSoftware.SPIGOT, SpigotProvider())
        put(ServerSoftware.VANILLA, VanillaProvider())
        put(ServerSoftware.FABRIC, FabricProvider())
        put(ServerSoftware.FORGE, ForgeProvider())
        put(ServerSoftware.NEOFORGE, NeoForgeProvider())
    }

    fun provider(software: ServerSoftware): ServerProvider =
        providers[software] ?: error("No provider for $software")

    suspend fun versions(software: ServerSoftware) = provider(software).listVersions()
    suspend fun builds(software: ServerSoftware, version: String) = provider(software).listBuilds(version)
    suspend fun resolve(software: ServerSoftware, version: String, buildId: String) =
        provider(software).resolve(version, buildId)
}
