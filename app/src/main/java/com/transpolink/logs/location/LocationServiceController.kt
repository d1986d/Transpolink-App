package com.transpolink.logs.location

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

object LocationServiceController {

    fun startService(context: Context) {
        val intent = Intent(context, com.transpolink.logs.location.LocationService::class.java).apply {
            action = com.transpolink.logs.location.LocationService.ACTION_START
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun stopService(context: Context) {
        val intent = Intent(context, com.transpolink.logs.location.LocationService::class.java).apply {
            action = com.transpolink.logs.location.LocationService.ACTION_STOP
        }
        context.startService(intent)
    }
}
