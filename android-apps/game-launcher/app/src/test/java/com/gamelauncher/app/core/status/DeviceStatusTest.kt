package com.gamelauncher.app.core.status

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceStatusTest {

    private fun status(
        battery: Int? = 87,
        temperature: Int? = 345,
        availableRam: Long = 4L * 1024 * 1024 * 1024,
        totalRam: Long = 12L * 1024 * 1024 * 1024,
        freeStorage: Long = 64L * 1024 * 1024 * 1024,
        totalStorage: Long = 256L * 1024 * 1024 * 1024,
    ) = DeviceStatus(
        batteryPercent = battery,
        batteryTemperatureTenths = temperature,
        availableRamBytes = availableRam,
        totalRamBytes = totalRam,
        freeStorageBytes = freeStorage,
        totalStorageBytes = totalStorage,
        capturedAtMillis = 0L,
    )

    @Test
    fun `배터리 level 을 퍼센트로 바꾼다`() {
        assertEquals(87, BatteryMath.percent(87, 100))
        assertEquals(25, BatteryMath.percent(50, 200))
        assertEquals(0, BatteryMath.percent(0, 100))
    }

    @Test
    fun `배터리 값이 이상하면 null`() {
        assertNull(BatteryMath.percent(null, 100))
        assertNull(BatteryMath.percent(50, null))
        assertNull(BatteryMath.percent(50, 0))
        assertNull(BatteryMath.percent(-1, 100))
    }

    @Test
    fun `온도 0_1도 단위를 그대로 쓴다`() {
        assertEquals(345, BatteryMath.celsiusTenths(345))
        assertNull(BatteryMath.celsiusTenths(null))
        assertNull(BatteryMath.celsiusTenths(Int.MIN_VALUE))
        assertNull(BatteryMath.celsiusTenths(-1500))
    }

    @Test
    fun `RAM 사용률`() {
        assertEquals(67, status().ramUsedPercent)
        assertEquals(0, status(availableRam = 0, totalRam = 0).ramUsedPercent)
    }

    @Test
    fun `저장공간 사용률`() {
        assertEquals(75, status().storageUsedPercent)
    }

    @Test
    fun `배터리와 온도 문구`() {
        assertEquals("87%", status().batteryText)
        assertEquals("34.5℃", status().temperatureText)
        assertEquals("-", status(battery = null, temperature = null).temperatureText)
    }

    @Test
    fun `RAM 문구는 남은 양과 전체를 보여 준다`() {
        assertEquals("4.0 GB 남음 / 12 GB", status().ramText)
    }

    @Test
    fun `저장공간 문구`() {
        assertEquals("64 GB 남음 / 256 GB", status().storageText)
    }

    @Test
    fun `온도에 따른 발열 단계`() {
        assertEquals(DeviceStatus.HeatLevel.NORMAL, status(temperature = 300).heatLevel)
        assertEquals(DeviceStatus.HeatLevel.WARM, status(temperature = 350).heatLevel)
        assertEquals(DeviceStatus.HeatLevel.HOT, status(temperature = 400).heatLevel)
        assertEquals(DeviceStatus.HeatLevel.VERY_HOT, status(temperature = 460).heatLevel)
        assertEquals(DeviceStatus.HeatLevel.UNKNOWN, status(temperature = null).heatLevel)
        assertEquals(DeviceStatus.HeatLevel.UNKNOWN, status(temperature = -1000).heatLevel)
    }
}
