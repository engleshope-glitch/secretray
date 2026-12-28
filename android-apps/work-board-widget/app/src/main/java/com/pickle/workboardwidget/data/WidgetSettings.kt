package com.pickle.workboardwidget.data

/**
 * 위젯 설정 모델(v1.2.0) — Android 프레임워크 없이 JVM 단위 테스트로 검증할 수 있는 순수 Kotlin.
 *
 *  - 글자 크기 프리셋 4단계(보통 1.0x · 크게 1.25x[기본] · 아주 크게 1.45x · 특대 1.65x)
 *  - 목록은 `ListView` 로 제한 없이 스크롤 (옛 RowMode 는 하위 호환용으로만 남긴다)
 *  - 배경 진하기 — 슬라이더 0%(완전 투명) ~ 100%(완전 불투명), 기본 90%
 *  - 외곽 테두리 표시 ON/OFF (기본 ON) — OFF 면 위젯 바깥 hairline·탭 카드·칩·루틴 줄 테두리를 모두 없앤다
 *  - 보조 줄 3단계(숨김 / 담당만 / 세부 내용[기본]) · 상단 탭·숫자 카드 / 하단 루틴 한 줄 토글
 *  - 위젯 내부 탭(진행 / 로그 / 루틴 / 완료) — 탭마다 고유 포인트 컬러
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

/** 보조 줄 표시 모드(v1.1.1) — 숨김 / 담당만 / 세부 내용(기본). */
enum class SubLineMode(val key: String, val label: String) {
    NONE("none", "숨김"),
    OWNER_ONLY("owner", "담당만"),
    DETAIL("detail", "세부 내용"),
    ;

    companion object {
        val DEFAULT = DETAIL
        val ALL: List<SubLineMode> = entries

        fun fromKey(key: String?): SubLineMode =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/**
 * 위젯 안에서 전환하는 4개 탭 — v1.2.0 부터 탭마다 고유 포인트 컬러(다크 배경에서 AA 이상 가독성).
 *  - 진행: 블루 `#60A5FA` · 로그: 앰버 `#FBBF24` · 루틴: 민트 `#34D399` · 완료: 퍼플 `#C084FC`
 *  - [inactiveColor] 는 선택되지 않은 탭의 라벨·숫자에 쓰는 같은 색의 75% 알파 버전.
 */
enum class WidgetTab(val key: String, val label: String, val accentColor: Int) {
    PROGRESS("progress", "진행", 0xFF60A5FA.toInt()),
    LOG("log", "로그", 0xFFFBBF24.toInt()),
    ROUTINE("routine", "루틴", 0xFF34D399.toInt()),
    DONE("done", "완료", 0xFFC084FC.toInt()),
    ;

    /** 선택되지 않은 탭의 라벨·숫자색 — 탭 고유 색 75% 알파(0xBF)라 선택 안 해도 탭별 색이 구분된다. */
    val inactiveColor: Int
        get() = (accentColor and 0x00FFFFFF) or (INACTIVE_ALPHA shl 24)

    /** 선택된 탭 배경 틴트(약 18% 알파, `#2E<RGB>`) — drawable 의 solid 색과 같은 값. */
    val selectedTintColor: Int
        get() = (accentColor and 0x00FFFFFF) or (SELECTED_TINT_ALPHA shl 24)

    companion object {
        val DEFAULT = PROGRESS
        val ALL: List<WidgetTab> = entries

        /** 비활성 탭 라벨·숫자 알파(75%). */
        const val INACTIVE_ALPHA = 0xBF

        /** 선택된 탭 배경 틴트 알파(0x2E ≈ 18%). */
        const val SELECTED_TINT_ALPHA = 0x2E

        fun fromKey(key: String?): WidgetTab =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/** 위젯 설정 한 벌 — 기본값은 `크게(1.25x)` · 전체 스크롤 · 배경 90% · 테두리 표시 · 보조 줄 세부 내용 · 모두 표시. */
data class WidgetSettings(
    val fontScale: FontScale = FontScale.DEFAULT,
    val rowMode: RowMode = RowMode.DEFAULT,
    /** 배경 불투명도 % — 0(완전 투명) ~ 100(완전 불투명). */
    val bgOpacityPct: Int = DEFAULT_BG_OPACITY_PCT,
    val subLineMode: SubLineMode = SubLineMode.DEFAULT,
    val showKpi: Boolean = true,
    val showRoutine: Boolean = true,
    /** 외곽 테두리(위젯 바깥 hairline·탭 카드·칩·루틴 줄) 표시 여부 — 기본 ON. */
    val showBorder: Boolean = true,
) {
    /** 보조 줄을 한 줄이라도 쓰는지 — 숨김이 아니면 제목은 1줄(숨김이면 제목 2줄까지). */
    val showSubLine: Boolean
        get() = subLineMode != SubLineMode.NONE

    companion object {
        /** WorkBoardStore 와 같은 SharedPreferences 파일을 쓴다. */
        const val PREFS_NAME = "workboard-widget-v1"
        const val KEY_FONT_SCALE = "cfg_font_scale"
        const val KEY_ROW_MODE = "cfg_row_mode"

        /** v1.1.1 부터 쓰는 배경 불투명도 % (0~100 정수). */
        const val KEY_BG_OPACITY_PCT = "cfg_bg_opacity_pct"

        /** v1.1.0 까지의 배경 진하기 문자열 키 (`95`/`90`/`72`/`45`) — 마이그레이션에만 쓴다. */
        const val KEY_BG_LEGACY_DEPTH = "cfg_background"

        /** 더 이전 이름의 알파 값(0~255 또는 0~100) — 있으면 마이그레이션에만 쓴다. */
        const val KEY_BG_LEGACY_ALPHA = "cfg_bg_alpha"

        /** v1.1.1 부터 쓰는 보조 줄 모드 문자열 키 (`none`/`owner`/`detail`). */
        const val KEY_SUB_LINE_MODE = "cfg_sub_line_mode"

        /** v1.1.0 까지의 보조 줄 boolean 키 — 없으면 마이그레이션에만 쓴다. */
        const val KEY_SHOW_SUB_LINE = "cfg_show_sub_line"
        const val KEY_SHOW_KPI = "cfg_show_kpi"
        const val KEY_SHOW_ROUTINE = "cfg_show_routine"

        /** v1.2.0 부터 쓰는 외곽 테두리 표시 boolean 키(기본 true). */
        const val KEY_SHOW_BORDER = "cfg_show_border"
        const val KEY_SELECTED_TAB = "cfg_selected_tab"

        const val MIN_BG_OPACITY_PCT = 0
        const val MAX_BG_OPACITY_PCT = 100
        const val DEFAULT_BG_OPACITY_PCT = 90

        val DEFAULT = WidgetSettings()

        /** 0~100 밖의 값은 잘라 낸다. */
        fun clampBgOpacity(pct: Int): Int = pct.coerceIn(MIN_BG_OPACITY_PCT, MAX_BG_OPACITY_PCT)

        /**
         * 불투명도 % → 알파 바이트(0~255). RemoteViews `ImageView.setImageAlpha` 에 그대로 넣는다.
         * 90% → 230(E6) · 95% → 242(F2) · 72% → 184(B8) · 45% → 115(73) · 0% → 0 · 100% → 255.
         */
        fun bgAlphaByte(pct: Int): Int = (clampBgOpacity(pct) * 255 + 50) / 100

        /**
         * 저장된 배경 값을 읽는다.
         *  1) 새 정수 키 `cfg_bg_opacity_pct` 가 있으면 그것(0~100).
         *  2) 옛 알파 키 `cfg_bg_alpha` 가 있으면: 0~100 이면 % 로, 101~255 면 알파(0~255)를 % 로 환산.
         *  3) 옛 배경 진하기 문자열 `cfg_background`(`95`/`90`/`72`/`45`) 이 있으면 그 숫자를 % 로.
         *  4) 아무것도 없으면 기본 90%.
         */
        fun resolveBgOpacity(savedPct: Int?, legacyAlpha: Int?, legacyDepth: String?): Int {
            if (savedPct != null) return clampBgOpacity(savedPct)
            if (legacyAlpha != null) {
                return if (legacyAlpha in MIN_BG_OPACITY_PCT..MAX_BG_OPACITY_PCT) {
                    clampBgOpacity(legacyAlpha)
                } else {
                    clampBgOpacity((legacyAlpha.coerceIn(0, 255) * 100 + 127) / 255)
                }
            }
            val depth = legacyDepth?.trim()?.toIntOrNull() ?: return DEFAULT_BG_OPACITY_PCT
            return clampBgOpacity(depth)
        }

        /**
         * 저장된 보조 줄 모드를 읽는다. 새 문자열 키가 있으면 그것을 쓰고,
         * 없으면(v1.1.0 이하에서 올라온 경우) 옛 boolean 을 옮긴다: false → [SubLineMode.NONE], true/없음 → [SubLineMode.DETAIL].
         */
        fun resolveSubLineMode(savedMode: String?, legacyShowSubLine: Boolean?): SubLineMode {
            if (savedMode != null) return SubLineMode.fromKey(savedMode)
            return if (legacyShowSubLine == false) SubLineMode.NONE else SubLineMode.DETAIL
        }
    }
}
