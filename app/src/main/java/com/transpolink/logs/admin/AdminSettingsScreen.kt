package com.transpolink.logs.admin

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.NavHostController
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.ktx.auth
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.ktx.Firebase
import com.transpolink.logs.R
import com.transpolink.logs.location.LocationService
import com.transpolink.logs.MainActivity
import com.transpolink.logs.auth.AppLoginManager
import com.transpolink.logs.util.DeviceIdProvider
import com.transpolink.logs.registerTokenApi
import com.transpolink.logs.unregisterTokenApi
import com.transpolink.logs.fcm.AppFirebaseMessagingService
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import com.transpolink.logs.API_URL
import com.transpolink.logs.API_TOKEN
import androidx.compose.ui.text.input.PasswordVisualTransformation

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminSettingsScreen(navController: NavHostController) {
    val appContext = LocalContext.current.applicationContext as Application
    val hostActivity = LocalContext.current as? Activity
    val store = remember { DeviceRoleStore(appContext) }
    val deviceId = remember { DeviceIdProvider.getDeviceId(appContext) }
    val coroutineScope = rememberCoroutineScope()

    // When this screen opens, sync local role from Firebase for this device (user mode only)
    LaunchedEffect(deviceId) {
        store.syncFromFirebase(deviceId)
    }

    // Nickname for *this* device, stored under devices/{deviceId}/nickname
    var nickname by remember { mutableStateOf("") }
    var isSavingNickname by remember { mutableStateOf(false) }

    // Car plate shown/edited in this screen, kept in sync with both DeviceRoleStore and /devices/{deviceId}/carPlate
    var isMaster by remember { mutableStateOf(true) }
    var carPlate by remember { mutableStateOf("") }

    // Remote control state for master: list of devices, dropdown selection, control target
    data class RemoteDevice(
        val deviceId: String,
        val nickname: String?,
        val carPlate: String?,
        val lastSeen: Long?,
    )

    var remoteDevices by remember { mutableStateOf<List<RemoteDevice>>(emptyList()) }
    var remoteDeviceDropdownExpanded by remember { mutableStateOf(false) }
    var selectedRemoteDeviceId by remember { mutableStateOf<String?>(null) }
    var selectedRemoteNickname by remember { mutableStateOf("") }
    var isSavingRemoteNickname by remember { mutableStateOf(false) }
    var controlTargetPlate by remember { mutableStateOf("") }

    // Listen to local role changes
    LaunchedEffect(Unit) {
        store.roleFlow.collectLatest { role ->
            val previousPlate = carPlate
            isMaster = role.isMaster
            carPlate = role.carPlate.orEmpty()

            // If this device is now USER and the plate changed (e.g. master reassigned car),
            // immediately kick the location service so GPS starts updating for the new car.
            if (!isMaster && carPlate.isNotBlank() && carPlate != previousPlate) {
                val intent = Intent(appContext, LocationService::class.java).apply {
                    action = LocationService.ACTION_START
                }
                ContextCompat.startForegroundService(appContext, intent)
            }
        }
    }

    // Fetch latest plate directly from /devices/{deviceId}/carPlate in case master changed it
    LaunchedEffect(deviceId) {
        val devRef = FirebaseDatabase.getInstance().getReference("devices").child(deviceId)
        devRef.child("nickname").get().addOnSuccessListener { snap ->
            val remoteNickname = snap.getValue(String::class.java).orEmpty()
            nickname = remoteNickname
            store.saveLocalNickname(remoteNickname)
        }
        devRef.child("carPlate").get().addOnSuccessListener { snap ->
            val remotePlate = snap.getValue(String::class.java)?.trim()?.uppercase().orEmpty()
            if (remotePlate.isNotEmpty() && remotePlate != carPlate) {
                carPlate = remotePlate
                // Also kick GPS immediately when we detect a new plate from Firebase directly
                if (!isMaster) {
                    val intent = Intent(appContext, LocationService::class.java).apply {
                        action = LocationService.ACTION_START
                    }
                    ContextCompat.startForegroundService(appContext, intent)

                    // NEW: simulate your manual flow on user device – wait, then reset+save
                    coroutineScope.launch {
                        // Wait 5 seconds as you described
                        kotlinx.coroutines.delay(5_000)
                        // Equivalent of pressing "reset car plate" then manually setting it back
                        val newPlate = carPlate // capture current
                        carPlate = ""
                        // Small pause, then restore and save
                        kotlinx.coroutines.delay(2_000)
                        carPlate = newPlate
                        val roleToSave = DeviceRole(isMaster = false, carPlate = newPlate.ifBlank { null })
                        try {
                            store.saveRole(roleToSave)
                        } catch (e: Exception) {
                            Log.e("AdminSettings", "Auto-save after remote plate change failed", e)
                        }
                    }
                }
            }
        }
    }

    fun persistLocalNickname() {
        if (isSavingNickname) return
        isSavingNickname = true
        val normalizedNickname = nickname.trim()
        val ref = FirebaseDatabase.getInstance().getReference("devices").child(deviceId)
        val value = normalizedNickname.ifBlank { null }
        ref.child("nickname").setValue(value)
            .addOnSuccessListener {
                store.saveLocalNickname(normalizedNickname)
                Toast.makeText(appContext, appContext.getString(R.string.admin_device_nickname_saved), Toast.LENGTH_SHORT).show()
            }
            .addOnFailureListener { ex ->
                Log.e("AdminSettings", "Failed to save local nickname", ex)
                Toast.makeText(appContext, ex.message ?: "Nickname save failed", Toast.LENGTH_LONG).show()
            }
            .addOnCompleteListener {
                isSavingNickname = false
            }
    }

    // Language preference stored in SharedPreferences
    val prefs = remember {
        appContext.getSharedPreferences("transpolink_prefs", Context.MODE_PRIVATE)
    }
    var languageCode by remember {
        mutableStateOf(prefs.getString("app_language", "en") ?: "en")
    }

    fun persistLanguageAndRestart(newCode: String) {
        prefs.edit().putString("app_language", newCode).apply()
        languageCode = newCode
        // Restart the app activity so new locale takes effect everywhere
        hostActivity?.let { act ->
            val restartIntent = Intent(act, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            act.startActivity(restartIntent)
            act.finish()
        }
    }

    var trackingEnabled by remember { mutableStateOf(true) }
    var updateIntervalMinutes by remember { mutableFloatStateOf(5f) } // 1..15

    // Booking notifications opt-in (default OFF)
    val bookingPrefs = remember { appContext.getSharedPreferences("booking_notif", Context.MODE_PRIVATE) }
    var bookingNotifEnabled by remember { mutableStateOf(bookingPrefs.getBoolean("booking_notifications_enabled", false)) }
    // propagate to VM for gating notification UI
    val notificationsVm: com.transpolink.logs.notifications.NotificationsViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    LaunchedEffect(bookingNotifEnabled) {
        notificationsVm.setNotificationsEnabled(bookingNotifEnabled)
    }

    fun persistBookingNotif(enabled: Boolean) {
        bookingPrefs.edit().putBoolean("booking_notifications_enabled", enabled).apply()
        bookingNotifEnabled = enabled
    }

    var showRemotePlateWarning by remember { mutableStateOf(false) }
    var newAppPassword by remember { mutableStateOf("") }
    var appPasswordError by remember { mutableStateOf<String?>(null) }
    var showChangePasswordConfirm by remember { mutableStateOf(false) }
    var changePasswordCountdown by remember { mutableIntStateOf(5) }

    LaunchedEffect(showChangePasswordConfirm) {
        if (!showChangePasswordConfirm) return@LaunchedEffect
        changePasswordCountdown = 5
        while (changePasswordCountdown > 0) {
            kotlinx.coroutines.delay(1000)
            changePasswordCountdown--
        }
    }

    // Track whether we initiated a permission flow that should continue to start service
    val pendingStart = remember { mutableStateOf(false) }

    fun hasFineLocation(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    fun hasBackgroundLocation(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasForegroundServiceLocationPermission(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= 31) {
                ContextCompat.checkSelfPermission(
                    appContext,
                    "android.permission.FOREGROUND_SERVICE_LOCATION"
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        } catch (e: Exception) {
            false
        }
    }

    fun startLocationService() {
        try {
            Log.d("AdminSettings", "Starting LocationService from AdminSettings")
            val serviceIntent = Intent(appContext, LocationService::class.java).apply {
                action = LocationService.ACTION_START
            }
            ContextCompat.startForegroundService(appContext, serviceIntent)
            val lat = LocationService.lastLat
            val lng = LocationService.lastLng
            val msg = if (lat != null && lng != null) "GPS: $lat, $lng" else "GPS: no fix yet"
            Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show()
        } catch (e: SecurityException) {
            Log.e("AdminSettings", "SecurityException starting LocationService", e)
            Toast.makeText(appContext, "Permission denied for foreground location service.", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Log.e("AdminSettings", "Unexpected error starting LocationService", e)
            Toast.makeText(appContext, "Could not start location service: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    val finePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        Log.d("AdminSettings", "ACCESS_FINE_LOCATION granted=$granted")
        if (granted && pendingStart.value) {
            pendingStart.value = false
            startLocationService()
        }
    }

    val bgPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        Log.d("AdminSettings", "ACCESS_BACKGROUND_LOCATION granted=$granted")
        if (granted && pendingStart.value) {
            pendingStart.value = false
            startLocationService()
        }
    }

    val fgServicePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        Log.d("AdminSettings", "FOREGROUND_SERVICE_LOCATION granted=$granted")
        if (granted && pendingStart.value) {
            pendingStart.value = false
            startLocationService()
        }
    }

    fun attemptStartLocationServiceWithPermissions() {
        if (!hasFineLocation()) {
            pendingStart.value = true
            finePermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !hasBackgroundLocation()) {
            pendingStart.value = true
            bgPermissionLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            return
        }
        if (Build.VERSION.SDK_INT >= 31 && !hasForegroundServiceLocationPermission()) {
            pendingStart.value = true
            fgServicePermissionLauncher.launch("android.permission.FOREGROUND_SERVICE_LOCATION")
            return
        }
        startLocationService()
    }

    data class ControlConfig(
        val trackingEnabled: Boolean,
        val updateIntervalMinutes: Float,
        val hkMinLat: Double,
        val hkMaxLat: Double,
        val hkMinLng: Double,
        val hkMaxLng: Double,
        val macauMinLat: Double,
        val macauMaxLat: Double,
        val macauMinLng: Double,
        val macauMaxLng: Double,
        val chinaMinLat: Double,
        val chinaMaxLat: Double,
        val chinaMinLng: Double,
        val chinaMaxLng: Double,
    )

    fun loadControlConfigForPlate(plate: String, onLoaded: (ControlConfig) -> Unit) {
        if (plate.isBlank()) return
        val ref = FirebaseDatabase.getInstance().getReference("cars").child(plate).child("control")
        ref.get().addOnSuccessListener { snap ->
            val enabled = snap.child("trackingEnabled").getValue(Boolean::class.java) ?: true
            val intervalMs = snap.child("updateIntervalMs").getValue(Long::class.java) ?: 300_000L
            val minutes = (intervalMs.coerceIn(60_000L, 900_000L) / 60_000L).toFloat()

            val regions = snap.child("regions")
            val hkMinLatVal = regions.child("hkMinLat").getValue(Double::class.java) ?: 22.15
            val hkMaxLatVal = regions.child("hkMaxLat").getValue(Double::class.java) ?: 22.35
            val hkMinLngVal = regions.child("hkMinLng").getValue(Double::class.java) ?: 113.80
            val hkMaxLngVal = regions.child("hkMaxLng").getValue(Double::class.java) ?: 114.50

            val macMinLatVal = regions.child("macauMinLat").getValue(Double::class.java) ?: 22.16
            val macMaxLatVal = regions.child("macauMaxLat").getValue(Double::class.java) ?: 22.23
            val macMinLngVal = regions.child("macauMinLng").getValue(Double::class.java) ?: 113.52
            val macMaxLngVal = regions.child("macauMaxLng").getValue(Double::class.java) ?: 113.60

            val cnMinLatVal = regions.child("chinaMinLat").getValue(Double::class.java) ?: 22.30
            val cnMaxLatVal = regions.child("chinaMaxLat").getValue(Double::class.java) ?: 23.50
            val cnMinLngVal = regions.child("chinaMinLng").getValue(Double::class.java) ?: 113.50
            val cnMaxLngVal = regions.child("chinaMaxLng").getValue(Double::class.java) ?: 115.00

            onLoaded(
                ControlConfig(
                    trackingEnabled = enabled,
                    updateIntervalMinutes = minutes,
                    hkMinLat = hkMinLatVal,
                    hkMaxLat = hkMaxLatVal,
                    hkMinLng = hkMinLngVal,
                    hkMaxLng = hkMaxLngVal,
                    macauMinLat = macMinLatVal,
                    macauMaxLat = macMaxLatVal,
                    macauMinLng = macMinLngVal,
                    macauMaxLng = macMaxLngVal,
                    chinaMinLat = cnMinLatVal,
                    chinaMaxLat = cnMaxLatVal,
                    chinaMinLng = cnMinLngVal,
                    chinaMaxLng = cnMaxLngVal,
                )
            )
        }
    }

    fun loadAvailablePlates() {
        val ref = FirebaseDatabase.getInstance().getReference("cars")
        ref.get().addOnSuccessListener { snap ->
            val keys = snap.children.mapNotNull { carSnap ->
                carSnap.key
            }.sorted()
            // This function previously populated a list; keep it for compatibility even if the list is not used now.
        }
    }

    // --- NEW: Load remote devices for admin ---
    fun loadRemoteDevices() {
        val ref = FirebaseDatabase.getInstance().getReference("devices")
        ref.get().addOnSuccessListener { snap ->
            val devices = mutableListOf<RemoteDevice>()
            snap.children.forEach { devSnap ->
                val deviceId = devSnap.key ?: return@forEach
                val nickname = devSnap.child("nickname").getValue(String::class.java)
                val carPlate = devSnap.child("carPlate").getValue(String::class.java)
                val lastSeen = devSnap.child("status").child("lastSeen").getValue(Long::class.java)

                devices.add(RemoteDevice(deviceId, nickname, carPlate, lastSeen))
            }

            remoteDevices = devices
        }
    }

    // Initial load
    LaunchedEffect(Unit) {
        loadRemoteDevices()
    }

    // Auto-refresh remote devices every 10 seconds while this screen is in composition
    LaunchedEffect("remoteDevicesAutoRefresh") {
        while (true) {
            try {
                loadRemoteDevices()
            } catch (e: Exception) {
                Log.e("AdminSettings", "Error auto-refreshing remote devices", e)
            }
            kotlinx.coroutines.delay(10_000L)
        }
    }

    // Allowed Google emails (deprecated) removed; no local allowlist stored here anymore.
    // val authPrefs ... allowedEmails/newEmail removed

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(id = R.string.admin_settings_title)) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(
                            imageVector = Icons.Filled.ArrowBack,
                            contentDescription = stringResource(id = R.string.back)
                        )
                    }
                },
                actions = {
                    // Refresh button to reload remote devices / car IDs
                    IconButton(onClick = { loadRemoteDevices() }) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = stringResource(id = R.string.refresh)
                        )
                    }
                }
            )
        },
        content = { innerPadding ->
            val scrollState = rememberScrollState()
            val focusManager = LocalFocusManager.current

            Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .padding(16.dp)
                    .fillMaxSize()
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // --- Device nickname ---
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.Start
                ) {
                    val nicknameLabel = if (isMaster) {
                        stringResource(id = R.string.admin_device_nickname_label)
                    } else {
                        stringResource(id = R.string.admin_user_device_nickname_label)
                    }
                    Text(
                        text = nicknameLabel,
                        style = MaterialTheme.typography.titleMedium
                    )
                    OutlinedTextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = nickname,
                        onValueChange = { nickname = it },
                        label = { Text(stringResource(id = R.string.admin_device_nickname_hint)) },
                        singleLine = true
                    )
                    Button(
                        onClick = { persistLocalNickname() },
                        enabled = !isSavingNickname,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = stringResource(id = R.string.admin_device_nickname_save))
                    }
                }

                // --- Language preference ---
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.Start
                ) {
                    Text(
                        text = stringResource(id = R.string.admin_language_label),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(stringResource(id = R.string.admin_language_english))
                        RadioButton(
                            selected = languageCode == "en",
                            onClick = { if (languageCode != "en") persistLanguageAndRestart("en") }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(stringResource(id = R.string.admin_language_chinese))
                        RadioButton(
                            selected = languageCode == "zh_TW",
                            onClick = { if (languageCode != "zh_TW") persistLanguageAndRestart("zh_TW") }
                        )
                    }
                }


                // --- App login password (master only) ---
                if (isMaster) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.Start,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(id = R.string.admin_app_password_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                        OutlinedTextField(
                            value = newAppPassword,
                            onValueChange = {
                                newAppPassword = it
                                appPasswordError = null
                            },
                            label = { Text(stringResource(id = R.string.admin_app_password_new_label)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        appPasswordError?.let {
                            Text(
                                text = it,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Button(
                            onClick = {
                                val candidate = newAppPassword.trim()
                                if (candidate.length < AppLoginManager.MIN_APP_PASSWORD_LENGTH) {
                                    appPasswordError = appContext.getString(
                                        R.string.admin_app_password_min_length_error,
                                        AppLoginManager.MIN_APP_PASSWORD_LENGTH
                                    )
                                } else {
                                    appPasswordError = null
                                    showChangePasswordConfirm = true
                                }
                            },
                            enabled = newAppPassword.trim().isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(id = R.string.admin_app_password_change_button))
                        }
                    }
                }

                // --- Master / User toggle ---
                Text(stringResource(id = R.string.admin_role_label))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(id = R.string.admin_device_master))
                    Switch(
                        checked = isMaster,
                        onCheckedChange = { isMaster = it }
                    )
                }

                // --- User-mode specific fields ---
                if (!isMaster) {
                    Text(stringResource(id = R.string.admin_user_mode_label))

                    OutlinedTextField(
                        value = carPlate,
                        onValueChange = { carPlate = it.uppercase() },
                        label = { Text(stringResource(id = R.string.admin_car_plate)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    Button(
                        onClick = { carPlate = "" },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(id = R.string.admin_reset_car_plate))
                    }

                    Button(
                        onClick = { attemptStartLocationServiceWithPermissions() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(id = R.string.admin_test_gps))
                    }
                }

                // --- Save device settings (role + car plate) ---
                Button(
                    onClick = {
                        coroutineScope.launch {
                            val roleToSave = if (isMaster) {
                                DeviceRole(isMaster = true, carPlate = null)
                            } else {
                                DeviceRole(isMaster = false, carPlate = carPlate.ifBlank { null })
                            }

                            try {
                                store.saveRole(roleToSave)

                                // Restart main activity so restrictions / mode update immediately
                                hostActivity?.let { act ->
                                    val restartIntent = Intent(act, MainActivity::class.java).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                                    }
                                    act.startActivity(restartIntent)
                                    act.finish()
                                }
                            } catch (e: Exception) {
                                Log.e("AdminSettings", "Error saving device settings", e)
                                Toast.makeText(
                                    appContext,
                                    "Failed to save settings: ${e.message}",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(id = R.string.admin_save_device_settings))
                }

                // --- Role and user info (display only) ---
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.Start
                ) {
                    Text(
                        text = stringResource(id = R.string.admin_current_role_label),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = if (isMaster) stringResource(id = R.string.admin_role_master_label) else stringResource(id = R.string.admin_role_user_label, carPlate),
                        style = MaterialTheme.typography.bodyLarge
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = stringResource(id = R.string.admin_this_device_id_label),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = deviceId,
                        style = MaterialTheme.typography.bodyLarge
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = stringResource(id = R.string.admin_firebase_user_id_label),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = Firebase.auth.currentUser?.uid ?: "N/A",
                        style = MaterialTheme.typography.bodyLarge
                    )
                }

                // --- Master remote control ---
                if (isMaster) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.Start
                    ) {
                        Text(
                            text = stringResource(id = R.string.admin_remote_control_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                        ExposedDropdownMenuBox(
                            expanded = remoteDeviceDropdownExpanded,
                            onExpandedChange = { remoteDeviceDropdownExpanded = !remoteDeviceDropdownExpanded }
                        ) {
                            val selectedLabel = remoteDevices.firstOrNull { it.deviceId == selectedRemoteDeviceId }?.let { dev ->
                                val nickPart = dev.nickname?.takeIf { it.isNotBlank() } ?: dev.deviceId.takeLast(4)
                                val platePart = dev.carPlate?.takeIf { it.isNotBlank() } ?: "(no plate)"
                                val isOnline = dev.lastSeen?.let { System.currentTimeMillis() - it < 60_000L } ?: false
                                val statusText = if (isOnline) stringResource(id = R.string.admin_device_online) else stringResource(id = R.string.admin_device_offline)
                                // Label keeps text-only; color is applied inside dropdown items.
                                "$nickPart - $platePart ($statusText)"
                            } ?: stringResource(id = R.string.admin_remote_devices_dropdown)

                            OutlinedTextField(
                                modifier = Modifier
                                    .menuAnchor()
                                    .fillMaxWidth(),
                                readOnly = true,
                                value = selectedLabel,
                                onValueChange = {},
                                label = { Text(stringResource(id = R.string.admin_remote_devices_dropdown)) },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = remoteDeviceDropdownExpanded)
                                },
                                colors = ExposedDropdownMenuDefaults.textFieldColors()
                            )

                            ExposedDropdownMenu(
                                expanded = remoteDeviceDropdownExpanded,
                                onDismissRequest = { remoteDeviceDropdownExpanded = false }
                            ) {
                                if (remoteDevices.isEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(id = R.string.admin_no_devices)) },
                                        onClick = { remoteDeviceDropdownExpanded = false }
                                    )
                                } else {
                                    remoteDevices.forEach { device ->
                                        val nickPart = device.nickname?.takeIf { it.isNotBlank() } ?: device.deviceId.takeLast(4)
                                        val platePart = device.carPlate?.takeIf { it.isNotBlank() } ?: "(no plate)"
                                        val isOnline = device.lastSeen?.let { System.currentTimeMillis() - it < 60_000L } ?: false
                                        val statusText = if (isOnline) stringResource(id = R.string.admin_device_online) else stringResource(id = R.string.admin_device_offline)
                                        val statusColor = if (isOnline) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                        DropdownMenuItem(
                                            text = {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(text = "$nickPart - $platePart ")
                                                    Text(
                                                        text = "($statusText)",
                                                        color = statusColor
                                                    )
                                                }
                                            },
                                            onClick = {
                                                 selectedRemoteDeviceId = device.deviceId
                                                 selectedRemoteNickname = device.nickname.orEmpty()
                                                 // Use existing carPlate if present, otherwise keep whatever is currently in controlTargetPlate
                                                 controlTargetPlate = device.carPlate.orEmpty()
                                                 remoteDeviceDropdownExpanded = false

                                                 if (controlTargetPlate.isNotBlank()) {
                                                    loadControlConfigForPlate(controlTargetPlate) { cfg ->
                                                        trackingEnabled = cfg.trackingEnabled
                                                        updateIntervalMinutes = cfg.updateIntervalMinutes
                                                        // border region fields are no longer stored in this screen
                                                    }
                                                 }
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // Tracking controls for the selected device/car
                        if (selectedRemoteDeviceId != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = controlTargetPlate,
                                onValueChange = { controlTargetPlate = it.uppercase() },
                                label = { Text(stringResource(id = R.string.admin_remote_car_plate_for_device)) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )

                            // Online / Offline status for this device based on devices/{deviceId}/status/lastSeen
                            val currentDevice = remoteDevices.firstOrNull { it.deviceId == selectedRemoteDeviceId }
                            val isOnline = currentDevice?.lastSeen?.let { lastSeen ->
                                 System.currentTimeMillis() - lastSeen < 60_000L
                             } ?: false

                             val statusLabel = if (isOnline) {
                                 stringResource(id = R.string.admin_device_online)
                             } else {
                                 stringResource(id = R.string.admin_device_offline)
                             }
                             val color = if (isOnline) {
                                 MaterialTheme.colorScheme.primary
                             } else {
                                 MaterialTheme.colorScheme.error
                             }
                             Text(
                                 text = statusLabel,
                                 color = color,
                                 style = MaterialTheme.typography.bodyMedium,
                                 modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
                             )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(stringResource(id = R.string.admin_tracking_enabled))
                                Switch(
                                    checked = trackingEnabled,
                                    onCheckedChange = { trackingEnabled = it }
                                )
                            }

                            Spacer(modifier = Modifier.height(4.dp))
                            Text(stringResource(id = R.string.admin_gps_update_interval, updateIntervalMinutes.toInt()))
                            Slider(
                                value = updateIntervalMinutes,
                                onValueChange = { updateIntervalMinutes = it.coerceIn(1f, 15f) },
                                valueRange = 1f..15f,
                                steps = 13
                            )

                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    val plate = controlTargetPlate.trim().uppercase()
                                    if (plate.isBlank()) return@Button

                                    val previousPlate = remoteDevices.firstOrNull { it.deviceId == selectedRemoteDeviceId }?.carPlate?.trim()?.uppercase()

                                    // Always save plate back to /devices/{id}/carPlate so it persists
                                    selectedRemoteDeviceId?.let { id ->
                                        FirebaseDatabase.getInstance()
                                            .getReference("devices")
                                            .child(id)
                                            .child("carPlate")
                                            .setValue(plate)
                                    }

                                    val controlRef = FirebaseDatabase.getInstance()
                                        .getReference("cars")
                                        .child(plate)
                                        .child("control")

                                    val updates = mutableMapOf<String, Any>()
                                    updates["trackingEnabled"] = trackingEnabled
                                    updates["updateIntervalMs"] = (updateIntervalMinutes.toLong().coerceIn(1L, 15L)) * 60_000L

                                    controlRef.updateChildren(updates)
                                        .addOnSuccessListener {
                                            // Remove focus so cursor disappears from the car plate field
                                            focusManager.clearFocus()

                                            // If the car plate is new or changed, trigger warning dialog; otherwise toast
                                            if (previousPlate == null || previousPlate != plate) {
                                                showRemotePlateWarning = true
                                            } else {
                                                Toast.makeText(
                                                    appContext,
                                                    "Car settings saved",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                        .addOnFailureListener { ex ->
                                            Log.e("AdminSettings", "Failed to save car settings", ex)
                                            Toast.makeText(appContext, ex.message ?: "Save failed", Toast.LENGTH_LONG).show()
                                        }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Save car settings")
                            }

                            Button(
                                onClick = {
                                    val id = selectedRemoteDeviceId
                                    if (id.isNullOrBlank()) return@Button
                                    // Simple confirmation: use a Toast + immediate delete to avoid new state variables
                                    val ref = FirebaseDatabase.getInstance().getReference("devices").child(id)
                                    ref.removeValue()
                                        .addOnSuccessListener {
                                            Toast.makeText(appContext, "Device deleted", Toast.LENGTH_SHORT).show()
                                            // Remove from local list and clear selection
                                            remoteDevices = remoteDevices.filterNot { it.deviceId == id }
                                            selectedRemoteDeviceId = null
                                            selectedRemoteNickname = ""
                                            controlTargetPlate = ""
                                        }
                                        .addOnFailureListener { ex ->
                                            Log.e("AdminSettings", "Failed to delete device $id", ex)
                                            Toast.makeText(appContext, ex.message ?: "Delete failed", Toast.LENGTH_LONG).show()
                                        }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(text = stringResource(id = R.string.admin_delete_device_button))
                            }
                        }

                        // After dropdown selection block, show nickname editor for selected remote device
                        if (selectedRemoteDeviceId != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = selectedRemoteNickname,
                                onValueChange = { selectedRemoteNickname = it },
                                label = { Text(stringResource(id = R.string.admin_remote_nickname_label)) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            Button(
                                onClick = {
                                    if (isSavingRemoteNickname) return@Button
                                    val id = selectedRemoteDeviceId ?: return@Button
                                    isSavingRemoteNickname = true
                                    val value = selectedRemoteNickname.ifBlank { null }
                                    FirebaseDatabase.getInstance()
                                        .getReference("devices")
                                        .child(id)
                                        .child("nickname")
                                        .setValue(value)
                                        .addOnSuccessListener {
                                            Toast.makeText(appContext, appContext.getString(R.string.admin_remote_nickname_saved), Toast.LENGTH_SHORT).show()
                                            // update local list
                                            remoteDevices = remoteDevices.map { dev ->
                                                if (dev.deviceId == id) dev.copy(nickname = selectedRemoteNickname.ifBlank { null }) else dev
                                            }
                                        }
                                        .addOnFailureListener { ex ->
                                            Log.e("AdminSettings", "Failed to save remote nickname", ex)
                                            Toast.makeText(appContext, ex.message ?: "Save failed", Toast.LENGTH_LONG).show()
                                        }
                                        .addOnCompleteListener {
                                            isSavingRemoteNickname = false
                                        }
                                },
                                enabled = !isSavingRemoteNickname,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(id = R.string.admin_remote_nickname_save_button))
                            }
                        }

                        // Warning dialog when master changes remote car plate
                        if (showRemotePlateWarning) {
                            AlertDialog(
                                onDismissRequest = { showRemotePlateWarning = false },
                                confirmButton = {
                                    TextButton(onClick = { showRemotePlateWarning = false }) {
                                        Text(stringResource(id = R.string.cancel))
                                    }
                                },
                                title = {
                                    Text(
                                        stringResource(id = R.string.admin_remote_plate_warning_title),
                                        color = MaterialTheme.colorScheme.error
                                    )
                                },
                                text = {
                                    Text(
                                        stringResource(id = R.string.admin_remote_plate_warning_message),
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            )
                        }


                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = {
                                val ref = FirebaseDatabase.getInstance().getReference("cars")
                                val cutoff = System.currentTimeMillis() - 15 * 60_000L
                                ref.get().addOnSuccessListener { snap ->
                                    var removed = 0
                                    snap.children.forEach { carSnap ->
                                        val lastSeen = carSnap.child("status").child("lastSeen").getValue(Long::class.java)
                                        if (lastSeen != null && lastSeen < cutoff) {
                                            carSnap.ref.removeValue()
                                            removed++
                                        }
                                    }
                                    Toast.makeText(appContext, "Cleared $removed offline car(s)", Toast.LENGTH_SHORT).show()
                                    loadAvailablePlates()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(id = R.string.admin_clear_offline_cars))
                        }
                    }
                }

                // --- Booking notifications toggle ---
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = stringResource(id = R.string.admin_label_booking_notifications))
                    Switch(
                        checked = bookingNotifEnabled,
                        onCheckedChange = { enabled ->
                            persistBookingNotif(enabled)
                            bookingNotifEnabled = enabled
                            val nicknameSafe = nickname.ifBlank { deviceId }
                            if (enabled) {
                                Log.i("AdminSettings", "Booking notifications ON: fetching FCM token")
                                AppFirebaseMessagingService.fetchToken { token ->
                                    if (token == null) {
                                        Log.w("AdminSettings", "FCM token null; cannot register")
                                        Toast.makeText(appContext, "FCM token failed", Toast.LENGTH_SHORT).show()
                                        return@fetchToken
                                    }
                                    Log.i("AdminSettings", "FCM token fetched: ${token}")
                                    coroutineScope.launch {
                                        try {
                                            Log.i(
                                                "AdminSettings",
                                                "Register call → url=$API_URL deviceId=$deviceId tokenLen=${token.length}"
                                            )
                                            val (ok, body) = registerTokenApi(
                                                apiUrl = API_URL,
                                                sharedSecret = API_TOKEN,
                                                deviceId = deviceId,
                                                nickname = nicknameSafe,
                                                fcmToken = token,
                                                calendarId = "main"
                                            )
                                            Log.i("AdminSettings", "Register response ok=$ok body=$body")
                                            if (ok) {
                                                Toast.makeText(appContext, "Booking notifications ON", Toast.LENGTH_SHORT).show()
                                            } else {
                                                Toast.makeText(appContext, "Register failed", Toast.LENGTH_SHORT).show()
                                            }
                                        } catch (e: Exception) {
                                            Log.e("AdminSettings", "Register token failed", e)
                                            Toast.makeText(appContext, "Register failed: ${e.message}", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                            } else {
                                Log.i("AdminSettings", "Booking notifications OFF: unregistering")
                                coroutineScope.launch {
                                    try {
                                        val (ok, body) = unregisterTokenApi(
                                            apiUrl = API_URL,
                                            sharedSecret = API_TOKEN,
                                            deviceId = deviceId,
                                            calendarId = "main"
                                        )
                                        Log.i("AdminSettings", "Unregister response ok=$ok body=$body")
                                        if (ok) {
                                            Toast.makeText(appContext, "Booking notifications OFF", Toast.LENGTH_SHORT).show()
                                            com.transpolink.logs.notifications.NotificationRepository.clearAll()
                                        } else {
                                            Toast.makeText(appContext, "Unregister failed", Toast.LENGTH_SHORT).show()
                                        }
                                    } catch (e: Exception) {
                                        Log.e("AdminSettings", "Unregister token failed", e)
                                        Toast.makeText(appContext, "Unregister failed: ${e.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                // --- Location service controls (for admin) ---
                if (isMaster) {
                    Text(
                        text = stringResource(id = R.string.admin_location_service_controls),
                        style = MaterialTheme.typography.titleMedium
                    )

                    // Fine location permission status
                    val fineLocationGranted = hasFineLocation()
                    val bgLocationGranted = hasBackgroundLocation()
                    val fgServiceLocationGranted = hasForegroundServiceLocationPermission()

                    val fineLocationStatus = if (fineLocationGranted) {
                        stringResource(id = R.string.admin_permission_granted)
                    } else {
                        stringResource(id = R.string.admin_permission_denied)
                    }

                    val bgLocationStatus = if (bgLocationGranted) {
                        stringResource(id = R.string.admin_permission_granted)
                    } else {
                        stringResource(id = R.string.admin_permission_denied)
                    }

                    val fgServiceLocationStatus = if (fgServiceLocationGranted) {
                        stringResource(id = R.string.admin_permission_granted)
                    } else {
                        stringResource(id = R.string.admin_permission_denied)
                    }

                    // Fine location permission row
                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = stringResource(id = R.string.admin_fine_location_permission),
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = fineLocationStatus,
                                color = if (fineLocationGranted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = stringResource(id = R.string.admin_background_location_permission),
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = bgLocationStatus,
                                color = if (bgLocationGranted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = stringResource(id = R.string.admin_foreground_service_location_permission),
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = fgServiceLocationStatus,
                                color = if (fgServiceLocationGranted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Start/Stop service button
                    Button(
                        onClick = {
                            if (fgServiceLocationGranted) {
                                // Already have permission, just start the service
                                startLocationService()
                            } else {
                                // Attempt to request permissions and start the service
                                attemptStartLocationServiceWithPermissions()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(id = R.string.admin_start_location_service))
                    }
                }
            }
        }
    )

    if (showChangePasswordConfirm) {
        AlertDialog(
            onDismissRequest = { showChangePasswordConfirm = false },
            title = { Text(stringResource(id = R.string.admin_app_password_confirm_title)) },
            text = { Text(stringResource(id = R.string.admin_app_password_confirm_message, changePasswordCountdown)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val saved = AppLoginManager.setAppPassword(appContext, newAppPassword)
                        if (saved) {
                            newAppPassword = ""
                            appPasswordError = null
                            showChangePasswordConfirm = false
                            Toast.makeText(appContext, appContext.getString(R.string.admin_app_password_saved), Toast.LENGTH_SHORT).show()
                        } else {
                            appPasswordError = appContext.getString(
                                R.string.admin_app_password_min_length_error,
                                AppLoginManager.MIN_APP_PASSWORD_LENGTH
                            )
                            showChangePasswordConfirm = false
                        }
                    },
                    enabled = changePasswordCountdown <= 0
                ) {
                    Text(stringResource(id = R.string.admin_remote_plate_warning_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showChangePasswordConfirm = false }) {
                    Text(stringResource(id = R.string.calendar_cancel_button))
                }
            }
        )
    }
}
