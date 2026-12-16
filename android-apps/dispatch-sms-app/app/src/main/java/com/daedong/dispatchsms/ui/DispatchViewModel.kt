package com.daedong.dispatchsms.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.daedong.dispatchsms.core.AppData
import com.daedong.dispatchsms.core.Chip
import com.daedong.dispatchsms.core.ChipKind
import com.daedong.dispatchsms.core.Contact
import com.daedong.dispatchsms.core.Defaults
import com.daedong.dispatchsms.core.DispatchForm
import com.daedong.dispatchsms.core.HistoryEntry
import com.daedong.dispatchsms.core.HistoryOps
import com.daedong.dispatchsms.core.Ids
import com.daedong.dispatchsms.core.ImportResult
import com.daedong.dispatchsms.core.Recipient
import com.daedong.dispatchsms.core.StoreJson
import com.daedong.dispatchsms.core.Template
import com.daedong.dispatchsms.core.TemplateRenderer
import com.daedong.dispatchsms.data.DispatchStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * 화면 상태와 저장을 맡습니다.
 * 모든 수정은 [commit] 을 거쳐 곧바로 기기 파일에 저장됩니다.
 */
class DispatchViewModel(private val store: DispatchStore) : ViewModel() {

    var data by mutableStateOf(store.load())
        private set

    var form by mutableStateOf(initialForm(data))
        private set

    var tabIndex by mutableIntStateOf(0)
        private set

    var query by mutableStateOf("")
        private set

    private var saveSeq = 0L

    val activeTemplate: Template?
        get() = data.templates.firstOrNull { it.id == form.templateId } ?: data.templates.firstOrNull()

    val message: String
        get() = TemplateRenderer.render(activeTemplate, form)

    val filteredHistory: List<HistoryEntry>
        get() = HistoryOps.search(data.history, query)

    /** 저장한 주소와 최근 쓴 주소, 연락처의 기본 도착지를 모은 선택 목록. */
    val recentAddresses: List<String>
        get() {
            val out = LinkedHashSet<String>()
            out.addAll(data.addresses.map { it.label })
            out.addAll(HistoryOps.recentAddresses(data.history, 6))
            for (contact in data.contacts) {
                if (out.size >= 12) break
                val address = contact.address.trim()
                if (address.isNotEmpty()) out.add(address)
            }
            return out.toList()
        }

    /** 내역에서 가져온, 지울 수 없는 최근 도착지(저장한 주소는 뺀 목록). */
    val recentHistoryAddresses: List<String>
        get() {
            val saved = data.addresses.map { it.label.trim() }.toSet()
            val out = LinkedHashSet<String>()
            for (address in HistoryOps.recentAddresses(data.history, 8)) {
                if (address !in saved) out.add(address)
            }
            return out.take(6)
        }

    val activeRecipient: Recipient?
        get() = data.recipients.firstOrNull { it.id == data.settings.recipientId }

    // ---------------------------------------------------------------- 작성

    fun selectTab(index: Int) {
        tabIndex = index
    }

    fun edit(block: (DispatchForm) -> DispatchForm) {
        form = block(form)
    }

    fun selectTemplate(id: String) {
        if (data.templates.none { it.id == id }) return
        form = form.copy(templateId = id)
        commit(data.copy(settings = data.settings.copy(templateId = id)))
    }

    /** 연락처 한 건을 눌렀을 때 이름·전화번호를 채우고, 기본 도착지가 있으면 주소도 채웁니다. */
    fun applyContact(contact: Contact) {
        form = form.copy(
            contactName = contact.name,
            contactPhone = contact.phone,
            address = if (contact.address.isNotBlank()) contact.address else form.address,
        )
    }

    fun selectRecipient(recipient: Recipient?) {
        form = form.copy(
            recipientName = recipient?.name ?: "",
            recipientPhone = recipient?.phone ?: "",
        )
        commit(
            data.copy(
                settings = data.settings.copy(
                    recipientId = recipient?.id ?: "",
                    recipientPhone = recipient?.phone ?: "",
                ),
            ),
        )
    }

    fun setRecipientPhone(phone: String) {
        form = form.copy(recipientPhone = phone)
    }

    /** 폰 주소록에서 고른 담당자를 도착지 연락처에 채웁니다. */
    fun applyPickedContact(name: String, phone: String) {
        form = form.copy(
            contactName = name.ifBlank { form.contactName },
            contactPhone = phone,
        )
    }

    /** 폰 주소록에서 고른 번호를 문자 수신자에 채웁니다. */
    fun applyPickedRecipient(name: String, phone: String) {
        form = form.copy(recipientName = name, recipientPhone = phone)
    }

    /** 지금 입력값을 내역 한 건으로 만듭니다. */
    private fun entryFromForm(): HistoryEntry {
        val template = activeTemplate
        return HistoryEntry(
            id = Ids.new("hist"),
            createdAt = System.currentTimeMillis(),
            templateId = template?.id ?: "",
            templateName = template?.name ?: "",
            vehicle = form.vehicle.trim(),
            cargo = form.cargo.trim(),
            address = form.address.trim(),
            arrivalDate = form.arrivalDate,
            arrivalHour = form.arrivalHour,
            arrivalMinute = form.arrivalMinute,
            arrivalText = form.arrivalText.trim(),
            contactName = form.contactName.trim(),
            contactPhone = form.contactPhone.trim(),
            loading = form.loading.trim(),
            payment = form.payment.trim(),
            message = message,
        )
    }

    /** 복사·저장·발송할 때 내역에 남깁니다. 남긴 본문을 돌려줍니다. */
    fun recordEntry(): String {
        val entry = entryFromForm()
        commit(data.copy(history = HistoryOps.add(data.history, entry)))
        return entry.message
    }

    fun openHistory(entry: HistoryEntry) {
        form = HistoryOps.formOf(entry)
        tabIndex = 0
    }

    fun updateQuery(text: String) {
        query = text
    }

    fun deleteHistory(id: String) {
        commit(data.copy(history = data.history.filterNot { it.id == id }))
    }

    fun clearHistory() {
        commit(data.copy(history = emptyList()))
    }

    // ---------------------------------------------------------------- 양식

    fun saveTemplate(id: String?, name: String, body: String) {
        val cleanName = name.trim().ifEmpty { "새 양식" }
        val cleanBody = body.trimEnd()
        if (cleanBody.isBlank()) return
        val templates = data.templates.toMutableList()
        if (id == null) {
            val created = Template(Ids.new("tpl"), cleanName, cleanBody, builtIn = false)
            templates.add(created)
            commit(data.copy(templates = templates, settings = data.settings.copy(templateId = created.id)))
            form = form.copy(templateId = created.id)
        } else {
            val index = templates.indexOfFirst { it.id == id }
            if (index < 0) return
            templates[index] = templates[index].copy(name = cleanName, body = cleanBody)
            commit(data.copy(templates = templates))
        }
    }

    fun deleteTemplate(id: String) {
        val remaining = data.templates.filterNot { it.id == id }
        if (remaining.isEmpty()) return
        val nextId = if (form.templateId == id) remaining.first().id else form.templateId
        form = form.copy(templateId = nextId)
        commit(
            data.copy(
                templates = remaining,
                settings = data.settings.copy(templateId = nextId),
            ),
        )
    }

    /** 기본 배차요청 양식을 처음 문구로 되돌립니다. */
    fun resetBuiltInTemplate() {
        val templates = data.templates.toMutableList()
        val index = templates.indexOfFirst { it.builtIn }
        if (index >= 0) {
            templates[index] = Defaults.template()
        } else {
            templates.add(0, Defaults.template())
        }
        commit(data.copy(templates = templates, settings = data.settings.copy(templateId = Defaults.TEMPLATE_ID)))
        form = form.copy(templateId = Defaults.TEMPLATE_ID)
    }

    // ---------------------------------------------------------------- 칩

    /** 템플릿을 하나 더합니다. 이미 있는 내용이면 아무것도 하지 않고 false 를 돌려줍니다. */
    fun addChip(kind: ChipKind, label: String): Boolean {
        val clean = label.trim()
        if (clean.isEmpty()) return false
        val list = kind.of(data)
        if (list.any { it.label == clean }) return false
        commit(kind.with(data, list + Chip(Ids.new("chip"), clean)))
        return true
    }

    fun updateChip(kind: ChipKind, id: String, label: String) {
        val clean = label.trim()
        if (clean.isEmpty()) return
        val list = kind.of(data).map { if (it.id == id) it.copy(label = clean) else it }
        commit(kind.with(data, list))
    }

    fun deleteChip(kind: ChipKind, id: String) {
        commit(kind.with(data, kind.of(data).filterNot { it.id == id }))
    }

    // ---------------------------------------------------------------- 연락처·수신 번호

    fun saveContact(contact: Contact) {
        val clean = contact.copy(
            name = contact.name.trim(),
            phone = contact.phone.trim(),
            memo = contact.memo.trim(),
            address = contact.address.trim(),
        )
        if (clean.name.isEmpty() && clean.phone.isEmpty()) return
        val list = data.contacts.toMutableList()
        val index = list.indexOfFirst { it.id == clean.id }
        if (index >= 0) list[index] = clean else list.add(clean)
        commit(data.copy(contacts = list))
    }

    fun deleteContact(id: String) {
        commit(data.copy(contacts = data.contacts.filterNot { it.id == id }))
    }

    fun saveRecipient(recipient: Recipient) {
        val clean = recipient.copy(name = recipient.name.trim(), phone = recipient.phone.trim())
        if (clean.name.isEmpty() && clean.phone.isEmpty()) return
        val list = data.recipients.toMutableList()
        val index = list.indexOfFirst { it.id == clean.id }
        if (index >= 0) list[index] = clean else list.add(clean)
        commit(data.copy(recipients = list))
    }

    fun deleteRecipient(id: String) {
        val settings = if (data.settings.recipientId == id) {
            data.settings.copy(recipientId = "", recipientPhone = "")
        } else {
            data.settings
        }
        commit(data.copy(recipients = data.recipients.filterNot { it.id == id }, settings = settings))
    }

    // ---------------------------------------------------------------- 백업

    fun exportJson(): String = StoreJson.encode(data)

    fun markExported() {
        commit(data.copy(settings = data.settings.copy(lastBackupAt = System.currentTimeMillis())))
    }

    fun importJson(text: String): ImportResult {
        val result = StoreJson.decode(text)
        if (result is ImportResult.Success) {
            data = result.data
            form = initialForm(result.data)
            tabIndex = 0
            persist()
        }
        return result
    }

    private fun initialForm(data: AppData): DispatchForm {
        val recipient = data.recipients.firstOrNull { it.id == data.settings.recipientId }
        return DispatchForm(
            templateId = data.settings.templateId,
            arrivalDate = LocalDate.now().toString(),
            arrivalHour = 7,
            arrivalMinute = 30,
            recipientName = recipient?.name ?: "",
            recipientPhone = recipient?.phone ?: data.settings.recipientPhone,
        )
    }

    private fun commit(newData: AppData) {
        data = newData
        persist()
    }

    private fun persist() {
        val snapshot = data
        val seq = ++saveSeq
        viewModelScope.launch(Dispatchers.IO) { store.save(snapshot, seq) }
    }

    companion object {
        fun factory(store: DispatchStore): ViewModelProvider.Factory = viewModelFactory {
            initializer { DispatchViewModel(store) }
        }
    }
}
