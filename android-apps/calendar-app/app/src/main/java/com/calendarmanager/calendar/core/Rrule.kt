package com.calendarmanager.calendar.core

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 반복 주기 — 화면의 `반복` 선택지와 같다. */
enum class RepeatMode(val label: String) {
    NONE("반복 안 함"),
    DAILY("매일"),
    WEEKLY("매주"),
    BIWEEKLY("격주"),
    MONTHLY("매월"),
    YEARLY("매년"),

    ;

    val wire: String get() = name.lowercase(Locale.US)

    companion object {
        fun of(raw: String?): RepeatMode = entries.firstOrNull { it.wire == raw } ?: NONE

        fun ofRruleFreq(freq: String, interval: Int): RepeatMode = when (freq) {
            "DAILY" -> DAILY
            "WEEKLY" -> if (interval == 2) BIWEEKLY else WEEKLY
            "MONTHLY" -> MONTHLY
            "YEARLY" -> YEARLY
            else -> NONE
        }
    }
}

/** 반복 끝 조건. */
enum class RepeatEnd { NONE, COUNT, UNTIL }

/**
 * 화면에서 고른 반복 설정.
 *
 * [weekdays] 는 0=일 … 6=토. [until] 은 `yyyy-MM-dd`.
 */
data class RepeatSpec(
    val mode: RepeatMode = RepeatMode.NONE,
    val weekdays: List<Int> = emptyList(),
    val end: RepeatEnd = RepeatEnd.NONE,
    val count: Int = 0,
    val until: String = "",
    /** RRULE 의 INTERVAL(기본 1). 우리 화면은 격주(2)만 직접 만든다. */
    val interval: Int = 1,
) {
    val isRepeat: Boolean get() = mode != RepeatMode.NONE
}

/**
 * 직접 만든 반복 일정(Google Calendar RRULE 호환) — 웹 v1.12 의 `sRrule*` 를 그대로 옮겼다.
 *
 * RRULE 문자열은 `RRULE:` 접두사를 떼고 저장한다(예: `FREQ=WEEKLY;BYDAY=MO,WE;COUNT=6`).
 */
object Rrule {

    /** 시리즈를 펼쳐 두는 최대 회차 수(웹 `SECRETARY_REPEAT.MAX`). */
    const val MAX = 180

    /** 시작일로부터 펼쳐 두는 기간(웹 `HORIZON_DAYS`). */
    const val HORIZON_DAYS = 730

    /** 배지의 `N회` 를 셀 때 쓰는 안전 한도. */
    const val COUNT_CAP = 400

    val DAY_CODES = arrayOf("SU", "MO", "TU", "WE", "TH", "FR", "SA")
    val DAY_KO = arrayOf("일", "월", "화", "수", "목", "금", "토")

    val FREQ_OF: Map<RepeatMode, String> = mapOf(
        RepeatMode.DAILY to "DAILY",
        RepeatMode.WEEKLY to "WEEKLY",
        RepeatMode.BIWEEKLY to "WEEKLY",
        RepeatMode.MONTHLY to "MONTHLY",
        RepeatMode.YEARLY to "YEARLY",
    )

    /**
     * 문서에 저장된 RRULE — 우리 앱이 만들 수 있는 모양이면 [Events.cleanRrule] 결과를 쓰고,
     * Google 등이 준 **특수 RRULE**(예: `FREQ=WEEKLY;BYDAY=2SU`, `FREQ=HOURLY;COUNT=3`)은
     * 원문을 보존한다. 편집기에서는 잠그고 안내 한 줄만 보여 준다([isSupported]).
     */
    fun storedRrule(raw: String?): String {
        val strict = Events.cleanRrule(raw)
        if (strict.isNotEmpty()) return strict
        var s = Events.clean(raw, 300).replace(Regex("^RRULE:", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("\\s+"), "")
        if (s.isEmpty()) return ""
        if (!Regex("^FREQ=[A-Z]+(;[A-Z0-9]+=[^;]+)*$").matches(s)) return ""
        return s
    }

    /**
     * 이 RRULE 을 편집기(요일·끝 조건 UI)로 **그대로 다시 만들 수 있는가**.
     *
     * - 알 수 없는 키(`BYSETPOS`·`BYMONTH`·`WKST` …)나 요일 토큰(`2SU`·`-1FR`), 다른 FREQ(`HOURLY` 등),
     *   격주가 아닌 INTERVAL 후보는 다시 만들면 규칙이 바뀌므로 `false` → 원문 보존 + 잠금.
     */
    fun isSupported(raw: String?): Boolean {
        val strict = Events.cleanRrule(raw)
        if (strict.isEmpty()) return false
        val allowed = setOf("FREQ", "INTERVAL", "BYDAY", "BYMONTHDAY", "UNTIL", "COUNT")
        val seen = HashSet<String>()
        var freq = ""
        for (part in strict.split(';')) {
            val eq = part.indexOf('=')
            if (eq <= 0) return false
            val key = part.substring(0, eq)
            val value = part.substring(eq + 1)
            if (!allowed.contains(key) || !seen.add(key)) return false
            when (key) {
                "FREQ" -> freq = value
                "INTERVAL" -> if (value != "2") return false
                "BYDAY" -> {
                    val codes = value.split(',')
                    if (codes.isEmpty() || codes.any { DAY_CODES.indexOf(it.uppercase(Locale.US)) < 0 }) return false
                }
                "COUNT" -> if ((value.toIntOrNull() ?: 0) < 1) return false
                "UNTIL" -> if (!Regex("^\\d{8}").containsMatchIn(value)) return false
            }
        }
        // INTERVAL=2(격주)와 BYDAY 는 WEEKLY 일 때만 우리 편집기가 다시 만든다.
        if ((seen.contains("INTERVAL") || seen.contains("BYDAY")) && freq != "WEEKLY") return false
        return freq == "DAILY" || freq == "WEEKLY" || freq == "MONTHLY" || freq == "YEARLY"
    }

    /** 우리 편집기가 다시 만들 수 없는 특수 RRULE 인가(원문 보존·잠금 안내 대상). */
    fun isSpecial(raw: String?): Boolean {
        val stored = storedRrule(raw)
        return stored.isNotEmpty() && !isSupported(stored)
    }

    /**
     * 구글에 올린 반복 규칙의 서명 — `RRULE` + 제외 날짜가 있으면 `|EX:날짜,날짜`.
     * 웹 일정수첩 v1.48 `sGcalRruleSig` 와 같은 모양(제외 날짜가 없으면 예전 서명 그대로).
     */
    fun googleSig(event: Event): String {
        if (event.localSeries) return ""
        val rr = Events.cleanRrule(event.rrule)
        if (rr.isEmpty()) return ""
        val ex = Events.normalizeExdates(event.exdates)
        return if (ex.isEmpty()) rr else rr + "|EX:" + ex.joinToString(",")
    }

    /**
     * RRULE 문자열 → 화면 설정. 웹 `sRruleParse` 와 같다.
     * `FREQ` 가 없거나 형식이 틀리면 [RepeatMode.NONE].
     */
    fun parse(raw: String?): RepeatSpec {
        val s = Events.cleanRrule(raw)
        if (s.isEmpty()) return RepeatSpec()
        val map = HashMap<String, String>()
        for (part in s.split(';')) {
            val eq = part.indexOf('=')
            if (eq > 0) map[part.substring(0, eq)] = part.substring(eq + 1)
        }
        val freq = map["FREQ"].orEmpty()
        val interval = map["INTERVAL"]?.toIntOrNull() ?: 1
        val mode = RepeatMode.ofRruleFreq(freq, interval)
        if (mode == RepeatMode.NONE) return RepeatSpec()
        val byday = ArrayList<Int>()
        val rawDays = map["BYDAY"]
        if (!rawDays.isNullOrEmpty()) {
            for (code in rawDays.split(',')) {
                val idx = DAY_CODES.indexOf(code.uppercase(Locale.US))
                if (idx >= 0 && !byday.contains(idx)) byday.add(idx)
            }
        }
        var until = ""
        val rawUntil = map["UNTIL"].orEmpty()
        if (rawUntil.length >= 8 && Regex("^\\d{8}").containsMatchIn(rawUntil)) {
            val candidate = rawUntil.substring(0, 4) + "-" + rawUntil.substring(4, 6) + "-" + rawUntil.substring(6, 8)
            if (Dates.parseDateKey(candidate) != null) until = candidate
        }
        val count = map["COUNT"]?.toIntOrNull()?.takeIf { it > 0 } ?: 0
        val end = when {
            count > 0 -> RepeatEnd.COUNT
            until.isNotEmpty() -> RepeatEnd.UNTIL
            else -> RepeatEnd.NONE
        }
        return RepeatSpec(
            mode = mode,
            weekdays = byday,
            end = end,
            count = count,
            until = until,
            interval = interval.coerceAtLeast(1),
        )
    }

    /** 종료 날짜를 그날 23:59:59(UTC)로 — 시간 일정은 UNTIL 이 UTC 일시여야 한다. */
    fun untilUtc(dateKey: String): String {
        val d = Dates.parseDateKey(dateKey) ?: return ""
        val local = d.atTime(23, 59, 59)
        val utc = local.atZone(ZoneId.systemDefault()).withZoneSameInstant(ZoneOffset.UTC)
        return utc.format(DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.US))
    }

    /**
     * 반복 설정 → RRULE. 웹 `sRruleBuild` 와 같다.
     * - 주간/격주는 BYDAY(고른 요일, 없으면 시작 요일)
     * - 매월은 BYMONTHDAY(시작일)
     * - COUNT 는 2 이상 200 이하, UNTIL 은 시간 일정이면 UTC 일시, 종일이면 날짜
     */
    fun build(spec: RepeatSpec, startKey: String, time: String = ""): String {
        val freq = FREQ_OF[spec.mode] ?: return ""
        val start = Dates.parseDateKey(startKey) ?: return ""
        val parts = mutableListOf("FREQ=$freq")
        if (spec.mode == RepeatMode.BIWEEKLY) parts.add("INTERVAL=2")
        if (freq == "WEEKLY") {
            val days = if (spec.weekdays.isNotEmpty()) spec.weekdays.sorted() else listOf(Dates.weekdayIndex(startKey))
            parts.add("BYDAY=" + days.joinToString(",") { DAY_CODES[it] })
        }
        if (freq == "MONTHLY") parts.add("BYMONTHDAY=${start.dayOfMonth}")
        when (spec.end) {
            RepeatEnd.COUNT -> {
                if (spec.count >= 2) parts.add("COUNT=${spec.count.coerceAtMost(200)}")
            }

            RepeatEnd.UNTIL -> {
                if (Dates.parseDateKey(spec.until) != null) {
                    parts.add(
                        "UNTIL=" + if (Dates.isTime(time)) {
                            untilUtc(spec.until)
                        } else {
                            spec.until.replace("-", "")
                        },
                    )
                }
            }

            RepeatEnd.NONE -> Unit
        }
        return parts.joinToString(";")
    }

    /** 구글 기본 WKST(월요일) 기준 주 시작 키 — 격주 계산이 구글과 같아지도록. */
    fun weekStartKey(dateKey: String): String {
        val d = Dates.parseDateKey(dateKey) ?: return ""
        val back = (d.dayOfWeek.value % 7 + 6) % 7 // 월=0
        return Dates.dateKey(d.minusDays(back.toLong()))
    }

    /**
     * RRULE 회차 날짜 목록(시작일 포함). COUNT·UNTIL 을 지키고 최대 [maxN] 개.
     * 웹 `sRruleDates` 와 같은 규칙이다.
     */
    fun dates(
        startKey: String,
        spec: RepeatSpec,
        toKey: String = "",
        maxN: Int = MAX,
    ): List<String> {
        val start = Dates.parseDateKey(startKey) ?: return emptyList()
        if (spec.mode == RepeatMode.NONE) return emptyList()
        val limit = Dates.parseDateKey(toKey) ?: start.plusYears(2)
        val cap = (maxN.coerceAtLeast(1)).coerceAtMost(400)
        val countEnd = if (spec.end == RepeatEnd.COUNT) spec.count else 0
        val until = if (spec.end == RepeatEnd.UNTIL) Dates.parseDateKey(spec.until) else null
        val out = ArrayList<String>()

        fun stop(): Boolean = (countEnd > 0 && out.size >= countEnd) || out.size >= cap

        when (spec.mode) {
            RepeatMode.DAILY -> {
                val step = spec.interval
                var i = 0
                while (!stop()) {
                    val d = start.plusDays((i.toLong()) * step)
                    if (d.isAfter(limit)) break
                    if (until != null && d.isAfter(until)) break
                    out.add(Dates.dateKey(d))
                    i++
                }
            }

            RepeatMode.WEEKLY, RepeatMode.BIWEEKLY -> {
                val days = if (spec.weekdays.isNotEmpty()) spec.weekdays else listOf(Dates.weekdayIndex(startKey))
                val interval = if (spec.mode == RepeatMode.BIWEEKLY) 2 else spec.interval
                val firstWeek = weekStartKey(startKey)
                var i = 0
                while (!stop()) {
                    val d = start.plusDays(i.toLong())
                    if (d.isAfter(limit)) break
                    if (until != null && d.isAfter(until)) break
                    val diff = Dates.dayDiff(firstWeek, weekStartKey(Dates.dateKey(d))) ?: 0
                    val week = Math.round(diff / 7.0).toInt()
                    if (week % interval == 0 && days.contains(d.dayOfWeek.value % 7)) {
                        out.add(Dates.dateKey(d))
                    }
                    i++
                }
            }

            RepeatMode.MONTHLY, RepeatMode.YEARLY -> {
                val stepM = spec.interval
                var i = 0
                while (!stop()) {
                    val addM = if (spec.mode == RepeatMode.MONTHLY) i.toLong() * stepM else i.toLong() * 12 * stepM
                    val d = start.plusMonths(addM)
                    if (d.dayOfMonth != start.dayOfMonth) {
                        i++
                        if (d.isAfter(limit)) break
                        continue
                    }
                    if (d.isAfter(limit)) break
                    if (until != null && d.isAfter(until)) break
                    out.add(Dates.dateKey(d))
                    i++
                }
            }

            RepeatMode.NONE -> return emptyList()
        }
        return out
    }

    /**
     * 배지에 쓰는 주기 — **날짜는 넣지 않는다**(일정 행에 날짜가 이미 보인다).
     * `매일 / 매주 / 격주 / 매월 / 매년`.
     */
    fun periodLabel(spec: RepeatSpec): String = when (spec.mode) {
        RepeatMode.NONE -> ""
        RepeatMode.DAILY -> if (spec.interval > 1) "${spec.interval}일마다" else "매일"
        RepeatMode.WEEKLY -> if (spec.interval > 1) "${spec.interval}주마다" else "매주"
        RepeatMode.BIWEEKLY -> "격주"
        RepeatMode.MONTHLY -> if (spec.interval > 1) "${spec.interval}개월마다" else "매월"
        RepeatMode.YEARLY -> if (spec.interval > 1) "${spec.interval}년마다" else "매년"
    }

    /** 회차 날짜 간격으로 주기를 짐작한다(구글에서 받아온 시리즈용). */
    fun inferPeriod(instances: List<Event>): String {
        val keys = instances.map { it.date }.filter { it.isNotEmpty() }.distinct().sorted()
        if (keys.size < 2) return ""
        val diffs = (1 until keys.size).map { Dates.dayDiff(keys[it - 1], keys[it]) ?: 0 }
        if (diffs.any { it <= 0 }) return ""
        val min = diffs.min()
        val max = diffs.max()
        val same = diffs.all { it == diffs[0] }
        val sameDom = (1 until keys.size).all { a ->
            val b1 = Dates.parseDateKey(keys[a - 1])
            val b2 = Dates.parseDateKey(keys[a])
            b1 != null && b2 != null && b1.dayOfMonth == b2.dayOfMonth
        }
        return when {
            sameDom && min >= 27 && max <= 31 -> "매월"
            same && min in 364..366 -> "매년"
            min == 1 && max <= (if (same) 1 else 3) -> "매일"
            min == 7 && max <= (if (same) 7 else 8) -> "매주"
            min == 14 && same -> "격주"
            same -> "${min}일마다"
            else -> ""
        }
    }

    /**
     * 반복 배지 — 방울님이 확정한 표기.
     *
     * - 날짜(요일·며칠)는 넣지 않는다.
     * - 끝이 없는 반복: `🔁 반복 · 매년 · 계속`
     * - 끝이 있는 반복: `🔁 반복 · 매주 · 6회`
     * - 구글에서 받아온 시리즈처럼 끝 조건을 알 수 없으면 주기까지만 적는다.
     */
    fun badge(event: Event, period: String, endLabel: String): String {
        if (!event.isRecurring) return ""
        val parts = mutableListOf("🔁 반복")
        if (period.isNotEmpty()) parts.add(period)
        if (endLabel.isNotEmpty()) parts.add(endLabel)
        return parts.joinToString(" · ")
    }

    /**
     * 배지에 쓸 끝 표시. RRULE 의 COUNT 는 그대로, UNTIL 은 그 날짜까지의 회차 수를 센다.
     * 셀 수 없이 길면 `400회+`.
     */
    fun endLabel(spec: RepeatSpec, startKey: String, time: String = ""): String = when (spec.end) {
        RepeatEnd.NONE -> "계속"
        RepeatEnd.COUNT -> if (spec.count > 0) "${spec.count}회" else "계속"
        RepeatEnd.UNTIL -> {
            val dates = dates(startKey, spec.copy(end = RepeatEnd.UNTIL), spec.until, COUNT_CAP + 1)
            when {
                dates.isEmpty() -> "계속"
                dates.size > COUNT_CAP -> "${COUNT_CAP}회+"
                else -> "${dates.size}회"
            }
        }
    }
}
