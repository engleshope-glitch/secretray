package com.todomanager.todo.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.todomanager.todo.core.DueFormat
import com.todomanager.todo.core.DueTone
import com.todomanager.todo.core.Todo
import com.todomanager.todo.core.TodoCategory
import com.todomanager.todo.core.TodoDue
import com.todomanager.todo.core.TodoPeriod
import com.todomanager.todo.core.Todos
import java.time.LocalDate
import java.time.ZoneId

/**
 * 할 일을 눌렀을 때 올라오는 수정 시트 — 내용·분류·**마감(반복·알림)**·고정·삭제.
 *
 * 마감 줄을 누르면 [DuePickerDialog] 가 올라와 날짜·시간·반복·알림을 한 번에 고른다.
 * 저장하면 마감까지 함께 저장되고, 목록 배지·알림 예약이 바로 따라온다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditTodoSheet(
    todo: Todo,
    categories: List<TodoCategory>,
    nowMillis: Long = System.currentTimeMillis(),
    onDismiss: () -> Unit,
    onSave: (String, String, Boolean, TodoDue?, LocalDate?) -> Unit,
    onDelete: () -> Unit,
) {
    var text by remember(todo.id) { mutableStateOf(todo.text) }
    var kind by remember(todo.id) { mutableStateOf(todo.kind) }
    var pinned by remember(todo.id) { mutableStateOf(todo.pinned) }
    var due by remember(todo.id) { mutableStateOf(todo.due) }
    /* v1.0.13: 시작일 — 체크를 끄면 null(기본은 둘 다 꺼져 있다) */
    var startOn by remember(todo.id) { mutableStateOf(todo.startDate != null) }
    var startDate by remember(todo.id) { mutableStateOf(todo.startDate) }
    var pickStart by remember(todo.id) { mutableStateOf(false) }
    var pickDue by remember(todo.id) { mutableStateOf(false) }
    val zone = remember { ZoneId.systemDefault() }
    val today = remember(nowMillis) { java.time.Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate() }
    /* 시작일이 종료일보다 뒤면 저장하지 않는다(어느 쪽을 고칠지 우리가 정할 수 없으므로) */
    val periodInvalid = startOn && startDate != null && due != null && due!!.date.isBefore(startDate)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val stamp = Todos.fullStamp(todo.createdAt)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 22.dp, end = 22.dp, bottom = 20.dp)
                .imePadding(),
        ) {
            Text(
                text = "할 일 고치기",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (stamp.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "$stamp 적음 · ${if (todo.done) "완료" else "남음"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.length <= Todos.MAX_TEXT) text = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 6,
                textStyle = MaterialTheme.typography.bodyMedium,
                shape = RoundedCornerShape(14.dp),
                placeholder = { Text("할 일 내용", style = MaterialTheme.typography.bodyMedium) },
            )
            Text(
                text = "${text.length}/${Todos.MAX_TEXT}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            )

            Spacer(Modifier.height(14.dp))
            SectionLabel("구분")
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(categories, key = { "edit_${it.id}" }) { category ->
                    CategoryChip(
                        category = category,
                        selected = kind == category.id,
                        onClick = { kind = category.id },
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            SectionLabel("기간 (시작일 · 종료일)")
            Spacer(Modifier.height(6.dp))
            PeriodRow(
                label = "🗓️ 시작일",
                checked = startOn,
                text = when {
                    !startOn || startDate == null -> "누르면 시작일을 고릅니다"
                    else -> DueFormat.full(startDate!!)
                },
                tone = if (startOn) TodoPeriod.tone(startDate, null, nowMillis, zone) else null,
                onChecked = { on ->
                    startOn = on
                    if (on) {
                        if (startDate == null) startDate = today
                        /* 체크하는 순간 바로 날짜를 고르게 한다 */
                        pickStart = true
                    } else {
                        startDate = null
                    }
                },
                onClick = {
                    startOn = true
                    if (startDate == null) startDate = today
                    pickStart = true
                },
            )
            Spacer(Modifier.height(6.dp))
            PeriodRow(
                label = "🏁 종료일",
                checked = due != null,
                text = due?.let { DueFormat.summary(it) } ?: "누르면 종료일(마감)을 고릅니다",
                tone = due?.let { DueFormat.tone(it, nowMillis, zone) },
                onChecked = { on ->
                    if (on) {
                        if (due == null) due = TodoDue(date = today)
                        pickDue = true
                    } else {
                        due = null
                    }
                },
                onClick = {
                    if (due == null) due = TodoDue(date = today)
                    pickDue = true
                },
            )
            if (periodInvalid) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "종료일이 시작일보다 앞서요 — 날짜를 다시 골라 주세요",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "📌 위에 고정",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "맨 위에 먼저 보여요",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = pinned, onCheckedChange = { pinned = it })
            }

            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { onSave(text, kind, pinned, due, if (startOn) startDate else null) },
                    enabled = text.isNotBlank() && !periodInvalid,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 13.dp),
                ) {
                    Text("저장", fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text("삭제")
                }
            }
            Spacer(Modifier.size(4.dp))
        }
    }

    if (pickStart) {
        PickDateDialog(
            initial = startDate ?: today,
            title = "시작일",
            onDismiss = { pickStart = false },
            onConfirm = { picked ->
                startDate = picked
                startOn = true
                pickStart = false
            },
        )
    }

    if (pickDue) {
        DuePickerDialog(
            initial = due,
            nowMillis = nowMillis,
            onDismiss = { pickDue = false },
            onConfirm = { picked ->
                due = picked
                pickDue = false
            },
        )
    }
}

/**
 * 기간 한 줄 — 왼쪽 체크박스로 켜고 끄고, 글자를 누르면 날짜를 고른다(v1.0.13).
 *
 * 체크를 끄면 저장할 때 그 값이 빠진다(시작일·종료일 모두 기본은 **꺼짐**).
 * 켜면 `2026.12.18 (금)` 처럼 정한 날짜가 바로 보이고, 기한이 지난 종료일은 빨갛게 된다.
 */
@Composable
private fun PeriodRow(
    label: String,
    checked: Boolean,
    text: String,
    tone: DueTone?,
    onChecked: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    val accent = when (tone) {
        DueTone.OVERDUE -> MaterialTheme.colorScheme.error
        DueTone.TODAY, DueTone.TOMORROW, DueTone.SOON -> MaterialTheme.colorScheme.primary
        else -> if (checked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = label, onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.06f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, (if (checked) accent else MaterialTheme.colorScheme.outline).copy(alpha = 0.3f)),
    ) {
        Row(
            modifier = Modifier.padding(start = 4.dp, end = 12.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = onChecked,
                colors = CheckboxDefaults.colors(
                    checkedColor = MaterialTheme.colorScheme.primary,
                    uncheckedColor = MaterialTheme.colorScheme.outline,
                ),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (checked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = accent,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
