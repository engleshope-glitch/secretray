package com.couplediary.ourtwo.data

import android.util.Log
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Google Drive 사진을 앱이 직접 받아 오는 작은 클라이언트.
 *
 * 웹앱은 `fetch` 로 받아 blob 다운로드를 하지만, WebView 에서는 blob 다운로드가
 * 기기 저장소로 떨어지지 않는다. 그래서 다운로드·썸네일만 앱이 토큰을 달아 대신 받는다.
 */
class GoogleDriveClient(private val tokenProvider: () -> DriveToken?) {

    /** 사진 원본을 여는 연결. 호출한 쪽이 반드시 [HttpURLConnection.disconnect] 한다. */
    fun openMedia(fileId: String, token: DriveToken): HttpURLConnection? {
        if (fileId.isEmpty() || !token.isValid()) return null
        val url = URL(
            "https://www.googleapis.com/drive/v3/files/" + enc(fileId) +
                "?alt=media&supportsAllDrives=true",
        )
        return try {
            (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer " + token.value)
                connectTimeout = 15_000
                readTimeout = 60_000
                instanceFollowRedirects = true
            }.also { it.connect() }
        } catch (e: Exception) {
            Log.w(TAG, "사진을 열지 못했어요", e)
            null
        }
    }

    /**
     * 썸네일 주소(`drive.google.com/thumbnail?id=…`)를 토큰과 함께 받아 온다.
     * WebView 안에서는 구글 쿠키가 없어 썸네일이 비어 보이기 때문에 앱이 대신 받아 준다.
     */
    fun fetchThumb(url: String, token: DriveToken): Pair<ByteArray, String>? {
        if (!token.isValid()) return null
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer " + token.value)
                connectTimeout = 8_000
                readTimeout = 15_000
                instanceFollowRedirects = true
            }
            val code = connection.responseCode
            if (code !in 200..299) return null
            val mime = connection.contentType.orEmpty().substringBefore(';').trim()
            if (!mime.startsWith("image/")) return null
            val bytes = connection.inputStream.use { it.readBytes() }
            if (bytes.isEmpty()) return null
            bytes to mime
        } catch (e: IOException) {
            Log.d(TAG, "썸네일을 받지 못했어요: " + e.message)
            null
        } finally {
            try {
                connection?.disconnect()
            } catch (e: Exception) {
                // 무시
            }
        }
    }

    private fun enc(value: String): String = java.net.URLEncoder.encode(value, "UTF-8")

    companion object {
        private const val TAG = "OurTwoDrive"
    }
}
