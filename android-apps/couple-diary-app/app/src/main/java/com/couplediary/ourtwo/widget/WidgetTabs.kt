package com.couplediary.ourtwo.widget

/**
 * 위젯 위쪽의 분류 필터 칩 줄.
 *
 * `전체` + 커플 분류(사용자가 만든 분류 포함)를 놓고, 한 줄(6칸)을 넘으면
 * **아래 줄로 접는다**(최대 2줄 = 12칸). 줄마다 칸을 고르게 나누고,
 * 넘치는 분류는 마지막 칸을 `⋯` 로 두어 몇 개가 더 있는지만 알린다.
 * RemoteViews 는 가로 스크롤을 쓸 수 없어 접는 방식을 쓴다.
 */
object WidgetTabs {

    const val PER_ROW = 6
    const val MAX_SLOTS = PER_ROW * 2

    data class Tab(val key: String, val label: String, val selected: Boolean, val more: Boolean = false)

    data class Layout(val rows: List<List<Tab>>) {
        val rowCount: Int get() = rows.size
        fun flatten(): List<Tab> = rows.flatten()
    }

    fun labelOf(cat: WidgetCat, withEmoji: Boolean = true): String {
        if (cat.key == WidgetMonth.ALL) return "전체"
        val emoji = cat.emoji.trim()
        val label = cat.label.trim().ifEmpty { cat.key }
        // 이모지가 붙어 있으면 칩에서도 함께 보여 준다(앱의 분류 칩과 같은 느낌).
        return if (emoji.isEmpty() || !withEmoji) label else "$emoji $label"
    }

    fun layout(cats: List<WidgetCat>, selected: String, withEmoji: Boolean = true): Layout {
        val raw = if (cats.isEmpty()) WidgetMonth.filterTabs(null) else cats
        // `전체` 는 늘 맨 앞에 있다 — 부르는 쪽이 빼먹어도 붙여 준다.
        val list = if (raw.any { it.key == WidgetMonth.ALL }) {
            raw
        } else {
            listOf(WidgetCat(WidgetMonth.ALL, "전체", "", "#d97b90")) + raw
        }
        val picked = if (list.any { it.key == selected }) selected else WidgetMonth.ALL
        val entries = list.map { Tab(it.key, labelOf(it, withEmoji), it.key == picked) }
        if (entries.size <= PER_ROW) {
            // 한 줄 — 칸 수는 그대로 두고 오른쪽은 비운다.
            return Layout(listOf(entries))
        }
        val shown = entries.take(MAX_SLOTS)
        val clipped = entries.size > MAX_SLOTS
        val first = if (clipped) {
            // 두 줄로 고르게 나눈다(6+6).
            shown.take(PER_ROW)
        } else {
            shown.take((shown.size + 1) / 2)
        }
        val second = shown.drop(first.size).toMutableList()
        if (clipped) {
            if (second.isEmpty()) second.add(Tab("", "⋯", false, more = true))
            else second[second.size - 1] = Tab("", "⋯", false, more = true)
        }
        return Layout(listOf(first, second))
    }

    /** 분류가 두 줄로 접혔을 때 칸 높이를 줄이기 위해 쓰는 줄 수. */
    fun rowsOf(cats: List<WidgetCat>): Int = if (cats.size <= PER_ROW) 1 else 2
}
