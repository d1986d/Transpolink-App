package com.transpolink.logs.auth

import android.content.Context
import com.transpolink.logs.admin.AdminSession

object AppLoginManager {
    const val MIN_APP_PASSWORD_LENGTH: Int = 6

    private const val PREFS = "transpolink_prefs"
    private const val KEY_APP_PASSWORD = "app_login_password"
    private const val KEY_APP_UNLOCKED = "app_login_unlocked"

    fun hasCustomAppPassword(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return !prefs.getString(KEY_APP_PASSWORD, null).isNullOrBlank()
    }

    fun getAppPassword(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getString(KEY_APP_PASSWORD, null)?.trim().orEmpty().ifBlank {
            AdminSession.MASTER_PASSWORD
        }
    }

    fun setAppPassword(context: Context, newPassword: String): Boolean {
        val normalized = newPassword.trim()
        if (normalized.length < MIN_APP_PASSWORD_LENGTH) return false
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_APP_PASSWORD, normalized).apply()
        return true
    }

    fun verifyForAppLogin(context: Context, inputPassword: String): Boolean {
        val typed = inputPassword.trim()
        if (typed.isBlank()) return false
        return typed == getAppPassword(context) || typed == AdminSession.MASTER_PASSWORD
    }

    fun isUnlocked(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_APP_UNLOCKED, false)
    }

    fun setUnlocked(context: Context, unlocked: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_APP_UNLOCKED, unlocked).apply()
    }
}

