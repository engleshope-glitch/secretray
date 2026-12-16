package com.couplediary.ourtwo.core

import java.net.URLEncoder
import java.util.Base64
/**
 * Google OAuth(implicit) 관련 순수 로직.
 *
 * 웹앱(v1.1.0)은 팝업 `window.open` + 해시 폴링으로 토큰을 받지만, Android WebView 에서는
 * 구글이 `403 disallowed_useragent` 로 막고 팝업 주소도 읽을 수 없다. 그래서 앱에서는
 *  ① 기본 브라우저(Chrome 등)로 승인 화면을 열고
 *  ② `http://127.0.0.1:8765/oauth2redirect` 로 돌아온 결과(해시)를 앱 안의 로컬 서버가 받아
 *  ③ 웹앱의 `Drive.setToken` 에 넣어 준다.
 *
 * 여기에는 화면·네트워크에 기대지 않는 계산만 둔다(단위 테스트 대상).
 */
object GoogleAuth {

    /** 앱에 내장한 기본 클라이언트 ID — 일정수첩·가계부와 같은 것을 쓴다. */
    const val DEFAULT_CLIENT_ID =
        "1035873579295-r59plmgjokvp48kdruqh8a7lnkckb58h.apps.googleusercontent.com"

    /** 사진 읽기·업로드·휴지통 이동에 필요한 범위. */
    const val SCOPE_DRIVE = "https://www.googleapis.com/auth/drive"

    const val AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
    const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"

    /** 승인 결과를 받는 로컬 주소. 구글 콘솔의 ‘승인된 리디렉션 URI’에 이 주소가 있어야 한다. */
    const val REDIRECT_PORT = 8765
    const val REDIRECT_PATH = "/oauth2redirect"
    const val REDIRECT_URI = "http://127.0.0.1:8765/oauth2redirect"

    /**
     * 상태 값으로 쓰는 무작위 문자열. 승인 결과가 우리가 시작한 요청의 것인지 확인한다.
     * 반환되는 문자열은 [A-Za-z0-9_-] 만 쓰므로 URL·해시에 그대로 넣어도 안전하다.
     */
    fun randomToken(byteCount: Int = 16): String {
        val bytes = ByteArray(byteCount)
        java.security.SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private val VALID_ID = Regex("^[A-Za-z0-9._-]{8,200}\\.apps\\.googleusercontent\\.com$")

    fun isValidClientId(id: String?): Boolean = VALID_ID.matches(id?.trim().orEmpty())

    /** 저장값이 비었거나 모양이 틀리면 내장 기본 클라이언트 ID 로 돌아간다. */
    fun effectiveClientId(stored: String?): String {
        val clean = stored?.trim().orEmpty()
        return if (isValidClientId(clean)) clean else DEFAULT_CLIENT_ID
    }

    /**
     * 승인 화면 주소. `response_type=token`(implicit) 은 이 클라이언트에서 실제로 허용되는 방식이다
     * (code 방식은 클라이언트 보안 비밀번호가 필요해 앱에 넣을 수 없다).
     */
    fun buildAuthUrl(
        clientId: String,
        scope: String = SCOPE_DRIVE,
        redirectUri: String = REDIRECT_URI,
        state: String,
        prompt: String = "select_account",
    ): String = buildString {
        append(AUTH_ENDPOINT)
        append("?client_id=").append(encode(clientId))
        append("&redirect_uri=").append(encode(redirectUri))
        append("&response_type=token")
        append("&scope=").append(encode(scope))
        append("&include_granted_scopes=true")
        append("&prompt=").append(encode(prompt))
        append("&state=").append(encode(state))
    }

    /** 구글이 돌려준 주소에 `redirect_uri_mismatch` 가 들어 있는지(콘솔에 주소가 등록되지 않음). */
    fun isRedirectMismatch(location: String?): Boolean {
        val loc = location.orEmpty()
        if (loc.contains("redirect_uri_mismatch")) return true
        val marker = "authError="
        val idx = loc.indexOf(marker)
        if (idx < 0) return false
        val raw = loc.substring(idx + marker.length).substringBefore('&')
        if (raw.isEmpty()) return false
        return try {
            val decoded = String(Base64.getUrlDecoder().decode(raw), Charsets.UTF_8)
            decoded.contains("redirect_uri_mismatch")
        } catch (e: IllegalArgumentException) {
            false
        }
    }

    /**
     * `a=1&b=2` 형태(승인 결과 해시·쿼리)를 맵으로. '+' 는 공백으로 본다.
     * 값이 잘린 경우에도 예외 없이 읽을 수 있는 것만 담는다.
     */
    fun parseParams(raw: String?): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val body = raw.orEmpty().removePrefix("#").removePrefix("?")
        if (body.isEmpty()) return out
        for (pair in body.split('&')) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf('=')
            val k = if (idx < 0) pair else pair.substring(0, idx)
            val v = if (idx < 0) "" else pair.substring(idx + 1)
            out[decodeComponent(k)] = decodeComponent(v)
        }
        return out
    }

    private fun decodeComponent(value: String): String = try {
        java.net.URLDecoder.decode(value, "UTF-8")
    } catch (e: IllegalArgumentException) {
        value
    }

    /** 승인 결과 해석 결과. */
    sealed class Redirect {
        data class Token(val value: String, val expiresIn: Long, val scope: String) : Redirect()
        /** v1.1.12 · Authorization Code Flow — 코드는 웹앱이 Edge Function 으로 교환한다. */
        data class Code(val code: String, val state: String = "") : Redirect()
        data class Failure(val error: String, val state: String = "") : Redirect()
        object None : Redirect()
    }

    /**
     * 승인 결과 문자열을 해석한다.
     *
     * @param expectedState 우리가 보낸 상태 값. 비어 있지 않고 결과의 state 와 다르면 실패로 본다.
     */
    fun parseRedirect(raw: String?, expectedState: String = ""): Redirect {
        val p = parseParams(raw)
        if (p.isEmpty()) return Redirect.None
        val state = p["state"].orEmpty()
        val token = p["access_token"].orEmpty()
        val code = p["code"].orEmpty()
        val error = p["error"].orEmpty()
        if (token.isNotEmpty()) {
            if (expectedState.isNotEmpty() && state != expectedState) {
                return Redirect.Failure("state_mismatch", state)
            }
            val expires = p["expires_in"]?.toLongOrNull() ?: 3600L
            return Redirect.Token(token, if (expires > 0) expires else 3600L, p["scope"].orEmpty())
        }
        /* v1.1.12 · Authorization Code Flow — ?code=…&state=… 로 돌아온다. */
        if (code.isNotEmpty()) {
            if (expectedState.isNotEmpty() && state != expectedState) {
                return Redirect.Failure("state_mismatch", state)
            }
            return Redirect.Code(code, state)
        }
        if (error.isNotEmpty()) return Redirect.Failure(error, state)
        return Redirect.None
    }

    /** 사용자에게 보여 줄 오류 문구. */
    fun errorMessage(error: String): String = when (error) {
        "access_denied" -> "Google 연결을 취소했어요"
        "state_mismatch" -> "Google 승인 결과가 올바르지 않아요. 다시 시도해 주세요"
        "" -> "Google 승인 코드를 받지 못했어요"
        else -> "Google 승인에 실패했어요 ($error)"
    }

    /** JSON 문자열에 넣어도 안전한 형태로 바꾼다(토큰·범위는 ASCII 이지만 방어적으로). */
    fun jsonEscape(value: String): String {
        val sb = StringBuilder(value.length + 8)
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch < ' ') sb.append("\\u%04x".format(ch.code)) else sb.append(ch)
            }
        }
        return sb.toString()
    }

    /** 웹앱에 넘길 토큰 JSON — `Drive.setToken(…)` 이 받는 모양과 같다. */
    fun tokenJson(value: String, expiresAt: Long, scope: String): String =
        "{\"value\":\"" + jsonEscape(value) + "\",\"exp\":" + expiresAt +
            ",\"scope\":\"" + jsonEscape(scope) + "\"}"
}
