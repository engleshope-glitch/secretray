package com.customkeyboard.danmoum.core

/**
 * 한글 자모 상수와 조합 규칙(순수 Kotlin, 안드로이드 의존 없음).
 *
 * 단모음 자판은 기본 자음 14자와 기본 모음 8자(ㅏㅓㅗㅜㅡㅣㅐㅔ)를 키에 두고,
 * 쌍자음(ㄲㄸㅃㅆㅉ)과 겹모음(ㅑㅕㅛㅠㅒㅖ)은 길게 누르기/두 번 탭/시프트로 입력한다.
 */
object Hangul {
    const val NONE = '\u0000'
    const val SYLLABLE_BASE = 0xAC00
    const val JUNG_COUNT = 21
    const val JONG_COUNT = 28

    /** 초성 19자 */
    val CHOSEONG: CharArray = charArrayOf(
        'ㄱ', 'ㄲ', 'ㄴ', 'ㄷ', 'ㄸ', 'ㄹ', 'ㅁ', 'ㅂ', 'ㅃ', 'ㅅ',
        'ㅆ', 'ㅇ', 'ㅈ', 'ㅉ', 'ㅊ', 'ㅋ', 'ㅌ', 'ㅍ', 'ㅎ',
    )

    /** 중성 21자 */
    val JUNGSEONG: CharArray = charArrayOf(
        'ㅏ', 'ㅐ', 'ㅑ', 'ㅒ', 'ㅓ', 'ㅔ', 'ㅕ', 'ㅖ', 'ㅗ', 'ㅘ', 'ㅙ',
        'ㅚ', 'ㅛ', 'ㅜ', 'ㅝ', 'ㅞ', 'ㅟ', 'ㅠ', 'ㅡ', 'ㅢ', 'ㅣ',
    )

    /** 종성 28자(인덱스 0 = 받침 없음) */
    val JONGSEONG: CharArray = charArrayOf(
        NONE, 'ㄱ', 'ㄲ', 'ㄳ', 'ㄴ', 'ㄵ', 'ㄶ', 'ㄷ', 'ㄹ', 'ㄺ',
        'ㄻ', 'ㄼ', 'ㄽ', 'ㄾ', 'ㄿ', 'ㅀ', 'ㅁ', 'ㅂ', 'ㅄ', 'ㅅ',
        'ㅆ', 'ㅇ', 'ㅈ', 'ㅊ', 'ㅋ', 'ㅌ', 'ㅍ', 'ㅎ',
    )

    private val choseongIndex: Map<Char, Int> = CHOSEONG.withIndex().associate { it.value to it.index }
    private val jungseongIndex: Map<Char, Int> = JUNGSEONG.withIndex().associate { it.value to it.index }
    private val jongseongIndex: Map<Char, Int> = JONGSEONG.withIndex().associate { it.value to it.index }

    /** 단모음 자판에서 한 번 탭으로 입력하는 기본 자음 14자 */
    private val baseConsonants: Set<Char> = "ㄱㄴㄷㄹㅁㅂㅅㅇㅈㅊㅋㅌㅍㅎ".toSet()

    /** 단모음 자판에서 한 번 탭으로 입력하는 기본 모음 8자 */
    private val baseVowels: Set<Char> = "ㅏㅓㅗㅜㅡㅣㅐㅔ".toSet()

    private val doubleConsonantMap: Map<Char, Char> = mapOf(
        'ㄱ' to 'ㄲ', 'ㄷ' to 'ㄸ', 'ㅂ' to 'ㅃ', 'ㅅ' to 'ㅆ', 'ㅈ' to 'ㅉ',
    )
    private val baseConsonantMap: Map<Char, Char> = doubleConsonantMap.entries.associate { (k, v) -> v to k }
    private val doubleVowelMap: Map<Char, Char> = mapOf(
        'ㅏ' to 'ㅑ', 'ㅓ' to 'ㅕ', 'ㅗ' to 'ㅛ', 'ㅜ' to 'ㅠ', 'ㅐ' to 'ㅒ', 'ㅔ' to 'ㅖ',
    )

    /** 겹모음에서 백스페이스로 한 자소만 지웠을 때 돌아가는 기본 모음 */
    private val compoundVowelToBase: Map<Char, Char> = mapOf(
        'ㅘ' to 'ㅗ', 'ㅙ' to 'ㅗ', 'ㅚ' to 'ㅗ', 'ㅛ' to 'ㅗ',
        'ㅝ' to 'ㅜ', 'ㅞ' to 'ㅜ', 'ㅟ' to 'ㅜ', 'ㅠ' to 'ㅜ',
        'ㅢ' to 'ㅡ', 'ㅑ' to 'ㅏ', 'ㅕ' to 'ㅓ', 'ㅒ' to 'ㅐ', 'ㅖ' to 'ㅔ',
    )

    /** 두벌식 표준 겹모음 조합 */
    private val vowelCombinations: Map<Char, Map<Char, Char>> = mapOf(
        'ㅗ' to mapOf('ㅏ' to 'ㅘ', 'ㅐ' to 'ㅙ', 'ㅣ' to 'ㅚ'),
        'ㅜ' to mapOf('ㅓ' to 'ㅝ', 'ㅔ' to 'ㅞ', 'ㅣ' to 'ㅟ'),
        'ㅡ' to mapOf('ㅣ' to 'ㅢ'),
    )

    /** 겹받침 조합 */
    private val finalCombinations: Map<Char, Map<Char, Char>> = mapOf(
        'ㄱ' to mapOf('ㅅ' to 'ㄳ'),
        'ㄴ' to mapOf('ㅈ' to 'ㄵ', 'ㅎ' to 'ㄶ'),
        'ㄹ' to mapOf(
            'ㄱ' to 'ㄺ', 'ㅁ' to 'ㄻ', 'ㅂ' to 'ㄼ', 'ㅅ' to 'ㄽ',
            'ㅌ' to 'ㄾ', 'ㅍ' to 'ㄿ', 'ㅎ' to 'ㅀ',
        ),
        'ㅂ' to mapOf('ㅅ' to 'ㅄ'),
    )

    /** 겹받침 분해(첫째는 받침으로 남고 둘째는 다음 초성으로 넘어간다) */
    private val finalSplits: Map<Char, Pair<Char, Char>> = mapOf(
        'ㄳ' to ('ㄱ' to 'ㅅ'),
        'ㄵ' to ('ㄴ' to 'ㅈ'),
        'ㄶ' to ('ㄴ' to 'ㅎ'),
        'ㄺ' to ('ㄹ' to 'ㄱ'),
        'ㄻ' to ('ㄹ' to 'ㅁ'),
        'ㄼ' to ('ㄹ' to 'ㅂ'),
        'ㄽ' to ('ㄹ' to 'ㅅ'),
        'ㄾ' to ('ㄹ' to 'ㅌ'),
        'ㄿ' to ('ㄹ' to 'ㅍ'),
        'ㅀ' to ('ㄹ' to 'ㅎ'),
        'ㅄ' to ('ㅂ' to 'ㅅ'),
    )

    fun isConsonant(c: Char): Boolean = choseongIndex.containsKey(c)
    fun isVowel(c: Char): Boolean = jungseongIndex.containsKey(c)
    fun isBaseConsonant(c: Char): Boolean = baseConsonants.contains(c)
    fun isBaseVowel(c: Char): Boolean = baseVowels.contains(c)
    fun isValidFinal(c: Char): Boolean = c != NONE && (jongseongIndex[c] ?: 0) > 0

    fun doubleConsonantOf(c: Char): Char? = doubleConsonantMap[c]
    fun baseConsonantOf(c: Char): Char? = baseConsonantMap[c]
    fun doubleVowelOf(c: Char): Char? = doubleVowelMap[c]
    fun baseOfCompoundVowel(c: Char): Char? = compoundVowelToBase[c]

    /** 겹모음 조합(ㅗ+ㅏ=ㅘ 등). 단모음 연타(ㅏ+ㅏ=ㅑ)는 오토마타가 따로 처리한다. */
    fun combineVowel(a: Char, b: Char): Char? = vowelCombinations[a]?.get(b)

    /** 겹받침 조합(ㄱ+ㅅ=ㄳ 등). 불가능하면 null. */
    fun combineFinal(a: Char, b: Char): Char? = finalCombinations[a]?.get(b)

    /** 겹받침 분해(ㄳ→ㄱ,ㅅ). 겹받침이 아니면 null. */
    fun splitFinal(c: Char): Pair<Char, Char>? = finalSplits[c]

    /** 초성·중성·종성으로 완성형 음절 한 글자를 만든다. */
    fun composeSyllable(cho: Char, jung: Char, jong: Char = NONE): String {
        val ci = choseongIndex[cho] ?: return ""
        val ji = jungseongIndex[jung] ?: return ""
        val fi = if (jong == NONE) 0 else (jongseongIndex[jong] ?: 0)
        val code = SYLLABLE_BASE + (ci * JUNG_COUNT + ji) * JONG_COUNT + fi
        return code.toChar().toString()
    }
}
