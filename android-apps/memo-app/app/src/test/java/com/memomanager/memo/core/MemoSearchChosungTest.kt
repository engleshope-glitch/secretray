package com.memomanager.memo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.1.0 검색에 붙은 초성 검색 — 화면([com.memomanager.memo.ui.MemoApp])과 분리된 규칙만 확인한다.
 */
class MemoSearchChosungTest {

    private val at = "2026-12-02T00:00:00.000Z"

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

    private fun ids(hits: List<SearchHit>): List<String> = hits.map { it.memo.id }

    @Test
    fun `자음만 넣어도 제목에서 찾는다`() {
        val hits = MemoSearch.search(
            listOf(memo("a", title = "일정 정리"), memo("b", title = "장보기")),
            MemoKinds.defaults,
            "ㅇㅈ",
        )
        assertEquals(listOf("a"), ids(hits))
    }

    @Test
    fun `본문에서도 초성으로 찾는다`() {
        val hits = MemoSearch.search(
            listOf(memo("a", body = "다음 주 수요일까지 보고서"), memo("b", body = "우유 사기")),
            MemoKinds.defaults,
            "ㅂㄱㅅ",
        )
        assertEquals(listOf("a"), ids(hits))
    }

    @Test
    fun `제목 초성 일치가 본문 일치보다 위에 온다`() {
        val hits = MemoSearch.search(
            listOf(
                memo("body", title = "메모", body = "약속 장소는 시청"),
                memo("title", title = "약속 장소"),
            ),
            MemoKinds.defaults,
            "ㅇㅅ",
        )
        assertEquals(listOf("title", "body"), ids(hits))
    }

    @Test
    fun `걸린 글자를 초성 위치 그대로 강조한다`() {
        val hits = MemoSearch.search(
            listOf(memo("a", title = "일정 정리", body = "정리한 목록")),
            MemoKinds.defaults,
            "ㅈㄹ",
        )
        assertEquals(1, hits.size)
        assertEquals(listOf(3..4), hits[0].titleRanges)
        assertTrue(hits[0].matchedFields.contains(SearchField.TITLE))
    }

    @Test
    fun `여러 낱말이 모두 있어야 결과에 든다`() {
        val hits = MemoSearch.search(
            listOf(
                memo("both", title = "일정 정리", body = "회의실 예약"),
                memo("one", title = "일정 정리", body = "장보기"),
            ),
            MemoKinds.defaults,
            "ㅇㅈ ㅎㅇ",
        )
        assertEquals(listOf("both"), ids(hits))
    }

    @Test
    fun `글자가 섞인 낱말은 보통 부분 일치로만 본다`() {
        val memos = listOf(memo("a", title = "일정 정리"))
        assertTrue(MemoSearch.search(memos, MemoKinds.defaults, "일ㅈ").isEmpty())
        assertEquals(listOf("a"), MemoSearch.search(memos, MemoKinds.defaults, "일정").map { it.memo.id })
    }

    @Test
    fun `분류 이름도 초성으로 찾는다`() {
        val kind = MemoKindDef(id = "k_1", name = "업무일지", createdAt = at, updatedAt = at)
        val hits = MemoSearch.search(
            listOf(memo("a", title = "월요일", kind = "k_1", kindName = "업무일지")),
            MemoKinds.defaults + kind,
            "ㅇㅁ",
        )
        assertEquals(listOf("a"), ids(hits))
        assertTrue(hits[0].matchedFields.contains(SearchField.KIND))
    }
}
