package com.minehost.mobile.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minehost.mobile.AppContainer
import com.minehost.mobile.data.AppSettings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings> = container.settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    fun setConsoleBridgeEnabled(enabled: Boolean) {
        viewModelScope.launch { container.settings.setConsoleBridgeEnabled(enabled) }
    }

    fun setConsoleBridgePort(port: Int) {
        viewModelScope.launch { container.settings.setConsoleBridgePort(port) }
    }

    fun setKeepScreenOn(enabled: Boolean) {
        viewModelScope.launch { container.settings.setKeepScreenOn(enabled) }
    }

    fun setDefaultRamMb(ramMb: Int) {
        viewModelScope.launch { container.settings.setDefaultRamMb(ramMb) }
    }

    fun setAutoUpdateCheck(enabled: Boolean) {
        viewModelScope.launch { container.settings.setAutoUpdateCheck(enabled) }
    }

    fun suggestedRamMb(): Int = container.suggestedRamMb()
    fun deviceRamMb(): Int = container.deviceRamMb
}
