package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.JsonValue
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 잠금화면 배경(v1.2.20)이 읽는 **할 일 한 건** — 같은 클라우드 문서(`secretary_state.data`)의
 * `todos[]` 를 **읽기만** 한다. 이 앱은 `events`·`eventCategories` 만 책임지므로 할 일은 절대 고쳐 쓰지 않는다.
 *
 * 문서 모양(일정수첩 v1.36+ · 할일관리와 같은 키):
 * ```json
 * { "id": "td_…", "text": "…", "kind": "work", "pinned": false, "done": false, "createdAt": "…",
 *   "startDate": "2026-12-18", "due": { "date": "2026-12-20", "time": "14:30" } }
 * ```
 *
 * 이 앱에는 중요/긴급 칸(아이젠하워) 정보가 따로 없어, **이미 있는 필드를 그대로** 옮겨 2×2 로 나눈다:
 * - **중요** = 📌 상단 고정(`pinned`) — 다른 앱이 `important: true` 를 더해 두었으면 그것도 중요로 본다.
 * - **급함** = 마감(`due.date`)이 지났거나 오늘부터 [URGENT_WINDOW_DAYS]일 안 — 다른 앱의 `urgent: true` 도 급함으로 본다.
 */
data class LockscreenTodo(
    val id: String,
    val text: String,
    val pinned: Boolean = false,
    val dueDate: String = "",
    val importantFlag: Boolean = false,
    val urgentFlag: Boolean = false,
) {

    /** 중요 칸에 들어가는가. */
    val isImportant: Boolean get() = pinned || importantFlag

    /** 오늘([todayKey]) 기준으로 급한가 — 마감이 지났거나 [URGENT_WINDOW_DAYS]일 안. */
    fun isUrgent(todayKey: String): Boolean {
        if (urgentFlag) return true
        if (dueDate.isEmpty()) return false
        val diff = Dates.dayDiff(todayKey, dueDate) ?: return false
        return diff <= URGENT_WINDOW_DAYS
    }

    companion object {
        /** `급함` 의 범위 — 오늘부터 2일 뒤(모레) 마감까지. */
        const val URGENT_WINDOW_DAYS = 2
    }
}

/** 문서의 `todos[]` 를 읽는다(순수 Kotlin, 읽기 전용). */
object LockscreenTodos {

    const val KEY = "todos"
    const val MAX = 500
    const val MAX_TEXT = 200

    /** 문서 → 할 일 목록. 끝난 일(`done`)은 잠금화면에 넣지 않는다. */
    fun fromDocument(doc: JsonValue.Obj?): List<LockscreenTodo> {
        val arr = doc?.arr(KEY) ?: return emptyList()
        val out = ArrayList<LockscreenTodo>(arr.items.size)
        for (item in arr.items) {
            if (out.size >= MAX) break
            val obj = item as? JsonValue.Obj ?: continue
            out.add(fromJson(obj) ?: continue)
        }
        return out
    }

    fun fromJson(obj: JsonValue.Obj): LockscreenTodo? {
        if ((obj["done"] as? JsonValue.Bool)?.value == true) return null
        val text = Events.clean(obj.string("text"), MAX_TEXT)
        if (text.isEmpty()) return null
        val id = Events.clean(obj.string("id"), 60).ifEmpty { "td_${text.hashCode().toUInt()}" }
        val due = dueDateOf(obj)
        return LockscreenTodo(
            id = id,
            text = text,
            pinned = (obj["pinned"] as? JsonValue.Bool)?.value == true,
            dueDate = due,
            importantFlag = (obj["important"] as? JsonValue.Bool)?.value == true,
            urgentFlag = (obj["urgent"] as? JsonValue.Bool)?.value == true,
        )
    }

    /** `due.date` → 옛 키(`dueDate`·`endDate`) → 문자열 `due` 순서로 마감 날짜를 찾는다. */
    private fun dueDateOf(obj: JsonValue.Obj): String {
        val raw = when (val due = obj["due"]) {
            is JsonValue.Obj -> due.string("date")
            is JsonValue.Str -> due.value
            else -> null
        } ?: obj.string("dueDate") ?: obj.string("endDate")
        val cleaned = raw?.trim().orEmpty()
        return if (Dates.parseDateKey(cleaned) != null) cleaned else ""
    }
}

/** 아이젠하워 2×2 한 칸. */
data class TodoQuadrant(
    val key: String,
    val label: String,
    /** 점 색(ARGB). */
    val accent: Int,
    val items: List<LockscreenTodo>,
)

/** 잠금화면 카드 4 — 할 일 2×2. [quadrants] 는 항상 4칸(중요+급함 → 중요 → 급함 → 둘 다 아님). */
data class TodoMatrix(val quadrants: List<TodoQuadrant>) {
    val total: Int get() = quadrants.sumOf { it.items.size }
}

object LockscreenEisenhower {

    const val Q1 = "중요 + 급함"
    const val Q2 = "중요"
    const val Q3 = "급함"
    const val Q4 = "둘 다 아님"

    const val ACCENT_Q1: Int = 0xFFFF6B6B.toInt()
    const val ACCENT_Q2: Int = 0xFFFFB84D.toInt()
    const val ACCENT_Q3: Int = 0xFF5FA8FF.toInt()
    const val ACCENT_Q4: Int = 0xFFA78BFA.toInt()

    fun matrix(todos: List<LockscreenTodo>, todayKey: String): TodoMatrix {
        val q1 = ArrayList<LockscreenTodo>()
        val q2 = ArrayList<LockscreenTodo>()
        val q3 = ArrayList<LockscreenTodo>()
        val q4 = ArrayList<LockscreenTodo>()
        for (t in todos) {
            val important = t.isImportant
            val urgent = t.isUrgent(todayKey)
            when {
                important && urgent -> q1.add(t)
                important -> q2.add(t)
                urgent -> q3.add(t)
                else -> q4.add(t)
            }
        }
        return TodoMatrix(
            listOf(
                TodoQuadrant("q1", Q1, ACCENT_Q1, sort(q1)),
                TodoQuadrant("q2", Q2, ACCENT_Q2, sort(q2)),
                TodoQuadrant("q3", Q3, ACCENT_Q3, sort(q3)),
                TodoQuadrant("q4", Q4, ACCENT_Q4, sort(q4)),
            ),
        )
    }

    /** 마감이 가까운 순(마감 없음은 뒤) → 고정 먼저 → 제목 → id. */
    private fun sort(list: List<LockscreenTodo>): List<LockscreenTodo> = list.sortedWith(
        compareBy<LockscreenTodo> { it.dueDate.ifEmpty { "9999-12-31" } }
            .thenByDescending { it.pinned }
            .thenBy { it.text }
            .thenBy { it.id },
    )
}

/** 잠금화면 카드 1 — 가장 가까운 D-Day 한 건. */
data class LockscreenDday(
    val eventId: String,
    val title: String,
    /** 기준 날짜(시작일). */
    val dateKey: String,
    val endKey: String,
    /** 오늘 → 시작일. 0 이면 오늘, 양수면 D-N, 음수면 D+N. */
    val diffDays: Int,
    /** `D-Day` · `D-3` · `D+4` */
    val label: String,
    /** `오늘 12. 28.` · `12. 28.` · `12. 24. ~ 12. 28.` */
    val subtitle: String,
)

object LockscreenDdayPicker {

    /** 끝난 D-Day 도 이 기간 안이면 보여 준다. */
    const val PAST_WINDOW_DAYS = 30

    /**
     * 기념일(`anniversary`) 또는 중요(`important`) 일정 중 오늘과 가장 가까운 한 건.
     * - 오늘이 들어 있거나 앞으로 올 일정이 있으면 그중 |D| 가 가장 작은 것(같으면 시작일이 빠른 것).
     * - 그런 일정이 없으면 최근 [PAST_WINDOW_DAYS]일 안에 끝난 것 중 가장 최근 것.
     */
    fun pick(events: List<Event>, todayKey: String): LockscreenDday? {
        val today = Dates.parseDateKey(todayKey) ?: return null
        val candidates = events.filter {
            !it.done && Dates.parseDateKey(it.date) != null &&
                (it.kind.wire == Categories.ANNIVERSARY || it.important)
        }
        if (candidates.isEmpty()) return null
        val active = candidates.filter { it.endKey >= todayKey }
        val chosen: Event = if (active.isNotEmpty()) {
            active.minWithOrNull(
                compareBy<Event> { abs(Dates.dayDiff(todayKey, it.date) ?: Int.MAX_VALUE) }
                    .thenBy { it.date }
                    .thenBy { it.time.ifEmpty { "99:99" } }
                    .thenBy { it.id },
            )!!
        } else {
            val windowStart = Dates.dateKey(today.minusDays(PAST_WINDOW_DAYS.toLong()))
            candidates.filter { it.endKey >= windowStart }
                .maxWithOrNull(compareBy<Event> { it.endKey }.thenBy { it.date }.thenBy { it.id })
                ?: return null
        }
        val diff = Dates.dayDiff(todayKey, chosen.date) ?: return null
        return LockscreenDday(
            eventId = chosen.id,
            title = chosen.title,
            dateKey = chosen.date,
            endKey = chosen.endKey,
            diffDays = diff,
            label = ddayText(diff),
            subtitle = subtitleOf(chosen, diff),
        )
    }

    fun ddayText(diff: Int): String = when {
        diff == 0 -> "D-Day"
        diff > 0 -> "D-$diff"
        else -> "D+${-diff}"
    }

    /** `12. 28.` — 앞자리 0 없이. */
    fun monthDay(dateKey: String): String {
        val d = Dates.parseDateKey(dateKey) ?: return dateKey
        return "${d.monthValue}. ${d.dayOfMonth}."
    }

    fun subtitleOf(event: Event, diff: Int): String = when {
        event.isMultiDay -> "${monthDay(event.date)} ~ ${monthDay(event.endKey)}"
        diff == 0 -> "오늘 ${monthDay(event.date)}"
        else -> monthDay(event.date)
    }
}

/** 연도 진행률 — 카드 2 `연도 진행률 바`. */
data class YearProgress(
    val year: Int,
    /** 0~100 (반올림). */
    val percent: Int,
    /** 1월 1일 = 1. */
    val dayOfYear: Int,
    val daysInYear: Int,
    /** 남은 날 — 12월 31일은 0. */
    val daysLeft: Int,
    /** `12. 28.` */
    val todayText: String,
    /** `3일 남음` · `마지막 날` */
    val remainingText: String,
)

object LockscreenYear {

    fun progress(today: LocalDate): YearProgress {
        val daysInYear = if (today.isLeapYear) 366 else 365
        val dayOfYear = today.dayOfYear
        val percent = (dayOfYear * 100.0 / daysInYear).roundToInt().coerceIn(0, 100)
        val left = (daysInYear - dayOfYear).coerceAtLeast(0)
        return YearProgress(
            year = today.year,
            percent = percent,
            dayOfYear = dayOfYear,
            daysInYear = daysInYear,
            daysLeft = left,
            todayText = "${today.monthValue}. ${two(today.dayOfMonth)}.",
            remainingText = if (left == 0) "마지막 날" else "${left}일 남음",
        )
    }

    fun progress(todayKey: String): YearProgress? = Dates.parseDateKey(todayKey)?.let { progress(it) }

    private fun two(v: Int): String = if (v < 10) "0$v" else "$v"
}

/**
 * 잠금화면 배경 자동 업데이트의 하루 한 번 시각 계산(순수 Kotlin).
 * 매일 0시 1분(기기 시간대)에 다음 실행을 잡는다 — 오늘 0시 1분을 이미 지났으면 내일 0시 1분.
 */
object LockscreenSchedule {

    const val MIN_DELAY_MS: Long = 60_000L

    /** [nowMillis] 에서 다음 0시 1분까지 남은 밀리초(최소 1분). */
    fun initialDelayMillis(nowMillis: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Long {
        val today = java.time.Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        var next = today.atStartOfDay(zone).plusMinutes(1).toInstant().toEpochMilli()
        if (next <= nowMillis) next = today.plusDays(1).atStartOfDay(zone).plusMinutes(1).toInstant().toEpochMilli()
        return (next - nowMillis).coerceAtLeast(MIN_DELAY_MS)
    }
}

/** 점 달력 한 칸. */
enum class DotState { PAST, TODAY, FUTURE }

data class DotDay(val dateKey: String, val day: Int, val state: DotState)

/** 한 달 점 달력 — 일요일 시작 7칸씩 [weeks] 줄, 그 달 밖은 null. */
data class DotMonth(
    val monthKey: String,
    /** `12월` */
    val label: String,
    val isCurrent: Boolean,
    val weeks: List<List<DotDay?>>,
)

object LockscreenDots {

    /** 전월 · 당월 · 익월 3달. */
    fun months(today: LocalDate): List<DotMonth> =
        listOf(today.minusMonths(1), today, today.plusMonths(1)).map { monthGrid(it.year, it.monthValue, today) }

    fun monthGrid(year: Int, month: Int, today: LocalDate): DotMonth {
        val first = LocalDate.of(year, month, 1)
        val len = first.lengthOfMonth()
        // 일요일 = 0 … 토요일 = 6
        val leading = first.dayOfWeek.value % 7
        val rows = (leading + len + 6) / 7
        val weeks = ArrayList<List<DotDay?>>(rows)
        var day = 1
        for (r in 0 until rows) {
            val row = ArrayList<DotDay?>(7)
            for (c in 0 until 7) {
                val idx = r * 7 + c
                if (idx < leading || day > len) {
                    row.add(null)
                } else {
                    val date = LocalDate.of(year, month, day)
                    row.add(
                        DotDay(
                            dateKey = Dates.dateKey(date),
                            day = day,
                            state = when {
                                date < today -> DotState.PAST
                                date == today -> DotState.TODAY
                                else -> DotState.FUTURE
                            },
                        ),
                    )
                    day++
                }
            }
            weeks.add(row)
        }
        return DotMonth(
            monthKey = Dates.monthKey(first),
            label = "${month}월",
            isCurrent = year == today.year && month == today.monthValue,
            weeks = weeks,
        )
    }
}
