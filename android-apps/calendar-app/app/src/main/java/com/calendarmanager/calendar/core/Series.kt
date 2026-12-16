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
            val period = if (spec != null) Rrule.periodLabel(spec) else Rrule.inferPeriod(members)
            val end = if (master != null && spec != null) Rrule.endLabel(spec, master.date, master.time) else ""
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
        val spec = Rrule.parse(master.rrule)
        if (spec.mode == RepeatMode.NONE) return list
        val without = removeOccurrences(list, master.id)
        val far = Dates.addDays(Dates.todayKey(), 365)
        val fromStart = Dates.addDays(master.date, horizonDays)
        val toKey = if (fromStart > far) fromStart else far
        val dates = Rrule.dates(master.date, spec, toKey, max)
        val out = ArrayList(without)
        for (i in 1 until dates.size) {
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
        val out = ArrayList(list)
        for (master in masters) {
            val spec = Rrule.parse(master.rrule)
            if (spec.mode == RepeatMode.NONE) continue
            val far = Dates.addDays(Dates.todayKey(), 365)
            val fromStart = Dates.addDays(master.date, horizonDays)
            val toKey = if (fromStart > far) fromStart else far
            val dates = Rrule.dates(master.date, spec, toKey, max)
            val have = out.filter { it.localSeries && it.recurring == master.id }.map { it.date }.toHashSet()
            for (i in 1 until dates.size) {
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
