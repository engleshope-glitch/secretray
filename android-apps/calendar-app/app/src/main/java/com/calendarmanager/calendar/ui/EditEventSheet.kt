package com.calendarmanager.calendar.ui

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.calendarmanager.calendar.alarm.AlarmPermissions
import com.calendarmanager.calendar.core.Alarms
import com.calendarmanager.calendar.core.Categories
import com.calendarmanager.calendar.core.Dates
import com.calendarmanager.calendar.core.Event
import com.calendarmanager.calendar.core.EventCategory
import com.calendarmanager.calendar.core.EventKind
import com.calendarmanager.calendar.core.EventShare
import com.calendarmanager.calendar.core.Events
import com.calendarmanager.calendar.core.QuickAdd
import com.calendarmanager.calendar.core.Reminders
import com.calendarmanager.calendar.core.RepeatEnd
import com.calendarmanager.calendar.core.RepeatMode
import com.calendarmanager.calendar.core.RepeatSpec
import com.calendarmanager.calendar.core.Rrule
import com.calendarmanager.calendar.data.EventFields
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/**
 * 일정 추가·수정 시트.
 *
 * - 제목·구분·시작 날짜·시간·끝 날짜·메모·중요.
 * - **알림**: 없음(기본값) / 정각 / 10분 전 / 30분 전 / 1시간 전 / 1일 전 + 직접 지정(`N일·N시간·N분 전`).
 *   고른 값은 일정 문서(`reminder`)에 남기고, 실제 알림은 이 앱의 로컬 알람이 울린다.
 *   구글 캘린더에는 알림을 올리지 않는다(기본 알림이 따로 불리지 않게).
 * - 반복: 반복 안 함 / 매일 / 매주 / 격주 / 매월 / 매년 + 요일 + 종료 조건(계속·횟수·날짜).
 * - 구글에서 반복 중인 일정(`recurring` 은 있는데 `rrule` 이 없음) 및 Google 의 특수 RRULE 은
 *   원문을 보존하고 반복 주기를 바꿀 수 없다(안내 한 줄).
 * - v1.18.1 — `이 회차만 수정`([singleOccurrence]) 이면 반복 설정을 잠그고, 삭제 단추는
 *   `이 회차만 삭제 / 시리즈 전체 삭제 / 취소` 를 고르게 한다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditEventSheet(
    event: Event?,
    presetDate: String,
    presetKind: EventKind,
    categories: List<EventCategory>,
    seriesCount: Int,
    onDismiss: () -> Unit,
    onSave: (EventFields, RepeatSpec) -> Unit,
    onDelete: ((DeleteScope) -> Unit)?,
    /** 시트를 열 때 골라져 있는 알림(분). -1([Reminders.NONE]) 이면 없음. */
    initialReminder: Int = Reminders.NONE,
    /** v1.18.1 — `이 회차만 수정` 모드(반복 설정 잠금). */
    singleOccurrence: Boolean = false,
    /** v1.18.1 — `이 회차만 삭제` 선택지가 있는 일정인가(머리 또는 로컬 회차). */
    canSingleDelete: Boolean = false,
) {
    val key = event?.id ?: "new"
    var title by remember(key) { mutableStateOf(event?.title.orEmpty()) }
    var kind by remember(key) { mutableStateOf(event?.kind ?: presetKind) }
    var date by remember(key) { mutableStateOf(event?.date ?: presetDate) }
    var time by remember(key) { mutableStateOf(event?.time.orEmpty()) }
    var endDate by remember(key) { mutableStateOf(event?.endDate.orEmpty()) }
    var memo by remember(key) { mutableStateOf(event?.memo.orEmpty()) }
    var important by remember(key) { mutableStateOf(event?.important ?: false) }
    // v1.2.13 — 새 일정을 적을 때 한 줄 자연어(`내일 오후 3시 치과 10분 전`)로 칸을 채운다.
    var quickText by remember(key) { mutableStateOf("") }
    val quickParsed = remember(quickText) { if (quickText.isBlank()) null else QuickAdd.parse(quickText) }

    // ---- 알림 ----
    val context = LocalContext.current
    // v1.2.17 — 저장·삭제에 가벼운 진동.
    val haptic = LocalHapticFeedback.current
    val startReminder = remember(key) { Reminders.normalize(initialReminder) }
    val startPreset = remember(key) { Reminders.PRESETS.indexOfFirst { it.first == startReminder } }
    var reminderPreset by remember(key) { mutableStateOf(startPreset.coerceAtLeast(0)) }
    var reminderCustom by remember(key) { mutableStateOf(startPreset < 0) }
    val startMinutes = startReminder.coerceAtLeast(0)
    var reminderDays by remember(key) { mutableStateOf((startMinutes / (24 * 60)).toString()) }
    var reminderHours by remember(key) { mutableStateOf(((startMinutes % (24 * 60)) / 60).toString()) }
    var reminderMins by remember(key) { mutableStateOf((startMinutes % 60).toString()) }
    var notifGranted by remember { mutableStateOf(AlarmPermissions.notificationsAllowed(context)) }
    val alarmPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notifGranted = granted
    }

    val customReminder = run {
        val d = reminderDays.toIntOrNull()?.coerceIn(0, 30) ?: 0
        val h = reminderHours.toIntOrNull()?.coerceIn(0, 23) ?: 0
        val m = reminderMins.toIntOrNull()?.coerceIn(0, 59) ?: 0
        Reminders.normalize(d * 24 * 60 + h * 60 + m)
    }
    val reminder: Int = if (reminderCustom) {
        customReminder
    } else {
        Reminders.PRESETS.getOrElse(reminderPreset) { Reminders.NONE to "없음" }.first
    }
    val reminderTrigger = if (Reminders.isSet(reminder)) {
        Alarms.triggerAt(Reminders.setting(reminder), date, time)
    } else null

    val googleSeries = event != null && event.recurring.isNotEmpty() && event.rrule.isEmpty()
    val specialRrule = event != null && event.rrule.isNotEmpty() && Rrule.isSpecial(event.rrule)
    val lockedRepeat = singleOccurrence || googleSeries || specialRrule
    val parsed = remember(key, event?.rrule) { Rrule.parse(event?.rrule) }
    var repeatMode by remember(key) { mutableStateOf(parsed.mode) }
    var weekdays by remember(key) { mutableStateOf(parsed.weekdays.toSet()) }
    var endMode by remember(key) { mutableStateOf(parsed.end) }
    var countText by remember(key) { mutableStateOf(if (parsed.count > 0) parsed.count.toString() else "") }
    var until by remember(key) { mutableStateOf(parsed.until) }

    var error by remember(key) { mutableStateOf("") }
    var pickDateFor by remember { mutableStateOf("") } // start / end / until
    var showTimePicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val isSeriesMaster = event != null && event.rrule.isNotEmpty()

    fun validate(): String {
        if (title.isBlank()) return "제목을 적어 주세요"
        if (Dates.parseDateKey(date) == null) return "시작 날짜를 골라 주세요"
        if (endDate.isNotEmpty() && endDate < date) return "끝 날짜는 시작 날짜와 같거나 뒤로 골라 주세요"
        if (!lockedRepeat && repeatMode != RepeatMode.NONE) {
            if (endMode == RepeatEnd.UNTIL) {
                if (Dates.parseDateKey(until) == null) return "반복을 끝낼 날짜를 골라 주세요"
                if (until < date) return "반복 종료 날짜는 시작 날짜와 같거나 뒤로 골라 주세요"
            }
            if (endMode == RepeatEnd.COUNT) {
                val n = countText.toIntOrNull() ?: 0
                if (n < 2) return "반복 횟수는 2회 이상으로 적어 주세요"
            }
            val startWd = Dates.weekdayIndex(date)
            if (repeatMode == RepeatMode.WEEKLY || repeatMode == RepeatMode.BIWEEKLY) {
                if (weekdays.isEmpty()) return "반복할 요일을 하나 이상 골라 주세요"
                if (!weekdays.contains(startWd)) {
                    return "반복 요일에는 시작 날짜의 요일(${Rrule.DAY_KO[startWd]})이 들어가야 해요"
                }
            }
        }
        return ""
    }

    fun applyQuick() {
        val p = quickParsed ?: return
        if (p.title.isNotEmpty()) title = p.title
        if (p.hasDate) {
            date = p.date
            if (endDate.isNotEmpty() && endDate < date) endDate = ""
            if ((repeatMode == RepeatMode.WEEKLY || repeatMode == RepeatMode.BIWEEKLY) && !weekdays.contains(Dates.weekdayIndex(date))) {
                weekdays = weekdays + Dates.weekdayIndex(date)
            }
        }
        if (p.hasTime) time = p.time
        if (p.hasReminder) {
            val idx = Reminders.PRESETS.indexOfFirst { it.first == p.reminder }
            if (idx >= 0) {
                reminderPreset = idx
                reminderCustom = false
            } else {
                reminderCustom = true
                val m = p.reminder.coerceAtLeast(0)
                reminderDays = (m / (24 * 60)).toString()
                reminderHours = ((m % (24 * 60)) / 60).toString()
                reminderMins = (m % 60).toString()
            }
        }
        error = ""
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
                .imePadding()
                .padding(start = 22.dp, end = 22.dp, bottom = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = when {
                        event == null -> "일정 추가"
                        singleOccurrence -> "이 회차만 수정"
                        isSeriesMaster -> "반복 일정 수정"
                        else -> "일정 수정"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "닫기", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (singleOccurrence) {
                Text(
                    text = "🔁 이 회차만 따로 수정해요. 다른 회차는 그대로이고, 반복 설정은 '시리즈 전체 수정'에서 바꿀 수 있어요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
            } else if (event != null && event.localSeries) {
                Text(
                    text = "🔁 반복 시리즈의 한 회차예요. 여기서 저장하면 시리즈 전체에 적용됩니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
            }

            Spacer(Modifier.height(10.dp))
            if (event == null) {
                OutlinedTextField(
                    value = quickText,
                    onValueChange = { if (it.length <= QuickAdd.MAX_INPUT) quickText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("빠른 입력") },
                    placeholder = { Text("예: 내일 오후 3시 치과 10분 전") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    trailingIcon = {
                        if (quickText.isNotBlank()) {
                            TextButton(onClick = { applyQuick() }) { Text("채우기") }
                        }
                    },
                )
                if (quickParsed != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "이렇게 채워요 · " + QuickAdd.describe(quickParsed),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
            OutlinedTextField(
                value = title,
                onValueChange = { if (it.length <= Events.MAX_TITLE) title = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("제목") },
                singleLine = false,
                maxLines = 2,
                shape = RoundedCornerShape(14.dp),
                placeholder = { Text("예: 현장 점검, 가족 생일") },
            )

            Spacer(Modifier.height(12.dp))
            Text("구분", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            // 분류 — 기본 세 분류와 사용자가 만든 분류를 모두 고를 수 있다(분류는 설정에서 관리).
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val live = Categories.live(categories)
                val shown = if (Categories.find(live, kind.wire) != null) live else live + Categories.resolve(live, kind.wire)
                shown.forEach { category ->
                    val selected = kind.wire == category.id
                    FilterChip(
                        selected = selected,
                        onClick = { kind = EventKind(category.id) },
                        label = { Text(category.label(), style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(999.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldButton(
                    label = "시작 날짜",
                    value = Dates.formatDateKo(date),
                    modifier = Modifier.weight(1f),
                ) { pickDateFor = "start" }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldButton(
                    label = "시간 (선택)",
                    value = if (time.isEmpty()) "종일" else Dates.formatTime(time),
                    modifier = Modifier.weight(1f),
                ) { showTimePicker = true }
                if (time.isNotEmpty()) {
                    TextButton(onClick = { time = "" }) { Text("종일로") }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldButton(
                    label = "끝 날짜 (여러 날, 선택)",
                    value = if (endDate.isEmpty()) "하루" else Dates.formatShortDay(endDate),
                    modifier = Modifier.weight(1f),
                ) { pickDateFor = "end" }
                if (endDate.isNotEmpty()) {
                    TextButton(onClick = { endDate = "" }) { Text("지우기") }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text("알림", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Reminders.PRESETS.forEachIndexed { index, (_, label) ->
                    FilterChip(
                        selected = !reminderCustom && reminderPreset == index,
                        onClick = {
                            reminderPreset = index
                            reminderCustom = false
                            error = ""
                        },
                        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(999.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    )
                }
                FilterChip(
                    selected = reminderCustom,
                    onClick = {
                        reminderCustom = true
                        error = ""
                    },
                    label = { Text("직접 지정", style = MaterialTheme.typography.labelMedium) },
                    shape = RoundedCornerShape(999.dp),
                )
            }

            if (reminderCustom) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = reminderDays,
                        onValueChange = { v -> reminderDays = v.filter { it.isDigit() }.take(2) },
                        modifier = Modifier.weight(1f),
                        label = { Text("일 전") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    OutlinedTextField(
                        value = reminderHours,
                        onValueChange = { v -> reminderHours = v.filter { it.isDigit() }.take(2) },
                        modifier = Modifier.weight(1f),
                        label = { Text("시간 전") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    OutlinedTextField(
                        value = reminderMins,
                        onValueChange = { v -> reminderMins = v.filter { it.isDigit() }.take(2) },
                        modifier = Modifier.weight(1f),
                        label = { Text("분 전") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "최대 30일 전까지 고를 수 있어요. 모두 0이면 일정 시작 시각(정각)에 울립니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = "고른 알림은 일정에 저장되어 다른 기기와도 이어져요. 실제 알림은 이 앱이 울려 드리고, " +
                    "구글 캘린더에는 알림을 올리지 않아요(같은 알림이 두 번 울리지 않게).",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (Reminders.isSet(reminder)) {
                Spacer(Modifier.height(6.dp))
                val past = reminderTrigger != null && reminderTrigger <= System.currentTimeMillis()
                Text(
                    text = when {
                        reminderTrigger == null -> "알림 시각을 계산하지 못했어요"
                        past -> "${Alarms.formatTrigger(reminderTrigger)} — 이미 지난 시각이라 알람이 울리지 않아요"
                        time.isEmpty() -> "${Alarms.formatTrigger(reminderTrigger)}에 알려 드려요 (종일 일정은 오전 9시 기준)"
                        else -> "${Alarms.formatTrigger(reminderTrigger)}에 알려 드려요"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (past) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!notifGranted) {
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "알림 권한이 꺼져 있어요.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = {
                            if (AlarmPermissions.needsRuntimeRequest) {
                                alarmPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                runCatching {
                                    context.startActivity(
                                        android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName),
                                    )
                                }
                            }
                        }) { Text("알림 허용") }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text("반복", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            if (lockedRepeat) {
                Text(
                    text = when {
                        singleOccurrence -> "🔁 이 회차만 수정 중이라 반복 설정은 바꿀 수 없어요. 반복은 '시리즈 전체 수정'에서 바꿔 주세요."
                        specialRrule -> "🔁 Google 캘린더 등에서 온 특수한 반복 규칙이에요. 원문은 그대로 둘게요.\n원문: ${event?.rrule.orEmpty()}"
                        else -> "🔁 구글 캘린더에서 반복 중인 일정이에요" +
                            (parsed.mode.takeIf { it != RepeatMode.NONE }?.let { " (${Rrule.periodLabel(parsed)})" } ?: "") +
                            ". 반복 주기는 구글 캘린더에서 바꿔 주세요."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RepeatMode.entries.forEach { mode ->
                        FilterChip(
                            selected = repeatMode == mode,
                            onClick = {
                                repeatMode = mode
                                if ((mode == RepeatMode.WEEKLY || mode == RepeatMode.BIWEEKLY) && weekdays.isEmpty()) {
                                    weekdays = setOf(Dates.weekdayIndex(date))
                                }
                                error = ""
                            },
                            label = { Text(mode.label, style = MaterialTheme.typography.labelMedium) },
                            shape = RoundedCornerShape(999.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                        )
                    }
                }
                if (repeatMode == RepeatMode.WEEKLY || repeatMode == RepeatMode.BIWEEKLY) {
                    Spacer(Modifier.height(8.dp))
                    val startWeekday = Dates.weekdayIndex(date)
                    // 웹과 같이 시작 날짜의 요일은 첫 회차라 반복 요일에서 뺰 수 없다.
                    val shownDays = if (startWeekday >= 0) weekdays + startWeekday else weekdays
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Rrule.DAY_KO.forEachIndexed { index, label ->
                            FilterChip(
                                selected = shownDays.contains(index),
                                onClick = {
                                    if (index != startWeekday) {
                                        weekdays = if (weekdays.contains(index)) weekdays - index else weekdays + index
                                    }
                                    error = ""
                                },
                                label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                                shape = RoundedCornerShape(999.dp),
                            )
                        }
                    }
                }
                if (repeatMode != RepeatMode.NONE) {
                    Spacer(Modifier.height(8.dp))
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        val ends = listOf(RepeatEnd.NONE to "계속", RepeatEnd.COUNT to "횟수", RepeatEnd.UNTIL to "날짜까지")
                        ends.forEachIndexed { index, (mode, label) ->
                            SegmentedButton(
                                selected = endMode == mode,
                                onClick = {
                                    endMode = mode
                                    if (mode == RepeatEnd.COUNT && countText.isEmpty()) countText = "6"
                                    if (mode == RepeatEnd.UNTIL && until.isEmpty()) until = Dates.addDays(date, 180)
                                },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = ends.size),
                                label = { Text(label) },
                            )
                        }
                    }
                    if (endMode == RepeatEnd.COUNT) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = countText,
                            onValueChange = { countText = it.filter { ch -> ch.isDigit() }.take(3) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("모두 몇 회 (2~200)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                    }
                    if (endMode == RepeatEnd.UNTIL) {
                        Spacer(Modifier.height(8.dp))
                        FieldButton(
                            label = "반복 끝 날짜",
                            value = if (Dates.parseDateKey(until) == null) "골라 주세요" else Dates.formatShortDay(until),
                            modifier = Modifier.fillMaxWidth(),
                        ) { pickDateFor = "until" }
                    }
                    Spacer(Modifier.height(8.dp))
                    val previewStartWd = Dates.weekdayIndex(date)
                    val previewDays = if ((repeatMode == RepeatMode.WEEKLY || repeatMode == RepeatMode.BIWEEKLY) && previewStartWd >= 0) {
                        (weekdays + previewStartWd).sorted()
                    } else {
                        weekdays.sorted()
                    }
                    Text(
                        text = repeatSummary(date, time, repeatMode, previewDays, endMode, countText, until, event?.exdates.orEmpty()),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = memo,
                onValueChange = { if (it.length <= Events.MAX_MEMO) memo = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("메모 (선택)") },
                minLines = 2,
                maxLines = 4,
                shape = RoundedCornerShape(14.dp),
            )

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("★ 중요 표시", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "목록 위쪽에 먼저 보여요",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = important, onCheckedChange = { important = it })
            }

            if (error.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = {
                        val problem = validate()
                        if (problem.isNotEmpty()) {
                            error = problem
                            return@Button
                        }
                        val n = countText.toIntOrNull() ?: 0
                        val startWd = Dates.weekdayIndex(date)
                        val chosenDays = if ((repeatMode == RepeatMode.WEEKLY || repeatMode == RepeatMode.BIWEEKLY) && startWd >= 0) {
                            (weekdays + startWd).sorted()
                        } else {
                            weekdays.sorted()
                        }
                        val spec = if (lockedRepeat) {
                            parsed
                        } else {
                            RepeatSpec(
                                mode = repeatMode,
                                weekdays = chosenDays,
                                end = if (repeatMode == RepeatMode.NONE) RepeatEnd.NONE else endMode,
                                count = n.coerceAtMost(200),
                                until = until,
                            )
                        }
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSave(
                            EventFields(
                                title = title,
                                date = date,
                                time = time,
                                endDate = endDate,
                                kind = kind,
                                memo = memo,
                                important = important,
                                reminder = reminder,
                            ),
                            spec,
                        )
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                ) {
                    Text(if (event == null) "추가" else "저장", fontWeight = FontWeight.SemiBold)
                }
                if (onDelete != null) {
                    Spacer(Modifier.width(4.dp))
                    if (event != null) {
                        TextButton(onClick = {
                            val current = event.copy(
                                title = title.trim().ifEmpty { event.title },
                                date = date,
                                time = time,
                                endDate = endDate,
                                kind = kind,
                                memo = memo.trim(),
                                important = important,
                            )
                            val label = Categories.labelOf(categories, kind)
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, current.title)
                                putExtra(Intent.EXTRA_TEXT, EventShare.text(current, label))
                            }
                            runCatching { context.startActivity(Intent.createChooser(send, "일정 공유")) }
                        }) {
                            Text("공유")
                        }
                    }
                    TextButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            confirmDelete = true
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Text("삭제")
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }

    if (pickDateFor.isNotEmpty()) {
        val initial = when (pickDateFor) {
            "end" -> endDate.ifEmpty { date }
            "until" -> until.ifEmpty { Dates.addDays(date, 180) }
            else -> date
        }
        DatePickDialog(
            initial = initial,
            title = when (pickDateFor) {
                "end" -> "끝 날짜"
                "until" -> "반복 끝 날짜"
                else -> "시작 날짜"
            },
            onPick = { picked ->
                when (pickDateFor) {
                    "end" -> endDate = picked
                    "until" -> until = picked
                    else -> {
                        if (endDate.isNotEmpty() && endDate < picked) endDate = ""
                        date = picked
                        if ((repeatMode == RepeatMode.WEEKLY || repeatMode == RepeatMode.BIWEEKLY) &&
                            !weekdays.contains(Dates.weekdayIndex(picked))
                        ) {
                            weekdays = weekdays + Dates.weekdayIndex(picked)
                        }
                    }
                }
                pickDateFor = ""
                error = ""
            },
            onDismiss = { pickDateFor = "" },
        )
    }

    if (showTimePicker) {
        val initial = Dates.parseTime(time) ?: java.time.LocalTime.of(9, 0)
        val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    time = Dates.timeKey(state.hour, state.minute)
                    showTimePicker = false
                    error = ""
                }) { Text("확인") }
            },
            dismissButton = { TextButton(onClick = { showTimePicker = false }) { Text("취소") } },
            title = { Text("시간") },
            text = { TimePicker(state = state) },
        )
    }

    if (confirmDelete) {
        val target = event
        val isSeries = target != null &&
            (target.rrule.isNotEmpty() || target.localSeries || target.recurring.isNotEmpty() || seriesCount > 1)
        val dayLabel = target?.let { Dates.formatShortDay(it.date) }.orEmpty()
        if (isSeries) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text("반복 일정 지우기") },
                text = {
                    Column {
                        Text(
                            "「${target?.title.orEmpty()}」 · " +
                                if (singleOccurrence) "$dayLabel 회차예요." else "${seriesCount.coerceAtLeast(1)}회 반복되는 일정이에요.",
                        )
                        Spacer(Modifier.height(10.dp))
                        if (canSingleDelete) {
                            TextButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    confirmDelete = false
                                    onDelete?.invoke(DeleteScope.OCCURRENCE)
                                },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    Text("이 회차만 삭제", fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "$dayLabel 하루만 빼고 나머지 회차는 그대로 둬요",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        TextButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                confirmDelete = false
                                onDelete?.invoke(DeleteScope.SERIES)
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                Text("시리즈 전체 삭제", fontWeight = FontWeight.SemiBold)
                                Text(
                                    "반복 ${seriesCount.coerceAtLeast(1)}회를 모두 지워요 · 구글 캘린더에서도 함께 지워져요",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { confirmDelete = false }) { Text("취소") }
                },
            )
        } else {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text("일정 지우기") },
                text = {
                    Text("「${target?.title.orEmpty()}」 일정을 지울까요? 구글 캘린더에서도 함께 지워집니다.")
                },
                confirmButton = {
                    TextButton(onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        confirmDelete = false
                        onDelete?.invoke(DeleteScope.SERIES)
                    }) {
                        Text("지우기")
                    }
                },
                dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("취소") } },
            )
        }
    }
}

@Composable
private fun FieldButton(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(2.dp))
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePickDialog(
    initial: String,
    title: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val initialMillis = Dates.parseDateKey(initial)?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
        ?: LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val state = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val ms = state.selectedDateMillis
                if (ms != null) {
                    val d = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                    onPick(Dates.dateKey(d))
                } else {
                    onDismiss()
                }
            }) { Text("확인") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    ) {
        DatePicker(state = state, title = { Text(title, modifier = Modifier.padding(16.dp)) })
    }
}

/** 수정 시트의 삭제 단추가 고르는 범위. */
enum class DeleteScope { OCCURRENCE, SERIES }

/** 시트 아래에 보여 주는 반복 요약. */
/** 시트 아래에 보여 주는 반복 요약 — 웹 일정수첩과 같은 문구 + 다음 회차 미리보기. */
private fun repeatSummary(
    date: String,
    time: String,
    mode: RepeatMode,
    weekdays: List<Int>,
    end: RepeatEnd,
    countText: String,
    until: String,
    exdates: List<String> = emptyList(),
): String {
    if (mode == RepeatMode.NONE) return ""
    if (Dates.parseDateKey(date) == null) return "시작 날짜를 고르면 반복 회차를 미리 계산해 보여 드려요."
    val wantN = countText.toIntOrNull() ?: 0
    val spec = RepeatSpec(
        mode = mode,
        weekdays = weekdays,
        end = end,
        count = wantN,
        until = until,
    )
    val rrule = Rrule.build(spec, date, time)
    if (rrule.isEmpty()) return "반복 설정을 확인해 주세요."
    val excluded = Events.normalizeExdates(exdates).toHashSet()
    val toKey = when (end) {
        RepeatEnd.UNTIL -> if (until > date) until else Dates.addDays(date, 366)
        else -> Dates.addDays(date, 365 * 3)
    }
    val full = Rrule.dates(date, Rrule.parse(rrule), toKey, Rrule.COUNT_CAP + 1)
    val dates = full.filterNot { excluded.contains(it) }
    if (dates.isEmpty()) return "반복 회차가 없어요. 설정을 확인해 주세요."
    val first = Dates.formatShortDay(dates[0])
    val last = Dates.formatShortDay(dates.last()).substringBefore(" (")
    val skipped = full.count { excluded.contains(it) }
    val skipNote = if (skipped > 0) " · 제외한 ${skipped}일 빼고" else ""
    val head = when {
        end == RepeatEnd.COUNT -> {
            if (dates.size > Rrule.COUNT_CAP) "첫 회차 $first · 모두 ${wantN}회"
            else "첫 회차 $first · 모두 ${dates.size}회 (마지막 $last)$skipNote"
        }
        end == RepeatEnd.UNTIL -> "첫 회차 $first · 마지막 $last (종료 ${until.replace("-", ".")}까지)$skipNote"
        dates.size > Rrule.COUNT_CAP -> "첫 회차 $first · 계속 반복 (${Rrule.COUNT_CAP}회+)$skipNote"
        else -> "첫 회차 $first · ${dates.size}회 ($last 까지)$skipNote"
    }
    val next = dates.drop(1).take(3).joinToString(" · ") { Dates.formatShortDay(it) }
    return if (next.isEmpty()) head else "$head\n다음 회차: $next"
}
