package com.transpolink.logs

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private fun normalizeClientSearchText(value: String): String {
    val trimmed = value.trim()
    val sb = StringBuilder(trimmed.length)
    for (ch in trimmed) {
        if (ch.isLetterOrDigit()) sb.append(ch.lowercaseChar())
    }
    return sb.toString()
}

@Composable
fun ClientScreenContent(
    state: ClientScreenUiState,
    onRefresh: () -> Unit,
    onClientDropdownToggle: () -> Unit,
    onClientSelected: (String) -> Unit,
    onLoadMore: () -> Unit
) {
    val scrollState = rememberScrollState()
    var clientQuery by remember(state.selectedClient) { mutableStateOf(state.selectedClient ?: "") }
    val filteredClients = remember(state.clients, clientQuery) {
        val q = normalizeClientSearchText(clientQuery)
        if (q.isEmpty()) state.clients
        else state.clients.filter {
            normalizeClientSearchText(it).startsWith(q)
        }
    }

    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = R.drawable.transpolink_logo),
                    contentDescription = "TranspoLink Logo",
                    modifier = Modifier
                        .height(80.dp)
                        .weight(1f),
                    contentScale = ContentScale.Fit
                )

                IconButton(
                    onClick = onRefresh,
                    enabled = !state.isInitialLoading && !state.isLoadingMore
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Refresh"
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Text(
                text = stringResource(id = R.string.client_title),
                style = MaterialTheme.typography.headlineMedium
            )

            Spacer(Modifier.height(8.dp))

            if (state.isClientListLoading && state.clients.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(id = R.string.client_loading),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            OutlinedTextField(
                value = clientQuery,
                onValueChange = {
                    clientQuery = it
                    if (!state.clientDropdownExpanded) onClientDropdownToggle()
                },
                label = { Text(stringResource(id = R.string.client_select_label)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focusState ->
                        if (focusState.isFocused && !state.clientDropdownExpanded && !state.isClientListLoading) {
                            onClientDropdownToggle()
                        }
                    },
                readOnly = false,
                enabled = !state.isClientListLoading,
                trailingIcon = {
                    IconButton(
                        onClick = {
                            if (!state.isClientListLoading) onClientDropdownToggle()
                        }
                    ) {
                        Icon(
                            imageVector = if (state.clientDropdownExpanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                            contentDescription = stringResource(id = R.string.client_select_label)
                        )
                    }
                },
                placeholder = {
                    if (state.isClientListLoading) {
                        Text(stringResource(id = R.string.client_placeholder_loading))
                    } else {
                        Text(stringResource(id = R.string.client_placeholder_tap))
                    }
                }
            )

            if (state.clientDropdownExpanded && filteredClients.isNotEmpty()) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        filteredClients.forEach { clientName ->
                            Text(
                                text = clientName,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        clientQuery = clientName
                                        onClientSelected(clientName)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            HorizontalDivider(color = Color(0x11000000))
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            state.errorMessage?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(8.dp))
            }

            if (state.isInitialLoading && !state.isLoadingMore) {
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
                    when {
                        state.selectedClient.isNullOrBlank() -> {
                            Text(
                                text = stringResource(id = R.string.client_no_client_selected),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        state.records.isEmpty() -> {
                            Text(
                                text = stringResource(id = R.string.client_no_records),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        else -> {
                            state.records.forEach { record ->
                                ClientRecordCard(record = record)
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    if (state.hasMore && !state.selectedClient.isNullOrBlank()) {
                        if (state.isLoadingMore) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        } else {
                            Button(
                                onClick = onLoadMore,
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            ) {
                                Text(stringResource(id = R.string.client_load_more))
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    if (!state.selectedClient.isNullOrBlank()) {
                        Text(
                            text = stringResource(
                                id = R.string.client_showing_records,
                                state.records.size,
                                state.selectedClient!!
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ClientRecordCard(record: ClientRecordDto) {
    Card(
        modifier = Modifier
            .fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = record.date,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = record.clientName,
                style = MaterialTheme.typography.bodyMedium
            )

            Spacer(Modifier.height(4.dp))

            if (record.startTime.isNotBlank() || record.endTime.isNotBlank()) {
                Text(
                    text = stringResource(
                        id = R.string.client_time,
                        record.startTime,
                        record.endTime
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
            }

            if (record.priceDisplay.isNotBlank()
                || record.grossDisplay.isNotBlank()
                || record.totalCostDisplay.isNotBlank()
                || record.profitDisplay.isNotBlank()
            ) {
                Spacer(Modifier.height(4.dp))
                if (record.priceDisplay.isNotBlank()) {
                    val priceLabel = if (record.byHour) {
                        stringResource(id = R.string.client_price_per_hour)
                    } else {
                        stringResource(id = R.string.client_price_label)
                    }
                    Text(
                        text = stringResource(
                            id = R.string.client_price_generic,
                            priceLabel,
                            record.priceDisplay
                        ),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (record.grossDisplay.isNotBlank()) {
                    Text(
                        text = stringResource(
                            id = R.string.client_gross,
                            record.grossDisplay
                        ),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (record.totalCostDisplay.isNotBlank()) {
                    Text(
                        text = stringResource(
                            id = R.string.client_total_cost,
                            record.totalCostDisplay
                        ),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (record.profitDisplay.isNotBlank()) {
                    Text(
                        text = stringResource(
                            id = R.string.client_profit,
                            record.profitDisplay
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}
