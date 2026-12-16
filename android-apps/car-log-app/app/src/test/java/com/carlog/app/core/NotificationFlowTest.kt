package com.carlog.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 페이지가 실제로 넘기는 요약 문자열(줄)을 그대로 받아 알림 문구까지 가는지.
 *
 * 이 줄은 `tools/qa_webview.py` 가 진짜 페이지에서 받아 둔 형식이다. 앱은 이 문자열을
 * 저장했다가(WebView 의 localStorage 는 앱 밖에서 읽을 수 없어서) 매일 점검 때 다시 읽는다.
 */
class NotificationFlowTest {

    /** 2026-12-14, 아반떼(19,500km) — 엔진오일은 다음 20,000km·2026-12-01 이라 이미 지났다. */
    private val fromPage = """
        ts	2026-12-14T07:12:55.642Z
        i	vmxmxr3yciydhm	아반떼	m1	엔진오일	🛢️	20000	2026-12-01	19500
        i	vmxmxr3yciydhm	아반떼	m2	에어컨 필터	❄️	34500	2027-12-10	19500
        i	vmxmxr3yciydhm	아반떼	m3	타이어 위치교환	🔄	22000	2027-06-01	19500
    """.trimIndent()

    private val today: LocalDate = LocalDate.of(2026, 12, 14)

    @Test
    fun pageSnapshotBecomesOneDueLine() {
        val snapshot = AlertSnapshotCodec.decode(fromPage)
        assertEquals(3, snapshot.items.size)
        val report = MaintAlert.evaluate(snapshot.items, AlertSettings(), today)
        assertEquals(1, report.due.size)
        assertEquals(0, report.soon.size)
        assertEquals("🚗 교체할 소모품 1개가 있어요", report.title())
        assertEquals("🛢️ 엔진오일 · 아반떼 — 교체 필요 · D+13 지남 · 500km 남음", report.text())
    }

    @Test
    fun wideSettingAlsoCatchesNearItem() {
        val snapshot = AlertSnapshotCodec.decode(fromPage)
        // 에어컨 필터는 1년 뒤, 타이어는 2027-06 → 어느 기준으로도 알리지 않는다.
        val report = MaintAlert.evaluate(snapshot.items, AlertSettings(mode = SoonMode.SOON_30_1000), today)
        assertEquals(1, report.count)
    }

    @Test
    fun sameSnapshotFieldsSurviveStorage() {
        val encoded = AlertSnapshotCodec.encode(AlertSnapshotCodec.decode(fromPage))
        assertEquals(fromPage, encoded)
    }

    @Test
    fun emptySnapshotPostsNothing() {
        val snapshot = AlertSnapshotCodec.decode("ts\t2026-12-14T07:12:55.642Z")
        assertTrue(MaintAlert.evaluate(snapshot.items, AlertSettings(), today).isEmpty)
    }
}
