package com.calendarmanager.calendar.data

import android.annotation.SuppressLint
import android.content.Context
import com.calendarmanager.calendar.core.AlarmSetting
import com.calendarmanager.calendar.core.AnniversaryDisplay
import com.calendarmanager.calendar.core.Dates
import com.calendarmanager.calendar.core.DisplayOptions
import com.calendarmanager.calendar.core.EventDocument
import com.calendarmanager.calendar.core.EventFilter
import com.calendarmanager.calendar.core.EventKind
import com.calendarmanager.calendar.core.Events
import com.calendarmanager.calendar.core.LockscreenSettings
import com.calendarmanager.calendar.core.StartScreen
import com.calendarmanager.calendar.core.WidgetStyle
import com.calendarmanager.calendar.core.WidgetTabs
import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue

/**
 * 앱 전용 저장소(SharedPreferences).
 *
 * - `doc.v1`              : 로그인하지 않은 상태(이 기기)의 문서
 * - `doc.v1.{userId}`     : 그 계정으로 마지막에 받은/올린 문서
 * - `active_user.v1`      : 지금 화면이 보여 주는 문서의 계정(없으면 기기 문서)
 * - `session.v1`          : Supabase 로그인 세션(토큰·사용자·마지막 동기화 시각)
 * - `calendar_session`    : 위와 같은 내용을 다른 파일에(기기 백업에서 빠지도록)
 * - `calendar_gcal`       : 구글 캘린더 연결 상태·대기열·기기 토큰
 * - `alarms.v1`           : 일정 id 별 알람 설정(문서 스키마를 건드리지 않는다)
 * - `widget_style.v1`     : 위젯 배경 투명도·테마·글자색
 * - `start_screen.v1`     : 일반 실행 때 처음 열릴 화면(목록/달력) — v1.1.5
 * - `anniversary_display.v1` / `show_holidays.v1` / `show_solar_terms.v1` / `show_week_numbers.v1`
 *                          : 달력 표시 설정(기념일 일정·공휴일·24절기·주차) — v1.1.7
 * - `alarm_scheduled.v1`  : 지금 걸어 둔 알람(PendingIntent 요청 번호) — 다시 계획할 때 취소용
 *
 * 위젯은 앱 프로세스가 떠 있지 않아도 이 저장소를 직접 읽어 그린다.
 */
class CalendarPrefs(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)
    private val sessionPrefs = context.applicationContext.getSharedPreferences(SESSION_NAME, Context.MODE_PRIVATE)
    private val gcalPrefs = context.applicationContext.getSharedPreferences(GCAL_NAME, Context.MODE_PRIVATE)

    // ------------------------------ 문서 ------------------------------

    fun activeUserId(): String? = prefs.getString(KEY_ACTIVE_USER, null)?.takeIf { it.isNotBlank() }

    fun setActiveUserId(userId: String?) {
        prefs.edit().apply {
            if (userId.isNullOrBlank()) remove(KEY_ACTIVE_USER) else putString(KEY_ACTIVE_USER, userId)
        }.apply()
    }

    private fun docKey(userId: String?): String = if (userId.isNullOrBlank()) KEY_DOC else "$KEY_DOC.$userId"

    fun loadDoc(): JsonValue.Obj = loadDocFor(activeUserId()) ?: EventDocument.empty(Events.nowIso())

    fun hasDocFor(userId: String?): Boolean = prefs.getString(docKey(userId), null) != null

    fun loadDocFor(userId: String?): JsonValue.Obj? =
        Json.parseObjectOrNull(prefs.getString(docKey(userId), null))

    /** 지금 활성 계정의 문서로 저장한다. */
    @SuppressLint("ApplySharedPref")
    fun saveDoc(doc: JsonValue.Obj) = saveDocFor(activeUserId(), doc)

    /**
     * 문서는 위젯이 곧바로 읽으므로 확실히 기록될 때까지 기다린다(commit).
     * 앱 전용 저장소의 작은 JSON 한 장이라 지연이 무시할 만하다.
     */
    @SuppressLint("ApplySharedPref")
    fun saveDocFor(userId: String?, doc: JsonValue.Obj) {
        prefs.edit().putString(docKey(userId), Json.encode(doc)).commit()
    }

    // ------------------------------ 세션 ------------------------------

    fun loadSession(): AuthSession? =
        AuthSession.fromJson(Json.parseObjectOrNull(sessionPrefs.getString(KEY_SESSION, null)))

    fun saveSession(session: AuthSession) {
        sessionPrefs.edit().putString(KEY_SESSION, Json.encode(session.toJson())).apply()
    }

    fun clearSession() {
        sessionPrefs.edit().remove(KEY_SESSION).apply()
    }

    // ------------------------------ 화면 설정 ------------------------------

    var filter: EventFilter
        get() = EventFilter.of(prefs.getString(KEY_FILTER, null))
        set(value) = prefs.edit().putString(KEY_FILTER, value.wire).apply()

    /** `+` 로 새 일정을 만들 때의 기본 구분. */
    var addKind: EventKind
        get() = EventKind.of(prefs.getString(KEY_ADD_KIND, null))
        set(value) = prefs.edit().putString(KEY_ADD_KIND, value.wire).apply()

    /** 목록 탭 `지난 일정` 펼침 상태 — 체크·수정 후에도 유지한다. */
    var pastOpen: Boolean
        get() = prefs.getBoolean(KEY_PAST_OPEN, false)
        set(value) = prefs.edit().putBoolean(KEY_PAST_OPEN, value).apply()

    /**
     * 앱을 일반 실행했을 때 처음 열릴 화면(목록/달력) — v1.1.5.
     * 저장된 값이 없거나 알 수 없으면 v1.1.4 와 같은 첫 화면(목록)이다.
     */
    var startScreen: StartScreen
        get() = StartScreen.of(prefs.getString(KEY_START_SCREEN, null))
        set(value) = prefs.edit().putString(KEY_START_SCREEN, value.wire).apply()

    /** 달력 탭에서 보던 달(`yyyy-MM`). */
    var calendarMonth: String?
        get() = prefs.getString(KEY_CAL_MONTH, null)?.takeIf { Regex("^\\d{4}-\\d{2}$").matches(it) }
        set(value) = prefs.edit().apply {
            if (value.isNullOrBlank()) remove(KEY_CAL_MONTH) else putString(KEY_CAL_MONTH, value)
        }.apply()

    /** 위젯마다 보던 달(이전/다음 달 버튼). */
    fun widgetMonth(appWidgetId: Int): String? =
        prefs.getString("$KEY_WIDGET_MONTH.$appWidgetId", null)?.takeIf { Regex("^\\d{4}-\\d{2}$").matches(it) }

    fun setWidgetMonth(appWidgetId: Int, monthKey: String) {
        // 바로 이어서 위젯을 다시 그리므로 동기 저장(commit)으로 확정한다.
        @SuppressLint("ApplySharedPref")
        prefs.edit().putString("$KEY_WIDGET_MONTH.$appWidgetId", monthKey).commit()
    }

    fun removeWidget(appWidgetId: Int) {
        prefs.edit().remove("$KEY_WIDGET_MONTH.$appWidgetId").apply()
    }

    /**
     * 위젯마다 기억하는 분류 탭(전체/업무/…/맞춤 분류).
     * 홈 화면에 위젯을 둘 놓고 하나는 업무, 하나는 개인으로 둘 수 있게 위젯 id 별로 저장한다.
     */
    var widgetTabs: WidgetTabs.State
        get() = WidgetTabs.decode(prefs.getString(KEY_WIDGET_TABS, null))
        set(value) = saveWidgetTabs(value)

    /**
     * 위젯 탭 선택 저장 — 탭 클릭 방송 안에서 곧바로 다시 읽어 그리므로 **동기 저장(commit)**.
     * (비동기 `apply()` 로는 같은 순간의 위젯 리시버가 예전 값을 읽을 수 있다.)
     */
    @SuppressLint("ApplySharedPref")
    fun saveWidgetTabs(state: WidgetTabs.State) {
        prefs.edit().putString(KEY_WIDGET_TABS, WidgetTabs.encode(state)).commit()
    }

    // ------------------------------ 달력 표시 설정 (v1.1.7) ------------------------------

    /**
     * 기념일 일정 표시 · 공휴일 · 24절기 · 주차 표시.
     * 앱 화면과 위젯이 함께 읽고, 바꾸면 두 위젯을 바로 다시 그린다(설정 화면·Repository).
     */
    var displayOptions: DisplayOptions
        get() = DisplayOptions(
            anniversary = AnniversaryDisplay.of(prefs.getString(KEY_ANNIVERSARY_DISPLAY, null)),
            showHolidays = prefs.getBoolean(KEY_SHOW_HOLIDAYS, true),
            showSolarTerms = prefs.getBoolean(KEY_SHOW_SOLAR_TERMS, true),
            showWeekNumbers = prefs.getBoolean(KEY_SHOW_WEEK_NUMBERS, true),
        )
        set(value) {
            prefs.edit()
                .putString(KEY_ANNIVERSARY_DISPLAY, value.anniversary.wire)
                .putBoolean(KEY_SHOW_HOLIDAYS, value.showHolidays)
                .putBoolean(KEY_SHOW_SOLAR_TERMS, value.showSolarTerms)
                .putBoolean(KEY_SHOW_WEEK_NUMBERS, value.showWeekNumbers)
                .apply()
        }

    // ------------------------------ 잠금화면 배경 (v1.2.20) ------------------------------

    /**
     * 잠금화면 배경 설정 — 자동 업데이트·카드 2 모드·위쪽 시계 여백·카드 진하기·배경·카드 4종 토글.
     * 클라우드 문서가 아니라 이 기기의 앱 전용 저장소(`lockscreen.v1`)에만 둔다.
     */
    var lockscreenSettings: LockscreenSettings
        get() = LockscreenSettings.decode(prefs.getString(KEY_LOCKSCREEN, null))
        set(value) = prefs.edit().putString(KEY_LOCKSCREEN, value.normalized().encode()).apply()

    // ------------------------------ 위젯 스타일 ------------------------------

    /** 두 위젯이 함께 쓰는 배경 투명도·테마·글자색. */
    var widgetStyle: WidgetStyle
        get() = WidgetStyle.decode(prefs.getString(KEY_WIDGET_STYLE, null))
        set(value) = prefs.edit().putString(KEY_WIDGET_STYLE, value.encode()).apply()

    // ------------------------------ 알람 ------------------------------

    /** 일정 id 별 알람 설정(설정하지 않은 일정은 없다). */
    fun loadAlarms(): Map<String, AlarmSetting> {
        val raw = Json.parseObjectOrNull(prefs.getString(KEY_ALARMS, null)) ?: return emptyMap()
        val out = LinkedHashMap<String, AlarmSetting>()
        for ((id, value) in raw.entries) {
            val text = (value as? JsonValue.Str)?.value ?: continue
            val setting = AlarmSetting.decode(text)
            if (id.isNotBlank() && setting.enabled) out[id] = setting
        }
        return out
    }

    fun alarmFor(eventId: String): AlarmSetting = loadAlarms()[eventId] ?: AlarmSetting.OFF

    fun setAlarm(eventId: String, setting: AlarmSetting) {
        if (eventId.isBlank()) return
        val current = loadAlarms().toMutableMap()
        if (setting.enabled) current[eventId] = setting else current.remove(eventId)
        saveAlarms(current)
    }

    /** 지운 일정의 알람 설정을 함께 지운다. */
    fun removeAlarms(eventIds: Collection<String>) {
        if (eventIds.isEmpty()) return
        val current = loadAlarms().toMutableMap()
        var changed = false
        for (id in eventIds) if (current.remove(id) != null) changed = true
        if (changed) saveAlarms(current)
    }

    private fun saveAlarms(alarms: Map<String, AlarmSetting>) {
        val obj = JsonValue.Obj()
        for ((id, setting) in alarms) {
            if (id.isBlank() || !setting.enabled) continue
            obj.put(id, JsonValue.Str(setting.encode()))
        }
        // 위젯이 프로세스 밖에서 읽지는 않지만, 알람은 즉시 반영되어야 하므로 commit.
        @SuppressLint("ApplySharedPref")
        prefs.edit().putString(KEY_ALARMS, Json.encode(obj)).commit()
    }

    /** 지금 AlarmManager 에 걸어 둔 알람의 요청 번호. */
    fun scheduledAlarmCodes(): List<Int> {
        val arr = Json.parseObjectOrNull(prefs.getString(KEY_ALARM_SCHEDULED, null))?.arr("codes") ?: return emptyList()
        val out = ArrayList<Int>(arr.items.size)
        for (item in arr.items) {
            val n = (item as? JsonValue.Num)?.long ?: continue
            out.add(n.toInt())
        }
        return out
    }

    fun setScheduledAlarmCodes(codes: List<Int>) {
        val arr = JsonValue.Arr()
        for (code in codes) arr.add(JsonValue.Num(code.toString()))
        val obj = JsonValue.Obj.of("codes" to arr)
        prefs.edit().putString(KEY_ALARM_SCHEDULED, Json.encode(obj)).apply()
    }

    // ------------------------------ 구글 캘린더 ------------------------------

    fun loadGcal(): GcalSettings {
        val raw = Json.parseObjectOrNull(gcalPrefs.getString(KEY_GCAL, null)) ?: JsonValue.Obj()
        return GcalSettings(
            clientId = raw.string("clientId").orEmpty(),
            connected = (raw["connected"] as? JsonValue.Bool)?.value == true,
            serverToken = (raw["serverToken"] as? JsonValue.Bool)?.value == true,
            serverEmail = raw.string("serverEmail").orEmpty(),
            email = raw.string("email").orEmpty(),
            lastSyncAt = raw.string("lastSyncAt").orEmpty(),
            lastError = raw.string("lastError").orEmpty(),
            pendingDeletes = readList(raw.arr("pendingDeletes")),
            ignoredGids = readIgnoredGids(raw.arr("ignoredGids")),
            dirty = readList(raw.arr("dirty")),
            failed = readFailed(raw.arr("failed")),
            localRefreshToken = raw.string("localRefreshToken").orEmpty(),
            accessToken = raw.string("accessToken").orEmpty(),
            accessExpiresAt = (raw["accessExpiresAt"] as? JsonValue.Num)?.long ?: 0L,
            authVerifier = raw.string("authVerifier").orEmpty(),
            authState = raw.string("authState").orEmpty(),
        )
    }

    fun saveGcal(settings: GcalSettings) {
        val obj = JsonValue.Obj.of(
            "clientId" to JsonValue.Str(settings.clientId),
            "connected" to JsonValue.Bool(settings.connected),
            "serverToken" to JsonValue.Bool(settings.serverToken),
            "serverEmail" to JsonValue.Str(settings.serverEmail),
            "email" to JsonValue.Str(settings.email),
            "lastSyncAt" to JsonValue.Str(settings.lastSyncAt),
            "lastError" to JsonValue.Str(settings.lastError),
            "pendingDeletes" to JsonValue.Arr().also { arr -> settings.pendingDeletes.forEach { arr.add(JsonValue.Str(it)) } },
            "ignoredGids" to JsonValue.Arr().also { arr ->
                settings.ignoredGids.forEach { t ->
                    arr.add(
                        JsonValue.Obj.of(
                            "gid" to JsonValue.Str(t.gid),
                            "until" to JsonValue.Str(t.until),
                        ),
                    )
                }
            },
            "dirty" to JsonValue.Arr().also { arr -> settings.dirty.forEach { arr.add(JsonValue.Str(it)) } },
            "failed" to JsonValue.Arr().also { arr ->
                settings.failed.forEach { f ->
                    arr.add(
                        JsonValue.Obj.of(
                            "id" to JsonValue.Str(f.id),
                            "title" to JsonValue.Str(f.title),
                            "message" to JsonValue.Str(f.message),
                            "permanent" to JsonValue.Bool(f.permanent),
                        ),
                    )
                }
            },
            "localRefreshToken" to JsonValue.Str(settings.localRefreshToken),
            "accessToken" to JsonValue.Str(settings.accessToken),
            "accessExpiresAt" to JsonValue.Num(settings.accessExpiresAt.toString()),
            "authVerifier" to JsonValue.Str(settings.authVerifier),
            "authState" to JsonValue.Str(settings.authState),
        )
        gcalPrefs.edit().putString(KEY_GCAL, Json.encode(obj)).apply()
    }

    fun clearGcal() {
        gcalPrefs.edit().remove(KEY_GCAL).apply()
    }

    private fun readList(arr: JsonValue.Arr?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>()
        for (item in arr.items) {
            val s = (item as? JsonValue.Str)?.value?.trim().orEmpty()
            if (s.isNotEmpty() && !out.contains(s)) out.add(s)
        }
        return out
    }

    private fun readIgnoredGids(arr: JsonValue.Arr?): List<IgnoredGid> {
        if (arr == null) return emptyList()
        val out = ArrayList<IgnoredGid>()
        for (item in arr.items) {
            val obj = item as? JsonValue.Obj ?: continue
            val gid = obj.string("gid").orEmpty().trim()
            if (gid.isEmpty()) continue
            if (out.any { it.gid == gid }) continue
            out.add(IgnoredGid(gid = gid, until = obj.string("until").orEmpty().trim()))
        }
        return out
    }

    private fun readFailed(arr: JsonValue.Arr?): List<GcalFailure> {
        if (arr == null) return emptyList()
        val out = ArrayList<GcalFailure>()
        for (item in arr.items) {
            val obj = item as? JsonValue.Obj ?: continue
            val id = obj.string("id").orEmpty()
            if (id.isEmpty()) continue
            out.add(
                GcalFailure(
                    id = id,
                    title = obj.string("title").orEmpty(),
                    message = obj.string("message").orEmpty(),
                    permanent = (obj["permanent"] as? JsonValue.Bool)?.value == true,
                ),
            )
        }
        return out
    }

    companion object {
        private const val NAME = "calendar_state"
        private const val SESSION_NAME = "calendar_session"
        private const val GCAL_NAME = "calendar_gcal"
        private const val KEY_DOC = "doc.v1"
        private const val KEY_SESSION = "session.v1"
        private const val KEY_ACTIVE_USER = "active_user.v1"
        private const val KEY_FILTER = "filter.v1"
        private const val KEY_ADD_KIND = "add_kind.v1"
        private const val KEY_PAST_OPEN = "past_open.v1"
        private const val KEY_CAL_MONTH = "cal_month.v1"
        private const val KEY_WIDGET_MONTH = "widget_month.v1"
        private const val KEY_WIDGET_TABS = "widget_tabs.v1"
        private const val KEY_WIDGET_STYLE = "widget_style.v1"
        private const val KEY_LOCKSCREEN = "lockscreen.v1"
        private const val KEY_START_SCREEN = "start_screen.v1"
        private const val KEY_ANNIVERSARY_DISPLAY = "anniversary_display.v1"
        private const val KEY_SHOW_HOLIDAYS = "show_holidays.v1"
        private const val KEY_SHOW_SOLAR_TERMS = "show_solar_terms.v1"
        private const val KEY_SHOW_WEEK_NUMBERS = "show_week_numbers.v1"
        private const val KEY_ALARMS = "alarms.v1"
        private const val KEY_ALARM_SCHEDULED = "alarm_scheduled.v1"
        private const val KEY_GCAL = "gcal.v1"
    }
}

/** 구글 캘린더 연결 상태(기기 저장). 비밀 값은 refresh token 하나뿐이며 앱 전용 저장소에만 둔다. */
data class GcalSettings(
    val clientId: String = "",
    val connected: Boolean = false,
    /** 서버(gcal-token)가 refresh token 을 보관하는 연결인가. */
    val serverToken: Boolean = false,
    val serverEmail: String = "",
    val email: String = "",
    val lastSyncAt: String = "",
    val lastError: String = "",
    /** 구글에서 지워야 할 이벤트 id(실패하면 다음 동기화에 다시 시도). */
    val pendingDeletes: List<String> = emptyList(),
    /**
     * 중복 정리로 지운 구글 사본의 id(회차면 부모 시리즈 id) — 삭제가 실패해도 그 사본이 로컬로
     * 다시 들어오지 않게 하는 tombstone. [until] 이 지나면 스스로 풀린다.
     */
    val ignoredGids: List<IgnoredGid> = emptyList(),
    /** 이 기기에서 고쳐 구글에 올릴 일정 id. */
    val dirty: List<String> = emptyList(),
    /** 올리지 못한 일정(설정 화면에 사유와 함께 보여 준다). */
    val failed: List<GcalFailure> = emptyList(),
    /** 기기에서 직접 연결한 경우의 구글 refresh token(앱 전용 저장소). */
    val localRefreshToken: String = "",
    val accessToken: String = "",
    val accessExpiresAt: Long = 0L,
    val authVerifier: String = "",
    val authState: String = "",
) {
    val mode: GcalMode
        get() = when {
            localRefreshToken.isNotEmpty() -> GcalMode.DEVICE
            serverToken -> GcalMode.SERVER
            else -> GcalMode.OFF
        }

    fun withDirty(id: String): GcalSettings = if (id.isEmpty() || dirty.contains(id)) this else copy(dirty = dirty + id)

    fun withoutDirty(id: String): GcalSettings = copy(dirty = dirty.filterNot { it == id })

    fun withPendingDelete(gid: String): GcalSettings =
        if (gid.isEmpty() || pendingDeletes.contains(gid)) this else copy(pendingDeletes = pendingDeletes + gid)

    /** 지운 구글 사본의 id 를 기간 한정 tombstone 으로 남긴다. */
    fun withIgnoredGids(gids: Collection<String>, todayKey: String, days: Int = TOMBSTONE_DAYS): GcalSettings {
        val wanted = gids.filter { it.isNotEmpty() }.distinct()
        if (wanted.isEmpty()) return this
        val until = Dates.addDays(todayKey, days)
        val living = ignoredGids.filter { it.until >= todayKey && !wanted.contains(it.gid) }
        return copy(ignoredGids = (living + wanted.map { IgnoredGid(it, until) }).takeLast(MAX_IGNORED_GIDS))
    }

    /** 아직 유효한 tombstone 의 id 집합(오늘 기준). */
    fun liveIgnoredGids(todayKey: String): Set<String> =
        ignoredGids.filter { it.until >= todayKey }.mapTo(HashSet()) { it.gid }

    companion object {
        /** tombstone 유지 기간 — 구글에서 받아오는 범위(지난 60일~앞으로 366일)보다 길게 둔다. */
        const val TOMBSTONE_DAYS = 420
        const val MAX_IGNORED_GIDS = 2000
    }
}

/** tombstone 한 건 — [gid] 를 [until](yyyy-MM-dd) 까지 다시 받아오지 않는다. */
data class IgnoredGid(val gid: String, val until: String)

enum class GcalMode { OFF, SERVER, DEVICE }

data class GcalFailure(
    val id: String,
    val title: String,
    val message: String,
    /** 다시 시도해도 안 되는 오류(4xx). */
    val permanent: Boolean,
)
