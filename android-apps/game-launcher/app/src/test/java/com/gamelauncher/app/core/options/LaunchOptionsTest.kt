package com.gamelauncher.app.core.options

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchOptionsTest {

    @Test
    fun `기본 옵션은 밝기 음량 회전을 켜 두고 방해 금지와 정리는 끈다`() {
        val options = LaunchOptions.DEFAULT
        assertFalse(options.dndEnabled)
        assertTrue(options.brightnessEnabled)
        assertEquals(60, options.brightnessPercent)
        assertTrue(options.volumeEnabled)
        assertEquals(40, options.volumePercent)
        assertTrue(options.rotationEnabled)
        assertEquals(RotationMode.LANDSCAPE, options.rotationMode)
        assertFalse(options.cleanBackgroundEnabled)
        assertTrue(options.restoreAfterGame)
    }

    @Test
    fun `켠 항목만 적용 순서대로 나온다`() {
        val options = LaunchOptions(
            dndEnabled = true,
            brightnessEnabled = false,
            volumeEnabled = false,
            rotationEnabled = false,
            cleanBackgroundEnabled = false,
        )
        assertEquals(listOf(LaunchAction.DND), options.enabledActions())
    }

    @Test
    fun `정리는 가장 먼저, 회전은 가장 나중에 적용된다`() {
        val options = LaunchOptions(
            dndEnabled = true,
            brightnessEnabled = true,
            volumeEnabled = true,
            rotationEnabled = true,
            cleanBackgroundEnabled = true,
        )
        assertEquals(
            listOf(
                LaunchAction.CLEAN_BACKGROUND,
                LaunchAction.DND,
                LaunchAction.BRIGHTNESS,
                LaunchAction.VOLUME,
                LaunchAction.ROTATION,
            ),
            options.enabledActions(),
        )
    }

    @Test
    fun `모두 끄면 적용할 동작이 없다`() {
        val options = LaunchOptions(
            dndEnabled = false,
            brightnessEnabled = false,
            volumeEnabled = false,
            rotationEnabled = false,
            cleanBackgroundEnabled = false,
        )
        assertTrue(options.enabledActions().isEmpty())
        assertEquals("적용할 설정 없음 (게임만 실행)", options.summary())
    }

    @Test
    fun `시스템 설정을 바꾸는지 구분한다`() {
        val onlyCleanup = LaunchOptions(
            dndEnabled = false,
            brightnessEnabled = false,
            volumeEnabled = false,
            rotationEnabled = false,
            cleanBackgroundEnabled = true,
        )
        assertFalse(onlyCleanup.mutatesSystemSettings())
        assertTrue(LaunchOptions.DEFAULT.mutatesSystemSettings())
    }

    @Test
    fun `복원을 켰고 바꿀 설정이 있으면 스냅샷을 남긴다`() {
        assertTrue(LaunchOptions.DEFAULT.shouldCaptureSnapshot())
    }

    @Test
    fun `복원을 끄면 스냅샷을 남기지 않는다`() {
        assertFalse(LaunchOptions.DEFAULT.copy(restoreAfterGame = false).shouldCaptureSnapshot())
    }

    @Test
    fun `정리만 켜면 스냅샷이 필요 없다`() {
        val onlyCleanup = LaunchOptions(
            dndEnabled = false,
            brightnessEnabled = false,
            volumeEnabled = false,
            rotationEnabled = false,
            cleanBackgroundEnabled = true,
            restoreAfterGame = true,
        )
        assertFalse(onlyCleanup.shouldCaptureSnapshot())
    }

    @Test
    fun `깨진 슬라이더 값을 기본값으로 정리한다`() {
        val broken = LaunchOptions(brightnessPercent = 250, volumePercent = -30)
        val fixed = broken.normalized()
        assertEquals(LaunchOptions.DEFAULT_BRIGHTNESS, fixed.brightnessPercent)
        assertEquals(LaunchOptions.DEFAULT_VOLUME, fixed.volumePercent)
    }

    @Test
    fun `정상 범위 값은 그대로 둔다`() {
        val fixed = LaunchOptions(brightnessPercent = 0, volumePercent = 100).normalized()
        assertEquals(0, fixed.brightnessPercent)
        assertEquals(100, fixed.volumePercent)
    }

    @Test
    fun `요약 문장에 켠 항목 이름이 들어간다`() {
        val summary = LaunchOptions.DEFAULT.summary()
        assertTrue(summary.contains("화면 밝기"))
        assertTrue(summary.contains("미디어 음량"))
        assertTrue(summary.contains("화면 회전 고정"))
        assertFalse(summary.contains("방해 금지"))
    }

    @Test
    fun `회전 모드 이름은 저장 값에서 복원된다`() {
        assertEquals(RotationMode.PORTRAIT, RotationMode.fromName("PORTRAIT"))
        assertEquals(RotationMode.AUTO, RotationMode.fromName("AUTO"))
        assertEquals(RotationMode.LANDSCAPE, RotationMode.fromName("없는값"))
        assertEquals(RotationMode.LANDSCAPE, RotationMode.fromName(null))
    }

    @Test
    fun `회전 모드별 고정 값`() {
        assertTrue(RotationMode.LANDSCAPE.lockRotation)
        assertEquals(1, RotationMode.LANDSCAPE.userRotation)
        assertTrue(RotationMode.PORTRAIT.lockRotation)
        assertEquals(0, RotationMode.PORTRAIT.userRotation)
        assertFalse(RotationMode.AUTO.lockRotation)
    }
}
