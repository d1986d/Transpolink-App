package com.transpolink.logs.auth

import android.content.Context
import android.content.Intent

class AuthRepository(private val context: Context) {

    fun signInIntent() = Intent()

    suspend fun handleSignInResult(data: Intent?): Boolean {
        AuthState.update("guest", null, null, null)
        return true
    }

    suspend fun refreshIdToken(): String? {
        return null
    }

    fun signOut() {
        AuthState.clear()
    }
}
