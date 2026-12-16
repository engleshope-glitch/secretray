package com.calendarmanager.calendar.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * 천문 계산 — 한국천문연구원(KASI) 월력요항과 같은 정의로
 *   ① 삭(朔, 새 달) 시각  ② 태양의 겉보기 황경(24절기)
 * 을 계산한다. 정밀도는 1950~2050년 범위에서 날짜 판정에 충분하다.
 *
 * `deliverables/desktop-calendar` (C#) 의 `Astro.cs` 를 그대로 옮겼다 — 두 앱이 같은 값을 쓴다.
 */
internal object Astro {

    const val J2000 = 2451545.0

    fun julianFromUtc(utc: LocalDateTime): Double {
        var y = utc.year
        var m = utc.monthValue
        val d = utc.dayOfMonth +
            (utc.hour + utc.minute / 60.0 + (utc.second + utc.nano / 1_000_000_000.0) / 60.0) / 24.0
        if (m <= 2) {
            y -= 1
            m += 12
        }
        val a = floor(y / 100.0)
        val b = 2 - a + floor(a / 4.0)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + d + b - 1524.5
    }

    fun utcFromJulian(jd: Double): LocalDateTime {
        val z = floor(jd + 0.5)
        val f = jd + 0.5 - z
        var a = z
        if (z >= 2299161) {
            val alpha = floor((z - 1867216.25) / 36524.25)
            a = z + 1 + alpha - floor(alpha / 4.0)
        }
        val b = a + 1524
        val c = floor((b - 122.1) / 365.25)
        val d = floor(365.25 * c)
        val e = floor((b - d) / 30.6001)
        val day = b - d - floor(30.6001 * e) + f
        val month = if (e < 14) e - 1 else e - 13
        val year = if (month > 2) c - 4716 else c - 4715
        val dayInt = floor(day).toInt()
        val frac = day - dayInt
        val nanos = (frac * 86_400_000_000_000.0).roundToLong()
        return LocalDateTime.of(year.toInt(), month.toInt(), dayInt, 0, 0).plusNanos(nanos)
    }

    /** ΔT(초) — 2005~2050년 근사식. */
    fun deltaTSeconds(year: Double): Double {
        val t = year - 2000.0
        return if (t in -5.0..60.0) 62.92 + 0.32217 * t + 0.005589 * t * t
        else 63.86 + 0.33 * t - 0.005 * t * t
    }

    private fun rad(deg: Double): Double = Math.toRadians(deg)

    fun norm360(deg: Double): Double {
        val v = deg % 360.0
        return if (v < 0) v + 360.0 else v
    }

    /** 태양의 겉보기 황경(도). jd 는 TT(지구시) 기준 율리우스일. */
    fun sunApparentLongitude(jdTt: Double): Double {
        val t = (jdTt - J2000) / 36525.0
        val l0 = 280.46646 + 36000.76983 * t + 0.0003032 * t * t
        val m = 357.52911 + 35999.05029 * t - 0.0001537 * t * t
        val c = (1.914602 - 0.004817 * t - 0.000014 * t * t) * sin(rad(m)) +
            (0.019993 - 0.000101 * t) * sin(rad(2 * m)) +
            0.000289 * sin(rad(3 * m))
        val trueLong = l0 + c
        val omega = 125.04 - 1934.136 * t
        return norm360(trueLong - 0.00569 - 0.00478 * sin(rad(omega)))
    }

    /** k번째 삭(朔)의 시각(UT 율리우스일). k=0 은 2000-01-06. */
    fun newMoon(k: Double): Double {
        val t = k / 1236.85
        val t2 = t * t
        val t3 = t2 * t
        val t4 = t3 * t

        var jde = 2451550.09766 + 29.530588861 * k + 0.00015437 * t2 - 0.000000150 * t3 + 0.00000000073 * t4
        val e = 1 - 0.002516 * t - 0.0000074 * t2
        val m = 2.5534 + 29.10535670 * k - 0.0000014 * t2 - 0.00000011 * t3
        val mp = 201.5643 + 385.81693528 * k + 0.0107582 * t2 + 0.00001238 * t3 - 0.000000058 * t4
        val f = 160.7108 + 390.67050284 * k - 0.0016118 * t2 - 0.00000227 * t3 + 0.000000011 * t4
        val omega = 124.7746 - 1.56375588 * k + 0.0020672 * t2 + 0.00000215 * t3

        jde += -0.40720 * sin(rad(mp)) +
            0.17241 * e * sin(rad(m)) +
            0.01608 * sin(rad(2 * mp)) +
            0.01039 * sin(rad(2 * f)) +
            0.00739 * e * sin(rad(mp - m)) -
            0.00514 * e * sin(rad(mp + m)) +
            0.00208 * e * e * sin(rad(2 * m)) -
            0.00111 * sin(rad(mp - 2 * f)) -
            0.00057 * sin(rad(mp + 2 * f)) +
            0.00056 * e * sin(rad(2 * mp + m)) -
            0.00042 * sin(rad(3 * mp)) +
            0.00042 * e * sin(rad(m + 2 * f)) +
            0.00038 * e * sin(rad(m - 2 * f)) -
            0.00024 * e * sin(rad(2 * mp - m)) -
            0.00017 * sin(rad(omega)) -
            0.00007 * sin(rad(mp + 2 * m)) +
            0.00004 * sin(rad(2 * mp - 2 * f)) +
            0.00004 * sin(rad(3 * m)) +
            0.00003 * sin(rad(mp + m - 2 * f)) +
            0.00003 * sin(rad(2 * mp + 2 * f)) -
            0.00003 * sin(rad(mp + m + 2 * f)) +
            0.00003 * sin(rad(mp - m + 2 * f)) -
            0.00002 * sin(rad(mp - m - 2 * f)) -
            0.00002 * sin(rad(3 * mp + m)) +
            0.00002 * sin(rad(4 * mp))

        val a = doubleArrayOf(
            299.77 + 0.107408 * k - 0.009173 * t2,
            251.88 + 0.016321 * k,
            251.83 + 26.651886 * k,
            349.42 + 36.412478 * k,
            84.66 + 18.206239 * k,
            141.74 + 53.303771 * k,
            207.14 + 2.453732 * k,
            154.84 + 7.306860 * k,
            34.52 + 27.261239 * k,
            207.19 + 0.121824 * k,
            291.34 + 1.844379 * k,
            161.72 + 24.198154 * k,
            239.56 + 25.513099 * k,
            331.55 + 3.592518 * k,
        )
        val coeff = doubleArrayOf(
            0.000325, 0.000165, 0.000164, 0.000126, 0.000110, 0.000062, 0.000060,
            0.000056, 0.000047, 0.000042, 0.000040, 0.000037, 0.000035, 0.000023,
        )
        for (i in a.indices) jde += coeff[i] * sin(rad(a[i]))

        // TT → UT
        val year = 2000.0 + k * 0.08085
        return jde - deltaTSeconds(year) / 86400.0
    }

    /** 해당 시각이 속한 한국 표준시(KST)의 날짜. */
    fun kstDate(jdUt: Double): LocalDate =
        utcFromJulian(jdUt).plusHours(9).toLocalDate()

    /** 어떤 태양 황경(도)에 도달하는 시각(UT 율리우스일) — 지정한 해 근처에서 찾는다. */
    fun solarLongitudeInstant(targetLongitude: Double, year: Int): Double {
        // 1월 1일 무렵 태양 황경은 약 280°. 목표까지 남은 각도로 첫 추정값을 만든다.
        val jd = julianFromUtc(LocalDateTime.of(year, 1, 1, 0, 0))
        val delta = norm360(targetLongitude - 280.0)
        var guess = jd + delta / 360.0 * 365.2422
        for (i in 0 until 12) {
            val lon = sunApparentLongitude(guess)
            var diff = norm360(targetLongitude - lon)
            if (diff > 180) diff -= 360
            guess += diff / 0.9856473
            if (abs(diff) < 1e-6) break
        }
        return guess
    }
}

/**
 * 한국 음력 ↔ 양력 변환 — 한국천문연구원(KASI) 월력요항과 같은 정의.
 *
 * - 음력 달은 그 달의 삭(새 달)이 드는 한국 표준시(KST) 날짜에 시작한다.
 * - 동지가 든 달이 11월이고, 11월부터 다음 해 11월까지의 달 중
 *   중기(中氣, 태양 황경 30°의 배수)가 하나도 들지 않는 달이 윤달이다.
 *
 * `deliverables/desktop-calendar` 의 `LunarCalendar.cs` 를 그대로 옮겼다.
 */
object LunarCalendar {

    data class LunarMonth(
        val number: Int,
        val isLeap: Boolean,
        val start: LocalDate,
        val nextStart: LocalDate,
    )

    private val cache = HashMap<Int, List<LunarMonth>>()
    private val gate = Any()

    /** 동지(태양 황경 270°)가 드는 KST 날짜. */
    fun winterSolstice(year: Int): LocalDate =
        Astro.kstDate(Astro.solarLongitudeInstant(270.0, year))

    /** date 가 속한 달의 시작(삭) — date 또는 그 이전의 가장 가까운 삭. */
    fun newMoonOnOrBefore(date: LocalDate): LocalDate {
        // 그 날 24시 KST(= 다음 날 0시 KST)의 율리우스일
        val jd = Astro.julianFromUtc(date.atStartOfDay()) - 0.375 + 1.0
        val k = round((jd - 2451550.09766) / 29.530588861)
        var best = Double.NEGATIVE_INFINITY
        for (i in -2..2) {
            val nm = Astro.newMoon(k + i)
            if (nm <= jd && nm > best) best = nm
        }
        if (best == Double.NEGATIVE_INFINITY) best = Astro.newMoon(k - 2)
        return Astro.kstDate(best)
    }

    /** lunarYear 의 11월부터 다음 해 11월 전까지의 달 목록(번호·윤달 여부·시작). */
    fun monthsForYear(lunarYear: Int): List<LunarMonth> {
        synchronized(gate) {
            cache[lunarYear]?.let { return it }

            val winterPrev = winterSolstice(lunarYear - 1)
            val winterThis = winterSolstice(lunarYear)
            val startOf11Prev = newMoonOnOrBefore(winterPrev)
            val startOf11This = newMoonOnOrBefore(winterThis)

            val starts = ArrayList<LocalDate>()
            starts.add(startOf11Prev)
            var cursor = startOf11Prev
            var guard = 0
            while (cursor < startOf11This && guard++ < 20) {
                cursor = nextNewMoon(cursor)
                if (cursor <= starts.last()) break
                starts.add(cursor)
            }
            // 마지막 항목은 다음 해 11월의 시작이다(달 번호 매기기에서 제외).
            val months = ArrayList<LunarMonth>(starts.size)
            var number = 11
            var leapUsed = false
            for (i in 0 until starts.size - 1) {
                val start = starts[i]
                val next = starts[i + 1]
                val hasMajor = containsMajorTerm(start, next)
                var isLeap = false
                if (i > 0 && !hasMajor && !leapUsed) {
                    isLeap = true
                    leapUsed = true
                } else if (i > 0) {
                    number = number % 12 + 1
                }
                months.add(LunarMonth(number, isLeap, start, next))
            }
            cache[lunarYear] = months
            return months
        }
    }

    private fun nextNewMoon(kstDate: LocalDate): LocalDate {
        // kstDate 0시 KST 의 율리우스일
        val jd = Astro.julianFromUtc(kstDate.atStartOfDay()) - 0.375
        val k = round((jd - 2451550.09766) / 29.530588861)
        var best = Double.POSITIVE_INFINITY
        for (i in -1..3) {
            val nm = Astro.newMoon(k + i)
            if (nm > jd + 1.0 && nm < best) best = nm
        }
        return Astro.kstDate(best)
    }

    private fun containsMajorTerm(startInclusive: LocalDate, endExclusive: LocalDate): Boolean {
        var d = startInclusive
        while (d < endExclusive) {
            if (SolarTerms.majorOf(Dates.dateKey(d)) != null) return true
            d = d.plusDays(1)
        }
        return false
    }

    /** 음력 날짜 → 양력 날짜. 그 달에 없는 날(29일까지인 달의 30일)이면 null. */
    fun toSolar(year: Int, month: Int, day: Int, isLeap: Boolean = false): LocalDate? {
        if (month !in 1..12 || day !in 1..30) return null
        for (y in intArrayOf(year - 1, year, year + 1)) {
            val months = runCatching { monthsForYear(y) }.getOrNull() ?: continue
            for (m in months) {
                if (m.number != month || m.isLeap != isLeap) continue
                val solar = m.start.plusDays((day - 1).toLong())
                if (!solar.isBefore(m.nextStart)) {
                    // 그 달에 없는 날(29일까지인 달의 30일) — 같은 해의 달이면 확정, 아니면 다음 해를 더 본다.
                    if (y == year) return null
                    continue
                }
                if (solar.year == year) return solar
                if (y == year) return solar
            }
        }
        return null
    }

    /** 양력 날짜 → 음력 (연, 월, 일, 윤달 여부). */
    data class LunarDate(val year: Int, val month: Int, val day: Int, val isLeap: Boolean)

    fun fromSolar(solar: LocalDate): LunarDate? {
        for (y in solar.year - 1..solar.year + 1) {
            for (m in monthsForYear(y)) {
                if (!solar.isBefore(m.start) && solar.isBefore(m.nextStart)) {
                    return LunarDate(y, m.number, (solar.toEpochDay() - m.start.toEpochDay()).toInt() + 1, m.isLeap)
                }
            }
        }
        return null
    }

    fun formatSolar(d: LocalDate): String = Dates.dateKey(d)
}

/**
 * 24절기 — 태양 황경 15°마다. 절기 이름과 그 날짜를 계산한다.
 *
 * `deliverables/desktop-calendar` 의 `SolarTerms` 를 그대로 옮겼다.
 */
object SolarTerms {

    /** 황경 315°(입춘)부터 15° 간격 24개. */
    val TERMS: List<Pair<Double, String>> = listOf(
        315.0 to "입춘", 330.0 to "우수", 345.0 to "경칩", 0.0 to "춘분", 15.0 to "청명", 30.0 to "곡우",
        45.0 to "입하", 60.0 to "소만", 75.0 to "망종", 90.0 to "하지", 105.0 to "소서", 120.0 to "대서",
        135.0 to "입추", 150.0 to "처서", 165.0 to "백로", 180.0 to "추분", 195.0 to "한로", 210.0 to "상강",
        225.0 to "입동", 240.0 to "소설", 255.0 to "대설", 270.0 to "동지", 285.0 to "소한", 300.0 to "대한",
    )

    private val yearCache = HashMap<Int, Map<String, String>>()
    private val majorCache = HashMap<Int, Map<String, String>>()
    private val gate = Any()

    /** 그 해(1~12월)의 절기 날짜표 — `yyyy-MM-dd` → 절기 이름. */
    fun forYear(year: Int): Map<String, String> {
        synchronized(gate) {
            yearCache[year]?.let { return it }
            val map = LinkedHashMap<String, String>()
            for ((lon, name) in TERMS) {
                val date = Astro.kstDate(Astro.solarLongitudeInstant(lon, year))
                if (date.year != year) continue
                map[Dates.dateKey(date)] = name
            }
            yearCache[year] = map
            return map
        }
    }

    /** 그 해의 중기(중기 = 황경 30°의 배수: 우수·춘분·곡우…). */
    fun majorForYear(year: Int): Map<String, String> {
        synchronized(gate) {
            majorCache[year]?.let { return it }
            val map = LinkedHashMap<String, String>()
            for ((lon, name) in TERMS) {
                if (abs(lon % 30.0) > 0.001) continue
                val date = Astro.kstDate(Astro.solarLongitudeInstant(lon, year))
                if (date.year != year) continue
                map[Dates.dateKey(date)] = name
            }
            majorCache[year] = map
            return map
        }
    }

    /** 그날의 절기 이름(없으면 null). */
    fun of(dateKey: String?): String? {
        val d = Dates.parseDateKey(dateKey) ?: return null
        return forYear(d.year)[dateKey]
    }

    fun majorOf(dateKey: String?): String? {
        val d = Dates.parseDateKey(dateKey) ?: return null
        return majorForYear(d.year)[dateKey]
    }

    /** 그 달(`yyyy-MM`)의 절기 — `yyyy-MM-dd` → 이름. */
    fun forMonth(monthKey: String): Map<String, String> {
        val d = Dates.parseDateKey("$monthKey-01") ?: return emptyMap()
        val prefix = "$monthKey-"
        return forYear(d.year).filterKeys { it.startsWith(prefix) }
    }

    /** 달력 6주(42칸) 안의 절기 — 앞뒤 달로 걸친 칸까지 포함한다. */
    fun forCalendarMonth(monthKey: String): Map<String, String> {
        val cells = Dates.calendarCells(monthKey)
        if (cells.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (cell in cells) {
            of(cell.key)?.let { out[cell.key] = it }
        }
        return out
    }
}

/** 대한민국 공휴일 한 건. */
data class HolidayEntry(val date: String, val name: String, val isSubstitute: Boolean)

/**
 * 대한민국 공휴일(대체공휴일 포함) 계산 — v1.1.7.
 *
 *  - 양력 고정: 신정·삼일절·어린이날·현충일·광복절·개천절·한글날·기독탄신일
 *  - 음력: 설날 연휴(음 1/1 앞뒤), 부처님오신날(음 4/8), 추석 연휴(음 8/15 앞뒤)
 *  - 대체공휴일: 설·추석 연휴가 일요일이거나 다른 공휴일과 겹칠 때, 그리고
 *    삼일절·어린이날·부처님오신날·광복절·개천절·한글날·기독탄신일이 토·일요일이거나
 *    다른 공휴일과 같은 날일 때 그 뒤 첫 번째 평일(공휴일이 아닌 날)로 옮긴다.
 *    신정·현충일은 대체하지 않는다.
 *  - 선거일은 알려진 날짜표를 쓴다(임시공휴일은 자동으로 넣지 않는다).
 *
 * `deliverables/desktop-calendar` 의 `KoreanHolidays.cs` 를 그대로 옮겼다 —
 * 일정수첩(웹)·데스크톱 달력과 같은 공휴일이 나온다.
 */
object KoreanHolidays {

    private val knownElectionDays = listOf(
        "2020-04-15" to "국회의원 선거",
        "2022-03-09" to "대통령 선거",
        "2022-06-01" to "지방 선거",
        "2024-04-10" to "국회의원 선거",
        "2025-06-03" to "대통령 선거",
        "2026-06-03" to "지방 선거",
        "2028-04-12" to "국회의원 선거",
    )

    private val cache = HashMap<Int, List<HolidayEntry>>()
    private val gate = Any()

    /** 그 해의 공휴일 목록(날짜 오름차순). */
    fun forYear(year: Int): List<HolidayEntry> {
        synchronized(gate) {
            cache[year]?.let { return it }

            // 1) 기본 공휴일 — 같은 날짜에 두 이름이 겹칠 수 있으므로 목록으로 모은다.
            val base = ArrayList<Pair<LocalDate, String>>()
            fun add(d: LocalDate, name: String) = base.add(d to name)

            add(LocalDate.of(year, 1, 1), "신정")
            add(LocalDate.of(year, 3, 1), "삼일절")
            add(LocalDate.of(year, 5, 5), "어린이날")
            add(LocalDate.of(year, 6, 6), "현충일")
            add(LocalDate.of(year, 8, 15), "광복절")
            add(LocalDate.of(year, 10, 3), "개천절")
            add(LocalDate.of(year, 10, 9), "한글날")
            add(LocalDate.of(year, 12, 25), "기독탄신일")

            addLunar(base, year, 1, 1, "설날", -1, 1)
            addLunar(base, year, 8, 15, "추석", -1, 1)
            addLunarSingle(base, year, 4, 8, "부처님오신날")

            for ((date, name) in knownElectionDays) {
                val d = Dates.parseDateKey(date) ?: continue
                if (d.year == year) add(d, name)
            }

            // 2) 표시용 표 — 같은 날짜는 먼저 넣은 이름을 쓴다.
            val map = java.util.TreeMap<String, HolidayEntry>()
            for ((date, name) in base.sortedBy { it.first }) {
                val key = Dates.dateKey(date)
                if (!map.containsKey(key)) map[key] = HolidayEntry(key, name, false)
            }

            // 3) 대체공휴일
            addSubstitutes(map, base, year)

            val list = map.values.toList()
            cache[year] = list
            return list
        }
    }

    private fun addLunar(
        list: MutableList<Pair<LocalDate, String>>,
        year: Int,
        month: Int,
        day: Int,
        name: String,
        before: Int,
        after: Int,
    ) {
        val solar = LunarCalendar.toSolar(year, month, day) ?: return
        for (offset in before..after) {
            val d = solar.plusDays(offset.toLong())
            list.add(d to if (offset == 0) name else "$name 연휴")
        }
    }

    private fun addLunarSingle(
        list: MutableList<Pair<LocalDate, String>>,
        year: Int,
        month: Int,
        day: Int,
        name: String,
    ) {
        val solar = LunarCalendar.toSolar(year, month, day) ?: return
        list.add(solar to name)
    }

    private fun addSubstitutes(
        map: java.util.TreeMap<String, HolidayEntry>,
        base: List<Pair<LocalDate, String>>,
        year: Int,
    ) {
        val baseKeys = base.mapTo(HashSet()) { Dates.dateKey(it.first) }

        fun overlapsOther(d: LocalDate, family: String): Boolean =
            base.any { it.first == d && !it.second.startsWith(family) }

        // 설날·추석 연휴 — 일요일이 끼거나 다른 공휴일과 겹치면 연휴 뒤 첫 평일로.
        if (year >= 2014) {
            for ((family, month, day) in listOf(Triple("설날", 1, 1), Triple("추석", 8, 15))) {
                val solar = LunarCalendar.toSolar(year, month, day) ?: continue
                val days = (-1..1).map { solar.plusDays(it.toLong()) }
                val need = days.any { it.dayOfWeek == DayOfWeek.SUNDAY } ||
                    days.any { overlapsOther(it, family) }
                if (!need) continue
                val sub = nextFreeWeekday(map, baseKeys, days.max())
                putSub(map, sub, family)
            }
        }

        // 단일 공휴일 — 토·일요일이거나 같은 날 다른 공휴일이 있으면 다음 평일로.
        val singles = ArrayList<Triple<String, LocalDate, Int>>()
        singles.add(Triple("삼일절", LocalDate.of(year, 3, 1), 2021))
        singles.add(Triple("어린이날", LocalDate.of(year, 5, 5), 2014))
        singles.add(Triple("광복절", LocalDate.of(year, 8, 15), 2021))
        singles.add(Triple("개천절", LocalDate.of(year, 10, 3), 2021))
        singles.add(Triple("한글날", LocalDate.of(year, 10, 9), 2021))
        singles.add(Triple("기독탄신일", LocalDate.of(year, 12, 25), 2023))
        if (year >= 2023) {
            LunarCalendar.toSolar(year, 4, 8)?.let { singles.add(Triple("부처님오신날", it, 2023)) }
        }

        // 같은 날짜에 두 공휴일이 겹치면(예: 2025-05-05 어린이날·부처님오신날) 한 번만 대체한다.
        val groups = singles.filter { year >= it.third }.groupBy { it.second }.toSortedMap()
        for ((date, group) in groups) {
            val names = group.map { it.first }
            val isWeekend = date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY
            val conflict = names.any { overlapsOther(date, it) }
            if (!isWeekend && !conflict) continue
            val sub = nextFreeWeekday(map, baseKeys, date)
            putSub(map, sub, names.joinToString("·"))
        }
    }

    private fun putSub(map: java.util.TreeMap<String, HolidayEntry>, date: LocalDate, name: String) {
        val key = Dates.dateKey(date)
        if (map.containsKey(key)) return
        map[key] = HolidayEntry(key, "$name 대체", true)
    }

    /** date 다음(포함하지 않음) 첫 번째 평일 중 공휴일이 아닌 날. */
    private fun nextFreeWeekday(
        map: java.util.TreeMap<String, HolidayEntry>,
        baseKeys: Set<String>,
        date: LocalDate,
    ): LocalDate {
        var d = date.plusDays(1)
        for (i in 0 until 30) {
            if (d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY) {
                val key = Dates.dateKey(d)
                if (!map.containsKey(key) && !baseKeys.contains(key)) return d
            }
            d = d.plusDays(1)
        }
        return d
    }

    /** 날짜 키 → 공휴일(없으면 null). */
    fun entryOf(dateKey: String?): HolidayEntry? {
        val d = Dates.parseDateKey(dateKey) ?: return null
        return forYear(d.year).firstOrNull { it.date == dateKey }
    }

    /** 날짜 키 → 공휴일 이름(없으면 null). */
    fun nameOf(dateKey: String?): String? = entryOf(dateKey)?.name

    fun isHoliday(dateKey: String?): Boolean = entryOf(dateKey) != null

    /** 그 달(`yyyy-MM`)의 공휴일 — `yyyy-MM-dd` → 이름. */
    fun forMonth(monthKey: String): Map<String, String> {
        val d = Dates.parseDateKey("$monthKey-01") ?: return emptyMap()
        return forYear(d.year)
            .filter { it.date.startsWith("$monthKey-") }
            .associate { it.date to it.name }
    }

    /**
     * 달력 6주(42칸) 안의 공휴일 — 앞뒤 달로 걸친 칸까지 포함한다.
     * 달력·위젯은 이웃 달 날짜도 그리므로 그 칸의 공휴일도 빠짐없이 보여 준다.
     */
    fun forCalendarMonth(monthKey: String): Map<String, String> {
        val cells = Dates.calendarCells(monthKey)
        if (cells.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (cell in cells) {
            nameOf(cell.key)?.let { out[cell.key] = it }
        }
        return out
    }

    /** 좁은 칸(위젯 날짜 칸)에 쓰는 짧은 이름 — `기독탄신일 → 성탄`, `삼일절 대체 → 삼일`. */
    fun shortName(name: String): String {
        val plain = name.removeSuffix(" 대체")
        return SHORT_NAMES[plain] ?: plain.take(3)
    }

    fun shortNameOf(dateKey: String?): String = nameOf(dateKey)?.let { shortName(it) }.orEmpty()

    private val SHORT_NAMES = mapOf(
        "신정" to "신정",
        "삼일절" to "삼일",
        "어린이날" to "어린이",
        "현충일" to "현충",
        "광복절" to "광복",
        "개천절" to "개천",
        "한글날" to "한글",
        "기독탄신일" to "성탄",
        "설날" to "설날",
        "설날 연휴" to "설날",
        "추석" to "추석",
        "추석 연휴" to "추석",
        "부처님오신날" to "부처",
        "국회의원 선거" to "선거",
        "대통령 선거" to "선거",
        "지방 선거" to "선거",
    )
}
