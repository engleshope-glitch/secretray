package com.customkeyboard.danmoum.ime

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.graphics.Insets as CompatInsets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import com.customkeyboard.danmoum.MainActivity
import com.customkeyboard.danmoum.core.KeyLayouts
import com.customkeyboard.danmoum.core.KeyboardGeometry
import com.customkeyboard.danmoum.core.KeyboardSettings
import com.customkeyboard.danmoum.core.ThemePreset
import com.customkeyboard.danmoum.data.Prefs
import com.customkeyboard.danmoum.ui.SliderView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import kotlin.math.roundToInt

/**
 * v1.0.7 검증: 키보드 상하 여백 조절.
 *  - 상단 여백(topMarginDp): 기본 0dp, 0~32dp. 툴바 위쪽에 배경색 공간을 더한다.
 *  - 하단 여백(bottomMarginDp): 기본 0dp, 0~48dp. 시스템 내비게이션 바 인셋 위에 더해진다.
 *  - 설정 변경 시 KeyboardRootView 패딩이 즉시 바뀌고, 기존 높이·글자 크기 규칙은 그대로다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VerticalMarginTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val density = context.resources.displayMetrics.density

    private fun px(dp: Int): Int = (dp * density).roundToInt()

    // ---- 1. 설정 값과 범위 ----

    @Test
    fun `상하 여백 기본값은 0dp이고 범위는 위 32 아래 48dp다`() {
        val d = KeyboardSettings.DEFAULT
        assertEquals(0, d.topMarginDp)
        assertEquals(0, d.bottomMarginDp)
        assertEquals(0, KeyboardSettings.MIN_TOP_MARGIN_DP)
        assertEquals(32, KeyboardSettings.MAX_TOP_MARGIN_DP)
        assertEquals(0, KeyboardSettings.MIN_BOTTOM_MARGIN_DP)
        assertEquals(48, KeyboardSettings.MAX_BOTTOM_MARGIN_DP)

        val high = KeyboardSettings(topMarginDp = 999, bottomMarginDp = 999).normalized()
        assertEquals(KeyboardSettings.MAX_TOP_MARGIN_DP, high.topMarginDp)
        assertEquals(KeyboardSettings.MAX_BOTTOM_MARGIN_DP, high.bottomMarginDp)

        val low = KeyboardSettings(topMarginDp = -5, bottomMarginDp = -1).normalized()
        assertEquals(KeyboardSettings.MIN_TOP_MARGIN_DP, low.topMarginDp)
        assertEquals(KeyboardSettings.MIN_BOTTOM_MARGIN_DP, low.bottomMarginDp)
    }

    @Test
    fun `여백은 높이 비율과 무관하게 고른 값 그대로이고 본체 높이에 더해진다`() {
        val base = KeyboardSettings.DEFAULT
        val s = base.copy(topMarginDp = 16, bottomMarginDp = 24)
        assertEquals(16f, KeyboardGeometry.topMarginDp(s), 0.001f)
        assertEquals(24f, KeyboardGeometry.bottomMarginDp(s), 0.001f)
        // 본체 높이 자체는 그대로다(여백은 바깥 패딩).
        assertEquals(225f, KeyboardGeometry.contentHeightDp(4, s), 0.001f)
        assertEquals(225f + 40f, KeyboardGeometry.bodyWithMarginsHeightDp(4, s), 0.001f)

        // 높이 50%에서도 여백은 줄지 않는다. 본체만 112.5dp로 줄어든다.
        val small = s.copy(keyboardHeightPercent = 50)
        assertEquals(16f, KeyboardGeometry.topMarginDp(small), 0.001f)
        assertEquals(24f, KeyboardGeometry.bottomMarginDp(small), 0.001f)
        assertEquals(112.5f, KeyboardGeometry.contentHeightDp(4, small), 0.001f)
        assertEquals(112.5f + 40f, KeyboardGeometry.bodyWithMarginsHeightDp(4, small), 0.001f)

        // 범위 밖 값도 geometry 에서 안전하게 보정된다.
        val wild = KeyboardSettings(topMarginDp = 999, bottomMarginDp = -5)
        assertEquals(32f, KeyboardGeometry.topMarginDp(wild), 0.001f)
        assertEquals(0f, KeyboardGeometry.bottomMarginDp(wild), 0.001f)
    }

    @Test
    fun `상하 여백 설정은 저장 후 다시 불러올 수 있다`() {
        val prefs = Prefs(context)
        prefs.saveSettings(KeyboardSettings.DEFAULT.copy(topMarginDp = 16, bottomMarginDp = 24))
        val loaded = Prefs(context).loadSettings()
        assertEquals(16, loaded.topMarginDp)
        assertEquals(24, loaded.bottomMarginDp)

        prefs.saveSettings(KeyboardSettings.DEFAULT)
        val reset = Prefs(context).loadSettings()
        assertEquals(0, reset.topMarginDp)
        assertEquals(0, reset.bottomMarginDp)
    }

    // ---- 2. KeyboardRootView 패딩 ----

    @Test
    fun `KeyboardRootView는 상단 여백을 툴바 위 패딩으로 하단 여백을 아래 패딩으로 적용한다`() {
        Prefs(context).saveSettings(KeyboardSettings.DEFAULT)
        val root = KeyboardRootView(context)
        val settings = KeyboardSettings.DEFAULT.copy(topMarginDp = 16, bottomMarginDp = 24)
        val rows = KeyLayouts.korean(settings, shiftActive = false, numberRowVisible = false)
        root.configure(
            rows = rows,
            settings = settings,
            palette = KeyboardTheme.palette(ThemePreset.LIGHT),
            shiftActive = false,
            clipboardOpen = false,
            emojiOpen = false,
            numberRowVisible = false,
            clipboardHistory = emptyList(),
            clipboardPinned = emptyList(),
        )
        assertEquals(px(16), root.paddingTop)
        assertEquals(px(24), root.paddingBottom)
        assertEquals(0, root.paddingLeft)
        assertEquals(0, root.paddingRight)

        // 설정을 0dp로 되돌리면 즉시 여백이 사라진다.
        val zero = KeyboardSettings.DEFAULT
        root.configure(
            rows = rows,
            settings = zero,
            palette = KeyboardTheme.palette(ThemePreset.LIGHT),
            shiftActive = false,
            clipboardOpen = false,
            emojiOpen = false,
            numberRowVisible = false,
            clipboardHistory = emptyList(),
            clipboardPinned = emptyList(),
        )
        assertEquals(0, root.paddingTop)
        assertEquals(0, root.paddingBottom)
    }

    @Test
    fun `하단 여백은 시스템 내비게이션 바 인셋에 더해진다`() {
        Prefs(context).saveSettings(KeyboardSettings.DEFAULT)
        val root = KeyboardRootView(context)
        val settings = KeyboardSettings.DEFAULT.copy(topMarginDp = 8, bottomMarginDp = 24)
        val rows = KeyLayouts.korean(settings, shiftActive = false, numberRowVisible = false)
        root.configure(
            rows = rows,
            settings = settings,
            palette = KeyboardTheme.palette(ThemePreset.LIGHT),
            shiftActive = false,
            clipboardOpen = false,
            emojiOpen = false,
            numberRowVisible = false,
            clipboardHistory = emptyList(),
            clipboardPinned = emptyList(),
        )
        assertEquals(px(8), root.paddingTop)
        assertEquals(px(24), root.paddingBottom)

        val insetPx = 48
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.navigationBars(), CompatInsets.of(0, 0, 0, insetPx))
            .build()
        ViewCompat.dispatchApplyWindowInsets(root, insets)

        // 내비게이션 바 인셋이 하단 여백에 더해져 시스템 바에 가려지지 않는다.
        assertEquals(insetPx + px(24), root.paddingBottom)
        assertEquals("상단 여백은 인셋과 무관하다", px(8), root.paddingTop)

        // 여백을 바꿔도 시스템 인셋은 유지된다.
        root.configure(
            rows = rows,
            settings = settings.copy(topMarginDp = 32, bottomMarginDp = 0),
            palette = KeyboardTheme.palette(ThemePreset.LIGHT),
            shiftActive = false,
            clipboardOpen = false,
            emojiOpen = false,
            numberRowVisible = false,
            clipboardHistory = emptyList(),
            clipboardPinned = emptyList(),
        )
        assertEquals(px(32), root.paddingTop)
        assertEquals(insetPx, root.paddingBottom)
    }

    // ---- 3. 입력기 서비스 즉시 반영 ----

    @Test
    fun `입력기 서비스는 설정이 바뀌면 다음 입력을 기다리지 않고 여백을 바로 반영한다`() {
        Prefs(context).saveSettings(KeyboardSettings.DEFAULT)
        val controller = Robolectric.buildService(DanmoumImeService::class.java).create()
        val service = controller.get()
        val root = service.onCreateInputView() as KeyboardRootView
        assertEquals(0, root.paddingTop)
        assertEquals(0, root.paddingBottom)

        Prefs(context).saveSettings(KeyboardSettings.DEFAULT.copy(topMarginDp = 16, bottomMarginDp = 24))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(px(16), root.paddingTop)
        assertEquals(px(24), root.paddingBottom)
        controller.destroy()
    }

    // ---- 4. 설정 화면 ----

    @Test
    fun `설정 화면에 위 여백 아래 여백 슬라이더와 프리셋이 있고 누르면 저장된다`() {
        Prefs(context).saveSettings(KeyboardSettings.DEFAULT)
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val views = collectViews(activity.findViewById(android.R.id.content))
        val texts = views.filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue("여백 카드 제목이 있어야 합니다", texts.any { it == "키 모양 · 여백" })
        assertTrue(texts.any { it.contains("위 여백은 툴바 위쪽") })

        val sliders = views.filterIsInstance<SliderView>()
        val top = sliders.first { it.contentDescription == "위 여백" }
        val bottom = sliders.first { it.contentDescription == "아래 여백" }
        assertEquals(KeyboardSettings.MAX_TOP_MARGIN_DP, top.max)
        assertEquals(KeyboardSettings.MAX_BOTTOM_MARGIN_DP, bottom.max)

        // 프리셋 칩: 위 여백 0/8/16/24dp, 아래 여백 0/16/32/48dp
        for (label in listOf("0dp", "8dp", "16dp", "24dp", "32dp", "48dp")) {
            assertTrue("프리셋 칩 '$label' 이(가) 있어야 합니다", texts.any { it == label })
        }

        // 위 여백 16dp 칩(위 슬라이더 블록이 먼저 나온다)
        val sixteenChips = views.filterIsInstance<TextView>().filter { it.text == "16dp" }
        assertTrue(sixteenChips.size >= 2)
        sixteenChips[0].performClick()
        assertEquals(16, Prefs(context).loadSettings().topMarginDp)

        // 아래 여백 48dp 칩
        views.filterIsInstance<TextView>().first { it.text == "48dp" }.performClick()
        assertEquals(48, Prefs(context).loadSettings().bottomMarginDp)

        // 위 여백 슬라이더를 끝까지 밀면 최대 32dp가 저장된다.
        top.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY),
        )
        top.layout(0, 0, 400, 100)
        val now = SystemClock.uptimeMillis()
        top.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 399f, 50f, 0))
        top.dispatchTouchEvent(MotionEvent.obtain(now, now + 10, MotionEvent.ACTION_UP, 399f, 50f, 0))
        assertEquals(KeyboardSettings.MAX_TOP_MARGIN_DP, Prefs(context).loadSettings().topMarginDp)

        // 아래 여백 슬라이더를 왼쪽 끝까지 밀면 0dp가 저장된다.
        bottom.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY),
        )
        bottom.layout(0, 0, 400, 100)
        bottom.dispatchTouchEvent(MotionEvent.obtain(now, now + 20, MotionEvent.ACTION_DOWN, 0f, 50f, 0))
        bottom.dispatchTouchEvent(MotionEvent.obtain(now, now + 30, MotionEvent.ACTION_UP, 0f, 50f, 0))
        assertEquals(0, Prefs(context).loadSettings().bottomMarginDp)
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
