package com.gamelauncher.app.core.snapshot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotSummaryTest {

    private val snapshot = SettingsSnapshot(
        capturedAtMillis = 0L,
        interruptionFilter = 2,
        autoBrightness = false,
        brightness = 128,
        mediaVolume = 6,
        mediaVolumeMax = 15,
        autoRotate = false,
        userRotation = 1,
    )

    @Test
    fun `방해 금지 상태 이름`() {
        assertEquals("모든 알림 허용", SnapshotSummary.interruptionFilterLabel(1))
        assertEquals("우선 순위 알림만", SnapshotSummary.interruptionFilterLabel(2))
        assertEquals("알림 없음", SnapshotSummary.interruptionFilterLabel(3))
        assertEquals("무음", SnapshotSummary.interruptionFilterLabel(4))
        assertEquals("알람만", SnapshotSummary.interruptionFilterLabel(5))
        assertEquals("알 수 없음", SnapshotSummary.interruptionFilterLabel(9))
    }

    @Test
    fun `회전 상태 이름`() {
        assertEquals("자동 회전", SnapshotSummary.rotationLabel(true, 0))
        assertEquals("가로 고정", SnapshotSummary.rotationLabel(false, 1))
        assertEquals("세로 고정", SnapshotSummary.rotationLabel(false, 0))
        assertEquals("고정(180°)", SnapshotSummary.rotationLabel(false, 2))
    }

    @Test
    fun `짧은 요약에 밝기와 음량 퍼센트가 들어간다`() {
        val text = SnapshotSummary.compact(snapshot)
        assertTrue(text.contains("우선 순위 알림만"))
        assertTrue(text.contains("밝기 50%"))
        assertTrue(text.contains("수동"))
        assertTrue(text.contains("음량 40%"))
        assertTrue(text.contains("가로 고정"))
    }

    @Test
    fun `자동 밝기는 자동으로 표시한다`() {
        val text = SnapshotSummary.compact(snapshot.copy(autoBrightness = true))
        assertTrue(text.contains("자동"))
    }

    @Test
    fun `상세 항목은 네 줄`() {
        val lines = SnapshotSummary.lines(snapshot)
        assertEquals(4, lines.size)
        assertTrue(lines[0].startsWith("방해 금지"))
        assertTrue(lines[1].startsWith("밝기"))
        assertTrue(lines[2].startsWith("미디어 음량"))
        assertTrue(lines[3].startsWith("화면 회전"))
    }

    @Test
    fun `저장 시각이 없으면 안내 문구`() {
        assertEquals("시각 정보 없음", SnapshotSummary.capturedAtText(snapshot))
    }
}
