package com.couplediary.ddaywidget.widget

/**
 * 위젯 꾸미기 설정 화면(`WidgetStyleActivity`)이 쓰는 **순수 선택지·변환·요약** (v1.0.1 · v1.0.2).
 *
 * Android 화면 없이 단위 테스트할 수 있게 값 계산만 여기 모았다.
 * [DdayStyle] 의 필드를 **빠짐없이** 선택지로 노출한다.
 *  - [pastelModes]        파스텔 / 심플                 → [DdayStyle.pastel]
 *  - [transparencySteps]  0% 완전 투명 / 50% 반투명 / 100% 불투명 → [DdayStyle.transparency]
 *  - [countFontSteps]     작게 / 보통 / 크게 / 아주 크게  → [DdayStyle.countFont]  (v1.0.2 · 디데이 숫자 크기)
 *  - [titleFontSteps]     작게 / 보통 / 크게 / 아주 크게  → [DdayStyle.titleFont]  (v1.0.2 · 제목 크기)
 *  - [fontSteps]          예전 단일 글자 크기 — 두 값을 함께 바꿀 때 쓴다 → [DdayStyle.font]
 *  - [themes]             시스템 / 라이트 / 다크          → [DdayStyle.theme]
 *  - [textColors]         자동 / 흰색 / 검정             → [DdayStyle.textColor]
 *  - 표시할 D-day         자동 / 고른 D-day             → [DdayStyle.pick]
 */
object WidgetStyleControls {

    /** 파스텔(true) · 심플(false) — 화면의 두 버튼 순서. */
    val pastelModes: List<Boolean> = listOf(true, false)

    /** 배경 투명도 슬라이더 3단계 — 0% · 50% · 100% 순. */
    val transparencySteps: List<WidgetTransparency> = WidgetTransparency.entries

    /** 글자 크기 4단계 — 작게 · 보통 · 크게 · 아주 크게 순(예전 단일 컨트롤 호환). */
    val fontSteps: List<WidgetFontStep> = WidgetFontStep.entries

    /** **디데이 숫자 크기** 4단계 — 작게 · 보통 · 크게 · 아주 크게 순 (v1.0.2). */
    val countFontSteps: List<WidgetFontStep> = WidgetFontStep.entries

    /** **제목 크기** 4단계 — 작게 · 보통 · 크게 · 아주 크게 순 (v1.0.2). */
    val titleFontSteps: List<WidgetFontStep> = WidgetFontStep.entries

    /** 테마 3가지 — 시스템 · 라이트 · 다크 순. */
    val themes: List<WidgetTheme> = WidgetTheme.entries

    /** 글자색 3가지 — 자동 · 흰색 · 검정 순. */
    val textColors: List<WidgetTextColor> = WidgetTextColor.entries

    /* ------------------------------------------------------------ 선택 위치 */

    fun pastelStep(style: DdayStyle): Int = if (style.pastel) 0 else 1

    fun transparencyStep(style: DdayStyle): Int =
        transparencySteps.indexOf(style.transparency).coerceAtLeast(0)

    fun fontStep(style: DdayStyle): Int = fontSteps.indexOf(style.font).coerceAtLeast(0)

    fun countFontStep(style: DdayStyle): Int = countFontSteps.indexOf(style.countFont).coerceAtLeast(0)

    fun titleFontStep(style: DdayStyle): Int = titleFontSteps.indexOf(style.titleFont).coerceAtLeast(0)

    fun themeStep(style: DdayStyle): Int = themes.indexOf(style.theme).coerceAtLeast(0)

    fun textColorStep(style: DdayStyle): Int = textColors.indexOf(style.textColor).coerceAtLeast(0)

    /* ------------------------------------------------------------ 값 바꾸기 */

    fun withPastel(style: DdayStyle, step: Int): DdayStyle =
        style.copy(pastel = pastelModes.getOrElse(step) { true })

    fun withTransparency(style: DdayStyle, step: Int): DdayStyle =
        style.copy(transparency = transparencySteps[step.coerceIn(0, transparencySteps.lastIndex)])

    /** 예전 단일 글자 크기 컨트롤과 같은 동작 — 숫자·제목·기존 `font` 를 함께 바꾼다. */
    fun withFont(style: DdayStyle, step: Int): DdayStyle {
        val font = fontSteps[step.coerceIn(0, fontSteps.lastIndex)]
        return style.copy(font = font, countFont = font, titleFont = font)
    }

    /** 디데이 숫자 크기만 바꾼다 — 제목 크기·다른 설정은 그대로 (v1.0.2). */
    fun withCountFont(style: DdayStyle, step: Int): DdayStyle =
        style.copy(countFont = countFontSteps[step.coerceIn(0, countFontSteps.lastIndex)])

    /** 제목 크기만 바꾼다 — 숫자 크기·다른 설정은 그대로 (v1.0.2). */
    fun withTitleFont(style: DdayStyle, step: Int): DdayStyle =
        style.copy(titleFont = titleFontSteps[step.coerceIn(0, titleFontSteps.lastIndex)])

    fun withTheme(style: DdayStyle, step: Int): DdayStyle =
        style.copy(theme = themes[step.coerceIn(0, themes.lastIndex)])

    fun withTextColor(style: DdayStyle, step: Int): DdayStyle =
        style.copy(textColor = textColors[step.coerceIn(0, textColors.lastIndex)])

    /** 기본값 복원 — [DdayStyle.DEFAULT] (파스텔 · 100% 불투명 · 숫자 보통 · 제목 보통 · 시스템 · 자동 · D-day 자동). */
    fun reset(): DdayStyle = DdayStyle.DEFAULT

    /* ------------------------------------------------------------ 요약 문구 */

    /** 지금 모양 한 줄 요약 — 로그인 화면(`LoginActivity`)의 설정 버튼 아래에 보여 준다. */
    fun summary(style: DdayStyle, choices: List<DdayItem> = emptyList()): String = buildString {
        append(if (style.pastel) "파스텔" else "심플")
        append(" · ").append(style.transparency.label).append(' ').append(style.transparency.caption)
        append(" · ").append(style.theme.label).append(" 테마")
        append(" · 글자 ").append(style.textColor.label)
        append(" · 숫자 ").append(style.countFont.label)
        append(" · 제목 ").append(style.titleFont.label)
        when {
            style.pick.isBlank() -> append(" · D-day 자동")
            else -> {
                val picked = choices.firstOrNull { it.id == style.pick }
                if (picked != null) append(" · ").append(picked.emoji).append(' ').append(picked.label)
                else append(" · 선택한 D-day 없음 → 자동")
            }
        }
    }

    /** 표시할 D-day 버튼에 쓸 한 줄 — 지금 고른 D-day 가 목록에 없으면 자동으로 폴백된다고 알린다. */
    fun pickButtonLabel(style: DdayStyle, choices: List<DdayItem>, autoLabel: String): String {
        if (style.pick.isBlank()) return autoLabel
        val picked = choices.firstOrNull { it.id == style.pick }
        return if (picked != null) "${picked.emoji} ${picked.label} · ${picked.count}"
        else "선택한 D-day 없음 → 자동"
    }
}
