package com.customkeyboard.danmoum.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.roundToInt

/**
 * 플랫폼 `android.widget.SeekBar` 대신 쓰는 자체 그리기 슬라이더.
 * 테마의 progressDrawable/thumb 스타일에 의존하지 않는다.
 */
@SuppressLint("ClickableViewAccessibility")
class SliderView(context: Context) : View(context) {

    interface OnChangeListener {
        fun onProgressChanged(progress: Int, fromUser: Boolean)
        fun onStartTrackingTouch() = Unit
        fun onStopTrackingTouch() = Unit
    }

    var onChangeListener: OnChangeListener? = null

    var max: Int = 100
        set(value) {
            field = value.coerceAtLeast(0)
            if (progressValue > field) progress = field else invalidate()
        }

    private var progressValue: Int = 0

    var progress: Int
        get() = progressValue
        set(value) {
            val clamped = value.coerceIn(0, max)
            if (progressValue == clamped) return
            progressValue = clamped
            invalidate()
            onChangeListener?.onProgressChanged(clamped, false)
        }

    private val density = resources.displayMetrics.density
    private val trackHeight = 6f * density
    private val thumbRadius = 9f * density
    private val horizontalInset = thumbRadius + 4f * density
    private val minHeight = 44f * density

    private val accentColor = Color.parseColor("#4F6BFF")
    private val trackColor = Color.parseColor("#DCE1EB")
    private val thumbColor = Color.WHITE

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbStroke = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        isClickable = true
        isFocusable = true
        isSaveEnabled = false
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredW = minimumWidth.coerceAtLeast((200 * density).toInt())
        val desiredH = minHeight.toInt()
        setMeasuredDimension(
            resolveSize(desiredW, widthMeasureSpec),
            resolveSize(desiredH, heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        try {
            val cy = height / 2f
            val left = horizontalInset
            val right = width - horizontalInset
            if (right <= left) return
            val top = cy - trackHeight / 2f
            val bottom = cy + trackHeight / 2f
            val radius = trackHeight / 2f

            trackPaint.color = trackColor
            rect.set(left, top, right, bottom)
            canvas.drawRoundRect(rect, radius, radius, trackPaint)

            val fraction = if (max <= 0) 0f else progress.toFloat() / max.toFloat()
            val cx = left + (right - left) * fraction.coerceIn(0f, 1f)
            fillPaint.color = accentColor
            rect.set(left, top, cx, bottom)
            canvas.drawRoundRect(rect, radius, radius, fillPaint)

            thumbPaint.color = thumbColor
            thumbStroke.color = accentColor
            thumbStroke.style = Paint.Style.STROKE
            thumbStroke.strokeWidth = 2f * density
            canvas.drawCircle(cx, cy, thumbRadius, thumbPaint)
            canvas.drawCircle(cx, cy, thumbRadius, thumbStroke)
        } catch (_: Throwable) {
            // 그리기 실패로 앱이 종료되지 않게 한다.
        }
    }

    private fun progressAt(x: Float): Int {
        val left = horizontalInset
        val right = width - horizontalInset
        if (right <= left || max <= 0) return 0
        val fraction = ((x - left) / (right - left)).coerceIn(0f, 1f)
        return (fraction * max).roundToInt().coerceIn(0, max)
    }

    private var tracking = false

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tracking = true
                onChangeListener?.onStartTrackingTouch()
                updateFromTouch(event.x)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (tracking) updateFromTouch(event.x)
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (tracking) {
                    updateFromTouch(event.x)
                    tracking = false
                    performClick()
                    onChangeListener?.onStopTrackingTouch()
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (tracking) {
                    tracking = false
                    onChangeListener?.onStopTrackingTouch()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateFromTouch(x: Float) {
        val value = progressAt(x)
        if (value == progressValue) return
        // setter 를 거치지 않고 직접 바꿔 프로그램 변경 알림(fromUser=false)이 중복되지 않게 한다.
        progressValue = value
        invalidate()
        onChangeListener?.onProgressChanged(value, true)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.SeekBar"
        info.rangeInfo = android.view.accessibility.AccessibilityNodeInfo.RangeInfo.obtain(
            android.view.accessibility.AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,
            0f,
            max.toFloat(),
            progress.toFloat(),
        )
    }
}
