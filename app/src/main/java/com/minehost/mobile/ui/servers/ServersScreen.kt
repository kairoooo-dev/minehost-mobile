package com.minehost.mobile.ui.servers

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Square
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.minehost.mobile.AppContainer
import com.minehost.mobile.core.db.ServerEntity
import com.minehost.mobile.core.model.ServerSoftware
import com.minehost.mobile.core.model.ServerStatus
import com.minehost.mobile.core.server.RuntimeSnapshot
import com.minehost.mobile.ui.AppViewModelFactory
import com.minehost.mobile.ui.GradientCard
import com.minehost.mobile.ui.MetaPill
import com.minehost.mobile.ui.ModernStatusPill
import com.minehost.mobile.ui.PulseDot
import com.minehost.mobile.ui.SoftwareMark
import com.minehost.mobile.ui.formatUptime
import com.minehost.mobile.ui.hairlineBorder
import com.minehost.mobile.ui.statusColor
import kotlinx.coroutines.flow.collect

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServersScreen(
    container: AppContainer,
    onCreateServer: () -> Unit,
    onOpenServer: (Long) -> Unit,
    onOpenRuntimes: () -> Unit,
) {
    val viewModel: ServersViewModel = viewModel(factory = AppViewModelFactory(container))
    val servers by viewModel.servers.collectAsStateWithLifecycle()
    val runtime by viewModel.runtime.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var pendingDelete by remember { mutableStateOf<ServerEntity?>(null) }

    LaunchedEffect(Unit) {
        viewModel.message.collect { message ->
            if (message != null) {
                snackbar.showSnackbar(message)
                viewModel.consumeMessage()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to MaterialTheme.colorScheme.primary.copy(alpha = 0.13f),
                    0.35f to MaterialTheme.colorScheme.background,
                    1f to MaterialTheme.colorScheme.background,
                ),
            ),
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                MaterialTheme.colorScheme.primary,
                                                MaterialTheme.colorScheme.tertiary,
                                            ),
                                        ),
                                        RoundedCornerShape(13.dp),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "M",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Black,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(
                                    "MineHost",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    "Java servers on this phone",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = onOpenRuntimes) {
                            Icon(Icons.Rounded.Memory, contentDescription = "Java runtimes")
                        }
                    },
                )
            },
            floatingActionButton = {
                ExtendedFloatingActionButton(
                    onClick = onCreateServer,
                    icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                    text = { Text("New server") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            },
        ) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 110.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val activeServer = servers.firstOrNull { it.id == runtime.serverId }
                if (activeServer != null && runtime.status != ServerStatus.STOPPED) {
                    item(key = "live") {
                        LiveServerBanner(
                            server = activeServer,
                            runtime = runtime,
                            onClick = { onOpenServer(activeServer.id) },
                        )
                    }
                }

                if (servers.isEmpty()) {
                    item(key = "empty") {
                        EmptyServers(onCreate = onCreateServer)
                    }
                } else {
                    item(key = "count") {
                        Text(
                            text = "${servers.size} server${if (servers.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                        )
                    }
                }

                items(servers, key = { it.id }) { server ->
                    ServerCard(
                        server = server,
                        runtime = runtime.takeIf { it.serverId == server.id },
                        onClick = { onOpenServer(server.id) },
                        onStart = { viewModel.start(server) },
                        onStop = { viewModel.stop() },
                        onConsole = { onOpenServer(server.id) },
                        onDelete = { pendingDelete = server },
                    )
                }

                if (servers.isNotEmpty()) {
                    item(key = "footer") {
                        Text(
                            "Only one server runs at a time. Android can stop background work; MineHost uses a foreground service and wake lock to keep the server alive.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
                        )
                    }
                }
            }
        }
    }

    pendingDelete?.let { server ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete ${server.name}?") },
            text = {
                Text("This permanently removes the server folder, worlds, plugins, configuration and logs from this device. This cannot be undone.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.delete(server)
                        pendingDelete = null
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun EmptyServers(onCreate: () -> Unit) {
    GradientCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Storage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            Text("No servers yet", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                "Pick Paper, Purpur, Fabric, Forge or Vanilla. MineHost downloads the real server files and runs Java on this device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp, start = 8.dp, end = 8.dp),
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = onCreate) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Create your first server")
            }
        }
    }
}

@Composable
private fun LiveServerBanner(
    server: ServerEntity,
    runtime: RuntimeSnapshot,
    onClick: () -> Unit,
) {
    val accent = statusColor(runtime.status)
    GradientCard(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = listOf(
            accent.copy(alpha = 0.24f),
            accent.copy(alpha = 0.06f),
            MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        borderColor = accent.copy(alpha = 0.32f),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PulseDot(color = accent, size = 9)
            Spacer(Modifier.width(8.dp))
            Text(
                "LIVE",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = accent,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                server.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ModernStatusPill(runtime.status)
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BannerMetric(
                icon = Icons.Rounded.Speed,
                value = runtime.stats.tps?.let { String.format("%.1f", it) } ?: "—",
                label = "TPS",
                modifier = Modifier.weight(1f),
            )
            BannerMetric(
                icon = Icons.Rounded.Storage,
                value = "${runtime.stats.onlinePlayers}/${runtime.stats.maxPlayers}",
                label = "Players",
                modifier = Modifier.weight(1f),
            )
            BannerMetric(
                icon = Icons.Rounded.Memory,
                value = "${runtime.stats.memoryUsedMb} MB",
                label = "Heap",
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = if (runtime.status == ServerStatus.RUNNING) {
                "Uptime ${formatUptime(runtime.stats.uptimeMs)} · tap to open the live console"
            } else {
                runtime.detail.ifBlank { runtime.status.label }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BannerMetric(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    icon,
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Text(
                value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ServerCard(
    server: ServerEntity,
    runtime: RuntimeSnapshot?,
    onClick: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onConsole: () -> Unit,
    onDelete: () -> Unit,
) {
    val software = ServerSoftware.fromKey(server.software)
    val liveStatus = runtime?.status
    val status = when {
        liveStatus != null && liveStatus != ServerStatus.STOPPED -> liveStatus
        else -> server.status
    }
    val busy = status.isBusy || status == ServerStatus.INSTALLING
    val running = status == ServerStatus.RUNNING || status == ServerStatus.STARTING || status == ServerStatus.STOPPING
    var menuOpen by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = RoundedCornerShape(24.dp),
        border = hairlineBorder(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SoftwareMark(software = software, size = 48, corner = 16)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        server.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${software.displayName} ${server.mcVersion}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "Server actions")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Console") },
                            leadingIcon = { Icon(Icons.Rounded.Terminal, contentDescription = null) },
                            onClick = { menuOpen = false; onConsole() },
                        )
                        DropdownMenuItem(
                            text = { Text("Server settings") },
                            leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                            onClick = { menuOpen = false; onClick() },
                        )
                        DropdownMenuItem(
                            text = { Text("Delete server") },
                            leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                            onClick = { menuOpen = false; onDelete() },
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MetaPill("Port ${server.port}")
                MetaPill("${server.ramMb} MB")
                if (server.maxPlayers > 0) {
                    MetaPill("${server.maxPlayers} slots")
                }
            }

            if (status == ServerStatus.INSTALLING) {
                Spacer(Modifier.height(12.dp))
                val progress = runtime?.installProgress
                if (progress != null) {
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Installing… ${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            runtime?.detail?.ifBlank { null } ?: "Preparing server files",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (runtime != null && runtime.detail.isNotBlank() && !running &&
                status != ServerStatus.INSTALLING
            ) {
                Spacer(Modifier.height(8.dp))
                Text(
                    runtime.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = statusColor(status),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ModernStatusPill(status)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onConsole) {
                    Icon(
                        Icons.Rounded.Terminal,
                        contentDescription = "Open console",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (status == ServerStatus.INSTALLING) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else if (running) {
                    FilledTonalButton(onClick = onStop) {
                        Icon(Icons.Rounded.Square, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Stop")
                    }
                } else {
                    Button(onClick = onStart, enabled = !busy) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (server.status == ServerStatus.NOT_INSTALLED) "Install" else "Start")
                    }
                }
            }
        }
    }
}
