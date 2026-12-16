package com.calendarmanager.calendar.data

import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * 일정수첩 v1.11/v1.12 가 쓰는 `gcal-token` Supabase Edge Function 클라이언트.
 *
 * 서버가 구글 refresh token 을 보관하므로, 이 앱은 **구글 로그인 창 없이** access token 만
 * 받아 올 수 있다(일정수첩 웹에서 이미 연결해 둔 계정이면 그대로 이어진다).
 *
 * ```
 * POST {SUPABASE_URL}/functions/v1/gcal-token
 * headers: apikey, Authorization: Bearer {supabase access token}, Content-Type: application/json
 * body: { "action": "status" | "refresh" | "disconnect" }
 * ```
 *
 * 실패 코드(`fn-missing`·`no_token`·`invalid_grant`·`not_configured`)를 한국어 문구로 바꾼다.
 */
class GcalTokenApi(
    private val baseUrl: String = SupabaseApi.DEFAULT_URL,
    private val apiKey: String = SupabaseApi.DEFAULT_KEY,
    private val transport: HttpTransport = UrlConnectionTransport(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {

    class GcalServerException(
        message: String,
        /** fn-missing / no_token / invalid_grant / not_configured / no-session / offline / server-error */
        val code: String,
        val status: Int = 0,
    ) : Exception(message)

    data class Token(
        val accessToken: String,
        val expiresIn: Long,
        val email: String,
        val updatedAt: String,
    )

    fun request(action: String, accessToken: String): SupabaseApi.HttpRequest {
        val body = JsonValue.Obj.of("action" to JsonValue.Str(action))
        return SupabaseApi.HttpRequest(
            method = "POST",
            url = "$baseUrl/functions/v1/gcal-token",
            headers = linkedMapOf(
                "apikey" to apiKey,
                "Authorization" to "Bearer $accessToken",
                "Content-Type" to "application/json",
                "Accept" to "application/json",
            ),
            body = Json.encode(body),
        )
    }

    data class Status(val connected: Boolean, val email: String, val updatedAt: String)

    suspend fun status(accessToken: String): Status = withContext(io) {
        val (obj, _) = call("status", accessToken)
        Status(
            connected = (obj["connected"] as? JsonValue.Bool)?.value == true,
            email = obj.string("email").orEmpty(),
            updatedAt = obj.string("updated_at").orEmpty(),
        )
    }

    suspend fun refresh(accessToken: String): Token = withContext(io) {
        val (obj, _) = call("refresh", accessToken)
        val token = obj.string("access_token").orEmpty()
        if (token.isEmpty()) throw GcalServerException("서버가 구글 토큰을 돌려주지 않았어요. 다시 연결해 주세요", "server-error")
        Token(
            accessToken = token,
            expiresIn = (obj["expires_in"] as? JsonValue.Num)?.long ?: 3600L,
            email = obj.string("email").orEmpty(),
            updatedAt = obj.string("updated_at").orEmpty(),
        )
    }

    suspend fun disconnect(accessToken: String): Boolean = withContext(io) {
        call("disconnect", accessToken).first.let { (it["deleted"] as? JsonValue.Bool)?.value == true }
    }

    /**
     * 브라우저에서 받은 승인 코드를 서버가 client_secret 으로 교환하고 refresh token 을 보관한다.
     * (앱은 비밀 값을 만지지 않는다)
     */
    suspend fun exchange(code: String, redirectUri: String, accessToken: String): Token = withContext(io) {
        val body = JsonValue.Obj.of(
            "action" to JsonValue.Str("exchange"),
            "code" to JsonValue.Str(code),
            "redirect_uri" to JsonValue.Str(redirectUri),
            "scope" to JsonValue.Str("https://www.googleapis.com/auth/calendar.events"),
        )
        val request = SupabaseApi.HttpRequest(
            method = "POST",
            url = "$baseUrl/functions/v1/gcal-token",
            headers = linkedMapOf(
                "apikey" to apiKey,
                "Authorization" to "Bearer $accessToken",
                "Content-Type" to "application/json",
                "Accept" to "application/json",
            ),
            body = Json.encode(body),
        )
        val (obj, _) = call(request)
        val token = obj.string("access_token").orEmpty()
        if (token.isEmpty()) throw GcalServerException("서버가 구글 토큰을 돌려주지 않았어요. 다시 연결해 주세요", "server-error")
        Token(
            accessToken = token,
            expiresIn = (obj["expires_in"] as? JsonValue.Num)?.long ?: 3600L,
            email = obj.string("email").orEmpty(),
            updatedAt = obj.string("updated_at").orEmpty(),
        )
    }

    private suspend fun call(action: String, accessToken: String): Pair<JsonValue.Obj, Int> =
        call(request(action, accessToken))

    private suspend fun call(request: SupabaseApi.HttpRequest): Pair<JsonValue.Obj, Int> {
        val res = try {
            transport.execute(request)
        } catch (e: SocketTimeoutException) {
            throw GcalServerException("인터넷 연결을 확인해 주세요", "offline")
        } catch (e: UnknownHostException) {
            throw GcalServerException("인터넷 연결을 확인해 주세요", "offline")
        } catch (e: SSLException) {
            throw GcalServerException("보안 연결(HTTPS)에 실패했어요. 잠시 뒤 다시 시도해 주세요", "offline")
        } catch (e: IOException) {
            throw GcalServerException("인터넷 연결을 확인해 주세요", "offline")
        } catch (e: Exception) {
            throw GcalServerException("자동 로그인 서버와 통신하지 못했어요 (${e.javaClass.simpleName})", "server-error")
        }
        val body = res.body
        val obj = Json.parseObjectOrNull(body) ?: JsonValue.Obj()
        if (res.ok) return obj to res.code

        var code = obj.string("error") ?: obj.string("code") ?: ""
        code = when {
            res.code == 404 && (code.isEmpty() || code == "404" || code == "not_found" ||
                Regex("not found", RegexOption.IGNORE_CASE).containsMatchIn(obj.string("message").orEmpty())) -> "fn-missing"
            res.code == 401 || code == "unauthorized" -> "no-session"
            code == "no_token" -> "no_token"
            code == "invalid_grant" -> "invalid_grant"
            code == "not_configured" -> "not_configured"
            code == "no_refresh_token" -> "no_refresh_token"
            code == "invalid_code" -> "invalid_code"
            code.isEmpty() -> "server-error"
            else -> code
        }
        throw GcalServerException(textFor(code, res.code, obj), code, res.code)
    }

    companion object {
        fun textFor(code: String, status: Int = 0, body: JsonValue.Obj? = null): String = when (code) {
            "fn-missing" -> "자동 로그인 서버 기능(gcal-token)이 아직 배포되지 않았어요"
            "not_configured" -> "서버에 Google 클라이언트 ID·Secret 이 설정되지 않았어요"
            "invalid_grant" -> "구글 연결이 만료됐어요. 구글 캘린더를 다시 연결해 주세요"
            "no_token" -> "서버에 저장된 구글 토큰이 없어요. 구글 캘린더를 다시 연결해 주세요"
            "no_refresh_token" -> "자동 로그인 토큰을 받지 못했어요. 다시 연결하며 구글 승인을 끝까지 마쳐 주세요"
            "invalid_code" -> "구글 승인 코드가 만료됐어요. 다시 연결해 주세요"
            "no-session" -> "클라우드 로그인이 필요해요. 설정에서 로그인한 뒤 다시 시도해 주세요"
            "offline" -> "인터넷 연결을 확인해 주세요"
            else -> {
                val detail = body?.string("detail")?.takeIf { it.isNotBlank() }
                if (detail != null) "자동 로그인 서버 오류: $detail" else if (status > 0) {
                    "자동 로그인 서버와 통신하지 못했어요 (오류 $status)"
                } else {
                    "자동 로그인 서버를 쓰지 못했어요"
                }
            }
        }
    }
}
