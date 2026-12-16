package com.golfanalyzer.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import android.view.ViewGroup
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.exifinterface.media.ExifInterface
import com.golfanalyzer.app.core.ImpactVisionParser
import com.golfanalyzer.app.core.ParsedShot
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 앱의 유일한 화면. `assets/index.html` 을 WebView 로 띄우고
 * 파일 저장·공유, 사진 선택, 뒤로가기만 네이티브로 처리합니다.
 */
class MainActivity : ComponentActivity() {

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var bridge: GolfBridge

    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var pendingPhotoId: String? = null
    private var pendingPhotoSource: String = "gallery"
    private var cameraUri: Uri? = null
    private var backPending = false

    // 사진 여러 장 → OCR 자동 등록
    private var ocrRequestId: String? = null
    private var ocrRunning = false
    private var ocrUris: List<Uri> = emptyList()

    // 등록한 사진 갤러리 정리(휴지통 이동)
    private var cleanupRequestId: String? = null
    private var cleanupUris: List<Uri> = emptyList()
    private var cleanupMediaUris: List<Uri> = emptyList()
    private var cleanupAsked = 0
    private var cleanupPermissionAsked = false

    private val jsonFilePicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = fileChooserCallback
            fileChooserCallback = null
            callback?.onReceiveValue(
                WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
            )
        }

    private val photoPicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val requestId = pendingPhotoId
            pendingPhotoId = null
            val source = pendingPhotoSource
            val uri: Uri? = if (result.resultCode == Activity.RESULT_OK) {
                result.data?.data ?: cameraUri
            } else {
                null
            }
            cameraUri = null
            if (requestId == null) return@registerForActivityResult
            if (uri == null) {
                notifyPhotoCancel(requestId, "사진 첨부를 취소했어요")
                return@registerForActivityResult
            }
            readPhotoAsync(uri, requestId, source)
        }

    /** Android 13+ 사진 선택기(여러 장). 하위 버전은 아래 legacyBatchPicker 로 대신합니다. */
    private val batchPicker =
        registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_BATCH_PHOTOS)) { uris ->
            val requestId = ocrRequestId
            ocrRequestId = null
            if (requestId == null) return@registerForActivityResult
            val picked = uris?.filterNotNull().orEmpty()
            if (picked.isEmpty()) {
                notifyOcrCancel(requestId, "사진을 고르지 않았어요")
                return@registerForActivityResult
            }
            startOcrBatch(requestId, picked.take(MAX_BATCH_PHOTOS))
        }

    /** ACTION_GET_CONTENT + EXTRA_ALLOW_MULTIPLE (Android 8~12). */
    private val legacyBatchPicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val requestId = ocrRequestId
            ocrRequestId = null
            if (requestId == null) return@registerForActivityResult
            val uris = mutableListOf<Uri>()
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                data.clipData?.let { clip ->
                    for (i in 0 until clip.itemCount) clip.getItemAt(i)?.uri?.let { uris.add(it) }
                }
                if (uris.isEmpty()) data.data?.let { uris.add(it) }
            }
            if (uris.isEmpty()) {
                notifyOcrCancel(requestId, "사진을 고르지 않았어요")
                return@registerForActivityResult
            }
            startOcrBatch(requestId, uris.take(MAX_BATCH_PHOTOS))
        }

    /** 휴지통 이동 요청(Android 11+) 결과. */
    private val trashLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val done = countTrashed(cleanupMediaUris)
                finishPhotoCleanup(
                    if (done > 0) done else cleanupAsked,
                    "사진 " + (if (done > 0) done else cleanupAsked) + "장을 휴지통으로 보냈어요",
                )
            } else {
                finishPhotoCleanup(0, "사진은 그대로 두었어요")
            }
        }

    /** Android 9·10 에서 시스템이 띄우는 삭제 확인 창 결과. */
    private val deleteLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                finishPhotoCleanup(1, "사진 1장을 갤러리에서 지웠어요")
            } else {
                finishPhotoCleanup(0, "사진은 그대로 두었어요")
            }
        }

    /** 갤러리 사진 접근 권한(휴지통 요청이 권한 부족으로 막혔을 때만 요청). */
    private val mediaPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                performPhotoCleanup(allowPermission = false)
            } else {
                finishPhotoCleanup(0, "사진 접근을 허용하지 않아 갤러리는 그대로 두었어요")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 표준 시스템 바 레이아웃(일정관리·가계부 APK 와 같은 설정).
        //  - API 34 이하: 창이 상태바·내비게이션바 안쪽으로 들어와 화면을 침범할 수 없습니다.
        //  - API 35+(Android 15): 앱이 targetSdk 35 면 edge-to-edge 가 강제되어 이 설정이 무시되므로,
        //    아래 applySystemInsets() 가 **루트 레이아웃 여백**으로 인셋을 한 번만 받습니다.
        //    (WebView 자체 패딩은 기기·WebView 버전에 따라 반영되지 않아 v1.0.2 에서 여백이 남았습니다.)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        applySystemBarAppearance()

        root = FrameLayout(this)
        root.setBackgroundColor(ContextCompat.getColor(this, R.color.app_bg))
        // XML `android:fitsSystemWindows="true"` 와 같은 역할을 코드로 겁니다(루트가 인셋만큼 안쪽으로).
        root.fitsSystemWindows = true
        web = WebView(this)
        root.addView(
            web,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        setContentView(root)
        configureWebView()
        applySystemInsets()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (backPending) return
                backPending = true
                web.evaluateJavascript(
                    "(function(){try{return !!(window.__androidBack && window.__androidBack());}catch(e){return false;}})()"
                ) { handled ->
                    backPending = false
                    if (handled != "true") finish()
                }
            }
        })

        web.loadUrl("file:///android_asset/index.html")
    }

    /**
     * 상태바·내비게이션바·노치·키보드 높이만큼 **루트 레이아웃** 안쪽 여백을 줍니다.
     *
     * 표준 레이아웃(`setDecorFitsSystemWindows(true)`)이 적용되는 기기에서는 창이 이미 바 안쪽으로
     * 들어와 인셋이 0 으로 오므로 여백이 생기지 않고, Android 15 처럼 edge-to-edge 가 강제되는
     * 기기에서만 이 여백이 실제로 적용됩니다. 두 경우가 겹쳐 두 번 띄우는 일은 없습니다.
     *
     * WebView 에 직접 패딩을 주면 WebView 내부 화면이 패딩을 무시하는 버전이 있어
     * (2026-12-03 실기기 제보: 상단 로고·`속도 m/s` 버튼이 상태바에 잘림) 구조적으로 잘리는
     * 일이 없는 루트 레이아웃 여백으로 처리합니다.
     */
    private fun applySystemInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.updatePadding(
                left = bars.left,
                top = bars.top,
                right = bars.right,
                bottom = maxOf(bars.bottom, ime.bottom),
            )
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun applySystemBarAppearance() {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !night
        // API 27+ 에서만 의미가 있지만 WindowCompat 이 버전을 알아서 처리합니다.
        controller.isAppearanceLightNavigationBars = !night
    }

    @Suppress("SetJavaScriptEnabled")
    private fun configureWebView() {
        web.setBackgroundColor(ContextCompat.getColor(this, R.color.app_bg))
        val settings = web.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = false
        settings.allowFileAccessFromFileURLs = false
        settings.allowUniversalAccessFromFileURLs = false
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.textZoom = 100
        settings.setSupportZoom(false)
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.mediaPlaybackRequiresUserGesture = true
        settings.setGeolocationEnabled(false)
        settings.userAgentString = settings.userAgentString + " GolfShotAnalyzer/" + BuildConfig.VERSION_NAME

        bridge = GolfBridge(this)
        @Suppress("AddJavascriptInterface")
        web.addJavascriptInterface(bridge, "GolfAndroid")

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                // 앱 안의 자산만 연다. 바깥 링크가 생겨도 앱 화면을 밀어내지 않는다.
                return !request.url.toString().startsWith("file:///android_asset/")
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                fileChooserCallback?.onReceiveValue(null)
                fileChooserCallback = filePathCallback
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                return try {
                    jsonFilePicker.launch(intent)
                    true
                } catch (t: Throwable) {
                    fileChooserCallback = null
                    false
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applySystemBarAppearance()
        // 라이트/다크가 바뀌면 바깥 레이아웃 색도 함께 바꿉니다(인셋 여백 구간 = 상태바·내비게이션 바 뒤).
        if (::root.isInitialized) root.setBackgroundColor(ContextCompat.getColor(this, R.color.app_bg))
        web.setBackgroundColor(ContextCompat.getColor(this, R.color.app_bg))
        ViewCompat.requestApplyInsets(root)
    }

    /** JavaScript `GolfAndroid.pickPhoto(requestId, source)` 가 부르는 진입점(UI 스레드). */
    fun startPhotoPick(requestId: String, source: String) {
        pendingPhotoId?.let { notifyPhotoCancel(it, "사진 선택을 다시 시작해 주세요") }
        pendingPhotoId = requestId
        pendingPhotoSource = if (source == "camera") "camera" else "gallery"
        try {
            if (source == "camera") {
                val dir = File(cacheDir, "photos").apply { mkdirs() }
                val file = File(dir, "shot-${System.currentTimeMillis()}.jpg")
                val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
                cameraUri = uri
                val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                    putExtra(MediaStore.EXTRA_OUTPUT, uri)
                    addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                if (intent.resolveActivity(packageManager) == null) {
                    pendingPhotoId = null
                    notifyPhotoCancel(requestId, "카메라 앱을 찾지 못했어요")
                    return
                }
                photoPicker.launch(intent)
            } else {
                photoPicker.launch(
                    Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "image/*"
                    }
                )
            }
        } catch (t: Throwable) {
            pendingPhotoId = null
            notifyPhotoCancel(requestId, "사진을 열지 못했어요")
        }
    }

    /* ===================== 사진 여러 장 → OCR 자동 등록 ===================== */

    /** JavaScript `GolfAndroid.pickShots(requestId)` 가 부르는 진입점(UI 스레드). */
    fun startShotBatch(requestId: String) {
        if (ocrRunning) {
            notifyOcrCancel(requestId, "지금 사진을 읽는 중이에요. 조금만 기다려 주세요")
            return
        }
        ocrRequestId = requestId
        try {
            batchPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (t: Throwable) {
            try {
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    type = "image/*"
                    addCategory(Intent.CATEGORY_OPENABLE)
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                legacyBatchPicker.launch(intent)
            } catch (t2: Throwable) {
                ocrRequestId = null
                notifyOcrCancel(requestId, "사진을 열지 못했어요")
            }
        }
    }

    private fun startOcrBatch(requestId: String, uris: List<Uri>) {
        ocrRunning = true
        ocrUris = uris
        notifyOcrStart(requestId, uris.size)
        Thread {
            val engine = OcrEngine(this)
            if (!engine.available) {
                ocrRunning = false
                engine.close()
                notifyOcrCancel(requestId, "이 기기에서 OCR 엔진을 열지 못했어요")
                return@Thread
            }
            var ok = 0
            var skipped = 0
            try {
                uris.forEachIndexed { index, uri ->
                    val item = JSONObject()
                    item.put("index", index)
                    item.put("fileName", displayName(uri))
                    try {
                        val bitmap = decodeForOcr(uri) ?: throw IllegalStateException("사진을 열지 못했어요")
                        val lines = engine.recognize(bitmap)
                        val parsed = ImpactVisionParser.parse(lines, bitmap.width, bitmap.height)
                        item.put("thumb", makeThumb(bitmap))
                        bitmap.recycle()
                        item.put("reason", parsed.reason)
                        item.put("text", parsed.text)
                        val shot = parsed.shot
                        if (shot == null) {
                            item.put("ok", false)
                            skipped++
                        } else {
                            item.put("ok", true)
                            item.put("shot", shotJson(shot))
                            ok++
                        }
                    } catch (t: Throwable) {
                        item.put("ok", false)
                        item.put("reason", "error")
                        item.put("error", t.message ?: "사진을 읽지 못했어요")
                        skipped++
                    }
                    postOcrItem(requestId, item)
                    postOcrProgress(requestId, index + 1, uris.size)
                }
            } catch (t: Throwable) {
                notifyOcrCancel(requestId, "사진을 읽다가 멈췄어요: " + (t.message ?: "알 수 없는 오류"))
            } finally {
                engine.close()
                ocrRunning = false
                postOcrDone(requestId, ok, skipped, uris.size)
            }
        }.start()
    }

    private fun shotJson(shot: ParsedShot): JSONObject = JSONObject().apply {
        put("club", shot.club)
        put("clubLabel", shot.clubLabel)
        put("kind", shot.kind)
        put("total", shot.total ?: JSONObject.NULL)
        put("carry", shot.carry ?: JSONObject.NULL)
        put("run", shot.run ?: JSONObject.NULL)
        put("headSpeed", shot.headSpeed ?: JSONObject.NULL)
        put("ballSpeed", shot.ballSpeed ?: JSONObject.NULL)
        put("launchAngle", shot.launchAngle ?: JSONObject.NULL)
        put("offline", shot.offline ?: JSONObject.NULL)
        put("direction", shot.direction ?: JSONObject.NULL)
        put("backSpin", shot.backSpin ?: JSONObject.NULL)
        put("sideSpin", shot.sideSpin ?: JSONObject.NULL)
        put("ballNo", shot.ballNo ?: JSONObject.NULL)
        put("target", shot.target ?: JSONObject.NULL)
        put("targetOffset", shot.targetOffset ?: JSONObject.NULL)
        put("source", shot.source)
        put("fields", shot.fields)
        put("confidence", shot.confidence)
        put("notes", JSONArray(shot.notes))
    }

    /** 긴 변 1600px (OCR 정확도용). API 28+ 는 EXIF 회전을 자동 처리합니다. */
    private fun decodeForOcr(uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(contentResolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                if (w > 0 && h > 0) {
                    val scale = minOf(1f, OCR_PHOTO_SIDE / maxOf(w, h).toFloat())
                    if (scale < 1f) {
                        decoder.setTargetSize(
                            (w * scale).toInt().coerceAtLeast(1),
                            (h * scale).toInt().coerceAtLeast(1)
                        )
                    }
                }
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= OCR_PHOTO_SIDE.toInt() &&
            bounds.outHeight / (sample * 2) >= OCR_PHOTO_SIDE.toInt()
        ) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return null
        val rotation = try {
            contentResolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
        } catch (t: Throwable) {
            0
        }
        if (rotation != 0) {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) {
                bitmap.recycle()
                bitmap = rotated
            }
        }
        return bitmap
    }

    /** 기록 목록에 넣을 작은 미리보기(긴 변 520px, JPEG). */
    private fun makeThumb(source: Bitmap): String {
        val side = maxOf(source.width, source.height)
        val scale = if (side > THUMB_SIDE) THUMB_SIDE / side.toFloat() else 1f
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                source,
                maxOf(1, (source.width * scale).toInt()),
                maxOf(1, (source.height * scale).toInt()),
                true
            )
        } else {
            source
        }
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 62, out)
        if (scaled !== source) scaled.recycle()
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun displayName(uri: Uri): String {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
            } ?: uri.lastPathSegment ?: "photo"
        } catch (t: Throwable) {
            uri.lastPathSegment ?: "photo"
        }
    }

    private fun runJs(script: String) {
        runOnUiThread { if (::web.isInitialized) web.evaluateJavascript(script, null) }
    }

    private fun notifyOcrStart(requestId: String, total: Int) {
        runJs("window.__onOcrStart && window.__onOcrStart(" + JSONObject.quote(requestId) + "," + total + ")")
    }

    private fun notifyOcrCancel(requestId: String, message: String) {
        runJs("window.__onOcrCancel && window.__onOcrCancel(" +
            JSONObject.quote(requestId) + "," + JSONObject.quote(message) + ")")
    }

    private fun postOcrItem(requestId: String, item: JSONObject) {
        val payload = JSONObject().put("requestId", requestId).put("item", item).toString()
        runJs("window.__onOcrItem && window.__onOcrItem(JSON.parse(" + JSONObject.quote(payload) + "))")
    }

    private fun postOcrProgress(requestId: String, done: Int, total: Int) {
        runJs("window.__onOcrProgress && window.__onOcrProgress(" +
            JSONObject.quote(requestId) + "," + done + "," + total + ")")
    }

    private fun postOcrDone(requestId: String, ok: Int, skipped: Int, total: Int) {
        runJs("window.__onOcrDone && window.__onOcrDone(" +
            JSONObject.quote(requestId) + "," + ok + "," + skipped + "," + total + ")")
    }

    /* ===================== 등록한 사진 갤러리 정리 ===================== */

    /**
     * JavaScript `GolfAndroid.cleanupShots(requestId, indexesJson)` 가 부르는 진입점(UI 스레드).
     *
     * OCR 로 **등록까지 끝난 사진만**(건너뜬 사진 제외) 시스템 확인 창 한 번으로 휴지통에 보냅니다.
     * - Android 11+ : `MediaStore.createTrashRequest` — 여러 장을 한 팝업으로
     * - Android 9·10 : 갤러리 항목 URI 로 바꿔 삭제(시스템 확인 창은 한 장씩)
     */
    fun startPhotoCleanup(requestId: String, indexesJson: String?) {
        val uris = ocrUris
        val indexes = parseIndexes(indexesJson)
        val targets = indexes.mapNotNull { uris.getOrNull(it) }
        if (targets.isEmpty()) {
            notifyOcrCleanup(requestId, 0, 0, "정리할 사진이 없어요")
            return
        }
        cleanupRequestId = requestId
        cleanupUris = targets
        cleanupAsked = targets.size
        cleanupPermissionAsked = false
        performPhotoCleanup(allowPermission = true)
    }

    private fun parseIndexes(json: String?): List<Int> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(json)
            (0 until array.length()).map { array.optInt(it, -1) }.filter { it >= 0 }
        } catch (t: Throwable) {
            emptyList()
        }
    }

    private fun performPhotoCleanup(allowPermission: Boolean) {
        val media = cleanupUris.mapNotNull { MediaUris.toMediaItemUri(this, it) }
        if (media.isEmpty()) {
            finishPhotoCleanup(0, "갤러리에서 사진을 찾지 못해 그대로 두었어요")
            return
        }
        cleanupMediaUris = media
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val request = MediaStore.createTrashRequest(contentResolver, media, true)
                trashLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
                return
            } catch (t: SecurityException) {
                if (allowPermission && !cleanupPermissionAsked && requestMediaPermission()) return
            } catch (t: Throwable) {
                // 휴지통 요청을 못 만들면 아래 삭제 경로로 넘어갑니다.
            }
        }
        legacyDelete(media, allowPermission)
    }

    /** 휴지통 요청이 권한 때문에 막혔을 때만 갤러리 접근 권한을 한 번 요청합니다. */
    private fun requestMediaPermission(): Boolean {
        val permission = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> Manifest.permission.READ_MEDIA_IMAGES
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> Manifest.permission.READ_EXTERNAL_STORAGE
            else -> return false
        }
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) {
            return false
        }
        cleanupPermissionAsked = true
        return try {
            mediaPermissionLauncher.launch(permission)
            true
        } catch (t: Throwable) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun legacyDelete(media: List<Uri>, allowPermission: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && allowPermission &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            mediaPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            cleanupPermissionAsked = true
            return
        }
        var deleted = 0
        var recoverSender: IntentSender? = null
        media.forEach { uri ->
            try {
                if (contentResolver.delete(uri, null, null) > 0) deleted++
            } catch (t: SecurityException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && recoverSender == null) {
                    recoverSender = (t as? RecoverableSecurityException)?.userAction?.actionIntent?.intentSender
                }
            } catch (t: Throwable) {
                // 한 장이 실패해도 나머지는 계속 시도합니다.
            }
        }
        if (deleted > 0) {
            finishPhotoCleanup(deleted, "사진 " + deleted + "장을 갤러리에서 지웠어요")
            return
        }
        val sender = recoverSender
        if (sender != null) {
            try {
                deleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
                return
            } catch (t: Throwable) {
                // 아래에서 실패로 정리합니다.
            }
        }
        finishPhotoCleanup(0, "사진을 지우지 못해 그대로 두었어요")
    }

    /** 휴지통으로 간 사진이 실제로 `IS_TRASHED` 가 됐는지 확인합니다. */
    private fun countTrashed(media: List<Uri>): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return 0
        var count = 0
        media.forEach { uri ->
            runCatching {
                contentResolver.query(
                    uri,
                    arrayOf(MediaStore.MediaColumns.IS_TRASHED),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst() && !cursor.isNull(0) && cursor.getInt(0) == 1) count++
                }
            }
        }
        return count
    }

    private fun finishPhotoCleanup(trashed: Int, message: String) {
        val requestId = cleanupRequestId ?: return
        cleanupRequestId = null
        notifyOcrCleanup(requestId, cleanupAsked, trashed, message)
    }

    private fun notifyOcrCleanup(requestId: String, requested: Int, trashed: Int, message: String) {
        val payload = JSONObject().apply {
            put("requestId", requestId)
            put("requested", requested)
            put("trashed", trashed)
            put("message", message)
        }.toString()
        runJs("window.__onOcrCleanup && window.__onOcrCleanup(JSON.parse(" + JSONObject.quote(payload) + "))")
    }

    /** Android 9 이하에서 다운로드 폴더에 쓰기 위한 권한 요청. */
    fun ensureLegacyStoragePermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return true
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) return true
        requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQUEST_STORAGE)
        return false
    }

    private fun readPhotoAsync(uri: Uri, requestId: String, source: String) {
        Thread {
            try {
                val bitmap = decodeForApp(uri) ?: throw IllegalStateException("이미지를 읽지 못했어요")
                val bytes = compressToBudget(bitmap)
                val width = bitmap.width
                val height = bitmap.height
                bitmap.recycle()
                val payload = JSONObject().apply {
                    put("requestId", requestId)
                    put("dataUrl", "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP))
                    put("width", width)
                    put("height", height)
                    put("source", source)
                }
                runOnUiThread {
                    web.evaluateJavascript(
                        "window.__onPhotoResult && window.__onPhotoResult($payload)", null
                    )
                }
            } catch (t: Throwable) {
                runOnUiThread { notifyPhotoCancel(requestId, t.message ?: "사진을 불러오지 못했어요") }
            }
        }.start()
    }

    private fun compressToBudget(bitmap: Bitmap): ByteArray {
        var quality = 72
        var bytes: ByteArray
        do {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            bytes = out.toByteArray()
            quality -= 12
        } while (bytes.size > MAX_PHOTO_BYTES && quality >= 36)
        return bytes
    }

    /** 긴 변 1100px 로 줄여서 읽는다. API 28+ 는 EXIF 회전까지 자동 처리(ImageDecoder). */
    private fun decodeForApp(uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(contentResolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                if (w > 0 && h > 0) {
                    val scale = minOf(1f, TARGET_PHOTO_SIDE / maxOf(w, h).toFloat())
                    if (scale < 1f) {
                        decoder.setTargetSize(
                            (w * scale).toInt().coerceAtLeast(1),
                            (h * scale).toInt().coerceAtLeast(1)
                        )
                    }
                }
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= TARGET_PHOTO_SIDE.toInt() &&
            bounds.outHeight / (sample * 2) >= TARGET_PHOTO_SIDE.toInt()
        ) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun notifyPhotoCancel(requestId: String, message: String) {
        runOnUiThread {
            web.evaluateJavascript(
                "window.__onPhotoCancel && window.__onPhotoCancel(" +
                    JSONObject.quote(requestId) + "," + JSONObject.quote(message) + ")",
                null
            )
        }
    }

    companion object {
        private const val REQUEST_STORAGE = 71
        private const val TARGET_PHOTO_SIDE = 1100f
        private const val MAX_PHOTO_BYTES = 180_000
        private const val OCR_PHOTO_SIDE = 1600f
        private const val THUMB_SIDE = 520f
        private const val MAX_BATCH_PHOTOS = 30
    }
}
