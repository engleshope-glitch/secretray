package com.calendarmanager.calendar.widget

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.calendarmanager.calendar.data.SyncStatus

/**
 * 위젯 새로고침(↻) 결과 안내.
 *
 * 사용자가 직접 누른 경우에만 짧은 토스트를 띄운다.
 * (30분 주기 WorkManager 동기화는 조용히 돈다 — [com.calendarmanager.calendar.work.WidgetSyncWorker])
 *
 * 토스트는 반드시 메인 스레드에서 보여야 하므로 `Handler(Looper.getMainLooper()).post` 로 넘긴다.
 */
object WidgetSyncSupport {

    const val MESSAGE_DONE = "동기화 완료"
    const val MESSAGE_OFFLINE = "오프라인 상태예요"
    const val MESSAGE_FAILED = "동기화하지 못했어요"
    const val MESSAGE_LOGIN = "먼저 로그인해 주세요"

    fun toast(context: Context, message: String) {
        val appContext = context.applicationContext
        Handler(Looper.getMainLooper()).post {
            runCatching { Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show() }
        }
    }

    fun resultMessage(loggedIn: Boolean, ok: Boolean, status: SyncStatus): String = when {
        !loggedIn -> MESSAGE_LOGIN
        status == SyncStatus.OFFLINE -> MESSAGE_OFFLINE
        !ok || status == SyncStatus.ERROR -> MESSAGE_FAILED
        else -> MESSAGE_DONE
    }
}
