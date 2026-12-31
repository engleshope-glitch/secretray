package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue

/**
 * 잠금화면 배경(v1.2.20) — 카드 2(진행률 카드)의 표시 모드.
 *
 * - [YEAR_BAR] : `2026 | 99%` + 가로 진행 막대 + `오늘 12. 28. · 3일 남음`
 * - [DOT_MONTHS] : 전월 / 당월 / 익월 3개월 점(dot) 달력
 */
enum class LockscreenMode(val wire: String, val label: String) {
    YEAR_BAR("year_bar", "연도 진행률 바"),
    DOT_MONTHS("dot_months", "3개월 점 달력"),
    ;

    companion object {
        fun of(raw: String?): LockscreenMode = entries.firstOrNull { it.wire == raw?.trim() } ?: YEAR_BAR
    }
}

/** 잠금화면 배경의 바탕 — 기본 다크 그라데이션 또는 사용자가 고른 사진(어둡게 덮음). */
enum class LockscreenBackground(val wire: String, val label: String) {
    DARK("dark", "기본 다크"),
    PHOTO("photo", "사진 선택"),
    ;

    companion object {
        fun of(raw: String?): LockscreenBackground = entries.firstOrNull { it.wire == raw?.trim() } ?: DARK
    }
}

/**
 * 잠금화면 배경 설정 — 기기 저장소(`lockscreen.v1`)에만 두고 클라우드 문서(`events`)는 건드리지 않는다.
 *
 * - [autoUpdate] : 일정·할 일이 바뀔 때와 매일 0시 1분에 배경을 다시 만들어 적용(기본 꺼짐 — 사용자가 켤 때만).
 * - [topMarginPct] : 화면 위쪽에서 첫 카드가 시작하는 높이(%). 갤럭시 One UI 의 큰 시계 아래에 오도록 34% 가 기본.
 * - [cardOpacityPct] : 카드 바탕의 진하기(%).
 * - [photoUri] : 사진 배경의 content:// 주소(SAF 로 고른 사진, 읽기 권한을 유지).
 * - [showDday]·[showProgress]·[showWeek]·[showTodos] : 카드 4종을 하나씩 켜고 끈다.
 */
data class LockscreenSettings(
    val autoUpdate: Boolean = false,
    val mode: LockscreenMode = LockscreenMode.YEAR_BAR,
    val topMarginPct: Int = DEFAULT_TOP_MARGIN,
    val cardOpacityPct: Int = DEFAULT_OPACITY,
    val background: LockscreenBackground = LockscreenBackground.DARK,
    val photoUri: String = "",
    val showDday: Boolean = true,
    val showProgress: Boolean = true,
    val showWeek: Boolean = true,
    val showTodos: Boolean = true,
) {

    /** 사진을 고르지 않았으면 기본 다크로 그린다. */
    val effectiveBackground: LockscreenBackground
        get() = if (background == LockscreenBackground.PHOTO && photoUri.isBlank()) LockscreenBackground.DARK else background

    /** 범위를 벗어난 값(옛 저장값·직접 고친 값)을 안전한 범위로 맞춘다. */
    fun normalized(): LockscreenSettings = copy(
        topMarginPct = topMarginPct.coerceIn(TOP_MIN, TOP_MAX),
        cardOpacityPct = cardOpacityPct.coerceIn(OPACITY_MIN, OPACITY_MAX),
        photoUri = photoUri.trim(),
    )

    fun encode(): String = Json.encode(
        JsonValue.Obj.of(
            "autoUpdate" to JsonValue.Bool(autoUpdate),
            "mode" to JsonValue.Str(mode.wire),
            "topMarginPct" to JsonValue.Num(topMarginPct.toString()),
            "cardOpacityPct" to JsonValue.Num(cardOpacityPct.toString()),
            "background" to JsonValue.Str(background.wire),
            "photoUri" to JsonValue.Str(photoUri),
            "showDday" to JsonValue.Bool(showDday),
            "showProgress" to JsonValue.Bool(showProgress),
            "showWeek" to JsonValue.Bool(showWeek),
            "showTodos" to JsonValue.Bool(showTodos),
        ),
    )

    companion object {
        const val TOP_MIN = 18
        const val TOP_MAX = 46
        const val DEFAULT_TOP_MARGIN = 34
        const val OPACITY_MIN = 40
        const val OPACITY_MAX = 100
        const val DEFAULT_OPACITY = 82

        val DEFAULT = LockscreenSettings()

        /** 저장된 JSON → 설정. 없거나 망가진 값은 기본값(항목마다 따로). */
        fun decode(raw: String?): LockscreenSettings {
            val obj = Json.parseObjectOrNull(raw) ?: return DEFAULT
            val d = DEFAULT
            return LockscreenSettings(
                autoUpdate = (obj["autoUpdate"] as? JsonValue.Bool)?.value ?: d.autoUpdate,
                mode = LockscreenMode.of(obj.string("mode")),
                topMarginPct = (obj["topMarginPct"] as? JsonValue.Num)?.long?.toInt() ?: d.topMarginPct,
                cardOpacityPct = (obj["cardOpacityPct"] as? JsonValue.Num)?.long?.toInt() ?: d.cardOpacityPct,
                background = LockscreenBackground.of(obj.string("background")),
                photoUri = obj.string("photoUri").orEmpty(),
                showDday = (obj["showDday"] as? JsonValue.Bool)?.value ?: d.showDday,
                showProgress = (obj["showProgress"] as? JsonValue.Bool)?.value ?: d.showProgress,
                showWeek = (obj["showWeek"] as? JsonValue.Bool)?.value ?: d.showWeek,
                showTodos = (obj["showTodos"] as? JsonValue.Bool)?.value ?: d.showTodos,
            ).normalized()
        }
    }
}
