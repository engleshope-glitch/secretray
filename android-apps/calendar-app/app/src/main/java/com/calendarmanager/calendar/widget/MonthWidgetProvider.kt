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
import com.calendarmanager.calendar.core.Dates
import com.calendarmanager.calendar.core.DoneStyle
import com.calendarmanager.calendar.core.EventCategory
import com.calendarmanager.calendar.core.EventFilter
import com.calendarmanager.calendar.core.Events
import com.calendarmanager.calendar.core.MonthChipSlots
import com.calendarmanager.calendar.core.MonthHeader
import com.calendarmanager.calendar.core.MonthMetrics
import com.calendarmanager.calendar.core.TodayStyle
import com.calendarmanager.calendar.core.WidgetAddButton
import com.calendarmanager.calendar.core.WidgetData
import com.calendarmanager.calendar.core.WidgetMonthNav
import com.calendarmanager.calendar.core.WidgetTabRequests
import com.calendarmanager.calendar.core.WidgetTabs
import com.calendarmanager.calendar.data.CalendarPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * ② 월간 달력 위젯 (v1.1.2, 표시 규칙 통일 v1.2.0).
 *
 * 구글·삼성 캘린더의 월간 위젯처럼 **6주 격자가 위젯을 꽉 채우고**, 날짜 숫자 바로 아래에
 * 그날 걸친 일정이 앱 본체 달력과 **같은 규칙**으로 들어간다 — 여러 날 일정과 시간 없는 하루 일정은
 * 줄을 잇는 **둥근 색 막대(Pill)**, 시간이 정해진 하루 일정만 **`|` + 말줄임 제목 칩**([com.calendarmanager.calendar.core.BarStyle]).
 * 칸 높이에 맞춰 2~3개를 보여 주고 넘치는 일정은 `+N` 으로 센다.
 *
 * - **글자 크기**: 설정 → 위젯 스타일 → 글자 크기(`작게`/`보통`/`크게`/`아주 크게`)를 월 이름·요일·날짜·
 *   칩·`+N` 에 바로 적용한다(`setTextViewTextSize`). 글자를 키우면 [MonthMetrics] 가 칸 높이에 맞춰
 *   칩 줄 수를 줄여 잘리지 않게 한다.
 * - ‹ › 로 이전/다음 달을 넘긴다(위젯마다 보던 달을 기억).
 * - **↻ 새로고침**: `goAsync()` + 작업 스레드로 Supabase(·구글) 동기화를 먼저 한 뒤 다시 그린다.
 * - 날짜 칸·제목 칩을 누르면 앱 달력 탭의 그 날짜가, 월 이름을 누르면 달력 탭이 열린다.
 */
class MonthWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (id in appWidgetIds) {
            appWidgetManager.updateAppWidget(id, buildViews(context, id))
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val prefs = CalendarPrefs(context)
        prefs.widgetTabs = prefs.widgetTabs.without(appWidgetIds)
        for (id in appWidgetIds) prefs.removeWidget(id)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REFRESH -> {
                val pending = goAsync()
                val appContext = context.applicationContext
                showSyncing(appContext)
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    var loggedIn = false
                    var ok = false
                    try {
                        val repo = (appContext as? CalendarApplication)?.repository
                        loggedIn = repo?.isLoggedIn() == true
                        if (loggedIn) {
                            ok = repo!!.syncNowSuspend(includeGcal = false)
                        }
                    } catch (t: Throwable) {
                        Log.w(TAG, "월간 달력 새로고침 동기화에 실패했어요", t)
                    } finally {
                        val status = (appContext as? CalendarApplication)?.repository?.currentSyncStatus()
                            ?: com.calendarmanager.calendar.data.SyncStatus.LOCAL
                        WidgetSyncSupport.toast(appContext, WidgetSyncSupport.resultMessage(loggedIn, ok, status))
                        CalendarWidgetProvider.updateAll(appContext)
                        updateAll(appContext)
                        (appContext as? CalendarApplication)?.repository?.syncGcalInBackground()
                        pending.finish()
                    }
                }
                return
            }

            ACTION_SET_TAB -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
                if (id < 0 || id == AppWidgetManager.INVALID_APPWIDGET_ID) return
                val prefs = CalendarPrefs(context)
                // 같은 방송 안에서 곧바로 다시 읽어 그리므로 비동기 apply() 대신 commit() 으로 확정한다.
                prefs.saveWidgetTabs(
                    prefs.widgetTabs.withTab(id, EventFilter.of(intent.getStringExtra(EXTRA_FILTER))),
                )
                redraw(context, id)
                return
            }

            ACTION_PREV, ACTION_NEXT -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
                if (id < 0) return
                val prefs = CalendarPrefs(context)
                val next = WidgetMonthNav.shift(
                    prefs.widgetMonth(id),
                    if (intent.action == ACTION_PREV) -1 else 1,
                )
                prefs.setWidgetMonth(id, next)
                redraw(context, id)
                return
            }

            // v1.1.9 `오늘` — 다른 달을 보다가 이번 달로 돌아온다(그 위젯만).
            ACTION_TODAY -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
                if (id < 0 || id == AppWidgetManager.INVALID_APPWIDGET_ID) return
                val prefs = CalendarPrefs(context)
                // 바로 이어서 다시 그리므로 동기 저장(commit)으로 확정한다.
                prefs.setWidgetMonth(id, WidgetMonthNav.backToToday())
                redraw(context, id)
                return
            }
        }
        super.onReceive(context, intent)
    }

    /**
     * 위젯 한 장을 바로 다시 그린다 — 탭을 눌렀을 때/달을 넘겼을 때.
     *
     * 이 위젯은 `RemoteViewsService`(컬렉션 뷰)를 쓰지 않는 **정적 RemoteViews** 라서
     * `notifyAppWidgetViewDataChanged` 로 깨울 데이터 공급자가 없다. 그래서 선택 값을 `commit()` 으로
     * 확정한 직후 상단 탭 하이라이트와 42칸 달력 내용을 **통째로 다시 만들어** 붙이는 것이
     * 곧바른 갱신이다(어댑터형 위젯의 `onDataSetChanged()` 와 같은 효과).
     */
    private fun redraw(context: Context, appWidgetId: Int) {
        AppWidgetManager.getInstance(context)?.updateAppWidget(appWidgetId, buildViews(context, appWidgetId))
    }

    companion object {

        const val ACTION_REFRESH = "com.calendarmanager.calendar.action.MONTH_WIDGET_REFRESH"
        const val ACTION_SET_TAB = "com.calendarmanager.calendar.action.MONTH_WIDGET_SET_TAB"
        const val EXTRA_FILTER = "com.calendarmanager.calendar.extra.FILTER"
        const val ACTION_PREV = "com.calendarmanager.calendar.action.MONTH_WIDGET_PREV"
        const val ACTION_NEXT = "com.calendarmanager.calendar.action.MONTH_WIDGET_NEXT"

        /** `오늘` 버튼 — 이번 달로 돌아온다(v1.1.9). */
        const val ACTION_TODAY = "com.calendarmanager.calendar.action.MONTH_WIDGET_TODAY"
        private const val TAG = "MonthWidget"

        /** `오늘` 버튼 요청 번호의 시작(‹ 301 · › 302 · ↻ 303 · `오늘` 304 와 겹치지 않는다). */
        private const val TODAY_REQUEST_CODE = 404

        /** 위젯 루트의 좌우 여백(dp) — widget_month.xml 의 paddingStart 8 + paddingEnd 6. */
        private const val ROOT_SIDE_PADDING_DP = 14

        /** 주차 칼럼 폭(dp) — 설정에서 주차를 켜면 칸 폭에서 빠진다. */
        private const val WEEK_COLUMN_DP = 14

        /** 탭 클릭 요청 번호의 시작 — `(appWidgetId, 탭 순번)` 마다 다르다([WidgetTabRequests]). */
        private const val TAB_REQUEST_BASE = 5000

        /** 위젯 옵션에서 높이를 못 읽을 때 가정하는 값(dp) — month_widget_info 의 minHeight(4×5). */
        private const val DEFAULT_MIN_HEIGHT_DP = 320

        /** 위젯 옵션에서 폭을 못 읽을 때 가정하는 값(dp) — month_widget_info 의 minWidth(4×5). */
        private const val DEFAULT_MIN_WIDTH_DP = 250

        /** 달력 칸 수 — 일요일 시작 6주(42칸). */
        private const val CELLS = 42

        private val WEEKDAY_IDS = intArrayOf(
            R.id.weekday_1,
            R.id.weekday_2,
            R.id.weekday_3,
            R.id.weekday_4,
            R.id.weekday_5,
            R.id.weekday_6,
            R.id.weekday_7,
        )

        /**
         * 달력 위 분류 탭 칸 — v1.2.6: 한 줄 5칸 × 3줄 = 15칸.
         *
         * RemoteViews 는 동적 뷰·가로 스크롤을 쓸 수 없어, 분류가 한 줄을 넘으면 **아래 줄로 접는다**
         * ([WidgetTabs.layout]). 쓰지 않는 줄은 GONE 이라 자리를 차지하지 않는다.
         */
        private val TAB_SLOTS = intArrayOf(
            R.id.widget_tab_1, R.id.widget_tab_2, R.id.widget_tab_3, R.id.widget_tab_4, R.id.widget_tab_5,
            R.id.widget_tab_6, R.id.widget_tab_7, R.id.widget_tab_8, R.id.widget_tab_9, R.id.widget_tab_10,
            R.id.widget_tab_11, R.id.widget_tab_12, R.id.widget_tab_13, R.id.widget_tab_14, R.id.widget_tab_15,
        )
        private val TAB_BGS = intArrayOf(
            R.id.widget_tab_1_bg, R.id.widget_tab_2_bg, R.id.widget_tab_3_bg, R.id.widget_tab_4_bg,
            R.id.widget_tab_5_bg, R.id.widget_tab_6_bg, R.id.widget_tab_7_bg, R.id.widget_tab_8_bg,
            R.id.widget_tab_9_bg, R.id.widget_tab_10_bg, R.id.widget_tab_11_bg, R.id.widget_tab_12_bg,
            R.id.widget_tab_13_bg, R.id.widget_tab_14_bg, R.id.widget_tab_15_bg,
        )
        private val TAB_TEXTS = intArrayOf(
            R.id.widget_tab_1_text, R.id.widget_tab_2_text, R.id.widget_tab_3_text, R.id.widget_tab_4_text,
            R.id.widget_tab_5_text, R.id.widget_tab_6_text, R.id.widget_tab_7_text, R.id.widget_tab_8_text,
            R.id.widget_tab_9_text, R.id.widget_tab_10_text, R.id.widget_tab_11_text, R.id.widget_tab_12_text,
            R.id.widget_tab_13_text, R.id.widget_tab_14_text, R.id.widget_tab_15_text,
        )

        /** 탭 줄 — 분류가 늘면 한 줄씩 더 보인다([WidgetTabs.layout]). */
        private val TAB_ROWS = intArrayOf(
            R.id.month_tabs_row1, R.id.month_tabs_row2, R.id.month_tabs_row3,
        )

        private val DAY_IDS = intArrayOf(
            R.id.day_1,
            R.id.day_2,
            R.id.day_3,
            R.id.day_4,
            R.id.day_5,
            R.id.day_6,
            R.id.day_7,
            R.id.day_8,
            R.id.day_9,
            R.id.day_10,
            R.id.day_11,
            R.id.day_12,
            R.id.day_13,
            R.id.day_14,
            R.id.day_15,
            R.id.day_16,
            R.id.day_17,
            R.id.day_18,
            R.id.day_19,
            R.id.day_20,
            R.id.day_21,
            R.id.day_22,
            R.id.day_23,
            R.id.day_24,
            R.id.day_25,
            R.id.day_26,
            R.id.day_27,
            R.id.day_28,
            R.id.day_29,
            R.id.day_30,
            R.id.day_31,
            R.id.day_32,
            R.id.day_33,
            R.id.day_34,
            R.id.day_35,
            R.id.day_36,
            R.id.day_37,
            R.id.day_38,
            R.id.day_39,
            R.id.day_40,
            R.id.day_41,
            R.id.day_42,
        )
        private val CELL_IDS = intArrayOf(
            R.id.cell_1,
            R.id.cell_2,
            R.id.cell_3,
            R.id.cell_4,
            R.id.cell_5,
            R.id.cell_6,
            R.id.cell_7,
            R.id.cell_8,
            R.id.cell_9,
            R.id.cell_10,
            R.id.cell_11,
            R.id.cell_12,
            R.id.cell_13,
            R.id.cell_14,
            R.id.cell_15,
            R.id.cell_16,
            R.id.cell_17,
            R.id.cell_18,
            R.id.cell_19,
            R.id.cell_20,
            R.id.cell_21,
            R.id.cell_22,
            R.id.cell_23,
            R.id.cell_24,
            R.id.cell_25,
            R.id.cell_26,
            R.id.cell_27,
            R.id.cell_28,
            R.id.cell_29,
            R.id.cell_30,
            R.id.cell_31,
            R.id.cell_32,
            R.id.cell_33,
            R.id.cell_34,
            R.id.cell_35,
            R.id.cell_36,
            R.id.cell_37,
            R.id.cell_38,
            R.id.cell_39,
            R.id.cell_40,
            R.id.cell_41,
            R.id.cell_42,
        )
        private val CHIP_IDS = arrayOf(
            intArrayOf(
                R.id.chip_1_1,
                R.id.chip_2_1,
                R.id.chip_3_1,
                R.id.chip_4_1,
                R.id.chip_5_1,
                R.id.chip_6_1,
                R.id.chip_7_1,
                R.id.chip_8_1,
                R.id.chip_9_1,
                R.id.chip_10_1,
                R.id.chip_11_1,
                R.id.chip_12_1,
                R.id.chip_13_1,
                R.id.chip_14_1,
                R.id.chip_15_1,
                R.id.chip_16_1,
                R.id.chip_17_1,
                R.id.chip_18_1,
                R.id.chip_19_1,
                R.id.chip_20_1,
                R.id.chip_21_1,
                R.id.chip_22_1,
                R.id.chip_23_1,
                R.id.chip_24_1,
                R.id.chip_25_1,
                R.id.chip_26_1,
                R.id.chip_27_1,
                R.id.chip_28_1,
                R.id.chip_29_1,
                R.id.chip_30_1,
                R.id.chip_31_1,
                R.id.chip_32_1,
                R.id.chip_33_1,
                R.id.chip_34_1,
                R.id.chip_35_1,
                R.id.chip_36_1,
                R.id.chip_37_1,
                R.id.chip_38_1,
                R.id.chip_39_1,
                R.id.chip_40_1,
                R.id.chip_41_1,
                R.id.chip_42_1,
            ),
            intArrayOf(
                R.id.chip_1_2,
                R.id.chip_2_2,
                R.id.chip_3_2,
                R.id.chip_4_2,
                R.id.chip_5_2,
                R.id.chip_6_2,
                R.id.chip_7_2,
                R.id.chip_8_2,
                R.id.chip_9_2,
                R.id.chip_10_2,
                R.id.chip_11_2,
                R.id.chip_12_2,
                R.id.chip_13_2,
                R.id.chip_14_2,
                R.id.chip_15_2,
                R.id.chip_16_2,
                R.id.chip_17_2,
                R.id.chip_18_2,
                R.id.chip_19_2,
                R.id.chip_20_2,
                R.id.chip_21_2,
                R.id.chip_22_2,
                R.id.chip_23_2,
                R.id.chip_24_2,
                R.id.chip_25_2,
                R.id.chip_26_2,
                R.id.chip_27_2,
                R.id.chip_28_2,
                R.id.chip_29_2,
                R.id.chip_30_2,
                R.id.chip_31_2,
                R.id.chip_32_2,
                R.id.chip_33_2,
                R.id.chip_34_2,
                R.id.chip_35_2,
                R.id.chip_36_2,
                R.id.chip_37_2,
                R.id.chip_38_2,
                R.id.chip_39_2,
                R.id.chip_40_2,
                R.id.chip_41_2,
                R.id.chip_42_2,
            ),
            intArrayOf(
                R.id.chip_1_3,
                R.id.chip_2_3,
                R.id.chip_3_3,
                R.id.chip_4_3,
                R.id.chip_5_3,
                R.id.chip_6_3,
                R.id.chip_7_3,
                R.id.chip_8_3,
                R.id.chip_9_3,
                R.id.chip_10_3,
                R.id.chip_11_3,
                R.id.chip_12_3,
                R.id.chip_13_3,
                R.id.chip_14_3,
                R.id.chip_15_3,
                R.id.chip_16_3,
                R.id.chip_17_3,
                R.id.chip_18_3,
                R.id.chip_19_3,
                R.id.chip_20_3,
                R.id.chip_21_3,
                R.id.chip_22_3,
                R.id.chip_23_3,
                R.id.chip_24_3,
                R.id.chip_25_3,
                R.id.chip_26_3,
                R.id.chip_27_3,
                R.id.chip_28_3,
                R.id.chip_29_3,
                R.id.chip_30_3,
                R.id.chip_31_3,
                R.id.chip_32_3,
                R.id.chip_33_3,
                R.id.chip_34_3,
                R.id.chip_35_3,
                R.id.chip_36_3,
                R.id.chip_37_3,
                R.id.chip_38_3,
                R.id.chip_39_3,
                R.id.chip_40_3,
                R.id.chip_41_3,
                R.id.chip_42_3,
            ),
        )
        private val CHIP_BAR_IDS = arrayOf(
            intArrayOf(
                R.id.chip_1_1_bar,
                R.id.chip_2_1_bar,
                R.id.chip_3_1_bar,
                R.id.chip_4_1_bar,
                R.id.chip_5_1_bar,
                R.id.chip_6_1_bar,
                R.id.chip_7_1_bar,
                R.id.chip_8_1_bar,
                R.id.chip_9_1_bar,
                R.id.chip_10_1_bar,
                R.id.chip_11_1_bar,
                R.id.chip_12_1_bar,
                R.id.chip_13_1_bar,
                R.id.chip_14_1_bar,
                R.id.chip_15_1_bar,
                R.id.chip_16_1_bar,
                R.id.chip_17_1_bar,
                R.id.chip_18_1_bar,
                R.id.chip_19_1_bar,
                R.id.chip_20_1_bar,
                R.id.chip_21_1_bar,
                R.id.chip_22_1_bar,
                R.id.chip_23_1_bar,
                R.id.chip_24_1_bar,
                R.id.chip_25_1_bar,
                R.id.chip_26_1_bar,
                R.id.chip_27_1_bar,
                R.id.chip_28_1_bar,
                R.id.chip_29_1_bar,
                R.id.chip_30_1_bar,
                R.id.chip_31_1_bar,
                R.id.chip_32_1_bar,
                R.id.chip_33_1_bar,
                R.id.chip_34_1_bar,
                R.id.chip_35_1_bar,
                R.id.chip_36_1_bar,
                R.id.chip_37_1_bar,
                R.id.chip_38_1_bar,
                R.id.chip_39_1_bar,
                R.id.chip_40_1_bar,
                R.id.chip_41_1_bar,
                R.id.chip_42_1_bar,
            ),
            intArrayOf(
                R.id.chip_1_2_bar,
                R.id.chip_2_2_bar,
                R.id.chip_3_2_bar,
                R.id.chip_4_2_bar,
                R.id.chip_5_2_bar,
                R.id.chip_6_2_bar,
                R.id.chip_7_2_bar,
                R.id.chip_8_2_bar,
                R.id.chip_9_2_bar,
                R.id.chip_10_2_bar,
                R.id.chip_11_2_bar,
                R.id.chip_12_2_bar,
                R.id.chip_13_2_bar,
                R.id.chip_14_2_bar,
                R.id.chip_15_2_bar,
                R.id.chip_16_2_bar,
                R.id.chip_17_2_bar,
                R.id.chip_18_2_bar,
                R.id.chip_19_2_bar,
                R.id.chip_20_2_bar,
                R.id.chip_21_2_bar,
                R.id.chip_22_2_bar,
                R.id.chip_23_2_bar,
                R.id.chip_24_2_bar,
                R.id.chip_25_2_bar,
                R.id.chip_26_2_bar,
                R.id.chip_27_2_bar,
                R.id.chip_28_2_bar,
                R.id.chip_29_2_bar,
                R.id.chip_30_2_bar,
                R.id.chip_31_2_bar,
                R.id.chip_32_2_bar,
                R.id.chip_33_2_bar,
                R.id.chip_34_2_bar,
                R.id.chip_35_2_bar,
                R.id.chip_36_2_bar,
                R.id.chip_37_2_bar,
                R.id.chip_38_2_bar,
                R.id.chip_39_2_bar,
                R.id.chip_40_2_bar,
                R.id.chip_41_2_bar,
                R.id.chip_42_2_bar,
            ),
            intArrayOf(
                R.id.chip_1_3_bar,
                R.id.chip_2_3_bar,
                R.id.chip_3_3_bar,
                R.id.chip_4_3_bar,
                R.id.chip_5_3_bar,
                R.id.chip_6_3_bar,
                R.id.chip_7_3_bar,
                R.id.chip_8_3_bar,
                R.id.chip_9_3_bar,
                R.id.chip_10_3_bar,
                R.id.chip_11_3_bar,
                R.id.chip_12_3_bar,
                R.id.chip_13_3_bar,
                R.id.chip_14_3_bar,
                R.id.chip_15_3_bar,
                R.id.chip_16_3_bar,
                R.id.chip_17_3_bar,
                R.id.chip_18_3_bar,
                R.id.chip_19_3_bar,
                R.id.chip_20_3_bar,
                R.id.chip_21_3_bar,
                R.id.chip_22_3_bar,
                R.id.chip_23_3_bar,
                R.id.chip_24_3_bar,
                R.id.chip_25_3_bar,
                R.id.chip_26_3_bar,
                R.id.chip_27_3_bar,
                R.id.chip_28_3_bar,
                R.id.chip_29_3_bar,
                R.id.chip_30_3_bar,
                R.id.chip_31_3_bar,
                R.id.chip_32_3_bar,
                R.id.chip_33_3_bar,
                R.id.chip_34_3_bar,
                R.id.chip_35_3_bar,
                R.id.chip_36_3_bar,
                R.id.chip_37_3_bar,
                R.id.chip_38_3_bar,
                R.id.chip_39_3_bar,
                R.id.chip_40_3_bar,
                R.id.chip_41_3_bar,
                R.id.chip_42_3_bar,
            ),
        )
        private val CHIP_TEXT_IDS = arrayOf(
            intArrayOf(
                R.id.chip_1_1_text,
                R.id.chip_2_1_text,
                R.id.chip_3_1_text,
                R.id.chip_4_1_text,
                R.id.chip_5_1_text,
                R.id.chip_6_1_text,
                R.id.chip_7_1_text,
                R.id.chip_8_1_text,
                R.id.chip_9_1_text,
                R.id.chip_10_1_text,
                R.id.chip_11_1_text,
                R.id.chip_12_1_text,
                R.id.chip_13_1_text,
                R.id.chip_14_1_text,
                R.id.chip_15_1_text,
                R.id.chip_16_1_text,
                R.id.chip_17_1_text,
                R.id.chip_18_1_text,
                R.id.chip_19_1_text,
                R.id.chip_20_1_text,
                R.id.chip_21_1_text,
                R.id.chip_22_1_text,
                R.id.chip_23_1_text,
                R.id.chip_24_1_text,
                R.id.chip_25_1_text,
                R.id.chip_26_1_text,
                R.id.chip_27_1_text,
                R.id.chip_28_1_text,
                R.id.chip_29_1_text,
                R.id.chip_30_1_text,
                R.id.chip_31_1_text,
                R.id.chip_32_1_text,
                R.id.chip_33_1_text,
                R.id.chip_34_1_text,
                R.id.chip_35_1_text,
                R.id.chip_36_1_text,
                R.id.chip_37_1_text,
                R.id.chip_38_1_text,
                R.id.chip_39_1_text,
                R.id.chip_40_1_text,
                R.id.chip_41_1_text,
                R.id.chip_42_1_text,
            ),
            intArrayOf(
                R.id.chip_1_2_text,
                R.id.chip_2_2_text,
                R.id.chip_3_2_text,
                R.id.chip_4_2_text,
                R.id.chip_5_2_text,
                R.id.chip_6_2_text,
                R.id.chip_7_2_text,
                R.id.chip_8_2_text,
                R.id.chip_9_2_text,
                R.id.chip_10_2_text,
                R.id.chip_11_2_text,
                R.id.chip_12_2_text,
                R.id.chip_13_2_text,
                R.id.chip_14_2_text,
                R.id.chip_15_2_text,
                R.id.chip_16_2_text,
                R.id.chip_17_2_text,
                R.id.chip_18_2_text,
                R.id.chip_19_2_text,
                R.id.chip_20_2_text,
                R.id.chip_21_2_text,
                R.id.chip_22_2_text,
                R.id.chip_23_2_text,
                R.id.chip_24_2_text,
                R.id.chip_25_2_text,
                R.id.chip_26_2_text,
                R.id.chip_27_2_text,
                R.id.chip_28_2_text,
                R.id.chip_29_2_text,
                R.id.chip_30_2_text,
                R.id.chip_31_2_text,
                R.id.chip_32_2_text,
                R.id.chip_33_2_text,
                R.id.chip_34_2_text,
                R.id.chip_35_2_text,
                R.id.chip_36_2_text,
                R.id.chip_37_2_text,
                R.id.chip_38_2_text,
                R.id.chip_39_2_text,
                R.id.chip_40_2_text,
                R.id.chip_41_2_text,
                R.id.chip_42_2_text,
            ),
            intArrayOf(
                R.id.chip_1_3_text,
                R.id.chip_2_3_text,
                R.id.chip_3_3_text,
                R.id.chip_4_3_text,
                R.id.chip_5_3_text,
                R.id.chip_6_3_text,
                R.id.chip_7_3_text,
                R.id.chip_8_3_text,
                R.id.chip_9_3_text,
                R.id.chip_10_3_text,
                R.id.chip_11_3_text,
                R.id.chip_12_3_text,
                R.id.chip_13_3_text,
                R.id.chip_14_3_text,
                R.id.chip_15_3_text,
                R.id.chip_16_3_text,
                R.id.chip_17_3_text,
                R.id.chip_18_3_text,
                R.id.chip_19_3_text,
                R.id.chip_20_3_text,
                R.id.chip_21_3_text,
                R.id.chip_22_3_text,
                R.id.chip_23_3_text,
                R.id.chip_24_3_text,
                R.id.chip_25_3_text,
                R.id.chip_26_3_text,
                R.id.chip_27_3_text,
                R.id.chip_28_3_text,
                R.id.chip_29_3_text,
                R.id.chip_30_3_text,
                R.id.chip_31_3_text,
                R.id.chip_32_3_text,
                R.id.chip_33_3_text,
                R.id.chip_34_3_text,
                R.id.chip_35_3_text,
                R.id.chip_36_3_text,
                R.id.chip_37_3_text,
                R.id.chip_38_3_text,
                R.id.chip_39_3_text,
                R.id.chip_40_3_text,
                R.id.chip_41_3_text,
                R.id.chip_42_3_text,
            ),
        )
        private val MORE_IDS = intArrayOf(
            R.id.chip_more_1,
            R.id.chip_more_2,
            R.id.chip_more_3,
            R.id.chip_more_4,
            R.id.chip_more_5,
            R.id.chip_more_6,
            R.id.chip_more_7,
            R.id.chip_more_8,
            R.id.chip_more_9,
            R.id.chip_more_10,
            R.id.chip_more_11,
            R.id.chip_more_12,
            R.id.chip_more_13,
            R.id.chip_more_14,
            R.id.chip_more_15,
            R.id.chip_more_16,
            R.id.chip_more_17,
            R.id.chip_more_18,
            R.id.chip_more_19,
            R.id.chip_more_20,
            R.id.chip_more_21,
            R.id.chip_more_22,
            R.id.chip_more_23,
            R.id.chip_more_24,
            R.id.chip_more_25,
            R.id.chip_more_26,
            R.id.chip_more_27,
            R.id.chip_more_28,
            R.id.chip_more_29,
            R.id.chip_more_30,
            R.id.chip_more_31,
            R.id.chip_more_32,
            R.id.chip_more_33,
            R.id.chip_more_34,
            R.id.chip_more_35,
            R.id.chip_more_36,
            R.id.chip_more_37,
            R.id.chip_more_38,
            R.id.chip_more_39,
            R.id.chip_more_40,
            R.id.chip_more_41,
            R.id.chip_more_42,
        )
        /** 주마다 그리는 여러 날 일정 막대 비트맵 — v1.1.9(칸보다 뒤에 깔린다). */
        private val SPAN_OVERLAY_IDS = intArrayOf(
            R.id.span_overlay_1,
            R.id.span_overlay_2,
            R.id.span_overlay_3,
            R.id.span_overlay_4,
            R.id.span_overlay_5,
            R.id.span_overlay_6,
        )

        /** 칸마다 막대 자리로 비워 두는 빈 줄(최대 3개) — 그 주의 막대 줄 수만큼 VISIBLE. */
        private val SPAN_GAP_IDS = arrayOf(
            intArrayOf(
                R.id.span_gap_1_1,
                R.id.span_gap_2_1,
                R.id.span_gap_3_1,
                R.id.span_gap_4_1,
                R.id.span_gap_5_1,
                R.id.span_gap_6_1,
                R.id.span_gap_7_1,
                R.id.span_gap_8_1,
                R.id.span_gap_9_1,
                R.id.span_gap_10_1,
                R.id.span_gap_11_1,
                R.id.span_gap_12_1,
                R.id.span_gap_13_1,
                R.id.span_gap_14_1,
                R.id.span_gap_15_1,
                R.id.span_gap_16_1,
                R.id.span_gap_17_1,
                R.id.span_gap_18_1,
                R.id.span_gap_19_1,
                R.id.span_gap_20_1,
                R.id.span_gap_21_1,
                R.id.span_gap_22_1,
                R.id.span_gap_23_1,
                R.id.span_gap_24_1,
                R.id.span_gap_25_1,
                R.id.span_gap_26_1,
                R.id.span_gap_27_1,
                R.id.span_gap_28_1,
                R.id.span_gap_29_1,
                R.id.span_gap_30_1,
                R.id.span_gap_31_1,
                R.id.span_gap_32_1,
                R.id.span_gap_33_1,
                R.id.span_gap_34_1,
                R.id.span_gap_35_1,
                R.id.span_gap_36_1,
                R.id.span_gap_37_1,
                R.id.span_gap_38_1,
                R.id.span_gap_39_1,
                R.id.span_gap_40_1,
                R.id.span_gap_41_1,
                R.id.span_gap_42_1,
            ),
            intArrayOf(
                R.id.span_gap_1_2,
                R.id.span_gap_2_2,
                R.id.span_gap_3_2,
                R.id.span_gap_4_2,
                R.id.span_gap_5_2,
                R.id.span_gap_6_2,
                R.id.span_gap_7_2,
                R.id.span_gap_8_2,
                R.id.span_gap_9_2,
                R.id.span_gap_10_2,
                R.id.span_gap_11_2,
                R.id.span_gap_12_2,
                R.id.span_gap_13_2,
                R.id.span_gap_14_2,
                R.id.span_gap_15_2,
                R.id.span_gap_16_2,
                R.id.span_gap_17_2,
                R.id.span_gap_18_2,
                R.id.span_gap_19_2,
                R.id.span_gap_20_2,
                R.id.span_gap_21_2,
                R.id.span_gap_22_2,
                R.id.span_gap_23_2,
                R.id.span_gap_24_2,
                R.id.span_gap_25_2,
                R.id.span_gap_26_2,
                R.id.span_gap_27_2,
                R.id.span_gap_28_2,
                R.id.span_gap_29_2,
                R.id.span_gap_30_2,
                R.id.span_gap_31_2,
                R.id.span_gap_32_2,
                R.id.span_gap_33_2,
                R.id.span_gap_34_2,
                R.id.span_gap_35_2,
                R.id.span_gap_36_2,
                R.id.span_gap_37_2,
                R.id.span_gap_38_2,
                R.id.span_gap_39_2,
                R.id.span_gap_40_2,
                R.id.span_gap_41_2,
                R.id.span_gap_42_2,
            ),
            intArrayOf(
                R.id.span_gap_1_3,
                R.id.span_gap_2_3,
                R.id.span_gap_3_3,
                R.id.span_gap_4_3,
                R.id.span_gap_5_3,
                R.id.span_gap_6_3,
                R.id.span_gap_7_3,
                R.id.span_gap_8_3,
                R.id.span_gap_9_3,
                R.id.span_gap_10_3,
                R.id.span_gap_11_3,
                R.id.span_gap_12_3,
                R.id.span_gap_13_3,
                R.id.span_gap_14_3,
                R.id.span_gap_15_3,
                R.id.span_gap_16_3,
                R.id.span_gap_17_3,
                R.id.span_gap_18_3,
                R.id.span_gap_19_3,
                R.id.span_gap_20_3,
                R.id.span_gap_21_3,
                R.id.span_gap_22_3,
                R.id.span_gap_23_3,
                R.id.span_gap_24_3,
                R.id.span_gap_25_3,
                R.id.span_gap_26_3,
                R.id.span_gap_27_3,
                R.id.span_gap_28_3,
                R.id.span_gap_29_3,
                R.id.span_gap_30_3,
                R.id.span_gap_31_3,
                R.id.span_gap_32_3,
                R.id.span_gap_33_3,
                R.id.span_gap_34_3,
                R.id.span_gap_35_3,
                R.id.span_gap_36_3,
                R.id.span_gap_37_3,
                R.id.span_gap_38_3,
                R.id.span_gap_39_3,
                R.id.span_gap_40_3,
                R.id.span_gap_41_3,
                R.id.span_gap_42_3,
            ),
        )
        /** 날짜 숫자 옆 공휴일·24절기 짧은 이름 — v1.1.7. */
        private val LABEL_IDS = intArrayOf(
            R.id.label_1,
            R.id.label_2,
            R.id.label_3,
            R.id.label_4,
            R.id.label_5,
            R.id.label_6,
            R.id.label_7,
            R.id.label_8,
            R.id.label_9,
            R.id.label_10,
            R.id.label_11,
            R.id.label_12,
            R.id.label_13,
            R.id.label_14,
            R.id.label_15,
            R.id.label_16,
            R.id.label_17,
            R.id.label_18,
            R.id.label_19,
            R.id.label_20,
            R.id.label_21,
            R.id.label_22,
            R.id.label_23,
            R.id.label_24,
            R.id.label_25,
            R.id.label_26,
            R.id.label_27,
            R.id.label_28,
            R.id.label_29,
            R.id.label_30,
            R.id.label_31,
            R.id.label_32,
            R.id.label_33,
            R.id.label_34,
            R.id.label_35,
            R.id.label_36,
            R.id.label_37,
            R.id.label_38,
            R.id.label_39,
            R.id.label_40,
            R.id.label_41,
            R.id.label_42,
        )

        /** 주차 칼럼(`1`~`6`) — v1.1.7. */
        private val WEEK_IDS = intArrayOf(
            R.id.week_1,
            R.id.week_2,
            R.id.week_3,
            R.id.week_4,
            R.id.week_5,
            R.id.week_6,
        )

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(context.applicationContext, MonthWidgetProvider::class.java),
            )
            if (ids == null || ids.isEmpty()) return
            for (id in ids) manager.updateAppWidget(id, buildViews(context, id))
        }

        private fun showSyncing(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context.applicationContext, MonthWidgetProvider::class.java))
            if (ids == null || ids.isEmpty()) return
            for (id in ids) {
                val views = buildViews(context, id)
                views.setTextViewText(R.id.month_label, "동기화 중…")
                manager.updateAppWidget(id, views)
            }
        }

        /** 위젯 옵션의 최소 높이(dp) — 칸에 들어갈 칩 줄 수를 정하는 데 쓴다. */
        private fun widgetMinHeight(context: Context, appWidgetId: Int): Int =
            WidgetStyling.minHeight(context, appWidgetId, DEFAULT_MIN_HEIGHT_DP)

        fun buildViews(context: Context, appWidgetId: Int): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_month)
            val prefs = CalendarPrefs(context)
            val today = Dates.todayKey()
            val month = prefs.widgetMonth(appWidgetId) ?: Dates.monthKey(today)
            val doc = prefs.loadDoc()
            val events = Events.display(Events.fromDocument(doc))
            val categories = Categories.ensureKnown(Categories.fromDocument(doc), events)
            val filter = prefs.widgetTabs.filterFor(appWidgetId, categories)
            // 분류 탭이 몇 줄로 접히는지(v1.2.6) — 한 줄을 넘으면 아래로 접고, 그만큼 칸 높이가 줄어든다.
            val tabLayout = WidgetTabs.layout(WidgetTabs.tabs(categories))
            val tabRows = tabLayout.rowCount
            val chipLines = MonthMetrics.chipLinesForHeight(
                widgetMinHeight(context, appWidgetId),
                WidgetStyling.dateSize(context),
                WidgetStyling.titleSize(context),
                WidgetStyling.fontScale(context),
                tabRows = tabRows,
            )
            // 달력 표시 설정(v1.1.7) — 기념일 일정·공휴일·24절기·주차.
            val display = prefs.displayOptions
            val snapshot = WidgetData.month(
                events,
                month,
                today,
                filter = filter,
                chipLines = chipLines,
                anniversary = display.anniversary,
                showHolidays = display.showHolidays,
                showSolarTerms = display.showSolarTerms,
                showWeekNumbers = display.showWeekNumbers,
            )

            // 위젯 스타일(배경 투명도·테마·글자색) — 두 위젯이 같은 설정을 쓴다.
            val style = prefs.widgetStyle
            val palette = WidgetStyling.palette(context)
            val type = WidgetStyling.textScale(context)
            views.setInt(R.id.month_root, "setBackgroundResource", WidgetStyling.backgroundRes(style, palette))
            // 상단 연월 줄(v1.2.6 확정 시안) — `<   2026년 12월   >    오늘    ↻`.
            // 화살표·`오늘` 의 배경 박스를 모두 빼고, `오늘` 은 연월과 같은 색으로 칠한다.
            // 위젯이 좁으면 MonthHeader 가 글자 배율만 줄여 잘리지 않게 한다.
            val header = MonthHeader.sizes(
                widthDp = WidgetStyling.width(context, appWidgetId, MonthHeader.FALLBACK_WIDTH_DP),
                dateSize = WidgetStyling.dateSize(context),
                fontScale = WidgetStyling.fontScale(context),
                label = snapshot.label,
            )
            // v1.2.5 의 둥근 네모·알약 바탕을 지운다(레이아웃도 투명이지만, 런처가 지난번 배경을 남기지 않게 매번 보낸다).
            views.setInt(R.id.month_prev, "setBackgroundColor", 0)
            views.setInt(R.id.month_next, "setBackgroundColor", 0)
            views.setInt(R.id.month_today, "setBackgroundColor", 0)
            views.setTextColor(R.id.month_label, palette.title)
            views.setTextColor(R.id.month_prev, palette.sub)
            views.setTextColor(R.id.month_next, palette.sub)
            // `오늘` 버튼(v1.2.11) — 둥근 사각형 테두리 안 **위 작은 `오늘` + 아래 큰 오늘 날짜 숫자**.
            // 테두리(흰색 링)와 두 줄 글자 모두 연월과 같은 색으로 칠한다(채움색 없음).
            views.setInt(R.id.month_today_box, "setColorFilter", palette.title)
            views.setTextColor(R.id.month_today_label, palette.title)
            views.setTextViewText(R.id.month_today_label, context.getString(R.string.widget_today_button))
            views.setTextColor(R.id.month_today_text, palette.title)
            views.setTextViewText(R.id.month_today_text, Dates.todayDayOfMonth().toString())
            views.setInt(R.id.month_refresh, "setColorFilter", palette.sub)
            // `+`(새 일정, v1.2.8) — 연월·`[5]` 와 같은 색으로 칠해 배경 없이 깔끔하게 둔다.
            views.setInt(R.id.month_add_icon, "setColorFilter", palette.title)
            views.setTextColor(WEEKDAY_IDS[0], palette.sun)
            for (i in 1 until 6) views.setTextColor(WEEKDAY_IDS[i], palette.sub)
            views.setTextColor(WEEKDAY_IDS[6], palette.sat)

            // 글자 크기 — 설정에서 고른 날짜 축·제목 축 단계를 모든 글자에 바로 반영한다.
            WidgetStyling.applyTextSize(views, R.id.month_label, header.labelSp)
            WidgetStyling.applyTextSize(views, R.id.month_prev, header.navSp)
            WidgetStyling.applyTextSize(views, R.id.month_next, header.navSp)
            WidgetStyling.applyTextSize(views, R.id.month_today_label, header.todayLabelSp)
            WidgetStyling.applyTextSize(views, R.id.month_today_text, header.todaySp)
            WidgetStyling.applyTextSize(views, WEEKDAY_IDS, type.weekday)
            WidgetStyling.applyTextSize(views, DAY_IDS, type.dayNumber)
            WidgetStyling.applyTextSize(views, LABEL_IDS, (type.dayNumber * 0.56f).coerceAtLeast(6f))
            WidgetStyling.applyTextSize(views, WEEK_IDS, (type.weekday * 0.72f).coerceAtLeast(7f))
            WidgetStyling.applyTextSize(views, MORE_IDS, type.overflow)
            for (slot in 0 until MonthMetrics.MAX_CHIPS_PER_DAY) {
                WidgetStyling.applyTextSize(views, CHIP_TEXT_IDS[slot], type.chip)
            }
            // 막대 자리로 비우는 빈 줄 — 칸 칩과 같은 글자 줄 높이를 내야 밀린 칩이 막대와 맞는다.
            for (lane in 0 until MonthMetrics.MAX_SPAN_LANES) {
                WidgetStyling.applyTextSize(views, SPAN_GAP_IDS[lane], type.chip)
            }

            buildTabs(context, views, appWidgetId, filter, categories, palette, type.tab, tabLayout)

            // 주차 칼럼 — 설정에서 끄면 요일 줄 여백까지 함께 숨겨 칸 폭이 넓어진다.
            val showWeeks = display.showWeekNumbers
            views.setViewVisibility(R.id.month_week_spacer, if (showWeeks) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.month_week_col, if (showWeeks) View.VISIBLE else View.GONE)
            if (showWeeks) {
                for (w in 0 until 6) {
                    val n = snapshot.weeks.getOrNull(w)?.firstOrNull()?.weekOfMonth ?: 0
                    views.setTextViewText(WEEK_IDS[w], if (n in 1..5) n.toString() else "")
                    views.setTextColor(WEEK_IDS[w], palette.sub)
                }
            }

            views.setTextViewText(R.id.month_label, snapshot.label)

            // 일정 막대(Pill, v1.1.9 / 규칙 통일 v1.2.0) — 앱 본체 달력처럼 한 주 안에서 시작일~종료일이 한 줄로 이어진다.
            // 여러 날 일정과 **시각 없는 하루 일정**이 막대가 되고([BarStyle.isPill]), 시각 있는 하루 일정만 칸 칩으로 남는다.
            // RemoteViews 로는 칸 폭에 맞춘 스팬을 그릴 수 없어, 한 주(7칸) 폭의 비트맵을 칸 뒤에 깔고 막대를 그린다.
            // (자리는 칸마다 비워 둔 빈 줄(SPAN_GAP_IDS)이 만들고, 칸 칩은 그 줄만큼 아래로 밀린다.)
            val geometry = spanGeometry(context, appWidgetId, display.showWeekNumbers, tabRows)
            for (w in 0 until 6) {
                // 오늘 강조(v1.2.2) — 오늘이 있는 주에만 은은한 원 + 테두리를 그 주 비트맵에 함께 그린다.
                val weekCells = snapshot.weeks.getOrNull(w).orEmpty()
                val todayCol = weekCells.indexOfFirst { it.isToday }
                val bitmap = MonthSpanPainter.drawWeek(
                    spans = snapshot.spansOfWeek(w),
                    lanes = snapshot.lanesOfWeek(w),
                    widthPx = geometry.widthPx,
                    dayLinePx = geometry.dayLinePx,
                    lanePx = geometry.lanePx,
                    textSizePx = geometry.textSizePx,
                    density = geometry.density,
                    densityDpi = geometry.densityDpi,
                    colorOf = { kind -> WidgetStyling.categoryColor(palette, Categories.find(categories, kind.wire)) },
                    todayCol = todayCol,
                    todayFill = TodayStyle.fillArgb(palette.accent),
                    todayCellPx = geometry.cellPx,
                )
                // ★매번 VISIBLE/GONE 을 명시한다 — 런처가 RemoteViews 를 기존 뷰 위에 다시 적용하므로
                //   숨김 액션이 없으면 지난번 막대 비트맵이 그대로 남는다(v1.1.8 과 같은 이유).
                if (bitmap == null) {
                    views.setViewVisibility(SPAN_OVERLAY_IDS[w], View.GONE)
                } else {
                    views.setImageViewBitmap(SPAN_OVERLAY_IDS[w], bitmap)
                    views.setViewVisibility(SPAN_OVERLAY_IDS[w], View.VISIBLE)
                }
            }

            // 일정 제목 칩 — v1.2.0 부터는 **시각이 정해진 하루 일정만** 칸에 `|` + 글자로 들어간다.
            // (여러 날 일정과 시각 없는 하루 일정은 위의 막대(Pill)가 그린다 — 앱 본체 달력과 같은 규칙.)
            val cells = snapshot.weeks.flatten()
            for (i in 0 until CELLS) {
                val cell = cells.getOrNull(i)
                // 그 주가 막대에 내준 줄 수 — 칸 칩을 그만큼 아래로 민다(주 안 모든 칸이 같은 높이).
                val weekLanes = snapshot.lanesOfWeek(i / 7)
                for (lane in 0 until MonthMetrics.MAX_SPAN_LANES) {
                    views.setViewVisibility(
                        SPAN_GAP_IDS[lane][i],
                        if (lane < weekLanes) View.VISIBLE else View.GONE,
                    )
                }
                // 오늘 강조(v1.2.2)는 위 주 비트맵의 은은한 원 + 1dp 테두리로만 준다.
                // (예전 칸 전체 사각형 배경은 지우고, 숫자 글자만 살짝 굵게 칠한다.)
                views.setInt(DAY_IDS[i], "setBackgroundColor", 0)
                if (cell == null) {
                    views.setTextViewText(DAY_IDS[i], "")
                    views.setInt(DAY_IDS[i], "setPaintFlags", 0)
                    views.setViewVisibility(LABEL_IDS[i], View.GONE)
                    // 칸이 비면 칩·`+N` 도 매번 숨김을 보낸다(지난번 칩이 남지 않게).
                    for (slot in 0 until MonthChipSlots.MORE_INDEX) {
                        views.setViewVisibility(CHIP_IDS[slot][i], View.GONE)
                        views.setTextViewText(CHIP_TEXT_IDS[slot][i], "")
                    }
                    views.setViewVisibility(MORE_IDS[i], View.GONE)
                    views.setTextViewText(MORE_IDS[i], "")
                    continue
                }
                views.setTextViewText(DAY_IDS[i], cell.day.toString())
                val color = when {
                    cell.isToday -> palette.todayText
                    !cell.inMonth -> palette.out
                    // 공휴일(v1.1.7)은 요일과 상관없이 빨간 글씨.
                    cell.holiday.isNotEmpty() -> palette.sun
                    cell.sun -> palette.sun
                    cell.sat -> palette.sat
                    else -> palette.text
                }
                views.setTextColor(DAY_IDS[i], color)
                // 오늘 숫자는 살짝만 굵게(v1.2.2) — 원·테두리와 함께여도 화려하지 않게.
                // (다른 칸은 반드시 0 으로 되돌린다 — 런처가 지난번 속성을 그대로 두기 때문.)
                views.setInt(DAY_IDS[i], "setPaintFlags", monthButtonFlags(cell.isToday))

                // 날짜 숫자 옆 공휴일·24절기 짧은 이름 — 없으면 자리도 차지하지 않는다.
                if (cell.note.isNotEmpty()) {
                    views.setViewVisibility(LABEL_IDS[i], View.VISIBLE)
                    views.setTextViewText(LABEL_IDS[i], cell.note)
                    views.setTextColor(
                        LABEL_IDS[i],
                        if (cell.holiday.isNotEmpty()) palette.sun else palette.sub,
                    )
                } else {
                    views.setViewVisibility(LABEL_IDS[i], View.GONE)
                }
                // 오늘 강조는 날짜 숫자 뒤의 은은한 원 + 1dp 테두리로만 준다(v1.2.2).
                // (예전처럼 칸 전체 사각형 배경을 칠하지 않는다 — 위의 주 비트맵이 원을 그린다.)
                views.setOnClickPendingIntent(CELL_IDS[i], openDay(context, appWidgetId, cell.key, i))

                // 날짜 숫자 아래 일정 제목 칩 — 시각 있는 하루 일정만: 분류 색 세로 막대(`|`) + 말줄임 제목.
                // ★v1.1.8: 칸마다 **모든 슬롯**의 VISIBLE/GONE 을 매번 보낸다. 런처는 같은 레이아웃의
                //   RemoteViews 를 기존 뷰 위에 다시 적용하므로, 숨김 액션이 빠지면 지난번 칩이 그대로 남는다
                //   (분류 탭을 바꿔도 달력 내용이 안 바뀌던 원인).
                val slots = MonthChipSlots.of(cell)
                for (slot in 0 until MonthChipSlots.MORE_INDEX) {
                    val s = slots[slot]
                    val chip = s.chip
                    val container = CHIP_IDS[slot][i]
                    if (!s.visible || chip == null) {
                        views.setViewVisibility(container, View.GONE)
                        views.setTextViewText(CHIP_TEXT_IDS[slot][i], "")
                        continue
                    }
                    views.setViewVisibility(container, View.VISIBLE)
                    views.setTextViewText(CHIP_TEXT_IDS[slot][i], chip.title)
                    // 일정이 적고 칸에 여유가 있으면 두 줄로 감아 제목을 온전히 보여 준다(아니면 1줄).
                    views.setInt(CHIP_TEXT_IDS[slot][i], "setMaxLines", chip.maxLines)
                    // 완료한 일정은 취소선 + 흐린 글자·막대(v1.1.8).
                    views.setTextColor(
                        CHIP_TEXT_IDS[slot][i],
                        DoneStyle.fade(if (cell.inMonth) palette.text else palette.out, chip.done),
                    )
                    views.setInt(CHIP_TEXT_IDS[slot][i], "setPaintFlags", textFlags(chip.done))
                    views.setInt(
                        CHIP_BAR_IDS[slot][i],
                        "setColorFilter",
                        DoneStyle.fade(
                            WidgetStyling.categoryColor(palette, Categories.find(categories, chip.kind.wire)),
                            chip.done,
                        ),
                    )
                    views.setOnClickPendingIntent(container, openDay(context, appWidgetId, cell.key, 100 + i * 3 + slot))
                }

                // 넘치는 일정 — `+N`. 숨길 때도 매번 GONE 을 보낸다.
                val moreSlot = slots[MonthChipSlots.MORE_INDEX]
                if (!moreSlot.visible) {
                    views.setViewVisibility(MORE_IDS[i], View.GONE)
                    views.setTextViewText(MORE_IDS[i], "")
                } else {
                    views.setViewVisibility(MORE_IDS[i], View.VISIBLE)
                    views.setTextViewText(MORE_IDS[i], moreSlot.title)
                    views.setTextColor(MORE_IDS[i], if (cell.inMonth) palette.sub else palette.out)
                    views.setOnClickPendingIntent(MORE_IDS[i], openDay(context, appWidgetId, cell.key, 300 + i))
                }
            }

            views.setOnClickPendingIntent(R.id.month_prev, broadcast(context, ACTION_PREV, appWidgetId, 301))
            views.setOnClickPendingIntent(R.id.month_next, broadcast(context, ACTION_NEXT, appWidgetId, 302))
            views.setOnClickPendingIntent(R.id.month_refresh, broadcast(context, ACTION_REFRESH, appWidgetId, 303))
            views.setOnClickPendingIntent(R.id.month_today, todayButton(context, appWidgetId))
            // `+` — 앱의 새 일정 추가 시트를 바로 연다(v1.2.8, 시작 화면 설정과 무관).
            views.setOnClickPendingIntent(R.id.month_add, openAdd(context, appWidgetId))
            views.setOnClickPendingIntent(R.id.month_label, openCalendar(context, appWidgetId))
            return views
        }

        /**
         * 여러 날 막대 비트맵의 크기 계산 — 위젯이 실제로 쓰는 폭·글자 크기(px)를 맞춘다(v1.1.9).
         *
         * 칸은 위젯 폭에서 좌우 여백과 주차 칼럼을 뺀 폭을 7등분하므로, 막대 비트맵도 같은 폭으로 그려야
         * 칸 경계와 맞는다. 세로는 날짜 숫자 줄 아래부터 칩 글자 줄 높이만큼씩 쌓는다.
         */
        private data class SpanGeometry(
            val widthPx: Int,
            val dayLinePx: Int,
            val lanePx: Int,
            val textSizePx: Float,
            val density: Float,
            val densityDpi: Int,
            /** 한 주 칸의 높이 px — 오늘 칸 배경(파스텔 채움)이 칸 전체를 덮게 한다(v1.2.4). */
            val cellPx: Float,
        )

        private fun spanGeometry(context: Context, appWidgetId: Int, showWeeks: Boolean, tabRows: Int = 1): SpanGeometry {
            val dm = context.resources.displayMetrics
            val density = if (dm.density > 0f) dm.density else 1f
            val fontScale = WidgetStyling.fontScale(context)
            val type = WidgetStyling.textScale(context)
            val widthDp = WidgetStyling.width(context, appWidgetId, DEFAULT_MIN_WIDTH_DP)
            val gridDp = (widthDp - ROOT_SIDE_PADDING_DP - (if (showWeeks) WEEK_COLUMN_DP else 0)).coerceAtLeast(1)
            return SpanGeometry(
                widthPx = (gridDp * density).roundToInt().coerceAtLeast(1),
                dayLinePx = (MonthMetrics.dayNumberDp(WidgetStyling.dateSize(context), fontScale) * density)
                    .roundToInt().coerceAtLeast(1),
                lanePx = (MonthMetrics.chipLineDp(WidgetStyling.titleSize(context), fontScale) * density)
                    .roundToInt().coerceAtLeast(1),
                // 막대 글자는 칩보다 한 단계 작게(앱 달력의 막대 글자와 같은 비율).
                textSizePx = type.chip * fontScale * 0.92f * density,
                density = density,
                densityDpi = dm.densityDpi,
                // 6주 격자를 위젯 높이로 6등분한 칸 높이 — 계산할 수 없으면 비트맵 높이를 그대로 쓴다(0).
                cellPx = MonthMetrics.cellHeightDp(
                    WidgetStyling.minHeight(context, appWidgetId, DEFAULT_MIN_HEIGHT_DP),
                    tabRows = tabRows,
                ) * density,
            )
        }

        /**
         * 분류 탭(v1.2.6) — `전체` + 분류를 칸에 채우고, 한 줄(5칸)을 넘으면 **아래 줄로 접는다**.
         *
         * 홈 화면 위젯은 가로 스크롤을 쓸 수 없어(RemoteViews), 시안 확정 사항대로 2줄 이상 자동 줄바꿈으로
         * 모든 탭을 보여 준다([WidgetTabs.layout] 이 줄마다 개수를 고르게 나눈다). 15칸을 넘으면 예전처럼
         * 마지막 칸이 `⋯`(앱에서 나머지 선택)다.
         *
         * ★쓰지 않는 줄·칸은 매번 GONE 을 보낸다 — 런처는 같은 레이아웃의 RemoteViews 를 기존 뷰 위에
         *   다시 적용하므로, 숨김 액션이 빠지면 지난번 탭이 그대로 남는다.
         */
        private fun buildTabs(
            context: Context,
            views: RemoteViews,
            appWidgetId: Int,
            filter: EventFilter,
            categories: List<EventCategory>,
            palette: com.calendarmanager.calendar.core.WidgetPalette,
            tabSp: Float,
            layout: WidgetTabs.TabRows,
        ) {
            val tabs = WidgetTabs.tabs(categories)
            val perRow = WidgetTabs.TABS_PER_ROW
            // v1.2.7: 칩 글자를 v1.2.6 의 1.2배(15sp)에서 원래 크기(12.5sp)로 되돌렸다.
            val textSp = tabSp
            // 줄 수만큼만 VISIBLE — 나머지 줄은 GONE 이라 달력 칸이 그만큼 넓어진다.
            for (r in TAB_ROWS.indices) {
                views.setViewVisibility(
                    TAB_ROWS[r],
                    if (r < layout.rowCount) View.VISIBLE else View.GONE,
                )
            }
            for (r in TAB_ROWS.indices) {
                for (c in 0 until perRow) {
                    val index = r * perRow + c
                    if (index >= TAB_SLOTS.size) break
                    val tab = layout.tabAt(r, c)
                    when {
                        tab != null -> {
                            val category = if (tab.isAll) null else Categories.find(categories, tab.id)
                            val accent = if (category == null) palette.accent else WidgetStyling.categoryColor(palette, category)
                            val selected = tab == filter
                            views.setViewVisibility(TAB_SLOTS[index], View.VISIBLE)
                            views.setTextViewText(TAB_TEXTS[index], if (category == null) "전체" else category.label().take(6))
                            WidgetStyling.applyTextSize(views, TAB_TEXTS[index], textSp)
                            views.setTextColor(TAB_TEXTS[index], if (selected) accent else palette.sub)
                            views.setInt(TAB_BGS[index], "setColorFilter", accent)
                            views.setInt(TAB_BGS[index], "setImageAlpha", if (selected) 0x26 else 0)
                            // 요청 번호·data URI 는 슬롯 번호가 아니라 **분류의 순번·id** 로 만든다
                            // (분류 순서가 바뀌어도 다른 탭의 PendingIntent 를 덮어쓰지 않게).
                            views.setOnClickPendingIntent(
                                TAB_SLOTS[index],
                                setTab(context, appWidgetId, tabs.indexOf(tab), tab),
                            )
                        }

                        layout.showsMore(r, c) -> {
                            views.setViewVisibility(TAB_SLOTS[index], View.VISIBLE)
                            views.setTextViewText(TAB_TEXTS[index], "⋯")
                            WidgetStyling.applyTextSize(views, TAB_TEXTS[index], textSp)
                            views.setTextColor(TAB_TEXTS[index], palette.sub)
                            views.setInt(TAB_BGS[index], "setImageAlpha", 0)
                            views.setOnClickPendingIntent(TAB_SLOTS[index], openCalendar(context, appWidgetId))
                        }

                        else -> views.setViewVisibility(TAB_SLOTS[index], View.GONE)
                    }
                }
            }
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
            val intent = Intent(context, MonthWidgetProvider::class.java).apply {
                action = ACTION_SET_TAB
                data = Uri.parse(WidgetTabRequests.dataUri(appWidgetId, filter))
                setPackage(context.packageName)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                putExtra(EXTRA_FILTER, filter.wire)
            }
            val requestCode = WidgetTabRequests.requestCode(appWidgetId, tabIndex, TAB_REQUEST_BASE)
            return PendingIntent.getBroadcast(context, requestCode, intent, flags())
        }

        /** 완료 일정 제목의 취소선 — RemoteViews 는 `setPaintFlags` 로 TextView 의 Paint 플래그를 바꾼다. */
        private fun textFlags(done: Boolean): Int =
            Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or
                (if (done) Paint.STRIKE_THRU_TEXT_FLAG else 0)

        /** `오늘` 버튼 글자 — 다른 달일 때 굵게(가짜 굵게) 해 눈에 띄게. */
        private fun monthButtonFlags(emphasize: Boolean): Int =
            Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or
                (if (emphasize) Paint.FAKE_BOLD_TEXT_FLAG else 0)

        /**
         * `오늘` 버튼 클릭 — 그 위젯만 이번 달로 돌아간다.
         * 탭 버튼과 같은 규칙으로 **고유 requestCode + 고유 data URI** 를 준다([WidgetMonthNav]).
         */
        private fun todayButton(context: Context, appWidgetId: Int): PendingIntent {
            val intent = Intent(context, MonthWidgetProvider::class.java).apply {
                action = ACTION_TODAY
                data = Uri.parse(WidgetMonthNav.dataUri(appWidgetId))
                setPackage(context.packageName)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            return PendingIntent.getBroadcast(
                context,
                WidgetMonthNav.requestCode(appWidgetId, TODAY_REQUEST_CODE),
                intent,
                flags(),
            )
        }

        private fun openCalendar(context: Context, appWidgetId: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_CALENDAR)
            }
            return PendingIntent.getActivity(context, 400 + appWidgetId, intent, flags())
        }

        /**
         * `+`(새 일정) — 앱을 열어 **새 일정 추가 시트**를 바로 띄운다(v1.2.8).
         *
         * - 탭·날짜를 넘기지 않는다: 뒤에 보이는 화면은 사용자가 고른 **시작 화면 설정** 그대로이고,
         *   그 위에 시트가 겹힌다(설정이 달력이든 목록이든 시트가 열린다).
         * - `연월` 클릭과 같은 `MainActivity` 인텐트(extras 만 다름)라, `PendingIntent` 가 합쳐지지 않도록
         *   **고유 requestCode + 고유 data URI** 를 함께 준다([WidgetAddButton]).
         */
        private fun openAdd(context: Context, appWidgetId: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                data = Uri.parse(WidgetAddButton.dataUri(appWidgetId))
                putExtra(MainActivity.EXTRA_ADD, true)
            }
            return PendingIntent.getActivity(context, WidgetAddButton.requestCode(appWidgetId), intent, flags())
        }

        /**
         * 날짜 칸·칩을 눌렀을 때 그 날짜로 앱을 연다.
         * 요청 번호 = 위젯(0~99) × 1000 + 칸 안에서의 자리(0~999).
         */
        private fun openDay(context: Context, appWidgetId: Int, dateKey: String, index: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_CALENDAR)
                putExtra(MainActivity.EXTRA_DATE, dateKey)
            }
            val request = 10_000 + (appWidgetId % 100) * 1_000 + (index % 1_000)
            return PendingIntent.getActivity(context, request, intent, flags())
        }

        private fun broadcast(context: Context, action: String, appWidgetId: Int, requestBase: Int): PendingIntent {
            val intent = Intent(context, MonthWidgetProvider::class.java).apply {
                this.action = action
                setPackage(context.packageName)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            return PendingIntent.getBroadcast(context, requestBase * 1000 + appWidgetId, intent, flags())
        }

        private fun flags(): Int = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    }
}
