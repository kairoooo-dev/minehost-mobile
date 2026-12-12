package com.minehost.mobile

import android.app.ActivityManager
import android.content.Context
import androidx.room.Room
import com.minehost.mobile.core.db.MineHostDatabase
import com.minehost.mobile.core.jvm.RuntimeManager
import com.minehost.mobile.core.net.ConsoleBridge
import com.minehost.mobile.core.net.UpnpPortMapper
import com.minehost.mobile.core.plugins.PluginManager
import com.minehost.mobile.core.provider.ProviderRegistry
import com.minehost.mobile.core.server.ServerController
import com.minehost.mobile.core.server.CrossplayManager
import com.minehost.mobile.core.server.ServerFiles
import com.minehost.mobile.core.server.ServerRepository
import com.minehost.mobile.core.update.AppUpdater
import com.minehost.mobile.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File

/**
 * Manual service locator. The app is small enough that a DI framework would add
 * more indirection than value; every component here has a single lifetime.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val database: MineHostDatabase = Room.databaseBuilder(
        appContext,
        MineHostDatabase::class.java,
        "minehost.db",
    )
        .addMigrations(MineHostDatabase.MIGRATION_1_2)
        .fallbackToDestructiveMigration()
        .build()

    val files = ServerFiles(appContext.filesDir)
    val repository = ServerRepository(database.serverDao(), files)
    val runtimes = RuntimeManager(appContext)
    val providers = ProviderRegistry()
    val crossplay = CrossplayManager(files)
    val controller = ServerController(
        context = appContext,
        repository = repository,
        files = files,
        runtimes = runtimes,
        providers = providers,
        crossplay = crossplay,
        scope = scope,
    )
    val plugins = PluginManager(appContext, files)
    val settings = SettingsStore(appContext)
    val upnp = UpnpPortMapper(appContext)
    val updater = AppUpdater(appContext)

    val consoleBridge = ConsoleBridge(scope) { command -> controller.sendCommand(command) }

    /** Total physical memory is used to keep the default heap realistic. */
    val deviceRamMb: Int by lazy {
        val manager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        (info.totalMem / (1024L * 1024L)).toInt()
    }

    fun suggestedRamMb(): Int {
        val half = (deviceRamMb / 2).coerceAtLeast(1024)
        return (half / 256 * 256).coerceIn(1024, 8192)
    }

    fun initialize() {
        scope.launch {
            runCatching { database.serverDao().resetTransientStatuses() }
            runCatching { controller.restoreIfActive() }
        }
        scope.launch {
            settings.settings
                .map { it.consoleBridgeEnabled to it.consoleBridgePort }
                .distinctUntilChanged()
                .collect { (enabled, port) ->
                    if (enabled) consoleBridge.start(port) else consoleBridge.stop()
                }
        }
    }

    fun serverDirectory(serverId: Long): File = files.directory(serverId)
}
