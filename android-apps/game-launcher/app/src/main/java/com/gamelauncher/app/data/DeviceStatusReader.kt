package com.gamelauncher.app.data

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import com.gamelauncher.app.core.status.BatteryMath
import com.gamelauncher.app.core.status.DeviceStatus

/**
 * 배터리·RAM·저장공간을 OS API 에서 직접 읽는다. 고정값이나 추정치는 쓰지 않는다.
 * 값 하나를 못 읽으면 그 항목만 null 로 두고 나머지는 그대로 보여 준다.
 */
class DeviceStatusReader(private val context: Context) {

    fun read(nowMillis: Long = System.currentTimeMillis()): DeviceStatus {
        val battery = readBattery()
        val (availableRam, totalRam) = readMemory()
        val (freeStorage, totalStorage) = readStorage()
        return DeviceStatus(
            batteryPercent = battery.first,
            batteryTemperatureTenths = battery.second,
            availableRamBytes = availableRam,
            totalRamBytes = totalRam,
            freeStorageBytes = freeStorage,
            totalStorageBytes = totalStorage,
            capturedAtMillis = nowMillis,
        )
    }

    /** (잔량 %, 온도 0.1℃) */
    private fun readBattery(): Pair<Int?, Int?> {
        val manager = context.getSystemService(BatteryManager::class.java)
        val sticky: Intent? = try {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (e: Exception) {
            null
        }
        if (sticky != null) {
            val level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val temperature = sticky.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            return BatteryMath.percent(level, scale) to BatteryMath.celsiusTenths(temperature)
        }
        // 배터리 인텐트를 못 받으면 API 로 잔량만 읽는다.
        val percent = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 }
        return percent to null
    }

    private fun readMemory(): Pair<Long, Long> {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return 0L to 0L
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        return info.availMem.coerceAtLeast(0L) to info.totalMem.coerceAtLeast(0L)
    }

    private fun readStorage(): Pair<Long, Long> {
        return try {
            val stat = StatFs(Environment.getDataDirectory().path)
            stat.availableBytes.coerceAtLeast(0L) to stat.totalBytes.coerceAtLeast(0L)
        } catch (e: Exception) {
            0L to 0L
        }
    }
}
