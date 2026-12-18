package com.todomanager.todo.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import com.todomanager.todo.core.Categories
import com.todomanager.todo.core.CategoryColor
import com.todomanager.todo.core.CategoryEdits
import com.todomanager.todo.core.Todo
import com.todomanager.todo.core.TodoBackup
import com.todomanager.todo.core.TodoCategory
import com.todomanager.todo.core.TodoDocument
import com.todomanager.todo.core.TodoDue
import com.todomanager.todo.core.TodoFilter
import com.todomanager.todo.core.TodoQuickAction
import com.todomanager.todo.core.TodoRepeatPlan
import com.todomanager.todo.core.TodoSort
import com.todomanager.todo.core.SyncOutcome
import com.todomanager.todo.core.TodoSessionSeed
import com.todomanager.todo.core.TodoSync
import com.todomanager.todo.core.TodoTrash
import com.todomanager.todo.core.RealtimeState
import com.todomanager.todo.core.Todos
import java.time.LocalDate
import com.todomanager.todo.core.TrashedTodo
import com.todomanager.todo.core.WidgetStyle
import com.todomanager.todo.core.json.JsonValue
import com.todomanager.todo.reminder.TodoNotifications
import com.todomanager.todo.reminder.TodoReminders
import com.todomanager.todo.widget.TodoWidgetProvider
import com.todomanager.todo.work.TodoSyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 앱의 한 곳에서 할 일 문서와 클라우드 동기화를 맡는다.
 *
 * - 할 일을 고치면 즉시 기기에 저장하고 `meta.domains.todos` 만 새 시각으로 표시한다.
 * - 계정마다 문서를 따로 둔다(같은 기기에서 다른 계정으로 로그인해도 할 일이 섞이지 않음).
 * - 로그인해 있으면 0.3초 뒤 자동으로 올린다(v1.0.18).
 * - 올릴 때는 원격 문서를 먼저 받아 `todos` 만 갈아 끼운다 → 일정·메모 등 다른 영역은 그대로.
 * - 홈 화면 위젯의 체크박스도 이 저장소를 거쳐 같은 방식으로 저장·동기화한다.
 */
class TodoRepository(
    context: Context,
    private val api: SupabaseApi = SupabaseApi(),
) {

    private val appContext = context.applicationContext
    private val prefs = TodoPrefs(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val syncMutex = Mutex()

    private var sessionState: AuthSession? = prefs.loadSession()
    private var activeUserId: String? = sessionState?.userId
    private var docState: JsonValue.Obj
    /** 보관함(휴지통) — 문서 `todoTrash` 와 같은 값. 할 일 영역의 일부라 `todos` 와 함께 오간다. */
    private var trashState: List<TrashedTodo> = emptyList()
    private var seedFromDevice = false
    private var dirty = false
    private var changeCount = 0L
    private var pushJob: Job? = null

    /* v1.0.18: 실시간(WebSocket). 화면이 보이는 동안만 붙고, 이벤트가 오면 즉시 pull 한다. */
    private var realtime: TodoRealtime? = null
    private var foreground = false
    /* v1.0.19: 네트워크가 돌아오면 곧바로 다시 붙도록 ConnectivityManager 콜백을 단다. */
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val _realtimeState: MutableStateFlow<RealtimeState>
    val realtimeState: StateFlow<RealtimeState>

    /** 위젯에서 누른 완료를 클라우드까지 이어 갈 때 쓰는 한 줄 스레드. */
    private val widgetSync = Executors.newSingleThreadExecutor { r ->
        Thread(r, "todo-widget-sync").apply { isDaemon = true }
    }

    private val _todos: MutableStateFlow<List<Todo>>
    val todos: StateFlow<List<Todo>>

    private val _categories: MutableStateFlow<List<TodoCategory>>

    /** 지금 문서의 분류 목록(기본 업무·개인 + 사용자가 더한 분류). 화면·위젯이 함께 본다. */
    val categories: StateFlow<List<TodoCategory>>

    /** 보관함 화면이 쓰는 지운 할 일 목록 — 최근에 지운 것이 먼저. */
    private val _trash: MutableStateFlow<List<TrashedTodo>>
    val trash: StateFlow<List<TrashedTodo>>
            

    private val _sync: MutableStateFlow<SyncState>
    val sync: StateFlow<SyncState>

    init {
        prefs.setActiveUserId(activeUserId)
        val now = Todos.nowIso()
        val stored = prefs.loadDocFor(activeUserId)
        if (stored != null) {
            docState = stored
        } else if (activeUserId != null) {
            val seed = TodoSessionSeed.forLogin(null, prefs.loadDocFor(null), now)
            docState = seed.doc
            seedFromDevice = seed.mergeDevice
            prefs.saveDocFor(activeUserId, docState)
        } else {
            docState = prefs.loadDocFor(null) ?: TodoDocument.empty(now)
        }
        _todos = MutableStateFlow(Todos.sort(Todos.fromDocument(docState)))
        todos = _todos.asStateFlow()
        _categories = MutableStateFlow(effectiveCategories(docState))
        categories = _categories.asStateFlow()
        trashState = TodoTrash.fromDocument(docState)
        _trash = MutableStateFlow(trashState)
        trash = _trash.asStateFlow()
        _sync = MutableStateFlow(initialSyncState())
        sync = _sync.asStateFlow()
        _realtimeState = MutableStateFlow(RealtimeState.OFF)
        realtimeState = _realtimeState.asStateFlow()
    }

    private fun initialSyncState(): SyncState {
        val s = sessionState
        return if (s == null) {
            SyncState(loggedIn = false)
        } else {
            SyncState(
                loggedIn = true,
                email = s.email,
                status = SyncStatus.READY,
                lastSyncedAt = s.lastSyncedLocalAt,
            )
        }
    }

    // ------------------------------ 할 일 고치기 ------------------------------

    fun add(
        text: String,
        kind: String,
        pinned: Boolean = false,
        due: TodoDue? = null,
        startDate: LocalDate? = null,
    ): Todo? {
        val cleaned = Todos.cleanText(text)
        if (cleaned.isEmpty()) return null
        val now = Todos.nowIso()
        val todo = Todo(
            id = Todos.newId(),
            text = cleaned,
            kind = kind,
            pinned = pinned,
            done = false,
            createdAt = now,
            due = due,
            startDate = startDate,
        )
        synchronized(lock) {
            val current = Todos.fromDocument(docState)
            if (current.size >= Todos.MAX_COUNT) return null
            commitLocked(current + todo, now)
        }
        afterChange()
        return todo
    }

    fun update(
        id: String,
        text: String,
        kind: String,
        pinned: Boolean,
        due: TodoDue?,
        startDate: LocalDate? = null,
    ): Todo? {
        val cleaned = Todos.cleanText(text)
        if (cleaned.isEmpty()) return null
        val now = Todos.nowIso()
        var updated: Todo? = null
        synchronized(lock) {
            val current = Todos.fromDocument(docState)
            val index = current.indexOfFirst { it.id == id }
            if (index < 0) return null
            val todo = current[index].edited(text = cleaned, kind = kind, pinned = pinned, due = due, startDate = startDate)
            updated = todo
            commitLocked(current.toMutableList().apply { this[index] = todo }, now)
        }
        afterChange()
        return updated
    }

    /**
     * 완료를 켜고 끈다. 바뀐 할 일을 돌려준다(스낵바 `되돌리기` 용).
     *
     * v1.0.12 — 반복 할 일을 완료하면 **다음 회차를 새로 만든다**([TodoRepeatPlan.nextOccurrence]).
     * 완료를 되돌리면 방금 만든 다음 회차를 거둔다(중복 생기지 않게).
     */
    fun toggleDone(id: String): Todo? {
        val nowMillis = System.currentTimeMillis()
        val now = Todos.nowIso(nowMillis)
        var updated: Todo? = null
        synchronized(lock) {
            val current = Todos.fromDocument(docState)
            val index = current.indexOfFirst { it.id == id }
            if (index < 0) return null
            val done = !current[index].done
            val todo = current[index].withDone(done)
            updated = todo
            val next = current.toMutableList().apply { this[index] = todo }
            if (done) {
                val occurrence = TodoRepeatPlan.nextOccurrence(todo, nowMillis)
                if (occurrence != null && next.size < Todos.MAX_COUNT) next.add(occurrence)
            } else {
                val kept = TodoRepeatPlan.revokeGenerated(next, todo, nowMillis)
                next.clear()
                next.addAll(kept)
            }
            commitLocked(next, now)
        }
        if (updated?.done == true) TodoNotifications.cancel(appContext, id)
        afterChange()
        return updated
    }

    fun togglePin(id: String): Todo? {
        val now = Todos.nowIso()
        var updated: Todo? = null
        synchronized(lock) {
            val current = Todos.fromDocument(docState)
            val index = current.indexOfFirst { it.id == id }
            if (index < 0) return null
            val todo = current[index].copy(pinned = !current[index].pinned)
            updated = todo
            commitLocked(current.toMutableList().apply { this[index] = todo }, now)
        }
        afterChange()
        return updated
    }

    /**
     * 할 일을 지운다 — 바로 없애지 않고 **보관함(휴지통)** 으로 옮긴다(v1.0.11).
     *
     * 목록·검색·홈 화면 위젯은 `todos` 만 읽으므로 지운 할 일이 보이지 않고,
     * 보관함 화면에서 되살리거나(복구) 완전히 지울 수 있다.
     */
    fun delete(id: String): TrashedTodo? {
        val now = Todos.nowIso()
        var trashed: TrashedTodo? = null
        synchronized(lock) {
            val current = Todos.fromDocument(docState)
            val todo = current.firstOrNull { it.id == id } ?: return null
            val next = TodoTrash.add(trashState, todo, now)
            trashed = TodoTrash.find(next, id)
            commitTrashLocked(current.filterNot { it.id == id }, next, now)
        }
        TodoNotifications.cancel(appContext, id)
        afterChange()
        return trashed
    }

    /** 보관함에서 꺼내 목록으로 되돌린다. 되살린 할 일을 돌려준다(보관함에 없으면 null). */
    fun restoreFromTrash(id: String): Todo? {
        val now = Todos.nowIso()
        var restored: Todo? = null
        synchronized(lock) {
            val entry = TodoTrash.find(trashState, id) ?: return null
            val current = Todos.fromDocument(docState)
            if (current.size >= Todos.MAX_COUNT) return null
            restored = entry.todo
            commitTrashLocked(current + entry.todo, TodoTrash.remove(trashState, id), now)
        }
        afterChange()
        return restored
    }

    /** 보관함에서 한 건을 완전히 지운다(되돌릴 수 없다). */
    fun purgeFromTrash(id: String): Boolean {
        val now = Todos.nowIso()
        synchronized(lock) {
            if (TodoTrash.find(trashState, id) == null) return false
            commitTrashLocked(Todos.fromDocument(docState), TodoTrash.remove(trashState, id), now)
        }
        afterChange()
        return true
    }

    /** 보관함을 모두 비운다 — 비운 개수를 돌려준다. */
    fun emptyTrash(): Int {
        val now = Todos.nowIso()
        var count = 0
        synchronized(lock) {
            if (trashState.isEmpty()) return 0
            count = trashState.size
            commitTrashLocked(Todos.fromDocument(docState), emptyList(), now)
        }
        afterChange()
        return count
    }

    /** 보관함에 든 할 일 개수. */
    fun trashCount(): Int = trashState.size

    fun todoById(id: String): Todo? = synchronized(lock) {
        Todos.fromDocument(docState).firstOrNull { it.id == id }
    }

    // ------------------------------ 분류 고치기 ------------------------------

    /** 분류 더하기 — 이름이 비었거나 [Categories.MAX] 개면 null. */
    fun addCategory(name: String, emoji: String = "", color: CategoryColor? = null): TodoCategory? {
        var created: TodoCategory? = null
        synchronized(lock) {
            val outcome = CategoryEdits.add(docState, name, emoji, color) ?: return null
            created = outcome.categories.lastOrNull()
            commitCategoryLocked(outcome)
        }
        afterChange()
        return created
    }

    /** 이름·이모지·색 고치기 — id 가 그대로라 그 분류의 할 일이 남는다. */
    fun updateCategory(id: String, name: String, emoji: String, color: CategoryColor): Boolean {
        var ok = false
        synchronized(lock) {
            val outcome = CategoryEdits.update(docState, id, name, emoji, color) ?: return false
            commitCategoryLocked(outcome)
            ok = true
        }
        if (ok) afterChange()
        return ok
    }

    /**
     * 분류 지우기 — 그 분류의 할 일은 [moveToId](없으면 `개인`, 그것도 없으면 첫 분류)로 옮긴다.
     * 옮긴 개수와 지운 분류를 돌려준다(안내 문구용). 마지막 하나는 지울 수 없어 null.
     */
    fun deleteCategory(id: String, moveToId: String? = null): CategoryEdits.Outcome? {
        var outcome: CategoryEdits.Outcome? = null
        synchronized(lock) {
            outcome = CategoryEdits.delete(docState, id, moveToId) ?: return null
            commitCategoryLocked(outcome!!)
        }
        afterChange()
        return outcome
    }

    /** 탭 순서 바꾸기. */
    fun reorderCategories(orderedIds: List<String>): Boolean {
        var ok = false
        synchronized(lock) {
            val outcome = CategoryEdits.reorder(docState, orderedIds) ?: return false
            commitCategoryLocked(outcome)
            ok = true
        }
        if (ok) afterChange()
        return ok
    }

    private fun commitCategoryLocked(outcome: CategoryEdits.Outcome) {
        docState = outcome.doc
        prefs.saveDoc(docState)
        _todos.value = Todos.sort(Todos.fromDocument(docState))
        _categories.value = effectiveCategories(docState)
        dirty = true
        changeCount++
    }

    /** 문서의 분류 목록 + 문서 안 할 일이 실제로 쓰는 분류(모르는 kind 도 화면에 보이게). */
    private fun effectiveCategories(doc: JsonValue.Obj?): List<TodoCategory> =
        Categories.ensureKnown(Categories.fromDocument(doc), Todos.fromDocument(doc))

    private fun commitLocked(list: List<Todo>, stamp: String) {
        docState = TodoDocument.withTodos(docState, list, stamp)
        prefs.saveDoc(docState)
        _todos.value = Todos.sort(list)
        _categories.value = effectiveCategories(docState)
        dirty = true
        changeCount++
    }

    /** 목록과 보관함을 함께 바꾼다(지우기·복구·영구 삭제). */
    private fun commitTrashLocked(todos: List<Todo>, trash: List<TrashedTodo>, stamp: String) {
        trashState = trash
        docState = TodoTrash.put(TodoDocument.withTodos(docState, todos, stamp), trash)
        prefs.saveDoc(docState)
        _todos.value = Todos.sort(todos)
        _categories.value = effectiveCategories(docState)
        _trash.value = trash
        dirty = true
        changeCount++
    }

    private fun afterChange() {
        TodoWidgetProvider.updateAll(appContext)
        refreshReminders()
        scheduleSync()
    }

    /** 마감 알람을 지금 목록에 맞춘다(바뀐 것만 다시 건다 — 싸고 조용하다). */
    private fun refreshReminders() {
        runCatching { TodoReminders.reschedule(appContext, _todos.value) }
            .onFailure { /* 알림 예약 실패로 저장이 막히지는 않게 한다 */ }
    }

    // ------------------------------ 위젯에서 바로 완료 ------------------------------

    /**
     * 홈 화면 위젯의 체크박스가 부르는 길 — 앱 화면을 열지 않고 완료로 바꾼다.
     *
     * 1) 기기에 즉시 저장하고 위젯을 다시 그린다.
     * 2) 로그인해 있으면 클라우드까지 맞춘다(최대 [WIDGET_SYNC_WAIT_MS] 만 기다리고,
     *    늦어지면 저장은 이미 끝났으므로 다음 동기화에 맡긴다).
     *
     * 방송 리시버의 `goAsync()` 작업 스레드에서 부르는 **블로킹** 함수다(메인 스레드 금지).
     */
    fun completeFromWidget(id: String): Boolean {
        val nowMillis = System.currentTimeMillis()
        val now = Todos.nowIso(nowMillis)
        var changed = false
        var changedTodo: Todo? = null
        synchronized(lock) {
            val result = TodoQuickAction.complete(docState, id, now, nowMillis) ?: return false
            if (!result.changed) return false
            docState = result.doc
            prefs.saveDoc(docState)
            _todos.value = Todos.sort(Todos.fromDocument(docState))
            dirty = true
            changeCount++
            changed = true
            changedTodo = result.todo
        }
        TodoWidgetProvider.updateAll(appContext)
        TodoNotifications.cancel(appContext, id)
        refreshReminders()

        if (changed && sessionState != null && changedTodo != null) {
            val task = widgetSync.submit { runBlocking { runSync(waitForLock = true) } }
            runCatching { task.get(WIDGET_SYNC_WAIT_MS, TimeUnit.MILLISECONDS) }
        }
        return changed
    }

    // ------------------------------ v1.0.18: 실시간(WebSocket) ------------------------------

    /**
     * 화면이 보이기 시작하면 `true`, 가려지면 `false`.
     *
     * 실시간 연결은 **화면이 보이는 동안에만** 연다(배터리). 앱이 뒤로 가면 소켓을 닫고
     * 15초 폴링도 멈추며, 30분 WorkManager 만 남는다.
     */
    fun setForeground(active: Boolean) {
        foreground = active
        if (active) startRealtime() else stopRealtime()
    }

    /** 지금 실시간으로 붙어 있는가(화면은 폴링 주기를 이 값으로 고른다). */
    fun isRealtimeLive(): Boolean = _realtimeState.value == RealtimeState.LIVE

    private fun startRealtime() {
        if (!foreground) return
        if (sessionState == null) return
        if (realtime != null) return
        val client = TodoRealtime(
            baseUrl = SupabaseApi.DEFAULT_URL,
            apiKey = SupabaseApi.DEFAULT_KEY,
            table = SupabaseApi.DEFAULT_TABLE,
            tokenProvider = { sessionState?.accessToken?.takeIf { it.isNotEmpty() } },
            userIdProvider = { sessionState?.userId?.takeIf { it.isNotEmpty() } },
            listener = object : TodoRealtime.Listener {
                override fun onChanged() {
                    onRealtimeChanged()
                }

                override fun onState(state: RealtimeState) {
                    _realtimeState.value = state
                }
            },
        )
        realtime = client
        _realtimeState.value = RealtimeState.CONNECTING
        client.start()
        registerNetworkCallback()
    }

    private fun stopRealtime() {
        unregisterNetworkCallback()
        realtime?.shutdown()
        realtime = null
        _realtimeState.value = RealtimeState.OFF
    }

    /**
     * v1.0.19 — 네트워크가 돌아오면(`onAvailable`) 백오프를 기다리지 않고 즉시 다시 붙는다.
     * 비행기 모드·와이파이↔LTE 전환 뒤에도 실시간 연결이 스스로 살아나게 한다.
     * ACCESS_NETWORK_STATE 는 매니페스트에 선언된 일반 권한이다.
     */
    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                realtime?.reconnectNow()
                onRealtimeChanged()
            }
        }
        runCatching {
            cm.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        }
    }

    private fun unregisterNetworkCallback() {
        val callback = networkCallback ?: return
        networkCallback = null
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching { cm.unregisterNetworkCallback(callback) }
    }

    /**
     * 서버가 "이 계정 줄이 바뀌었다"고 알려 왔다 — 잠깐 모아(120ms) 한 번 pull 한다.
     *
     * 이 기기에서 고친 것이 아직 안 올라갔으면(dirty) pull 하지 않는다. 그대로 pull 하면
     * `TodoSync.decide` 가 이 기기 것을 올리려다 남의 최신 변경을 덮을 수 있다.
     * pull 이 끝나면 [applyDoc] 이 위젯·알림까지 함께 새로 그린다.
     */
    private fun onRealtimeChanged() {
        if (sessionState == null) return
        scope.launch {
            delay(REALTIME_PULL_DELAY_MS)
            val pending = synchronized(lock) { dirty }
            if (pending) return@launch
            runSync()
        }
    }

    // ------------------------------ v1.0.19: JSON 백업 · 복원 ------------------------------

    /** 설정 → 백업 내보내기에 쓸 JSON 글 — 할 일·분류·보관함. */
    fun exportBackup(now: String = Todos.nowIso()): String = synchronized(lock) {
        TodoBackup.export(Todos.fromDocument(docState), effectiveCategories(docState), trashState, now)
    }

    /**
     * 백업 JSON 을 이 기기에 합친다 — 없는 할 일·분류·보관함 항목만 더하고 기존 데이터는 그대로 둔다.
     * 형식이 잘못됐으면 null. 바뀐 것이 있으면 저장·동기화·위젯·알람까지 반영한다.
     */
    fun importBackup(text: String, now: String = Todos.nowIso()): TodoBackup.MergeResult? {
        val data = TodoBackup.parse(text) ?: return null
        var result: TodoBackup.MergeResult? = null
        synchronized(lock) {
            val merged = TodoBackup.merge(
                Todos.fromDocument(docState),
                effectiveCategories(docState),
                trashState,
                data,
            )
            result = merged
            if (!merged.changed) return result
            var doc = TodoDocument.withTodos(docState, merged.todos, now)
            doc = Categories.withCategories(doc, merged.categories, now)
            doc = TodoTrash.put(doc, merged.trash)
            docState = doc
            trashState = merged.trash
            prefs.saveDoc(docState)
            _todos.value = Todos.sort(Todos.fromDocument(docState))
            _categories.value = effectiveCategories(docState)
            _trash.value = trashState
            dirty = true
            changeCount++
        }
        if (result?.changed == true) afterChange()
        return result
    }

    // ------------------------------ 동기화 ------------------------------

    /** 로그인해 있으면 잠깐 뒤 올린다(연달아 고쳐도 한 번에). */
    private fun scheduleSync() {
        if (sessionState == null) return
        pushJob?.cancel()
        pushJob = scope.launch {
            delay(PUSH_DELAY_MS)
            runSync()
        }
    }

    /** 화면이 켜져 있는 동안 주기적으로 부르는 자동 동기화(15초). */
    fun autoSync() {
        if (sessionState == null) return
        scope.launch { runSync() }
    }

    /** 설정의 `지금 동기화` 버튼. */
    fun syncNow() {
        if (sessionState == null) {
            _sync.update { it.copy(message = "먼저 로그인해 주세요.") }
            return
        }
        scope.launch { runSync() }
    }

    /** 로그인해 있는지(백그라운드 작업·위젯 새로고침이 먼저 확인한다). */
    fun isLoggedIn(): Boolean = sessionState != null

    /**
     * 끝까지 기다리는 동기화 — 백그라운드 주기 작업(`TodoSyncWorker`)이 쓴다.
     * 예외를 밖으로 던지지 않고 결과만 돌려준다(작업이 재시도 여부를 정할 수 있게).
     */
    suspend fun syncNowAwaiting(): SyncOutcome {
        if (sessionState == null) return SyncOutcome.SKIPPED
        runSync(waitForLock = true)
        return when (_sync.value.status) {
            SyncStatus.SYNCED, SyncStatus.READY -> SyncOutcome.SYNCED
            SyncStatus.OFFLINE -> SyncOutcome.OFFLINE
            else -> SyncOutcome.FAILED
        }
    }

    /**
     * 정해진 시간만 기다리는 동기화 — 위젯 `↻` 새로고침이 쓴다(방송은 10초 안에 끝내야 한다).
     * 늦어지면 기다리기를 그만두고 [SyncOutcome.FAILED] 를 돌려준다. 이미 기기에 저장된
     * 할 일로 위젯을 그리므로 화면은 그대로다. 동기화 자체는 백그라운드에서 마저 끝난다.
     *
     * 리시버의 작업 스레드에서 부르는 **블로킹** 함수다(메인 스레드 금지).
     */
    fun syncNowBlocking(timeoutMs: Long): SyncOutcome {
        if (sessionState == null) return SyncOutcome.SKIPPED
        val task = widgetSync.submit(Callable { runBlocking { syncNowAwaiting() } })
        return try {
            task.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            task.cancel(true)
            SyncOutcome.FAILED
        }
    }

    /**
     * 네트워크·문서 조립은 언제나 IO 디스패처에서 한다.
     * 로그인 직후(`viewModelScope`, Main)에서 불러도 메인 스레드가 멈추지 않는다.
     *
     * 어떤 예외가 나도 밖으로 던지지 않고 동기화 상태에 문구로 남긴다(앱 강제 종료 방지).
     */
    private suspend fun runSync(waitForLock: Boolean = false) = withContext(Dispatchers.IO) {
        if (sessionState == null) return@withContext
        try {
            if (waitForLock) {
                syncMutex.withLock { syncOnce() }
            } else {
                if (!syncMutex.tryLock()) return@withContext
                try {
                    syncOnce()
                } finally {
                    syncMutex.unlock()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(unexpected(e, "동기화"))
        }
    }

    private suspend fun syncOnce() {
        val base = sessionState ?: return
        try {
            _sync.update { it.copy(status = SyncStatus.SYNCING, busy = true) }
            val fresh = try {
                api.ensureFresh(base)
            } catch (e: SupabaseApi.ApiException) {
                if (expired(e)) signOutInternal(EXPIRED_MESSAGE) else fail(e)
                return
            }
            sessionState = fresh
            prefs.saveSession(fresh)

            val remote = try {
                api.fetchState(fresh)
            } catch (e: SupabaseApi.ApiException) {
                if (expired(e)) signOutInternal(EXPIRED_MESSAGE) else fail(e)
                return
            }

            val now = Todos.nowIso()

            // 처음 로그인한 계정: 이 기기에서 적은 할 일을 원격에 "더하기만" 한다.
            if (seedFromDevice) {
                val remoteDoc = remote?.data
                val upload = if (remoteDoc == null) {
                    TodoSync.buildUpload(docState, null, now, now)
                } else {
                    val merged = TodoSync.mergeNewItems(
                        Todos.fromDocument(remoteDoc),
                        Todos.fromDocument(docState),
                    )
                    // 보관함도 합친다 — 원격에서 지운 할 일이 사라지지 않고, 원격 목록에 다시 들어간 항목은 뺀다.
                    val seedTrash = TodoTrash.withoutLive(
                        TodoTrash.merge(
                            TodoTrash.fromDocument(remoteDoc),
                            TodoTrash.fromDocument(docState),
                        ),
                        merged,
                    )
                    // 분류도 합친다 — 원격이 들고 있으면 그 순서·이름을 먼저, 이 기기에만 있는 분류를 뒤에.
                    val seedDoc = Categories.withCategories(
                        TodoDocument.withTodos(docState, merged, now),
                        if (Categories.hasStored(remoteDoc)) {
                            Categories.merge(
                                Categories.fromDocument(remoteDoc),
                                Categories.fromDocument(docState),
                            )
                        } else {
                            Categories.fromDocument(docState)
                        },
                        now,
                    )
                    TodoSync.buildUpload(seedDoc, remoteDoc, now, now, seedTrash)
                }
                val before = synchronized(lock) { changeCount }
                try {
                    api.upload(fresh, upload, now)
                } catch (e: SupabaseApi.ApiException) {
                    if (expired(e)) signOutInternal(EXPIRED_MESSAGE) else fail(e)
                    return
                }
                seedFromDevice = false
                clearDeviceSeed()
                applyDoc(upload, resetDirty = synchronized(lock) { changeCount == before })
                markSynced(
                    now,
                    now,
                    if (remoteDoc == null) "할 일을 클라우드에 처음 저장했어요" else "이 기기의 할 일을 계정에 합쳤어요",
                )
                return
            }

            val localDoc = synchronized(lock) { docState }
            val decision = TodoSync.decide(localDoc, remote?.data, dirty)

            when (decision.action) {
                TodoSync.Action.PULL -> {
                    val remoteDoc = remote?.data
                    if (remoteDoc == null) {
                        fail(SupabaseApi.ApiException("클라우드에 저장된 내용을 읽지 못했어요."))
                        return
                    }
                    // v1.0.11 — 원격이 보관함 키를 잃었으면(이 기능을 모르는 앱이 저장) 이 기기 것을 살린다.
                    applyDoc(remoteDoc, resetDirty = false, trash = TodoSync.trashAfterPull(localDoc, remoteDoc))
                    markSynced(remote.updatedAt, now, "다른 기기의 할 일을 가져왔어요")
                }

                TodoSync.Action.PUSH -> {
                    val stamp = TodoDocument.ownStamp(localDoc).ifEmpty { now }
                    val upload = TodoSync.buildUpload(localDoc, remote?.data, stamp, now)
                    val before = synchronized(lock) { changeCount }
                    try {
                        api.upload(fresh, upload, now)
                    } catch (e: SupabaseApi.ApiException) {
                        if (expired(e)) signOutInternal(EXPIRED_MESSAGE) else fail(e)
                        return
                    }
                    val unchanged = synchronized(lock) { changeCount == before }
                    applyDoc(upload, resetDirty = unchanged)
                    markSynced(
                        now,
                        now,
                        if (decision.reason == "remote-missing") "할 일을 클라우드에 처음 저장했어요" else "할 일을 클라우드에 올렸어요",
                    )
                }

                TodoSync.Action.NONE -> {
                    remote?.data?.let { applyDoc(it, resetDirty = false, trash = TodoSync.trashAfterPull(localDoc, it)) }
                    markSynced(remote?.updatedAt, now, "이미 최신 상태예요")
                }
            }
        } finally {
            _sync.update { it.copy(busy = false) }
        }
    }

    /**
     * 처음 로그인하며 계정에 합친 기기 할 일은 계정 문서로 옮겨졌으므로 기기 문서에서 비운다.
     * (남겨 두면 나중에 다시 로그인할 때 지운 할 일이 되살아난다.)
     */
    private fun clearDeviceSeed() {
        val device = prefs.loadDocFor(null) ?: return
        if (TodoDocument.hasNoTodos(device) && TodoTrash.fromDocument(device).isEmpty()) return
        prefs.saveDocFor(
            null,
            TodoTrash.put(TodoDocument.withTodos(device, emptyList(), Todos.nowIso()), emptyList()),
        )
    }

    private fun applyDoc(newDoc: JsonValue.Obj, resetDirty: Boolean, trash: List<TrashedTodo>? = null) {
        synchronized(lock) {
            val remoteTrash = TodoTrash.fromDocument(newDoc)
            val nextTrash = TodoTrash.withoutLive(trash ?: remoteTrash, Todos.fromDocument(newDoc))
            val trashChanged = nextTrash != remoteTrash
            var doc = newDoc
            if (trashChanged) doc = TodoTrash.put(doc, nextTrash)
            docState = doc
            trashState = nextTrash
            prefs.saveDoc(doc)
            _todos.value = Todos.sort(Todos.fromDocument(doc))
            _categories.value = effectiveCategories(doc)
            _trash.value = nextTrash
            dirty = if (trashChanged) true else if (resetDirty) false else dirty
        }
        TodoWidgetProvider.updateAll(appContext)
        refreshReminders()
    }

    private fun markSynced(remoteUpdatedAt: String?, localIso: String, message: String) {
        val s = sessionState ?: return
        val next = s.withSyncedAt(remoteUpdatedAt, localIso)
        sessionState = next
        prefs.saveSession(next)
        _sync.value = SyncState(
            loggedIn = true,
            email = next.email,
            status = SyncStatus.SYNCED,
            busy = false,
            message = message,
            lastSyncedAt = next.lastSyncedLocalAt,
            todosStamp = TodoDocument.ownStamp(docState),
        )
    }

    private fun expired(e: SupabaseApi.ApiException): Boolean = e.code == 401 || e.code == 403

    private fun fail(e: SupabaseApi.ApiException) {
        _sync.update {
            it.copy(
                status = if (e.offline) SyncStatus.OFFLINE else SyncStatus.ERROR,
                busy = false,
                message = e.message ?: "동기화에 실패했어요.",
            )
        }
    }

    private fun failWith(e: SupabaseApi.ApiException): String {
        fail(e)
        return e.message ?: "실패했어요."
    }

    /** 예상하지 못한 예외도 화면에 보여 줄 수 있는 [SupabaseApi.ApiException] 으로 바꾼다. */
    private fun unexpected(e: Exception, action: String): SupabaseApi.ApiException {
        val detail = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
        return SupabaseApi.ApiException("${action} 중 문제가 생겼어요($detail). 잠시 뒤 다시 시도해 주세요.")
    }

    // ------------------------------ 로그인 ------------------------------

    /** 성공하면 null, 실패하면 보여 줄 한국어 메시지. */
    suspend fun signIn(email: String, password: String): String? {
        _sync.update { it.copy(status = SyncStatus.SYNCING, busy = true, message = "") }
        return try {
            val session = api.signIn(email, password)
            adoptSession(session)
            _sync.value = SyncState(
                loggedIn = true,
                email = session.email,
                status = SyncStatus.READY,
                message = "로그인했어요.",
            )
            runSync()
            null
        } catch (e: SupabaseApi.ApiException) {
            failWith(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failWith(unexpected(e, "로그인"))
        }
    }

    /**
     * 새 계정 만들기.
     * 서버가 메일 확인을 요구하면 로그인은 보류하고 안내만 남긴다.
     */
    suspend fun signUp(email: String, password: String): String? {
        _sync.update { it.copy(status = SyncStatus.SYNCING, busy = true, message = "") }
        return try {
            when (val result = api.signUp(email, password)) {
                is SupabaseApi.SignUpResult.SignedIn -> {
                    adoptSession(result.session)
                    _sync.value = SyncState(
                        loggedIn = true,
                        email = result.session.email,
                        status = SyncStatus.READY,
                        message = "가입하고 로그인했어요.",
                    )
                    runSync()
                    null
                }

                is SupabaseApi.SignUpResult.NeedsConfirmation -> {
                    _sync.value = SyncState(
                        loggedIn = false,
                        status = SyncStatus.LOCAL,
                        message = "가입 확인 메일을 보냈어요. 메일의 링크를 누른 뒤 로그인해 주세요.",
                    )
                    null
                }
            }
        } catch (e: SupabaseApi.ApiException) {
            failWith(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failWith(unexpected(e, "가입"))
        }
    }

    fun signOut() = signOutInternal("로그아웃했어요. 계정의 할 일은 다시 로그인하면 그대로 보입니다.")

    private fun signOutInternal(message: String) {
        stopRealtime()
        foreground = false
        activeUserId?.let { prefs.saveDocFor(it, docState) }
        sessionState = null
        prefs.clearSession()
        activeUserId = null
        prefs.setActiveUserId(null)
        docState = prefs.loadDocFor(null) ?: TodoDocument.empty(Todos.nowIso())
        seedFromDevice = false
        synchronized(lock) {
            _todos.value = Todos.sort(Todos.fromDocument(docState))
            _categories.value = effectiveCategories(docState)
            trashState = TodoTrash.fromDocument(docState)
            _trash.value = trashState
            dirty = false
        }
        TodoWidgetProvider.updateAll(appContext)
        _sync.value = SyncState(loggedIn = false, status = SyncStatus.LOCAL, message = message)
        refreshReminders()
        // 로그아웃하면 백그라운드 주기 동기화도 예약을 지운다(로그인 전에는 서버에 물을 것이 없다).
        runCatching { TodoSyncScheduler.cancel(appContext) }
    }

    // ------------------------------ 화면에 필요한 값 ------------------------------

    fun refreshWidget() {
        TodoWidgetProvider.updateAll(appContext)
    }

    /** 화면에서 고른 필터와 새 할 일의 분류·고정(앱을 다시 열어도 유지). */
    var filter: TodoFilter
        get() = prefs.filter
        set(value) {
            prefs.filter = value
        }

    /** 목록 순서(`최근순`·`마감순`) — 기기에 기억한다. */
    var sort: TodoSort
        get() = prefs.sort
        set(value) {
            prefs.sort = value
        }

    var addKind: String
        get() = prefs.addKind
        set(value) {
            prefs.addKind = value
        }

    var addPinned: Boolean
        get() = prefs.addPinned
        set(value) {
            prefs.addPinned = value
        }

    /**
     * 홈 화면 위젯 스타일(배경 투명도·테마·글자색).
     * 바꾸면 기기에 저장하고 **위젯도 다시 그린다** — 설정 화면에서 고른 즉시 홈 화면에 반영된다.
     */
    var widgetStyle: WidgetStyle.Style
        get() = prefs.widgetStyle
        set(value) {
            prefs.widgetStyle = value
            TodoWidgetProvider.updateAll(appContext)
        }

    fun lastSyncedAt(): String? = sessionState?.lastSyncedLocalAt

    /** 로그아웃 뒤 이 기기에 남는 할 일 개수(안내용). */
    fun deviceTodoCount(): Int = Todos.fromDocument(prefs.loadDocFor(null)).size

    private fun adoptSession(session: AuthSession) {
        sessionState = session
        prefs.saveSession(session)
        activeUserId = session.userId
        prefs.setActiveUserId(session.userId)
        val now = Todos.nowIso()
        val seed = TodoSessionSeed.forLogin(
            prefs.loadDocFor(session.userId),
            prefs.loadDocFor(null),
            now,
        )
        docState = seed.doc
        seedFromDevice = seed.mergeDevice
        prefs.saveDocFor(session.userId, docState)
        synchronized(lock) {
            _todos.value = Todos.sort(Todos.fromDocument(docState))
            _categories.value = effectiveCategories(docState)
            trashState = TodoTrash.fromDocument(docState)
            _trash.value = trashState
            dirty = false
            changeCount++
        }
        TodoWidgetProvider.updateAll(appContext)
        refreshReminders()
        // 로그인했으니 앱이 닫혀 있어도 30분마다 서버와 맞추도록 예약한다.
        runCatching { TodoSyncScheduler.ensure(appContext) }
        // 화면이 보이는 중에 로그인했으면 바로 실시간 연결도 연다.
        startRealtime()
    }

    companion object {
        /** v1.0.18: 800 → 300ms — 고친 것이 거의 바로 올라가고, 연달아 고쳐도 한 번에 올라간다. */
        const val PUSH_DELAY_MS = 300L

        /** 실시간 이벤트가 몰려도 pull 은 이만큼 모아 한 번. */
        const val REALTIME_PULL_DELAY_MS = 120L

        /** 위젯 완료 뒤 클라우드까지 기다려 주는 시간(방송 리시버의 작업 한도 안). */
        const val WIDGET_SYNC_WAIT_MS = 8_000L

        private const val EXPIRED_MESSAGE = "로그인이 만료됐어요. 설정에서 다시 로그인해 주세요."
    }
}

enum class SyncStatus { LOCAL, READY, SYNCING, SYNCED, ERROR, OFFLINE }

data class SyncState(
    val loggedIn: Boolean = false,
    val email: String = "",
    val status: SyncStatus = SyncStatus.LOCAL,
    val busy: Boolean = false,
    val message: String = "",
    /** 기기 기준 마지막 성공 시각(ISO). */
    val lastSyncedAt: String? = null,
    /** 이 기기에 아직 안 올린 변경이 있는지. */
    val todosStamp: String = "",
) {
    val statusLabel: String
        get() = when (status) {
            SyncStatus.LOCAL -> "로컬 저장"
            SyncStatus.READY -> "동기화 준비됨"
            SyncStatus.SYNCING -> "동기화 중…"
            SyncStatus.SYNCED -> "동기화됨"
            SyncStatus.ERROR -> "동기화 오류"
            SyncStatus.OFFLINE -> "오프라인"
        }
}
