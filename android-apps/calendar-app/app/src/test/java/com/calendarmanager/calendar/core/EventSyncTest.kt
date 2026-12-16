package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventSyncTest {

    @Test
    fun `원격 줄이 없으면 올린다`() {
        val decision = EventSync.decide(TestDocs.empty(), null, dirty = false)
        assertEquals(EventSync.Action.PUSH, decision.action)
        assertEquals("remote-missing", decision.reason)
    }

    @Test
    fun `이 기기 일정이 더 새로우면 올린다`() {
        val local = EventDocument.withEvents(TestDocs.remote(), emptyList(), "2026-12-02T09:00:00.000Z")
        val remote = TestDocs.remote()
        val decision = EventSync.decide(local, remote, dirty = false)
        assertEquals(EventSync.Action.PUSH, decision.action)
        assertEquals("local-newer", decision.reason)
    }

    @Test
    fun `원격 일정이 더 새로우면 내려받는다`() {
        val local = EventDocument.withEvents(TestDocs.remote(), emptyList(), "2026-11-01T00:00:00.000Z")
        val decision = EventSync.decide(local, TestDocs.remote(), dirty = false)
        assertEquals(EventSync.Action.PULL, decision.action)
        assertEquals("remote-newer", decision.reason)
    }

    @Test
    fun `같은 시각이면 이 기기에 올릴 변경이 있을 때만 올린다`() {
        val stamp = "2026-12-01T10:00:00.000Z"
        val local = EventDocument.withEvents(TestDocs.remote(), emptyList(), stamp)
        assertEquals(EventSync.Action.NONE, EventSync.decide(local, TestDocs.remote(), dirty = false).action)
        assertEquals(EventSync.Action.PUSH, EventSync.decide(local, TestDocs.remote(), dirty = true).action)
    }

    @Test
    fun `올릴 변경이 있어도 원격이 더 새로우면 원격을 따른다`() {
        val local = EventDocument.withEvents(TestDocs.remote(), emptyList(), "2026-11-01T00:00:00.000Z")
        val decision = EventSync.decide(local, TestDocs.remote(), dirty = true)
        assertEquals(EventSync.Action.PULL, decision.action)
    }

    @Test
    fun `시각 표시가 없는 예전 저장분은 일정이 있는 쪽을 따른다`() {
        val legacyLocal = Json.parseObjectOrNull(
            """{"version":1,"meta":{"updatedAt":"2026-11-01T00:00:00.000Z"},
               "events":[{"id":"ev_1","date":"2026-12-02","title":"기기에만"}]}""",
        )!!
        val legacyRemote = Json.parseObjectOrNull(
            """{"version":1,"meta":{"updatedAt":"2026-11-01T00:00:00.000Z"},"events":[]}""",
        )!!
        assertEquals(EventSync.Action.PUSH, EventSync.decide(legacyLocal, legacyRemote, dirty = false).action)
        assertEquals(EventSync.Action.PULL, EventSync.decide(legacyRemote, legacyLocal, dirty = false).action)
    }

    @Test
    fun `올리는 문서는 원격의 다른 영역을 한 바이트도 바꾸지 않는다`() {
        val remote = TestDocs.remote()
        val local = EventDocument.withEvents(
            remote,
            listOf(TestDocs.event(id = "ev_new", date = "2026-12-20", title = "새 일정", kind = EventKind.ANNIVERSARY)),
            "2026-12-02T09:00:00.000Z",
        )
        val upload = EventSync.buildUpload(local, remote, "2026-12-02T09:00:00.000Z")
        assertTrue(EventSync.keepsOtherDomains(remote, upload))
        assertEquals(EventSync.otherDomainsFingerprint(remote), EventSync.otherDomainsFingerprint(upload))

        // 숫자 표기(1.50)·키 순서까지 그대로
        val sentNotes = Json.encode(upload["notes"]!!)
        assertTrue(sentNotes.contains("\"n\":1.50"))
        assertEquals(Json.encode(remote["notes"]!!), sentNotes)
        assertEquals(Json.encode(remote["settings"]!!), Json.encode(upload["settings"]!!))
        assertEquals(Json.encode(remote["todos"]!!), Json.encode(upload["todos"]!!))

        // 일정만 바뀐다
        assertEquals(listOf("ev_new"), Events.fromDocument(upload).map { it.id })
        assertEquals("2026-12-02T09:00:00.000Z", upload.obj("meta")!!.obj("domains")!!.string("events"))
        assertEquals("2026-11-30T09:00:00.000Z", upload.obj("meta")!!.obj("domains")!!.string("todos"))
    }

    @Test
    fun `다른 영역이 바뀌면 그 이름을 찾아낸다`() {
        val remote = TestDocs.remote()
        val upload = EventSync.buildUpload(remote, remote, "2026-12-02T09:00:00.000Z")
        upload.put("todos", JsonValue.Arr())
        val changed = EventSync.changedOtherDomains(remote, upload)
        assertTrue(changed.contains("todos"))
        assertFalse(changed.contains("events"))
    }

    @Test
    fun `예전 저장분에 기기 일정을 더하기만 한다`() {
        val remote = listOf(TestDocs.event(id = "ev_r", title = "원격"))
        val local = listOf(
            TestDocs.event(id = "ev_l", title = "기기"),
            TestDocs.event(id = "ev_r", title = "같은 id 는 기기 것"),
        )
        val merged = EventSync.mergeNewEvents(remote, local)
        assertEquals(2, merged.size)
        assertEquals("같은 id 는 기기 것", merged.first { it.id == "ev_r" }.title)
        assertTrue(merged.any { it.id == "ev_l" })
    }

    @Test
    fun `처음 올릴 때 원격이 없으면 최소 문서를 만든다`() {
        val local = EventDocument.withEvents(null, listOf(TestDocs.event(id = "ev_a")), "2026-12-02T00:00:00.000Z")
        val upload = EventSync.buildUpload(local, null, "2026-12-02T00:00:00.000Z")
        assertEquals(1, Events.fromDocument(upload).size)
        assertEquals("2026-12-02T00:00:00.000Z", EventDocument.ownStamp(upload))
        assertTrue(EventSync.keepsOtherDomains(null, upload))
    }
}
