package com.minehost.mobile.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.minehost.mobile.AppContainer
import com.minehost.mobile.ui.plugins.PluginsViewModel
import com.minehost.mobile.ui.server.ServerViewModel
import com.minehost.mobile.ui.servers.ServersViewModel
import com.minehost.mobile.ui.settings.RuntimesViewModel
import com.minehost.mobile.ui.settings.SettingsViewModel
import com.minehost.mobile.ui.wizard.CreateServerViewModel

class AppViewModelFactory(
    private val container: AppContainer,
    private val serverId: Long? = null,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
        modelClass.isAssignableFrom(ServersViewModel::class.java) ->
            ServersViewModel(container) as T
        modelClass.isAssignableFrom(CreateServerViewModel::class.java) ->
            CreateServerViewModel(container) as T
        modelClass.isAssignableFrom(ServerViewModel::class.java) ->
            ServerViewModel(container, requireNotNull(serverId) { "A server id is required" }) as T
        modelClass.isAssignableFrom(PluginsViewModel::class.java) ->
            PluginsViewModel(container, requireNotNull(serverId) { "A server id is required" }) as T
        modelClass.isAssignableFrom(RuntimesViewModel::class.java) ->
            RuntimesViewModel(container) as T
        modelClass.isAssignableFrom(SettingsViewModel::class.java) ->
            SettingsViewModel(container) as T
        else -> error("No ViewModel registered for ${modelClass.name}")
    }
}
