package com.gamelauncher.app.core.values

import kotlin.math.roundToInt

/**
 * 화면 밝기(0~255)와 미디어 음량(스트림 인덱스)을 사용자가 보는 퍼센트와 서로 바꾸는 계산.
 * 모두 순수 함수라 기기 없이 단위 테스트로 검증한다.
 */
object Conversions {

    const val BRIGHTNESS_MAX = 255
    const val PERCENT_MIN = 0
    const val PERCENT_MAX = 100

    /** 0~100 밖의 값은 경계로 잘라 낸다. */
    fun clampPercent(percent: Int): Int = percent.coerceIn(PERCENT_MIN, PERCENT_MAX)

    /** 퍼센트 -> 밝기 값(0~255). 50% 는 128(127.5 반올림). */
    fun percentToBrightness(percent: Int): Int {
        val value = clampPercent(percent) * BRIGHTNESS_MAX / 100.0
        return value.roundToInt().coerceIn(0, BRIGHTNESS_MAX)
    }

    /** 밝기 값(0~255) -> 퍼센트. */
    fun brightnessToPercent(brightness: Int): Int {
        val clamped = brightness.coerceIn(0, BRIGHTNESS_MAX)
        return (clamped * 100.0 / BRIGHTNESS_MAX).roundToInt().coerceIn(PERCENT_MIN, PERCENT_MAX)
    }

    /**
     * 퍼센트 -> 미디어 스트림 인덱스.
     * 기기의 최대 인덱스(예: 15)에 맞춰 반올림하며, 0% 는 반드시 0(무음), 100% 는 최대값이 된다.
     */
    fun percentToVolumeIndex(percent: Int, maxIndex: Int): Int {
        if (maxIndex <= 0) return 0
        val value = clampPercent(percent) * maxIndex / 100.0
        return value.roundToInt().coerceIn(0, maxIndex)
    }

    /** 미디어 스트림 인덱스 -> 퍼센트. */
    fun volumeIndexToPercent(index: Int, maxIndex: Int): Int {
        if (maxIndex <= 0) return 0
        val clamped = index.coerceIn(0, maxIndex)
        return (clamped * 100.0 / maxIndex).roundToInt().coerceIn(PERCENT_MIN, PERCENT_MAX)
    }

    /** 저장된 퍼센트가 0~100 밖(깨진 값)이면 fallback 으로 되돌린다. */
    fun sanitizePercent(percent: Int, fallback: Int): Int =
        if (percent in PERCENT_MIN..PERCENT_MAX) percent else clampPercent(fallback)
}
