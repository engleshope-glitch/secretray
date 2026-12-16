package com.todomanager.todo.reminder

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.todomanager.todo.MainActivity
import com.todomanager.todo.R
import com.todomanager.todo.core.Todo
import com.todomanager.todo.core.TodoReminderPlan
import com.todomanager.todo.widget.TodoWidgetProvider

/**
 * 마감 알림을 실제로 띄우는 곳 — 알림 채널 하나(`todo_due`, 중요도 높음)만 쓴다.
 *
 * - 알림을 누르면 앱이 열리고, `완료` 단추를 누르면 앱을 열지 않고 완료된다
 *   (위젯 체크박스와 같은 경로 — 반복 할 일이면 다음 회차도 함께 생긴다).
 * - 안드로이드 13부터는 알림 권한(`POST_NOTIFICATIONS`)이 있어야 뜬다. 없으면 조용히 넘어간다
 *   (앱 시작 때 [MainActivity] 가 한 번 물어본다).
 * - 알림은 한 할 일에 하나 — 같은 id 로 다시 울리면 덮어쓴다.
 */
object TodoNotifications {

    private const val TAG = "TodoNotifications"
    const val CHANNEL_ID = "todo_due"
    private const val CHANNEL_NAME = "마감 알림"

    /** 알림 채널을 만든다(이미 있으면 그대로). 앱이 켜질 때마다 불러도 안전하다. */
    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
            description = "할 일 마감이 가까워지면 알려 줍니다"
            enableVibration(true)
            setShowBadge(true)
        }
        manager.createNotificationChannel(channel)
    }

    /** 알림을 띄울 수 있는 상태인가(안드로이드 13+ 권한 포함). */
    fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            if (granted != PackageManager.PERMISSION_GRANTED) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** 마감 알림 하나를 띄운다. 마감 정보가 없으면 아무 것도 하지 않는다. */
    @SuppressLint("MissingPermission") // 바로 위 canPost() 에서 권한·알림 설정을 확인한다.
    fun show(context: Context, todo: Todo, nowMillis: Long = System.currentTimeMillis()) {
        val due = todo.due ?: return
        ensureChannel(context)
        if (!canPost(context)) {
            Log.i(TAG, "알림 권한이 없어 마감 알림을 건너뜁니다")
            return
        }
        val app = context.applicationContext
        val title = TodoReminderPlan.phrase(due, nowMillis)
        val body = todo.text.replace('\n', ' ').trim()

        val open = PendingIntent.getActivity(
            app,
            TodoReminders.notificationId(todo.id),
            Intent(app, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val complete = PendingIntent.getBroadcast(
            app,
            TodoReminders.notificationId(todo.id) + 1,
            Intent(app, TodoWidgetProvider::class.java).apply {
                action = TodoWidgetProvider.ACTION_COMPLETE
                putExtra(TodoWidgetProvider.EXTRA_TODO_ID, todo.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(0, "완료", complete)
            .build()

        try {
            NotificationManagerCompat.from(app).notify(TodoReminders.notificationId(todo.id), notification)
        } catch (t: Throwable) {
            // 권한이 그 사이에 꺼졌거나 알림이 막힌 경우 — 앱은 그대로 둔다.
            Log.w(TAG, "마감 알림을 띄우지 못했어요", t)
        }
    }

    /** 띄워 둔 마감 알림을 지운다(완료·삭제). */
    fun cancel(context: Context, todoId: String) {
        runCatching { NotificationManagerCompat.from(context).cancel(TodoReminders.notificationId(todoId)) }
    }
}
