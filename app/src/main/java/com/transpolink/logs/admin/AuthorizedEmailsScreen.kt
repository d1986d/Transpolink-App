@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.transpolink.logs.admin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.transpolink.logs.R
import androidx.compose.ui.platform.LocalContext
import com.transpolink.logs.auth.AuthRepository
import com.google.firebase.auth.ktx.auth
import com.google.firebase.firestore.ktx.firestore
import com.google.firebase.ktx.Firebase
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

private const val DEFAULT_ALLOWED_EMAIL = "daniel@transpolink.net"

@Composable
fun AuthorizedEmailsScreen(navController: NavHostController) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("auth_emails", android.content.Context.MODE_PRIVATE) }

    fun load(): MutableList<String> {
        val raw = prefs.getString("allowed_emails", "") ?: ""
        val cached = raw.split(',').mapNotNull { it.trim().lowercase().ifBlank { null } }
        val merged = (cached + DEFAULT_ALLOWED_EMAIL).distinct().sorted()
        return merged.toMutableList()
    }
    fun save(list: List<String>) {
        val merged = (list + DEFAULT_ALLOWED_EMAIL).map { it.lowercase() }.distinct().sorted()
        prefs.edit().putString("allowed_emails", merged.joinToString(",")).apply()
    }

    var emails by remember { mutableStateOf(load()) }
    var newEmail by remember { mutableStateOf("") }
    val authRepo = remember { AuthRepository(context) }
    var pendingDelete by remember { mutableStateOf<String?>(null) }

    val db = remember { Firebase.firestore }
    var isSaving by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        isSaving = true
        try {
            val snap = db.collection("config").document("authorized_emails").get().await()
            val raw = snap.get("allowed") as? List<*>
            val list = raw?.mapNotNull { it?.toString()?.trim()?.lowercase()?.ifBlank { null } } ?: emptyList()
            val merged = (list + DEFAULT_ALLOWED_EMAIL).distinct().sorted()
            emails = merged.toMutableList()
            save(merged)
            loadError = null
        } catch (e: Exception) {
            loadError = "Failed to load from cloud; using local cache"
        } finally {
            isSaving = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Authorized Emails") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(id = R.string.back))
                    }
                }
            )
        }
    ) { inner ->
        Column(
            modifier = Modifier
                .padding(inner)
                .padding(16.dp)
                .fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = newEmail,
                onValueChange = { newEmail = it },
                label = { Text("Add Google email") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Button(onClick = {
                val clean = newEmail.trim().lowercase()
                if (clean.isNotEmpty() && !emails.contains(clean)) {
                    val updated = (emails + clean + DEFAULT_ALLOWED_EMAIL).map { it.lowercase() }.distinct().sorted()
                    emails = updated.toMutableList()
                    save(updated)
                    newEmail = ""
                    isSaving = true
                    scope.launch {
                        try {
                            db.collection("config").document("authorized_emails")
                                .set(mapOf("allowed" to updated))
                                .await()
                            loadError = null
                        } catch (_: Exception) {
                            loadError = "Failed to save to cloud; kept locally"
                        } finally {
                            isSaving = false
                        }
                    }
                }
            }, modifier = Modifier.fillMaxWidth(), enabled = !isSaving) {
                Text(if (isSaving) "Saving..." else "Add")
            }

            if (emails.isEmpty()) {
                Text("No authorized emails", style = MaterialTheme.typography.bodyMedium)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxSize()) {
                    items(emails) { email ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(email, modifier = Modifier.weight(1f))
                                IconButton(onClick = {
                                    pendingDelete = email
                                }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Remove")
                                }
                            }
                        }
                    }
                }
            }
        }

        pendingDelete?.let { emailToRemove ->
            AlertDialog(
                onDismissRequest = { pendingDelete = null },
                confirmButton = {
                    TextButton(onClick = {
                        val updated = emails.filter { it != emailToRemove } + DEFAULT_ALLOWED_EMAIL
                        val unique = updated.map { it.lowercase() }.distinct().sorted()
                        emails = unique.toMutableList()
                        save(unique)
                        scope.launch {
                            try {
                                db.collection("config").document("authorized_emails")
                                    .set(mapOf("allowed" to unique))
                                    .await()
                                loadError = null
                            } catch (_: Exception) {
                                loadError = "Failed to save to cloud; kept locally"
                            }
                        }
                        val currentEmail = Firebase.auth.currentUser?.email?.trim()?.lowercase()
                        if (currentEmail == emailToRemove.trim().lowercase()) {
                            authRepo.signOut()
                            navController.navigate(com.transpolink.logs.Screen.Login.route) {
                                popUpTo(0) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                        pendingDelete = null
                    }) { Text("Remove") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
                },
                title = { Text("Remove email?") },
                text = { Text("Are you sure you want to remove $emailToRemove? This will revoke access immediately.") }
            )
        }

        if (loadError != null) {
            Text(loadError!!, color = MaterialTheme.colorScheme.error)
        }
    }
}
