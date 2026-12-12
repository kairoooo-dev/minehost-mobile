package com.minehost.mobile.ui.server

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.minehost.mobile.AppContainer
import com.minehost.mobile.core.db.ServerEntity
import com.minehost.mobile.core.model.ServerSoftware
import com.minehost.mobile.core.model.ServerStatus
import com.minehost.mobile.core.net.Network
import com.minehost.mobile.ui.AppViewModelFactory
import com.minehost.mobile.ui.KeyValueRow
import com.minehost.mobile.ui.SectionCard
import com.minehost.mobile.ui.memoryWarning
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.decodeFromString

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerSettingsScreen(
    container: AppContainer,
    serverId: Long,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
) {
    val viewModel: ServerViewModel = viewModel(
        key = "server-$serverId",
        factory = AppViewModelFactory(container, serverId),
    )
    val server by viewModel.server.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val entity = server
    var draft by remember(entity?.id) { mutableStateOf(entity) }
    var confirmDelete by remember { mutableStateOf(false) }
    var portText by remember(entity?.id) { mutableStateOf(entity?.port?.toString().orEmpty()) }
    var playersText by remember(entity?.id) { mutableStateOf(entity?.maxPlayers?.toString().orEmpty()) }
    var flagsText by remember(entity?.id) { mutableStateOf(entity?.jvmFlags?.let(::flagsToText).orEmpty()) }
    val maxRam = minOf(12_288, maxOf(2048, container.deviceRamMb))

    LaunchedEffect(Unit) {
        viewModel.message.collect { message ->
            if (message != null) {
                snackbar.showSnackbar(message)
                viewModel.consumeMessage()
            }
        }
    }

    fun persist() {
        draft?.let { viewModel.save(it.copy(jvmFlags = textToFlags(flagsText))) }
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
                        Text("Server settings", style = MaterialTheme.typography.titleLarge)
                        Text(
                            entity?.name.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { persist() }, enabled = draft != null) {
                        Icon(Icons.Rounded.Check, contentDescription = "Save settings")
                    }
                },
            )
        },
    ) { padding ->
        val current = draft
        if (current == null) {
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
            if (current.status == ServerStatus.RUNNING) {
                item("restart-note") {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "The server is running. Restart it to apply gameplay and memory changes.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            item("identity") {
                SectionCard(title = "Identity", subtitle = "Shown in the app and the server list.") {
                    OutlinedTextField(
                        value = current.name,
                        onValueChange = { value -> draft = current.copy(name = value.take(48)) },
                        label = { Text("Server name") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = current.motd,
                        onValueChange = { value -> draft = current.copy(motd = value.take(120)) },
                        label = { Text("MOTD") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = current.seed,
                        onValueChange = { value -> draft = current.copy(seed = value.take(80)) },
                        label = { Text("World seed") },
                        supportingText = { Text("Leave blank for a random seed. Only applies to new worlds.") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = portText,
                            onValueChange = { value ->
                                val digits = value.filter(Char::isDigit).take(5)
                                portText = digits
                                digits.toIntOrNull()?.let { draft = current.copy(port = it.coerceIn(1024, 65535)) }
                            },
                            label = { Text("Port") },
                            modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                        )
                        OutlinedTextField(
                            value = playersText,
                            onValueChange = { value ->
                                val digits = value.filter(Char::isDigit).take(3)
                                playersText = digits
                                digits.toIntOrNull()?.let { draft = current.copy(maxPlayers = it.coerceIn(1, 200)) }
                            },
                            label = { Text("Slots") },
                            modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                        )
                    }
                }
            }

            item("gameplay") {
                SectionCard(title = "Gameplay") {
                    Text("Difficulty", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("peaceful", "easy", "normal", "hard").forEach { difficulty ->
                            FilterChip(
                                selected = current.difficulty == difficulty,
                                onClick = { draft = current.copy(difficulty = difficulty) },
                                label = { Text(difficulty.replaceFirstChar { it.uppercase() }) },
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Game mode", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("survival", "creative", "adventure", "spectator").forEach { mode ->
                            FilterChip(
                                selected = current.gameMode == mode,
                                onClick = { draft = current.copy(gameMode = mode) },
                                label = { Text(mode.replaceFirstChar { it.uppercase() }) },
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    SettingSwitch("Online mode", "Verify players against Mojang. Disable only for testing.", current.onlineMode) {
                        draft = current.copy(onlineMode = it)
                    }
                    SettingSwitch("PvP", "Allow players to damage each other.", current.pvp) {
                        draft = current.copy(pvp = it)
                    }
                    SettingSwitch("Nether", "Generate and allow travel to the Nether.", current.nether) {
                        draft = current.copy(nether = it)
                    }
                    SettingSwitch("The End", "Generate and allow travel to the End.", current.end) {
                        draft = current.copy(end = it)
                    }
                    SettingSwitch("Command blocks", "Enable command blocks in the world.", current.commandBlocks) {
                        draft = current.copy(commandBlocks = it)
                    }
                    SettingSwitch("Allow flight", "Permit players to fly outside creative mode.", current.allowFlight) {
                        draft = current.copy(allowFlight = it)
                    }
                }
            }

            item("crossplay") {
                SectionCard(
                    title = "Bedrock crossplay",
                    subtitle = "Let Bedrock Edition players join this Java server through Geyser + Floodgate.",
                ) {
                    val supported = ServerSoftware.fromKey(current.software).supportsPlugins
                    SettingSwitch(
                        title = "Allow Bedrock players",
                        supporting = if (supported) {
                            "Downloads Geyser and Floodgate into plugins/ on the next start. Bedrock clients join on UDP 19132."
                        } else {
                            "${current.software} cannot load plugins. Choose Paper or Purpur to enable crossplay."
                        },
                        checked = current.crossplay && supported,
                        onChange = { enabled ->
                            if (supported) draft = current.copy(crossplay = enabled)
                        },
                    )
                    if (current.crossplay && current.status == ServerStatus.RUNNING) {
                        Text(
                            "Restart the server to apply the crossplay change.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }

            item("world") {
                SectionCard(title = "World performance", subtitle = "Lower distances reduce RAM and CPU use on phones.") {                    Text("View distance: ${current.viewDistance} chunks", style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        value = current.viewDistance.toFloat(),
                        onValueChange = { draft = current.copy(viewDistance = it.toInt()) },
                        valueRange = 2f..32f,
                    )
                    Text("Simulation distance: ${current.simulationDistance} chunks", style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        value = current.simulationDistance.toFloat(),
                        onValueChange = { draft = current.copy(simulationDistance = it.toInt()) },
                        valueRange = 2f..32f,
                    )
                }
            }

            item("resources") {
                SectionCard(title = "Java & memory") {
                    KeyValueRow("Java runtime", "Java ${current.javaMajor}")
                    val warning = memoryWarning(current.ramMb, container.deviceRamMb)
                    Text("Heap: ${current.ramMb} MB", style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        value = current.ramMb.toFloat().coerceAtMost(maxRam.toFloat()),
                        onValueChange = { draft = current.copy(ramMb = it.toInt()) },
                        valueRange = 512f..maxRam.toFloat(),
                        steps = ((maxRam - 512) / 256).coerceAtLeast(1) - 1,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1024, 2048, 4096, 8192).filter { it <= maxRam }.forEach { preset ->
                            FilterChip(
                                selected = current.ramMb == preset,
                                onClick = { draft = current.copy(ramMb = preset) },
                                label = { Text("${preset / 1024} GB") },
                            )
                        }
                    }
                    if (warning != null) {
                        Text(warning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = flagsText,
                        onValueChange = { flagsText = it },
                        label = { Text("Additional JVM flags") },
                        supportingText = { Text("One flag per line, for example -XX:+UseZGC. Applied on the next start.") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 5,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        shape = RoundedCornerShape(14.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "MineHost always sets -Xms, -Xmx and a G1GC baseline. Flags that request AlwaysPreTouch are removed because they are unsafe on mobile.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item("eula") {
                SectionCard(title = "Minecraft EULA") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Accept the Minecraft EULA", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Mojang requires agreement before a server can run. https://aka.ms/MinecraftEULA",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = current.eulaAccepted,
                            onCheckedChange = { draft = current.copy(eulaAccepted = it) },
                        )
                    }
                }
            }

            item("save") {
                Button(onClick = { persist() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Save settings")
                }
            }

            item("danger") {
                SectionCard(title = "Danger zone", subtitle = "Deletes the server and all of its files.") {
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
            text = { Text("Worlds, plugins, configuration and logs will be permanently removed. This cannot be undone.") },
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
}

@Composable
private fun SettingSwitch(
    title: String,
    supporting: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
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

private fun flagsToText(raw: String): String {
    if (raw.isBlank()) return ""
    return runCatching {
        Network.json.decodeFromString<List<String>>(raw).joinToString("\n")
    }.getOrElse { raw }
}

private fun textToFlags(text: String): String {
    val flags = text.split('\n', ' ')
        .map { it.trim() }
        .filter { it.startsWith("-") }
        .distinct()
    return if (flags.isEmpty()) "" else Network.json.encodeToString(ListSerializer(String.serializer()), flags)
}
