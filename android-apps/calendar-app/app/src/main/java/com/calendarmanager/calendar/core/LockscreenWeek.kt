package com.calendarmanager.calendar.core

import kotlin.math.max
import kotlin.math.min

/** 이번 주 그리드의 한 칸에 들어가는 작은 알약(하루 일정). */
data class WeekPill(
    val eventId: String,
    val title: String,
    /** `HH:mm` — 종일 일정이면 빈 문자열. */
    val timeLabel: String,
    /** 분류 색을 흰 글자가 읽히는 밝기까지 내린 바탕색(ARGB). */
    val fill: Int,
    val done: Boolean,
    val kind: String,
)

/** 이번 주 그리드를 가로지르는 여러 날 일정 막대. [startCol]·[endCol] 은 0=일 … 6=토(포함). */
data class WeekBar(
    val eventId: String,
    val title: String,
    val startCol: Int,
    val endCol: Int,
    val lane: Int,
    val fill: Int,
    val done: Boolean,
    val kind: String,
)

/** 하루 칸 — 보여 줄 알약 [pills] 와 다 못 넣은 개수 [overflow] (`+N`). */
data class WeekColumn(
    val dateKey: String,
    val pills: List<WeekPill>,
    /** 이 칸에 걸린 하루 일정 전체 수(알약 + 넘침). */
    val total: Int,
) {
    val overflow: Int get() = (total - pills.size).coerceAtLeast(0)
}

/** 이번 주(일~토) 일정 그리드 — 카드 3. */
data class WeekLayout(
    /** 그 주의 일요일(`yyyy-MM-dd`). */
    val weekStart: String,
    /** 일~토 7칸의 날짜 키. */
    val days: List<String>,
    val bars: List<WeekBar>,
    /** 여러 날 막대가 쓰는 줄 수. */
    val lanes: Int,
    val columns: List<WeekColumn>,
) {
    val overflowTotal: Int get() = columns.sumOf { it.overflow }
}

/**
 * 잠금화면 카드 3 — 이번 주(일~토) 일정 그리드의 배치 계산(순수 Kotlin).
 *
 * 달력 앱의 일정 목록([Event])을 그대로 받아:
 * - 반복 일정은 `Series` 가 펼쳐 둔 회차를 쓰고, `exdates` 로 뺀 날짜의 회차는 **그리지 않는다**
 *   (머리 일정은 `exdates` 에 자기 날짜가 있어도 그대로 그린다 — v1.2.18 규칙과 같다).
 * - 2일 이상 걸친 일정 → 칸을 가로지르는 **막대**(줄 [lane] 을 겹치지 않게 배정).
 * - 하루 일정 → 그날 칸 안의 **알약**(시각이 있으면 `HH:mm` 한 줄 더).
 * - 칸마다 [maxPillsPerDay] 개까지만 알약을 넣고 남은 수는 `+N` 으로 센다.
 */
object LockscreenWeek {

    const val COLS = 7

    /** 그 날짜가 속한 주의 일요일. */
    fun weekStart(todayKey: String): String {
        val d = Dates.parseDateKey(todayKey) ?: return ""
        val back = d.dayOfWeek.value % 7 // 월=1 … 토=6, 일=0
        return Dates.dateKey(d.minusDays(back.toLong()))
    }

    fun days(weekStart: String): List<String> =
        (0 until COLS).map { Dates.addDays(weekStart, it) }

    /**
     * `exdates` 로 뺀 회차를 걸러 낸 목록 — 머리(`rrule`)의 `exdates` 에 그 회차 날짜가 있으면 뺀다.
     * 머리 자신의 날짜가 `exdates` 에 있어도 머리는 그대로 남긴다(v1.2.18 · 웹 v1.48 규칙).
     */
    fun visibleEvents(events: List<Event>): List<Event> {
        val excluded = HashMap<String, Set<String>>()
        for (e in events) {
            if (e.rrule.isNotEmpty() && e.exdates.isNotEmpty()) excluded[e.id] = e.exdates.toHashSet()
        }
        if (excluded.isEmpty()) return events
        return events.filterNot { e ->
            e.localSeries && e.recurring.isNotEmpty() && excluded[e.recurring]?.contains(e.date) == true
        }
    }

    /** 여러 날 일정의 막대 배치(줄 배정까지). [weekStart]~[weekEnd] 안에 걸친 것만. */
    fun bars(events: List<Event>, categories: List<EventCategory>, weekStart: String): Pair<List<WeekBar>, Int> {
        if (weekStart.isEmpty()) return emptyList<WeekBar>() to 0
        val weekEnd = Dates.addDays(weekStart, COLS - 1)
        val spanning = visibleEvents(events)
            .filter { it.isMultiDay && it.date <= weekEnd && it.endKey >= weekStart }
            .sortedWith(
                compareBy<Event> { it.date }
                    .thenByDescending { it.spanDays }
                    .thenBy { it.time.ifEmpty { "99:99" } }
                    .thenBy { it.title }
                    .thenBy { it.id },
            )
        val lanes = ArrayList<BooleanArray>()
        val out = ArrayList<WeekBar>(spanning.size)
        for (e in spanning) {
            val startCol = max(0, Dates.dayDiff(weekStart, e.date) ?: 0)
            val endCol = min(COLS - 1, Dates.dayDiff(weekStart, e.endKey) ?: (COLS - 1))
            if (startCol > endCol) continue
            var lane = 0
            while (true) {
                if (lane >= lanes.size) lanes.add(BooleanArray(COLS))
                var free = true
                for (c in startCol..endCol) if (lanes[lane][c]) { free = false; break }
                if (free) break
                lane++
            }
            for (c in startCol..endCol) lanes[lane][c] = true
            out.add(
                WeekBar(
                    eventId = e.id,
                    title = e.title,
                    startCol = startCol,
                    endCol = endCol,
                    lane = lane,
                    fill = fillOf(e.kind, categories),
                    done = e.done,
                    kind = e.kind.wire,
                ),
            )
        }
        return out to lanes.size
    }

    /** 이번 주 전체 배치. [maxPillsPerDay] 는 하루 칸에 넣을 알약 수(0 이면 모두 `+N`). */
    fun layout(
        events: List<Event>,
        categories: List<EventCategory>,
        todayKey: String,
        maxPillsPerDay: Int,
    ): WeekLayout {
        val start = weekStart(todayKey)
        val days = days(start)
        val (barList, laneCount) = bars(events, categories, start)
        val cap = maxPillsPerDay.coerceAtLeast(0)
        val visible = visibleEvents(events).filter { !it.isMultiDay && it.date in days }
        val columns = days.mapIndexed { col, key ->
            val items = visible.filter { it.date == key }.sortedWith(
                compareBy<Event> { it.time.ifEmpty { "00:00" } }
                    .thenByDescending { it.important }
                    .thenBy { it.createdAt }
                    .thenBy { it.id },
            )
            val pills = items.take(cap).map { e ->
                WeekPill(
                    eventId = e.id,
                    title = e.title,
                    timeLabel = if (e.isTimed) e.time else "",
                    fill = fillOf(e.kind, categories),
                    done = e.done,
                    kind = e.kind.wire,
                )
            }
            WeekColumn(dateKey = key, pills = pills, total = items.size)
        }
        return WeekLayout(
            weekStart = start,
            days = days,
            bars = barList,
            lanes = laneCount,
            columns = columns,
        )
    }

    /** 분류 색 → 막대/알약 바탕(흰 글자 대비 4.5:1 이상, [BarStyle.pillFill]). */
    fun fillOf(kind: EventKind, categories: List<EventCategory>): Int =
        BarStyle.pillFill(Categories.resolve(categories, kind.wire).color.argb(dark = true))
}
