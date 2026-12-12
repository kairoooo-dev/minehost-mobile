package com.minehost.mobile.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.minehost.mobile.BuildConfig
import com.minehost.mobile.core.net.Network
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File

data class UpdateInfo(
    val version: String,
    val tag: String,
    val notes: String,
    val downloadUrl: String,
    val sizeBytes: Long?,
    val pageUrl: String,
)

data class UpdateState(
    val checking: Boolean = false,
    val available: UpdateInfo? = null,
    val error: String? = null,
    val downloading: Boolean = false,
    val progress: Float? = null,
    val apk: File? = null,
    val permissionNeeded: Boolean = false,
    val upToDateNotice: Boolean = false,
    val dialogDismissed: Boolean = false,
)

/**
 * Self-updater backed by the project's GitHub Releases. It only ever installs
 * an APK that the release publishes for the same application id, and Android
 * still shows its own installer confirmation before anything is replaced.
 */
class AppUpdater(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    fun dismiss() = _state.update { it.copy(dialogDismissed = true, error = null, upToDateNotice = false) }

    fun clearError() = _state.update { it.copy(error = null) }

    fun check(manual: Boolean = false) {
        if (_state.value.checking || _state.value.downloading) return
        scope.launch {
            _state.update { it.copy(checking = true, error = null, upToDateNotice = false, permissionNeeded = false) }
            runCatching { fetchLatest() }
                .onSuccess { info ->
                    _state.update { current ->
                        if (info != null && isNewer(info.version, BuildConfig.VERSION_NAME)) {
                            current.copy(checking = false, available = info, dialogDismissed = false)
                        } else {
                            current.copy(
                                checking = false,
                                available = null,
                                upToDateNotice = manual,
                                dialogDismissed = true,
                            )
                        }
                    }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            checking = false,
                            error = if (manual) error.message ?: "Could not check for updates" else null,
                        )
                    }
                }
        }
    }

    /** Downloads the update, then hands it to Android's package installer. */
    fun downloadAndInstall() {
        val info = _state.value.available ?: return
        if (_state.value.downloading) return
        if (!canInstallPackages()) {
            _state.update {
                it.copy(
                    permissionNeeded = true,
                    error = "Allow MineHost to install unknown apps, then tap Update again.",
                )
            }
            openInstallPermission()
            return
        }
        scope.launch {
            _state.update { it.copy(downloading = true, progress = 0f, error = null, permissionNeeded = false) }
            runCatching {
                val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                dir.listFiles()?.forEach { runCatching { it.delete() } }
                val target = File(dir, "MineHostMobile-${info.version}-arm64.apk")
                Network.download(info.downloadUrl, target) { done, total ->
                    _state.update {
                        it.copy(progress = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null)
                    }
                }
                target
            }.onSuccess { apk ->
                withContext(Dispatchers.Main) {
                    _state.update { it.copy(downloading = false, progress = null, apk = apk) }
                    launchInstaller(apk)
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(
                        downloading = false,
                        progress = null,
                        error = error.message ?: "Could not download the update",
                    )
                }
            }
        }
    }

    /** Retries installing an APK that was already downloaded. */
    fun installDownloaded() {
        val apk = _state.value.apk ?: return
        if (!canInstallPackages()) {
            _state.update {
                it.copy(
                    permissionNeeded = true,
                    error = "Allow MineHost to install unknown apps, then tap Install again.",
                )
            }
            openInstallPermission()
            return
        }
        launchInstaller(apk)
    }

    private suspend fun fetchLatest(): UpdateInfo? {
        val root = Network.getJsonObject("https://api.github.com/repos/$REPOSITORY/releases/latest")
        val tag = root["tag_name"]?.jsonPrimitive?.contentOrNull ?: return null
        val version = tag.trim().removePrefix("v")
        val apk = root["assets"]?.jsonArray
            ?.map { it.jsonObject }
            ?.firstOrNull {
                val name = it["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                name.endsWith(".apk", ignoreCase = true)
            } ?: return null
        val url = apk["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: return null
        return UpdateInfo(
            version = version,
            tag = tag,
            notes = root["body"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            downloadUrl = url,
            sizeBytes = apk["size"]?.jsonPrimitive?.longOrNull,
            pageUrl = root["html_url"]?.jsonPrimitive?.contentOrNull
                ?: "https://github.com/$REPOSITORY/releases",
        )
    }

    private fun launchInstaller(apk: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure { error ->
            _state.update { it.copy(error = error.message ?: "Could not open the Android installer") }
        }
    }

    private fun canInstallPackages(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    private fun openInstallPermission() {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    companion object {
        private const val REPOSITORY = "kairoooo-dev/minehost-mobile"

        /** Compares dotted numeric versions; suffixes such as -debug are ignored. */
        fun isNewer(latest: String, current: String): Boolean {
            fun parts(value: String): List<Int> =
                value.trim().removePrefix("v")
                    .split('.', '-', '+', '_')
                    .mapNotNull { it.toIntOrNull() }
            val a = parts(latest)
            val b = parts(current)
            for (index in 0 until maxOf(a.size, b.size)) {
                val left = a.getOrElse(index) { 0 }
                val right = b.getOrElse(index) { 0 }
                if (left != right) return left > right
            }
            return false
        }
    }
}
