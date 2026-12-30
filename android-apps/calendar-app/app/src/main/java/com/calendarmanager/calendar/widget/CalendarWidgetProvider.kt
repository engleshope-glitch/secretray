package com.calendarmanager.calendar.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.net.Uri
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import com.calendarmanager.calendar.CalendarApplication
import com.calendarmanager.calendar.MainActivity
import com.calendarmanager.calendar.R
import com.calendarmanager.calendar.core.Categories
import com.calendarmanager.calendar.core.DoneStyle
import com.calendarmanager.calendar.core.EventCategory
import com.calendarmanager.calendar.core.EventFilter
import com.calendarmanager.calendar.core.Events
import com.calendarmanager.calendar.core.TodayMetrics
import com.calendarmanager.calendar.core.WidgetData
import com.calendarmanager.calendar.core.WidgetTabRequests
import com.calendarmanager.calendar.core.WidgetTabs
import com.calendarmanager.calendar.data.CalendarPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * ① 오늘/다가오는 일정 위젯 (v1.1.2).
 *
 * - 오늘 걸친 일정과 앞으로의 일정을 분류 색 점과 함께 최대 5줄 보여 준다.
 * - **글자 크기**: 설정 → 위젯 스타일 → 글자 크기(`작게`/`보통`/`크게`/`아주 크게`)를 제목·개수·줄·시각·`+N`
 *   에 바로 적용한다. 글자를 키우면 [TodayMetrics] 가 위젯 높이에 맞춰 줄 수를 줄여 잘리지 않게 한다.
 * - **↻ 새로고침**: `goAsync()` 로 방송을 붙잡고 작업 스레드에서 Supabase 동기화
 *   (로그인한 경우 구글 캘린더도)를 먼저 한 뒤 위젯을 다시 그린다.
 * - 줄·제목을 누르면 앱이 열린다.
 * - 색은 `values` / `values-night` 의 색을 쓰므로 홈 화면 테마에 따라 밝게/어둡게 나온다.
 */
class CalendarWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (id in appWidgetIds) {
            appWidgetManager.updateAppWidget(id, buildViews(context, id))
        }
    }

    /** 홈 화면에서 위젯을 지우면 그 위젯의 탭 기억도 지운다. */
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val prefs = CalendarPrefs(context)
        prefs.widgetTabs = prefs.widgetTabs.without(appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_SET_TAB) {
            handleSetTab(context, intent)
            return
        }
        if (intent.action == Intent.ACTION_CONFIGURATION_CHANGED) {
            // 테마 `시스템(자동)` 에서 다크 모드가 바뀌면 탭 색까지 다시 그린다.
            updateAll(context)
            return
        }
        if (intent.action == ACTION_REFRESH) {
            // 방송 리시버는 메인 스레드에서 돈다 — goAsync() 로 붙잡고 작업 스레드에 맡긴다.
            val pending = goAsync()
            val appContext = context.applicationContext
            showSyncing(appContext)
            // goAsync() 로 붙잡은 방송 안에서 코루틴으로 동기화를 끝낸 뒤 다시 그린다.
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                var loggedIn = false
                var ok = false
                try {
                    val repo = (appContext as? CalendarApplication)?.repository
                    loggedIn = repo?.isLoggedIn() == true
                    if (loggedIn) {
                        // 문서 동기화를 먼저 끝내 위젯을 바로 갱신하고,
                        // 구글 동기화는 방송이 끝난 뒤에도 이어서 돌게 맡긴다.
                        ok = repo!!.syncNowSuspend(includeGcal = false)
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "위젯 새로고침 동기화에 실패했어요", t)
                } finally {
                    val status = (appContext as? CalendarApplication)?.repository?.currentSyncStatus()
                        ?: com.calendarmanager.calendar.data.SyncStatus.LOCAL
                    WidgetSyncSupport.toast(appContext, WidgetSyncSupport.resultMessage(loggedIn, ok, status))
                    updateAll(appContext)
                    MonthWidgetProvider.updateAll(appContext)
                    (appContext as? CalendarApplication)?.repository?.syncGcalInBackground()
                    pending.finish()
                }
            }
            return
        }
        super.onReceive(context, intent)
    }

    /**
     * 위젯 탭을 눌렀을 때 — 그 위젯의 탭만 바꿔 저장하고 바로 다시 그린다.
     * (다른 위젯의 탭은 건드리지 않는다.)
     */
    private fun handleSetTab(context: Context, intent: Intent) {
        val appWidgetId = intent.getIntExtra(EXTRA_APP_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        val filter = EventFilter.of(intent.getStringExtra(EXTRA_FILTER))
        val prefs = CalendarPrefs(context)
        // 같은 방송 안에서 곧바로 다시 읽어 그리므로 비동기 apply() 대신 commit() 으로 확정한다.
        prefs.saveWidgetTabs(prefs.widgetTabs.withTab(appWidgetId, filter))
        // 이 위젯은 RemoteViewsService(컬렉션 뷰)가 없는 정적 RemoteViews 라
        // notifyAppWidgetViewDataChanged 로 깨울 데이터 공급자가 없다 — 탭 하이라이트·목록을
        // 통째로 다시 만들어 붙이는 것이 곧바른 갱신이다(어댑터형 위젯의 onDataSetChanged() 와 같은 효과).
        AppWidgetManager.getInstance(context)?.updateAppWidget(appWidgetId, buildViews(context, appWidgetId))
    }

    companion object {

        const val ACTION_REFRESH = "com.calendarmanager.calendar.action.TODAY_WIDGET_REFRESH"
        const val ACTION_SET_TAB = "com.calendarmanager.calendar.action.TODAY_WIDGET_SET_TAB"
        const val EXTRA_APP_WIDGET_ID = "com.calendarmanager.calendar.extra.APP_WIDGET_ID"
        const val EXTRA_FILTER = "com.calendarmanager.calendar.extra.FILTER"
        const val MAX_ROWS = TodayMetrics.MAX_ROWS
        private const val TAG = "CalendarWidget"

        /** 탭 클릭 요청 번호의 시작 — `(appWidgetId, 탭 순번)` 마다 다르다([WidgetTabRequests]). */
        private const val TAB_REQUEST_BASE = 3000

        /** 위젯 옵션에서 높이를 못 읽을 때 가정하는 값(dp) — calendar_widget_info 의 minHeight(4×3). */
        private const val DEFAULT_MIN_HEIGHT_DP = 170

        private val ROWS = intArrayOf(
            R.id.widget_row_1, R.id.widget_row_2, R.id.widget_row_3,
            R.id.widget_row_4, R.id.widget_row_5,
        )
        private val DOTS = intArrayOf(
            R.id.widget_row_1_dot, R.id.widget_row_2_dot, R.id.widget_row_3_dot,
            R.id.widget_row_4_dot, R.id.widget_row_5_dot,
        )
        private val TEXTS = intArrayOf(
            R.id.widget_row_1_text, R.id.widget_row_2_text, R.id.widget_row_3_text,
            R.id.widget_row_4_text, R.id.widget_row_5_text,
        )
        private val WHENS = intArrayOf(
            R.id.widget_row_1_when, R.id.widget_row_2_when, R.id.widget_row_3_when,
            R.id.widget_row_4_when, R.id.widget_row_5_when,
        )

        /** 레이아웃에 둔 분류 탭 칸(2줄 × 4칸). */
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

        /** 탭 한 줄에 놓는 개수 — 넘으면 두 번째 줄로 접는다. */
        private const val TABS_PER_ROW = 4

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(context.applicationContext, CalendarWidgetProvider::class.java),
            )
            if (ids == null || ids.isEmpty()) return
            for (id in ids) manager.updateAppWidget(id, buildViews(context, id))
        }

        /** 동기화 중 표시(위젯이 있으면). */
        private fun showSyncing(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context.applicationContext, CalendarWidgetProvider::class.java))
            if (ids == null || ids.isEmpty()) return
            for (id in ids) {
                val views = buildViews(context, id)
                views.setTextViewText(R.id.widget_count, "동기화 중…")
                manager.updateAppWidget(id, views)
            }
        }

        fun buildViews(context: Context, appWidgetId: Int = -1): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_calendar)
            val prefs = CalendarPrefs(context)
            val titleSize = WidgetStyling.titleSize(context)
            val fontScale = WidgetStyling.fontScale(context)
            // 글자 크기·위젯 높이에 맞춰 보여 줄 줄 수를 정한다(넘치는 일정은 `+N개 더 보기`).
            val doc = prefs.loadDoc()
            val events = Events.display(Events.fromDocument(doc))
            val categories = Categories.ensureKnown(Categories.fromDocument(doc), events)
            // 분류가 4개를 넘으면 탭이 두 줄이 되므로 그만큼 줄 수를 덜 잡는다.
            val tabRowsDp = if (WidgetTabs.tabs(categories).size > TABS_PER_ROW) {
                TodayMetrics.TAB_DP_TWO_ROWS
            } else {
                TodayMetrics.TAB_DP
            }
            val maxRows = if (appWidgetId >= 0) {
                TodayMetrics.rowsForHeight(
                    WidgetStyling.minHeight(context, appWidgetId, DEFAULT_MIN_HEIGHT_DP),
                    titleSize,
                    fontScale,
                    tabDp = tabRowsDp,
                )
            } else {
                MAX_ROWS
            }
            val filter = prefs.widgetTabs.filterFor(appWidgetId, categories)
            // 달력 표시 설정(v1.1.7) — 기념일 일정을 이 위젯의 탭에서도 보여 줄지.
            val display = prefs.displayOptions
            val snapshot = WidgetData.today(
                events,
                maxRows = maxRows,
                filter = filter,
                anniversary = display.anniversary,
            )

            // 위젯 스타일(배경 투명도·테마·글자색)을 설정 화면 값으로 칠한다.
            val style = prefs.widgetStyle
            val palette = WidgetStyling.palette(context)
            val type = WidgetStyling.textScale(context)
            views.setInt(R.id.widget_root, "setBackgroundResource", WidgetStyling.backgroundRes(style, palette))
            views.setTextColor(R.id.widget_title, palette.title)
            views.setTextColor(R.id.widget_count, palette.sub)
            views.setTextColor(R.id.widget_empty, palette.sub)
            views.setTextColor(R.id.widget_more, palette.accent)
            views.setInt(R.id.widget_refresh, "setColorFilter", palette.sub)

            // 글자 크기 — 설정에서 고른 ‘일정 제목’ 단계를 모든 글자에 바로 반영한다.
            WidgetStyling.applyTextSize(views, R.id.widget_title, type.todayTitle)
            WidgetStyling.applyTextSize(views, R.id.widget_count, type.todayCount)
            WidgetStyling.applyTextSize(views, R.id.widget_empty, type.todayEmpty)
            WidgetStyling.applyTextSize(views, R.id.widget_more, type.todayMore)
            WidgetStyling.applyTextSize(views, TEXTS, type.todayRowTitle)
            WidgetStyling.applyTextSize(views, WHENS, type.todayRowWhen)
            WidgetStyling.applyTextSize(views, DOTS, type.todayDot)

            // 분류 탭 — `전체` + 사용자가 만든 분류. 고른 탭만 분류 색 알약으로 강조한다.
            buildTabs(context, views, appWidgetId, filter, categories, palette, type.tab)

            views.setTextViewText(R.id.widget_count, snapshot.summary)

            for (i in 0 until MAX_ROWS) {
                if (i < snapshot.rows.size) {
                    val row = snapshot.rows[i]
                    views.setViewVisibility(ROWS[i], View.VISIBLE)
                    views.setTextViewText(TEXTS[i], row.title.replace('\n', ' '))
                    // 완료한 일정은 취소선 + 흐린 글자·분류 점(v1.1.8).
                    views.setTextColor(TEXTS[i], DoneStyle.fade(palette.text, row.done))
                    views.setInt(TEXTS[i], "setPaintFlags", textFlags(row.done))
                    views.setTextViewText(
                        WHENS[i],
                        buildString {
                            append(row.whenLabel)
                            if (row.timeLabel.isNotEmpty()) append(" · ").append(row.timeLabel)
                        },
                    )
                    views.setTextColor(WHENS[i], DoneStyle.fade(palette.sub, row.done))
                    views.setTextColor(
                        DOTS[i],
                        DoneStyle.fade(
                            WidgetStyling.categoryColor(palette, Categories.find(categories, row.kind.wire)),
                            row.done,
                        ),
                    )
                    views.setOnClickPendingIntent(ROWS[i], openApp(context))
                    views.setOnClickPendingIntent(TEXTS[i], openApp(context))
                    views.setOnClickPendingIntent(WHENS[i], openApp(context))
                } else {
                    views.setViewVisibility(ROWS[i], View.GONE)
                }
            }

            val empty = snapshot.isEmpty
            views.setViewVisibility(R.id.widget_rows, if (empty) View.GONE else View.VISIBLE)
            views.setViewVisibility(R.id.widget_empty, if (empty) View.VISIBLE else View.GONE)
            if (empty) {
                val category = if (filter.isAll) null else Categories.find(categories, filter.id)
                views.setTextViewText(
                    R.id.widget_empty,
                    if (category == null) "오늘·앞으로 일정이 없어요" else "‘${category.name}’ 일정이 없어요",
                )
            }

            val overflow = snapshot.overflow
            views.setTextViewText(
                R.id.widget_more,
                if (overflow > 0) "+${overflow}개 더 보기" else "",
            )
            views.setViewVisibility(R.id.widget_more, if (overflow > 0) View.VISIBLE else View.GONE)
            views.setOnClickPendingIntent(R.id.widget_more, openApp(context))

            views.setOnClickPendingIntent(R.id.widget_title, openApp(context, calendar = true))
            views.setOnClickPendingIntent(R.id.widget_count, openApp(context))
            views.setOnClickPendingIntent(R.id.widget_empty, openApp(context, calendar = true))
            views.setOnClickPendingIntent(R.id.widget_refresh, refresh(context))
            return views
        }

        /**
         * 탭 줄 — `전체` + 분류를 **정해진 8칸**에 채운다.
         *
         * RemoteViews 는 `HorizontalScrollView`·동적 뷰 추가를 쓸 수 없어, 레이아웃에 둔 8칸의
         * 글자·색·클릭만 바꿔 그린다. 4개를 넘으면 두 번째 줄로 접고, 8개보다 많으면 마지막 칸을
         * `⋯` 로 두어 앱에서 나머지 분류를 고르게 한다(분류는 최대 [Categories.MAX_CUSTOM] 개).
         */
        private fun buildTabs(
            context: Context,
            views: RemoteViews,
            appWidgetId: Int,
            filter: EventFilter,
            categories: List<EventCategory>,
            palette: com.calendarmanager.calendar.core.WidgetPalette,
            tabSp: Float,
        ) {
            val tabs = WidgetTabs.tabs(categories)
            val (visible, overflow) = WidgetTabs.fit(tabs, TAB_SLOTS.size)

            for (i in TAB_SLOTS.indices) {
                when {
                    i < visible.size -> {
                        val tab = visible[i]
                        val category = if (tab.isAll) null else Categories.find(categories, tab.id)
                        val accent = if (category == null) palette.accent else WidgetStyling.categoryColor(palette, category)
                        val selected = tab == filter
                        views.setViewVisibility(TAB_SLOTS[i], View.VISIBLE)
                        views.setTextViewText(TAB_TEXTS[i], if (category == null) "전체" else category.label().take(8))
                        WidgetStyling.applyTextSize(views, TAB_TEXTS[i], tabSp)
                        views.setTextColor(TAB_TEXTS[i], if (selected) accent else palette.sub)
                        views.setInt(TAB_BGS[i], "setColorFilter", accent)
                        // 고른 탭만 알약 배경을 15% 정도로 칠하고, 나머지는 완전히 투명하게 둔다.
                        views.setInt(TAB_BGS[i], "setImageAlpha", if (selected) 0x26 else 0)
                        // 요청 번호·data URI 는 슬롯 번호가 아니라 **분류의 순번·id** 로 만든다.
                        views.setOnClickPendingIntent(
                            TAB_SLOTS[i],
                            setTab(context, appWidgetId, tabs.indexOf(tab), tab),
                        )
                    }

                    overflow && i == visible.size -> {
                        // 나머지 분류는 앱에서 — 마지막 칸을 `⋯` 안내로 쓴다.
                        views.setViewVisibility(TAB_SLOTS[i], View.VISIBLE)
                        views.setTextViewText(TAB_TEXTS[i], "⋯")
                        WidgetStyling.applyTextSize(views, TAB_TEXTS[i], tabSp)
                        views.setTextColor(TAB_TEXTS[i], palette.sub)
                        views.setInt(TAB_BGS[i], "setImageAlpha", 0)
                        views.setOnClickPendingIntent(TAB_SLOTS[i], openApp(context))
                    }

                    else -> views.setViewVisibility(TAB_SLOTS[i], View.GONE)
                }
            }

            val twoRows = visible.size > TABS_PER_ROW || overflow
            views.setViewVisibility(R.id.widget_tabs_row2, if (twoRows) View.VISIBLE else View.GONE)
        }

        /**
         * 탭 클릭 브로드캐스트 — `(위젯, 분류)` 마다 **고유한 requestCode + 고유 data URI**.
         *
         * `PendingIntent` 동일성은 extras 를 보지 않으므로, data URI 가 없으면 같은 위젯의 탭들이
         * 한 PendingIntent 로 합쳐져 마지막 탭 값이 모든 클릭에 쓰일 수 있다([WidgetTabRequests]).
         */
        private fun setTab(
            context: Context,
            appWidgetId: Int,
            tabIndex: Int,
            filter: EventFilter,
        ): PendingIntent {
            val intent = Intent(context, CalendarWidgetProvider::class.java).apply {
                action = ACTION_SET_TAB
                data = Uri.parse(WidgetTabRequests.dataUri(appWidgetId, filter))
                setPackage(context.packageName)
                putExtra(EXTRA_APP_WIDGET_ID, appWidgetId)
                putExtra(EXTRA_FILTER, filter.wire)
            }
            val requestCode = WidgetTabRequests.requestCode(appWidgetId, tabIndex, TAB_REQUEST_BASE)
            return PendingIntent.getBroadcast(context, requestCode, intent, flags())
        }

        /** 완료 일정 제목의 취소선 — RemoteViews 는 `setPaintFlags` 로 TextView 의 Paint 플래그를 바꾼다. */
        private fun textFlags(done: Boolean): Int =
            Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or
                (if (done) Paint.STRIKE_THRU_TEXT_FLAG else 0)

        private fun openApp(context: Context, calendar: Boolean = false): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (calendar) putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_CALENDAR)
            }
            return PendingIntent.getActivity(context, if (calendar) 110 else 100, intent, flags())
        }

        private fun refresh(context: Context): PendingIntent {
            val intent = Intent(context, CalendarWidgetProvider::class.java).apply {
                action = ACTION_REFRESH
                setPackage(context.packageName)
            }
            return PendingIntent.getBroadcast(context, 101, intent, flags())
        }

        private fun flags(): Int = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    }
}
