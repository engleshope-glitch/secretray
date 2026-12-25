package com.couplediary.ddaywidget.widget

import android.app.WallpaperColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 위젯 모양 설정 — 투명도·글자 크기·테마·글자색, 그리고 그에 따른 배경·글자색. */
class WidgetStyleTest {

    @Test
    fun `기본값은 불투명 라이트 시스템 자동이다`() {
        val style = WidgetStyle.DEFAULT
        assertEquals(WidgetTransparency.SOLID, style.transparency)
        assertEquals(WidgetFontStep.NORMAL, style.font)
        assertEquals(WidgetTheme.SYSTEM, style.theme)
        assertEquals(WidgetTextColor.AUTO, style.textColor)
    }

    @Test
    fun `저장 JSON 을 그대로 읽는다`() {
        val style = WidgetStyle.parse("""{"transparency":50,"font":"xlarge","theme":"dark","textColor":"white"}""")
        assertEquals(WidgetTransparency.HALF, style.transparency)
        assertEquals(WidgetFontStep.XLARGE, style.font)
        assertEquals(WidgetTheme.DARK, style.theme)
        assertEquals(WidgetTextColor.WHITE, style.textColor)
        assertEquals(style, WidgetStyle.parse(style.toJson()))
    }

    @Test
    fun `모르는 값은 기본값으로 되돌린다`() {
        val style = WidgetStyle.parse("""{"transparency":33,"font":"huge","theme":"neon","textColor":"rainbow"}""")
        assertEquals(WidgetTransparency.HALF, style.transparency)
        assertEquals(WidgetFontStep.NORMAL, style.font)
        assertEquals(WidgetTheme.SYSTEM, style.theme)
        assertEquals(WidgetTextColor.AUTO, style.textColor)
        assertEquals(WidgetStyle.DEFAULT, WidgetStyle.parse(null))
        assertEquals(WidgetStyle.DEFAULT, WidgetStyle.parse("망가진 값"))
    }

    @Test
    fun `투명도 표시는 숫자와 말을 같이 준다`() {
        // 0% 가 "투명도 0"인지 "완전 투명"인지 헷갈리지 않게(v1.1.5).
        assertEquals(listOf("0%", "50%", "100%"), WidgetTransparency.entries.map { it.label })
        assertEquals(listOf("완전 투명", "반투명", "불투명"), WidgetTransparency.entries.map { it.caption })
        assertEquals(WidgetTransparency.CLEAR, WidgetTransparency.of(0))
        assertEquals(WidgetTransparency.HALF, WidgetTransparency.of(50))
        assertEquals(WidgetTransparency.SOLID, WidgetTransparency.of(100))
    }

    @Test
    fun `글자 크기 네 단계는 다른 앱과 같은 배율이다`() {
        assertEquals(listOf(0.85f, 1.0f, 1.15f, 1.3f), WidgetFontStep.entries.map { it.scale })
        assertEquals(listOf("작게", "보통", "크게", "아주 크게"), WidgetFontStep.entries.map { it.label })
    }

    @Test
    fun `투명도에 맞는 배경을 고른다`() {
        val light = WidgetColors.resolve(WidgetStyle.DEFAULT, systemDark = false)
        val dark = WidgetColors.resolve(WidgetStyle.DEFAULT, systemDark = true)
        assertEquals(WidgetBackgroundKind.LIGHT_SOLID, light.background(WidgetStyle.DEFAULT))
        assertEquals(WidgetBackgroundKind.DARK_SOLID, dark.background(WidgetStyle.DEFAULT))
        assertEquals(
            WidgetBackgroundKind.LIGHT_HALF,
            light.background(WidgetStyle.DEFAULT.copy(transparency = WidgetTransparency.HALF)),
        )
        assertEquals(
            WidgetBackgroundKind.DARK_HALF,
            dark.background(WidgetStyle.DEFAULT.copy(transparency = WidgetTransparency.HALF)),
        )
        assertEquals(
            WidgetBackgroundKind.CLEAR,
            light.background(WidgetStyle.DEFAULT.copy(transparency = WidgetTransparency.CLEAR)),
        )
    }

    @Test
    fun `테마가 라이트나 다크면 기기 설정을 따르지 않는다`() {
        val lightTheme = WidgetStyle.DEFAULT.copy(theme = WidgetTheme.LIGHT)
        assertFalse(WidgetColors.resolve(lightTheme, systemDark = true).dark)
        val darkTheme = WidgetStyle.DEFAULT.copy(theme = WidgetTheme.DARK)
        assertTrue(WidgetColors.resolve(darkTheme, systemDark = false).dark)
    }

    @Test
    fun `배경이 완전히 투명하면 테마가 시스템일 때 배경화면 밝기를 본다`() {
        val clear = WidgetStyle.DEFAULT.copy(transparency = WidgetTransparency.CLEAR)
        // 배경화면이 어두우면 흰 글자(어두운 팔레트), 밝으면 짙은 글자.
        assertTrue(WidgetColors.resolve(clear, systemDark = false, wallpaperDark = true).dark)
        assertFalse(WidgetColors.resolve(clear, systemDark = true, wallpaperDark = false).dark)
        // 배경화면을 못 읽으면 기기 다크 모드.
        assertTrue(WidgetColors.resolve(clear, systemDark = true, wallpaperDark = null).dark)
        assertFalse(WidgetColors.resolve(clear, systemDark = false, wallpaperDark = null).dark)
    }

    @Test
    fun `투명 배경에서도 고른 테마가 배경화면 판정보다 앞선다`() {
        // v1.1.6 — 실기기: `0% 완전 투명 · 다크 · 자동` 인데 배경화면을 밝다고 잘못 읽어
        // 월간 달력 위젯 글자가 어두운 회색으로 뒤집혔다(v1.1.4 는 흰색). 테마를 골랐으면 그 테마를 따른다.
        val darkClear = WidgetStyle.DEFAULT.copy(transparency = WidgetTransparency.CLEAR, theme = WidgetTheme.DARK)
        assertTrue(WidgetColors.resolve(darkClear, systemDark = false, wallpaperDark = false).dark)
        assertTrue(WidgetColors.resolve(darkClear, systemDark = true, wallpaperDark = null).dark)
        val lightClear = WidgetStyle.DEFAULT.copy(transparency = WidgetTransparency.CLEAR, theme = WidgetTheme.LIGHT)
        assertFalse(WidgetColors.resolve(lightClear, systemDark = false, wallpaperDark = true).dark)
    }

    @Test
    fun `실기기 달력 위젯 조합이면 헤더 요일 날짜가 흰색이다`() {
        // 실기기 조합 그대로: 0% 완전 투명 · 테마 시스템 · 글자색 자동,
        // 폰은 **라이트 모드** 인데 배경화면은 별이 총총한 밤하늘이다. uiMode 가 아니라
        // 배경화면 판정(true)이 기준이 돼야 흰 글자가 나온다.
        val style = WidgetStyle.DEFAULT.copy(
            transparency = WidgetTransparency.CLEAR,
            theme = WidgetTheme.SYSTEM,
            textColor = WidgetTextColor.AUTO,
        )
        val p = WidgetColors.resolve(style, systemDark = false, wallpaperDark = true)
        assertEquals(WidgetBackgroundKind.CLEAR, p.background(style))
        assertEquals(0xFFF6ECF2.toInt(), p.title) // `‹ 2026년 12월 ›` · `[오늘 7]` · `＋`
        assertEquals(0xFFF6ECF2.toInt(), p.text)  // 평일 날짜
        assertEquals(0xFFD6C5CE.toInt(), p.sub)   // 평일 요일 · `↻`
        // 일요일·토요일도 어두운 배경에서 읽히는 밝은 색이어야 한다.
        assertTrue(WidgetEnv.relativeLuminance(p.sun) > 0.3f)
        assertTrue(WidgetEnv.relativeLuminance(p.sat) > 0.3f)
        // v1.1.6 증상: 배경화면을 못 읽어 라이트 모드로 떨어지면 이번 달 날짜가 `#4C3C43` 로 묻혔다.
        assertEquals(0xFF4C3C43.toInt(), WidgetColors.resolve(style, systemDark = false, wallpaperDark = false).text)
    }

    @Test
    fun `글자색을 직접 고르면 카드 톤도 그 색에 맞춘다`() {
        // 흰 글자를 골랐는데 밝은 카드가 깔리면 글자가 사라진다 — 톤을 어둡게 잡는다.
        val white = WidgetStyle.DEFAULT.copy(theme = WidgetTheme.LIGHT, textColor = WidgetTextColor.WHITE)
        assertEquals(WidgetBackgroundKind.DARK_SOLID, WidgetColors.resolve(white, systemDark = false).background(white))
        val black = WidgetStyle.DEFAULT.copy(theme = WidgetTheme.DARK, textColor = WidgetTextColor.BLACK)
        assertEquals(WidgetBackgroundKind.LIGHT_SOLID, WidgetColors.resolve(black, systemDark = true).background(black))
    }

    @Test
    fun `배경화면 판정은 힌트가 없으면 어두운 배경으로 본다`() {
        // v1.1.4 가 그랬고 실기기(밤하늘 배경화면 + 라이트 모드 폰)에서 흰 글자가 나왔다.
        // v1.1.6 은 대표색 하나의 밝기(상대 밝기 0.25/0.45 문턱)를 힌트보다 먼저 봐서 '밝다'로 뒤집혔다.
        assertTrue(WidgetEnv.decideDark(0.45f, 0))
        assertTrue(WidgetEnv.decideDark(0.30f, 0))
        // 확실히 밝은 배경(≥0.72)은 힌트가 없어도 짙은 글자.
        assertFalse(WidgetEnv.decideDark(0.80f, 0))
        // 확실히 어두운 배경(≤0.22)은 힌트가 '짙은 글자 지지'여도 흰 글자.
        assertTrue(WidgetEnv.decideDark(0.15f, WallpaperColors.HINT_SUPPORTS_DARK_TEXT))
    }

    @Test
    fun `색 힌트가 있으면 그 힌트를 따른다`() {
        val mid = 0.45f
        assertTrue(WidgetEnv.decideDark(mid, WallpaperColors.HINT_SUPPORTS_DARK_THEME))
        assertFalse(WidgetEnv.decideDark(mid, WallpaperColors.HINT_SUPPORTS_DARK_TEXT))
        // 둘 다 있으면 밝기를 한 번 더 본다.
        val both = WallpaperColors.HINT_SUPPORTS_DARK_TEXT or WallpaperColors.HINT_SUPPORTS_DARK_THEME
        assertFalse(WidgetEnv.decideDark(0.50f, both))
        assertTrue(WidgetEnv.decideDark(0.35f, both))
    }

    @Test
    fun `대표색 세 개는 넓은 면적(primary)에 무게를 준다`() {
        // 대표색은 양자화된 색이라 밝은 점(별·하이라이트)이 섞일 수 있다 — 셋의 가중 평균으로 완화한다.
        val mixed = WidgetEnv.weightedBrightness(0xFF141A22.toInt(), 0xFF202A38.toInt(), 0xFF6E7F92.toInt())
        assertTrue("가중 평균: $mixed", mixed < 0.35f)
        // 밤하늘 + 힌트 없음 → 흰 글자.
        assertTrue(WidgetEnv.wallpaperIsDark(0xFF141A22.toInt(), 0xFF202A38.toInt(), 0xFF6E7F92.toInt(), 0))
        // 밝은 배경화면 → 짙은 글자.
        assertFalse(WidgetEnv.wallpaperIsDark(0xFFF3EDE6.toInt(), 0xFFE8DFD4.toInt(), null, 0))
        // perceived brightness 는 중간 회색이 0.5 — 눈금이 사람 보는 밝기와 같다.
        assertEquals(0.5f, WidgetEnv.perceivedBrightness(0xFF808080.toInt()), 0.01f)
        // 상대 밝기(대비 계산용)는 검정 0, 흰색 1.
        assertTrue(WidgetEnv.relativeLuminance(0xFF000000.toInt()) < 0.01f)
        assertTrue(WidgetEnv.relativeLuminance(0xFFFFFFFF.toInt()) > 0.99f)
    }

    @Test
    fun `분류 탭 칩은 다크에서 어두운 반투명이다`() {
        // v1.1.6 까지: `chipBg`(다크 35% 흰색)를 setColorFilter 로 얹어 **불투명 흰 알약**이 됐다.
        assertEquals(0xFFFFFFFF.toInt(), WidgetColors.tabChipTone(dark = false))
        assertTrue(WidgetColors.tabChipAlpha(dark = false) in 0x80..0xA0)   // 옅은 흰색(≈55%)
        val tone = WidgetColors.tabChipTone(dark = true)
        assertTrue("다크 칩 톤은 어두운 색: ${Integer.toHexString(tone)}", WidgetEnv.perceivedBrightness(tone) < 0.30f)
        val alpha = WidgetColors.tabChipAlpha(dark = true)
        assertTrue("다크 칩은 반투명: $alpha", alpha in 0x60..0x90)
    }

    @Test
    fun `글자색 흰색과 검정은 테마와 상관없이 적용된다`() {
        val white = WidgetColors.resolve(WidgetStyle.DEFAULT.copy(textColor = WidgetTextColor.WHITE), systemDark = false)
        assertEquals(0xFFFFFFFF.toInt(), white.title)
        assertEquals(0xFFFFFFFF.toInt(), white.text)
        val black = WidgetColors.resolve(WidgetStyle.DEFAULT.copy(textColor = WidgetTextColor.BLACK), systemDark = true)
        assertEquals(0xFF2A2226.toInt(), black.title)
    }

    @Test
    fun `분류 색은 어두운 배경에서 조금 밝아진다`() {
        val light = WidgetColors.categoryColor("#f4a3b6", dark = false)
        val dark = WidgetColors.categoryColor("#f4a3b6", dark = true)
        assertEquals(0xFFF4A3B6.toInt(), light)
        assertTrue(((dark shr 16) and 0xFF) > ((light shr 16) and 0xFF))
        // 잘못된 표기는 기본 장미색.
        assertEquals(0xFFF4A3B6.toInt(), WidgetColors.categoryColor("무지개", dark = false))
        assertEquals(0xFFF4A3B6.toInt(), WidgetColors.categoryColor("", dark = false))
    }

    @Test
    fun `24색 ID 는 웹앱과 같은 대표색과 다크 톤으로 칠한다`() {
        // v1.1.10 — 웹앱 v1.1.7 이 저장값을 ID(`blue`~`gray`)로 바꿨다.
        // 예전에는 hex 만 읽어서 ID 가 전부 기본 장미색으로 떨어졌다.
        assertEquals(24, CategoryPalette.entries.size)
        assertEquals(24, CategoryPalette.entries.map { it.id }.toSet().size)
        assertEquals(24, CategoryPalette.entries.map { it.light }.toSet().size)
        assertEquals(
            listOf(
                "blue", "green", "rose", "violet", "amber", "teal",
                "red", "coral", "orange", "yellow", "lime", "mint",
                "forest", "aqua", "sky", "indigo", "navy", "purple",
                "plum", "magenta", "pink", "brown", "slate", "gray",
            ),
            CategoryPalette.ids,
        )
        // 대표색 몇 개는 웹앱 `CAT_PALETTE` 값 그대로.
        assertEquals(0xFF5A689A.toInt(), WidgetColors.categoryColor("blue", dark = false))
        assertEquals(0xFFB5BDD9.toInt(), WidgetColors.categoryColor("blue", dark = true))
        assertEquals(0xFF9A4A60.toInt(), WidgetColors.categoryColor("rose", dark = false))
        assertEquals(0xFFDEAFBC.toInt(), WidgetColors.categoryColor("rose", dark = true))
        assertEquals(0xFF70747B.toInt(), WidgetColors.categoryColor("gray", dark = false))
        // 대소문자·앞뒤 공백이 섞여도 같은 색.
        assertEquals(0xFF2C6C78.toInt(), WidgetColors.categoryColor("  Teal ", dark = false))
        // 기본 분류 5색(데이트 rose · 아이들 amber · 여행 teal · 기념일 violet · 기타 slate)도 ID 그대로 칠해진다.
        for (id in listOf("rose", "amber", "teal", "violet", "slate")) {
            assertTrue("$id 는 24색 ID", CategoryPalette.isId(id))
            assertTrue("$id 가 기본 장미색으로 떨어지면 안 된다", WidgetColors.categoryColor(id, dark = false) != WidgetColors.DEFAULT_CATEGORY)
        }
    }

    @Test
    fun `색 섞기와 칩 배경`() {
        assertEquals(0xFFFFFFFF.toInt(), WidgetColors.mix(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0f))
        assertEquals(0xFF000000.toInt(), WidgetColors.mix(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 1f))
        val fill = WidgetColors.chipFill(0xFFF4A3B6.toInt(), dark = false)
        // 라이트 칩은 아주 옅어야 글자가 읽힌다.
        assertTrue(((fill shr 16) and 0xFF) > 0xE0)
    }

    @Test
    fun `막대 위 글자색은 밝기에 따라 뒤집힌다`() {
        // 밝은 파스텔 위에는 짙은 글자, 어두운 색 위에는 흰 글자.
        assertEquals(WidgetColors.textOn(0xFFF4A3B6.toInt()), 0xFF3A2E34.toInt())
        assertEquals(WidgetColors.textOn(0xFF2B2B2B.toInt()), 0xFFFFFFFF.toInt())
    }
}
