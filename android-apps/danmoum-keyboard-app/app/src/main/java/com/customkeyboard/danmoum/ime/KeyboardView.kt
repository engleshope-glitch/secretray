package com.customkeyboard.danmoum.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.customkeyboard.danmoum.core.BackspaceLongPress
import com.customkeyboard.danmoum.core.KeyKind
import com.customkeyboard.danmoum.core.KeyRow
import com.customkeyboard.danmoum.core.KeySpec
import com.customkeyboard.danmoum.core.KeyboardGeometry
import com.customkeyboard.danmoum.core.KeyboardSettings
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 단모음 키보드 본체. 모든 키를 Canvas 로 직접 그려 키 간격·높이·모서리·글자 크기·테마를
 * 설정값에 따라 자유롭게 바꾼다.
 *
 * 오타 방지 특화:
 *  - 터치가 키 사이 여백에 떨어지면 가장 가까운 키 중심의 키로 보정([KeyboardSettings.touchCorrection]).
 *  - 누른 키는 위쪽에 크게 뜨는 키 팝업으로 미리 보여 준다([KeyboardSettings.keyPopup]).
 *  - 손가락을 다른 키로 밀면 누르기 전에 키를 바꿀 수 있다.
 *  - 스페이스바를 좌우로 밀면 커서를 옮긴다([KeyboardSettings.spaceCursorSwipe]).
 *  - 백스페이스를 길게 누르면 연속 삭제 또는 단어 삭제.
 *  - 길게 누르기로 쌍자음·겹모음·문장부호 대체 글자 입력.
 */
@SuppressLint("ClickableViewAccessibility")
class KeyboardView(context: Context) : View(context) {

    interface Events {
        fun onCharacter(label: String, now: Long)
        fun onAlternate(alternate: String)
        fun onShiftToggle()
        fun onBackspace()
        fun onDeleteWord()
        fun onEnter()
        fun onSpace()
        fun onLanguageToggle()
        fun onSymbolsToggle()
        fun onSymbolsPageToggle()
        fun onCursorMove(direction: Int)
    }

    var events: Events? = null
    var onHaptic: (() -> Unit)? = null

    private data class PlacedKey(val key: KeySpec, val rect: RectF, val displayLabel: String)

    private var rows: List<KeyRow> = emptyList()
    private var placed: List<PlacedKey> = emptyList()
    private var settings: KeyboardSettings = KeyboardSettings.DEFAULT
    private var palette: Palette = KeyboardTheme.palette(com.customkeyboard.danmoum.core.ThemePreset.LIGHT)
    private var shiftActive = false

    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity
    private val touchSlopSq: Float = ViewConfiguration.get(context).scaledTouchSlop.let { it * it.toFloat() }

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    private val popupPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val popupTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val handler = Handler(Looper.getMainLooper())
    private var pressedIndex = -1
    private var longPressTriggered = false
    private var showAlternateInPopup = false
    private var downX = 0f
    private var downY = 0f
    private var spaceMoved = false
    private var spaceSteps = 0

    fun configure(
        rows: List<KeyRow>,
        settings: KeyboardSettings,
        palette: Palette,
        shiftActive: Boolean,
    ) {
        this.rows = rows
        this.settings = settings
        this.palette = palette
        this.shiftActive = shiftActive
        buildPlacement()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        buildPlacement()
    }

    private fun buildPlacement() {
        if (width <= 0 || height <= 0 || rows.isEmpty()) {
            placed = emptyList()
            return
        }
        val margin = settings.screenMarginDp * density
        // v1.0.4: 높이 비율이 낮아지면 행 간격·상하 패딩도 함께 줄어 빈 공간이 남지 않는다.
        val gap = KeyboardGeometry.rowGapDp(settings) * density
        val topPad = KeyboardGeometry.verticalPadDp(settings) * density
        val bottomPad = topPad
        val rowCount = rows.size
        val availW = width - margin * 2f
        val availH = height - topPad - bottomPad - gap * (rowCount - 1)
        val rowH = (availH / rowCount).coerceAtLeast(1f)
        val list = ArrayList<PlacedKey>()
        var y = topPad
        for (row in rows) {
            val totalWeight = row.keys.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(0.001f)
            val rowAvailW = availW - gap * (row.keys.size - 1)
            var x = margin
            for (k in row.keys) {
                val w = rowAvailW * (k.weight / totalWeight)
                val rect = RectF(x, y, x + w, y + rowH)
                list.add(PlacedKey(k, rect, k.label))
                x += w + gap
            }
            y += rowH + gap
        }
        placed = list
    }

    /** 좌표에 해당하는 키 찾기. 여백에 떨어지면 근접 보정으로 가장 가까운 키 중심의 키를 고른다. */
    private fun indexAt(x: Float, y: Float): Int {
        for (i in placed.indices) {
            if (placed[i].key.kind == KeyKind.SPACER) continue
            if (placed[i].rect.contains(x, y)) return i
        }
        // 삼성 단모음 3줄 왼쪽의 빈칸(SPACER)은 눌러도 아무 키도 입력되지 않는다.
        for (i in placed.indices) {
            if (placed[i].key.kind == KeyKind.SPACER && placed[i].rect.contains(x, y)) return -1
        }
        if (!settings.touchCorrection) return -1
        val tolH = settings.keyGapDp * density + 14f * density
        val tolV = settings.keyGapDp * density + 12f * density
        var best = -1
        var bestDist = Float.MAX_VALUE
        for (i in placed.indices) {
            if (placed[i].key.kind == KeyKind.SPACER) continue
            val r = placed[i].rect
            if (x >= r.left - tolH && x <= r.right + tolH && y >= r.top - tolV && y <= r.bottom + tolV) {
                val dx = x - r.centerX()
                val dy = y - r.centerY()
                val d = dx * dx + dy * dy
                if (d < bestDist) {
                    bestDist = d
                    best = i
                }
            }
        }
        return best
    }

    private val longPressRunnable = Runnable {
        val pk = placed.getOrNull(pressedIndex) ?: return@Runnable
        when (pk.key.kind) {
            KeyKind.BACKSPACE -> {
                longPressTriggered = true
                onHaptic?.invoke()
                if (settings.backspaceLongPress == BackspaceLongPress.WORD) {
                    events?.onDeleteWord()
                    handler.postDelayed(repeatWordRunnable, 600L)
                } else {
                    events?.onBackspace()
                    handler.postDelayed(repeatDeleteRunnable, 65L)
                }
                invalidate()
            }

            KeyKind.CHAR -> {
                val alt = pk.key.alternate ?: return@Runnable
                longPressTriggered = true
                showAlternateInPopup = true
                onHaptic?.invoke()
                events?.onAlternate(alt)
                invalidate()
            }

            else -> Unit
        }
    }

    private val repeatDeleteRunnable = object : Runnable {
        override fun run() {
            val pk = placed.getOrNull(pressedIndex)
            if (longPressTriggered && pk?.key?.kind == KeyKind.BACKSPACE) {
                events?.onBackspace()
                handler.postDelayed(this, 65L)
            }
        }
    }

    private val repeatWordRunnable = object : Runnable {
        override fun run() {
            val pk = placed.getOrNull(pressedIndex)
            if (longPressTriggered && pk?.key?.kind == KeyKind.BACKSPACE) {
                events?.onDeleteWord()
                handler.postDelayed(this, 600L)
            }
        }
    }

    private fun cancelTimers() {
        handler.removeCallbacks(longPressRunnable)
        handler.removeCallbacks(repeatDeleteRunnable)
        handler.removeCallbacks(repeatWordRunnable)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val idx = indexAt(event.x, event.y)
                if (idx < 0 || placed[idx].key.kind == KeyKind.SPACER) {
                    pressedIndex = -1
                    return false
                }
                cancelTimers()
                // 스페이스 좌우 드래그(커서 이동) 중 부모 뷰가 터치를 가로채지 않게 한다.
                parent?.requestDisallowInterceptTouchEvent(true)
                pressedIndex = idx
                longPressTriggered = false
                showAlternateInPopup = false
                downX = event.x
                downY = event.y
                val key = placed[idx].key
                if (key.kind == KeyKind.SPACE) {
                    spaceMoved = false
                    spaceSteps = 0
                }
                onHaptic?.invoke()
                when {
                    key.kind == KeyKind.BACKSPACE -> handler.postDelayed(longPressRunnable, LONG_PRESS_MS)
                    key.kind == KeyKind.CHAR && key.alternate != null -> handler.postDelayed(longPressRunnable, LONG_PRESS_MS)
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val idx = pressedIndex
                if (idx < 0) return false
                val pk = placed.getOrNull(idx) ?: return true
                if (pk.key.kind == KeyKind.SPACE && settings.spaceCursorSwipe) {
                    // 오른쪽으로 +26dp 마다 한 글자, 왼쪽으로 -26dp 마다 한 글자.
                    // 되돌리면(desired 가 줄면) 커서도 반대로 돌아온다.
                    val total = event.x - downX
                    val stepPx = 26f * density
                    val desired = (total / stepPx).toInt()
                    if (desired != spaceSteps) {
                        val diff = desired - spaceSteps
                        val dir = if (diff > 0) 1 else -1
                        repeat(abs(diff)) { events?.onCursorMove(dir) }
                        spaceSteps = desired
                        spaceMoved = true
                        invalidate()
                    }
                    return true
                }
                if (!longPressTriggered) {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (dx * dx + dy * dy > touchSlopSq) {
                        val newIdx = indexAt(event.x, event.y)
                        if (newIdx >= 0 && newIdx != pressedIndex) {
                            handler.removeCallbacks(longPressRunnable)
                            handler.removeCallbacks(repeatDeleteRunnable)
                            handler.removeCallbacks(repeatWordRunnable)
                            pressedIndex = newIdx
                            showAlternateInPopup = false
                            val nk = placed[newIdx].key
                            if (nk.kind == KeyKind.BACKSPACE ||
                                (nk.kind == KeyKind.CHAR && nk.alternate != null)
                            ) {
                                handler.postDelayed(longPressRunnable, LONG_PRESS_MS)
                            }
                            if (nk.kind == KeyKind.SPACE) {
                                spaceMoved = false
                                spaceSteps = 0
                                downX = event.x
                                downY = event.y
                            }
                            onHaptic?.invoke()
                            invalidate()
                        }
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                cancelTimers()
                parent?.requestDisallowInterceptTouchEvent(false)
                val idx = pressedIndex
                val wasLong = longPressTriggered
                val wasSpaceMoved = spaceMoved
                pressedIndex = -1
                longPressTriggered = false
                showAlternateInPopup = false
                invalidate()
                if (idx !in placed.indices) return true
                val pk = placed[idx]
                if (wasLong) return true
                performClick()
                when (pk.key.kind) {
                    KeyKind.CHAR -> events?.onCharacter(pk.displayLabel, SystemClock.uptimeMillis())
                    KeyKind.SHIFT -> events?.onShiftToggle()
                    KeyKind.BACKSPACE -> events?.onBackspace()
                    KeyKind.ENTER -> events?.onEnter()
                    KeyKind.SPACE -> if (!wasSpaceMoved) events?.onSpace()
                    KeyKind.LANGUAGE -> events?.onLanguageToggle()
                    KeyKind.SYMBOLS -> events?.onSymbolsToggle()
                    KeyKind.SYMBOLS_PAGE -> events?.onSymbolsPageToggle()
                    KeyKind.SPACER -> Unit
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                cancelTimers()
                parent?.requestDisallowInterceptTouchEvent(false)
                pressedIndex = -1
                longPressTriggered = false
                showAlternateInPopup = false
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

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        try {
            drawKeys(canvas)
        } catch (t: Throwable) {
            // 그리기 중 예외가 나도 키보드 프로세스가 종료되지 않게 한다.
            android.util.Log.w("DanmoumKeyboardView", "키보드 그리기 실패", t)
        }
    }

    private fun drawKeys(canvas: Canvas) {
        canvas.drawColor(palette.background)
        val radius = settings.cornerRadiusDp * density
        // 낮은 높이에서 글자가 키 밖으로 잘리지 않도록 글자 크기도 비율만큼 줄이고
        // 줄 높이의 일정 비율을 넘지 않게 제한한다.
        val baseTextSize = settings.fontSizeSp * scaledDensity * KeyboardGeometry.fontRatio(settings)
        val rowHeightPx = placed.firstOrNull()?.rect?.height() ?: height.toFloat()
        val maxTextByHeight = rowHeightPx * 0.72f
        val subTopPad = 4f * density * KeyboardGeometry.shrinkRatio(settings)

        for ((index, pk) in placed.withIndex()) {
            if (pk.key.kind == KeyKind.SPACER) continue
            val pressed = index == pressedIndex
            val isSpace = pk.key.kind == KeyKind.SPACE
            val isSpecial = pk.key.kind != KeyKind.CHAR && !isSpace
            val isActiveShift = pk.key.kind == KeyKind.SHIFT && shiftActive
            val bg = when {
                isActiveShift -> palette.accent
                pressed -> if (isSpecial) palette.specialPressed else palette.keyPressed
                isSpecial -> palette.specialBackground
                else -> palette.keyBackground
            }
            keyPaint.color = bg
            val r = min(radius, min(pk.rect.width(), pk.rect.height()) / 2f)
            canvas.drawRoundRect(pk.rect, r, r, keyPaint)

            val label = if (pressed && showAlternateInPopup) {
                pk.key.alternate ?: pk.displayLabel
            } else {
                pk.displayLabel
            }
            textPaint.color = when {
                isActiveShift -> palette.accentText
                isSpecial || isSpace -> palette.specialText
                else -> palette.keyText
            }
            var textSize = baseTextSize
            if (isSpace) {
                textSize = baseTextSize * 0.58f
            } else if (pk.key.kind != KeyKind.CHAR) {
                textSize = baseTextSize * 0.95f
            } else if (label.length > 1) {
                textSize = baseTextSize * 0.72f
            }
            textSize = min(textSize, maxTextByHeight)
            textPaint.textSize = textSize
            val maxTextW = pk.rect.width() * 0.86f
            val measured = textPaint.measureText(label)
            if (measured > maxTextW && measured > 0f) {
                textPaint.textSize = textSize * (maxTextW / measured)
            }
            val fm = textPaint.fontMetrics
            val baseline = pk.rect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(label, pk.rect.centerX(), baseline, textPaint)

            val alt = pk.key.alternate
            if (alt != null && pk.key.kind == KeyKind.CHAR && label != alt) {
                subTextPaint.color = palette.subText
                subTextPaint.alpha = 190
                subTextPaint.textSize = baseTextSize * 0.44f
                val fm2 = subTextPaint.fontMetrics
                val subBaseline = pk.rect.top + subTopPad - fm2.ascent
                canvas.drawText(alt, pk.rect.right - 6f * density, subBaseline, subTextPaint)
            }
        }
        drawPopup(canvas)
    }

    private fun drawPopup(canvas: Canvas) {
        val pk = placed.getOrNull(pressedIndex) ?: return
        if (!settings.keyPopup) return
        if (pk.key.kind != KeyKind.CHAR) return
        val label = if (showAlternateInPopup) (pk.key.alternate ?: pk.displayLabel) else pk.displayLabel
        val popupW = max(pk.rect.width() * 0.96f, 46f * density)
        val popupH = max(pk.rect.height() * 1.22f, 54f * density)
        var left = pk.rect.centerX() - popupW / 2f
        val maxLeft = (width - 4f * density - popupW).coerceAtLeast(4f * density)
        left = left.coerceIn(4f * density, maxLeft)
        val top = max(2f * density, pk.rect.top - popupH * 0.72f)
        val rect = RectF(left, top, left + popupW, top + popupH)
        popupPaint.color = palette.popupBackground
        canvas.drawRoundRect(rect, 14f * density, 14f * density, popupPaint)
        popupTextPaint.color = palette.popupText
        popupTextPaint.textSize = settings.fontSizeSp * scaledDensity * 1.35f
        val maxW = popupW * 0.82f
        val measured = popupTextPaint.measureText(label)
        if (measured > maxW && measured > 0f) {
            popupTextPaint.textSize *= maxW / measured
        }
        val fm = popupTextPaint.fontMetrics
        canvas.drawText(label, rect.centerX(), rect.centerY() - (fm.ascent + fm.descent) / 2f, popupTextPaint)
    }

    /** 테스트에서 배치된 키의 위치를 확인하기 위한 도우미. */
    internal fun keyRectFor(label: String, kind: KeyKind? = null): RectF? =
        placed.firstOrNull { it.key.label == label && (kind == null || it.key.kind == kind) }?.rect

    companion object {
        private const val LONG_PRESS_MS = 380L
    }
}
