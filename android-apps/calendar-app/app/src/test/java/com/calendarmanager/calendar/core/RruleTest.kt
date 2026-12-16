package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RruleTest {

    private val wed = "2026-12-02" // 수요일

    @Test
    fun `주간 반복은 고른 요일을 BYDAY 로 적는다`() {
        val spec = RepeatSpec(mode = RepeatMode.WEEKLY, weekdays = listOf(3, 5), end = RepeatEnd.COUNT, count = 6)
        assertEquals("FREQ=WEEKLY;BYDAY=WE,FR;COUNT=6", Rrule.build(spec, wed))
    }

    @Test
    fun `요일을 고르지 않으면 시작 요일로 반복한다`() {
        val spec = RepeatSpec(mode = RepeatMode.WEEKLY, end = RepeatEnd.COUNT, count = 3)
        assertEquals("FREQ=WEEKLY;BYDAY=WE;COUNT=3", Rrule.build(spec, wed))
    }

    @Test
    fun `격주는 INTERVAL 2 로 만든다`() {
        val spec = RepeatSpec(mode = RepeatMode.BIWEEKLY, weekdays = listOf(3), end = RepeatEnd.NONE)
        assertEquals("FREQ=WEEKLY;INTERVAL=2;BYDAY=WE", Rrule.build(spec, wed))
    }

    @Test
    fun `매월은 시작일을 BYMONTHDAY 로 적는다`() {
        val spec = RepeatSpec(mode = RepeatMode.MONTHLY, end = RepeatEnd.NONE)
        assertEquals("FREQ=MONTHLY;BYMONTHDAY=2", Rrule.build(spec, wed))
    }

    @Test
    fun `매년 종일 일정의 종료일은 날짜로 적는다`() {
        val spec = RepeatSpec(mode = RepeatMode.YEARLY, end = RepeatEnd.UNTIL, until = "2027-03-01")
        assertEquals("FREQ=YEARLY;UNTIL=20270301", Rrule.build(spec, wed, time = ""))
    }

    @Test
    fun `시간 일정의 종료일은 UTC 일시로 적는다`() {
        val spec = RepeatSpec(mode = RepeatMode.DAILY, end = RepeatEnd.UNTIL, until = "2027-03-01")
        val built = Rrule.build(spec, wed, time = "14:30")
        assertTrue(built.startsWith("FREQ=DAILY;UNTIL="))
        assertTrue(built.matches(Regex("FREQ=DAILY;UNTIL=\\d{8}T\\d{6}Z")))
    }

    @Test
    fun `만든 RRULE 을 다시 설정으로 읽는다`() {
        val spec = RepeatSpec(mode = RepeatMode.WEEKLY, weekdays = listOf(1, 3), end = RepeatEnd.COUNT, count = 6)
        val built = Rrule.build(spec, wed)
        val parsed = Rrule.parse(built)
        assertEquals(RepeatMode.WEEKLY, parsed.mode)
        assertEquals(listOf(1, 3), parsed.weekdays)
        assertEquals(RepeatEnd.COUNT, parsed.end)
        assertEquals(6, parsed.count)

        val bi = Rrule.parse("RRULE:FREQ=WEEKLY;INTERVAL=2;BYDAY=TU;UNTIL=20270301")
        assertEquals(RepeatMode.BIWEEKLY, bi.mode)
        assertEquals(RepeatEnd.UNTIL, bi.end)
        assertEquals("2027-03-01", bi.until)
    }

    @Test
    fun `이상한 RRULE 은 반복 없음으로 본다`() {
        assertEquals(RepeatMode.NONE, Rrule.parse("FREQ=HOURLY").mode)
        assertEquals(RepeatMode.NONE, Rrule.parse("").mode)
        assertEquals(RepeatMode.NONE, Rrule.parse(null).mode)
    }

    @Test
    fun `매일 반복은 COUNT 만큼 만든다`() {
        val spec = RepeatSpec(mode = RepeatMode.DAILY, end = RepeatEnd.COUNT, count = 5)
        assertEquals(listOf("2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05", "2026-12-06"), Rrule.dates(wed, spec))
    }

    @Test
    fun `매주 여러 요일은 날짜 순서로 펼친다`() {
        val spec = RepeatSpec(mode = RepeatMode.WEEKLY, weekdays = listOf(3, 1), end = RepeatEnd.COUNT, count = 4)
        assertEquals(listOf("2026-12-02", "2026-12-07", "2026-12-09", "2026-12-14"), Rrule.dates(wed, spec))
    }

    @Test
    fun `격주는 월요일 시작 기준으로 두 주씩 건너뛴다`() {
        val spec = RepeatSpec(mode = RepeatMode.BIWEEKLY, weekdays = listOf(3), end = RepeatEnd.COUNT, count = 3)
        assertEquals(listOf("2026-12-02", "2026-12-16", "2026-12-30"), Rrule.dates(wed, spec))
    }

    @Test
    fun `매월 31일은 없는 달을 건너뛴다`() {
        val spec = RepeatSpec(mode = RepeatMode.MONTHLY, end = RepeatEnd.NONE)
        assertEquals(
            listOf("2027-01-31", "2027-03-31"),
            Rrule.dates("2027-01-31", spec, toKey = "2027-04-30"),
        )
    }

    @Test
    fun `윤년 2월 29일은 윤년에만 반복한다`() {
        val spec = RepeatSpec(mode = RepeatMode.YEARLY, end = RepeatEnd.NONE)
        assertEquals(
            listOf("2028-02-29", "2032-02-29"),
            Rrule.dates("2028-02-29", spec, toKey = "2033-01-01"),
        )
    }

    @Test
    fun `UNTIL 은 그날까지만 만든다`() {
        val spec = RepeatSpec(mode = RepeatMode.DAILY, end = RepeatEnd.UNTIL, until = "2026-12-05")
        assertEquals(listOf("2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05"), Rrule.dates(wed, spec, toKey = "2027-01-01"))
    }

    @Test
    fun `회차 수 상한을 넘지 않는다`() {
        val spec = RepeatSpec(mode = RepeatMode.DAILY, end = RepeatEnd.NONE)
        assertEquals(10, Rrule.dates(wed, spec, toKey = "2027-12-31", maxN = 10).size)
        assertEquals(Rrule.MAX, Rrule.dates(wed, spec, toKey = "2030-12-31").size)
    }

    @Test
    fun `배지 주기에는 날짜를 넣지 않는다`() {
        assertEquals("매주", Rrule.periodLabel(RepeatSpec(mode = RepeatMode.WEEKLY, weekdays = listOf(6))))
        assertEquals("매월", Rrule.periodLabel(RepeatSpec(mode = RepeatMode.MONTHLY)))
        assertEquals("매년", Rrule.periodLabel(RepeatSpec(mode = RepeatMode.YEARLY)))
        assertEquals("격주", Rrule.periodLabel(RepeatSpec(mode = RepeatMode.BIWEEKLY)))
        assertEquals("매일", Rrule.periodLabel(RepeatSpec(mode = RepeatMode.DAILY)))
    }

    @Test
    fun `끝이 없는 반복은 계속으로 표기한다`() {
        val spec = RepeatSpec(mode = RepeatMode.YEARLY, end = RepeatEnd.NONE)
        val event = TestDocs.event(id = "ev_r", rrule = Rrule.build(spec, wed))
        val badge = Rrule.badge(event, Rrule.periodLabel(spec), Rrule.endLabel(spec, wed))
        assertEquals("🔁 반복 · 매년 · 계속", badge)
    }

    @Test
    fun `끝이 있는 반복은 N회로 표기한다`() {
        val spec = RepeatSpec(mode = RepeatMode.WEEKLY, weekdays = listOf(3), end = RepeatEnd.COUNT, count = 6)
        val event = TestDocs.event(id = "ev_r", rrule = Rrule.build(spec, wed))
        val badge = Rrule.badge(event, Rrule.periodLabel(spec), Rrule.endLabel(spec, wed))
        assertEquals("🔁 반복 · 매주 · 6회", badge)
        // 날짜(요일·며칠)는 배지에 없다
        assertFalse(badge.contains("수"))
        assertFalse(badge.contains("12."))
    }

    @Test
    fun `UNTIL 반복은 남은 회차 수를 센다`() {
        val spec = RepeatSpec(mode = RepeatMode.DAILY, end = RepeatEnd.UNTIL, until = "2026-12-16")
        assertEquals("15회", Rrule.endLabel(spec, wed))
    }

    @Test
    fun `회차 간격으로 주기를 짐작한다`() {
        val weekly = listOf(
            TestDocs.event(id = "1", date = "2026-12-02"),
            TestDocs.event(id = "2", date = "2026-12-09"),
            TestDocs.event(id = "3", date = "2026-12-16"),
        )
        assertEquals("매주", Rrule.inferPeriod(weekly))
        val monthly = listOf(
            TestDocs.event(id = "1", date = "2026-11-15"),
            TestDocs.event(id = "2", date = "2026-12-15"),
        )
        assertEquals("매월", Rrule.inferPeriod(monthly))
        val biweekly = listOf(
            TestDocs.event(id = "1", date = "2026-12-02"),
            TestDocs.event(id = "2", date = "2026-12-16"),
        )
        assertEquals("격주", Rrule.inferPeriod(biweekly))
    }
}
