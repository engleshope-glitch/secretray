package com.memomanager.memo.widget

import com.memomanager.memo.core.Memo
import com.memomanager.memo.core.MemoColor
import com.memomanager.memo.core.MemoKindDef
import com.memomanager.memo.core.MemoKinds
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * 홈 위젯의 메모 줄 — **제목이 눈에 띄게**, 제목이 없으면 본문 첫 줄,
 * 그 아래 짧은 요약, 사용자가 만든 분류는 배지로 (v1.0.7, v1.0.8 에서 ListView 줄로 이동).
 *
 * `RemoteViews` 를 실행할 수 없으므로 (1) 위젯이 쓰는 순수 함수([Memos.displayTitle] 등)의 결과와
 * (2) 목록 공장([MemoWidgetFactory])이 그 함수와 분류 목록을 실제로 쓰는지를 소스에서 확인한다.
 */
class WidgetMemoTextTest {

    private val androidNs = "http://schemas.android.com/apk/res/android"

    private fun find(relative: String): File {
        val candidates = listOf(File("src/main/$relative"), File("app/src/main/$relative"))
        return candidates.firstOrNull { it.exists() }
            ?: throw AssertionError("파일을 찾지 못했습니다: $candidates")
    }

    private fun source(relative: String): String =
        find(relative).readText().filterNot { it.isWhitespace() }

    private fun factorySource(): String =
        source("java/com/memomanager/memo/widget/MemoWidgetService.kt")

    private fun rowLayout(): Element {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return factory.newDocumentBuilder().parse(find("res/layout/widget_memo_row.xml")).documentElement
    }

    private fun Element.withId(id: String): Element? {
        val all = getElementsByTagName("*")
        for (i in 0 until all.length) {
            val e = all.item(i) as? Element ?: continue
            if (e.getAttributeNS(androidNs, "id") == "@+id/$id") return e
        }
        return null
    }

    @Test
    fun `위젯 줄은 제목을 굵게 보여 준다`() {
        val root = rowLayout()
        val title = root.withId("widget_row_title")
            ?: throw AssertionError("widget_row_title 이 없습니다")
        assertEquals("bold", title.getAttributeNS(androidNs, "textStyle"))
        assertEquals("1", title.getAttributeNS(androidNs, "maxLines"))
        // 제목이 있으면 본문이 요약으로 한 줄 더 보인다.
        val summary = root.withId("widget_row_summary")
            ?: throw AssertionError("widget_row_summary 가 없습니다")
        assertEquals("1", summary.getAttributeNS(androidNs, "maxLines"))
        assertEquals("gone", summary.getAttributeNS(androidNs, "visibility"))
        // 분류 배지는 맞춤 분류일 때만 보인다.
        val badge = root.withId("widget_row_kind")
            ?: throw AssertionError("widget_row_kind 가 없습니다")
        assertEquals("gone", badge.getAttributeNS(androidNs, "visibility"))
        // 📌 는 자리만 잡아 두고 고정 메모일 때만 보인다(줄이 흔들리지 않게).
        val pin = root.withId("widget_row_pin")
            ?: throw AssertionError("widget_row_pin 이 없습니다")
        assertEquals("invisible", pin.getAttributeNS(androidNs, "visibility"))
    }

    @Test
    fun `제목이 없으면 본문 첫 줄이 제목 자리에 온다`() {
        val legacy = Memo.ofText(
            id = "mm_1",
            text = "내일 9시 병원 예약\n보험증 챙기기",
            createdAt = "2026-12-03T00:00:00.000Z",
            updatedAt = "2026-12-03T00:00:00.000Z",
        )
        assertEquals("내일 9시 병원 예약", legacy.displayTitle)
        assertEquals("보험증 챙기기", legacy.summary)

        val titled = Memo(
            id = "mm_2",
            title = "장보기",
            body = "우유 · 계란",
            createdAt = "2026-12-03T00:00:00.000Z",
            updatedAt = "2026-12-03T00:00:00.000Z",
        )
        assertEquals("장보기", titled.displayTitle)
        assertEquals("우유 · 계란", titled.summary)
    }

    @Test
    fun `목록 줄은 제목·요약·분류 배지를 실제로 채운다`() {
        val factory = factorySource()
        assertTrue("제목 표시", factory.contains("setTextViewText(R.id.widget_row_title,memo.displayTitle)"))
        assertTrue("요약 표시", factory.contains("memo.summary.replace"))
        assertTrue("분류 목록 읽기", factory.contains("MemoKinds.visible(MemoKinds.parse(doc),all)"))
        assertTrue("맞춤 분류만 배지", factory.contains("setTextViewText(R.id.widget_row_kind,if(custom)kind.labelelse\"\")"))
        assertTrue(
            "배지 숨김 처리",
            factory.contains("setViewVisibility(R.id.widget_row_kind,if(custom)View.VISIBLEelseView.GONE)"),
        )
        assertTrue(
            "요약 숨김 처리",
            factory.contains("setViewVisibility(R.id.widget_row_summary,if(summary.isEmpty())View.GONEelseView.VISIBLE)"),
        )
        // 고정 메모만 📌 를 보이고 자리는 늘 잡아 둔다.
        assertTrue(factory.contains("if(memo.pinned)View.VISIBLEelseView.INVISIBLE"))
        assertTrue("날짜 표시", factory.contains("Memos.shortStamp(memo.createdAt)"))
    }

    @Test
    fun `목록은 그 위젯이 고른 탭만 그린다`() {
        val factory = factorySource()
        assertTrue(factory.contains("prefs.widgetTabs.filterFor(appWidgetId,kinds)"))
        assertTrue(factory.contains("Memos.filter(all,filter)"))
        // 목록 데이터를 다시 읽을 때는 스타일도 다시 읽어, 설정 변경이 줄 색·크기에 바로 닿는다.
        assertTrue(factory.contains("look=WidgetLook.of(context,prefs)"))
        assertTrue(factory.contains("overridefunonDataSetChanged()"))
    }

    @Test
    fun `분류 배지는 고른 색으로 칠한다`() {
        val factory = factorySource()
        assertTrue(
            "배지 틴트",
            factory.contains("valkindTint=kind?.let{if(custom)look.kindArgb(it.color)elselook.sub()}?:look.sub()"),
        )
        assertTrue("배지 색 적용", factory.contains("setTextColor(R.id.widget_row_kind,kindTint)"))
        // 색은 위젯 바탕(라이트·다크)에 맞춰 24색 이름표에서 고른다(v1.0.11).
        val look = source("java/com/memomanager/memo/widget/WidgetLook.kt")
        assertTrue(
            "바탕에 맞춘 색",
            look.contains("MemoPalette.accentOn(color,if(backgroundDark())WidgetStyle.DARK_BGelseWidgetStyle.LIGHT_BG)"),
        )
        assertTrue(
            "위젯 바탕 밝기",
            look.contains("funbackgroundDark():Boolean=style.backgroundIsDark(systemDark,wallpaperDark)"),
        )
    }

    @Test
    fun `사용자가 만든 분류 이름이 배지 글자로 쓰인다`() {
        val shop = MemoKindDef(id = "k_shop", name = "쇼핑", emoji = "🛒", color = MemoColor.PINK)
        val plain = MemoKindDef(id = "k_idea", name = "아이디어", color = MemoColor.SKY)
        assertEquals("🛒 쇼핑", shop.label)
        assertEquals("아이디어", plain.label)
        // 기본 분류는 배지를 달지 않는다(위젯이 깔끔하게 유지되도록).
        assertTrue(MemoKinds.defaults.none { !it.builtIn })
    }

    @Test
    fun `줄을 누르면 앱이 열리는 템플릿과 줄별 식별자가 쓰인다`() {
        val factory = factorySource()
        val provider = source("java/com/memomanager/memo/widget/MemoWidgetProvider.kt")
        assertTrue("줄 클릭 fill-in", factory.contains("setOnClickFillInIntent(R.id.widget_row_root,fillIn(memo.id))"))
        assertTrue("줄마다 메모 id", factory.contains("putExtra(MemoWidgetProvider.EXTRA_MEMO_ID,memoId)"))
        // 템플릿은 Android 12+ 에서 fill-in 을 받으려면 mutable 이어야 한다.
        assertTrue(provider.contains("PendingIntent.FLAG_MUTABLE"))
    }
}
