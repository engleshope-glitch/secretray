package com.carlog.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.DownloadManager
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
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
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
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
import com.carlog.app.alarm.AlertPrefs
import com.carlog.app.alarm.MaintNotifier
import com.carlog.app.alarm.MaintScheduler
import com.carlog.app.core.AlertSettings
import com.carlog.app.core.ExportFile
import com.carlog.app.core.FilePickerMimes
import com.carlog.app.core.SoonMode
import com.carlog.app.core.WebBridgeScript
import com.carlog.app.ui.InsetsPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * 차계부 웹앱(v1.0.1)을 앱 안의 WebView 로 띄우는 화면.
 *
 * - 페이지는 `assets/www/index.html` 에 **웹 버전과 같은 파일**이 들어 있고,
 *   `https://appassets.androidplatform.net/` 로 가로채서 연다. https 출처라서
 *   localStorage·fetch(Supabase)·Blob 이 PC 브라우저와 똑같이 동작한다.
 * - 페이지는 한 글자도 고치지 않는다. 안드로이드에만 필요한 네 가지를 주입 스크립트로 붙인다.
 *   1) JSON/CSV 내보내기 → 앱 다리(`CarLogAndroid.saveFile`)로 파일 저장·공유
 *   2) 뒤로가기 → 열린 시트 먼저 닫기
 *   3) 하단 안전영역(`--safe`) → 앱이 계산한 값으로 고정
 *   4) 소모품 교체 시점 요약 → 앱으로 넘겨 매일 알림 점검(WorkManager)에 쓰고,
 *      설정 시트에 '알림' 칸을 덧붙인다.
 * - 알림을 누르면 이 화면이 열리면서 소모품 탭으로 이동한다.
 */
class MainActivity : ComponentActivity() {

    private lateinit var root: FrameLayout
    private lateinit var webView: WebView
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val prefs by lazy { AlertPrefs(this) }

    private var pageReady = false
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null

    /** 페이지에 넘긴 하단 안전영역(CSS px). -1 이면 아직 계산 전. */
    private var pageSafeAreaCss = -1

    /** Android 9 이하에서 저장 권한을 기다리는 파일. */
    private var pendingLegacySave: Pair<String, ByteArray>? = null

    /** 알림을 눌러 열렸는지 — 페이지가 준비되면 소모품 화면으로 보낸다. */
    private var pendingOpenMaint = false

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
            val settings = prefs.settings()
            if (granted) {
                MaintScheduler.schedule(this, settings, replace = true)
                toast("알림을 켰어요 · 매일 ${settings.timeText}")
            } else {
                toast("알림 권한이 없어 알림을 보낼 수 없어요. 설정 › 알림에서 허용할 수 있어요")
            }
            pushAlertRow(settings)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        root = FrameLayout(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.app_bg))
        }
        setContentView(root)

        buildWebView()
        MaintNotifier.ensureChannel(this)

        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            // 위는 상태 바 높이만큼 내리고, 아래는 키보드가 올라왔을 때만 줄인다(그 외에는 페이지가 --safe 로 비운다).
            view.setPadding(
                bars.left,
                InsetsPolicy.topPadding(bars.top),
                bars.right,
                InsetsPolicy.webViewBottomPadding(ime.bottom, bars.bottom),
            )
            applyPageSafeArea(
                InsetsPolicy.pageSafeAreaBottom(resources.displayMetrics.density, ime.bottom, bars.bottom),
            )
            insets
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

        readIntent(intent)
        webView.loadUrl(START_URL)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
        if (pendingOpenMaint && pageReady) openMaintView()
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) {
            webView.onResume()
            // 화면으로 돌아오면 페이지가 다시 그려졌을 수 있어 주입·안전영역을 한 번 더 맞춘다.
            if (pageReady) injectAppScripts()
            pushPageSafeArea()
        }
        // 앱을 열 때마다 매일 점검 작업이 걸려 있는지 확인한다(지워졌으면 다시 건다).
        MaintScheduler.schedule(this, prefs.settings(), replace = false)
    }

    override fun onPause() {
        if (::webView.isInitialized) {
            // 마지막 화면 상태로 교체 시점 요약을 한 번 더 넘겨 둔다(알림 계산용).
            webView.evaluateJavascript(
                "(function(){try{return window.__carLogPushAlerts?window.__carLogPushAlerts():false;}catch(e){return false;}})()",
                null,
            )
            webView.onPause()
        }
        super.onPause()
    }

    override fun onDestroy() {
        if (::webView.isInitialized) {
            root.removeView(webView)
            webView.destroy()
        }
        super.onDestroy()
    }

    private fun readIntent(intent: Intent?) {
        if (intent?.getStringExtra(MaintNotifier.EXTRA_OPEN) == MaintNotifier.OPEN_MAINT) {
            pendingOpenMaint = true
        }
    }

    private fun applyBarAppearance() {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, root).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }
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
            // 입력칸을 누를 때 화면이 확대되지 않게(폰에서 폼이 밀리는 원인).
            textZoom = 100
            userAgentString = userAgentString + " CarLogApp/" + BuildConfig.VERSION_NAME
        }
        webView.isVerticalScrollBarEnabled = true
        webView.addJavascriptInterface(Bridge(), WebBridgeScript.BRIDGE_NAME)
        webView.webViewClient = CarLogWebViewClient()
        webView.webChromeClient = CarLogChromeClient()
        webView.setDownloadListener { url, _, contentDisposition, mimeType, _ ->
            // 페이지의 JSON/CSV 내보내기는 아래 주입 스크립트가 가로채므로 여기 오지 않는다.
            // 그 밖의 내려받기만 시스템 다운로드로 넘긴다.
            if (url.startsWith("blob:")) {
                toast("파일은 화면의 '내보내기' 버튼으로 저장해 주세요")
            } else {
                enqueueDownload(url, contentDisposition, mimeType)
            }
        }
    }

    private inner class CarLogWebViewClient : WebViewClient() {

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
            } catch (e: ActivityNotFoundException) {
                true
            }
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            pageReady = true
            injectAppScripts()
            pushPageSafeArea()
            if (pendingOpenMaint) openMaintView()
            maybeAskNotificationPermission()
        }

        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
            Log.w(TAG, "웹 화면 프로세스가 정리되어 다시 엽니다")
            root.removeView(webView)
            webView.destroy()
            pageReady = false
            buildWebView()
            webView.loadUrl(START_URL)
            toast("화면을 다시 불러왔어요")
            return true
        }
    }

    private inner class CarLogChromeClient : WebChromeClient() {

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

    /** 페이지에 앱 전용 스크립트를 넣는다(여러 번 불러도 안전). */
    private fun injectAppScripts() {
        if (!pageReady || !::webView.isInitialized) return
        webView.evaluateJavascript(WebBridgeScript.EXPORT_HOOK, null)
        webView.evaluateJavascript(WebBridgeScript.ALERTS_HOOK, null)
        webView.evaluateJavascript(WebBridgeScript.SETTINGS_HOOK, null)
    }

    private fun openMaintView() {
        pendingOpenMaint = false
        webView.evaluateJavascript(WebBridgeScript.OPEN_MAINT_JS, null)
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

    /* ------------------------------------------------------------------ 웹앱 ↔ 앱 다리 */

    inner class Bridge {

        /**
         * 페이지가 만든 백업(JSON)·내보내기(JSON/CSV) 파일을 다운로드 폴더에 저장한다.
         * 저장한 뒤 "공유" / "확인" 을 고르게 해서 카톡·메일로 바로 보낼 수 있게 한다.
         */
        @JavascriptInterface
        fun saveFile(name: String?, mime: String?, base64: String?) {
            if (base64.isNullOrEmpty()) {
                toast("저장할 파일 내용이 없어요")
                return
            }
            val safeName = ExportFile.safeName(name)
            val bytes = try {
                ExportFile.decodeBase64(base64)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "파일 내용을 읽지 못했어요", e)
                toast("파일 내용을 읽지 못했어요")
                return
            }
            if (bytes.isEmpty()) {
                toast("저장할 파일 내용이 없어요")
                return
            }
            val mimeType = resolvedMime(safeName, mime)
            // 권한 요청·저장은 화면 스레드에서 시작한다(JS 다리는 WebView 스레드에서 불린다).
            runOnUiThread { persistAndOffer(safeName, mimeType, bytes) }
        }

        /** 페이지가 화면을 그릴 때마다 넘기는 소모품 교체 시점 요약. 저장해 두고 매일 점검에 쓴다. */
        @JavascriptInterface
        fun updateAlerts(snapshot: String?) {
            if (snapshot.isNullOrBlank()) return
            prefs.snapshotText = snapshot
            val settings = prefs.settings()
            if (settings.enabled) MaintScheduler.schedule(this@MainActivity, settings, replace = false)
        }

        /** 설정 시트에 보여 줄 알림 설정 한 줄. */
        @JavascriptInterface
        fun alertSummary(): String = prefs.settings().summary()

        /** 설정 시트의 '설정' 버튼 — 앱의 알림 설정 화면을 연다. */
        @JavascriptInterface
        fun openAlertSettings() {
            runOnUiThread { showAlertSettings() }
        }

        @JavascriptInterface
        fun toast(message: String?) {
            if (message.isNullOrBlank()) return
            runOnUiThread { Toast.makeText(this@MainActivity, message, Toast.LENGTH_SHORT).show() }
        }

        /** 앱 정보(버전) — 페이지가 필요로 하면 읽어 간다. */
        @JavascriptInterface
        fun version(): String = BuildConfig.VERSION_NAME
    }

    private fun resolvedMime(name: String, hint: String?): String {
        val fromName = ExportFile.mimeOf(name)
        if (fromName != ExportFile.OCTET_MIME) return fromName
        val clean = hint?.substringBefore(';')?.trim().orEmpty()
        return if (clean.contains('/')) clean else ExportFile.OCTET_MIME
    }

    /* ------------------------------------------------------------------ 알림 설정 */

    /** 첫 실행에서 한 번만 알림 권한을 여쭌다(Android 13+). */
    private fun maybeAskNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (prefs.permissionAsked) return
        if (MaintNotifier.canNotify(this)) return
        prefs.permissionAsked = true
        AlertDialog.Builder(this)
            .setTitle("소모품 교체 알림")
            .setMessage(
                "엔진오일·타이어 같은 소모품의 교체 시기와 임박한 항목을 매일 한 번 알려 드릴까요?\n\n" +
                    "알림은 이 기기에서만 울리고, 설정 › 알림에서 언제든 끌 수 있어요.",
            )
            .setPositiveButton("알림 받기") { _, _ ->
                requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            .setNegativeButton("나중에", null)
            .show()
    }

    /** 알림 설정 — 켜기/끄기 · 알림 시각 · 임박 기준. */
    private fun showAlertSettings() {
        var settings = prefs.settings()
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(10), dp(22), dp(2))
        }

        val switch = Switch(this).apply {
            text = "소모품 교체 알림 받기"
            isChecked = settings.enabled
        }

        val timeButton = Button(this).apply {
            text = "알림 시각 · ${settings.timeText}"
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            setOnClickListener { b ->
                TimePickerDialog(
                    this@MainActivity,
                    { _, hour, minute ->
                        settings = settings.copy(hour = hour, minute = minute)
                        (b as Button).text = "알림 시각 · ${settings.timeText}"
                    },
                    settings.hour,
                    settings.minute,
                    true,
                ).show()
            }
        }

        val modeButton = Button(this).apply {
            text = "알림 기준 · ${settings.mode.title}"
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            setOnClickListener { b ->
                val modes = SoonMode.entries
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("알림 기준")
                    .setSingleChoiceItems(
                        modes.map { it.title }.toTypedArray(),
                        modes.indexOf(settings.mode),
                    ) { dialog, which ->
                        settings = settings.copy(mode = modes[which])
                        (b as Button).text = "알림 기준 · ${settings.mode.title}"
                        dialog.dismiss()
                    }
                    .show()
            }
        }

        val help = TextView(this).apply {
            text = "앱을 열지 않아도 매일 한 번 점검해 알려 드려요.\n" +
                "‘교체 필요’는 주기(km·개월)를 넘긴 항목, ‘임박’은 설정한 기준 안에 들어온 항목이에요."
            setPadding(0, dp(6), 0, dp(4))
        }

        box.addView(switch)
        box.addView(timeButton)
        box.addView(modeButton)
        box.addView(help)

        val dialog = AlertDialog.Builder(this)
            .setTitle("소모품 교체 알림")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("저장", null)
            .setNegativeButton("취소", null)
            .setNeutralButton("미리 보기", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val next = settings.copy(enabled = switch.isChecked)
                saveAlertSettings(next)
                dialog.dismiss()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                if (!MaintNotifier.canNotify(this)) {
                    toast("알림 권한을 먼저 허용해 주세요")
                    requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    return@setOnClickListener
                }
                MaintNotifier.preview(this)
                toast("미리 보기 알림을 보냈어요")
            }
        }
        dialog.show()
    }

    private fun saveAlertSettings(settings: AlertSettings) {
        prefs.saveSettings(settings)
        MaintScheduler.schedule(this, settings, replace = true)
        if (!settings.enabled) {
            toast("소모품 교체 알림을 껐어요")
            pushAlertRow(settings)
            return
        }
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            toast("알림을 켰어요 · 매일 ${settings.timeText}")
        }
        pushAlertRow(settings)
    }

    /** 설정을 바꾼 뒤 열려 있는 설정 시트의 알림 줄을 새 값으로 고친다. */
    private fun pushAlertRow(settings: AlertSettings) {
        if (!pageReady || !::webView.isInitialized) return
        webView.evaluateJavascript(WebBridgeScript.alertRowJs(settings.summary()), null)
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
                webView.evaluateJavascript(WebBridgeScript.savedEventJs(name, saved.label), null)
                AlertDialog.Builder(this)
                    .setTitle("파일을 저장했어요")
                    .setMessage(saved.label + "\n" + humanSize(saved.bytes))
                    .setPositiveButton("공유") { _, _ -> share(saved) }
                    .setNegativeButton("확인", null)
                    .show()
            }.onFailure { t ->
                Log.w(TAG, "파일을 저장하지 못했어요", t)
                toast("파일을 저장하지 못했어요")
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
        val file = uniqueFile(dir, name)
        file.writeBytes(bytes)
        val uri = FileProvider.getUriForFile(this, packageName + ".fileprovider", file)
        return SavedFile(uri, "다운로드/" + file.name, file.name, bytes.size)
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val stem = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        var i = 1
        while (candidate.exists() && i < 500) {
            candidate = File(dir, if (ext.isEmpty()) "$stem ($i)" else "$stem ($i).$ext")
            i++
        }
        return candidate
    }

    private fun share(saved: SavedFile) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = resolvedMime(saved.name, null)
            putExtra(Intent.EXTRA_STREAM, saved.uri)
            putExtra(Intent.EXTRA_SUBJECT, "차계부")
            clipData = ClipData.newRawUri("차계부", saved.uri)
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
            val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(resolvedMime(name, mimeType))
                setTitle(name)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                CookieManager.getInstance().getCookie(url)?.let { addRequestHeader("Cookie", it) }
            }
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            toast("다운로드를 시작했어요 · 다운로드/$name")
        } catch (e: Exception) {
            Log.w(TAG, "다운로드를 시작하지 못했어요", e)
            toast("다운로드를 시작하지 못했어요")
        }
    }

    private fun toast(message: String) {
        runOnUiThread { Toast.makeText(this, message, Toast.LENGTH_SHORT).show() }
    }

    private fun humanSize(bytes: Int): String =
        if (bytes >= 1024 * 1024) String.format(Locale.KOREA, "%.1f MB", bytes / 1024f / 1024f)
        else String.format(Locale.KOREA, "%.0f KB", maxOf(1, bytes / 1024))

    data class SavedFile(val uri: Uri, val label: String, val name: String, val bytes: Int)

    companion object {
        private const val TAG = "CarLog"
        private const val HOST = "appassets.androidplatform.net"
        private const val START_URL = "https://appassets.androidplatform.net/index.html"
    }
}
