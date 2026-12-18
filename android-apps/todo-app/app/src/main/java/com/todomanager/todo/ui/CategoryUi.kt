package com.todomanager.todo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.todomanager.todo.core.Categories
import com.todomanager.todo.core.CategoryColor
import com.todomanager.todo.core.TodoCategory
import com.todomanager.todo.ui.theme.tnum

/** 분류 색을 화면 색으로 — 라이트/다크 팔레트는 [CategoryColor.argb] 한 곳에서 정한다. */
@Composable
fun TodoCategory.accent(): Color = Color(color.argb(isSystemInDarkTheme()))

/** 분류 배지 — `💼 업무` 를 분류 색으로. */
@Composable
fun CategoryBadge(category: TodoCategory, modifier: Modifier = Modifier) {
    val accent = category.accent()
    Text(
        text = category.label(),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = accent,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .background(accent.copy(alpha = 0.13f), RoundedCornerShape(999.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

/** 분류 고르기 칩 — 입력칸·수정 시트에서 쓴다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryChip(category: TodoCategory, selected: Boolean, onClick: () -> Unit) {
    val accent = category.accent()
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = category.label(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        },
        shape = RoundedCornerShape(999.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = accent.copy(alpha = 0.14f),
            selectedLabelColor = accent,
            containerColor = Color.Transparent,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    )
}

/** 색 고르기 칩 한 칸의 지름 — 스물네 색이 여러 줄로 깔린다. */
private val SwatchSize = 30.dp

/**
 * 색 고르기 그리드 — 스물네 색을 [columns] 칸씩 여러 줄로 깐다.
 *
 * 칩에는 **대표색**(라이트 톤)을 칠해 어느 테마에서 봐도 같은 색으로 고르게 하고, 고른 칩에는
 * **체크 표시**를 붙여 색만으로 구분하기 어려운 자리(작은 화면·색약)에서도 알 수 있게 한다.
 */
@Composable
private fun ColorGrid(
    selected: CategoryColor,
    onSelect: (CategoryColor) -> Unit,
    modifier: Modifier = Modifier,
) {
    val gap = 8.dp
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // 대화상자 폭에 맞춰 8칸 → 6칸 → 4칸. 스물네 색이 어느 쪽으로도 고르게 나뉜다.
        val columns = listOf(8, 6, 4).firstOrNull { n ->
            SwatchSize * n + gap * (n - 1) <= maxWidth
        } ?: 4
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            CategoryColor.rows(columns).forEach { rowColors ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    rowColors.forEach { option ->
                        ColorSwatch(option, option == selected) { onSelect(option) }
                    }
                }
            }
        }
    }
}

/** 색 칩 하나 — 누르면 그 색을 고른다(화면 낭독기에는 `색 · 빨강`, 고른 칩은 `선택됨`). */
@Composable
private fun ColorSwatch(option: CategoryColor, selected: Boolean, onClick: () -> Unit) {
    val fill = Color(option.argb(dark = false))
    val ink = Color(option.onColorArgb(dark = false))
    Box(
        Modifier
            .size(SwatchSize)
            .background(fill, CircleShape)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                shape = CircleShape,
            )
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = ink,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * 분류 관리 시트 — 추가·이름/이모지/색 수정·삭제.
 *
 * 삭제는 **할 일을 지우지 않는다**. 그 분류의 할 일은 `개인`(없으면 첫 분류)으로 옮겨진다.
 * 마지막 하나는 지울 수 없다(목록이 비면 탭이 사라져 할 일이 보이지 않게 되므로).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategorySheet(
    categories: List<TodoCategory>,
    countOf: (String) -> Int,
    onAdd: (String, String, CategoryColor?) -> Boolean,
    onUpdate: (String, String, String, CategoryColor) -> Boolean,
    onDelete: (String, String?) -> Boolean,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // null = 편집 중 아님, isNew = 새 분류(initial 없음)
    var editing by remember { mutableStateOf<TodoCategory?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<TodoCategory?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 22.dp, end = 22.dp, bottom = 18.dp)
                .imePadding(),
        ) {
            Text(
                text = "분류 관리",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "여기서 만든 분류가 위 탭과 홈 화면 위젯 탭에 그대로 나타나요.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))

            Column(Modifier.verticalScroll(rememberScrollState())) {
                categories.forEach { category ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editing = category }
                            .padding(vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(10.dp)
                                .background(category.accent(), CircleShape),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = category.label(),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${countOf(category.id)}개",
                            style = MaterialTheme.typography.labelSmall.tnum(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "${category.name} 고치기",
                            tint = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { creating = true },
                    enabled = categories.size < Categories.MAX,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(
                        text = if (categories.size < Categories.MAX) {
                            "＋ 새 분류 추가"
                        } else {
                            "분류는 ${Categories.MAX}개까지 만들 수 있어요"
                        },
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "이름은 ${Categories.MAX_NAME}자까지. 색은 고르지 않으면 안 쓴 색으로 정해집니다. " +
                        "분류를 지워도 그 안의 할 일은 지워지지 않고 ‘개인’(없으면 첫 분류)으로 옮겨져요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (editing != null || creating) {
        CategoryEditorDialog(
            initial = editing,
            colorSeedIndex = categories.size,
            canDelete = editing != null && categories.size > 1,
            onDismiss = {
                editing = null
                creating = false
            },
            onSave = { name, emoji, color ->
                val ok = if (editing != null) {
                    onUpdate(editing!!.id, name, emoji, color)
                } else {
                    onAdd(name, emoji, color)
                }
                if (ok) {
                    editing = null
                    creating = false
                }
            },
            onDelete = { editing?.let { deleting = it } },
        )
    }

    deleting?.let { target ->
        val fallback = Categories.fallbackFor(categories, target.id)
        val moved = countOf(target.id)
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("‘${target.name}’ 분류를 지울까요?") },
            text = {
                Text(
                    if (moved > 0 && fallback != null) {
                        "이 분류의 할 일 ${moved}개는 ‘${fallback.name}’으로 옮겨요. 할 일 자체는 지워지지 않습니다."
                    } else {
                        "이 분류를 목록과 탭에서 지웁니다."
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val ok = onDelete(target.id, fallback?.id)
                        deleting = null
                        if (ok) {
                            editing = null
                            creating = false
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("삭제")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("취소") }
            },
        )
    }
}

/** 분류 하나 고치기 — 이름·이모지·색. */
@Composable
private fun CategoryEditorDialog(
    initial: TodoCategory?,
    colorSeedIndex: Int,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, CategoryColor) -> Unit,
    onDelete: () -> Unit,
) {
    var name by remember(initial?.id) { mutableStateOf(initial?.name.orEmpty()) }
    var emoji by remember(initial?.id) { mutableStateOf(initial?.emoji.orEmpty()) }
    var color by remember(initial?.id) {
        mutableStateOf(initial?.color ?: CategoryColor.of(null, colorSeedIndex))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "새 분류" else "분류 고치기") },
        text = {
            // 색이 스물네 가지라 세로로 길어졌다 — 작은 화면·큰 글씨에서도 잘리지 않게 스크롤한다.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= Categories.MAX_NAME) name = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("이름") },
                    placeholder = { Text("쇼핑, 가족, 건강 …") },
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = emoji,
                    onValueChange = { emoji = Categories.cleanEmoji(it) },
                    modifier = Modifier.width(120.dp),
                    singleLine = true,
                    label = { Text("이모지") },
                    placeholder = { Text("🛍") },
                    shape = RoundedCornerShape(12.dp),
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "색 (${CategoryColor.PALETTE.size}가지)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "· ${color.label}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Spacer(Modifier.height(8.dp))
                ColorGrid(selected = color, onSelect = { color = it })
                Spacer(Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "탭 미리보기",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CategoryBadge(
                        TodoCategory(id = "preview", name = name.ifBlank { "분류" }, emoji = emoji, color = color),
                    )
                }
                if (canDelete) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Text("이 분류 삭제")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim(), emoji, color) },
                enabled = name.isNotBlank(),
            ) {
                Text("저장")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        },
    )
}

/** 탭·목록에서 쓰는 분류 동그라미. */
@Composable
fun CategoryDot(category: TodoCategory, size: Dp = 8.dp) {
    Box(
        Modifier
            .size(size)
            .background(category.accent(), CircleShape),
    )
}
