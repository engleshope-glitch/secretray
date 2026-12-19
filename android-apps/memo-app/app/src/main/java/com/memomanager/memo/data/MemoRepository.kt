package com.memomanager.memo.data

import android.content.Context
import com.memomanager.memo.core.Memo
import com.memomanager.memo.core.MemoBackup
import com.memomanager.memo.core.MemoColor
import com.memomanager.memo.core.MemoDocument
import com.memomanager.memo.core.MemoFilter
import com.memomanager.memo.core.MemoKindDef
import com.memomanager.memo.core.MemoKinds
import com.memomanager.memo.core.MemoSessionSeed
import com.memomanager.memo.core.MemoSync
import com.memomanager.memo.core.MemoTrash
import com.memomanager.memo.core.Memos
import com.memomanager.memo.core.TrashedMemo
import com.memomanager.memo.core.WidgetStyle
import com.memomanager.memo.core.json.JsonValue
import com.memomanager.memo.widget.MemoWidgetProvider
import com.memomanager.memo.widget.WidgetRefreshResult
import com.memomanager.memo.widget.WidgetSync
import com.memomanager.memo.widget.WidgetSyncScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 앱의 한 곳에서 메모 문서와 클라우드 동기화를 맡는다.
 *
 * - 메모를 고치면 즉시 기기에 저장하고 `meta.domains.memos` 만 새 시각으로 표시한다.
 * - 계정마다 문서를 따로 둔다(같은 기기에서 다른 계정으로 로그인해도 메모가 섞이지 않음).
 * - 로그인해 있으면 0.8초 뒤 자동으로 올린다.
 * - 올릴 때는 원격 문서를 먼저 받아 `memos` 만 갈아 끼운다 → 일정·할 일 등 다른 영역은 그대로.
 */
class MemoRepository(
    context: Context,
    private val api: SupabaseApi = SupabaseApi(),
) {

    private val appContext = context.applicationContext
    private val prefs = MemoPrefs(appContext)

    /** 위젯 `↻`·백그라운드 동기화의 결정 로직(주기 작업 등록/취소까지). */
    private val widgetSync = WidgetSync(
        schedulePeriodic = { WidgetSyncScheduler.schedule(appContext) },
        cancelPeriodic = { WidgetSyncScheduler.cancel(appContext) },
        syncNow = { syncForWidget() },
        refreshWidget = { MemoWidgetProvider.updateAll(appContext) },
    )

    /** 이 저장소가 만든 코루틴에서 샌 예외도 앱을 죽이지 않고 설정 화면 문구로 남긴다. */
    private val errorHandler = CoroutineExceptionHandler { _, e -> reportUnexpected("동기화", e) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + errorHandler)
    private val lock = Any()
    private val syncMutex = Mutex()

    private var sessionState: AuthSession? = prefs.loadSession()
    private var activeUserId: String? = sessionState?.userId
    private var docState: JsonValue.Obj

    /** 사용자가 만든 분류(삭제 표시 포함) — 문서 `memoKinds` 와 같은 값. */
    private var kindState: List<MemoKindDef> = emptyList()

    /** 보관함(휴지통) — 문서 `memoTrash` 와 같은 값. 메모 영역의 일부라 `memos` 와 함께 오간다. */
    private var trashState: List<TrashedMemo> = emptyList()
    private var seedFromDevice = false
    private var dirty = false
    private var changeCount = 0L

    /** v1.1.1 실시간(WebSocket) — 앱이 포그라운드이고 로그인해 있을 때만 돈다. */
    private var foreground = false
    private var realtimeJob: Job? = null
    private var realtimeConn: RealtimeConnection? = null
    private var realtimeSyncJob: Job? = null
    private var lastRealtimePullAt = 0L

    /** 마지막 동기화가 실제로 무엇인가를 받아 왔거나 올렸는가(위젯 `↻` 문구 판단). */
    @Volatile
    private var lastSyncChanged = false
    private var pushJob: Job? = null

    private val _memos: MutableStateFlow<List<Memo>>
    val memos: StateFlow<List<Memo>>

    /** 화면·위젯이 쓰는 분류 목록 — 기본 `업무`·`개인` + 사용자가 만든 분류. */
    private val _kinds: MutableStateFlow<List<MemoKindDef>>
    val kinds: StateFlow<List<MemoKindDef>>

    /** 보관함 화면이 쓰는 지운 메모 목록 — 최근에 지운 것이 먼저. */
    private val _trash: MutableStateFlow<List<TrashedMemo>>
    val trash: StateFlow<List<TrashedMemo>>

    private val _sync: MutableStateFlow<SyncState>
    val sync: StateFlow<SyncState>

    /** 실시간 연결 상태(설정 화면 표시용) — v1.1.1. */
    private val _realtime: MutableStateFlow<RealtimeState>
    val realtime: StateFlow<RealtimeState>

    init {
        prefs.setActiveUserId(activeUserId)
        val now = Memos.nowIso()
        val stored = prefs.loadDocFor(activeUserId)
        if (stored != null) {
            docState = stored
        } else if (activeUserId != null) {
            val seed = MemoSessionSeed.forLogin(null, prefs.loadDocFor(null), now)
            docState = seed.doc
            seedFromDevice = seed.mergeDevice
            prefs.saveDocFor(activeUserId, docState)
        } else {
            docState = prefs.loadDocFor(null) ?: MemoDocument.empty(now)
        }
        _memos = MutableStateFlow(Memos.sort(Memos.fromDocument(docState)))
        memos = _memos.asStateFlow()
        kindState = MemoKinds.parse(docState)
        _kinds = MutableStateFlow(MemoKinds.visible(kindState, _memos.value))
        kinds = _kinds.asStateFlow()
        trashState = MemoTrash.fromDocument(docState)
        _trash = MutableStateFlow(trashState)
        trash = _trash.asStateFlow()
        _sync = MutableStateFlow(initialSyncState())
        sync = _sync.asStateFlow()
        _realtime = MutableStateFlow(RealtimeState())
        realtime = _realtime.asStateFlow()

        // 이미 로그인된 상태로 앱이 열리면 주기 동기화를 (중복 없이) 다시 걸어 둔다.
        if (sessionState != null) widgetSync.onSignedIn()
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

    // ------------------------------ 메모 고치기 ------------------------------

    fun add(title: String, body: String, kindId: String): Memo? {
        val content = Memos.normalize(title, body) ?: return null
        val now = Memos.nowIso()
        val kind = resolvedKind(kindId)
        val memo = Memo(
            id = Memos.newId(),
            title = content.title,
            body = content.body,
            kind = kind,
            kindName = kindNameOf(kind),
            createdAt = now,
            updatedAt = now,
        )
        synchronized(lock) {
            val current = Memos.fromDocument(docState)
            if (current.size >= Memos.MAX_COUNT) return null
            commitLocked(current + memo, now)
        }
        afterChange()
        return memo
    }

    fun update(id: String, title: String, body: String, kindId: String, pinned: Boolean, color: MemoColor? = null): Memo? {
        val content = Memos.normalize(title, body) ?: return null
        val now = Memos.nowIso()
        val kind = resolvedKind(kindId)
        var updated: Memo? = null
        synchronized(lock) {
            val current = Memos.fromDocument(docState)
            val index = current.indexOfFirst { it.id == id }
            if (index < 0) return null
            val memo = current[index].edited(
                title = content.title,
                body = content.body,
                kind = kind,
                kindName = kindNameOf(kind),
                color = color ?: current[index].color,
                pinned = pinned,
                updatedAt = now,
            )
            updated = memo
            commitLocked(current.toMutableList().apply { this[index] = memo }, now)
        }
        afterChange()
        return updated
    }

    fun togglePin(id: String): Memo? {
        val now = Memos.nowIso()
        var updated: Memo? = null
        synchronized(lock) {
            val current = Memos.fromDocument(docState)
            val index = current.indexOfFirst { it.id == id }
            if (index < 0) return null
            val memo = current[index].copy(pinned = !current[index].pinned, updatedAt = now)
            updated = memo
            commitLocked(current.toMutableList().apply { this[index] = memo }, now)
        }
        afterChange()
        return updated
    }

    /**
     * 메모를 지운다 — 바로 없애지 않고 **보관함(휴지통)** 으로 옮긴다(v1.0.12).
     *
     * 목록·검색·홈 화면 위젯은 `memos` 만 읽으므로 지운 메모가 보이지 않고,
     * 보관함 화면에서 되살리거나(복구) 완전히 지울 수 있다.
     */
    fun delete(id: String): TrashedMemo? {
        val now = Memos.nowIso()
        var trashed: TrashedMemo? = null
        synchronized(lock) {
            val current = Memos.fromDocument(docState)
            val memo = current.firstOrNull { it.id == id } ?: return null
            val next = MemoTrash.add(trashState, memo, now)
            trashed = MemoTrash.find(next, id)
            commitTrashLocked(current.filterNot { it.id == id }, next, now)
        }
        afterChange()
        return trashed
    }

    /** 보관함에서 끼내 목록으로 되돌린다. 되살린 메모를 돌려준다(보관함에 없으면 null). */
    fun restoreFromTrash(id: String): Memo? {
        val now = Memos.nowIso()
        var restored: Memo? = null
        synchronized(lock) {
            val entry = MemoTrash.find(trashState, id) ?: return null
            val current = Memos.fromDocument(docState)
            if (current.size >= Memos.MAX_COUNT) return null
            restored = entry.memo
            commitTrashLocked(current + entry.memo, MemoTrash.remove(trashState, id), now)
        }
        afterChange()
        return restored
    }

    /** 보관함에서 한 건을 완전히 지운다(되돌릴 수 없다). */
    fun purgeFromTrash(id: String): Boolean {
        val now = Memos.nowIso()
        synchronized(lock) {
            if (MemoTrash.find(trashState, id) == null) return false
            commitTrashLocked(Memos.fromDocument(docState), MemoTrash.remove(trashState, id), now)
        }
        afterChange()
        return true
    }

    /** 보관함을 모두 비운다 — 비운 개수를 돌려준다. */
    fun emptyTrash(): Int {
        val now = Memos.nowIso()
        var count = 0
        synchronized(lock) {
            if (trashState.isEmpty()) return 0
            count = trashState.size
            commitTrashLocked(Memos.fromDocument(docState), emptyList(), now)
        }
        afterChange()
        return count
    }

    /** 보관함에 든 메모 개수. */
    fun trashCount(): Int = trashState.size

    fun memoById(id: String): Memo? = synchronized(lock) {
        Memos.fromDocument(docState).firstOrNull { it.id == id }
    }

    // ------------------------------ 백업 · 복원 (v1.1.0) ------------------------------

    /** 지금 메모·분류·보관함을 JSON 한 장으로(설정 → 백업 · 복원 → 내보내기). */
    fun backupJson(): String = synchronized(lock) {
        MemoBackup.export(Memos.fromDocument(docState), kindState, trashState)
    }

    /** 지금 메모를 사람이 읽는 Markdown 한 장으로(설정 → 텍스트로 내보내기). */
    fun backupMarkdown(): String = synchronized(lock) {
        val memos = Memos.fromDocument(docState)
        MemoBackup.markdown(memos, MemoKinds.visible(kindState, memos))
    }

    /**
     * 백업 파일을 읽어 **없는 것만** 더한다(기존 메모는 덮어쓰지 않는다).
     * 화면에는 돌려준 한국어 문구를 그대로 보여 준다.
     */
    fun importBackup(text: String): String {
        val data = MemoBackup.parse(text) ?: return BACKUP_UNREADABLE
        var message = ""
        synchronized(lock) {
            val result = MemoBackup.merge(Memos.fromDocument(docState), kindState, trashState, data)
            if (!result.changed) {
                return if (result.skippedMemos > 0) {
                    "백업의 메모 ${result.skippedMemos}개는 이미 이 기기에 있어요."
                } else {
                    "백업에 새로 더할 메모가 없어요."
                }
            }
            kindState = result.kinds
            commitTrashLocked(result.memos, result.trash, Memos.nowIso())
            message = backupMessage(result)
        }
        afterChange()
        return message
    }

    private fun backupMessage(result: MemoBackup.MergeResult): String {
        val parts = ArrayList<String>(3)
        if (result.addedMemos > 0) parts.add("메모 ${result.addedMemos}개")
        if (result.addedKinds > 0) parts.add("분류 ${result.addedKinds}개")
        if (result.addedTrash > 0) parts.add("보관함 ${result.addedTrash}개")
        val head = "백업에서 ${parts.joinToString(" · ")}를 더했어요."
        return if (result.skippedMemos > 0) {
            "$head (이미 있던 메모 ${result.skippedMemos}개는 그대로 뒀어요)"
        } else {
            head
        }
    }

    private fun commitLocked(list: List<Memo>, stamp: String) {
        docState = MemoDocument.withMemos(docState, list, stamp, kindState)
        prefs.saveDoc(docState)
        _memos.value = Memos.sort(list)
        _kinds.value = MemoKinds.visible(kindState, list)
        dirty = true
        changeCount++
    }

    /** 목록과 보관함을 함께 바꾼다(지우기·복구·영구 삭제). */
    private fun commitTrashLocked(memos: List<Memo>, trash: List<TrashedMemo>, stamp: String) {
        trashState = trash
        docState = MemoTrash.put(MemoDocument.withMemos(docState, memos, stamp, kindState), trash)
        prefs.saveDoc(docState)
        _memos.value = Memos.sort(memos)
        _kinds.value = MemoKinds.visible(kindState, memos)
        _trash.value = trash
        dirty = true
        changeCount++
    }

    /** 화면에 있는 분류만 고를 수 있다(지워진 분류를 들고 있던 선택은 `업무` 로). */
    private fun resolvedKind(kindId: String): String {
        val id = Memos.cleanKindId(kindId)
        val visible = _kinds.value
        if (visible.any { it.id == id }) return id
        if (MemoKinds.isBuiltIn(id)) return id
        return MemoKinds.WORK
    }

    /** 맞춤 분류만 메모에 이름 사본을 남긴다(기본 분류는 코드 기준). */
    private fun kindNameOf(kindId: String): String =
        if (MemoKinds.isBuiltIn(kindId)) "" else (_kinds.value.firstOrNull { it.id == kindId }?.name ?: "")

    // ------------------------------ 분류 관리 ------------------------------

    /** 분류 추가. 이름이 비었거나 같은 이름이 있으면 null. */
    fun addKind(name: String, emoji: String, color: MemoColor): MemoKindDef? {
        val now = Memos.nowIso()
        var added: MemoKindDef? = null
        synchronized(lock) {
            val next = MemoKinds.add(kindState, name, emoji, color, now) ?: return null
            added = next.lastOrNull()
            kindState = next
            commitLocked(Memos.fromDocument(docState), now)
        }
        afterChange()
        return added
    }

    /** 분류 이름·이모지·색 바꾸기. 기본 분류·빈 이름·중복 이름은 null. */
    fun renameKind(id: String, name: String, emoji: String, color: MemoColor): MemoKindDef? {
        val now = Memos.nowIso()
        var renamed: MemoKindDef? = null
        synchronized(lock) {
            val change = MemoKinds.rename(
                kindState,
                Memos.fromDocument(docState),
                id,
                name,
                emoji,
                color,
                now,
            ) ?: return null
            kindState = change.kinds
            renamed = change.kinds.firstOrNull { it.id == id }
            commitLocked(change.memos, now)
        }
        afterChange()
        return renamed
    }

    /**
     * 분류 지우기 — 그 분류의 메모는 `개인` 으로 옮겨 남긴다(메모 유실 없음).
     * 기본 분류는 지울 수 없다(false).
     */
    fun deleteKind(id: String): Boolean {
        val now = Memos.nowIso()
        synchronized(lock) {
            val change = MemoKinds.remove(
                kindState,
                Memos.fromDocument(docState),
                id,
                now,
            ) ?: return false
            kindState = change.kinds
            commitLocked(change.memos, now)
            if (filter.kindId == id) filter = MemoFilter.ALL
        }
        afterChange()
        return true
    }

    private fun afterChange() {
        MemoWidgetProvider.updateAll(appContext)
        scheduleSync()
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

    /** 화면이 켜져 있는 동안 주기적으로 부르는 자동 동기화. */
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

    // ------------------------------ 실시간(WebSocket) — v1.1.1 ------------------------------

    /**
     * 앱이 화면에 보이는 동안 Supabase Realtime 구독을 연다 — v1.1.1.
     *
     * 일정·할일 앱과 같은 `postgres_changes` 중계를 쓰므로, 다른 기기(웹 메모·두 번째 폰)가
     * 메모를 고치면 **곧바로** 서버에서 당겨 화면·위젯을 다시 그린다(15초 폴링·30분 위젯 작업은 백업).
     * 로그인 전이면 아무것도 하지 않고, 로그인하면 [adoptSession] 이 다시 부른다.
     */
    fun startRealtime() {
        foreground = true
        ensureRealtimeJob()
    }

    /** 화면에서 벗어나면 구독을 닫는다(배터리·통신 절약). */
    fun stopRealtime() {
        foreground = false
        cancelRealtimeJob()
        _realtime.value = RealtimeState()
    }

    private fun ensureRealtimeJob() {
        if (!foreground || sessionState == null) return
        if (realtimeJob?.isActive == true) return
        val client = RealtimeClient(
            table = api.tableName,
            url = { token -> api.realtimeSocketUrl(token) },
            connector = { socketUrl ->
                RealtimeConnector().connect(socketUrl).also { realtimeConn = it }
            },
            onMessage = { message ->
                if (message is RealtimeProtocol.Message.Change) onRealtimeChange(message)
            },
            onStatus = { state -> _realtime.value = state },
        )
        _realtime.value = RealtimeState(RealtimeStatus.CONNECTING)
        realtimeJob = scope.launch {
            try {
                client.run(
                    shouldStop = { !foreground || sessionState == null },
                    credentials = { freshSessionForRealtime() },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 예상 밖 종료 — 연결 상태(ERROR)는 이미 알려 두었다. 그동안은 15초 폴링이 맞춘다.
            } finally {
                if (!foreground || sessionState == null) _realtime.value = RealtimeState()
            }
        }
    }

    private fun cancelRealtimeJob() {
        realtimeSyncJob?.cancel()
        realtimeSyncJob = null
        realtimeJob?.cancel()
        realtimeJob = null
        runCatching { realtimeConn?.close() }
        realtimeConn = null
    }

    /**
     * 실시간용 세션 — 만료가 가까우면 미리 갱신해 붙인다.
     * 갱신마저 실패하면 있는 토큰으로 한 번 시도한다(실패하면 그냥 재연결 대기).
     */
    private suspend fun freshSessionForRealtime(): AuthSession? {
        val current = sessionState ?: return null
        return try {
            val fresh = api.ensureFresh(current)
            if (fresh !== current) {
                sessionState = fresh
                prefs.saveSession(fresh)
            }
            fresh
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            current
        }
    }

    /**
     * 서버가 "이 계정 행이 바뀌었다"고 알려 왔다 — 서버에서 문서를 당긴다.
     *
     * 내가 방금 올린 변경의 메아리(`updated_at` 이 마지막 동기화 값과 같음)는 건너뛰고,
     * 여러 건이 몰려 와도 한 번만 돈다(120ms 합치기).
     */
    private fun onRealtimeChange(change: RealtimeProtocol.Message.Change) {
        val me = activeUserId ?: return
        if (!RealtimeProtocol.shouldPull(change.userId, change.updatedAt, me, sessionState?.lastSyncedAt)) return
        realtimeSyncJob?.cancel()
        realtimeSyncJob = scope.launch {
            delay(REALTIME_COALESCE_MS)
            lastRealtimePullAt = System.currentTimeMillis()
            runSync()
        }
    }

    /** 마지막 실시간 당김이 있었는가 — 진단용. */
    fun lastRealtimePull(): Long = lastRealtimePullAt

    /**
     * 동기화 한 번.
     * @return 이번 동기화의 결과 — 위젯 `↻` 토스트 문구를 고르는 데 쓴다(자동 동기화 등은 무시).
     */
    private suspend fun runSync(): WidgetRefreshResult {
        val base = sessionState ?: return WidgetRefreshResult.NOT_LOGGED_IN
        if (!syncMutex.tryLock()) {
            // 이미 다른 동기화가 진행 중이다 — 끝날 때까지 잠깐 기다렸다가 그 결과로 알린다.
            withTimeoutOrNull(WAIT_FOR_RUNNING_SYNC_MS) { _sync.first { !it.busy } }
            return syncResultNow()
        }
        try {
            _sync.update { it.copy(status = SyncStatus.SYNCING, busy = true) }
            lastSyncChanged = false
            // 네트워크로 나가는 일은 모두 IO 스레드에서 한다.
            // (v1.0.0 은 화면 스레드에서 그대로 돌아 NetworkOnMainThreadException 으로 앱이 종료됐다.)
            withContext(Dispatchers.IO) { syncOnce(base) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SupabaseApi.ApiException) {
            if (expired(e)) signOutInternal(EXPIRED_MESSAGE) else fail(e)
        } catch (e: Exception) {
            fail(SupabaseApi.ApiException(SupabaseApi.unexpectedMessage("동기화", e)))
        } finally {
            _sync.update { it.copy(busy = false) }
            syncMutex.unlock()
        }
        return syncResultNow()
    }

    /** 방금(또는 진행 중이던) 동기화 상태를 위젯 결과로 옮긴다. */
    private fun syncResultNow(): WidgetRefreshResult = when (_sync.value.status) {
        SyncStatus.SYNCED ->
            if (lastSyncChanged) WidgetRefreshResult.SYNCED else WidgetRefreshResult.UP_TO_DATE
        SyncStatus.OFFLINE -> WidgetRefreshResult.OFFLINE
        SyncStatus.LOCAL -> WidgetRefreshResult.NOT_LOGGED_IN
        else -> WidgetRefreshResult.FAILED
    }

    /** 동기화 한 번의 본체. 실패는 예외로 던지고 [runSync] 가 사유를 화면 문구로 바꾼다. */
    private suspend fun syncOnce(base: AuthSession) {
        val fresh = api.ensureFresh(base)
        sessionState = fresh
        prefs.saveSession(fresh)

        val remote = api.fetchState(fresh)

        val now = Memos.nowIso()

        // 처음 로그인한 계정: 이 기기에서 적은 메모를 원격에 "더하기만" 한다.
        if (seedFromDevice) {
            val remoteDoc = remote?.data
            val upload = if (remoteDoc == null) {
                MemoSync.buildUpload(docState, null, now, now)
            } else {
                val merged = MemoSync.mergeNewItems(
                    Memos.fromDocument(remoteDoc),
                    Memos.fromDocument(docState),
                )
                // 보관함도 합친다 — 원격에서 지운 메모가 사라지지 않고, 원격 목록에 다시 들어간 메모는 뺀다.
                val seedTrash = MemoTrash.withoutLive(
                    MemoTrash.merge(
                        MemoTrash.fromDocument(remoteDoc),
                        MemoTrash.fromDocument(docState),
                    ),
                    merged,
                )
                MemoSync.buildUpload(
                    MemoDocument.withMemos(docState, merged, now),
                    remoteDoc,
                    now,
                    now,
                    seedTrash,
                )
            }
            val before = synchronized(lock) { changeCount }
            api.upload(fresh, upload, now)
            lastSyncChanged = true
            seedFromDevice = false
            clearDeviceSeed()
            applyDoc(upload, resetDirty = synchronized(lock) { changeCount == before })
            markSynced(
                now,
                now,
                if (remoteDoc == null) "메모를 클라우드에 처음 저장했어요" else "이 기기의 메모를 계정에 합쳤어요",
            )
            return
        }

        val localDoc = synchronized(lock) { docState }
        val decision = MemoSync.decide(localDoc, remote?.data, dirty)

        when (decision.action) {
            MemoSync.Action.PULL -> {
                val remoteDoc = remote?.data
                if (remoteDoc == null) {
                    fail(SupabaseApi.ApiException("클라우드에 저장된 내용을 읽지 못했어요."))
                    return
                }
                // v1.0.12 — 원격이 보관함 키를 잃었으면(이 기능을 모르는 앱이 저장) 이 기기 것을 살린다.
                applyDoc(remoteDoc, resetDirty = false, trash = MemoSync.trashAfterPull(localDoc, remoteDoc))
                lastSyncChanged = true
                markSynced(remote.updatedAt, now, "다른 기기의 메모를 가져왔어요")
            }

            MemoSync.Action.PUSH -> {
                val stamp = MemoDocument.ownStamp(localDoc).ifEmpty { now }
                val upload = MemoSync.buildUpload(localDoc, remote?.data, stamp, now)
                val before = synchronized(lock) { changeCount }
                api.upload(fresh, upload, now)
                val unchanged = synchronized(lock) { changeCount == before }
                applyDoc(upload, resetDirty = unchanged)
                lastSyncChanged = true
                markSynced(
                    now,
                    now,
                    if (decision.reason == "remote-missing") "메모를 클라우드에 처음 저장했어요" else "메모를 클라우드에 올렸어요",
                )
            }

            MemoSync.Action.NONE -> {
                remote?.data?.let { applyDoc(it, resetDirty = false, trash = MemoSync.trashAfterPull(localDoc, it)) }
                markSynced(remote?.updatedAt, now, "이미 최신 상태예요")
            }
        }
    }

    /**
     * 처음 로그인하며 계정에 합친 기기 메모는 계정 문서로 옮겨졌으므로 기기 문서에서 비운다.
     * (남겨 두면 나중에 다시 로그인할 때 지운 메모가 되살아난다.)
     */
    private fun clearDeviceSeed() {
        val device = prefs.loadDocFor(null) ?: return
        if (MemoDocument.hasNoMemos(device) && MemoKinds.parse(device).isEmpty() &&
            MemoTrash.fromDocument(device).isEmpty()
        ) {
            return
        }
        prefs.saveDocFor(
            null,
            MemoTrash.put(
                MemoDocument.withMemos(device, emptyList(), Memos.nowIso(), emptyList()),
                emptyList(),
            ),
        )
    }

    /**
     * 내려받은 문서를 이 기기의 문서로 삼는다.
     *
     * v1.0.7 — 분류 목록은 **양쪽을 합친다**(이 기기에만 있던 맞춤 분류가 사라지지 않게).
     * 합친 결과가 원격과 다르면 이 기기 문서에 적어 두고 `dirty` 로 표시해, 다음 동기화에 올린다.
     */
    private fun applyDoc(newDoc: JsonValue.Obj, resetDirty: Boolean, trash: List<TrashedMemo>? = null) {
        synchronized(lock) {
            val remoteKinds = MemoKinds.parse(newDoc)
            val mergedKinds = MemoKinds.merge(kindState, remoteKinds)
            val memos = Memos.fromDocument(newDoc)
            kindState = mergedKinds
            val kindsChanged = mergedKinds != remoteKinds
            // v1.0.12 — 보관함은 [trash] 가 있으면 그것을, 없으면 원격 문서의 것을 쓴다.
            // 목록에 다시 들어간 메모는 보관함에서 뺀다(같은 메모가 양쪽에 생기지 않게).
            val remoteTrash = MemoTrash.fromDocument(newDoc)
            val nextTrash = MemoTrash.withoutLive(trash ?: remoteTrash, memos)
            val trashChanged = nextTrash != remoteTrash
            var doc = if (kindsChanged) {
                MemoDocument.withMemos(
                    newDoc,
                    memos,
                    MemoDocument.ownStamp(newDoc).ifEmpty { Memos.nowIso() },
                    mergedKinds,
                )
            } else {
                newDoc
            }
            if (trashChanged) doc = MemoTrash.put(doc, nextTrash)
            docState = doc
            trashState = nextTrash
            prefs.saveDoc(doc)
            _memos.value = Memos.sort(memos)
            _kinds.value = MemoKinds.visible(mergedKinds, memos)
            _trash.value = nextTrash
            dirty = if (kindsChanged || trashChanged) true else if (resetDirty) false else dirty
        }
        MemoWidgetProvider.updateAll(appContext)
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
            memosStamp = MemoDocument.ownStamp(docState),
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

    /**
     * 화면 밖(자동 동기화·위젯 등)에서 생긴 예상 못 한 오류도 앱을 죽이지 않고
     * 설정 화면 문구로 남긴다.
     */
    fun reportUnexpected(action: String, e: Throwable) {
        if (e is CancellationException) return
        fail(SupabaseApi.ApiException(SupabaseApi.unexpectedMessage(action, e)))
    }

    // ------------------------------ 로그인 ------------------------------

    /** 성공하면 null, 실패하면 보여 줄 한국어 메시지. */
    suspend fun signIn(email: String, password: String): String? {
        _sync.update { it.copy(status = SyncStatus.SYNCING, busy = true, message = "") }
        return try {
            // Supabase 호출·기기 저장은 모두 IO 스레드에서(화면 스레드 네트워크 금지).
            withContext(Dispatchers.IO) {
                val session = api.signIn(email, password)
                adoptSession(session)
                _sync.value = SyncState(
                    loggedIn = true,
                    email = session.email,
                    status = SyncStatus.READY,
                    message = "로그인했어요.",
                )
            }
            runSync()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: SupabaseApi.ApiException) {
            failWith(e)
        } catch (e: Exception) {
            failWith(SupabaseApi.ApiException(SupabaseApi.unexpectedMessage("로그인", e)))
        }
    }

    /**
     * 새 계정 만들기.
     * 서버가 메일 확인을 요구하면 로그인은 보류하고 안내만 남긴다.
     */
    suspend fun signUp(email: String, password: String): String? {
        _sync.update { it.copy(status = SyncStatus.SYNCING, busy = true, message = "") }
        return try {
            val signedIn = withContext(Dispatchers.IO) {
                when (val result = api.signUp(email, password)) {
                    is SupabaseApi.SignUpResult.SignedIn -> {
                        adoptSession(result.session)
                        _sync.value = SyncState(
                            loggedIn = true,
                            email = result.session.email,
                            status = SyncStatus.READY,
                            message = "가입하고 로그인했어요.",
                        )
                        true
                    }

                    is SupabaseApi.SignUpResult.NeedsConfirmation -> {
                        _sync.value = SyncState(
                            loggedIn = false,
                            status = SyncStatus.LOCAL,
                            message = "가입 확인 메일을 보냈어요. 메일의 링크를 누른 뒤 로그인해 주세요.",
                        )
                        false
                    }
                }
            }
            if (signedIn) runSync()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: SupabaseApi.ApiException) {
            failWith(e)
        } catch (e: Exception) {
            failWith(SupabaseApi.ApiException(SupabaseApi.unexpectedMessage("가입", e)))
        }
    }

    fun signOut() = signOutInternal("로그아웃했어요. 계정의 메모는 다시 로그인하면 그대로 보입니다.")

    private fun signOutInternal(message: String) {
        activeUserId?.let { prefs.saveDocFor(it, docState) }
        sessionState = null
        prefs.clearSession()
        activeUserId = null
        prefs.setActiveUserId(null)
        docState = prefs.loadDocFor(null) ?: MemoDocument.empty(Memos.nowIso())
        seedFromDevice = false
        // 로그아웃하면 백그라운드 동기화도 멈춘다.
        widgetSync.onSignedOut()
        synchronized(lock) {
            _memos.value = Memos.sort(Memos.fromDocument(docState))
            kindState = MemoKinds.parse(docState)
            trashState = MemoTrash.fromDocument(docState)
            _kinds.value = MemoKinds.visible(kindState, _memos.value)
            _trash.value = trashState
            dirty = false
        }
        MemoWidgetProvider.updateAll(appContext)
        cancelRealtimeJob()
        _realtime.value = RealtimeState()
        _sync.value = SyncState(loggedIn = false, status = SyncStatus.LOCAL, message = message)
    }

    // ------------------------------ 화면에 필요한 값 ------------------------------

    fun refreshWidget() {
        MemoWidgetProvider.updateAll(appContext)
    }

    // ------------------------------ 위젯 · 백그라운드 ------------------------------

    val isLoggedIn: Boolean get() = sessionState != null

    /**
     * 위젯 `↻`·백그라운드 작업이 부르는 "서버에서 먼저 받아 온 뒤 위젯 다시 그리기".
     * 토스트는 띄우지 않는다 — 30분 백그라운드 동기화도 이 길로 지나간다.
     */
    suspend fun syncThenRefreshWidget(): WidgetRefreshResult = widgetSync.syncThenRefresh()

    /**
     * 사용자가 위젯 `↻` 를 **직접** 눌렀을 때 — 동기화·위젯 갱신 뒤 결과를 [showToast] 로 알린다.
     */
    suspend fun refreshWidgetFromButton(showToast: (String) -> Unit): WidgetRefreshResult =
        widgetSync.refreshFromWidget(showToast)

    private suspend fun syncForWidget(): WidgetRefreshResult {
        if (sessionState == null) return WidgetRefreshResult.NOT_LOGGED_IN
        return runSync()
    }

    /** 화면에서 고른 필터와 추가 분류(앱을 다시 열어도 유지). */
    var filter: MemoFilter
        get() = prefs.filter
        set(value) {
            prefs.filter = value
        }

    var addKind: String
        get() = prefs.addKind
        set(value) {
            prefs.addKind = value
        }

    /**
     * 홈 화면 위젯 스타일(투명도·테마·글자색). 바꾸면 저장한 뒤 **바로** 위젯을 다시 그린다.
     * 설정 화면에서 고른 모양이 홈 화면에 즉시 보이도록 하기 위해서다.
     */
    var widgetStyle: WidgetStyle
        get() = prefs.widgetStyle
        set(value) {
            prefs.widgetStyle = value
            MemoWidgetProvider.updateAll(appContext)
        }

    fun lastSyncedAt(): String? = sessionState?.lastSyncedLocalAt

    /** 로그아웃 뒤 이 기기에 남는 메모 개수(안내용). */
    fun deviceMemoCount(): Int = Memos.fromDocument(prefs.loadDocFor(null)).size

    /** 사용자가 만든 분류 개수(삭제 표시 제외). */
    fun kindCustomCount(): Int = MemoKinds.customCount(kindState)

    private fun adoptSession(session: AuthSession) {
        sessionState = session
        prefs.saveSession(session)
        activeUserId = session.userId
        prefs.setActiveUserId(session.userId)
        val now = Memos.nowIso()
        val seed = MemoSessionSeed.forLogin(
            prefs.loadDocFor(session.userId),
            prefs.loadDocFor(null),
            now,
        )
        docState = seed.doc
        seedFromDevice = seed.mergeDevice
        prefs.saveDocFor(session.userId, docState)
        synchronized(lock) {
            _memos.value = Memos.sort(Memos.fromDocument(docState))
            kindState = MemoKinds.parse(docState)
            trashState = MemoTrash.fromDocument(docState)
            _kinds.value = MemoKinds.visible(kindState, _memos.value)
            _trash.value = trashState
            dirty = false
            changeCount++
        }
        MemoWidgetProvider.updateAll(appContext)
        // 로그인했으니 백그라운드 위젯 동기화를 건다.
        widgetSync.onSignedIn()
        // 화면이 보이는 중이면 실시간 구독도 다시 연다(로그아웃 때 닫았던 것).
        ensureRealtimeJob()
    }

    companion object {
        /** 메모를 고친 뒤 올리기까지 기다리는 시간 — v1.1.1에서 800ms → 300ms. */
        const val PUSH_DELAY_MS = 300L

        /** 몰려온 실시간 알림을 한 번의 당김으로 합치는 시간. */
        const val REALTIME_COALESCE_MS = 120L

        /** 다른 동기화가 이미 돌고 있을 때 `↻` 가 그 결과를 기다리는 한도. */
        private const val WAIT_FOR_RUNNING_SYNC_MS = 3_000L
        private const val EXPIRED_MESSAGE = "로그인이 만료됐어요. 설정에서 다시 로그인해 주세요."
        private const val BACKUP_UNREADABLE =
            "백업 파일을 읽지 못했어요. 메모관리에서 내보낸 JSON 파일인지 확인해 주세요."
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
    val memosStamp: String = "",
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

/**
 * 실시간(WebSocket) 연결 상태 — v1.1.1.
 *
 * 15초 폴링은 그대로 도는 **백업**이고, 실시간이 붙어 있으면 다른 기기의 변경이 곧바로 당겨진다.
 */
enum class RealtimeStatus {
    /** 앱이 뒤에 있거나 로그인 전 — 연결하지 않는다. */
    OFF,

    /** 붙는 중. */
    CONNECTING,

    /** 구독됨(`phx_reply ok`) — 변경이 오면 바로 당긴다. */
    LIVE,

    /** 붙지 못했거나 끊겨 다시 붙는 중 — 그동안은 15초 폴링이 맡는다. */
    ERROR,
}

data class RealtimeState(
    val status: RealtimeStatus = RealtimeStatus.OFF,
    val message: String = "",
    /** 구독이 붙은 시각(epoch millis). */
    val liveSince: Long? = null,
) {
    val label: String
        get() = when (status) {
            RealtimeStatus.OFF -> "꺼짐"
            RealtimeStatus.CONNECTING -> "연결 중…"
            RealtimeStatus.LIVE -> "실시간 연결됨"
            RealtimeStatus.ERROR -> "폴링으로 동작 중"
        }
}
