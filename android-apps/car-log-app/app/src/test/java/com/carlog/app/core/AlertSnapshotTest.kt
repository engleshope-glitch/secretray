package com.carlog.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 페이지 ↔ 앱 사이의 소모품 요약 문자열(줄 단위) 읽고 쓰기. */
class AlertSnapshotTest {

    private val sample = AlertSnapshot(
        updatedAt = "2026-12-14T07:05:00.000Z",
        items = listOf(
            SnapshotItem("v1", "아반떼", "m1", "엔진오일", "🛢️", 20_000, "2027-01-05", 19_500),
            SnapshotItem("v2", "회사차", "m2", "타이어", "🛞", 60_000, null, 55_000),
        ),
    )

    @Test
    fun roundTripKeepsEveryField() {
        val decoded = AlertSnapshotCodec.decode(AlertSnapshotCodec.encode(sample))
        assertEquals(sample.updatedAt, decoded.updatedAt)
        assertEquals(sample.items, decoded.items)
    }

    @Test
    fun encodeUsesTabbedLines() {
        val text = AlertSnapshotCodec.encode(sample)
        val lines = text.split("\n")
        assertEquals("ts\t2026-12-14T07:05:00.000Z", lines[0])
        assertEquals("i\tv1\t아반떼\tm1\t엔진오일\t🛢️\t20000\t2027-01-05\t19500", lines[1])
        assertEquals("i\tv2\t회사차\tm2\t타이어\t🛞\t60000\t\t55000", lines[2])
    }

    @Test
    fun missingNumbersBecomeNull() {
        val decoded = AlertSnapshotCodec.decode("ts\tx\ni\tv1\t아반떼\tm1\t와이퍼\t🌧️\t\t2027-03-01\t10000")
        assertNull(decoded.items[0].nextKm)
        assertEquals("2027-03-01", decoded.items[0].nextDate)
    }

    @Test
    fun tabsInsideNamesAreSanitized() {
        val dirty = AlertSnapshot(
            "x",
            listOf(SnapshotItem("v1", "아반\t떼\n", "m1", "엔진 오일", "🛢️", 20_000, null, 0)),
        )
        val text = AlertSnapshotCodec.encode(dirty)
        assertEquals(2, text.split("\n").size)
        val decoded = AlertSnapshotCodec.decode(text)
        assertEquals("아반 떼", decoded.items[0].vehicleName)
    }

    @Test
    fun malformedLinesAreSkipped() {
        val text = "ts\tx\n" +
            "i\tv1\t아반떼\tm1\t엔진오일\t🛢️\t20000\t\t10000\n" +
            "i\ttoo\tfew\n" +
            "junk\n" +
            "i\tv1\t아반떼\tm3\t\t🔧\t20000\t\t10000\n"
        val decoded = AlertSnapshotCodec.decode(text)
        assertEquals(1, decoded.items.size)
        assertEquals("엔진오일", decoded.items[0].name)
    }

    @Test
    fun emptyInputGivesEmptySnapshot() {
        assertTrue(AlertSnapshotCodec.decode(null).items.isEmpty())
        assertTrue(AlertSnapshotCodec.decode("").items.isEmpty())
        assertEquals("", AlertSnapshotCodec.decode(null).updatedAt)
    }

    @Test
    fun tooManyItemsAreCapped() {
        val many = (1..(AlertSnapshotCodec.MAX_ITEMS + 20)).map {
            SnapshotItem("v1", "아반떼", "m$it", "부품$it", "🔧", 1_000, null, 0)
        }
        val decoded = AlertSnapshotCodec.decode(
            AlertSnapshotCodec.encode(AlertSnapshot("x", many)),
        )
        assertEquals(AlertSnapshotCodec.MAX_ITEMS, decoded.items.size)
    }
}
