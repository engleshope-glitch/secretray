package com.todomanager.todo.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.todomanager.todo.TodoApplication
import com.todomanager.todo.core.BackgroundSyncRunner

/**
 * 백그라운드 주기 동기화 작업 — WorkManager 가 30분마다 깨운다.
 *
 * 실제 판단(로그인 확인·재시도 여부)은 [BackgroundSyncRunner] 가 하고, 이 클래스는
 * 그 결과를 WorkManager 의 `Result` 로 옮기기만 한다.
 *
 * 동기화로 할 일이 바뀌면 저장소가 홈 화면 위젯을 자동으로 다시 그린다.
 */
class TodoSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repository = (applicationContext as? TodoApplication)?.repository
        if (repository == null) {
            Log.w(TAG, "앱 저장소를 찾지 못해 이번 동기화를 건너뜁니다")
            return Result.success()
        }

        val result = BackgroundSyncRunner.run(
            loggedIn = repository.isLoggedIn(),
            sync = { repository.syncNowAwaiting() },
        )
        return when (result.outcome) {
            BackgroundSyncRunner.Outcome.SYNCED -> {
                Log.i(TAG, "백그라운드 동기화 완료")
                Result.success()
            }

            BackgroundSyncRunner.Outcome.SKIPPED -> {
                Log.i(TAG, "백그라운드 동기화 건너뜀 — ${result.detail}")
                Result.success()
            }

            BackgroundSyncRunner.Outcome.RETRY -> {
                Log.w(TAG, "백그라운드 동기화 실패 — ${result.detail}")
                Result.retry()
            }
        }
    }

    companion object {
        private const val TAG = "TodoSyncWorker"
    }
}
