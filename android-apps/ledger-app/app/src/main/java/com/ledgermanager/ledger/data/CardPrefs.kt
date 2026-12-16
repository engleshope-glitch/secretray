package com.ledgermanager.ledger.data

import android.content.Context
import android.content.SharedPreferences
import com.ledgermanager.ledger.card.CardQueueStore
import com.ledgermanager.ledger.core.CardSignature
import com.ledgermanager.ledger.core.WidgetStyle
import com.ledgermanager.ledger.core.json.Json
import com.ledgermanager.ledger.core.json.JsonValue
import java.util.UUID

/** 아직 서버로 못 보낸 카드 알림. 네트워크·로그인이 돌아오면 다시 보낸다. */
data class QueuedCard(
    val id: String,
    val app: String,
    val title: String,
    val body: String,
    val postedAtMillis: Long,
    val attempts: Int = 0,
)

/**
 * 설정 화면의 '최근 자동 인식/기록' 한 줄.
 * status: `sent`(서버로 보냄) · `waiting`(대기열에 있음) · `skipped`(넣지 않음)
 */
data class CardLogEntry(
    val id: String,
    val atMillis: Long,
    val app: String,
    val label: String,
    val amount: Long,
    val status: String,
    val message: String,
)

/**
 * 카드 알림 자동 입력에 필요한 값만 모아 두는 저장소.
 * 웹앱의 localStorage(로그인·토큰)와 별개로, 앱이 앱을 닫아도 이어서 쓰도록 SharedPreferences 에 둔다.
 */
class CardPrefs(context: Context) : CardQueueStore {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("ledger_card", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = sp.getBoolean(KEY_ENABLED, true)
        set(value) = sp.edit().putBoolean(KEY_ENABLED, value).apply()

    override var webhookToken: String
        get() = sp.getString(KEY_TOKEN, "").orEmpty()
        set(value) = sp.edit().putString(KEY_TOKEN, value.orEmpty()).apply()

    /** 설정 화면 위쪽에 보여 줄 마지막 상태 문구. */
    var lastNotice: String
        get() = sp.getString(KEY_NOTICE, "").orEmpty()
        set(value) = sp.edit().putString(KEY_NOTICE, value.orEmpty()).apply()

    override fun loadSession(): AuthSession? = AuthSession.fromJson(sp.getString(KEY_SESSION, null))

    @Synchronized
    override fun saveSession(session: AuthSession?) {
        sp.edit().apply {
            if (session == null) remove(KEY_SESSION) else putString(KEY_SESSION, session.toJson())
        }.apply()
    }

    /* ---------------- 전송 대기열 ---------------- */

    @Synchronized
    override fun loadQueue(): MutableList<QueuedCard> {
        val arr = Json.parseObjectOrNull("{\"q\":${sp.getString(KEY_QUEUE, "[]") ?: "[]"}}")
            ?.arr("q") ?: return mutableListOf()
        val out = mutableListOf<QueuedCard>()
        for (item in arr.items) {
            val o = item as? JsonValue.Obj ?: continue
            out.add(
                QueuedCard(
                    id = o.string("id").orEmpty(),
                    app = o.string("app").orEmpty(),
                    title = o.string("title").orEmpty(),
                    body = o.string("body").orEmpty(),
                    postedAtMillis = (o["at"] as? JsonValue.Num)?.long ?: 0L,
                    attempts = (o["attempts"] as? JsonValue.Num)?.long?.toInt() ?: 0,
                ),
            )
        }
        return out
    }

    @Synchronized
    fun saveQueue(items: List<QueuedCard>) {
        val arr = JsonValue.Arr()
        for (it in items.takeLast(MAX_QUEUE)) {
            val o = JsonValue.Obj()
            o.put("id", JsonValue.Str(it.id))
            o.put("app", JsonValue.Str(it.app))
            o.put("title", JsonValue.Str(it.title))
            o.put("body", JsonValue.Str(it.body))
            o.put("at", JsonValue.Num(it.postedAtMillis.toString()))
            o.put("attempts", JsonValue.Num(it.attempts.toString()))
            arr.add(o)
        }
        sp.edit().putString(KEY_QUEUE, Json.encode(arr)).apply()
    }

    /** 같은 알림이 두 번 들어와도 대기열에 한 번만 쌓이도록 id 로 확인한다. */
    @Synchronized
    fun enqueue(item: QueuedCard): Boolean {
        val queue = loadQueue()
        if (queue.any { it.id == item.id }) return false
        queue.add(item)
        saveQueue(queue)
        return true
    }

    @Synchronized
    override fun removeQueued(id: String) {
        saveQueue(loadQueue().filterNot { it.id == id })
    }

    @Synchronized
    override fun markQueuedAttempt(id: String) {
        val queue = loadQueue()
        val idx = queue.indexOfFirst { it.id == id }
        if (idx >= 0) {
            queue[idx] = queue[idx].copy(attempts = queue[idx].attempts + 1)
            saveQueue(queue)
        }
    }

    /* ---------------- 최근 기록 로그 ---------------- */

    @Synchronized
    fun loadLogs(): MutableList<CardLogEntry> {
        val arr = Json.parseObjectOrNull("{\"q\":${sp.getString(KEY_LOGS, "[]") ?: "[]"}}")
            ?.arr("q") ?: return mutableListOf()
        val out = mutableListOf<CardLogEntry>()
        for (item in arr.items) {
            val o = item as? JsonValue.Obj ?: continue
            out.add(
                CardLogEntry(
                    id = o.string("id").orEmpty(),
                    atMillis = (o["at"] as? JsonValue.Num)?.long ?: 0L,
                    app = o.string("app").orEmpty(),
                    label = o.string("label").orEmpty(),
                    amount = (o["amount"] as? JsonValue.Num)?.long ?: 0L,
                    status = o.string("status").orEmpty(),
                    message = o.string("message").orEmpty(),
                ),
            )
        }
        return out
    }

    @Synchronized
    fun saveLogs(items: List<CardLogEntry>) {
        val arr = JsonValue.Arr()
        for (it in items.takeLast(MAX_LOGS)) {
            val o = JsonValue.Obj()
            o.put("id", JsonValue.Str(it.id))
            o.put("at", JsonValue.Num(it.atMillis.toString()))
            o.put("app", JsonValue.Str(it.app))
            o.put("label", JsonValue.Str(it.label))
            o.put("amount", JsonValue.Num(it.amount.toString()))
            o.put("status", JsonValue.Str(it.status))
            o.put("message", JsonValue.Str(it.message))
            arr.add(o)
        }
        sp.edit().putString(KEY_LOGS, Json.encode(arr)).apply()
    }

    @Synchronized
    fun addLog(entry: CardLogEntry) {
        val list = loadLogs()
        list.add(entry)
        saveLogs(list)
    }

    @Synchronized
    override fun updateLog(id: String, status: String, message: String) {
        val list = loadLogs()
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return
        list[idx] = list[idx].copy(status = status, message = message)
        saveLogs(list)
    }

    /* ---------------- 중복 판단용 최근 결제 ---------------- */

    @Synchronized
    fun loadRecent(): MutableList<CardSignature> {
        val arr = Json.parseObjectOrNull("{\"q\":${sp.getString(KEY_RECENT, "[]") ?: "[]"}}")
            ?.arr("q") ?: return mutableListOf()
        val out = mutableListOf<CardSignature>()
        for (item in arr.items) {
            val o = item as? JsonValue.Obj ?: continue
            val date = o.string("d").orEmpty()
            if (date.isEmpty()) continue
            out.add(
                CardSignature(
                    date = date,
                    amount = (o["a"] as? JsonValue.Num)?.long ?: 0L,
                    postedAtMillis = (o["t"] as? JsonValue.Num)?.long ?: 0L,
                ),
            )
        }
        return out
    }

    @Synchronized
    fun addRecent(signature: CardSignature) {
        val now = System.currentTimeMillis()
        val list = loadRecent().filter { now - it.postedAtMillis < DAY_MS }.toMutableList()
        list.add(signature)
        val arr = JsonValue.Arr()
        for (it in list.takeLast(MAX_RECENT)) {
            val o = JsonValue.Obj()
            o.put("d", JsonValue.Str(it.date))
            o.put("a", JsonValue.Num(it.amount.toString()))
            o.put("t", JsonValue.Num(it.postedAtMillis.toString()))
            arr.add(o)
        }
        sp.edit().putString(KEY_RECENT, Json.encode(arr)).apply()
    }

    fun newId(): String = UUID.randomUUID().toString()

    /* ---------------- 홈 화면 위젯 스타일 ---------------- */

    /**
     * `＋ 빠른 기록` 위젯의 배경 투명도·테마·글자색.
     *
     * 위젯은 앱 프로세스 없이도 이 값을 읽어 그리므로 앱 전용 저장소에 둔다.
     * 계정(클라우드)과 상관없이 **이 기기의 위젯 모양**이다.
     */
    var widgetStyle: WidgetStyle
        get() = WidgetStyle.of(
            transparency = sp.getString(KEY_WIDGET_TRANSPARENCY, null),
            theme = sp.getString(KEY_WIDGET_THEME, null),
            textColor = sp.getString(KEY_WIDGET_TEXT_COLOR, null),
        )
        set(value) {
            sp.edit()
                .putString(KEY_WIDGET_TRANSPARENCY, value.transparency.wire)
                .putString(KEY_WIDGET_THEME, value.theme.wire)
                .putString(KEY_WIDGET_TEXT_COLOR, value.textColor.wire)
                .apply()
        }

    companion object {
        private const val KEY_ENABLED = "enabled"
        private const val KEY_TOKEN = "webhook_token"
        private const val KEY_WIDGET_TRANSPARENCY = "widget_transparency.v1"
        private const val KEY_WIDGET_THEME = "widget_theme.v1"
        private const val KEY_WIDGET_TEXT_COLOR = "widget_text_color.v1"
        private const val KEY_NOTICE = "last_notice"
        private const val KEY_SESSION = "session"
        private const val KEY_QUEUE = "queue"
        private const val KEY_LOGS = "logs"
        private const val KEY_RECENT = "recent"
        private const val MAX_QUEUE = 200
        private const val MAX_LOGS = 60
        private const val MAX_RECENT = 40
        private const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
