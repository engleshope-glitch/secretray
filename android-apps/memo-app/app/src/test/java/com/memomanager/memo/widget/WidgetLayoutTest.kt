package com.memomanager.memo.widget

import com.memomanager.memo.core.WidgetLayout
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * 위젯 레이아웃(`res/layout/widget_memo.xml`)의 구조 검증.
 *
 * v1.0.1 은 `↻` 가 34dp 라 손가락으로 누르기 어려웠다(김진현 님 실기기 피드백).
 * 안드로이드 접근성 기준이자 이번 릴리스 기준인 **48dp × 48dp 이상**을 XML 에서 직접 확인한다.
 *
 * v1.0.8 — 목록이 `ListView` + `RemoteViewsService` 로 바뀌었다. 그래서 함께 확인한다:
 * - 목록은 남는 높이를 모두 쓰고(`0dp` + `weight 1`) 넘치면 그 안에서 스크롤한다.
 * - 빈 안내는 ListView 의 형제라야 `setEmptyView` 가 동작한다.
 * - 매니페스트의 서비스가 `BIND_REMOTEVIEWS` 로만 열리고, Provider 가 위젯마다 다른 어댑터를 건다.
 * - 탭 8칸·머리 높이·여백은 [WidgetLayout] 계산과 같다(높이에 따라 탭을 접는 기준).
 */
class WidgetLayoutTest {

    private val androidNs = "http://schemas.android.com/apk/res/android"

    private fun file(relative: String): File {
        val candidates = listOf(File("src/main/$relative"), File("app/src/main/$relative"))
        return candidates.firstOrNull { it.exists() }
            ?: throw AssertionError("파일을 찾지 못했습니다: $candidates")
    }

    private fun layout(): Element {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return factory.newDocumentBuilder().parse(file("res/layout/widget_memo.xml")).documentElement
    }

    private fun Element.withId(id: String): Element? {
        val all = getElementsByTagName("*")
        for (i in 0 until all.length) {
            val e = all.item(i) as? Element ?: continue
            if (e.getAttributeNS(androidNs, "id") == "@+id/$id") return e
        }
        return null
    }

    private fun Element.dp(attr: String): Int =
        getAttributeNS(androidNs, attr).removeSuffix("dp").toInt()

    private fun refreshButtonIn(root: Element): Element =
        root.withId("widget_refresh") ?: throw AssertionError("widget_refresh 버튼이 없습니다")

    private fun isInside(node: Element, ancestor: Element): Boolean {
        var parent = node.parentNode
        while (parent != null) {
            if (parent === ancestor) return true
            parent = parent.parentNode
        }
        return false
    }

    @Test
    fun `새로고침 버튼의 터치 영역은 48dp 이상이다`() {
        val button = refreshButtonIn(layout())
        assertTrue("너비 ${button.dp("layout_width")}dp", button.dp("layout_width") >= 48)
        assertTrue("높이 ${button.dp("layout_height")}dp", button.dp("layout_height") >= 48)
    }

    @Test
    fun `새로고침 버튼은 본문과 별개의 자식 뷰다`() {
        val root = layout()
        assertEquals("widget_root", root.getAttributeNS(androidNs, "id").removePrefix("@+id/"))
        val button = refreshButtonIn(root)
        // 본문(root)은 앱 열기, `↻` 는 자기 자신의 위젯 새로고침 — 서로 다른 뷰라야 클릭이 섞이지 않는다.
        assertTrue(button !== root)
        assertTrue(isInside(button, root))
        // 화면 낭독기에서도 "위젯 새로고침"으로 읽힌다.
        assertEquals("@string/widget_refresh", button.getAttributeNS(androidNs, "contentDescription"))
    }

    @Test
    fun `배경 그림은 본문 뒤에 깔리고 손가락 입력을 가로채지 않는다`() {
        // v1.0.3: 투명도는 배경 그림(ImageView)의 알파로 준다 → 본문을 감싸는 배경 뷰가 따로 있어야 한다.
        val root = layout()
        val background = root.withId("widget_background")
            ?: throw AssertionError("widget_background 배경 그림이 없습니다")
        assertTrue("배경은 본문(root) 안에 있어야 합니다", isInside(background, root))
        // 장식용 그림이라 화면 낭독기에서 읽지 않고, 클릭도 받지 않는다(본문=앱 열기 유지).
        assertEquals("no", background.getAttributeNS(androidNs, "importantForAccessibility"))
        // 본문(머리·목록)은 배경 위의 content 안에 있다.
        val content = root.withId("widget_content")
            ?: throw AssertionError("widget_content 본문이 없습니다")
        val title = root.withId("widget_title")
            ?: throw AssertionError("widget_title 제목이 없습니다")
        assertTrue(isInside(title, content))
    }

    @Test
    fun `목록은 남는 높이를 다 쓰는 ListView 라 위젯 안에서 스크롤한다`() {
        val root = layout()
        val list = root.withId("widget_list") ?: throw AssertionError("widget_list 가 없습니다")
        assertEquals("ListView", list.tagName)
        assertEquals("남는 높이를 채우려면 0dp + weight 1 이어야 합니다", "0dp", list.getAttributeNS(androidNs, "layout_height"))
        assertEquals("1", list.getAttributeNS(androidNs, "layout_weight"))
        // 줄 사이 구분선·선택 잔상 없이 깔끔하게(메모 줄 자체가 여백을 갖는다).
        assertEquals("@null", list.getAttributeNS(androidNs, "divider"))
        assertEquals("@android:color/transparent", list.getAttributeNS(androidNs, "listSelector"))

        // 빈 안내는 ListView 의 형제여야 setEmptyView 가 자동으로 보여 줄 수 있다.
        val empty = root.withId("widget_empty") ?: throw AssertionError("widget_empty 가 없습니다")
        assertEquals("gone", empty.getAttributeNS(androidNs, "visibility"))
        assertEquals(list.parentNode, empty.parentNode)
    }

    @Test
    fun `탭은 두 줄 여덟 칸이고 머리와 여백이 WidgetLayout 계산과 같다`() {
        val root = layout()
        // 8칸(2줄×4) — RemoteViews 는 HorizontalScrollView 를 못 써서 칸을 미리 둔다.
        for (i in 1..8) {
            val slot = root.withId("widget_tab_$i") ?: throw AssertionError("widget_tab_$i 가 없습니다")
            assertEquals("28dp", slot.getAttributeNS(androidNs, "layout_height"))
            val text = root.withId("widget_tab_${i}_text")
                ?: throw AssertionError("widget_tab_${i}_text 가 없습니다")
            assertEquals("1", text.getAttributeNS(androidNs, "maxLines"))
        }
        val row2 = root.withId("widget_tabs_row2") ?: throw AssertionError("widget_tabs_row2 가 없습니다")
        assertEquals("gone", row2.getAttributeNS(androidNs, "visibility"))
        // 머리 높이·여백은 WidgetLayout 의 상수(48dp 머리, 위 4 + 아래 8)와 같아야 한다.
        val header = root.withId("widget_header") ?: throw AssertionError("widget_header 가 없습니다")
        assertEquals("48dp", header.getAttributeNS(androidNs, "layout_height"))
        val content = root.withId("widget_content")!!
        assertEquals("4dp", content.getAttributeNS(androidNs, "paddingTop"))
        assertEquals("8dp", content.getAttributeNS(androidNs, "paddingBottom"))
        // 가장 작은 위젯 높이(110dp)에서는 탭 한 줄만 편다.
        assertTrue(WidgetLayout.plan(110).tabSlots == 4)
        assertTrue(WidgetLayout.plan(0).tabSlots == 8)
    }

    @Test
    fun `목록 서비스는 BIND_REMOTEVIEWS 로만 열린다`() {
        val manifest = file("AndroidManifest.xml").readText()
        assertTrue("MemoWidgetService 선언이 없습니다", manifest.contains("android:name=\".widget.MemoWidgetService\""))
        assertTrue(
            "BIND_REMOTEVIEWS 권한이 없으면 런처가 목록을 그리지 못합니다",
            manifest.contains("android:permission=\"android.permission.BIND_REMOTEVIEWS\""),
        )
        assertTrue("서비스는 밖으로 열지 않습니다", manifest.contains("android:exported=\"false\""))
    }

    @Test
    fun `Provider 가 위젯마다 다른 어댑터와 빈 화면 템플릿을 건다`() {
        val source = file("java/com/memomanager/memo/widget/MemoWidgetProvider.kt")
            .readText()
            .filterNot { it.isWhitespace() }
        assertTrue(source.contains("setRemoteAdapter(R.id.widget_list,adapter(context,appWidgetId))"))
        assertTrue(source.contains("setEmptyView(R.id.widget_list,R.id.widget_empty)"))
        assertTrue(source.contains("setPendingIntentTemplate(R.id.widget_list,itemTemplate(context))"))
        // 목록 데이터도 함께 새로 고쳐야 앱에서 고친 메모가 위젯에 바로 나온다.
        assertTrue(source.contains("notifyAppWidgetViewDataChanged(appWidgetId,R.id.widget_list)"))
        // 위젯마다 다른 어댑터 인텐트(id + data)라 서로의 목록을 덮어쓰지 않는다.
        assertTrue(source.contains("EXTRA_APPWIDGET_ID,appWidgetId"))
        assertTrue(source.contains("\"memo-widget://list/\$appWidgetId\""))
    }
}
