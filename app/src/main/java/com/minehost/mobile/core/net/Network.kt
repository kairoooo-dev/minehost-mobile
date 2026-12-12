package com.minehost.mobile.core.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.jar.JarFile

object Network {
    val json = Json { ignoreUnknownKeys = true; isLenient = true }

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /**
     * Bulk downloads (server JARs and the ~140 MB self-update APK) must not be
     * capped by a total call timeout, otherwise a slow mobile link aborts them
     * partway through. The read timeout still detects a stalled connection.
     */
    private val downloadClient: OkHttpClient = client.newBuilder()
        .callTimeout(0, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    private fun request(url: String) = Request.Builder()
        .url(url)
        .header("User-Agent", "MineHost-Mobile/1.0 (Android; +https://github.com/minehost)")
        .header("Accept", "application/json, text/plain, */*")
        .build()

    suspend fun getText(url: String): String = withContext(Dispatchers.IO) {
        client.newCall(request(url)).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} for $url")
            response.body?.string() ?: throw IOException("Empty response for $url")
        }
    }

    suspend fun getJson(url: String): JsonElement = json.parseToJsonElement(getText(url))

    suspend fun getJsonObject(url: String) = getJson(url).jsonObject

    suspend fun headExists(url: String): Boolean = withContext(Dispatchers.IO) {
        val head = Request.Builder().url(url).head()
            .header("User-Agent", "MineHost-Mobile/1.0")
            .build()
        runCatching {
            client.newCall(head).execute().use { it.isSuccessful }
        }.getOrElse {
            // Some mirrors reject HEAD. Try a ranged GET before giving up.
            runCatching {
                val get = Request.Builder().url(url).get()
                    .header("Range", "bytes=0-0")
                    .header("User-Agent", "MineHost-Mobile/1.0")
                    .build()
                client.newCall(get).execute().use { it.isSuccessful || it.code == 206 }
            }.getOrDefault(false)
        }
    }

    suspend fun download(
        url: String,
        destination: File,
        expectedSha256: String? = null,
        onProgress: suspend (downloaded: Long, total: Long) -> Unit = { _, _ -> },
    ): File = withContext(Dispatchers.IO) {
        destination.parentFile?.mkdirs()
        val temp = File(destination.parentFile, destination.name + ".part")
        if (temp.exists()) temp.delete()
        val request = Request.Builder().url(url)
            .header("User-Agent", "MineHost-Mobile/1.0")
            .build()
        downloadClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} while downloading")
            val body = response.body ?: throw IOException("Empty download body")
            val total = body.contentLength()
            var downloaded = 0L
            body.byteStream().use { input ->
                temp.outputStream().buffered(1 shl 16).use { output ->
                    val buffer = ByteArray(1 shl 16)
                    var lastReport = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (downloaded - lastReport > 512 * 1024) {
                            lastReport = downloaded
                            onProgress(downloaded, total)
                        }
                    }
                }
            }
            if (total > 0 && downloaded != total) {
                temp.delete()
                throw IOException("Download truncated: $downloaded of $total bytes")
            }
        }
        if (expectedSha256 != null && expectedSha256.isNotBlank()) {
            val actual = sha256(temp)
            if (!actual.equals(expectedSha256, ignoreCase = true)) {
                temp.delete()
                throw IOException("Checksum mismatch (expected ${expectedSha256.take(12)}…, got ${actual.take(12)}…)")
            }
        }
        if (destination.extension.equals("jar", ignoreCase = true)) {
            verifyJar(temp)
        }
        if (!temp.renameTo(destination)) {
            temp.copyTo(destination, overwrite = true)
            temp.delete()
        }
        onProgress(destination.length(), destination.length())
        destination
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifyJar(file: File) {
        try {
            JarFile(file).use { jar ->
                jar.entries().asSequence().take(5000).forEach { entry ->
                    if (!entry.isDirectory) jar.getInputStream(entry).use { it.read() }
                }
            }
        } catch (e: Exception) {
            throw IOException("Downloaded JAR is corrupt: ${e.message}", e)
        }
    }
}
