package com.carlog.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 알림 설정 값 다듬기와 화면 문구. */
class AlertSettingsTest {

    @Test
    fun defaultsAreMorningNineWithSevenDayWindow() {
        val s = AlertSettings.DEFAULT
        assertTrue(s.enabled)
        assertEquals("09:00", s.timeText)
        assertEquals(SoonMode.SOON_7_500, s.mode)
        assertEquals("켜짐 · 매일 09:00 · 임박 포함 · 7일 / 500km", s.summary())
    }

    @Test
    fun offShowsOff() {
        assertEquals("꺼짐", AlertSettings.DEFAULT.copy(enabled = false).summary())
    }

    @Test
    fun fromSanitizesStoredValues() {
        val s = AlertSettings.from(enabled = false, hour = 99, minute = -5, modeKey = "없는값")
        assertFalse(s.enabled)
        assertEquals(23, s.hour)
        assertEquals(0, s.minute)
        assertEquals(SoonMode.DEFAULT, s.mode)
    }

    @Test
    fun fromKeepsKnownMode() {
        assertEquals(SoonMode.DUE_ONLY, AlertSettings.from(true, 7, 30, "due").mode)
        assertEquals(SoonMode.SOON_30_1000, AlertSettings.from(true, 7, 30, "soon30").mode)
    }

    @Test
    fun paddingOfSingleDigitTimes() {
        assertEquals("07:05", AlertSettings.DEFAULT.copy(hour = 7, minute = 5).timeText)
    }

    @Test
    fun includeSoonFlagFollowsMode() {
        assertFalse(SoonMode.DUE_ONLY.includeSoon)
        assertTrue(SoonMode.SOON_7_500.includeSoon)
        assertTrue(SoonMode.SOON_30_1000.includeSoon)
    }
}
