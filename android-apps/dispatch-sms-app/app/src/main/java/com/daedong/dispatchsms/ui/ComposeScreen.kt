package com.daedong.dispatchsms.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.daedong.dispatchsms.core.ArrivalFormat
import com.daedong.dispatchsms.core.ChipKind
import com.daedong.dispatchsms.core.Defaults
import com.daedong.dispatchsms.core.DispatchForm
import com.daedong.dispatchsms.core.PhoneFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComposeScreen(vm: DispatchViewModel, onMessage: (String) -> Unit) {
    val form = vm.form
    val data = vm.data
    val context = LocalContext.current
    var showDatePicker by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf<PickerTarget?>(null) }
    var phonePickFor by remember { mutableStateOf<PickerTarget?>(null) }

    val contactLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val target = phonePickFor ?: return@rememberLauncherForActivityResult
        phonePickFor = null
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val uri = result.data?.data
        val picked = uri?.let { runCatching { readPickedContact(context.contentResolver, it) }.getOrNull() }
        if (picked == null || picked.phone.isBlank()) {
            onMessage("연락처를 읽지 못했습니다. 번호를 직접 입력해 주세요.")
            return@rememberLauncherForActivityResult
        }
        if (target == PickerTarget.RECIPIENT) {
            vm.applyPickedRecipient(picked.name, picked.phone)
            onMessage("문자 수신자 번호를 채웠습니다.")
        } else {
            vm.applyPickedContact(picked.name, picked.phone)
            onMessage("${picked.name.ifBlank { "담당자" }} 님의 연락처를 채웠습니다.")
        }
    }

    val launchPhonePicker: (PickerTarget) -> Unit = { target ->
        phonePickFor = target
        val intent = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
        try {
            contactLauncher.launch(intent)
        } catch (e: ActivityNotFoundException) {
            phonePickFor = null
            onMessage("폰 주소록을 열 수 없습니다. 번호를 직접 입력해 주세요.")
        }
    }

    val saveCurrentAsTemplate: (ChipKind) -> Unit = { kind ->
        val value = when (kind) {
            ChipKind.VEHICLE -> form.vehicle
            ChipKind.CARGO -> form.cargo
            ChipKind.ADDRESS -> form.address
            ChipKind.LOADING -> form.loading
            ChipKind.PAYMENT -> form.payment
        }
        if (value.isBlank()) {
            onMessage("내용을 먼저 입력해 주세요.")
        } else if (vm.addChip(kind, value)) {
            onMessage("템플릿에 저장했습니다. 다음부터 [선택]에서 바로 고를 수 있어요.")
        } else {
            onMessage("이미 있는 템플릿입니다.")
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (data.templates.size > 1) {
                item {
                    TemplateSelector(
                        names = data.templates.map { it.name },
                        current = vm.activeTemplate?.name ?: "",
                        onSelect = { index -> vm.selectTemplate(data.templates[index].id) },
                    )
                }
            }

            item {
                SectionCard(title = "배차 정보") {
                    PickerField(
                        value = form.vehicle,
                        onValueChange = { value -> vm.edit { it.copy(vehicle = value) } },
                        placeholder = "예: 5톤 2대",
                        onPick = { picker = PickerTarget.VEHICLE },
                        onAdd = { saveCurrentAsTemplate(ChipKind.VEHICLE) },
                    )
                    Spacer(Modifier.height(8.dp))
                    PickerField(
                        value = form.cargo,
                        onValueChange = { value -> vm.edit { it.copy(cargo = value) } },
                        placeholder = "예: 5.3m 파렛 2개",
                        onPick = { picker = PickerTarget.CARGO },
                        onAdd = { saveCurrentAsTemplate(ChipKind.CARGO) },
                        singleLine = false,
                        minLines = 2,
                        maxLines = 5,
                    )
                    EmptyHint("물건이 여러 개면 엔터로 줄을 바꿔 여러 줄로 적을 수 있어요. 줄바꿈은 문자에도 그대로 들어갑니다.")
                }
            }

            item {
                SectionCard(title = "도착지") {
                    PickerField(
                        value = form.address,
                        onValueChange = { value -> vm.edit { it.copy(address = value) } },
                        placeholder = "도착지 주소",
                        onPick = { picker = PickerTarget.ADDRESS },
                        onAdd = { saveCurrentAsTemplate(ChipKind.ADDRESS) },
                    )
                }
            }

            item {
                SectionCard(title = "도착시간") {
                    ArrivalSection(
                        form = form,
                        onEdit = vm::edit,
                        onPickDate = { showDatePicker = true },
                    )
                }
            }

            item {
                SectionCard(
                    title = "도착지 연락처",
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MiniActionButton(
                                text = "📒 연락처",
                                onClick = { launchPhonePicker(PickerTarget.CONTACT) },
                            )
                            MiniActionButton(
                                text = "선택 ▾",
                                onClick = { picker = PickerTarget.CONTACT },
                            )
                        }
                    },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FormField(
                            value = form.contactName,
                            onValueChange = { value -> vm.edit { it.copy(contactName = value) } },
                            placeholder = "담당자 이름",
                            modifier = Modifier.weight(1f),
                        )
                        FormField(
                            value = form.contactPhone,
                            onValueChange = { value -> vm.edit { it.copy(contactPhone = value) } },
                            placeholder = "전화번호",
                            modifier = Modifier.weight(1.25f),
                            keyboardType = KeyboardType.Phone,
                        )
                    }
                    EmptyHint("📒 연락처로 폰 주소록에서 이름·번호를 한 번에 불러올 수 있어요.")
                }
            }

            item {
                SectionCard(title = "문자 옵션") {
                    Text(
                        text = "상차시간",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    PickerField(
                        value = form.loading,
                        onValueChange = { value -> vm.edit { it.copy(loading = value) } },
                        placeholder = "예: 작업완료되어있습니다.",
                        onPick = { picker = PickerTarget.LOADING },
                        onAdd = { saveCurrentAsTemplate(ChipKind.LOADING) },
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "운임",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    PickerField(
                        value = form.payment,
                        onValueChange = { value -> vm.edit { it.copy(payment = value) } },
                        placeholder = "예: 착불입니다.",
                        onPick = { picker = PickerTarget.PAYMENT },
                        onAdd = { saveCurrentAsTemplate(ChipKind.PAYMENT) },
                    )
                }
            }

            item {
                SectionCard(
                    title = "문자 수신자(받는 사람)",
                    subtitle = "여기 적은 번호가 [문자 앱 열기] 때 문자 앱의 받는 번호로 자동으로 들어갑니다.",
                    trailing = {
                        MiniActionButton(
                            text = "📒 연락처",
                            onClick = { launchPhonePicker(PickerTarget.RECIPIENT) },
                        )
                    },
                ) {
                    PickerField(
                        value = form.recipientPhone,
                        onValueChange = vm::setRecipientPhone,
                        placeholder = "예: 01012345678",
                        onPick = { picker = PickerTarget.RECIPIENT },
                        keyboardType = KeyboardType.Phone,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    if (form.recipientName.isNotBlank()) {
                        EmptyHint("받는 사람: ${form.recipientName}")
                    }
                }
            }

            item {
                SectionCard(
                    title = "완성 문자",
                    subtitle = "복사하거나 문자 앱으로 바로 보내세요.",
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = vm.message.ifBlank { "입력하면 여기에 문자가 완성됩니다." },
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            lineHeight = MaterialTheme.typography.bodyMedium.lineHeight * 1.15f,
                        )
                    }
                }
            }
        }

        ActionBar(
            onCopy = {
                val message = vm.recordEntry()
                copyDispatchToClipboard(context, message)
                onMessage("문자를 복사했습니다. 내역에도 남겼습니다.")
            },
            onSave = {
                vm.recordEntry()
                onMessage("내역에 저장했습니다.")
            },
            onSend = {
                val message = vm.recordEntry()
                openSmsApp(context, form.recipientPhone, message, onMessage)
            },
        )
    }

    if (showDatePicker) {
        val initial = ArrivalFormat.parseDate(form.arrivalDate) ?: LocalDate.now()
        DatePickerModal(
            initial = initial,
            onDismiss = { showDatePicker = false },
            onPick = { date ->
                vm.edit { it.copy(arrivalDate = date.toString(), arrivalText = "") }
                showDatePicker = false
            },
        )
    }

    picker?.let { target ->
        FieldPickerSheet(
            vm = vm,
            target = target,
            onDismiss = { picker = null },
            onMessage = onMessage,
            onPickFromPhone = if (target == PickerTarget.CONTACT || target == PickerTarget.RECIPIENT) {
                {
                    picker = null
                    launchPhonePicker(target)
                }
            } else {
                null
            },
        )
    }
}

@Composable
private fun TemplateSelector(names: List<String>, current: String, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "양식",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PickerButton(
            text = current,
            options = names,
            onSelect = { name -> onSelect(names.indexOf(name)) },
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

@Composable
private fun ArrivalSection(
    form: DispatchForm,
    onEdit: ((DispatchForm) -> DispatchForm) -> Unit,
    onPickDate: () -> Unit,
) {
    val date = ArrivalFormat.parseDate(form.arrivalDate) ?: LocalDate.now()
    val afternoon = form.arrivalHour >= 12
    val picked = ArrivalFormat.format(date, form.arrivalHour, form.arrivalMinute)
    val immediate = ArrivalFormat.isImmediate(form.arrivalText)
    val quickDates = ArrivalFormat.quickDates()

    // 대부분 내일 배차라, 달력을 열지 않고 오늘·내일·모레를 바로 고를 수 있게 합니다.
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (item in quickDates) {
            FilterChip(
                selected = form.arrivalDate == item.date.toString(),
                onClick = {
                    onEdit { it.copy(arrivalDate = item.date.toString(), arrivalText = "") }
                },
                label = { Text(ArrivalFormat.quickDateLabel(item), maxLines = 1) },
                shape = RoundedCornerShape(10.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            )
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(onClick = onPickDate, shape = RoundedCornerShape(12.dp)) {
            Icon(
                Icons.Filled.DateRange,
                contentDescription = null,
                modifier = Modifier.width(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(ArrivalFormat.formatDateLabel(date), style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.width(8.dp))
        FilterChip(
            selected = !afternoon,
            onClick = {
                if (afternoon) {
                    onEdit { it.copy(arrivalHour = (it.arrivalHour - 12).coerceIn(0, 23), arrivalText = "") }
                }
            },
            label = { Text("오전") },
            shape = RoundedCornerShape(10.dp),
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
        )
        Spacer(Modifier.width(6.dp))
        FilterChip(
            selected = afternoon,
            onClick = {
                if (!afternoon) {
                    onEdit { it.copy(arrivalHour = (it.arrivalHour + 12).coerceIn(0, 23), arrivalText = "") }
                }
            },
            label = { Text("오후") },
            shape = RoundedCornerShape(10.dp),
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PickerButton(
            text = "${ArrivalFormat.hour12(form.arrivalHour)}시",
            options = (1..12).map { "${it}시" },
            onSelect = { label ->
                val hour = label.dropLast(1).toIntOrNull()
                if (hour != null) {
                    onEdit {
                        it.copy(
                            arrivalHour = if (afternoon) (hour % 12) + 12 else hour % 12,
                            arrivalText = "",
                        )
                    }
                }
            },
        )
        PickerButton(
            text = String.format(java.util.Locale.KOREA, "%02d분", form.arrivalMinute),
            options = (0..55 step 5).map { String.format(java.util.Locale.KOREA, "%02d분", it) },
            onSelect = { label ->
                val minute = label.dropLast(1).toIntOrNull()
                if (minute != null) onEdit { it.copy(arrivalMinute = minute, arrivalText = "") }
            },
        )
        Text(
            text = ArrivalFormat.display(form.arrivalText, form.arrivalDate, form.arrivalHour, form.arrivalMinute),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }

    // 도착시간 직접 입력 + `당착` 바로 입력
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = form.arrivalText,
            onValueChange = { text -> onEdit { it.copy(arrivalText = text) } },
            modifier = Modifier.weight(1f),
            placeholder = { Text(picked, style = MaterialTheme.typography.bodyMedium) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            textStyle = MaterialTheme.typography.bodyLarge,
            trailingIcon = if (form.arrivalText.isNotEmpty()) {
                {
                    SmallIconButton(
                        icon = Icons.Filled.Close,
                        contentDescription = "직접 적은 도착시간 지우기",
                        onClick = { onEdit { it.copy(arrivalText = "") } },
                    )
                }
            } else {
                null
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            ),
        )
        FilterChip(
            selected = immediate,
            onClick = {
                onEdit { it.copy(arrivalText = if (immediate) "" else Defaults.ARRIVAL_IMMEDIATE) }
            },
            label = { Text("당착") },
            shape = RoundedCornerShape(10.dp),
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
        )
    }
    EmptyHint("‘당착’을 누르면 입력란에 바로 들어가고, 직접 적어도 그대로 문자에 들어갑니다. 비워 두면 위에서 고른 날짜·시간이 들어갑니다.")
}

@Composable
private fun ActionBar(onCopy: () -> Unit, onSave: () -> Unit, onSend: () -> Unit) {
    Surface(
        tonalElevation = 3.dp,
        shadowElevation = 8.dp,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onCopy,
                modifier = Modifier.weight(1f).height(48.dp),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 6.dp),
            ) { Text("복사") }
            OutlinedButton(
                onClick = onSave,
                modifier = Modifier.weight(1f).height(48.dp),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 6.dp),
            ) { Text("저장") }
            Button(
                onClick = onSend,
                modifier = Modifier.weight(1.7f).height(48.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = null,
                    modifier = Modifier.width(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("문자 앱 열기", maxLines = 1)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerModal(initial: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = state.selectedDateMillis
                    if (millis != null) {
                        onPick(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                    } else {
                        onDismiss()
                    }
                },
            ) { Text("확인") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    ) {
        DatePicker(state = state, showModeToggle = false)
    }
}

/** 문자 앱에 본문을 채워 엽니다. 보내기는 사용자가 문자 앱에서 직접 누릅니다. */
private fun openSmsApp(context: Context, phone: String, body: String, onMessage: (String) -> Unit) {
    val number = PhoneFormat.dialable(phone)
    val uri = Uri.parse("smsto:$number")
    val intent = Intent(Intent.ACTION_SENDTO, uri).putExtra("sms_body", body)
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        val fallback = Intent(Intent.ACTION_VIEW, Uri.parse("sms:$number")).putExtra("sms_body", body)
        try {
            context.startActivity(fallback)
        } catch (e2: ActivityNotFoundException) {
            onMessage("문자 앱을 열 수 없습니다. '복사'를 눌러 붙여넣어 주세요.")
        }
    }
}
