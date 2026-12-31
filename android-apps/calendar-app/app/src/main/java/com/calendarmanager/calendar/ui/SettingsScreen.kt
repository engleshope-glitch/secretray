package com.calendarmanager.calendar.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.calendarmanager.calendar.BuildConfig
import com.calendarmanager.calendar.alarm.AlarmPermissions
import com.calendarmanager.calendar.core.AnniversaryDisplay
import com.calendarmanager.calendar.core.Dates
import com.calendarmanager.calendar.core.DisplayOptions
import com.calendarmanager.calendar.core.Events
import com.calendarmanager.calendar.core.Gcal
import com.calendarmanager.calendar.core.GcalClientId
import com.calendarmanager.calendar.core.StartScreen
import com.calendarmanager.calendar.core.WidgetFontSize
import com.calendarmanager.calendar.core.WidgetStyle
import com.calendarmanager.calendar.core.WidgetTextColor
import com.calendarmanager.calendar.core.WidgetThemeChoice
import com.calendarmanager.calendar.core.WidgetTransparency
import com.calendarmanager.calendar.data.CalendarRepository
import com.calendarmanager.calendar.data.DuplicateCleanup
import com.calendarmanager.calendar.data.GcalMode
import com.calendarmanager.calendar.data.GcalState
import com.calendarmanager.calendar.data.GcalStatus
import com.calendarmanager.calendar.data.RealtimeState
import com.calendarmanager.calendar.data.RealtimeStatus
import com.calendarmanager.calendar.data.SupabaseApi
import com.calendarmanager.calendar.data.SyncState
import com.calendarmanager.calendar.data.SyncStatus

/** 설정 — 계정·동기화, 구글 캘린더, 홈 화면 위젯 두 종, 앱 정보. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: CalendarViewModel,
    sync: SyncState,
    gcal: GcalState,
    realtime: RealtimeState,
    onBack: () -> Unit,
    onOpenBrowser: (String) -> Unit,
) {
    // v1.2.20 — 설정 안의 잠금화면 배경 화면(미리보기·적용·카드 설정). 뒤로 가면 설정으로 돌아온다.
    var showLockscreen by rememberSaveable { mutableStateOf(false) }
    if (showLockscreen) {
        BackHandler { showLockscreen = false }
        LockscreenSettingsScreen(viewModel = viewModel, onBack = { showLockscreen = false })
        return
    }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var clientId by rememberSaveable(gcal.clientId) { mutableStateOf(gcal.clientId) }
    var showRedirectHelp by rememberSaveable { mutableStateOf(false) }
    /** 구글 클라이언트 ID 직접 지정 — 기본은 내장값을 쓰므로 접어 둔다(v1.2.6). */
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    // 알림·정확한 알람 권한 상태 — 시스템 설정에서 돌아왔을 때 다시 읽는다.
    val appContext = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var permissionTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) permissionTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val notificationsAllowed = remember(permissionTick) { AlarmPermissions.notificationsAllowed(appContext) }
    val exactAlarmsAllowed = remember(permissionTick) { AlarmPermissions.exactAlarmsAllowed(appContext) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionTick++
    }
    val widgetStyle by viewModel.widgetStyle.collectAsStateWithLifecycle()
    val startScreen by viewModel.startScreen.collectAsStateWithLifecycle()
    val display by viewModel.displayOptions.collectAsStateWithLifecycle()
    val events by viewModel.events.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()

    // v1.2.13 — JSON 백업 내보내기/가져오기 (시스템 저장 위치 선택 창)
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = runCatching {
            appContext.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(viewModel.backupJson().toByteArray(Charsets.UTF_8))
            } ?: error("출력 통로를 열지 못했어요")
        }.isSuccess
        viewModel.notice(if (ok) "백업 파일을 저장했어요" else "백업 파일을 저장하지 못했어요")
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull()
        if (text == null) viewModel.notice("백업 파일을 열지 못했어요") else viewModel.importBackup(text)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState()),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 22.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "뒤로",
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
                Text(
                    text = "설정",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(start = 2.dp),
                )
                Spacer(Modifier.weight(1f))
                StatusPill(sync)
            }

            SectionCard(
                title = "잠금화면 배경",
                subtitle = "일정·할 일·진행률을 카드로 띄우는 잠금화면 배경 만들기",
                modifier = Modifier.padding(top = 8.dp),
            ) {
                OutlinedButton(
                    onClick = { showLockscreen = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("🖼 잠금화면 배경 열기", fontWeight = FontWeight.SemiBold) }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "D-Day · 연도 진행률 바 또는 3개월 점 달력 · 이번 주 일정 · 할 일 2×2 카드를 잠금화면에 맞춰 그려요. " +
                        "미리보기를 보며 고른 뒤 ‘지금 잠금화면에 적용하기’로 잠금화면 배경만 바꿉니다(홈 화면 배경은 그대로).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionCard(
                title = "시작 화면",
                subtitle = "앱을 일반 실행했을 때 처음 보이는 화면 · 기본은 달력",
                modifier = Modifier.padding(top = 8.dp),
            ) {
                val screens = StartScreen.entries
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    screens.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = startScreen == option,
                            onClick = { viewModel.setStartScreen(option) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = screens.size),
                            label = { Text(option.label, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "• 달력(기본) — 월간 달력(오늘 날짜부터)\n" +
                        "• 목록 — 아래 탭의 ‘일정’(오늘·다가오는·지난 일정)\n" +
                        "고른 값은 바로 저장되고, 다음에 앱을 닫았다 다시 열 때부터 적용됩니다. " +
                        "홈 화면 위젯이나 일정 알림을 눌러 들어올 때는 그 날짜의 달력이 열립니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            CalendarDisplaySection(display = display, viewModel = viewModel)

            CategorySettingsSection(viewModel)

            // v1.2.13 — JSON 백업 · 복원
            SectionCard(
                title = "백업 · 복원 (JSON)",
                subtitle = "일정과 분류를 파일로 내보내고, 새 기기·새 설치에서 불러오기",
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { exportLauncher.launch("calendar-backup-${Dates.todayKey()}.json") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) {
                        Text("내보내기", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) {
                        Text("가져오기")
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "• 내보내기 — 지금 일정 ${events.size}건과 분류 ${categories.size}개를 JSON 파일 하나로 저장합니다.\n" +
                        "• 가져오기 — 백업 파일의 일정·분류 중 이 기기에 없는 것만 더합니다. 기존 일정은 덮어쓰지 않아요.\n" +
                        "• 클라우드 로그인 없이도 백업·이전할 수 있고, 백업한 분류·일정은 로그인하면 클라우드에도 이어집니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionCard(
                title = "계정 · 동기화",
                subtitle = "내 계정으로 일정을 클라우드에 보관",
                modifier = Modifier.padding(top = 8.dp),
            ) {
                if (!sync.loggedIn) {
                    Text(
                        text = "이메일과 비밀번호로 로그인하면 일정이 이 폰과 클라우드에 함께 남고, " +
                            "같은 계정으로 로그인한 다른 기기에서도 이어서 볼 수 있습니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it.trim() },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("이메일") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next,
                        ),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("비밀번호") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        visualTransformation = if (showPassword) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (!sync.busy && email.isNotBlank() && password.isNotEmpty()) {
                                    viewModel.signIn(email, password)
                                }
                            },
                        ),
                        trailingIcon = {
                            TextButton(onClick = { showPassword = !showPassword }) {
                                Text(
                                    text = if (showPassword) "숨기기" else "보기",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    val ready = !sync.busy && email.isNotBlank() && password.isNotEmpty()
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { viewModel.signIn(email, password) },
                            enabled = ready,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(vertical = 12.dp),
                        ) {
                            if (sync.busy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Text("로그인", fontWeight = FontWeight.SemiBold)
                            }
                        }
                        OutlinedButton(
                            onClick = { viewModel.signUp(email, password) },
                            enabled = ready,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(vertical = 12.dp),
                        ) {
                            Text("회원가입")
                        }
                    }
                    if (sync.message.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = sync.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (sync.status == SyncStatus.ERROR) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "처음이라면 회원가입으로 새 계정을 만들 수 있어요. 계정마다 일정이 따로 보관됩니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    InfoRow("계정", sync.email.ifBlank { "알 수 없음" })
                    InfoRow("상태", sync.statusLabel)
                    InfoRow("마지막 동기화", Events.friendlyTime(sync.lastSyncedAt))
                    // v1.2.14 — 실시간(WebSocket) 구독이 붙었는지 보여 준다. 붙지 않으면 15초 폴링이 맡는다.
                    InfoRow("실시간 연결", realtime.label)
                    if (realtime.status == RealtimeStatus.ERROR && realtime.message.isNotBlank()) {
                        Text(
                            text = realtime.message +
                                " — 그동안은 15초마다 자동으로 맞추고, 위젯은 30분마다 새로 고칩니다.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    if (sync.message.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = sync.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (sync.status == SyncStatus.ERROR) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = viewModel::syncNow,
                            enabled = !sync.busy,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                        ) {
                            if (sync.busy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Text("지금 동기화", fontWeight = FontWeight.SemiBold)
                            }
                        }
                        OutlinedButton(
                            onClick = viewModel::signOut,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            Text("로그아웃")
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "일정(events) 영역만 주고받습니다. 같은 저장소를 쓰는 다른 앱(할 일·메모 등)의 데이터와 " +
                        "설정은 클라우드에 있는 그대로 두고 건드리지 않습니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionCard(
                title = "구글 캘린더",
                subtitle = "일정수첩과 같은 구글 계정·같은 방식",
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = gcal.statusLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            !gcal.connected -> MaterialTheme.colorScheme.onSurfaceVariant
                            gcal.status == GcalStatus.ERROR -> MaterialTheme.colorScheme.error
                            gcal.status == GcalStatus.NEED_AUTH -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.tertiary
                        },
                    )
                    if (gcal.busy) {
                        Spacer(Modifier.size(8.dp))
                        CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp)
                    }
                    Spacer(Modifier.weight(1f))
                    if (gcal.connected) {
                        Text(
                            text = when (gcal.mode) {
                                GcalMode.SERVER -> "서버 보관"
                                GcalMode.DEVICE -> "이 기기"
                                GcalMode.OFF -> ""
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (gcal.connected) {
                    InfoRow("계정", gcal.email.ifBlank { "알 수 없음" })
                    InfoRow("마지막 구글 동기화", Events.friendlyTime(gcal.lastSyncAt))
                    if (gcal.pending > 0 || gcal.pendingDeletes > 0) {
                        InfoRow("올릴 변경", "${gcal.pending}건" + if (gcal.pendingDeletes > 0) " · 지울 것 ${gcal.pendingDeletes}건" else "")
                    }
                    if (gcal.readOnly > 0) {
                        Text(
                            text = "구글의 생일·근무 위치 같은 읽기전용 일정 ${gcal.readOnly}건은 구글에서만 고칠 수 있어요.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
                if (gcal.message.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = gcal.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (gcal.status == GcalStatus.ERROR || gcal.status == GcalStatus.NEED_AUTH) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                if (gcal.failed.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "못 올린 일정 ${gcal.failed.size}건",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    gcal.failed.take(6).forEach { f ->
                        Column(Modifier.padding(top = 4.dp)) {
                            Text(
                                text = f.title.ifBlank { "(제목 없음)" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = f.message + if (f.permanent) " · 다시 시도해도 안 되는 오류" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (gcal.failed.size > 6) {
                        Text(
                            "… ${gcal.failed.size - 6}건 더 있어요",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = viewModel::clearGcalQueue,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                    ) { Text("대기열 비우기") }
                    Text(
                        text = "대기열을 비워도 일정은 이 기기와 클라우드에 그대로 남습니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }

                if (!gcal.connected) {
                    Spacer(Modifier.height(14.dp))
                    // 미연결 — 웹(일정수첩)과 같은 이름의 버튼 하나로 끝낸다(v1.2.6).
                    // 내장 기본 클라이언트 ID 로 연결하므로 ID 를 넣거나 저장할 필요가 없다.
                    Button(
                        onClick = {
                            viewModel.connectGcal(
                                onOpen = { url -> onOpenBrowser(url) },
                                onError = { msg -> viewModel.gcalMessage(msg) },
                            )
                        },
                        enabled = !gcal.busy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) {
                        if (gcal.busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.size(8.dp))
                            Text("연결하는 중…", fontWeight = FontWeight.SemiBold)
                        } else {
                            Text("구글 캘린더 연결", fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "일정수첩(웹)에서 이미 연결해 두었다면 구글 로그인 창 없이 그대로 이어지고, " +
                            "처음이라면 브라우저에서 구글 승인만 하면 됩니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // 고급 설정 — 클라이언트 ID 직접 지정(기본값: 내장). 평소에는 접어 둔다(v1.2.6).
                Spacer(Modifier.height(10.dp))
                TextButton(
                    onClick = { showAdvanced = !showAdvanced },
                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = if (showAdvanced) "▴ 고급 설정 (클라이언트 ID)" else "▾ 고급 설정 (클라이언트 ID)",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                if (showAdvanced) {
                    Text(
                        text = if (GcalClientId.isCustom(clientId)) {
                            "직접 지정한 클라이언트 ID로 연결합니다. 비우고 저장하면 내장 기본값으로 돌아갑니다."
                        } else {
                            "내장 기본 클라이언트 ID로 연결합니다. 다른 ID를 쓰려면 아래에 넣고 저장하세요."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = clientId,
                        onValueChange = { if (it.length <= 220) clientId = it.trim() },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(GcalClientId.DEFAULT) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                viewModel.setGcalClientId(clientId)
                                viewModel.gcalMessage(
                                    if (GcalClientId.isCustom(clientId)) "클라이언트 ID를 저장했어요." else "클라이언트 ID를 지웠어요 — 내장 기본값을 씁니다.",
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                        ) { Text("ID 저장") }
                        if (!gcal.connected) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.setGcalClientId(clientId)
                                    viewModel.startGcalBrowser(
                                        onOpen = { url -> onOpenBrowser(url) },
                                        onError = { msg -> viewModel.gcalMessage(msg) },
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                            ) { Text("브라우저로 연결") }
                            TextButton(onClick = { showRedirectHelp = true }) { Text("준비 안내") }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "구글에 등록할 리디렉션 주소",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = CalendarRepository.REDIRECT_URI,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                if (gcal.connected) {
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = viewModel::syncGcalNow,
                            enabled = !gcal.busy,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        ) { Text("구글 지금 동기화", fontWeight = FontWeight.SemiBold) }
                        OutlinedButton(
                            onClick = viewModel::disconnectGcal,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        ) { Text("연결 해제") }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = "구글 캘린더와는 일정 내용·분류(업무/개인/기념일)·반복(RRULE)만 주고받습니다. " +
                        "구글 승인 값(refresh token)은 서버(gcal-token)에만 보관되고 앱에는 남지 않습니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            DuplicateCleanupSection(gcal = gcal, viewModel = viewModel)

            SectionCard(
                title = "일정 알람",
                subtitle = "일정 시작 전에 상단바 알림으로 알려 줘요",
            ) {
                InfoRow(
                    "알림 권한",
                    if (notificationsAllowed) "허용됨" else "꺼짐",
                )
                if (!notificationsAllowed) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            if (AlarmPermissions.needsRuntimeRequest) {
                                permissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                runCatching {
                                    appContext.startActivity(
                                        android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, appContext.packageName),
                                    )
                                }
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                    ) { Text("알림 허용") }
                }
                InfoRow(
                    "정확한 시각",
                    if (exactAlarmsAllowed) "허용됨" else "제한됨 (조금 늦을 수 있음)",
                )
                if (!exactAlarmsAllowed) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                appContext.startActivity(
                                    android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                                        .setData(android.net.Uri.parse("package:" + appContext.packageName)),
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                    ) { Text("정확한 알람 허용") }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Android 12 이상에서 정확한 알람이 꺼져 있으면 몇 분 늦게 울릴 수 있습니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "일정을 추가·수정할 때 **알림**에서 없음(기본값) / 정각 / 10분 전 / 30분 전 / 1시간 전 / " +
                        "1일 전 / 직접 지정(N일·N시간·N분 전) 중에서 고를 수 있어요.\n" +
                        "고른 알림은 **일정에 저장**되어 다른 기기·클라우드와 이어지고, 실제 알림은 **이 앱의 로컬 알람**이 울립니다. " +
                        "구글 캘린더에는 알림을 올리지 않아(기본 알림 포함) 같은 알림이 두 번 울리지 않습니다. " +
                        "종일 일정은 그날 **오전 9시**를 기준으로 계산하고, 반복 일정은 회차마다 울립니다. " +
                        "기기를 껐다 켜도 예정된 알람은 자동으로 다시 걸립니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionCard(title = "위젯 스타일", subtitle = "두 위젯에 바로 적용돼요") {
                Text(
                    "배경 투명도",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                val transparencies = WidgetTransparency.entries
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    transparencies.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = widgetStyle.transparency == option,
                            onClick = {
                                viewModel.setWidgetStyle(widgetStyle.copy(transparency = option))
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = transparencies.size),
                            label = { Text(option.label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    "배경 테마",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                val themes = WidgetThemeChoice.entries
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    themes.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = widgetStyle.theme == option,
                            onClick = {
                                viewModel.setWidgetStyle(widgetStyle.copy(theme = option))
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = themes.size),
                            label = { Text(option.label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    "글자색",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                val textColors = WidgetTextColor.entries
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    textColors.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = widgetStyle.textColor == option,
                            onClick = {
                                viewModel.setWidgetStyle(widgetStyle.copy(textColor = option))
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = textColors.size),
                            label = { Text(option.label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                // 글자 크기는 두 축을 따로 고른다 — 날짜 숫자는 큼직하게, 일정 제목은 취향대로.
                WidgetSizeSelector(
                    title = "날짜 숫자 크기",
                    selected = widgetStyle.dateSize,
                    onSelect = { viewModel.setWidgetStyle(widgetStyle.copy(dateSize = it)) },
                )
                Spacer(Modifier.height(10.dp))
                WidgetSizeSelector(
                    title = "일정 제목 크기",
                    selected = widgetStyle.titleSize,
                    onSelect = { viewModel.setWidgetStyle(widgetStyle.copy(titleSize = it)) },
                )

                Spacer(Modifier.height(14.dp))
                WidgetStylePreview(widgetStyle, display)

                Spacer(Modifier.height(10.dp))
                Text(
                    text = "고르는 즉시 홈 화면의 두 위젯(오늘/다가오는 일정, 월간 미니 달력)에 새 배경색·투명도·글자색·글자 크기가 적용됩니다. " +
                        if (widgetStyle.textColor != WidgetTextColor.AUTO && widgetStyle.transparency == WidgetTransparency.OPAQUE) {
                            "배경이 불투명한데 글자색을 직접 고르면 잘 안 보일 수 있어요."
                        } else {
                            "글자색 ‘자동’은 고른 테마(라이트/다크)와 배경화면 밝기에 맞춰 바꿉니다. " +
                                "글자 크기는 날짜 숫자와 일정 제목을 따로 고를 수 있고, 보통도 이전 버전보다 크게 잡았어요."
                        },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionCard(title = "홈 화면 위젯 (2종)") {
                Text(
                    text = "홈 화면 빈 곳을 길게 누르고 [위젯] → [일정관리]를 고르면 추가됩니다.\n" +
                        "① 오늘/다가오는 일정 — 오늘과 앞으로의 일정을 분류 색으로 보여 줍니다.\n" +
                        "② 월간 미니 달력 — 이번 달 격자와 날짜 칸의 일정 제목을 보여 줍니다. 이전/다음 달로 넘길 수 있습니다.\n" +
                        "두 위젯 모두 위쪽 탭(전체 | 업무 | 개인 | 기념일 | 맞춤 분류)으로 보이는 분류를 바꿀 수 있고, " +
                        "위젯마다 고른 분류를 따로 기억합니다(하나는 업무, 하나는 개인처럼).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "두 위젯의 ↻ 를 누르면 클라우드에서 최신 일정을 먼저 받아온 뒤 다시 그립니다. " +
                        "로그인해 있으면 30분마다 백그라운드에서도 자동으로 맞춥니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = viewModel::refreshWidgets,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                ) { Text("위젯 새로고침") }
            }

            // 웹 버전 바로가기(v1.2.2) — 이 앱과 같은 계정·같은 일정을 쓰는 웹 버전을 기본 브라우저로 연다.
            SectionCard(
                title = "웹 버전 (일정수첩)",
                subtitle = "같은 계정·같은 일정을 브라우저에서",
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Text(
                    text = "이 앱과 같은 클라우드 문서를 쓰는 웹 버전을 기본 브라우저로 엽니다. " +
                        "같은 계정으로 로그인하면 일정과 분류를 브라우저에서도 그대로 봅니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onOpenBrowser(WEB_APP_URL) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    ) {
                        Text("🌐 웹 버전으로 열기", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(WEB_APP_URL))
                            Toast.makeText(appContext, "웹 주소를 복사했어요", Toast.LENGTH_SHORT).show()
                        },
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Text("주소 복사", maxLines = 1)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = WEB_APP_URL,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionCard(title = "앱 정보") {
                InfoRow("앱 버전", BuildConfig.VERSION_NAME)
                InfoRow("동기화 영역", "일정(events) · 분류(eventCategories)")
                InfoRow("클라우드", SupabaseApi.DEFAULT_URL.removePrefix("https://"))
                InfoRow("반복 회차", "시작일부터 ${com.calendarmanager.calendar.core.Rrule.HORIZON_DAYS}일 · 최대 ${com.calendarmanager.calendar.core.Rrule.MAX}회")
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "계정 정보는 이 기기의 앱 전용 저장소에만 보관합니다. 로그아웃해도 계정의 일정은 클라우드에 그대로 남아 있고, " +
                        "다시 로그인하면 그대로 보입니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(28.dp))
        }
    }

    if (showRedirectHelp) {
        AlertDialog(
            onDismissRequest = { showRedirectHelp = false },
            title = { Text("브라우저 연결 준비") },
            text = {
                Column {
                    Text(
                        "1) Google Cloud Console → 사용자 인증 정보에서 OAuth 클라이언트(웹 애플리케이션)를 엽니다.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "2) ‘승인된 리디렉션 URI’에 아래 주소를 그대로 추가합니다.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        CalendarRepository.REDIRECT_URI,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(CalendarRepository.REDIRECT_URI))
                    }) { Text("주소 복사") }
                    Text(
                        "3) gcal-token Edge Function 이 배포되어 있어야 합니다(일정수첩 v1.11 안내와 같습니다).",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "4) 위 클라이언트 ID를 저장하고 ‘브라우저로 연결’을 누르면 구글 승인 후 앱으로 돌아옵니다. " +
                            "연결되면 구글 승인은 서버에 보관되어 다음부터는 로그인 창이 뜨지 않습니다.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showRedirectHelp = false }) { Text("확인") } },
        )
    }
}

/**
 * `⚙ 설정 → 달력 표시` (v1.1.7) — 기념일 일정 표시 범위와 공휴일·24절기·주차 표시.
 *
 * 고르는 즉시 저장되고 **앱 달력·일정 목록과 홈 화면 위젯 2종**에 바로 적용된다(Repository 가 위젯을 다시 그린다).
 */
@Composable
private fun CalendarDisplaySection(display: DisplayOptions, viewModel: CalendarViewModel) {
    SectionCard(
        title = "달력 표시",
        subtitle = "달력·일정 목록과 두 위젯에 함께 적용돼요",
        modifier = Modifier.padding(top = 8.dp),
    ) {
        Text(
            text = "기념일 일정 표시",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        AnniversaryDisplay.entries.forEach { option ->
            val selected = display.anniversary == option
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { viewModel.setAnniversaryDisplay(option) }
                    .padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = selected,
                    onClick = { viewModel.setAnniversaryDisplay(option) },
                )
                Column(Modifier.weight(1f).padding(start = 2.dp)) {
                    Text(
                        text = option.label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = option.detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 8.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
        )

        DisplayToggle(
            title = "공휴일 표시",
            detail = "대한민국 공휴일·대체공휴일을 달력 날짜 색과 이름으로 보여 줍니다",
            checked = display.showHolidays,
            onChange = viewModel::setShowHolidays,
        )
        DisplayToggle(
            title = "24절기 표시",
            detail = "입춘·우수·경칩…·동지를 달력과 월간 위젯에 보여 줍니다",
            checked = display.showSolarTerms,
            onChange = viewModel::setShowSolarTerms,
        )
        DisplayToggle(
            title = "주차 표시 (1주차, 2주차…)",
            detail = "각 주 목요일이 속한 달을 기준으로 주차를 셉니다(앞뒤 달 경계 주는 표시하지 않음)",
            checked = display.showWeekNumbers,
            onChange = viewModel::setShowWeekNumbers,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "공휴일·24절기는 달력 탭과 월간 달력 위젯에만 나오고(일정·할 일과 상관없음), " +
                "주차는 달력 탭과 월간 달력 위젯의 주 맨 왼쪽에 나옵니다. " +
                "고른 값은 바로 저장되고 두 위젯도 그 자리에서 다시 그립니다.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 켜기/끄기 한 줄 — 글자를 눌러도 같은 동작을 한다. */
@Composable
private fun DisplayToggle(
    title: String,
    detail: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** 위젯 글자 크기 네 단계(`작게`/`보통`/`크게`/`아주 크게`) 선택기 — 두 축(날짜·제목)에 함께 쓴다. */
@Composable
private fun WidgetSizeSelector(
    title: String,
    selected: WidgetFontSize,
    onSelect: (WidgetFontSize) -> Unit,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        WidgetFontSize.entries.forEach { option ->
            val isSelected = option == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    )
                    .then(
                        if (isSelected) {
                            Modifier
                        } else {
                            Modifier.border(
                                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                RoundedCornerShape(10.dp),
                            )
                        },
                    )
                    .clickable { onSelect(option) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = option.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun StatusPill(sync: SyncState) {
    val (fg, bg) = when {
        !sync.loggedIn -> MaterialTheme.colorScheme.onSurfaceVariant to MaterialTheme.colorScheme.surfaceVariant
        sync.status == SyncStatus.ERROR -> MaterialTheme.colorScheme.error to MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
        sync.status == SyncStatus.SYNCED -> MaterialTheme.colorScheme.tertiary to MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.primaryContainer
    }
    Surface(color = bg, shape = RoundedCornerShape(999.dp)) {
        Text(
            text = sync.statusLabel,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/** 웹 버전(일정수첩) 주소 — 이 앱과 같은 Supabase 문서를 쓰는 GitHub Pages 웹앱. */
private const val WEB_APP_URL = "https://engleshope-glitch.github.io/secretray/"

/** `2026-12-05` → `12.05` — 미리보기 목록에 쓰는 짧은 날짜. */
private fun shortDay(dateKey: String): String =
    if (dateKey.length >= 10) dateKey.substring(5).replace('-', '.') else dateKey

/**
 * `⚙ 설정 → 중복 일정 정리` (v1.2.3) — 구글에 같은 일정이 두 벌(쌍둥이) 있어 위젯·목록에 2개로 보이던
 * 일정을 정리한다. **무엇을 지울지 먼저 보여 주고, 확인을 누를 때만** 실행한다(자동 삭제 없음).
 *
 * 반복 일정은 `localSeries` 회차를 남기고 사본만 지운다 — 반대로 하면 `Series.topUp` 이 지운 회차를
 * 다시 만들어 다음에 앱을 열 때 또 2개가 된다.
 */
@Composable
private fun DuplicateCleanupSection(gcal: GcalState, viewModel: CalendarViewModel) {
    var preview by remember { mutableStateOf<Gcal.DuplicatePlan?>(null) }
    var showNone by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<DuplicateCleanup?>(null) }

    SectionCard(
        title = "중복 일정 정리",
        subtitle = "같은 날·같은 분류·같은 제목의 사본을 한 건만 남기기",
        modifier = Modifier.padding(top = 8.dp),
    ) {
        Text(
            text = "같은 일정이 위젯·목록에 2개로 보이면 구글 캘린더에 같은 일정이 두 벌(쌍둥이) 있는 경우가 많습니다. " +
                "아래 버튼은 그런 사본을 찾아 **무엇을 지울지 먼저 보여 주고**, 확인을 누를 때만 정리합니다.\n" +
                "반복 일정은 **회차를 남기고 사본만** 지워, 앱을 다시 열어도 사본이 되살아나지 않습니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = {
                val plan = viewModel.duplicatePlan()
                if (plan.removeCount == 0) showNone = true else preview = plan
            },
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        ) { Text("🧹 중복 일정 정리") }
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (gcal.connected) {
                "구글 캘린더가 연결되어 있어, 정리할 때 구글 쪽 사본도 함께 지웁니다(되돌릴 수 없어요)."
            } else {
                "구글 캘린더가 연결되어 있지 않아 지금은 이 기기·클라우드 문서만 정리합니다. " +
                    "구글 쪽 사본은 구글 캘린더 앱에서 직접 지워 주세요."
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    preview?.let { plan ->
        val seriesGids = plan.groups
            .filter { it.series }
            .flatMap { it.googleGids }
            .distinct()
            .size
        val singleGids = (plan.googleCount - seriesGids).coerceAtLeast(0)
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text("중복 일정 ${plan.removeCount}건을 정리할까요?") },
            text = {
                Column {
                    Text(
                        text = "이 기기와 클라우드(일정수첩 웹·다른 기기)에 함께 저장된 사본입니다. 같은 날·같은 분류·같은 제목으로 두 번 이상 있을 때 묶음마다 한 건만 남기고 나머지 사본을 지웁니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (gcal.connected && plan.googleCount > 0) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "구글 캘린더에서도 " +
                                (if (seriesGids > 0) "반복 시리즈 ${seriesGids}개(회차 전체)" else "") +
                                (if (seriesGids > 0 && singleGids > 0) "와 " else "") +
                                (if (singleGids > 0) "단일 사본 ${singleGids}건" else "") +
                                "을 함께 지웁니다. 되돌릴 수 없어요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    plan.groups.take(5).forEach { g ->
                        val name = viewModel.categoryName(g.kind)
                        val range = if (g.from == g.to) shortDay(g.from) else "${shortDay(g.from)} ~ ${shortDay(g.to)}"
                        Text(
                            text = "· ${g.title} · $name" +
                                (if (g.period.isNotEmpty()) " · ${g.period}" else "") +
                                " · $range · 사본 ${g.removeIds.size}건",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (plan.groups.size > 5) {
                        Text(
                            text = "· 그 밖에 ${plan.groups.size - 5}묶음 더 있어요",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "남길 일정은 그대로 있고, 알림·분류·메모도 바뀌지 않습니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        preview = null
                        val result = viewModel.cleanDuplicates()
                        if (result.removed > 0) done = result
                    },
                    shape = RoundedCornerShape(12.dp),
                ) { Text("정리하기") }
            },
            dismissButton = { TextButton(onClick = { preview = null }) { Text("취소") } },
        )
    }

    if (showNone) {
        AlertDialog(
            onDismissRequest = { showNone = false },
            title = { Text("중복 일정이 없어요") },
            text = { Text("같은 날·같은 분류·같은 제목으로 두 번 이상 있는 일정이 없습니다. 지금 화면과 같은 상태예요.") },
            confirmButton = { TextButton(onClick = { showNone = false }) { Text("확인") } },
        )
    }

    done?.let { result ->
        AlertDialog(
            onDismissRequest = { done = null },
            title = { Text("중복 일정을 정리했어요") },
            text = {
                Text(
                    if (result.googleGids > 0) {
                        "사본 ${result.removed}건을 지웠어요. 구글 캘린더 사본 ${result.googleGids}건도 지우기 대기열에 넣었어요 — 다음 구글 동기화에 지워지고, 결과는 구글 캘린더 카드에서 볼 수 있습니다."
                    } else {
                        "사본 ${result.removed}건을 지웠어요. 남길 일정은 그대로 있습니다."
                    },
                )
            },
            confirmButton = { TextButton(onClick = { done = null }) { Text("확인") } },
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
