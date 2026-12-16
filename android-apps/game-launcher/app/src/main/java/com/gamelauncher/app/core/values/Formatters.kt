package com.gamelauncher.app.core.values

import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** 화면에 보여 줄 숫자 표기(바이트, 퍼센트, 온도, 시각). 모두 순수 함수. */
object Formatters {

    private val UNITS = arrayOf("B", "KB", "MB", "GB", "TB", "PB")

    /** 예: 1_073_741_824 -> "1.0 GB", 512 -> "512 B", 0 -> "0 B" */
    fun bytes(value: Long): String {
        if (value <= 0L) return "0 B"
        var size = value.toDouble()
        var unit = 0
        while (size >= 1024.0 && unit < UNITS.lastIndex) {
            size /= 1024.0
            unit++
        }
        return if (unit == 0) {
            "${value} B"
        } else {
            // 10 미만은 소수 한 자리, 그 이상은 정수로 보여 준다(예: 9.8 GB, 128 GB).
            if (size < 10.0) {
                String.format(Locale.US, "%.1f %s", size, UNITS[unit])
            } else {
                String.format(Locale.US, "%.0f %s", size, UNITS[unit])
            }
        }
    }

    /** 전체 대비 사용/가용 비율(0~100). 전체가 0 이면 0. */
    fun percent(part: Long, total: Long): Int {
        if (total <= 0L) return 0
        val ratio = part.coerceIn(0L, total) * 100.0 / total
        return ratio.roundToInt().coerceIn(0, 100)
    }

    /** 배터리 온도(0.1℃ 단위 정수) -> "34.5℃". 알 수 없으면 "-". */
    fun batteryTemperature(tenths: Int?): String {
        if (tenths == null || tenths <= INVALID_TEMPERATURE_LIMIT) return "-"
        return String.format(Locale.US, "%.1f℃", tenths / 10.0)
    }

    /** 배터리 잔량 -> "87%". 알 수 없으면 "-". */
    fun batteryPercent(percent: Int?): String = if (percent == null) "-" else "$percent%"

    /** RAM/저장공간처럼 "남음 / 전체"를 한 줄로. */
    fun usedOfTotal(freeBytes: Long, totalBytes: Long): String =
        "${bytes(freeBytes)} 남음 / ${bytes(totalBytes)}"

    /** 타임스탬프 -> "오후 9:05" 형태. 테스트를 위해 시간대를 받는다. */
    fun clockTime(millis: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val calendar = java.util.Calendar.getInstance(zone)
        calendar.timeInMillis = millis
        val hour24 = calendar.get(java.util.Calendar.HOUR_OF_DAY)
        val minute = calendar.get(java.util.Calendar.MINUTE)
        val isPm = hour24 >= 12
        val hour12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        val meridiem = if (isPm) "오후" else "오전"
        return String.format(Locale.US, "%s %d:%02d", meridiem, hour12, minute)
    }

    /** 두 시각의 차이를 사람이 읽는 말로. 1분 미만이면 "방금". */
    fun sinceText(fromMillis: Long, nowMillis: Long): String {
        val diff = nowMillis - fromMillis
        if (diff < 0L) return "방금"
        val minutes = TimeUnit.MILLISECONDS.toMinutes(diff)
        return when {
            minutes < 1 -> "방금"
            minutes < 60 -> "${minutes}분 전"
            minutes < 60 * 24 -> "${minutes / 60}시간 전"
            else -> "${minutes / (60 * 24)}일 전"
        }
    }

    /** 0.1℃ 단위 값이 "알 수 없음"을 뜻하는지. */
    const val INVALID_TEMPERATURE_LIMIT = -1000
}
