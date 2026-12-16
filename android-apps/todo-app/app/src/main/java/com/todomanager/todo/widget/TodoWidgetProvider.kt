package com.todomanager.todo.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import com.todomanager.todo.MainActivity
import com.todomanager.todo.R
import com.todomanager.todo.TodoApplication
import com.todomanager.todo.core.BackgroundSyncPolicy
import com.todomanager.todo.core.Categories
import com.todomanager.todo.core.SyncOutcome
import com.todomanager.todo.core.TodoCategory
import com.todomanager.todo.core.TodoFilter
import com.todomanager.todo.core.TodoQuickAction
import com.todomanager.todo.core.Todos
import com.todomanager.todo.core.WidgetLayout
import com.todomanager.todo.core.WidgetRefresh
import com.todomanager.todo.core.WidgetRows
import com.todomanager.todo.core.WidgetTabs
import com.todomanager.todo.data.TodoPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 홈 화면 위젯 — 남은 할 일을 📌 고정 먼저, 그다음 최근 것부터 **위젯 안에서 스크롤**해 보여 준다.
 *
 * - 목록은 `ListView` + [TodoWidgetService] 다. 그래서 `4×2` 처럼 작은 위젯에서도 남은 할 일이 많으면
 *   **손가락으로 위아래로 밀어** 전부 볼 수 있다(v1.0.6). 줄 수는 위젯 높이에 맞춰 늘어난다.
 * - 헤더 아래 **`전체 | 💼 업무 | 🏠 개인 | …` 탭**이 있다. 탭은 사용자가 만든 분류까지 그대로 늘어나고,
 *   탭을 누르면 **앱을 열지 않고** `PendingIntent` 브로드캐스트로 그 위젯의 탭 상태를 저장한 뒤
 *   즉시 그 분류의 목록으로 다시 그린다. 탭 상태는 [WidgetTabs] 로 **위젯마다 따로** 기억한다.
 *   위젯을 지우면 그 기억도 지운다([onDeleted]).
 * - 크기가 바뀌면([onAppWidgetOptionsChanged]) [WidgetLayout] 이 정한 대로 탭을 한 줄/두 줄로 접고,
 *   `4×2` 에서는 빈 안내를 한 줄로 짧게 쓴다.
 * - 앱에서 할 일을 고치거나 동기화를 받으면 [updateAll] 로 목록 데이터와 머리를 함께 다시 그린다.
 * - 오른쪽 위 새로고침 버튼은 앱을 열지 않고, **로그인해 있으면 서버와 먼저 맞춘 뒤** 위젯을 다시 그린다
 *   (오프라인·오류면 기기에 있는 할 일로 그린다 — 위젯이 비지 않는다). 누른 뒤에는 결과를 짧게 토스트로 알린다.
 * - **왼쪽 동그라미를 누르면 앱을 열지 않고 바로 완료**하고, 줄(본문)을 누르면 앱이 열린다.
 *   (목록 줄의 클릭은 `ListView` 의 PendingIntent 템플릿 + 줄의 fill-in intent 로 전달된다.)
 * - **배경 투명도·테마·글자색·글자 크기**는 설정(`위젯 스타일`)에서 고른 값을 [TodoPrefs.widgetStyle] 로 읽어
 *   [WidgetRender] 가 ARGB·sp 로 계산한다.
 */
class TodoWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (id in appWidgetIds) updateWidget(context, appWidgetManager, id)
    }

    /**
     * 홈 화면에서 위젯 크기를 바꿨을 때 — 새 높이에 맞춰 탭 줄(한 줄/두 줄)과 빈 안내를 다시 정한다.
     * 목록 자체는 `ListView` 라 크기에 맞춰 알아서 늘어나고 스크롤된다.
     */
    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        updateWidget(context, appWidgetManager, appWidgetId)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REFRESH -> {
                handleRefresh(context)
                return
            }

            ACTION_COMPLETE -> {
                handleComplete(context, intent.getStringExtra(EXTRA_TODO_ID))
                return
            }

            ACTION_ITEM_CLICK -> {
                // 목록 한 줄을 눌렀다 — 동그라미면 완료, 본문이면 앱 열기.
                val todoId = intent.getStringExtra(EXTRA_TODO_ID) ?: return
                if (intent.getBooleanExtra(EXTRA_OPEN_APP, false)) {
                    openAppNow(context)
                } else {
                    handleComplete(context, todoId)
                }
                return
            }

            ACTION_SET_TAB -> {
                handleSetTab(context, intent)
                return
            }

            // 테마가 「시스템(자동)」일 때 휴대폰이 다크 모드로 바뀌면 바로 다시 그린다.
            Intent.ACTION_CONFIGURATION_CHANGED -> {
                updateAll(context)
                return
            }
        }
        super.onReceive(context, intent)
    }

    /** 홈 화면에서 위젯을 지우면 그 위젯의 탭 기억도 지운다. */
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val prefs = TodoPrefs(context)
        prefs.widgetTabs = prefs.widgetTabs.without(appWidgetIds)
    }

    /**
     * 위젯 탭을 눌렀을 때 — 그 위젯의 탭만 바꿔 저장하고 바로 다시 그린다.
     * (다른 위젯의 탭은 건드리지 않는다. 목록 데이터도 다시 읽게 한다.)
     */
    private fun handleSetTab(context: Context, intent: Intent) {
        val appWidgetId = intent.getIntExtra(EXTRA_APP_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        val filter = TodoFilter.of(intent.getStringExtra(EXTRA_FILTER))
        val prefs = TodoPrefs(context)
        prefs.widgetTabs = prefs.widgetTabs.withTab(appWidgetId, filter)
        val manager = AppWidgetManager.getInstance(context) ?: return
        updateWidget(context, manager, appWidgetId)
    }

    /**
     * 위젯 `↻` — 로그인해 있으면 서버 동기화를 먼저 하고, 끝나면(또는 시간이 다 되면) 위젯을 다시 그린다.
     *
     * 리시버는 메인 스레드에서 돌기 때문에 동기화는 IO 코루틴으로 넘기고 `goAsync()` 로
     * 방송이 끝나기 전까지(최대 10초) 붙잡는다. 동기화가 늦어지거나 실패해도
     * 기기에 저장된 할 일로 위젯을 그리므로 화면은 그대로다.
     */
    private fun handleRefresh(context: Context) {
        val pending = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val repository = (appContext as? TodoApplication)?.repository
                val result = WidgetRefresh.refresh(
                    loggedIn = repository?.isLoggedIn() == true,
                    sync = {
                        repository?.syncNowBlocking(BackgroundSyncPolicy.REFRESH_SYNC_TIMEOUT_MS)
                            ?: SyncOutcome.SKIPPED
                    },
                    render = { updateAll(appContext) },
                )
                // 사용자가 직접 누른 경우에만 결과를 짧게 알린다(30분 자동 동기화는 조용히).
                showRefreshToast(appContext, result.syncOutcome)
            } catch (t: Throwable) {
                Log.w(TAG, "위젯 새로고침 중 문제가 생겨 기기 저장분으로 표시합니다", t)
                updateAll(appContext)
                showRefreshToast(appContext, SyncOutcome.FAILED)
            } finally {
                pending.finish()
            }
        }
    }

    /**
     * `↻` 결과 안내 — 토스트는 메인 스레드에서만 만들 수 있어 Handler 로 넘긴다.
     * 문구: 동기화 완료 / 오프라인 상태예요 / 먼저 로그인해 주세요 / 동기화에 실패했어요.
     */
    private fun showRefreshToast(context: Context, outcome: SyncOutcome?) {
        val message = context.getString(
            when (WidgetRefresh.notice(outcome)) {
                WidgetRefresh.Notice.LOGGED_OUT -> R.string.widget_refresh_logged_out
                WidgetRefresh.Notice.SYNCED -> R.string.widget_refresh_done
                WidgetRefresh.Notice.OFFLINE -> R.string.widget_refresh_offline
                WidgetRefresh.Notice.FAILED -> R.string.widget_refresh_failed
            },
        )
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 위젯 동그라미 탭 — 앱 화면을 열지 않고 완료로 바꾼다.
     *
     * 리시버는 메인 스레드에서 돌기 때문에 저장·네트워크는 작업 스레드로 넘기고
     * `goAsync()` 로 방송이 끝나기 전까지 붙잡는다.
     */
    private fun handleComplete(context: Context, todoId: String?) {
        if (todoId == null) return
        val pending = goAsync()
        val appContext = context.applicationContext
        Thread({
            try {
                val repository = (appContext as? TodoApplication)?.repository
                if (repository != null) {
                    repository.completeFromWidget(todoId)
                } else {
                    completeLocalOnly(appContext, todoId)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "위젯에서 완료 처리하지 못했어요", t)
            } finally {
                pending.finish()
            }
        }, "todo-widget-complete").start()
    }

    /** 앱 저장소를 만들 수 없는 드문 경우를 위한 최소 처리(기기 저장 + 위젯 갱신만). */
    private fun completeLocalOnly(context: Context, todoId: String) {
        val prefs = TodoPrefs(context)
        val doc = prefs.loadDoc()
        val result = TodoQuickAction.complete(doc, todoId, Todos.nowIso()) ?: return
        if (!result.changed) return
        prefs.saveDoc(result.doc)
        updateAll(context)
    }

    /** 목록 줄의 "본문" 을 눌렀을 때 앱을 연다(위젯 클릭은 배경에서 시작되므로 NEW_TASK). */
    private fun openAppNow(context: Context) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        try {
            context.startActivity(intent)
        } catch (t: Throwable) {
            Log.w(TAG, "위젯에서 앱을 열지 못했어요", t)
        }
    }

    companion object {

        const val ACTION_REFRESH = "com.todomanager.todo.action.WIDGET_REFRESH"
        const val ACTION_COMPLETE = "com.todomanager.todo.action.WIDGET_COMPLETE"
        const val ACTION_SET_TAB = "com.todomanager.todo.action.WIDGET_SET_TAB"
        /** 목록 한 줄 클릭 — 템플릿 + fill-in intent 로 [EXTRA_TODO_ID]·[EXTRA_OPEN_APP] 를 받는다. */
        const val ACTION_ITEM_CLICK = "com.todomanager.todo.action.WIDGET_ITEM_CLICK"
        const val EXTRA_TODO_ID = "com.todomanager.todo.extra.TODO_ID"
        const val EXTRA_APP_WIDGET_ID = "com.todomanager.todo.extra.APP_WIDGET_ID"
        const val EXTRA_FILTER = "com.todomanager.todo.extra.FILTER"
        /** true 면 완료가 아니라 앱 열기(줄 본문 클릭). */
        const val EXTRA_OPEN_APP = "com.todomanager.todo.extra.OPEN_APP"

        /** 탭 한 줄에 놓는 개수 — 넘으면 두 번째 줄로 접는다. */
        private const val TABS_PER_ROW = WidgetLayout.TABS_PER_ROW

        /** 레이아웃에 둔 탭 칸(2줄 × 4칸). */
        private val TAB_SLOTS = intArrayOf(
            R.id.widget_tab_1, R.id.widget_tab_2, R.id.widget_tab_3, R.id.widget_tab_4,
            R.id.widget_tab_5, R.id.widget_tab_6, R.id.widget_tab_7, R.id.widget_tab_8,
        )
        private val TAB_BGS = intArrayOf(
            R.id.widget_tab_1_bg, R.id.widget_tab_2_bg, R.id.widget_tab_3_bg, R.id.widget_tab_4_bg,
            R.id.widget_tab_5_bg, R.id.widget_tab_6_bg, R.id.widget_tab_7_bg, R.id.widget_tab_8_bg,
        )
        private val TAB_TEXTS = intArrayOf(
            R.id.widget_tab_1_text, R.id.widget_tab_2_text, R.id.widget_tab_3_text, R.id.widget_tab_4_text,
            R.id.widget_tab_5_text, R.id.widget_tab_6_text, R.id.widget_tab_7_text, R.id.widget_tab_8_text,
        )

        private const val TAG = "TodoWidget"

        /** 떠 있는 모든 위젯을 다시 그린다(위젯이 없으면 아무 일도 하지 않는다). */
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(context.applicationContext, TodoWidgetProvider::class.java),
            )
            if (ids == null || ids.isEmpty()) return
            for (id in ids) updateWidget(context, manager, id)
        }

        /**
         * 위젯 하나를 다시 그린다 — 머리·탭([buildViews])과 **목록 데이터**(`ListView`)를 함께 새로 고친다.
         * 목록 데이터는 [AppWidgetManager.notifyAppWidgetViewDataChanged] 로 [TodoWidgetService] 가 다시 읽는다.
         */
        private fun updateWidget(context: Context, manager: AppWidgetManager, appWidgetId: Int) {
            manager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_list)
            manager.updateAppWidget(appWidgetId, buildViews(context, appWidgetId))
        }

        /** 위젯 하나를 그린다 — [appWidgetId] 의 탭 상태와 지금 크기를 읽어 그 분류만 보여 준다. */
        fun buildViews(context: Context, appWidgetId: Int): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_todo)
            val prefs = TodoPrefs(context)
            val doc = prefs.loadDoc()
            val allTodos = Todos.fromDocument(doc)
            val categories = Categories.ensureKnown(Categories.fromDocument(doc), allTodos)
            val filter = prefs.widgetTabs.filterFor(appWidgetId, categories)
            // 줄은 ListView 가 그리므로, 여기서는 머리에 쓸 개수만 센다(maxRows 0).
            val snapshot = WidgetRows.snapshot(doc, 0, filter)
            val look = WidgetRender.look(context, prefs)
            val plan = WidgetLayout.plan(heightDp(context, appWidgetId))
            val colors = look.colors
            val sizes = look.sizes

            // 배경 면·테두리 — 설정된 색으로 칠하고, 투명도는 이미지 알파로 준다.
            views.setInt(R.id.widget_backdrop, "setColorFilter", withAlpha(colors.background))
            views.setInt(R.id.widget_backdrop, "setImageAlpha", alphaOf(colors.background))
            views.setInt(R.id.widget_border, "setColorFilter", withAlpha(colors.stroke))
            views.setInt(R.id.widget_border, "setImageAlpha", alphaOf(colors.stroke))
            views.setTextColor(R.id.widget_title, colors.title)
            views.setTextColor(R.id.widget_count, colors.sub)
            views.setTextColor(R.id.widget_empty, colors.sub)
            // ↻ 아이콘도 글자색 설정을 따른다.
            views.setInt(R.id.widget_refresh, "setColorFilter", colors.icon)

            // 글자 크기 — 제목·남은 개수·빈 안내·탭에 같은 설정을 준다(목록 줄은 factory 가 같은 값으로 칠한다).
            views.setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_SP, sizes.title)
            views.setTextViewTextSize(R.id.widget_count, TypedValue.COMPLEX_UNIT_SP, sizes.count)
            views.setTextViewTextSize(R.id.widget_empty, TypedValue.COMPLEX_UNIT_SP, sizes.empty)

            // 탭 — `전체` + 분류 목록(동적). 고른 탭만 분류 색 알약으로 강조한다.
            buildTabs(context, views, appWidgetId, filter, categories, colors, sizes.tab, plan.tabSlots)

            views.setTextViewText(
                R.id.widget_count,
                if (snapshot.isEmpty) "" else "남은 ${snapshot.remaining}개",
            )

            val emptyText = emptyText(categories, filter, plan.compact)
            views.setTextViewText(R.id.widget_empty, emptyText)
            views.setContentDescription(R.id.widget_empty, emptyText)

            // 목록 — RemoteViewsService 가 만든 줄을 ListView 가 그리고, 넘치면 위젯 안에서 스크롤한다.
            views.setRemoteAdapter(R.id.widget_list, adapter(context, appWidgetId))
            views.setEmptyView(R.id.widget_list, R.id.widget_empty)

            views.setOnClickPendingIntent(R.id.widget_title, openApp(context))
            views.setOnClickPendingIntent(R.id.widget_count, openApp(context))
            views.setOnClickPendingIntent(R.id.widget_empty, openApp(context))
            views.setOnClickPendingIntent(R.id.widget_refresh, refresh(context))
            return views
        }

        /**
         * 탭 줄 — `전체` + 사용자가 만든 분류를 **정해진 칸**에 채운다.
         *
         * RemoteViews 는 `HorizontalScrollView`·동적 뷰 추가를 안전하게 쓸 수 없어,
         * 레이아웃에 둔 8칸(`widget_tab_1`~`widget_tab_8`)의 글자·색·클릭만 바꿔 그린다.
         * [tabSlots] 는 지금 위젯 높이가 허락하는 칸 수(낮은 `4×2` 는 4칸, 그 위는 8칸).
         * 칸을 넘으면 마지막 칸을 `⋯` 로 두어 앱에서 나머지 분류를 고르게 한다(분류는 최대 [Categories.MAX] 개).
         */
        private fun buildTabs(
            context: Context,
            views: RemoteViews,
            appWidgetId: Int,
            filter: TodoFilter,
            categories: List<TodoCategory>,
            colors: com.todomanager.todo.core.WidgetStyle.Colors,
            tabSp: Float,
            tabSlots: Int,
        ) {
            val tabs = WidgetTabs.tabs(categories)
            val slots = tabSlots.coerceIn(TABS_PER_ROW, TAB_SLOTS.size)
            val overflow = tabs.size > slots
            val visible = if (overflow) tabs.take(slots - 1) else tabs

            for (i in TAB_SLOTS.indices) {
                when {
                    i < visible.size -> {
                        val tab = visible[i]
                        val selected = tab == filter
                        val category = (tab as? TodoFilter.Category)?.let { Categories.find(categories, it.id) }
                        val accent = category?.color?.argb(colors.dark) ?: colors.accent
                        views.setViewVisibility(TAB_SLOTS[i], View.VISIBLE)
                        views.setTextViewText(
                            TAB_TEXTS[i],
                            category?.label()?.take(8) ?: "전체",
                        )
                        views.setTextViewTextSize(TAB_TEXTS[i], TypedValue.COMPLEX_UNIT_SP, tabSp)
                        views.setTextColor(TAB_TEXTS[i], if (selected) accent else colors.sub)
                        views.setInt(TAB_BGS[i], "setColorFilter", accent)
                        // 고른 탭만 알약 배경을 15% 정도로 칠하고, 나머지는 완전히 투명하게 둔다.
                        views.setInt(TAB_BGS[i], "setImageAlpha", if (selected) 0x26 else 0)
                        views.setOnClickPendingIntent(TAB_SLOTS[i], setTab(context, appWidgetId, i, tab))
                    }

                    overflow && i == visible.size -> {
                        // 나머지 분류는 앱에서 — 마지막 칸을 `⋯` 안내로 쓴다.
                        views.setViewVisibility(TAB_SLOTS[i], View.VISIBLE)
                        views.setTextViewText(TAB_TEXTS[i], "⋯")
                        views.setTextViewTextSize(TAB_TEXTS[i], TypedValue.COMPLEX_UNIT_SP, tabSp)
                        views.setTextColor(TAB_TEXTS[i], colors.sub)
                        views.setInt(TAB_BGS[i], "setImageAlpha", 0)
                        views.setOnClickPendingIntent(TAB_SLOTS[i], openApp(context))
                    }

                    else -> views.setViewVisibility(TAB_SLOTS[i], View.GONE)
                }
            }

            val twoRows = slots > TABS_PER_ROW && (visible.size > TABS_PER_ROW || overflow)
            views.setViewVisibility(R.id.widget_tabs_row2, if (twoRows) View.VISIBLE else View.GONE)
        }

        /** 그 탭에 보여 줄 것이 없을 때의 안내 — `4×2` 처럼 낮으면 한 줄로 짧게. */
        private fun emptyText(categories: List<TodoCategory>, filter: TodoFilter, compact: Boolean): String {
            if (compact) return "\uD83C\uDF89 남은 할 일이 없어요"
            val category = (filter as? TodoFilter.Category)?.let { Categories.find(categories, it.id) }
            return if (category == null) "남은 할 일이 없어요 🎉\n앱에서 적으면 여기서 바로 체크할 수 있어요"
            else "‘${category.name}’ 할 일이 없어요"
        }

        /** 지금 위젯이 차지한 높이(dp) — 크기를 아직 못 읽었으면 0(→ [WidgetLayout] 기본값). */
        private fun heightDp(context: Context, appWidgetId: Int): Int {
            if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return 0
            val manager = AppWidgetManager.getInstance(context) ?: return 0
            val options = manager.getAppWidgetOptions(appWidgetId) ?: return 0
            return options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        }

        /** 이 위젯의 목록을 만들 [TodoWidgetService] 를 가리키는 어댑터 인텐트(위젯마다 다르다). */
        private fun adapter(context: Context, appWidgetId: Int): Intent =
            Intent(context, TodoWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                // 위젯마다 다른 Intent 로 인식되게 data 를 붙인다(같은 위젯이면 같은 어댑터).
                data = android.net.Uri.parse("todo-widget://list/$appWidgetId")
            }

        /**
         * 목록 줄 클릭 템플릿 — 줄마다 fill-in intent 가 [EXTRA_TODO_ID]·[EXTRA_OPEN_APP] 를 채운다.
         * Android 12+ 에서 fill-in 이 병합되려면 템플릿이 **mutable** 이어야 한다(FLAG_MUTABLE).
         */
        fun itemTemplate(context: Context): PendingIntent {
            val intent = Intent(context, TodoWidgetProvider::class.java).apply {
                action = ACTION_ITEM_CLICK
                setPackage(context.packageName)
            }
            return PendingIntent.getBroadcast(
                context,
                102,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
        }

        private fun openApp(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(context, 100, intent, flags())
        }

        private fun refresh(context: Context): PendingIntent {
            val intent = Intent(context, TodoWidgetProvider::class.java).apply {
                action = ACTION_REFRESH
                setPackage(context.packageName)
            }
            return PendingIntent.getBroadcast(context, 101, intent, flags())
        }

        /** 탭마다 다른 requestCode — 위젯·탭 조합이 다르면 서로 덮어쓰지 않는다. */
        private fun setTab(
            context: Context,
            appWidgetId: Int,
            index: Int,
            filter: TodoFilter,
        ): PendingIntent {
            val intent = Intent(context, TodoWidgetProvider::class.java).apply {
                action = ACTION_SET_TAB
                setPackage(context.packageName)
                putExtra(EXTRA_APP_WIDGET_ID, appWidgetId)
                putExtra(EXTRA_FILTER, filter.wire)
            }
            val requestCode = 3000 + ((appWidgetId * 32 + index) and 0x0FFFFF)
            return PendingIntent.getBroadcast(context, requestCode, intent, flags())
        }

        private fun flags(): Int = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        private fun withAlpha(color: Int): Int =
            com.todomanager.todo.core.WidgetStyle.withAlpha(color, 255)

        private fun alphaOf(color: Int): Int =
            com.todomanager.todo.core.WidgetStyle.alphaOf(color)
    }
}
