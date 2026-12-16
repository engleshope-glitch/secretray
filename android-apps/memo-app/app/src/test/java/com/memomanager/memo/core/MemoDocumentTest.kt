package com.memomanager.memo.core

import com.memomanager.memo.core.json.Json
import com.memomanager.memo.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoDocumentTest {

    @Test
    fun `메모를 써 넣어도 다른 영역은 바이트까지 같다`() {
        val remote = TestDocs.sample()
        val stamp = "2026-12-02T09:00:00.000Z"
        val out = MemoDocument.withMemos(remote, TestDocs.localMemos(), stamp)

        for (key in remote.keys) {
            if (key == "memos" || key == "meta") continue
            assertEquals(
                "다른 영역이 바뀌었습니다: $key",
                Json.encode(remote[key]!!),
                Json.encode(out[key]!!),
            )
        }
    }

    @Test
    fun `다른 영역의 수정 시각 표시는 그대로`() {
        val remote = TestDocs.sample()
        val out = MemoDocument.withMemos(remote, TestDocs.localMemos(), "2026-12-02T09:00:00.000Z")
        val before = remote.obj("meta")!!.obj("domains")!!
        val after = out.obj("meta")!!.obj("domains")!!
        for (key in before.keys) {
            if (key == "memos") continue
            assertEquals(Json.encode(before[key]!!), Json.encode(after[key]!!))
        }
        assertEquals("2026-12-02T09:00:00.000Z", after.string("memos"))
    }

    @Test
    fun `원본 문서는 건드리지 않는다`() {
        val remote = TestDocs.sample()
        val memosJsonBefore = Json.encode(remote.arr("memos")!!)
        MemoDocument.withMemos(remote, TestDocs.localMemos(), "2026-12-02T09:00:00.000Z")
        assertEquals(memosJsonBefore, Json.encode(remote.arr("memos")!!))
        assertEquals("2026-11-29T12:00:00.000Z", remote.obj("meta")!!.obj("domains")!!.string("memos"))
    }

    @Test
    fun `메모 시각이 문서 시각보다 뒤면 문서 시각도 따라 올라간다`() {
        val remote = TestDocs.sample()
        val out = MemoDocument.withMemos(remote, TestDocs.localMemos(), "2026-12-02T09:00:00.000Z")
        assertEquals("2026-12-02T09:00:00.000Z", MemoDocument.updatedAt(out))
    }

    @Test
    fun `메모 시각이 문서 시각보다 앞서도 문서 시각을 되돌리지 않는다`() {
        val remote = TestDocs.sample()
        val out = MemoDocument.withMemos(remote, TestDocs.localMemos(), "2026-11-01T00:00:00.000Z")
        assertEquals("2026-12-01T10:00:00.000Z", MemoDocument.updatedAt(out))
    }

    @Test
    fun `문서가 없으면 메모만 든 최소 문서를 만든다`() {
        val out = MemoDocument.withMemos(null, TestDocs.localMemos(), "2026-12-02T09:00:00.000Z")
        assertEquals(setOf("version", "meta", "memos"), out.keys)
        assertEquals(2, Memos.fromDocument(out).size)
        assertEquals("2026-12-02T09:00:00.000Z", MemoDocument.ownStamp(out))
    }

    @Test
    fun `영역 시각은 표시가 없으면 문서 시각으로 대신한다`() {
        val doc = TestDocs.empty("2026-12-02T03:00:00.000Z")
        assertEquals("", MemoDocument.ownStamp(doc))
        assertEquals("2026-12-02T03:00:00.000Z", MemoDocument.effectiveStamp(doc))
        assertEquals("", MemoDocument.ownStamp(null))
    }

    @Test
    fun `메모가 없는 문서인지 판단한다`() {
        assertTrue(MemoDocument.hasNoMemos(TestDocs.empty()))
        assertFalse(MemoDocument.hasNoMemos(TestDocs.sample()))
        assertTrue(MemoDocument.hasNoMemos(null))
    }

    @Test
    fun `메모는 300개까지만 쓴다`() {
        val many = (0 until 320).map {
            Memo.ofText(
                id = "mm_$it",
                text = "메모 $it",
                createdAt = "2026-12-02T00:00:00.000Z",
                updatedAt = "2026-12-02T00:00:00.000Z",
            )
        }
        val out = MemoDocument.withMemos(TestDocs.empty(), many, "2026-12-02T09:00:00.000Z")
        assertEquals(300, out.arr("memos")!!.size)
    }

    @Test
    fun `시각 비교는 문자열이 아니라 실제 시각으로 한다`() {
        // 같은 순간을 다른 표기로 적어도 같게 본다.
        assertFalse(MemoDocument.isAfter("2026-12-02T09:00:00+09:00", "2026-12-02T00:00:00.000Z"))
        assertTrue(MemoDocument.isAfter("2026-12-02T00:00:01.000Z", "2026-12-02T00:00:00.000Z"))
        assertTrue(MemoDocument.isAfter("2026-12-02T00:00:01.000Z", ""))
        assertFalse(MemoDocument.isAfter("", "2026-12-02T00:00:00.000Z"))
    }

    @Test
    fun `웹 문서의 메모 원소를 그대로 읽는다`() {
        val memos = Memos.fromDocument(TestDocs.sample())
        assertEquals(1, memos.size)
        assertEquals("mm_remote1", memos[0].id)
        assertEquals(MemoColor.SKY, memos[0].color)
        assertEquals(MemoKinds.PERSONAL, memos[0].kind)
    }

    // ------------------------------ v1.0.7 맞춤 분류 ------------------------------

    private fun kind(id: String, name: String, deleted: Boolean = false) = MemoKindDef(
        id = id,
        name = name,
        color = MemoColor.PINK,
        emoji = "🛒",
        createdAt = "2026-12-03T00:00:00.000Z",
        updatedAt = "2026-12-03T00:00:00.000Z",
        deleted = deleted,
    )

    @Test
    fun `분류 목록도 문서에 함께 쓴다`() {
        val out = MemoDocument.withMemos(
            TestDocs.empty(),
            TestDocs.localMemos(),
            "2026-12-02T09:00:00.000Z",
            listOf(kind("k_shop", "쇼핑")),
        )
        val arr = out.arr(MemoKinds.KEY)!!
        assertEquals(1, arr.size)
        assertEquals("k_shop", (arr.items[0] as JsonValue.Obj).string("id"))
        // 읽어 들이면 화면용 목록이 된다.
        assertEquals(listOf("work", "personal", "k_shop"), MemoKinds.visible(MemoKinds.parse(out)).map { it.id })
    }

    @Test
    fun `맞춤 분류가 없으면 문서에 빈 목록 키를 만들지 않는다`() {
        val out = MemoDocument.withMemos(TestDocs.empty(), TestDocs.localMemos(), "2026-12-02T09:00:00.000Z")
        assertFalse(out.contains(MemoKinds.KEY))
        // 원격에 이미 있던 목록은 그대로 둔다.
        val remote = TestDocs.empty()
        remote.put(MemoKinds.KEY, MemoKinds.toArray(listOf(kind("k_shop", "쇼핑"))))
        val kept = MemoDocument.withMemos(remote, TestDocs.localMemos(), "2026-12-02T09:00:00.000Z")
        assertEquals(1, kept.arr(MemoKinds.KEY)!!.size)
    }

    @Test
    fun `분류를 써도 다른 영역은 그대로다`() {
        val remote = TestDocs.sample()
        val out = MemoDocument.withMemos(
            remote,
            TestDocs.localMemos(),
            "2026-12-02T09:00:00.000Z",
            listOf(kind("k_shop", "쇼핑")),
        )
        for (key in remote.keys) {
            if (key == "memos" || key == "meta") continue
            assertEquals(Json.encode(remote[key]!!), Json.encode(out[key]!!))
        }
    }

    @Test
    fun `분류 목록은 문서에 쓴 그대로 다시 읽힌다`() {
        val kinds = listOf(kind("k_shop", "쇼핑"), kind("k_old", "옛날", deleted = true))
        val out = MemoDocument.withMemos(TestDocs.empty(), TestDocs.localMemos(), "2026-12-02T09:00:00.000Z", kinds)
        val parsed = MemoKinds.parse(out)
        assertEquals(listOf("k_shop", "k_old"), parsed.map { it.id })
        assertEquals(kinds, parsed)
    }
}
