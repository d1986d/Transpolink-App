package com.transpolink.logs.auth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Simple holder for auth state we can observe from screens. */
object AuthState {
    private val _uid = MutableStateFlow<String?>(null)
    val uid: StateFlow<String?> = _uid

    private val _idToken = MutableStateFlow<String?>(null)
    val idToken: StateFlow<String?> = _idToken

    private val _email = MutableStateFlow<String?>(null)
    val email: StateFlow<String?> = _email

    private val _displayName = MutableStateFlow<String?>(null)
    val displayName: StateFlow<String?> = _displayName

    fun update(uid: String?, token: String?, email: String?, displayName: String?) {
        _uid.value = uid
        _idToken.value = token
        _email.value = email
        _displayName.value = displayName
    }

    fun clear() {
        update(null, null, null, null)
    }
}

