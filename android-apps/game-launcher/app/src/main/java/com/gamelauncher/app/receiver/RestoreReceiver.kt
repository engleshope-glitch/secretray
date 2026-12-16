package com.gamelauncher.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.gamelauncher.app.data.LaunchCoordinator
import com.gamelauncher.app.data.RestoreNotifier
import com.gamelauncher.app.data.toastShort

/** 복원 알림의 [설정 복원] 버튼을 처리한다. */
class RestoreReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            ACTION_RESTORE -> restoreNow(context)
            ACTION_DISMISS -> {
                // 알림만 끄고 스냅샷은 남긴다. 앱으로 돌아오면 복원 배너로 되돌릴 수 있다.
                RestoreNotifier(context).cancel()
                context.toastShort("복원 알림을 껐습니다. 앱의 복원 배너에서 되돌릴 수 있어요.")
            }
        }
    }

    private fun restoreNow(context: Context) {
        val report = LaunchCoordinator(context).restoreSettings()
        val message = when {
            report.restored.isEmpty() && report.failed.isEmpty() -> "복원할 설정이 없습니다."
            report.isClean -> "실행 전 설정으로 되돌렸습니다 (${report.restored.joinToString(" · ")})"
            report.restored.isEmpty() -> "복원하지 못했습니다: ${report.failed.joinToString(" · ")}"
            else -> "일부 복원: ${report.restored.joinToString(" · ")} / 실패: ${report.failed.joinToString(" · ")}"
        }
        context.toastShort(message)
    }

    companion object {
        const val ACTION_RESTORE = RestoreNotifier.ACTION_RESTORE
        const val ACTION_DISMISS = RestoreNotifier.ACTION_DISMISS_NOTIFICATION
    }
}
