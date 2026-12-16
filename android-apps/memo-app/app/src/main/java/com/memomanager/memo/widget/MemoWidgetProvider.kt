package com.memomanager.memo.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import com.memomanager.memo.MainActivity
import com.memomanager.memo.MemoApplication
import com.memomanager.memo.R
import com.memomanager.memo.core.Memo
import com.memomanager.memo.core.MemoFilter
import com.memomanager.memo.core.MemoKindDef
import com.memomanager.memo.core.MemoKinds
import com.memomanager.memo.core.Memos
import com.memomanager.memo.core.WidgetLayout
import com.memomanager.memo.core.WidgetStyle
import com.memomanager.memo.core.WidgetTabs
import com.memomanager.memo.core.WidgetTextSize
import com.memomanager.memo.core.WidgetTransparency
import com.memomanager.memo.data.MemoPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 홈 화면 위젯 — 📌 고정 메모를 먼저, 그다음 최근 메모를 **위젯 안에서 스크롤**해 본다 (v1.0.8).
 *
 * - 헤더 아래 **`전체 | 업무 | 개인 | …` 탭**이 있다. 탭은 사용자가 만든 분류까지 그대로 늘어나고
 *   (분류가 많으면 두 번째 줄로 접는다), 탭을 누르면 **앱을 열지 않고** `PendingIntent` 브로드캐스트로
 *   그 위젯의 탭 상태를 저장한 뒤 즉시 그 분류의 목록으로 다시 그린다.
 *   탭 상태는 [com.memomanager.memo.core.WidgetTabs] 로 **위젯마다 따로** 기억한다 —
 *   홈 화면에 위젯을 둘 놓고 하나는 `업무`, 하나는 `개인` 으로 둘 수 있다. 위젯을 지우면 그 기억도 지운다.
 * - 목록은 `ListView` + [MemoWidgetService](RemoteViewsService) 라 **줄 수 제한 없이** 위아래로 밀어 본다.
 *   줄을 누르면 메모관리 앱이 열린다(ListView 템플릿 + 줄별 fill-in intent).
 * - 메모 추가·수정·삭제·동기화 때마다 앱이 [updateAll] 을 불러 머리·목록을 함께 새로 그린다.
 * - 오른쪽 위 `↻`(48dp 터치 영역)는 서버에서 먼저 받아 온 뒤(로그인 상태일 때) 다시 그리며,
 *   사용자가 직접 눌렀을 때만 결과를 짧은 토스트로 알린다
 *   (`동기화 완료` · `최신 상태예요` · `오프라인 상태예요` · `먼저 로그인해 주세요` 등).
 * - 로그인해 있으면 WorkManager 가 30분마다 백그라운드에서 서버와 맞추고 위젯을 갱신한다(토스트 없음).
 * - 색은 설정 화면에서 고른 **위젯 스타일**([WidgetStyle])을 따른다 —
 *   배경 투명도(투명·반투명·불투명), 배경 테마(시스템·라이트·다크), 글자색(자동·흰색·검정),
 *   글자 크기(작게·보통·크게·아주 크게). 머리·탭·목록 줄이 같은 [WidgetLook] 을 쓴다.
 * - 배경 투명도 0% 일 때는 배경화면 밝기까지 보고 `자동` 글자색을 고른다([WallpaperContrast]).
 */
class MemoWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (id in appWidgetIds) {
            updateWidget(context, appWidgetManager, id)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REFRESH -> {
                refreshFromServer(context)
                return
            }

            ACTION_SET_TAB -> {
                handleSetTab(context, intent)
                return
            }
        }
        super.onReceive(context, intent)
    }

    /** 홈 화면에서 위젯을 지우면 그 위젯의 탭 기억도 지운다. */
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val prefs = MemoPrefs(context)
        prefs.widgetTabs = prefs.widgetTabs.without(appWidgetIds)
    }

    /** 위젯 크기를 바꾸면 탭 줄을 한 줄/두 줄로 다시 접어 그린다(높이에 맞춰 [WidgetLayout]). */
    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle,
    ) {
        updateWidget(context, appWidgetManager, appWidgetId)
    }

    /**
     * 위젯 탭을 눌렀을 때 — 그 위젯의 탭만 바꿔 저장하고 바로 다시 그린다.
     * (다른 위젯의 탭은 건드리지 않는다.)
     */
    private fun handleSetTab(context: Context, intent: Intent) {
        val appWidgetId = intent.getIntExtra(EXTRA_APP_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        val filter = MemoFilter.of(intent.getStringExtra(EXTRA_FILTER))
        val prefs = MemoPrefs(context)
        prefs.widgetTabs = prefs.widgetTabs.withTab(appWidgetId, filter)
        val manager = AppWidgetManager.getInstance(context) ?: return
        updateWidget(context, manager, appWidgetId)
    }

    /**
     * 위젯 `↻` — 서버에서 먼저 받아 온 뒤 위젯을 다시 그리고, 결과를 토스트로 알린다.
     *
     * 브로드캐스트 수신자는 금방 끝나야 하므로 `goAsync()` 로 붙잡고 IO 코루틴에서 동기화한다.
     * 동기화가 오래 걸리거나 실패해도 기기에 있는 내용으로 위젯은 반드시 다시 그린다.
     */
    private fun refreshFromServer(context: Context) {
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            var result: WidgetRefreshResult? = null
            try {
                val repository = (app as? MemoApplication)?.repository
                if (repository != null) {
                    // 결과 문구는 [refreshWidgetFromButton] 이 넘겨준다(토스트는 메인 스레드에서).
                    result = withTimeoutOrNull(REFRESH_TIMEOUT_MS) {
                        repository.refreshWidgetFromButton { message -> showToast(app, message) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 서버 오류·오프라인 — 아래에서 기기 내용으로 다시 그린다.
            } finally {
                updateAll(app)
                // 시간 초과 등으로 결과를 못 받았으면 아무 말 없이 끝내지 않고 실패를 알린다.
                if (result == null) {
                    showToast(app, WidgetRefreshMessages.textFor(WidgetRefreshResult.FAILED))
                }
                pending.finish()
            }
        }
    }

    /** 토스트는 반드시 메인 스레드에서 띄운다(브로드캐스트는 IO 코루틴에서 돈다). */
    private fun showToast(context: Context, message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    companion object {

        const val ACTION_REFRESH = "com.memomanager.memo.action.WIDGET_REFRESH"
        const val ACTION_SET_TAB = "com.memomanager.memo.action.WIDGET_SET_TAB"
        const val EXTRA_APP_WIDGET_ID = "com.memomanager.memo.extra.APP_WIDGET_ID"
        const val EXTRA_FILTER = "com.memomanager.memo.extra.FILTER"
        const val EXTRA_MEMO_ID = "com.memomanager.memo.extra.MEMO_ID"

        /** 수신자(goAsync)가 붙잡을 수 있는 시간 안에서 기다리는 한도. */
        private const val REFRESH_TIMEOUT_MS = 8_000L

        /** 테두리 그림은 흐리지 않고 그대로 보여 준다. */
        private const val OPAQUE_ALPHA = 0xFF

        /** 탭 한 줄에 놓는 개수 — 넘으면 두 번째 줄로 접는다. */
        private const val TABS_PER_ROW = WidgetLayout.TABS_PER_ROW

        /** 앱 열기·`↻`·목록 템플릿은 서로 다른 PendingIntent 여야 한다(요청 코드가 다름). */
        internal const val REQUEST_OPEN_APP = 100
        internal const val REQUEST_REFRESH = 101
        internal const val REQUEST_ITEM_TEMPLATE = 102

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

        /**
         * 떠 있는 모든 위젯을 다시 그린다(위젯이 없으면 아무 일도 하지 않는다).
         * 머리([buildViews])와 **목록 데이터**(`ListView`)를 함께 새로 고친다 —
         * 목록은 [AppWidgetManager.notifyAppWidgetViewDataChanged] 로 [MemoWidgetService] 가 다시 읽는다.
         */
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(context.applicationContext, MemoWidgetProvider::class.java),
            )
            if (ids == null || ids.isEmpty()) return
            for (id in ids) {
                updateWidget(context, manager, id)
            }
        }

        /** 위젯 하나를 다시 그린다 — 목록 데이터를 알린 뒤 머리·탭을 새로 칠한다. */
        private fun updateWidget(context: Context, manager: AppWidgetManager, appWidgetId: Int) {
            manager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_list)
            manager.updateAppWidget(appWidgetId, buildViews(context, appWidgetId))
        }

        /** 위젯 하나를 그린다 — [appWidgetId] 의 탭 상태와 지금 크기를 읽어 그 분류만 보여 준다. */
        fun buildViews(context: Context, appWidgetId: Int): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_memo)
            val prefs = MemoPrefs(context)
            val doc = prefs.loadDoc()
            val memos = Memos.fromDocument(doc)
            val kinds = MemoKinds.visible(MemoKinds.parse(doc), memos)
            val filter = prefs.widgetTabs.filterFor(appWidgetId, kinds)
            val shown = Memos.filter(memos, filter)
            val look = WidgetLook.of(context, prefs)
            val plan = WidgetLayout.plan(heightDp(context, appWidgetId))

            applyStyle(views, look)
            buildTabs(context, views, appWidgetId, filter, kinds, look, plan.tabSlots)

            views.setTextViewText(R.id.widget_count, countText(memos, shown, filter, kinds))
            val empty = emptyText(context, kinds, filter, plan.compact)
            views.setTextViewText(R.id.widget_empty, empty)
            views.setContentDescription(R.id.widget_empty, empty)

            // 목록 — RemoteViewsService 가 만든 줄을 ListView 가 그리고, 넘치면 위젯 안에서 스크롤한다.
            views.setRemoteAdapter(R.id.widget_list, adapter(context, appWidgetId))
            views.setEmptyView(R.id.widget_list, R.id.widget_empty)
            views.setPendingIntentTemplate(R.id.widget_list, itemTemplate(context))

            views.setOnClickPendingIntent(R.id.widget_title, openApp(context))
            views.setOnClickPendingIntent(R.id.widget_count, openApp(context))
            views.setOnClickPendingIntent(R.id.widget_empty, openApp(context))
            views.setOnClickPendingIntent(R.id.widget_refresh, refresh(context))
            return views
        }

        /**
         * 설정에서 고른 스타일을 위젯 뷰에 입힌다.
         *
         * - 배경: 바탕이 어두운 쪽([WidgetStyle.backgroundIsDark])이면 어두운 그림, 아니면 밝은 그림을 깔고
         *   투명도를 그림의 알파로만 준다(`setImageAlpha`) — 글자는 흐려지지 않는다.
         *   **0%** 는 바탕도 테두리도 없는 완전 투명 그림(`widget_bg_transparent`)을 써서 배경화면만 비친다.
         * - 글자: 제목·개수·빈 안내·탭을 같은 [WidgetLook] 의 ARGB 로 칠한다(목록 줄은 공장이 같은 값으로).
         * - 글자 크기: 레이아웃 기본 sp 에 고른 배율을 곱해 `setTextViewTextSize` 로 적용한다.
         * - `↻` 아이콘: 글자색 계열로 틴트한다(아이콘은 벡터라 색을 바꿀 수 있다).
         */
        internal fun applyStyle(views: RemoteViews, look: WidgetLook.Look) {
            val style = look.style
            if (style.transparency == WidgetTransparency.TRANSPARENT) {
                // 0% — 바탕도 테두리도 없이 완전히 투명하다(배경화면만 보인다).
                views.setImageViewResource(R.id.widget_background, R.drawable.widget_bg_transparent)
                views.setInt(R.id.widget_background, "setImageAlpha", OPAQUE_ALPHA)
            } else {
                // 투명도는 [WidgetStyle.backgroundArgb] 가 계산한 알파를 그대로 쓴다(128 · 255).
                val background = style.backgroundArgb(look.systemDark, look.wallpaperDark)
                views.setImageViewResource(
                    R.id.widget_background,
                    if (style.backgroundIsDark(look.systemDark, look.wallpaperDark)) {
                        R.drawable.widget_bg_dark
                    } else {
                        R.drawable.widget_bg_light
                    },
                )
                views.setInt(R.id.widget_background, "setImageAlpha", Color.alpha(background))
            }

            views.setTextColor(R.id.widget_title, look.title())
            views.setTextColor(R.id.widget_count, look.sub())
            views.setTextColor(R.id.widget_empty, look.sub())
            views.setInt(R.id.widget_refresh, "setColorFilter", look.icon())

            // 글자 크기 — 제목·개수·빈 안내·탭에 같은 설정을 준다(목록 줄은 공장이 같은 값으로 칠한다).
            views.setTextViewTextSize(
                R.id.widget_title,
                TypedValue.COMPLEX_UNIT_SP,
                look.scaledSp(WidgetTextSize.TITLE_SP),
            )
            views.setTextViewTextSize(
                R.id.widget_count,
                TypedValue.COMPLEX_UNIT_SP,
                look.scaledSp(WidgetTextSize.COUNT_SP),
            )
            views.setTextViewTextSize(
                R.id.widget_empty,
                TypedValue.COMPLEX_UNIT_SP,
                look.scaledSp(WidgetTextSize.EMPTY_SP),
            )
        }

        /**
         * 탭 줄 — `전체` + 사용자가 만든 분류를 **정해진 칸**에 채운다.
         *
         * RemoteViews 는 `HorizontalScrollView`·동적 뷰 추가를 안전하게 쓸 수 없어,
         * 레이아웃에 둔 8칸(`widget_tab_1`~`widget_tab_8`)의 글자·색·클릭만 바꿔 그린다.
         * [tabSlots] 는 지금 위젯 높이가 허락하는 칸 수(낮은 `4×2` 는 4칸, 그 위는 8칸).
         * 칸을 넘으면 마지막 칸을 `⋯` 로 두어 앱에서 나머지 분류를 고르게 한다(분류는 최대 [MemoKinds.MAX_KINDS] 개).
         */
        private fun buildTabs(
            context: Context,
            views: RemoteViews,
            appWidgetId: Int,
            filter: MemoFilter,
            kinds: List<MemoKindDef>,
            look: WidgetLook.Look,
            tabSlots: Int,
        ) {
            val tabs = WidgetTabs.tabs(kinds)
            val slots = tabSlots.coerceIn(TABS_PER_ROW, TAB_SLOTS.size)
            val overflow = tabs.size > slots
            val visible = if (overflow) tabs.take(slots - 1) else tabs
            val tabSp = look.scaledSp(WidgetTextSize.TAB_SP)

            for (i in TAB_SLOTS.indices) {
                when {
                    i < visible.size -> {
                        val tab = visible[i]
                        val selected = tab == filter
                        val kind = tab.kindId?.let { id -> kinds.firstOrNull { it.id == id } }
                        views.setViewVisibility(TAB_SLOTS[i], View.VISIBLE)
                        views.setTextViewText(TAB_TEXTS[i], kind?.label?.take(8) ?: "전체")
                        views.setTextViewTextSize(TAB_TEXTS[i], TypedValue.COMPLEX_UNIT_SP, tabSp)
                        views.setTextColor(TAB_TEXTS[i], if (selected) look.text() else look.sub())
                        views.setInt(TAB_BGS[i], "setColorFilter", look.text())
                        // 고른 탭만 알약 배경을 15% 정도로 칠하고, 나머지는 완전히 투명하게 둔다.
                        views.setInt(TAB_BGS[i], "setImageAlpha", if (selected) 0x26 else 0)
                        views.setOnClickPendingIntent(TAB_SLOTS[i], setTab(context, appWidgetId, i, tab))
                    }

                    overflow && i == visible.size -> {
                        // 나머지 분류는 앱에서 — 마지막 칸을 `⋯` 안내로 쓴다.
                        views.setViewVisibility(TAB_SLOTS[i], View.VISIBLE)
                        views.setTextViewText(TAB_TEXTS[i], "⋯")
                        views.setTextViewTextSize(TAB_TEXTS[i], TypedValue.COMPLEX_UNIT_SP, tabSp)
                        views.setTextColor(TAB_TEXTS[i], look.sub())
                        views.setInt(TAB_BGS[i], "setImageAlpha", 0)
                        views.setOnClickPendingIntent(TAB_SLOTS[i], openApp(context))
                    }

                    else -> views.setViewVisibility(TAB_SLOTS[i], View.GONE)
                }
            }

            val twoRows = visible.size > TABS_PER_ROW || overflow
            views.setViewVisibility(R.id.widget_tabs_row2, if (twoRows) View.VISIBLE else View.GONE)
        }

        /** 머리 오른쪽 개수 — 전체는 `전체 12 · 📌 3`, 분류는 `업무 5 · 📌 1`. */
        private fun countText(
            all: List<Memo>,
            shown: List<Memo>,
            filter: MemoFilter,
            kinds: List<MemoKindDef>,
        ): String {
            if (all.isEmpty()) return ""
            val pinned = shown.count { it.pinned }
            val pin = if (pinned > 0) " · 📌 $pinned" else ""
            val kindId = filter.kindId ?: return "전체 ${all.size} · 📌 ${all.count { it.pinned }}"
            val name = kinds.firstOrNull { it.id == kindId }?.label ?: "기타"
            return "$name ${shown.size}$pin"
        }

        /** 그 탭에 보여 줄 메모가 없을 때의 안내(낮은 위젯은 한 줄로 짧게). */
        private fun emptyText(
            context: Context,
            kinds: List<MemoKindDef>,
            filter: MemoFilter,
            compact: Boolean,
        ): String {
            val kindId = filter.kindId ?: return context.getString(
                if (compact) R.string.widget_empty_short else R.string.widget_empty,
            )
            val name = kinds.firstOrNull { it.id == kindId }?.label ?: "기타"
            return context.getString(
                if (compact) R.string.widget_empty_kind_short else R.string.widget_empty_kind,
                name,
            )
        }

        /** 지금 위젯이 차지한 높이(dp) — 못 읽으면 0(계획 기본값 사용). */
        private fun heightDp(context: Context, appWidgetId: Int): Int {
            if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return 0
            val manager = AppWidgetManager.getInstance(context) ?: return 0
            val options = manager.getAppWidgetOptions(appWidgetId) ?: return 0
            return options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        }

        /** 이 위젯의 목록을 만들 [MemoWidgetService] 를 가리키는 어댑터 인텐트(위젯마다 다르다). */
        private fun adapter(context: Context, appWidgetId: Int): Intent =
            Intent(context, MemoWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                // 위젯마다 다른 Intent 로 인식되게 data 를 붙인다(같은 위젯이면 같은 어댑터).
                data = Uri.parse("memo-widget://list/$appWidgetId")
            }

        /**
         * 목록 줄 클릭 템플릿 — 줄을 누르면 메모관리 앱이 열린다.
         * 줄마다 fill-in intent 가 [EXTRA_MEMO_ID] 를 채운다.
         * Android 12+ 에서 fill-in 이 병합되려면 템플릿이 **mutable** 이어야 한다(FLAG_MUTABLE).
         */
        internal fun itemTemplate(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                REQUEST_ITEM_TEMPLATE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
        }

        private fun openApp(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(context, REQUEST_OPEN_APP, intent, flags())
        }

        private fun refresh(context: Context): PendingIntent {
            val intent = Intent(context, MemoWidgetProvider::class.java).apply {
                action = ACTION_REFRESH
                setPackage(context.packageName)
            }
            return PendingIntent.getBroadcast(context, REQUEST_REFRESH, intent, flags())
        }

        /** 탭마다 다른 requestCode — 위젯·탭 조합이 다르면 서로 덮어쓰지 않는다. */
        private fun setTab(
            context: Context,
            appWidgetId: Int,
            index: Int,
            filter: MemoFilter,
        ): PendingIntent {
            val intent = Intent(context, MemoWidgetProvider::class.java).apply {
                action = ACTION_SET_TAB
                setPackage(context.packageName)
                putExtra(EXTRA_APP_WIDGET_ID, appWidgetId)
                putExtra(EXTRA_FILTER, MemoFilter.store(filter))
            }
            val requestCode = 3000 + ((appWidgetId * 32 + index) and 0x0FFFFF)
            return PendingIntent.getBroadcast(context, requestCode, intent, flags())
        }

        private fun flags(): Int = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    }
}
