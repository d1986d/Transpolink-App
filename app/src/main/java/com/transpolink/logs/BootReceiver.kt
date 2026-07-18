package com.transpolink.logs

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.transpolink.logs.location.LocationService

/**
 * Starts background GPS tracking automatically when the device boots,
 * but only if this device is in USER mode and has a car plate assigned.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return

        Log.d("BootReceiver", "Device boot completed, checking role for auto-start")

        val appContext = context.applicationContext

        // DeviceRoleStore already encapsulates how we persist role; we just ask for the last saved value.
        val prefs = appContext.getSharedPreferences("device_role_prefs", Context.MODE_PRIVATE)
        val isMaster = prefs.getBoolean("is_master", false)
        val carPlate = prefs.getString("car_plate", null)

        val isUser = !isMaster && !carPlate.isNullOrBlank()
        if (!isUser) {
            Log.d("BootReceiver", "Not auto-starting: device is master or has no car plate")
            return
        }

        Log.d("BootReceiver", "Auto-starting LocationService for user device, plate=$carPlate")

        val serviceIntent = Intent(appContext, LocationService::class.java).apply {
            action = LocationService.ACTION_START
        }
        ContextCompat.startForegroundService(appContext, serviceIntent)
    }
}

