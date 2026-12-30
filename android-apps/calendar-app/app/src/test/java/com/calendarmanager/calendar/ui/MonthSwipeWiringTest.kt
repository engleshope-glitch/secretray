package com.calendarmanager.calendar.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.2.19 달력 스와이프·뷰 유지 **배선** 검증 — 화면·ViewModel·시작 화면 소스를 직접 읽어 확인한다.
 *
 * 판단 로직은 [com.calendarmanager.calendar.core.MonthSwipeTest] 가
 * [com.calendarmanager.calendar.core.MonthSwipe] 로 검증하고, 여기서는 화면이 그 로직을 실제로 쓰는지 소스로 고정한다.
 *
 * - 달력 화면이 좌우 스와이프를 [com.calendarmanager.calendar.core.MonthSwipe] 로 판단해 달을 넘기는가
 * - 일정을 저장할 때 **등록한 탭(달력/목록)을 그대로** 두는가(무조건 목록으로 옮기던 코드 제거)
 * - 기본 시작 화면이 **달력**인가
 */
class MonthSwipeWiringTest {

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

    /** `fun 이름(...)` 의 본문 `{ ... }` 만 잘라 낸다. */
    private fun bodyOf(text: String, marker: String): String {
        val start = text.indexOf(marker)
        assertTrue("$marker 가 있어야 해요", start >= 0)
        val open = text.indexOf('{', start)
        assertTrue("$marker 본문이 있어야 해요", open >= 0)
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
        error("$marker 본문을 찾지 못했어요")
    }

    private val monthScreen by lazy {
        source("src/main/java/com/calendarmanager/calendar/ui/MonthScreen.kt")
    }

    private val viewModel by lazy {
        source("src/main/java/com/calendarmanager/calendar/ui/CalendarViewModel.kt")
    }

    private val startScreen by lazy {
        source("src/main/java/com/calendarmanager/calendar/core/StartScreen.kt")
    }

    /** 달력 화면이 좌우 스와이프 판단을 [com.calendarmanager.calendar.core.MonthSwipe] 에 맡긴다. */
    @Test
    fun `달력 화면은 좌우 스와이프를 MonthSwipe 로 판단한다`() {
        assertTrue(
            "MonthScreen 이 MonthSwipe 를 import 해야 해요",
            monthScreen.contains("import com.calendarmanager.calendar.core.MonthSwipe"),
        )
        assertTrue("포인터 입력(pointerInput)으로 스와이프를 받아야 해요", monthScreen.contains(".pointerInput(Unit)"))
        assertTrue("가장자리 터치는 무시해야 해요", monthScreen.contains("MonthSwipe.isEdgeStart("))
        assertTrue("처음 움직임으로 방향을 정해야 해요", monthScreen.contains("MonthSwipe.axis("))
        assertTrue("손을 뗀 이동으로 넘길 달을 정해야 해요", monthScreen.contains("MonthSwipe.monthDelta("))
        assertTrue(
            "왼쪽이면 다음 달·오른쪽이면 이전 달로 달을 넘겨야 해요",
            monthScreen.contains("viewModel.setMonth(Dates.shiftMonth(currentMonth, delta))"),
        )
        assertTrue(
            "가로 끄기가 정해지면 Initial pass 로 먼저 움직임을 소비해야 해요(날짜 칸 탭 방지)",
            monthScreen.contains("awaitPointerEvent(PointerEventPass.Initial)") && monthScreen.contains("change.consume()"),
        )
        assertTrue(
            "세로 끄기는 그만두어 화면 스크롤에 맡겨야 해요",
            monthScreen.contains("} else if (axis == MonthSwipe.Axis.Y) {"),
        )
        assertTrue(
            "스와이프 뒤 앞 탭을 잊어야 해요(다음 탭이 더블탭으로 이어지지 않게)",
            bodyOf(monthScreen, "val swipeModifier = Modifier.pointerInput(Unit)").contains("dayTap.clear()"),
        )
    }

    /** 일정을 저장해도 등록한 탭을 그대로 둔다 — 무조건 목록으로 옮기던 코드가 돌아오면 안 된다. */
    @Test
    fun `일정을 저장하면 등록한 탭을 그대로 둔다`() {
        val add = bodyOf(viewModel, "fun add(fields: EventFields, repeat: RepeatSpec)")
        assertFalse(
            "저장하면 무조건 목록 탭으로 옮기던 코드(_tab.value = AppTab.EVENTS)가 있으면 안 돼요",
            add.contains("_tab.value = AppTab.EVENTS"),
        )
        assertTrue(
            "달력 탭에서 저장하면 그 일정의 날짜가 고른 날로 보이는 달력 그대로여야 해요",
            add.contains("if (_tab.value == AppTab.CALENDAR) selectDay(event.date)"),
        )
        // 목록 탭에서 저장할 때는 탭을 바꾸는 코드가 없다 — 목록 그대로.
        assertFalse(add.contains("_tab.value = AppTab.CALENDAR"))
        assertFalse(add.contains("setTab("))
    }

    /** 기본 시작 화면은 달력이다(v1.2.19 — 항상 달력이 우선). */
    @Test
    fun `기본 시작 화면은 달력이다`() {
        assertTrue(
            "StartScreen.DEFAULT 가 달력이어야 해요",
            startScreen.contains("val DEFAULT: StartScreen = CALENDAR"),
        )
        assertFalse(
            "StartScreen.DEFAULT 가 다시 목록이면 안 돼요",
            startScreen.contains("val DEFAULT: StartScreen = LIST"),
        )
    }
}
