package com.minehost.mobile.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minehost.mobile.AppContainer
import com.minehost.mobile.core.jvm.JavaRuntime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RuntimesUiState(
    val runtimes: List<JavaRuntime> = emptyList(),
    val busyMajor: Int? = null,
    val progress: String? = null,
    val message: String? = null,
)

class RuntimesViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(RuntimesUiState(runtimes = container.runtimes.installed()))
    val state: StateFlow<RuntimesUiState> = _state.asStateFlow()

    fun refresh() {
        _state.update { it.copy(runtimes = container.runtimes.installed()) }
    }

    fun install(major: Int) {
        if (_state.value.busyMajor != null) return
        _state.update { it.copy(busyMajor = major, progress = "Preparing Java $major…", message = null) }
        viewModelScope.launch {
            runCatching {
                container.runtimes.ensureInstalled(major) { detail, _ ->
                    _state.update { it.copy(progress = detail) }
                }
            }.onSuccess {
                _state.update {
                    it.copy(
                        busyMajor = null,
                        progress = null,
                        runtimes = container.runtimes.installed(),
                        message = "Java $major is ready",
                    )
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(
                        busyMajor = null,
                        progress = null,
                        runtimes = container.runtimes.installed(),
                        message = error.message ?: "Could not install Java $major",
                    )
                }
            }
        }
    }

    fun delete(major: Int) {
        if (_state.value.busyMajor != null) return
        _state.update { it.copy(busyMajor = major, message = null) }
        viewModelScope.launch {
            runCatching { container.runtimes.delete(major) }
                .onSuccess {
                    _state.update {
                        it.copy(
                            busyMajor = null,
                            runtimes = container.runtimes.installed(),
                            message = "Java $major removed",
                        )
                    }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(busyMajor = null, message = error.message ?: "Could not remove Java $major")
                    }
                }
        }
    }

    fun import(uri: Uri, major: Int) {
        if (_state.value.busyMajor != null) return
        _state.update { it.copy(busyMajor = major, progress = "Importing Java $major archive…", message = null) }
        viewModelScope.launch {
            runCatching { container.runtimes.importZip(uri, major) }
                .onSuccess {
                    _state.update {
                        it.copy(
                            busyMajor = null,
                            progress = null,
                            runtimes = container.runtimes.installed(),
                            message = "Java $major imported",
                        )
                    }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            busyMajor = null,
                            progress = null,
                            runtimes = container.runtimes.installed(),
                            message = error.message ?: "Runtime import failed",
                        )
                    }
                }
        }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }
}
