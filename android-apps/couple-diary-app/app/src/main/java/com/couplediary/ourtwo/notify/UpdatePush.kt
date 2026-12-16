package com.couplediary.ourtwo.notify

import android.Manifest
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
import com.couplediary.ourtwo.MainActivity
import com.couplediary.ourtwo.R
import com.couplediary.ourtwo.core.json.Json
import com.couplediary.ourtwo.core.json.JsonValue
import com.couplediary.ourtwo.widget.CouplePrefs

/**
 * 상대방 업데이트 알림을 **그리는** 쪽(v1.1.11).
 *
 * - 채널(`couple_updates`) 하나에 알림 하나(같은 tag/id)로 계속 덮어쓴다.
 * - 누르면 앱이 열린다(`from_couple_push` extra).
 * - Android 13+ 는 `POST_NOTIFICATIONS` 허용이 있어야 실제로 보인다.
 */
object UpdatePush {

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(PushLogic.CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            PushLogic.CHANNEL_ID,
            context.getString(R.string.notify_channel_updates),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.notify_channel_updates_desc)
            setShowBadge(true)
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }

    /** `granted` / `denied` / `ask`(아직 물어보지 않음) */
    fun permission(context: Context): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return "granted"
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) return "granted"
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager != null && !manager.areNotificationsEnabled()) return "denied"
        return "ask"
    }

    fun canPost(context: Context): Boolean = permission(context) == "granted"

    /** 푸시 한 건을 상단 알림으로. 보여 줬으면 true. */
    fun show(context: Context, title: String, body: String): Boolean {
        if (!canPost(context)) return false
        ensureChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(PushLogic.EXTRA_FROM_PUSH, true)
        }
        val pending = PendingIntent.getActivity(
            context,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, PushLogic.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify_update)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setContentIntent(pending)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(PushLogic.NOTIFICATION_TAG, PushLogic.NOTIFICATION_ID, notification)
            true
        } catch (e: SecurityException) {
            false
        }
    }

    /** 설정 카드(`🔔 상대방 업데이트 알림`)에 보여 줄 상태. 웹앱이 그대로 읽는다. */
    fun stateJson(context: Context): String {
        val prefs = CouplePrefs(context)
        return Json.encode(
            JsonValue.Obj.of(
                "enabled" to JsonValue.of(prefs.notifyEnabled()),
                "permission" to JsonValue.of(permission(context)),
                "deviceId" to JsonValue.of(prefs.deviceId()),
                "deviceName" to JsonValue.of(prefs.deviceName()),
                "lastCheck" to JsonValue.of(prefs.lastNotifiedAt()),
                "lastSummary" to JsonValue.of(prefs.lastNotifiedSummary()),
                "registered" to JsonValue.of(prefs.fcmToken().isNotEmpty()),
                "transport" to JsonValue.of("fcm"),
            ),
        )
    }
}
