package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.9 날짜 칸 **한 번 탭 / 더블탭** 판단 — [DayTapDetector].
 *
 * 김진현 님 요구는 두 가지다.
 * ① 한 번 탭은 **지나치게 느려지지 않게** — 더블탭을 기다리지 않고 곧바로 그 날짜를 고른다.
 * ② 더블탭이면 **그 날짜로 새 일정 입력 시트**가 열린다(두 번 열리지 않게).
 *
 * 그래서 판단은 “이번 탭이 두 번째 탭인가”만 본다 — 첫 탭은 언제나 한 번 탭(즉시 선택)이고,
 * 같은 칸에 [DayTap.DOUBLE_TAP_MS] 안에 온 두 번째 탭만 더블탭이다.
 */
class DayTapTest {

    /** 더블탭 기준 시간은 Android 기본 더블탭 시간(300ms)과 같다. */
    @Test
    fun `더블탭 시간은 300ms 이다`() {
        assertEquals(300L, DayTap.DOUBLE_TAP_MS)
    }

    /** 첫 탭은 언제나 **한 번 탭** — 시트를 열지 않고, 기다리지도 않는다. */
    @Test
    fun `첫 탭은 바로 한 번 탭이다`() {
        val detector = DayTapDetector()
        assertFalse(detector.onTap("2026-12-07", 1_000L))
        // 다른 칸도 첫 탭이면 한 번 탭이다.
        assertFalse(detector.onTap("2026-12-08", 1_100L))
    }

    /** 같은 칸을 300ms 안에 다시 누르면 더블탭 — 그때만 시트를 연다. */
    @Test
    fun `같은 칸을 300ms 안에 두 번 누르면 더블탭이다`() {
        for (gap in listOf(0L, 1L, 80L, 150L, 299L, 300L)) {
            val detector = DayTapDetector()
            assertFalse("첫 탭($gap ms)", detector.onTap("2026-12-07", 10_000L))
            assertTrue("두 번째 탭($gap ms 뒤)", detector.onTap("2026-12-07", 10_000L + gap))
        }
    }

    /** 300ms 를 넘기면 두 번 탭이 아니다 — 천천히 두 번 누른 것은 각각 날짜를 고르는 것이다. */
    @Test
    fun `300ms 를 넘긴 두 번째 탭은 한 번 탭이다`() {
        for (gap in listOf(301L, 400L, 900L, 5_000L)) {
            val detector = DayTapDetector()
            assertFalse(detector.onTap("2026-12-07", 10_000L))
            assertFalse("${gap}ms 뒤", detector.onTap("2026-12-07", 10_000L + gap))
        }
    }

    /** 너무 늦은 두 번째 탭은 **새 기준**이 된다 — 그 뒤 300ms 안의 탭은 더블탭이다. */
    @Test
    fun `늦은 두 번째 탭 뒤에 이어 누르면 더블탭이다`() {
        val detector = DayTapDetector()
        assertFalse(detector.onTap("2026-12-07", 0L))
        assertFalse(detector.onTap("2026-12-07", 1_000L)) // 기준 갱신
        assertTrue(detector.onTap("2026-12-07", 1_200L)) // 1,000 기준 200ms — 더블탭
    }

    /** 다른 날짜를 이어 누르면 각각 한 번 탭 — 달력에서 날짜를 훑어보는 동작이 시트를 열면 안 된다. */
    @Test
    fun `다른 칸을 이어 누르면 각각 한 번 탭이다`() {
        val detector = DayTapDetector()
        assertFalse(detector.onTap("2026-12-07", 0L))
        assertFalse(detector.onTap("2026-12-08", 100L))
        assertFalse(detector.onTap("2026-12-09", 200L))
        // A → B → A 도 A 의 앞 탭은 이미 B 로 바뀌었으므로 한 번 탭이다.
        assertFalse(detector.onTap("2026-12-08", 250L))
    }

    /** 더블탭 한 번으로 끝 — 세 번째 탭이 또 더블탭이 되어 시트가 거듭 열리지 않는다. */
    @Test
    fun `더블탭 뒤 세 번째 탭은 다시 한 번 탭이다`() {
        val detector = DayTapDetector()
        assertFalse(detector.onTap("2026-12-07", 0L))
        assertTrue(detector.onTap("2026-12-07", 100L))
        assertFalse(detector.onTap("2026-12-07", 150L))
        // 그다음 탭은 다시 새 기준 — 300ms 안이면 더블탭이다(정상적인 두 번째 더블탭).
        assertTrue(detector.onTap("2026-12-07", 300L))
    }

    /** 기기 시계가 뒤로 가도(음수 간격) 더블탭으로 읽지 않는다 — 시트가 저절로 열리면 안 된다. */
    @Test
    fun `시계가 거꾸로 가면 한 번 탭이다`() {
        val detector = DayTapDetector()
        assertFalse(detector.onTap("2026-12-07", 5_000L))
        assertFalse(detector.onTap("2026-12-07", 4_000L))
    }

    /** 기준 시간을 바꾸면 그 값으로 판단한다(화면·테스트가 같은 규칙을 쓴다). */
    @Test
    fun `기준 시간을 바꾸면 그 시간으로 판단한다`() {
        val detector = DayTapDetector(windowMs = 500L)
        assertFalse(detector.onTap("2026-12-07", 0L))
        assertTrue(detector.onTap("2026-12-07", 450L))
    }

    /** [DayTapDetector.clear] 는 앞 탭을 잊는다(달을 옮기는 등 흐름이 끊겼을 때). */
    @Test
    fun `지우면 앞 탭을 잊는다`() {
        val detector = DayTapDetector()
        assertFalse(detector.onTap("2026-12-07", 0L))
        detector.clear()
        assertFalse(detector.onTap("2026-12-07", 100L))
    }

    /**
     * 날짜 키는 실제 달력 키 모양(`YYYY-MM-DD`)을 쓴다 — 화면이 넘기는 값과 같은 형식이면
     * 문자열 비교만으로 “같은 칸”을 가릴 수 있다(날짜 계산 없음).
     */
    @Test
    fun `같은 날짜 키만 더블탭으로 센다`() {
        val detector = DayTapDetector()
        assertFalse(detector.onTap(Dates.dateKey(java.time.LocalDate.of(2026, 12, 7)), 0L))
        assertTrue(detector.onTap("2026-12-07", 120L))
        // 표기가 달라도 다른 키면 다른 칸이다.
        assertFalse(detector.onTap("2026-12-7", 150L))
    }
}
