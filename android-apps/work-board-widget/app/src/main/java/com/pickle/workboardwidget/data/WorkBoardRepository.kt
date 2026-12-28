package com.pickle.workboardwidget.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.pickle.workboardwidget.widget.WorkBoardWidgetProvider

/**
 * 새로고침 한 번의 흐름 — 받기 → 성공하면 캐시 저장, 실패하면 실패 표시 → 위젯 다시 그리기.
 * 위젯 `↻`·앱 실행·30분 주기 갱신이 모두 이 한 길을 쓴다.
 */
object WorkBoardRepository {

    private const val TAG = "WorkBoardRepository"
    private val lock = Any()

    data class Outcome(val ok: Boolean, val message: String)

    /** 네트워크를 타므로 작업 스레드에서 부른다. */
    fun refresh(context: Context, showToast: Boolean = false): Outcome {
        val app = context.applicationContext
        val outcome = synchronized(lock) {
            val store = WorkBoardStore(app)
            val res = WorkBoardApi.fetchTasks()
            val tasks = if (res.code in 200..299) WorkBoardLogic.parseTasks(res.body) else null
            if (res.code in 200..299 && tasks != null) {
                store.save(res.body, System.currentTimeMillis())
                val c = WorkBoardLogic.counts(tasks)
                Outcome(true, "새로고침 완료 · 진행 중 ${c.inProgress}건 · 루틴 ${c.routine}건")
            } else {
                store.markFailed()
                val why = if (res.code == 0) "인터넷 연결을 확인해 주세요" else "서버 응답 ${res.code}"
                Outcome(false, "오프라인 · 마지막 기록을 표시해요 ($why)")
            }
        }
        runCatching { WorkBoardWidgetProvider.updateAll(app) }
            .onFailure { Log.w(TAG, "위젯을 다시 그리지 못했어요", it) }
        if (showToast) {
            Handler(Looper.getMainLooper()).post {
                runCatching {
                    Toast.makeText(app, outcome.message, Toast.LENGTH_SHORT).show()
                }
            }
        }
        return outcome
    }
}
