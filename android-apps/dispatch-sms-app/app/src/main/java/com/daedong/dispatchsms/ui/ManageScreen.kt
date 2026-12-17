package com.daedong.dispatchsms.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.daedong.dispatchsms.BuildConfig
import com.daedong.dispatchsms.core.BackupReminder
import com.daedong.dispatchsms.core.ImportResult
import com.daedong.dispatchsms.core.Placeholders
import com.daedong.dispatchsms.core.Template
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class ConfirmRequest(
    val title: String,
    val text: String,
    val confirmLabel: String = "지우기",
    val action: () -> Unit,
)

/**
 * 관리 탭. 템플릿(차량·물건·주소·연락처·상차시간·운임·수신 번호)은
 * 작성 화면 각 입력칸의 `선택 ▾` 시트에서 바로 관리하므로, 여기서는
 * 문자 양식과 백업·복원, 앱 정보만 다룹니다.
 */
@Composable
fun ManageScreen(vm: DispatchViewModel, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val data = vm.data

    var templateDialog by remember { mutableStateOf<Template?>(null) }
    var addTemplate by remember { mutableStateOf(false) }
    var confirmRequest by remember { mutableStateOf<ConfirmRequest?>(null) }
    var pendingImport by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(vm.exportJson().toByteArray(Charsets.UTF_8))
            }
            vm.markExported()
            onMessage("백업 파일을 저장했습니다.")
        } catch (e: IOException) {
            onMessage("파일을 저장하지 못했습니다.")
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = readText(context, uri)
        if (text == null) onMessage("파일을 읽지 못했습니다.") else pendingImport = text
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            SectionCard(
                title = "문자 양식",
                subtitle = "자주 쓰는 문구를 양식으로 저장합니다.",
                trailing = {
                    TextButton(onClick = { addTemplate = true }) { Text("추가") }
                },
            ) {
                for (template in data.templates) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = template.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                )
                                if (template.builtIn) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "기본",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            Text(
                                text = template.body.replace("\n", " "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        SmallIconButton(
                            icon = Icons.Filled.Edit,
                            contentDescription = "${template.name} 양식 수정",
                            onClick = { templateDialog = template },
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { vm.resetBuiltInTemplate(); onMessage("기본 배차요청 양식을 되돌렸습니다.") }) {
                        Text("기본 양식 복원")
                    }
                }
            }
        }

        item {
            SectionCard(
                title = "템플릿 관리",
                subtitle = "작성 화면 각 칸의 [선택 ▾]에서 바로 추가·수정·삭제합니다.",
            ) {
                val counts = listOf(
                    "차량 ${data.vehicles.size}",
                    "물건 ${data.cargos.size}",
                    "주소 ${data.addresses.size}",
                    "연락처 ${data.contacts.size}",
                    "상차시간 ${data.loadingTimes.size}",
                    "운임 ${data.payments.size}",
                    "수신 번호 ${data.recipients.size}",
                )
                HintText(counts.joinToString(" · "))
                HintText("팝업에서 `+` 를 누르면 새 템플릿, 연필을 누르면 수정, 휴지통을 누르면 삭제입니다.")
            }
        }

        item {
            SectionCard(
                title = "백업 · 복원",
                subtitle = "연락처·템플릿·양식·내역을 JSON 파일 하나로.",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            exportLauncher.launch(
                                com.daedong.dispatchsms.core.StoreJson.backupFileName(),
                            )
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) { Text("내보내기", maxLines = 1) }
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) { Text("불러오기", maxLines = 1) }
                }
                val last = data.settings.lastBackupAt
                HintText(
                    if (last > 0L) "마지막 내보내기: ${backupTime(last)}" else "아직 내보낸 적이 없습니다.",
                )
                HintText("불러오면 지금 데이터가 모두 바뀝니다. 필요하면 먼저 내보내 두세요.")

                val reminder = BackupReminder.message(last, data.history.size)
                if (reminder != null) {
                    Text(
                        text = reminder,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .background(
                                MaterialTheme.colorScheme.tertiaryContainer,
                                RoundedCornerShape(10.dp),
                            )
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }

                // 불러오기 직전 데이터를 남겨 둔 경우, 한 번은 되돌릴 수 있게 합니다.
                val snapshotAt = vm.importSnapshotAt
                if (snapshotAt > 0L) {
                    HintText("불러오기 전 데이터를 남겨 두었습니다: ${backupTime(snapshotAt)}")
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = { vm.discardImportSnapshot(); onMessage("되돌릴 사본을 지웠습니다.") }) {
                            Text("사본 지우기")
                        }
                        TextButton(
                            onClick = {
                                confirmRequest = ConfirmRequest(
                                    title = "불러오기 되돌리기",
                                    text = "지금 데이터를 ${backupTime(snapshotAt)} 상태로 되돌립니다. 불러온 내용은 사라집니다.",
                                    confirmLabel = "되돌리기",
                                ) {
                                    if (vm.undoImport()) {
                                        onMessage("불러오기 전 데이터로 되돌렸습니다.")
                                    } else {
                                        onMessage("되돌릴 사본이 없습니다.")
                                    }
                                }
                            },
                        ) { Text("되돌리기") }
                    }
                }
            }
        }

        item {
            SectionCard(title = "앱 정보") {
                InfoLine("이름", "배차문자")
                InfoLine("버전", BuildConfig.VERSION_NAME)
                InfoLine("저장 위치", "기기 안 (인터넷 사용 안 함)")
                InfoLine("내역", "${data.history.size}건 · 연락처 ${data.contacts.size}건")
            }
        }
    }

    if (addTemplate) {
        TemplateDialog(
            template = null,
            onDismiss = { addTemplate = false },
            onSave = { name, body ->
                vm.saveTemplate(null, name, body)
                addTemplate = false
                onMessage("양식을 추가했습니다.")
            },
        )
    }

    templateDialog?.let { template ->
        TemplateDialog(
            template = template,
            onDismiss = { templateDialog = null },
            onSave = { name, body ->
                vm.saveTemplate(template.id, name, body)
                templateDialog = null
                onMessage("양식을 수정했습니다.")
            },
            onDelete = {
                templateDialog = null
                confirmRequest = ConfirmRequest(
                    title = "양식 삭제",
                    text = "'${template.name}' 양식을 지울까요?",
                ) {
                    vm.deleteTemplate(template.id)
                    onMessage("양식을 지웠습니다.")
                }
            },
        )
    }

    pendingImport?.let { text ->
        // 파일을 먼저 읽어 보고, 무엇이 들어 있는지 보여 준 뒤 바꿉니다.
        val preview = remember(text) { vm.previewImport(text) }
        when (preview) {
            is ImportResult.Success -> {
                val incoming = preview.data
                AlertDialog(
                    onDismissRequest = { pendingImport = null },
                    title = { Text("백업 불러오기") },
                    text = {
                        Column {
                            Text("이 파일: 내역 ${incoming.history.size}건 · 연락처 ${incoming.contacts.size}건 · 양식 ${incoming.templates.size}개")
                            if (preview.exportedAt > 0L) {
                                Text(
                                    text = "내보낸 시각: ${backupTime(preview.exportedAt)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                            Text(
                                text = "지금 데이터(내역 ${data.history.size}건 · 연락처 ${data.contacts.size}건)가 이 내용으로 바뀝니다. 직전 데이터는 되돌릴 수 있게 남겨 둡니다.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                pendingImport = null
                                when (val result = vm.importJson(text)) {
                                    is ImportResult.Success -> onMessage(
                                        "백업을 불러왔습니다. 내역 ${result.data.history.size}건 · 연락처 ${result.data.contacts.size}건",
                                    )
                                    is ImportResult.Failure -> onMessage(result.reason)
                                }
                            },
                        ) { Text("불러오기") }
                    },
                    dismissButton = { TextButton(onClick = { pendingImport = null }) { Text("취소") } },
                )
            }
            is ImportResult.Failure -> {
                AlertDialog(
                    onDismissRequest = { pendingImport = null },
                    title = { Text("백업 파일을 읽지 못했습니다") },
                    text = {
                        Column {
                            Text(preview.reason)
                            Text(
                                text = "지금 데이터는 그대로입니다. 배차문자에서 내보낸 JSON 파일인지 확인해 주세요.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    },
                    confirmButton = { TextButton(onClick = { pendingImport = null }) { Text("확인") } },
                )
            }
        }
    }

    confirmRequest?.let { request ->
        AlertDialog(
            onDismissRequest = { confirmRequest = null },
            title = { Text(request.title) },
            text = { Text(request.text) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRequest = null
                        request.action()
                    },
                ) { Text(request.confirmLabel) }
            },
            dismissButton = { TextButton(onClick = { confirmRequest = null }) { Text("취소") } },
        )
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp),
        )
        Text(text = value, style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TemplateDialog(
    template: Template?,
    onDismiss: () -> Unit,
    onSave: (name: String, body: String) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    var name by remember { mutableStateOf(template?.name ?: "") }
    var body by remember { mutableStateOf(TextFieldValue(template?.body ?: "")) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (template == null) "양식 추가" else "양식 수정") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("양식 이름") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("문자 내용") },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    minLines = 8,
                    maxLines = 14,
                    textStyle = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "자리표시자를 누르면 커서 위치에 들어갑니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for ((token, description) in Placeholders.ALL) {
                        AssistChip(
                            onClick = { body = insertToken(body, token) },
                            label = { Text(token, style = MaterialTheme.typography.labelMedium) },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.semantics { contentDescription = description },
                        )
                    }
                }
                if (onDelete != null) {
                    TextButton(
                        onClick = onDelete,
                        modifier = Modifier.padding(top = 4.dp),
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) { Text("이 양식 지우기") }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name, body.text) },
                enabled = body.text.isNotBlank(),
            ) { Text("저장") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

private fun insertToken(value: TextFieldValue, token: String): TextFieldValue {
    val sel = value.selection
    val start = if (sel.min < 0) value.text.length else sel.min
    val end = if (sel.max < 0) value.text.length else sel.max
    val text = value.text.replaceRange(start, end, token)
    return TextFieldValue(text, TextRange(start + token.length))
}

private fun readText(context: Context, uri: android.net.Uri): String? = try {
    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
} catch (e: IOException) {
    null
}

private fun backupTime(ts: Long): String {
    val dateTime = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDateTime()
    return dateTime.format(DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm", Locale.KOREA))
}
