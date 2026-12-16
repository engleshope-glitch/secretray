package com.calendarmanager.calendar.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import com.calendarmanager.calendar.core.BarStyle
import com.calendarmanager.calendar.core.DoneStyle
import com.calendarmanager.calendar.core.EventKind
import com.calendarmanager.calendar.core.TodayStyle
import com.calendarmanager.calendar.core.WidgetData
import kotlin.math.roundToInt

/**
 * 월간 달력 위젯의 **일정 막대(Pill)** 를 주 단위 비트맵으로 그린다 — v1.1.9, 규칙 통일 v1.2.0.
 *
 * `RemoteViews` 는 뷰를 겹쳐 칸 폭에 맞춰 늘이는 일(weight 스팬)을 할 수 없어서,
 * 한 주(7칸)를 폭으로 나눈 **비트맵 한 장**을 칸들 뒤에 깔고 그 위에 막대를 그린다.
 * 비트맵 폭·줄 높이는 위젯이 실제로 쓰는 dp 를 px 로 바꿔 넣으므로, 칸 경계·글자 크기와
 * 같은 비율로 맞는다([MonthWidgetProvider.spanGeometry]).
 *
 * - 막대 바탕: 분류 색을 흰 글자가 읽히는 밝기까지 어둡게 한 색([BarStyle.pillFill]) — 완료 일정은 흐리게([DoneStyle]).
 * - 글자색: **언제나 선명한 흰색**([BarStyle.PILL_TEXT]) — 다크 테마 파스텔·투명 위젯·어두운 배경화면에서도 같다.
 * - 주 경계에서 잘린 쪽(`continuesBefore`/`continuesAfter`)은 모서리를 덜 둥글게 해 이어짐을 보인다.
 * - 이 달 밖 칸만 지나는 막대는 흐리게(0.55).
 */
object MonthSpanPainter {

    /** 막대 좌우 여백(dp) — 칸 경계에 딱 붙지 않게. */
    private const val GAP_X_DP = 0.6f

    /** 막대 위아래 여백(dp) — 줄 높이 안에서 살짝 띄운다. */
    private const val GAP_Y_DP = 1f

    /** 막대 모서리 반지름(dp) — 끝이 잘린 쪽은 작게. */
    private const val RADIUS_DP = 3.5f
    private const val RADIUS_CUT_DP = 1f

    /** 막대 안쪽 글자 여백(dp). */
    private const val TEXT_PAD_DP = 3f

    /** 이 달 밖 막대의 알파(앱 달력과 같은 0.55). */
    private const val OUTSIDE_ALPHA = 0.55f

    /**
     * 한 주의 막대를 그린 비트맵을 돌려준다. 그릴 막대도 없고 오늘도 이 주에 없으면 null.
     *
     * @param widthPx 막대 영역(7칸)의 폭 px — 위젯 폭에서 여백·주차 칼럼을 뺀 값.
     * @param dayLinePx 날짜 숫자 줄 높이 px — 막대는 그 아래부터 그린다(칸 칩과 같은 자리).
     * @param lanePx 막대 한 줄 높이 px — 칸 칩 글자 줄 높이와 같다.
     * @param textSizePx 막대 글자 크기 px.
     * @param lanes 그 주가 쓰는 막대 줄 수.
     * @param todayCol 오늘 날짜가 있는 칸(0~6). 이 주에 오늘이 없으면 -1.
     * @param todayFill 오늘 칸 배경의 채움색(파스텔 반투명 강조색).
     * @param todayCellPx 오늘 칸이 실제로 차지하는 높이 px — 0 이면 비트맵 높이를 그대로 쓴다.
     */
    fun drawWeek(
        spans: List<WidgetData.MonthSpan>,
        lanes: Int,
        widthPx: Int,
        dayLinePx: Int,
        lanePx: Int,
        textSizePx: Float,
        density: Float,
        densityDpi: Int,
        colorOf: (EventKind) -> Int,
        todayCol: Int = -1,
        todayFill: Int = 0,
        todayCellPx: Float = 0f,
    ): Bitmap? {
        val hasToday = todayCol in 0..6 && dayLinePx > 0 && widthPx > 0
        val hasBars = spans.isNotEmpty() && lanes > 0 && lanePx > 0
        if (!hasToday && !hasBars) return null
        val laneCount = if (hasBars) lanes else 0
        val contentPx = dayLinePx + laneCount * lanePx
        // 오늘 칸 배경은 이 주 칸 높이를 채웠다. 막대 비트맵이 그보다 짧으면 비트맵을 늘려 그린다
        // (비트맵은 칸 뒤에 깔리고 FrameLayout 밖으로는 잘리므로, 늘려도 옆 주를 침범하지 않는다).
        val heightPx = maxOf(contentPx, if (hasToday) todayCellPx.roundToInt() else 0).coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        // 비트맵 밀도를 기기 밀도로 두어 ImageView(wrap_content) 가 px 를 dp 그대로 잡게 한다.
        bitmap.density = densityDpi
        val canvas = Canvas(bitmap)
        val columnPx = widthPx / 7f
        val gapX = GAP_X_DP * density
        val gapY = GAP_Y_DP * density
        val radius = RADIUS_DP * density
        val radiusCut = RADIUS_CUT_DP * density

        // 오늘 강조(v1.2.2 → 칸 채움 v1.2.4) — 날짜 숫자·칩 뒤로 **칸 전체에 둥근 모서리의 파스텔 배경**을 깐다.
        // RemoteViews 로는 칸 배경의 둥근 모서리를 바꿀 수 없어(API 31 미만) 막대 비트맵과 같은 판에 그린다.
        // 칸들의 뒤에 깔리므로 숫자·막대 글자는 그대로 읽힌다.
        if (hasToday) {
            val b = TodayStyle.cellBounds(todayCol, columnPx, heightPx.toFloat(), density)
            val cellRect = RectF(b[0], b[1], b[2], b[3])
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = todayFill
            }
            val corner = TodayStyle.cornerPx(density)
            canvas.drawRoundRect(cellRect, corner, corner, fillPaint)
        }

        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            isSubpixelText = true
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            textSize = textSizePx
            textAlign = Paint.Align.CENTER
        }
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val path = Path()
        val rect = RectF()

        for (span in spans) {
            if (span.lane >= laneCount) continue
            val left = columnPx * span.startCol + gapX
            val right = columnPx * (span.endCol + 1) - gapX
            val top = dayLinePx + span.lane * lanePx + gapY
            val bottom = dayLinePx + (span.lane + 1) * lanePx - gapY
            if (right <= left || bottom <= top) continue

            val base = colorOf(span.kind)
            // 분류 색 → 흰 글자가 읽히는 막대 바탕(v1.2.0). 단일·다일 구분 없이 같은 규칙.
            val fill = BarStyle.pillFill(base)
            val alpha = (if (span.outside) OUTSIDE_ALPHA else 1f) * (if (span.done) DoneStyle.WIDGET_ALPHA else 1f)
            barPaint.color = withAlpha(fill, alpha)

            val rLeft = if (span.continuesBefore) radiusCut else radius
            val rRight = if (span.continuesAfter) radiusCut else radius
            rect.set(left, top, right, bottom)
            path.reset()
            path.addRoundRect(
                rect,
                floatArrayOf(
                    rLeft, rLeft,
                    rRight, rRight,
                    rRight, rRight,
                    rLeft, rLeft,
                ),
                Path.Direction.CW,
            )
            canvas.drawPath(path, barPaint)

            // 막대 안쪽 글자 — 이어진 주에서도 제목을 다시 보여 준다(무엇이 이어지는지 알 수 있게).
            val title = span.title.ifEmpty { "" }
            if (title.isNotEmpty()) {
                val available = (right - left) - 2 * TEXT_PAD_DP * density
                if (available > 0f) {
                    val drawn = TextUtils.ellipsize(title, textPaint, available, TextUtils.TruncateAt.END)
                    // 막대 글자는 언제나 흰색 — 배경 불투명도·테마와 무관하게 대비를 보장한다(v1.2.0).
                    textPaint.color = withAlpha(
                        BarStyle.PILL_TEXT,
                        if (span.done) 0.7f else 1f,
                    )
                    textPaint.isStrikeThruText = span.done
                    val fm = textPaint.fontMetrics
                    val baseline = (top + bottom) / 2f - (fm.ascent + fm.descent) / 2f
                    canvas.drawText(drawn, 0, drawn.length, (left + right) / 2f, baseline, textPaint)
                }
            }
        }
        return bitmap
    }

    /** 색의 RGB 는 그대로 두고 알파만 [factor] 배로 (원래 알파에 곱한다). */
    fun withAlpha(color: Int, factor: Float): Int {
        val original = (color ushr 24) and 0xFF
        val scaled = (original * factor.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
        return (color and 0x00FFFFFF) or (scaled shl 24)
    }
}
