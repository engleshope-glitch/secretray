package com.customkeyboard.danmoum

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import com.customkeyboard.danmoum.core.ClipboardStore
import com.customkeyboard.danmoum.core.KeyboardSettings
import com.customkeyboard.danmoum.data.Prefs
import com.customkeyboard.danmoum.ui.SliderView
import com.customkeyboard.danmoum.ui.ToggleSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * 실제 프레임워크 위에서 MainActivity 실행 경로(onCreate → buildContent)를 그대로 태워
 * 시작 직후 크래시가 나는지, 시작 경로가 제조사 테마에 민감한 플랫폼 위젯(Switch·SeekBar·EditText)에
 * 의존하지 않는지 확인하는 회귀 테스트.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainActivityLaunchTest {

    private fun launch(): MainActivity =
        Robolectric.buildActivity(MainActivity::class.java).setup().get()

    private fun contentRoot(activity: MainActivity): ViewGroup =
        activity.findViewById(android.R.id.content)

    @Test
    fun `MainActivity가 예외 없이 열리고 설정 화면을 구성한다`() {
        val activity = launch()
        val root = contentRoot(activity)
        assertTrue("설정 화면 뷰가 하나도 없습니다", collectViews(root).size > 10)

        val texts = collectViews(root).filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue(texts.any { it == "단모음 키보드" })
        assertTrue(texts.any { it == "키보드 설정 2단계" })
        assertTrue(texts.any { it == "테마" })
        assertTrue(texts.any { it == "클립보드" })
        // 간단 모드(폴백)가 아니라 정상 설정 화면이어야 한다.
        assertFalse(texts.any { it.contains("간단 모드로 열었습니다") })
    }

    @Test
    fun `시작 화면은 플랫폼 Switch SeekBar EditText를 만들지 않는다`() {
        val views = collectViews(contentRoot(launch()))
        assertTrue("자체 토글이 있어야 합니다", views.any { it is ToggleSwitch })
        assertTrue("자체 슬라이더가 있어야 합니다", views.any { it is SliderView })
        assertTrue("플랫폼 Switch 를 쓰면 안 됩니다", views.none { it is Switch })
        assertTrue("플랫폼 SeekBar 를 쓰면 안 됩니다", views.none { it is SeekBar })
        assertTrue("시작 화면에서 EditText 를 만들면 안 됩니다", views.none { it is EditText })
    }

    @Test
    fun `토글을 누르면 설정이 바뀌어 저장된다`() {
        val activity = launch()
        val prefs = Prefs(activity)
        val before = prefs.loadSettings().touchCorrection
        val toggle = collectViews(contentRoot(activity))
            .filterIsInstance<ToggleSwitch>()
            .first { it.contentDescription == "터치 근접 보정" }
        assertEquals(before, toggle.isChecked)

        toggle.performClick()
        assertEquals(!before, toggle.isChecked)
        assertEquals(!before, Prefs(activity).loadSettings().touchCorrection)
    }

    @Test
    fun `슬라이더를 끝까지 밀면 설정이 바뀌어 저장된다`() {
        val activity = launch()
        val slider = collectViews(contentRoot(activity))
            .filterIsInstance<SliderView>()
            .first { it.contentDescription == "키 간격" }
        slider.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY),
        )
        slider.layout(0, 0, 400, 100)

        val now = SystemClock.uptimeMillis()
        slider.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 399f, 50f, 0))
        slider.dispatchTouchEvent(MotionEvent.obtain(now, now + 10, MotionEvent.ACTION_UP, 399f, 50f, 0))

        assertEquals(KeyboardSettings.MAX_KEY_GAP_DP, Prefs(activity).loadSettings().keyGapDp)
    }

    @Test
    fun `키보드 높이 프리셋에 아주작게 55퍼센트가 있고 누르면 저장된다`() {
        val activity = launch()
        val views = collectViews(contentRoot(activity))
        val texts = views.filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue(texts.any { it.contains("50% ~ 150%") })
        val chip = views.filterIsInstance<TextView>().first { it.text == "아주작게 55%" }
        chip.performClick()
        assertEquals(55, Prefs(activity).loadSettings().keyboardHeightPercent)
    }

    @Test
    fun `고정 문구가 있어도 시작 화면은 EditText 없이 TextView로 보여 준다`() {
        val prefs = Prefs(RuntimeEnvironment.getApplication() as Context)
        val store = ClipboardStore()
        store.pin("계좌번호 123-456")
        prefs.clipboardPinnedRaw = store.encodePinned()

        val activity = launch()
        val views = collectViews(contentRoot(activity))
        val texts = views.filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue(texts.any { it == "계좌번호 123-456" })
        assertTrue(views.none { it is EditText })
    }

    @Test
    fun `고정 문구 추가 버튼을 누르면 입력 창이 열린다`() {
        val activity = launch()
        val addButton = collectViews(contentRoot(activity))
            .filterIsInstance<TextView>()
            .first { it.text == "추가" }
        addButton.performClick()

        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull("문구 입력 창이 열려야 합니다", dialog)
        assertTrue(dialog.isShowing)
        dialog.dismiss()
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
