package com.daedong.dispatchsms.core

import com.daedong.dispatchsms.core.json.Json
import com.daedong.dispatchsms.core.json.JsonParseException
import com.daedong.dispatchsms.core.json.JsonValue
import java.time.LocalDate

/** JSON 불러오기 결과. */
sealed interface ImportResult {
    /** [exportedAt] 은 파일을 내보낸 시각(없으면 0). 미리보기에 씁니다. */
    data class Success(val data: AppData, val exportedAt: Long = 0L) : ImportResult
    data class Failure(val reason: String) : ImportResult
}

/**
 * 앱 데이터를 JSON 으로 쓰고 읽습니다.
 *
 * 저장 파일과 내보내기 파일이 같은 형식입니다.
 * ```
 * { "app": "dispatch-sms", "formatVersion": 1, "exportedAt": 1733..., "data": { ... } }
 * ```
 * 읽을 때는 없는 항목을 기본값으로 채우고, 잘못된 항목은 건너뜁니다.
 */
object StoreJson {

    const val APP = "dispatch-sms"
    const val FORMAT_VERSION = 1

    fun encode(data: AppData, exportedAt: Long = System.currentTimeMillis()): String {
        val root = JsonValue.Obj()
        root.put("app", JsonValue.of(APP))
        root.put("formatVersion", JsonValue.of(FORMAT_VERSION))
        root.put("exportedAt", JsonValue.of(exportedAt))
        root.put("data", encodeData(data))
        return Json.encode(root)
    }

    fun decode(text: String?): ImportResult {
        if (text.isNullOrBlank()) return ImportResult.Failure("파일이 비어 있습니다.")
        val root = try {
            Json.parse(text)
        } catch (e: JsonParseException) {
            return ImportResult.Failure(parseFailure(text, e))
        }
        val obj = root as? JsonValue.Obj ?: return ImportResult.Failure("JSON 최상위가 객체가 아닙니다.")
        val app = obj.string("app")
        if (app != null && app != APP) return ImportResult.Failure("배차문자 백업 파일이 아닙니다.")
        val dataObj = obj.obj("data") ?: obj
        val data = try {
            decodeData(dataObj)
        } catch (e: JsonParseException) {
            return ImportResult.Failure("데이터를 읽지 못했습니다. ${e.message ?: ""}".trim())
        }
        return ImportResult.Success(normalize(data), long(obj, "exportedAt"))
    }

    /**
     * 형식이 깨진 파일을 골랐을 때, 어느 줄이 문제인지 알려 줍니다.
     * 파서가 알려 주는 글자 위치를 줄·칸으로 바꿔 넣습니다.
     */
    private fun parseFailure(text: String, e: JsonParseException): String {
        val pos = POSITION.find(e.message ?: "")?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: return "JSON 형식이 아닙니다. 배차문자에서 내보낸 파일인지 확인해 주세요."
        val safe = pos.coerceIn(0, text.length)
        var line = 1
        var column = 1
        for (index in 0 until safe) {
            if (text[index] == '\n') {
                line++
                column = 1
            } else {
                column++
            }
        }
        return "JSON 형식이 아닙니다. ${line}번째 줄 ${column}번째 글자 부근이 잘못되었습니다."
    }

    /** 파서 메시지 끝의 `(12)` 같은 위치 표기. */
    private val POSITION = Regex("\\((\\d+)\\)")

    /** 파일 이름에 쓸 오늘 날짜. */
    fun backupFileName(today: LocalDate = LocalDate.now()): String =
        "dispatch-sms-backup-${today}.json"

    private fun encodeData(data: AppData): JsonValue.Obj {
        val o = JsonValue.Obj()
        o.put("vehicles", encodeChips(data.vehicles))
        o.put("cargos", encodeChips(data.cargos))
        o.put("addresses", encodeChips(data.addresses))
        o.put("loadingTimes", encodeChips(data.loadingTimes))
        o.put("payments", encodeChips(data.payments))
        val contacts = JsonValue.Arr()
        for (c in data.contacts) {
            contacts.add(
                JsonValue.Obj.of(
                    "id" to JsonValue.of(c.id),
                    "name" to JsonValue.of(c.name),
                    "phone" to JsonValue.of(c.phone),
                    "memo" to JsonValue.of(c.memo),
                    "address" to JsonValue.of(c.address),
                ),
            )
        }
        o.put("contacts", contacts)
        val recipients = JsonValue.Arr()
        for (r in data.recipients) {
            recipients.add(
                JsonValue.Obj.of(
                    "id" to JsonValue.of(r.id),
                    "name" to JsonValue.of(r.name),
                    "phone" to JsonValue.of(r.phone),
                ),
            )
        }
        o.put("recipients", recipients)
        val templates = JsonValue.Arr()
        for (t in data.templates) {
            templates.add(
                JsonValue.Obj.of(
                    "id" to JsonValue.of(t.id),
                    "name" to JsonValue.of(t.name),
                    "body" to JsonValue.of(t.body),
                    "builtIn" to JsonValue.of(t.builtIn),
                ),
            )
        }
        o.put("templates", templates)
        val history = JsonValue.Arr()
        for (h in data.history) {
            history.add(
                JsonValue.Obj.of(
                    "id" to JsonValue.of(h.id),
                    "createdAt" to JsonValue.of(h.createdAt),
                    "templateId" to JsonValue.of(h.templateId),
                    "templateName" to JsonValue.of(h.templateName),
                    "vehicle" to JsonValue.of(h.vehicle),
                    "cargo" to JsonValue.of(h.cargo),
                    "address" to JsonValue.of(h.address),
                    "arrivalDate" to JsonValue.of(h.arrivalDate),
                    "arrivalHour" to JsonValue.of(h.arrivalHour),
                    "arrivalMinute" to JsonValue.of(h.arrivalMinute),
                    "arrivalText" to JsonValue.of(h.arrivalText),
                    "contactName" to JsonValue.of(h.contactName),
                    "contactPhone" to JsonValue.of(h.contactPhone),
                    "loading" to JsonValue.of(h.loading),
                    "payment" to JsonValue.of(h.payment),
                    "message" to JsonValue.of(h.message),
                ),
            )
        }
        o.put("history", history)
        o.put(
            "settings",
            JsonValue.Obj.of(
                "templateId" to JsonValue.of(data.settings.templateId),
                "recipientId" to JsonValue.of(data.settings.recipientId),
                "recipientPhone" to JsonValue.of(data.settings.recipientPhone),
                "lastBackupAt" to JsonValue.of(data.settings.lastBackupAt),
            ),
        )
        return o
    }

    private fun encodeChips(chips: List<Chip>): JsonValue.Arr {
        val arr = JsonValue.Arr()
        for (chip in chips) {
            arr.add(JsonValue.Obj.of("id" to JsonValue.of(chip.id), "label" to JsonValue.of(chip.label)))
        }
        return arr
    }

    private fun decodeData(o: JsonValue.Obj): AppData = AppData(
        vehicles = decodeChips(o.arr("vehicles")),
        cargos = decodeChips(o.arr("cargos")),
        addresses = decodeChips(o.arr("addresses")),
        loadingTimes = decodeChips(o.arr("loadingTimes")),
        payments = decodeChips(o.arr("payments")),
        contacts = decodeContacts(o.arr("contacts")),
        recipients = decodeRecipients(o.arr("recipients")),
        templates = decodeTemplates(o.arr("templates")),
        history = decodeHistory(o.arr("history")),
        settings = decodeSettings(o.obj("settings")),
    )

    private fun decodeChips(arr: JsonValue.Arr?): List<Chip> {
        if (arr == null) return emptyList()
        val out = ArrayList<Chip>(arr.size)
        for (item in arr.items) {
            val obj = item as? JsonValue.Obj ?: continue
            val label = str(obj, "label").trim()
            if (label.isEmpty()) continue
            out.add(Chip(str(obj, "id").ifBlank { Ids.new("chip") }, label))
        }
        return out
    }

    private fun decodeContacts(arr: JsonValue.Arr?): List<Contact> {
        if (arr == null) return emptyList()
        val out = ArrayList<Contact>(arr.size)
        for (item in arr.items) {
            val obj = item as? JsonValue.Obj ?: continue
            val name = str(obj, "name").trim()
            val phone = str(obj, "phone").trim()
            if (name.isEmpty() && phone.isEmpty()) continue
            out.add(
                Contact(
                    id = str(obj, "id").ifBlank { Ids.new("contact") },
                    name = name,
                    phone = phone,
                    memo = str(obj, "memo"),
                    address = str(obj, "address"),
                ),
            )
        }
        return out
    }

    private fun decodeRecipients(arr: JsonValue.Arr?): List<Recipient> {
        if (arr == null) return emptyList()
        val out = ArrayList<Recipient>(arr.size)
        for (item in arr.items) {
            val obj = item as? JsonValue.Obj ?: continue
            val name = str(obj, "name").trim()
            val phone = str(obj, "phone").trim()
            if (name.isEmpty() && phone.isEmpty()) continue
            out.add(Recipient(str(obj, "id").ifBlank { Ids.new("recipient") }, name, phone))
        }
        return out
    }

    private fun decodeTemplates(arr: JsonValue.Arr?): List<Template> {
        if (arr == null) return emptyList()
        val out = ArrayList<Template>(arr.size)
        for (item in arr.items) {
            val obj = item as? JsonValue.Obj ?: continue
            val name = str(obj, "name").trim()
            val body = str(obj, "body")
            if (name.isEmpty() || body.isBlank()) continue
            out.add(
                Template(
                    id = str(obj, "id").ifBlank { Ids.new("tpl") },
                    name = name,
                    body = body,
                    builtIn = bool(obj, "builtIn"),
                ),
            )
        }
        return out
    }

    private fun decodeHistory(arr: JsonValue.Arr?): List<HistoryEntry> {
        if (arr == null) return emptyList()
        val out = ArrayList<HistoryEntry>(arr.size)
        for (item in arr.items) {
            val obj = item as? JsonValue.Obj ?: continue
            val message = str(obj, "message")
            if (message.isEmpty()) continue
            out.add(
                HistoryEntry(
                    id = str(obj, "id").ifBlank { Ids.new("hist") },
                    createdAt = long(obj, "createdAt"),
                    templateId = str(obj, "templateId"),
                    templateName = str(obj, "templateName"),
                    vehicle = str(obj, "vehicle"),
                    cargo = str(obj, "cargo"),
                    address = str(obj, "address"),
                    arrivalDate = str(obj, "arrivalDate"),
                    arrivalHour = int(obj, "arrivalHour", 7),
                    arrivalMinute = int(obj, "arrivalMinute", 0),
                    // v1.0.2 까지의 내역에는 이 항목이 없습니다. 없으면 빈 값(고른 날짜·시간 사용)으로 읽습니다.
                    arrivalText = str(obj, "arrivalText"),
                    contactName = str(obj, "contactName"),
                    contactPhone = str(obj, "contactPhone"),
                    loading = str(obj, "loading"),
                    payment = str(obj, "payment"),
                    message = message,
                ),
            )
        }
        return out.sortedByDescending { it.createdAt }
    }

    private fun decodeSettings(obj: JsonValue.Obj?): Settings = Settings(
        templateId = str(obj, "templateId", Defaults.TEMPLATE_ID),
        recipientId = str(obj, "recipientId"),
        recipientPhone = str(obj, "recipientPhone"),
        lastBackupAt = long(obj, "lastBackupAt"),
    )

    private fun str(obj: JsonValue.Obj?, key: String, def: String = ""): String =
        obj?.string(key) ?: def

    private fun bool(obj: JsonValue.Obj?, key: String): Boolean =
        (obj?.get(key) as? JsonValue.Bool)?.value ?: false

    private fun int(obj: JsonValue.Obj?, key: String, def: Int): Int =
        (obj?.get(key) as? JsonValue.Num)?.long?.toInt() ?: def

    private fun long(obj: JsonValue.Obj?, key: String, def: Long = 0L): Long =
        (obj?.get(key) as? JsonValue.Num)?.long ?: def

    /** 읽은 데이터를 앱이 쓸 수 있는 모양으로 다듬습니다. */
    fun normalize(data: AppData): AppData {
        val templateIds = HashSet<String>()
        val templates = data.templates.filter { templateIds.add(it.id) }.ifEmpty { listOf(Defaults.template()) }
        val templateId = if (templates.any { it.id == data.settings.templateId }) {
            data.settings.templateId
        } else {
            templates.first().id
        }
        // 같은 id 가 두 번 들어 있으면 목록 화면이 멈추므로 하나만 남깁니다.
        val seenHistoryIds = HashSet<String>()
        val history = data.history
            .sortedByDescending { it.createdAt }
            .filter { seenHistoryIds.add(it.id) }
            .take(HistoryOps.MAX_ENTRIES)
        return data.copy(
            templates = templates,
            history = history,
            settings = data.settings.copy(templateId = templateId),
        )
    }
}
