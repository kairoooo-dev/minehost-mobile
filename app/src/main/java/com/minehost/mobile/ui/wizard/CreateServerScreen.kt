package com.minehost.mobile.ui.wizard

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.Color
import com.minehost.mobile.ui.SoftwareMark
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.minehost.mobile.AppContainer
import com.minehost.mobile.core.model.MinecraftVersion
import com.minehost.mobile.core.model.ServerBuild
import com.minehost.mobile.core.model.ServerSoftware
import com.minehost.mobile.ui.AppViewModelFactory
import com.minehost.mobile.ui.memoryWarning

private val stepTitles = listOf("Name and software", "Minecraft version", "Build", "Details")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateServerScreen(
    container: AppContainer,
    onClose: () -> Unit,
    onCreated: (Long) -> Unit,
) {
    val viewModel: CreateServerViewModel = viewModel(factory = AppViewModelFactory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()
    var step by remember { mutableStateOf(0) }

    LaunchedEffect(state.loadingVersions) {
        // Keep the workflow responsive: once versions arrive the user can
        // continue without re-selecting the software.
    }

    val canContinue = when (step) {
        0 -> state.name.isNotBlank()
        1 -> state.selectedVersion != null
        2 -> state.selectedBuild != null
        else -> state.eula && state.name.isNotBlank() && !state.creating
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                },
                title = {
                    Column {
                        Text("New server", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            "Step ${step + 1} of 4 · ${stepTitles[step]}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (step > 0) {
                        TextButton(onClick = { step-- }) { Text("Back") }
                    }
                    Spacer(Modifier.weight(1f))
                    if (step < 3) {
                        Button(
                            onClick = { step++ },
                            enabled = canContinue,
                        ) { Text("Continue") }
                    } else {
                        Button(
                            onClick = { viewModel.create(onCreated) },
                            enabled = canContinue,
                        ) {
                            if (state.creating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(if (state.creating) "Creating…" else "Create server")
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            StepIndicator(step = step)
            state.error?.let { error ->
                ErrorBanner(message = error, onDismiss = viewModel::consumeError)
            }
            Box(modifier = Modifier.weight(1f)) {
                when (step) {
                    0 -> SoftwareStep(
                        state = state,
                        onName = viewModel::setName,
                        onSelect = viewModel::selectSoftware,
                    )
                    1 -> VersionStep(
                        state = state,
                        onSearch = viewModel::setVersionSearch,
                        onSelect = viewModel::selectVersion,
                        onRetry = viewModel::retry,
                    )
                    2 -> BuildStep(
                        state = state,
                        onSelect = viewModel::selectBuild,
                        onRetry = viewModel::retry,
                    )
                    else -> ConfigureStep(
                        state = state,
                        deviceRamMb = container.deviceRamMb,
                        onPort = viewModel::setPort,
                        onRam = viewModel::setRam,
                        onMaxPlayers = viewModel::setMaxPlayers,
                        onEula = viewModel::setEula,
                        onCrossplay = viewModel::setCrossplay,
                    )
                }
            }
        }
    }
}

@Composable
private fun StepIndicator(step: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        repeat(4) { index ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(4.dp)
                    .background(
                        color = if (index <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(50),
                    ),
            )
        }
    }
}

@Composable
private fun ErrorBanner(message: String, onDismiss: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.ErrorOutline, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = "Dismiss")
            }
        }
    }
}

@Composable
private fun SoftwareStep(
    state: WizardState,
    onName: (String) -> Unit,
    onSelect: (ServerSoftware) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(2) }) {
            Column {
                OutlinedTextField(
                    value = state.name,
                    onValueChange = onName,
                    label = { Text("Server name") },
                    placeholder = { Text("For example: My survival world") },
                    supportingText = { Text("Friends see this name in the server list. You can change it later.") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Pick the server software below. Paper is a good choice for most players.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(ServerSoftware.entries.toList(), key = { it.key }) { software ->
            val selected = software == state.software
            Card(
                modifier = Modifier.fillMaxWidth().clickable { onSelect(software) },
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                ),
                border = BorderStroke(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
                shape = RoundedCornerShape(18.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SoftwareMark(software = software, size = 34, corner = 11)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            software.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        software.tagline,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (software.isModLoader) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
                            contentColor = MaterialTheme.colorScheme.tertiary,
                            shape = RoundedCornerShape(50),
                        ) {
                            Text(
                                "Mod loader",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }
        }
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(2) }) {
            Text(
                "MineHost runs Java Edition servers. Bedrock Edition players join through Geyser + Floodgate crossplay, which you can enable on the configuration step. Only versions the project actually publishes are shown; unsupported versions are never fabricated.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VersionStep(
    state: WizardState,
    onSearch: (String) -> Unit,
    onSelect: (MinecraftVersion) -> Unit,
    onRetry: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = state.versionSearch,
            onValueChange = onSearch,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            placeholder = { Text("Search ${state.software.displayName} versions") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
        )
        when {
            state.loadingVersions -> LoadingBlock("Loading ${state.software.displayName} versions…")
            state.versions.isEmpty() -> ErrorBlock(
                message = state.error ?: "No versions are available",
                onRetry = onRetry,
            )
            else -> {
                val filtered = state.versions.filter {
                    state.versionSearch.isBlank() || it.id.contains(state.versionSearch, ignoreCase = true)
                }
                if (filtered.isEmpty()) {
                    Text(
                        "No version matches \"${state.versionSearch}\"",
                        modifier = Modifier.padding(20.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(filtered, key = { it.id }) { version ->
                            SelectableRow(
                                selected = state.selectedVersion?.id == version.id,
                                onClick = { onSelect(version) },
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(version.id, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "Java ${version.javaMajor} required",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                JavaBadge(version.javaMajor)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BuildStep(
    state: WizardState,
    onSelect: (ServerBuild) -> Unit,
    onRetry: () -> Unit,
) {
    when {
        state.loadingBuilds -> LoadingBlock("Loading builds for ${state.selectedVersion?.id.orEmpty()}…")
        state.builds.isEmpty() -> ErrorBlock(
            message = state.error ?: "No stable build is available",
            onRetry = onRetry,
        )
        else -> LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(
                    "${state.software.displayName} ${state.selectedVersion?.id.orEmpty()}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                Text(
                    "Pick the exact build to install. Checksums are verified when the publisher provides one.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }
            items(state.builds, key = { it.id }) { build ->
                SelectableRow(
                    selected = state.selectedBuild?.id == build.id,
                    onClick = { onSelect(build) },
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(build.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        val details = buildString {
                            append("Java ${build.javaMajor}")
                            if (build.jvmFlags.isNotEmpty()) append(" · recommended JVM flags")
                            if (build.channel != "stable") append(" · ${build.channel}")
                        }
                        Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        build.note?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                        }
                    }
                    JavaBadge(build.javaMajor)
                }
            }
        }
    }
}

@Composable
private fun ConfigureStep(
    state: WizardState,
    deviceRamMb: Int,
    onPort: (Int) -> Unit,
    onRam: (Int) -> Unit,
    onMaxPlayers: (Int) -> Unit,
    onEula: (Boolean) -> Unit,
    onCrossplay: (Boolean) -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    var portText by remember(state.port) { mutableStateOf(state.port.toString()) }
    val maxRam = minOf(12_288, maxOf(2048, deviceRamMb))
    val warning = memoryWarning(state.ramMb, deviceRamMb)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            OutlinedTextField(
                value = portText,
                onValueChange = { value ->
                    val digits = value.filter(Char::isDigit).take(5)
                    portText = digits
                    digits.toIntOrNull()?.let(onPort)
                },
                label = { Text("Server port") },
                supportingText = { Text("Friends join with your address and this port. Keep 25565 unless another server already uses it.") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
            )
        }
        item {
            Text("Memory", style = MaterialTheme.typography.titleSmall)
            Text(
                "${state.ramMb} MB heap",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
            Slider(
                value = state.ramMb.toFloat(),
                onValueChange = { onRam(it.toInt()) },
                valueRange = 512f..maxRam.toFloat(),
                steps = ((maxRam - 512) / 256).coerceAtLeast(1) - 1,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(1024, 2048, 4096, 8192).forEach { preset ->
                    if (preset <= maxRam) {
                        FilterChip(
                            selected = state.ramMb == preset,
                            onClick = { onRam(preset) },
                            label = { Text("${preset / 1024} GB") },
                        )
                    }
                }
            }
            if (warning != null) {
                Text(
                    warning,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Text(
                "Device memory: ${deviceRamMb} MB. Android may kill a server with a heap larger than available memory.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            Text("Max players", style = MaterialTheme.typography.titleSmall)
            Text(
                "${state.maxPlayers} slots",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
            Slider(
                value = state.maxPlayers.toFloat(),
                onValueChange = { onMaxPlayers(it.toInt()) },
                valueRange = 1f..100f,
                steps = 24,
            )
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp),
            ) {
                Column(modifier = Modifier.padding(6.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = state.software.supportsPlugins) { onCrossplay(!state.crossplay) },
                        verticalAlignment = Alignment.Top,
                    ) {
                        Checkbox(
                            checked = state.crossplay && state.software.supportsPlugins,
                            onCheckedChange = if (state.software.supportsPlugins) onCrossplay else null,
                        )
                        Column(modifier = Modifier.padding(top = 10.dp, end = 8.dp).weight(1f)) {
                            Text("Bedrock Edition crossplay", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Adds Geyser + Floodgate so Bedrock players on phones, consoles and Windows can join this Java server. Bedrock clients connect on UDP 19132.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (!state.software.supportsPlugins) {
                                Text(
                                    "Crossplay needs plugin-capable software: Paper, Purpur, Spigot, Folia, Leaf or Pufferfish.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Review", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    ReviewLine("Name", state.name)
                    ReviewLine("Software", state.software.displayName)
                    ReviewLine("Minecraft", state.selectedVersion?.id.orEmpty())
                    ReviewLine("Build", state.selectedBuild?.label.orEmpty())
                    ReviewLine("Java", "Java ${state.selectedBuild?.javaMajor ?: state.selectedVersion?.javaMajor ?: 21}")
                    ReviewLine(
                        "Crossplay",
                        if (state.crossplay && state.software.supportsPlugins) "Bedrock · Geyser + Floodgate" else "Java only",
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Text(
                        "The first start downloads server files and a compatible Android OpenJDK runtime, then launches the JVM on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onEula(!state.eula) },
                verticalAlignment = Alignment.Top,
            ) {
                Checkbox(checked = state.eula, onCheckedChange = onEula)
                Column(modifier = Modifier.padding(top = 12.dp).weight(1f)) {
                    Text("I accept the Minecraft End User License Agreement", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Read the EULA",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { uriHandler.openUri("https://aka.ms/MinecraftEULA") },
                    )
                }
            }
        }
    }
}

@Composable
private fun ReviewLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(90.dp),
        )
        Text(value.ifBlank { "—" }, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun SelectableRow(
    selected: Boolean,
    onClick: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
private fun JavaBadge(major: Int) {
    Surface(
        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.15f),
        contentColor = MaterialTheme.colorScheme.secondary,
        shape = RoundedCornerShape(50),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Memory, contentDescription = null, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(4.dp))
            Text("Java $major", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun LoadingBlock(message: String) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(12.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ErrorBlock(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(32.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = onRetry) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Retry")
        }
    }
}
