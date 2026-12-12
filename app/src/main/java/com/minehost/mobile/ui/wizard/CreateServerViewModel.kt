package com.minehost.mobile.ui.wizard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minehost.mobile.AppContainer
import com.minehost.mobile.core.db.ServerEntity
import com.minehost.mobile.core.model.MinecraftVersion
import com.minehost.mobile.core.model.ServerBuild
import com.minehost.mobile.core.model.ServerSoftware
import com.minehost.mobile.core.model.ServerStatus
import com.minehost.mobile.core.net.Network
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

data class WizardState(
    val software: ServerSoftware = ServerSoftware.PAPER,
    val versions: List<MinecraftVersion> = emptyList(),
    val builds: List<ServerBuild> = emptyList(),
    val selectedVersion: MinecraftVersion? = null,
    val selectedBuild: ServerBuild? = null,
    val versionSearch: String = "",
    val loadingVersions: Boolean = false,
    val loadingBuilds: Boolean = false,
    val creating: Boolean = false,
    val error: String? = null,
    val name: String = "",
    val port: Int = 25565,
    val ramMb: Int = 2048,
    val maxPlayers: Int = 20,
    val eula: Boolean = false,
    val nameTouched: Boolean = false,
    val crossplay: Boolean = false,
)

class CreateServerViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(
        WizardState(ramMb = container.suggestedRamMb()),
    )
    val state: StateFlow<WizardState> = _state.asStateFlow()

    private var versionJob: Job? = null
    private var buildJob: Job? = null

    init {
        loadVersions(ServerSoftware.PAPER)
    }

    fun selectSoftware(software: ServerSoftware) {
        if (software == _state.value.software && _state.value.versions.isNotEmpty()) return
        _state.update {
            it.copy(
                software = software,
                selectedVersion = null,
                selectedBuild = null,
                versions = emptyList(),
                builds = emptyList(),
                error = null,
                name = if (it.nameTouched) it.name else "",
                crossplay = if (software.supportsPlugins) it.crossplay else false,
            )
        }
        loadVersions(software)
    }

    private fun loadVersions(software: ServerSoftware) {
        versionJob?.cancel()
        _state.update { it.copy(loadingVersions = true, loadingBuilds = false, error = null) }
        versionJob = viewModelScope.launch {
            runCatching { container.providers.versions(software) }
                .onSuccess { versions ->
                    if (_state.value.software != software) return@onSuccess
                    _state.update { current ->
                        current.copy(
                            versions = versions,
                            loadingVersions = false,
                            error = if (versions.isEmpty()) "No supported versions were published for ${software.displayName}" else null,
                            name = if (!current.nameTouched && current.name.isBlank()) "${software.displayName} ${versions.firstOrNull()?.id.orEmpty()}".trim() else current.name,
                        )
                    }
                }
                .onFailure { error ->
                    if (_state.value.software == software) {
                        _state.update {
                            it.copy(
                                loadingVersions = false,
                                versions = emptyList(),
                                error = error.message ?: "Could not load versions for ${software.displayName}",
                            )
                        }
                    }
                }
        }
    }

    fun retry() {
        loadVersions(_state.value.software)
        _state.value.selectedVersion?.let(::selectVersion)
    }

    fun setVersionSearch(value: String) {
        _state.update { it.copy(versionSearch = value) }
    }

    fun selectVersion(version: MinecraftVersion) {
        buildJob?.cancel()
        _state.update {
            it.copy(
                selectedVersion = version,
                selectedBuild = null,
                builds = emptyList(),
                loadingBuilds = true,
                error = null,
                name = if (!it.nameTouched) "${it.software.displayName} ${version.id}" else it.name,
            )
        }
        val software = _state.value.software
        buildJob = viewModelScope.launch {
            runCatching { container.providers.builds(software, version.id) }
                .onSuccess { builds ->
                    if (_state.value.selectedVersion?.id != version.id) return@onSuccess
                    _state.update {
                        it.copy(
                            builds = builds,
                            selectedBuild = builds.firstOrNull(),
                            loadingBuilds = false,
                            error = if (builds.isEmpty()) "No stable build is available for ${version.id}" else null,
                        )
                    }
                }
                .onFailure { error ->
                    if (_state.value.selectedVersion?.id == version.id) {
                        _state.update {
                            it.copy(
                                loadingBuilds = false,
                                builds = emptyList(),
                                error = error.message ?: "Could not load builds for ${version.id}",
                            )
                        }
                    }
                }
        }
    }

    fun selectBuild(build: ServerBuild) {
        _state.update { it.copy(selectedBuild = build) }
    }

    fun setName(value: String) {
        _state.update { it.copy(name = value.take(48), nameTouched = true) }
    }

    fun setPort(value: Int) {
        _state.update { it.copy(port = value.coerceIn(1024, 65535)) }
    }

    fun setRam(value: Int) {
        _state.update { it.copy(ramMb = value.coerceIn(512, 16384)) }
    }

    fun setMaxPlayers(value: Int) {
        _state.update { it.copy(maxPlayers = value.coerceIn(1, 200)) }
    }

    fun setEula(value: Boolean) {
        _state.update { it.copy(eula = value) }
    }

    fun setCrossplay(value: Boolean) {
        _state.update { current ->
            current.copy(crossplay = value && current.software.supportsPlugins)
        }
    }

    fun consumeError() {
        _state.update { it.copy(error = null) }
    }

    fun create(onCreated: (Long) -> Unit) {
        val current = _state.value
        if (current.creating) return
        val version = current.selectedVersion
        val build = current.selectedBuild
        if (version == null || build == null) {
            _state.update { it.copy(error = "Choose a Minecraft version and build first") }
            return
        }
        if (!current.eula) {
            _state.update { it.copy(error = "You must accept the Minecraft EULA to create a server") }
            return
        }
        val name = current.name.trim().ifBlank { "${current.software.displayName} ${version.id}" }
        _state.update { it.copy(creating = true, error = null) }
        viewModelScope.launch {
            runCatching {
                val resolved = container.providers.resolve(current.software, version.id, build.id)
                val entity = ServerEntity(
                    name = name,
                    software = current.software.key,
                    mcVersion = version.id,
                    buildId = build.id,
                    buildLabel = build.label,
                    downloadUrl = resolved.downloadUrl,
                    expectedSha256 = resolved.sha256.orEmpty(),
                    installType = resolved.installType,
                    javaMajor = resolved.javaMajor,
                    maxPlayers = current.maxPlayers,
                    ramMb = current.ramMb,
                    port = current.port,
                    onlineMode = true,
                    crossplay = current.crossplay && current.software.supportsPlugins,
                    eulaAccepted = true,
                    status = ServerStatus.NOT_INSTALLED,
                    statusDetail = "Ready to install",
                    jvmFlags = Network.json.encodeToString(
                        ListSerializer(String.serializer()),
                        resolved.jvmFlags,
                    ),
                )
                container.repository.save(entity)
            }.onSuccess { saved ->
                _state.update { it.copy(creating = false) }
                onCreated(saved.id)
            }.onFailure { error ->
                _state.update {
                    it.copy(
                        creating = false,
                        error = error.message ?: "Could not create the server",
                    )
                }
            }
        }
    }
}
