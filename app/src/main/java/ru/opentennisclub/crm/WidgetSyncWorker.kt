package ru.opentennisclub.crm

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

class WidgetSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {

    override fun doWork(): Result {
        val token = WidgetStore.getToken(applicationContext)
        if (token.isBlank()) {
            WidgetRenderer.updateAllWidgets(applicationContext)
            return Result.success()
        }

        val res = WidgetApiClient.fetchRawJson(token)
        res.onSuccess { raw ->
            WidgetStore.saveCachedJson(applicationContext, raw, offline = false)
            val parsed = WidgetApiClient.parsePayload(raw)
            if (parsed != null) {
                scheduleNextExpiryTrigger(applicationContext, parsed)
            }
        }.onFailure {
            WidgetStore.setOffline(applicationContext, true)
        }

        WidgetRenderer.updateAllWidgets(applicationContext)
        return Result.success()
    }

    companion object {
        private const val PERIODIC_NAME = "otc_widget_periodic_sync"
        private const val IMMEDIATE_NAME = "otc_widget_immediate_sync"
        private const val EXPIRY_TRIGGER_NAME = "otc_widget_end_trigger"

        fun schedulePeriodic(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<WidgetSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                PERIODIC_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }

        fun triggerImmediate(context: Context) {
            val req = OneTimeWorkRequestBuilder<WidgetSyncWorker>().build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                IMMEDIATE_NAME,
                ExistingWorkPolicy.REPLACE,
                req
            )
        }

        fun scheduleNextExpiryTrigger(context: Context, payload: WidgetPayload) {
            val nowSec = System.currentTimeMillis() / 1000L
            val next = payload.liveNext(nowSec)
            val targetSec = when {
                next != null && next.endTs > 0L -> next.endTs + 60L
                payload.nextRefreshTs > 0L -> payload.nextRefreshTs
                else -> 0L
            }
            val delaySec = targetSec - nowSec
            if (delaySec in 30L..43200L) {
                val req = OneTimeWorkRequestBuilder<WidgetSyncWorker>()
                    .setInitialDelay(delaySec, TimeUnit.SECONDS)
                    .build()
                WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                    EXPIRY_TRIGGER_NAME,
                    ExistingWorkPolicy.REPLACE,
                    req
                )
            }
        }
    }
}
