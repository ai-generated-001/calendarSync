package com.calendarsync.app.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.calendarsync.app.ui.dashboard.DashboardScreen
import com.calendarsync.app.ui.logs.SyncLogsScreen
import com.calendarsync.app.ui.mappings.MappingsScreen
import com.calendarsync.app.ui.onboarding.ColorOsGuideScreen
import com.calendarsync.app.ui.settings.SettingsScreen
import com.calendarsync.app.ui.updates.AppUpdateDialog
import com.calendarsync.app.ui.updates.UpdateViewModel

private data class NavDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val bottomDestinations = listOf(
    NavDestination("dashboard", "Home", Icons.Filled.Home),
    NavDestination("mappings", "Mappings", Icons.Filled.Refresh),
    NavDestination("logs", "Logs", Icons.AutoMirrored.Filled.List),
    NavDestination("settings", "Settings", Icons.Filled.Settings),
)

@Composable
fun CalendarSyncNavHost(
    updateViewModel: UpdateViewModel = hiltViewModel(),
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val updateState by updateViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                updateViewModel.refreshInstallPermission()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        bottomBar = {
            if (currentRoute != "coloros_guide") {
                NavigationBar {
                    bottomDestinations.forEach { dest ->
                        NavigationBarItem(
                            selected = currentRoute == dest.route,
                            onClick = {
                                navController.navigate(dest.route) {
                                    popUpTo("dashboard") { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(dest.icon, contentDescription = dest.label) },
                            label = { Text(dest.label) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = "dashboard",
            modifier = Modifier.padding(innerPadding),
        ) {
            composable("dashboard") {
                DashboardScreen(
                    onOpenColorOsGuide = { navController.navigate("coloros_guide") },
                    onOpenSettings = {
                        navController.navigate("settings") {
                            popUpTo("dashboard") { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    availableUpdate = updateState.availableUpdate,
                    onOpenUpdateDialog = { updateViewModel.openUpdateDialog() },
                )
            }
            composable("mappings") { MappingsScreen() }
            composable("logs") { SyncLogsScreen() }
            composable("settings") {
                SettingsScreen(
                    updateState = updateState,
                    onCheckForUpdates = { updateViewModel.checkForUpdates() },
                    onOpenUpdateDialog = { updateViewModel.openUpdateDialog() },
                )
            }
            composable("coloros_guide") { ColorOsGuideScreen() }
        }
    }

    if (updateState.showDialog && updateState.availableUpdate != null) {
        AppUpdateDialog(
            state = updateState,
            onDownloadOrInstall = {
                updateViewModel.downloadAndInstall { apkFile ->
                    runCatching {
                        context.startActivity(updateViewModel.getInstallIntent(apkFile))
                    }
                }
            },
            onOpenInstallPermission = {
                runCatching {
                    context.startActivity(updateViewModel.getUnknownSourcesSettingsIntent())
                }
            },
            onDismiss = { updateViewModel.dismissDialog() },
        )
    }
}
