package com.picklechat.app.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.content.ContextCompat
import com.picklechat.app.R
import com.picklechat.app.core.UsageBoard

/**
 * 위젯의 동그란 사용량 링을 그린다.
 *
 * RemoteViews 로는 둥근 진행 링(호)을 그릴 수 없어서, 코드로 작은 비트맵을 그려
 * `setImageViewBitmap` 으로 넘긴다. 가운데 % 글자는 레이아웃의 TextView 가 그린다.
 *
 * - 바탕은 항상 한 바퀴(옅은 색), 값이 있으면 12시 방향부터 시계 방향으로 채운다.
 * - 0% 는 채우지 않고, 값이 없으면(null) 옅은 바탕만 남기고 가운데는 `—` 가 된다.
 * - 비트맵은 128px 을 넘기지 않는다(위젯 하나에 네 장이 들어가므로 Binder 한도를 아낀다).
 */
object UsageRingPainter {

    /** 이 크기(px)를 넘기지 않는다. */
    const val MAX_PX = 128

    /** 그려서 넘긴다. 그리지 못하면 null(위젯은 바탕만 보여 준다). */
    fun bitmap(context: Context, pct: Int?, colorRes: Int, sizePx: Int): Bitmap? {
        val size = sizePx.coerceIn(24, MAX_PX)
        return try {
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            draw(bitmap, ContextCompat.getColor(context, R.color.widget_ring_bg), ContextCompat.getColor(context, colorRes), pct)
            bitmap
        } catch (t: Throwable) {
            null
        }
    }

    /** 비트맵에 링을 그린다(테스트·미리보기에서도 같은 규칙을 쓴다). */
    fun draw(bitmap: Bitmap, ringBg: Int, ringColor: Int, pct: Int?) {
        val canvas = Canvas(bitmap)
        val size = minOf(bitmap.width, bitmap.height).toFloat()
        val stroke = (size * 0.10f).coerceAtLeast(2f)
        val inset = stroke / 2f
        val rect = RectF(inset, inset, size - inset, size - inset)

        val base = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.ROUND
            color = ringBg
        }
        canvas.drawArc(rect, 0f, 360f, false, base)

        val value = pct?.let { UsageBoard.clampPct(it) } ?: 0
        if (value > 0) {
            val arc = Paint(base).apply { color = ringColor }
            canvas.drawArc(rect, -90f, UsageBoard.sweepDegrees(value), false, arc)
        }
    }

    /** 화면 밀도에 맞춘 링 크기(px). 위젯 레이아웃의 자리(dp)에 맞춘다. */
    fun sizePx(context: Context, dp: Float = 52f): Int {
        val px = (dp * context.resources.displayMetrics.density).toInt()
        return px.coerceIn(24, MAX_PX)
    }
}
