package com.pickle.workboardwidget.data

import com.pickle.workboardwidget.R

/**
 * 설정값 → 실제 그리기 값(배경 리소스·탭 배경·제목 줄 수·표시 줄 수).
 * RemoteViews 렌더러와 앱 실시간 미리보기가 **같은 규칙**을 쓰도록 여기서만 정한다.
 */
object WidgetVisuals {

    /** 미리보기·줄 수 자동 계산의 기준 높이(4×5 대형 위젯 ≈ 380dp). */
    const val REFERENCE_HEIGHT_DP = 380f

    fun backgroundDrawableRes(depth: BackgroundDepth): Int = when (depth) {
        BackgroundDepth.DARK_95 -> R.drawable.widget_wb_bg_95
        BackgroundDepth.DEFAULT_90 -> R.drawable.widget_wb_bg_90
        BackgroundDepth.TRANSLUCENT_72 -> R.drawable.widget_wb_bg_72
        BackgroundDepth.CLEAR_45 -> R.drawable.widget_wb_bg_45
    }

    fun tabBackgroundRes(selected: Boolean): Int =
        if (selected) R.drawable.widget_wb_tab_bg_selected else R.drawable.widget_wb_tab_bg

    /** 보조 줄을 숨기면 제목이 2줄까지 쓸 수 있다(제목만 크게). */
    fun titleMaxLines(settings: WidgetSettings): Int =
        if (settings.showSubLine) 1 else 2

    /** 실제 표시 줄 수 — 고정(3~6줄)이면 그대로, 자동이면 높이·글자 크기·토글로 계산. */
    fun effectiveRows(settings: WidgetSettings, heightDp: Float): Int =
        settings.rowMode.fixedRows ?: WorkBoardLogic.maxRowsForHeight(
            heightDp = heightDp,
            fontScale = settings.fontScale,
            kpiVisible = settings.showKpi,
            routineVisible = settings.showRoutine,
            subVisible = settings.showSubLine,
        )
}
