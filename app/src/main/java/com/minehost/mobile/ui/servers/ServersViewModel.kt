package com.minehost.mobile.ui.servers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minehost.mobile.AppContainer
import com.minehost.mobile.core.db.ServerEntity
import com.minehost.mobile.core.server.RuntimeSnapshot
import com.minehost.mobile.core.server.RuntimeStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ServersViewModel(private val container: AppContainer) : ViewModel() {
    val servers: StateFlow<List<ServerEntity>> = container.repository.servers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val runtime: StateFlow<RuntimeSnapshot> = RuntimeStore.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RuntimeSnapshot())

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun start(server: ServerEntity) {
        viewModelScope.launch {
            runCatching { container.controller.start(server) }
                .onFailure { _message.value = it.message ?: "Could not start the server" }
        }
    }

    fun stop() {
        viewModelScope.launch {
            runCatching { container.controller.stop() }
                .onFailure { _message.value = it.message ?: "Could not stop the server" }
        }
    }

    fun delete(server: ServerEntity) {
        viewModelScope.launch {
            runCatching { container.controller.delete(server) }
                .onFailure { _message.value = it.message ?: "Could not delete the server" }
        }
    }

    fun consumeMessage() {
        _message.value = null
    }
}
