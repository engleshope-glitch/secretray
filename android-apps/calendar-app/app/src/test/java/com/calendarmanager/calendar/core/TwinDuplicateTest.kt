package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 구글에 같은 시리즈가 두 벌(쌍둥이) 있을 때 pull 이 회차마다 사본을 만드는지 확인하는 테스트.
 * (2026-12-05 김진현 님 제보: 근무·휴무·월급·카드결제금이 위젯에서 2개씩)
 *
 * v1.2.3(F1)에서 **사본을 만들지 않도록** 뒤집었다 — v1.2.2 에서는 `G2_1212`·`G2_1219` 를 만들었다.
 */
class TwinDuplicateTest {

    private fun remote(date: String, gid: String, master: String, secretary: String = "ev_master") = Gcal.RemoteEvent(
        id = gid,
        title = "근무",
        memo = "",
        date = date,
        time = "",
        endDate = "",
        allDay = true,
        kind = EventKind.WORK,
        secretaryId = secretary,
        updated = "2026-12-04T00:00:00.000Z",
        recurring = master,
        eventType = "",
    )

    private fun local() = listOf(
        TestDocs.event(
            id = "ev_master", date = "2026-12-05", title = "근무",
            rrule = "FREQ=WEEKLY;INTERVAL=1;BYDAY=SA", googleEventId = "G1",
            googleRruleSig = "FREQ=WEEKLY;INTERVAL=1;BYDAY=SA",
            googleUpdated = "2026-12-04T00:00:00.000Z",
        ),
        TestDocs.event(
            id = "ev_occ_1212", date = "2026-12-12", title = "근무", localSeries = true,
            recurring = "ev_master", googleRecurringId = "ev_master",
        ),
        TestDocs.event(
            id = "ev_occ_1219", date = "2026-12-19", title = "근무", localSeries = true,
            recurring = "ev_master", googleRecurringId = "ev_master",
        ),
    )

    @Test
    fun `구글 시리즈가 하나면 회차 사본을 만들지 않는다`() {
        val rows = listOf(
            remote("2026-12-12", "G1_1212", "G1"),
            remote("2026-12-19", "G1_1219", "G1"),
        )
        val plan = Gcal.plan(local(), rows, emptySet(), todayKey = "2026-12-05")
        assertEquals(emptyList<Gcal.RemoteEvent>(), plan.creates)
    }

    @Test
    fun `구글에 같은 시리즈가 두 벌이어도 회차 사본을 만들지 않는다`() {
        val rows = listOf(
            remote("2026-12-12", "G1_1212", "G1"),
            remote("2026-12-19", "G1_1219", "G1"),
            remote("2026-12-12", "G2_1212", "G2"),
            remote("2026-12-19", "G2_1219", "G2"),
        )
        val plan = Gcal.plan(local(), rows, emptySet(), todayKey = "2026-12-05")
        // v1.2.3: 두 번째 벌(G2) 회차는 로컬에 같은 날·같은 제목이 이미 있으므로 사본을 만들지 않는다.
        assertEquals(emptyList<Gcal.RemoteEvent>(), plan.creates)
        assertEquals(listOf("G2_1212", "G2_1219"), plan.twins)

        val (applied, result) = Gcal.applyPlan(local(), plan)
        assertEquals(0, result.created)
        val on1212 = applied.filter { it.date == "2026-12-12" && it.title == "근무" }
        assertEquals("2026-12-12 에 근무가 한 건", 1, on1212.size)
        assertTrue(on1212.single().localSeries)
    }

    @Test
    fun `쌍둥이가 있어도 여러 번 동기화하면 그대로 한 건이다`() {
        val rows = listOf(
            remote("2026-12-12", "G1_1212", "G1"),
            remote("2026-12-19", "G1_1219", "G1"),
            remote("2026-12-12", "G2_1212", "G2"),
            remote("2026-12-19", "G2_1219", "G2"),
        )
        val first = Gcal.plan(local(), rows, emptySet(), todayKey = "2026-12-05")
        val (applied, _) = Gcal.applyPlan(local(), first)
        val second = Gcal.plan(applied, rows, emptySet(), todayKey = "2026-12-05")
        assertEquals(emptyList<Gcal.RemoteEvent>(), second.creates)
        assertEquals(emptyList<String>(), second.deletes)
        assertEquals(3, applied.size)
    }

    @Test
    fun `쌍둥이 단일 일정도 사본을 만들지 않는다`() {
        val local = listOf(
            TestDocs.event(
                id = "ev_al", date = "2026-12-03", title = "대한알미늄",
                googleEventId = "G1", googleUpdated = "2026-12-01T00:00:00.000Z",
            ),
        )
        val rows = listOf(
            Gcal.RemoteEvent(
                id = "G1", title = "대한알미늄", memo = "", date = "2026-12-03", time = "", endDate = "",
                allDay = true, kind = EventKind.WORK, secretaryId = "ev_al",
                updated = "2026-12-01T00:00:00.000Z", recurring = "", eventType = "",
            ),
            Gcal.RemoteEvent(
                id = "G2", title = "대한알미늄", memo = "한쪽만 메모", date = "2026-12-03", time = "",
                endDate = "", allDay = true, kind = EventKind.WORK, secretaryId = "",
                updated = "2026-12-02T00:00:00.000Z", recurring = "", eventType = "",
            ),
        )
        val plan = Gcal.plan(local, rows, emptySet(), todayKey = "2026-12-05")
        assertEquals(emptyList<Gcal.RemoteEvent>(), plan.creates)
        assertEquals(listOf("G2"), plan.twins)
    }

    @Test
    fun `같은 날이라도 제목이나 분류가 다르면 진짜 새 일정을 만든다`() {
        val local = listOf(TestDocs.event(id = "ev_a", date = "2026-12-05", title = "근무"))
        val otherTitle = Gcal.RemoteEvent(
            id = "G_new1", title = "휴무", memo = "", date = "2026-12-05", time = "", endDate = "",
            allDay = true, kind = EventKind.WORK, secretaryId = "", updated = "", recurring = "", eventType = "",
        )
        val otherKind = otherTitle.copy(id = "G_new2", title = "근무", kind = EventKind.PERSONAL)
        val plan = Gcal.plan(local, listOf(otherTitle, otherKind), emptySet(), todayKey = "2026-12-05")
        assertEquals(listOf("G_new1", "G_new2"), plan.creates.map { it.id })
        assertTrue(plan.twins.isEmpty())
    }

    @Test
    fun `twinKey 는 메모를 보지 않는다`() {
        val a = TestDocs.event(id = "ev_1", date = "2026-12-12", title = "근무", memo = "")
        val b = TestDocs.event(id = "ev_2", date = "2026-12-12", title = "근무", memo = "한쪽만 메모가 있음")
        assertEquals(Gcal.twinKey(a), Gcal.twinKey(b))
        assertEquals(
            Gcal.twinKey(a),
            Gcal.RemoteEvent(
                id = "G", title = "근무", memo = "다른 메모", date = "2026-12-12", time = "", endDate = "",
                allDay = true, kind = EventKind.WORK, secretaryId = "", updated = "", recurring = "", eventType = "",
            ).let { Gcal.twinKey(it) },
        )
        // 시각이 다르면 다른 일정이다.
        val timed = TestDocs.event(id = "ev_3", date = "2026-12-12", time = "09:00", title = "근무")
        assertTrue(Gcal.twinKey(timed) != Gcal.twinKey(a))
    }

    @Test
    fun `정리로 지운 구글 사본은 다음 동기화에도 다시 들어오지 않는다`() {
        val rows = listOf(
            Gcal.RemoteEvent(
                id = "G2_1205", title = "근무", memo = "", date = "2026-12-05", time = "", endDate = "",
                allDay = true, kind = EventKind.WORK, secretaryId = "", updated = "",
                recurring = "G2", eventType = "",
            ),
        )
        // 로컬 동일 일정이 없어진 상태에서도 tombstone 이 있으면 사본을 만들지 않는다.
        val plain = Gcal.plan(emptyList(), rows, emptySet(), todayKey = "2026-12-05")
        assertEquals(listOf("G2_1205"), plain.creates.map { it.id })

        val guarded = Gcal.plan(
            emptyList(), rows, emptySet(), todayKey = "2026-12-05",
            ignoredGids = setOf("G2"),
        )
        assertTrue(guarded.creates.isEmpty())
        assertEquals(listOf("G2_1205"), guarded.twins)
    }
}
