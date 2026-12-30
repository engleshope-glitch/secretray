package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.JsonValue
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TreeSet
import kotlin.random.Random

/**
 * 일정 분류 키 — 기본 세 분류(업무/개인/기념일)와 사용자가 만든 분류(`cat_...`)를 함께 담는 값 타입.
 *
 * 저장 문서의 `kind` 문자열이 그대로 [wire] 다. 모르는 id(다른 기기·웹이 만든 분류)도 버리지 않고
 * 그대로 담아, 화면에서는 [Categories.resolve] 가 이름·색을 붙여 보여 준다.
 */
data class EventKind(val wire: String) {

    /** 기본 제공 분류(`업무`·`개인`·`기념일`)인가. */
    val isBuiltIn: Boolean get() = Categories.isBuiltIn(wire)

    /**
     * 같은 날 여러 일정을 놓을 때의 순서: 업무 → 개인 → 기념일 → 사용자가 만든 분류.
     * (웹 `sCalendarItemOrder` 와 같다 — 모르는 분류는 맨 뒤.)
     */
    val rank: Int get() = when (wire) {
        Categories.WORK -> 0
        Categories.PERSONAL -> 1
        Categories.ANNIVERSARY -> 2
        else -> 3
    }

    companion object {
        val WORK = EventKind(Categories.WORK)
        val PERSONAL = EventKind(Categories.PERSONAL)
        val ANNIVERSARY = EventKind(Categories.ANNIVERSARY)

        /** 저장된 값 → 분류. 비었거나 쓸 수 없는 값이면 업무(웹 `sNormalizeEventKind` 와 같은 기본값). */
        fun of(raw: String?): EventKind {
            val cleaned = Categories.cleanId(raw) ?: return WORK
            return EventKind(cleaned)
        }
    }
}

/**
 * 목록·달력·위젯 위의 분류 필터 — 빈 id 면 `전체`, 그 밖에는 그 분류 하나.
 *
 * 사용자가 만든 분류까지 그대로 필터가 되므로 enum 대신 id 를 담는 값 타입이다.
 */
data class EventFilter(val id: String) {

    val isAll: Boolean get() = id.isEmpty()

    /** 이 필터가 받아 주는 분류(전체면 null). */
    val kind: EventKind? get() = if (isAll) null else EventKind(id)

    /** 기기 저장에 쓰는 문자열 — `전체` 는 빈 문자열. */
    val wire: String get() = id

    fun accepts(kind: EventKind): Boolean = isAll || kind.wire == id

    companion object {
        val ALL = EventFilter("")
        val WORK = EventFilter(Categories.WORK)
        val PERSONAL = EventFilter(Categories.PERSONAL)
        val ANNIVERSARY = EventFilter(Categories.ANNIVERSARY)

        /** 저장된 문자열 → 필터. v1.1.5 이하의 `ALL`·`WORK` 같은 이름도 그대로 읽는다. */
        fun of(raw: String?): EventFilter {
            val v = raw?.trim().orEmpty()
            if (v.isEmpty()) return ALL
            return when (v.uppercase()) {
                "ALL" -> ALL
                "WORK" -> WORK
                "PERSONAL" -> PERSONAL
                "ANNIVERSARY" -> ANNIVERSARY
                else -> EventFilter(Categories.cleanId(v).orEmpty())
            }
        }

        /** `+` 로 새 일정을 만들 때 기본 구분 — 보고 있던 필터의 분류를 그대로 쓴다. */
        fun of(kind: EventKind): EventFilter = EventFilter(kind.wire)

        /** 탭 순서 — `전체` 다음에 분류 목록 순서대로. */
        fun tabs(categories: List<EventCategory>): List<EventFilter> =
            listOf(ALL) + Categories.live(categories).map { EventFilter(it.id) }
    }
}

/**
 * 일정 한 건 — `secretary_state.data.events[]` 의 원소와 1:1 대응한다.
 *
 * 일정수첩 v1.12 의 `sNormalizeData` 가 쓰는 필드와 **키 순서 그대로** 저장한다.
 *
 * ```json
 * { "id": "ev_...", "date": "2026-12-02", "time": "", "endDate": "",
 *   "title": "...", "kind": "work|personal|anniversary", "memo": "",
 *   "important": false, "done": false,
 *   "recurring": "", "googleRecurringId": "", "createdAt": "...",
 *   "googleEventId": "", "googleUpdated": "", "googleSig": "",
 *   "rrule": "", "localSeries": false, "googleRruleSig": "", "gcalEventType": "",
 *   "reminder": -1 }
 * ```
 *
 * - `rrule` 이 있는 일정이 반복 시리즈의 **머리(대표)** 다.
 * - 화면에 펼쳐 그리는 회차는 `localSeries: true` 이고 `recurring`/`googleRecurringId` 에
 *   머리 id 가 들어 있다. 회차는 구글에 따로 올리지 않는다(머리만 RRULE 과 함께 올린다).
 * - 구글에서 받아온 회차는 `googleEventId` 가 있고 `recurring` 에 부모 시리즈 id 가 있다.
 * - 이 앱이 모르는 필드는 [extras] 에 담아 두었다가 다시 쓸 때 뒤에 붙인다(무손실).
 */
data class Event(
    val id: String,
    val date: String,
    val time: String = "",
    val endDate: String = "",
    val title: String,
    val kind: EventKind = EventKind.WORK,
    val memo: String = "",
    val important: Boolean = false,
    val done: Boolean = false,
    val recurring: String = "",
    val googleRecurringId: String = "",
    val createdAt: String,
    val googleEventId: String = "",
    val googleUpdated: String = "",
    val googleSig: String = "",
    val rrule: String = "",
    val localSeries: Boolean = false,
    val googleRruleSig: String = "",
    /** 구글이 PATCH 를 거절하는 일정(birthday·workingLocation·focusTime 등)의 종류. */
    val gcalEventType: String = "",
    /**
     * 알림 — 일정 시작 몇 분 전에 알릴지([Reminders]). `-1`([Reminders.NONE]) 이면 없음.
     * v1.2.1 부터 문서에 남겨 클라우드로 이어지고, 실제 알림은 이 앱의 로컬 알람이 울린다.
     */
    val reminder: Int = Reminders.NONE,
    /**
     * 반복 시리즈에서 **빼 둔 회차 날짜**(`YYYY-MM-DD`, 정렬·중복 제거).
     *
     * 머리(`rrule` 이 있는 일정)에만 쓰며, 웹 일정수첩 · DesktopCalendar v1.0.45 와 같은
     * `exdates` 규약(문자열 배열)이다. 이 날짜에는 회차를 만들지 않고([Series.generate]·[Series.topUp]),
     * 머리 자신의 날짜가 들어 있으면 그날 머리는 화면에 그리지 않는다([isExcludedInstance]).
     */
    val exdates: List<String> = emptyList(),
    /** 이 앱이 모르는 필드(있으면 값·순서 그대로 보존). */
    val extras: Map<String, JsonValue> = emptyMap(),
) {

    /** 저장 문서에 넣을 정식 모양(키 순서도 웹과 같게). */
    fun toJson(): JsonValue.Obj {
        val out = JsonValue.Obj.of(
            "id" to JsonValue.Str(id),
            "date" to JsonValue.Str(date),
            "time" to JsonValue.Str(time),
            "endDate" to JsonValue.Str(endDate),
            "title" to JsonValue.Str(title),
            "kind" to JsonValue.Str(kind.wire),
            "memo" to JsonValue.Str(memo),
            "important" to JsonValue.Bool(important),
            "done" to JsonValue.Bool(done),
            "recurring" to JsonValue.Str(recurring),
            "googleRecurringId" to JsonValue.Str(googleRecurringId),
            "createdAt" to JsonValue.Str(createdAt),
            "googleEventId" to JsonValue.Str(googleEventId),
            "googleUpdated" to JsonValue.Str(googleUpdated),
            "googleSig" to JsonValue.Str(googleSig),
            "rrule" to JsonValue.Str(rrule),
            "localSeries" to JsonValue.Bool(localSeries),
            "googleRruleSig" to JsonValue.Str(googleRruleSig),
            "gcalEventType" to JsonValue.Str(gcalEventType),
            // v1.18 웹과 같은 필드·값 — 정수 분, 알림이 없으면 null.
            "reminder" to if (Reminders.isSet(reminder)) {
                JsonValue.Num(Reminders.normalize(reminder).toString())
            } else {
                JsonValue.Null
            },
        )
        // v1.18.1(exdates) — 머리에 제외 날짜가 있을 때만 쓴다. 없으면 예전 모양 그대로(다른 앱과 호환).
        val excluded = Events.normalizeExdates(exdates)
        if (rrule.isNotEmpty() && excluded.isNotEmpty()) {
            val arr = JsonValue.Arr()
            for (d in excluded) arr.add(JsonValue.Str(d))
            out.put("exdates", arr)
        }
        for ((key, value) in extras) {
            if (!Events.CANONICAL_KEYS.contains(key)) out.put(key, value.deepCopy())
        }
        return out
    }

    /** 시작 ~ 끝(포함). 끝이 비었거나 시작보다 앞이면 그날 하루. */
    val endKey: String get() = if (endDate.isNotEmpty() && endDate > date) endDate else date

    val isMultiDay: Boolean get() = endKey != date

    val isTimed: Boolean get() = time.isNotEmpty()

    val spanDays: Int get() = (Dates.dayDiff(date, endKey) ?: 0) + 1

    fun covers(dateKey: String): Boolean = date.isNotEmpty() && dateKey >= date && dateKey <= endKey

    /** 시리즈 키 — 머리는 자기 id, 회차는 googleRecurringId/recurring. */
    val seriesKey: String
        get() = if (rrule.isNotEmpty()) id else Events.clean(recurring.ifEmpty { googleRecurringId }, 200)

    /** 반복 표시가 있는가(우리가 만든 시리즈·구글 시리즈 모두). */
    val isRecurring: Boolean get() = seriesKey.isNotEmpty()

    /**
     * 머리(`rrule` 보유)가 자기 날짜를 제외해 화면에 그리지 않아야 하는가.
     *
     * 웹 일정수첩 v1.48 · DesktopCalendar v1.0.45 와 같이 **머리는 `exdates` 에 자기 날짜가 있어도 그대로 보인다**
     * (`이 회차만 삭제·수정` 은 머리를 다음 회차로 옮기고 `exdates` 에 머리 날짜를 남기지 않는다).
     * 그래서 이 값은 늘 false 이고, 머리 날짜를 `exdates` 에 적어 둔 다른 앱의 문서도 그대로 그린다.
     */
    val isExcludedInstance: Boolean get() = false

    fun withDone(value: Boolean): Event = copy(done = value)

    fun edited(
        title: String = this.title,
        date: String = this.date,
        time: String = this.time,
        endDate: String = this.endDate,
        kind: EventKind = this.kind,
        memo: String = this.memo,
        important: Boolean = this.important,
        reminder: Int = this.reminder,
    ): Event = copy(
        title = title,
        date = date,
        time = time,
        endDate = endDate,
        kind = kind,
        memo = memo,
        important = important,
        reminder = Reminders.normalize(reminder),
    )

    /**
     * 구글에서 마지막으로 올린/받은 내용의 서명 — 사용자가 이 앱에서 고쳤는지 판단한다.
     * 웹 `sEventSig` 와 같은 모양(여러 날 일정만 끝 날짜를 덧붙인다).
     */
    val signature: String
        get() {
            val parts = mutableListOf(
                date,
                time,
                kind.wire,
                Events.clean(title, 120),
                Events.clean(memo, 300),
            )
            if (endDate.isNotEmpty()) parts.add("~$endDate")
            // v1.18 웹과 같은 규칙 — 알림을 고치면 서명도 달라져 구글에 한 번 다시 올린다.
            // 알림이 없으면 예전 서명과 똑같이 두어 기존 일정을 한꼟번에 다시 올리지 않는다.
            if (Reminders.isSet(reminder)) parts.add("!" + Reminders.normalize(reminder))
            return parts.joinToString(prefix = "[", postfix = "]", separator = ",") {
                com.calendarmanager.calendar.core.json.Json.encode(JsonValue.Str(it))
            }
        }
}

object Events {

    const val MAX_COUNT = 3000
    const val MAX_TITLE = 120
    const val MAX_MEMO = 300

    const val KEY_EVENTS = "events"

    /** 웹이 쓰는 필드 이름(이 밖의 키는 extras 로 보존). */
    val CANONICAL_KEYS: Set<String> = setOf(
        "id", "date", "time", "endDate", "title", "kind", "memo", "important", "done",
        "recurring", "googleRecurringId", "createdAt", "googleEventId", "googleUpdated",
        "googleSig", "rrule", "localSeries", "googleRruleSig", "gcalEventType", "reminder",
        "exdates",
    )

    /**
     * `exdates` 정규화 — `YYYY-MM-DD` 로 쓸 수 있는 날짜만 남기고 정렬·중복 제거.
     * 웹·DesktopCalendar 와 같은 규칙이다.
     */
    fun normalizeExdates(raw: Iterable<String>?): List<String> {
        if (raw == null) return emptyList()
        val out = TreeSet<String>()
        for (item in raw) {
            val s = item.trim()
            if (s.isNotEmpty() && Dates.parseDateKey(s) != null) out.add(s)
        }
        return out.toList()
    }

    /** 문서에서 읽은 `exdates` — 문자열 배열(예전·다른 앱이 쉼표로 이은 문자열을 쓴 경우도 받아 준다). */
    private fun exdatesOf(obj: JsonValue.Obj): List<String> {
        val raw = obj["exdates"] ?: return emptyList()
        return when (raw) {
            is JsonValue.Arr -> normalizeExdates(raw.items.mapNotNull { (it as? JsonValue.Str)?.value })
            is JsonValue.Str -> normalizeExdates(raw.value.split(','))
            else -> emptyList()
        }
    }

    /**
     * 화면·위젯·알람에 그릴 일정 목록.
     * 머리 일정은 `exdates` 에 자기 날짜가 있어도 그대로 보이므로(웹·DesktopCalendar 와 같다) 목록을 그대로 돌려준다.
     * (저장 문서는 언제나 [fromDocument] 원본을 쓴다.)
     */
    fun display(list: List<Event>): List<Event> = list

    private val ISO_MILLIS: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).withZone(ZoneOffset.UTC)

    fun toIso(millis: Long): String = ISO_MILLIS.format(Instant.ofEpochMilli(millis))

    fun nowIso(nowMillis: Long = System.currentTimeMillis()): String = toIso(nowMillis)

    fun parseMillis(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val s = raw.trim()
        runCatching { return Instant.parse(s).toEpochMilli() }
        runCatching { return OffsetDateTime.parse(s).toInstant().toEpochMilli() }
        runCatching { return LocalDateTime.parse(s).toInstant(ZoneOffset.UTC).toEpochMilli() }
        runCatching { return LocalDate.parse(s).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() }
        return null
    }

    fun isoOr(raw: String?, fallback: String): String {
        val ms = parseMillis(raw) ?: return fallback
        return toIso(ms)
    }

    fun isAfter(a: String?, b: String?): Boolean {
        if (a.isNullOrBlank()) return false
        if (b.isNullOrBlank()) return true
        val am = parseMillis(a)
        val bm = parseMillis(b)
        return if (am != null && bm != null) am > bm else a > b
    }

    /** 웹 `sClean` 과 같은 규칙 — CRLF→LF, 제어 문자 제거, 줄 끝 공백 제거, 앞뒤 공백 제거, 길이 제한. */
    fun clean(raw: String?, max: Int = 0): String {
        if (raw == null) return ""
        var s = raw.replace("\r\n", "\n").replace('\r', '\n')
        s = s.filter { ch -> (ch.code >= 0x20 && ch.code != 0x7F) || ch == '\n' || ch == '\t' }
        s = s.split('\n').joinToString("\n") { it.trimEnd(' ', '\t') }
        s = s.trim()
        if (max > 0 && s.length > max) s = s.substring(0, max)
        return s
    }

    /** 저장·전송에 쓸 수 있는 RRULE 만 통과시킨다('RRULE:' 접두사는 떼고 보관). */
    fun cleanRrule(raw: String?): String {
        var s = clean(raw, 300).replace(Regex("^RRULE:", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("\\s+"), "")
        if (s.isEmpty()) return ""
        if (!Regex("^FREQ=(DAILY|WEEKLY|MONTHLY|YEARLY)(;[A-Z]+=[^;]+)*$").matches(s)) return ""
        return s
    }

    /** 문서에서 읽은 일정 목록. 제목·날짜가 비었거나 잘못된 원소는 건너뛴다(웹 정규화와 같다). */
    fun fromDocument(doc: JsonValue.Obj?): List<Event> {
        val arr = doc?.arr(KEY_EVENTS) ?: return emptyList()
        val out = ArrayList<Event>(arr.size)
        for (item in arr.items) {
            val obj = item as? JsonValue.Obj ?: continue
            if (out.size >= MAX_COUNT) break
            out.add(fromJson(obj) ?: continue)
        }
        return out
    }

    fun fromJson(obj: JsonValue.Obj, now: String = nowIso()): Event? {
        val date = obj.string("date")?.takeIf { Dates.parseDateKey(it) != null } ?: return null
        val title = clean(obj.string("title"), MAX_TITLE)
        if (title.isEmpty()) return null
        val rawTime = obj.string("time")
        val time = if (Dates.isTime(rawTime)) rawTime!! else ""
        val rawEnd = obj.string("endDate")
        val endDate = if (rawEnd != null && Dates.parseDateKey(rawEnd) != null && rawEnd > date) rawEnd else ""

        var rawRecurring = obj.string("recurring").orEmpty()
        if (rawRecurring.isEmpty()) rawRecurring = obj.string("googleRecurringId").orEmpty()
        var rawGoogleRecurring = obj.string("googleRecurringId").orEmpty()
        if (rawGoogleRecurring.isEmpty()) rawGoogleRecurring = obj.string("recurring").orEmpty()

        val extras = LinkedHashMap<String, JsonValue>()
        for ((key, value) in obj.entries) {
            if (!CANONICAL_KEYS.contains(key)) extras[key] = value.deepCopy()
        }
        // 특수 RRULE(Google 등)은 원문을 보존한다 — 편집기에서는 잠그고 안내만.
        val rrule = Rrule.storedRrule(obj.string("rrule"))
        return Event(
            id = cleanId(obj.string("id")) ?: newId(),
            date = date,
            time = time,
            endDate = endDate,
            title = title,
            kind = EventKind.of(obj.string("kind")),
            memo = clean(obj.string("memo"), MAX_MEMO),
            important = (obj["important"] as? JsonValue.Bool)?.value == true,
            done = (obj["done"] as? JsonValue.Bool)?.value == true,
            recurring = clean(rawRecurring, 200),
            googleRecurringId = clean(rawGoogleRecurring, 200),
            createdAt = isoOr(obj.string("createdAt"), now),
            googleEventId = clean(obj.string("googleEventId"), 200),
            googleUpdated = isoOr(obj.string("googleUpdated"), ""),
            googleSig = clean(obj.string("googleSig"), 600),
            rrule = rrule,
            localSeries = (obj["localSeries"] as? JsonValue.Bool)?.value == true,
            googleRruleSig = clean(obj.string("googleRruleSig"), 300),
            gcalEventType = clean(obj.string("gcalEventType"), 30),
            reminder = Reminders.normalize(reminderOf(obj)),
            exdates = if (rrule.isNotEmpty()) exdatesOf(obj) else emptyList(),
            extras = extras,
        )
    }

    /** 문서의 알림 값 — 정수는 그대로, 웹이 쓴 숫자 문자열(`"30"`)도 받아 준다. */
    private fun reminderOf(obj: JsonValue.Obj): Int? = when (val raw = obj["reminder"]) {
        is JsonValue.Num -> raw.long?.toInt()
        is JsonValue.Str -> raw.value.trim().toIntOrNull()
        else -> null
    }

    private fun cleanId(raw: String?): String? {
        val v = raw?.trim().orEmpty()
        if (v.isEmpty() || v.length > 60) return null
        return v
    }

    private val seq = java.util.concurrent.atomic.AtomicInteger(0)

    /** 웹 `sUid('ev')` 와 같은 모양: ev_ + base36 시각 + 일련번호 + 임의 문자. */
    fun newId(nowMillis: Long = System.currentTimeMillis()): String {
        val n = seq.incrementAndGet()
        val rand = Random.nextInt(0, 36 * 36 * 36)
        return "ev_" + nowMillis.toString(36) + n.toString(36) + rand.toString(36).padStart(3, '0')
    }

    /**
     * 웹 `sSortEvents` 와 같은 순서.
     * 1) 날짜 2) 시간(종일은 맨 뒤) 3) 중요 4) 적은 시각 5) id.
     */
    fun sort(list: List<Event>): List<Event> = list.sortedWith(
        compareBy<Event> { it.date }
            .thenBy { it.time.ifEmpty { "99:99" } }
            .thenByDescending { it.important }
            .thenBy { it.createdAt }
            .thenBy { it.id },
    )

    /**
     * 분류 필터로 거른 일정 — 기념일 표시 설정([DisplayRules])까지 함께 적용한다.
     * (v1.1.7: `모든 탭에 항상 표시`면 분류 탭에도 기념일이 함께 들어온다.)
     */
    fun filter(
        list: List<Event>,
        filter: EventFilter,
        anniversary: AnniversaryDisplay = AnniversaryDisplay.DEFAULT,
    ): List<Event> = DisplayRules.visible(list, filter, anniversary)

    /** 날짜·시각 순서로 그 날짜에 걸친 일정. */
    fun onDate(
        list: List<Event>,
        dateKey: String,
        filter: EventFilter,
        anniversary: AnniversaryDisplay = AnniversaryDisplay.DEFAULT,
    ): List<Event> =
        sort(filter(list, filter, anniversary).filter { it.covers(dateKey) })

    /** 분류별 개수 — 사용자가 만든 분류도 id 그대로 센다. */
    fun counts(list: List<Event>): EventCounts {
        val byKind = LinkedHashMap<String, Int>()
        for (e in list) byKind[e.kind.wire] = (byKind[e.kind.wire] ?: 0) + 1
        return EventCounts(all = list.size, byKind = byKind)
    }

    /** `12.02` */
    fun shortStamp(iso: String): String {
        val ms = parseMillis(iso) ?: return ""
        val d = Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())
        return String.format(Locale.US, "%02d.%02d", d.monthValue, d.dayOfMonth)
    }

    fun friendlyTime(iso: String?, nowMillis: Long = System.currentTimeMillis()): String {
        val ms = parseMillis(iso) ?: return "-"
        val zone = java.time.ZoneId.systemDefault()
        val d = Instant.ofEpochMilli(ms).atZone(zone)
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val hm = String.format(Locale.US, "%02d:%02d", d.hour, d.minute)
        return when {
            d.toLocalDate() == now.toLocalDate() -> "오늘 $hm"
            d.toLocalDate() == now.toLocalDate().minusDays(1) -> "어제 $hm"
            d.year == now.year -> String.format(Locale.US, "%d.%02d.%02d %s", d.year, d.monthValue, d.dayOfMonth, hm)
            else -> String.format(Locale.US, "%04d.%02d.%02d %s", d.year, d.monthValue, d.dayOfMonth, hm)
        }
    }
}

data class EventCounts(val all: Int, val byKind: Map<String, Int> = emptyMap()) {

    /** 그 분류(필터)의 개수 — `전체` 면 모두. */
    fun of(filter: EventFilter): Int = if (filter.isAll) all else (byKind[filter.id] ?: 0)

    /**
     * 그 탭을 눌렀을 때 보이는 개수 — 기념일 표시 설정까지 반영한다.
     * (`모든 탭에 항상 표시`면 분류 탭에 기념일이 더해지고, `기념일 탭에서만`이면 `전체`에서 빠진다.)
     */
    fun of(filter: EventFilter, anniversary: AnniversaryDisplay): Int =
        DisplayRules.count(filter, this, anniversary)

    fun of(kind: EventKind): Int = byKind[kind.wire] ?: 0

    /** 머리 요약에 쓰는 `업무 2 · 개인 1` — 목록에 있는 분류만, 0건은 뺀다. */
    fun summary(categories: List<EventCategory>): String =
        Categories.live(categories)
            .mapNotNull { c -> of(EventKind(c.id)).takeIf { it > 0 }?.let { "${c.name} $it" } }
            .joinToString(" · ")

    companion object {
        val EMPTY = EventCounts(0)
    }
}
