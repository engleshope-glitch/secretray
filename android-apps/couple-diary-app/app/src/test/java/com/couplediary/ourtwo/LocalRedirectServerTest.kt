package com.couplediary.ourtwo

import com.couplediary.ourtwo.core.AuthOutcome
import com.couplediary.ourtwo.core.GoogleAuth
import com.couplediary.ourtwo.core.LocalRedirectServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Socket
import java.net.URLEncoder

/**
 * 실제 소켓으로 로컬 복귀 서버를 검증한다.
 * (브라우저가 하는 일: ① /oauth2redirect 로 접속 → 안내 페이지 ② 해시를 /token?f= 로 전달)
 */
class LocalRedirectServerTest {

    private fun httpGet(port: Int, path: String): String {
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 4000
            val out = socket.getOutputStream()
            out.write(
                ("GET " + path + " HTTP/1.1\r\nHost: 127.0.0.1:" + port +
                    "\r\nConnection: close\r\n\r\n").toByteArray(Charsets.UTF_8),
            )
            out.flush()
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
            val sb = StringBuilder()
            var line = reader.readLine()
            while (line != null) {
                sb.append(line).append('\n')
                if (line.isEmpty()) break
                line = reader.readLine()
            }
            // 본문
            val rest = reader.readText()
            return sb.toString() + rest
        }
    }

    private fun awaitInThread(server: LocalRedirectServer, state: String): Pair<Thread, () -> AuthOutcome?> {
        var outcome: AuthOutcome? = null
        val thread = Thread { outcome = server.await(state) }
        thread.isDaemon = true
        thread.start()
        return thread to { outcome }
    }

    @Test
    fun `안내 페이지는 해시를 token 으로 넘기도록 안내한다`() {
        val server = LocalRedirectServer(0, 6000)
        assertTrue(server.start())
        try {
            val (thread, result) = awaitInThread(server, "st1")
            val page = httpGet(server.boundPort, "/oauth2redirect")
            assertTrue(page.contains("200 OK"))
            assertTrue("안내 페이지에 해시 전달 스크립트가 있어야 한다", page.contains("location.hash"))
            assertTrue("앱으로 돌아가기 버튼", page.contains("couplediary://oauth/done"))

            val forwarded = URLEncoder.encode(
                "access_token=tok-123&expires_in=3600&state=st1&scope=" + GoogleAuth.SCOPE_DRIVE,
                "UTF-8",
            )
            val body = httpGet(server.boundPort, "/token?f=" + forwarded)
            assertTrue("JSON 응답", body.contains("application/json"))
            assertTrue(body.contains("\"ok\":true"))

            thread.join(4000)
            val outcome = result()
            assertTrue(outcome is AuthOutcome.Token)
            val token = outcome as AuthOutcome.Token
            assertEquals("tok-123", token.value)
            assertEquals(3600L, token.expiresIn)
            assertEquals(GoogleAuth.SCOPE_DRIVE, token.scope)
        } finally {
            server.close()
        }
    }

    @Test
    fun `오류 해시는 실패로 돌려준다`() {
        val server = LocalRedirectServer(0, 6000)
        assertTrue(server.start())
        try {
            val (thread, result) = awaitInThread(server, "st2")
            httpGet(server.boundPort, "/oauth2redirect")
            val forwarded = URLEncoder.encode("error=access_denied&state=st2", "UTF-8")
            val body = httpGet(server.boundPort, "/token?f=" + forwarded)
            assertTrue(body.contains("\"ok\":false"))
            thread.join(4000)
            val outcome = result()
            assertTrue(outcome is AuthOutcome.Failure)
            assertEquals("access_denied", (outcome as AuthOutcome.Failure).error)
        } finally {
            server.close()
        }
    }

    @Test
    fun `다른 state 의 결과는 받지 않는다`() {
        val server = LocalRedirectServer(0, 6000)
        assertTrue(server.start())
        try {
            val (thread, result) = awaitInThread(server, "expected")
            httpGet(server.boundPort, "/oauth2redirect")
            val forwarded = URLEncoder.encode("access_token=tok&state=other", "UTF-8")
            httpGet(server.boundPort, "/token?f=" + forwarded)
            thread.join(4000)
            val outcome = result()
            assertTrue(outcome is AuthOutcome.Failure)
            assertEquals("state_mismatch", (outcome as AuthOutcome.Failure).error)
        } finally {
            server.close()
        }
    }

    @Test
    fun `결과가 없으면 시간이 지나 Timeout`() {
        val server = LocalRedirectServer(0, 700)
        assertTrue(server.start())
        try {
            val start = System.currentTimeMillis()
            val outcome = server.await("st3")
            assertTrue(outcome is AuthOutcome.Timeout)
            assertTrue(System.currentTimeMillis() - start >= 600)
        } finally {
            server.close()
        }
    }

    @Test
    fun `포트를 이미 쓰고 있으면 시작하지 않는다`() {
        val first = LocalRedirectServer(0, 1000)
        assertTrue(first.start())
        val samePort = LocalRedirectServer(first.boundPort, 1000)
        try {
            assertTrue("같은 포트 두 번째는 실패해야 한다", !samePort.start())
        } finally {
            samePort.close()
            first.close()
        }
    }

    @Test
    fun `안내 페이지는 제목을 이스케이프한다`() {
        val page = LocalRedirectServer.page("<b>hi</b>", "본문 <br>안내")
        assertTrue(page.contains("&lt;b&gt;hi&lt;/b&gt;"))
        // 본문은 우리가 만든 HTML 조각이라 그대로 넣는다(줄바꿈 등)
        assertTrue(page.contains("본문 <br>안내"))
    }

    /* ---------------- v1.1.12 · Authorization Code Flow ---------------- */

    @Test
    fun `쿼리로 온 code 를 그대로 돌려준다`() {
        val server = LocalRedirectServer(0, 6000)
        assertTrue(server.start())
        try {
            val (thread, result) = awaitInThread(server, "st9")
            val page = httpGet(server.boundPort, "/oauth2redirect?code=CODE-123&state=st9&scope=drive")
            assertTrue("연결 완료 안내", page.contains("Google에 연결했어요"))
            thread.join(4000)
            val outcome = result()
            assertTrue(outcome is AuthOutcome.Code)
            val code = outcome as AuthOutcome.Code
            assertEquals("CODE-123", code.code)
            assertEquals("st9", code.state)
            assertTrue("원본 쿼리를 함께 넘긴다", code.query.contains("code=CODE-123"))
        } finally {
            server.close()
        }
    }

    @Test
    fun `code 도 다른 state 면 받지 않는다`() {
        val server = LocalRedirectServer(0, 6000)
        assertTrue(server.start())
        try {
            val (thread, result) = awaitInThread(server, "expected")
            httpGet(server.boundPort, "/oauth2redirect?code=CODE&state=other")
            thread.join(4000)
            val outcome = result()
            assertTrue(outcome is AuthOutcome.Failure)
            assertEquals("state_mismatch", (outcome as AuthOutcome.Failure).error)
        } finally {
            server.close()
        }
    }
}
