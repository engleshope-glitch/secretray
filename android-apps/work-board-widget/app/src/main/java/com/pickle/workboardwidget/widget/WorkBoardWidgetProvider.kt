package com.pickle.workboardwidget.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.pickle.workboardwidget.AppLinks
import com.pickle.workboardwidget.MainActivity
import com.pickle.workboardwidget.R
import com.pickle.workboardwidget.data.FontScale
import com.pickle.workboardwidget.data.SubLineMode
import com.pickle.workboardwidget.data.WidgetSettings
import com.pickle.workboardwidget.data.WidgetTab
import com.pickle.workboardwidget.data.WidgetVisuals
import com.pickle.workboardwidget.data.WorkBoardLogic
import com.pickle.workboardwidget.data.WorkBoardRepository
import com.pickle.workboardwidget.data.WorkBoardSettingsStore
import com.pickle.workboardwidget.data.WorkBoardState
import com.pickle.workboardwidget.data.WorkBoardStore

/**
 * 홈 화면 **대형 다크 업무현황판 위젯** (v1.1.1 — 한 줄 탭·숫자 카드 · 보조 줄 3단계 · 배경 투명도 슬라이더).
 *
 *  - 표면: 딥 다크 카드(#0F141A, 둥근 모서리 20dp) + 1dp hairline 테두리(#24FFFFFF).
 *    배경은 ImageView(widget_bg_image, 불투명 둥근 drawable) + `setImageAlpha(0~255)` 로 0~100% 임의 투명도.
 *  - 헤더: `피클 업무 현황판` + `총 N건 · 갱신 HH:mm` + `(오프라인)` + `⚙` 설정 + `↻` 새로고침
 *  - 한 줄 4칸 탭·숫자 카드: 진행(시안) · 로그(앰버) · 루틴(보라) · 완료(초록) — 라벨 + 큰 숫자, 누르면 그 탭으로
 *    캐시에서 즉시 전환(ACTION_SET_TAB). 선택 카드는 #2AFFFFFF + 포인트 컬러 1.5dp 테두리. 설정으로 숨김 가능.
 *  - 메인(크게): 선택한 탭의 항목 최대 6줄 — 제목 18sp bold + 보조 줄(숨김 / 담당만 / 세부 내용)
 *  - 하단: 정기 루틴 한 줄 요약 — 설정으로 숨김 가능
 *
 * 글자 크기(4단계)·표시 줄 수(자동/3~6줄)·배경 불투명도(0~100%)·보조 줄 3단계·탭 카드/루틴 토글은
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
                // 탭 전환 — 네트워크 대기 없이 캐시된 JSON 으로 즉시 다시 그린다.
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
        // 크기를 바꾸면 높이·글자 크기에 맞춰 표시 줄 수(자동 3~6줄)를 다시 계산해 그린다.
        runCatching { appWidgetManager.updateAppWidget(appWidgetId, buildViews(context, appWidgetId)) }
            .onFailure { Log.w(TAG, "위젯 크기 변경을 반영하지 못했어요(id=$appWidgetId)", it) }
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

        /** 탭 전환 인텐트에 실리는 위젯 ID. */
        const val EXTRA_APPWIDGET_ID = "appWidgetId"

        private const val FALLBACK_WIDTH_DP = 250f
        private const val FALLBACK_HEIGHT_DP = 380f

        private const val REQ_OPEN_BASE = 1000
        private const val REQ_REFRESH_BASE = 2000
        private const val REQ_SETTINGS_BASE = 3000
        private const val REQ_TAB_BASE = 4000

        private const val MAX_ROWS = 6

        private val ROW_IDS = intArrayOf(
            R.id.wb_row_1, R.id.wb_row_2, R.id.wb_row_3,
            R.id.wb_row_4, R.id.wb_row_5, R.id.wb_row_6,
        )
        private val ROW_TAG_IDS = intArrayOf(
            R.id.wb_row_tag_1, R.id.wb_row_tag_2, R.id.wb_row_tag_3,
            R.id.wb_row_tag_4, R.id.wb_row_tag_5, R.id.wb_row_tag_6,
        )
        private val ROW_TITLE_IDS = intArrayOf(
            R.id.wb_row_title_1, R.id.wb_row_title_2, R.id.wb_row_title_3,
            R.id.wb_row_title_4, R.id.wb_row_title_5, R.id.wb_row_title_6,
        )
        private val ROW_SUB_IDS = intArrayOf(
            R.id.wb_row_sub_1, R.id.wb_row_sub_2, R.id.wb_row_sub_3,
            R.id.wb_row_sub_4, R.id.wb_row_sub_5, R.id.wb_row_sub_6,
        )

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

        /** 제목 글자색 — 정돈된 다크 SaaS 톤(#F5F7FA). */
        private const val COLOR_TEXT = 0xFFF5F7FA.toInt()

        /** 보조 줄·메타 글자색(#9AA5B4). */
        private const val COLOR_SUB = 0xFF9AA5B4.toInt()

        /** 선택되지 않은 탭 카드 숫자색(#C9D2DE) — 활성이면 탭 포인트 컬러. */
        private const val COLOR_NUM_INACTIVE = 0xFFC9D2DE.toInt()

        /** 홈 화면의 모든 업무현황판 위젯을 마지막 사본으로 다시 그린다. */
        fun updateAll(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(app, WorkBoardWidgetProvider::class.java),
            )
            if (ids == null || ids.isEmpty()) return
            val state = WorkBoardStore(app).state()
            for (id in ids) {
                runCatching { manager.updateAppWidget(id, buildViews(app, id, state)) }
                    .onFailure { Log.w(TAG, "업무현황판 위젯을 그리지 못했어요(id=$id)", it) }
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
            runCatching { manager.updateAppWidget(appWidgetId, buildViews(app, appWidgetId)) }
                .onFailure {
                    Log.w(TAG, "탭 전환을 반영하지 못했어요(id=$appWidgetId)", it)
                    updateAll(app)
                }
        }

        /** 위젯 하나의 RemoteViews — 설정·선택 탭·크기에 맞춰 사본을 채운다. */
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

            val views = RemoteViews(app.packageName, R.layout.widget_workboard)
            val (_, heightDp) = widgetSize(app, appWidgetId)

            // 탭 카드·헤더·여백 누르면 웹 열기 · ↻ 새로고침 · ⚙ 설정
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
            // (모양은 그대로라 어떤 %에서도 둥근 모서리가 유지되고, hairline 테두리 레이어는 항상 보인다.)
            views.setInt(
                R.id.wb_bg_image,
                "setImageAlpha",
                WidgetSettings.bgAlphaByte(settings.bgOpacityPct),
            )

            // 글자 크기 프리셋 — 모든 텍스트에 같은 규칙으로 적용
            applyTextSizes(views, fonts)

            // 헤더 — `총 N건 · 갱신 HH:mm` (+ 오프라인 배지). 전체 건수는 헤더 부제로 들어간다.
            val counts = WorkBoardLogic.counts(state.tasks)
            val updated = WorkBoardLogic.timeLabel(state.fetchedAtMs)
            views.setTextViewText(
                R.id.wb_updated,
                if (state.hasCache) app.getString(R.string.widget_header_summary, counts.total, updated)
                else app.getString(R.string.widget_updated, updated),
            )
            views.setViewVisibility(R.id.wb_offline, if (state.offline) View.VISIBLE else View.GONE)

            // 한 줄 4칸 탭·숫자 카드 (+ 표시/숨김 설정) — 선택 카드는 포인트 컬러 테두리·글자
            views.setViewVisibility(R.id.wb_tabstrip, if (settings.showKpi) View.VISIBLE else View.GONE)
            for ((i, t) in WidgetTab.ALL.withIndex()) {
                val selected = t == tab
                val cardId = TAB_CARD_IDS[i]
                views.setInt(cardId, "setBackgroundResource", WidgetVisuals.tabCardBackgroundRes(t, selected))
                views.setTextViewText(TAB_LABEL_IDS[i], t.label)
                views.setTextColor(TAB_LABEL_IDS[i], if (selected) t.accentColor else COLOR_SUB)
                views.setTextViewText(TAB_NUM_IDS[i], counts.forTab(t).toString())
                views.setTextColor(TAB_NUM_IDS[i], if (selected) t.accentColor else COLOR_NUM_INACTIVE)
                views.setOnClickPendingIntent(cardId, tabPendingIntent(app, appWidgetId, t))
            }

            // 메인 카드 — 선택한 탭의 항목 (자동 줄 수: 높이·글자 크기·토글 반영, 또는 3~6줄 강제)
            val maxRows = WidgetVisuals.effectiveRows(settings, heightDp).coerceAtMost(MAX_ROWS)
            val rows = WorkBoardLogic.rowsForTab(state.tasks, tab, maxRows)
            val titleLines = WidgetVisuals.titleMaxLines(settings)
            val subMode = settings.subLineMode
            val subVis = if (subMode == SubLineMode.NONE) View.GONE else View.VISIBLE

            for (i in 0 until MAX_ROWS) {
                if (i < rows.size) {
                    val row = rows[i]
                    views.setViewVisibility(ROW_IDS[i], View.VISIBLE)
                    views.setTextViewText(ROW_TAG_IDS[i], row.chip)
                    views.setTextColor(ROW_TAG_IDS[i], row.chipColor)
                    views.setTextViewText(ROW_TITLE_IDS[i], row.title)
                    views.setTextColor(ROW_TITLE_IDS[i], COLOR_TEXT)
                    views.setInt(ROW_TITLE_IDS[i], "setMaxLines", titleLines)
                    views.setTextViewText(
                        ROW_SUB_IDS[i],
                        WorkBoardLogic.subLineFor(subMode, row.ownerLine, row.subLine),
                    )
                    views.setTextColor(ROW_SUB_IDS[i], COLOR_SUB)
                    views.setViewVisibility(ROW_SUB_IDS[i], subVis)
                } else {
                    views.setViewVisibility(ROW_IDS[i], View.GONE)
                }
            }
            if (rows.isEmpty()) {
                // 사본이 없거나(첫 설치) 이 탭에 표시할 항목이 없을 때의 안내 한 줄.
                val hasData = state.hasCache
                val tag = when {
                    !state.hasCache && state.offline -> app.getString(R.string.widget_empty_tag_offline)
                    !hasData -> app.getString(R.string.widget_empty_tag)
                    else -> tab.label
                }
                val title = when {
                    !state.hasCache && !state.offline -> app.getString(R.string.widget_empty_loading)
                    !state.hasCache -> app.getString(R.string.widget_empty_failed)
                    else -> when (tab) {
                        WidgetTab.PROGRESS -> app.getString(R.string.widget_empty_progress)
                        WidgetTab.LOG -> app.getString(R.string.widget_empty_log)
                        WidgetTab.ROUTINE -> app.getString(R.string.widget_empty_routine)
                        WidgetTab.DONE -> app.getString(R.string.widget_empty_done)
                    }
                }
                val hint = if (!state.hasCache) {
                    if (state.offline) app.getString(R.string.widget_empty_hint_offline)
                    else app.getString(R.string.widget_empty_hint)
                } else {
                    app.getString(R.string.widget_empty_tab_hint)
                }
                views.setViewVisibility(R.id.wb_row_1, View.VISIBLE)
                views.setTextViewText(R.id.wb_row_tag_1, tag)
                views.setTextColor(R.id.wb_row_tag_1, WorkBoardLogic.chipColor(tag))
                views.setTextViewText(R.id.wb_row_title_1, title)
                views.setTextColor(R.id.wb_row_title_1, COLOR_TEXT)
                views.setInt(R.id.wb_row_title_1, "setMaxLines", titleLines)
                views.setTextViewText(R.id.wb_row_sub_1, hint)
                views.setTextColor(R.id.wb_row_sub_1, COLOR_SUB)
                views.setViewVisibility(R.id.wb_row_sub_1, subVis)
            }

            // 하단 컴팩트 — 정기 루틴 한 줄 (+ 표시/숨김 설정)
            views.setViewVisibility(R.id.wb_routine, if (settings.showRoutine) View.VISIBLE else View.GONE)
            views.setTextViewText(R.id.wb_routine, WorkBoardLogic.routineSummary(state.tasks))

            return views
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
            for (i in 0 until MAX_ROWS) {
                views.setTextViewTextSize(ROW_TAG_IDS[i], TypedValue.COMPLEX_UNIT_SP, f.chipSp)
                views.setTextViewTextSize(ROW_TITLE_IDS[i], TypedValue.COMPLEX_UNIT_SP, f.titleSp)
                views.setTextViewTextSize(ROW_SUB_IDS[i], TypedValue.COMPLEX_UNIT_SP, f.subSp)
            }
            views.setTextViewTextSize(R.id.wb_routine, TypedValue.COMPLEX_UNIT_SP, f.routineSp)
        }

        private fun widgetSize(context: Context, appWidgetId: Int): Pair<Float, Float> {
            val options = runCatching {
                AppWidgetManager.getInstance(context)?.getAppWidgetOptions(appWidgetId)
            }.getOrNull()
            val minW = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
            val maxW = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0) ?: 0
            val minH = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
            val maxH = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0
            val width = (if (minW > 0) minW else maxW).toFloat().takeIf { it > 0f } ?: FALLBACK_WIDTH_DP
            val height = (if (minH > 0) minH else maxH).toFloat().takeIf { it > 0f } ?: FALLBACK_HEIGHT_DP
            return width to height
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
