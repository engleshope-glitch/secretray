package com.daedong.dispatchsms.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.daedong.dispatchsms.core.Chip
import com.daedong.dispatchsms.core.ChipKind
import com.daedong.dispatchsms.core.Contact
import com.daedong.dispatchsms.core.DispatchForm
import com.daedong.dispatchsms.core.Ids
import com.daedong.dispatchsms.core.PhoneFormat
import com.daedong.dispatchsms.core.Recipient

/** 작성 화면에서 `선택 ▾` 를 눌렀을 때 여는 목록의 종류. */
enum class PickerTarget(val title: String, val addLabel: String, val emptyText: String) {
    VEHICLE("배차차량 선택", "차량 템플릿 추가", "저장된 차량이 없습니다. + 로 추가해 두면 다음부터 바로 고를 수 있어요."),
    CARGO("상차물건 선택", "물건 템플릿 추가", "저장된 물건이 없습니다. + 로 추가해 두면 다음부터 바로 고를 수 있어요."),
    ADDRESS("도착지 주소 선택", "주소 저장", "저장된 주소가 없습니다. + 로 추가하거나 직접 입력해 주세요."),
    CONTACT("도착지 담당자 선택", "연락처 추가", "저장된 담당자가 없습니다. + 로 추가하거나 폰 주소록에서 불러오세요."),
    LOADING("상차시간 선택", "상차시간 템플릿 추가", "저장된 상차시간이 없습니다. + 로 추가해 두면 다음부터 바로 고를 수 있어요."),
    PAYMENT("운임 선택", "운임 템플릿 추가", "저장된 운임이 없습니다. + 로 추가해 두면 다음부터 바로 고를 수 있어요."),
    RECIPIENT("문자 수신자 선택", "번호 추가", "저장된 번호가 없습니다. + 로 추가하거나 폰 주소록에서 불러오세요."),
    ;

    val chipKind: ChipKind?
        get() = when (this) {
            VEHICLE -> ChipKind.VEHICLE
            CARGO -> ChipKind.CARGO
            ADDRESS -> ChipKind.ADDRESS
            LOADING -> ChipKind.LOADING
            PAYMENT -> ChipKind.PAYMENT
            CONTACT, RECIPIENT -> null
        }
}

private data class SheetItem(
    val id: String,
    val label: String,
    val detail: String? = null,
    val selected: Boolean = false,
)

private data class LabelRequest(val title: String, val initial: String, val chip: Chip?)

private data class ContactRequest(val contact: Contact, val isNew: Boolean = false)

private data class RecipientRequest(val recipient: Recipient, val isNew: Boolean = false)

/**
 * 한 입력칸의 템플릿 목록을 모달 시트로 보여 줍니다.
 * 여기서 바로 고르고, `+` 로 추가하고, 연필로 고치고, 휴지통으로 지울 수 있습니다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FieldPickerSheet(
    vm: DispatchViewModel,
    target: PickerTarget,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
    onPickFromPhone: (() -> Unit)? = null,
) {
    val data = vm.data
    val form = vm.form
    val kind = target.chipKind
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var labelRequest by remember(target) { mutableStateOf<LabelRequest?>(null) }
    var contactRequest by remember(target) { mutableStateOf<ContactRequest?>(null) }
    var recipientRequest by remember(target) { mutableStateOf<RecipientRequest?>(null) }
    var confirmDelete by remember(target) { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    val items: List<SheetItem> = when {
        kind != null -> kind.of(data).map { chip ->
            SheetItem(
                id = chip.id,
                label = chip.label,
                selected = currentLabel(form, kind).trim() == chip.label.trim(),
            )
        }
        target == PickerTarget.CONTACT -> data.contacts.map { contact ->
            SheetItem(
                id = contact.id,
                label = contact.name.ifBlank { PhoneFormat.pretty(contact.phone) },
                detail = listOf(contact.phone, contact.address)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                    .ifBlank { null },
                selected = form.contactPhone.isNotBlank() &&
                    PhoneFormat.dialable(contact.phone) == PhoneFormat.dialable(form.contactPhone),
            )
        }
        else -> data.recipients.map { recipient ->
            SheetItem(
                id = recipient.id,
                label = recipient.name.ifBlank { PhoneFormat.pretty(recipient.phone) },
                detail = recipient.phone.ifBlank { null },
                selected = form.recipientPhone.isNotBlank() &&
                    PhoneFormat.dialable(recipient.phone) == PhoneFormat.dialable(form.recipientPhone),
            )
        }
    }

    val recentItems = if (target == PickerTarget.ADDRESS) {
        vm.recentHistoryAddresses.map { SheetItem(id = "recent-$it", label = it) }
    } else {
        emptyList()
    }

    val applyLabel: (String) -> Unit = { label ->
        vm.edit { applyToForm(it, target, label) }
    }

    val select: (SheetItem) -> Unit = { item ->
        when {
            kind != null -> {
                applyLabel(item.label)
                onDismiss()
            }
            target == PickerTarget.CONTACT -> {
                data.contacts.firstOrNull { it.id == item.id }?.let { contact ->
                    vm.applyContact(contact)
                    onMessage("${contact.name.ifBlank { "담당자" }} 님의 연락처를 채웠습니다.")
                }
                onDismiss()
            }
            else -> {
                data.recipients.firstOrNull { it.id == item.id }?.let { recipient ->
                    vm.selectRecipient(recipient)
                }
                onDismiss()
            }
        }
    }

    val add: () -> Unit = {
        when {
            kind != null -> labelRequest = LabelRequest(target.addLabel, currentLabel(form, kind), null)
            target == PickerTarget.CONTACT -> contactRequest = ContactRequest(
                Contact(id = "", name = form.contactName, phone = form.contactPhone),
                isNew = true,
            )
            else -> recipientRequest = RecipientRequest(
                Recipient(id = "", name = form.recipientName, phone = form.recipientPhone),
                isNew = true,
            )
        }
    }

    val edit: (SheetItem) -> Unit = { item ->
        when {
            kind != null -> kind.of(data).firstOrNull { it.id == item.id }?.let { chip ->
                labelRequest = LabelRequest("${kind.title} 템플릿 수정", chip.label, chip)
            }
            target == PickerTarget.CONTACT -> data.contacts.firstOrNull { it.id == item.id }?.let { contact ->
                contactRequest = ContactRequest(contact)
            }
            else -> data.recipients.firstOrNull { it.id == item.id }?.let { recipient ->
                recipientRequest = RecipientRequest(recipient)
            }        }
    }

    val delete: (SheetItem) -> Unit = { item ->
        when {
            kind != null -> {
                val chip = kind.of(data).firstOrNull { it.id == item.id }
                if (chip != null) {
                    confirmDelete = "'${chip.label}' 템플릿을 지울까요?" to {
                        vm.deleteChip(kind, chip.id)
                    }
                }
            }
            target == PickerTarget.CONTACT -> {
                val contact = data.contacts.firstOrNull { it.id == item.id }
                if (contact != null) {
                    confirmDelete = "'${contact.name.ifBlank { PhoneFormat.pretty(contact.phone) }}' 연락처를 지울까요?" to {
                        vm.deleteContact(contact.id)
                    }
                }
            }
            else -> {
                val recipient = data.recipients.firstOrNull { it.id == item.id }
                if (recipient != null) {
                    confirmDelete = "'${recipient.name.ifBlank { PhoneFormat.pretty(recipient.phone) }}' 번호를 지울까요?" to {
                        vm.deleteRecipient(recipient.id)
                    }
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = target.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${items.size}개",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (onPickFromPhone != null) {
                    SheetActionRow(text = "📒 폰 주소록에서 불러오기", onClick = onPickFromPhone)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                if (items.isEmpty()) {
                    Text(
                        text = target.emptyText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    )
                }

                for (item in items) {
                    SheetItemRow(
                        item = item,
                        onClick = { select(item) },
                        onEdit = { edit(item) },
                        onDelete = { delete(item) },
                    )
                }

                if (recentItems.isNotEmpty()) {
                    Text(
                        text = "최근 도착지 (내역에서)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 18.dp, top = 10.dp, bottom = 2.dp),
                    )
                    for (item in recentItems) {
                        SheetItemRow(item = item, onClick = { select(item) })
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SheetActionRow(text = "+ ${target.addLabel}", onClick = add)
            }
        }
    }

    labelRequest?.let { request ->
        LabelEditDialog(
            title = request.title,
            initial = request.initial,
            onDismiss = { labelRequest = null },
            onSave = { value ->
                labelRequest = null
                val chip = request.chip
                if (chip == null) {
                    val added = vm.addChip(kind ?: ChipKind.VEHICLE, value)
                    if (added) applyLabel(value.trim())
                    onMessage(if (added) "템플릿을 추가했습니다." else "이미 있는 템플릿입니다.")
                } else {
                    vm.updateChip(kind ?: ChipKind.VEHICLE, chip.id, value)
                    onMessage("템플릿을 고쳤습니다.")
                }
                onDismiss()
            },
            onDelete = request.chip?.let { chip ->
                {
                    labelRequest = null
                    (kind ?: ChipKind.VEHICLE).let { k ->
                        vm.deleteChip(k, chip.id)
                    }
                    onMessage("템플릿을 지웠습니다.")
                    onDismiss()
                }
            },
        )
    }

    contactRequest?.let { request ->
        ContactEditDialog(
            contact = request.contact.takeUnless { request.isNew },
            onDismiss = { contactRequest = null },
            onSave = { contact ->
                val saved = if (request.isNew) contact.copy(id = Ids.new("contact")) else contact
                vm.saveContact(saved)
                contactRequest = null
                if (request.isNew) {
                    vm.applyContact(saved)
                    onMessage("연락처를 추가했습니다.")
                } else {
                    onMessage("연락처를 고쳤습니다.")
                }
                onDismiss()
            },
            onDelete = if (request.isNew) {
                null
            } else {
                {
                    contactRequest = null
                    vm.deleteContact(request.contact.id)
                    onMessage("연락처를 지웠습니다.")
                    onDismiss()
                }
            },
        )
    }

    recipientRequest?.let { request ->
        RecipientEditDialog(
            recipient = request.recipient.takeUnless { request.isNew },
            onDismiss = { recipientRequest = null },
            onSave = { recipient ->
                val saved = if (request.isNew) recipient.copy(id = Ids.new("recipient")) else recipient
                vm.saveRecipient(saved)
                recipientRequest = null
                if (request.isNew) {
                    vm.selectRecipient(saved)
                    onMessage("번호를 추가했습니다.")
                } else {
                    onMessage("번호를 고쳤습니다.")
                }
                onDismiss()
            },
            onDelete = if (request.isNew) {
                null
            } else {
                {
                    recipientRequest = null
                    vm.deleteRecipient(request.recipient.id)
                    onMessage("번호를 지웠습니다.")
                    onDismiss()
                }
            },
        )
    }

    confirmDelete?.let { (text, action) ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("지우기") },
            text = { Text(text) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = null
                        action()
                    },
                ) { Text("지우기") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("취소") } },
        )
    }
}

private fun currentLabel(form: DispatchForm, kind: ChipKind): String = when (kind) {
    ChipKind.VEHICLE -> form.vehicle
    ChipKind.CARGO -> form.cargo
    ChipKind.ADDRESS -> form.address
    ChipKind.LOADING -> form.loading
    ChipKind.PAYMENT -> form.payment
}

private fun applyToForm(form: DispatchForm, target: PickerTarget, label: String): DispatchForm = when (target) {
    PickerTarget.VEHICLE -> form.copy(vehicle = label)
    PickerTarget.CARGO -> form.copy(cargo = label)
    PickerTarget.ADDRESS -> form.copy(address = label)
    PickerTarget.LOADING -> form.copy(loading = label)
    PickerTarget.PAYMENT -> form.copy(payment = label)
    PickerTarget.CONTACT, PickerTarget.RECIPIENT -> form
}

@Composable
private fun SheetItemRow(
    item: SheetItem,
    onClick: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(modifier = Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            if (item.selected) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f).padding(vertical = 12.dp)) {
            Text(
                text = item.label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (item.selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!item.detail.isNullOrBlank()) {
                Spacer(Modifier.height(1.dp))
                Text(
                    text = item.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onEdit != null) {
            IconButton(onClick = onEdit) {
                Icon(
                    Icons.Filled.Edit,
                    contentDescription = "${item.label} 수정",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "${item.label} 삭제",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun SheetActionRow(text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (text.startsWith("+")) {
            Icon(
                Icons.Filled.Add,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = text.removePrefix("+").trim(),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        } else {
            Text(text = text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** 차량·물건·주소·상차시간·운임처럼 글자 하나를 저장하는 템플릿 고치기 창. */
@Composable
private fun LabelEditDialog(
    title: String,
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text("내용") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (onDelete != null) {
                    TextButton(
                        onClick = onDelete,
                        modifier = Modifier.padding(top = 4.dp),
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) { Text("이 템플릿 지우기") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(value) }, enabled = value.isNotBlank()) { Text("저장") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

@Composable
private fun ContactEditDialog(
    contact: Contact?,
    onDismiss: () -> Unit,
    onSave: (Contact) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    var name by remember { mutableStateOf(contact?.name ?: "") }
    var phone by remember { mutableStateOf(contact?.phone ?: "") }
    var address by remember { mutableStateOf(contact?.address ?: "") }
    var memo by remember { mutableStateOf(contact?.memo ?: "") }
    val base = contact ?: Contact(id = "", name = "", phone = "")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (contact == null) "연락처 추가" else "연락처 수정") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("이름") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("전화번호") },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.Phone,
                    ),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("기본 도착지 (선택)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                OutlinedTextField(
                    value = memo,
                    onValueChange = { memo = it },
                    label = { Text("메모 (선택)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                if (onDelete != null) {
                    TextButton(
                        onClick = onDelete,
                        modifier = Modifier.padding(top = 4.dp),
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) { Text("이 연락처 지우기") }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(base.copy(name = name, phone = phone, address = address, memo = memo))
                },
                enabled = name.isNotBlank() || phone.isNotBlank(),
            ) { Text("저장") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

@Composable
private fun RecipientEditDialog(
    recipient: Recipient?,
    onDismiss: () -> Unit,
    onSave: (Recipient) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    var name by remember { mutableStateOf(recipient?.name ?: "") }
    var phone by remember { mutableStateOf(recipient?.phone ?: "") }
    val base = recipient ?: Recipient(id = "", name = "", phone = "")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (recipient == null) "번호 추가" else "번호 수정") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("이름 (선택)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("전화번호") },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.Phone,
                    ),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                if (onDelete != null) {
                    TextButton(
                        onClick = onDelete,
                        modifier = Modifier.padding(top = 4.dp),
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) { Text("이 번호 지우기") }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(base.copy(name = name, phone = phone)) },
                enabled = name.isNotBlank() || phone.isNotBlank(),
            ) { Text("저장") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}
