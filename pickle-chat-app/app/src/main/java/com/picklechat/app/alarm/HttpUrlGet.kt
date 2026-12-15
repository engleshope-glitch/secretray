package com.picklechat.app.alarm

import com.picklechat.app.core.HttpGet
import com.picklechat.app.core.HttpResponse
import java.net.HttpURLConnection
import java.net.URI

/**
 * 안드로이드에서 Supabase REST 를 한 번 읽는 구현.
 *
 * 공개 키(`sb_publishable_…`)는 `apikey` 헤더에만 넣는다(웹앱과 같은 규칙 —
 * `Authorization: Bearer` 로 보내면 401 이 난다).
 */
class HttpUrlGet(private val timeoutMs: Int = 8000) : HttpGet {

    override fun get(url: String, apiKey: String): HttpResponse {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("apikey", apiKey)
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "PickleChatApp/1.0")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.errorStream?.close()
                return HttpResponse(code, null)
            }
            val body = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            HttpResponse(code, body)
        } catch (e: Exception) {
            HttpResponse(0, null)
        } finally {
            conn?.disconnect()
        }
    }
}
