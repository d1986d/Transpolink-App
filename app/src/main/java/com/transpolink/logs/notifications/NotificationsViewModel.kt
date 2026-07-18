package com.transpolink.logs.notifications

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.transpolink.logs.addNotificationAckAppLogApi
import com.transpolink.logs.apiCalendarConfirm
import com.transpolink.logs.ackNotificationApi
import com.transpolink.logs.confirmNotificationApi
import com.transpolink.logs.listNotificationsApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NotificationsViewModel : ViewModel() {
    val notifications: StateFlow<List<NotificationItem>> = NotificationRepository.notifications
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val newCount: StateFlow<Int> = NotificationRepository.newCount
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    private val _notificationsEnabled = MutableStateFlow(false)
    val notificationsEnabled: StateFlow<Boolean> = _notificationsEnabled

    private val _confirmingId = MutableStateFlow<String?>(null)
    val confirmingId: StateFlow<String?> = _confirmingId

    fun handleFcmPayload(title: String, details: String, id: String? = null, calendarId: String? = null, eventId: String? = null) {
        NotificationRepository.addFromFcm(title = title, details = details, id = id, calendarId = calendarId, eventId = eventId)
    }

    fun acknowledge(id: String, by: String) {
        NotificationRepository.acknowledge(id, by)
    }

    fun delete(id: String) {
        NotificationRepository.delete(id)
    }

    fun confirm(notification: NotificationItem, by: String, onDone: (() -> Unit)? = null) {
        viewModelScope.launch {
            _confirmingId.value = notification.id
            try {
                val eventId = notification.eventId
                if (!eventId.isNullOrBlank()) {
                    apiCalendarConfirm(eventId, notification.calendarId)
                }
            } catch (_: Exception) {
                // ignore API errors and still mark locally
            } finally {
                NotificationRepository.confirm(notification.id, by)
                _confirmingId.value = null
                onDone?.invoke()
            }
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        _notificationsEnabled.value = enabled
    }

    suspend fun pullPending(apiUrl: String, secret: String) {
        withContext(Dispatchers.IO) {
            try {
                val (ok, body) = listNotificationsApi(apiUrl, secret)
                if (!ok) return@withContext
                val arr = org.json.JSONArray(body)
                val incoming = mutableListOf<NotificationItem>()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val ackBy = obj.optString("ackBy", "").takeIf { it.isNotBlank() }
                    val confirmedBy = obj.optString("confirmedBy", "").takeIf { it.isNotBlank() }
                    val eventId = obj.optString("eventId", "").takeIf { it.isNotBlank() }
                    val calendarId = obj.optString("calendarId", "").takeIf { it.isNotBlank() }
                    incoming.add(
                        NotificationItem(
                            id = eventId ?: obj.optString("id"),
                            title = obj.optString("title"),
                            state = runCatching { NotificationState.valueOf(obj.optString("state", "NEW")) }.getOrDefault(NotificationState.NEW),
                            ackBy = ackBy,
                            confirmedBy = confirmedBy,
                            eventId = eventId,
                            calendarId = calendarId,
                            createdAt = obj.optLong("ts", System.currentTimeMillis())
                        )
                    )
                }
                NotificationRepository.mergeRemote(incoming)
            } catch (_: Exception) {
                // ignore
            }
        }
    }

    fun sendAckToBackend(apiUrl: String, secret: String, n: NotificationItem, by: String, deviceId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            ackNotificationApi(apiUrl, secret, n.eventId ?: n.id, n.calendarId, by, n.title)
            addNotificationAckAppLogApi(
                apiUrl = apiUrl,
                sharedSecret = secret,
                deviceName = by,
                deviceId = deviceId,
                message = n.title
            )
        }
    }

    fun sendConfirmToBackend(apiUrl: String, secret: String, n: NotificationItem, by: String) {
        viewModelScope.launch(Dispatchers.IO) {
            confirmNotificationApi(apiUrl, secret, n.eventId ?: n.id, n.calendarId, by, n.title)
        }
    }
}
