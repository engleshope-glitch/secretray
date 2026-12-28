package com.pickle.workboardwidget.data

import android.content.Context

/** 위젯을 그릴 때 쓰는 자료 한 벌 — 마지막으로 받은 사본 + 갱신 시각 + 오프라인 여부. */
data class WorkBoardState(
    val tasks: List<WorkTask>,
    val fetchedAtMs: Long,
    val offline: Boolean,
    val hasCache: Boolean,
)

/**
 * 마지막으로 받은 Supabase 응답(원문 JSON)과 성공 시각을 SharedPreferences 에 둔다.
 * 네트워크가 안 되면 이 캐시를 `(오프라인)` 배지와 함께 그대로 보여 준다.
 */
class WorkBoardStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun raw(): String? = prefs.getString(KEY_RAW, null)

    fun fetchedAtMs(): Long = prefs.getLong(KEY_FETCHED, 0L)

    fun lastFailed(): Boolean = prefs.getBoolean(KEY_FAILED, false)

    fun save(raw: String, fetchedAtMs: Long) {
        prefs.edit()
            .putString(KEY_RAW, raw)
            .putLong(KEY_FETCHED, fetchedAtMs)
            .putBoolean(KEY_FAILED, false)
            .apply()
    }

    fun markFailed() {
        prefs.edit().putBoolean(KEY_FAILED, true).apply()
    }

    fun state(): WorkBoardState {
        val raw = raw()
        val tasks = WorkBoardLogic.parseTasks(raw) ?: emptyList()
        return WorkBoardState(
            tasks = tasks,
            fetchedAtMs = fetchedAtMs(),
            offline = lastFailed(),
            hasCache = raw != null,
        )
    }

    companion object {
        const val PREFS_NAME = "workboard-widget-v1"
        const val KEY_RAW = "tasks_raw"
        const val KEY_FETCHED = "fetched_at_ms"
        const val KEY_FAILED = "last_refresh_failed"
    }
}
