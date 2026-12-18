package com.panelinventory.app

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
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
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
import android.widget.FrameLayout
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
import com.panelinventory.app.core.ExportFile
import com.panelinventory.app.core.FilePickerMimes
import com.panelinventory.app.core.WebBridgeScript
import com.panelinventory.app.ui.InsetsPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * 복합판넬 원판 재고 관리 웹앱(v1.0.5)을 앱 안의 WebView 로 띄우는 화면.
 *
 * - 페이지는 `assets/www/index.html` 에 **웹 버전과 같은 파일**이 들어 있고,
 *   `https://appassets.androidplatform.net/` 로 가로채서 연다. https 출처라서
 *   localStorage·fetch(Supabase)·Blob 이 PC 브라우저와 똑같이 동작한다.
 * - 페이지는 한 글자도 고치지 않는다. 안드로이드에만 필요한 세 가지를 주입 스크립트로 붙인다.
 *   1) 내려받기(엑셀·CSV·JSON 백업) → 앱 다리(`PanelInventoryAndroid.saveXlsx`)로 파일 저장·공유
 *   2) 뒤로가기 → 열린 모달 먼저 닫기
 *   3) 하단 안전영역(`--safe-b`) → 앱이 계산한 값으로 고정
 */
class MainActivity : ComponentActivity() {

    private lateinit var root: FrameLayout
    private lateinit var webView: WebView
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var pageReady = false
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null

    /** 페이지에 넘긴 하단 안전영역(CSS px). -1 이면 아직 계산 전. */
    private var pageSafeAreaCss = -1

    /** Android 9 이하에서 저장 권한을 기다리는 파일. */
    private var pendingLegacySave: Pair<String, ByteArray>? = null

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
                toast("저장 권한이 없어 엑셀을 저장하지 못했어요")
            }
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
                override fun handleOnBackPressed() {
                    if (!::webView.isInitialized) {
                        finish()
                        return
                    }
                    // ① 열린 모달이 있으면 페이지가 한 단계 닫는다. ② 없을 때만 히스토리 뒤로 / 종료.
                    webView.evaluateJavascript(WebBridgeScript.BACK_JS) { result ->
                        if (result == "true") return@evaluateJavascript
                        if (webView.canGoBack()) webView.goBack() else finish()
                    }
                }
            },
        )

        webView.loadUrl(START_URL)
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) {
            webView.onResume()
            // 화면으로 돌아오면 페이지가 다시 그려졌을 수 있어 주입·안전영역을 한 번 더 맞춘다.
            if (pageReady) injectAppScripts()
            pushPageSafeArea()
        }
    }

    override fun onPause() {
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
            // 입력칸을 누를 때 화면이 확대되지 않게(폰에서 폼이 밀리는 원인).
            textZoom = 100
            userAgentString = userAgentString + " PanelInventoryApp/" + BuildConfig.VERSION_NAME
        }
        webView.isVerticalScrollBarEnabled = true
        webView.addJavascriptInterface(Bridge(), WebBridgeScript.BRIDGE_NAME)
        webView.webViewClient = PanelWebViewClient()
        webView.webChromeClient = PanelChromeClient()
        webView.setDownloadListener { url, _, contentDisposition, mimeType, _ ->
            // 페이지의 엑셀 내보내기는 아래 주입 스크립트가 가로채므로 여기 오지 않는다.
            // 그 밖의 내려받기(안내문·CSV 링크 등)만 시스템 다운로드로 넘긴다.
            if (url.startsWith("blob:")) {
                toast("엑셀은 화면의 '내보내기' 버튼으로 저장해 주세요")
            } else {
                enqueueDownload(url, contentDisposition, mimeType)
            }
        }
    }

    private inner class PanelWebViewClient : WebViewClient() {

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

    private inner class PanelChromeClient : WebChromeClient() {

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
         * 페이지가 만든 파일(엑셀·CSV·JSON 백업)을 다운로드 폴더에 저장한다.
         * 저장한 뒤 "공유" / "확인" 을 고르게 해서 카톡·메일로 바로 보낼 수 있게 한다.
         */
        @JavascriptInterface
        fun saveXlsx(name: String?, base64: String?) {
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
            // 권한 요청·저장은 화면 스레드에서 시작한다(JS 다리는 WebView 스레드에서 불린다).
            runOnUiThread { persistAndOffer(safeName, bytes) }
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

    private fun persistAndOffer(name: String, bytes: ByteArray) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingLegacySave = name to bytes
            requestWritePermission.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        ioScope.launch {
            val result = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    writeDownload(name, bytes)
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
                    .setTitle("엑셀을 저장했어요")
                    .setMessage(saved.label + "\n" + humanSize(saved.bytes))
                    .setPositiveButton("공유") { _, _ -> share(saved) }
                    .setNegativeButton("확인", null)
                    .show()
            }.onFailure { t ->
                Log.w(TAG, "엑셀을 저장하지 못했어요", t)
                toast("엑셀을 저장하지 못했어요")
            }
        }
    }

    /** Android 10+ — MediaStore 의 다운로드 폴더(권한 없이 저장된다). */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun writeDownload(name: String, bytes: ByteArray): SavedFile {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, ExportFile.mimeOf(name))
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
            type = ExportFile.mimeOf(saved.name)
            putExtra(Intent.EXTRA_STREAM, saved.uri)
            putExtra(Intent.EXTRA_SUBJECT, "원판재고")
            clipData = ClipData.newRawUri("원판재고", saved.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(send, "엑셀 보내기"))
        } catch (e: ActivityNotFoundException) {
            toast("공유할 앱을 찾지 못했어요 (다운로드 폴더에 저장되어 있어요)")
        }
    }

    private fun enqueueDownload(url: String, contentDisposition: String?, mimeType: String?) {
        try {
            val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(ExportFile.mimeOf(name))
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
        private const val TAG = "PanelInventory"
        private const val HOST = "appassets.androidplatform.net"
        private const val START_URL = "https://appassets.androidplatform.net/index.html"
    }
}
