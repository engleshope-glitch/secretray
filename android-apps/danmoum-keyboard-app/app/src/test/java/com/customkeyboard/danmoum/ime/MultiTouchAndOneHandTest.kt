package com.customkeyboard.danmoum.ime

import android.app.Activity
import android.content.Context
import android.graphics.RectF
import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.customkeyboard.danmoum.MainActivity
import com.customkeyboard.danmoum.core.HandMode
import com.customkeyboard.danmoum.core.KeyKind
import com.customkeyboard.danmoum.core.KeyLayouts
import com.customkeyboard.danmoum.core.KeyRow
import com.customkeyboard.danmoum.core.KeyboardGeometry
import com.customkeyboard.danmoum.core.KeyboardSettings
import com.customkeyboard.danmoum.core.ThemePreset
import com.customkeyboard.danmoum.data.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.math.roundToInt

/**
 * v1.0.6 검증:
 *  1. 멀티터치 키 롤오버: 손가락 1 눌림 → 손가락 2 눌림(1번 키 즉시 입력) → 손가락 1 뗌 → 손가락 2 뗌(2번 키 입력).
 *  2. 롱프레스 뒤 두 번째 손가락이 와도 중복 입력하지 않는다.
 *  3. 빠른 교차 타이핑에서 연타 간격(doubleTapMs)이 롤오버와 어긋나지 않는다.
 *  4. 스침 오타 방지 히스테리시스: 누른 키 경계에서 10dp 이상 벗어나야 다른 키로 바뀐다.
 *  5. 터치 근접 보정: 키 사이 gap·SPACER 빈칸이 가장 가까운 유효 키로 흡수된다.
 *  6. 한손 모드(전체/왼손/오른손): 본체 폭 84% 좌/우 정렬, 반대편 전환·전체 복귀 버튼, 설정 저장.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MultiTouchAndOneHandTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val density = context.resources.displayMetrics.density

    private class RecordingEvents : KeyboardView.Events {
        val chars = ArrayList<String>()
        val charTimes = ArrayList<Long>()
        val alternates = ArrayList<String>()
        val cursorMoves = ArrayList<Int>()
        val handModes = ArrayList<HandMode>()
        var spaces = 0
        var backspaces = 0

        override fun onCharacter(label: String, now: Long) {
            chars.add(label)
            charTimes.add(now)
        }

        override fun onAlternate(alternate: String) {
            alternates.add(alternate)
        }

        override fun onShiftToggle() = Unit
        override fun onBackspace() {
            backspaces++
        }

        override fun onDeleteWord() = Unit
        override fun onEnter() = Unit
        override fun onSpace() {
            spaces++
        }

        override fun onLanguageToggle() = Unit
        override fun onSymbolsToggle() = Unit
        override fun onSymbolsPageToggle() = Unit
        override fun onCursorMove(direction: Int) {
            cursorMoves.add(direction)
        }

        override fun onHandModeChange(mode: HandMode) {
            handModes.add(mode)
        }
    }

    private fun multiEvent(
        downTime: Long,
        eventTime: Long,
        action: Int,
        ids: IntArray,
        xs: FloatArray,
        ys: FloatArray,
    ): MotionEvent {
        val props = Array(ids.size) { i ->
            MotionEvent.PointerProperties().apply {
                id = ids[i]
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coords = Array(ids.size) { i ->
            MotionEvent.PointerCoords().apply {
                x = xs[i]
                y = ys[i]
                pressure = 1f
                size = 1f
            }
        }
        return MotionEvent.obtain(
            downTime, eventTime, action, ids.size, props, coords,
            0, 0, 1f, 1f, 0, 0, 0, 0,
        )
    }

    private fun pointerAction(masked: Int, index: Int): Int =
        masked or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)

    private inner class ViewHarness(
        val settings: KeyboardSettings = KeyboardSettings.DEFAULT,
        rowsOverride: List<KeyRow>? = null,
        val widthPx: Int = 1080,
    ) {
        val view = KeyboardView(context)
        val events = RecordingEvents()
        val rows: List<KeyRow> = rowsOverride ?: KeyLayouts.korean(settings, false, false)
        val heightPx: Int

        init {
            view.events = events
            view.configure(rows, settings, KeyboardTheme.palette(ThemePreset.LIGHT), false)
            heightPx = (KeyboardGeometry.contentHeightDp(rows.size, settings) * density).roundToInt()
            view.measure(
                View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, widthPx, heightPx)
        }

        fun rect(label: String, kind: KeyKind? = null): RectF =
            view.keyRectFor(label, kind) ?: error("키 '$label' 를 찾지 못했습니다")

        fun dispatch(ev: MotionEvent): Boolean {
            val handled = view.dispatchTouchEvent(ev)
            ev.recycle()
            return handled
        }

        fun tap(label: String, eventTime: Long, kind: KeyKind? = null) {
            val r = rect(label, kind)
            dispatch(multiEvent(0, eventTime, MotionEvent.ACTION_DOWN, intArrayOf(0), floatArrayOf(r.centerX()), floatArrayOf(r.centerY())))
            dispatch(multiEvent(0, eventTime + 20, MotionEvent.ACTION_UP, intArrayOf(0), floatArrayOf(r.centerX()), floatArrayOf(r.centerY())))
        }
    }

    // ---- 1. 멀티터치 키 롤오버 ----

    @Test
    fun `손가락 1 눌림 뒤 손가락 2 가 닿으면 1번 키가 즉시 입력되고 2번 키는 손을 뗄 때 입력된다`() {
        val h = ViewHarness()
        val r1 = h.rect("ㅂ")
        val r2 = h.rect("ㅗ")
        val x1 = r1.centerX(); val y1 = r1.centerY()
        val x2 = r2.centerX(); val y2 = r2.centerY()

        // 손가락 1(id 0) ㅂ 누름
        assertTrue(
            h.dispatch(multiEvent(1000, 1000, MotionEvent.ACTION_DOWN, intArrayOf(0), floatArrayOf(x1), floatArrayOf(y1))),
        )
        assertTrue("손을 떼기 전에는 입력되지 않는다", h.events.chars.isEmpty())

        // 손가락 2(id 1) ㅗ 누름 → 1번 키(ㅂ)가 즉시 확정된다.
        h.dispatch(
            multiEvent(
                1000, 1050, pointerAction(MotionEvent.ACTION_POINTER_DOWN, 1),
                intArrayOf(0, 1), floatArrayOf(x1, x2), floatArrayOf(y1, y2),
            ),
        )
        assertEquals(listOf("ㅂ"), h.events.chars)

        // 손가락 1 뗌(비활성 포인터) → 아무 일도 없다.
        h.dispatch(
            multiEvent(
                1000, 1100, pointerAction(MotionEvent.ACTION_POINTER_UP, 0),
                intArrayOf(0, 1), floatArrayOf(x1, x2), floatArrayOf(y1, y2),
            ),
        )
        assertEquals(listOf("ㅂ"), h.events.chars)

        // 손가락 2 뗌 → 2번 키(ㅗ)가 입력된다.
        h.dispatch(multiEvent(1000, 1150, MotionEvent.ACTION_UP, intArrayOf(1), floatArrayOf(x2), floatArrayOf(y2)))
        assertEquals(listOf("ㅂ", "ㅗ"), h.events.chars)
        // 입력 시각은 이벤트 시각(같은 uptime 기준)을 쓴다.
        assertEquals(listOf(1050L, 1150L), h.events.charTimes)
    }

    @Test
    fun `활성 포인터가 먼저 떨어지면 해당 키를 입력하고 남은 손가락은 다시 입력하지 않는다`() {
        val h = ViewHarness()
        val r1 = h.rect("ㅂ")
        val r2 = h.rect("ㅗ")
        val x1 = r1.centerX(); val y1 = r1.centerY()
        val x2 = r2.centerX(); val y2 = r2.centerY()

        h.dispatch(multiEvent(2000, 2000, MotionEvent.ACTION_DOWN, intArrayOf(0), floatArrayOf(x1), floatArrayOf(y1)))
        h.dispatch(
            multiEvent(
                2000, 2050, pointerAction(MotionEvent.ACTION_POINTER_DOWN, 1),
                intArrayOf(0, 1), floatArrayOf(x1, x2), floatArrayOf(y1, y2),
            ),
        )
        assertEquals(listOf("ㅂ"), h.events.chars)

        // 손가락 2(활성 포인터)가 먼저 떨어진다.
        h.dispatch(
            multiEvent(
                2000, 2100, pointerAction(MotionEvent.ACTION_POINTER_UP, 1),
                intArrayOf(0, 1), floatArrayOf(x1, x2), floatArrayOf(y1, y2),
            ),
        )
        assertEquals(listOf("ㅂ", "ㅗ"), h.events.chars)

        // 남은 손가락 1(id 0)이 마지막으로 떨어진다 → 이미 확정한 ㅂ 을 다시 입력하지 않는다.
        h.dispatch(multiEvent(2000, 2150, MotionEvent.ACTION_UP, intArrayOf(0), floatArrayOf(x1), floatArrayOf(y1)))
        assertEquals(listOf("ㅂ", "ㅗ"), h.events.chars)
    }

    @Test
    fun `첫 손가락 롱프레스가 실행된 뒤 두 번째 손가락이 닿으면 중복 입력 없이 두 번째 키를 이어 받는다`() {
        val h = ViewHarness()
        val r1 = h.rect("ㄱ")
        val r2 = h.rect("ㅏ")
        val x1 = r1.centerX(); val y1 = r1.centerY()
        val x2 = r2.centerX(); val y2 = r2.centerY()

        h.dispatch(multiEvent(3000, 3000, MotionEvent.ACTION_DOWN, intArrayOf(0), floatArrayOf(x1), floatArrayOf(y1)))
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(460))
        assertEquals(listOf("$"), h.events.alternates)

        // 두 번째 손가락이 닿아도 롱프레스로 이미 처리한 ㄱ 을 일반 글자로 또 넣지 않는다.
        h.dispatch(
            multiEvent(
                3000, 3500, pointerAction(MotionEvent.ACTION_POINTER_DOWN, 1),
                intArrayOf(0, 1), floatArrayOf(x1, x2), floatArrayOf(y1, y2),
            ),
        )
        assertTrue(h.events.chars.isEmpty())

        h.dispatch(
            multiEvent(
                3000, 3550, pointerAction(MotionEvent.ACTION_POINTER_UP, 0),
                intArrayOf(0, 1), floatArrayOf(x1, x2), floatArrayOf(y1, y2),
            ),
        )
        h.dispatch(multiEvent(3000, 3600, MotionEvent.ACTION_UP, intArrayOf(1), floatArrayOf(x2), floatArrayOf(y2)))
        assertEquals(listOf("ㅏ"), h.events.chars)
        assertEquals(listOf("$"), h.events.alternates)
    }

    @Test
    fun `스페이스 커서 드래그 중에는 두 번째 손가락이 닿아도 스페이스 이동이 유지된다`() {
        val h = ViewHarness()
        val r1 = h.rect("스페이스", KeyKind.SPACE)
        val r2 = h.rect("ㅗ")
        val x1 = r1.centerX(); val y1 = r1.centerY()
        val x2 = r2.centerX(); val y2 = r2.centerY()
        val step = 26f * density

        h.dispatch(multiEvent(4000, 4000, MotionEvent.ACTION_DOWN, intArrayOf(0), floatArrayOf(x1), floatArrayOf(y1)))
        h.dispatch(multiEvent(4000, 4010, MotionEvent.ACTION_MOVE, intArrayOf(0), floatArrayOf(x1 + step * 2f), floatArrayOf(y1)))
        assertEquals(listOf(1, 1), h.events.cursorMoves)

        // 두 번째 손가락이 닿아도 스페이스 커서 이동을 끊지 않는다.
        h.dispatch(
            multiEvent(
                4000, 4020, pointerAction(MotionEvent.ACTION_POINTER_DOWN, 1),
                intArrayOf(0, 1), floatArrayOf(x1 + step * 2f, x2), floatArrayOf(y1, y2),
            ),
        )
        assertTrue(h.events.chars.isEmpty())
        // 활성 포인터는 여전히 손가락 1(스페이스)이다.
        h.dispatch(multiEvent(4000, 4030, MotionEvent.ACTION_MOVE, intArrayOf(0, 1), floatArrayOf(x1 + step * 3f, x2), floatArrayOf(y1, y2)))
        assertEquals(listOf(1, 1, 1), h.events.cursorMoves)

        h.dispatch(multiEvent(4000, 4040, MotionEvent.ACTION_UP, intArrayOf(0), floatArrayOf(x1 + step * 3f), floatArrayOf(y1)))
        assertEquals("드래그 후에는 스페이스를 입력하지 않는다", 0, h.events.spaces)
    }

    // ---- 2. 실제 입력기(InputConnection) 경로의 빠른 교차 타이핑 ----

    private inner class ServiceHarness(settings: KeyboardSettings = KeyboardSettings.DEFAULT) {
        val activity: Activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val edit = EditText(activity)
        val service: DanmoumImeService
        val root: KeyboardRootView
        val keyboardView: KeyboardView
        val widthPx: Int

        init {
            Prefs(activity).saveSettings(settings)
            activity.setContentView(edit)
            edit.requestFocus()
            service = Robolectric.buildService(DanmoumImeService::class.java).create().get()
            root = service.onCreateInputView() as KeyboardRootView
            service.onStartInputView(
                EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT },
                false,
            )
            val ic: InputConnection = edit.onCreateInputConnection(EditorInfo())!!
            val cls = InputMethodService::class.java
            for (name in listOf("mStartedInputConnection", "mInputConnection")) {
                val f = cls.getDeclaredField(name)
                f.isAccessible = true
                f.set(service, ic)
            }
            root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            root.layout(0, 0, 1080, root.measuredHeight)
            keyboardView = checkNotNull(findKeyboardView(root))
            widthPx = keyboardView.width
        }

        fun rect(label: String, kind: KeyKind? = null): RectF =
            keyboardView.keyRectFor(label, kind) ?: error("키 '$label' 를 찾지 못했습니다")

        fun dispatch(ev: MotionEvent): Boolean {
            val handled = keyboardView.dispatchTouchEvent(ev)
            ev.recycle()
            return handled
        }

        val text: String get() = edit.text.toString()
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

    @Test
    fun `실제 입력기에서 손가락 교차로 ㅂ 과 ㅗ 를 빠르게 치면 보 로 입력된다`() {
        val h = ServiceHarness()
        val r1 = h.rect("ㅂ")
        val r2 = h.rect("ㅗ")
        val x1 = r1.centerX(); val y1 = r1.centerY()
        val x2 = r2.centerX(); val y2 = r2.centerY()

        h.dispatch(multiEvent(10000, 10000, MotionEvent.ACTION_DOWN, intArrayOf(0), floatArrayOf(x1), floatArrayOf(y1)))
        h.dispatch(
            multiEvent(
                10000, 10030, pointerAction(MotionEvent.ACTION_POINTER_DOWN, 1),
                intArrayOf(0, 1), floatArrayOf(x1, x2), floatArrayOf(y1, y2),
            ),
        )
        h.dispatch(
            multiEvent(
                10000, 10060, pointerAction(MotionEvent.ACTION_POINTER_UP, 0),
                intArrayOf(0, 1), floatArrayOf(x1, x2), floatArrayOf(y1, y2),
            ),
        )
        h.dispatch(multiEvent(10000, 10090, MotionEvent.ACTION_UP, intArrayOf(1), floatArrayOf(x2), floatArrayOf(y2)))
        assertEquals("보", h.text)
    }

    @Test
    fun `실제 입력기에서 키 경계 1dp 빗나간 자모 터치도 근접 보정으로 정확히 조합된다`() {
        val h = ServiceHarness()
        val rG = h.rect("ㄱ")
        val rA = h.rect("ㅏ")
        // ㄱ 오른쪽 경계 1dp 바깥(gap 안, ㄱ 이 더 가깝다) → ㄱ
        val gx = rG.right + 1f * density
        val gy = rG.centerY()
        h.dispatch(multiEvent(30000, 30000, MotionEvent.ACTION_DOWN, intArrayOf(0), floatArrayOf(gx), floatArrayOf(gy)))
        h.dispatch(multiEvent(30000, 30020, MotionEvent.ACTION_UP, intArrayOf(0), floatArrayOf(gx), floatArrayOf(gy)))
        // ㅏ 왼쪽 경계 1dp 바깥(gap 안, ㅏ 가 더 가깝다) → ㅏ
        val ax = rA.left - 1f * density
        val ay = rA.centerY()
        h.dispatch(multiEvent(30050, 30050, MotionEvent.ACTION_DOWN, intArrayOf(0), floatArrayOf(ax), floatArrayOf(ay)))
        h.dispatch(multiEvent(30050, 30070, MotionEvent.ACTION_UP, intArrayOf(0), floatArrayOf(ax), floatArrayOf(ay)))
        assertEquals("가", h.text)
    }

    @Test
    fun `롤오버로 같은 키를 빠르게 교차 연타하면 연타 간격 안에서 쌍자음이 된다`() {
        val h = ServiceHarness()
        val r1 = h.rect("ㄱ")
        val x1 = r1.centerX(); val y1 = r1.centerY()

        h.dispatch(multiEvent(20000, 20000, MotionEvent.ACTION_DOWN, intArrayOf(0), floatArrayOf(x1), floatArrayOf(y1)))
        h.dispatch(
            multiEvent(
                20000, 20040, pointerAction(MotionEvent.ACTION_POINTER_DOWN, 1),
                intArrayOf(0, 1), floatArrayOf(x1, x1), floatArrayOf(y1, y1),
            ),
        )
        h.dispatch(
            multiEvent(
                20000, 20055, pointerAction(MotionEvent.ACTION_POINTER_UP, 0),
                intArrayOf(0, 1), floatArrayOf(x1, x1), floatArrayOf(y1, y1),
            ),
        )
        h.dispatch(multiEvent(20000, 20080, MotionEvent.ACTION_UP, intArrayOf(1), floatArrayOf(x1), floatArrayOf(y1)))

        // 40ms 간격으로 ㄱ 두 번(롤오버) → ㄲ. 이어서 ㅏ → 까
        val rV = h.rect("ㅏ")
        h.dispatch(multiEvent(20100, 20100, MotionEvent.ACTION_DOWN, intArrayOf(0), floatArrayOf(rV.centerX()), floatArrayOf(rV.centerY())))
        h.dispatch(multiEvent(20100, 20150, MotionEvent.ACTION_UP, intArrayOf(0), floatArrayOf(rV.centerX()), floatArrayOf(rV.centerY())))
        assertEquals("까", h.text)
    }

    // ---- 3. 스침 오타 방지 히스테리시스 ----

    @Test
    fun `키 경계를 살짝 넘은 미끄러짐은 원래 누른 키를 유지한다`() {
        val h = ViewHarness()
        val rB = h.rect("ㅂ")
        val rJ = h.rect("ㅈ")
        val y = rB.centerY()

        // ㅂ 을 누른 채 ㅈ 경계를 3dp 살짝 넘는다 → 히스테리시스(10dp) 안이라 ㅂ 유지.
        h.dispatch(multiEvent(0, 0, MotionEvent.ACTION_DOWN, intArrayOf(0), floatArrayOf(rB.centerX()), floatArrayOf(y)))
        h.dispatch(multiEvent(0, 10, MotionEvent.ACTION_MOVE, intArrayOf(0), floatArrayOf(rB.right + 3f * density), floatArrayOf(y)))
        h.dispatch(multiEvent(0, 20, MotionEvent.ACTION_UP, intArrayOf(0), floatArrayOf(rB.right + 3f * density), floatArrayOf(y)))
        assertEquals(listOf("ㅂ"), h.events.chars)

        // 키 안에서 조금 미끄러진 경우도 그대로 ㅂ.
        h.dispatch(multiEvent(100, 100, MotionEvent.ACTION_DOWN, intArrayOf(0), floatArrayOf(rB.centerX()), floatArrayOf(y)))
        h.dispatch(multiEvent(100, 110, MotionEvent.ACTION_MOVE, intArrayOf(0), floatArrayOf(rB.left + 4f * density), floatArrayOf(rB.centerY() - 6f * density)))
        h.dispatch(multiEvent(100, 120, MotionEvent.ACTION_UP, intArrayOf(0), floatArrayOf(rB.left + 4f * density), floatArrayOf(rB.centerY() - 6f * density)))
        assertEquals(listOf("ㅂ", "ㅂ"), h.events.chars)

        // 일부러 ㅈ 중심까지 밀면(10dp 이상 이탈) ㅈ 으로 바뀐다.
        h.dispatch(multiEvent(200, 200, MotionEvent.ACTION_DOWN, intArrayOf(0), floatArrayOf(rB.centerX()), floatArrayOf(y)))
        h.dispatch(multiEvent(200, 210, MotionEvent.ACTION_MOVE, intArrayOf(0), floatArrayOf(rJ.centerX()), floatArrayOf(y)))
        h.dispatch(multiEvent(200, 220, MotionEvent.ACTION_UP, intArrayOf(0), floatArrayOf(rJ.centerX()), floatArrayOf(y)))
        assertEquals(listOf("ㅂ", "ㅂ", "ㅈ"), h.events.chars)
    }

    // ---- 4. 터치 근접 보정(gap · SPACER) ----

    @Test
    fun `키 사이 gap 은 가장 가까운 유효 키로 흡수된다`() {
        val h = ViewHarness()
        val rB = h.rect("ㅂ")
        val rJ = h.rect("ㅈ")
        // gap 의 ㅈ 쪽 가장자리(ㅂ 오른쪽 경계 + gap*0.8) → ㅈ 이 더 가깝다.
        val gapX = rB.right + (rJ.left - rB.right) * 0.8f
        val gapY = rB.centerY()
        assertTrue(
            "터치 보정 ON 이면 gap 도 키로 인식해야 합니다",
            h.dispatch(multiEvent(0, 0, MotionEvent.ACTION_DOWN, intArrayOf(0), floatArrayOf(gapX), floatArrayOf(gapY))),
        )
        h.dispatch(multiEvent(0, 20, MotionEvent.ACTION_UP, intArrayOf(0), floatArrayOf(gapX), floatArrayOf(gapY)))
        assertEquals(listOf("ㅈ"), h.events.chars)
    }

    @Test
    fun `SPACER 빈칸은 같은 줄의 가장 가까운 유효 키로 흡수된다`() {
        val h = ViewHarness()
        val spacer = h.rect("", KeyKind.SPACER)
        assertTrue(
            h.dispatch(
                multiEvent(
                    0, 0, MotionEvent.ACTION_DOWN,
                    intArrayOf(0), floatArrayOf(spacer.centerX()), floatArrayOf(spacer.centerY()),
                ),
            ),
        )
        h.dispatch(
            multiEvent(
                0, 20, MotionEvent.ACTION_UP,
                intArrayOf(0), floatArrayOf(spacer.centerX()), floatArrayOf(spacer.centerY()),
            ),
        )
        assertEquals(listOf("ㅋ"), h.events.chars)
    }

    @Test
    fun `터치 근접 보정을 끄면 gap 과 SPACER 는 입력되지 않는다`() {
        val settings = KeyboardSettings.DEFAULT.copy(touchCorrection = false)
        val h = ViewHarness(settings)
        val rB = h.rect("ㅂ")
        val rJ = h.rect("ㅈ")
        val gapX = rB.right + (rJ.left - rB.right) * 0.5f
        assertFalse(
            h.dispatch(multiEvent(0, 0, MotionEvent.ACTION_DOWN, intArrayOf(0), floatArrayOf(gapX), floatArrayOf(rB.centerY()))),
        )
        val spacer = h.rect("", KeyKind.SPACER)
        assertFalse(
            h.dispatch(
                multiEvent(
                    10, 10, MotionEvent.ACTION_DOWN,
                    intArrayOf(0), floatArrayOf(spacer.centerX()), floatArrayOf(spacer.centerY()),
                ),
            ),
        )
        assertTrue(h.events.chars.isEmpty())
    }

    // ---- 5. 한손 모드 ----

    @Test
    fun `한손 모드 설정 기본값은 전체이고 저장후 다시 불러올 수 있다`() {
        val d = KeyboardSettings.DEFAULT
        assertEquals(HandMode.FULL, d.handMode)
        assertEquals(HandMode.RIGHT, HandMode.fromKey("RIGHT"))
        assertEquals(HandMode.FULL, HandMode.fromKey("UNKNOWN"))
        assertEquals(HandMode.LEFT, HandMode.fromKey(null, HandMode.LEFT))

        val prefs = Prefs(context)
        prefs.saveSettings(KeyboardSettings.DEFAULT.copy(handMode = HandMode.LEFT))
        assertEquals(HandMode.LEFT, Prefs(context).loadSettings().handMode)
        prefs.saveSettings(KeyboardSettings.DEFAULT.copy(handMode = HandMode.RIGHT))
        assertEquals(HandMode.RIGHT, Prefs(context).loadSettings().handMode)
        prefs.saveSettings(KeyboardSettings.DEFAULT)
        assertEquals(HandMode.FULL, Prefs(context).loadSettings().handMode)
    }

    @Test
    fun `한손 모드 폭 비율과 정렬 좌표가 84퍼센트로 계산된다`() {
        val full = KeyboardSettings.DEFAULT
        val left = full.copy(handMode = HandMode.LEFT)
        val right = full.copy(handMode = HandMode.RIGHT)
        assertEquals(1f, KeyboardGeometry.handWidthRatio(full), 0.0001f)
        assertEquals(0.84f, KeyboardGeometry.handWidthRatio(left), 0.0001f)
        assertEquals(0.84f, KeyboardGeometry.handWidthRatio(right), 0.0001f)
        assertTrue(KeyboardGeometry.HAND_WIDTH_RATIO in 0.82f..0.85f)
        assertEquals(0f, KeyboardGeometry.handBodyLeft(full, 1000f), 0.001f)
        assertEquals(0f, KeyboardGeometry.handBodyLeft(left, 1000f), 0.001f)
        assertEquals(160f, KeyboardGeometry.handBodyLeft(right, 1000f), 0.001f)
    }

    @Test
    fun `왼손 모드는 왼쪽 84퍼센트 안에 배치되고 반대편에 전환 버튼이 생긴다`() {
        val settings = KeyboardSettings.DEFAULT.copy(handMode = HandMode.LEFT)
        val h = ViewHarness(settings)
        val rects = h.view.placedRectsForTest().map { it.second }
        val minLeft = rects.minOf { it.left }
        val maxRight = rects.maxOf { it.right }
        val bodyRight = h.widthPx * 0.84f
        assertTrue("왼손 모드는 왼쪽 여백부터 시작해야 합니다: $minLeft", minLeft >= 4f * density - 0.5f)
        assertTrue("왼손 모드 본체는 84% 안에 들어와야 합니다: $maxRight > $bodyRight", maxRight <= bodyRight + 1f)
        assertTrue("본체 오른쪽 빈 공간이 있어야 합니다", bodyRight - maxRight >= 3f * density)

        val arrow = h.view.handButtonRectFor(HandMode.RIGHT)
        val fullBtn = h.view.handButtonRectFor(HandMode.FULL)
        assertNotNull("왼손 모드에는 오른손 전환 버튼이 있어야 합니다", arrow)
        assertNotNull("왼손 모드에는 전체 복귀 버튼이 있어야 합니다", fullBtn)
        assertTrue("버튼은 반대편 빈 공간에 있어야 합니다", arrow!!.left >= bodyRight - 0.5f)
        // 키 폭도 전체 모드보다 84% 수준으로 줄어든다.
        val fullH = ViewHarness(KeyboardSettings.DEFAULT)
        val wFull = fullH.rect("ㅂ").width()
        val wLeft = h.rect("ㅂ").width()
        assertEquals(0.84f, wLeft / wFull, 0.02f)
    }

    @Test
    fun `오른손 모드는 오른쪽 84퍼센트에 붙고 왼쪽 빈 공간에 버튼이 생긴다`() {
        val settings = KeyboardSettings.DEFAULT.copy(handMode = HandMode.RIGHT)
        val h = ViewHarness(settings)
        val rects = h.view.placedRectsForTest().map { it.second }
        val minLeft = rects.minOf { it.left }
        val maxRight = rects.maxOf { it.right }
        assertTrue("오른손 모드는 오른쪽 정렬이어야 합니다: $minLeft", minLeft >= h.widthPx * 0.16f - 0.5f)
        assertTrue("오른손 모드는 오른쪽 끝 여백 안에 들어와야 합니다: $maxRight", maxRight <= h.widthPx - 4f * density + 0.5f)

        val arrow = h.view.handButtonRectFor(HandMode.LEFT)
        val fullBtn = h.view.handButtonRectFor(HandMode.FULL)
        assertNotNull(arrow)
        assertNotNull(fullBtn)
        assertTrue("버튼은 왼쪽 빈 공간에 있어야 합니다", arrow!!.right <= h.widthPx * 0.16f + 0.5f)
    }

    @Test
    fun `전체 모드에는 한손 전환 버튼이 없고 키가 화면 전체 폭을 쓴다`() {
        val h = ViewHarness(KeyboardSettings.DEFAULT)
        assertNull(h.view.handButtonRectFor(HandMode.RIGHT))
        assertNull(h.view.handButtonRectFor(HandMode.LEFT))
        assertNull(h.view.handButtonRectFor(HandMode.FULL))
        val rects = h.view.placedRectsForTest().map { it.second }
        assertTrue(rects.maxOf { it.right } > h.widthPx - 10f * density)
    }

    @Test
    fun `한손 전환 버튼을 누르면 반대쪽 손 모드와 전체 모드 변경 이벤트가 나온다`() {
        val h = ViewHarness(KeyboardSettings.DEFAULT.copy(handMode = HandMode.LEFT))
        val arrow = h.view.handButtonRectFor(HandMode.RIGHT)!!
        h.dispatch(multiEvent(0, 0, MotionEvent.ACTION_DOWN, intArrayOf(0), floatArrayOf(arrow.centerX()), floatArrayOf(arrow.centerY())))
        h.dispatch(multiEvent(0, 20, MotionEvent.ACTION_UP, intArrayOf(0), floatArrayOf(arrow.centerX()), floatArrayOf(arrow.centerY())))
        assertEquals(listOf(HandMode.RIGHT), h.events.handModes)
        assertTrue("버튼 터치는 글자를 입력하지 않는다", h.events.chars.isEmpty())

        val fullBtn = h.view.handButtonRectFor(HandMode.FULL)!!
        h.dispatch(multiEvent(100, 100, MotionEvent.ACTION_DOWN, intArrayOf(0), floatArrayOf(fullBtn.centerX()), floatArrayOf(fullBtn.centerY())))
        h.dispatch(multiEvent(100, 120, MotionEvent.ACTION_UP, intArrayOf(0), floatArrayOf(fullBtn.centerX()), floatArrayOf(fullBtn.centerY())))
        assertEquals(listOf(HandMode.RIGHT, HandMode.FULL), h.events.handModes)
    }

    @Test
    fun `키보드의 한손 전환 버튼으로 모드를 바꾸면 설정에 저장되고 배치가 바로 바뀐다`() {
        val h = ServiceHarness(KeyboardSettings.DEFAULT.copy(handMode = HandMode.LEFT))
        val width = h.keyboardView.width
        val beforeLeft = h.keyboardView.keyRectFor("ㅂ")!!.left
        assertTrue("왼손 모드는 왼쪽에 붙어 있어야 합니다: $beforeLeft", beforeLeft < width * 0.2f)

        val arrow = h.keyboardView.handButtonRectFor(HandMode.RIGHT)!!
        h.dispatch(multiEvent(0, 0, MotionEvent.ACTION_DOWN, intArrayOf(0), floatArrayOf(arrow.centerX()), floatArrayOf(arrow.centerY())))
        h.dispatch(multiEvent(0, 20, MotionEvent.ACTION_UP, intArrayOf(0), floatArrayOf(arrow.centerX()), floatArrayOf(arrow.centerY())))

        assertEquals(HandMode.RIGHT, Prefs(h.activity).loadSettings().handMode)
        val afterLeft = h.keyboardView.keyRectFor("ㅂ")!!.left
        assertTrue("전환 후에는 오른쪽으로 붙어야 합니다: $afterLeft", afterLeft >= width * 0.16f - 0.5f)
        assertEquals(View.VISIBLE, h.keyboardView.visibility)
    }

    @Test
    fun `설정 화면에 한손 모드 전체 왼손 오른손 선택이 있고 누르면 저장된다`() {
        Prefs(context).saveSettings(KeyboardSettings.DEFAULT)
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val views = collectViews(activity.findViewById(android.R.id.content))
        val texts = views.filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue("한손 모드 카드가 있어야 합니다", texts.any { it == "한손 모드" })
        assertTrue(texts.any { it == "전체" })
        assertTrue(texts.any { it == "왼손" })
        assertTrue(texts.any { it == "오른손" })
        val leftChip = views.filterIsInstance<TextView>().first { it.text == "왼손" }
        leftChip.performClick()
        assertEquals(HandMode.LEFT, Prefs(activity).loadSettings().handMode)
        val rightChip = views.filterIsInstance<TextView>().first { it.text == "오른손" }
        rightChip.performClick()
        assertEquals(HandMode.RIGHT, Prefs(activity).loadSettings().handMode)
        val fullChip = views.filterIsInstance<TextView>().first { it.text == "전체" }
        fullChip.performClick()
        assertEquals(HandMode.FULL, Prefs(activity).loadSettings().handMode)
    }

    private fun collectViews(view: View): List<View> {
        val out = ArrayList<View>()
        fun walk(v: View) {
            out.add(v)
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(view)
        return out
    }
}
