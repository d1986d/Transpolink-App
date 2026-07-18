package com.transpolink.logs

import org.json.JSONArray
import org.json.JSONObject

private fun jsonArrayToStringList(value: JSONArray?): List<String> {
    if (value == null) return emptyList()
    val out = mutableListOf<String>()
    for (i in 0 until value.length()) {
        val item = value.optString(i, "").trim()
        if (item.isNotEmpty()) out.add(item)
    }
    return out
}

private fun JSONObject.optNullableString(key: String): String? {
    if (!has(key) || isNull(key)) return null
    return optString(key, "").ifBlank { null }
}

// Separate token for calendar file (same value as in MainActivity)
private const val CALENDAR_API_TOKEN = "Abcd1234"

/**
 * List calendar events between dateFrom and dateTo (inclusive).
 * date format: "YYYY-MM-DD"
 */
suspend fun apiCalendarList(
    dateFrom: String,
    dateTo: String = dateFrom,
    includeHolidays: Boolean = false
): List<CalendarEventDto> {

    // Build request body
    val payload = JSONObject().apply {
        put("token", CALENDAR_API_TOKEN)
        put("type", "calendar")
        put("mode", "list")
        put("dateFrom", dateFrom)
        put("dateTo", dateTo)
        put("includeHolidays", includeHolidays)
    }

    // Use your existing HTTP helper from MainActivity.kt
    val (ok, body) = sendToGoogleSheet(payload)
    if (!ok) {
        throw Exception("Calendar list API error: $body")
    }

    val obj = JSONObject(body)
    if (!obj.optBoolean("ok", false)) {
        throw Exception(obj.optString("error", "Unknown error from calendar list"))
    }

    val eventsJson = obj.optJSONArray("events") ?: JSONArray()
    val events = mutableListOf<CalendarEventDto>()

    for (i in 0 until eventsJson.length()) {
        val e = eventsJson.getJSONObject(i)

        val metaObj = e.optJSONObject("meta")
        val meta = metaObj?.let {
            CalendarMeta(
                ownOrOutsource = it.optNullableString("ownOrOutsource"),
                date = it.optNullableString("date"),
                tripType = it.optNullableString("tripType"),
                startTime = it.optNullableString("startTime"),
                endTime = it.optNullableString("endTime"),
                carPlate = it.optNullableString("carPlate"),
                driver = it.optNullableString("driver"),
                pickup = it.optNullableString("pickup"),
                dropoff = it.optNullableString("dropoff"),
                startLocation = it.optNullableString("startLocation"),
                clientName = it.optNullableString("clientName"),
                clientPhone = it.optNullableString("clientPhone"),
                notes = it.optNullableString("notes"),
                status = it.optNullableString("status"),
                price = it.optNullableString("price"),
                priceCurrency = it.optNullableString("priceCurrency"),
                carCount = if (it.has("carCount")) it.optInt("carCount", 1) else null,
                bookingSource = it.optNullableString("bookingSource"),
                paymentStatus = it.optNullableString("paymentStatus"),
                isAirportTransfer = if (it.has("isAirportTransfer")) it.optBoolean("isAirportTransfer") else null,
                flightNo = it.optNullableString("flightNo"),
                flightLiveArrivalTime = it.optNullableString("flightLiveArrivalTime"),
                flightLiveScheduledArrivalTime = it.optNullableString("flightLiveScheduledArrivalTime"),
                flightLiveArrivalUpdatedAt = it.optNullableString("flightLiveArrivalUpdatedAt"),
                flightLiveStatus = it.optNullableString("flightLiveStatus"),
                flightLivePunctuality = it.optNullableString("flightLivePunctuality"),
                flightLiveLastCheckedAt = it.optNullableString("flightLiveLastCheckedAt"),
                flightLiveNoDataReason = it.optNullableString("flightLiveNoDataReason"),
                flightLiveLastError = it.optNullableString("flightLiveLastError"),
                pickupAirportLocation = it.optNullableString("pickupAirportLocation"),
                extraStops = jsonArrayToStringList(it.optJSONArray("extraStops")),
                colorName = it.optNullableString("colorName"),
                auditHistory = jsonArrayToStringList(it.optJSONArray("auditHistory")),
                lastEditedBy = it.optNullableString("lastEditedBy"),
                lastEditedAt = it.optNullableString("lastEditedAt"),
                calendarId = it.optNullableString("calendarId")
            )
        }

        events.add(
            CalendarEventDto(
                id = e.optString("id", ""),
                title = e.optString("title", ""),
                start = e.optString("start", ""),
                end = e.optString("end", ""),
                isAllDay = e.optBoolean("isAllDay", false),
                color = e.optNullableString("color"),
                isHoliday = e.optBoolean("isHoliday", false),
                isCancelled = e.optBoolean("isCancelled", false),
                meta = meta
            )
        )
    }

    return events
}

/**
 * Create or update a booking.
 * If booking.eventId == null -> create
 * If booking.eventId != null -> update
 */
suspend fun apiCalendarSaveBooking(req: CalendarBookingRequest): String {
    val mode = if (req.eventId == null) "create" else "update"

    val bookingJson = JSONObject().apply {
        val normalizedTripType = when (req.tripType.lowercase()) {
            "by hour", "by_hour" -> "by_hour"
            "one way", "one_way" -> "one_way"
            else -> req.tripType
        }
        put("date", req.date)
        put("ownOrOutsource", req.ownOrOutsource)
        put("tripType", normalizedTripType)
        put("startTime", req.startTime)
        put("endTime", req.endTime)
        put("carPlate", req.carPlate)
        put("driver", req.driver)
        put("pickup", req.pickup)
        put("dropoff", req.dropoff)
        put("startLocation", req.startLocation)
        put("clientName", req.clientName)
        put("clientPhone", req.clientPhone)
        // Always send notes so clearing the field in UI also clears backend metadata.
        put("notes", req.notes ?: "")
        put("status", req.status)
        if (!req.price.isNullOrBlank()) {
            put("price", req.price)
        }
        if (!req.priceCurrency.isNullOrBlank()) {
            put("priceCurrency", req.priceCurrency)
        }
        put("carCount", req.carCount.coerceAtLeast(1))
        if (!req.bookingSource.isNullOrBlank()) {
            put("bookingSource", req.bookingSource)
        }
        if (!req.paymentStatus.isNullOrBlank()) {
            put("paymentStatus", req.paymentStatus)
        }
        put("isAirportTransfer", req.isAirportTransfer)
        if (!req.flightNo.isNullOrBlank()) {
            put("flightNo", req.flightNo)
        }
        if (!req.pickupAirportLocation.isNullOrBlank()) {
            put("pickupAirportLocation", req.pickupAirportLocation)
        }
        val stops = JSONArray()
        req.extraStops.forEach { stop ->
            if (stop.isNotBlank()) stops.put(stop)
        }
        put("extraStops", stops)
        if (!req.colorName.isNullOrBlank()) {
            put("colorName", req.colorName)
        }
        if (!req.editorNickname.isNullOrBlank()) {
            put("editorNickname", req.editorNickname)
        }
        if (!req.calendarId.isNullOrBlank()) {
            put("calendarId", req.calendarId)
        }
    }

    val payload = JSONObject().apply {
        put("token", CALENDAR_API_TOKEN)
        put("type", "calendar")
        put("mode", mode)
        put("booking", bookingJson)
        if (req.eventId != null) {
            put("eventId", req.eventId)
        }
    }

    val (ok, body) = sendToGoogleSheet(payload)
    if (!ok) {
        throw Exception("Calendar save API error: $body")
    }

    val obj = JSONObject(body)
    if (!obj.optBoolean("ok", false)) {
        throw Exception(obj.optString("error", "Unknown error from calendar save"))
    }

    return obj.optString("eventId", "")
}

/**
 * Mark an event as CANCELLED (but keep it on calendar).
 */
suspend fun apiCalendarCancel(eventId: String): String {
    val payload = JSONObject().apply {
        put("token", CALENDAR_API_TOKEN)
        put("type", "calendar")
        put("mode", "cancel")
        put("eventId", eventId)
    }

    val (ok, body) = sendToGoogleSheet(payload)
    if (!ok) {
        throw Exception("Calendar cancel API error: $body")
    }

    val obj = JSONObject(body)
    if (!obj.optBoolean("ok", false)) {
        throw Exception(obj.optString("error", "Unknown error from calendar cancel"))
    }

    return obj.optString("eventId", "")
}

/**
 * Hard delete an event from Google Calendar.
 */
suspend fun apiCalendarDelete(eventId: String, calendarId: String? = null) {
    val payload = JSONObject().apply {
        put("token", CALENDAR_API_TOKEN)
        put("type", "calendar")
        put("mode", "delete")
        put("eventId", eventId)
        if (!calendarId.isNullOrBlank()) {
            put("calendarId", calendarId)
        }
    }

    val (ok, body) = sendToGoogleSheet(payload)
    if (!ok) {
        throw Exception("Calendar delete API error: $body")
    }

    val obj = JSONObject(body)
    if (!obj.optBoolean("ok", false)) {
        throw Exception(obj.optString("error", "Unknown error from calendar delete"))
    }
}

/**
 * Mark an event as CONFIRMED (update mode).
 */
suspend fun apiCalendarConfirm(eventId: String, calendarId: String? = null): String {
    val payload = JSONObject().apply {
        put("token", CALENDAR_API_TOKEN)
        put("type", "calendar")
        put("mode", "update")
        put("eventId", eventId)
        put("booking", JSONObject().apply {
            put("status", "CONFIRMED")
        })
        if (!calendarId.isNullOrBlank()) {
            put("calendarId", calendarId)
        }
    }

    val (ok, body) = sendToGoogleSheet(payload)
    if (!ok) {
        throw Exception("Calendar confirm API error: $body")
    }

    val obj = JSONObject(body)
    if (!obj.optBoolean("ok", false)) {
        throw Exception(obj.optString("error", "Unknown error from calendar confirm"))
    }

    return obj.optString("eventId", "")
}

suspend fun apiCalendarFlightStatus(eventId: String, calendarId: String? = null): FlightStatusLiveDto {
    val payload = JSONObject().apply {
        put("token", CALENDAR_API_TOKEN)
        put("type", "calendar")
        put("mode", "flightStatus")
        put("eventId", eventId)
        if (!calendarId.isNullOrBlank()) {
            put("calendarId", calendarId)
        }
    }

    val (ok, body) = sendToGoogleSheet(payload)
    if (!ok) {
        return FlightStatusLiveDto(hasData = false, noDataReason = "api_unavailable")
    }

    return runCatching {
        val obj = JSONObject(body)
        if (!obj.optBoolean("ok", false)) {
            return@runCatching FlightStatusLiveDto(
                hasData = false,
                noDataReason = obj.optString("error", "api_unavailable")
            )
        }

        val flight = obj.optJSONObject("flight")
            ?: return@runCatching FlightStatusLiveDto(hasData = false, noDataReason = "no_data")

        FlightStatusLiveDto(
            hasData = flight.optBoolean("hasData", false),
            noDataReason = flight.optNullableString("noDataReason"),
            liveArrivalTimeIso = flight.optNullableString("liveArrivalTimeIso"),
            liveArrivalTimeMacau = flight.optNullableString("liveArrivalTimeMacau"),
            statusText = flight.optNullableString("statusText"),
            updatedAtIso = flight.optNullableString("updatedAtIso"),
            updatedAtMacau = flight.optNullableString("updatedAtMacau"),
            checkedAtIso = flight.optNullableString("checkedAtIso"),
            checkedAtMacau = flight.optNullableString("checkedAtMacau")
        )
    }.getOrElse {
        FlightStatusLiveDto(hasData = false, noDataReason = "parse_error")
    }
}

