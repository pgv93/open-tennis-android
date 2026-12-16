package ru.opentennisclub.crm

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class WidgetSession(
    val id: Int,
    val date: String,
    val dayLabel: String,
    val isToday: Boolean,
    val startTime: String,
    val endTime: String,
    val startTs: Long,
    val endTs: Long,
    val durationHours: Double,
    val clientName: String,
    val court: String,
    val coach: String,
    val format: String,
    val paymentType: String,
    val status: String,
    val subBadge: String,
    val subOver: Boolean,
    val subWarn: Boolean
)

data class WidgetPayload(
    val serverTs: Long,
    val nextRefreshTs: Long,
    val updatedAt: String,
    val todayIso: String,
    val todayLabel: String,
    val clubName: String,
    val crmUrl: String,
    val userFullName: String,
    val userRole: String,
    val summaryMode: String,
    val summaryDayLabel: String,
    val summaryCount: Int,
    val summaryHours: Double,
    val summaryProfit: Int,
    val showFinance: Boolean,
    val nextSession: WidgetSession?,
    val sessions: List<WidgetSession>
) {
    fun liveQueue(nowSec: Long = System.currentTimeMillis() / 1000L): List<WidgetSession> {
        return sessions.filter { it.endTs <= 0L || it.endTs > nowSec }
    }

    fun liveNext(nowSec: Long = System.currentTimeMillis() / 1000L): WidgetSession? {
        val q = liveQueue(nowSec)
        if (q.isNotEmpty()) return q[0]
        val n = nextSession ?: return null
        return if (n.endTs <= 0L || n.endTs > nowSec) n else null
    }
}

object MoscowClock {
    private val MSK_ZONE: ZoneId = ZoneId.of("Europe/Moscow")
    private val ISO_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val WDS = arrayOf("Вс", "Пн", "Вт", "Ср", "Чт", "Пт", "Сб")
    private val MONS = arrayOf("", "янв", "фев", "мар", "апр", "май", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")

    fun todayIso(): String = Instant.now().atZone(MSK_ZONE).format(ISO_FMT)

    fun todayHeaderLabel(): String {
        val z = Instant.now().atZone(MSK_ZONE)
        val wdIdx = z.dayOfWeek.value % 7 // Sun=0, Mon=1..Sat=6
        return "${WDS[wdIdx]}, ${z.dayOfMonth} ${MONS[z.monthValue]}"
    }
}

object WidgetApiClient {
    fun fetchRawJson(token: String): Result<String> {
        return try {
            val encoded = URLEncoder.encode(token, "UTF-8")
            val url = URL("${WidgetStore.API_BASE}?action=widget&token=$encoded")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 10000
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            conn.disconnect()

            val obj = JSONObject(body)
            if (code in 200..299 && obj.optBoolean("ok", false)) {
                Result.success(body)
            } else {
                Result.failure(Exception(obj.optString("error", "Ошибка сервера (HTTP $code)")))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun parsePayload(rawJson: String): WidgetPayload? {
        return try {
            val root = JSONObject(rawJson)
            if (!root.optBoolean("ok", false)) return null
            val uObj = root.optJSONObject("user") ?: JSONObject()
            val sObj = root.optJSONObject("summary") ?: JSONObject()

            val nextObj = root.optJSONObject("next_session")
            val nextItem = if (nextObj != null) parseSession(nextObj) else null

            val list = mutableListOf<WidgetSession>()
            val arr = root.optJSONArray("sessions")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i)
                    if (item != null) list.add(parseSession(item))
                }
            }

            WidgetPayload(
                serverTs = root.optLong("server_ts", 0L),
                nextRefreshTs = root.optLong("next_refresh_ts", 0L),
                updatedAt = root.optString("updated_at", ""),
                todayIso = root.optString("today", ""),
                todayLabel = root.optString("today_label", ""),
                clubName = root.optString("club_name", "Open Tennis Club"),
                crmUrl = root.optString("crm_url", WidgetStore.CRM_URL),
                userFullName = uObj.optString("full_name", uObj.optString("name", "")),
                userRole = uObj.optString("role", "coach"),
                summaryMode = sObj.optString("mode", "live"),
                summaryDayLabel = sObj.optString("day_label", root.optString("today_label", "")),
                summaryCount = sObj.optInt("count", 0),
                summaryHours = sObj.optDouble("hours", 0.0),
                summaryProfit = sObj.optInt("profit", 0),
                showFinance = sObj.optBoolean("show_finance", false),
                nextSession = nextItem,
                sessions = list
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun parseSession(o: JSONObject): WidgetSession {
        return WidgetSession(
            id = o.optInt("id", 0),
            date = o.optString("date", ""),
            dayLabel = o.optString("day_label", ""),
            isToday = o.optBoolean("is_today", false),
            startTime = o.optString("start_time", ""),
            endTime = o.optString("end_time", ""),
            startTs = o.optLong("start_ts", 0L),
            endTs = o.optLong("end_ts", 0L),
            durationHours = o.optDouble("duration_hours", 1.0),
            clientName = o.optString("client_name", ""),
            court = o.optString("court", ""),
            coach = o.optString("coach", ""),
            format = o.optString("format", ""),
            paymentType = o.optString("payment_type", ""),
            status = o.optString("status", "planned"),
            subBadge = o.optString("sub_badge", ""),
            subOver = o.optBoolean("sub_over", false),
            subWarn = o.optBoolean("sub_warn", false)
        )
    }
}
