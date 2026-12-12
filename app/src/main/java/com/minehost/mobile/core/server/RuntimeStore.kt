package com.minehost.mobile.core.server

import com.minehost.mobile.core.model.ServerStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class ConsoleLine(
    val text: String,
    val stream: String,
    val timestamp: Long = System.currentTimeMillis(),
)

data class RuntimeStats(
    val cpuPercent: Float = 0f,
    val memoryUsedMb: Int = 0,
    val memoryMaxMb: Int = 0,
    val onlinePlayers: Int = 0,
    val maxPlayers: Int = 0,
    val tps: Float? = null,
    val uptimeMs: Long = 0,
    val networkInBytesPerSec: Long = 0,
    val networkOutBytesPerSec: Long = 0,
    val temperatureC: Float? = null,
)

data class RuntimeSnapshot(
    val serverId: Long? = null,
    val serverName: String = "",
    val status: ServerStatus = ServerStatus.STOPPED,
    val detail: String = "",
    val stats: RuntimeStats = RuntimeStats(),
    val playerNames: List<String> = emptyList(),
    val installProgress: Float? = null,
    val lastError: String? = null,
) {
    val isActive: Boolean get() = status == ServerStatus.RUNNING || status == ServerStatus.STARTING || status == ServerStatus.STOPPING
}

object RuntimeStore {
    private const val MAX_LINES = 4000
    private val _state = MutableStateFlow(RuntimeSnapshot())
    val state: StateFlow<RuntimeSnapshot> = _state.asStateFlow()

    private val _logs = MutableStateFlow<List<ConsoleLine>>(emptyList())
    val logs: StateFlow<List<ConsoleLine>> = _logs.asStateFlow()

    fun update(block: (RuntimeSnapshot) -> RuntimeSnapshot) = _state.update(block)

    fun setState(
        serverId: Long?,
        serverName: String,
        status: ServerStatus,
        detail: String = "",
        error: String? = null,
    ) {
        _state.update {
            it.copy(
                serverId = serverId,
                serverName = serverName,
                status = status,
                detail = detail,
                lastError = error,
                installProgress = if (status == ServerStatus.INSTALLING) it.installProgress else null,
            )
        }
    }

    fun appendLog(line: ConsoleLine) {
        _logs.update { current ->
            val next = if (current.size >= MAX_LINES) current.drop(current.size - MAX_LINES + 1) + line else current + line
            next
        }
    }

    fun clearLogs() = _logs.update { emptyList() }

    fun replaceLogs(lines: List<ConsoleLine>) = _logs.update { lines.takeLast(MAX_LINES) }

    fun reset() {
        _state.value = RuntimeSnapshot()
        _logs.value = emptyList()
    }
}
