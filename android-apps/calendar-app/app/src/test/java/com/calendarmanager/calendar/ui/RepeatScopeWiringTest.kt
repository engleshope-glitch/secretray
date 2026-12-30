package com.calendarmanager.calendar.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.18.1 반복 일정 회차별 수정·삭제 **배선** 검증 — 화면·ViewModel·저장소 소스를 직접 읽어 확인한다.
 * 판단 로직은 [com.calendarmanager.calendar.core.RepeatScopeTest] 가 [com.calendarmanager.calendar.core.Series] 로 검증하고,
 * 여기서는 화면이 그 로직을 실제로 부르는지 소스로 고정한다.
 */
class RepeatScopeWiringTest {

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
    private val sheet by lazy { source("src/main/java/com/calendarmanager/calendar/ui/EditEventSheet.kt") }
    private val viewModel by lazy { source("src/main/java/com/calendarmanager/calendar/ui/CalendarViewModel.kt") }
    private val repo by lazy { source("src/main/java/com/calendarmanager/calendar/data/CalendarRepository.kt") }
    private val monthWidget by lazy { source("src/main/java/com/calendarmanager/calendar/widget/MonthWidgetProvider.kt") }

    @Test
    fun `반복 회차를 누르면 이 회차만 수정과 시리즈 전체 수정을 고르게 한다`() {
        assertTrue(app.contains("RepeatScopeDialog("))
        assertTrue(app.contains("viewModel::chooseEditSingle"))
        assertTrue(app.contains("viewModel::chooseEditSeries"))
        assertTrue(sheet.contains("이 회차만 수정"))
        assertTrue(sheet.contains("시리즈 전체 수정"))
        assertTrue(viewModel.contains("fun chooseEditSingle()"))
        assertTrue(viewModel.contains("fun chooseEditSeries()"))
    }

    @Test
    fun `시트는 이 회차만 수정과 시리즈 전체 수정을 저장소의 다른 길로 보낸다`() {
        assertTrue(viewModel.contains("fun saveEditing("))
        assertTrue(viewModel.contains("repo.updateOccurrence(id, fields)"))
        assertTrue(repo.contains("fun updateOccurrence("))
        assertTrue(repo.contains("Series.editSingle("))
    }

    @Test
    fun `삭제는 이 회차만 삭제와 시리즈 전체 삭제를 고르게 한다`() {
        assertTrue(sheet.contains("이 회차만 삭제"))
        assertTrue(sheet.contains("시리즈 전체 삭제"))
        assertTrue(sheet.contains("DeleteScope.OCCURRENCE"))
        assertTrue(sheet.contains("DeleteScope.SERIES"))
        assertTrue(app.contains("DeleteScope.OCCURRENCE -> viewModel.deleteOccurrence(target.id)"))
        assertTrue(app.contains("DeleteScope.SERIES -> viewModel.delete(target.id)"))
        assertTrue(viewModel.contains("fun deleteOccurrence("))
        assertTrue(repo.contains("fun deleteOccurrence("))
        assertTrue(repo.contains("Series.excludeDate("))
    }

    @Test
    fun `특수 RRULE 은 원문을 보여 주고 잠근다`() {
        assertTrue(sheet.contains("Rrule.isSpecial(event.rrule)"))
        assertTrue(sheet.contains("원문: "))
    }

    @Test
    fun `위젯도 exdates 로 숨긴 머리를 그리지 않는다`() {
        assertTrue(monthWidget.contains("Events.display(Events.fromDocument(doc))"))
    }
}
