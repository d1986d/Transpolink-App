package com.transpolink.logs.location

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.transpolink.logs.admin.DeviceRoleStore
import kotlinx.coroutines.flow.first

/**
 * Periodic background check to ensure LocationService is running
 * for devices that are in USER mode with a valid car plate.
 */
class LocationHealthWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : Worker(appContext, workerParams) {

    override fun doWork(): Result {
        val context = applicationContext
        return try {
            val store = DeviceRoleStore(context)
            // Use runCatching + blocking call to read first role value safely
            val role = runCatching { kotlinx.coroutines.runBlocking { store.roleFlow.first() } }
                .getOrElse {
                    Log.e("LocationHealthWorker", "Failed to read role", it)
                    return Result.retry()
                }

            val isUser = !role.isMaster
            val plate = role.carPlate

            Log.d("LocationHealthWorker", "Checking role: isUser=$isUser, plate=$plate")

            if (isUser && !plate.isNullOrBlank()) {
                try {
                    val intent = Intent(context, LocationService::class.java).apply {
                        action = LocationService.ACTION_START
                    }
                    ContextCompat.startForegroundService(context, intent)
                    Log.d("LocationHealthWorker", "Ensured LocationService is started")
                } catch (e: Exception) {
                    Log.e("LocationHealthWorker", "Failed to start LocationService", e)
                    return Result.retry()
                }
            } else {
                Log.d("LocationHealthWorker", "Not user mode or no plate; nothing to do")
            }

            Result.success()
        } catch (e: Exception) {
            Log.e("LocationHealthWorker", "Error in health check", e)
            Result.retry()
        }
    }
}
