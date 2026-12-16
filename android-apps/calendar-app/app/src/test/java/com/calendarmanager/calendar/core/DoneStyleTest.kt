package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 완료 일정 표기 — v1.1.8. 앱 목록·달력 칩·위젯 두 종이 같은 수치를 쓰는지 고정한다.
 */
class DoneStyleTest {

    @Test
    fun `완료한 일정만 취소선과 흐림을 쓴다`() {
        assertTrue(DoneStyle.struck(true))
        assertFalse(DoneStyle.struck(false))

        assertEquals(1f, DoneStyle.alpha(false), 0.0001f)
        assertEquals(DoneStyle.ROW_ALPHA, DoneStyle.alpha(true), 0.0001f)
        // 목록은 55%, 위젯은 50% — 둘 다 "살짝 흐리게" 범위 안이다.
        assertTrue(DoneStyle.ROW_ALPHA in 0.4f..0.7f)
        assertTrue(DoneStyle.WIDGET_ALPHA in 0.4f..0.7f)
    }

    @Test
    fun `흐린 색은 RGB 를 그대로 두고 알파만 낮춘다`() {
        val text = DoneStyle.argb(0xFF, 0x2A2A31)
        assertEquals(text, DoneStyle.fade(text, done = false))

        val faded = DoneStyle.fade(text, done = true)
        assertEquals(0x2A2A31, faded and 0x00FFFFFF)
        assertEquals(128, (faded ushr 24) and 0xFF) // 255 × 0.5 = 128
    }

    @Test
    fun `이미 반투명한 색은 그 알파에 배율을 곱해 더 흐려지지 않게 한다`() {
        val half = DoneStyle.argb(128, 0x2E4BD8)
        val faded = DoneStyle.fade(half, done = true)
        assertEquals(0x2E4BD8, faded and 0x00FFFFFF)
        assertEquals(64, (faded ushr 24) and 0xFF) // 128 × 0.5
    }
}
