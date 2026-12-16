package com.calendarmanager.calendar.widget

import com.calendarmanager.calendar.core.MonthHeader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 위젯 레이아웃 검증 — v1.2.8 `+`(새 일정) 버튼.
 *
 * 단위 테스트는 안드로이드 뷰를 띄울 수 없으므로, **레이아웃 XML 을 직접 읽어** 시안의 순서·크기·가중치가
 * [MonthHeader] 의 계산값과 같은지 대조한다. 값이 어긋나면 홈 화면에서는 “좌우 여백이 같다”가 깨지므로
 * (여백 균등은 `[5]` 44dp 칸 + `↻` 4dp 안쪽 여백에서 나온다) 여기서 함께 고정한다.
 */
class WidgetMonthLayoutTest {

    private val layout: Element by lazy { parse("src/main/res/layout/widget_month.xml") }

    private fun parse(relative: String): Element {
        val candidates = listOf(
            File(relative),
            File(System.getProperty("user.dir") ?: ".", relative),
            File(System.getProperty("user.dir") ?: ".", "app/$relative"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("레이아웃 파일을 찾지 못했어요: $relative (user.dir=${System.getProperty("user.dir")})")
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return factory.newDocumentBuilder().parse(file).documentElement
    }

    private fun Element.child(id: String): Element? {
        val nodes = getElementsByTagName("*")
        for (i in 0 until nodes.length) {
            val node = nodes.item(i) as? Element ?: continue
            if (node.attribute("id") == "@+id/$id" || node.attribute("id") == "@id/$id") return node
        }
        return null
    }

    private fun Element.attribute(name: String): String? =
        getAttributeNS(ANDROID_NS, name).ifEmpty { null }

    /** 상단 줄 바로 아래 자식들을 문서 순서대로. */
    private fun children(element: Element): List<Element> {
        val list = mutableListOf<Element>()
        val nodes = element.childNodes
        for (i in 0 until nodes.length) {
            (nodes.item(i) as? Element)?.let { list.add(it) }
        }
        return list
    }

    private fun idOf(element: Element): String =
        element.attribute("id")?.removePrefix("@+id/")?.removePrefix("@id/") ?: ""

    @Test
    fun `상단 줄은 여섯 칸이 시안 순서대로 놓인다`() {
        val header = layout.child("month_header")
        assertNotNull("month_header 가 있어야 해요", header)
        val ids = children(header!!).map { idOf(it) }
        assertEquals(
            listOf("month_prev", "month_label", "month_next", "month_today", "month_add", "month_refresh"),
            ids,
        )
    }

    /**
     * 레이아웃의 가중치가 [MonthHeader] 계산값과 **한 글자도 어긋나지 않아야** 한다.
     *
     * (Kotlin 쪽만 바꾸고 XML 을 그대로 두면 홈 화면 비율이 계산과 달라져 `+` 여백이 어긋난다 — 실제로 한 번 놓쳤던 자리다.)
     */
    @Test
    fun `가중치가 MonthHeader 계산값과 같다`() {
        fun weight(id: String): Float {
            val value = layout.child(id)?.attribute("layout_weight")?.toFloat()
            assertNotNull("$id 에 layout_weight 가 있어야 해요", value)
            return value!!
        }
        assertEquals(MonthHeader.PREV_WEIGHT, weight("month_prev"), 0.001f)
        assertEquals(MonthHeader.LABEL_WEIGHT, weight("month_label"), 0.001f)
        assertEquals(MonthHeader.NEXT_WEIGHT, weight("month_next"), 0.001f)
        assertEquals(MonthHeader.PLUS_WEIGHT, weight("month_add"), 0.001f)
        assertEquals(MonthHeader.REFRESH_WEIGHT, weight("month_refresh"), 0.001f)
        // 여섯 칸의 합이 MonthHeader 의 가중치 합과 같다(`오늘` 은 고정 폭이라 가중치가 없다).
        val sum = weight("month_prev") + weight("month_label") + weight("month_next") +
            weight("month_add") + weight("month_refresh")
        assertEquals(MonthHeader.TOTAL_WEIGHT, sum, 0.001f)
    }

    @Test
    fun `더하기 버튼은 오늘과 새로고침 사이에 가중치 1_4 로 놓인다`() {
        val add = layout.child("month_add")
        assertNotNull("month_add 가 있어야 해요", add)
        assertEquals("0dp", add!!.attribute("layout_width"))
        assertEquals("66dp", add.attribute("layout_height"))
        assertEquals(MonthHeader.PLUS_WEIGHT.toString(), add.attribute("layout_weight"))
        // 배경 없는 깔끔한 아이콘 — 누를 때 네모 바탕이 생기지 않는다.
        assertEquals("@android:color/transparent", add.attribute("background"))
        assertEquals("@string/widget_add_event", add.attribute("contentDescription"))
    }

    @Test
    fun `더하기 아이콘은 24dp 이고 칸 가운데에 있다`() {
        val add = layout.child("month_add")!!
        val children = children(add)
        assertEquals("아이콘 하나만 둔다", 1, children.size)
        val icon = children.first()
        assertEquals("month_add_icon", idOf(icon))
        assertEquals("@drawable/ic_widget_add", icon.attribute("src"))
        assertEquals("${MonthHeader.PLUS_ICON_DP.toInt()}dp", icon.attribute("layout_width"))
        assertEquals("${MonthHeader.PLUS_ICON_DP.toInt()}dp", icon.attribute("layout_height"))
        assertEquals("center", icon.attribute("layout_gravity"))
        // 아이콘 자체는 장식 — 읽어 줄 설명은 칸(month_add)에 있다.
        assertEquals("no", icon.attribute("importantForAccessibility"))
    }

    @Test
    fun `오늘 칸은 테두리 36dp 를 담는 고정 44dp 이고 가중치가 없다`() {
        val today = layout.child("month_today")!!
        assertEquals("${MonthHeader.TODAY_CELL_DP.toInt()}dp", today.attribute("layout_width"))
        assertNull("가중치를 두면 폭에 따라 여백이 어긋난다", today.attribute("layout_weight"))
        val box = layout.child("month_today_box")!!
        assertEquals("${MonthHeader.TODAY_BOX_DP.toInt()}dp", box.attribute("layout_width"))
        assertEquals("${MonthHeader.TODAY_BOX_HEIGHT_DP.toInt()}dp", box.attribute("layout_height"))
        // 두 줄이 들어가는 높이라 v1.2.10 의 정사각형(36×36)보다 높다 — 그래도 상단 줄(66dp) 안에 들어간다.
        assertTrue(
            "상자 높이 ${MonthHeader.TODAY_BOX_HEIGHT_DP}dp < 줄 ${MonthHeader.ROW_HEIGHT_DP}dp",
            MonthHeader.TODAY_BOX_HEIGHT_DP < MonthHeader.ROW_HEIGHT_DP,
        )
    }

    /** v1.2.11 — 상자 안이 **위 작은 `오늘` + 아래 큰 숫자** 두 줄이고, 채움색(분홍 바탕)은 없다. */
    @Test
    fun `오늘 상자는 오늘 글씨와 숫자 두 줄이고 바탕을 채우지 않는다`() {
        val today = layout.child("month_today")!!
        // 칸 자체도 투명하다 — 위젯 배경·투명도가 그대로 비친다.
        val todayBg = today.attribute("background")
        assertTrue("오늘 칸 바탕: $todayBg", todayBg == null || todayBg == "@android:color/transparent")

        val label = layout.child("month_today_label")
        val number = layout.child("month_today_text")
        assertNotNull("month_today_label 이 있어야 해요", label)
        assertNotNull("month_today_text 가 있어야 해요", number)
        // 위 줄은 문자열 자원 `오늘` — 하드코딩하지 않는다.
        assertEquals("@string/widget_today_button", label!!.attribute("text"))
        assertEquals("1", label.attribute("maxLines"))
        assertEquals("center", label.attribute("gravity"))
        assertEquals("1", number!!.attribute("maxLines"))
        assertEquals("center", number.attribute("gravity"))
        // 두 글자는 장식 — 읽어 줄 설명은 칸(month_today)에 있다.
        assertEquals("@string/widget_today_button_description", today.attribute("contentDescription"))

        // 두 줄을 담는 세로 LinearLayout 이 상자 위에 놓인다(문서 순서: 테두리 → 두 줄).
        val boxChildren = children(today)
        assertEquals("테두리 + 두 줄 컨테이너", 2, boxChildren.size)
        assertEquals("month_today_box", idOf(boxChildren[0]))
        assertEquals("vertical", boxChildren[1].attribute("orientation"))
        assertEquals("center", boxChildren[1].attribute("gravity"))
    }

    @Test
    fun `새로고침은 칸 안쪽 4dp 에 있어 더하기 좌우 여백이 같아진다`() {
        val refresh = layout.child("month_refresh")!!
        val padding = refresh.attribute("padding")?.removeSuffix("dp")?.toFloat()
        assertNotNull("padding 이 있어야 해요", padding)
        assertEquals(MonthHeader.REFRESH_PADDING_DP, padding!!, 0.001f)
        // 가중치는 `[5]`(고정)를 뺏 나머지에서 `+` 1.4 : `↻` 1 이다.
        val weight = refresh.attribute("layout_weight")?.toFloat()
        assertNotNull("layout_weight 가 있어야 해요", weight)
        assertEquals(MonthHeader.REFRESH_WEIGHT, weight!!, 0.001f)
    }

    @Test
    fun `더하기 아이콘 파일은 24dp 벡터다`() {
        val drawable = parse("src/main/res/drawable/ic_widget_add.xml")
        assertEquals("24dp", drawable.attribute("width"))
        assertEquals("24dp", drawable.attribute("height"))
        assertTrue("`+` 획이 있어야 해요", drawable.getElementsByTagName("path").length > 0)
    }

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    }
}
