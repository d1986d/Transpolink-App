package com.transpolink.logs

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun ViewAllScreen(
    showHeader: Boolean = true,
    refreshKey: Int,
    visible: Boolean
) {
    val scope = rememberCoroutineScope()

    var isInitialLoading by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }

    var currentPage by remember { mutableStateOf(1) }

    var logs by remember { mutableStateOf(listOf<SimpleLogRow>()) }
    var fuel by remember { mutableStateOf(listOf<SimpleFuelRow>()) }
    var expenses by remember { mutableStateOf(listOf<SimpleExpenseRow>()) }
    var hasMore by remember { mutableStateOf(false) }

    val scrollState = rememberScrollState()

    fun loadPage(page: Int, append: Boolean) {
        if (append) {
            isLoadingMore = true
        } else {
            isInitialLoading = true
        }

        scope.launch {
            val res = fetchViewAllFromSheet(page)
            if (res != null) {
                if (append) {
                    logs = logs + res.logs
                    fuel = fuel + res.fuel
                    expenses = expenses + res.expenses
                } else {
                    logs = res.logs
                    fuel = res.fuel
                    expenses = res.expenses
                }
                hasMore = res.hasMore
                currentPage = page
            }
            isInitialLoading = false
            isLoadingMore = false
        }
    }

    LaunchedEffect(refreshKey) {
        currentPage = 1
        logs = emptyList()
        fuel = emptyList()
        expenses = emptyList()
        hasMore = false
        loadPage(page = 1, append = false)
    }

    if (!visible) {
        Box(modifier = Modifier.size(0.dp))
        return
    }

    Surface(modifier = Modifier.fillMaxSize()) {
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

                Text("View All (Recent Records)", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(8.dp))
            }

            if (isInitialLoading) {
                Box(
                    modifier = Modifier.fillMaxSize(),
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
                    Text("Recent Logs", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    if (logs.isEmpty()) {
                        Text("No logs.")
                    } else {
                        logs.forEach { l ->
                            Text(
                                "${l.date} | ${l.carPlate} | ${l.driver}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text("Client: ${l.client}", style = MaterialTheme.typography.bodySmall)
                            Text("Pickup: ${l.pickup}", style = MaterialTheme.typography.bodySmall)
                            Text("Drop-off: ${l.dropoff}", style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.height(8.dp))
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Divider()
                    Spacer(Modifier.height(16.dp))

                    Text("Recent Fuel Logs", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    if (fuel.isEmpty()) {
                        Text("No fuel logs.")
                    } else {
                        fuel.forEach { f ->
                            Text(
                                "${f.date} | ${f.carPlate}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                "Amount: ${f.amount} ${f.currency}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (f.liters.isNotBlank())
                                Text("Liters: ${f.liters}", style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.height(8.dp))
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Divider()
                    Spacer(Modifier.height(16.dp))

                    Text("Recent Expenses", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    if (expenses.isEmpty()) {
                        Text("No expenses.")
                    } else {
                        expenses.forEach { e ->
                            Text(
                                "[${e.type}] ${e.date}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(e.label, style = MaterialTheme.typography.bodySmall)
                            if (e.amountMop.isNotBlank())
                                Text("MOP: ${e.amountMop}", style = MaterialTheme.typography.bodySmall)
                            if (e.notes.isNotBlank())
                                Text("Notes: ${e.notes}", style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.height(8.dp))
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    if (hasMore) {
                        if (isLoadingMore) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        } else {
                            Button(
                                onClick = { loadPage(currentPage + 1, append = true) },
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            ) {
                                Text("Load more")
                            }
                        }
                    }
                }
            }
        }
    }
}
