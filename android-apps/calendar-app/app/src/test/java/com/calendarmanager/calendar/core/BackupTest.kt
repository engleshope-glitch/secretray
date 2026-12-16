package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.2.13 JSON 백업 내보내기·가져오기 — [Backup]. */
class BackupTest {

    private fun event(
        id: String,
        title: String = "일정 $id",
        date: String = "2026-12-20",
        time: String = "",
        kind: EventKind = EventKind.WORK,
        reminder: Int = Reminders.NONE,
        rrule: String = "",
    ): Event = TestDocs.event(
        id = id,
        date = date,
        time = time,
        title = title,
        kind = kind,
        reminder = reminder,
        rrule = rrule,
    )

    private fun custom(id: String, name: String) = EventCategory(
        id = id,
        name = name,
        emoji = "🚗",
        color = CategoryColor.ORANGE,
        createdAt = "2026-12-01T00:00:00.000Z",
        updatedAt = "2026-12-01T00:00:00.000Z",
    )

    @Test
    fun `내보내고 다시 읽으면 일정과 분류가 그대로다`() {
        val categories = Categories.DEFAULTS + custom("cat_car", "차량")
        val events = listOf(
            event("ev_1", title = "현장 점검", time = "14:30", reminder = 30),
            event("ev_2", title = "정기 점검", date = "2026-12-25", kind = EventKind("cat_car"), rrule = "FREQ=MONTHLY"),
        )
        val json = Backup.export(events, categories, "2026-12-16T08:20:00.000Z")
        assertTrue(json.contains("\"format\":\"calendar-backup\""))
        assertTrue(json.contains("\"exportedAt\":\"2026-12-16T08:20:00.000Z\""))

        val data = Backup.parse(json)
        assertNotNull(data)
        assertEquals(2, data!!.events.size)
        val first = data.events.first { it.id == "ev_1" }
        assertEquals("현장 점검", first.title)
        assertEquals("14:30", first.time)
        assertEquals(30, first.reminder)
        val second = data.events.first { it.id == "ev_2" }
        assertEquals("cat_car", second.kind.wire)
        assertEquals("FREQ=MONTHLY", second.rrule)
        val car = data.categories.firstOrNull { it.id == "cat_car" }
        assertNotNull(car)
        assertEquals("차량", car!!.name)
        assertEquals(CategoryColor.ORANGE, car.color)
        assertEquals("🚗", car.emoji)
    }

    @Test
    fun `빈 목록도 내보내고 읽을 수 있다`() {
        val json = Backup.export(emptyList(), Categories.DEFAULTS, "2026-12-16T00:00:00.000Z")
        val data = Backup.parse(json)!!
        assertTrue(data.events.isEmpty())
        assertEquals(3, data.categories.count { !it.deleted })
    }

    @Test
    fun `잘못된 파일은 null`() {
        assertNull(Backup.parse(""))
        assertNull(Backup.parse("not json"))
        assertNull(Backup.parse("[]"))
        assertNull(Backup.parse("{\"format\":\"calendar-backup\"}"))
        assertNull(Backup.parse("{\"events\":\"oops\"}"))
    }

    @Test
    fun `가져오기 — 없는 일정과 분류만 더한다`() {
        val currentEvents = listOf(event("ev_1", title = "기존"))
        val currentCats = Categories.DEFAULTS + custom("cat_old", "기존분류")
        val backup = Backup.Data(
            events = listOf(
                event("ev_1", title = "백업의 같은 id — 건너뛴다"),
                event("ev_2", title = "새 일정"),
            ),
            categories = currentCats + custom("cat_new", "새분류"),
        )
        val result = Backup.merge(currentEvents, currentCats, backup)
        assertTrue(result.changed)
        assertEquals(1, result.addedEvents)
        assertEquals(1, result.skippedEvents)
        assertEquals(1, result.addedCategories)
        assertEquals(1, result.events.count { it.id == "ev_1" })
        assertEquals("기존", result.events.first { it.id == "ev_1" }.title)
        assertEquals("새 일정", result.events.first { it.id == "ev_2" }.title)
        assertNotNull(result.categories.firstOrNull { it.id == "cat_new" })
        assertNotNull(result.categories.firstOrNull { it.id == "cat_old" })
        // 기본 세 분류는 중복으로 더하지 않는다
        assertEquals(1, result.categories.count { it.id == Categories.WORK })
    }

    @Test
    fun `가져오기 — 이미 같은 내용이면 변경 없음`() {
        val currentEvents = listOf(event("ev_1"))
        val currentCats = Categories.DEFAULTS
        val backup = Backup.Data(currentEvents, currentCats)
        val result = Backup.merge(currentEvents, currentCats, backup)
        assertFalse(result.changed)
        assertEquals(0, result.addedEvents)
        assertEquals(1, result.skippedEvents)
    }

    @Test
    fun `가져오기 — 같은 이름의 다른 분류는 더하지 않는다`() {
        val currentCats = Categories.DEFAULTS + custom("cat_a", "차량")
        val backup = Backup.Data(
            events = emptyList(),
            categories = listOf(custom("cat_b", "차량")),
        )
        val result = Backup.merge(emptyList(), currentCats, backup)
        assertEquals(0, result.addedCategories)
        assertNull(result.categories.firstOrNull { it.id == "cat_b" })
    }

    @Test
    fun `가져오기 — 백업 일정이 쓰는 모르는 분류는 이름을 붙여 함께 더한다`() {
        val backup = Backup.Data(
            events = listOf(event("ev_x", kind = EventKind("cat_mystery"))),
            categories = emptyList(),
        )
        val result = Backup.merge(emptyList(), Categories.DEFAULTS, backup)
        assertEquals(1, result.addedEvents)
        assertEquals(1, result.addedCategories)
        val cat = result.categories.firstOrNull { it.id == "cat_mystery" }
        assertNotNull(cat)
        assertEquals("cat_mystery", cat!!.name)
    }

    @Test
    fun `가져오기 — 지운 표시 분류는 되살리지 않는다`() {
        val tombstone = custom("cat_dead", "지운분류").copy(deleted = true)
        val currentCats = Categories.DEFAULTS + tombstone
        val backup = Backup.Data(events = emptyList(), categories = listOf(custom("cat_dead", "지운분류")))
        val result = Backup.merge(emptyList(), currentCats, backup)
        assertEquals(0, result.addedCategories)
        assertNull(result.categories.firstOrNull { it.id == "cat_dead" && !it.deleted })
    }

    @Test
    fun `가져오기 — 최대 일정 수를 넘지 않는다`() {
        val current = (1..Events.MAX_COUNT).map { event("cur_$it") }
        val backup = Backup.Data(events = listOf(event("new_1")), categories = emptyList())
        val result = Backup.merge(current, Categories.DEFAULTS, backup)
        assertEquals(0, result.addedEvents)
        assertEquals(1, result.skippedEvents)
        assertEquals(Events.MAX_COUNT, result.events.size)
    }

    @Test
    fun `내보낸 백업을 빈 기기에 가져오면 전부 복원된다`() {
        val cats = Categories.DEFAULTS + custom("cat_car", "차량")
        val events = listOf(
            event("ev_1", title = "하나", reminder = 10),
            event("ev_2", title = "둘", kind = EventKind("cat_car")),
        )
        val data = Backup.parse(Backup.export(events, cats, "2026-12-16T00:00:00.000Z"))!!
        val result = Backup.merge(emptyList(), Categories.DEFAULTS, data)
        assertEquals(2, result.addedEvents)
        assertEquals(1, result.addedCategories)
        assertEquals(setOf("ev_1", "ev_2"), result.events.map { it.id }.toSet())
        assertEquals(10, result.events.first { it.id == "ev_1" }.reminder)
    }
}
