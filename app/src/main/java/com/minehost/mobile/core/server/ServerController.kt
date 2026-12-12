package com.minehost.mobile.core.server

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.minehost.mobile.core.db.ServerEntity
import com.minehost.mobile.core.jvm.RuntimeManager
import com.minehost.mobile.core.model.ServerSoftware
import com.minehost.mobile.core.model.ServerStatus
import com.minehost.mobile.core.net.Network
import com.minehost.mobile.core.provider.ProviderRegistry
import com.minehost.mobile.service.ServerHostService
import com.minehost.mobile.service.ServerProtocol
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.concurrent.atomic.AtomicReference

class ServerController(
    private val context: Context,
    private val repository: ServerRepository,
    private val files: ServerFiles,
    private val runtimes: RuntimeManager,
    private val providers: ProviderRegistry,
    private val crossplay: CrossplayManager,
    private val scope: CoroutineScope,
) {
    private val installer = ServerInstaller(context, files, providers, runtimes)
    private val planner = LaunchPlanner(files, installer)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceMessenger = AtomicReference<Messenger?>(null)
    private var connectWaiter: CompletableDeferred<Boolean>? = null
    private var installResult: CompletableDeferred<Result<String>>? = null
    private val activeFile = File(context.filesDir, "minehost-active.json")

    private val incoming = Messenger(Handler(Looper.getMainLooper()) { message ->
        handleEvent(message)
        true
    })

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val messenger = Messenger(binder)
            serviceMessenger.set(messenger)
            connectWaiter?.complete(true)
            runCatching {
                val subscribe = Message.obtain(null, ServerProtocol.MSG_SUBSCRIBE)
                subscribe.replyTo = incoming
                messenger.send(subscribe)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            serviceMessenger.set(null)
            connectWaiter?.complete(false)
        }

        override fun onBindingDied(name: ComponentName?) {
            serviceMessenger.set(null)
        }
    }

    fun serverAddress(server: ServerEntity): String = "${files.lanAddress()}:${server.port}"
    fun directory(server: ServerEntity): File = files.directory(server)

    suspend fun save(server: ServerEntity): ServerEntity {
        val saved = repository.save(server)
        if (saved.status == ServerStatus.NOT_INSTALLED && files.installedJar(saved.id).isFile) {
            repository.updateStatus(saved.id, ServerStatus.STOPPED, "Installed")
        }
        return saved
    }

    suspend fun start(server: ServerEntity, force: Boolean = false) {
        val current = RuntimeStore.state.value
        if (current.isActive && current.serverId != null && current.serverId != server.id) {
            throw IllegalStateException("${current.serverName} is already running. Stop it before starting another server.")
        }
        if (!server.eulaAccepted) {
            throw IllegalStateException("Accept the Minecraft EULA in server settings before starting.")
        }
        if (server.port !in 1024..65535) {
            throw IllegalArgumentException("Choose a port between 1024 and 65535")
        }

        RuntimeStore.setState(server.id, server.name, ServerStatus.INSTALLING, "Preparing…")
        repository.updateStatus(server.id, ServerStatus.INSTALLING, "Preparing…")
        activeFile.writeText(Network.json.encodeToString(ActiveServer.serializer(), ActiveServer(server.id, server.name)))

        try {
            val runtime = runtimes.ensureInstalled(server.javaMajor) { detail, progress ->
                RuntimeStore.update { it.copy(detail = detail, installProgress = progress) }
            }

            val prepared = installer.ensureArtifact(server) { detail, progress ->
                RuntimeStore.update { it.copy(detail = detail, installProgress = progress) }
            }
            var updated = prepared.updated
            if (prepared.updated != server) {
                repository.save(updated.copy(status = if (prepared.installType == com.minehost.mobile.core.model.InstallType.JAR) ServerStatus.STOPPED else server.status))
            }

            if (prepared.installType != com.minehost.mobile.core.model.InstallType.JAR && !installer.isInstalled(updated)) {
                val spec = installer.installerSpec(updated, runtime)
                RuntimeStore.update { it.copy(detail = "Installing ${updated.software}…", installProgress = null) }
                ensureBound()
                val result = runInstaller(spec)
                if (result.isFailure) throw IllegalStateException(result.exceptionOrNull()?.message ?: "Installer failed")
                installer.markInstalled(updated)
                updated = repository.get(updated.id)?.copy(
                    status = ServerStatus.STOPPED,
                    statusDetail = "Installed",
                    installedAt = System.currentTimeMillis(),
                ) ?: updated
                repository.save(updated)
                withContext(Dispatchers.Main) { unbindNow() }
                // The installer JVM cannot be recreated in the same process. The
                // service kills :server after install; give Android time to reap it.
                delay(2500)
            }

            if (updated.crossplay && ServerSoftware.fromKey(updated.software).supportsPlugins) {
                RuntimeStore.update { it.copy(detail = "Preparing Bedrock crossplay…", installProgress = null) }
                runCatching {
                    crossplay.ensureInstalled(updated) { detail, progress ->
                        RuntimeStore.update { it.copy(detail = detail, installProgress = progress) }
                    }
                }.onSuccess {
                    RuntimeStore.appendLog(
                        ConsoleLine(
                            "[MineHost] Bedrock crossplay ready: Geyser + Floodgate installed. " +
                                "Bedrock players join on UDP ${CrossplayManager.BEDROCK_PORT}.",
                            "system",
                        ),
                    )
                }.onFailure { error ->
                    // Crossplay is additive: never block the Java server because a
                    // download failed. The console explains what happened.
                    RuntimeStore.appendLog(
                        ConsoleLine(
                            "[MineHost] Bedrock crossplay setup failed: ${error.message}",
                            "stderr",
                        ),
                    )
                }
                RuntimeStore.update { it.copy(detail = "Launching Java ${updated.javaMajor}…", installProgress = null) }
            }

            val plan = planner.plan(updated, runtime)
            RuntimeStore.setState(updated.id, updated.name, ServerStatus.STARTING, "Launching Java ${updated.javaMajor}…")
            repository.updateStatus(updated.id, ServerStatus.STARTING, "Launching JVM")
            ensureBound()
            val intent = Intent(context, ServerHostService::class.java).apply {
                action = ServerProtocol.ACTION_START
                putExtra(ServerProtocol.EXTRA_LAUNCH_SPEC, Network.json.encodeToString(com.minehost.mobile.core.model.LaunchSpec.serializer(), plan))
            }
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        } catch (e: Exception) {
            val message = e.message ?: "Could not start server"
            RuntimeStore.setState(server.id, server.name, ServerStatus.ERROR, message, error = message)
            repository.updateStatus(server.id, ServerStatus.ERROR, message)
            activeFile.delete()
            throw e
        }
    }

    private suspend fun runInstaller(spec: com.minehost.mobile.core.model.InstallSpec): Result<String> {
        val deferred = CompletableDeferred<Result<String>>()
        installResult = deferred
        val intent = Intent(context, ServerHostService::class.java).apply {
            action = ServerProtocol.ACTION_INSTALL
            putExtra(ServerProtocol.EXTRA_INSTALL_SPEC, Network.json.encodeToString(com.minehost.mobile.core.model.InstallSpec.serializer(), spec))
        }
        androidx.core.content.ContextCompat.startForegroundService(context, intent)
        val result = withTimeout(20 * 60_000) { deferred.await() }
        installResult = null
        return result
    }

    suspend fun stop() {
        val state = RuntimeStore.state.value
        val id = state.serverId ?: return
        RuntimeStore.setState(id, state.serverName, ServerStatus.STOPPING, "Stopping…")
        repository.updateStatus(id, ServerStatus.STOPPING, "Stopping…")
        val messenger = serviceMessenger.get()
        if (messenger != null) {
            runCatching { messenger.send(Message.obtain(null, ServerProtocol.MSG_STOP)) }
        } else {
            runCatching {
                context.startService(Intent(context, ServerHostService::class.java).setAction(ServerProtocol.ACTION_STOP))
            }
        }
    }

    suspend fun kill() {
        val state = RuntimeStore.state.value
        val id = state.serverId ?: return
        repository.updateStatus(id, ServerStatus.ERROR, "Killed by user")
        RuntimeStore.setState(id, state.serverName, ServerStatus.ERROR, "Killed by user", error = "Killed by user")
        val messenger = serviceMessenger.get()
        if (messenger != null) {
            runCatching { messenger.send(Message.obtain(null, ServerProtocol.MSG_KILL)) }
        } else {
            runCatching {
                context.startService(Intent(context, ServerHostService::class.java).setAction(ServerProtocol.ACTION_KILL))
            }
        }
    }

    suspend fun restart(server: ServerEntity) {
        kill()
        val deadline = System.currentTimeMillis() + 60_000
        while (System.currentTimeMillis() < deadline) {
            val status = RuntimeStore.state.value.status
            if (status == ServerStatus.STOPPED || status == ServerStatus.ERROR) break
            delay(500)
        }
        delay(2500)
        start(server, force = true)
    }

    fun sendCommand(command: String): Boolean {
        val messenger = serviceMessenger.get() ?: return false
        val message = Message.obtain(null, ServerProtocol.MSG_COMMAND)
        message.data = Bundle().apply { putString("command", command) }
        return runCatching { messenger.send(message); true }.getOrDefault(false)
    }

    suspend fun delete(server: ServerEntity) {
        if (RuntimeStore.state.value.serverId == server.id) {
            kill()
            delay(1500)
        }
        repository.delete(server.id)
        if (RuntimeStore.state.value.serverId == server.id) {
            RuntimeStore.reset()
            activeFile.delete()
        }
    }

    private suspend fun ensureBound() = withContext(Dispatchers.Main) {
        if (serviceMessenger.get() != null) return@withContext
        val waiter = CompletableDeferred<Boolean>()
        connectWaiter = waiter
        val intent = Intent(context, ServerHostService::class.java)
        val ok = runCatching { context.bindService(intent, connection, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        if (!ok) {
            connectWaiter = null
            throw IllegalStateException("Could not connect to the server process")
        }
        try {
            withTimeout(10_000) { waiter.await() }
        } finally {
            connectWaiter = null
        }
    }

    private fun unbindNow() {
        runCatching { context.unbindService(connection) }
        serviceMessenger.set(null)
    }

    private fun handleEvent(message: Message) {
        when (message.what) {
            ServerProtocol.EVT_STATE -> {
                val data = message.data ?: return
                val status = runCatching { ServerStatus.valueOf(data.getString("status") ?: "STOPPED") }
                    .getOrDefault(ServerStatus.STOPPED)
                val id = data.getLong("serverId", -1)
                val name = data.getString("serverName").orEmpty()
                val detail = data.getString("detail").orEmpty()
                if (id <= 0 && status == ServerStatus.STOPPED) {
                    if (RuntimeStore.state.value.isActive) {
                        RuntimeStore.setState(null, "", ServerStatus.STOPPED, "Host process ended")
                    }
                    activeFile.delete()
                    return
                }
                RuntimeStore.setState(id, name, status, detail)
                if (status == ServerStatus.INSTALLING) {
                    RuntimeStore.update { it.copy(installProgress = it.installProgress ?: 0f) }
                }
                scope.launch {
                    repository.updateStatus(id, status, detail)
                    when (status) {
                        ServerStatus.RUNNING -> repository.markStarted(id)
                        ServerStatus.STOPPED -> {
                            repository.markStopped(id)
                            activeFile.delete()
                            mainHandler.postDelayed({ if (RuntimeStore.state.value.status == ServerStatus.STOPPED) unbindNow() }, 2000)
                        }
                        ServerStatus.ERROR -> activeFile.delete()
                        else -> Unit
                    }
                }
            }
            ServerProtocol.EVT_LOG -> {
                val data = message.data ?: return
                RuntimeStore.appendLog(
                    ConsoleLine(
                        text = data.getString("line").orEmpty(),
                        stream = data.getString("stream") ?: "stdout",
                        timestamp = data.getLong("timestamp", System.currentTimeMillis()),
                    ),
                )
            }
            ServerProtocol.EVT_STATS -> {
                val data = message.data ?: return
                RuntimeStore.update { current ->
                    current.copy(
                        stats = current.stats.copy(
                            cpuPercent = data.getFloat("cpu", 0f),
                            memoryUsedMb = data.getInt("memUsed", 0),
                            memoryMaxMb = data.getInt("memMax", current.stats.memoryMaxMb),
                            onlinePlayers = data.getInt("players", current.stats.onlinePlayers),
                            maxPlayers = data.getInt("maxPlayers", current.stats.maxPlayers),
                            tps = if (data.containsKey("tps")) data.getFloat("tps", 0f) else current.stats.tps,
                            uptimeMs = data.getLong("uptime", 0),
                            networkInBytesPerSec = data.getLong("rx", 0),
                            networkOutBytesPerSec = data.getLong("tx", 0),
                            temperatureC = if (data.containsKey("temp")) data.getFloat("temp", 0f) else current.stats.temperatureC,
                        ),
                    )
                }
            }
            ServerProtocol.EVT_PLAYERS -> {
                val data = message.data ?: return
                val names = data.getString("names").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
                RuntimeStore.update { current ->
                    current.copy(
                        playerNames = names,
                        stats = current.stats.copy(
                            onlinePlayers = data.getInt("count", names.size),
                            maxPlayers = data.getInt("max", current.stats.maxPlayers),
                        ),
                    )
                }
            }
            ServerProtocol.EVT_TPS -> {
                val value = message.data?.getFloat("tps") ?: return
                RuntimeStore.update { it.copy(stats = it.stats.copy(tps = value)) }
            }
            ServerProtocol.EVT_INSTALL_DONE -> {
                val data = message.data
                val success = data?.getBoolean("success") ?: false
                val text = data?.getString("message") ?: "Installer finished"
                installResult?.complete(if (success) Result.success(text) else Result.failure(IllegalStateException(text)))
            }
        }
    }

    /**
     * Re-attach to a foreground-hosted server if the UI process was recreated.
     * The service sends a snapshot immediately after subscription.
     */
    suspend fun restoreIfActive() {
        if (!activeFile.exists()) return
        val active = runCatching {
            Network.json.decodeFromString(ActiveServer.serializer(), activeFile.readText())
        }.getOrNull() ?: run {
            activeFile.delete()
            return
        }
        runCatching {
            ensureBound()
            delay(1200)
            val state = RuntimeStore.state.value
            if (state.serverId != active.serverId) {
                unbindNow()
                activeFile.delete()
                repository.updateStatus(active.serverId, ServerStatus.STOPPED, "Host process ended")
            }
        }.onFailure {
            activeFile.delete()
            repository.updateStatus(active.serverId, ServerStatus.STOPPED, "Host process ended")
        }
    }
}

@kotlinx.serialization.Serializable
data class ActiveServer(val serverId: Long, val name: String)
