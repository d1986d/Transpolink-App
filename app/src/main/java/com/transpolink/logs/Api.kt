package com.transpolink.logs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

const val API_URL =
    "https://script.google.com/macros/s/AKfycbxiUNIvQ0BehcT6viU1E26mcRWu8JzZTBouIf8hDRlFIxiqx6BDcPGt8urTlI0PMDJq/exec"
const val API_TOKEN = "Abcd1234"

suspend fun sendToGoogleSheet(json: JSONObject): Pair<Boolean, String> =
    sendToGoogleSheet(apiUrl = API_URL, json = json)

suspend fun sendToGoogleSheet(apiUrl: String, json: JSONObject): Pair<Boolean, String> =
    withContext(Dispatchers.IO) {
        try {
            val url = URL(apiUrl)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }

            conn.outputStream.use { out ->
                out.write(json.toString().toByteArray(Charsets.UTF_8))
                out.flush()
            }

            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                .bufferedReader()
                .use { it.readText() }

            if (code == HttpURLConnection.HTTP_OK) {
                Pair(true, body)
            } else {
                Pair(false, "HTTP $code: $body")
            }
        } catch (e: Exception) {
            Pair(false, e.message ?: "Unknown error")
        }
    }

suspend fun postToSheet(params: Map<String, String>): JSONObject =
    withContext(Dispatchers.IO) {
        val url = URL(API_URL)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }

        val json = JSONObject().apply {
            params.forEach { (k, v) -> put(k, v) }
        }

        conn.outputStream.use { out ->
            out.write(json.toString().toByteArray(Charsets.UTF_8))
            out.flush()
        }

        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
            .bufferedReader()
            .use { it.readText() }

        if (code !in 200..299) {
            throw RuntimeException("HTTP $code: $body")
        }

        JSONObject(body)
    }

suspend fun fetchLastLogFromSheet(): LogEntry? {
    return try {
        val payload = JSONObject().apply {
            put("token", API_TOKEN)
            put("type", "lastLog")
        }
        val (ok, body) = sendToGoogleSheet(payload)
        if (!ok) return null

        val obj = JSONObject(body)
        if (!obj.optBoolean("ok", false) || !obj.optBoolean("hasData", false)) {
            return null
        }

        val log = obj.getJSONObject("log")
        LogEntry(
            date = log.optString("date", ""),
            carPlate = log.optString("carPlate", ""),
            driver = log.optString("driver", ""),
            client = log.optString("client", ""),
            pickup = log.optString("pickup", ""),
            dropoff = log.optString("dropoff", ""),
            byHour = log.optBoolean("byHour", false),
            startTime = log.optString("startTime", ""),
            endTime = log.optString("endTime", ""),
            priceCurrency = log.optString("priceCurrency", ""),
            price = log.optString("price", ""),
            driverCost = log.optString("driverCost", ""),
            driverCostCurrency = log.optString("driverCostCurrency", ""),
            tollCost = log.optString("tollCost", ""),
            tollCostCurrency = log.optString("tollCostCurrency", ""),
            otherCost = log.optString("otherCost", ""),
            otherCostCurrency = log.optString("otherCostCurrency", ""),
            notes = log.optString("notes", ""),
            outsourced = log.optBoolean("outsourced", false)
        )
    } catch (e: Exception) {
        null
    }
}

// CLIENT LIST + CLIENT RECORDS (PAGED) API CALLS

suspend fun apiClientList(): List<String> {
    return try {
        val payload = JSONObject().apply {
            put("token", API_TOKEN)
            put("type", "clientList")
        }
        val (ok, body) = sendToGoogleSheet(payload)
        if (!ok) return emptyList()

        val obj = JSONObject(body)
        if (!obj.optBoolean("ok", false)) return emptyList()

        val arr = obj.optJSONArray("clients") ?: JSONArray()
        val result = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val name = arr.optString(i, "")
            if (name.isNotBlank()) result.add(name)
        }
        result
    } catch (e: Exception) {
        emptyList()
    }
}

suspend fun apiClientRecords(
    clientName: String,
    page: Int = 1,
    pageSize: Int = 25
): Pair<List<ClientRecordDto>, Boolean> {
    return try {
        val payload = JSONObject().apply {
            put("token", API_TOKEN)
            put("type", "clientRecords")
            put("client", clientName)
            put("page", page)
            put("pageSize", pageSize)
        }
        val (ok, body) = sendToGoogleSheet(payload)
        if (!ok) return Pair(emptyList(), false)

        val obj = JSONObject(body)
        if (!obj.optBoolean("ok", false)) return Pair(emptyList(), false)

        val data = obj.optJSONObject("data") ?: return Pair(emptyList(), false)
        val arr = data.optJSONArray("records") ?: JSONArray()

        val list = mutableListOf<ClientRecordDto>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                ClientRecordDto(
                    date = o.optString("date", ""),
                    clientName = o.optString("clientName", ""),
                    priceDisplay = o.optString("priceDisplay", ""),
                    grossDisplay = o.optString("grossDisplay", ""),
                    totalCostDisplay = o.optString("totalCostDisplay", ""),
                    profitDisplay = o.optString("profitDisplay", ""),
                    startTime = o.optString("startTime", ""),
                    endTime = o.optString("endTime", ""),
                    pickup = o.optString("pickup", ""),
                    dropoff = o.optString("dropoff", ""),
                    byHour = o.optBoolean("byHour", false)
                )
            )
        }

        val hasMore = data.optBoolean("hasMore", false)
        Pair(list, hasMore)
    } catch (e: Exception) {
        Pair(emptyList(), false)
    }
}

suspend fun fetchLastFuelFromSheet(): FuelEntry? =
    withContext(Dispatchers.IO) {
        try {
            val url = URL(API_URL)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }

            val json = JSONObject().apply {
                put("token", API_TOKEN)
                put("type", "lastFuel")
            }

            conn.outputStream.use { out ->
                out.write(json.toString().toByteArray(Charsets.UTF_8))
                out.flush()
            }

            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                .bufferedReader()
                .use { it.readText() }

            if (code != HttpURLConnection.HTTP_OK) return@withContext null

            val obj = JSONObject(body)
            if (!obj.optBoolean("ok", false) || !obj.optBoolean("hasData", false)) {
                return@withContext null
            }

            val fuel = obj.getJSONObject("fuel")
            return@withContext FuelEntry(
                date = fuel.optString("date", ""),
                carPlate = fuel.optString("carPlate", ""),
                currency = fuel.optString("currency", ""),
                amount = fuel.optString("amount", ""),
                liters = fuel.optString("liters", "")
            )
        } catch (e: Exception) {
            null
        }
    }

suspend fun fetchOptionsFromSheet(): SheetOptions? =
    withContext(Dispatchers.IO) {
        try {
            val url = URL(API_URL)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }

            val json = JSONObject().apply {
                put("token", API_TOKEN)
                put("type", "options")
            }

            conn.outputStream.use { out ->
                out.write(json.toString().toByteArray(Charsets.UTF_8))
                out.flush()
            }

            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                .bufferedReader()
                .use { it.readText() }

            if (code != HttpURLConnection.HTTP_OK) return@withContext null

            val obj = JSONObject(body)
            if (!obj.optBoolean("ok", false)) return@withContext null

            val carArray = obj.optJSONArray("carPlates")
            val driverArray = obj.optJSONArray("drivers")
            val driverOwnArray = obj.optJSONArray("driversOwn")

            val carPlates = mutableListOf<String>()
            val drivers = mutableListOf<String>()
            val driversOwn = mutableListOf<String>()

            if (carArray != null) {
                for (i in 0 until carArray.length()) {
                    val v = carArray.optString(i, "")
                    if (v.isNotBlank()) carPlates.add(v)
                }
            }

            if (driverArray != null) {
                for (i in 0 until driverArray.length()) {
                    val v = driverArray.optString(i, "")
                    if (v.isNotBlank()) drivers.add(v)
                }
            }

            if (driverOwnArray != null) {
                for (i in 0 until driverOwnArray.length()) {
                    val v = driverOwnArray.optString(i, "")
                    if (v.isNotBlank()) driversOwn.add(v)
                }
            }

            return@withContext SheetOptions(
                carPlates = carPlates,
                drivers = drivers,
                driversOwn = driversOwn
            )
        } catch (e: Exception) {
            null
        }
    }

suspend fun fetchLastOfficeExpenseFromSheet(): OfficeExpenseEntry? {
    return try {
        val payload = JSONObject().apply {
            put("token", API_TOKEN)
            put("type", "lastOfficeExpense")
        }
        val (ok, body) = sendToGoogleSheet(payload)
        if (!ok) return null

        val obj = JSONObject(body)
        if (!obj.optBoolean("ok", false) || !obj.optBoolean("hasData", false)) return null

        val exp = obj.getJSONObject("expense")
        OfficeExpenseEntry(
            date = exp.optString("date", ""),
            category = exp.optString("category", ""),
            description = exp.optString("desc", ""),
            currency = exp.optString("currency", ""),
            amount = exp.optString("amount", ""),
            mopAmount = exp.optString("mop", ""),
            notes = exp.optString("notes", "")
        )
    } catch (e: Exception) {
        null
    }
}

suspend fun fetchLastMaintExpenseFromSheet(): MaintExpenseEntry? {
    return try {
        val payload = JSONObject().apply {
            put("token", API_TOKEN)
            put("type", "lastMaintExpense")
        }
        val (ok, body) = sendToGoogleSheet(payload)
        if (!ok) return null

        val obj = JSONObject(body)
        if (!obj.optBoolean("ok", false) || !obj.optBoolean("hasData", false)) return null

        val exp = obj.getJSONObject("expense")
        MaintExpenseEntry(
            date = exp.optString("date", ""),
            carPlate = exp.optString("carPlate", ""),
            category = exp.optString("category", ""),
            currency = exp.optString("currency", ""),
            amount = exp.optString("amount", ""),
            mopAmount = exp.optString("mop", ""),
            notes = exp.optString("notes", "")
        )
    } catch (e: Exception) {
        null
    }
}

suspend fun fetchViewAllFromSheet(page: Int): ViewAllData? {
    return try {
        val payload = JSONObject().apply {
            put("token", API_TOKEN)
            put("type", "viewAll")
            put("page", page)
        }
        val (ok, body) = sendToGoogleSheet(payload)
        if (!ok) return null

        val obj = JSONObject(body)
        if (!obj.optBoolean("ok", false)) return null

        val data = obj.getJSONObject("data")

        val logsArray = data.optJSONArray("logs")
        val logList = mutableListOf<SimpleLogRow>()
        if (logsArray != null) {
            for (i in 0 until logsArray.length()) {
                val row = logsArray.optJSONArray(i) ?: continue
                val date = row.optString(0, "")
                if (date.isBlank()) continue
                logList.add(
                    SimpleLogRow(
                        date = date,
                        carPlate = row.optString(1, ""),
                        driver = row.optString(2, ""),
                        client = row.optString(6, ""),
                        pickup = row.optString(7, ""),
                        dropoff = row.optString(8, "")
                    )
                )
            }
        }

        val fuelArray = data.optJSONArray("fuel")
        val fuelList = mutableListOf<SimpleFuelRow>()
        if (fuelArray != null) {
            for (i in 0 until fuelArray.length()) {
                val row = fuelArray.optJSONArray(i) ?: continue
                val date = row.optString(0, "")
                if (date.isBlank()) continue
                fuelList.add(
                    SimpleFuelRow(
                        date = date,
                        carPlate = row.optString(1, ""),
                        currency = row.optString(2, ""),
                        amount = row.optString(3, ""),
                        liters = row.optString(4, "")
                    )
                )
            }
        }

        val expArray = data.optJSONArray("expenses")
        val expList = mutableListOf<SimpleExpenseRow>()
        if (expArray != null) {
            for (i in 0 until expArray.length()) {
                val row = expArray.optJSONArray(i) ?: continue

                val officeDate = row.optString(0, "")
                val maintDate = row.optString(8, "")

                if (officeDate.isNotBlank()) {
                    val category = row.optString(1, "")
                    val desc = row.optString(2, "")
                    val amountMop = row.optString(5, "")
                    val notes = row.optString(6, "")
                    val label = if (desc.isNotBlank()) "$category - $desc" else category
                    expList.add(
                        SimpleExpenseRow(
                            type = "Office",
                            date = officeDate,
                            label = label,
                            amountMop = amountMop,
                            notes = notes
                        )
                    )
                } else if (maintDate.isNotBlank()) {
                    val carPlate = row.optString(9, "")
                    val category = row.optString(10, "")
                    val amountMop = row.optString(12, "")
                    val notes = row.optString(14, "")
                    val label =
                        if (carPlate.isNotBlank()) "$carPlate - $category" else category
                    expList.add(
                        SimpleExpenseRow(
                            type = "Maintenance",
                            date = maintDate,
                            label = label,
                            amountMop = amountMop,
                            notes = notes
                        )
                    )
                }
            }
        }

        val hasMore = data.optBoolean("hasMore", false)

        ViewAllData(
            logs = logList,
            fuel = fuelList,
            expenses = expList,
            hasMore = hasMore
        )
    } catch (e: Exception) {
        null
    }
}

suspend fun fetchCompanySummary(year: String, month: String, car: String): CompanySummary? {
    return try {
        val payload = JSONObject().apply {
            put("token", API_TOKEN)
            put("type", "summaryCompany")
            put("year", year)
            put("month", month)
            put("car", car)
        }
        val (ok, body) = sendToGoogleSheet(payload)
        if (!ok) return null

        val obj = JSONObject(body)
        if (!obj.optBoolean("ok", false)) return null
        val data = obj.getJSONObject("data")

        CompanySummary(
            gross = data.optString("gross", ""),
            costNoFuel = data.optString("costNoFuel", ""),
            fuelCost = data.optString("fuelCost", ""),
            totalExpenses = data.optString("totalExpenses", ""),
            netProfit = data.optString("netProfit", "")
        )
    } catch (e: Exception) {
        null
    }
}

suspend fun fetchFuelSummary(year: String, month: String, car: String): FuelSummary? {
    return try {
        val payload = JSONObject().apply {
            put("token", API_TOKEN)
            put("type", "summaryFuel")
            put("year", year)
            put("month", month)
            put("car", car)
        }
        val (ok, body) = sendToGoogleSheet(payload)
        if (!ok) return null

        val obj = JSONObject(body)
        if (!obj.optBoolean("ok", false)) return null
        val data = obj.getJSONObject("data")

        FuelSummary(
            fuelCost = data.optString("fuelCost", "")
        )
    } catch (e: Exception) {
        null
    }
}

suspend fun fetchDriverSummary(year: String, driver: String): DriverSummaryData? {
    return try {
        val payload = JSONObject().apply {
            put("token", API_TOKEN)
            put("type", "summaryDriver")
            put("year", year)
            put("driver", driver)
        }
        val (ok, body) = sendToGoogleSheet(payload)
        if (!ok) return null

        val obj = JSONObject(body)
        if (!obj.optBoolean("ok", false)) return null
        val data = obj.getJSONObject("data")

        val monthlyArr = data.optJSONArray("monthly") ?: JSONArray()
        val monthly = mutableListOf<String>()
        for (i in 0 until monthlyArr.length()) {
            monthly.add(monthlyArr.optString(i, "0.00"))
        }

        DriverSummaryData(
            monthly = monthly,
            total = data.optString("total", "0.00")
        )
    } catch (e: Exception) {
        null
    }
}

suspend fun fetchShareholderSummary(year: String): ShareholderSummaryData? {
    return try {
        val payload = JSONObject().apply {
            put("token", API_TOKEN)
            put("type", "summaryShareholder")
            put("year", year)
        }
        val (ok, body) = sendToGoogleSheet(payload)
        if (!ok) return null

        val obj = JSONObject(body)
        if (!obj.optBoolean("ok", false)) return null
        val data = obj.getJSONObject("data")

        val monthlyArr = data.optJSONArray("monthly") ?: JSONArray()
        val monthly = mutableListOf<ShareholderMonth>()
        for (i in 0 until monthlyArr.length()) {
            val row = monthlyArr.optJSONArray(i) ?: JSONArray()
            val eurico = row.optString(0, "0.00")
            val dani = row.optString(1, "0.00")
            val net = row.optString(2, "0.00")
            monthly.add(ShareholderMonth(eurico, dani, net))
        }

        val totalsArr = data.optJSONArray("totals") ?: JSONArray()
        val totalEurico = totalsArr.optString(0, "0.00")
        val totalDani = totalsArr.optString(1, "0.00")
        val totalNet = totalsArr.optString(2, "0.00")

        ShareholderSummaryData(
            monthly = monthly,
            totalEurico = totalEurico,
            totalDani = totalDani,
            totalNet = totalNet
        )
    } catch (e: Exception) {
        null
    }
}

suspend fun apiBorderLogs(limit: Int = 50): List<BorderLog> {
    return try {
        val payload = JSONObject().apply {
            put("token", API_TOKEN)
            put("type", "borderLogs")
            put("limit", limit)
        }
        val (ok, body) = sendToGoogleSheet(payload)
        if (!ok) return emptyList()

        val obj = JSONObject(body)
        if (!obj.optBoolean("ok", false)) return emptyList()

        val arr = obj.optJSONArray("logs") ?: JSONArray()
        val result = mutableListOf<BorderLog>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            result.add(
                BorderLog(
                    timestamp = o.optString("timestamp", ""),
                    direction = o.optString("direction", ""),
                    fromRegion = o.optString("fromRegion", ""),
                    toRegion = o.optString("toRegion", ""),
                    carPlate = o.optString("carPlate", ""),
                    deviceId = o.optString("deviceId", ""),
                    notes = o.optString("notes", "")
                )
            )
        }
        result
    } catch (e: JSONException) {
        emptyList()
    } catch (e: Exception) {
        emptyList()
    }
}

suspend fun apiLogBorderCrossing(
    direction: String,
    fromRegion: String,
    toRegion: String,
    carPlate: String,
    deviceId: String,
    notes: String = "",
    timestampIso: String? = null
): Boolean {
    return try {
        val payload = JSONObject().apply {
            put("token", API_TOKEN)
            put("type", "borderLog")
            put("direction", direction)
            put("fromRegion", fromRegion)
            put("toRegion", toRegion)
            put("carPlate", carPlate)
            put("deviceId", deviceId)
            put("notes", notes)
            if (timestampIso != null) {
                put("timestamp", timestampIso)
            }
        }
        val (ok, body) = sendToGoogleSheet(payload)
        if (!ok) return false

        val obj = JSONObject(body)
        obj.optBoolean("ok", false)
    } catch (e: JSONException) {
        false
    } catch (e: Exception) {
        false
    }
}

suspend fun registerTokenApi(
    apiUrl: String,
    sharedSecret: String,
    deviceId: String,
    nickname: String?,
    fcmToken: String,
    calendarId: String = "main"
): Pair<Boolean, String> {
    val json = JSONObject().apply {
        put("type", "registerToken")
        put("token", sharedSecret)          // auth secret
        put("deviceId", deviceId)
        put("nickname", nickname ?: "")
        put("calendarId", calendarId)
        put("fcmToken", fcmToken)           // FCM token in its own field
    }
    return sendToGoogleSheet(apiUrl, json)
}

suspend fun unregisterTokenApi(
    apiUrl: String,
    sharedSecret: String,
    deviceId: String,
    calendarId: String = "main"
): Pair<Boolean, String> {
    val json = JSONObject().apply {
        put("type", "unregisterToken")
        put("token", sharedSecret)
        put("deviceId", deviceId)
        put("calendarId", calendarId)
    }
    return sendToGoogleSheet(apiUrl, json)
}

suspend fun listNotificationsApi(apiUrl: String, sharedSecret: String): Pair<Boolean, String> {
    val json = JSONObject().apply {
        put("type", "listNotifications")
        put("token", sharedSecret)
    }
    return sendToGoogleSheet(apiUrl, json)
}

suspend fun ackNotificationApi(apiUrl: String, sharedSecret: String, eventId: String, calendarId: String?, by: String?, title: String?): Pair<Boolean, String> {
    val json = JSONObject().apply {
        put("type", "ackNotification")
        put("token", sharedSecret)
        put("eventId", eventId)
        if (calendarId != null) put("calendarId", calendarId)
        if (!by.isNullOrBlank()) put("by", by)
        if (!title.isNullOrBlank()) put("title", title)
    }
    return sendToGoogleSheet(apiUrl, json)
}

suspend fun confirmNotificationApi(apiUrl: String, sharedSecret: String, eventId: String, calendarId: String?, by: String?, title: String?): Pair<Boolean, String> {
    val json = JSONObject().apply {
        put("type", "confirmNotification")
        put("token", sharedSecret)
        put("eventId", eventId)
        if (calendarId != null) put("calendarId", calendarId)
        if (!by.isNullOrBlank()) put("by", by)
        if (!title.isNullOrBlank()) put("title", title)
    }
    return sendToGoogleSheet(apiUrl, json)
}

suspend fun addNotificationAckAppLogApi(
    apiUrl: String,
    sharedSecret: String,
    deviceName: String,
    deviceId: String,
    message: String
): Pair<Boolean, String> {
    val json = JSONObject().apply {
        put("type", "appLogNotificationAck")
        put("token", sharedSecret)
        put("deviceName", deviceName)
        put("deviceId", deviceId)
        put("message", message)
    }
    return sendToGoogleSheet(apiUrl, json)
}

suspend fun apiAppLogsList(page: Int = 1, pageSize: Int = 15): Pair<List<AppLogEntryDto>, Boolean> {
    return try {
        val payload = JSONObject().apply {
            put("token", API_TOKEN)
            put("type", "appLogsList")
            put("page", page)
            put("pageSize", pageSize)
        }
        val (ok, body) = sendToGoogleSheet(payload)
        if (!ok) return Pair(emptyList(), false)

        val obj = JSONObject(body)
        if (!obj.optBoolean("ok", false)) return Pair(emptyList(), false)

        val data = obj.optJSONObject("data") ?: return Pair(emptyList(), false)
        val arr = data.optJSONArray("logs") ?: JSONArray()

        val list = mutableListOf<AppLogEntryDto>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                AppLogEntryDto(
                    date = o.optString("date", ""),
                    time = o.optString("time", ""),
                    deviceName = o.optString("deviceName", ""),
                    deviceId = o.optString("deviceId", ""),
                    message = o.optString("message", "")
                )
            )
        }

        val hasMore = data.optBoolean("hasMore", false)
        Pair(list, hasMore)
    } catch (_: Exception) {
        Pair(emptyList(), false)
    }
}

