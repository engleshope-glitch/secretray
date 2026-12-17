package com.todomanager.todo.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.todomanager.todo.core.DueFormat
import com.todomanager.todo.core.TodoDue
import com.todomanager.todo.core.TodoRemind
import com.todomanager.todo.core.TodoReminderPlan
import com.todomanager.todo.core.TodoRepeat
import java.time.LocalDate
import java.time.LocalTime

/**
 * 종료일의 **반복·시간·알림**을 고르는 창.
 *
 * - v1.0.14 — 날짜는 [TodoDateDialog] 한 곳에서만 고르고, 이 창은 날짜에 얹는 값만 골랐다.
 * - **v1.0.15** — 김진현님 요청(2026-12-17) `"시간보단 반복위주로 가자 매일 혹은 격일 일주일 이런 단위로
 *   요일별로도 좋고"` 로 **반복을 맨 위에** 두고, 시간(하루 종일 포함)은 그 아래로 내렸다.
 *
 * ```
 * 반복    없음 · 매일 · 격일 · 매주 · 요일별 · 매월      ← 맨 위
 *         (요일별) 월 화 수 목 금 토 일                  ← 여러 개 고를 수 있다
 * 시간    하루 종일 | 09:00 | 12:00
 *         18:00    | 21:00 | 직접                      ← 3칸 그리드로 줄을 맞춘다
 * 알림    없음 · 10분 전 · 1시간 전 · 하루 전 · 그날 09:00
 * ```
 *
 * - **반복**: 없음 / 매일 / 격일(이틀마다) / 매주 / 요일별(월~일 여러 개) / 매월.
 *   `요일별` 을 고르면 종료일의 요일이 먼저 켜지고, 요일을 눌러 여러 개를 더하거나 뺄 수 있다.
 * - **시간**: `하루 종일`(기본) 또는 `09:00 · 12:00 · 18:00 · 21:00 · 직접`. 여섯 칸이 3×2 그리드라
 *   칸 너비·높이가 같아 줄이 어긋나지 않는다.
 * - **알림**: 없음 / 하루 종일이면 `그날 09:00 · 그날 18:00`, 시각이 있으면 `10분 전 · 1시간 전 · 하루 전 · 그날 09:00`.
 *   고른 알림이 이미 지난 시각이면 안내를 띄운다(울리지 않으니까).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DueExtraDialog(
    date: LocalDate,
    initial: TodoDue?,
    nowMillis: Long = System.currentTimeMillis(),
    onDismiss: () -> Unit,
    onConfirm: (TodoDue) -> Unit,
) {
    var timeText by remember(date) { mutableStateOf(initial?.time?.let { DueFormat.clock(it) } ?: "") }
    // `직접` 을 골라 시각을 직접 적는 중인가(빠른 선택값과 글자가 겹쳐도 입력칸을 보여 준다).
    var customTime by remember(date) {
        mutableStateOf(initial?.time?.let { DueFormat.clock(it) !in QUICK_TIMES } == true)
    }
    var repeat by remember(date) { mutableStateOf(initial?.repeat ?: TodoRepeat.NONE) }
    // 고른 요일 — `요일별` 에서만 쓰지만, 다른 반복을 골랐다 돌아와도 그대로 남게 함께 기억한다.
    var days by remember(date) {
        mutableStateOf(
            initial?.days?.takeIf { it.isNotEmpty() }
                ?: if (initial?.repeat == TodoRepeat.WEEKDAYS) setOf(date.dayOfWeek.value) else emptySet(),
        )
    }
    var remind by remember(date) { mutableStateOf(initial?.remind) }

    val time: LocalTime? = TodoDue.parseTime(timeText)
    val allDay = timeText.isEmpty()
    val pickedDays = if (repeat == TodoRepeat.WEEKDAYS) days.ifEmpty { setOf(date.dayOfWeek.value) } else emptySet()
    val draft = TodoDue(date = date, time = time, repeat = repeat, remind = remind, days = days)
    val alreadyPast = remind != null &&
        (TodoReminderPlan.triggerAt(draft)?.toEpochMilli() ?: Long.MAX_VALUE) <= nowMillis
    val context = LocalContext.current
    val notificationsOff = remind != null &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = {
            Column {
                Text(
                    text = "반복 · 시간 · 알림",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                ) {
                    Text(
                        text = "종료일 " + DueFormat.full(date),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                // 고른 결과를 한 줄로 — 무엇이 저장될지 바로 보이게(반복을 맨 앞에).
                Text(
                    text = summaryText(draft),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(14.dp))

                // ── 반복 (맨 위) ────────────────────────────────────────────
                Label("반복")
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (option in REPEAT_OPTIONS) {
                        Chip(normalizedLabel(option), repeat == option) {
                            repeat = option
                            // `요일별` 로 처음 넘어오면 종료일의 요일을 켜 둔다(무엇이 반복되는지 바로 보이게).
                            if (option == TodoRepeat.WEEKDAYS && days.isEmpty()) {
                                days = setOf(date.dayOfWeek.value)
                            }
                        }
                    }
                }

                // `요일별` — 월~일 일곱 칸을 같은 너비로 두고 여러 개를 켤 수 있다.
                if (repeat == TodoRepeat.WEEKDAYS) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        for ((day, name) in TodoDue.DAY_NAMES) {
                            DayToggle(
                                name = name,
                                selected = day in pickedDays,
                                modifier = Modifier.weight(1f),
                            ) {
                                days = if (day in pickedDays) {
                                    // 하나는 남겨 둔다(전부 끄면 무엇을 반복하는지 알 수 없다).
                                    if (pickedDays.size == 1) pickedDays else pickedDays - day
                                } else {
                                    pickedDays + day
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "요일을 여러 개 고를 수 있어요 — 고른 요일마다 반복합니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(Modifier.height(14.dp))

                // ── 시간 (반복 아래) ────────────────────────────────────────
                Label("시간")
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (row in TIME_GRID) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (cell in row) {
                                val selected = when {
                                    cell == ALL_DAY -> allDay
                                    cell == CUSTOM -> customTime && !allDay
                                    else -> !allDay && !customTime && timeText == cell
                                }
                                Chip(cell, selected, modifier = Modifier.weight(1f), centered = true) {
                                    when (cell) {
                                        ALL_DAY -> {
                                            timeText = ""
                                            customTime = false
                                            // 하루 종일로 바꾸면 "몇 분 전" 알림은 뜻이 달라지므로 지운다.
                                            if (remind is TodoRemind.Before) remind = null
                                        }

                                        CUSTOM -> {
                                            customTime = true
                                            if (timeText.isEmpty()) timeText = "18:00"
                                        }

                                        else -> {
                                            timeText = cell
                                            customTime = false
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (customTime && !allDay) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = timeText,
                        onValueChange = { timeText = it.take(5) },
                        modifier = Modifier.width(132.dp),
                        singleLine = true,
                        isError = time == null,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        shape = RoundedCornerShape(12.dp),
                        placeholder = { Text("HH:mm", style = MaterialTheme.typography.bodyMedium) },
                        supportingText = if (time == null) {
                            { Text("예: 07:30", style = MaterialTheme.typography.labelSmall) }
                        } else {
                            null
                        },
                    )
                }

                Spacer(Modifier.height(14.dp))
                Label("알림")
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip("없음", remind == null) { remind = null }
                    if (allDay) {
                        Chip("그날 09:00", remind == TodoRemind.At(TodoDue.DEFAULT_TIME)) {
                            remind = TodoRemind.At(TodoDue.DEFAULT_TIME)
                        }
                        Chip("그날 18:00", remind == TodoRemind.At(LocalTime.of(18, 0))) {
                            remind = TodoRemind.At(LocalTime.of(18, 0))
                        }
                    } else {
                        Chip("10분 전", remind == TodoRemind.Before(10)) { remind = TodoRemind.Before(10) }
                        Chip("1시간 전", remind == TodoRemind.Before(60)) { remind = TodoRemind.Before(60) }
                        Chip("하루 전", remind == TodoRemind.Before(1440)) { remind = TodoRemind.Before(1440) }
                        Chip("그날 09:00", remind == TodoRemind.At(TodoDue.DEFAULT_TIME)) {
                            remind = TodoRemind.At(TodoDue.DEFAULT_TIME)
                        }
                    }
                }
                if (alreadyPast) {
                    Spacer(Modifier.height(8.dp))
                    Hint("이미 지난 시각이라 알림이 울리지 않아요. 마감을 뒤로 옮겨 주세요.")
                }
                if (notificationsOff) {
                    Spacer(Modifier.height(6.dp))
                    Hint("알림 권한이 꺼져 있어요 — 휴대폰 설정 › 앱 › 할일관리 › 알림에서 켜 주세요.")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        TodoDue(
                            date = date,
                            time = time,
                            repeat = repeat,
                            remind = remind,
                            // `요일별` 에서만 요일을 남긴다(다른 반복으로 바꾸면 문서에 남기지 않는다).
                            days = pickedDays,
                        ),
                    )
                },
                enabled = allDay || time != null,
                shape = RoundedCornerShape(14.dp),
            ) { Text("확인", fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("취소") }
            }
        },
    )
}

/**
 * 요일 하나를 켜고 끄는 동그란 칸 — 일곱 칸이 같은 너비가 되도록 [Modifier.weight] 로 늘린다.
 * (Material `FilterChip` 은 최소 터치 크기 때문에 일곱 칸을 한 줄에 넣으면 넘칠 수 있어 직접 그린다.)
 */
@Composable
private fun DayToggle(
    name: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        shape = CircleShape,
        color = if (selected) accent.copy(alpha = 0.14f) else Color.Transparent,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) accent else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = modifier
            .height(34.dp)
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = name,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 반복 칩에 보이는 이름 — `없음` 하나만 다르고 나머지는 주기 이름 그대로. */
private fun normalizedLabel(repeat: TodoRepeat): String =
    if (repeat == TodoRepeat.NONE) "없음" else repeat.label()

/** 고른 결과 한 줄 — `매일 · 하루 종일` · `월·수·금 · 14:30 · 1시간 전`. */
private fun summaryText(due: TodoDue): String {
    val parts = mutableListOf<String>()
    if (due.repeat.repeats) parts.add(due.repeatLabel())
    parts.add(if (due.allDay) "하루 종일" else DueFormat.clock(due.time!!))
    due.remind?.let { parts.add(it.label()) }
    return parts.joinToString(" · ")
}

@Composable
private fun Label(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Hint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier
            .fillMaxWidth()
            .background(
                MaterialTheme.colorScheme.error.copy(alpha = 0.08f),
                RoundedCornerShape(10.dp),
            )
            .padding(horizontal = 10.dp, vertical = 7.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Chip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    centered: Boolean = false,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                textAlign = if (centered) TextAlign.Center else TextAlign.Start,
                modifier = if (centered) Modifier.fillMaxWidth() else Modifier,
            )
        },
        shape = RoundedCornerShape(999.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
            selectedLabelColor = MaterialTheme.colorScheme.primary,
            containerColor = Color.Transparent,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    )
}

/** 반복 선택지 — 화면에 서는 순서(김진현님 요청 순서: 없음 · 매일 · 격일 · 매주 · 요일별 · 매월). */
private val REPEAT_OPTIONS = listOf(
    TodoRepeat.NONE,
    TodoRepeat.DAILY,
    TodoRepeat.EVERY_OTHER_DAY,
    TodoRepeat.WEEKLY,
    TodoRepeat.WEEKDAYS,
    TodoRepeat.MONTHLY,
)

private val QUICK_TIMES = listOf("09:00", "12:00", "18:00", "21:00")

private const val ALL_DAY = "하루 종일"
private const val CUSTOM = "직접"

/** 시간 칸 3×2 — 여섯 칸이 같은 너비·높이라 줄이 어긋나지 않는다. */
private val TIME_GRID = listOf(
    listOf(ALL_DAY, "09:00", "12:00"),
    listOf("18:00", "21:00", CUSTOM),
)
