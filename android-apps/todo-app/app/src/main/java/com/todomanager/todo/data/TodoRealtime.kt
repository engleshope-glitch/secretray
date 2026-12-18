package com.todomanager.todo.data

import com.todomanager.todo.core.RealtimeProtocol
import com.todomanager.todo.core.RealtimeState
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Supabase Realtime WebSocket 클라이언트(v1.0.18).
 *
 * 웹 일정수첩 v1.38 과 같은 채널을 구독해, 같은 계정 문서가 바뀌면 **즉시 pull** 하도록 알린다.
 * 규격(주소·참여 메시지·백오프·메시지 해석)은 [RealtimeProtocol] 에 있고, 여기서는 소켓·
 * 하트비트·재연결만 맡는다. 타이머는 앱 프로세스에 하나뿐인 데몬 스레드를 쓴다.
 *
 * - 화면이 보일 때만 [start], 뒤로 가면 [stop] 한다(배터리). 15초 폴링과 30분 WorkManager 는
 *   그대로 백업으로 남는다.
 * - 토큰은 부를 때마다 [tokenProvider] 로 새로 읽는다 — HTTP 쪽에서 갱신한 토큰을 그대로 쓴다.
 * - 서버가 publication 에 테이블을 넣지 않았으면 `system` 오류가 오고, 6번까지 다시 붙어 본 뒤
 *   [RealtimeState.OFF] 로 포기한다(그때도 폴링으로 정상 동작).
 */
class TodoRealtime(
    private val baseUrl: String,
    private val apiKey: String,
    private val table: String,
    private val tokenProvider: () -> String?,
    private val userIdProvider: () -> String?,
    private val listener: Listener,
) {

    interface Listener {
        /** 이 계정 줄이 바뀌었다 — 지금 pull 하라고 알린다(디바운스는 부르는 쪽). */
        fun onChanged()

        /** 연결 상태가 바뀌었다. */
        fun onState(state: RealtimeState)
    }

    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "todo-realtime").apply { isDaemon = true }
    }

    @Volatile private var socket: WebSocket? = null
    @Volatile private var stopped = true
    @Volatile private var lastInboundMs = 0L

    /** 마지막으로 끊긴 이유(설정 화면 진단용 — 화면에는 상태만 보여 준다). */
    @Volatile var lastReason: String = ""
        private set

    private val lock = Any()
    private var ref = 0L
    private var attempt = 0
    private var heartbeat: ScheduledFuture<*>? = null
    private var retry: ScheduledFuture<*>? = null
    private var retryPending = false

    /** 화면이 보이기 시작할 때 — 붙어 있지 않으면 붙는다. */
    fun start() {
        synchronized(lock) {
            stopped = false
            if (socket != null) return
            attempt = 0
        }
        open()
    }

    /** 화면이 가려지거나 로그아웃할 때 — 소켓을 닫고 타이머를 멈춘다. */
    fun stop() {
        synchronized(lock) {
            stopped = true
            cancelTimersLocked()
            socket?.cancel()
            socket = null
            retryPending = false
        }
        listener.onState(RealtimeState.OFF)
    }

    // ------------------------------ 소켓 ------------------------------

    private fun open() {
        if (stopped) return
        val token = tokenProvider()?.takeIf { it.isNotEmpty() }
        val userId = userIdProvider()?.takeIf { it.isNotEmpty() }
        if (token == null || userId == null) {
            listener.onState(RealtimeState.OFF)
            return
        }
        val request = Request.Builder()
            .url(RealtimeProtocol.websocketUrl(baseUrl, apiKey, token))
            .build()
        listener.onState(if (attempt == 0) RealtimeState.CONNECTING else RealtimeState.RETRYING)
        val created = sharedClient.newWebSocket(request, Client(token, userId))
        synchronized(lock) {
            if (stopped) {
                created.cancel()
                return
            }
            socket = created
        }
    }

    private inner class Client(
        private val token: String,
        private val userId: String,
    ) : WebSocketListener() {

        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (stopped) {
                webSocket.cancel()
                return
            }
            lastInboundMs = System.currentTimeMillis()
            val joinRef = nextRef()
            webSocket.send(RealtimeProtocol.joinMessage(table, userId, token, joinRef))
            startHeartbeat(webSocket)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (stopped) return
            lastInboundMs = System.currentTimeMillis()
            when (val message = RealtimeProtocol.classify(text)) {
                is RealtimeProtocol.Message.Live -> {
                    synchronized(lock) {
                        attempt = 0
                        retryPending = false
                    }
                    listener.onState(RealtimeState.LIVE)
                }

                is RealtimeProtocol.Message.Rejected -> retryLater(message.reason)

                is RealtimeProtocol.Message.Changed -> {
                    // 다른 계정 줄이면 무시(RLS 로 이미 걸러지지만 방어)
                    val rowUser = message.userId
                    if (rowUser == null || rowUser.isEmpty() || rowUser == userId) listener.onChanged()
                }

                is RealtimeProtocol.Message.Other -> Unit
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            retryLater(t.message ?: t.javaClass.simpleName)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            retryLater(reason.ifEmpty { "closed:$code" })
        }
    }

    private fun startHeartbeat(webSocket: WebSocket) {
        val task = scheduler.scheduleWithFixedDelay(Runnable {
            if (stopped) return@Runnable
            if (RealtimeProtocol.shouldReconnect(lastInboundMs, System.currentTimeMillis())) {
                retryLater("no-heartbeat")
                return@Runnable
            }
            val sent = runCatching { webSocket.send(RealtimeProtocol.heartbeatMessage(nextRef())) }.getOrDefault(false)
            if (!sent) retryLater("send-failed")
        }, RealtimeProtocol.HEARTBEAT_MS, RealtimeProtocol.HEARTBEAT_MS, TimeUnit.MILLISECONDS)
        synchronized(lock) {
            heartbeat?.cancel(false)
            heartbeat = task
        }
    }

    /** 끊겼다 — 정해진 백오프 뒤에 다시 붙는다. 이미 예약돼 있으면 한 번만. */
    private fun retryLater(reason: String) {
        lastReason = reason
        val wait: Long
        synchronized(lock) {
            if (stopped || retryPending) return
            attempt += 1
            if (attempt > RealtimeProtocol.RETRY_LIMIT) {
                socket?.cancel()
                socket = null
                listener.onState(RealtimeState.OFF)
                return
            }
            retryPending = true
            heartbeat?.cancel(false)
            heartbeat = null
            socket?.cancel()
            socket = null
            wait = RealtimeProtocol.backoffMs(attempt)
            retry = scheduler.schedule(Runnable {
                synchronized(lock) {
                    retryPending = false
                    retry = null
                }
                open()
            }, wait, TimeUnit.MILLISECONDS)
        }
        listener.onState(RealtimeState.RETRYING)
    }

    private fun cancelTimersLocked() {
        heartbeat?.cancel(false)
        heartbeat = null
        retry?.cancel(false)
        retry = null
    }

    private fun nextRef(): String = synchronized(lock) {
        ref += 1
        ref.toString()
    }

    /** 계정을 바꾸거나 앱이 끝날 때 — 소켓을 닫고 이 객체의 스레드도 정리한다. */
    fun shutdown() {
        stop()
        scheduler.shutdownNow()
    }

    companion object {
        /** 붙어 있는데도 이만큼 조용하면 죽은 연결로 본다. */
        const val SILENCE_MS = RealtimeProtocol.SILENCE_MS

        /**
         * 소켓 하나만 쓰므로 클라이언트도 하나를 나눠 쓴다.
         * (계정을 바꿔도 OkHttp 스레드 풀이 새로 생기지 않는다.)
         */
        private val sharedClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                // 소켓은 오래 열어 두므로 읽기 제한을 두지 않는다(살아 있는지는 하트비트로 본다).
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }
    }
}
