package com.calendarmanager.calendar.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.calendarmanager.calendar.CalendarApplication
import com.calendarmanager.calendar.data.CalendarPrefs
import com.calendarmanager.calendar.core.LockscreenSchedule
import com.calendarmanager.calendar.lockscreen.LockscreenManager
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * 잠금화면 배경 하루 한 번 다시 그리기(v1.2.20) — 자동 업데이트가 켜져 있을 때만 돈다.
 *
 * - 매일 0시 1분(기기 시간대)에 깨어나 날짜·연도 진행률·이번 주 그리드를 새로 그려 잠금화면 배경에 적용한다.
 * - 로그인해 있으면 먼저 문서를 받아(다른 기기에서 바꾼 일정·할 일) 그 내용으로 그린다.
 * - 네트워크 제약은 두지 않는다: 오프라인에서도 기기에 있는 문서로 그릴 수 있고, 이미지 한 장이라 가볍다.
 * - 그림은 정적 비트맵 한 장 — 화면을 켜 둔 채로 다시 그리지 않는다.
 */
class LockscreenWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        if (!CalendarPrefs(context).lockscreenSettings.autoUpdate) return Result.success()
        return try {
            val app = context as? CalendarApplication
            if (app != null && app.repository.isLoggedIn()) {
                runCatching { app.repository.backgroundSync() }
            }
            LockscreenManager.applyNow(context)
            Result.success()
        } catch (t: Throwable) {
            Result.retry()
        }
    }

    companion object {
        const val NAME = "calendar-lockscreen-daily"

        /** 다음 0시 1분까지 남은 밀리초(최소 1분) — [LockscreenSchedule] 과 같은 계산. */
        fun initialDelayMillis(nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
            LockscreenSchedule.initialDelayMillis(nowMillis, zone)

        fun schedule(context: Context, nowMillis: Long = System.currentTimeMillis()) {
            val request = PeriodicWorkRequestBuilder<LockscreenWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(initialDelayMillis(nowMillis), TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(NAME)
        }
    }
}
