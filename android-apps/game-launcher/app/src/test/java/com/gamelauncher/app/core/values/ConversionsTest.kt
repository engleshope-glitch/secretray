package com.gamelauncher.app.core.values

import org.junit.Assert.assertEquals
import org.junit.Test

class ConversionsTest {

    @Test
    fun `0~100 밖 퍼센트는 경계로 잘린다`() {
        assertEquals(0, Conversions.clampPercent(-20))
        assertEquals(100, Conversions.clampPercent(180))
        assertEquals(37, Conversions.clampPercent(37))
    }

    @Test
    fun `퍼센트를 밝기 값으로 바꾼다`() {
        assertEquals(0, Conversions.percentToBrightness(0))
        assertEquals(128, Conversions.percentToBrightness(50))
        assertEquals(255, Conversions.percentToBrightness(100))
    }

    @Test
    fun `밝기 계산은 경계를 넘지 않는다`() {
        assertEquals(0, Conversions.percentToBrightness(-10))
        assertEquals(255, Conversions.percentToBrightness(500))
    }

    @Test
    fun `밝기 값을 퍼센트로 되돌린다`() {
        assertEquals(0, Conversions.brightnessToPercent(0))
        assertEquals(50, Conversions.brightnessToPercent(128))
        assertEquals(100, Conversions.brightnessToPercent(255))
    }

    @Test
    fun `밝기 퍼센트 왕복은 1퍼센트 안에서 맞는다`() {
        for (percent in 0..100) {
            val brightness = Conversions.percentToBrightness(percent)
            val back = Conversions.brightnessToPercent(brightness)
            assertEquals("percent=$percent", true, kotlin.math.abs(back - percent) <= 1)
        }
    }

    @Test
    fun `음량 0퍼센트는 반드시 무음 인덱스 0 이다`() {
        assertEquals(0, Conversions.percentToVolumeIndex(0, 15))
        assertEquals(0, Conversions.percentToVolumeIndex(0, 7))
    }

    @Test
    fun `음량 100퍼센트는 최대 인덱스가 된다`() {
        assertEquals(15, Conversions.percentToVolumeIndex(100, 15))
        assertEquals(7, Conversions.percentToVolumeIndex(100, 7))
    }

    @Test
    fun `음량 퍼센트는 최대 인덱스에 맞춰 반올림한다`() {
        assertEquals(8, Conversions.percentToVolumeIndex(50, 15))
        assertEquals(5, Conversions.percentToVolumeIndex(33, 15))
        assertEquals(3, Conversions.percentToVolumeIndex(50, 5))
        assertEquals(1, Conversions.percentToVolumeIndex(10, 5))
    }

    @Test
    fun `음량 최대 인덱스가 0 이하이면 0 을 돌려준다`() {
        assertEquals(0, Conversions.percentToVolumeIndex(50, 0))
        assertEquals(0, Conversions.percentToVolumeIndex(50, -3))
        assertEquals(0, Conversions.volumeIndexToPercent(5, 0))
    }

    @Test
    fun `음량 인덱스를 퍼센트로 되돌린다`() {
        assertEquals(53, Conversions.volumeIndexToPercent(8, 15))
        assertEquals(100, Conversions.volumeIndexToPercent(15, 15))
        assertEquals(0, Conversions.volumeIndexToPercent(0, 15))
    }

    @Test
    fun `음량 인덱스가 범위를 벗어나도 퍼센트는 0~100 이다`() {
        assertEquals(100, Conversions.volumeIndexToPercent(40, 15))
        assertEquals(0, Conversions.volumeIndexToPercent(-4, 15))
    }

    @Test
    fun `깨진 퍼센트 값은 기본값으로 되돌린다`() {
        assertEquals(60, Conversions.sanitizePercent(140, 60))
        assertEquals(40, Conversions.sanitizePercent(-5, 40))
        assertEquals(35, Conversions.sanitizePercent(35, 60))
        assertEquals(0, Conversions.sanitizePercent(0, 60))
    }
}
