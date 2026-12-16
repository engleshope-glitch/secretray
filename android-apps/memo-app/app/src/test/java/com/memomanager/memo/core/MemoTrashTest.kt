package com.memomanager.memo.core

import com.memomanager.memo.core.json.Json
import com.memomanager.memo.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoTrashTest {

    private fun memo(id: String, text: String = "메모 $id", created: String = "2026-12-01T00:00:00.000Z"): Memo =
        Memo.ofText(
            id = id,
            text = text,
            kind = MemoKinds.WORK,
            createdAt = created,
            updatedAt = created,
        )

    private fun trashed(id: String, deletedAt: String, text: String = "메모 $id"): TrashedMemo =
        TrashedMemo(memo(id, text), deletedAt)

    @Test
    fun `보관함 원소는 메모 모양에 deletedAt 을 더한 것이다`() {
        val entry = trashed("mm_a", "2026-12-10T05:00:00.000Z", "장보기 목록")
        val json = entry.toJson()

        assertEquals("mm_a", json.string("id"))
        assertEquals("장보기 목록", json.string("text"))
        assertEquals("2026-12-10T05:00:00.000Z", json.string("deletedAt"))
        // 메모 자체의 필드는 그대로 (text 다음 color·kind·pinned·createdAt·updatedAt)
        assertEquals("yellow", json.string("color"))
        assertEquals("work", json.string("kind"))
        assertEquals("2026-12-01T00:00:00.000Z", json.string("createdAt"))
        // deletedAt 은 맨 끝
        assertEquals("deletedAt", json.keys.last())
    }

    @Test
    fun `문서에서 읽으면 최근에 지운 것이 먼저다`() {
        val doc = MemoTrash.put(
            TestDocs.empty(),
            listOf(
                trashed("mm_old", "2026-12-01T00:00:00.000Z"),
                trashed("mm_new", "2026-12-09T00:00:00.000Z"),
                trashed("mm_mid", "2026-12-05T00:00:00.000Z"),
            ),
        )
        val read = MemoTrash.fromDocument(doc)
        assertEquals(listOf("mm_new", "mm_mid", "mm_old"), read.map { it.id })
        assertEquals("2026-12-09T00:00:00.000Z", read[0].deletedAt)
    }

    @Test
    fun `보관함에 넣어도 목록에는 남지 않는다`() {
        val doc = MemoTrash.put(TestDocs.localDocument(), listOf(trashed("mm_local1", "2026-12-10T00:00:00.000Z")))
        // TestDocs.localDocument() 의 memos[] 는 그대로 — 보관함 쓰기는 memos 를 건드리지 않는다
        assertEquals(listOf("mm_local1", "mm_local2"), Memos.fromDocument(doc).map { it.id })
        assertEquals(listOf("mm_local1"), MemoTrash.fromDocument(doc).map { it.id })
    }

    @Test
    fun `보관함을 써도 다른 영역은 바이트까지 같다`() {
        val remote = TestDocs.sample()
        val before = Json.encode(remote["events"]!!)
        val out = MemoTrash.put(remote, listOf(trashed("mm_x", "2026-12-10T00:00:00.000Z")))

        for (key in remote.keys) {
            if (key == MemoTrash.KEY) continue
            assertEquals("다른 영역이 바뀌었습니다: $key", Json.encode(remote[key]!!), Json.encode(out[key]!!))
        }
        assertEquals(before, Json.encode(out["events"]!!))
        // 원본은 그대로
        assertFalse(remote.contains(MemoTrash.KEY))
    }

    @Test
    fun `같은 메모를 두 번 지우면 한 줄만 남고 시각만 새로 찍힌다`() {
        val first = MemoTrash.add(emptyList(), memo("mm_a"), "2026-12-09T00:00:00.000Z")
        val second = MemoTrash.add(first, memo("mm_a"), "2026-12-10T00:00:00.000Z")
        assertEquals(1, second.size)
        assertEquals("2026-12-10T00:00:00.000Z", second[0].deletedAt)
    }

    @Test
    fun `보관함은 최대 개수까지만 남긴다`() {
        var list = emptyList<TrashedMemo>()
        for (i in 0 until MemoTrash.MAX + 5) {
            list = MemoTrash.add(list, memo("mm_$i"), Memos.toIso(1_000_000L * i))
        }
        assertEquals(MemoTrash.MAX, list.size)
        // 가장 최근에 지운 것이 남는다
        assertEquals("mm_${MemoTrash.MAX + 4}", list.first().id)
        assertTrue(list.none { it.id == "mm_0" })
    }

    @Test
    fun `복구·영구 삭제는 id 로 찾고 뺀다`() {
        val list = listOf(trashed("mm_a", "2026-12-09T00:00:00.000Z"), trashed("mm_b", "2026-12-08T00:00:00.000Z"))
        assertEquals("mm_b", MemoTrash.find(list, "mm_b")?.id)
        assertNull(MemoTrash.find(list, "mm_z"))
        assertEquals(listOf("mm_a"), MemoTrash.remove(list, "mm_b").map { it.id })
        assertEquals(setOf("mm_a", "mm_b"), MemoTrash.ids(list))
    }

    @Test
    fun `두 보관함을 id 로 합치고 더 늦게 지운 쪽을 남긴다`() {
        val a = listOf(trashed("mm_a", "2026-12-01T00:00:00.000Z"), trashed("mm_b", "2026-12-02T00:00:00.000Z"))
        val b = listOf(trashed("mm_b", "2026-12-09T00:00:00.000Z"), trashed("mm_c", "2026-12-03T00:00:00.000Z"))
        val merged = MemoTrash.merge(a, b)
        assertEquals(listOf("mm_b", "mm_c", "mm_a"), merged.map { it.id })
        assertEquals("2026-12-09T00:00:00.000Z", merged.first().deletedAt)
    }

    @Test
    fun `목록에 다시 들어간 메모는 보관함에서 뺀다`() {
        val live = listOf(memo("mm_a"), memo("mm_b"))
        val trash = listOf(trashed("mm_a", "2026-12-01T00:00:00.000Z"), trashed("mm_c", "2026-12-02T00:00:00.000Z"))
        assertEquals(listOf("mm_c"), MemoTrash.withoutLive(trash, live).map { it.id })
        assertEquals(trash, MemoTrash.withoutLive(trash, emptyList()))
    }

    @Test
    fun `키가 없는 예전 저장분에는 보관함 키를 만들지 않는다`() {
        val doc = TestDocs.sample()
        assertFalse(doc.contains(MemoTrash.KEY))
        assertEquals(emptyList<TrashedMemo>(), MemoTrash.fromDocument(doc))
        // 빈 보관함을 "쓰면" 키가 생긴다(전체 비우기를 클라우드까지 알려야 하므로)
        assertTrue(MemoTrash.put(doc, emptyList()).contains(MemoTrash.KEY))
    }

    @Test
    fun `삭제 일시는 사람이 읽는 표기로 보여 준다`() {
        val label = MemoTrash.deletedLabel(
            "2026-12-10T03:04:00.000Z",
            nowMillis = Memos.parseMillis("2026-12-10T05:00:00.000Z")!!,
            zone = java.time.ZoneId.of("Asia/Seoul"),
        )
        assertEquals("오늘 12:04", label)
    }

    @Test
    fun `제목이 있는 메모도 제목·본문 모양 그대로 보관한다`() {
        val titled = Memo(
            id = "mm_title",
            title = "지붕 자재",
            body = "발주 확인",
            kind = MemoKinds.PERSONAL,
            createdAt = "2026-12-01T00:00:00.000Z",
            updatedAt = "2026-12-01T00:00:00.000Z",
        )
        val entry = TrashedMemo(titled, "2026-12-10T00:00:00.000Z")
        val doc = MemoTrash.put(TestDocs.empty(), listOf(entry))
        val read = MemoTrash.fromDocument(doc).first()
        assertEquals("지붕 자재", read.memo.title)
        assertEquals("발주 확인", read.memo.body)
        assertEquals("지붕 자재\n발주 확인", read.memo.text)
        assertNotNull(MemoTrash.find(MemoTrash.fromDocument(doc), "mm_title"))
    }

    @Test
    fun `중복 id 와 깨진 원소는 건너뛴다`() {
        val doc = JsonValue.Obj.of(
            "memos" to JsonValue.Arr(),
            MemoTrash.KEY to JsonValue.Arr(
                mutableListOf(
                    trashed("mm_a", "2026-12-02T00:00:00.000Z").toJson(),
                    trashed("mm_a", "2026-12-03T00:00:00.000Z").toJson(),
                    JsonValue.Str("깨진 값"),
                    JsonValue.Obj.of(
                        "id" to JsonValue.Str("mm_b"),
                        "text" to JsonValue.Str(""),
                        "deletedAt" to JsonValue.Str("2026-12-01T00:00:00.000Z"),
                    ),
                ),
            ),
        )
        val read = MemoTrash.fromDocument(doc)
        assertEquals(listOf("mm_a"), read.map { it.id })
        assertEquals("2026-12-02T00:00:00.000Z", read[0].deletedAt)
    }

    @Test
    fun `deletedAt 이 없으면 메모 수정 시각을 지운 시각으로 쓴다`() {
        val doc = JsonValue.Obj.of(
            MemoTrash.KEY to JsonValue.Arr(
                mutableListOf(
                    JsonValue.Obj.of(
                        "id" to JsonValue.Str("mm_a"),
                        "text" to JsonValue.Str("메모"),
                        "updatedAt" to JsonValue.Str("2026-12-04T00:00:00.000Z"),
                    ),
                ),
            ),
        )
        assertEquals("2026-12-04T00:00:00.000Z", MemoTrash.fromDocument(doc).first().deletedAt)
    }
}
