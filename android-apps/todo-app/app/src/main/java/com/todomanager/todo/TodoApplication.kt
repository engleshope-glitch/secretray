package com.todomanager.todo

import android.app.Application
import com.todomanager.todo.data.TodoPrefs
import com.todomanager.todo.data.TodoRepository
import com.todomanager.todo.work.TodoSyncScheduler

/**
 * 앱 프로세스 하나에 저장소·동기화를 하나만 둔다.
 * (화면 회전이나 위젯 갱신 때 같은 문서를 두 곳에서 고치지 않도록)
 */
class TodoApplication : Application() {

    val repository: TodoRepository by lazy { TodoRepository(this) }

    override fun onCreate() {
        super.onCreate()
        // 앱을 켤 때마다 로그인 상태면 30분 주기 백그라운드 동기화 예약을 보장한다
        // (예약이 지워졌거나 예전 버전에서 올라온 경우에도 다시 잡힌다).
        TodoSyncScheduler.ensureIfLoggedIn(this, TodoPrefs(this).loadSession() != null)
    }
}
