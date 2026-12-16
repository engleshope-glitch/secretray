package com.carlog.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 알림 판단 — 웹앱 `maintStatus()` 와 같은 규칙으로
 * "교체 필요 / 임박 / 알릴 것 없음" 을 가르는지.
 */
class MaintAlertTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 14)

    private fun item(
        name: String = "엔진오일",
        nextKm: Int? = null,
        nextDate: String? = null,
        odometer: Int = 10_000,
        vehicleName: String = "아반떼",
    ) = SnapshotItem(
        vehicleId = "v1",
        vehicleName = vehicleName,
        itemId = "m-$name",
        name = name,
        icon = "🛢️",
        nextKm = nextKm,
        nextDate = nextDate,
        odometer = odometer,
    )

    @Test
    fun kmOverdueIsDue() {
        val line = MaintAlert.lineFor(item(nextKm = 10_000, odometer = 10_320), AlertSettings(), today)!!
        assertEquals(AlertStatus.DUE, line.status)
        assertEquals(-320, line.remainKm)
        assertEquals("320km 초과", line.remainText)
        assertEquals("🛢️ 엔진오일 · 아반떼 — 교체 필요 · 320km 초과", line.line)
    }

    @Test
    fun dateOverdueIsDue() {
        val line = MaintAlert.lineFor(item(nextDate = "2026-12-11"), AlertSettings(), today)!!
        assertEquals(AlertStatus.DUE, line.status)
        assertEquals(-3L, line.remainDays)
        assertEquals("D+3 지남", line.remainText)
    }

    @Test
    fun exactlyTodayIsDue() {
        val line = MaintAlert.lineFor(item(nextDate = "2026-12-14"), AlertSettings(), today)!!
        assertEquals(AlertStatus.DUE, line.status)
    }

    @Test
    fun withinSevenDaysIsSoon() {
        val line = MaintAlert.lineFor(item(nextDate = "2026-12-20"), AlertSettings(), today)!!
        assertEquals(AlertStatus.SOON, line.status)
        assertEquals(6L, line.remainDays)
        assertEquals("임박", line.status.label)
    }

    @Test
    fun withinFiveHundredKmIsSoon() {
        val line = MaintAlert.lineFor(item(nextKm = 500, odometer = 0), AlertSettings(), today)!!
        assertEquals(AlertStatus.SOON, line.status)
        assertEquals(500, line.remainKm)
    }

    @Test
    fun dueOnlySettingDropsSoon() {
        val settings = AlertSettings(mode = SoonMode.DUE_ONLY)
        assertNull(MaintAlert.lineFor(item(nextDate = "2026-12-20"), settings, today))
    }

    @Test
    fun wideSettingIncludesThirtyDays() {
        val i = item(nextDate = "2027-01-10") // 27일 남음
        assertNull(MaintAlert.lineFor(i, AlertSettings(mode = SoonMode.SOON_7_500), today))
        assertEquals(AlertStatus.SOON, MaintAlert.lineFor(i, AlertSettings(mode = SoonMode.SOON_30_1000), today)!!.status)
    }

    @Test
    fun farAwayIsSilent() {
        val i = item(nextKm = 20_000, nextDate = "2027-12-01", odometer = 10_000)
        assertNull(MaintAlert.lineFor(i, AlertSettings(mode = SoonMode.SOON_30_1000), today))
    }

    @Test
    fun itemsWithoutNextPointAreIgnored() {
        assertNull(MaintAlert.lineFor(item(nextKm = null, nextDate = null), AlertSettings(), today))
    }

    @Test
    fun evaluateSortsDueFirstAndUrgentFirst() {
        val items = listOf(
            item(name = "와이퍼", nextDate = "2026-12-18"),
            item(name = "엔진오일", nextKm = 500, odometer = 0),
            item(name = "타이어", nextDate = "2026-12-20"),
            item(name = "브레이크", nextDate = "2026-12-05"),
            item(name = "배터리", nextDate = "2029-01-01"),
        )
        val report = MaintAlert.evaluate(items, AlertSettings(mode = SoonMode.SOON_30_1000), today)
        assertEquals(listOf("브레이크"), report.due.map { it.name })
        assertEquals(listOf("와이퍼", "타이어", "엔진오일"), report.soon.map { it.name })
        assertFalse(report.isEmpty)
        assertEquals(4, report.count)
    }

    @Test
    fun emptyReportWhenNothingToSay() {
        val report = MaintAlert.evaluate(emptyList(), AlertSettings(), today)
        assertTrue(report.isEmpty)
        assertEquals("🚗 소모품 점검", report.title())
    }

    @Test
    fun titleAndBigTextStayReadable() {
        val items = (1..8).map { n ->
            SnapshotItem("v1", "아반떼", "m$n", "부품$n", "🔧", 1_000, null, 10_000)
        }
        val report = MaintAlert.evaluate(items, AlertSettings(), today)
        assertEquals("🚗 교체할 소모품 8개가 있어요", report.title())
        assertTrue(report.text().contains("부품1"))
        val lines = report.bigText().split("\n")
        assertEquals(AlertReport.MAX_LINES + 1, lines.size)
        assertEquals("…외 2건", lines.last())
    }

    @Test
    fun thousandsAreGrouped() {
        val line = MaintAlert.lineFor(
            item(nextKm = 1_200, odometer = 13_200),
            AlertSettings(mode = SoonMode.SOON_30_1000),
            today,
        )!!
        assertEquals("12,000km 초과", line.remainText)
    }

    @Test
    fun brokenDateIsIgnored() {
        assertNull(MaintAlert.remainingDays("2026-13-40", today))
        assertNull(MaintAlert.remainingDays("", today))
        assertEquals(0L, MaintAlert.remainingDays("2026-12-14", today))
    }
}
