package com.transpolink.logs.admin

import android.content.Context
import android.content.SharedPreferences
import android.content.Intent
import android.util.Log
import com.google.firebase.database.FirebaseDatabase
import com.transpolink.logs.location.LocationService
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Simple SharedPreferences-backed store for device role (master/user + carPlate).
 * This avoids DataStore dependencies and works fine for small settings.
 */
class DeviceRoleStore(context: Context) {

    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences("device_role_prefs", Context.MODE_PRIVATE)

    private val _roleFlow = MutableStateFlow(readFromPrefs())
    val roleFlow: Flow<DeviceRole> = _roleFlow.asStateFlow()

    private val currentRole: DeviceRole
        get() = _roleFlow.value

    private fun readFromPrefs(): DeviceRole {
        // Seed defaults the first time so fresh installs always start as user mode
        if (!prefs.contains("is_master")) {
            prefs.edit()
                .putBoolean("is_master", false)
                .remove("car_plate")
                .apply()
        }

        val isMaster = prefs.getBoolean("is_master", false)
        val plate = prefs.getString("car_plate", null)
        return DeviceRole(isMaster = isMaster, carPlate = plate)
    }

    fun getLocalNickname(): String {
        return prefs.getString("device_nickname", "") ?: ""
    }

    fun saveLocalNickname(nickname: String?) {
        prefs.edit().putString("device_nickname", nickname ?: "").apply()
    }

    suspend fun saveRole(role: DeviceRole) {
        val oldRole = currentRole
        try {
            withContext(Dispatchers.IO) {
                prefs.edit().apply {
                    putBoolean("is_master", role.isMaster)
                    if (role.carPlate.isNullOrBlank()) {
                        remove("car_plate")
                    } else {
                        putString("car_plate", role.carPlate)
                    }
                }.apply()
            }
            _roleFlow.update { role }
        } catch (e: Exception) {
            // Log and swallow to prevent crashes on save
            Log.e("DeviceRoleStore", "Failed to save role", e)
        }

        // If we switched USER car plate, restart location tracking so GPS follows the new plate
        val oldPlate = oldRole.carPlate?.uppercase()?.trim()
        val newPlate = role.carPlate?.uppercase()?.trim()
        if (!role.isMaster && !newPlate.isNullOrBlank() && newPlate != oldPlate) {
            try {
                val stopIntent = Intent(appContext, LocationService::class.java).apply {
                    action = LocationService.ACTION_STOP
                }
                ContextCompat.startForegroundService(appContext, stopIntent)

                val startIntent = Intent(appContext, LocationService::class.java).apply {
                    action = LocationService.ACTION_START
                }
                ContextCompat.startForegroundService(appContext, startIntent)
            } catch (e: Exception) {
                Log.e("DeviceRoleStore", "Failed to restart LocationService after plate change", e)
            }
        }
    }

    /**
     * One-shot sync: pull carPlate from Firebase /devices/{deviceId}/carPlate for THIS device.
     *
     * - If this device is currently master, we ignore remote carPlate to avoid demoting masters.
     * - If user and remote carPlate is non-blank and different, we update local role to use it.
     * - On error or missing value we do nothing and keep local state.
     */
    suspend fun syncFromFirebase(deviceId: String) {
        try {
            val snap = withContext(Dispatchers.IO) {
                FirebaseDatabase.getInstance()
                    .getReference("devices")
                    .child(deviceId)
                    .child("carPlate")
                    .get()
                    .await()
            }
            val remotePlate = snap.getValue(String::class.java)?.trim()?.uppercase()
            if (!remotePlate.isNullOrBlank()) {
                val local = currentRole
                // Update local carPlate for both master and user without changing isMaster
                if (remotePlate != local.carPlate?.uppercase()) {
                    val updated = DeviceRole(isMaster = local.isMaster, carPlate = remotePlate)
                    saveRole(updated)
                }
            }
        } catch (e: Exception) {
            Log.w("DeviceRoleStore", "syncFromFirebase failed", e)
        }
    }
}
