package com.couplediary.ourtwo.widget

/** 칸에 들어가는 하루 일정 한 줄 — 색(분류)과 제목. */
data class ChipInfo(val title: String, val cat: String)

/**
 * 여러 날 일정의 **연속 막대** 한 조각(한 주 안에서 보이는 부분).
 * [startCol]~[endCol] 은 그 주 0~6 칸, [lane] 은 위에서 몇 번째 줄인지다.
 * [startsHere]/[endsHere] 로 양 끝을 둥글게 그릴지 정한다(주 경계에서 이어지는 막대는 각지게).
 */
data class SpanBar(
    val title: String,
    val cat: String,
    val startCol: Int,
    val endCol: Int,
    val lane: Int,
    val startsHere: Boolean,
    val endsHere: Boolean,
)

/** 달력 한 칸 — 웹앱 달력 칸과 같은 정보. */
data class DayPlan(
    val key: String,
    val dayOfMonth: Int,
    val inMonth: Boolean,
    val isToday: Boolean,
    val dow: Int,
    val pink: Int,
    val red: Int,
    val dday: WidgetDday?,
    val chips: List<ChipInfo>,
    val more: Int,
)

/** 한 주 — 칸 7개, 막대, 그 주가 쓰는 막대 줄 수, 하트가 있는지. */
data class WeekPlan(
    val days: List<DayPlan>,
    val spans: List<SpanBar>,
    val laneCount: Int,
    val hasHearts: Boolean,
)

/** 한 달 — 그릴 주 수와 주별 내용. */
data class MonthPlan(
    val year: Int,
    val month: Int,
    val weeks: List<WeekPlan>,
) {
    val label: String get() = WidgetDates.label(year, month)
    val weekCount: Int get() = weeks.size
}

/**
 * 위젯 달력에 무엇을 어디에 그릴지 정하는 순수 로직(화면·안드로이드 없이 테스트한다).
 *
 * 웹앱 달력과 같은 규칙을 지킨다.
 *  - 여러 날 일정(`end > date`)은 **연속 막대**로 이어 그리고, 한 주 안에서 겹치면 아래 줄로 내린다.
 *  - 하루 일정은 그날 칸의 **색 칩**으로, 시간이 있는 일정은 시간 순서로 놓는다.
 *  - D-day 가 있는 날은 🩷 이 최소 1개다(저장값이 0이어도).
 *  - 분류 필터(`전체` 또는 분류 키)에 맞는 일정만 그린다.
 */
object WidgetMonth {

    /** 겹치는 막대를 몇 줄까지 그릴지, 칸에 칩을 몇 개까지 넣을지 — 위젯 높이에 맞춰 [build] 에 넘긴다. */
    const val MAX_SPANS = 2
    const val MAX_CHIPS = 2

    fun build(
        snapshot: WidgetSnapshot?,
        year: Int,
        month: Int,
        today: String,
        filterCat: String = ALL,
        maxSpans: Int = MAX_SPANS,
        maxLines: Int = MAX_SPANS + MAX_CHIPS,
    ): MonthPlan {
        val grid = WidgetDates.grid(year, month)
        val events = snapshot?.events.orEmpty().filter { filterCat == ALL || it.cat == filterCat }
        val weeks = ArrayList<WeekPlan>(grid.size)
        for (row in grid) {
            val weekStart = row.first().key
            val weekEnd = row.last().key
            val spans = packSpans(events, row, weekStart, weekEnd, maxSpans.coerceAtLeast(0))
            val laneCount = spans.maxOfOrNull { it.lane + 1 } ?: 0
            // 그 주가 막대에 쓴 줄을 뺀 나머지에 하루 일정 칩을 넣는다(줄이 모자라면 칩을 줄이고 `+N`).
            val chipsHere = (maxLines - laneCount).coerceIn(0, MAX_CHIPS)
            val droppedHere = droppedSpans(events, row, weekStart, weekEnd, maxSpans.coerceAtLeast(0))
            val days = ArrayList<DayPlan>(7)
            var hasHearts = false
            for (cell in row) {
                val hearts = heartsOf(snapshot, cell.key)
                if (hearts.total > 0) hasHearts = true
                val dday = ddayFor(snapshot, cell.key)
                val singles = events
                    .filter { !it.isSpan && it.date == cell.key }
                    .sortedWith(compareBy({ it.time.ifEmpty { "00:00" } }, { it.title }))
                val slots = chipsHere
                val droppedSpansHere = droppedHere[cell.key] ?: 0
                // 칸에 다 못 넣으면 마지막 한 칸을 `+N` 으로 바꾼다 — 줄 수가 늘지 않게.
                val overflow = singles.size + droppedSpansHere > slots
                val take = if (overflow) (slots - 1).coerceAtLeast(0) else slots
                val shown = singles.take(take).map { ChipInfo(it.title, it.cat) }
                val more = singles.size - shown.size + droppedSpansHere
                days.add(
                    DayPlan(
                        key = cell.key,
                        dayOfMonth = cell.dayOfMonth,
                        inMonth = cell.inMonth,
                        isToday = cell.key == today,
                        dow = cell.dow,
                        pink = hearts.pink,
                        red = hearts.red,
                        dday = dday,
                        chips = shown,
                        more = more,
                    ),
                )
            }
            weeks.add(WeekPlan(days = days, spans = spans, laneCount = laneCount, hasHearts = hasHearts))
        }
        return MonthPlan(year = year, month = month, weeks = weeks)
    }

    const val ALL = "all"

    /** 그 날짜가 D-day 인가 — 매년 반복은 월·일이 같으면 그해도 D-day. */
    fun ddayFor(snapshot: WidgetSnapshot?, day: String): WidgetDday? =
        snapshot?.ddays?.firstOrNull { it.matches(day) }

    /**
     * 그 날짜에 보일 하트 수 — 저장값에 D-day 최소 1개 규칙을 얹는다.
     * (웹앱과 같이 저장값은 건드리지 않고 화면에만 1개를 더한다.)
     */
    fun heartsOf(snapshot: WidgetSnapshot?, day: String): WidgetHeart {
        val saved = snapshot?.hearts?.get(day) ?: WidgetHeart(0, 0)
        if (ddayFor(snapshot, day) != null && saved.pink < 1) {
            return WidgetHeart(pink = 1, red = saved.red)
        }
        return saved
    }

    /** 한 주 안에서 보이는 여러 날 일정 조각들을 줄(lane)에 배치한다. */
    private fun packSpans(
        events: List<WidgetEvent>,
        row: List<WidgetDates.GridDay>,
        weekStart: String,
        weekEnd: String,
        maxSpans: Int,
    ): List<SpanBar> {
        if (maxSpans <= 0) return emptyList()
        data class Pending(val event: WidgetEvent, val startCol: Int, val endCol: Int, val startsHere: Boolean, val endsHere: Boolean)

        val pending = ArrayList<Pending>()
        for (e in events) {
            if (!e.isSpan) continue
            if (e.end < weekStart || e.date > weekEnd) continue
            val startCol = row.indexOfFirst { it.key >= e.date }.let { if (it < 0) 0 else it }
            val endCol = row.indexOfLast { it.key <= e.end }.let { if (it < 0) 6 else it }
            if (endCol < startCol) continue
            pending.add(
                Pending(
                    event = e,
                    startCol = startCol,
                    endCol = endCol,
                    startsHere = e.date >= weekStart && row[startCol].key == e.date,
                    endsHere = e.end <= weekEnd && row[endCol].key == e.end,
                ),
            )
        }
        // 긴 막대를 위에, 같은 줄에서는 일찍 시작하는 것을 왼쪽에 둔다(웹앱과 같은 인상).
        pending.sortWith(compareBy({ it.startCol }, { -(it.endCol - it.startCol) }, { it.event.title }))

        val occupied = Array(maxSpans) { BooleanArray(7) }
        val out = ArrayList<SpanBar>()
        for (p in pending) {
            var lane = -1
            for (l in 0 until maxSpans) {
                var free = true
                for (c in p.startCol..p.endCol) if (occupied[l][c]) { free = false; break }
                if (free) { lane = l; break }
            }
            if (lane < 0) continue
            for (c in p.startCol..p.endCol) occupied[lane][c] = true
            out.add(
                SpanBar(
                    title = p.event.title,
                    cat = p.event.cat,
                    startCol = p.startCol,
                    endCol = p.endCol,
                    lane = lane,
                    startsHere = p.startsHere,
                    endsHere = p.endsHere,
                ),
            )
        }
        return out
    }

    /**
     * 줄이 모자라 그리지 못한 막대를 날짜별 `+N` 으로 센다.
     * 그 주에서 시작한 막대는 시작 칸에, 앞 주에서 넘어온 막대는 첫 칸에 센다.
     */
    private fun droppedSpans(
        events: List<WidgetEvent>,
        row: List<WidgetDates.GridDay>,
        weekStart: String,
        weekEnd: String,
        maxSpans: Int,
    ): Map<String, Int> {
        // 줄이 0이어도 "그날 여러 날 일정이 더 있다"는 사실은 +N 으로 남긴다.
        data class Pending(val event: WidgetEvent, val startCol: Int, val endCol: Int)
        val pending = ArrayList<Pending>()
        for (e in events) {
            if (!e.isSpan) continue
            if (e.end < weekStart || e.date > weekEnd) continue
            val startCol = row.indexOfFirst { it.key >= e.date }.let { if (it < 0) 0 else it }
            val endCol = row.indexOfLast { it.key <= e.end }.let { if (it < 0) 6 else it }
            if (endCol < startCol) continue
            pending.add(Pending(e, startCol, endCol))
        }
        pending.sortWith(compareBy({ it.startCol }, { -(it.endCol - it.startCol) }, { it.event.title }))
        val occupied = Array(maxSpans) { BooleanArray(7) }
        val dropped = LinkedHashMap<String, Int>()
        for (p in pending) {
            var lane = -1
            for (l in 0 until maxSpans) {
                var free = true
                for (c in p.startCol..p.endCol) if (occupied[l][c]) { free = false; break }
                if (free) { lane = l; break }
            }
            if (lane >= 0) {
                for (c in p.startCol..p.endCol) occupied[lane][c] = true
                continue
            }
            val key = if (p.event.date >= weekStart) p.event.date else row.first().key
            dropped[key] = (dropped[key] ?: 0) + 1
        }
        return dropped
    }

    /** 분류 필터 칩에 쓸 목록 — `전체` + 저장된 분류들. */
    fun filterTabs(snapshot: WidgetSnapshot?): List<WidgetCat> =
        listOf(WidgetCat(ALL, "전체", "", "#d97b90")) + (snapshot?.cats ?: WidgetSnapshot.DEFAULT_CATS)
}
