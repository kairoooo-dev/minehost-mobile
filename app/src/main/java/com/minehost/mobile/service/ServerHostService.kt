package com.minehost.mobile.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.PowerManager
import android.os.RemoteException
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.minehost.mobile.MainActivity
import com.minehost.mobile.R
import com.minehost.mobile.core.jvm.JvmExitCallback
import com.minehost.mobile.core.jvm.NativeJvm
import com.minehost.mobile.core.model.InstallSpec
import com.minehost.mobile.core.model.LaunchSpec
import com.minehost.mobile.core.model.ServerSoftware
import com.minehost.mobile.core.model.ServerStatus
import com.minehost.mobile.core.net.Network
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.ArrayDeque
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max

class ServerHostService : Service() {

    private enum class Mode { IDLE, SERVER, INSTALLER }

    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private val clients = CopyOnWriteArrayList<Messenger>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var mode = Mode.IDLE
    private var status = ServerStatus.STOPPED
    private var serverId: Long = -1
    private var serverName = ""
    private var software = ""
    private var startupAt = 0L
    private var installSpec: InstallSpec? = null
    private var launchSpec: LaunchSpec? = null

    private var stdinFd: FileDescriptor? = null
    private var savedIn: FileDescriptor? = null
    private var savedOut: FileDescriptor? = null
    private var savedErr: FileDescriptor? = null
    private var outReadFd: FileDescriptor? = null
    private var errReadFd: FileDescriptor? = null
    private var stdioReady = false
    private val stdinLock = Any()
    private val exitLatch = CountDownLatch(1)
    private var lastExitFailed = false
    private var lastExitCode = 0
    private var statsJob: Job? = null
    private var stopWatchdog: Job? = null

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var consoleWriter: OutputStreamWriter? = null
    private val recentLines = ArrayDeque<String>()
    private val players = Collections.synchronizedSet(linkedSetOf<String>())
    private var maxPlayers = 0
    private var tps: Float? = null
    private var lastCommandPoll = 0L

    private var lastCpuTicks = 0L
    private var lastCpuAt = 0L
    private var lastRx = -1L
    private var lastTx = -1L
    private var lastNetworkAt = 0L
    private var initialized = false

    private val messenger: Messenger by lazy {
        Messenger(Handler(thread.looper) { message ->
            when (message.what) {
                ServerProtocol.MSG_SUBSCRIBE -> {
                    message.replyTo?.let { if (!clients.contains(it)) clients.add(it) }
                    sendSnapshot(message.replyTo)
                }
                ServerProtocol.MSG_COMMAND -> {
                    val command = message.data?.getString("command") ?: message.obj as? String
                    if (!command.isNullOrBlank()) writeCommand(command)
                }
                ServerProtocol.MSG_STOP -> handler.post { stopServer() }
                ServerProtocol.MSG_KILL -> handler.post { killProcessNow("Killed by user") }
            }
            true
        })
    }

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("minehost-host").apply { start() }
        handler = Handler(thread.looper)
        createChannel()
        runCatching { System.loadLibrary("c++_shared") }
        JvmExitCallback.listener = { code, failed ->
            handler.post { onJvmExit(code, failed) }
        }
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        startForegroundCompat(buildNotification("Preparing…", ServerStatus.INSTALLING))
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent.action) {
            ServerProtocol.ACTION_START -> {
                val json = intent.getStringExtra(ServerProtocol.EXTRA_LAUNCH_SPEC)
                if (json.isNullOrBlank()) {
                    failAndStop("Missing server launch specification")
                } else {
                    handler.post {
                        runCatching { Network.json.decodeFromString<LaunchSpec>(json) }
                            .onSuccess(::startServer)
                            .onFailure { failAndStop("Invalid launch specification: ${it.message}") }
                    }
                }
            }
            ServerProtocol.ACTION_INSTALL -> {
                val json = intent.getStringExtra(ServerProtocol.EXTRA_INSTALL_SPEC)
                if (json.isNullOrBlank()) {
                    failAndStop("Missing installer specification")
                } else {
                    handler.post {
                        runCatching { Network.json.decodeFromString<InstallSpec>(json) }
                            .onSuccess(::runInstaller)
                            .onFailure { failInstaller("Invalid installer specification: ${it.message}") }
                    }
                }
            }
            ServerProtocol.ACTION_STOP -> handler.post { stopServer() }
            ServerProtocol.ACTION_KILL -> handler.post { killProcessNow("Killed by user") }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startServer(spec: LaunchSpec) {
        if (mode != Mode.IDLE) {
            failAndStop("Another server operation is already in progress")
            return
        }
        launchSpec = spec
        serverId = spec.serverId
        serverName = spec.serverName
        software = spec.software
        maxPlayers = spec.maxPlayers
        startupAt = System.currentTimeMillis()
        initialized = true
        mode = Mode.SERVER
        setState(ServerStatus.STARTING, "Starting Java ${spec.javaMajor}…")
        updateNotification(ServerStatus.STARTING, "Starting…", null)
        acquireLocks()

        try {
            if (!File(spec.libJvm).isFile) error("Java runtime is missing: ${spec.libJvm}")
            if (!File(spec.directory).isDirectory) error("Server directory is missing")
            if (spec.mainClass.isBlank()) error("No main class was found in the server JAR")

            NativeJvm.chdir(spec.directory)
            redirectStdio(File(spec.consoleLog))
            val options = mutableListOf<String>()
            options += "-Djava.class.path=${spec.classpath.joinToString(File.pathSeparator)}"
            options += "-Duser.dir=${spec.directory}"
            options += "-Djava.awt.headless=true"
            options += "-Dfile.encoding=UTF-8"
            options += "-Dterminal.ansi=true"
            options += "-Dterminal.jline=false"
            options += "-Djava.net.preferIPv4Stack=true"
            options += "-Xms${minOf(512, spec.ramMb)}M"
            options += "-Xmx${spec.ramMb}M"
            if (spec.jvmOptions.none { it.startsWith("-XX:+UseG1GC") || it.startsWith("-XX:+UseZGC") }) {
                options += "-XX:+UseG1GC"
            }
            options += "-XX:+ParallelRefProcEnabled"
            options += "-XX:MaxGCPauseMillis=200"
            options += "-XX:+DisableExplicitGC"

            // Paperclip (Paper, Purpur, Folia, Leaf, Pufferfish) refuses to boot on
            // non-GA Java builds. Android OpenJDK reports versions such as
            // "21.0.1-internal", so enable Paper's documented override or the server
            // dies with "Unsupported Java detected". The runtime is still a real,
            // feature-complete Java 21; the suffix only reflects the Android build.
            if (ServerSoftware.fromKey(spec.software).usesPaperclip &&
                (options + spec.jvmOptions).none { it.startsWith("-DPaper.IgnoreJavaVersion") }
            ) {
                options += "-DPaper.IgnoreJavaVersion=true"
            }

            options += spec.jvmOptions
            options += "-Dminehost.server.id=${spec.serverId}"

            val result = NativeJvm.nativeStart(
                libJvm = spec.libJvm,
                javaHome = spec.javaHome,
                mainClass = spec.mainClass,
                initLog = spec.initLog,
                jvmOptions = options.toTypedArray(),
                args = spec.args.toTypedArray(),
                waitForThreads = spec.waitForThreads,
                javaMajor = spec.javaMajor,
            )
            if (result != 0) error("JVM launcher failed to start (code $result)")
            setState(ServerStatus.STARTING, "JVM started, loading world…")
            startStats()
            startStopWatchdog()
            appendLog("[MineHost] Starting ${spec.serverName} · ${spec.software} ${spec.version}", "system")
        } catch (e: Exception) {
            appendLog("[MineHost] ${e.message}", "stderr")
            setState(ServerStatus.ERROR, e.message ?: "Failed to start")
            finishProcess(killAfter = true)
        }
    }

    private fun runInstaller(spec: InstallSpec) {
        if (mode != Mode.IDLE) {
            failInstaller("Another server operation is already in progress")
            return
        }
        installSpec = spec
        serverId = spec.serverId
        serverName = spec.serverName
        initialized = true
        mode = Mode.INSTALLER
        setState(ServerStatus.INSTALLING, "Running server installer…")
        updateNotification(ServerStatus.INSTALLING, "Installing server…", null)
        acquireLocks()
        try {
            if (!File(spec.installerJar).isFile) error("Installer JAR is missing")
            NativeJvm.chdir(spec.directory)
            redirectStdio(File(spec.initLog).let { File(it.parentFile, "installer.log") })
            val options = listOf(
                "-Djava.class.path=${spec.installerJar}",
                "-Duser.dir=${spec.directory}",
                "-Djava.awt.headless=true",
                "-Dfile.encoding=UTF-8",
                "-Xms256M",
                "-Xmx1536M",
            )
            val result = NativeJvm.nativeStart(
                libJvm = spec.libJvm,
                javaHome = spec.javaHome,
                mainClass = spec.mainClass,
                initLog = spec.initLog,
                jvmOptions = options.toTypedArray(),
                args = spec.args.toTypedArray(),
                waitForThreads = false,
                javaMajor = spec.javaMajor,
            )
            if (result != 0) error("Could not start the installer JVM (code $result)")
            appendLog("[MineHost] Server installer started. This can take several minutes.", "system")
        } catch (e: Exception) {
            failInstaller(e.message ?: "Installer failed")
        }
    }

    private fun onJvmExit(code: Int, failed: Boolean) {
        if (exitLatch.count > 0) {
            lastExitCode = code
            lastExitFailed = failed
            exitLatch.countDown()
        }
        if (mode == Mode.INSTALLER) {
            val success = code == 0 && !failed
            val message = if (success) "Installer completed" else "Installer exited with code $code"
            appendLog("[MineHost] $message", if (success) "system" else "stderr")
            broadcastInstallDone(success, message)
            setState(if (success) ServerStatus.INSTALLING else ServerStatus.ERROR, message)
            finishProcess(killAfter = true, delayMs = 1200)
            return
        }
        if (mode == Mode.SERVER) {
            val finalStatus = when {
                status == ServerStatus.STOPPING -> ServerStatus.STOPPED
                failed || code != 0 -> ServerStatus.ERROR
                else -> ServerStatus.STOPPED
            }
            setState(finalStatus, if (finalStatus == ServerStatus.ERROR) "Server exited with code $code" else "Server stopped")
            appendLog("[MineHost] Server process exited (code $code)", "system")
            finishProcess(killAfter = true, delayMs = 900)
        }
    }

    private fun finishProcess(killAfter: Boolean, delayMs: Long = 600) {
        statsJob?.cancel()
        stopWatchdog?.cancel()
        closeStdio()
        releaseLocks()
        if (mode == Mode.INSTALLER) {
            handler.postDelayed({
                if (killAfter) killSelf()
            }, delayMs)
        } else {
            updateNotification(status, status.detail(), null)
            handler.postDelayed({
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                if (killAfter) handler.postDelayed({ killSelf() }, 350)
            }, delayMs)
        }
    }

    private fun stopServer() {
        if (mode == Mode.INSTALLER) {
            killProcessNow("Installer cancelled")
            return
        }
        if (mode != Mode.SERVER || stdinFd == null) {
            setState(ServerStatus.STOPPED, "Server is not running")
            finishProcess(killAfter = true)
            return
        }
        if (status == ServerStatus.STOPPING) return
        setState(ServerStatus.STOPPING, "Sending stop command…")
        updateNotification(ServerStatus.STOPPING, "Stopping…", null)
        writeCommand("stop")
        appendLog("[MineHost] Stop requested", "system")
        scope.launch {
            delay(45_000)
            if (mode == Mode.SERVER && exitLatch.count > 0) {
                appendLog("[MineHost] Server did not stop in time; killing process", "stderr")
                killSelf()
            }
        }
    }

    private fun killProcessNow(reason: String) {
        setState(ServerStatus.ERROR, reason)
        appendLog("[MineHost] $reason", "stderr")
        sendState()
        handler.postDelayed({ killSelf() }, 250)
    }

    private fun killSelf() {
        runCatching { closeStdio() }
        runCatching { releaseLocks() }
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    private fun failAndStop(message: String) {
        setState(ServerStatus.ERROR, message)
        appendLog("[MineHost] $message", "stderr")
        finishProcess(killAfter = true)
    }

    private fun failInstaller(message: String) {
        appendLog("[MineHost] $message", "stderr")
        broadcastInstallDone(false, message)
        setState(ServerStatus.ERROR, message)
        finishProcess(killAfter = true)
    }

    private fun startStats() {
        statsJob?.cancel()
        statsJob = scope.launch {
            while (isActive && mode == Mode.SERVER) {
                delay(2000)
                readStats()
                maybePollServer()
            }
        }
    }

    private fun startStopWatchdog() {
        stopWatchdog?.cancel()
        stopWatchdog = scope.launch {
            while (isActive && mode == Mode.SERVER) {
                delay(1000)
                if (exitLatch.count == 0L) break
                // If the JVM died without invoking the callback, reflect it.
                if (!processAlive()) {
                    handler.post { onJvmExit(1, true) }
                    break
                }
            }
        }
    }

    private fun processAlive(): Boolean = try {
        File("/proc/self/stat").readText().isNotBlank()
    } catch (_: Exception) {
        false
    }

    private fun maybePollServer() {
        if (status != ServerStatus.RUNNING) return
        val now = System.currentTimeMillis()
        if (now - lastCommandPoll < 30_000) return
        lastCommandPoll = now
        if (software in setOf("paper", "purpur", "folia", "leaf", "pufferfish")) writeCommand("tps")
        writeCommand("list")
    }

    private fun readStats(): Long {
        var cpu = 0f
        var rssMb = 0
        var uptime = 0L
        try {
            val stat = File("/proc/self/stat").readText()
            val close = stat.lastIndexOf(')')
            if (close > 0) {
                val parts = stat.substring(close + 2).split(' ')
                val ticks = (parts.getOrNull(11)?.toLongOrNull() ?: 0L) +
                    (parts.getOrNull(12)?.toLongOrNull() ?: 0L)
                val now = SystemClock.elapsedRealtime()
                val elapsed = now - lastCpuAt
                if (lastCpuAt > 0 && elapsed > 0) {
                    val delta = (ticks - lastCpuTicks).coerceAtLeast(0)
                    val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
                    cpu = ((delta * 1000.0 / 100.0 / elapsed) * 100.0 / cores).toFloat().coerceIn(0f, 100f)
                }
                lastCpuTicks = ticks
                lastCpuAt = now
                val pages = parts.getOrNull(21)?.toLongOrNull() ?: 0
                rssMb = (pages * Os.sysconf(OsConstants._SC_PAGE_SIZE) / 1024 / 1024).toInt()
                uptime = System.currentTimeMillis() - startupAt
            }
        } catch (_: Exception) {
        }

        var rxPerSec = 0L
        var txPerSec = 0L
        try {
            var rx = 0L
            var tx = 0L
            File("/proc/net/dev").readLines().drop(2).forEach { line ->
                val parts = line.split(':')
                if (parts.size == 2) {
                    val values = parts[1].trim().split(Regex("\\s+"))
                    rx += values.getOrNull(0)?.toLongOrNull() ?: 0
                    tx += values.getOrNull(8)?.toLongOrNull() ?: 0
                }
            }
            val now = SystemClock.elapsedRealtime()
            if (lastNetworkAt > 0) {
                val seconds = ((now - lastNetworkAt) / 1000.0).coerceAtLeast(0.001)
                if (lastRx >= 0) rxPerSec = ((rx - lastRx) / seconds).toLong().coerceAtLeast(0L)
                if (lastTx >= 0) txPerSec = ((tx - lastTx) / seconds).toLong().coerceAtLeast(0L)
            }
            lastRx = rx
            lastTx = tx
            lastNetworkAt = now
        } catch (_: Exception) {
        }

        val temperature = readTemperature()
        val message = Message.obtain(null, ServerProtocol.EVT_STATS)
        message.data = Bundle().apply {
            putFloat("cpu", cpu)
            putInt("memUsed", rssMb)
            putInt("memMax", launchSpec?.ramMb ?: 0)
            putInt("players", players.size)
            putInt("maxPlayers", maxPlayers)
            putLong("uptime", uptime)
            putLong("rx", rxPerSec)
            putLong("tx", txPerSec)
            tps?.let { putFloat("tps", it) }
            temperature?.let { putFloat("temp", it) }
        }
        broadcast(message)
        return rssMb.toLong()
    }

    private fun readTemperature(): Float? = runCatching {
        File("/sys/class/thermal").listFiles()
            ?.filter { it.name.startsWith("thermal_zone") }
            ?.mapNotNull { zone ->
                val value = File(zone, "temp").readText().trim().toFloatOrNull() ?: return@mapNotNull null
                val celsius = if (value > 1000) value / 1000 else value
                celsius.takeIf { it in 10f..110f }
            }
            ?.maxOrNull()
    }.getOrNull()

    private fun redirectStdio(consoleFile: File) {
        if (stdioReady) return
        consoleFile.parentFile?.mkdirs()
        consoleWriter = OutputStreamWriter(FileOutputStream(consoleFile, true), StandardCharsets.UTF_8)
        val input = Os.pipe()
        val output = Os.pipe()
        val error = Os.pipe()
        savedIn = Os.dup(FileDescriptor.`in`)
        savedOut = Os.dup(FileDescriptor.out)
        savedErr = Os.dup(FileDescriptor.err)
        Os.dup2(input[0], 0)
        Os.dup2(output[1], 1)
        Os.dup2(error[1], 2)
        val stdin = input[1]
        val outRead = output[0]
        val errRead = error[0]
        stdinFd = stdin
        outReadFd = outRead
        errReadFd = errRead
        Os.close(input[0])
        Os.close(output[1])
        Os.close(error[1])
        stdioReady = true
        Thread({ pump(outRead, "stdout") }, "minehost-stdout").apply { isDaemon = true }.start()
        Thread({ pump(errRead, "stderr") }, "minehost-stderr").apply { isDaemon = true }.start()
        appendLog("--- MineHost console session ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())} ---", "system")
    }

    private fun closeStdio() {
        if (!stdioReady) return
        stdioReady = false
        runCatching { stdinFd?.let { Os.close(it) } }
        stdinFd = null
        runCatching { savedIn?.let { Os.dup2(it, 0) } }
        runCatching { savedOut?.let { Os.dup2(it, 1) } }
        runCatching { savedErr?.let { Os.dup2(it, 2) } }
        runCatching { listOfNotNull(savedIn, savedOut, savedErr).forEach { Os.close(it) } }
        savedIn = null
        savedOut = null
        savedErr = null
        runCatching { consoleWriter?.close() }
        consoleWriter = null
    }

    private fun pump(fd: FileDescriptor, stream: String) {
        val buffer = ByteArray(8192)
        val pending = StringBuilder()
        try {
            while (stdioReady) {
                val read = Os.read(fd, buffer, 0, buffer.size)
                if (read <= 0) break
                pending.append(String(buffer, 0, read, StandardCharsets.UTF_8))
                while (true) {
                    val newline = pending.indexOf("\n")
                    if (newline < 0) {
                        if (pending.length > 32_768) {
                            val chunk = pending.toString()
                            pending.setLength(0)
                            handler.post { ingestLog(chunk, stream) }
                        }
                        break
                    }
                    val line = pending.substring(0, newline).trimEnd('\r')
                    pending.delete(0, newline + 1)
                    handler.post { ingestLog(line, stream) }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun ingestLog(raw: String, stream: String) {
        val line = raw.replace(Regex("\\u001B\\[[;\\d?]*[ -/]*[@-~]"), "").replace("\r", "")
        if (line.isBlank() && stream == "stdout") return

        appendLog(line, stream)
        detectState(line)
        detectPlayers(line)
        detectTps(line)
    }

    private fun appendLog(line: String, stream: String) {
        synchronized(recentLines) {
            recentLines.addLast(line)
            while (recentLines.size > 800) recentLines.removeFirst()
        }
        runCatching {
            consoleWriter?.apply {
                write(line)
                write("\n")
                flush()
            }
        }
        val message = Message.obtain(null, ServerProtocol.EVT_LOG)
        message.data = Bundle().apply {
            putString("line", line)
            putString("stream", stream)
            putLong("timestamp", System.currentTimeMillis())
        }
        broadcast(message)
    }

    private fun detectState(line: String) {
        when {
            line.contains("Done (") && status != ServerStatus.RUNNING -> {
                status = ServerStatus.RUNNING
                setState(ServerStatus.RUNNING, "Ready")
                updateNotification(ServerStatus.RUNNING, "Running", null)
            }
            line.contains("Stopping server") || line.contains("Stopping the server") -> {
                if (status == ServerStatus.RUNNING) setState(ServerStatus.STOPPING, "Stopping…")
            }
            line.contains("You need to agree to the EULA") || line.contains("Failed to load eula") -> {
                setState(ServerStatus.ERROR, "Minecraft EULA is not accepted")
            }
            line.startsWith("Exception") || line.contains("SEVERE") || line.contains("FATAL") -> {
                if (status != ServerStatus.RUNNING) {
                    setState(status, "Server reported an error; see console")
                }
            }
        }
    }

    private fun detectPlayers(line: String) {
        val join = Regex("]:\\s*([A-Za-z0-9_]{1,16}) joined the game").find(line)
        val leave = Regex("]:\\s*([A-Za-z0-9_]{1,16}) left the game").find(line)
        if (join != null) {
            players.add(join.groupValues[1])
            sendPlayers()
            updateNotification(status, status.detail(), players.size)
        } else if (leave != null) {
            players.remove(leave.groupValues[1])
            sendPlayers()
            updateNotification(status, status.detail(), players.size)
        }
        val list = Regex("There are (\\d+) of a max of (\\d+) players online:?\\s*(.*)").find(line)
        if (list != null) {
            maxPlayers = list.groupValues[2].toIntOrNull() ?: maxPlayers
            players.clear()
            list.groupValues[3].split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { players.add(it) }
            sendPlayers()
            updateNotification(status, status.detail(), players.size)
        }
    }

    private fun detectTps(line: String) {
        val match = Regex("TPS from last 1m, 5m, 15m:\\s*([0-9]+(?:[.,][0-9]+)?)").find(line) ?: return
        val value = match.groupValues[1].replace(',', '.').toFloatOrNull() ?: return
        tps = value
        val message = Message.obtain(null, ServerProtocol.EVT_TPS)
        message.data = Bundle().apply { putFloat("tps", value) }
        broadcast(message)
    }

    private fun setState(newStatus: ServerStatus, detail: String) {
        status = newStatus
        if (newStatus == ServerStatus.RUNNING) maxPlayers = launchSpec?.maxPlayers ?: maxPlayers
        val message = Message.obtain(null, ServerProtocol.EVT_STATE)
        message.data = Bundle().apply {
            putString("status", newStatus.name)
            putString("detail", detail)
            putLong("serverId", serverId)
            putString("serverName", serverName)
        }
        broadcast(message)
        updateNotification(newStatus, detail, players.size)
    }

    private fun sendState() {
        val message = Message.obtain(null, ServerProtocol.EVT_STATE)
        message.data = Bundle().apply {
            putString("status", status.name)
            putString("detail", status.detail())
            putLong("serverId", serverId)
            putString("serverName", serverName)
        }
        broadcast(message)
    }

    private fun sendPlayers() {
        val message = Message.obtain(null, ServerProtocol.EVT_PLAYERS)
        message.data = Bundle().apply {
            putString("names", players.joinToString(","))
            putInt("count", players.size)
            putInt("max", maxPlayers)
        }
        broadcast(message)
    }

    private fun sendSnapshot(target: Messenger?) {
        if (target == null) return
        val state = Message.obtain(null, ServerProtocol.EVT_STATE)
        state.data = Bundle().apply {
            putString("status", status.name)
            putString("detail", status.detail())
            putLong("serverId", serverId)
            putString("serverName", serverName)
        }
        send(target, state)
        sendPlayers()
        if (recentLines.isNotEmpty()) {
            synchronized(recentLines) {
                recentLines.toList().takeLast(300).forEach { line ->
                    val message = Message.obtain(null, ServerProtocol.EVT_LOG)
                    message.data = Bundle().apply {
                        putString("line", line)
                        putString("stream", "stdout")
                        putLong("timestamp", System.currentTimeMillis())
                    }
                    send(target, message)
                }
            }
        }
    }

    private fun broadcast(message: Message) {
        clients.forEach { client -> send(client, message) }
    }

    private fun send(client: Messenger, message: Message) {
        try {
            client.send(Message.obtain(message))
        } catch (_: RemoteException) {
            clients.remove(client)
        } catch (_: Exception) {
            clients.remove(client)
        }
    }

    private fun broadcastInstallDone(success: Boolean, message: String) {
        val result = Message.obtain(null, ServerProtocol.EVT_INSTALL_DONE)
        result.data = Bundle().apply {
            putBoolean("success", success)
            putString("message", message)
            putLong("serverId", serverId)
        }
        broadcast(result)
    }

    private fun writeCommand(command: String) {
        val clean = command.trim().removePrefix("/")
        if (clean.isEmpty()) return
        val fd = stdinFd
        if (fd == null) {
            appendLog("[MineHost] Server console is not ready", "stderr")
            return
        }
        try {
            synchronized(stdinLock) {
                val bytes = (clean + "\n").toByteArray(StandardCharsets.UTF_8)
                Os.write(fd, bytes, 0, bytes.size)
            }
        } catch (e: Exception) {
            appendLog("[MineHost] Could not send command: ${e.message}", "stderr")
        }
    }

    private fun acquireLocks() {
        if (wakeLock == null) {
            wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MineHost::server")
                .apply { setReferenceCounted(false); acquire() }
        }
        if (wifiLock == null) {
            wifiLock = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "MineHost::wifi")
                .apply { setReferenceCounted(false); acquire() }
        }
    }

    private fun releaseLocks() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        wifiLock = null
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.notification_channel_name), NotificationManager.IMPORTANCE_LOW).apply {
                    description = getString(R.string.notification_channel_description)
                    setShowBadge(false)
                },
            )
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun updateNotification(status: ServerStatus, detail: String, online: Int?) {
        if (status == ServerStatus.STOPPED && !initialized) return
        runCatching {
            val text = buildString {
                append(detail.ifBlank { status.label })
                if (online != null && maxPlayers > 0) append(" · $online/$maxPlayers players")
            }
            val notification = buildNotification(text, status)
            val manager = getSystemService(NotificationManager::class.java)
            manager.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(text: String, status: ServerStatus): Notification {
        val open = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this,
            2,
            Intent(this, ServerHostService::class.java).setAction(ServerProtocol.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_server)
            .setContentTitle(if (serverName.isBlank()) "MineHost" else "MineHost · $serverName")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(status != ServerStatus.STOPPED && status != ServerStatus.ERROR)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (status != ServerStatus.STOPPING) {
            builder.addAction(0, "Stop server", stop)
        }
        return builder.build()
    }

    override fun onDestroy() {
        scope.cancel()
        statsJob?.cancel()
        stopWatchdog?.cancel()
        closeStdio()
        releaseLocks()
        clients.clear()
        JvmExitCallback.listener = null
        super.onDestroy()
        thread.quitSafely()
    }

    private fun ServerStatus.detail(): String = when (this) {
        ServerStatus.NOT_INSTALLED -> "Waiting for installation"
        ServerStatus.INSTALLING -> "Installing server"
        ServerStatus.STOPPED -> "Stopped"
        ServerStatus.STARTING -> "Starting"
        ServerStatus.RUNNING -> "Running"
        ServerStatus.STOPPING -> "Stopping"
        ServerStatus.ERROR -> "Stopped with errors"
    }

    companion object {
        const val CHANNEL_ID = "minehost_server"
        const val NOTIFICATION_ID = 4101
    }
}
