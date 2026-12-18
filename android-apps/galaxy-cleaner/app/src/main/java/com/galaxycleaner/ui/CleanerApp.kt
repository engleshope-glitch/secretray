package com.galaxycleaner.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.galaxycleaner.core.logic.DeleteChunking
import com.galaxycleaner.core.logic.DeletePolicy
import com.galaxycleaner.core.logic.FileGrouper
import com.galaxycleaner.core.logic.SizeFormatter
import com.galaxycleaner.data.PermissionHelper
import com.galaxycleaner.ui.components.ActionBar
import com.galaxycleaner.ui.components.BulkDeleteGuideDialog
import com.galaxycleaner.ui.components.CleanupHistoryCard
import com.galaxycleaner.ui.components.ConfirmActionDialog
import com.galaxycleaner.ui.components.DeleteProgressDialog
import com.galaxycleaner.ui.components.DeleteSummaryDialog
import com.galaxycleaner.ui.screens.JunkScreen
import com.galaxycleaner.ui.screens.RecordingsScreen
import com.galaxycleaner.ui.screens.ScreenshotsScreen
import kotlinx.coroutines.delay

private data class PendingConfirm(
    val section: CleanerSection,
    val trash: Boolean,
    val count: Int,
    val bytes: Long,
    val folderCount: Int = 0,
)

private data class PendingGuide(
    val section: CleanerSection,
    val trash: Boolean,
    val count: Int,
    val bytes: Long,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CleanerApp(viewModel: CleanerViewModel = viewModel()) {
    val context = LocalContext.current

    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val screenshotState by viewModel.screenshotState.collectAsStateWithLifecycle()
    val junkState by viewModel.junkState.collectAsStateWithLifecycle()
    val recordingState by viewModel.recordingState.collectAsStateWithLifecycle()
    val customFilter by viewModel.customFilter.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val deleteState by viewModel.deleteState.collectAsStateWithLifecycle()
    val previewState by viewModel.audioPreview.state.collectAsStateWithLifecycle()

    var tab by remember { mutableStateOf(CleanerSection.SCREENSHOTS) }
    val snackbarHostState = remember { SnackbarHostState() }

    // 화면에 돌아올 때마다 권한 상태를 새로 읽는다(설정에서 허용하고 돌아온 경우).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshPermissions()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(tab) { viewModel.ensureScanned(tab) }

    // 스캔 결과 안내 메시지
    LaunchedEffect(screenshotState.notice, junkState.notice, recordingState.notice) {
        val notice = when (tab) {
            CleanerSection.SCREENSHOTS -> screenshotState.notice
            CleanerSection.JUNK -> junkState.notice
            CleanerSection.RECORDINGS -> recordingState.notice
        } ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(notice)
        viewModel.clearNotice(tab)
    }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.refreshPermissions()
    }

    val deleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        viewModel.onSystemDeleteResult(approved = result.resultCode == Activity.RESULT_OK)
    }

    var pendingConfirm by remember { mutableStateOf<PendingConfirm?>(null) }
    var pendingGuide by remember { mutableStateOf<PendingGuide?>(null) }

    val requestMedia: () -> Unit = {
        mediaPermissionLauncher.launch(PermissionHelper.allPermissions())
    }

    val openAllFilesSettings: () -> Unit = {
        val packageUri = Uri.parse("package:${context.packageName}")
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, packageUri)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
        }
        runCatching { context.startActivity(intent) }.onFailure {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        }
    }

    // 시스템 확인 창은 한 번에 하나씩. VM 이 다음 묶음을 준비하면 이어서 띄운다.
    // 화면 회전 등으로 컴포지션이 다시 만들어져도 같은 요청을 두 번 띄우지 않는다.
    var launchedRequestId by rememberSaveable { mutableLongStateOf(-1L) }
    val pendingRequest = deleteState.pendingRequest
    LaunchedEffect(pendingRequest?.id) {
        val request = pendingRequest ?: return@LaunchedEffect
        if (launchedRequestId == request.id) return@LaunchedEffect
        launchedRequestId = request.id

        // 시스템 창에서 막 돌아온 직후에는 런처가 잠깐 실패할 수 있어 몇 번 다시 시도한다.
        var launched = false
        var attempts = 0
        while (!launched && attempts < 3) {
            launched = runCatching {
                deleteLauncher.launch(IntentSenderRequest.Builder(request.sender).build())
            }.isSuccess
            if (!launched) {
                attempts++
                delay(300)
            }
        }
        if (!launched) viewModel.onSystemDeleteLaunchFailed()
    }

    // 선택 현황(하단 바)
    val screenshotVisible = remember(screenshotState.items, screenshotState.filter, screenshotState.scannedAt, customFilter) {
        FileGrouper.filter(screenshotState.items, screenshotState.filter, screenshotState.scannedAt, custom = customFilter)
    }
    val screenshotSelected = remember(screenshotVisible, screenshotState.deselected) {
        screenshotVisible.filterNot { it.id in screenshotState.deselected }
    }
    val recordingVisible = remember(recordingState.items, recordingState.bucket, recordingState.scannedAt, customFilter) {
        recordingState.items.filter {
            recordingState.bucket.matches(it.lastModified, recordingState.scannedAt) &&
                customFilter.matches(it, recordingState.scannedAt)
        }.sortedByDescending { it.lastModified }
    }
    val recordingSelected = remember(recordingVisible, recordingState.deselected) {
        recordingVisible.filterNot { it.id in recordingState.deselected }
    }
    val junkSelectedFiles = remember(junkState.checked, junkState.groups) {
        junkState.groups.values.flatten().filter { it.id in junkState.checked }
    }

    Scaffold(
        // 엣지투엣지: 상태 바·내비게이션 바·디스플레이 컷아웃(safeDrawing) 인셋을
        // 상단 바(TopAppBar)와 하단 실행 바(ActionBar)가 각각 소비하고,
        // 남은 가로 인셋만 본문(탭·목록)에 적용된다. 이중 패딩은 생기지 않는다.
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                // 상태 바 + 디스플레이 컷아웃(가로/세로)을 피한다.
                windowInsets = WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Horizontal + WindowInsetsSides.Top,
                ),
                title = {
                    Column {
                        Text("저장공간 정리", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = when {
                                !permissions.readImages -> "권한을 허용하면 스캔할 수 있습니다"
                                permissions.allFiles -> "모든 파일 접근 허용됨"
                                else -> "미디어 정리 모드 (찌꺼기 정리는 권한 필요)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = {
                        when (tab) {
                            CleanerSection.SCREENSHOTS -> viewModel.rescanScreenshots()
                            CleanerSection.JUNK -> viewModel.rescanJunk()
                            CleanerSection.RECORDINGS -> viewModel.rescanRecordings()
                        }
                    }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "다시 검색")
                    }
                    IconButton(onClick = {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${context.packageName}"),
                            ),
                        )
                    }) {
                        Icon(Icons.Filled.Settings, contentDescription = "앱 설정")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        bottomBar = {
            when (tab) {
                CleanerSection.SCREENSHOTS -> ActionBar(
                    selectedCount = screenshotSelected.size,
                    selectedBytes = screenshotSelected.sumOf { it.sizeBytes },
                    onTrash = {
                        pendingConfirm = PendingConfirm(
                            CleanerSection.SCREENSHOTS,
                            trash = true,
                            count = screenshotSelected.size,
                            bytes = screenshotSelected.sumOf { it.sizeBytes },
                        )
                    },
                    onDelete = {
                        pendingConfirm = PendingConfirm(
                            CleanerSection.SCREENSHOTS,
                            trash = false,
                            count = screenshotSelected.size,
                            bytes = screenshotSelected.sumOf { it.sizeBytes },
                        )
                    },
                )
                CleanerSection.JUNK -> ActionBar(
                    selectedCount = junkSelectedFiles.size,
                    selectedBytes = junkSelectedFiles.sumOf { it.sizeBytes },
                    hint = if (junkState.checkedFolders.isNotEmpty()) {
                        "빈 폴더 ${junkState.checkedFolders.size}개는 '삭제'에서 함께 정리됩니다"
                    } else {
                        null
                    },
                    onTrash = {
                        pendingConfirm = PendingConfirm(
                            CleanerSection.JUNK,
                            trash = true,
                            count = junkSelectedFiles.size,
                            bytes = junkSelectedFiles.sumOf { it.sizeBytes },
                        )
                    },
                    onDelete = {
                        pendingConfirm = PendingConfirm(
                            CleanerSection.JUNK,
                            trash = false,
                            count = junkSelectedFiles.size,
                            bytes = junkSelectedFiles.sumOf { it.sizeBytes },
                            folderCount = junkState.checkedFolders.size,
                        )
                    },
                )
                CleanerSection.RECORDINGS -> ActionBar(
                    selectedCount = recordingSelected.size,
                    selectedBytes = recordingSelected.sumOf { it.sizeBytes },
                    onTrash = {
                        pendingConfirm = PendingConfirm(
                            CleanerSection.RECORDINGS,
                            trash = true,
                            count = recordingSelected.size,
                            bytes = recordingSelected.sumOf { it.sizeBytes },
                        )
                    },
                    onDelete = {
                        pendingConfirm = PendingConfirm(
                            CleanerSection.RECORDINGS,
                            trash = false,
                            count = recordingSelected.size,
                            bytes = recordingSelected.sumOf { it.sizeBytes },
                        )
                    },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding),
        ) {
            TabRow(selectedTabIndex = tab.ordinal) {
                CleanerSection.entries.forEach { section ->
                    Tab(
                        selected = tab == section,
                        onClick = {
                            if (tab != section) {
                                viewModel.audioPreview.stop()
                            }
                            tab = section
                        },
                        text = { Text(sectionLabel(section), style = MaterialTheme.typography.labelLarge) },
                    )
                }
            }

            // v1.0.3 — 상단에 최근 정리 기록(일시·확보 용량·건수)을 항상 보여 준다.
            CleanupHistoryCard(history = history, onClear = viewModel::clearHistory)

            Box(modifier = Modifier.weight(1f)) {
                when (tab) {
                    CleanerSection.SCREENSHOTS -> ScreenshotsScreen(
                        state = screenshotState,
                        permissions = permissions,
                        loader = viewModel.thumbnailLoader(),
                        customFilter = customFilter,
                        onRequestMedia = requestMedia,
                        onOpenAllFiles = openAllFilesSettings,
                        onToggleFolder = viewModel::toggleScreenshotFolder,
                        onFilterChange = viewModel::setScreenshotFilter,
                        onCustomFilterChange = viewModel::updateCustomFilter,
                        onToggleSelection = viewModel::toggleScreenshotSelection,
                        onSelectAll = viewModel::selectAllScreenshots,
                        onClearSelection = viewModel::clearScreenshotSelection,
                    )
                    CleanerSection.JUNK -> JunkScreen(
                        state = junkState,
                        permissions = permissions,
                        loader = viewModel.thumbnailLoader(),
                        onRequestMedia = requestMedia,
                        onOpenAllFiles = openAllFilesSettings,
                        onToggleFile = viewModel::toggleJunkChecked,
                        onToggleCategory = viewModel::toggleJunkCategory,
                        onToggleFolder = viewModel::toggleEmptyFolder,
                        onSelectAll = viewModel::selectAllJunk,
                        onClearSelection = viewModel::clearJunkSelection,
                    )
                    CleanerSection.RECORDINGS -> RecordingsScreen(
                        state = recordingState,
                        permissions = permissions,
                        preview = previewState,
                        loader = viewModel.thumbnailLoader(),
                        customFilter = customFilter,
                        onRequestMedia = requestMedia,
                        onOpenAllFiles = openAllFilesSettings,
                        onBucketChange = viewModel::setRecordingBucket,
                        onCustomFilterChange = viewModel::updateCustomFilter,
                        onToggleSelection = viewModel::toggleRecordingSelection,
                        onSelectAll = viewModel::selectAllRecordings,
                        onClearSelection = viewModel::clearRecordingSelection,
                        onTogglePreview = { file -> viewModel.audioPreview.toggle(file) },
                    )
                }
            }
        }
    }

    val confirm = pendingConfirm
    if (confirm != null) {
        val folderNote = if (confirm.folderCount > 0) "\n빈 폴더 ${confirm.folderCount}개도 함께 삭제됩니다." else ""
        ConfirmActionDialog(
            title = if (confirm.trash) "휴지통으로 이동할까요?" else "완전히 삭제할까요?",
            message = if (confirm.trash) {
                "선택한 ${confirm.count}개 파일(${SizeFormatter.format(confirm.bytes)})을 휴지통으로 이동합니다.\n" +
                    "휴지통에서 복원할 수 있습니다." + folderNote +
                    if (confirm.count > DeleteChunking.DEFAULT_CHUNK_SIZE) {
                        "\n\n${DeleteChunking.DEFAULT_CHUNK_SIZE}개씩 시스템 확인 창이 표시됩니다."
                    } else {
                        ""
                    }
            } else {
                "선택한 ${confirm.count}개 파일(${SizeFormatter.format(confirm.bytes)})을 삭제합니다.\n" +
                    "삭제 후에는 되돌릴 수 없습니다." + folderNote +
                    if (confirm.count > DeleteChunking.DEFAULT_CHUNK_SIZE) {
                        "\n\n${DeleteChunking.DEFAULT_CHUNK_SIZE}개씩 나누어 처리하며, 진행 화면에서 중단할 수 있습니다."
                    } else {
                        ""
                    }
            },
            confirmLabel = if (confirm.trash) "이동" else "삭제",
            onConfirm = {
                pendingConfirm = null
                val toTrash = confirm.trash && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                if (DeletePolicy.needsBulkGuide(
                        count = confirm.count,
                        sdkInt = Build.VERSION.SDK_INT,
                        allFilesAccess = permissions.allFiles,
                        trash = toTrash,
                    )
                ) {
                    pendingGuide = PendingGuide(
                        section = confirm.section,
                        trash = confirm.trash,
                        count = confirm.count,
                        bytes = confirm.bytes,
                    )
                } else {
                    viewModel.startDelete(confirm.section, confirm.trash)
                }
            },
            onDismiss = { pendingConfirm = null },
        )
    }

    val guide = pendingGuide
    if (guide != null) {
        BulkDeleteGuideDialog(
            count = guide.count,
            bytes = guide.bytes,
            trash = guide.trash,
            onOpenAllFiles = {
                pendingGuide = null
                openAllFilesSettings()
            },
            onContinue = {
                pendingGuide = null
                viewModel.startDelete(guide.section, guide.trash)
            },
            onDismiss = { pendingGuide = null },
        )
    }

    if (deleteState.active) {
        DeleteProgressDialog(state = deleteState, onCancel = viewModel::cancelDelete)
    }

    deleteState.summary?.let { summary ->
        DeleteSummaryDialog(summary = summary, onDismiss = viewModel::dismissDeleteSummary)
    }
}

private fun sectionLabel(section: CleanerSection): String = when (section) {
    CleanerSection.SCREENSHOTS -> "스크린샷·다운로드"
    CleanerSection.JUNK -> "찌꺼기"
    CleanerSection.RECORDINGS -> "통화 녹음"
}
