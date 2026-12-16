package com.calendarmanager.calendar.data

import com.calendarmanager.calendar.core.Gcal
import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Google Calendar REST API(v3) 클라이언트 — 화면 없이 값만 주고받는다.
 *
 * - 모든 호출은 [io] 디스패처에서 돈다(메인 스레드 소켓 금지).
 * - 4xx/5xx 는 [GcalHttpException] 으로 바꾸고, 화면에는 [Gcal.errorText] 의 한국어 문구와
 *   구글이 준 사유(`error.message`)를 함께 보여 준다.
 * - 만료(401)는 부르는 쪽(저장소)이 토큰을 새로 받아 한 번만 다시 시도한다.
 */
class GoogleCalendarApi(
    private val baseUrl: String = DEFAULT_BASE,
    private val tokenUrl: String = DEFAULT_TOKEN_URL,
    private val transport: HttpTransport = UrlConnectionTransport(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {

    class GcalHttpException(
        val status: Int,
        val body: String?,
        val offline: Boolean = false,
    ) : Exception(Gcal.errorText(status, body, offline))

    data class Page(val items: List<JsonValue.Obj>, val nextPageToken: String)

    /** 구글 access token 발급 응답(기기 직접 연결·갱신 공통). */
    data class DeviceToken(
        val accessToken: String,
        val refreshToken: String,
        val expiresIn: Long,
        val scope: String,
    )

    suspend fun list(
        accessToken: String,
        timeMin: String,
        timeMax: String,
        pageToken: String = "",
        maxResults: Int = 250,
    ): Page = withContext(io) {
        val qs = buildString {
            append("?maxResults=").append(maxResults)
            append("&singleEvents=true&orderBy=startTime&showDeleted=false")
            append("&timeMin=").append(enc(timeMin))
            append("&timeMax=").append(enc(timeMax))
            if (pageToken.isNotEmpty()) append("&pageToken=").append(enc(pageToken))
        }
        val res = execute(
            SupabaseApi.HttpRequest(
                method = "GET",
                url = "$baseUrl/calendars/${Gcal.CALENDAR}/events$qs",
                headers = authHeaders(accessToken),
            ),
        )
        val obj = parse(res)
        if (!res.ok) throw GcalHttpException(res.code, res.body)
        val items = ArrayList<JsonValue.Obj>()
        val arr = obj.arr("items")
        if (arr != null) {
            for (item in arr.items) {
                (item as? JsonValue.Obj)?.let { items.add(it) }
            }
        }
        Page(items = items, nextPageToken = obj.string("nextPageToken").orEmpty())
    }

    suspend fun insert(accessToken: String, body: JsonValue.Obj): JsonValue.Obj = withContext(io) {
        val res = execute(
            SupabaseApi.HttpRequest(
                method = "POST",
                url = "$baseUrl/calendars/${Gcal.CALENDAR}/events",
                headers = authHeaders(accessToken) + mapOf("Content-Type" to "application/json"),
                body = Json.encode(body),
            ),
        )
        if (!res.ok) throw GcalHttpException(res.code, res.body)
        parse(res)
    }

    suspend fun patch(accessToken: String, gid: String, body: JsonValue.Obj): JsonValue.Obj = withContext(io) {
        val res = execute(
            SupabaseApi.HttpRequest(
                method = "PATCH",
                url = "$baseUrl/calendars/${Gcal.CALENDAR}/events/${enc(gid)}",
                headers = authHeaders(accessToken) + mapOf("Content-Type" to "application/json"),
                body = Json.encode(body),
            ),
        )
        if (!res.ok) throw GcalHttpException(res.code, res.body)
        parse(res)
    }

    /** 지운다. 이미 없으면(404·410) 성공으로 본다. */
    suspend fun delete(accessToken: String, gid: String): Boolean = withContext(io) {
        val res = execute(
            SupabaseApi.HttpRequest(
                method = "DELETE",
                url = "$baseUrl/calendars/${Gcal.CALENDAR}/events/${enc(gid)}",
                headers = authHeaders(accessToken),
            ),
        )
        if (res.ok || res.code == 404 || res.code == 410) return@withContext true
        throw GcalHttpException(res.code, res.body)
    }

    /**
     * 기기에서 직접 연결한 구글 계정(OAuth 2.0 설치 앱 + PKCE).
     * Android OAuth 클라이언트는 client_secret 이 없다.
     */
    suspend fun exchangeCode(
        clientId: String,
        code: String,
        codeVerifier: String,
        redirectUri: String,
    ): DeviceToken = withContext(io) {
        val form = formBody(
            "grant_type" to "authorization_code",
            "code" to code,
            "client_id" to clientId,
            "code_verifier" to codeVerifier,
            "redirect_uri" to redirectUri,
        )
        tokenPost(form)
    }

    /** refresh token 으로 access token 새로 받기. */
    suspend fun refreshDeviceToken(clientId: String, refreshToken: String): DeviceToken = withContext(io) {
        val form = formBody(
            "grant_type" to "refresh_token",
            "refresh_token" to refreshToken,
            "client_id" to clientId,
        )
        tokenPost(form)
    }

    private suspend fun tokenPost(form: String): DeviceToken {
        val res = execute(
            SupabaseApi.HttpRequest(
                method = "POST",
                url = tokenUrl,
                headers = mapOf(
                    "Content-Type" to "application/x-www-form-urlencoded",
                    "Accept" to "application/json",
                ),
                body = form,
            ),
        )
        val obj = parse(res)
        if (!res.ok) {
            val code = obj.string("error").orEmpty()
            val desc = obj.string("error_description").orEmpty()
            throw GcalTokenError(code, desc, res.code)
        }
        val token = obj.string("access_token").orEmpty()
        if (token.isEmpty()) throw GcalTokenError("empty_token", "구글이 액세스 토큰을 주지 않았어요", res.code)
        return DeviceToken(
            accessToken = token,
            refreshToken = obj.string("refresh_token").orEmpty(),
            expiresIn = (obj["expires_in"] as? JsonValue.Num)?.long ?: 3600L,
            scope = obj.string("scope").orEmpty(),
        )
    }

    /** 구글 토큰 끝점이 준 오류(invalid_grant·invalid_client·redirect_uri_mismatch 등). */
    class GcalTokenError(val error: String, val description: String, val status: Int) : Exception(
        when {
            error == "invalid_grant" -> "구글 승인이 만료됐어요. 다시 연결해 주세요"
            error == "redirect_uri_mismatch" -> "구글 OAuth 클라이언트의 리디렉션 주소가 이 앱과 맞지 않아요"
            error == "invalid_client" || error == "unauthorized_client" -> "구글 OAuth 클라이언트 ID·앱 서명이 맞지 않아요(Android OAuth 클라이언트인지 확인해 주세요)"
            description.isNotEmpty() -> "구글 로그인에 실패했어요($error): $description"
            else -> "구글 로그인에 실패했어요($error)"
        },
    )

    private fun authHeaders(token: String): Map<String, String> = mapOf("Authorization" to "Bearer $token")

    private fun execute(request: SupabaseApi.HttpRequest): SupabaseApi.HttpResponse = try {
        transport.execute(request)
    } catch (e: SocketTimeoutException) {
        throw GcalHttpException(0, null, offline = true)
    } catch (e: UnknownHostException) {
        throw GcalHttpException(0, null, offline = true)
    } catch (e: SSLException) {
        throw GcalHttpException(0, null, offline = true)
    } catch (e: IOException) {
        throw GcalHttpException(0, null, offline = true)
    } catch (e: IllegalArgumentException) {
        throw GcalHttpException(0, null, offline = false)
    }

    private fun parse(res: SupabaseApi.HttpResponse): JsonValue.Obj =
        Json.parseObjectOrNull(res.body) ?: JsonValue.Obj()

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

    private fun formBody(vararg pairs: Pair<String, String>): String =
        pairs.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }

    companion object {
        const val DEFAULT_BASE = "https://www.googleapis.com/calendar/v3"
        const val DEFAULT_TOKEN_URL = "https://oauth2.googleapis.com/token"
        const val AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
    }
}
