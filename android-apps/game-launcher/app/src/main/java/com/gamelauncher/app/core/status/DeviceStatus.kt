package com.gamelauncher.app.core.status

import com.gamelauncher.app.core.values.Formatters
import kotlin.math.roundToInt

/**
 * 상단 카드에 보여 줄 기기 상태.
 * 실제 OS API 값만 담고, 읽지 못한 값은 null 로 두어 "-" 로 표시한다.
 */
data class DeviceStatus(
    val batteryPercent: Int?,
    val batteryTemperatureTenths: Int?,
    val availableRamBytes: Long,
    val totalRamBytes: Long,
    val freeStorageBytes: Long,
    val totalStorageBytes: Long,
    val capturedAtMillis: Long,
) {
    val ramUsedPercent: Int
        get() = Formatters.percent(totalRamBytes - availableRamBytes, totalRamBytes)

    val storageUsedPercent: Int
        get() = Formatters.percent(totalStorageBytes - freeStorageBytes, totalStorageBytes)

    val batteryText: String
        get() = Formatters.batteryPercent(batteryPercent)

    val temperatureText: String
        get() = Formatters.batteryTemperature(batteryTemperatureTenths)

    val ramText: String
        get() = "${Formatters.bytes(availableRamBytes)} 남음 / ${Formatters.bytes(totalRamBytes)}"

    val storageText: String
        get() = Formatters.usedOfTotal(freeStorageBytes, totalStorageBytes)

    /** 배터리 온도 경고 단계(게임 중 발열 안내용). 40℃ 이상이면 뜨거움. */
    val heatLevel: HeatLevel
        get() = when {
            batteryTemperatureTenths == null -> HeatLevel.UNKNOWN
            batteryTemperatureTenths <= Formatters.INVALID_TEMPERATURE_LIMIT -> HeatLevel.UNKNOWN
            batteryTemperatureTenths >= 450 -> HeatLevel.VERY_HOT
            batteryTemperatureTenths >= 400 -> HeatLevel.HOT
            batteryTemperatureTenths >= 350 -> HeatLevel.WARM
            else -> HeatLevel.NORMAL
        }

    enum class HeatLevel { UNKNOWN, NORMAL, WARM, HOT, VERY_HOT }
}

/** 배터리 인텐트의 level/scale 을 퍼센트로 바꾸는 순수 계산. */
object BatteryMath {

    fun percent(level: Int?, scale: Int?): Int? {
        if (level == null || scale == null || scale <= 0 || level < 0) return null
        return (level * 100.0 / scale).roundToInt().coerceIn(0, 100)
    }

    /** EXTRA_TEMPERATURE 는 0.1℃ 단위. 비정상 값은 null. */
    fun celsiusTenths(raw: Int?): Int? {
        if (raw == null) return null
        if (raw <= Formatters.INVALID_TEMPERATURE_LIMIT) return null
        return raw
    }
}
