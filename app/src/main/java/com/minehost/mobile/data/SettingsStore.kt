package com.minehost.mobile.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "minehost_settings")

data class AppSettings(
    val consoleBridgeEnabled: Boolean = false,
    val consoleBridgePort: Int = 8765,
    val keepScreenOn: Boolean = false,
    val defaultRamMb: Int = 2048,
    val autoUpdateCheck: Boolean = true,
    val themeMode: String = "system",
    val dynamicColor: Boolean = false,
)

class SettingsStore(private val context: Context) {
    private object Keys {
        val bridgeEnabled = booleanPreferencesKey("console_bridge_enabled")
        val bridgePort = intPreferencesKey("console_bridge_port")
        val keepScreenOn = booleanPreferencesKey("keep_screen_on")
        val defaultRam = intPreferencesKey("default_ram_mb")
        val autoUpdate = booleanPreferencesKey("auto_update_check")
        val themeMode = stringPreferencesKey("theme_mode")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
    }

    val settings: Flow<AppSettings> = context.settingsDataStore.data
        .catch { cause ->
            if (cause is IOException) emit(emptyPreferences()) else throw cause
        }
        .map { preferences ->
            AppSettings(
                consoleBridgeEnabled = preferences[Keys.bridgeEnabled] ?: false,
                consoleBridgePort = (preferences[Keys.bridgePort] ?: 8765).coerceIn(1024, 65535),
                keepScreenOn = preferences[Keys.keepScreenOn] ?: false,
                defaultRamMb = (preferences[Keys.defaultRam] ?: 2048).coerceIn(512, 16384),
                autoUpdateCheck = preferences[Keys.autoUpdate] ?: true,
                themeMode = preferences[Keys.themeMode] ?: "system",
                dynamicColor = preferences[Keys.dynamicColor] ?: false,
            )
        }

    suspend fun setConsoleBridgeEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.bridgeEnabled] = enabled }
    }

    suspend fun setConsoleBridgePort(port: Int) {
        context.settingsDataStore.edit { it[Keys.bridgePort] = port.coerceIn(1024, 65535) }
    }

    suspend fun setKeepScreenOn(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.keepScreenOn] = enabled }
    }

    suspend fun setDefaultRamMb(ramMb: Int) {
        context.settingsDataStore.edit { it[Keys.defaultRam] = ramMb.coerceIn(512, 16384) }
    }

    suspend fun setAutoUpdateCheck(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.autoUpdate] = enabled }
    }

    suspend fun setThemeMode(mode: String) {
        context.settingsDataStore.edit { it[Keys.themeMode] = mode }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.dynamicColor] = enabled }
    }
}
