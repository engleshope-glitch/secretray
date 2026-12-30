package com.calendarmanager.calendar.core

/**
 * 반복 시리즈 묶음 — 웹 v1.6/v1.12 의 `sSeriesIndex`·`sGroupRecurringEvents`·
 * `sGenerateSeries`·`sTopUpSeries` 를 옮겼다.
 *
 * - 목록 탭은 같은 시리즈를 **대표 회차 한 줄**로 묶어 보여 준다.
 * - 달력 탭은 회차를 모두 그린다(묶지 않는다).
 * - 우리가 만든 시리즈는 머리(`rrule`) + 회차(`localSeries`)로 저장하고,
 *   회차는 구글에 따로 올리지 않는다.
 */
object Series {

    data class Info(
        /** 시리즈 키 — 머리 id 또는 구글 recurringEventId. */
        val key: String,
        val members: List<Event>,
        /** 우리가 만든 시리즈의 머리(rrule 이 있는 일정). 구글 시리즈는 null. */
        val master: Event?,
        /** 화면에 남길 대표 회차. */
        val representative: Event?,
        /** 배지 주기(`매주` 등). */
        val period: String,
        /** 배지 끝 표시(`계속`/`6회`). 알 수 없으면 "". */
        val endLabel: String,
    ) {
        val count: Int get() = members.size

        /** `🔁 반복 · 매주 · 6회` — 날짜는 넣지 않는다(방울님 확정 기준). */
        val badge: String get() = representative?.let { Rrule.badge(it, period, endLabel) }.orEmpty()
    }

    /** 같은 시리즈(머리 + 회차)를 한 번에 계산한다. */
    fun index(list: List<Event>, todayKey: String): Map<String, Info> {
        val groups = LinkedHashMap<String, MutableList<Event>>()
        for (e in list) {
            val key = e.seriesKey
            if (key.isEmpty()) continue
            groups.getOrPut(key) { ArrayList() }.add(e)
        }
        val out = LinkedHashMap<String, Info>()
        for ((key, group) in groups) {
            val members = Events.sort(group)
            val master = members.firstOrNull { it.rrule.isNotEmpty() }
            val spec = master?.let { Rrule.parse(it.rrule) }
            val supported = master != null && Rrule.isSupported(master.rrule)
            val period = if (spec != null && supported) Rrule.periodLabel(spec) else Rrule.inferPeriod(members)
            val end = if (master != null && spec != null && supported) Rrule.endLabel(spec, master.date, master.time) else ""
            out[key] = Info(
                key = key,
                members = members,
                master = master,
                representative = pick(members, todayKey),
                period = period,
                endLabel = end,
            )
        }
        return out
    }

    fun members(list: List<Event>, key: String): List<Event> =
        Events.sort(list.filter { it.seriesKey == key && key.isNotEmpty() })

    fun masterOf(list: List<Event>, key: String): Event? =
        list.firstOrNull { it.id == key && it.rrule.isNotEmpty() }

    /** 목록에 남길 대표 회차 — 오늘 이후 가장 가까운 회차, 모두 지났으면 가장 최근 회차. */
    fun pick(instances: List<Event>, todayKey: String): Event? {
        if (instances.isEmpty()) return null
        val sorted = Events.sort(instances)
        return sorted.firstOrNull { it.endKey >= todayKey } ?: sorted.last()
    }

    /** 같은 시리즈는 대표 회차 1건만 남기고 나머지를 감춘다. */
    fun group(list: List<Event>, todayKey: String): List<Event> {
        val groups = LinkedHashMap<String, MutableList<Event>>()
        val out = ArrayList<Event>()
        for (e in Events.sort(list)) {
            val key = e.seriesKey
            if (key.isEmpty()) out.add(e) else groups.getOrPut(key) { ArrayList() }.add(e)
        }
        for (group in groups.values) {
            pick(group, todayKey)?.let { out.add(it) }
        }
        return Events.sort(out)
    }

    /** 오늘 / 다가오는 / 지난 세 묶음. 목록 탭은 기본으로 시리즈를 묶는다. */
    fun buckets(
        list: List<Event>,
        todayKey: String,
        filter: EventFilter,
        groupRecurring: Boolean = true,
        anniversary: AnniversaryDisplay = AnniversaryDisplay.DEFAULT,
    ): Buckets {
        var rows = Events.sort(Events.filter(list, filter, anniversary))
        if (groupRecurring) rows = group(rows, todayKey)
        val today = ArrayList<Event>()
        val upcoming = ArrayList<Event>()
        val past = ArrayList<Event>()
        for (e in rows) {
            when {
                e.date <= todayKey && e.endKey >= todayKey -> today.add(e)
                e.date > todayKey -> upcoming.add(e)
                else -> past.add(e)
            }
        }
        return Buckets(today = today, upcoming = upcoming, past = past)
    }

    data class Buckets(val today: List<Event>, val upcoming: List<Event>, val past: List<Event>) {
        val ids: List<String> get() = (today + upcoming + past).map { it.id }
    }

    /** 고른 일정이 속한 반복 시리즈의 모든 회차를 함께 돌려준다(일괄 분류 변경용). */
    fun expandSeries(list: List<Event>, ids: Collection<String>): List<Event> {
        val want = ids.toHashSet()
        val seriesKeys = list.filter { want.contains(it.id) }
            .mapNotNull { it.seriesKey.takeIf { k -> k.isNotEmpty() } }
            .toHashSet()
        return list.filter { want.contains(it.id) || (it.seriesKey.isNotEmpty() && seriesKeys.contains(it.seriesKey)) }
    }

    data class BulkKindPlan(
        val kind: EventKind,
        val selected: Int,
        val targets: Int,
        val changedIds: List<String>,
        val unchanged: Int,
    )

    /** 일괄 분류 변경 계획 — 이미 같은 분류인 일정은 바꿀 목록에서 뺀다. */
    fun bulkKindPlan(list: List<Event>, ids: Collection<String>, kind: EventKind): BulkKindPlan {
        val targets = expandSeries(list, ids)
        val changed = ArrayList<String>()
        var unchanged = 0
        for (e in targets) {
            if (e.kind == kind) unchanged++ else changed.add(e.id)
        }
        return BulkKindPlan(kind = kind, selected = ids.size, targets = targets.size, changedIds = changed, unchanged = unchanged)
    }

    /**
     * 시리즈를 지금 설정으로 다시 펼친다(머리 저장 뒤 호출).
     * 머리는 그대로 두고 2회차부터 만든다. 기존 회차는 지우고 새로 만든다.
     */
    fun generate(
        list: List<Event>,
        master: Event,
        now: String = Events.nowIso(),
        horizonDays: Int = Rrule.HORIZON_DAYS,
        max: Int = Rrule.MAX,
    ): List<Event> {
        if (master.rrule.isEmpty()) return list
        // 특수 RRULE(Google 등)은 그대로 펼쳐 다시 만들 수 없으니 원문만 둔다.
        if (!Rrule.isSupported(master.rrule)) return list
        val spec = Rrule.parse(master.rrule)
        if (spec.mode == RepeatMode.NONE) return list
        val without = removeOccurrences(list, master.id)
        val far = Dates.addDays(Dates.todayKey(), 365)
        val fromStart = Dates.addDays(master.date, horizonDays)
        val toKey = if (fromStart > far) fromStart else far
        val dates = Rrule.dates(master.date, spec, toKey, max)
        val excluded = Events.normalizeExdates(master.exdates).toHashSet()
        val out = ArrayList(without)
        for (i in 1 until dates.size) {
            if (excluded.contains(dates[i])) continue
            if (out.size >= Events.MAX_COUNT) break
            out.add(occurrence(master, dates[i], now))
        }
        return out
    }

    /** 앱을 열 때 지나간 회차를 채운다 — 저장된 회차는 그대로 두고 빠진 날짜만 덧붙인다. */
    fun topUp(
        list: List<Event>,
        now: String = Events.nowIso(),
        horizonDays: Int = Rrule.HORIZON_DAYS,
        max: Int = Rrule.MAX,
    ): List<Event> {
        val masters = list.filter { it.rrule.isNotEmpty() }
        if (masters.isEmpty()) return list
        var out = ArrayList(list)
        for (master in masters) {
            if (!Rrule.isSupported(master.rrule)) continue
            val spec = Rrule.parse(master.rrule)
            if (spec.mode == RepeatMode.NONE) continue
            val excluded = Events.normalizeExdates(master.exdates).toHashSet()
            // `exdates` 에 들어간 날짜의 회차가 저장본에 남아 있으면 지운다(다른 기기에서 지운 회차가 되살아나지 않게).
            if (excluded.isNotEmpty()) {
                out = ArrayList(out.filterNot { it.localSeries && it.recurring == master.id && excluded.contains(it.date) })
            }
            val far = Dates.addDays(Dates.todayKey(), 365)
            val fromStart = Dates.addDays(master.date, horizonDays)
            val toKey = if (fromStart > far) fromStart else far
            val dates = Rrule.dates(master.date, spec, toKey, max)
            val have = out.filter { it.localSeries && it.recurring == master.id }.map { it.date }.toHashSet()
            for (i in 1 until dates.size) {
                if (excluded.contains(dates[i])) continue
                if (have.contains(dates[i])) continue
                if (out.size >= Events.MAX_COUNT) break
                out.add(occurrence(master, dates[i], now))
                have.add(dates[i])
            }
        }
        return out
    }

    fun removeOccurrences(list: List<Event>, masterId: String): List<Event> =
        list.filterNot { it.localSeries && it.recurring == masterId }

    // ------------------------------ 회차별 수정 · 삭제 (exdates 규약) ------------------------------

    /**
     * 이 일정을 `이 회차만` 다룰 수 있는가 — 머리(`rrule`)이거나, 로컬 머리가 있는 회차(`localSeries`).
     * 구글에서 받은 시리즈 회차(로컬 머리 없음)는 제외 날짜를 둘 곳이 없어 false.
     */
    fun canSingle(list: List<Event>, id: String): Boolean {
        val target = list.firstOrNull { it.id == id } ?: return false
        if (target.rrule.isNotEmpty()) return true
        if (!target.localSeries || target.recurring.isEmpty()) return false
        return list.any { it.id == target.recurring && it.rrule.isNotEmpty() }
    }

    /** 머리 id — 이 일정이 속한 로컬 시리즈의 머리(없으면 null). */
    fun localMasterOf(list: List<Event>, id: String): Event? {
        val target = list.firstOrNull { it.id == id } ?: return null
        if (target.rrule.isNotEmpty()) return target
        if (target.recurring.isEmpty()) return null
        return list.firstOrNull { it.id == target.recurring && it.rrule.isNotEmpty() }
    }

    /** 머리 일정에 `exdates` 날짜를 더한다(정렬·중복 제거, 이미 있으면 그대로). */
    fun withExdate(master: Event, dateKey: String): Event {
        if (Dates.parseDateKey(dateKey) == null) return master
        val next = Events.normalizeExdates(master.exdates + dateKey)
        return if (next == master.exdates) master else master.copy(exdates = next)
    }

    /** 머리 일정의 `exdates` 에서 날짜를 뺀다(되돌리기·정리용). */
    fun withoutExdate(master: Event, dateKey: String): Event {
        val next = master.exdates.filterNot { it == dateKey }
        return if (next == master.exdates) master else master.copy(exdates = next)
    }

    /**
     * 반복 규칙·시작 날짜가 바뀐 뒤: `exdates` 中 새 반복에 실제로 있는 날짜(머리 날짜 제외)만 남긴다.
     * 웹 일정수첩 v1.48 `sPruneSeriesExdates` 와 같은 규칙 — 반복을 끄거나 못 펼치는 규칙이면 비운다.
     */
    fun pruneExdates(master: Event): Event {
        if (master.rrule.isEmpty() || !Rrule.isSupported(master.rrule)) {
            return if (master.exdates.isEmpty()) master else master.copy(exdates = emptyList())
        }
        val ex = Events.normalizeExdates(master.exdates)
        if (ex.isEmpty()) return master
        val spec = Rrule.parse(master.rrule)
        if (spec.mode == RepeatMode.NONE) return master.copy(exdates = emptyList())
        val far = Dates.addDays(Dates.todayKey(), 365)
        val fromStart = Dates.addDays(master.date, Rrule.HORIZON_DAYS)
        val toKey = if (fromStart > far) fromStart else far
        val raw = Rrule.dates(master.date, spec, toKey, 400).toHashSet()
        val keep = ex.filter { it != master.date && raw.contains(it) }
        return master.copy(exdates = keep)
    }

    /**
     * 시리즈에서 한 날짜의 회차를 뺀 결과 — 웹 일정수첩 v1.48 · DesktopCalendar v1.0.45 와 같은 규칙.
     *
     * - [Occurrence]: 회차(`localSeries`)를 지우고 머리 `exdates` 에 그 날짜를 적었다.
     * - [HeadMoved]: 머리 날짜를 뺐다 — 머리를 다음 회차로 옮기고 `COUNT` 를 남은 횟수로 줄였다(회차 다시 펼침).
     * - [HeadBecameSingle]: 머리 날짜를 뺐는데 남는 회차가 하나뿐이라, 머리가 그 회차로 옮아가고 반복이 끝났다(단일 일정).
     * - [HeadEmpty]: 머리 날짜를 뺐는데 남는 회차가 없다 — 부르는 쪽에서 시리즈 전체 삭제로 다룬다.
     */
    sealed class Exclusion {
        abstract val list: List<Event>
        abstract val master: Event
        abstract val dateKey: String

        data class Occurrence(
            override val list: List<Event>,
            override val master: Event,
            override val dateKey: String,
            val removed: Event,
            val removedIndex: Int,
        ) : Exclusion()

        data class HeadMoved(
            override val list: List<Event>,
            override val master: Event,
            override val dateKey: String,
            val oldDate: String,
            val nextDate: String,
        ) : Exclusion()

        data class HeadBecameSingle(
            override val list: List<Event>,
            override val master: Event,
            override val dateKey: String,
            val oldDate: String,
            val nextDate: String,
        ) : Exclusion()

        data class HeadEmpty(
            override val list: List<Event>,
            override val master: Event,
            override val dateKey: String,
            val oldDate: String,
        ) : Exclusion()
    }

    /**
     * 시리즈에서 한 날짜의 회차를 뺀다(`exdates` 에 추가). 머리 날짜면 머리를 다음 회차로 옮긴다.
     * 로컬 머리(`rrule`)가 없거나 날짜를 찾지 못하면 null.
     */
    fun excludeDate(list: List<Event>, masterId: String, dateKey: String, now: String = Events.nowIso()): Exclusion? {
        val master = list.firstOrNull { it.id == masterId && it.rrule.isNotEmpty() } ?: return null
        if (Dates.parseDateKey(dateKey) == null) return null

        // 회차(localSeries) 날짜 — 그 회차만 빼고 exdates 에 남긴다.
        if (master.date != dateKey) {
            val oi = list.indexOfFirst { it.localSeries && it.recurring == masterId && it.date == dateKey }
            if (oi < 0) return null
            val occ = list[oi]
            val updatedMaster = withExdate(master, dateKey)
            val out = ArrayList(list)
            out.removeAt(oi)
            val mi = out.indexOfFirst { it.id == masterId }
            out[mi] = updatedMaster
            return Exclusion.Occurrence(out, updatedMaster, dateKey, occ, oi)
        }

        // 머리(rrule) 날짜 — 머리를 다음 회차로 옮긴다.
        val spec = Rrule.parse(master.rrule)
        if (!Rrule.isSupported(master.rrule) || spec.mode == RepeatMode.NONE) return null
        val oldDate = master.date
        val oldSpan = master.spanDays
        val ex = Events.normalizeExdates(master.exdates + oldDate)
        val far = Dates.addDays(Dates.todayKey(), 365)
        val fromStart = Dates.addDays(oldDate, Rrule.HORIZON_DAYS)
        val toKey = if (fromStart > far) fromStart else far
        val raw = Rrule.dates(oldDate, spec, toKey, 400)
        val exSet = ex.toHashSet()
        var nextKey = ""
        var idx = -1
        for (i in 1 until raw.size) {
            if (!exSet.contains(raw[i])) {
                nextKey = raw[i]
                idx = i
                break
            }
        }
        if (nextKey.isEmpty()) {
            val updated = master.copy(exdates = ex)
            val out = list.map { if (it.id == masterId) updated else it }
            return Exclusion.HeadEmpty(out, updated, dateKey, oldDate)
        }
        val newCount = if (spec.count > 0) spec.count - idx else 0
        if (spec.count > 0 && newCount <= 1) {
            // 남는 회차가 하나뿐 — 반복을 끝내고 그 회차 자리로 옮긴 단일 일정이 된다.
            val moved = master.copy(
                date = nextKey,
                endDate = if (oldSpan > 1) Dates.addDays(nextKey, oldSpan - 1) else "",
                rrule = "",
                exdates = emptyList(),
                googleRruleSig = "",
            )
            val out = removeOccurrences(list, masterId).map { if (it.id == masterId) moved else it }
            return Exclusion.HeadBecameSingle(out, moved, dateKey, oldDate, nextKey)
        }
        val newRrule = if (spec.count > 0) {
            master.rrule.replace(Regex("COUNT=\\d+", RegexOption.IGNORE_CASE), "COUNT=$newCount")
        } else {
            master.rrule
        }
        val keepEx = ex.filter { it > nextKey }
        val moved = master.copy(
            date = nextKey,
            endDate = if (oldSpan > 1) Dates.addDays(nextKey, oldSpan - 1) else "",
            rrule = newRrule,
            exdates = keepEx,
            googleRruleSig = "",
        )
        val base = removeOccurrences(list, masterId).map { if (it.id == masterId) moved else it }
        val out = generate(base, moved, now)
        val finalMaster = out.firstOrNull { it.id == masterId } ?: moved
        return Exclusion.HeadMoved(out, finalMaster, dateKey, oldDate, nextKey)
    }

    /** `이 회차만 수정` 결과 — 새로 만든 단일 일정([created])과 머리. */
    data class SingleEdit(
        val list: List<Event>,
        val created: Event,
        val originalDate: String,
        val masterId: String,
        /** 머리가 다음 회차로 옮겨졌거나 단일 일정으로 바뀌었는가. */
        val headMoved: Boolean,
        /** 반복이 끝나 머리 자신이 일반 일정이 되었는가(만든 일정 id = 머리 id). */
        val becameSingle: Boolean,
    )

    /**
     * `이 회차만 수정` — 원래 회차 날짜를 시리즈에서 빼고([excludeDate]), 고친 내용을 **단일 일정**으로 분리한다.
     * [build] 는 원래 회차(또는 머리)를 받아 고친 내용의 일정을 돌려준다(새 id·반복 없음은 여기서 붙인다).
     * 웹 일정수첩 v1.48 `saveEventOccurrenceOnly` 와 같은 규칙.
     */
    fun editSingle(
        list: List<Event>,
        id: String,
        now: String,
        build: (Event) -> Event,
    ): SingleEdit? {
        val target = list.firstOrNull { it.id == id } ?: return null
        val master = localMasterOf(list, id) ?: return null
        val oldDate = target.date
        val ex = excludeDate(list, master.id, oldDate, now) ?: return null
        val built = build(target)
        if (ex is Exclusion.HeadEmpty) {
            // 남는 회차가 없다 — 머리 자신을 일반 일정으로 바꿔 저장한다(웹과 같다).
            val converted = built.copy(
                id = master.id,
                recurring = "",
                googleRecurringId = "",
                localSeries = false,
                rrule = "",
                exdates = emptyList(),
                googleRruleSig = "",
                createdAt = master.createdAt,
            )
            val out = removeOccurrences(ex.list, master.id).map { if (it.id == master.id) converted else it }
            return SingleEdit(out, converted, oldDate, master.id, headMoved = false, becameSingle = true)
        }
        val created = built.copy(
            id = Events.newId(),
            recurring = "",
            googleRecurringId = "",
            localSeries = false,
            rrule = "",
            exdates = emptyList(),
            googleEventId = "",
            googleUpdated = "",
            googleSig = "",
            googleRruleSig = "",
            gcalEventType = "",
            createdAt = now,
            done = target.done,
        )
        if (ex.list.size >= Events.MAX_COUNT) return null
        val out = ArrayList(ex.list).also { it.add(created) }
        val headMoved = ex is Exclusion.HeadMoved || ex is Exclusion.HeadBecameSingle
        return SingleEdit(out, created, oldDate, master.id, headMoved = headMoved, becameSingle = false)
    }

    /** 머리에서 회차 한 건을 만든다 — 머리 내용·기간을 그대로 물려받는다. */
    private fun occurrence(master: Event, dateKey: String, now: String): Event = Event(
        id = Events.newId(),
        date = dateKey,
        time = master.time,
        endDate = if (master.spanDays > 1) Dates.addDays(dateKey, master.spanDays - 1) else "",
        title = master.title,
        kind = master.kind,
        memo = master.memo,
        important = master.important,
        createdAt = now,
        recurring = master.id,
        googleRecurringId = master.id,
        localSeries = true,
        reminder = master.reminder,
    )
}
