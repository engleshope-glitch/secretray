package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * v1.2.13 자연어 빠른 입력 — [QuickAdd].
 * 기준 날짜는 2026-12-16(수요일).
 */
class QuickAddTest {

    private val today = LocalDate.of(2026, 12, 16)

    private fun parse(text: String): QuickAdd.Parsed? = QuickAdd.parse(text, today)

    // ------------------------------ 한 줄 전체 ------------------------------

    @Test
    fun `내일 오후 3시 치과 10분 전`() {
        val p = parse("내일 오후 3시 치과 10분 전")!!
        assertEquals("치과", p.title)
        assertEquals("2026-12-17", p.date)
        assertEquals("15:00", p.time)
        assertEquals(10, p.reminder)
        assertTrue(p.hasDate && p.hasTime && p.hasReminder)
    }

    @Test
    fun `오늘 9시 팀 회의`() {
        val p = parse("오늘 9시 팀 회의")!!
        assertEquals("팀 회의", p.title)
        assertEquals("2026-12-16", p.date)
        assertEquals("09:00", p.time)
        assertFalse(p.hasReminder)
    }

    @Test
    fun `모레 저녁 7시 약속`() {
        val p = parse("모레 저녁 7시 약속")!!
        assertEquals("약속", p.title)
        assertEquals("2026-12-18", p.date)
        assertEquals("19:00", p.time)
    }

    @Test
    fun `빈 입력은 null`() {
        assertNull(parse(""))
        assertNull(parse("   "))
    }

    @Test
    fun `제목만 적으면 제목만 채운다`() {
        val p = parse("치과")!!
        assertEquals("치과", p.title)
        assertFalse(p.hasDate)
        assertFalse(p.hasTime)
        assertFalse(p.hasReminder)
        assertEquals("2026-12-16", p.date)
    }

    @Test
    fun `날짜 시간만 적으면 제목은 비어 있다`() {
        val p = parse("내일 오후 3시")!!
        assertEquals("", p.title)
        assertEquals("2026-12-17", p.date)
        assertEquals("15:00", p.time)
    }

    // ------------------------------ 날짜 ------------------------------

    @Test
    fun `월 일 표기 — 12월 25일`() {
        assertEquals("2026-12-25", parse("12월 25일 크리스마스")!!.date)
    }

    @Test
    fun `월 일이 이미 지났으면 내년으로 본다`() {
        val p = parse("1월 5일 신년회")!!
        assertEquals("2027-01-05", p.date)
        assertEquals("신년회", p.title)
    }

    @Test
    fun `슬래시 점 표기 — 12-25`() {
        assertEquals("2026-12-25", parse("12/25 성탄절")!!.date)
        assertEquals("2026-12-25", parse("12.25 성탄절")!!.date)
    }

    @Test
    fun `연도를 적은 ISO 표기`() {
        val p = parse("2027-03-01 삼일절")!!
        assertEquals("2027-03-01", p.date)
        assertEquals("삼일절", p.title)
    }

    @Test
    fun `어제 그제`() {
        assertEquals("2026-12-15", parse("어제 약속")!!.date)
        assertEquals("2026-12-14", parse("그제 약속")!!.date)
        assertEquals("2026-12-14", parse("엊그제 약속")!!.date)
        assertEquals("2026-12-19", parse("글피 약속")!!.date)
    }

    @Test
    fun `요일 — 오늘이 수요일이면 수요일은 오늘, 월요일은 다음 주`() {
        assertEquals("2026-12-16", parse("수요일 회의")!!.date)
        assertEquals("2026-12-21", parse("월요일 회의")!!.date)
        assertEquals("2026-12-18", parse("금요일 회의")!!.date)
    }

    @Test
    fun `이번 주 다음 주 다다음 주`() {
        assertEquals("2026-12-14", parse("이번 주 월요일 회의")!!.date)
        assertEquals("2026-12-21", parse("다음 주 월요일 회의")!!.date)
        assertEquals("2026-12-28", parse("다다음 주 월요일 회의")!!.date)
        assertEquals("2026-12-21", parse("담주 월요일 회의")!!.date)
    }

    @Test
    fun `며칠 후 — 3일 뒤`() {
        val p = parse("3일 후 치과")!!
        assertEquals("2026-12-19", p.date)
        assertEquals("치과", p.title)
        assertEquals("2026-12-20", parse("4일 뒤 치과")!!.date)
    }

    @Test
    fun `잘못된 날짜는 날짜로 보지 않는다`() {
        val p = parse("2월 30일 회의")!!
        assertFalse(p.hasDate)
        assertEquals("2월 30일 회의", p.title)
    }

    // ------------------------------ 시간 ------------------------------

    @Test
    fun `오전 오후 오후`() {
        assertEquals("10:30", parse("오전 10시 30분 회의")!!.time)
        assertEquals("15:00", parse("오후 3시 회의")!!.time)
        assertEquals("12:00", parse("오후 12시 회의")!!.time)
        assertEquals("00:30", parse("오전 12시 30분 회의")!!.time)
    }

    @Test
    fun `표시 없는 시각 — 1~7시는 오후, 8~23시는 그대로`() {
        assertEquals("15:00", parse("3시 미팅")!!.time)
        assertEquals("12:00", parse("낮 12시")!!.time)
        assertEquals("09:00", parse("9시 미팅")!!.time)
        assertEquals("08:00", parse("8시 미팅")!!.time)
        assertEquals("15:00", parse("15시 미팅")!!.time)
    }

    @Test
    fun `콜론 표기는 24시간 그대로`() {
        assertEquals("15:30", parse("15:30 미팅")!!.time)
        assertEquals("03:30", parse("3:30 미팅")!!.time)
        assertEquals("15:30", parse("오후 3:30 미팅")!!.time)
    }

    @Test
    fun `시 반`() {
        assertEquals("15:30", parse("3시 반 미팅")!!.time)
        assertEquals("10:30", parse("오전 10시 반 미팅")!!.time)
    }

    @Test
    fun `시간 낱말 — 정오 자정 저녁 점심`() {
        assertEquals("12:00", parse("정오 회의")!!.time)
        assertEquals("00:00", parse("자정 회의")!!.time)
        assertEquals("12:00", parse("점심 약속")!!.time)
        assertEquals("18:00", parse("저녁 약속")!!.time)
    }

    // ------------------------------ 알림 ------------------------------

    @Test
    fun `분 시간 일 전 알림`() {
        assertEquals(10, parse("치과 10분 전")!!.reminder)
        assertEquals(60, parse("치과 1시간 전")!!.reminder)
        assertEquals(120, parse("치과 2시간 전")!!.reminder)
        assertEquals(1440, parse("치과 1일 전")!!.reminder)
        assertTrue(parse("치과 10분 전")!!.hasReminder)
    }

    @Test
    fun `알림 30분 전은 30분 전 시각과 따로 읽는다`() {
        val p = parse("내일 오후 3시 30분 치과")!!
        assertEquals("15:30", p.time)
        assertEquals("치과", p.title)
        assertFalse(p.hasReminder)

        val r = parse("내일 오후 3시 치과 30분 전")!!
        assertEquals("15:00", r.time)
        assertEquals(30, r.reminder)
        assertEquals("치과", r.title)
    }

    // ------------------------------ 미리보기 ------------------------------

    @Test
    fun `미리보기 문구`() {
        val p = parse("내일 오후 3시 치과 10분 전")!!
        assertEquals("12.17 (목) · 오후 3:00 · 알림 10분 전 · 치과", QuickAdd.describe(p))
    }

    @Test
    fun `미리보기 — 제목 없음`() {
        val p = parse("내일 15:00")!!
        assertEquals("12.17 (목) · 오후 3:00 · (제목 없음)", QuickAdd.describe(p))
    }

    @Test
    fun `알 수 없는 말은 그대로 제목에 남는다`() {
        val p = parse("병원 정기검진 내일")!!
        assertEquals("병원 정기검진", p.title)
        assertEquals("2026-12-17", p.date)
        assertNotNull(parse("치과"))
    }
}
