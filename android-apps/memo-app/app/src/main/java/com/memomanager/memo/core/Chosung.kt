package com.memomanager.memo.core

/**
 * 한글 **초성** 글자 다루기 (v1.1.0).
 *
 * 메모 검색에서 `ㅇㅈ` 처럼 자음만 넣어 `일정`·`약속 장소` 같은 낱말을 찾을 수 있게 한다.
 * 순수 코틀린이라 단위 테스트로 규칙을 고정한다.
 *
 * - 초성 19자는 유니코드 한글 음절(`가`~`힣`)의 첫소리 순서와 같다([JAMO]).
 * - 한글이 아닌 글자(영문·숫자·띄어쓰기·문장부호)는 **그 글자 그대로** 초성 줄에 놓는다.
 *   그래서 `일정 관리` 의 초성 줄은 `ㅇㅈ ㅁㄱ` 이고, `ㅇㅈ` 은 앞 낱말에서만 걸린다.
 * - 겹받침·모음은 보지 않는다(`ㅇㅈ` 은 `일정`·`안전`·`완주` 를 모두 찾는다 — 초성 검색의 성질).
 */
object Chosung {

    /** 한글 첫소리 19자 — 유니코드 음절의 초성 인덱스 순서. */
    const val JAMO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"

    private const val SYLLABLE_FIRST = 0xAC00 // 가
    private const val SYLLABLE_LAST = 0xD7A3 // 힣
    private const val MEDIAL_COUNT = 21
    private const val FINAL_COUNT = 28

    /** 검색어 한 낱말이 **자음만**으로 되어 있는가(`ㅇㅈ`, `ㄱ` …). */
    fun isJamo(term: String): Boolean = term.isNotEmpty() && term.all { JAMO.indexOf(it) >= 0 }

    /** 한글 음절이면 그 첫소리, 아니면 null. */
    fun initialOf(ch: Char): Char? {
        val code = ch.code
        if (code < SYLLABLE_FIRST || code > SYLLABLE_LAST) return null
        return JAMO[(code - SYLLABLE_FIRST) / (MEDIAL_COUNT * FINAL_COUNT)]
    }

    /**
     * 글자 하나하나를 초성(한글이 아니면 그 글자)으로 바꾼 줄과,
     * 그 줄의 글자가 **원문 몇 번째 글자**에서 나왔는지([origin]).
     * 둘의 길이는 언제나 같다(1:1).
     */
    data class Mapped(val initials: String, val origin: IntArray)

    fun map(text: String): Mapped {
        val sb = StringBuilder(text.length)
        val origin = IntArray(text.length)
        for (i in text.indices) {
            origin[i] = i
            sb.append(initialOf(text[i]) ?: text[i])
        }
        return Mapped(sb.toString(), origin)
    }

    /**
     * [term](자음만)이 [text] 의 초성 줄에서 나오는 **원문 글자 범위**들(0부터, 끝 포함).
     * 겹치지 않게 앞에서부터 찾는다.
     */
    fun ranges(text: String, term: String): List<IntRange> {
        if (text.isEmpty() || !isJamo(term)) return emptyList()
        val mapped = map(text)
        val out = ArrayList<IntRange>()
        var from = 0
        while (from <= mapped.initials.length - term.length) {
            val at = mapped.initials.indexOf(term, from)
            if (at < 0) break
            out.add(mapped.origin[at]..mapped.origin[at + term.length - 1])
            from = at + term.length
        }
        return out
    }

    fun contains(text: String, term: String): Boolean = ranges(text, term).isNotEmpty()
}
