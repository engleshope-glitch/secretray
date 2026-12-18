package com.submaterialinventory.app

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
import com.submaterialinventory.app.core.ChunkedSave
import com.submaterialinventory.app.core.ExportFile
import com.submaterialinventory.app.core.FilePickerMimes
import com.submaterialinventory.app.core.WebBridgeScript
import com.submaterialinventory.app.ui.InsetsPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 부자재 재고관리 웹앱(v1.0.0)을 앱 안의 WebView 로 띄우는 화면.
 *
 * - 페이지는 `assets/www/index.html` 에 **웹 버전과 같은 파일**이 들어 있고,
 *   `https://appassets.androidplatform.net/` 로 가로채서 연다. https 출처라서
 *   localStorage·fetch(Supabase)·Blob 이 PC 브라우저와 똑같이 동작한다.
 * - 페이지는 한 글자도 고치지 않는다. 안드로이드에만 필요한 세 가지를 주입 스크립트로 붙인다.
 *   1) 내려받기(CSV·JSON 백업) → 앱 다리(`SubMaterialInventoryAndroid`)로 **조각내어** 받아
 *      다운로드 폴더에 저장·공유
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

    /** JS 다리가 조각으로 받아 쓰는 중인 파일들 — 토큰 → [ChunkedSave]. */
    private val activeSaves = ConcurrentHashMap<String, ChunkedSave>()

    /** 받는 중인 조각을 모아 둘 임시 폴더(앱 내부 캐시 — 권한 불필요). */
    private val saveDir: File
        get() = File(cacheDir, "exports")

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
                    val result = try {
                        Result.success(writeLegacyFile(pending.first, pending.second))
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                    onSaved(result)
                }
            } else {
                toast("저장 권한이 없어 파일을 저장하지 못했어요")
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
                    try {
                        webView.evaluateJavascript(WebBridgeScript.BACK_JS) { result ->
                            if (result == "true") return@evaluateJavascript
                            if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else finish()
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "뒤로가기 처리를 페이지에 묻지 못했어요", e)
                        finish()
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
        // 받다 만 조각 파일이 남지 않게 정리한다(저장이 이미 끝난 파일은 onSaved 가 처리).
        activeSaves.values.forEach { it.discard() }
        activeSaves.clear()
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
            userAgentString = userAgentString + " SubMaterialInventoryApp/" + BuildConfig.VERSION_NAME
        }
        webView.isVerticalScrollBarEnabled = true
        webView.addJavascriptInterface(Bridge(), WebBridgeScript.BRIDGE_NAME)
        webView.webViewClient = PanelWebViewClient()
        webView.webChromeClient = PanelChromeClient()
        webView.setDownloadListener { url, _, contentDisposition, mimeType, _ ->
            // 페이지의 CSV·백업 내보내기는 아래 주입 스크립트가 가로채므로 여기 오지 않는다.
            // 그 밖의 내려받기(안내문·CSV 링크 등)만 시스템 다운로드로 넘긴다.
            if (url.startsWith("blob:")) {
                toast("화면의 내보내기·백업 버튼으로 저장해 주세요")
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
            activeSaves.values.forEach { it.discard() }
            activeSaves.clear()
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
        try {
            webView.evaluateJavascript(WebBridgeScript.EXPORT_HOOK, null)
        } catch (e: Exception) {
            Log.w(TAG, "내보내기 스크립트를 넣지 못했어요", e)
        }
    }

    /* ------------------------------------------------------------ 하단 안전영역 */

    private fun applyPageSafeArea(bottomCss: Int) {
        if (bottomCss == pageSafeAreaCss) return
        pageSafeAreaCss = bottomCss
        pushPageSafeArea()
    }

    private fun pushPageSafeArea() {
        if (!pageReady || pageSafeAreaCss < 0 || !::webView.isInitialized) return
        try {
            webView.evaluateJavascript(WebBridgeScript.safeAreaJs(pageSafeAreaCss), null)
        } catch (e: Exception) {
            Log.w(TAG, "안전영역 값을 페이지에 넘기지 못했어요", e)
        }
    }

    /* ------------------------------------------------------------------ 웹앱 ↔ 앱 다리 */

    inner class Bridge {

        /**
         * 페이지가 만든 파일(CSV·JSON 백업)을 조각으로 나눠 받기 시작한다.
         * 임시 파일을 열고 토큰을 돌려준다. 시작하지 못하면 빈 문자열.
         */
        @JavascriptInterface
        fun beginSave(name: String?): String {
            return try {
                cleanOldFiles(saveDir, STALE_MS)
                if (activeSaves.size >= MAX_PARALLEL_SAVES) {
                    toast("다른 파일을 저장하는 중이에요. 잠시 뒤 다시 시도해 주세요")
                    return ""
                }
                val safeName = ExportFile.safeName(name)
                val token = UUID.randomUUID().toString()
                activeSaves[token] = ChunkedSave(safeName, File(saveDir, "$token.part"))
                token
            } catch (e: Exception) {
                Log.w(TAG, "파일 저장을 시작하지 못했어요", e)
                toast("파일을 저장할 준비를 하지 못했어요")
                ""
            }
        }

        /**
         * base64 조각 하나를 이어 쓴다. 조각이 깨졌거나 파일이 너무 크면 false.
         * 페이지는 false를 받으면 곧바로 [cancelSave] 로 정리한다.
         */
        @JavascriptInterface
        fun appendSave(token: String?, base64: String?): Boolean {
            val save = activeSaves[token] ?: return false
            val ok = save.appendBase64(base64)
            if (!ok) {
                activeSaves.remove(token)
                val tooBig = save.size >= ChunkedSave.MAX_BYTES
                save.discard()
                toast(if (tooBig) "파일이 너무 커서 저장할 수 없어요" else "파일 내용을 읽지 못했어요")
            }
            return ok
        }

        /** 다 받았으면 다운로드 폴더로 옮기고 저장 완료 안내를 띄운다. */
        @JavascriptInterface
        fun endSave(token: String?) {
            val save = activeSaves.remove(token) ?: return
            save.close()
            if (save.failed || save.isEmpty()) {
                save.discard()
                toast("저장할 파일 내용이 없어요")
                return
            }
            val name = save.name
            val temp = save.file
            // 파일 옮기기·MediaStore 쓰기는 IO 스레드에서. 화면이 사라진 뒤에는 onSaved 가 아무것도 하지 않는다.
            ioScope.launch {
                val result = try {
                    val saved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        writeDownload(name, temp)
                    } else {
                        writeLegacyFileFromTemp(name, temp)
                    }
                    Result.success(saved)
                } catch (e: Exception) {
                    Result.failure(e)
                }
                try {
                    temp.delete()
                } catch (_: Exception) {
                }
                onSaved(result)
            }
        }

        /** 저장 도중 취소 — 받던 조각 파일을 지운다. */
        @JavascriptInterface
        fun cancelSave(token: String?) {
            val save = activeSaves.remove(token) ?: return
            save.discard()
        }

        @JavascriptInterface
        fun toast(message: String?) {
            if (message.isNullOrBlank()) return
            this@MainActivity.toast(message)
        }

        /** 앱 정보(버전) — 페이지가 필요로 하면 읽어 간다. */
        @JavascriptInterface
        fun version(): String = BuildConfig.VERSION_NAME
    }

    private fun onSaved(result: Result<SavedFile>) {
        runOnUiThread {
            // 저장이 끝나기 전에 화면이 닫혔거나 정리됐다면 대화상자·WebView 를 건드리지 않는다
            // (끝난 Activity 에 대화상자를 띄우면 BadTokenException 으로 앱이 죽었다).
            if (isFinishing || isDestroyed) return@runOnUiThread
            result.onSuccess { saved ->
                if (pageReady && ::webView.isInitialized) {
                    try {
                        webView.evaluateJavascript(WebBridgeScript.savedEventJs(saved.name, saved.label), null)
                    } catch (e: Exception) {
                        Log.w(TAG, "저장 알림을 페이지로 보내지 못했어요", e)
                    }
                }
                offerSaved(saved)
            }.onFailure { t ->
                Log.w(TAG, "파일을 저장하지 못했어요", t)
                toast("파일을 저장하지 못했어요")
            }
        }
    }

    /** 저장 완료 창 — 공유 / 확인. 어떤 이유로든 못 띄우면 안내만 남기고 앱은 살려 둔다. */
    private fun offerSaved(saved: SavedFile) {
        if (isFinishing || isDestroyed) return
        try {
            AlertDialog.Builder(this)
                .setTitle(ExportFile.savedTitle(saved.name))
                .setMessage(saved.label + "\n" + humanSize(saved.bytes))
                .setPositiveButton("공유") { _, _ -> share(saved) }
                .setNegativeButton("확인", null)
                .show()
        } catch (e: Exception) {
            Log.w(TAG, "저장 완료 창을 띄우지 못했어요", e)
            toast(ExportFile.savedTitle(saved.name) + " · " + saved.label)
        }
    }

    /** Android 10+ — MediaStore 의 다운로드 폴더(권한 없이 저장된다). 임시 파일에서 흘려 쓴다. */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun writeDownload(name: String, temp: File): SavedFile {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, ExportFile.mimeOf(name))
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("insert failed")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                temp.inputStream().use { input -> input.copyTo(out) }
            } ?: throw IOException("open failed")
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } catch (e: Exception) {
            // 쓰다 만 빈 항목이 다운로드 목록에 남지 않게 지운다.
            try {
                resolver.delete(uri, null, null)
            } catch (_: Exception) {
            }
            throw e
        }
        // 같은 이름이 이미 있으면 MediaStore 가 "이름 (1).json" 처럼 바꿔 저장한다 — 실제 이름을 읽어 안내한다.
        val actual = try {
            resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            null
        } ?: name
        return SavedFile(uri, "다운로드/" + actual, actual, temp.length())
    }

    /** Android 9 이하 — 공용 다운로드 폴더에 직접 쓴다(저장 권한 필요). */
    private fun writeLegacyFileFromTemp(name: String, temp: File): SavedFile {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists() && !dir.mkdirs()) throw IOException("no dir")
        val file = uniqueFile(dir, name)
        temp.inputStream().use { input -> file.outputStream().use { out -> input.copyTo(out) } }
        val uri = shareUriFor(file, temp)
        return SavedFile(uri, "다운로드/" + file.name, file.name, file.length())
    }

    /** 저장 권한을 받은 뒤(Android 9 이하) 메모리에 들고 있던 바이트로 저장한다. */
    private fun writeLegacyFile(name: String, bytes: ByteArray): SavedFile {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists() && !dir.mkdirs()) throw IOException("no dir")
        val file = uniqueFile(dir, name)
        file.writeBytes(bytes)
        val uri = try {
            FileProvider.getUriForFile(this, packageName + ".fileprovider", file)
        } catch (e: Exception) {
            Log.w(TAG, "FileProvider 주소를 만들지 못해 캐시 사본으로 대신해요", e)
            null
        } ?: cacheCopyUri(file, bytes)
        return SavedFile(uri, "다운로드/" + file.name, file.name, bytes.size.toLong())
    }

    /**
     * 공유 시트에 넘길 content:// 주소.
     * 다운로드 폴더는 기기·OS 설정에 따라 FileProvider 경로와 어긋날 수 있어(IllegalArgumentException),
     * 실패하면 앱 캐시(`cache/share/`)에 사본을 만들어 거기서 주소를 얻는다 — 설정된 `<cache-path>` 안이라 안전하다.
     */
    private fun shareUriFor(file: File, temp: File): Uri? = try {
        FileProvider.getUriForFile(this, packageName + ".fileprovider", file)
    } catch (e: Exception) {
        Log.w(TAG, "다운로드 파일의 공유 주소를 만들지 못해 사본으로 대신해요", e)
        try {
            val shareDir = File(cacheDir, "share").apply { mkdirs() }
            cleanOldFiles(shareDir, STALE_MS)
            val copy = File(shareDir, file.name)
            temp.inputStream().use { input -> copy.outputStream().use { out -> input.copyTo(out) } }
            FileProvider.getUriForFile(this, packageName + ".fileprovider", copy)
        } catch (e2: Exception) {
            Log.w(TAG, "공유용 사본을 만들지 못했어요", e2)
            null
        }
    }

    private fun cacheCopyUri(file: File, bytes: ByteArray): Uri? = try {
        val shareDir = File(cacheDir, "share").apply { mkdirs() }
        cleanOldFiles(shareDir, STALE_MS)
        val copy = File(shareDir, file.name)
        copy.writeBytes(bytes)
        FileProvider.getUriForFile(this, packageName + ".fileprovider", copy)
    } catch (e: Exception) {
        Log.w(TAG, "공유용 사본을 만들지 못했어요", e)
        null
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

    private fun cleanOldFiles(dir: File, maxAgeMs: Long) {
        try {
            if (!dir.isDirectory) return
            val cut = System.currentTimeMillis() - maxAgeMs
            dir.listFiles()?.forEach { f ->
                if (f.isFile && f.lastModified() < cut) f.delete()
            }
        } catch (_: Exception) {
        }
    }

    private fun share(saved: SavedFile) {
        val uri = saved.uri
        if (uri == null) {
            toast("공유할 파일 주소를 만들지 못했어요 · 다운로드 폴더에 저장되어 있어요")
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = ExportFile.mimeOf(saved.name)
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "부자재재고")
            clipData = ClipData.newRawUri("부자재재고", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            val chooser = Intent.createChooser(send, "파일 보내기").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(chooser)
        } catch (e: Exception) {
            // ActivityNotFoundException · SecurityException · IllegalArgumentException 모두 여기서 막는다.
            Log.w(TAG, "공유 시트를 열지 못했어요", e)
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
        runOnUiThread {
            try {
                // Activity 가 정리된 뒤에도 안전하도록 applicationContext 로 띄운다.
                Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
            }
        }
    }

    private fun humanSize(bytes: Long): String =
        if (bytes >= 1024 * 1024) String.format(Locale.KOREA, "%.1f MB", bytes / 1024f / 1024f)
        else String.format(Locale.KOREA, "%.0f KB", maxOf(1L, bytes / 1024))

    /** uri 는 공유할 수 없을 때 null — 파일은 다운로드 폴더에 저장돼 있다. */
    data class SavedFile(val uri: Uri?, val label: String, val name: String, val bytes: Long)

    companion object {
        private const val TAG = "SubMaterialInventory"
        private const val HOST = "appassets.androidplatform.net"
        private const val START_URL = "https://appassets.androidplatform.net/index.html"
        private const val MAX_PARALLEL_SAVES = 4
        private const val STALE_MS = 24L * 3600 * 1000
    }
}
