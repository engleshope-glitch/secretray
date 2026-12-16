package com.memomanager.memo.widget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.memomanager.memo.MemoApplication

/**
 * 30분마다(네트워크 연결 시) 도는 백그라운드 동기화.
 *
 * 로그인 상태일 때만 Supabase 에서 메모를 받아 오고, 받아 온 뒤 위젯을 다시 그린다.
 * 서버 오류·오프라인이면 WorkManager 가 정한 backoff 로 다시 시도한다.
 *
 * 이 경로는 **토스트를 띄우지 않는다** — 사용자가 누른 것이 아니라서 알림이 방해가 된다.
 * (`↻` 를 직접 누른 경우만 [WidgetSync.refreshFromWidget] 이 결과를 알린다.)
 */
class WidgetSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repository = (applicationContext as? MemoApplication)?.repository
            ?: return Result.success()

        // 로그아웃 상태면 할 일이 없다(로그아웃 시 작업도 취소되지만 한 번 더 확인).
        if (!repository.isLoggedIn) return Result.success()

        val result = repository.syncThenRefreshWidget()
        val failed = result == WidgetRefreshResult.OFFLINE || result == WidgetRefreshResult.FAILED
        return if (failed && repository.isLoggedIn) Result.retry() else Result.success()
    }
}
