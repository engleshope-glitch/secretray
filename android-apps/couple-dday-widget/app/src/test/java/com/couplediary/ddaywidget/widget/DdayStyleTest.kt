package com.couplediary.ddaywidget.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** D-day 위젯 모양 — 기본값·저장/읽기·파스텔 바탕·강조색. */
class DdayStyleTest {

    @Test
    fun `기본값은 파스텔 켜짐 핀 우선 자동이다`() {
        val style = DdayStyle.DEFAULT
        assertEquals(WidgetTransparency.SOLID, style.transparency)
        assertEquals(WidgetFontStep.NORMAL, style.font)
        assertEquals(WidgetTheme.SYSTEM, style.theme)
        assertEquals(WidgetTextColor.AUTO, style.textColor)
        assertTrue(style.pastel)
        assertEquals("", style.pick)
    }

    @Test
    fun `저장 JSON 을 그대로 읽는다`() {
        val style = DdayStyle(
            transparency = WidgetTransparency.HALF,
            font = WidgetFontStep.LARGE,
            theme = WidgetTheme.DARK,
            textColor = WidgetTextColor.WHITE,
            pastel = false,
            pick = "dd-2",
        )
        assertEquals(style, DdayStyle.parse(style.toJson()))
    }

    @Test
    fun `모르는 값과 빈 값은 기본값으로 되돌린다`() {
        assertEquals(DdayStyle.DEFAULT, DdayStyle.parse(null))
        assertEquals(DdayStyle.DEFAULT, DdayStyle.parse("망가진 값"))
        assertEquals(DdayStyle.DEFAULT, DdayStyle.parse("[]"))
        val weird = DdayStyle.parse("""{"transparency":33,"font":"huge","theme":"neon","textColor":"rainbow","pastel":"??"}""")
        assertEquals(WidgetTransparency.HALF, weird.transparency)
        assertEquals(WidgetFontStep.NORMAL, weird.font)
        assertEquals(WidgetTheme.SYSTEM, weird.theme)
        assertEquals(WidgetTextColor.AUTO, weird.textColor)
        assertTrue(weird.pastel)
    }

    @Test
    fun `파스텔은 참거짓 표기를 모두 읽는다`() {
        assertFalse(DdayStyle.parse("""{"pastel":false}""").pastel)
        assertFalse(DdayStyle.parse("""{"pastel":"false"}""").pastel)
        assertFalse(DdayStyle.parse("""{"pastel":0}""").pastel)
        assertTrue(DdayStyle.parse("""{"pastel":true}""").pastel)
        assertTrue(DdayStyle.parse("""{"pastel":"true"}""").pastel)
        assertTrue(DdayStyle.parse("""{"pastel":1}""").pastel)
        // 값이 아예 없으면 기본(파스텔).
        assertTrue(DdayStyle.parse("""{"transparency":100}""").pastel)
    }

    @Test
    fun `표시할 D-day 는 40자까지만 남긴다`() {
        val long = "d".repeat(80)
        assertEquals(40, DdayStyle.parse("""{"pick":"$long"}""").pick.length)
        assertEquals("dd-1", DdayStyle.parse("""{"pick":"  dd-1  "}""").pick)
    }

    @Test
    fun `파스텔이면 파스텔 바탕, 끄면 월간 위젯과 같은 바탕을 고른다`() {
        val pastel = DdayStyle.DEFAULT
        assertEquals(DdayBackgroundKind.PASTEL_LIGHT_SOLID, DdayColors.backgroundOf(pastel, dark = false))
        assertEquals(DdayBackgroundKind.PASTEL_DARK_SOLID, DdayColors.backgroundOf(pastel, dark = true))
        assertEquals(
            DdayBackgroundKind.PASTEL_LIGHT_HALF,
            DdayColors.backgroundOf(pastel.copy(transparency = WidgetTransparency.HALF), dark = false),
        )
        assertEquals(
            DdayBackgroundKind.PASTEL_DARK_HALF,
            DdayColors.backgroundOf(pastel.copy(transparency = WidgetTransparency.HALF), dark = true),
        )

        val plain = pastel.copy(pastel = false)
        assertEquals(DdayBackgroundKind.LIGHT_SOLID, DdayColors.backgroundOf(plain, dark = false))
        assertEquals(DdayBackgroundKind.DARK_SOLID, DdayColors.backgroundOf(plain, dark = true))
        assertEquals(
            DdayBackgroundKind.LIGHT_HALF,
            DdayColors.backgroundOf(plain.copy(transparency = WidgetTransparency.HALF), dark = false),
        )
        // 투명은 어느 쪽이든 똑같이 투명.
        assertEquals(
            DdayBackgroundKind.CLEAR,
            DdayColors.backgroundOf(pastel.copy(transparency = WidgetTransparency.CLEAR), dark = true),
        )
        assertEquals(
            DdayBackgroundKind.CLEAR,
            DdayColors.backgroundOf(plain.copy(transparency = WidgetTransparency.CLEAR), dark = true),
        )
    }

    @Test
    fun `테마가 라이트나 다크면 기기 설정을 따르지 않는다`() {
        assertTrue(DdayColors.resolve(DdayStyle.DEFAULT.copy(theme = WidgetTheme.DARK), systemDark = false).dark)
        assertFalse(DdayColors.resolve(DdayStyle.DEFAULT.copy(theme = WidgetTheme.LIGHT), systemDark = true).dark)
    }

    @Test
    fun `투명 배경이면 배경화면 밝기를 본다`() {
        val clear = DdayStyle.DEFAULT.copy(transparency = WidgetTransparency.CLEAR)
        assertTrue(DdayColors.resolve(clear, systemDark = false, wallpaperDark = true).dark)
        assertFalse(DdayColors.resolve(clear, systemDark = true, wallpaperDark = false).dark)
        assertTrue(DdayColors.resolve(clear, systemDark = true, wallpaperDark = null).dark)
    }

    @Test
    fun `D-day 개수 색은 분위기에 따라 다르다`() {
        val light = DdayColors.resolve(DdayStyle.DEFAULT, systemDark = false)
        assertEquals(light.today, DdayColors.countColor(DdayTone.TODAY, light))
        assertEquals(light.soon, DdayColors.countColor(DdayTone.SOON, light))
        assertEquals(light.base.title, DdayColors.countColor(DdayTone.FAR, light))
        assertEquals(light.past, DdayColors.countColor(DdayTone.PAST, light))
        // 오늘·곧은 장미색 계열이어야 한다.
        assertNotEquals(light.base.title, DdayColors.countColor(DdayTone.TODAY, light))
        // 지난 날은 흐린 글자.
        assertNotEquals(light.base.title, DdayColors.countColor(DdayTone.PAST, light))
    }

    @Test
    fun `글자색을 직접 고르면 개수도 그 색을 따른다`() {
        val white = DdayColors.resolve(
            DdayStyle.DEFAULT.copy(textColor = WidgetTextColor.WHITE),
            systemDark = false,
        )
        assertEquals(white.base.title, DdayColors.countColor(DdayTone.TODAY, white))
        assertEquals(white.base.title, DdayColors.countColor(DdayTone.SOON, white))
        assertEquals(white.base.title, DdayColors.countColor(DdayTone.FAR, white))
    }

    @Test
    fun `파스텔 카드는 거의 흰색이고 심플 카드는 테마 카드색이다`() {
        val light = DdayColors.resolve(DdayStyle.DEFAULT, systemDark = false)
        // 라이트 파스텔 카드는 거의 흰색에 가까운 분홍.
        assertTrue(((light.heroTone shr 16) and 0xFF) > 0xE0)
        // 알약은 카드보다 조금 진한 분홍(파란 기운이 적다).
        assertTrue((light.heroTone and 0xFF) > (light.pillTone and 0xFF))
        // 심플(파스텔 끔)은 월간 위젯처럼 담백한 카드 — 다크 테마에서는 **어두운 카드**라야 흰 글자가 읽힌다.
        val plainLight = DdayColors.resolve(DdayStyle.DEFAULT.copy(pastel = false), systemDark = false)
        assertEquals(0xFFFFFFFF.toInt(), plainLight.heroTone)
        assertFalse(plainLight.pastel)
        val plainDark = DdayColors.resolve(
            DdayStyle.DEFAULT.copy(pastel = false, theme = WidgetTheme.DARK),
            systemDark = false,
        )
        assertEquals(0xFF2A2230.toInt(), plainDark.heroTone)
        assertTrue(plainDark.dark)
    }

    @Test
    fun `배경 투명도가 카드와 알약에도 그대로 적용된다`() {
        // 0%(완전 투명) — 카드도 알약도 그리지 않는다(글자만 배경화면 위에).
        val clear = DdayColors.resolve(
            DdayStyle.DEFAULT.copy(transparency = WidgetTransparency.CLEAR, pastel = false, theme = WidgetTheme.DARK),
            systemDark = true,
        )
        assertEquals(0f, clear.heroAlpha)
        assertEquals(0f, clear.pillAlpha)
        assertFalse(clear.drawsHero)
        assertFalse(clear.drawsPill)

        // 50%(반투명) — 0 과 1 사이.
        val half = DdayColors.resolve(DdayStyle.DEFAULT.copy(transparency = WidgetTransparency.HALF), systemDark = false)
        assertTrue(half.heroAlpha > 0f && half.heroAlpha < 1f)
        assertTrue(half.pillAlpha > 0f && half.pillAlpha < 1f)
        assertTrue(half.drawsHero)

        // 100%(불투명) — 꽉 찬 카드.
        val solid = DdayColors.resolve(DdayStyle.DEFAULT.copy(transparency = WidgetTransparency.SOLID), systemDark = false)
        assertEquals(1f, solid.heroAlpha)
        assertEquals(1f, solid.pillAlpha)
        // 알파 도우미도 같은 규칙.
        assertEquals(0f, DdayColors.alphaOf(WidgetTransparency.CLEAR, half = 0.45f))
        assertEquals(0.45f, DdayColors.alphaOf(WidgetTransparency.HALF, half = 0.45f))
        assertEquals(1f, DdayColors.alphaOf(WidgetTransparency.SOLID, half = 0.45f))
    }

    @Test
    fun `투명 배경에서도 다크 테마면 자동 글자가 흰색이다`() {
        // v1.1.5 는 투명 배경에서 배경화면 밝기를 테마보다 앞세웠는데, 배경화면을 밝다고 잘못 읽는 기기에서
        // `다크 + 투명 + 자동` 이 짙은 글자로 뒤집혀 어두운 배경화면에 묻혔다(월간 달력 위젯 실기기).
        // v1.1.6 — 테마를 직접 골랐으면 그 테마를 따른다(카드도 그리지 않는 0% 라 흰 글자 그대로 보인다).
        val darkThemeClear = DdayStyle.DEFAULT.copy(
            transparency = WidgetTransparency.CLEAR,
            theme = WidgetTheme.DARK,
            pastel = false,
            textColor = WidgetTextColor.AUTO,
        )
        assertTrue(
            "다크 테마 + 밝은 배경화면 + 자동",
            DdayColors.resolve(darkThemeClear, systemDark = true, wallpaperDark = false).dark,
        )
        assertTrue(
            "다크 테마 + 어두운 배경화면 + 자동",
            DdayColors.resolve(darkThemeClear, systemDark = false, wallpaperDark = true).dark,
        )
        // 글자색을 직접 고른 경우도 그 색에 맞는 어두운 톤.
        assertTrue(
            DdayColors.resolve(darkThemeClear.copy(textColor = WidgetTextColor.WHITE), systemDark = false, wallpaperDark = false).dark,
        )
        // 테마가 시스템이면 종전처럼 배경화면 밝기를 먼저 본다.
        val systemClear = darkThemeClear.copy(theme = WidgetTheme.SYSTEM)
        assertFalse(DdayColors.resolve(systemClear, systemDark = true, wallpaperDark = false).dark)
    }

    @Test
    fun `D-day 스타일은 월간 스타일과 섞이지 않는다`() {
        // 같은 투명도·테마 값을 쓰되, 파스텔·표시할 D-day 는 D-day 위젯에만 있다.
        val dday = DdayStyle(
            transparency = WidgetTransparency.HALF,
            theme = WidgetTheme.DARK,
            pastel = false,
            pick = "dd-1",
        )
        val month = dday.asWidgetStyle()
        assertEquals(WidgetTransparency.HALF, month.transparency)
        assertEquals(WidgetTheme.DARK, month.theme)
        // 월간 위젯 스타일 JSON 에는 D-day 전용 값이 들어가지 않는다.
        assertFalse(month.toJson().contains("pick"))
        assertFalse(month.toJson().contains("pastel"))
    }
}
