package com.todomanager.todo.core

import com.todomanager.todo.core.json.Json
import com.todomanager.todo.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 분류 추가·이름 수정·삭제가 **할 일을 잃지 않는지**, 그리고 그 결과가
 * Supabase 문서(`secretary_state.data`)로 그대로 오가는지 확인한다.
 */
class CategoryEditsTest {

    private val now = "2026-12-03T01:00:00.000Z"

    /** 업무 2(하나는 완료)·개인 1·쇼핑 2 가 섞인 문서. 다른 영역(일정·메모)도 들어 있다. */
    private fun sampleDoc(): JsonValue.Obj {
        val base = TestDocs.sample()
        val todos = listOf(
            Todo("td_w1", "견적서", Categories.WORK, pinned = true, createdAt = "2026-12-01T00:00:00.000Z"),
            Todo("td_w2", "회의록", Categories.WORK, done = true, createdAt = "2026-12-01T01:00:00.000Z"),
            Todo("td_p1", "장보기", Categories.PERSONAL, createdAt = "2026-12-01T02:00:00.000Z"),
            Todo("td_s1", "세제 사기", "cat_shop", createdAt = "2026-12-01T03:00:00.000Z"),
            Todo("td_s2", "선물 고르기", "cat_shop", createdAt = "2026-12-01T04:00:00.000Z"),
        )
        val withTodos = TodoDocument.withTodos(base, todos, now)
        val categories = Categories.defaults() + TodoCategory("cat_shop", "쇼핑", "🛍", CategoryColor.VIOLET, now)
        return Categories.withCategories(withTodos, categories, now)
    }

    @Test
    fun `분류를 더하면 문서에 저장되고 할 일은 그대로`() {
        val doc = sampleDoc()
        val before = Todos.fromDocument(doc)
        val outcome = CategoryEdits.add(doc, "건강", "🏃", CategoryColor.TEAL, now)!!
        assertEquals(4, outcome.categories.size)
        assertEquals("건강", outcome.categories.last().name)
        assertEquals(CategoryColor.TEAL, outcome.categories.last().color)
        assertEquals(before, Todos.fromDocument(outcome.doc))
        assertEquals(4, Categories.fromDocument(outcome.doc).size)
        // 같은 영역(todos) 시각은 새 시각으로, 다른 영역은 그대로.
        assertEquals(now, TodoDocument.ownStamp(outcome.doc))
        assertEquals(TodoSync.otherDomainsFingerprint(doc), TodoSync.otherDomainsFingerprint(outcome.doc))
        // 일정 영역 시각은 손대지 않는다.
        assertEquals(TodoDocument.ownStamp(doc, "events"), TodoDocument.ownStamp(outcome.doc, "events"))
    }

    @Test
    fun `분류가 12개면 더할 수 없다`() {
        var doc = TestDocs.sample()
        repeat(Categories.MAX - 2) { i ->
            doc = CategoryEdits.add(doc, "분류 $i", "", null, now)!!.doc
        }
        assertEquals(Categories.MAX, Categories.fromDocument(doc).size)
        assertNull(CategoryEdits.add(doc, "하나 더", "", null, now))
    }

    @Test
    fun `이름을 바꿔도 id 와 그 분류의 할 일이 그대로 남는다`() {
        val doc = sampleDoc()
        val outcome = CategoryEdits.update(doc, Categories.WORK, "회사", "🏢", CategoryColor.TEAL, now)!!
        val work = outcome.categories.first { it.id == Categories.WORK }
        assertEquals("회사", work.name)
        assertEquals("🏢", work.emoji)
        assertEquals(CategoryColor.TEAL, work.color)
        // 할 일의 kind 는 id 그대로라 하나도 바뀌지 않는다.
        assertEquals(
            Todos.fromDocument(doc).map { it.id to it.kind },
            Todos.fromDocument(outcome.doc).map { it.id to it.kind },
        )
    }

    @Test
    fun `이름이 비면 수정하지 않는다`() {
        assertNull(CategoryEdits.update(sampleDoc(), Categories.WORK, "   ", "", CategoryColor.GREEN, now))
        assertNull(CategoryEdits.update(sampleDoc(), "cat_none", "x", "", CategoryColor.GREEN, now))
    }

    @Test
    fun `분류를 지우면 그 할 일은 개인으로 옮겨지고 하나도 잃지 않는다`() {
        val doc = sampleDoc()
        val before = Todos.fromDocument(doc)
        val outcome = CategoryEdits.delete(doc, "cat_shop", now = now)!!

        // 쇼핑 2개가 개인으로 이동, 할 일 개수는 그대로.
        assertEquals(2, outcome.moved)
        assertEquals("쇼핑", outcome.removed?.name)
        assertEquals(2, outcome.categories.size)
        assertTrue(outcome.categories.none { it.id == "cat_shop" })

        val after = Todos.fromDocument(outcome.doc)
        assertEquals(before.size, after.size)
        assertEquals(before.map { it.id }, after.map { it.id })
        assertEquals(Categories.PERSONAL, after.first { it.id == "td_s1" }.kind)
        assertEquals(Categories.PERSONAL, after.first { it.id == "td_s2" }.kind)
        assertEquals("세제 사기", after.first { it.id == "td_s1" }.text)
        // 옮겨진 할 일의 완료 여부·고정은 그대로.
        assertEquals(before.first { it.id == "td_s2" }.done, after.first { it.id == "td_s2" }.done)
        // 다른 분류의 할 일은 손대지 않는다.
        assertEquals(Categories.WORK, after.first { it.id == "td_w1" }.kind)
        // 다른 영역도 그대로.
        assertEquals(TodoSync.otherDomainsFingerprint(doc), TodoSync.otherDomainsFingerprint(outcome.doc))
    }

    @Test
    fun `옮겨 갈 분류를 고를 수 있다`() {
        val outcome = CategoryEdits.delete(sampleDoc(), "cat_shop", moveToId = Categories.WORK, now = now)!!
        assertEquals(Categories.WORK, Todos.fromDocument(outcome.doc).first { it.id == "td_s1" }.kind)
    }

    @Test
    fun `마지막 하나는 지울 수 없다`() {
        var doc = TestDocs.sample()
        doc = CategoryEdits.delete(doc, Categories.PERSONAL, now = now)!!.doc
        assertEquals(1, Categories.fromDocument(doc).size)
        assertNull(CategoryEdits.delete(doc, Categories.WORK, now = now))
    }

    @Test
    fun `없는 분류를 지우면 아무것도 바뀌지 않는다`() {
        val doc = sampleDoc()
        assertNull(CategoryEdits.delete(doc, "cat_none", now = now))
        assertEquals(Json.encode(doc), Json.encode(sampleDoc()))
    }

    @Test
    fun `분류 순서를 바꾸면 탭 순서가 바뀐다`() {
        val doc = sampleDoc()
        val outcome = CategoryEdits.reorder(
            doc,
            listOf("cat_shop", Categories.PERSONAL, Categories.WORK),
            now,
        )!!
        assertEquals(listOf("cat_shop", "personal", "work"), outcome.categories.map { it.id })
        assertEquals(5, Todos.fromDocument(outcome.doc).size)
    }

    @Test
    fun `분류가 든 문서는 JSON 왕복과 Supabase 업로드에 그대로 실린다`() {
        val doc = sampleDoc()

        // 1) JSON 직렬화 → 파싱(서버 jsonb 에 넣었다가 꺼내는 것과 같다).
        val encoded = Json.encode(doc)
        val decoded = Json.parseObjectOrNull(encoded)!!
        assertEquals(
            Categories.fromDocument(doc).map { it.id to it.name },
            Categories.fromDocument(decoded).map { it.id to it.name },
        )
        assertEquals(Todos.fromDocument(doc), Todos.fromDocument(decoded))

        // 2) 올릴 문서에도 분류가 실린다.
        val upload = TodoSync.buildUpload(doc, decoded, now, now)
        assertEquals(3, Categories.fromDocument(upload).size)
        assertEquals("쇼핑", Categories.fromDocument(upload).first { it.id == "cat_shop" }.name)

        // 3) 다른 기기가 내려받아도(그대로 복사) 분류가 남는다.
        val adopted = TodoSync.adoptRemote(upload)
        assertEquals(
            Categories.fromDocument(doc).map { it.id },
            Categories.fromDocument(adopted).map { it.id },
        )
        assertTrue(Categories.hasStored(adopted))
    }

    @Test
    fun `분류가 없는 예전 기기에서 올려도 원격의 분류를 지우지 않는다`() {
        val remote = sampleDoc()
        val oldLocal = TestDocs.empty(now) // todoCategories 키가 없는 v1.0.4 이하 문서
        val upload = TodoSync.buildUpload(oldLocal, remote, now, now)
        assertEquals(3, Categories.fromDocument(upload).size)
        assertEquals("쇼핑", Categories.fromDocument(upload).first { it.id == "cat_shop" }.name)
    }

    @Test
    fun `분류만 있고 할 일이 없어도 문서에 남는다`() {
        val doc = CategoryEdits.add(TestDocs.empty(now), "쇼핑", "🛍", CategoryColor.VIOLET, now)!!.doc
        assertTrue(Todos.fromDocument(doc).isEmpty())
        assertEquals(3, Categories.fromDocument(doc).size)
        // 이 상태를 올려도 빈 목록으로 덮어쓰지 않는다.
        val upload = TodoSync.buildUpload(doc, null, now, now)
        assertEquals(3, Categories.fromDocument(upload).size)
        assertNotNull(upload.arr(Categories.KEY))
    }

    @Test
    fun `분류를 지운 문서도 다른 영역을 건드리지 않고 올라간다`() {
        val remote = sampleDoc()
        val local = CategoryEdits.delete(remote, "cat_shop", now = now)!!.doc
        val upload = TodoSync.buildUpload(local, remote, now, now)
        assertTrue(TodoSync.changedOtherDomains(remote, upload).isEmpty())
        assertFalse(Categories.hasStored(upload) && Categories.fromDocument(upload).any { it.id == "cat_shop" })
        assertEquals(2, Categories.fromDocument(upload).size)
        assertEquals(5, Todos.fromDocument(upload).size)
    }
}
