package com.calendarmanager.calendar.core

/**
 * `기념일` 일정을 어느 탭·위젯에서 함께 보여 줄지 — v1.1.7.
 *
 * - [ALL_TABS] : `전체`는 물론 `업무`·`개인`·내 분류 탭/위젯에서도 기념일 일정을 함께 보여 준다.
 * - [ALL_AND_ANNIVERSARY] : 기존과 같은 기본값 — `전체`와 `기념일` 탭/위젯에서만 보인다.
 * - [ANNIVERSARY_ONLY] : `전체`·다른 분류 탭에서는 숨기고 `기념일` 탭/위젯에서만 보인다.
 *
 * 값은 기기 저장소(SharedPreferences `anniversary_display.v1`)에 [wire] 문자열로 남는다.
 * 앱(Compose)과 위젯(RemoteViews)이 **같은 판단**을 쓰도록 규칙은 [DisplayRules] 한 곳에 둔다.
 */
enum class AnniversaryDisplay(val wire: String, val label: String, val detail: String) {

    ALL_TABS(
        "all_tabs",
        "모든 탭에 항상 표시",
        "전체·업무·개인·내 분류 탭/위젯 모두에서 기념일 일정을 함께 봅니다",
    ),

    ALL_AND_ANNIVERSARY(
        "all_and_anniversary",
        "전체 + 기념일 탭만 표시",
        "전체와 기념일 탭/위젯에서만 봅니다 (기본값 · 지금까지와 같음)",
    ),

    ANNIVERSARY_ONLY(
        "anniversary_only",
        "기념일 탭에서만 표시",
        "전체·다른 분류 탭에서는 숨기고, 기념일 탭/위젯을 눌렀을 때만 봅니다",
    ),
    ;

    companion object {
        /** v1.1.6 까지의 동작(전체 + 기념일 탭)과 같은 기본값. */
        val DEFAULT: AnniversaryDisplay = ALL_AND_ANNIVERSARY

        /** 저장된 문자열을 읽는다. 값이 없거나 알 수 없으면 기본값. */
        fun of(raw: String?): AnniversaryDisplay =
            entries.firstOrNull { it.wire == raw?.trim() } ?: DEFAULT
    }
}

/**
 * 달력·목록의 표시 설정 묶음 — 앱 화면과 위젯이 함께 읽는다.
 *
 * 값은 클라우드 문서가 아니라 **이 기기의 앱 전용 저장소**에만 둔다
 * (`anniversary_display.v1` · `show_holidays.v1` · `show_solar_terms.v1` · `show_week_numbers.v1`).
 */
data class DisplayOptions(
    val anniversary: AnniversaryDisplay = AnniversaryDisplay.DEFAULT,
    /** 대한민국 공휴일·대체공휴일 표시(기본 켬). */
    val showHolidays: Boolean = true,
    /** 24절기 표시(기본 켬). */
    val showSolarTerms: Boolean = true,
    /** 달력 주차(`1주차`…) 표시(기본 켬). */
    val showWeekNumbers: Boolean = true,
)

/**
 * 분류 필터와 기념일 표시 설정을 함께 적용하는 규칙 — 순수 Kotlin.
 *
 * 앱 달력·일정 목록·위젯 두 종·설정 미리보기가 모두 이 함수를 거쳐 같은 목록을 그린다.
 */
object DisplayRules {

    /** 이 필터(탭)에서 [kind] 일정이 보이는가. */
    fun accepts(kind: EventKind, filter: EventFilter, anniversary: AnniversaryDisplay): Boolean {
        val isAnniversary = kind.wire == Categories.ANNIVERSARY
        if (filter.isAll) {
            return if (isAnniversary) anniversary != AnniversaryDisplay.ANNIVERSARY_ONLY else true
        }
        // 기념일 탭은 언제나 기념일만.
        if (filter.id == Categories.ANNIVERSARY) return isAnniversary
        if (kind.wire == filter.id) return true
        // 다른 분류 탭 — `모든 탭에 항상 표시` 일 때만 기념일을 곁들인다.
        return isAnniversary && anniversary == AnniversaryDisplay.ALL_TABS
    }

    /** 그 필터로 보이는 일정 목록. */
    fun visible(
        list: List<Event>,
        filter: EventFilter,
        anniversary: AnniversaryDisplay = AnniversaryDisplay.DEFAULT,
    ): List<Event> {
        if (filter.isAll && anniversary != AnniversaryDisplay.ANNIVERSARY_ONLY) return list
        return list.filter { accepts(it.kind, filter, anniversary) }
    }

    /**
     * 탭 옆에 붙는 개수 — **그 탭을 눌렀을 때 보이는 건수**와 같게 센다.
     *
     * (`모든 탭에 항상 표시`면 분류 탭 숫자에 기념일이 더해지고, `기념일 탭에서만`이면
     *  `전체` 숫자에서 기념일을 뺀다.)
     */
    fun count(
        filter: EventFilter,
        counts: EventCounts,
        anniversary: AnniversaryDisplay = AnniversaryDisplay.DEFAULT,
    ): Int = when {
        filter.isAll ->
            counts.all - if (anniversary == AnniversaryDisplay.ANNIVERSARY_ONLY) counts.of(EventKind.ANNIVERSARY) else 0
        filter.id == Categories.ANNIVERSARY -> counts.of(EventKind.ANNIVERSARY)
        anniversary == AnniversaryDisplay.ALL_TABS -> counts.of(filter) + counts.of(EventKind.ANNIVERSARY)
        else -> counts.of(filter)
    }
}

/**
 * 달력 주차 — `1주차`, `2주차`… (v1.1.7).
 *
 * 일요일 시작 한 주(일~토)의 **목요일이 속한 달**을 기준으로 그 달의 몇 번째 주인지 센다
 * (일정수첩 웹과 같은 기준). 그래서 앞뒤 달로 걸친 주도 두 달에 겹쳐 세지 않는다.
 *
 * 예) 2026년 12월: 11/29~12/5 → 12/3(목) → `1주차`, 12/27~1/2 → 12/31(목) → `5주차`,
 *     1/3~1/9 → 1/7(목) → 12월 달력에서는 표시하지 않는다(0).
 */
object WeekNumbers {

    /** 그 날짜가 속한 주의 목요일. */
    private fun thursdayOf(dateKey: String): java.time.LocalDate? {
        val date = Dates.parseDateKey(dateKey) ?: return null
        val weekStart = date.minusDays((date.dayOfWeek.value % 7).toLong())
        return weekStart.plusDays(4)
    }

    /** 그 주가 목요일이 속한 달의 몇 주차인가(1~5). 달을 넘나드는지는 보지 않는다. */
    fun of(dateKey: String): Int {
        val thursday = thursdayOf(dateKey) ?: return 0
        return (thursday.dayOfMonth - 1) / 7 + 1
    }

    /** 그 주의 목요일이 속한 달(`yyyy-MM`). 날짜를 읽을 수 없으면 빈 문자열. */
    fun monthOf(dateKey: String): String {
        val thursday = thursdayOf(dateKey) ?: return ""
        return Dates.monthKey(thursday)
    }

    /**
     * 달력 6주(42칸)에 맞춘 주차 목록 — 각 주의 첫 칸 날짜로 센다.
     * 그 주의 목요일이 [monthKey] 가 아니면 0(표시하지 않음).
     */
    fun forMonth(monthKey: String): List<Int> {
        val cells = Dates.calendarCells(monthKey)
        if (cells.isEmpty()) return emptyList()
        return (0 until 6).map { week ->
            val key = cells[week * 7].key
            if (monthOf(key) == monthKey) of(key) else 0
        }
    }

    /** 화면에 쓰는 글자 — `1주차`. 표시하지 않는 주(0)는 빈 문자열. */
    fun label(week: Int): String = if (week in 1..5) "${week}주차" else ""
}
