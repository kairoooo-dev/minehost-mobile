package com.minehost.mobile.core.jvm

import android.content.Context
import android.net.Uri
import android.os.StatFs
import com.minehost.mobile.core.model.JavaRequirements
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

data class JavaRuntime(
    val major: Int,
    val home: File,
    val libJvm: File,
    val installed: Boolean,
    val bytes: Long = 0,
)

class RuntimeManager(private val context: Context) {
    private val root = File(context.filesDir, "runtimes")

    fun home(major: Int) = File(root, "jre$major")

    /** Java 8 uses the legacy lib/<arch>/server layout; modern runtimes use lib/server. */
    fun libJvm(major: Int): File {
        val modern = File(home(major), "lib/server/libjvm.so")
        if (modern.isFile) return modern
        val legacy = File(home(major), "lib").listFiles()
            ?.firstOrNull { it.isDirectory }?.resolve("server/libjvm.so")
        return legacy ?: modern
    }

    private fun marker(major: Int) = File(home(major), ".minehost-runtime")

    fun isInstalled(major: Int): Boolean = libJvm(major).isFile && marker(major).isFile

    fun installed(): List<JavaRuntime> =
        JavaRequirements.supportedMajors().map { major ->
            JavaRuntime(
                major = major,
                home = home(major),
                libJvm = libJvm(major),
                installed = isInstalled(major),
                bytes = if (isInstalled(major)) home(major).walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0,
            )
        }

    suspend fun ensureInstalled(
        major: Int,
        onProgress: suspend (String, Float?) -> Unit = { _, _ -> },
    ): JavaRuntime = withContext(Dispatchers.IO) {
        if (isInstalled(major)) return@withContext JavaRuntime(major, home(major), libJvm(major), true, sizeOf(home(major)))
        val assetName = "runtimes/jre$major-android-arm64.tar.xz"
        val assets = context.assets.list("runtimes")?.toList() ?: emptyList()
        if (assetName.substringAfter('/') !in assets) {
            throw IOException("Java $major runtime is not bundled. Import a compatible Android ARM64 runtime in Settings.")
        }

        onProgress("Preparing Java $major runtime…", 0f)
        val dir = home(major)
        if (dir.exists()) dir.deleteRecursively()
        dir.mkdirs()

        val available = runCatching { StatFs(context.filesDir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
        if (available < 220L * 1024 * 1024) {
            throw IOException("Not enough storage. About 220 MB is required to unpack Java $major.")
        }

        val temp = File(context.cacheDir, "jre$major.extract")
        if (temp.exists()) temp.deleteRecursively()
        temp.mkdirs()
        try {
            val archiveBytes = runCatching { context.assets.openFd(assetName).use { it.length } }.getOrDefault(0L)
            context.assets.open(assetName).use { raw ->
                val counting = CountingInputStream(BufferedInputStream(raw, 1 shl 16))
                extractTarXz(counting, archiveBytes, temp) { fraction ->
                    onProgress("Unpacking Java $major runtime…", fraction * 0.9f)
                }
            }
            onProgress("Installing JVM library…", 0.94f)
            val nativeDir = File(context.applicationInfo.nativeLibraryDir)
            val packaged = File(nativeDir, "libjvm$major.so")
            if (!packaged.isFile) throw IOException("libjvm$major.so is missing from this APK (arm64-v8a required)")
            val target = findLibJvm(temp)
                ?: File(temp, if (major == 8) "lib/aarch64/server/libjvm.so" else "lib/server/libjvm.so")
            target.parentFile?.mkdirs()
            packaged.copyTo(target, overwrite = true)

            // Move into place only after a complete extraction.
            temp.renameTo(dir).let { moved ->
                if (!moved) {
                    temp.copyRecursively(dir, overwrite = true)
                    temp.deleteRecursively()
                }
            }
            marker(major).writeText("major=$major\ninstalled=${System.currentTimeMillis()}\n")
            onProgress("Java $major ready", 1f)
            JavaRuntime(major, home(major), libJvm(major), true, sizeOf(home(major)))
        } catch (e: Exception) {
            dir.deleteRecursively()
            temp.deleteRecursively()
            throw e
        }
    }

    suspend fun delete(major: Int): Boolean = withContext(Dispatchers.IO) {
        home(major).deleteRecursively()
    }

    /**
     * Import a custom Android/bionic runtime ZIP containing lib/server/libjvm.so.
     * Standard desktop Linux JREs are not executable on Android and will be
     * rejected later by the JVM loader.
     */
    suspend fun importZip(uri: Uri, major: Int): JavaRuntime = withContext(Dispatchers.IO) {
        val dir = home(major)
        val temp = File(context.cacheDir, "import-jre$major")
        if (temp.exists()) temp.deleteRecursively()
        temp.mkdirs()
        try {
            context.contentResolver.openInputStream(uri)?.use { raw ->
                ZipInputStream(BufferedInputStream(raw)).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        val name = entry.name.replace('\\', '/').removePrefix("./")
                        if (!entry.isDirectory && name.isNotBlank()) {
                            val output = File(temp, name)
                            if (!output.canonicalPath.startsWith(temp.canonicalPath + File.separator)) {
                                throw IOException("Unsafe path in runtime archive: $name")
                            }
                            output.parentFile?.mkdirs()
                            output.outputStream().use { zip.copyTo(it) }
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
            } ?: throw IOException("Could not open the selected archive")
            if (findLibJvm(temp) == null) {
                throw IOException("This ZIP does not contain lib/server/libjvm.so. Use an Android ARM64 JRE.")
            }
            if (dir.exists()) dir.deleteRecursively()
            if (!temp.renameTo(dir)) {
                temp.copyRecursively(dir, overwrite = true)
                temp.deleteRecursively()
            }
            marker(major).writeText("major=$major\nimported=${System.currentTimeMillis()}\n")
            JavaRuntime(major, dir, libJvm(major), true, sizeOf(dir))
        } catch (e: Exception) {
            temp.deleteRecursively()
            throw e
        }
    }

    private suspend fun extractTarXz(
        input: CountingInputStream,
        totalBytes: Long,
        target: File,
        onProgress: suspend (Float) -> Unit,
    ) {
        var lastPercent = -1
        TarArchiveInputStream(XZCompressorInputStream(input)).use { tar ->
            var entry = tar.nextEntry
            while (entry != null) {
                val name = entry.name.replace('\\', '/').removePrefix("./")
                if (!entry.isDirectory && name.isNotBlank()) {
                    val output = File(target, name)
                    if (!output.canonicalPath.startsWith(target.canonicalPath + File.separator)) {
                        throw IOException("Unsafe path in runtime archive: $name")
                    }
                    if (!entry.isSymbolicLink && !entry.isLink) {
                        output.parentFile?.mkdirs()
                        output.outputStream().buffered().use { tar.copyTo(it) }
                        if (output.name.endsWith(".so") || name.contains("/lib/")) {
                            output.setReadable(true, false)
                        }
                    }
                }
                if (totalBytes > 0) {
                    val percent = (input.count * 100 / totalBytes).toInt().coerceIn(0, 100)
                    if (percent != lastPercent) {
                        lastPercent = percent
                        onProgress((percent / 100f).coerceIn(0f, 1f))
                    }
                }
                entry = tar.nextEntry
            }
        }
    }

    private fun findLibJvm(dir: File): File? {
        val modern = File(dir, "lib/server/libjvm.so")
        if (modern.isFile) return modern
        return dir.walkTopDown().firstOrNull {
            it.isFile && it.name == "libjvm.so" && it.parentFile?.name == "server"
        }
    }

    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        var count: Long = 0L
            private set

        override fun read(): Int {
            val value = super.read()
            if (value >= 0) count++
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val read = super.read(b, off, len)
            if (read > 0) count += read
            return read
        }
    }

    private fun sizeOf(dir: File): Long =
        if (!dir.exists()) 0 else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}
