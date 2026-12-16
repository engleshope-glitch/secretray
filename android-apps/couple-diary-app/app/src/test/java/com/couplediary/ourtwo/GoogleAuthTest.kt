package com.couplediary.ourtwo

import com.couplediary.ourtwo.core.GoogleAuth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleAuthTest {

    private val cid = GoogleAuth.DEFAULT_CLIENT_ID

    @Test
    fun `기본 클라이언트 ID 는 내장 값으로 돌아간다`() {
        assertEquals(cid, GoogleAuth.effectiveClientId(""))
        assertEquals(cid, GoogleAuth.effectiveClientId(null))
        assertEquals(cid, GoogleAuth.effectiveClientId("   "))
        assertEquals(cid, GoogleAuth.effectiveClientId("not-a-client-id"))
        assertTrue(GoogleAuth.isValidClientId(cid))
        assertFalse(GoogleAuth.isValidClientId("abc"))
    }

    @Test
    fun `직접 넣은 클라이언트 ID 는 그대로 쓴다`() {
        val custom = "999999999999-abcdefghijklmnop.apps.googleusercontent.com"
        assertEquals(custom, GoogleAuth.effectiveClientId(" $custom "))
        assertTrue(GoogleAuth.isValidClientId(custom))
    }

    @Test
    fun `승인 주소에 필요한 값이 모두 들어간다`() {
        val url = GoogleAuth.buildAuthUrl(
            clientId = cid,
            scope = GoogleAuth.SCOPE_DRIVE,
            redirectUri = GoogleAuth.REDIRECT_URI,
            state = "state-1",
        )
        assertTrue(url.startsWith(GoogleAuth.AUTH_ENDPOINT + "?"))
        assertTrue(url.contains("client_id=" + GoogleAuth.encode(cid)))
        assertTrue(url.contains("response_type=token"))
        assertTrue(url.contains("redirect_uri=" + GoogleAuth.encode("http://127.0.0.1:8765/oauth2redirect")))
        assertTrue(url.contains("scope=" + GoogleAuth.encode("https://www.googleapis.com/auth/drive")))
        assertTrue(url.contains("state=state-1"))
        assertTrue(url.contains("prompt=select_account"))
        assertTrue(url.contains("include_granted_scopes=true"))
    }

    @Test
    fun `승인 주소는 루프백 복귀 주소를 쓴다`() {
        assertEquals("http://127.0.0.1:8765/oauth2redirect", GoogleAuth.REDIRECT_URI)
        assertTrue(GoogleAuth.REDIRECT_URI.endsWith(GoogleAuth.REDIRECT_PATH))
    }

    @Test
    fun `해시의 토큰을 읽는다`() {
        val hash = "#access_token=ya29.abc_DEF-123&expires_in=3599&scope=" +
            "https%3A%2F%2Fwww.googleapis.com%2Fauth%2Fdrive&token_type=Bearer&state=st9"
        val redirect = GoogleAuth.parseRedirect(hash, "st9")
        assertTrue(redirect is GoogleAuth.Redirect.Token)
        val token = redirect as GoogleAuth.Redirect.Token
        assertEquals("ya29.abc_DEF-123", token.value)
        assertEquals(3599L, token.expiresIn)
        assertEquals("https://www.googleapis.com/auth/drive", token.scope)
    }

    @Test
    fun `만료 시간이 없으면 한 시간으로 본다`() {
        val redirect = GoogleAuth.parseRedirect("access_token=tok")
        assertEquals(3600L, (redirect as GoogleAuth.Redirect.Token).expiresIn)
    }

    @Test
    fun `state 가 다르면 실패로 본다`() {
        val redirect = GoogleAuth.parseRedirect("access_token=tok&state=other", "expected")
        assertTrue(redirect is GoogleAuth.Redirect.Failure)
        assertEquals("state_mismatch", (redirect as GoogleAuth.Redirect.Failure).error)
    }

    @Test
    fun `오류 해시는 이유를 남긴다`() {
        val redirect = GoogleAuth.parseRedirect("#error=access_denied&state=st1", "st1")
        assertTrue(redirect is GoogleAuth.Redirect.Failure)
        assertEquals("access_denied", (redirect as GoogleAuth.Redirect.Failure).error)
        assertEquals("Google 연결을 취소했어요", GoogleAuth.errorMessage("access_denied"))
    }

    @Test
    fun `처리할 것이 없는 해시는 None`() {
        assertEquals(GoogleAuth.Redirect.None, GoogleAuth.parseRedirect(""))
        assertEquals(GoogleAuth.Redirect.None, GoogleAuth.parseRedirect("#join=abc"))
        assertEquals(GoogleAuth.Redirect.None, GoogleAuth.parseRedirect(null))
    }

    @Test
    fun `파라미터는 퍼센트와 더하기를 모두 푼다`() {
        val params = GoogleAuth.parseParams("a=1&b=hello+world&c=%EC%9A%B0%EB%A6%AC")
        assertEquals("1", params["a"])
        assertEquals("hello world", params["b"])
        assertEquals("우리", params["c"])
    }

    @Test
    fun `콘솔 미등록 주소를 알아본다`() {
        assertTrue(
            GoogleAuth.isRedirectMismatch(
                "https://accounts.google.com/signin/oauth/error?authError=ChVyZWRpcmVjdF91cmlfbWlzbWF0Y2g",
            ),
        )
        assertFalse(GoogleAuth.isRedirectMismatch("https://accounts.google.com/v3/signin/identifier"))
        assertFalse(GoogleAuth.isRedirectMismatch(null))
    }

    @Test
    fun `토큰 JSON 은 웹앱이 읽는 모양이다`() {
        val json = GoogleAuth.tokenJson("tok-1", 1_700_000_000_000L, GoogleAuth.SCOPE_DRIVE)
        assertEquals(
            "{\"value\":\"tok-1\",\"exp\":1700000000000,\"scope\":\"https://www.googleapis.com/auth/drive\"}",
            json,
        )
        assertTrue(GoogleAuth.jsonEscape("a\"b\\c").contains("\\\""))
    }

    @Test
    fun `상태 값은 URL 에 그대로 쓸 수 있는 글자만 쓴다`() {
        val state = GoogleAuth.randomToken(16)
        assertTrue(state.length >= 20)
        assertTrue(Regex("^[A-Za-z0-9_-]+$").matches(state))
        assertFalse(state == GoogleAuth.randomToken(16))
    }

    /* ---------------- v1.1.12 · Authorization Code Flow ---------------- */

    @Test
    fun `쿼리의 code 를 읽는다`() {
        val redirect = GoogleAuth.parseRedirect("?code=4%2F0AbC-dEf&state=st7&scope=drive", "st7")
        assertTrue(redirect is GoogleAuth.Redirect.Code)
        val code = redirect as GoogleAuth.Redirect.Code
        assertEquals("4/0AbC-dEf", code.code)
        assertEquals("st7", code.state)
    }

    @Test
    fun `code 도 state 가 다르면 실패로 본다`() {
        val redirect = GoogleAuth.parseRedirect("code=abc&state=other", "expected")
        assertTrue(redirect is GoogleAuth.Redirect.Failure)
        assertEquals("state_mismatch", (redirect as GoogleAuth.Redirect.Failure).error)
    }

    @Test
    fun `access_denied 는 code 보다 먼저 실패로 본다`() {
        val redirect = GoogleAuth.parseRedirect("error=access_denied&state=st1", "st1")
        assertTrue(redirect is GoogleAuth.Redirect.Failure)
        assertEquals("access_denied", (redirect as GoogleAuth.Redirect.Failure).error)
    }
}
