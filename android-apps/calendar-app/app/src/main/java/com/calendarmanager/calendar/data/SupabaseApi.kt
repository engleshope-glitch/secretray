package com.calendarmanager.calendar.data

import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import javax.net.ssl.SSLException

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
 * 네트워크를 쓰는 함수는 모두 `suspend` 이고 [io] 디스패처로 넘겨 실행한다.
 * 화면(Main)에서 로그인을 눌러도 절대 메인 스레드에서 소켓을 열지 않는다
 * (그러지 않으면 실기기에서 `NetworkOnMainThreadException` 으로 로그인이 실패한다).
 */
class SupabaseApi(
    private val baseUrl: String = DEFAULT_URL,
    private val apiKey: String = DEFAULT_KEY,
    private val table: String = DEFAULT_TABLE,
    private val transport: HttpTransport = UrlConnectionTransport(),
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    /** 네트워크 호출을 실행할 디스패처(테스트에서 바꿔 끼울 수 있다). */
    private val io: CoroutineDispatcher = Dispatchers.IO,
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

    suspend fun signIn(email: String, password: String): AuthSession {
        if (email.isBlank() || password.isEmpty()) {
            throw ApiException("이메일과 비밀번호를 모두 적어 주세요.")
        }
        val res = send(signInRequest(email, password))
        if (!res.ok) throw ApiException(friendlyMessage(res.code, res.body, false, "로그인"), code = res.code)
        val session = AuthSession.fromAuthResponse(res.body, null, nowMillis())
            ?: throw ApiException("로그인 응답을 읽지 못했어요. 잠시 뒤 다시 시도해 주세요.")
        if (session.userId.isEmpty()) throw ApiException("로그인 응답에 사용자 정보가 없어요.")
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
            val session = AuthSession.fromAuthResponse(res.body, null, nowMillis())
                ?: throw ApiException("가입 응답을 읽지 못했어요. 잠시 뒤 다시 시도해 주세요.")
            if (session.userId.isEmpty()) throw ApiException("가입 응답에 사용자 정보가 없어요.")
            return SignUpResult.SignedIn(session)
        }
        return SignUpResult.NeedsConfirmation(email.trim())
    }

    suspend fun refresh(session: AuthSession): AuthSession {
        if (session.refreshToken.isEmpty()) throw ApiException("다시 로그인해 주세요.", code = 401)
        val res = send(refreshRequest(session.refreshToken))
        if (!res.ok) throw ApiException(friendlyMessage(res.code, res.body, false), code = res.code)
        return AuthSession.fromAuthResponse(res.body, session, nowMillis())
            ?: throw ApiException("로그인을 갱신하지 못했어요. 다시 로그인해 주세요.", code = 401)
    }

    /** 이 기기에서 쓸 유효한 세션(만료가 가까우면 갱신). */
    suspend fun ensureFresh(session: AuthSession): AuthSession =
        if (session.needsRefresh(nowMillis())) refresh(session) else session

    /**
     * 실시간(WebSocket) 주소 — v1.2.14. 클라우드와 **같은 프로젝트·같은 표**를 구독한다.
     * (https → wss, apikey·vsn·access_token 을 붙인다)
     */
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

    /**
     * 실제 소켓 작업 — 언제나 [io] 디스패처에서 돈다.
     *
     * 네트워크·TLS·JSON 어느 단계에서 무슨 일이 생겨도 **예외를 [ApiException] 하나로 바꿔**
     * 던진다. 화면은 이 문구만 보여 주고, 앱은 절대 강제 종료되지 않는다.
     */
    private suspend fun send(request: HttpRequest): HttpResponse = withContext(io) {
        try {
            transport.execute(request)
        } catch (e: ApiException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw ApiException("서버 응답이 늦어요. 잠시 뒤 다시 시도해 주세요.", offline = true)
        } catch (e: UnknownHostException) {
            throw ApiException("서버 주소를 찾지 못했어요. 인터넷 연결을 확인해 주세요.", offline = true)
        } catch (e: SSLException) {
            throw ApiException("보안 연결(HTTPS)에 실패했어요. 잠시 뒤 다시 시도해 주세요.", offline = true)
        } catch (e: IOException) {
            throw ApiException(OFFLINE_MESSAGE, offline = true)
        } catch (e: IllegalArgumentException) {
            throw ApiException("서버 주소나 요청 형식이 올바르지 않아요.")
        } catch (e: Exception) {
            throw ApiException("요청을 보내지 못했어요(${e.javaClass.simpleName}). 잠시 뒤 다시 시도해 주세요.")
        }
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

    companion object {
        /** 일정수첩 v1.12 와 같은 Supabase 프로젝트. */
        const val DEFAULT_URL = "https://zzrgjdzybrjemkorrlmj.supabase.co"
        const val DEFAULT_KEY = "sb_publishable_1O-0pNy8_vOFMr51HHgxxg_qkt8d4wm"
        const val DEFAULT_TABLE = "secretary_state"
        const val OFFLINE_MESSAGE = "인터넷 연결을 확인해 주세요."

        /**
         * 응답 본문에서 서버가 준 오류 문구를 꺼낸다.
         * Supabase 는 상황에 따라 `error_description`(Auth) · `msg` · `message` · `error` 중
         * 하나에 담아 보내므로 순서대로 찾는다. 없으면 null.
         */
        fun serverMessage(body: String?): String? {
            val obj = Json.parseObjectOrNull(body) ?: return null
            for (key in listOf("error_description", "msg", "message", "error")) {
                val value = obj.string(key)?.trim()
                if (!value.isNullOrEmpty()) return value
            }
            return null
        }

        /**
         * 웹 `sAuthErrorText` 와 같은 안내 문구.
         * 서버가 준 오류 문구([serverMessage])를 읽어 한국어로 바꾸고,
         * 모르는 오류는 서버 문구를 그대로 덧붙여 원인을 숨기지 않는다.
         */
        fun friendlyMessage(
            code: Int,
            body: String?,
            offline: Boolean,
            action: String = "동기화",
        ): String {
            if (offline) return OFFLINE_MESSAGE
            val server = serverMessage(body)
            val text = (server ?: body.orEmpty()).lowercase()
            if (code == 429 || text.contains("rate limit")) {
                return "메일 발송 한도에 걸렸어요. 잠시 뒤 다시 시도해 주세요."
            }
            if (text.contains("invalid login") || text.contains("invalid credentials") || text.contains("invalid_grant")) {
                return "이메일 또는 비밀번호가 맞지 않아요. 다시 확인해 주세요."
            }
            if (text.contains("user already registered") || text.contains("already been registered")) {
                return "이미 가입된 이메일이에요. 로그인해 주세요."
            }
            if (text.contains("email not confirmed")) {
                return "아직 이메일 확인이 안 됐어요. 메일함의 확인 링크를 먼저 눌러 주세요."
            }
            if (text.contains("signups not allowed") || text.contains("signup is disabled")) {
                return "이 서버에서 새 가입을 받지 않고 있어요. 기존 계정으로 로그인해 주세요."
            }
            if (text.contains("invalid email") || text.contains("unable to validate email")) {
                return "이메일 주소를 다시 확인해 주세요."
            }
            if (text.contains("at least 6")) return "비밀번호는 6자 이상이어야 해요."
            if (code == 401 || code == 403) return "로그인이 만료됐어요. 설정에서 다시 로그인해 주세요."
            if (!server.isNullOrEmpty()) {
                return "${action}에 실패했어요(code $code). 서버 안내: $server"
            }
            return "${action}에 실패했어요(code $code). 잠시 뒤 다시 시도해 주세요."
        }
    }
}

/** HTTP 전송 계층(테스트에서 가짜로 바꿔 끼울 수 있게 분리). */
fun interface HttpTransport {
    fun execute(request: SupabaseApi.HttpRequest): SupabaseApi.HttpResponse
}

/** HttpURLConnection 기반 기본 전송 계층. */
class UrlConnectionTransport(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 20_000,
) : HttpTransport {

    override fun execute(request: SupabaseApi.HttpRequest): SupabaseApi.HttpResponse {
        val url = URL(request.url)
        val conn = url.openConnection() as HttpURLConnection
        try {
            // JDK 의 HttpURLConnection 은 PATCH 를 모른다(안드로이드는 안다).
            // 구글 캘린더 PATCH 를 데스크톱 JVM 테스트에서도 보낼 수 있게 메서드 필드를 직접 채운다.
            try {
                conn.requestMethod = request.method
            } catch (e: java.net.ProtocolException) {
                if (request.method != "PATCH") throw e
                val field = HttpURLConnection::class.java.getDeclaredField("method")
                field.isAccessible = true
                field.set(conn, request.method)
            }
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.useCaches = false
            for ((k, v) in request.headers) conn.setRequestProperty(k, v)
            if (request.body != null) {
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(request.body.toByteArray(Charsets.UTF_8).size)
                conn.outputStream.use { it.write(request.body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            return SupabaseApi.HttpResponse(code, text)
        } finally {
            conn.disconnect()
        }
    }
}
