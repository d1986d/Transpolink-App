@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.transpolink.logs

import android.app.Application
import android.content.Intent
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.transpolink.logs.R
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.transpolink.logs.admin.AdminBorderLogsScreen
import com.transpolink.logs.admin.AdminAppLogsScreen
import com.transpolink.logs.admin.AdminMapScreen
import com.transpolink.logs.admin.AdminSettingsScreen
import com.transpolink.logs.admin.DeviceRole
import com.transpolink.logs.admin.DeviceRoleStore
import com.transpolink.logs.auth.AppLoginManager
import com.transpolink.logs.auth.AuthRepository
import com.transpolink.logs.auth.AuthState
import com.transpolink.logs.auth.LoginScreen
import com.transpolink.logs.location.LocationHealthWorker
import com.transpolink.logs.location.LocationService
import com.transpolink.logs.notifications.NotificationsScreen
import com.transpolink.logs.notifications.NotificationsViewModel
import com.transpolink.logs.notifications.NotificationRepository
import com.transpolink.logs.ui.theme.TranspolinkTheme
import kotlinx.coroutines.flow.collectLatest
import java.util.concurrent.TimeUnit
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.Locale
import com.google.firebase.database.FirebaseDatabase
import com.transpolink.logs.util.DeviceIdProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.transpolink.logs.admin.AuthorizedEmailsScreen

// ------------------- SCREENS SETUP -------------------

sealed class Screen(val route: String, val label: String) {
    object Logs : Screen("logs", "Logs")
    object Summary : Screen("summary", "Summary")
    object ClientScreen : Screen("ClientScreen", "Client")
    object Calendar : Screen("calendar", "Calendar")
    object Notifications : Screen("notifications", "Notifications")
    object AdminMap : Screen("adminMap", "Admin")
    object AdminSettings : Screen("adminsettings", "Admin Settings")
    object AdminBorderLogs : Screen("adminBorderLogs", "Admin Logs")
    object AdminAppLogs : Screen("adminAppLogs", "Notification History")
    object Login : Screen("login", "Login")
    object AuthorizedEmails : Screen("authorizedEmails", "Authorized Emails")

    companion object {
        // Only these appear in the bottom navigation bar
        val bottomBarItems = listOf(Logs, Summary, ClientScreen, Calendar)
    }
}

// ------------------- MAIN ACTIVITY -------------------

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Apply persisted language before composing UI
        applySavedLanguage()

        setContent {
            TranspolinkTheme {
                TranspoLinkApp()
            }
        }
    }

    private fun applySavedLanguage() {
        val prefs = getSharedPreferences("transpolink_prefs", Context.MODE_PRIVATE)
        val code = prefs.getString("app_language", "en") ?: "en"
        val locale = when (code) {
            "zh_TW" -> Locale.TRADITIONAL_CHINESE
            else -> Locale.ENGLISH
        }
        Locale.setDefault(locale)
        val config = Configuration(resources.configuration)
        config.setLocale(locale)
        @Suppress("DEPRECATION")
        resources.updateConfiguration(config, resources.displayMetrics)
    }
}

// ------------------- NAVIGATION HOST -------------------

@Composable
fun TranspoLinkApp() {
    val navController = rememberNavController()
    val context = LocalContext.current.applicationContext
    var isAppUnlocked by remember { mutableStateOf(AppLoginManager.isUnlocked(context)) }
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val showAppChrome = isAppUnlocked && currentRoute != Screen.Login.route

    LaunchedEffect(isAppUnlocked, currentRoute) {
        if (!isAppUnlocked && currentRoute != Screen.Login.route) {
            navController.navigate(Screen.Login.route) {
                popUpTo(0) { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    // logout confirm dialog flag
    var showLogoutConfirm by remember { mutableStateOf(false) }

    // Ensure notification store is initialized for persistence across process restarts
    NotificationRepository.initialize(LocalContext.current.applicationContext)

    val roleStore = remember { DeviceRoleStore(context) }

    // Single source of truth for the current role, updated live from the flow
    var currentRole by remember { mutableStateOf(DeviceRole(isMaster = false, carPlate = null)) }

    // Collect role changes
    LaunchedEffect(Unit) {
        roleStore.roleFlow.collectLatest { role ->
            currentRole = role
        }
    }

    // Device id used for both presence and syncing carPlate
    val deviceId = remember { DeviceIdProvider.getDeviceId(context) }

    // On app start, sync local role from Firebase /devices/{deviceId}/carPlate for this device
    LaunchedEffect(deviceId) {
        roleStore.syncFromFirebase(deviceId)
    }

    // Always start LocationService once per app launch so heartbeat is active.
    LaunchedEffect("startLocationServiceOnLaunch") {
        try {
            val intent = Intent(context, LocationService::class.java).apply {
                action = LocationService.ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        } catch (e: Exception) {
            Log.e("MainActivity", "Failed to start LocationService on app launch", e)
        }
    }

    // Once we know the role (master or user) and car plate, consult Firebase control
    // for that plate and start GPS tracking if trackingEnabled == true.
    LaunchedEffect(currentRole.carPlate) {
        val plate = currentRole.carPlate?.trim()?.uppercase()
        if (plate.isNullOrBlank()) return@LaunchedEffect

        try {
            val carsRef = FirebaseDatabase.getInstance()
                .getReference("cars")
                .child(plate)
                .child("control")

            carsRef.child("trackingEnabled").get()
                .addOnSuccessListener { snap ->
                    val enabled = snap.getValue(Boolean::class.java) ?: true
                    if (enabled) {
                        val intent = Intent(context, LocationService::class.java).apply {
                            action = LocationService.ACTION_START
                        }
                        try {
                            ContextCompat.startForegroundService(context, intent)
                        } catch (e: Exception) {
                            Log.e("MainActivity", "Failed to start LocationService for plate=$plate", e)
                        }
                    } else {
                        Log.d("MainActivity", "Tracking disabled remotely for plate=$plate; not starting GPS")
                    }
                }
                .addOnFailureListener { e ->
                    Log.w("MainActivity", "Could not read trackingEnabled for plate=$plate", e)
                }
        } catch (e: Exception) {
            Log.e("MainActivity", "Error checking trackingEnabled for plate=$plate", e)
        }
    }

    // NEW: schedule periodic health check using WorkManager
    LaunchedEffect("scheduleLocationHealthWorker") {
        val workManager = WorkManager.getInstance(context)
        val request = PeriodicWorkRequestBuilder<LocationHealthWorker>(
            15, TimeUnit.MINUTES
        )
            .addTag("location_health")
            .build()

        workManager.enqueueUniquePeriodicWork(
            "LocationHealthWorker",
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    val notificationsVm: NotificationsViewModel = viewModel()
    val newCount by notificationsVm.newCount.collectAsState()

    Scaffold(
        topBar = {
            if (showAppChrome) {
                TopAppBar(
                    title = { /* no title */ },
                    navigationIcon = {
                        IconButton(onClick = { showLogoutConfirm = true }) {
                            Icon(imageVector = Icons.Filled.ExitToApp, contentDescription = "Sign out")
                        }
                    },
                    actions = {
                        BadgedBox(badge = {
                            if (newCount > 0) {
                                Badge { Text(newCount.toString()) }
                            }
                        }) {
                            IconButton(onClick = { navController.navigate(Screen.Notifications.route) }) {
                                Icon(imageVector = Icons.Filled.Notifications, contentDescription = "Notifications")
                            }
                        }
                    }
                )
            }
        },
        bottomBar = {
            if (showAppChrome) {
                BottomNavBar(navController = navController, isMaster = currentRole.isMaster)
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = if (isAppUnlocked) Screen.Logs.route else Screen.Login.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Screen.Login.route) {
                LoginScreen(
                    onSignedIn = {
                        isAppUnlocked = true
                        navController.navigate(Screen.Logs.route) {
                            popUpTo(Screen.Login.route) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                )
            }

            composable(Screen.Logs.route) {
                LogsScreen(navController, isMaster = currentRole.isMaster)
            }
            composable(Screen.Summary.route) {
                SummaryScreen(navController)
            }
            composable(Screen.ClientScreen.route) {
                ClientScreen(navController)
            }
            composable(Screen.Calendar.route) {
                CalendarScreen(navController = navController)
            }
            composable(Screen.Notifications.route) {
                NotificationsScreen(navController = navController, vm = notificationsVm)
            }
            composable(Screen.AdminMap.route) {
                AdminMapScreen(navController)
            }
            composable(Screen.AdminSettings.route) {
                AdminSettingsScreen(navController)
            }
            composable(Screen.AuthorizedEmails.route) {
                AuthorizedEmailsScreen(navController)
            }
            composable(Screen.AdminBorderLogs.route) {
                AdminBorderLogsScreen(navController)
            }
            composable(Screen.AdminAppLogs.route) {
                AdminAppLogsScreen(navController)
            }
        }
    }

    // Logout confirmation dialog
    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = false },
            title = { Text(stringResource(id = R.string.logout)) },
            text = { Text(stringResource(id = R.string.logout_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    showLogoutConfirm = false
                    AppLoginManager.setUnlocked(context, false)
                    isAppUnlocked = false
                    navController.navigate(Screen.Login.route) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                }) {
                    Text(stringResource(id = R.string.logout))
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = false }) {
                    Text(stringResource(id = R.string.calendar_cancel_button))
                }
            }
        )
    }
}

@Composable
fun BottomNavBar(navController: NavHostController, isMaster: Boolean) {
    val context = LocalContext.current
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    NavigationBar {
        Screen.bottomBarItems.forEach { screen ->
            val isSelected = currentDestination?.hierarchy?.any { it.route == screen.route } == true ||
                (currentDestination == null && screen == Screen.Logs)

            NavigationBarItem(
                selected = isSelected,
                onClick = {
                    if (!isMaster && screen != Screen.Logs) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.master_only_page),
                            Toast.LENGTH_SHORT
                        ).show()
                        return@NavigationBarItem
                    }

                    if (isSelected) {
                        return@NavigationBarItem
                    }

                    navController.navigate(screen.route) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                     }
                 },
                icon = {
                    val imageVector = when (screen.route) {
                        Screen.Logs.route -> Icons.Filled.List
                        Screen.Summary.route -> Icons.Filled.List
                        Screen.ClientScreen.route -> Icons.Filled.Person
                        Screen.Calendar.route -> Icons.Filled.DateRange
                        else -> Icons.Filled.List
                    }
                    Icon(imageVector = imageVector, contentDescription = null)
                },
                label = {
                    val labelText = when (screen) {
                        Screen.Logs -> stringResource(id = R.string.tab_logs)
                        Screen.Summary -> stringResource(id = R.string.tab_summary)
                        Screen.ClientScreen -> stringResource(id = R.string.tab_client)
                        Screen.Calendar -> stringResource(id = R.string.tab_calendar)
                        else -> screen.label
                    }
                    Text(
                        text = labelText,
                        maxLines = 1,
                        softWrap = false,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
fun PreviewApp() {
    TranspolinkTheme { TranspoLinkApp() }
}
