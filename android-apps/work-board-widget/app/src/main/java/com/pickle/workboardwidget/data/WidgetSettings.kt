package com.pickle.workboardwidget.data

/**
 * 위젯 설정 모델(v1.1.0) — Android 프레임워크 없이 JVM 단위 테스트로 검증할 수 있는 순수 Kotlin.
 *
 *  - 글자 크기 프리셋 4단계(보통 1.0x · 크게 1.25x[기본] · 아주 크게 1.45x · 특대 1.65x)
 *  - 표시 항목 수(자동 / 3·4·5·6줄)
 *  - 배경 진하기(95% / 90% / 72% / 45%)
 *  - 보조 줄(담당·요약) / 상단 KPI / 하단 루틴 한 줄 토글
 *  - 위젯 내부 탭(진행 / 로그 / 루틴 / 완료)
 */

/** 글자 크기 프리셋 — 위젯의 모든 글자 크기(sp)를 한 곳에서 정한다. */
enum class FontScale(
    val key: String,
    val label: String,
    val scaleText: String,
    val scale: Float,
    val headerSp: Float,
    val updatedSp: Float,
    val offlineSp: Float,
    val kpiValueSp: Float,
    val kpiLabelSp: Float,
    val tabSp: Float,
    val chipSp: Float,
    val titleSp: Float,
    val subSp: Float,
    val routineSp: Float,
) {
    NORMAL(
        key = "normal", label = "보통", scaleText = "1.0x", scale = 1.0f,
        headerSp = 15f, updatedSp = 11f, offlineSp = 10f,
        kpiValueSp = 20f, kpiLabelSp = 11f, tabSp = 12.5f,
        chipSp = 10.5f, titleSp = 14.5f, subSp = 12f, routineSp = 11.5f,
    ),
    LARGE(
        key = "large", label = "크게", scaleText = "1.25x", scale = 1.25f,
        headerSp = 18f, updatedSp = 13f, offlineSp = 11.5f,
        kpiValueSp = 24f, kpiLabelSp = 13f, tabSp = 15f,
        chipSp = 12.5f, titleSp = 18f, subSp = 14.5f, routineSp = 13.5f,
    ),
    XLARGE(
        key = "xlarge", label = "아주 크게", scaleText = "1.45x", scale = 1.45f,
        headerSp = 20f, updatedSp = 14.5f, offlineSp = 13f,
        kpiValueSp = 28f, kpiLabelSp = 14.5f, tabSp = 17.5f,
        chipSp = 13.5f, titleSp = 21f, subSp = 16.5f, routineSp = 15f,
    ),
    HUGE(
        key = "huge", label = "특대", scaleText = "1.65x", scale = 1.65f,
        headerSp = 22f, updatedSp = 16f, offlineSp = 14f,
        kpiValueSp = 31f, kpiLabelSp = 16f, tabSp = 19.5f,
        chipSp = 14.5f, titleSp = 24f, subSp = 18.5f, routineSp = 16.5f,
    ),
    ;

    companion object {
        val DEFAULT = LARGE

        fun fromKey(key: String?): FontScale =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/** 표시 항목 수 — 자동(높이·글자 크기에 맞춤) 또는 3~6줄 강제. */
enum class RowMode(val key: String, val label: String, val fixedRows: Int?) {
    AUTO("auto", "자동", null),
    ROWS_3("3", "3줄", 3),
    ROWS_4("4", "4줄", 4),
    ROWS_5("5", "5줄", 5),
    ROWS_6("6", "6줄", 6),
    ;

    companion object {
        val DEFAULT = AUTO

        fun fromKey(key: String?): RowMode =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/** 배경 진하기 — 둥근 모서리를 유지한 채 카드 배경 알파만 바꾼다. */
enum class BackgroundDepth(
    val key: String,
    val label: String,
    val alphaPercent: Int,
    val argb: Int,
) {
    DARK_95("95", "진하게 95%", 95, 0xF211161D.toInt()),
    DEFAULT_90("90", "기본 90%", 90, 0xE611161D.toInt()),
    TRANSLUCENT_72("72", "반투명 72%", 72, 0xB811161D.toInt()),
    CLEAR_45("45", "투명 45%", 45, 0x7311161D.toInt()),
    ;

    /** 알파 채널(0~255). */
    val alphaByte: Int get() = (argb ushr 24) and 0xFF

    companion object {
        val DEFAULT = DEFAULT_90

        fun fromKey(key: String?): BackgroundDepth =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/** 위젯 안에서 전환하는 4개 탭. */
enum class WidgetTab(val key: String, val label: String, val accentColor: Int) {
    PROGRESS("progress", "진행", 0xFF4FC3F7.toInt()),
    LOG("log", "로그", 0xFFFFB74D.toInt()),
    ROUTINE("routine", "루틴", 0xFFB388FF.toInt()),
    DONE("done", "완료", 0xFF66BB6A.toInt()),
    ;

    companion object {
        val DEFAULT = PROGRESS
        val ALL: List<WidgetTab> = entries

        fun fromKey(key: String?): WidgetTab =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/** 위젯 설정 한 벌 — 기본값은 `크게(1.25x)` · 자동 줄 수 · 기본 90% · 모두 표시. */
data class WidgetSettings(
    val fontScale: FontScale = FontScale.DEFAULT,
    val rowMode: RowMode = RowMode.DEFAULT,
    val background: BackgroundDepth = BackgroundDepth.DEFAULT,
    val showSubLine: Boolean = true,
    val showKpi: Boolean = true,
    val showRoutine: Boolean = true,
) {
    companion object {
        /** WorkBoardStore 와 같은 SharedPreferences 파일을 쓴다. */
        const val PREFS_NAME = "workboard-widget-v1"
        const val KEY_FONT_SCALE = "cfg_font_scale"
        const val KEY_ROW_MODE = "cfg_row_mode"
        const val KEY_BACKGROUND = "cfg_background"
        const val KEY_SHOW_SUB_LINE = "cfg_show_sub_line"
        const val KEY_SHOW_KPI = "cfg_show_kpi"
        const val KEY_SHOW_ROUTINE = "cfg_show_routine"
        const val KEY_SELECTED_TAB = "cfg_selected_tab"

        val DEFAULT = WidgetSettings()
    }
}
