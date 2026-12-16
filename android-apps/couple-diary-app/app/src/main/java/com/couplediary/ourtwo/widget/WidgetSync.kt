package com.couplediary.ourtwo.widget

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.couplediary.ourtwo.core.json.Json
import com.couplediary.ourtwo.core.json.JsonValue
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * 위젯의 `↻` — 서버(`couple_state`)에서 최신 사본을 받아 [CouplePrefs] 의 자료를 새로 고친다.
 *
 * 위젯은 WebView 를 열지 않으므로 웹앱의 동기화 코드를 부를 수 없다. 대신 웹앱이 쓰는 것과
 * **같은 Supabase 주소·표·인증 방식**으로 한 번 읽어 온다.
 *  - 로그인 세션은 브리지가 [CouplePrefs.saveSession] 으로 밀어 둔 사본을 쓴다(없으면 안내만).
 *  - 토큰이 만료됐으면 `refresh_token` 으로 새로 받는다(웹앱과 같은 엔드포인트).
 *  - 서버의 `updated_at` 이 이 기기의 사본보다 **새로울 때만** 덮어쓴다.
 *    (앱에서 아직 올리지 못한 변경을 위젯이 지우지 않게.)
 *
 * 읽기(pull)만 한다. 앱의 기록을 서버로 올리는 일은 앱을 열었을 때 웹앱이 한다.
 */
object WidgetSync {

    const val SUPABASE_URL = "https://ltksbnrgvqwjfqdrcmjf.supabase.co"
    const val API_KEY = "sb_publishable_CvFOMw5IfEZlugx9m92rAA__AdEF3WC"
    const val TABLE = "couple_state"

    enum class Status { OK, UP_TO_DATE, NOT_LOGGED_IN, NO_RECORD, OFFLINE, UNAUTHORIZED, ERROR }

    data class Result(val status: Status, val message: String)

    private const val TAG = "CoupleWidgetSync"

    /**
     * 지금 쓸 수 있는 로그인 세션(만료됐으면 `refresh_token` 으로 새로 받는다).
     * 푸시 토큰 등록(v1.1.11)도 이 세션을 쓴다.
     */
    fun session(context: Context): SyncSession? {
        val prefs = CouplePrefs(context)
        val current = prefs.session() ?: return null
        if (current.isValid()) return current
        return refresh(prefs, current)
    }

    fun pull(context: Context): Result {
        val prefs = CouplePrefs(context)
        val session = prefs.session()
            ?: return Result(Status.NOT_LOGGED_IN, "앱에서 로그인하면 위젯도 서버 기록과 맞춰져요")

        var token = session.accessToken
        var auth = session
        if (!session.isValid()) {
            val refreshed = refresh(prefs, session) ?: return Result(
                Status.UNAUTHORIZED,
                "로그인이 만료됐어요. 앱에서 다시 로그인해 주세요",
            )
            token = refreshed.accessToken
            auth = refreshed
        }

        var response = get(auth.userId, token)
        if (response.code == 401) {
            val refreshed = refresh(prefs, auth)
            if (refreshed != null) {
                auth = refreshed
                response = get(auth.userId, auth.accessToken)
            }
        }
        if (response.code == 0) {
            return Result(Status.OFFLINE, "인터넷 연결을 확인해 주세요")
        }
        if (response.code == 401 || response.code == 403) {
            return Result(Status.UNAUTHORIZED, "로그인이 만료됐어요. 앱에서 다시 로그인해 주세요")
        }
        if (response.code !in 200..299) {
            return Result(Status.ERROR, "서버에서 받지 못했어요 (${response.code})")
        }

        val rows = runCatching { Json.parse(response.body) as? JsonValue.Arr }.getOrNull()
        val row = rows?.items?.firstOrNull() as? JsonValue.Obj
            ?: return Result(Status.NO_RECORD, "서버에 아직 저장된 기록이 없어요")
        val data = row["data"] as? JsonValue.Obj
            ?: return Result(Status.NO_RECORD, "서버에 아직 저장된 기록이 없어요")
        val remoteUpdated = (row["updated_at"] as? JsonValue.Str)?.value.orEmpty()
        val localUpdated = prefs.snapshot()?.updatedAt.orEmpty()

        if (!WidgetSyncLogic.shouldApply(remoteUpdated, localUpdated)) {
            return Result(Status.UP_TO_DATE, "이미 최신 내용이에요")
        }
        val snapshot = WidgetSnapshot.parse(Json.encode(data))
            ?: return Result(Status.ERROR, "받은 기록을 읽지 못했어요")
        prefs.saveSnapshot(snapshot.copy(updatedAt = remoteUpdated.ifEmpty { snapshot.updatedAt }))
        return Result(Status.OK, "위젯을 서버 최신 내용으로 맞췄어요")
    }

    fun showMessage(context: Context, result: Result) {
        Handler(Looper.getMainLooper()).post {
            runCatching {
                Toast.makeText(context.applicationContext, result.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private data class Response(val code: Int, val body: String)

    private fun get(userId: String, token: String): Response {
        val url = WidgetSyncLogic.pullUrl(SUPABASE_URL, TABLE, userId)
        return request(url, "GET", token, null)
    }

    private fun request(url: String, method: String, token: String, body: String?): Response {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 8000
                readTimeout = 12000
                setRequestProperty("apikey", API_KEY)
                setRequestProperty("Accept", "application/json")
                if (token.isNotEmpty()) setRequestProperty("Authorization", "Bearer $token")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
            }
            if (body != null) {
                OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { it.write(body) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            Response(code, text)
        } catch (e: Exception) {
            Log.w(TAG, "서버에 닿지 못했어요", e)
            Response(0, "")
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    /** `refresh_token` 으로 액세스 토큰을 새로 받아 세션 사본을 갱신한다. */
    private fun refresh(prefs: CouplePrefs, session: SyncSession): SyncSession? {
        if (session.refreshToken.isEmpty()) return null
        val url = SUPABASE_URL.trimEnd('/') + "/auth/v1/token?grant_type=refresh_token"
        val body = WidgetSyncLogic.refreshBody(session.refreshToken)
        val response = request(url, "POST", "", body)
        if (response.code !in 200..299) {
            Log.w(TAG, "토큰을 새로 받지 못했어요 (${response.code})")
            return null
        }
        val next = WidgetSyncLogic.sessionFromAuth(response.body, session) ?: return null
        prefs.saveSession(next)
        return next
    }
}

/** 네트워크 없이 검증하는 부분 — 주소·갱신 요청·세션 해석·덮어쓸지 판단. */
object WidgetSyncLogic {

    /** 위젯이 읽을 한 줄: `?user_id=eq.<id>&select=user_id,data,updated_at`. */
    fun pullUrl(base: String, table: String, userId: String): String =
        base.trimEnd('/') + "/rest/v1/" + table +
            "?user_id=eq." + java.net.URLEncoder.encode(userId, "UTF-8") +
            "&select=user_id,data,updated_at"

    fun refreshBody(refreshToken: String): String =
        Json.encode(JsonValue.Obj.of("refresh_token" to JsonValue.of(refreshToken)))

    /**
     * 서버 `updated_at` 이 기기 사본보다 새로울 때만 덮어쓴다.
     * 두 값 모두 `2026-12-06T14:20:00.123Z` 같은 ISO 문자열이라 사전순 비교로 충분하다.
     * 한쪽이 비어 있으면(=비교할 수 없으면) 서버 값을 받아들인다.
     */
    fun shouldApply(remoteUpdatedAt: String, localUpdatedAt: String): Boolean {
        val remote = remoteUpdatedAt.trim()
        val local = localUpdatedAt.trim()
        if (remote.isEmpty()) return false
        if (local.isEmpty()) return true
        return remote > local
    }

    /** `/auth/v1/token?grant_type=refresh_token` 응답을 세션으로. 실패면 null. */
    fun sessionFromAuth(body: String, previous: SyncSession?): SyncSession? {
        val root = Json.parseObjectOrNull(body) ?: return null
        val token = (root["access_token"] as? JsonValue.Str)?.value.orEmpty()
        if (token.isEmpty()) return null
        val user = root["user"] as? JsonValue.Obj
        val expiresIn = (root["expires_in"] as? JsonValue.Num)?.double ?: 3300.0
        val expiresAt = (root["expires_at"] as? JsonValue.Num)?.double?.times(1000)?.toLong()
            ?: (System.currentTimeMillis() + (expiresIn * 1000).toLong())
        return SyncSession(
            accessToken = token,
            refreshToken = (root["refresh_token"] as? JsonValue.Str)?.value.orEmpty()
                .ifEmpty { previous?.refreshToken.orEmpty() },
            userId = (user?.get("id") as? JsonValue.Str)?.value.orEmpty()
                .ifEmpty { previous?.userId.orEmpty() },
            expiresAt = expiresAt,
            email = (user?.get("email") as? JsonValue.Str)?.value.orEmpty()
                .ifEmpty { previous?.email.orEmpty() },
        )
    }
}
