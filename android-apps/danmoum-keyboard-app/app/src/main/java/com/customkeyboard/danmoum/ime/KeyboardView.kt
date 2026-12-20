package com.customkeyboard.danmoum.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.customkeyboard.danmoum.core.BackspaceLongPress
import com.customkeyboard.danmoum.core.DoubleConsonantMode
import com.customkeyboard.danmoum.core.HandMode
import com.customkeyboard.danmoum.core.KeyKind
import com.customkeyboard.danmoum.core.KeyRow
import com.customkeyboard.danmoum.core.KeySpec
import com.customkeyboard.danmoum.core.KeyboardGeometry
import com.customkeyboard.danmoum.core.KeyboardSettings
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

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
 *  - v1.0.5: 두 번 탭·시프트 모드에서 키를 꾹 누르면 키 위에 작게 표시된 보조 기호를 입력한다.
 *    (길게 누르기 모드에서는 쌍자음·겹모음이 있는 키만 길게 누르기가 쌍자음·겹모음에 쓰인다.)
 *  - v1.0.6: 멀티터치 키 롤오버(ACTION_POINTER_DOWN/UP)로 빠른 교차 타이핑에서도 글자가 씹히지 않는다.
 *    누른 키에서 10dp 이상 확실히 벗어나야 다른 키로 넘어가는 히스테리시스로 스침 오타를 줄이고,
 *    터치 보정 ON 시 키 사이 여백·3줄 빈칸(SPACER)도 가장 가까운 유효 키로 흡수한다.
 *    한손 모드(왼손/오른손)에서는 본체 폭을 84%로 줄여 한쪽에 붙이고 반대편 버튼으로 바꾼다.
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

        /** 한손 모드 전환 버튼(반대쪽 손 / 전체)을 눌렀을 때. 기본 구현은 아무것도 하지 않는다. */
        fun onHandModeChange(mode: HandMode) {}
    }

    var events: Events? = null
    var onHaptic: (() -> Unit)? = null

    private data class PlacedKey(val key: KeySpec, val rect: RectF, val displayLabel: String)
    private data class HandButton(val label: String, val rect: RectF, val target: HandMode)

    private var rows: List<KeyRow> = emptyList()
    private var placed: List<PlacedKey> = emptyList()
    private var handButtons: List<HandButton> = emptyList()
    private var pressedHandButton = -1
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var settings: KeyboardSettings = KeyboardSettings.DEFAULT
    private var palette: Palette = KeyboardTheme.palette(com.customkeyboard.danmoum.core.ThemePreset.LIGHT)
    private var shiftActive = false

    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity
    private val touchSlopSq: Float = ViewConfiguration.get(context).scaledTouchSlop.let { it * it.toFloat() }

    /** 누른 키를 유지할 이탈 허용 거리(스침 오타 방지): 키 경계에서 이만큼 넘게 벗어나야 키를 바꾼다. */
    private val keySwitchHysteresisPx: Float = 10f * density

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
            handButtons = emptyList()
            return
        }
        val margin = settings.screenMarginDp * density
        // v1.0.4: 높이 비율이 낮아지면 행 간격·상하 패딩도 함께 줄어 빈 공간이 남지 않는다.
        val gap = KeyboardGeometry.rowGapDp(settings) * density
        val topPad = KeyboardGeometry.verticalPadDp(settings) * density
        val bottomPad = topPad
        val rowCount = rows.size
        // v1.0.6: 한손 모드면 본체 폭을 84%로 줄여 왼족/오른쪽에 붙인다.
        val bodyWidth = width * KeyboardGeometry.handWidthRatio(settings)
        val bodyLeft = KeyboardGeometry.handBodyLeft(settings, width.toFloat())
        val availW = (bodyWidth - margin * 2f).coerceAtLeast(1f)
        val availH = height - topPad - bottomPad - gap * (rowCount - 1)
        val rowH = (availH / rowCount).coerceAtLeast(1f)
        val list = ArrayList<PlacedKey>()
        var y = topPad
        for (row in rows) {
            val totalWeight = row.keys.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(0.001f)
            val rowAvailW = availW - gap * (row.keys.size - 1)
            var x = bodyLeft + margin
            for (k in row.keys) {
                val w = rowAvailW * (k.weight / totalWeight)
                val rect = RectF(x, y, x + w, y + rowH)
                list.add(PlacedKey(k, rect, k.label))
                x += w + gap
            }
            y += rowH + gap
        }
        placed = list
        handButtons = buildHandButtons(bodyLeft, bodyWidth, topPad, height - bottomPad)
    }

    /**
     * 한손 모드에서 생기는 반대쪽 빈 공간에 놓이는 작은 버튼(반대쪽 손 전환 · 전체 복귀).
     * 전체 모드면 빈 공간이 없으므로 버튼도 없다.
     */
    private fun buildHandButtons(
        bodyLeft: Float,
        bodyWidth: Float,
        contentTop: Float,
        contentBottom: Float,
    ): List<HandButton> {
        val mode = settings.handMode
        if (mode == HandMode.FULL) return emptyList()
        val emptyLeft = if (mode == HandMode.LEFT) bodyLeft + bodyWidth else 0f
        val emptyRight = if (mode == HandMode.LEFT) width.toFloat() else bodyLeft
        val pad = 4f * density
        val bw = (emptyRight - emptyLeft - pad * 2f).coerceAtLeast(24f * density)
        val bx = emptyLeft + (emptyRight - emptyLeft - bw) / 2f
        val contentH = (contentBottom - contentTop).coerceAtLeast(1f)
        val between = (contentH * 0.03f).coerceIn(4f * density, 10f * density)
        val arrowH = (contentH * 0.44f).coerceIn(34f * density, 96f * density)
        val fullH = (contentH * 0.24f).coerceIn(24f * density, 56f * density)
        val totalH = arrowH + between + fullH
        val top = contentTop + ((contentH - totalH) / 2f).coerceAtLeast(0f)
        val arrowTarget = if (mode == HandMode.LEFT) HandMode.RIGHT else HandMode.LEFT
        val arrowLabel = if (mode == HandMode.LEFT) "오른손\n▶" else "◀\n왼손"
        val arrowRect = RectF(bx, top, bx + bw, top + arrowH)
        val fullRect = RectF(bx, top + arrowH + between, bx + bw, top + arrowH + between + fullH)
        return listOf(
            HandButton(arrowLabel, arrowRect, arrowTarget),
            HandButton("전체", fullRect, HandMode.FULL),
        )
    }

    /**
     * 좌표에 해당하는 키 찾기.
     * - 키 rect 안이면 그 키.
     * - 터치 근접 보정 OFF: 여백·빈칸·키 사이 gap 은 없는 것으로 본다.
     * - 터치 근접 보정 ON: 3줄 왼쪽 빈칸(SPACER)은 같은 줄의 가장 가까운 유효 키(예: ㅋ)로 흡수하고,
     *   키 사이 gap·가장자리는 가장 가까운 유효 키 중심의 키로 보정한다.
     */
    private fun indexAt(x: Float, y: Float): Int {
        for (i in placed.indices) {
            if (placed[i].key.kind == KeyKind.SPACER) continue
            if (placed[i].rect.contains(x, y)) return i
        }
        if (!settings.touchCorrection) return -1
        // SPACER 빈칸은 같은 줄에서 가장 가까운(경계까지 거리) 유효 키로 흡수한다.
        val spacer = placed.firstOrNull { it.key.kind == KeyKind.SPACER && it.rect.contains(x, y) }
        if (spacer != null) {
            var best = -1
            var bestDist = Float.MAX_VALUE
            for (i in placed.indices) {
                if (placed[i].key.kind == KeyKind.SPACER) continue
                val r = placed[i].rect
                if (spacer.rect.centerY() >= r.top && spacer.rect.centerY() <= r.bottom) {
                    val dx = when {
                        x < r.left -> r.left - x
                        x > r.right -> x - r.right
                        else -> 0f
                    }
                    if (dx < bestDist) {
                        bestDist = dx
                        best = i
                    }
                }
            }
            if (best >= 0) return best
        }
        val tolH = settings.keyGapDp * density + 12f * density
        val tolV = settings.keyGapDp * density + 10f * density
        var best = -1
        var bestEdge = Float.MAX_VALUE
        var bestCenter = Float.MAX_VALUE
        for (i in placed.indices) {
            if (placed[i].key.kind == KeyKind.SPACER) continue
            val r = placed[i].rect
            if (x >= r.left - tolH && x <= r.right + tolH && y >= r.top - tolV && y <= r.bottom + tolV) {
                // 키 경계까지의 거리로 고르고(넓은 키가 불리해지지 않게), 같으면 중심이 가까운 키를 고른다.
                val dxEdge = max(max(r.left - x, 0f), x - r.right)
                val dyEdge = max(max(r.top - y, 0f), y - r.bottom)
                val edge = dxEdge * dxEdge + dyEdge * dyEdge
                val cdx = x - r.centerX()
                val cdy = y - r.centerY()
                val center = cdx * cdx + cdy * cdy
                if (edge < bestEdge - 0.001f || (abs(edge - bestEdge) <= 0.001f && center < bestCenter)) {
                    bestEdge = edge
                    bestCenter = center
                    best = i
                }
            }
        }
        return best
    }

    /** 키 rect 경계에서 이탈한 거리(px). rect 안이면 0. */
    private fun outsideDistancePx(rect: RectF, x: Float, y: Float): Float {
        val dx = max(max(rect.left - x, 0f), x - rect.right)
        val dy = max(max(rect.top - y, 0f), y - rect.bottom)
        return sqrt(dx * dx + dy * dy)
    }

    private fun handButtonAt(x: Float, y: Float): Int {
        for (i in handButtons.indices) {
            if (handButtons[i].rect.contains(x, y)) return i
        }
        return -1
    }

    /**
     * 키를 길게 누르면 입력할 글자(v1.0.5).
     * - 두 번 탭(기본)·시프트 모드: 기호([KeySpec.symbol]) 전용. 쌍자음·겹모음은 두 번 탭/시프트로 넣는다.
     * - 길게 누르기 모드: 쌍자음·겹모음이 있는 키는 그 글자([KeySpec.alternate]), 나머지 키는 기호.
     */
    private fun longPressTarget(key: KeySpec): String? {
        if (key.kind != KeyKind.CHAR) return null
        if (settings.doubleConsonantMode == DoubleConsonantMode.LONG_PRESS && key.alternate != null) {
            return key.alternate
        }
        return key.symbol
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
                val alt = longPressTarget(pk.key) ?: return@Runnable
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

    /** 현재 활성 포인터의 키 누르기를 시작한다. */
    private fun beginKeyPress(idx: Int, x: Float, y: Float) {
        cancelTimers()
        pressedIndex = idx
        longPressTriggered = false
        showAlternateInPopup = false
        downX = x
        downY = y
        val key = placed[idx].key
        if (key.kind == KeyKind.SPACE) {
            spaceMoved = false
            spaceSteps = 0
        }
        onHaptic?.invoke()
        when {
            key.kind == KeyKind.BACKSPACE -> handler.postDelayed(longPressRunnable, LONG_PRESS_MS)
            key.kind == KeyKind.CHAR && longPressTarget(key) != null -> handler.postDelayed(longPressRunnable, LONG_PRESS_MS)
        }
        invalidate()
    }

    /** 확정된 키 하나를 입력 이벤트로 보낸다(손을 뗀 때, 또는 멀티터치 롤오버로 다음 손가락이 닿았을 때). */
    private fun commitKeyAt(idx: Int, now: Long, spaceWasMoved: Boolean) {
        if (idx !in placed.indices) return
        val pk = placed[idx]
        performClick()
        when (pk.key.kind) {
            KeyKind.CHAR -> events?.onCharacter(pk.displayLabel, now)
            KeyKind.SHIFT -> events?.onShiftToggle()
            KeyKind.BACKSPACE -> events?.onBackspace()
            KeyKind.ENTER -> events?.onEnter()
            KeyKind.SPACE -> if (!spaceWasMoved) events?.onSpace()
            KeyKind.LANGUAGE -> events?.onLanguageToggle()
            KeyKind.SYMBOLS -> events?.onSymbolsToggle()
            KeyKind.SYMBOLS_PAGE -> events?.onSymbolsPageToggle()
            KeyKind.SPACER -> Unit
        }
    }

    /** 활성 포인터의 키 상태를 비운다. */
    private fun clearActiveKey() {
        pressedIndex = -1
        longPressTriggered = false
        showAlternateInPopup = false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelTimers()
                activePointerId = event.getPointerId(0)
                pressedHandButton = -1
                // 한손 모드 전환 버튼을 키보다 먼저 확인한다.
                val hb = handButtonAt(event.x, event.y)
                if (hb >= 0) {
                    pressedIndex = -1
                    pressedHandButton = hb
                    parent?.requestDisallowInterceptTouchEvent(true)
                    onHaptic?.invoke()
                    invalidate()
                    return true
                }
                val idx = indexAt(event.x, event.y)
                if (idx < 0 || placed[idx].key.kind == KeyKind.SPACER) {
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                    pressedIndex = -1
                    return false
                }
                // 스페이스 좌우 드래그(커서 이동) 중 부모 뷰가 터치를 가로채지 않게 한다.
                parent?.requestDisallowInterceptTouchEvent(true)
                beginKeyPress(idx, event.x, event.y)
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (pressedHandButton >= 0) return true
                val actionIndex = event.actionIndex
                val pid = event.getPointerId(actionIndex)
                val x = event.getX(actionIndex)
                val y = event.getY(actionIndex)
                // 스페이스 커서 드래그 중에는 추가 손가락을 무시한다.
                val currentKey = placed.getOrNull(pressedIndex)?.key
                if (currentKey?.kind == KeyKind.SPACE && settings.spaceCursorSwipe) return true
                // 눌려 있던 포인터의 키를 즉시 확정한다(롱프레스가 이미 실행됐으면 중복 입력하지 않는다).
                val idx = pressedIndex
                if (idx in placed.indices) {
                    val wasLong = longPressTriggered
                    val wasSpaceMoved = spaceMoved
                    cancelTimers()
                    clearActiveKey()
                    if (!wasLong) commitKeyAt(idx, event.eventTime, wasSpaceMoved)
                } else {
                    cancelTimers()
                    clearActiveKey()
                }
                // 새 포인터를 활성 포인터로 전환해 햅틱·팝업·롱프레스 타이머를 이어받는다.
                activePointerId = pid
                val newIdx = indexAt(x, y)
                if (newIdx >= 0 && placed.getOrNull(newIdx)?.key?.kind != KeyKind.SPACER) {
                    beginKeyPress(newIdx, x, y)
                } else {
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (pressedHandButton >= 0) return true
                val pointerIndex = event.findPointerIndex(activePointerId)
                if (pointerIndex < 0) return true
                val x = event.getX(pointerIndex)
                val y = event.getY(pointerIndex)
                val idx = pressedIndex
                if (idx < 0) return true
                val pk = placed.getOrNull(idx) ?: return true
                if (pk.key.kind == KeyKind.SPACE && settings.spaceCursorSwipe) {
                    // 오른쪽으로 +26dp 마다 한 글자, 왼쪽으로 -26dp 마다 한 글자.
                    // 되돌리면(desired 가 줄면) 커서도 반대로 돌아온다.
                    val total = x - downX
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
                    val dx = x - downX
                    val dy = y - downY
                    if (dx * dx + dy * dy > touchSlopSq) {
                        val newIdx = indexAt(x, y)
                        // v1.0.6: 누른 키 경계에서 10dp 이상 확실히 벗어났을 때만 키를 바꿔
                        // 빠르게 치다 살짝 미끄러진 스침 오타를 막는다.
                        if (newIdx >= 0 && newIdx != pressedIndex &&
                            outsideDistancePx(pk.rect, x, y) >= keySwitchHysteresisPx
                        ) {
                            handler.removeCallbacks(longPressRunnable)
                            handler.removeCallbacks(repeatDeleteRunnable)
                            handler.removeCallbacks(repeatWordRunnable)
                            pressedIndex = newIdx
                            showAlternateInPopup = false
                            longPressTriggered = false
                            val nk = placed[newIdx].key
                            if (nk.kind == KeyKind.BACKSPACE ||
                                (nk.kind == KeyKind.CHAR && longPressTarget(nk) != null)
                            ) {
                                handler.postDelayed(longPressRunnable, LONG_PRESS_MS)
                            }
                            if (nk.kind == KeyKind.SPACE) {
                                spaceMoved = false
                                spaceSteps = 0
                                downX = x
                                downY = y
                            }
                            onHaptic?.invoke()
                            invalidate()
                        }
                    }
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val actionIndex = event.actionIndex
                val pid = event.getPointerId(actionIndex)
                // 비활성 포인터(이미 롤오버로 확정된 손가락)가 떨어지면 무시한다.
                if (pid != activePointerId) return true
                val idx = pressedIndex
                val wasLong = longPressTriggered
                val wasSpaceMoved = spaceMoved
                cancelTimers()
                clearActiveKey()
                activePointerId = MotionEvent.INVALID_POINTER_ID
                invalidate()
                if (idx in placed.indices && !wasLong) {
                    commitKeyAt(idx, event.eventTime, wasSpaceMoved)
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                cancelTimers()
                parent?.requestDisallowInterceptTouchEvent(false)
                activePointerId = MotionEvent.INVALID_POINTER_ID
                if (pressedHandButton >= 0) {
                    val bi = pressedHandButton
                    pressedHandButton = -1
                    val inside = handButtons.getOrNull(bi)?.rect?.contains(event.x, event.y) == true
                    val target = handButtons.getOrNull(bi)?.target
                    invalidate()
                    if (inside && target != null && target != settings.handMode) {
                        onHaptic?.invoke()
                        events?.onHandModeChange(target)
                    }
                    return true
                }
                val idx = pressedIndex
                val wasLong = longPressTriggered
                val wasSpaceMoved = spaceMoved
                clearActiveKey()
                invalidate()
                if (idx !in placed.indices) return true
                if (wasLong) return true
                commitKeyAt(idx, event.eventTime, wasSpaceMoved)
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                cancelTimers()
                parent?.requestDisallowInterceptTouchEvent(false)
                activePointerId = MotionEvent.INVALID_POINTER_ID
                pressedHandButton = -1
                clearActiveKey()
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

    /** v1.0.5: 높이를 낮춰도 글자 크기는 줄이지 않는다(설정 fontSizeSp 기본 크기 유지). */
    private fun baseTextSizePx(): Float =
        settings.fontSizeSp * scaledDensity * KeyboardGeometry.fontRatio(settings)

    /**
     * 키 하나에 그릴 기본 글자 크기(px). 높이 설정과 무관하게 100% 기본 크기를 쓰고,
     * 기기 글꼴 배율이 커서 글자 세로가 키 높이를 넘는 경우에만 잘리지 않게 최소한으로 맞춘다.
     */
    internal fun mainTextSizePx(key: KeySpec, rowHeightPx: Float): Float {
        val base = baseTextSizePx()
        var size = when {
            key.kind == KeyKind.SPACE -> base * 0.58f
            key.kind != KeyKind.CHAR -> base * 0.95f
            key.label.length > 1 -> base * 0.72f
            else -> base
        }
        textPaint.textSize = size
        val fm = textPaint.fontMetrics
        val glyphHeight = fm.descent - fm.ascent
        val maxGlyph = rowHeightPx * KeyboardGeometry.MAX_GLYPH_HEIGHT_RATIO
        if (glyphHeight > maxGlyph && glyphHeight > 0f) {
            size *= maxGlyph / glyphHeight
        }
        return size
    }

    /** 키 오른쪽 위 보조 기호 글자 크기(px). 작은 높이에서도 키 밖으로 나가지 않게 제한한다. */
    internal fun subLabelTextSizePx(rowHeightPx: Float): Float =
        min(baseTextSizePx() * 0.44f, rowHeightPx * 0.34f)

    /** 보조 기호 상단 여백(px). */
    internal fun subLabelTopPadPx(rowHeightPx: Float): Float =
        min(4f * density * KeyboardGeometry.shrinkRatio(settings), rowHeightPx * 0.06f)

    /** 보조 기호 오른쪽 여백(px). */
    internal fun subLabelRightPadPx(): Float =
        max(2f * density, 4f * density * KeyboardGeometry.shrinkRatio(settings))

    private fun drawKeys(canvas: Canvas) {
        canvas.drawColor(palette.background)
        val radius = settings.cornerRadiusDp * density
        val rowHeightPx = placed.firstOrNull()?.rect?.height() ?: height.toFloat()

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

            val longTarget = longPressTarget(pk.key)
            val label = if (pressed && showAlternateInPopup) {
                longTarget ?: pk.displayLabel
            } else {
                pk.displayLabel
            }
            textPaint.color = when {
                isActiveShift -> palette.accentText
                isSpecial || isSpace -> palette.specialText
                else -> palette.keyText
            }
            var textSize = mainTextSizePx(pk.key, rowHeightPx)
            textPaint.textSize = textSize
            val maxTextW = pk.rect.width() * 0.86f
            val measured = textPaint.measureText(label)
            if (measured > maxTextW && measured > 0f) {
                textSize *= maxTextW / measured
                textPaint.textSize = textSize
            }
            val fm = textPaint.fontMetrics
            val baseline = pk.rect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(label, pk.rect.centerX(), baseline, textPaint)

            if (longTarget != null && pk.key.kind == KeyKind.CHAR && label != longTarget) {
                subTextPaint.color = palette.subText
                subTextPaint.alpha = 190
                subTextPaint.textSize = subLabelTextSizePx(rowHeightPx)
                val fm2 = subTextPaint.fontMetrics
                val subBaseline = pk.rect.top + subLabelTopPadPx(rowHeightPx) - fm2.ascent
                canvas.drawText(longTarget, pk.rect.right - subLabelRightPadPx(), subBaseline, subTextPaint)
            }
        }
        drawHandButtons(canvas)
        drawPopup(canvas)
    }

    /** 한손 모드에서 반대쪽 빈 공간에 놓인 작은 전환 버튼(반대쪽 손 / 전체)을 그린다. */
    private fun drawHandButtons(canvas: Canvas) {
        for ((index, btn) in handButtons.withIndex()) {
            val pressed = index == pressedHandButton
            keyPaint.color = if (pressed) palette.specialPressed else palette.specialBackground
            val r = min(14f * density, min(btn.rect.width(), btn.rect.height()) / 2f)
            canvas.drawRoundRect(btn.rect, r, r, keyPaint)
            textPaint.color = palette.specialText
            val lines = btn.label.split("\n")
            var size = min(settings.fontSizeSp * scaledDensity * 0.62f, btn.rect.height() * 0.36f)
            textPaint.textSize = size
            val maxW = btn.rect.width() * 0.9f
            val widest = lines.maxOfOrNull { textPaint.measureText(it) } ?: 0f
            if (widest > maxW && widest > 0f) {
                size *= maxW / widest
                textPaint.textSize = size
            }
            val fm = textPaint.fontMetrics
            val lineH = fm.descent - fm.ascent
            val totalH = lineH * lines.size
            var baseline = btn.rect.centerY() - totalH / 2f - fm.ascent
            for (line in lines) {
                canvas.drawText(line, btn.rect.centerX(), baseline, textPaint)
                baseline += lineH
            }
        }
    }

    private fun drawPopup(canvas: Canvas) {
        val pk = placed.getOrNull(pressedIndex) ?: return
        if (!settings.keyPopup) return
        if (pk.key.kind != KeyKind.CHAR) return
        val label = if (showAlternateInPopup) (longPressTarget(pk.key) ?: pk.displayLabel) else pk.displayLabel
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

    /** 테스트에서 특정 키의 길게 누르기 입력값을 확인하기 위한 도우미. */
    internal fun longPressTargetFor(label: String, kind: KeyKind? = null): String? {
        val pk = placed.firstOrNull { it.key.label == label && (kind == null || it.key.kind == kind) }
            ?: return null
        return longPressTarget(pk.key)
    }

    /** 테스트에서 배치된 키의 정의를 확인하기 위한 도우미. */
    internal fun keySpecFor(label: String, kind: KeyKind? = null): KeySpec? =
        placed.firstOrNull { it.key.label == label && (kind == null || it.key.kind == kind) }?.key

    /** 테스트에서 현재 행 높이(px)를 확인하기 위한 도우미. */
    internal fun rowHeightPxForTest(): Float =
        placed.firstOrNull()?.rect?.height() ?: height.toFloat()

    /** 테스트에서 한손 모드 전환 버튼의 위치를 확인하기 위한 도우미. */
    internal fun handButtonRectFor(target: HandMode): RectF? =
        handButtons.firstOrNull { it.target == target }?.rect

    /** 테스트에서 배치된 모든 키 rect 를 확인하기 위한 도우미. */
    internal fun placedRectsForTest(): List<Pair<KeySpec, RectF>> = placed.map { it.key to it.rect }

    companion object {
        private const val LONG_PRESS_MS = 380L
    }
}
