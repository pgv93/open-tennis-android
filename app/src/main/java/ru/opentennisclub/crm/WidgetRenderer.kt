package ru.opentennisclub.crm

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

object WidgetRenderer {
    const val ACTION_REFRESH_WIDGETS = "ru.opentennisclub.crm.ACTION_REFRESH_WIDGETS"

    private fun useDynamic(context: Context): Boolean =
        WidgetStore.isDynamicTheme(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    private fun applyDynamicTextColor(context: Context, views: RemoteViews, viewId: Int, colorResId: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setColorStateList(viewId, "setTextColor", colorResId)
        } else {
            views.setTextColor(viewId, ContextCompat.getColor(context, colorResId))
        }
    }

    private fun fmtHours(h: Double): String {
        val rounded = (h * 10.0).roundToInt() / 10.0
        val s = if (rounded % 1.0 == 0.0) rounded.toInt().toString()
        else rounded.toString().replace('.', ',')
        return "$s ч"
    }

    private fun fmtRub(amount: Int): String {
        val digits = amount.toString()
        val sb = StringBuilder()
        for (i in digits.indices) {
            sb.append(digits[i])
            val rem = digits.length - 1 - i
            if (rem > 0 && rem % 3 == 0 && digits[i] != '-') sb.append(' ')
        }
        return "$sb ₽"
    }

    private fun openAppIntent(context: Context, needConfig: Boolean): PendingIntent {
        val intent = if (needConfig) {
            Intent(context, WidgetConfigActivity::class.java)
        } else {
            Intent(context, MainActivity::class.java)
        }.apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val reqCode = if (needConfig) 101 else 102
        return PendingIntent.getActivity(
            context, reqCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun refreshPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, ScheduleWidgetProvider::class.java).apply {
            action = ACTION_REFRESH_WIDGETS
        }
        return PendingIntent.getBroadcast(
            context, 201, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun updateAllWidgets(context: Context) {
        val mgr = AppWidgetManager.getInstance(context)
        val token = WidgetStore.getToken(context)
        val raw = WidgetStore.getCachedJson(context)
        val payload = if (raw != null) WidgetApiClient.parsePayload(raw) else null
        val offline = WidgetStore.isOffline(context)

        val schedIds = mgr.getAppWidgetIds(ComponentName(context, ScheduleWidgetProvider::class.java))
        for (id in schedIds) {
            mgr.updateAppWidget(id, buildScheduleViews(context, token, payload, offline))
        }

        val nextIds = mgr.getAppWidgetIds(ComponentName(context, NextSessionWidgetProvider::class.java))
        for (id in nextIds) {
            mgr.updateAppWidget(id, buildNextViews(context, token, payload, offline))
        }
    }

    fun buildScheduleViews(
        context: Context,
        token: String,
        payload: WidgetPayload?,
        offline: Boolean
    ): RemoteViews {
        val dyn = useDynamic(context)
        val layoutId = if (dyn) R.layout.widget_schedule else R.layout.widget_schedule_brand
        val views = RemoteViews(context.packageName, layoutId)
        val needConfig = token.isBlank()
        views.setOnClickPendingIntent(R.id.widgetRoot, openAppIntent(context, needConfig))
        views.setOnClickPendingIntent(R.id.btnRefresh, refreshPendingIntent(context))

        val rowIds = listOf(R.id.row1, R.id.row2, R.id.row3)
        val barIds = listOf(R.id.bar1, R.id.bar2, R.id.bar3)
        val timeIds = listOf(R.id.r1Time, R.id.r2Time, R.id.r3Time)
        val infoIds = listOf(R.id.r1Info, R.id.r2Info, R.id.r3Info)
        val badgeIds = listOf(R.id.r1Badge, R.id.r2Badge, R.id.r3Badge)
        rowIds.forEach { views.setViewVisibility(it, View.GONE) }

        if (needConfig) {
            views.setTextViewText(R.id.tvTitle, "Open Tennis Club")
            views.setTextViewText(R.id.tvSubtitle, "Требуется настройка")
            views.setViewVisibility(R.id.tvSummaryPill, View.GONE)
            views.setViewVisibility(R.id.rowsContainer, View.GONE)
            views.setViewVisibility(R.id.tvEmpty, View.VISIBLE)
            views.setTextViewText(R.id.tvEmpty, "Нажмите, чтобы вставить токен из Настроек CRM")
            return views
        }

        if (payload == null) {
            views.setTextViewText(R.id.tvTitle, "Open Tennis Club")
            views.setTextViewText(R.id.tvSubtitle, "Загрузка расписания...")
            views.setViewVisibility(R.id.tvSummaryPill, View.GONE)
            views.setViewVisibility(R.id.rowsContainer, View.GONE)
            views.setViewVisibility(R.id.tvEmpty, View.VISIBLE)
            views.setTextViewText(R.id.tvEmpty, "Нажмите значок обновления")
            return views
        }

        val nowSec = System.currentTimeMillis() / 1000L
        val curMskDay = MoscowClock.todayIso()
        val sameDay = payload.todayIso.isBlank() || payload.todayIso == curMskDay
        val todayCount = if (sameDay) payload.summaryCount else 0

        val neuPillBg = if (dyn) R.drawable.bg_pill_gray_dyn else R.drawable.bg_pill_gray
        val neuPillFg = if (dyn) R.color.widget_dyn_pill_neu_fg else R.color.widget_pill_gray_fg

        views.setTextViewText(R.id.tvTitle, payload.clubName)
        val dayHead = if (sameDay && payload.todayLabel.isNotBlank()) payload.todayLabel else MoscowClock.todayHeaderLabel()
        views.setTextViewText(R.id.tvSubtitle, dayHead + (if (offline) " · кэш" else ""))

        views.setViewVisibility(R.id.tvSummaryPill, View.VISIBLE)
        if (todayCount > 0) {
            val pill = if (payload.showFinance) {
                "${fmtHours(payload.summaryHours)} · ${fmtRub(payload.summaryProfit)}"
            } else {
                "${fmtHours(payload.summaryHours)} · $todayCount шт"
            }
            views.setTextViewText(R.id.tvSummaryPill, pill)
            views.setInt(R.id.tvSummaryPill, "setBackgroundResource", R.drawable.bg_pill_lime)
            views.setTextColor(R.id.tvSummaryPill, ContextCompat.getColor(context, R.color.otc_lime_text))
        } else {
            views.setTextViewText(R.id.tvSummaryPill, "Сегодня нет")
            views.setInt(R.id.tvSummaryPill, "setBackgroundResource", neuPillBg)
            applyDynamicTextColor(context, views, R.id.tvSummaryPill, neuPillFg)
        }

        val sessions = payload.liveQueue(nowSec).take(3)
        if (sessions.isEmpty()) {
            views.setViewVisibility(R.id.rowsContainer, View.GONE)
            views.setViewVisibility(R.id.tvEmpty, View.VISIBLE)
            views.setTextViewText(R.id.tvEmpty, "На ближайшие дни тренировок пока нет")
            return views
        }

        views.setViewVisibility(R.id.tvEmpty, View.GONE)
        views.setViewVisibility(R.id.rowsContainer, View.VISIBLE)
        val isCoach = payload.userRole == "coach"

        val todayBarDrawable = if (dyn) R.drawable.bar_accent_dyn else R.drawable.bar_blue
        val futureBarDrawable = if (dyn) R.drawable.bar_future_dyn else R.drawable.bar_future
        val softPillBg = if (dyn) R.drawable.bg_pill_blue_dyn else R.drawable.bg_pill_blue
        val softPillFg = if (dyn) R.color.widget_dyn_pill_soft_fg else R.color.widget_pill_blue_fg

        sessions.forEachIndexed { idx, s ->
            val rowIsToday = if (curMskDay.isNotBlank() && s.date.isNotBlank()) (s.date == curMskDay) else s.isToday
            views.setViewVisibility(rowIds[idx], View.VISIBLE)
            val barRes = when {
                s.status == "completed" -> R.drawable.bar_green
                rowIsToday -> todayBarDrawable
                else -> futureBarDrawable
            }
            views.setImageViewResource(barIds[idx], barRes)

            val timeBase = if (rowIsToday) {
                "${s.startTime}–${s.endTime}"
            } else {
                val lbl = s.dayLabel.ifBlank { s.date }
                "$lbl, ${s.startTime}"
            }
            val timeLine = if (s.coach.isNotEmpty()) "$timeBase · ${s.coach}" else timeBase
            views.setTextViewText(timeIds[idx], timeLine)
            views.setTextViewText(infoIds[idx], "${s.clientName} · ${s.court}")

            val badgeId = badgeIds[idx]
            if (!isCoach && s.subBadge.isNotEmpty()) {
                views.setViewVisibility(badgeId, View.VISIBLE)
                views.setTextViewText(badgeId, s.subBadge)
                if (s.subOver || s.subWarn) {
                    views.setInt(badgeId, "setBackgroundResource", R.drawable.bg_pill_red)
                    views.setTextColor(badgeId, 0xFFFFFFFF.toInt())
                } else {
                    views.setInt(badgeId, "setBackgroundResource", softPillBg)
                    applyDynamicTextColor(context, views, badgeId, softPillFg)
                }
            } else if (s.status == "completed") {
                views.setViewVisibility(badgeId, View.VISIBLE)
                views.setTextViewText(badgeId, "Прошла")
                views.setInt(badgeId, "setBackgroundResource", softPillBg)
                views.setTextColor(badgeId, ContextCompat.getColor(context, R.color.otc_green))
            } else if (s.paymentType == "Пробное") {
                views.setViewVisibility(badgeId, View.VISIBLE)
                views.setTextViewText(badgeId, "Пробное")
                views.setInt(badgeId, "setBackgroundResource", neuPillBg)
                applyDynamicTextColor(context, views, badgeId, neuPillFg)
            } else if (s.format == "Сплит") {
                views.setViewVisibility(badgeId, View.VISIBLE)
                views.setTextViewText(badgeId, "Сплит")
                views.setInt(badgeId, "setBackgroundResource", neuPillBg)
                applyDynamicTextColor(context, views, badgeId, neuPillFg)
            } else {
                views.setViewVisibility(badgeId, View.GONE)
            }
        }
        return views
    }

    fun buildNextViews(
        context: Context,
        token: String,
        payload: WidgetPayload?,
        offline: Boolean
    ): RemoteViews {
        val dyn = useDynamic(context)
        val layoutId = if (dyn) R.layout.widget_next else R.layout.widget_next_brand
        val views = RemoteViews(context.packageName, layoutId)
        val needConfig = token.isBlank()
        views.setOnClickPendingIntent(R.id.nextRoot, openAppIntent(context, needConfig))

        if (needConfig) {
            views.setTextViewText(R.id.tvNextTag, "Настройка")
            views.setTextViewText(R.id.tvNextTime, "CRM")
            views.setTextViewText(R.id.tvNextClient, "Вставьте токен")
            views.setTextViewText(R.id.tvNextCourt, "из Настроек CRM")
            views.setViewVisibility(R.id.tvNextMeta, View.GONE)
            return views
        }

        val nowSec = System.currentTimeMillis() / 1000L
        val curMskDay = MoscowClock.todayIso()
        val next = payload?.liveNext(nowSec)
        if (next == null) {
            views.setTextViewText(R.id.tvNextTag, MoscowClock.todayHeaderLabel())
            views.setTextViewText(R.id.tvNextTime, "—")
            views.setTextViewText(R.id.tvNextClient, "Свободно")
            views.setTextViewText(R.id.tvNextCourt, "Нет ближайших")
            views.setViewVisibility(R.id.tvNextMeta, View.GONE)
            return views
        }

        val nextIsToday = if (curMskDay.isNotBlank() && next.date.isNotBlank()) (next.date == curMskDay) else next.isToday
        val tagText = when {
            next.subOver -> next.subBadge
            nextIsToday -> "Ближайшая"
            else -> next.dayLabel.ifBlank { next.date }
        }
        views.setTextViewText(R.id.tvNextTag, tagText)
        views.setInt(
            R.id.tvNextTag,
            "setBackgroundResource",
            if (next.subOver || next.subWarn) R.drawable.bg_pill_red else R.drawable.bg_pill_glass
        )

        views.setTextViewText(R.id.tvNextTime, next.startTime)
        views.setTextViewText(R.id.tvNextClient, next.clientName)
        views.setTextViewText(R.id.tvNextCourt, next.court)

        val metaParts = mutableListOf<String>()
        if (next.coach.isNotEmpty()) {
            val hasSub = next.subBadge.isNotEmpty() && !next.subOver
            metaParts.add(if (hasSub || offline) next.coach else "Тренер: ${next.coach}")
        }
        if (next.subBadge.isNotEmpty() && !next.subOver) metaParts.add(next.subBadge)
        if (offline) metaParts.add("кэш")
        if (metaParts.isNotEmpty()) {
            views.setTextViewText(R.id.tvNextMeta, metaParts.joinToString(" · "))
            views.setViewVisibility(R.id.tvNextMeta, View.VISIBLE)
        } else {
            views.setViewVisibility(R.id.tvNextMeta, View.GONE)
        }
        return views
    }
}
