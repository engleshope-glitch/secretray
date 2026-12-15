package com.picklechat.app.core

/** 알림 점검 결과의 종류. */
enum class PollStatus {
    /** 새 글이 있어 알림을 띄운다. */
    NEW,

    /** 새 글이 없다. */
    NO_NEW,

    /** 첫 점검 — 지금까지 쌓인 글은 알리지 않고 시작점만 잡았다. */
    BASELINE,

    /** 접속 정보가 없어 점검하지 않았다(웹앱을 아직 열지 않은 경우). */
    DISABLED,

    /** 네트워크·서버 오류. 다음 주기에 다시 시도한다. */
    FAILED,
}

/** 점검 한 번의 결과. */
data class PollResult(
    val status: PollStatus,
    val cursor: Long,
    val messages: List<ChatMessage> = emptyList(),
) {
    val shouldNotify: Boolean get() = status == PollStatus.NEW && messages.isNotEmpty()
}

/** HTTP 응답에서 필요한 만큼(상태 코드·본문). */
data class HttpResponse(val code: Int, val body: String?)

/** 테스트에서 갈아 끼울 수 있는 GET 한 번. */
interface HttpGet {
    fun get(url: String, apiKey: String): HttpResponse
}

/**
 * 백그라운드에서 단톡방 테이블을 읽어 새 글을 찾는다.
 *
 * - 첫 점검(저장된 번호 0)은 **알리지 않고** 가장 큰 번호만 기억한다. 알림을 켠 순간
 *   지난 대화 전부가 알림으로 쏟아지지 않게 하기 위해서다.
 * - 이후에는 `id=gt.<번호>` 로 그 뒤에 온 글만 읽는다(같은 초에 여러 글이 와도 안전).
 * - 기기에서 앱을 열어 둔 동안 읽은 글은 페이지가 번호를 올려 주므로, 알림은 앱 밖에
 *   있을 때 도착한 글에만 뜬다.
 */
class MessagePoller(private val http: HttpGet, private val limit: Int = 30) {

    fun poll(config: AlertApi?, cursor: Long): PollResult {
        if (config == null || config.url.isBlank() || config.key.isBlank()) {
            return PollResult(PollStatus.DISABLED, cursor)
        }
        val base = config.url.trimEnd('/')
        val safeCursor = cursor.coerceAtLeast(0L)
        return if (safeCursor <= 0L) baseline(base, config.key) else since(base, config.key, safeCursor)
    }

    private fun baseline(base: String, key: String): PollResult {
        val url = "$base/rest/v1/${TABLE}?select=id&order=id.desc&limit=1"
        val res = http.get(url, key)
        if (res.code != 200 || res.body == null) return PollResult(PollStatus.FAILED, 0L)
        val newest = MessageAlert.parseRows(res.body).maxOfOrNull { it.id } ?: 0L
        return PollResult(PollStatus.BASELINE, newest)
    }

    private fun since(base: String, key: String, cursor: Long): PollResult {
        val url = "$base/rest/v1/$TABLE?select=id,sender_name,content" +
            "&id=gt.$cursor&order=id.asc&limit=$limit"
        val res = http.get(url, key)
        if (res.code != 200 || res.body == null) return PollResult(PollStatus.FAILED, cursor)
        val rows = MessageAlert.parseRows(res.body)
        if (rows.isEmpty()) return PollResult(PollStatus.NO_NEW, cursor)
        val next = maxOf(rows.maxOf { it.id }, cursor)
        return PollResult(PollStatus.NEW, next, rows)
    }

    companion object {
        const val TABLE = "pickle_chat_messages"
    }
}
