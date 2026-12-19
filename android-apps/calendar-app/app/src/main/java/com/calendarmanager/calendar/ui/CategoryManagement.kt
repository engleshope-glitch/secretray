package com.calendarmanager.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.calendarmanager.calendar.ui.theme.tnum
import kotlin.math.pow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.calendarmanager.calendar.core.AnniversaryDisplay
import com.calendarmanager.calendar.core.Categories
import com.calendarmanager.calendar.core.CategoryColor
import com.calendarmanager.calendar.core.CategoryColorMath
import com.calendarmanager.calendar.core.EventCategory
import com.calendarmanager.calendar.core.EventCounts
import com.calendarmanager.calendar.core.EventFilter

/**
 * 일정 분류를 **탭 줄에서 바로** 관리하는 화면 — v1.2.4.
 *
 * 요청(김진현 님 피클): “분류 탭에서도 바로 분류를 추가(＋)·이름/색 수정·삭제·순서 이동”.
 * 지금까지는 `⚙ 설정 → 일정 분류` 로 들어가야만 할 수 있었다.
 *
 * - 탭 줄 끝의 **`＋`** — 분류 추가 대화상자.
 * - 탭 줄 끝의 **`관리`** — 이 시트. 목록에서 이름·색 수정(이름을 누르면), 삭제, **▲▼ 순서 이동**.
 * - 설정 화면의 `일정 분류` 카드도 **같은 몸통**([CategoryManageBody])을 써서 두 곳이 늘 같은 목록·규칙이다.
 *
 * 바뀐 목록은 문서 `eventCategories` 에 저장되어 클라우드로 함께 올라가고, 저장 즉시 위젯·달력·목록·웹에 반영된다
 * ([CalendarViewModel.moveCategory] → `CalendarRepository.reorderCategories` → `refreshWidgets`).
 * 기본 세 분류(업무·개인·기념일)는 탭 맨 앞에 고정이고(일정수첩 웹도 같은 순서로 그린다) 이름·이모지·색만 고칠 수 있다.
 */
@Composable
fun CategoryTabs(
    viewModel: CalendarViewModel,
    filter: EventFilter,
    categories: List<EventCategory>,
    counts: EventCounts,
    anniversary: AnniversaryDisplay = AnniversaryDisplay.DEFAULT,
) {
    var managing by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }

    FilterRow(
        filter = filter,
        categories = categories,
        counts = counts,
        anniversary = anniversary,
        onSelect = viewModel::setFilter,
        onAddCategory = { adding = true },
        onManageCategories = { managing = true },
    )

    if (managing) {
        CategoryManageSheet(viewModel = viewModel, onDismiss = { managing = false })
    }

    if (adding) {
        CategoryEditDialog(
            category = null,
            onDismiss = { adding = false },
            onSave = { name, emoji, color ->
                val ok = viewModel.addCategory(name, emoji, color) != null
                if (ok) adding = false
                ok
            },
        )
    }
}

/** 분류 관리 시트 — 탭 줄의 `관리` 에서 연다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CategoryManageSheet(
    viewModel: CalendarViewModel,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            Column(Modifier.padding(horizontal = 22.dp)) {
                Text(
                    text = "분류 관리",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "이름을 누르면 이름·이모지·색을 고치고, ▲▼ 로 탭 순서를 바꿉니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            CategoryManageBody(viewModel = viewModel)
        }
    }
}

/**
 * 분류 목록 + 추가 버튼 + 안내 — 설정 카드와 시트가 **같은 몸통**을 쓴다.
 * 대화상자(수정·삭제)도 여기서 함께 띄우므로, 두 화면의 동작이 어긋나지 않는다.
 */
@Composable
internal fun CategoryManageBody(
    viewModel: CalendarViewModel,
    /** 카드 안에 넣을 때는 카드가 이미 여백을 주므로 0.dp 를 넘긴다. */
    horizontalPadding: androidx.compose.ui.unit.Dp = 18.dp,
) {
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val events by viewModel.events.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<EventCategory?>(null) }
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<EventCategory?>(null) }

    val live = Categories.live(categories)
    // 기본 세 분류는 앞에 고정 — ▲▼ 는 사용자가 더한 분류끼리만 움직인다.
    val customIds = live.filter { !it.isBuiltIn }.map { it.id }

    Column(Modifier.padding(horizontal = horizontalPadding)) {
        live.forEach { category ->
            val position = customIds.indexOf(category.id)
            CategoryManageRow(
                category = category,
                count = events.count { it.kind.wire == category.id },
                canMoveUp = position > 0,
                canMoveDown = position >= 0 && position < customIds.lastIndex,
                onMoveUp = { viewModel.moveCategory(category.id, -1) },
                onMoveDown = { viewModel.moveCategory(category.id, 1) },
                onEdit = { editing = category },
                onDelete = if (category.isBuiltIn) null else ({ deleting = category }),
            )
        }

        Spacer(Modifier.height(6.dp))
        OutlinedButton(
            onClick = { adding = true },
            enabled = Categories.customCount(categories) < Categories.MAX_CUSTOM,
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(
                if (Categories.customCount(categories) >= Categories.MAX_CUSTOM) {
                    "분류 ${Categories.MAX_CUSTOM}개를 다 썼어요"
                } else {
                    "＋ 분류 추가"
                },
            )
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = "• 기본 세 분류(업무·개인·기념일)는 지울 수 없고 이름·이모지·색만 고칠 수 있어요. " +
                "탭 맨 앞에 고정됩니다(일정수첩 웹과 같은 순서).\n" +
                "• 분류를 지워도 그 분류의 일정은 지워지지 않고 ‘개인’으로 옮겨집니다.\n" +
                "• 바꾼 순서·이름·색은 위젯·달력·일정 목록·일정수첩(웹)에 바로 함께 반영됩니다.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
    }

    if (adding || editing != null) {
        val target = editing
        CategoryEditDialog(
            category = target,
            onDismiss = {
                adding = false
                editing = null
            },
            onSave = { name, emoji, color ->
                val ok = if (target == null) {
                    viewModel.addCategory(name, emoji, color) != null
                } else {
                    viewModel.updateCategory(target.id, name, emoji, color) != null
                }
                if (ok) {
                    adding = false
                    editing = null
                }
                ok
            },
        )
    }

    deleting?.let { category ->
        val count = events.count { it.kind.wire == category.id }
        CategoryDeleteDialog(
            category = category,
            count = count,
            onDismiss = { deleting = null },
            onConfirm = {
                viewModel.deleteCategory(category.id)
                deleting = null
            },
        )
    }
}

/** 분류 한 줄 — 색 점·이름(누르면 수정)·일정 수·▲▼·삭제. */
@Composable
private fun CategoryManageRow(
    category: EventCategory,
    count: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEdit: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(14.dp)
                .background(Color(category.color.argb(false)), CircleShape)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
        )
        Spacer(Modifier.width(10.dp))
        Column(
            Modifier
                .weight(1f)
                .clickable(onClick = onEdit)
                .padding(vertical = 6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = category.label(),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (category.isBuiltIn) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "기본",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(999.dp))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            Text(
                text = if (count > 0) "일정 $count" else "일정 없음",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OrderButton(
            up = true,
            enabled = canMoveUp,
            category = category,
            onClick = onMoveUp,
        )
        OrderButton(
            up = false,
            enabled = canMoveDown,
            category = category,
            onClick = onMoveDown,
        )
        if (onDelete != null) {
            TextButton(onClick = onDelete) {
                Text("삭제", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/** ▲·▼ 한 칸 이동 버튼 — 움직일 수 없으면 흐리게(눌러도 아무 일 없음). */
@Composable
private fun OrderButton(
    up: Boolean,
    enabled: Boolean,
    category: EventCategory,
    onClick: () -> Unit,
) {
    val tint = if (enabled) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
    }
    // v1.2.15 — 누르는 자리 40dp → 48dp(아이콘 22dp 는 그대로).
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(
            imageVector = if (up) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = if (up) "‘${category.name}’ 위로" else "‘${category.name}’ 아래로",
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** 색 칩 한 칸의 지름 — 스물네 색이 여러 줄로 깔린다. */
private val CategoryChipSize = 30.dp

/** 색 칩을 누르는 자리 — 보이는 동그라미(30dp)는 그대로 두고 40dp 로 넓힌다(v1.2.15). */
private val CategoryChipTouch = 40.dp

/**
 * 색 칩 하나 — 누르면 그 색을 고른다.
 *
 * 화면 낭독기에는 `색 · 빨강` 처럼 읽히고(고른 칩은 `선택됨`), 고른 칩에는 **체크 표시**가 붙어
 * 색만으로 구분하기 어려운 자리(작은 화면·색약)에서도 지금 고른 색을 알 수 있다.
 */
@Composable
private fun CategoryColorChip(
    option: CategoryColor,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val fill = Color(option.argb(false))
    val ink = if (relativeLuminance(fill) > 0.5f) Color(0xFF1B1B1F) else Color.White
    Box(
        modifier = Modifier
            .size(CategoryChipTouch)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onSelect,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(CategoryChipSize)
                .background(fill, CircleShape)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                    shape = CircleShape,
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
}

/** 0~1 밝기(상대 휘도) — 칩 위 체크 표시를 흰색/검정 중 읽히는 쪽으로 고른다. */
private fun relativeLuminance(color: Color): Float {
    fun channel(v: Float): Float =
        if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
    return 0.2126f * channel(color.red) + 0.7152f * channel(color.green) + 0.0722f * channel(color.blue)
}

/** 분류 추가·수정 대화상자 — 이름·이모지·색. 이름이 비면 저장하지 않는다. */
@Composable
internal fun CategoryEditDialog(
    category: EventCategory?,
    onDismiss: () -> Unit,
    onSave: (name: String, emoji: String, color: CategoryColor) -> Boolean,
) {
    var name by remember(category?.id) { mutableStateOf(category?.name.orEmpty()) }
    var emoji by remember(category?.id) { mutableStateOf(category?.emoji.orEmpty()) }
    val initial = category?.color ?: CategoryColor.VIOLET
    var color by remember(category?.id) { mutableStateOf(initial) }
    // v1.2.16 — 직접 고르기: 색조·채도·밝기 슬라이더와 #RRGGBB 입력.
    var customOpen by remember(category?.id) { mutableStateOf(initial.isCustom) }
    val initHsv = remember(category?.id) { CategoryColorMath.hsvFromArgb(initial.argb(false)) }
    var hue by remember(category?.id) { mutableStateOf(initHsv.first) }
    var sat by remember(category?.id) { mutableStateOf(initHsv.second) }
    var value by remember(category?.id) { mutableStateOf(initHsv.third) }
    var hexText by remember(category?.id) { mutableStateOf(initial.hex) }
    var error by remember(category?.id) { mutableStateOf("") }

    fun syncTo(c: CategoryColor) {
        hexText = c.hex
        val hsv = CategoryColorMath.hsvFromArgb(c.argb(false))
        hue = hsv.first
        sat = hsv.second
        value = hsv.third
    }

    fun applyHsv() {
        val hex = CategoryColorMath.hexFromHsv(hue, sat, value)
        hexText = hex
        CategoryColor.custom(hex)?.let { color = it }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (category == null) "분류 추가" else "분류 수정") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= Categories.MAX_NAME) { name = it; error = "" } },
                    label = { Text("이름 (${Categories.MAX_NAME}자까지)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = emoji,
                    onValueChange = { if (it.length <= Categories.MAX_EMOJI) emoji = it },
                    label = { Text("이모지 (선택)") },
                    placeholder = { Text("예: 💼 🏠 🎉 ✈️") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "색 (${CategoryColor.entries.size}가지)",
                        style = MaterialTheme.typography.labelMedium.tnum(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (color.isCustom) "직접 고른 색 ${color.wire}" else color.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Spacer(Modifier.height(8.dp))
                // 마흔여덟 색 — 대화상자 폭에 맞춰 여러 줄 그리드로 깔아 한눈에 고르게 한다.
                // 6칸(8줄)을 기본으로, 넓은 화면에서는 8칸, 좁으면 4칸으로 줄인다(마흔여덟 개가 고르게 나뉘는 수).
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val gap = 8.dp
                    val columns = listOf(8, 6, 4).firstOrNull { n ->
                        CategoryChipTouch * n + gap * (n - 1) <= maxWidth
                    } ?: 4
                    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                        CategoryColor.entries.chunked(columns).forEach { rowColors ->
                            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                                rowColors.forEach { option ->
                                    CategoryColorChip(
                                        option = option,
                                        selected = color == option,
                                        onSelect = {
                                            color = option
                                            syncTo(option)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = { customOpen = !customOpen }) {
                    Text(if (customOpen) "직접 고르기 접기" else "＋ 직접 고르기")
                }
                if (customOpen) {
                    // 실시간 미리보기 칩 + 슬라이더 + HEX 직접 입력
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .background(Color(color.argb(false)), CircleShape)
                                .border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "미리보기 ${color.wire}",
                            style = MaterialTheme.typography.labelMedium.tnum(),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("색조", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Slider(
                        value = hue,
                        onValueChange = { hue = it; applyHsv() },
                        valueRange = 0f..360f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("채도", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Slider(
                        value = sat,
                        onValueChange = { sat = it; applyHsv() },
                        valueRange = 0f..1f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("밝기", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Slider(
                        value = value,
                        onValueChange = { value = it; applyHsv() },
                        valueRange = 0f..1f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = hexText,
                        onValueChange = { raw ->
                            var v = raw.trim()
                            if (v.isNotEmpty() && !v.startsWith("#")) v = "#$v"
                            if (v.length <= 7) {
                                hexText = v
                                val parsed = CategoryColor.custom(v)
                                if (parsed != null) {
                                    color = parsed
                                    val hsv = CategoryColorMath.hsvFromArgb(parsed.argb(false))
                                    hue = hsv.first
                                    sat = hsv.second
                                    value = hsv.third
                                }
                            }
                        },
                        label = { Text("HEX 직접 입력 (#RRGGBB)") },
                        placeholder = { Text("#FF9A8B") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (error.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (Categories.cleanName(name).isEmpty()) {
                    error = "이름을 적어 주세요."
                } else if (!onSave(name, emoji, color)) {
                    error = "같은 이름의 분류가 이미 있거나, 분류를 더 만들 수 없어요."
                }
            }) { Text("저장") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

/** 분류 삭제 확인 — 그 분류의 일정이 ‘개인’으로 옮겨진다는 것을 건수와 함께 알린다. */
@Composable
internal fun CategoryDeleteDialog(
    category: EventCategory,
    count: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("‘${category.name}’ 분류 지우기") },
        text = {
            Text(
                if (count > 0) {
                    "이 분류의 일정 ${count}건은 지워지지 않고 ‘개인’으로 옮겨집니다. 분류만 지울까요?"
                } else {
                    "이 분류를 지울까요? 이 분류에 든 일정은 없습니다."
                },
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("지우기", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}
