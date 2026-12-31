package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v1.2.20 잠금화면 배경 장면 — 카드 4종 · 모드 전환 · 토글 · 여백 · 진하기 · 글자 줄임.
 */
class LockscreenSceneTest {

    private val today = "2026-12-31" // 목요일 · 2026년 마지막 날
    private val w = 1080
    private val h = 2400
    private val u = w / 360f

    private fun ev(
        id: String,
        date: String,
        time: String = "",
        endDate: String = "",
        title: String = "일정",
        kind: EventKind = EventKind.WORK,
        important: Boolean = false,
    ) = Event(
        id = id, date = date, time = time, endDate = endDate, title = title, kind = kind,
        important = important, createdAt = "2026-12-01T00:00:00.000Z",
    )

    private val events = listOf(
        ev("trip", "2026-12-27", endDate = "2027-01-02", title = "미국 여행", kind = EventKind.ANNIVERSARY),
        ev("a1", "2026-12-29", title = "겨울 콘텐츠 최종 점검"),
        ev("a2", "2026-12-30", time = "14:00", title = "클라이언트 미팅"),
        ev("a3", "2026-12-31", title = "가족 저녁"),
        ev("a4", "2026-12-31", time = "10:00", title = "연말 정산", kind = EventKind.PERSONAL),
        ev("a5", "2026-12-31", time = "15:00", title = "병원 예약"),
        ev("a6", "2026-12-31", time = "18:30", title = "송년회"),
        ev("a7", "2027-01-01", time = "09:30", title = "신년 계획"),
        ev("a8", "2027-01-02", time = "10:30", title = "겨울 숲 산책", kind = EventKind.PERSONAL),
    )

    private val todos = listOf(
        LockscreenTodo("t1", "내년 사업 계획안 마무리하기", pinned = true, dueDate = "2027-01-01"),
        LockscreenTodo("t2", "12월 로드맵 초안 작성하기", pinned = true, dueDate = "2027-01-10"),
        LockscreenTodo("t3", "올해 포트폴리오 정리하기", pinned = true, dueDate = "2027-01-20"),
        LockscreenTodo("t4", "주가", pinned = true, dueDate = "2027-02-01"),
        LockscreenTodo("t5", "장보기", dueDate = "2026-12-31"),
        LockscreenTodo("t6", "책 읽기"),
    )

    private fun input(
        settings: LockscreenSettings = LockscreenSettings.DEFAULT,
        todays: String = today,
    ) = LockscreenInput(
        todayKey = todays,
        events = events,
        categories = Categories.forDocument(null),
        todos = todos,
        settings = settings,
        width = w,
        height = h,
    )

    private fun LScene.texts(): List<LText> = ops.filterIsInstance<LText>()
    private fun LScene.rects(): List<LRoundRect> = ops.filterIsInstance<LRoundRect>()
    private fun LScene.circles(): List<LCircle> = ops.filterIsInstance<LCircle>()

    @Test
    fun `기본 설정이면 카드 네 장이 모두 들어간다`() {
        val scene = LockscreenScene.build(input())
        assertTrue(scene.ops.isNotEmpty())
        assertTrue(scene.background is LBackground.DarkGradient)
        val texts = scene.texts().map { it.text }
        // 카드 1 — 미국 여행 D+4 (12-27 시작, 오늘 12-31)
        assertTrue(texts.contains("미국 여행"))
        assertTrue(texts.contains("D+4"))
        assertTrue(texts.contains("12. 27. ~ 1. 2."))
        // 카드 2 — 연도 진행률 바 (마지막 날 100%)
        assertTrue(texts.contains("2026"))
        assertTrue(texts.contains("100%"))
        assertTrue(texts.contains("오늘 12. 31. · 마지막 날"))
        assertFalse(texts.contains("12월")) // 점 달력이 아니다
        // 카드 3 — 요일 7칸과 이번 주 일정
        for (d in listOf("일", "월", "화", "수", "목", "금", "토")) assertTrue(d, texts.contains(d))
        assertTrue(texts.contains("가족 저녁"))
        assertTrue(texts.contains("10:00"))
        assertTrue(texts.contains("신년 계획"))
        // 카드 4 — 할 일 2×2
        assertTrue(texts.contains("중요 + 급함"))
        assertTrue(texts.contains("중요"))
        assertTrue(texts.contains("급함"))
        assertTrue(texts.contains("둘 다 아님"))
    }

    @Test
    fun `점 달력 모드는 세 달 라벨과 점을 그리고 연도 퍼센트 글자는 없다`() {
        val scene = LockscreenScene.build(input(LockscreenSettings.DEFAULT.copy(mode = LockscreenMode.DOT_MONTHS)))
        val texts = scene.texts().map { it.text }
        assertTrue(texts.contains("11월"))
        assertTrue(texts.contains("12월"))
        assertTrue(texts.contains("1월"))
        assertFalse(texts.contains("100%"))
        assertTrue(texts.contains("오늘 12. 31. · 마지막 날"))
        // 3달 점: 11월 30 + 12월 31 + 1월 31 = 92개 — 오늘(12-31)은 빈 테두리 원, 나머지는 채운 점
        val dots = scene.ops.filterIsInstance<LCircle>()
            .filter { abs(it.r - 2.15f * u) < 0.01f || abs(it.r - 3.1f * u) < 0.01f }
        assertEquals(92, dots.size)
        assertEquals(1, dots.count { it.fill == null && it.stroke != null })
        assertEquals(91, dots.count { it.fill != null })
        assertEquals(60, dots.count { it.fill == 0xEBFFFFFF.toInt() }) // 11월 30 + 12월 1~30일
    }

    @Test
    fun `오늘은 이번 주 그리드에서 흰 원 안에 들어간다`() {
        val scene = LockscreenScene.build(input())
        val todayCircle = scene.circles().firstOrNull { it.fill == 0xFFFFFFFF.toInt() && abs(it.r - 10.5f * u) < 0.01f }
        assertNotNull(todayCircle)
        val cardX = 16f * u
        val cardW = w - 2 * cardX
        val colW = (cardW - 2 * 7f * u) / 7f
        // 2026-12-31 은 목요일 → 다섯 번째 칸(index 4)
        val expectedCx = cardX + 7f * u + colW * 4 + colW / 2f
        assertEquals(expectedCx, todayCircle!!.cx, 0.5f)
        // 숫자 31 은 어두운 글색(원 안)
        assertTrue(scene.texts().any { it.text == "31" && it.color == 0xFF14151A.toInt() && it.align == LAlign.CENTER })
    }

    @Test
    fun `카드를 끄면 그 카드의 글자가 사라진다`() {
        val noTodos = LockscreenScene.build(input(LockscreenSettings.DEFAULT.copy(showTodos = false)))
        assertFalse(noTodos.texts().any { it.text == "중요 + 급함" })
        assertTrue(noTodos.texts().any { it.text == "미국 여행" })

        val noDday = LockscreenScene.build(input(LockscreenSettings.DEFAULT.copy(showDday = false)))
        assertFalse(noDday.texts().any { it.text == "D+4" })

        val noWeek = LockscreenScene.build(input(LockscreenSettings.DEFAULT.copy(showWeek = false)))
        assertFalse(noWeek.texts().any { it.text == "가족 저녁" })

        val noProgress = LockscreenScene.build(input(LockscreenSettings.DEFAULT.copy(showProgress = false)))
        assertFalse(noProgress.texts().any { it.text == "100%" })

        val none = LockscreenScene.build(
            input(LockscreenSettings.DEFAULT.copy(showDday = false, showProgress = false, showWeek = false, showTodos = false)),
        )
        assertTrue(none.ops.isEmpty())
    }

    @Test
    fun `D-Day 도 할 일도 없으면 그 카드는 빠진다`() {
        val scene = LockscreenScene.build(
            LockscreenInput(
                todayKey = today, events = emptyList(), categories = emptyList(), todos = emptyList(),
                settings = LockscreenSettings.DEFAULT, width = w, height = h,
            ),
        )
        val texts = scene.texts().map { it.text }
        assertFalse(texts.any { it.startsWith("D-") || it == "D-Day" })
        assertTrue(texts.contains("이번 주 일정이 없어요"))
        assertTrue(texts.contains("중요 + 급함")) // 빈 2×2 칸(개수 0)
    }

    @Test
    fun `카드 진하기는 카드 바탕 알파로 반영된다`() {
        val light = LockscreenScene.build(input(LockscreenSettings.DEFAULT.copy(cardOpacityPct = 50)))
        val dark = LockscreenScene.build(input(LockscreenSettings.DEFAULT.copy(cardOpacityPct = 100)))
        val cardW = w - 32f * u
        val ddayH = LockscreenScene.DDAY_H_U * u
        val a = light.rects().first { abs(it.w - cardW) < 0.5f && abs(it.h - ddayH) < 0.5f }
        val b = dark.rects().first { abs(it.w - cardW) < 0.5f && abs(it.h - ddayH) < 0.5f }
        assertEquals(50 * 255 / 100, a.color ushr 24)
        assertEquals(255, b.color ushr 24)
        assertEquals(a.color and 0xFFFFFF, b.color and 0xFFFFFF)
    }

    @Test
    fun `위쪽 시계 여백은 첫 카드 높이를 바꾼다`() {
        val top20 = LockscreenScene.build(input(LockscreenSettings.DEFAULT.copy(topMarginPct = 20)))
        val top40 = LockscreenScene.build(input(LockscreenSettings.DEFAULT.copy(topMarginPct = 40)))
        val cardW = w - 32f * u
        val y20 = top20.rects().first { abs(it.w - cardW) < 0.5f }.y
        val y40 = top40.rects().first { abs(it.w - cardW) < 0.5f }.y
        assertEquals(h * 0.20f, y20, 0.5f)
        assertEquals(h * 0.40f, y40, 0.5f)
    }

    @Test
    fun `카드는 화면 안, 아래 안전 여백 위에 들어간다`() {
        for (mode in LockscreenMode.entries) {
            val scene = LockscreenScene.build(input(LockscreenSettings.DEFAULT.copy(mode = mode)))
            var bottom = 0f
            for (op in scene.ops) {
                when (op) {
                    is LRoundRect -> {
                        assertTrue("x=${op.x}", op.x >= 0f && op.x + op.w <= w + 0.5f)
                        bottom = maxOf(bottom, op.y + op.h)
                    }
                    is LText -> {
                        assertTrue("text=${op.text} x=${op.x}", op.x >= 0f && op.x <= w)
                        assertTrue("text=${op.text} baseline=${op.baseline}", op.baseline <= h)
                    }
                    is LCircle -> assertTrue(op.cx >= 0f && op.cx <= w && op.cy >= 0f && op.cy <= h)
                    else -> {}
                }
            }
            assertTrue("bottom=$bottom", bottom <= h * LockscreenScene.BOTTOM_SAFE + 0.5f)
        }
    }

    @Test
    fun `글자가 길면 줄이고 말줄임표를 붙인다`() {
        val long = "아주아주아주아주아주아주 긴 일정 제목입니다"
        val fitted = LTextFit.fit(long, 30f, 240f, bold = true)
        assertTrue(fitted.endsWith("…"))
        assertTrue(LTextFit.estimate(fitted, 30f, bold = true) <= 240f)
        assertEquals("짧은 제목", LTextFit.fit("짧은 제목", 30f, 400f))
        assertEquals("", LTextFit.fit("아무거나", 30f, 0f))
        assertEquals("…", LTextFit.fit("가나다", 100f, 10f))
    }

    @Test
    fun `연도 퍼센트 막대는 퍼센트만큼 채운다`() {
        val scene = LockscreenScene.build(input(todays = "2026-07-02")) // 183/365 = 50%
        val cardW = w - 32f * u
        val trackW = cardW - 32f * u
        val trackH = 5f * u
        val bars = scene.rects().filter { abs(it.h - trackH) < 0.01f && abs(it.w - trackW) < 0.5f }
        val fills = scene.rects().filter { abs(it.h - trackH) < 0.01f && it.w < trackW }
        assertEquals(1, bars.size)
        assertEquals(1, fills.size)
        assertEquals(trackW * 50f / 100f, fills[0].w, 1f)
        assertTrue(scene.texts().any { it.text == "50%" })
    }

    @Test
    fun `작은 화면에서도 비례해 그린다`() {
        val small = LockscreenScene.build(
            LockscreenInput(today, events, Categories.forDocument(null), todos, LockscreenSettings.DEFAULT, 360, 800),
        )
        assertEquals(360, small.width)
        assertEquals(800, small.height)
        val cardW = 360f - 32f
        assertTrue(small.rects().any { abs(it.w - cardW) < 0.01f })
        // 360x800 에서도 카드 아래 끝이 화면 안
        val bottom = small.rects().maxOf { it.y + it.h }
        assertTrue(bottom <= 800f * LockscreenScene.BOTTOM_SAFE + 0.5f)
    }
}
