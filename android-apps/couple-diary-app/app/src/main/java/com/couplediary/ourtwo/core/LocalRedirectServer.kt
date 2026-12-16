package com.couplediary.ourtwo.core

import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException

/** 승인 화면에서 돌아온 결과. */
sealed class AuthOutcome {
    data class Token(val value: String, val expiresIn: Long, val scope: String) : AuthOutcome()
    /** v1.1.12 · Authorization Code Flow — 코드와 원본 쿼리를 그대로 웹앱에 넘긴다(교환은 서버에서). */
    data class Code(val code: String, val state: String, val query: String) : AuthOutcome()
    data class Failure(val error: String) : AuthOutcome()
    object Timeout : AuthOutcome()
}

/**
 * 구글 승인 결과를 받는 아주 작은 로컬 HTTP 서버(127.0.0.1:8765).
 *
 * 브라우저가 `http://127.0.0.1:8765/oauth2redirect#access_token=…` 로 돌아오면
 * **해시(#)는 서버로 전송되지 않는다.** 그래서 먼저 안내 페이지를 내려 주고,
 * 그 페이지의 자바스크립트가 해시를 `/token?f=…` 로 한 번 더 보내 준다.
 *
 * 화면·안드로이드 API 에 기대지 않는 순수 소켓 구현이라 JVM 단위 테스트로 그대로 검증한다.
 */
class LocalRedirectServer(
    private val port: Int = GoogleAuth.REDIRECT_PORT,
    private val timeoutMs: Int = 300_000,
) {

    private var server: ServerSocket? = null

    /** 실제로 열린 포트(테스트에서는 0 을 주어 임의 포트를 받는다). */
    val boundPort: Int
        get() = server?.localPort ?: port

    /** 포트를 연다. 다른 앱이 이미 쓰고 있으면 false. */
    fun start(): Boolean {
        close()
        return try {
            server = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(InetAddress.getByName(HOST), port))
                soTimeout = POLL_MS
            }
            true
        } catch (e: Exception) {
            close()
            false
        }
    }

    fun close() {
        try {
            server?.close()
        } catch (e: IOException) {
            // 이미 닫힘
        }
        server = null
    }

    /**
     * 승인 결과가 올 때까지 기다린다(최대 [timeoutMs]).
     * 결과가 오면 즉시 [AuthOutcome.Token] / [AuthOutcome.Failure] 로 돌아간다.
     */
    fun await(expectedState: String = ""): AuthOutcome {
        val srv = server ?: return AuthOutcome.Failure("no_server")
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val socket = try {
                srv.accept()
            } catch (e: SocketTimeoutException) {
                continue
            } catch (e: IOException) {
                return AuthOutcome.Failure("server_closed")
            }
            val outcome = socket.use { handle(it, expectedState) }
            if (outcome != null) return outcome
        }
        return AuthOutcome.Timeout
    }

    /** 한 번의 요청을 처리한다. 결과가 확정되면 그 값을, 아니면 null(계속 대기). */
    private fun handle(socket: Socket, expectedState: String): AuthOutcome? {
        socket.soTimeout = READ_TIMEOUT_MS
        val input: InputStream = socket.getInputStream()
        val reader = input.bufferedReader(Charsets.UTF_8)
        val requestLine = try {
            reader.readLine()
        } catch (e: IOException) {
            null
        } ?: return null
        // 남은 헤더는 읽어서 버린다(비어 있는 줄까지).
        try {
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
            }
        } catch (e: IOException) {
            // 헤더가 잘려도 요청 줄만으로 처리한다
        }

        val parts = requestLine.split(" ")
        val target = parts.getOrNull(1).orEmpty()
        val path = pathOf(target)
        val query = target.substringAfter('?', "")

        return when (path) {
            GoogleAuth.REDIRECT_PATH -> {
                val params = GoogleAuth.parseParams(query)
                val hasResult = params.containsKey("access_token") ||
                    params.containsKey("error") ||
                    params.containsKey("code")
                if (!hasResult) {
                    // 해시(#)는 서버로 오지 않는다 → 안내 페이지가 해시를 /token 으로 넘겨 준다.
                    respond(
                        socket,
                        page(
                            title = "Google 연결 확인 중",
                            body = "잠시만 기다려 주세요. 창이 그대로면 아래 버튼을 눌러 앱으로 돌아가세요.",
                            script = FORWARD_SCRIPT,
                        ),
                    )
                    null
                } else {
                    val redirect = GoogleAuth.parseRedirect(query, expectedState)
                    respond(socket, finishPage(redirect))
                    outcomeOf(redirect, query)
                }
            }

            TOKEN_PATH -> {
                val params = GoogleAuth.parseParams(query)
                val forward = params["f"].orEmpty()
                val redirect = GoogleAuth.parseRedirect(forward, expectedState)
                respond(socket, jsonFor(redirect), contentType = "application/json; charset=utf-8")
                outcomeOf(redirect, forward)
            }

            "/favicon.ico" -> {
                respond(socket, "", status = "204 No Content", contentType = "image/x-icon")
                null
            }

            else -> {
                respond(socket, page("길을 찾지 못했어요", "앱으로 돌아가 다시 시도해 주세요.", ""), status = "404 Not Found")
                null
            }
        }
    }

    private fun outcomeOf(redirect: GoogleAuth.Redirect, query: String = ""): AuthOutcome = when (redirect) {
        is GoogleAuth.Redirect.Token -> AuthOutcome.Token(redirect.value, redirect.expiresIn, redirect.scope)
        is GoogleAuth.Redirect.Code -> AuthOutcome.Code(redirect.code, redirect.state, query)
        is GoogleAuth.Redirect.Failure -> AuthOutcome.Failure(redirect.error)
        GoogleAuth.Redirect.None -> AuthOutcome.Failure("empty")
    }

    /** 안내 페이지의 스크립트가 읽는 응답(`{"ok":true,"message":"…"}`). 토큰 값은 담지 않는다. */
    internal fun jsonFor(redirect: GoogleAuth.Redirect): String {
        val (ok, message) = when (redirect) {
            is GoogleAuth.Redirect.Token -> true to "Google에 연결했어요"
            is GoogleAuth.Redirect.Code -> true to "Google에 연결했어요"
            is GoogleAuth.Redirect.Failure -> false to GoogleAuth.errorMessage(redirect.error)
            GoogleAuth.Redirect.None -> false to "승인 결과를 받지 못했어요"
        }
        return "{\"ok\":" + ok + ",\"message\":\"" + GoogleAuth.jsonEscape(message) + "\"}"
    }

    private fun pathOf(target: String): String {
        var t = target
        if (t.startsWith("http://") || t.startsWith("https://")) {
            val idx = t.indexOf('/', t.indexOf("//") + 2)
            t = if (idx >= 0) t.substring(idx) else "/"
        }
        return t.substringBefore('?').substringBefore('#')
    }

    private fun respond(
        socket: Socket,
        body: String,
        status: String = "200 OK",
        contentType: String = "text/html; charset=utf-8",
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = buildString {
            append("HTTP/1.1 ").append(status).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        try {
            val out = socket.getOutputStream()
            out.write(head.toByteArray(Charsets.UTF_8))
            out.write(bytes)
            out.flush()
        } catch (e: IOException) {
            // 브라우저가 먼저 끊었을 수 있다
        }
    }

    /** 결과가 들어온 뒤 보여 주는 화면(토큰은 화면에 쓰지 않는다). */
    private fun finishPage(redirect: GoogleAuth.Redirect): String = when (redirect) {
        is GoogleAuth.Redirect.Token -> page(
            title = "Google에 연결했어요",
            body = "이제 앱으로 돌아가면 사진을 올리고 볼 수 있어요.",
        )
        is GoogleAuth.Redirect.Code -> page(
            title = "Google에 연결했어요",
            body = "이제 앱으로 돌아가면 사진을 올리고 볼 수 있어요.",
        )
        is GoogleAuth.Redirect.Failure -> page(
            title = "연결하지 못했어요",
            body = GoogleAuth.errorMessage(redirect.error) + "<br>앱으로 돌아가 다시 시도해 주세요.",
        )
        GoogleAuth.Redirect.None -> page(
            title = "연결하지 못했어요",
            body = "승인 결과를 받지 못했어요. 앱으로 돌아가 다시 시도해 주세요.",
        )
    }

    companion object {
        const val HOST = "127.0.0.1"
        const val TOKEN_PATH = "/token"
        private const val POLL_MS = 500
        private const val READ_TIMEOUT_MS = 4000

        /** 해시를 /token 으로 넘기고, 끝나면 앱으로 돌아갈 버튼을 눌러 준다. */
        private const val FORWARD_SCRIPT = """
    (function () {
      var hash = String(location.hash || '').replace(/^#/, '');
      var box = document.getElementById('msg');
      var head = document.querySelector('h1');
      if (!hash) { return; }
      fetch('/token?f=' + encodeURIComponent(hash), { cache: 'no-store' })
        .then(function (r) { return r.text(); })
        .then(function (text) {
          var ok = false, msg = '승인 결과를 받지 못했어요';
          try { var j = JSON.parse(text); ok = !!j.ok; msg = j.message || msg; } catch (e) {}
          if (box) { box.textContent = msg; }
          if (head) { head.textContent = ok ? 'Google에 연결했어요' : '연결하지 못했어요'; }
          document.body.className = ok ? 'ok' : 'err';
          if (ok) { setTimeout(function () { location.href = 'couplediary://oauth/done'; }, 700); }
        })
        .catch(function () { if (box) { box.textContent = '앱과 연결하지 못했어요'; } });
    })();
"""

        /**
         * 브라우저에 내려 주는 안내 화면. 앱과 같은 파스텔 톤으로 아주 단순하게.
         * [script] 가 있으면 해시 전달 스크립트가 함께 들어간다.
         */
        fun page(title: String, body: String, script: String = ""): String = """
<!doctype html><html lang="ko"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>${escape(title)}</title><style>
:root{color-scheme:light dark}
body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;
 background:#FFF7F4;color:#3B2C33;font-family:-apple-system,system-ui,"Apple SD Gothic Neo","Malgun Gothic",sans-serif;padding:24px}
.card{max-width:340px;width:100%;text-align:center;background:#fff;border-radius:22px;padding:30px 22px;
 box-shadow:0 10px 30px rgba(160,110,130,.14)}
h1{font-size:19px;margin:0 0 10px}
p{font-size:14px;line-height:1.65;color:#6E5B64;margin:0}
.go{display:inline-block;margin-top:18px;padding:12px 20px;border-radius:14px;text-decoration:none;
 background:#F4A3B6;color:#fff;font-weight:700;font-size:15px}
body.ok .card{box-shadow:0 10px 30px rgba(120,190,160,.20)}
body.err .card{box-shadow:0 10px 30px rgba(220,120,120,.20)}
@media (prefers-color-scheme:dark){
 body{background:#241C23;color:#F3E7EC}
 .card{background:#2E242C;box-shadow:none}
 p{color:#C9B7BF}
}
</style></head><body><div class="card">
<h1>${escape(title)}</h1><p id="msg">${body}</p>
<a class="go" href="couplediary://oauth/done">앱으로 돌아가기</a>
</div><script>${script}</script></body></html>
"""

        fun escape(text: String): String = text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
    }
}
