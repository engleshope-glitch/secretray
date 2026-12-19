package com.customkeyboard.danmoum.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 오토마타를 실제 IME 처럼 편집 결과(commit/composing)까지 누적해 확인하는 테스트 도우미. */
class AutomatonHarness(
    mode: DoubleConsonantMode = DoubleConsonantMode.LONG_PRESS,
    windowMs: Long = 320L,
) {
    val automaton = HangulAutomaton(mode, windowMs)
    private val committed = StringBuilder()
    var now: Long = 0L
        private set
    var lastEdit: Edit = Edit()
        private set

    val fullText: String get() = committed.toString() + automaton.composingText()
    val composing: String get() = automaton.composingText()

    private fun apply(edit: Edit) {
        lastEdit = edit
        if (edit.deleteBeforeCursor > 0) {
            // 호출한 쪽에서 확인한다.
            return
        }
        committed.append(edit.commit)
    }

    /** 기본 자음/모음 키 탭 (dt: 이전 입력으로부터 지난 시간 ms) */
    fun tap(c: Char, dt: Long = 300L): AutomatonHarness {
        now += dt
        val edit = when {
            Hangul.isBaseConsonant(c) -> automaton.tapConsonant(c, now)
            Hangul.isBaseVowel(c) -> automaton.tapVowel(c, now)
            else -> error("기본 자모 키가 아닙니다: $c")
        }
        apply(edit)
        return this
    }

    /** 길게 누르기/시프트로 만든 완성 자모 입력 */
    fun jamo(c: Char, dt: Long = 300L): AutomatonHarness {
        now += dt
        apply(automaton.inputJamo(c))
        return this
    }

    fun text(s: String, dt: Long = 300L): AutomatonHarness {
        now += dt
        apply(automaton.inputText(s))
        return this
    }

    fun backspace(): AutomatonHarness {
        apply(automaton.backspace())
        return this
    }

    fun commit(): AutomatonHarness {
        apply(automaton.commitComposing())
        return this
    }

    fun reset() {
        automaton.reset()
    }

    companion object {
        fun typing(
            sequence: String,
            mode: DoubleConsonantMode = DoubleConsonantMode.LONG_PRESS,
            windowMs: Long = 320L,
            dt: Long = 300L,
        ): String {
            val h = AutomatonHarness(mode, windowMs)
            for (c in sequence) {
                if (Hangul.isBaseConsonant(c) || Hangul.isBaseVowel(c)) {
                    h.tap(c, dt)
                } else if (Hangul.isConsonant(c) || Hangul.isVowel(c)) {
                    h.jamo(c, dt)
                } else {
                    h.text(c.toString(), dt)
                }
            }
            return h.fullText
        }
    }
}

class HangulAutomatonTest {

    // ---- 기본 조합 ----

    @Test
    fun `초성 중성 종성 기본 조합`() {
        assertEquals("가", AutomatonHarness.typing("ㄱㅏ"))
        assertEquals("간", AutomatonHarness.typing("ㄱㅏㄴ"))
        assertEquals("한", AutomatonHarness.typing("ㅎㅏㄴ"))
        assertEquals("글", AutomatonHarness.typing("ㄱㅡㄹ"))
        assertEquals("사람", AutomatonHarness.typing("ㅅㅏㄹㅏㅁ"))
        assertEquals("한국어", AutomatonHarness.typing("ㅎㅏㄴㄱㅜㄱㅇㅓ"))
    }

    @Test
    fun `모든 초성 중성 음절 조합이 유니코드 순서와 일치한다`() {
        for ((ci, cho) in Hangul.CHOSEONG.withIndex()) {
            for ((ji, jung) in Hangul.JUNGSEONG.withIndex()) {
                val expected = (0xAC00 + (ci * 21 + ji) * 28).toChar().toString()
                assertEquals("초성 $cho 중성 $jung", expected, Hangul.composeSyllable(cho, jung))
            }
        }
    }

    @Test
    fun `모든 종성 조합이 유니코드 순서와 일치한다`() {
        for (fi in 1 until Hangul.JONGSEONG.size) {
            val jong = Hangul.JONGSEONG[fi]
            val expected = (0xAC00 + fi).toChar().toString() // ㄱ+ㅏ 기준: 가=0xAC00, 각=0xAC01 ...
            assertEquals("종성 $jong", expected, Hangul.composeSyllable('ㄱ', 'ㅏ', jong))
        }
    }

    @Test
    fun `모음으로 시작하는 단독 자모를 만들 수 있다`() {
        val h = AutomatonHarness()
        h.tap('ㅏ')
        assertEquals("ㅏ", h.fullText)
        assertTrue(h.automaton.hasComposing)
        h.tap('ㄱ')
        assertEquals("ㅏㄱ", h.fullText)
    }

    // ---- 쌍자음·겹모음 (길게 누르기/시프트 완성 자모 입력) ----

    @Test
    fun `쌍자음 초성이 정확히 조합된다`() {
        assertEquals("까", AutomatonHarness.typing("ㄲㅏ"))
        assertEquals("따", AutomatonHarness.typing("ㄸㅏ"))
        assertEquals("빠", AutomatonHarness.typing("ㅃㅏ"))
        assertEquals("싸", AutomatonHarness.typing("ㅆㅏ"))
        assertEquals("짜", AutomatonHarness.typing("ㅉㅏ"))
    }

    @Test
    fun `겹모음 완성 자모가 정확히 조합된다`() {
        assertEquals("갸", AutomatonHarness.typing("ㄱㅑ"))
        assertEquals("겨", AutomatonHarness.typing("ㄱㅕ"))
        assertEquals("교", AutomatonHarness.typing("ㄱㅛ"))
        assertEquals("규", AutomatonHarness.typing("ㄱㅠ"))
        assertEquals("걔", AutomatonHarness.typing("ㄱㅒ"))
        assertEquals("계", AutomatonHarness.typing("ㄱㅖ"))
    }

    @Test
    fun `쌍자음 받침은 ㄲ 과 ㅆ 만 허용되고 ㄸ ㅃ ㅉ 는 다음 음절 초성이 된다`() {
        assertEquals("밖", AutomatonHarness.typing("ㅂㅏㄲ"))
        assertEquals("있", AutomatonHarness.typing("ㅇㅣㅆ"))
        // ㄸ은 받침이 될 수 없어 앞 음절이 확정되고 새 초성이 된다.
        val h = AutomatonHarness()
        h.tap('ㄱ').tap('ㅏ').jamo('ㄸ')
        assertEquals("가ㄸ", h.fullText)
        assertEquals('ㄸ', h.automaton.currentInitial())
        // 이어서 모음을 치면 새 음절이 완성된다.
        h.tap('ㅏ')
        assertEquals("가따", h.fullText)
    }

    @Test
    fun `겹받침 조합이 모두 정확하다`() {
        assertEquals("닭", AutomatonHarness.typing("ㄷㅏㄹㄱ"))
        assertEquals("삶", AutomatonHarness.typing("ㅅㅏㄹㅁ"))
        assertEquals("값", AutomatonHarness.typing("ㄱㅏㅂㅅ"))
        assertEquals("앉", AutomatonHarness.typing("ㅇㅏㄴㅈ"))
        assertEquals("많", AutomatonHarness.typing("ㅁㅏㄴㅎ"))
        assertEquals("읊", AutomatonHarness.typing("ㅇㅡㄹㅍ"))
        assertEquals("핥", AutomatonHarness.typing("ㅎㅏㄹㅌ"))
        assertEquals("곬", AutomatonHarness.typing("ㄱㅗㄹㅅ"))
        assertEquals("넓", AutomatonHarness.typing("ㄴㅓㄹㅂ"))
        assertEquals("싫", AutomatonHarness.typing("ㅅㅣㄹㅎ"))
        assertEquals("옳", AutomatonHarness.typing("ㅇㅗㄹㅎ"))
        assertEquals("않", AutomatonHarness.typing("ㅇㅏㄴㅎ"))
        assertEquals("짧", AutomatonHarness.typing("ㅉㅏㄹㅂ"))
    }

    @Test
    fun `겹받침이 되지 않는 조합은 앞 음절을 확정하고 새 음절을 시작한다`() {
        val h = AutomatonHarness()
        h.tap('ㄱ').tap('ㅏ').tap('ㄱ').tap('ㅁ')
        assertEquals("각ㅁ", h.fullText)
    }

    @Test
    fun `겹받침 조합표가 정확하다`() {
        assertEquals('ㄳ', Hangul.combineFinal('ㄱ', 'ㅅ'))
        assertEquals('ㄵ', Hangul.combineFinal('ㄴ', 'ㅈ'))
        assertEquals('ㄶ', Hangul.combineFinal('ㄴ', 'ㅎ'))
        assertEquals('ㄺ', Hangul.combineFinal('ㄹ', 'ㄱ'))
        assertEquals('ㄻ', Hangul.combineFinal('ㄹ', 'ㅁ'))
        assertEquals('ㄼ', Hangul.combineFinal('ㄹ', 'ㅂ'))
        assertEquals('ㄽ', Hangul.combineFinal('ㄹ', 'ㅅ'))
        assertEquals('ㄾ', Hangul.combineFinal('ㄹ', 'ㅌ'))
        assertEquals('ㄿ', Hangul.combineFinal('ㄹ', 'ㅍ'))
        assertEquals('ㅀ', Hangul.combineFinal('ㄹ', 'ㅎ'))
        assertEquals('ㅄ', Hangul.combineFinal('ㅂ', 'ㅅ'))
        assertEquals(null, Hangul.combineFinal('ㅇ', 'ㄱ'))
        assertEquals(null, Hangul.combineFinal('ㄱ', 'ㄴ'))
    }

    // ---- 겹모음(두벌식 표준 조합) ----

    @Test
    fun `두벌식 겹모음이 정확히 조합된다`() {
        assertEquals("와", AutomatonHarness.typing("ㅇㅗㅏ"))
        assertEquals("왜", AutomatonHarness.typing("ㅇㅗㅐ"))
        assertEquals("외", AutomatonHarness.typing("ㅇㅗㅣ"))
        assertEquals("워", AutomatonHarness.typing("ㅇㅜㅓ"))
        assertEquals("웨", AutomatonHarness.typing("ㅇㅜㅔ"))
        assertEquals("위", AutomatonHarness.typing("ㅇㅜㅣ"))
        assertEquals("의", AutomatonHarness.typing("ㅇㅡㅣ"))
        assertEquals("과", AutomatonHarness.typing("ㄱㅗㅏ"))
        assertEquals("원", AutomatonHarness.typing("ㅇㅜㅓㄴ"))
        assertEquals("귀", AutomatonHarness.typing("ㄱㅜㅣ"))
    }

    @Test
    fun `겹모음이 되지 않는 모음 연속은 앞 음절을 확정한다`() {
        val h = AutomatonHarness()
        h.tap('ㄱ').tap('ㅏ').tap('ㅓ')
        assertEquals("가ㅓ", h.fullText)
        assertEquals(Hangul.NONE, h.automaton.currentInitial())
        assertEquals('ㅓ', h.automaton.currentVowel())
    }

    // ---- 도깨비불 ----

    @Test
    fun `받침 뒤 모음이 오면 도깨비불로 받침이 다음 초성으로 넘어간다`() {
        assertEquals("가가", AutomatonHarness.typing("ㄱㅏㄱㅏ"))
        assertEquals("갑사", AutomatonHarness.typing("ㄱㅏㅂㅅㅏ"))
        assertEquals("달가", AutomatonHarness.typing("ㄷㅏㄹㄱㅏ"))
        assertEquals("안자", AutomatonHarness.typing("ㅇㅏㄴㅈㅏ"))
        assertEquals("만하", AutomatonHarness.typing("ㅁㅏㄴㅎㅏ"))
        assertEquals("이써", AutomatonHarness.typing("ㅇㅣㅆㅓ"))
        assertEquals("꼬치", AutomatonHarness.typing("ㄲㅗㅊㅣ"))
        assertEquals("바까", AutomatonHarness.typing("ㅂㅏㄲㅏ"))
        assertEquals("일거", AutomatonHarness.typing("ㅇㅣㄹㄱㅓ"))
        assertEquals("가간", AutomatonHarness.typing("ㄱㅏㄱㅏㄴ"))
    }

    @Test
    fun `도깨비불 편집은 이전 음절을 확정하고 새 합성 음절을 만든다`() {
        val h = AutomatonHarness()
        h.tap('ㄱ').tap('ㅏ').tap('ㄱ')
        assertEquals("각", h.fullText)
        h.tap('ㅏ')
        assertEquals("가가", h.fullText)
        // 마지막 편집은 확정 "가" + 새 합성 "가" 형태여야 IME 가 그대로 적용할 수 있다.
        assertEquals("가", h.lastEdit.commit)
        assertEquals("가", h.lastEdit.composing)
        assertEquals("가", h.composing)
    }

    // ---- 쌍자음·겹모음 두 번 탭 모드 ----

    @Test
    fun `두 번 탭 모드에서 같은 자음을 빠르게 두 번 누르면 쌍자음이 된다`() {
        val h = AutomatonHarness(DoubleConsonantMode.DOUBLE_TAP)
        h.tap('ㄱ', 100).tap('ㄱ', 100).tap('ㅏ', 100)
        assertEquals("까", h.fullText)
    }

    @Test
    fun `두 번 탭 모드에서 시간이 지나면 쌍자음이 되지 않는다`() {
        val h = AutomatonHarness(DoubleConsonantMode.DOUBLE_TAP, windowMs = 280)
        h.tap('ㄱ', 100).tap('ㄱ', 400).tap('ㅏ', 300)
        assertEquals("ㄱ가", h.fullText)
    }

    @Test
    fun `두 번 탭 모드에서 같은 모음을 빠르게 두 번 누르면 겹모음이 된다`() {
        assertEquals("갸", AutomatonHarness.typing("ㄱㅏㅏ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
        assertEquals("겨", AutomatonHarness.typing("ㄱㅓㅓ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
        assertEquals("요", AutomatonHarness.typing("ㅇㅗㅗ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
        assertEquals("유", AutomatonHarness.typing("ㅇㅜㅜ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
        assertEquals("걔", AutomatonHarness.typing("ㄱㅐㅐ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
        assertEquals("계", AutomatonHarness.typing("ㄱㅔㅔ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
    }

    @Test
    fun `두 번 탭 모드에서 느린 같은 모음은 합쳐지지 않는다`() {
        val h = AutomatonHarness(DoubleConsonantMode.DOUBLE_TAP, windowMs = 280)
        h.tap('ㄱ', 100).tap('ㅏ', 100).tap('ㅏ', 500)
        assertEquals("가ㅏ", h.fullText)
    }

    @Test
    fun `두 번 탭 모드에서는 받침 뒤 같은 자음을 빠르게 치면 쌍자음으로 합쳐진다 - 고전 단모음 하꾜 오타`() {
        val h = AutomatonHarness(DoubleConsonantMode.DOUBLE_TAP, windowMs = 280)
        h.tap('ㅎ').tap('ㅏ').tap('ㄱ')
        // '학교'의 ㄱ(받침)과 ㄱ(초성)을 빠르게: 하 + ㄲ
        h.tap('ㄱ', 80).tap('ㅗ', 100).tap('ㅗ', 80)
        assertEquals("하꾜", h.fullText)
    }

    @Test
    fun `길게 누르기 모드에서는 학교가 오타 없이 입력된다`() {
        val h = AutomatonHarness(DoubleConsonantMode.LONG_PRESS)
        h.tap('ㅎ').tap('ㅏ').tap('ㄱ')
        h.tap('ㄱ', 80) // 받침 뒤 같은 자음 연타 -> 합치지 않음
        h.jamo('ㅛ', 100)
        assertEquals("학교", h.fullText)
    }

    @Test
    fun `길게 누르기 모드에서는 같은 자음 연타가 쌍자음이 되지 않는다`() {
        val h = AutomatonHarness(DoubleConsonantMode.LONG_PRESS)
        h.tap('ㄱ', 100).tap('ㄱ', 80).tap('ㅏ', 100)
        assertEquals("ㄱ가", h.fullText)
    }

    @Test
    fun `두 번 탭 모드에서 가까 입력이 가능하다`() {
        // ㄱ ㅏ ㄱ ㄱ ㅏ : '가' 뒤 ㄱ(받침) + ㄱ(연타) -> ㄲ 이 다음 초성으로
        val h = AutomatonHarness(DoubleConsonantMode.DOUBLE_TAP, windowMs = 280)
        h.tap('ㄱ').tap('ㅏ').tap('ㄱ').tap('ㄱ', 90).tap('ㅏ', 100)
        assertEquals("가까", h.fullText)
    }

    @Test
    fun `시프트 모드는 완성 자모를 직접 받아 쌍자음과 겹모음을 만든다`() {
        val h = AutomatonHarness(DoubleConsonantMode.SHIFT)
        h.jamo('ㄲ').tap('ㅏ').jamo('ㄲ').tap('ㅏ')
        assertEquals("까까", h.fullText)
        val h2 = AutomatonHarness(DoubleConsonantMode.SHIFT)
        h2.tap('ㅎ').tap('ㅏ').tap('ㄱ').tap('ㄱ', 60).jamo('ㅛ', 60)
        assertEquals("학교", h2.fullText)
    }

    // ---- 백스페이스(자소 단위) ----

    @Test
    fun `백스페이스는 자소 단위로 지운다`() {
        val h = AutomatonHarness()
        h.tap('ㄱ').tap('ㅏ').tap('ㄴ')
        assertEquals("간", h.fullText)
        h.backspace()
        assertEquals("가", h.fullText)
        h.backspace()
        assertEquals("ㄱ", h.fullText)
        h.backspace()
        assertEquals("", h.fullText)
        assertFalse(h.automaton.hasComposing)
        // 합성 중인 것이 없으면 커서 앞 글자 삭제를 요청한다.
        h.backspace()
        assertEquals(1, h.lastEdit.deleteBeforeCursor)
    }

    @Test
    fun `백스페이스는 겹받침을 한 자소씩 푼다`() {
        val h = AutomatonHarness()
        h.tap('ㄱ').tap('ㅏ').tap('ㅂ').tap('ㅅ')
        assertEquals("값", h.fullText)
        h.backspace()
        assertEquals("갑", h.fullText)
        h.backspace()
        assertEquals("가", h.fullText)
        h.backspace()
        assertEquals("ㄱ", h.fullText)

        val h2 = AutomatonHarness()
        h2.tap('ㄷ').tap('ㅏ').tap('ㄹ').tap('ㄱ')
        assertEquals("닭", h2.fullText)
        h2.backspace()
        assertEquals("달", h2.fullText)
    }

    @Test
    fun `백스페이스는 겹모음을 기본 모음으로 되돌린다`() {
        val h = AutomatonHarness()
        h.tap('ㄱ').tap('ㅗ').tap('ㅏ')
        assertEquals("과", h.fullText)
        h.backspace()
        assertEquals("고", h.fullText)
        h.backspace()
        assertEquals("ㄱ", h.fullText)

        val h2 = AutomatonHarness()
        h2.tap('ㅇ').tap('ㅗ').tap('ㅐ')
        assertEquals("왜", h2.fullText)
        h2.backspace()
        assertEquals("오", h2.fullText)

        val h3 = AutomatonHarness(DoubleConsonantMode.DOUBLE_TAP)
        h3.tap('ㄱ').tap('ㅏ').tap('ㅏ', 100)
        assertEquals("갸", h3.fullText)
        h3.backspace()
        assertEquals("가", h3.fullText)
    }

    @Test
    fun `쌍자음 초성 백스페이스`() {
        val h = AutomatonHarness()
        h.jamo('ㄲ').tap('ㅏ')
        assertEquals("까", h.fullText)
        h.backspace()
        assertEquals("ㄲ", h.fullText)
        h.backspace()
        assertEquals("", h.fullText)
    }

    @Test
    fun `홑받침 ㅆ 백스페이스는 통째로 지운다`() {
        val h = AutomatonHarness()
        h.tap('ㅇ').tap('ㅣ').jamo('ㅆ')
        assertEquals("있", h.fullText)
        h.backspace()
        assertEquals("이", h.fullText)
    }

    // ---- 문장·공백·부호·확정 ----

    @Test
    fun `문장 안녕하세요 를 길게 누르기 모드로 입력한다`() {
        assertEquals("안녕하세요", AutomatonHarness.typing("ㅇㅏㄴㄴㅕㅇㅎㅏㅅㅔㅇㅛ"))
    }

    @Test
    fun `문장 안녕하세요 를 두 번 탭 모드로 입력한다`() {
        val h = AutomatonHarness(DoubleConsonantMode.DOUBLE_TAP, windowMs = 280)
        h.tap('ㅇ').tap('ㅏ').tap('ㄴ').tap('ㄴ')
        h.tap('ㅓ', 100).tap('ㅓ', 100)
        h.tap('ㅇ')
        h.tap('ㅎ').tap('ㅏ').tap('ㅅ').tap('ㅔ').tap('ㅇ')
        h.tap('ㅗ').tap('ㅗ', 90)
        assertEquals("안녕하세요", h.fullText)
    }

    @Test
    fun `공백과 문장부호는 합성 중 글자를 확정하고 뒤에 붙는다`() {
        val h = AutomatonHarness()
        h.tap('ㄱ').tap('ㅏ').tap('ㄴ')
        h.text(" ")
        assertEquals("간 ", h.fullText)
        assertEquals("", h.composing)
        assertFalse(h.automaton.hasComposing)

        val h2 = AutomatonHarness()
        h2.tap('ㄱ').tap('ㅏ').tap('ㄴ').text("?")
        assertEquals("간?", h2.fullText)

        val h3 = AutomatonHarness()
        h3.tap('ㄱ').tap('ㅏ').text("😀")
        assertEquals("가😀", h3.fullText)
    }

    @Test
    fun `홑자음 뒤 공백도 자연스럽게 확정된다`() {
        val h = AutomatonHarness()
        h.tap('ㄱ').text(" ")
        assertEquals("ㄱ ", h.fullText)
    }

    @Test
    fun `commitComposing 은 합성 중 글자를 확정만 한다`() {
        val h = AutomatonHarness()
        h.tap('ㄱ').tap('ㅏ').tap('ㄴ')
        h.commit()
        assertEquals("간", h.fullText)
        assertEquals("", h.composing)
        assertFalse(h.automaton.hasComposing)
        // 확정할 것이 없으면 빈 편집
        h.commit()
        assertTrue(h.lastEdit.isNoOp)
    }

    @Test
    fun `reset 은 편집 없이 상태만 비운다`() {
        val h = AutomatonHarness()
        h.tap('ㄱ').tap('ㅏ')
        assertEquals("가", h.fullText)
        h.reset()
        assertEquals("", h.composing)
        assertFalse(h.automaton.hasComposing)
        h.tap('ㄴ').tap('ㅏ')
        assertEquals("나", h.fullText)
    }

    @Test
    fun `연속된 같은 받침과 초성은 새 음절로 이어진다`() {
        assertEquals("먹고", AutomatonHarness.typing("ㅁㅓㄱㄱㅗ"))
        assertEquals("각각", AutomatonHarness.typing("ㄱㅏㄱㄱㅏㄱ"))
        assertEquals("학교", AutomatonHarness.typing("ㅎㅏㄱㄱㅛ"))
    }

    @Test
    fun `겹모음 뒤 받침 조합`() {
        assertEquals("광", AutomatonHarness.typing("ㄱㅗㅏㅇ"))
        assertEquals("원", AutomatonHarness.typing("ㅇㅜㅓㄴ"))
        assertEquals("의사", AutomatonHarness.typing("ㅇㅡㅣㅅㅏ"))
    }

    // ---- 받침 쌍자음(ㄲ·ㅆ) 연타 규칙 (v1.0.2 ㅆ 입력·삭제 오류 수정) ----

    @Test
    fun `겠 은 세 가지 입력 모드 모두에서 정확히 조합된다`() {
        // 길게 누르기·시프트: 완성 자모 ㅆ 을 inputJamo 로 받아 종성으로 조합
        assertEquals("겠", AutomatonHarness.typing("ㄱㅔㅆ", DoubleConsonantMode.LONG_PRESS))
        assertEquals("겠", AutomatonHarness.typing("ㄱㅔㅆ", DoubleConsonantMode.SHIFT))
        // 두 번 탭: 받침 ㅅ 뒤 ㅅ 연타는 초성으로 쪼개지 않고 종성 ㅆ 으로 합쳐진다
        assertEquals("겠", AutomatonHarness.typing("ㄱㅔㅅㅅ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
    }

    @Test
    fun `있 었 갔 쎘 이 세 가지 입력 모드 모두에서 정확히 조합된다`() {
        for (mode in DoubleConsonantMode.entries) {
            val dt = if (mode == DoubleConsonantMode.DOUBLE_TAP) 100L else 300L
            val doubleTap = mode == DoubleConsonantMode.DOUBLE_TAP
            fun ss(base: String): String = if (doubleTap) base + "ㅅㅅ" else base + "ㅆ"
            assertEquals("모드 $mode 있", "있", AutomatonHarness.typing(ss("ㅇㅣ"), mode, dt = dt))
            assertEquals("모드 $mode 었", "었", AutomatonHarness.typing(ss("ㅇㅓ"), mode, dt = dt))
            assertEquals("모드 $mode 갔", "갔", AutomatonHarness.typing(ss("ㄱㅏ"), mode, dt = dt))
            val 쎘 = if (doubleTap) "ㅅㅅㅔㅅㅅ" else "ㅆㅔㅆ"
            assertEquals("모드 $mode 쎘", "쎘", AutomatonHarness.typing(쎘, mode, dt = dt))
        }
    }

    @Test
    fun `두 번 탭 모드에서 받침 ㅆ 뒤 모음은 도깨비불로 넘어간다`() {
        assertEquals("게써", AutomatonHarness.typing("ㄱㅔㅅㅅㅓ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
        assertEquals("이써", AutomatonHarness.typing("ㅇㅣㅅㅅㅓ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
        assertEquals("갔어", AutomatonHarness.typing("ㄱㅏㅅㅅㅇㅓ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
        assertEquals("했어", AutomatonHarness.typing("ㅎㅐㅅㅅㅇㅓ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
    }

    @Test
    fun `두 번 탭 모드에서 받침 ㅆ 뒤 자음은 겠고 처럼 이어진다`() {
        assertEquals("겠다", AutomatonHarness.typing("ㄱㅔㅅㅅㄷㅏ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
        assertEquals("겠고", AutomatonHarness.typing("ㄱㅔㅅㅅㄱㅗ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
        assertEquals("있어", AutomatonHarness.typing("ㅇㅣㅅㅅㅇㅓ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
    }

    @Test
    fun `두 번 탭 모드에서 받침 ㄲ 도 종성으로 합쳐진다`() {
        assertEquals("밖", AutomatonHarness.typing("ㅂㅏㄱㄱ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
        assertEquals("닦", AutomatonHarness.typing("ㄷㅏㄱㄱ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
        assertEquals("꺾", AutomatonHarness.typing("ㄱㄱㅓㄱㄱ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
        assertEquals("밖에", AutomatonHarness.typing("ㅂㅏㄱㄱㅇㅔ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
        // 받침 ㄲ 뒤 모음은 'ㄲ' 전체가 도깨비불로 넘어간다
        assertEquals("바까", AutomatonHarness.typing("ㅂㅏㄱㄱㅏ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
    }

    @Test
    fun `두 번 탭 모드에서 종성이 될 수 없는 ㄸㅃㅉ 는 다음 초성으로 분리된다`() {
        assertEquals("아따", AutomatonHarness.typing("ㅇㅏㄷㄷㅏ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
        assertEquals("아빠", AutomatonHarness.typing("ㅇㅏㅂㅂㅏ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
        assertEquals("아짜", AutomatonHarness.typing("ㅇㅏㅈㅈㅏ", DoubleConsonantMode.DOUBLE_TAP, dt = 100))
    }

    @Test
    fun `길게 누르기 모드에서 ㅅ을 느리게 두 번 눌러도 받침 ㅆ 으로 합쳐진다`() {
        // 키보드에서 ㅅ 탭 후 길게 누르기(또는 시프트+ㅅ)로 ㅆ 을 보내는 흐름도 겠 이 된다
        val h = AutomatonHarness(DoubleConsonantMode.LONG_PRESS)
        h.tap('ㄱ').tap('ㅔ').tap('ㅅ').jamo('ㅆ')
        assertEquals("겠", h.fullText)
        // 두 번 탭 모드에서도 인식 간격을 넘긴 ㅅ 두 번은 받침 ㅆ 으로 합쳐진다
        val h2 = AutomatonHarness(DoubleConsonantMode.DOUBLE_TAP, windowMs = 280)
        h2.tap('ㄱ').tap('ㅔ').tap('ㅅ', 400).tap('ㅅ', 400)
        assertEquals("겠", h2.fullText)
    }

    @Test
    fun `받침 ㅆ 을 백스페이스로 지운다 - 세 가지 모드 모두`() {
        for ((mode, dt) in listOf(
            DoubleConsonantMode.LONG_PRESS to 300L,
            DoubleConsonantMode.SHIFT to 300L,
            DoubleConsonantMode.DOUBLE_TAP to 100L,
        )) {
            val h = AutomatonHarness(mode)
            if (mode == DoubleConsonantMode.DOUBLE_TAP) {
                h.tap('ㄱ', dt).tap('ㅔ', dt).tap('ㅅ', dt).tap('ㅅ', dt)
            } else {
                h.tap('ㄱ', dt).tap('ㅔ', dt).jamo('ㅆ', dt)
            }
            assertEquals("모드 $mode 겠", "겠", h.fullText)
            h.backspace()
            assertEquals("모드 $mode 1차", "게", h.fullText)
            h.backspace()
            assertEquals("모드 $mode 2차", "ㄱ", h.fullText)
            h.backspace()
            assertEquals("모드 $mode 3차", "", h.fullText)
            assertFalse("모드 $mode 합성 비어 있음", h.automaton.hasComposing)
            h.backspace()
            assertEquals("모드 $mode 합성 밖 삭제 요청", 1, h.lastEdit.deleteBeforeCursor)
        }
    }

    @Test
    fun `두 번 탭 모드에서 있 의 ㅆ 받침을 백스페이스로 지운다`() {
        val h = AutomatonHarness(DoubleConsonantMode.DOUBLE_TAP, windowMs = 280)
        h.tap('ㅇ', 100).tap('ㅣ', 100).tap('ㅅ', 100).tap('ㅅ', 100)
        assertEquals("있", h.fullText)
        h.backspace()
        assertEquals("이", h.fullText)
        h.backspace()
        assertEquals("ㅇ", h.fullText)
        h.backspace()
        assertEquals("", h.fullText)
        assertFalse(h.automaton.hasComposing)
    }

    // ---- 겹받침 뒤 둘째 자음 연타 (v1.0.3 '될까' 수정) ----

    @Test
    fun `겹받침 뒤 둘째 자음을 연타하면 겹받침을 나누고 쌍자음을 다음 초성으로 시작한다 - 될까`() {
        val h = AutomatonHarness(DoubleConsonantMode.DOUBLE_TAP)
        h.tap('ㄷ').tap('ㅗ').tap('ㅣ').tap('ㄹ').tap('ㄱ')
        assertEquals("됡", h.fullText)
        assertEquals("됡", h.composing)
        h.tap('ㄱ', 100)
        // 'ㄺ' 을 'ㄹ' 로 남기고 'ㄲ' 을 새 초성으로 시작한다.
        assertEquals("될", h.lastEdit.commit)
        assertEquals("ㄲ", h.lastEdit.composing)
        assertEquals("될ㄲ", h.fullText)
        h.tap('ㅏ', 100)
        assertEquals("될까", h.fullText)
    }

    @Test
    fun `겹받침별 둘째 자음 연타가 모두 올바른 쌍자음으로 나뉜다 - ㄺ ㄼ ㄽ ㄵ ㄳ ㅄ`() {
        val tap = DoubleConsonantMode.DOUBLE_TAP
        // ㄺ + ㄱ 연타 -> ㄹ + ㄲ
        assertEquals("될까", AutomatonHarness.typing("ㄷㅗㅣㄹㄱㄱㅏ", tap, dt = 100))
        assertEquals("할까", AutomatonHarness.typing("ㅎㅏㄹㄱㄱㅏ", tap, dt = 100))
        assertEquals("갈까", AutomatonHarness.typing("ㄱㅏㄹㄱㄱㅏ", tap, dt = 100))
        assertEquals("볼까", AutomatonHarness.typing("ㅂㅗㄹㄱㄱㅏ", tap, dt = 100))
        assertEquals("살까", AutomatonHarness.typing("ㅅㅏㄹㄱㄱㅏ", tap, dt = 100))
        assertEquals("할께", AutomatonHarness.typing("ㅎㅏㄹㄱㄱㅔ", tap, dt = 100))
        // ㄼ + ㅂ 연타 -> ㄹ + ㅃ
        assertEquals("할뿐", AutomatonHarness.typing("ㅎㅏㄹㅂㅂㅜㄴ", tap, dt = 100))
        assertEquals("말뿐", AutomatonHarness.typing("ㅁㅏㄹㅂㅂㅜㄴ", tap, dt = 100))
        // ㄽ + ㅅ 연타 -> ㄹ + ㅆ
        assertEquals("할쏘", AutomatonHarness.typing("ㅎㅏㄹㅅㅅㅗ", tap, dt = 100))
        // ㄵ + ㅈ 연타 -> ㄴ + ㅉ
        assertEquals("안짜", AutomatonHarness.typing("ㅇㅏㄴㅈㅈㅏ", tap, dt = 100))
        assertEquals("만짜", AutomatonHarness.typing("ㅁㅏㄴㅈㅈㅏ", tap, dt = 100))
        // ㄳ + ㅅ 연타 -> ㄱ + ㅆ
        assertEquals("먹싸", AutomatonHarness.typing("ㅁㅓㄱㅅㅅㅏ", tap, dt = 100))
        assertEquals("국싼", AutomatonHarness.typing("ㄱㅜㄱㅅㅅㅏㄴ", tap, dt = 100))
        // ㅄ + ㅅ 연타 -> ㅂ + ㅆ
        assertEquals("갑싸", AutomatonHarness.typing("ㄱㅏㅂㅅㅅㅏ", tap, dt = 100))
    }

    @Test
    fun `겹받침 뒤 둘째 자음을 연타 간격 밖에서 치면 겹받침을 그대로 두고 새 음절을 시작한다`() {
        // '됡' 다음 ㄱ 을 느리게(400ms) 치면 됡가 (삼성 단모음에서도 연타로만 '될까'가 된다)
        val h = AutomatonHarness(DoubleConsonantMode.DOUBLE_TAP)
        h.tap('ㄷ').tap('ㅗ').tap('ㅣ').tap('ㄹ').tap('ㄱ')
        h.tap('ㄱ', 400)
        h.tap('ㅏ', 100)
        assertEquals("됡가", h.fullText)
        // '닭과' 를 천천히 치면 닭과
        val h2 = AutomatonHarness(DoubleConsonantMode.DOUBLE_TAP)
        h2.tap('ㄷ').tap('ㅏ').tap('ㄹ').tap('ㄱ')
        h2.tap('ㄱ', 400)
        h2.tap('ㅗ', 100).tap('ㅏ', 100)
        assertEquals("닭과", h2.fullText)
        // '읽고' 를 천천히 치면 읽고
        val h3 = AutomatonHarness(DoubleConsonantMode.DOUBLE_TAP)
        h3.tap('ㅇ').tap('ㅣ').tap('ㄹ').tap('ㄱ')
        h3.tap('ㄱ', 400)
        h3.tap('ㅗ', 100)
        assertEquals("읽고", h3.fullText)
    }

    @Test
    fun `둘째 자음이 쌍자음이 없는 겹받침은 연타해도 나뉘지 않는다`() {
        val tap = DoubleConsonantMode.DOUBLE_TAP
        assertEquals("많다", AutomatonHarness.typing("ㅁㅏㄴㅎㄷㅏ", tap, dt = 100))
        assertEquals("삶다", AutomatonHarness.typing("ㅅㅏㄹㅁㄷㅏ", tap, dt = 100))
        assertEquals("핥다", AutomatonHarness.typing("ㅎㅏㄹㅌㄷㅏ", tap, dt = 100))
    }

    @Test
    fun `겹받침 연타 규칙은 길게 누르기와 시프트 모드에서는 작동하지 않는다`() {
        // 길게 누르기: ㄷㅗㅣㄹ + 길게 ㄲ + ㅏ = 될까 (첫 ㄱ 탭 없이 바로 ㄲ)
        val longPress = AutomatonHarness(DoubleConsonantMode.LONG_PRESS)
        longPress.tap('ㄷ').tap('ㅗ').tap('ㅣ').tap('ㄹ').jamo('ㄲ')
        longPress.tap('ㅏ')
        assertEquals("될까", longPress.fullText)
        // 길게 누르기: 받침 ㄹ 뒤 ㄱ 탭(됡) 후 ㄲ 을 보내면 됡까 로 남는다(연타 규칙 없음)
        val h = AutomatonHarness(DoubleConsonantMode.LONG_PRESS)
        h.tap('ㄷ').tap('ㅗ').tap('ㅣ').tap('ㄹ').tap('ㄱ').tap('ㄱ', 60).jamo('ㅏ', 60)
        assertEquals("됡가", h.fullText)
        // 시프트: ㄷㅗㅣㄹ + ㄲ + ㅏ = 될까
        val shift = AutomatonHarness(DoubleConsonantMode.SHIFT)
        shift.tap('ㄷ').tap('ㅗ').tap('ㅣ').tap('ㄹ').jamo('ㄲ').tap('ㅏ')
        assertEquals("될까", shift.fullText)
    }

    @Test
    fun `겹받침 연타 규칙 뒤 이어 치는 말도 자연스럽게 이어진다`() {
        val tap = DoubleConsonantMode.DOUBLE_TAP
        assertEquals("있을까", AutomatonHarness.typing("ㅇㅣㅅㅅㅇㅡㄹㄱㄱㅏ", tap, dt = 100))
        assertEquals("없을까", AutomatonHarness.typing("ㅇㅓㅂㅅㅇㅡㄹㄱㄱㅏ", tap, dt = 100))
        assertEquals("안될까", AutomatonHarness.typing("ㅇㅏㄴㄷㅗㅣㄹㄱㄱㅏ", tap, dt = 100))
        assertEquals("할까요", AutomatonHarness.typing("ㅎㅏㄹㄱㄱㅏㅇㅗㅗ", tap, dt = 100))
        assertEquals("될까요", AutomatonHarness.typing("ㄷㅗㅣㄹㄱㄱㅏㅇㅗㅗ", tap, dt = 100))
    }

    // ---- v1.0.3 전수 점검: 백스페이스 분해·모음 연타·연타 추적 ----

    @Test
    fun `됡 백스페이스는 될 되 도 ㄷ 으로 차례로 풀린다`() {
        val h = AutomatonHarness(DoubleConsonantMode.DOUBLE_TAP)
        for (c in "ㄷㅗㅣㄹㄱ") h.tap(c)
        assertEquals("됡", h.fullText)
        h.backspace()
        assertEquals("될", h.fullText)
        h.backspace()
        assertEquals("되", h.fullText)
        h.backspace()
        assertEquals("도", h.fullText)
        h.backspace()
        assertEquals("ㄷ", h.fullText)
        h.backspace()
        assertEquals("", h.fullText)
        assertFalse(h.automaton.hasComposing)
        h.backspace()
        assertEquals(1, h.lastEdit.deleteBeforeCursor)
    }

    @Test
    fun `될까 백스페이스는 까 의 ㅏ 와 ㄲ 을 차례로 지운다`() {
        val h = AutomatonHarness(DoubleConsonantMode.DOUBLE_TAP)
        for (c in "ㄷㅗㅣㄹㄱㄱㅏ") h.tap(c, 100)
        assertEquals("될까", h.fullText)
        h.backspace()
        assertEquals("될ㄲ", h.fullText)
        h.backspace()
        assertEquals("될", h.fullText)
        // '될' 은 앞서 확정된 글자라 다음 백스페이스는 커서 앞 글자 삭제 요청이다.
        h.backspace()
        assertEquals(1, h.lastEdit.deleteBeforeCursor)
    }

    @Test
    fun `겹모음 뒤에 같은 모음을 연타해도 겹모음이 깨지지 않는다`() {
        val tap = DoubleConsonantMode.DOUBLE_TAP
        // ㅗ+ㅏ=ㅘ 뒤 ㅏ 한 번 더 → '와' 확정 + 새 'ㅏ' (ㅘ 를 ㅑ 로 바꾸지 않는다)
        assertEquals("와ㅏ", AutomatonHarness.typing("ㅇㅗㅏㅏ", tap, dt = 100))
        assertEquals("왜ㅐ", AutomatonHarness.typing("ㅇㅗㅐㅐ", tap, dt = 100))
        assertEquals("외ㅣ", AutomatonHarness.typing("ㅇㅗㅣㅣ", tap, dt = 100))
        assertEquals("워ㅓ", AutomatonHarness.typing("ㅇㅜㅓㅓ", tap, dt = 100))
        assertEquals("웨ㅔ", AutomatonHarness.typing("ㅇㅜㅔㅔ", tap, dt = 100))
        assertEquals("위ㅣ", AutomatonHarness.typing("ㅇㅜㅣㅣ", tap, dt = 100))
        assertEquals("의ㅣ", AutomatonHarness.typing("ㅇㅡㅣㅣ", tap, dt = 100))
        // 겹모음 뒤 새 모음을 두 번 탭하면 그 모음의 겹모음이 된다
        assertEquals("와ㅑ", AutomatonHarness.typing("ㅇㅗㅏㅏㅏ", tap, dt = 100))
        assertEquals("왜ㅒ", AutomatonHarness.typing("ㅇㅗㅐㅐㅐ", tap, dt = 100))
        assertEquals("와ㅕ", AutomatonHarness.typing("ㅇㅗㅏㅓㅓ", tap, dt = 100))
        // 겹모음 뒤 받침 조합도 그대로 동작한다
        assertEquals("왔", AutomatonHarness.typing("ㅇㅗㅏㅅㅅ", tap, dt = 100))
        assertEquals("원", AutomatonHarness.typing("ㅇㅜㅓㄴ", tap, dt = 100))
        assertEquals("의사", AutomatonHarness.typing("ㅇㅡㅣㅅㅏ", tap, dt = 100))
    }

    @Test
    fun `겹모음 백스페이스는 한 자소씩 기본 모음으로 되돌린다`() {
        val h = AutomatonHarness(DoubleConsonantMode.DOUBLE_TAP)
        h.tap('ㅇ').tap('ㅗ').tap('ㅏ')
        assertEquals("와", h.fullText)
        h.backspace()
        assertEquals("오", h.fullText)
        h.backspace()
        assertEquals("ㅇ", h.fullText)
        h.backspace()
        assertEquals("", h.fullText)
    }

    @Test
    fun `쌍자음 초성 뒤 바로 다음 쌍자음을 연타해도 앞 음절 연타가 꼬이지 않는다`() {
        val tap = DoubleConsonantMode.DOUBLE_TAP
        assertEquals("까까", AutomatonHarness.typing("ㄱㄱㅏㄱㄱㅏ", tap, dt = 100))
        assertEquals("꼬꼬", AutomatonHarness.typing("ㄱㄱㅗㄱㄱㅗ", tap, dt = 100))
        assertEquals("꺼꺼", AutomatonHarness.typing("ㄱㄱㅓㄱㄱㅓ", tap, dt = 100))
        assertEquals("까가", AutomatonHarness.typing("ㄱㄱㅏㄱㅏ", tap, dt = 100))
        assertEquals("가까", AutomatonHarness.typing("ㄱㅏㄱㄱㅏ", tap, dt = 100))
        assertEquals("발꾼", AutomatonHarness.typing("ㅂㅏㄹㄱㄱㅜㄴ", tap, dt = 100))
        assertEquals("따따", AutomatonHarness.typing("ㄷㄷㅏㄷㄷㅏ", tap, dt = 100))
        assertEquals("빠빠", AutomatonHarness.typing("ㅂㅂㅏㅂㅂㅏ", tap, dt = 100))
        assertEquals("짜짜", AutomatonHarness.typing("ㅈㅈㅏㅈㅈㅏ", tap, dt = 100))
        assertEquals("싸싸", AutomatonHarness.typing("ㅅㅅㅏㅅㅅㅏ", tap, dt = 100))
    }

    @Test
    fun `연타 간격 기본값은 320ms 이다`() {
        val h = HangulAutomaton()
        assertEquals(320L, h.doubleTapWindowMs)
    }

    @Test
    fun `모든 겹받침 11종의 조합·분해·도깨비불이 서로 맞는다`() {
        val compounds = listOf(
            Triple('ㄱ', 'ㅅ', "각사"),
            Triple('ㄴ', 'ㅈ', "간자"),
            Triple('ㄴ', 'ㅎ', "간하"),
            Triple('ㄹ', 'ㄱ', "갈가"),
            Triple('ㄹ', 'ㅁ', "갈마"),
            Triple('ㄹ', 'ㅂ', "갈바"),
            Triple('ㄹ', 'ㅅ', "갈사"),
            Triple('ㄹ', 'ㅌ', "갈타"),
            Triple('ㄹ', 'ㅍ', "갈파"),
            Triple('ㄹ', 'ㅎ', "갈하"),
            Triple('ㅂ', 'ㅅ', "갑사"),
        )
        assertEquals(11, compounds.size)
        for ((first, second, expected) in compounds) {
            val combined = Hangul.combineFinal(first, second)
            assertTrue("$first+$second 조합", combined != null)
            assertEquals("$combined 분해", first to second, Hangul.splitFinal(combined!!))
            assertTrue("$combined 종성 유효", Hangul.isValidFinal(combined))
            // 겹받침이 만들어지고 바로 모음이 오면 첫째 받침은 남고 둘째가 도깨비불로 넘어간다
            val seq = "ㄱㅏ" + first + second + "ㅏ"
            assertEquals(
                "$combined 도깨비불",
                expected,
                AutomatonHarness.typing(seq, DoubleConsonantMode.DOUBLE_TAP, dt = 100),
            )
        }
        // 겹받침이 아닌 자음은 분해되지 않는다
        assertNull(Hangul.splitFinal('ㄱ'))
        assertNull(Hangul.splitFinal('ㅇ'))
        assertNull(Hangul.splitFinal('ㄲ'))
        assertNull(Hangul.splitFinal('ㅆ'))
    }

    @Test
    fun `두 번 탭 모드에서 길게 누르기로 겹받침 뒤 쌍자음을 넣어도 될까 가 된다`() {
        val h = AutomatonHarness(DoubleConsonantMode.DOUBLE_TAP)
        h.tap('ㄷ').tap('ㅗ').tap('ㅣ').tap('ㄹ').jamo('ㄲ').tap('ㅏ')
        assertEquals("될까", h.fullText)
    }
}
