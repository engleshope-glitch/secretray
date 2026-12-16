package com.picklechat.app.widget

import android.content.Context
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.picklechat.app.R
import com.picklechat.app.core.UsageBoard
import com.picklechat.app.core.UsageCell

/**
 * 📊 피클 사용량 위젯 — 기본(4×2). 동그란 링 네 개 + % + 이름 + 마지막 기록 시각.
 *
 * 링은 [UsageRingPainter] 가 비트맵으로 그린다(RemoteViews 로는 호를 직접 그릴 수 없다).
 */
class UsageWidgetProvider : UsageWidgetBase() {

    override val layoutId: Int = R.layout.widget_usage

    override fun fill(views: RemoteViews, context: Context, cells: List<UsageCell?>, footnote: String) {
        val now = System.currentTimeMillis()
        val size = UsageRingPainter.sizePx(context, 48f)
        RING_IDS.indices.forEach { i ->
            val cell = cells.getOrNull(i)
            val pct = cell?.pct
            UsageRingPainter.bitmap(context, pct, slotColorRes(i, pct), size)?.let { ring ->
                views.setImageViewBitmap(RING_IDS[i], ring)
            }
            views.setTextViewText(PCT_IDS[i], UsageBoard.pctLabel(pct))
            views.setTextColor(
                PCT_IDS[i],
                ContextCompat.getColor(context, alertColorRes(pct) ?: R.color.widget_ink),
            )
            views.setTextViewText(SUB_IDS[i], subText(context, cell, now))
        }
        views.setTextViewText(R.id.usage_footnote, footnote)
        views.setOnClickPendingIntent(R.id.usage_refresh, refreshPending(context))
    }

    private companion object {
        val RING_IDS = intArrayOf(
            R.id.usage_ring_1, R.id.usage_ring_2, R.id.usage_ring_3, R.id.usage_ring_4,
        )
        val PCT_IDS = intArrayOf(
            R.id.usage_pct_1, R.id.usage_pct_2, R.id.usage_pct_3, R.id.usage_pct_4,
        )
        val SUB_IDS = intArrayOf(
            R.id.usage_sub_1, R.id.usage_sub_2, R.id.usage_sub_3, R.id.usage_sub_4,
        )
    }
}
