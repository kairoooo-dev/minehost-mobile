package com.minehost.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.minehost.mobile.AppContainer
import com.minehost.mobile.ui.plugins.PluginsScreen
import com.minehost.mobile.ui.server.ConsoleScreen
import com.minehost.mobile.ui.server.ServerDashboardScreen
import com.minehost.mobile.ui.server.ServerSettingsScreen
import com.minehost.mobile.ui.servers.ServersScreen
import com.minehost.mobile.ui.settings.RuntimesScreen
import com.minehost.mobile.ui.settings.SettingsScreen
import com.minehost.mobile.ui.wizard.CreateServerScreen

object Routes {
    const val SERVERS = "servers"
    const val WIZARD = "wizard"
    const val RUNTIMES = "runtimes"
    const val SETTINGS = "settings"

    fun dashboard(id: Long) = "server/$id/dashboard"
    fun console(id: Long) = "server/$id/console"
    fun plugins(id: Long) = "server/$id/plugins"
    fun serverSettings(id: Long) = "server/$id/settings"

    const val SERVER_ARG = "serverId"

    fun routePattern(section: String) = "server/{$SERVER_ARG}/$section"
}

private data class TopLevelDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val topLevel = listOf(
    TopLevelDestination(Routes.SERVERS, "Servers", Icons.Rounded.Dns),
    TopLevelDestination(Routes.RUNTIMES, "Runtimes", Icons.Rounded.Memory),
    TopLevelDestination(Routes.SETTINGS, "Settings", Icons.Rounded.Settings),
)

@Composable
fun MineHostRoot(container: AppContainer) {
    val nav = rememberNavController()
    val backStackEntry by nav.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val isTopLevel = topLevel.any { it.route == currentRoute }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp
        if (wide) {
            Row(modifier = Modifier.fillMaxSize().systemBarsPadding()) {
                NavigationRail(
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    containerColor = MaterialTheme.colorScheme.surface,
                ) {
                    topLevel.forEach { destination ->
                        NavigationRailItem(
                            selected = currentRoute == destination.route,
                            onClick = { nav.navigateTopLevel(destination.route) },
                            icon = { Icon(destination.icon, contentDescription = destination.label) },
                            label = { Text(destination.label) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
                Box(modifier = Modifier.weight(1f)) {
                    MineHostNavHost(nav, container)
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    if (isTopLevel) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            tonalElevation = 0.dp,
                        ) {
                            topLevel.forEach { destination ->
                                NavigationBarItem(
                                    selected = currentRoute == destination.route,
                                    onClick = { nav.navigateTopLevel(destination.route) },
                                    icon = { Icon(destination.icon, contentDescription = destination.label) },
                                    label = { Text(destination.label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                MineHostNavHost(nav, container, Modifier.padding(innerPadding))
            }
        }
    }
}

private fun NavHostController.navigateTopLevel(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun MineHostNavHost(
    nav: NavHostController,
    container: AppContainer,
    modifier: Modifier = Modifier,
) {
    NavHost(
        navController = nav,
        startDestination = Routes.SERVERS,
        modifier = modifier.fillMaxSize(),
    ) {
        composable(Routes.SERVERS) {
            ServersScreen(
                container = container,
                onCreateServer = { nav.navigate(Routes.WIZARD) },
                onOpenServer = { id -> nav.navigate(Routes.dashboard(id)) },
                onOpenRuntimes = { nav.navigateTopLevel(Routes.RUNTIMES) },
            )
        }
        composable(Routes.WIZARD) {
            CreateServerScreen(
                container = container,
                onClose = { nav.popBackStack() },
                onCreated = { id ->
                    nav.navigate(Routes.dashboard(id)) {
                        popUpTo(Routes.SERVERS)
                    }
                },
            )
        }
        composable(Routes.RUNTIMES) {
            RuntimesScreen(container = container)
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(container = container)
        }
        composable(
            route = Routes.routePattern("dashboard"),
            arguments = listOf(navArgument(Routes.SERVER_ARG) { type = NavType.LongType }),
        ) { entry ->
            val id = entry.arguments?.getLong(Routes.SERVER_ARG) ?: 0L
            ServerDashboardScreen(
                container = container,
                serverId = id,
                onBack = { nav.popBackStack() },
                onConsole = { nav.navigate(Routes.console(id)) },
                onPlugins = { nav.navigate(Routes.plugins(id)) },
                onSettings = { nav.navigate(Routes.serverSettings(id)) },
                onDeleted = { nav.popBackStack(Routes.SERVERS, inclusive = false) },
            )
        }
        composable(
            route = Routes.routePattern("console"),
            arguments = listOf(navArgument(Routes.SERVER_ARG) { type = NavType.LongType }),
        ) { entry ->
            val id = entry.arguments?.getLong(Routes.SERVER_ARG) ?: 0L
            ConsoleScreen(
                container = container,
                serverId = id,
                onBack = { nav.popBackStack() },
            )
        }
        composable(
            route = Routes.routePattern("plugins"),
            arguments = listOf(navArgument(Routes.SERVER_ARG) { type = NavType.LongType }),
        ) { entry ->
            val id = entry.arguments?.getLong(Routes.SERVER_ARG) ?: 0L
            PluginsScreen(
                container = container,
                serverId = id,
                onBack = { nav.popBackStack() },
            )
        }
        composable(
            route = Routes.routePattern("settings"),
            arguments = listOf(navArgument(Routes.SERVER_ARG) { type = NavType.LongType }),
        ) { entry ->
            val id = entry.arguments?.getLong(Routes.SERVER_ARG) ?: 0L
            ServerSettingsScreen(
                container = container,
                serverId = id,
                onBack = { nav.popBackStack() },
                onDeleted = { nav.popBackStack(Routes.SERVERS, inclusive = false) },
            )
        }
    }
}
