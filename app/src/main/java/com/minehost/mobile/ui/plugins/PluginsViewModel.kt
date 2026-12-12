package com.minehost.mobile.ui.plugins

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minehost.mobile.AppContainer
import com.minehost.mobile.core.db.ServerEntity
import com.minehost.mobile.core.plugins.DiscoverPlugin
import com.minehost.mobile.core.plugins.InstalledPlugin
import com.minehost.mobile.core.plugins.PluginSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PluginsUiState(
    val tab: Int = 0,
    val installed: List<InstalledPlugin> = emptyList(),
    val results: List<DiscoverPlugin> = emptyList(),
    val source: PluginSource = PluginSource.MODRINTH,
    val query: String = "",
    val searching: Boolean = false,
    val busy: Boolean = false,
    val checkingUpdates: Boolean = false,
    val message: String? = null,
)

class PluginsViewModel(
    private val container: AppContainer,
    private val serverId: Long,
) : ViewModel() {
    val server: StateFlow<ServerEntity?> = container.repository.observe(serverId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _state = MutableStateFlow(PluginsUiState())
    val state: StateFlow<PluginsUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun setTab(tab: Int) {
        _state.update { it.copy(tab = tab) }
    }

    fun setSource(source: PluginSource) {
        if (source == PluginSource.LOCAL) return
        _state.update { it.copy(source = source, results = emptyList()) }
        if (_state.value.query.isNotBlank()) search()
    }

    fun setQuery(value: String) {
        _state.update { it.copy(query = value.take(80)) }
    }

    fun refresh() {
        viewModelScope.launch {
            val installed = runCatching { container.plugins.installed(serverId) }.getOrDefault(emptyList())
            _state.update { it.copy(installed = installed) }
        }
    }

    fun search() {
        val server = server.value ?: return
        val query = _state.value.query.trim()
        if (query.isBlank()) {
            _state.update { it.copy(results = emptyList(), message = "Type a plugin name to search") }
            return
        }
        _state.update { it.copy(searching = true, message = null) }
        viewModelScope.launch {
            runCatching {
                when (_state.value.source) {
                    PluginSource.HANGAR -> container.plugins.searchHangar(query, server.mcVersion)
                    else -> container.plugins.searchModrinth(query, server.mcVersion)
                }
            }.onSuccess { results ->
                _state.update {
                    it.copy(
                        results = results,
                        searching = false,
                        message = if (results.isEmpty()) "No compatible plugins found" else null,
                    )
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(
                        searching = false,
                        results = emptyList(),
                        message = error.message ?: "Plugin search failed",
                    )
                }
            }
        }
    }

    fun install(plugin: DiscoverPlugin) {
        val server = server.value ?: return
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            runCatching {
                when (plugin.source) {
                    PluginSource.HANGAR -> container.plugins.installHangar(server, plugin.slug, plugin.title)
                    else -> container.plugins.installModrinth(server, plugin.id, plugin.title)
                }
            }.onSuccess { installed ->
                _state.update {
                    it.copy(
                        busy = false,
                        message = "${installed.name} installed",
                        installed = runCatching { container.plugins.installed(serverId) }.getOrDefault(it.installed),
                    )
                }
            }.onFailure { error ->
                _state.update { it.copy(busy = false, message = error.message ?: "Plugin install failed") }
            }
        }
    }

    fun setEnabled(plugin: InstalledPlugin, enabled: Boolean) {
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            runCatching { container.plugins.setEnabled(serverId, plugin, enabled) }
                .onSuccess {
                    _state.update {
                        it.copy(
                            busy = false,
                            message = if (enabled) "${plugin.name} enabled" else "${plugin.name} disabled",
                            installed = runCatching { container.plugins.installed(serverId) }.getOrDefault(it.installed),
                        )
                    }
                }
                .onFailure { error ->
                    _state.update { it.copy(busy = false, message = error.message ?: "Could not change plugin state") }
                }
        }
    }

    fun remove(plugin: InstalledPlugin) {
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            runCatching { container.plugins.delete(serverId, plugin) }
                .onSuccess {
                    _state.update {
                        it.copy(
                            busy = false,
                            message = "${plugin.name} removed",
                            installed = runCatching { container.plugins.installed(serverId) }.getOrDefault(it.installed),
                        )
                    }
                }
                .onFailure { error ->
                    _state.update { it.copy(busy = false, message = error.message ?: "Could not remove plugin") }
                }
        }
    }

    fun importJar(uri: Uri) {
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            runCatching { container.plugins.importJar(serverId, uri) }
                .onSuccess { plugin ->
                    _state.update {
                        it.copy(
                            busy = false,
                            message = "${plugin.name} imported",
                            installed = runCatching { container.plugins.installed(serverId) }.getOrDefault(it.installed),
                        )
                    }
                }
                .onFailure { error ->
                    _state.update { it.copy(busy = false, message = error.message ?: "Could not import plugin") }
                }
        }
    }

    fun checkUpdates() {
        val server = server.value ?: return
        _state.update { it.copy(checkingUpdates = true, message = null) }
        viewModelScope.launch {
            runCatching { container.plugins.checkUpdates(server) }
                .onSuccess { checked ->
                    val updates = checked.count { it.updateAvailable }
                    _state.update {
                        it.copy(
                            checkingUpdates = false,
                            installed = checked,
                            message = if (updates == 0) "All plugins are up to date" else "$updates update${if (updates == 1) "" else "s"} available",
                        )
                    }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(checkingUpdates = false, message = error.message ?: "Update check failed")
                    }
                }
        }
    }

    fun update(plugin: InstalledPlugin) {
        val server = server.value ?: return
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            runCatching { container.plugins.update(server, plugin) }
                .onSuccess { fresh ->
                    _state.update {
                        it.copy(
                            busy = false,
                            message = "${fresh.name} updated to ${fresh.version}",
                            installed = runCatching { container.plugins.installed(serverId) }.getOrDefault(it.installed),
                        )
                    }
                }
                .onFailure { error ->
                    _state.update { it.copy(busy = false, message = error.message ?: "Plugin update failed") }
                }
        }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }
}
