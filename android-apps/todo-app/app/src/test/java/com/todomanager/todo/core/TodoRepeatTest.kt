package com.todomanager.todo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** v1.0.12 반복 — 다음 회차 계산·자동 생성·되돌리기. */
class TodoRepeatTest {

    private val zone: ZoneId = ZoneId.of("Asia/Seoul")

    private fun millis(y: Int, m: Int, d: Int, h: Int = 10, min: Int = 0): Long =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    private fun todo(
        id: String = "td_r1",
        text: String = "약 먹기",
        due: TodoDue? = TodoDue(LocalDate.of(2026, 12, 16), repeat = TodoRepeat.DAILY),
        done: Boolean = false,
        series: String = "",
    ) = Todo(
        id = id,
        text = text,
        kind = "personal",
        pinned = true,
        done = done,
        createdAt = "2026-12-16T01:00:00.000Z",
        due = due,
        series = series,
    )

    @Test
    fun `매일·매주·매월 다음 날짜`() {
        val d = LocalDate.of(2026, 12, 20)
        assertEquals(LocalDate.of(2026, 12, 21), TodoRepeat.DAILY.next(d))
        assertEquals(LocalDate.of(2026, 12, 27), TodoRepeat.WEEKLY.next(d))
        assertEquals(LocalDate.of(2027, 1, 20), TodoRepeat.MONTHLY.next(d))
        assertEquals(d, TodoRepeat.NONE.next(d))
    }

    // ------------------------------ v1.0.15 격일 · 요일별 ------------------------------

    @Test
    fun `격일은 이틀마다`() {
        val d = LocalDate.of(2026, 12, 20)
        assertEquals(LocalDate.of(2026, 12, 22), TodoRepeat.EVERY_OTHER_DAY.next(d))
        assertEquals("격일", TodoRepeat.EVERY_OTHER_DAY.label())
        assertEquals(TodoRepeat.EVERY_OTHER_DAY, TodoRepeat.of("everyOtherDay"))
        // 대소문자가 달라도 같은 값으로 읽는다.
        assertEquals(TodoRepeat.EVERY_OTHER_DAY, TodoRepeat.of("everyotherday"))
    }

    @Test
    fun `격일은 밀려도 처음 마감일의 이틀 간격을 지킨다`() {
        // 12월 1일(홀수 날) 격일 — 12월 16일에 완료하면 그 뒤 첫 회차는 12월 17일.
        val due = TodoDue(LocalDate.of(2026, 12, 1), repeat = TodoRepeat.EVERY_OTHER_DAY)
        assertEquals(
            LocalDate.of(2026, 12, 17),
            TodoRepeatPlan.nextDue(due, LocalDate.of(2026, 12, 16))?.date,
        )
        // 짝수 날에서 시작한 격일은 짝수 날로 이어진다.
        val even = TodoDue(LocalDate.of(2026, 12, 2), repeat = TodoRepeat.EVERY_OTHER_DAY)
        assertEquals(
            LocalDate.of(2026, 12, 18),
            TodoRepeatPlan.nextDue(even, LocalDate.of(2026, 12, 16))?.date,
        )
    }

    @Test
    fun `요일별은 고른 요일 중 다음 요일로 간다`() {
        // 2026-12-16 은 수요일. 월·수·금 반복.
        val due = TodoDue(
            date = LocalDate.of(2026, 12, 16),
            repeat = TodoRepeat.WEEKDAYS,
            days = setOf(1, 3, 5),
        )
        assertEquals(LocalDate.of(2026, 12, 18), due.nextRepeatDate()) // 금
        assertEquals(LocalDate.of(2026, 12, 21), due.nextRepeatDate(LocalDate.of(2026, 12, 18))) // 월
        assertEquals(LocalDate.of(2026, 12, 18), TodoRepeatPlan.nextDue(due, LocalDate.of(2026, 12, 16))?.date)
        // 금요일에 완료하면 다음은 월요일 — 주말을 건너뛴다.
        val friday = due.copy(date = LocalDate.of(2026, 12, 18))
        assertEquals(LocalDate.of(2026, 12, 21), TodoRepeatPlan.nextDue(friday, LocalDate.of(2026, 12, 18))?.date)
    }

    @Test
    fun `요일별 - 고른 요일이 없으면 마감일의 요일을 되풀이한다`() {
        val due = TodoDue(LocalDate.of(2026, 12, 16), repeat = TodoRepeat.WEEKDAYS)
        assertEquals(setOf(3), due.repeatDays())
        assertEquals(LocalDate.of(2026, 12, 23), due.nextRepeatDate())
    }

    @Test
    fun `요일 이름 - 월수금·평일·주말·매일`() {
        fun label(vararg days: Int) = TodoDue(
            date = LocalDate.of(2026, 12, 16),
            repeat = TodoRepeat.WEEKDAYS,
            days = days.toSet(),
        ).repeatLabel()
        assertEquals("월·수·금", label(5, 1, 3)) // 넣은 순서와 상관없이 월→일 순서
        assertEquals("평일", label(1, 2, 3, 4, 5))
        assertEquals("주말", label(6, 7))
        assertEquals("매일", label(1, 2, 3, 4, 5, 6, 7))
        assertEquals("일", label(7))
        // 요일별이 아니면 주기 이름 그대로다.
        assertEquals("매주", TodoDue(LocalDate.of(2026, 12, 16), repeat = TodoRepeat.WEEKLY).repeatLabel())
        assertEquals("반복 없음", TodoDue(LocalDate.of(2026, 12, 16)).repeatLabel())
    }

    @Test
    fun `요일별 회차를 완료하면 같은 요일 묶음으로 다음 회차가 생긴다`() {
        val completed = todo(
            due = TodoDue(
                date = LocalDate.of(2026, 12, 16),
                time = LocalTime.of(9, 0),
                repeat = TodoRepeat.WEEKDAYS,
                days = setOf(1, 3, 5),
            ),
            done = true,
        )
        val next = TodoRepeatPlan.nextOccurrence(completed, millis(2026, 12, 16))!!
        assertEquals(LocalDate.of(2026, 12, 18), next.due?.date)
        assertEquals(setOf(1, 3, 5), next.due?.days)
        assertEquals(TodoRepeat.WEEKDAYS, next.due?.repeat)
    }

    @Test
    fun `격일 회차를 완료하면 이틀 뒤 회차가 생긴다`() {
        val completed = todo(
            due = TodoDue(LocalDate.of(2026, 12, 16), repeat = TodoRepeat.EVERY_OTHER_DAY),
            done = true,
        )
        val next = TodoRepeatPlan.nextOccurrence(completed, millis(2026, 12, 16))!!
        assertEquals(LocalDate.of(2026, 12, 18), next.due?.date)
        assertEquals(TodoRepeat.EVERY_OTHER_DAY, next.due?.repeat)
    }

    @Test
    fun `매월 그 달에 없는 날은 그 달 마지막 날로`() {
        assertEquals(LocalDate.of(2026, 2, 28), TodoRepeat.MONTHLY.next(LocalDate.of(2026, 1, 31)))
        // 당겨진 날은 그 뒤에도 그 날짜로 이어진다(31일로 되돌리지 않는다).
        assertEquals(LocalDate.of(2026, 3, 28), TodoRepeat.MONTHLY.next(LocalDate.of(2026, 2, 28)))
    }

    @Test
    fun `다음 회차는 오늘보다 뒤로 맞춘다`() {
        val due = TodoDue(LocalDate.of(2026, 12, 1), repeat = TodoRepeat.DAILY)
        // 12월 16일에 완료 — 밀린 회차를 건너뛰고 17일 회차가 된다.
        assertEquals(
            LocalDate.of(2026, 12, 17),
            TodoRepeatPlan.nextDue(due, LocalDate.of(2026, 12, 16))?.date,
        )
        // 아직 오늘이 마감 전이면 내일로.
        val today = TodoDue(LocalDate.of(2026, 12, 16), repeat = TodoRepeat.WEEKLY)
        assertEquals(
            LocalDate.of(2026, 12, 23),
            TodoRepeatPlan.nextDue(today, LocalDate.of(2026, 12, 16))?.date,
        )
    }

    @Test
    fun `반복이 없거나 마감이 없으면 다음 회차도 없다`() {
        assertNull(TodoRepeatPlan.nextDue(TodoDue(LocalDate.of(2026, 12, 16)), LocalDate.of(2026, 12, 16)))
        assertNull(TodoRepeatPlan.nextOccurrence(todo(due = null), millis(2026, 12, 16)))
        assertNull(
            TodoRepeatPlan.nextOccurrence(
                todo(due = TodoDue(LocalDate.of(2026, 12, 16))),
                millis(2026, 12, 16),
            ),
        )
    }

    @Test
    fun `완료하면 다음 회차 할 일이 새로 생긴다`() {
        val completed = todo(
            due = TodoDue(
                date = LocalDate.of(2026, 12, 16),
                time = LocalTime.of(8, 0),
                repeat = TodoRepeat.DAILY,
                remind = TodoRemind.Before(10),
            ),
            done = true,
        )
        val next = TodoRepeatPlan.nextOccurrence(completed, millis(2026, 12, 16))!!
        assertNotEquals(completed.id, next.id)
        assertEquals("약 먹기", next.text)
        assertEquals("personal", next.kind)
        assertTrue(next.pinned)
        assertFalse(next.done)
        assertEquals(LocalDate.of(2026, 12, 17), next.due?.date)
        assertEquals(LocalTime.of(8, 0), next.due?.time)
        assertEquals(TodoRepeat.DAILY, next.due?.repeat)
        assertEquals(TodoRemind.Before(10), next.due?.remind)
        // 회차를 이어 주는 id 가 원래 할 일이다.
        assertEquals(completed.id, next.series)
        assertEquals(Todos.nowIso(millis(2026, 12, 16)), next.createdAt)
    }

    @Test
    fun `이미 만든 회차를 또 완료하면 계열 id 가 이어진다`() {
        val first = todo(done = true)
        val second = TodoRepeatPlan.nextOccurrence(first, millis(2026, 12, 16))!!
        val third = TodoRepeatPlan.nextOccurrence(second.copy(done = true), millis(2026, 12, 17))!!
        assertEquals(first.id, second.series)
        assertEquals(first.id, third.series)
        assertEquals(LocalDate.of(2026, 12, 18), third.due?.date)
    }

    @Test
    fun `완료를 되돌리면 자동으로 만든 회차를 거둔다`() {
        val completed = todo(done = true)
        val generated = TodoRepeatPlan.nextOccurrence(completed, millis(2026, 12, 16))!!
        val other = todo(id = "td_other", text = "다른 일", due = TodoDue(LocalDate.of(2026, 12, 17)))
        val kept = TodoRepeatPlan.revokeGenerated(
            listOf(completed, generated, other),
            completed.copy(done = false),
            millis(2026, 12, 16),
        )
        assertEquals(listOf("td_r1", "td_other"), kept.map { it.id })
    }

    @Test
    fun `다른 계열의 같은 날짜 할 일은 거두지 않는다`() {
        val completed = todo(done = true)
        val mine = TodoRepeatPlan.nextOccurrence(completed, millis(2026, 12, 16))!!
        val handMade = todo(
            id = "td_hand",
            text = "약 먹기",
            due = TodoDue(LocalDate.of(2026, 12, 17)),
        )
        val kept = TodoRepeatPlan.revokeGenerated(
            listOf(completed, mine, handMade),
            completed.copy(done = false),
            millis(2026, 12, 16),
        )
        // 내가 직접 만든 같은 날짜 할 일(td_hand)은 남고, 자동 회차만 사라진다.
        assertEquals(listOf("td_r1", "td_hand"), kept.map { it.id })
    }

    @Test
    fun `위젯에서 완료해도 다음 회차가 생긴다`() {
        val list = listOf(todo())
        val doc = TodoDocument.withTodos(null, list, "2026-12-16T01:00:00.000Z")
        val now = "2026-12-16T02:00:00.000Z"
        val result = TodoQuickAction.complete(doc, "td_r1", now, millis(2026, 12, 16))!!
        assertTrue(result.changed)
        val after = Todos.fromDocument(result.doc)
        assertEquals(2, after.size)
        assertTrue(after.first { it.id == "td_r1" }.done)
        val next = after.first { it.id != "td_r1" }
        assertFalse(next.done)
        assertEquals(LocalDate.of(2026, 12, 17), next.due?.date)
        assertEquals("td_r1", next.series)
        assertEquals(now, TodoDocument.ownStamp(result.doc))
    }

    @Test
    fun `위젯 완료 - 반복이 아니면 할 일이 늘지 않는다`() {
        val doc = TodoDocument.withTodos(
            null,
            listOf(todo(due = TodoDue(LocalDate.of(2026, 12, 16)))),
            "2026-12-16T01:00:00.000Z",
        )
        val result = TodoQuickAction.complete(doc, "td_r1", "2026-12-16T02:00:00.000Z", millis(2026, 12, 16))!!
        assertEquals(1, Todos.fromDocument(result.doc).size)
    }
}
