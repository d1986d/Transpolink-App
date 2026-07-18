package com.transpolink.logs.auth

import android.content.Context
import android.content.Intent

/**
 * Minimal auth helper for Google Sign-In → Firebase Auth → ID token retrieval.
 */
class AuthManager(private val context: Context) {

    fun getSignInIntent(): Intent = Intent()

    fun signOut() {
    }

    val currentUser get() = null

    suspend fun firebaseAuthWithGoogle(account: Any): String? {
        return null
    }

    suspend fun getIdToken(forceRefresh: Boolean = false): String? {
        return null
    }
}
