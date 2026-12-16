package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 음력·공휴일·24절기 계산 — 한국천문연구원(KASI) 월력요항 값과 대조한다.
 *
 * `deliverables/desktop-calendar/tests/DesktopCalendar.Tests/HolidayTests.cs` 와 같은 기준값을 쓴다
 * (일정수첩 웹·데스크톱 달력·이 앱이 같은 공휴일을 보여 주기 위해서).
 */
class KoreanHolidaysTest {

    @Test
    fun `설날 음력 1월 1일이 맞는다`() {
        val cases = mapOf(
            2020 to "2020-01-25",
            2021 to "2021-02-12",
            2022 to "2022-02-01",
            2023 to "2023-01-22",
            2024 to "2024-02-10",
            2025 to "2025-01-29",
            2026 to "2026-02-17",
            2027 to "2027-02-07",
        )
        for ((year, solar) in cases) {
            val converted = LunarCalendar.toSolar(year, 1, 1)
            assertNotNull("$year 설날", converted)
            assertEquals("$year 설날", solar, LunarCalendar.formatSolar(converted!!))
        }
    }

    @Test
    fun `추석 음력 8월 15일이 맞는다`() {
        val cases = mapOf(
            2020 to "2020-10-01",
            2021 to "2021-09-21",
            2022 to "2022-09-10",
            2023 to "2023-09-29",
            2024 to "2024-09-17",
            2025 to "2025-10-06",
            2026 to "2026-09-25",
        )
        for ((year, solar) in cases) {
            val converted = LunarCalendar.toSolar(year, 8, 15)
            assertNotNull("$year 추석", converted)
            assertEquals("$year 추석", solar, LunarCalendar.formatSolar(converted!!))
        }
    }

    @Test
    fun `부처님오신날 음력 4월 8일이 맞는다`() {
        val cases = mapOf(
            2023 to "2023-05-27",
            2024 to "2024-05-15",
            2025 to "2025-05-05",
            2026 to "2026-05-24",
        )
        for ((year, solar) in cases) {
            val converted = LunarCalendar.toSolar(year, 4, 8)
            assertNotNull("$year 부처님오신날", converted)
            assertEquals("$year 부처님오신날", solar, LunarCalendar.formatSolar(converted!!))
        }
    }

    @Test
    fun `양력에서 음력으로 되돌아온다`() {
        for (key in listOf("2026-02-17", "2026-09-25", "2024-02-10", "2025-10-06", "2026-12-03")) {
            val lunar = LunarCalendar.fromSolar(LocalDate.parse(key))
            assertNotNull(key, lunar)
            val back = LunarCalendar.toSolar(lunar!!.year, lunar.month, lunar.day, lunar.isLeap)
            assertEquals("왕복 변환 $key", key, LunarCalendar.formatSolar(back!!))
        }
    }

    @Test
    fun `윤달이 있는 해를 처리한다`() {
        // 2025년은 음력 윤6월이 있다(윤6/1 = 2025-07-25).
        assertEquals("2025-07-25", LunarCalendar.formatSolar(LunarCalendar.toSolar(2025, 6, 1, isLeap = true)!!))
        assertEquals("2025-06-25", LunarCalendar.formatSolar(LunarCalendar.toSolar(2025, 6, 1)!!))
        assertEquals("2025-07-24", LunarCalendar.formatSolar(LunarCalendar.toSolar(2025, 6, 30)!!))
        assertNull("음을 13월은 없다", LunarCalendar.toSolar(2025, 13, 1))
    }

    @Test
    fun `설날 연휴가 사흘이다`() {
        val dates = KoreanHolidays.forYear(2026)
            .filter { it.name.startsWith("설날") }
            .map { it.date }
        assertEquals(3, dates.size)
        assertTrue(dates.containsAll(listOf("2026-02-16", "2026-02-17", "2026-02-18")))
    }

    @Test
    fun `대체공휴일 2026년`() {
        val map = KoreanHolidays.forYear(2026).associate { it.date to it.name }
        assertEquals("삼일절 대체", map["2026-03-02"])
        assertEquals("부처님오신날 대체", map["2026-05-25"])
        assertEquals("광복절 대체", map["2026-08-17"])
        assertEquals("개천절 대체", map["2026-10-05"])
        // 신정·현충일은 대체하지 않는다(2026: 신정 목, 현충일 토).
        assertFalse(map.containsKey("2026-01-02"))
        assertFalse(map.containsKey("2026-06-08"))
    }

    @Test
    fun `대체공휴일 2025년`() {
        val map = KoreanHolidays.forYear(2025).associate { it.date to it.name }
        assertEquals("삼일절 대체", map["2025-03-03"])
        assertEquals("어린이날·부처님오신날 대체", map["2025-05-06"])
        assertEquals("추석 대체", map["2025-10-08"])
    }

    @Test
    fun `한글날과 개천절이 평일이면 대체가 없다`() {
        val map = KoreanHolidays.forYear(2026).associate { it.date to it.name }
        assertEquals("한글날", map["2026-10-09"])
        assertFalse(map.containsKey("2026-10-12"))
    }

    @Test
    fun `선거일이 공휴일로 들어간다`() {
        assertEquals("지방 선거", KoreanHolidays.nameOf("2026-06-03"))
        assertEquals("국회의원 선거", KoreanHolidays.nameOf("2024-04-10"))
    }

    @Test
    fun `이십사절기 2025년_2026년 날짜`() {
        val expected2025 = mapOf(
            "2025-01-05" to "소한", "2025-01-20" to "대한", "2025-02-03" to "입춘",
            "2025-02-18" to "우수", "2025-03-05" to "경칩", "2025-03-20" to "춘분",
            "2025-04-04" to "청명", "2025-04-20" to "곡우", "2025-05-05" to "입하",
            "2025-05-21" to "소만", "2025-06-05" to "망종", "2025-06-21" to "하지",
            "2025-07-07" to "소서", "2025-07-22" to "대서", "2025-08-07" to "입추",
            "2025-08-23" to "처서", "2025-09-07" to "백로", "2025-09-23" to "추분",
            "2025-10-08" to "한로", "2025-10-23" to "상강", "2025-11-07" to "입동",
            "2025-11-22" to "소설", "2025-12-07" to "대설", "2025-12-22" to "동지",
        )
        val expected2026 = mapOf(
            "2026-01-05" to "소한", "2026-01-20" to "대한", "2026-02-04" to "입춘",
            "2026-02-19" to "우수", "2026-03-05" to "경칩", "2026-03-20" to "춘분",
            "2026-04-05" to "청명", "2026-04-20" to "곡우", "2026-05-05" to "입하",
            "2026-05-21" to "소만", "2026-06-06" to "망종", "2026-06-21" to "하지",
            "2026-07-07" to "소서", "2026-07-23" to "대서", "2026-08-07" to "입추",
            "2026-08-23" to "처서", "2026-09-07" to "백로", "2026-09-23" to "추분",
            "2026-10-08" to "한로", "2026-10-23" to "상강", "2026-11-07" to "입동",
            "2026-11-22" to "소설", "2026-12-07" to "대설", "2026-12-22" to "동지",
        )
        for ((year, expected) in listOf(2025 to expected2025, 2026 to expected2026)) {
            val map = SolarTerms.forYear(year)
            assertEquals("$year 24절기", 24, map.size)
            for ((date, name) in expected) {
                assertEquals("$date", name, map[date])
            }
        }
        assertEquals(2, SolarTerms.forMonth("2026-12").size) // 대설·동지
        assertEquals("대설", SolarTerms.of("2026-12-07"))
        assertEquals("동지", SolarTerms.of("2026-12-22"))
        assertNull(SolarTerms.of("2026-12-08"))
    }

    @Test
    fun `절기 간격이 보름 안팎이고 동지는 12월 21~22일이다`() {
        for (year in listOf(2024, 2025, 2026, 2027)) {
            val keys = SolarTerms.forYear(year).keys.sorted()
            for (i in 1 until keys.size) {
                val gap = Dates.dayDiff(keys[i - 1], keys[i])!!
                assertTrue("$year ${keys[i - 1]}→${keys[i]} 간격 $gap", gap in 13..17)
            }
            val winter = LunarCalendar.winterSolstice(year)
            assertEquals("$year 동지", 12, winter.monthValue)
            assertTrue("$year 동지 ${winter}", winter.dayOfMonth in 21..22)
        }
    }

    @Test
    fun `달별 공휴일과 짧은 이름`() {
        val december = KoreanHolidays.forMonth("2026-12")
        assertEquals("기독탄신일", december["2026-12-25"])
        assertEquals(1, december.size)
        assertEquals("성탄", KoreanHolidays.shortNameOf("2026-12-25"))
        assertEquals("설날", KoreanHolidays.shortNameOf("2026-02-17"))
        assertEquals("삼일", KoreanHolidays.shortNameOf("2026-03-02")) // 대체도 짧게
        assertEquals("선거", KoreanHolidays.shortNameOf("2026-06-03"))
        assertEquals("", KoreanHolidays.shortNameOf("2026-12-24"))
        assertTrue(KoreanHolidays.isHoliday("2026-12-25"))
        assertFalse(KoreanHolidays.isHoliday("2026-12-24"))
    }
}
