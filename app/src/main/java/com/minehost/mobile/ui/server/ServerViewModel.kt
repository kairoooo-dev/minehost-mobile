package com.minehost.mobile.ui.server

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minehost.mobile.AppContainer
import com.minehost.mobile.core.db.ServerEntity
import com.minehost.mobile.core.net.PlayitTunnel
import com.minehost.mobile.core.net.PublicIp
import com.minehost.mobile.core.server.ConsoleLine
import com.minehost.mobile.core.server.RuntimeSnapshot
import com.minehost.mobile.core.server.RuntimeStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ServerViewModel(
    private val container: AppContainer,
    private val serverId: Long,
) : ViewModel() {

    val server: StateFlow<ServerEntity?> = container.repository.observe(serverId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val runtime: StateFlow<RuntimeSnapshot> = RuntimeStore.state
        .map { snapshot -> if (snapshot.serverId == serverId) snapshot else RuntimeSnapshot(serverId = serverId) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RuntimeSnapshot(serverId = serverId))

    val logs: StateFlow<List<ConsoleLine>> = RuntimeStore.logs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _publicIp = MutableStateFlow<String?>(null)
    val publicIp: StateFlow<String?> = _publicIp.asStateFlow()

    private val _publicIpLoading = MutableStateFlow(false)
    val publicIpLoading: StateFlow<Boolean> = _publicIpLoading.asStateFlow()

    private val _upnpBusy = MutableStateFlow(false)
    val upnpBusy: StateFlow<Boolean> = _upnpBusy.asStateFlow()

    private val _upnpMapped = MutableStateFlow(false)
    val upnpMapped: StateFlow<Boolean> = _upnpMapped.asStateFlow()

    private val _upnpMessage = MutableStateFlow<String?>(null)
    val upnpMessage: StateFlow<String?> = _upnpMessage.asStateFlow()

    private val _playitBusy = MutableStateFlow(false)
    val playitBusy: StateFlow<Boolean> = _playitBusy.asStateFlow()

    init {
        refreshPublicIp()
    }

    /** Installs the playit.gg tunnel plugin so the server gets a public name. */
    fun installPlayit() {
        val current = server.value ?: return
        if (_playitBusy.value) return
        viewModelScope.launch {
            _playitBusy.value = true
            runCatching { PlayitTunnel.install(container.files, current) }
                .onSuccess {
                    _message.value = "Playit tunnel installed. Start or restart the server, then open the claim link in the console."
                }
                .onFailure {
                    _message.value = "Could not install the Playit tunnel: ${it.message ?: "unknown error"}"
                }
            _playitBusy.value = false
        }
    }

    fun refreshPublicIp(force: Boolean = true) {
        if (_publicIpLoading.value) return
        viewModelScope.launch {
            _publicIpLoading.value = true
            _publicIp.value = PublicIp.fetch(force)
            _publicIpLoading.value = false
        }
    }

    fun mapPublicPort() {
        val current = server.value ?: return
        if (_upnpBusy.value) return
        viewModelScope.launch {
            _upnpBusy.value = true
            _upnpMessage.value = null
            val result = container.upnp.map(current.port, container.files.lanAddress())
            _upnpMapped.value = result.success
            _upnpMessage.value = result.message
            if (result.externalIp != null && PublicIp.isPubliclyRoutable(result.externalIp)) {
                _publicIp.value = result.externalIp
            }
            _upnpBusy.value = false
        }
    }

    fun unmapPublicPort() {
        val current = server.value ?: return
        if (_upnpBusy.value) return
        viewModelScope.launch {
            _upnpBusy.value = true
            val result = container.upnp.unmap(current.port)
            if (result.success) _upnpMapped.value = false
            _upnpMessage.value = result.message
            _upnpBusy.value = false
        }
    }

    fun clearUpnpMessage() {
        _upnpMessage.value = null
    }

    fun start() {
        val current = server.value ?: return
        viewModelScope.launch {
            _busy.value = true
            runCatching { container.controller.start(current) }
                .onFailure { _message.value = it.message ?: "Could not start the server" }
            _busy.value = false
        }
    }

    fun stop() {
        viewModelScope.launch {
            runCatching { container.controller.stop() }
                .onFailure { _message.value = it.message ?: "Could not stop the server" }
        }
    }

    fun kill() {
        viewModelScope.launch {
            runCatching { container.controller.kill() }
                .onFailure { _message.value = it.message ?: "Could not kill the server" }
        }
    }

    fun restart() {
        val current = server.value ?: return
        viewModelScope.launch {
            _busy.value = true
            runCatching { container.controller.restart(current) }
                .onFailure { _message.value = it.message ?: "Could not restart the server" }
            _busy.value = false
        }
    }

    fun acceptEula() {
        val current = server.value ?: return
        viewModelScope.launch {
            runCatching { container.repository.save(current.copy(eulaAccepted = true)) }
                .onSuccess { _message.value = "EULA accepted" }
                .onFailure { _message.value = it.message ?: "Could not accept the EULA" }
        }
    }

    fun save(updated: ServerEntity) {
        val wasCrossplay = server.value?.crossplay == true
        viewModelScope.launch {
            runCatching { container.repository.save(updated) }
                .onSuccess {
                    if (wasCrossplay && !updated.crossplay) {
                        runCatching { container.crossplay.remove(updated.id) }
                    }
                    _message.value = "Server settings saved"
                }
                .onFailure { _message.value = it.message ?: "Could not save server settings" }
        }
    }

    fun delete(onDeleted: () -> Unit) {
        val current = server.value ?: return
        viewModelScope.launch {
            _busy.value = true
            runCatching { container.controller.delete(current) }
                .onSuccess { onDeleted() }
                .onFailure { _message.value = it.message ?: "Could not delete the server" }
            _busy.value = false
        }
    }

    fun sendCommand(command: String): Boolean {
        if (command.isBlank()) return false
        val sent = container.controller.sendCommand(command)
        if (!sent) _message.value = "The server is not running"
        return sent
    }

    fun clearLogs() = RuntimeStore.clearLogs()

    fun requestBridge(): Boolean = container.consoleBridge.isRunning

    fun address(port: Int): String = "${container.files.lanAddress()}:$port"

    fun directory(): String = container.files.directory(serverId).absolutePath

    fun consoleLogPath(): String = container.files.consoleLog(serverId).absolutePath

    fun consumeMessage() {
        _message.value = null
    }
}
