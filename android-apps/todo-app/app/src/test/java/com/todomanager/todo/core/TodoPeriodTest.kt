package com.todomanager.todo.core

import com.todomanager.todo.core.json.Json
import com.todomanager.todo.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * v1.0.13 시작일·종료일(기간) — 김진현님 요청(2026-12-17).
 *
 *   · 넷 다 된다: 시작일만 · 종료일만 · 둘 다 · 둘 다 없음(기본)
 *   · 문서 키는 일정수첩 웹 v1.36 · 바탕화면 달력 v1.0.34 와 같다
 *     (`startDate` = 시작일, `due.date` = 종료일)
 *   · 넣지 않은 기간은 키를 만들지 않고, 다른 앱이 더한 필드는 지우지 않는다
 */
class TodoPeriodTest {

    private val zone: ZoneId = ZoneId.of("Asia/Seoul")

    private fun millis(y: Int, m: Int, d: Int, h: Int = 10): Long =
        LocalDateTime.of(y, m, d, h, 0).atZone(zone).toInstant().toEpochMilli()

    private fun todo(
        start: LocalDate? = null,
        due: TodoDue? = null,
        done: Boolean = false,
    ) = Todo(
        id = "td_p1",
        text = "도면 검토",
        kind = "work",
        pinned = false,
        done = done,
        createdAt = "2026-12-16T01:00:00.000Z",
        due = due,
        startDate = start,
    )

    // ── 저장 모양 ─────────────────────────────────────────
    @Test
    fun `시작일은 startDate 키로 due 앞에 쓴다`() {
        val t = todo(LocalDate.of(2026, 12, 18), TodoDue(LocalDate.of(2026, 12, 20)))
        assertEquals(
            """{"id":"td_p1","text":"도면 검토","kind":"work","pinned":false,"done":false,""" +
                """"createdAt":"2026-12-16T01:00:00.000Z","startDate":"2026-12-18",""" +
                """"due":{"date":"2026-12-20"}}""",
            Json.encode(t.toJson()),
        )
    }

    @Test
    fun `기간이 없으면 startDate 키를 만들지 않는다`() {
        val out = todo().toJson()
        assertFalse(out.contains("startDate"))
        assertFalse(out.contains("due"))
    }

    @Test
    fun `읽고 다시 써도 시작일과 종료일이 그대로다`() {
        val t = todo(LocalDate.of(2026, 12, 18), TodoDue(LocalDate.of(2026, 12, 20), repeat = TodoRepeat.WEEKLY))
        val back = Todos.fromJson(t.toJson())!!
        assertEquals(t, back)
        assertEquals(LocalDate.of(2026, 12, 18), back.startDate)
        assertEquals(LocalDate.of(2026, 12, 20), back.due?.date)
        assertEquals(TodoRepeat.WEEKLY, back.due?.repeat)
    }

    @Test
    fun `넷 다 — 시작일만 · 종료일만 · 둘 다 · 둘 다 없음`() {
        assertTrue(todo(LocalDate.of(2026, 12, 18)).hasPeriod)
        assertTrue(todo(due = TodoDue(LocalDate.of(2026, 12, 18))).hasPeriod)
        assertTrue(todo(LocalDate.of(2026, 12, 18), TodoDue(LocalDate.of(2026, 12, 20))).hasPeriod)
        assertFalse(todo().hasPeriod)

        val onlyStart = Todos.fromJson(todo(LocalDate.of(2026, 12, 18)).toJson())!!
        assertEquals(LocalDate.of(2026, 12, 18), onlyStart.startDate)
        assertNull(onlyStart.due)

        val onlyDue = Todos.fromJson(todo(due = TodoDue(LocalDate.of(2026, 12, 20))).toJson())!!
        assertNull(onlyDue.startDate)
        assertEquals(LocalDate.of(2026, 12, 20), onlyDue.due?.date)
    }

    @Test
    fun `고치면 넘긴 값만 바뀌고 나머지는 그대로다`() {
        val t = todo(LocalDate.of(2026, 12, 18), TodoDue(LocalDate.of(2026, 12, 20)))
        val withoutStart = t.edited(text = t.text, startDate = null)
        assertNull(withoutStart.startDate)
        assertEquals(LocalDate.of(2026, 12, 20), withoutStart.due?.date)

        val withoutDue = t.edited(text = t.text, due = null)
        assertNull(withoutDue.due)
        assertEquals(LocalDate.of(2026, 12, 18), withoutDue.startDate)
    }

    @Test
    fun `모르는 필드와 시작일이 함께 있어도 둘 다 남는다`() {
        val raw = Json.parse(
            """{"id":"td_x","text":"a","kind":"work","pinned":false,"done":false,""" +
                """"createdAt":"2026-12-16T01:00:00.000Z","startDate":"2026-12-18","memo":"현장"}""",
        ) as JsonValue.Obj
        val t = Todos.fromJson(raw)!!
        assertEquals(LocalDate.of(2026, 12, 18), t.startDate)
        assertEquals("현장", (t.extras["memo"] as JsonValue.Str).value)
        val out = t.toJson()
        assertEquals("2026-12-18", out.string("startDate"))
        assertEquals("현장", out.string("memo"))
    }

    @Test
    fun `읽지 못한 startDate 값은 지우지 않는다`() {
        val raw = Json.parse(
            """{"id":"td_x","text":"a","kind":"work","pinned":false,"done":false,""" +
                """"createdAt":"2026-12-16T01:00:00.000Z","startDate":"다음 주"}""",
        ) as JsonValue.Obj
        val t = Todos.fromJson(raw)!!
        assertNull(t.startDate)
        assertEquals(Json.encode(t.toJson()), Json.encode(raw))
    }

    // ── 표기 ──────────────────────────────────────────────
    @Test
    fun `기간 배지는 시작일·종료일 모양을 그대로 드러낸다`() {
        assertEquals("12.18~12.20", TodoPeriod.label(LocalDate.of(2026, 12, 18), TodoDue(LocalDate.of(2026, 12, 20))))
        assertEquals("12.18~", TodoPeriod.label(LocalDate.of(2026, 12, 18), null))
        // v1.0.14: 종료일만 있으면 `~12.20`(그날까지) — 예전에는 빈 글자였다
        assertEquals("~12.20", TodoPeriod.label(null, TodoDue(LocalDate.of(2026, 12, 20))))
        // 시각이 있는 종료일은 그 시각까지 함께 적는다
        assertEquals(
            "~12.20 14:30",
            TodoPeriod.label(null, TodoDue(LocalDate.of(2026, 12, 20), java.time.LocalTime.of(14, 30))),
        )
        assertEquals("", TodoPeriod.label(null, null))
    }

    @Test
    fun `기간 설명은 기간과 일수를 말로 푼다`() {
        assertEquals("12.18~12.20 · 3일", TodoPeriod.text(LocalDate.of(2026, 12, 18), TodoDue(LocalDate.of(2026, 12, 20))))
        assertEquals("12.18~12.18", TodoPeriod.text(LocalDate.of(2026, 12, 18), TodoDue(LocalDate.of(2026, 12, 18))))
        assertEquals("시작 12.18~", TodoPeriod.text(LocalDate.of(2026, 12, 18), null))
        assertEquals("마감 12.20", TodoPeriod.text(null, TodoDue(LocalDate.of(2026, 12, 20))))
        assertEquals("", TodoPeriod.text(null, null))
    }

    @Test
    fun `한 칸 배지는 기간이 있으면 기간, 없으면 빈 글자`() {
        val both = todo(LocalDate.of(2026, 12, 18), TodoDue(LocalDate.of(2026, 12, 20)))
        assertEquals("12.18~12.20", TodoPeriod.badge(both, millis(2026, 12, 16)))
        assertEquals("12.18~", TodoPeriod.badge(todo(LocalDate.of(2026, 12, 18)), millis(2026, 12, 16)))
        // v1.0.14: 종료일만 있어도 기간 모양(`~12.16`)으로 적는다
        val onlyDue = todo(due = TodoDue(LocalDate.of(2026, 12, 16)))
        assertEquals("~12.16", TodoPeriod.badge(onlyDue, millis(2026, 12, 16)))
        assertEquals("", TodoPeriod.badge(todo(), millis(2026, 12, 16)))
    }

    @Test
    fun `오늘이 기간 안인지 — 양끝을 포함한다`() {
        val start = LocalDate.of(2026, 12, 18)
        val due = TodoDue(LocalDate.of(2026, 12, 20))
        assertFalse(TodoPeriod.coversDay(start, due, LocalDate.of(2026, 12, 17)))
        assertTrue(TodoPeriod.coversDay(start, due, LocalDate.of(2026, 12, 18)))
        assertTrue(TodoPeriod.coversDay(start, due, LocalDate.of(2026, 12, 19)))
        assertTrue(TodoPeriod.coversDay(start, due, LocalDate.of(2026, 12, 20)))
        assertFalse(TodoPeriod.coversDay(start, due, LocalDate.of(2026, 12, 21)))
        // 시작일만 있는 일은 그 하루
        assertTrue(TodoPeriod.coversDay(start, null, start))
        assertFalse(TodoPeriod.coversDay(start, null, start.plusDays(1)))
        // 종료일만 있는 일도 그 하루
        assertTrue(TodoPeriod.coversDay(null, due, due.date))
        assertFalse(TodoPeriod.coversDay(null, null, start))
    }

    @Test
    fun `종료일이 지나면 빨개지고 오늘이 기간 안이면 강조된다`() {
        val start = LocalDate.of(2026, 12, 18)
        val due = TodoDue(LocalDate.of(2026, 12, 20))
        assertEquals(DueTone.LATER, TodoPeriod.tone(start, due, millis(2026, 12, 10)))
        assertEquals(DueTone.SOON, TodoPeriod.tone(start, due, millis(2026, 12, 16)))
        assertEquals(DueTone.TODAY, TodoPeriod.tone(start, due, millis(2026, 12, 18, 23)))
        assertEquals(DueTone.OVERDUE, TodoPeriod.tone(start, due, millis(2026, 12, 21)))
        // 시작일만 있으면 그날이 지나면 지난 것으로 본다
        assertEquals(DueTone.OVERDUE, TodoPeriod.tone(start, null, millis(2026, 12, 21)))
    }

    @Test
    fun `기간 전체를 읽는 문장`() {
        assertEquals(
            "2026.12.18 (금) ~ 2026.12.20 (일) · 3일",
            TodoPeriod.summary(LocalDate.of(2026, 12, 18), TodoDue(LocalDate.of(2026, 12, 20))),
        )
        assertEquals("2026.12.18 (금) 부터", TodoPeriod.summary(LocalDate.of(2026, 12, 18), null))
        assertEquals("2026.12.20 (일) 마감", TodoPeriod.summary(null, TodoDue(LocalDate.of(2026, 12, 20))))
        assertEquals("", TodoPeriod.summary(null, null))
    }

    @Test
    fun `시작일 문자열은 yyyy-MM-dd 만 읽는다`() {
        assertEquals(LocalDate.of(2026, 12, 18), TodoPeriod.parseStart("2026-12-18"))
        assertNull(TodoPeriod.parseStart("12/18"))
        assertNull(TodoPeriod.parseStart(""))
        assertNull(TodoPeriod.parseStart(null))
    }
}
