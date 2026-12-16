package com.carlog.app.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** 매일 점검 작업의 첫 실행 시각 계산. */
class NextRunTest {

    private val seoul: ZoneId = ZoneId.of("Asia/Seoul")

    @Test
    fun laterTodayIsToday() {
        val now = ZonedDateTime.of(2026, 12, 14, 7, 30, 0, 0, seoul)
        assertEquals(90 * 60 * 1000L, NextRun.delayMillis(now, 9, 0))
    }

    @Test
    fun alreadyPassedIsTomorrow() {
        val now = ZonedDateTime.of(2026, 12, 14, 10, 0, 0, 0, seoul)
        assertEquals((23 * 60) * 60 * 1000L, NextRun.delayMillis(now, 9, 0))
    }

    @Test
    fun sameMinuteWaitsForTomorrow() {
        val now = ZonedDateTime.of(2026, 12, 14, 9, 0, 20, 0, seoul)
        assertEquals(24 * 60 * 60 * 1000L - 20_000L, NextRun.delayMillis(now, 9, 0))
    }

    @Test
    fun weirdHoursAreClamped() {
        val now = ZonedDateTime.of(2026, 12, 14, 8, 0, 0, 0, seoul)
        assertEquals(15 * 60 * 60 * 1000L, NextRun.delayMillis(now, 99, 0)) // 23:00
        assertEquals(24 * 60 * 60 * 1000L, NextRun.delayMillis(now, 8, -1)) // 08:00 → 내일
    }
}
