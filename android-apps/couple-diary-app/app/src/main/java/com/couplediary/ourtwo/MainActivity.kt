package com.couplediary.ourtwo

import android.annotation.SuppressLint
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.util.LruCache
import android.webkit.MimeTypeMap
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.couplediary.ourtwo.core.AuthOutcome
import com.couplediary.ourtwo.core.BackStep
import com.couplediary.ourtwo.core.GoogleAuth
import com.couplediary.ourtwo.core.Insets
import com.couplediary.ourtwo.core.LocalRedirectServer
import com.couplediary.ourtwo.core.RestLink
import com.couplediary.ourtwo.core.Saving
import com.couplediary.ourtwo.core.json.Json
import com.couplediary.ourtwo.core.json.JsonValue
import com.couplediary.ourtwo.data.DriveToken
import com.couplediary.ourtwo.data.FcmRegistration
import com.couplediary.ourtwo.data.GoogleDriveClient
import com.couplediary.ourtwo.data.TokenStore
import com.couplediary.ourtwo.notify.UpdatePush
import com.couplediary.ourtwo.widget.CouplePrefs
import com.couplediary.ourtwo.widget.WidgetRequests
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * 우리 둘(couple-diary) 앱 본체.
 *
 * 웹앱(v1.1.0) `index.html` 을 `assets/www` 에 그대로 넣고 `https://appassets.androidplatform.net/` 으로
 * 가로채 연다. https 출처라서 웹앱의 localStorage(`jinhyun.couple.auth.v1` 등)·Supabase Auth/REST/Realtime
 * 통신이 PC 브라우저와 똑같이 동작한다(외부 https·wss 는 WebView 가 그대로 내보낸다).
 *
 * 앱이 더하는 것은 네 가지뿐이다(assets/android/bridge.js 로 페이지에 주입):
 *  - Google 연결: WebView 안에서는 구글이 `403 disallowed_useragent` 로 막으므로 기본 브라우저로 승인을 받고,
 *    `http://127.0.0.1:8765/oauth2redirect` 로 돌아온 결과를 로컬 서버가 받아 `Drive.setToken` 에 넣는다.
 *  - 사진 저장: blob 다운로드 대신 앱이 토큰을 달아 받아 Pictures/우리 둘 에 넣는다.
 *  - 뒤로 가기: 웹앱이 정한 순서대로 한 겹씩 닫는다(라이트박스 → 모달·시트 → 사진 탭의 열린 달 폴더).
 *  - 썸네일: 구글 쿠키가 없어 비는 썸네일을 앱이 토큰으로 대신 받아 채운다.
 */
class MainActivity : ComponentActivity() {

    private lateinit var root: FrameLayout
    private lateinit var webView: WebView
    private lateinit var tokens: TokenStore
    private lateinit var drive: GoogleDriveClient

    /** 썸네일 메모리 캐시(받은 바이트 기준 24MB). */
    private val thumbCache = object : LruCache<String, Pair<ByteArray, String>>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Pair<ByteArray, String>): Int = value.first.size
    }

    private var pageReady = false
    private var bridgeScript: String? = null
    private var fileCallback: ValueCallback<Array<Uri>>? = null

    /** 앱이 화면에 떠 있는지(승인 뒤 불필요하게 앞으로 끌어오지 않기 위해). */
    private var resumed = false

    /** 아직 웹에 전달하지 못한 승인 결과(JSON). */
    private var pendingAuthJson: String? = null

    /** 한 번만: 앱을 연 뒤 알림 권한을 물어보고, FCM 토큰 등록을 시도했는지. */
    private var askedNotifications = false
    private var pushChecked = false

    /** 위젯에서 눌러 들어왔을 때 웹에 전달할 요청(JSON) — 페이지가 준비되면 한 번 보낸다. */
    private var pendingWidgetRequest: String? = null

    /** 내비게이션 바 높이(CSS px) — 웹앱의 `--app-bottom-inset`. 아직 모르면 -1. */
    private var bottomInsetCss = -1

    private var authThread: Thread? = null
    private var authServer: LocalRedirectServer? = null
    private var authBusy = false
    private var lastExitHintAt = 0L

    private val pickFiles = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val callback = fileCallback
        fileCallback = null
        if (callback == null) return@registerForActivityResult
        /* v1.1.14 · 결과를 여러 기기·선택기에 맞춰 최대한 건진다. */
        callback.onReceiveValue(parsePickedUris(result.resultCode, result.data))
    }

    /**
     * v1.1.14 · 파일 선택 결과 해석 — 기기마다 조금씩 다르게 준다.
     *  - 다중 선택: `clipData` (대부분)
     *  - 단일 선택: `data`
     *  - 일부 파일 앱: `EXTRA_STREAM` 목록
     * null·중복 URI 는 버린다. 아무 것도 없으면 null(취소)로 알린다.
     */
    private fun parsePickedUris(resultCode: Int, data: Intent?): Array<Uri>? {
        if (resultCode != RESULT_OK || data == null) return null
        val out = LinkedHashSet<Uri>()
        val clip: ClipData? = data.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { out.add(it) }
            }
        }
        data.data?.let { out.add(it) }
        try {
            val extra: List<Uri>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                data.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                data.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
            }
            extra?.forEach { uri -> if (uri != null) out.add(uri) }
        } catch (e: Exception) {
            Log.w(TAG, "파일 선택 결과의 EXTRA_STREAM 을 읽지 못했습니다", e)
        }
        return if (out.isEmpty()) null else out.toTypedArray()
    }

    /**
     * v1.1.14 · accept 문자열을 실제 MIME 으로 정리한다.
     * 확장자(`.jpg`)는 MimeTypeMap 으로 바꾸고, 공백·빈 값·중복을 버린다.
     * 전체 허용(`*`)이 하나라도 있으면 나머지는 의미가 없어 전체 허용으로 둔다.
     */
    private fun normalizeMimeTypes(accept: Array<String>?): List<String> {
        val out = LinkedHashSet<String>()
        (accept ?: emptyArray()).forEach { raw ->
            val t = raw.trim().lowercase()
            if (t.isEmpty()) return@forEach
            if (t == "*/*" || t == "*") return listOf("*/*")
            if (t.startsWith(".")) {
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(t.removePrefix("."))
                if (!mime.isNullOrBlank()) out.add(mime)
            } else if (t.contains("/")) {
                out.add(t)
            }
        }
        return out.toList()
    }

    /** v1.1.14 · 파일 선택 Intent — 다중·MIME·형식을 기기 선택기에 맞게 넘긴다. */
    private fun pickerIntent(action: String, type: String, mimeTypes: List<String>, multiple: Boolean): Intent =
        Intent(action).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            this.type = type
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (mimeTypes.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes.toTypedArray())
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        tokens = (application as CoupleApplication).tokens
        drive = GoogleDriveClient { tokens.load() }
        prefs = CouplePrefs(this)
        UpdatePush.ensureChannel(this)

        root = FrameLayout(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.app_bg))
        }
        setContentView(root)

        buildWebView()

        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val keyboard = insets.isVisible(WindowInsetsCompat.Type.ime())
            // 위·옆은 상태바/노치만큼 비운다. 아래는 **키보드가 열렸을 때만** 띄우고
            // 평소에는 0 으로 둬 WebView(와 웹앱의 탭 바)가 화면 최하단까지 닿게 한다.
            // 내비게이션 바 높이는 [pushBottomInset] 이 CSS `--app-bottom-inset` 으로 웹앱에 넘긴다.
            view.setPadding(
                bars.left,
                bars.top,
                bars.right,
                Insets.bottomPadding(ime.bottom, keyboard),
            )
            pushBottomInset(bars.bottom)
            insets
        }

        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, root).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = handleBack()
            },
        )

        pendingWidgetRequest = widgetRequestOf(intent)
        val startUrl = START_URL
        if (!handleDeepLink(intent)) {
            webView.loadUrl(startUrl)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        widgetRequestOf(intent)?.let { request ->
            pendingWidgetRequest = request
            deliverWidgetRequest()
        }
        handleDeepLink(intent)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (::webView.isInitialized) {
            webView.onResume()
            // 브라우저에서 승인을 마치고 돌아온 경우 등 — 밀린 결과가 있으면 다시 넣어 본다.
            if (pageReady) flushPendingAuth()
        }
        /* v1.1.11 · 앱을 열 때 한 번, 이 기기의 FCM 토큰을 서버 표에 다시 올린다.
           (앱 재설치·토큰 교체·로그인 직후를 모두 아우른다 — 토큰이 없으면 조용히 건너뛴다.) */
        if (!pushChecked) {
            pushChecked = true
            if (::prefs.isInitialized && prefs.notifyEnabled()) FcmRegistration.registerAsync(this)
        }
    }

    override fun onPause() {
        resumed = false
        if (::webView.isInitialized) webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        closeAuth()
        if (customOverlay != null) hideCustomView()
        if (::webView.isInitialized) {
            root.removeView(webView)
            webView.destroy()
        }
        super.onDestroy()
    }

    /* ------------------------------------------------------------------ WebView */

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildWebView() {
        webView = WebView(this)
        root.addView(webView, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        webView.setBackgroundColor(ContextCompat.getColor(this, R.color.app_bg))

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = true
            // 달력의 두 손가락 핀치 줌을 살린다(웹앱은 user-scalable 을 막지 않았다).
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = false
            textZoom = 100
            javaScriptCanOpenWindowsAutomatically = false
            // v1.1.13 · 사진 탭의 동영상을 라이트박스에서 열자마자 재생한다(사용자가 재생을 기다리지 않게).
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            userAgentString = userAgentString + " OurTwoApp/" + BuildConfig.VERSION_NAME
        }
        webView.addJavascriptInterface(Bridge(this), "CoupleAndroid")
        webView.webViewClient = AppWebViewClient()
        webView.webChromeClient = AppChromeClient()
        webView.setDownloadListener { url, _, _, _, _ ->
            // 앱이 직접 받지 않는 내려받기(외부 주소)는 기본 브라우저에 맡긴다.
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (e: Exception) {
                showToast("내려받기를 열지 못했어요")
            }
        }
    }

    /* v1.1.13 · HTML5 동영상 전체 화면.
       WebView 는 WebChromeClient 가 화면을 넘겨받아야 <video> 전체 화면이 열린다.
       넘겨받은 뷰를 화면 전체에 덮었다가, 닫히면 그대로 되돌리고 시스템 바를 다시 보여 준다. */
    private var customOverlay: FrameLayout? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private fun showCustomView(view: View, callback: WebChromeClient.CustomViewCallback?) {
        if (customOverlay != null) { callback?.onCustomViewHidden(); return }
        customViewCallback = callback
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        customOverlay = overlay
        root.addView(overlay, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        WindowInsetsControllerCompat(window, overlay).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun hideCustomView() {
        val overlay = customOverlay ?: return
        root.removeView(overlay)
        customOverlay = null
        val callback = customViewCallback
        customViewCallback = null
        callback?.onCustomViewHidden()
        WindowInsetsControllerCompat(window, root).show(WindowInsetsCompat.Type.systemBars())
    }

    private inner class AppWebViewClient : WebViewClient() {

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url ?: return null
            if (url.host == HOST) {
                val path = url.path.orEmpty().trimStart('/').ifEmpty { "index.html" }
                return assetResponse(path)
            }
            // Drive 썸네일은 구글 쿠키가 없으면 비어 보인다 → 앱이 토큰으로 대신 받아 준다.
            val thumbUrl = url.toString()
            if (RestLink.isThumbUrl(thumbUrl)) {
                return thumbResponse(thumbUrl)
            }
            return null
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url ?: return false
            if (url.host == HOST) return false
            val target = url.toString()
            // 앱 주소(couplediary://)는 앱 안에서 처리한다. 지금 유효한 것은 승인 복귀뿐이며,
            // v1.1.0 에서 없어진 옛 초대 주소(#join=)는 아무 것도 하지 않고 안내만 한다.
            if (target.startsWith(RestLink.SCHEME + "://")) {
                if (!handleDeepLink(Intent(Intent.ACTION_VIEW, url))) {
                    showToast("이 버전에서는 초대 링크를 쓰지 않아요")
                }
                return true
            }
            // WebView 안에서 구글 승인 화면을 열면 403 이 난다 → 앱의 승인 흐름으로 넘긴다.
            if (url.host == "accounts.google.com") {
                /* v1.1.12 · 주소에 state 가 있으면 Authorization Code Flow 다 — 그 주소를 그대로 외부 브라우저로 넘긴다. */
                val state = url.getQueryParameter("state").orEmpty()
                startGoogleAuthWithUrl(target, state)
                return true
            }
            // 바깥 링크(Drive 폴더 열기 등)는 브라우저로 넘긴다.
            return try {
                startActivity(Intent(Intent.ACTION_VIEW, url))
                true
            } catch (e: Exception) {
                true
            }
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            pageReady = true
            injectBridge()
            /* v1.1.11 · 알림을 켜 둔 상태면 Android 13+ 알림 권한을 한 번 물어본다. */
            if (!askedNotifications && ::prefs.isInitialized && prefs.notifyEnabled()) {
                askedNotifications = true
                requestNotifyPermission()
            }
        }

        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
            Log.w(TAG, "웹 화면 프로세스가 정리되어 다시 엽니다")
            root.removeView(webView)
            webView.destroy()
            pageReady = false
            buildWebView()
            webView.loadUrl(START_URL)
            Toast.makeText(this@MainActivity, "화면을 다시 불러왔어요", Toast.LENGTH_SHORT).show()
            return true
        }
    }

    private inner class AppChromeClient : WebChromeClient() {

        override fun onShowFileChooser(
            webView: WebView?,
            filePathCallback: ValueCallback<Array<Uri>>?,
            fileChooserParams: FileChooserParams?,
        ): Boolean {
            fileCallback?.onReceiveValue(null)
            fileCallback = filePathCallback
            val multiple = fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE
            /* v1.1.14 · 사진·영상 다중 선택이 기기 선택기마다 확실히 동작하도록
               accept 를 MIME 으로 정리하고, 열리지 않는 기기는 GET_CONTENT 로 한 번 더 시도한다. */
            val mimeTypes = normalizeMimeTypes(fileChooserParams?.acceptTypes)
            val type = if (mimeTypes.size == 1) mimeTypes[0] else "*/*"
            val opened = try {
                pickFiles.launch(pickerIntent(Intent.ACTION_OPEN_DOCUMENT, type, mimeTypes, multiple))
                true
            } catch (e: ActivityNotFoundException) {
                try {
                    pickFiles.launch(pickerIntent(Intent.ACTION_GET_CONTENT, type, mimeTypes, multiple))
                    true
                } catch (e2: Exception) {
                    Log.w(TAG, "파일 선택기를 열지 못했습니다", e2)
                    false
                }
            } catch (e: Exception) {
                Log.w(TAG, "파일 선택기를 열지 못했습니다", e)
                false
            }
            if (!opened) fileCallback = null
            return opened
        }

        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
            if (view == null) {
                callback?.onCustomViewHidden()
                return
            }
            showCustomView(view, callback)
        }

        override fun onHideCustomView() {
            hideCustomView()
        }

        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
            if (BuildConfig.DEBUG) Log.d(TAG, consoleMessage?.message().orEmpty())
            return true
        }
    }

    private fun assetResponse(path: String): WebResourceResponse {
        val clean = path.substringBefore('?').substringBefore('#')
        return try {
            val stream = assets.open("www/" + clean)
            WebResourceResponse(mimeOf(clean), "UTF-8", stream)
        } catch (e: IOException) {
            WebResourceResponse(
                "text/plain",
                "UTF-8",
                404,
                "Not Found",
                mapOf("Cache-Control" to "no-store"),
                ByteArrayInputStream("Not found".toByteArray()),
            )
        }
    }

    private fun mimeOf(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "html", "htm" -> "text/html"
        "js" -> "application/javascript"
        "css" -> "text/css"
        "json" -> "application/json"
        "webmanifest" -> "application/manifest+json"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "ico" -> "image/x-icon"
        "woff2" -> "font/woff2"
        else -> "application/octet-stream"
    }

    private fun thumbResponse(url: String): WebResourceResponse? {
        val token = tokens.load() ?: return null
        if (!token.isValid()) return null
        thumbCache.get(url)?.let { cached ->
            return WebResourceResponse(cached.second, null, ByteArrayInputStream(cached.first))
        }
        val fetched = drive.fetchThumb(url, token) ?: return null
        thumbCache.put(url, fetched)
        return WebResourceResponse(fetched.second, null, ByteArrayInputStream(fetched.first))
    }

    /* ------------------------------------------------------------ 브리지 주입 */

    private fun readBridgeScript(): String {
        bridgeScript?.let { return it }
        val text = try {
            assets.open("android/bridge.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: IOException) {
            Log.w(TAG, "브리지를 읽지 못했어요", e)
            ""
        }
        bridgeScript = text
        return text
    }

    /**
     * 페이지가 열릴 때마다 앱 다리를 주입한다.
     * index.html 은 손대지 않으므로(웹앱과 100% 같은 파일) 앱 기능은 모두 이 주입으로만 더해진다.
     */
    private fun injectBridge() {
        val script = readBridgeScript()
        if (script.isEmpty()) {
            deliverAuthToWeb()
            deliverWidgetRequest()
            deliverBottomInset()
            return
        }
        webView.evaluateJavascript(script) {
            deliverAuthToWeb()
            deliverWidgetRequest()
            deliverBottomInset()
        }
    }

    /**
     * 내비게이션 바 높이(물리 px)를 CSS px 로 바꿔 `--app-bottom-inset` 으로 넘긴다.
     * 값이 바뀔 때만 페이지에 알리고, 페이지가 아직 준비 전이면 [deliverBottomInset] 이 나중에 보낸다.
     */
    private fun pushBottomInset(physicalPx: Int) {
        val css = Insets.cssPx(physicalPx, resources.displayMetrics.density)
        if (css == bottomInsetCss) return
        bottomInsetCss = css
        deliverBottomInset()
    }

    /** 쌓아 둔 하단 인셋을 페이지에 넣는다(브리지 주입 직후·회전·인셋 변경). */
    private fun deliverBottomInset() {
        if (!pageReady || !::webView.isInitialized) return
        if (bottomInsetCss < 0) return
        evaluateCallback("CoupleDroid.onInsets", "{\"bottom\":" + bottomInsetCss + "}")
    }

    /** 대기 중인 승인 결과(또는 남아 있는 토큰)를 페이지에 넣는다. */
    private fun deliverAuthToWeb(authCallback: String = "CoupleDroid.onAuth") {
        if (!pageReady || !::webView.isInitialized) return
        val queued = pendingAuthJson
        if (queued != null) {
            pendingAuthJson = null
            evaluateCallback(authCallback, queued)
            if (!resumed) bringAppToFrontIfAway()
            return
        }
        val token = tokens.load()
        if (token != null && token.isValid()) {
            val json = "{\"token\":" + GoogleAuth.tokenJson(token.value, token.expiresAt, token.scope) + "}"
            evaluateCallback("CoupleDroid.onToken", json)
        }
    }

    private fun flushPendingAuth() {
        if (pendingAuthJson != null) deliverAuthToWeb()
    }

    /* ------------------------------------------------------- 위젯 요청 */

    /** 위젯이 달고 온 extra(날짜 칸·`+`·연월·D-day)를 웹에 넘길 JSON 한 줄로. 없으면 null. */
    private fun widgetRequestOf(intent: Intent?): String? {
        val data = intent ?: return null
        val day = data.getStringExtra(EXTRA_WIDGET_DAY)
        val add = data.getBooleanExtra(EXTRA_WIDGET_ADD, false)
        val calendar = data.getBooleanExtra(EXTRA_WIDGET_CALENDAR, false)
        val dday = data.getBooleanExtra(EXTRA_WIDGET_DDAY, false)
        val sync = data.getBooleanExtra(EXTRA_WIDGET_SYNC, false)
        // 위젯 `설정`(길게 누르기 → 설정 / 새 위젯 추가) — 앱 설정의 그 위젯 카드로 간다.
        val settings = data.getStringExtra(EXTRA_WIDGET_SETTINGS)
        if (day == null && !add && !calendar && !dday && !sync && settings == null) return null
        // 같은 인텐트로 다시 들어오지 않게 지운다(회전·재개 때 또 열리지 않도록).
        data.removeExtra(EXTRA_WIDGET_DAY)
        data.removeExtra(EXTRA_WIDGET_ADD)
        data.removeExtra(EXTRA_WIDGET_CALENDAR)
        data.removeExtra(EXTRA_WIDGET_DDAY)
        data.removeExtra(EXTRA_WIDGET_SYNC)
        data.removeExtra(EXTRA_WIDGET_SETTINGS)
        return WidgetRequests.of(
            day = day,
            add = add,
            calendar = calendar,
            dday = dday,
            sync = sync,
            settings = settings,
        )
    }

    private fun deliverWidgetRequest() {
        if (!pageReady || !::webView.isInitialized) return
        val request = pendingWidgetRequest ?: return
        pendingWidgetRequest = null
        evaluateCallback("CoupleDroid.onWidgetRequest", request)
    }

    private fun evaluateCallback(fn: String, json: String) {
        val js = "(function(){try{return !!(" + fn + "('" + GoogleAuth.jsonEscape(json) + "'));}catch(e){return false;}})()"
        if (pageReady && ::webView.isInitialized) webView.evaluateJavascript(js, null)
    }

    /* --------------------------------------------------------- Google 연결 */

    /** Bridge.startGoogleAuth — 웹의 'Google 연결' 버튼이 부른다. */
    fun startGoogleAuthFromWeb(clientId: String?, scope: String?) {
        startGoogleAuth(clientId, scope)
    }

    /**
     * v1.1.12 · 웹앱이 만든 Authorization Code Flow 주소를 그대로 열어 준다.
     * (PKCE·state·redirect_uri 는 웹앱이 만들고, 앱은 브라우저를 열고 결과만 받아 넘긴다)
     */
    fun startGoogleAuthWithUrl(url: String?, state: String?) {
        val target = url?.trim().orEmpty()
        if (target.isEmpty()) {
            failAuth("Google 승인 주소를 만들지 못했어요. 다시 시도해 주세요")
            return
        }
        launchAuth(target, state?.trim().orEmpty())
    }

    private fun startGoogleAuth(clientId: String? = null, scope: String? = null) {
        val cid = GoogleAuth.effectiveClientId(clientId)
        val scopeValue = scope.orEmpty().ifBlank { GoogleAuth.SCOPE_DRIVE }
        val state = GoogleAuth.randomToken(16)
        launchAuth(GoogleAuth.buildAuthUrl(cid, scopeValue, GoogleAuth.REDIRECT_URI, state), state)
    }

    private fun launchAuth(url: String, state: String) {
        runOnUiThread {
            if (authBusy) {
                failAuth("이미 Google 연결을 진행 중이에요")
                return@runOnUiThread
            }
            authBusy = true

            closeAuth()
            val server = LocalRedirectServer(GoogleAuth.REDIRECT_PORT, AUTH_TIMEOUT_MS)
            if (!server.start()) {
                authBusy = false
                failAuth(
                    "Google 연결을 받을 로컬 주소(포트 " + GoogleAuth.REDIRECT_PORT +
                        ")를 열지 못했어요. 다른 앱이 쓰고 있다면 잠시 뒤 다시 시도해 주세요",
                )
                return@runOnUiThread
            }
            authServer = server
            showToast(getString(R.string.google_connecting))

            val thread = Thread {
                // 승인 결과를 받을 주소가 구글 콘솔에 등록되어 있는지 먼저 확인한다(왕복 1회).
                if (probeRedirectMismatch(url)) {
                    server.close()
                    runOnUiThread {
                        authBusy = false
                        authServer = null
                        failAuth(REDIRECT_HINT)
                    }
                    return@Thread
                }
                runOnUiThread { openExternal(url) }
                val outcome = server.await(state)
                server.close()
                runOnUiThread {
                    authBusy = false
                    authServer = null
                    finishAuth(outcome)
                }
            }.apply { name = "couple-google-auth"; isDaemon = true }
            authThread = thread
            thread.start()
        }
    }

    private fun finishAuth(outcome: AuthOutcome) {
        when (outcome) {
            is AuthOutcome.Token -> {
                val token = DriveToken(
                    value = outcome.value,
                    expiresAt = System.currentTimeMillis() + outcome.expiresIn * 1000,
                    scope = outcome.scope,
                )
                tokens.save(token)
                pendingAuthJson =
                    "{\"ok\":true,\"token\":" + GoogleAuth.tokenJson(token.value, token.expiresAt, token.scope) + "}"
                deliverAuthToWeb()
            }

            /* v1.1.12 · 코드는 앱이 만지지 않는다 — 웹앱이 Edge Function 으로 교환하고 토큰을 다시 내려 받는다. */
            is AuthOutcome.Code -> {
                pendingAuthJson = "{\"ok\":true,\"mode\":\"code\",\"query\":\"" +
                    GoogleAuth.jsonEscape(outcome.query) + "\",\"redirectUri\":\"" +
                    GoogleAuth.jsonEscape(GoogleAuth.REDIRECT_URI) + "\"}"
                deliverAuthToWeb(authCallback = "CoupleDroid.onAuthCode")
            }

            is AuthOutcome.Failure -> failAuth(friendlyFailure(outcome.error))
            AuthOutcome.Timeout -> failAuth("Google 승인 시간이 지났어요. 다시 시도해 주세요")
        }
    }

    private fun failAuth(message: String) {
        val json = "{\"ok\":false,\"error\":\"" + GoogleAuth.jsonEscape(message) + "\"}"
        if (pageReady && ::webView.isInitialized) {
            evaluateCallback("CoupleDroid.onAuth", json)
        } else {
            pendingAuthJson = json
            showToast(message)
        }
    }

    private fun friendlyFailure(code: String): String = when (code) {
        "no_server", "server_closed", "empty" -> "Google 승인 결과를 받지 못했어요. 다시 시도해 주세요"
        else -> GoogleAuth.errorMessage(code)
    }

    /**
     * 승인 화면 주소를 리디렉션 없이 한 번 열어 보고, 돌아온 Location 에 `redirect_uri_mismatch` 가 있으면
     * 콘솔 등록이 빠진 것으로 본다. 네트워크 문제로 확인하지 못하면 그냥 진행한다(막지 않는다).
     */
    private fun probeRedirectMismatch(authUrl: String): Boolean {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(authUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 6000
                readTimeout = 6000
            }
            val code = connection.responseCode
            if (code in 300..399) GoogleAuth.isRedirectMismatch(connection.getHeaderField("Location"))
            else false
        } catch (e: Exception) {
            false
        } finally {
            try {
                connection?.disconnect()
            } catch (e: Exception) {
                // 무시
            }
        }
    }

    private fun openExternal(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            showToast("브라우저를 찾지 못했어요")
            authBusy = false
        }
    }

    /** 승인 결과를 받은 뒤 앱으로 다시 데려온다(브라우저가 남아 있으면 한 번만 시도). */
    private fun bringAppToFrontIfAway() {
        try {
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    action = Intent.ACTION_MAIN
                    addCategory(Intent.CATEGORY_LAUNCHER)
                    addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                },
            )
        } catch (e: Exception) {
            // 안드로이드 10+ 는 백그라운드에서 화면 띄우기를 제한한다 — 안내 페이지의 버튼으로도 돌아올 수 있다.
        }
    }

    private fun closeAuth() {
        try {
            authServer?.close()
        } catch (e: Exception) {
            // 무시
        }
        authServer = null
        authThread = null
    }

    /* ------------------------------------------------------- 딥링크 · 토큰 */

    /** @return 앱 안에서 처리했으면 true(주소를 직접 열지 않음) */
    private fun handleDeepLink(intent: Intent?): Boolean {
        val data = intent?.data ?: return false
        val url = data.toString()
        // v1.1.0 은 이메일 로그인(Supabase Auth)으로 바뀌어 초대 링크·방 ID 가 없다.
        // 앱이 처리하는 딥링크는 Google 승인 복귀(`couplediary://oauth/done`) 하나뿐이다.
        if (RestLink.isOAuthReturn(url)) {
            if (pageReady) flushPendingAuth()
            return true
        }
        return false
    }

    fun currentTokenJson(): String {
        val token = tokens.load() ?: return ""
        if (!token.isValid()) return ""
        return GoogleAuth.tokenJson(token.value, token.expiresAt, token.scope)
    }

    /* ------------------------------------------- v1.1.8 · 기기 ID / v1.1.11 · 알림 */

    private lateinit var prefs: CouplePrefs

    /** Android 13+ 알림 권한 요청 결과 — 웹의 알림 카드를 바로 다시 그린다. */
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (::webView.isInitialized) {
            webView.evaluateJavascript("window.App && App.refreshNotifyCard && App.refreshNotifyCard()", null)
        }
    }

    /** 웹앱(WebView)과 같은 기기 고유 ID — 처음 한 번 만들고 계속 같은 값을 쓴다. */
    fun deviceId(): String = prefs.deviceId()

    fun deviceName(): String = prefs.deviceName()

    fun notifyStateJson(): String = UpdatePush.stateJson(this)

    /** 설정 카드의 `🔔 상대방 업데이트 알림` 켜기/끄기. */
    fun setUpdateNotify(enabled: Boolean): String {
        prefs.setNotifyEnabled(enabled)
        if (enabled) {
            requestNotifyPermission()
            FcmRegistration.registerAsync(this)
        } else {
            FcmRegistration.setEnabledAsync(this, false)
        }
        return notifyStateJson()
    }

    fun requestNotifyPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) return
        runOnUiThread { runCatching { askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) } }
    }

    /* ------------------------------------------------------------- 사진 저장 */

    /**
     * v1.1.12 · 웹앱이 서버(Edge Function)에서 받은 Access Token 을 앱에도 넘겨 준다.
     * 앱은 이 토큰으로 썸네일·사진 저장을 직접 한다(앱이 Edge Function 을 부르지 않는다).
     * { ok, value, exp, scope } — ok=false 면 지운다.
     */
    fun saveDriveTokenFromWeb(json: String?) {
        val obj = try {
            Json.parse(json.orEmpty()) as? JsonValue.Obj
        } catch (e: Exception) {
            null
        } ?: return
        val ok = (obj["ok"] as? JsonValue.Bool)?.value ?: false
        val value = obj.string("value").orEmpty()
        if (!ok || value.isEmpty()) {
            tokens.clear()
            return
        }
        val exp = (obj["exp"] as? JsonValue.Num)?.long ?: 0L
        tokens.save(
            DriveToken(
                value = value,
                expiresAt = if (exp > 0) exp else System.currentTimeMillis() + 3600_000,
                scope = obj.string("scope").orEmpty(),
            ),
        )
    }

    fun downloadDriveFileFromWeb(fileId: String?, name: String?) {
        val id = fileId.orEmpty().trim()
        if (id.isEmpty()) return
        val safeName = Saving.sanitizeName(name, "photo")
        Thread {
            val message = try {
                saveDriveFile(id, safeName)
            } catch (t: Throwable) {
                Log.w(TAG, "사진을 저장하지 못했어요", t)
                "사진을 저장하지 못했어요"
            }
            runOnUiThread { showToast(message) }
        }.apply { isDaemon = true }.start()
    }

    private fun saveDriveFile(fileId: String, name: String): String {
        val token = tokens.load()
        if (token == null || !token.isValid()) return "Google 연결이 필요해요"
        val connection = drive.openMedia(fileId, token) ?: return "사진을 받지 못했어요"
        try {
            if (connection.responseCode !in 200..299) {
                return "사진을 받지 못했어요 (" + connection.responseCode + ")"
            }
            val mime = connection.contentType.orEmpty().substringBefore(';').trim()
                .ifEmpty { Saving.mimeByName(name) }
            return storeStream(name, mime) { out -> connection.inputStream.use { it.copyTo(out) } }
        } finally {
            try {
                connection.disconnect()
            } catch (e: Exception) {
                // 무시
            }
        }
    }

    fun saveDataUrlFromWeb(name: String?, dataUrl: String?) {
        val safeName = Saving.sanitizeName(name, "우리둘-백업.json")
        val decoded = Saving.decodeDataUrl(dataUrl)
        if (decoded == null) {
            showToast("내보낼 자료를 읽지 못했어요")
            return
        }
        Thread {
            val message = try {
                val (mime, bytes) = decoded
                storeBytes(safeName, mime.ifEmpty { Saving.mimeByName(safeName) }, bytes)
            } catch (t: Throwable) {
                Log.w(TAG, "파일을 저장하지 못했어요", t)
                "파일을 저장하지 못했어요"
            }
            runOnUiThread { showToast(message) }
        }.apply { isDaemon = true }.start()
    }

    private fun storeBytes(name: String, mime: String, bytes: ByteArray): String =
        storeStream(name, mime) { out -> out.write(bytes) }

    /**
     * 사진은 Pictures/우리 둘, 그 밖은 Download/우리 둘 에 넣는다.
     * Android 10(Q)부터는 MediaStore 로 저장해 갤러리·파일 앱에 바로 보이고, 그 전 버전은 앱 전용 폴더를 쓴다.
     */
    private fun storeStream(name: String, mime: String, write: (java.io.OutputStream) -> Unit): String {
        val relative = Saving.relativePath(mime, Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_DOWNLOADS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val isImage = Saving.isImage(mime)
            val collection = if (isImage) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(collection, values) ?: throw IOException("insert failed")
            contentResolver.openOutputStream(uri)?.use { out -> write(out) } ?: throw IOException("open failed")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            contentResolver.update(uri, values, null, null)
            return "저장했어요 · " + relative + "/" + name
        }
        val base = if (Saving.isImage(mime)) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS
        val rootDir = getExternalFilesDir(base) ?: filesDir
        val dir = File(rootDir, Saving.FOLDER_NAME)
        if (!dir.exists() && !dir.mkdirs()) throw IOException("mkdir failed")
        val file = File(dir, name)
        file.outputStream().use { out -> write(out) }
        return "저장했어요 · " + file.absolutePath
    }

    /* --------------------------------------------------------------- 기타 */

    fun openWebVersion() {
        runOnUiThread {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RestLink.WEB_URL)))
            } catch (e: Exception) {
                showToast("브라우저를 찾지 못했어요")
            }
        }
    }

    fun copyToClipboard(label: String, value: String, message: String) {
        runOnUiThread {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText(label, value))
            showToast(message)
        }
    }

    fun showToast(message: String) {
        if (message.isBlank()) return
        runOnUiThread {
            Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun handleBack() {
        // v1.1.16 · 동영상 전체 화면이면 먼저 전체 화면을 닫는다.
        if (customOverlay != null) {
            hideCustomView()
            return
        }
        if (!::webView.isInitialized) {
            finish()
            return
        }
        webView.evaluateJavascript(BACK_TO_WEB_JS) { result ->
            val webHandled = result == "true"
            when (BackStep.decide(webHandled, webView.canGoBack(), lastExitHintAt, System.currentTimeMillis())) {
                BackStep.Action.WEB, BackStep.Action.HISTORY -> {
                    if (!webHandled && webView.canGoBack()) webView.goBack()
                }

                BackStep.Action.EXIT_HINT -> {
                    lastExitHintAt = System.currentTimeMillis()
                    showToast("한 번 더 누르면 앱을 닫아요")
                }

                BackStep.Action.FINISH -> {
                    lastExitHintAt = 0L
                    finish()
                }
            }
        }
    }

    companion object {
        private const val TAG = "OurTwoMain"
        private const val HOST = "appassets.androidplatform.net"

        /** 위젯 → 앱 extra. 값은 [WidgetRequests] 가 웹에 넘길 JSON 으로 바꾼다. */
        const val EXTRA_WIDGET_DAY = "com.couplediary.ourtwo.extra.WIDGET_DAY"
        const val EXTRA_WIDGET_ADD = "com.couplediary.ourtwo.extra.WIDGET_ADD"
        const val EXTRA_WIDGET_CALENDAR = "com.couplediary.ourtwo.extra.WIDGET_CALENDAR"
        const val EXTRA_WIDGET_DDAY = "com.couplediary.ourtwo.extra.WIDGET_DDAY"
        const val EXTRA_WIDGET_SYNC = "com.couplediary.ourtwo.extra.WIDGET_SYNC"

        /** 위젯 `설정`(길게 눌러 설정·새 위젯 추가) — 값은 아래 둘 중 하나. */
        const val EXTRA_WIDGET_SETTINGS = "com.couplediary.ourtwo.extra.WIDGET_SETTINGS"
        const val WIDGET_SETTINGS_MONTH = "month"
        const val WIDGET_SETTINGS_DDAY = "dday"
        private const val START_URL = "https://$HOST/index.html"
        private const val AUTH_TIMEOUT_MS = 300_000

        private const val REDIRECT_HINT =
            "Google 콘솔 → 사용자 인증 정보 → OAuth 클라이언트의 '승인된 리디렉션 URI'에 " +
                "http://127.0.0.1:8765/oauth2redirect 를 추가해 주세요. " +
                "설정 화면의 'Google 리디렉션 주소 복사'로 주소를 복사할 수 있어요."

        /** 웹앱에 열린 라이트박스·모달·시트·사진 탭의 달 폴더를 한 단계씩 닫는다
         *  (assets/android/bridge.js → window.__coupleBackStep). true 면 앱은 종료하지 않는다. */
        private const val BACK_TO_WEB_JS =
            "(function(){try{return !!(window.__handleCoupleBack&&window.__handleCoupleBack());}catch(e){return false}})()"
    }
}
