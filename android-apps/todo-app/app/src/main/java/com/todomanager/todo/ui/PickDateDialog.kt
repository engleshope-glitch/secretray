package com.todomanager.todo.ui

import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * 날짜 하나만 고르는 작은 달력 창(v1.0.13) — 할 일의 **시작일**에 쓴다.
 *
 * 마감([DuePickerDialog])은 날짜·시간·반복·알림을 한 번에 고치지만, 시작일은 날짜 하나뿐이라
 * 이 창을 따로 둔다. 고른 날짜는 UTC 자정 기준 밀리초로 오가므로 [DatePicker] 가 하루 밀리지 않는다
 * (마감 고르기 창과 같은 규칙).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickDateDialog(
    initial: LocalDate?,
    title: String = "날짜 고르기",
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit,
    onClear: (() -> Unit)? = null,
) {
    val seed = remember(initial) { initial ?: LocalDate.now() }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = seed.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = object : SelectableDates {
            // 시작일은 과거도 고를 수 있다(이미 지난 기간을 적어 두는 일이 있다).
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = true
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = state.selectedDateMillis
                    if (millis != null) {
                        onConfirm(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                    }
                    onDismiss()
                },
            ) { Text("선택") }
        },
        /* 고른 날짜가 있으면 두 번째 단추가 `지우기` 가 된다(빠른 입력에서 시작일을 뺄 때 쓴다) */
        dismissButton = {
            if (initial != null && onClear != null) {
                TextButton(onClick = { onClear(); onDismiss() }) { Text("지우기") }
            } else {
                TextButton(onClick = onDismiss) { Text("취소") }
            }
        },
    ) {
        DatePicker(state = state, title = { Text(title) })
    }
}
