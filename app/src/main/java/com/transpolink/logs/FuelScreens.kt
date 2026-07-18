@file:OptIn(ExperimentalMaterial3Api::class)

package com.transpolink.logs

import android.net.Uri
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
fun FuelScreen(
    showHeader: Boolean = true,
    refreshKey: Int,
    visible: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var date by remember { mutableStateOf("") }
    var carPlate by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf("MOP") }
    var amount by remember { mutableStateOf("") }
    var liters by remember { mutableStateOf("") }

    var carOptions by remember { mutableStateOf<List<String>>(emptyList()) }
    val currencyOptions = listOf("MOP", "HKD", "RMB")
    var expandedCar by remember { mutableStateOf(false) }
    var expandedCurrency by remember { mutableStateOf(false) }

    var lastSavedFuel by remember { mutableStateOf<FuelEntry?>(null) }

    var isLoading by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }

    var confirmFuel by remember { mutableStateOf<FuelEntry?>(null) }

    var receiptBase64 by remember { mutableStateOf<String?>(null) }
    var receiptName by remember { mutableStateOf<String?>(null) }
    var receiptMimeType by remember { mutableStateOf<String?>(null) }

    val scrollState = rememberScrollState()

    val receiptPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes != null) {
                    receiptBase64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                    receiptMimeType = context.contentResolver.getType(uri) ?: "image/jpeg"

                    val safeDate = date.ifBlank { "unknownDate" }
                        .replace(":", "-")
                        .replace("/", "-")
                        .replace(" ", "_")

                    val safeCar = carPlate.ifBlank { "unknownCar" }
                        .replace(" ", "_")

                    receiptName = "fuel_${safeDate}_${safeCar}.jpg"
                }
            } catch (_: Exception) {
                receiptBase64 = null
                receiptMimeType = null
                receiptName = null
                Toast.makeText(context, "Error reading receipt image", Toast.LENGTH_SHORT).show()
            }
        } else {
            receiptBase64 = null
            receiptMimeType = null
            receiptName = null
        }
    }

    LaunchedEffect(refreshKey) {
        isLoading = true
        val opts = fetchOptionsFromSheet()
        if (opts != null) {
            carOptions = opts.carPlates
        }
        val lastFuel = fetchLastFuelFromSheet()
        lastSavedFuel = lastFuel
        isLoading = false
    }

    if (!visible) {
        Box(modifier = Modifier.size(0.dp))
        return
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(24.dp)
            ) {
                if (showHeader) {
                    Image(
                        painter = painterResource(id = R.drawable.transpolink_logo),
                        contentDescription = "TranspoLink Logo",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(100.dp)
                            .padding(bottom = 12.dp),
                        contentScale = ContentScale.Fit
                    )

                    Text(stringResource(id = R.string.fuel_title), style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(16.dp))
                }

                DatePickerTextField(
                    label = stringResource(id = R.string.fuel_field_date),
                    dateText = date,
                    onDateChange = { if (!isSaving) date = it },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))

                ExposedDropdownMenuBox(
                    expanded = expandedCar,
                    onExpandedChange = { if (!isSaving) expandedCar = !expandedCar }
                ) {
                    OutlinedTextField(
                        value = carPlate,
                        onValueChange = { if (!isSaving) carPlate = it },
                        label = { Text(stringResource(id = R.string.fuel_field_car_plate)) },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth(),
                        enabled = !isSaving,
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedCar) }
                    )
                    ExposedDropdownMenu(
                        expanded = expandedCar,
                        onDismissRequest = { expandedCar = false }
                    ) {
                        carOptions.forEach { plate ->
                            DropdownMenuItem(
                                text = { Text(plate) },
                                onClick = {
                                    carPlate = plate
                                    expandedCar = false
                                }
                            )
                        }
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = expandedCurrency,
                    onExpandedChange = { if (!isSaving) expandedCurrency = !expandedCurrency }
                ) {
                    OutlinedTextField(
                        value = currency,
                        onValueChange = { },
                        label = { Text(stringResource(id = R.string.fuel_field_currency)) },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth(),
                        readOnly = true,
                        enabled = !isSaving,
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedCurrency) },
                        colors = ExposedDropdownMenuDefaults.textFieldColors()
                    )
                    ExposedDropdownMenu(
                        expanded = expandedCurrency,
                        onDismissRequest = { expandedCurrency = false }
                    ) {
                        currencyOptions.forEach { curr ->
                            DropdownMenuItem(
                                text = { Text(curr) },
                                onClick = {
                                    currency = curr
                                    expandedCurrency = false
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = amount,
                    onValueChange = { if (!isSaving) amount = it },
                    label = { Text(stringResource(id = R.string.fuel_field_amount)) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isSaving
                )

                OutlinedTextField(
                    value = liters,
                    onValueChange = { if (!isSaving) liters = it },
                    label = { Text(stringResource(id = R.string.fuel_field_litres_optional)) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isSaving
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { receiptPickerLauncher.launch("image/*") },
                        enabled = !isSaving
                    ) {
                        Text(stringResource(id = R.string.fuel_button_select_photo))
                    }
                    if (receiptBase64 != null) {
                        Text(
                            stringResource(id = R.string.fuel_receipt_selected),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Text(
                            stringResource(id = R.string.fuel_receipt_none),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                Button(
                    onClick = {
                        if (!isSaving && date.isNotBlank() && carPlate.isNotBlank() && amount.isNotBlank()) {
                            val entry = FuelEntry(date, carPlate, currency, amount, liters)

                            isSaving = true
                            scope.launch {
                                val json = JSONObject().apply {
                                    put("token", API_TOKEN)
                                    put("type", "fuel")
                                    put("date", entry.date)
                                    put("carPlate", entry.carPlate)
                                    put("currency", entry.currency)
                                    put("amount", entry.amount)
                                    put("liters", entry.liters)

                                    if (receiptBase64 != null && receiptName != null) {
                                        put("receiptImageBase64", receiptBase64)
                                        put("receiptImageName", receiptName)
                                        put(
                                            "receiptImageMimeType",
                                            receiptMimeType ?: "image/jpeg"
                                        )
                                    }
                                }
                                val (ok, msg) = sendToGoogleSheet(json)
                                if (ok) {
                                    val latest = fetchLastFuelFromSheet()
                                    if (latest != null) {
                                        lastSavedFuel = latest
                                        confirmFuel = latest
                                    } else {
                                        confirmFuel = entry
                                    }
                                } else {
                                    Toast.makeText(
                                        context,
                                        "Error saving fuel log: $msg",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                                isSaving = false

                                date = ""
                                carPlate = ""
                                amount = ""
                                liters = ""
                                receiptBase64 = null
                                receiptName = null
                                receiptMimeType = null
                            }
                        }
                    },
                    enabled = !isSaving
                ) {
                    Text(stringResource(id = R.string.fuel_button_save))
                }

                Spacer(Modifier.height(24.dp))
                Text(stringResource(id = R.string.fuel_last_log_label), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))

                if (isLoading) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator()
                    }
                } else {
                    if (lastSavedFuel != null) {
                        FuelListItem(lastSavedFuel!!)
                    } else {
                        Text(stringResource(id = R.string.fuel_no_logs))
                    }
                }
            }

            if (confirmFuel != null) {
                AlertDialog(
                    onDismissRequest = { confirmFuel = null },
                    confirmButton = {
                        TextButton(onClick = { confirmFuel = null }) {
                            Text(stringResource(id = R.string.back))
                        }
                    },
                    title = { Text(stringResource(id = R.string.fuel_dialog_saved_title)) },
                    text = {
                        val f = confirmFuel!!
                        Column {
                            Text(stringResource(id = R.string.fuel_confirm_date, f.date))
                            Text(stringResource(id = R.string.fuel_confirm_car, f.carPlate))
                            Text(stringResource(id = R.string.fuel_confirm_amount, f.amount, f.currency))
                            if (f.liters.isNotBlank())
                                Text(stringResource(id = R.string.fuel_confirm_litres, f.liters))
                        }
                    }
                )
            }

            if (isSaving) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
        }
    }
}

@Composable
fun FuelListItem(entry: FuelEntry) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            stringResource(id = R.string.fuel_list_header, entry.date, entry.carPlate),
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            stringResource(id = R.string.fuel_list_amount, entry.amount, entry.currency),
            style = MaterialTheme.typography.bodySmall
        )
        if (entry.liters.isNotBlank()) {
            Text(
                stringResource(id = R.string.fuel_list_litres, entry.liters),
                style = MaterialTheme.typography.bodySmall
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}
