package com.calendarmanager.calendar.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.2.11 `오늘 / 6` 두 줄 버튼 **배선** 검증 — 화면·위젯·미리보기 소스를 직접 읽어 확인한다.
 *
 * 단위 테스트는 Compose 화면이나 RemoteViews 를 띄울 수 없으므로(실기기·에뮬레이터 없음),
 * 크기 계산은 [com.calendarmanager.calendar.core.MonthHeaderTest] 가, 레이아웃 XML 은
 * `WidgetMonthLayoutTest` 가 검증하고, **세 곳이 모두 그 값을 실제로 쓰는지**는 여기서 소스로 고정한다.
 *
 * 특히 되돌아가면 안 되는 것:
 * - 앱 본체 달력 헤더의 `오늘` 버튼이 `오늘` + 숫자 **두 줄**이고, 높이는 [MonthHeader.TODAY_BOX_HEIGHT_DP] 다.
 * - 월간 위젯이 같은 두 줄을 그리고, 글자 크기를 [MonthHeader.Sizes.todayLabelSp]/`todaySp` 로 받는다.
 * - 설정 미리보기도 같은 모양·같은 문자열 자원을 쓴다(미리보기와 홈 화면이 어긋나지 않게).
 * - 분홍 바탕 같은 **채움색을 넣지 않는다** — 테두리와 글자 색만 테마를 따른다.
 */
class TodayButtonWiringTest {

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

    private val provider by lazy {
        source("src/main/java/com/calendarmanager/calendar/widget/MonthWidgetProvider.kt")
    }

    private val preview by lazy {
        source("src/main/java/com/calendarmanager/calendar/ui/WidgetStylePreview.kt")
    }

    private fun assertContains(haystack: String, needle: String, where: String) {
        assertTrue("$where 에 `$needle` 가 있어야 해요", haystack.contains(needle))
    }

    @Test
    fun `앱 본체 달력 헤더는 오늘과 숫자를 두 줄로 그린다`() {
        // 위 작은 `오늘` + 아래 큰 숫자 — 같은 상자 안 세로 배치.
        assertContains(monthScreen, "text = \"오늘\"", "MonthScreen")
        assertContains(monthScreen, "Dates.todayDayOfMonth().toString()", "MonthScreen")
        assertContains(monthScreen, "Column(horizontalAlignment = Alignment.CenterHorizontally)", "MonthScreen")
        // 크기는 위젯과 같은 상수에서 온다(두 곳이 따로 놀지 않게).
        assertContains(monthScreen, "MonthHeader.TODAY_BOX_DP.dp", "MonthScreen")
        assertContains(monthScreen, "MonthHeader.TODAY_BOX_HEIGHT_DP.dp", "MonthScreen")
        // 기능은 그대로 — 누르면 이번 달·오늘로 돌아온다.
        assertContains(monthScreen, "viewModel.setMonth(Dates.monthKey(today))", "MonthScreen")
        assertContains(monthScreen, "viewModel.selectDay(today)", "MonthScreen")
        assertContains(monthScreen, "contentDescription = \"오늘로 이동\"", "MonthScreen")
    }

    @Test
    fun `앱 본체 오늘 버튼은 바탕을 채우지 않고 테두리만 둔다`() {
        // 배경(background) 을 칠하는 호출이 없어야 한다 — 색은 테두리(border)와 글자색뿐.
        val start = monthScreen.indexOf("MonthHeader.TODAY_BOX_HEIGHT_DP.dp")
        assertTrue("오늘 버튼 자리를 찾지 못했어요", start >= 0)
        val box = monthScreen.substring(start, (start + 900).coerceAtMost(monthScreen.length))
        assertTrue("오늘 버튼에 background 채움을 두지 않는다", !box.contains(".background("))
        assertContains(box, ".border(1.5.dp", "MonthScreen 오늘 버튼")
    }

    @Test
    fun `월간 위젯은 같은 두 줄과 두 글자 크기를 쓴다`() {
        assertContains(provider, "R.id.month_today_label", "MonthWidgetProvider")
        assertContains(provider, "context.getString(R.string.widget_today_button)", "MonthWidgetProvider")
        assertContains(provider, "header.todayLabelSp", "MonthWidgetProvider")
        assertContains(provider, "header.todaySp", "MonthWidgetProvider")
        assertContains(provider, "Dates.todayDayOfMonth().toString()", "MonthWidgetProvider")
        // 테두리·글자 색 = 연월과 같은 palette.title, 칸 바탕은 투명(채움색 없음).
        assertContains(provider, "views.setInt(R.id.month_today_box, \"setColorFilter\", palette.title)", "MonthWidgetProvider")
        assertContains(provider, "views.setInt(R.id.month_today, \"setBackgroundColor\", 0)", "MonthWidgetProvider")
    }

    @Test
    fun `설정 미리보기도 같은 두 줄 버튼을 그린다`() {
        assertContains(preview, "MonthHeader.TODAY_BOX_HEIGHT_DP.dp", "WidgetStylePreview")
        assertContains(preview, "stringResource(R.string.widget_today_button)", "WidgetStylePreview")
        assertContains(preview, "MonthHeader.TODAY_LABEL_RATIO", "WidgetStylePreview")
        assertContains(preview, "Dates.todayDayOfMonth().toString()", "WidgetStylePreview")
    }
}
