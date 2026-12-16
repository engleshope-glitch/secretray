package com.todomanager.todo.core

import com.todomanager.todo.core.json.Json
import com.todomanager.todo.core.json.JsonValue
import com.todomanager.todo.core.json.jsonEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TodoSyncTest {

    private val stamp = "2026-12-02T09:00:00.000Z"

    @Test
    fun `올릴 문서는 원격의 다른 영역을 그대로 담는다`() {
        val remote = TestDocs.sample()
        val local = TestDocs.localDocument()
        val upload = TodoSync.buildUpload(local, remote, stamp, stamp)

        for (key in remote.keys) {
            if (key == "todos" || key == "meta") continue
            assertEquals(
                "다른 영역이 바뀌었습니다: $key",
                Json.encode(remote[key]!!),
                Json.encode(upload[key]!!),
            )
        }
        assertTrue(TodoSync.changedOtherDomains(remote, upload).isEmpty())
        assertTrue(TodoSync.keepsOtherDomains(remote, upload))
    }

    @Test
    fun `올릴 문서의 할 일은 이 기기 목록과 같다`() {
        val upload = TodoSync.buildUpload(TestDocs.localDocument(), TestDocs.sample(), stamp, stamp)
        val uploaded = Todos.fromDocument(upload)
        assertEquals(listOf("td_local1", "td_local2"), uploaded.map { it.id })
        assertEquals("지붕 자재 발주 확인", uploaded[0].text)
        assertTrue(uploaded[0].pinned)
        assertEquals(Categories.PERSONAL, uploaded[1].kind)
    }

    @Test
    fun `할 일 영역 시각만 새로 찍고 다른 영역 시각은 그대로`() {
        val remote = TestDocs.sample()
        val upload = TodoSync.buildUpload(TestDocs.localDocument(), remote, stamp, stamp)
        val before = remote.obj("meta")!!.obj("domains")!!
        val after = upload.obj("meta")!!.obj("domains")!!
        assertEquals(stamp, after.string("todos"))
        for (key in before.keys) {
            if (key == "todos") continue
            assertEquals(Json.encode(before[key]!!), Json.encode(after[key]!!))
        }
    }

    @Test
    fun `문서의 다른 meta 값도 그대로`() {
        val remote = TestDocs.sample()
        val upload = TodoSync.buildUpload(TestDocs.localDocument(), remote, stamp, stamp)
        val before = remote.obj("meta")!!
        val after = upload.obj("meta")!!
        assertEquals(before.string("createdAt"), after.string("createdAt"))
        assertEquals(Json.encode(before["welcomeDismissed"]!!), Json.encode(after["welcomeDismissed"]!!))
    }

    @Test
    fun `키와 키 순서가 유지된다`() {
        val remote = TestDocs.sample()
        val upload = TodoSync.buildUpload(TestDocs.localDocument(), remote, stamp, stamp)
        assertEquals(remote.keys.toList(), upload.keys.toList())
    }

    @Test
    fun `숫자 표기도 그대로 되돌려 보낸다`() {
        val remote = TestDocs.sample()
        val upload = TodoSync.buildUpload(TestDocs.localDocument(), remote, stamp, stamp)
        val misc = upload.obj("settings")!!.obj("misc")!!
        assertEquals("1.50", (misc["ratio"] as JsonValue.Num).raw)
        assertEquals("9007199254740993", (misc["big"] as JsonValue.Num).raw)
        assertEquals("1e21", (misc["exp"] as JsonValue.Num).raw)
        assertEquals("-0.0", (misc["neg"] as JsonValue.Num).raw)
        assertTrue(misc["nil"] is JsonValue.Null)
        assertTrue(upload.obj("settings")!!.obj("google")!!["pendingDeletes"] is JsonValue.Arr)
    }

    @Test
    fun `다른 영역을 건드리면 잡아낸다`() {
        val remote = TestDocs.sample()
        val upload = TodoSync.buildUpload(TestDocs.localDocument(), remote, stamp, stamp)
        val tampered = upload.deepCopy()
        tampered.put("events", JsonValue.Arr())
        assertEquals(listOf("events"), TodoSync.changedOtherDomains(remote, tampered))

        val tampered2 = upload.deepCopy()
        tampered2.obj("meta")!!.obj("domains")!!.put("memos", JsonValue.Str("2026-12-02T09:00:00.000Z"))
        assertEquals(listOf("meta.domains.memos"), TodoSync.changedOtherDomains(remote, tampered2))
    }

    @Test
    fun `지문은 할 일이 바뀌어도 같다`() {
        val remote = TestDocs.sample()
        val uploadA = TodoSync.buildUpload(TestDocs.localDocument(), remote, stamp, stamp)
        val uploadB = TodoSync.buildUpload(TestDocs.empty(), remote, stamp, stamp)
        assertEquals(TodoSync.otherDomainsFingerprint(remote), TodoSync.otherDomainsFingerprint(uploadA))
        assertEquals(TodoSync.otherDomainsFingerprint(uploadA), TodoSync.otherDomainsFingerprint(uploadB))
    }

    @Test
    fun `원격에 할 일이 없던 문서에도 할 일을 더한다`() {
        val remote = TestDocs.sample()
        remote.remove("todos")
        val upload = TodoSync.buildUpload(TestDocs.localDocument(), remote, stamp, stamp)
        assertEquals(2, Todos.fromDocument(upload).size)
        assertTrue(TodoSync.changedOtherDomains(remote, upload).isEmpty())
        // 키 순서: 기존 키들이 먼저, 새 todos 는 끝에 붙는다.
        assertEquals(remote.keys.toList() + "todos", upload.keys.toList())
    }

    @Test
    fun `원격 줄이 없으면 할 일만 든 문서를 만든다`() {
        val upload = TodoSync.buildUpload(TestDocs.localDocument(), null, stamp, stamp)
        assertEquals(setOf("version", "meta", "todos"), upload.keys)
        assertEquals(stamp, TodoDocument.ownStamp(upload))
        assertEquals(2, Todos.fromDocument(upload).size)
    }

    @Test
    fun `할 일이 더 새로우면 올린다`() {
        val remote = TestDocs.sample()
        val local = TestDocs.localDocument(stamp = "2026-12-02T09:00:00.000Z")
        val decision = TodoSync.decide(local, remote, dirty = false)
        assertEquals(TodoSync.Action.PUSH, decision.action)
        assertEquals("local-newer", decision.reason)
    }

    @Test
    fun `원격 할 일이 더 새로우면 내려받는다`() {
        val remote = TestDocs.sample()
        remote.obj("meta")!!.obj("domains")!!.put("todos", JsonValue.Str("2026-12-03T09:00:00.000Z"))
        val local = TestDocs.localDocument(stamp = "2026-12-02T09:00:00.000Z")
        val decision = TodoSync.decide(local, remote, dirty = false)
        assertEquals(TodoSync.Action.PULL, decision.action)
        assertEquals("remote-newer", decision.reason)
    }

    @Test
    fun `아직 안 올린 변경이 있으면 같은 시각일 때 이 기기가 이긴다`() {
        val remote = TestDocs.sample()
        remote.obj("meta")!!.obj("domains")!!.put("todos", JsonValue.Str(stamp))
        val local = TestDocs.localDocument(stamp = stamp)
        assertEquals(TodoSync.Action.PUSH, TodoSync.decide(local, remote, dirty = true).action)
        assertEquals(TodoSync.Action.NONE, TodoSync.decide(local, remote, dirty = false).action)
    }

    @Test
    fun `안 올린 변경이 있어도 원격이 더 새로우면 원격을 따른다`() {
        val remote = TestDocs.sample()
        remote.obj("meta")!!.obj("domains")!!.put("todos", JsonValue.Str("2026-12-04T00:00:00.000Z"))
        val local = TestDocs.localDocument(stamp = stamp)
        assertEquals(TodoSync.Action.PULL, TodoSync.decide(local, remote, dirty = true).action)
    }

    @Test
    fun `원격 줄이 없으면 올리기`() {
        assertEquals(TodoSync.Action.PUSH, TodoSync.decide(TestDocs.localDocument(), null, dirty = false).action)
    }

    @Test
    fun `시각 표시가 없는 예전 저장분 처리`() {
        val remote = TestDocs.sample()
        remote.obj("meta")!!.obj("domains")!!.remove("todos")
        val localNoStamp = TestDocs.empty()
        // 이 기기에 할 일이 없으면 원격을 받는다.
        assertEquals(TodoSync.Action.PULL, TodoSync.decide(localNoStamp, remote, dirty = false).action)
        // 양쪽 다 할 일이 있는데 표시가 없으면 웹과 같이 원격을 따른다.
        val localWithTodos = TestDocs.localDocument()
        localWithTodos.obj("meta")!!.obj("domains")!!.remove("todos")
        assertEquals(TodoSync.Action.PULL, TodoSync.decide(localWithTodos, remote, dirty = false).action)
        // 원격에 할 일이 없고 이 기기에만 있으면 올린다.
        val remoteEmpty = TestDocs.sample()
        remoteEmpty.put("todos", JsonValue.Arr())
        remoteEmpty.obj("meta")!!.obj("domains")!!.remove("todos")
        assertEquals(TodoSync.Action.PUSH, TodoSync.decide(localWithTodos, remoteEmpty, dirty = false).action)
    }

    @Test
    fun `한쪽에만 시각 표시가 있으면 그 표시가 있는 쪽을 따른다`() {
        val remote = TestDocs.sample()
        remote.obj("meta")!!.obj("domains")!!.remove("todos")
        assertEquals(
            TodoSync.Action.PUSH,
            TodoSync.decide(TestDocs.localDocument(), remote, dirty = false).action,
        )

        val local = TestDocs.empty()
        assertEquals(
            TodoSync.Action.PULL,
            TodoSync.decide(local, TestDocs.sample(), dirty = false).action,
        )
    }

    @Test
    fun `내려받기는 원격 문서를 그대로 복사한다`() {
        val remote = TestDocs.sample()
        val adopted = TodoSync.adoptRemote(remote)
        assertEquals(Json.encode(remote), Json.encode(adopted))
        adopted.put("events", JsonValue.Arr())
        assertNotEquals(Json.encode(remote), Json.encode(adopted))
        assertFalse(TodoDocument.hasNoTodos(remote))
    }

    @Test
    fun `올린 문서를 다시 올려도 할 일이 중복되지 않는다`() {
        val remote = TestDocs.sample()
        val once = TodoSync.buildUpload(TestDocs.localDocument(), remote, stamp, stamp)
        val twice = TodoSync.buildUpload(once, once, stamp, stamp)
        assertEquals(Todos.fromDocument(once).map { it.id }, Todos.fromDocument(twice).map { it.id })
        assertEquals(Json.encode(once), Json.encode(twice))
    }

    @Test
    fun `처음 로그인 병합은 원격 할 일을 지우지 않고 더한다`() {
        val remote = Todos.fromDocument(TestDocs.sample())
        val local = TestDocs.localTodos()
        val merged = TodoSync.mergeNewItems(remote, local)
        assertEquals(
            listOf("td_remote1", "td_remote2", "td_local1", "td_local2"),
            merged.map { it.id },
        )
        assertTrue(merged.first { it.id == "td_remote2" }.done)
    }

    @Test
    fun `같은 id 는 이 기기 것으로 남는다`() {
        val remote = listOf(Todo("td_1", "원격", Categories.WORK, createdAt = "2026-12-01T00:00:00.000Z"))
        val local = listOf(Todo("td_1", "이 기기", Categories.PERSONAL, createdAt = "2026-12-02T00:00:00.000Z"))
        val merged = TodoSync.mergeNewItems(remote, local)
        assertEquals(1, merged.size)
        assertEquals("이 기기", merged[0].text)
        assertEquals(Categories.PERSONAL, merged[0].kind)
    }

    @Test
    fun `원격 할 일 원소의 모르는 필드도 왕복한다`() {
        val remote = TestDocs.sample()
        val upload = TodoSync.buildUpload(TestDocs.localDocument(), remote, stamp, stamp)
        // 이 기기 할 일로 갈아 끼우므로 원격 항목의 dueDate 는 사라지는 것이 맞다.
        // 대신 이 기기 항목에 있던 필드는 그대로 남는다.
        val local = TestDocs.localTodos().mapIndexed { i, t ->
            if (i == 0) t.copy(extras = mapOf("dueDate" to JsonValue.Str("2026-12-10"))) else t
        }
        val withExtras = TodoSync.buildUpload(TodoDocument.withTodos(upload, local, stamp), remote, stamp, stamp)
        val first = TodoSync.adoptRemote(withExtras).arr("todos")!!.items.first() as JsonValue.Obj
        assertTrue(jsonEquals(JsonValue.Str("2026-12-10"), first["dueDate"]))
    }

    @Test
    fun `올릴 때 이 기기의 분류 목록도 함께 실린다`() {
        val remote = TestDocs.sample()
        val local = Categories.withCategories(
            TestDocs.localDocument(),
            Categories.defaults() + TodoCategory("cat_shop", "쇼핑", "🛍", CategoryColor.VIOLET),
            "2026-12-02T03:00:00.000Z",
        )
        val upload = TodoSync.buildUpload(local, remote, stamp, stamp)
        assertEquals(3, Categories.fromDocument(upload).size)
        assertEquals("쇼핑", Categories.fromDocument(upload).last().name)
        // 분류가 바뀌어도 "다른 영역" 으로 잡히지 않는다(할 일 영역에 속한다).
        assertTrue(TodoSync.changedOtherDomains(remote, upload).isEmpty())
    }

    @Test
    fun `분류가 없는 예전 저장분에서 올려도 원격 분류를 지우지 않는다`() {
        val remote = Categories.withCategories(
            TestDocs.sample(),
            Categories.defaults() + TodoCategory("cat_shop", "쇼핑", "🛍", CategoryColor.VIOLET),
            "2026-12-02T03:00:00.000Z",
        )
        val upload = TodoSync.buildUpload(TestDocs.localDocument(), remote, stamp, stamp)
        assertEquals(3, Categories.fromDocument(upload).size)
        assertEquals("쇼핑", Categories.fromDocument(upload).last().name)
    }

    @Test
    fun `내려받으면 원격의 분류 목록도 함께 온다`() {
        val remote = Categories.withCategories(
            TestDocs.sample(),
            Categories.defaults() + TodoCategory("cat_shop", "쇼핑", "🛍", CategoryColor.VIOLET),
            "2026-12-02T03:00:00.000Z",
        )
        val adopted = TodoSync.adoptRemote(remote)
        assertEquals(3, Categories.fromDocument(adopted).size)
        assertEquals("🛍", Categories.fromDocument(adopted).last().emoji)
    }

    // ------------------------------ 보관함(휴지통) v1.0.11 ------------------------------

    private fun todo(id: String): Todo = Todo(
        id = id,
        text = "할 일 $id",
        kind = Categories.WORK,
        createdAt = "2026-12-01T00:00:00.000Z",
    )

    private fun entry(id: String, deletedAt: String): TrashedTodo = TrashedTodo(todo(id), deletedAt)

    @Test
    fun `올릴 문서는 이 기기 보관함을 함께 담는다`() {
        val local = TodoTrash.put(
            TodoDocument.withTodos(TestDocs.empty(), listOf(todo("td_live")), stamp),
            listOf(entry("td_trash", "2026-12-10T00:00:00.000Z")),
        )
        val upload = TodoSync.buildUpload(local, TestDocs.sample(), stamp, stamp)
        assertEquals(listOf("td_trash"), TodoTrash.fromDocument(upload).map { it.id })
        assertEquals(listOf("td_live"), Todos.fromDocument(upload).map { it.id })
        assertTrue(TodoSync.changedOtherDomains(TestDocs.sample(), upload).isEmpty())
    }

    @Test
    fun `올릴 때 원격 보관함을 다시 합치지 않는다`() {
        // 다른 기기에서 영구 삭제·전체 비우기한 것이 합치기로 되살아나면 안 된다 — 목록(todos)처럼 이 기기가 기준.
        val remote = TodoTrash.put(TestDocs.sample(), listOf(entry("td_remote", "2026-12-09T00:00:00.000Z")))
        val local = TodoTrash.put(
            TodoDocument.withTodos(TestDocs.empty(), TestDocs.localTodos(), stamp),
            listOf(entry("td_local", "2026-12-10T00:00:00.000Z")),
        )
        val upload = TodoSync.buildUpload(local, remote, stamp, stamp)
        assertEquals(listOf("td_local"), TodoTrash.fromDocument(upload).map { it.id })
        assertTrue(TodoSync.changedOtherDomains(remote, upload).isEmpty())
    }

    @Test
    fun `처음 맞물릴 때는 합친 보관함을 넘겨 한 번에 올린다`() {
        val remote = TodoTrash.put(TestDocs.sample(), listOf(entry("td_remote", "2026-12-09T00:00:00.000Z")))
        val local = TodoTrash.put(
            TodoDocument.withTodos(TestDocs.empty(), TestDocs.localTodos(), stamp),
            listOf(entry("td_local", "2026-12-10T00:00:00.000Z")),
        )
        val merged = TodoTrash.merge(TodoTrash.fromDocument(remote), TodoTrash.fromDocument(local))
        val upload = TodoSync.buildUpload(local, remote, stamp, stamp, merged)
        assertEquals(listOf("td_local", "td_remote"), TodoTrash.fromDocument(upload).map { it.id })
    }

    @Test
    fun `보관함이 양쪽 다 비었으면 예전 저장분에 키를 만들지 않는다`() {
        val upload = TodoSync.buildUpload(TestDocs.localDocument(), TestDocs.sample(), stamp, stamp)
        assertFalse(upload.contains(TodoTrash.KEY))
    }

    @Test
    fun `영구 삭제·전체 비우기는 빈 보관함으로 올려 다른 기기에서도 사라진다`() {
        val remote = TodoTrash.put(TestDocs.sample(), listOf(entry("td_remote", "2026-12-09T00:00:00.000Z")))
        val local = TodoTrash.put(
            TodoDocument.withTodos(TestDocs.empty(), TestDocs.localTodos(), stamp),
            emptyList(),
        )
        val upload = TodoSync.buildUpload(local, remote, stamp, stamp)
        assertTrue(upload.contains(TodoTrash.KEY))
        assertEquals(0, TodoTrash.fromDocument(upload).size)
    }

    @Test
    fun `보관함이 바뀌어도 다른 영역 지문은 그대로다`() {
        val remote = TestDocs.sample()
        val local = TodoTrash.put(
            TodoDocument.withTodos(TestDocs.empty(), TestDocs.localTodos(), stamp),
            listOf(entry("td_trash", "2026-12-10T00:00:00.000Z")),
        )
        val upload = TodoSync.buildUpload(local, remote, stamp, stamp)
        assertEquals(TodoSync.otherDomainsFingerprint(remote), TodoSync.otherDomainsFingerprint(upload))
    }

    @Test
    fun `원격에 보관함 키가 있으면 원격 보관함을 그대로 쓴다`() {
        val local = TodoTrash.put(TestDocs.empty(), listOf(entry("td_local", "2026-12-10T00:00:00.000Z")))
        val remote = TodoTrash.put(TestDocs.sample(), emptyList())
        assertEquals(emptyList<String>(), TodoSync.trashAfterPull(local, remote).map { it.id })
    }

    @Test
    fun `원격이 보관함 키를 잃었으면 이 기기 보관함을 되살린다`() {
        val local = TodoTrash.put(
            TodoDocument.withTodos(TestDocs.empty(), TestDocs.localTodos(), stamp),
            listOf(entry("td_trash", "2026-12-10T00:00:00.000Z")),
        )
        val remote = TestDocs.sample()
        assertFalse(remote.contains(TodoTrash.KEY))
        assertEquals(listOf("td_trash"), TodoSync.trashAfterPull(local, remote).map { it.id })
    }

    @Test
    fun `원격 키가 없어도 원격 목록에 다시 들어간 할 일은 보관함에서 뺀다`() {
        val trashDoc = TodoTrash.put(
            TodoDocument.withTodos(TestDocs.empty(), listOf(todo("td_revived")), stamp),
            listOf(entry("td_revived", "2026-12-10T00:00:00.000Z"), entry("td_gone", "2026-12-09T00:00:00.000Z")),
        )
        val remote = TodoDocument.withTodos(TestDocs.sample(), listOf(todo("td_revived")), stamp)
        assertEquals(listOf("td_gone"), TodoSync.trashAfterPull(trashDoc, remote).map { it.id })
    }

    @Test
    fun `보관함을 두 번 올려도 같다`() {
        val local = TodoTrash.put(
            TodoDocument.withTodos(TestDocs.empty(), TestDocs.localTodos(), stamp),
            listOf(entry("td_trash", "2026-12-10T00:00:00.000Z")),
        )
        val once = TodoSync.buildUpload(local, TestDocs.sample(), stamp, stamp)
        val twice = TodoSync.buildUpload(once, once, stamp, stamp)
        assertEquals(Json.encode(once), Json.encode(twice))
    }
}
