package com.picklechat.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId

/**
 * 📊 사용량 보드의 규칙 — 값이 없을 때·예전 아이디가 섞였을 때·70/90% 경고 기준을 고정한다.
 * (위젯과 단톡방 화면이 같은 값을 보여 주도록 이 규칙만은 테스트로 묶어 둔다.)
 */
class UsageBoardTest {

    private val seoul: ZoneId = ZoneId.of("Asia/Seoul")

    private fun row(id: String, pct: Int, at: String = "2026-12-16T09:00:00+00:00") =
        UsageRow(id, id, pct, "김진현", at)

    @Test
    fun `표에서 받은 JSON 을 줄로 읽는다`() {
        val json = """
            [{"member_id":"kim_pickle","member_name":"메인피클","usage_pct":65,
              "updated_by":"김진현","updated_at":"2026-12-16T09:20:00.123456+00:00"}]
        """.trimIndent()
        val rows = UsageBoard.parseRows(json)
        assertEquals(1, rows.size)
        assertEquals("kim_pickle", rows[0].memberId)
        assertEquals("메인피클", rows[0].memberName)
        assertEquals(65, rows[0].pct)
        assertEquals("김진현", rows[0].updatedBy)
    }

    @Test
    fun `빈 값과 깨진 JSON 은 빈 목록`() {
        assertEquals(0, UsageBoard.parseRows(null).size)
        assertEquals(0, UsageBoard.parseRows("").size)
        assertEquals(0, UsageBoard.parseRows("[]").size)
        assertEquals(0, UsageBoard.parseRows("not json").size)
        assertEquals(0, UsageBoard.parseRows("""{"member_id":"x"}""").size)
    }

    @Test
    fun `아이디가 빈 줄은 건너뛴다`() {
        val json = """[{"member_id":"","usage_pct":10},{"member_id":"bangul","usage_pct":20}]"""
        val rows = UsageBoard.parseRows(json)
        assertEquals(1, rows.size)
        assertEquals("bangul", rows[0].memberId)
    }

    @Test
    fun `0~100 밖의 값은 잘라 낸다`() {
        assertEquals(0, UsageBoard.parseRows("""[{"member_id":"a","usage_pct":-5}]""")[0].pct)
        assertEquals(100, UsageBoard.parseRows("""[{"member_id":"a","usage_pct":140}]""")[0].pct)
        assertEquals(100, UsageBoard.clampPct(250))
    }

    @Test
    fun `네 칸 순서는 메인피클 방울 서브피클 말랑이`() {
        assertEquals(
            listOf("메인피클", "방울", "서브피클", "말랑이"),
            UsageBoard.SLOTS.map { it.name },
        )
    }

    @Test
    fun `칸 순서대로 값을 놓고 없는 칸은 null`() {
        val merged = UsageBoard.merge(
            listOf(row("malang", 95), row("kim_pickle", 65), row("sub_pickle", 12)),
        )
        assertEquals(listOf(65, null, 12, 95), merged)
    }

    @Test
    fun `예전 아이디 main_pickle 도 메인피클 칸에 들어간다`() {
        assertEquals(listOf(40, null, null, null), UsageBoard.merge(listOf(row("main_pickle", 40))))
    }

    @Test
    fun `정식 아이디와 예전 아이디가 함께 있으면 최근 갱신을 쓴다`() {
        val older = row("main_pickle", 10, "2026-12-16T08:00:00+00:00")
        val newer = row("kim_pickle", 70, "2026-12-16T09:30:00+00:00")
        assertEquals(listOf(70, null, null, null), UsageBoard.merge(listOf(older, newer)))
        assertEquals(listOf(10, null, null, null), UsageBoard.merge(listOf(newer.copy(updatedAt = "2026-12-16T07:00:00+00:00"), older)))
    }

    @Test
    fun `값이 없으면 표시는 -`() {
        assertEquals("—", UsageBoard.pctLabel(null))
        assertEquals("0%", UsageBoard.pctLabel(0))
        assertEquals("65%", UsageBoard.pctLabel(65))
        assertEquals("100%", UsageBoard.pctLabel(120))
    }

    @Test
    fun `70 부터 주황 90 부터 빨강`() {
        assertEquals(0, UsageBoard.level(null))
        assertEquals(0, UsageBoard.level(0))
        assertEquals(0, UsageBoard.level(69))
        assertEquals(1, UsageBoard.level(70))
        assertEquals(1, UsageBoard.level(89))
        assertEquals(2, UsageBoard.level(90))
        assertEquals(2, UsageBoard.level(100))
    }

    @Test
    fun `마지막 갱신을 짧게 적는다`() {
        val now = 1_766_000_000_000L    // 2025-12-16 무렵(값은 고정)
        assertEquals("방금", UsageBoard.agoLabelMillis(now - 10_000L, now))
        assertEquals("12분 전", UsageBoard.agoLabelMillis(now - 12 * 60_000L, now))
        assertEquals("3시간 전", UsageBoard.agoLabelMillis(now - 3 * 3_600_000L, now))
        assertEquals("2일 전", UsageBoard.agoLabelMillis(now - 2 * 86_400_000L, now))
        assertEquals("", UsageBoard.agoLabelMillis(0L, now))
    }

    @Test
    fun `ISO 시각을 읽어 상대 시간과 시각으로 보여 준다`() {
        val iso = "2026-12-16T09:20:00+00:00"
        val now = java.time.OffsetDateTime.parse("2026-12-16T09:30:00+00:00").toInstant().toEpochMilli()
        assertEquals("10분 전", UsageBoard.agoLabel(iso, now, seoul))
        assertEquals("18:20 갱신", UsageBoard.updatedLabel(iso, seoul))
        assertEquals("", UsageBoard.agoLabel(null, now, seoul))
        assertEquals("", UsageBoard.agoLabel("이상한 값", now, seoul))
    }

    @Test
    fun `일주일이 넘으면 날짜로 적는다`() {
        val iso = "2026-12-01T01:00:00+00:00"
        val now = java.time.OffsetDateTime.parse("2026-12-16T09:00:00+00:00").toInstant().toEpochMilli()
        assertEquals("12/1", UsageBoard.agoLabel(iso, now, seoul))
    }

    @Test
    fun `칸에 없는 피클 값은 버린다`() {
        val merged = UsageBoard.merge(listOf(row("gemini", 30)))
        assertEquals(listOf(null, null, null, null), merged)
        assertNull(merged.firstOrNull { it != null })
    }

    @Test
    fun `칸마다 마지막 기록 시각도 같이 준다`() {
        val cells = UsageBoard.cells(
            listOf(
                row("kim_pickle", 65, "2026-12-16T09:20:00+00:00"),
                row("bangul", 88, "2026-12-16T09:10:00+00:00"),
            ),
        )
        assertEquals(4, cells.size)
        assertEquals(65, cells[0]?.pct)
        assertEquals("2026-12-16T09:20:00+00:00", cells[0]?.updatedAt)
        assertEquals(88, cells[1]?.pct)
        assertNull(cells[2])
        assertNull(cells[3])
    }

    @Test
    fun `링 각도는 %에 비례한다`() {
        assertEquals(0f, UsageBoard.sweepDegrees(null), 0.001f)
        assertEquals(0f, UsageBoard.sweepDegrees(0), 0.001f)
        assertEquals(180f, UsageBoard.sweepDegrees(50), 0.001f)
        assertEquals(360f, UsageBoard.sweepDegrees(100), 0.001f)
        assertEquals(360f, UsageBoard.sweepDegrees(120), 0.001f)
    }
}
