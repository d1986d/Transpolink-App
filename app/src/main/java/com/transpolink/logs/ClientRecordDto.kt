package com.transpolink.logs

/**
 * DTO used by apiClientRecords() in MainActivity.kt and ClientScreen.
 */

data class ClientRecordDto(
    val date: String,
    val clientName: String,
    val priceDisplay: String,
    val grossDisplay: String,
    val totalCostDisplay: String,
    val profitDisplay: String,
    val startTime: String,
    val endTime: String,
    val pickup: String,
    val dropoff: String,
    val byHour: Boolean
)
