package com.memomanager.memo.widget

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * 위젯의 주기적 서버 동기화를 WorkManager 에 걸고 내린다.
 *
 * - 30분 간격(위젯 `↻` 로 언제든 직접 당길 수 있어 배터리·네트워크를 아끼는 주기), 네트워크가 연결되어 있을 때만 실행.
 * - 같은 이름의 작업은 `KEEP` 이라 앱을 다시 열거나 다시 로그인해도 하나만 유지된다.
 * - 로그인할 때 [schedule], 로그아웃할 때 [cancel].
 */
object WidgetSyncScheduler {

    const val WORK_NAME = "memo_widget_sync"

    /** 백그라운드 동기화 주기. 위젯 `↻` 가 있어 너무 잡지 않게 30분으로 둔다. */
    const val INTERVAL_MINUTES = 30L

    /** 어떤 조건으로 돌릴지 — 값 자체를 단위 테스트로 확인한다. */
    data class Spec(val intervalMinutes: Long, val requiresNetwork: Boolean)

    fun spec(): Spec = Spec(intervalMinutes = INTERVAL_MINUTES, requiresNetwork = true)

    fun buildRequest(): PeriodicWorkRequest {
        val spec = spec()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (spec.requiresNetwork) NetworkType.CONNECTED else NetworkType.NOT_REQUIRED,
            )
            .build()
        return PeriodicWorkRequestBuilder<WidgetSyncWorker>(spec.intervalMinutes, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
    }

    fun schedule(context: Context) {
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            buildRequest(),
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME)
    }
}
