package com.minehost.mobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.minehost.mobile.BuildConfig
import com.minehost.mobile.core.update.AppUpdater

/**
 * Shown once when a launch check finds a newer release. The Settings screen
 * reuses the same [AppUpdater] state for a manual check.
 */
@Composable
fun UpdateDialogHost(updater: AppUpdater) {
    val state by updater.state.collectAsStateWithLifecycle()
    val info = state.available
    if (info == null || state.dialogDismissed) return

    AlertDialog(
        onDismissRequest = { if (!state.downloading) updater.dismiss() },
        title = { Text("Update available") },
        text = {
            Column {
                Text(
                    "MineHost ${info.version} is ready. You have ${BuildConfig.VERSION_NAME}.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                val summary = info.notes
                    .lineSequence()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("#") }
                    .take(3)
                    .toList()
                if (summary.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    summary.forEach { line ->
                        Text(
                            line.removePrefix("- ").removePrefix("* ").take(160),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (state.downloading) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = { state.progress ?: 0f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (state.progress != null) {
                            "Downloading… ${((state.progress ?: 0f) * 100).toInt()}%"
                        } else {
                            "Downloading…"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                state.error?.let { message ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Android will ask you to confirm the install. Your servers and worlds are kept.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (state.apk != null) updater.installDownloaded() else updater.downloadAndInstall()
                },
                enabled = !state.downloading,
            ) {
                Text(
                    when {
                        state.downloading -> "Downloading…"
                        state.apk != null -> "Install"
                        else -> "Update"
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = { updater.dismiss() }, enabled = !state.downloading) {
                Text("Later")
            }
        },
    )
}
