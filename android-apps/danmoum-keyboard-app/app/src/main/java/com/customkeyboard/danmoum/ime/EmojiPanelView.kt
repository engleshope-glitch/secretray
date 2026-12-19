package com.customkeyboard.danmoum.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.customkeyboard.danmoum.core.ThemePreset
import kotlin.math.min

/** 이모지 패널. 5×8 격자에 자주 쓰는 이모지를 크게 그려 한 번에 입력한다. */
@SuppressLint("ClickableViewAccessibility")
class EmojiPanelView(context: Context) : View(context) {
    var onEmoji: ((String) -> Unit)? = null

    private var palette: Palette = KeyboardTheme.palette(ThemePreset.LIGHT)
    private var pressedIndex = -1

    private val emojis: List<String> = listOf(
        "😀", "😂", "🥰", "😍", "😊", "😘", "🤣", "😎",
        "😭", "😅", "😉", "🙂", "😇", "🤔", "😮", "😴",
        "👍", "👏", "🙏", "💪", "🔥", "❤️", "💕", "✨",
        "🎉", "🎁", "☕", "🍚", "🍗", "🚗", "🏠", "💼",
        "✅", "❌", "⭕", "⭐", "💡", "📌", "📎", "🕐",
    )
    private val cols = 8
    private val rows = 5

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isAntiAlias = true
    }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cellRect = RectF()

    fun setPalette(palette: Palette) {
        this.palette = palette
        invalidate()
    }

    private fun setCellRect(index: Int): RectF {
        val col = index % cols
        val row = index / cols
        val cw = width.toFloat() / cols
        val ch = height.toFloat() / rows
        cellRect.set(col * cw, row * ch, (col + 1) * cw, (row + 1) * ch)
        return cellRect
    }

    private fun indexAt(x: Float, y: Float): Int {
        if (width <= 0 || height <= 0) return -1
        val col = (x / (width.toFloat() / cols)).toInt()
        val row = (y / (height.toFloat() / rows)).toInt()
        if (col !in 0 until cols || row !in 0 until rows) return -1
        val idx = row * cols + col
        return if (idx in emojis.indices) idx else -1
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        try {
            drawEmojis(canvas)
        } catch (t: Throwable) {
            android.util.Log.w("DanmoumEmojiPanel", "이모지 패널 그리기 실패", t)
        }
    }

    private fun drawEmojis(canvas: Canvas) {
        canvas.drawColor(palette.panelBackground)
        val cellW = width.toFloat() / cols
        val cellH = height.toFloat() / rows
        emojiPaint.textSize = min(cellW, cellH) * 0.54f
        highlightPaint.color = palette.panelPressed
        for ((index, emoji) in emojis.withIndex()) {
            val rect = setCellRect(index)
            if (index == pressedIndex) {
                val inset = min(cellW, cellH) * 0.08f
                cellRect.set(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
                canvas.drawRoundRect(cellRect, inset * 1.6f, inset * 1.6f, highlightPaint)
                setCellRect(index)
            }
            val fm = emojiPaint.fontMetrics
            val baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(emoji, rect.centerX(), baseline, emojiPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressedIndex = indexAt(event.x, event.y)
                invalidate()
                return pressedIndex >= 0
            }

            MotionEvent.ACTION_MOVE -> {
                val idx = indexAt(event.x, event.y)
                if (idx != pressedIndex) {
                    pressedIndex = idx
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                val idx = pressedIndex
                pressedIndex = -1
                invalidate()
                if (idx in emojis.indices) {
                    performClick()
                    onEmoji?.invoke(emojis[idx])
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                pressedIndex = -1
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
