package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventDocumentTest {

    @Test
    fun `일정을 써도 다른 영역은 JSON 문자열까지 같다`() {
        val remote = TestDocs.remote()
        val beforeOthers = EventSync.otherDomainsFingerprint(remote)
        val stamp = "2026-12-02T09:00:00.000Z"
        val updated = EventDocument.withEvents(remote, listOf(TestDocs.event(id = "ev_new", title = "새 일정")), stamp)
        assertEquals(beforeOthers, EventSync.otherDomainsFingerprint(updated))
        assertEquals("1.50", (updated.obj("notes")!!["n"] as JsonValue.Num).raw)
        assertEquals(
            Json.encode(remote["todos"]!!),
            Json.encode(updated["todos"]!!),
        )
        assertEquals(
            Json.encode(remote["settings"]!!),
            Json.encode(updated["settings"]!!),
        )
        assertEquals(1, Events.fromDocument(updated).size)
        assertEquals("ev_new", Events.fromDocument(updated).first().id)
    }

    @Test
    fun `영역 시각은 events 만 새 시각으로 표시한다`() {
        val remote = TestDocs.remote()
        val stamp = "2026-12-02T09:00:00.000Z"
        val updated = EventDocument.withEvents(remote, emptyList(), stamp)
        assertEquals(stamp, EventDocument.ownStamp(updated))
        assertEquals("2026-11-30T09:00:00.000Z", updated.obj("meta")!!.obj("domains")!!.string("todos"))
        assertEquals("2026-11-29T12:00:00.000Z", updated.obj("meta")!!.obj("domains")!!.string("memos"))
        assertEquals(stamp, updated.obj("meta")!!.string("updatedAt"))
    }

    @Test
    fun `문서 시각은 뒤로 가지 않는다`() {
        val remote = TestDocs.remote()
        val older = "2026-06-01T00:00:00.000Z"
        val updated = EventDocument.withEvents(remote, emptyList(), older)
        assertEquals("2026-12-01T10:00:00.000Z", updated.obj("meta")!!.string("updatedAt"))
        assertEquals(older, EventDocument.ownStamp(updated))
    }

    @Test
    fun `시각 표시가 없는 예전 문서는 문서 시각을 기준으로 본다`() {
        val legacy = Json.parseObjectOrNull(
            """{"version":1,"meta":{"updatedAt":"2026-11-01T00:00:00.000Z"},"events":[]}""",
        )!!
        assertEquals("", EventDocument.ownStamp(legacy))
        assertEquals("2026-11-01T00:00:00.000Z", EventDocument.effectiveStamp(legacy))
        assertTrue(EventDocument.hasNoEvents(legacy))
    }

    @Test
    fun `일정이 없는 문서에 처음 저장하면 최소 문서를 만든다`() {
        val doc = EventDocument.withEvents(null, listOf(TestDocs.event(id = "ev_1")), "2026-12-02T00:00:00.000Z")
        assertEquals("1", (doc["version"] as JsonValue.Num).raw)
        assertEquals(1, Events.fromDocument(doc).size)
        assertEquals("2026-12-02T00:00:00.000Z", EventDocument.ownStamp(doc))
        assertFalse(EventDocument.hasNoEvents(doc))
    }

    @Test
    fun `문서는 최대 3000개까지만 담는다`() {
        val many = (1..3005).map { TestDocs.event(id = "ev_$it", date = "2026-12-02") }
        val doc = EventDocument.withEvents(null, many, "2026-12-02T00:00:00.000Z")
        assertEquals(Events.MAX_COUNT, Events.fromDocument(doc).size)
    }
}
