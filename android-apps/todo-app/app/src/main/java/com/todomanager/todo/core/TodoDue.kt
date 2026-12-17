package com.todomanager.todo.core

import com.todomanager.todo.core.json.JsonValue
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * 반복 주기 — 저장 문서 `todos[].due.repeat` 의 값.
 *
 * 값은 짧은 영문(`none`·`daily`·`everyOtherDay`·`weekly`·`weekdays`·`monthly`)으로 저장한다.
 * 이 앱을 모르는 판(웹 등)이 문서를 다시 써도 글자 하나만 남으면 되고,
 * 모르는 값은 [NONE] 으로 읽혀 목록이 깨지지 않는다. 대소문자는 가리지 않는다.
 *
 * `요일별`([WEEKDAYS])은 되풀이할 요일을 [TodoDue.days] 에 함께 적는다(`"days":[1,3,5]`).
 *
 * v1.0.15 — 김진현님 요청(2026-12-17)으로 **격일**([EVERY_OTHER_DAY])과 **요일별**([WEEKDAYS])을 더했다.
 */
enum class TodoRepeat(val wire: String) {
    NONE("none"),
    DAILY("daily"),

    /** 격일 — 이틀마다. */
    EVERY_OTHER_DAY("everyOtherDay"),
    WEEKLY("weekly"),

    /** 요일별 — 고른 요일마다([TodoDue.days], 월=1 … 일=7). */
    WEEKDAYS("weekdays"),
    MONTHLY("monthly"),
    ;

    val repeats: Boolean get() = this != NONE

    /**
     * 다음 회차 날짜. [NONE] 은 같은 날(반복 없음).
     *
     * [WEEKDAYS] 는 고른 요일이 필요해 [TodoDue.nextRepeatDate] 가 계산한다 — 고른 요일이 없으면
     * 같은 요일 다음 주(매주와 같다)로 둔다.
     *
     * 매월은 그 달에 없는 날을 그 달 마지막 날로 당긴다(`1/31 → 2/28`). 한번 당겨진 날은 그 뒤에도
     * 그 날짜로 이어진다(`2/28 → 3/28`). 원래 날(31일)로 되돌리려면 그 날을 따로 기억해야 해서,
     * 사람이 보기에 가장 덜 놀라운 쪽(달력이 가리키는 날 그대로)을 택했다.
     */
    fun next(date: LocalDate): LocalDate = when (this) {
        NONE -> date
        DAILY -> date.plusDays(1)
        EVERY_OTHER_DAY -> date.plusDays(2)
        WEEKLY -> date.plusDays(7)
        WEEKDAYS -> date.plusDays(7)
        MONTHLY -> date.plusMonths(1)
    }

    fun label(): String = when (this) {
        NONE -> "반복 없음"
        DAILY -> "매일"
        EVERY_OTHER_DAY -> "격일"
        WEEKLY -> "매주"
        WEEKDAYS -> "요일별"
        MONTHLY -> "매월"
    }

    companion object {
        fun of(raw: String?): TodoRepeat {
            val v = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.wire.lowercase() == v } ?: NONE
        }
    }
}

/**
 * 알림 시점.
 *
 * - [Before] — 마감 **몇 분 전**. (하루 종일 마감이면 그날 09:00 을 기준으로 센다 — [TodoDue.at])
 * - [At] — **그날 그 시각**. (하루 종일 마감에도 쓸 수 있다: "당일 09:00")
 */
sealed interface TodoRemind {

    data class Before(val minutes: Int) : TodoRemind

    data class At(val time: LocalTime) : TodoRemind

    /** 화면에 보여 줄 이름. */
    fun label(): String = when (this) {
        is Before -> when {
            minutes <= 0 -> "마감 때"
            minutes % 1440 == 0 -> "${minutes / 1440}일 전"
            minutes % 60 == 0 -> "${minutes / 60}시간 전"
            else -> "${minutes}분 전"
        }

        is At -> "그날 " + DueFormat.clock(time)
    }

    fun toJson(): JsonValue.Obj = when (this) {
        is Before -> JsonValue.Obj.of("before" to JsonValue.Num(minutes.toString()))
        is At -> JsonValue.Obj.of("at" to JsonValue.Str(DueFormat.clock(time)))
    }

    companion object {
        /** 저장값 → 알림 시점. 모르는 모양이면 null(알림 없음). */
        fun fromJson(raw: JsonValue?): TodoRemind? {
            val obj = raw as? JsonValue.Obj ?: return null
            (obj["before"] as? JsonValue.Num)?.long?.let { minutes ->
                if (minutes in 0..MAX_BEFORE_MINUTES) return Before(minutes.toInt())
            }
            TodoDue.parseTime(obj.string("at"))?.let { return At(it) }
            return null
        }

        /** 마감 60일 전까지 — 그보다 긴 값은 저장하지 않는다(오타·이상값 방지). */
        const val MAX_BEFORE_MINUTES = 60L * 24 * 60
    }
}

/**
 * 알림 설정 — **시계처럼 시:분 하나**를 고른다(v1.0.16).
 *
 * 김진현님 요청(2026-12-17, 단톡방 id 586) `"하루종일 버튼 누르면 나오는 옵션에서 시간빼고
 * 알림시간을 더 세밀하게 조정할수있게 만들어"` → 같은 날 id 588·589 `"세밀조정은 그게 아니고
 * 알람하듯이 분단위 조정으로 가자 시계처럼"`.
 *
 * 그래서 `⏰` 창에서 **시간(하루 종일·09:00·12:00…) 줄을 없애고**, 알림만 **알람 앱처럼 시:분**으로 고른다.
 * 고른 시각은 마감일 그날의 그 시각에 울린다 — 저장은 v1.0.15 와 같은 키 `remind: {"at":"08:30"}` 이라
 * 일정수첩 웹·바탕화면 달력도 그대로 읽는다. `due.time`(마감 시각)은 이 창이 건드리지 않는다.
 *
 * 예전 저장분의 `몇 분 전`(`{"before":10}`)은 화면에서 **그 시각**으로 바꿔 보여 주고([TodoDue.alertClock]),
 * 확인을 누르면 `{"at":"…"}` 로 적힌다 — 사람이 보는 뜻(몇 시에 울리는지)은 그대로다.
 */
/**
 * 할 일 하나의 마감 정보 — 저장 문서에서 `todos[].due` 객체 하나로 오간다.
 *
 * ```json
 * "due": { "date": "2026-12-20", "time": "14:30", "repeat": "weekly", "remind": { "before": 60 } }
 * "due": { "date": "2026-12-20", "repeat": "weekdays", "days": [1,3,5] }   // v1.0.15 요일별
 * ```
 *
 * - `date` 는 **기기 시간대의 날짜**(`yyyy-MM-dd`)다. 시각을 따로 두므로 시간대가 바뀌어도
 *   "12월 20일 오후 2시 반"이라는 사람이 정한 뜻이 그대로 남는다.
 * - `time` 이 없으면 **하루 종일** 마감이다.
 * - `repeat`·`remind`·`days` 는 없으면 키를 쓰지 않는다(예전 저장분과 모양이 같아진다).
 *   `days` 는 `요일별` 에서만 쓴다.
 * - 이 기능을 모르는 판은 `due` 를 모르는 필드로 그대로 보존한다(v1.0.11 이하도 마찬가지).
 *   실제로 일정수첩 웹 v1.36 · 바탕화면 달력 v1.0.34 는 `days` 까지 그대로 보존한다(2026-12-17 확인).
 */
data class TodoDue(
    val date: LocalDate,
    /** 마감 시각. null 이면 하루 종일. */
    val time: LocalTime? = null,
    val repeat: TodoRepeat = TodoRepeat.NONE,
    val remind: TodoRemind? = null,
    /**
     * `요일별`([TodoRepeat.WEEKDAYS]) 반복에서 되풀이할 요일 — 월=1 … 일=7.
     * 비어 있으면 [date] 의 요일만 되풀이한다(매주와 같다). 다른 반복에서는 쓰지 않는다.
     */
    val days: Set<Int> = emptySet(),
) {

    val allDay: Boolean get() = time == null

    /** 되풀이할 요일 — `요일별` 이고 고른 요일이 없으면 [date] 의 요일 하나. 언제나 월→일 순서다. */
    fun repeatDays(): Set<Int> =
        if (repeat == TodoRepeat.WEEKDAYS) days.ifEmpty { setOf(date.dayOfWeek.value) }.toSortedSet() else emptySet()

    /**
     * 다음 회차 날짜 — [from] 다음에 오는 반복일. 반복이 없으면 null.
     *
     * `요일별` 은 **고른 요일 중 [from] 뒤에 처음 오는 요일**이다(`월·수·금` 이면 금 → 월).
     */
    fun nextRepeatDate(from: LocalDate = date): LocalDate? {
        if (!repeat.repeats) return null
        if (repeat != TodoRepeat.WEEKDAYS) return repeat.next(from)
        val wanted = repeatDays()
        var next = from.plusDays(1)
        var guard = 0
        while (next.dayOfWeek.value !in wanted && guard < DAY_NAMES.size) {
            next = next.plusDays(1)
            guard++
        }
        return next
    }

    /** 반복 이름 — `매일` · `격일` · `매주` · `월·수·금` · `평일` · `매월`. */
    fun repeatLabel(): String = if (repeat == TodoRepeat.WEEKDAYS) weekdayLabel() else repeat.label()

    /** 고른 요일 이름 — `월·수·금` · `평일` · `주말` · `매일`(월~일 모두). */
    fun weekdayLabel(): String {
        val wanted = repeatDays()
        return when {
            wanted.size >= DAY_NAMES.size -> "매일"
            wanted == WEEKDAYS_ONLY -> "평일"
            wanted == WEEKEND -> "주말"
            else -> DAY_NAMES.filterKeys { it in wanted }.entries.joinToString("·") { it.value }
        }
    }

    /** 마감 기준 시각 — 하루 종일이면 그날 [DEFAULT_TIME]:00. */
    fun at(): LocalDateTime = LocalDateTime.of(date, time ?: DEFAULT_TIME)

    /** 알림이 울릴 **시계 시각**(날짜는 빼고) — 알림이 없으면 null. */
    fun alertClock(): LocalTime? = when (val remind = remind) {
        null -> null
        is TodoRemind.At -> remind.time
        // 예전 저장분의 `몇 분 전` 은 마감 시각(하루 종일이면 그날 09:00)에서 센다.
        is TodoRemind.Before -> at().minusMinutes(remind.minutes.toLong()).toLocalTime()
    }

    /** 알림이 실제로 울리는 때 — 알림이 없으면 null. `AlarmManager` 가 거는 시각도 이 값이다. */
    fun alertAt(): LocalDateTime? = alertClock()?.let { LocalDateTime.of(date, it) }

    /**
     * 알림 시각을 [time] 으로 맞춘 마감(반복·요일·마감 시각은 그대로). null 이면 알림을 끈다.
     *
     * 저장은 `remind: {"at":"HH:mm"}` 하나 — 마감 시각(`time`)을 건드리지 않아
     * 하루 종일 할 일에도 `09:00 알림` 만 얹을 수 있다.
     */
    fun withAlert(time: LocalTime?): TodoDue = copy(remind = time?.let { TodoRemind.At(it) })

    /** `⏰` 칩·창의 한 줄 — `매일 · 08:30 알림` · `08:30 알림` · `마감 14:30` · `반복 · 알림`(아무것도 없을 때). */
    fun extraLabel(): String {
        val parts = mutableListOf<String>()
        if (repeat.repeats) parts.add(repeatLabel())
        val alert = alertClock()
        when {
            alert != null -> parts.add(DueFormat.clock(alert) + " 알림")
            // 예전 저장분의 마감 시각은 감추지 않고 그대로 보여 준다(알림은 없음).
            time != null -> parts.add("마감 " + DueFormat.clock(time!!))
        }
        return if (parts.isEmpty()) "반복 · 알림" else parts.joinToString(" · ")
    }

    /** `⏰` 칩을 강조할지 — 반복이나 알림이 하나라도 정해져 있는가. */
    val hasExtras: Boolean get() = repeat.repeats || remind != null

    fun instant(zone: ZoneId = ZoneId.systemDefault()): Instant = at().atZone(zone).toInstant()

    /** 저장 문서 원소. */
    fun toJson(): JsonValue.Obj {
        val out = JsonValue.Obj.of("date" to JsonValue.Str(date.toString()))
        time?.let { out.put("time", JsonValue.Str(DueFormat.clock(it))) }
        if (repeat.repeats) out.put("repeat", JsonValue.Str(repeat.wire))
        /* v1.0.15: `요일별` 만 `days` 를 쓴다 — 다른 반복으로 바꾸면 키를 남기지 않는다. */
        val repeatDays = repeatDays()
        if (repeatDays.isNotEmpty()) {
            out.put(KEY_DAYS, JsonValue.Arr(repeatDays.mapTo(mutableListOf()) { JsonValue.Num(it.toString()) }))
        }
        remind?.let { out.put("remind", it.toJson()) }
        return out
    }

    /**
     * `rememberSaveable` 에 담을 짧은 문자열(`2026-12-20|14:30|weekly|b60`).
     * 화면을 돌려도 고르던 마감이 그대로 남게 한다.
     */
    fun wire(): String = buildString {
        append(date.toString())
        append('|')
        time?.let { append(DueFormat.clock(it)) }
        append('|')
        if (repeat.repeats) {
            append(repeat.wire)
            if (repeat == TodoRepeat.WEEKDAYS && days.isNotEmpty()) {
                append(':').append(days.sorted().joinToString(","))
            }
        }
        append('|')
        when (val r = remind) {
            is TodoRemind.Before -> append('b').append(r.minutes)
            is TodoRemind.At -> append('a').append(DueFormat.clock(r.time))
            null -> Unit
        }
    }

    companion object {
        /** 하루 종일 마감의 기준 시각(그날 09:00) — 정렬·알림·`D-day` 판단에 쓴다. */
        val DEFAULT_TIME: LocalTime = LocalTime.of(9, 0)

        /** `요일별` 의 요일 목록 키 — 월=1 … 일=7 (ISO-8601). */
        const val KEY_DAYS = "days"

        /** 요일 이름(월=1 … 일=7) — 화면 표기 순서도 이 순서다. */
        val DAY_NAMES: Map<Int, String> = linkedMapOf(
            1 to "월",
            2 to "화",
            3 to "수",
            4 to "목",
            5 to "금",
            6 to "토",
            7 to "일",
        )

        private val WEEKDAYS_ONLY: Set<Int> = setOf(1, 2, 3, 4, 5)
        private val WEEKEND: Set<Int> = setOf(6, 7)

        /** 저장값 → 마감. 모양이 다르면 null. */
        fun fromJson(raw: JsonValue?): TodoDue? {
            when (raw) {
                // 다른 판이 글자 하나로 적어 둔 경우도 읽는다(`2026-12-20` · `2026-12-20T14:30`).
                is JsonValue.Str -> return parse(raw.value)
                is JsonValue.Obj -> {
                    val date = parseDate(raw.string("date")) ?: return null
                    val time = parseTime(raw.string("time"))
                    val repeat = TodoRepeat.of(raw.string("repeat"))
                    val remind = TodoRemind.fromJson(raw["remind"])
                    val days = parseDays(raw[KEY_DAYS])
                    return TodoDue(date = date, time = time, repeat = repeat, remind = remind, days = days)
                }

                else -> return null
            }
        }

        /** `yyyy-MM-dd` 또는 `yyyy-MM-ddTHH:mm` / `yyyy-MM-dd HH:mm` → 마감. */
        fun parse(raw: String?): TodoDue? {
            val s = raw?.trim().orEmpty()
            if (s.isEmpty()) return null
            val date = parseDate(s.take(10)) ?: return null
            val rest = s.drop(10).trim().trimStart('T', 't', ' ')
            val time = if (rest.isEmpty()) null else parseTime(rest.take(5))
            return TodoDue(date = date, time = time)
        }

        fun parseDate(raw: String?): LocalDate? {
            val s = raw?.trim().orEmpty()
            if (s.length != 10) return null
            return runCatching { LocalDate.parse(s, DATE_FORMAT) }.getOrNull()
        }

        fun parseTime(raw: String?): LocalTime? {
            val s = raw?.trim().orEmpty()
            if (s.length != 5 || s[2] != ':') return null
            return runCatching { LocalTime.parse(s, TIME_FORMAT) }.getOrNull()
        }

        /**
         * `days` 배열 → 요일 집합(월=1 … 일=7). 숫자·숫자 글자 모두 읽고, 범위 밖·모르는 값은 버린다.
         * 다른 판이 적은 모양이 달라도 마감 전체를 잃지 않게 조용히 넘긴다.
         */
        fun parseDays(raw: JsonValue?): Set<Int> {
            val arr = raw as? JsonValue.Arr ?: return emptySet()
            val out = sortedSetOf<Int>()
            for (item in arr.items) {
                val day = when (item) {
                    is JsonValue.Num -> item.long?.toInt()
                    is JsonValue.Str -> item.value.trim().toIntOrNull()
                    else -> null
                }
                if (day != null && day in DAY_NAMES) out.add(day)
            }
            return out
        }

        /** `1,3,5` → 요일 집합(화면 기억 문자열용). */
        fun parseDaysCsv(raw: String?): Set<Int> {
            val s = raw?.trim().orEmpty()
            if (s.isEmpty()) return emptySet()
            val out = sortedSetOf<Int>()
            for (part in s.split(',')) {
                val day = part.trim().toIntOrNull() ?: continue
                if (day in DAY_NAMES) out.add(day)
            }
            return out
        }

        /** [wire] 문자열 → 마감. 비었거나 깨졌으면 null. */
        fun ofWire(raw: String?): TodoDue? {
            val s = raw?.trim().orEmpty()
            if (s.isEmpty()) return null
            val parts = s.split('|')
            val date = parseDate(parts.getOrNull(0)) ?: return null
            val time = parseTime(parts.getOrNull(1))
            val repeatPart = parts.getOrNull(2)?.trim().orEmpty()
            val repeat = TodoRepeat.of(repeatPart.substringBefore(':'))
            val days = if (repeatPart.contains(':')) parseDaysCsv(repeatPart.substringAfter(':')) else emptySet()
            val remind = parts.getOrNull(3)?.trim().orEmpty().let { r ->
                when {
                    r.startsWith("b") -> r.drop(1).toLongOrNull()
                        ?.takeIf { it in 0..TodoRemind.MAX_BEFORE_MINUTES }
                        ?.let { TodoRemind.Before(it.toInt()) }

                    r.startsWith("a") -> parseTime(r.drop(1))?.let { TodoRemind.At(it) }
                    else -> null
                }
            }
            return TodoDue(date = date, time = time, repeat = repeat, remind = remind, days = days)
        }

        private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
        private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    }
}

/** 화면·위젯이 함께 쓰는 마감 표기. */
object DueFormat {

    fun clock(time: LocalTime): String = String.format(Locale.US, "%02d:%02d", time.hour, time.minute)

    /** `12.20` */
    fun short(date: LocalDate): String = String.format(Locale.US, "%02d.%02d", date.monthValue, date.dayOfMonth)

    /** `2026.12.20 (일)` */
    fun full(date: LocalDate): String = String.format(
        Locale.US,
        "%04d.%02d.%02d (%s)",
        date.year,
        date.monthValue,
        date.dayOfMonth,
        weekday(date),
    )

    fun weekday(date: LocalDate): String = WEEKDAYS[date.dayOfWeek.value % 7]

    /** 오늘에서 마감일까지 남은 날(지났으면 음수). */
    fun daysLeft(due: TodoDue, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        return ChronoUnit.DAYS.between(today, due.date)
    }

    /**
     * 기한이 지났는가 — 하루 종일 마감은 **날짜가 지나야** 지난 것으로 본다
     * (오늘 하루 종일 마감은 오후에도 아직 오늘이다).
     */
    fun isOverdue(due: TodoDue, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        if (due.allDay) return due.date.isBefore(today)
        return due.instant(zone).toEpochMilli() < nowMillis
    }

    fun tone(due: TodoDue, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): DueTone {
        if (isOverdue(due, nowMillis, zone)) return DueTone.OVERDUE
        val days = daysLeft(due, nowMillis, zone)
        return when {
            days <= 0 -> DueTone.TODAY
            days == 1L -> DueTone.TOMORROW
            days <= 3 -> DueTone.SOON
            else -> DueTone.LATER
        }
    }

    /**
     * 목록·위젯 배지 — `기한 지남` · `오늘 14:30` · `내일` · `D-2` · `12.28` · `2027.1.5`.
     * 마감이 없으면 빈 문자열.
     */
    fun badge(due: TodoDue?, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        if (due == null) return ""
        val days = daysLeft(due, nowMillis, zone)
        val tone = tone(due, nowMillis, zone)
        return when {
            tone == DueTone.OVERDUE -> "기한 지남"
            days == 0L -> if (due.allDay) "오늘" else "오늘 " + clock(due.time!!)
            days == 1L -> "내일"
            days in 2..7 -> "D-$days"
            due.date.year == Instant.ofEpochMilli(nowMillis).atZone(zone).year -> short(due.date)
            else -> String.format(Locale.US, "%d.%d.%d", due.date.year, due.date.monthValue, due.date.dayOfMonth)
        }
    }

    /**
     * 배지·위젯 앞에 붙는 반복 꼬리표 — `매일 · ` · `격일 · ` · `월·수·금 · `.
     * 반복이 없으면 빈 문자열이라 예전과 같은 줄이 된다.
     */
    fun repeatTag(due: TodoDue?): String {
        if (due == null || !due.repeat.repeats) return ""
        return due.repeatLabel() + " · "
    }

    /** 수정 시트의 한 줄 설명 — `2026.12.20 (일) 14:30 · 매주 · 1시간 전`. */
    fun summary(due: TodoDue): String {
        val sb = StringBuilder(full(due.date))
        if (!due.allDay) sb.append(' ').append(clock(due.time!!))
        else sb.append(" 하루 종일")
        if (due.repeat.repeats) sb.append(" · ").append(due.repeatLabel())
        val remind = due.remind
        if (remind != null) sb.append(" · ").append(remind.label())
        return sb.toString()
    }

    private val WEEKDAYS = arrayOf("일", "월", "화", "수", "목", "금", "토")
}

/** 마감 배지의 성격 — 화면이 색을 고르는 기준. */
enum class DueTone {
    /** 기한 지남 — 빨강. */
    OVERDUE,

    /** 오늘 — 강조색. */
    TODAY,

    /** 내일. */
    TOMORROW,

    /** 3일 안. */
    SOON,

    /** 그 뒤. */
    LATER,
}
