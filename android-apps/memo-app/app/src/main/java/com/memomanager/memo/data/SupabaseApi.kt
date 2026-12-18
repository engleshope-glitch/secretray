package com.memomanager.memo.data

import com.memomanager.memo.core.json.Json
import com.memomanager.memo.core.json.JsonValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 일정수첩(웹)이 쓰는 Supabase 프로젝트에 붙는 최소 REST 클라이언트.
 *
 * 웹의 요청 모양을 그대로 따른다.
 *  - 로그인: `POST /auth/v1/token?grant_type=password`
 *  - 갱신:   `POST /auth/v1/token?grant_type=refresh_token`
 *  - 읽기:   `GET  /rest/v1/secretary_state?user_id=eq.{uid}&select=data,updated_at`
 *  - 쓰기:   `POST /rest/v1/secretary_state?on_conflict=user_id`
 *            (`Prefer: resolution=merge-duplicates,return=representation`)
 *
 * 모든 요청에 `apikey` 헤더를, 로그인 뒤 요청에는 `Authorization: Bearer {token}` 을 붙인다.
 *
 * 네트워크를 타는 함수는 모두 suspend 이고, 실제 호출은 [send] 한 곳에서만 일어난다.
 * [send] 는 언제나 `Dispatchers.IO` 에서 실행되므로 화면(메인) 스레드에서 불러도
 * `NetworkOnMainThreadException` 이 나지 않고, 어떤 실패든 [ApiException] 으로 바뀌어
 * 화면이 크래시 없이 사유를 보여 줄 수 있다.
 */
class SupabaseApi(
    private val baseUrl: String = DEFAULT_URL,
    private val apiKey: String = DEFAULT_KEY,
    private val table: String = DEFAULT_TABLE,
    private val transport: HttpTransport = UrlConnectionTransport(),
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
) {

    data class HttpRequest(
        val method: String,
        val url: String,
        val headers: Map<String, String>,
        val body: String? = null,
    )

    data class HttpResponse(val code: Int, val body: String?) {
        val ok: Boolean get() = code in 200..299
    }

    /** 원격 한 줄. */
    data class RemoteState(val data: JsonValue.Obj?, val updatedAt: String)

    class ApiException(message: String, val offline: Boolean = false, val code: Int = 0) : Exception(message)

    // ---------------------------- 요청 만들기 ----------------------------

    fun signInRequest(email: String, password: String): HttpRequest {
        val body = JsonValue.Obj.of(
            "email" to JsonValue.Str(email.trim()),
            "password" to JsonValue.Str(password),
        )
        return HttpRequest(
            method = "POST",
            url = "$baseUrl/auth/v1/token?grant_type=password",
            headers = bareHeaders(withBody = true),
            body = Json.encode(body),
        )
    }

    fun signUpRequest(email: String, password: String): HttpRequest {
        val body = JsonValue.Obj.of(
            "email" to JsonValue.Str(email.trim()),
            "password" to JsonValue.Str(password),
        )
        return HttpRequest(
            method = "POST",
            url = "$baseUrl/auth/v1/signup",
            headers = bareHeaders(withBody = true),
            body = Json.encode(body),
        )
    }

    fun refreshRequest(refreshToken: String): HttpRequest {
        val body = JsonValue.Obj.of("refresh_token" to JsonValue.Str(refreshToken))
        return HttpRequest(
            method = "POST",
            url = "$baseUrl/auth/v1/token?grant_type=refresh_token",
            headers = bareHeaders(withBody = true),
            body = Json.encode(body),
        )
    }

    fun pullRequest(userId: String, accessToken: String): HttpRequest = HttpRequest(
        method = "GET",
        url = "$baseUrl/rest/v1/$table?user_id=eq.${enc(userId)}&select=data,updated_at",
        headers = authHeaders(accessToken) + mapOf("Accept" to "application/json"),
    )

    fun upsertRequest(
        userId: String,
        accessToken: String,
        data: JsonValue.Obj,
        updatedAt: String,
    ): HttpRequest {
        val body = JsonValue.Obj.of(
            "user_id" to JsonValue.Str(userId),
            "data" to data,
            "updated_at" to JsonValue.Str(updatedAt),
        )
        return HttpRequest(
            method = "POST",
            url = "$baseUrl/rest/v1/$table?on_conflict=user_id",
            headers = authHeaders(accessToken) + mapOf(
                "Content-Type" to "application/json",
                "Accept" to "application/json",
                "Prefer" to "resolution=merge-duplicates,return=representation",
            ),
            body = Json.encode(body),
        )
    }

    private fun bareHeaders(withBody: Boolean): Map<String, String> {
        val h = LinkedHashMap<String, String>()
        h["apikey"] = apiKey
        if (withBody) h["Content-Type"] = "application/json"
        return h
    }

    private fun authHeaders(token: String): Map<String, String> {
        val h = LinkedHashMap<String, String>()
        h["apikey"] = apiKey
        h["Authorization"] = "Bearer $token"
        return h
    }

    // ---------------------------- 실제 호출 ----------------------------

    /**
     * 네트워크로 나가는 유일한 통로.
     *
     * v1.0.0 은 이 호출이 화면(메인) 스레드에서 그대로 실행되어 `NetworkOnMainThreadException`
     * 으로 앱이 즉시 종료됐다. 지금은 부르는 쪽이 어디든 항상 `Dispatchers.IO` 에서 실행하고,
     * 실패는 어떤 종류든 [ApiException] 으로 바꿔 던진다(화면은 사유만 보여 준다).
     */
    private suspend fun send(request: HttpRequest): HttpResponse = withContext(Dispatchers.IO) {
        try {
            transport.execute(request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            // UnknownHostException · SocketTimeoutException · ConnectException 등
            throw ApiException(OFFLINE_MESSAGE, offline = true)
        } catch (e: Exception) {
            throw ApiException(unexpectedMessage("클라우드에 연결", e), code = 0)
        }
    }

    suspend fun signIn(email: String, password: String): AuthSession {
        if (email.isBlank() || password.isEmpty()) {
            throw ApiException("이메일과 비밀번호를 모두 적어 주세요.")
        }
        val res = send(signInRequest(email, password))
        if (!res.ok) throw ApiException(friendlyMessage(res.code, res.body, false, "로그인"), code = res.code)
        val session = readSession(res.body, null)
            ?: throw ApiException(unreadableMessage("로그인", res), code = res.code)
        if (session.userId.isEmpty()) {
            throw ApiException("로그인 응답에 사용자 정보가 없어요. 다시 시도해 주세요.", code = res.code)
        }
        return session
    }

    sealed class SignUpResult {
        /** 바로 로그인된 경우(메일 확인이 꺼져 있는 서버). */
        data class SignedIn(val session: AuthSession) : SignUpResult()

        /** 계정은 만들었지만 메일 확인이 필요해 아직 로그인되지 않은 경우. */
        data class NeedsConfirmation(val email: String) : SignUpResult()
    }

    /**
     * 새 계정 만들기. 서버 설정에 따라 바로 로그인되거나, 확인 메일을 보내고 기다린다.
     * 계정마다 자기 `user_id` 의 `secretary_state` 한 줄만 읽고 쓴다.
     */
    suspend fun signUp(email: String, password: String): SignUpResult {
        if (email.isBlank() || password.isEmpty()) {
            throw ApiException("이메일과 비밀번호를 모두 적어 주세요.")
        }
        if (password.length < 6) throw ApiException("비밀번호는 6자 이상이어야 해요.")
        val res = send(signUpRequest(email, password))
        if (!res.ok) throw ApiException(friendlyMessage(res.code, res.body, false, "가입"), code = res.code)
        val body = Json.parseObjectOrNull(res.body)
        if (body?.string("access_token") != null) {
            val session = readSession(res.body, null)
                ?: throw ApiException(unreadableMessage("가입", res), code = res.code)
            if (session.userId.isEmpty()) {
                throw ApiException("가입 응답에 사용자 정보가 없어요. 다시 시도해 주세요.", code = res.code)
            }
            return SignUpResult.SignedIn(session)
        }
        return SignUpResult.NeedsConfirmation(email.trim())
    }

    suspend fun refresh(session: AuthSession): AuthSession {
        if (session.refreshToken.isEmpty()) throw ApiException("다시 로그인해 주세요.", code = 401)
        val res = send(refreshRequest(session.refreshToken))
        if (!res.ok) throw ApiException(friendlyMessage(res.code, res.body, false), code = res.code)
        return readSession(res.body, session)
            ?: throw ApiException("로그인을 갱신하지 못했어요. 다시 로그인해 주세요.", code = 401)
    }

    /** 이 기기에서 쓸 유효한 세션(만료가 가까우면 갱신). */
    suspend fun ensureFresh(session: AuthSession): AuthSession =
        if (session.needsRefresh(nowMillis())) refresh(session) else session

    /** 실시간(WebSocket) 주소 — `wss://{프로젝트}/realtime/v1/websocket?...` (v1.1.1). */
    fun realtimeSocketUrl(accessToken: String?): String = RealtimeProtocol.socketUrl(baseUrl, apiKey, accessToken)

    /** 구독할 표 이름(`secretary_state`). */
    val tableName: String get() = table

    suspend fun fetchState(session: AuthSession): RemoteState? {
        val res = send(pullRequest(session.userId, session.accessToken))
        if (!res.ok) throw ApiException(friendlyMessage(res.code, res.body, false), code = res.code)
        val rows = try {
            Json.parse(res.body ?: "[]") as? JsonValue.Arr
        } catch (e: IllegalArgumentException) {
            null
        } ?: return null
        if (rows.size == 0) return null
        val row = rows.items.firstOrNull() as? JsonValue.Obj ?: return null
        val updatedAt = row.string("updated_at").orEmpty()
        val dataRaw = row["data"]
        val data = when (dataRaw) {
            is JsonValue.Obj -> dataRaw
            is JsonValue.Str -> Json.parseObjectOrNull(dataRaw.value)
            else -> null
        }
        if (data == null) return null
        return RemoteState(data, updatedAt)
    }

    suspend fun upload(session: AuthSession, data: JsonValue.Obj, updatedAt: String): Boolean {
        val res = send(upsertRequest(session.userId, session.accessToken, data, updatedAt))
        if (!res.ok) throw ApiException(friendlyMessage(res.code, res.body, false), code = res.code)
        return true
    }

    /** 응답을 세션으로 읽는다. 응답 형식이 어긋나도 예외를 밖으로 던지지 않는다. */
    private fun readSession(body: String?, previous: AuthSession?): AuthSession? = try {
        AuthSession.fromAuthResponse(body, previous, nowMillis())
    } catch (e: Exception) {
        null
    }

    private fun readableBody(res: HttpResponse): String {
        val text = res.body?.trim().orEmpty()
        val parsed = Json.parseObjectOrNull(text)
        if (parsed != null) return if (parsed.size == 0) "빈 응답" else "JSON 응답"
        if (text.isEmpty()) return "빈 응답"
        return "예상하지 못한 형식의 응답"
    }

    private fun unreadableMessage(action: String, res: HttpResponse): String =
        "$action 응답을 읽지 못했어요(code ${res.code}, ${readableBody(res)}). 잠시 뒤 다시 시도해 주세요."

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

    companion object {
        /** 일정수첩 v1.12 와 같은 Supabase 프로젝트. */
        const val DEFAULT_URL = "https://zzrgjdzybrjemkorrlmj.supabase.co"
        const val DEFAULT_KEY = "sb_publishable_1O-0pNy8_vOFMr51HHgxxg_qkt8d4wm"
        const val DEFAULT_TABLE = "secretary_state"
        const val OFFLINE_MESSAGE = "인터넷 연결을 확인해 주세요."

        /**
         * 서버가 보낸 오류 본문에서 사람이 읽을 사유를 꺼낸다.
         * Supabase Auth 는 `msg`·`error_description`·`error_code`, 게이트웨이는 `message` 를 쓴다.
         */
        fun serverDetail(body: String?): String? {
            val obj = Json.parseObjectOrNull(body) ?: return body?.trim()?.takeIf {
                it.isNotEmpty() && !it.startsWith("<")
            }?.take(120)
            for (key in listOf("error_description", "msg", "message", "error_code", "error", "hint")) {
                val value = obj.string(key)?.trim()
                if (!value.isNullOrEmpty()) return value
            }
            return null
        }

        private fun withDetail(base: String, detail: String?): String =
            if (detail.isNullOrBlank()) base else "$base (서버: $detail)"

        /**
         * 웹 `sAuthErrorText` 와 같은 안내 문구.
         * 응답 본문에서 Supabase 의 오류 코드/메시지를 찾아 한국어로 바꾸고,
         * 모르는 오류는 HTTP 코드와 서버가 준 사유를 그대로 함께 보여 준다.
         */
        fun friendlyMessage(
            code: Int,
            body: String?,
            offline: Boolean,
            action: String = "동기화",
        ): String {
            if (offline) return OFFLINE_MESSAGE
            val detail = serverDetail(body)
            val text = body.orEmpty().lowercase()
            if (code == 429 || text.contains("rate limit") || text.contains("over_email_send_rate_limit") ||
                text.contains("over_request_rate_limit")
            ) {
                return "메일 발송 한도에 걸렸어요. 잠시 뒤 다시 시도해 주세요."
            }
            // 앱에 들어 있는 접속 키(apikey)가 서버에서 거부된 경우 — 세션 만료와 구분해서 알린다.
            if (text.contains("invalid api key") || text.contains("no api key")) {
                return withDetail(
                    "앱의 클라우드 접속 키가 서버에서 거부됐어요. 앱을 최신 버전으로 다시 설치해 주세요.",
                    detail,
                )
            }
            if (text.contains("invalid login") || text.contains("invalid credentials") ||
                text.contains("invalid_credentials")
            ) {
                return "이메일 또는 비밀번호가 맞지 않아요. 다시 확인해 주세요."
            }
            if (text.contains("email not confirmed") || text.contains("email_not_confirmed")) {
                return "아직 이메일 확인이 안 됐어요. 메일함의 확인 링크를 먼저 눌러 주세요."
            }
            if (text.contains("user already registered") || text.contains("already been registered") ||
                text.contains("user_already_exists")
            ) {
                return "이미 가입된 이메일이에요. 로그인해 주세요."
            }
            if (text.contains("signups not allowed") || text.contains("signup is disabled") ||
                text.contains("signup_disabled")
            ) {
                return "이 서버에서 새 가입을 받지 않고 있어요. 기존 계정으로 로그인해 주세요."
            }
            if (text.contains("invalid email") || text.contains("unable to validate email") ||
                text.contains("email_address_invalid")
            ) {
                return "이메일 주소를 다시 확인해 주세요."
            }
            if (text.contains("at least 6") || text.contains("weak_password")) {
                return "비밀번호는 6자 이상이어야 해요."
            }
            if (code == 401 || code == 403) {
                return withDetail("로그인이 만료됐어요. 설정에서 다시 로그인해 주세요.", detail)
            }
            return withDetail("${action}에 실패했어요(code $code).", detail)
        }

        /** 예상하지 못한 예외도 화면에 보여 줄 수 있는 한 줄로. */
        fun unexpectedMessage(action: String, e: Throwable): String {
            val reason = e.message?.trim()?.takeIf { it.isNotEmpty() } ?: e.javaClass.simpleName
            return "$action 중 문제가 생겼어요(${e.javaClass.simpleName}: $reason). 잠시 뒤 다시 시도해 주세요."
        }
    }
}

/** HTTP 전송 계층(테스트에서 가짜로 바꿔 끼울 수 있게 분리). */
fun interface HttpTransport {
    fun execute(request: SupabaseApi.HttpRequest): SupabaseApi.HttpResponse
}

/**
 * HttpURLConnection 기반 기본 전송 계층.
 *
 * 이 함수는 **블로킹**이다. 반드시 [SupabaseApi.send] 를 통해서만 부른다
 * ([SupabaseApi.send] 가 `Dispatchers.IO` 로 감싸므로 화면 스레드에서 실행되지 않는다).
 */
class UrlConnectionTransport(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 20_000,
) : HttpTransport {

    override fun execute(request: SupabaseApi.HttpRequest): SupabaseApi.HttpResponse {
        val url = URL(request.url)
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.requestMethod = request.method
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.useCaches = false
            for ((k, v) in request.headers) conn.setRequestProperty(k, v)
            if (request.body != null) {
                val bytes = request.body.toByteArray(Charsets.UTF_8)
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            val code = conn.responseCode
            // 2xx 는 inputStream, 그 밖(4xx·5xx)은 errorStream 에 본문이 온다.
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            return SupabaseApi.HttpResponse(code, text)
        } catch (e: IOException) {
            throw e
        } catch (e: SecurityException) {
            // INTERNET 권한이 없거나 정책이 막은 경우도 앱을 죽이지 않고 사유를 남긴다.
            throw IOException("연결이 허용되지 않았어요(${e.message})", e)
        } finally {
            conn.disconnect()
        }
    }
}
