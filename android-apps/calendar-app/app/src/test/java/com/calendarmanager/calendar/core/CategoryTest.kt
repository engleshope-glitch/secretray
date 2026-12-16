package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 맞춤 분류(v1.1.6) — 추가·수정·삭제, 지울 때 `개인` 이동, tombstone 병합, 동기화 보존. */
class CategoryTest {

    private val now = "2026-12-03T03:00:00.000Z"

    private fun docWith(vararg events: Event, categories: List<EventCategory>? = null): JsonValue.Obj {
        val base = TestDocs.empty()
        var doc = EventDocument.withEvents(base, events.toList(), now)
        if (categories != null) doc = Categories.withCategories(doc, categories, now)
        return doc
    }

    // ------------------------------ 저장 모양 ------------------------------

    @Test
    fun `분류 목록이 없는 문서는 기본 세 분류로 읽는다`() {
        val doc = TestDocs.empty()
        val list = Categories.fromDocument(doc)
        assertEquals(listOf("work", "personal", "anniversary"), list.map { it.id })
        assertEquals(listOf("업무", "개인", "기념일"), list.map { it.name })
        assertFalse(Categories.hasStored(doc))
    }

    @Test
    fun `기본 분류는 이름 이모지 색을 고쳐도 아이디가 그대로다`() {
        val doc = docWith(
            categories = listOf(
                EventCategory("work", "회사", "🏢", CategoryColor.VIOLET, updatedAt = now),
                EventCategory("personal", "개인", "🏠", CategoryColor.GREEN),
                EventCategory("anniversary", "기념일", "🎉", CategoryColor.ROSE),
            ),
        )
        val work = Categories.resolve(Categories.fromDocument(doc), "work")
        assertEquals("회사", work.name)
        assertEquals("🏢", work.emoji)
        assertEquals(CategoryColor.VIOLET, work.color)
    }

    @Test
    fun `분류 추가는 cat_ 아이디로 eventCategories 에 저장되고 다른 영역은 그대로다`() {
        val remote = TestDocs.remote()
        val outcome = CategoryEdits.add(remote, "여행", "✈️", CategoryColor.TEAL, now)
        assertNotNull(outcome)
        val created = outcome!!.live.first { it.id.startsWith("cat_") }
        assertEquals("여행", created.name)
        assertEquals("✈️", created.emoji)
        assertEquals(CategoryColor.TEAL, created.color)

        val stored = outcome.doc.arr(Categories.KEY)!!
        assertTrue(stored.items.any { (it as JsonValue.Obj).string("id") == created.id })
        // 다른 영역은 값·키 순서 그대로
        assertEquals("", EventSync.changedOtherDomains(remote, outcome.doc).joinToString())
        assertEquals(
            EventSync.otherDomainsFingerprint(remote),
            EventSync.otherDomainsFingerprint(outcome.doc),
        )
    }

    @Test
    fun `같은 이름과 빈 이름은 더할 수 없고 최대 개수를 넘지 않는다`() {
        val doc = docWith()
        assertNull(CategoryEdits.add(doc, "  ", "", null, now))
        assertNull(CategoryEdits.add(doc, "업무", "", null, now))
        var current = doc
        for (i in 1..Categories.MAX_CUSTOM) {
            val outcome = CategoryEdits.add(current, "분류$i", "", null, now) ?: error("$i 번째를 더하지 못했어요")
            current = outcome.doc
        }
        assertNull(CategoryEdits.add(current, "하나 더", "", null, now))
        assertEquals(Categories.MAX_CUSTOM, Categories.customCount(Categories.stored(current)))
    }

    @Test
    fun `분류 이름 색 수정은 아이디를 그대로 두어 일정이 남는다`() {
        val doc = CategoryEdits.add(docWith(TestDocs.event(id = "ev_1")), "여행", "✈️", CategoryColor.TEAL, now)!!.doc
        val created = Categories.stored(doc).first { it.id.startsWith("cat_") }
        val event = TestDocs.event(id = "ev_2", kind = EventKind(created.id))
        val withEvent = EventDocument.withEvents(doc, listOf(event), now)

        val outcome = CategoryEdits.update(withEvent, created.id, "출장", "🧳", CategoryColor.AMBER, now)!!
        val updated = outcome.live.first { it.id == created.id }
        assertEquals("출장", updated.name)
        assertEquals("🧳", updated.emoji)
        assertEquals(CategoryColor.AMBER, updated.color)
        assertEquals(created.id, updated.id)
        assertEquals(
            listOf(created.id),
            Events.fromDocument(outcome.doc).map { it.kind.wire },
        )
    }

    @Test
    fun `같은 이름으로 고치는 것은 막고 자기 이름은 그대로 둘 수 있다`() {
        val doc = CategoryEdits.add(docWith(), "여행", "", CategoryColor.TEAL, now)!!.doc
        val created = Categories.stored(doc).first { it.id.startsWith("cat_") }
        assertNull(CategoryEdits.update(doc, created.id, "개인", "", CategoryColor.TEAL, now))
        assertNotNull(CategoryEdits.update(doc, created.id, "여행", "🧳", CategoryColor.VIOLET, now))
    }

    // ------------------------------ 삭제 ------------------------------

    @Test
    fun `분류를 지우면 일정은 개인으로 옮겨지고 tombstone 이 남는다`() {
        val added = CategoryEdits.add(docWith(), "여행", "✈️", CategoryColor.TEAL, now)!!.doc
        val created = Categories.stored(added).first { it.id.startsWith("cat_") }
        val events = listOf(
            TestDocs.event(id = "ev_t1", kind = EventKind(created.id)),
            TestDocs.event(id = "ev_t2", kind = EventKind(created.id)),
            TestDocs.event(id = "ev_w", kind = EventKind.WORK),
        )
        val doc = EventDocument.withEvents(added, events, now)

        val outcome = CategoryEdits.delete(doc, created.id, now)!!
        assertEquals(2, outcome.moved)
        assertEquals(listOf("ev_t1", "ev_t2"), outcome.movedIds)
        assertEquals("여행", outcome.removed?.name)

        val kinds = Events.fromDocument(outcome.doc).associate { it.id to it.kind.wire }
        assertEquals("personal", kinds["ev_t1"])
        assertEquals("personal", kinds["ev_t2"])
        assertEquals("work", kinds["ev_w"])

        // 목록에서는 빠지지만 tombstone 은 남는다
        assertNull(Categories.find(outcome.live, created.id))
        val tomb = Categories.tombstones(Categories.stored(outcome.doc)).first { it.id == created.id }
        assertTrue(tomb.deleted)
    }

    @Test
    fun `기본 세 분류는 지울 수 없다`() {
        val doc = docWith(TestDocs.event(id = "ev_1"))
        assertNull(CategoryEdits.delete(doc, Categories.WORK, now))
        assertNull(CategoryEdits.delete(doc, Categories.PERSONAL, now))
        assertNull(CategoryEdits.delete(doc, Categories.ANNIVERSARY, now))
    }

    @Test
    fun `지운 분류가 다른 기기의 예전 목록에서 되살아나지 않는다`() {
        // 이 기기: 여행 분류를 지워 tombstone 만 남긴 상태
        val remoteWithCategory = CategoryEdits.add(docWith(), "여행", "✈️", CategoryColor.TEAL, "2026-12-01T00:00:00.000Z")!!.doc
        val created = Categories.stored(remoteWithCategory).first { it.id.startsWith("cat_") }
        val localDeleted = CategoryEdits.delete(remoteWithCategory, created.id, now)!!.doc

        // 다른 기기가 지우기 전 목록을 그대로 올린 상황(더 이른 updatedAt)
        val merged = Categories.merge(Categories.stored(localDeleted), Categories.stored(remoteWithCategory))
        assertNull(Categories.find(merged, created.id))
        assertTrue(Categories.tombstones(merged).any { it.id == created.id })
    }

    @Test
    fun `여러 기기의 분류를 합치면 지운 표시가 이기고 새 분류가 더해진다`() {
        val remoteDoc = CategoryEdits.add(docWith(), "여행", "✈️", CategoryColor.TEAL, "2026-12-01T00:00:00.000Z")!!.doc
        val localDoc = CategoryEdits.add(docWith(), "공부", "📚", CategoryColor.VIOLET, "2026-12-02T00:00:00.000Z")!!.doc
        val merged = Categories.mergeDocuments(localDoc, remoteDoc)
        val names = merged.filter { !it.deleted }.map { it.name }
        assertTrue(names.containsAll(listOf("업무", "개인", "기념일", "여행", "공부")))
    }

    @Test
    fun `구버전 문서에 eventCategories 가 없으면 이 기기 목록을 지우지 않는다`() {
        val localDoc = CategoryEdits.add(docWith(), "여행", "✈️", CategoryColor.TEAL, now)!!.doc
        val legacy = TestDocs.empty() // eventCategories 키가 아예 없는 예전 저장분
        assertFalse(Categories.hasStored(legacy))

        val adopted = EventSync.adoptRemote(legacy, localDoc)
        val names = Categories.fromDocument(adopted).map { it.name }
        assertTrue(names.contains("여행"))

        val upload = EventSync.buildUpload(localDoc, legacy, now, now)
        assertTrue(Categories.fromDocument(upload).any { it.name == "여행" })
    }

    // ------------------------------ 순서(v 순서) ------------------------------

    @Test
    fun `분류 순서를 바꾸면 배열 순서로 저장되고 바뀐 분류만 수정 시각이 올라간다`() {
        val added = CategoryEdits.add(docWith(), "여행", "✈️", CategoryColor.TEAL, "2026-12-01T00:00:00.000Z")!!
        val withTravel = added.doc
        val travel = added.live.first { it.id.startsWith("cat_") }
        val study = CategoryEdits.add(withTravel, "공부", "📚", CategoryColor.VIOLET, "2026-12-01T00:00:00.000Z")!!
        val doc = study.doc
        val studyId = study.live.first { it.id != travel.id && it.id.startsWith("cat_") }.id
        // 저장된 순서: 업무·개인·기념일·여행·공부
        assertEquals(listOf("work", "personal", "anniversary", travel.id, studyId), Categories.live(Categories.stored(doc)).map { it.id })

        // 공부를 여행 앞으로
        val outcome = CategoryEdits.reorder(doc, listOf("work", "personal", "anniversary", studyId, travel.id), now)!!
        assertEquals(listOf("work", "personal", "anniversary", studyId, travel.id), outcome.live.map { it.id })
        // 저장된 문서의 **배열 순서**가 곧 탭 순서다(웹도 이 순서를 그대로 읽고 쓴다).
        val storedIds = Categories.stored(outcome.doc).filter { !it.deleted }.map { it.id }
        assertEquals(outcome.live.map { it.id }, storedIds)
        // 자리가 바뀐 두 분류만 updatedAt 이 now 로 올라가고, 기본 분류·다른 영역은 그대로다.
        val stored = Categories.stored(outcome.doc).associateBy { it.id }
        assertEquals(now, stored.getValue(travel.id).updatedAt)
        assertEquals(now, stored.getValue(studyId).updatedAt)
        // 기본 분류는 자리가 바뀌지 않았으므로 수정 시각도 그대로다.
        assertEquals(Categories.stored(doc).first { it.id == "work" }.updatedAt, stored.getValue("work").updatedAt)
        assertEquals("", EventSync.changedOtherDomains(doc, outcome.doc).joinToString())
        assertEquals(EventSync.otherDomainsFingerprint(doc), EventSync.otherDomainsFingerprint(outcome.doc))
    }

    @Test
    fun `기본 세 분류는 순서를 바꿔도 앞에 고정되고 같은 순서면 저장하지 않는다`() {
        val first = CategoryEdits.add(docWith(), "여행", "", CategoryColor.TEAL, now)!!
        val travel = first.live.first { it.id.startsWith("cat_") }
        val second = CategoryEdits.add(first.doc, "공부", "", CategoryColor.VIOLET, now)!!
        val study = second.live.first { it.id != travel.id && it.id.startsWith("cat_") }

        // 기본 분류를 맨 뒤로 보내 달라고 해도 앞에 고정되고, 맞춤 분류끼리만 자리를 바꾼다.
        val moved = CategoryEdits.reorder(
            second.doc,
            listOf(study.id, travel.id, "anniversary", "personal", "work"),
            now,
        )!!
        assertEquals(listOf("work", "personal", "anniversary", study.id, travel.id), moved.live.map { it.id })
        // 이미 그 순서면 null — 저장·동기화를 하지 않는다.
        val current = Categories.live(Categories.stored(moved.doc)).map { it.id }
        assertNull(CategoryEdits.reorder(moved.doc, current, now))
        assertNull(CategoryEdits.reorder(second.doc, emptyList(), now))
    }

    @Test
    fun `순서를 바꾼 기기의 순서가 동기화 합치기에서도 유지된다`() {
        val first = CategoryEdits.add(docWith(), "여행", "", CategoryColor.TEAL, "2026-12-01T00:00:00.000Z")!!
        val travel = first.live.first { it.id.startsWith("cat_") }
        val second = CategoryEdits.add(first.doc, "공부", "", CategoryColor.VIOLET, "2026-12-01T00:00:00.000Z")!!
        val study = second.live.first { it.id != travel.id && it.id.startsWith("cat_") }
        val remote = second.doc // 클라우드에 남아 있는 예전 순서(여행 → 공부)

        // 이 기기에서만 순서를 바꿨다(공부 → 여행).
        val local = CategoryEdits.reorder(
            remote,
            listOf("work", "personal", "anniversary", study.id, travel.id),
            now,
        )!!.doc

        // 예전 순서(원격)와 합쳐도 이 기기의 순서가 남아야 한다.
        val merged = Categories.merge(Categories.stored(local), Categories.stored(remote))
        assertEquals(listOf(study.id, travel.id), Categories.live(merged).filter { !it.isBuiltIn }.map { it.id })

        // 실제로 클라우드에 올릴 문서에도 그 순서로 들어간다.
        val upload = EventSync.buildUpload(local, remote, now, now)
        assertEquals(
            listOf("work", "personal", "anniversary", study.id, travel.id),
            Categories.live(Categories.stored(upload)).map { it.id },
        )
        // 내려받기(adoptRemote)에서도 순서가 되돌아가지 않는다.
        val adopted = EventSync.adoptRemote(remote, local)
        assertEquals(listOf(study.id, travel.id), Categories.live(Categories.stored(adopted)).filter { !it.isBuiltIn }.map { it.id })
    }

    @Test
    fun `원격을 더 최근에 고쳤으면 원격 순서를 따르고 지운 표시는 그대로 남긴다`() {
        val first = CategoryEdits.add(docWith(), "여행", "", CategoryColor.TEAL, "2026-12-01T00:00:00.000Z")!!
        val travel = first.live.first { it.id.startsWith("cat_") }
        val second = CategoryEdits.add(first.doc, "공부", "", CategoryColor.VIOLET, "2026-12-01T00:00:00.000Z")!!
        val study = second.live.first { it.id != travel.id && it.id.startsWith("cat_") }
        // 이 기기는 예전 순서(여행 → 공부)
        val local = second.doc
        // 다른 기기가 더 나중에 순서를 바꿔 올렸다(공부 → 여행).
        val remote = CategoryEdits.reorder(local, listOf("work", "personal", "anniversary", study.id, travel.id), now)!!.doc

        val merged = Categories.merge(Categories.stored(local), Categories.stored(remote))
        assertEquals(listOf(study.id, travel.id), Categories.live(merged).filter { !it.isBuiltIn }.map { it.id })

        // 지운 분류(tombstone)는 순서와 상관없이 되살아나지 않는다.
        val deleted = CategoryEdits.delete(local, travel.id, now)!!.doc
        val revived = Categories.merge(Categories.stored(deleted), Categories.stored(remote))
        assertNull(Categories.find(revived, travel.id))
        assertTrue(Categories.tombstones(revived).any { it.id == travel.id })
    }

    @Test
    fun `분류 JSON 은 일정수첩 웹이 아는 필드만 쓴다`() {
        val added = CategoryEdits.add(docWith(), "여행", "✈️", CategoryColor.TEAL, now)!!
        val travel = added.live.first { it.id.startsWith("cat_") }
        val deleted = CategoryEdits.delete(added.doc, travel.id, now)!!.doc
        val allowed = setOf("id", "name", "emoji", "color", "createdAt", "updatedAt", "deleted")
        var tombstones = 0
        for (item in Categories.toJson(Categories.stored(deleted)).items) {
            val obj = item as JsonValue.Obj
            assertTrue(
                "웹이 모르는 필드가 있으면 웹 저장에서 사라져 값이 갈린다: ${obj.keys}",
                allowed.containsAll(obj.keys),
            )
            if ((obj["deleted"] as? JsonValue.Bool)?.value == true) tombstones++
        }
        // 지운 분류는 `deleted: true` 로 정확히 남는다(다른 기기에서 되살아나지 않게).
        assertEquals(1, tombstones)
    }

    // ------------------------------ 모르는 kind ------------------------------

    @Test
    fun `모르는 kind 가 와도 분류로 더해 화면에서 사라지지 않는다`() {
        val doc = TestDocs.empty()
        val events = listOf(TestDocs.event(id = "ev_x", kind = EventKind("cat_zzz")))
        val docWithEvent = EventDocument.withEvents(doc, events, now)
        val list = Categories.forDocument(docWithEvent)
        val unknown = Categories.find(list, "cat_zzz")
        assertNotNull(unknown)
        assertEquals("cat_zzz", unknown!!.name)
        // 일정의 kind 는 그대로 남아 있다(값을 바꾸지 않는다)
        assertEquals("cat_zzz", Events.fromDocument(docWithEvent).single().kind.wire)
    }

    @Test
    fun `지운 분류의 kind 를 든 일정은 내려받을 때 개인으로 옮긴다`() {
        val added = CategoryEdits.add(docWith(), "여행", "", CategoryColor.TEAL, now)!!.doc
        val created = Categories.stored(added).first { it.id.startsWith("cat_") }
        val deleted = CategoryEdits.delete(added, created.id, now)!!.doc
        // 다른 기기에서 그 분류로 적힌 일정이 내려온 경우
        val stale = EventDocument.withEvents(deleted, listOf(TestDocs.event(id = "ev_s", kind = EventKind(created.id))), now)
        val healed = Categories.healTombstoned(stale, now)
        assertEquals("personal", Events.fromDocument(healed).single().kind.wire)
        // 분류는 되살아나지 않고 tombstone 만 남는다
        assertNull(Categories.find(Categories.fromDocument(healed), created.id))
        assertTrue(Categories.tombstones(Categories.stored(healed)).any { it.id == created.id })
        // 옮길 일정이 없으면 문서를 그대로 둔다(불필요한 수정 시각 변경 없음)
        val clean = CategoryEdits.delete(added, created.id, now)!!.doc
        assertEquals(clean, Categories.healTombstoned(clean, now))
    }

    // ------------------------------ 위젯 탭 ------------------------------

    @Test
    fun `위젯 탭은 위젯마다 따로 기억하고 지운 분류면 전체로 돌아간다`() {
        val categories = Categories.fromDocument(docWith())
        var state = WidgetTabs.State()
        state = state.withTab(11, EventFilter.WORK)
        state = state.withTab(22, EventFilter.PERSONAL)
        assertEquals(EventFilter.WORK, state.filterFor(11, categories))
        assertEquals(EventFilter.PERSONAL, state.filterFor(22, categories))
        assertEquals(EventFilter.ALL, state.filterFor(33, categories))

        // 저장·복원
        val restored = WidgetTabs.decode(WidgetTabs.encode(state))
        assertEquals(EventFilter.WORK, restored.filterFor(11, categories))
        assertEquals(2, restored.size)

        // 위젯을 지우면 기억도 지운다
        assertEquals(EventFilter.ALL, state.without(11).filterFor(11, categories))

        // 저장된 분류가 사라졌으면 전체
        val custom = CategoryEdits.add(docWith(), "여행", "", CategoryColor.TEAL, now)!!.live.last()
        val withCustom = state.withTab(44, EventFilter(custom.id))
        assertEquals(EventFilter(custom.id), withCustom.filterFor(44, Categories.live(custom.let { listOf(it) })))
        assertEquals(EventFilter.ALL, withCustom.filterFor(44, categories))
    }

    @Test
    fun `위젯 탭이 칸보다 많으면 마지막 칸을 비워 두고 앞의 탭만 그린다`() {
        val categories = (1..8).map { EventCategory("cat_$it", "분류$it") }
        val tabs = WidgetTabs.tabs(Categories.normalize(categories))
        val (visible, overflow) = WidgetTabs.fit(tabs, 5)
        assertTrue(overflow)
        assertEquals(4, visible.size)
        assertEquals(EventFilter.ALL, visible.first())

        val few = WidgetTabs.fit(listOf(EventFilter.ALL, EventFilter.WORK), 8)
        assertFalse(few.second)
        assertEquals(2, few.first.size)
    }

    /** v1.2.6 — 분류가 한 줄(5칸)을 넘으면 위젯 탭이 **아래 줄로 접힌다**. */
    @Test
    fun `위젯 탭은 한 줄을 넘으면 고르게 줄을 나눠 접힌다`() {
        // `전체` + (n-1)개 분류 — 순서·개수만 확인하면 되므로 분류 목록을 직접 만든다.
        fun tabs(n: Int): List<EventFilter> =
            List(n) { i -> if (i == 0) EventFilter.ALL else EventFilter("cat_$i") }

        // 네 개(전체 + 기본 3)는 예전처럼 한 줄.
        val four = WidgetTabs.layout(tabs(4))
        assertEquals(1, four.rowCount)
        assertEquals(4, four.rows[0].size)
        assertFalse(four.overflow)

        // 여섯 개면 5+1 이 아니라 3+3 으로 고르게.
        val six = WidgetTabs.layout(tabs(6))
        assertEquals(2, six.rowCount)
        assertEquals(listOf(3, 3), six.rows.map { it.size })
        assertFalse(six.overflow)
        assertEquals(EventFilter.ALL, six.tabAt(0, 0))
        assertEquals(tabs(6)[5], six.tabAt(1, 2))
        assertNull(six.tabAt(1, 3))

        // 열 개는 5+5, 열두 개(최대 3줄)는 4+4+4.
        assertEquals(listOf(5, 5), WidgetTabs.layout(tabs(10)).rows.map { it.size })
        assertEquals(listOf(4, 4, 4), WidgetTabs.layout(tabs(12)).rows.map { it.size })

        // 줄마다 칸(5)을 넘지 않는다.
        for (n in 1..WidgetTabs.TABS_PER_ROW * WidgetTabs.MAX_TAB_ROWS) {
            assertTrue("$n 개", WidgetTabs.layout(tabs(n)).rows.all { it.size <= WidgetTabs.TABS_PER_ROW })
        }
    }

    /** 15칸을 넘으면 마지막 줄 끝을 `⋯` 로 남기고, 앞의 탭만 그린다. */
    @Test
    fun `칸을 넘는 탭은 마지막 칸을 안내로 남긴다`() {
        val tabs = List(21) { i -> if (i == 0) EventFilter.ALL else EventFilter("cat_$i") }
        val layout = WidgetTabs.layout(tabs)
        assertTrue(layout.overflow)
        assertEquals(WidgetTabs.MAX_TAB_ROWS, layout.rowCount)
        assertEquals(
            WidgetTabs.TABS_PER_ROW * WidgetTabs.MAX_TAB_ROWS - 1,
            layout.rows.sumOf { it.size },
        )
        // `⋯` 는 마지막 줄의 마지막 탭 바로 다음 칸.
        val lastRow = layout.rows.lastIndex
        assertTrue(layout.showsMore(lastRow, layout.rows[lastRow].size))
        assertFalse(layout.showsMore(0, 0))
        // 칸이 남는 줄에는 `⋯` 가 없다.
        assertFalse(WidgetTabs.layout(listOf(EventFilter.ALL)).overflow)
    }

    @Test
    fun `위젯 데이터도 맞춤 분류로 거른다`() {
        val doc = CategoryEdits.add(docWith(), "여행", "✈️", CategoryColor.TEAL, now)!!.doc
        val created = Categories.stored(doc).first { it.id.startsWith("cat_") }
        val list = listOf(
            TestDocs.event(id = "a", date = "2026-12-03", kind = EventKind(created.id)),
            TestDocs.event(id = "b", date = "2026-12-03", kind = EventKind.WORK),
        )
        val snapshot = WidgetData.today(list, todayKey = "2026-12-03", filter = EventFilter(created.id))
        assertEquals(listOf("a"), snapshot.rows.map { it.id })
    }

    @Test
    fun `예전 저장 값(ALL WORK)도 필터로 읽는다`() {
        assertEquals(EventFilter.ALL, EventFilter.of("ALL"))
        assertEquals(EventFilter.WORK, EventFilter.of("WORK"))
        assertEquals(EventFilter.PERSONAL, EventFilter.of("personal"))
        assertEquals(EventFilter("cat_1"), EventFilter.of("cat_1"))
        assertEquals(EventFilter.ALL, EventFilter.of(null))
        assertEquals("", EventFilter.ALL.wire)
        assertEquals("work", EventFilter.WORK.wire)
    }

    @Test
    fun `분류 저장은 JSON 한 줄로 읽고 다시 쓴다`() {
        val list = Categories.fromDocument(docWith())
        val json = Json.encode(Categories.toJson(list))
        val parsed = Categories.fromDocument(Json.parseObjectOrNull("""{"eventCategories":$json}"""))
        assertEquals(list.map { it.id }, parsed.map { it.id })
        assertEquals(list.map { it.name }, parsed.map { it.name })
    }
}
