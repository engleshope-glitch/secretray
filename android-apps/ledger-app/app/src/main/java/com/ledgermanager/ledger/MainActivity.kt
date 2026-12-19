package com.ledgermanager.ledger

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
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
import com.ledgermanager.ledger.card.CardUiNotifier
import com.ledgermanager.ledger.core.BackupFile
import com.ledgermanager.ledger.core.QuickEntry
import com.ledgermanager.ledger.data.AuthSession
import com.ledgermanager.ledger.data.CardPrefs
import com.ledgermanager.ledger.ui.InsetsPolicy
import com.ledgermanager.ledger.work.CardDrainScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.io.ByteArrayInputStream

/**
 * 뒤로가기에서 웹앱에 열린 모달·바텀시트가 있는지 묻는다.
 * 있으면 웹이 한 단계 닫고 `true`, 없으면 `false` 를 돌려줘 네이티브 기본 동작(히스토리/종료)으로 넘긴다.
 * (웹 쪽 구현: index.html 의 `window.__handleLedgerBack`)
 */
private const val BACK_TO_WEB_JS =
    "(function(){try{return !!(window.__handleLedgerBack&&window.__handleLedgerBack());}catch(e){return false}})()"

/**
 * 홈 화면 `빠른 기록(+)` 위젯에서 들어왔을 때 웹앱에 보내는 신호.
 * 웹의 `window.__openQuickEntry()` 가 열린 모달·바텀시트·드롭다운을 모두 닫고 내역 탭 빠른 기록 입력칸으로 데려간다.
 * (웹이 오래된 경우를 대비해 LedgerApp.focusQuickEntry 로 한 번 더 시도한다)
 */
private const val OPEN_QUICK_ENTRY_JS =
    "(function(){try{" +
        "if(window.__openQuickEntry&&window.__openQuickEntry())return true;" +
        "return !!(window.LedgerApp&&LedgerApp.focusQuickEntry&&LedgerApp.focusQuickEntry());" +
        "}catch(e){return false}})()"

/**
 * 가계부 본체(v2.21)를 앱 안의 WebView 로 띄우는 화면.
 *
 * - 페이지는 `assets/www/index.html` 에 들어 있고, `https://appassets.androidplatform.net/` 로
 *   직접 가로채서 연다. https 출처라서 웹앱의 저장(localStorage)·클립보드·클라우드 통신이
 *   PC 브라우저와 똑같이 동작한다.
 * - 홈 화면 `빠른 기록(+)` 위젯에서 오면([QuickEntry]) 금액 입력칸에 바로 입력할 수 있게 스크롤·포커스한다.
 * - 웹앱에는 `LedgerAndroid` 라는 작은 다리만 붙는다(앱 설정 열기 · 웹 버전 열기/주소 복사 · PC용 링크 복사/공유 · JSON 백업 저장).
 */
class MainActivity : ComponentActivity() {

    private lateinit var root: FrameLayout
    private lateinit var webView: WebView
    private val prefs by lazy { CardPrefs(this) }
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var pageReady = false
    private var pendingQuickEntry = false
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null

    /** 페이지에 넘긴 하단 안전영역(CSS px). -1 이면 아직 계산 전. */
    private var pageSafeAreaCss = -1

    private val pickFile = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val callback = fileChooserCallback
        fileChooserCallback = null
        callback?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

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
            // 아래쪽은 한 곳에서만 비운다(예전에는 네이티브 패딩과 웹의 env(safe-area-inset-bottom)이
            // 겹쳐 탭 바가 위로 떴다). 키보드가 올라오면 웹뷰를 키보드 위까지만 줄이고,
            // 그 외에는 웹뷰를 화면 끝까지 채운 뒤 페이지가 --safe-b 로 내비게이션 바만큼 비운다.
            view.setPadding(
                bars.left,
                bars.top,
                bars.right,
                InsetsPolicy.webViewBottomPadding(ime.bottom, bars.bottom),
            )
            applyPageSafeArea(
                InsetsPolicy.pageSafeAreaBottom(resources.displayMetrics.density, ime.bottom, bars.bottom),
            )
            insets
        }

        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        // v1.0.21 — 첫 값은 시스템 야간 설정. 페이지가 뜨면 웹의 화면 테마(자동/라이트/다크)가
        // LedgerAndroid.setTheme(...) 으로 알려 와 상태바·내비게이션 바 아이콘과 배경을 맞춘다.
        applyBarTheme(night)

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (!::webView.isInitialized) {
                        finish()
                        return
                    }
                    // ① 열린 모달/바텀시트가 있으면 웹이 최상위 것부터 한 단계 닫는다.
                    // ② 없을 때만 웹 히스토리 뒤로 / 앱 종료로 넘어간다.
                    webView.evaluateJavascript(BACK_TO_WEB_JS) { result ->
                        if (result == "true") return@evaluateJavascript
                        if (webView.canGoBack()) webView.goBack() else finish()
                    }
                }
            },
        )

        pendingQuickEntry = QuickEntry.shouldOpenQuickEntry(
            intent?.action,
            intent?.getBooleanExtra(QuickEntry.EXTRA_OPEN_QUICK_ENTRY, false) == true,
        )
        // v1.0.5 — 앱 첫 화면은 ⚙ 설정 › 시작 화면을 따르지만, 위젯으로 들어온 콜드 스타트는
        // 그 설정을 무시하고 첫 화면부터 내역 › 빠른 기록으로 간다(?quick=1).
        webView.loadUrl(QuickEntry.launchUrl(START_URL, pendingQuickEntry))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // 백그라운드에 있던 앱을 위젯으로 다시 열어도 내려놓았던 화면(결산 탭·설정 모달)이 아니라
        // 빠른 기록 입력으로 가도록, 페이지가 살아 있으면 곧바로 웹에 신호를 보낸다.
        if (QuickEntry.shouldOpenQuickEntry(
                intent.action,
                intent.getBooleanExtra(QuickEntry.EXTRA_OPEN_QUICK_ENTRY, false),
            )
        ) {
            pendingQuickEntry = true
            if (::webView.isInitialized) {
                webView.post { focusQuickEntryIfReady() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 앱으로 돌아올 때마다 위젯·설정 화면 상태를 최신으로 맞춘다.
        if (::webView.isInitialized) {
            webView.onResume()
            webView.evaluateJavascript("window.LedgerApp&&LedgerApp.pushState&&LedgerApp.pushState()", null)
            // 앱을 보고 있는 동안 카드 결제가 기록되면 화면에 바로 반영한다.
            CardUiNotifier.attach {
                webView.post {
                    webView.evaluateJavascript(
                        "window.LedgerApp&&LedgerApp.refreshCardAlerts&&LedgerApp.refreshCardAlerts()",
                        null,
                    )
                }
            }
        }
    }

    override fun onPause() {
        CardUiNotifier.detach()
        if (::webView.isInitialized) webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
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
            userAgentString = userAgentString + " LedgerApp/" + BuildConfig.VERSION_NAME
        }
        webView.isVerticalScrollBarEnabled = true
        webView.addJavascriptInterface(Bridge(), "LedgerAndroid")
        webView.webViewClient = LedgerWebViewClient()
        webView.webChromeClient = LedgerChromeClient()
    }

    private inner class LedgerWebViewClient : WebViewClient() {

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url ?: return null
            if (url.host != HOST) return null
            val path = url.path.orEmpty().trimStart('/').ifEmpty { "index.html" }
            return assetResponse(path)
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url ?: return false
            if (url.host == HOST) return false
            // 바깥 링크는 브라우저로 넘긴다(앱 안에서 낯선 페이지를 열지 않도록).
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
            view?.evaluateJavascript(
                "window.LedgerApp&&LedgerApp.pushState&&LedgerApp.pushState()",
                null,
            )
            pushPageSafeArea()
            if (pendingQuickEntry) focusQuickEntryIfReady()
        }

        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
            Log.w(TAG, "웹 화면 프로세스가 정리되어 다시 엽니다")
            root.removeView(webView)
            webView.destroy()
            pageReady = false
            buildWebView()
            webView.loadUrl(QuickEntry.launchUrl(START_URL, pendingQuickEntry))
            Toast.makeText(this@MainActivity, "화면을 다시 불러왔어요", Toast.LENGTH_SHORT).show()
            return true
        }
    }

    private inner class LedgerChromeClient : WebChromeClient() {

        override fun onShowFileChooser(
            webView: WebView?,
            filePathCallback: ValueCallback<Array<Uri>>?,
            fileChooserParams: FileChooserParams?,
        ): Boolean {
            fileChooserCallback?.onReceiveValue(null)
            fileChooserCallback = filePathCallback
            return try {
                // JSON 백업 파일을 고를 수 있게 모든 파일을 연다(일부 파일 앱은 */* 만 허용).
                pickFile.launch("*/*")
                true
            } catch (e: Exception) {
                fileChooserCallback = null
                false
            }
        }

        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
            if (BuildConfig.DEBUG) Log.d(TAG, consoleMessage?.message().orEmpty())
            return true
        }
    }

    private fun assetResponse(path: String): WebResourceResponse {
        val clean = path.substringBefore('?').substringBefore('#')
        try {
            val stream = assets.open("www/" + clean)
            return WebResourceResponse(mimeOf(clean), "UTF-8", stream)
        } catch (e: IOException) {
            // 없으면 아래 404
        }
        return WebResourceResponse(
            "text/plain",
            "UTF-8",
            404,
            "Not Found",
            mapOf("Cache-Control" to "no-store"),
            ByteArrayInputStream("Not found".toByteArray()),
        )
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

    /* ------------------------------------------------------------ 테마 (v1.0.21) */

    /**
     * 웹앱의 화면 테마에 맞춰 상태바·내비게이션 바 아이콘 색(어두운 테마면 밝은 아이콘)과
     * WebView 배경을 바꾼다. 테마를 "자동"으로 둔 경우 웹이 시스템 설정을 따라 계산한 값을 보낸다.
     */
    private fun applyBarTheme(dark: Boolean) {
        WindowInsetsControllerCompat(window, root).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        val bg = ContextCompat.getColor(this, if (dark) R.color.app_bg_dark else R.color.app_bg)
        root.setBackgroundColor(bg)
        if (::webView.isInitialized) webView.setBackgroundColor(bg)
    }

    /* ------------------------------------------------------------ 하단 안전영역 */

    /** 계산된 하단 안전영역(CSS px)을 기억해 두고, 화면이 준비됐으면 페이지에 넘긴다. */
    private fun applyPageSafeArea(bottomCss: Int) {
        if (bottomCss == pageSafeAreaCss) return
        pageSafeAreaCss = bottomCss
        pushPageSafeArea()
    }

    private fun pushPageSafeArea() {
        if (!pageReady || pageSafeAreaCss < 0 || !::webView.isInitialized) return
        webView.evaluateJavascript(
            "(function(){try{return window.LedgerApp&&LedgerApp.setSafeArea?LedgerApp.setSafeArea($pageSafeAreaCss):null;}catch(e){return null;}})()",
            null,
        )
    }

    /** 위젯에서 왔을 때 금액 입력칸으로. 페이지가 아직이면 onPageFinished 에서 다시 부른다. */
    private fun focusQuickEntryIfReady() {
        if (!pageReady || !::webView.isInitialized) return
        pendingQuickEntry = false
        val js = OPEN_QUICK_ENTRY_JS
        webView.evaluateJavascript(js) { result ->
            if (result != "true") {
                webView.postDelayed({
                    webView.evaluateJavascript(js, null)
                    showKeyboard()
                }, 500)
            } else {
                webView.postDelayed({ showKeyboard() }, 250)
            }
        }
    }

    private fun showKeyboard() {
        try {
            webView.requestFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(webView, InputMethodManager.SHOW_IMPLICIT)
        } catch (e: Exception) {
            // 키보드가 안 뜨더라도 금액칸은 포커스된 상태다 — 화면을 한 번 누르면 바로 입력된다.
        }
    }

    /* ------------------------------------------------------------------ 웹앱 ↔ 앱 다리 */

    inner class Bridge {

        /** 웹앱이 로그인 정보·개인 토큰을 넘겨 준다(5초마다, 그리고 화면이 돌아올 때). */
        @JavascriptInterface
        fun onPageState(authJson: String?, cardToken: String?) {
            try {
                val session = AuthSession.fromJson(authJson)
                if (session != null) {
                    prefs.saveSession(session)
                } else if (authJson.isNullOrBlank()) {
                    prefs.saveSession(null)
                }
                if (!cardToken.isNullOrBlank() && cardToken != prefs.webhookToken) {
                    prefs.webhookToken = cardToken
                }
                if (session != null && prefs.loadQueue().isNotEmpty()) {
                    CardDrainScheduler.schedule(this@MainActivity)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "로그인 정보를 읽지 못했어요", t)
            }
        }

        /**
         * v1.0.21 — 웹의 화면 테마(자동/라이트/다크)를 앱 상태바·내비게이션 바에 반영한다.
         * 웹 index.html 의 applyTheme() 이 `LedgerAndroid.setTheme('dark' | 'light')` 로 부른다.
         */
        @JavascriptInterface
        fun setTheme(mode: String?) {
            val dark = mode == "dark"
            runOnUiThread {
                if (!isDestroyed) applyBarTheme(dark)
            }
        }

        @JavascriptInterface
        fun openAppSettings() {
            runOnUiThread {
                startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
            }
        }

        /** ⚙ 설정 › 🎨 위젯 설정 — ＋ 빠른 기록 위젯 모양 설정 화면을 바로 연다(v1.0.8 분리). */
        @JavascriptInterface
        fun openWidgetStyleSettings() {
            runOnUiThread {
                startActivity(Intent(this@MainActivity, WidgetStyleActivity::class.java))
            }
        }

        /** ⚙ 설정 › 🌐 웹 버전으로 열기 — 기기 기본 브라우저(ACTION_VIEW)로 배포된 웹앱을 연다(v1.0.10). */
        @JavascriptInterface
        fun openWebVersion() {
            runOnUiThread {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(WEB_URL)))
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "브라우저를 찾지 못했어요", Toast.LENGTH_SHORT).show()
                }
            }
        }

        /** ⚙ 설정 › 주소 복사 — 웹앱 주소를 클립보드에 넣고 토스트로 알린다(v1.0.10). */
        @JavascriptInterface
        fun copyWebLink() {
            runOnUiThread {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("가계부 웹 주소", WEB_URL))
                Toast.makeText(this@MainActivity, "웹 주소를 복사했어요", Toast.LENGTH_SHORT).show()
            }
        }

        @JavascriptInterface
        fun copyPcLink() {
            runOnUiThread {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("가계부 PC 링크", PC_LINK))
                Toast.makeText(this@MainActivity, "PC용 링크를 복사했어요", Toast.LENGTH_SHORT).show()
            }
        }

        @JavascriptInterface
        fun sharePcLink() {
            runOnUiThread {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, PC_LINK)
                    putExtra(Intent.EXTRA_SUBJECT, "가계부")
                }
                try {
                    startActivity(Intent.createChooser(send, "PC용 링크 공유"))
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "공유할 앱을 찾지 못했어요", Toast.LENGTH_SHORT).show()
                }
            }
        }

        /** JSON 백업을 다운로드 폴더에 저장한다(브라우저 다운로드 대신). */
        @JavascriptInterface
        fun saveBackup(name: String?, content: String?) {
            saveTextFile(name, content, BackupFile.FALLBACK_JSON)
        }

        /** v1.0.15 — 내역 CSV 를 다운로드 폴더에 저장한다(`text/csv`). */
        @JavascriptInterface
        fun saveCsv(name: String?, content: String?) {
            saveTextFile(name, content, BackupFile.FALLBACK_CSV)
        }

        /** 백업·CSV 저장 길 — 이름을 다듬고 확장자에 맞는 MIME 으로 다운로드 폴더에 넣는다. */
        private fun saveTextFile(name: String?, content: String?, fallbackName: String) {
            if (content.isNullOrEmpty()) return
            val safeName = BackupFile.safeDownloadName(name, fallbackName)
            val kind = BackupFile.kindLabel(safeName)
            ioScope.launch {
                val where = try {
                    saveToDownloads(safeName, content, BackupFile.mimeFor(safeName))
                } catch (t: Throwable) {
                    Log.w(TAG, "$kind 을 저장하지 못했어요", t)
                    ""
                }
                runOnUiThread {
                    val message = if (where.isNotEmpty()) "$kind 을 저장했어요 · $where" else "$kind 을 저장하지 못했어요"
                    Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun toast(message: String?) {
            if (message.isNullOrBlank()) return
            runOnUiThread { Toast.makeText(this@MainActivity, message, Toast.LENGTH_SHORT).show() }
        }
    }

    private fun saveToDownloads(name: String, content: String, mime: String): String {
        val bytes = content.toByteArray(Charsets.UTF_8)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("insert failed")
            contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            contentResolver.update(uri, values, null, null)
            "다운로드/" + name
        } else {
            val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, name)
            file.writeBytes(bytes)
            file.absolutePath
        }
    }

    companion object {
        private const val TAG = "LedgerMain"
        private const val HOST = "appassets.androidplatform.net"
        private const val START_URL = "https://$HOST/index.html"

        /** PC 에서 같은 장부를 보는 링크(웹앱 배포 주소). */
        const val PC_LINK = "https://engleshope-glitch.github.io/ledger/"

        /** v1.0.10 — `⚙ 설정 › 🌐 웹 버전` 카드가 기본 브라우저로 여는 주소(PC_LINK 와 같은 웹앱). */
        const val WEB_URL = PC_LINK

        const val PREFS_CARD = "ledger_card"
    }
}
