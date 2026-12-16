package com.calendarmanager.calendar.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * 일정 알람이 울릴 때 — 상단바 알림을 띄우고, 다음 알람을 다시 계획한다.
 *
 * 울릴 무렵 사용자가 일정을 지웠거나 완료 체크했거나 알람 시점을 바꿨으면 알림을 띄우지 않는다
 * ([AlarmScheduler.stillValid]).
 */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AlarmScheduler.ACTION_ALARM) return
        val appContext = context.applicationContext
        val incoming = AlarmScheduler.alarmFromIntent(intent) ?: return
        try {
            val alarm = AlarmScheduler.stillValid(appContext, incoming.eventId, incoming.triggerAt)
            if (alarm == null) {
                AlarmScheduler.reschedule(appContext)
                return
            }
            // 시계가 앞으로 크게 움직인 경우처럼 아직 먼 알람이면 띄우지 않고 다시 건다.
            if (alarm.triggerAt > System.currentTimeMillis() + 60_000L) {
                AlarmScheduler.reschedule(appContext)
                return
            }
            AlarmNotifier.show(appContext, alarm.copy(title = alarm.title.ifEmpty { incoming.title }))
        } catch (t: Throwable) {
            Log.w(TAG, "알람을 띄우지 못했어요", t)
        } finally {
            // 지난 알람은 목록에서 빠지고, 남은 회차·다음 일정이 새로 걸린다.
            runCatching { AlarmScheduler.reschedule(appContext) }
        }
    }

    companion object {
        private const val TAG = "AlarmReceiver"
    }
}
