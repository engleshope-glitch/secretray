package com.todomanager.todo.work

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.todomanager.todo.core.BackgroundSyncPolicy
import java.util.concurrent.TimeUnit

/**
 * 백그라운드 주기 동기화 등록·취소(WorkManager).
 *
 * - 조건: 로그인 상태 + 네트워크 연결(`NetworkType.CONNECTED`)
 * - 주기: [BackgroundSyncPolicy.INTERVAL_MINUTES] 분 (사용자 요청으로 30분)
 * - 앱이 닫혀 있어도 WorkManager 가 깨어나 `TodoSyncWorker` 를 돌리고,
 *   서버에서 받은 변경은 저장소가 홈 화면 위젯까지 다시 그린다.
 *
 * 같은 이름의 고유 작업이라 여러 번 불러도 하나만 남는다.
 */
object TodoSyncScheduler {

    private const val TAG = "TodoSyncScheduler"

    /** 네트워크가 연결돼 있을 때만 실행한다(로그인 여부는 작업 안에서 한 번 더 확인). */
    fun constraints(): Constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    /** 30분마다 도는 주기 작업. 실패하면 10분부터 지수 간격으로 다시 시도한다. */
    fun request(): PeriodicWorkRequest =
        PeriodicWorkRequestBuilder<TodoSyncWorker>(
            BackgroundSyncPolicy.intervalMinutes(),
            TimeUnit.MINUTES,
        )
            .setConstraints(constraints())
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                BackgroundSyncPolicy.BACKOFF_MINUTES,
                TimeUnit.MINUTES,
            )
            .addTag(BackgroundSyncPolicy.UNIQUE_WORK_NAME)
            .build()

    /** 로그인 상태면 등록(이미 있으면 그대로 둔다 — 주기·다음 실행 시각을 흔들지 않는다). */
    fun ensure(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            BackgroundSyncPolicy.UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request(),
        )
    }

    /** 로그아웃 — 예약된 주기 작업을 지운다. */
    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(BackgroundSyncPolicy.UNIQUE_WORK_NAME)
    }

    /** 로그인 여부에 따라 등록/취소. 앱 시작·로그인·로그아웃에서 같은 규칙으로 부른다. */
    fun apply(context: Context, loggedIn: Boolean) {
        when (BackgroundSyncPolicy.scheduleFor(loggedIn)) {
            BackgroundSyncPolicy.Schedule.REGISTER -> ensure(context)
            BackgroundSyncPolicy.Schedule.CANCEL -> cancel(context)
        }
    }

    /**
     * 앱이 켜질 때(Application.onCreate) 로그인 상태면 예약을 보장한다.
     * WorkManager 초기화 문제 등으로 실패해도 앱 시작을 막지 않는다.
     */
    fun ensureIfLoggedIn(context: Context, loggedIn: Boolean) {
        runCatching { apply(context, loggedIn) }
            .onFailure { Log.w(TAG, "백그라운드 동기화 예약을 맞추지 못했어요", it) }
    }
}
