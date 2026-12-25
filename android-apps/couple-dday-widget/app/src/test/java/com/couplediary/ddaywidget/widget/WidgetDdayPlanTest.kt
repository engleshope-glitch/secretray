package com.couplediary.ddaywidget.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * D-day 위젯의 계산 — 웹앱 `ddayInfo`·`planDday`·`sortDdays` 와 같은 숫자·순서가 나와야 한다.
 * 날짜는 모두 고정값(`2026-12-07`)을 써서 기기가 언제 시험해도 같은 결과가 나오게 했다.
 */
class WidgetDdayPlanTest {

    private val today = "2026-12-07"

    private fun dday(
        id: String,
        date: String,
        mode: String = "until",
        repeat: String = "none",
        label: String = "디데이",
        emoji: String = "💗",
        pinned: Boolean = false,
    ) = WidgetDday(id = id, date = date, mode = mode, repeat = repeat, label = label, emoji = emoji, pinned = pinned)

    private fun snapshot(ddays: List<WidgetDday>) = WidgetSnapshot(
        cats = WidgetSnapshot.DEFAULT_CATS,
        events = emptyList(),
        ddays = ddays,
        hearts = emptyMap(),
        updatedAt = "",
        savedAt = "",
    )

    /* ------------------------------------------------------------ 날짜 계산 */

    @Test
    fun `남은 날은 D-N, 오늘은 D-DAY, 지난 날은 D+N 이다`() {
        assertEquals("D-23", WidgetDdayPlan.info("2026-12-30", "until", "none", today)!!.label)
        assertEquals("D-DAY", WidgetDdayPlan.info("2026-12-07", "until", "none", today)!!.label)
        assertEquals("D+6", WidgetDdayPlan.info("2026-12-01", "until", "none", today)!!.label)
        assertEquals(23L, WidgetDdayPlan.info("2026-12-30", "until", "none", today)!!.days)
        assertEquals(-6L, WidgetDdayPlan.info("2026-12-01", "until", "none", today)!!.days)
    }

    @Test
    fun `분위기는 오늘 곧 먼 날 지난 날로 나뉜다`() {
        assertEquals(DdayTone.TODAY, WidgetDdayPlan.info("2026-12-07", "until", "none", today)!!.tone)
        assertEquals(DdayTone.SOON, WidgetDdayPlan.info("2026-12-10", "until", "none", today)!!.tone)
        assertEquals(DdayTone.FAR, WidgetDdayPlan.info("2026-12-30", "until", "none", today)!!.tone)
        assertEquals(DdayTone.PAST, WidgetDdayPlan.info("2026-12-01", "until", "none", today)!!.tone)
    }

    @Test
    fun `since 는 시작일을 1일째로 세어 D+ 로 센다`() {
        // v1.1.18 — 시작일이 1일째다. 2020-03-14 ~ 2026-12-07 은 2459일 지났으므로 2460일째.
        val info = WidgetDdayPlan.info("2020-03-14", "since", "none", today)!!
        assertEquals("D+2460", info.label)
        // 웹앱과 같이 지난 날은 음수(정렬에서 뒤로).
        assertEquals(-2459L, info.days)
        assertEquals(DdayTone.PAST, info.tone)
        // 시작일 당일 = D+1, 100일 = 시작일 + 99일.
        assertEquals("D+1", WidgetDdayPlan.info("2026-12-07", "since", "none", today)!!.label)
        assertEquals("D+100", WidgetDdayPlan.info("2026-08-30", "since", "none", today)!!.label)
        assertEquals(DdayTone.TODAY, WidgetDdayPlan.info("2026-12-07", "since", "none", today)!!.tone)
    }

    @Test
    fun `since 인데 기준일이 미래면 D- 로 센다`() {
        val info = WidgetDdayPlan.info("2027-01-01", "since", "none", today)!!
        assertEquals("D-25", info.label)
        assertEquals(25L, info.days)
        assertEquals(DdayTone.FAR, info.tone)
    }

    @Test
    fun `매년 반복은 오늘 이후 처음 돌아오는 그날로 센다`() {
        val info = WidgetDdayPlan.info("2020-03-14", "until", "yearly", today)!!
        assertEquals("2027-03-14", info.target)
        assertEquals("D-97", info.label)
        // 윤년 2월 29일은 그해 마지막 날로 맞춘다.
        val leap = WidgetDdayPlan.info("2020-02-29", "until", "yearly", today)!!
        assertEquals("2027-02-28", leap.target)
        assertEquals("D-83", leap.label)
        // 생일이 이미 지났으면 내년으로 넘어간다.
        val passed = WidgetDdayPlan.info("1990-12-01", "until", "yearly", today)!!
        assertEquals("2027-12-01", passed.target)
        assertEquals("D-359", passed.label)
    }

    @Test
    fun `매년 반복인 since 는 그날 자체를 센다`() {
        val info = WidgetDdayPlan.info("2020-03-14", "since", "yearly", today)!!
        assertEquals("2020-03-14", info.target)
        assertEquals("D+2460", info.label)
    }

    @Test
    fun `잘못된 날짜는 계산하지 않는다`() {
        assertNull(WidgetDdayPlan.info("2026-02-30", "until", "none", today))
        assertNull(WidgetDdayPlan.info("12/30", "until", "none", today))
        assertNull(WidgetDdayPlan.info("", "until", "none", today))
    }

    /* ------------------------------------------------------------ 목록 만들기 */

    @Test
    fun `핀 고정이 먼저 오고 그다음 가까운 날 지난 날 순서다`() {
        val plan = WidgetDdayPlan.items(
            snapshot(
                listOf(
                    dday("past", "2026-12-01"),
                    dday("far", "2027-06-01"),
                    dday("near", "2026-12-10"),
                    dday("pinned", "2027-01-20", pinned = true),
                ),
            ),
            today = today,
            pick = "",
            max = 3,
        )
        assertEquals(listOf("pinned", "near", "far"), plan.items.map { it.id })
        assertEquals(4, plan.total)
        assertFalse(plan.empty)
    }

    @Test
    fun `핀 고정이 여러 개면 그중 가까운 날이 앞선다`() {
        val plan = WidgetDdayPlan.items(
            snapshot(
                listOf(
                    dday("pin-far", "2027-05-01", pinned = true),
                    dday("pin-near", "2026-12-20", pinned = true),
                    dday("plain", "2026-12-08"),
                ),
            ),
            today = today,
            pick = "",
            max = 3,
        )
        assertEquals(listOf("pin-near", "pin-far", "plain"), plan.items.map { it.id })
    }

    @Test
    fun `기본 크기는 한 개만 크게 보여 준다`() {
        val plan = WidgetDdayPlan.items(
            snapshot(listOf(dday("a", "2026-12-10", pinned = true), dday("b", "2027-01-01"))),
            today = today,
            pick = "",
            max = 1,
        )
        assertEquals(listOf("a"), plan.items.map { it.id })
        assertEquals(2, plan.total)
    }

    @Test
    fun `특정 D-day 를 고르면 그것만 보여 준다`() {
        val plan = WidgetDdayPlan.items(
            snapshot(
                listOf(
                    dday("a", "2026-12-10", pinned = true),
                    dday("b", "2027-01-01"),
                    dday("c", "2027-03-01"),
                ),
            ),
            today = today,
            pick = "c",
            max = 3,
        )
        // 핀 고정보다 고른 것이 우선이다.
        assertEquals(listOf("c"), plan.items.map { it.id })
    }

    @Test
    fun `고른 D-day 가 사라졌으면 자동으로 돌아간다`() {
        val plan = WidgetDdayPlan.items(
            snapshot(listOf(dday("a", "2026-12-10"), dday("b", "2027-01-01"))),
            today = today,
            pick = "지워진-id",
            max = 3,
        )
        assertEquals(listOf("a", "b"), plan.items.map { it.id })
    }

    @Test
    fun `D-day 가 없으면 빈 상태, 사본이 없으면 앱을 열라는 상태다`() {
        val empty = WidgetDdayPlan.items(snapshot(emptyList()), today, "", 3)
        assertTrue(empty.hasData)
        assertTrue(empty.empty)
        assertTrue(empty.items.isEmpty())

        val missing = WidgetDdayPlan.items(null, today, "", 3)
        assertFalse(missing.hasData)
        assertFalse(missing.empty)
        assertTrue(missing.items.isEmpty())
    }

    @Test
    fun `날짜가 망가진 D-day 는 목록에서 빠진다`() {
        val plan = WidgetDdayPlan.items(
            snapshot(listOf(dday("bad", "2026-02-30"), dday("ok", "2026-12-10"))),
            today = today,
            pick = "",
            max = 3,
        )
        assertEquals(listOf("ok"), plan.items.map { it.id })
        assertEquals(1, plan.total)
    }

    /* ------------------------------------------------------------ 표기 */

    @Test
    fun `이름과 이모지가 비면 기본값을 쓴다`() {
        val item = WidgetDdayPlan.item(dday("a", date = "2026-12-10", label = "", emoji = ""), today)!!
        assertEquals("디데이", item.label)
        assertEquals("💗", item.emoji)
    }

    @Test
    fun `날짜는 점으로 찍고 매년이면 표를 붙인다`() {
        val once = WidgetDdayPlan.item(dday("a", "2026-12-30", label = "겨울 여행"), today)!!
        assertEquals("2026.12.30", once.dateText)
        assertEquals("", once.note)
        assertFalse(once.yearly)

        val yearly = WidgetDdayPlan.item(dday("b", "2020-03-14", repeat = "yearly", label = "사귄 날"), today)!!
        assertEquals("2027.03.14", yearly.dateText)
        assertEquals("매년", yearly.note)
        assertTrue(yearly.yearly)

        // since + yearly 는 그날 자체를 보여 준다.
        val since = WidgetDdayPlan.item(dday("c", "2020-03-14", mode = "since", repeat = "yearly"), today)!!
        assertEquals("2020.03.14", since.dateText)
        assertEquals("", since.note)
    }

    @Test
    fun `위젯 크기에 따라 1 2 3 개를 고른다`() {
        assertEquals(1, WidgetDdayPlan.maxItems(250f, 120f))
        assertEquals(1, WidgetDdayPlan.maxItems(250f, 167f))
        assertEquals(2, WidgetDdayPlan.maxItems(250f, 170f))
        assertEquals(3, WidgetDdayPlan.maxItems(250f, 200f))
        // 아주 좁으면 크게 하나만.
        assertEquals(1, WidgetDdayPlan.maxItems(130f, 260f))
    }

    @Test
    fun `글자를 크게 고르면 목록은 더 큰 위젯에서만 붙는다`() {
        // 보통 글자에서 210dp 는 3개.
        assertEquals(3, WidgetDdayPlan.maxItems(250f, 210f, 1f))
        // 아주 크게(1.3×)에서는 같은 높이에 2개(목록 한 줄)만.
        assertEquals(2, WidgetDdayPlan.maxItems(250f, 210f, 1.3f))
        assertEquals(3, WidgetDdayPlan.maxItems(250f, 230f, 1.3f))
        // 170dp 는 보통에서 2개, 아주 크게에서는 크게 하나만.
        assertEquals(2, WidgetDdayPlan.maxItems(250f, 170f, 1f))
        assertEquals(1, WidgetDdayPlan.maxItems(250f, 170f, 1.3f))
    }

    @Test
    fun `점 날짜 표기는 10자리만 바꾼다`() {
        assertEquals("2026.12.29", WidgetDdayPlan.dotDate("2026-12-29"))
        assertEquals("2026-12", WidgetDdayPlan.dotDate("2026-12"))
        assertEquals("", WidgetDdayPlan.dotDate(""))
    }

    /* ------------------------------------------------------------ 1×1 초소형 */

    @Test
    fun `1x1 크기는 초소형 배치다`() {
        // 1×1 칸(≈56dp) — 런처마다 50~70dp 로 알려 온다.
        assertEquals(DdayLayout.TINY, WidgetDdayPlan.layout(56f, 56f))
        assertEquals(DdayLayout.TINY, WidgetDdayPlan.layout(64f, 64f))
        assertEquals(DdayLayout.TINY, WidgetDdayPlan.layout(70f, 62f))
        // 한쪽만 아주 좁거나 낮아도 초소형(여백·머리를 숨긴다).
        assertEquals(DdayLayout.TINY, WidgetDdayPlan.layout(110f, 60f))
        assertEquals(DdayLayout.TINY, WidgetDdayPlan.layout(250f, 80f))
        assertTrue(WidgetDdayPlan.isTiny(56f, 56f))
        assertFalse(WidgetDdayPlan.isTiny(250f, 120f))
    }

    @Test
    fun `기본과 큰 위젯은 초소형이 아니다`() {
        assertEquals(DdayLayout.SMALL, WidgetDdayPlan.layout(250f, 120f))
        assertEquals(DdayLayout.SMALL, WidgetDdayPlan.layout(160f, 130f))
        assertEquals(DdayLayout.NORMAL, WidgetDdayPlan.layout(250f, 172f))
        assertEquals(DdayLayout.NORMAL, WidgetDdayPlan.layout(250f, 210f))
        // 초소형 경계(120×100) 바로 위는 기본 배치.
        assertEquals(DdayLayout.SMALL, WidgetDdayPlan.layout(120f, 100f))
    }

    @Test
    fun `1x1 에서도 고른 D-day 하나만 남는다`() {
        val snap = snapshot(
            listOf(
                dday("a", "2026-12-10", label = "겨울 여행"),
                dday("b", "2026-12-30", label = "사귄 날", pinned = true),
            ),
        )
        // 자동이면 핀 고정 하나.
        val auto = WidgetDdayPlan.items(snap, today, pick = "", max = 1)
        assertEquals(1, auto.items.size)
        assertEquals("b", auto.items[0].id)
        assertEquals(2, auto.total)
        // 설정에서 고른 D-day 가 있으면 그것 하나.
        val picked = WidgetDdayPlan.items(snap, today, pick = "a", max = 1)
        assertEquals(listOf("a"), picked.items.map { it.id })
        assertEquals("D-3", picked.items[0].count)
        // 초소형은 목록을 붙이지 않는다.
        assertEquals(1, WidgetDdayPlan.maxItems(56f, 56f))
        assertEquals(1, WidgetDdayPlan.maxItems(56f, 56f, 1.3f))
    }

    @Test
    fun `초소형에서도 제목이 짧으면 이모지를 함께 보여 준다`() {
        // v1.1.6 까지는 폭 90dp 미만이면 이모지를 무조건 숨겨 `🩷 사귄 날` 의 하트가 사라졌다.
        // 좁은 1×1(≈47~56dp)은 이모지를 **제목 글자 안**에 넣어 하트를 늘 보여 준다.
        val fit = WidgetDdayPlan.tinyFit("사귄 날", 56f, 1f)
        assertTrue("56dp: $fit", fit.showEmoji)
        assertTrue("56dp 는 제목 글자 안에 이모지", fit.inlineEmoji)
        assertTrue("제목이 7sp 이상: ${fit.titleSp}", fit.titleSp >= WidgetDdayPlan.TINY_MIN_TITLE_SP)
        // 실기기 1×1(≈47dp)에서도 하트가 남는다.
        val device = WidgetDdayPlan.tinyFit("사귄 날", 47f, 1f)
        assertTrue("47dp: $device", device.showEmoji && device.inlineEmoji)
        // 아주 좁은 칸(30dp)도 하트는 남기고 제목을 말줄임에 맡긴다(최소 7sp 아래로는 안 줄인다).
        val narrow = WidgetDdayPlan.tinyFit("사귄 날", 30f, 1f)
        assertTrue(narrow.showEmoji && narrow.inlineEmoji)
        assertEquals(WidgetDdayPlan.TINY_MIN_TITLE_SP, narrow.titleSp, 0.01f)
        // 넓은 초소형(≥90dp)은 이모지를 따로 크게 두고 나란히 — 종전과 같다.
        val wide = WidgetDdayPlan.tinyFit("사귄 날", 110f, 1f)
        assertTrue(wide.showEmoji)
        assertFalse("넓은 칸은 별도 이모지 뷰", wide.inlineEmoji)
        assertTrue("이모지 크기: ${wide.emojiSp}", wide.emojiSp >= 8f)
        // 글자를 '크게' 골라도 이모지 크기는 1.15× 까지만.
        assertTrue(WidgetDdayPlan.tinyFit("사귄 날", 110f, 1.3f).emojiSp <= 11f * 1.15f + 0.01f)
    }

    @Test
    fun `초소형 제목은 폭에 맞춰 줄이고 말줄임을 붙인다`() {
        // 1×1(≈56dp) — 다섯 자까지.
        assertEquals("겨울 여행", WidgetDdayPlan.tinyLabel("겨울 여행", 56f))
        assertEquals("우리의첫만…", WidgetDdayPlan.tinyLabel("우리의첫만남기념일", 56f))
        // 조금 넓으면 6자.
        assertEquals("우리의첫만남…", WidgetDdayPlan.tinyLabel("우리의첫만남기념일", 80f))
        // 넓은 초소형은 8자.
        assertEquals("우리의첫만남기념…", WidgetDdayPlan.tinyLabel("우리의첫만남기념일", 110f))
        // 짧은 제목·빈 제목은 그대로.
        assertEquals("여행", WidgetDdayPlan.tinyLabel("여행", 56f))
        assertEquals("", WidgetDdayPlan.tinyLabel("   ", 56f))
        assertEquals("디데이", WidgetDdayPlan.tinyLabel("  디데이  ", 56f))
        // 8자 이하는 그대로 — 글자를 없애지 않는다.
        assertEquals("우리의첫만남기", WidgetDdayPlan.tinyLabel("우리의첫만남기", 120f))
    }

    /* ------------------------------------------- 위젯 놓을 때 선택 창 (v1.1.19) */

    @Test
    fun `D-day 가 없으면 묻지 않고 바로 놓는다`() {
        assertEquals(DdayPickPrompt.NONE, WidgetDdayPlan.pickPlan(null, today).prompt)
        assertEquals(DdayPickPrompt.NONE, WidgetDdayPlan.pickPlan(snapshot(emptyList()), today).prompt)
        // 날짜가 잘못된 D-day 뿐이어도 고를 것이 없다.
        val broken = snapshot(listOf(dday("x", "날짜아님")))
        assertEquals(DdayPickPrompt.NONE, WidgetDdayPlan.pickPlan(broken, today).prompt)
        assertTrue(WidgetDdayPlan.pickPlan(broken, today).choices.isEmpty())
    }

    @Test
    fun `D-day 가 하나면 화면 없이 그 D-day 로 바로 보여 준다`() {
        val only = snapshot(listOf(dday("only", "2026-12-30", label = "여행")))
        val plan = WidgetDdayPlan.pickPlan(only, today)
        assertEquals(DdayPickPrompt.SINGLE, plan.prompt)
        assertEquals("only", plan.singleId)
        assertEquals(listOf("only"), plan.choices.map { it.id })
    }

    @Test
    fun `D-day 가 여러 개면 고를 수 있는 목록을 정렬해 보여 준다`() {
        val snap = snapshot(
            listOf(
                dday("b", "2026-12-30", label = "사귄 날", pinned = true),
                dday("a", "2026-12-10", label = "겨울 여행"),
                dday("c", "2026-12-07", label = "오늘", emoji = "🎂"),
            ),
        )
        val plan = WidgetDdayPlan.pickPlan(snap, today)
        assertEquals(DdayPickPrompt.MULTI, plan.prompt)
        // 핀 고정 먼저, 그 다음 가까운 날(오늘 D-DAY → D-3) — 위젯 목록 순서와 같다.
        assertEquals(listOf("b", "c", "a"), plan.choices.map { it.id })
        assertEquals("💗 사귄 날 · D-23 · 2026.12.30", WidgetDdayPlan.pickerLine(plan.choices[0]))
        assertEquals("✓ 🎂 오늘 · D-DAY · 2026.12.07", WidgetDdayPlan.pickerLine(plan.choices[1], selected = true))
    }

    @Test
    fun `선택 목록의 매년 반복 줄에는 매년이 붙는다`() {
        val snap = snapshot(
            listOf(
                dday("y", "2020-03-14", repeat = "yearly", label = "만난 날", emoji = "🩷"),
                dday("z", "2026-12-30", label = "여행"),
            ),
        )
        val yearly = WidgetDdayPlan.pickPlan(snap, today).choices.first { it.id == "y" }
        assertEquals("🩷 만난 날 · D-97 · 2027.03.14 · 매년", WidgetDdayPlan.pickerLine(yearly))
    }
}
