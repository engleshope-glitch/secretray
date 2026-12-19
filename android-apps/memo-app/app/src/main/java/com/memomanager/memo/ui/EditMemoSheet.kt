package com.memomanager.memo.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.memomanager.memo.core.Memo
import com.memomanager.memo.core.MemoColor
import com.memomanager.memo.core.MemoKindDef
import com.memomanager.memo.core.Memos

/**
 * 메모를 눌렀을 때 올라오는 수정 시트 — **제목과 내용 전체**를 함께 열어 읽고 고친다.
 * 분류(사용자가 만든 것까지)·고정·삭제도 여기서 한다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditMemoSheet(
    memo: Memo,
    kinds: List<MemoKindDef>,
    onDismiss: () -> Unit,
    onSave: (String, String, String, Boolean, MemoColor) -> Unit,
    onDelete: () -> Unit,
) {
    var title by remember(memo.id) { mutableStateOf(memo.title) }
    var body by remember(memo.id) { mutableStateOf(memo.body) }
    var kind by remember(memo.id) { mutableStateOf(memo.kind) }
    var pinned by remember(memo.id) { mutableStateOf(memo.pinned) }
    // v1.1.3 — 메모 카드 바탕 색(24색). 고른 색이 목록 카드에 그대로 칠해진다.
    var color by remember(memo.id) { mutableStateOf(memo.color) }
    val haptic = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val stamp = Memos.fullStamp(memo.createdAt)
    val bodyLimit = Memos.bodyLimit(title)
    // 제목이 없는 예전 메모는 본문 첫 줄이 제목처럼 보이므로, 그대로 두고 고칠 수 있다.
    val legacyTitle = memo.title.isBlank() && memo.displayTitle.isNotBlank()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                // `ModalBottomSheet` 가 이미 `safeDrawing`(키보드 포함) 하단 여백을 넣어 주므로
                // 여기서 `imePadding()` 을 또 걸지 않는다(걸면 키보드 높이가 두 번 빠진다).
                // 대신 스크롤 가능하게 두어 키보드가 올라와도 저장·삭제 버튼까지 닿을 수 있게 한다.
                .verticalScroll(rememberScrollState())
                .padding(start = 22.dp, end = 22.dp, bottom = 20.dp),
        ) {
            Text(
                text = "메모 고치기",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (stamp.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "$stamp 기록",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = title,
                onValueChange = { if (it.length <= Memos.MAX_TITLE) title = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                shape = RoundedCornerShape(14.dp),
                placeholder = { Text("제목 (없어도 괜찮아요)", style = MaterialTheme.typography.bodyMedium) },
            )
            if (legacyTitle) {
                Text(
                    text = "예전 메모라 제목이 비어 있어요. 내용 첫 줄이 제목처럼 보입니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = body,
                onValueChange = { if (it.length <= bodyLimit) body = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 5,
                maxLines = 10,
                textStyle = MaterialTheme.typography.bodyMedium,
                shape = RoundedCornerShape(14.dp),
                placeholder = { Text("메모 내용", style = MaterialTheme.typography.bodyMedium) },
            )
            Text(
                text = "${body.length}/$bodyLimit",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            )
            if (body.length > bodyLimit) {
                // 제목을 붙이면 한 덩어리 본문 300자 안에 맞추느라 본문이 줄어든다 — 저장 전에 알린다.
                Text(
                    text = "제목을 넣으면 본문이 ${bodyLimit}자까지만 저장돼요(지금 ${body.length}자). " +
                        "본문을 줄이거나 제목을 짧게 해 주세요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                )
            }

            Spacer(Modifier.height(14.dp))
            Text(
                text = "분류",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (def in kinds) {
                    KindChip(
                        label = def.label,
                        selected = kind == def.id,
                        color = kindAccent(def),
                        onClick = { kind = def.id },
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                text = "카드 색",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            /* v1.1.3 — 저장된 메모 색 24색을 Google Keep 처럼 카드 바탕 파스텔로 보여 주고, 여기서 바꾼다. */
            ColorSwatchGrid(
                selected = color,
                onSelect = { picked ->
                    if (picked != color) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        color = picked
                    }
                },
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
                Switch(
                    checked = pinned,
                    onCheckedChange = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        pinned = it
                    },
                )
            }

            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSave(title, body, kind, pinned, color)
                    },
                    enabled = title.isNotBlank() || body.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                ) {
                    Text("저장", fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onDelete()
                    },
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
}
