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
import com.todomanager.todo.core.Todos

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
    onSave: (String, String, Boolean, TodoDue?) -> Unit,
    onDelete: () -> Unit,
) {
    var text by remember(todo.id) { mutableStateOf(todo.text) }
    var kind by remember(todo.id) { mutableStateOf(todo.kind) }
    var pinned by remember(todo.id) { mutableStateOf(todo.pinned) }
    var due by remember(todo.id) { mutableStateOf(todo.due) }
    var pickDue by remember(todo.id) { mutableStateOf(false) }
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
            SectionLabel("마감 · 반복 · 알림")
            Spacer(Modifier.height(6.dp))
            DueRow(
                due = due,
                nowMillis = nowMillis,
                onClick = { pickDue = true },
                onClear = { due = null },
            )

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
                    onClick = { onSave(text, kind, pinned, due) },
                    enabled = text.isNotBlank(),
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
 * 마감 한 줄 — 누르면 선택 시트가 열린다.
 * 마감이 있으면 `12.20 (일) 14:30 · 매주 · 1시간 전` 처럼 **정한 것이 한눈에** 보이고,
 * 기한이 지났으면 빨간색으로 바뀐다. 오른쪽 `✕` 로 마감만 지운다.
 */
@Composable
private fun DueRow(
    due: TodoDue?,
    nowMillis: Long,
    onClick: () -> Unit,
    onClear: () -> Unit,
) {
    val tone = due?.let { DueFormat.tone(it, nowMillis) }
    val accent = when (tone) {
        DueTone.OVERDUE -> MaterialTheme.colorScheme.error
        DueTone.TODAY, DueTone.TOMORROW, DueTone.SOON -> MaterialTheme.colorScheme.primary
        else -> if (due != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "마감 고르기", onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = when (tone) {
            DueTone.OVERDUE -> MaterialTheme.colorScheme.error.copy(alpha = 0.07f)
            null -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.07f)
        },
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.padding(start = 13.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "📅",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.width(9.dp))
            Text(
                text = if (due == null) "마감 없음 — 눌러서 날짜·알림 정하기" else DueFormat.summary(due),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (due == null) FontWeight.Normal else FontWeight.SemiBold,
                color = accent,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (due != null) {
                TextButton(onClick = onClear, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("지우기", style = MaterialTheme.typography.labelSmall)
                }
            }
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
