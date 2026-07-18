package com.transpolink.logs.admin

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.rememberCameraPositionState
import com.transpolink.logs.Screen
import com.transpolink.logs.location.LocationService
import android.util.Log
import androidx.compose.runtime.rememberCoroutineScope
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.res.stringResource
import com.transpolink.logs.R

object AdminSession {
    var isUnlocked: Boolean = false
    const val MASTER_PASSWORD: String = "131413" // TODO: change to real password logic
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminMapScreen(navController: NavHostController) {
    var passwordInput by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var localUnlocked by remember { mutableStateOf(AdminSession.isUnlocked) }

    fun lockAdmin() {
        AdminSession.isUnlocked = false
        localUnlocked = false
        passwordInput = ""
        errorMessage = null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (localUnlocked)
                            stringResource(id = R.string.admin_map_title_unlocked)
                        else
                            stringResource(id = R.string.admin_map_title_locked)
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(
                            imageVector = Icons.Filled.ArrowBack,
                            contentDescription = stringResource(id = R.string.back)
                        )
                    }
                },
                actions = {
                    if (localUnlocked) {
                        IconButton(onClick = { navController.navigate(Screen.AdminSettings.route) }) {
                            Icon(
                                imageVector = Icons.Filled.Settings,
                                contentDescription = stringResource(id = R.string.admin_settings_title)
                            )
                        }
                        IconButton(onClick = { navController.navigate(Screen.AdminBorderLogs.route) }) {
                            Icon(
                                imageVector = Icons.Filled.List,
                                contentDescription = stringResource(id = R.string.admin_border_logs_title)
                            )
                        }
                    }
                    IconButton(onClick = {
                        if (localUnlocked) lockAdmin()
                    }) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = if (localUnlocked)
                                stringResource(id = R.string.admin_lock_now)
                            else
                                stringResource(id = R.string.admin_locked_state)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        if (!localUnlocked) {
            // Password screen
            Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .padding(16.dp)
                    .fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                OutlinedTextField(
                    value = passwordInput,
                    onValueChange = {
                        passwordInput = it
                        errorMessage = null
                    },
                    label = { Text(stringResource(id = R.string.admin_password_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                val wrongPasswordText = stringResource(id = R.string.admin_password_wrong)
                Button(
                    onClick = {
                        if (passwordInput == AdminSession.MASTER_PASSWORD) {
                            AdminSession.isUnlocked = true
                            localUnlocked = true
                            errorMessage = null
                        } else {
                            // use pre-computed string, not stringResource() here
                            errorMessage = wrongPasswordText
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(id = R.string.admin_unlock_button))
                }
                errorMessage?.let { msg ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(msg, color = MaterialTheme.colorScheme.error)
                }
            }
        } else {
            // Real GoogleMap content when admin is unlocked
            val hkCenter = LatLng(22.3, 114.16)
            val cameraPositionState = rememberCameraPositionState {
                position = CameraPosition.fromLatLngZoom(hkCenter, 10f)
            }

            val coroutineScope = rememberCoroutineScope()
            val staleThresholdMs = 6 * 60 * 1000L

            // State for remote car tracking via Firebase
            var watchedPlate by remember { mutableStateOf("") }
            var remoteMarkerPosition by remember { mutableStateOf<LatLng?>(null) }
            var lastUpdated by remember { mutableStateOf<Long?>(null) }
            var remoteStale by remember { mutableStateOf(false) }
            var remoteLat by remember { mutableStateOf<Double?>(null) }
            var remoteLng by remember { mutableStateOf<Double?>(null) }

            // NEW: loading state for Refresh button
            var isRefreshing by remember { mutableStateOf(false) }

            // List of available car plates from Firebase /cars
            var availablePlates by remember { mutableStateOf<List<String>>(emptyList()) }
            var platesDropdownExpanded by remember { mutableStateOf(false) }

            // NEW: online/offline state based on lastSeen
            var watchedLastSeen by remember { mutableStateOf<Long?>(null) }
            val isOnline = remember(watchedLastSeen) {
                watchedLastSeen?.let { lastSeen ->
                    (System.currentTimeMillis() - lastSeen) < 60_000L
                } ?: false
            }

            // Initial quick load once
            LaunchedEffect(Unit) {
                val ref = FirebaseDatabase.getInstance().getReference("cars")
                ref.get().addOnSuccessListener { snap ->
                    val now = System.currentTimeMillis()
                    val keys = snap.children.mapNotNull { carSnap ->
                        val key = carSnap.key ?: return@mapNotNull null
                        val lastSeen = carSnap.child("status").child("lastSeen")
                            .getValue(Long::class.java) ?: return@mapNotNull null
                        if (now - lastSeen <= staleThresholdMs) key else null
                    }.sorted()

                    availablePlates = keys
                    if (watchedPlate.isBlank() && keys.isNotEmpty()) {
                        watchedPlate = keys.first()
                    }
                }.addOnFailureListener { e ->
                    Log.e("AdminMapScreen", "Failed to load car plates", e)
                }
            }

            // Listen to Firebase for the watched plate
            DisposableEffect(watchedPlate) {
                if (watchedPlate.isBlank()) {
                    onDispose { }
                } else {
                    val carsRef = FirebaseDatabase.getInstance().getReference("cars")

                    // Location listener (existing)
                    val locRef = carsRef.child(watchedPlate).child("location")
                    val locListener = object : ValueEventListener {
                        override fun onDataChange(snapshot: DataSnapshot) {
                            val lat = snapshot.child("lat").getValue(Double::class.java)
                            val lng = snapshot.child("lng").getValue(Double::class.java)
                            val ts = snapshot.child("timestamp").getValue(Long::class.java)
                            val freshEnough = ts != null && (System.currentTimeMillis() - ts) <= staleThresholdMs
                            remoteLat = lat
                            remoteLng = lng
                            if (lat != null && lng != null && freshEnough) {
                                val pos = LatLng(lat, lng)
                                remoteMarkerPosition = pos
                                remoteStale = false
                                lastUpdated = ts
                                coroutineScope.launch {
                                    CameraUpdateFactory.newLatLngZoom(pos, 14f).let { update ->
                                        cameraPositionState.animate(update)
                                    }
                                }
                            } else {
                                remoteMarkerPosition = null
                                remoteStale = lat != null && lng != null && ts != null
                                lastUpdated = ts
                            }
                        }

                        override fun onCancelled(error: DatabaseError) {
                            Log.e("AdminMapScreen", "Location listener cancelled: ${error.message}")
                        }
                    }

                    // NEW: status listener for lastSeen
                    val statusRef = carsRef.child(watchedPlate).child("status").child("lastSeen")
                    val statusListener = object : ValueEventListener {
                        override fun onDataChange(snapshot: DataSnapshot) {
                            watchedLastSeen = snapshot.getValue(Long::class.java)
                        }

                        override fun onCancelled(error: DatabaseError) {
                            Log.e("AdminMapScreen", "Status listener cancelled: ${error.message}")
                        }
                    }

                    locRef.addValueEventListener(locListener)
                    statusRef.addValueEventListener(statusListener)

                    onDispose {
                        locRef.removeEventListener(locListener)
                        statusRef.removeEventListener(statusListener)
                    }
                }
            }

            Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .padding(16.dp)
                    .fillMaxSize(),
                horizontalAlignment = Alignment.Start
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(stringResource(id = R.string.admin_live_map_header))
                        Spacer(modifier = Modifier.height(4.dp))
                        val lastText = lastUpdated?.let { ts ->
                            // Format as dd-MM-yyyy HH:mm (local time)
                            val sdf = java.text.SimpleDateFormat("dd-MM-yyyy HH:mm", java.util.Locale.getDefault())
                            val date = java.util.Date(ts)
                            stringResource(
                                id = R.string.admin_last_updated,
                                sdf.format(date)
                            )
                        } ?: stringResource(id = R.string.admin_last_updated_na)
                        Text(
                            text = lastText,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Button(
                        onClick = {
                            if (watchedPlate.isNotBlank()) {
                                isRefreshing = true
                                val ref = FirebaseDatabase.getInstance()
                                    .getReference("cars")
                                    .child(watchedPlate)
                                    .child("location")
                                ref.get().addOnSuccessListener { snap ->
                                    val lat = snap.child("lat").getValue(Double::class.java)
                                    val lng = snap.child("lng").getValue(Double::class.java)
                                    val ts = snap.child("timestamp").getValue(Long::class.java)
                                    val freshEnough = ts != null && (System.currentTimeMillis() - ts) <= staleThresholdMs
                                    remoteLat = lat
                                    remoteLng = lng
                                    if (lat != null && lng != null && freshEnough) {
                                        val pos = LatLng(lat, lng)
                                        remoteMarkerPosition = pos
                                        remoteStale = false
                                        lastUpdated = ts
                                        coroutineScope.launch {
                                            CameraUpdateFactory.newLatLngZoom(pos, 14f).let { update ->
                                                cameraPositionState.animate(update)
                                            }
                                        }
                                    } else {
                                        remoteMarkerPosition = null
                                        remoteStale = lat != null && lng != null && ts != null
                                        lastUpdated = ts
                                    }
                                    // Keep spinner visible at least 1 second so user can see it
                                    coroutineScope.launch {
                                        delay(1000)
                                        isRefreshing = false
                                    }
                                }.addOnFailureListener { e ->
                                    Log.e("AdminMapScreen", "Failed to refresh location", e)
                                    coroutineScope.launch {
                                        delay(1000)
                                        isRefreshing = false
                                    }
                                }
                            }
                        },
                        enabled = !isRefreshing
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .size(18.dp)
                                    .padding(end = 8.dp),
                                strokeWidth = 2.dp
                            )
                        }
                        Text(stringResource(id = R.string.admin_refresh))
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Show real latitude/longitude for the selected remote car instead of debug text
                val coordText = if (remoteMarkerPosition != null && remoteLat != null && remoteLng != null) {
                    stringResource(
                        id = R.string.admin_lat_lng,
                        remoteLat!!,
                        remoteLng!!
                    )
                } else {
                    stringResource(id = R.string.admin_lat_lng_na)
                }
                Text(
                    text = coordText,
                    style = MaterialTheme.typography.bodySmall
                )

                if (remoteStale) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(id = R.string.admin_remote_stale),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))

                // DROPDOWN: choose car plate from Firebase (reload on expand)
                ExposedDropdownMenuBox(
                    expanded = platesDropdownExpanded,
                    onExpandedChange = { expanded ->
                        if (expanded) {
                            val ref = FirebaseDatabase.getInstance().getReference("cars")
                            ref.get().addOnSuccessListener { snap ->
                                val now = System.currentTimeMillis()
                                val keys = snap.children.mapNotNull { carSnap ->
                                    val key = carSnap.key ?: return@mapNotNull null
                                    val lastSeen = carSnap.child("status").child("lastSeen")
                                        .getValue(Long::class.java) ?: return@mapNotNull null
                                    if (now - lastSeen <= staleThresholdMs) key else null
                                }.sorted()
                                availablePlates = keys
                                if (watchedPlate.isBlank() && keys.isNotEmpty()) {
                                    watchedPlate = keys.first()
                                }
                            }.addOnFailureListener { e ->
                                Log.e("AdminMapScreen", "Failed to refresh car plates", e)
                            }
                        }
                        platesDropdownExpanded = expanded
                    }
                ) {
                    OutlinedTextField(
                        value = watchedPlate,
                        onValueChange = {}, // read-only, selection via menu
                        label = { Text(stringResource(id = R.string.admin_car_dropdown_label)) },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth(),
                        readOnly = true,
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = platesDropdownExpanded)
                        },
                        colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors()
                    )
                    ExposedDropdownMenu(
                        expanded = platesDropdownExpanded,
                        onDismissRequest = { platesDropdownExpanded = false }
                    ) {
                        if (availablePlates.isEmpty()) {
                            DropdownMenuItem(
                                text = { Text(stringResource(id = R.string.admin_no_cars_available)) },
                                onClick = { platesDropdownExpanded = false }
                            )
                        } else {
                            availablePlates.forEach { plate ->
                                DropdownMenuItem(
                                    text = { Text(plate) },
                                    onClick = {
                                        watchedPlate = plate
                                        platesDropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                GoogleMap(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    cameraPositionState = cameraPositionState
                ) {
                    remoteMarkerPosition?.let { pos ->
                        Marker(
                            state = MarkerState(position = pos),
                            title = "Remote car $watchedPlate",
                            snippet = "From Firebase"
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Use the list icon in the top bar to view border crossing logs.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
