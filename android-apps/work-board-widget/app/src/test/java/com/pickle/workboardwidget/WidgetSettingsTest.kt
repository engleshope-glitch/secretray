package com.pickle.workboardwidget

import com.pickle.workboardwidget.data.BackgroundDepth
import com.pickle.workboardwidget.data.FontScale
import com.pickle.workboardwidget.data.RowMode
import com.pickle.workboardwidget.data.WidgetSettings
import com.pickle.workboardwidget.data.WidgetTab
import com.pickle.workboardwidget.data.WidgetVisuals
import com.pickle.workboardwidget.data.WorkBoardLogic
import com.pickle.workboardwidget.data.WorkBoardStore
import com.pickle.workboardwidget.data.WorkTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** v1.1.0 위젯 설정 모델(글자 크기·줄 수·배경·토글)과 탭별 필터링 — JVM 단위 테스트. */
class WidgetSettingsTest {

    private val sampleJson = """
        [
          {"id":26,"title":"잇다 M3 (폰→폰·PC→폰) — alpha.9 스크롤 튜닝 반영 · 확인 대기","status":"in_progress","owner":"2번피클","category":"잇다","summary":"[개선] 12/28 alpha.9에 PC→폰 스크롤 튜닝 반영.","priority":100,"updated_at":"2026-12-28T08:29:18.862973+00:00"},
          {"id":31,"title":"[변경] 업무현황판(work-board) v7 배포 완료","status":"done","owner":"4번피클","category":"시스템","summary":"12/28 PR #21 배포·검증 완료.","priority":95,"updated_at":"2026-12-28T08:30:07.814973+00:00"},
          {"id":9,"title":"아침 브리핑 (12/28 발송 완료 · 매일 06:50)","status":"routine","owner":"메인피클","category":"시스템","summary":"날씨 포함.","priority":95,"updated_at":"2026-12-28T08:11:43.11294+00:00"},
          {"id":2,"title":"[변경] 모노웍스 크몽 2종 모두 승인 완료 (#962208·#962354)","status":"in_progress","owner":"4번피클","category":"모노웍스","summary":"12/28 17:22 승인 완료 알림톡 확인 · 공개 URL HTTP 200!","priority":90,"updated_at":"2026-12-28T08:27:03.929359+00:00"},
          {"id":1,"title":"잇다 Native v2 — alpha.9 배포 완료 · 실기기 확인 대기","status":"in_progress","owner":"2번피클","category":"잇다","summary":"[변경] 12/28 v0.2.0-native-alpha.9 배포.","priority":90,"updated_at":"2026-12-28T08:29:18.862973+00:00"},
          {"id":28,"title":"실전모의투자 v2.0.0 배포 완료 (장중 15분·20일 일봉)","status":"done","owner":"4번피클","category":"개인앱","summary":"12/28 PR #20 배포.","priority":90,"updated_at":"2026-12-28T08:12:17.781928+00:00"},
          {"id":11,"title":"피클 단톡방 1분 롱폴링 즉시응답 감시","status":"routine","owner":"공통","category":"시스템","summary":"5개 릴레이 가동.","priority":85,"updated_at":"2026-12-26T01:00:00+00:00"},
          {"id":30,"title":"아침 루틴 단독 운영 (07:30 조회수 · 07:40 GitHub 스캔)","status":"routine","owner":"4번피클","category":"시스템","summary":"정상 반영.","priority":80,"updated_at":"2026-12-28T01:00:00+00:00"},
          {"id":13,"title":"유튜브·소셜·블로그 발행 (꿀잠노트)","status":"routine","owner":"1번피클","category":"콘텐츠","summary":"발행 중.","priority":60,"updated_at":"2026-12-28T02:00:00+00:00"},
          {"id":3,"title":"AI 스톡 — 어도비 기존 계정 유예 대기","status":"in_progress","owner":"메인피클","category":"부수입","summary":"기존 계정 삭제 유지.","priority":80,"updated_at":"2026-12-28T07:00:00+00:00"},
          {"id":6,"title":"나만의 미니앱 아이디어 확정 대기","status":"in_progress","owner":"메인피클","category":"개인앱","summary":"답변 대기 중.","priority":40,"updated_at":"2026-12-27T07:00:00+00:00"},
          {"id":99,"title":"보류 항목","status":"hold","owner":"","category":"기타","summary":"","priority":5,"updated_at":"2026-12-20T00:00:00+00:00"}
        ]
    """.trimIndent()

    private fun tasks(): List<WorkTask> = requireNotNull(WorkBoardLogic.parseTasks(sampleJson))

    private fun task(
        id: Long = 1,
        title: String = "제목",
        status: String = "in_progress",
        owner: String = "4번피클",
        category: String = "시스템",
        summary: String = "",
        priority: Int = 50,
        updatedAt: String = "2026-12-28T08:00:00+00:00",
    ) = WorkTask(id, title, status, owner, category, summary, priority, updatedAt)

    // ── 글자 크기 프리셋 ────────────────────────────────────────────

    @Test
    fun defaultFontScaleIsLargeAndMatchesBriefSpValues() {
        assertEquals(FontScale.LARGE, FontScale.DEFAULT)

        // 보통 (1.0x): header 15, kpi val 20, kpi lbl 11, chip 10.5, title 14.5, sub 12, routine 11.5
        val n = FontScale.NORMAL
        assertEquals(1.0f, n.scale)
        assertEquals(15f, n.headerSp)
        assertEquals(20f, n.kpiValueSp)
        assertEquals(11f, n.kpiLabelSp)
        assertEquals(10.5f, n.chipSp)
        assertEquals(14.5f, n.titleSp)
        assertEquals(12f, n.subSp)
        assertEquals(11.5f, n.routineSp)

        // 크게 (1.25x) [DEFAULT]: header 18, kpi val 24, kpi lbl 13, chip 12.5, title 18, sub 14.5, routine 13.5
        val l = FontScale.LARGE
        assertEquals(1.25f, l.scale)
        assertEquals(18f, l.headerSp)
        assertEquals(24f, l.kpiValueSp)
        assertEquals(13f, l.kpiLabelSp)
        assertEquals(12.5f, l.chipSp)
        assertEquals(18f, l.titleSp)
        assertEquals(14.5f, l.subSp)
        assertEquals(13.5f, l.routineSp)

        // 아주 크게 (1.45x): header 20, kpi val 28, kpi lbl 14.5, chip 13.5, title 21, sub 16.5, routine 15
        val xl = FontScale.XLARGE
        assertEquals(1.45f, xl.scale)
        assertEquals(20f, xl.headerSp)
        assertEquals(28f, xl.kpiValueSp)
        assertEquals(14.5f, xl.kpiLabelSp)
        assertEquals(13.5f, xl.chipSp)
        assertEquals(21f, xl.titleSp)
        assertEquals(16.5f, xl.subSp)
        assertEquals(15f, xl.routineSp)

        // 특대 (1.65x): header 22, kpi val 31, kpi lbl 16, chip 14.5, title 24, sub 18.5, routine 16.5
        val h = FontScale.HUGE
        assertEquals(1.65f, h.scale)
        assertEquals(22f, h.headerSp)
        assertEquals(31f, h.kpiValueSp)
        assertEquals(16f, h.kpiLabelSp)
        assertEquals(14.5f, h.chipSp)
        assertEquals(24f, h.titleSp)
        assertEquals(18.5f, h.subSp)
        assertEquals(16.5f, h.routineSp)
    }

    @Test
    fun fontPresetsGrowMonotonicallyAndParseWithFallback() {
        val order = listOf(FontScale.NORMAL, FontScale.LARGE, FontScale.XLARGE, FontScale.HUGE)
        for (i in 0 until order.size - 1) {
            val a = order[i]
            val b = order[i + 1]
            assertTrue(a.headerSp < b.headerSp)
            assertTrue(a.kpiValueSp < b.kpiValueSp)
            assertTrue(a.kpiLabelSp < b.kpiLabelSp)
            assertTrue(a.tabSp < b.tabSp)
            assertTrue(a.chipSp < b.chipSp)
            assertTrue(a.titleSp < b.titleSp)
            assertTrue(a.subSp < b.subSp)
            assertTrue(a.routineSp < b.routineSp)
            assertTrue(a.updatedSp < b.updatedSp)
            assertTrue(a.offlineSp < b.offlineSp)
            assertTrue(a.scale < b.scale)
        }
        assertEquals(listOf("보통", "크게", "아주 크게", "특대"), FontScale.entries.map { it.label })
        assertEquals(FontScale.LARGE, FontScale.fromKey(null))
        assertEquals(FontScale.LARGE, FontScale.fromKey("없는값"))
        assertEquals(FontScale.NORMAL, FontScale.fromKey("normal"))
        assertEquals(FontScale.XLARGE, FontScale.fromKey("xlarge"))
        assertEquals(FontScale.HUGE, FontScale.fromKey("huge"))
    }

    // ── 표시 항목 수 ───────────────────────────────────────────────

    @Test
    fun rowModesParseAndDefaultToAuto() {
        assertEquals(RowMode.AUTO, RowMode.DEFAULT)
        assertNull(RowMode.AUTO.fixedRows)
        assertEquals(3, RowMode.ROWS_3.fixedRows)
        assertEquals(4, RowMode.ROWS_4.fixedRows)
        assertEquals(5, RowMode.ROWS_5.fixedRows)
        assertEquals(6, RowMode.ROWS_6.fixedRows)
        assertEquals(listOf("자동", "3줄", "4줄", "5줄", "6줄"), RowMode.entries.map { it.label })
        assertEquals(RowMode.AUTO, RowMode.fromKey(null))
        assertEquals(RowMode.AUTO, RowMode.fromKey("99"))
        assertEquals(RowMode.ROWS_4, RowMode.fromKey("4"))
    }

    @Test
    fun fixedRowModeOverridesHeightAndAutoFollowsFontScale() {
        val large = WidgetSettings.DEFAULT
        assertEquals(FontScale.LARGE, large.fontScale)
        assertEquals(RowMode.AUTO, large.rowMode)
        assertEquals(BackgroundDepth.DEFAULT_90, large.background)
        assertTrue(large.showSubLine && large.showKpi && large.showRoutine)

        // 자동: 기본 크게(1.25x) 4×5(380dp) → 4줄, 아주 크게/특대 → 3줄
        assertEquals(4, WidgetVisuals.effectiveRows(large, 380f))
        assertEquals(3, WidgetVisuals.effectiveRows(large.copy(fontScale = FontScale.XLARGE), 380f))
        assertEquals(3, WidgetVisuals.effectiveRows(large.copy(fontScale = FontScale.HUGE), 380f))
        assertEquals(5, WidgetVisuals.effectiveRows(large, 460f))

        // 강제 3~6줄은 높이와 무관하게 그대로 지킨다
        for ((mode, expected) in listOf(
            RowMode.ROWS_3 to 3,
            RowMode.ROWS_4 to 4,
            RowMode.ROWS_5 to 5,
            RowMode.ROWS_6 to 6,
        )) {
            assertEquals(expected, WidgetVisuals.effectiveRows(WidgetSettings(rowMode = mode), 180f))
            assertEquals(expected, WidgetVisuals.effectiveRows(WidgetSettings(rowMode = mode, fontScale = FontScale.HUGE), 600f))
        }

        // 큰 글씨에서 자동은 줄 수가 적거나 같다
        val heights = listOf(250f, 310f, 380f, 460f, 600f)
        heights.forEach { h ->
            val normal = WidgetVisuals.effectiveRows(WidgetSettings(fontScale = FontScale.NORMAL), h)
            val big = WidgetVisuals.effectiveRows(WidgetSettings(fontScale = FontScale.LARGE), h)
            val huge = WidgetVisuals.effectiveRows(WidgetSettings(fontScale = FontScale.HUGE), h)
            assertTrue("h=$h normal=$normal big=$big", normal >= big)
            assertTrue("h=$h big=$big huge=$huge", big >= huge)
            assertTrue(normal in 3..6 && big in 3..6 && huge in 3..6)
        }
    }

    // ── 배경 진하기 ────────────────────────────────────────────────

    @Test
    fun backgroundDepthsHaveExpectedAlphaAndDistinctDrawables() {
        assertEquals(BackgroundDepth.DEFAULT_90, BackgroundDepth.DEFAULT)
        assertEquals(listOf(95, 90, 72, 45), BackgroundDepth.entries.map { it.alphaPercent })
        assertEquals(listOf("진하게 95%", "기본 90%", "반투명 72%", "투명 45%"), BackgroundDepth.entries.map { it.label })
        BackgroundDepth.entries.forEach { depth ->
            val actualPercent = depth.alphaByte / 255f * 100f
            assertTrue(
                "${depth.name}: alphaByte=${depth.alphaByte} ($actualPercent%) vs ${depth.alphaPercent}%",
                abs(actualPercent - depth.alphaPercent) <= 1f,
            )
            // 색상 RGB 는 같은 딥 다크(#11161D) 유지 — 알파만 다르다
            assertEquals(0x11161D, depth.argb and 0xFFFFFF)
            assertEquals(depth.argb, (depth.alphaByte shl 24) or 0x11161D)
        }
        val resIds = BackgroundDepth.entries.map { WidgetVisuals.backgroundDrawableRes(it) }
        assertEquals(resIds.size, resIds.toSet().size)
        assertEquals(R.drawable.widget_wb_bg_95, WidgetVisuals.backgroundDrawableRes(BackgroundDepth.DARK_95))
        assertEquals(R.drawable.widget_wb_bg_90, WidgetVisuals.backgroundDrawableRes(BackgroundDepth.DEFAULT_90))
        assertEquals(R.drawable.widget_wb_bg_72, WidgetVisuals.backgroundDrawableRes(BackgroundDepth.TRANSLUCENT_72))
        assertEquals(R.drawable.widget_wb_bg_45, WidgetVisuals.backgroundDrawableRes(BackgroundDepth.CLEAR_45))

        assertEquals(BackgroundDepth.DEFAULT_90, BackgroundDepth.fromKey(null))
        assertEquals(BackgroundDepth.DEFAULT_90, BackgroundDepth.fromKey("0"))
        assertEquals(BackgroundDepth.DARK_95, BackgroundDepth.fromKey("95"))
        assertEquals(BackgroundDepth.CLEAR_45, BackgroundDepth.fromKey("45"))
    }

    // ── 표시 토글 ──────────────────────────────────────────────────

    @Test
    fun visibilityTogglesAffectTitleLinesAndAutoRowRoom() {
        val base = WidgetSettings(fontScale = FontScale.LARGE)

        // 보조 줄 표시 → 제목 1줄 / 숨김 → 제목 2줄
        assertEquals(1, WidgetVisuals.titleMaxLines(base))
        assertEquals(2, WidgetVisuals.titleMaxLines(base.copy(showSubLine = false)))

        // 토글 상태가 설정에 그대로 남는다
        assertFalse(base.copy(showSubLine = false).showSubLine)
        assertFalse(base.copy(showKpi = false).showKpi)
        assertFalse(base.copy(showRoutine = false).showRoutine)

        // KPI 를 숨기면 자동 줄 수가 늘어난다 (380dp · 크게: 4 → 5)
        assertEquals(4, WidgetVisuals.effectiveRows(base, 380f))
        assertEquals(5, WidgetVisuals.effectiveRows(base.copy(showKpi = false), 380f))
        // KPI + 루틴 둘 다 숨기면 6줄까지
        assertEquals(6, WidgetVisuals.effectiveRows(base.copy(showKpi = false, showRoutine = false), 380f))
        // 보조 줄을 숨기면 제목이 2줄이 되어 자동 줄 수는 줄어든다
        assertTrue(
            WidgetVisuals.effectiveRows(base.copy(showSubLine = false), 380f) <=
                WidgetVisuals.effectiveRows(base, 380f),
        )
    }

    @Test
    fun preferencesFileIsSharedWithWidgetDataStore() {
        assertEquals(WorkBoardStore.PREFS_NAME, WidgetSettings.PREFS_NAME)
        val keys = listOf(
            WidgetSettings.KEY_FONT_SCALE,
            WidgetSettings.KEY_ROW_MODE,
            WidgetSettings.KEY_BACKGROUND,
            WidgetSettings.KEY_SHOW_SUB_LINE,
            WidgetSettings.KEY_SHOW_KPI,
            WidgetSettings.KEY_SHOW_ROUTINE,
            WidgetSettings.KEY_SELECTED_TAB,
        )
        assertEquals(keys.size, keys.toSet().size)
        // 데이터 캐시 키와 겹치지 않는다
        assertNotEquals(WorkBoardStore.KEY_RAW, WidgetSettings.KEY_FONT_SCALE)
        assertNotEquals(WorkBoardStore.KEY_FETCHED, WidgetSettings.KEY_SELECTED_TAB)
    }

    // ── 탭(진행 / 로그 / 루틴 / 완료) ──────────────────────────────

    @Test
    fun tabsHaveFourOrderedLabelsAndDefaultToProgress() {
        assertEquals(WidgetTab.PROGRESS, WidgetTab.DEFAULT)
        assertEquals(listOf("진행", "로그", "루틴", "완료"), WidgetTab.ALL.map { it.label })
        assertEquals(listOf("progress", "log", "routine", "done"), WidgetTab.ALL.map { it.key })
        assertEquals(WidgetTab.PROGRESS, WidgetTab.fromKey(null))
        assertEquals(WidgetTab.PROGRESS, WidgetTab.fromKey("모름"))
        assertEquals(WidgetTab.LOG, WidgetTab.fromKey("log"))
        assertEquals(WidgetTab.ROUTINE, WidgetTab.fromKey("routine"))
        assertEquals(WidgetTab.DONE, WidgetTab.fromKey("done"))
        assertEquals(4, WidgetTab.ALL.map { it.accentColor }.toSet().size)
    }

    @Test
    fun tabProgressFiltersInProgressByPriority() {
        val rows = WorkBoardLogic.rowsForTab(tasks(), WidgetTab.PROGRESS, 6)
        assertEquals(listOf(26L, 1L, 2L, 3L, 6L), rows.map { it.task.id })
        // 태그가 있는 진행 항목은 태그 칩을 유지하고, 없으면 `진행` 칩
        assertEquals(listOf("개선", "변경", "변경", "진행", "진행"), rows.map { it.chip })
        assertEquals(WorkBoardLogic.chipColor("개선"), rows[0].chipColor)
        assertEquals(WorkBoardLogic.chipColor("진행"), rows[3].chipColor)
        assertTrue(rows[3].subLine.contains("· 진행 중 ·"))
        assertTrue(rows[0].subLine.startsWith("2번피클 · [개선] · "))
        // 앞머리 [태그] 는 떼고 제목으로
        assertEquals("모노웍스 크몽 2종 모두 승인 완료 (#962208·#962354)", rows[2].title)
        // 줄 수 제한
        assertEquals(listOf(26L, 1L, 2L), WorkBoardLogic.rowsForTab(tasks(), WidgetTab.PROGRESS, 3).map { it.task.id })
    }

    @Test
    fun tabLogShowsTaggedNonInProgressNewestFirst() {
        val rows = WorkBoardLogic.rowsForTab(tasks(), WidgetTab.LOG, 6)
        // 진행 중 태그 항목(id 26·2·1)은 진행 탭에 있으므로 로그 탭에서는 빠진다 (웹 v7과 같은 규칙)
        assertEquals(listOf(31L, 28L), rows.map { it.task.id })
        assertEquals(listOf("변경", "변경"), rows.map { it.chip })
        assertEquals(WorkBoardLogic.chipColor("변경"), rows[0].chipColor)
        assertEquals("업무현황판(work-board) v7 배포 완료", rows[0].title)
        assertTrue(rows[0].subLine.startsWith("4번피클 · [변경] · "))
        assertEquals(listOf(31L), WorkBoardLogic.rowsForTab(tasks(), WidgetTab.LOG, 1).map { it.task.id })
        // 태그가 있는 완료/루틴 항목을 최신 갱신순으로 정렬
        val mixed = listOf(
            task(id = 1, title = "[문제] 오류", status = "done", updatedAt = "2026-12-28T01:00:00+00:00"),
            task(id = 2, title = "[특이점] 확인", status = "routine", updatedAt = "2026-12-28T05:00:00+00:00"),
            task(id = 3, title = "평범", status = "done", updatedAt = "2026-12-28T09:00:00+00:00"),
        )
        val mixedRows = WorkBoardLogic.rowsForTab(mixed, WidgetTab.LOG, 6)
        assertEquals(listOf(2L, 1L), mixedRows.map { it.task.id })
        assertEquals(listOf("특이점", "문제"), mixedRows.map { it.chip })
    }

    @Test
    fun tabRoutineListsRoutineByPriority() {
        val rows = WorkBoardLogic.rowsForTab(tasks(), WidgetTab.ROUTINE, 6)
        assertEquals(listOf(9L, 11L, 30L, 13L), rows.map { it.task.id })
        assertTrue(rows.all { it.chip == "루틴" })
        assertTrue(rows.all { it.chipColor == WorkBoardLogic.chipColor("루틴") })
        assertTrue(rows.all { it.subLine.contains("· 루틴 · ") })
        assertEquals(listOf(9L, 11L), WorkBoardLogic.rowsForTab(tasks(), WidgetTab.ROUTINE, 2).map { it.task.id })
    }

    @Test
    fun tabDoneShowsDoneNewestFirst() {
        val rows = WorkBoardLogic.rowsForTab(tasks(), WidgetTab.DONE, 6)
        assertEquals(listOf(31L, 28L), rows.map { it.task.id })
        assertTrue(rows.all { it.chip == "완료" })
        assertTrue(rows.all { it.chipColor == WorkBoardLogic.chipColor("완료") })
        assertTrue(rows[0].subLine.contains("· 완료 · "))
        assertEquals(listOf(31L), WorkBoardLogic.rowsForTab(tasks(), WidgetTab.DONE, 1).map { it.task.id })
        // 보류(hold) 항목은 어느 탭에도 나오지 않는다
        WidgetTab.ALL.forEach { tab ->
            assertFalse(WorkBoardLogic.rowsForTab(tasks(), tab, 6).any { it.task.id == 99L })
        }
        // 0줄 요청 → 빈 목록
        WidgetTab.ALL.forEach { tab ->
            assertTrue(WorkBoardLogic.rowsForTab(tasks(), tab, 0).isEmpty())
        }
    }

    @Test
    fun tabChipColorsAndSubLineLabel() {
        assertEquals(0xFFB388FF.toInt(), WorkBoardLogic.chipColor("루틴"))
        assertEquals(0xFF66BB6A.toInt(), WorkBoardLogic.chipColor("완료"))
        assertEquals(0xFFFFB74D.toInt(), WorkBoardLogic.chipColor("로그"))
        assertEquals(
            "4번피클 · 루틴 · 요약 첫 줄",
            WorkBoardLogic.subLineWithLabel(task(owner = "4번피클", summary = "[개선] 요약 첫 줄\n둘째 줄"), "루틴"),
        )
        assertEquals(
            "미지정 · 루틴",
            WorkBoardLogic.subLineWithLabel(task(owner = "", summary = ""), "루틴"),
        )
    }
}
