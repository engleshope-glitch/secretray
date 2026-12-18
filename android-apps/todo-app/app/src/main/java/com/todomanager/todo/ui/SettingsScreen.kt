package com.todomanager.todo.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.todomanager.todo.BuildConfig
import com.todomanager.todo.R
import com.todomanager.todo.core.RealtimeState
import com.todomanager.todo.core.TodoBackup
import com.todomanager.todo.core.Todos
import com.todomanager.todo.core.WebVersion
import com.todomanager.todo.core.WidgetStyle
import com.todomanager.todo.data.SupabaseApi
import com.todomanager.todo.data.SyncState
import com.todomanager.todo.data.SyncStatus
import com.todomanager.todo.reminder.TodoNotifications

/** 설정 — 계정(로그인·회원가입)·동기화, 홈 화면 위젯, 앱 정보. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    sync: SyncState,
    realtime: RealtimeState,
    widgetStyle: WidgetStyle.Style,
    trashCount: Int,
    onWidgetStyleChange: (WidgetStyle.Style) -> Unit,
    onBack: () -> Unit,
    onOpenTrash: () -> Unit,
    onSignIn: (String, String) -> Unit,
    onSignUp: (String, String) -> Unit,
    onSignOut: () -> Unit,
    onSyncNow: () -> Unit,
    onRefreshWidget: () -> Unit,
    onExportBackup: () -> String,
    onImportBackup: (String) -> String,
) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    // v1.0.19 — 백업 파일 내보내기·가져오기 (시스템 저장 위치 선택 창). 권한 요청 없이 쓸 수 있다.
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(onExportBackup().toByteArray(Charsets.UTF_8))
            } ?: error("출력 통로를 열지 못했어요")
        }.isSuccess
        Toast.makeText(
            context,
            if (ok) "백업 파일을 저장했어요" else "백업 파일을 저장하지 못했어요",
            Toast.LENGTH_SHORT,
        ).show()
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull()
        Toast.makeText(
            context,
            text?.let(onImportBackup) ?: "백업 파일을 열지 못했어요",
            Toast.LENGTH_LONG,
        ).show()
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
                title = "계정 · 동기화",
                subtitle = "내 계정으로 할 일을 클라우드에 보관",
                modifier = Modifier.padding(top = 8.dp),
            ) {
                if (!sync.loggedIn) {
                    Text(
                        text = "이메일과 비밀번호로 로그인하면 할 일이 이 폰과 클라우드에 함께 남고, " +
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
                                    onSignIn(email, password)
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
                            onClick = { onSignIn(email, password) },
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
                            onClick = { onSignUp(email, password) },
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
                        text = "처음이라면 회원가입으로 새 계정을 만들 수 있어요. 계정마다 할 일이 따로 보관됩니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    InfoRow("계정", sync.email.ifBlank { "알 수 없음" })
                    InfoRow("상태", sync.statusLabel)
                    /* v1.0.18: 실시간(WebSocket)이 붙어 있으면 '실시간', 아니면 '폴링(15초)' —
                       어느 쪽이든 같은 내용이 오가고, 실시간일 때는 폴링이 30초 백업으로만 돈다. */
                    InfoRow("연결", if (realtime == RealtimeState.LIVE) "실시간" else "폴링(15초)")
                    InfoRow("마지막 동기화", Todos.friendlyTime(sync.lastSyncedAt))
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
                            onClick = onSyncNow,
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
                            onClick = onSignOut,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            Text("로그아웃")
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "할 일 영역만 주고받습니다. 같은 저장소를 쓰는 다른 앱(일정·메모 등)의 데이터는 " +
                        "클라우드에 있는 그대로 두고 건드리지 않습니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionCard(
                title = "보관함",
                subtitle = "지운 할 일 복구 · 영구 삭제",
            ) {
                Text(
                    text = if (trashCount == 0) {
                        "지운 할 일이 없어요. 할 일을 지우면 바로 없애지 않고 여기에 모아 둡니다."
                    } else {
                        "지운 할 일 ${trashCount}개가 보관함에 있어요. 복구하면 원래 목록으로 돌아가고, " +
                            "영구 삭제하면 완전히 사라집니다."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onOpenTrash,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(if (trashCount == 0) "보관함 열기" else "보관함 열기 · ${trashCount}개")
                }
            }

            SectionCard(
                title = "백업 · 복원 (JSON)",
                subtitle = "할 일과 보관함을 파일로 내보내고, 새 기기·새 설치에서 불러오기",
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { exportLauncher.launch("todo-backup-${TodoBackup.fileStamp()}.json") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) {
                        Text("내보내기", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = {
                            importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) {
                        Text("가져오기")
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "• 내보내기 — 지금 할 일과 분류, 보관함(지운 할 일)을 JSON 파일 하나로 저장합니다.\n" +
                        "• 가져오기 — 백업 파일의 할 일·분류·보관함 중 이 기기에 없는 것만 더합니다. 기존 할 일은 덮어쓰거나 지우지 않아요.\n" +
                        "• 클라우드 로그인 없이도 백업·이전할 수 있고, 가져온 할 일은 로그인하면 클라우드에도 이어집니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionCard(
                title = "마감 알림",
                subtitle = "마감·반복·알림이 켜져 있는지 확인",
            ) {
                val context = LocalContext.current
                val canPost = remember { TodoNotifications.canPost(context) }
                Text(
                    text = if (canPost) {
                        "마감을 정한 할 일은 고른 시각(예: 1시간 전)에 알림으로 알려 드립니다. " +
                            "완료하거나 지우면 예약이 바로 취소돼요."
                    } else {
                        "지금은 알림이 꺼져 있어 마감 알림이 울리지 않아요. 아래 버튼으로 알림을 켜 주세요."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (canPost) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { openNotificationSettings(context) },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text("알림 설정 열기")
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "· 알림 권한을 끄면 다른 설정은 그대로이고 알림만 오지 않아요.\n" +
                        "· 휴대폰이 ‘정확한 알람’을 허용하지 않으면 몇 분 늦게 올 수 있어요.\n" +
                        "· 재부팅하거나 시간대를 바꿔도 예약은 자동으로 다시 잡혀요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionCard(
                title = "웹 버전",
                subtitle = "폰 브라우저에서 같은 할 일을 열어 보기",
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { openWebVersion(context) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    ) {
                        Text(
                            text = "🌐 웹 버전으로 열기",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    OutlinedButton(
                        onClick = { copyWebAddress(context) },
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Text("주소 복사", maxLines = 1)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "웹 버전은 폰의 기본 브라우저로 열립니다. 같은 계정으로 로그인하면 폰에서 적은 할 일이 " +
                        "PC 브라우저에서도 그대로 보입니다. 웹 주소는 아래 「주소 복사」로 복사해 둘 수 있어요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionCard(title = "위젯 스타일", subtitle = "홈 화면 위젯의 배경·글자색·글자 크기 (실시간 미리보기)") {
                WidgetStyleSection(style = widgetStyle, onChange = onWidgetStyleChange)
            }

            SectionCard(title = "홈 화면 위젯") {
                Text(
                    text = "홈 화면 빈 곳을 길게 누르고 [위젯] → [할일관리]를 고르면 추가됩니다.\n" +
                        "남은 할 일이 최대 5개 보이고, 왼쪽 동그라미를 누르면 앱을 열지 않고 바로 완료됩니다. " +
                        "줄을 누르면 앱이 열립니다.\n" +
                        "오른쪽 위 ↻ 는 로그인해 있으면 클라우드와 먼저 맞춘 뒤 위젯을 다시 그리고, 끝나면 결과를 " +
                        "짧게 알려 줍니다. 로그인해 있으면 30분마다 백그라운드에서도 자동으로 맞춥니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onRefreshWidget,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text("위젯 새로고침")
                }
            }

            SectionCard(title = "앱 정보") {
                InfoRow("앱 버전", BuildConfig.VERSION_NAME)
                InfoRow("동기화 영역", "할 일(todos) · 보관함(todoTrash) · 마감(due)")
                InfoRow("클라우드", SupabaseApi.DEFAULT_URL.removePrefix("https://"))
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "계정 정보는 이 기기의 앱 전용 저장소에만 보관합니다. " +
                        "로그아웃해도 계정의 할 일은 클라우드에 그대로 남아 있고, 다시 로그인하면 그대로 보입니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun WidgetStyleSection(
    style: WidgetStyle.Style,
    onChange: (WidgetStyle.Style) -> Unit,
) {
    StyleChoice(
        label = "배경 투명도",
        options = WidgetStyle.Transparency.entries.map { it to it.label },
        selected = style.transparency,
        onSelect = { onChange(style.copy(transparency = it)) },
    )
    Spacer(Modifier.height(14.dp))
    StyleChoice(
        label = "배경 테마",
        options = WidgetStyle.Theme.entries.map { it to it.label },
        selected = style.theme,
        onSelect = { onChange(style.copy(theme = it)) },
    )
    Spacer(Modifier.height(14.dp))
    StyleChoice(
        label = "글자색",
        options = WidgetStyle.TextColor.entries.map { it to it.label },
        selected = style.textColor,
        onSelect = { onChange(style.copy(textColor = it)) },
    )
    Spacer(Modifier.height(14.dp))
    StyleChoice(
        label = "글자 크기",
        options = WidgetStyle.FontSize.entries.map { it to it.label },
        selected = style.fontSize,
        onSelect = { onChange(style.copy(fontSize = it)) },
    )
    Spacer(Modifier.height(16.dp))
    WidgetStylePreview(style = style)
    Spacer(Modifier.height(12.dp))
    Text(
        text = "고르는 즉시 홈 화면 위젯과 위 미리보기에 함께 적용됩니다. 「투명」은 배경을 비치게 하고 글자·아이콘만 남깁니다. " +
            "「자동」 글자색은 고른 테마에 맞춰 밝은/어두운 색을 스스로 고르고, 배경을 투명하게 비우면 " +
            "홈 화면 배경화면이 어두운지 보고 흰색/검정을 정합니다(미리보기는 어두운 밤하늘 배경화면으로 보여 줍니다). " +
            "글자 크기는 제목·할 일·분류 배지·안내 문구에 함께 적용됩니다.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * 설정 안의 **실시간 위젯 미리보기** — 실제 홈 화면 위젯과 같은 계산([WidgetStyle.colors] · [WidgetStyle.sizes])을
 * 그대로 써서, 투명도·테마·글자색·글자 크기를 고르는 즉시 같은 비율·같은 색으로 바뀐다.
 *
 * 뒤에 깔린 밤하늘은 **홈 화면 배경화면 예시**다. 그래서 투명 (0%) 를 고르면 배경·테두리가 사라지고
 * 이 예시 위에 글자·아이콘만 남으며, `자동` 글자색이면 어두운 배경화면으로 보고 흰색 계열로 뒤집힌다
 * (실제 위젯이 `WallpaperManager` 로 판단하는 것과 같은 결과 — 여기서는 예시가 항상 어두운 밤하늘).
 *
 * 글자 크기는 sp 라서 휴대폰의 글꼴 크기 설정도 실제 위젯과 똑같이 따라간다.
 */
@Composable
private fun WidgetStylePreview(style: WidgetStyle.Style) {
    val colors = WidgetStyle.colors(
        style = style,
        systemDark = isSystemInDarkTheme(),
        // 예시 배경화면(밤하늘)은 어둡다 → 투명 0% + 자동 글자색이면 실제 위젯처럼 흰 글자.
        wallpaperSupportsDarkText = false,
    )
    val sizes = WidgetStyle.sizes(style.fontSize)

    Text(
        text = "미리보기 · 홈 화면 예시 · 할 일 본문 ${sizes.text}sp",
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    Box(
        Modifier
            .fillMaxWidth()
            .height(230.dp)
            .clip(RoundedCornerShape(18.dp)),
    ) {
        // 홈 화면 배경화면 예시 — 투명·반투명일 때 이 그림이 위젯 뒤로 비친다.
        PreviewWallpaper(Modifier.matchParentSize())
        Column(
            Modifier
                .fillMaxSize()
                .padding(10.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(colors.background))
                .border(1.dp, Color(colors.stroke), RoundedCornerShape(22.dp))
                .padding(start = 12.dp, top = 4.dp, end = 8.dp, bottom = 4.dp),
        ) {
            // 제목 줄 — `할 일` · `남은 n개` · ↻ (실제 레이아웃과 같은 36dp 높이).
            Row(
                modifier = Modifier.fillMaxWidth().height(36.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "할 일",
                    fontSize = sizes.title.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(colors.title),
                )
                Text(
                    text = "남은 2개",
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                    fontSize = sizes.count.sp,
                    color = Color(colors.sub),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    painter = painterResource(R.drawable.ic_widget_refresh),
                    contentDescription = null,
                    tint = Color(colors.icon),
                    modifier = Modifier.size(24.dp),
                )
            }
            // 위젯 상단 탭 — 실제 위젯과 같은 모양(고른 탭만 분류 색 알약).
            Row(
                modifier = Modifier.fillMaxWidth().height(28.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PreviewTab("전체", selected = true, accent = colors.accent, sizes = sizes)
                PreviewTab("💼 업무", selected = false, accent = colors.work, sizes = sizes)
                PreviewTab("🏠 개인", selected = false, accent = colors.personal, sizes = sizes)
            }
            PreviewRow(
                text = "📌 주간 회의 자료 정리",
                badge = "업무",
                badgeColor = colors.work,
                colors = colors,
                sizes = sizes,
                done = false,
            )
            PreviewRow(
                text = "저녁 장보기 목록 만들기",
                badge = "개인",
                badgeColor = colors.personal,
                colors = colors,
                sizes = sizes,
                done = false,
            )
        }
    }
}

/** 미리보기의 탭 한 칸 — 실제 위젯 탭과 같은 알약 모양·크기. */
@Composable
private fun PreviewTab(
    label: String,
    selected: Boolean,
    accent: Int,
    sizes: WidgetStyle.TextSizes,
) {
    Box(
        modifier = Modifier
            .height(26.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) Color(accent).copy(alpha = 0.15f) else Color.Transparent)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = sizes.tab.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) Color(accent) else Color(0xFF9A9AA6),
            maxLines = 1,
        )
    }
}

/** 미리보기의 할 일 한 줄 — 동그라미 · 본문 · 분류 배지 (실제 위젯과 같은 순서·정렬). */
@Composable
private fun PreviewRow(
    text: String,
    badge: String,
    badgeColor: Int,
    colors: WidgetStyle.Colors,
    sizes: WidgetStyle.TextSizes,
    done: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(if (done) R.drawable.ic_todo_check_on else R.drawable.ic_todo_check_off),
            contentDescription = null,
            tint = Color(if (done) colors.checkOn else colors.icon),
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = text,
            modifier = Modifier.weight(1f).padding(start = 8.dp, end = 6.dp),
            fontSize = sizes.text.sp,
            color = Color(colors.text),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = badge,
            fontSize = sizes.kind.sp,
            color = Color(badgeColor),
            maxLines = 1,
        )
    }
}

/** 미리보기 뒤에 깔리는 배경화면 예시 — 어두운 밤하늘과 별 몇 개. */
@Composable
private fun PreviewWallpaper(modifier: Modifier) {
    Canvas(modifier) {
        drawRect(
            brush = Brush.verticalGradient(
                listOf(Color(0xFF04060D), Color(0xFF141E36), Color(0xFF2C3A5C)),
            ),
        )
        val stars = listOf(
            0.08f to 0.14f, 0.22f to 0.30f, 0.35f to 0.10f, 0.47f to 0.42f,
            0.58f to 0.20f, 0.70f to 0.55f, 0.83f to 0.16f, 0.92f to 0.38f,
            0.15f to 0.62f, 0.40f to 0.78f, 0.63f to 0.86f, 0.88f to 0.70f, 0.76f to 0.04f,
        )
        stars.forEach { (x, y) ->
            drawCircle(
                color = Color(0xCCE8F0FF),
                radius = 1.3.dp.toPx(),
                center = Offset(size.width * x, size.height * y),
            )
        }
    }
}

/** 배경 투명도·테마·글자색 고르기 — 한 줄짜리 3지선다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> StyleChoice(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (value, text) ->
            SegmentedButton(
                selected = value == selected,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    inactiveContainerColor = Color.Transparent,
                    inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                label = {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        softWrap = false,
                    )
                },
            )
        }
    }
}

/**
 * `🌐 웹 버전으로 열기` — 기기 **기본 브라우저**(`Intent.ACTION_VIEW`)로 웹 버전 주소를 연다.
 * 브라우저 앱이 없는 기기에서도 앱이 죽지 않도록, 열지 못하면 토스트로 알린다.
 */
/**
 * `알림 설정 열기` — 이 앱의 알림 설정 화면으로 바로 간다(권한이 꺼져 있을 때 특히 유용).
 * 기기가 그 화면을 열어 주지 못하면 앱 알림 설정 목록으로 물러난다.
 */
private fun openNotificationSettings(context: Context) {
    // minSdk 26 이라 앱 알림 설정 화면을 바로 열 수 있다.
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "휴대폰 설정에서 알림을 켜 주세요", Toast.LENGTH_SHORT).show()
        }
    }
}

private fun openWebVersion(context: Context) {
    val address = WebVersion.URL.trim()
    if (!WebVersion.isOpenableAddress(address)) {
        Toast.makeText(context, WebVersion.NO_BROWSER_MESSAGE, Toast.LENGTH_SHORT).show()
        return
    }
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, WebVersion.NO_BROWSER_MESSAGE, Toast.LENGTH_SHORT).show()
    }
}

/**
 * `주소 복사` — 웹 버전 주소를 클립보드로 복사하고 토스트로 알린다.
 * 안드로이드 13 이상은 시스템이 복사 미리보기를 띄우므로 앱 토스트는 그 위에 짧게 겹친다.
 */
private fun copyWebAddress(context: Context) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    if (clipboard != null) {
        clipboard.setPrimaryClip(ClipData.newPlainText("할일관리 웹 주소", WebVersion.URL))
    }
    Toast.makeText(context, WebVersion.COPIED_MESSAGE, Toast.LENGTH_SHORT).show()
}

/** 설정 화면에 보이는 이름 — 저장 값([WidgetStyle])과 따로 둔다. */
private val WidgetStyle.Transparency.label: String
    get() = when (this) {
        WidgetStyle.Transparency.TRANSPARENT -> "투명 (0%)"
        WidgetStyle.Transparency.TRANSLUCENT -> "반투명 (50%)"
        WidgetStyle.Transparency.OPAQUE -> "불투명 (100%)"
    }

private val WidgetStyle.Theme.label: String
    get() = when (this) {
        WidgetStyle.Theme.SYSTEM -> "시스템(자동)"
        WidgetStyle.Theme.LIGHT -> "라이트"
        WidgetStyle.Theme.DARK -> "다크"
    }

private val WidgetStyle.TextColor.label: String
    get() = when (this) {
        WidgetStyle.TextColor.AUTO -> "자동(배경 맞춤)"
        WidgetStyle.TextColor.WHITE -> "흰색"
        WidgetStyle.TextColor.BLACK -> "검정"
    }

private val WidgetStyle.FontSize.label: String
    get() = when (this) {
        WidgetStyle.FontSize.SMALL -> "작게"
        WidgetStyle.FontSize.NORMAL -> "보통"
        WidgetStyle.FontSize.LARGE -> "크게"
        WidgetStyle.FontSize.XLARGE -> "아주 크게"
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

@Composable
private fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp, vertical = 6.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(18.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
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
