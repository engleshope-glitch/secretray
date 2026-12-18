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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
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
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.todomanager.todo.core.DueFormat
import com.todomanager.todo.core.RepeatChoices
import com.todomanager.todo.core.TodoDue
import com.todomanager.todo.core.TodoRemind
import com.todomanager.todo.core.TodoReminderPlan
import com.todomanager.todo.core.TodoRepeat
import java.time.LocalDate
import java.time.LocalTime

/**
 * 종료일의 **반복·알림**을 고르는 창.
 *
 * - v1.0.14 — 날짜는 [TodoDateDialog] 한 곳에서만 고르고, 이 창은 날짜에 얹는 값만 골랐다.
 * - v1.0.15 — 김진현님 요청 `"시간보단 반복위주로 가자"` 로 **반복을 맨 위에** 두고 시간을 아래로 내렸다.
 * - **v1.0.16** — 김진현님 요청(2026-12-17, 단톡방 id 586 · 588 · 589)
 *   `"하루종일 버튼 누르면 나오는 옵션에서 시간빼고 알림시간을 더 세밀하게 조정할수있게 만들어"`,
 *   `"세밀조정은 그게 아니고 알람하듯이 분단위 조정으로 가자 시계처럼"`:
 *   **시간(하루 종일·09:00·12:00…) 줄을 없애고**, 알림을 **알람 앱처럼 시:분**으로 고른다.
 *
 * - **v1.0.17** — 김진현님 지시(2026-12-17, 단톡방 id 594)
 *   `"이거 반복을 요일별로 할꺼면 매일 격일 매주는 빼자 매월만 넣고 어차피 요일 고르면 매일 격일 매주는 정해지니까"`:
 *   반복 칩을 **없음 · 요일별 · 매월** 셋만 남겼다. `매일` 은 요일별에서 **월~일 모두**(목록에는 `매일`),
 *   `매주` 는 **한 칸만**(`월`·`수` …) 고르면 되므로 칩을 따로 두지 않는다(옮기는 규칙은 [RepeatChoices]).
 *   예전에 저장한 `daily`·`weekly` 할 일은 창을 열 때 요일별로 옮겨 보이고, 요일로 옮길 수 없는
 *   `격일`(`everyOtherDay`)만 안내와 함께 그대로 둔다.
 *
 * ```
 * 반복    없음 · 요일별 · 매월                             ← 맨 위(v1.0.17)
 *         (요일별) 월 화 수 목 금 토 일                      ← 여러 개 고를 수 있다(모두 = 매일)
 * 알림                                        [ 켜짐 ]  ← 스위치
 *         ⏰  09:00                        시각 고르기 ›   ← 누르면 시계 다이얼(1분 단위)
 * ```
 *
 * - **반복**: 없음 / 요일별(월~일 여러 개) / 매월.
 *   `요일별` 을 고르면 종료일의 요일이 먼저 켜지고, 요일을 눌러 여러 개를 더하거나 뺄 수 있다.
 * - **알림**: 스위치로 켜고 끈다. 켜면 `09:00` 에서 시작하고, 시각 줄을 누르면 **알람 앱과 같은 시계 다이얼**
 *   ([AlarmTimeDialog])이 열려 시(0~23)·분(00~59)을 **1분 단위**로 맞춘다. 마감일 그날 그 시각에 울린다.
 * - 고른 알림이 이미 지난 시각이면 안내를 띄운다(울리지 않으니까).
 * - 저장은 v1.0.15 와 같은 키(`remind: {"at":"09:00"}`)이고, `due.time`(마감 시각)은 건드리지 않는다.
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
    // v1.0.17 — 처음 상태는 저장된 반복을 요일별·매월·없음으로 옮겨서 연다(매일→월~일, 매주→그 요일).
    val opened = remember(date) { RepeatChoices.from(initial, date) }
    var repeat by remember(date) { mutableStateOf(opened.repeat) }
    // 고른 요일 — `요일별` 에서만 쓰지만, 다른 반복을 골랐다 돌아와도 그대로 남게 함께 기억한다.
    var days by remember(date) { mutableStateOf(opened.days) }

    /* v1.0.16 알림 — 시계처럼 시:분 하나. 저장된 값이 없으면 `알림 없음` 으로 연다. */
    var alertOn by remember(date) { mutableStateOf(initial?.alertClock() != null) }
    var alertTime by remember(date) {
        // 저장된 알림이 없으면 마감 시각(하루 종일이면 09:00)에서 시작한다 — 알림을 켜자마자 그 시각이 잡힌다.
        mutableStateOf(initial?.alertClock() ?: initial?.time ?: TodoDue.DEFAULT_TIME)
    }
    var pickTime by remember(date) { mutableStateOf(false) }

    val pickedDays = if (repeat == TodoRepeat.WEEKDAYS) days.ifEmpty { setOf(date.dayOfWeek.value) } else emptySet()
    /* 저장하면 이런 모양이 된다 — 화면 맨 위 한 줄과 같은 값을 쓴다. */
    val draft = TodoDue(
        date = date,
        time = initial?.time,
        repeat = repeat,
        remind = if (alertOn) TodoRemind.At(alertTime) else null,
        days = days,
    )
    val alreadyPast = alertOn &&
        (TodoReminderPlan.triggerAt(draft)?.toEpochMilli() ?: Long.MAX_VALUE) <= nowMillis
    val context = LocalContext.current
    val notificationsOff = alertOn &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = {
            Column {
                Text(
                    text = "반복 · 알림",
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
                    text = draft.extraLabel(),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(14.dp))

                // ── 반복 (맨 위) ────────────────────────────────────────────
                Label("반복")
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (option in RepeatChoices.OPTIONS) {
                        Chip(RepeatChoices.label(option), repeat == option) {
                            repeat = option
                            // `요일별` 로 처음 넘어오면 종료일의 요일을 켜 둔다(무엇이 반복되는지 바로 보이게).
                            if (option == TodoRepeat.WEEKDAYS && days.isEmpty()) {
                                days = setOf(date.dayOfWeek.value)
                            }
                        }
                    }
                }

                // 예전 저장값 `격일` 은 요일로 나타낼 수 없어 칩이 없다 — 건드리지 않으면 그대로 남는다.
                if (!RepeatChoices.hasChip(repeat)) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "저장된 반복은 ‘${repeat.label()}’ 이에요 — 그대로 두면 바뀌지 않고, 위에서 요일별·매월을 고르면 바뀝니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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

                // ── 알림 (시간 대신 여기서 시:분을 시계처럼) ────────────────
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Label("알림")
                        Text(
                            text = if (alertOn) "켜짐 — 그날 고른 시각에 울려요" else "꺼짐 — 울리지 않아요",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = alertOn, onCheckedChange = { alertOn = it })
                }

                if (alertOn) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.06f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .clickable(onClickLabel = "알림 시각 고르기", onClick = { pickTime = true })
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(text = "⏰", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = DueFormat.clock(alertTime),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 10.dp),
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = "시각 고르기 ›",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "1분 단위로 맞출 수 있어요 — 하루 종일 마감이어도 그날 이 시각에 울립니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (alreadyPast) {
                    Spacer(Modifier.height(8.dp))
                    Hint("이미 지난 시각이라 알림이 울리지 않아요. 마감을 뒤로 옮기거나 알림 시각을 늦춰 주세요.")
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
                            // 마감 시각은 이 창이 건드리지 않는다(알림만 시계처럼 고른다).
                            time = initial?.time,
                            repeat = repeat,
                            remind = if (alertOn) TodoRemind.At(alertTime) else null,
                            // `요일별` 에서만 요일을 남긴다(다른 반복으로 바꾸면 문서에 남기지 않는다).
                            days = pickedDays,
                        ),
                    )
                },
                shape = RoundedCornerShape(14.dp),
            ) { Text("확인", fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("취소") }
            }
        },
    )

    if (pickTime) {
        AlarmTimeDialog(
            initial = alertTime,
            onDismiss = { pickTime = false },
            onConfirm = { picked ->
                alertTime = picked
                alertOn = true
                pickTime = false
            },
        )
    }
}

/**
 * 알람 앱과 같은 **시계 다이얼**로 시:분을 고르는 창(v1.0.16).
 *
 * Material3 [TimePicker] 는 328dp 폭이라 [AlertDialog] 의 기본 폭에 들어가지 않는다 —
 * 기본 폭을 쓰지 않는 [Dialog] 안에 직접 담아 잘리지 않게 한다. 24시간제라 `00:00`~`23:59` 를
 * **1분 단위**로 고를 수 있고, 다이얼을 누르는 대신 키보드로 시·분을 적어도 된다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlarmTimeDialog(
    initial: LocalTime,
    onDismiss: () -> Unit,
    onConfirm: (LocalTime) -> Unit,
) {
    val state = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = true,
    )
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "알림 시각",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "1분 단위로 맞출 수 있어요",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(14.dp))
                TimePicker(state = state)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) { Text("취소") }
                    Spacer(Modifier.width(4.dp))
                    TextButton(onClick = { onConfirm(LocalTime.of(state.hour, state.minute)) }) {
                        Text("확인", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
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
            // v1.0.20 — 터치 타깃 34dp → 40dp.
            .height(40.dp)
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
