package com.picklechat.app.widget

import android.content.Context
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.picklechat.app.R
import com.picklechat.app.core.UsageBoard
import com.picklechat.app.core.UsageCell

/**
 * 📊 피클 사용량 위젯 — 간략(4×1). 한 줄에 이모지 + % 만.
 *
 * 작은 위젯이라 이름·시각은 넣지 않는다. 칸 색으로 누구 값인지 구분하고,
 * 70%·90% 를 넘으면 그 색이 주황·빨강으로 바뀐다. 누르면 앱이 열린다.
 */
class CompactUsageWidgetProvider : UsageWidgetBase() {

    override val layoutId: Int = R.layout.widget_usage_compact

    override fun fill(views: RemoteViews, context: Context, cells: List<UsageCell?>, footnote: String) {
        PCT_IDS.indices.forEach { i ->
            val pct = cells.getOrNull(i)?.pct
            val emoji = UsageBoard.SLOTS[i].emoji
            views.setTextViewText(PCT_IDS[i], "$emoji${UsageBoard.pctLabel(pct)}")
            views.setTextColor(PCT_IDS[i], ContextCompat.getColor(context, slotColorRes(i, pct)))
        }
        views.setOnClickPendingIntent(R.id.usage_refresh, refreshPending(context))
    }

    private companion object {
        val PCT_IDS = intArrayOf(
            R.id.compact_pct_1, R.id.compact_pct_2, R.id.compact_pct_3, R.id.compact_pct_4,
        )
    }
}
