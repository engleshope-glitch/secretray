package com.todomanager.todo.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** v1.0.12 목록 순서(`최근순`·`마감순`)와 그 저장값. */
class TodoSortTest {

    private fun todo(id: String, due: TodoDue?, created: String, pinned: Boolean = false, done: Boolean = false) =
        Todo(
            id = id,
            text = id,
            pinned = pinned,
            done = done,
            createdAt = created,
            due = due,
        )

    private val early = TodoDue(LocalDate.of(2026, 12, 18))
    private val late = TodoDue(LocalDate.of(2026, 12, 25))

    @Test
    fun `마감순 - 마감이 이른 것부터, 마감 없는 일은 뒤`() {
        val list = listOf(
            todo("none", null, "2026-12-16T03:00:00.000Z"),
            todo("late", late, "2026-12-16T01:00:00.000Z"),
            todo("early", early, "2026-12-16T02:00:00.000Z"),
        )
        assertEquals(listOf("early", "late", "none"), Todos.sort(list, TodoSort.DUE).map { it.id })
    }

    @Test
    fun `마감순 - 같은 날은 시각이 이른 것부터, 하루 종일은 9시 기준`() {
        val day = LocalDate.of(2026, 12, 20)
        val list = listOf(
            todo("morning", TodoDue(day, LocalTime.of(9, 0)), "2026-12-16T01:00:00.000Z"),
            todo("all-day", TodoDue(day), "2026-12-16T02:00:00.000Z"),
            todo("evening", TodoDue(day, LocalTime.of(18, 0)), "2026-12-16T03:00:00.000Z"),
        )
        assertEquals(listOf("all-day", "morning", "evening"), Todos.sort(list, TodoSort.DUE).map { it.id })
    }

    @Test
    fun `마감순 - 완료한 일은 뒤, 고정은 그 안에서 먼저`() {
        val list = listOf(
            todo("done", early, "2026-12-16T04:00:00.000Z", done = true),
            todo("plain", late, "2026-12-16T03:00:00.000Z"),
            todo("pinned", late, "2026-12-16T01:00:00.000Z", pinned = true),
        )
        assertEquals(listOf("pinned", "plain", "done"), Todos.sort(list, TodoSort.DUE).map { it.id })
    }

    @Test
    fun `최근순은 예전과 같이 새로 적은 것이 위`() {
        val list = listOf(
            todo("old", early, "2026-12-16T01:00:00.000Z"),
            todo("new", late, "2026-12-16T03:00:00.000Z"),
        )
        assertEquals(listOf("new", "old"), Todos.sort(list, TodoSort.RECENT).map { it.id })
        // 기본값도 최근순이다.
        assertEquals(Todos.sort(list), Todos.sort(list, TodoSort.RECENT))
    }

    @Test
    fun `저장값은 recent·due 둘뿐`() {
        assertEquals(TodoSort.DUE, TodoSort.of("due"))
        assertEquals(TodoSort.DUE, TodoSort.of("DUE"))
        assertEquals(TodoSort.RECENT, TodoSort.of(null))
        assertEquals(TodoSort.RECENT, TodoSort.of("이상한 값"))
        assertEquals("due", TodoSort.DUE.wire)
    }
}
