package com.pickle.workboardwidget.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.pickle.workboardwidget.AppLinks
import com.pickle.workboardwidget.MainActivity
import com.pickle.workboardwidget.R
import com.pickle.workboardwidget.data.FontScale
import com.pickle.workboardwidget.data.WidgetSettings
import com.pickle.workboardwidget.data.WidgetTab
import com.pickle.workboardwidget.data.WidgetVisuals
import com.pickle.workboardwidget.data.WorkBoardLogic
import com.pickle.workboardwidget.data.WorkBoardRepository
import com.pickle.workboardwidget.data.WorkBoardSettingsStore
import com.pickle.workboardwidget.data.WorkBoardState
import com.pickle.workboardwidget.data.WorkBoardStore

/**
 * 홈 화면 **대형 다크 업무현황판 위젯** (v1.2.0 — 탭별 고유 색 · 테두리 ON/OFF · 무제한 스크롤 목록).
 *
 *  - 표면: 딥 다크 카드(#0F141A, 둥근 모서리 20dp) + 1dp hairline 테두리(#24FFFFFF, 설정으로 숨김).
 *    배경은 ImageView(widget_bg_image, 불투명 둥근 drawable) + `setImageAlpha(0~255)` 로 0~100% 임의 투명도.
 *  - 헤더: `피클 업무 현황판` + `총 N건 · 갱신 HH:mm` + `(오프라인)` + `⚙` 설정 + `↻` 새로고침
 *  - 한 줄 4칸 탭·숫자 카드: 진행(블루) · 로그(앰버) · 루틴(민트) · 완료(퍼플) — 탭마다 고유 색,
 *    누르면 그 탭으로 캐시에서 즉시 전환(ACTION_SET_TAB) + `notifyAppWidgetViewDataChanged`.
 *  - 메인: 선택한 탭의 항목을 `ListView` + [WorkBoardListService] 로 **줄 수 제한 없이 스크롤**.
 *    비어 있으면 `wb_empty_view` 안내(setEmptyView). 행 클릭 → 웹 현황판 열기(템플릿 PendingIntent + fill-in).
 *  - 하단: 정기 루틴 한 줄 요약 — 설정으로 숨김 가능
 *
 * 글자 크기(4단계)·배경 불투명도(0~100%)·테두리 표시·보조 줄 3단계·탭 카드/루틴 토글은
 * SharedPreferences("workboard-widget-v1") 에 저장되고, 설정 화면(MainActivity)에서 바꾸면
 * 모든 위젯 인스턴스에 즉시 반영된다.
 */
class WorkBoardWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REFRESH -> {
                startRefresh(context.applicationContext, showToast = true)
                return
            }

            ACTION_SET_TAB -> {
                // 탭 전환 — 네트워크 대기 없이 캐시된 JSON 으로 즉시 다시 그리고 목록 데이터도 갱신한다.
                val app = context.applicationContext
                val tab = WidgetTab.fromKey(intent.getStringExtra(EXTRA_TAB))
                WorkBoardSettingsStore(app).saveTab(tab)
                val widgetId = intent.getIntExtra(EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                updateOneOrAll(app, widgetId)
                return
            }

            AppWidgetManager.ACTION_APPWIDGET_UPDATE -> {
                // 캐시로 즉시 한 번 그리고, 이어서 서버에서 새로 받아 다시 그린다.
                val app = context.applicationContext
                updateAll(app)
                startRefresh(app, showToast = false)
                return
            }
        }
        super.onReceive(context, intent)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        // 크기가 바뀌어도 목록은 스크롤로 전체를 보여 주므로, 새 배치에 맞춰 다시 그리고 목록을 갱신한다.
        runCatching {
            appWidgetManager.updateAppWidget(appWidgetId, buildViews(context, appWidgetId))
            appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.wb_list_view)
        }.onFailure { Log.w(TAG, "위젯 크기 변경을 반영하지 못했어요(id=$appWidgetId)", it) }
    }

    private fun startRefresh(context: Context, showToast: Boolean) {
        val pending = goAsync()
        val app = context.applicationContext
        Thread {
            try {
                WorkBoardRepository.refresh(app, showToast)
            } catch (t: Throwable) {
                Log.w(TAG, "위젯 새로고침에 실패했어요", t)
            } finally {
                pending.finish()
            }
        }.apply { name = "workboard-widget-refresh"; isDaemon = true }.start()
    }

    companion object {

        private const val TAG = "WorkBoardWidget"

        /** `↻` 새로고침 브로드캐스트 액션. */
        const val ACTION_REFRESH = "com.pickle.workboardwidget.action.REFRESH"

        /** 위젯 탭 전환 브로드캐스트 액션. */
        const val ACTION_SET_TAB = "com.pickle.workboardwidget.action.SET_TAB"

        /** 탭 전환 인텐트에 실리는 탭 key (`WidgetTab.key`). */
        const val EXTRA_TAB = "tab"

        /** 탭 전환·목록 서비스 인텐트에 실리는 위젯 ID. */
        const val EXTRA_APPWIDGET_ID = "appWidgetId"

        private const val REQ_OPEN_BASE = 1000
        private const val REQ_REFRESH_BASE = 2000
        private const val REQ_SETTINGS_BASE = 3000
        private const val REQ_TAB_BASE = 4000
        private const val REQ_ROW_TEMPLATE_BASE = 5000

        /** 한 줄 4칸 탭·숫자 카드 — 누르는 영역(LinearLayout). */
        private val TAB_CARD_IDS = intArrayOf(
            R.id.wb_tab_progress, R.id.wb_tab_log, R.id.wb_tab_routine, R.id.wb_tab_done,
        )
        private val TAB_LABEL_IDS = intArrayOf(
            R.id.wb_tab_progress_label, R.id.wb_tab_log_label,
            R.id.wb_tab_routine_label, R.id.wb_tab_done_label,
        )
        private val TAB_NUM_IDS = intArrayOf(
            R.id.wb_tab_progress_num, R.id.wb_tab_log_num,
            R.id.wb_tab_routine_num, R.id.wb_tab_done_num,
        )

        /** 홈 화면의 모든 업무현황판 위젯을 마지막 사본으로 다시 그리고 목록 데이터를 갱신한다. */
        fun updateAll(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(app, WorkBoardWidgetProvider::class.java),
            )
            if (ids == null || ids.isEmpty()) return
            val state = WorkBoardStore(app).state()
            for (id in ids) {
                runCatching {
                    manager.updateAppWidget(id, buildViews(app, id, state))
                    manager.notifyAppWidgetViewDataChanged(id, R.id.wb_list_view)
                }.onFailure { Log.w(TAG, "업무현황판 위젯을 그리지 못했어요(id=$id)", it) }
            }
        }

        /** 특정 위젯 하나만 다시 그린다(없으면 전체). 탭 전환 전용 — 캐시만 쓴다. */
        private fun updateOneOrAll(context: Context, appWidgetId: Int) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
                updateAll(app)
                return
            }
            runCatching {
                manager.updateAppWidget(appWidgetId, buildViews(app, appWidgetId))
                manager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.wb_list_view)
            }.onFailure {
                Log.w(TAG, "탭 전환을 반영하지 못했어요(id=$appWidgetId)", it)
                updateAll(app)
            }
        }

        /** 위젯 하나의 RemoteViews — 설정·선택 탭·테두리·배경 알파에 맞춰 채운다. */
        fun buildViews(
            context: Context,
            appWidgetId: Int,
            state: WorkBoardState = WorkBoardStore(context).state(),
        ): RemoteViews {
            val app = context.applicationContext
            val settingsStore = WorkBoardSettingsStore(app)
            val settings = settingsStore.load()
            val tab = settingsStore.loadTab()
            val fonts = settings.fontScale
            val showBorder = settings.showBorder

            val views = RemoteViews(app.packageName, R.layout.widget_workboard)

            // 헤더·여백 누르면 웹 열기 · ↻ 새로고침 · ⚙ 설정
            val openPi = openPendingIntent(app, appWidgetId)
            val refreshPi = refreshPendingIntent(app, appWidgetId)
            val settingsPi = settingsPendingIntent(app)
            views.setOnClickPendingIntent(R.id.wb_root, openPi)
            views.setOnClickPendingIntent(R.id.wb_header_title, openPi)
            views.setOnClickPendingIntent(R.id.wb_header_col, openPi)
            views.setOnClickPendingIntent(R.id.wb_header_meta, openPi)
            views.setOnClickPendingIntent(R.id.wb_updated, openPi)
            views.setOnClickPendingIntent(R.id.wb_refresh, refreshPi)
            views.setOnClickPendingIntent(R.id.wb_settings, settingsPi)

            // 배경 투명도 — 불투명 둥근 배경 ImageView 의 알파만 0~255 로 바꾼다.
            views.setInt(
                R.id.wb_bg_image,
                "setImageAlpha",
                WidgetSettings.bgAlphaByte(settings.bgOpacityPct),
            )
            // 외곽 테두리 ON/OFF — OFF 면 바깥 hairline 레이어를 숨긴다.
            views.setViewVisibility(
                R.id.wb_bg_border,
                if (showBorder) View.VISIBLE else View.GONE,
            )

            // 글자 크기 프리셋 — 모든 텍스트에 같은 규칙으로 적용
            applyTextSizes(views, fonts)

            // 헤더 — `총 N건 · 갱신 HH:mm` (+ 오프라인 배지).
            val counts = WorkBoardLogic.counts(state.tasks)
            val updated = WorkBoardLogic.timeLabel(state.fetchedAtMs)
            views.setTextViewText(
                R.id.wb_updated,
                if (state.hasCache) app.getString(R.string.widget_header_summary, counts.total, updated)
                else app.getString(R.string.widget_updated, updated),
            )
            views.setViewVisibility(R.id.wb_offline, if (state.offline) View.VISIBLE else View.GONE)

            // 한 줄 4칸 탭·숫자 카드 — 탭별 고유 색(선택: 진한 포인트 컬러 + 틴트 배경, 비선택: 75% 알파)
            views.setViewVisibility(R.id.wb_tabstrip, if (settings.showKpi) View.VISIBLE else View.GONE)
            for ((i, t) in WidgetTab.ALL.withIndex()) {
                val selected = t == tab
                val cardId = TAB_CARD_IDS[i]
                views.setInt(
                    cardId,
                    "setBackgroundResource",
                    WidgetVisuals.tabCardBackgroundRes(t, selected, showBorder),
                )
                views.setTextViewText(TAB_LABEL_IDS[i], t.label)
                val color = if (selected) t.accentColor else t.inactiveColor
                views.setTextColor(TAB_LABEL_IDS[i], color)
                views.setTextViewText(TAB_NUM_IDS[i], counts.forTab(t).toString())
                views.setTextColor(TAB_NUM_IDS[i], color)
                views.setOnClickPendingIntent(cardId, tabPendingIntent(app, appWidgetId, t))
            }

            // 목록 — ListView + RemoteViewsService(선택한 탭의 전체 항목을 제한 없이 스크롤)
            val listIntent = Intent(app, WorkBoardListService::class.java)
            listIntent.putExtra(EXTRA_APPWIDGET_ID, appWidgetId)
            listIntent.data = Uri.parse(listIntent.toUri(Intent.URI_INTENT_SCHEME))
            views.setRemoteAdapter(R.id.wb_list_view, listIntent)
            views.setEmptyView(R.id.wb_list_view, R.id.wb_empty_view)
            views.setPendingIntentTemplate(
                R.id.wb_list_view,
                rowTemplatePendingIntent(app, appWidgetId),
            )
            views.setTextViewText(R.id.wb_empty_view, emptyMessage(app, state, tab))

            // 하단 컴팩트 — 정기 루틴 한 줄 (+ 표시/숨김 설정, 테두리 ON/OFF)
            views.setViewVisibility(R.id.wb_routine, if (settings.showRoutine) View.VISIBLE else View.GONE)
            views.setInt(
                R.id.wb_routine,
                "setBackgroundResource",
                WidgetVisuals.routineBackgroundRes(showBorder),
            )
            views.setTextViewText(R.id.wb_routine, WorkBoardLogic.routineSummary(state.tasks))

            return views
        }

        /** 목록이 비었을 때 `wb_empty_view` 에 보여 줄 두 줄 안내(제목 + 힌트). */
        private fun emptyMessage(app: Context, state: WorkBoardState, tab: WidgetTab): String {
            val title: String
            val hint: String
            if (!state.hasCache) {
                if (state.offline) {
                    title = app.getString(R.string.widget_empty_failed)
                    hint = app.getString(R.string.widget_empty_hint_offline)
                } else {
                    title = app.getString(R.string.widget_empty_loading)
                    hint = app.getString(R.string.widget_empty_hint)
                }
            } else {
                title = when (tab) {
                    WidgetTab.PROGRESS -> app.getString(R.string.widget_empty_progress)
                    WidgetTab.LOG -> app.getString(R.string.widget_empty_log)
                    WidgetTab.ROUTINE -> app.getString(R.string.widget_empty_routine)
                    WidgetTab.DONE -> app.getString(R.string.widget_empty_done)
                }
                hint = app.getString(R.string.widget_empty_tab_hint)
            }
            return app.getString(R.string.widget_empty_combined, title, hint)
        }

        private fun applyTextSizes(views: RemoteViews, f: FontScale) {
            views.setTextViewTextSize(R.id.wb_header_title, TypedValue.COMPLEX_UNIT_SP, f.headerSp)
            views.setTextViewTextSize(R.id.wb_updated, TypedValue.COMPLEX_UNIT_SP, f.updatedSp)
            views.setTextViewTextSize(R.id.wb_offline, TypedValue.COMPLEX_UNIT_SP, f.offlineSp)
            for (id in TAB_NUM_IDS) {
                views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, f.kpiValueSp)
            }
            for (id in TAB_LABEL_IDS) {
                views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, f.kpiLabelSp)
            }
            views.setTextViewTextSize(R.id.wb_empty_view, TypedValue.COMPLEX_UNIT_SP, f.titleSp)
            views.setTextViewTextSize(R.id.wb_routine, TypedValue.COMPLEX_UNIT_SP, f.routineSp)
        }

        /** 위젯 어디를 눌러도 — 업무현황판 웹(PWA)을 기본 브라우저로 연다. */
        private fun openPendingIntent(context: Context, appWidgetId: Int): PendingIntent {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(AppLinks.WORK_BOARD_URL)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            return PendingIntent.getActivity(
                context,
                REQ_OPEN_BASE + appWidgetId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * 목록 행 클릭 템플릿 — `setOnClickFillInIntent` 를 받을 수 있게 **명시적** 인텐트 + FLAG_MUTABLE.
         * MainActivity 가 `ACTION_OPEN_WEB` 를 받으면 업무현황판 웹을 열고 바로 종료한다.
         */
        private fun rowTemplatePendingIntent(context: Context, appWidgetId: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_OPEN_WEB
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE
            } else {
                0
            }
            return PendingIntent.getActivity(
                context,
                REQ_ROW_TEMPLATE_BASE + appWidgetId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or mutable,
            )
        }

        /** `↻` — 이 리시버로 ACTION_REFRESH 브로드캐스트. */
        private fun refreshPendingIntent(context: Context, appWidgetId: Int): PendingIntent {
            val intent = Intent(context, WorkBoardWidgetProvider::class.java).setAction(ACTION_REFRESH)
            return PendingIntent.getBroadcast(
                context,
                REQ_REFRESH_BASE + appWidgetId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /** `⚙` — 설정 화면(MainActivity)을 바로 연다. (configure 인텐트가 아니므로 EXTRA_APPWIDGET_ID 없음) */
        private fun settingsPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            return PendingIntent.getActivity(
                context,
                REQ_SETTINGS_BASE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /** 탭 카드 — ACTION_SET_TAB + EXTRA_TAB + EXTRA_APPWIDGET_ID (위젯·탭마다 고유 requestCode). */
        private fun tabPendingIntent(context: Context, appWidgetId: Int, tab: WidgetTab): PendingIntent {
            val intent = Intent(context, WorkBoardWidgetProvider::class.java).apply {
                action = ACTION_SET_TAB
                putExtra(EXTRA_TAB, tab.key)
                putExtra(EXTRA_APPWIDGET_ID, appWidgetId)
            }
            return PendingIntent.getBroadcast(
                context,
                REQ_TAB_BASE + appWidgetId * 4 + tab.ordinal,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
