package com.customkeyboard.danmoum.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 플랫폼 `android.widget.Switch` 대신 쓰는 자체 그리기 토글.
 *
 * 플랫폼 Switch 는 제조사(특히 삼성) 테마의 switchStyle 에 따라
 * textOn/textOff 가 비거나 스타일을 못 찾을 때 생성·측정 단계에서 크래시할 수 있어,
 * 테마·위젯 스타일에 전혀 의존하지 않는 단순 View 로 대체한다.
 */
class ToggleSwitch(context: Context) : View(context) {

    var onCheckedChanged: ((Boolean) -> Unit)? = null

    var isChecked: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
            onCheckedChanged?.invoke(value)
        }

    private val density = resources.displayMetrics.density
    private val trackWidth = 46f * density
    private val trackHeight = 26f * density
    private val thumbRadius = 10f * density
    private val minTouchSize = 48f * density

    private val onColor = Color.parseColor("#4F6BFF")
    private val offColor = Color.parseColor("#C4CBD8")
    private val thumbColor = Color.WHITE

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        isClickable = true
        isFocusable = true
        isSaveEnabled = false
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredW = maxOf(trackWidth + 8f * density, minTouchSize).toInt()
        val desiredH = maxOf(trackHeight + 8f * density, minTouchSize).toInt()
        setMeasuredDimension(
            resolveSize(desiredW, widthMeasureSpec),
            resolveSize(desiredH, heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        try {
            val cy = height / 2f
            val left = (width - trackWidth) / 2f
            val right = left + trackWidth
            val top = cy - trackHeight / 2f
            val bottom = cy + trackHeight / 2f
            val radius = trackHeight / 2f

            trackPaint.color = if (isChecked) onColor else offColor
            rect.set(left, top, right, bottom)
            canvas.drawRoundRect(rect, radius, radius, trackPaint)

            thumbPaint.color = thumbColor
            val cx = if (isChecked) right - radius else left + radius
            canvas.drawCircle(cx, cy, thumbRadius, thumbPaint)
        } catch (_: Throwable) {
            // 그리기 실패가 앱 종료로 이어지지 않게 한다.
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        isChecked = !isChecked
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.Switch"
        info.isCheckable = true
        info.isChecked = isChecked
    }

    override fun onInitializeAccessibilityEvent(event: android.view.accessibility.AccessibilityEvent) {
        super.onInitializeAccessibilityEvent(event)
        event.className = "android.widget.Switch"
        event.isChecked = isChecked
    }
}
