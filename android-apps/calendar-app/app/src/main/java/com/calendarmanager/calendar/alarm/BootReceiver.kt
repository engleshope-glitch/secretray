package com.calendarmanager.calendar.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 기기 재부팅·앱 업데이트·시각 변경 뒤 예정된 알람을 다시 건다.
 *
 * `AlarmManager` 에 걸어 둔 알람은 재부팅하면 사라진다. 알람 설정은 기기 저장소에 남아 있으므로
 * [AlarmScheduler.reschedule] 로 문서(일정)·알람 설정에서 그대로 다시 계획한다.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
            -> {
                // 방송 리시버는 메인 스레드에서 돈다 — 문서 읽기가 길어져도 끊기지 않게 goAsync() 로 붙잡는다.
                val pending = goAsync()
                val appContext = context.applicationContext
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        AlarmScheduler.reschedule(appContext)
                    } catch (t: Throwable) {
                        Log.w(TAG, "재부팅 뒤 알람을 다시 걸지 못했어요", t)
                    } finally {
                        runCatching { pending.finish() }
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "BootReceiver"
    }
}
