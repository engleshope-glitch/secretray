package com.calendarmanager.calendar.core

/**
 * 달력 한 달 배치 — 웹 v1.5/v1.12 의 `sCalendarLayout` 을 옮겼다.
 *
 * 주(week) 한 줄은 7칸이고, 일정은 칸을 가로지르는 **줄(레인)** 에 놓인다.
 * 어느 일정이 둥근 색 막대(Pill)가 되고 어느 일정이 `|` + 글자 줄이 되는지는 [BarStyle] 이 정하며(v1.2.0),
 * 여기서는 두 종류를 **같은 레인 위에** 겹치지 않게 배치한다(막대가 위, 시각 있는 하루 일정이 아래).
 * 한 주에 줄이 [maxLanes] 를 넘으면 그 날짜 칸에 `+N` 으로 센다.
 *
 * 화면(Compose)과 달력 위젯(RemoteViews)이 같은 계산을 함께 쓴다.
 */
object CalendarMonth {

    data class Bar(
        val event: Event,
        /** 주 안에서 시작 칸(0~6). */
        val c0: Int,
        /** 주 안에서 끝 칸(0~6). */
        val c1: Int,
        /** 줄 번호(0부터). */
        val lane: Int,
        /** 지난주에서 이어져 왔는가. */
        val contLeft: Boolean,
        /** 다음 주로 이어지는가. */
        val contRight: Boolean,
        /** 이 주의 칸이 모두 이 달이 아닌가. */
        val outside: Boolean,
    ) {
        val span: Int get() = c1 - c0 + 1
    }

    data class Week(
        val cells: List<Dates.CalendarCell>,
        val bars: List<Bar>,
        /** 칸별(0~6) 그날 걸친 일정 수(막대 포함). */
        val counts: List<Int>,
        /** 칸별로 줄이 모자라 `+N` 으로 밀린 일정 수. */
        val overflow: List<Int>,
        val lanes: Int,
    )

    fun weeks(
        list: List<Event>,
        monthKey: String,
        filter: EventFilter = EventFilter.ALL,
        maxLanes: Int = 3,
        anniversary: AnniversaryDisplay = AnniversaryDisplay.DEFAULT,
    ): List<Week> {
        val cells = Dates.calendarCells(monthKey)
        if (cells.isEmpty()) return emptyList()
        val lanesLimit = if (maxLanes > 0) maxLanes else 3
        val events = Events.filter(list, filter, anniversary)

        val out = ArrayList<Week>(6)
        var w = 0
        while (w + 6 < cells.size) {
            val weekCells = cells.subList(w, w + 7)
            val weekStart = weekCells.first().key
            val weekEnd = weekCells.last().key
            val items = ArrayList<Item>()
            val counts = IntArray(7)
            for (e in events) {
                if (e.date.isEmpty() || e.date > weekEnd || e.endKey < weekStart) continue
                var c0 = if (e.date <= weekStart) 0 else (Dates.dayDiff(weekStart, e.date) ?: continue)
                var c1 = if (e.endKey >= weekEnd) 6 else (Dates.dayDiff(weekStart, e.endKey) ?: continue)
                if (c0 < 0) c0 = 0
                if (c1 > 6) c1 = 6
                if (c1 < c0) continue
                for (d in c0..c1) counts[d]++
                items.add(
                    Item(
                        event = e,
                        c0 = c0,
                        c1 = c1,
                        contLeft = e.date < weekStart,
                        contRight = e.endKey > weekEnd,
                        span = e.spanDays,
                        allDay = !e.isTimed,
                        multi = e.isMultiDay,
                    ),
                )
            }
            items.sortWith(ITEM_ORDER)

            val lanes = ArrayList<BooleanArray>()
            val bars = ArrayList<Bar>()
            val overflow = IntArray(7)
            for (item in items) {
                var lane = -1
                for (l in 0 until lanesLimit) {
                    if (lanes.size <= l) lanes.add(BooleanArray(7))
                    var free = true
                    for (c in item.c0..item.c1) if (lanes[l][c]) {
                        free = false
                        break
                    }
                    if (free) {
                        lane = l
                        break
                    }
                }
                if (lane < 0) {
                    for (c in item.c0..item.c1) overflow[c]++
                    continue
                }
                for (c in item.c0..item.c1) lanes[lane][c] = true
                val outside = (item.c0..item.c1).all { weekCells[it].out }
                bars.add(
                    Bar(
                        event = item.event,
                        c0 = item.c0,
                        c1 = item.c1,
                        lane = lane,
                        contLeft = item.contLeft,
                        contRight = item.contRight,
                        outside = outside,
                    ),
                )
            }
            out.add(
                Week(
                    cells = weekCells,
                    bars = bars,
                    counts = counts.toList(),
                    overflow = overflow.toList(),
                    lanes = lanes.size.coerceAtLeast(1),
                ),
            )
            w += 7
        }
        return out
    }

    private data class Item(
        val event: Event,
        val c0: Int,
        val c1: Int,
        val contLeft: Boolean,
        val contRight: Boolean,
        val span: Int,
        val allDay: Boolean,
        val multi: Boolean,
    )

    /** 웹 `sCalendarItemOrder` — 막대([BarStyle.isPill])를 먼저, 그 안에서 긴 일정·종일 일정 먼저. */
    private val ITEM_ORDER: Comparator<Item> = Comparator { a, b ->
        // v1.2.0 — 둥근 색 막대(Pill)는 늘 `|` 줄보다 위 레인에 놓는다.
        // (날짜만 보고 섮으면 이틀짜리 막대가 하루짜리 `|` 줄 아래로 내려가 모양이 획이 된다.)
        val ap = a.multi || a.allDay
        val bp = b.multi || b.allDay
        if (ap != bp) return@Comparator if (ap) -1 else 1
        if (a.multi != b.multi) return@Comparator if (a.multi) -1 else 1
        if (a.multi && a.contLeft != b.contLeft) return@Comparator if (a.contLeft) -1 else 1
        if (a.event.date != b.event.date) return@Comparator a.event.date.compareTo(b.event.date)
        if (a.span != b.span) return@Comparator b.span.compareTo(a.span)
        if (a.allDay != b.allDay) return@Comparator if (a.allDay) -1 else 1
        val at = a.event.time.ifEmpty { "99:99" }
        val bt = b.event.time.ifEmpty { "99:99" }
        if (at != bt) return@Comparator at.compareTo(bt)
        if (a.event.kind.rank != b.event.kind.rank) {
            return@Comparator a.event.kind.rank.compareTo(b.event.kind.rank)
        }
        if (a.event.title != b.event.title) return@Comparator a.event.title.compareTo(b.event.title)
        a.event.id.compareTo(b.event.id)
    }

    /** 달력 위젯·미니 달력에 찍는 점 — 그 달에서 일정이 걸친 날짜. */
    fun datesWithEvents(
        list: List<Event>,
        monthKey: String,
        filter: EventFilter = EventFilter.ALL,
        anniversary: AnniversaryDisplay = AnniversaryDisplay.DEFAULT,
    ): Set<String> {
        val cells = Dates.calendarCells(monthKey)
        if (cells.isEmpty()) return emptySet()
        val from = cells.first().key
        val to = cells.last().key
        val out = HashSet<String>()
        for (e in Events.filter(list, filter, anniversary)) {
            if (e.date.isEmpty() || e.date > to || e.endKey < from) continue
            val start = if (e.date < from) from else e.date
            val end = if (e.endKey > to) to else e.endKey
            var d = start
            while (d <= end) {
                out.add(d)
                d = Dates.addDays(d, 1)
            }
        }
        return out
    }
}
