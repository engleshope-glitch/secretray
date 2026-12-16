package com.memomanager.memo.core

import com.memomanager.memo.core.json.Json
import com.memomanager.memo.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoSyncTest {

    private val stamp = "2026-12-02T09:00:00.000Z"

    @Test
    fun `올릴 문서는 원격의 다른 영역을 그대로 담는다`() {
        val remote = TestDocs.sample()
        val local = TestDocs.localDocument()
        val upload = MemoSync.buildUpload(local, remote, stamp, stamp)

        for (key in remote.keys) {
            if (key == "memos" || key == "meta") continue
            assertEquals(
                "다른 영역이 바뀌었습니다: $key",
                Json.encode(remote[key]!!),
                Json.encode(upload[key]!!),
            )
        }
        assertTrue(MemoSync.changedOtherDomains(remote, upload).isEmpty())
        assertTrue(MemoSync.keepsOtherDomains(remote, upload))
    }

    @Test
    fun `올릴 문서의 메모는 이 기기 메모와 같다`() {
        val upload = MemoSync.buildUpload(TestDocs.localDocument(), TestDocs.sample(), stamp, stamp)
        val uploaded = Memos.fromDocument(upload)
        assertEquals(listOf("mm_local1", "mm_local2"), uploaded.map { it.id })
        assertEquals("지붕 자재 발주 확인", uploaded[0].text)
        assertTrue(uploaded[0].pinned)
        assertEquals(MemoColor.MINT, uploaded[1].color)
    }

    @Test
    fun `메모 영역 시각만 새로 찍고 다른 영역 시각은 그대로`() {
        val remote = TestDocs.sample()
        val upload = MemoSync.buildUpload(TestDocs.localDocument(), remote, stamp, stamp)
        val before = remote.obj("meta")!!.obj("domains")!!
        val after = upload.obj("meta")!!.obj("domains")!!
        assertEquals(stamp, after.string("memos"))
        for (key in before.keys) {
            if (key == "memos") continue
            assertEquals(Json.encode(before[key]!!), Json.encode(after[key]!!))
        }
    }

    @Test
    fun `문서의 다른 meta 값도 그대로`() {
        val remote = TestDocs.sample()
        val upload = MemoSync.buildUpload(TestDocs.localDocument(), remote, stamp, stamp)
        val before = remote.obj("meta")!!
        val after = upload.obj("meta")!!
        assertEquals(before.string("createdAt"), after.string("createdAt"))
        assertEquals(Json.encode(before["welcomeDismissed"]!!), Json.encode(after["welcomeDismissed"]!!))
    }

    @Test
    fun `키와 키 순서가 유지된다`() {
        val remote = TestDocs.sample()
        val upload = MemoSync.buildUpload(TestDocs.localDocument(), remote, stamp, stamp)
        assertEquals(remote.keys.toList(), upload.keys.toList())
    }

    @Test
    fun `숫자 표기도 그대로 되돌려 보낸다`() {
        val remote = TestDocs.sample()
        val upload = MemoSync.buildUpload(TestDocs.localDocument(), remote, stamp, stamp)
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
        val upload = MemoSync.buildUpload(TestDocs.localDocument(), remote, stamp, stamp)
        val tampered = upload.deepCopy()
        tampered.put("events", JsonValue.Arr())
        assertEquals(listOf("events"), MemoSync.changedOtherDomains(remote, tampered))

        val tampered2 = upload.deepCopy()
        tampered2.obj("meta")!!.obj("domains")!!.put("todos", JsonValue.Str("2026-12-02T09:00:00.000Z"))
        assertEquals(listOf("meta.domains.todos"), MemoSync.changedOtherDomains(remote, tampered2))
    }

    @Test
    fun `지문은 메모가 바뀌어도 같다`() {
        val remote = TestDocs.sample()
        val uploadA = MemoSync.buildUpload(TestDocs.localDocument(), remote, stamp, stamp)
        val uploadB = MemoSync.buildUpload(TestDocs.empty(), remote, stamp, stamp)
        assertEquals(
            MemoSync.otherDomainsFingerprint(remote),
            MemoSync.otherDomainsFingerprint(uploadA),
        )
        assertEquals(
            MemoSync.otherDomainsFingerprint(uploadA),
            MemoSync.otherDomainsFingerprint(uploadB),
        )
    }

    @Test
    fun `원격에 메모가 없던 문서에도 메모를 더한다`() {
        val remote = TestDocs.sample()
        remote.remove("memos")
        val upload = MemoSync.buildUpload(TestDocs.localDocument(), remote, stamp, stamp)
        assertEquals(2, Memos.fromDocument(upload).size)
        assertTrue(MemoSync.changedOtherDomains(remote, upload).isEmpty())
        // 키 순서: 기존 키들이 먼저, 새 memos 는 끝에 붙는다.
        assertEquals(remote.keys.toList() + "memos", upload.keys.toList())
    }

    @Test
    fun `원격 줄이 없으면 메모만 든 문서를 만든다`() {
        val upload = MemoSync.buildUpload(TestDocs.localDocument(), null, stamp, stamp)
        assertEquals(setOf("version", "meta", "memos"), upload.keys)
        assertEquals(stamp, MemoDocument.ownStamp(upload))
        assertEquals(2, Memos.fromDocument(upload).size)
    }

    @Test
    fun `메모가 더 새로우면 올린다`() {
        val remote = TestDocs.sample()
        val local = TestDocs.localDocument(stamp = "2026-12-02T09:00:00.000Z")
        val decision = MemoSync.decide(local, remote, dirty = false)
        assertEquals(MemoSync.Action.PUSH, decision.action)
        assertEquals("local-newer", decision.reason)
    }

    @Test
    fun `원격 메모가 더 새로우면 내려받는다`() {
        val remote = TestDocs.sample()
        remote.obj("meta")!!.obj("domains")!!.put("memos", JsonValue.Str("2026-12-03T09:00:00.000Z"))
        val local = TestDocs.localDocument(stamp = "2026-12-02T09:00:00.000Z")
        val decision = MemoSync.decide(local, remote, dirty = false)
        assertEquals(MemoSync.Action.PULL, decision.action)
        assertEquals("remote-newer", decision.reason)
    }

    @Test
    fun `아직 안 올린 변경이 있으면 같은 시각일 때 이 기기가 이긴다`() {
        val remote = TestDocs.sample()
        remote.obj("meta")!!.obj("domains")!!.put("memos", JsonValue.Str(stamp))
        val local = TestDocs.localDocument(stamp = stamp)
        assertEquals(MemoSync.Action.PUSH, MemoSync.decide(local, remote, dirty = true).action)
        assertEquals(MemoSync.Action.NONE, MemoSync.decide(local, remote, dirty = false).action)
    }

    @Test
    fun `안 올린 변경이 있어도 원격이 더 새로우면 원격을 따른다`() {
        val remote = TestDocs.sample()
        remote.obj("meta")!!.obj("domains")!!.put("memos", JsonValue.Str("2026-12-04T00:00:00.000Z"))
        val local = TestDocs.localDocument(stamp = stamp)
        assertEquals(MemoSync.Action.PULL, MemoSync.decide(local, remote, dirty = true).action)
    }

    @Test
    fun `원격 줄이 없으면 올리기`() {
        assertEquals(MemoSync.Action.PUSH, MemoSync.decide(TestDocs.localDocument(), null, dirty = false).action)
    }

    @Test
    fun `시각 표시가 없는 예전 저장분 처리`() {
        val remote = TestDocs.sample()
        remote.obj("meta")!!.obj("domains")!!.remove("memos")
        val localNoStamp = TestDocs.empty()
        // 이 기기에 메모가 없으면 원격을 받는다.
        assertEquals(MemoSync.Action.PULL, MemoSync.decide(localNoStamp, remote, dirty = false).action)
        // 이 기기에만 메모가 있으면 올린다.
        val localWithMemos = TestDocs.localDocument()
        localWithMemos.obj("meta")!!.obj("domains")!!.remove("memos")
        // 양쪽 다 메모가 있는데 표시가 없으면 웹과 같이 원격을 따른다.
        assertEquals(MemoSync.Action.PULL, MemoSync.decide(localWithMemos, remote, dirty = false).action)
        // 원격에 메모가 없고 이 기기에만 있으면 올린다.
        val remoteEmpty = TestDocs.sample()
        remoteEmpty.put("memos", JsonValue.Arr())
        remoteEmpty.obj("meta")!!.obj("domains")!!.remove("memos")
        assertEquals(MemoSync.Action.PUSH, MemoSync.decide(localWithMemos, remoteEmpty, dirty = false).action)
    }

    @Test
    fun `한쪽에만 시각 표시가 있으면 그 표시가 있는 쪽을 따른다`() {
        val remote = TestDocs.sample()
        remote.obj("meta")!!.obj("domains")!!.remove("memos")
        assertEquals(
            MemoSync.Action.PUSH,
            MemoSync.decide(TestDocs.localDocument(), remote, dirty = false).action,
        )

        val local = TestDocs.empty()
        assertEquals(
            MemoSync.Action.PULL,
            MemoSync.decide(local, TestDocs.sample(), dirty = false).action,
        )
    }

    @Test
    fun `내려받기는 원격 문서를 그대로 복사한다`() {
        val remote = TestDocs.sample()
        val adopted = MemoSync.adoptRemote(remote)
        assertEquals(Json.encode(remote), Json.encode(adopted))
        // 복사본을 고쳐도 원격 표본은 그대로
        adopted.put("events", JsonValue.Arr())
        assertNotEquals(Json.encode(remote), Json.encode(adopted))
        assertFalse(MemoDocument.hasNoMemos(remote))
    }

    @Test
    fun `올린 문서를 다시 올려도 메모가 중복되지 않는다`() {
        val remote = TestDocs.sample()
        val once = MemoSync.buildUpload(TestDocs.localDocument(), remote, stamp, stamp)
        val twice = MemoSync.buildUpload(once, once, stamp, stamp)
        assertEquals(Memos.fromDocument(once).map { it.id }, Memos.fromDocument(twice).map { it.id })
        assertEquals(Json.encode(once), Json.encode(twice))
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
    fun `올릴 문서는 이 기기의 분류 목록을 함께 담는다`() {
        val local = MemoDocument.withMemos(
            TestDocs.empty(),
            TestDocs.localMemos(),
            stamp,
            listOf(kind("k_shop", "쇼핑")),
        )
        val upload = MemoSync.buildUpload(local, TestDocs.sample(), stamp, stamp)
        assertEquals("k_shop", (upload.arr(MemoKinds.KEY)!!.items[0] as JsonValue.Obj).string("id"))
        // 다른 영역은 그대로이고, 분류 목록은 "메모 영역" 의 일부라 바뀌어도 된다.
        assertTrue(MemoSync.keepsOtherDomains(TestDocs.sample(), upload))
    }

    @Test
    fun `원격에만 있던 분류 목록은 지우지 않고 유지된다`() {
        val remote = TestDocs.sample()
        remote.put(MemoKinds.KEY, MemoKinds.toArray(listOf(kind("k_fam", "가족"))))
        val upload = MemoSync.buildUpload(TestDocs.localDocument(), remote, stamp, stamp)
        assertEquals(listOf("k_fam"), MemoKinds.parse(upload).map { it.id })
    }

    @Test
    fun `분류 목록이 바뀌어도 다른 영역 지문은 그대로다`() {
        val remote = TestDocs.sample()
        val local = MemoDocument.withMemos(TestDocs.empty(), TestDocs.localMemos(), stamp, listOf(kind("k_shop", "쇼핑")))
        val upload = MemoSync.buildUpload(local, remote, stamp, stamp)
        assertEquals(
            MemoSync.otherDomainsFingerprint(remote),
            MemoSync.otherDomainsFingerprint(upload),
        )
    }

    @Test
    fun `분류가 든 문서를 두 번 올려도 같다`() {
        val local = MemoDocument.withMemos(TestDocs.empty(), TestDocs.localMemos(), stamp, listOf(kind("k_shop", "쇼핑")))
        val once = MemoSync.buildUpload(local, TestDocs.sample(), stamp, stamp)
        val twice = MemoSync.buildUpload(once, once, stamp, stamp)
        assertEquals(Json.encode(once), Json.encode(twice))
        assertEquals(listOf("k_shop"), MemoKinds.parse(twice).map { it.id })
    }

    @Test
    fun `웹이 분류 목록을 지운 문서를 받아도 이 기기 목록으로 되돌린다`() {
        // 웹 저장분에는 memoKinds 가 없다 — 합치면 이 기기 목록이 남야 다음 올리기에 살아난다.
        val local = listOf(kind("k_shop", "쇼핑"))
        val remote = MemoSync.buildUpload(
            MemoDocument.withMemos(TestDocs.empty(), TestDocs.localMemos(), stamp),
            TestDocs.sample(),
            stamp,
            stamp,
        )
        assertEquals(emptyList<String>(), MemoKinds.parse(remote).map { it.id })
        assertEquals(listOf("k_shop"), MemoKinds.merge(local, MemoKinds.parse(remote)).map { it.id })
    }

    // ------------------------------ 보관함(휴지통) v1.0.12 ------------------------------

    private fun memo(id: String, created: String = "2026-12-01T00:00:00.000Z"): Memo =
        Memo.ofText(id = id, text = "메모 $id", createdAt = created, updatedAt = created)

    private fun entry(id: String, deletedAt: String): TrashedMemo = TrashedMemo(memo(id), deletedAt)

    @Test
    fun `올릴 문서는 이 기기 보관함을 함께 담는다`() {
        val local = MemoTrash.put(
            MemoDocument.withMemos(TestDocs.empty(), listOf(memo("mm_live")), stamp),
            listOf(entry("mm_trash1", "2026-12-10T01:00:00.000Z")),
        )
        val upload = MemoSync.buildUpload(local, TestDocs.sample(), stamp, stamp)
        assertEquals(listOf("mm_trash1"), MemoTrash.fromDocument(upload).map { it.id })
        // 목록에는 지운 메모가 없다
        assertEquals(listOf("mm_live"), Memos.fromDocument(upload).map { it.id })
        assertTrue(MemoSync.keepsOtherDomains(TestDocs.sample(), upload))
    }

    @Test
    fun `올릴 때 원격 보관함을 다시 합치지 않는다`() {
        // 다른 기기에서 영구 삭제·전체 비우기한 것이 합치기로 되살아나면 안 된다 — 목록(memos)처럼 이 기기가 기준.
        val remote = MemoTrash.put(
            TestDocs.sample(),
            listOf(entry("mm_remote_trash", "2026-12-09T00:00:00.000Z")),
        )
        val local = MemoTrash.put(
            MemoDocument.withMemos(TestDocs.empty(), TestDocs.localMemos(), stamp),
            listOf(entry("mm_local_trash", "2026-12-10T00:00:00.000Z")),
        )
        val upload = MemoSync.buildUpload(local, remote, stamp, stamp)
        assertEquals(listOf("mm_local_trash"), MemoTrash.fromDocument(upload).map { it.id })
        assertTrue(MemoSync.keepsOtherDomains(remote, upload))
    }

    @Test
    fun `처음 맞물릴 때는 합친 보관함을 넘겨 한 번에 올린다`() {
        // 로그인 직후(씨앗 합치기)에는 저장소가 merge 한 목록을 넘긴다 — 원격 보관함도 그대로 살아난다.
        val remote = MemoTrash.put(
            TestDocs.sample(),
            listOf(entry("mm_remote_trash", "2026-12-09T00:00:00.000Z")),
        )
        val local = MemoTrash.put(
            MemoDocument.withMemos(TestDocs.empty(), TestDocs.localMemos(), stamp),
            listOf(entry("mm_local_trash", "2026-12-10T00:00:00.000Z")),
        )
        val merged = MemoTrash.merge(MemoTrash.fromDocument(remote), MemoTrash.fromDocument(local))
        val upload = MemoSync.buildUpload(local, remote, stamp, stamp, merged)
        assertEquals(listOf("mm_local_trash", "mm_remote_trash"), MemoTrash.fromDocument(upload).map { it.id })
    }

    @Test
    fun `보관함이 양쪽 다 비었으면 예전 저장분에 키를 만들지 않는다`() {
        val upload = MemoSync.buildUpload(TestDocs.localDocument(), TestDocs.sample(), stamp, stamp)
        assertFalse(upload.contains(MemoTrash.KEY))
    }

    @Test
    fun `영구 삭제·전체 비우기는 빈 보관함으로 올려 다른 기기에서도 사라진다`() {
        val remote = MemoTrash.put(TestDocs.sample(), listOf(entry("mm_remote", "2026-12-09T00:00:00.000Z")))
        val local = MemoTrash.put(
            MemoDocument.withMemos(TestDocs.empty(), TestDocs.localMemos(), stamp),
            emptyList(),
        )
        val upload = MemoSync.buildUpload(local, remote, stamp, stamp)
        assertTrue(upload.contains(MemoTrash.KEY))
        assertEquals(0, MemoTrash.fromDocument(upload).size)
    }

    @Test
    fun `보관함이 바뀌어도 다른 영역 지문은 그대로다`() {
        val remote = TestDocs.sample()
        val local = MemoTrash.put(
            MemoDocument.withMemos(TestDocs.empty(), TestDocs.localMemos(), stamp),
            listOf(entry("mm_trash", "2026-12-10T00:00:00.000Z")),
        )
        val upload = MemoSync.buildUpload(local, remote, stamp, stamp)
        assertEquals(
            MemoSync.otherDomainsFingerprint(remote),
            MemoSync.otherDomainsFingerprint(upload),
        )
        assertTrue(MemoSync.changedOtherDomains(remote, upload).isEmpty())
    }

    @Test
    fun `원격에 보관함 키가 있으면 원격 보관함을 그대로 쓴다`() {
        val local = MemoTrash.put(TestDocs.empty(), listOf(entry("mm_local", "2026-12-10T00:00:00.000Z")))
        // 원격은 보관함을 비웠다(다른 기기에서 영구 삭제 · 전체 비우기)
        val remote = MemoTrash.put(TestDocs.sample(), emptyList())
        assertEquals(emptyList<String>(), MemoSync.trashAfterPull(local, remote).map { it.id })
    }

    @Test
    fun `원격이 보관함 키를 잃었으면 이 기기 보관함을 되살린다`() {
        // 일정수첩(웹)이 문서를 저장하며 memoTrash 를 떨어뜨린 경우
        val local = MemoTrash.put(
            MemoDocument.withMemos(TestDocs.empty(), TestDocs.localMemos(), stamp),
            listOf(entry("mm_trash", "2026-12-10T00:00:00.000Z")),
        )
        val remote = TestDocs.sample()
        assertFalse(remote.contains(MemoTrash.KEY))
        assertEquals(listOf("mm_trash"), MemoSync.trashAfterPull(local, remote).map { it.id })
    }

    @Test
    fun `원격 키가 없어도 원격 목록에 다시 들어간 메모는 보관함에서 뺀다`() {
        // 웹에서 지운 메모를 되살린 경우 — 같은 메모가 목록과 보관함에 겹치면 안 된다.
        val trashDoc = MemoTrash.put(
            MemoDocument.withMemos(TestDocs.empty(), listOf(memo("mm_revived")), stamp),
            listOf(entry("mm_revived", "2026-12-10T00:00:00.000Z"), entry("mm_gone", "2026-12-09T00:00:00.000Z")),
        )
        val remote = MemoDocument.withMemos(TestDocs.sample(), listOf(memo("mm_revived")), stamp)
        assertEquals(listOf("mm_gone"), MemoSync.trashAfterPull(trashDoc, remote).map { it.id })
    }

    @Test
    fun `보관함을 두 번 올려도 같다`() {
        val local = MemoTrash.put(
            MemoDocument.withMemos(TestDocs.empty(), TestDocs.localMemos(), stamp),
            listOf(entry("mm_trash", "2026-12-10T00:00:00.000Z")),
        )
        val once = MemoSync.buildUpload(local, TestDocs.sample(), stamp, stamp)
        val twice = MemoSync.buildUpload(once, once, stamp, stamp)
        assertEquals(Json.encode(once), Json.encode(twice))
    }
}
