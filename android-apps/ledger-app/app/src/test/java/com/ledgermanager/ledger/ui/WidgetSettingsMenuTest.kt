package com.ledgermanager.ledger.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.8 — `🎨 위젯 설정`이 `⚡ 카드 알림 자동 입력` 설정에서 **완전히 갈라져** 독립된 메뉴가 됐는지 고정한다.
 *
 * 실기기 없이도 확인할 수 있도록 소스·매니페스트·웹앱 자산을 직접 읽어 본다.
 *  1. 카드 알림 설정 화면([SettingsScreen])에는 위젯 스타일 코드·문구가 한 줄도 남지 않는다.
 *  2. 위젯 모양 설정은 [WidgetStyleScreen] 한 곳에만 있고, 투명도·테마·글자색·미리보기를 모두 갖는다.
 *  3. 앱 다리는 `openWidgetStyleSettings()` 로 위젯 설정 화면(WidgetStyleActivity)을 **바로** 연다.
 *  4. 웹 설정 목록에서 `🎨 위젯 설정` 메뉴가 `☁️ 클라우드 동기화` 카드 **바로 아래**, `⚡ 카드 알림 자동 입력` 카드보다는 **앞**(위쪽)에 따로 서 있다.
 *
 * 나중에 누가 위젯 설정을 다시 카드 알림 화면 안으로 옮기거나 메뉴를 다른 자리로 내리면 여기서 실패한다.
 * v1.0.9 — 설정 맨 위에 있던 메뉴를 `클라우드 동기화` 바로 아래로 내렸다.
 * 비교는 공백을 모두 지운 문자열로 한다(줄바꿈·들여쓰기·문자열 안 띄어쓰기에 흔들리지 않게).
 */
class WidgetSettingsMenuTest {

    private fun find(relative: String): File {
        val candidates = listOf(File("src/main/$relative"), File("app/src/main/$relative"))
        return candidates.firstOrNull { it.exists() }
            ?: throw AssertionError("파일을 찾지 못했습니다: $candidates")
    }

    private fun text(relative: String): String = find(relative).readText()

    /** 주석까지 지운 소스 — 설명 문구에 남은 단어가 아니라 실제 코드만 본다. */
    private fun codeOnly(source: String): String =
        source.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("//[^\\n]*"), "")

    /** 코드에서 공백을 모두 지운 비교용 문자열. */
    private fun compact(source: String): String = codeOnly(source).filterNot { it.isWhitespace() }

    private val settingsPath = "java/com/ledgermanager/ledger/ui/SettingsScreen.kt"
    private val widgetPath = "java/com/ledgermanager/ledger/ui/WidgetStyleScreen.kt"

    @Test
    fun `카드 알림 설정 화면에는 위젯 스타일이 남아 있지 않다`() {
        val settings = compact(text(settingsPath))
        for (banned in listOf(
            "WidgetStyle",
            "WidgetTransparency",
            "WidgetTheme",
            "WidgetTextColor",
            "WidgetStylePreview",
            "applyWidgetStyle",
            "위젯스타일",
            "위젯설정",
            "WidgetStyleActivity",
        )) {
            assertFalse("카드 알림 설정 화면에 남아 있으면 안 됩니다: $banned", settings.contains(banned))
        }
        // 카드 알림에 관한 것과 PC 링크는 그대로다.
        assertTrue("카드 알림 스위치가 있어야 합니다", settings.contains("카드결제알림자동입력"))
        assertTrue("알림 접근 권한 버튼이 있어야 합니다", settings.contains("openNotificationAccessSettings"))
        assertTrue("최근 기록 카드가 있어야 합니다", settings.contains("최근자동인식·기록"))
    }

    @Test
    fun `위젯 모양 설정은 독립 화면 한 곳에 모여 있다`() {
        val widget = compact(text(widgetPath))
        // 투명도 0%/50%/100% · 테마 · 글자색 세 가지를 enum 그대로 그린다.
        assertTrue("배경 투명도 선택", widget.contains("WidgetTransparency.entries.forEachIndexed"))
        assertTrue("배경 테마 선택", widget.contains("WidgetTheme.entries.forEachIndexed"))
        assertTrue("글자/아이콘 색 선택", widget.contains("WidgetTextColor.entries.forEachIndexed"))
        assertTrue("미리보기", widget.contains("WidgetStylePreview(widgetStyle)"))
        // 고르면 바로 저장하고 홈 화면 위젯을 다시 그린다.
        assertTrue("스타일 저장", widget.contains("prefs.widgetStyle=style"))
        assertTrue("위젯 다시 그리기", widget.contains("QuickEntryWidgetProvider.updateAll(context)"))
        // 화면 제목도 '위젯 설정'.
        assertTrue("화면 제목", widget.contains("\"위젯설정\""))
        // 카드 알림 이야기는 이 화면으로 따라오지 않았다.
        assertFalse("카드 알림 안내가 섞이면 안 됩니다", widget.contains("카드결제"))
        assertFalse("알림 접근 권한이 섞이면 안 됩니다", widget.contains("openNotificationAccessSettings"))
    }

    @Test
    fun `앱 다리는 위젯 설정 화면을 바로 연다`() {
        val activity = text("java/com/ledgermanager/ledger/WidgetStyleActivity.kt")
        assertTrue("위젯 설정 화면을 띄워야 합니다", activity.contains("WidgetStyleScreen(onBack = { finish() })"))

        val main = compact(text("java/com/ledgermanager/ledger/MainActivity.kt"))
        assertTrue(
            "openWidgetStyleSettings() 가 위젯 설정 화면을 열지 않습니다",
            main.contains("funopenWidgetStyleSettings(){") &&
                main.contains("Intent(this@MainActivity,WidgetStyleActivity::class.java)"),
        )
        // 카드 알림 설정 화면을 위젯 스타일 위치로 스크롤하던 예전 방식은 사라졌다.
        assertFalse("옛 스크롤 extra 가 남아 있습니다", main.contains("EXTRA_WIDGET_STYLE"))

        val manifest = compact(text("AndroidManifest.xml"))
        assertTrue("매니페스트에 위젯 설정 화면 등록", manifest.contains("android:name=\".WidgetStyleActivity\""))
        assertTrue("매니페스트 화면 이름", manifest.contains("android:label=\"위젯설정\""))

        // 카드 알림 설정 화면(Activity)은 위젯 설정을 모른다.
        val settingsActivity = compact(text("java/com/ledgermanager/ledger/SettingsActivity.kt"))
        assertFalse("카드 알림 Activity 가 위젯 설정을 열면 안 됩니다", settingsActivity.contains("WidgetStyle"))
    }

    @Test
    fun `웹 설정 메뉴에서 위젯 설정이 클라우드 동기화 바로 아래에 서 있다`() {
        val html = compact(text("assets/www/index.html"))
        val settingsStart = html.indexOf("functionsettingsHtml(){")
        assertTrue("설정 화면 함수를 찾지 못했습니다", settingsStart > 0)
        val settingsBody = html.substring(settingsStart, settingsStart + 4000)

        val widgetCall = settingsBody.indexOf("widgetStyleCardHtml()")
        val alertCall = settingsBody.indexOf("nativeCardHtml()")
        val syncCall = settingsBody.indexOf("syncCardHtml()")
        val startTabCall = settingsBody.indexOf("startTabCardHtml()")
        val cycleCard = settingsBody.indexOf("결산설정")
        assertTrue("설정 화면이 위젯 설정 카드를 그리지 않습니다", widgetCall > 0)
        assertTrue("설정 화면이 카드 알림 카드를 그리지 않습니다", alertCall > 0)
        assertTrue("설정 화면이 클라우드 동기화 카드를 그리지 않습니다", syncCall > 0)
        // v1.0.9 — 설정 맨 위가 아니라 ☁️ 클라우드 동기화 **바로 아래**에 선다.
        assertTrue("위젯 설정 카드는 클라우드 동기화 카드보다 아래(뒤)에 있어야 합니다", syncCall < widgetCall)
        assertTrue("위젯 설정 카드는 카드 알림 카드보다 위에 있어야 합니다", widgetCall < alertCall)
        assertTrue("위젯 설정 카드는 시작 화면 카드보다 아래에 있어야 합니다", startTabCall < widgetCall)
        assertTrue("위젯 설정 카드는 설정 맨 위 첫 카드가 아닙니다", cycleCard < widgetCall)
        // 두 카드 사이에 다른 카드가 끼지 않는다 — '바로 아래'.
        val between = settingsBody.substring(syncCall + "syncCardHtml()".length, widgetCall)
        assertFalse("클라우드 동기화와 위젯 설정 사이에 다른 카드가 끼어 있습니다: $between",
            between.contains("Card") || between.contains("card") || between.contains("Html"))

        // 카드 전체가 눌리는 메뉴 — 예전의 '카드 안 작은 버튼'이 아니다.
        val widgetStart = html.indexOf("id=\"widgetStyleCard\"")
        val cardSnippet = html.substring(widgetStart - 120, widgetStart + 200)
        assertTrue("카드는 role=button 이어야 합니다", cardSnippet.contains("role=\"button\""))
        assertTrue("카드는 data-action 을 직접 가집니다", cardSnippet.contains("data-action=\"native-widget-settings\""))

        // 카드 알림 카드에는 위젯 안내가 남아 있지 않다.
        val alertStart = html.indexOf("id=\"cardAlertCard\"")
        val alertEnd = html.indexOf("function", alertStart + 1)
        assertTrue("카드 알림 카드를 찾지 못했습니다", alertStart > 0 && alertEnd > alertStart)
        val alertSnippet = html.substring(alertStart, alertEnd)
        assertFalse("카드 알림 카드에 '위젯'이 남아 있습니다", alertSnippet.contains("위젯"))

        // 브리지 호출 이름은 그대로 — 앱 다리(openWidgetStyleSettings)와 맞춘다.
        assertTrue(html.contains("case'native-widget-settings':"))
        assertTrue(html.contains("LedgerAndroid.openWidgetStyleSettings()"))
    }

    @Test
    fun `웹앱은 그대로 담겨 있다`() {
        // v2.28 · 할부 현재 회차 등 기존 기능이 빠지지 않았는지 크기로도 확인한다.
        val html = text("assets/www/index.html")
        val bytes = html.toByteArray(Charsets.UTF_8).size
        assertTrue("index.html 이 480KB 이상이어야 합니다: $bytes", bytes > 480_000)
        assertTrue("v2.29 에서 다친 곳 없이 490KB 근처를 유지해야 합니다: $bytes", bytes > 489_000)
        assertTrue("버전 표시가 v2.37 이어야 합니다", html.contains("var APP_VERSION = '2.37';"))
        assertTrue("할부 현재 회차 기능", html.contains("현재 회차"))
        assertTrue("시세 파일(get-quotes) 경로", html.contains("get-quotes"))
        assertTrue("시작 화면 설정", html.contains("startTabCard"))
    }
}
