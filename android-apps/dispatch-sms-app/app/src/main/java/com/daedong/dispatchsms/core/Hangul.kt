package com.daedong.dispatchsms.core

/**
 * 한글 초성 검색 도우미.
 *
 * `안산` 을 `ㅇㅅ` 으로 찾을 수 있게 합니다. 검색어가 자음(ㄱ~ㅎ)으로만 되어 있을 때만
 * 초성으로 보고, 그 밖에는 지금까지처럼 글자 그대로 비교합니다.
 */
object Hangul {

    /** 초성 19자(호환 자모). `ㄱ` = 0, `ㅎ` = 18. */
    private val CHOSUNG = listOf(
        "ㄱ", "ㄲ", "ㄴ", "ㄷ", "ㄸ", "ㄹ", "ㅁ", "ㅂ", "ㅃ", "ㅅ",
        "ㅆ", "ㅇ", "ㅈ", "ㅉ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ",
    )

    private const val SYLLABLE_START = 0xAC00 // 가
    private const val SYLLABLE_END = 0xD7A3 // 힣
    private const val JUNGSEONG_COUNT = 21
    private const val JONGSEONG_COUNT = 28
    private const val SYLLABLE_STEP = JUNGSEONG_COUNT * JONGSEONG_COUNT // 588

    private const val JAMO_START = 0x3131 // ㄱ
    private const val JAMO_END = 0x314E // ㅎ

    /** 글자의 초성만 남깁니다. 한글이 아닌 글자는 그대로 둡니다. */
    fun chosung(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            val code = ch.code
            if (code in SYLLABLE_START..SYLLABLE_END) {
                sb.append(CHOSUNG[(code - SYLLABLE_START) / SYLLABLE_STEP])
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * 검색어를 초성으로 볼지.
     * 자음이 하나 이상 있고 완성된 음절(가~힣)이 없으면 초성 검색으로 봅니다.
     * 그래서 `ㅇㅅ`, `5ㅌ` 은 초성으로, `안산`, `5톤` 은 글자 그대로 비교합니다.
     */
    fun isChosungQuery(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        var hasJamo = false
        for (ch in trimmed) {
            val code = ch.code
            when {
                code in JAMO_START..JAMO_END -> hasJamo = true
                code in SYLLABLE_START..SYLLABLE_END -> return false
                else -> Unit
            }
        }
        return hasJamo
    }

    /**
     * [query] 로 [text] 를 찾습니다.
     * - 빈 검색어는 항상 참입니다.
     * - 자음만 적었으면 초성으로 비교합니다(`ㅇㅅ` → `안산`).
     * - 그 밖에는 대소문자를 가리지 않고 글자 그대로 비교합니다.
     */
    fun matches(text: String, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        if (isChosungQuery(q)) return matchesChosung(text, q)
        return text.contains(q, ignoreCase = true)
    }

    /**
     * 초성끼리 맞춰 봅니다. 띄어쓰기로 나눈 `단어의 첫소리`와 비교합니다.
     * 그래서 `ㅇㅅ` 은 `안산시` 는 찾고 `서울시` 는 찾지 않습니다(엄지 검색에서 결과가 새지 않게).
     */
    fun matchesChosung(text: String, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return false
        return text
            .split(' ', '\t', '\n', ',', '/')
            .any { word -> word.isNotEmpty() && chosung(word).startsWith(q) }
    }
}
