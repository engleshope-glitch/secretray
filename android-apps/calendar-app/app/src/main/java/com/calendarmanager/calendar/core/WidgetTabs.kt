package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue

/**
 * 홈 화면 위젯이 지금 보여 주는 범위(전체 / 한 분류)를 **위젯마다 따로** 기억한다.
 *
 * 홈 화면에 오늘 일정 위젯을 두 개 놓고 하나는 `업무`, 하나는 `개인` 으로 둘 수 있게 하기 위해서다.
 * 저장은 JSON 한 줄(`{"12":"work"}`)로 하고, 키는 `AppWidgetManager` 가 주는 위젯 id 다.
 * `전체` 는 빈 문자열이라 키를 아예 두지 않는다.
 *
 * 안드로이드 클래스에 기대지 않는 순수 로직이라 단위 테스트로 저장·전환·정리를 그대로 확인한다.
 * 저장된 분류가 나중에 **지워졌으면** 그 위젯은 `전체` 로 돌아간다(빈 화면이 되지 않게).
 */
object WidgetTabs {

    /** 기기 저장(SharedPreferences) 키. */
    const val KEY = "widget_tabs.v1"

    data class State(val byWidget: Map<Int, EventFilter> = emptyMap()) {

        /** [appWidgetId] 위젯이 보여 줄 범위 — 없거나 지워진 분류면 `전체`. */
        fun filterFor(appWidgetId: Int, categories: List<EventCategory>): EventFilter {
            val stored = byWidget[appWidgetId] ?: return EventFilter.ALL
            if (stored.isAll) return EventFilter.ALL
            return if (Categories.find(categories, stored.id) == null) EventFilter.ALL else stored
        }

        /** 그 위젯에 범위를 기억시킨 새 상태. 같은 값이면 같은 상태(불필요한 저장 없음). */
        fun withTab(appWidgetId: Int, filter: EventFilter): State {
            if (byWidget[appWidgetId] == filter && !filter.isAll) return this
            return if (filter.isAll) State(byWidget - appWidgetId) else State(byWidget + (appWidgetId to filter))
        }

        /** 위젯을 홈 화면에서 지웠을 때 그 위젯의 기억을 지운다. */
        fun without(appWidgetId: Int): State {
            if (!byWidget.containsKey(appWidgetId)) return this
            return State(byWidget - appWidgetId)
        }

        fun without(appWidgetIds: IntArray): State =
            appWidgetIds.fold(this) { acc, id -> acc.without(id) }

        val size: Int get() = byWidget.size
    }

    /** 위젯 탭에 놓을 순서 — `전체` 다음에 분류 목록 순서대로. */
    fun tabs(categories: List<EventCategory>): List<EventFilter> = EventFilter.tabs(categories)

    /**
     * RemoteViews 에 그릴 탭 — 레이아웃의 고정 칸 수([slots])에 맞춰 자른다.
     *
     * 칸이 모자라면 마지막 칸을 `⋯`(앱에서 나머지 분류를 고름)로 남기고 앞의 탭만 보여 준다.
     * @return 보여 줄 탭 목록과, `⋯` 칸을 써야 하는지.
     */
    fun fit(tabs: List<EventFilter>, slots: Int): Pair<List<EventFilter>, Boolean> {
        if (slots <= 0) return emptyList<EventFilter>() to false
        if (tabs.size <= slots) return tabs to false
        return tabs.take(slots - 1) to true
    }

    /** 한 줄에 놓는 탭 칸 수 — 월간 위젯 레이아웃(row 당 FrameLayout 5개). */
    const val TABS_PER_ROW = 5

    /** 월간 위젯이 그릴 수 있는 탭 줄 수 — 아래로 늘리면 칸 높이가 그만큼 줄어든다. */
    const val MAX_TAB_ROWS = 3

    /**
     * 탭을 **줄바꿈해** 여러 줄로 나눈 결과 — v1.2.6.
     *
     * 홈 화면 위젯은 가로 스크롤을 쓸 수 없어(RemoteViews), 분류가 한 줄을 넘으면 아래 줄로 접는다.
     * 줄마다 개수를 **고르게** 나눈다(6개면 5+1 이 아니라 3+3) — 마지막 줄에 한 칸만 남아
     * 어색하게 늘어나는 것을 막는다.
     *
     * 칸 수([perRow] × [maxRows])를 넘는 탭이 있으면 마지막 줄 끝을 `⋯`(앱에서 나머지 선택)로 쓴다.
     */
    data class TabRows(
        /** 줄마다 놓을 탭 — 앞 줄부터. */
        val rows: List<List<EventFilter>>,
        /** 마지막 줄 끝에 `⋯` 칸을 써야 하는가. */
        val overflow: Boolean,
    ) {
        val rowCount: Int get() = rows.size.coerceAtLeast(1)

        /** [row] 줄에서 [col] 번째 칸의 탭 — 비어 있으면 null. */
        fun tabAt(row: Int, col: Int): EventFilter? = rows.getOrNull(row)?.getOrNull(col)

        /** [row] 줄이 `⋯` 칸을 쓰는가(마지막 줄의 탭 다음 칸). */
        fun showsMore(row: Int, col: Int): Boolean =
            overflow && row == rows.lastIndex && col == (rows.getOrNull(row)?.size ?: 0)
    }

    /**
     * 탭을 [perRow] 칸짜리 줄들로 나눈다([TabRows]).
     *
     * @param perRow 한 줄의 칸 수.
     * @param maxRows 그릴 수 있는 최대 줄 수 — 넘으면 마지막 칸을 `⋯` 로 남긴다.
     */
    fun layout(
        tabs: List<EventFilter>,
        perRow: Int = TABS_PER_ROW,
        maxRows: Int = MAX_TAB_ROWS,
    ): TabRows {
        if (tabs.isEmpty() || perRow <= 0 || maxRows <= 0) return TabRows(emptyList(), false)
        val capacity = perRow * maxRows
        val overflow = tabs.size > capacity
        val shown = if (overflow) tabs.take(capacity - 1) else tabs
        val rowCount = if (overflow) maxRows else (shown.size + perRow - 1) / perRow
        val base = shown.size / rowCount
        val extra = shown.size % rowCount
        val rows = ArrayList<List<EventFilter>>(rowCount)
        var start = 0
        for (r in 0 until rowCount) {
            val count = base + if (r < extra) 1 else 0
            rows.add(shown.subList(start, start + count))
            start += count
        }
        return TabRows(rows, overflow)
    }

    /** 저장된 문자열 → 상태. 읽을 수 없으면 빈 상태(모든 위젯 `전체`). */
    fun decode(raw: String?): State {
        val obj = Json.parseObjectOrNull(raw) ?: return State()
        val map = LinkedHashMap<Int, EventFilter>()
        for ((key, value) in obj.entries) {
            val id = key.trim().toIntOrNull() ?: continue
            val wire = (value as? JsonValue.Str)?.value ?: continue
            val filter = EventFilter.of(wire)
            if (!filter.isAll) map[id] = filter
        }
        return State(map)
    }

    /** 상태 → 저장 문자열. 비어 있으면 `{}`. */
    fun encode(state: State): String {
        val obj = JsonValue.Obj()
        for ((id, filter) in state.byWidget.toSortedMap()) {
            if (filter.isAll) continue
            obj.put(id.toString(), JsonValue.Str(filter.wire))
        }
        return Json.encode(obj)
    }
}
