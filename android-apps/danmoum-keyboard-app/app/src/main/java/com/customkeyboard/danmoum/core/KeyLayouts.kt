package com.customkeyboard.danmoum.core

/** 키의 기능 종류 */
enum class KeyKind { CHAR, SHIFT, BACKSPACE, ENTER, SPACE, LANGUAGE, SYMBOLS, SYMBOLS_PAGE, SPACER }

/**
 * 키 하나의 정의.
 * @param label 화면에 보이는 글자(영문 시프트면 대문자)
 * @param kind 기능 키 종류
 * @param weight 한 줄 안에서 차지하는 너비 비율
 * @param alternate 길게 누르기/시프트로 입력되는 다른 글자(쌍자음·겹모음 — LONG_PRESS 모드 전용)
 * @param isJamoTap 단모음 기본 자모 키인지(탭하면 오토마타의 연타 판정을 거친다)
 * @param symbol 꾹 누르면(롱프레스) 입력되는 보조 기호(기본·두 번 탭·시프트 모드 전용, v1.0.5)
 */
data class KeySpec(
    val label: String,
    val kind: KeyKind = KeyKind.CHAR,
    val weight: Float = 1f,
    val alternate: String? = null,
    val isJamoTap: Boolean = false,
    val symbol: String? = null,
)

data class KeyRow(val keys: List<KeySpec>)

/**
 * 삼성 기본 키보드(한국어 단모음 · 영문 QWERTY · 특수문자 !#1 2페이지)와 같은 배열을 정의한다(순수 Kotlin).
 *
 * 한국어 단모음(삼성 기본 키보드와 동일):
 *   1줄  ㅂ ㅈ ㄷ ㄱ ㅅ ㅗ ㅐ ㅔ
 *   2줄  ㅁ ㄴ ㅇ ㄹ ㅎ ㅓ ㅏ ㅣ
 *   3줄  (빈칸) ㅋ ㅌ ㅊ ㅍ ㅜ ㅡ ⌫      ← 시프트 방식일 때만 빈칸 자리에 ⇧
 *   4줄  !#1  한/영  ,  스페이스  .  ↵
 *
 * v1.0.5: 한국어 1~3줄 자모 키와 영문 QWERTY 1~3줄 글자 키마다 꾹 누르면 입력되는 기호([KeySpec.symbol])를
 * 붙였다. 두 번 탭(기본)·시프트 모드에서는 길게 누르기가 기호 전용이고(쌍자음·겹모음은 두 번 탭/시프트로),
 * 길게 누르기 모드에서는 쌍자음·겹모음이 있는 키만 길게 누르기가 쌍자음·겹모음에 쓰이며 나머지 키는 기호가 나온다.
 */
object KeyLayouts {
    const val SYMBOL_PAGE_COUNT = 2

    /**
     * v1.0.10: 기호 자판 4번째 줄 ⌫ 키의 weight.
     * 기호 줄은 [1/2] + 기호 7키 + ⌫ = 9키(가중치 합 8 + w)이고, 한글 3줄은 [빈칸/⇧] + 자모 6키 + ⌫ = 8키(가중치 합 7 + 1.2 = 8.2)다.
     * ⌫의 실제 비율이 한글 자판과 같아지도록 w / (8 + w) = 1.2 / 8.2 로 두면 w = 9.6 / 7 이다.
     * (9.6 / 7) / (65.6 / 7) = 9.6 / 65.6 = 1.2 / 8.2.
     */
    const val SYMBOL_BACKSPACE_WEIGHT = 9.6f / 7f

    fun korean(
        settings: KeyboardSettings,
        shiftActive: Boolean,
        numberRowVisible: Boolean,
    ): List<KeyRow> {
        val rows = ArrayList<KeyRow>()
        if (numberRowVisible) rows.add(numberRow())

        // 1줄: ㅂㅈㄷㄱㅅ + ㅗㅐㅔ  (삼성 단모음 배열)
        rows.add(
            KeyRow(
                listOf(
                    jamo("ㅂ", "ㅃ", "!"),
                    jamo("ㅈ", "ㅉ", "@"),
                    jamo("ㄷ", "ㄸ", "#"),
                    jamo("ㄱ", "ㄲ", "$"),
                    jamo("ㅅ", "ㅆ", "%"),
                    jamo("ㅗ", "ㅛ", "^"),
                    jamo("ㅐ", "ㅒ", "&"),
                    jamo("ㅔ", "ㅖ", "*"),
                ),
            ),
        )
        // 2줄: ㅁㄴㅇㄹㅎ + ㅓㅏㅣ
        rows.add(
            KeyRow(
                listOf(
                    jamo("ㅁ", symbol = "("),
                    jamo("ㄴ", symbol = ")"),
                    jamo("ㅇ", symbol = "-"),
                    jamo("ㄹ", symbol = "_"),
                    jamo("ㅎ", symbol = "="),
                    jamo("ㅓ", "ㅕ", "+"),
                    jamo("ㅏ", "ㅑ", "~"),
                    jamo("ㅣ", symbol = "/"),
                ),
            ),
        )
        // 3줄: 삼성 단모음과 같이 왼쪽 첫 칸은 빈칸(시프트 방식일 때만 ⇧) + ㅋㅌㅊㅍ + ㅜㅡ + ⌫
        val showShiftKey = settings.doubleConsonantMode == DoubleConsonantMode.SHIFT
        val row3 = ArrayList<KeySpec>()
        if (showShiftKey) {
            row3.add(KeySpec(if (shiftActive) "⇪" else "⇧", KeyKind.SHIFT, 1.0f))
        } else {
            row3.add(KeySpec("", KeyKind.SPACER, 1.0f))
        }
        row3.add(jamo("ㅋ", symbol = "'"))
        row3.add(jamo("ㅌ", symbol = "\""))
        row3.add(jamo("ㅊ", symbol = ":"))
        row3.add(jamo("ㅍ", symbol = ";"))
        row3.add(jamo("ㅜ", "ㅠ", "?"))
        row3.add(jamo("ㅡ", symbol = "₩"))
        row3.add(KeySpec("⌫", KeyKind.BACKSPACE, 1.2f))
        rows.add(KeyRow(row3))

        rows.add(bottomRow(lettersLabel = "!#1", languageLabel = "한/영"))
        return rows
    }

    fun english(shiftActive: Boolean, numberRowVisible: Boolean): List<KeyRow> {
        val rows = ArrayList<KeyRow>()
        if (numberRowVisible) rows.add(numberRow())
        // 1줄: q~p → 꾹 누르면 1~0
        rows.add(
            KeyRow(
                "qwertyuiop".mapIndexed { i, c ->
                    letterKey(c, shiftActive, symbol = if (i == 9) "0" else (i + 1).toString())
                },
            ),
        )
        // 2줄: a~l → @ # $ % & * ( ) /
        val row2Symbols = "@#$%&*()/"
        rows.add(
            KeyRow(
                "asdfghjkl".mapIndexed { i, c ->
                    letterKey(c, shiftActive, symbol = row2Symbols[i].toString())
                },
            ),
        )
        val row3 = ArrayList<KeySpec>()
        row3.add(KeySpec(if (shiftActive) "⇪" else "⇧", KeyKind.SHIFT, 1.3f))
        // 3줄: z~m → + - = : ; ' "
        val row3Symbols = "+-=:;'\""
        row3.addAll(
            "zxcvbnm".mapIndexed { i, c ->
                letterKey(c, shiftActive, symbol = row3Symbols[i].toString())
            },
        )
        row3.add(KeySpec("⌫", KeyKind.BACKSPACE, 1.3f))
        rows.add(KeyRow(row3))
        rows.add(bottomRow(lettersLabel = "!#1", languageLabel = "한/영"))
        return rows
    }

    /**
     * 삼성 기본 키보드 특수문자 `!#1` 레이어.
     * @param lettersLabel 왼쪽 아래 글자 자판으로 돌아가는 키의 글자("한글"/"ABC")
     * @param page 0 = 1페이지, 1 = 2페이지
     *
     * 1페이지: 1234567890 / +×÷=/_<>[] / !@#₩%^&*() / [1/2] - ' " : ; , ? ⌫
     * 2페이지: 1234567890 / `~\|\{}€£¥$ / °•○●□■♤♡◇♧ / [2/2] ☆ ・ ¤ 《 》 ¡ ¿ ⌫
     * 두 페이지 모두 아래 줄은 [한글/ABC] [한/영] [,] [스페이스] [.] [↵].
     */
    fun symbols(
        lettersLabel: String,
        page: Int = 0,
        languageLabel: String = "한/영",
    ): List<KeyRow> {
        val p = if (page == 1) 1 else 0
        val rows = ArrayList<KeyRow>()
        rows.add(numberRow())
        if (p == 0) {
            rows.add(
                KeyRow(
                    listOf("+", "×", "÷", "=", "/", "_", "<", ">", "[", "]").map { KeySpec(it) },
                ),
            )
            rows.add(
                KeyRow(
                    listOf("!", "@", "#", "₩", "%", "^", "&", "*", "(", ")").map { KeySpec(it) },
                ),
            )
            rows.add(
                KeyRow(
                    listOf(
                        KeySpec("1/2", KeyKind.SYMBOLS_PAGE, 1f),
                        KeySpec("-"),
                        KeySpec("'"),
                        KeySpec("\""),
                        KeySpec(":"),
                        KeySpec(";"),
                        KeySpec(","),
                        KeySpec("?"),
                        KeySpec("⌫", KeyKind.BACKSPACE, SYMBOL_BACKSPACE_WEIGHT),
                    ),
                ),
            )
        } else {
            rows.add(
                KeyRow(
                    listOf("`", "~", "\\", "|", "{", "}", "€", "£", "¥", "$").map { KeySpec(it) },
                ),
            )
            rows.add(
                KeyRow(
                    listOf("°", "•", "○", "●", "□", "■", "♤", "♡", "◇", "♧").map { KeySpec(it) },
                ),
            )
            rows.add(
                KeyRow(
                    listOf(
                        KeySpec("2/2", KeyKind.SYMBOLS_PAGE, 1f),
                        KeySpec("☆"),
                        KeySpec("・"),
                        KeySpec("¤"),
                        KeySpec("《"),
                        KeySpec("》"),
                        KeySpec("¡"),
                        KeySpec("¿"),
                        KeySpec("⌫", KeyKind.BACKSPACE, SYMBOL_BACKSPACE_WEIGHT),
                    ),
                ),
            )
        }
        rows.add(
            KeyRow(
                listOf(
                    KeySpec(lettersLabel, KeyKind.SYMBOLS, 1.2f),
                    KeySpec(languageLabel, KeyKind.LANGUAGE, 0.85f),
                    KeySpec(",", KeyKind.CHAR, 0.9f, symbol = "!"),
                    KeySpec("스페이스", KeyKind.SPACE, 3.5f),
                    KeySpec(".", KeyKind.CHAR, 0.9f, symbol = "?"),
                    KeySpec("↵", KeyKind.ENTER, 1.25f),
                ),
            ),
        )
        return rows
    }

    private fun numberRow(): KeyRow = KeyRow("1234567890".map { KeySpec(it.toString()) })

    private fun jamo(label: String, alternate: String? = null, symbol: String? = null): KeySpec =
        KeySpec(label, KeyKind.CHAR, 1f, alternate = alternate, isJamoTap = true, symbol = symbol)

    private fun letterKey(c: Char, shiftActive: Boolean, symbol: String? = null): KeySpec =
        KeySpec(if (shiftActive) c.uppercaseChar().toString() else c.toString(), symbol = symbol)

    /** 삼성 기본 키보드 하단 줄: !#1 · 한/영 · , · 스페이스 · . · ↵ (`.` 꾹 누르면 `?`, `,` 꾹 누르면 `!`). */
    private fun bottomRow(lettersLabel: String, languageLabel: String): KeyRow = KeyRow(
        listOf(
            KeySpec(lettersLabel, KeyKind.SYMBOLS, 1.3f),
            KeySpec(languageLabel, KeyKind.LANGUAGE, 0.85f),
            KeySpec(",", KeyKind.CHAR, 0.9f, symbol = "!"),
            KeySpec("스페이스", KeyKind.SPACE, 3.5f),
            KeySpec(".", KeyKind.CHAR, 0.9f, symbol = "?"),
            KeySpec("↵", KeyKind.ENTER, 1.3f),
        ),
    )
}
