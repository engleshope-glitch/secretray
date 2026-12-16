package com.carlog.app.alarm

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.carlog.app.MainActivity
import com.carlog.app.R
import com.carlog.app.core.AlertReport
import com.carlog.app.core.AlertSettings

/**
 * 소모품 교체 알림 — 알림 채널 만들기와 띄우기.
 *
 * 알림을 누르면 차계부 앱이 열리면서 소모품 화면으로 이동한다([MainActivity] 의 `open` extra).
 */
object MaintNotifier {

    const val CHANNEL_ID = "carlog_maint"
    const val NOTIFICATION_ID = 4101

    /** 알림을 눌렀을 때 앱에 넘기는 값 — `maint` 면 소모품 화면으로 간다. */
    const val EXTRA_OPEN = "open"
    const val OPEN_MAINT = "maint"

    /** 알림 채널을 만든다(Android 8.0+, 여러 번 불러도 안전). */
    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "소모품 교체 알림",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "엔진오일·타이어처럼 교체 시기가 된 소모품을 매일 한 번 알려 드려요."
            enableVibration(true)
            setShowBadge(true)
        }
        manager.createNotificationChannel(channel)
    }

    /** 알림을 띄울 수 있는 상태인가(Android 13+ 런타임 권한 + 시스템 알림 켜짐). */
    fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /**
     * 점검 결과를 알림으로 띄운다. 띄웠으면 true.
     * 알림이 꺼져 있거나(권한·시스템 설정) 알릴 것이 없으면 false.
     */
    @SuppressLint("MissingPermission") // 바로 위 [canNotify] 로 권한을 확인한다.
    fun post(context: Context, report: AlertReport, settings: AlertSettings): Boolean {
        if (!settings.enabled || report.isEmpty) return false
        if (!canNotify(context)) return false
        ensureChannel(context)
        return try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, build(context, report))
            true
        } catch (e: SecurityException) {
            false
        }
    }

    /** 설정 화면의 '미리 보기' — 실제 알림과 같은 모양으로 한 번 띄운다. */
    @SuppressLint("MissingPermission") // 바로 위 [canNotify] 로 권한을 확인한다.
    fun preview(context: Context): Boolean {
        if (!canNotify(context)) return false
        ensureChannel(context)
        val sample = AlertReport(
            due = listOf(
                com.carlog.app.core.AlertLine(
                    status = com.carlog.app.core.AlertStatus.DUE,
                    vehicleName = "내 차",
                    name = "엔진오일",
                    icon = "🛢️",
                    remainKm = -320,
                    remainDays = -3,
                ),
            ),
        )
        return try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, build(context, sample))
            true
        } catch (e: SecurityException) {
            false
        }
    }

    private fun build(context: Context, report: AlertReport) = NotificationCompat.Builder(
        context,
        CHANNEL_ID,
    )
        .setSmallIcon(R.drawable.ic_stat_carlog)
        .setColor(ContextCompat.getColor(context, R.color.brand))
        .setContentTitle(report.title())
        .setContentText(report.text())
        .setStyle(NotificationCompat.BigTextStyle().bigText(report.bigText()))
        .setCategory(NotificationCompat.CATEGORY_REMINDER)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setAutoCancel(true)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .setOnlyAlertOnce(false)
        .setContentIntent(contentIntent(context))
        .build()

    private fun contentIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            putExtra(EXTRA_OPEN, OPEN_MAINT)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return PendingIntent.getActivity(
            context,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
