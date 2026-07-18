package com.transpolink.logs

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.google.firebase.database.FirebaseDatabase
import com.transpolink.logs.TimePickerWheelDialog
import com.transpolink.logs.formatTime
import com.transpolink.logs.parseTimeOrNull
import com.transpolink.logs.util.DeviceIdProvider
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Calendar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/* ---------- Small non-Compose helpers (API 24 safe) ---------- */

private fun formatDateYMD(year: Int, month: Int, day: Int): String =
    String.format("%04d-%02d-%02d", year, month, day)

/** Returns (firstDayIndex Sunday=0..6, daysInMonth) */
private fun getMonthInfo(year: Int, month: Int): Pair<Int, Int> {
    val cal = Calendar.getInstance()
    cal.set(Calendar.YEAR, year)
    cal.set(Calendar.MONTH, month - 1)
    cal.set(Calendar.DAY_OF_MONTH, 1)

    val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK) // 1=Sun..7=Sat
    val firstDayIndex = dayOfWeek - 1             // Sunday -> 0
    val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)

    return firstDayIndex to daysInMonth
}

private fun prevMonth(year: Int, month: Int): Pair<Int, Int> =
    if (month == 1) year - 1 to 12 else year to (month - 1)

private fun nextMonth(year: Int, month: Int): Pair<Int, Int> =
    if (month == 12) year + 1 to 1 else year to (month + 1)

private val bookingSourceOptions = listOf(
    "Website",
    "Facebook/IG",
    "B2B Collaboration",
    "Collegagues (Hong Ka)",
    "Distributors (Tiu Tou)",
    "From Friends",
    "From Clients",
    "Transpolink (Old/Rerurn Clients)",
    "Others"
)

private val paymentStatusOptions = listOf("Paid", "Partially Paid", "Not Paid")
private val priceCurrencyOptions = listOf("HKD", "MOP", "RMB")

private val bookingColorOptions = listOf(
    "Blue" to "HK Car",
    "Orange" to "Local/China Car",
    "Green" to "Outsource Car",
    "Grey" to "Cancelled or no Show"
)

private fun calendarColorForName(name: String?): Color = when (name) {
    "Blue" -> Color(0xFFBBDEFB)
    "Orange" -> Color(0xFFF57C00)
    "Green" -> Color(0xFFC8E6C9)
    "Grey" -> Color(0xFFE0E0E0)
    else -> Color(0xFFF2F2F2)
}

private fun formatAuditLine(actor: String, action: String): String {
    val now = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        java.time.LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    } else {
        val cal = Calendar.getInstance()
        String.format(
            "%04d-%02d-%02d %02d:%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE)
        )
    }
    return "$action by $actor at $now"
}

private fun normalizeCalendarSearchText(value: String): String =
    value.trim().lowercase().replace(" ", "")

private fun ymdToDdMm(value: String?): String {
    if (value.isNullOrBlank() || value.length < 10) return ""
    val y = value.substring(0, 4)
    val m = value.substring(5, 7)
    val d = value.substring(8, 10)
    if (y.any { !it.isDigit() } || m.any { !it.isDigit() } || d.any { !it.isDigit() }) return ""
    return "$d/$m"
}

private fun monthCellLabel(evt: CalendarEventDto): String {
    if (evt.isHoliday) return evt.title
    val datePart = ymdToDdMm(evt.meta?.date ?: isoToLocalDateStr(evt.start))
    val timePart = evt.meta?.startTime?.takeIf { it.isNotBlank() } ?: isoToLocalHm(evt.start)
    return listOfNotNull(
        datePart.takeIf { it.isNotBlank() },
        timePart.takeIf { it.isNotBlank() }
    ).joinToString(" ").ifBlank { evt.title }
}

private fun formatLiveArrivalForUi(raw: String?): String {
    val text = raw?.trim().orEmpty()
    if (text.isBlank()) return ""

    val macauZone = ZoneId.of("Asia/Macau")
    val outFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    return runCatching {
        OffsetDateTime.parse(text).atZoneSameInstant(macauZone).format(outFmt)
    }.recoverCatching {
        Instant.parse(text).atZone(macauZone).format(outFmt)
    }.recoverCatching {
        LocalDateTime.parse(text.replace(' ', 'T')).format(outFmt)
    }.getOrElse {
        val normalized = text.replace('T', ' ').removeSuffix("Z")
        when {
            normalized.length >= 16 -> normalized.take(16)
            normalized.length == 10 -> normalized
            else -> normalized
        }
    }
}

private fun monthChipColor(evt: CalendarEventDto): Color {
    if (evt.isHoliday) return Color(0xFFE9C15A)
    if (evt.isCancelled || evt.meta?.status.equals("cancelled", ignoreCase = true)) return calendarColorForName("Grey")
    return calendarColorForName(evt.meta?.colorName)
}

private fun pickupDisplay(meta: CalendarMeta?): String {
    if (meta == null) return ""
    return if (meta.isAirportTransfer == true) {
        meta.pickupAirportLocation.orEmpty().ifBlank { meta.pickup.orEmpty() }
    } else {
        meta.pickup.orEmpty()
    }
}

private fun routeChain(meta: CalendarMeta?): List<String> {
    if (meta == null) return emptyList()
    val route = mutableListOf<String>()
    val pickup = pickupDisplay(meta)
    if (pickup.isNotBlank()) route.add(pickup)
    meta.extraStops.filter { it.isNotBlank() }.forEach { route.add(it) }
    val drop = meta.dropoff.orEmpty()
    if (drop.isNotBlank()) route.add(drop)
    return route
}

private fun timeLine(meta: CalendarMeta?): String {
    val start = meta?.startTime.orEmpty()
    val end = meta?.endTime.orEmpty()
    val byHour = meta?.tripType.equals("by hour", ignoreCase = true) || meta?.tripType.equals("by_hour", ignoreCase = true)
    if (start.isBlank()) return "-"
    if (byHour) {
        return if (end.isNotBlank()) "$start - $end" else start
    }
    return "Pickup time: $start"
}

private fun normalizedCarCount(raw: Int?): Int = (raw ?: 1).coerceAtLeast(1)

private fun fallbackClientFromTitle(title: String): String {
    val matches = "\\(([^)]+)\\)".toRegex()
        .findAll(title)
        .map { it.groupValues.getOrNull(1).orEmpty().trim() }
        .toList()
    return matches.lastOrNull { it.isNotBlank() }.orEmpty()
}

private fun displayClientName(meta: CalendarMeta?, eventTitle: String): String {
    val explicit = meta?.clientName.orEmpty().trim()
    if (explicit.isNotBlank()) return explicit
    return fallbackClientFromTitle(eventTitle)
}

private data class TimelinePlacement(
    val event: CalendarEventDto,
    val column: Int,
    val columnsInGroup: Int
)

private fun buildTimelinePlacements(events: List<CalendarEventDto>): List<TimelinePlacement> {
    if (events.isEmpty()) return emptyList()

    val sorted = events.sortedBy { eventStartMinutes(it) }
    val groups = mutableListOf<MutableList<CalendarEventDto>>()

    sorted.forEach { evt ->
        val s = eventStartMinutes(evt)
        val e = eventEndMinutes(evt)
        val targetGroup = groups.firstOrNull { grp ->
            grp.any { other ->
                val os = eventStartMinutes(other)
                val oe = eventEndMinutes(other)
                s < oe && e > os
            }
        }
        if (targetGroup != null) {
            targetGroup.add(evt)
        } else {
            groups.add(mutableListOf(evt))
        }
    }

    val placements = mutableListOf<TimelinePlacement>()
    groups.forEach { grp ->
        val laneEnds = mutableListOf<Int>()
        val laneByEvent = mutableMapOf<CalendarEventDto, Int>()

        grp.sortedBy { eventStartMinutes(it) }.forEach { evt ->
            val s = eventStartMinutes(evt)
            val e = eventEndMinutes(evt)
            var lane = laneEnds.indexOfFirst { s >= it }
            if (lane < 0) {
                lane = laneEnds.size
                laneEnds.add(e)
            } else {
                laneEnds[lane] = e
            }
            laneByEvent[evt] = lane
        }

        val total = laneEnds.size.coerceAtLeast(1)
        grp.forEach { evt ->
            placements.add(
                TimelinePlacement(
                    event = evt,
                    column = laneByEvent[evt] ?: 0,
                    columnsInGroup = total
                )
            )
        }
    }

    return placements
}

private fun hmToMinutes(value: String?): Int? {
    if (value.isNullOrBlank()) return null
    val parts = value.trim().split(":")
    if (parts.size < 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    if (h !in 0..23 || m !in 0..59) return null
    return h * 60 + m
}

private fun eventStartMinutes(event: CalendarEventDto): Int {
    val metaTime = hmToMinutes(event.meta?.startTime)
    if (metaTime != null) return metaTime
    return hmToMinutes(isoToLocalHm(event.start)) ?: 9 * 60
}

private fun eventEndMinutes(event: CalendarEventDto): Int {
    val start = eventStartMinutes(event)
    val metaEnd = hmToMinutes(event.meta?.endTime)
    if (metaEnd != null && metaEnd > start) return metaEnd
    val isoEnd = hmToMinutes(isoToLocalHm(event.end))
    if (isoEnd != null && isoEnd > start) return isoEnd
    return start + 60
}

/**
 * Helper: does this event belong to this date?
 * For holidays we shift +1 day to fix the "one day early" issue.
 */
private fun isoToLocalDateStr(iso: String?): String? {
    if (iso.isNullOrBlank()) return null
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val odt = OffsetDateTime.parse(iso)
            odt.atZoneSameInstant(ZoneId.systemDefault()).toLocalDate().toString()
        } else {
            // Fallback: best-effort extract date part without TZ shift
            val idx = iso.indexOf('T')
            if (idx > 0) iso.substring(0, idx) else iso
        }
    } catch (_: Exception) {
        null
    }
}

/** Returns true if event should appear on this date (local time). */
private fun eventMatchesDate(evt: CalendarEventDto, dateStr: String): Boolean {
    val baseLocal = isoToLocalDateStr(evt.start) ?: evt.start.take(10)
    // Non-holiday events: default behavior
    if (!evt.isHoliday) return baseLocal == dateStr

    // Holidays: shift +1 day for display (using local date base)
    return try {
        val y = baseLocal.substring(0, 4).toInt()
        val m = baseLocal.substring(5, 7).toInt()
        val d = baseLocal.substring(8, 10).toInt()
        val cal = Calendar.getInstance()
        cal.set(Calendar.YEAR, y)
        cal.set(Calendar.MONTH, m - 1)
        cal.set(Calendar.DAY_OF_MONTH, d)
        cal.add(Calendar.DAY_OF_MONTH, 1)
        val adj = formatDateYMD(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
        adj == dateStr
    } catch (e: Exception) {
        baseLocal == dateStr
    }
}

/* ---------- MAIN CALENDAR SCREEN ---------- */

@Composable
fun CalendarScreen(navController: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // ---- Today (API 24 Calendar) ----
    val todayTriple = remember {
        val cal = Calendar.getInstance()
        Triple(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1, // 1..12
            cal.get(Calendar.DAY_OF_MONTH)
        )
    }
    val todayStr = remember {
        formatDateYMD(todayTriple.first, todayTriple.second, todayTriple.third)
    }

    var currentYear by remember { mutableStateOf(todayTriple.first) }
    var currentMonth by remember { mutableStateOf(todayTriple.second) } // 1..12
    var selectedDateStr by remember {
        mutableStateOf(formatDateYMD(todayTriple.first, todayTriple.second, todayTriple.third))
    }

    // options from sheet
    var carOptions by remember { mutableStateOf<List<String>>(emptyList()) }
    var driverOptions by remember { mutableStateOf<List<String>>(emptyList()) }
    var clientOptions by remember { mutableStateOf<List<String>>(emptyList()) }
    var editorNickname by remember { mutableStateOf("Unknown Device") }
    var showDayPage by remember { mutableStateOf(false) }

    // events + loading
    var events by remember { mutableStateOf<List<CalendarEventDto>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var includeHolidays by remember { mutableStateOf(true) }

    // filter toggles
    var showWebsite by remember { mutableStateOf(true) }
    var showMain by remember { mutableStateOf(true) }

    // Derived filtered list (holidays always shown)
    val filteredEvents = remember(events, showWebsite, showMain) {
        events.filter { evt ->
            if (evt.isHoliday) return@filter true
            val isWebsite = evt.meta?.calendarId == "website"
            when {
                isWebsite && !showWebsite -> false
                !isWebsite && !showMain -> false
                else -> true
            }
        }
    }

    // dialogs state
    var showViewDialog by remember { mutableStateOf(false) }
    var viewEvent by remember { mutableStateOf<CalendarEventDto?>(null) }

    var showEditDialog by remember { mutableStateOf(false) }
    var editingEvent by remember { mutableStateOf<CalendarEventDto?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    var showDeleteDialog by remember { mutableStateOf(false) }
    var deleteTargetId by remember { mutableStateOf<String?>(null) }
    var deleteTargetCalendarId by remember { mutableStateOf<String?>(null) }

    // load car / driver options once
    LaunchedEffect(Unit) {
        val opts = fetchOptionsFromSheet()
        if (opts != null) {
            carOptions = opts.carPlates
            driverOptions = opts.drivers
        }
        clientOptions = apiClientList()

        val appContext = context.applicationContext
        val deviceId = DeviceIdProvider.getDeviceId(appContext)
        val ref = FirebaseDatabase.getInstance().getReference("devices").child(deviceId).child("nickname")
        ref.get().addOnSuccessListener { snap ->
            val nick = snap.getValue(String::class.java).orEmpty().trim()
            editorNickname = if (nick.isNotBlank()) nick else deviceId
        }.addOnFailureListener {
            editorNickname = deviceId
        }
    }

    // load events when month or holiday checkbox changes
    LaunchedEffect(currentYear, currentMonth, includeHolidays) {
        isLoading = true
        try {
            val (_, daysInMonth) = getMonthInfo(currentYear, currentMonth)
            val from = formatDateYMD(currentYear, currentMonth, 1)
            val to = formatDateYMD(currentYear, currentMonth, daysInMonth)
            events = apiCalendarList(from, to, includeHolidays)
        } catch (e: Exception) {
            // Ignore cancellation (e.g. user changed month/tab quickly)
            if (e !is CancellationException) {
                Toast.makeText(
                    context,
                    context.getString(R.string.calendar_error_loading, e.message ?: ""),
                    Toast.LENGTH_SHORT
                ).show()
            }
        } finally {
            isLoading = false
        }
    }

    fun refreshCalendarData() {
        if (isLoading) return
        isLoading = true
        scope.launch {
            try {
                val (_, daysInMonth) = getMonthInfo(currentYear, currentMonth)
                val from = formatDateYMD(currentYear, currentMonth, 1)
                val to = formatDateYMD(currentYear, currentMonth, daysInMonth)
                events = apiCalendarList(from, to, includeHolidays)
            } catch (e: Exception) {
                if (e !is CancellationException) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.calendar_error_loading, e.message ?: ""),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } finally {
                isLoading = false
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp)
        ) {
            if (!showDayPage) {
                // Header: Month navigation
                val monthNames = listOf(
                    "January", "February", "March", "April", "May", "June",
                    "July", "August", "September", "October", "November", "December"
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Icon(
                        imageVector = Icons.Filled.ArrowBack,
                        contentDescription = "Previous month",
                        modifier = Modifier
                            .size(28.dp)
                            .clickable {
                                val (py, pm) = prevMonth(currentYear, currentMonth)
                                currentYear = py
                                currentMonth = pm
                                selectedDateStr = formatDateYMD(py, pm, 1)
                            }
                    )

                    Text(
                        text = monthNames[currentMonth - 1] + " $currentYear",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        textAlign = TextAlign.Center
                    )

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        IconButton(onClick = { refreshCalendarData() }) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "Refresh"
                            )
                        }

                        Icon(
                            imageVector = Icons.Filled.ArrowForward,
                            contentDescription = "Next month",
                            modifier = Modifier
                                .size(28.dp)
                                .clickable {
                                    val (ny, nm) = nextMonth(currentYear, currentMonth)
                                    currentYear = ny
                                    currentMonth = nm
                                    selectedDateStr = formatDateYMD(ny, nm, 1)
                                }
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))


                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Start
                ) {
                    Checkbox(
                        checked = includeHolidays,
                        onCheckedChange = { includeHolidays = it },
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(id = R.string.calendar_show_holidays), style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.width(12.dp))
                    Checkbox(
                        checked = showMain,
                        onCheckedChange = { showMain = it },
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Transpolink", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.width(8.dp))
                    Checkbox(
                        checked = showWebsite,
                        onCheckedChange = { showWebsite = it },
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Website", style = MaterialTheme.typography.labelMedium)
                }

                Spacer(Modifier.height(4.dp))
            }

            if (!showDayPage) {
                // Month grid with bookings + holidays + star + swipe
                CalendarMonthGrid(
                    modifier = Modifier.weight(1f),
                    year = currentYear,
                    month = currentMonth,
                    selectedDateStr = selectedDateStr,
                    todayStr = todayStr,
                    events = filteredEvents,
                    includeHolidays = includeHolidays,
                    onDateSelected = {
                        selectedDateStr = it
                        showDayPage = true
                    },
                    onSwipePrevMonth = {
                        val (py, pm) = prevMonth(currentYear, currentMonth)
                        currentYear = py
                        currentMonth = pm
                        selectedDateStr = formatDateYMD(py, pm, 1)
                    },
                    onSwipeNextMonth = {
                        val (ny, nm) = nextMonth(currentYear, currentMonth)
                        currentYear = ny
                        currentMonth = nm
                        selectedDateStr = formatDateYMD(ny, nm, 1)
                    }
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { showDayPage = false }) {
                        Icon(imageVector = Icons.Filled.ArrowBack, contentDescription = "Back to month")
                    }
                    Text(
                        text = stringResource(id = R.string.calendar_events_for, selectedDateStr),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    IconButton(onClick = { refreshCalendarData() }) {
                        Icon(imageVector = Icons.Filled.Refresh, contentDescription = "Refresh selected day")
                    }
                }

                Spacer(Modifier.height(6.dp))

                val eventsForSelected = filteredEvents
                    .filter { eventMatchesDate(it, selectedDateStr) }
                    .sortedBy { it.meta?.startTime ?: isoToLocalHm(it.start) }

                if (eventsForSelected.isEmpty()) {
                    Text(stringResource(id = R.string.calendar_no_events))
                } else {
                    val holidayEvents = eventsForSelected.filter { it.isHoliday }
                    val bookingEvents = eventsForSelected.filter { !it.isHoliday }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                    ) {
                        if (holidayEvents.isNotEmpty()) {
                            val holidaysText = holidayEvents.joinToString(separator = "; ") { it.title }
                            Text(
                                text = stringResource(id = R.string.calendar_holidays_line, holidaysText),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                            Spacer(Modifier.height(6.dp))
                        }

                        TimelineDayView(
                            events = bookingEvents,
                            onView = { evt ->
                                viewEvent = evt
                                showViewDialog = true
                            }
                        )
                    }
                }
            }
        }

        // New booking FAB → directly open edit form
        FloatingActionButton(
            onClick = {
                editingEvent = null
                showEditDialog = true
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = "New booking"
            )
        }

        // VIEW dialog (read-only)
        if (showViewDialog && viewEvent != null) {
            BookingViewDialog(
                event = viewEvent!!,
                onDismiss = { showViewDialog = false },
                onDelete = {
                    val evt = viewEvent
                    if (evt != null) {
                        showViewDialog = false
                        deleteTargetId = evt.id
                        deleteTargetCalendarId = evt.meta?.calendarId
                        showDeleteDialog = true
                    }
                },
                onEdit = {
                    showViewDialog = false
                    editingEvent = viewEvent
                    showEditDialog = true
                }
            )
        }

        // EDIT dialog (form + save/cancel/delete)
        if (showEditDialog) {
            BookingEditDialog(
                initialDateStr = selectedDateStr,
                carOptions = carOptions,
                driverOptions = driverOptions,
                clientOptions = clientOptions,
                editorNickname = editorNickname,
                existingEvent = editingEvent,
                isSaving = isSaving,
                onDismiss = {
                    if (!isSaving) {
                        showEditDialog = false
                    }
                },
                onSave = { req ->
                    val y = currentYear
                    val m = currentMonth
                    val includeHol = includeHolidays
                    scope.launch {
                        isSaving = true
                        try {
                            apiCalendarSaveBooking(req)
                            Toast.makeText(context, "saved", Toast.LENGTH_SHORT).show()

                            val (_, daysInMonth) = getMonthInfo(y, m)
                            val from = formatDateYMD(y, m, 1)
                            val to = formatDateYMD(y, m, daysInMonth)
                            events = apiCalendarList(from, to, includeHol)
                        } catch (e: Exception) {
                            if (e !is CancellationException) {
                                Toast.makeText(
                                    context,
                                    "Error saving booking: ${e.message}",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        } finally {
                            isSaving = false
                            showEditDialog = false
                        }
                    }
                },
                onRequestDelete = {
                    val id = editingEvent?.id
                    if (id != null) {
                        deleteTargetId = id
                        deleteTargetCalendarId = editingEvent?.meta?.calendarId
                        showDeleteDialog = true
                    }
                }
            )
        }

        // DELETE confirm dialog with 5-second delay
        if (showDeleteDialog && deleteTargetId != null) {
            DeleteConfirmDialog(
                onConfirm = {
                    val id = deleteTargetId!!
                    val calId = deleteTargetCalendarId
                    scope.launch {
                        try {
                            apiCalendarDelete(id, calId)
                            Toast.makeText(context, "deleted", Toast.LENGTH_SHORT).show()
                            refreshCalendarData()
                        } catch (e: Exception) {
                            if (e !is CancellationException) {
                                Toast.makeText(
                                    context,
                                    "Error deleting booking: ${e.message}",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        } finally {
                            showDeleteDialog = false
                            showEditDialog = false
                            deleteTargetId = null
                            deleteTargetCalendarId = null
                        }
                    }
                },
                onDismiss = {
                    showDeleteDialog = false
                }
            )
        }

        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        }
    }
}

/* ---------- Month Grid ---------- */

/**
 * Monthly grid: Mon–Sun columns, holidays + bookings + star.
 * No own/outsourced colors here – only holiday vs selected vs normal.
 * Now supports horizontal swipe to change month and black border for TODAY.
 */
@Composable
private fun CalendarMonthGrid(
    modifier: Modifier = Modifier,
    year: Int,
    month: Int,
    selectedDateStr: String,
    todayStr: String,
    events: List<CalendarEventDto>,
    includeHolidays: Boolean,
    onDateSelected: (String) -> Unit,
    onSwipePrevMonth: () -> Unit,
    onSwipeNextMonth: () -> Unit
) {
    val (firstDayIndex, daysInMonth) = getMonthInfo(year, month)

    var totalDragX by remember { mutableStateOf(0f) }
    val swipeThreshold = 80f // pixels – tweak if needed

    Column(
        modifier = modifier.pointerInput(Unit) {
            detectHorizontalDragGestures(
                onHorizontalDrag = { _, dragAmount ->
                    totalDragX += dragAmount
                },
                onDragEnd = {
                    if (totalDragX > swipeThreshold) {
                        // drag right -> previous month
                        onSwipePrevMonth()
                    } else if (totalDragX < -swipeThreshold) {
                        // drag left -> next month
                        onSwipeNextMonth()
                    }
                    totalDragX = 0f
                },
                onDragCancel = {
                    totalDragX = 0f
                }
            )
        }
    ) {
        // Weekday header
        val weekDays = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            weekDays.forEach { day ->
                Text(
                    text = day,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            var day = 1
            for (week in 0 until 6) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    for (dow in 0..6) {
                    val cellIndex = week * 7 + dow
                    if (cellIndex < firstDayIndex || day > daysInMonth) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    } else {
                        val dateStr = formatDateYMD(year, month, day)

                        val dateEvents = events.filter { eventMatchesDate(it, dateStr) }
                        val holidayEvents = dateEvents.filter { it.isHoliday }
                        val bookingEvents = dateEvents.filter { !it.isHoliday }

                        val hasHoliday = includeHolidays && holidayEvents.isNotEmpty()
                        val isSelected = (dateStr == selectedDateStr)
                        val isToday = (dateStr == todayStr)

                        val holidayColor = Color(0xFFFFF3B0).copy(alpha = 0.75f)
                        val selectedColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                        val normalColor = MaterialTheme.colorScheme.surfaceVariant

                        val bgColor =
                            when {
                                isSelected -> selectedColor
                                hasHoliday -> holidayColor
                                else -> normalColor
                            }

                        Card(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(2.dp)
                                .clickable { onDateSelected(dateStr) },
                            shape = RoundedCornerShape(6.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = bgColor
                            ),
                            border = if (isToday) BorderStroke(2.dp, Color.Black) else null
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(4.dp)
                            ) {
                                // Day number top-left
                                Text(
                                    text = day.toString(),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.align(Alignment.TopStart)
                                )

                                val visibleEvents = bookingEvents
                                    .sortedBy { eventStartMinutes(it) }
                                    .take(6)
                                val overflowCount = (bookingEvents.size - visibleEvents.size)

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 18.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    visibleEvents.forEach { evt ->
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = monthChipColor(evt),
                                            tonalElevation = 0.dp,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(8.dp)
                                        ) {
                                            Spacer(Modifier.fillMaxSize())
                                        }
                                    }
                                    if (overflowCount > 0) {
                                        Text(
                                            text = "...",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(start = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                        day++
                    }
                }
            }
        }
    }
}

}

@Composable
private fun TimelineDayView(
    events: List<CalendarEventDto>,
    onView: (CalendarEventDto) -> Unit
) {
    val scrollState = rememberScrollState()
    val minZoom = 0.45f
    val maxZoom = 2.2f
    var zoomLevel by remember { mutableFloatStateOf(minZoom) }

    val hourHeight = (86f * zoomLevel).dp
    val totalHeight = hourHeight * 24

    val earliest = events.minOfOrNull { eventStartMinutes(it) } ?: (9 * 60)
    val targetMinutes = if (earliest < 9 * 60) earliest else 9 * 60

    LaunchedEffect(events) {
        val targetPx = (targetMinutes / 60f) * hourHeight.value
        scrollState.scrollTo(targetPx.toInt().coerceAtLeast(0))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 420.dp, max = 680.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    var prevDistance: Float? = null

                    do {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }

                        if (pressed.size >= 2) {
                            val p1 = pressed[0].position
                            val p2 = pressed[1].position
                            val dx = p1.x - p2.x
                            val dy = p1.y - p2.y
                            val distance = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)

                            val old = prevDistance
                            if (old != null) {
                                val rawZoom = distance / old
                                // Clamp per-frame jump so same-hand gestures do not spike to max.
                                val smoothZoom = rawZoom.coerceIn(0.90f, 1.10f)
                                if (smoothZoom.isFinite() && smoothZoom > 0f && smoothZoom != 1f) {
                                    zoomLevel = (zoomLevel * smoothZoom).coerceIn(minZoom, maxZoom)
                                }
                            }

                            prevDistance = distance
                            event.changes.forEach { if (it.pressed) it.consume() }
                        } else {
                            prevDistance = null
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .verticalScroll(scrollState)
    ) {
        Column(modifier = Modifier.width(56.dp)) {
            for (hour in 0..23) {
                Box(
                    modifier = Modifier
                        .height(hourHeight)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.TopEnd
                ) {
                    Text(
                        text = String.format("%02d:00", hour),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(top = 2.dp, end = 6.dp)
                    )
                }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .height(totalHeight)
        ) {
            val laneGap = 3.dp
            val horizontalInset = 6.dp
            val availableWidth = this.maxWidth

            Column(modifier = Modifier.fillMaxSize()) {
                repeat(24) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(hourHeight)
                    ) {
                        HorizontalDivider(modifier = Modifier.align(Alignment.TopCenter))
                    }
                }
            }

            val placements = buildTimelinePlacements(events)
            placements.forEach { placement ->
                val evt = placement.event
                val start = eventStartMinutes(evt)
                val end = eventEndMinutes(evt).coerceAtMost(24 * 60)
                val dur = (end - start).coerceAtLeast(30)
                val topDp = (start / 60f) * hourHeight.value
                val heightDp = ((dur / 60f) * hourHeight.value).coerceAtLeast(46f)
                val totalCols = placement.columnsInGroup.coerceAtLeast(1)
                val cols = totalCols
                val laneWidth = ((availableWidth - (horizontalInset * 2) - laneGap * (cols - 1)).coerceAtLeast(24.dp)) / cols
                val laneStart = horizontalInset + (laneWidth + laneGap) * placement.column

                Card(
                    modifier = Modifier
                        .offset(y = topDp.dp)
                        .offset(x = laneStart)
                        .width(laneWidth)
                        .height(heightDp.dp)
                        .clickable { onView(evt) },
                    colors = CardDefaults.cardColors(
                        containerColor = calendarColorForName(evt.meta?.colorName)
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        val byHour = evt.meta?.tripType.equals("by hour", ignoreCase = true) || evt.meta?.tripType.equals("by_hour", ignoreCase = true)
                        val startTimeText = evt.meta?.startTime?.ifBlank { isoToLocalHm(evt.start) }.orEmpty()
                        val endTimeText = evt.meta?.endTime?.ifBlank { isoToLocalHm(evt.end) }.orEmpty()
                        val timeText = if (byHour) {
                            if (endTimeText.isNotBlank()) "$startTimeText - $endTimeText" else startTimeText.ifBlank { "-" }
                        } else {
                            if (startTimeText.isNotBlank()) "Pickup time: $startTimeText" else "-"
                        }
                        Text(
                            text = timeText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        val route = routeChain(evt.meta).joinToString(" - ")
                        val client = displayClientName(evt.meta, evt.title)
                        val cars = normalizedCarCount(evt.meta?.carCount)
                        val baseTitle = buildString {
                            append(route.ifBlank { evt.title })
                            if (client.isNotBlank()) append(" ($client)")
                        }
                        Text(
                            text = buildAnnotatedString {
                                append(baseTitle)
                                if (cars > 1) {
                                    append(" ")
                                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                                        append("x${cars} Vans")
                                    }
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2
                        )
                    }
                }
            }
        }
    }
}

/* ---------- Event card (daily list) ---------- */

/**
 * Card for a single event in the daily list.
 * Colors show own vs outsourced vs cancelled.
 */
@Composable
private fun EventCard(
    event: CalendarEventDto,
    onClick: () -> Unit
) {
    val meta = event.meta
    val status = meta?.status.orEmpty()
    val isWebsite = meta?.calendarId == "website"
    val isCancelled = event.isCancelled || status.equals("cancelled", ignoreCase = true)
    val isConfirmed = status.equals("confirmed", ignoreCase = true)
    val containerColor = when {
        isCancelled -> calendarColorForName("Grey")
        !meta?.colorName.isNullOrBlank() -> calendarColorForName(meta?.colorName)
        isConfirmed -> Color(0xFFA5D6A7)
        isWebsite -> Color(0xFFFFF9C4)
        else -> Color(0xFFF2F2F2)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = containerColor
        )
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            val startHm = isoToLocalHm(event.start).ifBlank { meta?.startTime.orEmpty() }
            val endHm = isoToLocalHm(event.end).ifBlank { meta?.endTime.orEmpty() }
            val timeRange = buildString {
                if (startHm.isNotBlank()) append(startHm)
                if (endHm.isNotBlank()) {
                    if (isNotEmpty()) append(" - ")
                    append(endHm)
                }
            }

            Text(
                text = if (timeRange.isBlank())
                    stringResource(id = R.string.calendar_time_not_set)
                else
                    timeRange,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold
            )

            val driver = meta?.driver.orEmpty()
            val car = meta?.carPlate.orEmpty()
            val driverCar = buildString {
                if (driver.isNotBlank()) append(driver)
                if (car.isNotBlank()) {
                    if (isNotEmpty()) append("  •  ")
                    append(car)
                }
            }
            Text(
                text = if (driverCar.isBlank())
                    stringResource(id = R.string.calendar_driver_car_not_set)
                else
                    driverCar,
                style = MaterialTheme.typography.bodySmall
            )

            val clientLine = buildString {
                val c = meta?.clientName.orEmpty()
                val p = meta?.clientPhone.orEmpty()
                if (c.isNotBlank()) append(c)
                if (p.isNotBlank()) {
                    if (isNotEmpty()) append(" | ")
                    append(p)
                }
            }

            if (clientLine.isNotBlank()) {
                Text(
                    text = clientLine,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            val routeLine = buildString {
                val pickup = meta?.pickup.orEmpty()
                val dropoff = meta?.dropoff.orEmpty()
                val startLoc = meta?.startLocation.orEmpty()
                if (pickup.isNotBlank()) append(pickup)
                if (dropoff.isNotBlank()) {
                    if (isNotEmpty()) append(" → ")
                    append(dropoff)
                } else if (startLoc.isNotBlank()) {
                    if (isNotEmpty()) append(" - ")
                    append(startLoc)
                }
            }
            if (routeLine.isNotBlank()) {
                Text(
                    text = routeLine,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            if (!meta?.notes.isNullOrBlank()) {
                Text(
                    text = stringResource(id = R.string.calendar_event_notes, meta!!.notes!!),
                    style = MaterialTheme.typography.bodySmall
                )
            }

            when {
                isCancelled -> Text(
                    text = stringResource(id = R.string.calendar_badge_cancelled),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
                isWebsite -> Text(
                    text = stringResource(id = R.string.calendar_badge_website),
                    style = MaterialTheme.typography.labelMedium
                )
                else -> Text(
                    text = stringResource(id = R.string.calendar_badge_own_car),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

/* ---------- View dialog (read only) ---------- */

/**
 * VIEW dialog (read-only details + Edit button).
 */
@Composable
private fun BookingViewDialog(
    event: CalendarEventDto,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onEdit: () -> Unit
) {
    val meta = event.meta
    var showAllAudit by remember { mutableStateOf(false) }
    val storedLiveArrival = meta?.flightLiveArrivalTime.orEmpty()
    val storedLiveUpdatedAt = meta?.flightLiveArrivalUpdatedAt.orEmpty()
    val storedLiveStatus = meta?.flightLiveStatus.orEmpty()
    val storedPunctuality = meta?.flightLivePunctuality.orEmpty().trim().uppercase()
    val liveArrivalDisplay = formatLiveArrivalForUi(storedLiveArrival)
    val liveUpdatedDisplay = formatLiveArrivalForUi(storedLiveUpdatedAt)

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = {
            Row {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDelete) {
                        Text(
                            text = stringResource(id = R.string.calendar_booking_delete),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Row {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(id = R.string.calendar_close))
                        }
                        TextButton(onClick = onEdit) {
                            Text(stringResource(id = R.string.calendar_edit))
                        }
                    }
                }
            }
        },
        title = {
            val calLabel = when (meta?.calendarId) {
                "website" -> stringResource(id = R.string.calendar_website)
                "main", null, "" -> stringResource(id = R.string.calendar_main)
                else -> meta?.calendarId ?: stringResource(id = R.string.calendar_main)
            }
            Column {
                Text(stringResource(id = R.string.calendar_booking_title))
                Text(
                    stringResource(id = R.string.calendar_field_calendar, calLabel),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                val dateText = meta?.date ?: event.start.take(10)
                val cars = normalizedCarCount(meta?.carCount)
                val byHour = meta?.tripType.equals("by hour", ignoreCase = true) || meta?.tripType.equals("by_hour", ignoreCase = true)
                val startTimeText = meta?.startTime.orEmpty()
                val endTimeText = meta?.endTime.orEmpty()
                val pickupText = pickupDisplay(meta).ifBlank { "-" }
                val addLocationText = meta?.extraStops?.filter { it.isNotBlank() }.orEmpty()
                val dropText = meta?.dropoff.orEmpty().ifBlank { "-" }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Date: $dateText", fontWeight = FontWeight.Bold)
                    if (cars > 1) {
                        Text(
                            text = " (${cars}x Vans)",
                            fontWeight = FontWeight.Bold,
                            color = Color.Red
                        )
                    }
                }
                val timeLabel = if (byHour) {
                    if (endTimeText.isNotBlank()) "$startTimeText - $endTimeText" else startTimeText.ifBlank { "-" }
                } else {
                    if (startTimeText.isNotBlank()) "Pickup time: $startTimeText" else "-"
                }
                Text("Time: $timeLabel", fontWeight = FontWeight.Bold)
                Text("Pick up location: $pickupText", fontWeight = FontWeight.Bold)
                if (addLocationText.isNotEmpty()) {
                    Text("Add location: ${addLocationText.joinToString(" -> ")}", fontWeight = FontWeight.Bold)
                }
                Text("Drop off location: $dropText", fontWeight = FontWeight.Bold)
                if (!meta?.flightNo.isNullOrBlank()) {
                    Text("Flight no.: ${meta?.flightNo}", fontWeight = FontWeight.Bold)
                }
                if (meta?.isAirportTransfer == true) {
                    Spacer(Modifier.height(6.dp))
                    val hasLiveInfo = storedLiveArrival.isNotBlank() || storedLiveUpdatedAt.isNotBlank()
                    if (hasLiveInfo) {
                        val arrivedCompleted = storedLiveStatus.equals("Arrived", ignoreCase = true)
                        val arrivedColor = Color(0xFF2E7D32)
                        val liveLineColor = if (arrivedCompleted) arrivedColor else Color.Red
                        val updatedLineColor = if (arrivedCompleted) arrivedColor else Color(0xFFB39DDB)
                        val arrivalCore = liveArrivalDisplay.ifBlank { storedLiveArrival }
                        val arrivalLabel = when {
                            arrivedCompleted && arrivalCore.isNotBlank() -> "Arrived $arrivalCore"
                            arrivedCompleted -> "Arrived"
                            storedPunctuality.isNotBlank() -> "$storedPunctuality $arrivalCore"
                            else -> arrivalCore
                        }
                        if (storedLiveArrival.isNotBlank()) {
                            Text(
                                "Live Arrival time: $arrivalLabel",
                                color = liveLineColor,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            "Updated: ${liveUpdatedDisplay.ifBlank { storedLiveUpdatedAt.ifBlank { "no data" } }}",
                            color = updatedLineColor
                        )
                    } else {
                        Text(
                            "Live Arrival time: no data",
                            color = Color.Red,
                            fontWeight = FontWeight.Bold
                        )
                        if (!meta?.flightLiveNoDataReason.isNullOrBlank()) {
                            Text(
                                "Reason: ${meta?.flightLiveNoDataReason}",
                                color = Color.Red
                            )
                        }
                        if (!meta?.flightLiveLastError.isNullOrBlank()) {
                            Text(
                                "Error: ${meta?.flightLiveLastError}",
                                color = Color.Red
                            )
                        }
                    }
                }
                Text("Client or Referral: ${meta?.clientName ?: "-"}")
                Text("Price: ${listOfNotNull(meta?.price, meta?.priceCurrency).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "-" }}")

                Text("Airport transfer: ${if (meta?.isAirportTransfer == true) "Yes" else "No"}")
                Text("Booking color: ${meta?.colorName ?: "-"}")
                Text("Source: ${meta?.bookingSource ?: "-"}")
                Text("Payment: ${meta?.paymentStatus ?: "-"}")
                if (!meta?.notes.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(id = R.string.calendar_field_notes_label))
                    Text(meta!!.notes!!)
                }

                val audit = meta?.auditHistory.orEmpty()
                if (audit.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("History", fontWeight = FontWeight.SemiBold)
                    val lines = if (showAllAudit || audit.size <= 3) audit else audit.takeLast(3)
                    lines.forEach { line ->
                        Text("- $line", style = MaterialTheme.typography.bodySmall)
                    }
                    if (audit.size > 3) {
                        TextButton(onClick = { showAllAudit = !showAllAudit }) {
                            Text(if (showAllAudit) "Show less" else "Show more")
                        }
                    }
                }
            }
        }
    )
}

/* ---------- Edit dialog (form) ---------- */

/**
 * EDIT dialog: form with Save / Cancel / Delete (existing only).
 * When isSaving = true, ALL inputs are disabled/greyed out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookingEditDialog(
    initialDateStr: String,
    carOptions: List<String>,
    driverOptions: List<String>,
    clientOptions: List<String>,
    editorNickname: String,
    existingEvent: CalendarEventDto?,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (CalendarBookingRequest) -> Unit,
    onRequestDelete: () -> Unit
) {
    val meta = existingEvent?.meta

    var date by remember { mutableStateOf(meta?.date ?: initialDateStr) }
    var ownOrOutsource by remember { mutableStateOf(meta?.ownOrOutsource ?: "own") }
    var tripType by remember { mutableStateOf(meta?.tripType ?: "one way") }
    var startTime by remember { mutableStateOf(meta?.startTime ?: "") }
    var endTime by remember { mutableStateOf(meta?.endTime ?: "") }
    var carPlate by remember { mutableStateOf(meta?.carPlate ?: "") }
    var driver by remember { mutableStateOf(meta?.driver ?: "") }
    var pickup by remember { mutableStateOf(meta?.pickup ?: "") }
    var dropoff by remember { mutableStateOf(meta?.dropoff ?: "") }
    var clientName by remember { mutableStateOf(meta?.clientName ?: "") }
    var clientPhone by remember { mutableStateOf(meta?.clientPhone ?: "") }
    var notes by remember { mutableStateOf(meta?.notes ?: "") }
    var price by remember { mutableStateOf(meta?.price ?: "") }
    var priceCurrency by remember { mutableStateOf(meta?.priceCurrency ?: "HKD") }
    var carCountInput by remember { mutableStateOf(normalizedCarCount(meta?.carCount).toString()) }
    var bookingSource by remember { mutableStateOf(meta?.bookingSource ?: bookingSourceOptions.first()) }
    var paymentStatus by remember { mutableStateOf(meta?.paymentStatus ?: "Not Paid") }
    var isAirportTransfer by remember { mutableStateOf(meta?.isAirportTransfer == true) }
    var flightNo by remember { mutableStateOf(meta?.flightNo ?: "") }
    var pickupAirportLocation by remember { mutableStateOf(meta?.pickupAirportLocation ?: "") }
    var colorName by remember { mutableStateOf(meta?.colorName ?: "Blue") }
    val extraStops = remember {
        mutableStateListOf<String>().apply {
            addAll(meta?.extraStops?.filter { it.isNotBlank() } ?: emptyList())
        }
    }
    var calendarId by remember { mutableStateOf(meta?.calendarId ?: "main") }

    val ownOutOptions = listOf("own", "outsourced")
    val calendarOptions = listOf(
        "main" to "Transpolink App Calendar",
        "website" to "Website Calendar"
    )

    // new state for time picker
    var showTimePicker by remember { mutableStateOf(false) }
    var isSelectingStartTime by remember { mutableStateOf(true) }

    val scrollState = rememberScrollState()

    var expandedOwn by remember { mutableStateOf(false) }
    var expandedCar by remember { mutableStateOf(false) }
    var expandedDriver by remember { mutableStateOf(false) }
    var expandedCalendar by remember { mutableStateOf(false) }
    var expandedClient by remember { mutableStateOf(false) }
    var expandedSource by remember { mutableStateOf(false) }
    var expandedPayment by remember { mutableStateOf(false) }
    var expandedCurrency by remember { mutableStateOf(false) }
    var expandedColor by remember { mutableStateOf(false) }
    var expandedCarCount by remember { mutableStateOf(false) }

    val filteredClientOptions = remember(clientOptions, clientName) {
        val q = normalizeCalendarSearchText(clientName)
        if (q.isEmpty()) clientOptions
        else clientOptions.filter { normalizeCalendarSearchText(it).contains(q) }
    }

    val filteredDriverOptions = remember(driverOptions, driver) {
        val q = normalizeCalendarSearchText(driver)
        if (q.isEmpty()) driverOptions
        else driverOptions.filter { normalizeCalendarSearchText(it).contains(q) }
    }

    AlertDialog(
        onDismissRequest = {
            if (!isSaving) onDismiss()
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (date.isNotBlank() && !isSaving) {
                        val req = CalendarBookingRequest(
                            eventId = existingEvent?.id,
                            date = date,
                            ownOrOutsource = ownOrOutsource,
                            tripType = tripType,
                            startTime = startTime.ifBlank { null },
                            endTime = endTime.ifBlank { null },
                            carPlate = carPlate.ifBlank { null },
                            driver = driver.ifBlank { null },
                            pickup = pickup.ifBlank { null },
                            dropoff = dropoff.ifBlank { null },
                            startLocation = null,
                            clientName = clientName.ifBlank { null },
                            clientPhone = clientPhone.ifBlank { null },
                            notes = notes.ifBlank { null },
                            status = meta?.status,
                            price = price.ifBlank { null },
                            priceCurrency = priceCurrency,
                            carCount = carCountInput.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                            bookingSource = bookingSource,
                            paymentStatus = paymentStatus,
                            isAirportTransfer = isAirportTransfer,
                            flightNo = flightNo.ifBlank { null },
                            pickupAirportLocation = pickupAirportLocation.ifBlank { null },
                            extraStops = extraStops.filter { it.isNotBlank() },
                            colorName = colorName,
                            editorNickname = editorNickname,
                            calendarId = calendarId
                        )
                        onSave(req)
                    }
                },
                enabled = !isSaving
            ) {
                Text(stringResource(id = R.string.calendar_booking_save))
            }
        },
        dismissButton = {
            Row {
                if (existingEvent != null) {
                    TextButton(
                        onClick = { if (!isSaving) onRequestDelete() },
                        enabled = !isSaving
                    ) {
                        Text(
                            stringResource(id = R.string.calendar_booking_delete),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                TextButton(
                    onClick = { if (!isSaving) onDismiss() },
                    enabled = !isSaving
                ) {
                    Text(stringResource(id = R.string.calendar_booking_cancel))
                }
            }
        },
        title = {
            Text(
                if (existingEvent == null)
                    stringResource(id = R.string.calendar_booking_new_title)
                else
                    stringResource(id = R.string.calendar_booking_edit_title)
            )
        },
        text = {
            Box(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .alpha(if (isSaving) 0.45f else 1f)
                ) {

                // Calendar selector
                ExposedDropdownMenuBox(
                    expanded = expandedCalendar,
                    onExpandedChange = {
                        if (!isSaving) expandedCalendar = !expandedCalendar
                    }
                ) {
                    val currentLabel = calendarOptions.firstOrNull { it.first == calendarId }?.second
                        ?: stringResource(id = R.string.calendar_main)

                    OutlinedTextField(
                        value = currentLabel,
                        onValueChange = { },
                        label = { Text(stringResource(id = R.string.calendar_select_calendar)) },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth(),
                        readOnly = true,
                        enabled = !isSaving,
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedCalendar) },
                        colors = ExposedDropdownMenuDefaults.textFieldColors()
                    )
                    ExposedDropdownMenu(
                        expanded = expandedCalendar,
                        onDismissRequest = { expandedCalendar = false }
                    ) {
                        calendarOptions.forEach { opt ->
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(opt.second) },
                                onClick = {
                                    calendarId = opt.first
                                    expandedCalendar = false
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                DatePickerTextField(
                    label = stringResource(id = R.string.calendar_edit_date),
                    dateText = date,
                    onDateChange = { date = it },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(8.dp))


                // Own / Outsourced
                ExposedDropdownMenuBox(
                    expanded = expandedOwn,
                    onExpandedChange = {
                        if (!isSaving) expandedOwn = !expandedOwn
                    }
                ) {
                    val ownLabel = if (ownOrOutsource == "own")
                        stringResource(id = R.string.calendar_ownership_own)
                    else
                        stringResource(id = R.string.calendar_ownership_outsourced)

                    OutlinedTextField(
                        value = ownLabel,
                        onValueChange = { },
                        label = { Text(stringResource(id = R.string.calendar_edit_ownership_label)) },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth(),
                        readOnly = true,
                        enabled = !isSaving,
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedOwn) },
                        colors = ExposedDropdownMenuDefaults.textFieldColors()
                    )
                    ExposedDropdownMenu(
                        expanded = expandedOwn,
                        onDismissRequest = { expandedOwn = false }
                    ) {
                        ownOutOptions.forEach { opt ->
                            val label = if (opt == "own")
                                stringResource(id = R.string.calendar_ownership_own)
                            else
                                stringResource(id = R.string.calendar_ownership_outsourced)
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(label) },
                                onClick = {
                                    ownOrOutsource = opt
                                    expandedOwn = false
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                val isByHour = tripType.equals("by hour", ignoreCase = true) ||
                    tripType.equals("by_hour", ignoreCase = true)
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(id = R.string.calendar_by_hour_label))
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = isByHour,
                        onCheckedChange = { checked ->
                            if (!isSaving) {
                                tripType = if (checked) "by hour" else "one way"
                                if (!checked) endTime = ""
                            }
                        },
                        enabled = !isSaving
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (isByHour) stringResource(id = R.string.calendar_yes) else stringResource(id = R.string.calendar_no),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                Spacer(Modifier.height(8.dp))


                // Start time: wrapper Box handles clicks
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !isSaving) {
                            if (!isSaving) {
                                isSelectingStartTime = true
                                showTimePicker = true
                            }
                        }
                ) {
                    OutlinedTextField(
                        value = startTime,
                        onValueChange = {},
                        label = { Text(stringResource(id = R.string.calendar_edit_start_time)) },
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

                if (isByHour) {
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isSaving) {
                                if (!isSaving) {
                                    isSelectingStartTime = false
                                    showTimePicker = true
                                }
                            }
                    ) {
                        OutlinedTextField(
                            value = endTime,
                            onValueChange = {},
                            label = { Text(stringResource(id = R.string.calendar_edit_end_time)) },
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

                Spacer(Modifier.height(8.dp))

                // Service type intentionally hidden in UI per latest requirement.


                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = isAirportTransfer,
                        onCheckedChange = { if (!isSaving) isAirportTransfer = it },
                        enabled = !isSaving
                    )
                    Text(stringResource(id = R.string.calendar_airport_transfer))
                }

                if (isAirportTransfer) {
                    OutlinedTextField(
                        value = flightNo,
                        onValueChange = { flightNo = it },
                        label = { Text(stringResource(id = R.string.calendar_flight_no_label)) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isSaving
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = pickupAirportLocation,
                        onValueChange = { pickupAirportLocation = it },
                        label = { Text(stringResource(id = R.string.calendar_pickup_airport_location_label)) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isSaving
                    )
                } else {
                    OutlinedTextField(
                        value = pickup,
                        onValueChange = { pickup = it },
                        label = { Text(stringResource(id = R.string.calendar_edit_pickup)) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isSaving
                    )
                }

                Spacer(Modifier.height(8.dp))

                extraStops.forEachIndexed { index, stop ->
                    OutlinedTextField(
                        value = stop,
                        onValueChange = { extraStops[index] = it },
                        label = { Text(stringResource(id = R.string.calendar_stop_label, index + 1)) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isSaving,
                        trailingIcon = {
                            TextButton(onClick = { if (!isSaving) extraStops.removeAt(index) }) {
                                Text(stringResource(id = R.string.calendar_remove))
                            }
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { if (!isSaving) extraStops.add("") }, enabled = !isSaving) {
                        Icon(imageVector = Icons.Filled.Add, contentDescription = stringResource(id = R.string.calendar_add_stop))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(id = R.string.calendar_add_stop))
                    }
                }

                OutlinedTextField(
                    value = dropoff,
                    onValueChange = { dropoff = it },
                    label = { Text(stringResource(id = R.string.calendar_last_dropoff_destination_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isSaving
                )

                Spacer(Modifier.height(8.dp))

                ExposedDropdownMenuBox(
                    expanded = expandedCarCount,
                    onExpandedChange = {
                        if (!isSaving) expandedCarCount = !expandedCarCount
                    }
                ) {
                    OutlinedTextField(
                        value = carCountInput,
                        onValueChange = {
                            if (!isSaving) {
                                carCountInput = it.filter { ch -> ch.isDigit() }.take(3)
                            }
                        },
                        label = { Text(stringResource(id = R.string.calendar_car_count_label)) },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth(),
                        enabled = !isSaving,
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedCarCount) }
                    )
                    ExposedDropdownMenu(
                        expanded = expandedCarCount,
                        onDismissRequest = { expandedCarCount = false }
                    ) {
                        (1..10).forEach { count ->
                            DropdownMenuItem(
                                text = { Text(count.toString()) },
                                onClick = {
                                    carCountInput = count.toString()
                                    expandedCarCount = false
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                ExposedDropdownMenuBox(
                    expanded = expandedCar,
                    onExpandedChange = {
                        if (!isSaving) expandedCar = !expandedCar
                    }
                ) {
                    OutlinedTextField(
                        value = carPlate,
                        onValueChange = { carPlate = it },
                        label = { Text(stringResource(id = R.string.calendar_edit_car_plate)) },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth(),
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedCar) },
                        enabled = !isSaving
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
                    onExpandedChange = {
                        if (!isSaving) expandedDriver = !expandedDriver
                    }
                ) {
                    OutlinedTextField(
                        value = driver,
                        onValueChange = { driver = it },
                        label = { Text(stringResource(id = R.string.calendar_edit_driver)) },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth(),
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedDriver) },
                        enabled = !isSaving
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
                    onExpandedChange = {
                        if (!isSaving) expandedClient = !expandedClient
                    }
                ) {
                    OutlinedTextField(
                        value = clientName,
                        onValueChange = {
                            clientName = it
                            if (!expandedClient && !isSaving) expandedClient = true
                        },
                        label = { Text(stringResource(id = R.string.calendar_client_or_referral_label)) },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth(),
                        enabled = !isSaving,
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
                                    clientName = name
                                    expandedClient = false
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                ExposedDropdownMenuBox(
                    expanded = expandedColor,
                    onExpandedChange = {
                        if (!isSaving) expandedColor = !expandedColor
                    }
                ) {
                    val colorLabel = bookingColorOptions.firstOrNull { it.first == colorName }
                        ?.let { "${it.first} (${it.second})" }
                        ?: colorName
                    OutlinedTextField(
                        value = colorLabel,
                        onValueChange = { },
                        label = { Text(stringResource(id = R.string.calendar_booking_color_label)) },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth(),
                        readOnly = true,
                        enabled = !isSaving,
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 26.dp, height = 12.dp)
                                        .background(calendarColorForName(colorName), RoundedCornerShape(2.dp))
                                )
                                ExposedDropdownMenuDefaults.TrailingIcon(expandedColor)
                            }
                        },
                        colors = ExposedDropdownMenuDefaults.textFieldColors()
                    )
                    ExposedDropdownMenu(
                        expanded = expandedColor,
                        onDismissRequest = { expandedColor = false }
                    ) {
                        bookingColorOptions.forEach { opt ->
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("${opt.first} (${opt.second})")
                                        Spacer(Modifier.weight(1f))
                                        Box(
                                            modifier = Modifier
                                                .size(width = 26.dp, height = 12.dp)
                                                .background(calendarColorForName(opt.first), RoundedCornerShape(2.dp))
                                        )
                                    }
                                },
                                onClick = {
                                    colorName = opt.first
                                    expandedColor = false
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))


                ExposedDropdownMenuBox(
                    expanded = expandedSource,
                    onExpandedChange = {
                        if (!isSaving) expandedSource = !expandedSource
                    }
                ) {
                    OutlinedTextField(
                        value = bookingSource,
                        onValueChange = { },
                        label = { Text(stringResource(id = R.string.calendar_booking_source_label)) },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth(),
                        readOnly = true,
                        enabled = !isSaving,
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedSource) },
                        colors = ExposedDropdownMenuDefaults.textFieldColors()
                    )
                    ExposedDropdownMenu(
                        expanded = expandedSource,
                        onDismissRequest = { expandedSource = false }
                    ) {
                        bookingSourceOptions.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option) },
                                onClick = {
                                    bookingSource = option
                                    expandedSource = false
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                ExposedDropdownMenuBox(
                    expanded = expandedPayment,
                    onExpandedChange = {
                        if (!isSaving) expandedPayment = !expandedPayment
                    }
                ) {
                    OutlinedTextField(
                        value = paymentStatus,
                        onValueChange = { },
                        label = { Text(stringResource(id = R.string.calendar_payment_status_label)) },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth(),
                        readOnly = true,
                        enabled = !isSaving,
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedPayment) },
                        colors = ExposedDropdownMenuDefaults.textFieldColors()
                    )
                    ExposedDropdownMenu(
                        expanded = expandedPayment,
                        onDismissRequest = { expandedPayment = false }
                    ) {
                        paymentStatusOptions.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option) },
                                onClick = {
                                    paymentStatus = option
                                    expandedPayment = false
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                ExposedDropdownMenuBox(
                    expanded = expandedCurrency,
                    onExpandedChange = {
                        if (!isSaving) expandedCurrency = !expandedCurrency
                    }
                ) {
                    OutlinedTextField(
                        value = priceCurrency,
                        onValueChange = { },
                        label = { Text(stringResource(id = R.string.calendar_price_currency_label)) },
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
                        priceCurrencyOptions.forEach { curr ->
                            DropdownMenuItem(
                                text = { Text(curr) },
                                onClick = {
                                    priceCurrency = curr
                                    expandedCurrency = false
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = price,
                    onValueChange = { price = it },
                    label = { Text(stringResource(id = R.string.calendar_price_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isSaving
                )

                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text(stringResource(id = R.string.calendar_edit_notes)) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isSaving
                )
                }

                if (isSaving) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clickable(enabled = true, onClick = {})
                    )
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
            }
        }
    )

    // show wheel dialog when needed
    if (showTimePicker) {
        val base = if (isSelectingStartTime) startTime else endTime
        val (initHour, initMinute) = parseTimeOrNull(base) ?: (8 to 0)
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
                stringResource(id = R.string.calendar_edit_start_time)
            else
                stringResource(id = R.string.calendar_edit_end_time)
        )
    }
}

/* ---------- Delete confirm dialog ---------- */

/**
 * DELETE confirm dialog with a 5-second delayed red button.
 */
@Composable
private fun DeleteConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    var secondsLeft by remember { mutableStateOf(5) }

    LaunchedEffect(Unit) {
        secondsLeft = 5
        while (secondsLeft > 0) {
            delay(1000)
            secondsLeft--
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = { if (secondsLeft <= 0) onConfirm() },
                enabled = secondsLeft <= 0
            ) {
                val base = stringResource(id = R.string.calendar_delete_button)
                Text(
                    text = if (secondsLeft > 0) "$base ($secondsLeft)" else base,
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(id = R.string.calendar_cancel_button))
            }
        },
        title = { Text(stringResource(id = R.string.calendar_delete_title)) },
        text = {
            Text(stringResource(id = R.string.calendar_delete_message))
        }
    )
}

@Composable
fun CalendarEventCard(
    event: CalendarEventDto,
    onView: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val meta = event.meta
    val status = meta?.status.orEmpty()
    val isWebsite = meta?.calendarId == "website"
    val isCancelled = event.isCancelled || status.equals("cancelled", ignoreCase = true)
    val isConfirmed = status.equals("confirmed", ignoreCase = true)
    val containerColor = when {
        isCancelled -> MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
        isConfirmed -> Color(0xFFA5D6A7) // light green when confirmed
        isWebsite -> Color(0xFFFFF9C4)   // light yellow for website calendar
        else -> Color(0xFFF2F2F2)        // light grey for Transpolink bookings
    }

    Card(
        modifier = Modifier
            .fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        border = if (event.isHoliday) BorderStroke(1.dp, Color.Red) else null,
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = buildAnnotatedString {
                    val route = routeChain(meta).joinToString(" - ").ifBlank { event.title }
                    val client = displayClientName(meta, event.title)
                    append(route)
                    if (client.isNotBlank()) append(" ($client)")
                    val cars = normalizedCarCount(meta?.carCount)
                    if (cars > 1) {
                        append(" ")
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                            append("x${cars} Vans")
                        }
                    }
                },
                style = MaterialTheme.typography.titleMedium,
                color = if (event.isHoliday) Color.Red else Color.Unspecified
            )

            val start = isoToLocalHm(event.start)
            val end = isoToLocalHm(event.end)
            Text(
                text = stringResource(id = R.string.calendar_event_time, start, end),
                style = MaterialTheme.typography.bodySmall
            )

            val meta = event.meta

            if (!meta?.carPlate.isNullOrBlank()) {
                Text(
                    text = stringResource(id = R.string.calendar_event_car, meta.carPlate!!),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (!meta?.driver.isNullOrBlank()) {
                Text(
                    text = stringResource(id = R.string.calendar_event_driver, meta.driver!!),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (!meta?.bookingSource.isNullOrBlank()) {
                Text(
                    text = stringResource(id = R.string.calendar_source_prefix, meta.bookingSource!!),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (!meta?.paymentStatus.isNullOrBlank()) {
                Text(
                    text = stringResource(id = R.string.calendar_payment_prefix, meta.paymentStatus!!),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (meta?.isAirportTransfer == true) {
                val airportLine = listOfNotNull(
                    meta.flightNo?.takeIf { it.isNotBlank() }?.let { stringResource(id = R.string.calendar_flight_prefix, it) },
                    meta.pickupAirportLocation?.takeIf { it.isNotBlank() }
                ).joinToString(" - ")
                if (airportLine.isNotBlank()) {
                    Text(text = airportLine, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (!meta?.notes.isNullOrBlank()) {
                Text(
                    text = stringResource(id = R.string.calendar_event_notes, meta.notes!!),
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onView) { Text(stringResource(id = R.string.calendar_view)) }
                Spacer(Modifier.width(4.dp))
                TextButton(onClick = onEdit) { Text(stringResource(id = R.string.calendar_edit)) }
                Spacer(Modifier.width(4.dp))
                TextButton(onClick = onDelete) { Text(stringResource(id = R.string.calendar_booking_delete)) }
            }
        }
    }
}

private fun isoToLocalHm(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val odt = OffsetDateTime.parse(iso)
            odt.atZoneSameInstant(ZoneId.systemDefault()).toLocalTime()
                .format(DateTimeFormatter.ofPattern("HH:mm"))
        } else {
            // Fallback: take time portion if present
            val idxT = iso.indexOf('T')
            if (idxT >= 0 && iso.length >= idxT + 5) iso.substring(idxT + 1, idxT + 6) else ""
        }
    } catch (_: Exception) {
        ""
    }
}
