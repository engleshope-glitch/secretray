package com.couplediary.ddaywidget.widget

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.couplediary.ddaywidget.core.json.Json
import com.couplediary.ddaywidget.core.json.JsonValue
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * 위젯의 `↻` — 서버(`couple_state`)에서 최신 사본을 받아 [CouplePrefs] 의 자료를 새로 고친다.
 *
 * 위젯은 WebView 를 열지 않으므로 웹앱의 동기화 코드를 부를 수 없다. 대신 웹앱이 쓰는 것과
 * **같은 Supabase 주소·표·인증 방식**으로 한 번 읽어 온다.
 *  - 로그인 세션은 로그인 화면([com.couplediary.ddaywidget.LoginActivity])이 이메일 로그인 직후
 *    [CouplePrefs.saveSession] 으로 저장한 사본을 쓴다(없으면 안내만).
 *  - 토큰이 만료됐으면 `refresh_token` 으로 새로 받는다(웹앱과 같은 엔드포인트).
 *  - 서버의 `updated_at` 이 이 기기의 사본보다 **새로울 때만** 덮어쓴다.
 *    (앱에서 아직 올리지 못한 변경을 위젯이 지우지 않게.)
 *
 * 읽기(pull)만 한다. 앱의 기록을 서버로 올리는 일은 웹앱을 열었을 때 웹앱이 한다.
 * 이메일 로그인([signIn])·로그아웃([logout])도 같은 Supabase Auth 엔드포인트를 쓴다.
 */
object WidgetSync {

    const val SUPABASE_URL = "https://ltksbnrgvqwjfqdrcmjf.supabase.co"
    const val API_KEY = "sb_publishable_CvFOMw5IfEZlugx9m92rAA__AdEF3WC"
    const val TABLE = "couple_state"

    enum class Status { OK, UP_TO_DATE, NOT_LOGGED_IN, NO_RECORD, OFFLINE, UNAUTHORIZED, ERROR }

    data class Result(val status: Status, val message: String)

    private const val TAG = "CoupleWidgetSync"

    /** 지금 쓸 수 있는 로그인 세션(만료됐으면 `refresh_token` 으로 새로 받는다). */
    fun session(context: Context): SyncSession? {
        val prefs = CouplePrefs(context)
        val current = prefs.session() ?: return null
        if (current.isValid()) return current
        return refresh(prefs, current)
    }

    fun pull(context: Context): Result {
        val prefs = CouplePrefs(context)
        val session = prefs.session()
            ?: return Result(Status.NOT_LOGGED_IN, "우리 둘 디데이 앱에서 로그인하면 위젯도 서버 기록과 맞춰져요")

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

    /**
     * 이메일·비밀번호로 Supabase Auth 로그인(`/auth/v1/token?grant_type=password`).
     * 웹앱 `signIn` 과 같은 주소·본문·오류 문구를 쓴다. 성공하면 세션 사본을 저장한다.
     * 네트워크를 타므로 작업 스레드에서 부른다.
     */
    fun signIn(context: Context, email: String, password: String): Result {
        val mail = email.trim()
        if (mail.isEmpty() || password.isEmpty()) {
            return Result(Status.ERROR, "이메일과 비밀번호를 넣어 주세요")
        }
        val url = WidgetSyncLogic.signInUrl(SUPABASE_URL)
        val body = WidgetSyncLogic.passwordBody(mail, password)
        val response = request(url, "POST", "", body)
        if (response.code == 0) return Result(Status.OFFLINE, "인터넷 연결을 확인해 주세요")
        if (response.code !in 200..299) {
            return Result(Status.UNAUTHORIZED, WidgetSyncLogic.authError(response.code, response.body))
        }
        val next = WidgetSyncLogic.sessionFromAuth(response.body, null)
            ?: return Result(Status.ERROR, "로그인 응답을 읽지 못했어요")
        val prefs = CouplePrefs(context)
        prefs.saveSession(next)
        prefs.saveLastEmail(next.email.ifEmpty { mail })
        return Result(Status.OK, next.email.ifEmpty { mail } + " 계정으로 로그인했어요")
    }

    /** 로그아웃 — 서버 세션을 한 번 끊어 보고(실패해도) 이 기기의 세션 사본을 지운다. */
    fun logout(context: Context) {
        val prefs = CouplePrefs(context)
        val current = prefs.session()
        if (current != null && current.accessToken.isNotEmpty()) {
            request(SUPABASE_URL.trimEnd('/') + "/auth/v1/logout", "POST", current.accessToken, null)
        }
        prefs.saveSession(null)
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

    /** 이메일 로그인 주소: `/auth/v1/token?grant_type=password`. */
    fun signInUrl(base: String): String =
        base.trimEnd('/') + "/auth/v1/token?grant_type=password"

    /** 이메일 로그인 본문 — 웹앱 `signIn` 과 같은 `{email, password}`. */
    fun passwordBody(email: String, password: String): String =
        Json.encode(
            JsonValue.Obj.of(
                "email" to JsonValue.of(email.trim()),
                "password" to JsonValue.of(password),
            ),
        )

    /**
     * Supabase Auth 오류 응답을 사람이 읽는 한 줄로 — 웹앱 `authError` 와 같은 문구 규칙이다.
     */
    fun authError(status: Int, body: String): String {
        val m = errorText(body).lowercase()
        return when {
            status == 429 || m.contains("rate limit") -> "시도가 너무 잦아요. 잠시 뒤 다시 시도해 주세요"
            m.contains("invalid login") || m.contains("invalid credentials") -> "이메일 또는 비밀번호가 맞지 않아요"
            m.contains("email not confirmed") -> "아직 이메일 인증이 안 됐어요. 메일함의 인증 링크를 먼저 눌러 주세요"
            m.contains("invalid email") || m.contains("unable to validate email") -> "이메일 주소를 다시 확인해 주세요"
            m.contains("signups not allowed") || m.contains("signup is disabled") -> "지금은 새 가입을 받지 않아요"
            m.contains("password") && (m.contains("6") || m.contains("short")) -> "비밀번호는 6자 이상이어야 해요"
            status == 0 -> "인터넷 연결을 확인해 주세요"
            else -> "로그인하지 못했어요 ($status)"
        }
    }

    /** Supabase 오류 JSON(`error_description`·`msg`·`message`·`hint`·`error`)에서 짧은 문장을 뽑는다. */
    private fun errorText(body: String): String {
        val root = Json.parseObjectOrNull(body) ?: return body.trim().take(120)
        for (key in listOf("error_description", "msg", "message", "hint", "error")) {
            val text = (root[key] as? JsonValue.Str)?.value.orEmpty()
            if (text.isNotBlank()) return text.trim()
        }
        return ""
    }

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
