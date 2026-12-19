package com.couplediary.ourtwo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * WebView·매니페스트 설정이 v1.1.0 웹앱(이메일 로그인 + Supabase `couple_state` + Realtime)에
 * 맞는지 소스에서 확인한다. 실기기 없이도 "차단 설정이 실수로 들어가지 않았는지"를 빌드에서 잡는다.
 */
class AppConfigTest {

    private fun src(): File {
        val candidates = listOf(File("src/main"), File("app/src/main"), File("../app/src/main"))
        return candidates.firstOrNull { it.isDirectory }
            ?: throw AssertionError("app/src/main 을 찾지 못했어요: " + File(".").absolutePath)
    }

    private fun mainActivity(): String =
        File(src(), "java/com/couplediary/ourtwo/MainActivity.kt").readText()

    private fun manifest(): String = File(src(), "AndroidManifest.xml").readText()

    @Test
    fun `WebView 는 localStorage 와 https 출처를 그대로 쓴다`() {
        val code = mainActivity()
        assertTrue("domStorageEnabled 필요(localStorage 영속성)", code.contains("domStorageEnabled = true"))
        assertTrue("javaScriptEnabled 필요", code.contains("javaScriptEnabled = true"))
        assertTrue("https 자산 출처", code.contains("appassets.androidplatform.net"))
        // 혼합 콘텐츠를 허용하면 Supabase https/wss 보안이 흐려진다 — 막힌 채로 둔다.
        assertTrue("혼합 콘텐츠 차단", code.contains("MIXED_CONTENT_NEVER_ALLOW"))
        assertFalse("외부 요청을 가로채 차단하지 않는다", code.contains("MIXED_CONTENT_ALWAYS_ALLOW"))
    }

    @Test
    fun `외부 https 와 wss 통신이 열려 있다`() {
        val m = manifest()
        assertTrue("INTERNET 권한", m.contains("android.permission.INTERNET"))
        assertTrue("네트워크 상태 권한", m.contains("android.permission.ACCESS_NETWORK_STATE"))
        assertTrue("평문(http) 차단", m.contains("android:usesCleartextTraffic=\"false\""))
        // 앱이 스스로 통신을 막는 설정(도메인 허용 목록)이 없어야 Realtime wss 가 붙는다.
        assertFalse("networkSecurityConfig 로 막지 않는다", m.contains("networkSecurityConfig"))
    }

    @Test
    fun `초대 딥링크 처리가 남아 있지 않다`() {
        val m = manifest()
        assertTrue("승인 복귀 딥링크는 유지", m.contains("android:host=\"oauth\""))
        assertFalse("옛 초대 딥링크 제거", m.contains("android:host=\"join\""))
        val code = mainActivity()
        assertFalse("초대 해시 주입 제거", code.contains("loadUrl(START_URL + \"#join=\" + payload)"))
        assertFalse("초대 파싱 호출 제거", code.contains("RestLink.joinPayload"))
    }

    @Test
    fun `브리지는 웹앱 설정 카드에 붙는다`() {
        val js = File(src(), "assets/android/bridge.js").readText()
        assertTrue("앱 버전 표기", js.contains("app v1.1.25"))
        // 웹앱 설정 시트의 '홈 화면에 추가' 카드를 웹 버전·앱 정보 카드로 바꾼다.
        assertTrue("설정 카드 위치", js.contains("홈 화면에 추가"))
        assertTrue("설정 본문 id", js.contains("settingsBody"))
        assertFalse("초대 관련 문구 없음", js.contains("#join="))
        // 위젯 카드는 그 아래에 붙고, 날짜 머리의 하트(🩷/❤️)를 그대로 쓴다.
        assertTrue("월간 위젯 설정 카드", js.contains("coupleWidgetCard"))
        assertTrue("D-day 위젯 설정 카드", js.contains("coupleDdayCard"))
        assertTrue("위젯 추가 안내", js.contains("우리 둘 월간 달력"))
        assertTrue("D-day 위젯 추가 안내", js.contains("우리 둘 D-day"))
    }

    /** v1.1.13 — 앱 뒤로가기는 웹앱의 우선순위(__coupleBackStep)를 먼저 부른다(달 폴더까지 한 겹). */
    @Test
    fun `브리지 뒤로가기는 웹앱 우선순위를 먼저 부른다`() {
        val js = File(src(), "assets/android/bridge.js").readText()
        assertTrue("웹앱 우선순위 호출", js.contains("window.__coupleBackStep"))
        assertTrue(
            "웹앱이 처리하면 true 를 그대로 돌려준다(앱 종료 안 함)",
            js.contains("if (typeof window.__coupleBackStep === 'function' && window.__coupleBackStep()) return true;"),
        )
        // 안전망: 웹앱이 없거나 처리하지 못하면 예전처럼 시트를 닫는다.
        assertTrue("시트 닫기 보완", js.contains("closeSheet('settingsSheet', 'close-settings')"))
    }

    @Test
    fun `하단 탭 바가 화면 끝에 붙도록 인셋을 CSS 로 넘긴다`() {
        val code = mainActivity()
        // 평소 아래 패딩 0, 키보드가 열렸을 때만 IME 높이.
        assertTrue("키보드일 때만 아래 패딩", code.contains("Insets.bottomPadding(ime.bottom, keyboard)"))
        assertFalse("내비게이션 바만큼 항상 띄우지 않는다", code.contains("maxOf(bars.bottom, ime.bottom)"))
        // 내비게이션 바 높이를 페이지로.
        assertTrue("인셋 전달", code.contains("CoupleDroid.onInsets"))
        assertTrue("CSS px 변환", code.contains("Insets.cssPx("))

        val js = File(src(), "assets/android/bridge.js").readText()
        assertTrue("CSS 변수", js.contains("--app-bottom-inset"))
        assertTrue("px 단위로 넣는다", js.contains("px + 'px'"))
    }

    @Test
    fun `앱 버전은 v1_1_25 versionCode 26`() {
        val candidates = listOf(File("build.gradle.kts"), File("../build.gradle.kts"), File("app/build.gradle.kts"))
        val gradleFile = candidates.firstOrNull { it.isFile }
            ?: throw AssertionError("build.gradle.kts 를 찾지 못했어요: " + File(".").absolutePath)
        val gradle = gradleFile.readText()
        assertTrue("versionCode 26", gradle.contains("versionCode = 26") && !gradle.contains("versionCode = 25"))
        assertTrue("versionName 1.1.25", gradle.contains("versionName = \"1.1.25\""))
        assertTrue("패키지", gradle.contains("applicationId = \"com.couplediary.ourtwo\""))
        assertTrue("minSdk 26", gradle.contains("minSdk = 26"))
        assertTrue("targetSdk 35", gradle.contains("targetSdk = 35"))
    }

    /** v1.1.14 — 사진·영상 다중 선택이 기기 파일 선택기마다 확실히 동작하도록 보강했는지. */
    @Test
    fun `서명 비밀번호를 환경변수로도 받는다(파일에 남기지 않음)`() {
        val candidates = listOf(File("build.gradle.kts"), File("../build.gradle.kts"), File("app/build.gradle.kts"))
        val gradle = candidates.firstOrNull { it.isFile }!!.readText()
        assertTrue("금고 비밀번호 환경변수", gradle.contains("KEYSTORE_PASSWORD_COUPLE_DIARY"))
        assertTrue("키스토어 경로 환경변수", gradle.contains("COUPLE_DIARY_STORE_FILE"))
        assertTrue("키 별칭 환경변수", gradle.contains("COUPLE_DIARY_KEY_ALIAS"))
        assertTrue("keystore.properties 폴백", gradle.contains("keystoreProperties.getProperty(property)"))
    }

    @Test
    fun `다중 선택이 기기 선택기마다 동작하도록 보강됐다`() {
        val code = mainActivity()
        assertTrue("다중 선택", code.contains("EXTRA_ALLOW_MULTIPLE"))
        assertTrue("MODE_OPEN_MULTIPLE", code.contains("MODE_OPEN_MULTIPLE"))
        assertTrue("clipData 결과", code.contains("data.clipData"))
        assertTrue("단일 data 결과", code.contains("data.data?.let"))
        assertTrue("EXTRA_STREAM 결과", code.contains("Intent.EXTRA_STREAM"))
        assertTrue("중복 제거", code.contains("LinkedHashSet<Uri>"))
        assertTrue("확장자 MIME 변환", code.contains("MimeTypeMap"))
        assertTrue("GET_CONTENT 대체", code.contains("ACTION_GET_CONTENT"))
        assertTrue("accept 정리", code.contains("normalizeMimeTypes"))
        assertTrue("결과 해석", code.contains("parsePickedUris"))
        assertTrue("읽기 권한 플래그", code.contains("FLAG_GRANT_READ_URI_PERMISSION"))
    }

    @Test
    fun `v1_1_0 브리지 기능이 그대로 남아 있다`() {
        val js = File(src(), "assets/android/bridge.js").readText()
        assertTrue("Google 연결", js.contains("drive.connect = function"))
        assertTrue("사진 저장", js.contains("downloadDriveFile"))
        assertTrue("JSON 내보내기", js.contains("saveDataUrl"))
        assertTrue("뒤로 가기", js.contains("__handleCoupleBack"))
        assertTrue("리디렉션 주소 복사", js.contains("copyRedirectUri"))
        val code = mainActivity()
        assertTrue("로컬 복귀 서버", code.contains("LocalRedirectServer"))
        assertTrue("멀티 사진 선택", code.contains("EXTRA_ALLOW_MULTIPLE"))
        assertTrue("Pictures 폴더", code.contains("DIRECTORY_PICTURES"))
        assertTrue("핀치 줌", code.contains("setSupportZoom(true)"))
    }
}
