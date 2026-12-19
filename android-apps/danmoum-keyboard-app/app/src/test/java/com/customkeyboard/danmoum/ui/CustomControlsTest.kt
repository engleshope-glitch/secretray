package com.customkeyboard.danmoum.ui

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 플랫폼 Switch/SeekBar 를 대신하는 자체 그리기 컨트롤 검증. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CustomControlsTest {

    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun `ToggleSwitch는 누르면 켜짐 꺼짐이 바뀌고 리스너가 불린다`() {
        val toggle = ToggleSwitch(context)
        val events = ArrayList<Boolean>()
        toggle.onCheckedChanged = { events.add(it) }

        assertFalse(toggle.isChecked)
        assertTrue(toggle.performClick())
        assertTrue(toggle.isChecked)
        toggle.performClick()
        assertFalse(toggle.isChecked)

        assertEquals(listOf(true, false), events)
    }

    @Test
    fun `ToggleSwitch는 같은 값을 다시 넣으면 리스너를 부르지 않는다`() {
        val toggle = ToggleSwitch(context)
        val events = ArrayList<Boolean>()
        toggle.isChecked = true
        toggle.onCheckedChanged = { events.add(it) }
        toggle.isChecked = true
        assertTrue(events.isEmpty())
    }

    @Test
    fun `ToggleSwitch는 측정해도 예외가 없고 터치 영역이 48dp 이상이다`() {
        val toggle = ToggleSwitch(context)
        toggle.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val density = context.resources.displayMetrics.density
        assertTrue(toggle.measuredWidth >= (48 * density).toInt() - 1)
        assertTrue(toggle.measuredHeight >= (48 * density).toInt() - 1)
    }

    @Test
    fun `SliderView는 범위를 벗어난 값을 보정한다`() {
        val slider = SliderView(context)
        slider.max = 10
        slider.progress = 99
        assertEquals(10, slider.progress)
        slider.progress = -5
        assertEquals(0, slider.progress)
    }

    @Test
    fun `SliderView는 터치 위치에 따라 사용자 입력으로 값을 바꾼다`() {
        val slider = SliderView(context)
        slider.max = 100
        val listenerEvents = ArrayList<Pair<Int, Boolean>>()
        slider.onChangeListener = object : SliderView.OnChangeListener {
            override fun onProgressChanged(progress: Int, fromUser: Boolean) {
                listenerEvents.add(progress to fromUser)
            }
        }
        slider.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY),
        )
        slider.layout(0, 0, 400, 100)

        val now = SystemClock.uptimeMillis()
        slider.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 0f, 50f, 0))
        slider.dispatchTouchEvent(MotionEvent.obtain(now, now + 10, MotionEvent.ACTION_MOVE, 200f, 50f, 0))
        slider.dispatchTouchEvent(MotionEvent.obtain(now, now + 20, MotionEvent.ACTION_UP, 399f, 50f, 0))

        assertEquals(100, slider.progress)
        assertTrue(listenerEvents.all { it.second })
        // x=0 은 이미 0이라 변화가 없고, 가운데(약 50) → 오른쪽 끝(100) 순으로 바뀐다.
        assertEquals(2, listenerEvents.size)
        assertTrue(listenerEvents.first().first in 45..55)
        assertEquals(100, listenerEvents.last().first)
    }

    @Test
    fun `SliderView는 프로그램에서 바꾼 값은 사용자 입력으로 알리지 않는다`() {
        val slider = SliderView(context)
        slider.max = 10
        val events = ArrayList<Pair<Int, Boolean>>()
        slider.onChangeListener = object : SliderView.OnChangeListener {
            override fun onProgressChanged(progress: Int, fromUser: Boolean) {
                events.add(progress to fromUser)
            }
        }
        slider.progress = 5
        assertEquals(5, slider.progress)
        assertEquals(listOf(5 to false), events)
    }
}
