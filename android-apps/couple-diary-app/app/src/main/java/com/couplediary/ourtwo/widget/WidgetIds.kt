package com.couplediary.ourtwo.widget

import com.couplediary.ourtwo.R

/**
 * 위젯 레이아웃(`res/layout/widget_month.xml`)의 뷰 id — `tools/gen_widget_layout.py` 가 만든다.
 * 42칸(6주 × 7일)을 손으로 나열하면 빠뜨리기 쉬워서 생성하고, 만든 파일을 함께 저장한다.
 */
internal object WidgetIds {
    const val CELLS = 42
    const val WEEKS = 6
    const val CHIPS = 2

    val DAYS = intArrayOf(
        R.id.day_1, R.id.day_2, R.id.day_3, R.id.day_4, R.id.day_5, R.id.day_6, R.id.day_7,
        R.id.day_8, R.id.day_9, R.id.day_10, R.id.day_11, R.id.day_12, R.id.day_13, R.id.day_14,
        R.id.day_15, R.id.day_16, R.id.day_17, R.id.day_18, R.id.day_19, R.id.day_20, R.id.day_21,
        R.id.day_22, R.id.day_23, R.id.day_24, R.id.day_25, R.id.day_26, R.id.day_27, R.id.day_28,
        R.id.day_29, R.id.day_30, R.id.day_31, R.id.day_32, R.id.day_33, R.id.day_34, R.id.day_35,
        R.id.day_36, R.id.day_37, R.id.day_38, R.id.day_39, R.id.day_40, R.id.day_41, R.id.day_42,
    )
    val CELLS_ID = intArrayOf(
        R.id.cell_1, R.id.cell_2, R.id.cell_3, R.id.cell_4, R.id.cell_5, R.id.cell_6, R.id.cell_7,
        R.id.cell_8, R.id.cell_9, R.id.cell_10, R.id.cell_11, R.id.cell_12, R.id.cell_13, R.id.cell_14,
        R.id.cell_15, R.id.cell_16, R.id.cell_17, R.id.cell_18, R.id.cell_19, R.id.cell_20, R.id.cell_21,
        R.id.cell_22, R.id.cell_23, R.id.cell_24, R.id.cell_25, R.id.cell_26, R.id.cell_27, R.id.cell_28,
        R.id.cell_29, R.id.cell_30, R.id.cell_31, R.id.cell_32, R.id.cell_33, R.id.cell_34, R.id.cell_35,
        R.id.cell_36, R.id.cell_37, R.id.cell_38, R.id.cell_39, R.id.cell_40, R.id.cell_41, R.id.cell_42,
    )
    val HITS = intArrayOf(
        R.id.hit_1, R.id.hit_2, R.id.hit_3, R.id.hit_4, R.id.hit_5, R.id.hit_6, R.id.hit_7,
        R.id.hit_8, R.id.hit_9, R.id.hit_10, R.id.hit_11, R.id.hit_12, R.id.hit_13, R.id.hit_14,
        R.id.hit_15, R.id.hit_16, R.id.hit_17, R.id.hit_18, R.id.hit_19, R.id.hit_20, R.id.hit_21,
        R.id.hit_22, R.id.hit_23, R.id.hit_24, R.id.hit_25, R.id.hit_26, R.id.hit_27, R.id.hit_28,
        R.id.hit_29, R.id.hit_30, R.id.hit_31, R.id.hit_32, R.id.hit_33, R.id.hit_34, R.id.hit_35,
        R.id.hit_36, R.id.hit_37, R.id.hit_38, R.id.hit_39, R.id.hit_40, R.id.hit_41, R.id.hit_42,
    )
    val MORE = intArrayOf(
        R.id.more_1, R.id.more_2, R.id.more_3, R.id.more_4, R.id.more_5, R.id.more_6, R.id.more_7,
        R.id.more_8, R.id.more_9, R.id.more_10, R.id.more_11, R.id.more_12, R.id.more_13, R.id.more_14,
        R.id.more_15, R.id.more_16, R.id.more_17, R.id.more_18, R.id.more_19, R.id.more_20, R.id.more_21,
        R.id.more_22, R.id.more_23, R.id.more_24, R.id.more_25, R.id.more_26, R.id.more_27, R.id.more_28,
        R.id.more_29, R.id.more_30, R.id.more_31, R.id.more_32, R.id.more_33, R.id.more_34, R.id.more_35,
        R.id.more_36, R.id.more_37, R.id.more_38, R.id.more_39, R.id.more_40, R.id.more_41, R.id.more_42,
    )
    val WEEKS_ID = intArrayOf(
        R.id.month_week_1, R.id.month_week_2, R.id.month_week_3, R.id.month_week_4, R.id.month_week_5, R.id.month_week_6,
    )
    val WEEK_BG = intArrayOf(
        R.id.week_bg_1, R.id.week_bg_2, R.id.week_bg_3, R.id.week_bg_4, R.id.week_bg_5, R.id.week_bg_6,
    )
    val SPAN_IMAGE = intArrayOf(
        R.id.span_image_1, R.id.span_image_2, R.id.span_image_3, R.id.span_image_4, R.id.span_image_5, R.id.span_image_6,
    )
    val SPAN_ROW = intArrayOf(
        R.id.span_row_1, R.id.span_row_2, R.id.span_row_3, R.id.span_row_4, R.id.span_row_5, R.id.span_row_6,
    )
    val CHIP = arrayOf(
        intArrayOf(R.id.chip_1_1, R.id.chip_1_2, R.id.chip_1_3, R.id.chip_1_4, R.id.chip_1_5, R.id.chip_1_6, R.id.chip_1_7, R.id.chip_1_8, R.id.chip_1_9, R.id.chip_1_10, R.id.chip_1_11, R.id.chip_1_12, R.id.chip_1_13, R.id.chip_1_14, R.id.chip_1_15, R.id.chip_1_16, R.id.chip_1_17, R.id.chip_1_18, R.id.chip_1_19, R.id.chip_1_20, R.id.chip_1_21, R.id.chip_1_22, R.id.chip_1_23, R.id.chip_1_24, R.id.chip_1_25, R.id.chip_1_26, R.id.chip_1_27, R.id.chip_1_28, R.id.chip_1_29, R.id.chip_1_30, R.id.chip_1_31, R.id.chip_1_32, R.id.chip_1_33, R.id.chip_1_34, R.id.chip_1_35, R.id.chip_1_36, R.id.chip_1_37, R.id.chip_1_38, R.id.chip_1_39, R.id.chip_1_40, R.id.chip_1_41, R.id.chip_1_42),
        intArrayOf(R.id.chip_2_1, R.id.chip_2_2, R.id.chip_2_3, R.id.chip_2_4, R.id.chip_2_5, R.id.chip_2_6, R.id.chip_2_7, R.id.chip_2_8, R.id.chip_2_9, R.id.chip_2_10, R.id.chip_2_11, R.id.chip_2_12, R.id.chip_2_13, R.id.chip_2_14, R.id.chip_2_15, R.id.chip_2_16, R.id.chip_2_17, R.id.chip_2_18, R.id.chip_2_19, R.id.chip_2_20, R.id.chip_2_21, R.id.chip_2_22, R.id.chip_2_23, R.id.chip_2_24, R.id.chip_2_25, R.id.chip_2_26, R.id.chip_2_27, R.id.chip_2_28, R.id.chip_2_29, R.id.chip_2_30, R.id.chip_2_31, R.id.chip_2_32, R.id.chip_2_33, R.id.chip_2_34, R.id.chip_2_35, R.id.chip_2_36, R.id.chip_2_37, R.id.chip_2_38, R.id.chip_2_39, R.id.chip_2_40, R.id.chip_2_41, R.id.chip_2_42),
    )
    val CHIP_BG = arrayOf(
        intArrayOf(R.id.chip_bg_1_1, R.id.chip_bg_1_2, R.id.chip_bg_1_3, R.id.chip_bg_1_4, R.id.chip_bg_1_5, R.id.chip_bg_1_6, R.id.chip_bg_1_7, R.id.chip_bg_1_8, R.id.chip_bg_1_9, R.id.chip_bg_1_10, R.id.chip_bg_1_11, R.id.chip_bg_1_12, R.id.chip_bg_1_13, R.id.chip_bg_1_14, R.id.chip_bg_1_15, R.id.chip_bg_1_16, R.id.chip_bg_1_17, R.id.chip_bg_1_18, R.id.chip_bg_1_19, R.id.chip_bg_1_20, R.id.chip_bg_1_21, R.id.chip_bg_1_22, R.id.chip_bg_1_23, R.id.chip_bg_1_24, R.id.chip_bg_1_25, R.id.chip_bg_1_26, R.id.chip_bg_1_27, R.id.chip_bg_1_28, R.id.chip_bg_1_29, R.id.chip_bg_1_30, R.id.chip_bg_1_31, R.id.chip_bg_1_32, R.id.chip_bg_1_33, R.id.chip_bg_1_34, R.id.chip_bg_1_35, R.id.chip_bg_1_36, R.id.chip_bg_1_37, R.id.chip_bg_1_38, R.id.chip_bg_1_39, R.id.chip_bg_1_40, R.id.chip_bg_1_41, R.id.chip_bg_1_42),
        intArrayOf(R.id.chip_bg_2_1, R.id.chip_bg_2_2, R.id.chip_bg_2_3, R.id.chip_bg_2_4, R.id.chip_bg_2_5, R.id.chip_bg_2_6, R.id.chip_bg_2_7, R.id.chip_bg_2_8, R.id.chip_bg_2_9, R.id.chip_bg_2_10, R.id.chip_bg_2_11, R.id.chip_bg_2_12, R.id.chip_bg_2_13, R.id.chip_bg_2_14, R.id.chip_bg_2_15, R.id.chip_bg_2_16, R.id.chip_bg_2_17, R.id.chip_bg_2_18, R.id.chip_bg_2_19, R.id.chip_bg_2_20, R.id.chip_bg_2_21, R.id.chip_bg_2_22, R.id.chip_bg_2_23, R.id.chip_bg_2_24, R.id.chip_bg_2_25, R.id.chip_bg_2_26, R.id.chip_bg_2_27, R.id.chip_bg_2_28, R.id.chip_bg_2_29, R.id.chip_bg_2_30, R.id.chip_bg_2_31, R.id.chip_bg_2_32, R.id.chip_bg_2_33, R.id.chip_bg_2_34, R.id.chip_bg_2_35, R.id.chip_bg_2_36, R.id.chip_bg_2_37, R.id.chip_bg_2_38, R.id.chip_bg_2_39, R.id.chip_bg_2_40, R.id.chip_bg_2_41, R.id.chip_bg_2_42),
    )
    val CHIP_TEXT = arrayOf(
        intArrayOf(R.id.chip_text_1_1, R.id.chip_text_1_2, R.id.chip_text_1_3, R.id.chip_text_1_4, R.id.chip_text_1_5, R.id.chip_text_1_6, R.id.chip_text_1_7, R.id.chip_text_1_8, R.id.chip_text_1_9, R.id.chip_text_1_10, R.id.chip_text_1_11, R.id.chip_text_1_12, R.id.chip_text_1_13, R.id.chip_text_1_14, R.id.chip_text_1_15, R.id.chip_text_1_16, R.id.chip_text_1_17, R.id.chip_text_1_18, R.id.chip_text_1_19, R.id.chip_text_1_20, R.id.chip_text_1_21, R.id.chip_text_1_22, R.id.chip_text_1_23, R.id.chip_text_1_24, R.id.chip_text_1_25, R.id.chip_text_1_26, R.id.chip_text_1_27, R.id.chip_text_1_28, R.id.chip_text_1_29, R.id.chip_text_1_30, R.id.chip_text_1_31, R.id.chip_text_1_32, R.id.chip_text_1_33, R.id.chip_text_1_34, R.id.chip_text_1_35, R.id.chip_text_1_36, R.id.chip_text_1_37, R.id.chip_text_1_38, R.id.chip_text_1_39, R.id.chip_text_1_40, R.id.chip_text_1_41, R.id.chip_text_1_42),
        intArrayOf(R.id.chip_text_2_1, R.id.chip_text_2_2, R.id.chip_text_2_3, R.id.chip_text_2_4, R.id.chip_text_2_5, R.id.chip_text_2_6, R.id.chip_text_2_7, R.id.chip_text_2_8, R.id.chip_text_2_9, R.id.chip_text_2_10, R.id.chip_text_2_11, R.id.chip_text_2_12, R.id.chip_text_2_13, R.id.chip_text_2_14, R.id.chip_text_2_15, R.id.chip_text_2_16, R.id.chip_text_2_17, R.id.chip_text_2_18, R.id.chip_text_2_19, R.id.chip_text_2_20, R.id.chip_text_2_21, R.id.chip_text_2_22, R.id.chip_text_2_23, R.id.chip_text_2_24, R.id.chip_text_2_25, R.id.chip_text_2_26, R.id.chip_text_2_27, R.id.chip_text_2_28, R.id.chip_text_2_29, R.id.chip_text_2_30, R.id.chip_text_2_31, R.id.chip_text_2_32, R.id.chip_text_2_33, R.id.chip_text_2_34, R.id.chip_text_2_35, R.id.chip_text_2_36, R.id.chip_text_2_37, R.id.chip_text_2_38, R.id.chip_text_2_39, R.id.chip_text_2_40, R.id.chip_text_2_41, R.id.chip_text_2_42),
    )
    val TABS = intArrayOf(
        R.id.widget_tab_1, R.id.widget_tab_2, R.id.widget_tab_3, R.id.widget_tab_4, R.id.widget_tab_5, R.id.widget_tab_6, R.id.widget_tab_7,
        R.id.widget_tab_8, R.id.widget_tab_9, R.id.widget_tab_10, R.id.widget_tab_11, R.id.widget_tab_12,
    )
    val TAB_BG = intArrayOf(
        R.id.widget_tab_1_bg, R.id.widget_tab_2_bg, R.id.widget_tab_3_bg, R.id.widget_tab_4_bg, R.id.widget_tab_5_bg, R.id.widget_tab_6_bg, R.id.widget_tab_7_bg,
        R.id.widget_tab_8_bg, R.id.widget_tab_9_bg, R.id.widget_tab_10_bg, R.id.widget_tab_11_bg, R.id.widget_tab_12_bg,
    )
    val TAB_TEXT = intArrayOf(
        R.id.widget_tab_1_text, R.id.widget_tab_2_text, R.id.widget_tab_3_text, R.id.widget_tab_4_text, R.id.widget_tab_5_text, R.id.widget_tab_6_text, R.id.widget_tab_7_text,
        R.id.widget_tab_8_text, R.id.widget_tab_9_text, R.id.widget_tab_10_text, R.id.widget_tab_11_text, R.id.widget_tab_12_text,
    )
    val TAB_ROWS = intArrayOf(
        R.id.month_tabs_row1, R.id.month_tabs_row2,
    )
    val WEEKDAY = intArrayOf(
        R.id.weekday_1, R.id.weekday_2, R.id.weekday_3, R.id.weekday_4, R.id.weekday_5, R.id.weekday_6, R.id.weekday_7,
    )
}
