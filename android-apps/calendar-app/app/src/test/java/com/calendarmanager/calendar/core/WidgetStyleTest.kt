package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 위젯 배경 ARGB·투명도·테마·글자색 계산 검증. */
class WidgetStyleTest {

    private fun alpha(color: Int): Int = (color ushr 24) and 0xFF

    private fun red(color: Int): Int = (color ushr 16) and 0xFF
    private fun green(color: Int): Int = (color ushr 8) and 0xFF
    private fun blue(color: Int): Int = color and 0xFF

    @Test
    fun `투명도는 배경 알파로 바뀐다`() {
        assertEquals(0, WidgetTransparency.CLEAR.alpha)
        assertEquals(128, WidgetTransparency.HALF.alpha)
        assertEquals(255, WidgetTransparency.OPAQUE.alpha)

        val clear = WidgetStyles.resolve(WidgetStyle(transparency = WidgetTransparency.CLEAR), systemDark = false)
        val half = WidgetStyles.resolve(WidgetStyle(transparency = WidgetTransparency.HALF), systemDark = false)
        val opaque = WidgetStyles.resolve(WidgetStyle(transparency = WidgetTransparency.OPAQUE), systemDark = false)
        assertEquals(0, alpha(clear.background))
        assertEquals(128, alpha(half.background))
        assertEquals(255, alpha(opaque.background))
        assertTrue(clear.transparent)
        assertFalse(half.transparent)
        // 알파만 다르고 색은 같다(라이트 배경 = 흰색)
        assertEquals(0xFFFFFF, half.background and 0xFFFFFF)
        assertEquals(0xFFFFFF, opaque.background and 0xFFFFFF)
    }

    @Test
    fun `테마 - 시스템은 기기 다크 모드를 따르고 라이트 다크는 강제한다`() {
        val system = WidgetStyle(theme = WidgetThemeChoice.SYSTEM)
        assertTrue(WidgetStyles.resolve(system, systemDark = true).dark)
        assertFalse(WidgetStyles.resolve(system, systemDark = false).dark)

        val light = WidgetStyle(theme = WidgetThemeChoice.LIGHT)
        val dark = WidgetStyle(theme = WidgetThemeChoice.DARK)
        assertFalse(WidgetStyles.resolve(light, systemDark = true).dark)
        assertTrue(WidgetStyles.resolve(dark, systemDark = false).dark)

        // 배경색도 테마를 따른다
        val lightBg = WidgetStyles.resolve(light, systemDark = true).background
        val darkBg = WidgetStyles.resolve(dark, systemDark = false).background
        assertEquals(0xFF, red(lightBg))
        assertEquals(0xFF, green(lightBg))
        assertEquals(0xFF, blue(lightBg))
        assertEquals(0x1C, red(darkBg))
        assertEquals(0x21, blue(darkBg))
    }

    @Test
    fun `글자색 자동은 테마에 맞춘다`() {
        val autoLight = WidgetStyles.resolve(WidgetStyle(theme = WidgetThemeChoice.LIGHT), systemDark = false)
        val autoDark = WidgetStyles.resolve(WidgetStyle(theme = WidgetThemeChoice.DARK), systemDark = true)
        // 라이트 배경에는 어두운 글자, 다크 배경에는 밝은 글자
        assertTrue(luminance(autoLight.text) < luminance(autoDark.text))
        assertEquals(0x1B, red(autoLight.title))
        assertEquals(0xF3, red(autoDark.title))
    }

    @Test
    fun `글자색 흰색 검정은 배경 테마와 상관없이 그 색으로`() {
        val white = WidgetStyles.resolve(
            WidgetStyle(theme = WidgetThemeChoice.LIGHT, textColor = WidgetTextColor.WHITE),
            systemDark = false,
        )
        assertEquals(0xFF, red(white.title))
        assertEquals(0xFF, green(white.title))
        assertEquals(0xFF, blue(white.title))
        assertTrue(luminance(white.text) > 240)

        val black = WidgetStyles.resolve(
            WidgetStyle(theme = WidgetThemeChoice.DARK, textColor = WidgetTextColor.BLACK),
            systemDark = true,
        )
        assertTrue(luminance(black.title) < 20)
        assertTrue(luminance(black.sub) < 120)
    }

    @Test
    fun `강조색은 앱 primary 인디고와 같다`() {
        // v1.2.17 — 위젯 강조색(#2E4BD8)을 앱 primary(#4F46E5)로 통일했다.
        val light = WidgetStyles.resolve(WidgetStyle(theme = WidgetThemeChoice.LIGHT), systemDark = true)
        assertEquals(0xFF4F46E5.toInt(), light.accent)
        assertEquals(0xFF4F46E5.toInt(), light.sat)
        assertEquals(0xFFE0E7FF.toInt(), light.todayBackground)
        val dark = WidgetStyles.resolve(WidgetStyle(theme = WidgetThemeChoice.DARK), systemDark = false)
        assertEquals(0xFFA5B4FC.toInt(), dark.accent)
        assertEquals(0xFFA5B4FC.toInt(), dark.sat)
        // 검정 글자 고정일 때도 강조색은 인디고 계열이다.
        val black = WidgetStyles.resolve(
            WidgetStyle(theme = WidgetThemeChoice.LIGHT, textColor = WidgetTextColor.BLACK),
            systemDark = false,
        )
        assertEquals(0xFF1F3AC0.toInt(), black.accent)
    }

    @Test
    fun `분류별 점 색은 팔레트에서 고른다`() {
        val palette = WidgetStyles.resolve(WidgetStyle(), systemDark = false)
        assertNotEquals(palette.work, palette.personal)
        assertNotEquals(palette.personal, palette.anniversary)
        // 라이트 기본값은 앱 색과 같다(불투명 ARGB)
        assertEquals(0xFF5A689A.toInt(), palette.work)
        assertEquals(0xFF487A68.toInt(), palette.personal)
        assertEquals(0xFF9A4A60.toInt(), palette.anniversary)
    }

    @Test
    fun `설정 문자열 왕복과 기본값`() {
        val style = WidgetStyle(
            transparency = WidgetTransparency.HALF,
            theme = WidgetThemeChoice.DARK,
            textColor = WidgetTextColor.WHITE,
            dateSize = WidgetFontSize.LARGE,
            titleSize = WidgetFontSize.XLARGE,
        )
        assertEquals(style, WidgetStyle.decode(style.encode()))
        assertEquals(WidgetStyle.DEFAULT, WidgetStyle.decode(null))
        assertEquals(WidgetStyle.DEFAULT, WidgetStyle.decode(""))
        // 모르는 값은 기본으로 떨어진다
        assertEquals(
            WidgetStyle(WidgetTransparency.OPAQUE, WidgetThemeChoice.SYSTEM, WidgetTextColor.AUTO),
            WidgetStyle.decode("이상|값|들"),
        )
    }

    @Test
    fun `예전에 저장한 세 칸 네 칸 설정도 그대로 읽는다`() {
        // v1.1.1 이전 — 투명도|테마|글자색 세 칸
        val legacy = WidgetStyle.decode("HALF|DARK|WHITE")
        assertEquals(WidgetTransparency.HALF, legacy.transparency)
        assertEquals(WidgetThemeChoice.DARK, legacy.theme)
        assertEquals(WidgetTextColor.WHITE, legacy.textColor)
        assertEquals(WidgetFontSize.NORMAL, legacy.dateSize)
        assertEquals(WidgetFontSize.NORMAL, legacy.titleSize)

        // v1.1.2 — 네 칸(글자 크기 하나)은 날짜·제목 두 축에 같이 쓴다
        val v112 = WidgetStyle.decode("OPAQUE|SYSTEM|AUTO|LARGE")
        assertEquals(WidgetFontSize.LARGE, v112.dateSize)
        assertEquals(WidgetFontSize.LARGE, v112.titleSize)

        // v1.1.3 — 다섯 칸(날짜|제목)
        assertEquals(5, WidgetStyle.DEFAULT.encode().split('|').size)
        val split = WidgetStyle.decode("OPAQUE|SYSTEM|AUTO|XLARGE|SMALL")
        assertEquals(WidgetFontSize.XLARGE, split.dateSize)
        assertEquals(WidgetFontSize.SMALL, split.titleSize)
        assertEquals(WidgetFontSize.NORMAL, WidgetStyle.decode("OPAQUE|SYSTEM|AUTO|없는값").dateSize)
    }

    @Test
    fun `글자 크기는 작게 보통 크게 아주 크게 순서로 커진다`() {
        assertEquals("작게", WidgetFontSize.SMALL.label)
        assertEquals("보통", WidgetFontSize.NORMAL.label)
        assertEquals("크게", WidgetFontSize.LARGE.label)
        assertEquals("아주 크게", WidgetFontSize.XLARGE.label)
        assertTrue(WidgetFontSize.SMALL.scale < WidgetFontSize.NORMAL.scale)
        assertTrue(WidgetFontSize.NORMAL.scale < WidgetFontSize.LARGE.scale)
        assertTrue(WidgetFontSize.LARGE.scale < WidgetFontSize.XLARGE.scale)

        val small = WidgetFontSizes.of(WidgetFontSize.SMALL)
        val normal = WidgetFontSizes.of(WidgetFontSize.NORMAL)
        val large = WidgetFontSizes.of(WidgetFontSize.LARGE)
        val xlarge = WidgetFontSizes.of(WidgetFontSize.XLARGE)

        // 역할별 sp — 작게 < 보통 < 크게 < 아주 크게
        val roles: List<List<Float>> = listOf(
            listOf(small.monthLabel, normal.monthLabel, large.monthLabel, xlarge.monthLabel),
            listOf(small.weekday, normal.weekday, large.weekday, xlarge.weekday),
            listOf(small.dayNumber, normal.dayNumber, large.dayNumber, xlarge.dayNumber),
            listOf(small.chip, normal.chip, large.chip, xlarge.chip),
            listOf(small.overflow, normal.overflow, large.overflow, xlarge.overflow),
            listOf(small.todayTitle, normal.todayTitle, large.todayTitle, xlarge.todayTitle),
            listOf(small.todayRowTitle, normal.todayRowTitle, large.todayRowTitle, xlarge.todayRowTitle),
            listOf(small.todayRowWhen, normal.todayRowWhen, large.todayRowWhen, xlarge.todayRowWhen),
            listOf(small.todayEmpty, normal.todayEmpty, large.todayEmpty, xlarge.todayEmpty),
        )
        for (values in roles) {
            assertEquals(values.sorted(), values)
            assertEquals(values.distinct().size, values.size)
        }

        // 0.5sp 단위로 떨어지는 값
        for (sp in listOf(normal.chip, large.chip, xlarge.dayNumber, large.todayRowTitle)) {
            assertEquals(0f, (sp * 2f) % 1f, 0.001f)
        }
    }

    @Test
    fun `네 단계 비율은 세 앱이 같은 0_85 1_0 1_15 1_3 이다`() {
        assertEquals(0.85f, WidgetFontSize.SMALL.scale, 0.001f)
        assertEquals(1.0f, WidgetFontSize.NORMAL.scale, 0.001f)
        assertEquals(1.15f, WidgetFontSize.LARGE.scale, 0.001f)
        assertEquals(1.3f, WidgetFontSize.XLARGE.scale, 0.001f)

        // `작게` = 보통 기준값 × 0.85 (0.5sp 단위)
        val small = WidgetFontSizes.of(WidgetFontSize.SMALL)
        assertEquals(14f, small.monthLabel)
        assertEquals(11f, small.weekday)
        assertEquals(10.5f, small.dayNumber)
        assertEquals(10f, small.chip)
        assertEquals(10f, small.overflow)
        assertEquals(13.5f, small.todayTitle)
        assertEquals(11f, small.todayCount)
        assertEquals(13f, small.todayRowTitle)
        assertEquals(11f, small.todayRowWhen)
    }

    @Test
    fun `보통은 목표한 sp 범위에 들어간다`() {
        val normal = WidgetFontSizes.of(WidgetFontSize.NORMAL)
        // 월간 달력 — 월 16~16.5 · 요일 12.5~13 · 날짜 12.5~13 · 칩·`+N` 12~12.5
        assertTrue(normal.monthLabel in 16f..16.5f)
        assertTrue(normal.weekday in 12.5f..13f)
        assertTrue(normal.dayNumber in 12.5f..13f)
        assertTrue(normal.chip in 12f..12.5f)
        assertTrue(normal.overflow in 12f..12.5f)
        // 오늘 일정 — 제목 16 · 줄 제목 14.5~15 · 시각·개수 12.5~13
        assertEquals(16f, normal.todayTitle)
        assertTrue(normal.todayRowTitle in 14.5f..15f)
        assertTrue(normal.todayRowWhen in 12.5f..13f)
        assertTrue(normal.todayCount in 12.5f..13f)
        assertTrue(normal.todayEmpty >= 13f)

        // sp 계산은 순수 함수 — 기준값 × 배율
        assertEquals(16.5f, WidgetFontSizes.sp(WidgetFontSizes.MONTH_LABEL_SP, WidgetFontSize.NORMAL))
        assertEquals(14f, WidgetFontSizes.sp(WidgetFontSizes.CHIP_SP, WidgetFontSize.LARGE))
        assertEquals(15.5f, WidgetFontSizes.sp(WidgetFontSizes.CHIP_SP, WidgetFontSize.XLARGE))
        assertEquals(10f, WidgetFontSizes.sp(WidgetFontSizes.CHIP_SP, WidgetFontSize.SMALL))
    }

    @Test
    fun `크게 아주 크게는 목표한 줄 제목 범위에 들어간다`() {
        assertEquals(17.5f, WidgetFontSizes.of(WidgetFontSize.LARGE).todayRowTitle)
        assertEquals(19.5f, WidgetFontSizes.of(WidgetFontSize.XLARGE).todayRowTitle)
        assertEquals(17.25f, WidgetFontSizes.TODAY_ROW_TITLE_SP * WidgetFontSize.LARGE.scale, 0.001f)
    }

    @Test
    fun `날짜 축과 제목 축은 서로 영향을 주지 않는다`() {
        val dateOnly = WidgetFontSizes.of(WidgetFontSize.XLARGE, WidgetFontSize.SMALL)
        val titleOnly = WidgetFontSizes.of(WidgetFontSize.SMALL, WidgetFontSize.XLARGE)
        val small = WidgetFontSizes.of(WidgetFontSize.SMALL)
        val xlarge = WidgetFontSizes.of(WidgetFontSize.XLARGE)

        // 날짜만 키우면 날짜·요일·월 이름만 커지고 칩·오늘 일정은 그대로
        assertEquals(xlarge.dayNumber, dateOnly.dayNumber)
        assertEquals(xlarge.weekday, dateOnly.weekday)
        assertEquals(small.chip, dateOnly.chip)
        assertEquals(small.todayRowTitle, dateOnly.todayRowTitle)

        // 제목만 키우면 칩·`+N`·오늘 일정만 커지고 날짜는 그대로
        assertEquals(xlarge.chip, titleOnly.chip)
        assertEquals(xlarge.todayRowTitle, titleOnly.todayRowTitle)
        assertEquals(small.dayNumber, titleOnly.dayNumber)
    }

    @Test
    fun `글자색 자동 - 테마 다크는 투명도와 상관없이 항상 흰색 계열이다`() {
        for (transparency in WidgetTransparency.entries) {
            val palette = WidgetStyles.resolve(
                WidgetStyle(transparency = transparency, theme = WidgetThemeChoice.DARK, textColor = WidgetTextColor.AUTO),
                systemDark = false,
            )
            assertTrue("$transparency 다크: 배경이 어두워야 한다", palette.dark)
            assertTrue("$transparency 다크: 제목이 흰색 계열(${palette.title})", luminance(palette.title) > 200)
            assertTrue("$transparency 다크: 본문이 흰색 계열(${palette.text})", luminance(palette.text) > 200)
            assertTrue("$transparency 다크: 보조글자(${palette.sub})", luminance(palette.sub) > 120)
        }
    }

    @Test
    fun `글자색 자동 - 시스템 테마는 다크 모드에서 흰색 계열이다`() {
        for (transparency in WidgetTransparency.entries) {
            val palette = WidgetStyles.resolve(
                WidgetStyle(transparency = transparency, theme = WidgetThemeChoice.SYSTEM, textColor = WidgetTextColor.AUTO),
                systemDark = true,
            )
            assertTrue("$transparency 시스템 다크", luminance(palette.title) > 200)
            assertTrue("$transparency 시스템 다크", luminance(palette.text) > 200)
        }
        // 밝은 모드 + 불투명이면 검정 계열
        val light = WidgetStyles.resolve(
            WidgetStyle(transparency = WidgetTransparency.OPAQUE, theme = WidgetThemeChoice.SYSTEM),
            systemDark = false,
        )
        assertTrue(luminance(light.title) < 60)
    }

    @Test
    fun `글자색 자동 - 투명 배경에서는 배경화면 밝기를 따른다`() {
        val transparent = WidgetStyle(
            transparency = WidgetTransparency.CLEAR,
            theme = WidgetThemeChoice.SYSTEM,
            textColor = WidgetTextColor.AUTO,
        )
        // 어두운 배경화면 + 밝은 모드 → 흰색 계열
        val onDarkWallpaper = WidgetStyles.resolve(transparent, systemDark = false, wallpaperDark = true)
        assertTrue(luminance(onDarkWallpaper.title) > 200)
        assertTrue(luminance(onDarkWallpaper.text) > 200)
        // 밝은 배경화면 + 밝은 모드 → 검정 계열
        val onLightWallpaper = WidgetStyles.resolve(transparent, systemDark = false, wallpaperDark = false)
        assertTrue(luminance(onLightWallpaper.title) < 60)
        // 배경화면을 모르면(null) 기기 다크 모드로 대체
        assertTrue(luminance(WidgetStyles.resolve(transparent, systemDark = true, wallpaperDark = null).title) > 200)
        assertTrue(luminance(WidgetStyles.resolve(transparent, systemDark = false, wallpaperDark = null).title) < 60)

        // 배경화면 밝기는 ‘완전 투명’에서만 본다 — 50% 는 기기 다크 모드를 따른다
        val half = WidgetStyle(transparency = WidgetTransparency.HALF, theme = WidgetThemeChoice.SYSTEM)
        assertTrue(luminance(WidgetStyles.resolve(half, systemDark = false, wallpaperDark = true).title) < 60)
        // 테마를 직접 고르면 배경화면보다 그 선택이 우선한다
        val forcedLight = WidgetStyle(
            transparency = WidgetTransparency.CLEAR,
            theme = WidgetThemeChoice.LIGHT,
            textColor = WidgetTextColor.AUTO,
        )
        assertTrue(luminance(WidgetStyles.resolve(forcedLight, systemDark = true, wallpaperDark = true).title) < 60)
    }

    @Test
    fun `어두운 배경 판단 - 테마와 투명도 우선순위`() {
        assertTrue(WidgetStyles.darkBackground(WidgetStyle(theme = WidgetThemeChoice.DARK), systemDark = false))
        assertFalse(WidgetStyles.darkBackground(WidgetStyle(theme = WidgetThemeChoice.LIGHT), systemDark = true))
        assertTrue(WidgetStyles.darkBackground(WidgetStyle(theme = WidgetThemeChoice.SYSTEM), systemDark = true))
        assertFalse(WidgetStyles.darkBackground(WidgetStyle(theme = WidgetThemeChoice.SYSTEM), systemDark = false))
        assertTrue(
            WidgetStyles.darkBackground(
                WidgetStyle(transparency = WidgetTransparency.CLEAR, theme = WidgetThemeChoice.SYSTEM),
                systemDark = false,
                wallpaperDark = true,
            ),
        )
    }

    private fun luminance(color: Int): Int = (red(color) * 299 + green(color) * 587 + blue(color) * 114) / 1000
}
