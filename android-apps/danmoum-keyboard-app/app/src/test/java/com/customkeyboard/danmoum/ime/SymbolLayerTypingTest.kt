package com.customkeyboard.danmoum.ime

import android.content.Context
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import com.customkeyboard.danmoum.core.KeyboardSettings
import com.customkeyboard.danmoum.data.Prefs
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v1.0.4 특수문자(`!#1`) 레이어를 실제 서비스·EditText 경로로 확인한다.
 * - 1페이지에 물음표(`?`)와 느낌표(`!`)가 있다.
 * - `1/2` · `2/2` 페이지 전환이 동작하고 2페이지에서 `~`·`€` 등을 입력한다.
 * - 합성 중 글자는 특수문자 레이어를 열 때 확정된다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SymbolLayerTypingTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val edit = EditText(context)
    private lateinit var service: DanmoumImeService

    private fun start() {
        Prefs(context).saveSettings(KeyboardSettings.DEFAULT)
        service = Robolectric.buildService(DanmoumImeService::class.java).create().get()
        service.onCreateInputView()
        service.onStartInputView(
            EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT },
            false,
        )
        attachInputConnection(service, edit.onCreateInputConnection(EditorInfo())!!)
    }

    private fun attachInputConnection(service: DanmoumImeService, ic: InputConnection) {
        val cls = InputMethodService::class.java
        for (name in listOf("mStartedInputConnection", "mInputConnection")) {
            val f = cls.getDeclaredField(name)
            f.isAccessible = true
            f.set(service, ic)
        }
    }

    @Test
    fun `기호 1페이지에서 물음표와 느낌표를 바로 입력한다`() {
        start()
        service.onSymbolsToggle()
        service.onCharacter("?", 1L)
        service.onCharacter("!", 2L)
        assertEquals("?!", edit.text.toString())
    }

    @Test
    fun `페이지를 넘기면 2페이지 문자를 입력하고 다시 1페이지로 돌아온다`() {
        start()
        service.onSymbolsToggle()
        service.onSymbolsPageToggle()
        service.onCharacter("~", 1L)
        service.onCharacter("€", 2L)
        service.onSymbolsPageToggle()
        service.onCharacter("?", 3L)
        assertEquals("~€?", edit.text.toString())
    }

    @Test
    fun `기호 레이어를 열면 합성 중 글자가 확정되고 다시 글자로 돌아올 수 있다`() {
        start()
        service.onCharacter("ㄱ", 1L)
        service.onCharacter("ㅏ", 2L)
        service.onSymbolsToggle()
        service.onCharacter("?", 3L)
        assertEquals("가?", edit.text.toString())

        service.onSymbolsToggle()
        service.onCharacter("ㄴ", 4L)
        assertEquals("가?ㄴ", edit.text.toString())
    }

    @Test
    fun `기호 레이어에서 한영 전환하면 영문 자판으로 돌아간다`() {
        start()
        service.onSymbolsToggle()
        service.onLanguageToggle()
        service.onCharacter("a", 1L)
        assertEquals("a", edit.text.toString())
    }
}
