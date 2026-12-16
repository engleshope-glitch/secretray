package com.todomanager.todo.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.todomanager.todo.core.Todos
import com.todomanager.todo.data.TodoPrefs

/**
 * 마감 알람이 울릴 때 [TodoReminders] 가 보내는 방송 — 그 할 일의 알림을 띄운다.
 *
 * - 그 사이 지웠거나 이미 완료한 할 일이면 아무 것도 하지 않는다(알림이 남지 않게).
 * - 앱이 켜져 있지 않아도 이 리시버가 저장소에서 문서를 직접 읽어 처리한다.
 */
class TodoReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TodoReminders.ACTION_DUE) return
        val todoId = intent.getStringExtra(TodoReminders.EXTRA_TODO_ID) ?: return
        val todo = Todos.fromDocument(TodoPrefs(context).loadDoc()).firstOrNull { it.id == todoId } ?: return
        // 울린 알람은 장부에서 지워, 나중에 같은 할 일을 다시 예약할 수 있게 한다.
        TodoReminders.forget(context, todoId)
        if (todo.done || todo.due == null) return
        TodoNotifications.show(context, todo)
    }
}
