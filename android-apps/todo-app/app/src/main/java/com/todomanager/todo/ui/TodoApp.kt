package com.todomanager.todo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.todomanager.todo.R
import com.todomanager.todo.core.Categories
import com.todomanager.todo.core.DueFormat
import com.todomanager.todo.core.PeriodPick
import com.todomanager.todo.core.TodoPeriod
import com.todomanager.todo.core.DueTone
import com.todomanager.todo.core.Todo
import com.todomanager.todo.core.TodoCategory
import com.todomanager.todo.core.TodoCounts
import com.todomanager.todo.core.TodoDue
import com.todomanager.todo.core.TodoFilter
import com.todomanager.todo.core.TodoRepeat
import com.todomanager.todo.core.TodoSections
import com.todomanager.todo.core.SyncPolling
import com.todomanager.todo.core.TodoSearch
import com.todomanager.todo.core.TodoSort
import com.todomanager.todo.core.Todos
import com.todomanager.todo.data.SyncState
import com.todomanager.todo.data.SyncStatus
import com.todomanager.todo.ui.theme.tnum
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 앱의 첫 화면. 설정은 같은 액티비티 안에서 화면만 바꿔 연다. */
@Composable
fun TodoApp(viewModel: TodoViewModel) {
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showTrash by rememberSaveable { mutableStateOf(false) }
    val sync by viewModel.sync.collectAsStateWithLifecycle()
    val realtime by viewModel.realtime.collectAsStateWithLifecycle()
    val widgetStyle by viewModel.widgetStyle.collectAsStateWithLifecycle()
    val trash by viewModel.trash.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    // 화면이 보이는 동안 클라우드를 확인한다.
    //  v1.0.18: 실시간(WebSocket)을 함께 열고, 붙어 있으면 폴링은 30초 백업으로만 돌린다
    //  (연결 전·끊김·서버가 publication 을 안 켠 경우에는 예전처럼 15초).
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.setForeground(true)
            try {
                while (true) {
                    viewModel.autoSync()
                    delay(SyncPolling.intervalMs(viewModel.isRealtimeLive()))
                }
            } finally {
                viewModel.setForeground(false)
            }
        }
    }

    when {
        showTrash -> {
            BackHandler { showTrash = false }
            TrashScreen(
                entries = trash,
                categories = categories,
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
                onWidgetStyleChange = viewModel::setWidgetStyle,
                onBack = { showSettings = false },
                onOpenTrash = { showTrash = true },
                onSignIn = viewModel::signIn,
                onSignUp = viewModel::signUp,
                onSignOut = viewModel::signOut,
                onSyncNow = viewModel::syncNow,
                onRefreshWidget = viewModel::refreshWidget,
                onExportBackup = viewModel::backupJson,
                onImportBackup = viewModel::importBackup,
            )
        }

        else -> TodoScreen(
            viewModel = viewModel,
            sync = sync,
            onOpenSettings = { showSettings = true },
            onOpenTrash = { showTrash = true },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TodoScreen(
    viewModel: TodoViewModel,
    sync: SyncState,
    onOpenSettings: () -> Unit,
    onOpenTrash: () -> Unit,
) {
    val todos by viewModel.todos.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val trash by viewModel.trash.collectAsStateWithLifecycle()
    val rawFilter by viewModel.filter.collectAsStateWithLifecycle()
    val addKindState by viewModel.addKind.collectAsStateWithLifecycle()
    val addPinned by viewModel.addPinned.collectAsStateWithLifecycle()
    val sort by viewModel.sort.collectAsStateWithLifecycle()

    var input by rememberSaveable { mutableStateOf("") }
    // 새 할 일의 기간 — 화면을 돌려도 남도록 짧은 문자열로 기억한다(빈 문자열 = 없음).
    var quickDueWire by rememberSaveable { mutableStateOf("") }
    var quickDueOpen by rememberSaveable { mutableStateOf(false) }
    /* v1.0.14: 종료일의 시간·반복·알림 고르기 — 날짜와 따로 연다 */
    var quickDueExtraOpen by rememberSaveable { mutableStateOf(false) }
    val quickDue = remember(quickDueWire) { TodoDue.ofWire(quickDueWire) }
    /* v1.0.14: 새 할 일의 시작일 — 빈 문자열이면 시작일 없음(기본) */
    var quickStartWire by rememberSaveable { mutableStateOf("") }
    var quickStartOpen by rememberSaveable { mutableStateOf(false) }
    val quickStart = remember(quickStartWire) { TodoPeriod.parseStart(quickStartWire) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var showDone by rememberSaveable { mutableStateOf(false) }
    var showCategories by rememberSaveable { mutableStateOf(false) }
    // 검색 — 열면 바로 입력칸에 커서가 가고, 글자를 칠 때마다 목록이 즉시 좁혀진다.
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var includeDone by rememberSaveable { mutableStateOf(true) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    // 검색 중 뒤로 가기는 검색을 닫는다(앱을 끄지 않는다). 글자가 있으면 먼저 지운다.
    BackHandler(enabled = searchOpen) {
        if (query.isNotEmpty()) {
            query = ""
        } else {
            searchOpen = false
            keyboard?.hide()
        }
    }

    // 지운 분류를 가리키던 탭은 `전체` 로 돌아간다.
    val filter: TodoFilter = when (val f = rawFilter) {
        TodoFilter.All -> f
        is TodoFilter.Category -> if (categories.any { it.id == f.id }) f else TodoFilter.All
    }
    val addKind = categories.firstOrNull { it.id == addKindState }?.id
        ?: categories.firstOrNull()?.id
        ?: Categories.WORK

    val counts = remember(todos) { Todos.counts(todos) }
    val sections = remember(todos, filter, categories, sort) {
        TodoSections.of(todos, filter, categories, sort)
    }
    val visible = remember(todos, filter, sort) { Todos.filter(todos, filter, sort) }
    // 배지·기한 계산의 기준 시각 — 1분마다 새로 잡아 `오늘`·`기한 지남`이 밤을 넘겨도 맞는다.
    var nowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(60_000)
        }
    }
    /* 체크박스로 시작일·종료일을 켜면 '오늘'이 된다 — 그 오늘도 nowMillis 와 함께 움직인다 */
    val today = remember(nowMillis) {
        Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalDate()
    }
    val doneList = remember(visible) { visible.filter { it.done } }
    val remainingCount = remember(sections) { sections.sumOf { it.todos.size } }
    val categoryById = remember(categories) { categories.associateBy { it.id } }
    fun categoryOf(todo: Todo): TodoCategory = categoryById[todo.kind] ?: Categories.resolve(categories, todo.kind)

    // 검색은 **모든 분류**를 대상으로 하고, 완료한 일도 기본으로 함께 찾는다.
    val searching = searchOpen && query.isNotBlank()
    val searchHits = remember(todos, categories, query, includeDone) {
        if (query.isBlank()) emptyList() else TodoSearch.results(todos, categories, query, includeDone)
    }

    fun submit() {
        if (viewModel.add(input, quickDue, quickStart) != null) {
            input = ""
            quickDueWire = ""
            quickStartWire = ""
            keyboard?.hide()
        } else {
            scope.launch { snackbarHostState.showSnackbar("할 일 내용을 적어 주세요") }
        }
    }

    fun toggleDone(todo: Todo) {
        val updated = viewModel.toggleDone(todo.id) ?: return
        scope.launch {
            val result = snackbarHostState.showSnackbar(
                message = if (updated.done) "완료했어요" else "완료를 풀었어요",
                actionLabel = "되돌리기",
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) viewModel.toggleDone(todo.id)
        }
    }

    fun deleteTodo(todo: Todo) {
        // v1.0.11 — 바로 지우지 않고 보관함으로 옮긴다. 되돌리기를 누르면 보관함에서 꺼낸다.
        viewModel.delete(todo.id) ?: return
        scope.launch {
            val result = snackbarHostState.showSnackbar(
                message = "‘${categoryOf(todo).name}’ 할 일을 보관함으로 옮겼어요",
                actionLabel = "되돌리기",
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) viewModel.restoreFromTrash(todo.id)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        // safeDrawing 은 상태바·내비게이션 바·컷아웃에 **키보드(IME) 높이까지** 포함한다.
        // 그래서 본문에 imePadding() 을 또 주면 키보드 높이가 두 번 더해져 입력칸이 위로 밀린다.
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner),
        ) {
            Header(
                counts = counts,
                sync = sync,
                trashCount = trash.size,
                searchActive = searchOpen,
                onOpenTrash = onOpenTrash,
                onToggleSearch = {
                    if (searchOpen) {
                        searchOpen = false
                        query = ""
                        keyboard?.hide()
                    } else {
                        searchOpen = true
                    }
                },
                onOpenSettings = onOpenSettings,
            )
            if (searchOpen) {
                SearchField(
                    query = query,
                    onQueryChange = { query = it.take(TodoSearch.MAX_QUERY) },
                    onClose = {
                        searchOpen = false
                        query = ""
                        keyboard?.hide()
                    },
                )
            }
            // 검색 중에는 탭·빠른 입력을 잠시 감춰 결과에 자리를 더 준다(검색은 모든 분류를 본다).
            if (!searching) {
                CategoryTabs(
                    filter = filter,
                    categories = categories,
                    counts = counts,
                    sort = sort,
                    onSelect = viewModel::setFilter,
                    onToggleSort = {
                        viewModel.setSort(if (sort == TodoSort.DUE) TodoSort.RECENT else TodoSort.DUE)
                    },
                    onManage = { showCategories = true },
                )
                QuickAdd(
                    text = input,
                    onTextChange = { input = it.take(Todos.MAX_TEXT) },
                    categories = categories,
                    kind = addKind,
                    onKindChange = viewModel::setAddKind,
                    pinned = addPinned,
                    onPinnedChange = viewModel::setAddPinned,
                    due = quickDue,
                    startDate = quickStart,
                    today = today,
                    /* 체크 = 오늘로 정하기, 해제 = 그 날짜 지우기 (규칙은 core.PeriodPick) */
                    onToggleStart = { on ->
                        quickStartWire = PeriodPick.startOnToggle(on, quickStart, today)?.toString() ?: ""
                    },
                    onPickStart = {
                        if (quickStart == null) quickStartWire = today.toString()
                        quickStartOpen = true
                    },
                    onToggleDue = { on ->
                        val next = PeriodPick.dueOnToggle(on, quickDue, today)
                        quickDueWire = next?.wire() ?: ""
                    },
                    onPickDue = {
                        quickDueWire = PeriodPick.dueOnPick(quickDue, quickDue?.date ?: today).wire()
                        quickDueOpen = true
                    },
                    onEditDueExtra = { quickDueExtraOpen = true },
                    onSubmit = ::submit,
                )
            }

            if (searching) {
                SearchResults(
                    query = query,
                    hits = searchHits,
                    includeDone = includeDone,
                    nowMillis = nowMillis,
                    onIncludeDoneChange = { includeDone = it },
                    onToggle = { toggleDone(it) },
                    onEdit = { editingId = it.id },
                    onTogglePin = { viewModel.togglePin(it.id) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            } else if (visible.isEmpty()) {
                EmptyState(
                    filter = filter,
                    categories = categories,
                    onShowAll = { viewModel.setFilter(TodoFilter.All) },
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
                    if (filter == TodoFilter.All) {
                        // `전체` — 분류별 섹션으로 뚜렷하게 나눈다(📌 고정은 섹션 안에서 먼저).
                        sections.forEach { section ->
                            item(key = "section_${section.category.id}") {
                                CategorySectionHeader(
                                    category = section.category,
                                    remaining = section.remaining,
                                    done = section.done,
                                )
                            }
                            items(section.todos, key = { it.id }) { todo ->
                                TodoRow(
                                    todo = todo,
                                    category = section.category,
                                    showDivider = section.todos.lastOrNull()?.id != todo.id,
                                    onToggle = { toggleDone(todo) },
                                    onEdit = { editingId = todo.id },
                                    onTogglePin = { viewModel.togglePin(todo.id) },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                    } else {
                        // 분류 탭 — 그 분류만. 📌 고정과 나머지를 나눠 보여 준다.
                        val section = sections.firstOrNull()
                        val pinned = section?.todos?.filter { it.pinned }.orEmpty()
                        val others = section?.todos?.filterNot { it.pinned }.orEmpty()
                        if (pinned.isNotEmpty()) {
                            item(key = "label_pinned") { SectionLabel("📌 고정 ${pinned.size}") }
                            items(pinned, key = { it.id }) { todo ->
                                TodoRow(
                                    todo = todo,
                                    category = categoryOf(todo),
                                    showDivider = !(others.isEmpty() && pinned.lastOrNull()?.id == todo.id),
                                    onToggle = { toggleDone(todo) },
                                    onEdit = { editingId = todo.id },
                                    onTogglePin = { viewModel.togglePin(todo.id) },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                        if (others.isNotEmpty()) {
                            item(key = "label_rest") {
                                SectionLabel(
                                    if (pinned.isNotEmpty()) "남은 일 ${others.size}" else "남은 일 ${others.size}",
                                )
                            }
                            items(others, key = { it.id }) { todo ->
                                TodoRow(
                                    todo = todo,
                                    category = categoryOf(todo),
                                    showDivider = others.lastOrNull()?.id != todo.id,
                                    onToggle = { toggleDone(todo) },
                                    onEdit = { editingId = todo.id },
                                    onTogglePin = { viewModel.togglePin(todo.id) },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                    }
                    if (doneList.isNotEmpty()) {
                        item(key = "done_header") {
                            DoneHeader(
                                count = doneList.size,
                                expanded = showDone,
                                onToggle = { showDone = !showDone },
                            )
                        }
                        if (showDone) {
                            items(doneList, key = { it.id }) { todo ->
                                TodoRow(
                                    todo = todo,
                                    category = categoryOf(todo),
                                    showDivider = doneList.lastOrNull()?.id != todo.id,
                                    onToggle = { toggleDone(todo) },
                                    onEdit = { editingId = todo.id },
                                    onTogglePin = { viewModel.togglePin(todo.id) },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                    }
                    if (remainingCount == 0) {
                        item(key = "all_done") {
                            Text(
                                text = "남은 할 일이 없어요 🎉",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 6.dp),
                            )
                        }
                    }
                }
            }
        }

        val editing = editingId?.let { id -> todos.firstOrNull { it.id == id } }
        if (editing != null) {
            EditTodoSheet(
                todo = editing,
                categories = categories,
                nowMillis = nowMillis,
                onDismiss = { editingId = null },
                onSave = { text, kind, pinned, due, startDate ->
                    if (viewModel.update(editing.id, text, kind, pinned, due, startDate)) editingId = null
                },
                onDelete = {
                    editingId = null
                    deleteTodo(editing)
                },
            )
        }

        if (showCategories) {
            CategorySheet(
                categories = categories,
                // 분류 관리의 `n개` 는 완료 포함 전체 — 삭제 확인 문구와 같은 수를 보여 준다.
                countOf = { id -> todos.count { it.kind == id } },
                onAdd = { name, emoji, color ->
                    val created = viewModel.addCategory(name, emoji, color)
                    if (created != null) {
                        scope.launch {
                            snackbarHostState.showSnackbar("‘${created.name}’ 분류를 만들었어요", duration = SnackbarDuration.Short)
                        }
                        true
                    } else {
                        false
                    }
                },
                onUpdate = { id, name, emoji, color -> viewModel.updateCategory(id, name, emoji, color) },
                onDelete = { id, moveToId ->
                    val outcome = viewModel.deleteCategory(id, moveToId)
                    if (outcome != null) {
                        if ((filter as? TodoFilter.Category)?.id == id) viewModel.setFilter(TodoFilter.All)
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                "‘${outcome.removed?.name}’ 분류를 지웠어요 · 할 일 ${outcome.moved}개를 옮겼어요",
                                duration = SnackbarDuration.Long,
                            )
                        }
                        true
                    } else {
                        false
                    }
                },
                onDismiss = { showCategories = false },
            )
        }

        // 빠른 입력의 기간 — 날짜는 시작일·종료일이 **같은 달력**에서 고르고,
        // 종료일의 시간·반복·알림만 따로 연다.
        if (quickDueOpen) {
            TodoDateDialog(
                title = "종료일",
                initial = quickDue?.date ?: today,
                today = today,
                onDismiss = { quickDueOpen = false },
                onConfirm = { picked ->
                    quickDueWire = PeriodPick.dueOnPick(quickDue, picked).wire()
                    quickDueOpen = false
                },
            )
        }

        if (quickStartOpen) {
            TodoDateDialog(
                title = "시작일",
                initial = quickStart ?: today,
                today = today,
                onDismiss = { quickStartOpen = false },
                onConfirm = { picked ->
                    quickStartWire = picked.toString()
                    quickStartOpen = false
                },
            )
        }

        if (quickDueExtraOpen) {
            val current = quickDue
            if (current != null) {
                DueExtraDialog(
                    date = current.date,
                    initial = current,
                    nowMillis = nowMillis,
                    onDismiss = { quickDueExtraOpen = false },
                    onConfirm = { picked ->
                        quickDueWire = picked.wire()
                        quickDueExtraOpen = false
                    },
                )
            }
        }
    }
}

@Composable
private fun Header(
    counts: TodoCounts,
    sync: SyncState,
    trashCount: Int,
    searchActive: Boolean,
    onOpenTrash: () -> Unit,
    onToggleSearch: () -> Unit,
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
                text = "할 일",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = when {
                    counts.all == 0 && counts.done == 0 -> "오늘 할 일을 한 줄씩"
                    else -> "남은 ${counts.all} · 완료 ${counts.done}"
                },
                style = MaterialTheme.typography.bodySmall.tnum(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SyncDot(sync)
        // 🗑 보관함 진입 — 지운 할 일은 여기 모여 있고, 아이콘 옆 숫자는 그 개수.
        IconButton(
            onClick = onOpenTrash,
            modifier = Modifier.semantics {
                contentDescription = if (trashCount == 0) "보관함" else "보관함, 지운 할 일 ${trashCount}개"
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
        IconButton(onClick = onToggleSearch) {
            Icon(
                imageVector = if (searchActive) Icons.Default.Close else Icons.Default.Search,
                contentDescription = if (searchActive) "검색 닫기" else "검색",
                tint = if (searchActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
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
 * 검색 입력줄 한 줄의 고정 높이.
 *
 * 검색어가 없을 때도 오른쪽 지우기(`✕`) 자리를 **이 크기 그대로** 비워 두어,
 * 검색어를 치기 전후로 검색창 세로 높이가 달라지지 않는다(v1.0.9).
 */
private val SearchLineHeight = 32.dp

/**
 * 검색 입력줄 — 돋보기 + 한 줄 입력 + 지우기(✕). 열면 바로 커서가 가고 키보드가 올라온다.
 * 오른쪽 `닫기` 는 검색을 끄고 원래 목록으로 돌아간다.
 * 입력줄 높이는 `SearchLineHeight` 로 고정되어, 검색어 유무와 상관없이 같은 크기다.
 */
@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        delay(150)
        keyboard?.show()
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 10.dp, top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        ) {
            Row(
                modifier = Modifier
                    .padding(start = 12.dp, end = 2.dp, top = 1.dp, bottom = 1.dp)
                    // 최소 높이만 고정한다 — 글자 크기를 키운 기기에서는 글자가 잘리지 않고 함께 커진다.
                    .heightIn(min = SearchLineHeight),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester)
                        .semantics { contentDescription = "할 일 검색" },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text(
                                    text = "제목 · 메모 · 분류로 찾기",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            inner()
                        }
                    },
                )
                // 지우기(✕) 자리 — 검색어가 없어도 같은 크기로 비워 둔다.
                // 이 자리가 늘 있으므로 검색 전후 검색창 높이가 같다.
                Box(
                    modifier = Modifier.size(SearchLineHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    if (query.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(SearchLineHeight)
                                .clip(CircleShape)
                                .clickable(onClickLabel = "검색어 지우기") { onQueryChange("") },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "검색어 지우기",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
            }
        }
        TextButton(
            onClick = onClose,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text("닫기", style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * 검색 결과 — 요약 줄(`‘검색어’ n건` + `완료 포함` 칩)과 결과 목록.
 * 결과 줄은 평소 목록과 같은 [TodoRow] 라서 체크(완료 토글)·누르면 수정·고정이 그 자리에서 된다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchResults(
    query: String,
    hits: List<TodoSearch.Hit>,
    includeDone: Boolean,
    nowMillis: Long = System.currentTimeMillis(),
    onIncludeDoneChange: (Boolean) -> Unit,
    onToggle: (Todo) -> Unit,
    onEdit: (Todo) -> Unit,
    onTogglePin: (Todo) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 22.dp, end = 14.dp, top = 12.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (hits.isEmpty()) "‘$query’ 결과 없음" else "‘$query’ ${hits.size}건",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            FilterChip(
                selected = includeDone,
                onClick = { onIncludeDoneChange(!includeDone) },
                label = {
                    Text("완료 포함", style = MaterialTheme.typography.labelMedium)
                },
                shape = RoundedCornerShape(999.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    selectedLabelColor = MaterialTheme.colorScheme.primary,
                    containerColor = Color.Transparent,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
        if (hits.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 56.dp, start = 32.dp, end = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("🔍", fontSize = 28.sp)
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "‘$query’와 맞는 할 일이 없어요",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (includeDone) {
                        "제목·메모·분류 이름에서 찾아요. 다른 말로 찾아보세요."
                    } else {
                        "완료한 일은 지금 빼 놓았어요."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!includeDone) {
                    TextButton(onClick = { onIncludeDoneChange(true) }) { Text("완료한 일도 찾기") }
                }
            }
        } else {
            val lastId = hits.lastOrNull()?.todo?.id
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(top = 2.dp, bottom = 28.dp),
            ) {
                items(hits, key = { it.todo.id }) { hit ->
                    TodoRow(
                        todo = hit.todo,
                        category = hit.category,
                        showDivider = hit.todo.id != lastId,
                        nowMillis = nowMillis,
                        hint = when (hit.field) {
                            TodoSearch.Field.TEXT -> null
                            TodoSearch.Field.MEMO -> "메모에서 찾음"
                            TodoSearch.Field.CATEGORY -> "분류에서 찾음"
                        },
                        onToggle = { onToggle(hit.todo) },
                        onEdit = { onEdit(hit.todo) },
                        onTogglePin = { onTogglePin(hit.todo) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}

/**
 * 상단 탭 — `전체 | 💼 업무 | 🏠 개인 | …` 과 사용자가 더한 분류가 **동적으로** 붙는다.
 * 탭이 화면보다 많으면 옆으로 밀어 본다. 맨 끝 `＋` 로 분류 관리 시트를 연다.
 */
@Composable
private fun CategoryTabs(
    filter: TodoFilter,
    categories: List<TodoCategory>,
    counts: TodoCounts,
    sort: TodoSort,
    onSelect: (TodoFilter) -> Unit,
    onToggleSort: () -> Unit,
    onManage: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
    LazyRow(
        modifier = Modifier.weight(1f),
        contentPadding = PaddingValues(start = 22.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "tab_all") {
            CategoryTabPill(
                label = "전체",
                count = counts.all,
                selected = filter == TodoFilter.All,
                accent = MaterialTheme.colorScheme.primary,
                onClick = { onSelect(TodoFilter.All) },
            )
        }
        items(categories, key = { "tab_${it.id}" }) { category ->
            CategoryTabPill(
                label = category.label(),
                count = counts.byKind[category.id] ?: 0,
                selected = (filter as? TodoFilter.Category)?.id == category.id,
                accent = category.accent(),
                onClick = { onSelect(TodoFilter.Category(category.id)) },
            )
        }
        item(key = "tab_manage") {
            ManageTabPill(onClick = onManage)
        }
    }
        SortPill(sort = sort, onToggle = onToggleSort)
    }
}

/**
 * 목록 순서 칩 — `최근순` ↔ `마감순`. 탭 줄 오른쪽에 붙어 늘 보인다.
 * 누를 때마다 바뀌고, 고른 값은 기기에 기억된다.
 */
@Composable
private fun SortPill(sort: TodoSort, onToggle: () -> Unit) {
    val due = sort == TodoSort.DUE
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(999.dp),
        color = if (due) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent,
        border = BorderStroke(
            width = 1.dp,
            color = if (due) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .padding(start = 8.dp, end = 14.dp)
            .semantics {
                contentDescription = if (due) "목록 순서: 마감순, 눌러서 최근순으로" else "목록 순서: 최근순, 눌러서 마감순으로"
            },
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (due) "🕒" else "🕘",
                style = MaterialTheme.typography.labelMedium,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (due) "마감순" else "최근순",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (due) FontWeight.Bold else FontWeight.Medium,
                color = if (due) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CategoryTabPill(
    label: String,
    count: Int,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) accent.copy(alpha = 0.14f) else Color.Transparent,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) accent.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 12.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall.tnum(),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) accent else MaterialTheme.colorScheme.outline,
            )
        }
    }
}

@Composable
private fun ManageTabPill(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "＋",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "분류",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun QuickAdd(
    text: String,
    onTextChange: (String) -> Unit,
    categories: List<TodoCategory>,
    kind: String,
    onKindChange: (String) -> Unit,
    pinned: Boolean,
    onPinnedChange: (Boolean) -> Unit,
    due: TodoDue?,
    startDate: LocalDate?,
    today: LocalDate,
    onToggleStart: (Boolean) -> Unit,
    onPickStart: () -> Unit,
    onToggleDue: (Boolean) -> Unit,
    onPickDue: () -> Unit,
    onEditDueExtra: () -> Unit,
    onSubmit: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 22.dp, top = 10.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 10.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = onTextChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        "할 일을 입력하세요",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                textStyle = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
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
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(categories, key = { "add_${it.id}" }) { category ->
                        CategoryChip(
                            category = category,
                            selected = kind == category.id,
                            onClick = { onKindChange(category.id) },
                        )
                    }
                    item(key = "add_pin") {
                        PinFilterChip(pinned) { onPinnedChange(!pinned) }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = onSubmit,
                    enabled = text.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Text("추가", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
            /* v1.0.14: 기간은 **체크박스**로 적는다 — `☐ 시작일` · `☐ 종료일` (기본 둘 다 해제).
               체크하면 오늘로 정해지고 날짜가 옆에 붙으며, 체크를 끄면 그 날짜가 지워진다. */
            Spacer(Modifier.height(8.dp))
            /* v1.0.16 — 세 칩이 **같은 높이(34dp)** 이고 세로 가운데를 맞춘다(체크박스도 16dp 로 작아졌다). */
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PeriodCheckChip(
                    label = "시작일",
                    checked = startDate != null,
                    chosen = startDate,
                    today = today,
                    onToggle = onToggleStart,
                    onPick = onPickStart,
                )
                PeriodCheckChip(
                    label = "종료일",
                    checked = due != null,
                    chosen = due?.date,
                    today = today,
                    onToggle = onToggleDue,
                    onPick = onPickDue,
                )
                if (due != null) {
                    ExtrasChip(due = due, onClick = onEditDueExtra)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PinFilterChip(selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text("📌 고정", style = MaterialTheme.typography.labelMedium)
        },
        shape = RoundedCornerShape(999.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
            selectedLabelColor = MaterialTheme.colorScheme.primary,
            containerColor = Color.Transparent,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    )
}

/**
 * 기간 체크 칩(v1.0.14 · v1.0.16 축소) — `☐ 시작일` · `☐ 종료일`.
 *
 * - 체크박스를 누르면 켜고 끈다. 켜면 **오늘**로 정해지고 옆에 `12.17` 이 붙는다.
 * - 칩의 글자를 누르면 [TodoDateDialog](시작일·종료일이 **같은 달력**)가 열린다.
 * - 체크를 끄면 그 날짜가 지워진다(저장할 때도 빠진다).
 * - v1.0.16 — 보이는 체크박스가 **16dp**(누르는 자리 30dp), 칩 높이는 `⏰` 칩과 같은 **34dp** 이고
 *   글자와 체크박스 사이는 5dp 다. 그래서 세 칩이 한 줄에 서도 위아래가 어긋나지 않는다.
 */
@Composable
private fun PeriodCheckChip(
    label: String,
    checked: Boolean,
    chosen: LocalDate?,
    today: LocalDate,
    onToggle: (Boolean) -> Unit,
    onPick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else Color.Transparent,
        border = BorderStroke(
            1.dp,
            if (checked) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
        modifier = Modifier.height(CHIP_HEIGHT),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CompactCheckBox(
                checked = checked,
                onClick = { onToggle(!checked) },
                onClickLabel = label + if (checked) " 끄기" else " 켜기",
            )
            Row(
                modifier = Modifier
                    .clickable(onClickLabel = label + " 날짜 고르기", onClick = onPick)
                    .padding(start = CHECK_GAP, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (checked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (checked && chosen != null) {
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = DueFormat.short(chosen),
                        style = MaterialTheme.typography.labelMedium.tnum(),
                        fontWeight = FontWeight.SemiBold,
                        color = if (chosen == today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

/** `전체` 보기의 분류 섹션 머리 — 색 점 + 분류 이름 + 남은/완료 개수. */
@Composable
private fun CategorySectionHeader(category: TodoCategory, remaining: Int, done: Int) {
    val accent = category.accent()
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 22.dp, end = 22.dp, top = 16.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CategoryDot(category, size = 9.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                text = category.label(),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "남은 $remaining",
                style = MaterialTheme.typography.labelSmall.tnum(),
                fontWeight = FontWeight.SemiBold,
                color = accent,
            )
            Spacer(Modifier.weight(1f))
            if (done > 0) {
                Text(
                    text = "완료 $done",
                    style = MaterialTheme.typography.labelSmall.tnum(),
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 22.dp, end = 22.dp),
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
    }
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

@Composable
private fun DoneHeader(count: Int, expanded: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "완료 $count",
            style = MaterialTheme.typography.labelMedium.tnum(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = if (expanded) "숨기기 ▴" else "보기 ▾",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
        )
    }
    HorizontalDivider(
        modifier = Modifier.padding(start = 22.dp, end = 22.dp),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

@Composable
private fun TodoRow(
    todo: Todo,
    category: TodoCategory,
    showDivider: Boolean,
    nowMillis: Long = System.currentTimeMillis(),
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onTogglePin: () -> Unit,
    hint: String? = null,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onEdit)
                .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = todo.done,
                // v1.0.20 — 터치 영역 48dp(보이는 네모는 그대로) + 완료 순간 가벼운 진동.
                onCheckedChange = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onToggle()
                },
                modifier = Modifier.size(48.dp),
                colors = CheckboxDefaults.colors(
                    checkedColor = MaterialTheme.colorScheme.primary,
                    uncheckedColor = MaterialTheme.colorScheme.outline,
                ),
            )
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 4.dp, end = 4.dp),
            ) {
                Text(
                    text = todo.text,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (todo.pinned && !todo.done) FontWeight.SemiBold else FontWeight.Normal,
                    textDecoration = if (todo.done) TextDecoration.LineThrough else TextDecoration.None,
                    color = if (todo.done) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.padding(top = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CategoryBadge(category)
                    /* v1.0.13: 시작일이 있으면 기간 배지(`12.18~`·`12.18~12.20`)가 먼저 보인다.
                       종료일만 있거나 기간이 없으면 예전처럼 마감 배지(`오늘 14:30`·`D-2`)를 쓴다. */
                    val periodLabel = TodoPeriod.label(todo.startDate, todo.due)
                    val dueTone = todo.due?.let { DueFormat.tone(it, nowMillis) }
                    val urgent = !todo.done && (dueTone == DueTone.OVERDUE || dueTone == DueTone.TODAY)
                    if (periodLabel.isNotEmpty()) {
                        Spacer(Modifier.width(7.dp))
                        PeriodBadge(todo = todo, nowMillis = nowMillis)
                    }
                    /* 기간 배지가 이미 날짜를 말하므로 마감 배지는 기간이 없거나 오늘·기한 지남일 때만 */
                    val showDue = todo.due != null && (periodLabel.isEmpty() || urgent)
                    if (showDue) {
                        Spacer(Modifier.width(7.dp))
                        DueBadge(
                            due = todo.due,
                            nowMillis = nowMillis,
                            done = todo.done,
                            repeats = todo.repeats,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = Todos.shortStamp(todo.createdAt),
                        style = MaterialTheme.typography.labelSmall.tnum(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (hint != null) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "· $hint",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                        )
                    }
                    if (todo.pinned) {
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
            // v1.0.20 — 누르는 자리 48dp(아이콘 16dp 는 그대로).
            IconButton(onClick = onTogglePin, modifier = Modifier.size(48.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_pin),
                    contentDescription = if (todo.pinned) "고정 해제" else "위에 고정",
                    modifier = Modifier.size(16.dp),
                    tint = if (todo.pinned) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                )
            }
        }
        if (showDivider) {
            // 체크박스(48dp) 오른쪽 글자 시작선(10 + 48 + 4 = 62dp)에 구분선을 맞춘다.
            HorizontalDivider(
                modifier = Modifier.padding(start = 62.dp),
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

/**
 * 기간 배지 — `12.18~`(시작일만) · `12.18~12.20`(둘 다). 반복이면 앞에 `매일 ·`·`월·수·금 ·`.
 * 오늘 기간 안이면 강조색, 종료일이 지났으면 빨간색이다.
 */
@Composable
private fun PeriodBadge(todo: Todo, nowMillis: Long) {
    val label = TodoPeriod.label(todo.startDate, todo.due)
    if (label.isEmpty()) return
    val tone = TodoPeriod.tone(todo.startDate, todo.due, nowMillis)
    val color = when {
        todo.done -> MaterialTheme.colorScheme.outline
        tone == DueTone.OVERDUE -> MaterialTheme.colorScheme.error
        tone == DueTone.TODAY -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val filled = !todo.done && (tone == DueTone.OVERDUE || tone == DueTone.TODAY)
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (filled) color.copy(alpha = 0.12f) else Color.Transparent,
    ) {
        Row(
            modifier = Modifier.padding(
                start = if (filled) 7.dp else 0.dp,
                end = if (filled) 7.dp else 0.dp,
                top = 1.dp,
                bottom = 1.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (todo.repeats) {
                Text(
                    text = DueFormat.repeatTag(todo.due),
                    style = MaterialTheme.typography.labelSmall,
                    color = color.copy(alpha = 0.75f),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.tnum(),
                fontWeight = if (filled) FontWeight.SemiBold else FontWeight.Medium,
                color = color,
            )
        }
    }
}

/**
 * 마감 배지 — `기한 지남`(빨강) · `오늘 14:30`(강조색) · `내일` · `D-2` · `12.28`.
 * 반복 할 일은 앞에 `매일 ·`·`격일 ·`·`월·수·금 ·` 를 붙여 한눈에 구분된다(v1.0.15).
 */
@Composable
private fun DueBadge(due: TodoDue, nowMillis: Long, done: Boolean, repeats: Boolean) {
    val label = DueFormat.badge(due, nowMillis)
    if (label.isEmpty()) return
    val tone = DueFormat.tone(due, nowMillis)
    val color = when {
        done -> MaterialTheme.colorScheme.outline
        tone == DueTone.OVERDUE -> MaterialTheme.colorScheme.error
        tone == DueTone.TODAY -> MaterialTheme.colorScheme.primary
        tone == DueTone.TOMORROW || tone == DueTone.SOON -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val filled = !done && (tone == DueTone.OVERDUE || tone == DueTone.TODAY)
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (filled) color.copy(alpha = 0.12f) else Color.Transparent,
    ) {
        Row(
            modifier = Modifier.padding(
                start = if (filled) 7.dp else 0.dp,
                end = if (filled) 7.dp else 0.dp,
                top = 1.dp,
                bottom = 1.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (repeats) {
                Text(
                    text = DueFormat.repeatTag(due),
                    style = MaterialTheme.typography.labelSmall,
                    color = color.copy(alpha = 0.75f),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.tnum(),
                fontWeight = if (filled) FontWeight.SemiBold else FontWeight.Medium,
                color = color,
            )
        }
    }
}

@Composable
private fun EmptyState(
    filter: TodoFilter,
    categories: List<TodoCategory>,
    onShowAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = Categories.labelFor(categories, filter)
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier.padding(top = 64.dp, start = 32.dp, end = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("✅", fontSize = 30.sp)
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (filter == TodoFilter.All) "아직 할 일이 없어요" else "$label 할 일이 없어요",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (filter == TodoFilter.All) {
                    "위에 한 줄 적고 추가를 누르면 목록에 남습니다. 마감·반복을 정하면 배지로 보이고, 마감이 가까우면 알림으로 알려 드려요."
                } else {
                    "「전체」로 바꾸면 다른 분류의 할 일도 볼 수 있어요."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (filter != TodoFilter.All) {
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onShowAll) { Text("전체 보기") }
            }
        }
    }
}
