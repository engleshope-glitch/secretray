package com.galaxycleaner.core

import com.galaxycleaner.core.model.PeriodFilter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class PeriodFilterTest {

    private val now = TestFixtures.millis(LocalDateTime.of(2026, 12, 2, 15, 0, 0))

    private fun at(dateTime: LocalDateTime) = TestFixtures.millis(dateTime)

    @Test
    fun `오늘 - 같은 날짜는 포함하고 어제는 제외한다`() {
        val todayEarly = at(LocalDateTime.of(2026, 12, 2, 0, 5, 0))
        val yesterdayLate = at(LocalDateTime.of(2026, 12, 1, 23, 55, 0))

        assertTrue(PeriodFilter.TODAY.matches(todayEarly, now, TestFixtures.ZONE))
        assertFalse(PeriodFilter.TODAY.matches(yesterdayLate, now, TestFixtures.ZONE))
    }

    @Test
    fun `이번 주 - 최근 7일 안이면 포함한다`() {
        val sixDaysAgo = at(LocalDateTime.of(2026, 11, 26, 15, 0, 1))
        val eightDaysAgo = at(LocalDateTime.of(2026, 11, 24, 15, 0, 0))

        assertTrue(PeriodFilter.THIS_WEEK.matches(sixDaysAgo, now, TestFixtures.ZONE))
        assertFalse(PeriodFilter.THIS_WEEK.matches(eightDaysAgo, now, TestFixtures.ZONE))
    }

    @Test
    fun `7일 이상 - 정확히 7일 전은 아직 미만으로 본다`() {
        val exactlySevenDays = now - PeriodFilter.SEVEN_DAYS_MS
        val justOver = exactlySevenDays - 1

        assertFalse(PeriodFilter.OVER_7_DAYS.matches(exactlySevenDays, now, TestFixtures.ZONE))
        assertTrue(PeriodFilter.OVER_7_DAYS.matches(justOver, now, TestFixtures.ZONE))
    }

    @Test
    fun `30일 이상 - 경계값과 그 이전을 구분한다`() {
        val exactlyThirty = now - PeriodFilter.THIRTY_DAYS_MS
        val justOver = exactlyThirty - 1

        assertFalse(PeriodFilter.OVER_30_DAYS.matches(exactlyThirty, now, TestFixtures.ZONE))
        assertTrue(PeriodFilter.OVER_30_DAYS.matches(justOver, now, TestFixtures.ZONE))
    }

    @Test
    fun `전체 - 오래된 파일도 포함한다`() {
        val veryOld = at(LocalDateTime.of(2019, 1, 1, 0, 0, 0))
        assertTrue(PeriodFilter.ALL.matches(veryOld, now, TestFixtures.ZONE))
    }
}
