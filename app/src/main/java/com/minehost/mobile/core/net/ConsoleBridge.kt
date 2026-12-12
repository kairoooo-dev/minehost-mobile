package com.minehost.mobile.core.net

import com.minehost.mobile.core.server.ConsoleLine
import com.minehost.mobile.core.server.RuntimeStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.java_websocket.WebSocket
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.server.WebSocketServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArraySet

@Serializable
private data class BridgeCommand(val command: String = "", val type: String = "command")

@Serializable
private data class BridgeEvent(
    val type: String,
    val line: String? = null,
    val stream: String? = null,
    val timestamp: Long = 0,
    val serverId: Long? = null,
)

/**
 * Small loopback-only WebSocket bridge for the live console. It lets desktop
 * tooling attach to the same console that the app shows, without exposing a
 * port to the LAN. Binds strictly to 127.0.0.1.
 */
class ConsoleBridge(
    private val scope: CoroutineScope,
    private val sendCommand: (String) -> Boolean,
) {
    private var server: BridgeServer? = null
    private var pump: Job? = null
    private var startedPort: Int = -1

    val isRunning: Boolean get() = server != null
    val port: Int get() = startedPort

    @Synchronized
    fun start(port: Int) {
        if (server != null && startedPort == port) return
        stop()
        val instance = runCatching { BridgeServer(InetSocketAddress("127.0.0.1", port), sendCommand) }.getOrNull() ?: return
        runCatching { instance.start() }.onFailure { return }
        server = instance
        startedPort = port
        pump = scope.launch {
            var sent = RuntimeStore.logs.value.size
            RuntimeStore.logs.collect { lines ->
                if (lines.size < sent) sent = 0
                if (lines.size > sent) {
                    lines.drop(sent).forEach { line ->
                        instance.broadcastLine(line)
                    }
                    sent = lines.size
                }
            }
        }
    }

    @Synchronized
    fun stop() {
        pump?.cancel()
        pump = null
        val current = server
        server = null
        startedPort = -1
        if (current != null) {
            runCatching { current.stop(1000) }
        }
    }

    private class BridgeServer(
        address: InetSocketAddress,
        private val sendCommand: (String) -> Boolean,
    ) : WebSocketServer(address) {
        private val sockets = CopyOnWriteArraySet<WebSocket>()

        override fun onOpen(conn: WebSocket, handshake: ClientHandshake) {
            sockets.add(conn)
            conn.send(Network.json.encodeToString(BridgeEvent(type = "hello", line = "MineHost console bridge")))
            RuntimeStore.logs.value.takeLast(200).forEach { conn.send(Network.json.encodeToString(it.toEvent())) }
        }

        override fun onClose(conn: WebSocket, code: Int, reason: String, remote: Boolean) {
            sockets.remove(conn)
        }

        override fun onMessage(conn: WebSocket, message: String) {
            val command = runCatching {
                Network.json.decodeFromString<BridgeCommand>(message).command
            }.getOrElse { message }
            val clean = command.trim().removePrefix("/")
            if (clean.isBlank()) return
            val sent = sendCommand(clean)
            conn.send(
                Network.json.encodeToString(
                    BridgeEvent(
                        type = if (sent) "ack" else "error",
                        line = if (sent) clean else "Server console is not available",
                        timestamp = System.currentTimeMillis(),
                    ),
                ),
            )
            if (sent) {
                // Echo the command locally so every attached console shows it.
                RuntimeStore.appendLog(ConsoleLine("> $clean", "command"))
            }
        }

        override fun onError(conn: WebSocket?, ex: Exception) {
            if (conn != null) sockets.remove(conn)
        }

        override fun onStart() = Unit

        fun broadcastLine(line: ConsoleLine) {
            if (sockets.isEmpty()) return
            val payload = Network.json.encodeToString(line.toEvent())
            sockets.forEach { socket ->
                runCatching { if (socket.isOpen) socket.send(payload) }
            }
        }

        private fun ConsoleLine.toEvent() = BridgeEvent(
            type = "line",
            line = text,
            stream = stream,
            timestamp = timestamp,
            serverId = RuntimeStore.state.value.serverId,
        )
    }
}
