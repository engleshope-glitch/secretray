package com.pickle.workboardwidget.data

import com.pickle.workboardwidget.R

/**
 * 설정값 → 실제 그리기 값(탭 카드 배경·제목 줄 수·칩/루틴 배경).
 * RemoteViews 렌더러(Provider·ListView Factory)와 앱 실시간 미리보기가 **같은 규칙**을 쓰도록 여기서만 정한다.
 */
object WidgetVisuals {

    /** 미리보기·줄 수 자동 계산의 기준 높이(4×5 대형 위젯 ≈ 380dp). */
    const val REFERENCE_HEIGHT_DP = 380f

    /** 제목 글자색 — 정돈된 다크 SaaS 톤(#F5F7FA). */
    const val COLOR_TEXT = 0xFFF5F7FA.toInt()

    /** 보조 줄·메타 글자색(#9AA5B4). */
    const val COLOR_SUB = 0xFF9AA5B4.toInt()

    /**
     * 한 줄 탭·숫자 카드 배경(v1.2.0 — 탭별 고유 색 + 테두리 ON/OFF).
     *  - 선택 안 됨: 카드 표면 `#14FFFFFF` (+ 테두리 ON 이면 1dp hairline `#24FFFFFF`).
     *  - 선택됨: 탭 컬러 틴트 `#2E<RGB>` (+ 테두리 ON 이면 탭 포인트 컬러 1.5dp 테두리).
     *  - [showBorder] `false` 면 모든 카드의 외곽선을 뺀 flat 배경을 쓴다(틴트 배경은 유지).
     */
    fun tabCardBackgroundRes(tab: WidgetTab, selected: Boolean, showBorder: Boolean = true): Int {
        if (!selected) {
            return if (showBorder) R.drawable.widget_wb_tabcard_bg else R.drawable.widget_wb_tabcard_bg_flat
        }
        return when (tab) {
            WidgetTab.PROGRESS -> if (showBorder) {
                R.drawable.widget_wb_tabcard_progress_sel
            } else {
                R.drawable.widget_wb_tabcard_progress_sel_flat
            }
            WidgetTab.LOG -> if (showBorder) {
                R.drawable.widget_wb_tabcard_log_sel
            } else {
                R.drawable.widget_wb_tabcard_log_sel_flat
            }
            WidgetTab.ROUTINE -> if (showBorder) {
                R.drawable.widget_wb_tabcard_routine_sel
            } else {
                R.drawable.widget_wb_tabcard_routine_sel_flat
            }
            WidgetTab.DONE -> if (showBorder) {
                R.drawable.widget_wb_tabcard_done_sel
            } else {
                R.drawable.widget_wb_tabcard_done_sel_flat
            }
        }
    }

    /** 태그 칩 배경 — 테두리 ON 이면 1dp hairline, OFF 면 표면만. */
    fun tagBackgroundRes(showBorder: Boolean): Int =
        if (showBorder) R.drawable.widget_wb_tag_bg else R.drawable.widget_wb_tag_bg_flat

    /** 하단 루틴 한 줄 배경 — 테두리 ON 이면 1dp hairline, OFF 면 표면만. */
    fun routineBackgroundRes(showBorder: Boolean): Int =
        if (showBorder) R.drawable.widget_wb_routine_bg else R.drawable.widget_wb_routine_bg_flat

    /** 보조 줄을 숨기면 제목이 2줄까지 쓸 수 있다(제목만 크게). */
    fun titleMaxLines(settings: WidgetSettings): Int =
        if (settings.showSubLine) 1 else 2

    /**
     * 옛 `표시 항목 수` 설정 호환용 계산 — v1.2.0 부터 위젯 목록은 제한 없는 스크롤(`ListView`)이라 이 값을 쓰지 않는다.
     * (기존 단위 테스트·마이그레이션 호환용으로 남겨 둔다.)
     */
    fun effectiveRows(settings: WidgetSettings, heightDp: Float): Int =
        settings.rowMode.fixedRows ?: WorkBoardLogic.maxRowsForHeight(
            heightDp = heightDp,
            fontScale = settings.fontScale,
            tabStripVisible = settings.showKpi,
            routineVisible = settings.showRoutine,
            subVisible = settings.showSubLine,
        )
}
