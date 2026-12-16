package com.gamelauncher.app.core.snapshot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSnapshotTest {

    private val snapshot = SettingsSnapshot(
        capturedAtMillis = 1_700_000_000_000L,
        interruptionFilter = 1,
        autoBrightness = false,
        brightness = 128,
        mediaVolume = 6,
        mediaVolumeMax = 15,
        autoRotate = false,
        userRotation = 1,
    )

    @Test
    fun `저장 값으로 바꾸면 모든 항목이 들어 있다`() {
        val map = snapshot.toPrefsMap()
        assertEquals(SettingsSnapshot.KEYS, map.keys)
        assertEquals("1", map[SettingsSnapshot.KEY_FILTER])
        assertEquals("0", map[SettingsSnapshot.KEY_AUTO_BRIGHTNESS])
        assertEquals("128", map[SettingsSnapshot.KEY_BRIGHTNESS])
        assertEquals("6", map[SettingsSnapshot.KEY_VOLUME])
        assertEquals("15", map[SettingsSnapshot.KEY_VOLUME_MAX])
        assertEquals("0", map[SettingsSnapshot.KEY_AUTO_ROTATE])
        assertEquals("1", map[SettingsSnapshot.KEY_USER_ROTATION])
    }

    @Test
    fun `저장했다가 읽으면 원래 값이 된다`() {
        val restored = SettingsSnapshot.fromPrefsMap(snapshot.toPrefsMap())
        assertEquals(snapshot, restored)
        assertTrue(restored!!.sameAs(snapshot))
    }

    @Test
    fun `항목이 빠지면 복원하지 않는다`() {
        val stored: MutableMap<String, String?> = snapshot.toPrefsMap().toMutableMap()
        stored.remove(SettingsSnapshot.KEY_BRIGHTNESS)
        assertNull(SettingsSnapshot.fromPrefsMap(stored))
    }

    @Test
    fun `숫자가 깨지면 복원하지 않는다`() {
        val stored: MutableMap<String, String?> = snapshot.toPrefsMap().toMutableMap()
        stored[SettingsSnapshot.KEY_VOLUME] = "여섯"
        assertNull(SettingsSnapshot.fromPrefsMap(stored))
    }

    @Test
    fun `음량이 최대값을 넘으면 복원하지 않는다`() {
        val broken = snapshot.copy(mediaVolume = 20, mediaVolumeMax = 15)
        assertFalse(broken.isComplete())
        assertNull(SettingsSnapshot.fromPrefsMap(broken.toPrefsMap()))
    }

    @Test
    fun `밝기 범위를 벗어나면 복원하지 않는다`() {
        assertFalse(snapshot.copy(brightness = 300).isComplete())
        assertFalse(snapshot.copy(brightness = -1).isComplete())
    }

    @Test
    fun `음량 최대값이 0 이면 복원하지 않는다`() {
        assertFalse(snapshot.copy(mediaVolumeMax = 0, mediaVolume = 0).isComplete())
    }

    @Test
    fun `시각 정보가 없어도 값은 복원된다`() {
        val stored: MutableMap<String, String?> = snapshot.toPrefsMap().toMutableMap()
        stored.remove(SettingsSnapshot.KEY_CAPTURED_AT)
        val restored = SettingsSnapshot.fromPrefsMap(stored)
        assertEquals(0L, restored?.capturedAtMillis)
    }

    @Test
    fun `참거짓 플래그 표기를 읽는다`() {
        val stored: MutableMap<String, String?> = snapshot.copy(autoBrightness = true, autoRotate = true)
            .toPrefsMap().toMutableMap()
        stored[SettingsSnapshot.KEY_AUTO_BRIGHTNESS] = "true"
        stored[SettingsSnapshot.KEY_AUTO_ROTATE] = "true"
        val restored = SettingsSnapshot.fromPrefsMap(stored)
        assertTrue(restored!!.autoBrightness)
        assertTrue(restored.autoRotate)
    }

    @Test
    fun `값이 다르면 같은 스냅샷이 아니다`() {
        assertFalse(snapshot.sameAs(snapshot.copy(brightness = 100)))
        assertFalse(snapshot.sameAs(snapshot.copy(interruptionFilter = 3)))
        assertTrue(snapshot.sameAs(snapshot.copy(capturedAtMillis = 1L)))
    }
}
