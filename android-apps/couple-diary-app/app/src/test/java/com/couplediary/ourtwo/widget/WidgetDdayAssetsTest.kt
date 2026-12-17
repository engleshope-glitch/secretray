package com.couplediary.ourtwo.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * D-day 위젯의 화면·등록 파일·브리지 연결을 소스에서 확인한다.
 * 실기기 없이도 "위젯을 등록했는데 레이아웃 id 가 빠졌다" 같은 실수를 빌드에서 잡는다.
 */
class WidgetDdayAssetsTest {

    private fun main(): File {
        val candidates = listOf(File("src/main"), File("app/src/main"), File("../app/src/main"))
        return candidates.firstOrNull { it.isDirectory }
            ?: throw AssertionError("app/src/main 을 찾지 못했어요: " + File(".").absolutePath)
    }

    private fun text(path: String): String = File(main(), path).readText()

    @Test
    fun `D-day 레이아웃에 필요한 뷰가 모두 있다`() {
        val xml = text("res/layout/widget_dday.xml")
        for (id in listOf(
            "dday_root", "dday_header", "dday_title", "dday_refresh", "dday_empty",
            "dday_hero", "dday_hero_bg", "dday_hero_body", "dday_hero_emoji", "dday_hero_title", "dday_hero_pin",
            "dday_hero_pill_frame", "dday_hero_pill", "dday_hero_count", "dday_hero_date",
            "dday_row_1", "dday_row_emoji_1", "dday_row_title_1", "dday_row_date_1", "dday_row_count_1",
            "dday_row_2", "dday_row_emoji_2", "dday_row_title_2", "dday_row_date_2", "dday_row_count_2",
        )) {
            assertTrue("@id/$id 가 필요해요", xml.contains("@+id/$id"))
        }
        // 목록 줄은 처음엔 숨김, 큰 카드는 남는 높이를 다 쓴다.
        assertTrue(xml.contains("android:visibility=\"gone\""))
        assertTrue(xml.contains("android:layout_weight=\"1\""))
        // 파스텔 카드·알약 배경을 쓴다.
        assertTrue(xml.contains("@drawable/widget_dday_hero_bg"))
        assertTrue(xml.contains("@drawable/widget_dday_pill"))
    }

    @Test
    fun `D-day 위젯 등록 정보가 4x2 칸과 30분 갱신이다`() {
        val xml = text("res/xml/dday_widget_info.xml")
        assertTrue(xml.contains("android:initialLayout=\"@layout/widget_dday\""))
        assertTrue(xml.contains("android:updatePeriodMillis=\"1800000\""))
        assertTrue(xml.contains("android:targetCellWidth=\"4\""))
        assertTrue(xml.contains("android:targetCellHeight=\"2\""))
        assertTrue(xml.contains("android:resizeMode=\"horizontal|vertical\""))
        assertTrue(xml.contains("@string/widget_dday_description"))
        // 1×1 초소형까지 줄일 수 있다(40dp).
        assertTrue("1×1 최소 너비", xml.contains("android:minResizeWidth=\"40dp\""))
        assertTrue("1×1 최소 높이", xml.contains("android:minResizeHeight=\"40dp\""))
        // 기본 크기(4×2)는 그대로.
        assertTrue(xml.contains("android:minWidth=\"250dp\""))
        assertTrue(xml.contains("android:minHeight=\"120dp\""))
    }

    @Test
    fun `매니페스트에 D-day 위젯 receiver 가 등록되어 있다`() {
        val manifest = text("AndroidManifest.xml")
        assertTrue(manifest.contains("android:name=\".widget.DdayWidgetProvider\""))
        assertTrue(manifest.contains("@string/widget_dday_label"))
        assertTrue(manifest.contains("@xml/dday_widget_info"))
        // 날이 바뀌면 D-22 → D-21 처럼 숫자를 다시 그린다.
        assertTrue(manifest.contains("android.intent.action.DATE_CHANGED"))
        // 월간 위젯 receiver 도 그대로 있어야 한다(둘 다 등록).
        assertTrue(manifest.contains("android:name=\".widget.MonthWidgetProvider\""))
        assertTrue(manifest.contains("@xml/month_widget_info"))
    }

    @Test
    fun `D-day 배경 drawable 과 문자열이 있다`() {
        for (name in listOf(
            "widget_dday_bg_pastel_light_100",
            "widget_dday_bg_pastel_light_half",
            "widget_dday_bg_pastel_dark_100",
            "widget_dday_bg_pastel_dark_half",
            "widget_dday_hero_bg",
            "widget_dday_pill",
        )) {
            assertTrue("res/drawable/$name.xml 가 필요해요", File(main(), "res/drawable/$name.xml").isFile)
        }
        val strings = text("res/values/strings.xml")
        for (key in listOf(
            "widget_dday_label", "widget_dday_description", "widget_dday_header",
            "widget_dday_empty", "widget_dday_hint", "widget_dday_open", "widget_dday_pin",
            "widget_dday_hint_tiny", "widget_dday_empty_tiny",
        )) {
            assertTrue("문자열 $key", strings.contains("name=\"$key\""))
        }
    }

    @Test
    fun `D-day 프로바이더는 앱 열기와 동기화를 건다`() {
        val kt = text("java/com/couplediary/ourtwo/widget/DdayWidgetProvider.kt")
        assertTrue("새로고침", kt.contains("WidgetRefresh.ACTION_REFRESH"))
        assertTrue("앱 열기(D-day 자리)", kt.contains("EXTRA_WIDGET_DDAY"))
        assertTrue("두 위젯 함께 그리기", kt.contains("WidgetRefresh.run(app)"))
        assertTrue("날짜 바뀌면 다시 그리기", kt.contains("Intent.ACTION_DATE_CHANGED"))
        assertTrue("크기 바뀌면 다시 그리기", kt.contains("onAppWidgetOptionsChanged"))
        assertTrue("큰 숫자 알약", kt.contains("R.id.dday_hero_pill"))
        assertTrue("핀 표시", kt.contains("R.id.dday_hero_pin"))
        // 목록 2줄(3번째까지)을 매번 모든 칸에 다시 쓴다.
        assertTrue(kt.contains("R.id.dday_row_2"))
    }

    @Test
    fun `1x1 초소형 분기가 머리와 날짜를 숨기고 숫자만 남긴다`() {
        val kt = text("java/com/couplediary/ourtwo/widget/DdayWidgetProvider.kt")
        assertTrue("초소형 판정", kt.contains("WidgetDdayPlan.layout(widthDp, heightDp)"))
        assertTrue("초소형 배치", kt.contains("DdayLayout.TINY"))
        assertTrue("머리 숨기기", kt.contains("R.id.dday_header"))
        assertTrue("날짜 숨기기", kt.contains("R.id.dday_hero_date"))
        assertTrue("초소형 제목 줄이기", kt.contains("WidgetDdayPlan.tinyTitle("))
        // v1.1.18 — 제목 안에 이모지를 넣었으면 옆 이모지 뷰를 숨긴다(아이콘이 두 번 나오던 버그).
        assertTrue("이모지 한 번만", kt.contains("WidgetDdayPlan.tinyEmojiViewShown(type.showEmoji, type.inlineEmoji)"))
        assertTrue("초소형은 1개만", kt.contains("if (tiny) 1 else WidgetDdayPlan.maxItems"))
        assertTrue("여백을 칸에 맞춤", kt.contains("setViewPadding"))
        assertTrue("초소형 안내", kt.contains("R.string.widget_dday_hint_tiny"))
        assertTrue("초소형 빈 상태", kt.contains("R.string.widget_dday_empty_tiny"))
        // 눌러서 앱 열기는 초소형에서도 그대로.
        assertTrue("탭 → 앱", kt.contains("R.id.dday_root, open"))

        val plan = text("java/com/couplediary/ourtwo/widget/WidgetDdayPlan.kt")
        assertTrue(plan.contains("enum class DdayLayout"))
        assertTrue(plan.contains("TINY_WIDTH_DP"))
        assertTrue(plan.contains("fun tinyLabel"))
    }

    @Test
    fun `두 위젯은 같은 사본으로 함께 다시 그려진다`() {
        val refresh = text("java/com/couplediary/ourtwo/widget/WidgetRefresh.kt")
        assertTrue(refresh.contains("MonthWidgetProvider.updateAll"))
        assertTrue(refresh.contains("DdayWidgetProvider.updateAll"))
        assertTrue(refresh.contains("DdayTinyWidgetProvider.updateAll"))
        assertTrue(refresh.contains("WidgetSync.pull"))

        // 앱에서 저장하면 브리지가 두 위젯을 함께 다시 그린다.
        val bridge = text("java/com/couplediary/ourtwo/widget/WidgetBridge.kt")
        assertTrue(bridge.contains("WidgetRefresh.updateAll(app)"))
        assertTrue(bridge.contains("fun ddayStyleJson"))
        assertTrue(bridge.contains("fun setDdayStyle"))
        // `↻` 도 두 위젯을 함께 맞춘다.
        val month = text("java/com/couplediary/ourtwo/widget/MonthWidgetProvider.kt")
        assertTrue(month.contains("WidgetRefresh.run(app)"))
    }

    @Test
    fun `브리지가 D-day 위젯 카드와 설정을 다룬다`() {
        val js = File(main(), "assets/android/bridge.js").readText()
        assertTrue("D-day 카드", js.contains("coupleDdayCard"))
        assertTrue("D-day 모양 읽기", js.contains("ddayWidgetStyle"))
        assertTrue("D-day 모양 저장", js.contains("setDdayWidgetStyle"))
        assertTrue("표시할 D-day 고르기", js.contains("dday-pick"))
        assertTrue("파스텔 고르기", js.contains("'pastel'"))
        assertTrue("앱의 D-day 목록", js.contains("ddays"))
        assertTrue("📌 고정도 사본에 담는다", js.contains("pinned: !!d.pinned"))
        assertTrue("위젯 누르면 D-day 자리로", js.contains("openDday"))
        assertTrue("카드 반복 방지", js.contains("widgetCardBusy"))

        val bridge = text("java/com/couplediary/ourtwo/Bridge.kt")
        assertTrue(bridge.contains("fun ddayWidgetStyle"))
        assertTrue(bridge.contains("fun setDdayWidgetStyle"))
        // 해시 없는 요청 — 앱의 D-day 자리로.
        assertEquals("""{"type":"dday"}""", WidgetRequests.of(dday = true))
        val activity = text("java/com/couplediary/ourtwo/MainActivity.kt")
        assertTrue(activity.contains("EXTRA_WIDGET_DDAY"))
    }

    @Test
    fun `위젯을 길게 눌러 설정으로 바로 들어간다`() {
        // appwidget-provider 마다 configure 액티비티 + reconfigurable 을 건다.
        for (name in listOf("month_widget_info.xml", "dday_widget_info.xml")) {
            val xml = text("res/xml/" + name)
            assertTrue("$name configure", xml.contains("android:configure=\"com.couplediary.ourtwo.widget."))
            assertTrue("$name reconfigurable", xml.contains("android:widgetFeatures=\"reconfigurable\""))
        }
        val manifest = text("AndroidManifest.xml")
        assertTrue(manifest.contains(".widget.MonthWidgetConfigureActivity"))
        assertTrue(manifest.contains(".widget.DdayWidgetConfigureActivity"))
        assertTrue(manifest.contains("android.appwidget.action.APPWIDGET_CONFIGURE"))

        val kt = text("java/com/couplediary/ourtwo/widget/WidgetConfigureActivity.kt")
        assertTrue("설정 카드로 보내기", kt.contains("MainActivity.EXTRA_WIDGET_SETTINGS"))
        assertTrue("새 위젯 추가를 위해 OK", kt.contains("setResult(RESULT_OK"))
        assertTrue("새 위젯을 바로 그린다", kt.contains("updateAll(applicationContext)"))

        // 앱으로 넘기는 요청 — `{\"type\":\"settings\",\"section\":\"dday\"}`.
        assertEquals("""{"type":"settings","section":"dday"}""", WidgetRequests.of(settings = "dday"))
        assertEquals("""{"type":"settings","section":"month"}""", WidgetRequests.of(settings = "MONTH"))
        assertNull("모르는 값은 무시", WidgetRequests.of(settings = "whatever"))

        val activity = text("java/com/couplediary/ourtwo/MainActivity.kt")
        assertTrue(activity.contains("EXTRA_WIDGET_SETTINGS"))
        val js = File(main(), "assets/android/bridge.js").readText()
        assertTrue("브리지가 설정 카드로 데려간다", js.contains("openWidgetSettings"))
        assertTrue("카드를 설정 맨 위에", js.contains("box.insertBefore(card, box.firstChild)"))
        assertTrue("투명도 표기", js.contains("'완전 투명'"))
        assertTrue("반투명 표기", js.contains("'반투명'"))
        assertTrue("불투명 표기", js.contains("'불투명'"))
    }

    @Test
    fun `버전은 1_1_19 versionCode 20 이다`() {
        val gradle = listOf(File("build.gradle.kts"), File("../build.gradle.kts"), File("app/build.gradle.kts"))
            .firstOrNull { it.isFile }!!.readText()
        assertTrue(gradle.contains("versionCode = 20"))
        assertTrue(gradle.contains("versionName = \"1.1.19\""))
        assertTrue(gradle.contains("minSdk = 26"))
        assertTrue(gradle.contains("targetSdk = 35"))
        assertEquals("com.couplediary.ourtwo", Regex("applicationId = \"([^\"]+)\"").find(gradle)!!.groupValues[1])
        // 웹앱 v1.1.6 를 그대로 내장하고 앱 버전만 올린다.
        assertFalse(gradle.contains("versionCode = 5"))
    }

    @Test
    fun `v1_1_19 D-day 위젯은 놓을 때 전체 설정 대신 간단한 선택 목록만 띄운다`() {
        val configure = text("java/com/couplediary/ourtwo/widget/WidgetConfigureActivity.kt")
        // 새 위젯을 놓을 때와 길게 눌러 설정할 때 고르는 창은 DdayPickerConfigureActivity 가 그린다.
        assertTrue("선택 창 기반", configure.contains("abstract class DdayPickerConfigureActivity"))
        assertTrue("4×2 위젯", configure.contains("class DdayWidgetConfigureActivity : DdayPickerConfigureActivity()"))
        assertTrue("1×1 위젯", configure.contains("class DdayTinyWidgetConfigureActivity : DdayPickerConfigureActivity()"))
        assertTrue("물어볼지 정하기", configure.contains("WidgetDdayPlan.pickPlan("))
        assertTrue("간단한 목록", configure.contains(".setItems(labels)"))
        assertTrue("목록 제목 문자열", configure.contains("R.string.widget_dday_picker_title"))
        assertTrue("고른 D-day 를 위젯 기억에 저장", configure.contains("setDdayPick(appWidgetId"))
        assertTrue("고르면 바로 RESULT_OK", configure.contains("setResult(RESULT_OK"))
        assertTrue("위젯 바로 그리기", configure.contains("DdayWidgetProvider.updateAll(app)"))
        assertTrue("1×1 도 바로 그리기", configure.contains("DdayTinyWidgetProvider.updateAll(app)"))
        // D-day 선택 창은 앱 설정 화면으로 보내지 않는다(월간 위젯만 종전처럼 설정 카드로).
        val picker = configure.substringAfter("abstract class DdayPickerConfigureActivity")
        assertFalse("D-day 는 설정 화면으로 안 간다", picker.contains("EXTRA_WIDGET_SETTINGS"))
        assertTrue("취소하면 RESULT_CANCELED", picker.contains("setResult(RESULT_CANCELED)"))

        // 위젯마다 고른 D-day 를 따로 기억한다.
        for (name in listOf("DdayWidgetProvider.kt", "DdayTinyWidgetProvider.kt")) {
            val kt = text("java/com/couplediary/ourtwo/widget/$name")
            assertTrue("$name 위젯별 선택 우선", kt.contains("pick = prefs.ddayPick(appWidgetId) ?: style.pick"))
            assertTrue("$name 지우면 기억도 지움", kt.contains("removeDdayPick"))
        }
        val prefs = text("java/com/couplediary/ourtwo/widget/CouplePrefs.kt")
        assertTrue("위젯별 저장 키", prefs.contains("\"dday_pick_\$appWidgetId\""))
        assertTrue("읽기", prefs.contains("fun ddayPick(appWidgetId: Int)"))
        assertTrue("쓰기", prefs.contains("fun setDdayPick(appWidgetId: Int, id: String)"))

        // 매니페스트: D-day 선택 창은 대화상자를 띄우므로 noHistory 를 빼 둔다.
        val manifest = text("AndroidManifest.xml")
        val ddayActivity = manifest.substringAfter("android:name=\".widget.DdayWidgetConfigureActivity\"")
            .substringBefore("/>")
        assertFalse("D-day 선택 창 noHistory 없음", ddayActivity.contains("noHistory"))
        val strings = text("res/values/strings.xml")
        assertTrue("선택 목록 제목", strings.contains("name=\"widget_dday_picker_title\""))
    }
}
