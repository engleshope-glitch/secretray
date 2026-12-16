package com.calendarmanager.calendar.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.2.9 날짜 칸 더블탭 **배선** 검증 — 화면 소스를 직접 읽어 확인한다.
 *
 * 단위 테스트는 Compose 화면을 띄울 수 없으므로(실기기·에뮬레이터 없음), 판단 로직은 [DayTapTest] 가
 * [com.calendarmanager.calendar.core.DayTapDetector] 로 검증하고, **달력 화면이 그 로직을 실제로 쓰는지**는
 * 여기서 소스로 고정한다. 특히 아래 두 가지가 되돌아가면 안 된다.
 *
 * - 한 번 탭이 **더블탭을 기다리지 않고** 바로 날짜를 고르는가 → `combinedClickable`·
 *   `detectTapGestures(onDoubleTap = …)` 를 쓰지 않고, `clickable` 안에서 판단한다.
 * - 더블탭이면 **그 날짜로** `openAddSheet` 를 부르는가(먼저 `selectDay` 로 그 날을 고른 뒤).
 */
class DayTapWiringTest {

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

    private val monthScreen by lazy {
        source("src/main/java/com/calendarmanager/calendar/ui/MonthScreen.kt")
    }

    private val viewModel by lazy {
        source("src/main/java/com/calendarmanager/calendar/ui/CalendarViewModel.kt")
    }

    /** `fun tapDay(...) { ... }` 본문만 잘라 낸다. */
    private fun tapDayBody(): String {
        val start = monthScreen.indexOf("fun tapDay(")
        assertTrue("MonthScreen 에 tapDay 가 있어야 해요", start >= 0)
        val open = monthScreen.indexOf('{', start)
        var depth = 0
        for (i in open until monthScreen.length) {
            when (monthScreen[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return monthScreen.substring(open, i + 1)
                }
            }
        }
        error("tapDay 본문을 찾지 못했어요")
    }

    /** 달력 화면이 더블탭 판단을 [com.calendarmanager.calendar.core.DayTapDetector] 에 맡긴다. */
    @Test
    fun `달력 화면은 날짜 탭을 DayTapDetector 로 판단한다`() {
        assertTrue(
            "MonthScreen 이 DayTapDetector 를 import 해야 해요",
            monthScreen.contains("import com.calendarmanager.calendar.core.DayTapDetector"),
        )
        assertTrue(
            "DayTapDetector 를 화면 수명 동안 하나만 기억해야 해요(remember)",
            monthScreen.contains("val dayTap = remember { DayTapDetector() }"),
        )
        assertTrue(
            "tapDay 가 날짜 칸 탭을 한 곳에서 처리해야 해요",
            monthScreen.contains("fun tapDay(key: String)"),
        )
    }

    /** 한 번 탭은 **기다리지 않고** 그 날짜를 고른다 — 더블탭 대기용 API 를 쓰지 않는다. */
    @Test
    fun `한 번 탭의 반응을 더블탭 시간만큼 늦추지 않는다`() {
        assertFalse(
            "combinedClickable 은 한 번 탭을 더블탭 시간만큼 늦춘다",
            monthScreen.contains("combinedClickable"),
        )
        assertFalse(
            "detectTapGestures(onDoubleTap=…) 도 한 번 탭을 늦춘다",
            monthScreen.contains("onDoubleTap"),
        )
        // 날짜 칸은 여전히 clickable 로 즉시 반응한다(리플·접근성 유지).
        assertTrue("날짜 칸은 clickable 로 누른다", monthScreen.contains(".clickable { onDayTap(cell.key) }"))
        val body = tapDayBody()
        assertTrue("한 번 탭에서도 그 날짜를 골라야 해요", body.contains("viewModel.selectDay(key)"))
    }

    /** 더블탭이면 그 날짜로 새 일정 시트를 연다 — 날짜를 고른 **뒤에** 연다. */
    @Test
    fun `더블탭이면 그 날짜로 새 일정 시트를 연다`() {
        val body = tapDayBody()
        assertTrue("더블탭은 DayTapDetector 결과로 가른다", body.contains("dayTap.onTap(key,"))
        assertTrue("그 날짜가 채워진 시트를 연다", body.contains("viewModel.openAddSheet(key)"))
        assertFalse(
            "날짜 없이 열면 오늘로 열려 버린다 — 인자 없이 부르지 않는다",
            body.contains("openAddSheet()"),
        )
        // 시트에는 그 날짜가 먼저 골라져 있어야 한다(아래 일정 목록도 그 날 기준).
        val select = body.indexOf("viewModel.selectDay(key)")
        val open = body.indexOf("viewModel.openAddSheet(key)")
        assertTrue("selectDay 가 openAddSheet 보다 먼저", select in 0 until open)
    }

    /** 시트 중복 방지 — 이미 열려 있으면 아무것도 하지 않는다(더블탭이 두 겹으로 쌓이지 않게). */
    @Test
    fun `시트가 이미 열려 있으면 다시 열지 않는다`() {
        val start = viewModel.indexOf("fun openAddSheet(")
        assertTrue("openAddSheet 가 있어야 해요", start >= 0)
        val body = viewModel.substring(start, minOf(viewModel.length, start + 400))
        assertTrue(
            "openAddSheet 는 새 일정·수정 시트가 열려 있으면 그대로 돌아가야 해요",
            body.contains("if (_adding.value != null || _editingId.value != null) return"),
        )
    }
}
