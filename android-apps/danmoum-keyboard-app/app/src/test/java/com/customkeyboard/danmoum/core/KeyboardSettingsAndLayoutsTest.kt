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
        // 길게 누르기/시프트용 보조 글자(길게 누르기 모드 전용)
        val byLabel = rows.flatMap { it.keys }.associateBy { it.label }
        assertEquals("ㄲ", byLabel["ㄱ"]?.alternate)
        assertEquals("ㅃ", byLabel["ㅂ"]?.alternate)
        assertEquals("ㅛ", byLabel["ㅗ"]?.alternate)
        assertEquals("ㅒ", byLabel["ㅐ"]?.alternate)
        assertEquals("ㅖ", byLabel["ㅔ"]?.alternate)
        assertEquals("ㅕ", byLabel["ㅓ"]?.alternate)
        assertEquals("ㅑ", byLabel["ㅏ"]?.alternate)
        assertEquals("ㅠ", byLabel["ㅜ"]?.alternate)
        // v1.0.5: `.` 꾹 누르면 `?`, `,` 꾹 누르면 `!` (기호는 symbol 로 분리)
        assertEquals("?", byLabel["."]?.symbol)
        assertEquals("!", byLabel[","]?.symbol)
        assertTrue("v1.0.5: 꾹 누르기는 기호 전용이라 문장부호에는 alternate 가 없다", byLabel["."]?.alternate == null && byLabel[","]?.alternate == null)
    }

    @Test
    fun `한글 단모음 배열은 삼성 기본 키보드와 같다`() {
        val rows = KeyLayouts.korean(KeyboardSettings.DEFAULT, shiftActive = false, numberRowVisible = false)
        assertEquals("ㅂㅈㄷㄱㅅㅗㅐㅔ", rows[0].keys.joinToString("") { it.label })
        assertEquals("ㅁㄴㅇㄹㅎㅓㅏㅣ", rows[1].keys.joinToString("") { it.label })
        // 3줄 왼쪽 첫 칸은 빈칸(SPACER), 그 다음 ㅋㅌㅊㅍ ㅜㅡ ⌫
        assertEquals(KeyKind.SPACER, rows[2].keys.first().kind)
        assertEquals("ㅋㅌㅊㅍㅜㅡ⌫", rows[2].keys.drop(1).joinToString("") { it.label })
        // 하단 줄: !#1 · 한/영 · , · 스페이스 · . · ↵
        assertEquals(
            listOf("!#1", "한/영", ",", "스페이스", ".", "↵"),
            rows[3].keys.map { it.label },
        )
        assertEquals(KeyKind.SPACER, rows[2].keys.first().kind)
        assertEquals(KeyKind.SYMBOLS, rows[3].keys.first().kind)
    }

    @Test
    fun `시프트 방식이면 3줄 첫 칸에 시프트 키가 생기고 아니면 빈칸이다`() {
        val shiftSettings = KeyboardSettings.DEFAULT.copy(doubleConsonantMode = DoubleConsonantMode.SHIFT)
        val shiftRows = KeyLayouts.korean(shiftSettings, shiftActive = false, numberRowVisible = false)
        assertEquals(KeyKind.SHIFT, shiftRows[2].keys.first().kind)
        assertEquals("ㅋㅌㅊㅍㅜㅡ⌫", shiftRows[2].keys.drop(1).joinToString("") { it.label })
        // 하단 줄 쉼표·마침표 위치는 입력 방식과 관계없이 삼성 기본 키보드와 같다.
        assertEquals(",", shiftRows[3].keys[2].label)
        assertEquals(".", shiftRows[3].keys[4].label)

        val tapRows = KeyLayouts.korean(KeyboardSettings.DEFAULT, shiftActive = false, numberRowVisible = false)
        assertEquals(KeyKind.SPACER, tapRows[2].keys.first().kind)
        assertEquals(",", tapRows[3].keys[2].label)
        assertEquals(".", tapRows[3].keys[4].label)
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
    fun `영문 자판 하단 줄도 삼성 기본 키보드와 같다`() {
        val rows = KeyLayouts.english(shiftActive = false, numberRowVisible = false)
        assertEquals(4, rows.size)
        assertEquals("qwertyuiop", rows[0].keys.joinToString("") { it.label })
        assertEquals("asdfghjkl", rows[1].keys.joinToString("") { it.label })
        assertEquals("⇧zxcvbnm⌫", rows[2].keys.joinToString("") { it.label })
        assertEquals(
            listOf("!#1", "한/영", ",", "스페이스", ".", "↵"),
            rows[3].keys.map { it.label },
        )
        val byLabel = rows.flatMap { it.keys }.associateBy { it.label }
        assertEquals("?", byLabel["."]?.symbol)
        assertEquals("!", byLabel[","]?.symbol)
    }

    @Test
    fun `한글 자모 키마다 꾹 누르기 기호가 붙어 있다`() {
        val rows = KeyLayouts.korean(KeyboardSettings.DEFAULT, shiftActive = false, numberRowVisible = false)
        val jamo = rows.flatMap { it.keys }.filter { it.kind == KeyKind.CHAR && it.isJamoTap }
        // 모든 자모 키(22개)에 꾹 누르기 기호가 붙어 있다.
        val withSymbol = jamo.filter { it.symbol != null }
        assertEquals(jamo.size, withSymbol.size)
        val symbols = withSymbol.mapNotNull { it.symbol }.toSet()
        for (ch in listOf("!", "@", "#", "$", "%", "^", "&", "*", "(", ")", "~", "-", "_", "=", "+", ";", ":", "'", "\"", "/", "?", "₩")) {
            assertTrue("한글 자모 기호에 '$ch' 가 없습니다", ch in symbols)
        }
        val byLabel = rows.flatMap { it.keys }.associateBy { it.label }
        assertEquals("!", byLabel["ㅂ"]?.symbol)
        assertEquals("@", byLabel["ㅈ"]?.symbol)
        assertEquals("#", byLabel["ㄷ"]?.symbol)
        assertEquals("$", byLabel["ㄱ"]?.symbol)
        assertEquals("%", byLabel["ㅅ"]?.symbol)
        assertEquals("(", byLabel["ㅁ"]?.symbol)
        assertEquals("?", byLabel["ㅜ"]?.symbol)
        assertEquals("₩", byLabel["ㅡ"]?.symbol)
        assertEquals("?", byLabel["."]?.symbol)
    }

    @Test
    fun `영문 자판 1~3줄 글자 키에도 꾹 누르기 기호가 붙어 있다`() {
        val rows = KeyLayouts.english(shiftActive = false, numberRowVisible = false)
        val letters = rows.flatMap { it.keys }.filter { it.kind == KeyKind.CHAR && it.label.length == 1 && it.label[0] in 'a'..'z' }
        assertEquals(26, letters.size)
        assertTrue("모든 영문 글자 키에 꾹 누르기 기호가 있어야 합니다", letters.all { it.symbol != null })
        val byLabel = rows.flatMap { it.keys }.associateBy { it.label }
        assertEquals("1", byLabel["q"]?.symbol)
        assertEquals("0", byLabel["p"]?.symbol)
        assertEquals("@", byLabel["a"]?.symbol)
        assertEquals("$", byLabel["d"]?.symbol)
        assertEquals(")", byLabel["k"]?.symbol)
        assertEquals("/", byLabel["l"]?.symbol)
        assertEquals("?", byLabel["."]?.symbol)
        assertEquals("!", byLabel[","]?.symbol)
        val symbols = letters.mapNotNull { it.symbol }.toSet() + setOf("!", "?")
        for (ch in listOf("!", "@", "#", "$", "%", "&", "*", "(", ")", "-", "=", "+", ";", ":", "'", "\"", "/", "?", "1", "0")) {
            assertTrue("영문 기호에 '$ch' 가 없습니다", ch in symbols)
        }
    }

    @Test
    fun `기호 레이어 하단 문장부호도 꾹 누르기 기호가 있다`() {
        val rows = KeyLayouts.symbols("한글", page = 0)
        val byLabel = rows.last().keys.associateBy { it.label }
        assertEquals("!", byLabel[","]?.symbol)
        assertEquals("?", byLabel["."]?.symbol)
    }

    @Test
    fun `기호 1페이지는 삼성 기본 키보드 특수문자 배열과 물음표를 포함한다`() {
        val rows = KeyLayouts.symbols("한글", page = 0)
        assertEquals("1234567890", rows[0].keys.joinToString("") { it.label })
        assertEquals("+×÷=/_<>[]", rows[1].keys.joinToString("") { it.label })
        assertEquals("!@#₩%^&*()", rows[2].keys.joinToString("") { it.label })
        assertEquals("1/2-'\":;,?⌫", rows[3].keys.joinToString("") { it.label })
        assertEquals(
            listOf("한글", "한/영", ",", "스페이스", ".", "↵"),
            rows[4].keys.map { it.label },
        )
        val all = rows.flatMap { it.keys }
        assertTrue(all.any { it.kind == KeyKind.SYMBOLS_PAGE && it.label == "1/2" })
        assertTrue(all.any { it.kind == KeyKind.SYMBOLS && it.label == "한글" })
        assertTrue(all.any { it.kind == KeyKind.SPACE })
        assertTrue(all.any { it.kind == KeyKind.BACKSPACE })
        assertTrue(all.any { it.kind == KeyKind.ENTER })
        assertTrue(all.any { it.kind == KeyKind.LANGUAGE })
        // 예전에 빠져 있던 물음표와 핵심 문장부호 (`$`·`~` 는 삼성 기본 키보드처럼 2페이지에 있다)
        for (ch in listOf("?", "!", "@", "#", "₩", "%", "^", "&", "*", "(", ")", "-", "_", "=", "+", "/", ":", ";", "\"", "'", ",", ".")) {
            assertNotNull("기호 1페이지에 '$ch' 가 없습니다", all.firstOrNull { it.label == ch && it.kind == KeyKind.CHAR })
        }
    }

    @Test
    fun `기호 2페이지는 삼성 기본 키보드 특수문자 2페이지와 같다`() {
        val rows = KeyLayouts.symbols("ABC", page = 1)
        assertEquals("1234567890", rows[0].keys.joinToString("") { it.label })
        assertEquals("`~\\|{}€£¥$", rows[1].keys.joinToString("") { it.label })
        assertEquals("°•○●□■♤♡◇♧", rows[2].keys.joinToString("") { it.label })
        assertEquals("2/2☆・¤《》¡¿⌫", rows[3].keys.joinToString("") { it.label })
        assertEquals(
            listOf("ABC", "한/영", ",", "스페이스", ".", "↵"),
            rows[4].keys.map { it.label },
        )
        val all = rows.flatMap { it.keys }
        assertTrue(all.any { it.kind == KeyKind.SYMBOLS_PAGE && it.label == "2/2" })
        assertNotNull(all.firstOrNull { it.label == "~" })
        assertNotNull(all.firstOrNull { it.label == "$" })
        assertNotNull(all.firstOrNull { it.label == "€" })
        assertNotNull(all.firstOrNull { it.label == "☆" })
    }
}

class KeyboardGeometryTest {

    @Test
    fun `100퍼센트 기준 높이는 4줄에 225dp 다`() {
        val s = KeyboardSettings.DEFAULT
        assertEquals(52f, KeyboardGeometry.rowHeightDp(s), 0.001f)
        assertEquals(3f, KeyboardGeometry.rowGapDp(s), 0.001f)
        assertEquals(4f, KeyboardGeometry.verticalPadDp(s), 0.001f)
        assertEquals(225f, KeyboardGeometry.contentHeightDp(4, s), 0.001f)
        assertEquals(1f, KeyboardGeometry.toolbarRatio(s), 0.001f)
        assertEquals(1f, KeyboardGeometry.fontRatio(s), 0.001f)
    }

    @Test
    fun `50퍼센트로 낮추면 키 높이와 간격 패딩 툴바 여백만 줄고 글자 크기는 유지된다`() {
        val s = KeyboardSettings.DEFAULT.copy(keyboardHeightPercent = 50)
        assertEquals(26f, KeyboardGeometry.rowHeightDp(s), 0.001f)
        assertEquals(1.5f, KeyboardGeometry.rowGapDp(s), 0.001f)
        assertEquals(2f, KeyboardGeometry.verticalPadDp(s), 0.001f)
        // 4줄: 104 + 4.5 + 4 = 112.5dp (기존 70% 최소 158.6dp, 100% 225dp 에서 크게 줄었다)
        assertEquals(112.5f, KeyboardGeometry.contentHeightDp(4, s), 0.001f)
        assertEquals(0.75f, KeyboardGeometry.toolbarRatio(s), 0.001f)
        // v1.0.5: 높이를 낮춰도 글자 크기는 줄이지 않는다.
        assertEquals(1f, KeyboardGeometry.fontRatio(s), 0.001f)
        assertEquals(21f, s.fontSizeSp * KeyboardGeometry.fontRatio(s), 0.001f)
    }

    @Test
    fun `높이 50부터 150까지 모두 글자 크기 비율은 1이다`() {
        for (p in 50..150) {
            val s = KeyboardSettings.DEFAULT.copy(keyboardHeightPercent = p)
            assertEquals("높이 $p%", 1f, KeyboardGeometry.fontRatio(s), 0.001f)
        }
    }

    @Test
    fun `100퍼센트 위로 키우면 줄 높이만 커지고 간격 패딩 툴바는 그대로다`() {
        val s = KeyboardSettings.DEFAULT.copy(keyboardHeightPercent = 150)
        assertEquals(78f, KeyboardGeometry.rowHeightDp(s), 0.001f)
        assertEquals(3f, KeyboardGeometry.rowGapDp(s), 0.001f)
        assertEquals(4f, KeyboardGeometry.verticalPadDp(s), 0.001f)
        assertEquals(4 * 78f + 3 * 3f + 8f, KeyboardGeometry.contentHeightDp(4, s), 0.001f)
        assertEquals(1f, KeyboardGeometry.toolbarRatio(s), 0.001f)
        assertEquals(1f, KeyboardGeometry.fontRatio(s), 0.001f)
    }

    @Test
    fun `높이 설정 범위는 50부터 150까지다`() {
        assertEquals(50, KeyboardSettings.MIN_HEIGHT_PERCENT)
        assertEquals(150, KeyboardSettings.MAX_HEIGHT_PERCENT)
        assertEquals(50, KeyboardSettings(keyboardHeightPercent = 10).normalized().keyboardHeightPercent)
        assertEquals(150, KeyboardSettings(keyboardHeightPercent = 300).normalized().keyboardHeightPercent)
    }
}
