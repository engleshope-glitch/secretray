package com.calendarmanager.calendar.core

import java.time.LocalDate
import java.time.LocalTime

/**
 * 자연어 빠른 입력 (v1.2.13) — `내일 오후 3시 치과 10분 전` 같은 한 줄에서
 * 제목·날짜·시간·알림을 뽑아 새 일정 시트의 칸을 채운다.
 *
 * 인식하는 표현
 * - 날짜: `오늘`·`내일`·`모레`·`글피`·`어제`·`엊그제`, `이번 주/다음 주/다다음 주 월요일`,
 *   `월요일`(다음으로 오는 그 요일, 오늘이면 오늘), `2026-12-25`, `12/25`·`12.25`, `12월 25일`,
 *   `3일 후`·`3일 뒤`
 * - 시간: `오후 3시`, `오전 10시 30분`, `3시 반`, `15시`, `15:30`, `정오`, `저녁` 등
 *   (오전/오후 표시가 없고 1~7시이면 오후로 본다 — `3시`=15:00, `9시`=09:00)
 * - 알림: `10분 전`, `1시간 전`, `1일 전`, `30분 전`
 *
 * 남은 글자가 제목이 된다. 날짜·시간을 적지 않아도 제목만 채울 수 있다.
 * 모든 계산은 기준 날짜([today])로 받아 순수 함수라 단위 테스트가 쉽다.
 */
object QuickAdd {

    const val MAX_INPUT = 120

    data class Parsed(
        /** 남은 글자(제목). 날짜·시간만 적었으면 비어 있다. */
        val title: String,
        /** `yyyy-MM-dd` — 날짜를 적지 않았으면 [today] 그대로. */
        val date: String = "",
        /** `HH:mm` 또는 빈 문자열(시간을 적지 않았으면 빈 값). */
        val time: String = "",
        /** 일정 시작 몇 분 전 알림 — [Reminders.NONE] 이면 없음. */
        val reminder: Int = Reminders.NONE,
        val hasDate: Boolean = false,
        val hasTime: Boolean = false,
        val hasReminder: Boolean = false,
    )

    private val REMINDER = Regex("""(\d{1,3})\s*(분|시간|일)\s*전""")
    private val ISO_DATE = Regex("""(\d{4})[-./](\d{1,2})[-./](\d{1,2})""")
    private val MONTH_DAY_KO = Regex("""(\d{1,2})\s*월\s*(\d{1,2})\s*일""")
    private val MONTH_DAY_NUM = Regex("""(?<!\d)(\d{1,2})\s*[/.]\s*(\d{1,2})(?!\d)""")
    private val RELATIVE = Regex("""(엊그제|그제|글피|모레|내일|명일|오늘|금일|어제)""")
    private val WEEKDAY = Regex("""(?:(이번|다음|담|다다음)\s*주\s*)?(월|화|수|목|금|토|일)요일""")
    private val DAYS_LATER = Regex("""(\d{1,3})\s*일\s*(?:뒤|후)""")
    private val TIME_KO = Regex("""(?:(오전|오후|아침|점심|저녁|밤|새벽)\s*)?(\d{1,2})\s*시(?:\s*(\d{1,2})\s*분|\s*(반))?""")
    private val TIME_COLON = Regex("""(?:(오전|오후|아침|점심|저녁|밤|새벽)\s*)?(\d{1,2}):(\d{2})""")
    private val TIME_WORD = Regex("""(정오|자정|점심|저녁|아침)""")

    private val WEEKDAY_CHARS = listOf("월", "화", "수", "목", "금", "토", "일")

    /**
     * 한 줄 빠른 입력을 해석한다. 입력이 비었으면 null.
     * 알아보지 못한 말만 있으면 그것을 제목으로, 아무것도 없으면 빈 결과를 돌려준다.
     */
    fun parse(raw: String, today: LocalDate = LocalDate.now()): Parsed? {
        var text = raw.trim()
        if (text.isEmpty()) return null
        if (text.length > MAX_INPUT) text = text.take(MAX_INPUT)

        var date: LocalDate? = null
        var time: LocalTime? = null
        var reminder = Reminders.NONE
        var hasReminder = false

        // 1) 알림 — `10분 전`·`1시간 전` 이 먼저다(날짜·시간 글자와 겹치지 않게).
        text = takeFirst(text, REMINDER) { m ->
            val n = m.groupValues[1].toIntOrNull() ?: return@takeFirst false
            val unit = when (m.groupValues[2]) {
                "시간" -> 60
                "일" -> 24 * 60
                else -> 1
            }
            reminder = Reminders.normalize(n * unit)
            hasReminder = true
            true
        }

        // 2) 날짜
        if (date == null) {
            text = takeFirst(text, ISO_DATE) { m ->
                val d = validDate(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
                    ?: return@takeFirst false
                date = d
                true
            }
        }
        if (date == null) {
            text = takeFirst(text, MONTH_DAY_KO) { m ->
                val d = monthDay(m.groupValues[1].toInt(), m.groupValues[2].toInt(), today)
                    ?: return@takeFirst false
                date = d
                true
            }
        }
        if (date == null) {
            text = takeFirst(text, MONTH_DAY_NUM) { m ->
                val d = monthDay(m.groupValues[1].toInt(), m.groupValues[2].toInt(), today)
                    ?: return@takeFirst false
                date = d
                true
            }
        }
        if (date == null) {
            text = takeFirst(text, RELATIVE) { m ->
                val delta = when (m.groupValues[1]) {
                    "오늘", "금일" -> 0
                    "내일", "명일" -> 1
                    "모레" -> 2
                    "글피" -> 3
                    "어제" -> -1
                    else -> -2 // 그제 · 엊그제
                }
                date = today.plusDays(delta.toLong())
                true
            }
        }
        if (date == null) {
            text = takeFirst(text, WEEKDAY) { m ->
                val prefix = m.groupValues[1]
                val idx = WEEKDAY_CHARS.indexOf(m.groupValues[2])
                if (idx < 0) return@takeFirst false
                // 월요일 시작 한 주
                val thisMonday = today.minusDays((today.dayOfWeek.value - 1).toLong())
                val inWeek = thisMonday.plusDays(idx.toLong())
                date = when (prefix) {
                    "이번" -> inWeek
                    "다음", "담" -> inWeek.plusWeeks(1)
                    "다다음" -> inWeek.plusWeeks(2)
                    else -> {
                        val delta = (idx - (today.dayOfWeek.value - 1) + 7) % 7
                        today.plusDays(delta.toLong())
                    }
                }
                true
            }
        }
        if (date == null) {
            text = takeFirst(text, DAYS_LATER) { m ->
                val n = m.groupValues[1].toIntOrNull() ?: return@takeFirst false
                if (n > 3650) return@takeFirst false
                date = today.plusDays(n.toLong())
                true
            }
        }

        // 3) 시간
        if (time == null) {
            text = takeFirst(text, TIME_KO) { m ->
                val marker = m.groupValues[1].ifEmpty { null }
                val hour = m.groupValues[2].toIntOrNull() ?: return@takeFirst false
                val minute = when {
                    m.groupValues[4].isNotEmpty() -> 30
                    m.groupValues[3].isNotEmpty() -> m.groupValues[3].toIntOrNull() ?: return@takeFirst false
                    else -> 0
                }
                val t = clock(hour, minute, marker) ?: return@takeFirst false
                time = t
                true
            }
        }
        if (time == null) {
            text = takeFirst(text, TIME_COLON) { m ->
                val marker = m.groupValues[1].ifEmpty { null }
                val hour = m.groupValues[2].toIntOrNull() ?: return@takeFirst false
                val minute = m.groupValues[3].toIntOrNull() ?: return@takeFirst false
                if (minute !in 0..59 || hour !in 0..23) return@takeFirst false
                // `3:30` 처럼 콜론 표기는 그대로 24시간으로 본다(오전/오후를 적었을 때만 바꿔 준다).
                var h = hour
                if (marker != null) {
                    val pm = marker == "오후" || marker == "점심" || marker == "저녁" || marker == "밤"
                    val am = marker == "오전" || marker == "아침" || marker == "새벽"
                    if (pm && h < 12) h += 12
                    if (am && h == 12) h = 0
                }
                time = LocalTime.of(h, minute)
                true
            }
        }
        if (time == null) {
            text = takeFirst(text, TIME_WORD) { m ->
                val t = when (m.groupValues[1]) {
                    "정오" -> LocalTime.of(12, 0)
                    "자정" -> LocalTime.of(0, 0)
                    "점심" -> LocalTime.of(12, 0)
                    "저녁" -> LocalTime.of(18, 0)
                    else -> LocalTime.of(8, 0) // 아침
                }
                time = t
                true
            }
        }

        val title = cleanTitle(text)
        val d = date
        return Parsed(
            title = title,
            date = if (d != null) Dates.dateKey(d) else Dates.dateKey(today),
            time = time?.let { Dates.timeKey(it.hour, it.minute) }.orEmpty(),
            reminder = reminder,
            hasDate = d != null,
            hasTime = time != null,
            hasReminder = hasReminder,
        )
    }

    /** 시트에 보여 줄 한 줄 미리보기 — `12.17 (목) · 오후 3:00 · 10분 전 · 치과` */
    fun describe(parsed: Parsed): String {
        val parts = ArrayList<String>()
        if (parsed.hasDate) parts.add(Dates.formatShortDay(parsed.date))
        if (parsed.hasTime && Dates.isTime(parsed.time)) parts.add(Dates.formatTime(parsed.time))
        if (parsed.hasReminder) parts.add("알림 " + Reminders.label(parsed.reminder))
        parts.add(parsed.title.ifEmpty { "(제목 없음)" })
        return parts.joinToString(" · ")
    }

    private fun validDate(year: Int, month: Int, day: Int): LocalDate? =
        if (year !in 1900..2999) null else runCatching { LocalDate.of(year, month, day) }.getOrNull()

    /** 월·일만 적었을 때 — 오늘보다 전이면 내년으로 본다(연말에 `1월 5일`). */
    private fun monthDay(month: Int, day: Int, today: LocalDate): LocalDate? {
        val thisYear = validDate(today.year, month, day) ?: return null
        return if (thisYear.isBefore(today)) validDate(today.year + 1, month, day) ?: thisYear else thisYear
    }

    private fun clock(hour: Int, minute: Int, marker: String?): LocalTime? {
        if (minute !in 0..59) return null
        if (hour !in 0..23) return null
        if (marker == null) {
            // 표시가 없으면 1~7시는 오후로 본다(3시=15:00, 9시=09:00).
            val h = if (hour in 1..7) hour + 12 else hour
            return if (h in 0..23) LocalTime.of(h, minute) else null
        }
        val pm = marker == "오후" || marker == "점심" || marker == "저녁" || marker == "밤"
        val am = marker == "오전" || marker == "아침" || marker == "새벽"
        var h = hour
        if (pm && h < 12) h += 12
        if (am && h == 12) h = 0
        if (h !in 0..23) return null
        return LocalTime.of(h, minute)
    }

    /** [regex] 의 첫 유효한 일치를 [apply] 로 받아 그 부분만 지운다. 지운 자리는 공백 하나로 둔다. */
    private inline fun takeFirst(text: String, regex: Regex, apply: (MatchResult) -> Boolean): String {
        for (m in regex.findAll(text)) {
            if (apply(m)) {
                return (text.substring(0, m.range.first) + " " + text.substring(m.range.last + 1))
            }
        }
        return text
    }

    private fun cleanTitle(raw: String): String {
        var s = raw.replace(Regex("""\s+"""), " ").trim()
        s = s.trim { it.isWhitespace() || it == ',' || it == '·' || it == '-' || it == ':' || it == '/' }
        s = s.replace(Regex("""^\(\s*\)$"""), "").trim()
        if (s.length > Events.MAX_TITLE) s = s.take(Events.MAX_TITLE).trim()
        return s
    }
}
