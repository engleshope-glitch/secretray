package com.memomanager.memo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.10 검색 로직 — 화면과 분리된 순수 규칙만 확인한다.
 * (제목·본문·분류 이름 찾기, 낱말 AND, 대소문자 무시, 관련도 순서, 미리보기와 강조 위치)
 */
class MemoSearchTest {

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

    // ------------------------------ 검색어 다듬 ------------------------------

    @Test
    fun `빈 검색어는 검색이 아니다`() {
        assertEquals(emptyList<String>(), MemoSearch.queryTerms(""))
        assertEquals(emptyList<String>(), MemoSearch.queryTerms("   "))
        assertFalse(MemoSearch.isActive(""))
        assertFalse(MemoSearch.isActive(" \t\n "))
        assertTrue(MemoSearch.search(listOf(memo("a", body = "메모")), MemoKinds.defaults, "").isEmpty())
    }

    @Test
    fun `검색어는 공백으로 나누고 중복을 지운다`() {
        assertEquals(listOf("회의", "프로젝터"), MemoSearch.queryTerms("  회의   프로젝터 회의 "))
        assertTrue(MemoSearch.isActive("회의"))
    }

    // ------------------------------ 제목 · 본문 · 분류 ------------------------------

    @Test
    fun `제목에서 찾는다`() {
        val hits = MemoSearch.search(
            listOf(memo("a", title = "회의 준비", body = "노트북 챙기기")),
            MemoKinds.defaults,
            "회의",
        )
        assertEquals(1, hits.size)
        val hit = hits.first()
        assertEquals(setOf(SearchField.TITLE), hit.matchedFields)
        assertEquals("회의 준비", hit.title)
        assertEquals(0..1, hit.titleRanges.single())
    }

    @Test
    fun `본문에서 찾고 걸린 곳을 강조할 위치를 준다`() {
        val hits = MemoSearch.search(
            listOf(memo("a", title = "준비물", body = "회의실 프로젝터 연결 확인")),
            MemoKinds.defaults,
            "프로젝터",
        )
        val hit = hits.single()
        assertEquals(setOf(SearchField.BODY), hit.matchedFields)
        assertTrue(hit.snippet.contains("프로젝터"))
        val range = hit.snippetRanges.single()
        assertEquals("프로젝터", hit.snippet.substring(range.first, range.last + 1))
    }

    @Test
    fun `분류 이름으로도 찾는다`() {
        val shop = MemoKindDef(id = "k_shop", name = "쇼핑", emoji = "🛒")
        val hits = MemoSearch.search(
            listOf(memo("a", title = "우유", body = "두 개", kind = shop.id, kindName = shop.name)),
            MemoKinds.defaults + shop,
            "쇼핑",
        )
        val hit = hits.single()
        assertEquals(setOf(SearchField.KIND), hit.matchedFields)
        assertEquals("🛒 쇼핑", hit.kindLabel)
        // 본문에 검색어가 없으니 강조할 곳은 없고, 미리보기는 본문 앞부분이다.
        assertEquals("두 개", hit.snippet)
        assertTrue(hit.snippetRanges.isEmpty())
    }

    @Test
    fun `기본 분류 이름 업무로도 찾는다`() {
        val hits = MemoSearch.search(
            listOf(memo("a", title = "보고서", kind = MemoKinds.WORK)),
            MemoKinds.defaults,
            "업무",
        )
        assertEquals(setOf(SearchField.KIND), hits.single().matchedFields)
    }

    @Test
    fun `분류 이모지로도 찾는다`() {
        val shop = MemoKindDef(id = "k_shop", name = "쇼핑", emoji = "🛒")
        val hits = MemoSearch.search(
            listOf(memo("a", title = "우유", kind = shop.id)),
            MemoKinds.defaults + shop,
            "🛒",
        )
        assertEquals(setOf(SearchField.KIND), hits.single().matchedFields)
    }

    @Test
    fun `영문은 대소문자를 가리지 않는다`() {
        val hits = MemoSearch.search(
            listOf(memo("a", title = "Meeting notes", body = "Agenda")),
            MemoKinds.defaults,
            "meeting",
        )
        assertEquals(0..6, hits.single().titleRanges.single())
    }

    // ------------------------------ 여러 낱말(AND) ------------------------------

    @Test
    fun `모든 낱말이 있어야 결과다`() {
        val list = listOf(memo("a", title = "회의 준비", body = "프로젝터 확인"))
        assertEquals(1, MemoSearch.search(list, MemoKinds.defaults, "회의 프로젝터").size)
        assertTrue(MemoSearch.search(list, MemoKinds.defaults, "회의 우유").isEmpty())
    }

    @Test
    fun `낱말이 제목과 본문에 나뉘어 있어도 찾는다`() {
        val hit = MemoSearch.search(
            listOf(memo("a", title = "회의", body = "프로젝터 확인")),
            MemoKinds.defaults,
            "회의 프로젝터",
        ).single()
        assertEquals(setOf(SearchField.TITLE, SearchField.BODY), hit.matchedFields)
        assertEquals(2, hit.rank)
    }

    // ------------------------------ 순서 ------------------------------

    @Test
    fun `제목이 걸린 메모가 본문만 걸린 메모보다 위`() {
        val list = listOf(
            memo("body", title = "메모", body = "회의 이야기", created = "2026-12-05T00:00:00.000Z"),
            memo("title", title = "회의", body = "다른 내용", created = "2026-12-01T00:00:00.000Z"),
        )
        assertEquals(listOf("title", "body"), ids(MemoSearch.search(list, MemoKinds.defaults, "회의")))
    }

    @Test
    fun `분류가 걸린 메모가 본문만 걸린 메모보다 위`() {
        val shop = MemoKindDef(id = "k_shop", name = "쇼핑")
        val list = listOf(
            memo("body", title = "목록", body = "쇼핑 목록", created = "2026-12-05T00:00:00.000Z"),
            memo("kind", title = "우유", body = "두 개", kind = shop.id, created = "2026-12-01T00:00:00.000Z"),
        )
        assertEquals(
            listOf("kind", "body"),
            ids(MemoSearch.search(list, MemoKinds.defaults + shop, "쇼핑")),
        )
    }

    @Test
    fun `같은 관련도면 최근에 적은 메모가 위`() {
        val list = listOf(
            memo("old", body = "회의", created = "2026-12-01T00:00:00.000Z"),
            memo("new", body = "회의", created = "2026-12-04T00:00:00.000Z"),
        )
        assertEquals(listOf("new", "old"), ids(MemoSearch.search(list, MemoKinds.defaults, "회의")))
    }

    @Test
    fun `고정 메모라도 관련도가 낮으면 아래로 간다`() {
        val list = listOf(
            memo("pinned", title = "메모", body = "회의 기록", pinned = true, created = "2026-12-05T00:00:00.000Z"),
            memo("plain", title = "회의", body = "다른 내용", created = "2026-12-01T00:00:00.000Z"),
        )
        assertEquals(listOf("plain", "pinned"), ids(MemoSearch.search(list, MemoKinds.defaults, "회의")))
    }

    // ------------------------------ 제목 없는 메모 ------------------------------

    @Test
    fun `제목 없이 적은 메모는 첫 줄이 제목 자리에서 걸린다`() {
        val hit = MemoSearch.search(
            listOf(memo("a", body = "회의 준비\n프로젝터 확인")),
            MemoKinds.defaults,
            "회의",
        ).single()
        assertTrue(hit.matchedFields.contains(SearchField.TITLE))
        assertEquals("회의 준비", hit.title)
        // 미리보기는 본문(첫 줄 포함)에서 잘라 낸다.
        assertTrue(hit.snippet.contains("프로젝터 확인"))
        assertEquals("회의", hit.snippet.substring(hit.snippetRanges.first().first, hit.snippetRanges.first().last + 1))
    }

    @Test
    fun `제목 없이 적은 메모의 둘째 줄에서도 찾는다`() {
        val hit = MemoSearch.search(
            listOf(memo("a", body = "회의 준비\n프로젝터 확인")),
            MemoKinds.defaults,
            "프로젝터",
        ).single()
        assertEquals(setOf(SearchField.BODY), hit.matchedFields)
        assertTrue(hit.snippet.contains("프로젝터 확인"))
        val range = hit.snippetRanges.single()
        assertEquals("프로젝터", hit.snippet.substring(range.first, range.last + 1))
    }

    // ------------------------------ 미리보기 ------------------------------

    @Test
    fun `긴 본문은 걸린 곳 앞뒤만 잘라 보여 주고 양끝에 점을 붙인다`() {
        val body = "가".repeat(60) + " 프로젝터 " + "나".repeat(60)
        val hit = MemoSearch.search(listOf(memo("a", body = body)), MemoKinds.defaults, "프로젝터").single()
        assertTrue(hit.snippet.startsWith("…"))
        assertTrue(hit.snippet.endsWith("…"))
        assertTrue(hit.snippet.length < body.length)
        val range = hit.snippetRanges.single()
        assertEquals("프로젝터", hit.snippet.substring(range.first, range.last + 1))
    }

    @Test
    fun `앞부분에서 걸리면 앞에 점을 붙이지 않는다`() {
        val body = "프로젝터 " + "나".repeat(200)
        val hit = MemoSearch.search(listOf(memo("a", body = body)), MemoKinds.defaults, "프로젝터").single()
        assertFalse(hit.snippet.startsWith("…"))
        assertTrue(hit.snippet.endsWith("…"))
        assertEquals(0, hit.snippetRanges.single().first)
    }

    @Test
    fun `미리보기는 줄바꿈을 공백으로 눌러 한 줄에 가깝게 만든다`() {
        val hit = MemoSearch.search(
            listOf(memo("a", body = "회의\n\n프로젝터   확인")),
            MemoKinds.defaults,
            "프로젝터",
        ).single()
        assertFalse(hit.snippet.contains("\n"))
        assertTrue(hit.snippet.contains("프로젝터 확인"))
    }

    @Test
    fun `제목만 걸리고 본문이 비면 미리보기도 비어 있다`() {
        val hit = MemoSearch.search(
            listOf(memo("a", title = "회의")),
            MemoKinds.defaults,
            "회의",
        ).single()
        assertEquals("", hit.snippet)
        assertTrue(hit.snippetRanges.isEmpty())
    }

    // ------------------------------ 강조 위치 ------------------------------

    @Test
    fun `같은 낱말이 여러 번 나오면 모두 강조한다`() {
        val hit = MemoSearch.search(
            listOf(memo("a", body = "회의 뒤 회의 준비")),
            MemoKinds.defaults,
            "회의",
        ).single()
        assertEquals(2, hit.snippetRanges.size)
        for (range in hit.snippetRanges) {
            assertEquals("회의", hit.snippet.substring(range.first, range.last + 1))
        }
    }

    @Test
    fun `강조 위치는 앞에서부터 겹치지 않게 정렬된다`() {
        val ranges = MemoSearch.rangesOf("abc ABC abd", listOf("ab"))
        assertEquals(listOf(0..1, 4..5, 8..9), ranges)
    }

    @Test
    fun `붙어 있는 강조 구간은 하나로 합친다`() {
        assertEquals(listOf(0..3), MemoSearch.rangesOf("aaaa", listOf("aa")))
    }

    @Test
    fun `검색어가 없으면 강조 위치도 없다`() {
        assertTrue(MemoSearch.rangesOf("회의", emptyList()).isEmpty())
        assertTrue(MemoSearch.rangesOf("", listOf("회의")).isEmpty())
    }

    @Test
    fun `대소문자 무시 검색은 글자 위치를 바꾸지 않는다`() {
        val text = "Iİstanbul Meeting"
        val at = MemoSearch.indexOfIgnoreCase(text, "meeting", 0)
        assertEquals("Meeting", text.substring(at, at + "Meeting".length))
        assertEquals(-1, MemoSearch.indexOfIgnoreCase(text, "없는말", 0))
    }
}
