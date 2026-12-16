package com.ledgermanager.ledger.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 위젯 스타일 색 계산 — 설정에서 고른 값이 위젯·미리보기에서 같은 색이 되는지 확인한다.
 * 안드로이드 없이 도는 순수 코틀린 테스트다.
 */
class WidgetStyleTest {

    private fun alpha(argb: Int) = (argb ushr 24) and 0xFF
    private fun rgb(argb: Int) = argb and 0xFFFFFF

    /* ---------------- 투명도 → 알파 ---------------- */

    @Test
    fun transparencyAlpha() {
        assertEquals(0, WidgetTransparency.TRANSPARENT.alpha)
        assertEquals(128, WidgetTransparency.SEMI.alpha)
        assertEquals(255, WidgetTransparency.OPAQUE.alpha)
    }

    @Test
    fun transparencyLabels() {
        assertEquals("투명 (0%)", WidgetTransparency.TRANSPARENT.optionLabel)
        assertEquals("반투명 (50%)", WidgetTransparency.SEMI.optionLabel)
        assertEquals("불투명 (100%)", WidgetTransparency.OPAQUE.optionLabel)
    }

    @Test
    fun transparencyParsing() {
        assertEquals(WidgetTransparency.TRANSPARENT, WidgetTransparency.of("transparent"))
        assertEquals(WidgetTransparency.SEMI, WidgetTransparency.of("semi"))
        assertEquals(WidgetTransparency.OPAQUE, WidgetTransparency.of("opaque"))
        // 고르지 않았거나 모르는 값 → 불투명
        assertEquals(WidgetTransparency.OPAQUE, WidgetTransparency.of(null))
        assertEquals(WidgetTransparency.OPAQUE, WidgetTransparency.of(""))
        assertEquals(WidgetTransparency.OPAQUE, WidgetTransparency.of("bogus"))
    }

    @Test
    fun themeParsing() {
        assertEquals(WidgetTheme.SYSTEM, WidgetTheme.of("system"))
        assertEquals(WidgetTheme.LIGHT, WidgetTheme.of("light"))
        assertEquals(WidgetTheme.DARK, WidgetTheme.of("dark"))
        assertEquals(WidgetTheme.SYSTEM, WidgetTheme.of(null))
        assertEquals(WidgetTheme.SYSTEM, WidgetTheme.of("??"))
    }

    @Test
    fun textColorParsing() {
        assertEquals(WidgetTextColor.AUTO, WidgetTextColor.of("auto"))
        assertEquals(WidgetTextColor.WHITE, WidgetTextColor.of("white"))
        assertEquals(WidgetTextColor.BLACK, WidgetTextColor.of("black"))
        assertEquals(WidgetTextColor.AUTO, WidgetTextColor.of(null))
        assertEquals(WidgetTextColor.AUTO, WidgetTextColor.of("navy"))
    }

    @Test
    fun styleOfDefaults() {
        val s = WidgetStyle.of(null, null, null)
        assertEquals(WidgetStyle.DEFAULT, s)
        assertEquals(WidgetTransparency.OPAQUE, s.transparency)
        assertEquals(WidgetTheme.SYSTEM, s.theme)
        assertEquals(WidgetTextColor.AUTO, s.textColor)
    }

    /* ---------------- 배경 ---------------- */

    @Test
    fun opaqueBackgroundUsesThemeColor() {
        val light = WidgetStyle(transparency = WidgetTransparency.OPAQUE, theme = WidgetTheme.LIGHT)
        assertEquals(0xFFFFFF, rgb(light.backgroundArgb(systemDark = true, wallpaperDark = true)))
        assertEquals(255, alpha(light.backgroundArgb(systemDark = true)))

        val dark = WidgetStyle(transparency = WidgetTransparency.OPAQUE, theme = WidgetTheme.DARK)
        assertEquals(0x1C1C21, rgb(dark.backgroundArgb(systemDark = false)))
        assertEquals(255, alpha(dark.backgroundArgb(systemDark = false)))
    }

    @Test
    fun semiBackgroundKeepsHalfAlpha() {
        val s = WidgetStyle(transparency = WidgetTransparency.SEMI, theme = WidgetTheme.LIGHT)
        val bg = s.backgroundArgb(systemDark = false)
        assertEquals(128, alpha(bg))
        assertEquals(0xFFFFFF, rgb(bg))
    }

    @Test
    fun systemThemeFollowsNightMode() {
        val s = WidgetStyle(transparency = WidgetTransparency.OPAQUE, theme = WidgetTheme.SYSTEM)
        assertEquals(0xFFFFFF, rgb(s.backgroundArgb(systemDark = false)))
        assertEquals(0x1C1C21, rgb(s.backgroundArgb(systemDark = true)))
    }

    @Test
    fun transparentBackgroundIgnoresColor() {
        // 0% 는 바탕을 완전히 비운다 — 그림 자체를 쓰지 않지만 계산값은 알파 0.
        val s = WidgetStyle(transparency = WidgetTransparency.TRANSPARENT, theme = WidgetTheme.LIGHT)
        assertEquals(0, alpha(s.backgroundArgb(systemDark = false)))
    }

    /* ---------------- 자동 글자색 ---------------- */

    @Test
    fun darkThemeAlwaysDrawsLightText() {
        val s = WidgetStyle(transparency = WidgetTransparency.TRANSPARENT, theme = WidgetTheme.DARK)
        // 배경화면이 밝아도(라이트) 다크 테마를 고른 사용자의 선택을 지킨다.
        assertEquals(0xF3F3F6, rgb(s.textArgb(systemDark = false, wallpaperDark = false)))
    }

    @Test
    fun systemThemeDarkModeDrawsLightText() {
        val s = WidgetStyle(transparency = WidgetTransparency.OPAQUE, theme = WidgetTheme.SYSTEM)
        assertEquals(0xF3F3F6, rgb(s.textArgb(systemDark = true)))
        assertEquals(0x1B1B1F, rgb(s.textArgb(systemDark = false)))
    }

    @Test
    fun transparentSystemLightUsesWallpaper() {
        // 라이트 모드 + 0% + 자동 — 배경화면이 어두우면 흰 글자, 밝으면 검정 글자.
        val s = WidgetStyle(transparency = WidgetTransparency.TRANSPARENT, theme = WidgetTheme.SYSTEM)
        assertEquals(0xF3F3F6, rgb(s.textArgb(systemDark = false, wallpaperDark = true)))
        assertEquals(0x1B1B1F, rgb(s.textArgb(systemDark = false, wallpaperDark = false)))
        // 배경화면을 모르면(null) 다크모드 여부로 폴백 → 라이트면 검정.
        assertEquals(0x1B1B1F, rgb(s.textArgb(systemDark = false, wallpaperDark = null)))
    }

    @Test
    fun lightThemeIgnoresDarkWallpaper() {
        val s = WidgetStyle(transparency = WidgetTransparency.TRANSPARENT, theme = WidgetTheme.LIGHT)
        assertEquals(0x1B1B1F, rgb(s.textArgb(systemDark = false, wallpaperDark = true)))
    }

    @Test
    fun explicitTextColorsWin() {
        val white = WidgetStyle(theme = WidgetTheme.LIGHT, textColor = WidgetTextColor.WHITE)
        assertEquals(0xFFFFFF, rgb(white.textArgb(systemDark = false)))
        val black = WidgetStyle(theme = WidgetTheme.DARK, textColor = WidgetTextColor.BLACK)
        assertEquals(0x000000, rgb(black.textArgb(systemDark = true)))
        assertEquals(255, alpha(black.textArgb(systemDark = true)))
    }

    @Test
    fun plusAndLabelShareTheSameColor() {
        val s = WidgetStyle(theme = WidgetTheme.SYSTEM)
        assertEquals(s.textArgb(systemDark = true), s.plusArgb(systemDark = true))
        assertEquals(s.textArgb(systemDark = false), s.plusArgb(systemDark = false))
    }

    /* ---------------- 배경화면을 읽을 때 ---------------- */

    @Test
    fun needsWallpaperOnlyForTransparentSystemLightAuto() {
        val only = WidgetStyle(transparency = WidgetTransparency.TRANSPARENT, theme = WidgetTheme.SYSTEM)
        assertTrue(only.needsWallpaperContrast(systemDark = false))
        assertFalse(only.needsWallpaperContrast(systemDark = true))

        assertFalse(only.copy(transparency = WidgetTransparency.SEMI).needsWallpaperContrast(false))
        assertFalse(only.copy(theme = WidgetTheme.LIGHT).needsWallpaperContrast(false))
        assertFalse(only.copy(theme = WidgetTheme.DARK).needsWallpaperContrast(false))
        assertFalse(only.copy(textColor = WidgetTextColor.WHITE).needsWallpaperContrast(false))
    }

    @Test
    fun backgroundIsDarkForTransparentUsesWallpaper() {
        val s = WidgetStyle(transparency = WidgetTransparency.TRANSPARENT, theme = WidgetTheme.SYSTEM)
        assertTrue(s.backgroundIsDark(systemDark = false, wallpaperDark = true))
        assertFalse(s.backgroundIsDark(systemDark = false, wallpaperDark = false))
        assertFalse(s.backgroundIsDark(systemDark = false, wallpaperDark = null))
        // 불투명할 때는 바탕이 보이므로 배경화면을 보지 않는다.
        assertFalse(s.copy(transparency = WidgetTransparency.OPAQUE).backgroundIsDark(false, wallpaperDark = true))
    }

    /* ---------------- 테두리 ---------------- */

    @Test
    fun transparentHasNoStroke() {
        val s = WidgetStyle(transparency = WidgetTransparency.TRANSPARENT)
        assertEquals(0, alpha(s.strokeArgb(systemDark = false)))
        assertEquals(0, s.strokeArgb(systemDark = false))
    }

    @Test
    fun visibleBackgroundKeepsSubtleStroke() {
        val light = WidgetStyle(transparency = WidgetTransparency.OPAQUE, theme = WidgetTheme.LIGHT)
        assertEquals(0x1F, alpha(light.strokeArgb(systemDark = true)))

        val dark = WidgetStyle(transparency = WidgetTransparency.SEMI, theme = WidgetTheme.DARK)
        assertEquals(0x33, alpha(dark.strokeArgb(systemDark = false)))
        assertEquals(0xFFFFFF, rgb(dark.strokeArgb(systemDark = false)))
    }

    @Test
    fun textSizeMatchesLayout() {
        // 레이아웃(widget_quick_entry.xml)의 sp 와 같은 값 — 위젯과 미리보기가 같은 크기로 그려진다.
        assertEquals(26f, WidgetTextSize.PLUS_SP, 0.001f)
        assertEquals(11f, WidgetTextSize.LABEL_SP, 0.001f)
    }
}
