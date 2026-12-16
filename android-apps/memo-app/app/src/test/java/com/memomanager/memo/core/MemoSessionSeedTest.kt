package com.memomanager.memo.core

import com.memomanager.memo.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 계정별 분리 — 로그인할 때 어느 문서로 시작하는지. */
class MemoSessionSeedTest {

    private val now = "2026-12-02T09:00:00.000Z"

    private fun memo(id: String, at: String = "2026-12-01T00:00:00.000Z") = Memo.ofText(
        id = id,
        text = "메모 $id",
        createdAt = at,
        updatedAt = at,
    )

    @Test
    fun `그 계정 문서가 이미 있으면 그것을 쓴다`() {
        val account = MemoDocument.withMemos(TestDocs.empty(), listOf(memo("mm_account")), now)
        val device = MemoDocument.withMemos(TestDocs.empty(), listOf(memo("mm_device")), now)
        val seed = MemoSessionSeed.forLogin(account, device, now)
        assertEquals(listOf("mm_account"), Memos.fromDocument(seed.doc).map { it.id })
        assertFalse(seed.mergeDevice)
    }

    @Test
    fun `처음 로그인한 계정이면 기기 메모를 씨앗으로 삼는다`() {
        val device = MemoDocument.withMemos(TestDocs.empty(), listOf(memo("mm_device1"), memo("mm_device2")), now)
        val seed = MemoSessionSeed.forLogin(null, device, now)
        assertEquals(listOf("mm_device1", "mm_device2"), Memos.fromDocument(seed.doc).map { it.id })
        assertTrue(seed.mergeDevice)
        assertEquals(now, MemoDocument.ownStamp(seed.doc))
    }

    @Test
    fun `기기에 메모가 없으면 빈 문서로 시작한다`() {
        val empty = TestDocs.empty()
        val seed = MemoSessionSeed.forLogin(null, empty, now)
        assertTrue(MemoDocument.hasNoMemos(seed.doc))
        assertFalse(seed.mergeDevice)

        val seed2 = MemoSessionSeed.forLogin(null, null, now)
        assertTrue(MemoDocument.hasNoMemos(seed2.doc))
        assertFalse(seed2.mergeDevice)
    }

    @Test
    fun `씨앗 문서는 기기 메모를 모두 담고 다른 영역은 만들지 않는다`() {
        val device = MemoDocument.withMemos(TestDocs.sample(), listOf(memo("mm_device1")), now)
        val seed = MemoSessionSeed.forLogin(null, device, now)
        assertEquals(setOf("version", "meta", "memos"), seed.doc.keys)
        assertEquals(1, Memos.fromDocument(seed.doc).size)
    }

    @Test
    fun `로그아웃 상태에서 지운 메모도 씨앗에 함께 옮긴다`() {
        val device = MemoTrash.put(
            MemoDocument.withMemos(TestDocs.empty(), listOf(memo("mm_device1")), now),
            listOf(TrashedMemo(memo("mm_trash"), "2026-12-02T05:00:00.000Z")),
        )
        val seed = MemoSessionSeed.forLogin(null, device, now)
        assertTrue(seed.mergeDevice)
        assertEquals(listOf("mm_device1"), Memos.fromDocument(seed.doc).map { it.id })
        assertEquals(listOf("mm_trash"), MemoTrash.fromDocument(seed.doc).map { it.id })
    }

    @Test
    fun `보관함만 있는 기기도 씨앗으로 삼는다`() {
        val device = MemoTrash.put(
            TestDocs.empty(),
            listOf(TrashedMemo(memo("mm_trash"), "2026-12-02T05:00:00.000Z")),
        )
        val seed = MemoSessionSeed.forLogin(null, device, now)
        assertTrue(seed.mergeDevice)
        assertEquals(listOf("mm_trash"), MemoTrash.fromDocument(seed.doc).map { it.id })
    }
}

/** 처음 로그인할 때 원격 메모에 이 기기 메모를 더하기만 하는 규칙. */
class MemoMergeNewItemsTest {

    private fun memo(id: String, at: String) = Memo.ofText(
        id = id,
        text = id,
        createdAt = at,
        updatedAt = at,
    )

    @Test
    fun `원격에 없는 이 기기 메모만 뒤에 더한다`() {
        val remote = listOf(memo("mm_r1", "2026-12-01T00:00:00.000Z"), memo("mm_r2", "2026-12-02T00:00:00.000Z"))
        val local = listOf(memo("mm_l1", "2026-12-02T01:00:00.000Z"))
        val merged = MemoSync.mergeNewItems(remote, local)
        assertEquals(listOf("mm_r1", "mm_r2", "mm_l1"), merged.map { it.id })
    }

    @Test
    fun `같은 id 는 더 새로운 쪽을 남긴다`() {
        val remote = listOf(memo("mm_1", "2026-12-01T00:00:00.000Z"))
        val newer = listOf(memo("mm_1", "2026-12-03T00:00:00.000Z"))
        val mergedNewer = MemoSync.mergeNewItems(remote, newer)
        assertEquals(1, mergedNewer.size)
        assertEquals("2026-12-03T00:00:00.000Z", mergedNewer[0].updatedAt)

        val older = listOf(memo("mm_1", "2026-11-01T00:00:00.000Z"))
        val mergedOlder = MemoSync.mergeNewItems(remote, older)
        assertEquals("2026-12-01T00:00:00.000Z", mergedOlder[0].updatedAt)
    }

    @Test
    fun `원격 메모를 지우지 않는다`() {
        val remote = (0 until 5).map { memo("mm_r$it", "2026-12-01T00:00:00.000Z") }
        val merged = MemoSync.mergeNewItems(remote, emptyList())
        assertEquals(remote.map { it.id }, merged.map { it.id })
    }

    @Test
    fun `최대 개수를 넘지 않는다`() {
        val remote = (0 until 300).map { memo("mm_r$it", "2026-12-01T00:00:00.000Z") }
        val local = (0 until 10).map { memo("mm_l$it", "2026-12-02T00:00:00.000Z") }
        assertEquals(300, MemoSync.mergeNewItems(remote, local).size)
    }
}
