package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `Gcal.duplicatePlan` — 이미 쌓인 중복 일정을 정리할 때 **무엇을 남기고 무엇을 지울지**.
 *
 * 핵심: 반복 일정은 `localSeries` 회차를 남긴다(반대로 하면 `Series.topUp` 이 지운 회차를 다시 만든다).
 * 구글에서 지울 id 는 회차면 **부모 시리즈 id**, 단일이면 그 일정의 id 다.
 */
class DuplicateCleanupTest {

    private fun remote(
        date: String,
        gid: String,
        master: String = "",
        title: String = "근무",
        secretary: String = "",
        updated: String = "2026-12-04T00:00:00.000Z",
    ) = Gcal.RemoteEvent(
        id = gid,
        title = title,
        memo = "",
        date = date,
        time = "",
        endDate = "",
        allDay = true,
        kind = EventKind.WORK,
        secretaryId = secretary,
        updated = updated,
        recurring = master,
        eventType = "",
    )

    /** 제보 모양: 우리 시리즈(localSeries 회차) + 같은 내용의 구글 사본 두 벌(G2 는 앱이 만든 사본). */
    private fun reportedState() = listOf(
        TestDocs.event(
            id = "ev_master", date = "2026-12-05", title = "근무",
            rrule = "FREQ=WEEKLY;INTERVAL=1;BYDAY=SA", googleEventId = "G1",
        ),
        TestDocs.event(
            id = "ev_occ_1212", date = "2026-12-12", title = "근무", localSeries = true,
            recurring = "ev_master", googleRecurringId = "ev_master",
        ),
        TestDocs.event(
            id = "ev_copy_1212", date = "2026-12-12", title = "근무", createdAt = "2026-12-04T00:00:00.000Z",
            recurring = "G2", googleRecurringId = "G2", googleEventId = "G2_1212",
        ),
        TestDocs.event(
            id = "ev_occ_1219", date = "2026-12-19", title = "근무", localSeries = true,
            recurring = "ev_master", googleRecurringId = "ev_master",
        ),
        TestDocs.event(
            id = "ev_copy_1219", date = "2026-12-19", title = "근무", createdAt = "2026-12-04T00:00:00.000Z",
            recurring = "G2", googleRecurringId = "G2", googleEventId = "G2_1219",
        ),
    )

    @Test
    fun `중복이 없으면 계획이 비어 있다`() {
        val list = listOf(
            TestDocs.event(id = "a", date = "2026-12-12", title = "근무"),
            TestDocs.event(id = "b", date = "2026-12-13", title = "근무"),
        )
        val plan = Gcal.duplicatePlan(list)
        assertTrue(plan.isEmpty)
        assertEquals(0, plan.removeCount)
        assertEquals(emptyList<String>(), plan.googleGids)
    }

    @Test
    fun `반복 일정은 localSeries 회차를 남기고 구글 사본만 지운다`() {
        val plan = Gcal.duplicatePlan(reportedState())
        assertEquals(2, plan.groups.size)
        assertEquals(listOf("ev_copy_1212", "ev_copy_1219"), plan.removeIds)
        assertEquals(listOf("ev_occ_1212", "ev_occ_1219"), plan.keepIds)
        // 회차 사본의 구글 id 는 부모 시리즈(G2) 하나로 모인다
        assertEquals(listOf("G2"), plan.googleGids)
        val group = plan.groups.first()
        assertEquals("근무", group.title)
        assertEquals(EventKind.WORK, group.kind)
        assertEquals("매주", group.period)
        assertTrue(group.series)
        assertEquals("2026-12-12", group.from)
        assertEquals("2026-12-12", group.to)
        assertEquals(2, group.size)
    }

    @Test
    fun `정리 뒤 topUp 이 지운 회차를 다시 만들지 않는다`() {
        val state = reportedState()
        val plan = Gcal.duplicatePlan(state)
        val remove = plan.removeIds.toHashSet()
        val cleaned = state.filterNot { remove.contains(it.id) }
        val topped = Series.topUp(cleaned, now = "2026-12-05T00:00:00.000Z")
        assertEquals("남긴 회차가 다시 2건이 되지 않는다", 1, topped.count { it.date == "2026-12-12" && it.title == "근무" })
        assertEquals(1, topped.count { it.date == "2026-12-19" && it.title == "근무" })
        assertTrue(Gcal.duplicatePlan(topped).isEmpty)
    }

    @Test
    fun `단일 일정은 구글과 연결된 쪽을 남긴다`() {
        val list = listOf(
            TestDocs.event(
                id = "ev_local", date = "2026-12-03", title = "대한알미늄",
                createdAt = "2026-11-01T00:00:00.000Z",
            ),
            TestDocs.event(
                id = "ev_google", date = "2026-12-03", title = "대한알미늄",
                createdAt = "2026-12-01T00:00:00.000Z", googleEventId = "G9",
            ),
        )
        val plan = Gcal.duplicatePlan(list)
        assertEquals(listOf("ev_google"), plan.keepIds)
        assertEquals(listOf("ev_local"), plan.removeIds)
        // 구글과 연결되지 않은 사본은 구글에서 지울 것이 없다
        assertEquals(emptyList<String>(), plan.googleGids)
    }

    @Test
    fun `둘 다 구글과 연결돼 있으면 먼저 만든 쪽을 남기고 나머지 id 를 지운다`() {
        val list = listOf(
            TestDocs.event(
                id = "ev_new", date = "2026-12-03", title = "월급",
                createdAt = "2026-12-02T00:00:00.000Z", googleEventId = "G_new",
            ),
            TestDocs.event(
                id = "ev_old", date = "2026-12-03", title = "월급",
                createdAt = "2026-10-01T00:00:00.000Z", googleEventId = "G_old",
            ),
        )
        val plan = Gcal.duplicatePlan(list)
        assertEquals(listOf("ev_old"), plan.keepIds)
        assertEquals(listOf("G_new"), plan.googleGids)
    }

    @Test
    fun `로컬 시리즈 회차는 구글에서 지울 id 로 쓰지 않는다`() {
        val list = listOf(
            TestDocs.event(
                id = "ev_m", date = "2026-12-05", title = "휴무",
                rrule = "FREQ=WEEKLY;INTERVAL=2;BYDAY=SA", googleEventId = "G1",
            ),
            // 머리가 지워진 고아 회차 + 같은 내용의 평범한 사본
            TestDocs.event(
                id = "ev_orphan", date = "2026-12-12", title = "휴무", localSeries = true,
                recurring = "ev_gone", googleRecurringId = "ev_gone",
            ),
            TestDocs.event(
                id = "ev_plain", date = "2026-12-12", title = "휴무",
                createdAt = "2026-12-02T00:00:00.000Z", googleEventId = "G_plain",
            ),
        )
        val plan = Gcal.duplicatePlan(list)
        assertEquals(listOf("ev_plain"), plan.keepIds)
        assertEquals(listOf("ev_orphan"), plan.removeIds)
        // 고아 회차의 recurring 은 로컬 id(ev_gone)이므로 구글 삭제 대상이 아니다
        assertEquals(emptyList<String>(), plan.googleGids)
    }

    @Test
    fun `시각이나 분류가 다르면 중복으로 보지 않는다`() {
        val list = listOf(
            TestDocs.event(id = "a", date = "2026-12-12", time = "09:00", title = "회의"),
            TestDocs.event(id = "b", date = "2026-12-12", time = "15:00", title = "회의"),
            TestDocs.event(id = "c", date = "2026-12-12", title = "회의", kind = EventKind.PERSONAL),
            TestDocs.event(id = "d", date = "2026-12-12", title = "회의", kind = EventKind.WORK),
        )
        assertTrue(Gcal.duplicatePlan(list).isEmpty)
    }

    @Test
    fun `세 벌이면 한 건만 남기고 둘을 지운다`() {
        val list = listOf(
            TestDocs.event(
                id = "ev_1", date = "2026-12-03", title = "카드결제금",
                createdAt = "2026-10-01T00:00:00.000Z", googleEventId = "G1",
            ),
            TestDocs.event(
                id = "ev_2", date = "2026-12-03", title = "카드결제금",
                createdAt = "2026-11-01T00:00:00.000Z", googleEventId = "G2",
            ),
            TestDocs.event(
                id = "ev_3", date = "2026-12-03", title = "카드결제금",
                createdAt = "2026-12-01T00:00:00.000Z", googleEventId = "G3",
            ),
        )
        val plan = Gcal.duplicatePlan(list)
        assertEquals(1, plan.groups.size)
        assertEquals(listOf("ev_1"), plan.keepIds)
        assertEquals(listOf("ev_2", "ev_3"), plan.removeIds.map { it }.sorted())
        assertEquals(listOf("G2", "G3"), plan.googleGids.sorted())
    }
}
