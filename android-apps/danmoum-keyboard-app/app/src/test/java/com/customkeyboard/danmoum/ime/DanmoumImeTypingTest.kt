package com.customkeyboard.danmoum.ime

import android.content.Context
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import com.customkeyboard.danmoum.core.DoubleConsonantMode
import com.customkeyboard.danmoum.core.KeyboardSettings
import com.customkeyboard.danmoum.data.Prefs
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 실제 입력기 서비스(DanmoumImeService)가 EditText 의 InputConnection 에
 * commit/composing/삭제를 적용한 결과를 글자 그대로 확인한다.
 *
 * 키보드 터치(KeyboardView) → onCharacter/onAlternate/onBackspace → applyEdit →
 * InputConnection → EditText 텍스트까지 v1.0.1 실기기와 같은 경로를 탄다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DanmoumImeTypingTest {

    private inner class Session(
        val mode: DoubleConsonantMode,
        windowMs: Int = KeyboardSettings.DEFAULT.doubleTapWindowMs,
    ) {
        private val context: Context = ApplicationProvider.getApplicationContext()
        private val edit = EditText(context)
        private val service: DanmoumImeService
        private var now = 0L

        init {
            Prefs(context).saveSettings(
                KeyboardSettings.DEFAULT.copy(
                    doubleConsonantMode = mode,
                    doubleTapWindowMs = windowMs,
                ),
            )
            service = Robolectric.buildService(DanmoumImeService::class.java).create().get()
            service.onCreateInputView()
            service.onStartInputView(
                EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT },
                false,
            )
            attachInputConnection(service, edit.onCreateInputConnection(EditorInfo())!!)
        }

        fun tap(label: String, dt: Long = 300L) {
            now += dt
            service.onCharacter(label, now)
        }

        /** 길게 누르기로 쌍자음·겹모음 완성 자모 입력 */
        fun alternate(label: String, dt: Long = 300L) {
            now += dt
            service.onAlternate(label)
        }

        /** 시프트 키를 누른 뒤 기본 키를 입력 */
        fun shiftTap(label: String, dt: Long = 150L) {
            now += dt
            service.onShiftToggle()
            now += dt
            service.onCharacter(label, now)
        }

        fun backspace() {
            service.onBackspace()
        }

        fun space() {
            now += 300L
            service.onSpace()
        }

        val text: String get() = edit.text.toString()
    }

    private fun attachInputConnection(service: DanmoumImeService, ic: InputConnection) {
        val cls = InputMethodService::class.java
        for (name in listOf("mStartedInputConnection", "mInputConnection")) {
            val f = cls.getDeclaredField(name)
            f.isAccessible = true
            f.set(service, ic)
        }
    }

    /**
     * spec: 기본 자모는 그대로 탭, 'Lㅆ'은 길게 누르기(onAlternate), 'Sㅅ'은 시프트+키.
     * 예: "ㄱㅔLㅆ" = ㄱ, ㅔ, 길게 눌러 ㅆ / "ㄱㅔㅅㅅ" = ㄱ, ㅔ, ㅅ, ㅅ (연타)
     */
    private fun type(session: Session, spec: String, dt: Long = 100L) {
        var i = 0
        while (i < spec.length) {
            val ch = spec[i]
            when {
                ch == 'S' && i + 1 < spec.length -> {
                    session.shiftTap(spec[i + 1].toString(), dt)
                    i += 2
                }
                ch == 'L' && i + 1 < spec.length -> {
                    session.alternate(spec[i + 1].toString(), dt)
                    i += 2
                }
                else -> {
                    session.tap(ch.toString(), dt)
                    i += 1
                }
            }
        }
    }

    private fun typeAndExpect(
        mode: DoubleConsonantMode,
        spec: String,
        expected: String,
        dt: Long = 100L,
    ) {
        val s = Session(mode)
        type(s, spec, dt)
        assertEquals("모드 $mode · 입력 $spec", expected, s.text)
    }

    // ---- '겠' : 사용자 제보 재현 ----

    @Test
    fun `겠 이 길게 누르기 모드에서 정확히 입력된다`() {
        typeAndExpect(DoubleConsonantMode.LONG_PRESS, "ㄱㅔLㅆ", "겠")
    }

    @Test
    fun `겠 이 시프트 모드에서 정확히 입력된다`() {
        typeAndExpect(DoubleConsonantMode.SHIFT, "ㄱㅔSㅅ", "겠")
    }

    @Test
    fun `겠 이 두 번 탭 모드에서 정확히 입력된다`() {
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㄱㅔㅅㅅ", "겠")
    }

    // ---- '있' '었' '갔' '쎘' : 세 가지 모드 전수 ----

    @Test
    fun `있 이 세 가지 모드 모두에서 정확히 입력된다`() {
        typeAndExpect(DoubleConsonantMode.LONG_PRESS, "ㅇㅣLㅆ", "있")
        typeAndExpect(DoubleConsonantMode.SHIFT, "ㅇㅣSㅅ", "있")
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㅇㅣㅅㅅ", "있")
    }

    @Test
    fun `었 이 세 가지 모드 모두에서 정확히 입력된다`() {
        typeAndExpect(DoubleConsonantMode.LONG_PRESS, "ㅇㅓLㅆ", "었")
        typeAndExpect(DoubleConsonantMode.SHIFT, "ㅇㅓSㅅ", "었")
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㅇㅓㅅㅅ", "었")
    }

    @Test
    fun `갔 이 세 가지 모드 모두에서 정확히 입력된다`() {
        typeAndExpect(DoubleConsonantMode.LONG_PRESS, "ㄱㅏLㅆ", "갔")
        typeAndExpect(DoubleConsonantMode.SHIFT, "ㄱㅏSㅅ", "갔")
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㄱㅏㅅㅅ", "갔")
    }

    @Test
    fun `쎘 이 세 가지 모드 모두에서 정확히 입력된다`() {
        typeAndExpect(DoubleConsonantMode.LONG_PRESS, "LㅆㅔLㅆ", "쎘")
        typeAndExpect(DoubleConsonantMode.SHIFT, "SㅅㅔSㅅ", "쎘")
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㅅㅅㅔㅅㅅ", "쎘")
    }

    // ---- 이어 치기·도깨비불·쌍자음 받침 ----

    @Test
    fun `겠다 와 있어 와 이써 가 두 번 탭 모드에서 자연스럽게 이어진다`() {
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㄱㅔㅅㅅㄷㅏ", "겠다")
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㅇㅣㅅㅅㅇㅓ", "있어")
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㅇㅣㅅㅅㅓ", "이써")
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㄱㅏㅅㅅㅇㅓ", "갔어")
    }

    @Test
    fun `게써 와 겠고 처럼 도깨비불과 다음 자음이 이어진다`() {
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㄱㅔㅅㅅㅓ", "게써")
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㄱㅔㅅㅅㄱㅗ", "겠고")
    }

    @Test
    fun `받침 쌍자음 ㄲ 이 두 번 탭 모드에서 종성으로 조합된다`() {
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㅂㅏㄱㄱ", "밖")
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㄷㅏㄱㄱ", "닦")
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㄱㄱㅓㄱㄱ", "꺾")
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㅂㅏㄱㄱㅇㅔ", "밖에")
    }

    // ---- 백스페이스로 ㅆ 을 지우는지 (세 가지 모드) ----

    @Test
    fun `겠 을 친 뒤 백스페이스로 ㅆ 과 글자가 차례로 지워진다`() {
        for ((mode, spec) in listOf(
            DoubleConsonantMode.LONG_PRESS to "ㄱㅔLㅆ",
            DoubleConsonantMode.SHIFT to "ㄱㅔSㅅ",
            DoubleConsonantMode.DOUBLE_TAP to "ㄱㅔㅅㅅ",
        )) {
            val s = Session(mode)
            type(s, spec)
            assertEquals("모드 $mode 입력", "겠", s.text)
            s.backspace()
            assertEquals("모드 $mode 1차 백스페이스(받침 ㅆ 삭제)", "게", s.text)
            s.backspace()
            assertEquals("모드 $mode 2차 백스페이스(모음 ㅔ 삭제)", "ㄱ", s.text)
            s.backspace()
            assertEquals("모드 $mode 3차 백스페이스(초성 ㄱ 삭제)", "", s.text)
        }
    }

    @Test
    fun `있 을 친 뒤 백스페이스로 ㅆ 이 사라진다`() {
        for ((mode, spec) in listOf(
            DoubleConsonantMode.LONG_PRESS to "ㅇㅣLㅆ",
            DoubleConsonantMode.SHIFT to "ㅇㅣSㅅ",
            DoubleConsonantMode.DOUBLE_TAP to "ㅇㅣㅅㅅ",
        )) {
            val s = Session(mode)
            type(s, spec)
            assertEquals("모드 $mode 입력", "있", s.text)
            s.backspace()
            assertEquals("모드 $mode 1차 백스페이스", "이", s.text)
            s.backspace()
            assertEquals("모드 $mode 2차 백스페이스", "ㅇ", s.text)
            s.backspace()
            assertEquals("모드 $mode 3차 백스페이스", "", s.text)
        }
    }

    @Test
    fun `홑자모만 합성 중일 때 백스페이스로 완전히 지워진다`() {
        // v1.0.1 은 deleteSurroundingText 로 합성 글자를 지우려다 실패해 'ㅆ' 이 남았다.
        for (label in listOf("ㄱ", "ㅅ", "ㅇ", "ㅆ")) {
            val s = Session(DoubleConsonantMode.DOUBLE_TAP)
            if (label == "ㅆ") {
                type(s, "ㅅㅅ")
            } else {
                s.tap(label)
            }
            assertEquals(label, s.text)
            s.backspace()
            assertEquals("홑자모 $label 백스페이스 삭제", "", s.text)
        }
    }

    @Test
    fun `공백으로 확정한 뒤에도 백스페이스가 정상 동작한다`() {
        val s = Session(DoubleConsonantMode.DOUBLE_TAP)
        type(s, "ㄱㅔㅅㅅ")
        s.space()
        assertEquals("겠 ", s.text)
        s.backspace()
        assertEquals("겠", s.text)
        // 이미 확정된 글자는 낱자(음절) 단위로 지워진다.
        s.backspace()
        assertEquals("", s.text)
    }

    // ---- v1.0.3 : 겹받침 뒤 둘째 자음 연타 '될까' (김진현님 제보) ----

    @Test
    fun `될까 가 두 번 탭 모드에서 정확히 입력된다`() {
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㄷㅗㅣㄹㄱㄱㅏ", "될까")
    }

    @Test
    fun `될까 는 길게 누르기와 시프트 모드에서도 정확히 입력된다`() {
        typeAndExpect(DoubleConsonantMode.LONG_PRESS, "ㄷㅗㅣㄹLㄲㅏ", "될까")
        typeAndExpect(DoubleConsonantMode.SHIFT, "ㄷㅗㅣㄹSㄱㅏ", "될까")
    }

    @Test
    fun `겹받침 연타가 모든 겹받침 쌍에서 정확히 입력된다`() {
        val t = DoubleConsonantMode.DOUBLE_TAP
        // ㄺ + ㄱ -> ㄹ + ㄲ
        typeAndExpect(t, "ㄷㅗㅣㄹㄱㄱㅏ", "될까")
        typeAndExpect(t, "ㅎㅏㄹㄱㄱㅏ", "할까")
        typeAndExpect(t, "ㄱㅏㄹㄱㄱㅏ", "갈까")
        typeAndExpect(t, "ㅂㅗㄹㄱㄱㅏ", "볼까")
        typeAndExpect(t, "ㅅㅏㄹㄱㄱㅏ", "살까")
        typeAndExpect(t, "ㅎㅏㄹㄱㄱㅔ", "할께")
        // ㄼ + ㅂ -> ㄹ + ㅃ
        typeAndExpect(t, "ㅎㅏㄹㅂㅂㅜㄴ", "할뿐")
        typeAndExpect(t, "ㅁㅏㄹㅂㅂㅜㄴ", "말뿐")
        // ㄽ + ㅅ -> ㄹ + ㅆ
        typeAndExpect(t, "ㅎㅏㄹㅅㅅㅗ", "할쏘")
        // ㄵ + ㅈ -> ㄴ + ㅉ
        typeAndExpect(t, "ㅇㅏㄴㅈㅈㅏ", "안짜")
        typeAndExpect(t, "ㅁㅏㄴㅈㅈㅏ", "만짜")
        // ㄳ + ㅅ -> ㄱ + ㅆ
        typeAndExpect(t, "ㅁㅓㄱㅅㅅㅏ", "먹싸")
        typeAndExpect(t, "ㄱㅜㄱㅅㅅㅏㄴ", "국싼")
        // ㅄ + ㅅ -> ㅂ + ㅆ
        typeAndExpect(t, "ㄱㅏㅂㅅㅅㅏ", "갑싸")
    }

    @Test
    fun `될까 는 연타 간격 300ms 에서 되고 400ms 에서는 됡가 가 된다`() {
        // 기본 간격 320ms: 300ms 연타는 '될까'
        val ok = Session(DoubleConsonantMode.DOUBLE_TAP)
        type(ok, "ㄷㅗㅣㄹ", 100)
        ok.tap("ㄱ", 100)
        ok.tap("ㄱ", 300)
        ok.tap("ㅏ", 100)
        assertEquals("될까", ok.text)

        // 400ms 는 간격 밖이라 됡가
        val slow = Session(DoubleConsonantMode.DOUBLE_TAP)
        type(slow, "ㄷㅗㅣㄹ", 100)
        slow.tap("ㄱ", 100)
        slow.tap("ㄱ", 400)
        slow.tap("ㅏ", 100)
        assertEquals("됡가", slow.text)

        // 설정에서 간격을 450ms 로 올리면 400ms 연타도 '될까'
        val wide = Session(DoubleConsonantMode.DOUBLE_TAP, windowMs = 450)
        type(wide, "ㄷㅗㅣㄹ", 100)
        wide.tap("ㄱ", 100)
        wide.tap("ㄱ", 400)
        wide.tap("ㅏ", 100)
        assertEquals("될까", wide.text)
    }

    @Test
    fun `실전 문장 20개 이상이 두 번 탭 모드에서 정확히 입력된다`() {
        val t = DoubleConsonantMode.DOUBLE_TAP
        val cases = listOf(
            "ㄷㅗㅣㄹㄱㄱㅏ" to "될까",
            "ㅎㅏㄹㄱㄱㅏ" to "할까",
            "ㅇㅣㅅㅅㅇㅡㄹㄱㄱㅏ" to "있을까",
            "ㅇㅓㅂㅅㅇㅡㄹㄱㄱㅏ" to "없을까",
            "ㅇㅏㄴㄷㅗㅣㄹㄱㄱㅏ" to "안될까",
            "ㅎㅏㄹㄱㄱㅏㅇㅗㅗ" to "할까요",
            "ㅂㅗㄹㄱㄱㅏㅇㅗㅗ" to "볼까요",
            "ㄱㅏㅅㅅㅇㅓㅅㅅㅇㅓ" to "갔었어",
            "ㅇㅏㄴㅈㅇㅏ" to "앉아",
            "ㅇㅏㄴㅈㅇㅏㅅㅓ" to "앉아서",
            "ㅇㅏㄴㅈㅇㅏㅅㅅㄷㅏ" to "앉았다",
            "ㄱㅏㅂㅅㅇㅣ" to "값이",
            "ㅁㅏㄹㄱㄷㅏ" to "맑다",
            "ㅁㅏㄴㅎㅇㅏ" to "많아",
            "ㅅㅣㄹㅎㅇㅓ" to "싫어",
            "ㅈㅗㅎㅇㅏ" to "좋아",
            "ㄱㅗㅐㄴㅊㅏㄴㅎㅇㅏ" to "괜찮아",
            "ㅇㅏㄹㄱㅔㅅㅅㅇㅓ" to "알겠어",
            "ㄱㅔㅅㅅㅇㅓㅇㅗㅗ" to "겠어요",
            "ㅇㅗㅏㅅㅅㅇㅓ" to "왔어",
            "ㅎㅐㅅㅅㅇㅓ" to "했어",
            "ㅁㅜㅓㅎㅐ" to "뭐해",
            "ㅇㅗㅐㄱㅡㄹㅐ" to "왜그래",
            "ㅂㅏㄱㄱㅇㅔ" to "밖에",
            "ㅇㅣㅅㅅㅇㅓ" to "있어",
            "ㅇㅏㄴㅈㅈㅏ" to "안짜",
            "ㅁㅓㄱㅅㅅㅏ" to "먹싸",
        )
        for ((spec, expected) in cases) {
            typeAndExpect(t, spec, expected, dt = 100)
        }
    }

    @Test
    fun `실전 문장이 길게 누르기와 시프트 모드에서도 정확히 입력된다`() {
        for (mode in listOf(DoubleConsonantMode.LONG_PRESS, DoubleConsonantMode.SHIFT)) {
            typeAndExpect(mode, "ㅇㅏㄴㄴㅕㅇㅎㅏㅅㅔㅇㅛ", "안녕하세요", dt = 300)
            typeAndExpect(mode, "ㅎㅏㄴㄱㅜㄱㅇㅓ", "한국어", dt = 300)
            typeAndExpect(mode, "ㅇㅣㄹㄱㄱㅗ", "읽고", dt = 300)
            typeAndExpect(mode, "ㄷㅏㄹㄱㄱㅗㅏ", "닭과", dt = 300)
        }
    }

    @Test
    fun `학교 와 하꾜 그리고 천천히 친 학교 를 모두 확인한다`() {
        // 두 번 탭에서 ㄱ+ㄱ 을 빠르게 치면 삼성 단모음처럼 하꾜 가 된다
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㅎㅏㄱㄱㅗㅗ", "하꾜", dt = 100)
        // 천천히 치면 학교
        val s = Session(DoubleConsonantMode.DOUBLE_TAP)
        type(s, "ㅎㅏㄱ", 100)
        s.tap("ㄱ", 400)
        s.tap("ㅗ", 100)
        s.tap("ㅗ", 100)
        assertEquals("학교", s.text)
        // 길게 누르기·시프트에서는 바로 학교
        typeAndExpect(DoubleConsonantMode.LONG_PRESS, "ㅎㅏㄱㄱㅛ", "학교", dt = 300)
        typeAndExpect(DoubleConsonantMode.SHIFT, "ㅎㅏㄱㄱㅛ", "학교", dt = 300)
    }

    @Test
    fun `읽고 와 닭과 는 연타 간격에 따라 겹받침 규칙대로 나뉜다`() {
        // 빠르게 ㄱ+ㄱ: 겹받침 ㄺ 을 나눠 쌍자음이 된다 — 일꼬, 달꽈
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㅇㅣㄹㄱㄱㅗ", "일꼬", dt = 100)
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㄷㅏㄹㄱㄱㅗㅏ", "달꽈", dt = 100)
        // 천천히 치면 읽고, 닭과
        val a = Session(DoubleConsonantMode.DOUBLE_TAP)
        type(a, "ㅇㅣㄹㄱ", 100)
        a.tap("ㄱ", 400)
        a.tap("ㅗ", 100)
        assertEquals("읽고", a.text)
        val b = Session(DoubleConsonantMode.DOUBLE_TAP)
        type(b, "ㄷㅏㄹㄱ", 100)
        b.tap("ㄱ", 400)
        b.tap("ㅗ", 100)
        b.tap("ㅏ", 100)
        assertEquals("닭과", b.text)
        // 길게 누르기·시프트에서는 연타 규칙 없이 바로 읽고, 닭과
        typeAndExpect(DoubleConsonantMode.LONG_PRESS, "ㅇㅣㄹㄱㄱㅗ", "읽고", dt = 300)
        typeAndExpect(DoubleConsonantMode.SHIFT, "ㄷㅏㄹㄱㄱㅗㅏ", "닭과", dt = 300)
    }

    @Test
    fun `답변 은 두 번 탭에서 ㅂ 을 천천히 치면 답변, 길게 누르기와 시프트에서는 바로 답변이다`() {
        // 두 번 탭: ㅂ 을 간격 밖에서 치면 답변
        val slow = Session(DoubleConsonantMode.DOUBLE_TAP)
        type(slow, "ㄷㅏㅂ", 100)
        slow.tap("ㅂ", 400)
        slow.tap("ㅓ", 100)
        slow.tap("ㅓ", 100)
        slow.tap("ㄴ", 100)
        assertEquals("답변", slow.text)
        // 두 번 탭: ㅂ 을 간격 안에 연타하면 ㅃ 연타로 해석되어 다뼌 이 된다(삼성 단모음과 같은 한계)
        typeAndExpect(DoubleConsonantMode.DOUBLE_TAP, "ㄷㅏㅂㅂㅓㅓㄴ", "다뼌", dt = 100)
        // 길게 누르기·시프트: 바로 답변
        typeAndExpect(DoubleConsonantMode.LONG_PRESS, "ㄷㅏㅂㅂLㅕㄴ", "답변", dt = 300)
        typeAndExpect(DoubleConsonantMode.SHIFT, "ㄷㅏㅂㅂLㅕㄴ", "답변", dt = 300)
    }

    @Test
    fun `겹모음 뒤 모음 연타와 겹모음 단어도 문제없다`() {
        val t = DoubleConsonantMode.DOUBLE_TAP
        typeAndExpect(t, "ㅇㅗㅏ", "와")
        typeAndExpect(t, "ㅇㅗㅐ", "왜")
        typeAndExpect(t, "ㅇㅗㅣ", "외")
        typeAndExpect(t, "ㅇㅜㅓ", "워")
        typeAndExpect(t, "ㅇㅜㅔ", "웨")
        typeAndExpect(t, "ㅇㅜㅣ", "위")
        typeAndExpect(t, "ㅇㅡㅣ", "의")
        // 겹모음 뒤 같은 모음을 한 번 더 누르면 겹모음을 깨지 않고 새 모음이 된다
        typeAndExpect(t, "ㅇㅗㅏㅏ", "와ㅏ")
        typeAndExpect(t, "ㅇㅜㅓㅓ", "워ㅓ")
        // 겹모음 뒤 새 모음 연타는 그 모음의 겹모음이 된다
        typeAndExpect(t, "ㅇㅗㅏㅓㅓ", "와ㅕ")
        typeAndExpect(t, "ㅇㅗㅏㅅㅅㅇㅓ", "왔어")
        typeAndExpect(t, "ㅇㅡㅣㅅㅏ", "의사")
    }

    @Test
    fun `됡 은 백스페이스로 될 되 도 ㄷ 으로 차례로 풀린다`() {
        val s = Session(DoubleConsonantMode.DOUBLE_TAP)
        type(s, "ㄷㅗㅣㄹㄱ", 100)
        assertEquals("됡", s.text)
        s.backspace()
        assertEquals("될", s.text)
        s.backspace()
        assertEquals("되", s.text)
        s.backspace()
        assertEquals("도", s.text)
        s.backspace()
        assertEquals("ㄷ", s.text)
        s.backspace()
        assertEquals("", s.text)
    }

    @Test
    fun `될까 를 친 뒤 백스페이스로 까 의 ㅏ 와 ㄲ 을 차례로 지운다`() {
        val s = Session(DoubleConsonantMode.DOUBLE_TAP)
        type(s, "ㄷㅗㅣㄹㄱㄱㅏ", 100)
        assertEquals("될까", s.text)
        s.backspace()
        assertEquals("될ㄲ", s.text)
        s.backspace()
        assertEquals("될", s.text)
        s.backspace()
        assertEquals("", s.text)
    }

    @Test
    fun `겹받침 단어를 친 뒤 백스페이스로 한 자소씩 풀린다`() {
        val s = Session(DoubleConsonantMode.DOUBLE_TAP)
        type(s, "ㅇㅏㄴㅈㅈㅏ", 100)
        assertEquals("안짜", s.text)
        s.backspace()
        assertEquals("안ㅉ", s.text)
        s.backspace()
        assertEquals("안", s.text)
        s.backspace()
        assertEquals("", s.text)
    }

    @Test
    fun `까까 와 꼬꼬 처럼 쌍자음이 연달아 와도 연타 추적이 꼬이지 않는다`() {
        val t = DoubleConsonantMode.DOUBLE_TAP
        typeAndExpect(t, "ㄱㄱㅏㄱㄱㅏ", "까까")
        typeAndExpect(t, "ㄱㄱㅗㄱㄱㅗ", "꼬꼬")
        typeAndExpect(t, "ㄷㄷㅏㄷㄷㅏ", "따따")
        typeAndExpect(t, "ㅂㅂㅏㅂㅂㅏ", "빠빠")
        typeAndExpect(t, "ㅈㅈㅏㅈㅈㅏ", "짜짜")
        typeAndExpect(t, "ㅅㅅㅏㅅㅅㅏ", "싸싸")
        typeAndExpect(t, "ㄱㅏㄱㄱㅏ", "가까")
    }

}
