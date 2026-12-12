package com.minehost.mobile.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.minehost.mobile.AppContainer
import com.minehost.mobile.BuildConfig
import com.minehost.mobile.data.AppSettings
import com.minehost.mobile.ui.AppViewModelFactory
import com.minehost.mobile.ui.SectionCard
import com.minehost.mobile.ui.memoryWarning

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(container: AppContainer) {
    val viewModel: SettingsViewModel = viewModel(factory = AppViewModelFactory(container))
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val updateState by container.updater.state.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    var notificationsGranted by remember { mutableStateOf(hasNotificationPermission(context)) }
    var ignoringBattery by remember { mutableStateOf(isIgnoringBattery(context)) }
    var ramDraft by remember(settings.defaultRamMb) { mutableStateOf(settings.defaultRamMb) }
    var portText by remember(settings.consoleBridgePort) { mutableStateOf(settings.consoleBridgePort.toString()) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsGranted = granted
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        notificationsGranted = hasNotificationPermission(context)
        ignoringBattery = isIgnoringBattery(context)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = {
                    Column {
                        Text("Settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "Notifications, performance and developer tools",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("notifications") {
                SectionCard(title = "Notifications", subtitle = "Android requires a persistent notification while a server runs.") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.Notifications,
                            contentDescription = null,
                            tint = if (notificationsGranted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (notificationsGranted) "Notifications allowed" else "Notifications blocked",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                if (notificationsGranted) {
                                    "The foreground service notification shows status and player count."
                                } else {
                                    "Android 13+ needs POST_NOTIFICATIONS for the server foreground service."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (notificationsGranted) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        } else {
                            Button(
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        openNotificationSettings(context)
                                    }
                                },
                            ) { Text("Allow") }
                        }
                    }
                    if (!notificationsGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Text(
                            "If Android no longer shows the prompt, open the system notification settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        Button(
                            onClick = { openNotificationSettings(context) },
                            modifier = Modifier.padding(top = 6.dp),
                        ) { Text("Open notification settings") }
                    }
                }
            }

            item("battery") {
                SectionCard(title = "Battery optimisation") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.BatterySaver,
                            contentDescription = null,
                            tint = if (ignoringBattery) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (ignoringBattery) "Unrestricted" else "Optimised by Android",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                "MineHost holds a wake lock and a Wi-Fi lock while a server runs. Exempting the app reduces the chance Android freezes it when the screen is off.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (!ignoringBattery) {
                        Button(
                            onClick = { requestIgnoreBattery(context) },
                            modifier = Modifier.padding(top = 10.dp),
                        ) { Text("Request exemption") }
                    }
                }
            }

            item("performance") {
                SectionCard(title = "Performance") {
                    SettingRow(
                        title = "Keep the screen on",
                        supporting = "Prevents the display from sleeping while the app is open.",
                        checked = settings.keepScreenOn,
                        onChange = viewModel::setKeepScreenOn,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("Default server memory", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "$ramDraft MB",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val maxRam = minOf(12_288, maxOf(2048, viewModel.deviceRamMb()))
                    Slider(
                        value = ramDraft.toFloat().coerceIn(512f, maxRam.toFloat()),
                        onValueChange = { ramDraft = it.toInt() },
                        onValueChangeFinished = { viewModel.setDefaultRamMb(ramDraft) },
                        valueRange = 512f..maxRam.toFloat(),
                        steps = ((maxRam - 512) / 256).coerceAtLeast(1) - 1,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1024, 2048, 4096, 8192).filter { it <= maxRam }.forEach { preset ->
                            FilterChip(
                                selected = ramDraft == preset,
                                onClick = {
                                    ramDraft = preset
                                    viewModel.setDefaultRamMb(preset)
                                },
                                label = { Text("${preset / 1024} GB") },
                            )
                        }
                    }
                    memoryWarning(ramDraft, viewModel.deviceRamMb())?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    Text(
                        "Device memory: ${viewModel.deviceRamMb()} MB. The wizard starts from this heap size.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item("bridge") {
                SectionCard(title = "Local console bridge", subtitle = "Optional WebSocket endpoint for desktop tooling.") {
                    SettingRow(
                        title = "Enable WebSocket bridge",
                        supporting = "Binds only to 127.0.0.1, so other devices cannot connect.",
                        checked = settings.consoleBridgeEnabled,
                        onChange = viewModel::setConsoleBridgeEnabled,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { value ->
                            val digits = value.filter(Char::isDigit).take(5)
                            portText = digits
                            digits.toIntOrNull()?.takeIf { it in 1024..65535 }?.let(viewModel::setConsoleBridgePort)
                        },
                        label = { Text("Bridge port") },
                        supportingText = {
                            Text(
                                if (settings.consoleBridgeEnabled) {
                                    "ws://127.0.0.1:${settings.consoleBridgePort} · JSON {\"command\":\"list\"} or a raw command"
                                } else {
                                    "Enable the bridge to start listening."
                                },
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "The bridge is a developer convenience; the in-app console works without it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item("updates") {
                SectionCard(
                    title = "App updates",
                    subtitle = "MineHost can fetch the newest release and install it over this version.",
                ) {
                    SettingRow(
                        title = "Check for updates on launch",
                        supporting = "Queries the public GitHub Releases API. No account required.",
                        checked = settings.autoUpdateCheck,
                        onChange = viewModel::setAutoUpdateCheck,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Installed version", style = MaterialTheme.typography.titleSmall)
                            Text(
                                BuildConfig.VERSION_NAME,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (updateState.checking) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Button(onClick = { container.updater.check(manual = true) }) { Text("Check now") }
                        }
                    }
                    val available = updateState.available
                    if (available != null) {
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    "Update available · ${available.version}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                val summary = available.notes
                                    .lineSequence()
                                    .map { it.trim() }
                                    .firstOrNull { it.isNotBlank() }
                                Text(
                                    summary?.take(180) ?: "A newer MineHost build is available.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(8.dp))
                                when {
                                    updateState.downloading -> {
                                        LinearProgressIndicator(
                                            progress = { updateState.progress ?: 0f },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            if (updateState.progress != null) {
                                                "Downloading… ${((updateState.progress ?: 0f) * 100).toInt()}%"
                                            } else {
                                                "Downloading…"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    updateState.apk != null -> {
                                        Button(onClick = { container.updater.installDownloaded() }) {
                                            Text("Install update")
                                        }
                                    }
                                    else -> {
                                        Button(onClick = { container.updater.downloadAndInstall() }) {
                                            Text("Download & install")
                                        }
                                    }
                                }
                            }
                        }
                    }
                    updateState.error?.let { message ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (updateState.upToDateNotice && updateState.available == null && !updateState.checking) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "You're on the latest version.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Android shows its own confirmation before replacing the app. Servers and worlds stay on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item("about") {
                SectionCard(title = "About MineHost") {
                    Text("MineHost Mobile ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Runs Minecraft Java Edition servers natively on ARM64 Android using an embedded JVM.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    InfoRow("Package", BuildConfig.APPLICATION_ID)
                    InfoRow("ABI", "arm64-v8a")
                    InfoRow("Android", "10+ (minSdk 29, targetSdk 35)")
                    InfoRow("Java runtimes", "8 · 17 · 21 · 25")
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "OpenJDK Android builds: AngelAuraMC angelauramc-openjdk-build (PojavLauncher lineage), GPLv2 with Classpath Exception. Minecraft server software belongs to Mojang, PaperMC, PurpurMC, SpigotMC, FabricMC, Forge, NeoForged and their respective authors. MineHost is not affiliated with Mojang or Microsoft. You must accept the Minecraft EULA to run a server.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingRow(
    title: String,
    supporting: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(110.dp),
        )
        Text(value, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
    }
}

private fun hasNotificationPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
}

private fun isIgnoringBattery(context: Context): Boolean {
    val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
    return power.isIgnoringBatteryOptimizations(context.packageName)
}

private fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    runCatching { context.startActivity(intent) }
}

private fun requestIgnoreBattery(context: Context) {
    val direct = Intent(
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.parse("package:${context.packageName}"),
    )
    val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    runCatching { context.startActivity(direct) }
        .onFailure { runCatching { context.startActivity(fallback) } }
}
