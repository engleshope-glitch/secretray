package com.ledgermanager.ledger.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.ledgermanager.ledger.BuildConfig
import com.ledgermanager.ledger.MainActivity
import com.ledgermanager.ledger.card.CardNotificationListenerService
import com.ledgermanager.ledger.data.CardLogEntry
import com.ledgermanager.ledger.data.CardPrefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 카드 결제 알림 자동 입력 설정 화면 (APK 전용).
 *
 * 가계부 웹앱 `⚙ 설정 › ⚡ 카드 알림 자동 입력 › ⚙ 알림 권한 · 자동 입력 설정`에서 들어온다. 여기서만 할 수 있는 것들:
 *  - 카드 결제 알림 자동 입력 켜기/끄기
 *  - 알림 접근 권한 상태 확인 + 시스템 설정 바로가기
 *  - 최근 자동 인식/기록 내역(왜 넣었는지 / 왜 건너뛰었는지)
 *  - PC용 링크 복사 / 공유
 *
 * v1.0.8 — 이 화면 안에 섞여 있던 `🎨 위젯 설정`은 [WidgetStyleScreen] 으로 완전히 분리했다.
 * 이제 홈 화면 ＋ 빠른 기록 위젯의 모양은 `⚙ 설정 › 🎨 위젯 설정`에서 바로 연다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { CardPrefs(context) }
    var tick by remember { mutableIntStateOf(0) }
    var enabled by remember { mutableStateOf(prefs.enabled) }
    val scroll = rememberScrollState()

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) tick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val hasAccess = remember(tick) { CardNotificationListenerService.isNotificationAccessEnabled(context) }
    val connected = remember(tick) { CardNotificationListenerService.connected }
    val lastPostedAt = remember(tick) { CardNotificationListenerService.lastPostedAt }
    val session = remember(tick) { prefs.loadSession() }
    val queueCount = remember(tick, enabled) { prefs.loadQueue().size }
    val logs = remember(tick) { prefs.loadLogs().sortedByDescending { it.atMillis }.take(20) }
    val notice = remember(tick) { prefs.lastNotice }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("카드 알림 자동 입력", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Text("←", fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "카드 결제 알림 자동 입력",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "카드사 앱의 결제 알림을 읽어 가계부에 자동으로 기록해요",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = enabled,
                            onCheckedChange = {
                                enabled = it
                                prefs.enabled = it
                                tick++
                            },
                        )
                    }

                    if (!hasAccess) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(
                            "알림 접근 권한이 꺼져 있어요. 권한을 허용해야 카드 알림을 읽을 수 있어요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        if (Build.VERSION.SDK_INT >= 33) {
                            Text(
                                "Android 13 이상에서는 직접 설치한 APK의 알림 접근이 '제한된 설정'으로 막힐 수 있어요. " +
                                    "아래 '앱 정보 · 제한된 설정'을 열어 오른쪽 위 ⋮ › 제한된 설정 허용 을 누른 뒤 다시 켜 주세요.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else if (!connected) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(
                            "권한은 허용돼 있지만 아직 알림 서비스에 연결되지 않았어요. 권한을 껐다가 다시 켜거나 앱을 다시 열어 주세요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }

                    if (lastPostedAt > 0L) {
                        val hm = remember(lastPostedAt) {
                            SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date(lastPostedAt))
                        }
                        Text(
                            "최근에 받은 알림 시각: " + hm + " · 알림 접근 권한이 동작하고 있어요",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (session == null) {
                        Text(
                            "가계부에 클라우드 로그인이 안 되어 있어요. 가계부 › 설정 › 클라우드 동기화에서 로그인하면 자동 기록이 시작돼요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (session.email.isNotEmpty()) {
                        Text(
                            "기록 계정: " + session.email,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { openNotificationAccessSettings(context) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (hasAccess) "알림 접근 권한 (허용됨)" else "알림 접근 권한 설정")
                        }
                        if (!hasAccess) {
                            OutlinedButton(
                                onClick = { openAppInfo(context) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("앱 정보 · 제한된 설정")
                            }
                        }
                    }

                    if (queueCount > 0) {
                        Text(
                            "보내지 못하고 기다리는 결제가 ${queueCount}건 있어요. 인터넷이 연결되면 다시 보내요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                    if (notice.isNotEmpty()) {
                        Text(
                            notice,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("💻 PC에서도 같은 장부", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "폰에서 쓴 기록이 PC 브라우저에도 그대로 보여요. 같은 계정으로 로그인만 하면 돼요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        MainActivity.PC_LINK,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(ClipData.newPlainText("가계부 PC 링크", MainActivity.PC_LINK))
                                Toast.makeText(context, "PC용 링크를 복사했어요", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("링크 복사") }
                        Button(
                            onClick = {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, MainActivity.PC_LINK)
                                    putExtra(Intent.EXTRA_SUBJECT, "가계부")
                                }
                                try {
                                    context.startActivity(Intent.createChooser(send, "PC용 링크 공유"))
                                } catch (e: Exception) {
                                    Toast.makeText(context, "공유할 앱을 찾지 못했어요", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("공유") }
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("최근 자동 인식 · 기록", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (logs.isEmpty()) {
                        Text(
                            "아직 기록이 없어요. 카드로 결제하면 여기에 표시돼요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        logs.forEachIndexed { index, log ->
                            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            LogRow(log)
                        }
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("이렇게 동작해요", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("• 카드사 앱 알림에서 결제(승인)만 골라 냅니다.", style = MaterialTheme.typography.bodySmall)
                    Text("• 취소·거절·입금·광고 알림은 넣지 않습니다.", style = MaterialTheme.typography.bodySmall)
                    Text("• 같은 날짜·같은 금액이 3분 안에 두 번 오면 1건만 넣습니다.", style = MaterialTheme.typography.bodySmall)
                    Text("• 보낸 결제는 가계부를 열 때 지출 내역으로 자동 입력됩니다.", style = MaterialTheme.typography.bodySmall)
                    Text("• 인터넷이 없으면 기기에 쌓아 두었다가 연결되면 다시 보냅니다.", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "가계부 " + BuildConfig.VERSION_NAME + " · Supabase 실시간 동기화",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun LogRow(log: CardLogEntry) {
    val (label, color) = when (log.status) {
        "sent" -> "기록됨" to Color(0xFF0CA678)
        "waiting" -> "대기" to Color(0xFFB26A00)
        else -> "건너뜀" to MaterialTheme.colorScheme.outline
    }
    val time = remember(log.atMillis) {
        SimpleDateFormat("MM.dd HH:mm", Locale.KOREA).format(Date(log.atMillis))
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    log.label.ifEmpty { "카드 알림" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    log.app + " · " + time,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                if (log.amount > 0) {
                    Text(
                        "%,d원".format(log.amount),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = color,
                    modifier = Modifier
                        .background(color.copy(alpha = 0.10f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
        }
        if (log.message.isNotEmpty()) {
            Text(
                log.message,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

private fun openNotificationAccessSettings(context: Context) {
    // Android 11+ 에서는 이 앱의 리스너 항목으로 바로 데려간다(없으면 아래 목록 화면으로).
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        try {
            val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
                putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(context, CardNotificationListenerService::class.java).flattenToString(),
                )
            }
            context.startActivity(detail)
            return
        } catch (e: Exception) {
            // 일부 제조사는 상세 화면을 지원하지 않는다 — 아래 목록 화면으로 내려간다.
        }
    }
    val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    try {
        context.startActivity(intent)
    } catch (e: Exception) {
        try {
            context.startActivity(Intent(Settings.ACTION_SETTINGS))
        } catch (e2: Exception) {
            Toast.makeText(context, "설정 화면을 열지 못했어요", Toast.LENGTH_SHORT).show()
        }
    }
}

/** Android 13+ '제한된 설정 허용'은 앱 정보 화면의 오른쪽 위 메뉴에 있다. */
private fun openAppInfo(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)),
        )
    } catch (e: Exception) {
        Toast.makeText(context, "앱 정보 화면을 열지 못했어요", Toast.LENGTH_SHORT).show()
    }
}
