package com.couplediary.ourtwo.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.couplediary.ourtwo.MainActivity
import com.couplediary.ourtwo.R

/**
 * 홈 화면 **월간 달력 위젯** (v1.1.2).
 *
 * 웹앱의 일정 탭과 같은 모양을 홈 화면에 옮긴다.
 *  - 상단 `< 2026년 12월 > [오늘/6] + ↻` — 화살표·`+`·`↻` 는 배경 없는 아이콘,
 *    `오늘` 은 투명 바탕 + 테두리 두 줄 네모(일정관리 v1.2.11 과 같은 시안).
 *  - 분류 필터 칩 줄 — `전체` + 커플 분류, 한 줄을 넘으면 두 줄로 접는다.
 *  - 달력 — 오늘 칸 파스텔 강조, 여러 날 일정은 칸을 가로지르는 **둥근 막대**,
 *    하루 일정은 **색 칩**, 날짜 오른쪽에 **🩷/❤️ 하트**.
 *
 * 자료는 앱이 WebView 에서 읽어 [CouplePrefs] 에 밀어 준 사본을 쓴다(위젯은 WebView 를 열지 않는다).
 * 그래서 앱에서 일정을 고치면 브리지가 바로 다시 그리라고 방송하고,
 * `↻` 는 서버(`couple_state`)에서 최신 사본을 받아 와 다시 그린다([WidgetSync]).
 */
class MonthWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (id in appWidgetIds) {
            runCatching { appWidgetManager.updateAppWidget(id, buildViews(context, id)) }
                .onFailure { Log.w(TAG, "위젯을 그리지 못했어요(id=$id)", it) }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        // 크기가 바뀌면 칸 높이가 바뀌어 보여 줄 줄 수가 달라진다([WidgetLayoutMath]).
        runCatching { appWidgetManager.updateAppWidget(appWidgetId, buildViews(context, appWidgetId)) }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val prefs = CouplePrefs(context)
        for (id in appWidgetIds) prefs.removeWidget(id)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REFRESH -> {
                val pending = goAsync()
                val app = context.applicationContext
                // 서버에서 한 번만 받아 **월간·D-day 두 위젯**을 함께 다시 그린다.
                Thread {
                    WidgetRefresh.run(app)
                    pending.finish()
                }.apply { name = "couple-widget-sync"; isDaemon = true }.start()
                return
            }

            ACTION_SET_TAB -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
                if (id < 0 || id == AppWidgetManager.INVALID_APPWIDGET_ID) return
                val key = intent.getStringExtra(EXTRA_FILTER).orEmpty().ifEmpty { WidgetMonth.ALL }
                CouplePrefs(context).setFilter(id, key)
                redraw(context, id)
                return
            }

            ACTION_PREV, ACTION_NEXT -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
                if (id < 0 || id == AppWidgetManager.INVALID_APPWIDGET_ID) return
                val prefs = CouplePrefs(context)
                val shown = prefs.month(id)
                val (y, m) = WidgetDates.parseMonthKey(shown) ?: currentMonth()
                val delta = if (intent.action == ACTION_PREV) -1 else 1
                val (ny, nm) = WidgetDates.shiftMonth(y, m, delta)
                prefs.setMonth(id, ny, nm)
                redraw(context, id)
                return
            }

            ACTION_TODAY -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
                if (id < 0 || id == AppWidgetManager.INVALID_APPWIDGET_ID) return
                val (y, m) = currentMonth()
                CouplePrefs(context).setMonth(id, y, m)
                redraw(context, id)
                return
            }

            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED,
            -> {
                // 날이 바뀌면 오늘 강조·[오늘/날짜] 가 달라진다 — 앱을 열지 않아도 다시 그린다.
                updateAll(context.applicationContext)
                return
            }
        }
        super.onReceive(context, intent)
    }

    companion object {

        private const val TAG = "CoupleMonthWidget"

        const val ACTION_REFRESH = WidgetRefresh.ACTION_REFRESH
        const val ACTION_SET_TAB = "com.couplediary.ourtwo.action.WIDGET_SET_TAB"
        const val ACTION_PREV = "com.couplediary.ourtwo.action.WIDGET_PREV"
        const val ACTION_NEXT = "com.couplediary.ourtwo.action.WIDGET_NEXT"
        const val ACTION_TODAY = "com.couplediary.ourtwo.action.WIDGET_TODAY"
        const val EXTRA_FILTER = "com.couplediary.ourtwo.extra.WIDGET_FILTER"

        /** 위젯 루트의 좌우 여백(dp) — widget_month.xml 의 paddingStart 8 + paddingEnd 6. */
        private const val ROOT_SIDE_PADDING_DP = 14f

        private const val FALLBACK_WIDTH_DP = 250f
        private const val FALLBACK_HEIGHT_DP = 280f

        /** 날마다 거는 클릭 요청 번호의 시작(위젯 id 마다 1000 칸을 쓴다). */
        private const val REQ_DAY_BASE = 1
        private const val REQ_TAB_BASE = 100
        private const val REQ_PREV = 120
        private const val REQ_NEXT = 121
        private const val REQ_TODAY = 122
        private const val REQ_REFRESH = 123
        private const val REQ_ADD = 124
        private const val REQ_LABEL = 125

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(context.applicationContext, MonthWidgetProvider::class.java),
            )
            if (ids == null || ids.isEmpty()) return
            for (id in ids) {
                runCatching { manager.updateAppWidget(id, buildViews(context, id)) }
                    .onFailure { Log.w(TAG, "위젯을 다시 그리지 못했어요(id=$id)", it) }
            }
        }

        private fun redraw(context: Context, appWidgetId: Int) {
            val views = buildViews(context, appWidgetId)
            AppWidgetManager.getInstance(context)?.updateAppWidget(appWidgetId, views)
        }

        fun showSyncing(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(context.applicationContext, MonthWidgetProvider::class.java),
            ) ?: return
            for (id in ids) {
                runCatching {
                    val views = buildViews(context, id)
                    views.setTextViewText(R.id.month_label, context.getString(R.string.widget_syncing))
                    manager.updateAppWidget(id, views)
                }
            }
        }

        private fun currentMonth(): Pair<Int, Int> {
            val today = java.time.LocalDate.now()
            return today.year to today.monthValue
        }

        /** 글자 크기 한 벌(sp) — 위젯 설정의 4단계를 모든 글자에 곱한다. */
        private data class TypeScale(
            val header: Float,
            val nav: Float,
            val todayLabel: Float,
            val today: Float,
            val weekday: Float,
            val day: Float,
            val chip: Float,
            val more: Float,
            val tab: Float,
            val heart: Float,
            val span: Float,
        ) {
            companion object {
                /**
                 * 위젯 폭이 좁으면 연월 글자를 한 단계 줄여 `‹ 연월 ›` 이 한 줄에 남게 한다
                 * (일정관리 v1.2.11 의 MonthHeader 와 같은 방식).
                 */
                fun of(style: WidgetStyle, widthDp: Float = FALLBACK_WIDTH_DP): TypeScale {
                    val s = style.font.scale
                    val widthFactor = when {
                        widthDp < 230f -> 0.80f
                        widthDp < 290f -> 0.90f
                        else -> 1f
                    }
                    // 글자를 크게 고른 경우에도 `‹ 연월 ›` 이 한 줄에 남도록 조금 줄인다.
                    val headerFactor = if (s >= 1.15f) minOf(widthFactor, 0.88f) else widthFactor
                    // v1.1.5 — 위 1·2번째 줄(연월·분류 칩)이 날짜 격자에 비해 작아 보인다는 피드백으로
                    // 헤더·오늘 상자·칩 글자를 한 단계 키웠다(일정관리 위젯 치수에 맞춤).
                    return TypeScale(
                        header = 24f * s * headerFactor,
                        nav = 34f * s,
                        todayLabel = 8f * s,
                        today = 17f * s,
                        weekday = 11f * s,
                        day = 12.5f * s,
                        chip = 9.5f * s,
                        more = 9f * s,
                        tab = 12.5f * s,
                        heart = 7.2f * s,
                        span = 9.5f * s,
                    )
                }
            }
        }

        /** 위젯이 실제로 쓰는 폭·높이(dp) — 런처가 알려 주는 값을 쓰고, 없으면 기본값. */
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

        private fun backgroundRes(kind: WidgetBackgroundKind): Int = when (kind) {
            WidgetBackgroundKind.CLEAR -> R.drawable.widget_bg_clear
            WidgetBackgroundKind.LIGHT_HALF -> R.drawable.widget_bg_light_half
            WidgetBackgroundKind.DARK_HALF -> R.drawable.widget_bg_dark_half
            WidgetBackgroundKind.LIGHT_SOLID -> R.drawable.widget_bg_light_100
            WidgetBackgroundKind.DARK_SOLID -> R.drawable.widget_bg_dark_100
        }

        private fun sp(views: RemoteViews, id: Int, value: Float) {
            views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, value)
        }

        /**
         * 위젯 한 장을 그린다.
         * 같은 레이아웃의 RemoteViews 를 런처가 기존 뷰 위에 다시 적용하므로,
         * 숨김·색·글자를 **매번 모든 칸에** 보낸다(지난번 값이 남지 않게).
         */
        fun buildViews(context: Context, appWidgetId: Int): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_month)
            val prefs = CouplePrefs(context)
            val style = prefs.style()
            // 배경이 완전 투명 + 테마 `시스템` + 글자색 `자동` 이면 실제 바탕(=배경화면)의 밝기를 본다.
            // 폰이 라이트 모드여도 밤하늘 배경화면이면 흰 글자가 나와야 한다 — uiMode 는 마지막 폴백이다.
            val probe = if (
                style.transparency == WidgetTransparency.CLEAR &&
                style.theme == WidgetTheme.SYSTEM &&
                style.textColor == WidgetTextColor.AUTO
            ) {
                WidgetEnv.wallpaperProbe(context)
            } else {
                null
            }
            val palette = WidgetColors.resolve(
                style = style,
                systemDark = WidgetEnv.systemDark(context),
                wallpaperDark = probe?.dark,
            )
            Log.i(
                TAG,
                "월간 색: dark=${palette.dark} 투명도=${style.transparency.percent}% 테마=${style.theme.key} " +
                    "글자색=${style.textColor.key} 배경화면=${probe?.source ?: "-"}",
            )
            val (widthDp, heightDp) = widgetSize(context, appWidgetId)
            val type = TypeScale.of(style, widthDp)
            val dm = context.resources.displayMetrics
            val density = if (dm.density > 0f) dm.density else 1f
            // sp → px (기기 글자 크기 배율 포함). 비트맵 글자가 TextView 와 같은 크기로 보이게.
            val spPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, dm)
            val systemFontScale = context.resources.configuration.fontScale.takeIf { it > 0f } ?: 1f

            val snapshot = prefs.snapshot()
            val today = WidgetDates.today()
            val (thisYear, thisMonth) = currentMonth()
            val (year, month) = WidgetDates.parseMonthKey(prefs.month(appWidgetId)) ?: (thisYear to thisMonth)
            val filter = prefs.filter(appWidgetId)
            val cats = WidgetMonth.filterTabs(snapshot)
            // 좁은 위젯에서는 칩 글자에 이모지를 빼 한 줄에 더 많이 보이게 한다.
            val withEmoji = widthDp >= 290f
            val tabLayout = WidgetTabs.layout(cats, filter, withEmoji = withEmoji)

            val budget = WidgetLayoutMath.budget(
                heightDp = heightDp,
                weekCount = WidgetDates.weekCount(year, month),
                tabRows = tabLayout.rowCount,
                scale = style.font.scale,
                systemFontScale = systemFontScale,
            )
            val plan = WidgetMonth.build(
                snapshot = snapshot,
                year = year,
                month = month,
                today = today,
                filterCat = filter,
                maxSpans = budget.maxSpans,
                maxLines = budget.lines,
            )

            /* ── 바탕·상단 ─────────────────────────────────────────── */
            views.setInt(R.id.month_root, "setBackgroundResource", backgroundRes(palette.background(style)))
            views.setInt(R.id.month_prev, "setBackgroundColor", 0)
            views.setInt(R.id.month_next, "setBackgroundColor", 0)
            views.setInt(R.id.month_today, "setBackgroundColor", 0)
            views.setTextColor(R.id.month_label, palette.title)
            views.setTextViewText(R.id.month_label, plan.label)
            views.setTextColor(R.id.month_prev, palette.sub)
            views.setTextColor(R.id.month_next, palette.sub)
            views.setInt(R.id.month_today_box, "setColorFilter", palette.title)
            views.setTextColor(R.id.month_today_label, palette.title)
            views.setTextColor(R.id.month_today_text, palette.title)
            views.setTextViewText(R.id.month_today_text, java.time.LocalDate.now().dayOfMonth.toString())
            views.setInt(R.id.month_add_icon, "setColorFilter", palette.title)
            views.setInt(R.id.month_refresh, "setColorFilter", palette.sub)
            sp(views, R.id.month_label, type.header)
            sp(views, R.id.month_prev, type.nav)
            sp(views, R.id.month_next, type.nav)
            sp(views, R.id.month_today_label, type.todayLabel)
            sp(views, R.id.month_today_text, type.today)

            /* ── 분류 필터 칩 ──────────────────────────────────────── */
            val catColors = cats.associate { it.key to WidgetColors.categoryColor(it.color, palette.dark) }
            for ((rowIndex, row) in tabLayout.rows.withIndex()) {
                views.setViewVisibility(WidgetIds.TAB_ROWS[rowIndex], View.VISIBLE)
                for (slot in 0 until WidgetTabs.PER_ROW) {
                    val index = rowIndex * WidgetTabs.PER_ROW + slot
                    val container = WidgetIds.TABS[index]
                    val bg = WidgetIds.TAB_BG[index]
                    val label = WidgetIds.TAB_TEXT[index]
                    val tab = row.getOrNull(slot)
                    if (tab == null) {
                        views.setViewVisibility(container, View.GONE)
                        views.setTextViewText(label, "")
                        continue
                    }
                    views.setViewVisibility(container, View.VISIBLE)
                    views.setTextViewText(label, tab.label)
                    sp(views, label, type.tab)
                    // 선택된 칩 = 분류 색(불투명), 나머지 = 테마에 맞는 반투명 칩.
                    // 알파는 setImageAlpha 로 준다 — setColorFilter 는 원본 흰 도형의 알파를 유지해
                    // 반투명 색을 넣어도 불투명 흰 알약이 돼 버린다(v1.1.6 까지의 증상).
                    if (tab.selected) {
                        val fill = catColors[tab.key] ?: palette.accent
                        views.setInt(bg, "setColorFilter", fill)
                        views.setInt(bg, "setImageAlpha", 255)
                        views.setTextColor(label, WeekPainter.textOn(fill))
                    } else {
                        views.setInt(bg, "setColorFilter", WidgetColors.tabChipTone(palette.dark))
                        views.setInt(bg, "setImageAlpha", WidgetColors.tabChipAlpha(palette.dark))
                        views.setTextColor(label, palette.sub)
                    }
                    if (tab.more || tab.key.isEmpty()) {
                        views.setOnClickPendingIntent(container, openCalendar(context, appWidgetId))
                    } else {
                        views.setOnClickPendingIntent(container, tabIntent(context, appWidgetId, tab.key, index))
                    }
                }
            }
            if (tabLayout.rowCount < 2) {
                views.setViewVisibility(WidgetIds.TAB_ROWS[1], View.GONE)
                for (slot in WidgetTabs.PER_ROW until WidgetTabs.MAX_SLOTS) {
                    views.setViewVisibility(WidgetIds.TABS[slot], View.GONE)
                    views.setTextViewText(WidgetIds.TAB_TEXT[slot], "")
                }
            }

            /* ── 안내(자료가 아직 없을 때) ─────────────────────────── */
            if (snapshot == null || snapshot.isEmpty) {
                views.setViewVisibility(R.id.month_hint, View.VISIBLE)
                views.setTextColor(R.id.month_hint, palette.sub)
                sp(views, R.id.month_hint, 10.5f * style.font.scale)
            } else {
                views.setViewVisibility(R.id.month_hint, View.GONE)
            }

            /* ── 요일 ─────────────────────────────────────────────── */
            val weekdayLabels = listOf("일", "월", "화", "수", "목", "금", "토")
            for (i in 0 until 7) {
                views.setTextViewText(WidgetIds.WEEKDAY[i], weekdayLabels[i])
                views.setTextColor(
                    WidgetIds.WEEKDAY[i],
                    when (i) {
                        0 -> palette.sun
                        6 -> palette.sat
                        else -> palette.sub
                    },
                )
                sp(views, WidgetIds.WEEKDAY[i], type.weekday)
            }

            /* ── 달력 ─────────────────────────────────────────────── */
            val metrics = WeekPainter.Metrics(
                widthPx = ((widthDp - ROOT_SIDE_PADDING_DP) * density).toInt(),
                heartsLinePx = WidgetLayoutMath.HEARTS_LINE_DP * style.font.scale * density,
                lanePx = WidgetLayoutMath.LANE_DP * style.font.scale * density,
                heartTextPx = type.heart * spPx,
                spanTextPx = type.span * spPx,
                density = density,
                densityDpi = dm.densityDpi,
            )
            val cellWidthDp = (widthDp - ROOT_SIDE_PADDING_DP) / 7f
            val catColorOf: (String) -> Int = { key -> catColors[key] ?: palette.accent }

            for (w in 0 until WidgetIds.WEEKS) {
                val week = plan.weeks.getOrNull(w)
                views.setViewVisibility(WidgetIds.WEEKS_ID[w], if (week == null) View.GONE else View.VISIBLE)
                if (week == null) {
                    for (d in 0 until 7) {
                        val idx = w * 7 + d
                        views.setTextViewText(WidgetIds.DAYS[idx], "")
                        for (slot in 0 until WidgetIds.CHIPS) {
                            views.setViewVisibility(WidgetIds.CHIP[slot][idx], View.GONE)
                            views.setTextViewText(WidgetIds.CHIP_TEXT[slot][idx], "")
                        }
                        views.setViewVisibility(WidgetIds.MORE[idx], View.GONE)
                        views.setTextViewText(WidgetIds.MORE[idx], "")
                    }
                    views.setViewVisibility(WidgetIds.WEEK_BG[w], View.GONE)
                    views.setViewVisibility(WidgetIds.SPAN_IMAGE[w], View.GONE)
                    continue
                }

                // 오늘 칸 파스텔 배경 — 글자가 없어 칸 높이에 맞춰 늘려도 된다.
                val bg: Bitmap? = WeekPainter.background(
                    week = week,
                    heightPx = (budget.rowHeightDp * density).toInt(),
                    fill = palette.todayFill,
                    metrics = metrics,
                )
                if (bg == null) {
                    views.setViewVisibility(WidgetIds.WEEK_BG[w], View.GONE)
                } else {
                    views.setImageViewBitmap(WidgetIds.WEEK_BG[w], bg)
                    views.setViewVisibility(WidgetIds.WEEK_BG[w], View.VISIBLE)
                }

                // 하트 줄 + 여러 날 일정 막대 — 한 주 폭 비트맵.
                val strip = WeekPainter.strip(
                    week = week,
                    metrics = metrics,
                    palette = palette,
                    colorOf = catColorOf,
                )
                if (strip == null) {
                    views.setViewVisibility(WidgetIds.SPAN_ROW[w], View.GONE)
                    views.setViewVisibility(WidgetIds.SPAN_IMAGE[w], View.GONE)
                } else {
                    views.setViewVisibility(WidgetIds.SPAN_ROW[w], View.VISIBLE)
                    views.setViewVisibility(WidgetIds.SPAN_IMAGE[w], View.VISIBLE)
                    views.setImageViewBitmap(WidgetIds.SPAN_IMAGE[w], strip)
                }

                for (d in 0 until 7) {
                    val idx = w * 7 + d
                    val day = week.days[d]
                    views.setTextViewText(WidgetIds.DAYS[idx], day.dayOfMonth.toString())
                    views.setTextColor(
                        WidgetIds.DAYS[idx],
                        when {
                            day.isToday -> palette.todayText
                            !day.inMonth -> palette.out
                            day.dow == 0 -> palette.sun
                            day.dow == 6 -> palette.sat
                            else -> palette.text
                        },
                    )
                    // 오늘 숫자만 살짝 굵게(다른 칸은 반드시 0 으로 되돌린다).
                    views.setInt(WidgetIds.DAYS[idx], "setPaintFlags", if (day.isToday) Paint.FAKE_BOLD_TEXT_FLAG else 0)
                    sp(views, WidgetIds.DAYS[idx], type.day)

                    val dayIntent = openDay(context, appWidgetId, day.key, idx)
                    views.setOnClickPendingIntent(WidgetIds.DAYS[idx], dayIntent)
                    views.setOnClickPendingIntent(WidgetIds.CELLS_ID[idx], dayIntent)
                    views.setOnClickPendingIntent(WidgetIds.HITS[idx], dayIntent)

                    for (slot in 0 until WidgetIds.CHIPS) {
                        val chip = day.chips.getOrNull(slot)
                        val container = WidgetIds.CHIP[slot][idx]
                        if (chip == null) {
                            views.setViewVisibility(container, View.GONE)
                            views.setTextViewText(WidgetIds.CHIP_TEXT[slot][idx], "")
                            continue
                        }
                        views.setViewVisibility(container, View.VISIBLE)
                        views.setTextViewText(WidgetIds.CHIP_TEXT[slot][idx], chip.title)
                        // 이번 달 밖(앞뒤 달)의 일정은 흐리게 — 앱 달력과 같은 인상.
                        views.setTextColor(
                            WidgetIds.CHIP_TEXT[slot][idx],
                            if (day.inMonth) palette.text else palette.out,
                        )
                        sp(views, WidgetIds.CHIP_TEXT[slot][idx], type.chip)
                        val fill = WidgetColors.chipFill(catColorOf(chip.cat), palette.dark)
                        views.setInt(WidgetIds.CHIP_BG[slot][idx], "setColorFilter", fill)
                        views.setOnClickPendingIntent(container, dayIntent)
                        views.setOnClickPendingIntent(WidgetIds.CHIP_TEXT[slot][idx], dayIntent)
                    }

                    if (day.more > 0) {
                        views.setViewVisibility(WidgetIds.MORE[idx], View.VISIBLE)
                        views.setTextViewText(WidgetIds.MORE[idx], "+" + day.more)
                        views.setTextColor(WidgetIds.MORE[idx], palette.sub)
                        sp(views, WidgetIds.MORE[idx], type.more)
                        views.setOnClickPendingIntent(WidgetIds.MORE[idx], dayIntent)
                    } else {
                        views.setViewVisibility(WidgetIds.MORE[idx], View.GONE)
                        views.setTextViewText(WidgetIds.MORE[idx], "")
                    }
                }
            }

            /* ── 누르는 곳 ─────────────────────────────────────────── */
            views.setOnClickPendingIntent(R.id.month_prev, actionIntent(context, appWidgetId, ACTION_PREV, REQ_PREV))
            views.setOnClickPendingIntent(R.id.month_next, actionIntent(context, appWidgetId, ACTION_NEXT, REQ_NEXT))
            views.setOnClickPendingIntent(R.id.month_today, actionIntent(context, appWidgetId, ACTION_TODAY, REQ_TODAY))
            views.setOnClickPendingIntent(R.id.month_refresh, actionIntent(context, appWidgetId, ACTION_REFRESH, REQ_REFRESH))
            views.setOnClickPendingIntent(R.id.month_add, openAdd(context, appWidgetId))
            views.setOnClickPendingIntent(R.id.month_label, openCalendar(context, appWidgetId))
            return views
        }

        /* --------------------------------------------------------- 인텐트 */

        private fun flags(): Int = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        private fun requestCode(appWidgetId: Int, code: Int): Int = appWidgetId * 1000 + code

        private fun actionIntent(context: Context, appWidgetId: Int, action: String, code: Int): PendingIntent {
            val intent = Intent(context, MonthWidgetProvider::class.java).apply {
                this.action = action
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            return PendingIntent.getBroadcast(context, requestCode(appWidgetId, code), intent, flags())
        }

        private fun tabIntent(context: Context, appWidgetId: Int, key: String, index: Int): PendingIntent {
            val intent = Intent(context, MonthWidgetProvider::class.java).apply {
                action = ACTION_SET_TAB
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                putExtra(EXTRA_FILTER, key)
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode(appWidgetId, REQ_TAB_BASE + index),
                intent,
                flags(),
            )
        }

        /** 날짜 칸 — 앱을 열어 일정 탭의 그 날짜로 이동한다. */
        private fun openDay(context: Context, appWidgetId: Int, dateKey: String, index: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(MainActivity.EXTRA_WIDGET_DAY, dateKey)
            }
            return PendingIntent.getActivity(
                context,
                requestCode(appWidgetId, REQ_DAY_BASE + index),
                intent,
                flags(),
            )
        }

        /** `+` — 앱의 새 일정 추가 시트를 바로 연다. */
        private fun openAdd(context: Context, appWidgetId: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(MainActivity.EXTRA_WIDGET_ADD, 1)
            }
            return PendingIntent.getActivity(context, requestCode(appWidgetId, REQ_ADD), intent, flags())
        }

        /** 연월 글자 — 앱의 일정 탭을 연다. */
        private fun openCalendar(context: Context, appWidgetId: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(MainActivity.EXTRA_WIDGET_CALENDAR, 1)
            }
            return PendingIntent.getActivity(context, requestCode(appWidgetId, REQ_LABEL), intent, flags())
        }
    }
}
