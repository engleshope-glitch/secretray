package com.gamelauncher.app.core.values

import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormattersTest {

    @Test
    fun `0 바이트는 0 B`() {
        assertEquals("0 B", Formatters.bytes(0))
        assertEquals("0 B", Formatters.bytes(-12))
    }

    @Test
    fun `1024 미만은 바이트로 보여 준다`() {
        assertEquals("512 B", Formatters.bytes(512))
        assertEquals("1023 B", Formatters.bytes(1023))
    }

    @Test
    fun `킬로바이트와 메가바이트 단위를 쓴다`() {
        assertEquals("1.0 KB", Formatters.bytes(1024))
        assertEquals("1.5 KB", Formatters.bytes(1536))
        assertEquals("5.0 MB", Formatters.bytes(5L * 1024 * 1024))
    }

    @Test
    fun `기가바이트 단위에서 10 이상은 정수로 보여 준다`() {
        assertEquals("1.0 GB", Formatters.bytes(1024L * 1024 * 1024))
        assertEquals("12 GB", Formatters.bytes(12L * 1024 * 1024 * 1024))
        assertEquals("128 GB", Formatters.bytes(128L * 1024 * 1024 * 1024))
    }

    @Test
    fun `테라바이트까지 확장된다`() {
        assertEquals("1.0 TB", Formatters.bytes(1024L * 1024 * 1024 * 1024))
    }

    @Test
    fun `퍼센트는 반올림하고 경계를 지킨다`() {
        assertEquals(50, Formatters.percent(50, 100))
        assertEquals(33, Formatters.percent(1, 3))
        assertEquals(67, Formatters.percent(2, 3))
        assertEquals(100, Formatters.percent(120, 100))
        assertEquals(0, Formatters.percent(5, 0))
        assertEquals(0, Formatters.percent(-5, 100))
    }

    @Test
    fun `배터리 온도는 소수 한 자리로 보여 준다`() {
        assertEquals("34.5℃", Formatters.batteryTemperature(345))
        assertEquals("0.0℃", Formatters.batteryTemperature(0))
        assertEquals("-3.0℃", Formatters.batteryTemperature(-30))
    }

    @Test
    fun `배터리 온도를 읽지 못하면 - 로 표시한다`() {
        assertEquals("-", Formatters.batteryTemperature(null))
        assertEquals("-", Formatters.batteryTemperature(Int.MIN_VALUE))
        assertEquals("-", Formatters.batteryTemperature(-1500))
    }

    @Test
    fun `배터리 잔량 표기`() {
        assertEquals("87%", Formatters.batteryPercent(87))
        assertEquals("-", Formatters.batteryPercent(null))
    }

    @Test
    fun `남은 용량과 전체 용량을 한 줄로`() {
        val text = Formatters.usedOfTotal(64L * 1024 * 1024 * 1024, 256L * 1024 * 1024 * 1024)
        assertEquals("64 GB 남음 / 256 GB", text)
    }

    @Test
    fun `시각 표기는 오전 오후를 쓴다`() {
        val seoul = TimeZone.getTimeZone("Asia/Seoul")
        val calendar = java.util.Calendar.getInstance(seoul).apply {
            set(2026, java.util.Calendar.DECEMBER, 4, 12, 30, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        assertEquals("오후 12:30", Formatters.clockTime(calendar.timeInMillis, seoul))

        calendar.set(2026, java.util.Calendar.DECEMBER, 4, 9, 5, 0)
        assertEquals("오전 9:05", Formatters.clockTime(calendar.timeInMillis, seoul))

        calendar.set(2026, java.util.Calendar.DECEMBER, 4, 0, 0, 0)
        assertEquals("오전 12:00", Formatters.clockTime(calendar.timeInMillis, seoul))

        calendar.set(2026, java.util.Calendar.DECEMBER, 4, 23, 59, 0)
        assertEquals("오후 11:59", Formatters.clockTime(calendar.timeInMillis, seoul))
    }

    @Test
    fun `경과 시간 문장`() {
        assertEquals("방금", Formatters.sinceText(1000L, 30_000L))
        assertEquals("5분 전", Formatters.sinceText(0L, 5 * 60_000L))
        assertEquals("2시간 전", Formatters.sinceText(0L, 2 * 60 * 60_000L))
        assertEquals("3일 전", Formatters.sinceText(0L, 3L * 24 * 60 * 60_000L))
        assertTrue(Formatters.sinceText(5_000L, 4_000L) == "방금")
    }
}
