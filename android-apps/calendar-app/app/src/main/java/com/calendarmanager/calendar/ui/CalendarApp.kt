package com.calendarmanager.calendar.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.calendarmanager.calendar.core.Reminders
import com.calendarmanager.calendar.core.Series
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 앱의 첫 화면 — 일정/달력 두 탭, 설정은 같은 액티비티 안에서 화면만 바꿔 연다. */
@Composable
fun CalendarApp(viewModel: CalendarViewModel) {
    val showSettings by viewModel.showSettings.collectAsStateWithLifecycle()
    val searchOpen by viewModel.searchOpen.collectAsStateWithLifecycle()
    val tab by viewModel.tab.collectAsStateWithLifecycle()
    val adding by viewModel.adding.collectAsStateWithLifecycle()
    val editingId by viewModel.editingId.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val events by viewModel.events.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val sync by viewModel.sync.collectAsStateWithLifecycle()
    val gcal by viewModel.gcal.collectAsStateWithLifecycle()
    val realtime by viewModel.realtime.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // v1.2.14 — 화면에 보이는 동안 실시간(WebSocket)으로 상대 기기 변경을 바로 당긴다.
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

    LaunchedEffect(notice) {
        val text = notice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(text, duration = SnackbarDuration.Short)
        viewModel.clearNotice()
    }

    BackHandler(enabled = selection.isNotEmpty() && !showSettings) {
        viewModel.clearSelection()
    }

    Box(Modifier.fillMaxSize()) {
    if (searchOpen) {
        // 검색 화면(v1.2.10) — 위 두 탭 어디서든 헤더의 돋보기로 연다. 뒤로 가면 원래 화면 그대로.
        BackHandler { viewModel.closeSearch() }
        SearchScreen(viewModel = viewModel, onBack = viewModel::closeSearch)
    } else if (showSettings) {
        BackHandler { viewModel.closeSettings() }
        SettingsScreen(
            viewModel = viewModel,
            sync = sync,
            gcal = gcal,
            realtime = realtime,
            onBack = viewModel::closeSettings,
            onOpenBrowser = { url ->
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (e: Exception) {
                    viewModel.gcalMessage("브라우저를 열지 못했어요. 기본 브라우저를 확인해 주세요.")
                }
            },
        )
    } else {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            // safeDrawing 은 상태바·내비게이션 바·컷아웃에 **키보드(IME) 높이까지** 포함한다.
            // (본문에 imePadding() 을 또 주면 키보드 높이가 두 번 더해진다)
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                ) {
                    AppTab.entries.forEach { item ->
                        NavigationBarItem(
                            selected = tab == item,
                            onClick = { viewModel.setTab(item) },
                            icon = {
                                Icon(
                                    imageVector = if (item == AppTab.EVENTS) {
                                        Icons.AutoMirrored.Filled.List
                                    } else {
                                        Icons.Default.DateRange
                                    },
                                    contentDescription = item.label,
                                )
                            },
                            label = { Text(item.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
            },
            floatingActionButton = {
                if (selection.isEmpty()) {
                    FloatingActionButton(
                        onClick = {
                            val date = when (tab) {
                                AppTab.EVENTS -> com.calendarmanager.calendar.core.Dates.todayKey()
                                AppTab.CALENDAR -> viewModel.selectedDay.value
                                    ?: com.calendarmanager.calendar.core.Dates.todayKey()
                            }
                            viewModel.startAdd(date)
                        },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "일정 추가")
                    }
                }
            },
        ) { inner ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(inner),
            ) {
                when (tab) {
                    AppTab.EVENTS -> ScheduleScreen(
                        viewModel = viewModel,
                        onOpenSettings = viewModel::openSettings,
                    )

                    AppTab.CALENDAR -> MonthScreen(
                        viewModel = viewModel,
                        onOpenSettings = viewModel::openSettings,
                    )
                }
            }
        }
    }

        // 설정 화면에서도 안내가 보이도록 화면 위에 겹쳐 둔다.
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (showSettings) 24.dp else 92.dp),
        )
    }

    // 새 일정 시트
    adding?.let { request ->
        EditEventSheet(
            event = null,
            presetDate = request.dateKey,
            presetKind = request.kind,
            categories = categories,
            seriesCount = 1,
            onDismiss = viewModel::cancelAdd,
            onSave = { fields, repeat ->
                viewModel.add(fields, repeat)
            },
            onDelete = null,
            initialReminder = Reminders.NONE,
        )
    }

    // 수정 시트(회차를 눌러도 시리즈 머리를 연다)
    editingId?.let { id ->
        val target = viewModel.editTarget(id) ?: viewModel.eventById(id)
        if (target == null) {
            LaunchedEffect(id) { viewModel.cancelEdit() }
        } else {
            val seriesCount = remember(target.id, events) {
                val key = target.seriesKey
                if (key.isEmpty()) 1 else Series.members(events, key).size.coerceAtLeast(1)
            }
            EditEventSheet(
                event = target,
                presetDate = target.date,
                presetKind = target.kind,
                categories = categories,
                seriesCount = seriesCount,
                onDismiss = viewModel::cancelEdit,
                onSave = { fields, repeat ->
                    viewModel.update(target.id, fields, repeat)
                },
                onDelete = {
                    val deleted = viewModel.delete(target.id)
                    if (deleted != null) {
                        scope.launch {
                            val result = snackbarHostState.showSnackbar(
                                message = if (deleted.count > 1) "반복 일정 ${deleted.count}회를 지웠어요" else "일정을 지웠어요",
                                actionLabel = "되돌리기",
                                duration = SnackbarDuration.Long,
                            )
                            if (result == SnackbarResult.ActionPerformed) viewModel.restore(deleted)
                        }
                    }
                },
                initialReminder = remember(target.id) { viewModel.reminderFor(target.id) },
            )
        }
    }
}
