package com.customkeyboard.danmoum.ime

import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 입력기 서비스가 시스템에 바인드되어 입력 뷰를 만들고 첫 입력 화면을 표시하는 경로를
 * 실제 프레임워크 위에서 확인한다: onCreate → onCreateInputView → onStartInputView.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DanmoumImeServiceLaunchTest {

    @Test
    fun `입력기 서비스가 입력 뷰를 만들고 시작한다`() {
        val controller = Robolectric.buildService(DanmoumImeService::class.java).create()
        val service = controller.get()
        assertNotNull(service)

        val inputView = service.onCreateInputView()
        assertNotNull(inputView)
        assertTrue("입력 뷰 자식이 없습니다", (inputView as ViewGroup).descendantCount() > 0)

        service.onStartInputView(EditorInfo().apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT
        }, false)

        // 주요 콜백을 한 번씩 태워 크래시가 없는지 확인한다.
        service.onCharacter("ㄱ", 1L)
        service.onCharacter("ㅏ", 2L)
        service.onBackspace()
        service.onSpace()
        service.onEnter()
        service.onShiftToggle()
        service.onSymbolsToggle()
        service.onSymbolsPageToggle()
        service.onSymbolsPageToggle()
        service.onSymbolsToggle()
        service.onCursorMove(1)
        service.onCursorMove(-1)
        service.onLanguageToggle()
        service.onLanguageToggle()
        service.onClipboardButton()
        service.onClipboardButton()
        service.onEmojiButton()
        service.onEmojiButton()
        service.onNumberRowButton()
        service.onNumberRowButton()
        service.onEmojiChosen("😀")
        service.onAlternate("ㄲ")
        service.onFinishInput()
    }

    private fun ViewGroup.descendantCount(): Int {
        var count = childCount
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child is ViewGroup) count += child.descendantCount()
        }
        return count
    }
}
