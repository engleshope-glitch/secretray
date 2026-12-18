package com.memomanager.memo.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.memomanager.memo.BuildConfig
import com.memomanager.memo.R
import com.memomanager.memo.core.MemoBackup
import com.memomanager.memo.core.MemoColor
import com.memomanager.memo.core.MemoPalette
import com.memomanager.memo.core.Memos
import com.memomanager.memo.core.WebVersion
import com.memomanager.memo.core.WidgetFontSize
import com.memomanager.memo.core.WidgetStyle
import com.memomanager.memo.core.WidgetTextColor
import com.memomanager.memo.core.WidgetTextSize
import com.memomanager.memo.core.WidgetTheme
import com.memomanager.memo.core.WidgetTransparency
import com.memomanager.memo.data.RealtimeState
import com.memomanager.memo.data.RealtimeStatus
import com.memomanager.memo.data.SupabaseApi
import com.memomanager.memo.data.SyncState
import com.memomanager.memo.data.SyncStatus
import com.memomanager.memo.widget.WallpaperContrast

/** 설정 — 계정(로그인·회원가입)·동기화, 홈 화면 위젯, 앱 정보. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    sync: SyncState,
    realtime: RealtimeState,
    widgetStyle: WidgetStyle,
    trashCount: Int,
    memoCount: Int,
    kindCount: Int,
    onBack: () -> Unit,
    onOpenTrash: () -> Unit,
    onSignIn: (String, String) -> Unit,
    onSignUp: (String, String) -> Unit,
    onSignOut: () -> Unit,
    onSyncNow: () -> Unit,
    onRefreshWidget: () -> Unit,
    onWidgetStyleChange: (WidgetStyle) -> Unit,
    onExportJson: () -> String,
    onExportMarkdown: () -> String,
    onImportBackup: (String) -> String,
) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current

    // v1.1.0 — 백업 파일 내보내기·가져오기 (시스템 저장 위치 선택 창). 권한 요청 없이 쓸 수 있다.
    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(onExportJson().toByteArray(Charsets.UTF_8))
            } ?: error("출력 통로를 열지 못했어요")
        }.isSuccess
        Toast.makeText(
            context,
            if (ok) "백업 파일을 저장했어요" else "백업 파일을 저장하지 못했어요",
            Toast.LENGTH_SHORT,
        ).show()
    }
    val exportMarkdownLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(onExportMarkdown().toByteArray(Charsets.UTF_8))
            } ?: error("출력 통로를 열지 못했어요")
        }.isSuccess
        Toast.makeText(
            context,
            if (ok) "메모를 글로 저장했어요" else "파일을 저장하지 못했어요",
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

    /** 로그인·가입을 누르면 키보드를 내려 결과 문구가 가리지 않게 한다. */
    fun submitSignIn() {
        keyboard?.hide()
        onSignIn(email, password)
    }

    fun submitSignUp() {
        keyboard?.hide()
        onSignUp(email, password)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        // `safeDrawing` 은 키보드(ime) 높이까지 포함하므로, 이 화면 안에서는 `imePadding()` 을
        // 따로 걸지 않는다(걸면 키보드 높이가 두 번 빠져 v1.0.0 처럼 내용이 잘린다).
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
                subtitle = "내 계정으로 메모를 클라우드에 보관",
                modifier = Modifier.padding(top = 8.dp),
            ) {
                if (!sync.loggedIn) {
                    Text(
                        text = "이메일과 비밀번호로 로그인하면 메모가 이 폰과 클라우드에 함께 남고, " +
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
                                    submitSignIn()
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
                            onClick = ::submitSignIn,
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
                            onClick = ::submitSignUp,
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
                        SyncMessage(sync)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "처음이라면 회원가입으로 새 계정을 만들 수 있어요. 계정마다 메모가 따로 보관됩니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    InfoRow("계정", sync.email.ifBlank { "알 수 없음" })
                    InfoRow("상태", sync.statusLabel)
                    InfoRow("마지막 동기화", Memos.friendlyTime(sync.lastSyncedAt))
                    // v1.1.1 — 실시간(WebSocket) 구독이 붙었는지 보여 준다. 붙지 않으면 15초 폴링이 맡는다.
                    InfoRow("실시간 연결", realtime.label)
                    if (realtime.status == RealtimeStatus.ERROR && realtime.message.isNotBlank()) {
                        Text(
                            text = realtime.message +
                                " — 그동안은 15초마다 자동으로 맞추고, 위젯은 30분마다 새로 그립니다.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    if (sync.message.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        SyncMessage(sync)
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
                    text = "메모 영역만 주고받습니다. 같은 저장소를 쓰는 다른 앱(일정·할 일 등)의 데이터는 " +
                        "클라우드에 있는 그대로 두고 건드리지 않습니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            WebVersionSection()

            SectionCard(
                title = "보관함",
                subtitle = "지운 메모 복구 · 영구 삭제",
            ) {
                Text(
                    text = if (trashCount == 0) {
                        "지운 메모가 없어요. 메모를 지우면 바로 없애지 않고 여기에 모아 둡니다."
                    } else {
                        "지운 메모 ${trashCount}개가 보관함에 있어요. 복구하면 원래 목록으로 돌아가고, " +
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

            // v1.1.0 — 백업 · 복원 · 글(Markdown)로 내보내기
            SectionCard(
                title = "백업 · 복원",
                subtitle = "메모·분류·보관함을 파일로 보관하고 새 기기에서 불러오기",
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { exportJsonLauncher.launch("memo-backup-${MemoBackup.fileStamp()}.json") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) {
                        Text("JSON 내보내기", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = {
                            importLauncher.launch(
                                arrayOf("application/json", "text/plain", "application/octet-stream"),
                            )
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) {
                        Text("가져오기")
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { exportMarkdownLauncher.launch("memo-backup-${MemoBackup.fileStamp()}.md") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                ) {
                    Text("텍스트(Markdown)로 내보내기")
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "• JSON 내보내기 — 지금 메모 ${memoCount}개 · 분류 ${kindCount}개 · 보관함 항목을 파일 하나로 저장합니다.\n" +
                        "• 가져오기 — 백업 파일의 메모·분류 중 이 기기에 없는 것만 더합니다. 기존 메모는 덮어쓰거나 지우지 않아요.\n" +
                        "• 텍스트(Markdown) — 분류별로 정리한 읽기용 파일입니다. PC·다른 앱에서 열어 보거나 인쇄할 때 쓰세요.\n" +
                        "• 클라우드 로그인 없이도 백업·이전할 수 있고, 가져온 메모는 로그인하면 클라우드에도 이어집니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionCard(title = "홈 화면 위젯") {
                Text(
                    text = "홈 화면 빈 곳을 길게 누르고 [위젯] → [메모관리]를 고르면 추가됩니다.\n" +
                        "위쪽 탭(전체·업무·개인·내 분류)으로 골라 보고, 메모가 많으면 위젯 안에서 위아래로 밀어 모두 볼 수 있습니다.",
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

            SectionCard(
                title = "위젯 스타일",
                subtitle = "배경 투명도 · 테마 · 글자색 · 글자 크기",
            ) {
                Text(
                    text = "고른 모양이 홈 화면 위젯에 바로 적용됩니다. 아래 미리보기와 같은 색·크기로 그려집니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(14.dp))

                StyleLabel("배경 투명도")
                Spacer(Modifier.height(6.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    WidgetTransparency.entries.forEachIndexed { index, item ->
                        SegmentedButton(
                            selected = widgetStyle.transparency == item,
                            onClick = { onWidgetStyleChange(widgetStyle.copy(transparency = item)) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = WidgetTransparency.entries.size,
                            ),
                            label = {
                                Text(
                                    text = item.optionLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                )
                            },
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                StyleLabel("배경 테마")
                Spacer(Modifier.height(6.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    WidgetTheme.entries.forEachIndexed { index, item ->
                        SegmentedButton(
                            selected = widgetStyle.theme == item,
                            onClick = { onWidgetStyleChange(widgetStyle.copy(theme = item)) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = WidgetTheme.entries.size,
                            ),
                            label = {
                                Text(
                                    text = item.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                )
                            },
                        )
                    }
                }
                Text(
                    text = "시스템(자동)은 홈 화면이 라이트/다크일 때 그에 맞춰 그립니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )

                Spacer(Modifier.height(14.dp))
                StyleLabel("글자색")
                Spacer(Modifier.height(6.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    WidgetTextColor.entries.forEachIndexed { index, item ->
                        SegmentedButton(
                            selected = widgetStyle.textColor == item,
                            onClick = { onWidgetStyleChange(widgetStyle.copy(textColor = item)) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = WidgetTextColor.entries.size,
                            ),
                            label = {
                                Text(
                                    text = if (item == WidgetTextColor.AUTO) "자동" else item.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                )
                            },
                        )
                    }
                }
                Text(
                    text = "자동은 배경 테마에 맞춰 읽기 좋은 색을 고릅니다. 위젯 제목·메모 제목·요약·분류 배지·날짜·새로고침 아이콘에 함께 적용됩니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )

                Spacer(Modifier.height(14.dp))
                StyleLabel("글자 크기")
                Spacer(Modifier.height(6.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    WidgetFontSize.entries.forEachIndexed { index, item ->
                        SegmentedButton(
                            selected = widgetStyle.fontSize == item,
                            onClick = { onWidgetStyleChange(widgetStyle.copy(fontSize = item)) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = WidgetFontSize.entries.size,
                            ),
                            label = {
                                Text(
                                    text = item.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                )
                            },
                        )
                    }
                }
                Text(
                    text = "위젯 제목·메모 제목·요약·분류 배지·날짜·새로고침 아이콘이 함께 커지거나 작아집니다. 위젯 높이가 그대로면 한 번에 보이는 줄 수가 달라져요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )

                Spacer(Modifier.height(16.dp))
                WidgetStylePreview(widgetStyle)
            }

            SectionCard(title = "앱 정보") {
                InfoRow("앱 버전", BuildConfig.VERSION_NAME)
                InfoRow("동기화 영역", "메모(memos)만")
                InfoRow("클라우드", SupabaseApi.DEFAULT_URL.removePrefix("https://"))
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "계정 정보는 이 기기의 앱 전용 저장소에만 보관합니다. " +
                        "로그아웃해도 계정의 메모는 클라우드에 그대로 남아 있고, 다시 로그인하면 그대로 보입니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(28.dp))
        }
    }
}

/**
 * `⚙ 설정 → 웹 버전`(v1.0.9) — 웹앱 `일정수첩` 바로가기 카드.
 *
 * - `🌐 웹 버전으로 열기` — 기기 기본 브라우저(`Intent.ACTION_VIEW`)로 [WebVersion.URL] 을 연다.
 *   브라우저가 없는 기기에서는 토스트로 안내만 하고 앱을 닫지 않는다.
 * - `주소 복사` — 같은 주소를 클립보드에 넣고 토스트로 알린다(브라우저·PC 에 붙여넣을 때).
 *
 * 계정·동기화 카드 바로 아래에 두어 설정 화면을 열면 바로 보이게 했다.
 */
@Composable
private fun WebVersionSection() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    SectionCard(
        title = "웹 버전",
        subtitle = "브라우저에서 같은 계정의 메모 열기",
    ) {
        Text(
            text = "웹 ‘일정수첩’을 브라우저로 열면 같은 계정으로 로그인해 폰에서 적은 메모를 그대로 보고 고칠 수 있습니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = WebVersion.URL.removePrefix("https://").removeSuffix("/"),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { openWebVersion(context) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
            ) {
                Text(
                    text = "🌐 웹 버전으로 열기",
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(
                onClick = {
                    clipboard.setText(AnnotatedString(WebVersion.URL))
                    Toast.makeText(context, WebVersion.COPIED_MESSAGE, Toast.LENGTH_SHORT).show()
                },
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Text(text = "주소 복사", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** 웹 버전 주소를 기기 기본 브라우저로 연다. 브라우저가 없으면 안내만 남기고 앱은 그대로 둔다. */
private fun openWebVersion(context: Context) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(WebVersion.URL)))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, WebVersion.NO_BROWSER_MESSAGE, Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun StyleLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/**
 * 지금 고른 위젯 스타일을 위젯과 **같은 색 계산**(`WidgetStyle`)으로 보여 주는 미리보기.
 *
 * - 배경이 투명하면 카드 바탕이 그대로 비쳐 홈 화면에서 보일 모양과 같아진다.
 *   투명(0%)일 때는 어두운/밝은 “배경화면 예시”를 깔고 **테두리도 그리지 않아** 실제 홈 화면(완전 투명)과 같다(v1.0.5).
 * - 글자 크기도 위젯과 같은 sp 로 그려서, 고른 크기가 미리보기에 바로 반영된다.
 * - 여백·줄 배치를 위젯 레이아웃(`widget_memo.xml`)과 같게 맞춰 실제 비율에 가깝게 보여 준다.
 * - 배경화면 밝기는 위젯과 같은 [WallpaperContrast] 로 읽어 `자동` 글자색이 같은 색으로 나온다.
 */
@Composable
private fun WidgetStylePreview(style: WidgetStyle) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val wallpaperDark = remember(context) { WallpaperContrast.isDarkWallpaper(context) }
    val fakeWallpaperDark = wallpaperDark ?: systemDark
    val shape = RoundedCornerShape(18.dp)
    val transparent = style.transparency == WidgetTransparency.TRANSPARENT
    // 미리보기의 분류 배지도 위젯과 같은 색으로 — 고른 색(24색)이 위젯에서 어떻게 보이는지 그대로 보여 준다(v1.0.11).
    val badgeColor = if (style.textColor == WidgetTextColor.AUTO) {
        MemoPalette.accentOn(
            MemoColor.FOREST,
            if (style.backgroundIsDark(systemDark, wallpaperDark)) WidgetStyle.DARK_BG else WidgetStyle.LIGHT_BG,
        )
    } else {
        style.subArgb(systemDark, wallpaperDark)
    }

    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .then(
                    // 0% 면 아래 배경이 그대로 비친다 — 홈 화면 배경화면을 비슷하게 깔아 준다.
                    if (transparent) {
                        Modifier.background(
                            Brush.linearGradient(
                                listOf(
                                    if (fakeWallpaperDark) Color(0xFF2E3440) else Color(0xFFDCE3EC),
                                    if (fakeWallpaperDark) Color(0xFF101318) else Color(0xFFF6FAFE),
                                ),
                            ),
                        )
                    } else {
                        Modifier
                    },
                )
                .background(Color(style.backgroundArgb(systemDark, wallpaperDark)), shape)
                .then(
                    // 투명(0%)은 테두리 없이 완전히 비운다 — 위젯(widget_bg_transparent)과 같은 모양.
                    if (transparent) {
                        Modifier
                    } else {
                        Modifier.border(1.dp, Color(style.strokeArgb(systemDark, wallpaperDark)), shape)
                    },
                ),
        ) {
            Column(Modifier.padding(start = 16.dp, top = 4.dp, end = 8.dp, bottom = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "메모",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color(style.titleArgb(systemDark, wallpaperDark)),
                        fontSize = style.scaledSp(WidgetTextSize.TITLE_SP).sp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "전체 3 · 📌 1",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(style.subArgb(systemDark, wallpaperDark)),
                        fontSize = style.scaledSp(WidgetTextSize.COUNT_SP).sp,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        painter = painterResource(R.drawable.ic_widget_refresh),
                        contentDescription = null,
                        tint = Color(style.iconArgb(systemDark, wallpaperDark)),
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.height(2.dp))
                // 위젯처럼 분류 탭(v1.0.8) — 고른 탭만 알약 배경으로 강조한다.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PreviewTab(
                        label = "전체",
                        selected = true,
                        style = style,
                        systemDark = systemDark,
                        wallpaperDark = wallpaperDark,
                    )
                    PreviewTab(
                        label = "업무",
                        selected = false,
                        style = style,
                        systemDark = systemDark,
                        wallpaperDark = wallpaperDark,
                    )
                    PreviewTab(
                        label = "개인",
                        selected = false,
                        style = style,
                        systemDark = systemDark,
                        wallpaperDark = wallpaperDark,
                    )
                }
                Spacer(Modifier.height(4.dp))
                // 위젯처럼 제목(굵게) + 요약 + 분류 배지 + 날짜 배치(v1.0.7).
                PreviewMemoRow(
                    title = "장보기 목록",
                    summary = "우유 · 계란 · 두부",
                    badge = "🛒 쇼핑",
                    badgeColor = badgeColor,
                    date = "12.02",
                    style = style,
                    systemDark = systemDark,
                    wallpaperDark = wallpaperDark,
                )
                Spacer(Modifier.height(6.dp))
                PreviewMemoRow(
                    title = "내일 9시 병원 예약",
                    summary = "",
                    badge = "",
                    date = "12.01",
                    style = style,
                    systemDark = systemDark,
                    wallpaperDark = wallpaperDark,
                )
            }
        }
        if (transparent) {
            Text(
                text = if (style.textColor == WidgetTextColor.AUTO && wallpaperDark == true) {
                    "지금 배경화면이 어두워서 글자색 자동이 흰색으로 나옵니다."
                } else {
                    "위쪽 바탕은 배경화면 예시입니다. 실제 홈 배경화면이 그대로 비칩니다."
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/**
 * 미리보기의 분류 탭 — 위젯과 같은 글자색·크기로 그리고, 고른 탭만 알약 배경을 15%로 칠한다(v1.0.8).
 * (위젯은 `widget_tab_bg` 그림에 `setColorFilter` + `setImageAlpha` 로 같은 모양을 만든다.)
 */
@Composable
private fun PreviewTab(
    label: String,
    selected: Boolean,
    style: WidgetStyle,
    systemDark: Boolean,
    wallpaperDark: Boolean?,
) {
    Box(
        modifier = Modifier
            .padding(end = 4.dp)
            .background(
                if (selected) Color(style.textArgb(systemDark, wallpaperDark)).copy(alpha = 0.15f) else Color.Transparent,
                RoundedCornerShape(999.dp),
            )
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color(if (selected) style.textArgb(systemDark, wallpaperDark) else style.subArgb(systemDark, wallpaperDark)),
            fontSize = style.scaledSp(WidgetTextSize.TAB_SP).sp,
            maxLines = 1,
        )
    }
}

/**
 * 미리보기의 메모 한 줄 — 위젯과 같은 색·크기로 제목(굵게)·요약·분류 배지·날짜를 그린다.
 * (v1.0.7: 위젯 레이아웃과 같은 순서 — 제목/요약 왼쪽, 배지·날짜 오른쪽.)
 */
@Composable
private fun PreviewMemoRow(
    title: String,
    summary: String,
    badge: String,
    date: String,
    style: WidgetStyle,
    systemDark: Boolean,
    wallpaperDark: Boolean?,
    badgeColor: Int = style.subArgb(systemDark, wallpaperDark),
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Bold,
                color = Color(style.textArgb(systemDark, wallpaperDark)),
                fontSize = style.scaledSp(WidgetTextSize.MEMO_SP).sp,
                maxLines = 1,
            )
            if (summary.isNotBlank()) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(style.subArgb(systemDark, wallpaperDark)),
                    fontSize = style.scaledSp(WidgetTextSize.SUMMARY_SP).sp,
                    maxLines = 1,
                )
            }
        }
        if (badge.isNotBlank()) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                color = Color(badgeColor),
                fontSize = style.scaledSp(WidgetTextSize.KIND_SP).sp,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = date,
            style = MaterialTheme.typography.labelSmall,
            color = Color(style.subArgb(systemDark, wallpaperDark)),
            fontSize = style.scaledSp(WidgetTextSize.DATE_SP).sp,
        )
    }
}

/**
 * 로그인·동기화 결과 문구. 오류는 색만이 아니라 배경까지 바꿔 눈에 띄게 보여 준다
 * (v1.0.0 은 로그인 실패 시 아무 문구도 남기지 않고 앱이 종료되기도 했다).
 */
@Composable
private fun SyncMessage(sync: SyncState) {
    val message = sync.message
    if (message.isBlank()) return
    if (sync.status == SyncStatus.ERROR) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.errorContainer,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    } else {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
