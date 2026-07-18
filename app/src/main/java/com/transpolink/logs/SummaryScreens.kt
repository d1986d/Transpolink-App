@file:OptIn(ExperimentalMaterial3Api::class)

package com.transpolink.logs

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController

@Composable
fun SummaryScreen(navController: NavHostController) {
    val tabs = listOf(
        stringResource(id = R.string.summary_tab_company),
        stringResource(id = R.string.summary_tab_fuel),
        stringResource(id = R.string.summary_tab_drivers),
        stringResource(id = R.string.summary_tab_shareholders)
    )
    var selectedTab by remember { mutableStateOf(0) }

    var companyRefreshKey by remember { mutableStateOf(0) }
    var fuelRefreshKey by remember { mutableStateOf(0) }
    var driverRefreshKey by remember { mutableStateOf(0) }
    var shareholderRefreshKey by remember { mutableStateOf(0) }

    val scrollState = rememberScrollState()

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(16.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.transpolink_logo),
                contentDescription = "TranspoLink Logo",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(80.dp)
                    .padding(bottom = 12.dp),
                contentScale = ContentScale.Fit
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(id = R.string.summary_title), style = MaterialTheme.typography.headlineMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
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
                            when (selectedTab) {
                                0 -> companyRefreshKey++
                                1 -> fuelRefreshKey++
                                2 -> driverRefreshKey++
                                3 -> shareholderRefreshKey++
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Refresh Summary"
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            TabRow(selectedTabIndex = selectedTab) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(title) }
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            when (selectedTab) {
                0 -> CompanySummarySection(refreshKey = companyRefreshKey)
                1 -> FuelSummarySection(refreshKey = fuelRefreshKey)
                2 -> DriverSummarySection(refreshKey = driverRefreshKey)
                3 -> ShareholderSummarySection(refreshKey = shareholderRefreshKey)
            }
        }
    }
}

@Composable
fun CompanySummarySection(refreshKey: Int) {
    val context = LocalContext.current
    var year by remember { mutableStateOf("2025") }
    var month by remember { mutableStateOf("All") }
    var car by remember { mutableStateOf("All") }

    val yearOptions = (2020..2030).map { it.toString() }
    val monthOptions = listOf("All") + (1..12).map { it.toString() }
    var carOptions by remember { mutableStateOf(listOf("All")) }

    var expandedYear by remember { mutableStateOf(false) }
    var expandedMonth by remember { mutableStateOf(false) }
    var expandedCar by remember { mutableStateOf(false) }

    var summary by remember { mutableStateOf<CompanySummary?>(null) }
    var isLoading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        val opts = fetchOptionsFromSheet()
        carOptions = listOf("All") + (opts?.carPlates ?: emptyList())
    }

    LaunchedEffect(refreshKey, year, month, car) {
        isLoading = true
        val res = fetchCompanySummary(year, month, car)
        summary = res
        isLoading = false
    }

    Column {
        Text(stringResource(id = R.string.summary_company_main), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))

        ExposedDropdownMenuBox(
            expanded = expandedYear,
            onExpandedChange = { expandedYear = !expandedYear }
        ) {
            OutlinedTextField(
                value = year,
                onValueChange = { year = it },
                label = { Text(stringResource(id = R.string.summary_year)) },
                modifier = Modifier.menuAnchor().fillMaxWidth(),
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedYear) },
                readOnly = true,
                colors = ExposedDropdownMenuDefaults.textFieldColors()
            )
            ExposedDropdownMenu(
                expanded = expandedYear,
                onDismissRequest = { expandedYear = false }
            ) {
                yearOptions.forEach { y ->
                    DropdownMenuItem(text = { Text(y) }, onClick = {
                        year = y; expandedYear = false
                    })
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        ExposedDropdownMenuBox(
            expanded = expandedMonth,
            onExpandedChange = { expandedMonth = !expandedMonth }
        ) {
            OutlinedTextField(
                value = month,
                onValueChange = { month = it },
                label = { Text(stringResource(id = R.string.summary_month)) },
                modifier = Modifier.menuAnchor().fillMaxWidth(),
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedMonth) },
                readOnly = true,
                colors = ExposedDropdownMenuDefaults.textFieldColors()
            )
            ExposedDropdownMenu(
                expanded = expandedMonth,
                onDismissRequest = { expandedMonth = false }
            ) {
                monthOptions.forEach { m ->
                    DropdownMenuItem(text = { Text(m) }, onClick = {
                        month = m; expandedMonth = false
                    })
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        ExposedDropdownMenuBox(
            expanded = expandedCar,
            onExpandedChange = { expandedCar = !expandedCar }
        ) {
            OutlinedTextField(
                value = car,
                onValueChange = { car = it },
                label = { Text(stringResource(id = R.string.summary_car_plate)) },
                modifier = Modifier.menuAnchor().fillMaxWidth(),
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedCar) },
                readOnly = true,
                colors = ExposedDropdownMenuDefaults.textFieldColors()
            )
            ExposedDropdownMenu(
                expanded = expandedCar,
                onDismissRequest = { expandedCar = false }
            ) {
                carOptions.forEach { c ->
                    DropdownMenuItem(text = { Text(c) }, onClick = {
                        car = c; expandedCar = false
                    })
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        val monthLabel = if (month == "All") "All" else "Month $month"
        Text(
            text = stringResource(id = R.string.summary_totals_for_month, year, monthLabel, car),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(8.dp))

        if (isLoading) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            val s = summary
            if (s != null) {
                SummaryItem(stringResource(id = R.string.summary_gross), s.gross)
                SummaryItem(stringResource(id = R.string.summary_cost_no_fuel), s.costNoFuel)
                SummaryItem(stringResource(id = R.string.summary_fuel_cost), s.fuelCost)
                SummaryItem(stringResource(id = R.string.summary_total_expenses), s.totalExpenses)
                Divider(Modifier.padding(vertical = 8.dp))
                SummaryItem(stringResource(id = R.string.summary_net_profit), s.netProfit, highlight = true)
            } else {
                Text(stringResource(id = R.string.summary_no_data))
            }
        }
    }
}

@Composable
fun FuelSummarySection(refreshKey: Int) {
    val context = LocalContext.current
    var year by remember { mutableStateOf("2025") }
    var month by remember { mutableStateOf("11") }
    var car by remember { mutableStateOf("All") }

    val yearOptions = (2020..2030).map { it.toString() }
    val monthOptions = (1..12).map { it.toString() }
    var carOptions by remember { mutableStateOf(listOf("All")) }

    var expandedYear by remember { mutableStateOf(false) }
    var expandedMonth by remember { mutableStateOf(false) }
    var expandedCar by remember { mutableStateOf(false) }

    var summary by remember { mutableStateOf<FuelSummary?>(null) }
    var isLoading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        val opts = fetchOptionsFromSheet()
        carOptions = listOf("All") + (opts?.carPlates ?: emptyList())
    }

    LaunchedEffect(refreshKey, year, month, car) {
        isLoading = true
        val res = fetchFuelSummary(year, month, car)
        summary = res
        isLoading = false
    }

    Column {
        Text(stringResource(id = R.string.summary_fuel_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))

        ExposedDropdownMenuBox(
            expanded = expandedYear,
            onExpandedChange = { expandedYear = !expandedYear }
        ) {
            OutlinedTextField(
                value = year,
                onValueChange = { year = it },
                label = { Text(stringResource(id = R.string.summary_year)) },
                modifier = Modifier.menuAnchor().fillMaxWidth(),
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedYear) },
                readOnly = true,
                colors = ExposedDropdownMenuDefaults.textFieldColors()
            )
            ExposedDropdownMenu(
                expanded = expandedYear,
                onDismissRequest = { expandedYear = false }
            ) {
                yearOptions.forEach { y ->
                    DropdownMenuItem(text = { Text(y) }, onClick = {
                        year = y; expandedYear = false
                    })
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        ExposedDropdownMenuBox(
            expanded = expandedMonth,
            onExpandedChange = { expandedMonth = !expandedMonth }
        ) {
            OutlinedTextField(
                value = month,
                onValueChange = { month = it },
                label = { Text(stringResource(id = R.string.summary_month)) },
                modifier = Modifier.menuAnchor().fillMaxWidth(),
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedMonth) },
                readOnly = true,
                colors = ExposedDropdownMenuDefaults.textFieldColors()
            )
            ExposedDropdownMenu(
                expanded = expandedMonth,
                onDismissRequest = { expandedMonth = false }
            ) {
                monthOptions.forEach { m ->
                    DropdownMenuItem(text = { Text(m) }, onClick = {
                        month = m; expandedMonth = false
                    })
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        ExposedDropdownMenuBox(
            expanded = expandedCar,
            onExpandedChange = { expandedCar = !expandedCar }
        ) {
            OutlinedTextField(
                value = car,
                onValueChange = { car = it },
                label = { Text(stringResource(id = R.string.summary_car_plate)) },
                modifier = Modifier.menuAnchor().fillMaxWidth(),
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedCar) },
                readOnly = true,
                colors = ExposedDropdownMenuDefaults.textFieldColors()
            )
            ExposedDropdownMenu(
                expanded = expandedCar,
                onDismissRequest = { expandedCar = false }
            ) {
                carOptions.forEach { c ->
                    DropdownMenuItem(text = { Text(c) }, onClick = {
                        car = c; expandedCar = false
                    })
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        if (isLoading) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            val s = summary
            if (s != null) {
                SummaryItem(stringResource(id = R.string.summary_fuel_cost_total), s.fuelCost)
            } else {
                Text(stringResource(id = R.string.summary_no_data))
            }
        }
    }
}

@Composable
fun DriverSummarySection(refreshKey: Int) {
    var year by remember { mutableStateOf("2025") }
    var driver by remember { mutableStateOf("All") }

    val yearOptions = (2020..2030).map { it.toString() }
    var driverOptions by remember { mutableStateOf(listOf("All")) }

    var expandedYear by remember { mutableStateOf(false) }
    var expandedDriver by remember { mutableStateOf(false) }

    val months = (1..12).map { it.toString() }
    var salaries by remember { mutableStateOf(List(12) { "0.00" }) }
    var total by remember { mutableStateOf("0.00") }
    var isLoading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        val opts = fetchOptionsFromSheet()
        val source = opts?.driversOwn?.takeIf { it.isNotEmpty() } ?: (opts?.drivers ?: emptyList())
        driverOptions = listOf("All") + source
    }

    LaunchedEffect(refreshKey, year, driver) {
        isLoading = true
        val res = fetchDriverSummary(year, driver)
        if (res != null) {
            salaries = if (res.monthly.size >= 12)
                res.monthly.take(12)
            else
                res.monthly + List(12 - res.monthly.size) { "0.00" }
            total = res.total
        } else {
            salaries = List(12) { "0.00" }
            total = "0.00"
        }
        isLoading = false
    }

    Column {
        Text(stringResource(id = R.string.summary_drivers_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))

        ExposedDropdownMenuBox(
            expanded = expandedYear,
            onExpandedChange = { expandedYear = !expandedYear }
        ) {
            OutlinedTextField(
                value = year,
                onValueChange = { year = it },
                label = { Text(stringResource(id = R.string.summary_year)) },
                modifier = Modifier.menuAnchor().fillMaxWidth(),
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedYear) },
                readOnly = true,
                colors = ExposedDropdownMenuDefaults.textFieldColors()
            )
            ExposedDropdownMenu(
                expanded = expandedYear,
                onDismissRequest = { expandedYear = false }
            ) {
                yearOptions.forEach { y ->
                    DropdownMenuItem(text = { Text(y) }, onClick = {
                        year = y; expandedYear = false
                    })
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
                onValueChange = { driver = it },
                label = { Text(stringResource(id = R.string.summary_driver_label)) },
                modifier = Modifier.menuAnchor().fillMaxWidth(),
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedDriver) },
                readOnly = true,
                colors = ExposedDropdownMenuDefaults.textFieldColors()
            )
            ExposedDropdownMenu(
                expanded = expandedDriver,
                onDismissRequest = { expandedDriver = false }
            ) {
                driverOptions.forEach { d ->
                    DropdownMenuItem(text = { Text(d) }, onClick = {
                        driver = d; expandedDriver = false
                    })
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        Text(stringResource(id = R.string.summary_monthly_salary_title), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(stringResource(id = R.string.summary_month_header), style = MaterialTheme.typography.labelLarge)
            Text(stringResource(id = R.string.summary_driver_salary_header), style = MaterialTheme.typography.labelLarge)
        }

        Spacer(Modifier.height(4.dp))

        if (isLoading) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            months.forEachIndexed { index, m ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        m,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        salaries.getOrNull(index) ?: "0.00",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.End
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Divider()
            Spacer(Modifier.height(4.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(stringResource(id = R.string.summary_total_label), style = MaterialTheme.typography.labelLarge)
                Text(total, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
fun ShareholderSummarySection(refreshKey: Int) {
    val context = LocalContext.current

    var year by remember { mutableStateOf("2025") }
    val yearOptions = (2020..2035).map { it.toString() }
    var expandedYear by remember { mutableStateOf(false) }

    var monthly by remember {
        mutableStateOf(
            List(12) { Triple("0.00", "0.00", "0.00") }
        )
    }
    var totalEurico by remember { mutableStateOf("0.00") }
    var totalDani by remember { mutableStateOf("0.00") }
    var totalNet by remember { mutableStateOf("0.00") }

    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(refreshKey, year) {
        isLoading = true
        try {
            val res = fetchShareholderSummary(year)
            if (res != null) {
                val list = res.monthly.map { Triple(it.eurico, it.dani, it.net) }
                monthly = if (list.size >= 12) {
                    list.take(12)
                } else {
                    list + List(12 - list.size) { Triple("0.00", "0.00", "0.00") }
                }
                totalEurico = res.totalEurico
                totalDani = res.totalDani
                totalNet = res.totalNet
            }
        } catch (e: Exception) {
            Toast.makeText(
                context,
                "Error loading shareholder summary",
                Toast.LENGTH_SHORT
            ).show()
        } finally {
            isLoading = false
        }
    }

    Column {
        Text(
            stringResource(id = R.string.summary_shareholders_title),
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(Modifier.height(8.dp))

        ExposedDropdownMenuBox(
            expanded = expandedYear,
            onExpandedChange = { expandedYear = !expandedYear }
        ) {
            OutlinedTextField(
                value = year,
                onValueChange = { },
                label = { Text(stringResource(id = R.string.summary_year)) },
                modifier = Modifier
                    .menuAnchor()
                    .fillMaxWidth(),
                readOnly = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedYear) },
                colors = ExposedDropdownMenuDefaults.textFieldColors()
            )
            ExposedDropdownMenu(
                expanded = expandedYear,
                onDismissRequest = { expandedYear = false }
            ) {
                yearOptions.forEach { y ->
                    DropdownMenuItem(
                        text = { Text(y) },
                        onClick = {
                            year = y
                            expandedYear = false
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (isLoading) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator()
            }
            return@Column
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                stringResource(id = R.string.summary_month_header),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge
            )
            Text(
                stringResource(id = R.string.summary_shareholders_eurico_header),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.End
            )
            Text(
                stringResource(id = R.string.summary_shareholders_dani_header),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.End
            )
            Text(
                stringResource(id = R.string.summary_shareholders_net_header),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.End
            )
        }

        Spacer(Modifier.height(4.dp))

        monthly.forEachIndexed { index, row ->
            val eurico = row.first
            val dani = row.second
            val net = row.third

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    (index + 1).toString(),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    eurico,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.End
                )
                Text(
                    dani,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.End
                )
                Text(
                    net,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.End
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Divider()
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                stringResource(id = R.string.summary_total_label),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge
            )
            Text(
                totalEurico,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.End
            )
            Text(
                totalDani,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.End
            )
            Text(
                totalNet,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.End
            )
        }
    }
}

@Composable
fun SummaryItem(title: String, value: String, highlight: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            value,
            style = if (highlight)
                MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.primary)
            else
                MaterialTheme.typography.bodyLarge
        )
    }
}
