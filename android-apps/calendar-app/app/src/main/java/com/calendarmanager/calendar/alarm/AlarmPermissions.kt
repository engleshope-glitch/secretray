package com.calendarmanager.calendar.alarm

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * 알람에 필요한 권한 상태.
 *
 * - **알림**(`POST_NOTIFICATIONS`): Android 13(API 33)부터 런타임 권한. 없으면 상단바에 뜨지 않는다.
 * - **정확한 알람**(`SCHEDULE_EXACT_ALARM`): Android 12(API 31)부터 사용자가 끌 수 있다.
 *   끄여 있으면 [AlarmScheduler] 가 `setAndAllowWhileIdle`(수 분 늦을 수 있음)로 대신 건다.
 */
object AlarmPermissions {

    /** Android 13+ 에서만 런타임 요청이 필요하다. */
    val needsRuntimeRequest: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /** 상단바 알림을 띄울 수 있는가(권한 + 사용자가 앱 알림을 끄지 않았는가). */
    fun notificationsAllowed(context: Context): Boolean {
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return granted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** 정확한 시각에 울릴 수 있는가. */
    fun exactAlarmsAllowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val manager = context.getSystemService(AlarmManager::class.java) ?: return false
        return manager.canScheduleExactAlarms()
    }
}
