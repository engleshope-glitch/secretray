package com.gamelauncher.app.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.gamelauncher.app.R
import com.gamelauncher.app.core.snapshot.SettingsSnapshot
import com.gamelauncher.app.core.snapshot.SnapshotSummary
import com.gamelauncher.app.receiver.RestoreReceiver

/**
 * 게임 실행 중 계속 떠 있는 "설정 복원" 알림.
 * 알림의 [설정 복원] 버튼을 누르면 실행 전 값으로 되돌린다.
 */
class RestoreNotifier(private val context: Context) {

    private val manager = context.getSystemService(NotificationManager::class.java)

    fun show(snapshot: SettingsSnapshot, gameLabel: String) {
        ensureChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val restoreIntent = Intent(context, RestoreReceiver::class.java)
            .setAction(ACTION_RESTORE)
        val restorePending = PendingIntent.getBroadcast(
            context,
            REQUEST_RESTORE,
            restoreIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val dismissIntent = Intent(context, RestoreReceiver::class.java)
            .setAction(ACTION_DISMISS_NOTIFICATION)
        val dismissPending = PendingIntent.getBroadcast(
            context,
            REQUEST_DISMISS,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val openApp = Intent(context, com.gamelauncher.app.MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val openPending = PendingIntent.getActivity(
            context,
            REQUEST_OPEN,
            openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_launcher)
            .setContentTitle("$gameLabel 실행 중 · 설정 적용됨")
            .setContentText("실행 전: ${SnapshotSummary.compact(snapshot)}")
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                "실행 전 설정으로 되돌릴 수 있어요.\n" + SnapshotSummary.compact(snapshot),
            ))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(0, "설정 복원", restorePending)
            .addAction(0, "알림만 끄기", dismissPending)
            .build()

        try {
            manager?.notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            // 알림 권한이 없으면 배너(앱 복귀 시)로만 복원할 수 있다.
        }
    }

    fun cancel() {
        try {
            manager?.cancel(NOTIFICATION_ID)
        } catch (e: Exception) {
            // 무시
        }
    }

    private fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "게임 실행 · 설정 복원",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "게임을 켠 동안 실행 전 설정으로 되돌리는 버튼을 제공합니다."
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager?.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "restore_settings"
        const val NOTIFICATION_ID = 4101
        const val ACTION_RESTORE = "com.gamelauncher.app.action.RESTORE_SETTINGS"
        const val ACTION_DISMISS_NOTIFICATION = "com.gamelauncher.app.action.DISMISS_RESTORE_NOTIFICATION"
        private const val REQUEST_RESTORE = 11
        private const val REQUEST_OPEN = 12
        private const val REQUEST_DISMISS = 13
    }
}
