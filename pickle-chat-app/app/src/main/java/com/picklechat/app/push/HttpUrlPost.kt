package com.picklechat.app.push

import com.picklechat.app.BuildConfig
import com.picklechat.app.core.HttpPost
import com.picklechat.app.core.HttpResponse
import java.net.HttpURLConnection
import java.net.URI

/**
 * 안드로이드에서 Supabase REST 에 한 번 쓰는(POST) 구현.
 *
 * 웹앱·[com.picklechat.app.alarm.HttpUrlGet] 과 같은 규칙으로 공개 키는 `apikey` 헤더에만 넣는다.
 * `Prefer: resolution=merge-duplicates` 로 같은 토큰은 새 줄이 아니라 갱신(upsert)된다.
 */
class HttpUrlPost(private val timeoutMs: Int = 8000) : HttpPost {

    override fun post(url: String, apiKey: String, body: String): HttpResponse {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                doOutput = true
                setRequestProperty("apikey", apiKey)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Prefer", "resolution=merge-duplicates,return=minimal")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "PickleChatApp/" + BuildConfig.VERSION_NAME)
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.errorStream?.close()
                return HttpResponse(code, null)
            }
            val text = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            HttpResponse(code, text)
        } catch (e: Exception) {
            HttpResponse(0, null)
        } finally {
            conn?.disconnect()
        }
    }
}
