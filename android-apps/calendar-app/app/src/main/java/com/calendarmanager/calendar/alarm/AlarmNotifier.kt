package com.calendarmanager.calendar.alarm

import android.app.NotificationChannel
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.calendarmanager.calendar.MainActivity
import com.calendarmanager.calendar.R
import com.calendarmanager.calendar.core.Alarms
import com.calendarmanager.calendar.core.Categories
import com.calendarmanager.calendar.core.Dates
import com.calendarmanager.calendar.core.PlannedAlarm
import com.calendarmanager.calendar.data.CalendarPrefs

/**
 * 일정 알람을 상단바 알림으로 띄운다.
 *
 * - 제목: 일정 제목, 본문: `오후 2:30 · 업무`, 부가 표시: `오늘` 또는 `12.03 (목)`
 * - 알림을 누르면 앱이 그날 일정으로 열린다([MainActivity] `EXTRA_DATE`).
 * - 채널 하나(`일정 알람`, 중요도 높음)를 앱 시작·알림 때 만들어 둔다.
 */
object AlarmNotifier {

    const val CHANNEL_ID = "calendar_alarm"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "일정 알람",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "일정 시작 전에 알려 주는 알림"
            enableVibration(true)
            setShowBadge(true)
        }
        manager.createNotificationChannel(channel)
    }

    /** 기기가 다크 모드인가 — 분류 색의 밝은 톤을 고르는 데 쓴다. */
    private fun isNight(context: Context): Boolean =
        (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    /** 알람 하나를 알림으로 띄운다. 알림을 못 띄우는 상태면 조용히 넘어간다. */
    @SuppressLint("MissingPermission") // 바로 위에서 알림 권한·알림 설정을 확인한다.
    fun show(context: Context, alarm: PlannedAlarm) {
        if (!AlarmPermissions.notificationsAllowed(context)) return
        ensureChannel(context)
        // 분류 이름·색은 이 기기의 분류 목록에서 찾는다(사용자가 만든 분류 포함).
        val categories = Categories.forDocument(CalendarPrefs(context).loadDoc())
        val category = Categories.resolve(categories, alarm.kind.wire)
        val color = category.color.argb(isNight(context))
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm_notification)
            .setContentTitle(alarm.title)
            .setContentText(Alarms.notificationText(alarm.eventTime, category.name))
            .setSubText(Dates.formatShortDay(alarm.eventDate))
            .setWhen(alarm.triggerAt)
            .setShowWhen(true)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setColor(color)
            .setContentIntent(openEvent(context, alarm))
        runCatching {
            NotificationManagerCompat.from(context).notify(Alarms.requestCode(alarm), builder.build())
        }
    }

    fun cancel(context: Context, eventId: String, triggerAt: Long) {
        runCatching { NotificationManagerCompat.from(context).cancel(Alarms.requestCode(eventId, triggerAt)) }
    }

    private fun openEvent(context: Context, alarm: PlannedAlarm): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_CALENDAR)
            putExtra(MainActivity.EXTRA_DATE, alarm.eventDate)
        }
        val request = 5000 + (Alarms.requestCode(alarm) and 0xFFFF)
        return PendingIntent.getActivity(
            context,
            request,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
