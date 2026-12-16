package com.couplediary.ourtwo

import android.webkit.JavascriptInterface
import com.couplediary.ourtwo.core.GoogleAuth
import com.couplediary.ourtwo.core.RestLink
import com.couplediary.ourtwo.widget.WidgetBridge
/**
 * 웹앱이 쓰는 작은 다리(`window.CoupleAndroid`).
 *
 * 웹앱(index.html)은 이 객체가 있을 때만 앱 기능을 쓴다(assets/android/bridge.js).
 * 모든 메서드는 웹뷰의 자바스크립트 스레드에서 불리므로, 화면·토스트는 MainActivity 가 UI 스레드로 넘겨 처리한다.
 */
class Bridge(private val activity: MainActivity) {

    /** 홈 화면 월간 위젯 — 페이지의 자료 사본을 앱 저장소에 두고 위젯을 다시 그린다. */
    private val widget = WidgetBridge(activity)

    @JavascriptInterface
    fun appVersion(): String = BuildConfig.VERSION_NAME

    /* ---------------- v1.1.8 · 기기 ID / v1.1.11 · FCM 알림 ---------------- */

    /** 웹앱과 **같은** 기기 고유 ID — WebView 저장소와 이 값이 하나로 맞춰진다. */
    @JavascriptInterface
    fun deviceId(): String = activity.deviceId()

    @JavascriptInterface
    fun deviceName(): String = activity.deviceName()

    /** 설정 카드가 보여 줄 알림 상태(`enabled`·`permission`·`lastCheck` …). */
    @JavascriptInterface
    fun notifyState(): String = activity.notifyStateJson()

    /** 알림 켜기/끄기 — WorkManager 없이 FCM 토큰만 등록/중지한다. 적용된 상태를 돌려준다. */
    @JavascriptInterface
    fun setUpdateNotify(enabled: Boolean): String = activity.setUpdateNotify(enabled)

    /** Android 13+ 알림 권한을 물어본다(이미 허용·거부면 아무 것도 하지 않는다). */
    @JavascriptInterface
    fun requestNotifyPermission() = activity.requestNotifyPermission()

    @JavascriptInterface
    fun webUrl(): String = RestLink.WEB_URL

    @JavascriptInterface
    fun redirectUri(): String = GoogleAuth.REDIRECT_URI

    /** 'Google 연결' — 기본 브라우저로 승인 화면을 연다(자동으로 열지 않는다). */
    @JavascriptInterface
    fun startGoogleAuth(clientId: String?, scope: String?) {
        activity.startGoogleAuthFromWeb(clientId, scope)
    }

    /**
     * v1.1.12 · 웹앱이 만든 Authorization Code Flow 주소(PKCE 포함)를 그대로 열고,
     * 돌어온 `?code=…&state=…` 를 `CoupleDroid.onAuthCode` 로 넘긴다.
     * 코드 교환(code → token)은 웹앱 → Edge Function 이 한다(앱에 client_secret 이 없다).
     */
    @JavascriptInterface
    fun startGoogleAuthUrl(url: String?, state: String?) {
        activity.startGoogleAuthWithUrl(url, state)
    }

    /** v1.1.12 · 웹앱이 Edge Function 에서 받은 Access Token 을 앱 저장소에도 넣어 준다(썸네일·저장용). */
    @JavascriptInterface
    fun saveDriveToken(json: String?) {
        activity.saveDriveTokenFromWeb(json)
    }

    /** 라이트박스의 사진 저장 — 앱이 토큰을 달아 받아 Pictures/우리 둘 에 넣는다. */
    @JavascriptInterface
    fun downloadDriveFile(fileId: String?, name: String?) {
        activity.downloadDriveFileFromWeb(fileId, name)
    }

    /** JSON 백업 등 blob 을 기기 저장소에 저장한다. */
    @JavascriptInterface
    fun saveDataUrl(name: String?, mime: String?, dataUrl: String?) {
        activity.saveDataUrlFromWeb(name, dataUrl)
    }

    @JavascriptInterface
    fun openWebVersion() = activity.openWebVersion()

    @JavascriptInterface
    fun copyWebLink() = activity.copyToClipboard("우리 둘 웹 주소", RestLink.WEB_URL, "웹 주소를 복사했어요")

    @JavascriptInterface
    fun copyRedirectUri() =
        activity.copyToClipboard("Google 리디렉션 주소", GoogleAuth.REDIRECT_URI, "리디렉션 주소를 복사했어요")

    /** 앱에 남아 있는 토큰(조용한 복원용). 없으면 빈 문자열. */
    @JavascriptInterface
    fun tokenJson(): String = activity.currentTokenJson()

    /**
     * 위젯이 그릴 자료(일정·분류·D-day·하트) 사본 — 웹앱이 저장할 때마다 브리지가 보낸다.
     * 바뀐 내용일 때만 위젯을 다시 그린다(같은 내용으로 다시 그리지 않는다).
     */
    @JavascriptInterface
    fun pushWidgetState(json: String?): Boolean = widget.pushState(json)

    /** 위젯 `↻` 가 서버(`couple_state`)를 읽을 때 쓸 로그인 세션 사본. 빈 문자열이면 로그아웃. */
    @JavascriptInterface
    fun pushWidgetAuth(json: String?) = widget.pushAuth(json)

    /** 설정 카드가 보여 줄 현재 위젯 모양(투명도·글자 크기·테마·글자색). */
    @JavascriptInterface
    fun widgetStyle(): String = widget.styleJson()

    /** 설정 카드에서 고른 모양을 저장하고 위젯을 바로 다시 그린다. 적용된 값을 돌려준다. */
    @JavascriptInterface
    fun setWidgetStyle(json: String?): String = widget.setStyle(json)

    /** D-day 위젯 카드가 보여 줄 현재 모양(투명도·글자 크기·테마·글자색·파스텔톤·표시할 D-day). */
    @JavascriptInterface
    fun ddayWidgetStyle(): String = widget.ddayStyleJson()

    /** D-day 위젯 모양을 저장하고 바로 다시 그린다. 적용된 값을 돌려준다. */
    @JavascriptInterface
    fun setDdayWidgetStyle(json: String?): String = widget.setDdayStyle(json)

    /**
     * 설정 카드 진단 — 지금 배경화면을 위젯이 어떻게 판정했는지.
     * `{"known":true,"dark":true,"source":"bitmap","brightness":0.04,"systemDark":false}`
     */
    @JavascriptInterface
    fun widgetEnv(): String = widget.wallpaperEnvJson()

    @JavascriptInterface
    fun toast(message: String?) = activity.showToast(message.orEmpty())
}
