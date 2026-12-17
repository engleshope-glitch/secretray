package com.todomanager.todo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/**
 * v1.0.14 — `☐ 시작일` · `☐ 종료일` 체크박스의 네 가지 조합.
 *
 * 김진현 님 요청(id 576): "내가 원한건 체크박스로 표기하는건데" — 체크하면 오늘, 끄면 지워지고,
 * 시작일만·종료일만·둘 다·둘 다 해제가 모두 되어야 한다.
 */
class PeriodPickTest {

    private val today = LocalDate.of(2026, 12, 17)

    @Test
    fun `둘 다 해제 - 값이 없고 저장에도 빠진다`() {
        assertNull(PeriodPick.startOnToggle(false, null, today))
        assertNull(PeriodPick.dueOnToggle(false, null, today))
        assertNull(PeriodPick.savedStart(checked = false, date = today))
        assertNull(PeriodPick.savedDue(checked = false, due = TodoDue(today)))
    }

    @Test
    fun `시작일만 - 시작일은 오늘이고 종료일은 없다`() {
        val start = PeriodPick.startOnToggle(true, null, today)
        assertEquals(today, start)
        assertEquals(today, PeriodPick.savedStart(checked = true, date = start))
        assertNull(PeriodPick.savedDue(checked = false, due = null))
    }

    @Test
    fun `종료일만 - 종료일은 오늘이고 시작일은 없다`() {
        val due = PeriodPick.dueOnToggle(true, null, today)
        assertEquals(TodoDue(today), due)
        assertNull(PeriodPick.savedStart(checked = false, date = null))
        assertEquals(TodoDue(today), PeriodPick.savedDue(checked = true, due = due))
        // 종료일만 있어도 `~12.17` 로 보인다
        assertEquals("~12.17", TodoPeriod.label(null, due))
    }

    @Test
    fun `둘 다 - 같은 날짜로 시작과 종료가 함께 남는다`() {
        val start = PeriodPick.startOnToggle(true, null, today)
        val due = PeriodPick.dueOnToggle(true, null, today)
        assertEquals(today, PeriodPick.savedStart(checked = true, date = start))
        assertEquals(TodoDue(today), PeriodPick.savedDue(checked = true, due = due))
        assertEquals("12.17~12.17", TodoPeriod.label(start, due))
    }

    @Test
    fun `체크를 껐다 켜도 이미 고른 날짜는 그대로`() {
        val picked = LocalDate.of(2026, 12, 20)
        assertEquals(picked, PeriodPick.startOnToggle(true, picked, today))
        val due = TodoDue(picked, LocalTime.of(14, 30))
        assertEquals(due, PeriodPick.dueOnToggle(true, due, today))
    }

    @Test
    fun `종료일 날짜를 바꿔도 시간·반복·알림은 남는다`() {
        val before = TodoDue(
            date = LocalDate.of(2026, 12, 20),
            time = LocalTime.of(14, 30),
            repeat = TodoRepeat.WEEKLY,
            remind = TodoRemind.Before(60),
        )
        val moved = PeriodPick.dueOnPick(before, LocalDate.of(2026, 12, 24))
        assertEquals(LocalDate.of(2026, 12, 24), moved.date)
        assertEquals(LocalTime.of(14, 30), moved.time)
        assertEquals(TodoRepeat.WEEKLY, moved.repeat)
        assertEquals(TodoRemind.Before(60), moved.remind)
    }
}
