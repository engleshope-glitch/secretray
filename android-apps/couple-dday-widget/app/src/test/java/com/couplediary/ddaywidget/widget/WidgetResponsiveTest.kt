package com.couplediary.ddaywidget.widget

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 크기 조절 대응(2026-12-25 요구) — 크기별 배치가 저절로 바뀌는지 검증한다.
 *  - 작은 1×1 · 2×1  → 세로 중앙 정렬(초소형 배치, isWide=false)
 *  - 중간 3×1 · 4×1  → 가로 균형 정렬(isWide=true → widget_dday_wide.xml)
 *  - 큰 4×2 ~ 4×4    → 카드형 + 비례 확대 + 2~3개 목록
 */
class WidgetResponsiveTest {

    private fun main(): File {
        val candidates = listOf(File("src/main"), File("app/src/main"), File("../app/src/main"))
        return candidates.firstOrNull { it.isDirectory }
            ?: throw AssertionError("app/src/main 을 찾지 못했어요: " + File(".").absolutePath)
    }

    private fun text(path: String): String = File(main(), path).readText()

    @Test
    fun tinySmallAndMediumSizesPickTheRightAlignment() {
        // 1×1 · 2×1 — 세로 중앙(초소형), 가로 배치 아님
        assertTrue(WidgetDdayPlan.isTiny(56f, 56f))
        assertFalse(WidgetDdayPlan.isWide(56f, 56f))
        assertTrue(WidgetDdayPlan.isTiny(110f, 50f))
        assertFalse(WidgetDdayPlan.isWide(110f, 50f))
        // 3×1 · 4×1 — 넓고 낮음 → 가로 균형
        assertTrue(WidgetDdayPlan.isWide(180f, 55f))
        assertTrue(WidgetDdayPlan.isWide(250f, 55f))
        assertTrue(WidgetDdayPlan.isWide(250f, 80f))
        // 4×2 — 기본 카드형
        assertFalse(WidgetDdayPlan.isWide(250f, 120f))
        assertFalse(WidgetDdayPlan.isTiny(250f, 120f))
        // 4×3 · 4×4 — 카드형(목록 2~3개)
        assertFalse(WidgetDdayPlan.isWide(250f, 180f))
        assertTrue(WidgetDdayPlan.maxItems(250f, 200f) >= 2)
        assertTrue(WidgetDdayPlan.maxItems(250f, 280f) >= 3)
    }

    @Test
    fun bothWidgetInfosAreResizableWithFlexibleBounds() {
        for (name in listOf("dday_widget_info.xml", "dday_tiny_widget_info.xml")) {
            val xml = text("res/xml/$name")
            assertTrue("$name resizeMode", xml.contains("android:resizeMode=\"horizontal|vertical\""))
            assertTrue("$name minResizeWidth", xml.contains("android:minResizeWidth=\"40dp\""))
            assertTrue("$name minResizeHeight", xml.contains("android:minResizeHeight=\"40dp\""))
            assertTrue("$name maxResizeWidth", xml.contains("android:maxResizeWidth="))
            assertTrue("$name maxResizeHeight", xml.contains("android:maxResizeHeight="))
        }
    }

    @Test
    fun providersRecomputeOnSizeChange() {
        val dday = text("java/com/couplediary/ddaywidget/widget/DdayWidgetProvider.kt")
        val tiny = text("java/com/couplediary/ddaywidget/widget/DdayTinyWidgetProvider.kt")
        assertTrue("onAppWidgetOptionsChanged", dday.contains("onAppWidgetOptionsChanged"))
        assertTrue("options 읽기", dday.contains("OPTION_APPWIDGET_MIN_WIDTH") && dday.contains("OPTION_APPWIDGET_MIN_HEIGHT"))
        assertTrue("가로 균형 배치", dday.contains("buildWideViews") && dday.contains("WidgetDdayPlan.isWide"))
        assertTrue("작은 위젯을 키우면 카드형으로", tiny.contains("DdayWidgetProvider.buildViews(context, appWidgetId)"))
        assertTrue("onAppWidgetOptionsChanged", tiny.contains("onAppWidgetOptionsChanged"))
    }

    @Test
    fun wideLayoutHasTitleDateEmojiCount() {
        val xml = text("res/layout/widget_dday_wide.xml")
        for (id in listOf("wide_root", "wide_emoji", "wide_title", "wide_date", "wide_count")) {
            assertTrue("@+id/$id", xml.contains("@+id/$id"))
        }
        assertTrue("가로 배치", xml.contains("android:orientation=\"horizontal\""))
    }
}
