package com.transpolink.logs.notifications

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.transpolink.logs.R
import com.transpolink.logs.admin.DeviceRoleStore
import com.transpolink.logs.auth.AuthState
import com.transpolink.logs.util.DeviceIdProvider
import androidx.navigation.NavController
import com.google.firebase.database.FirebaseDatabase
import com.transpolink.logs.API_TOKEN
import com.transpolink.logs.API_URL
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await

@Composable
fun NotificationsScreen(navController: NavController, vm: NotificationsViewModel = viewModel()) {
    val context = LocalContext.current
    val deviceId = remember { DeviceIdProvider.getDeviceId(context.applicationContext) }
    val localNickname = remember(deviceId) {
        val authEmail = AuthState.email.value.orEmpty()
        val authName = AuthState.displayName.value.orEmpty()
        when {
            authName.isNotBlank() -> authName
            authEmail.isNotBlank() -> authEmail
            else -> DeviceRoleStore(context.applicationContext).getLocalNickname()
        }
    }
    var nicknameByDeviceId by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val actorName = remember(localNickname, nicknameByDeviceId, deviceId) {
        val remoteNickname = nicknameByDeviceId[deviceId].orEmpty()
        when {
            localNickname.isNotBlank() -> localNickname
            remoteNickname.isNotBlank() -> remoteNickname
            else -> "Driver"
        }
    }
    val notifications by vm.notifications.collectAsState()
    val confirmingId by vm.confirmingId.collectAsState()
    var deleteTarget by remember { mutableStateOf<NotificationItem?>(null) }
    // Gate access by persisted toggle to avoid mismatched ViewModel instances
    val prefs = remember { context.getSharedPreferences("booking_notif", Context.MODE_PRIVATE) }
    val newEnabled = remember { mutableStateOf(prefs.getBoolean("booking_notifications_enabled", false)) }

    if (!newEnabled.value) {
        LaunchedEffect(Unit) { navController.popBackStack() }
        return
    }

    LaunchedEffect(Unit) {
        if (newEnabled.value) {
            vm.pullPending(API_URL, API_TOKEN)
        }
    }

    LaunchedEffect(newEnabled.value) {
        while (newEnabled.value) {
            vm.pullPending(API_URL, API_TOKEN)
            delay(5_000)
        }
    }

    LaunchedEffect(Unit) {
        // Resolve remote device ids (ackBy/confirmedBy) to nicknames for UI labels.
        nicknameByDeviceId = runCatching {
            val snap = FirebaseDatabase.getInstance().getReference("devices").get().await()
            snap.children.mapNotNull { child ->
                val id = child.key?.trim().orEmpty()
                val remoteNickname = child.child("nickname").getValue(String::class.java)?.trim().orEmpty()
                if (id.isBlank() || remoteNickname.isBlank()) null else id to remoteNickname
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = { navController.popBackStack() }) {
                Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(id = R.string.back))
            }
            Text(stringResource(id = R.string.notifications_title), style = MaterialTheme.typography.titleLarge)
        }

        if (notifications.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(id = R.string.notifications_empty))
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(notifications, key = { it.id }) { n ->
                    NotificationCard(
                        notification = n,
                        isConfirming = confirmingId == n.id,
                        currentDeviceId = deviceId,
                        currentNickname = actorName,
                        nicknameByDeviceId = nicknameByDeviceId,
                        onDelete = { deleteTarget = n },
                        onAcknowledge = {
                            vm.acknowledge(n.id, actorName)
                            vm.sendAckToBackend(apiUrl = API_URL, secret = API_TOKEN, n, actorName, deviceId)
                        },
                        onConfirm = {
                            vm.confirm(n, actorName) {
                                vm.sendConfirmToBackend(apiUrl = API_URL, secret = API_TOKEN, n, actorName)
                            }
                        }
                    )
                }
            }
        }

        if (deleteTarget != null) {
            AlertDialog(
                onDismissRequest = { deleteTarget = null },
                title = { Text("Delete notification") },
                text = { Text("Are you sure you want to delete this notification?") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val target = deleteTarget
                            if (target != null) vm.delete(target.id)
                            deleteTarget = null
                        }
                    ) { Text("Delete") }
                },
                dismissButton = {
                    TextButton(onClick = { deleteTarget = null }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

@Composable
private fun NotificationCard(
    notification: NotificationItem,
    isConfirming: Boolean,
    currentDeviceId: String,
    currentNickname: String,
    nicknameByDeviceId: Map<String, String>,
    onDelete: () -> Unit,
    onAcknowledge: () -> Unit,
    onConfirm: () -> Unit
) {
    val ackLabel = friendlyLabel(notification.ackBy, currentDeviceId, currentNickname, nicknameByDeviceId)
    val confirmedLabel = friendlyLabel(notification.confirmedBy, currentDeviceId, currentNickname, nicknameByDeviceId)

    val (bg, label) = when (notification.state) {
        NotificationState.NEW -> Color(0xFFFFCDD2) to stringResource(id = R.string.notifications_badge_new)
        NotificationState.ACKED -> Color(0xFFFFF59D) to stringResource(id = R.string.notifications_badge_acked, ackLabel)
        NotificationState.CONFIRMED -> Color(0xFFB2FFB2) to stringResource(id = R.string.notifications_badge_confirmed, confirmedLabel)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = "Delete notification",
                    tint = Color(0xFF666666)
                )
            }
            Text(text = label, fontWeight = FontWeight.Bold)
        }
        Text(text = notification.title, style = MaterialTheme.typography.titleMedium)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (notification.state == NotificationState.NEW) {
                Button(onClick = onAcknowledge, enabled = !isConfirming) { Text(stringResource(id = R.string.notifications_acknowledge)) }
            }
            if (notification.state == NotificationState.ACKED) {
                if (isConfirming) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
                }
                Button(onClick = onConfirm, enabled = !isConfirming) { Text(stringResource(id = R.string.notifications_confirm)) }
            }
        }
    }
}

private fun friendlyLabel(
    raw: String?,
    currentDeviceId: String,
    currentNickname: String,
    nicknameByDeviceId: Map<String, String>
): String {
    val value = raw?.trim().orEmpty()
    if (value.isBlank()) return currentNickname
    if (value == currentDeviceId) return currentNickname
    nicknameByDeviceId[value]?.takeIf { it.isNotBlank() }?.let { return it }
    if ("@" in value) return value // likely email
    // If backend already stores nickname text (not device id), show it directly.
    if (!looksLikeOpaqueDeviceId(value)) return value
    // Avoid exposing raw device identifiers in the UI when nickname lookup fails.
    return "Driver"
}

private fun looksLikeOpaqueDeviceId(value: String): Boolean {
    val hasSeparator = value.contains('-') || value.contains('_')
    val hasDigits = value.any { it.isDigit() }
    return value.length >= 12 && hasSeparator && hasDigits
}

