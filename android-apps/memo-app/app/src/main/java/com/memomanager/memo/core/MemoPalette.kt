package com.memomanager.memo.core

import kotlin.math.abs
import kotlin.math.pow

/**
 * 분류 색 이름표 — **24색** (v1.0.11).
 *
 * `DesktopCalendar v1.0.21` · `일정수첩 v1.30` 과 **같은 ID 24개**(`blue` … `gray`)를 같은 순서로 쓴다.
 * Supabase `secretary_state` 에는 예전처럼 `color: "forest"` 같은 **짧은 문자열 하나**로 실리므로
 * 문서 모양·새 필드는 없다. 어느 앱에서 고른 색이든 다른 앱에서 기본색으로 떨어지지 않는다.
 *
 * 앞 여섯 색(`blue`·`green`·`rose`·`violet`·`amber`·`teal`)은 v1.0.7 부터 쓰던 파스텔 이름표
 * (`yellow`·`sky`·`mint`·`pink`)와 **ID 가 겹치지 않게** 새 이름표의 순서를 그대로 따른다.
 * 예전 파스텔 이름 `yellow`·`sky`·`mint`·`pink` 는 새 이름표 안의 같은 ID 이고,
 * `lavender` 는 새 이름표에 없지만 **예전 저장분을 읽기 위해** 마지막에 남겨 둔다(고르는 그리드에는
 * 그 색을 쓰는 분류를 열었을 때만 나온다 — 일정수첩 v1.30 과 같은 방식).
 *
 * ## 값 세 가지
 * - [rgb] **대표 색** — 색 고르는 칸(스와치)에 칠하는 값. DesktopCalendar v1.0.21 과 같은 값이다.
 * - [lightRgb] **밝은 바탕 위 글자** — 라이트 테마의 배지 글자·점.
 * - [darkRgb] **어두운 바탕 위 글자** — 다크 테마의 배지 글자·점.
 *
 * 배지 바탕(연한 색)과 글자색은 [MemoPalette] 가 대표 색에서 계산한다. 계산한 글자색은
 * 바탕과의 대비가 4.5:1 아래로 내려가지 않도록 필요하면 더 어둡게(라이트) 또는 더 밝게(다크) 민다.
 */
enum class MemoColor(
    val wire: String,
    val label: String,
    val rgb: Int,
    val lightRgb: Int,
    val darkRgb: Int,
) {
    BLUE("blue", "파랑", 0x5A689A, 0x2E4BD8, 0xA9BAFF),
    GREEN("green", "초록", 0x487A68, 0x0E7B55, 0x7FD6B4),
    ROSE("rose", "분홍", 0x9A4A60, 0xB3375A, 0xFFA3B8),
    VIOLET("violet", "보라", 0x6C5A98, 0x5B3FD6, 0xC4B0FF),
    AMBER("amber", "주황", 0x966E2E, 0x8A5200, 0xF2B45A),
    TEAL("teal", "청록", 0x2C6C78, 0x00676E, 0x6FD8DE),
    RED("red", "빨강", 0xC0392B, 0xC0392B, 0xDB695D),
    CORAL("coral", "산호", 0xBC563A, 0xBC563A, 0xCC7158),
    ORANGE("orange", "오렌지", 0xAC6019, 0xAC6019, 0xD0741E),
    YELLOW("yellow", "노랑", 0x8D7017, 0x8D7017, 0xA7851B),
    LIME("lime", "라임", 0x637C1F, 0x637C1F, 0x779425),
    MINT("mint", "민트", 0x2C8267, 0x2C8267, 0x359D7C),
    FOREST("forest", "숲색", 0x2E7A4E, 0x2E7A4E, 0x3B9B63),
    AQUA("aqua", "물빛", 0x237E84, 0x237E84, 0x2A99A0),
    SKY("sky", "하늘", 0x3976BE, 0x3976BE, 0x588ECD),
    INDIGO("indigo", "남보라", 0x4A4EA8, 0x4A4EA8, 0x8184C8),
    NAVY("navy", "남색", 0x2B3A6B, 0x2B3A6B, 0x7689C8),
    PURPLE("purple", "자주", 0x7A4AA8, 0x7A4AA8, 0xA07AC4),
    PLUM("plum", "자두", 0x8E3F86, 0x8E3F86, 0xBF6FB7),
    MAGENTA("magenta", "자홍", 0xA83A99, 0xA83A99, 0xCA65BC),
    PINK("pink", "연분홍", 0xB8437E, 0xB8437E, 0xC96A9A),
    BROWN("brown", "갈색", 0x8A5A34, 0x8A5A34, 0xBB7C4A),
    SLATE("slate", "슬레이트", 0x5A667A, 0x5A667A, 0x808CA1),
    GRAY("gray", "회색", 0x70747B, 0x70747B, 0x878B92),

    /** 예전 메모 파스텔 이름 — 새 이름표에는 없지만 예전 저장분을 읽기 위해 남긴다. */
    LAVENDER("lavender", "연보라", 0x5B3FA8, 0x5B3FA8, 0xB9A6FF),
    ;

    /** 고르는 그리드에 나오는가 — 레거시 [LAVENDER] 는 그 색을 쓰는 분류를 열 때만 보인다. */
    val inPalette: Boolean get() = this != LAVENDER

    companion object {

        /** 고르는 그리드의 24색 — 이 순서가 `일정수첩 v1.30`·`DesktopCalendar v1.0.21` 과 같다. */
        val palette: List<MemoColor> = entries.filter { it.inPalette }

        /** 그리드 한 줄에 놓는 칸 수(24색 = 8칸 × 3줄). */
        const val GRID_COLUMNS = 8

        /** 예전 코드가 쓰던 이름 목록(저장 값 검사용). */
        val wires: List<String> = entries.map { it.wire }

        /** 저장 값 → 색. 모르는 값·빈 값은 v1.0.6 과 같은 [YELLOW]. */
        fun of(raw: String?): MemoColor {
            val v = raw?.trim().orEmpty()
            if (v.isEmpty()) return YELLOW
            return entries.firstOrNull { it.wire == v } ?: YELLOW
        }

        /** 이 기기에 없는(다른 앱이 새로 만든) 색 값인가 — 저장할 때 값을 잃지 않게 확인용. */
        fun knows(raw: String?): Boolean {
            val v = raw?.trim().orEmpty()
            return entries.any { it.wire == v }
        }
    }
}

/**
 * 분류 색 계산 — 대표 색 하나에서 **색 고르는 칸·배지 바탕·배지 글자**를 만든다.
 *
 * 안드로이드에 기대지 않는 순수 코틀린이라 단위 테스트로 대비를 그대로 검증한다.
 * 화면(Compose)·위젯(RemoteViews)·설정 미리보기가 같은 함수를 쓰므로 본체와 위젯이 어긋나지 않는다.
 *
 * 색은 모두 ARGB(`0xAARRGGBB`) 정수다.
 */
object MemoPalette {

    /** 배지 바탕이 될 만큼 옅게 만들 때 대표 색이 남는 비율(라이트). */
    private const val LIGHT_TINT = 0.14f

    /** 다크 테마의 배지 바탕 — 대표 색이 남는 비율. */
    private const val DARK_TINT = 0.20f

    /** 라이트 테마의 바탕색(카드 흰색)과 다크 테마의 바탕색 — 옅은 배지를 만들 기준. */
    const val LIGHT_SURFACE = 0xFFFFFF
    const val DARK_SURFACE = 0x1C1C21

    /** 배지 글자가 배경과 지켜야 하는 최소 대비(WCAG AA 본문 기준). */
    const val MIN_CONTRAST = 4.5

    /**
     * 불투명 알파(0xFF000000). Compose `Color(Int)` 는 알파 0 인 색을 **완전히 투명**하게 그린다.
     * v1.1.4 — 색을 돌려주는 함수는 모두 이 값을 채운다(v1.1.3 은 대비 보정 색의 알파가 0으로 지워져
     * 선택된 분류 칩·분류 배지·메모 카드 글자가 보이지 않았다).
     */
    private const val OPAQUE = 0xFF shl 24

    /** 색의 알파(0~255) — 테스트·검증용. */
    fun alpha(argb: Int): Int = (argb ushr 24) and 0xFF

    /** 색 고르는 칸에 칠하는 값. 다크 테마에서는 같은 색조를 밝힌 값을 쓴다. */
    fun swatchArgb(color: MemoColor, dark: Boolean = false): Int =
        (if (dark) color.darkRgb else color.rgb) or OPAQUE

    /** 색 고르는 칸 위에 올리는 표시(흰 점·체크)의 색 — 칸 색과 대비가 큰 쪽. */
    fun onSwatchArgb(color: MemoColor, dark: Boolean = false): Int =
        if (contrastRatio(0xFFFFFF, swatchArgb(color, dark)) >= contrastRatio(0x000000, swatchArgb(color, dark))) {
            OPAQUE or 0xFFFFFF
        } else {
            OPAQUE
        }

    /** 배지 바탕 — 대표 색을 바탕색에 옅게 섞은 파스텔. */
    fun containerArgb(color: MemoColor, dark: Boolean = false): Int =
        if (dark) {
            blend(color.darkRgb, DARK_SURFACE, DARK_TINT)
        } else {
            blend(color.rgb, LIGHT_SURFACE, LIGHT_TINT)
        }

    /**
     * 배지 글자 — 밝은 바탕에서는 [MemoColor.lightRgb], 어두운 바탕에서는 [MemoColor.darkRgb] 로 시작해
     * 바탕([containerArgb])과의 대비가 [MIN_CONTRAST] 이상이 되도록 필요하면 한 단계씩 민다.
     */
    fun badgeAccentArgb(color: MemoColor, dark: Boolean = false): Int {
        val bg = containerArgb(color, dark)
        val start = if (dark) color.darkRgb else color.lightRgb
        return ensureContrast(start, bg, towardWhite = dark)
    }

    // ------------------------------ v1.1.3: 메모 카드 바탕(Google Keep 스타일) ------------------------------
    /** 메모 목록 카드의 옅은 바탕 — 라이트: 대표 색을 흰 바탕에 16% 남긴다. */
    private const val CARD_LIGHT_TINT = 0.16f

    /** 다크: 대표 색을 어두운 바탕에 24% 남겨 색조만 은은하게 보이게 한다. */
    private const val CARD_DARK_TINT = 0.24f

    private const val CARD_LIGHT_TITLE = 0x1B1B1F
    private const val CARD_LIGHT_SUB = 0x55555F
    private const val CARD_DARK_TITLE = 0xF3F3F6
    private const val CARD_DARK_SUB = 0xB8B8C4

    /**
     * 메모 목록 카드의 바탕색 — 저장된 메모 색([MemoColor]) 24색을 Google Keep 처럼 파스텔 카드로 칠한다.
     * 라이트는 흰 바탕에 대표 색을 16%, 다크는 어두운 바탕에 24% 섞는다.
     */
    fun cardArgb(color: MemoColor, dark: Boolean = false): Int =
        if (dark) blend(color.rgb, DARK_SURFACE, CARD_DARK_TINT)
        else blend(color.rgb, LIGHT_SURFACE, CARD_LIGHT_TINT)

    /** 메모 카드 위 제목 글자 — 카드 바탕과 대비 4.5:1 이상을 보장한다. */
    fun cardTitleArgb(color: MemoColor, dark: Boolean = false): Int =
        ensureContrast(if (dark) CARD_DARK_TITLE else CARD_LIGHT_TITLE, cardArgb(color, dark) and 0xFFFFFF, towardWhite = dark)

    /** 메모 카드 위 요약·날짜·아이콘 보조 글자 — 카드 바탕과 대비 4.5:1 이상을 보장한다. */
    fun cardSubArgb(color: MemoColor, dark: Boolean = false): Int =
        ensureContrast(if (dark) CARD_DARK_SUB else CARD_LIGHT_SUB, cardArgb(color, dark) and 0xFFFFFF, towardWhite = dark)

    /**
     * [foreground] 를 [background] 위에서 최소 [MIN_CONTRAST] 가 되도록 밝히거나 어둡게 민다(배지 글자 보정용).
     * 돌려주는 색은 항상 불투명(알파 0xFF)이다.
     */
    fun readableOn(foreground: Int, background: Int): Int {
        val bg = background and 0xFFFFFF
        return ensureContrast(foreground and 0xFFFFFF, bg, towardWhite = isDark(bg))
    }

    /**
     * 임의의 바탕(위젯처럼 바탕색이 정해진 곳) 위에 놓는 분류 색 글자.
     * 바탕이 어두우면 색을 밝히고, 밝으면 어둡게 밀어 대비를 지킨다.
     */
    fun accentOn(color: MemoColor, backgroundArgb: Int): Int {
        val bgDark = isDark(backgroundArgb)
        val start = if (bgDark) color.darkRgb else color.rgb
        return ensureContrast(start, backgroundArgb and 0xFFFFFF, towardWhite = bgDark)
    }

    /** 두 색의 대비(WCAG 2.1, 1.0 ~ 21.0). */
    fun contrastRatio(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        val hi = maxOf(la, lb)
        val lo = minOf(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    /** 바탕이 어두운가 — 상대 휘도가 0.5 아래면 어두운 것으로 본다. */
    fun isDark(argb: Int): Boolean = luminance(argb) < 0.5

    /** [color] 위에 [alpha] 만큼 남기고 [base] 색과 섞는다(1.0 = color 그대로). */
    fun blend(color: Int, base: Int, alpha: Float): Int {
        val t = alpha.coerceIn(0f, 1f)
        val r = mixChannel(color shr 16 and 0xFF, base shr 16 and 0xFF, t)
        val g = mixChannel(color shr 8 and 0xFF, base shr 8 and 0xFF, t)
        val b = mixChannel(color and 0xFF, base and 0xFF, t)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * 흰색 쪽(어두운 바탕) 또는 검정 쪽(밝은 바탕)으로 조금씩 밀어 대비를 확보한다.
     * v1.1.4 — 돌려주는 색은 항상 불투명(0xFF)이다. v1.1.3 까지는 `and 0xFFFFFF` 가 알파까지 지워
     * 결과가 `0x00RRGGBB` 가 되었고, Compose `Color(Int)` 가 이를 완전 투명으로 그려
     * 다크 모드의 선택된 분류 칩(개인·업무)·분류 배지·메모 카드 글자가 보이지 않았다.
     */
    private fun ensureContrast(start: Int, background: Int, towardWhite: Boolean): Int {
        val bg = background and 0xFFFFFF
        var out = (start and 0xFFFFFF) or OPAQUE
        if (contrastRatio(out, bg) >= MIN_CONTRAST) return out
        val target = if (towardWhite) 0xFFFFFF else 0x000000
        for (step in 1..20) {
            out = blend(target, start, step / 20f) or OPAQUE
            if (contrastRatio(out, bg) >= MIN_CONTRAST) return out
        }
        return out
    }

    private fun mixChannel(color: Int, base: Int, t: Float): Int =
        (color * t + base * (1f - t)).toInt().coerceIn(0, 255)

    /** WCAG 상대 휘도 (0.0 ~ 1.0). */
    fun luminance(argb: Int): Double {
        val r = channelLuminance(argb shr 16 and 0xFF)
        val g = channelLuminance(argb shr 8 and 0xFF)
        val b = channelLuminance(argb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun channelLuminance(v: Int): Double {
        val c = v / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    // ------------------------------ v1.1.4: 분류 칩·기본 분류 색 ------------------------------

    /**
     * 분류 배지·선택된 분류 칩의 글자색 — 기본 `업무`·`개인` 은 테마의 primary/tertiary,
     * 맞춤 분류는 24색 이름표 색. 바탕([kindContainerArgb])과 대비 4.5:1 이상을 지키고 항상 불투명하다.
     */
    fun kindAccentArgb(def: MemoKindDef, dark: Boolean = false): Int {
        val theme = MemoThemePalette.of(dark)
        return when (def.id) {
            MemoKinds.WORK -> readableOn(theme.primary, theme.primaryContainer)
            MemoKinds.PERSONAL -> readableOn(theme.tertiary, theme.tertiaryContainer)
            else -> badgeAccentArgb(def.color, dark)
        }
    }

    /** 분류 배지·선택된 분류 칩의 바탕 — 기본 분류는 테마의 컨테이너 색, 맞춤 분류는 옅은 파스텔. */
    fun kindContainerArgb(def: MemoKindDef, dark: Boolean = false): Int {
        val theme = MemoThemePalette.of(dark)
        return when (def.id) {
            MemoKinds.WORK -> theme.primaryContainer or OPAQUE
            MemoKinds.PERSONAL -> theme.tertiaryContainer or OPAQUE
            else -> containerArgb(def.color, dark)
        }
    }

    /** 선택되지 않은 분류 칩의 글자색 — 테마의 onSurfaceVariant. */
    fun idleChipLabelArgb(dark: Boolean = false): Int = MemoThemePalette.of(dark).onSurfaceVariant or OPAQUE

    /** 분류 칩이 놓이는 바탕 — 테마의 surface(빠른 추가 카드). */
    fun chipSurfaceArgb(dark: Boolean = false): Int = MemoThemePalette.of(dark).surface or OPAQUE

    /** 테스트·문서용 — `#RRGGBB` 문자열로. */
    fun hex(argb: Int): String = String.format("#%02X%02X%02X", argb shr 16 and 0xFF, argb shr 8 and 0xFF, argb and 0xFF)

    /** 색 이름표의 대표 값이 서로 충분히 다른가(같은 색이 두 번 들어가지 않았는지 확인용). */
    fun distinctCount(): Int = MemoColor.palette.map { it.rgb }.distinct().size

    /**
     * 새 분류에 미리 골라 두는 색 — v1.0.10 처럼 **노랑에서 시작**해 24색을 차례로 돌려 쓴다.
     * (예전에는 파스텔 5색을 돌렸고 그 첫 색이 `yellow` 였다. 순서는 [MemoColor.palette] 를 따른다.)
     */
    fun defaultColorFor(customCount: Int): MemoColor {
        val palette = MemoColor.palette
        val start = palette.indexOf(MemoColor.YELLOW).coerceAtLeast(0)
        val index = ((start + customCount) % palette.size + palette.size) % palette.size
        return palette[index]
    }

    /** 색 두 개가 사실상 같은가(테스트·문서용). */
    fun close(a: Int, b: Int, tolerance: Int = 3): Boolean =
        abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)) <= tolerance &&
            abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) <= tolerance &&
            abs((a and 0xFF) - (b and 0xFF)) <= tolerance
}

/**
 * 분류 칩·배지 대비 검증에 쓰는 테마 색 (v1.1.4).
 *
 * `ui/theme/Theme.kt` 의 LightColors·DarkColors 가 **이 값**으로 만들어지므로 화면과 단위 테스트가
 * 같은 색을 본다(색을 바꾸면 한 곳만 고치면 된다).
 */
data class MemoThemeColors(
    val primary: Int,
    val primaryContainer: Int,
    val tertiary: Int,
    val tertiaryContainer: Int,
    val surface: Int,
    val surfaceVariant: Int,
    val onSurfaceVariant: Int,
    val outline: Int,
)

/** 라이트·다크 테마의 분류 색 값 — 모두 불투명 ARGB(`0xAARRGGBB`). */
object MemoThemePalette {
    val light = MemoThemeColors(
        primary = 0xFF4F46E5.toInt(),
        primaryContainer = 0xFFE0E7FF.toInt(),
        tertiary = 0xFF1B8A63.toInt(),
        tertiaryContainer = 0xFFDDF3E9.toInt(),
        surface = 0xFFFFFFFF.toInt(),
        surfaceVariant = 0xFFF3F3F8.toInt(),
        onSurfaceVariant = 0xFF6B6B78.toInt(),
        outline = 0xFF8E8E9A.toInt(),
    )
    val dark = MemoThemeColors(
        primary = 0xFFA5B4FC.toInt(),
        primaryContainer = 0xFF3730A3.toInt(),
        tertiary = 0xFF7FD6B4.toInt(),
        tertiaryContainer = 0xFF1B4B39.toInt(),
        surface = 0xFF1A1A20.toInt(),
        surfaceVariant = 0xFF24242B.toInt(),
        onSurfaceVariant = 0xFFA0A0AC.toInt(),
        outline = 0xFF8A8A96.toInt(),
    )
    fun of(dark: Boolean): MemoThemeColors = if (dark) this.dark else light
}
