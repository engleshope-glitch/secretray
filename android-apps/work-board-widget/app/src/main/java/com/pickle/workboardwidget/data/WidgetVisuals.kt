package com.pickle.workboardwidget.data

import com.pickle.workboardwidget.R

/**
 * 설정값 → 실제 그리기 값(탭 카드 배경·제목 줄 수·표시 줄 수).
 * RemoteViews 렌더러와 앱 실시간 미리보기가 **같은 규칙**을 쓰도록 여기서만 정한다.
 */
object WidgetVisuals {

    /** 미리보기·줄 수 자동 계산의 기준 높이(4×5 대형 위젯 ≈ 380dp). */
    const val REFERENCE_HEIGHT_DP = 380f

    /**
     * 한 줄 탭·숫자 카드 배경 — 기본 카드는 `#14FFFFFF` + 1dp hairline `#24FFFFFF`,
     * 선택된 탭은 `#2AFFFFFF` + 탭 포인트 컬러 1.5dp 테두리로 분명하게 구분한다.
     */
    fun tabCardBackgroundRes(tab: WidgetTab, selected: Boolean): Int = when {
        !selected -> R.drawable.widget_wb_tabcard_bg
        else -> when (tab) {
            WidgetTab.PROGRESS -> R.drawable.widget_wb_tabcard_progress_sel
            WidgetTab.LOG -> R.drawable.widget_wb_tabcard_log_sel
            WidgetTab.ROUTINE -> R.drawable.widget_wb_tabcard_routine_sel
            WidgetTab.DONE -> R.drawable.widget_wb_tabcard_done_sel
        }
    }

    /** 보조 줄을 숨기면 제목이 2줄까지 쓸 수 있다(제목만 크게). */
    fun titleMaxLines(settings: WidgetSettings): Int =
        if (settings.showSubLine) 1 else 2

    /** 실제 표시 줄 수 — 고정(3~6줄)이면 그대로, 자동이면 높이·글자 크기·토글로 계산. */
    fun effectiveRows(settings: WidgetSettings, heightDp: Float): Int =
        settings.rowMode.fixedRows ?: WorkBoardLogic.maxRowsForHeight(
            heightDp = heightDp,
            fontScale = settings.fontScale,
            tabStripVisible = settings.showKpi,
            routineVisible = settings.showRoutine,
            subVisible = settings.showSubLine,
        )
}
