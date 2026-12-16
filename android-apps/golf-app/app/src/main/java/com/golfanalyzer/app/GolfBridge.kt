package com.golfanalyzer.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.JavascriptInterface
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import com.golfanalyzer.app.core.ShotMath
import org.json.JSONObject
import java.io.File

/**
 * WebView 와 앱 사이의 다리.
 *
 * 웹 화면은 이 객체가 있을 때만 네이티브 기능(파일 저장·공유, 카메라/갤러리)을 씁니다.
 * 없으면 브라우저 다운로드로 대신 동작합니다.
 *
 * 주의: `@JavascriptInterface` 메서드는 JavaBridge 스레드에서 불립니다.
 * 화면 작업은 반드시 `activity.runOnUiThread` 로 넘깁니다.
 */
class GolfBridge(private val activity: MainActivity) {

    private val context: Context get() = activity

    @JavascriptInterface
    fun appInfo(): String {
        return JSONObject().apply {
            put("ok", true)
            put("package", context.packageName)
            put("appName", "골프 샷 분석")
            put("version", BuildConfig.VERSION_NAME)
            put("versionCode", BuildConfig.VERSION_CODE)
            put("sdk", Build.VERSION.SDK_INT)
            put("ocr", true)
            put("ocrEngine", OcrEngine.ENGINE_NAME)
            put("photoCleanup", true)
        }.toString()
    }

    /** 온디바이스 OCR 준비 상태. */
    @JavascriptInterface
    fun ocrStatus(): String {
        return JSONObject().apply {
            put("ok", true)
            put("ready", true)
            put("engine", OcrEngine.ENGINE_NAME)
            put("offline", true)
            put("message", "사진 여러 장 자동 인식 · 오프라인")
        }.toString()
    }

    /** 사진 여러 장을 골라 OCR 로 읽습니다. 결과는 `window.__onOcr*` 로 돌아갑니다. */
    @JavascriptInterface
    fun pickShots(requestId: String) {
        activity.runOnUiThread { activity.startShotBatch(requestId) }
    }

    /**
     * OCR 로 등록이 끝난 사진만 갤러리에서 정리(휴지통 이동)합니다.
     * `indexesJson` 은 등록한 사진의 순번 배열(`[0,2,3]`)입니다.
     */
    @JavascriptInterface
    fun cleanupShots(requestId: String, indexesJson: String) {
        activity.runOnUiThread { activity.startPhotoCleanup(requestId, indexesJson) }
    }

    /** JSON 백업을 다운로드 폴더(골프샷분석)에 저장합니다. */
    @JavascriptInterface
    fun saveJson(fileName: String, content: String): String {
        val name = safeName(fileName)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveToDownloads(name, content)
            } else {
                saveToLegacyDownloads(name, content)
            }
        } catch (t: Throwable) {
            result(false, "저장하지 못했어요: " + (t.message ?: "알 수 없는 오류"))
        }
    }

    /** JSON 백업을 공유 시트로 넘깁니다(카카오톡·드라이브 등). */
    @JavascriptInterface
    fun shareJson(fileName: String, content: String): String {
        return try {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, safeName(fileName))
            file.writeText(content, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "골프 샷 백업")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.runOnUiThread {
                activity.startActivity(Intent.createChooser(send, "골프 샷 백업 공유"))
            }
            result(true, "공유할 앱을 골라 주세요")
        } catch (t: Throwable) {
            result(false, "공유하지 못했어요")
        }
    }

    /** 카메라/갤러리 사진 선택. 결과는 `window.__onPhotoResult` 로 돌아갑니다. */
    @JavascriptInterface
    fun pickPhoto(requestId: String, source: String) {
        activity.runOnUiThread { activity.startPhotoPick(requestId, source) }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveToDownloads(name: String, content: String): String {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/json")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/골프샷분석")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri: Uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: return result(false, "다운로드 폴더를 열지 못했어요")
        context.contentResolver.openOutputStream(uri)?.use {
            it.write(content.toByteArray(Charsets.UTF_8))
        } ?: return result(false, "파일을 쓰지 못했어요")
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        context.contentResolver.update(uri, values, null, null)
        return result(true, "다운로드/골프샷분석 폴더에 저장했어요")
    }

    @Suppress("DEPRECATION")
    private fun saveToLegacyDownloads(name: String, content: String): String {
        if (!activity.ensureLegacyStoragePermission()) {
            return result(false, "저장소 권한을 허용한 뒤 다시 눌러 주세요")
        }
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "골프샷분석"
        )
        if (!dir.exists() && !dir.mkdirs()) return result(false, "폴더를 만들지 못했어요")
        File(dir, name).writeText(content, Charsets.UTF_8)
        return result(true, "다운로드/골프샷분석 폴더에 저장했어요")
    }

    private fun safeName(fileName: String): String {
        val withoutExt = fileName.removeSuffix(".json")
        val base = ShotMath.sanitizeFileName(withoutExt).ifBlank { "golf-shots" }
        return "$base.json"
    }

    private fun result(ok: Boolean, message: String): String {
        return JSONObject().apply {
            put("ok", ok)
            put("message", message)
        }.toString()
    }
}
