package com.transpolink.logs.fcm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.RingtoneManager
import android.util.Log
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.transpolink.logs.notifications.NotificationRepository
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

class AppFirebaseMessagingService : FirebaseMessagingService() {

    private val channelId = "booking_notifications"

    override fun onCreate() {
        super.onCreate()
        createChannelIfNeeded()
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d("FCM", "New FCM token: $token")
        // TODO: send this token + deviceId + nickname to backend when notifications are ON
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        Log.d("FCM", "Message from: ${message.from}, data=${message.data}")
        val data = message.data
        if (data.isNotEmpty()) {
            val type = data["type"]?.trim().orEmpty()
            val punctuality = data["punctuality"]?.trim()?.uppercase().orEmpty()
            val id = data["id"] ?: data["eventId"] ?: System.currentTimeMillis().toString()
            val title = data["title"] ?: data["summary"] ?: "New booking"
            val isDelayOrEarly = punctuality == "DELAYED" || punctuality == "EARLY ARRIVAL"
            val isManualTest = id.startsWith("manual_test_") || title.contains("TEST PUSH", ignoreCase = true)

            if (type != "flight_status_checkpoint" || (!isDelayOrEarly && !isManualTest)) {
                Log.d("FCM", "Ignoring non delay/early flight push. type=$type punctuality=$punctuality")
                return
            }

            val calendarId = data["calendarId"]
            val eventId = data["eventId"] ?: id
            NotificationRepository.addFromFcm(title = title, details = "", id = id, calendarId = calendarId, eventId = eventId)

            // Show a high-priority notification with sound even when screen is off
            showSystemNotification(title, "", id)
        }
    }

    private fun showSystemNotification(title: String, text: String, id: String) {
        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        val builder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setSound(soundUri)

        NotificationManagerCompat.from(this).notify(id.hashCode(), builder.build())
    }

    private fun createChannelIfNeeded() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val name = "Booking Notifications"
            val desc = "Alerts for new website bookings"
            val importance = NotificationManager.IMPORTANCE_HIGH
            val channel = NotificationChannel(channelId, name, importance).apply {
                description = desc
                setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), null)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        fun fetchToken(onToken: (String?) -> Unit) {
            FirebaseMessaging.getInstance().token
                .addOnSuccessListener { onToken(it) }
                .addOnFailureListener {
                    Log.e("FCM", "Failed to fetch FCM token", it)
                    onToken(null)
                }
        }
    }
}
