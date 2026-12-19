package com.customkeyboard.danmoum.core

/** 키의 기능 종류 */
enum class KeyKind { CHAR, SHIFT, BACKSPACE, ENTER, SPACE, LANGUAGE, SYMBOLS }

/**
 * 키 하나의 정의.
 * @param label 화면에 보이는 글자(영문 시프트면 대문자)
 * @param kind 기능 키 종류
 * @param weight 한 줄 안에서 차지하는 너비 비율
 * @param alternate 길게 누르기/시프트로 입력되는 다른 글자(쌍자음·겹모음·문장부호)
 * @param isJamoTap 단모음 기본 자모 키인지(탭하면 오토마타의 연타 판정을 거친다)
 */
data class KeySpec(
    val label: String,
    val kind: KeyKind = KeyKind.CHAR,
    val weight: Float = 1f,
    val alternate: String? = null,
    val isJamoTap: Boolean = false,
)

data class KeyRow(val keys: List<KeySpec>)

/** 단모음 한글·영문·기호 자판 정의(순수 Kotlin). */
object KeyLayouts {
    fun korean(
        settings: KeyboardSettings,
        shiftActive: Boolean,
        numberRowVisible: Boolean,
    ): List<KeyRow> {
        val rows = ArrayList<KeyRow>()
        if (numberRowVisible) rows.add(numberRow())

        // 1줄: ㅂㅈㄷㄱㅅ + ㅗㅐㅔ  (삼성/구글 단모음 배열)
        rows.add(
            KeyRow(
                listOf(
                    jamo("ㅂ", "ㅃ"),
                    jamo("ㅈ", "ㅉ"),
                    jamo("ㄷ", "ㄸ"),
                    jamo("ㄱ", "ㄲ"),
                    jamo("ㅅ", "ㅆ"),
                    jamo("ㅗ", "ㅛ"),
                    jamo("ㅐ", "ㅒ"),
                    jamo("ㅔ", "ㅖ"),
                ),
            ),
        )
        // 2줄: ㅁㄴㅇㄹㅎ + ㅓㅏㅣ
        rows.add(
            KeyRow(
                listOf(
                    jamo("ㅁ"),
                    jamo("ㄴ"),
                    jamo("ㅇ"),
                    jamo("ㄹ"),
                    jamo("ㅎ"),
                    jamo("ㅓ", "ㅕ"),
                    jamo("ㅏ", "ㅑ"),
                    jamo("ㅣ"),
                ),
            ),
        )
        // 3줄: (시프트 또는 쉼표) + ㅋㅌㅊㅍ + ㅜㅡ + 백스페이스
        val showShiftKey = settings.doubleConsonantMode == DoubleConsonantMode.SHIFT
        val row3 = ArrayList<KeySpec>()
        if (showShiftKey) {
            row3.add(KeySpec(if (shiftActive) "⇪" else "⇧", KeyKind.SHIFT, 1.15f))
        } else {
            row3.add(KeySpec(",", KeyKind.CHAR, 1.15f, alternate = "?"))
        }
        row3.add(jamo("ㅋ"))
        row3.add(jamo("ㅌ"))
        row3.add(jamo("ㅊ"))
        row3.add(jamo("ㅍ"))
        row3.add(jamo("ㅜ", "ㅠ"))
        row3.add(jamo("ㅡ"))
        row3.add(KeySpec("⌫", KeyKind.BACKSPACE, 1.15f))
        rows.add(KeyRow(row3))

        rows.add(bottomRow(languageLabel = "한/영", lettersLabel = "?123", includeComma = showShiftKey))
        return rows
    }

    fun english(shiftActive: Boolean, numberRowVisible: Boolean): List<KeyRow> {
        val rows = ArrayList<KeyRow>()
        if (numberRowVisible) rows.add(numberRow())
        rows.add(KeyRow("qwertyuiop".map { letterKey(it, shiftActive) }))
        rows.add(KeyRow("asdfghjkl".map { letterKey(it, shiftActive) }))
        val row3 = ArrayList<KeySpec>()
        row3.add(KeySpec(if (shiftActive) "⇪" else "⇧", KeyKind.SHIFT, 1.3f))
        row3.addAll("zxcvbnm".map { letterKey(it, shiftActive) })
        row3.add(KeySpec("⌫", KeyKind.BACKSPACE, 1.3f))
        rows.add(KeyRow(row3))
        rows.add(bottomRow(languageLabel = "한/영", lettersLabel = "?123", includeComma = true))
        return rows
    }

    fun symbols(lettersLabel: String): List<KeyRow> {
        val rows = ArrayList<KeyRow>()
        rows.add(numberRow())
        rows.add(KeyRow("!@#$%^&*()".map { KeySpec(it.toString()) }))
        rows.add(KeyRow(listOf("-", "_", "=", "+", "/", "\\", "[", "]", "{", "}").map { KeySpec(it) }))
        rows.add(
            KeyRow(
                listOf(
                    KeySpec(lettersLabel, KeyKind.SYMBOLS, 1.2f),
                    KeySpec(";", KeyKind.CHAR, 1.0f),
                    KeySpec(":", KeyKind.CHAR, 1.0f),
                    KeySpec("스페이스", KeyKind.SPACE, 2.8f),
                    KeySpec(",", KeyKind.CHAR, 1.0f),
                    KeySpec(".", KeyKind.CHAR, 1.0f),
                    KeySpec("\"", KeyKind.CHAR, 1.0f),
                    KeySpec("'", KeyKind.CHAR, 1.0f),
                    KeySpec("⌫", KeyKind.BACKSPACE, 1.2f),
                    KeySpec("↵", KeyKind.ENTER, 1.4f),
                ),
            ),
        )
        return rows
    }

    private fun numberRow(): KeyRow = KeyRow("1234567890".map { KeySpec(it.toString()) })

    private fun jamo(label: String, alternate: String? = null): KeySpec =
        KeySpec(label, KeyKind.CHAR, 1f, alternate = alternate, isJamoTap = true)

    private fun letterKey(c: Char, shiftActive: Boolean): KeySpec =
        KeySpec(if (shiftActive) c.uppercaseChar().toString() else c.toString())

    private fun bottomRow(languageLabel: String, lettersLabel: String, includeComma: Boolean): KeyRow {
        val keys = ArrayList<KeySpec>()
        keys.add(KeySpec(lettersLabel, KeyKind.SYMBOLS, 1.15f))
        keys.add(KeySpec(languageLabel, KeyKind.LANGUAGE, 1.15f))
        if (includeComma) {
            keys.add(KeySpec("스페이스", KeyKind.SPACE, 2.9f))
            keys.add(KeySpec(",", KeyKind.CHAR, 1.0f, alternate = "?"))
        } else {
            keys.add(KeySpec("스페이스", KeyKind.SPACE, 3.8f))
        }
        keys.add(KeySpec(".", KeyKind.CHAR, 1.0f, alternate = "!"))
        keys.add(KeySpec("↵", KeyKind.ENTER, 1.4f))
        return KeyRow(keys)
    }
}
