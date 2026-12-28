package com.pickle.workboardwidget

import com.pickle.workboardwidget.data.FontScale
import com.pickle.workboardwidget.data.SubLineMode
import com.pickle.workboardwidget.data.WidgetTab
import com.pickle.workboardwidget.data.WorkBoardApi
import com.pickle.workboardwidget.data.WorkBoardLogic
import com.pickle.workboardwidget.data.WorkTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/** 업무현황판 위젯 로직 — 네트워크·안드로이드 없이 JVM 에서 검증한다. */
class WorkBoardLogicTest {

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

    @Test
    fun tasksUrlMatchesWorkBoardDataSource() {
        assertEquals(
            "https://zzrgjdzybrjemkorrlmj.supabase.co/rest/v1/pickle_tasks" +
                "?select=id,title,status,owner,category,summary,priority,updated_at" +
                "&order=priority.desc,updated_at.desc",
            WorkBoardApi.tasksUrl(),
        )
        assertEquals("sb_publishable_1O-0pNy8_vOFMr51HHgxxg_qkt8d4wm", WorkBoardApi.API_KEY)
    }

    @Test
    fun parseTasksReadsFieldsAndToleratesMissingValues() {
        val list = tasks()
        assertEquals(12, list.size)
        assertEquals(26L, list[0].id)
        assertEquals("in_progress", list[0].status)
        assertEquals(100, list[0].priority)
        assertEquals("2026-12-28T08:29:18.862973+00:00", list[0].updatedAt)
        assertEquals("", list.last().owner)
        assertNull(WorkBoardLogic.parseTasks(null))
        assertNull(WorkBoardLogic.parseTasks("not json"))
        assertNull(WorkBoardLogic.parseTasks("{\"error\":\"x\"}"))
        assertEquals(0, WorkBoardLogic.parseTasks("[]")?.size)
    }

    @Test
    fun countsMatchMergedTabNumbersAndHeaderTotal() {
        val c = WorkBoardLogic.counts(tasks())
        assertEquals(12, c.total)
        assertEquals(5, c.inProgress) // 26, 2, 1, 3, 6
        assertEquals(2, c.log)        // 31, 28 — 진행 중 제외 + 로그 태그 있는 항목
        assertEquals(4, c.routine)    // 9, 11, 30, 13
        assertEquals(2, c.done)       // 31, 28
        assertEquals("hold", WorkBoardLogic.statusGroup(task(status = "hold")))

        // 탭 카드 숫자(forTab)는 그 탭의 실제 행 목록(제한 없음)과 정확히 같아야 한다.
        assertEquals(c.inProgress, c.forTab(WidgetTab.PROGRESS))
        assertEquals(c.log, c.forTab(WidgetTab.LOG))
        assertEquals(c.routine, c.forTab(WidgetTab.ROUTINE))
        assertEquals(c.done, c.forTab(WidgetTab.DONE))
        WidgetTab.ALL.forEach { tab ->
            assertEquals(
                "tab=${tab.key}",
                c.forTab(tab),
                WorkBoardLogic.rowsForTab(tasks(), tab, Int.MAX_VALUE).size,
            )
        }
    }

    @Test
    fun logTagDetectsExplicitTagsAndKeywords() {
        assertEquals("개선", WorkBoardLogic.logTagOf(task(title = "잇다 M3", summary = "[개선] 스크롤 튜닝")))
        assertEquals("변경", WorkBoardLogic.logTagOf(task(title = "[변경] 업무현황판 v7 배포 완료")))
        assertEquals("문제", WorkBoardLogic.logTagOf(task(summary = "서버 오류가 발생했어요")))
        assertEquals("특이점", WorkBoardLogic.logTagOf(task(summary = "특이점 발견")))
        assertEquals("변경", WorkBoardLogic.logTagOf(task(title = "v2.0.0 배포 완료")))
        assertEquals("변경", WorkBoardLogic.logTagOf(task(title = "평범한 제목", category = "이슈/변경")))
        assertNull(WorkBoardLogic.logTagOf(task(title = "평범한 제목", summary = "평범한 요약", category = "시스템")))
        // 명시 태그가 낱말 추정보다 우선한다.
        assertEquals("개선", WorkBoardLogic.logTagOf(task(title = "[개선] 배포 지연 해결")))
    }

    @Test
    fun displayTitleStripsLeadingTagAndSubLineHasOwnerTagSummary() {
        assertEquals("업무현황판(work-board) v7 배포 완료", WorkBoardLogic.displayTitle("[변경] 업무현황판(work-board) v7 배포 완료"))
        assertEquals("잇다 M3", WorkBoardLogic.displayTitle("잇다 M3"))

        val t = task(owner = "2번피클", title = "[개선] 잇다 M3", summary = "첫 줄 요약\n둘째 줄은 안 보여요")
        assertEquals("2번피클 · [개선] · 첫 줄 요약", WorkBoardLogic.subLine(t, active = true, tag = "개선"))
        assertEquals(
            "2번피클 · [개선] · 스크롤 튜닝 반영",
            WorkBoardLogic.subLine(task(owner = "2번피클", summary = "[개선] 스크롤 튜닝 반영\n둘째 줄"), active = true, tag = "개선"),
        )
        assertEquals("4번피클 · 진행 중 · 요약", WorkBoardLogic.subLine(task(summary = "요약"), active = true, tag = null))
        assertEquals("미지정 · 진행 중", WorkBoardLogic.subLine(task(owner = ""), active = true, tag = null))
        assertEquals("4번피클 · 완료 · 요약", WorkBoardLogic.subLine(task(summary = "요약"), active = false, tag = null))
    }

    @Test
    fun subLineModesPickOwnerOnlyDetailOrNothing() {
        val rows = WorkBoardLogic.rowsForTab(tasks(), WidgetTab.PROGRESS, 6)
        val row = rows.first { it.task.id == 26L }
        assertEquals("2번피클", row.ownerLine)
        assertEquals("2번피클 · [개선] · 12/28 alpha.9에 PC→폰 스크롤 튜닝 반영.", row.subLine)

        // 담당만 → 담당자 한 명만 (세부 요약·태그 없음)
        assertEquals("2번피클", WorkBoardLogic.subLineFor(SubLineMode.OWNER_ONLY, row.ownerLine, row.subLine))
        // 세부 내용 → 기존 `담당자 · 상태 · 요약 첫 줄`
        assertEquals(row.subLine, WorkBoardLogic.subLineFor(SubLineMode.DETAIL, row.ownerLine, row.subLine))
        // 숨김 → 빈 문자열
        assertEquals("", WorkBoardLogic.subLineFor(SubLineMode.NONE, row.ownerLine, row.subLine))

        // 담당자가 비어 있으면 `미지정`
        assertEquals("미지정", WorkBoardLogic.ownerOnlyLine(task(owner = "")))

        // 어느 탭이든 ownerLine 은 담당자 한 명(없으면 미지정)이다 — 요약·태그가 섞이지 않는다.
        WidgetTab.ALL.forEach { tab ->
            WorkBoardLogic.rowsForTab(tasks(), tab, 6).forEach { r ->
                assertEquals(r.task.owner.ifBlank { "미지정" }, r.ownerLine)
                assertFalse(r.ownerLine.contains(" · "))
            }
        }
    }

    @Test
    fun highlightShowsActiveByPriorityThenTwoRecentLogs() {
        val rows = WorkBoardLogic.highlight(tasks(), 6)
        assertEquals(6, rows.size)
        // 진행 중 4개: priority 100, 90(최신 08:29: 1번), 90(08:27: 2번), 80
        assertEquals(listOf(26L, 1L, 2L, 3L), rows.take(4).map { it.task.id })
        assertTrue(rows.take(4).all { it.active })
        // 로그 2개: 최신 갱신순(31: 08:30 → 28: 08:12)
        assertEquals(listOf(31L, 28L), rows.drop(4).map { it.task.id })
        assertTrue(rows.drop(4).all { !it.active })
        assertEquals(listOf("변경", "변경"), rows.drop(4).map { it.chip })
        // 중복 없음
        assertEquals(rows.size, rows.map { it.task.id }.toSet().size)
    }

    @Test
    fun highlightRespectsRowCountAndEmptyStates() {
        assertEquals(4, WorkBoardLogic.highlight(tasks(), 4).size)
        // 4줄이면 진행 중 2 + 로그 2
        assertEquals(listOf(26L, 1L, 31L, 28L), WorkBoardLogic.highlight(tasks(), 4).map { it.task.id })
        assertTrue(WorkBoardLogic.highlight(tasks(), 0).isEmpty())

        // 로그가 없으면 진행 중만 priority 순으로
        val activeOnly = listOf(
            task(id = 1, priority = 10, updatedAt = "2026-12-28T01:00:00+00:00"),
            task(id = 2, priority = 90, updatedAt = "2026-12-28T02:00:00+00:00"),
            task(id = 3, priority = 90, updatedAt = "2026-12-28T03:00:00+00:00"),
        )
        assertEquals(listOf(3L, 2L, 1L), WorkBoardLogic.highlight(activeOnly, 3).map { it.task.id })
        assertTrue(WorkBoardLogic.highlight(emptyList(), 6).isEmpty())

        // 진행 중이 없으면 로그가 남는 자리를 채운다
        val logsOnly = listOf(
            task(id = 7, title = "[문제] 지연", status = "done", updatedAt = "2026-12-28T01:00:00+00:00"),
            task(id = 8, title = "[특이점] 확인", status = "done", updatedAt = "2026-12-28T05:00:00+00:00"),
        )
        assertEquals(listOf(8L, 7L), WorkBoardLogic.highlight(logsOnly, 4).map { it.task.id })
    }

    @Test
    fun routineSummaryIsCompactOneLine() {
        val summary = WorkBoardLogic.routineSummary(tasks())
        assertTrue(summary, summary.startsWith("루틴 4건 · 아침 브리핑 · 단톡방 감시 · 조회수 갱신 · 콘텐츠 발행"))
        assertEquals("루틴 0건", WorkBoardLogic.routineSummary(emptyList()))
        assertEquals("아침 브리핑", WorkBoardLogic.routineShort("아침 브리핑 (12/28 발송 완료 · 매일 06:50)"))
        assertEquals("조회수 갱신", WorkBoardLogic.routineShort("아침 루틴 단독 운영 (07:30 조회수 · 07:40 GitHub 스캔)"))
        assertEquals("단톡방 감시", WorkBoardLogic.routineShort("피클 단톡방 1분 롱폴링 즉시응답 감시"))
        assertTrue(WorkBoardLogic.routineShort("매우 길고 긴 새로운 정기 업무 제목").endsWith("…"))
    }

    @Test
    fun rowCountFollowsWidgetHeightWithMergedTabStrip() {
        // v1.1.1 — KPI 스트립 + 탭 바가 한 줄 탭·숫자 카드로 합쳐져 같은 높이에서 줄이 하나 더 들어온다.
        // 보통(1.0x) 기준
        assertEquals(6, WorkBoardLogic.maxRowsForHeight(380f)) // 4×5
        assertEquals(5, WorkBoardLogic.maxRowsForHeight(360f))
        assertEquals(5, WorkBoardLogic.maxRowsForHeight(340f))
        assertEquals(4, WorkBoardLogic.maxRowsForHeight(310f)) // 4×4
        assertEquals(3, WorkBoardLogic.maxRowsForHeight(250f)) // 최소 크기
        assertEquals(3, WorkBoardLogic.maxRowsForHeight(180f))
        assertEquals(6, WorkBoardLogic.maxRowsForHeight(600f))

        // 기본 글자 크기 크게(1.25x) — 4×5(≈380dp) 5줄(이전 4줄), 4×4(≈310dp) 3줄, 460dp 6줄
        assertEquals(5, WorkBoardLogic.maxRowsForHeight(380f, FontScale.LARGE))
        assertEquals(4, WorkBoardLogic.maxRowsForHeight(340f, FontScale.LARGE))
        assertEquals(3, WorkBoardLogic.maxRowsForHeight(310f, FontScale.LARGE))
        assertEquals(6, WorkBoardLogic.maxRowsForHeight(460f, FontScale.LARGE))
        // 아주 크게 — 4×5(≈380dp) 4줄(이전 3줄) · 특대 — 3줄
        assertEquals(4, WorkBoardLogic.maxRowsForHeight(380f, FontScale.XLARGE))
        assertEquals(3, WorkBoardLogic.maxRowsForHeight(380f, FontScale.HUGE))

        // 탭·숫자 카드를 숨기면 그 높이만큼 줄이 더 들어온다 (크게 · 380dp: 5 → 6).
        assertEquals(5, WorkBoardLogic.maxRowsForHeight(380f, FontScale.LARGE, tabStripVisible = true))
        assertEquals(6, WorkBoardLogic.maxRowsForHeight(380f, FontScale.LARGE, tabStripVisible = false))
    }

    @Test
    fun timeLabelAndEpochParseSupabaseTimestamps() {
        val ms = WorkBoardLogic.epochMillis("2026-12-28T08:22:00+00:00")
        assertEquals(Instant.parse("2026-12-28T08:22:00Z").toEpochMilli(), ms)
        assertEquals("17:22", WorkBoardLogic.timeLabel(ms, ZoneId.of("Asia/Seoul")))
        assertEquals("-", WorkBoardLogic.timeLabel(0L, ZoneId.of("Asia/Seoul")))
        assertEquals(0L, WorkBoardLogic.epochMillis(""))
        assertNotNull(WorkBoardLogic.epochMillis("2026-12-28T08:22:00Z"))
        assertFalse(WorkBoardLogic.epochMillis("2026-12-28T08:22:00Z") == 0L)
    }

    @Test
    fun chipColorsAreHighContrastPerTag() {
        assertEquals(0xFF4FC3F7.toInt(), WorkBoardLogic.chipColor("진행"))
        assertEquals(0xFFFF6B6B.toInt(), WorkBoardLogic.chipColor("문제"))
        assertEquals(0xFF4ADE80.toInt(), WorkBoardLogic.chipColor("개선"))
        assertEquals(0xFFFFB74D.toInt(), WorkBoardLogic.chipColor("변경"))
        assertEquals(0xFFC084FC.toInt(), WorkBoardLogic.chipColor("특이점"))
    }
}
