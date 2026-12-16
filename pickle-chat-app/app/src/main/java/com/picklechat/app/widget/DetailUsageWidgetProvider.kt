package com.picklechat.app.widget

import android.content.Context
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.picklechat.app.R
import com.picklechat.app.core.UsageBoard
import com.picklechat.app.core.UsageCell

/**
 * 📊 피클 사용량 위젯 — 자세히(4×3). 작은 링 + 이름 + % + 마지막 기록 시각을 줄마다 보여 준다.
 *
 * 기본(4×2)보다 높이가 커서 "언제 적은 값인지" 까지 한눈에 볼 수 있다.
 */
class DetailUsageWidgetProvider : UsageWidgetBase() {

    override val layoutId: Int = R.layout.widget_usage_detail

    override fun fill(views: RemoteViews, context: Context, cells: List<UsageCell?>, footnote: String) {
        val now = System.currentTimeMillis()
        val size = UsageRingPainter.sizePx(context, 36f)    /* 줄 높이에 맞춘 작은 링 */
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
            R.id.detail_ring_1, R.id.detail_ring_2, R.id.detail_ring_3, R.id.detail_ring_4,
        )
        val PCT_IDS = intArrayOf(
            R.id.detail_pct_1, R.id.detail_pct_2, R.id.detail_pct_3, R.id.detail_pct_4,
        )
        val SUB_IDS = intArrayOf(
            R.id.detail_sub_1, R.id.detail_sub_2, R.id.detail_sub_3, R.id.detail_sub_4,
        )
    }
}
