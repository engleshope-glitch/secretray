package com.memomanager.memo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.memomanager.memo.core.MemoColor
import com.memomanager.memo.core.MemoCounts
import com.memomanager.memo.core.MemoKindDef
import com.memomanager.memo.core.MemoKinds
import com.memomanager.memo.core.MemoPalette

/** 분류 이모지 — 자유 입력 대신 몇 개 중에서 고른다(빈 값 = 이모지 없음). */
private val EMOJIS = listOf(
    "", "🛒", "💼", "🏠", "💡", "❤️", "✈️", "📌", "💰", "🎯", "📚", "⚽", "🍳", "🚗", "🎵",
)

/**
 * 분류 관리 시트 — 사용자가 메모 분류를 직접 **추가 · 이름/이모지/색 수정 · 삭제**한다.
 *
 * 기본 `업무`·`개인` 은 웹 `일정수첩` 과 함께 쓰는 기본 분류라 지우거나 이름을 바꾸지 않는다.
 * 맞춤 분류를 지우면 그 분류의 메모는 기본 분류 `개인` 으로 옮겨져 **하나도 사라지지 않는다**.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KindManagerSheet(
    kinds: List<MemoKindDef>,
    counts: MemoCounts,
    onDismiss: () -> Unit,
    onAdd: (String, String, MemoColor) -> KindEditResult,
    onRename: (String, String, String, MemoColor) -> KindEditResult,
    onDelete: (String) -> Boolean,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val customs = kinds.filter { !it.builtIn }
    var editingId by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var emoji by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(MemoPalette.defaultColorFor(customs.size)) }
    var error by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<MemoKindDef?>(null) }

    fun startAdd() {
        editingId = null
        name = ""
        emoji = ""
        color = MemoPalette.defaultColorFor(customs.size)
        error = ""
    }

    fun startEdit(def: MemoKindDef) {
        editingId = def.id
        name = def.name
        emoji = def.emoji
        color = def.color
        error = ""
    }

    fun message(result: KindEditResult): String = when (result) {
        KindEditResult.OK -> ""
        KindEditResult.EMPTY_NAME -> "분류 이름을 적어 주세요."
        KindEditResult.DUPLICATE -> "같은 이름의 분류가 이미 있어요."
        KindEditResult.LIMIT -> "분류는 ${MemoKinds.MAX_KINDS}개까지 만들 수 있어요."
        KindEditResult.BUILT_IN -> "기본 분류는 바꿀 수 없어요."
    }

    fun submit() {
        val result = if (editingId == null) {
            onAdd(name, emoji, color)
        } else {
            onRename(editingId!!, name, emoji, color)
        }
        if (result == KindEditResult.OK) startAdd() else error = message(result)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 22.dp, end = 22.dp, bottom = 24.dp),
        ) {
            Text(
                text = "분류 관리",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "메모를 나눠 볼 분류를 직접 만들 수 있어요. `업무`·`개인` 은 기본 분류입니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(10.dp))
            for (def in kinds) {
                val count = counts.ofKind(def.id)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = def.label,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (def.builtIn) {
                        Text(
                            text = "기본",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            text = "메모 $count",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        IconButton(onClick = { startEdit(def) }, modifier = Modifier.size(38.dp)) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "${def.name} 이름 바꾸기",
                                modifier = Modifier.size(17.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = {
                                pendingDelete = def
                                error = ""
                            },
                            modifier = Modifier.size(38.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "${def.name} 지우기",
                                modifier = Modifier.size(17.dp),
                                tint = MaterialTheme.colorScheme.outline,
                            )
                        }
                    }
                }
            }

            val target = pendingDelete
            if (target != null) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(
                            text = "「${target.name}」 분류를 지울까요?",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "메모 ${counts.ofKind(target.id)}개는 「개인」으로 옮겨지고 사라지지 않아요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    onDelete(target.id)
                                    pendingDelete = null
                                    if (editingId == target.id) startAdd()
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError,
                                ),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text("지우기")
                            }
                            TextButton(onClick = { pendingDelete = null }) { Text("취소") }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                text = if (editingId == null) "새 분류" else "분류 고치기",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (item in EMOJIS) {
                    val selected = emoji == item
                    Text(
                        text = if (item.isEmpty()) "없음" else item,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier
                            .background(
                                if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                RoundedCornerShape(999.dp),
                            )
                            .clickable { emoji = item }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = name,
                onValueChange = {
                    if (it.length <= MemoKinds.MAX_NAME) name = it
                    error = ""
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                textStyle = MaterialTheme.typography.bodyMedium,
                placeholder = { Text("분류 이름 (예: 쇼핑)", style = MaterialTheme.typography.bodyMedium) },
            )

            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "색",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = color.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${MemoColor.palette.size}색",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            ColorSwatchGrid(selected = color, onSelect = { color = it })

            if (error.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = error,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = ::submit,
                    enabled = name.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 20.dp,
                        vertical = 10.dp,
                    ),
                ) {
                    Text(
                        text = if (editingId == null) "추가" else "저장",
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (editingId != null) {
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = { startAdd() },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("취소")
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "맞춤 분류 ${customs.size}/${MemoKinds.MAX_KINDS}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text("닫기")
            }
        }
    }
}

/**
 * 분류 색 고르기 — **24색 그리드**(v1.0.11).
 *
 * `일정수첩 v1.30`·`DesktopCalendar v1.0.21` 과 같은 24색을 같은 순서로 놓는다. 한 줄에
 * [MemoColor.GRID_COLUMNS]칸(8칸)을 기본으로 하고, 시트 폭이 좁아 칸이 30dp 아래로 내려가면
 * 6칸으로 접어 손가락으로 누를 만한 크기를 지킨다. 예전 `lavender` 색을 쓰는 분류를 열었을 때만
 * 그 색이 마지막 칸으로 하나 더 나온다(고르는 24색은 그대로).
 */
@Composable
internal fun ColorSwatchGrid(
    selected: MemoColor,
    onSelect: (MemoColor) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = isSystemInDarkTheme()
    val colors = if (selected.inPalette) MemoColor.palette else MemoColor.palette + MemoColor.LAVENDER
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val gap = 6.dp
        val columns = swatchColumns(maxWidth, gap)
        val cell = minOf((maxWidth - gap * (columns - 1)) / columns, 44.dp)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            for (row in colors.chunked(columns)) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (item in row) {
                        ColorSwatch(
                            color = item,
                            selected = item == selected,
                            size = cell,
                            dark = dark,
                            onSelect = onSelect,
                        )
                    }
                }
            }
        }
    }
}

/** 한 줄에 놓을 칸 수 — 폭이 좁으면 6칸·4칸으로 접는다(칸이 30dp 아래로 내려가지 않게). */
private fun swatchColumns(width: Dp, gap: Dp): Int {
    val minCell = 30.dp
    val eight = (width - gap * (MemoColor.GRID_COLUMNS - 1)) / MemoColor.GRID_COLUMNS
    if (eight >= minCell) return MemoColor.GRID_COLUMNS
    val six = (width - gap * 5) / 6
    if (six >= minCell) return 6
    return 4
}

/** 색 한 칸 — 고른 색은 테두리 링 + 가운데 점으로 표시한다(`일정수첩 v1.30` 과 같은 표시). */
@Composable
private fun ColorSwatch(
    color: MemoColor,
    selected: Boolean,
    size: Dp,
    dark: Boolean,
    onSelect: (MemoColor) -> Unit,
) {
    val fill = Color(MemoPalette.swatchArgb(color, dark))
    val ring = MaterialTheme.colorScheme.onSurface
    Box(
        modifier = Modifier
            .size(size)
            .semantics { contentDescription = if (selected) "${color.label} (고른 색)" else color.label }
            .clickable { onSelect(color) }
            .padding(3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(fill, CircleShape)
                .then(if (selected) Modifier.border(2.dp, ring, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(Color(MemoPalette.onSwatchArgb(color, dark)), CircleShape),
                )
            }
        }
    }
}

