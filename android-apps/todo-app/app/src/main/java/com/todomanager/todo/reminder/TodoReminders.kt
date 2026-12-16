package com.todomanager.todo.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.todomanager.todo.core.Todo
import com.todomanager.todo.core.TodoReminderPlan
import com.todomanager.todo.core.Todos
import com.todomanager.todo.data.TodoPrefs

/**
 * 마감 알림 예약 — [AlarmManager] 에 할 일마다 알람 하나를 걸어 둔다.
 *
 * - 알람은 **언제 울릴지**만 정한다(계산은 순수 함수 [TodoReminderPlan]). 여기서는 예약·취소만 한다.
 * - 정확한 알람(=`setExactAndAllowWhileIdle`)은 안드로이드 12부터 사용자가 허용해야 한다.
 *   허용하지 않았거나 예약이 거부되면 **조금 늦을 수 있는 알람**(`setAndAllowWhileIdle`)으로 물러난다.
 *   알림이 아예 안 오는 것보다 몇 분 늦는 편이 낫다.
 * - 기기에 남는 예약 장부(`todo_reminders` SharedPreferences)를 두어, 지운·완료한 할 일의
 *   알람만 골라 취소한다(매번 전부 지우고 다시 걸지 않는다 — 15초 자동 동기화 때도 조용하다).
 * - 앱이 꺼져 있어도 알람은 살아 있고, 재부팅·앱 업데이트·시각/시간대 변경 때
 *   [TodoBootReceiver] 가 장부를 다시 맞춘다.
 */
object TodoReminders {

    private const val TAG = "TodoReminders"
    private const val PREFS = "todo_reminders"
    private const val KEY_PLAN = "plan.v1"

    /** 알람을 거는 방송. */
    const val ACTION_DUE = "com.todomanager.todo.action.DUE_REMINDER"

    /** 방송에 실어 보내는 할 일 id. */
    const val EXTRA_TODO_ID = "todo_id"

    /** 지금 문서의 할 일들로 예약을 맞춘다(바뀐 것만 다시 건다). */
    fun reschedule(context: Context, todos: List<Todo>, nowMillis: Long = System.currentTimeMillis()) {
        val app = context.applicationContext
        val alarms = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val next = plans(todos, nowMillis)
        val stored = loadPlan(app)
        if (stored == next) return

        // 더 이상 계획에 없는 알람(완료·삭제·마감 변경)은 먼저 지운다.
        for (id in stored.keys - next.keys) cancelAlarm(app, alarms, id)
        for ((id, at) in next) {
            if (stored[id] != at) setAlarm(app, alarms, id, at)
        }
        savePlan(app, next)
    }

    /** 기기에 저장된 문서로 예약을 맞춘다(앱 시작·재부팅·시간대 변경). */
    fun rescheduleFromPrefs(context: Context, nowMillis: Long = System.currentTimeMillis()) {
        val doc = TodoPrefs(context).loadDoc()
        reschedule(context, Todos.fromDocument(doc), nowMillis)
    }

    /** 이미 울린 알람을 장부에서 지운다. */
    fun forget(context: Context, todoId: String) {
        val plan = loadPlan(context.applicationContext)
        if (plan.remove(todoId) != null) savePlan(context.applicationContext, plan)
    }

    /** 이 할 일의 알림을 지금 지운다(완료·삭제 직후). */
    fun cancel(context: Context, todoId: String) {
        val app = context.applicationContext
        val alarms = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        cancelAlarm(app, alarms, todoId)
        forget(app, todoId)
    }

    /** 모든 마감 알림을 지운다(로그아웃 등). */
    fun cancelAll(context: Context) {
        val app = context.applicationContext
        val alarms = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        for (id in loadPlan(app).keys) cancelAlarm(app, alarms, id)
        savePlan(app, LinkedHashMap())
    }

    /** 알림 id — 할 일 id 하나에 알림 하나. */
    fun notificationId(todoId: String): Int = todoId.hashCode()

    // ------------------------------ 예약 ------------------------------

    /** 울릴 알람만 골라 id → 시각(밀리초) 으로. 문서 순서와 무관하게 id 순으로 정렬해 둔다. */
    private fun plans(todos: List<Todo>, nowMillis: Long): LinkedHashMap<String, Long> {
        val out = LinkedHashMap<String, Long>()
        for (todo in todos.sortedBy { it.id }) {
            if (todo.done) continue
            val at = TodoReminderPlan.triggerMillis(todo.due, nowMillis) ?: continue
            out[todo.id] = at
        }
        return out
    }

    private fun setAlarm(app: Context, alarms: AlarmManager, todoId: String, at: Long) {
        val pending = pendingIntent(app, todoId)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarms.canScheduleExactAlarms()) {
                // 정확한 알람을 허용하지 않은 기기 — 조금 늦을 수 있지만 울린다.
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            } else {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "정확한 알람을 걸 수 없어 일반 알람으로 예약합니다", e)
            runCatching { alarms.set(AlarmManager.RTC_WAKEUP, at, pending) }
        } catch (t: Throwable) {
            Log.w(TAG, "마감 알람을 예약하지 못했어요", t)
        }
    }

    private fun cancelAlarm(app: Context, alarms: AlarmManager, todoId: String) {
        runCatching { alarms.cancel(pendingIntent(app, todoId)) }
    }

    private fun pendingIntent(app: Context, todoId: String): PendingIntent {
        val intent = Intent(app, TodoReminderReceiver::class.java).apply {
            action = ACTION_DUE
            putExtra(EXTRA_TODO_ID, todoId)
        }
        // 할 일 id 마다 다른 requestCode — 같은 id 면 같은 알람을 덮어쓴다.
        return PendingIntent.getBroadcast(
            app,
            todoId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    // ------------------------------ 장부 ------------------------------

    private fun loadPlan(context: Context): LinkedHashMap<String, Long> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PLAN, null)
            .orEmpty()
        val out = LinkedHashMap<String, Long>()
        if (raw.isEmpty()) return out
        for (part in raw.split(';')) {
            val at = part.lastIndexOf('@')
            if (at <= 0) continue
            val id = part.substring(0, at)
            val when_ = part.substring(at + 1).toLongOrNull() ?: continue
            out[id] = when_
        }
        return out
    }

    private fun savePlan(context: Context, plan: Map<String, Long>) {
        val raw = plan.entries.joinToString(";") { "${it.key}@${it.value}" }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PLAN, raw)
            .apply()
    }
}
