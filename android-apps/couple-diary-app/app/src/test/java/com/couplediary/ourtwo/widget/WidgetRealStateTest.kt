package com.couplediary.ourtwo.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 웹앱이 실제로 저장하는 모양(`App.state()` 를 그대로 덤프한 것)을 위젯이 읽는지 확인한다.
 *
 * `sample-couple-state.json` 은 앱에 들어간 웹앱(v1.1.2)을 Chromium 에서 열어
 * `JSON.stringify(App.state())` 로 받은 **진짜 저장본**이다(예시 데이터: 분류 5 · 일정 6 · D-day 3).
 * 손으로 만든 fixture 와 달리, 웹앱이 키 이름이나 구조를 바꾸면 이 테스트가 먼저 깨진다.
 */
class WidgetRealStateTest {

    private fun fixture(): String {
        val candidates = listOf(
            File("src/test/resources/sample-couple-state.json"),
            File("app/src/test/resources/sample-couple-state.json"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: throw AssertionError("fixture 를 찾지 못했어요: " + File(".").absolutePath)
        return file.readText()
    }

    /** v1.1.4(아이들 설정 · 여러 명 담당)의 진짜 저장본. */
    private fun fixture114(): String {
        val candidates = listOf(
            File("src/test/resources/sample-couple-state-v114.json"),
            File("app/src/test/resources/sample-couple-state-v114.json"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: throw AssertionError("v1.1.4 fixture 를 찾지 못했어요: " + File(".").absolutePath)
        return file.readText()
    }

    @Test
    fun `웹앱의 진짜 저장본을 읽는다`() {
        val snapshot = WidgetSnapshot.parse(fixture())
        assertNotNull(snapshot)
        val s = snapshot!!
        assertEquals(5, s.cats.size)
        assertEquals(listOf("date", "kids", "trip", "anniv", "etc"), s.cats.map { it.key })
        assertEquals(6, s.events.size)
        assertTrue("일정 제목이 살아 있다", s.events.all { it.title.isNotBlank() })
        assertTrue("날짜가 모두 규칙에 맞는다", s.events.all { WidgetDates.parseDate(it.date) != null })
        assertEquals(3, s.ddays.size)
        assertTrue("D-day 라벨이 살아 있다", s.ddays.any { it.label.isNotBlank() })
        // 웹앱의 📌 고정이 사본까지 온다(위젯이 핀 우선으로 고르는 근거).
        assertEquals(2, s.ddays.count { it.pinned })
    }

    @Test
    fun `진짜 D-day 로 위젯 목록을 만든다`() {
        val snapshot = WidgetSnapshot.parse(fixture())!!
        val today = WidgetDates.today()
        val plan = WidgetDdayPlan.items(snapshot, today, pick = "", max = 3)
        assertEquals(3, plan.items.size)
        assertEquals(3, plan.total)
        // 핀 고정한 두 개가 먼저 온다.
        assertTrue(plan.items[0].pinned)
        assertTrue(plan.items[1].pinned)
        assertTrue("표기가 D-…·D-DAY·D+… 중 하나", plan.items.all { Regex("^D(-\\d+|\\+\\d+|-DAY)$").matches(it.count) })
        assertTrue("날짜가 점 표기", plan.items.all { Regex("^\\d{4}\\.\\d{2}\\.\\d{2}$").matches(it.dateText) })
        // 고른 D-day 하나만.
        val one = WidgetDdayPlan.items(snapshot, today, pick = "dd-sample-3", max = 3)
        assertEquals(listOf("dd-sample-3"), one.items.map { it.id })
    }

    @Test
    fun `진짜 저장본으로 이번 달 달력을 그린다`() {
        val snapshot = WidgetSnapshot.parse(fixture())!!
        val today = WidgetDates.today()
        val (year, month) = WidgetDates.parseMonthKey(today.substring(0, 7))!!
        val plan = WidgetMonth.build(snapshot, year, month, today)
        assertTrue(plan.weekCount in 5..6)
        assertEquals(plan.weekCount * 7, plan.weeks.sumOf { it.days.size })
        // 오늘 칸이 정확히 하나.
        assertEquals(1, plan.weeks.flatMap { it.days }.count { it.isToday })
        // 어떤 칸이든 칩·막대가 있으면 제목이 비어 있지 않다.
        for (week in plan.weeks) {
            for (bar in week.spans) assertTrue(bar.title.isNotBlank())
            for (day in week.days) for (chip in day.chips) assertTrue(chip.title.isNotBlank())
        }
    }

    @Test
    fun `진짜 저장본을 사본으로 줄여도 내용이 같다`() {
        val first = WidgetSnapshot.parse(fixture())!!
        val again = WidgetSnapshot.parse(first.toJson())!!
        assertEquals(first.events, again.events)
        assertEquals(first.cats, again.cats)
        assertEquals(first.ddays, again.ddays)
        // 사본은 원본보다 작다(사진·메모·리뷰 본문을 담지 않는다).
        assertTrue(first.toJson().length < fixture().length)
    }

    @Test
    fun `v1_1_4 저장본의 여러 명 담당과 아이들 설정을 읽는다`() {
        val snapshot = WidgetSnapshot.parse(fixture114())
        assertNotNull(snapshot)
        val s = snapshot!!
        // v1.1.4 에서 늘어난 `settings.children`·`people(k1·k2)`·`who:[...]` 가 있어도
        // 위젯이 쓰는 값(분류·일정·D-day·하트)은 그대로 읽힌다.
        assertEquals(5, s.cats.size)
        assertEquals(6, s.events.size)
        assertEquals(3, s.ddays.size)
        assertEquals(2, s.ddays.count { it.pinned })
        assertTrue("일정 제목이 살아 있다", s.events.all { it.title.isNotBlank() })
        // 여러 명 담당이 붙은 일정도 날짜·제목·분류가 깨지지 않는다.
        assertTrue(s.events.any { it.title.contains("수원") })
        assertTrue("분류는 모두 앱의 분류 키", s.events.all { e -> s.cat(e.cat) != null })
    }

    @Test
    fun `v1_1_4 저장본으로 D-day 위젯을 1x1 과 기본 크기로 그린다`() {
        val snapshot = WidgetSnapshot.parse(fixture114())!!
        val today = WidgetDates.today()
        // 1×1 — 큰 숫자 하나만.
        val tiny = WidgetDdayPlan.items(snapshot, today, pick = "", max = 1)
        assertEquals(1, tiny.items.size)
        assertTrue(tiny.items[0].pinned)
        assertEquals(DdayLayout.TINY, WidgetDdayPlan.layout(56f, 56f))
        assertEquals(1, WidgetDdayPlan.maxItems(56f, 56f))
        // 4×2 기본 — 같은 첫 D-day 가 크게, 목록은 없다.
        val basic = WidgetDdayPlan.items(snapshot, today, pick = "", max = 3)
        assertEquals(3, basic.items.size)
        assertEquals(tiny.items[0].id, basic.items[0].id)
        // 고른 D-day 는 1×1 에서도 그 하나.
        val picked = WidgetDdayPlan.items(snapshot, today, pick = "dd-sample-3", max = 1)
        assertEquals(listOf("dd-sample-3"), picked.items.map { it.id })
        assertEquals("자기 생일", picked.items[0].label)
        assertEquals("자기 생일", WidgetDdayPlan.tinyLabel(picked.items[0].label, 110f))
    }
}
