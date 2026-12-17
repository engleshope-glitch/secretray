package com.daedong.dispatchsms.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ArrivalFormatTest {

    @Test
    fun `요일을 한글로 계산한다`() {
        assertEquals("월", ArrivalFormat.weekdayKo(LocalDate.of(2026, 12, 7)))
        assertEquals("화", ArrivalFormat.weekdayKo(LocalDate.of(2026, 12, 8)))
        assertEquals("수", ArrivalFormat.weekdayKo(LocalDate.of(2026, 12, 9)))
        assertEquals("금", ArrivalFormat.weekdayKo(LocalDate.of(2026, 12, 11)))
        assertEquals("토", ArrivalFormat.weekdayKo(LocalDate.of(2026, 12, 12)))
        assertEquals("일", ArrivalFormat.weekdayKo(LocalDate.of(2026, 12, 13)))
    }

    @Test
    fun `도착시간을 예시 그대로 만든다`() {
        val text = ArrivalFormat.format(LocalDate.of(2026, 12, 8), 7, 30)
        assertEquals("12/08(화) 오전 7시 30분", text)
    }

    @Test
    fun `정각이면 분을 붙이지 않는다`() {
        assertEquals("12/08(화) 오전 7시", ArrivalFormat.format(LocalDate.of(2026, 12, 8), 7, 0))
        assertEquals("오전 9시", ArrivalFormat.formatTime(9, 0))
    }

    @Test
    fun `오전 오후 경계를 지킨다`() {
        assertEquals("오전 12시", ArrivalFormat.formatTime(0, 0))
        assertEquals("오전 11시 5분", ArrivalFormat.formatTime(11, 5))
        assertEquals("오후 12시", ArrivalFormat.formatTime(12, 0))
        assertEquals("오후 7시 30분", ArrivalFormat.formatTime(19, 30))
        assertEquals("오후 11시 55분", ArrivalFormat.formatTime(23, 55))
    }

    @Test
    fun `날짜 문자열을 읽고 잘못된 값은 null`() {
        assertEquals(LocalDate.of(2026, 12, 8), ArrivalFormat.parseDate("2026-12-08"))
        assertNull(ArrivalFormat.parseDate(""))
        assertNull(ArrivalFormat.parseDate("12/08"))
        assertNull(ArrivalFormat.parseDate("2026-13-40"))
    }

    @Test
    fun `월과 일은 두 자리로 채운다`() {
        assertEquals("01/05", ArrivalFormat.monthDay(LocalDate.of(2027, 1, 5)))
        assertEquals("01/05(화)", ArrivalFormat.formatDateLabel(LocalDate.of(2027, 1, 5)))
    }

    @Test
    fun `직접 적은 도착시간이 있으면 그것을 쓴다`() {
        assertEquals("당착", ArrivalFormat.display("당착", "2026-12-08", 7, 30))
        assertEquals("오전 중", ArrivalFormat.display("오전 중", "2026-12-08", 7, 30))
    }

    @Test
    fun `직접 적은 값이 없으면 고른 날짜 시간을 쓴다`() {
        assertEquals("12/08(화) 오전 7시 30분", ArrivalFormat.display("", "2026-12-08", 7, 30))
        assertEquals("12/08(화) 오전 7시 30분", ArrivalFormat.display("   ", "2026-12-08", 7, 30))
        assertEquals("", ArrivalFormat.display("", "", 7, 30))
    }

    @Test
    fun `당착인지 알아본다`() {
        assertTrue(ArrivalFormat.isImmediate("당착"))
        assertTrue(ArrivalFormat.isImmediate(" 당착 "))
        assertTrue(!ArrivalFormat.isImmediate(""))
        assertTrue(!ArrivalFormat.isImmediate("당착 후 연락"))
        assertTrue(!ArrivalFormat.isImmediate("12/08(화) 오전 7시 30분"))
    }

    @Test
    fun `빠른 날짜는 오늘 내일 모레 셋이다`() {
        val today = LocalDate.of(2026, 12, 17)
        val quick = ArrivalFormat.quickDates(today)
        assertEquals(listOf("오늘", "내일", "모레"), quick.map { it.label })
        assertEquals(
            listOf(
                LocalDate.of(2026, 12, 17),
                LocalDate.of(2026, 12, 18),
                LocalDate.of(2026, 12, 19),
            ),
            quick.map { it.date },
        )
    }

    @Test
    fun `빠른 날짜 칩에는 요일이 붙는다`() {
        val quick = ArrivalFormat.quickDates(LocalDate.of(2026, 12, 17))
        assertEquals("오늘(목)", ArrivalFormat.quickDateLabel(quick[0]))
        assertEquals("내일(금)", ArrivalFormat.quickDateLabel(quick[1]))
        assertEquals("모레(토)", ArrivalFormat.quickDateLabel(quick[2]))
    }

    @Test
    fun `빠른 날짜는 달과 해를 넘어간다`() {
        val quick = ArrivalFormat.quickDates(LocalDate.of(2026, 12, 31))
        assertEquals(LocalDate.of(2027, 1, 1), quick[1].date)
        assertEquals(LocalDate.of(2027, 1, 2), quick[2].date)
        assertEquals("01/01(금)", ArrivalFormat.formatDateLabel(quick[1].date))
    }
}
