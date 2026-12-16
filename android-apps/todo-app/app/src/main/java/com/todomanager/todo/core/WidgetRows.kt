package com.todomanager.todo.core

import com.todomanager.todo.core.json.JsonValue
import java.time.ZoneId

/**
 * 홈 화면 위젯이 보여 줄 목록과, 위젯에서 바로 완료할 때의 문서 변경.
 *
 * 안드로이드 클래스에 기대지 않는 순수 함수라 단위 테스트로 그대로 검증한다.
 * (위젯 리시버는 이 결과를 RemoteViews 로 그리기만 한다.)
 */
object WidgetRows {

    data class Snapshot(
        /** 위젯에 그릴 줄(안 끝난 일만, 📌 고정 먼저, 최근 것 위). */
        val rows: List<Todo>,
        /** 안 끝난 일 전체 개수. */
        val remaining: Int,
        /** 끝낸 일 전체 개수(참고용). */
        val done: Int,
    ) {
        val overflow: Int get() = (remaining - rows.size).coerceAtLeast(0)
        val isEmpty: Boolean get() = remaining == 0
    }

    /**
     * 위젯이 그릴 목록 — [filter] 가 `전체` 면 모든 분류, 분류 탭이면 그 분류만.
     * `남은 n개`·`완료 n개` 도 그 범위 안에서 센다.
     */
    fun snapshot(
        doc: JsonValue.Obj?,
        maxRows: Int,
        filter: TodoFilter = TodoFilter.All,
        sort: TodoSort = TodoSort.RECENT,
    ): Snapshot {
        val all = Todos.fromDocument(doc)
        val scoped = all.filter { filter.matches(it) }
        val remaining = Todos.sort(scoped, sort).filter { !it.done }
        return Snapshot(
            rows = remaining.take(maxRows.coerceAtLeast(0)),
            remaining = remaining.size,
            done = scoped.count { it.done },
        )
    }
}

/** 위젯 체크박스 탭이 하는 일 — 앱을 열지 않고 그 할 일을 완료로 바꾼다. */
object TodoQuickAction {

    data class Result(
        /** 완료 표시를 반영한 새 문서. */
        val doc: JsonValue.Obj,
        val todo: Todo,
        /** 실제로 바뀌었는지(이미 완료였으면 false). */
        val changed: Boolean,
    )

    /**
     * [doc] 의 [id] 할 일을 완료로 표시한 새 문서를 만든다.
     * 없는 id 면 null. 이미 완료면 [Result.changed] 가 false 이고 문서는 그대로다.
     * 문서 시각(`meta.domains.todos`)도 [now] 로 갱신해 다른 기기와 맞춘다.
     *
     * v1.0.12 — 반복 할 일이면 **다음 회차를 새 할 일로 더한다**([TodoRepeatPlan.nextOccurrence]).
     * 앱 화면에서 체크할 때와 같은 규칙이라 어디서 완료해도 다음 회차가 똑같이 생긴다.
     */
    fun complete(
        doc: JsonValue.Obj?,
        id: String,
        now: String,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Result? {
        val list = Todos.fromDocument(doc).toMutableList()
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return null
        if (list[index].done) return Result(doc ?: TodoDocument.empty(now), list[index], false)
        val updated = list[index].withDone(true)
        list[index] = updated
        val next = TodoRepeatPlan.nextOccurrence(updated, nowMillis, zone)
        if (next != null && list.size < Todos.MAX_COUNT) list.add(next)
        return Result(TodoDocument.withTodos(doc, list, now), updated, true)
    }
}
