package com.transpolink.logs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun TimePickerWheelDialog(
    visible: Boolean,
    initialHour: Int,
    initialMinute: Int,
    onDismissRequest: () -> Unit,
    onConfirm: (hour: Int, minute: Int) -> Unit,
    title: String? = null
) {
    if (!visible) return

    val hours = (0..23).toList()
    val minutes = (0..59).toList()

    // Repeat list to simulate infinite scroll
    val repeatCount = 5
    val hourItemCount = hours.size * repeatCount
    val minuteItemCount = minutes.size * repeatCount

    // Middle band (we'll center selection here)
    val middleHourBand = hours.size * (repeatCount / 2)
    val middleMinuteBand = minutes.size * (repeatCount / 2)

    // Offset so the selected row appears in the 3rd row (middle of ~5 visible rows)
    val middleOffset = 2

    val hourState = rememberLazyListState()
    val minuteState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(initialHour, initialMinute) {
        val safeHour = initialHour.coerceIn(0, 23)
        val safeMinute = initialMinute.coerceIn(0, 59)
        scope.launch {
            hourState.scrollToItem(middleHourBand + safeHour - middleOffset)
        }
        scope.launch {
            minuteState.scrollToItem(middleMinuteBand + safeMinute - middleOffset)
        }
    }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(text = title ?: "Time") },
        text = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                WheelColumn(
                    count = hourItemCount,
                    state = hourState,
                    middleOffset = middleOffset,
                    valueForIndex = { index ->
                        val actual = (index % hours.size + hours.size) % hours.size
                        hours[actual]
                    }
                )
                Text(
                    text = ":",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
                WheelColumn(
                    count = minuteItemCount,
                    state = minuteState,
                    middleOffset = middleOffset,
                    valueForIndex = { index ->
                        val actual = (index % minutes.size + minutes.size) % minutes.size
                        minutes[actual]
                    }
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val middleHourIndex = hourState.firstVisibleItemIndex + middleOffset
                    val middleMinuteIndex = minuteState.firstVisibleItemIndex + middleOffset
                    val hour = (middleHourIndex % hours.size + hours.size) % hours.size
                    val minute = (middleMinuteIndex % minutes.size + minutes.size) % minutes.size
                    onConfirm(hour, minute)
                    onDismissRequest()
                }
            ) {
                Text(text = "OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = "Cancel")
            }
        }
    )
}

@Composable
private fun WheelColumn(
    count: Int,
    state: LazyListState,
    middleOffset: Int,
    valueForIndex: (Int) -> Int
) {
    Box(
        modifier = Modifier
            .height(150.dp)
            .width(80.dp),
        contentAlignment = Alignment.Center
    ) {
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            items(count) { index ->
                val value = valueForIndex(index)
                val isSelected = index == state.firstVisibleItemIndex + middleOffset
                Text(
                    text = String.format("%02d", value),
                    style = if (isSelected) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    textAlign = TextAlign.Center
                )
            }
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(vertical = 50.dp)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
        )
    }
}

fun parseTimeOrNull(value: String): Pair<Int, Int>? {
    if (value.isBlank()) return null
    val parts = value.split(":")
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    if (h !in 0..23 || m !in 0..59) return null
    return h to m
}

fun formatTime(hour: Int, minute: Int): String =
    String.format("%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))
