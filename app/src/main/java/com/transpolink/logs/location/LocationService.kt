package com.transpolink.logs.location

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.transpolink.logs.MainActivity
import com.transpolink.logs.R
import com.transpolink.logs.admin.DeviceRoleStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class LocationService : Service(), LocationListener {

    companion object {
        private const val CHANNEL_ID = "location_tracking"
        private const val NOTIFICATION_ID = 1001
        private const val TAG = "LocationService"

        const val ACTION_START = "com.transpolink.logs.location.START"
        const val ACTION_STOP = "com.transpolink.logs.location.STOP"

        // A flow to broadcast location updates to any collectors (like the UI)
        private val _locationUpdates = MutableSharedFlow<Location>()
        val locationUpdates = _locationUpdates.asSharedFlow()

        // Expose last known location for simple debugging / UI display
        var lastLat by mutableStateOf<Double?>(null)
            private set
        var lastLng by mutableStateOf<Double?>(null)
            private set
        @Volatile
        var carPlate: String? = null

        // TODO: replace with your deployed Apps Script WebApp URL
        private const val WEB_API_URL = "https://script.google.com/macros/s/AKfycbz0RVdv6plg18cHWD0JNYOjICOG4xmn-uBQtB0Mi5dIUFOy_eBQVJg49KyHdYd-5Atr/exec" // e.g. https://script.google.com/macros/s/.../exec
        private const val API_TOKEN = "Abcd1234"

        // Default values if there is no remote control config
        private const val DEFAULT_UPDATE_INTERVAL_MS = 300_000L // 5 minutes
        private const val MIN_UPDATE_INTERVAL_MS = 60_000L      // 1 minute
        private const val MAX_UPDATE_INTERVAL_MS = 900_000L     // 15 minutes

        // Temporarily reduce border-crossing throttle to 30 seconds for testing
        private const val BORDER_MIN_INTERVAL_MS = 30_000L
        private const val HEARTBEAT_INTERVAL_MS = 30_000L

        // --- Zone system ---
        // Use Google Maps LatLng for compatibility with Maps/FusedLocation APIs.
        // This zone system is ONLY responsible for deciding which named region a
        // point is in: "Macau", "Hengqin", "Hong Kong", "HZMB", or "China".
        // There is intentionally NO China polygon; anything outside the polygons
        // below will be classified as "China" by name only.

        data class Zone(
            val name: String,
            val polygon: List<com.google.android.gms.maps.model.LatLng>
        )

        // HZMB bridge corridor – SEA crossing part only.
        // Starts exactly at longitude 113.5878 from Macau/Zhuhai artificial island side
        // and extends east to 113.8650, covering the main bridge + tunnel + Eastern
        // Artificial Island, but not Lantau / Airport / HK Port.
        private val hzmbZone = Zone(
            name = "HZMB",
            polygon = listOf(
                // NW corner – north of the bridge, west side
                com.google.android.gms.maps.model.LatLng(22.3000, 113.5878),
                // NE corner – north of the bridge, just east of the Eastern Artificial Island
                com.google.android.gms.maps.model.LatLng(22.3000, 113.8650),
                // SE corner – south of the bridge, east side
                com.google.android.gms.maps.model.LatLng(22.1850, 113.8650),
                // SW corner – south of the bridge, near Macau/Zhuhai Port artificial island
                com.google.android.gms.maps.model.LatLng(22.1850, 113.5878),
                // Close polygon
                com.google.android.gms.maps.model.LatLng(22.3000, 113.5878)
            )
        )

        // Macau zone – main Macau + Macau-jurisdiction areas on Hengqin (UM campus,
        // Macau side of Hengqin Port). West edge at 113.5450 so it does not overlap
        // the Hengqin mainland box.
        private val macauZone = Zone(
            name = "Macau",
            polygon = listOf(
                com.google.android.gms.maps.model.LatLng(22.21703, 113.54500), // NW - trimmed west edge at 113.545
                com.google.android.gms.maps.model.LatLng(22.21703, 113.63014), // NE
                com.google.android.gms.maps.model.LatLng(22.07667, 113.63014), // SE
                com.google.android.gms.maps.model.LatLng(22.07667, 113.54500), // SW
                com.google.android.gms.maps.model.LatLng(22.21703, 113.54500)  // close
            )
        )

        // Hengqin zone – Hengqin (Chinese jurisdiction part of the island), west of
        // the 113.545E meridian so it does not overlap macauZone.
        private val hengqinZone = Zone(
            name = "Hengqin",
            polygon = listOf(
                // NW corner – north of the main developed part of Hengqin
                com.google.android.gms.maps.model.LatLng(22.1800, 113.4440),
                // NE corner – up to the Macau/Hengqin separation line at 113.545E
                com.google.android.gms.maps.model.LatLng(22.1800, 113.5450),
                // SE corner – southern part of the island
                com.google.android.gms.maps.model.LatLng(22.0600, 113.5450),
                // SW corner – southwestern coastline
                com.google.android.gms.maps.model.LatLng(22.0600, 113.4440),
                // Close polygon
                com.google.android.gms.maps.model.LatLng(22.1800, 113.4440)
            )
        )

        // Hong Kong zone – big rectangle including Lantau, HKIA, HK Port, Kowloon, HK Island.
        private val hongKongZone = Zone(
            name = "Hong Kong",
            polygon = listOf(
                com.google.android.gms.maps.model.LatLng(22.60, 113.80), // NW
                com.google.android.gms.maps.model.LatLng(22.60, 114.40), // NE
                com.google.android.gms.maps.model.LatLng(22.10, 114.40), // SE
                com.google.android.gms.maps.model.LatLng(22.10, 113.80), // SW
                com.google.android.gms.maps.model.LatLng(22.60, 113.80)  // close
            )
        )

        /**
         * Point-in-polygon using standard ray-casting algorithm.
         * Works whether the first and last polygon points are the same or not.
         */
        fun com.google.android.gms.maps.model.LatLng.isInside(polygon: List<com.google.android.gms.maps.model.LatLng>): Boolean {
            if (polygon.size < 3) return false

            var inside = false
            val x = this.longitude
            val y = this.latitude

            var j = polygon.size - 1
            for (i in polygon.indices) {
                val xi = polygon[i].longitude
                val yi = polygon[i].latitude
                val xj = polygon[j].longitude
                val yj = polygon[j].latitude

                val intersect = ((yi > y) != (yj > y)) &&
                    (x < (xj - xi) * (y - yi) / ((yj - yi) + 0.0) + xi)
                if (intersect) inside = !inside
                j = i
            }
            return inside
        }

        /**
         * Classify a LatLng into one of the named zones. HZMB is checked first so it
         * wins if there is any overlap; then Macau, then Hengqin, then Hong Kong.
         * Anything not in any of these polygons is treated as "China" (no China
         * polygon is defined, this is just the fallback label).
         */
        fun getZoneForLocation(latLng: com.google.android.gms.maps.model.LatLng): String {
            return when {
                latLng.isInside(hzmbZone.polygon)     -> "HZMB"
                latLng.isInside(macauZone.polygon)    -> "Macau"
                latLng.isInside(hengqinZone.polygon)  -> "Hengqin"
                latLng.isInside(hongKongZone.polygon) -> "Hong Kong"
                else                                  -> "China"
            }
        }

        // Keep detectRegion API but delegate to zone system so the rest of the service
        // doesn’t need to change.
        private fun detectRegion(lat: Double, lon: Double): String {
            return getZoneForLocation(com.google.android.gms.maps.model.LatLng(lat, lon))
        }
    }

    private var locationManager: LocationManager? = null
    private var lastRegion: String? = null
    private var lastBorderLogTimeMs: Long = 0L

    // LIVE CONTROL STATE (from Firebase /cars/{plate}/control)
    @Volatile private var trackingEnabled: Boolean = true
    @Volatile private var updateIntervalMs: Long = DEFAULT_UPDATE_INTERVAL_MS

    // Region rectangles for HK, Macau, China (lat & lng), configurable from Firebase
    // NOTE: These are now used only for the Admin UI / configuration screen; the
    // actual region detection for logging uses the fixed polygons above and the
    // implicit China fallback in getZoneForLocation.
    @Volatile private var hkMinLat: Double = 22.1200
    @Volatile private var hkMaxLat: Double = 22.5706
    @Volatile private var hkMinLng: Double = 113.8222
    @Volatile private var hkMaxLng: Double = 114.4522

    @Volatile private var macauMinLat: Double = 22.1500
    @Volatile private var macauMaxLat: Double = 22.2500
    @Volatile private var macauMinLng: Double = 113.5200
    @Volatile private var macauMaxLng: Double = 113.6100

    // Lazily create a DeviceRoleStore to read the current car plate for this device
    private val roleStore: DeviceRoleStore by lazy { DeviceRoleStore(applicationContext) }

    // Firebase listener for control node so we react in real-time to admin changes
    private var controlListener: ValueEventListener? = null

    // Track if foreground service has been started to avoid re-calling startForeground
    private var foregroundStarted = false

    // coroutine scope and job for 30-second heartbeat ping
    private val serviceJob: Job = SupervisorJob()
    private val serviceScope: CoroutineScope = CoroutineScope(Dispatchers.IO + serviceJob)

    // Identify this physical device for heartbeats
    private val deviceId: String by lazy {
        try {
            com.transpolink.logs.util.DeviceIdProvider.getDeviceId(applicationContext)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get deviceId", e)
            "UNKNOWN_DEVICE"
        }
    }

    private var heartbeatJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "LocationService onCreate")

        // Always try to initialise LocationManager here
        locationManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager

        // Attach control listener whenever a carPlate exists; this does NOT control heartbeat anymore.
        serviceScope.launch {
            roleStore.roleFlow.collectLatest { role ->
                val plate = role.carPlate?.trim()?.uppercase()
                carPlate = plate

                detachControlListener()
                if (!plate.isNullOrBlank()) {
                    attachControlListener(plate)
                }
            }
        }

        // Always send device-level heartbeat (master or user, plate or no plate)
        startHeartbeat()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand action=${intent?.action}, flags=$flags, startId=$startId")

        // Make sure we become a foreground service immediately when started with ACTION_START,
        // to satisfy the 5s deadline on Android 8+ and avoid ForegroundServiceDidNotStartInTimeException.
        if (intent?.action == ACTION_START && !foregroundStarted) {
            try {
                Log.d(TAG, "Starting foreground notification from onStartCommand")
                startForeground(NOTIFICATION_ID, createNotification())
                foregroundStarted = true
            } catch (e: IllegalStateException) {
                // If notifications are blocked or we're in the background illegally, log and stop.
                Log.e(TAG, "Failed to start foreground service from onStartCommand", e)
                stopSelf()
                return START_NOT_STICKY
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected error starting foreground in onStartCommand", e)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        when (intent?.action) {
            ACTION_START -> startLocationTracking()
            ACTION_STOP -> stopLocationTracking()
        }
        return START_STICKY
    }

    private fun startLocationTracking() {
        Log.d(TAG, "startLocationTracking called")
        if (!trackingEnabled) {
            Log.d(TAG, "Tracking disabled by control config, not requesting updates")
            return
        }

        // Ensure heartbeat is running whenever tracking is active, regardless of role
        startHeartbeat()

        // Use the LocationManager initialised in onCreate; if it's still null, try once more
        val lm = locationManager ?: getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        locationManager = lm
        if (lm == null) {
            Log.e(TAG, "LocationManager is null, cannot request updates")
            return
        }
        if (!hasLocationPermission()) {
            Log.w(TAG, "Missing location permission, cannot request updates")
            return
        }

        try {
            val interval = updateIntervalMs
            Log.d(TAG, "Requesting GPS updates every ${interval}ms (trackingEnabled=$trackingEnabled)")

            lm.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                interval,
                0f,
                this
            )

            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                Log.d(TAG, "Requesting NETWORK provider updates")
                lm.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    interval,
                    0f,
                    this
                )
            } else {
                Log.d(TAG, "NETWORK provider not enabled")
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException starting location updates", e)
            stopSelf()
        } catch (e: Exception) {
            Log.e(TAG, "Error starting location updates", e)
            stopSelf()
        }
    }

    private fun stopLocationTracking() {
        Log.d(TAG, "stopLocationTracking called")
        try {
            locationManager?.removeUpdates(this)
        } catch (e: Exception) {
            Log.e(TAG, "Error removing location updates", e)
        }

        // Detach control listener when stopping
        detachControlListener()

        // Stop heartbeat when tracking stops
        stopHeartbeat()

        if (foregroundStarted) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
        stopSelf()
    }

    private fun attachControlListener(plate: String?) {
        if (plate.isNullOrBlank()) return
        val db = FirebaseDatabase.getInstance()
        val controlRef = db.getReference("cars").child(plate).child("control")

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                try {
                    val enabled = snapshot.child("trackingEnabled").getValue(Boolean::class.java)
                    val interval = snapshot.child("updateIntervalMs").getValue(Long::class.java)

                    val regions = snapshot.child("regions")
                    val hkMinLatVal = regions.child("hkMinLat").getValue(Double::class.java)
                    val hkMaxLatVal = regions.child("hkMaxLat").getValue(Double::class.java)
                    val hkMinLngVal = regions.child("hkMinLng").getValue(Double::class.java)
                    val hkMaxLngVal = regions.child("hkMaxLng").getValue(Double::class.java)

                    val macMinLatVal = regions.child("macauMinLat").getValue(Double::class.java)
                    val macMaxLatVal = regions.child("macauMaxLat").getValue(Double::class.java)
                    val macMinLngVal = regions.child("macauMinLng").getValue(Double::class.java)
                    val macMaxLngVal = regions.child("macauMaxLng").getValue(Double::class.java)

                    enabled?.let { trackingEnabled = it }

                    interval?.let {
                        val clamped = it.coerceIn(MIN_UPDATE_INTERVAL_MS, MAX_UPDATE_INTERVAL_MS)
                        updateIntervalMs = clamped
                    }

                    // These assignments are kept for backward compatibility with Admin UI / Firebase,
                    // but they no longer affect classifyRegion, which uses polygons.
                    hkMinLatVal?.let { hkMinLat = it }
                    hkMaxLatVal?.let { hkMaxLat = it }
                    hkMinLngVal?.let { hkMinLng = it }
                    hkMaxLngVal?.let { hkMaxLng = it }

                    macMinLatVal?.let { macauMinLat = it }
                    macMaxLatVal?.let { macauMaxLat = it }
                    macMinLngVal?.let { macauMinLng = it }
                    macMaxLngVal?.let { macauMaxLng = it }

                    Log.d(
                        TAG,
                        "Control updated: trackingEnabled=$trackingEnabled, interval=$updateIntervalMs, " +
                            "hk=[($hkMinLat,$hkMaxLat),($hkMinLng,$hkMaxLng)], macau=[($macauMinLat,$macauMaxLat),($macauMinLng,$macauMaxLng)]"
                    )

                    // Whenever control settings change and tracking is enabled, (re)start GPS updates.
                    // This ensures master mode with a car plate and trackingEnabled=true begins sending GPS.
                    if (trackingEnabled) {
                        Log.d(TAG, "Control indicates trackingEnabled=true, (re)starting location tracking")
                        startLocationTracking()
                    } else {
                        Log.d(TAG, "Control indicates trackingEnabled=false, stopping location tracking")
                        stopLocationTracking()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error parsing control config", e)
                }
            }

            override fun onCancelled(error: DatabaseError) {
                Log.e(TAG, "Control listener cancelled: ${error.message}")
            }
        }

        controlRef.addValueEventListener(listener)
        controlListener = listener
    }

    private fun detachControlListener() {
        try {
            val plate = carPlate
            if (plate.isNullOrBlank()) return
            val listener = controlListener ?: return
            val db = FirebaseDatabase.getInstance()
            val controlRef = db.getReference("cars").child(plate).child("control")
            controlRef.removeEventListener(listener)
            controlListener = null
        } catch (e: Exception) {
            Log.e(TAG, "Error detaching control listener", e)
        }
    }

    // NEW: 30-second heartbeat coroutine
    private fun startHeartbeat() {
        if (heartbeatJob?.isActive == true) return

        heartbeatJob = serviceScope.launch {
            Log.d(TAG, "Heartbeat loop started for device $deviceId")
            while (isActive) {
                try {
                    val now = System.currentTimeMillis()
                    FirebaseDatabase.getInstance()
                        .getReference("devices")
                        .child(deviceId)
                        .child("status")
                        .child("lastSeen")
                        .setValue(now)
                    Log.d(TAG, "Heartbeat: updated /devices/$deviceId/status/lastSeen=$now")
                } catch (e: Exception) {
                    Log.e(TAG, "Heartbeat: failed to write device lastSeen", e)
                }

                try {
                    delay(HEARTBEAT_INTERVAL_MS)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    Log.d(TAG, "Heartbeat loop cancelled")
                    break
                }
            }
        }
    }

    private fun stopHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = null
    }

    private fun pushLocationToFirebase(lat: Double, lng: Double) {
        // Any device (master or user) with a car plate should write GPS under /cars/{plate}.
        val plate = runBlocking {
            try {
                roleStore.roleFlow.first().carPlate?.trim()?.uppercase()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to read car plate for location update", e)
                null
            }
        }

        if (plate.isNullOrBlank()) {
            Log.d(TAG, "Skipping car location update: plate is blank (plate=$plate)")
            return
        }

        val db = FirebaseDatabase.getInstance()
        val locationRef = db.getReference("cars").child(plate).child("location")
        val statusRef = db.getReference("cars").child(plate).child("status").child("lastSeen")

        val timestamp = System.currentTimeMillis()

        // Write location data
        val locationData = mapOf("lat" to lat, "lng" to lng, "timestamp" to timestamp)
        locationRef.setValue(locationData)
            .addOnSuccessListener {
                Log.d(TAG, "Location updated in Firebase for plate=$plate: $locationData")
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Failed to update location in Firebase", e)
            }

        // Update lastSeen timestamp
        statusRef.setValue(timestamp)
            .addOnSuccessListener {
                Log.d(TAG, "lastSeen updated in Firebase for plate=$plate: $timestamp")
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Failed to update lastSeen in Firebase", e)
            }
    }

    override fun onLocationChanged(location: Location) {
        Log.d(TAG, "Location changed: ${location.latitude}, ${location.longitude}")
        lastLat = location.latitude
        lastLng = location.longitude

        // Classify current region based on fixed polygons / China box
        val currentRegion = classifyRegion(location.latitude, location.longitude)
        val previousRegion = lastRegion
        Log.d(TAG, "DEBUG_REGION current=$currentRegion, previous=$previousRegion at lat=${location.latitude},lng=${location.longitude}")

        if (previousRegion == null) {
            lastRegion = currentRegion
        } else if (currentRegion != previousRegion) {
            // Region transition detected – log border crossing with throttling
            handleRegionTransition(previousRegion, currentRegion, location.latitude, location.longitude)
            lastRegion = currentRegion
        }

        // Push the new location to Firebase
        pushLocationToFirebase(location.latitude, location.longitude)
    }

    private fun classifyRegion(lat: Double, lng: Double): String {
        // Delegate to the polygon-based detector so callers keep seeing the same labels.
        return detectRegion(lat, lng)
    }

    private fun handleRegionTransition(
        fromRegion: String,
        toRegion: String,
        lat: Double,
        lng: Double
    ) {
        // Ignore transitions that don't involve a real region on at least one side
        if (fromRegion == toRegion) return
        if (fromRegion == "Unknown" && toRegion == "Unknown") return

        val now = System.currentTimeMillis()
        // Simple throttle: at least BORDER_MIN_INTERVAL_MS between logs
        if (now - lastBorderLogTimeMs < BORDER_MIN_INTERVAL_MS) {
            Log.d(TAG, "Border log throttled: $fromRegion -> $toRegion")
            return
        }
        lastBorderLogTimeMs = now

        Log.d(TAG, "Border transition detected: $fromRegion -> $toRegion at ($lat,$lng)")

        val direction = "$fromRegion->$toRegion"

        // Read latest plate and deviceId in a safe way
        val plate = runBlocking {
            try {
                roleStore.roleFlow.first().carPlate?.trim()?.uppercase()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to read car plate for border log", e)
                null
            }
        } ?: "UNKNOWN"

        val deviceId = try {
            com.transpolink.logs.util.DeviceIdProvider.getDeviceId(applicationContext)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read deviceId for border log", e)
            "UNKNOWN"
        }

        // Notes: only 4 digits of latitude and longitude, no timestamp string
        val latRounded = String.format("%.4f", lat)
        val lngRounded = String.format("%.4f", lng)
        val notes = "lat=$latRounded,lng=$lngRounded"

        // Use the device's local time in an ISO-like string that WebApi can parse with new Date()
        val localNowMillis = System.currentTimeMillis()
        val localTimestampIso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getDefault()
        }.format(java.util.Date(localNowMillis))

        // Offload network call to serviceScope so we don't block location callbacks
        serviceScope.launch {
            try {
                com.transpolink.logs.apiLogBorderCrossing(
                    direction = direction,
                    fromRegion = fromRegion,
                    toRegion = toRegion,
                    carPlate = plate,
                    deviceId = deviceId,
                    notes = notes,
                    timestampIso = localTimestampIso
                )
                Log.d(TAG, "Border crossing logged via WebApi: $direction ($plate @ $lat,$lng) at $localTimestampIso")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to log border crossing", e)
            }
        }
    }

    private fun sendBorderLog(
        direction: String,
        fromRegion: String,
        toRegion: String,
        lat: Double,
        lng: Double
    ) {
        // TODO: Implement border crossing logics, such as calling the Apps Script Web API
        Log.d(TAG, "Border crossed $direction from $fromRegion to $toRegion at ($lat, $lng)")
    }

    private fun createNotification(): Notification {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Location tracking",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }

        val activityIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            activityIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, LocationService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Tracking location")
            .setContentText("Location service is tracking GPS in background.")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentIntent(pendingIntent)
            .addAction(
                R.drawable.ic_launcher_foreground,
                "Stop",
                stopPendingIntent
            )
            .setOngoing(true)
            .build()
    }

    private fun hasLocationPermission(): Boolean {
        val fineLocationGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarseLocationGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fineLocationGranted || coarseLocationGranted
    }


    override fun onDestroy() {
        super.onDestroy()
        try {
            stopHeartbeat()
            serviceJob.cancel()
        } catch (e: Exception) {
            Log.e(TAG, "Error cleaning up LocationService", e)
        }
    }
}
