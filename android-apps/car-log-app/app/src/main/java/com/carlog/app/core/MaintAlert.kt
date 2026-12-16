package com.carlog.app.core

import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.Locale

/** 알림에 실을 한 항목의 상태. 화면(웹앱)의 '교체 필요 / 임박 / 정상' 중 알림은 앞의 둘만 쓴다. */
enum class AlertStatus(val label: String) {
    DUE("교체 필요"),
    SOON("임박"),
}

/**
 * 소모품 한 항목을 알림 문구로 바꾼 것.
 * 예) `🛢️ 엔진오일 · 아반떼 — 교체 필요 · 320km 초과`
 */
data class AlertLine(
    val status: AlertStatus,
    val vehicleName: String,
    val name: String,
    val icon: String,
    val remainKm: Int?,
    val remainDays: Long?,
) {

    /** `🛢️ 엔진오일 · 아반떼` */
    val headline: String
        get() {
            val ico = icon.ifBlank { "🔧" }
            val car = vehicleName.ifBlank { "" }
            return if (car.isEmpty()) "$ico $name" else "$ico $name · $car"
        }

    /** `D+3 지남 · 320km 초과` — 계산된 값이 없으면 빈 문자열. */
    val remainText: String
        get() {
            val parts = ArrayList<String>(2)
            remainDays?.let { d ->
                parts += if (d >= 0) "D-$d" else "D+${-d} 지남"
            }
            remainKm?.let { km ->
                parts += if (km >= 0) "${fmtInt(km)}km 남음" else "${fmtInt(-km)}km 초과"
            }
            return parts.joinToString(" · ")
        }

    /** 알림 본문 한 줄. */
    val line: String
        get() {
            val tail = remainText
            return headline + " — " + status.label + (if (tail.isEmpty()) "" else " · " + tail)
        }

    companion object {
        fun fmtInt(n: Int): String = String.format(Locale.KOREA, "%,d", n)
    }
}

/** 한 번의 점검 결과 — 교체할 것과 임박한 것. */
data class AlertReport(
    val due: List<AlertLine> = emptyList(),
    val soon: List<AlertLine> = emptyList(),
) {

    val isEmpty: Boolean get() = due.isEmpty() && soon.isEmpty()
    val count: Int get() = due.size + soon.size

    /** 알림 제목. */
    fun title(): String = when {
        due.isNotEmpty() -> "🚗 교체할 소모품 ${due.size}개가 있어요"
        soon.isNotEmpty() -> "🚗 곧 교체할 소모품 ${soon.size}개"
        else -> "🚗 소모품 점검"
    }

    /** 알림 한 줄 요약(잠금화면·상단바). */
    fun text(): String {
        val first = (due + soon).firstOrNull() ?: return "교체 시기를 확인해 보세요"
        return first.line
    }

    /** 펼쳤을 때 보이는 본문 — 최대 [MAX_LINES] 줄. */
    fun bigText(): String {
        val lines = ArrayList<String>()
        due.forEach { lines += it.line }
        if (soon.isNotEmpty()) {
            if (lines.isNotEmpty()) lines += ""
            soon.forEach { lines += it.line }
        }
        if (lines.size <= MAX_LINES) return lines.joinToString("\n")
        val shown = lines.take(MAX_LINES).toMutableList()
        shown += "…외 ${lines.size - MAX_LINES}건"
        return shown.joinToString("\n")
    }

    companion object {
        const val MAX_LINES = 6
        val EMPTY = AlertReport()
    }
}

/**
 * 저장해 둔 소모품 요약([AlertSnapshot])과 설정([AlertSettings])으로
 * "지금 무엇을 알려야 하는가" 를 계산한다. 웹앱의 `maintStatus()` 와 같은 규칙을 쓴다.
 *
 * - 교체 필요: 다음 km 를 넘었거나(`현재km ≥ 다음km`) 다음 날짜가 됐거나 지났다.
 * - 임박: 설정의 임박 기준(일/km) 안에 들어왔다.
 * - 그 밖은 알리지 않는다.
 */
object MaintAlert {

    /** 소모품 하나의 상태. 알릴 것이 없으면 null. */
    fun lineFor(item: SnapshotItem, settings: AlertSettings, today: LocalDate): AlertLine? {
        val remainDays = remainingDays(item.nextDate, today)
        val remainKm = item.nextKm?.let { it - item.odometer }

        val overdue = (remainDays != null && remainDays <= 0) || (remainKm != null && remainKm <= 0)
        if (overdue) {
            return AlertLine(
                status = AlertStatus.DUE,
                vehicleName = item.vehicleName,
                name = item.name,
                icon = item.icon,
                remainKm = remainKm,
                remainDays = remainDays,
            )
        }
        if (!settings.mode.includeSoon) return null
        val near = (remainDays != null && remainDays <= settings.mode.soonDays) ||
            (remainKm != null && remainKm <= settings.mode.soonKm)
        if (!near) return null
        return AlertLine(
            status = AlertStatus.SOON,
            vehicleName = item.vehicleName,
            name = item.name,
            icon = item.icon,
            remainKm = remainKm,
            remainDays = remainDays,
        )
    }

    /** 오늘 기준으로 알릴 소모품을 모두 모아 정렬한다(교체 필요 → 임박, 급한 순). */
    fun evaluate(items: List<SnapshotItem>, settings: AlertSettings, today: LocalDate): AlertReport {
        val lines = items.mapNotNull { lineFor(it, settings, today) }
        val due = lines.filter { it.status == AlertStatus.DUE }.sortedWith(URGENT)
        val soon = lines.filter { it.status == AlertStatus.SOON }.sortedWith(URGENT)
        return AlertReport(due, soon)
    }

    /** `2027-01-05` → 남은 일수. 오늘이면 0, 지났으면 음수. 값이 없거나 깨졌으면 null. */
    fun remainingDays(nextDate: String?, today: LocalDate): Long? {
        if (nextDate.isNullOrBlank()) return null
        return try {
            val target = LocalDate.parse(nextDate)
            java.time.temporal.ChronoUnit.DAYS.between(today, target)
        } catch (e: DateTimeParseException) {
            null
        }
    }

    private val URGENT: Comparator<AlertLine> = compareBy(
        { it.remainDays ?: Long.MAX_VALUE },
        { it.remainKm ?: Int.MAX_VALUE },
        { it.name },
    )
}
