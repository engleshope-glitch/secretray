package com.picklechat.app.alarm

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
import com.picklechat.app.MainActivity
import com.picklechat.app.R
import com.picklechat.app.core.ChatMessage
import com.picklechat.app.core.MessageAlert

/**
 * 새 메시지 알림 — 채널을 만들고 한 줄로 띄운다.
 *
 * 알림을 누르면 단톡방이 열리고, 그때 페이지가 서버에서 새 글을 받아 화면에 붙인다.
 *
 * 알림은 **한 번 확인하면 바로 사라져야** 한다. 그래서 세 겹으로 지운다.
 * ① 알림 자체에 `setAutoCancel(true)` — 알림을 눌러 들어오면 시스템이 지운다.
 * ② 앱 화면이 뜰 때(`onCreate`·`onResume`·`onNewIntent`) [cancelAll] — 아이콘·최근 앱으로
 *    들어와도 남지 않는다(이 경로는 시스템이 지워 주지 않는다).
 * ③ 화면이 알린 글까지 다 받아 왔을 때([com.picklechat.app.core.ReadReceipt]) [cancelAll].
 */
object MessageNotifier {

    const val CHANNEL_ID = "pickle_chat"
    const val NOTIFICATION_ID = 5201

    /** 알림을 눌렀을 때 여는 화면의 요청 번호(PendingIntent 갱신용). */
    private const val REQUEST_CODE = 1

    /** 알림 탭으로 열린 Intent 임을 표시하는 extra 이름. */
    const val EXTRA_FROM_NOTIFICATION = "from_notification"

    /** 알림 채널을 만든다(Android 8.0+, 여러 번 불러도 안전). */
    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "새 메시지",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "피클 단톡방에 새 글이 올라오면 알려 드려요."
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
     * 이 앱이 띄운 알림을 모두 지운다 — 앱으로 돌아왔을 때·알린 글을 다 읽었을 때.
     *
     * 알림을 지우는 데는 권한이 필요 없어서 알림을 꺼 둔 기기에서도 안전하다.
     * (내려받기 알림은 다운로드 관리자 이름으로 뜨므로 여기에 걸리지 않는다)
     */
    fun cancelAll(context: Context) {
        NotificationManagerCompat.from(context).cancelAll()
    }

    /** 새 글 묶음을 알림으로 띄운다. 띄웠으면 true. */
    @SuppressLint("MissingPermission") // 바로 위 [canNotify] 로 권한을 확인한다.
    fun notifyNew(context: Context, messages: List<ChatMessage>): Boolean {
        if (messages.isEmpty()) return false
        if (!canNotify(context)) return false
        ensureChannel(context)
        val title = MessageAlert.title(messages.size)
        val text = MessageAlert.body(messages)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_pickle)
            .setColor(ContextCompat.getColor(context, R.color.brand))
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(contentIntent(context))
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            true
        } catch (e: SecurityException) {
            false
        }
    }

    /** 설정의 '미리 보기' — 실제 알림과 같은 모양으로 한 번 띄운다. */
    @SuppressLint("MissingPermission") // 바로 위 [canNotify] 로 권한을 확인한다.
    fun preview(context: Context): Boolean {
        if (!canNotify(context)) return false
        ensureChannel(context)
        val sample = listOf(
            ChatMessage(id = 1L, sender = "방울", content = "새 메시지 알림이 이렇게 도착해요"),
        )
        return notifyNew(context, sample)
    }

    private fun contentIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            // 이미 열려 있는 단톡방 화면을 그대로 쓴다(같은 화면이 겹쳐 쌓이지 않게).
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
            // v1.3.6 — 알림으로 돌아온 것을 표시해 두고, 어느 경로로 깨든 화면 생존을 확인한다.
            putExtra(EXTRA_FROM_NOTIFICATION, true)
        }
        return PendingIntent.getActivity(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
