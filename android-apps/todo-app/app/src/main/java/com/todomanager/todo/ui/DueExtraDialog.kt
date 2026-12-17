package com.todomanager.todo.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
 * 종료일의 **시간·반복·알림**만 고르는 창(v1.0.14).
 *
 * v1.0.13 의 `DuePickerDialog` 는 날짜(오늘·내일·모레·날짜…)까지 함께 골랐는데, 시작일은 달력
 * 창으로 고르고 종료일은 이 창으로 골라 **입력 방법이 서로 달랐습니다**(김진현 님 지적).
 * v1.0.14 부터는 **날짜는 [TodoDateDialog] 한 곳**에서만 고르고, 이 창은 [date] 로 받은 날짜에
 * 시간·반복·알림만 얹습니다. 날짜는 고칠 수 없고 지금 고른 날을 그대로 보여 줍니다.
 *
 * - **시간**: `하루 종일`(기본) 또는 `09:00 · 12:00 · 18:00 · 21:00 · 직접`.
 * - **반복**: 없음 / 매일 / 매주 / 매월.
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
    var remind by remember(date) { mutableStateOf(initial?.remind) }

    val time: LocalTime? = TodoDue.parseTime(timeText)
    val allDay = timeText.isEmpty()
    val draft = TodoDue(date = date, time = time, repeat = repeat, remind = remind)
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
                    text = "시간 · 반복 · 알림",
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
                // 고른 결과를 한 줄로 — 무엇이 저장될지 바로 보이게.
                Text(
                    text = summaryText(draft),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(14.dp))

                Label("시간")
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip("하루 종일", allDay) {
                        timeText = ""
                        customTime = false
                        // 하루 종일로 바꾸면 "몇 분 전" 알림은 뜻이 달라지므로 지운다.
                        if (remind is TodoRemind.Before) remind = null
                    }
                    for (clock in QUICK_TIMES) {
                        Chip(clock, !allDay && !customTime && timeText == clock) {
                            timeText = clock
                            customTime = false
                        }
                    }
                    Chip("직접", customTime && !allDay) {
                        customTime = true
                        if (timeText.isEmpty()) timeText = "18:00"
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
                Label("반복")
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (option in TodoRepeat.entries) {
                        Chip(if (option == TodoRepeat.NONE) "없음" else option.label(), repeat == option) {
                            repeat = option
                        }
                    }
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
                onClick = { onConfirm(TodoDue(date = date, time = time, repeat = repeat, remind = remind)) },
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

/** 종료일 하루를 미리 보는 문구 — `2026.12.17 (목) 하루 종일` / `… 14:30`. */
private fun summaryText(due: TodoDue): String {
    val head = DueFormat.full(due.date)
    return if (due.allDay) "$head 하루 종일" else "$head " + DueFormat.clock(due.time!!)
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
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
        shape = RoundedCornerShape(999.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
            selectedLabelColor = MaterialTheme.colorScheme.primary,
            containerColor = Color.Transparent,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    )
}

private val QUICK_TIMES = listOf("09:00", "12:00", "18:00", "21:00")
