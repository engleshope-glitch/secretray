package com.couplediary.ddaywidget.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.0.2 — 디데이 숫자·제목 글자 크기 분리 (`#2465` 피드백).
 *
 * 김진현님: "심플해서 좋은데 디데이 숫자하고 제목하고 글자크기를 따로 지정할수 있으면 좋겠어"
 *
 *  - [DdayStyle] 에 `countFont`(디데이 숫자) · `titleFont`(제목)를 추가하고,
 *    v1.0.0/v1.0.1 저장 JSON(새 키 없음, `{"font":"…"}`만 있음)은 기존 `font` 값을 그대로 물려받는다.
 *  - 두 값은 서로 독립적으로 저장되고 `기본값 복원` 시 둘 다 `보통(NORMAL)` 으로 돌아간다.
 *  - 카드형 · 가로형(wide) · 초소형(1×1) 세 레이아웃 모두 숫자엔 `countFont.scale`, 제목·보조엔 `titleFont.scale` 을
 *    각각 적용하고 폭 상한(잘림 방지)을 유지한다.
 */
class WidgetFontSplitTest {

    private fun main(): File {
        val candidates = listOf(File("src/main"), File("app/src/main"), File("../app/src/main"))
        return candidates.firstOrNull { it.isDirectory }
            ?: throw AssertionError("app/src/main 을 찾지 못했어요: " + File(".").absolutePath)
    }

    private fun text(path: String): String = File(main(), path).readText()

    @Test
    fun `v1_0_1 저장 JSON 은 새 키가 없어도 기존 font 를 숫자와 제목 크기로 물려받는다`() {
        // v1.0.1 이 저장하던 모양 그대로 — font 하나만 있다.
        val old = """{"transparency":50,"font":"xlarge","theme":"dark","textColor":"white","pastel":true,"pick":"dd-1"}"""
        val style = DdayStyle.parse(old)
        assertEquals(WidgetFontStep.XLARGE, style.font)
        assertEquals(WidgetFontStep.XLARGE, style.countFont)
        assertEquals(WidgetFontStep.XLARGE, style.titleFont)
        assertEquals(WidgetTransparency.HALF, style.transparency)
        assertEquals(WidgetTheme.DARK, style.theme)
        assertEquals(WidgetTextColor.WHITE, style.textColor)
        assertEquals("dd-1", style.pick)

        // 새 버전으로 다시 저장했다가 읽어도 같은 값이 유지된다.
        assertEquals(style, DdayStyle.parse(style.toJson()))
        // v1.0.0 저장분(글자 크기 키조차 없음)은 기본(보통)으로.
        val v100 = DdayStyle.parse("""{"transparency":100,"theme":"system","textColor":"auto"}""")
        assertEquals(WidgetFontStep.NORMAL, v100.font)
        assertEquals(WidgetFontStep.NORMAL, v100.countFont)
        assertEquals(WidgetFontStep.NORMAL, v100.titleFont)
    }

    @Test
    fun `숫자와 제목 글자 크기는 따로 저장하고 따로 복원한다`() {
        val style = DdayStyle.DEFAULT.copy(
            countFont = WidgetFontStep.XLARGE,
            titleFont = WidgetFontStep.SMALL,
        )
        val json = style.toJson()
        val back = DdayStyle.parse(json)
        assertEquals(WidgetFontStep.XLARGE, back.countFont)
        assertEquals(WidgetFontStep.SMALL, back.titleFont)
        assertEquals(style, back)

        // 한쪽만 바꿔도 다른 쪽은 그대로 — 독립.
        val onlyCount = WidgetStyleControls.withCountFont(style, 2)
        assertEquals(WidgetFontStep.LARGE, onlyCount.countFont)
        assertEquals(WidgetFontStep.SMALL, onlyCount.titleFont)
        val onlyTitle = WidgetStyleControls.withTitleFont(style, 3)
        assertEquals(WidgetFontStep.XLARGE, onlyTitle.countFont)
        assertEquals(WidgetFontStep.XLARGE, onlyTitle.titleFont)
        assertNotEquals(onlyCount, onlyTitle)
        // 화면 선택 위치도 따로 읽는다.
        assertEquals(3, WidgetStyleControls.countFontStep(style))
        assertEquals(0, WidgetStyleControls.titleFontStep(style))
    }

    @Test
    fun `기본값 복원은 숫자와 제목을 모두 보통으로 돌린다`() {
        // 앞서 두 값을 모두 바꿔 둔 상태여도 복원하면 둘 다 NORMAL.
        val changed = DdayStyle.DEFAULT.copy(
            font = WidgetFontStep.LARGE,
            countFont = WidgetFontStep.XLARGE,
            titleFont = WidgetFontStep.SMALL,
            pastel = false,
            pick = "dd-2",
        )
        val reset = WidgetStyleControls.reset()
        assertEquals(WidgetFontStep.NORMAL, reset.countFont)
        assertEquals(WidgetFontStep.NORMAL, reset.titleFont)
        assertEquals(WidgetFontStep.NORMAL, reset.font)
        assertEquals(WidgetFontStep.NORMAL, DdayStyle.DEFAULT.countFont)
        assertEquals(WidgetFontStep.NORMAL, DdayStyle.DEFAULT.titleFont)
        assertEquals(DdayStyle.DEFAULT, reset)
        // 복원 결과를 저장 → 읽어도 보통.
        assertEquals(reset, DdayStyle.parse(reset.toJson()))
        assertNotEquals(changed.countFont, reset.countFont)
    }

    @Test
    fun `요약 문구에 숫자와 제목 크기가 따로 보인다`() {
        val style = DdayStyle.DEFAULT.copy(
            countFont = WidgetFontStep.XLARGE,
            titleFont = WidgetFontStep.SMALL,
        )
        val summary = WidgetStyleControls.summary(style)
        assertTrue("숫자 아주 크게: $summary", summary.contains("숫자 아주 크게"))
        assertTrue("제목 작게: $summary", summary.contains("제목 작게"))
        // 기본값 요약은 `숫자 보통 · 제목 보통`.
        val defaultSummary = WidgetStyleControls.summary(DdayStyle.DEFAULT)
        assertTrue(defaultSummary, defaultSummary.contains("숫자 보통 · 제목 보통"))
    }

    @Test
    fun `새 글자 크기 키가 잘못되거나 비면 안전하게 되돌린다`() {
        // 키가 있는데 모르는 값 → 기본(보통).
        val unknown = DdayStyle.parse("""{"font":"large","countFont":"huge","titleFont":"???"}""")
        assertEquals(WidgetFontStep.LARGE, unknown.font)
        assertEquals(WidgetFontStep.NORMAL, unknown.countFont)
        assertEquals(WidgetFontStep.NORMAL, unknown.titleFont)
        // 빈 문자열이면 기존 font 폴백.
        val blank = DdayStyle.parse("""{"font":"large","countFont":"","titleFont":"  "}""")
        assertEquals(WidgetFontStep.LARGE, blank.countFont)
        assertEquals(WidgetFontStep.LARGE, blank.titleFont)
        // 한쪽 키만 있으면 그쪽은 새 값, 빠진 쪽은 font 폴백.
        val one = DdayStyle.parse("""{"font":"large","countFont":"small"}""")
        assertEquals(WidgetFontStep.SMALL, one.countFont)
        assertEquals(WidgetFontStep.LARGE, one.titleFont)
        // 대소문자·공백 섞여도 읽는다.
        assertEquals(WidgetFontStep.LARGE, DdayStyle.parse("""{"countFont":"  Large "}""").countFont)
    }

    @Test
    fun `저장 JSON 에는 countFont 와 titleFont 키가 모두 들어간다`() {
        val json = DdayStyle.DEFAULT.copy(
            countFont = WidgetFontStep.XLARGE,
            titleFont = WidgetFontStep.SMALL,
        ).toJson()
        assertTrue(json, json.contains("\"countFont\":\"xlarge\""))
        assertTrue(json, json.contains("\"titleFont\":\"small\""))
        // 기존 `font` 키는 하위 호환용으로 그대로 남는다.
        assertTrue(json, json.contains("\"font\":"))
    }

    @Test
    fun `withFont 는 예전 단일 글자 크기처럼 숫자와 제목을 함께 바꾼다`() {
        val style = WidgetStyleControls.withFont(DdayStyle.DEFAULT, 2)
        assertEquals(WidgetFontStep.LARGE, style.font)
        assertEquals(WidgetFontStep.LARGE, style.countFont)
        assertEquals(WidgetFontStep.LARGE, style.titleFont)
        assertEquals(style, DdayStyle.parse(style.toJson()))
    }

    @Test
    fun `초소형 1x1 계산은 숫자와 제목 배율을 따로 쓰고 폭 상한을 지킨다`() {
        // 같은 56dp 한 칸 — 숫자만 크게 vs 제목만 크게.
        val bigCount = WidgetDdayPlan.tinyOnlySizes(56f, 56f, 4, countScale = 1.3f, titleScale = 0.85f)
        val bigTitle = WidgetDdayPlan.tinyOnlySizes(56f, 56f, 4, countScale = 0.85f, titleScale = 1.3f)
        assertTrue("숫자 아주 크게면 숫자가 더 크다", bigCount.countSp > bigTitle.countSp)
        assertTrue("제목 아주 크게면 제목이 더 크다", bigTitle.titleSp > bigCount.titleSp)

        // 긴 숫자(D+2459, 6자)는 폭 상한에 걸려 잘리지 않게 줄어든다.
        val longCount = WidgetDdayPlan.tinyOnlySizes(56f, 56f, 6, countScale = 1.3f, titleScale = 1.3f)
        val shortCount = WidgetDdayPlan.tinyOnlySizes(56f, 56f, 4, countScale = 1.3f, titleScale = 1.3f)
        assertTrue(longCount.countSp < shortCount.countSp)
        assertTrue("6자 폭 상한: ${longCount.countSp}", longCount.countSp <= (56f - 10f) / (6 * 0.58f) + 0.01f)
        // 제목은 숫자보다 크지 않게(0.55배) 상한이 걸린다.
        assertTrue(longCount.titleSp <= longCount.countSp * 0.55f + 0.01f)

        // 예전처럼 배율 하나만 주면 숫자·제목에 같이 쓰인다(하위 호환 기본값).
        assertEquals(
            WidgetDdayPlan.tinyOnlySizes(56f, 56f, 4, countScale = 1.3f),
            WidgetDdayPlan.tinyOnlySizes(56f, 56f, 4, 1.3f, 1.3f),
        )
        assertEquals(
            WidgetDdayPlan.tinyOnlySizes(56f, 56f, 4, countScale = 1.0f),
            WidgetDdayPlan.tinyOnlySizes(56f, 56f, 4, 1.0f),
        )
    }

    @Test
    fun `카드형과 가로형 레이아웃은 숫자엔 countFont 제목엔 titleFont 를 따로 적용한다`() {
        val dday = text("java/com/couplediary/ddaywidget/widget/DdayWidgetProvider.kt")
        // 카드형(4×2~4×4) — DdayType.of 에 두 배율을 따로 넘기고, 숫자는 countK, 나머지는 titleK.
        assertTrue(dday.contains("countScale = style.countFont.scale"))
        assertTrue(dday.contains("titleScale = style.titleFont.scale"))
        assertTrue(dday.contains("val countK = countScale * boost"))
        assertTrue(dday.contains("val titleK = titleScale * boost"))
        assertTrue(dday.contains("heroCount = minOf((if (compact) 26f else 32f) * countK, countCap)"))
        assertTrue(dday.contains("heroTitle = (if (compact) 14f else 15f) * titleK"))
        // 목록 줄 높이(개수 제한)도 제목 글자 크기를 따른다.
        assertTrue(dday.contains("WidgetDdayPlan.maxItems(widthDp, heightDp, style.titleFont.scale)"))

        // 가로형(3×1 · 4×1) — 숫자는 countFont, 제목·날짜는 titleFont + 폭 상한 유지.
        val wideStart = dday.indexOf("private fun buildWideViews")
        val wideEnd = dday.indexOf("fun buildViews(", wideStart)
        assertTrue(wideStart >= 0 && wideEnd > wideStart)
        val wide = dday.substring(wideStart, wideEnd)
        assertTrue("wide 숫자 countFont", wide.contains("minOf(style.countFont.scale, 1.15f)"))
        assertTrue("wide 숫자 폭 상한", wide.contains("countByWidth"))
        assertTrue("wide 제목 titleFont", wide.contains("titleBase * style.titleFont.scale"))
        assertTrue("wide 제목 폭 상한", wide.contains("titleByWidth"))
        assertFalse("wide 에 예전 단일 font.scale 이 남으면 안 된다", wide.contains("style.font.scale"))

        // 카드형 본문에도 예전 단일 font.scale 이 남아 있지 않다.
        assertFalse(dday.contains("DdayType.of(\n                style.font.scale"))
        assertFalse(dday.contains("style.font.scale"))
    }

    @Test
    fun `초소형 위젯과 미리보기 카드도 숫자와 제목 크기를 각각 적용한다`() {
        val tiny = text("java/com/couplediary/ddaywidget/widget/DdayTinyWidgetProvider.kt")
        assertTrue(tiny.contains("countScale = style.countFont.scale"))
        assertTrue(tiny.contains("titleScale = style.titleFont.scale"))
        assertFalse("tiny 에 예전 단일 font.scale 이 남으면 안 된다", tiny.contains("style.font.scale"))

        val act = text("java/com/couplediary/ddaywidget/WidgetStyleActivity.kt")
        assertTrue(act.contains("val countScale = style.countFont.scale"))
        assertTrue(act.contains("val titleScale = style.titleFont.scale"))
        assertTrue(act.contains("previewCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f * countScale)"))
        assertTrue(act.contains("previewTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f * titleScale)"))
        assertFalse("미리보기에 예전 단일 font.scale 이 남으면 안 된다", act.contains("style.font.scale"))
        // 숫자 크기·제목 크기 두 줄이 각각 선택 변경을 저장으로 잇는다.
        assertTrue(act.contains("WidgetStyleControls.withCountFont(s, step)"))
        assertTrue(act.contains("WidgetStyleControls.withTitleFont(s, step)"))

        val layout = text("res/layout/activity_widget_style.xml")
        for (id in listOf(
            "style_count_font_group", "style_count_font_small", "style_count_font_normal", "style_count_font_large", "style_count_font_xlarge",
            "style_title_font_group", "style_title_font_small", "style_title_font_normal", "style_title_font_large", "style_title_font_xlarge",
        )) {
            assertTrue("activity_widget_style.xml 에 @+id/$id", layout.contains("@+id/$id"))
        }
        val strings = text("res/values/strings.xml")
        assertTrue(strings.contains("name=\"style_section_count_font\">디데이 숫자 크기<"))
        assertTrue(strings.contains("name=\"style_section_title_font\">제목 크기<"))
    }
}
