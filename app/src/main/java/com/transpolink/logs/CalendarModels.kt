package com.transpolink.logs

data class CalendarEventDto(
    val id: String,
    val title: String,
    val start: String,
    val end: String,
    val isAllDay: Boolean = false,
    val color: String? = null,
    val isHoliday: Boolean = false,
    val isCancelled: Boolean = false,
    val meta: CalendarMeta? = null
)

data class CalendarMeta(
    val ownOrOutsource: String? = null,   // "own" or "outsourced"
    val date: String? = null,
    val tripType: String? = null,         // "one way" or "by hour"
    val startTime: String? = null,
    val endTime: String? = null,
    val carPlate: String? = null,
    val driver: String? = null,
    val pickup: String? = null,
    val dropoff: String? = null,
    val startLocation: String? = null,
    val clientName: String? = null,
    val clientPhone: String? = null,
    val notes: String? = null,
    val status: String? = null,            // e.g., "confirmed", "cancelled"
    val price: String? = null,
    val priceCurrency: String? = null,
    val carCount: Int? = null,
    val bookingSource: String? = null,
    val paymentStatus: String? = null,
    val isAirportTransfer: Boolean? = null,
    val flightNo: String? = null,
    val flightLiveArrivalTime: String? = null,
    val flightLiveScheduledArrivalTime: String? = null,
    val flightLiveArrivalUpdatedAt: String? = null,
    val flightLiveStatus: String? = null,
    val flightLivePunctuality: String? = null,
    val flightLiveLastCheckedAt: String? = null,
    val flightLiveNoDataReason: String? = null,
    val flightLiveLastError: String? = null,
    val pickupAirportLocation: String? = null,
    val extraStops: List<String> = emptyList(),
    val colorName: String? = null,
    val auditHistory: List<String> = emptyList(),
    val lastEditedBy: String? = null,
    val lastEditedAt: String? = null,
    val calendarId: String? = null         // "main" or "website"
)

data class CalendarBookingRequest(
    val eventId: String? = null,
    val date: String,
    val ownOrOutsource: String,
    val tripType: String,
    val startTime: String? = null,
    val endTime: String? = null,
    val carPlate: String? = null,
    val driver: String? = null,
    val pickup: String? = null,
    val dropoff: String? = null,
    val startLocation: String? = null,
    val clientName: String? = null,
    val clientPhone: String? = null,
    val notes: String? = null,
    val status: String? = null,
    val price: String? = null,
    val priceCurrency: String? = null,
    val carCount: Int = 1,
    val bookingSource: String? = null,
    val paymentStatus: String? = null,
    val isAirportTransfer: Boolean = false,
    val flightNo: String? = null,
    val pickupAirportLocation: String? = null,
    val extraStops: List<String> = emptyList(),
    val colorName: String? = null,
    val editorNickname: String? = null,
    val calendarId: String? = null        // "main" or "website"
)

data class FlightStatusLiveDto(
    val hasData: Boolean,
    val noDataReason: String? = null,
    val liveArrivalTimeIso: String? = null,
    val liveArrivalTimeMacau: String? = null,
    val statusText: String? = null,
    val updatedAtIso: String? = null,
    val updatedAtMacau: String? = null,
    val checkedAtIso: String? = null,
    val checkedAtMacau: String? = null
)

