package com.couplediary.ourtwo.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/**
 * 위젯 달력의 **비트맵 두 장**을 그린다.
 *
 * RemoteViews 로는 칸을 가로지르는 둥근 막대(여러 날 일정)와 칸 오른쪽의 하트를
 * 글자 그대로 그릴 수 없어서, 한 주 폭의 비트맵에 그려 ImageView 로 깐다.
 *  ① [background] — 오늘 칸의 파스텔 배경(칸 전체 높이, 글자가 없어 늘려도 무방)
 *  ② [strip] — 날짜 숫자 줄 아래: 하트 줄 + 여러 날 일정 막대 줄(가운데 정렬·말줄임 없음)
 *
 * 모든 치수는 **픽셀**로 받는다. 글자 크기는 위젯 설정(글자 크기 4단계)을 곱해 넘긴다.
 */
object WeekPainter {

    /** 한 주 비트맵을 그리는 데 필요한 치수(px). */
    data class Metrics(
        val widthPx: Int,
        val heartsLinePx: Float,
        val lanePx: Float,
        val heartTextPx: Float,
        val spanTextPx: Float,
        val density: Float,
        val densityDpi: Int,
    )

    private fun newBitmap(width: Int, height: Int, metrics: Metrics): Bitmap =
        Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888).apply {
            density = metrics.densityDpi
        }

    /**
     * 오늘 칸의 파스텔 배경 — 그 주에 오늘이 있을 때만 비트맵을 만든다.
     * 칸 전체(날짜 숫자·막대·칩) 뒤에 깔린다.
     */
    fun background(week: WeekPlan, heightPx: Int, fill: Int, metrics: Metrics): Bitmap? {
        val col = week.days.indexOfFirst { it.isToday }
        if (col < 0 || heightPx <= 0 || metrics.widthPx <= 0) return null
        val bitmap = newBitmap(metrics.widthPx, heightPx, metrics)
        val canvas = Canvas(bitmap)
        val colW = metrics.widthPx / 7f
        val inset = 1.5f * metrics.density
        val rect = RectF(
            col * colW + inset,
            inset,
            (col + 1) * colW - inset,
            heightPx - inset,
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill }
        canvas.drawRoundRect(rect, 7f * metrics.density, 7f * metrics.density, paint)
        return bitmap
    }

    /**
     * 날짜 숫자 줄 **아래**에 깔리는 띠 — 하트 줄 + 여러 날 일정 막대.
     * 그릴 것이 없으면(하트도 막대도 없음) null 을 돌려주고, 위젯은 ImageView 를 숨긴다.
     *
     * 막대는 주 안에서 시작·끝이 끊긴 쪽만 둥글게 그려 다음 주로 이어지는 인상을 준다.
     * 글자는 막대 **가운데**에 두고, 넘치면 말줄임(…) 대신 글자 크기를 줄여 맞춘다.
     */
    fun strip(
        week: WeekPlan,
        metrics: Metrics,
        palette: WidgetPalette,
        colorOf: (String) -> Int,
    ): Bitmap? {
        val hasHearts = week.days.any { it.pink > 0 || it.red > 0 }
        if (!hasHearts && week.laneCount == 0) return null
        val laneCount = week.laneCount.coerceAtLeast(0)
        val height = (metrics.heartsLinePx + laneCount * metrics.lanePx).toInt().coerceAtLeast(1)
        val bitmap = newBitmap(metrics.widthPx, height, metrics)
        val canvas = Canvas(bitmap)
        val colW = metrics.widthPx / 7f

        // ── 하트 줄 ────────────────────────────────────────────────
        if (hasHearts) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = metrics.heartTextPx
                color = palette.todayText
                textAlign = Paint.Align.RIGHT
                typeface = Typeface.DEFAULT
            }
            val baseline = metrics.heartsLinePx - 1.2f * metrics.density
            for (col in 0 until 7) {
                val day = week.days.getOrNull(col) ?: continue
                if (day.pink == 0 && day.red == 0) continue
                val label = HeartLabel.of(
                    pink = day.pink,
                    red = day.red,
                    widthDp = (colW / metrics.density) - 3f,
                    textSp = metrics.heartTextPx / metrics.density,
                )
                if (label.isEmpty()) continue
                canvas.drawText(label, (col + 1) * colW - 1.5f * metrics.density, baseline, paint)
            }
        }

        // ── 여러 날 일정 막대 ─────────────────────────────────────
        if (laneCount > 0) {
            val top = metrics.heartsLinePx
            val gapX = 1.2f * metrics.density
            val gapY = 1f * metrics.density
            for (bar in week.spans) {
                if (bar.lane >= laneCount) continue
                val laneTop = top + bar.lane * metrics.lanePx + gapY
                val laneBottom = top + (bar.lane + 1) * metrics.lanePx - gapY
                if (laneBottom <= laneTop) continue
                val left = bar.startCol * colW + if (bar.startsHere) gapX else 0f
                val right = (bar.endCol + 1) * colW - if (bar.endsHere) gapX else 0f
                if (right <= left) continue
                val rect = RectF(left, laneTop, right, laneBottom)
                val color = colorOf(bar.cat)
                val radius = (laneBottom - laneTop) / 2f
                canvas.drawRoundRect(rect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })

                // 글자는 막대 안 가운데 — 넘치면 크기를 줄여 말줄임 없이 맞춘다.
                val text = bar.title
                if (text.isNotEmpty()) {
                    val pad = 2.5f * metrics.density
                    val avail = (right - left) - pad * 2
                    if (avail > 4f) {
                        var size = metrics.spanTextPx
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            textAlign = Paint.Align.CENTER
                            typeface = Typeface.DEFAULT_BOLD
                            this.color = textOn(color)
                        }
                        paint.textSize = size
                        var width = paint.measureText(text)
                        while (width > avail && size > metrics.spanTextPx * 0.62f) {
                            size -= 0.5f * metrics.density
                            paint.textSize = size
                            width = paint.measureText(text)
                        }
                        val baseline = rect.centerY() - (paint.descent() + paint.ascent()) / 2f
                        canvas.save()
                        canvas.clipRect(rect)
                        canvas.drawText(text, rect.centerX(), baseline, paint)
                        canvas.restore()
                    }
                }
            }
        }
        return bitmap
    }

    /** 막대 색 위에 읽히는 글자색 — 밝은 색에는 짙은 글자, 어두운 색에는 흰 글자. */
    fun textOn(argb: Int): Int = WidgetColors.textOn(argb)
}
