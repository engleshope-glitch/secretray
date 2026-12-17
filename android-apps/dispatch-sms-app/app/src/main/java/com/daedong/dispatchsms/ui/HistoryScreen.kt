package com.daedong.dispatchsms.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.daedong.dispatchsms.core.ArrivalFormat
import com.daedong.dispatchsms.core.BackupReminder
import com.daedong.dispatchsms.core.HistoryEntry
import com.daedong.dispatchsms.core.MonthBucket
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun HistoryScreen(vm: DispatchViewModel, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    var confirmClear by remember { mutableStateOf(false) }
    val list = vm.filteredHistory
    val months = vm.historyMonths
    val reminder = BackupReminder.message(vm.data.settings.lastBackupAt, vm.data.history.size)

    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = vm.query,
            onValueChange = vm::updateQuery,
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp),
            placeholder = { Text("주소·차량·담당자·초성(ㅇㅅ)으로 검색") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (vm.query.isNotEmpty()) {
                    SmallIconButton(Icons.Filled.Close, "검색어 지우기", { vm.updateQuery("") })
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            ),
        )

        if (months.isNotEmpty()) {
            MonthFilterRow(
                months = months,
                selected = vm.monthFilter,
                onSelect = vm::selectMonth,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = historyCountText(vm),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            if (vm.data.history.isNotEmpty()) {
                TextButton(onClick = { confirmClear = true }) { Text("전체 삭제") }
            }
        }

        if (reminder != null) {
            BackupBanner(text = reminder, onOpenManage = { vm.selectTab(2) })
        }

        if (list.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (vm.query.isBlank() && vm.monthFilter.isBlank()) {
                            "아직 내역이 없습니다."
                        } else {
                            "조건에 맞는 내역이 없습니다."
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "'복사'·'저장'·'문자 앱 열기'를 누르면 여기에 쌓입니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(list, key = { it.id }) { entry ->
                    HistoryCard(
                        entry = entry,
                        onClick = {
                            vm.openHistory(entry)
                            onMessage("내역을 불러왔습니다. 날짜·시간만 고쳐 다시 보내세요.")
                        },
                        onCopy = {
                            copyDispatchToClipboard(context, entry.message)
                            onMessage("이 내역의 문자를 복사했습니다.")
                        },
                        onShare = { shareDispatchText(context, entry.message, onMessage) },
                        onDelete = { vm.deleteHistory(entry.id) },
                    )
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("내역 전체 삭제") },
            text = { Text("저장된 내역 ${vm.data.history.size}건을 모두 지웁니다. 되돌릴 수 없습니다.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.clearHistory()
                        confirmClear = false
                        onMessage("내역을 모두 지웠습니다.")
                    },
                ) { Text("지우기") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("취소") } },
        )
    }
}

private fun historyCountText(vm: DispatchViewModel): String {
    val total = vm.data.history.size
    val filtered = vm.filteredHistory.size
    val month = vm.monthFilter
    return when {
        month.isBlank() && vm.query.isBlank() -> "전체 ${total}건"
        month.isBlank() -> "검색 ${filtered}건 / 전체 ${total}건"
        else -> {
            val label = vm.historyMonths.firstOrNull { it.key == month }?.label ?: month
            "$label ${filtered}건 / 전체 ${total}건"
        }
    }
}

/** `전체` + 달별 칩. 달을 눌러 그 달 내역만 봅니다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MonthFilterRow(months: List<MonthBucket>, selected: String, onSelect: (String) -> Unit) {
    LazyRow(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        contentPadding = PaddingValues(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(key = "all") {
            MonthChip(
                text = "전체",
                selected = selected.isBlank(),
                onClick = { onSelect("") },
            )
        }
        items(months, key = { it.key }) { month ->
            MonthChip(
                text = "${month.label} ${month.count}",
                selected = selected == month.key,
                onClick = { onSelect(if (selected == month.key) "" else month.key) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MonthChip(text: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text, maxLines = 1) },
        shape = RoundedCornerShape(10.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    )
}

/** 백업을 오래 안 했을 때 내역 위에 띄우는 한 줄 안내. */
@Composable
private fun BackupBanner(text: String, onOpenManage: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 8.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onOpenManage) {
                Text("백업", color = MaterialTheme.colorScheme.onTertiaryContainer)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistoryCard(
    entry: HistoryEntry,
    onClick: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = historyTime(entry.createdAt),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (entry.templateName.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = entry.templateName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(Modifier.weight(1f))
                SmallIconButton(
                    icon = Icons.Filled.Delete,
                    contentDescription = "내역 삭제",
                    onClick = { confirmDelete = true },
                )
            }
            Text(
                text = entry.address.ifBlank { "(도착지 없음)" },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 8.dp),
            )
            val arrival = ArrivalFormat.display(
                entry.arrivalText,
                entry.arrivalDate,
                entry.arrivalHour,
                entry.arrivalMinute,
            )
            val detail = listOf(
                arrival.takeIf { it.isNotBlank() }?.let { "도착 $it" },
                entry.vehicle.ifBlank { null },
                entry.cargo.replace("\n", " ").trim().ifBlank { null },
                entry.contactName.ifBlank { null },
                entry.contactPhone.ifBlank { null },
            ).filterNotNull().joinToString(" · ")
            if (detail.isNotBlank()) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp, end = 8.dp),
                )
            }
            Text(
                text = entry.message.replace("\n", " ").trim(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp, end = 8.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onCopy) { Text("복사") }
                TextButton(onClick = onShare) { Text("공유") }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("내역 삭제") },
            text = { Text("이 내역을 지울까요?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDelete()
                    },
                ) { Text("지우기") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("취소") } },
        )
    }
}

private fun historyTime(createdAt: Long): String {
    if (createdAt <= 0L) return ""
    val dateTime = Instant.ofEpochMilli(createdAt).atZone(ZoneId.systemDefault()).toLocalDateTime()
    val weekday = ArrivalFormat.weekdayKo(dateTime.toLocalDate())
    val datePart = dateTime.format(DateTimeFormatter.ofPattern("MM.dd", Locale.KOREA))
    val timePart = dateTime.format(DateTimeFormatter.ofPattern("HH:mm", Locale.KOREA))
    return "$datePart($weekday) $timePart"
}
