package com.minehost.mobile.ui.server

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Square
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.minehost.mobile.AppContainer
import com.minehost.mobile.core.db.ServerEntity
import com.minehost.mobile.core.model.ServerSoftware
import com.minehost.mobile.core.model.ServerStatus
import com.minehost.mobile.core.net.PlayitTunnel
import com.minehost.mobile.core.net.PublicIp
import com.minehost.mobile.core.server.ConsoleLine
import com.minehost.mobile.core.server.RuntimeSnapshot
import com.minehost.mobile.ui.AppViewModelFactory
import com.minehost.mobile.ui.KeyValueRow
import com.minehost.mobile.ui.SectionCard
import com.minehost.mobile.ui.StatTile
import com.minehost.mobile.ui.GaugeRing
import com.minehost.mobile.ui.PanelHeader
import com.minehost.mobile.ui.PanelSurface
import com.minehost.mobile.ui.StatusBadge
import com.minehost.mobile.ui.formatPercent
import com.minehost.mobile.ui.formatRate
import com.minehost.mobile.ui.formatUptime
import com.minehost.mobile.ui.statusColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerDashboardScreen(
    container: AppContainer,
    serverId: Long,
    onBack: () -> Unit,
    onConsole: () -> Unit,
    onPlugins: () -> Unit,
    onSettings: () -> Unit,
    onDeleted: () -> Unit,
) {
    val viewModel: ServerViewModel = viewModel(
        key = "server-$serverId",
        factory = AppViewModelFactory(container, serverId),
    )
    val server by viewModel.server.collectAsStateWithLifecycle()
    val runtime by viewModel.runtime.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val publicIp by viewModel.publicIp.collectAsStateWithLifecycle()
    val publicIpLoading by viewModel.publicIpLoading.collectAsStateWithLifecycle()
    val upnpBusy by viewModel.upnpBusy.collectAsStateWithLifecycle()
    val upnpMapped by viewModel.upnpMapped.collectAsStateWithLifecycle()
    val upnpMessage by viewModel.upnpMessage.collectAsStateWithLifecycle()
    val playitBusy by viewModel.playitBusy.collectAsStateWithLifecycle()
    val playitClaim = remember(logs) {
        logs.asReversed().firstNotNullOfOrNull { PlayitTunnel.claimLink(it.text) }
    }
    val playitAddress = remember(logs) {
        logs.asReversed().firstNotNullOfOrNull { PlayitTunnel.publicAddress(it.text) }
    }
    val playitInstalled = server?.let { PlayitTunnel.isInstalled(container.files, it) } == true
    val lanAddress = remember { container.files.lanAddress() }
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmKill by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val content = withContext(Dispatchers.IO) {
                    runCatching { container.files.consoleLog(serverId).readText() }
                        .getOrElse { logs.joinToString("\n") { it.text } }
                }
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(content.toByteArray(Charsets.UTF_8))
                        }
                    }
                }.onSuccess {
                    snackbar.showSnackbar("Console log exported")
                }.onFailure {
                    snackbar.showSnackbar("Could not export the log")
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.message.collect { message ->
            if (message != null) {
                snackbar.showSnackbar(message)
                viewModel.consumeMessage()
            }
        }
    }

    val entity = server
    val status = if (runtime.serverId == serverId && runtime.status != ServerStatus.STOPPED) {
        runtime.status
    } else {
        entity?.status ?: ServerStatus.STOPPED
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Text(
                            entity?.name ?: "Server",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            entity?.let { "${ServerSoftware.fromKey(it.software).displayName} ${it.mcVersion}" }.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onConsole) {
                        Icon(Icons.Rounded.Terminal, contentDescription = "Console")
                    }
                    IconButton(onClick = onPlugins) {
                        Icon(Icons.Rounded.Extension, contentDescription = "Plugins")
                    }
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Server settings")
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "More")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Export console log") },
                                leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    exportLauncher.launch("${entity?.name ?: "server"}-console.log")
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Delete server") },
                                leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                                onClick = { menuOpen = false; confirmDelete = true },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (entity == null) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("hero") {
                StatusHero(
                    server = entity,
                    runtime = runtime,
                    status = status,
                    busy = busy,
                    address = viewModel.address(entity.port),
                    onStart = viewModel::start,
                    onStop = viewModel::stop,
                    onRestart = viewModel::restart,
                    onKill = { confirmKill = true },
                    onCopyAddress = {
                        clipboard.setText(AnnotatedString(viewModel.address(entity.port)))
                        scope.launch { snackbar.showSnackbar("Server address copied") }
                    },
                )
            }

            if (!entity.eulaAccepted) {
                item("eula") {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Warning, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("EULA not accepted", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "The server will not start until you accept Mojang's EULA.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            TextButton(onClick = viewModel::acceptEula) { Text("Accept") }
                        }
                    }
                }
            }

            item("public-access") {
                PublicAccessCard(
                    server = entity,
                    lanAddress = lanAddress,
                    publicIp = publicIp,
                    loading = publicIpLoading,
                    upnpBusy = upnpBusy,
                    upnpMapped = upnpMapped,
                    upnpMessage = upnpMessage,
                    onRefresh = { viewModel.refreshPublicIp(true) },
                    onMap = viewModel::mapPublicPort,
                    onUnmap = viewModel::unmapPublicPort,
                    onDismissMessage = viewModel::clearUpnpMessage,
                    playitBusy = playitBusy,
                    playitInstalled = playitInstalled,
                    playitClaim = playitClaim,
                    playitAddress = playitAddress,
                    onInstallPlayit = viewModel::installPlayit,
                    onOpenUrl = { url ->
                        if (url != null) {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }.onFailure {
                                scope.launch { snackbar.showSnackbar("Could not open the link") }
                            }
                        }
                    },
                    onCopyPlayit = {
                        if (playitAddress != null) {
                            clipboard.setText(AnnotatedString(playitAddress))
                            scope.launch { snackbar.showSnackbar("Public name copied") }
                        }
                    },
                    onCopy = {
                        val address = if (publicIp != null) "$publicIp:${entity.port}" else "$lanAddress:${entity.port}"
                        clipboard.setText(AnnotatedString(address))
                        scope.launch { snackbar.showSnackbar("Join address copied") }
                    },
                )
            }

            if (status == ServerStatus.INSTALLING) {
                item("progress") {
                    SectionCard(
                        title = "Installing",
                        subtitle = runtime.detail.ifBlank { "Downloading and preparing server files" },
                    ) {
                        val progress = runtime.installProgress
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = { progress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "${(progress * 100).toInt()}%",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Keep MineHost open on the first run. Android grants a foreground service, but setup can take a few minutes on slower devices.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item("stats") {
                StatsGrid(server = entity, runtime = runtime, status = status)
            }

            if (runtime.playerNames.isNotEmpty()) {
                item("players") {
                    SectionCard(title = "Players online", subtitle = "${runtime.playerNames.size} connected") {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            runtime.playerNames.forEach { name ->
                                AssistChip(onClick = {}, label = { Text(name) })
                            }
                        }
                    }
                }
            }

            item("console") {
                ConsolePreview(
                    logs = logs,
                    onOpen = onConsole,
                )
            }

            item("info") {
                ServerInfoCard(
                    server = entity,
                    address = viewModel.address(entity.port),
                    directory = viewModel.directory(),
                )
            }

            item("danger") {
                SectionCard(
                    title = "Danger zone",
                    subtitle = "Stop the server before making destructive changes.",
                ) {
                    OutlinedButton(
                        onClick = { confirmDelete = true },
                        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Delete server and files")
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${entity?.name ?: "server"}?") },
            text = { Text("The server folder, worlds, plugins and logs will be permanently deleted. This cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        viewModel.delete(onDeleted)
                    },
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }

    if (confirmKill) {
        AlertDialog(
            onDismissRequest = { confirmKill = false },
            title = { Text("Force kill the server?") },
            text = { Text("The JVM is terminated immediately. The world may not be saved and chunks can be corrupted. Use Stop unless the server is frozen.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmKill = false
                        viewModel.kill()
                    },
                ) { Text("Kill", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmKill = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun StatusHero(
    server: ServerEntity,
    runtime: RuntimeSnapshot,
    status: ServerStatus,
    busy: Boolean,
    address: String,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onRestart: () -> Unit,
    onKill: () -> Unit,
    onCopyAddress: () -> Unit,
) {
    val accent = statusColor(status)
    Card(
        colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.10f)),
        shape = RoundedCornerShape(24.dp),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(server.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        runtime.detail.ifBlank { status.label },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusBadge(status)
            }
            Spacer(Modifier.height(12.dp))
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Join address", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            address,
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    IconButton(onClick = onCopyAddress) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy address")
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    status == ServerStatus.RUNNING || status == ServerStatus.STARTING || status == ServerStatus.STOPPING -> {
                        Button(onClick = onStop, enabled = !busy && status != ServerStatus.STOPPING) {
                            Icon(Icons.Rounded.Square, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Stop")
                        }
                        FilledTonalButton(onClick = onRestart, enabled = !busy) {
                            Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Restart")
                        }
                        OutlinedButton(onClick = onKill, enabled = !busy) {
                            Text("Kill", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    status == ServerStatus.INSTALLING -> {
                        FilledTonalButton(onClick = onKill, enabled = !busy) {
                            Text("Cancel install", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    else -> {
                        Button(onClick = onStart, enabled = !busy) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (server.status == ServerStatus.NOT_INSTALLED) "Install & start" else "Start server")
                        }
                        if (status == ServerStatus.ERROR) {
                            FilledTonalButton(onClick = onRestart, enabled = !busy) {
                                Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Retry")
                            }
                        }
                    }
                }
            }
            if (busy) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun StatsGrid(server: ServerEntity, runtime: RuntimeSnapshot, status: ServerStatus) {
    val stats = runtime.stats
    val active = status == ServerStatus.RUNNING || status == ServerStatus.STARTING ||
        status == ServerStatus.STOPPING || status == ServerStatus.ERROR
    val tpsText = stats.tps?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: "—"
    val memoryMax = if (stats.memoryMaxMb > 0) stats.memoryMaxMb else server.ramMb
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PanelSurface(modifier = Modifier.fillMaxWidth(), accent = statusColor(status)) {
            PanelHeader(
                icon = Icons.Rounded.Speed,
                title = "Resources",
                subtitle = if (active) "Live usage from this server" else "Start the server to see live usage",
                tint = statusColor(status),
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GaugeRing(
                    fraction = if (active) ((stats.tps ?: 20f) / 20f) else 0f,
                    label = "TPS",
                    value = if (active) tpsText else "—",
                    tint = MaterialTheme.colorScheme.primary,
                )
                GaugeRing(
                    fraction = if (active && memoryMax > 0) stats.memoryUsedMb.toFloat() / memoryMax else 0f,
                    label = "RAM",
                    value = if (active) "${stats.memoryUsedMb}" else "—",
                    tint = MaterialTheme.colorScheme.secondary,
                )
                GaugeRing(
                    fraction = if (active) stats.cpuPercent / 100f else 0f,
                    label = "CPU",
                    value = if (active) formatPercent(stats.cpuPercent) else "—",
                    tint = MaterialTheme.colorScheme.tertiary,
                )
            }
            if (active) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Heap limit $memoryMax MB · ${formatUptime(stats.uptimeMs)} uptime",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                icon = Icons.Rounded.Speed,
                label = "TPS",
                value = if (active) tpsText else "—",
                supporting = "Target 20.0",
                modifier = Modifier.weight(1f),
            )
            StatTile(
                icon = Icons.Rounded.Memory,
                label = "Heap",
                value = if (active) "${stats.memoryUsedMb} MB" else "—",
                supporting = "Max ${memoryMax} MB",
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                icon = Icons.Rounded.Speed,
                label = "CPU",
                value = if (active) formatPercent(stats.cpuPercent) else "—",
                supporting = "Process usage",
                modifier = Modifier.weight(1f),
            )
            StatTile(
                icon = Icons.Rounded.People,
                label = "Players",
                value = if (active) "${stats.onlinePlayers}/${stats.maxPlayers.coerceAtLeast(server.maxPlayers)}" else "—",
                supporting = "Online now",
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                icon = Icons.Rounded.Schedule,
                label = "Uptime",
                value = if (active) formatUptime(stats.uptimeMs) else "—",
                supporting = "Since launch",
                modifier = Modifier.weight(1f),
            )
            StatTile(
                icon = Icons.Rounded.Thermostat,
                label = "Battery temp",
                value = stats.temperatureC?.let { String.format(java.util.Locale.US, "%.1f °C", it) } ?: "—",
                supporting = "Device sensor",
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                icon = Icons.Rounded.ArrowDownward,
                label = "Download",
                value = if (active) formatRate(stats.networkInBytesPerSec) else "—",
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.weight(1f),
            )
            StatTile(
                icon = Icons.Rounded.ArrowUpward,
                label = "Upload",
                value = if (active) formatRate(stats.networkOutBytesPerSec) else "—",
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ConsolePreview(logs: List<ConsoleLine>, onOpen: () -> Unit) {
    SectionCard(
        title = "Console",
        subtitle = if (logs.isEmpty()) "No output yet" else "Last ${minOf(logs.size, 8)} lines",
        trailing = {
            TextButton(onClick = onOpen) { Text("Open") }
        },
    ) {
        Surface(
            color = Color(0xFF060907),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                if (logs.isEmpty()) {
                    Text(
                        "Console output appears here after the JVM starts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF7F8C84),
                        fontFamily = FontFamily.Monospace,
                    )
                } else {
                    logs.takeLast(8).forEach { line ->
                        Text(
                            line.text,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = when (line.stream) {
                                "stderr" -> MaterialTheme.colorScheme.error
                                "system" -> MaterialTheme.colorScheme.primary
                                "command" -> MaterialTheme.colorScheme.secondary
                                else -> Color(0xFFD5E2D9)
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PublicAccessCard(
    server: ServerEntity,
    lanAddress: String,
    publicIp: String?,
    loading: Boolean,
    upnpBusy: Boolean,
    upnpMapped: Boolean,
    upnpMessage: String?,
    onRefresh: () -> Unit,
    onMap: () -> Unit,
    onUnmap: () -> Unit,
    onDismissMessage: () -> Unit,
    playitBusy: Boolean,
    playitInstalled: Boolean,
    playitClaim: String?,
    playitAddress: String?,
    onInstallPlayit: () -> Unit,
    onOpenUrl: (String?) -> Unit,
    onCopyPlayit: () -> Unit,
    onCopy: () -> Unit,
) {
    val cgnat = PublicIp.isCarrierGradeNat(publicIp)
    val routable = PublicIp.isPubliclyRoutable(publicIp)
    val accent = when {
        routable -> MaterialTheme.colorScheme.primary
        cgnat -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val statusLabel = when {
        loading && publicIp == null -> "Checking…"
        publicIp == null -> "Not detected"
        cgnat -> "Carrier-grade NAT"
        routable -> "Public IPv4"
        else -> "Private address"
    }
    val explanation = when {
        loading && publicIp == null -> "Asking a public echo service for this network's address."
        publicIp == null -> "Could not detect a public address. Check the internet connection and retry."
        cgnat -> "This connection shares one public address with many carrier customers (100.64.0.0/10). Inbound port forwarding cannot work. Use a tunnel such as playit.gg or Tailscale, or ask your carrier for a public IPv4 address."
        !routable -> "The detected address is private, so there is no public address on this connection. Port forwarding will not make the server reachable from the internet."
        else -> "Your public address is $publicIp. Friends type ${publicIp}:${server.port} in Minecraft and they can join from any network, not only your Wi-Fi. First open TCP port ${server.port} on your router and send it to $lanAddress:${server.port}. The button below does this for you on most routers."
    }

    SectionCard(
        title = "Join from anywhere",
        subtitle = if (routable) "Friends use your public IP address" else "Your public IP address",
        trailing = {
            if (loading) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Public, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = publicIp ?: "—",
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (publicIp != null) "$publicIp:${server.port}" else "LAN: $lanAddress:${server.port}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = FontFamily.Monospace,
                )
            }
            Surface(
                color = accent.copy(alpha = 0.14f),
                contentColor = accent,
                shape = RoundedCornerShape(50),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.size(6.dp).background(accent, RoundedCornerShape(50)))
                    Spacer(Modifier.width(6.dp))
                    Text(statusLabel, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            explanation,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (upnpMessage != null) {
            Spacer(Modifier.height(8.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Router, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(upnpMessage, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismissMessage) { Text("Dismiss") }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onCopy) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (routable) "Copy join address" else "Copy LAN address")
            }
            TextButton(onClick = onRefresh, enabled = !loading) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Refresh")
            }
        }
        if (routable) {
            Spacer(Modifier.height(4.dp))
            Button(onClick = if (upnpMapped) onUnmap else onMap, enabled = !upnpBusy) {
                if (upnpBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                } else {
                    Icon(Icons.Rounded.Router, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (upnpMapped) "Remove UPnP mapping" else "Map port with UPnP")
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Each server needs its own port. This server uses port ${server.port}. If UPnP is off, forward TCP ${server.port} to $lanAddress:${server.port} in your router. Keep the phone on that router's Wi-Fi while friends play.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
        )
        Spacer(Modifier.height(14.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))
        Text(
            "No public IP? Use a free tunnel (playit.gg)",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            "Friends can join from any Wi-Fi, anywhere. They can use mobile data too. This is a tunnel, so your router needs no change and carrier NAT does not matter.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (playitAddress != null) {
            Spacer(Modifier.height(8.dp))
            Surface(
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                contentColor = MaterialTheme.colorScheme.primary,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        playitAddress,
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(onClick = onCopyPlayit) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy public name", modifier = Modifier.size(18.dp))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Give this name to your friends. It works from any network, not only your Wi-Fi. The name works only while this server runs.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
            )
        } else if (playitClaim != null) {
            Spacer(Modifier.height(8.dp))
            Button(onClick = { onOpenUrl(playitClaim) }) {
                Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Claim this server")
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Sign in at playit.gg and approve this server. The app shows the public name here when the server prints it.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
            )
        } else {
            Spacer(Modifier.height(8.dp))
            Button(onClick = onInstallPlayit, enabled = !playitBusy) {
                if (playitBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                } else {
                    Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (playitInstalled) "Reinstall tunnel" else "Add a public name")
            }
            if (playitInstalled) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Restart the server. The console shows the claim link after about 30 seconds.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}

@Composable
private fun ServerInfoCard(server: ServerEntity, address: String, directory: String) {
    val software = ServerSoftware.fromKey(server.software)
    SectionCard(title = "Server details") {
        KeyValueRow("Software", software.displayName)
        KeyValueRow("Minecraft", server.mcVersion)
        KeyValueRow("Build", server.buildLabel.ifBlank { server.buildId.ifBlank { "—" } })
        KeyValueRow("Java", "Java ${server.javaMajor}")
        if (software.supportsPlugins) {
            KeyValueRow("Crossplay", if (server.crossplay) "Bedrock · Geyser + Floodgate" else "Java only")
        }
        KeyValueRow("Address", address, monospace = true)
        KeyValueRow("Port", server.port.toString())
        KeyValueRow("Memory", "${server.ramMb} MB")
        KeyValueRow("MOTD", server.motd)
        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        Text(
            "Server folder",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            directory,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Plugins and world data live in this folder and stay on your device.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
