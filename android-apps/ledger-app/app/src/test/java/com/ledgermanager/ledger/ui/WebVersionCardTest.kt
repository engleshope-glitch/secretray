package com.ledgermanager.ledger.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.10 — `⚙ 설정` 의 **`🌐 웹 버전`** 카드를 고정한다.
 *
 * 실기기·에뮬레이터 없이도 소스·웹앱 자산을 직접 읽어 확인한다.
 *  1. 카드는 APK 에서만(`isNativeApp()`), `🎨 위젯 설정` **바로 아래** · `⚡ 카드 알림 자동 입력` 앞에 선다.
 *  2. 버튼은 `🌐 웹 버전으로 열기` 와 `주소 복사` 두 개이고, 각각 `web-open`·`web-link-copy` 다.
 *  3. 앱 다리는 `openWebVersion()` 이 **기본 브라우저(Intent.ACTION_VIEW)** 로 주소를 열고,
 *     `copyWebLink()` 는 클립보드에 넣은 뒤 `웹 주소를 복사했어요` 토스트를 띄운다.
 *  4. 웹앱 JS 의 `WEB_APP_URL` 과 앱의 `WEB_URL`·`PC_LINK` 가 같은 주소다.
 *  5. 버전은 `versionCode 15` · `versionName "1.0.14"` 이다.
 *
 * v1.0.11 — 내역 줄 배지(`할부 1/2` 등)의 크기가 다른 배지와 같도록 `.inst` 이름 충돌을 없앤 상태도
 * 여기서 함께 고정한다(`배지 규격은 한 곳에서 정하고 할부 카드와 이름이 겹치지 않는다`).
 *
 * 카드가 브라우저에도 뜨거나, 버튼이 WebView 안에서 열리도록(ACTION_VIEW 가 아니게) 바뀌면 여기서 실패한다.
 */
class WebVersionCardTest {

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

    private fun appGradle(): File {
        val candidates = listOf(
            File("build.gradle.kts"),
            File("app/build.gradle.kts"),
            File("../app/build.gradle.kts"),
        )
        return candidates.firstOrNull { it.exists() && it.readText().contains("versionCode") }
            ?: throw AssertionError("app 모듈의 build.gradle.kts 를 찾지 못했습니다: $candidates")
    }

    private val url = "https://engleshope-glitch.github.io/ledger/"
    private val htmlPath = "assets/www/index.html"
    private val mainPath = "java/com/ledgermanager/ledger/MainActivity.kt"

    @Test
    fun `웹 버전 카드는 앱에서만 위젯 설정 바로 아래에 있다`() {
        val html = compact(text(htmlPath))

        val settingsStart = html.indexOf("functionsettingsHtml(){")
        assertTrue("설정 화면 함수를 찾지 못했습니다", settingsStart > 0)
        val settingsBody = html.substring(settingsStart, settingsStart + 4000)

        val widgetCall = settingsBody.indexOf("widgetStyleCardHtml()")
        val webCall = settingsBody.indexOf("webVersionCardHtml()")
        val alertCall = settingsBody.indexOf("nativeCardHtml()")
        assertTrue("설정 화면이 웹 버전 카드를 그리지 않습니다", webCall > 0)
        assertTrue("웹 버전 카드는 🎨 위젯 설정보다 아래(뒤)에 있어야 합니다", widgetCall < webCall)
        assertTrue("웹 버전 카드는 ⚡ 카드 알림 카드보다 위에 있어야 합니다", webCall < alertCall)
        // 위젯 설정 바로 아래 — 사이에 다른 카드가 끼지 않는다.
        val between = settingsBody.substring(widgetCall + "widgetStyleCardHtml()".length, webCall)
        assertFalse("위젯 설정과 웹 버전 사이에 다른 카드가 끼어 있습니다: $between",
            between.contains("Card") || between.contains("card") || between.contains("Html"))

        val cardStart = html.indexOf("functionwebVersionCardHtml(){")
        assertTrue("웹 버전 카드 함수를 찾지 못했습니다", cardStart > 0)
        val cardBody = html.substring(cardStart, cardStart + 1200)
        assertTrue("카드는 앱에서만 떠야 합니다", cardBody.contains("if(!isNativeApp())return'';"))
        assertTrue("카드 id", cardBody.contains("webVersionCard"))
        assertTrue("제목", cardBody.contains("🌐웹버전"))
        assertTrue("웹 버전으로 열기 버튼", cardBody.contains("data-action=\"web-open\""))
        assertTrue("주소 복사 버튼", cardBody.contains("data-action=\"web-link-copy\""))
        assertTrue("주소를 카드에 보여 줍니다", cardBody.contains("esc(WEB_APP_URL)"))

        // 클릭하면 앱 다리를 부른다.
        assertTrue("web-open 처리", html.contains("case'web-open':try{LedgerAndroid.openWebVersion();}catch(e){}break;"))
        assertTrue("web-link-copy 처리",
            html.contains("case'web-link-copy':try{LedgerAndroid.copyWebLink();}catch(e){}break;"))
    }

    @Test
    fun `앱 다리는 기본 브라우저로 열고 주소를 복사한다`() {
        val main = compact(text(mainPath))

        val openStart = main.indexOf("funopenWebVersion(){")
        assertTrue("openWebVersion() 이 없습니다", openStart > 0)
        val openBody = main.substring(openStart, openStart + 400)
        assertTrue("브라우저는 Intent.ACTION_VIEW 로 열어야 합니다",
            openBody.contains("Intent(Intent.ACTION_VIEW,Uri.parse(WEB_URL))"))
        assertFalse("WebView 에 주소를 loadUrl 하면 안 됩니다", openBody.contains("loadUrl"))

        val copyStart = main.indexOf("funcopyWebLink(){")
        assertTrue("copyWebLink() 가 없습니다", copyStart > 0)
        val copyBody = main.substring(copyStart, copyStart + 400)
        assertTrue("클립보드 복사", copyBody.contains("CLIPBOARD_SERVICE") && copyBody.contains("setPrimaryClip"))
        assertTrue("복사한 주소는 웹 주소여야 합니다", copyBody.contains("WEB_URL"))
        assertTrue("토스트 안내", copyBody.contains("Toast.makeText(this@MainActivity,\"웹주소를복사했어요\""))
        assertFalse("PC 링크 문구가 섞이면 안 됩니다", copyBody.contains("PC용링크"))

        // 주소는 한 곳(PC_LINK)에서 온다 — 웹앱 JS 상수와도 같다.
        assertTrue("WEB_URL 은 PC_LINK 와 같아야 합니다", main.contains("constvalWEB_URL=PC_LINK"))
        assertTrue("MainActivity 에 배포 주소", text(mainPath).contains("const val PC_LINK = \"$url\""))
        assertTrue("웹앱 JS 상수", text(htmlPath).contains("var WEB_APP_URL = '$url';"))
    }

    @Test
    fun `버전은 1_0_23`() {
        val source = appGradle().readText()
        assertTrue("versionCode 24", source.contains("versionCode = 24"))
        assertTrue("versionName 1.0.23", source.contains("versionName = \"1.0.23\""))
        // 웹 자산도 v2.46(구독·고정지출 카드 중복 건너뛰기)로 올라갔다.
        assertTrue("웹앱 버전", text(htmlPath).contains("var APP_VERSION = '2.46';"))
        assertTrue("서비스 워커 캐시", text("assets/www/sw.js").contains("const CACHE = 'ledger-v2.46';"))
    }

    /**
     * v1.0.23 — 가계부 웹앱 **v2.46 구독·고정지출 카드 중복 건너뛰기**가 앱 자산에 그대로 들어 있는지 고정한다.
     * (활성 구독·고정지출과 같은 결산 주기·금액·이름/별칭/키워드가 겹치면 내역에 넣지 않고 건너뛴다)
     */
    @Test
    fun `웹앱에 v2_46 구독·고정지출 카드 중복 건너뛰기가 들어 있다`() {
        val html = text(htmlPath)
        assertTrue("한/영 별칭 묶음", html.contains("var CARD_RECURRING_ALIAS_GROUPS = ["))
        assertTrue("정기 항목 겹침 판정", html.contains("function cardAlertRecurringMatch(p, e, data){"))
        assertTrue("결산 주기·정기 포함 확인", html.contains("if (!recurringInCycle(data, key, e.date)) return null;"))
        assertTrue("건너뜀 사유", html.contains("skipReason:'recurring'"))
        assertTrue("매칭 키워드 필드", html.contains("item.matchKeywords"))
        assertTrue("매칭 키워드 입력칸", html.contains("카드 알림 매칭 키워드 (쉼표 구분)"))
        assertTrue("토스트·파서 테스트 안내", html.contains("구독·고정지출 중복으로 건너뜀"))
        assertTrue("비활성 항목 제외", html.contains("if (!it || it.active === false) continue;"))
    }

    /**
     * v1.0.22 — 가계부 웹앱 **v2.45 토큰 만료·오프라인 상태 구분**이 앱 자산에 그대로 들어 있는지 고정한다.
     * (401·403·갱신 실패는 '재로그인 필요' 경고, 실제 오프라인만 '오프라인 대기')
     */
    @Test
    fun `웹앱에 v2_45 토큰 만료 상태 구분이 들어 있다`() {
        val html = text(htmlPath)
        assertTrue("SYNC_LABEL auth", html.contains("auth:'재로그인 필요'"))
        assertTrue("토큰 만료 판정", html.contains("function isAuthFailure(res){"))
        assertTrue("401·403 구분", html.contains("res.auth || res.status === 401 || res.status === 403"))
        assertTrue("auth 상태 설정", html.contains("setStatus('auth')"))
        assertTrue("실시간 재연결 중단", html.contains("setStatus('auth'); stopRealtime();"))
        assertTrue("auth 배지 경고", html.contains("if (st === 'auth') return SYNC_LABEL.auth;"))
        assertTrue("재로그인 안내 토스트", html.contains("로그인이 만료됐어요 · 설정에서 다시 로그인해 주세요"))
        assertTrue("리프레시 토큰 단일 갱신 큐", html.contains("var refreshWaiters = null;") && html.contains("if (refreshing){ refreshWaiters.push(cb); return; }"))
    }

    /**
     * v1.0.20 — 가계부 웹앱 **v2.42 1차 정렬 다듬기**가 앱 자산에 그대로 들어 있는지 고정한다.
     * (좌우 16px 기준선 · 카드 패딩 16/20px · .card-h 가운데 정렬 · icon-btn.xs 40px)
     * v1.0.21 — `--muted` 가 대비 보정으로 #576270(v2.44)이 됐다.
     */
    @Test
    fun `웹앱에 v2_42 1차 정렬 다듬기가 들어 있다`() {
        val html = text(htmlPath)
        assertTrue("라이트 보조 글자색 #576270(v2.44 대비 보정)", html.contains("--muted:#576270"))
        assertTrue("카드 패딩 16px", html.contains(".card{background:var(--card);border:1px solid var(--card-line);border-radius:var(--radius);padding:16px"))
        assertTrue("PC 카드 패딩 20px", html.contains(".card{padding:20px}"))
        assertTrue("card-h 가운데 정렬", html.contains(".card-h{display:flex;align-items:center;justify-content:space-between"))
        assertTrue("icon-btn.xs 40px", html.contains(".icon-btn.xs{width:40px;height:40px;border-radius:12px"))
    }

    /**
     * v1.0.21 — 가계부 웹앱 **v2.44 Pretendard 자체 호스팅 · 화면 테마(자동/라이트/다크)** 가
     * 앱 자산에 그대로 들어 있고, 앱 다리가 상태바·내비게이션 바를 웹 테마에 맞추는지 고정한다.
     */
    @Test
    fun `웹앱에 v2_44 Pretendard와 화면 테마가 들어 있다`() {
        val html = text(htmlPath)
        // Pretendard Variable 자체 호스팅 — CSS 와 woff2 조각(92개), @font-face
        assertTrue("폰트 CSS 링크", html.contains("<link rel=\"stylesheet\" href=\"./fonts/pretendard-variable.css\">"))
        val fontCss = find("assets/www/fonts/pretendard-variable.css").readText()
        assertTrue("@font-face Pretendard Variable", fontCss.contains("font-family: 'Pretendard Variable'"))
        assertTrue("가변 굵기 45 920", fontCss.contains("font-weight: 45 920"))
        assertTrue("font-display swap", fontCss.contains("font-display: swap"))
        val woff = find("assets/www/fonts").listFiles()?.count { it.name.endsWith(".woff2") } ?: 0
        assertTrue("woff2 조각 92개(실제 $woff)", woff == 92)
        assertTrue("sw 가 폰트 CSS 를 미리 받는다", text("assets/www/sw.js").contains("'./fonts/pretendard-variable.css'"))
        // 화면 테마 — html[data-theme], 설정 › 🎨 화면 테마, localStorage, 브리지
        assertTrue("data-theme 토큰", html.contains("html[data-theme=\"dark\"]{"))
        assertTrue("테마 저장 키", html.contains("jinhyun.ledger.theme.v1"))
        assertTrue("설정 테마 카드", html.contains("id=\"themeSeg\"") && html.contains("data-action=\"theme-set\""))
        assertTrue("자동/라이트/다크", html.contains("opt('auto', '자동')") && html.contains("opt('light', '라이트')") && html.contains("opt('dark', '다크')"))
        assertTrue("테마 적용 함수", html.contains("function applyTheme(mode, persist)"))
        assertTrue("APK 브리지 호출", html.contains("LedgerAndroid.setTheme(dark ? 'dark' : 'light')"))
        // 대비 보정 · 탭바 강조
        assertTrue("라이트 --line #E5E8EB", html.contains("--line:#E5E8EB"))
        assertTrue("다크 muted #9AA4B2", html.contains("--muted:#9AA4B2"))
        assertTrue("가운데 ＋ 기록 강조", html.contains("data-tab=\"input\" class=\"tab-add\"") && html.contains(".tabbar .tab-plus{"))

        // 네이티브 — setTheme 브리지 · 상태바 아이콘·배경
        val main = text(mainPath)
        assertTrue("setTheme 브리지", main.contains("fun setTheme(mode: String?)"))
        assertTrue("상태바 아이콘을 웹 테마에 맞춘다", main.contains("isAppearanceLightStatusBars = !dark"))
        assertTrue("내비게이션 바 아이콘도", main.contains("isAppearanceLightNavigationBars = !dark"))
        assertTrue("다크 배경 색", main.contains("R.color.app_bg_dark"))
        val colors = text("res/values/colors.xml")
        assertTrue("app_bg_dark #0F1115", colors.contains("<color name=\"app_bg_dark\">#0F1115</color>"))
    }

    /**
     * v1.0.19 — 가계부 웹앱 **v2.41 실시간 WebSocket 동기화**가 앱 자산에 그대로 들어 있는지 고정한다.
     * (WebSocket 구독·자기 메아리 무시·online 즉시 재연결 마커)
     */
    @Test
    fun `웹앱에 v2_41 실시간 WebSocket 동기화가 들어 있다`() {
        val html = text(htmlPath)
        assertTrue("WebSocket 주소", html.contains("/realtime/v1/websocket?apikey="))
        assertTrue("phx_join", html.contains("event: 'phx_join'"))
        assertTrue("postgres_changes", html.contains("postgres_changes"))
        assertTrue("자기 메아리 무시", html.contains("updated_at"))
        assertTrue("online 즉시 재연결", html.contains("window.addEventListener('online'"))
    }

    /**
     * v1.0.11 — 내역 줄의 배지(`충동구매`·`할부 2개월`·`할부 1/2`·`고정`·`구독`)가 모두 같은 크기여야 한다.
     *
     * 예전에는 할부 **카드**가 `.inst` 를 쓰고 배지도 `.badge.inst` 를 써서, 뒤에 오는
     * `.inst{padding:15px;border-radius:18px}` 가 배지의 패딩·모서리를 덮어써 `할부 1/2` 만 커졌다.
     * 카드를 `.inst-card` 로 옮기고, 배지 크기는 `.badge` 한 곳에서만 정하는 상태를 고정한다.
     */
    @Test
    fun `배지 규격은 한 곳에서 정하고 할부 카드와 이름이 겹치지 않는다`() {
        val raw = text(htmlPath)
        val html = compact(raw)

        // (1) 배지 크기 — 기본 규칙 한 곳
        val badgeStart = html.indexOf(".badge{display:inline-flex;align-items:center;gap:3px;")
        assertTrue("`.badge` 기본 규칙을 찾지 못했습니다", badgeStart > 0)
        val badgeRule = html.substring(badgeStart, badgeStart + 400)
        listOf(
            "font-size:10.5px", "font-weight:700", "padding:3px8px", "border-radius:999px",
            "line-height:1.45", "border:0"
        ).forEach { assertTrue("배지 규칙에 $it 이 없습니다", badgeRule.contains(it)) }

        // (2) 할부 카드는 `.inst-card` — `.inst` 라는 이름은 배지만 쓴다
        // v1.0.20(웹 v2.42) — 카드 패딩 16px 통일에 맞춰 15px → 16px
        assertTrue("할부 카드 규칙(.inst-card)이 없습니다",
            html.contains(".inst-card{border:1pxsolidvar(--card-line);border-radius:18px;padding:16px"))
        assertFalse("`.inst{` 규칙이 남아 있으면 배지가 다시 커집니다",
            Regex("(?m)^\\.inst\\{").containsMatchIn(raw))
        assertFalse("할부 카드가 다시 `.inst` 클래스를 쓰면 안 됩니다", html.contains("class=\"inst'+"))
        assertTrue("할부 카드는 `.inst-card` 로 그려야 합니다", html.contains("class=\"inst-card'+"))
        assertTrue("할부 회차 배지는 `.badge.inst`", raw.contains("<span class=\"badge inst\">할부 ")
            || raw.contains("'<span class=\"badge inst\">할부 ' +"))
        assertTrue("할부 배지 색 규칙", html.contains(".badge.inst{background:"))

        // (3) 배지 수정자는 색만 바꾼다 — 다른 크기·패딩을 정하는 수정자가 없어야 한다
        listOf("warn", "ok", "grey", "transfer", "debit", "fixed", "sub", "inst", "need", "impulse").forEach { name ->
            val start = html.indexOf(".badge.$name{")
            assertTrue("`.badge.$name` 색 규칙이 없습니다", start > 0)
            val rule = html.substring(start, html.indexOf("}", start))
            listOf("padding", "border-radius", "font-size", "line-height", "height").forEach {
                assertFalse("`.badge.$name` 이 $it 을 바꾸면 다른 배지와 크기가 달라집니다", rule.contains(it))
            }
        }
    }
}
