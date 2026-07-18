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
fun ExpensesScreen(
    showHeader: Boolean = true,
    refreshKey: Int,
    visible: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableStateOf(0) }

    var carOptions by remember { mutableStateOf<List<String>>(emptyList()) }

    var lastOffice by remember { mutableStateOf<OfficeExpenseEntry?>(null) }
    var lastMaint by remember { mutableStateOf<MaintExpenseEntry?>(null) }

    var isLoading by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }

    var confirmOffice by remember { mutableStateOf<OfficeExpenseEntry?>(null) }
    var confirmMaint by remember { mutableStateOf<MaintExpenseEntry?>(null) }

    val scrollState = rememberScrollState()

    LaunchedEffect(refreshKey) {
        isLoading = true
        try {
            val opts = fetchOptionsFromSheet()
            if (opts != null) {
                carOptions = opts.carPlates
            }
            lastOffice = fetchLastOfficeExpenseFromSheet()
            lastMaint = fetchLastMaintExpenseFromSheet()
        } finally {
            isLoading = false
        }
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
                    .padding(16.dp)
            ) {
                if (showHeader) {
                    Image(
                        painter = painterResource(id = R.drawable.transpolink_logo),
                        contentDescription = "TranspoLink Logo",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(80.dp)
                            .padding(bottom = 8.dp),
                        contentScale = ContentScale.Fit
                    )

                    Text(stringResource(id = R.string.expenses_title), style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(8.dp))
                }

                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { if (!isSaving) selectedTab = 0 },
                        text = { Text(stringResource(id = R.string.expenses_tab_office)) }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { if (!isSaving) selectedTab = 1 },
                        text = { Text(stringResource(id = R.string.expenses_tab_maintenance)) }
                    )
                }

                Spacer(Modifier.height(8.dp))

                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState)
                    ) {
                        if (selectedTab == 0) {
                            OfficeExpenseForm(
                                isSaving = isSaving,
                                lastOffice = lastOffice,
                                onSave = { entry, base64, name, mimeType ->
                                    isSaving = true
                                    scope.launch {
                                        val json = JSONObject().apply {
                                            put("token", API_TOKEN)
                                            put("type", "expenseOffice")
                                            put("date", entry.date)
                                            put("category", entry.category)
                                            put("desc", entry.description)
                                            put("currency", entry.currency)
                                            put("amount", entry.amount)
                                            put("notes", entry.notes)

                                            if (base64 != null && name != null) {
                                                put("receiptImageBase64", base64)
                                                put("receiptImageName", name)
                                                put(
                                                    "receiptImageMimeType",
                                                    mimeType ?: "image/jpeg"
                                                )
                                            }
                                        }
                                        val (ok, msg) = sendToGoogleSheet(json)
                                        if (ok) {
                                            val latest = fetchLastOfficeExpenseFromSheet()
                                            if (latest != null) {
                                                lastOffice = latest
                                                confirmOffice = latest
                                            } else {
                                                confirmOffice = entry.copy(mopAmount = "")
                                            }
                                        } else {
                                            Toast.makeText(
                                                context,
                                                "Error saving office expense: $msg",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                        isSaving = false
                                    }
                                }
                            )
                        } else {
                            MaintExpenseForm(
                                carOptions = carOptions,
                                isSaving = isSaving,
                                lastMaint = lastMaint,
                                onSave = { entry, base64, name, mimeType ->
                                    isSaving = true
                                    scope.launch {
                                        val json = JSONObject().apply {
                                            put("token", API_TOKEN)
                                            put("type", "expenseMaint")
                                            put("date", entry.date)
                                            put("carPlate", entry.carPlate)
                                            put("category", entry.category)
                                            put("currency", entry.currency)
                                            put("amount", entry.amount)
                                            put("notes", entry.notes)

                                            if (base64 != null && name != null) {
                                                put("receiptImageBase64", base64)
                                                put("receiptImageName", name)
                                                put(
                                                    "receiptImageMimeType",
                                                    mimeType ?: "image/jpeg"
                                                )
                                            }
                                        }
                                        val (ok, msg) = sendToGoogleSheet(json)
                                        if (ok) {
                                            val latest = fetchLastMaintExpenseFromSheet()
                                            if (latest != null) {
                                                lastMaint = latest
                                                confirmMaint = latest
                                            } else {
                                                confirmMaint = entry.copy(mopAmount = "")
                                            }
                                        } else {
                                            Toast.makeText(
                                                context,
                                                "Error saving maintenance expense: $msg",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                        isSaving = false
                                    }
                                }
                            )
                        }
                    }
                }

                if (confirmOffice != null) {
                    val e = confirmOffice!!
                    AlertDialog(
                        onDismissRequest = { confirmOffice = null },
                        confirmButton = {
                            TextButton(onClick = { confirmOffice = null }) {
                                Text(stringResource(id = R.string.back))
                            }
                        },
                        title = { Text(stringResource(id = R.string.expenses_office_saved_title)) },
                        text = {
                            Column {
                                Text(stringResource(id = R.string.expenses_office_confirm_date, e.date))
                                Text(stringResource(id = R.string.expenses_office_confirm_category, e.category))
                                Text(stringResource(id = R.string.expenses_office_confirm_amount, e.amount, e.currency))
                                if (e.mopAmount.isNotBlank())
                                    Text(stringResource(id = R.string.expenses_office_confirm_mop, e.mopAmount))
                            }
                        }
                    )
                }

                if (confirmMaint != null) {
                    val e = confirmMaint!!
                    AlertDialog(
                        onDismissRequest = { confirmMaint = null },
                        confirmButton = {
                            TextButton(onClick = { confirmMaint = null }) {
                                Text(stringResource(id = R.string.back))
                            }
                        },
                        title = { Text(stringResource(id = R.string.expenses_maint_saved_title)) },
                        text = {
                            Column {
                                Text(stringResource(id = R.string.expenses_maint_confirm_date, e.date))
                                Text(stringResource(id = R.string.expenses_maint_confirm_car, e.carPlate))
                                Text(stringResource(id = R.string.expenses_maint_confirm_category, e.category))
                                Text(stringResource(id = R.string.expenses_maint_confirm_amount, e.amount, e.currency))
                                if (e.mopAmount.isNotBlank())
                                    Text(stringResource(id = R.string.expenses_maint_confirm_mop, e.mopAmount))
                            }
                        }
                    )
                }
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
fun OfficeExpenseForm(
    isSaving: Boolean,
    lastOffice: OfficeExpenseEntry?,
    onSave: (OfficeExpenseEntry, String?, String?, String?) -> Unit
) {
    val context = LocalContext.current

    var date by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf("MOP") }
    var amount by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    val currencyOptions = listOf("MOP", "HKD", "RMB")
    var expandedCurrency by remember { mutableStateOf(false) }

    var receiptBase64 by remember { mutableStateOf<String?>(null) }
    var receiptName by remember { mutableStateOf<String?>(null) }
    var receiptMimeType by remember { mutableStateOf<String?>(null) }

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

                    val safeCat = category.ifBlank { "Office" }
                        .replace(" ", "_")

                    receiptName = "office_${safeDate}_${safeCat}.jpg"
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

    Text(stringResource(id = R.string.expenses_office_title), style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))

    DatePickerTextField(
        label = stringResource(id = R.string.expenses_field_date),
        dateText = date,
        onDateChange = { date = it },
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(8.dp))

    OutlinedTextField(
        value = category,
        onValueChange = { category = it },
        label = { Text(stringResource(id = R.string.expenses_office_field_category)) },
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(8.dp))

    OutlinedTextField(
        value = description,
        onValueChange = { description = it },
        label = { Text(stringResource(id = R.string.expenses_office_field_description)) },
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(8.dp))

    ExposedDropdownMenuBox(
        expanded = expandedCurrency,
        onExpandedChange = { expandedCurrency = !expandedCurrency }
    ) {
        OutlinedTextField(
            value = currency,
            onValueChange = { },
            label = { Text(stringResource(id = R.string.expenses_field_currency)) },
            modifier = Modifier
                .menuAnchor()
                .fillMaxWidth(),
            readOnly = true,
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

    Spacer(Modifier.height(8.dp))

    OutlinedTextField(
        value = amount,
        onValueChange = { amount = it },
        label = { Text(stringResource(id = R.string.expenses_field_amount)) },
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(8.dp))

    OutlinedTextField(
        value = notes,
        onValueChange = { notes = it },
        label = { Text(stringResource(id = R.string.expenses_field_notes)) },
        modifier = Modifier.fillMaxWidth()
    )

    Spacer(Modifier.height(12.dp))

    Text(stringResource(id = R.string.expenses_receipt_title), style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.height(4.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(onClick = { receiptPickerLauncher.launch("image/*") }) {
            Text(stringResource(id = R.string.expenses_button_select_photo))
        }
        if (receiptBase64 != null) {
            Text(
                stringResource(id = R.string.expenses_receipt_selected),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            Text(
                stringResource(id = R.string.expenses_receipt_none),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }

    Spacer(Modifier.height(12.dp))
    Button(
        onClick = {
            if (date.isNotBlank() && category.isNotBlank() && amount.isNotBlank()) {
                val entry = OfficeExpenseEntry(
                    date = date,
                    category = category,
                    description = description,
                    currency = currency,
                    amount = amount,
                    mopAmount = "",
                    notes = notes
                )
                onSave(entry, receiptBase64, receiptName, receiptMimeType)

                date = ""
                category = ""
                description = ""
                amount = ""
                notes = ""

                receiptBase64 = null
                receiptName = null
                receiptMimeType = null
            }
        },
        enabled = !isSaving
    ) {
        Text(stringResource(id = R.string.expenses_button_save_office))
    }

    if (lastOffice != null) {
        Spacer(Modifier.height(16.dp))
        Text(stringResource(id = R.string.expenses_office_last_label), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(id = R.string.expenses_office_last_line, lastOffice.date, lastOffice.category, lastOffice.amount, lastOffice.currency))
        if (lastOffice.mopAmount.isNotBlank())
            Text(stringResource(id = R.string.expenses_office_last_mop, lastOffice.mopAmount), style = MaterialTheme.typography.bodySmall)
        if (lastOffice.notes.isNotBlank())
            Text(stringResource(id = R.string.expenses_office_last_notes, lastOffice.notes), style = MaterialTheme.typography.bodySmall)
    }

    Spacer(Modifier.height(24.dp))
}

@Composable
fun MaintExpenseForm(
    carOptions: List<String>,
    isSaving: Boolean,
    lastMaint: MaintExpenseEntry?,
    onSave: (MaintExpenseEntry, String?, String?, String?) -> Unit
) {
    val context = LocalContext.current

    var date by remember { mutableStateOf("") }
    var carPlate by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf("MOP") }
    var amount by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    val currencyOptions = listOf("MOP", "HKD", "RMB")
    var expandedCurrency by remember { mutableStateOf(false) }
    var expandedCar by remember { mutableStateOf(false) }

    var receiptBase64 by remember { mutableStateOf<String?>(null) }
    var receiptName by remember { mutableStateOf<String?>(null) }
    var receiptMimeType by remember { mutableStateOf<String?>(null) }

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

                    receiptName = "maint_${safeDate}_${safeCar}.jpg"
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

    Text(stringResource(id = R.string.expenses_maint_title), style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))

    DatePickerTextField(
        label = stringResource(id = R.string.expenses_field_date),
        dateText = date,
        onDateChange = { date = it },
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(8.dp))

    ExposedDropdownMenuBox(
        expanded = expandedCar,
        onExpandedChange = { expandedCar = !expandedCar }
    ) {
        OutlinedTextField(
            value = carPlate,
            onValueChange = { carPlate = it },
            label = { Text(stringResource(id = R.string.expenses_maint_field_car)) },
            modifier = Modifier
                .menuAnchor()
                .fillMaxWidth(),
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

    Spacer(Modifier.height(8.dp))

    OutlinedTextField(
        value = category,
        onValueChange = { category = it },
        label = { Text(stringResource(id = R.string.expenses_maint_field_category)) },
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(8.dp))

    ExposedDropdownMenuBox(
        expanded = expandedCurrency,
        onExpandedChange = { expandedCurrency = !expandedCurrency }
    ) {
        OutlinedTextField(
            value = currency,
            onValueChange = { },
            label = { Text(stringResource(id = R.string.expenses_field_currency)) },
            modifier = Modifier
                .menuAnchor()
                .fillMaxWidth(),
            readOnly = true,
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

    Spacer(Modifier.height(8.dp))

    OutlinedTextField(
        value = amount,
        onValueChange = { amount = it },
        label = { Text(stringResource(id = R.string.expenses_field_amount)) },
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(8.dp))

    OutlinedTextField(
        value = notes,
        onValueChange = { notes = it },
        label = { Text(stringResource(id = R.string.expenses_field_notes)) },
        modifier = Modifier.fillMaxWidth()
    )

    Spacer(Modifier.height(12.dp))

    Text(stringResource(id = R.string.expenses_receipt_title), style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.height(4.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(onClick = { receiptPickerLauncher.launch("image/*") }) {
            Text(stringResource(id = R.string.expenses_button_select_photo))
        }
        if (receiptBase64 != null) {
            Text(
                stringResource(id = R.string.expenses_receipt_selected),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            Text(
                stringResource(id = R.string.expenses_receipt_none),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }

    Spacer(Modifier.height(12.dp))
    Button(
        onClick = {
            if (date.isNotBlank() && carPlate.isNotBlank() && amount.isNotBlank()) {
                val entry = MaintExpenseEntry(
                    date = date,
                    carPlate = carPlate,
                    category = category,
                    currency = currency,
                    amount = amount,
                    mopAmount = "",
                    notes = notes
                )
                onSave(entry, receiptBase64, receiptName, receiptMimeType)

                date = ""
                carPlate = ""
                category = ""
                amount = ""
                notes = ""

                receiptBase64 = null
                receiptName = null
                receiptMimeType = null
            }
        },
        enabled = !isSaving
    ) {
        Text(stringResource(id = R.string.expenses_button_save_maint))
    }

    if (lastMaint != null) {
        Spacer(Modifier.height(16.dp))
        Text(stringResource(id = R.string.expenses_maint_last_label), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(id = R.string.expenses_maint_last_line, lastMaint.date, lastMaint.carPlate, lastMaint.category, lastMaint.amount, lastMaint.currency))
        if (lastMaint.mopAmount.isNotBlank())
            Text(stringResource(id = R.string.expenses_maint_last_mop, lastMaint.mopAmount), style = MaterialTheme.typography.bodySmall)
        if (lastMaint.notes.isNotBlank())
            Text(stringResource(id = R.string.expenses_maint_last_notes, lastMaint.notes), style = MaterialTheme.typography.bodySmall)
    }

    Spacer(Modifier.height(24.dp))
}
