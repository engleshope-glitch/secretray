package com.todomanager.todo.core

/**
 * 홈 화면에서 위젯이 **차지한 높이(dp)** 에 맞춰 머리·탭을 접는 규칙.
 *
 * 위젯은 `4×2`(작게)부터 `4×5`(크게)까지 늘리고 줄일 수 있다. 목록은 [android.widget.ListView] 라
 * 높이에 상관없이 **그 안에서 위아래로 밀어** 볼 수 있으므로, 여기서 정하는 것은 목록 줄 수가 아니라
 * **탭을 한 줄로 둘지 두 줄로 접을지**와 **빈 안내를 짧게 쓸지**다.
 *
 * - `4×2` 처럼 낮으면 탭은 한 줄(4칸)만 두고, 넘치는 분류는 마지막 칸 `⋯` 로 앱에서 고른다.
 * - 목록이 두 줄은 보이는 높이(약 136dp)가 되면 탭을 두 줄(8칸)로 펴서 분류를 더 보여 준다.
 *
 * 안드로이드 클래스에 기대지 않는 순수 계산이라 단위 테스트로 경계 높이를 그대로 확인한다.
 * (한 칸 ≈ 70dp 기준: 2칸 = 110dp, `appwidget-provider` 의 `minResizeHeight` 와 같은 값.)
 */
object WidgetLayout {

    /** 이 앱이 허용하는 가장 작은 위젯 높이 — `4×2` (2칸 = 110dp). */
    const val MIN_HEIGHT_DP = 110

    /** 크기 정보를 아직 읽지 못했을 때(위젯 고르기 미리보기 등) 가정하는 높이 — `4×4`. */
    const val DEFAULT_HEIGHT_DP = 200

    /** 탭 한 줄에 놓는 칸 수(레이아웃의 2줄 × 4칸). */
    const val TABS_PER_ROW = 4

    // 레이아웃 `widget_todo.xml` 의 세로 여백(고정) — 아래 계산과 같게 유지한다.
    /** 위아래 여백(4dp + 4dp). */
    private const val PADDING_V = 8

    /** 머리 줄(제목·남은 개수·↻) 높이. */
    private const val HEADER = 36

    /** 탭 한 줄 높이. */
    private const val TAB_ROW = 28

    /** 머리 ↔ 탭, 탭 ↔ 목록 사이 여백(2dp + 2dp). */
    private const val TAB_GAP = 2
    private const val LIST_GAP = 2

    /** 목록이 최소 두 줄은 보이는 높이 — 이보다 낮으면 `compact`. */
    private const val MIN_LIST_DP = 60

    /**
     * @param tabRows 탭 줄 수 — 1 이면 4칸, 2 이면 8칸을 쓴다.
     * @param compact `4×2` 처럼 낮은 크기 — 빈 안내를 한 줄로 짧게 쓴다.
     */
    data class Plan(val tabRows: Int, val compact: Boolean) {
        /** 이 계획에서 쓸 수 있는 탭 칸 수(4 또는 8). */
        val tabSlots: Int get() = tabRows * TABS_PER_ROW
    }

    /**
     * 위젯 높이 [heightDp] 에 맞는 계획. 0 이하(크기를 아직 못 읽음)면 [DEFAULT_HEIGHT_DP] 로 본다.
     * [MIN_HEIGHT_DP] 보다 낮게 보고돼도 `4×2` 로 본다(가장 작은 배치가 그보다 작을 수는 없다).
     */
    fun plan(heightDp: Int): Plan {
        val height = when {
            heightDp <= 0 -> DEFAULT_HEIGHT_DP
            heightDp < MIN_HEIGHT_DP -> MIN_HEIGHT_DP
            else -> heightDp
        }
        // 탭 두 줄을 펴도 목록이 두 줄은 남는 높이일 때만 두 줄로 접는다.
        val oneTabRow = PADDING_V + HEADER + TAB_GAP + LIST_GAP + TAB_ROW + MIN_LIST_DP
        val tabRows = if (height >= oneTabRow + TAB_ROW + TAB_GAP) 2 else 1
        return Plan(tabRows = tabRows, compact = height < oneTabRow)
    }
}
