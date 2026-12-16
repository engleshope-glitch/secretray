package com.calendarmanager.calendar.core

import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * 일정 알림 — 일정 시작 **몇 분 전**에 알릴지.
 *
 * v1.2.1 부터 알림 선택은 일정 문서(`events[]` 의 `reminder`, 분 단위)에 남겨 클라우드로
 * 다른 기기·웹과 이어지고, 실제 알림은 **이 앱의 로컬 알람**([Alarms]·`AlarmManager`)이 울린다.
 *
 * - 구글 캘린더에는 알림을 올리지 않는다(항상 `reminders.useDefault=false`·`overrides=[]`).
 *   구글에서 받아온 일정의 알림 정보도 문서의 알림을 덮어쓰지 않는다.
 * - `없음` 은 [NONE](-1) 이고, 문서에 값이 없으면 `없음` 이다.
 * - 종일 일정은 그날 **오전 9시**를 일정 시작으로 본다([Alarms.ALL_DAY_HOUR]).
 */
object Reminders {

    /** 알림 없음 — 문서 값이 비었을 때의 기본값. */
    const val NONE = -1

    /** 고를 수 있는 가장 긴 알림(30일 전). */
    const val MAX_MINUTES = Alarms.MAX_BEFORE_MINUTES

    /** 시트에 늘어놓는 선택지(확정 스펙). `1일 전` 은 1440분. */
    val PRESETS: List<Pair<Int, String>> = listOf(
        NONE to "없음",
        0 to "정각",
        10 to "10분 전",
        30 to "30분 전",
        60 to "1시간 전",
        24 * 60 to "1일 전",
    )

    /** 저장·화면에 쓸 값으로 다듬는다(음수는 `없음`, 너무 큰 값은 [MAX_MINUTES]). */
    fun normalize(minutes: Int?): Int {
        val m = minutes ?: return NONE
        if (m < 0) return NONE
        return m.coerceAtMost(MAX_MINUTES)
    }

    /** 알림이 걸려 있는가. */
    fun isSet(minutes: Int): Boolean = minutes >= 0

    /** 고른 값을 그대로 보여 주는 이름(`10분 전`, `2일 전` …). */
    fun label(minutes: Int): String {
        if (!isSet(minutes)) return "없음"
        PRESETS.firstOrNull { it.first == minutes }?.let { return it.second }
        return Alarms.describeBefore(minutes)
    }

    /** 문서의 알림 값 → 이 기기의 로컬 알람 설정. */
    fun setting(minutes: Int): AlarmSetting {
        val m = normalize(minutes)
        return when {
            m < 0 -> AlarmSetting.OFF
            m == 0 -> AlarmSetting(AlarmMode.AT_START)
            else -> AlarmSetting(AlarmMode.BEFORE, m)
        }
    }

    /**
     * v1.2.0 이하에서 기기에만 두던 알람 설정 → 문서에 남길 분 값.
     * (`1일 전 오전 9시`·`날짜·시각 지정`처럼 분으로 표현할 수 없는 설정은 시작 시각에서 거꾸로 센다.)
     */
    fun minutesOf(setting: AlarmSetting, dateKey: String, time: String): Int {
        return when (setting.mode) {
            AlarmMode.NONE -> NONE
            AlarmMode.AT_START -> 0
            AlarmMode.BEFORE -> normalize(setting.beforeMinutes)
            AlarmMode.PREV_DAY_9 -> {
                val start = Alarms.startDateTime(dateKey, time) ?: return NONE
                val date = Dates.parseDateKey(dateKey) ?: return NONE
                val at = LocalDateTime.of(date.minusDays(1), LocalTime.of(Alarms.ALL_DAY_HOUR, 0))
                normalizeBetween(at, start)
            }
            AlarmMode.AT -> {
                val start = Alarms.startDateTime(dateKey, time) ?: return NONE
                val at = Alarms.parseLocalDateTime(setting.atLocal) ?: return NONE
                normalizeBetween(at, start)
            }
        }
    }

    private fun normalizeBetween(from: LocalDateTime, to: LocalDateTime): Int {
        val minutes = Duration.between(from, to).toMinutes()
        return if (minutes <= 0) 0 else normalize(minutes.toInt())
    }
}
