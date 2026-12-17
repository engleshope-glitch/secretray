package com.daedong.dispatchsms.core

import kotlin.random.Random

/** 앱이 쓰는 식별자 만들기. 기기 안에서만 쓰이므로 짧고 충돌만 없으면 됩니다. */
object Ids {
    fun new(prefix: String): String {
        val time = System.currentTimeMillis().toString(36)
        val rand = Random.nextInt(0, 0x1000000).toString(36).padStart(5, '0')
        return "$prefix-$time-$rand"
    }
}

/** 자주 쓰는 값 칩(차량·물건·상차시간·운임). */
data class Chip(val id: String, val label: String)

/** 도착지 담당자 연락처. [address] 는 그 담당자의 기본 도착지입니다. */
data class Contact(
    val id: String,
    val name: String,
    val phone: String,
    val memo: String = "",
    val address: String = "",
)

/** 배차 담당자(문자를 받는 쪽) 즐겨찾기 번호. */
data class Recipient(val id: String, val name: String, val phone: String)

/** 문자 양식. 본문에 {차량} 같은 자리표시자를 넣습니다. */
data class Template(
    val id: String,
    val name: String,
    val body: String,
    val builtIn: Boolean = false,
)

/** 생성·발송 내역 한 건. 입력 칸을 그대로 담아 두었다가 다시 불러옵니다. */
data class HistoryEntry(
    val id: String,
    val createdAt: Long,
    val templateId: String,
    val templateName: String,
    val vehicle: String = "",
    val cargo: String = "",
    val address: String = "",
    val arrivalDate: String = "",
    val arrivalHour: Int = 7,
    val arrivalMinute: Int = 30,
    /** 도착시간 칸에 직접 적은 글자(예: `당착`). 비어 있으면 날짜·시·분으로 만든 값을 씁니다. */
    val arrivalText: String = "",
    val contactName: String = "",
    val contactPhone: String = "",
    val loading: String = "",
    val payment: String = "",
    val message: String = "",
)

data class Settings(
    val templateId: String = Defaults.TEMPLATE_ID,
    val recipientId: String = "",
    val recipientPhone: String = "",
    val lastBackupAt: Long = 0L,
)

/** 앱의 모든 데이터. 이 객체 하나가 JSON 으로 저장·백업됩니다. */
data class AppData(
    val vehicles: List<Chip> = emptyList(),
    val cargos: List<Chip> = emptyList(),
    val addresses: List<Chip> = emptyList(),
    val loadingTimes: List<Chip> = emptyList(),
    val payments: List<Chip> = emptyList(),
    val contacts: List<Contact> = emptyList(),
    val recipients: List<Recipient> = emptyList(),
    val templates: List<Template> = emptyList(),
    val history: List<HistoryEntry> = emptyList(),
    val settings: Settings = Settings(),
)

/** 작성 화면의 입력 상태. 미리보기는 이 값으로 매번 새로 만듭니다. */
data class DispatchForm(
    val templateId: String = Defaults.TEMPLATE_ID,
    val vehicle: String = "",
    val cargo: String = "",
    val address: String = "",
    val arrivalDate: String = "",
    val arrivalHour: Int = 7,
    val arrivalMinute: Int = 30,
    /** 도착시간 칸에 직접 적은 글자(`당착` 등). 비어 있으면 날짜·시·분으로 만든 값을 씁니다. */
    val arrivalText: String = "",
    val contactName: String = "",
    val contactPhone: String = "",
    val loading: String = Defaults.LOADING_DONE,
    val payment: String = Defaults.PAYMENT_COLLECT,
    /** 문자를 받을 배차 담당자(내역에는 저장하지 않음). */
    val recipientName: String = "",
    val recipientPhone: String = "",
)

object Defaults {

    const val TEMPLATE_ID = "tpl-dispatch"
    const val TEMPLATE_NAME = "배차요청"

    const val LOADING_DONE = "작업완료되어있습니다."
    const val PAYMENT_COLLECT = "착불입니다."
    const val PAYMENT_PREPAID = "선불입니다."

    /** `도착시간` 칸의 `당착` 버튼이 넣는 글자. */
    const val ARRIVAL_IMMEDIATE = "당착"

    /** 앱에 기본으로 들어 있는 배차요청 양식(문구·줄바꿈 그대로). */
    val TEMPLATE_BODY: String = """
        안녕하십니까
        (주)대동건축입니다.
        배차부탁드립니다.

        배차차량 : {차량}
        {물건}

        도착지: {도착지}

        도착시간 : {도착시간}

        도착지 연락처
        {담당자}
        {연락처}

        상차시간: {상차시간}

        {운임}
    """.trimIndent()

    fun template(): Template = Template(
        id = TEMPLATE_ID,
        name = TEMPLATE_NAME,
        body = TEMPLATE_BODY,
        builtIn = true,
    )

    fun chips(prefix: String, labels: List<String>): List<Chip> =
        labels.mapIndexed { index, label -> Chip("$prefix-${index + 1}", label) }

    /** 첫 실행 때 넣어 두는 값. 모두 관리 화면에서 고치거나 지울 수 있습니다. */
    fun seed(): AppData = AppData(
        vehicles = chips("veh", listOf("1톤 1대", "2.5톤 1대", "5톤 1대", "5톤 2대", "11톤 1대")),
        cargos = chips("cgo", listOf("5.3m 파렛 2개", "5.3m 파렛 4개", "4.5m 파렛 2개")),
        loadingTimes = chips("lod", listOf(LOADING_DONE)),
        payments = chips("pay", listOf(PAYMENT_COLLECT, PAYMENT_PREPAID)),
        contacts = listOf(
            Contact(
                id = "contact-1",
                name = "주상대",
                phone = "01012345678",
                memo = "예시 연락처",
                address = "경기도 안산시 상록구 사동 1342",
            ),
        ),
        recipients = emptyList(),
        templates = listOf(template()),
        history = emptyList(),
        settings = Settings(templateId = TEMPLATE_ID),
    )
}

/** 자리표시자 목록(양식 편집 화면의 도움말 칩). */
object Placeholders {
    val ALL: List<Pair<String, String>> = listOf(
        "{차량}" to "배차차량",
        "{물건}" to "상차물건",
        "{도착지}" to "도착지 주소",
        "{도착시간}" to "도착시간(12/08(화) 오전 7시 30분 · 당착)",
        "{담당자}" to "도착지 담당자 이름",
        "{연락처}" to "담당자 전화번호",
        "{상차시간}" to "상차시간",
        "{운임}" to "착불/선불",
        "{도착일}" to "날짜와 요일(12/08(화))",
        "{날짜}" to "날짜(12/08)",
        "{요일}" to "요일(화)",
        "{오전오후}" to "오전/오후",
        "{시}" to "시(7)",
        "{분}" to "분(30)",
    )
}

object HistoryOps {

    const val MAX_ENTRIES = 300

    /**
     * 내역에 한 건을 더합니다.
     * 같은 문자를 다시 복사·발송하면 예전 건을 지우고 맨 위에 새로 넣습니다.
     */
    fun add(history: List<HistoryEntry>, entry: HistoryEntry): List<HistoryEntry> {
        val sameContent = history.filterNot { it.message == entry.message }
        val list = ArrayList<HistoryEntry>(sameContent.size + 1)
        list.add(entry)
        list.addAll(sameContent)
        return list.take(MAX_ENTRIES)
    }

    /**
     * 주소·차량·물건·담당자 이름·전화번호·본문에서 검색합니다.
     * 검색어를 자음으로만 적으면 초성으로도 찾습니다(`ㅇㅅ` → `안산`).
     */
    fun search(history: List<HistoryEntry>, query: String): List<HistoryEntry> {
        val q = query.trim()
        if (q.isEmpty()) return history
        val digits = q.filter { it.isDigit() }
        return history.filter { entry ->
            Hangul.matches(entry.address, q) ||
                Hangul.matches(entry.vehicle, q) ||
                Hangul.matches(entry.cargo, q) ||
                Hangul.matches(entry.contactName, q) ||
                (digits.isNotEmpty() && entry.contactPhone.filter { it.isDigit() }.contains(digits)) ||
                Hangul.matches(entry.message, q)
        }
    }

    /**
     * 검색어와 월(月)을 함께 걸러 냅니다.
     * [monthKey] 가 빈 글자면 모든 달을 봅니다.
     */
    fun filter(
        history: List<HistoryEntry>,
        query: String,
        monthKey: String,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): List<HistoryEntry> {
        val byMonth = if (monthKey.isBlank()) {
            history
        } else {
            history.filter { monthOf(it.createdAt, zone) == monthKey }
        }
        return search(byMonth, query)
    }

    /** 내역 한 건이 만들어진 달을 `2026-12` 모양으로. */
    fun monthOf(createdAt: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String {
        if (createdAt <= 0L) return ""
        val date = java.time.Instant.ofEpochMilli(createdAt).atZone(zone).toLocalDate()
        return String.format(java.util.Locale.KOREA, "%04d-%02d", date.year, date.monthValue)
    }

    /** 내역에 있는 달 목록(최신 달부터)과 그 달의 건수. */
    fun months(
        history: List<HistoryEntry>,
        today: java.time.LocalDate = java.time.LocalDate.now(),
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): List<MonthBucket> {
        val counts = LinkedHashMap<String, Int>()
        for (entry in history) {
            val key = monthOf(entry.createdAt, zone)
            if (key.isEmpty()) continue
            counts[key] = (counts[key] ?: 0) + 1
        }
        return counts.entries
            .sortedByDescending { it.key }
            .map { (key, count) -> MonthBucket(key, monthLabel(key, today), count) }
    }

    /** `2026-12` → 올해면 `12월`, 다른 해면 `2025년 12월`. */
    fun monthLabel(key: String, today: java.time.LocalDate = java.time.LocalDate.now()): String {
        val parts = key.split('-', limit = 2)
        val year = parts.getOrNull(0)?.toIntOrNull() ?: return key
        val month = parts.getOrNull(1)?.toIntOrNull() ?: return key
        return if (year == today.year) "${month}월" else "${year}년 ${month}월"
    }

    fun formOf(entry: HistoryEntry): DispatchForm = DispatchForm(
        templateId = entry.templateId,
        vehicle = entry.vehicle,
        cargo = entry.cargo,
        address = entry.address,
        arrivalDate = entry.arrivalDate,
        arrivalHour = entry.arrivalHour,
        arrivalMinute = entry.arrivalMinute,
        arrivalText = entry.arrivalText,
        contactName = entry.contactName,
        contactPhone = entry.contactPhone,
        loading = entry.loading,
        payment = entry.payment,
    )

    /** 최근에 쓴 도착지 주소(중복 없이 앞에서부터). */
    fun recentAddresses(history: List<HistoryEntry>, limit: Int = 6): List<String> {
        val out = LinkedHashSet<String>()
        for (entry in history) {
            val address = entry.address.trim()
            if (address.isNotEmpty()) out.add(address)
            if (out.size >= limit) break
        }
        return out.toList()
    }
}

/** 내역 한 달 묶음. [key] 는 `2026-12`, [label] 은 화면에 보이는 이름. */
data class MonthBucket(val key: String, val label: String, val count: Int)

/** 자주 쓰는 값 템플릿 묶음(작성 화면 각 입력칸의 `선택` 목록). */
enum class ChipKind(val title: String) {
    VEHICLE("배차차량"),
    CARGO("상차물건"),
    ADDRESS("도착지 주소"),
    LOADING("상차시간"),
    PAYMENT("운임"),
    ;

    fun of(data: AppData): List<Chip> = when (this) {
        VEHICLE -> data.vehicles
        CARGO -> data.cargos
        ADDRESS -> data.addresses
        LOADING -> data.loadingTimes
        PAYMENT -> data.payments
    }

    fun with(data: AppData, chips: List<Chip>): AppData = when (this) {
        VEHICLE -> data.copy(vehicles = chips)
        CARGO -> data.copy(cargos = chips)
        ADDRESS -> data.copy(addresses = chips)
        LOADING -> data.copy(loadingTimes = chips)
        PAYMENT -> data.copy(payments = chips)
    }
}

/** 연락처·번호를 보여 줄 때만 010-1234-5678 모양으로 다듬습니다(문자 본문은 원문 유지). */
object PhoneFormat {

    fun pretty(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return when {
            raw.contains("-") -> raw
            digits.length == 11 -> "${digits.substring(0, 3)}-${digits.substring(3, 7)}-${digits.substring(7)}"
            digits.length == 10 -> "${digits.substring(0, 3)}-${digits.substring(3, 6)}-${digits.substring(6)}"
            else -> raw
        }
    }

    fun dialable(raw: String): String = raw.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }

    /**
     * 폰 주소록에서 받은 번호를 앱이 쓰는 모양으로 다듬습니다.
     * 하이픈·공백·괄호를 떼고 숫자만 남기며, 국제 표기(+)는 맨 앞에만 둡니다.
     */
    fun normalize(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val digits = trimmed.filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        return if (trimmed.startsWith("+")) "+$digits" else digits
    }
}
