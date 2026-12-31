package com.calendarmanager.calendar.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.calendarmanager.calendar.core.AnniversaryDisplay
import com.calendarmanager.calendar.core.Backup
import com.calendarmanager.calendar.core.Categories
import com.calendarmanager.calendar.core.CategoryColor
import com.calendarmanager.calendar.core.Dates
import com.calendarmanager.calendar.core.GcalClientId
import com.calendarmanager.calendar.core.DisplayOptions
import com.calendarmanager.calendar.core.DisplayRules
import com.calendarmanager.calendar.core.Event
import com.calendarmanager.calendar.core.EventCategory
import com.calendarmanager.calendar.core.EventKind
import com.calendarmanager.calendar.core.Gcal
import com.calendarmanager.calendar.core.Reminders
import com.calendarmanager.calendar.core.RepeatSpec
import com.calendarmanager.calendar.core.Series
import com.calendarmanager.calendar.core.StartScreen
import com.calendarmanager.calendar.core.StartRouting
import com.calendarmanager.calendar.core.LaunchTarget
import com.calendarmanager.calendar.core.LockscreenSettings
import com.calendarmanager.calendar.core.LockscreenTodo
import com.calendarmanager.calendar.core.WidgetStyle
import com.calendarmanager.calendar.data.CalendarRepository
import com.calendarmanager.calendar.data.DeletedEvents
import com.calendarmanager.calendar.data.DuplicateCleanup
import com.calendarmanager.calendar.data.EventFields
import com.calendarmanager.calendar.data.GcalState
import com.calendarmanager.calendar.data.RealtimeState
import com.calendarmanager.calendar.data.SyncState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppTab(val label: String) { EVENTS("일정"), CALENDAR("달력") }

/** 시작 화면 설정 → 아래 탭. */
private fun StartScreen.toTab(): AppTab =
    if (this == StartScreen.CALENDAR) AppTab.CALENDAR else AppTab.EVENTS

/** `+` 로 새 일정을 만들 때 넘기는 기본값. */
data class AddRequest(val dateKey: String, val kind: EventKind)

/**
 * 검색 결과를 눌렀을 때 달력이 짚어 줄 자리 — v1.2.10.
 *
 * [at] 은 같은 일정을 다시 눌러도 화면이 **다시 스크롤·강조**하게 하는 표시다(값이 바뀌면 새 동작).
 */
data class SearchJump(val eventId: String, val dateKey: String, val at: Long)

class CalendarViewModel(private val repo: CalendarRepository) : ViewModel() {

    val events: StateFlow<List<Event>> = repo.events
    /** 기본 세 분류 + 사용자가 더한 분류 — 목록 탭·달력 칩·시트·위젯이 함께 쓴다. */
    val categories: StateFlow<List<EventCategory>> = repo.categories
    val sync: StateFlow<SyncState> = repo.sync
    val gcal: StateFlow<GcalState> = repo.gcal

    private val _filter = MutableStateFlow(repo.filter)
    val filter: StateFlow<com.calendarmanager.calendar.core.EventFilter> = _filter.asStateFlow()

    private val _addKind = MutableStateFlow(repo.addKind)
    val addKind: StateFlow<EventKind> = _addKind.asStateFlow()

    /** `지난 일정` 펼침 상태 — 체크·수정·일괄 변경 뒤에도 접히지 않는다. */
    private val _pastOpen = MutableStateFlow(repo.pastOpen)
    val pastOpen: StateFlow<Boolean> = _pastOpen.asStateFlow()

    private val _tab = MutableStateFlow(AppTab.EVENTS)
    val tab: StateFlow<AppTab> = _tab.asStateFlow()

    private val _month = MutableStateFlow(repo.initialCalendarMonth())
    val month: StateFlow<String> = _month.asStateFlow()

    private val _selectedDay = MutableStateFlow<String?>(null)
    val selectedDay: StateFlow<String?> = _selectedDay.asStateFlow()

    private val _selection = MutableStateFlow<Set<String>>(emptySet())
    val selection: StateFlow<Set<String>> = _selection.asStateFlow()

    private val _editingId = MutableStateFlow<String?>(null)
    val editingId: StateFlow<String?> = _editingId.asStateFlow()

    /**
     * v1.18.1 — 수정 시트가 `이 회차만 수정` 모드인가(`_editingId` 는 그 회차 자신의 id).
     * false 이면 시리즈 전체(머리) 수정 또는 일반 일정 수정.
     */
    private val _editingSingle = MutableStateFlow(false)
    val editingSingle: StateFlow<Boolean> = _editingSingle.asStateFlow()

    /** 반복 회차를 눌렀을 때 `이 회차만 / 시리즈 전체` 를 고르게 할 회차(없으면 null). */
    private val _editPrompt = MutableStateFlow<Event?>(null)
    val editPrompt: StateFlow<Event?> = _editPrompt.asStateFlow()

    private val _adding = MutableStateFlow<AddRequest?>(null)
    val adding: StateFlow<AddRequest?> = _adding.asStateFlow()

    /** 화면 아래 한 줄 안내(스낵바). 보여 준 뒤 [clearNotice] 로 지운다. */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _showSettings = MutableStateFlow(false)
    val showSettings: StateFlow<Boolean> = _showSettings.asStateFlow()

    // ------------------------------ 검색 (v1.2.10) ------------------------------

    /** 검색 화면이 열려 있는가. */
    private val _searchOpen = MutableStateFlow(false)
    val searchOpen: StateFlow<Boolean> = _searchOpen.asStateFlow()

    /** 검색어 — 적는 대로 화면이 바로 찾는다(실시간). 닫으면 비운다. */
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    /** 검색 결과를 눌러 달력으로 건너뛸 자리(그 날짜·강조할 일정). */
    private val _searchJump = MutableStateFlow<SearchJump?>(null)
    val searchJump: StateFlow<SearchJump?> = _searchJump.asStateFlow()

    /** 두 위젯의 배경 투명도·테마·글자색. */
    private val _widgetStyle = MutableStateFlow(repo.widgetStyle)
    val widgetStyle: StateFlow<WidgetStyle> = _widgetStyle.asStateFlow()

    /** 일반 실행 때 처음 열릴 화면(목록/달력) — v1.1.5. */
    private val _startScreen = MutableStateFlow(repo.startScreen)
    val startScreen: StateFlow<StartScreen> = _startScreen.asStateFlow()

    /** 달력 표시 설정(기념일 일정·공휴일·24절기·주차) — v1.1.7. */
    private val _displayOptions = MutableStateFlow(repo.displayOptions)
    val displayOptions: StateFlow<DisplayOptions> = _displayOptions.asStateFlow()

    /** 잠금화면 배경 설정 — v1.2.20. */
    private val _lockscreenSettings = MutableStateFlow(repo.lockscreenSettings)
    val lockscreenSettings: StateFlow<LockscreenSettings> = _lockscreenSettings.asStateFlow()

    /** 잠금화면 배경 카드 4가 읽는 할 일(같은 문서의 `todos` — 읽기 전용) — v1.2.20. */
    val lockscreenTodos: StateFlow<List<LockscreenTodo>> = repo.todos

    init {
        // 첫 화면은 저장된 시작 화면을 따른다(목적지가 있는 인텐트는 [applyLaunchTarget] 이 덮어쓴다).
        _tab.value = _startScreen.value.toTab()
        if (_tab.value == AppTab.CALENDAR) _selectedDay.value = Dates.todayKey()
    }

    // ------------------------------ 화면 이동 ------------------------------

    fun setTab(tab: AppTab) {
        _tab.value = tab
        if (tab == AppTab.CALENDAR && _selectedDay.value == null) _selectedDay.value = Dates.todayKey()
    }

    // ------------------------------ 시작 화면 (v1.1.5) ------------------------------

    /**
     * 인텐트가 함께 온 목적지로 첫 화면을 정한다.
     *
     * - 위젯 날짜 칸·알림(날짜/달력 탭): 그 날짜의 달력을 연다 — 설정보다 우선.
     * - 그 밖의 인텐트(런처 아이콘·목적지 없음): 설정에 저장된 시작 화면으로 연다.
     * - 위젯 `+`(v1.2.8): 위 화면을 정한 뒤 **새 일정 추가 시트**를 바로 겹쳐 연다(시작 화면 설정과 무관).
     */
    fun applyLaunchTarget(target: LaunchTarget) {
        _showSettings.value = false
        _searchOpen.value = false
        when {
            !target.dateKey.isNullOrBlank() || target.tab == StartRouting.TAB_CALENDAR -> openCalendar(target.dateKey)
            target.tab == StartRouting.TAB_LIST -> setTab(AppTab.EVENTS)
            else -> applyStartScreen()
        }
        if (StartRouting.opensAddSheet(target)) {
            openAddSheet(StartRouting.addSheetDate(target, Dates.todayKey()))
        }
    }

    /**
     * 위젯 `+` — 새 일정 추가 시트를 바로 연다(v1.2.8).
     *
     * - 이미 시트가 열려 있으면(새 일정·수정) **아무것도 하지 않는다** — 적던 내용을 지우지 않고,
     *   연달아 누르거나 `onNewIntent` 가 거듭 들어와도 시트가 두 겹으로 쌓이지 않는다(중복 실행 방지).
     * - 날짜는 인텐트가 들고 온 값, 없으면 오늘.
     */
    fun openAddSheet(dateKey: String = Dates.todayKey()) {
        if (_adding.value != null || _editingId.value != null) return
        startAdd(dateKey)
    }

    /** 저장된 시작 화면으로 연다(설정 화면이 떠 있었으면 닫고, 달력은 오늘 날짜부터). */
    fun applyStartScreen() {
        _showSettings.value = false
        when (_startScreen.value) {
            StartScreen.CALENDAR -> openCalendar(null)
            StartScreen.LIST -> setTab(AppTab.EVENTS)
        }
    }

    /** 설정에서 시작 화면을 고른다 — 바로 저장하고, 다음 일반 실행부터 적용된다. */
    fun setStartScreen(screen: StartScreen) {
        repo.startScreen = screen
        _startScreen.value = repo.startScreen
    }

    fun setMonth(monthKey: String) {
        _month.value = monthKey
        repo.calendarMonth = monthKey
    }

    // ------------------------------ 달력 표시 설정 (v1.1.7) ------------------------------

    /** 기념일 일정을 어느 탭·위젯에서 보여 줄지 — 바로 저장하고 두 위젯을 다시 그린다. */
    fun setAnniversaryDisplay(mode: AnniversaryDisplay) {
        updateDisplay { it.copy(anniversary = mode) }
    }

    /** 공휴일·대체공휴일 표시. */
    fun setShowHolidays(on: Boolean) {
        updateDisplay { it.copy(showHolidays = on) }
    }

    /** 24절기 표시. */
    fun setShowSolarTerms(on: Boolean) {
        updateDisplay { it.copy(showSolarTerms = on) }
    }

    /** 달력 주차(`1주차`…) 표시. */
    fun setShowWeekNumbers(on: Boolean) {
        updateDisplay { it.copy(showWeekNumbers = on) }
    }

    private fun updateDisplay(change: (DisplayOptions) -> DisplayOptions) {
        repo.displayOptions = change(_displayOptions.value)
        _displayOptions.value = repo.displayOptions
    }

    fun selectDay(dateKey: String) {
        _selectedDay.value = dateKey
        val monthKey = Dates.monthKey(dateKey)
        if (monthKey.isNotEmpty() && monthKey != _month.value) setMonth(monthKey)
    }

    /** 위젯(미니 달력)에서 날짜를 눌러 앱을 열 때. */
    fun openCalendar(dateKey: String?) {
        _tab.value = AppTab.CALENDAR
        val key = dateKey?.takeIf { Dates.parseDateKey(it) != null } ?: Dates.todayKey()
        selectDay(key)
    }

    fun setFilter(filter: com.calendarmanager.calendar.core.EventFilter) {
        _filter.value = filter
        repo.filter = filter
        _selection.value = emptySet()
    }

    fun setAddKind(kind: EventKind) {
        _addKind.value = kind
        repo.addKind = kind
    }

    fun setPastOpen(open: Boolean) {
        _pastOpen.value = open
        repo.pastOpen = open
    }

    fun openSettings() {
        _showSettings.value = true
    }

    // ------------------------------ 검색 (v1.2.10) ------------------------------

    /** 헤더의 돋보기 — 검색 화면을 연다(일괄 선택은 접는다). */
    fun openSearch() {
        _selection.value = emptySet()
        _searchOpen.value = true
    }

    /** 검색 화면을 닫고 검색어를 비운다. */
    fun closeSearch() {
        _searchOpen.value = false
        _searchQuery.value = ""
    }

    fun setSearchQuery(text: String) {
        _searchQuery.value = text
    }

    fun clearSearchQuery() {
        _searchQuery.value = ""
    }

    /**
     * 검색 결과 한 건을 눌렀을 때 — **그 날짜의 달력**으로 이동한다(v1.2.10).
     *
     * 검색을 닫고 달력 탭으로 바꾼 뒤,[selectDay] 로 달·날짜를 맞추고 [SearchJump] 를 남긴다.
     * 달력 화면은 이 값을 보고 그 날 일정 목록으로 스크롤해 해당 일정을 잠깐 강조한다.
     */
    fun openSearchResult(event: Event) {
        _searchOpen.value = false
        _searchQuery.value = ""
        _showSettings.value = false
        _selection.value = emptySet()
        _tab.value = AppTab.CALENDAR
        selectDay(event.date)
        _searchJump.value = SearchJump(event.id, event.date, System.currentTimeMillis())
    }

    /** 달력이 강조를 마쳤을 때 지운다 — 그 사이 새로 누른 결과가 있으면 그대로 둔다. */
    fun clearSearchJump(at: Long) {
        if (_searchJump.value?.at == at) _searchJump.value = null
    }

    fun closeSettings() {
        _showSettings.value = false
    }

    fun clearNotice() {
        _notice.value = null
    }

    fun notice(text: String) {
        _notice.value = text
    }

    // ------------------------------ 일정 ------------------------------

    fun startAdd(dateKey: String = Dates.todayKey(), kind: EventKind? = null) {
        // 지운 분류를 가리키고 있으면 `개인` 으로 안전하게 시작한다.
        val wanted = kind ?: _filter.value.kind ?: _addKind.value
        val k = if (Categories.find(repo.categories.value, wanted.wire) != null) {
            wanted
        } else {
            EventKind(Categories.PERSONAL)
        }
        _adding.value = AddRequest(dateKey, k)
        _addKind.value = k
        repo.addKind = k
    }

    fun cancelAdd() {
        _adding.value = null
    }

    fun add(fields: EventFields, repeat: RepeatSpec): Event? {
        val event = repo.add(fields, repeat) ?: run {
            _notice.value = "제목과 날짜를 확인해 주세요."
            return null
        }
        // 기기에 두던 옛 알람 설정도 문서의 알림에 맞춰 둔다(없음이면 지운다).
        repo.setAlarm(event.id, Reminders.setting(event.reminder))
        _adding.value = null
        _addKind.value = event.kind
        repo.addKind = event.kind
        if (_filter.value != com.calendarmanager.calendar.core.EventFilter.ALL && _filter.value.kind != event.kind) {
            // 기념일 표시 설정으로 지금 탭에 안 보이는 분류로 바꿨을 때만 필터를 따라 옮긴다.
            if (!DisplayRules.accepts(event.kind, _filter.value, _displayOptions.value.anniversary)) {
                setFilter(com.calendarmanager.calendar.core.EventFilter.of(event.kind))
            }
        }
        val seriesN = if (event.rrule.isNotEmpty()) Series.members(repo.events.value, event.id).size else 1
        val category = categoryName(event.kind)
        _notice.value = "$category 일정으로 추가했어요" + if (seriesN > 1) " · 🔁 반복 $seriesN 회" else ""
        // v1.2.19 — **등록한 탭 그대로**: 달력에서 등록하면 그 일정의 날짜가 고른 날로 보이는 달력 그대로,
        // 목록에서 등록하면 목록 그대로 둔다. (예전에는 여기서 무조건 목록 탭으로 옮겨 갔다)
        if (_tab.value == AppTab.CALENDAR) selectDay(event.date)
        return event
    }

    /** 분류 이름 — 모르는 분류는 id 그대로 보여 준다. */
    fun categoryName(kind: EventKind): String = Categories.nameOf(repo.categories.value, kind)

    fun categoryOf(kind: EventKind): EventCategory = Categories.resolve(repo.categories.value, kind.wire)

    fun startEdit(id: String) {
        val clicked = repo.eventById(id) ?: run {
            _notice.value = "일정을 찾지 못했어요."
            return
        }
        val master = repo.seriesMasterOf(id)
        // 반복 회차(머리가 따로 있는 localSeries)를 누르면 `이 회차만 / 시리즈 전체` 부터 고른다.
        if (clicked.localSeries && master != null && master.id != clicked.id) {
            _editPrompt.value = clicked
            return
        }
        _editingSingle.value = false
        _editingId.value = master?.id ?: clicked.id
    }

    /** 회차 선택 창 — `이 회차만 수정`: 그 회차 하나만 단일 일정으로 분리해 고친다. */
    fun chooseEditSingle() {
        val clicked = _editPrompt.value ?: return
        _editPrompt.value = null
        _editingSingle.value = true
        _editingId.value = clicked.id
    }

    /** 회차 선택 창 — `시리즈 전체 수정`: 머리 일정을 연다. */
    fun chooseEditSeries() {
        val clicked = _editPrompt.value ?: return
        _editPrompt.value = null
        _editingSingle.value = false
        _editingId.value = repo.seriesMasterOf(clicked.id)?.id ?: clicked.id
    }

    /** 회차 선택 창에서 취소. */
    fun cancelEditPrompt() {
        _editPrompt.value = null
    }

    fun cancelEdit() {
        _editingId.value = null
        _editingSingle.value = false
        _editPrompt.value = null
    }

    /** 이 일정을 `이 회차만` 다룰 수 있는가(머리 또는 로컬 회차). */
    fun canSingleScope(id: String): Boolean = repo.canSingleScope(id)

    /**
     * 수정 시트 저장 — 모드에 따라 갈라진다.
     * - `이 회차만 수정`: 머리 `exdates` 에 원래 날짜를 넣고 새 단일 일정으로 분리([CalendarRepository.updateOccurrence]).
     * - 그 밖: 기존대로 [CalendarRepository.update].
     */
    fun saveEditing(fields: EventFields, repeat: RepeatSpec?): Boolean {
        val id = _editingId.value ?: return false
        val single = _editingSingle.value && repo.canSingleScope(id)
        val beforeKind = repo.eventById(id)?.kind
        val updated = if (single) repo.updateOccurrence(id, fields) else repo.update(id, fields, repeat)
        if (updated == null) {
            _notice.value = "저장하지 못했어요. 내용을 확인해 주세요."
            return false
        }
        repo.setAlarm(if (single) updated.id else id, Reminders.setting(updated.reminder))
        _editingId.value = null
        _editingSingle.value = false
        _notice.value = if (single) "이 회차만 수정했어요" else "일정을 저장했어요"
        if (beforeKind != null && beforeKind != updated.kind &&
            _filter.value != com.calendarmanager.calendar.core.EventFilter.ALL &&
            !DisplayRules.accepts(updated.kind, _filter.value, _displayOptions.value.anniversary)
        ) {
            // 필터 때문에 사라진 것처럼 보이지 않게 전체로 되돌린다
            setFilter(com.calendarmanager.calendar.core.EventFilter.ALL)
        }
        return true
    }

    fun update(id: String, fields: EventFields, repeat: RepeatSpec?): Boolean {
        val beforeKind = repo.eventById(id)?.kind
        val updated = repo.update(id, fields, repeat)
        if (updated == null) {
            _notice.value = "저장하지 못했어요. 내용을 확인해 주세요."
            return false
        }
        repo.setAlarm(id, Reminders.setting(updated.reminder))
        _editingId.value = null
        _notice.value = "일정을 저장했어요"
        if (beforeKind != null && beforeKind != updated.kind &&
            _filter.value != com.calendarmanager.calendar.core.EventFilter.ALL &&
            !DisplayRules.accepts(updated.kind, _filter.value, _displayOptions.value.anniversary)
        ) {
            // 필터 때문에 사라진 것처럼 보이지 않게 전체로 되돌린다
            setFilter(com.calendarmanager.calendar.core.EventFilter.ALL)
        }
        return true
    }

    fun delete(id: String): DeletedEvents? {
        val deleted = repo.deleteEvent(id) ?: run {
            _notice.value = "일정을 찾지 못했어요."
            return null
        }
        _editingId.value = null
        _editingSingle.value = false
        _selection.value = emptySet()
        _notice.value = if (deleted.count > 1) "반복 일정 ${deleted.count}회를 지웠어요" else "일정을 지웠어요"
        return deleted
    }

    /** `이 회차만 삭제` — 머리 `exdates` 에 그 날짜를 넣고 그 회차만 뺀다. */
    fun deleteOccurrence(id: String): DeletedEvents? {
        val deleted = repo.deleteOccurrence(id) ?: run {
            _notice.value = "이 회차만 지울 수 없는 일정이에요."
            return null
        }
        _editingId.value = null
        _editingSingle.value = false
        _selection.value = emptySet()
        _notice.value = when {
            deleted.occurrenceOnly -> "이 회차만 지웠어요"
            deleted.count > 1 -> "반복 일정 ${deleted.count}회를 지웠어요"
            else -> "일정을 지웠어요"
        }
        return deleted
    }

    fun restore(deleted: DeletedEvents) {
        repo.restoreEvents(deleted)
        _notice.value = "일정을 되살렸어요"
    }

    fun toggleDone(id: String) {
        repo.toggleDone(id)
    }

    fun eventById(id: String): Event? = repo.eventById(id)

    fun editTarget(id: String, single: Boolean = false): Event? = repo.editTarget(id, single)

    // ------------------------------ JSON 백업 (v1.2.13) ------------------------------

    /** 설정 → 백업 내보내기에 쓸 JSON 글. */
    fun backupJson(): String = repo.exportBackup()

    /** 설정 → 백업 가져오기 — 없는 일정·분류만 더한다(기존 데이터는 덮어쓰지 않는다). */
    fun importBackup(text: String) {
        val result = repo.importBackup(text)
        _notice.value = when {
            result == null -> "백업 파일을 읽지 못했어요. 일정관리 백업 JSON인지 확인해 주세요."
            !result.changed -> "가져올 새 일정·분류가 없어요" +
                if (result.skippedEvents > 0) " (이미 있는 ${result.skippedEvents}건은 그대로 두었어요)" else ""
            else -> "백업에서 일정 ${result.addedEvents}건" +
                (if (result.addedCategories > 0) " · 분류 ${result.addedCategories}개" else "") +
                "를 가져왔어요" +
                (if (result.skippedEvents > 0) " (이미 있던 ${result.skippedEvents}건은 유지)" else "")
        }
    }

    // ------------------------------ 알람 ------------------------------

    /** 수정 시트를 열 때 보여 줄 알림(분). 반복 일정은 머리 값으로 본다. */
    fun reminderFor(id: String): Int = repo.reminderFor(id)

    // ------------------------------ 위젯 스타일 ------------------------------

    fun setWidgetStyle(style: WidgetStyle) {
        repo.widgetStyle = style
        _widgetStyle.value = repo.widgetStyle
    }

    // ------------------------------ 잠금화면 배경 (v1.2.20) ------------------------------

    /** 설정을 바꿔 저장하고, 자동 업데이트가 켜져 있으면 잠금화면 배경을 다시 그린다(저장소가 처리). */
    fun setLockscreenSettings(settings: LockscreenSettings) {
        repo.lockscreenSettings = settings
        _lockscreenSettings.value = repo.lockscreenSettings
    }

    /** `지금 적용하기` — 지금 문서·설정으로 잠금화면 배경을 바로 적용하고 결과 문구를 돌려준다. */
    suspend fun applyLockscreenNow(): String = repo.applyLockscreenNow()

    // ------------------------------ 분류 관리 ------------------------------

    /** 분류 더하기 — 성공하면 안내 문구, 실패하면 null. */
    fun addCategory(name: String, emoji: String, color: CategoryColor): String? {
        val created = repo.addCategory(name, emoji, color) ?: run {
            _notice.value = when {
                Categories.cleanName(name).isEmpty() -> "분류 이름을 적어 주세요."
                Categories.isDuplicate(name, Categories.live(repo.categories.value)) -> "같은 이름의 분류가 이미 있어요."
                else -> "분류는 ${Categories.MAX_CUSTOM}개까지 만들 수 있어요."
            }
            return null
        }
        val label = created.label()
        _notice.value = "‘$label’ 분류를 더했어요"
        return label
    }

    /** 분류 이름·이모지·색 고치기 — 성공하면 안내 문구. */
    fun updateCategory(id: String, name: String, emoji: String, color: CategoryColor): String? {
        val ok = repo.updateCategory(id, name, emoji, color)
        if (!ok) {
            _notice.value = when {
                Categories.cleanName(name).isEmpty() -> "분류 이름을 적어 주세요."
                Categories.isDuplicate(name, Categories.live(repo.categories.value), exceptId = id) ->
                    "같은 이름의 분류가 이미 있어요."
                else -> "분류를 고치지 못했어요."
            }
            return null
        }
        val label = Categories.resolve(repo.categories.value, id).label()
        _notice.value = "‘$label’ 분류를 고쳤어요"
        return label
    }

    /**
     * 분류 탭 순서를 [orderedIds] 순서로 바꾼다(기본 세 분류는 앞에 고정).
     * 바뀌면 안내를 띄우고 true, 이미 그 순서면 false.
     */
    fun reorderCategories(orderedIds: List<String>): Boolean {
        if (!repo.reorderCategories(orderedIds)) return false
        _notice.value = "분류 순서를 바꿨어요"
        return true
    }

    /**
     * 분류 한 칸 옮기기 — [delta] 가 -1 이면 위로, +1 이면 아래로.
     * 기본 세 분류는 탭 맨 앞에 고정이라 서로 자리를 바꾸지 않는다.
     */
    fun moveCategory(id: String, delta: Int): Boolean {
        val ids = Categories.live(repo.categories.value).map { it.id }.toMutableList()
        val index = ids.indexOf(id)
        if (index < 0) return false
        val target = index + delta
        if (target !in ids.indices) return false
        if (Categories.isBuiltIn(id) || Categories.isBuiltIn(ids[target])) return false
        val moved = ids[index]
        ids[index] = ids[target]
        ids[target] = moved
        return reorderCategories(ids)
    }

    /** 분류 지우기 — 그 분류의 일정은 `개인` 으로 옮겨진다(지워지지 않는다). */
    fun deleteCategory(id: String): Boolean {
        val deleted = repo.deleteCategory(id) ?: run {
            _notice.value = "분류를 지우지 못했어요. 기본 분류는 지울 수 없어요."
            return false
        }
        // 그 분류를 보던 필터·기본 분류는 `전체`/`개인` 으로 돌려놓는다.
        if (_filter.value.id == id) setFilter(com.calendarmanager.calendar.core.EventFilter.ALL)
        if (_addKind.value.wire == id) setAddKind(EventKind(Categories.PERSONAL))
        _notice.value = if (deleted.moved > 0) {
            "‘${deleted.name}’ 분류를 지웠어요 · 일정 ${deleted.moved}건은 ‘개인’으로 옮겼어요"
        } else {
            "‘${deleted.name}’ 분류를 지웠어요"
        }
        return true
    }

    // ------------------------------ 일괄 선택 ------------------------------

    fun beginSelection(id: String) {
        _selection.value = setOf(id)
    }

    fun toggleSelection(id: String) {
        _selection.update { current ->
            if (current.contains(id)) current - id else current + id
        }
    }

    fun selectAll(ids: Collection<String>) {
        _selection.value = ids.toSet()
    }

    fun clearSelection() {
        _selection.value = emptySet()
    }

    fun bulkKind(kind: EventKind): Series.BulkKindPlan? {
        val ids = _selection.value
        if (ids.isEmpty()) return null
        val name = categoryName(kind)
        val plan = repo.bulkKind(ids, kind) ?: run {
            _notice.value = "이미 모두 $name 일정이에요."
            _selection.value = emptySet()
            return null
        }
        _notice.value = if (plan.unchanged > 0) {
            "${plan.changedIds.size}건을 $name 로 바꿨어요 (이미 $name ${plan.unchanged}건)"
        } else {
            "${plan.changedIds.size}건을 $name 로 바꿨어요"
        }
        _selection.value = emptySet()
        return plan
    }

    fun deleteSelected(): Int {
        val ids = _selection.value.toList()
        if (ids.isEmpty()) return 0
        var removedCount = 0
        for (id in ids) {
            val deleted = repo.deleteEvent(id) ?: continue
            removedCount += deleted.count
        }
        _selection.value = emptySet()
        _notice.value = if (removedCount == 0) "지울 일정을 찾지 못했어요." else "일정 ${removedCount}건을 지웠어요"
        return removedCount
    }

    // ------------------------------ 동기화 ------------------------------

    /** v1.2.14 — 실시간 연결 상태(설정 화면에 보여 준다). */
    val realtime: StateFlow<RealtimeState> = repo.realtime

    /** 앱이 화면에 보이는 동안 부른다 — 실시간 구독을 연다. */
    fun startRealtime() = repo.startRealtime()

    /** 화면에서 벗어날 때 부른다 — 구독을 닫는다. */
    fun stopRealtime() = repo.stopRealtime()

    fun autoSync() = repo.autoSync()

    fun syncNow() = repo.syncNow()

    fun signIn(email: String, password: String) {
        viewModelScope.launch { repo.signIn(email, password) }
    }

    fun signUp(email: String, password: String) {
        viewModelScope.launch { repo.signUp(email, password) }
    }

    fun signOut() = repo.signOut()

    fun refreshWidgets() = repo.refreshWidgets()

    // ------------------------------ 구글 캘린더 ------------------------------

    fun setGcalClientId(clientId: String) = repo.setGcalClientId(clientId)

    fun connectGcalServer() {
        viewModelScope.launch {
            val message = repo.connectServer()
            if (message != null) _notice.value = message
        }
    }

    /**
     * 설정의 `구글 캘린더 연결` 버튼(v1.2.6) — 클라이언트 ID 를 넣지 않아도 한 번에 연결한다.
     *
     * ① 서버(`gcal-token`)에 저장된 승인이 있으면(일정수첩 웹에서 연결) 구글 창 없이 그대로 잇는다.
     * ② 없으면 내장 기본 클라이언트 ID([GcalClientId.DEFAULT])로 브라우저 승인을 연다.
     */
    fun connectGcal(onOpen: (String) -> Unit, onError: (String) -> Unit) {
        viewModelScope.launch {
            val message = repo.connectServer()
            if (repo.isGcalConnected()) {
                if (message != null) _notice.value = message
                return@launch
            }
            val start = repo.startBrowserConnect()
            if (start.error.isNotEmpty()) {
                // 클라우드 로그인처럼 먼저 해야 할 일이 있으면 그 안내를 보여 준다.
                if (message != null) _notice.value = message else onError(start.error)
            } else {
                onOpen(start.url)
            }
        }
    }

    /** 브라우저를 연다 — 성공하면 URL, 실패하면 안내 문구. */
    fun startGcalBrowser(onOpen: (String) -> Unit, onError: (String) -> Unit) {
        val start = repo.startBrowserConnect()
        if (start.error.isNotEmpty()) onError(start.error) else onOpen(start.url)
    }

    fun syncGcalNow() = repo.syncGcalNow()

    fun disconnectGcal() {
        viewModelScope.launch {
            repo.disconnectGcal()?.let { _notice.value = it }
        }
    }

    fun clearGcalQueue() {
        val n = repo.clearGcalQueue()
        _notice.value = if (n > 0) "대기열에서 $n 건을 비웠어요" else "비울 항목이 없어요"
    }

    fun gcalMessage(text: String) {
        _notice.value = text
    }

    /** 설정의 `🧹 중복 일정 정리` — 지금 찾은 중복 계획(미리보기용, 데이터는 그대로). */
    fun duplicatePlan(): Gcal.DuplicatePlan = repo.duplicatePlan()

    /** 미리보기에서 확인을 눌렀을 때만 부른다 — 사본을 지우고 구글 사본도 정리 대기열에 넣는다. */
    fun cleanDuplicates(): DuplicateCleanup {
        val result = repo.cleanDuplicates()
        _notice.value = when {
            result.removed == 0 -> "정리할 중복 일정이 없어요"
            result.googleGids > 0 -> "중복 일정 ${result.removed}건을 정리했어요 · 구글 사본 ${result.googleGids}건도 지웁니다"
            else -> "중복 일정 ${result.removed}건을 정리했어요"
        }
        return result
    }

    class Factory(private val repo: CalendarRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(CalendarViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return CalendarViewModel(repo) as T
        }
    }
}
