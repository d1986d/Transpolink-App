package com.transpolink.logs.notifications

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class NotificationState { NEW, ACKED, CONFIRMED }

data class NotificationItem(
    val id: String,
    val title: String,
    val state: NotificationState = NotificationState.NEW,
    val ackBy: String? = null,
    val confirmedBy: String? = null,
    val eventId: String? = null,
    val calendarId: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

object NotificationRepository {
    private const val PREFS_NAME = "transpolink_notifications"
    private const val KEY_STORED = "stored"

    private lateinit var prefs: SharedPreferences
    private var appContext: Context? = null
    private val _notifications = MutableStateFlow<List<NotificationItem>>(emptyList())
    val notifications: StateFlow<List<NotificationItem>> = _notifications.asStateFlow()

    val newCount: Flow<Int> = _notifications.map { list -> list.count { it.state == NotificationState.NEW } }

    fun initialize(context: Context) {
        if (this::prefs.isInitialized) return
        appContext = context.applicationContext
        prefs = appContext!!.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val restored = loadFromPrefs()
        if (restored.isNotEmpty()) {
            _notifications.value = restored
        }
    }

    fun addFromFcm(title: String, details: String, id: String? = null, calendarId: String? = null, eventId: String? = null) {
        val safeId = id ?: UUID.randomUUID().toString()
        val current = _notifications.value
        val updated = if (current.any { it.id == safeId }) {
            current
        } else {
            listOf(
                NotificationItem(
                    id = safeId,
                    title = title,
                    state = NotificationState.NEW,
                    eventId = eventId,
                    calendarId = calendarId
                )
            ) + current
        }
        _notifications.value = updated
        saveToPrefs(updated)
        playSound()
    }

    fun acknowledge(id: String, by: String) {
        val updated = _notifications.value.map {
            if (it.id == id && it.state == NotificationState.NEW) it.copy(state = NotificationState.ACKED, ackBy = by) else it
        }
        _notifications.value = updated
        saveToPrefs(updated)
    }

    fun confirm(id: String, by: String) {
        val updated = _notifications.value.map {
            if (it.id == id) it.copy(state = NotificationState.CONFIRMED, confirmedBy = by) else it
        }
        val pruned = pruneOldConfirmed(updated)
        _notifications.value = pruned
        saveToPrefs(pruned)
    }

    fun clearAll() {
        _notifications.value = emptyList()
        saveToPrefs(emptyList())
    }

    fun delete(id: String) {
        val updated = _notifications.value.filterNot { it.id == id }
        _notifications.value = updated
        saveToPrefs(updated)
    }

    fun mergeRemote(remote: List<NotificationItem>) {
        val current = _notifications.value.associateBy { it.id }.toMutableMap()
        remote.forEach { incoming ->
            val existing = current[incoming.id]
            if (existing == null || incoming.createdAt >= (existing.createdAt)) {
                current[incoming.id] = existing?.let {
                    // keep latest state precedence by order NEW < ACKED < CONFIRMED
                    val bestState = when {
                        incoming.state == NotificationState.CONFIRMED || existing.state == NotificationState.CONFIRMED -> NotificationState.CONFIRMED
                        incoming.state == NotificationState.ACKED || existing.state == NotificationState.ACKED -> NotificationState.ACKED
                        else -> NotificationState.NEW
                    }
                    it.copy(
                        state = bestState,
                        ackBy = incoming.ackBy ?: it.ackBy,
                        confirmedBy = incoming.confirmedBy ?: it.confirmedBy,
                        eventId = incoming.eventId ?: it.eventId,
                        calendarId = incoming.calendarId ?: it.calendarId,
                        createdAt = maxOf(it.createdAt, incoming.createdAt)
                    )
                } ?: incoming
            }
        }
        val merged = current.values.sortedByDescending { it.createdAt }
        val pruned = pruneOldConfirmed(merged)
        _notifications.value = pruned
        saveToPrefs(pruned)
    }

    private fun saveToPrefs(list: List<NotificationItem>) {
        if (!this::prefs.isInitialized) return
        val arr = JSONArray()
        list.forEach { item ->
            val obj = JSONObject()
            obj.put("id", item.id)
            obj.put("title", item.title)
            obj.put("state", item.state.name)
            obj.put("ackBy", item.ackBy)
            obj.put("confirmedBy", item.confirmedBy)
            obj.put("eventId", item.eventId)
            obj.put("calendarId", item.calendarId)
            obj.put("createdAt", item.createdAt)
            arr.put(obj)
        }
        prefs.edit().putString(KEY_STORED, arr.toString()).apply()
    }

    private fun loadFromPrefs(): List<NotificationItem> {
        if (!this::prefs.isInitialized) return emptyList()
        val raw = prefs.getString(KEY_STORED, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val state = runCatching { NotificationState.valueOf(obj.optString("state")) }.getOrDefault(NotificationState.NEW)
                    val ackBy = obj.optString("ackBy", "").takeIf { it.isNotBlank() }
                    val confirmedBy = obj.optString("confirmedBy", "").takeIf { it.isNotBlank() }
                    val eventId = obj.optString("eventId", "").takeIf { it.isNotBlank() }
                    val calendarId = obj.optString("calendarId", "").takeIf { it.isNotBlank() }
                    add(
                        NotificationItem(
                            id = obj.optString("id"),
                            title = obj.optString("title"),
                            state = state,
                            ackBy = ackBy,
                            confirmedBy = confirmedBy,
                            eventId = eventId,
                            calendarId = calendarId,
                            createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                }
            }
        }.getOrDefault(emptyList()).let { pruneOldConfirmed(it) }
    }

    private fun playSound() {
        val ctx = appContext ?: return
        runCatching {
            val uri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
            val ringtone = android.media.RingtoneManager.getRingtone(ctx, uri)
            ringtone.play()
        }
    }

    private fun pruneOldConfirmed(list: List<NotificationItem>): List<NotificationItem> {
        val cutoff = System.currentTimeMillis() - 15 * 60 * 1000 // 15 minutes
        return list.filterNot { it.state == NotificationState.CONFIRMED && it.createdAt < cutoff }
    }
}
