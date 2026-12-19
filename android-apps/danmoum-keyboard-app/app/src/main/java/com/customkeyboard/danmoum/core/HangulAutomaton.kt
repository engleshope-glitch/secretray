package com.customkeyboard.danmoum.core

/**
 * 한 번의 키 입력 결과를 IME 에 전달하는 편집 지시.
 *
 * - [commit]: 이미 화면에 합성(composing) 중이던 글자를 대신해 확정할 텍스트(없으면 "")
 * - [composing]: 새로 표시할 합성 중 텍스트(없으면 "")
 * - [deleteBeforeCursor]: 합성 중 글자가 없을 때 커서 앞에서 지울 글자 수(보통 1)
 *
 * IME 는 commit 이 있으면 commitText(commit) 로 기존 합성 영역을 대체하고,
 * 이어서 composing 이 있으면 setComposingText(composing) 을 호출한다.
 */
data class Edit(
    val commit: String = "",
    val composing: String = "",
    val deleteBeforeCursor: Int = 0,
) {
    val isNoOp: Boolean get() = commit.isEmpty() && composing.isEmpty() && deleteBeforeCursor == 0
}

/**
 * 삼성/구글 단모음(Danmoum) 자판용 한글 오토마타(순수 Kotlin).
 *
 * - 초성·중성·종성 조합으로 완성형 음절을 만든다.
 * - 겹받침(ㄳㄵㄶㄺㄻㄼㄽㄾㄿㅀㅄ) 조합과 도깨비불(받침이 다음 음절 초성으로 넘어가는 규칙)을 처리한다.
 * - 백스페이스는 자소 단위로 지운다(겹받침·겹모음 분해 포함).
 * - 쌍자음·겹모음은 [mode] 에 따라 다르게 받는다.
 *     · SHIFT / LONG_PRESS: 키보드가 ㄲ·ㅛ 같은 완성 자모를 [inputJamo] 로 직접 보낸다.
 *     · DOUBLE_TAP: 같은 기본 키를 [doubleTapWindowMs] 안에 두 번 누르면
 *       [tapConsonant] / [tapVowel] 이 쌍자음·겹모음으로 바꾼다.
 *   DOUBLE_TAP 모드(기본값)는 삼성 단모음의 연타 규칙을 따른다:
 *     · 받침 자리에서 같은 자음을 연타하면 종성으로 쓸 수 있는 쌍자음(ㄲ·ㅆ)은
 *       받침으로 합쳐진다. '게'+ㅅ+ㅅ='겠', '하'+ㄱ+ㄱ='핚', '이'+ㅅ+ㅅ='있'.
 *       뒤에 모음이 오면 도깨비불로 'ㄲ'/'ㅆ' 전체가 다음 초성으로 넘어가
 *       '게써', '하꾜'가 된다. ('밖'·'닦'처럼 받침 ㄲ 이 필요한 말도 정확히 써진다.)
 *     · 겹받침 뒤에서 그 둘째 자음을 연타하면 겹받침을 둘로 나누고 둘째 자음의
 *       쌍자음을 다음 초성으로 시작한다. '될'(ㄷㅗㅣㄹ)+ㄱ+ㄱ+ㅏ = '될'+'ㄲ'+'ㅏ' = '될까',
 *       '핡'(ㄹ+ㅂ)+ㅂ+ㅂ+ㅜ = '할'+'ㅃ'+'ㅜ' = '할뿐', '앉'(ㄴ+ㅈ)+ㅈ+ㅈ+ㅏ = '안짜'.
 *       (ㄺ+ㄱ→ㄹ+ㄲ, ㄼ+ㅂ→ㄹ+ㅃ, ㄽ+ㅅ→ㄹ+ㅆ, ㄵ+ㅈ→ㄴ+ㅉ, ㄳ+ㅅ→ㄱ+ㅆ, ㅄ+ㅅ→ㅂ+ㅆ)
 *     · 종성이 될 수 없는 ㄸ·ㅃ·ㅉ 는 앞 음절을 확정하고 다음 초성으로 시작한다('아따').
 *     · 그래서 '학교'를 '하'+ㄱ+ㄱ+ㅛ 로 연타하면 '하꾜'가, '읽고'를 '이'+ㄹ+ㄱ+ㄱ+ㅗ 로
 *       연타하면 '일꼬'가 되는 삼성 단모음 특유의 오타가 남는다(길게 누르기·시프트 모드에는 없다).
 *   LONG_PRESS·SHIFT 모드에서는 받침과 다음 자음을 합치지 않아 이 오타가 없다.
 */
class HangulAutomaton(
    var mode: DoubleConsonantMode = DoubleConsonantMode.DOUBLE_TAP,
    var doubleTapWindowMs: Long = 320L,
) {
    private var cho: Char = Hangul.NONE
    private var jung: Char = Hangul.NONE
    private var jong: Char = Hangul.NONE

    private var lastConsonantTap: Char = Hangul.NONE
    private var lastConsonantTapAt: Long = Long.MIN_VALUE
    private var lastVowelTap: Char = Hangul.NONE
    private var lastVowelTapAt: Long = Long.MIN_VALUE
    private var lastWasConsonantTap: Boolean = false
    private var lastWasVowelTap: Boolean = false

    /** 지금 합성 중인 글자가 있는지 */
    val hasComposing: Boolean get() = cho != Hangul.NONE || jung != Hangul.NONE || jong != Hangul.NONE

    /** 지금 합성 중인 텍스트(완성 음절 또는 호환 자모 한 글자) */
    fun composingText(): String = when {
        cho != Hangul.NONE && jung != Hangul.NONE -> Hangul.composeSyllable(cho, jung, jong)
        cho != Hangul.NONE -> cho.toString()
        jung != Hangul.NONE -> jung.toString()
        else -> ""
    }

    /** 합성 중 글자의 초성(없으면 NONE) */
    fun currentInitial(): Char = cho

    /** 합성 중 글자의 중성(없으면 NONE) */
    fun currentVowel(): Char = jung

    /** 합성 중 글자의 종성(없으면 NONE) */
    fun currentFinal(): Char = jong

    /** 아무 편집 없이 합성 상태만 비운다(커서 이동·입력 종료 시). */
    fun reset() {
        clearState()
        clearTapTracking()
    }

    /**
     * 기본 자음 키 한 번 탭. DOUBLE_TAP 모드에서 같은 키를 시간 안에 두 번 누르면 쌍자음(ㄲ 등)이 된다.
     * 받침으로 끝난 음절 뒤에서 같은 자음을 빠르게 누르면 받침을 쌍자음으로 넘겨 '하꾜'가 된다(고전 단모음 동작).
     */
    fun tapConsonant(c: Char, now: Long): Edit {
        val dbl = Hangul.doubleConsonantOf(c)
        val withinWindow = dbl != null &&
            lastWasConsonantTap && lastConsonantTap == c &&
            now >= lastConsonantTapAt && now - lastConsonantTapAt <= doubleTapWindowMs

        if (mode == DoubleConsonantMode.DOUBLE_TAP && withinWindow) {
            val d = dbl!!
            val choOnlySame = cho == c && jung == Hangul.NONE && jong == Hangul.NONE
            val finalSame = cho != Hangul.NONE && jung != Hangul.NONE && jong == c
            val compound = Hangul.splitFinal(jong)
            val compoundFinalSame = cho != Hangul.NONE && jung != Hangul.NONE &&
                compound != null && compound.second == c
            if (choOnlySame) {
                markConsonantTap(c, now)
                cho = d
                return Edit(composing = composingText())
            }
            if (finalSame) {
                markConsonantTap(c, now)
                // 삼성 단모음 연타 규칙: 종성으로 쓸 수 있는 쌍자음(ㄲ·ㅆ)은 받침으로 합친다.
                // '게'+ㅅ+ㅅ='겠', '하'+ㄱ+ㄱ='핚'. 뒤에 모음이 오면 도깨비불이
                // 'ㄲ'·'ㅆ' 전체를 다음 초성으로 넘겨 '게써', '하꾜'가 된다.
                if (Hangul.isValidFinal(d)) {
                    jong = d
                    return Edit(composing = composingText())
                }
                // ㄸ·ㅃ·ㅉ 는 종성이 될 수 없어 앞 음절을 확정하고 새 초성으로 시작한다('아따').
                val committed = Hangul.composeSyllable(cho, jung, Hangul.NONE)
                cho = d
                jung = Hangul.NONE
                jong = Hangul.NONE
                return Edit(commit = committed, composing = composingText())
            }
            if (compoundFinalSame) {
                // 겹받침 뒤에서 그 둘째 자음을 연타한 경우(삼성 단모음 규칙):
                // 겹받침을 둘로 나눠 첫째는 받침으로 남기고, 둘째 자음의 쌍자음을 다음 초성으로 시작한다.
                // '될'(ㄷㅗㅣㄹ) + ㄱ + ㄱ + ㅏ = '될' 확정 + 'ㄲ' 합성 → '될까'
                // '할뿐'(ㄹ+ㅂ 뒤 ㅂ연타) · '안짜'(ㄴ+ㅈ 뒤 ㅈ연타) · '먹싸'(ㄱ+ㅅ 뒤 ㅅ연타) 도 같다.
                markConsonantTap(c, now)
                val committed = Hangul.composeSyllable(cho, jung, compound!!.first)
                cho = d
                jung = Hangul.NONE
                jong = Hangul.NONE
                return Edit(commit = committed, composing = composingText())
            }
        }

        markConsonantTap(c, now)
        return applyConsonant(c)
    }

    /**
     * 기본 모음 키 한 번 탭. 두벌식 겹모음(ㅗ+ㅏ=ㅘ 등)은 언제나 조합되고,
     * DOUBLE_TAP 모드에서 같은 키를 시간 안에 두 번 누르면 겹모음(ㅏ→ㅑ, ㅗ→ㅛ 등)이 된다.
     */
    fun tapVowel(v: Char, now: Long): Edit {
        val dbl = Hangul.doubleVowelOf(v)
        val withinWindow = dbl != null &&
            lastWasVowelTap && lastVowelTap == v &&
            now >= lastVowelTapAt && now - lastVowelTapAt <= doubleTapWindowMs

        lastVowelTap = v
        lastVowelTapAt = now
        lastWasVowelTap = true
        lastWasConsonantTap = false

        if (mode == DoubleConsonantMode.DOUBLE_TAP && withinWindow &&
            jong == Hangul.NONE && jung == v
        ) {
            jung = dbl!!
            return Edit(composing = composingText())
        }
        return applyVowel(v)
    }

    /**
     * 완성 자모를 직접 입력한다(길게 누르기·시프트로 만든 ㄲ, ㅑ, ㅛ 등).
     * 연타 판정 없이 그 자모를 그대로 조합한다.
     */
    fun inputJamo(c: Char): Edit {
        clearTapTracking()
        return when {
            Hangul.isConsonant(c) -> applyConsonant(c)
            Hangul.isVowel(c) -> applyVowel(c)
            else -> inputText(c.toString())
        }
    }

    /** 한글 밖의 글자(영문·숫자·문장부호·공백·이모지 등)를 입력한다. 합성 중이던 글자는 함께 확정된다. */
    fun inputText(text: String): Edit {
        clearTapTracking()
        if (text.isEmpty()) return Edit()
        if (!hasComposing) return Edit(commit = text, composing = "")
        val pending = composingText()
        clearState()
        return Edit(commit = pending + text, composing = "")
    }

    /** 합성 중 글자를 확정한다. 확정할 것이 없으면 빈 편집. */
    fun commitComposing(): Edit {
        val pending = composingText()
        clearState()
        clearTapTracking()
        if (pending.isEmpty()) return Edit()
        return Edit(commit = pending, composing = "")
    }

    /**
     * 백스페이스: 합성 중이면 자소 하나를 지운다.
     * 합성 중인 것이 없으면 [Edit.deleteBeforeCursor] = 1 을 돌려 IME 가 앞 글자를 지우게 한다.
     */
    fun backspace(): Edit {
        clearTapTracking()
        if (!hasComposing) return Edit(deleteBeforeCursor = 1)

        if (jong != Hangul.NONE) {
            val split = Hangul.splitFinal(jong)
            jong = split?.first ?: Hangul.NONE
            return Edit(composing = composingText())
        }
        if (jung != Hangul.NONE) {
            val base = Hangul.baseOfCompoundVowel(jung)
            if (base != null) {
                jung = base
                return Edit(composing = composingText())
            }
            jung = Hangul.NONE
            if (cho == Hangul.NONE) return Edit(composing = "")
            return Edit(composing = composingText())
        }
        // 초성 한 자만 남은 상태
        cho = Hangul.NONE
        return Edit(composing = "")
    }

    // ---- 내부 구현 ----

    private fun applyConsonant(c: Char): Edit {
        if (cho == Hangul.NONE && jung == Hangul.NONE) {
            cho = c
            return Edit(composing = composingText())
        }
        if (cho == Hangul.NONE) {
            // 단독 모음이 합성 중이면 확정하고 새 초성을 시작한다.
            val prev = jung.toString()
            jung = Hangul.NONE
            cho = c
            return Edit(commit = prev, composing = composingText())
        }
        if (jung == Hangul.NONE) {
            // 초성만 있던 상태: 앞 초성을 확정하고 새 초성을 시작한다.
            val prev = cho.toString()
            cho = c
            return Edit(commit = prev, composing = composingText())
        }
        if (jong == Hangul.NONE) {
            if (Hangul.isValidFinal(c)) {
                jong = c
                return Edit(composing = composingText())
            }
            // ㄸ·ㅃ·ㅉ 는 받침이 될 수 없다.
            val prev = composingText()
            cho = c
            jung = Hangul.NONE
            return Edit(commit = prev, composing = composingText())
        }
        // 받침이 이미 있다: 겹받침이 되면 합치고, 아니면 현재 음절을 확정하고 새 음절을 시작한다.
        val combined = Hangul.combineFinal(jong, c)
        if (combined != null) {
            jong = combined
            return Edit(composing = composingText())
        }
        // 홑받침 ㅅ 뒤에 ㅅ/ㅆ 이 오면 받침 ㅆ 으로 합친다('겟'+ㅆ='겠', ㅅ을 느리게 두 번 눌러도 '겠').
        // ㄱ+ㄱ 은 합치지 않는다('먹고'·'학교'처럼 받침 ㄱ 뒤 다음 초성 ㄱ 이 흔하다).
        if (jong == 'ㅅ' && (c == 'ㅅ' || c == 'ㅆ')) {
            jong = 'ㅆ'
            return Edit(composing = composingText())
        }
        val prev = composingText()
        cho = c
        jung = Hangul.NONE
        jong = Hangul.NONE
        return Edit(commit = prev, composing = composingText())
    }

    private fun applyVowel(v: Char): Edit {
        if (cho == Hangul.NONE && jung == Hangul.NONE) {
            jung = v
            return Edit(composing = composingText())
        }
        if (cho != Hangul.NONE && jung == Hangul.NONE) {
            jung = v
            return Edit(composing = composingText())
        }
        if (cho == Hangul.NONE) {
            // 단독 모음끼리: 겹모음이 되면 합치고 아니면 앞 모음을 확정한다.
            val combined = Hangul.combineVowel(jung, v)
            if (combined != null) {
                jung = combined
                return Edit(composing = composingText())
            }
            val prev = jung.toString()
            jung = v
            return Edit(commit = prev, composing = composingText())
        }
        if (jong == Hangul.NONE) {
            val combined = Hangul.combineVowel(jung, v)
            if (combined != null) {
                jung = combined
                return Edit(composing = composingText())
            }
            val prev = composingText()
            cho = Hangul.NONE
            jung = v
            return Edit(commit = prev, composing = composingText())
        }
        // 받침이 있을 때 모음이 오면 도깨비불: 받침(겹받침이면 둘째 자소)이 다음 음절 초성으로 넘어간다.
        val split = Hangul.splitFinal(jong)
        if (split != null) {
            val committed = Hangul.composeSyllable(cho, jung, split.first)
            cho = split.second
            jung = v
            jong = Hangul.NONE
            return Edit(commit = committed, composing = composingText())
        }
        val committed = Hangul.composeSyllable(cho, jung, Hangul.NONE)
        val moved = jong
        cho = moved
        jung = v
        jong = Hangul.NONE
        return Edit(commit = committed, composing = composingText())
    }

    private fun markConsonantTap(c: Char, now: Long) {
        lastConsonantTap = c
        lastConsonantTapAt = now
        lastWasConsonantTap = true
        lastWasVowelTap = false
    }

    private fun clearState() {
        cho = Hangul.NONE
        jung = Hangul.NONE
        jong = Hangul.NONE
    }

    private fun clearTapTracking() {
        lastConsonantTap = Hangul.NONE
        lastConsonantTapAt = Long.MIN_VALUE
        lastVowelTap = Hangul.NONE
        lastVowelTapAt = Long.MIN_VALUE
        lastWasConsonantTap = false
        lastWasVowelTap = false
    }
}
