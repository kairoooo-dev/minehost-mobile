package com.minehost.mobile.ui.plugins

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.collect
import com.minehost.mobile.AppContainer
import com.minehost.mobile.core.model.ServerStatus
import com.minehost.mobile.core.plugins.DiscoverPlugin
import com.minehost.mobile.core.plugins.InstalledPlugin
import com.minehost.mobile.core.plugins.PluginSource
import com.minehost.mobile.ui.AppViewModelFactory
import com.minehost.mobile.ui.EmptyState
import com.minehost.mobile.ui.formatBytes

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginsScreen(
    container: AppContainer,
    serverId: Long,
    onBack: () -> Unit,
) {
    val viewModel: PluginsViewModel = viewModel(
        key = "plugins-$serverId",
        factory = AppViewModelFactory(container, serverId),
    )
    val server by viewModel.server.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var pendingDelete by remember { mutableStateOf<InstalledPlugin?>(null) }
    var queryText by remember { mutableStateOf("") }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importJar(uri)
    }

    LaunchedEffect(Unit) {
        viewModel.state.collect { ui ->
            if (ui.message != null) {
                snackbar.showSnackbar(ui.message)
                viewModel.consumeMessage()
            }
        }
    }

    LaunchedEffect(state.tab) {
        if (state.tab == 0) viewModel.refresh()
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
                        Text("Plugins", style = MaterialTheme.typography.titleLarge)
                        Text(
                            server?.let { "${it.name} · Minecraft ${it.mcVersion}" }.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = "Import plugin JAR")
                    }
                    IconButton(onClick = viewModel::checkUpdates) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Check for updates")
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = state.tab, containerColor = MaterialTheme.colorScheme.background) {
                Tab(selected = state.tab == 0, onClick = { viewModel.setTab(0) }, text = { Text("Installed") })
                Tab(selected = state.tab == 1, onClick = { viewModel.setTab(1) }, text = { Text("Browse") })
            }
            if (state.busy || state.checkingUpdates) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (server?.status == ServerStatus.RUNNING) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Restart the server to load plugin changes.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            if (state.tab == 0) {
                InstalledTab(
                    state = state,
                    onToggle = viewModel::setEnabled,
                    onUpdate = viewModel::update,
                    onDelete = { pendingDelete = it },
                    onImport = { importLauncher.launch(arrayOf("*/*")) },
                    onCheckUpdates = viewModel::checkUpdates,
                )
            } else {
                BrowseTab(
                    state = state,
                    queryText = queryText,
                    onQuery = { queryText = it },
                    onSearch = {
                        viewModel.setQuery(queryText)
                        viewModel.search()
                    },
                    onQuickSearch = {
                        queryText = it
                        viewModel.setQuery(it)
                        viewModel.search()
                    },
                    onSource = viewModel::setSource,
                    onInstall = viewModel::install,
                )
            }
        }
    }

    pendingDelete?.let { plugin ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Remove ${plugin.name}?") },
            text = { Text("The plugin JAR will be deleted from this server. Configuration files are kept.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.remove(plugin)
                        pendingDelete = null
                    },
                ) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun InstalledTab(
    state: PluginsUiState,
    onToggle: (InstalledPlugin, Boolean) -> Unit,
    onUpdate: (InstalledPlugin) -> Unit,
    onDelete: (InstalledPlugin) -> Unit,
    onImport: () -> Unit,
    onCheckUpdates: () -> Unit,
) {
    if (state.installed.isEmpty()) {
        Column {
            EmptyState(
                icon = Icons.Rounded.Extension,
                title = "No plugins installed",
                message = "Browse Modrinth or Hangar, or import a plugin JAR from storage. Plugins are written to the server's plugins folder.",
                actionLabel = "Import a JAR",
                onAction = onImport,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                OutlinedButton(onClick = onCheckUpdates) { Text("Check for updates") }
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onImport) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import")
                }
                OutlinedButton(onClick = onCheckUpdates, enabled = !state.checkingUpdates) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (state.checkingUpdates) "Checking…" else "Check updates")
                }
            }
        }
        items(state.installed, key = { it.file.absolutePath }) { plugin ->
            InstalledPluginCard(
                plugin = plugin,
                onToggle = { enabled -> onToggle(plugin, enabled) },
                onUpdate = { onUpdate(plugin) },
                onDelete = { onDelete(plugin) },
            )
        }
        item {
            Text(
                "Installed plugins: ${state.installed.size}. Enable or disable a plugin by renaming it with the .disabled suffix; the server reads the folder on startup.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun InstalledPluginCard(
    plugin: InstalledPlugin,
    onToggle: (Boolean) -> Unit,
    onUpdate: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    contentColor = MaterialTheme.colorScheme.primary,
                ) {
                    Icon(
                        Icons.Rounded.Extension,
                        contentDescription = null,
                        modifier = Modifier.padding(9.dp).size(18.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        plugin.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        buildString {
                            append("v${plugin.version}")
                            if (plugin.authors.isNotEmpty()) append(" · ${plugin.authors.joinToString(", ")}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (plugin.updateAvailable) {
                    AssistChip(onClick = onUpdate, label = { Text("Update") })
                }
                Switch(checked = plugin.enabled, onCheckedChange = onToggle)
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Remove plugin")
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                buildString {
                    plugin.description?.takeIf { it.isNotBlank() }?.let { append(it.take(160)); append("\n") }
                    append(plugin.source.name.lowercase().replaceFirstChar { it.uppercase() })
                    append(" · ")
                    append(formatBytes(plugin.sizeBytes))
                    plugin.apiVersion?.let { append(" · API $it") }
                    if (!plugin.enabled) append(" · disabled")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                plugin.file.name,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BrowseTab(
    state: PluginsUiState,
    queryText: String,
    onQuery: (String) -> Unit,
    onSearch: () -> Unit,
    onQuickSearch: (String) -> Unit,
    onSource: (PluginSource) -> Unit,
    onInstall: (DiscoverPlugin) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = state.source == PluginSource.MODRINTH,
                onClick = { onSource(PluginSource.MODRINTH) },
                label = { Text("Modrinth") },
            )
            FilterChip(
                selected = state.source == PluginSource.HANGAR,
                onClick = { onSource(PluginSource.HANGAR) },
                label = { Text("Hangar") },
            )
        }
        OutlinedTextField(
            value = queryText,
            onValueChange = onQuery,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            placeholder = { Text("Search ${state.source.name.lowercase().replaceFirstChar { it.uppercase() }} plugins") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                IconButton(onClick = onSearch) {
                    Icon(Icons.Rounded.Search, contentDescription = "Search")
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("Essentials", "LuckPerms", "WorldEdit", "Vault", "CoreProtect").forEach { suggestion ->
                AssistChip(onClick = { onQuickSearch(suggestion) }, label = { Text(suggestion) })
            }
        }

        when {
            state.searching -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(10.dp))
                        Text("Searching…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            state.results.isEmpty() -> {
                EmptyState(
                    icon = Icons.Rounded.CloudDownload,
                    title = if (state.query.isBlank()) "Discover plugins" else "No results",
                    message = if (state.query.isBlank()) {
                        "Search for compatible plugins. Results are filtered to this server's Minecraft version where the source supports it."
                    } else {
                        state.message ?: "Try a different name or switch source."
                    },
                )
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.results, key = { "${it.source}-${it.id}" }) { plugin ->
                        DiscoverPluginCard(plugin = plugin, busy = state.busy, onInstall = { onInstall(plugin) })
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoverPluginCard(
    plugin: DiscoverPlugin,
    busy: Boolean,
    onInstall: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        plugin.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        buildString {
                            if (plugin.author.isNotBlank()) append("by ${plugin.author} · ")
                            append("${formatDownloads(plugin.downloads)} downloads")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(onClick = onInstall, enabled = !busy) {
                    Text("Install")
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                plugin.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (plugin.versions.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Minecraft: ${plugin.versions.take(6).joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun formatDownloads(value: Long): String = when {
    value >= 1_000_000 -> "${value / 100_000 / 10.0}M"
    value >= 1_000 -> "${value / 100 / 10.0}K"
    else -> value.toString()
}
