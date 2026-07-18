package com.transpolink.logs

// Core data models extracted from MainActivity.kt

data class LogEntry(
    val date: String,
    val carPlate: String,
    val driver: String,
    val client: String,
    val pickup: String,
    val dropoff: String,
    val byHour: Boolean,
    val startTime: String,
    val endTime: String,
    val priceCurrency: String,
    val price: String,
    val driverCost: String,
    val driverCostCurrency: String,
    val tollCost: String,
    val tollCostCurrency: String,
    val otherCost: String,
    val otherCostCurrency: String,
    val notes: String,
    val outsourced: Boolean
)

data class FuelEntry(
    val date: String,
    val carPlate: String,
    val currency: String,
    val amount: String,
    val liters: String
)

data class SheetOptions(
    val carPlates: List<String>,
    val drivers: List<String>,
    val driversOwn: List<String> = emptyList()
)

data class OfficeExpenseEntry(
    val date: String,
    val category: String,
    val description: String,
    val currency: String,
    val amount: String,
    val mopAmount: String,
    val notes: String
)

data class MaintExpenseEntry(
    val date: String,
    val carPlate: String,
    val category: String,
    val currency: String,
    val amount: String,
    val mopAmount: String,
    val notes: String
)

data class SimpleLogRow(
    val date: String,
    val carPlate: String,
    val driver: String,
    val client: String,
    val pickup: String,
    val dropoff: String
)

data class SimpleFuelRow(
    val date: String,
    val carPlate: String,
    val currency: String,
    val amount: String,
    val liters: String
)

data class SimpleExpenseRow(
    val type: String,
    val date: String,
    val label: String,
    val amountMop: String,
    val notes: String
)

data class ViewAllData(
    val logs: List<SimpleLogRow>,
    val fuel: List<SimpleFuelRow>,
    val expenses: List<SimpleExpenseRow>,
    val hasMore: Boolean
)

data class CompanySummary(
    val gross: String,
    val costNoFuel: String,
    val fuelCost: String,
    val totalExpenses: String,
    val netProfit: String
)

data class FuelSummary(
    val fuelCost: String
)

data class DriverSummaryData(
    val monthly: List<String>,
    val total: String
)

data class ShareholderMonth(
    val eurico: String,
    val dani: String,
    val net: String
)

data class ShareholderSummaryData(
    val monthly: List<ShareholderMonth>,
    val totalEurico: String,
    val totalDani: String,
    val totalNet: String
)

data class BorderLog(
    val timestamp: String,
    val direction: String,
    val fromRegion: String,
    val toRegion: String,
    val carPlate: String,
    val deviceId: String,
    val notes: String
)
