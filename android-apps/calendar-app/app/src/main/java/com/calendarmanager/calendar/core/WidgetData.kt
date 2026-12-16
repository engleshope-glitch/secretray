package com.calendarmanager.calendar.core

import kotlin.math.roundToInt

/**
 * 홈 화면 위젯 두 종이 그릴 값.
 *
 * 안드로이드 클래스에 기대지 않는 순수 함수라 단위 테스트로 그대로 검증한다.
 * (위젯 리시버는 이 결과를 RemoteViews 로 그리기만 한다.)
 */
object WidgetData {

    data class TodayRow(
        val id: String,
        val title: String,
        val kind: EventKind,
        /** `오늘` 또는 `12.03 (목)` */
        val whenLabel: String,
        /** `오후 2:30` (종일이면 "") */
        val timeLabel: String,
        val isToday: Boolean,
        val multiDay: Boolean,
        /** 완료한 일정인가 — 제목 취소선 + 흐린 색(v1.1.8). */
        val done: Boolean = false,
    )

    data class TodaySnapshot(
        /** 오늘 + 다가오는 일정(최대 [rows] 개). */
        val rows: List<TodayRow>,
        val todayCount: Int,
        /** 오늘 포함 앞으로의 일정 전체 수. */
        val total: Int,
    ) {
        val overflow: Int get() = (total - rows.size).coerceAtLeast(0)
        val isEmpty: Boolean get() = total == 0

        /** 위젯 제목 옆에 붙는 요약 (`오늘 2 · 앞으로 5`). */
        val summary: String
            get() = when {
                total == 0 -> ""
                todayCount > 0 && total > todayCount -> "오늘 $todayCount · 앞으로 ${total - todayCount}"
                todayCount > 0 -> "오늘 $todayCount"
                else -> "앞으로 $total"
            }
    }

    /**
     * ① 오늘/다가오는 일정 위젯.
     *
     * 오늘 걸쳐 있는 일정(여러 날 일정 포함)을 먼저, 그다음 다가오는 일정을 날짜·시간 순으로.
     * 지난 일정은 넣지 않는다.
     */
    fun today(
        list: List<Event>,
        todayKey: String = Dates.todayKey(),
        maxRows: Int = 5,
        filter: EventFilter = EventFilter.ALL,
        anniversary: AnniversaryDisplay = AnniversaryDisplay.DEFAULT,
    ): TodaySnapshot {
        val visible = Events.filter(list, filter, anniversary)
        val today = Events.sort(visible.filter { it.covers(todayKey) })
        val upcoming = Events.sort(visible.filter { it.date > todayKey })
        val all = today + upcoming

        val rows = all.take(maxRows.coerceAtLeast(0)).map { e ->
            val isToday = e.covers(todayKey)
            TodayRow(
                id = e.id,
                title = e.title,
                kind = e.kind,
                whenLabel = if (isToday) "오늘" else Dates.formatShortDay(e.date),
                timeLabel = Dates.formatTime(e.time),
                isToday = isToday,
                multiDay = e.isMultiDay,
                done = e.done,
            )
        }
        return TodaySnapshot(rows = rows, todayCount = today.size, total = all.size)
    }

    /**
     * ② 월간 달력 위젯의 날짜 칸 내용 — 칩과 `+N`.
     *
     * (v1.1.0 의 달력 아래 3줄 제목 목록은 v1.1.1 에서 칸 안의 칩으로 옮겼다.)
     * 날짜 칸 안에 들어가는 일정 제목 칩 한 개.
     */
    data class MonthChip(
        val id: String,
        val title: String,
        val kind: EventKind,
        /** 이 날이 여러 날 일정의 첫날이 아닌가(이어지는 날). */
        val continued: Boolean,
        /** 이 칩이 칸에서 쓸 수 있는 줄 수(1~2). 일정이 적고 칸에 여유가 있으면 2줄로 제목을 다 보여 준다. */
        val maxLines: Int = 1,
        /** 완료한 일정인가 — 제목 취소선 + 흐린 색(v1.1.8). */
        val done: Boolean = false,
    )

    data class MonthCell(
        val key: String,
        val day: Int,
        val inMonth: Boolean,
        val isToday: Boolean,
        val hasEvents: Boolean,
        val sun: Boolean,
        val sat: Boolean,
        /** 그날 걸친 일정 수(칩·`+N` 계산에 쓴다). */
        val count: Int,
        /** 칸에 그릴 칩(시각·중요도 순). 칸 높이에 맞춘 개수만큼. */
        val chips: List<MonthChip> = emptyList(),
        /** 칩으로 다 못 보여 준 일정 수 — `+N` 배지. */
        val overflow: Int = 0,
        /** 공휴일 이름(표시를 끄면 빈 문자열). 위젯은 짧은 이름으로 그린다. */
        val holiday: String = "",
        /** 24절기 이름(표시를 끄면 빈 문자열). */
        val term: String = "",
        /** 그 주의 이 달 기준 주차(1~5). 그 주의 목요일이 다른 달이면 0. 달 첫 칸에만 채운다. */
        val weekOfMonth: Int = 0,
    ) {
        /** 이 칸에 그릴 칩 줄 수(칩 줄 + `+N`). */
        val chipLines: Int get() = chips.sumOf { it.maxLines } + if (overflow > 0) 1 else 0

        /** 날짜 숫자 옆에 붙일 짧은 글자 — 공휴일이 있으면 공휴일, 아니면 절기. */
        val note: String get() = if (holiday.isNotEmpty()) KoreanHolidays.shortName(holiday) else term
    }

    /**
     * 한 주에서 **막대(Pill)** 가 그리는 가로 막대 — v1.1.9, 규칙 통일 v1.2.0.
     *
     * 앱 본체 달력([CalendarMonth])과 같은 계산(레인 배치·주 경계 분할)을 쓰되, 위젯은 이 값을
     * 주별 비트맵 오버레이로 그린다. 어느 일정이 막대가 되는지는 [BarStyle.isPill] 이 정한다 —
     * **여러 날 일정 + 시각 없는 하루 일정**이 막대이고, 시각이 있는 하루 일정만 칸 안의 `|` 칩으로 남는다.
     */
    data class MonthSpan(
        val id: String,
        val title: String,
        val kind: EventKind,
        /** 이 주 안에서 시작 칸(0=일요일 ~ 6=토요일). */
        val startCol: Int,
        /** 이 주 안에서 끝 칸. */
        val endCol: Int,
        /** 줄 번호(0부터) — 같은 주에서 겹치지 않게 배정한다. */
        val lane: Int,
        /** 지난주에서 이어져 왔다(주 경계 분할). */
        val continuesBefore: Boolean,
        /** 다음 주로 이어진다. */
        val continuesAfter: Boolean,
        /** 이 주의 칸이 모두 이 달이 아니다 — 흐리게 그린다. */
        val outside: Boolean = false,
        /** 완료한 일정인가 — 취소선 + 흐린 색(v1.1.8 규칙 그대로). */
        val done: Boolean = false,
    ) {
        /** 이 주에서 막대가 차지하는 칸 수(1~7). */
        val span: Int get() = endCol - startCol + 1
    }

    /** 한 주의 막대와 그 주가 막대에 내준 줄 수. */
    data class WeekSpans(
        val spans: List<MonthSpan> = emptyList(),
        /** 이 주에서 막대가 쓰는 줄 수(0이면 예전처럼 칸 칩만). 칸 칩은 이만큼 아래로 밀린다. */
        val lanes: Int = 0,
    )

    data class MonthSnapshot(
        val monthKey: String,
        val label: String,
        /** 6주 × 7칸(일요일 시작). */
        val weeks: List<List<MonthCell>>,
        /** 이 달에 걸친 일정 수(겹쳐서 여러 날이면 하루로 센다). */
        val eventDays: Int,
        /** 주별 여러 날 막대([weeks] 와 같은 순서·같은 6주). */
        val weekSpans: List<WeekSpans> = emptyList(),
    ) {
        /** 그 주의 막대(없으면 빈 목록). */
        fun spansOfWeek(index: Int): List<MonthSpan> = weekSpans.getOrNull(index)?.spans.orEmpty()

        /** 그 주가 막대에 내준 줄 수. */
        fun lanesOfWeek(index: Int): Int = weekSpans.getOrNull(index)?.lanes ?: 0
    }

    /**
     * ② 월간 달력 위젯.
     *
     * 날짜 숫자 아래에 그날 걸친 일정을 앱 본체 달력과 같은 규칙으로 넣는다(구글·삼성 캘린더 월간 위젯 방식).
     * - **막대(Pill)**: 여러 날 일정과 시간 없는 하루 일정 — `spans`([MonthSpan])로 나가고 주별 비트맵이 그린다.
     * - **칸 칩**: 시간이 정해진 하루 일정만 — 제목이 길면 말줄임.
     * - 막대 줄을 낼 자리가 없는 낮은 위젯에서는 막대 대상도 날마다 칩으로 펼친다(일정을 잃지 않는 폴백).
     * 칸에 다 못 넣은 일정은 `+N` 으로 센다.
     *
     * @param chipLines 그날 쓸 수 있는 칩 **줄 수**(위젯 높이에 맞춰 [MonthMetrics.chipLinesForHeight] 가 고른다).
     *   칸에 여유가 있고 일정이 1~2개면 칩 하나에 2줄까지 주어 제목을 온전히 보여 주고,
     *   일정이 많으면 1줄로 줄이고 마지막 한 줄을 `+N` 에 내준다.
     */
    fun month(
        list: List<Event>,
        monthKey: String,
        todayKey: String = Dates.todayKey(),
        filter: EventFilter = EventFilter.ALL,
        chipLines: Int = MonthMetrics.MAX_CHIP_LINES,
        anniversary: AnniversaryDisplay = AnniversaryDisplay.DEFAULT,
        showHolidays: Boolean = false,
        showSolarTerms: Boolean = false,
        showWeekNumbers: Boolean = false,
    ): MonthSnapshot {
        val cells = Dates.calendarCells(monthKey)
        if (cells.isEmpty()) {
            return MonthSnapshot(monthKey = monthKey, label = Dates.monthLabel(monthKey), weeks = emptyList(), eventDays = 0)
        }
        val capacity = chipLines.coerceIn(0, MonthMetrics.MAX_CHIP_LINES)
        val visible = Events.filter(list, filter, anniversary)
        // 막대(여러 날 + 시각 없는 하루)가 쓸 줄 수 — 칸 칩 한 줄은 늘 남겨 둔다(v1.1.9).
        val laneLimit = MonthMetrics.spanLanesFor(capacity)
        // 어떤 일정이 막대가 되는지는 앱 본체 달력과 같은 규칙([BarStyle.isPill])을 쓴다(v1.2.0).
        val pills = if (laneLimit > 0) visible.filter { it.date.isNotEmpty() && BarStyle.isPill(it) } else emptyList()
        // 레인 배치·주 경계 분할은 앱 본체 달력과 같은 계산을 그대로 쓴다.
        val boards = if (pills.isEmpty()) {
            emptyList()
        } else {
            CalendarMonth.weeks(
                pills,
                monthKey,
                EventFilter.ALL,
                laneLimit,
                AnniversaryDisplay.ALL_AND_ANNIVERSARY,
            )
        }
        val holidays = if (showHolidays) KoreanHolidays.forCalendarMonth(monthKey) else emptyMap()
        val terms = if (showSolarTerms) SolarTerms.forCalendarMonth(monthKey) else emptyMap()
        val weekNumbers = if (showWeekNumbers) WeekNumbers.forMonth(monthKey) else emptyList()
        val counts = HashMap<String, Int>()
        val perDay = HashMap<String, MutableList<Event>>()
        val from = cells.first().key
        val to = cells.last().key
        for (e in visible) {
            if (e.date.isEmpty()) continue
            var d = e.date
            val end = e.endKey
            // 아주 긴 일정이 무한 반복되지 않게 이 달 범위로 자른다
            if (d < from) d = from
            var guard = 0
            while (d <= end && d <= to && guard < 400) {
                counts[d] = (counts[d] ?: 0) + 1
                // 막대(여러 날 + 시각 없는 하루)는 막대로 그리므로 칸 칩 목록에는 넣지 않는다.
                // (막대 줄 자리가 없는 낮은 위젯[laneLimit = 0]에서는 예전처럼 날마다 칩으로 펼친다.)
                if (laneLimit == 0 || !BarStyle.isPill(e)) perDay.getOrPut(d) { ArrayList(2) }.add(e)
                d = Dates.addDays(d, 1)
                guard++
            }
        }
        val weeks = ArrayList<List<MonthCell>>(6)
        val weekSpans = ArrayList<WeekSpans>(6)
        for (w in 0 until 6) {
            val board = boards.getOrNull(w)
            val spans = board?.bars.orEmpty().map { bar ->
                MonthSpan(
                    id = bar.event.id,
                    title = bar.event.title.replace('\n', ' '),
                    kind = bar.event.kind,
                    startCol = bar.c0,
                    endCol = bar.c1,
                    lane = bar.lane,
                    continuesBefore = bar.contLeft,
                    continuesAfter = bar.contRight,
                    outside = bar.outside,
                    done = bar.event.done,
                )
            }
            val lanes = spans.maxOfOrNull { it.lane + 1 } ?: 0
            val spanOverflow = board?.overflow.orEmpty()
            // 막대에 내준 줄만큼 그 주의 칸 칩 줄을 줄인다(최소 한 줄은 남긴다).
            val weekCapacity = (capacity - lanes).coerceAtLeast(1)
            val week = ArrayList<MonthCell>(7)
            for (d in 0 until 7) {
                val cell = cells[w * 7 + d]
                val count = counts[cell.key] ?: 0
                val chips = chipsFor(
                    perDay[cell.key].orEmpty(),
                    weekCapacity,
                    cell.key,
                    spanOverflow.getOrElse(d) { 0 },
                )
                week.add(
                    MonthCell(
                        key = cell.key,
                        day = cell.day,
                        inMonth = !cell.out,
                        isToday = cell.key == todayKey,
                        hasEvents = count > 0,
                        sun = cell.sun,
                        sat = cell.sat,
                        count = count,
                        chips = chips.first,
                        overflow = chips.second,
                        holiday = holidays[cell.key].orEmpty(),
                        term = terms[cell.key].orEmpty(),
                        weekOfMonth = if (d == 0) weekNumbers.getOrElse(w) { 0 } else 0,
                    ),
                )
            }
            weeks.add(week)
            weekSpans.add(WeekSpans(spans = spans, lanes = lanes))
        }
        val eventDays = counts.keys.count { key -> key.startsWith(monthKey) }
        return MonthSnapshot(
            monthKey = monthKey,
            label = Dates.monthLabel(monthKey),
            weeks = weeks,
            eventDays = eventDays,
            weekSpans = weekSpans,
        )
    }

    /**
     * 그날 칩 목록과 `+N` 값.
     * 정렬은 목록·달력과 같은 순서(날짜 → 시각 → 중요 → 적은 시각 → id)를 쓴다.
     *
     * @param capacity 그날 쓸 수 있는 줄 수. 일정이 1~2개뿐이고 줄이 넉넉하면(칩마다 2줄)
     *   제목을 두 줄로 감아 보여 주고, 아니면 1줄 + `+N` 으로 줄인다.
     * @param hidden 그날 걸쳐 있지만 막대 줄이 모자라 보여 주지 못한 여러 날 일정 수(v1.1.9).
     *   칩과 같은 `+N` 배지에 합쳐 센다.
     */
    private fun chipsFor(
        events: List<Event>,
        capacity: Int,
        dayKey: String,
        hidden: Int = 0,
    ): Pair<List<MonthChip>, Int> {
        val sorted = Events.sort(events)
        if (sorted.isEmpty()) return emptyList<MonthChip>() to hidden
        if (capacity <= 0) return emptyList<MonthChip>() to (sorted.size + hidden)

        // 막대에 밀린 일정이 있으면 `+N` 이 쓸 한 줄을 먼저 비워 둔다.
        val reserve = if (hidden > 0) 1 else 0
        val lines = (capacity - reserve).coerceAtLeast(0)
        if (lines <= 0) return emptyList<MonthChip>() to (sorted.size + hidden)

        // 일정이 적고 칸에 여유가 있으면 칩을 2줄까지 감아 긴 제목도 잘리지 않게 한다.
        // (줄이 모자라면 앞 칩부터 2줄을 주고, 뒤 칩은 1줄을 남겨 둔다 — `+N` 으로 밀어내지 않는다.)
        if (sorted.size <= TWO_LINE_CHIP_LIMIT && lines >= sorted.size + 1) {
            var remaining = lines
            val chips = sorted.mapIndexed { index, e ->
                val rest = sorted.size - index - 1
                val lines = (remaining - rest).coerceIn(1, MonthMetrics.MAX_LINES_PER_CHIP)
                remaining -= lines
                MonthChip(
                    id = e.id,
                    title = e.title.replace('\n', ' '),
                    kind = e.kind,
                    continued = e.date < dayKey,
                    maxLines = lines,
                    done = e.done,
                )
            }
            return chips to hidden
        }

        val singleLineCapacity = lines.coerceAtMost(MonthMetrics.MAX_CHIPS_PER_DAY)
        // 한 줄뿐이면 제목 하나에 남은 개수를 붙여 보여 준다(제목 없이 `+N` 만 남기지 않는다).
        if (singleLineCapacity == 1) {
            val first = sorted.first()
            val rest = sorted.size - 1 + hidden
            val chip = MonthChip(
                id = first.id,
                title = if (rest > 0) "${first.title.replace('\n', ' ')} +$rest" else first.title.replace('\n', ' '),
                kind = first.kind,
                continued = first.date < dayKey,
                done = first.done,
            )
            return listOf(chip) to 0
        }
        // 넘칠 때는 마지막 한 줄을 `+N` 에 내준다(칸 높이를 넘지 않게).
        val shown = if (sorted.size > singleLineCapacity) (singleLineCapacity - 1).coerceAtLeast(0) else sorted.size
        val chips = sorted.take(shown).map { e ->
            MonthChip(
                id = e.id,
                title = e.title.replace('\n', ' '),
                kind = e.kind,
                continued = e.date < dayKey,
                done = e.done,
            )
        }
        return chips to (sorted.size - chips.size + hidden)
    }

    /** 칩을 두 줄로 감아 줄 수 있는 최대 일정 수(이보다 많으면 한 줄 + `+N`). */
    private const val TWO_LINE_CHIP_LIMIT = 2
}

/**
 * 월간 위젯 날짜 칸 하나에 **항상** 내보내는 칸 목록 — v1.1.8 버그 수정의 핵심.
 *
 * 안드로이드 런처는 같은 레이아웃의 `RemoteViews` 를 **기존 뷰 위에 다시 적용**한다.
 * 그래서 새 `RemoteViews` 에 숨김 액션이 없으면 지난번에 그려진 칩이 그대로 남는다.
 * (v1.1.7 까지는 보여 줄 칩이 있는 슬롯만 `VISIBLE` 로 만들고, 없어진 칩을 `GONE` 으로
 * 돌려놓지 않아 — 분류 탭을 바꿔도 달력 내용이 그대로였다.)
 *
 * 여기서는 칸마다 **항상 같은 개수**([COUNT] = 칩 [MonthMetrics.MAX_CHIPS_PER_DAY]칸 + `+N` 한 칸)의
 * 목록을 만들어, 위젯이 매번 모든 슬롯의 `VISIBLE`/`GONE` 을 명시하도록 한다.
 * 순수 함수라 단위 테스트로 "빈 칸은 반드시 숨김이 나온다"를 고정한다.
 */
object MonthChipSlots {

    /** 칸 하나에 내보내는 슬롯 수 — 칩 3 + `+N` 1. */
    const val COUNT = MonthMetrics.MAX_CHIPS_PER_DAY + 1

    /** 마지막 슬롯(`+N`)의 자리. */
    const val MORE_INDEX = MonthMetrics.MAX_CHIPS_PER_DAY

    data class Slot(
        val visible: Boolean = false,
        /** 보여 줄 칩(숨김이면 null). */
        val chip: WidgetData.MonthChip? = null,
        /** `+N` 에 쓸 개수(숨김이면 0). */
        val more: Int = 0,
    ) {
        /** 슬롯이 `+N` 인가. */
        val isMore: Boolean get() = more > 0

        /** 그릴 글자 — 칩 제목 또는 `+N`. */
        val title: String get() = chip?.title ?: if (more > 0) "+$more" else ""
    }

    /** 칸 하나의 슬롯 목록(항상 [COUNT]개). 칸이 없거나 비면 전부 숨김. */
    fun of(cell: WidgetData.MonthCell?): List<Slot> {
        val out = ArrayList<Slot>(COUNT)
        for (i in 0 until MonthMetrics.MAX_CHIPS_PER_DAY) {
            val chip = cell?.chips?.getOrNull(i)
            out.add(if (chip == null) Slot() else Slot(visible = true, chip = chip))
        }
        val more = cell?.overflow ?: 0
        out.add(if (more > 0) Slot(visible = true, more = more) else Slot())
        return out
    }
}

/**
 * 월간 달력 위젯 칸의 크기 계산 — 안드로이드 클래스에 기대지 않는 순수 함수.
 *
 * 위젯 높이(dp)와 글자 크기(`작게`/`보통`/`크게`/`아주 크게`)에 따라 날짜 칸에 들어가는 칩 줄 수를 고른다.
 * 날짜 숫자 축([WidgetStyle.dateSize])과 일정 제목 축([WidgetStyle.titleSize])을 따로 받는다.
 * RemoteViews 는 화면에서 잰 높이를 알려 주지 않으므로 위젯 옵션의 최소 높이를 기준으로 어림하고,
 * 글자 높이는 넉넉하게(올림) 잡아 실제로 들어가는 만큼만 돌려준다 — 넘치는 줄은 `+N` 이 된다.
 */
object MonthMetrics {

    /** 한 칸에 넣을 수 있는 한 줄짜리 칩 수. */
    const val MAX_CHIPS_PER_DAY = 3

    /** 칩 하나가 쓸 수 있는 최대 줄 수 — 일정이 적고 칸이 넉넉할 때만 2줄. */
    const val MAX_LINES_PER_CHIP = 2

    /** 한 칸에 쓸 수 있는 최대 칩 줄 수 — 두 줄짜리 칩 두 개(4줄)에 `+N` 한 줄까지. */
    const val MAX_CHIP_LINES = 5

    /** 한 주가 여러 날 막대에 내줄 수 있는 최대 줄 수 — 그만큼 칸 칩이 아래로 밀린다. */
    const val MAX_SPAN_LANES = 3

    /**
     * 칩 줄 수 [capacity] 에서 막대(Pill)가 쓸 줄 수 — 칸 칩 한 줄은 늘 남긴다.
     * (칩이 한 줄뿐인 낮은 위젯에서는 0 — 예전처럼 막대 대상을 날마다 칩으로 펼친다.)
     */
    fun spanLanesFor(capacity: Int): Int = (capacity - 1).coerceIn(0, MAX_SPAN_LANES)

    // 레이아웃(widget_month.xml)의 고정 높이 — 헤더(`‹ 연월 › 오늘 ↻`) + 분류 탭 줄 + 요일 줄 + 위아래 여백.
    // v1.2.5: 헤더를 48dp → 66dp(×1.5)로 키웠다.
    // v1.2.6: 분류 탭이 한 줄을 넘으면 **2~3줄로 접힌다**([tabRows])
    //         — 줄이 늘어난 만큼 칸 높이가 줄어드는 것을 여기서 함께 계산한다.
    // v1.2.7: 탭 줄 높이를 31dp → 26dp(v1.2.4·v1.2.5 크기)로 되돌렸다.
    // ([MonthHeader.ROW_HEIGHT_DP] 와 같은 값이어야 한다.)
    const val HEADER_DP = 66
    /** 분류 탭 한 줄(`전체 | 업무 | …`) — v1.2.7 에서 31dp → 26dp 로 원복(레이아웃 widget_month.xml 과 같은 값). */
    const val TAB_DP = 26

    /**
     * 분류 탭 줄 **아래** 여백(dp) — v1.2.7.
     *
     * 위 헤더 줄(66dp)은 내용(특히 36dp `오늘` 버튼)을 세로 가운데에 두므로, 탭 줄 **위**에는
     * 자연히 (66-36)/2 = 15dp 의 여백이 생긴다. 그동안 탭 줄 아래(요일 줄과의 사이)는 0dp 라
     * 탭이 요일 줄에 붙어 보였다(2026-12-05 김진현 님 제보). 그래서 아래에도 같은 정도(14dp)를 두어
     * 탭 줄 위·아래 여백을 같게 맞춘다 — `widget_month.xml` 의 `month_tabs` marginBottom,
     * 설정 미리보기, 칸 높이 계산([chipLinesForHeight]·[cellHeightDp])이 모두 이 값을 쓴다.
     */
    const val TAB_GAP_DP = 14

    const val WEEKDAY_DP = 16
    const val ROOT_PADDING_DP = 4

    /** 글자 한 줄이 차지하는 높이(dp) — includeFontPadding=false 로 잰 값에 가깝게(1.171em). */
    private const val LINE_EM = 1.171f

    /** 날짜 숫자 한 줄 높이(dp). */
    fun dayNumberDp(dateSize: WidgetFontSize, fontScale: Float = 1f): Int =
        lineDp(WidgetFontSizes.of(dateSize, dateSize).dayNumber, fontScale)

    /** 칩 한 줄 높이(dp) — 칩 컨테이너는 wrap_content 라 글자 높이를 따라간다. */
    fun chipLineDp(titleSize: WidgetFontSize, fontScale: Float = 1f): Int =
        lineDp(WidgetFontSizes.of(titleSize, titleSize).chip, fontScale)

    private fun lineDp(sp: Float, fontScale: Float): Int =
        (sp * fontScale * LINE_EM).roundToInt().coerceAtLeast(1)

    /**
     * 위젯 최소 높이(dp)에 들어가는 칩 줄 수(1~[MAX_CHIP_LINES]). 6주 격자를 6등분해 한 칸 높이를 구한다.
     *
     * 날짜 숫자와 칩 높이를 실제 sp 로 계산해, 칸 높이를 넘지 않는 줄 수만 돌려준다.
     *
     * @param fontScale 기기 글자 크기 배율(`Configuration.fontScale`) — 크면 줄 높이도 커진다.
     * @param tabRows 분류 탭이 몇 줄로 접혔는가(v1.2.6, 1~3) — 줄마다 [TAB_DP] 만큼 자리를 비운다.
     */
    fun chipLinesForHeight(
        minHeightDp: Int,
        dateSize: WidgetFontSize = WidgetFontSize.NORMAL,
        titleSize: WidgetFontSize = WidgetFontSize.NORMAL,
        fontScale: Float = 1f,
        tabRows: Int = 1,
    ): Int {
        val safeScale = if (fontScale > 0f) fontScale else 1f
        val available = minHeightDp -
            (HEADER_DP + TAB_DP * tabRows.coerceAtLeast(1) + TAB_GAP_DP + WEEKDAY_DP + ROOT_PADDING_DP)
        if (available <= 0) return 1
        val rowHeight = available / 6
        val fit = (rowHeight - dayNumberDp(dateSize, safeScale)) / chipLineDp(titleSize, safeScale)
        return fit.coerceIn(1, MAX_CHIP_LINES)
    }

    /**
     * 한 칸(주 한 줄)의 높이(dp) — 6주 격자를 위젯 높이에 맞춰 6등분한 값.
     *
     * v1.2.4 의 오늘 칸 강조(파스텔 배경)가 **칸 전체**를 채우도록, 위젯이 실제로 칠 높이를
     * 같은 식([chipLinesForHeight] 와 같은 고정 높이·여백)으로 구해 둔다.
     * 계산할 수 없으면 0 — 호출 쪽이 비트맵 높이를 그대로 쓴다.
     */
    fun cellHeightDp(minHeightDp: Int, tabRows: Int = 1): Int {
        val available = minHeightDp -
            (HEADER_DP + TAB_DP * tabRows.coerceAtLeast(1) + TAB_GAP_DP + WEEKDAY_DP + ROOT_PADDING_DP)
        if (available <= 0) return 0
        return available / 6
    }

    /** 한 줄짜리 칩만 쓸 때 들어가는 칩 수(1~3) — 예전 이름 그대로. */
    fun chipsForHeight(
        minHeightDp: Int,
        fontSize: WidgetFontSize = WidgetFontSize.NORMAL,
        fontScale: Float = 1f,
    ): Int = chipLinesForHeight(minHeightDp, fontSize, fontSize, fontScale)
        .coerceAtMost(MAX_CHIPS_PER_DAY)
}

/**
 * 오늘/다가오는 일정 위젯의 줄 수 계산 — 위젯 높이와 글자 크기에 맞춰 1~5줄.
 *
 * 글자를 키우면 줄 높이가 커지므로, 높이가 모자라면 줄 수를 줄여 잘리지 않게 한다
 * (넘치는 일정은 `+N개 더 보기` 로 남는다).
 */
object TodayMetrics {

    const val MAX_ROWS = 5

    // 레이아웃(widget_calendar.xml)의 고정 높이 — 헤더(↻ 44dp) + 분류 탭 줄 + 위아래 여백 + 목록 위 여백.
    const val HEADER_DP = 44
    /** 분류 탭 한 줄 자리(30dp + 줄 간격). */
    const val TAB_DP = 32
    /** 분류 탭이 두 줄로 접혔을 때의 자리(2 × 30dp + 줄 간격). */
    const val TAB_DP_TWO_ROWS = 62
    const val ROOT_PADDING_DP = 16
    const val ROWS_MARGIN_DP = 2
    const val ROW_PADDING_DP = 4
    const val MORE_PADDING_DP = 4

    private const val LINE_EM = 1.171f

    fun rowHeightDp(fontSize: WidgetFontSize, fontScale: Float = 1f): Int =
        lineDp(WidgetFontSizes.of(fontSize).todayRowTitle, fontScale) + ROW_PADDING_DP

    fun moreLineDp(fontSize: WidgetFontSize, fontScale: Float = 1f): Int =
        lineDp(WidgetFontSizes.of(fontSize).todayMore, fontScale) + MORE_PADDING_DP

    private fun lineDp(sp: Float, fontScale: Float): Int =
        (sp * fontScale * LINE_EM).roundToInt().coerceAtLeast(1)

    /**
     * 위젯 높이에 들어가는 일정 줄 수(1~5).
     *
     * @param reserveMoreLine `+N개 더 보기` 줄 자리까지 미리 비워 둔다(넘칠 때 잘리지 않게).
     */
    fun rowsForHeight(
        minHeightDp: Int,
        fontSize: WidgetFontSize = WidgetFontSize.NORMAL,
        fontScale: Float = 1f,
        reserveMoreLine: Boolean = true,
        tabDp: Int = TAB_DP,
    ): Int {
        val safeScale = if (fontScale > 0f) fontScale else 1f
        val fixed = HEADER_DP + tabDp + ROOT_PADDING_DP + ROWS_MARGIN_DP
        val available = minHeightDp - fixed
        if (available <= 0) return 1
        val usable = if (reserveMoreLine) available - moreLineDp(fontSize, safeScale) else available
        val fit = usable / rowHeightDp(fontSize, safeScale)
        return fit.coerceIn(1, MAX_ROWS)
    }
}
