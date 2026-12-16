package com.memomanager.memo.widget

import com.memomanager.memo.core.WidgetFontSize
import com.memomanager.memo.core.WidgetTextSize
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * 글자 크기 옵션(v1.0.4 ~)이 **위젯의 모든 텍스트**에 닿는지 확인한다.
 *
 * `RemoteViews` 는 실행해 보지 않고도 확인할 수 있는 부분이 적어서, 레이아웃 XML 과
 * 소스를 직접 맞춰 본다.
 *
 * 1. 머리·탭 레이아웃(`widget_memo.xml`)과 목록 줄(`widget_memo_row.xml`)의 모든 `TextView` 가
 *    기본 sp([WidgetTextSize])와 같은 크기를 갖는다.
 * 2. 그 id 가 Provider(머리·탭) 또는 공장(목록 줄)에서 색·크기 적용 대상으로 나온다
 *    (새 TextView 를 추가하고 스타일 적용을 잊으면 여기서 실패한다).
 * 3. v1.0.8 — 목록 줄이 ListView 로 옮겨 가 텍스트가 33 → 16개(머리·빈 안내·탭 9 + 줄 5)가 됐다.
 */
class WidgetTextSizingTest {

    private val androidNs = "http://schemas.android.com/apk/res/android"

    private fun find(relative: String): File {
        val candidates = listOf(File("src/main/$relative"), File("app/src/main/$relative"))
        return candidates.firstOrNull { it.exists() }
            ?: throw AssertionError("파일을 찾지 못했습니다: $candidates")
    }

    private fun layout(name: String): Element {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return factory.newDocumentBuilder().parse(find("res/layout/$name")).documentElement
    }

    /** 소스 — 공백을 모두 지워 줄바꿈·들여쓰기에 흔들리지 않게 비교한다. */
    private fun source(relative: String): String =
        find(relative).readText().filterNot { it.isWhitespace() }

    private fun providerSource(): String =
        source("java/com/memomanager/memo/widget/MemoWidgetProvider.kt")

    private fun factorySource(): String =
        source("java/com/memomanager/memo/widget/MemoWidgetService.kt")

    private fun settingsSource(): String =
        source("java/com/memomanager/memo/ui/SettingsScreen.kt")

    private data class TextSpec(val id: String, val sizeSp: Double, val baseSp: Float)

    private fun textViews(name: String, baseOf: (String) -> Float): List<TextSpec> {
        val root = layout(name)
        val all = root.getElementsByTagName("TextView")
        val result = mutableListOf<TextSpec>()
        for (i in 0 until all.length) {
            val e = all.item(i) as Element
            val id = e.getAttributeNS(androidNs, "id").removePrefix("@+id/")
            val size = e.getAttributeNS(androidNs, "textSize").removeSuffix("sp").toDouble()
            result += TextSpec(id, size, baseOf(id))
        }
        return result
    }

    private fun headerBase(id: String): Float = when {
        id == "widget_title" -> WidgetTextSize.TITLE_SP
        id == "widget_count" -> WidgetTextSize.COUNT_SP
        id == "widget_empty" -> WidgetTextSize.EMPTY_SP
        id.startsWith("widget_tab_") && id.endsWith("_text") -> WidgetTextSize.TAB_SP
        else -> throw AssertionError("기본 sp 를 정하지 않은 TextView 입니다: $id")
    }

    private fun rowBase(id: String): Float = when {
        id.endsWith("_title") -> WidgetTextSize.MEMO_SP
        id.endsWith("_summary") -> WidgetTextSize.SUMMARY_SP
        id.endsWith("_kind") -> WidgetTextSize.KIND_SP
        id.endsWith("_date") -> WidgetTextSize.DATE_SP
        id.endsWith("_pin") -> WidgetTextSize.PIN_SP
        else -> throw AssertionError("기본 sp 를 정하지 않은 TextView 입니다: $id")
    }

    @Test
    fun `머리와 탭 레이아웃의 글자 크기가 기본 sp 표와 같다`() {
        val specs = textViews("widget_memo.xml", ::headerBase)
        assertEquals(
            "머리·빈 안내·탭 TextView 는 11개여야 합니다(제목·개수·빈 안내 + 8칸)",
            11,
            specs.size,
        )
        for (spec in specs) {
            assertEquals("$spec", spec.baseSp.toDouble(), spec.sizeSp, 0.001)
        }
    }

    @Test
    fun `목록 줄 레이아웃의 글자 크기가 기본 sp 표와 같다`() {
        val specs = textViews("widget_memo_row.xml", ::rowBase)
        assertEquals("목록 줄 TextView 는 5개여야 합니다(핀·제목·요약·배지·날짜)", 5, specs.size)
        for (spec in specs) {
            assertEquals("$spec", spec.baseSp.toDouble(), spec.sizeSp, 0.001)
        }
    }

    @Test
    fun `머리와 탭의 모든 텍스트가 Provider 에서 색과 크기를 받는다`() {
        val provider = providerSource()
        for (spec in textViews("widget_memo.xml", ::headerBase)) {
            assertTrue("색·크기가 적용되지 않는 TextView: ${spec.id}", provider.contains("R.id.${spec.id}"))
        }
        // 탭 8칸은 배열(TAB_TEXTS) 루프로 같은 크기를 받는다.
        for (row in 1..8) {
            assertTrue(provider.contains("widget_tab_${row}_text"))
            assertTrue(provider.contains("widget_tab_${row}_bg"))
        }
        assertTrue(
            provider.contains("setTextViewTextSize(TAB_TEXTS[i],TypedValue.COMPLEX_UNIT_SP,tabSp)"),
        )
        assertTrue(provider.contains("valtabSp=look.scaledSp(WidgetTextSize.TAB_SP)"))
    }

    @Test
    fun `목록 줄의 모든 텍스트가 공장에서 색과 크기를 받는다`() {
        val factory = factorySource()
        for (spec in textViews("widget_memo_row.xml", ::rowBase)) {
            assertTrue("공장이 색·크기를 주지 않는 TextView: ${spec.id}", factory.contains("R.id.${spec.id}"))
        }
        for (name in listOf("MEMO_SP", "SUMMARY_SP", "KIND_SP", "DATE_SP", "PIN_SP")) {
            assertTrue("WidgetTextSize.$name 을 쓰지 않습니다", factory.contains("look.scaledSp(WidgetTextSize.$name)"))
        }
    }

    @Test
    fun `머리의 제목 개수 빈 안내는 직접 글자 크기를 받는다`() {
        val provider = providerSource()
        assertTrue(provider.contains("setTextViewTextSize(R.id.widget_title,TypedValue.COMPLEX_UNIT_SP,"))
        assertTrue(provider.contains("setTextViewTextSize(R.id.widget_count,TypedValue.COMPLEX_UNIT_SP,"))
        assertTrue(provider.contains("setTextViewTextSize(R.id.widget_empty,TypedValue.COMPLEX_UNIT_SP,"))
    }

    @Test
    fun `기본 글자 크기는 v1_0_5 목표 이상이다`() {
        // 실기기에서 v1.0.4(문구 12.5sp)가 시스템 글자보다 작아 보였다 — 한 단계 이상 올렸는지 고정한다.
        assertTrue("제목 ${WidgetTextSize.TITLE_SP}sp", WidgetTextSize.TITLE_SP >= 16f)
        assertTrue("개수 ${WidgetTextSize.COUNT_SP}sp", WidgetTextSize.COUNT_SP >= 13f)
        assertTrue("빈 안내 ${WidgetTextSize.EMPTY_SP}sp", WidgetTextSize.EMPTY_SP >= 13f)
        assertTrue("메모 제목 ${WidgetTextSize.MEMO_SP}sp", WidgetTextSize.MEMO_SP >= 14.5f)
        assertTrue("날짜 ${WidgetTextSize.DATE_SP}sp", WidgetTextSize.DATE_SP >= 12.5f)
        assertTrue("📌 ${WidgetTextSize.PIN_SP}sp", WidgetTextSize.PIN_SP >= 12.5f)
        // 요약·배지는 제목보다 작아야 제목이 눈에 띈다.
        assertTrue("요약 ${WidgetTextSize.SUMMARY_SP}sp", WidgetTextSize.SUMMARY_SP < WidgetTextSize.MEMO_SP)
        assertTrue("배지 ${WidgetTextSize.KIND_SP}sp", WidgetTextSize.KIND_SP < WidgetTextSize.SUMMARY_SP)
        // 탭은 한 줄에 여러 개가 들어가도록 보조 글자 크기 언저리.
        assertTrue("탭 ${WidgetTextSize.TAB_SP}sp", WidgetTextSize.TAB_SP <= WidgetTextSize.COUNT_SP)
    }

    @Test
    fun `글자 크기는 작게 보통 크게 아주 크게 네 단계이고 위젯과 설정 화면에 모두 닿는다`() {
        // v1.0.6 — 할일관리·일정관리와 같은 4단계(작게 0.85× 추가). 저장값 호환은 WidgetStyleTest 가 본다.
        assertEquals(4, WidgetFontSize.entries.size)
        assertEquals(listOf(0.85f, 1.0f, 1.15f, 1.3f), WidgetFontSize.entries.map { it.scale })
        assertEquals(listOf("작게", "보통", "크게", "아주 크게"), WidgetFontSize.entries.map { it.label })
        // 설정 화면은 선택지를 나열하지 않고 enum 을 그대로 그리므로 4단계가 자동으로 나온다.
        val settings = settingsSource()
        assertTrue(settings.contains("WidgetFontSize.entries.forEachIndexed"))
        assertTrue(settings.contains("count=WidgetFontSize.entries.size"))
        assertTrue(settings.contains("widgetStyle.copy(fontSize=item)"))
        // 미리보기도 위젯과 같은 배율 함수를 쓴다.
        assertTrue(settings.contains("style.scaledSp(WidgetTextSize.MEMO_SP)"))
    }

    @Test
    fun `투명 0퍼센트는 테두리 없는 완전 투명 배경을 쓴다`() {
        // v1.0.4 는 0% 일 때 얇은 테두리 그림을 남겼고 실기기에서 사각형 테두리가 보였다(v1.0.5 피드백).
        val source = providerSource()
        assertTrue(source.contains("R.drawable.widget_bg_transparent"))
        val xml = find("res/drawable/widget_bg_transparent.xml").readText()
        assertTrue("채우지 않아야 합니다", xml.contains("android:color=\"@android:color/transparent\""))
        assertTrue("테두리(<stroke>)가 없어야 합니다", !xml.contains("<stroke"))
        // v1.0.4 의 테마별 테두리 그림은 지웠다.
        assertTrue(!find("res/drawable").resolve("widget_bg_transparent_dark.xml").exists())
        assertTrue(!find("res/drawable").resolve("widget_bg_transparent_light.xml").exists())
    }
}
