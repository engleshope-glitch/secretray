package com.memomanager.memo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.memomanager.memo.R
import com.memomanager.memo.core.Memo
import com.memomanager.memo.core.MemoColor
import com.memomanager.memo.core.MemoCounts
import com.memomanager.memo.core.MemoFilter
import com.memomanager.memo.core.MemoKindDef
import com.memomanager.memo.core.MemoKinds
import com.memomanager.memo.core.MemoPalette
import com.memomanager.memo.core.MemoSearch
import com.memomanager.memo.core.Memos
import com.memomanager.memo.core.SearchHit
import com.memomanager.memo.data.SyncState
import com.memomanager.memo.data.SyncStatus
import com.memomanager.memo.ui.theme.tnum
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 앱의 첫 화면. 설정은 같은 액티비티 안에서 화면만 바꿔 연다. */
@Composable
fun MemoApp(viewModel: MemoViewModel) {
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showTrash by rememberSaveable { mutableStateOf(false) }
    val sync by viewModel.sync.collectAsStateWithLifecycle()
    val realtime by viewModel.realtime.collectAsStateWithLifecycle()
    val widgetStyle by viewModel.widgetStyle.collectAsStateWithLifecycle()
    val trash by viewModel.trash.collectAsStateWithLifecycle()
    val kinds by viewModel.kinds.collectAsStateWithLifecycle()
    val allMemos by viewModel.memos.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    // 화면이 보이는 동안 15초마다 클라우드를 확인한다(웹 일정수첩과 같은 주기).
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // v1.1.1 — 화면에 보이는 동안 실시간(WebSocket)으로 상대 기기 변경을 바로 당긴다.
            // 15초 폴링은 그대로 두어 실시간이 끊겨도 동기화가 멈추지 않게 한다(백업).
            viewModel.startRealtime()
            try {
                while (true) {
                    viewModel.autoSync()
                    delay(15_000)
                }
            } finally {
                viewModel.stopRealtime()
            }
        }
    }

    when {
        showTrash -> {
            BackHandler { showTrash = false }
            TrashScreen(
                entries = trash,
                kinds = kinds,
                onBack = { showTrash = false },
                onRestore = { viewModel.restoreFromTrash(it.id) != null },
                onPurge = { viewModel.purgeFromTrash(it.id) },
                onEmptyAll = { viewModel.emptyTrash() },
            )
        }

        showSettings -> {
            BackHandler { showSettings = false }
            SettingsScreen(
                sync = sync,
                realtime = realtime,
                widgetStyle = widgetStyle,
                trashCount = trash.size,
                memoCount = allMemos.size,
                kindCount = kinds.size,
                onBack = { showSettings = false },
                onOpenTrash = { showTrash = true },
                onSignIn = viewModel::signIn,
                onSignUp = viewModel::signUp,
                onSignOut = viewModel::signOut,
                onSyncNow = viewModel::syncNow,
                onRefreshWidget = viewModel::refreshWidget,
                onWidgetStyleChange = viewModel::setWidgetStyle,
                onExportJson = viewModel::backupJson,
                onExportMarkdown = viewModel::backupMarkdown,
                onImportBackup = viewModel::importBackup,
            )
        }

        else -> MemoScreen(
            viewModel = viewModel,
            sync = sync,
            onOpenSettings = { showSettings = true },
            onOpenTrash = { showTrash = true },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemoScreen(
    viewModel: MemoViewModel,
    sync: SyncState,
    onOpenSettings: () -> Unit,
    onOpenTrash: () -> Unit,
) {
    val memos by viewModel.memos.collectAsStateWithLifecycle()
    val kinds by viewModel.kinds.collectAsStateWithLifecycle()
    val trash by viewModel.trash.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val addKind by viewModel.addKind.collectAsStateWithLifecycle()

    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var showKinds by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    // v1.1.3 — 추가·고정·보관·저장에 가벼운 진동(할일관리 앱과 같은 패턴).
    val haptic = LocalHapticFeedback.current

    val counts = remember(memos) { Memos.counts(memos) }
    val visible = remember(memos, filter) { Memos.filter(memos, filter) }

    // 검색은 고른 분류와 상관없이 모든 메모에서 찾는다(결과 줄에 분류 배지가 보인다).
    val searching = MemoSearch.isActive(query)
    val hits = remember(memos, kinds, query) { MemoSearch.search(memos, kinds, query) }

    // 검색 중 뒤로 가기를 누르면 검색만 닫고, 앱은 닫지 않는다.
    BackHandler(enabled = searching) {
        query = ""
        focusManager.clearFocus()
    }

    // 다른 기기에서 분류가 지워져 보던 필터가 사라졌으면 전체로 돌린다.
    LaunchedEffect(kinds, filter) { viewModel.ensureFilterExists() }

    fun submit() {
        if (viewModel.add(title, body)) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            title = ""
            body = ""
            keyboard?.hide()
        } else {
            scope.launch { snackbarHostState.showSnackbar("제목이나 내용을 적어 주세요") }
        }
    }

    fun deleteMemo(memo: Memo) {
        // v1.0.12 — 바로 지우지 않고 보관함으로 옮긴다. 되돌리기를 누르면 보관함에서 끼낸다.
        viewModel.delete(memo.id) ?: return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            val result = snackbarHostState.showSnackbar(
                message = "메모를 보관함으로 옮겼어요",
                actionLabel = "되돌리기",
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                viewModel.restoreFromTrash(memo.id)
            }
        }
    }

    // 키보드가 올라오면 키보드 높이만큼, 내려와 있으면 내비게이션 바 높이만큼만 아래를 비운다.
    // (v1.0.0 은 Scaffold 가 `safeDrawing` 으로 이미 키보드 높이를 padding 에 넣어 준 데다
    //  Column 에 `imePadding()` 을 또 걸어 키보드 높이가 두 번 빠졌다 → 칩·추가 버튼·목록이 잘렸다.)
    val bottomInset = WindowInsets.ime
        .union(WindowInsets.navigationBars)
        .only(WindowInsetsSides.Bottom)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        // 하단(내비게이션 바·키보드)은 아래에서 직접 다루므로 위·가로만 Scaffold 가 맡는다.
        contentWindowInsets = WindowInsets.safeDrawing
            .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.windowInsetsPadding(bottomInset),
            )
        },
    ) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner)
                .windowInsetsPadding(bottomInset),
        ) {
            Header(
                counts = counts,
                sync = sync,
                trashCount = trash.size,
                onOpenTrash = onOpenTrash,
                onOpenSettings = onOpenSettings,
            )
            SearchBar(
                query = query,
                onQueryChange = { query = it },
                onClear = {
                    query = ""
                    focusManager.clearFocus()
                },
            )

            if (searching) {
                // 검색 중에는 빠른 추가·분류 필터를 잠시 감추고 결과에 화면을 내준다.
                SearchResults(
                    query = query.trim(),
                    hits = hits,
                    kinds = kinds,
                    onOpen = { memo ->
                        keyboard?.hide()
                        focusManager.clearFocus()
                        editingId = memo.id
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            } else {
                FilterRow(
                    kinds = kinds,
                    filter = filter,
                    counts = counts,
                    onSelect = viewModel::setFilter,
                    onManageKinds = { showKinds = true },
                )
                QuickAdd(
                    title = title,
                    body = body,
                    onTitleChange = { raw ->
                        // 제목이 길어지면 본문에 쓸 수 있는 글자 수가 줄어든다(한 덩어리 본문 300자).
                        title = raw.take(Memos.MAX_TITLE)
                        val limit = Memos.bodyLimit(title)
                        if (body.length > limit) body = body.take(limit)
                    },
                    onBodyChange = { raw -> body = raw.take(Memos.bodyLimit(title)) },
                    kinds = kinds,
                    kind = addKind,
                    onKindChange = viewModel::setAddKind,
                    onSubmit = ::submit,
                )

                val pinned = visible.filter { it.pinned }
                val others = visible.filterNot { it.pinned }

                if (visible.isEmpty()) {
                    EmptyState(
                        filter = filter,
                        kinds = kinds,
                        onShowAll = { viewModel.setFilter(MemoFilter.ALL) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
                    ) {
                        if (pinned.isNotEmpty()) {
                            item(key = "label_pinned") { SectionLabel("📌 고정 ${pinned.size}") }
                            items(pinned, key = { it.id }) { memo ->
                                MemoRow(
                                    memo = memo,
                                    kind = kinds.firstOrNull { it.id == memo.kind },
                                    onEdit = { editingId = memo.id },
                                    onTogglePin = { viewModel.togglePin(memo.id) },
                                    onDelete = { deleteMemo(memo) },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                        if (others.isNotEmpty()) {
                            if (pinned.isNotEmpty()) item(key = "label_recent") { SectionLabel("최근 ${others.size}") }
                            items(others, key = { it.id }) { memo ->
                                MemoRow(
                                    memo = memo,
                                    kind = kinds.firstOrNull { it.id == memo.kind },
                                    onEdit = { editingId = memo.id },
                                    onTogglePin = { viewModel.togglePin(memo.id) },
                                    onDelete = { deleteMemo(memo) },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                    }
                }
            }
        }

        val editing = editingId?.let { id -> memos.firstOrNull { it.id == id } }
        if (editing != null) {
            EditMemoSheet(
                memo = editing,
                kinds = kinds,
                onDismiss = { editingId = null },
                onSave = { memoTitle, memoBody, kindId, pinned, color ->
                    if (viewModel.update(editing.id, memoTitle, memoBody, kindId, pinned, color)) editingId = null
                },
                onDelete = {
                    editingId = null
                    deleteMemo(editing)
                },
            )
        }

        if (showKinds) {
            KindManagerSheet(
                kinds = kinds,
                counts = counts,
                onDismiss = { showKinds = false },
                onAdd = viewModel::addKind,
                onRename = viewModel::renameKind,
                onDelete = viewModel::deleteKind,
            )
        }
    }
}

@Composable
private fun Header(
    counts: MemoCounts,
    sync: SyncState,
    trashCount: Int,
    onOpenTrash: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 8.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "메모",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                // v1.1.2 — 부제의 📌 이모지를 걷어내 기준선을 맞추고 숫자는 고정폭으로 적는다.
                text = if (counts.all == 0) "제목과 내용을 나눠 적어 두세요" else "메모 ${counts.all}개 · 고정 ${counts.pinned}",
                style = MaterialTheme.typography.bodySmall.tnum(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // 헤더 아이콘 순서 통일(2026-12-18) — [동기화점] [보관함] [설정].
        SyncDot(sync)
        // 🗑 보관함 진입 — 지운 메모는 여기 모여 있고, 오른쪽 숫자는 그 개수.
        IconButton(
            onClick = onOpenTrash,
            modifier = Modifier.semantics {
                contentDescription = if (trashCount == 0) "보관함" else "보관함, 지운 메모 ${trashCount}개"
            },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                if (trashCount > 0) {
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = "$trashCount",
                        style = MaterialTheme.typography.labelSmall.tnum(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        IconButton(onClick = onOpenSettings) {
            Icon(
                imageVector = Icons.Default.Settings,
                contentDescription = "설정",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/** 클라우드 상태 점 — 색만으로도 상태를 읽을 수 있게 설명을 붙인다. */
@Composable
private fun SyncDot(sync: SyncState) {
    val color: Color = when {
        !sync.loggedIn -> MaterialTheme.colorScheme.outlineVariant
        sync.status == SyncStatus.SYNCED -> MaterialTheme.colorScheme.tertiary
        sync.status == SyncStatus.ERROR -> MaterialTheme.colorScheme.error
        sync.status == SyncStatus.SYNCING -> MaterialTheme.colorScheme.primary
        sync.status == SyncStatus.OFFLINE -> MaterialTheme.colorScheme.outline
        else -> MaterialTheme.colorScheme.outline
    }
    val label = if (sync.loggedIn) "클라우드 ${sync.statusLabel}" else "로컬 저장"
    Box(
        Modifier
            .padding(end = 4.dp)
            .size(8.dp)
            .background(color, CircleShape)
            .semantics { contentDescription = label },
    )
}

/**
 * 검색 바 — 머리 바로 아래 한 줄. 돋보기 아이콘 · 입력칸 · 지우기(×).
 * 글자를 넣는 즉시(실시간) 제목·본문·분류 이름에서 찾는다.
 */
@Composable
private fun SearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 22.dp, top = 10.dp),
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = if (query.isBlank()) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(9.dp))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = "메모 검색 — 제목 · 내용 · 분류 · 초성(ㅇㅈ)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                )
            }
            // 지우기(×) 자리는 검색어가 없을 때도 비워 둔다 —
            // 버튼이 나타났다 사라지며 검색창 높이가 바뀌지 않게(입력 전후 같은 48dp, 터치 영역도 48dp).
            Box(
                modifier = Modifier.size(48.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (query.isNotEmpty()) {
                    IconButton(
                        onClick = onClear,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "검색어 지우기",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 검색 결과 — `‘검색어’ 결과 n개` 와 결과 줄(제목 · 일치 본문 미리보기 · 분류 배지 · 날짜).
 * 결과 줄을 누르면 그 메모의 수정 시트가 바로 열린다.
 */
@Composable
private fun SearchResults(
    query: String,
    hits: List<SearchHit>,
    kinds: List<MemoKindDef>,
    onOpen: (Memo) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (hits.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier.padding(top = 56.dp, start = 32.dp, end = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("🔍", fontSize = 28.sp)
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "‘$query’와 맞는 메모가 없어요",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "제목·내용·분류 이름으로 다시 찾아보세요. 자음만 넣어도 찾을 수 있어요(ㅇㅈ → 일정).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
    ) {
        item(key = "search_count") {
            Text(
                text = "‘$query’ 검색 결과 ${hits.size}개 · 모든 분류",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 2.dp),
            )
        }
        items(hits, key = { "hit_" + it.memo.id }) { hit ->
            SearchResultRow(
                hit = hit,
                kind = kinds.firstOrNull { it.id == hit.memo.kind },
                showDivider = hits.lastOrNull()?.memo?.id != hit.memo.id,
                onClick = { onOpen(hit.memo) },
            )
        }
    }
}

/** 검색 결과 한 줄 — 검색어에 걸린 곳을 강조해 보여 준다. */
@Composable
private fun SearchResultRow(
    hit: SearchHit,
    kind: MemoKindDef?,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(start = 22.dp, end = 22.dp, top = 11.dp, bottom = 11.dp),
        ) {
            Text(
                text = highlightedText(hit.title, hit.titleRanges),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (hit.snippet.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = highlightedText(hit.snippet, hit.snippetRanges),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                KindBadge(kind = kind, kindId = hit.memo.kind)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = Memos.shortStamp(hit.memo.createdAt),
                    style = MaterialTheme.typography.labelSmall.tnum(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (hit.memo.pinned) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        painter = painterResource(R.drawable.ic_pin),
                        contentDescription = "고정됨",
                        modifier = Modifier.size(10.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 22.dp),
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

/** 검색어에 걸린 글자만 색과 굵기로 강조한 문자열. 범위가 글자 밖이면 건너뛴다. */
@Composable
private fun highlightedText(text: String, ranges: List<IntRange>): AnnotatedString {
    val accent = MaterialTheme.colorScheme.primary
    return remember(text, ranges, accent) {
        buildAnnotatedString {
            append(text)
            for (range in ranges) {
                val start = range.first
                val end = range.last + 1
                if (start < 0 || end > text.length || start >= end) continue
                addStyle(
                    SpanStyle(color = accent, fontWeight = FontWeight.Bold),
                    start = start,
                    end = end,
                )
            }
        }
    }
}

/**
 * 분류 필터 — `전체` + 사용자가 만든 분류까지 **가로로 밀어서** 고른다.
 * 끝의 `＋` 로 분류 관리(추가·이름/색/이모지 수정·삭제)를 연다.
 */@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterRow(
    kinds: List<MemoKindDef>,
    filter: MemoFilter,
    counts: MemoCounts,
    onSelect: (MemoFilter) -> Unit,
    onManageKinds: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 22.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KindPill(
            label = "전체",
            count = counts.all,
            selected = filter.isAll,
            onClick = { onSelect(MemoFilter.ALL) },
        )
        for (def in kinds) {
            KindPill(
                label = def.label,
                count = counts.ofKind(def.id),
                selected = filter.kindId == def.id,
                onClick = { onSelect(MemoFilter.kind(def.id)) },
            )
        }
        IconButton(
            onClick = onManageKinds,
            modifier = Modifier.semantics { contentDescription = "분류 관리" },
        ) {
            Text(
                text = "＋",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KindPill(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = "$label $count",
                style = MaterialTheme.typography.labelLarge.tnum(),
                fontWeight = FontWeight.SemiBold,
            )
        },
        shape = RoundedCornerShape(999.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            containerColor = Color.Transparent,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = MaterialTheme.colorScheme.outlineVariant,
            selectedBorderColor = Color.Transparent,
        ),
    )
}

/** 빠른 추가 — 제목 한 줄 + 내용 여러 줄 + 분류 칩. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickAdd(
    title: String,
    body: String,
    onTitleChange: (String) -> Unit,
    onBodyChange: (String) -> Unit,
    kinds: List<MemoKindDef>,
    kind: String,
    onKindChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    val used = Memos.composeText(title, body).length
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp, vertical = 8.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp)) {
            OutlinedTextField(
                value = title,
                onValueChange = onTitleChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        "제목 (없어도 괜찮아요)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                shape = RoundedCornerShape(14.dp),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = body,
                onValueChange = onBodyChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        "내용을 적어 두세요",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                textStyle = MaterialTheme.typography.bodyMedium,
                minLines = 2,
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSubmit() }),
                shape = RoundedCornerShape(14.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (def in kinds) {
                        KindChip(
                            label = def.label,
                            selected = kind == def.id,
                            color = kindAccent(def),
                            onClick = { onKindChange(def.id) },
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "$used/${Memos.MAX_TEXT}",
                    style = MaterialTheme.typography.labelSmall.tnum(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = onSubmit,
                    enabled = title.isNotBlank() || body.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Text("추가", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KindChip(label: String, selected: Boolean, color: Color, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        },
        shape = RoundedCornerShape(999.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = color.copy(alpha = 0.14f),
            selectedLabelColor = color,
            containerColor = Color.Transparent,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 22.dp, top = 16.dp, bottom = 2.dp),
    )
}

/**
 * 목록 한 장 — v1.1.3 부터 **저장된 메모 색(color 24색)을 Google Keep 처럼 카드 바탕 파스텔**로 칠한다.
 * 제목은 굵게, 그 아래 본문 요약(1~2줄), 분류 배지·날짜·핀·삭제.
 * 글자색은 [MemoPalette.cardTitleArgb]·[MemoPalette.cardSubArgb] 가 카드 바탕과의 대비 4.5:1 이상을 보장한다.
 */
@Composable
private fun MemoRow(
    memo: Memo,
    kind: MemoKindDef?,
    onEdit: () -> Unit,
    onTogglePin: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = isSystemInDarkTheme()
    val cardBg = Color(MemoPalette.cardArgb(memo.color, dark))
    val titleColor = Color(MemoPalette.cardTitleArgb(memo.color, dark))
    val subColor = Color(MemoPalette.cardSubArgb(memo.color, dark))
    val haptic = LocalHapticFeedback.current
    Surface(
        color = cardBg,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onEdit)
                .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                // v1.1.2 — `[분류 배지][제목][날짜 우측 고정폭]` 3열 정렬.
                //   날짜는 오른쪽 끝에 최소 44dp 열로 맞추고 고정폭 숫자(tnum)로 적어 줄마다 자리가 같다.
                Row(verticalAlignment = Alignment.Top) {
                    KindBadge(kind = kind, kindId = memo.kind)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = memo.displayTitle,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        color = titleColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = Memos.shortStamp(memo.createdAt),
                        style = MaterialTheme.typography.labelSmall.tnum(),
                        color = subColor,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        modifier = Modifier.widthIn(min = 44.dp),
                    )
                }
                if (memo.summary.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = memo.summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = subColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // v1.1.2 — 핀·삭제 버튼 누르는 자리 38dp → 48dp(아이콘 16dp 는 그대로).
            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onTogglePin()
                },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_pin),
                    contentDescription = if (memo.pinned) "고정 해제" else "위에 고정",
                    modifier = Modifier.size(16.dp),
                    tint = if (memo.pinned) MaterialTheme.colorScheme.primary else subColor,
                )
            }
            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onDelete()
                },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "메모 삭제",
                    modifier = Modifier.size(16.dp),
                    tint = subColor,
                )
            }
        }
    }
}

/** 분류 배지 글자를 배지 바탕과 대비 4.5:1 이상으로 보정한다(v1.1.3). */
@Composable
private fun readableOn(fg: Color, bg: Color): Color =
    Color(MemoPalette.readableOn(fg.toArgb(), bg.toArgb()))

/** 분류 배지 색 — 기본 `업무` 는 인디고, `개인` 은 초록, 맞춤 분류는 고른 파스텔 색. */
@Composable
internal fun kindAccent(def: MemoKindDef?): Color = when {
    def == null -> MaterialTheme.colorScheme.outline
    def.id == MemoKinds.WORK -> readableOn(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer)
    def.id == MemoKinds.PERSONAL -> readableOn(MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.tertiaryContainer)
    else -> pastelAccent(def.color)
}

@Composable
internal fun kindContainer(def: MemoKindDef?): Color = when {
    def == null -> MaterialTheme.colorScheme.surfaceVariant
    def.id == MemoKinds.WORK -> MaterialTheme.colorScheme.primaryContainer
    def.id == MemoKinds.PERSONAL -> MaterialTheme.colorScheme.tertiaryContainer
    else -> pastelContainer(def.color)
}

/**
 * 맞춤 분류 배지 글자 — 24색 이름표의 색을 테마 밝기에 맞춰 칠한다(v1.0.11).
 * 대비 계산은 [MemoPalette] 한 곳에 있어 위젯·설정 미리보기와 같은 값을 쓴다.
 */
@Composable
internal fun pastelAccent(color: MemoColor): Color =
    Color(MemoPalette.badgeAccentArgb(color, dark = isSystemInDarkTheme()))

/** 맞춤 분류 배지 바탕 — 대표 색을 옅게 섞은 파스텔(다크 테마에서는 어두운 쪽). */
@Composable
internal fun pastelContainer(color: MemoColor): Color =
    Color(MemoPalette.containerArgb(color, dark = isSystemInDarkTheme()))

@Composable
internal fun KindBadge(kind: MemoKindDef?, kindId: String) {
    val fg = kindAccent(kind)
    val bg = kindContainer(kind)
    Text(
        text = kind?.label ?: MemoKinds.labelOf(kindId, MemoKinds.defaults),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = fg,
        modifier = Modifier
            .background(bg, RoundedCornerShape(999.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
private fun EmptyState(
    filter: MemoFilter,
    kinds: List<MemoKindDef>,
    onShowAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val name = filter.kindId?.let { MemoKinds.labelOf(it, kinds) }
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier.padding(top = 64.dp, start = 32.dp, end = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("📝", fontSize = 30.sp)
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (name == null) "아직 메모가 없어요" else "「$name」 메모가 없어요",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (name == null) {
                    "위에 제목과 내용을 적고 추가를 누르면 날짜와 함께 기록됩니다."
                } else {
                    "「전체」로 바꾸면 다른 메모도 볼 수 있어요."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (name != null) {
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onShowAll) { Text("전체 보기") }
            }
        }
    }
}
