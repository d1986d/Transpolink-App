package com.transpolink.logs.auth

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.firebase.database.FirebaseDatabase
import com.transpolink.logs.MainActivity
import com.transpolink.logs.R
import com.transpolink.logs.util.DeviceIdProvider

@Composable
fun LoginScreen(
    onSignedIn: () -> Unit
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val hostActivity = context as? Activity
    val prefs = remember { appContext.getSharedPreferences("transpolink_prefs", Context.MODE_PRIVATE) }

    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var deviceNickname by remember { mutableStateOf("N/A") }
    var languageCode by remember { mutableStateOf(prefs.getString("app_language", "en") ?: "en") }
    val hasCustomAppPassword = remember { AppLoginManager.hasCustomAppPassword(appContext) }

    fun persistLanguageAndRestart(newCode: String) {
        prefs.edit().putString("app_language", newCode).apply()
        languageCode = newCode
        hostActivity?.let { act ->
            val restartIntent = Intent(act, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            act.startActivity(restartIntent)
            act.finish()
        }
    }

    LaunchedEffect(Unit) {
        val deviceId = DeviceIdProvider.getDeviceId(appContext)
        val ref = FirebaseDatabase.getInstance().getReference("devices").child(deviceId).child("nickname")
        ref.get().addOnSuccessListener { snap ->
            val nick = snap.getValue(String::class.java).orEmpty().trim()
            deviceNickname = if (nick.isBlank()) "N/A" else nick
        }.addOnFailureListener {
            deviceNickname = "N/A"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(id = R.string.login_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(8.dp))

        Text(
            text = stringResource(id = R.string.login_device_nickname, deviceNickname),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )

        if (!hasCustomAppPassword) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(id = R.string.login_master_password_hint),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )
        }

        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = password,
            onValueChange = {
                password = it
                error = null
            },
            label = { Text(stringResource(id = R.string.login_password_label)) },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        error?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 12.dp),
                textAlign = TextAlign.Center
            )
        }

        Spacer(Modifier.height(12.dp))

        Button(
            onClick = {
                val ok = AppLoginManager.verifyForAppLogin(appContext, password)
                if (ok) {
                    AppLoginManager.setUnlocked(appContext, true)
                    error = null
                    password = ""
                    onSignedIn()
                } else {
                    error = context.getString(R.string.login_error_invalid_password)
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = stringResource(id = R.string.login_button))
        }

        Spacer(Modifier.height(20.dp))

        Text(
            text = stringResource(id = R.string.admin_language_label),
            style = MaterialTheme.typography.titleMedium
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(id = R.string.admin_language_english))
            RadioButton(
                selected = languageCode == "en",
                onClick = { if (languageCode != "en") persistLanguageAndRestart("en") }
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(id = R.string.admin_language_chinese))
            RadioButton(
                selected = languageCode == "zh_TW",
                onClick = { if (languageCode != "zh_TW") persistLanguageAndRestart("zh_TW") }
            )
        }
    }
}
