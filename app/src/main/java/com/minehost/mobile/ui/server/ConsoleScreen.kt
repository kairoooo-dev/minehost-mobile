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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.minehost.mobile.AppContainer
import com.minehost.mobile.core.model.ServerStatus
import com.minehost.mobile.core.server.ConsoleLine
import com.minehost.mobile.ui.AppViewModelFactory
import com.minehost.mobile.ui.StatusBadge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConsoleScreen(
    container: AppContainer,
    serverId: Long,
    onBack: () -> Unit,
) {
    val viewModel: ServerViewModel = viewModel(
        key = "server-$serverId",
        factory = AppViewModelFactory(container, serverId),
    )
    val server by viewModel.server.collectAsStateWithLifecycle()
    val runtime by viewModel.runtime.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var command by remember { mutableStateOf("") }
    var autoScroll by remember { mutableStateOf(true) }

    val status = if (runtime.serverId == serverId && runtime.status != ServerStatus.STOPPED) {
        runtime.status
    } else {
        server?.status ?: ServerStatus.STOPPED
    }
    val canSend = status == ServerStatus.RUNNING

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
                }.onSuccess { snackbar.showSnackbar("Console exported") }
                    .onFailure { snackbar.showSnackbar("Could not export the console") }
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

    LaunchedEffect(logs.size, autoScroll) {
        if (autoScroll && logs.isNotEmpty()) {
            listState.scrollToItem(logs.lastIndex)
        }
    }

    fun submit() {
        val clean = command.trim()
        if (clean.isNotEmpty() && viewModel.sendCommand(clean)) {
            command = ""
        }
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
                        Text("Console", style = MaterialTheme.typography.titleLarge)
                        Text(
                            server?.name.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { autoScroll = !autoScroll }) {
                        Icon(
                            Icons.Rounded.VerticalAlignBottom,
                            contentDescription = if (autoScroll) "Disable auto-scroll" else "Enable auto-scroll",
                            tint = if (autoScroll) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = viewModel::clearLogs) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear console")
                    }
                    IconButton(onClick = { exportLauncher.launch("${server?.name ?: "server"}-console.log") }) {
                        Icon(Icons.Rounded.Download, contentDescription = "Export console")
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).imePadding()) {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusBadge(status)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = runtime.detail.ifBlank {
                            server?.let { viewModel.address(it.port) }.orEmpty()
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (container.consoleBridge.isRunning) {
                        Text(
                            "WS :${container.consoleBridge.port}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth().background(Color(0xFF050806)),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                if (logs.isEmpty()) {
                    item {
                        Text(
                            "MineHost console\n\nStart the server to see live output. Commands can be sent once the server reports Done.",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFF7E8C83),
                            lineHeight = 18.sp,
                        )
                    }
                }
                itemsIndexed(logs, key = { index, line -> "${line.timestamp}-$index" }) { index, line ->
                    ConsoleText(line = line, index = index)
                }
            }

            Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 4.dp) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("list", "tps", "save-all", "whitelist list", "say Hello from MineHost").forEach { quick ->
                            AssistChip(
                                onClick = {
                                    if (viewModel.sendCommand(quick)) command = ""
                                },
                                enabled = canSend,
                                label = { Text(quick, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = command,
                            onValueChange = { command = it.take(256) },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text(if (canSend) "Type a command…" else "Server is not running") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { submit() }),
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { submit() },
                            enabled = canSend && command.isNotBlank(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        ) {
                            Icon(Icons.Rounded.Send, contentDescription = "Send command", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsoleText(line: ConsoleLine, index: Int) {
    val text = line.text
    val color = when {
        line.stream == "stderr" -> MaterialTheme.colorScheme.error
        line.stream == "system" -> MaterialTheme.colorScheme.primary
        line.stream == "command" -> MaterialTheme.colorScheme.secondary
        text.contains("ERROR") || text.contains("SEVERE") || text.contains("FATAL") -> MaterialTheme.colorScheme.error
        text.contains("WARN") -> Color(0xFFF3C969)
        text.contains("Done (") -> MaterialTheme.colorScheme.primary
        index % 2 == 1 -> Color(0xFFCBD8CF)
        else -> Color(0xFFE4EDE6)
    }
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
        Text(
            text = text.ifBlank { " " },
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = color,
            lineHeight = 17.sp,
            modifier = Modifier.fillMaxWidth(),
            softWrap = true,
        )
    }
}
