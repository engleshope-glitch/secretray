package com.calendarmanager.calendar.data

import android.content.Context
import android.util.Log
import com.calendarmanager.calendar.alarm.AlarmScheduler
import com.calendarmanager.calendar.core.AlarmSetting
import com.calendarmanager.calendar.core.Backup
import com.calendarmanager.calendar.core.Categories
import com.calendarmanager.calendar.core.CategoryColor
import com.calendarmanager.calendar.core.CategoryEdits
import com.calendarmanager.calendar.core.Event
import com.calendarmanager.calendar.core.EventCategory
import com.calendarmanager.calendar.core.EventDocument
import com.calendarmanager.calendar.core.EventFilter
import com.calendarmanager.calendar.core.DisplayOptions
import com.calendarmanager.calendar.core.EventKind
import com.calendarmanager.calendar.core.EventSync
import com.calendarmanager.calendar.core.Events
import com.calendarmanager.calendar.core.Gcal
import com.calendarmanager.calendar.core.GcalClientId
import com.calendarmanager.calendar.core.LockscreenSettings
import com.calendarmanager.calendar.core.LockscreenTodo
import com.calendarmanager.calendar.core.LockscreenTodos
import com.calendarmanager.calendar.core.Reminders
import com.calendarmanager.calendar.core.RepeatEnd
import com.calendarmanager.calendar.core.SessionSeed
import com.calendarmanager.calendar.core.RepeatMode
import com.calendarmanager.calendar.core.StartScreen
import com.calendarmanager.calendar.core.RepeatSpec
import com.calendarmanager.calendar.core.Rrule
import com.calendarmanager.calendar.core.Series
import com.calendarmanager.calendar.core.WidgetStyle
import com.calendarmanager.calendar.core.json.JsonValue
import com.calendarmanager.calendar.lockscreen.LockscreenManager
import com.calendarmanager.calendar.widget.CalendarWidgetProvider
import com.calendarmanager.calendar.widget.MonthWidgetProvider
import com.calendarmanager.calendar.work.LockscreenWorker
import com.calendarmanager.calendar.work.WidgetSyncWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64
import kotlin.random.Random

/**
 * 앱의 한 곳에서 일정 문서·클라우드 동기화·구글 캘린더·위젯을 맡는다.
 *
 * - 일정을 고치면 즉시 기기에 저장하고 `meta.domains.events` 만 새 시각으로 표시한다.
 * - 계정마다 문서를 따로 둔다(같은 기기에서 다른 계정으로 로그인해도 섞이지 않음).
 * - 로그인해 있으면 0.8초 뒤 자동으로 올린다. 올릴 때는 원격 문서를 먼저 받아
 *   `events` 만 갈아 끼운다 → 할 일·메모·설정 등 다른 영역은 그대로.
 * - 구글 캘린더는 설정에서 연결한 경우에만, 문서 동기화와 별도로 맞춘다.
 * - 위젯 새로고침은 `goAsync()` 안에서 이 저장소의 [syncNowBlocking] 을 불러
 *   최신 일정을 받은 뒤 위젯을 다시 그린다.
 */
class CalendarRepository(
    context: Context,
    private val api: SupabaseApi = SupabaseApi(),
    private val gcalApi: GoogleCalendarApi = GoogleCalendarApi(),
    private val tokenApi: GcalTokenApi = GcalTokenApi(),
) {

    private val appContext = context.applicationContext
    private val prefs = CalendarPrefs(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val syncMutex = Mutex()
    private val gcalMutex = Mutex()

    private var sessionState: AuthSession? = prefs.loadSession()
    private var activeUserId: String? = sessionState?.userId
    private var docState: JsonValue.Obj
    private var seedFromDevice = false
    private var dirty = false
    private var changeCount = 0L
    private var pushJob: Job? = null
    private var gcalJob: Job? = null
    private var lastGcalAt = 0L

    /** v1.2.14 실시간(WebSocket) — 앱이 포그라운드이고 로그인해 있을 때만 돈다. */
    private var foreground = false
    private var realtimeJob: Job? = null
    private var realtimeConn: RealtimeConnection? = null
    private var realtimeSyncJob: Job? = null
    private var lastRealtimePullAt = 0L

    /** 웹(일정수첩)에서 연결한 구글 승인을 마지막으로 확인한 시각 — 자동 연결 확인 간격을 두는 데 쓴다. */
    private var lastServerCheckAt = 0L

    private val _events: MutableStateFlow<List<Event>>
    val events: StateFlow<List<Event>>

    /** 화면·위젯이 쓰는 분류 목록(기본 세 분류 + 사용자가 더한 분류). */
    private val _categories: MutableStateFlow<List<EventCategory>>
    val categories: StateFlow<List<EventCategory>>

    private val _sync: MutableStateFlow<SyncState>
    val sync: StateFlow<SyncState>

    private val _gcal: MutableStateFlow<GcalState>
    val gcal: StateFlow<GcalState>

    /** 실시간 연결 상태(설정 화면 표시용) — v1.2.14. */
    private val _realtime: MutableStateFlow<RealtimeState>
    val realtime: StateFlow<RealtimeState>

    /**
     * 잠금화면 배경 카드 4가 읽는 할 일 — 같은 문서의 `todos[]` 를 읽기만 한다(v1.2.20).
     * 이 앱은 `events`·`eventCategories` 만 저장하므로 할 일은 어떤 경로로도 고쳐 쓰지 않는다.
     */
    private val _todos: MutableStateFlow<List<LockscreenTodo>>
    val todos: StateFlow<List<LockscreenTodo>>

    init {
        prefs.setActiveUserId(activeUserId)
        val now = Events.nowIso()
        val stored = prefs.loadDocFor(activeUserId)
        docState = when {
            stored != null -> stored
            activeUserId != null -> {
                val seed = SessionSeed.forLogin(null, prefs.loadDocFor(null), now)
                seedFromDevice = seed.mergeDevice
                prefs.saveDocFor(activeUserId, seed.doc)
                seed.doc
            }

            else -> prefs.loadDocFor(null) ?: EventDocument.empty(now)
        }
        // 앱을 열 때 지나간 반복 회차를 채운다(저장된 회차는 그대로).
        val loaded = Events.fromDocument(docState)
        val topped = Series.topUp(loaded, now)
        if (topped.size != loaded.size) {
            docState = EventDocument.withEvents(docState, topped, now)
            prefs.saveDoc(docState)
            dirty = true
        }
        _events = MutableStateFlow(displayEvents(docState))
        events = _events.asStateFlow()
        _categories = MutableStateFlow(Categories.forDocument(docState))
        categories = _categories.asStateFlow()
        _sync = MutableStateFlow(initialSyncState())
        sync = _sync.asStateFlow()
        _gcal = MutableStateFlow(readGcalState(prefs.loadGcal()))
        gcal = _gcal.asStateFlow()
        _realtime = MutableStateFlow(RealtimeState())
        realtime = _realtime.asStateFlow()
        _todos = MutableStateFlow(LockscreenTodos.fromDocument(docState))
        todos = _todos.asStateFlow()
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

    private fun readGcalState(settings: GcalSettings): GcalState = GcalState(
        connected = settings.connected,
        mode = settings.mode,
        email = settings.email.ifEmpty { settings.serverEmail },
        // 저장값이 비어 있어도 내장 기본 클라이언트 ID 로 바로 연결할 수 있게, 화면에는 실제 쓸 값을 보여 준다 (v1.2.6).
        clientId = GcalClientId.effective(settings.clientId),
        serverToken = settings.serverToken,
        status = when {
            !settings.connected -> GcalStatus.OFF
            settings.lastError.isNotEmpty() -> GcalStatus.ERROR
            else -> GcalStatus.READY
        },
        message = settings.lastError,
        lastSyncAt = settings.lastSyncAt,
        pending = settings.dirty.size,
        pendingDeletes = settings.pendingDeletes.size,
        failed = settings.failed,
        readOnly = readOnlyCount(_events.value),
    )

    private fun readOnlyCount(list: List<Event>): Int =
        list.count { it.googleEventId.isNotEmpty() && it.gcalEventType.isNotEmpty() }

    /**
     * 화면·위젯·알람에 보여 줄 일정 목록 — 머리가 자기 날짜를 제외한 경우(`exdates`) 그 머리는 뺀다.
     * 문서(`docState`)에는 그대로 남아 있으므로 저장에는 [Events.fromDocument] 원본을 쓴다.
     */
    private fun displayEvents(doc: JsonValue.Obj): List<Event> =
        Events.sort(Events.display(Events.fromDocument(doc)))

    // ------------------------------ 일정 고치기 ------------------------------

    /** 새 일정. [repeat] 가 있으면 RRULE 을 새기고 회차를 펼친다. */
    fun add(fields: EventFields, repeat: RepeatSpec = RepeatSpec(), now: String = Events.nowIso()): Event? {
        val title = Events.clean(fields.title, Events.MAX_TITLE)
        if (title.isEmpty() || Events.clean(fields.date).isEmpty()) return null
        val date = fields.date.takeIf { com.calendarmanager.calendar.core.Dates.parseDateKey(it) != null } ?: return null
        val time = if (com.calendarmanager.calendar.core.Dates.isTime(fields.time)) fields.time else ""
        val endDate = normalizeEnd(date, fields.endDate, time)
        var master = Event(
            id = Events.newId(),
            date = date,
            time = time,
            endDate = endDate,
            title = title,
            kind = fields.kind,
            memo = Events.clean(fields.memo, Events.MAX_MEMO),
            important = fields.important,
            createdAt = now,
            rrule = if (repeat.isRepeat) Rrule.build(repeat, date, time) else "",
            reminder = Reminders.normalize(fields.reminder),
        )
        var next: List<Event>
        synchronized(lock) {
            val current = Events.fromDocument(docState)
            if (current.size >= Events.MAX_COUNT) return null
            next = current + master
            if (master.rrule.isNotEmpty()) {
                next = Series.generate(next, master, now)
                master = next.first { it.id == master.id }
            }
            commitLocked(next, now)
        }
        afterLocalChange()
        markGcalDirty(master.id)
        return master
    }

    /**
     * 일정을 고친다. 반복 머리면 RRULE 을 새로 새기고 회차를 다시 펼친다.
     * (화면은 회차를 눌러도 머리를 열어 준다 — 웹 v1.12 와 같다.)
     */
    fun update(id: String, fields: EventFields, repeat: RepeatSpec? = null, now: String = Events.nowIso()): Event? {
        val title = Events.clean(fields.title, Events.MAX_TITLE)
        if (title.isEmpty()) return null
        val date = fields.date.takeIf { com.calendarmanager.calendar.core.Dates.parseDateKey(it) != null } ?: return null
        val time = if (com.calendarmanager.calendar.core.Dates.isTime(fields.time)) fields.time else ""
        val endDate = normalizeEnd(date, fields.endDate, time)
        var updated: Event? = null
        synchronized(lock) {
            val current = Events.fromDocument(docState).toMutableList()
            val index = current.indexOfFirst { it.id == id }
            if (index < 0) return null
            var event = current[index].edited(
                title = title,
                date = date,
                time = time,
                endDate = endDate,
                kind = fields.kind,
                memo = Events.clean(fields.memo, Events.MAX_MEMO),
                important = fields.important,
                reminder = fields.reminder,
            )
            // 반복 설정은 '우리가 만든 시리즈'에서만 바꾼다(구글 시리즈·특수 RRULE 은 원문 보존).
            if (repeat != null && event.recurring.isEmpty() && !Rrule.isSpecial(event.rrule)) {
                val newRrule = if (repeat.isRepeat) Rrule.build(repeat, date, time) else ""
                if (newRrule != event.rrule) event = event.copy(googleRruleSig = "", rrule = newRrule)
            }
            // 반복 규칙·시작 날짜가 바뀌었으면 새 반복에 실제로 있는 제외 날짜만 남긴다(웹 v1.48 과 같다).
            event = Series.pruneExdates(event)
            current[index] = event
            var list = current.toList()
            if (event.rrule.isNotEmpty()) {
                list = Series.generate(list, event, now)
                updated = list.first { it.id == id }
            } else if (event.localSeries) {
                list = Series.removeOccurrences(list, event.id)
                updated = event
            } else {
                if (event.id == id && event.rrule.isEmpty()) {
                    list = Series.removeOccurrences(list, id)
                }
                updated = list.firstOrNull { it.id == id } ?: event
            }
            commitLocked(list, now)
        }
        afterLocalChange()
        markGcalDirty(updated?.id ?: id)
        return updated
    }

    /** 완료(지난 일정 체크). 체크·수정 뒤에도 `지난 일정` 펼침 상태는 화면이 기억한다. */
    fun toggleDone(id: String, now: String = Events.nowIso()): Event? {
        var updated: Event? = null
        synchronized(lock) {
            val current = Events.fromDocument(docState).toMutableList()
            val index = current.indexOfFirst { it.id == id }
            if (index < 0) return null
            updated = current[index].withDone(!current[index].done)
            current[index] = updated!!
            commitLocked(current, now)
        }
        afterLocalChange()
        markGcalDirty(id)
        return updated
    }

    /** 반복 시리즈는 회차 전체를 지운다(웹 v1.12 와 같다). */
    fun deleteEvent(id: String, now: String = Events.nowIso()): DeletedEvents? {
        var deleted: DeletedEvents? = null
        var gid = ""
        var masterId = id
        synchronized(lock) {
            val current = Events.fromDocument(docState)
            val target = current.firstOrNull { it.id == id } ?: return null
            val key = target.seriesKey
            val members = if (key.isNotEmpty()) Series.members(current, key).ifEmpty { listOf(target) } else listOf(target)
            val master = if (key.isNotEmpty()) Series.masterOf(current, key) ?: target else target
            masterId = master.id
            gid = if (master.rrule.isNotEmpty()) master.googleEventId else (key.ifEmpty { master.googleEventId })
            val removed = ArrayList<Pair<Int, Event>>()
            val keep = ArrayList<Event>()
            for (e in current) {
                if (members.any { it.id == e.id }) {
                    removed.add(current.indexOf(e) to e)
                } else {
                    keep.add(e)
                }
            }
            if (removed.isEmpty()) return null
            deleted = DeletedEvents(removed.sortedBy { it.first })
            commitLocked(keep, now)
        }
        // 지운 일정의 알람 설정도 함께 지운다(알람은 다시 계획되어 즉시 취소된다).
        deleted?.items?.forEach { prefs.removeAlarms(listOf(it.second.id)) }
        afterLocalChange()
        clearGcalDirty(masterId)
        if (gid.isNotEmpty() && prefs.loadGcal().connected) {
            val s = prefs.loadGcal()
            prefs.saveGcal(s.withPendingDelete(gid))
            updateGcalState()
        }
        return deleted
    }

    fun restoreEvents(deleted: DeletedEvents, now: String = Events.nowIso()) {
        synchronized(lock) {
            val snapshot = deleted.eventsSnapshot
            if (snapshot != null) {
                // `이 회차만 삭제` 로 머리가 옮겨졌거나 exdates 가 바뀐 경우 — 통째로 되돌린다.
                commitLocked(snapshot, now)
            } else {
                val current = Events.fromDocument(docState).toMutableList()
                for ((index, event) in deleted.items.sortedBy { it.first }) {
                    if (current.any { it.id == event.id }) continue
                    current.add(index.coerceIn(0, current.size), event)
                }
                commitLocked(current, now)
            }
        }
        afterLocalChange()
        if (deleted.gcalMasterId.isNotEmpty()) markGcalDirty(deleted.gcalMasterId)
        deleted.items.forEach { markGcalDirty(it.second.id) }
    }

    /**
     * `이 회차만 삭제` — 웹 일정수첩 v1.48 과 같은 규칙.
     *
     * - 회차(`localSeries`) 날짜: 머리 `exdates` 에 그 날짜를 적고 그 회차만 뺀다.
     * - 머리(`rrule`) 날짜: 머리를 다음 회차로 옮긴다(COUNT 면 남은 횟수로 줄이고, 남는 회차가 하나면 단일 일정).
     *   남는 회차가 없으면 시리즈 전체 삭제와 같다.
     * 로컬 머리가 없는 구글 시리즈 회차는 null(시트는 이 회차만 삭제를 보여 주지 않는다).
     */
    fun deleteOccurrence(id: String, now: String = Events.nowIso()): DeletedEvents? {
        var snapshot: List<Event>? = null
        var removedItems: List<Pair<Int, Event>> = emptyList()
        var masterId = ""
        var wholeSeries = false
        synchronized(lock) {
            val current = Events.fromDocument(docState)
            val target = current.firstOrNull { it.id == id } ?: return null
            val master = Series.localMasterOf(current, id) ?: return null
            masterId = master.id
            val outcome = Series.excludeDate(current, master.id, target.date, now) ?: return null
            if (outcome is Series.Exclusion.HeadEmpty) {
                wholeSeries = true
            } else {
                snapshot = current
                if (outcome is Series.Exclusion.Occurrence) removedItems = listOf(outcome.removedIndex to outcome.removed)
                commitLocked(outcome.list, now)
            }
        }
        if (wholeSeries) return deleteEvent(masterId, now)
        val deleted = DeletedEvents(
            items = removedItems,
            occurrenceOnly = true,
            eventsSnapshot = snapshot,
            gcalMasterId = masterId,
        )
        removedItems.forEach { prefs.removeAlarms(listOf(it.second.id)) }
        if (masterId.isNotEmpty()) markGcalDirty(masterId)
        afterLocalChange()
        return deleted
    }

    /**
     * `이 회차만 수정` — 웹 일정수첩 v1.48 과 같은 규칙.
     * 원래 회차 날짜를 시리즈에서 빼고(회차면 `exdates`, 머리 날짜면 머리를 다음 회차로 이동),
     * 고친 내용을 **단일 일정**(새 id, `localSeries:false`, `recurring:""`, `rrule:""`)으로 분리해 저장한다.
     * 반환값은 새로 만든(또는 단일이 된 머리) 일정.
     */
    fun updateOccurrence(id: String, fields: EventFields, now: String = Events.nowIso()): Event? {
        val title = Events.clean(fields.title, Events.MAX_TITLE)
        if (title.isEmpty()) return null
        val date = fields.date.takeIf { com.calendarmanager.calendar.core.Dates.parseDateKey(it) != null } ?: return null
        val time = if (com.calendarmanager.calendar.core.Dates.isTime(fields.time)) fields.time else ""
        val endDate = normalizeEnd(date, fields.endDate, time)
        var created: Event? = null
        var masterId = ""
        synchronized(lock) {
            val current = Events.fromDocument(docState)
            val outcome = Series.editSingle(current, id, now) { src ->
                src.edited(
                    title = title,
                    date = date,
                    time = time,
                    endDate = endDate,
                    kind = fields.kind,
                    memo = Events.clean(fields.memo, Events.MAX_MEMO),
                    important = fields.important,
                    reminder = fields.reminder,
                )
            } ?: return null
            commitLocked(outcome.list, now)
            created = outcome.created
            masterId = outcome.masterId
        }
        afterLocalChange()
        created?.let { markGcalDirty(it.id) }
        if (masterId.isNotEmpty()) markGcalDirty(masterId)
        return created
    }

    /** 일괄 분류 변경 — 고른 일정이 속한 시리즈의 모든 회차를 함께 바꾼다. */
    fun bulkKind(ids: Collection<String>, kind: EventKind, now: String = Events.nowIso()): Series.BulkKindPlan? {
        var plan: Series.BulkKindPlan? = null
        synchronized(lock) {
            val current = Events.fromDocument(docState)
            if (current.isEmpty()) return null
            val computed = Series.bulkKindPlan(current, ids, kind)
            plan = computed
            if (computed.changedIds.isEmpty()) return null
            val changed = computed.changedIds.toHashSet()
            val next = current.map { if (changed.contains(it.id)) it.copy(kind = kind) else it }
            commitLocked(next, now)
        }
        afterLocalChange()
        plan?.changedIds?.forEach { markGcalDirty(it) }
        return plan
    }

    fun eventById(id: String): Event? = synchronized(lock) { Events.fromDocument(docState).firstOrNull { it.id == id } }

    // ------------------------------ JSON 백업 (v1.2.13) ------------------------------

    /** 지금 일정·분류를 백업 JSON 글로 만든다. */
    fun exportBackup(now: String = Events.nowIso()): String =
        synchronized(lock) {
            Backup.export(Events.fromDocument(docState), Categories.live(Categories.stored(docState)), now)
        }

    /**
     * 백업 JSON 을 이 기기에 합친다 — 없는 일정·분류만 더하고 기존 데이터는 그대로 둔다.
     * 형식이 잘못됐으면 null. 바뀐 것이 있으면 저장·동기화·위젯·알람까지 반영한다.
     */
    fun importBackup(text: String, now: String = Events.nowIso()): Backup.MergeResult? {
        val data = Backup.parse(text) ?: return null
        var result: Backup.MergeResult? = null
        synchronized(lock) {
            val currentEvents = Events.fromDocument(docState)
            val currentCats = Categories.stored(docState)
            val merged = Backup.merge(currentEvents, currentCats, data)
            result = merged
            if (!merged.changed) return result
            var doc = EventDocument.withEvents(docState, merged.events, now)
            doc = Categories.withCategories(doc, merged.categories, now)
            docState = doc
            prefs.saveDoc(docState)
            _events.value = displayEvents(docState)
            _categories.value = Categories.forDocument(docState)
            dirty = true
            changeCount++
        }
        if (result?.changed == true) afterLocalChange()
        return result
    }

    // ------------------------------ 분류(카테고리) ------------------------------

    /**
     * 분류 더하기 — 이름이 비었거나, 같은 이름이 있거나, [Categories.MAX_CUSTOM] 개를 넘으면 null.
     * 더한 분류는 `cat_...` id 로 문서 `eventCategories` 에 저장되고 클라우드에도 함께 올라간다.
     */
    fun addCategory(
        name: String,
        emoji: String = "",
        color: CategoryColor? = null,
        now: String = Events.nowIso(),
    ): EventCategory? {
        var created: EventCategory? = null
        synchronized(lock) {
            val before = Categories.live(Categories.stored(docState)).mapTo(HashSet()) { it.id }
            val outcome = CategoryEdits.add(docState, name, emoji, color, now) ?: return null
            created = outcome.live.firstOrNull { !before.contains(it.id) }
            applyCategoryEditLocked(outcome)
        }
        afterCategoryChange()
        return created
    }

    /** 분류 이름·이모지·색 고치기 — id 가 그대로라 그 분류의 일정이 그대로 남는다. */
    fun updateCategory(
        id: String,
        name: String,
        emoji: String,
        color: CategoryColor,
        now: String = Events.nowIso(),
    ): Boolean {
        var ok = false
        synchronized(lock) {
            val outcome = CategoryEdits.update(docState, id, name, emoji, color, now) ?: return false
            applyCategoryEditLocked(outcome)
            ok = true
        }
        if (ok) afterCategoryChange()
        return ok
    }

    /**
     * 분류 지우기 — 그 분류의 일정은 **지우지 않고 `개인` 으로 옮긴다**.
     * 지운 분류는 tombstone 으로 남겨 다른 기기에서 되살아나지 않게 한다.
     * 기본 세 분류는 지울 수 없다(null).
     */
    fun deleteCategory(id: String, now: String = Events.nowIso()): CategoryDeletion? {
        var result: CategoryDeletion? = null
        var movedIds: List<String> = emptyList()
        synchronized(lock) {
            val outcome = CategoryEdits.delete(docState, id, now) ?: return null
            applyCategoryEditLocked(outcome)
            result = CategoryDeletion(name = outcome.removed?.name.orEmpty(), moved = outcome.moved)
            movedIds = outcome.movedIds
        }
        afterCategoryChange()
        movedIds.forEach { markGcalDirty(it) }
        return result
    }

    /**
     * 분류 탭 순서 바꾸기 — [orderedIds] 순서대로 (기본 세 분류는 앞에 고정).
     * 순서가 그대로면 false(저장·동기화를 하지 않는다). 위젯·알람·클라우드 동기화는 다른 분류 편집과 같다.
     */
    fun reorderCategories(orderedIds: List<String>, now: String = Events.nowIso()): Boolean {
        var ok = false
        synchronized(lock) {
            val outcome = CategoryEdits.reorder(docState, orderedIds, now) ?: return false
            applyCategoryEditLocked(outcome)
            ok = true
        }
        if (ok) afterCategoryChange()
        return ok
    }

    private fun applyCategoryEditLocked(outcome: CategoryEdits.Outcome) {
        docState = outcome.doc
        prefs.saveDoc(docState)
        _events.value = displayEvents(docState)
        _categories.value = Categories.forDocument(docState)
        dirty = true
        changeCount++
    }

    private fun afterCategoryChange() {
        refreshWidgets()
        refreshAlarms()
        scheduleSync()
    }

    /** 회차를 눌러도 시리즈 머리를 연다(웹 v1.12). [single] 이면 그 회차 자신을 연다. */
    fun editTarget(id: String, single: Boolean = false): Event? = synchronized(lock) {
        val list = Events.fromDocument(docState)
        val clicked = list.firstOrNull { it.id == id } ?: return null
        if (single) return clicked
        val key = clicked.seriesKey
        if (key.isEmpty()) return clicked
        Series.masterOf(list, key)
            ?: if (clicked.recurring.isNotEmpty()) clicked else null
            ?: clicked
    }

    /** 이 일정이 속한 로컬 반복 시리즈의 머리(없으면 null). */
    fun seriesMasterOf(id: String): Event? = synchronized(lock) {
        Series.localMasterOf(Events.fromDocument(docState), id)
    }

    /** `이 회차만` 삭제·수정을 할 수 있는 일정인가(머리 또는 로컬 회차). */
    fun canSingleScope(id: String): Boolean = synchronized(lock) {
        Series.canSingle(Events.fromDocument(docState), id)
    }

    private fun normalizeEnd(date: String, endDate: String, time: String): String {
        if (time.isEmpty() || endDate.isEmpty()) {
            return if (endDate.isNotEmpty() && endDate > date) endDate else ""
        }
        return if (endDate > date) endDate else ""
    }

    private fun commitLocked(list: List<Event>, stamp: String) {
        docState = EventDocument.withEvents(docState, list, stamp)
        prefs.saveDoc(docState)
        _events.value = Events.sort(Events.display(list))
        _categories.value = Categories.forDocument(docState)
        _todos.value = LockscreenTodos.fromDocument(docState)
        dirty = true
        changeCount++
    }

    private fun afterLocalChange() {
        refreshWidgets()
        refreshAlarms()
        // v1.2.20 — 자동 업데이트가 켜져 있으면 잠금화면 배경도 다시 그린다(함수 안에서 설정을 확인).
        LockscreenManager.refreshAsync(appContext)
        scheduleSync()
    }

    fun refreshWidgets() {
        CalendarWidgetProvider.updateAll(appContext)
        MonthWidgetProvider.updateAll(appContext)
    }

    /** 일정·알람 설정이 바뀌면 예정된 알람을 전부 다시 건다(지운 일정의 알람이 남지 않게). */
    fun refreshAlarms() {
        runCatching { AlarmScheduler.reschedule(appContext) }
    }

    /** 일정 한 건의 알람 설정(시트를 열 때). 반복이면 시리즈에 걸린 설정을 따라간다. */
    fun alarmFor(id: String): AlarmSetting {
        val direct = prefs.alarmFor(id)
        if (direct.enabled) return direct
        val key = eventById(id)?.seriesKey.orEmpty()
        if (key.isNotEmpty() && key != id) return prefs.alarmFor(key)
        return direct
    }

    /**
     * 시트에 보여 줄 알림 분 — 문서의 `reminder` 가 먼저,
     * 옛 일정이면 기기에 둔 알람 설정(v1.2.0 이하)을 분으로 환산한다.
     */
    fun reminderFor(id: String): Int {
        val event = eventById(id) ?: return Reminders.NONE
        if (event.reminder >= 0) return event.reminder
        return Reminders.minutesOf(alarmFor(id), event.date, event.time)
    }

    /**
     * 일정의 알람 설정을 바꾸고 바로 다시 건다.
     * 반복 일정은 **시리즈 키**(우리가 만든 시리즈는 머리 id, 구글 시리즈는 부모 id)에 보관해
     * 회차마다 같은 알람이 울리게 한다.
     */
    fun setAlarm(id: String, setting: AlarmSetting) {
        val key = eventById(id)?.seriesKey?.takeIf { it.isNotEmpty() } ?: id
        prefs.setAlarm(key, setting)
        if (key != id) prefs.removeAlarms(listOf(id))
        refreshAlarms()
    }

    /** 위젯 스타일(배경 투명도·테마·글자색) — 두 위젯에 바로 적용한다. */
    var widgetStyle: WidgetStyle
        get() = prefs.widgetStyle
        set(value) {
            prefs.widgetStyle = value
            refreshWidgets()
        }

    // ------------------------------ 잠금화면 배경 (v1.2.20) ------------------------------

    /**
     * 잠금화면 배경 설정 — 저장하고, 자동 업데이트를 켜면 매일 0시 1분 작업을 예약·해제하며,
     * 켠 상태에서 설정을 바꾸면 잠금화면 배경을 한 번 다시 그린다(디바운스).
     */
    var lockscreenSettings: LockscreenSettings
        get() = prefs.lockscreenSettings
        set(value) {
            val prev = prefs.lockscreenSettings
            val next = value.normalized()
            prefs.lockscreenSettings = next
            if (next.autoUpdate) {
                // 작업 예약은 처음 켜질 때 한 번만 — 슬라이더를 움직일 때마다 다시 걸지 않는다.
                if (!prev.autoUpdate) runCatching { LockscreenWorker.schedule(appContext) }
                if (prev != next) LockscreenManager.refreshAsync(appContext)
            } else if (prev.autoUpdate) {
                runCatching { LockscreenWorker.cancel(appContext) }
            }
        }

    /** `지금 적용하기` — 지금 문서·설정으로 잠금화면 배경을 바로 그려 적용하고 결과 문구를 돌려준다. */
    suspend fun applyLockscreenNow(): String = withContext(Dispatchers.IO) {
        val input = LockscreenManager.snapshot(appContext)
        LockscreenManager.message(LockscreenManager.applyNow(appContext, input))
    }

    // ------------------------------ 동기화 ------------------------------

    private fun scheduleSync() {
        if (sessionState == null) return
        pushJob?.cancel()
        pushJob = scope.launch {
            delay(PUSH_DELAY_MS)
            runSync()
        }
    }

    /** 화면이 켜져 있는 동안 부르는 자동 동기화(15초 간격으로 불러도 실제 요청은 한 번에). */
    fun autoSync() {
        if (sessionState == null) return
        scope.launch { runSync() }
    }

    fun syncNow() {
        if (sessionState == null) {
            _sync.update { it.copy(message = "먼저 로그인해 주세요.") }
            return
        }
        scope.launch {
            runSync()
            maybeGcalSync(force = true)
        }
    }

    /** WorkManager 가 부르는 백그라운드 동기화(코루틴). */
    suspend fun backgroundSync(): Boolean = withContext(Dispatchers.IO) {
        if (sessionState == null) return@withContext false
        try {
            runSync(waitForLock = true)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(unexpected(e, "동기화"))
            false
        }
    }

    /**
     * 문서 동기화(그리고 원하면 구글 동기화)를 끝까지 기다리는 코루틴.
     * 위젯 새로고침·수동 동기화가 "먼저 받아온 뒤" 그리도록 하는 데 쓴다.
     */
    suspend fun syncNowSuspend(includeGcal: Boolean = true): Boolean {
        if (sessionState == null) return false
        return try {
            runSync(waitForLock = true)
            if (includeGcal && prefs.loadGcal().connected) {
                gcalMutex.withLock { gcalSyncOnce() }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(unexpected(e, "동기화"))
            false
        }
    }

    /** 위젯 새로고침·백그라운드 작업이 쓰는 블로킹 동기화(작업 스레드에서만). */
    fun syncNowBlocking(includeGcal: Boolean = true): Boolean {
        if (sessionState == null) return false
        return kotlinx.coroutines.runBlocking { syncNowSuspend(includeGcal) }
    }

    // ------------------------------ 실시간(WebSocket) — v1.2.14 ------------------------------

    /**
     * 앱이 화면에 보이는 동안 Supabase Realtime 구독을 연다 — v1.2.14.
     *
     * 일정수첩(웹)과 같은 `postgres_changes` 중계를 쓰므로, 다른 기기가 올린 일정이
     * 오면 화면·위젯이 **곧바로** 바뀐다(15초 폴링·30분 위젯 작업은 그대로 백업).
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
                Log.w(TAG, "실시간 연결이 예상 밖으로 끊겼어요", e)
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

    /** 구글 동기화만 뒤에서 시작한다(위젯 방송이 끝난 뒤에도 이어서 돈다). */
    fun syncGcalInBackground() {
        if (!prefs.loadGcal().connected) return
        maybeGcalSync(force = true)
    }

    /**
     * 구글 호출 한 번 — 401(토큰 만료)이면 토큰을 새로 받아 딱 한 번 다시 시도한다.
     * 실패는 [GoogleCalendarApi.GcalHttpException] 으로 올려 보내 화면 문구로 바꾼다.
     */
    private suspend fun <T> googleCall(block: suspend (String) -> T): T {
        val first = gcalAccessToken(force = false)
        return try {
            block(first)
        } catch (e: GoogleCalendarApi.GcalHttpException) {
            if (e.status == 401) block(gcalAccessToken(force = true)) else throw e
        }
    }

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

            val now = Events.nowIso()

            if (seedFromDevice) {
                val remoteDoc = remote?.data
                val upload = if (remoteDoc == null) {
                    EventSync.buildUpload(docState, null, now, now)
                } else {
                    val merged = EventSync.mergeNewEvents(
                        Events.fromDocument(remoteDoc),
                        Events.fromDocument(docState),
                    )
                    EventSync.buildUpload(
                        EventDocument.withEvents(docState, merged, now),
                        remoteDoc,
                        now,
                        now,
                    )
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
                    if (remoteDoc == null) "일정을 클라우드에 처음 저장했어요" else "이 기기의 일정을 계정에 합쳤어요",
                )
                maybeGcalSync(force = false)
                return
            }

            val localDoc = synchronized(lock) { docState }
            val decision = EventSync.decide(localDoc, remote?.data, dirty)

            when (decision.action) {
                EventSync.Action.PULL -> {
                    val remoteDoc = remote?.data
                    if (remoteDoc == null) {
                        fail(SupabaseApi.ApiException("클라우드에 저장된 내용을 읽지 못했어요."))
                        return
                    }
                    applyDoc(remoteDoc, resetDirty = false)
                    markSynced(remote.updatedAt, now, "다른 기기의 일정을 가져왔어요")
                }

                EventSync.Action.PUSH -> {
                    val stamp = EventDocument.ownStamp(localDoc).ifEmpty { now }
                    val upload = EventSync.buildUpload(localDoc, remote?.data, stamp, now)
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
                        if (decision.reason == "remote-missing") "일정을 클라우드에 처음 저장했어요" else "일정을 클라우드에 올렸어요",
                    )
                }

                EventSync.Action.NONE -> {
                    remote?.data?.let { applyDoc(it, resetDirty = false) }
                    markSynced(remote?.updatedAt, now, "이미 최신 상태예요")
                }
            }
            maybeGcalSync(force = false)
        } finally {
            _sync.update { it.copy(busy = false) }
        }
    }

    private fun clearDeviceSeed() {
        val device = prefs.loadDocFor(null) ?: return
        if (EventDocument.hasNoEvents(device)) return
        prefs.saveDocFor(null, EventDocument.withEvents(device, emptyList(), Events.nowIso()))
    }

    private fun applyDoc(newDoc: JsonValue.Obj, resetDirty: Boolean) {
        synchronized(lock) {
            // 내려받은 문서에 분류 목록이 없으면(구버전 앱·웹) 이 기기 목록을 그대로 둔다.
            // 지운 분류의 id 를 든 일정이 실려 왔으면 `개인` 으로 옮겨 화면에서 사라지지 않게 한다.
            docState = Categories.healTombstoned(EventSync.adoptRemote(newDoc, docState))
            prefs.saveDoc(docState)
            _events.value = displayEvents(docState)
            _categories.value = Categories.forDocument(docState)
            _todos.value = LockscreenTodos.fromDocument(docState)
            if (resetDirty) dirty = false
        }
        adoptSharedClientId(newDoc)
        refreshWidgets()
        refreshAlarms()
        // 다른 기기·할일관리 앱이 바꾼 일정·할 일을 잠금화면 배경에도 잇는다(자동 업데이트가 켜져 있을 때만).
        LockscreenManager.refreshAsync(appContext)
        _gcal.update { it.copy(readOnly = readOnlyCount(_events.value)) }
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
            eventsStamp = EventDocument.ownStamp(docState),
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

    fun signOut() = signOutInternal("로그아웃했어요. 계정의 일정은 다시 로그인하면 그대로 보입니다.")

    private fun signOutInternal(message: String) {
        activeUserId?.let { prefs.saveDocFor(it, docState) }
        sessionState = null
        prefs.clearSession()
        activeUserId = null
        prefs.setActiveUserId(null)
        docState = prefs.loadDocFor(null) ?: EventDocument.empty(Events.nowIso())
        seedFromDevice = false
        synchronized(lock) {
            _events.value = displayEvents(docState)
            _categories.value = Categories.forDocument(docState)
            dirty = false
        }
        refreshWidgets()
        refreshAlarms()
        runCatching { WidgetSyncWorker.cancel(appContext) }
        cancelRealtimeJob()
        _realtime.value = RealtimeState()
        _sync.value = SyncState(loggedIn = false, status = SyncStatus.LOCAL, message = message)
    }

    private fun adoptSession(session: AuthSession) {
        sessionState = session
        prefs.saveSession(session)
        activeUserId = session.userId
        prefs.setActiveUserId(session.userId)
        val now = Events.nowIso()
        val seed = SessionSeed.forLogin(
            prefs.loadDocFor(session.userId),
            prefs.loadDocFor(null),
            now,
        )
        docState = seed.doc
        seedFromDevice = seed.mergeDevice
        prefs.saveDocFor(session.userId, docState)
        synchronized(lock) {
            _events.value = displayEvents(docState)
            _categories.value = Categories.forDocument(docState)
            dirty = false
            changeCount++
        }
        refreshWidgets()
        refreshAlarms()
        runCatching { WidgetSyncWorker.schedule(appContext) }
        ensureRealtimeJob()
    }

    fun isLoggedIn(): Boolean = sessionState != null

    /** 마지막 문서 동기화 상태(위젯 새로고침 안내에 쓴다). */
    fun currentSyncStatus(): SyncStatus = _sync.value.status

    fun lastSyncedAt(): String? = sessionState?.lastSyncedLocalAt

    fun deviceEventCount(): Int = Events.fromDocument(prefs.loadDocFor(null)).size

    // ------------------------------ 화면 설정 ------------------------------

    var filter: EventFilter
        get() = prefs.filter
        set(value) {
            prefs.filter = value
        }

    var addKind: EventKind
        get() = prefs.addKind
        set(value) {
            prefs.addKind = value
        }

    var pastOpen: Boolean
        get() = prefs.pastOpen
        set(value) {
            prefs.pastOpen = value
        }
    var calendarMonth: String?
        get() = prefs.calendarMonth
        set(value) {
            prefs.calendarMonth = value
        }

    /** 앱을 일반 실행했을 때 처음 열릴 화면(목록/달력) — v1.1.5. */
    var startScreen: StartScreen
        get() = prefs.startScreen
        set(value) {
            prefs.startScreen = value
        }

    /**
     * 달력 표시 설정(기념일 일정·공휴일·24절기·주차) — v1.1.7.
     * 바꾸는 즉시 두 위젯을 다시 그린다(앱을 열지 않아도 홈 화면에 바로 반영).
     */
    var displayOptions: DisplayOptions
        get() = prefs.displayOptions
        set(value) {
            prefs.displayOptions = value
            refreshWidgets()
        }

    fun initialCalendarMonth(): String = prefs.calendarMonth ?: com.calendarmanager.calendar.core.Dates.todayKey().substring(0, 7)

    // ------------------------------ 구글 캘린더 ------------------------------

    private fun updateGcalState(settings: GcalSettings = prefs.loadGcal()) {
        val current = _gcal.value
        val base = readGcalState(settings)
        _gcal.value = base.copy(
            status = if (current.busy) base.status else current.status.takeIf {
                it == GcalStatus.SYNCING || it == GcalStatus.NEED_AUTH || it == GcalStatus.ERROR
            } ?: base.status,
            message = settings.lastError,
            serverAvailable = current.serverAvailable,
            busy = current.busy,
            lastSyncAt = settings.lastSyncAt.ifEmpty { current.lastSyncAt },
        )
    }

    /** 지금 구글 캘린더가 연결돼 있는가 — 화면이 `연결` 버튼과 `동기화` 버튼을 고르는 데 쓴다. */
    fun isGcalConnected(): Boolean = _gcal.value.connected

    fun setGcalClientId(clientId: String) {
        val cleaned = clientId.trim()
        val s = prefs.loadGcal().copy(clientId = cleaned, lastError = "")
        prefs.saveGcal(s)
        // 저장값이 비면 내장 기본 클라이언트 ID 가 적용된다(v1.2.6).
        _gcal.update { it.copy(clientId = GcalClientId.effective(cleaned), message = "") }
    }

    /** 이 기기(또는 일정수첩 웹)에 저장된 구글 승인을 그대로 이어 쓴다(구글 창 없음). */
    suspend fun connectServer(): String? {
        val session = sessionState ?: return "클라우드 로그인이 필요해요. 먼저 로그인해 주세요."
        setGcalBusy(true, "서버에 저장된 구글 승인을 확인하는 중…")
        return try {
            val status = tokenApi.status(session.accessToken)
            _gcal.update { it.copy(serverAvailable = true) }
            if (!status.connected) {
                val s = prefs.loadGcal().copy(serverToken = false, serverEmail = "")
                prefs.saveGcal(s)
                _gcal.update {
                    it.copy(
                        connected = false,
                        serverToken = false,
                        status = GcalStatus.OFF,
                        busy = false,
                        message = "서버에 저장된 구글 승인이 없어요. 일정수첩(웹)에서 구글 캘린더를 연결했거나, 아래 ‘이 기기에서 연결’을 눌러 주세요.",
                    )
                }
                return null
            }
            val token = tokenApi.refresh(session.accessToken)
            acceptServerToken(token)
            verifyAndFinish()
            null
        } catch (e: GcalTokenApi.GcalServerException) {
            if (e.code == "fn-missing" || e.code == "not_configured") {
                _gcal.update { it.copy(serverAvailable = false) }
            }
            setGcalError(e.message ?: "구글 연결을 확인하지 못했어요")
            e.message
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = unexpected(e, "구글 연결").message ?: "구글 연결을 확인하지 못했어요"
            setGcalError(msg)
            msg
        }
    }

    /**
     * 일정수첩(웹)이 문서 `settings.google.clientId` 에 저장해 둔 클라이언트 ID 를 **읽기만** 해서
     * 이 기기에 채운다. 문서는 고치지 않으므로 설정 영역은 그대로 보존된다.
     */
    private fun adoptSharedClientId(doc: JsonValue.Obj) {
        val current = prefs.loadGcal()
        if (current.clientId.isNotEmpty()) return
        val shared = doc.obj("settings")?.obj("google")?.string("clientId").orEmpty().trim()
        if (!GcalClientId.isValid(shared)) return
        prefs.saveGcal(current.copy(clientId = shared))
        _gcal.update { it.copy(clientId = shared) }
    }

    /**
     * 브라우저로 구글 승인을 받아 gcal-token 서버에 refresh token 을 보관한다.
     *
     * 구글 OAuth 클라이언트의 **승인된 리디렉션 URI** 에 아래 주소가 등록되어 있어야 한다.
     * (앱이 그 주소로 잠깐 서버를 열어 코드를 받는다)
     */
    fun startBrowserConnect(): GcalAuthStart {
        if (sessionState == null) return GcalAuthStart(error = "클라우드 로그인이 필요해요. 먼저 로그인해 주세요.")
        val settings = prefs.loadGcal()
        // 설정에 넣어 둔 ID 가 없으면 내장 기본 클라이언트 ID 로 바로 승인을 시작한다(v1.2.6).
        val clientId = GcalClientId.effective(settings.clientId)
        val state = randomToken(24)
        val url = buildString {
            append(GoogleCalendarApi.AUTH_ENDPOINT)
            append("?client_id=").append(enc(clientId))
            append("&redirect_uri=").append(enc(REDIRECT_URI))
            append("&response_type=code")
            append("&scope=").append(enc(Gcal.SCOPE))
            append("&access_type=offline")
            append("&prompt=consent")
            append("&include_granted_scopes=true")
            append("&state=").append(enc(state))
        }
        prefs.saveGcal(settings.copy(authState = state, lastError = ""))
        _gcal.update { it.copy(message = "브라우저에서 구글 승인을 마쳐 주세요.", busy = true) }
        scope.launch { awaitBrowserCode(state) }
        return GcalAuthStart(url = url)
    }

    /** 브라우저 리디렉션을 잠깐 받는 로컬 서버(127.0.0.1:8765). */
    private suspend fun awaitBrowserCode(expectedState: String) = withContext(Dispatchers.IO) {
        val server = try {
            ServerSocket(BROWSER_PORT, 5, InetAddress.getByName("127.0.0.1")).apply { soTimeout = BROWSER_TIMEOUT_MS }
        } catch (e: Exception) {
            setGcalError("구글 연결을 받을 로컬 주소(포트 $BROWSER_PORT)를 열지 못했어요. 다른 앱이 쓰고 있다면 잠시 뒤 다시 시도해 주세요.")
            return@withContext
        }
        try {
            server.use { s ->
                val client = try {
                    s.accept()
                } catch (e: SocketTimeoutException) {
                    setGcalError("구글 승인 시간이 지났어요. 다시 ‘이 기기에서 연결’을 눌러 주세요.")
                    return@withContext
                }
                client.use { socket ->
                    val input = socket.getInputStream().bufferedReader(Charsets.UTF_8)
                    val requestLine = input.readLine().orEmpty()
                    // 남은 헤더는 읽고 버린다
                    while (true) {
                        val line = input.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val target = requestLine.split(" ").getOrNull(1).orEmpty()
                    val query = target.substringAfter('?', "")
                    val params = parseQuery(query)
                    val html = if (!params["code"].isNullOrEmpty() && params["state"] == expectedState) {
                        exchangeBrowserCode(params["code"]!!)
                    } else {
                        val err = params["error"].orEmpty()
                        setGcalError(
                            when (err) {
                                "access_denied" -> "구글 연결을 취소했어요"
                                "" -> "구글 승인 코드를 받지 못했어요"
                                else -> "구글 승인에 실패했어요($err)"
                            },
                        )
                        browserPage("구글 연결에 실패했어요", "앱으로 돌아가 안내를 확인해 주세요.")
                    }
                    val bytes = html.toByteArray(Charsets.UTF_8)
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
                        write(bytes)
                        flush()
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            setGcalError(unexpected(e, "구글 연결").message ?: "구글 연결에 실패했어요")
        } finally {
            runCatching { server.close() }
        }
    }

    private suspend fun exchangeBrowserCode(code: String): String {
        val session = sessionState
        if (session == null) {
            setGcalError("클라우드 로그인이 풀려 구글 승인을 저장하지 못했어요. 다시 로그인해 주세요.")
            return browserPage("연결하지 못했어요", "앱에서 다시 로그인한 뒤 시도해 주세요.")
        }
        return try {
            val token = tokenApi.exchange(code, REDIRECT_URI, session.accessToken)
            acceptServerToken(token)
            verifyAndFinish()
            browserPage("구글 캘린더를 연결했어요", "이제 앱으로 돌아가면 일정이 자동으로 맞춰집니다.")
        } catch (e: GcalTokenApi.GcalServerException) {
            setGcalError(e.message ?: "구글 승인을 저장하지 못했어요")
            if (e.code == "fn-missing" || e.code == "not_configured") {
                _gcal.update { it.copy(serverAvailable = false) }
            }
            browserPage("연결하지 못했어요", e.message ?: "앱으로 돌아가 안내를 확인해 주세요.")
        } catch (e: Exception) {
            val msg = unexpected(e, "구글 연결").message ?: "구글 연결에 실패했어요"
            setGcalError(msg)
            browserPage("연결하지 못했어요", msg)
        }
    }

    private fun acceptServerToken(token: GcalTokenApi.Token) {
        val s = prefs.loadGcal()
        prefs.saveGcal(
            s.copy(
                connected = true,
                serverToken = true,
                serverEmail = token.email.ifEmpty { s.serverEmail },
                email = token.email.ifEmpty { s.email },
                accessToken = token.accessToken,
                accessExpiresAt = System.currentTimeMillis() + (token.expiresIn - 60).coerceAtLeast(60) * 1000,
                lastError = "",
                authState = "",
            ),
        )
        _gcal.update {
            it.copy(
                connected = true,
                mode = GcalMode.SERVER,
                serverToken = true,
                email = token.email.ifEmpty { it.email },
                clientId = GcalClientId.effective(prefs.loadGcal().clientId),
                status = GcalStatus.READY,
                busy = true,
                message = "구글 캘린더와 확인하는 중…",
            )
        }
        lastGcalAt = 0
    }

    private suspend fun verifyAndFinish() {
        try {
            val token = gcalAccessToken(force = false)
            val win = Gcal.window()
            gcalApi.list(token, win.timeMin, win.timeMax, maxResults = 1)
            val s = prefs.loadGcal().copy(connected = true, lastError = "")
            prefs.saveGcal(s)
            _gcal.update {
                it.copy(
                    connected = true,
                    status = GcalStatus.SYNCED,
                    busy = false,
                    message = "구글 캘린더를 연결했어요.",
                    mode = s.mode,
                    email = s.email.ifEmpty { s.serverEmail },
                )
            }
            maybeGcalSync(force = true)
        } catch (e: GoogleCalendarApi.GcalHttpException) {
            setGcalError(e.message ?: "구글 캘린더에 접근하지 못했어요")
        } catch (e: GcalTokenApi.GcalServerException) {
            setGcalError(e.message ?: "구글 인증을 받지 못했어요")
        } catch (e: GoogleCalendarApi.GcalTokenError) {
            setGcalError(e.message ?: "구글 인증을 받지 못했어요")
        } catch (e: Exception) {
            setGcalError(unexpected(e, "구글 연결").message ?: "구글 연결에 실패했어요")
        }
    }

    /** 연결을 끊는다. 일정은 기기·클라우드에 그대로 남는다. */
    suspend fun disconnectGcal(): String? {
        val s = prefs.loadGcal()
        val session = sessionState
        var message = "구글 캘린더 연결을 끊었어요. 일정은 그대로 있습니다."
        if (s.serverToken && session != null) {
            try {
                tokenApi.disconnect(session.accessToken)
            } catch (e: GcalTokenApi.GcalServerException) {
                if (e.code != "fn-missing" && e.code != "no_token") {
                    return e.message ?: "서버의 구글 승인을 지우지 못했어요"
                }
            } catch (e: Exception) {
                return unexpected(e, "연결 해제").message ?: "연결을 끊지 못했어요"
            }
        }
        prefs.saveGcal(
            GcalSettings(
                clientId = s.clientId,
                connected = false,
                email = "",
                lastSyncAt = s.lastSyncAt,
            ),
        )
        _gcal.update {
            GcalState(
                connected = false,
                mode = GcalMode.OFF,
                clientId = GcalClientId.effective(s.clientId),
                serverAvailable = it.serverAvailable,
                status = GcalStatus.OFF,
                message = message,
                lastSyncAt = s.lastSyncAt,
                readOnly = readOnlyCount(_events.value),
            )
        }
        return message
    }

    fun setGcalError(message: String) {
        val s = prefs.loadGcal().copy(lastError = message)
        prefs.saveGcal(s)
        _gcal.update {
            it.copy(
                busy = false,
                status = if (it.connected) GcalStatus.ERROR else GcalStatus.OFF,
                message = message,
                failed = s.failed,
                pending = s.dirty.size,
            )
        }
    }

    private fun setGcalBusy(busy: Boolean, message: String) {
        _gcal.update {
            it.copy(busy = busy, message = message, status = if (busy) GcalStatus.SYNCING else it.status)
        }
    }

    /** 설정의 `지금 동기화`(구글). */
    fun syncGcalNow() {
        scope.launch { maybeGcalSync(force = true) }
    }

    // ------------------------------ 중복 일정 정리 (v1.2.3) ------------------------------

    /**
     * 지금 이 기기·클라우드 문서에서 찾은 중복 일정 계획 — **데이터는 그대로 두고 미리보기만** 만든다.
     * (`Gcal.duplicatePlan` 순수 함수. 남길 localSeries 회차·구글 연결본을 고른다.)
     */
    fun duplicatePlan(): Gcal.DuplicatePlan = synchronized(lock) {
        Gcal.duplicatePlan(Events.fromDocument(docState))
    }

    /**
     * 중복 일정 정리 — 계획의 사본만 지우고 남길 한 건은 그대로 둔다.
     *
     * 연동돼 있으면 지운 사본의 구글 id(회차는 부모 시리즈 id)를 **지우기 대기열(`pendingDeletes`)** 에 넣고
     * **tombstone(`ignoredGids`)** 을 남긴다 — 구글 삭제가 실패해도 그 사본이 다시 로컬로 들어오지 않고,
     * 남긴 회차는 `Series.topUp` 이 건드리지 않는다.
     */
    fun cleanDuplicates(now: String = Events.nowIso()): DuplicateCleanup {
        var plan: Gcal.DuplicatePlan? = null
        var gids = 0
        synchronized(lock) {
            val current = Events.fromDocument(docState)
            val computed = Gcal.duplicatePlan(current)
            plan = computed
            if (computed.removeIds.isEmpty()) return DuplicateCleanup(0, 0)
            val remove = computed.removeIds.toHashSet()
            commitLocked(current.filterNot { remove.contains(it.id) }, now)
            val settings = prefs.loadGcal()
            if (settings.connected && computed.googleGids.isNotEmpty()) {
                var next = settings.withIgnoredGids(computed.googleGids, com.calendarmanager.calendar.core.Dates.todayKey())
                for (gid in computed.googleGids) next = next.withPendingDelete(gid)
                prefs.saveGcal(next)
                gids = computed.googleGids.size
            }
        }
        plan?.removeIds?.let { prefs.removeAlarms(it) }
        afterLocalChange()
        updateGcalState()
        if (gids > 0) maybeGcalSync(force = true)
        return DuplicateCleanup(removed = plan?.removeIds?.size ?: 0, googleGids = gids)
    }

    /** 대기열 비우기 — 올리지 못한 일정·대기 중인 변경을 큐에서 지운다(일정은 그대로). */
    fun clearGcalQueue(): Int {
        val s = prefs.loadGcal()
        val n = s.dirty.size + s.failed.size
        prefs.saveGcal(s.copy(dirty = emptyList(), failed = emptyList(), lastError = ""))
        _gcal.update {
            it.copy(
                pending = 0,
                failed = emptyList(),
                message = if (n > 0) "대기열에서 $n 건을 비웠어요. 일정은 이 기기에 그대로 있어요." else "비울 항목이 없어요.",
                status = if (it.connected) GcalStatus.READY else it.status,
            )
        }
        return n
    }

    /** 보관된 access token(없으면 새로 받는다). */
    private suspend fun gcalAccessToken(force: Boolean): String {
        val s = prefs.loadGcal()
        if (!force && s.accessToken.isNotEmpty() && s.accessExpiresAt > System.currentTimeMillis() + 60_000) {
            return s.accessToken
        }
        return when (s.mode) {
            GcalMode.SERVER -> {
                val session = sessionState ?: throw GcalTokenApi.GcalServerException(
                    "클라우드 로그인이 필요해요. 설정에서 로그인한 뒤 다시 시도해 주세요",
                    "no-session",
                )
                val token = try {
                    tokenApi.refresh(session.accessToken)
                } catch (e: GcalTokenApi.GcalServerException) {
                    if (e.code == "no_token" || e.code == "invalid_grant") {
                        prefs.saveGcal(s.copy(connected = false, serverToken = false, accessToken = "", accessExpiresAt = 0, lastError = e.message.orEmpty()))
                        _gcal.update {
                            it.copy(
                                connected = false,
                                serverToken = false,
                                status = GcalStatus.NEED_AUTH,
                                busy = false,
                                message = e.message ?: "구글 연결이 만료됐어요",
                            )
                        }
                    }
                    throw e
                }
                prefs.saveGcal(
                    s.copy(
                        accessToken = token.accessToken,
                        accessExpiresAt = System.currentTimeMillis() + (token.expiresIn - 60).coerceAtLeast(60) * 1000,
                        email = token.email.ifEmpty { s.email },
                    ),
                )
                token.accessToken
            }

            GcalMode.DEVICE -> {
                if (s.localRefreshToken.isEmpty()) {
                    throw GcalTokenApi.GcalServerException(
                        "구글 캘린더를 다시 연결해 주세요",
                        "no_token",
                    )
                }
                val token = gcalApi.refreshDeviceToken(GcalClientId.effective(s.clientId), s.localRefreshToken)
                prefs.saveGcal(
                    s.copy(
                        accessToken = token.accessToken,
                        accessExpiresAt = System.currentTimeMillis() + (token.expiresIn - 60).coerceAtLeast(60) * 1000,
                        localRefreshToken = token.refreshToken.ifEmpty { s.localRefreshToken },
                    ),
                )
                token.accessToken
            }

            GcalMode.OFF -> throw GcalTokenApi.GcalServerException(
                "구글 캘린더가 연결되어 있지 않아요. 설정에서 먼저 연결해 주세요",
                "no_token",
            )
        }
    }

    /** 로그인·일정 변경 뒤 구글 동기화(너무 자주 부르지 않는다). */
    /**
     * 웹(일정수첩)에서 구글 캘린더를 연결해 두었다면 **앱을 열거나 클라우드 동기화를 할 때 자동으로** 그 승인을
     * 이어 쓴다 — 사용자가 `구글 캘린더 연결` 을 다시 누르지 않아도 바로 동작한다(v1.2.6).
     *
     * - 서버(`gcal-token`)의 `status` 로 확인하고, 승인이 있으면 `refresh` 로 access token 을 받아 붙인다.
     *   (refresh token 은 서버에만 있고 앱에는 남지 않는다 — 지금 연결 방식 그대로.)
     * - 클라우드 로그인이 없으면 확인할 수 없다. 확인은 [GCAL_SERVER_CHECK_MS] 에 한 번만 한다
     *   (15초 자동 동기화마다 서버를 두드리지 않게).
     * - 실패는 조용히 넘긴다 — 자동 연결은 편의이고, 사용자가 직접 누를 때만 안내한다.
     */
    private fun maybeAdoptServerConnection() {
        val session = sessionState ?: return
        if (prefs.loadGcal().connected) return
        val now = System.currentTimeMillis()
        if (now - lastServerCheckAt < GCAL_SERVER_CHECK_MS) return
        lastServerCheckAt = now
        scope.launch {
            try {
                val status = tokenApi.status(session.accessToken)
                _gcal.update { it.copy(serverAvailable = true) }
                if (!status.connected) return@launch
                val token = tokenApi.refresh(session.accessToken)
                acceptServerToken(token)
                verifyAndFinish()
            } catch (e: CancellationException) {
                throw e
            } catch (e: GcalTokenApi.GcalServerException) {
                if (e.code == "fn-missing" || e.code == "not_configured") {
                    _gcal.update { it.copy(serverAvailable = false) }
                }
            } catch (e: Exception) {
                Log.w(TAG, "웹에서 연결한 구글 승인을 자동으로 잇지 못했어요", e)
            }
        }
    }

    private fun maybeGcalSync(force: Boolean) {
        val s = prefs.loadGcal()
        if (!s.connected) {
            // 앱은 연결돼 있지 않지만 웹(일정수첩)에서 연결해 두었을 수 있다 — 서버 승인을 확인해
            // 별도 조작 없이 자동으로 이어 쓴다(v1.2.6).
            maybeAdoptServerConnection()
            return
        }
        if (gcalJob?.isActive == true) return
        val now = System.currentTimeMillis()
        if (!force && now - lastGcalAt < GCAL_MIN_INTERVAL_MS && s.dirty.isEmpty() && s.pendingDeletes.isEmpty()) return
        gcalJob = scope.launch { runGcalSync() }
    }

    private suspend fun runGcalSync() = withContext(Dispatchers.IO) {
        try {
            gcalMutex.withLock { gcalSyncOnce() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GoogleCalendarApi.GcalHttpException) {
            if (e.status == 401) {
                val s = prefs.loadGcal().copy(accessToken = "", accessExpiresAt = 0, lastError = e.message.orEmpty())
                prefs.saveGcal(s)
                _gcal.update {
                    it.copy(
                        busy = false,
                        status = GcalStatus.NEED_AUTH,
                        message = e.message ?: "구글 인증이 끝났어요. 다시 연결해 주세요",
                    )
                }
            } else {
                setGcalError(e.message ?: "구글 캘린더와 통신하지 못했어요")
            }
        } catch (e: GcalTokenApi.GcalServerException) {
            setGcalError(e.message ?: "구글 인증을 받지 못했어요")
        } catch (e: GoogleCalendarApi.GcalTokenError) {
            setGcalError(e.message ?: "구글 인증을 받지 못했어요")
        } catch (e: Exception) {
            setGcalError(unexpected(e, "구글 동기화").message ?: "구글 동기화에 실패했어요")
        }
    }

    private suspend fun gcalSyncOnce() {
        var settings = prefs.loadGcal()
        if (!settings.connected) return
        _gcal.update { it.copy(busy = true, status = GcalStatus.SYNCING, message = "구글 캘린더와 맞추는 중…") }

        val win = Gcal.window()
        val rows = ArrayList<Gcal.RemoteEvent>()
        var pageToken = ""
        var pages = 0
        do {
            val requested = pageToken
            val page = googleCall { token -> gcalApi.list(token, win.timeMin, win.timeMax, requested) }
            for (obj in page.items) {
                Gcal.parseRemote(obj)?.let { rows.add(it) }
            }
            pageToken = page.nextPageToken
            pages++
        } while (pageToken.isNotEmpty() && pages < Gcal.MAX_PAGES)

        val localList = synchronized(lock) { Events.fromDocument(docState) }
        settings = prefs.loadGcal()
        val today = com.calendarmanager.calendar.core.Dates.todayKey()
        val plan = Gcal.plan(
            localList,
            rows,
            settings.dirty.toSet(),
            today,
            ignoredGids = settings.liveIgnoredGids(today),
        )
        val (appliedList, applyResult) = Gcal.applyPlan(localList, plan, Events.nowIso())
        val working = appliedList.toMutableList()
        val pulled = applyResult.deleted + applyResult.linked + applyResult.updated + applyResult.created + applyResult.filled
        if (pulled > 0) {
            commitRemote(working)
        }

        // 구글에서 지울 것
        var pendingDeletes = settings.pendingDeletes
        for (gid in settings.pendingDeletes) {
            try {
                googleCall { token -> gcalApi.delete(token, gid) }
                pendingDeletes = pendingDeletes.filterNot { it == gid }
                settings = prefs.loadGcal().copy(pendingDeletes = pendingDeletes)
                prefs.saveGcal(settings)
            } catch (e: GoogleCalendarApi.GcalHttpException) {
                if (e.status == 404 || e.status == 410) {
                    pendingDeletes = pendingDeletes.filterNot { it == gid }
                    settings = prefs.loadGcal().copy(pendingDeletes = pendingDeletes)
                    prefs.saveGcal(settings)
                } else if (Gcal.isPermanentFailure(e.status, e.body)) {
                    pendingDeletes = pendingDeletes.filterNot { it == gid }
                    settings = prefs.loadGcal().copy(pendingDeletes = pendingDeletes)
                    prefs.saveGcal(settings)
                }
            }
        }

        // 이 기기에서 고친 일정 올리기
        var pushed = 0
        val failures = ArrayList<GcalFailure>()
        // 이미 짝이 맞은 구글 id — PATCH 404 때 "같은 일정" 후보로 다시 쓰지 않는다.
        val usedGids = working.mapNotNull { it.googleEventId.takeIf { gid -> gid.isNotEmpty() } }.toMutableSet()
        for (push in plan.pushes) {
            val event = working.firstOrNull { it.id == push.id } ?: continue
            if (event.localSeries || event.gcalEventType.isNotEmpty()) {
                settings = prefs.loadGcal().withoutDirty(event.id)
                prefs.saveGcal(settings)
                continue
            }
            val gid = push.gid.ifEmpty { event.googleEventId }
            try {
                val body = Gcal.body(event)
                val remote = googleCall { token ->
                    if (gid.isEmpty()) {
                        gcalApi.insert(token, body)
                    } else {
                        try {
                            gcalApi.patch(token, gid, body)
                        } catch (e: GoogleCalendarApi.GcalHttpException) {
                            if (e.status != 404) throw e
                            // v1.2.3(F2): 구글이 이 id 를 잃어버렸으면 곧바로 새로 만들지 않고,
                            // 같은 내용·같은 secretaryId 의 구글이 있으면 그 일정에 붙인다(진짜 쌍둥이 원천 차단).
                            val alt = Gcal.alternateGid(event, rows, usedGids)
                            if (alt.isEmpty()) {
                                gcalApi.insert(token, body)
                            } else {
                                usedGids.add(alt)
                                gcalApi.patch(token, alt, body)
                            }
                        }
                    }
                }
                val marked = Gcal.markPushed(event, remote)
                if (marked.googleEventId.isNotEmpty()) usedGids.add(marked.googleEventId)
                val idx = working.indexOfFirst { it.id == event.id }
                if (idx >= 0) working[idx] = marked
                settings = prefs.loadGcal().withoutDirty(event.id)
                prefs.saveGcal(settings)
                pushed++
            } catch (e: GoogleCalendarApi.GcalHttpException) {
                val permanent = Gcal.isPermanentFailure(e.status, e.body)
                failures.add(
                    GcalFailure(
                        id = event.id,
                        title = event.title,
                        message = e.message ?: "구글과 통신하지 못했어요",
                        permanent = permanent,
                    ),
                )
                if (permanent) {
                    settings = prefs.loadGcal().withoutDirty(event.id)
                    prefs.saveGcal(settings)
                }
            } catch (e: GcalTokenApi.GcalServerException) {
                failures.add(GcalFailure(event.id, event.title, e.message ?: "구글 인증을 받지 못했어요", permanent = false))
            }
        }
        if (pushed > 0) commitRemote(working)

        val previousFailed = settings.failed
        val mergedFailed = mergeFailures(previousFailed, failures, settings.dirty.toSet())
        settings = prefs.loadGcal().copy(
            failed = mergedFailed,
            lastSyncAt = Events.nowIso(),
            lastError = if (mergedFailed.isEmpty()) "" else "${mergedFailed.size}건을 올리지 못했어요",
        )
        prefs.saveGcal(settings)
        lastGcalAt = System.currentTimeMillis()

        val summary = buildString {
            if (pulled > 0) append("받은 변경 $pulled")
            if (pushed > 0) {
                if (isNotEmpty()) append(" · ")
                append("올린 일정 $pushed")
            }
            if (isNotEmpty()) append(" · ")
            append("구글 일정 ${plan.remoteCount}건")
        }
        _gcal.update {
            it.copy(
                connected = true,
                busy = false,
                status = if (mergedFailed.isEmpty()) GcalStatus.SYNCED else GcalStatus.ERROR,
                message = if (mergedFailed.isEmpty()) "구글 캘린더와 맞췄어요 ($summary)" else "${mergedFailed.size}건을 올리지 못했어요. 설정에서 사유를 확인해 주세요.",
                lastSyncAt = settings.lastSyncAt,
                pending = settings.dirty.size,
                pendingDeletes = settings.pendingDeletes.size,
                failed = mergedFailed,
                readOnly = readOnlyCount(working),
                mode = settings.mode,
                email = settings.email.ifEmpty { settings.serverEmail },
            )
        }
    }

    private fun mergeFailures(
        previous: List<GcalFailure>,
        current: List<GcalFailure>,
        stillPending: Set<String>,
    ): List<GcalFailure> {
        val currentIds = current.map { it.id }.toSet()
        val out = LinkedHashMap<String, GcalFailure>()
        for (f in previous) {
            if (!currentIds.contains(f.id) && stillPending.contains(f.id)) out[f.id] = f
        }
        for (f in current) out[f.id] = f
        return out.values.toList()
    }

    /** 원격에서 받은 일정을 기기에 저장한다(클라우드 문서는 다음 동기화에 올린다). */
    private fun commitRemote(list: List<Event>) {
        val now = Events.nowIso()
        synchronized(lock) {
            docState = EventDocument.withEvents(docState, list, now)
            prefs.saveDoc(docState)
            _events.value = Events.sort(Events.display(list))
            dirty = true
            changeCount++
        }
        refreshWidgets()
        refreshAlarms()
        scheduleSync()
    }

    private fun markGcalDirty(id: String) {
        if (id.isEmpty()) return
        val s = prefs.loadGcal()
        if (!s.connected) return
        prefs.saveGcal(s.withDirty(id))
        _gcal.update { it.copy(pending = prefs.loadGcal().dirty.size) }
        maybeGcalSync(force = false)
    }

    private fun clearGcalDirty(id: String) {
        val s = prefs.loadGcal()
        if (!s.connected) return
        prefs.saveGcal(s.withoutDirty(id))
        _gcal.update { it.copy(pending = prefs.loadGcal().dirty.size) }
    }

    companion object {
        /**
         * 일정을 고친 뒤 올리기까지 기다리는 시간 — v1.2.14 에서 800ms → 300ms.
         * 실시간 구독이 상대 기기의 변경을 바로 당기므로, 올리는 쪽도 빨라야 왕복이 짧아진다.
         * (연속 편집은 이 타이머가 다시 시작해 한 번만 올라간다)
         */
        const val PUSH_DELAY_MS = 300L

        /** 실시간 알림이 몰려 와도 한 번만 당기도록 합치는 시간. */
        const val REALTIME_COALESCE_MS = 120L

        const val GCAL_MIN_INTERVAL_MS = 120_000L

        /** 웹에서 연결한 구글 승인을 자동으로 확인하는 간격 — 5분에 한 번이면 충분하다. */
        const val GCAL_SERVER_CHECK_MS = 300_000L

        private const val TAG = "CalendarRepo"
        const val BROWSER_PORT = 8765
        const val BROWSER_TIMEOUT_MS = 180_000
        const val REDIRECT_URI = "http://127.0.0.1:8765/oauth2redirect"
        private const val EXPIRED_MESSAGE = "로그인이 만료됐어요. 설정에서 다시 로그인해 주세요."



        private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

        private fun randomToken(bytes: Int): String {
            val raw = ByteArray(bytes)
            Random.nextBytes(raw)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
        }

        private fun parseQuery(query: String): Map<String, String> {
            val out = HashMap<String, String>()
            for (part in query.split('&')) {
                if (part.isEmpty()) continue
                val idx = part.indexOf('=')
                val k = if (idx < 0) part else part.substring(0, idx)
                val v = if (idx < 0) "" else part.substring(idx + 1)
                out[java.net.URLDecoder.decode(k, "UTF-8")] = java.net.URLDecoder.decode(v, "UTF-8")
            }
            return out
        }

        private fun browserPage(title: String, body: String): String = """
            <!doctype html><html lang="ko"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <title>$title</title><style>
            body{font-family:system-ui,-apple-system,sans-serif;background:#fcfcfd;color:#1b1b1f;
            display:flex;min-height:100vh;align-items:center;justify-content:center;margin:0;padding:24px}
            .card{max-width:360px;text-align:center}h1{font-size:19px;margin:0 0 10px}
            p{font-size:14px;color:#6b6b78;line-height:1.6;margin:0}</style></head>
            <body><div class="card"><h1>$title</h1><p>$body</p></div></body></html>
        """.trimIndent()
    }
}
