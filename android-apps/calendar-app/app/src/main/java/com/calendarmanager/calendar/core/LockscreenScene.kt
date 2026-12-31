package com.calendarmanager.calendar.core

import java.time.LocalDate
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** 잠금화면 배경 그림 한 조각 — 안드로이드 Canvas 와 미리보기 렌더러가 **같은 장면**을 그린다(순수 Kotlin). */
sealed interface LOp

/** 채운 둥근 사각형. */
data class LRoundRect(val x: Float, val y: Float, val w: Float, val h: Float, val r: Float, val color: Int) : LOp

/** 테두리만 있는 둥근 사각형. */
data class LRoundRectStroke(
    val x: Float, val y: Float, val w: Float, val h: Float, val r: Float, val color: Int, val stroke: Float,
) : LOp

/** 원 — [fill] 이 있으면 채우고, [stroke] 가 있으면 테두리를 두른다(둘 다 가능). */
data class LCircle(
    val cx: Float, val cy: Float, val r: Float, val fill: Int? = null, val stroke: Int? = null, val strokeWidth: Float = 0f,
) : LOp

data class LLine(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val color: Int, val width: Float) : LOp

enum class LAlign { LEFT, CENTER, RIGHT }

/** 글자 — [baseline] 은 글자 기준선(Canvas.drawText 와 같은 규칙). */
data class LText(
    val x: Float,
    val baseline: Float,
    val text: String,
    val size: Float,
    val color: Int,
    val bold: Boolean = false,
    val align: LAlign = LAlign.LEFT,
    val strike: Boolean = false,
) : LOp

/** 바탕 층 — 기본 다크 그라데이션 또는 사진(어둡게 덮음). */
sealed interface LBackground {
    data class DarkGradient(val top: Int, val mid: Int, val bottom: Int) : LBackground
    data class Photo(val dim: Float = 0.58f) : LBackground
}

data class LScene(val width: Int, val height: Int, val background: LBackground, val ops: List<LOp>)

/** 잠금화면 배경 한 장을 그리는 데 필요한 모든 값(문서·설정·화면 크기). */
data class LockscreenInput(
    val todayKey: String,
    val events: List<Event> = emptyList(),
    val categories: List<EventCategory> = emptyList(),
    val todos: List<LockscreenTodo> = emptyList(),
    val settings: LockscreenSettings = LockscreenSettings.DEFAULT,
    val width: Int = 1080,
    val height: Int = 2400,
)

/** 글자 폭 어림·줄임 — 글꼴을 재지 않고도 넘치지 않게 `…` 로 줄인다(순수 Kotlin). */
object LTextFit {

    /** 어림 글자 폭(px). 한글·한자·이모지는 1em, 영문 소문자 0.56em, 숫자·대문자 0.64em. */
    fun estimate(text: String, size: Float, bold: Boolean = false): Float {
        var w = 0f
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val n = Character.charCount(cp)
            w += emOf(cp) * size
            i += n
        }
        return w * if (bold) 1.03f else 1f
    }

    private fun emOf(cp: Int): Float = when {
        cp == ' '.code -> 0.30f
        cp == 0x2026 -> 0.90f
        cp in 0x1100..0x11FF || cp in 0x3000..0x9FFF || cp in 0xAC00..0xD7A3 || cp in 0xF900..0xFAFF -> 1.0f
        cp in 0x4E00..0x9FFF -> 1.0f
        cp >= 0x1F000 || cp in 0x2600..0x27BF -> 1.10f
        cp in '0'.code..'9'.code -> 0.60f
        cp in 'A'.code..'Z'.code -> 0.66f
        cp in 'a'.code..'z'.code -> 0.56f
        cp == '.'.code || cp == ','.code || cp == ':'.code || cp == '\''.code || cp == '!'.code || cp == '|'.code -> 0.32f
        cp == '~'.code || cp == '-'.code -> 0.44f
        cp >= 0x2000 -> 1.0f
        else -> 0.58f
    }

    /** [maxWidth] 안에 들어가게 줄이고, 넘치면 `…` 를 붙인다. */
    fun fit(text: String, size: Float, maxWidth: Float, bold: Boolean = false): String {
        val t = text.trim()
        if (maxWidth <= 0f) return ""
        if (estimate(t, size, bold) <= maxWidth) return t
        val ell = "…"
        val budget = maxWidth - estimate(ell, size, bold)
        val sb = StringBuilder()
        var w = 0f
        var i = 0
        while (i < t.length) {
            val cp = t.codePointAt(i)
            val s = String(Character.toChars(cp))
            val cw = estimate(s, size, bold)
            if (w + cw > budget) break
            sb.append(s)
            w += cw
            i += Character.charCount(cp)
        }
        if (sb.isEmpty()) return ell
        return sb.toString().trimEnd() + ell
    }
}

/**
 * 잠금화면 대시보드 장면 만들기(v1.2.20) — 순수 Kotlin.
 *
 * 화면 폭을 360칸(`u`)으로 놓고 모든 치수를 비례 배치한다. 위에서부터:
 * 1. **D-Day 배너** — 가장 가까운 기념일·중요 일정, 오른쪽에 굵은 `D-N`/`D-Day`/`D+N`
 * 2. **진행률 카드** — `연도 진행률 바` 또는 `3개월 점 달력`
 * 3. **이번 주(일~토) 일정 그리드** — 오늘은 흰 원, 여러 날은 막대, 하루 일정은 알약 + `+N`
 * 4. **할 일 2×2(아이젠하워)** — 중요(📌 고정) × 급함(마감 지남·2일 안)
 *
 * 위쪽 [LockscreenSettings.topMarginPct] 는 잠금화면 시계가 차지하는 자리, 아래 7.5% 는 밀어서 잠금해제·바로가기 자리로 비워 둔다.
 */
object LockscreenScene {

    /** 비례 단위 기준 폭 — 화면 폭 360 이면 1u = 1px. */
    const val U_REF = 360f

    const val GAP_U = 7f
    const val DDAY_H_U = 46f
    const val YEAR_H_U = 58f
    const val DOTS_H_U = 78f
    const val TODO_H_U = 128f
    const val WEEK_MIN_U = 110f
    const val WEEK_HEADER_U = 44f
    const val LANE_PITCH_U = 19f
    const val BAR_H_U = 15.5f
    const val PILL_H_U = 21f
    const val PILL_PITCH_U = 24f
    const val BOTTOM_SAFE = 0.925f
    /** 긴 화면에서 남는 자리를 카드 사이 여백으로 나눌 때 한 간격이 늘어날 수 있는 최대치(u). */
    const val MAX_EXTRA_GAP_U = 10f

    private const val WHITE: Int = 0xFFFFFFFF.toInt()
    private const val TEXT_DIM: Int = 0xB8FFFFFF.toInt()
    private const val TEXT_FAINT: Int = 0x8CFFFFFF.toInt()
    private const val CARD_RGB: Int = 0x1D1E25
    private const val CELL_RGB: Int = 0x2B2C37

    fun white(alpha: Int): Int = (alpha.coerceIn(0, 255) shl 24) or 0x00FFFFFF
    fun withAlpha(rgb: Int, alpha: Int): Int = (rgb and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)
    fun cardFill(opacityPct: Int): Int = withAlpha(CARD_RGB, opacityPct.coerceIn(0, 100) * 255 / 100)
    fun cellFill(opacityPct: Int): Int = withAlpha(CELL_RGB, (opacityPct.coerceIn(0, 100) * 235 / 100).coerceAtLeast(120))

    fun darkGradient(): LBackground.DarkGradient = LBackground.DarkGradient(
        top = 0xFF2B3040.toInt(),
        mid = 0xFF15171F.toInt(),
        bottom = 0xFF090A0D.toInt(),
    )

    fun build(input: LockscreenInput): LScene {
        val s = input.settings.normalized()
        val w = input.width.coerceAtLeast(1)
        val h = input.height.coerceAtLeast(1)
        val bg: LBackground = if (s.effectiveBackground == LockscreenBackground.PHOTO) {
            LBackground.Photo(0.58f)
        } else {
            darkGradient()
        }
        val ops = ArrayList<LOp>(320)
        val today: LocalDate = Dates.parseDateKey(input.todayKey) ?: return LScene(w, h, bg, ops)

        val u = w / U_REF
        val marginX = 16f * u
        val cardW = w - 2f * marginX
        val corner = 16f * u
        val gapBase = GAP_U * u
        val bottomLimit = h * BOTTOM_SAFE

        val dday = if (s.showDday) LockscreenDdayPicker.pick(input.events, input.todayKey) else null
        val progressH = if (s.mode == LockscreenMode.YEAR_BAR) YEAR_H_U * u else DOTS_H_U * u
        val showDday = dday != null
        val showProgress = s.showProgress
        val showWeek = s.showWeek
        val showTodos = s.showTodos

        val enabled = (if (showDday) 1 else 0) + (if (showProgress) 1 else 0) +
            (if (showWeek) 1 else 0) + (if (showTodos) 1 else 0)
        if (enabled == 0) return LScene(w, h, bg, ops)

        val fixedH = (if (showDday) DDAY_H_U * u else 0f) +
            (if (showProgress) progressH else 0f) +
            (if (showTodos) TODO_H_U * u else 0f)
        val gapsBase = (enabled - 1) * gapBase
        val weekNatural = if (showWeek) naturalWeekHeight(input, u) else 0f
        val minTotal = fixedH + gapsBase + (if (showWeek) WEEK_MIN_U * u else 0f)
        var topY = h * s.topMarginPct / 100f
        if (topY + minTotal > bottomLimit) {
            topY = max(h * 0.16f, bottomLimit - minTotal)
        }
        val availH = (bottomLimit - topY).coerceAtLeast(0f)

        // 주간 카드는 필요한 만큼만 차지한다. 남는 자리는 카드 사이 여백으로 조금씩(최대 10u) 나누고
        // 그래도 남으면 맨 아래 안전 자리 위에 그대로 둔다 — 긴 화면에서 주간 카드 속이 휑해지지 않는다.
        val weekH: Float
        var gap = gapBase
        if (showWeek) {
            if (fixedH + gapsBase + weekNatural <= availH) {
                weekH = weekNatural
                val leftover = availH - fixedH - gapsBase - weekH
                if (enabled > 1) gap += min(leftover / (enabled - 1), MAX_EXTRA_GAP_U * u)
            } else {
                weekH = max(WEEK_MIN_U * u, availH - fixedH - gapsBase)
            }
        } else {
            weekH = 0f
            val leftover = (availH - fixedH - gapsBase).coerceAtLeast(0f)
            if (enabled > 1) gap += min(leftover / (enabled - 1), MAX_EXTRA_GAP_U * u)
        }

        val alpha = s.cardOpacityPct * 255 / 100
        val cardColor = withAlpha(CARD_RGB, alpha)

        var y = topY
        var drawn = 0
        fun nextY(cardH: Float) {
            y += cardH
            drawn++
            if (drawn < enabled) y += gap
        }

        if (dday != null) {
            drawDday(ops, dday, marginX, y, cardW, DDAY_H_U * u, corner, u, cardColor)
            nextY(DDAY_H_U * u)
        }

        if (showProgress) {
            if (s.mode == LockscreenMode.YEAR_BAR) {
                drawYearBar(ops, LockscreenYear.progress(today), marginX, y, cardW, progressH, corner, u, cardColor)
            } else {
                drawDotMonths(ops, today, marginX, y, cardW, progressH, corner, u, cardColor)
            }
            nextY(progressH)
        }

        if (showWeek) {
            drawWeek(ops, input, marginX, y, cardW, weekH, corner, u, cardColor)
            nextY(weekH)
        }

        if (showTodos) {
            drawTodos(ops, input.todos, input.todayKey, marginX, y, cardW, TODO_H_U * u, corner, u, cardColor, s.cardOpacityPct)
            nextY(TODO_H_U * u)
        }

        return LScene(w, h, bg, ops)
    }

    // ------------------------------ 카드 1 — D-Day ------------------------------

    /** 주간 카드가 알약 3줄(과 넘침 줄)을 보여 줄 때 필요한 자연 높이. */
    fun naturalWeekHeight(input: LockscreenInput, u: Float): Float {
        val first = LockscreenWeek.layout(input.events, input.categories, input.todayKey, 3)
        val barArea = if (first.lanes > 0) first.lanes * LANE_PITCH_U * u + 3f * u else 0f
        val rows = first.columns.maxOfOrNull { it.pills.size } ?: 0
        val overflow = if (first.columns.any { it.overflow > 0 }) 1 else 0
        return WEEK_HEADER_U * u + barArea + (rows + overflow) * PILL_PITCH_U * u + 7f * u
    }

    private fun drawDday(
        ops: MutableList<LOp>, d: LockscreenDday,
        x: Float, y: Float, w: Float, h: Float, corner: Float, u: Float, card: Int,
    ) {
        ops.add(LRoundRect(x, y, w, h, corner, card))
        val pad = 16f * u
        val labelSize = 21f * u
        val labelW = LTextFit.estimate(d.label, labelSize, bold = true)
        val titleMax = w - pad * 2f - labelW - 10f * u
        ops.add(LText(x + pad, y + 20f * u, LTextFit.fit(d.title, 14f * u, titleMax, bold = true), 14f * u, WHITE, bold = true))
        ops.add(LText(x + pad, y + 35.5f * u, LTextFit.fit(d.subtitle, 10.5f * u, titleMax), 10.5f * u, TEXT_DIM))
        ops.add(LText(x + w - pad, y + 30.5f * u, d.label, labelSize, WHITE, bold = true, align = LAlign.RIGHT))
    }

    // ------------------------------ 카드 2A — 연도 진행률 바 ------------------------------

    private fun drawYearBar(
        ops: MutableList<LOp>, p: YearProgress,
        x: Float, y: Float, w: Float, h: Float, corner: Float, u: Float, card: Int,
    ) {
        ops.add(LRoundRect(x, y, w, h, corner, card))
        val pad = 16f * u
        ops.add(LText(x + pad, y + 21.5f * u, "${p.year}", 13f * u, WHITE, bold = true))
        ops.add(LText(x + w - pad, y + 21.5f * u, "${p.percent}%", 13f * u, WHITE, bold = true, align = LAlign.RIGHT))
        val trackX = x + pad
        val trackY = y + 30f * u
        val trackW = w - pad * 2f
        val trackH = 5f * u
        val r = trackH / 2f
        ops.add(LRoundRect(trackX, trackY, trackW, trackH, r, white(46)))
        val fillW = trackW * p.percent / 100f
        if (fillW > 0f) ops.add(LRoundRect(trackX, trackY, max(fillW, trackH), trackH, r, WHITE))
        ops.add(LText(x + pad, y + 50f * u, "오늘 ${p.todayText} · ${p.remainingText}", 10f * u, TEXT_DIM))
    }

    // ------------------------------ 카드 2B — 3개월 점 달력 ------------------------------

    private fun drawDotMonths(
        ops: MutableList<LOp>, today: LocalDate,
        x: Float, y: Float, w: Float, h: Float, corner: Float, u: Float, card: Int,
    ) {
        ops.add(LRoundRect(x, y, w, h, corner, card))
        val months = LockscreenDots.months(today)
        val innerPad = 10f * u
        val blockW = (w - innerPad * 2f) / 3f
        val colPitch = 7.4f * u
        val rowPitch = 7.3f * u
        val dotR = 2.15f * u
        val gridTop = y + 25.5f * u
        for ((i, dm) in months.withIndex()) {
            val bcx = x + innerPad + blockW * (i + 0.5f)
            ops.add(
                LText(
                    bcx, y + 16f * u, dm.label, 10f * u,
                    if (dm.isCurrent) WHITE else TEXT_FAINT,
                    bold = true, align = LAlign.CENTER,
                ),
            )
            dm.weeks.forEachIndexed { r, week ->
                week.forEachIndexed { c, cell ->
                    if (cell == null) return@forEachIndexed
                    val cx = bcx + (c - 3) * colPitch
                    val cy = gridTop + r * rowPitch
                    when (cell.state) {
                        DotState.PAST -> ops.add(LCircle(cx, cy, dotR, fill = white(235)))
                        DotState.TODAY -> ops.add(LCircle(cx, cy, dotR + 0.95f * u, fill = null, stroke = WHITE, strokeWidth = 1.25f * u))
                        DotState.FUTURE -> ops.add(LCircle(cx, cy, dotR, fill = white(46)))
                    }
                }
            }
        }
        val p = LockscreenYear.progress(today)
        ops.add(LText(x + 16f * u, y + h - 7f * u, "오늘 ${p.todayText} · ${p.remainingText}", 9.5f * u, TEXT_DIM))
    }

    // ------------------------------ 카드 3 — 이번 주 일정 그리드 ------------------------------

    private fun drawWeek(
        ops: MutableList<LOp>, input: LockscreenInput,
        x: Float, y: Float, w: Float, h: Float, corner: Float, u: Float, card: Int,
    ) {
        ops.add(LRoundRect(x, y, w, h, corner, card))
        val padX = 7f * u
        val colW = (w - padX * 2f) / 7f
        val gridLeft = x + padX
        fun colX(c: Int): Float = gridLeft + colW * c

        val todayKey = input.todayKey
        val weekStart = LockscreenWeek.weekStart(todayKey)
        val weekDays = LockscreenWeek.days(weekStart)

        val first = LockscreenWeek.layout(input.events, input.categories, todayKey, 0)
        val lanes = first.lanes
        val barAreaH = if (lanes > 0) lanes * LANE_PITCH_U * u + 3f * u else 0f
        val pillBudget = h - WEEK_HEADER_U * u - barAreaH - 7f * u
        val maxPills = floor(pillBudget / (PILL_PITCH_U * u)).toInt().coerceIn(0, 3)
        val week = LockscreenWeek.layout(input.events, input.categories, todayKey, maxPills)

        val todayCol = week.days.indexOf(todayKey)
        if (todayCol >= 0) {
            ops.add(
                LRoundRect(
                    colX(todayCol) + 1f * u, y + WEEK_HEADER_U * u,
                    colW - 2f * u, h - WEEK_HEADER_U * u - 4f * u, 8f * u, white(16),
                ),
            )
        }

        val names = arrayOf("일", "월", "화", "수", "목", "금", "토")
        val numSize = 12f * u
        for (c in 0 until 7) {
            val key = week.days[c]
            val d = Dates.parseDateKey(key) ?: continue
            val isToday = key == todayKey
            val wdColor = when {
                isToday -> WHITE
                c == 0 -> 0xFFFF8F8F.toInt()
                c == 6 -> 0xFF8FB4FF.toInt()
                else -> 0xFFC9CAD3.toInt()
            }
            val cx = colX(c) + colW / 2f
            ops.add(LText(cx, y + 16f * u, names[c], 9.5f * u, wdColor, bold = isToday, align = LAlign.CENTER))
            val cy = y + 30.5f * u
            if (isToday) ops.add(LCircle(cx, cy, 10.5f * u, fill = WHITE))
            ops.add(
                LText(
                    cx, cy + 4.3f * u, "${d.dayOfMonth}", numSize,
                    if (isToday) 0xFF14151A.toInt() else 0xFFF0F0F5.toInt(),
                    bold = true, align = LAlign.CENTER,
                ),
            )
        }
        // 날 사이 옅은 세로 구분선
        val sepY1 = y + WEEK_HEADER_U * u
        val sepY2 = y + h - 6f * u
        for (c in 1 until 7) {
            val lx = colX(c)
            ops.add(LLine(lx, sepY1, lx, sepY2, white(16), 0.7f * u))
        }

        val barsTop = y + WEEK_HEADER_U * u
        val barH = BAR_H_U * u
        val barSize = 8.5f * u
        for (b in week.bars) {
            val bx = colX(b.startCol) + 1.5f * u
            val bRight = colX(b.endCol) + colW - 1.5f * u
            val by = barsTop + b.lane * LANE_PITCH_U * u
            ops.add(LRoundRect(bx, by, bRight - bx, barH, 5f * u, b.fill))
            val titleMax = bRight - bx - 8f * u
            ops.add(
                LText(
                    bx + 4f * u, by + barH * 0.72f, LTextFit.fit(b.title, barSize, titleMax, bold = true),
                    barSize, WHITE, bold = true, strike = b.done,
                ),
            )
        }

        val pillsTop = barsTop + barAreaH
        val pillH = PILL_H_U * u
        val pillTitle = 8.0f * u
        val pillTime = 6.6f * u
        for (c in 0 until 7) {
            val col = week.columns[c]
            val px = colX(c) + 1.5f * u
            val pw = colW - 3f * u
            col.pills.forEachIndexed { i, p ->
                val py = pillsTop + i * PILL_PITCH_U * u
                ops.add(LRoundRect(px, py, pw, pillH, 4.5f * u, p.fill))
                val titleMax = pw - 6f * u
                if (p.timeLabel.isNotEmpty()) {
                    ops.add(
                        LText(
                            px + 3f * u, py + 9f * u, LTextFit.fit(p.title, pillTitle, titleMax, bold = true),
                            pillTitle, WHITE, bold = true, strike = p.done,
                        ),
                    )
                    ops.add(LText(px + 3f * u, py + 17.3f * u, p.timeLabel, pillTime, 0xD9FFFFFF.toInt()))
                } else {
                    ops.add(
                        LText(
                            px + 3f * u, py + 13.2f * u, LTextFit.fit(p.title, pillTitle, titleMax, bold = true),
                            pillTitle, WHITE, bold = true, strike = p.done,
                        ),
                    )
                }
            }
            if (col.overflow > 0) {
                val oy = pillsTop + col.pills.size * PILL_PITCH_U * u
                ops.add(LText(colX(c) + colW / 2f, oy + 9f * u, "+${col.overflow}", 8.5f * u, TEXT_FAINT, bold = true, align = LAlign.CENTER))
            }
        }

        val hasAnything = week.bars.isNotEmpty() || week.columns.any { it.total > 0 }
        if (!hasAnything) {
            ops.add(
                LText(
                    x + w / 2f, y + WEEK_HEADER_U * u + 34f * u, "이번 주 일정이 없어요",
                    10f * u, TEXT_FAINT, align = LAlign.CENTER,
                ),
            )
        }
    }

    // ------------------------------ 카드 4 — 할 일 2×2 ------------------------------

    private fun drawTodos(
        ops: MutableList<LOp>, todos: List<LockscreenTodo>, todayKey: String,
        x: Float, y: Float, w: Float, h: Float, corner: Float, u: Float, card: Int, opacityPct: Int,
    ) {
        ops.add(LRoundRect(x, y, w, h, corner, card))
        val gapC = 5f * u
        val cellW = (w - gapC) / 2f
        val cellH = (h - gapC) / 2f
        val matrix = LockscreenEisenhower.matrix(todos, todayKey)
        val cellColor = cellFill(opacityPct)
        for (q in 0 until 4) {
            val cx = x + (q % 2) * (cellW + gapC)
            val cy = y + (q / 2) * (cellH + gapC)
            ops.add(LRoundRect(cx, cy, cellW, cellH, 12f * u, cellColor))
            ops.add(LRoundRectStroke(cx, cy, cellW, cellH, 12f * u, white(18), 0.8f * u))
            val quad = matrix.quadrants[q]
            ops.add(LCircle(cx + 11f * u, cy + 13.5f * u, 2.7f * u, fill = quad.accent))
            ops.add(LText(cx + 17.5f * u, cy + 17.5f * u, quad.label, 10f * u, WHITE, bold = true))
            // 개수 배지
            val bx = cx + cellW - 12f * u
            val by = cy + 13.5f * u
            ops.add(LCircle(bx, by, 6.2f * u, fill = white(30)))
            ops.add(
                LText(
                    bx, by + 3f * u, "${quad.items.size}", 8f * u,
                    if (quad.items.isEmpty()) TEXT_FAINT else WHITE, bold = true, align = LAlign.CENTER,
                ),
            )
            val rowTop = cy + 25f * u
            val rowH = 13.2f * u
            val shown = quad.items.take(2)
            shown.forEachIndexed { i, t ->
                val ry = rowTop + i * rowH + rowH / 2f
                ops.add(LCircle(cx + 11f * u, ry, 3f * u, fill = null, stroke = if (q == 0) white(235) else white(170), strokeWidth = 1.1f * u))
                ops.add(
                    LText(
                        cx + 18f * u, ry + 3.1f * u, LTextFit.fit(t.text, 8.8f * u, cellW - 31f * u),
                        8.8f * u, 0xEBFFFFFF.toInt(),
                    ),
                )
            }
            val more = quad.items.size - shown.size
            if (more > 0) {
                val ry = rowTop + shown.size * rowH + rowH / 2f
                ops.add(LText(cx + 18f * u, ry + 3f * u, "+$more", 8.2f * u, TEXT_FAINT, bold = true))
            }
        }
    }
}
