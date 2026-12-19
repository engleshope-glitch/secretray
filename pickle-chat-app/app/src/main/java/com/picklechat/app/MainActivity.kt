package com.picklechat.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.picklechat.app.alarm.AlertPrefs
import com.picklechat.app.alarm.MessageNotifier
import com.picklechat.app.alarm.MessageScheduler
import com.picklechat.app.core.AlertSnapshot
import com.picklechat.app.core.AppLinks
import com.picklechat.app.core.ChatMessage
import com.picklechat.app.core.DownloadName
import com.picklechat.app.core.FilePickerMimes
import com.picklechat.app.core.ReadReceipt
import com.picklechat.app.core.WebBridgeScript
import com.picklechat.app.push.AppForeground
import com.picklechat.app.push.PushSync
import com.picklechat.app.ui.ChatSwipeRefresh
import com.picklechat.app.ui.InsetsPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * 🥒 피클 단톡방 웹앱을 앱 안의 WebView 로 띄우는 화면.
 *
 * - 배포된 그 주소(`https://engleshope-glitch.github.io/secretray/pickle-chat/`)를 그대로 연다.
 *   같은 출처라서 폰 브라우저(홈 화면에 추가)에서 쓰던 발신자 선택·마지막 화면이 그대로 이어진다.
 * - 페이지는 한 글자도 고치지 않는다. 안드로이드에만 필요한 것들을 주입 스크립트로 붙인다
 *   ([WebBridgeScript] 참고) — SQL 파일 저장, 뒤로가기로 시트 닫기, 하단 안전영역,
 *   대화 목록 맨 위 여부(당겨서 새로고침 조건), 연결 정보 시트의 '새 메시지 알림' 버튼.
 * - 앱을 닫아 둔 사이의 새 글은 서버가 FCM 푸시로 바로 밀어 주고(몇 초),
 *   푸시가 막힌 환경을 대비해 WorkManager(15분 주기)가 한 번 더 확인해 알림으로 알려 준다.
 */
class MainActivity : ComponentActivity() {

    private lateinit var root: FrameLayout
    private lateinit var swipe: ChatSwipeRefresh
    private lateinit var webView: WebView
    private lateinit var errorView: LinearLayout

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs by lazy { AlertPrefs(this) }

    private var pageReady = false
    private var pageLoading = false
    private var mainFrameError = false
    private var documentStartInstalled = false
    private var fallbackReconnectDone = false
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null

    /** 웹이 알려 준 테마(다크=true). null 이면 시스템 야간 설정을 따릅니다(v1.3.6). */
    private var webThemeDark: Boolean? = null

    /** 화면 생존 확인(핑) 번호 — 늦게 온 예전 응답을 버린다. */
    private var healthCheckSeq = 0

    /** 로딩이 끝나지 않은 채 남지 않도록 하는 감시 타이머. */
    private var loadingWatchdog: Runnable? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 첫 화면이 그려지기 전에 흰 빈 화면 대신 보여 주는 로딩 화면. */
    private var loadingView: LinearLayout? = null

    /** 페이지가 알려 준 '대화 목록이 맨 위인가'. 기본은 맨 위로 본다. */
    @Volatile
    private var feedAtTop = true

    /** 페이지에 넘긴 하단 안전영역(CSS px). -1 이면 아직 계산 전. */
    private var pageSafeAreaCss = -1

    /** Android 9 이하에서 저장 권한을 기다리는 파일. */
    private var pendingLegacySave: Pair<String, ByteArray>? = null

    /** FCM 토큰 등록을 마지막으로 시도한 시각(불필요한 반복을 줄인다). */
    @Volatile
    private var lastPushSyncAt = 0L

    private val openDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val callback = fileChooserCallback
        fileChooserCallback = null
        callback?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
    }

    private val requestWritePermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val pending = pendingLegacySave
            pendingLegacySave = null
            if (pending == null) return@registerForActivityResult
            if (granted) {
                ioScope.launch {
                    val result = runCatching { writeLegacyFile(pending.first, pending.second) }
                    onSaved(result, pending.first)
                }
            } else {
                toast("저장 권한이 없어 파일을 저장하지 못했어요")
            }
        }

    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                setNotificationsEnabled(true)
                requestPushSync(force = true)
                toast("새 메시지 알림을 켰어요 · 새 글은 몇 초 안에 옵니다")
            } else {
                setNotificationsEnabled(false)
                toast("알림 권한이 없어 알림을 보낼 수 없어요. 설정 › 알림에서 허용할 수 있어요")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        root = FrameLayout(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.app_bg))
        }
        setContentView(root)

        swipe = ChatSwipeRefresh(this) { feedAtTop }.apply {
            setColorSchemeColors(ContextCompat.getColor(this@MainActivity, R.color.brand))
            setProgressBackgroundColorSchemeColor(ContextCompat.getColor(this@MainActivity, R.color.surface))
            setDistanceToTriggerSync((72 * resources.displayMetrics.density).toInt())
            setOnRefreshListener { refreshPage() }
        }
        root.addView(swipe, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)

        buildErrorView()
        buildLoadingView()
        buildWebView()
        MessageNotifier.ensureChannel(this)
        // 아이콘·최근 앱으로 열어도 지난 알림이 남지 않게 한다(알림을 눌러 열면 시스템이 지운다).
        MessageNotifier.cancelAll(this)

        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            // 위는 상태 바 높이만큼 내리고, 아래는 키보드가 올라왔을 때만 줄인다(그 외에는 페이지가 --safe-b 로 비운다).
            view.setPadding(
                bars.left,
                InsetsPolicy.topPadding(bars.top),
                bars.right,
                InsetsPolicy.webViewBottomPadding(ime.bottom, bars.bottom),
            )
            applyPageSafeArea(
                InsetsPolicy.pageSafeAreaBottom(resources.displayMetrics.density, ime.bottom, bars.bottom),
            )
            // 위·좌우 시스템 바·컷아웃은 위 패딩으로 이미 비웠다. WebView 에 그대로 내려보내면
            // 페이지의 env(safe-area-inset-top) 이 상태 바 높이를 한 번 더 비워 이중 여백이 된다.
            InsetsPolicy.withoutSystemBars(insets)
        }

        applyBarAppearance()

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (!::webView.isInitialized) {
                        finish()
                        return
                    }
                    // ① 열린 시트가 있으면 페이지가 한 단계 닫는다. ② 없을 때만 히스토리 뒤로 / 종료.
                    webView.evaluateJavascript(WebBridgeScript.BACK_JS) { result ->
                        if (result == "true") return@evaluateJavascript
                        if (webView.canGoBack()) webView.goBack() else finish()
                    }
                }
            },
        )

        loadStart("onCreate")
    }

    override fun onStart() {
        super.onStart()
        // 눈에 보이는 동안은 푸시 알림을 띄우지 않는다(화면에 이미 붙는다).
        AppForeground.onStart()
    }

    override fun onStop() {
        AppForeground.onStop()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        // 화면이 눈에 보이는 순간이면 받은 알림은 확인한 것으로 본다 — 상태 바에서 바로 지운다.
        MessageNotifier.cancelAll(this)
        if (::webView.isInitialized) {
            webView.onResume()
            // 화면으로 돌아오면 페이지가 다시 그려졌을 수 있어 주입·안전영역·알림 버튼을 한 번 더 맞춘다.
            if (pageReady) {
                injectAppScripts()
                pushPageSafeArea()
                pushAlertRow()
                snapshotToPrefs()
                // v1.3.6 — 백그라운드에서 렌더러가 정리돼 흰 화면만 남는 경우를 잡는다.
                verifyPageAlive("resume")
            } else if (!pageLoading && !mainFrameError) {
                loadStart("resume")
            }
        }
        // 알림을 켜 두었으면 주기 작업이 걸려 있는지 확인한다(지워졌으면 다시 건다).
        if (prefs.enabled) MessageScheduler.schedule(this, true, replace = false)
        // 이 기기의 FCM 토큰과 지금 고른 멤버를 서버에 맞춘다(바뀐 게 없으면 바로 돌아온다).
        requestPushSync()
    }

    /**
     * 알림을 눌러 **이미 떠 있던 화면**으로 돌아온 경우(singleTop).
     *
     * v1.3.6 — 알림을 누르면 흰 화면이 뜨던 문제 대응:
     *  - 백그라운드에서 렌더러 프로세스가 정리됐으면 콜백 없이 빈 WebView 만 남을 수 있어
     *    돌아오는 즉시 화면 생존(핑)을 확인하고, 응답이 없거나 비어 있으면 WebView 를 새로 만든다.
     *  - 아직 페이지가 뜨기 전(오류 화면 포함)이면 알림으로 왔으니 다시 연다.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        MessageNotifier.cancelAll(this)
        if (!::webView.isInitialized) return
        when {
            pageReady -> verifyPageAlive("notification")
            mainFrameError -> loadStart("notification")
            !pageLoading -> loadStart("notification")
        }
    }

    override fun onPause() {
        if (::webView.isInitialized) {
            // 앱을 떠나기 전 마지막으로 읽은 메시지 번호를 적어 둔다(그 뒤에 온 글만 알린다).
            // v1.3.6 — onPause() 를 evaluateJavascript 콜백에 걸면 복귀(onResume) 뒤에 늦게 실행되어
            //          화면이 멈추거나 빈 화면이 될 수 있어, 스냅숏과 분리해 바로 멈춘다.
            webView.evaluateJavascript(WebBridgeScript.SNAPSHOT_JS, null)
            webView.onPause()
        }
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // 웹이 테마를 알려 주기 전에는 시스템 야간 설정 변경을 바로 따른다.
        if (webThemeDark == null) applyBarAppearance()
    }

    override fun onDestroy() {
        cancelLoadWatchdog()
        mainHandler.removeCallbacksAndMessages(null)
        if (::webView.isInitialized) {
            swipe.removeView(webView)
            webView.destroy()
        }
        super.onDestroy()
    }

    private fun systemNight(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** 웹에서 고른 테마가 있으면 그것을, 없으면 시스템 야간 설정을 따른다. */
    private fun isDarkTheme(): Boolean = webThemeDark ?: systemNight()

    private fun themeBackgroundColor(): Int =
        ContextCompat.getColor(this, if (isDarkTheme()) R.color.app_bg_dark else R.color.app_bg_light)

    private fun applyBarAppearance() {
        val dark = isDarkTheme()
        WindowInsetsControllerCompat(window, root).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        val bg = themeBackgroundColor()
        if (::root.isInitialized) root.setBackgroundColor(bg)
        if (::swipe.isInitialized) swipe.setBackgroundColor(bg)
        loadingView?.setBackgroundColor(bg)
        if (::webView.isInitialized) webView.setBackgroundColor(bg)
    }

    /* ------------------------------------------------------------------ WebView */

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildWebView() {
        webView = WebView(this)
        swipe.addView(webView, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        webView.setBackgroundColor(themeBackgroundColor())

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            // 입력칸을 누를 때 화면이 확대되지 않게(폰에서 글이 밀리는 원인).
            textZoom = 100
            userAgentString = userAgentString + " PickleChatApp/" + BuildConfig.VERSION_NAME
        }
        webView.isVerticalScrollBarEnabled = true
        webView.addJavascriptInterface(Bridge(), WebBridgeScript.BRIDGE_NAME)
        webView.webViewClient = ChatWebViewClient()
        webView.webChromeClient = ChatChromeClient()
        webView.setDownloadListener { url, _, contentDisposition, mimeType, _ ->
            // `a[download]` 는 주입 스크립트가 먼저 가로챈다. 여기 오는 것은 그 밖의 내려받기뿐이다.
            if (url.startsWith("blob:")) {
                toast("파일 저장은 화면의 '파일 저장' 버튼으로 해 주세요")
            } else {
                enqueueDownload(url, contentDisposition, mimeType)
            }
        }
        installDocumentStartScript()
    }

    /** 페이지 스크립트보다 먼저 `fetch` 를 감싸 Supabase 주소·키를 알아낸다(알림 점검용). */
    private fun installDocumentStartScript() {
        if (documentStartInstalled) return
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        try {
            WebViewCompat.addDocumentStartJavaScript(webView, WebBridgeScript.DOC_START_JS, setOf("*"))
            documentStartInstalled = true
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "문서 시작 스크립트를 걸지 못했어요", e)
        }
    }

    private inner class ChatWebViewClient : WebViewClient() {

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url ?: return false
            // 단톡방 경로 안은 앱에서, 나머지는 브라우저·다른 앱으로 넘긴다.
            if (AppLinks.staysInside(url.toString())) return false
            return openOutside(url)
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            mainFrameError = false
            pageLoading = true
            scheduleLoadWatchdog()
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            if (mainFrameError) {
                // 메인 프레임 오류 뒤에 오는 기본 오류 페이지로 덮지 않는다(오류 화면 유지).
                swipe.isRefreshing = false
                return
            }
            pageReady = true
            pageLoading = false
            cancelLoadWatchdog()
            hideLoading()
            swipe.isRefreshing = false
            hideError()
            installFallbackDocumentStart()
            injectAppScripts()
            pushPageSafeArea()
            pushAlertRow()
            snapshotToPrefs()
            requestPushSync()
            maybeAskNotificationPermission()
        }

        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
            super.onReceivedError(view, request, error)
            if (request?.isForMainFrame != true) return
            mainFrameError = true
            pageReady = false
            pageLoading = false
            cancelLoadWatchdog()
            hideLoading()
            swipe.isRefreshing = false
            showError()
        }

        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
            Log.w(TAG, "웹 화면 프로세스가 정리되어 다시 엽니다 (crash=${detail?.didCrash()})")
            if (isFinishing || isDestroyed) return true
            if (view == null || view === webView) {
                recreateWebView("renderProcessGone")
                toast("화면을 다시 불러왔어요")
            }
            return true
        }
    }

    private inner class ChatChromeClient : WebChromeClient() {

        override fun onShowFileChooser(
            webView: WebView?,
            filePathCallback: ValueCallback<Array<Uri>>?,
            fileChooserParams: FileChooserParams?,
        ): Boolean {
            fileChooserCallback?.onReceiveValue(null)
            fileChooserCallback = filePathCallback
            val mimes = FilePickerMimes.mimeTypes(fileChooserParams?.acceptTypes)
            return try {
                openDocument.launch(mimes)
                true
            } catch (e: ActivityNotFoundException) {
                fileChooserCallback = null
                toast("파일 선택기를 열지 못했어요")
                false
            }
        }

        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
            if (BuildConfig.DEBUG) Log.d(TAG, consoleMessage?.message().orEmpty())
            return true
        }
    }

    /** 문서 시작 스크립트를 지원하지 않는 예전 WebView — 페이지가 뜬 뒤 걸고 한 번 다시 동기화한다. */
    private fun installFallbackDocumentStart() {
        if (documentStartInstalled || fallbackReconnectDone) return
        fallbackReconnectDone = true
        webView.evaluateJavascript(
            WebBridgeScript.DOC_START_JS +
                "\n(function(){try{var p=window.__pickleChat;if(p&&p.connect)p.connect();}catch(e){}})();",
            null,
        )
    }

    /** 페이지에 앱 전용 스크립트를 넣는다(여러 번 불러도 안전). */
    private fun injectAppScripts() {
        if (!pageReady || !::webView.isInitialized) return
        webView.evaluateJavascript(WebBridgeScript.DOWNLOAD_HOOK, null)
        webView.evaluateJavascript(WebBridgeScript.FEED_HOOK, null)
        webView.evaluateJavascript(WebBridgeScript.SETTINGS_HOOK, null)
    }

    private fun snapshotToPrefs() {
        if (!pageReady || !::webView.isInitialized) return
        webView.evaluateJavascript(WebBridgeScript.SNAPSHOT_JS, null)
    }

    private fun refreshPage() {
        if (!::webView.isInitialized) {
            swipe.isRefreshing = false
            return
        }
        hideError()
        mainFrameError = false
        if (!pageReady) {
            pageLoading = true
            showLoading()
            scheduleLoadWatchdog()
        }
        val url = webView.url
        if (url == null || url == "about:blank") {
            pageLoading = true
            showLoading()
            scheduleLoadWatchdog()
            webView.loadUrl(AppLinks.START_URL)
        } else {
            webView.reload()
        }
    }

    /* --------------------------------------------------- 로딩·복구 (v1.3.6) */

    /** 첫 화면·다시 열기 — 로딩 표시와 감시 타이머를 켜고 START_URL 을 연다. */
    private fun loadStart(reason: String) {
        if (!::webView.isInitialized) return
        Log.d(TAG, "페이지를 엽니다 ($reason)")
        pageReady = false
        pageLoading = true
        mainFrameError = false
        hideError()
        showLoading()
        scheduleLoadWatchdog()
        webView.loadUrl(AppLinks.START_URL)
    }

    /**
     * WebView 를 통째로 새로 만든다 — 렌더러 프로세스가 죽었거나(onRenderProcessGone)
     * 복귀했는데 화면이 비어 있을 때(하양 화면). 브리지·클라이언트·문서 시작 스크립트를 다시 붙이고 연다.
     */
    private fun recreateWebView(reason: String) {
        Log.w(TAG, "웹 화면을 새로 만듭니다 ($reason)")
        if (::webView.isInitialized) {
            try {
                swipe.removeView(webView)
                webView.stopLoading()
                webView.destroy()
            } catch (e: Exception) {
                Log.w(TAG, "죽은 웹 화면을 정리하지 못했어요", e)
            }
        }
        pageReady = false
        pageLoading = true
        mainFrameError = false
        documentStartInstalled = false
        fallbackReconnectDone = false
        feedAtTop = true
        swipe.isRefreshing = false
        hideError()
        showLoading()
        buildWebView()
        scheduleLoadWatchdog()
        webView.loadUrl(AppLinks.START_URL)
    }

    /**
     * 알림 탭·백그라운드 복귀 시 웹 화면이 아직 살아 있는지 확인한다(v1.3.6).
     *
     * 백그라운드에서 렌더러가 정리되면 onRenderProcessGone 콜백 없이 빈 WebView 만 남는 경우가 있어
     * (그러면 계속 하양 화면), 페이지에 핑을 보내 `ok` 응답이 없거나 오래 걸리면 WebView 를 새로 만든다.
     */
    private fun verifyPageAlive(reason: String) {
        if (!::webView.isInitialized || !pageReady) return
        val seq = ++healthCheckSeq
        var answered = false
        try {
            webView.evaluateJavascript(WebBridgeScript.PING_JS) { result ->
                if (seq != healthCheckSeq) return@evaluateJavascript
                answered = true
                val ok = result != null && (result.contains("ok") || result.contains("hidden"))
                if (!ok && !isFinishing && !isDestroyed) recreateWebView(reason + ":stale")
            }
        } catch (e: Exception) {
            Log.w(TAG, "화면 생존 확인을 보내지 못했어요", e)
            recreateWebView(reason + ":error")
            return
        }
        mainHandler.postDelayed({
            if (seq == healthCheckSeq && !answered && !isFinishing && !isDestroyed) {
                recreateWebView(reason + ":timeout")
            }
        }, HEALTH_CHECK_TIMEOUT_MS)
    }

    private fun scheduleLoadWatchdog() {
        cancelLoadWatchdog()
        val runnable = Runnable {
            loadingWatchdog = null
            if (!pageReady && !isFinishing && !isDestroyed) {
                Log.w(TAG, "페이지가 제한 시간 안에 뜨지 않아 오류 화면을 보여 줍니다")
                pageLoading = false
                hideLoading()
                swipe.isRefreshing = false
                showError()
            }
        }
        loadingWatchdog = runnable
        mainHandler.postDelayed(runnable, LOAD_TIMEOUT_MS)
    }

    private fun cancelLoadWatchdog() {
        loadingWatchdog?.let { mainHandler.removeCallbacks(it) }
        loadingWatchdog = null
    }

    /* ------------------------------------------------------------ 하단 안전영역 */

    private fun applyPageSafeArea(bottomCss: Int) {
        if (bottomCss == pageSafeAreaCss) return
        pageSafeAreaCss = bottomCss
        pushPageSafeArea()
    }

    private fun pushPageSafeArea() {
        if (!pageReady || pageSafeAreaCss < 0 || !::webView.isInitialized) return
        webView.evaluateJavascript(WebBridgeScript.safeAreaJs(pageSafeAreaCss), null)
    }

    /** 연결 정보 시트의 '새 메시지 알림' 버튼 글자를 지금 설정으로 맞춘다. */
    private fun pushAlertRow() {
        if (!pageReady || !::webView.isInitialized) return
        webView.evaluateJavascript(WebBridgeScript.alertRowJs(prefs.buttonLabel()), null)
    }

    /* ------------------------------------------------------------------ 오류 화면 */

    private fun buildErrorView() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.app_bg))
            setPadding(dp(32), dp(32), dp(32), dp(32))
        }
        box.addView(
            TextView(this).apply {
                text = "🥒"
                textSize = 40f
                gravity = Gravity.CENTER
            },
        )
        box.addView(
            TextView(this).apply {
                text = "단톡방을 열지 못했어요"
                textSize = 17f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.ink))
                setPadding(0, dp(10), 0, dp(4))
            },
        )
        box.addView(
            TextView(this).apply {
                text = "인터넷 연결을 확인한 뒤 다시 시도해 주세요."
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#85948C"))
            },
        )
        box.addView(
            Button(this).apply {
                text = "다시 시도"
                setOnClickListener { refreshPage() }
            },
            LinearLayout.LayoutParams(dp(160), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(18)
            },
        )
        errorView = box
        root.addView(box, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
    }

    private fun buildLoadingView() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.VISIBLE
            setBackgroundColor(themeBackgroundColor())
        }
        box.addView(
            TextView(this).apply {
                text = "🥒"
                textSize = 40f
                gravity = Gravity.CENTER
            },
        )
        box.addView(
            TextView(this).apply {
                text = "단톡방을 불러오는 중…"
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.ink))
                setPadding(0, dp(8), 0, 0)
            },
        )
        loadingView = box
        root.addView(box, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
    }

    private fun showLoading() {
        val v = loadingView ?: return
        v.setBackgroundColor(themeBackgroundColor())
        (v.getChildAt(1) as? TextView)?.setTextColor(
            if (isDarkTheme()) Color.parseColor("#E8F0EC") else ContextCompat.getColor(this, R.color.ink),
        )
        v.visibility = View.VISIBLE
    }

    private fun hideLoading() {
        loadingView?.visibility = View.GONE
    }

    private fun showError() {
        if (!::errorView.isInitialized) return
        hideLoading()
        errorView.visibility = View.VISIBLE
    }

    private fun hideError() {
        if (!::errorView.isInitialized) return
        errorView.visibility = View.GONE
    }

    /* ------------------------------------------------------------------ 웹앱 ↔ 앱 다리 */

    inner class Bridge {

        /** 페이지가 쓰는 Supabase 주소·키를 알려 준다(알림 점검에 그대로 쓴다). */
        @JavascriptInterface
        fun onApi(url: String?, key: String?) {
            if (url.isNullOrBlank() || key.isNullOrBlank()) return
            val snapshot = AlertSnapshot(cursor = 0L, sender = "", apiUrl = url, apiKey = key)
            if (snapshot.api() == null) return
            prefs.recordSnapshot(snapshot)
            // 접속 정보가 처음 잠힌 순간 — 이제 FCM 토큰을 올릴 수 있다.
            requestPushSync(force = true)
        }

        /** 마지막으로 읽은 메시지 번호 등 페이지 상태. */
        @JavascriptInterface
        fun updateSnapshot(json: String?) {
            val snapshot = AlertSnapshot.parse(json) ?: return
            val before = prefs.sender
            prefs.recordSnapshot(snapshot)
            // 화면이 알림으로 알린 글까지 받아 왔으면 그 알림은 확인한 내용이다 — 바로 지운다.
            // (앱을 보는 동안 도착한 알림도 여기서 사라져서 상태 바에 남지 않는다)
            if (ReadReceipt.covers(prefs.cursor, prefs.lastNotifiedId)) {
                MessageNotifier.cancelAll(this@MainActivity)
            }
            // 보내는 사람을 바꿨으면 그 멤버로 FCM 토큰을 다시 묶는다(내 글을 알리지 않기 위해).
            requestPushSync(force = prefs.sender != before)
        }

        /** 대화 목록이 맨 위인가 — 당겨서 새로고침을 걸어도 되는지 판단한다. */
        @JavascriptInterface
        fun feedAtTop(atTop: Boolean) {
            feedAtTop = atTop
        }

        /** 파일을 다운로드 폴더에 저장하고 공유할 수 있게 한다. */
        @JavascriptInterface
        fun saveFile(name: String?, mime: String?, base64: String?) {
            if (base64.isNullOrEmpty()) {
                toast("저장할 파일 내용이 없어요")
                return
            }
            val safeName = DownloadName.resolve(listOf(name), fallback = "pickle-chat.txt")
            val bytes = try {
                android.util.Base64.decode(base64, android.util.Base64.DEFAULT)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "파일 내용을 읽지 못했어요", e)
                toast("파일 내용을 읽지 못했어요")
                return
            }
            if (bytes.isEmpty()) {
                toast("저장할 파일 내용이 없어요")
                return
            }
            val mimeType = resolveMime(safeName, mime)
            runOnUiThread { persistAndOffer(safeName, mimeType, bytes) }
        }

        /** 연결 정보 시트의 '새 메시지 알림' 버튼 — 앱의 알림 설정을 연다. */
        @JavascriptInterface
        fun openAlertSettings() {
            runOnUiThread { showAlertSettings() }
        }

        @JavascriptInterface
        fun toast(message: String?) {
            if (message.isNullOrBlank()) return
            runOnUiThread { Toast.makeText(this@MainActivity, message, Toast.LENGTH_SHORT).show() }
        }

        /**
         * 웹 테마(자동·라이트·다크)가 바뀔 때 호출된다(v1.3.6).
         * 상태바·내비게이션 바 아이콘 색과 WebView 배경을 즉시 맞춘다.
         */
        @JavascriptInterface
        fun setTheme(mode: String?) {
            val dark = when ((mode ?: "").trim().lowercase()) {
                "dark" -> true
                "light" -> false
                else -> return
            }
            runOnUiThread {
                if (webThemeDark == dark) return@runOnUiThread
                webThemeDark = dark
                applyBarAppearance()
            }
        }

        /** 사진 뷰어의 '공유' — base64 사진을 캐시에 써서 공유 시트를 바로 연다(v1.3.6). */
        @JavascriptInterface
        fun shareImage(name: String?, mime: String?, base64: String?) {
            if (base64.isNullOrEmpty()) {
                toast("공유할 사진이 없어요")
                return
            }
            val safeName = DownloadName.resolve(listOf(name), fallback = "pickle-chat-photo.jpg")
            val bytes = try {
                android.util.Base64.decode(base64, android.util.Base64.DEFAULT)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "사진 내용을 읽지 못했어요", e)
                toast("사진 내용을 읽지 못했어요")
                return
            }
            if (bytes.isEmpty()) {
                toast("공유할 사진이 없어요")
                return
            }
            val mimeType = resolveMime(safeName, mime)
            ioScope.launch {
                val result = runCatching {
                    val dir = File(cacheDir, "share").apply { mkdirs() }
                    val file = File(dir, safeName)
                    file.writeBytes(bytes)
                    val uri = FileProvider.getUriForFile(this@MainActivity, packageName + ".fileprovider", file)
                    SavedFile(uri, file.name, file.name, bytes.size)
                }
                runOnUiThread {
                    result.onSuccess { saved -> share(saved, mimeType) }
                        .onFailure { t ->
                            Log.w(TAG, "사진을 공유하지 못했어요", t)
                            toast("사진을 공유하지 못했어요")
                        }
                }
            }
        }

        @JavascriptInterface
        fun version(): String = BuildConfig.VERSION_NAME
    }

    /* ------------------------------------------------------------------ 파일 저장 */

    private fun persistAndOffer(name: String, mime: String, bytes: ByteArray) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingLegacySave = name to bytes
            requestWritePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        ioScope.launch {
            val result = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    writeDownload(name, mime, bytes)
                } else {
                    writeLegacyFile(name, bytes)
                }
            }
            onSaved(result, name)
        }
    }

    private fun onSaved(result: Result<SavedFile>, name: String) {
        runOnUiThread {
            result.onSuccess { saved ->
                AlertDialog.Builder(this)
                    .setTitle("파일을 저장했어요")
                    .setMessage(saved.label + "\n" + humanSize(saved.bytes))
                    .setPositiveButton("공유") { _, _ -> share(saved) }
                    .setNegativeButton("확인", null)
                    .show()
            }.onFailure { t ->
                Log.w(TAG, "파일을 저장하지 못했어요", t)
                toast("파일을 저장하지 못했어요 ($name)")
            }
        }
    }

    /** Android 10+ — MediaStore 의 다운로드 폴더(권한 없이 저장된다). */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun writeDownload(name: String, mime: String, bytes: ByteArray): SavedFile {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("insert failed")
        contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: throw IOException("open failed")
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        contentResolver.update(uri, values, null, null)
        return SavedFile(uri, "다운로드/" + name, name, bytes.size)
    }

    /** Android 9 이하 — 공용 다운로드 폴더에 직접 쓴다. */
    private fun writeLegacyFile(name: String, bytes: ByteArray): SavedFile {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists() && !dir.mkdirs()) throw IOException("no dir")
        val file = File(dir, name)
        file.writeBytes(bytes)
        val uri = FileProvider.getUriForFile(this, packageName + ".fileprovider", file)
        return SavedFile(uri, "다운로드/" + file.name, file.name, bytes.size)
    }

    private fun share(saved: SavedFile, mimeHint: String? = null) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = resolveMime(saved.name, mimeHint)
            putExtra(Intent.EXTRA_STREAM, saved.uri)
            putExtra(Intent.EXTRA_SUBJECT, "피클 단톡방")
            clipData = ClipData.newRawUri("피클 단톡방", saved.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(send, "파일 보내기"))
        } catch (e: ActivityNotFoundException) {
            toast("공유할 앱을 찾지 못했어요 (다운로드 폴더에 저장되어 있어요)")
        }
    }

    private fun enqueueDownload(url: String, contentDisposition: String?, mimeType: String?) {
        try {
            val raw = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val name = DownloadName.resolve(listOf(raw, AppLinks.fileNameFrom(url)), fallback = "download")
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(resolveMime(name, mimeType))
                setTitle(name)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                CookieManager.getInstance().getCookie(url)?.let { addRequestHeader("Cookie", it) }
            }
            val manager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            manager.enqueue(request)
            toast("다운로드를 시작했어요 · 다운로드/$name")
        } catch (e: Exception) {
            Log.w(TAG, "다운로드를 시작하지 못했어요", e)
            toast("다운로드를 시작하지 못했어요")
        }
    }

    private fun resolveMime(name: String, hint: String?): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        val fromName = when (ext) {
            "html", "htm" -> "text/html"
            "txt", "sql", "md", "log", "csv" -> "text/plain"
            "json" -> "application/json"
            "pdf" -> "application/pdf"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "zip" -> "application/zip"
            else -> ""
        }
        if (fromName.isNotEmpty()) return fromName
        val clean = hint?.substringBefore(';')?.trim().orEmpty()
        return if (clean.contains('/')) clean else "application/octet-stream"
    }

    /* ------------------------------------------------------------------ 알림 설정 */

    /** 첫 실행에서 한 번만 알림을 권한다(Android 13+ 는 권한 창이 함께 뜬다). */
    private fun maybeAskNotificationPermission() {
        if (prefs.permissionAsked) return
        prefs.permissionAsked = true
        // 권한이 이미 있거나(Android 12 이하 포함) 요권이 필요 없는 기기면 바로 켠다.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || MessageNotifier.canNotify(this)) {
            setNotificationsEnabled(true)
            requestPushSync(force = true)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("새 메시지 알림")
            .setMessage(
                "단톡방에 새 글이 올라오면 알려 드릴까요?\n\n" +
                    "앱을 닫아 두어도 새 글이 올라오면 몇 초 안에 알림이 옵니다(실시간 푸시).\n" +
                    "푸시가 막힌 환경을 대비해 15분마다 한 번 더 확인합니다.\n" +
                    "앱을 열어 둔 동안은 알림 없이 화면에 바로 붙습니다.\n\n" +
                    "알림은 이 기기에서만 울리고, 연결 정보 시트에서 언제든 끌 수 있어요.",
            )
            .setPositiveButton("알림 받기") { _, _ -> requestNotifications() }
            .setNegativeButton("나중에", null)
            .show()
    }

    private fun showAlertSettings() {
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(10), dp(22), dp(2))
        }
        val toggle = Switch(this).apply {
            text = "새 메시지 알림 받기"
            isChecked = prefs.enabled
        }
        val help = TextView(this).apply {
            text = "앱을 닫아 두어도 새 글이 올라오면 몇 초 안에 알림이 와요(실시간 푸시).\n" +
                "푸시가 막힌 환경을 대비해 15분마다 한 번 더 확인합니다.\n" +
                "앱을 열어 둔 동안에는 화면에 바로 붙어서 알림이 오지 않아요.\n" +
                "알림을 누르면 단톡방이 열립니다."
            setPadding(0, dp(8), 0, dp(4))
        }
        val state = TextView(this).apply {
            text = if (prefs.api() == null) {
                "아직 단톡방에 연결된 적이 없어 접속 정보가 없습니다. 단톡방이 한 번 열린 뒤 알림이 동작해요."
            } else {
                "연결 확인됨 · 마지막으로 읽은 글 #" + prefs.cursor
            }
            setTextColor(Color.parseColor("#85948C"))
            setPadding(0, dp(4), 0, dp(2))
        }
        box.addView(toggle)
        box.addView(help)
        box.addView(state)

        val dialog = AlertDialog.Builder(this)
            .setTitle("새 메시지 알림")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("저장", null)
            .setNegativeButton("취소", null)
            .setNeutralButton("지금 확인·미리 보기", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (toggle.isChecked && !prefs.enabled) {
                    requestNotifications()
                } else {
                    setNotificationsEnabled(toggle.isChecked)
                    toast(if (toggle.isChecked) "새 메시지 알림을 켰어요" else "새 메시지 알림을 껐어요")
                }
                dialog.dismiss()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                if (!MessageNotifier.canNotify(this)) {
                    requestNotifications()
                    return@setOnClickListener
                }
                val messages = listOf(ChatMessage(1L, "방울", "새 메시지 알림이 이렇게 도착해요"))
                MessageNotifier.notifyNew(this, messages)
                MessageScheduler.checkNow(this)
                toast("미리 보기 알림을 보냈어요 · 서버 확인도 함께 시작했어요")
            }
        }
        dialog.show()
    }

    /** 알림을 켜고 주기 작업을 걸거나(끄거나) 한다. */
    private fun setNotificationsEnabled(enabled: Boolean) {
        prefs.enabled = enabled
        MessageScheduler.schedule(this, enabled, replace = true)
        if (!enabled) prefs.cursor = 0L // 다시 켤 때 지난 대화가 쏟아지지 않게 시작점을 새로 잡는다.
        pushAlertRow()
    }

    /** Android 13+ 런타임 권한을 여쭙고, 그 전 버전은 바로 켠다. */
    private fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        setNotificationsEnabled(true)
        snapshotToPrefs()
        requestPushSync(force = true)
        toast("새 메시지 알림을 켰어요 · 새 글은 몇 초 안에 옵니다")
    }

    /* ------------------------------------------------------------------ FCM */

    /**
     * 이 기기의 FCM 토큰과 지금 고른 멤버를 서버 표에 맞춘다.
     *
     * 토큰 조회·네트워크가 있어 IO 스레드에서 돌린다. 10초 안에 이미 시도했다면
     * 멤버가 바뀐 경우([force])가 아닌 한 생략한다(앱을 오가며 반복하지 않게).
     */
    private fun requestPushSync(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastPushSyncAt < 10_000L) return
        lastPushSyncAt = now
        ioScope.launch {
            try {
                PushSync(this@MainActivity).syncBlocking()
            } catch (e: Exception) {
                Log.w(TAG, "FCM 토큰을 서버에 맞추지 못했어요", e)
            }
        }
    }

    /* ------------------------------------------------------------------ 잡동사니 */

    private fun openOutside(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme !in setOf("http", "https", "mailto", "tel", "sms", "intent")) return false
        return try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
            true
        } catch (e: ActivityNotFoundException) {
            toast("이 링크를 열 앱을 찾지 못했어요")
            true
        }
    }

    private fun toast(message: String) {
        runOnUiThread { Toast.makeText(this, message, Toast.LENGTH_SHORT).show() }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun humanSize(bytes: Int): String =
        if (bytes >= 1024 * 1024) String.format(Locale.KOREA, "%.1f MB", bytes / 1024f / 1024f)
        else String.format(Locale.KOREA, "%.0f KB", maxOf(1, bytes / 1024))

    data class SavedFile(val uri: Uri, val label: String, val name: String, val bytes: Int)

    companion object {
        private const val TAG = "PickleChat"

        /** 페이지가 제한 시간 안에 뜨지 않으면 오류 화면을 보여 준다. */
        private const val LOAD_TIMEOUT_MS = 12_000L

        /** 복귀 시 화면 생존 핑 응답을 기다리는 시간. */
        private const val HEALTH_CHECK_TIMEOUT_MS = 1_500L
    }
}
