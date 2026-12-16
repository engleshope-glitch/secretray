package com.calendarmanager.calendar.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.2.10 일정 검색 **배선** 검증 — 화면·ViewModel 소스를 직접 읽어 확인한다.
 *
 * 단위 테스트는 Compose 화면을 띄울 수 없으므로(실기기·에뮬레이터 없음) 검색 판단·정렬은
 * [com.calendarmanager.calendar.core.EventSearchTest] 가 [com.calendarmanager.calendar.core.EventSearch] 로
 * 검증하고, **화면과 ViewModel 이 그 로직을 실제로 쓰는지**는 여기서 소스로 고정한다.
 *
 * 지켜야 할 것
 * - 두 탭 헤더의 돋보기로 검색 화면이 열린다(⚙ 왼쪽).
 * - 검색어는 **적는 동안 바로** 결과가 바뀐다(버튼을 눌러야 찾는 방식이 아니다).
 * - 결과를 누르면 **그 날짜의 달력**으로 이동하고, 달력이 그 일정을 짚어 준다.
 */
class SearchWiringTest {

    private fun source(relative: String): String {
        val candidates = listOf(
            File(relative),
            File(System.getProperty("user.dir") ?: ".", relative),
            File(System.getProperty("user.dir") ?: ".", "app/$relative"),
            File(System.getProperty("user.dir") ?: ".", "../$relative"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("소스 파일을 찾지 못했어요: $relative (user.dir=${System.getProperty("user.dir")})")
        return file.readText()
    }

    private val app by lazy { source("src/main/java/com/calendarmanager/calendar/ui/CalendarApp.kt") }
    private val searchScreen by lazy { source("src/main/java/com/calendarmanager/calendar/ui/SearchScreen.kt") }
    private val scheduleScreen by lazy { source("src/main/java/com/calendarmanager/calendar/ui/ScheduleScreen.kt") }
    private val monthScreen by lazy { source("src/main/java/com/calendarmanager/calendar/ui/MonthScreen.kt") }
    private val viewModel by lazy { source("src/main/java/com/calendarmanager/calendar/ui/CalendarViewModel.kt") }

    /** `fun 이름(...) { ... }` 본문만 잘라 낸다. */
    private fun bodyOf(text: String, signature: String): String {
        val start = text.indexOf(signature)
        assertTrue("$signature 가 있어야 해요", start >= 0)
        val open = text.indexOf('{', start)
        var depth = 0
        for (i in open until text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(open, i + 1)
                }
            }
        }
        error("$signature 본문을 찾지 못했어요")
    }

    /** 두 탭 헤더 모두 ⚙ 왼쪽에 돋보기를 둔다. */
    @Test
    fun `목록과 달력 두 화면 헤더에 검색 버튼이 있다`() {
        assertTrue(
            "목록 탭 헤더가 openSearch 를 불러야 해요",
            scheduleScreen.contains("onOpenSearch = viewModel::openSearch"),
        )
        assertTrue(
            "검색 버튼의 접근성 설명",
            scheduleScreen.contains("contentDescription = \"일정 검색\""),
        )
        assertTrue(
            "달력 탭 헤더도 openSearch 를 불러야 해요",
            monthScreen.contains("IconButton(onClick = viewModel::openSearch)"),
        )
        assertTrue(
            "달력 탭 검색 버튼의 접근성 설명",
            monthScreen.contains("contentDescription = \"일정 검색\""),
        )
    }

    /** 검색 화면은 두 탭 위에 겹쳐 열리고, 뒤로 가면 원래 화면으로 돌아온다. */
    @Test
    fun `검색 화면이 열리고 뒤로 가면 닫힌다`() {
        assertTrue("searchOpen 상태를 봐야 해요", app.contains("viewModel.searchOpen.collectAsStateWithLifecycle()"))
        assertTrue("searchOpen 이면 검색 화면을 그린다", app.contains("if (searchOpen)"))
        assertTrue("검색 화면을 그린다", app.contains("SearchScreen(viewModel = viewModel, onBack = viewModel::closeSearch)"))
        assertTrue("뒤로 가기로 닫는다", app.contains("BackHandler { viewModel.closeSearch() }"))
    }

    /** 적는 동안 바로 찾는다 — 검색어가 바뀔 때마다 다시 계산한다. */
    @Test
    fun `검색어를 적는 동안 바로 찾는다`() {
        assertTrue(
            "검색어 상태를 따라가야 해요",
            searchScreen.contains("viewModel.searchQuery.collectAsStateWithLifecycle()"),
        )
        assertTrue(
            "칸에 적는 즉시 ViewModel 로 넘긴다",
            searchScreen.contains("onValueChange = viewModel::setSearchQuery"),
        )
        assertTrue(
            "검색어·일정이 바뀌면 결과를 다시 계산한다",
            searchScreen.contains("EventSearch.search(events, query, categories, today)"),
        )
        assertTrue(
            "낱말 나누기도 바뀔 때마다 다시 한다",
            searchScreen.contains("EventSearch.tokens(query)"),
        )
        assertFalse(
            "‘검색’ 버튼을 눌러야 찾는 방식이 아니다",
            searchScreen.contains("검색하기") || searchScreen.contains("Button(onClick = { viewModel.setSearchQuery"),
        )
    }

    /** 결과 한 줄은 날짜·시각·분류·제목·일치 내용을 보여 주고, 누르면 달력으로 건너뛴다. */
    @Test
    fun `결과를 누르면 그 날짜의 달력으로 건너뛴다`() {
        assertTrue("결과 줄을 누를 수 있어야 해요", searchScreen.contains(".clickable(onClick = onTap)"))
        assertTrue(
            "누르면 그 일정으로 건너뛴다",
            searchScreen.contains("onTap = { viewModel.openSearchResult(hit.event) }"),
        )

        val open = bodyOf(viewModel, "fun openSearchResult(")
        assertTrue("검색을 닫는다", open.contains("_searchOpen.value = false"))
        assertTrue("검색어를 비운다", open.contains("_searchQuery.value = \"\""))
        assertTrue("달력 탭으로 바꾼다", open.contains("_tab.value = AppTab.CALENDAR"))
        assertTrue("그 날짜(달)를 고른다", open.contains("selectDay(event.date)"))
        assertTrue("그 일정을 짚어 줄 자리를 남긴다", open.contains("SearchJump(event.id, event.date"))
    }

    /** 달력은 건너온 자리로 스크롤해 그 일정을 잠깐 강조하고, 강조는 스스로 지운다. */
    @Test
    fun `달력이 그 날 일정 목록으로 스크롤해 강조한다`() {
        assertTrue(
            "달력이 검색에서 건너온 자리를 봐야 해요",
            monthScreen.contains("viewModel.searchJump.collectAsStateWithLifecycle()"),
        )
        assertTrue("그 날 일정 목록으로 스크롤한다", monthScreen.contains("scroll.animateScrollTo(daySectionY)"))
        assertTrue("그 일정을 짚어 준다", monthScreen.contains("highlighted = event.id == highlightId"))
        assertTrue("강조는 스스로 지운다", monthScreen.contains("viewModel.clearSearchJump(jump.at)"))

        val clear = bodyOf(viewModel, "fun clearSearchJump(")
        assertTrue(
            "그 사이 새로 누른 결과가 있으면 지우지 않는다",
            clear.contains("if (_searchJump.value?.at == at) _searchJump.value = null"),
        )
    }

    /** 검색을 닫으면 검색어를 비운다 — 다음에 열었을 때 예전 검색어가 남아 있지 않게. */
    @Test
    fun `검색을 닫으면 검색어를 비운다`() {
        val close = bodyOf(viewModel, "fun closeSearch(")
        assertTrue("검색 화면을 닫는다", close.contains("_searchOpen.value = false"))
        assertTrue("검색어를 비운다", close.contains("_searchQuery.value = \"\""))
    }

    /**
     * 검색칸 높이는 **검색어를 넣기 전에도 넣은 뒤와 같다** — 김진현 님 추가 요청.
     *
     * 할일관리 v1.0.8 실기기에서 `×` 지우기 버튼이 입력 뒤에야 나타나며 검색창 세로 높이가 커진 문제와
     * 같은 일이 이 앱에서도 생기지 않게, ① 칸 높이를 고정하고 ② `×` 자리를 입력 전에도 같은 크기로 비워 둔다.
     */
    @Test
    fun `검색칸 높이는 검색어 입력 전후가 같다`() {
        assertTrue(
            "검색칸 높이를 한 값으로 고정해야 해요",
            searchScreen.contains(".height(SEARCH_BAR_HEIGHT)"),
        )
        assertTrue(
            "검색칸이 그 고정 높이를 채워야 해요",
            searchScreen.contains(".fillMaxHeight()"),
        )
        assertTrue(
            "지우기 자리를 입력 전에도 같은 크기로 비워 둡니다",
            searchScreen.contains("Modifier.size(TRAILING_ICON_BOX)"),
        )
        assertTrue(
            "검색어가 없으면 지우기 버튼만 꺼 둡니다(자리는 유지)",
            searchScreen.contains("enabled = query.isNotEmpty()"),
        )
        assertFalse(
            "검색어가 있을 때만 지우기 버튼을 넣어 높이를 바꾸면 안 됩니다",
            searchScreen.contains("if (query.isNotEmpty())"),
        )
    }
}
