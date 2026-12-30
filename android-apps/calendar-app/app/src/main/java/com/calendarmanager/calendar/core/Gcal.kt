package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 구글 캘린더와 주고받는 값의 변환·계획 — 웹 v1.12 의 `sGcalBody`·`sGcalParseRemote`·
 * `sGcalPlan`·`sGcalApplyPlan`·`sGcalMarkPushed` 를 옮겼다.
 *
 * 화면·네트워크와 분리된 **순수 함수**라 단위 테스트로 그대로 검증한다.
 *
 * 지키는 규칙(웹과 같다)
 *  - 종일 일정: 구글 `end.date` 는 **exclusive**(마지막 날 + 1일).
 *  - 시간 일정: `start.dateTime`/`end.dateTime` 은 기기 시간대 오프셋이 붙은 RFC3339.
 *    일정수첩은 `endDate` 를 **포함**으로 저장하므로 받을 때 하루를 뺀다.
 *  - 분류는 `extendedProperties.private.kind`, 우리 일정 id 는 `.secretaryId`.
 *  - 직접 만든 반복 일정은 머리만 `recurrence: ["RRULE:..."]` 로 올리고 회차는 올리지 않는다.
 *  - `birthday`·`workingLocation`·`focusTime` 처럼 구글이 수정(PATCH)을 거절하는 일정은
 *    올리지 않고 표시만 한다.
 *  - 알림은 구글에 싣지 않는다(늘 `reminders.useDefault=false`·`overrides=[]`).
 *    사용자가 고른 알림은 앱 문서(`reminder`)에 남기고 앱 로컬 알람으로 울린다.
 */
object Gcal {

    const val SCOPE = "https://www.googleapis.com/auth/calendar.events"
    const val CALENDAR = "primary"
    const val PAST_DAYS = 60
    const val FUTURE_DAYS = 366
    const val MAX_PAGES = 16
    const val DEFAULT_MINUTES = 60

    /** 받아올 날짜 범위. */
    data class Window(val from: String, val to: String, val timeMin: String, val timeMax: String)

    fun window(todayKey: String = Dates.todayKey(), pastDays: Int = PAST_DAYS, futureDays: Int = FUTURE_DAYS): Window {
        val today = Dates.parseDateKey(todayKey) ?: LocalDate.now()
        val from = today.minusDays(pastDays.toLong()).atStartOfDay()
        val to = today.plusDays(futureDays.toLong()).atTime(23, 59, 59)
        val zone = ZoneId.systemDefault()
        return Window(
            from = Dates.dateKey(from.toLocalDate()),
            to = Dates.dateKey(to.toLocalDate()),
            timeMin = from.atZone(zone).toOffsetDateTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
            timeMax = to.atZone(zone).toOffsetDateTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
        )
    }

    /** `2026-12-02T15:00:00+09:00` — 기기 시간대 오프셋이 붙은 RFC3339. */
    fun rfc3339(dateKey: String, hhmm: String, addMinutes: Int = 0): String {
        val d = Dates.parseDateKey(dateKey) ?: return ""
        val t = Dates.parseTime(hhmm) ?: java.time.LocalTime.of(9, 0)
        var dt: LocalDateTime = d.atTime(t)
        if (addMinutes != 0) dt = dt.plusMinutes(addMinutes.toLong())
        val offset = ZoneId.systemDefault().rules.getOffset(dt)
        return OffsetDateTime.of(dt, offset)
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US))
    }

    /** 일정수첩 일정 → 구글 이벤트 본문. */
    fun body(e: Event): JsonValue.Obj {
        val body = JsonValue.Obj.of(
            "summary" to JsonValue.Str(Events.clean(e.title, 120).ifEmpty { "(제목 없음)" }),
            "extendedProperties" to JsonValue.Obj.of(
                "private" to JsonValue.Obj.of(
                    "kind" to JsonValue.Str(e.kind.wire),
                    "secretaryId" to JsonValue.Str(e.id),
                ),
            ),
            // v1.2.1: 구글 캘린더가 기본 알림(10분 전·전날 등)을 자동으로 붙이지 않게
            // **항상** 기본 알림 없음으로 올린다. 알림은 앱 로컬 알람에서만 울린다.
            "reminders" to noReminders(),
        )
        val memo = Events.clean(e.memo, 300)
        if (memo.isNotEmpty()) body.put("description", JsonValue.Str(memo))
        val endKey = if (e.endDate.isNotEmpty() && e.endDate > e.date) e.endDate else e.date
        if (e.isTimed) {
            body.put("start", JsonValue.Obj.of("dateTime" to JsonValue.Str(rfc3339(e.date, e.time, 0))))
            body.put("end", JsonValue.Obj.of("dateTime" to JsonValue.Str(rfc3339(endKey, e.time, DEFAULT_MINUTES))))
        } else {
            // 종일 일정: start 는 그날, end 는 마지막 날의 다음 날(exclusive)
            body.put("start", JsonValue.Obj.of("date" to JsonValue.Str(e.date)))
            body.put("end", JsonValue.Obj.of("date" to JsonValue.Str(Dates.addDays(endKey, 1))))
        }
        val rrule = if (e.localSeries) "" else Events.cleanRrule(e.rrule)
        if (rrule.isNotEmpty()) {
            val rec = JsonValue.Arr().add(JsonValue.Str("RRULE:$rrule"))
            // v1.18.1 — 회차 제외(exdates)는 구글에도 EXDATE 로 올린다(웹 v1.48 과 같은 모양).
            val ex = Events.normalizeExdates(e.exdates)
            if (ex.isNotEmpty()) {
                val tz = ZoneId.systemDefault().id
                for (key in ex) {
                    if (key < e.date) continue
                    if (e.isTimed) {
                        rec.add(JsonValue.Str("EXDATE;TZID=$tz:" + key.replace("-", "") + "T" + e.time.replace(":", "") + "00"))
                    } else {
                        rec.add(JsonValue.Str("EXDATE;VALUE=DATE:" + key.replace("-", "")))
                    }
                }
            }
            body.put("recurrence", rec)
        }
        return body
    }

    /**
     * 구글에 실어 보내는 알림 값 — **항상** `useDefault: false` · `overrides: []`.
     *
     * 구글이 일정 내용으로 기본 알림을 붙이면 사용자가 고른 알림과 별도로 두 번 울릴 수 있어,
     * v1.2.1 부터 이 앱은 구글에는 알림을 싣지 않는다(알림은 앱 로컬 알람만).
     */
    fun noReminders(): JsonValue.Obj = JsonValue.Obj.of(
        "useDefault" to JsonValue.Bool(false),
        "overrides" to JsonValue.Arr(),
    )

    /** 구글 응답 한 건을 읽은 값. */
    data class RemoteEvent(
        val id: String,
        val title: String,
        val memo: String,
        val date: String,
        val time: String,
        /** 포함 기준(일정수첩과 같다). */
        val endDate: String,
        val allDay: Boolean,
        val kind: EventKind,
        val secretaryId: String,
        val updated: String,
        val recurring: String,
        val eventType: String,
    )

    /** 구글 이벤트 → 일정수첩 값. 취소되었거나 형식이 틀리면 null. */
    fun parseRemote(obj: JsonValue.Obj): RemoteEvent? {
        if (obj.string("status") == "cancelled") return null
        val id = Events.clean(obj.string("id"), 200)
        if (id.isEmpty()) return null
        val start = obj.obj("start") ?: JsonValue.Obj()
        var date = ""
        var time = ""
        var allDay = false
        val startDate = start.string("date")
        val startDateTime = start.string("dateTime")
        if (startDate != null && Dates.parseDateKey(startDate) != null) {
            date = startDate
            allDay = true
        } else if (startDateTime != null) {
            val dt = parseDateTime(startDateTime)
            if (dt != null) {
                val local = dt.atZoneSameInstant(ZoneId.systemDefault())
                date = Dates.dateKey(local.toLocalDate())
                time = Dates.timeKey(local.hour, local.minute)
            }
        }
        if (date.isEmpty()) return null

        var kind = EventKind.WORK
        var secretaryId = ""
        val priv = obj.obj("extendedProperties")?.obj("private")
        if (priv != null) {
            val rawKind = priv.string("kind")
            if (!rawKind.isNullOrEmpty()) kind = EventKind.of(rawKind)
            secretaryId = Events.clean(priv.string("secretaryId"), 60)
        }

        var endDate = ""
        val end = obj.obj("end") ?: JsonValue.Obj()
        if (allDay) {
            val endDateRaw = end.string("date")
            if (endDateRaw != null && Dates.parseDateKey(endDateRaw) != null) {
                val last = Dates.addDays(endDateRaw, -1)
                endDate = if (last > date) last else ""
            }
        } else {
            val endDateTime = end.string("dateTime")
            if (endDateTime != null) {
                val edt = parseDateTime(endDateTime)
                if (edt != null) {
                    val local = edt.atZoneSameInstant(ZoneId.systemDefault())
                    val endKey = Dates.dateKey(local.toLocalDate())
                    if (endKey > date) {
                        endDate = if (local.hour == 0 && local.minute == 0) {
                            Dates.addDays(endKey, -1).takeIf { it > date }.orEmpty()
                        } else {
                            endKey
                        }
                    }
                }
            }
        }

        val rawType = Events.clean(obj.string("eventType"), 30)
        return RemoteEvent(
            id = id,
            title = Events.clean(obj.string("summary"), 120).ifEmpty { "(제목 없음)" },
            memo = Events.clean(obj.string("description"), 300),
            date = date,
            time = time,
            endDate = endDate,
            allDay = allDay,
            kind = kind,
            secretaryId = secretaryId,
            updated = Events.isoOr(obj.string("updated"), ""),
            recurring = Events.clean(obj.string("recurringEventId"), 200),
            eventType = if (rawType == "default") "" else rawType,
        )
    }

    private fun parseDateTime(raw: String): OffsetDateTime? {
        if (raw.isBlank()) return null
        runCatching { return OffsetDateTime.parse(raw) }
        runCatching {
            return LocalDateTime.parse(raw).atZone(ZoneId.systemDefault()).toOffsetDateTime()
        }
        runCatching {
            return LocalDate.parse(raw).atStartOfDay(ZoneId.systemDefault()).toOffsetDateTime()
        }
        return null
    }

    /**
     * 같은 날·같은 시각·같은 기간·같은 분류·같은 제목인가 — 구글 사본(쌍둥이) 판정용.
     *
     * v1.2.3: 구글에 같은 일정이 두 벌(쌍둥이) 있는 상태에서 회차마다 사본이 생기던 문제
     * (2026-12-05 김진현 님 제보)의 재발 방지. **메모는 보지 않는다** — 한쪽만 메모가 있는
     * 사본도 걸러야 하기 때문이다.
     */
    fun twinKey(date: String, time: String, endDate: String, kind: EventKind, title: String): String =
        listOf(
            date,
            time,
            if (endDate.isNotEmpty() && endDate > date) endDate else "",
            kind.wire,
            Events.clean(title, 120),
        ).joinToString("\u0001")

    fun twinKey(e: Event): String = twinKey(e.date, e.time, e.endDate, e.kind, e.title)

    fun twinKey(r: RemoteEvent): String = twinKey(r.date, r.time, r.endDate, r.kind, r.title)

    /** 일정의 '내용' 키 — 같은 일정인지 비교할 때 쓴다. */
    fun coreKey(e: Event): String = listOf(
        e.date,
        e.time,
        if (e.endDate.isNotEmpty() && e.endDate > e.date) e.endDate else "",
        e.kind.wire,
        Events.clean(e.title, 120),
        Events.clean(e.memo, 300),
    ).joinToString("\u0001")

    /** 구글에 아직 없는(이 기기에만 있는) 일정 — 직접 만든 반복 회차는 머리와 함께 올라가므로 뺀다. */
    fun unlinked(list: List<Event>): List<Event> =
        list.filter { it.googleEventId.isEmpty() && !it.localSeries }

    data class Push(val id: String, val method: String, val gid: String)
    data class Link(val id: String, val gid: String, val updated: String, val recurring: String)
    data class Fill(val id: String, val recurring: String, val endDate: String)
    data class TypeMark(val id: String, val eventType: String)

    data class Plan(
        val deletes: List<String> = emptyList(),
        val creates: List<RemoteEvent> = emptyList(),
        val updates: List<Pair<String, RemoteEvent>> = emptyList(),
        val links: List<Link> = emptyList(),
        val pushes: List<Push> = emptyList(),
        val kept: List<String> = emptyList(),
        val fills: List<Fill> = emptyList(),
        val ignored: List<TypeMark> = emptyList(),
        val types: List<TypeMark> = emptyList(),
        /**
         * 로컬에 같은 날·같은 분류·같은 제목의 일정이 이미 있어 **사본을 만들지 않은** 구글 일정 id.
         * (v1.2.3 쌍둥이 차단 — 제보 스크린샷처럼 같은 일정이 2개로 보이던 현상의 재발 방지)
         */
        val twins: List<String> = emptyList(),
        val remoteCount: Int = 0,
    ) {
        val pushCount: Int get() = pushes.size
        val createCount: Int get() = creates.size
        val twinCount: Int get() = twins.size
    }

    /**
     * 동기화 계획 계산 — 데이터를 건드리지 않고 할 일만 늘어놓는다.
     *
     * [dirty] 는 이 기기에서 고쳐 구글에 올릴 일정 id(설정의 대기열).
     * [matchByContent] 는 사용자가 '올리기'를 직접 눌렀을 때만 true(백그라운드 동기화는 구글에 쓰지 않는다).
     */
    fun plan(
        list: List<Event>,
        rows: List<RemoteEvent>,
        dirty: Set<String>,
        todayKey: String = Dates.todayKey(),
        matchByContent: Boolean = false,
        /**
         * 정리로 지운 구글 사본의 id(회차면 부모 시리즈 id) — 삭제가 실패해도 다시 로컬 사본으로
         * 들어오지 않게 하는 tombstone. 기간이 지난 값은 부르는 쪽에서 걸러 넘긴다.
         */
        ignoredGids: Set<String> = emptySet(),
    ): Plan {
        val win = window(todayKey)
        val byId = HashMap<String, RemoteEvent>()
        // 같은 `secretaryId` 가 둘 이상일 수 있다(쌍둥이·재생성) — 목록으로 두고 아직 짝이 없는 행을 고른다.
        val bySecret = HashMap<String, MutableList<RemoteEvent>>()
        val byCore = HashMap<String, MutableList<RemoteEvent>>()
        val all = ArrayList<RemoteEvent>()
        val seen = HashSet<String>()
        for (p in rows) {
            if (!seen.add(p.id)) continue
            all.add(p)
            byId[p.id] = p
            if (p.secretaryId.isNotEmpty() && p.recurring.isEmpty()) bySecret.getOrPut(p.secretaryId) { ArrayList() }.add(p)
            if (matchByContent && p.recurring.isEmpty()) byCore.getOrPut(coreKeyOf(p)) { ArrayList() }.add(p)
        }

        val deletes = ArrayList<String>()
        val creates = ArrayList<RemoteEvent>()
        val updates = ArrayList<Pair<String, RemoteEvent>>()
        val links = ArrayList<Link>()
        val pushes = ArrayList<Push>()
        val kept = ArrayList<String>()
        val fills = ArrayList<Fill>()
        val ignored = ArrayList<TypeMark>()
        val types = ArrayList<TypeMark>()
        val claimed = HashSet<String>()
        // 이 기기 일정이 이미 가리키는 구글 id 는 먼저 차지한다 — 같은 `secretaryId` 가 둘일 때
        // 연결이 끊긴 일정이 남의 짝을 빼앗지 않게(v1.2.3 F2).
        for (e in list) if (e.googleEventId.isNotEmpty()) claimed.add(e.googleEventId)

        val unlinkedCore = HashMap<String, Int>()
        for (e in list) {
            if (e.googleEventId.isEmpty()) {
                val k = coreKey(e)
                unlinkedCore[k] = (unlinkedCore[k] ?: 0) + 1
            }
        }
        // v1.2.3: 이미 로컬에 있는 같은 내용의 일정 키 — 구글 사본을 만들지 않는 기준(쌍둥이 차단).
        val localTwin = list.mapTo(HashSet()) { twinKey(it) }
        val twins = ArrayList<String>()
        val ourSeriesByGid = HashMap<String, String>()
        for (e in list) {
            if (e.rrule.isNotEmpty() && e.googleEventId.isNotEmpty()) ourSeriesByGid[e.googleEventId] = e.id
        }

        for (ev in list) {
            if (ev.localSeries) continue
            val gid = ev.googleEventId
            if (gid.isNotEmpty()) {
                val r = byId[gid]
                if (r != null) {
                    claimed.add(gid)
                    val rType = r.eventType
                    if (ev.gcalEventType != rType) types.add(TypeMark(ev.id, rType))
                    if (rType.isNotEmpty()) {
                        // 구글이 PATCH 를 거절하는 일정은 올리지 않고 표시만 한다
                        ignored.add(TypeMark(ev.id, rType))
                        continue
                    }
                    val localChanged = ev.signature != ev.googleSig || Rrule.googleSig(ev) != ev.googleRruleSig
                    val remoteChanged = r.updated.isNotEmpty() && r.updated != ev.googleUpdated
                    val localEnd = if (ev.endDate.isNotEmpty() && ev.endDate > ev.date) ev.endDate else ""
                    val remoteEnd = r.endDate
                    val fillOnly = localChanged && ev.googleSig.isEmpty() &&
                        sameCore(ev, r) && remoteEnd.isNotEmpty() && localEnd != remoteEnd
                    when {
                        localChanged && !fillOnly -> pushes.add(Push(ev.id, "PATCH", gid))
                        remoteChanged -> updates.add(ev.id to r)
                        else -> {
                            kept.add(ev.id)
                            if (ev.seriesKey != r.recurring || localEnd != remoteEnd) {
                                fills.add(Fill(ev.id, r.recurring, remoteEnd))
                            }
                        }
                    }
                } else if (ev.rrule.isNotEmpty()) {
                    // 직접 만든 반복 머리는 singleEvents 목록에 없다 — 고쳤을 때만 PATCH
                    if (dirty.contains(ev.id)) pushes.add(Push(ev.id, "PATCH", gid))
                } else if (ev.googleUpdated.isNotEmpty() && ev.date >= win.from && ev.date <= win.to) {
                    // 이번에 받아온 범위 안인데 구글에 없다 → 구글에서 지운 일정
                    deletes.add(ev.id)
                }
            } else {
                val secretRows = bySecret[ev.id]
                val linkR = (
                    secretRows?.firstOrNull { !claimed.contains(it.id) } ?: secretRows?.firstOrNull()
                    ) ?: run {
                    if (!matchByContent) null else {
                        val same = byCore[coreKey(ev)]
                        if (same != null && same.size == 1) {
                            val cand = same[0]
                            val ownedByOther = cand.secretaryId.isNotEmpty() && list.any { it.id == cand.secretaryId }
                            if (!claimed.contains(cand.id) && !ownedByOther) cand else null
                        } else null
                    }
                }
                if (linkR != null) {
                    claimed.add(linkR.id)
                    links.add(Link(ev.id, linkR.id, linkR.updated, linkR.recurring))
                    pushes.add(Push(ev.id, "PATCH", linkR.id))
                } else if (dirty.contains(ev.id)) {
                    pushes.add(Push(ev.id, "POST", ""))
                }
            }
        }

        for (rem in all) {
            if (claimed.contains(rem.id)) continue
            if (rem.recurring.isNotEmpty() && ourSeriesByGid.containsKey(rem.recurring)) continue
            if (rem.recurring.isEmpty() && rem.secretaryId.isNotEmpty() && list.any { it.id == rem.secretaryId }) continue
            if (rem.recurring.isEmpty() && unlinkedCore[coreKeyOf(rem)] == 1) continue
            // 정리에서 지운 사본(tombstone)과 로컬에 이미 같은 내용이 있는 구글 사본은 만들지 않는다.
            if (ignoredGids.isNotEmpty() &&
                (ignoredGids.contains(rem.id) || (rem.recurring.isNotEmpty() && ignoredGids.contains(rem.recurring)))
            ) {
                twins.add(rem.id)
                continue
            }
            if (localTwin.contains(twinKey(rem))) {
                twins.add(rem.id)
                continue
            }
            creates.add(rem)
        }

        return Plan(
            deletes = deletes,
            creates = creates,
            updates = updates,
            links = links,
            pushes = pushes,
            kept = kept,
            fills = fills,
            ignored = ignored,
            types = types,
            twins = twins,
            remoteCount = all.size,
        )
    }

    private fun coreKeyOf(r: RemoteEvent): String = listOf(
        r.date,
        r.time,
        r.endDate,
        r.kind.wire,
        Events.clean(r.title, 120),
        Events.clean(r.memo, 300),
    ).joinToString("\u0001")

    private fun sameCore(ev: Event, r: RemoteEvent): Boolean =
        ev.date == r.date && ev.time == r.time &&
            ev.kind == r.kind &&
            Events.clean(ev.title, 120) == Events.clean(r.title, 120) &&
            Events.clean(ev.memo, 300) == Events.clean(r.memo, 300)

    /**
     * 중복 일정 한 묶음 — 같은 날·같은 분류·같은 제목인 일정이 둘 이상 모인 것.
     *
     * [keepId] 는 남길 한 건, [removeIds] 는 지울 사본이다.
     * [googleGids] 는 구글 캘린더에서도 함께 지울 id — 회차 묶음이면 **부모 시리즈 id** 하나다
     * (구글은 반복 일정의 머리를 지우면 시리즈 전체가 지워진다).
     */
    data class DupGroup(
        val title: String,
        val kind: EventKind,
        /** `매주`·`격주` 처럼 남길 일정의 주기(모르면 ""). */
        val period: String,
        val from: String,
        val to: String,
        val size: Int,
        val keepId: String,
        val removeIds: List<String>,
        val googleGids: List<String>,
        /** 지울 사본 중 반복 회차가 있는가(구글 시리즈를 통째로 지운다). */
        val series: Boolean,
    )

    /**
     * 중복 일정 정리 계획 — 같은 날·같은 분류·같은 제목의 일정을 **한 건만 남기고** 나머지를 지울 목록.
     *
     * 남기는 기준(순서가 중요하다)
     *  1) **localSeries 회차** — 머리가 살아 있으면 `Series.topUp` 이 지운 회차를 다시 만들므로 반드시 이쪽을 남긴다.
     *  2) 구글과 연결된 일정(`googleEventId` 가 있음) — 구글 쪽 실제 사본과 짝이 맞는 쪽.
     *  3) 만든 시각(`createdAt`)이 가장 오래된 것 — 원본을 남긴다.
     *
     * 구글에서 지울 id 는 `recurring`(부모 시리즈)이 **로컬 id 가 아니면** 그 시리즈 id 를 쓰고,
     * 아니면 그 일정의 `googleEventId` 를 쓴다. 데이터는 건드리지 않는다(적용은 `CalendarRepository`).
     */
    fun duplicatePlan(list: List<Event>): DuplicatePlan {
        val groups = LinkedHashMap<String, MutableList<Event>>()
        for (e in Events.sort(list)) {
            val key = twinKey(e)
            if (key.isEmpty()) continue
            groups.getOrPut(key) { ArrayList() }.add(e)
        }
        val out = ArrayList<DupGroup>()
        val removeAll = ArrayList<String>()
        val keepAll = ArrayList<String>()
        for (group in groups.values) {
            if (group.size < 2) continue
            val keep = group.firstOrNull { it.localSeries && list.any { alive -> alive.id == it.recurring } }
                ?: group.firstOrNull { it.googleEventId.isNotEmpty() }
                ?: group.minByOrNull { it.createdAt }
                ?: group.first()
            val remove = group.filter { it.id != keep.id }
            if (remove.isEmpty()) continue
            val gids = LinkedHashSet<String>()
            var series = false
            for (e in remove) {
                val parent = e.recurring.ifEmpty { e.googleRecurringId }
                val localParent = parent.isNotEmpty() && (parent.startsWith("ev_") || list.any { it.id == parent })
                when {
                    parent.isNotEmpty() && !localParent -> {
                        gids.add(parent)
                        series = true
                    }

                    e.googleEventId.isNotEmpty() -> gids.add(e.googleEventId)
                }
            }
            val dates = group.map { it.date }.distinct().sorted()
            val master = if (keep.seriesKey.isNotEmpty()) Series.masterOf(list, keep.seriesKey) else null
            val period = master?.let { Rrule.periodLabel(Rrule.parse(it.rrule)) }
                ?: Rrule.inferPeriod(Series.members(list, keep.seriesKey))
            out.add(
                DupGroup(
                    title = keep.title,
                    kind = keep.kind,
                    period = period,
                    from = dates.firstOrNull().orEmpty(),
                    to = dates.lastOrNull().orEmpty(),
                    size = group.size,
                    keepId = keep.id,
                    removeIds = remove.map { it.id },
                    googleGids = gids.toList(),
                    series = series,
                ),
            )
            keepAll.add(keep.id)
            removeAll.addAll(remove.map { it.id })
        }
        return DuplicatePlan(groups = out, keepIds = keepAll, removeIds = removeAll)
    }

    /**
     * PATCH 404 뒤 새로 만들기 전에 찾는 "구글에 이미 있는 같은 일정"의 id.
     *
     * 1) `secretaryId` 가 이 일정 id 인 구글 일정(우리가 올렸던 사본을 다시 찾은 경우)
     * 2) 같은 날·분류·제목(`twinKey`)의 구글 일정 — 아직 다른 일정과 짝이 없는 **최상위 일정만**
     *    (남의 시리즈 회차를 통째로 덮어쓰지 않게 한다)
     * 3) 이 일정이 반복 머리면, 같은 내용의 구글 **시리즈(부모 id)** 에 붙인다
     *
     * 없으면 "" — 그때만 새로 만든다. [used] 는 이미 이 기기 일정과 짝이 맞은 구글 id.
     */
    fun alternateGid(event: Event, rows: List<RemoteEvent>, used: Set<String>): String {
        rows.firstOrNull {
            it.recurring.isEmpty() && it.secretaryId.isNotEmpty() && it.secretaryId == event.id && !used.contains(it.id)
        }?.let { return it.id }
        val key = twinKey(event)
        rows.firstOrNull { it.recurring.isEmpty() && !used.contains(it.id) && twinKey(it) == key }
            ?.let { return it.id }
        if (event.rrule.isNotEmpty()) {
            rows.firstOrNull {
                it.recurring.isNotEmpty() && !used.contains(it.recurring) && twinKey(it) == key
            }?.let { return it.recurring }
        }
        return ""
    }

    /** [duplicatePlan] 의 결과 — 미리보기·확인에 쓰는 요약. */
    data class DuplicatePlan(
        val groups: List<DupGroup> = emptyList(),
        val keepIds: List<String> = emptyList(),
        val removeIds: List<String> = emptyList(),
    ) {
        val isEmpty: Boolean get() = removeIds.isEmpty()
        val removeCount: Int get() = removeIds.size

        /** 구글 캘린더에서 함께 지울 id(중복 제거). */
        val googleGids: List<String> get() = groups.flatMap { it.googleGids }.distinct()
        val googleCount: Int get() = googleGids.size

        /** 구글 시리즈(반복)를 통째로 지우는 묶음 수. */
        val googleSeriesCount: Int get() = groups.count { it.googleGids.isNotEmpty() && it.series }
    }

    data class ApplyResult(
        val deleted: Int,
        val linked: Int,
        val updated: Int,
        val created: Int,
        val filled: Int,
        val ignored: Int,
    )

    /** 계획 중 원격 → 로컬 반영분을 적용한다(새 목록을 돌려준다). */
    fun applyPlan(list: List<Event>, plan: Plan, now: String = Events.nowIso()): Pair<List<Event>, ApplyResult> {
        var out = ArrayList(list)
        var deleted = 0
        var linked = 0
        var updated = 0
        var created = 0
        var filled = 0
        var ignored = 0

        for (id in plan.deletes) {
            val idx = out.indexOfFirst { it.id == id }
            if (idx >= 0) {
                out.removeAt(idx)
                deleted++
            }
        }
        for (lk in plan.links) {
            val i = out.indexOfFirst { it.id == lk.id }
            if (i >= 0 && out[i].googleEventId.isEmpty()) {
                val e = out[i]
                out[i] = e.copy(
                    googleEventId = lk.gid,
                    googleUpdated = lk.updated.ifEmpty { e.googleUpdated },
                    recurring = Events.clean(lk.recurring.ifEmpty { e.recurring }, 200),
                    googleRecurringId = Events.clean(lk.recurring.ifEmpty { e.googleRecurringId }, 200),
                    googleSig = e.signature,
                )
                linked++
            }
        }
        for ((id, r) in plan.updates) {
            val i = out.indexOfFirst { it.id == id }
            if (i < 0) continue
            val e = out[i]
            val next = e.copy(
                title = r.title,
                memo = r.memo,
                date = r.date,
                time = r.time,
                endDate = r.endDate,
                kind = r.kind,
                recurring = Events.clean(r.recurring, 200),
                googleRecurringId = Events.clean(r.recurring, 200),
                googleEventId = r.id,
                googleUpdated = r.updated,
                gcalEventType = r.eventType,
            ).let { it.copy(googleSig = it.signature) }
            out[i] = next
            updated++
        }
        for (c in plan.creates) {
            val seeded = if (c.recurring.isNotEmpty() && c.secretaryId.isNotEmpty()) {
                out.firstOrNull {
                    it.id == c.secretaryId && it.recurring.isEmpty() && it.date == c.date
                }
            } else null
            if (seeded != null) {
                val i = out.indexOfFirst { it.id == seeded.id }
                val next = seeded.copy(
                    title = c.title,
                    date = c.date,
                    time = c.time,
                    endDate = c.endDate,
                    memo = c.memo.ifEmpty { seeded.memo },
                    kind = c.kind,
                    recurring = c.recurring,
                    googleRecurringId = c.recurring,
                    googleEventId = c.id,
                    googleUpdated = c.updated,
                    gcalEventType = c.eventType,
                ).let { it.copy(googleSig = it.signature) }
                out[i] = next
                linked++
                continue
            }
            val item = Event(
                id = Events.newId(),
                date = c.date,
                time = c.time,
                endDate = c.endDate,
                title = c.title,
                kind = c.kind,
                memo = c.memo,
                createdAt = now,
                recurring = c.recurring,
                googleRecurringId = c.recurring,
                googleEventId = c.id,
                googleUpdated = c.updated,
                gcalEventType = c.eventType,
            ).let { it.copy(googleSig = it.signature) }
            if (out.size < Events.MAX_COUNT) {
                out.add(item)
                created++
            }
        }
        for (t in plan.types) {
            val i = out.indexOfFirst { it.id == t.id }
            if (i >= 0) out[i] = out[i].copy(gcalEventType = t.eventType)
        }
        for (ig in plan.ignored) {
            val i = out.indexOfFirst { it.id == ig.id }
            if (i < 0) continue
            if (out[i].gcalEventType != ig.eventType) out[i] = out[i].copy(gcalEventType = ig.eventType)
            ignored++
        }
        for (fx in plan.fills) {
            val i = out.indexOfFirst { it.id == fx.id }
            if (i < 0) continue
            var e = out[i]
            var changed = false
            if (e.seriesKey != fx.recurring) {
                e = e.copy(
                    recurring = Events.clean(fx.recurring, 200),
                    googleRecurringId = Events.clean(fx.recurring, 200),
                )
                changed = true
            }
            val wantEnd = if (fx.endDate.isNotEmpty() && fx.endDate > e.date) fx.endDate else ""
            if (e.endDate != wantEnd) {
                e = e.copy(endDate = wantEnd)
                changed = true
            }
            if (changed) {
                out[i] = e.copy(googleSig = e.signature)
                filled++
            }
        }
        return out to ApplyResult(deleted, linked, updated, created, filled, ignored)
    }

    /** POST·PATCH 응답을 받은 뒤 연결 정보를 새로 새긴다. */
    fun markPushed(e: Event, remote: JsonValue.Obj?): Event {
        val gid = Events.clean(remote?.string("id"), 200).ifEmpty { e.googleEventId }
        val updated = Events.isoOr(remote?.string("updated"), "")
        var recurring = e.recurring
        var googleRecurring = e.googleRecurringId
        val remRecurring = remote?.string("recurringEventId")
        if (remRecurring != null) {
            recurring = Events.clean(remRecurring, 200)
            googleRecurring = recurring
        }
        val next = e.copy(
            googleEventId = gid,
            googleUpdated = updated.ifEmpty { e.googleUpdated },
            recurring = recurring,
            googleRecurringId = googleRecurring,
        )
        return next.copy(googleSig = next.signature, googleRruleSig = Rrule.googleSig(next))
    }

    /** 구글이 준 오류 이유(rateLimitExceeded·quotaExceeded 등). */
    fun errorReason(body: String?): String {
        val obj = Json.parseObjectOrNull(body) ?: return ""
        val error = obj.obj("error") ?: obj
        val errors = error.arr("errors")
        val first = errors?.items?.firstOrNull() as? JsonValue.Obj
        val reason = first?.string("reason")
        if (!reason.isNullOrEmpty()) return reason
        return error.string("status") ?: error.string("message") ?: error.string("error") ?: ""
    }

    /** 구글이 준 구체적인 오류 사유(`error.message`). */
    fun errorDetail(body: String?): String {
        val obj = Json.parseObjectOrNull(body) ?: return ""
        val error = obj.obj("error") ?: obj
        val msg = error.string("message").orEmpty()
        val reason = errorReason(body)
        return when {
            msg.isNotEmpty() && reason.isNotEmpty() && msg != reason -> "$msg ($reason)"
            msg.isNotEmpty() -> msg
            else -> reason
        }
    }

    /** 4xx 중 다시 보내도 결과가 같은 오류 — 큐에 남겨 두면 '올릴 N' 이 영원히 남는다. */
    fun isPermanentFailure(status: Int, body: String?): Boolean {
        if (status == 429 || status == 408 || status == 401) return false
        if (status == 403) return !Regex("rateLimit|userRateLimit|quotaExceeded", RegexOption.IGNORE_CASE)
            .containsMatchIn(errorReason(body))
        return status == 400 || status == 404 || status == 405 || status == 409 || status == 410 || status == 422
    }

    /** 구글 오류 → 화면에 보여 줄 한국어. */
    fun errorText(status: Int, body: String?, offline: Boolean = false): String {
        if (offline) return "인터넷 연결을 확인해 주세요"
        val reason = errorReason(body)
        val detail = errorDetail(body)
        val base = when {
            status == 401 -> "구글 인증이 끝났어요. 다시 연결해 주세요"
            status == 403 -> if (Regex("rateLimit|userRateLimit|quota", RegexOption.IGNORE_CASE).containsMatchIn(reason)) {
                "구글 요청 한도에 걸렸어요. 잠시 뒤 다시 시도해 주세요"
            } else {
                "구글 캘린더 접근이 거부됐어요. 승인된 사용자·원본 설정을 확인해 주세요"
            }

            status == 429 -> "구글 요청이 너무 많아요. 잠시 뒤 다시 시도해 주세요"
            status == 400 -> "구글이 이 일정을 받아들이지 않았어요"
            status == 404 -> "구글에서 이 일정을 찾지 못했어요(이미 지워졌을 수 있어요)"
            status > 0 -> "구글 캘린더와 통신하지 못했어요 (오류 $status)"
            else -> "구글 캘린더 동기화에 실패했어요"
        }
        return if (detail.isNotEmpty() && status in 400..499) "$base · $detail" else base
    }
}
