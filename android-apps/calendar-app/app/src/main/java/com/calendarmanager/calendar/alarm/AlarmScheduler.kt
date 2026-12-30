package com.calendarmanager.calendar.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.calendarmanager.calendar.core.AlarmMode
import com.calendarmanager.calendar.core.Alarms
import com.calendarmanager.calendar.core.Event
import com.calendarmanager.calendar.core.EventKind
import com.calendarmanager.calendar.core.Events
import com.calendarmanager.calendar.core.PlannedAlarm
import com.calendarmanager.calendar.data.CalendarPrefs

/**
 * 일정 알람을 `AlarmManager` 에 걸고/취소한다.
 *
 * - 앱이 일정을 고치거나(추가·수정·삭제·완료·분류 변경) 클라우드에서 받아올 때마다
 *   [reschedule] 로 **전부 지우고 지금 문서 기준으로 다시 건다**(남는 알람이 생기지 않게).
 * - [BootReceiver] 가 기기 재부팅 뒤 같은 일을 한다.
 * - 알람이 울리면 [AlarmReceiver] 가 알림을 띄우고 다시 [reschedule] 해 다음 회차를 건다.
 *
 * 걸어 둔 알람의 요청 번호는 [CalendarPrefs.scheduledAlarmCodes] 에 남겨, 다음 계획 때 취소한다.
 */
object AlarmScheduler {

    const val ACTION_ALARM = "com.calendarmanager.calendar.action.EVENT_ALARM"
    const val EXTRA_EVENT_ID = "com.calendarmanager.calendar.extra.ALARM_EVENT_ID"
    const val EXTRA_TRIGGER_AT = "com.calendarmanager.calendar.extra.ALARM_TRIGGER_AT"
    const val EXTRA_TITLE = "com.calendarmanager.calendar.extra.ALARM_TITLE"
    const val EXTRA_KIND = "com.calendarmanager.calendar.extra.ALARM_KIND"
    const val EXTRA_EVENT_DATE = "com.calendarmanager.calendar.extra.ALARM_EVENT_DATE"
    const val EXTRA_EVENT_TIME = "com.calendarmanager.calendar.extra.ALARM_EVENT_TIME"

    private const val TAG = "AlarmScheduler"

    /** 지금 문서·알람 설정으로 알람을 모두 다시 건다. */
    fun reschedule(context: Context) {
        val appContext = context.applicationContext
        val prefs = CalendarPrefs(appContext)
        val now = System.currentTimeMillis()
        val planned = Alarms.plan(
            events = Events.display(Events.fromDocument(prefs.loadDoc())),
            settings = prefs.loadAlarms(),
            nowMillis = now,
        )
        val manager = appContext.getSystemService(AlarmManager::class.java)
        if (manager == null) {
            Log.w(TAG, "AlarmManager 를 쓸 수 없어 알람을 걸지 못했어요")
            return
        }
        for (code in prefs.scheduledAlarmCodes()) {
            runCatching { cancelIntent(appContext, code)?.let { manager.cancel(it) } }
        }
        val exact = AlarmPermissions.exactAlarmsAllowed(appContext)
        val codes = ArrayList<Int>(planned.size)
        for (alarm in planned) {
            val pending = pendingIntent(appContext, alarm) ?: continue
            runCatching {
                when {
                    exact -> manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, alarm.triggerAt, pending)
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ->
                        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, alarm.triggerAt, pending)
                    else -> manager.set(AlarmManager.RTC_WAKEUP, alarm.triggerAt, pending)
                }
                codes.add(Alarms.requestCode(alarm))
            }.onFailure { t ->
                // 정확한 알람 권한을 도중에 잃는 등 — 대략 알람으로 한 번 더 시도한다.
                Log.w(TAG, "알람을 걸지 못했어요: ${alarm.title}", t)
                runCatching {
                    manager.set(AlarmManager.RTC_WAKEUP, alarm.triggerAt, pending)
                    codes.add(Alarms.requestCode(alarm))
                }
            }
        }
        prefs.setScheduledAlarmCodes(codes)
    }

    /** 알람 하나를 즉시 취소한다(일정을 지웠을 때 바로). */
    fun cancel(context: Context, eventId: String, triggerAt: Long) {
        val appContext = context.applicationContext
        val manager = appContext.getSystemService(AlarmManager::class.java) ?: return
        val code = Alarms.requestCode(eventId, triggerAt)
        runCatching { cancelIntent(appContext, code)?.let { manager.cancel(it) } }
    }

    /** 알림까지 함께 지운다. */
    fun cancelWithNotification(context: Context, eventId: String, triggerAt: Long) {
        cancel(context, eventId, triggerAt)
        AlarmNotifier.cancel(context, eventId, triggerAt)
    }

    /**
     * 알람 방송이 아직 유효한지 확인한다.
     * 지운 일정·완료한 일정·바뀐 알람 설정이면 null 을 돌려준다(울리지 않는다).
     */
    fun stillValid(context: Context, eventId: String, triggerAt: Long): PlannedAlarm? {
        val prefs = CalendarPrefs(context.applicationContext)
        val events = Events.display(Events.fromDocument(prefs.loadDoc()))
        val event = events.firstOrNull { it.id == eventId } ?: return null
        if (event.done) return null
        val alarms = prefs.loadAlarms()
        val seriesReminder = Alarms.seriesReminders(events)
        // 문서의 알림(reminder)이 먼저, 값이 없는 옛 일정은 기기 알람 설정을 따른다.
        val setting = Alarms.settingOf(event, alarms, seriesReminder) ?: return null
        if (!setting.enabled) return null
        val at = Alarms.triggerAt(setting, event.date, event.time) ?: return null
        if (at != triggerAt) return null
        return PlannedAlarm(
            eventId = event.id,
            settingId = Alarms.ownerId(event, alarms, seriesReminder),
            title = event.title,
            kind = event.kind,
            triggerAt = at,
            eventDate = event.date,
            eventTime = event.time,
        )
    }

    /** 알람 방송에 실어 보낼 값(테스트·진단용으로 공개). */
    fun intentFor(context: Context, alarm: PlannedAlarm): Intent =
        Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_ALARM
            setPackage(context.packageName)
            putExtra(EXTRA_EVENT_ID, alarm.eventId)
            putExtra(EXTRA_TRIGGER_AT, alarm.triggerAt)
            putExtra(EXTRA_TITLE, alarm.title)
            putExtra(EXTRA_KIND, alarm.kind.wire)
            putExtra(EXTRA_EVENT_DATE, alarm.eventDate)
            putExtra(EXTRA_EVENT_TIME, alarm.eventTime)
        }

    /** 방송에서 읽은 값으로 알림 내용을 만든다(울릴 시각이 지금과 맞는 것은 [stillValid] 가 확인). */
    fun alarmFromIntent(intent: Intent): PlannedAlarm? {
        val id = intent.getStringExtra(EXTRA_EVENT_ID) ?: return null
        val triggerAt = intent.getLongExtra(EXTRA_TRIGGER_AT, 0L)
        if (id.isEmpty() || triggerAt <= 0L) return null
        return PlannedAlarm(
            eventId = id,
            settingId = id,
            title = intent.getStringExtra(EXTRA_TITLE).orEmpty(),
            kind = EventKind.of(intent.getStringExtra(EXTRA_KIND)),
            triggerAt = triggerAt,
            eventDate = intent.getStringExtra(EXTRA_EVENT_DATE).orEmpty(),
            eventTime = intent.getStringExtra(EXTRA_EVENT_TIME).orEmpty(),
        )
    }

    private fun pendingIntent(context: Context, alarm: PlannedAlarm): PendingIntent? =
        runCatching {
            PendingIntent.getBroadcast(
                context,
                Alarms.requestCode(alarm),
                intentFor(context, alarm),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }.getOrNull()

    private fun cancelIntent(context: Context, code: Int): PendingIntent? = runCatching {
        PendingIntent.getBroadcast(
            context,
            code,
            Intent(context, AlarmReceiver::class.java).setAction(ACTION_ALARM),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
    }.getOrNull()

    /** 알람 설정이 하나도 없는가(위젯·설정 화면 안내용). */
    fun hasAlarms(context: Context): Boolean {
        val prefs = CalendarPrefs(context)
        val events = Events.display(Events.fromDocument(prefs.loadDoc()))
        if (events.any { it.reminder >= 0 && !it.done }) return true
        return prefs.loadAlarms().values.any { it.enabled && it.mode != AlarmMode.NONE }
    }

    /** 진단·테스트용: 지금 계획되는 알람. */
    fun planNow(context: Context, nowMillis: Long = System.currentTimeMillis()): List<PlannedAlarm> {
        val prefs = CalendarPrefs(context)
        return Alarms.plan(
            events = Events.display(Events.fromDocument(prefs.loadDoc())),
            settings = prefs.loadAlarms(),
            nowMillis = nowMillis,
        )
    }

    /** 일정 한 건이 지금 알람을 가지고 있는가. */
    fun alarmOwnerId(event: Event, alarms: Map<String, com.calendarmanager.calendar.core.AlarmSetting>): String? {
        if (alarms[event.id] != null) return event.id
        val key = event.seriesKey
        return if (key.isNotEmpty() && alarms[key] != null) key else null
    }
}
