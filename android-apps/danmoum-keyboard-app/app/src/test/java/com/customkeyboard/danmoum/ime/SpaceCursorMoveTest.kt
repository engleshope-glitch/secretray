package com.customkeyboard.danmoum.ime

import android.app.Activity
import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.customkeyboard.danmoum.core.KeyKind
import com.customkeyboard.danmoum.core.KeyLayouts
import com.customkeyboard.danmoum.core.KeyboardGeometry
import com.customkeyboard.danmoum.core.KeyboardSettings
import com.customkeyboard.danmoum.core.ThemePreset
import com.customkeyboard.danmoum.data.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.roundToInt

/**
 * v1.0.4 스페이스 좌우 드래그 커서 이동 검증.
 *
 * - 실제 DanmoumImeService + EditText(InputConnection)로 스페이스 드래그 시
 *   DPAD 방향키 이벤트를 보내지 않고(포커스 이동·키보드 닫힘 원인 제거) 커서만 1칸씩 움직이고,
 *   드래그 후에도 키보드 뷰가 그대로 유지되며 띄어쓰기가 입력되지 않는지 확인한다.
 * - KeyboardView 터치 처리: 부모 intercept 차단, 왕복 드래그, 빈칸(SPACER)·페이지 키 처리.
 * - 50% 높이에서 키 줄 높이·상하 패딩이 함께 줄어드는지 확인한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpaceCursorMoveTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun wrap(base: InputConnection, sent: MutableList<android.view.KeyEvent>): InputConnection =
        object : InputConnectionWrapper(base, true) {
            override fun sendKeyEvent(event: android.view.KeyEvent?): Boolean {
                if (event != null) sent.add(event)
                return super.sendKeyEvent(event)
            }
        }

    private fun attachInputConnection(service: DanmoumImeService, ic: InputConnection) {
        val cls = InputMethodService::class.java
        for (name in listOf("mStartedInputConnection", "mInputConnection")) {
            val f = cls.getDeclaredField(name)
            f.isAccessible = true
            f.set(service, ic)
        }
    }

    private inner class Harness(heightPercent: Int = 100) {
        val activity: Activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val edit = EditText(activity)
        val sentKeys = ArrayList<android.view.KeyEvent>()
        val service: DanmoumImeService
        val root: KeyboardRootView
        val keyboardView: KeyboardView

        init {
            Prefs(activity).saveSettings(KeyboardSettings.DEFAULT.copy(keyboardHeightPercent = heightPercent))
            activity.setContentView(edit)
            edit.requestFocus()

            service = Robolectric.buildService(DanmoumImeService::class.java).create().get()
            root = service.onCreateInputView() as KeyboardRootView
            service.onStartInputView(
                EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT },
                false,
            )
            attachInputConnection(service, wrap(edit.onCreateInputConnection(EditorInfo())!!, sentKeys))

            root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            root.layout(0, 0, 1080, root.measuredHeight)
            val found = findKeyboardView(root)
            checkNotNull(found) { "KeyboardView 를 찾지 못했습니다" }
            keyboardView = found
            check(keyboardView.width > 0 && keyboardView.height > 0) {
                "KeyboardView 크기 없음: ${keyboardView.width}x${keyboardView.height}"
            }
        }

        fun stepPx(): Float = 26f * keyboardView.resources.displayMetrics.density

        fun touch(action: Int, x: Float, y: Float, downTime: Long, eventTime: Long) {
            val ev = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
            keyboardView.dispatchTouchEvent(ev)
            ev.recycle()
        }

        fun spaceCenter(): Pair<Float, Float> {
            val r = keyboardView.keyRectFor("스페이스", KeyKind.SPACE) ?: error("스페이스 키가 없습니다")
            return r.centerX() to r.centerY()
        }
    }

    private fun findKeyboardView(v: View): KeyboardView? {
        if (v is KeyboardView) return v
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val found = findKeyboardView(v.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    // ---- 실제 서비스 + EditText 경로 ----

    @Test
    fun `커서 이동은 방향키 이벤트 없이 선택 영역만 한 칸씩 옮긴다`() {
        val h = Harness()
        h.edit.setText("가나다라마")
        h.edit.setSelection(2)

        h.service.onCursorMove(1)
        assertEquals(3, h.edit.selectionStart)
        assertEquals(3, h.edit.selectionEnd)

        h.service.onCursorMove(-1)
        h.service.onCursorMove(-1)
        assertEquals(1, h.edit.selectionStart)
        assertEquals(1, h.edit.selectionEnd)
        assertEquals("가나다라마", h.edit.text.toString())
        assertTrue(
            "DPAD 키 이벤트를 보내면 WebView 등에서 포커스가 넘어가 키보드가 내려갑니다: " +
                h.sentKeys.map { it.keyCode },
            h.sentKeys.isEmpty(),
        )
    }

    @Test
    fun `글자 맨 앞과 맨 끝에서는 아무것도 보내지 않는다`() {
        val h = Harness()
        h.edit.setText("가나")
        h.edit.setSelection(0)
        h.service.onCursorMove(-1)
        assertEquals(0, h.edit.selectionStart)

        h.edit.setSelection(2)
        h.service.onCursorMove(1)
        assertEquals(2, h.edit.selectionStart)

        assertTrue("경계에서도 DPAD 이벤트를 보내면 안 됩니다", h.sentKeys.isEmpty())
    }

    @Test
    fun `선택 영역이 있으면 드래그 방향 쪽으로 접힌다`() {
        val h = Harness()
        h.edit.setText("가나다")
        h.edit.setSelection(1, 3)

        h.service.onCursorMove(-1)
        assertEquals(1, h.edit.selectionStart)
        assertEquals(1, h.edit.selectionEnd)

        h.edit.setSelection(1, 3)
        h.service.onCursorMove(1)
        assertEquals(3, h.edit.selectionStart)
        assertEquals(3, h.edit.selectionEnd)
        assertTrue(h.sentKeys.isEmpty())
    }

    @Test
    fun `합성 중 글자가 있으면 먼저 확정한 뒤 커서를 옮긴다`() {
        val h = Harness()
        h.service.onCharacter("ㄱ", 1L)
        h.service.onCharacter("ㅏ", 2L)
        assertEquals("가", h.edit.text.toString())
        assertTrue("합성 중 상태여야 합니다", android.view.inputmethod.BaseInputConnection.getComposingSpanStart(h.edit.text) >= 0)

        h.service.onCursorMove(-1)
        assertEquals("가", h.edit.text.toString())
        assertEquals(0, h.edit.selectionStart)
        assertEquals(-1, android.view.inputmethod.BaseInputConnection.getComposingSpanStart(h.edit.text))
        assertTrue(h.sentKeys.isEmpty())
    }

    @Test
    fun `스페이스를 좌우로 드래그하면 커서만 움직이고 띄어쓰기는 입력되지 않으며 키보드는 유지된다`() {
        val h = Harness()
        h.edit.setText("가나다라마")
        h.edit.setSelection(2)
        val (cx, cy) = h.spaceCenter()
        val step = h.stepPx()
        val down = SystemClock.uptimeMillis()

        h.touch(MotionEvent.ACTION_DOWN, cx, cy, down, down)
        h.touch(MotionEvent.ACTION_MOVE, cx + step * 2f + 2f, cy, down, down + 10)
        assertEquals(4, h.edit.selectionStart)

        h.touch(MotionEvent.ACTION_MOVE, cx + step + 1f, cy, down, down + 20)
        assertEquals(3, h.edit.selectionStart)

        h.touch(MotionEvent.ACTION_MOVE, cx - step * 3f, cy, down, down + 30)
        assertEquals(0, h.edit.selectionStart)

        // 맨 앞에서 더 왼쪽으로 밀어도 커서는 그대로, DPAD 이벤트도 나가지 않는다.
        h.touch(MotionEvent.ACTION_MOVE, cx - step * 5f, cy, down, down + 40)
        assertEquals(0, h.edit.selectionStart)

        h.touch(MotionEvent.ACTION_UP, cx - step * 5f, cy, down, down + 50)

        assertEquals("가나다라마", h.edit.text.toString())
        assertEquals(0, h.edit.selectionStart)
        assertEquals(View.VISIBLE, h.keyboardView.visibility)
        assertEquals(View.VISIBLE, h.root.visibility)
        assertTrue("드래그 중 DPAD 이벤트가 나가면 안 됩니다", h.sentKeys.isEmpty())
    }

    @Test
    fun `높이 50퍼센트에서는 본체와 상단 툴바가 함께 줄어든다`() {
        val h100 = Harness(100)
        val h50 = Harness(50)
        val body100 = h100.keyboardView.height
        val body50 = h50.keyboardView.height
        assertTrue("본체 높이가 절반 가까이 줄어야 합니다: $body100 -> $body50", body50 <= body100 * 0.55f)

        val toolbar100 = h100.root.getChildAt(0).measuredHeight
        val toolbar50 = h50.root.getChildAt(0).measuredHeight
        assertTrue("상단 툴바도 함께 줄어야 합니다: $toolbar100 -> $toolbar50", toolbar50 < toolbar100)
        assertTrue("툴바가 너무 작아지면 글자가 잘립니다: $toolbar50", toolbar50 >= 26 * context.resources.displayMetrics.density)
    }

    @Test
    fun `스페이스를 움직이지 않고 누르면 띄어쓰기가 입력된다`() {
        val h = Harness()
        val (cx, cy) = h.spaceCenter()
        val down = SystemClock.uptimeMillis()
        h.touch(MotionEvent.ACTION_DOWN, cx, cy, down, down)
        h.touch(MotionEvent.ACTION_UP, cx, cy, down, down + 20)
        assertEquals(" ", h.edit.text.toString())
        assertTrue(h.sentKeys.isEmpty())
    }

    // ---- KeyboardView 단독 터치·배치 검증 ----

    private class RecordingParent(context: Context) : FrameLayout(context) {
        val disallowCalls = ArrayList<Boolean>()
        override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
            disallowCalls.add(disallowIntercept)
            super.requestDisallowInterceptTouchEvent(disallowIntercept)
        }
    }

    private class RecordingEvents : KeyboardView.Events {
        val chars = ArrayList<String>()
        val cursorMoves = ArrayList<Int>()
        var spaces = 0
        var symbolsToggles = 0
        var symbolsPageToggles = 0
        override fun onCharacter(label: String, now: Long) {
            chars.add(label)
        }

        override fun onAlternate(alternate: String) = Unit
        override fun onShiftToggle() = Unit
        override fun onBackspace() = Unit
        override fun onDeleteWord() = Unit
        override fun onEnter() = Unit
        override fun onSpace() {
            spaces++
        }

        override fun onLanguageToggle() = Unit
        override fun onSymbolsToggle() {
            symbolsToggles++
        }

        override fun onSymbolsPageToggle() {
            symbolsPageToggles++
        }

        override fun onCursorMove(direction: Int) {
            cursorMoves.add(direction)
        }
    }

    private fun buildStandaloneKeyboard(settings: KeyboardSettings): KeyboardView {
        val view = KeyboardView(context)
        val rows = KeyLayouts.korean(settings, shiftActive = false, numberRowVisible = false)
        val heightPx = (KeyboardGeometry.contentHeightDp(rows.size, settings) *
            context.resources.displayMetrics.density).roundToInt()
        view.configure(rows, settings, KeyboardTheme.palette(ThemePreset.LIGHT), false)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 1080, heightPx)
        return view
    }

    @Test
    fun `높이 50퍼센트에서는 키 줄 높이와 상하 여백이 함께 줄어든다`() {
        val s100 = KeyboardSettings.DEFAULT
        val s50 = s100.copy(keyboardHeightPercent = 50)
        val v100 = buildStandaloneKeyboard(s100)
        val v50 = buildStandaloneKeyboard(s50)

        val r100 = v100.keyRectFor("ㅂ")!!
        val r50 = v50.keyRectFor("ㅂ")!!
        assertEquals(52f, r100.height(), 1.5f)
        assertEquals(26f, r50.height(), 1.5f)
        assertEquals(4f, r100.top, 1.5f)
        assertEquals(2f, r50.top, 1.5f)

        // v1.0.6: 3줄 첫 칸 빈칸(SPACER)은 터치 근접 보정이 켜져 있으면 같은 줄의 가장 가까운 유효 키(ㅋ)로 흡수된다.
        val spacer = v50.keyRectFor("", KeyKind.SPACER)
        assertNotNull(spacer)
        val events = RecordingEvents()
        v50.events = events
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, spacer!!.centerX(), spacer.centerY(), 0)
        assertTrue("터치 근접 보정이 켜져 있으면 빈칸도 인접 키로 흡수되어야 합니다", v50.dispatchTouchEvent(down))
        down.recycle()
        val up = MotionEvent.obtain(0, 20, MotionEvent.ACTION_UP, spacer.centerX(), spacer.centerY(), 0)
        v50.dispatchTouchEvent(up)
        up.recycle()
        assertEquals("빈칸은 ㅋ 로 보정됩니다", listOf("ㅋ"), events.chars)

        // 터치 근접 보정이 꺼져 있으면 빈칸은 종전처럼 터치를 받지 않는다.
        val strict = buildStandaloneKeyboard(s100.copy(touchCorrection = false))
        val strictSpacer = strict.keyRectFor("", KeyKind.SPACER)!!
        val downStrict = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, strictSpacer.centerX(), strictSpacer.centerY(), 0)
        assertFalse("보정 OFF 빈칸은 터치를 받지 않아야 합니다", strict.dispatchTouchEvent(downStrict))
        downStrict.recycle()
    }

    @Test
    fun `스페이스 드래그 중 부모 intercept 를 막고 왕복 드래그를 커서 이동으로 반영한다`() {
        val parent = RecordingParent(context)
        val view = KeyboardView(context)
        val events = RecordingEvents()
        view.events = events
        val settings = KeyboardSettings.DEFAULT
        val rows = KeyLayouts.korean(settings, shiftActive = false, numberRowVisible = false)
        val heightPx = KeyboardGeometry.contentHeightDp(rows.size, settings).roundToInt()
        parent.addView(view, FrameLayout.LayoutParams(1080, heightPx))
        view.configure(rows, settings, KeyboardTheme.palette(ThemePreset.LIGHT), false)
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        parent.layout(0, 0, 1080, heightPx)

        val rect = view.keyRectFor("스페이스", KeyKind.SPACE)!!
        val cx = rect.centerX()
        val cy = rect.centerY()
        val step = 26f * context.resources.displayMetrics.density

        fun send(action: Int, x: Float, t: Long) {
            val ev = MotionEvent.obtain(0, t, action, x, cy, 0)
            view.dispatchTouchEvent(ev)
            ev.recycle()
        }

        send(MotionEvent.ACTION_DOWN, cx, 0)
        assertTrue("ACTION_DOWN 에서 부모 intercept 를 막아야 합니다", parent.disallowCalls.firstOrNull() == true)

        send(MotionEvent.ACTION_MOVE, cx + step * 2f, 10)
        assertEquals(listOf(1, 1), events.cursorMoves)

        // 되돌리면 커서도 반대로 돌아온다.
        send(MotionEvent.ACTION_MOVE, cx + step, 20)
        assertEquals(listOf(1, 1, -1), events.cursorMoves)

        send(MotionEvent.ACTION_MOVE, cx - step * 2f, 30)
        assertEquals(listOf(1, 1, -1, -1, -1, -1), events.cursorMoves)

        send(MotionEvent.ACTION_UP, cx - step * 2f, 40)
        assertEquals("드래그 후에는 스페이스를 입력하지 않습니다", 0, events.spaces)
        assertEquals("ACTION_UP 에서 intercept 차단을 풀어야 합니다", false, parent.disallowCalls.lastOrNull())

        // 움직이지 않고 누르면 띄어쓰기 입력
        send(MotionEvent.ACTION_DOWN, cx, 100)
        send(MotionEvent.ACTION_UP, cx, 110)
        assertEquals(1, events.spaces)
    }

    @Test
    fun `특수문자 페이지 키 1-2 와 2-2 는 페이지 전환 이벤트를 보낸다`() {
        val view = KeyboardView(context)
        val events = RecordingEvents()
        view.events = events
        val settings = KeyboardSettings.DEFAULT
        val rows = KeyLayouts.symbols("한글", page = 0)
        val heightPx = KeyboardGeometry.contentHeightDp(rows.size, settings).roundToInt()
        view.configure(rows, settings, KeyboardTheme.palette(ThemePreset.LIGHT), false)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 1080, heightPx)

        val pageKey = view.keyRectFor("1/2", KeyKind.SYMBOLS_PAGE)!!
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, pageKey.centerX(), pageKey.centerY(), 0)
        val up = MotionEvent.obtain(0, 20, MotionEvent.ACTION_UP, pageKey.centerX(), pageKey.centerY(), 0)
        view.dispatchTouchEvent(down)
        view.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
        assertEquals(1, events.symbolsPageToggles)

        // 물음표 키가 실제로 배치되어 있고 누르면 '?' 가 입력된다.
        val qKey = view.keyRectFor("?", KeyKind.CHAR)
        assertNotNull("기호 레이어에 ? 키가 있어야 합니다", qKey)
        val d2 = MotionEvent.obtain(0, 100, MotionEvent.ACTION_DOWN, qKey!!.centerX(), qKey.centerY(), 0)
        val u2 = MotionEvent.obtain(0, 120, MotionEvent.ACTION_UP, qKey.centerX(), qKey.centerY(), 0)
        view.dispatchTouchEvent(d2)
        view.dispatchTouchEvent(u2)
        d2.recycle()
        u2.recycle()
        assertEquals(listOf("?"), events.chars)
    }
}
