package com.galaxycleaner.core

import com.galaxycleaner.core.logic.RecordingNameParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class RecordingNameParserTest {

    @Test
    fun `전화번호와 날짜를 분리한다`() {
        val parts = RecordingNameParser.parse("01012345678_20260101_101010.m4a")

        assertEquals("01012345678", parts.contactOrNumber)
        assertEquals(LocalDateTime.of(2026, 1, 1, 10, 10, 10), parts.recordedAt)
    }

    @Test
    fun `상대방 이름을 유지한다`() {
        val parts = RecordingNameParser.parse("김철수_20251231_235959.m4a")

        assertEquals("김철수", parts.contactOrNumber)
        assertEquals(LocalDateTime.of(2025, 12, 31, 23, 59, 59), parts.recordedAt)
    }

    @Test
    fun `Call 접두어와 하이픈 표기를 정리한다`() {
        val parts = RecordingNameParser.parse("Call_010-1234-5678_2026-01-02_09-08-07.m4a")

        assertEquals("010-1234-5678", parts.contactOrNumber)
        assertEquals(LocalDateTime.of(2026, 1, 2, 9, 8, 7), parts.recordedAt)
    }

    @Test
    fun `이름이 없으면 null 로 둔다`() {
        val parts = RecordingNameParser.parse("20260101_101010.m4a")

        assertNull(parts.contactOrNumber)
        assertEquals(LocalDateTime.of(2026, 1, 1, 10, 10, 10), parts.recordedAt)
    }

    @Test
    fun `패턴이 없는 파일은 날짜 없이 이름만 남긴다`() {
        val parts = RecordingNameParser.parse("엄마_통화.m4a")

        assertEquals("엄마 통화", parts.contactOrNumber)
        assertNull(parts.recordedAt)
    }

    @Test
    fun `목록 라벨은 이름이 없을 때 파일 이름으로 대체한다`() {
        assertEquals("01012345678", RecordingNameParser.shortLabel("01012345678_20260101_101010.m4a"))
        assertEquals("random", RecordingNameParser.shortLabel("random.m4a"))
    }

    @Test
    fun `표시 날짜는 파일 이름의 날짜를 우선한다`() {
        val parts = RecordingNameParser.parse("01012345678_20260101_101010.m4a")
        val labeled = parts.displayDate(
            TestFixtures.ZONE,
            TestFixtures.millis(LocalDateTime.of(2026, 12, 2, 0, 0, 0)),
        )

        assertEquals("2026-01-01", labeled)
    }
}
