package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 달력 주차(`1주차`, `2주차`…) — v1.1.7.
 *
 * 한 주(일~토)의 **목요일이 속한 달**을 기준으로 그 달의 몇 번째 주인지 센다.
 * 그래서 앞뒤 달로 걸친 주가 두 달에 겹쳐 세지지 않는다(일정수첩 웹과 같은 기준).
 */
class WeekNumbersTest {

    @Test
    fun `2026년 12월은 5주까지 - 1일이 화요일`() {
        // 11/29~12/5 → 12/3(목) → 1주차, 12/27~1/2 → 12/31(목) → 5주차,
        // 1/3~1/9 → 1/7(목) → 1월이라 표시하지 않는다.
        assertEquals(listOf(1, 2, 3, 4, 5, 0), WeekNumbers.forMonth("2026-12"))
        assertEquals(listOf("1주차", "2주차", "3주차", "4주차", "5주차", ""),
            WeekNumbers.forMonth("2026-12").map { WeekNumbers.label(it) })
    }

    @Test
    fun `2026년 5월은 앞뒤 경계 주를 표시하지 않는다`() {
        // 5/1(금) → 첫 주 목요일은 4/30(목)이라 4월 주, 마지막 주 목요일은 6/4(목)이라 6월 주.
        assertEquals(listOf(0, 1, 2, 3, 4, 0), WeekNumbers.forMonth("2026-05"))
    }

    @Test
    fun `아무 날짜로 물어도 그 주의 목요일 기준이다`() {
        assertEquals(1, WeekNumbers.of("2026-12-03")) // 목
        assertEquals(1, WeekNumbers.of("2026-12-05")) // 토
        assertEquals(1, WeekNumbers.of("2026-11-29")) // 일
        assertEquals(5, WeekNumbers.of("2026-12-31"))
        assertEquals("2026-12", WeekNumbers.monthOf("2026-12-31"))
        assertEquals("2027-01", WeekNumbers.monthOf("2027-01-05"))
    }

    @Test
    fun `읽을 수 없는 날짜는 0`() {
        assertEquals(0, WeekNumbers.of(""))
        assertEquals(0, WeekNumbers.of("2026-13-01"))
        assertEquals("", WeekNumbers.monthOf("모름"))
        assertTrue(WeekNumbers.forMonth("2026-13").isEmpty())
    }
}
