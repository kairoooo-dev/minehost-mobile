package com.minehost.mobile

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.minehost.mobile.data.AppSettings
import com.minehost.mobile.ui.MineHostRoot
import com.minehost.mobile.ui.UpdateDialogHost
import com.minehost.mobile.ui.theme.MineHostTheme
import kotlinx.coroutines.flow.first

class MainActivity : ComponentActivity() {
    private val container: AppContainer
        get() = (application as MineHostApp).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermission()

        setContent {
            MineHostTheme {
                val settings by container.settings.settings
                    .collectAsStateWithLifecycle(initialValue = AppSettings())

                LaunchedEffect(settings.keepScreenOn) {
                    if (settings.keepScreenOn) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                LaunchedEffect(Unit) {
                    val autoCheck = runCatching { container.settings.settings.first().autoUpdateCheck }
                        .getOrDefault(true)
                    if (autoCheck) container.updater.check()
                }

                MineHostRoot(container)
                UpdateDialogHost(container.updater)
            }
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 41)
        }
    }
}
