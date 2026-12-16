package com.memomanager.memo.core

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.1.0 백업 — JSON 내보내기/읽기/합치기와 읽기용 Markdown.
 */
class MemoBackupTest {

    private val at = "2026-12-02T00:00:00.000Z"
    private val seoul = ZoneId.of("Asia/Seoul")

    private fun memo(
        id: String,
        title: String = "",
        body: String = "",
        kind: String = MemoKinds.WORK,
        kindName: String = "",
        pinned: Boolean = false,
        created: String = at,
    ) = Memo(
        id = id,
        title = title,
        body = body,
        kind = kind,
        kindName = kindName,
        pinned = pinned,
        createdAt = created,
        updatedAt = created,
    )

    private fun kind(id: String, name: String, deleted: Boolean = false) = MemoKindDef(
        id = id,
        name = name,
        createdAt = at,
        updatedAt = at,
        deleted = deleted,
    )

    private fun trashed(memo: Memo, deletedAt: String = at) = TrashedMemo(memo, deletedAt)

    // ------------------------------ 내보내기 · 읽기 ------------------------------

    @Test
    fun `내보낸 JSON을 그대로 다시 읽는다`() {
        val json = MemoBackup.export(
            memos = listOf(memo("m1", title = "제목", body = "본문"), memo("m2", body = "본문만 있는 메모")),
            kinds = listOf(kind("k_1", "취미")),
            trash = listOf(trashed(memo("m3", body = "지운 메모"))),
            now = at,
        )
        assertTrue(json.contains("\"format\":\"memo-backup\""))
        assertTrue(json.contains("\"exportedAt\":\"$at\""))

        val data = MemoBackup.parse(json)!!
        assertEquals(listOf("m1", "m2"), data.memos.map { it.id }.sorted())
        assertEquals("제목", data.memos.first { it.id == "m1" }.title)
        assertEquals(listOf("k_1"), data.kinds.map { it.id })
        assertEquals(listOf("m3"), data.trash.map { it.id })
    }

    @Test
    fun `읽을 수 없는 파일은 null`() {
        assertNull(MemoBackup.parse(""))
        assertNull(MemoBackup.parse("   "))
        assertNull(MemoBackup.parse(null))
        assertNull(MemoBackup.parse("{"))
        assertNull(MemoBackup.parse("{\"events\":[]}"))
        assertNull(MemoBackup.parse("[1,2,3]"))
    }

    @Test
    fun `메모 배열만 있으면 백업으로 읽는다`() {
        val data = MemoBackup.parse("""{"memos":[{"id":"m1","text":"한 덩어리 본문"}]}""")!!
        assertEquals(1, data.memos.size)
        assertEquals("한 덩어리 본문", data.memos[0].displayTitle)
        assertTrue(data.kinds.isEmpty())
        assertTrue(data.trash.isEmpty())
    }

    // ------------------------------ 합치기 ------------------------------

    @Test
    fun `가져오기는 없는 메모만 더한다`() {
        val result = MemoBackup.merge(
            currentMemos = listOf(memo("m1", title = "이미 있음")),
            currentKinds = emptyList(),
            currentTrash = emptyList(),
            backup = MemoBackup.Data(
                memos = listOf(memo("m1", title = "이미 있음"), memo("m2", body = "새 메모")),
                kinds = emptyList(),
                trash = emptyList(),
            ),
        )
        assertEquals(listOf("m1", "m2"), result.memos.map { it.id }.sorted())
        assertEquals(1, result.addedMemos)
        assertEquals(1, result.skippedMemos)
        assertTrue(result.changed)
    }

    @Test
    fun `보관함에 있는 메모를 목록으로 되살리지 않는다`() {
        val result = MemoBackup.merge(
            currentMemos = emptyList(),
            currentKinds = emptyList(),
            currentTrash = listOf(trashed(memo("m1", body = "지운 메모"))),
            backup = MemoBackup.Data(
                memos = listOf(memo("m1", body = "지운 메모")),
                kinds = emptyList(),
                trash = emptyList(),
            ),
        )
        assertTrue(result.memos.isEmpty())
        assertEquals(0, result.addedMemos)
        assertEquals(1, result.skippedMemos)
        assertEquals(1, result.trash.size)
    }

    @Test
    fun `보관함 항목도 없는 것만 더한다`() {
        val result = MemoBackup.merge(
            currentMemos = emptyList(),
            currentKinds = emptyList(),
            currentTrash = listOf(trashed(memo("m1", body = "지운 메모"))),
            backup = MemoBackup.Data(
                memos = emptyList(),
                kinds = emptyList(),
                trash = listOf(
                    trashed(memo("m1", body = "지운 메모")),
                    trashed(memo("m2", body = "다른 지운 메모")),
                ),
            ),
        )
        assertEquals(2, result.trash.size)
        assertEquals(1, result.addedTrash)
    }

    @Test
    fun `같은 이름이나 지운 분류는 더하지 않는다`() {
        val result = MemoBackup.merge(
            currentMemos = emptyList(),
            currentKinds = listOf(kind("k_1", "취미")),
            currentTrash = emptyList(),
            backup = MemoBackup.Data(
                memos = emptyList(),
                kinds = listOf(
                    kind("k_1", "취미"),          // 같은 id
                    kind("k_2", "취미"),          // 같은 이름
                    kind("k_3", "지운 분류", deleted = true),
                    kind("k_4", "장보기"),        // 더해야 함
                    MemoKindDef(id = MemoKinds.WORK, name = "업무", createdAt = at, updatedAt = at),
                ),
                trash = emptyList(),
            ),
        )
        assertEquals(listOf("k_1", "k_4"), result.kinds.map { it.id })
        assertEquals(1, result.addedKinds)
    }

    @Test
    fun `새 메모가 든 분류를 함께 더한다`() {
        val backup = MemoBackup.Data(
            memos = listOf(memo("m1", title = "운동", kind = "k_9", kindName = "운동")),
            kinds = listOf(kind("k_9", "운동")),
            trash = emptyList(),
        )
        val json = MemoBackup.export(backup.memos, backup.kinds, backup.trash, now = at)
        val parsed = MemoBackup.parse(json)!!
        val result = MemoBackup.merge(emptyList(), emptyList(), emptyList(), parsed)
        assertEquals(1, result.addedMemos)
        assertEquals(1, result.addedKinds)
        assertEquals("k_9", result.memos[0].kind)
    }

    @Test
    fun `더할 것이 없으면 changed 가 아니다`() {
        val current = listOf(memo("m1", body = "하나"))
        val result = MemoBackup.merge(
            currentMemos = current,
            currentKinds = emptyList(),
            currentTrash = emptyList(),
            backup = MemoBackup.Data(memos = current, kinds = emptyList(), trash = emptyList()),
        )
        assertFalse(result.changed)
        assertEquals(1, result.skippedMemos)
    }

    // ------------------------------ 읽기용 글 ------------------------------

    @Test
    fun `Markdown 은 고정과 분류별로 묶고 본문을 담는다`() {
        val md = MemoBackup.markdown(
            memos = listOf(
                memo("m1", title = "회의 준비", body = "노트북 챙기기", pinned = true),
                memo("m2", title = "장보기", body = "우유 · 계란"),
                memo("m3", body = "제목 없이 적은 메모"),
            ),
            kinds = MemoKinds.defaults,
            now = at,
            zone = seoul,
        )
        assertTrue(md.startsWith("# 메모관리 백업"))
        assertTrue(md.contains("2026.12.02 기준 · 메모 3개 · 분류 2개"))
        assertTrue(md.contains("## 📌 고정 (1)"))
        assertTrue(md.contains("### 회의 준비"))
        assertTrue(md.contains("노트북 챙기기"))
        assertTrue(md.contains("## 업무 (2)"))
        assertTrue(md.contains("### 장보기"))
        assertTrue(md.contains("우유 · 계란"))
        // 제목이 없는 메모는 본문 첫 줄이 제목 자리에 온다.
        assertTrue(md.contains("### 제목 없이 적은 메모"))
    }

    @Test
    fun `Markdown 분류 이름은 사용자가 고른 이름을 쓴다`() {
        val custom = kind("k_1", "취미")
        val md = MemoBackup.markdown(
            memos = listOf(memo("m1", title = "등산", body = "토요일", kind = "k_1", kindName = "취미")),
            kinds = MemoKinds.defaults + custom,
            now = at,
            zone = seoul,
        )
        assertTrue(md.contains("## 취미 (1)"))
        assertTrue(md.contains("취미 · 2026.12.02"))
    }

    @Test
    fun `백업 파일 이름 날짜는 기기 시간대 기준`() {
        val evening = "2026-12-01T20:00:00.000Z" // 서울에서는 12월 2일 새벽
        assertEquals("2026-12-02", MemoBackup.fileStamp(evening, seoul))
        assertEquals("2026-12-01", MemoBackup.fileStamp(evening, ZoneId.of("UTC")))
    }
}
