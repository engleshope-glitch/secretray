package com.customkeyboard.danmoum.core

/**
 * 키보드 세로 크기 계산 공통 규칙(순수 Kotlin).
 *
 * - keyboardHeightPercent 100% 기준: 키 줄 높이 52dp, 위/아래 패딩 각 4dp, 행 사이 간격은 keyGapDp.
 * - 100% 아래로 줄이면 키 줄 높이·행 간격·상하 패딩·상단 툴바 여백만 줄어 전체 세로 높이가 낮아진다.
 *   글자 크기는 높이 설정에 따라 줄이지 않는다(v1.0.5 — "글자크기를 줄이지 말고 상하 크기를 줄여").
 * - 100% 위로 키우면 키 줄 높이만 키운다(간격·패딩·툴바·글자는 그대로).
 */
object KeyboardGeometry {
    const val BASE_ROW_DP = 52f
    const val BASE_VERTICAL_PAD_DP = 4f
    const val MIN_TOOLBAR_RATIO = 0.75f

    /** 키 높이 대비 글자 세로 크기의 상한(잘림 방지). 기기 글꼴 배율이 클 때만 제한한다. */
    const val MAX_GLYPH_HEIGHT_RATIO = 0.96f

    /** 한손 모드(왼손/오른손)에서 키보드 본체가 차지하는 가로 비율(약 82~85%, v1.0.6). */
    const val HAND_WIDTH_RATIO = 0.84f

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

    /**
     * v1.0.8: 툴바(divider)와 첫 키 줄 사이의 여백(dp). 사용자가 고른 값 그대로이며 높이 비율에 따라 줄지 않는다.
     * 실제 화면에서는 divider 아래 spacer 높이로 적용해 툴바가 키보드 맨 위에 붙는다.
     */
    fun topMarginDp(settings: KeyboardSettings): Float =
        settings.topMarginDp
            .coerceIn(KeyboardSettings.MIN_TOP_MARGIN_DP, KeyboardSettings.MAX_TOP_MARGIN_DP)
            .toFloat()

    /**
     * v1.0.7: 키보드 본체 아래~시스템 내비게이션 바 위쪽 바깥 여백(dp).
     * 실제 화면에서는 시스템 내비게이션 바 하단 인셋에 이 값을 더해 루트 아래 패딩으로 적용한다.
     */
    fun bottomMarginDp(settings: KeyboardSettings): Float =
        settings.bottomMarginDp
            .coerceIn(KeyboardSettings.MIN_BOTTOM_MARGIN_DP, KeyboardSettings.MAX_BOTTOM_MARGIN_DP)
            .toFloat()

    /** 본체(키 영역) 전체 높이(dp). 상단 툴바는 별도로 계산한다. */
    fun contentHeightDp(rowCount: Int, settings: KeyboardSettings): Float {
        val n = rowCount.coerceAtLeast(1)
        return n * rowHeightDp(settings) +
            (n - 1) * rowGapDp(settings) +
            2f * verticalPadDp(settings)
    }

    /** 본체 + 상하 바깥 여백을 합친 키보드 높이(dp). 툴바·내비게이션 바 인셋은 별도. */
    fun bodyWithMarginsHeightDp(rowCount: Int, settings: KeyboardSettings): Float =
        contentHeightDp(rowCount, settings) + topMarginDp(settings) + bottomMarginDp(settings)

    /** 상단 툴바 여백 비율 (50%에서 0.75, 100%에서 1.0). 글자 크기는 줄이지 않는다. */
    fun toolbarRatio(settings: KeyboardSettings): Float {
        val s = shrinkRatio(settings)
        return (0.5f + 0.5f * s).coerceIn(MIN_TOOLBAR_RATIO, 1f)
    }

    /**
     * 글자 크기 비율. v1.0.5부터 키보드 높이를 낮춰도 글자 크기는 줄이지 않고
     * 100% 기본 크기(설정의 fontSizeSp)를 그대로 유지한다.
     */
    @Suppress("UNUSED_PARAMETER")
    fun fontRatio(settings: KeyboardSettings): Float = 1f

    /** 한손 모드면 본체 폭을 84%로 줄인다. 전체 모드(기본)는 100%. */
    fun handWidthRatio(settings: KeyboardSettings): Float =
        if (settings.handMode == HandMode.FULL) 1f else HAND_WIDTH_RATIO

    /** 한손 모드일 때 본체의 왼쪽 시작 좌표(px). 왼손은 0, 오른손은 오른쪽 정렬. */
    fun handBodyLeft(settings: KeyboardSettings, widthPx: Float): Float = when (settings.handMode) {
        HandMode.FULL, HandMode.LEFT -> 0f
        HandMode.RIGHT -> widthPx * (1f - HAND_WIDTH_RATIO)
    }
}
