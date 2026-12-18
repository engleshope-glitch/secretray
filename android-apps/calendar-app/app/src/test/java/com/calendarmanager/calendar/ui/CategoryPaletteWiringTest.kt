package com.calendarmanager.calendar.ui

import com.calendarmanager.calendar.core.CategoryColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.2.12 색 칩 **여러 줄 그리드** 배선 검증 — 분류 추가·수정 대화상자 소스를 직접 읽어 확인한다.
 *
 * 화면을 띄울 수 없으므로(실기기·에뮬레이터 없음) 색 값·톤은 `core/CategoryPaletteTest` 가 값으로 보고,
 * 여기서는 **스물네 칩이 한 줄에 몰리지 않고 대화상자 폭에 맞춰 여러 줄로 깔리는지**를 소스로 고정한다.
 * 되돌아가면 안 되는 것:
 * - 칩을 `CategoryColor.entries` 그대로 **chunked(여러 줄)** 로 그린다(예전처럼 한 Row 에 스물네 개를 넣지 않는다).
 * - 줄 수는 대화상자 폭에서 계산한다(좁은 화면에서 칩이 잘리지 않게) — 6칸 기본, 넓으면 8칸, 좁으면 4칸.
 * - 고른 칩은 **테두리 + 체크**로 표시하고, 칩마다 **선택 상태와 이름**이 화면 낭독기에 전달된다.
 */
class CategoryPaletteWiringTest {

    private val management by lazy {
        source("src/main/java/com/calendarmanager/calendar/ui/CategoryManagement.kt")
    }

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

    private fun assertContains(haystack: String, needle: String, where: String = "CategoryManagement") {
        assertTrue("$where 에 `$needle` 가 있어야 해요", haystack.contains(needle))
    }

    @Test
    fun `색 칩은 스물네 개를 여러 줄 그리드로 깐다`() {
        assertContains(management, "BoxWithConstraints(Modifier.fillMaxWidth())")
        assertContains(management, "CategoryColor.entries.chunked(columns)")
        assertContains(management, "rowColors.forEach { option ->")
        assertContains(management, "CategoryColorChip(")
        // 예전 한 줄짜리 배치는 남아 있으면 안 된다.
        assertTrue(
            "예전 한 줄 색 배치가 남아 있어요",
            !management.contains("CategoryColor.entries.forEach { option ->"),
        )
    }

    @Test
    fun `줄 수는 대화상자 폭에 맞춰 8 6 4칸 중에서 고른다`() {
        assertContains(management, "val columns = listOf(8, 6, 4).firstOrNull { n ->")
        // v1.2.15 — 보이는 동그라미는 30dp 그대로, 누르는 자리를 40dp 로 넓혀 그 폭으로 줄 수를 고른다.
        assertContains(management, "CategoryChipTouch * n + gap * (n - 1) <= maxWidth")
        assertContains(management, "private val CategoryChipSize = 30.dp")
        assertContains(management, "private val CategoryChipTouch = 40.dp")
        // 스물네 색이 8·6·4 로 나누어떨어져 마지막 줄이 어중간하게 남지 않는다.
        assertTrue(24 % 8 == 0 && 24 % 6 == 0 && 24 % 4 == 0)
    }

    @Test
    fun `고른 칩은 테두리와 체크로 표시하고 이름과 선택 상태를 읽어 준다`() {
        assertContains(management, "width = if (selected) 2.dp else 1.dp")
        assertContains(management, "imageVector = Icons.Default.Check")
        assertContains(management, "role = Role.RadioButton")
        assertContains(management, "selected = selected")
        // 소스에는 문자열 템플릿 그대로 들어 있다(스물네 색 → `색 (24가지)`).
        assertContains(management, "\"색 (\${CategoryColor.entries.size}가지)\"")
        assertEquals(24, CategoryColor.entries.size)
        assertContains(management, "color.label")
    }

    @Test
    fun `대화상자 내용은 길어져도 스크롤되어 버튼이 가려지지 않는다`() {
        assertContains(management, "Column(Modifier.verticalScroll(rememberScrollState()))")
    }
}
