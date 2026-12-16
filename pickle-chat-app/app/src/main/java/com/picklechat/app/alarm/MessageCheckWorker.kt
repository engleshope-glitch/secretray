package com.picklechat.app.alarm

import android.content.Context
import android.util.Log
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.picklechat.app.core.MessagePoller
import com.picklechat.app.core.PollStatus
import com.picklechat.app.push.AppForeground

/**
 * 백그라운드에서 단톡방 테이블을 한 번 읽고, 앱을 닫아 둔 사이 온 새 글을 알린다.
 *
 * 안드로이드 WorkManager 의 최소 주기는 15분이라 그보다 자주는 깨어나지 않는다.
 * 앱을 열어 둔 동안에는 웹앱이 3.5초마다 동기화하므로, 이 작업은 **앱 밖에 있을 때**를 맡는다.
 */
class MessageCheckWorker(
    context: Context,
    params: WorkerParameters,
) : Worker(context, params) {

    override fun doWork(): Result {
        val prefs = AlertPrefs(applicationContext)
        if (!prefs.enabled) return Result.success()
        val api = prefs.api()
        if (api == null) {
            // 아직 웹앱을 한 번도 열지 않아 접속 정보가 없다 — 다음 주기에 다시 본다.
            return Result.success()
        }
        val result = MessagePoller(HttpUrlGet()).poll(api, prefs.cursor)
        when (result.status) {
            PollStatus.NEW, PollStatus.BASELINE -> prefs.cursor = result.cursor
            PollStatus.FAILED -> Log.w(TAG, "새 메시지 점검 실패(다음 주기에 다시 시도)")
            PollStatus.DISABLED, PollStatus.NO_NEW -> Unit
        }
        if (result.shouldNotify && !AppForeground.visible) {
            // 화면을 보고 있는 동안은 웹앱이 이미 새 글을 붙였다 — 알림을 띄우면 상태 바에 남는다.
            MessageNotifier.notifyNew(applicationContext, result.messages)
        }
        return Result.success()
    }

    companion object {
        private const val TAG = "PickleChatWorker"
    }
}
