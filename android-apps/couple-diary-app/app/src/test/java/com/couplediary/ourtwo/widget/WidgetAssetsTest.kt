package com.couplediary.ourtwo.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 위젯 화면·등록 파일이 실제로 갖춰졌는지 소스에서 확인한다.
 * 실기기 없이도 "위젯을 등록했는데 레이아웃 id 가 빠졌다" 같은 실수를 빌드에서 잡는다.
 */
class WidgetAssetsTest {

    private fun main(): File {
        val candidates = listOf(File("src/main"), File("app/src/main"), File("../app/src/main"))
        return candidates.firstOrNull { it.isDirectory }
            ?: throw AssertionError("app/src/main 을 찾지 못했어요: " + File(".").absolutePath)
    }

    private fun text(path: String): String = File(main(), path).readText()

    @Test
    fun `위젯 레이아웃에 상단 버튼이 모두 있다`() {
        val xml = text("res/layout/widget_month.xml")
        for (id in listOf(
            "month_root", "month_header", "month_prev", "month_label", "month_next",
            "month_today", "month_today_box", "month_today_label", "month_today_text",
            "month_add", "month_add_icon", "month_refresh", "month_tabs", "month_weekdays",
            "month_weeks", "month_hint",
        )) {
            assertTrue("@id/$id 가 필요해요", xml.contains("@+id/$id"))
        }
        // `오늘` 은 투명 바탕 + 테두리 두 줄 네모(분홍 채움 없음).
        assertTrue("테두리 이미지", xml.contains("@drawable/widget_today_ring"))
        assertTrue("위 작은 오늘", xml.contains("@string/widget_today_button"))
        assertFalse("분홍 채움 없음", xml.contains("#FFF0A8BA"))
    }

    @Test
    fun `42칸과 분류 칩 12칸이 모두 있다`() {
        val xml = text("res/layout/widget_month.xml")
        for (i in 1..42) {
            assertTrue("day_$i", xml.contains("@+id/day_$i"))
            assertTrue("cell_$i", xml.contains("@+id/cell_$i"))
            assertTrue("hit_$i", xml.contains("@+id/hit_$i"))
            assertTrue("more_$i", xml.contains("@+id/more_$i"))
            for (slot in 1..2) {
                assertTrue("chip_${slot}_$i", xml.contains("@+id/chip_${slot}_$i"))
                assertTrue("chip_text_${slot}_$i", xml.contains("@+id/chip_text_${slot}_$i"))
                assertTrue("chip_bg_${slot}_$i", xml.contains("@+id/chip_bg_${slot}_$i"))
            }
        }
        for (w in 1..6) {
            assertTrue("month_week_$w", xml.contains("@+id/month_week_$w"))
            assertTrue("week_bg_$w", xml.contains("@+id/week_bg_$w"))
            assertTrue("span_image_$w", xml.contains("@+id/span_image_$w"))
        }
        for (t in 1..12) {
            assertTrue("widget_tab_$t", xml.contains("@+id/widget_tab_$t"))
            assertTrue("widget_tab_${t}_text", xml.contains("@+id/widget_tab_${t}_text"))
        }
        for (d in 1..7) {
            assertTrue("weekday_$d", xml.contains("@+id/weekday_$d"))
        }
        // 두 번째 칩 줄은 처음엔 숨김.
        assertTrue("둘째 줄 기본 숨김", xml.contains("month_tabs_row2"))
        assertTrue(xml.contains("android:visibility=\"gone\""))
    }

    @Test
    fun `위젯 id 배열은 생성 스크립트가 만든 42칸이다`() {
        val kt = text("java/com/couplediary/ourtwo/widget/WidgetIds.kt")
        assertTrue(kt.contains("const val CELLS = 42"))
        assertTrue(kt.contains("const val WEEKS = 6"))
        assertTrue(kt.contains("R.id.day_42"))
        assertTrue(kt.contains("R.id.chip_text_2_42"))
        assertTrue(kt.contains("R.id.span_image_6"))
        assertTrue(kt.contains("R.id.widget_tab_12_text"))
    }

    @Test
    fun `위젯 등록 정보가 5x5 칸과 30분 갱신이다`() {
        val xml = text("res/xml/month_widget_info.xml")
        assertTrue(xml.contains("android:initialLayout=\"@layout/widget_month\""))
        assertTrue(xml.contains("android:updatePeriodMillis=\"1800000\""))
        assertTrue(xml.contains("android:targetCellWidth=\"5\""))
        assertTrue(xml.contains("android:targetCellHeight=\"5\""))
        assertTrue(xml.contains("android:resizeMode=\"horizontal|vertical\""))
        assertTrue(xml.contains("@string/widget_month_description"))
    }

    @Test
    fun `매니페스트에 위젯 receiver 가 등록되어 있다`() {
        val manifest = text("AndroidManifest.xml")
        assertTrue(manifest.contains("android:name=\".widget.MonthWidgetProvider\""))
        assertTrue(manifest.contains("android.appwidget.action.APPWIDGET_UPDATE"))
        assertTrue(manifest.contains("android.appwidget.provider"))
        assertTrue(manifest.contains("@xml/month_widget_info"))
        // 날이 바뀌면 앱을 열지 않아도 다시 그린다.
        assertTrue(manifest.contains("android.intent.action.DATE_CHANGED"))
    }

    @Test
    fun `위젯 배경 drawable 과 아이콘이 있다`() {
        for (name in listOf(
            "widget_bg_light_100", "widget_bg_light_half", "widget_bg_dark_100", "widget_bg_dark_half",
            "widget_bg_clear", "widget_chip_bg", "widget_tab_bg", "widget_today_ring",
            "ic_widget_add", "ic_widget_refresh",
        )) {
            assertTrue("res/drawable/$name.xml 가 필요해요", File(main(), "res/drawable/$name.xml").isFile)
        }
        for (name in listOf("widget_title", "widget_sub", "widget_day")) {
            assertTrue("색 $name", text("res/values/colors.xml").contains("<color name=\"$name\">"))
            assertTrue("야간 색 $name", text("res/values-night/colors.xml").contains("<color name=\"$name\">"))
        }
    }

    @Test
    fun `위젯 문자열이 한국어로 있다`() {
        val strings = text("res/values/strings.xml")
        for (key in listOf(
            "widget_month_label", "widget_month_description", "widget_today_button",
            "widget_today_button_description", "widget_prev_month", "widget_next_month",
            "widget_open_calendar", "widget_add_event", "widget_refresh", "widget_empty_hint",
            "widget_syncing",
        )) {
            assertTrue("문자열 $key", strings.contains("name=\"$key\""))
        }
    }

    @Test
    fun `프로바이더는 버튼마다 할 일을 건다`() {
        val kt = text("java/com/couplediary/ourtwo/widget/MonthWidgetProvider.kt")
        assertTrue("이전 달", kt.contains("ACTION_PREV"))
        assertTrue("다음 달", kt.contains("ACTION_NEXT"))
        assertTrue("오늘", kt.contains("ACTION_TODAY"))
        assertTrue("새로고침", kt.contains("ACTION_REFRESH"))
        assertTrue("분류 칩", kt.contains("ACTION_SET_TAB"))
        assertTrue("새 일정", kt.contains("openAdd(context, appWidgetId)"))
        assertTrue("날짜 칸", kt.contains("openDay(context, appWidgetId, day.key, idx)"))
        assertTrue("연월 누르면 일정 탭", kt.contains("openCalendar(context, appWidgetId)"))
        // 위젯이 직접 서버를 읽어 새로 고친다(월간·D-day 두 위젯 함께).
        assertTrue(kt.contains("WidgetRefresh.run(app)"))
        // 두 비트맵(오늘 강조·막대/하트)을 매번 다시 칠한다.
        assertTrue(kt.contains("WeekPainter.background("))
        assertTrue(kt.contains("WeekPainter.strip("))
    }

    @Test
    fun `브리지가 위젯 자료를 밀고 위젯 요청을 받는다`() {
        val js = File(main(), "assets/android/bridge.js").readText()
        assertTrue("자료 밀기", js.contains("pushWidgetState"))
        assertTrue("세션 밀기", js.contains("pushWidgetAuth"))
        assertTrue("웹앱 저장 감지", js.contains("jinhyun.couple.v1"))
        assertTrue("로그인 세션 감지", js.contains("jinhyun.couple.auth.v1"))
        assertTrue("위젯 요청 처리", js.contains("onWidgetRequest"))
        assertTrue("날짜 이동", js.contains("selectDay"))
        assertTrue("새 일정 시트", js.contains("openEventModal"))
        assertTrue("모양 설정 카드", js.contains("coupleWidgetCard"))
        assertTrue("설정 반영", js.contains("setWidgetStyle"))

        val bridge = text("java/com/couplediary/ourtwo/Bridge.kt")
        assertTrue("@JavascriptInterface pushWidgetState", bridge.contains("fun pushWidgetState"))
        assertTrue("@JavascriptInterface setWidgetStyle", bridge.contains("fun setWidgetStyle"))
        assertTrue(bridge.contains("fun pushWidgetAuth"))
        assertTrue(bridge.contains("fun widgetStyle"))
    }

    @Test
    fun `분류 탭 칩은 ImageView 라 setImageAlpha 로 반투명을 줄 수 있다`() {
        val xml = text("res/layout/widget_month.xml")
        // setColorFilter 만으로는 원본 도형의 불투명 알파가 남아 흰 알약이 된다 — ImageView 여야 alpha 가 먹는다.
        for (t in 1..12) {
            val block = Regex(
                "<ImageView\\s+android:id=\"@\\+id/widget_tab_" + t + "_bg\"",
            ).find(xml)
            assertTrue("widget_tab_" + t + "_bg 는 ImageView 여야 해요", block != null)
        }
        val kt = text("java/com/couplediary/ourtwo/widget/MonthWidgetProvider.kt")
        assertTrue("칩 톤", kt.contains("WidgetColors.tabChipTone(palette.dark)"))
        assertTrue("칩 알파", kt.contains("WidgetColors.tabChipAlpha(palette.dark)"))
        assertTrue("알파 적용", kt.contains("\"setImageAlpha\""))
        // 투명 배경 + 시스템 + 자동이면 배경화면을 잰다(uiMode 만 보지 않는다).
        assertTrue("배경화면 판정", kt.contains("WidgetEnv.wallpaperProbe(context)"))
    }

    @Test
    fun `설정 카드는 배경화면 판정 근거를 보여 준다`() {
        val js = File(main(), "assets/android/bridge.js").readText()
        assertTrue("앱에 판정 요청", js.contains("A.widgetEnv()"))
        assertTrue("진단 줄", js.contains("wallpaperNote"))
        assertTrue("미리보기 톤", js.contains("previewDark(widgetStyle.theme, widgetStyle.textColor, widgetStyle.transparency)"))
        val bridge = text("java/com/couplediary/ourtwo/Bridge.kt")
        assertTrue("@JavascriptInterface widgetEnv", bridge.contains("fun widgetEnv"))
    }

    @Test
    fun `월간 위젯은 24색 ID 를 위젯 색으로 칠한다`() {
        // v1.1.10 — 웹앱 v1.1.7 이 `rose` 같은 ID 를 저장한다. 사본이 ID 를 버리지 않고,
        // 월간 위젯이 그 ID 를 대표색/다크 톤으로 풀어 칠해야 분류 색이 같아진다.
        val snapshot = text("java/com/couplediary/ourtwo/widget/WidgetSnapshot.kt")
        assertTrue("사본이 24색 ID 를 그대로 담는다", snapshot.contains("CategoryPalette.isId(s)"))
        val kt = text("java/com/couplediary/ourtwo/widget/MonthWidgetProvider.kt")
        assertTrue("분류 색 해석", kt.contains("WidgetColors.categoryColor(it.color, palette.dark)"))
        val palette = text("java/com/couplediary/ourtwo/widget/CategoryPalette.kt")
        assertTrue("팔레트 표", palette.contains("Entry(\"blue\""))
        assertTrue("마지막 색", palette.contains("Entry(\"gray\""))
    }

    @Test
    fun `버전은 1_1_20 versionCode 21 이다`() {
        val gradle = listOf(File("build.gradle.kts"), File("../build.gradle.kts"), File("app/build.gradle.kts"))
            .firstOrNull { it.isFile }!!.readText()
        assertTrue(gradle.contains("versionCode = 21"))
        assertTrue(gradle.contains("versionName = \"1.1.20\""))
        assertEquals("com.couplediary.ourtwo", Regex("applicationId = \"([^\"]+)\"").find(gradle)!!.groupValues[1])
    }
}
