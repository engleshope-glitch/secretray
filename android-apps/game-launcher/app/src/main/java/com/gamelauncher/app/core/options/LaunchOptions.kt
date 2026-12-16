package com.gamelauncher.app.core.options

import com.gamelauncher.app.core.values.Conversions

/** 실행 전에 적용할 수 있는 개별 동작. 적용 순서(order)대로 실행한다. */
enum class LaunchAction(val order: Int, val label: String, val needsWriteSettings: Boolean) {
    CLEAN_BACKGROUND(0, "백그라운드 앱 정리", false),

    DND(1, "방해 금지 모드", false),

    BRIGHTNESS(2, "화면 밝기", true),

    VOLUME(3, "미디어 음량", false),

    ROTATION(4, "화면 회전 고정", true),
}

/**
 * 원터치 실행 시 적용할 옵션 묶음. SharedPreferences 에 그대로 저장한다.
 * 켜 둔 항목만 실제로 적용한다(꺼 둔 항목은 건드리지 않음).
 */
data class LaunchOptions(
    val dndEnabled: Boolean = false,
    val brightnessEnabled: Boolean = true,
    val brightnessPercent: Int = 60,
    val volumeEnabled: Boolean = true,
    val volumePercent: Int = 40,
    val rotationEnabled: Boolean = true,
    val rotationMode: RotationMode = RotationMode.LANDSCAPE,
    val cleanBackgroundEnabled: Boolean = false,
    val restoreAfterGame: Boolean = true,
) {

    /** 실제로 적용할 동작을 순서대로. */
    fun enabledActions(): List<LaunchAction> = buildList {
        if (cleanBackgroundEnabled) add(LaunchAction.CLEAN_BACKGROUND)
        if (dndEnabled) add(LaunchAction.DND)
        if (brightnessEnabled) add(LaunchAction.BRIGHTNESS)
        if (volumeEnabled) add(LaunchAction.VOLUME)
        if (rotationEnabled) add(LaunchAction.ROTATION)
    }.sortedBy { it.order }

    /** 시스템 설정을 바꾸는 동작이 하나라도 켜져 있는지(정리만 켠 경우는 아님). */
    fun mutatesSystemSettings(): Boolean =
        dndEnabled || brightnessEnabled || volumeEnabled || rotationEnabled

    /** 실행 직전 스냅샷을 남겨야 하는지. 복원을 켰고 바꿀 설정이 있어야 의미가 있다. */
    fun shouldCaptureSnapshot(): Boolean = restoreAfterGame && mutatesSystemSettings()

    /** 슬라이더·저장 값이 범위를 벗어나 있으면 기본값으로 정리한다. */
    fun normalized(): LaunchOptions = copy(
        brightnessPercent = Conversions.sanitizePercent(brightnessPercent, DEFAULT_BRIGHTNESS),
        volumePercent = Conversions.sanitizePercent(volumePercent, DEFAULT_VOLUME),
    )

    /** 사용자에게 보여 줄 한 줄 요약. */
    fun summary(): String {
        val actions = enabledActions()
        if (actions.isEmpty()) return "적용할 설정 없음 (게임만 실행)"
        return actions.joinToString(" · ") { it.label }
    }

    companion object {
        const val DEFAULT_BRIGHTNESS = 60
        const val DEFAULT_VOLUME = 40

        val DEFAULT = LaunchOptions()
    }
}
