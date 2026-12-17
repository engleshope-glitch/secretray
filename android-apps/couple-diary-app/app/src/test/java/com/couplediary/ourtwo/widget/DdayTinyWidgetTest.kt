package com.couplediary.ourtwo.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.1.18 — **1×1 전용 D-day 위젯**과 D-day 셈 규칙(시작일 포함) 검사.
 *
 * 실기기 없이도 "런처에 1×1 위젯이 따로 보이는가", "아이콘(이모지)이 두 번 나오지 않는가",
 * "시작일을 1일째로 세는가"를 빌드에서 잡는다.
 */
class DdayTinyWidgetTest {

    private fun main(): File {
        val candidates = listOf(File("src/main"), File("app/src/main"), File("../app/src/main"))
        return candidates.firstOrNull { it.isDirectory }
            ?: throw AssertionError("app/src/main 을 찾지 못했어요: " + File(".").absolutePath)
    }

    private fun text(path: String): String = File(main(), path).readText()

    private val today = "2026-12-07"

    /* ------------------------------------------------- 셈 규칙(시작일 포함) */

    @Test
    fun `그날부터는 시작일을 1일째로 센다`() {
        // 시작일 당일 = 1일째 → D+1
        val day1 = WidgetDdayPlan.info("2026-12-07", "since", "none", today)!!
        assertEquals("D+1", day1.label)
        assertEquals(DdayTone.TODAY, day1.tone)
        // 하루 지나면 D+2
        assertEquals("D+2", WidgetDdayPlan.info("2026-12-06", "since", "none", today)!!.label)
        // 100일 = 시작일 + 99일 → D+100
        assertEquals("D+100", WidgetDdayPlan.info("2026-08-30", "since", "none", today)!!.label)
        // 시작일이 아직 미래면 세지 않는다 — D-n
        assertEquals("D-25", WidgetDdayPlan.info("2027-01-01", "since", "none", today)!!.label)
    }

    @Test
    fun `그날까지는 그날 당일 D-DAY 이고 남은 날 지난 날은 그대로다`() {
        assertEquals("D-DAY", WidgetDdayPlan.info("2026-12-07", "until", "none", today)!!.label)
        assertEquals("D-23", WidgetDdayPlan.info("2026-12-30", "until", "none", today)!!.label)
        assertEquals("D+6", WidgetDdayPlan.info("2026-12-01", "until", "none", today)!!.label)
    }

    /** 정렬용 `days` 는 예전 그대로(남은 날 기준) — since 는 지난 날이 음수. */
    @Test
    fun `정렬용 거리는 바뀌지 않는다`() {
        assertEquals(-99L, WidgetDdayPlan.info("2026-08-30", "since", "none", today)!!.days)
        assertEquals(23L, WidgetDdayPlan.info("2026-12-30", "until", "none", today)!!.days)
    }

    /* ------------------------------------------------------- 1×1 글자·제목 */

    @Test
    fun `1x1 글자 크기는 한 칸을 넘지 않는다`() {
        val small = WidgetDdayPlan.tinyOnlySizes(56f, 56f, 6, 1f)
        assertTrue("숫자는 4~19sp", small.countSp in 8f..19f)
        assertTrue("제목은 숫자보다 작다", small.titleSp <= small.countSp)
        assertTrue("제목은 7sp 이상", small.titleSp >= WidgetDdayPlan.TINY_MIN_TITLE_SP)
        // 글자를 키우면 조금 커지되 1.15배까지만.
        val large = WidgetDdayPlan.tinyOnlySizes(56f, 56f, 6, 1.3f)
        assertTrue("아주 크게도 한 칸 안", large.countSp <= 19f * 1.15f + 0.01f)
        // 숫자가 길면(D+2459) 더 작아진다.
        val long = WidgetDdayPlan.tinyOnlySizes(56f, 56f, 6, 1f)
        val short = WidgetDdayPlan.tinyOnlySizes(56f, 56f, 4, 1f)
        assertTrue("긴 숫자는 더 작게", long.countSp <= short.countSp)
    }

    @Test
    fun `1x1 에서 아이콘은 한 번만 나온다`() {
        // 좁은 칸(90dp 미만)은 이모지를 제목 글자 안에 넣고 옆 이모지 뷰를 숨긴다.
        val narrow = WidgetDdayPlan.tinyFit("사귄 날", 60f)
        assertTrue("제목 안에 넣는다", narrow.inlineEmoji)
        assertFalse("옆 이모지는 숨긴다", WidgetDdayPlan.tinyEmojiViewShown(narrow.showEmoji, narrow.inlineEmoji))
        assertEquals("🩷 사귄 날", WidgetDdayPlan.tinyTitle("🩷", "사귄 날", 60f, narrow.inlineEmoji))

        // 넓은 초소형(≥90dp)은 옆에 따로 그린다 — 제목에는 이모지가 없다.
        val wide = WidgetDdayPlan.tinyFit("사귄 날", 110f)
        assertFalse("제목 안에 넣지 않는다", wide.inlineEmoji)
        assertTrue("옆 이모지를 보인다", WidgetDdayPlan.tinyEmojiViewShown(wide.showEmoji, wide.inlineEmoji))
        assertEquals("사귄 날", WidgetDdayPlan.tinyTitle("🩷", "사귄 날", 110f, wide.inlineEmoji))
    }

    @Test
    fun `1x1 제목은 폭에 맞춰 줄인다`() {
        assertEquals("겨울 여행", WidgetDdayPlan.tinyTitle("✈️", "겨울 여행", 110f, false))
        val long = WidgetDdayPlan.tinyTitle("✈️", "우리가 처음 만난 날", 56f, true)
        assertTrue("말줄임", long.endsWith("…"))
        assertTrue("이모지가 앞에", long.startsWith("✈️"))
    }

    /* ------------------------------------------------------------- 화면·등록 */

    @Test
    fun `1x1 레이아웃에 제목과 숫자만 있다`() {
        val xml = text("res/layout/widget_dday_tiny.xml")
        assertTrue("@+id/tiny_root", xml.contains("@+id/tiny_root"))
        assertTrue("@+id/tiny_title", xml.contains("@+id/tiny_title"))
        assertTrue("@+id/tiny_count", xml.contains("@+id/tiny_count"))
        // 한 칸 — 세로로 쌓고 가운데 정렬, 제목은 한 줄 말줄임.
        assertTrue("세로", xml.contains("android:orientation=\"vertical\""))
        assertTrue("가운데", xml.contains("android:gravity=\"center\""))
        assertTrue("한 줄", xml.contains("android:maxLines=\"1\""))
        assertTrue("말줄임", xml.contains("android:ellipsize=\"end\""))
        // 목록·머리·날짜 같은 것은 없다(한 칸에 안 들어간다).
        assertFalse("목록 없음", xml.contains("tiny_row"))
        assertFalse("새로고침 버튼 없음", xml.contains("ic_widget_refresh"))
    }

    @Test
    fun `1x1 위젯 정보는 한 칸 고정에 30분 갱신이다`() {
        val xml = text("res/xml/dday_tiny_widget_info.xml")
        assertTrue("레이아웃", xml.contains("android:initialLayout=\"@layout/widget_dday_tiny\""))
        assertTrue("한 칸 너비", xml.contains("android:targetCellWidth=\"1\""))
        assertTrue("한 칸 높이", xml.contains("android:targetCellHeight=\"1\""))
        assertTrue("최소 너비 40dp", xml.contains("android:minWidth=\"40dp\""))
        assertTrue("최소 높이 40dp", xml.contains("android:minHeight=\"40dp\""))
        assertTrue("30분 갱신", xml.contains("android:updatePeriodMillis=\"1800000\""))
        assertTrue("길게 눌러 설정", xml.contains("android:widgetFeatures=\"reconfigurable\""))
        assertTrue("설정 액티비티", xml.contains("com.couplediary.ourtwo.widget.DdayTinyWidgetConfigureActivity"))
        assertTrue("설명 문자열", xml.contains("@string/widget_dday_tiny_description"))
        // 늘이고 줄이는 위젯이 아니다(한 칸 전용) — resizeMode 를 걸지 않는다.
        assertFalse("크기 조절 없음", xml.contains("android:resizeMode"))
    }

    @Test
    fun `매니페스트에 1x1 위젯 receiver 와 설정 액티비티가 있다`() {
        val manifest = text("AndroidManifest.xml")
        assertTrue(manifest.contains("android:name=\".widget.DdayTinyWidgetProvider\""))
        assertTrue(manifest.contains("@xml/dday_tiny_widget_info"))
        assertTrue(manifest.contains("@string/widget_dday_tiny_label"))
        assertTrue(manifest.contains(".widget.DdayTinyWidgetConfigureActivity"))
        // 기존 두 위젯도 그대로 등록되어 있다.
        assertTrue(manifest.contains(".widget.MonthWidgetProvider"))
        assertTrue(manifest.contains(".widget.DdayWidgetProvider"))
    }

    @Test
    fun `1x1 프로바이더는 앱 열기와 날짜 갱신을 건다`() {
        val kt = text("java/com/couplediary/ourtwo/widget/DdayTinyWidgetProvider.kt")
        assertTrue("앱 열기(D-day 자리)", kt.contains("EXTRA_WIDGET_DDAY"))
        assertTrue("탭 → 앱", kt.contains("R.id.tiny_root, openDday(context, appWidgetId)"))
        assertTrue("날짜 바뀌면 다시 그리기", kt.contains("Intent.ACTION_DATE_CHANGED"))
        assertTrue("새로고침 액션", kt.contains("WidgetRefresh.ACTION_REFRESH"))
        // v1.1.19 — 이 위젯을 놓을 때 고른 D-day 가 우선이고, 없으면 앱 설정의 표시할 D-day 를 따른다.
        assertTrue("위젯별로 고른 D-day 를 따른다", kt.contains("pick = prefs.ddayPick(appWidgetId) ?: style.pick"))
        assertTrue("같은 사본", kt.contains("prefs.snapshot()"))
        assertTrue("같은 모양 설정", kt.contains("prefs.ddayStyle()"))
        assertTrue("빈 상태 안내", kt.contains("R.string.widget_dday_tiny_empty"))
        assertTrue("사본 없음 안내", kt.contains("R.string.widget_dday_tiny_hint"))

        // 새 위젯도 앱에서 저장하면 함께 다시 그려진다.
        val refresh = text("java/com/couplediary/ourtwo/widget/WidgetRefresh.kt")
        assertTrue(refresh.contains("DdayTinyWidgetProvider.updateAll"))
        // 선택 창에서도 함께 그린다.
        val configure = text("java/com/couplediary/ourtwo/widget/WidgetConfigureActivity.kt")
        assertTrue(configure.contains("DdayTinyWidgetProvider.updateAll(applicationContext)"))
        assertTrue(configure.contains("DdayTinyWidgetProvider.updateAll(app)"))
        assertTrue(configure.contains("class DdayTinyWidgetConfigureActivity"))
    }

    @Test
    fun `1x1 위젯 문자열이 있다`() {
        val strings = text("res/values/strings.xml")
        for (key in listOf(
            "widget_dday_tiny_label",
            "widget_dday_tiny_description",
            "widget_dday_tiny_hint",
            "widget_dday_tiny_empty",
        )) {
            assertTrue("문자열 $key", strings.contains("name=\"$key\""))
        }
    }
}
