package com.transpolink.logs.admin

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.transpolink.logs.AppLogEntryDto
import com.transpolink.logs.BorderLog
import com.transpolink.logs.R
import com.transpolink.logs.apiAppLogsList
import com.transpolink.logs.apiBorderLogs
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminBorderLogsScreen(navController: NavHostController) {
    val scope = rememberCoroutineScope()
    var selectedTabIndex by remember { mutableStateOf(0) }

    var appLogsLoading by remember { mutableStateOf(false) }
    var appLogsLoadingMore by remember { mutableStateOf(false) }
    var appLogs by remember { mutableStateOf<List<AppLogEntryDto>>(emptyList()) }
    var appLogsPage by remember { mutableStateOf(1) }
    var appLogsHasMore by remember { mutableStateOf(false) }

    var borderLogsLoading by remember { mutableStateOf(false) }
    var borderLogs by remember { mutableStateOf<List<BorderLog>>(emptyList()) }
    var borderVisibleCount by remember { mutableStateOf(15) }

    fun loadAppLogs(firstPage: Boolean) {
        scope.launch {
            if (firstPage) {
                appLogsLoading = true
            } else {
                appLogsLoadingMore = true
            }
            val page = if (firstPage) 1 else appLogsPage + 1
            val (rows, hasMore) = apiAppLogsList(page = page, pageSize = 15)
            appLogs = if (firstPage) rows else appLogs + rows
            appLogsHasMore = hasMore
            appLogsPage = page
            appLogsLoading = false
            appLogsLoadingMore = false
        }
    }

    fun loadBorderLogs() {
        scope.launch {
            borderLogsLoading = true
            borderLogs = apiBorderLogs(limit = 500)
            borderVisibleCount = 15
            borderLogsLoading = false
        }
    }

    LaunchedEffect(Unit) {
        // Default tab is notification history log
        loadAppLogs(firstPage = true)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(id = R.string.admin_logs_switch_title)) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(id = R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = {
                        if (selectedTabIndex == 0) {
                            loadAppLogs(firstPage = true)
                        } else {
                            loadBorderLogs()
                        }
                    }) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(id = R.string.refresh))
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .padding(16.dp)
                .fillMaxSize()
        ) {
            TabRow(selectedTabIndex = selectedTabIndex) {
                Tab(
                    selected = selectedTabIndex == 0,
                    onClick = {
                        selectedTabIndex = 0
                        if (appLogs.isEmpty() && !appLogsLoading) {
                            loadAppLogs(firstPage = true)
                        }
                    },
                    text = { Text(stringResource(id = R.string.admin_app_logs_title)) }
                )
                Tab(
                    selected = selectedTabIndex == 1,
                    onClick = {
                        selectedTabIndex = 1
                        if (borderLogs.isEmpty() && !borderLogsLoading) {
                            loadBorderLogs()
                        }
                    },
                    text = { Text(stringResource(id = R.string.admin_border_logs_title)) }
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (selectedTabIndex == 0) {
                if (appLogsLoading && appLogs.isEmpty()) {
                    CircularProgressIndicator()
                } else {
                    if (appLogs.isEmpty()) {
                        Text(stringResource(id = R.string.admin_app_logs_empty))
                    } else {
                        LazyColumn(modifier = Modifier.weight(1f)) {
                            itemsIndexed(appLogs) { _, row ->
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                                    ),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                                ) {
                                    Column(modifier = Modifier.padding(8.dp)) {
                                        Text(
                                            text = row.message,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "${row.date} ${row.time}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Text(
                                            text = stringResource(id = R.string.login_device_nickname, row.deviceName.ifBlank { "N/A" }),
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Text(
                                            text = "${stringResource(id = R.string.admin_this_device_id_label)} ${row.deviceId}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }

                            if (appLogsLoadingMore) {
                                item {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 8.dp),
                                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
                                    }
                                }
                            } else if (appLogsHasMore) {
                                item {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Button(
                                        onClick = { loadAppLogs(firstPage = false) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(stringResource(id = R.string.client_load_more))
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (borderLogsLoading) {
                    CircularProgressIndicator()
                } else {
                    if (borderLogs.isEmpty()) {
                        Text(stringResource(id = R.string.admin_border_logs_empty))
                    } else {
                        val limited = borderLogs.take(borderVisibleCount)

                        val dateCounts: Map<String, Int> = limited
                            .mapNotNull { extractBorderDate(it.timestamp) }
                            .groupingBy { it }
                            .eachCount()

                        LazyColumn(modifier = Modifier.weight(1f)) {
                            itemsIndexed(limited) { _, log ->
                                val displayTime = formatBorderTimestampForDisplay(log.timestamp)
                                val dateKey = extractBorderDate(log.timestamp)
                                val isBold = dateKey != null && (dateCounts[dateKey] ?: 0) > 1

                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                                    ),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                                ) {
                                    Column(modifier = Modifier.padding(8.dp)) {
                                        Text(
                                            text = "$displayTime  ${log.direction}  ${log.carPlate}",
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontWeight = if (isBold) FontWeight.Bold else FontWeight.Normal
                                            )
                                        )
                                        if (log.notes.isNotBlank()) {
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = stringResource(id = R.string.admin_border_logs_notes_prefix, log.notes),
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (borderVisibleCount < borderLogs.size) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = { borderVisibleCount += 15 },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(id = R.string.client_load_more))
                            }
                        }
                    }
                }
            }
        }
    }
}

// Extract date part used for grouping/highlighting: works for both
// "yyyy-MM-ddTHH:mm" and "yyyy-MM-dd HH:mm" shapes.
private fun extractBorderDate(raw: String): String? {
    if (raw.isBlank()) return null
    val tIndex = raw.indexOf('T')
    return if (tIndex > 0) {
        raw.substring(0, tIndex)
    } else {
        // Fallback: split on first space
        val spaceIdx = raw.indexOf(' ')
        if (spaceIdx > 0) raw.substring(0, spaceIdx) else null
    }
}

// Simple, non-crashy formatter: cut to "yyyy-MM-dd HH:mm" if possible
fun formatBorderTimestampForDisplay(raw: String): String {
    if (raw.isBlank()) return ""

    // Support both ISO ("yyyy-MM-ddTHH:mm...") and "yyyy-MM-dd HH:mm" formats
    val tIndex = raw.indexOf('T')
    val spaceIdx = raw.indexOf(' ')
    val splitIdx = when {
        tIndex > 0 -> tIndex
        spaceIdx > 0 -> spaceIdx
        else -> return raw
    }

    if (splitIdx + 6 > raw.length) return raw

    val datePart = raw.substring(0, splitIdx)
    val timeStart = splitIdx + 1
    val timeEnd = (timeStart + 5).coerceAtMost(raw.length)
    val timePart = raw.substring(timeStart, timeEnd) // HH:mm

    return "$datePart $timePart"
}
