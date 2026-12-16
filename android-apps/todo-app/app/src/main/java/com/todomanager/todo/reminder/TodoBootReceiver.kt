package com.todomanager.todo.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 기기가 다시 켜지거나, 앱이 업데이트되거나, 시각·시간대가 바뀌면 마감 알람을 다시 건다.
 *
 * 알람은 재부팅 때 안드로이드가 모두 지우고, 시간대가 바뀌면 "그날 14:30"이 가리키는 실제 시각도
 * 달라진다. 문서(기기 저장분)를 읽어 [TodoReminders.rescheduleFromPrefs] 로 장부를 맞춘다.
 */
class TodoBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            -> {
                TodoNotifications.ensureChannel(context)
                TodoReminders.rescheduleFromPrefs(context)
            }
        }
    }
}
