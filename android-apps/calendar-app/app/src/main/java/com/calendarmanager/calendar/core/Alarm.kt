package com.calendarmanager.calendar.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 일정 알람 — **언제 울릴지 계산하는 순수 로직**.
 *
 * 안드로이드 `AlarmManager`·`NotificationManager` 는 [AlarmScheduler] 가 맡고,
 * 이 파일은 일정 날짜·시간과 알람 설정만 보고 울릴 시각을 정한다(단위 테스트 대상).
 *
 * - 알람 설정은 일정 문서(`events` 스키마)를 건드리지 않고 기기 저장소에 일정 id 별로 둔다.
 *   (웹·다른 앱과 같은 문서를 그대로 두기 위해서 — [com.calendarmanager.calendar.data.CalendarPrefs])
 * - 종일 일정(`time` 없음)은 **그날 오전 9시**를 일정 시작으로 본다.
 * - 반복 일정은 머리(시리즈 대표)에 설정을 두고, 펼쳐진 회차마다 알람을 계획한다.
 */
enum class AlarmMode {
    /** 알람 없음. */
    NONE,

    /** 정각(일정 시작). 종일 일정이면 그날 오전 9시. */
    AT_START,

    /** 시작 몇 분 전. */
    BEFORE,

    /** 1일 전 오전 9시. */
    PREV_DAY_9,

    /** 직접 고른 날짜·시각(현지 시각). */
    AT,
}

/**
 * 알람 한 건의 설정.
 *
 * @param beforeMinutes [AlarmMode.BEFORE] 일 때 시작 몇 분 전인지(0 이상).
 * @param atLocal [AlarmMode.AT] 일 때의 현지 시각 `yyyy-MM-dd HH:mm`.
 */
data class AlarmSetting(
    val mode: AlarmMode = AlarmMode.NONE,
    val beforeMinutes: Int = 0,
    val atLocal: String = "",
) {
    val enabled: Boolean get() = mode != AlarmMode.NONE

    fun encode(): String = when (mode) {
        AlarmMode.NONE -> ""
        AlarmMode.AT_START -> "start"
        AlarmMode.BEFORE -> "before:" + beforeMinutes.coerceIn(0, Alarms.MAX_BEFORE_MINUTES)
        AlarmMode.PREV_DAY_9 -> "prev9"
        AlarmMode.AT -> "at:" + atLocal
    }

    companion object {
        val OFF = AlarmSetting()

        fun decode(raw: String?): AlarmSetting {
            val s = raw?.trim().orEmpty()
            if (s.isEmpty()) return OFF
            return when {
                s == "start" -> AlarmSetting(AlarmMode.AT_START)
                s == "prev9" -> AlarmSetting(AlarmMode.PREV_DAY_9)
                s.startsWith("before:") -> {
                    val n = s.removePrefix("before:").toIntOrNull()
                        ?: return OFF
                    if (n < 0) OFF else AlarmSetting(AlarmMode.BEFORE, n.coerceAtMost(Alarms.MAX_BEFORE_MINUTES))
                }
                s.startsWith("at:") -> {
                    val at = s.removePrefix("at:")
                    if (Alarms.parseLocalDateTime(at) == null) OFF else AlarmSetting(AlarmMode.AT, atLocal = at)
                }
                else -> OFF
            }
        }
    }
}

/** 계획된 알람 한 건 — 이 시각에 이 일정 알림을 띄운다. */
data class PlannedAlarm(
    /** 알림을 눌러 열 일정(회차) id. */
    val eventId: String,
    /** 알람 설정을 가진 일정 id(반복이면 머리). */
    val settingId: String,
    val title: String,
    val kind: EventKind,
    /** 울릴 시각(epoch millis). */
    val triggerAt: Long,
    val eventDate: String,
    val eventTime: String,
    val isToday: Boolean = false,
)

object Alarms {

    /** 직접 지정 알람이 거슬러 올라갈 수 있는 최대 (30일 전). */
    const val MAX_BEFORE_MINUTES = 30 * 24 * 60

    /** 한 번에 걸어 두는 알람 수 상한(AlarmManager·배터리 보호). */
    const val MAX = 100

    /** 지금부터 며칠 앞까지 알람을 걸어 두는가. 알람이 울릴 때마다 다시 계획한다. */
    const val HORIZON_DAYS = 60

    /** 종일 일정의 기준 시각(오전 9시). */
    const val ALL_DAY_HOUR = 9

    private const val DAY_MS = 24L * 60L * 60L * 1000L

    private val LOCAL_DATE_TIME: DateTimeFormatter =
        DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", Locale.US)

    /** 직접 지정 목록에 보여 주는 프리셋(직접 지정은 따로). */
    val PRESETS: List<Pair<String, AlarmSetting>> = listOf(
        "없음" to AlarmSetting.OFF,
        "정각" to AlarmSetting(AlarmMode.AT_START),
        "10분 전" to AlarmSetting(AlarmMode.BEFORE, 10),
        "30분 전" to AlarmSetting(AlarmMode.BEFORE, 30),
        "1시간 전" to AlarmSetting(AlarmMode.BEFORE, 60),
        "1일 전 정시" to AlarmSetting(AlarmMode.BEFORE, 24 * 60),
        "1일 전 오전 9시" to AlarmSetting(AlarmMode.PREV_DAY_9),
    )

    /** 설정에 붙는 짧은 이름(`30분 전`, `직접 지정` 등). */
    fun label(setting: AlarmSetting): String {
        val preset = PRESETS.firstOrNull { it.second == setting }
        if (preset != null) return preset.first
        return when (setting.mode) {
            AlarmMode.NONE -> "없음"
            AlarmMode.AT_START -> "정각"
            AlarmMode.BEFORE -> describeBefore(setting.beforeMinutes)
            AlarmMode.PREV_DAY_9 -> "1일 전 오전 9시"
            AlarmMode.AT -> "직접 지정"
        }
    }

    /** `2일 전`, `1시간 30분 전`, `45분 전` */
    fun describeBefore(minutes: Int): String {
        if (minutes <= 0) return "정각"
        val days = minutes / (24 * 60)
        val hours = (minutes % (24 * 60)) / 60
        val mins = minutes % 60
        val parts = ArrayList<String>(3)
        if (days > 0) parts.add("${days}일")
        if (hours > 0) parts.add("${hours}시간")
        if (mins > 0) parts.add("${mins}분")
        return if (parts.isEmpty()) "정각" else parts.joinToString(" ") + " 전"
    }

    fun parseLocalDateTime(raw: String?): LocalDateTime? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        return runCatching { LocalDateTime.parse(s, LOCAL_DATE_TIME) }.getOrNull()
    }

    fun formatLocalDateTime(value: LocalDateTime): String = LOCAL_DATE_TIME.format(value)

    /** 일정의 기준 시작 시각 — 종일 일정은 그날 오전 9시. */
    fun startDateTime(dateKey: String, time: String): LocalDateTime? {
        val date = Dates.parseDateKey(dateKey) ?: return null
        val t = Dates.parseTime(time) ?: LocalTime.of(ALL_DAY_HOUR, 0)
        return LocalDateTime.of(date, t)
    }

    /**
     * 알람이 울릴 시각(epoch millis). 설정이 없거나 계산할 수 없으면 null.
     * 이미 지난 시각이어도 그대로 돌려준다(걸러내는 것은 [plan] 의 몫).
     */
    fun triggerAt(
        setting: AlarmSetting,
        dateKey: String,
        time: String,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        if (!setting.enabled) return null
        if (setting.mode == AlarmMode.AT) {
            val at = parseLocalDateTime(setting.atLocal) ?: return null
            return at.atZone(zone).toInstant().toEpochMilli()
        }
        val start = startDateTime(dateKey, time) ?: return null
        val local = when (setting.mode) {
            AlarmMode.AT_START -> start
            AlarmMode.BEFORE -> start.minusMinutes(setting.beforeMinutes.coerceAtLeast(0).toLong())
            AlarmMode.PREV_DAY_9 -> {
                val date = Dates.parseDateKey(dateKey) ?: return null
                LocalDateTime.of(date.minusDays(1), LocalTime.of(ALL_DAY_HOUR, 0))
            }
            AlarmMode.NONE, AlarmMode.AT -> return null
        }
        return local.atZone(zone).toInstant().toEpochMilli()
    }

    /** `12.03 (목) 오전 9:00` — 알람 시각 표기. */
    fun formatTrigger(triggerAt: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val d = Instant.ofEpochMilli(triggerAt).atZone(zone)
        val dateKey = Dates.dateKey(d.toLocalDate())
        val hm = Dates.timeKey(d.hour, d.minute)
        return Dates.formatShortDay(dateKey) + " " + Dates.formatTime(hm)
    }

    /**
     * 알람을 걸어 둘 목록을 고른다.
     *
     * - 완료(`done`)한 일정은 울리지 않는다.
     * - 알림은 일정 문서의 `reminder`(분)를 따르고, 값이 없는 옛 일정은 기기에 둔
     *   알람 설정(v1.2.0 이하)을 따릅니다.
     * - 회차는 시리즈 머리의 알림을 따라간다.
     * - 지금보다 뒤, [horizonDays] 안쪽만 고른다. 가까운 순서로 [max] 건까지.
     */
    fun plan(
        events: List<Event>,
        settings: Map<String, AlarmSetting>,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        horizonDays: Int = HORIZON_DAYS,
        max: Int = MAX,
        todayKey: String? = null,
    ): List<PlannedAlarm> {
        if (max <= 0) return emptyList()
        val today = todayKey ?: Dates.dateKey(Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate())
        val until = nowMillis + horizonDays.coerceAtLeast(0) * DAY_MS
        val seriesReminder = seriesReminders(events)
        val out = ArrayList<PlannedAlarm>()
        for (e in events) {
            if (e.done || e.date.isEmpty()) continue
            val key = e.seriesKey
            val setting = settingOf(e, settings, seriesReminder) ?: continue
            if (!setting.enabled) continue
            val at = triggerAt(setting, e.date, e.time, zone) ?: continue
            if (at <= nowMillis || at > until) continue
            out.add(
                PlannedAlarm(
                    eventId = e.id,
                    settingId = ownerId(e, settings, seriesReminder),
                    title = e.title,
                    kind = e.kind,
                    triggerAt = at,
                    eventDate = e.date,
                    eventTime = e.time,
                    isToday = e.date == today,
                ),
            )
        }
        return out.sortedWith(compareBy<PlannedAlarm> { it.triggerAt }.thenBy { it.eventId }).take(max)
    }

    /**
     * 일정 한 건에 걸린 알람 설정. 없으면 null.
     *
     * 1) 문서의 `reminder`(분) — 일정 자체, 없으면 시리즈 머리
     * 2) v1.2.0 이하에서 기기에만 두던 알람 설정([settings], 일정 id → 시리즈 키)
     */
    fun settingOf(
        event: Event,
        settings: Map<String, AlarmSetting>,
        seriesReminder: Map<String, Int> = emptyMap(),
    ): AlarmSetting? {
        val own = ownReminder(event, seriesReminder)
        if (own >= 0) return Reminders.setting(own)
        val key = event.seriesKey
        val direct = settings[event.id]
        if (direct != null && direct.enabled) return direct
        if (key.isNotEmpty()) return settings[key]
        return null
    }

    /** 알림을 가진 일정 id — 회차면 시리즈 머리(반복)·자기 id 순서. */
    fun ownerId(
        event: Event,
        settings: Map<String, AlarmSetting>,
        seriesReminder: Map<String, Int> = emptyMap(),
    ): String {
        val key = event.seriesKey
        return when {
            event.reminder >= 0 -> event.id
            key.isNotEmpty() && seriesReminder.containsKey(key) -> key
            settings[event.id] != null -> event.id
            else -> key.ifEmpty { event.id }
        }
    }

    /** 일정에 적용할 알림 분 — 일정 자체 값, 없으면 시리즈 머리 값, 그것도 없으면 [Reminders.NONE]. */
    fun ownReminder(event: Event, seriesReminder: Map<String, Int> = emptyMap()): Int {
        if (event.reminder >= 0) return event.reminder
        val key = event.seriesKey
        if (key.isNotEmpty()) seriesReminder[key]?.let { return it }
        return Reminders.NONE
    }

    /** 시리즈 머리(rrule 이 있는 일정)의 알림 분 — 회차가 머리 설정을 따라가게. */
    fun seriesReminders(events: List<Event>): Map<String, Int> {
        val out = HashMap<String, Int>()
        for (e in events) {
            if (e.rrule.isNotEmpty() && e.reminder >= 0) out[e.id] = e.reminder
        }
        return out
    }

    /** 알람 하나를 가리키는 안정적인 PendingIntent 요청 번호. */
    fun requestCode(eventId: String, triggerAt: Long): Int {
        val minute = (triggerAt / 60_000L).toInt()
        return (eventId.hashCode() * 31 + minute) and 0x3FFFFFFF
    }

    fun requestCode(alarm: PlannedAlarm): Int = requestCode(alarm.eventId, alarm.triggerAt)

    /**
     * 알림 본문 — `오후 2:30 · 업무` (종일이면 `종일 · 업무`).
     * 알림 제목은 일정 제목, 본문에 시간·분류를 보여 준다.
     * [categoryName] 은 분류 이름(사용자가 만든 분류까지) — 비면 id 를 그대로 쓴다.
     */
    fun notificationText(eventTime: String, categoryName: String): String {
        val time = if (eventTime.isEmpty()) "종일" else Dates.formatTime(eventTime)
        return "$time · $categoryName"
    }
}
