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

    private inner class Session(val mode: DoubleConsonantMode) {
        private val context: Context = ApplicationProvider.getApplicationContext()
        private val edit = EditText(context)
        private val service: DanmoumImeService
        private var now = 0L

        init {
            Prefs(context).saveSettings(
                KeyboardSettings.DEFAULT.copy(doubleConsonantMode = mode),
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
}
