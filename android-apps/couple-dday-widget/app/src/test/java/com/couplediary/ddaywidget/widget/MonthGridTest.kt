package com.couplediary.ddaywidget.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 달력 격자 — 일요일 시작, 그 달이 걸치는 주 수만큼(5~6주). 웹앱 달력과 같은 칸. */
class MonthGridTest {

    @Test
    fun `2026년 12월은 일요일 시작 5주 격자다`() {
        assertEquals(5, WidgetDates.weekCount(2026, 12))
        val weeks = WidgetDates.grid(2026, 12)
        assertEquals(5, weeks.size)
        assertEquals(7, weeks.first().size)
        // 12월 1일은 화요일 → 첫 주는 11월 29일(일)부터.
        assertEquals("2026-11-29", weeks[0][0].key)
        assertEquals("2026-12-01", weeks[0][2].key)
        assertEquals(2, weeks[0][2].dow)
        assertFalse(weeks[0][0].inMonth)
        assertTrue(weeks[0][2].inMonth)
        // 마지막 칸은 2027년 1월 2일(토).
        assertEquals("2027-01-02", weeks.last().last().key)
        assertEquals(6, weeks.last().last().dow)
    }

    @Test
    fun `2027년 1월은 6주 격자다`() {
        assertEquals(6, WidgetDates.weekCount(2027, 1))
        val weeks = WidgetDates.grid(2027, 1)
        assertEquals(6, weeks.size)
        assertEquals("2026-12-27", weeks[0][0].key)
        assertEquals("2027-01-01", weeks[0][5].key)
    }

    @Test
    fun `2월이 일요일에서 시작하는 달은 5주다`() {
        // 2026-02-01 은 일요일.
        assertEquals(0, WidgetDates.firstDow(2026, 2))
        assertEquals(5, WidgetDates.weekCount(2026, 2))
        assertEquals("2026-02-01", WidgetDates.grid(2026, 2)[0][0].key)
    }

    @Test
    fun `달 이동은 해를 넘어간다`() {
        assertEquals(2026 to 12, WidgetDates.shiftMonth(2027, 1, -1))
        assertEquals(2027 to 1, WidgetDates.shiftMonth(2026, 12, 1))
        assertEquals(2026 to 1, WidgetDates.shiftMonth(2025, 12, 1))
        assertEquals(2024 to 12, WidgetDates.shiftMonth(2025, 1, -1))
    }

    @Test
    fun `날짜 문자열은 엄격하게 읽는다`() {
        assertEquals("2026-12-06", WidgetDates.parseDateOrNull("2026-12-06"))
        assertEquals("2026-12-06", WidgetDates.parseDateOrNull(" 2026-12-06 "))
        assertEquals(null, WidgetDates.parseDateOrNull("2026-13-01"))
        assertEquals(null, WidgetDates.parseDateOrNull("2026-02-30"))
        assertEquals(null, WidgetDates.parseDateOrNull("2026-2-3"))
        assertEquals(null, WidgetDates.parseDateOrNull(""))
        assertEquals(null, WidgetDates.parseDateOrNull(null))
    }

    @Test
    fun `달 표기는 한국어다`() {
        assertEquals("2026년 12월", WidgetDates.label(2026, 12))
        assertEquals("2026-12", WidgetDates.monthKey(2026, 12))
        assertEquals(2026 to 12, WidgetDates.parseMonthKey("2026-12"))
        assertEquals(null, WidgetDates.parseMonthKey("2026-13"))
        assertEquals(null, WidgetDates.parseMonthKey(null))
    }
}
