package com.customkeyboard.danmoum.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardSettingsTest {

    @Test
    fun `기본 설정은 권장값을 쓴다`() {
        val d = KeyboardSettings.DEFAULT
        assertEquals(100, d.keyboardHeightPercent)
        assertEquals(3, d.keyGapDp)
        assertEquals(12, d.cornerRadiusDp)
        assertEquals(21, d.fontSizeSp)
        assertEquals(4, d.screenMarginDp)
        assertEquals(false, d.numberRow)
        assertEquals(ThemePreset.LIGHT, d.theme)
        assertEquals(DoubleConsonantMode.DOUBLE_TAP, d.doubleConsonantMode)
        assertEquals(320, d.doubleTapWindowMs)
        assertEquals(BackspaceLongPress.REPEAT, d.backspaceLongPress)
        assertTrue(d.hapticEnabled)
        assertTrue(d.keyPopup)
        assertTrue(d.touchCorrection)
        assertTrue(d.spaceCursorSwipe)
        assertTrue(d.clipboardAutoCapture)
    }

    @Test
    fun `범위를 벗어난 값은 보정된다`() {
        val wild = KeyboardSettings(
            keyboardHeightPercent = 999,
            keyGapDp = -5,
            cornerRadiusDp = 0,
            fontSizeSp = 100,
            screenMarginDp = 50,
            doubleTapWindowMs = 10,
        ).normalized()
        assertEquals(KeyboardSettings.MAX_HEIGHT_PERCENT, wild.keyboardHeightPercent)
        assertEquals(KeyboardSettings.MIN_KEY_GAP_DP, wild.keyGapDp)
        assertEquals(KeyboardSettings.MIN_CORNER_RADIUS_DP, wild.cornerRadiusDp)
        assertEquals(KeyboardSettings.MAX_FONT_SIZE_SP, wild.fontSizeSp)
        assertEquals(KeyboardSettings.MAX_SCREEN_MARGIN_DP, wild.screenMarginDp)
        assertEquals(KeyboardSettings.MIN_DOUBLE_TAP_MS, wild.doubleTapWindowMs)

        val wild2 = KeyboardSettings(
            keyboardHeightPercent = 1,
            keyGapDp = 99,
            cornerRadiusDp = 99,
            fontSizeSp = 1,
            screenMarginDp = -1,
            doubleTapWindowMs = 9999,
        ).normalized()
        assertEquals(KeyboardSettings.MIN_HEIGHT_PERCENT, wild2.keyboardHeightPercent)
        assertEquals(KeyboardSettings.MAX_KEY_GAP_DP, wild2.keyGapDp)
        assertEquals(KeyboardSettings.MAX_CORNER_RADIUS_DP, wild2.cornerRadiusDp)
        assertEquals(KeyboardSettings.MIN_FONT_SIZE_SP, wild2.fontSizeSp)
        assertEquals(KeyboardSettings.MIN_SCREEN_MARGIN_DP, wild2.screenMarginDp)
        assertEquals(KeyboardSettings.MAX_DOUBLE_TAP_MS, wild2.doubleTapWindowMs)
    }

    @Test
    fun `열거형 키 변환은 모르는 값이면 기본값을 돌려준다`() {
        assertEquals(ThemePreset.SOFT_INDIGO, ThemePreset.fromKey("SOFT_INDIGO"))
        assertEquals(ThemePreset.LIGHT, ThemePreset.fromKey("UNKNOWN"))
        assertEquals(DoubleConsonantMode.DOUBLE_TAP, DoubleConsonantMode.fromKey("DOUBLE_TAP"))
        assertEquals(DoubleConsonantMode.DOUBLE_TAP, DoubleConsonantMode.fromKey(null))
        assertEquals(DoubleConsonantMode.LONG_PRESS, DoubleConsonantMode.fromKey("LONG_PRESS"))
        assertEquals(BackspaceLongPress.WORD, BackspaceLongPress.fromKey("WORD"))
        assertEquals(BackspaceLongPress.REPEAT, BackspaceLongPress.fromKey("???", BackspaceLongPress.REPEAT))
        assertEquals(HapticStrength.HIGH, HapticStrength.fromLevel(3))
        assertEquals(HapticStrength.MEDIUM, HapticStrength.fromLevel(99))
    }
}

class KeyLayoutsTest {

    @Test
    fun `한글 배열에는 기본 자음 14자와 기본 모음 8자가 모두 있다`() {
        val rows = KeyLayouts.korean(KeyboardSettings.DEFAULT, shiftActive = false, numberRowVisible = false)
        val labels = rows.flatMap { it.keys }.filter { it.isJamoTap }.map { it.label }.toSet()
        val consonants = "ㄱㄴㄷㄹㅁㅂㅅㅇㅈㅊㅋㅌㅍㅎ".map { it.toString() }.toSet()
        val vowels = "ㅏㅓㅗㅜㅡㅣㅐㅔ".map { it.toString() }.toSet()
        assertTrue(labels.containsAll(consonants))
        assertTrue(labels.containsAll(vowels))
        assertEquals(22, labels.size)
    }

    @Test
    fun `한글 배열은 3줄 자판과 기능키 줄로 이루어진다`() {
        val rows = KeyLayouts.korean(KeyboardSettings.DEFAULT, shiftActive = false, numberRowVisible = false)
        assertEquals(4, rows.size)
        assertEquals(8, rows[0].keys.size)
        assertEquals(8, rows[1].keys.size)
        assertEquals(8, rows[2].keys.size)
        assertTrue(rows[3].keys.any { it.kind == KeyKind.SPACE })
        assertTrue(rows[3].keys.any { it.kind == KeyKind.ENTER })
        assertTrue(rows[3].keys.any { it.kind == KeyKind.LANGUAGE })
        assertTrue(rows[3].keys.any { it.kind == KeyKind.SYMBOLS })
        // 길게 누르기/시프트용 보조 글자
        val byLabel = rows.flatMap { it.keys }.associateBy { it.label }
        assertEquals("ㄲ", byLabel["ㄱ"]?.alternate)
        assertEquals("ㅃ", byLabel["ㅂ"]?.alternate)
        assertEquals("ㅛ", byLabel["ㅗ"]?.alternate)
        assertEquals("ㅒ", byLabel["ㅐ"]?.alternate)
        assertEquals("ㅖ", byLabel["ㅔ"]?.alternate)
        assertEquals("ㅕ", byLabel["ㅓ"]?.alternate)
        assertEquals("ㅑ", byLabel["ㅏ"]?.alternate)
        assertEquals("ㅠ", byLabel["ㅜ"]?.alternate)
    }

    @Test
    fun `시프트 방식이면 시프트 키가 생기고 아니면 쉼표 키가 그 자리에 있다`() {
        val shiftSettings = KeyboardSettings.DEFAULT.copy(doubleConsonantMode = DoubleConsonantMode.SHIFT)
        val shiftRows = KeyLayouts.korean(shiftSettings, shiftActive = false, numberRowVisible = false)
        assertEquals(KeyKind.SHIFT, shiftRows[2].keys.first().kind)
        assertTrue(shiftRows[3].keys.any { it.label == "," })

        val tapRows = KeyLayouts.korean(KeyboardSettings.DEFAULT, shiftActive = false, numberRowVisible = false)
        assertEquals(",", tapRows[2].keys.first().label)
        assertEquals("?", tapRows[2].keys.first().alternate)
    }

    @Test
    fun `숫자열을 켜면 맨 위에 1부터 0까지 10키가 붙는다`() {
        val rows = KeyLayouts.korean(KeyboardSettings.DEFAULT, shiftActive = false, numberRowVisible = true)
        assertEquals(5, rows.size)
        assertEquals("1234567890", rows[0].keys.joinToString("") { it.label })

        val english = KeyLayouts.english(shiftActive = false, numberRowVisible = true)
        assertEquals(5, english.size)
        assertEquals("1234567890", english[0].keys.joinToString("") { it.label })
    }

    @Test
    fun `영문 자판은 알파벳 26자를 모두 포함한다`() {
        val rows = KeyLayouts.english(shiftActive = false, numberRowVisible = false)
        val letters = rows.flatMap { it.keys }.filter { it.kind == KeyKind.CHAR }
            .map { it.label }.filter { it.length == 1 && it[0] in 'a'..'z' }.toSet()
        assertEquals(26, letters.size)

        val upper = KeyLayouts.english(shiftActive = true, numberRowVisible = false)
        val upperLetters = upper.flatMap { it.keys }.map { it.label }.filter { it.length == 1 && it[0] in 'A'..'Z' }.toSet()
        assertEquals(26, upperLetters.size)
    }

    @Test
    fun `기호 레이어에는 숫자와 문장부호와 돌아가기 키가 있다`() {
        val rows = KeyLayouts.symbols("한글")
        assertEquals("1234567890", rows[0].keys.joinToString("") { it.label })
        val all = rows.flatMap { it.keys }
        assertTrue(all.any { it.kind == KeyKind.SYMBOLS && it.label == "한글" })
        assertTrue(all.any { it.kind == KeyKind.SPACE })
        assertTrue(all.any { it.kind == KeyKind.BACKSPACE })
        assertTrue(all.any { it.kind == KeyKind.ENTER })
        assertNotNull(all.firstOrNull { it.label == "!" })
        assertNotNull(all.firstOrNull { it.label == "," })
        assertNotNull(all.firstOrNull { it.label == "." })
    }
}
