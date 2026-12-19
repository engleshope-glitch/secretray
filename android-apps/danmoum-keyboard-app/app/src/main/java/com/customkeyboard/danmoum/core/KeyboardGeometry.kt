package com.customkeyboard.danmoum.core

/**
 * 키보드 세로 크기 계산 공통 규칙(순수 Kotlin).
 *
 * - keyboardHeightPercent 100% 기준: 키 줄 높이 52dp, 위/아래 패딩 각 4dp, 행 사이 간격은 keyGapDp.
 * - 100% 아래로 줄이면 키 줄 높이뿐 아니라 행 간격·상하 패딩·상단 툴바 여백·글자 크기도
 *   함께 비례해서 줄어, 작은 손 사용자가 높이를 낮춰도 빈 공간이나 잘린 글자가 생기지 않는다.
 * - 100% 위로 키우면 키 줄 높이만 키운다(간격·패딩·툴바·글자는 그대로).
 */
object KeyboardGeometry {
    const val BASE_ROW_DP = 52f
    const val BASE_VERTICAL_PAD_DP = 4f
    const val MIN_FONT_RATIO = 0.72f
    const val MIN_TOOLBAR_RATIO = 0.75f

    /** 설정된 키보드 높이 비율(0.5 ~ 1.5). */
    fun heightRatio(settings: KeyboardSettings): Float =
        settings.keyboardHeightPercent
            .coerceIn(KeyboardSettings.MIN_HEIGHT_PERCENT, KeyboardSettings.MAX_HEIGHT_PERCENT) / 100f

    /** 100% 아래일 때만 1보다 작아지는 비율. 간격·패딩·툴바 같은 보조 요소를 함께 줄이는 데 쓴다. */
    fun shrinkRatio(settings: KeyboardSettings): Float = heightRatio(settings).coerceAtMost(1f)

    /** 키 줄 하나의 높이(dp). */
    fun rowHeightDp(settings: KeyboardSettings): Float = BASE_ROW_DP * heightRatio(settings)

    /** 행 사이 간격(dp). 100% 아래에서는 비율만큼 함께 줄어든다. */
    fun rowGapDp(settings: KeyboardSettings): Float = settings.keyGapDp * shrinkRatio(settings)

    /** 키보드 본체의 위/아래 패딩(dp 각각). 100% 아래에서는 비율만큼 함께 줄어든다. */
    fun verticalPadDp(settings: KeyboardSettings): Float = BASE_VERTICAL_PAD_DP * shrinkRatio(settings)

    /** 본체(키 영역) 전체 높이(dp). 상단 툴바는 별도로 계산한다. */
    fun contentHeightDp(rowCount: Int, settings: KeyboardSettings): Float {
        val n = rowCount.coerceAtLeast(1)
        return n * rowHeightDp(settings) +
            (n - 1) * rowGapDp(settings) +
            2f * verticalPadDp(settings)
    }

    /** 상단 툴바 높이·여백·글자 크기 비율 (50%에서 0.75, 100%에서 1.0). */
    fun toolbarRatio(settings: KeyboardSettings): Float {
        val s = shrinkRatio(settings)
        return (0.5f + 0.5f * s).coerceIn(MIN_TOOLBAR_RATIO, 1f)
    }

    /** 작은 높이에서도 글자가 잘리지 않도록 줄이는 글자 크기 비율 (50%에서 0.72, 100% 이상 1.0). */
    fun fontRatio(settings: KeyboardSettings): Float =
        heightRatio(settings).coerceIn(MIN_FONT_RATIO, 1f)
}
