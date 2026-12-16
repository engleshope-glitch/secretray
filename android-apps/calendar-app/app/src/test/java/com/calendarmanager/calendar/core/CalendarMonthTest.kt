package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarMonthTest {

    @Test
    fun `한 달은 일요일 시작 6주 42칸이다`() {
        val cells = Dates.calendarCells("2026-12")
        assertEquals(42, cells.size)
        assertEquals("2026-11-29", cells.first().key) // 12월 1일이 화요일 → 그 주 일요일
        assertTrue(cells.first().sun)
        assertEquals("2027-01-09", cells.last().key)
        assertEquals(1, cells.first { it.key == "2026-12-01" }.day)
        assertTrue(cells.first { it.key == "2026-12-01" }.out.not())
        assertTrue(cells.first { it.key == "2026-11-29" }.out)
    }

    @Test
    fun `한 날 일정은 한 칸 막대가 된다`() {
        val event = TestDocs.event(id = "ev_1", date = "2026-12-03", title = "점검")
        val weeks = CalendarMonth.weeks(listOf(event), "2026-12")
        val bar = weeks.flatMap { it.bars }.first()
        assertEquals("ev_1", bar.event.id)
        assertEquals(bar.c0, bar.c1)
        assertFalse(bar.contLeft)
        assertFalse(bar.contRight)
        assertEquals(1, bar.span)
    }

    @Test
    fun `여러 날 일정은 주를 가로지르는 막대로 이어진다`() {
        // 2026-12-04(금) ~ 2026-12-08(화)
        val event = TestDocs.event(id = "ev_m", date = "2026-12-04", endDate = "2026-12-08", title = "출장")
        val weeks = CalendarMonth.weeks(listOf(event), "2026-12")
        val bars = weeks.flatMap { it.bars }
        assertEquals(2, bars.size)
        val first = bars.first { it.event.date == "2026-12-04" }
        val second = bars.first { it.contLeft }
        assertEquals(5, first.c0)
        assertEquals(6, first.c1)
        assertTrue(first.contRight)
        assertEquals(0, second.c0)
        assertEquals(2, second.c1)
        assertTrue(second.contRight.not())
    }

    @Test
    fun `줄이 모자라면 그 날짜 칸에 넘친 수를 센다`() {
        val list = (1..4).map { TestDocs.event(id = "ev_$it", date = "2026-12-03", title = "일정$it") }
        val week = CalendarMonth.weeks(list, "2026-12", maxLanes = 2).first { it.cells.any { c -> c.key == "2026-12-03" } }
        assertEquals(2, week.bars.size)
        val index = week.cells.indexOfFirst { it.key == "2026-12-03" }
        assertEquals(2, week.overflow[index])
        assertEquals(4, week.counts[index])
    }

    @Test
    fun `여러 날 막대를 위쪽 줄에 놓는다`() {
        val single = TestDocs.event(id = "ev_s", date = "2026-12-03", title = "하루")
        val multi = TestDocs.event(id = "ev_m", date = "2026-12-03", endDate = "2026-12-05", title = "여러 날")
        val week = CalendarMonth.weeks(listOf(single, multi), "2026-12").first { it.cells.any { c -> c.key == "2026-12-03" } }
        val multiBar = week.bars.first { it.event.id == "ev_m" }
        val singleBar = week.bars.first { it.event.id == "ev_s" }
        assertEquals(0, multiBar.lane)
        assertEquals(1, singleBar.lane)
    }

    @Test
    fun `필터를 적용한 달력을 그린다`() {
        val list = listOf(
            TestDocs.event(id = "w", date = "2026-12-03", kind = EventKind.WORK),
            TestDocs.event(id = "p", date = "2026-12-03", kind = EventKind.PERSONAL),
        )
        val weeks = CalendarMonth.weeks(list, "2026-12", EventFilter.PERSONAL)
        assertEquals(listOf("p"), weeks.flatMap { it.bars }.map { it.event.id })
    }

    @Test
    fun `일정 있는 날짜 집합은 여러 날 일정을 모두 채운다`() {
        val list = listOf(
            TestDocs.event(id = "a", date = "2026-11-30", endDate = "2026-12-02"),
            TestDocs.event(id = "b", date = "2026-12-10"),
        )
        val dates = CalendarMonth.datesWithEvents(list, "2026-12")
        assertTrue(dates.contains("2026-12-01"))
        assertTrue(dates.contains("2026-12-02"))
        assertTrue(dates.contains("2026-12-10"))
        assertTrue(dates.contains("2026-11-30")) // 달력 첫 칸(11-29)부터 보이는 날
        assertFalse(dates.contains("2026-11-28"))
        assertFalse(dates.contains("2026-12-03"))
    }

    @Test
    fun `달 라벨과 이전 다음 달을 계산한다`() {
        assertEquals("2026년 12월", Dates.monthLabel("2026-12"))
        assertEquals("2027-01", Dates.shiftMonth("2026-12", 1))
        assertEquals("2026-11", Dates.shiftMonth("2026-12", -1))
        assertEquals("2026-12-02", Dates.addDays("2026-12-01", 1))
        assertEquals(2, Dates.dayDiff("2026-12-01", "2026-12-03"))
    }
}
