package com.calendarmanager.calendar.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.calendarmanager.calendar.CalendarApplication
import java.util.concurrent.TimeUnit

/**
 * 백그라운드 위젯 동기화 — 30분마다 Supabase 에서 최신 일정을 받아
 * 홈 화면 위젯 두 종을 다시 그린다.
 *
 * - **로그인 상태 + 네트워크 연결**일 때만 돈다(제약 조건).
 * - 로그인하면 예약하고, 로그아웃하면 취소한다.
 * - 앱이 열려 있지 않아도 위젯이 최신 일정을 보여 준다.
 */
class WidgetSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? CalendarApplication ?: return Result.success()
        val repo = app.repository
        if (!repo.isLoggedIn()) return Result.success()
        return try {
            // 30분 주기 작업은 문서 동기화만 한다(구글 캘린더는 앱을 열 때·새로고침 때).
            repo.backgroundSync()
            repo.refreshWidgets()
            Result.success()
        } catch (t: Throwable) {
            Result.retry()
        }
    }

    companion object {
        const val NAME = "calendar-widget-sync"
        const val INTERVAL_MINUTES = 30L

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<WidgetSyncWorker>(
                INTERVAL_MINUTES,
                TimeUnit.MINUTES,
            )
                .setConstraints(constraints)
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
