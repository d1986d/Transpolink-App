@file:OptIn(ExperimentalMaterial3Api::class)

package com.transpolink.logs

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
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
import androidx.navigation.NavHostController
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale
import com.transpolink.logs.TimePickerWheelDialog
import com.transpolink.logs.parseTimeOrNull
import com.transpolink.logs.formatTime

private fun normalizeLogsSearchText(value: String): String {
    val trimmed = value.trim()
    val sb = StringBuilder(trimmed.length)
    for (ch in trimmed) {
        if (ch.isLetterOrDigit()) sb.append(ch.lowercaseChar())
    }
    return sb.toString()
}

@Composable
fun LogsScreen(navController: NavHostController, isMaster: Boolean) {
    val context = LocalContext.current

    // Localized inner tabs
    val innerTabs = listOf(
        stringResource(id = R.string.logs_tab_logs),
        stringResource(id = R.string.logs_tab_fuel),
        stringResource(id = R.string.logs_tab_expenses),
        stringResource(id = R.string.logs_tab_view_all)
    )
    val adminTabIndex = 3 // View All is admin-only

    var selectedInnerTab by remember { mutableStateOf(0) }

    var logsRefreshKey by remember { mutableStateOf(0) }
    var fuelRefreshKey by remember { mutableStateOf(0) }
    var expensesRefreshKey by remember { mutableStateOf(0) }
    var viewAllRefreshKey by remember { mutableStateOf(0) }

    // Language popup state
    var showLangMenu by remember { mutableStateOf(false) }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.transpolink_logo),
                contentDescription = "TranspoLink Logo",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(80.dp)
                    .padding(bottom = 8.dp),
                contentScale = ContentScale.Fit
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(id = R.string.logs_title), style = MaterialTheme.typography.headlineMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Language icon & popup
                    Box {
                        IconButton(onClick = { showLangMenu = true }) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_language_globe),
                                contentDescription = stringResource(id = R.string.lang_menu_title),
                                tint = Color.Black,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = showLangMenu,
                            onDismissRequest = { showLangMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(id = R.string.lang_english)) },
                                onClick = {
                                    showLangMenu = false
                                    persistLanguageAndRestart(context, "en")
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(id = R.string.lang_chinese)) },
                                onClick = {
                                    showLangMenu = false
                                    persistLanguageAndRestart(context, "zh_TW")
                                }
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            navController.navigate(Screen.AdminMap.route) {
                                launchSingleTop = true
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Filled.LocationOn,
                            contentDescription = "Admin live map"
                        )
                    }
                    IconButton(
                        onClick = {
                            when (selectedInnerTab) {
                                0 -> logsRefreshKey++
                                1 -> fuelRefreshKey++
                                2 -> expensesRefreshKey++
                                3 -> viewAllRefreshKey++
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Refresh"
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Tab row, tabs always visible
            TabRow(selectedTabIndex = selectedInnerTab) {
                innerTabs.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedInnerTab == index,
                        onClick = {
                            // In user mode, only block the admin View All tab and DO NOT change selectedInnerTab
                            if (!isMaster && index == adminTabIndex) {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.master_only_tab),
                                    Toast.LENGTH_SHORT
                                ).show()
                                // selectedInnerTab stays the same, so visible content and refreshKey do not change
                            } else {
                                // Only when we actually allow the tab do we change the selection
                                selectedInnerTab = index
                            }
                        },
                        text = { Text(title) }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .fillMaxSize()
            ) {
                LogsTabContent(
                    refreshKey = logsRefreshKey,
                    visible = selectedInnerTab == 0
                )

                // Fuel and Expenses are allowed for both master and user
                FuelScreen(
                    showHeader = false,
                    refreshKey = fuelRefreshKey,
                    visible = selectedInnerTab == 1
                )
                ExpensesScreen(
                    showHeader = false,
                    refreshKey = expensesRefreshKey,
                    visible = selectedInnerTab == 2
                )
                // View All remains master-only
                ViewAllScreen(
                    showHeader = false,
                    refreshKey = viewAllRefreshKey,
                    visible = isMaster && selectedInnerTab == adminTabIndex
                )
            }
        }
    }
}

@Composable
fun LogsTabContent(
    refreshKey: Int,
    visible: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var carOptions by remember { mutableStateOf<List<String>>(emptyList()) }
    var driverOptions by remember { mutableStateOf<List<String>>(emptyList()) }
    var clientOptions by remember { mutableStateOf<List<String>>(emptyList()) }

    var lastSavedLog by remember { mutableStateOf<LogEntry?>(null) }

    var showForm by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    var confirmLog by remember { mutableStateOf<LogEntry?>(null) }

    val scrollState = rememberScrollState()

    // Initial load on first composition so data is ready when user first arrives on Logs
    LaunchedEffect(Unit) {
        isLoading = true
        try {
            val optsDeferred = async { fetchOptionsFromSheet() }
            val lastDeferred = async { fetchLastLogFromSheet() }
            val clientsDeferred = async { apiClientList() }

            val opts = optsDeferred.await()
            if (opts != null) {
                carOptions = opts.carPlates
                driverOptions = opts.drivers
            }
            lastSavedLog = lastDeferred.await()
            clientOptions = clientsDeferred.await()
        } finally {
            isLoading = false
        }
    }

    // Explicit refresh via the top Refresh icon
    LaunchedEffect(refreshKey) {
        if (refreshKey == 0) return@LaunchedEffect
        isLoading = true
        try {
            val optsDeferred = async { fetchOptionsFromSheet() }
            val lastDeferred = async { fetchLastLogFromSheet() }
            val clientsDeferred = async { apiClientList() }

            val opts = optsDeferred.await()
            if (opts != null) {
                carOptions = opts.carPlates
                driverOptions = opts.drivers
            }
            lastSavedLog = lastDeferred.await()
            clientOptions = clientsDeferred.await()
        } finally {
            isLoading = false
        }
    }

    if (!visible) {
        // Keep state alive but don’t render heavy UI
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (isLoading && !showForm && confirmLog == null) {
            // Show a simple centered spinner while initial data is loading
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center),
                horizontalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator()
            }
        } else if (showForm) {
            LogFormScreen(
                carOptions = carOptions,
                driverOptions = driverOptions,
                clientOptions = clientOptions,
                onCancel = { showForm = false },
                onSave = { entry ->
                    showForm = false
                    isSaving = true

                    scope.launch {
                        val json = JSONObject().apply {
                            put("token", API_TOKEN)
                            put("type", "log")
                            put("date", entry.date)
                            put("carPlate", entry.carPlate)
                            put("driver", entry.driver)
                            put("client", entry.client)
                            put("pickup", entry.pickup)
                            put("dropoff", entry.dropoff)
                            put("byHour", entry.byHour)
                            put("startTime", entry.startTime)
                            put("endTime", entry.endTime)
                            put("priceCurrency", entry.priceCurrency)
                            put("price", entry.price)
                            put("driverCostCurrency", entry.driverCostCurrency)
                            put("driverCost", entry.driverCost)
                            put("tollCost", entry.tollCost)
                            put("tollCostCurrency", entry.tollCostCurrency)
                            put("otherCost", entry.otherCost)
                            put("otherCostCurrency", entry.otherCostCurrency)
                            put("notes", entry.notes)
                            put("outsourced", entry.outsourced) // send checkbox flag
                        }
                        try {
                            val (ok, _) = sendToGoogleSheet(json)
                            if (ok) {
                                // Avoid extra backend read after save; use local payload immediately.
                                lastSavedLog = entry
                                confirmLog = entry

                                if (entry.carPlate.isNotBlank() && !carOptions.contains(entry.carPlate)) {
                                    carOptions = carOptions + entry.carPlate
                                }
                                if (entry.driver.isNotBlank() && !driverOptions.contains(entry.driver)) {
                                    driverOptions = driverOptions + entry.driver
                                }
                                if (entry.client.isNotBlank() && !clientOptions.contains(entry.client)) {
                                    clientOptions = clientOptions + entry.client
                                }
                            }
                        } finally {
                            isSaving = false
                        }
                    }
                }
            )
        } else {
            // Inline simple list + last-log header instead of calling LogsViewContent
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
            ) {
                lastSavedLog?.let { last ->
                    Text(
                        text = stringResource(id = R.string.logs_last_log_label),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(Modifier.height(4.dp))
                    LogListItem(log = last)
                    Spacer(Modifier.height(12.dp))
                }

                Button(onClick = { showForm = true }) {
                    Text(text = stringResource(id = R.string.logs_new_log_button))
                }

                Spacer(Modifier.height(16.dp))

                // If you have a list of recent logs, you can render them here.
                // For now we just show the last saved log; rest of the list behavior is unchanged from your previous version.
            }
        }

        // Saving overlay on top of everything
        if (isSaving) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .align(Alignment.Center)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(text = stringResource(id = R.string.logs_saving_message))
                }
            }
        }

        // Confirmation dialog after successful save
        confirmLog?.let { savedLog ->
            AlertDialog(
                onDismissRequest = { confirmLog = null },
                confirmButton = {
                    TextButton(onClick = { confirmLog = null }) {
                        Text(text = stringResource(id = android.R.string.ok))
                    }
                },
                title = {
                    Text(text = stringResource(id = R.string.logs_saved_title))
                },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = stringResource(
                                id = R.string.logs_list_header,
                                savedLog.date,
                                savedLog.carPlate,
                                savedLog.driver
                            )
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        if (savedLog.startTime.isNotBlank() || savedLog.endTime.isNotBlank()) {
                            Text(
                                text = stringResource(
                                    id = R.string.logs_time_range,
                                    savedLog.startTime,
                                    savedLog.endTime,
                                    if (savedLog.byHour) stringResource(id = R.string.logs_by_hour_suffix) else ""
                                ).trim()
                            )
                        } else if (savedLog.byHour) {
                            Text(text = stringResource(id = R.string.logs_by_hour_service))
                        }
                        if (savedLog.price.isNotBlank()) {
                            Text(
                                text = stringResource(
                                    id = R.string.logs_price_line,
                                    savedLog.price,
                                    savedLog.priceCurrency
                                )
                            )
                        }
                        if (
                            savedLog.driverCost.isNotBlank() ||
                            savedLog.tollCost.isNotBlank() ||
                            savedLog.otherCost.isNotBlank()
                        ) {
                            Text(
                                text = stringResource(
                                    id = R.string.logs_costs_line,
                                    savedLog.driverCost,
                                    savedLog.driverCostCurrency,
                                    savedLog.tollCost,
                                    savedLog.tollCostCurrency,
                                    savedLog.otherCost,
                                    savedLog.otherCostCurrency
                                )
                            )
                        }
                        Text(
                            text = stringResource(id = R.string.logs_client_line, savedLog.client)
                        )
                        Text(
                            text = stringResource(id = R.string.logs_pickup_line, savedLog.pickup)
                        )
                        Text(
                            text = stringResource(id = R.string.logs_dropoff_line, savedLog.dropoff)
                        )
                        if (savedLog.notes.isNotBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(id = R.string.logs_notes_line, savedLog.notes)
                            )
                        }
                    }
                }
            )
        }
    }
}

@Composable
fun LogListItem(log: LogEntry) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            stringResource(
                id = R.string.logs_list_header,
                log.date,
                log.carPlate,
                log.driver
            ),
            style = MaterialTheme.typography.bodyMedium
        )

        if (log.startTime.isNotBlank() || log.endTime.isNotBlank()) {
            Text(
                stringResource(
                    id = R.string.logs_time_range,
                    log.startTime,
                    log.endTime,
                    if (log.byHour) stringResource(id = R.string.logs_by_hour_suffix) else ""
                ).trim(),
                style = MaterialTheme.typography.bodySmall
            )
        } else if (log.byHour) {
            Text(
                stringResource(id = R.string.logs_by_hour_service),
                style = MaterialTheme.typography.bodySmall
            )
        }

        if (log.price.isNotBlank()) {
            Text(
                stringResource(
                    id = R.string.logs_price_line,
                    log.price,
                    log.priceCurrency
                ),
                style = MaterialTheme.typography.bodySmall
            )
        }

        if (
            log.driverCost.isNotBlank() ||
            log.tollCost.isNotBlank() ||
            log.otherCost.isNotBlank()
        ) {
            Text(
                stringResource(
                    id = R.string.logs_costs_line,
                    log.driverCost,
                    log.driverCostCurrency,
                    log.tollCost,
                    log.tollCostCurrency,
                    log.otherCost,
                    log.otherCostCurrency
                ),
                style = MaterialTheme.typography.bodySmall
            )
        }

        Text(
            stringResource(id = R.string.logs_client_line, log.client),
            style = MaterialTheme.typography.bodySmall
        )
        Text(
            stringResource(id = R.string.logs_pickup_line, log.pickup),
            style = MaterialTheme.typography.bodySmall
        )
        Text(
            stringResource(id = R.string.logs_dropoff_line, log.dropoff),
            style = MaterialTheme.typography.bodySmall
        )

        if (log.notes.isNotBlank()) {
            Text(
                stringResource(id = R.string.logs_notes_line, log.notes),
                style = MaterialTheme.typography.bodySmall
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
fun LogFormScreen(
    carOptions: List<String>,
    driverOptions: List<String>,
    clientOptions: List<String>,
    onCancel: () -> Unit,
    onSave: (LogEntry) -> Unit
) {
    var date by remember { mutableStateOf("") }
    var carPlate by remember { mutableStateOf("") }
    var driver by remember { mutableStateOf("") }
    var client by remember { mutableStateOf("") }
    var pickup by remember { mutableStateOf("") }
    var dropoff by remember { mutableStateOf("") }
    var byHour by remember { mutableStateOf(false) }
    var startTime by remember { mutableStateOf("") }
    var endTime by remember { mutableStateOf("") }

    var priceCurrency by remember { mutableStateOf("HKD") }
    var price by remember { mutableStateOf("") }

    var driverCost by remember { mutableStateOf("") }
    var driverCostCurrency by remember { mutableStateOf("MOP") }

    var tollCost by remember { mutableStateOf("") }
    var tollCostCurrency by remember { mutableStateOf("MOP") }

    var otherCost by remember { mutableStateOf("") }
    var otherCostCurrency by remember { mutableStateOf("MOP") }

    var notes by remember { mutableStateOf("") }

    var outsourced by remember { mutableStateOf(false) }

    val currencyOptions = listOf("MOP", "HKD", "RMB")
    var expandedCar by remember { mutableStateOf(false) }
    var expandedDriver by remember { mutableStateOf(false) }
    var expandedClient by remember { mutableStateOf(false) }

    var expandedPriceCurrency by remember { mutableStateOf(false) }
    var expandedDriverCostCurrency by remember { mutableStateOf(false) }
    var expandedTollCostCurrency by remember { mutableStateOf(false) }
    var expandedOtherCostCurrency by remember { mutableStateOf(false) }

    var showTimePicker by remember { mutableStateOf(false) }
    var isSelectingStartTime by remember { mutableStateOf(true) }

    val scrollState = rememberScrollState()
    val filteredDriverOptions = remember(driverOptions, driver) {
        val q = normalizeLogsSearchText(driver)
        if (q.isEmpty()) driverOptions
        else driverOptions.filter { normalizeLogsSearchText(it).startsWith(q) }
    }
    val filteredClientOptions = remember(clientOptions, client) {
        val q = normalizeLogsSearchText(client)
        if (q.isEmpty()) clientOptions
        else clientOptions.filter { normalizeLogsSearchText(it).startsWith(q) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(24.dp),
        verticalArrangement = Arrangement.Top,
        horizontalAlignment = Alignment.Start
    ) {
        Text(stringResource(id = R.string.logs_new_log_title), style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(16.dp))

        // Outsource toggle at the top
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(id = R.string.logs_field_outsourced), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = outsourced,
                onCheckedChange = { outsourced = it }
            )
            Spacer(Modifier.width(8.dp))
            Text(if (outsourced) "YES" else "NO", style = MaterialTheme.typography.bodyMedium)
        }

        Spacer(Modifier.height(12.dp))

        DatePickerTextField(
            label = stringResource(id = R.string.logs_field_date),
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
                label = { Text(stringResource(id = R.string.logs_field_car_plate)) },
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

        ExposedDropdownMenuBox(
            expanded = expandedDriver,
            onExpandedChange = { expandedDriver = !expandedDriver }
        ) {
            OutlinedTextField(
                value = driver,
                onValueChange = {
                    driver = it
                    if (!expandedDriver) expandedDriver = true
                },
                label = { Text(stringResource(id = R.string.logs_field_driver)) },
                modifier = Modifier
                    .menuAnchor()
                    .fillMaxWidth(),
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedDriver) }
            )
            ExposedDropdownMenu(
                expanded = expandedDriver,
                onDismissRequest = { expandedDriver = false }
            ) {
                filteredDriverOptions.forEach { d ->
                    DropdownMenuItem(
                        text = { Text(d) },
                        onClick = {
                            driver = d
                            expandedDriver = false
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        ExposedDropdownMenuBox(
            expanded = expandedClient,
            onExpandedChange = { expandedClient = !expandedClient }
        ) {
            OutlinedTextField(
                value = client,
                onValueChange = {
                    client = it
                    if (!expandedClient) expandedClient = true
                },
                label = { Text(stringResource(id = R.string.logs_field_client)) },
                modifier = Modifier
                    .menuAnchor()
                    .fillMaxWidth(),
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedClient) }
            )
            ExposedDropdownMenu(
                expanded = expandedClient,
                onDismissRequest = { expandedClient = false }
            ) {
                filteredClientOptions.forEach { name ->
                    DropdownMenuItem(
                        text = { Text(name) },
                        onClick = {
                            client = name
                            expandedClient = false
                        }
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = pickup,
            onValueChange = { pickup = it },
            label = { Text(stringResource(id = R.string.logs_field_pickup)) },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = dropoff,
            onValueChange = { dropoff = it },
            label = { Text(stringResource(id = R.string.logs_field_dropoff)) },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(id = R.string.logs_field_by_hour), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = byHour,
                onCheckedChange = {
                    byHour = it
                    if (!it) {
                        endTime = ""
                    }
                }
            )
            Spacer(Modifier.width(8.dp))
            Text(if (byHour) "YES" else "NO", style = MaterialTheme.typography.bodyMedium)
        }

        Spacer(Modifier.height(8.dp))

        if (byHour) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        isSelectingStartTime = true
                        showTimePicker = true
                    }
            ) {
                OutlinedTextField(
                    value = startTime,
                    onValueChange = {},
                    label = { Text(stringResource(id = R.string.logs_field_start_time)) },
                    modifier = Modifier.fillMaxWidth(),
                    readOnly = true,
                    enabled = false,
                    colors = OutlinedTextFieldDefaults.colors(
                        disabledTextColor = MaterialTheme.colorScheme.onSurface,
                        disabledBorderColor = MaterialTheme.colorScheme.outline,
                        disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        disabledContainerColor = Color.Transparent
                    )
                )
            }
            Spacer(Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        isSelectingStartTime = false
                        showTimePicker = true
                    }
            ) {
                OutlinedTextField(
                    value = endTime,
                    onValueChange = {},
                    label = { Text(stringResource(id = R.string.logs_field_end_time)) },
                    modifier = Modifier.fillMaxWidth(),
                    readOnly = true,
                    enabled = false,
                    colors = OutlinedTextFieldDefaults.colors(
                        disabledTextColor = MaterialTheme.colorScheme.onSurface,
                        disabledBorderColor = MaterialTheme.colorScheme.outline,
                        disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        disabledContainerColor = Color.Transparent
                    )
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        isSelectingStartTime = true
                        showTimePicker = true
                    }
            ) {
                OutlinedTextField(
                    value = startTime,
                    onValueChange = {},
                    label = { Text(stringResource(id = R.string.logs_field_start_time)) },
                    modifier = Modifier.fillMaxWidth(),
                    readOnly = true,
                    enabled = false,
                    colors = OutlinedTextFieldDefaults.colors(
                        disabledTextColor = MaterialTheme.colorScheme.onSurface,
                        disabledBorderColor = MaterialTheme.colorScheme.outline,
                        disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        disabledContainerColor = Color.Transparent
                    )
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(stringResource(id = R.string.logs_section_price), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))

        ExposedDropdownMenuBox(
            expanded = expandedPriceCurrency,
            onExpandedChange = { expandedPriceCurrency = !expandedPriceCurrency }
        ) {
            OutlinedTextField(
                value = priceCurrency,
                onValueChange = { },
                label = { Text(stringResource(id = R.string.logs_field_price_currency)) },
                modifier = Modifier
                    .menuAnchor()
                    .fillMaxWidth(),
                readOnly = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedPriceCurrency) },
                colors = ExposedDropdownMenuDefaults.textFieldColors()
            )
            ExposedDropdownMenu(
                expanded = expandedPriceCurrency,
                onDismissRequest = { expandedPriceCurrency = false }
            ) {
                currencyOptions.forEach { curr ->
                    DropdownMenuItem(
                        text = { Text(curr) },
                        onClick = {
                            priceCurrency = curr
                            expandedPriceCurrency = false
                        }
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = price,
            onValueChange = { price = it },
            label = { Text(stringResource(id = R.string.logs_field_price_amount)) },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(16.dp))
        Text(stringResource(id = R.string.logs_section_driver_cost), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))

        OutlinedTextField(
            value = driverCost,
            onValueChange = { driverCost = it },
            label = { Text(stringResource(id = R.string.logs_field_driver_cost)) },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))

        ExposedDropdownMenuBox(
            expanded = expandedDriverCostCurrency,
            onExpandedChange = { expandedDriverCostCurrency = !expandedDriverCostCurrency }
        ) {
            OutlinedTextField(
                value = driverCostCurrency,
                onValueChange = { },
                label = { Text(stringResource(id = R.string.logs_field_driver_cost_currency)) },
                modifier = Modifier
                    .menuAnchor()
                    .fillMaxWidth(),
                readOnly = true,
                trailingIcon = {
                    ExposedDropdownMenuDefaults.TrailingIcon(expandedDriverCostCurrency)
                },
                colors = ExposedDropdownMenuDefaults.textFieldColors()
            )
            ExposedDropdownMenu(
                expanded = expandedDriverCostCurrency,
                onDismissRequest = { expandedDriverCostCurrency = false }
            ) {
                currencyOptions.forEach { curr ->
                    DropdownMenuItem(
                        text = { Text(curr) },
                        onClick = {
                            driverCostCurrency = curr
                            expandedDriverCostCurrency = false
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(stringResource(id = R.string.logs_section_toll_cost), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))

        OutlinedTextField(
            value = tollCost,
            onValueChange = { tollCost = it },
            label = { Text(stringResource(id = R.string.logs_field_toll_cost)) },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))

        ExposedDropdownMenuBox(
            expanded = expandedTollCostCurrency,
            onExpandedChange = { expandedTollCostCurrency = !expandedTollCostCurrency }
        ) {
            OutlinedTextField(
                value = tollCostCurrency,
                onValueChange = { },
                label = { Text(stringResource(id = R.string.logs_field_toll_cost_currency)) },
                modifier = Modifier
                    .menuAnchor()
                    .fillMaxWidth(),
                readOnly = true,
                trailingIcon = {
                    ExposedDropdownMenuDefaults.TrailingIcon(expandedTollCostCurrency)
                },
                colors = ExposedDropdownMenuDefaults.textFieldColors()
            )
            ExposedDropdownMenu(
                expanded = expandedTollCostCurrency,
                onDismissRequest = { expandedTollCostCurrency = false }
            ) {
                currencyOptions.forEach { curr ->
                    DropdownMenuItem(
                        text = { Text(curr) },
                        onClick = {
                            tollCostCurrency = curr
                            expandedTollCostCurrency = false
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(stringResource(id = R.string.logs_section_other_cost), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))

        OutlinedTextField(
            value = otherCost,
            onValueChange = { otherCost = it },
            label = { Text(stringResource(id = R.string.logs_field_other_cost)) },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))

        ExposedDropdownMenuBox(
            expanded = expandedOtherCostCurrency,
            onExpandedChange = { expandedOtherCostCurrency = !expandedOtherCostCurrency }
        ) {
            OutlinedTextField(
                value = otherCostCurrency,
                onValueChange = { },
                label = { Text(stringResource(id = R.string.logs_field_other_cost_currency)) },
                modifier = Modifier
                    .menuAnchor()
                    .fillMaxWidth(),
                readOnly = true,
                trailingIcon = {
                    ExposedDropdownMenuDefaults.TrailingIcon(expandedOtherCostCurrency)
                },
                colors = ExposedDropdownMenuDefaults.textFieldColors()
            )
            ExposedDropdownMenu(
                expanded = expandedOtherCostCurrency,
                onDismissRequest = { expandedOtherCostCurrency = false }
            ) {
                currencyOptions.forEach { curr ->
                    DropdownMenuItem(
                        text = { Text(curr) },
                        onClick = {
                            otherCostCurrency = curr
                            expandedOtherCostCurrency = false
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = notes,
            onValueChange = { notes = it },
            label = { Text(stringResource(id = R.string.logs_field_notes)) },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(24.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Button(onClick = onCancel) { Text(stringResource(id = R.string.logs_button_cancel)) }
            Button(onClick = {
                if (date.isNotBlank() && carPlate.isNotBlank()) {
                    onSave(
                        LogEntry(
                            date = date,
                            carPlate = carPlate,
                            driver = driver,
                            client = client,
                            pickup = pickup,
                            dropoff = dropoff,
                            byHour = byHour,
                            startTime = startTime,
                            endTime = endTime,
                            priceCurrency = priceCurrency,
                            price = price,
                            driverCost = driverCost,
                            driverCostCurrency = driverCostCurrency,
                            tollCost = tollCost,
                            tollCostCurrency = tollCostCurrency,
                            otherCost = otherCost,
                            otherCostCurrency = otherCostCurrency,
                            notes = notes,
                            outsourced = outsourced // Ensure this is passed
                        )
                    )
                }
            }) { Text(stringResource(id = R.string.logs_button_save)) }
        }
    }

    if (showTimePicker) {
        val (initHour, initMinute) = parseTimeOrNull(if (isSelectingStartTime) startTime else endTime)
            ?: (8 to 0)
        TimePickerWheelDialog(
            visible = true,
            initialHour = initHour,
            initialMinute = initMinute,
            onDismissRequest = { showTimePicker = false },
            onConfirm = { h, m ->
                val value = formatTime(h, m)
                if (isSelectingStartTime) {
                    startTime = value
                } else {
                    endTime = value
                }
            },
            title = if (isSelectingStartTime)
                stringResource(id = R.string.logs_field_start_time)
            else
                stringResource(id = R.string.logs_field_end_time)
        )
    }
}

@Composable
fun DatePickerTextField(
    label: String,
    dateText: String,
    onDateChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showDialog by remember { mutableStateOf(false) }
    val formatter = remember { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()) }
    val initialMillis = remember(dateText) {
        runCatching {
            if (dateText.isBlank()) null else formatter.parse(dateText)?.time
        }.getOrNull()
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clickable { showDialog = true }
    ) {
        OutlinedTextField(
            value = dateText,
            onValueChange = {},
            label = { Text(label) },
            modifier = Modifier.fillMaxWidth(),
            readOnly = true,
            trailingIcon = {
                IconButton(onClick = { showDialog = true }) {
                    Icon(
                        imageVector = Icons.Filled.DateRange,
                        contentDescription = "Select date"
                    )
                }
            }
        )
    }

    if (showDialog) {
        val state = rememberDatePickerState(initialSelectedDateMillis = initialMillis)

        DatePickerDialog(
            onDismissRequest = { showDialog = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val millis = state.selectedDateMillis
                        if (millis != null) {
                            val cal = java.util.Calendar.getInstance().apply { timeInMillis = millis }
                            onDateChange(formatter.format(cal.time))
                        }
                        showDialog = false
                    }
                ) {
                    Text("OK")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("Cancel")
                }
            }
        ) {
            DatePicker(
                state = state,
                colors = DatePickerDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    headlineContentColor = MaterialTheme.colorScheme.onSurface,
                    weekdayContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    subheadContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    yearContentColor = MaterialTheme.colorScheme.onSurface,
                    currentYearContentColor = MaterialTheme.colorScheme.primary,
                    selectedYearContentColor = MaterialTheme.colorScheme.onPrimary,
                    dayContentColor = MaterialTheme.colorScheme.onSurface,
                    selectedDayContentColor = MaterialTheme.colorScheme.onPrimary,
                    selectedDayContainerColor = Color.Gray,
                    todayContentColor = MaterialTheme.colorScheme.primary,
                    todayDateBorderColor = MaterialTheme.colorScheme.primary
                )
            )
        }
    }
}

// Helper to persist language choice and restart app
private fun persistLanguageAndRestart(context: Context, code: String) {
    val appContext = context.applicationContext
    val prefs = appContext.getSharedPreferences("transpolink_prefs", Context.MODE_PRIVATE)
    prefs.edit().putString("app_language", code).apply()

    // Optionally adjust Locale immediately for current process (MainActivity also does this on create)
    val locale = when (code) {
        "zh_TW" -> Locale.TRADITIONAL_CHINESE
        else -> Locale.ENGLISH
    }
    Locale.setDefault(locale)

    val restartIntent = Intent(appContext, MainActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
    appContext.startActivity(restartIntent)
}
