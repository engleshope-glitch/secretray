package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.2.13 일정 글 공유 — [EventShare]. */
class EventShareTest {

    @Test
    fun `시간 있는 하루 일정`() {
        val e = TestDocs.event(
            id = "ev_1",
            title = "현장 점검",
            date = "2026-12-17",
            time = "15:00",
            memo = "안전모 챙기기",
            important = true,
        )
        val text = EventShare.text(e, "💼 업무")
        assertEquals(
            "★ 현장 점검\n" +
                "📅 2026년 12월 17일 목요일\n" +
                "🕒 오후 3:00\n" +
                "🏷 💼 업무\n" +
                "📝 안전모 챙기기",
            text,
        )
    }

    @Test
    fun `종일 여러 날 일정`() {
        val e = TestDocs.event(
            id = "ev_2",
            title = "출장",
            date = "2026-12-10",
            endDate = "2026-12-12",
        )
        val text = EventShare.text(e, "🏠 개인")
        assertTrue(text.contains("📅 2026년 12월 10일 목요일 ~ 2026년 12월 12일 토요일"))
        assertTrue(text.contains("🕒 종일"))
        assertTrue(text.contains("🏷 🏠 개인"))
    }

    @Test
    fun `메모 줄바꿈은 한 줄로 합친다`() {
        val e = TestDocs.event(id = "ev_3", title = "회의", date = "2026-12-16", memo = "첫 줄\n둘째 줄")
        val text = EventShare.text(e, "")
        assertTrue(text.contains("📝 첫 줄 / 둘째 줄"))
        assertTrue(!text.contains("🏷"))
    }

    @Test
    fun `반복 표시`() {
        val e = TestDocs.event(id = "ev_4", title = "월급", date = "2026-12-25", rrule = "FREQ=MONTHLY")
        assertTrue(EventShare.text(e, "개인").endsWith("🔁 반복"))
    }
}
