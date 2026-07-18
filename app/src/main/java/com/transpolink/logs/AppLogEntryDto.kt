package com.transpolink.logs

data class AppLogEntryDto(
    val date: String,
    val time: String,
    val deviceName: String,
    val deviceId: String,
    val message: String
)

