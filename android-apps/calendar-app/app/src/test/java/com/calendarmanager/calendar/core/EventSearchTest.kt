package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.10 일정 검색 — [EventSearch].
 *
 * 김진현 님 요구: **제목·메모(및 장소 등 관련 필드)** 로 찾고, 결과에서 **일치 내용을 미리** 보여 준다.
 *
 * 확인하는 것
 * - 검색어 나누기(공백·대소문자·중복·길이)와 **모든 낱말이 들어 있어야** 결과가 되는 규칙
 * - 제목·메모·추가 필드(장소)·분류 이름에서 찾기
 * - 관련도 순서(제목 > 메모 > 내용 > 분류), 같은 점수면 **오늘에 가까운 날짜** 순
 * - 미리보기(걸린 자리를 중심으로 자르기, 줄바꿈 한 줄로)와 강조 구간
 */
class EventSearchTest {

    private val today = "2026-12-06"

    private fun event(
        id: String = "ev_1",
        date: String = today,
        time: String = "",
        endDate: String = "",
        title: String = "테스트 일정",
        kind: EventKind = EventKind.WORK,
        memo: String = "",
        extras: Map<String, JsonValue> = emptyMap(),
    ): Event = TestDocs.event(
        id = id,
        date = date,
        time = time,
        endDate = endDate,
        title = title,
        kind = kind,
        memo = memo,
        extras = extras,
    )

    private fun search(events: List<Event>, query: String, categories: List<EventCategory> = emptyList()) =
        EventSearch.search(events, query, categories, today)

    // ------------------------------ 검색어 나누기 ------------------------------

    @Test
    fun `검색어가 비면 결과가 없다`() {
        val events = listOf(event(title = "회의"))
        assertTrue(search(events, "").isEmpty())
        assertTrue(search(events, "   ").isEmpty())
        assertTrue(EventSearch.search(events, null).isEmpty())
    }

    @Test
    fun `검색어는 공백으로 나눈 낱말이 되고 소문자로 맞춘다`() {
        assertEquals(listOf("팀", "회의"), EventSearch.tokens("  팀   회의 "))
        assertEquals(listOf("meeting"), EventSearch.tokens("Meeting MEETING"))
        assertEquals(listOf("a", "b"), EventSearch.tokens("a b a"))
    }

    @Test
    fun `낱말은 여섯 개까지만 쓰고 너무 긴 검색어는 자른다`() {
        val many = EventSearch.tokens("1 2 3 4 5 6 7 8")
        assertEquals(EventSearch.MAX_TOKENS, many.size)
        val long = EventSearch.tokens("가".repeat(200))
        assertEquals(EventSearch.MAX_QUERY, long.single().length)
    }

    @Test
    fun `앞뒤 공백이 있어도 같은 결과다`() {
        val events = listOf(event(title = "팀 회의"))
        assertEquals(
            search(events, "회의").map { it.event.id },
            search(events, "   회의  ").map { it.event.id },
        )
    }

    // ------------------------------ 찾는 곳 ------------------------------

    @Test
    fun `제목에서 찾는다`() {
        val hits = search(listOf(event(title = "팀 회의 준비")), "회의")
        assertEquals(1, hits.size)
        assertTrue(hits.single().fields.contains(EventSearch.Field.TITLE))
    }

    @Test
    fun `대소문자를 구분하지 않는다`() {
        val hits = search(listOf(event(title = "Team Meeting")), "meeting")
        assertEquals(1, hits.size)
    }

    @Test
    fun `한글 낱말이 제목 가운데 들어 있어도 찾는다`() {
        val hits = search(listOf(event(title = "12월 정기 회의록 정리")), "회의")
        assertEquals(1, hits.size)
    }

    @Test
    fun `메모에서 찾고 메모 미리보기를 보여 준다`() {
        val hits = search(listOf(event(title = "현장 점검", memo = "안전모와 장갑 챙기기")), "안전모")
        val hit = hits.single()
        assertTrue(hit.fields.contains(EventSearch.Field.MEMO))
        assertEquals(EventSearch.Field.MEMO.label, hit.label)
        assertTrue(hit.preview.contains("안전모"))
    }

    @Test
    fun `장소 등 추가 필드에서 찾는다`() {
        val events = listOf(
            event(
                title = "현장 미팅",
                extras = mapOf("location" to JsonValue.Str("대구 수성구 범어동")),
            ),
        )
        val hit = search(events, "수성구").single()
        assertTrue(hit.fields.contains(EventSearch.Field.EXTRA))
        assertEquals(EventSearch.Field.EXTRA.label, hit.label)
        assertTrue(hit.preview.contains("수성구"))
    }

    @Test
    fun `분류 이름으로도 찾는다`() {
        val categories = listOf(
            EventCategory(id = Categories.WORK, name = "업무"),
            EventCategory(id = Categories.PERSONAL, name = "개인"),
        )
        val events = listOf(event(title = "병원 예약", kind = EventKind.PERSONAL))
        val hit = search(events, "개인", categories).single()
        assertTrue(hit.fields.contains(EventSearch.Field.CATEGORY))
        assertEquals(EventSearch.Field.CATEGORY.label, hit.label)
        assertEquals("개인", hit.preview)
    }

    @Test
    fun `일치한 곳이 여럿이면 모두 기록한다`() {
        val hit = search(listOf(event(title = "회의 준비", memo = "회의실 예약")), "회의").single()
        assertTrue(hit.fields.contains(EventSearch.Field.TITLE))
        assertTrue(hit.fields.contains(EventSearch.Field.MEMO))
    }

    @Test
    fun `제목만 걸리고 메모가 없으면 미리보기가 없다`() {
        val hit = search(listOf(event(title = "회의")), "회의").single()
        assertEquals("", hit.label)
        assertEquals("", hit.preview)
    }

    @Test
    fun `제목만 걸리고 메모가 있으면 메모 앞부분을 보여 준다`() {
        val hit = search(listOf(event(title = "회의", memo = "회의실 3층 대회의실")), "회의").single()
        assertEquals(EventSearch.Field.MEMO.label, hit.label)
        assertTrue(hit.preview.startsWith("회의실"))
    }

    @Test
    fun `여러 날 일정도 찾는다`() {
        val events = listOf(event(title = "출장", date = "2026-12-10", endDate = "2026-12-12"))
        assertEquals(1, search(events, "출장").size)
    }

    @Test
    fun `기념일 일정도 모든 일정에서 찾는다`() {
        val events = listOf(event(title = "결혼기념일", kind = EventKind.ANNIVERSARY))
        // 표시 설정(기본: 전체+기념일 탭)과 상관없이 검색은 모든 일정을 본다.
        assertEquals(1, search(events, "기념일").size)
    }

    // ------------------------------ AND 규칙 ------------------------------

    @Test
    fun `낱말이 모두 들어 있어야 결과다`() {
        val events = listOf(event(title = "팀 회의", memo = "자료 준비"))
        assertEquals(1, search(events, "팀 자료").size)
        assertTrue(search(events, "팀 예산").isEmpty())
    }

    @Test
    fun `중복 낱말은 한 번만 센다`() {
        val events = listOf(event(title = "회의"))
        assertEquals(search(events, "회의").single().score, search(events, "회의 회의").single().score)
    }

    @Test
    fun `어디에도 없는 낱말이면 결과가 없다`() {
        assertTrue(search(listOf(event(title = "회의", memo = "자료")), "세미나").isEmpty())
    }

    // ------------------------------ 순서 ------------------------------

    @Test
    fun `제목이 걸린 일정이 메모만 걸린 일정보다 위에 온다`() {
        val events = listOf(
            event(id = "memo", title = "자료 정리", memo = "회의 자료"),
            event(id = "title", title = "회의 준비"),
        )
        assertEquals(listOf("title", "memo"), search(events, "회의").map { it.event.id })
    }

    @Test
    fun `제목이 검색어와 같으면 더 위에 온다`() {
        val events = listOf(
            event(id = "contains", title = "팀 회의 준비"),
            event(id = "exact", title = "회의"),
        )
        assertEquals(listOf("exact", "contains"), search(events, "회의").map { it.event.id })
    }

    @Test
    fun `관련도가 같으면 오늘에 가까운 날짜가 먼저 온다`() {
        val events = listOf(
            event(id = "far", date = Dates.addDays(today, 5), title = "회의"),
            event(id = "past", date = Dates.addDays(today, -1), title = "회의"),
            event(id = "near", date = Dates.addDays(today, 1), title = "회의"),
            event(id = "today", date = today, title = "회의"),
            event(id = "old", date = Dates.addDays(today, -10), title = "회의"),
        )
        assertEquals(
            listOf("today", "near", "far", "past", "old"),
            search(events, "회의").map { it.event.id },
        )
    }

    // ------------------------------ 미리보기 · 강조 ------------------------------

    @Test
    fun `긴 메모는 걸린 자리를 중심으로 잘라 내고 양 끝에 표시를 붙인다`() {
        val memo = "가".repeat(60) + "안전모" + "나".repeat(60)
        val out = EventSearch.excerpt(memo, listOf("안전모"))
        assertTrue("걸린 낱말이 남아야 해요", out.contains("안전모"))
        assertTrue("앞을 잘랐으면 …", out.startsWith("…"))
        assertTrue("뒤를 잘랐으면 …", out.endsWith("…"))
        assertFalse("최대 길이를 넘지 않아요", out.length > EventSearch.MAX_EXCERPT + 2)
    }

    @Test
    fun `짧은 글은 그대로 보여 준다`() {
        assertEquals("짧은 메모", EventSearch.excerpt("짧은 메모", listOf("메모")))
        assertEquals("", EventSearch.excerpt("   ", listOf("메모")))
    }

    @Test
    fun `줄바꿈과 연속 공백은 한 칸으로 눌러 한 줄로 보여 준다`() {
        val out = EventSearch.excerpt("첫째 줄\n\n둘째줄", emptyList())
        assertFalse(out.contains("\n"))
        assertEquals("첫째 줄 둘째줄", out)
    }

    @Test
    fun `강조할 구간을 앞에서부터 돌려준다`() {
        assertEquals(listOf(2..3), EventSearch.ranges("팀 회의 준비", listOf("회의")))
    }

    @Test
    fun `겹치는 강조 구간은 하나로 합친다`() {
        val ranges = EventSearch.ranges("abcabc", listOf("abc", "bca"))
        assertEquals(listOf(0..5), ranges)
    }

    @Test
    fun `강조할 구간이 없으면 빈 목록이다`() {
        assertTrue(EventSearch.ranges("팀 회의", listOf("예산")).isEmpty())
        assertTrue(EventSearch.ranges("", listOf("회의")).isEmpty())
        assertTrue(EventSearch.ranges("팀 회의", emptyList()).isEmpty())
    }

    @Test
    fun `강조 구간은 대소문자를 구분하지 않는다`() {
        assertEquals(listOf(5..11), EventSearch.ranges("Team Meeting", listOf("meeting")))
    }

    // ------------------------------ 빈 데이터 ------------------------------

    @Test
    fun `일정이 없으면 결과도 없다`() {
        assertTrue(search(emptyList(), "회의").isEmpty())
    }
}
