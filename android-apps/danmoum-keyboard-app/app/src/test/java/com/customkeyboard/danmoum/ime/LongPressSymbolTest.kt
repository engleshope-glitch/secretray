package com.customkeyboard.danmoum.ime

import android.content.Context
import android.graphics.Paint
import android.graphics.RectF
import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import com.customkeyboard.danmoum.core.DoubleConsonantMode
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
 * v1.0.5 검증:
 *  - 두 번 탭(기본)·시프트 모드에서 키를 꾹 누르면 쌍자음이 아니라 키 위에 표시된 기호가 입력된다.
 *  - 길게 누르기 모드에서는 12개 쌍자음·겹모음 키만 길게 누르기가 쌍자음·겹모음이고 나머지는 기호다.
 *  - 백스페이스(연속/단어 삭제)·스페이스(띄어쓰기/스와이프)의 기존 길게 누르기 동작은 그대로다.
 *  - 합성 중 한글이 있으면 기호를 넣기 전에 먼저 확정된다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LongPressSymbolTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val density = context.resources.displayMetrics.density
    private val scaledDensity = context.resources.displayMetrics.scaledDensity

    private class RecordingEvents : KeyboardView.Events {
        val chars = ArrayList<String>()
        val alternates = ArrayList<String>()
        val cursorMoves = ArrayList<Int>()
        var backspaces = 0
        var deleteWords = 0
        var spaces = 0
        var enters = 0
        var symbolToggles = 0
        var pageToggles = 0
        override fun onCharacter(label: String, now: Long) {
            chars.add(label)
        }

        override fun onAlternate(alternate: String) {
            alternates.add(alternate)
        }

        override fun onShiftToggle() = Unit
        override fun onBackspace() {
            backspaces++
        }

        override fun onDeleteWord() {
            deleteWords++
        }

        override fun onEnter() {
            enters++
        }

        override fun onSpace() {
            spaces++
        }

        override fun onLanguageToggle() = Unit
        override fun onSymbolsToggle() {
            symbolToggles++
        }

        override fun onSymbolsPageToggle() {
            pageToggles++
        }

        override fun onCursorMove(direction: Int) {
            cursorMoves.add(direction)
        }
    }

    private inner class ViewHarness(
        val settings: KeyboardSettings = KeyboardSettings.DEFAULT,
        rowsOverride: List<KeyRow>? = null,
        val widthPx: Int = 1080,
    ) {
        val view = KeyboardView(context)
        val events = RecordingEvents()
        val rows: List<KeyRow> = rowsOverride ?: KeyLayouts.korean(settings, false, false)
        val heightPx: Int
        val rowHeightPx: Float

        init {
            view.events = events
            view.configure(rows, settings, KeyboardTheme.palette(ThemePreset.LIGHT), false)
            heightPx = (KeyboardGeometry.contentHeightDp(rows.size, settings) * density).roundToInt()
            view.measure(
                View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, widthPx, heightPx)
            rowHeightPx = view.rowHeightPxForTest()
        }

        fun rect(label: String, kind: KeyKind? = null): RectF =
            view.keyRectFor(label, kind) ?: error("키 '$label' 를 찾지 못했습니다")

        fun down(label: String, kind: KeyKind? = null): MotionEvent {
            val r = rect(label, kind)
            val ev = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, r.centerX(), r.centerY(), 0)
            view.dispatchTouchEvent(ev)
            ev.recycle()
            return ev
        }

        fun up(label: String, kind: KeyKind? = null, eventTime: Long = 500L) {
            val r = rect(label, kind)
            val ev = MotionEvent.obtain(0, eventTime, MotionEvent.ACTION_UP, r.centerX(), r.centerY(), 0)
            view.dispatchTouchEvent(ev)
            ev.recycle()
        }

        fun longPress(label: String, kind: KeyKind? = null, holdMs: Long = 460L) {
            down(label, kind)
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(holdMs))
            up(label, kind, holdMs)
        }
    }

    // ---- 꾹 누르기 = 기호 (두 번 탭 기본 모드) ----

    @Test
    fun `두 번 탭 모드에서 ㄱ 을 꾹 누르면 쌍자음 ㄲ 이 아니라 기호 달러가 입력된다`() {
        val h = ViewHarness(KeyboardSettings.DEFAULT)
        h.longPress("ㄱ")
        assertEquals(listOf("$"), h.events.alternates)
        assertTrue("롱프레스는 탭 입력을 일으키지 않는다", h.events.chars.isEmpty())
    }

    @Test
    fun `두 번 탭 모드에서 모든 한글 자모 키의 꾹 누르기는 기호이고 쌍자음을 내지 않는다`() {
        val h = ViewHarness(KeyboardSettings.DEFAULT)
        val rows = KeyLayouts.korean(KeyboardSettings.DEFAULT, shiftActive = false, numberRowVisible = false)
        for (key in rows.flatMap { it.keys }.filter { it.kind == KeyKind.CHAR && it.isJamoTap }) {
            val target = h.view.longPressTargetFor(key.label)
            if (key.symbol != null) {
                assertEquals("자모 ${key.label} 꾹 누르기", key.symbol, target)
                assertFalse("자모 ${key.label} 꾹 누르기가 쌍자음이면 안 됩니다", target == key.alternate)
            } else {
                assertEquals("기호 없는 자모 ${key.label}", null, target)
            }
        }
        // 대표 자모 확인
        assertEquals("!", h.view.longPressTargetFor("ㅂ"))
        assertEquals("@", h.view.longPressTargetFor("ㅈ"))
        assertEquals("#", h.view.longPressTargetFor("ㄷ"))
        assertEquals("$", h.view.longPressTargetFor("ㄱ"))
        assertEquals("%", h.view.longPressTargetFor("ㅅ"))
        assertEquals("^", h.view.longPressTargetFor("ㅗ"))
        assertEquals("(", h.view.longPressTargetFor("ㅁ"))
        assertEquals(")", h.view.longPressTargetFor("ㄴ"))
        assertEquals("?", h.view.longPressTargetFor("ㅜ"))
        assertEquals("₩", h.view.longPressTargetFor("ㅡ"))
    }

    @Test
    fun `두 번 탭 모드에서 영문 자판과 문장부호 키의 꾹 누르기도 기호다`() {
        val englishRows = KeyLayouts.english(shiftActive = false, numberRowVisible = false)
        val h = ViewHarness(KeyboardSettings.DEFAULT, englishRows)
        assertEquals("1", h.view.longPressTargetFor("q"))
        assertEquals("0", h.view.longPressTargetFor("p"))
        assertEquals("@", h.view.longPressTargetFor("a"))
        assertEquals(")", h.view.longPressTargetFor("k"))
        assertEquals("/", h.view.longPressTargetFor("l"))
        assertEquals("+", h.view.longPressTargetFor("z"))
        assertEquals("?", h.view.longPressTargetFor("."))
        assertEquals("!", h.view.longPressTargetFor(","))
        h.longPress("q")
        assertEquals(listOf("1"), h.events.alternates)

        val hKo = ViewHarness(KeyboardSettings.DEFAULT)
        assertEquals("?", hKo.view.longPressTargetFor("."))
        assertEquals("!", hKo.view.longPressTargetFor(","))
        hKo.longPress(".")
        hKo.longPress(",")
        assertEquals(listOf("?", "!"), hKo.events.alternates)

        val symbolRows = KeyLayouts.symbols("한글", page = 0)
        val hSym = ViewHarness(KeyboardSettings.DEFAULT, symbolRows)
        assertEquals("?", hSym.view.longPressTargetFor(".", KeyKind.CHAR))
        hSym.longPress(".", KeyKind.CHAR)
        assertEquals(listOf("?"), hSym.events.alternates)
        // 기호 레이어 하단 줄의 쉼표·마침표도 꾹 누르면 ! / ? (3줄 쉼표는 기호 없는 일반 키)
        val symbolBottom = symbolRows.last().keys.associateBy { it.label }
        assertEquals("!", symbolBottom[","]?.symbol)
        assertEquals("?", symbolBottom["."]?.symbol)
    }

    // ---- 길게 누르기 모드에서는 기존 쌍자음·겹모음 동작 유지 ----

    @Test
    fun `길게 누르기 모드에서는 ㄱ 꾹 누르기가 여전히 ㄲ 이다`() {
        val settings = KeyboardSettings.DEFAULT.copy(doubleConsonantMode = DoubleConsonantMode.LONG_PRESS)
        val h = ViewHarness(settings)
        assertEquals("ㄲ", h.view.longPressTargetFor("ㄱ"))
        assertEquals("ㅃ", h.view.longPressTargetFor("ㅂ"))
        assertEquals("ㅛ", h.view.longPressTargetFor("ㅗ"))
        assertEquals("ㅒ", h.view.longPressTargetFor("ㅐ"))
        // 쌍자음·겹모음이 없는 키는 꾹 누르면 기호
        assertEquals("(", h.view.longPressTargetFor("ㅁ"))
        assertEquals("-", h.view.longPressTargetFor("ㅇ"))
        assertEquals("/", h.view.longPressTargetFor("ㅣ"))
        assertEquals("?", h.view.longPressTargetFor("."))
        h.longPress("ㄱ")
        h.longPress("ㅁ")
        assertEquals(listOf("ㄲ", "("), h.events.alternates)
    }

    @Test
    fun `시프트 모드에서도 꾹 누르기는 기호 전용이고 시프트 키는 그대로다`() {
        val settings = KeyboardSettings.DEFAULT.copy(doubleConsonantMode = DoubleConsonantMode.SHIFT)
        val h = ViewHarness(settings)
        assertNotNull(h.view.keyRectFor("⇧", KeyKind.SHIFT))
        assertEquals("$", h.view.longPressTargetFor("ㄱ"))
        assertEquals("!", h.view.longPressTargetFor("ㅂ"))
        h.longPress("ㄱ")
        assertEquals(listOf("$"), h.events.alternates)
    }

    // ---- 특수 키의 기존 길게 누르기 동작 보존 ----

    @Test
    fun `백스페이스 꾹 누르기는 연속 삭제로 유지된다`() {
        val h = ViewHarness(KeyboardSettings.DEFAULT)
        h.down("⌫", KeyKind.BACKSPACE)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        val afterLong = h.events.backspaces
        assertTrue("길게 누르면 우선 삭제하고 반복 삭제합니다: $afterLong", afterLong >= 2)
        h.up("⌫", KeyKind.BACKSPACE, 500)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
        assertEquals("손을 떼면 반복 삭제가 멈춥니다", afterLong, h.events.backspaces)
        assertTrue("백스페이스 꾹 누르기는 기호를 내지 않습니다", h.events.alternates.isEmpty())
    }

    @Test
    fun `백스페이스 단어 삭제 설정의 꾹 누르기도 유지된다`() {
        val settings = KeyboardSettings.DEFAULT.copy(backspaceLongPress = com.customkeyboard.danmoum.core.BackspaceLongPress.WORD)
        val h = ViewHarness(settings)
        h.down("⌫", KeyKind.BACKSPACE)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        assertTrue(h.events.deleteWords >= 1)
        h.up("⌫", KeyKind.BACKSPACE, 500)
        assertTrue(h.events.alternates.isEmpty())
    }

    @Test
    fun `스페이스는 꾹 눌러도 기호 없이 띄어쓰기만 하고 드래그 커서 이동이 유지된다`() {
        val h = ViewHarness(KeyboardSettings.DEFAULT)
        val r = h.rect("스페이스", KeyKind.SPACE)
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, r.centerX(), r.centerY(), 0)
        h.view.dispatchTouchEvent(down)
        down.recycle()
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        h.up("스페이스", KeyKind.SPACE, 500)
        assertEquals(1, h.events.spaces)
        assertTrue(h.events.alternates.isEmpty())

        // 좌우 드래그는 여전히 커서 이동
        val step = 26f * density
        val d2 = MotionEvent.obtain(0, 1000, MotionEvent.ACTION_DOWN, r.centerX(), r.centerY(), 0)
        h.view.dispatchTouchEvent(d2)
        d2.recycle()
        val m2 = MotionEvent.obtain(0, 1010, MotionEvent.ACTION_MOVE, r.centerX() + step * 2f, r.centerY(), 0)
        h.view.dispatchTouchEvent(m2)
        m2.recycle()
        h.up("스페이스", KeyKind.SPACE, 1020)
        assertEquals(listOf(1, 1), h.events.cursorMoves)
        assertEquals("드래그 후에는 띄어쓰기를 넣지 않습니다", 1, h.events.spaces)
    }

    @Test
    fun `키 팝업 라벨과 보조 기호는 롱프레스 대상 기호를 보여 준다`() {
        val h = ViewHarness(KeyboardSettings.DEFAULT)
        val spec = h.view.keySpecFor("ㄱ")!!
        assertEquals("$", spec.symbol)
        assertEquals("$", h.view.longPressTargetFor("ㄱ"))
        // 키 위 보조 기호 글자 크기는 50% 높이에서도 키 안에 들어온다.
        val s50 = KeyboardSettings.DEFAULT.copy(keyboardHeightPercent = 50)
        val h50 = ViewHarness(s50)
        val r = h50.rect("ㄱ")
        val subSize = h50.view.subLabelTextSizePx(r.height())
        val paint = Paint().apply { textSize = subSize }
        val fm = paint.fontMetrics
        val baseline = r.top + h50.view.subLabelTopPadPx(r.height()) - fm.ascent
        assertTrue("보조 기호 위쪽이 키 밖으로 나가면 안 됩니다", baseline + fm.ascent >= r.top - 0.01f)
        assertTrue("보조 기호 아래쪽이 키 밖으로 나가면 안 됩니다", baseline + fm.descent <= r.bottom + 0.01f)
        val right = r.right - h50.view.subLabelRightPadPx()
        assertTrue("보조 기호가 키 왼쪽으로 넘치면 안 됩니다", right - paint.measureText("$") >= r.left - 0.01f)
    }

    // ---- 실제 서비스: 합성 중 글자 확정 후 기호 입력 ----

    private class ServiceSession {
        val context: Context = ApplicationProvider.getApplicationContext()
        val edit = EditText(context)
        val service: DanmoumImeService

        init {
            Prefs(context).saveSettings(KeyboardSettings.DEFAULT)
            service = Robolectric.buildService(DanmoumImeService::class.java).create().get()
            service.onCreateInputView()
            service.onStartInputView(
                EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT },
                false,
            )
            val cls = InputMethodService::class.java
            val ic = edit.onCreateInputConnection(EditorInfo())!!
            for (name in listOf("mStartedInputConnection", "mInputConnection")) {
                val f = cls.getDeclaredField(name)
                f.isAccessible = true
                f.set(service, ic)
            }
        }

        val text: String get() = edit.text.toString()
    }

    @Test
    fun `합성 중인 한글이 있으면 기호를 넣기 전에 먼저 확정한다`() {
        val s = ServiceSession()
        s.service.onCharacter("ㄱ", 1L)
        s.service.onCharacter("ㅏ", 2L)
        assertEquals("가", s.text)
        assertTrue(android.view.inputmethod.BaseInputConnection.getComposingSpanStart(s.edit.text) >= 0)

        s.service.onAlternate("!")
        assertEquals("가!", s.text)
        assertEquals(
            "기호 입력 후 합성 영역이 남으면 안 됩니다",
            -1,
            android.view.inputmethod.BaseInputConnection.getComposingSpanStart(s.edit.text),
        )
        s.service.onAlternate("?")
        assertEquals("가!?", s.text)
    }

    @Test
    fun `두 번 탭 쌍자음은 기호 롱프레스와 분리되어 그대로 동작한다`() {
        val s = ServiceSession()
        s.service.onCharacter("ㄱ", 1L)
        s.service.onCharacter("ㄱ", 2L)
        s.service.onCharacter("ㅏ", 3L)
        assertEquals("까", s.text)

        val s2 = ServiceSession()
        s2.service.onCharacter("ㄱ", 1L)
        s2.service.onCharacter("ㅏ", 2L)
        s2.service.onAlternate("!") // 꾹 누르기 기호
        assertEquals("가!", s2.text)
    }

    @Test
    fun `높이를 낮춰도 자판 글자 크기는 100퍼센트 기본 크기를 유지한다`() {
        val s100 = KeyboardSettings.DEFAULT
        val v100 = ViewHarness(s100)
        val base = 21f * scaledDensity
        assertEquals(base, v100.view.mainTextSizePx(v100.view.keySpecFor("ㅂ")!!, v100.rowHeightPx), 0.01f)
        assertEquals(base, v100.view.mainTextSizePx(v100.view.keySpecFor("ㅁ")!!, v100.rowHeightPx), 0.01f)

        for (p in listOf(50, 55, 75, 100, 125, 150)) {
            val s = KeyboardSettings.DEFAULT.copy(keyboardHeightPercent = p)
            val h = ViewHarness(s)
            assertEquals("높이 $p% 행 높이", 52f * p / 100f * density, h.rowHeightPx, 1.5f)
            for (label in listOf("ㅂ", "ㅈ", "ㄷ", "ㄱ", "ㅅ", "ㅁ", "ㅡ", ".", ",", "!#1", "스페이스", "⌫")) {
                val spec = h.view.keySpecFor(label)!!
                val size = h.view.mainTextSizePx(spec, h.rowHeightPx)
                if (spec.kind == KeyKind.CHAR && spec.label.length == 1) {
                    assertEquals("높이 $p% '$label' 글자 크기는 100%와 같아야 합니다", base, size, 0.01f)
                }
                // 세로로 잘리지 않는다: 글자 세로 높이가 키 높이 안에 들어온다.
                val paint = Paint().apply { textSize = size }
                val fm = paint.fontMetrics
                val glyphHeight = fm.descent - fm.ascent
                assertTrue(
                    "높이 $p% '$label' 글자(높이 ${glyphHeight}px)가 키 높이 ${h.rowHeightPx}px 를 넘습니다",
                    glyphHeight <= h.rowHeightPx + 0.01f,
                )
                // 수직 중앙 정렬해도 키 밖으로 넘치지 않는다.
                val r = h.rect(label)
                val baseline = r.centerY() - (fm.ascent + fm.descent) / 2f
                assertTrue(baseline + fm.ascent >= r.top - 0.01f)
                assertTrue(baseline + fm.descent <= r.bottom + 0.01f)
            }
        }
    }

    @Test
    fun `영문 자판도 높이 50부터 150까지 글자 크기와 세로 잘림이 없다`() {
        val base = 21f * scaledDensity
        val rows = KeyLayouts.english(shiftActive = false, numberRowVisible = false)
        for (p in listOf(50, 55, 75, 100, 125, 150)) {
            val s = KeyboardSettings.DEFAULT.copy(keyboardHeightPercent = p)
            val h = ViewHarness(s, rows)
            for (label in listOf("q", "w", "a", "s", "z", "m", ".", ",")) {
                val spec = h.view.keySpecFor(label)!!
                val size = h.view.mainTextSizePx(spec, h.rowHeightPx)
                if (spec.label.length == 1) {
                    assertEquals("높이 $p% 영문 '$label' 글자 크기", base, size, 0.01f)
                }
                val paint = Paint().apply { textSize = size }
                val fm = paint.fontMetrics
                assertTrue(
                    "높이 $p% 영문 '$label' 잘림",
                    (fm.descent - fm.ascent) <= h.rowHeightPx + 0.01f,
                )
            }
        }
    }

    @Test
    fun `글자 크기를 크게 하고 높이를 50퍼센트로 낮춰도 글자가 키 밖으로 잘리지 않는다`() {
        val s = KeyboardSettings.DEFAULT.copy(keyboardHeightPercent = 50, fontSizeSp = 30)
        val h = ViewHarness(s)
        for (label in listOf("ㅂ", "ㅁ", "!#1", "스페이스", "⌫")) {
            val spec = h.view.keySpecFor(label)!!
            val size = h.view.mainTextSizePx(spec, h.rowHeightPx)
            val paint = Paint().apply { textSize = size }
            val fm = paint.fontMetrics
            assertTrue(
                "'$label' 글자가 키 높이를 넘으면 안 됩니다",
                (fm.descent - fm.ascent) <= h.rowHeightPx * KeyboardGeometry.MAX_GLYPH_HEIGHT_RATIO + 0.01f,
            )
        }
        // 30sp 처럼 큰 글자도 100% 높이에서는 줄이지 않는다.
        val s100 = KeyboardSettings.DEFAULT.copy(fontSizeSp = 30)
        val h100 = ViewHarness(s100)
        val spec = h100.view.keySpecFor("ㅂ")!!
        assertEquals(30f * scaledDensity, h100.view.mainTextSizePx(spec, h100.rowHeightPx), 0.01f)
    }
}
