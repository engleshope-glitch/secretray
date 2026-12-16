package com.carlog.app.alarm

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.carlog.app.core.AlertSettings
import com.carlog.app.core.NextRun
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * 매일 소모품 점검 작업(WorkManager)을 걸고/푸는 곳.
 *
 * - 알림을 켜면 사용자가 고른 시각에 처음 돌게 하고([NextRun]) 그 뒤 24시간마다 돈다.
 * - 앱을 열어 데이터를 넘길 때는 `replace = false` 로 걸어 **이미 도는 작업의 시각을 흔들지 않는다**.
 * - 알림 시각·기준을 바꿨을 때만 `replace = true` 로 다시 건다.
 */
object MaintScheduler {

    const val WORK_NAME = "carlog-maint-daily"

    fun schedule(context: Context, settings: AlertSettings, replace: Boolean) {
        if (!settings.enabled) {
            cancel(context)
            return
        }
        MaintNotifier.ensureChannel(context)
        val request = buildRequest(settings)
        val policy = if (replace) {
            ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE
        } else {
            ExistingPeriodicWorkPolicy.KEEP
        }
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, policy, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    /** 지금부터 [settings] 의 시각까지 기다렸다가 24시간마다 도는 작업. */
    fun buildRequest(settings: AlertSettings): PeriodicWorkRequest {
        val delay = NextRun.delayMillis(ZonedDateTime.now(), settings.hour, settings.minute)
        return PeriodicWorkRequestBuilder<MaintCheckWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .addTag(MaintCheckWorker.TAG_NAME)
            .build()
    }
}
