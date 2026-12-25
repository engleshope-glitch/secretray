package com.couplediary.ddaywidget.widget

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
import com.couplediary.ddaywidget.AppLinks
import com.couplediary.ddaywidget.R

/**
 * 홈 화면 **D-day 위젯** (v1.1.4).
 *
 * 앱 위쪽의 `우리의 D-DAY` 와 같은 값을 홈 화면에 옮긴다.
 *  - 기본 크기: **핀 고정한 D-day**(없으면 가장 가까운 D-day) 하나를 크게 —
 *    이모지 · 제목 · `D-23`/`D-DAY`/`D+700` · 날짜.
 *  - 위젯을 키우면 2~3개까지 목록으로 붙는다([WidgetDdayPlan.maxItems]).
 *  - **`1×1` 초소형**([WidgetDdayPlan.layout] = TINY): 머리(`우리의 D-DAY`·`↻`)·날짜·목록·여백을
 *    모두 숨기고 **짧은 제목 + 큰 숫자**만 한 칸 가운데에 맞춰 그린다.
 *  - D-day 가 0개면 안내, 앱을 아직 열지 않았으면 안내만.
 *  - 누르면 웹앱(`우리 둘`)이 기본 브라우저에서 열린다. `↻` 는 서버(`couple_state`)에서 받아 두 위젯을 다시 그린다.
 *
 * 자료는 월간 위젯과 **같은 사본**([CouplePrefs.snapshot])을 쓴다. 그래서 앱에서 D-day 를
 * 추가·수정·삭제하면 브리지가 밀어 준 사본이 바뀌고, 두 위젯이 함께 다시 그려진다.
 */
class DdayWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (id in appWidgetIds) {
            runCatching { appWidgetManager.updateAppWidget(id, buildViews(context, id)) }
                .onFailure { Log.w(TAG, "D-day 위젯을 그리지 못했어요(id=$id)", it) }
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        // v1.1.19 — 홈 화면에서 지운 위젯의 `고른 D-day` 기억을 함께 지운다.
        val prefs = CouplePrefs(context.applicationContext)
        for (id in appWidgetIds) prefs.removeDdayPick(id)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        // 크기를 바꾸면(크기 조절 가능) 이 위젯의 새 가로·세로 dp로 **배치·글자 크기·정렬·패딩을 다시 계산**한다.
        //   1×1 · 2×1 → 한 칸에 맞춘 세로 중앙 정렬(제목 + 숫자)
        //   3×1 · 4×1 → 가로 균형 정렬(왼쪽 제목·날짜, 오른쪽 큰 숫자)
        //   4×2 이상 → 카드형 + 키우는 만큼 글자·여백을 비례 확대, 4×3~ 목록 2~3개
        runCatching {
            val updated = buildViews(context, appWidgetId)
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager?.getAppWidgetIds(ComponentName(context.applicationContext, DdayWidgetProvider::class.java))
            if (ids != null && ids.size > 1) {
                // 같은 크기의 다른 위젯도 함께 맞춘다(런처가 옵션을 하나씩 보내므로).
                for (id in ids) {
                    if (id == appWidgetId) appWidgetManager.updateAppWidget(id, updated)
                    else runCatching { appWidgetManager.updateAppWidget(id, buildViews(context, id)) }
                }
            } else {
                appWidgetManager.updateAppWidget(appWidgetId, updated)
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            WidgetRefresh.ACTION_REFRESH -> {
                val pending = goAsync()
                val app = context.applicationContext
                Thread {
                    WidgetRefresh.run(app)
                    pending.finish()
                }.apply { name = "couple-dday-widget-sync"; isDaemon = true }.start()
                return
            }

            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED,
            -> {
                // 날이 바뀌면 D-22 → D-21 처럼 숫자가 달라진다 — 앱을 열지 않아도 다시 그린다.
                updateAll(context.applicationContext)
                return
            }
        }
        super.onReceive(context, intent)
    }

    companion object {

        private const val TAG = "CoupleDdayWidget"

        private const val FALLBACK_WIDTH_DP = 250f
        private const val FALLBACK_HEIGHT_DP = 130f

        /** 위젯을 눌러 앱을 열 때 쓰는 요청 번호(위젯 id 마다 1000 칸). */
        private const val REQ_OPEN = 1
        private const val REQ_REFRESH = 2

        private val ROWS = intArrayOf(R.id.dday_row_1, R.id.dday_row_2)
        private val ROW_EMOJI = intArrayOf(R.id.dday_row_emoji_1, R.id.dday_row_emoji_2)
        private val ROW_TITLE = intArrayOf(R.id.dday_row_title_1, R.id.dday_row_title_2)
        private val ROW_DATE = intArrayOf(R.id.dday_row_date_1, R.id.dday_row_date_2)
        private val ROW_COUNT = intArrayOf(R.id.dday_row_count_1, R.id.dday_row_count_2)

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(context.applicationContext, DdayWidgetProvider::class.java),
            )
            if (ids == null || ids.isEmpty()) return
            for (id in ids) {
                runCatching { manager.updateAppWidget(id, buildViews(context, id)) }
                    .onFailure { Log.w(TAG, "D-day 위젯을 다시 그리지 못했어요(id=$id)", it) }
            }
        }

        /** `↻` 를 누른 직후 — 제목 줄을 "동기화 중…" 으로 바꿔 준다. */
        fun showSyncing(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(context.applicationContext, DdayWidgetProvider::class.java),
            ) ?: return
            for (id in ids) {
                runCatching {
                    val views = buildViews(context, id)
                    val syncing = context.getString(R.string.widget_syncing)
                    val (w, h) = widgetSize(context, id)
                    // 레이아웃마다 제목 줄 id 가 다르다(가로 배치 wide_title · 세로 카드 dday_title).
                    if (WidgetDdayPlan.isWide(w, h)) views.setTextViewText(R.id.wide_title, syncing)
                    else views.setTextViewText(R.id.dday_title, syncing)
                    manager.updateAppWidget(id, views)
                }
            }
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

        private fun backgroundRes(kind: DdayBackgroundKind): Int = when (kind) {
            DdayBackgroundKind.CLEAR -> R.drawable.widget_bg_clear
            DdayBackgroundKind.PASTEL_LIGHT_SOLID -> R.drawable.widget_dday_bg_pastel_light_100
            DdayBackgroundKind.PASTEL_LIGHT_HALF -> R.drawable.widget_dday_bg_pastel_light_half
            DdayBackgroundKind.PASTEL_DARK_SOLID -> R.drawable.widget_dday_bg_pastel_dark_100
            DdayBackgroundKind.PASTEL_DARK_HALF -> R.drawable.widget_dday_bg_pastel_dark_half
            DdayBackgroundKind.LIGHT_SOLID -> R.drawable.widget_bg_light_100
            DdayBackgroundKind.LIGHT_HALF -> R.drawable.widget_bg_light_half
            DdayBackgroundKind.DARK_SOLID -> R.drawable.widget_bg_dark_100
            DdayBackgroundKind.DARK_HALF -> R.drawable.widget_bg_dark_half
        }

        private fun sp(views: RemoteViews, id: Int, value: Float) {
            views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, value)
        }

        /** 0..1 알파 → `setImageAlpha` 가 받는 0..255. */
        private fun alphaOf(value: Float): Int = (value.coerceIn(0f, 1f) * 255f + 0.5f).toInt()

        /** dp → 물리 px (RemoteViews 여백은 px 로 준다). */
        private fun dp(context: Context, value: Float): Int =
            (value * context.resources.displayMetrics.density + 0.5f).toInt()

        /**
         * 위젯 여백 — 크기(dp)에 따라 비례해서 늘었다 줄었다 한다(크기 조절 대응).
         *  - 초소형(1×1·2×1): 한 칸을 아끼려고 사방 여백 3dp 안팎, `D-22` 알약 안쪽 2dp.
         *  - 기본(4×2, 250×130dp 기준): 12/8dp.
         *  - 키운 위젯(4×3·4×4): 가로·세로를 0.8~1.5배·0.8~1.7배로 늘려 여유 있는 여백을 준다.
         */
        private fun setPaddings(context: Context, views: RemoteViews, tiny: Boolean, widthDp: Float, heightDp: Float) {
            if (tiny) {
                val side = dp(context, 3f)
                val vert = dp(context, 2f)
                views.setViewPadding(R.id.dday_root, side, vert, side, vert)
                views.setViewPadding(R.id.dday_hero, 0, 0, 0, 0)
                views.setViewPadding(R.id.dday_hero_body, side, 0, side, 0)
                views.setViewPadding(R.id.dday_hero_count, dp(context, 2f), 0, dp(context, 2f), 0)
            } else {
                val hScale = (widthDp / 250f).coerceIn(0.8f, 1.5f)
                val vScale = (heightDp / 130f).coerceIn(0.8f, 1.7f)
                val h = dp(context, 12f * hScale)
                val v = dp(context, 8f * vScale)
                views.setViewPadding(R.id.dday_root, h, v, h, v)
                views.setViewPadding(R.id.dday_hero, 0, dp(context, 4f * vScale), 0, 0)
                views.setViewPadding(
                    R.id.dday_hero_body,
                    dp(context, 10f * hScale), dp(context, 6f * vScale),
                    dp(context, 10f * hScale), dp(context, 6f * vScale),
                )
                views.setViewPadding(R.id.dday_hero_count, dp(context, 12f), dp(context, 1f), dp(context, 12f), dp(context, 2f))
            }
        }

        /** 글자 크기 한 벌(sp) — 위젯 설정 4단계를 모든 글자에 곱하고, 좁고 낮으면 줄인다. */
        private data class DdayType(            val header: Float,
            val heroEmoji: Float,
            val heroTitle: Float,
            val heroCount: Float,
            val heroDate: Float,
            val rowEmoji: Float,
            val rowTitle: Float,
            val rowDate: Float,
            val rowCount: Float,
            val empty: Float,
            /** 초소형에서 이모지를 함께 그리는가 — 폭이 모자라면 false. */
            val showEmoji: Boolean = true,
            /** 좁은 1×1 — 이모지를 제목 글자 안에 넣는다(별도 이모지 뷰는 숨김). */
            val inlineEmoji: Boolean = false,
        ) {
            companion object {
                /**
                 * @param titleScale 제목·보조·목록 글자 배율 — `DdayStyle.titleFont.scale` (v1.0.2).
                 * @param countScale D-day 숫자(`D-22`) 글자 배율 — `DdayStyle.countFont.scale` (v1.0.2).
                 *   따로 주지 않으면 [titleScale] 을 쓴다(예전 단일 글자 크기 호환).
                 */
                fun of(
                    titleScale: Float,
                    countScale: Float = titleScale,
                    widthDp: Float,
                    heightDp: Float,
                    tiny: Boolean = false,
                    /** 초소형에서 그릴 숫자 글자 수(`D-22` 4, `D-DAY` 5, `D+2459` 6) — 폭을 나눠 크기를 정한다. */
                    countChars: Int = 5,
                    /** 초소형에서 제목 앞에 붙일 이모지까지 고려하려면 제목이 필요하다. */
                    label: String = "",
                ): DdayType {
                    if (tiny) {
                        // `1×1` — 제목과 숫자만 남기므로 머리·날짜·목록 글자는 쓰지 않는다.
                        // 글자 크기를 올렸어도 한 칸을 넘지 않게 1.15× 까지만 반영한다.
                        val titleCap = minOf(titleScale, 1.15f)
                        val countCap = minOf(countScale, 1.15f)
                        val room = (widthDp - 10f).coerceAtLeast(20f)
                        // 제목·이모지 폭 계산은 순수 함수에 둔다(단위 테스트로 고정) — 제목 크기 배율.
                        val fit = WidgetDdayPlan.tinyFit(label, widthDp, titleScale)
                        // `D+2459`(6자)까지 잘리지 않도록 그 숫자의 글자 수로 폭을 나눠 크기를 정한다 — 숫자 크기 배율.
                        val countFit = (room / (countChars.coerceIn(4, 7) * 0.58f)).coerceAtLeast(9f)
                        // 높이도 본다 — 제목 한 줄을 빼고 남는 높이의 0.62배까지만 키운다(칸이 낮아도 안 잘리게).
                        val fitHeight = ((heightDp - 16f) * 0.62f).coerceAtLeast(8f)
                        return DdayType(
                            header = 0f,
                            heroEmoji = fit.emojiSp,
                            heroTitle = fit.titleSp,
                            heroCount = minOf((if (widthDp < 70f) 16f else 20f) * countCap, countFit, fitHeight),
                            heroDate = 0f,
                            rowEmoji = 0f,
                            rowTitle = 0f,
                            rowDate = 0f,
                            rowCount = 0f,
                            empty = (if (widthDp < 70f) 8f else 9f) * titleCap,
                            showEmoji = fit.showEmoji,
                            inlineEmoji = fit.inlineEmoji,
                        )
                    }
                    // 2칸 높이(기본)는 큰 숫자가 잘리지 않도록 한 단계 줄이고,
                    // 위젯을 키우면(4×3 ≈ 190dp~ · 4×4 ≈ 240dp~) 글자도 비례해서 키운다(최대 1.35배).
                    val compact = heightDp < 150f
                    val narrow = widthDp < 200f
                    val boost = when {
                        heightDp >= 300f -> 1.35f
                        heightDp >= 240f -> 1.22f
                        heightDp >= 190f -> 1.10f
                        else -> 1.0f
                    }
                    // v1.0.2 — 숫자는 countFont, 제목·보조·목록은 titleFont 배율을 따로 쓴다.
                    val countK = countScale * boost
                    val titleK = titleScale * boost
                    // `D+2459`(6자)까지 가로로 잘리지 않게 글자 수로 폭을 나눈 상한(이모지·여백 자리 포함).
                    val countCap = ((widthDp - 56f) / (countChars.coerceIn(4, 7) * 0.60f)).coerceAtLeast(16f)
                    return DdayType(
                        header = 9.5f * titleK,
                        heroEmoji = (if (compact) 18f else 20f) * titleK,
                        heroTitle = (if (compact) 14f else 15f) * titleK,
                        heroCount = minOf((if (compact) 26f else 32f) * countK, countCap),
                        heroDate = (if (compact) 10f else 11f) * titleK,
                        rowEmoji = (if (narrow) 12f else 14f) * titleK,
                        rowTitle = (if (narrow) 11f else 12f) * titleK,
                        rowDate = (if (narrow) 8f else 8.5f) * titleK,
                        rowCount = minOf((if (narrow) 12.5f else 14f) * titleK, countCap * 0.62f),
                        empty = 11.5f * titleK,
                    )
                }
            }
        }

        /**
         * **가로 균형 배치** — 넓고 낮은 3×1 · 4×1 위젯.
         *
         * 한 줄에 왼쪽(이모지 + 제목·날짜)과 오른쪽(큰 `D-22`)을 놓아 가로 공간을 고루 쓴다.
         * 높이에 맞춰 숫자 크기를 키우고, 폭·숫자 글자 수로 상한을 둬 잘리지 않게 한다.
         * 날짜 줄은 높이가 46dp 이상일 때만 보여 준다(1칸 높이에서 제목·숫자가 밀리지 않게).
         */
        private fun buildWideViews(
            context: Context,
            appWidgetId: Int,
            style: DdayStyle,
            palette: DdayPalette,
            plan: DdayPlan,
            widthDp: Float,
            heightDp: Float,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_dday_wide)
            views.setInt(R.id.wide_root, "setBackgroundResource", backgroundRes(palette.background(style)))
            val hero = plan.items.firstOrNull()
            val countChars = hero?.count?.length ?: 5
            // v1.0.2 — 숫자는 `countFont`, 제목·날짜·이모지는 `titleFont` 배율을 따로 적용한다.
            // 숫자는 높이의 0.5배 안팎, 폭의 42%를 넘지 않게(왼쪽 제목과 겹치지 않게).
            val countCap = minOf(style.countFont.scale, 1.15f)
            val countByWidth = (widthDp * 0.42f) / (countChars.coerceIn(4, 7) * 0.62f)
            val countSp = minOf((heightDp * 0.50f).coerceIn(15f, 30f) * countCap, countByWidth).coerceAtLeast(13f)
            // 제목은 높이의 0.29배 안팎에 `titleFont` 배율을 곱하되, 라벨 글자 폭·최대 26sp 로 상한을 둔다.
            val titleBase = (heightDp * 0.29f).coerceIn(10f, 18f)
            val labelEm = WidgetDdayPlan.textEm(hero?.label.orEmpty()).coerceAtLeast(2f)
            val titleByWidth = (widthDp * 0.55f) / (labelEm * 0.9f)
            val titleSp = minOf(titleBase * style.titleFont.scale, titleByWidth, 26f).coerceAtLeast(8f)
            val emojiSp = titleSp * 1.15f
            val dateSp = (titleSp * 0.64f).coerceIn(7.5f, 11.5f)
            val padH = dp(context, if (widthDp >= 300f) 14f else 10f)
            val padV = dp(context, (heightDp * 0.10f).coerceIn(3f, 10f))
            views.setViewPadding(R.id.wide_root, padH, padV, padH, padV)

            val hint = when {
                !plan.hasData -> context.getString(R.string.widget_dday_hint_wide)
                plan.empty -> context.getString(R.string.widget_dday_empty)
                else -> null
            }
            if (hero == null || hint != null) {
                views.setViewVisibility(R.id.wide_emoji, View.GONE)
                views.setViewVisibility(R.id.wide_count, View.GONE)
                views.setTextViewText(R.id.wide_title, hint.orEmpty())
                views.setTextColor(R.id.wide_title, palette.base.sub)
                sp(views, R.id.wide_title, titleSp)
                views.setInt(R.id.wide_title, "setGravity", android.view.Gravity.CENTER_VERTICAL or android.view.Gravity.START)
                views.setViewVisibility(R.id.wide_date, View.GONE)
            } else {
                views.setViewVisibility(R.id.wide_emoji, View.VISIBLE)
                views.setTextViewText(R.id.wide_emoji, hero.emoji)
                sp(views, R.id.wide_emoji, emojiSp)
                views.setTextViewText(R.id.wide_title, hero.label + if (hero.pinned) " 📌" else "")
                views.setTextColor(R.id.wide_title, palette.base.title)
                sp(views, R.id.wide_title, titleSp)
                views.setViewVisibility(R.id.wide_date, if (heightDp >= 46f) View.VISIBLE else View.GONE)
                views.setTextViewText(R.id.wide_date, if (heightDp >= 46f) dateLine(hero) else "")
                views.setTextColor(R.id.wide_date, palette.base.sub)
                sp(views, R.id.wide_date, dateSp)
                views.setViewVisibility(R.id.wide_count, View.VISIBLE)
                views.setTextViewText(R.id.wide_count, hero.count)
                views.setTextColor(R.id.wide_count, DdayColors.countColor(hero.tone, palette))
                sp(views, R.id.wide_count, countSp)
            }
            val open = openDday(context, appWidgetId)
            views.setOnClickPendingIntent(R.id.wide_root, open)
            views.setOnClickPendingIntent(R.id.wide_emoji, open)
            views.setOnClickPendingIntent(R.id.wide_title, open)
            views.setOnClickPendingIntent(R.id.wide_date, open)
            views.setOnClickPendingIntent(R.id.wide_count, open)
            return views
        }

        /**
         * 위젯 한 장을 그린다(세로 카드형: 4×2 ~ 4×4, 1×1·2×1 초소형 포함).
         * 월간 위젯과 같이 **매번 모든 칸에** 값·색·보임 여부를 보낸다(런처가 기존 뷰 위에 다시 적용하므로).
         */
        fun buildViews(context: Context, appWidgetId: Int): RemoteViews {
            val prefs = CouplePrefs(context)
            val style = prefs.ddayStyle()
            // 배경이 완전 투명 + 테마 `시스템` + 글자색 `자동` 이면 실제 바탕(=배경화면)의 밝기를 본다.
            // 폰이 라이트 모드여도 어두운 배경화면이면 흰 글자가 나와야 한다 — uiMode 는 마지막 폴백이다.
            val probe = if (
                style.transparency == WidgetTransparency.CLEAR &&
                style.theme == WidgetTheme.SYSTEM &&
                style.textColor == WidgetTextColor.AUTO
            ) {
                WidgetEnv.wallpaperProbe(context)
            } else {
                null
            }
            val palette = DdayColors.resolve(
                style = style,
                systemDark = WidgetEnv.systemDark(context),
                wallpaperDark = probe?.dark,
            )
            val (widthDp, heightDp) = widgetSize(context, appWidgetId)
            // `1×1` 초소형이면 머리·날짜·목록·여백을 숨기고 제목 + 숫자만 그린다.
            val layout = WidgetDdayPlan.layout(widthDp, heightDp)
            val tiny = layout == DdayLayout.TINY
            val plan = WidgetDdayPlan.items(
                snapshot = prefs.snapshot(),
                today = WidgetDates.today(),
                // 이 위젯을 놓을 때 고른 D-day → 없으면 앱 설정의 `표시할 D-day` → 자동.
                pick = prefs.ddayPick(appWidgetId) ?: style.pick,
                // 목록 줄 높이는 제목 글자 크기를 따른다(v1.0.2 — 숫자·제목 크기 분리).
                max = if (tiny) 1 else WidgetDdayPlan.maxItems(widthDp, heightDp, style.titleFont.scale),
            )
            // 넓고 낮은 3×1 · 4×1 — 한 줄에 제목(왼쪽)과 숫자(오른쪽)를 가로 균형으로 놓는 전용 레이아웃.
            if (WidgetDdayPlan.isWide(widthDp, heightDp)) {
                return buildWideViews(context, appWidgetId, style, palette, plan, widthDp, heightDp)
            }
            val views = RemoteViews(context.packageName, R.layout.widget_dday)
            // 숫자(D-22)는 `countFont`, 제목·보조·목록은 `titleFont` 배율을 따로 적용한다(v1.0.2).
            // 숫자 글자 수까지 보고 크기를 정한다(`D-22` 4자 ~ `D+2459` 6자).
            val type = DdayType.of(
                titleScale = style.titleFont.scale,
                countScale = style.countFont.scale,
                widthDp = widthDp,
                heightDp = heightDp,
                tiny = tiny,
                countChars = plan.items.firstOrNull()?.count?.length ?: 5,
                label = plan.items.firstOrNull()?.label.orEmpty(),
            )

            /* ── 바탕 · 상단 ─────────────────────────────────────────── */
            views.setInt(R.id.dday_root, "setBackgroundResource", backgroundRes(palette.background(style)))
            views.setTextColor(R.id.dday_title, palette.base.sub)
            views.setTextViewText(R.id.dday_title, context.getString(R.string.widget_dday_header))
            sp(views, R.id.dday_title, type.header)
            views.setInt(R.id.dday_refresh, "setColorFilter", palette.base.sub)
            // 초소형은 머리(`우리의 D-DAY` + `↻`)를 통째로 숨겨 한 칸을 아낀다(누르면 앱이 열린다).
            views.setViewVisibility(R.id.dday_header, if (tiny) View.GONE else View.VISIBLE)
            setPaddings(context, views, tiny, widthDp, heightDp)

            /* ── 안내(사본이 없거나 D-day 가 0개) ──────────────────── */
            val hint = when {
                !plan.hasData -> context.getString(if (tiny) R.string.widget_dday_hint_tiny else R.string.widget_dday_hint)
                plan.empty -> context.getString(if (tiny) R.string.widget_dday_empty_tiny else R.string.widget_dday_empty)
                else -> null
            }
            if (hint != null) {
                views.setViewVisibility(R.id.dday_empty, View.VISIBLE)
                views.setTextViewText(R.id.dday_empty, hint)
                views.setTextColor(R.id.dday_empty, palette.base.sub)
                sp(views, R.id.dday_empty, type.empty)
            } else {
                views.setViewVisibility(R.id.dday_empty, View.GONE)
                views.setTextViewText(R.id.dday_empty, "")
            }

            /* ── 크게 보여 주는 D-day ──────────────────────────────── */
            val hero = plan.items.firstOrNull()
            if (hero == null) {
                views.setViewVisibility(R.id.dday_hero, View.GONE)
                clearHero(views)
            } else {
                views.setViewVisibility(R.id.dday_hero, View.VISIBLE)
                /* 카드(파스텔/심플)와 `D-22` 알약 — 색은 테마 톤, 투명도는 drawable alpha 로 준다.
                   배경 투명도 0%(완전 투명)면 둘 다 그리지 않아 글자가 배경화면 위에 바로 얹힌다. */
                views.setInt(R.id.dday_hero_bg, "setColorFilter", palette.heroTone)
                views.setInt(R.id.dday_hero_bg, "setImageAlpha", alphaOf(palette.heroAlpha))
                views.setViewVisibility(R.id.dday_hero_bg, if (palette.drawsHero) View.VISIBLE else View.GONE)
                views.setInt(R.id.dday_hero_pill, "setColorFilter", palette.pillTone)
                views.setInt(R.id.dday_hero_pill, "setImageAlpha", alphaOf(palette.pillAlpha))
                views.setViewVisibility(R.id.dday_hero_pill, if (palette.drawsPill) View.VISIBLE else View.GONE)
                views.setTextViewText(R.id.dday_hero_emoji, hero.emoji)
                // 좁은 1×1 은 이모지를 **제목 글자 안**에 넣어(`🩷 사귄 날`) 별도 뷰를 숨긴다 —
                // 예전에는 90dp 미만이면 이모지를 통째로 숨겨 하트가 사라졌다(v1.1.7).
                // v1.1.18 — 제목 안에 넣었을 때 옆 이모지 뷰를 숨기지 않아 아이콘이 두 번 나오던 것을 고쳤다.
                views.setViewVisibility(
                    R.id.dday_hero_emoji,
                    if (tiny && !WidgetDdayPlan.tinyEmojiViewShown(type.showEmoji, type.inlineEmoji)) View.GONE else View.VISIBLE,
                )
                // 제목은 AT_MOST 로 재어지므로 길면 말줄임으로 잘린다(레이아웃의 ellipsize=end).
                // 초소형에서는 폭에 맞춰 글자 수를 미리 줄여 `D-22` 와 겹치지 않게 한다.
                val title = if (tiny) {
                    WidgetDdayPlan.tinyTitle(hero.emoji, hero.label, widthDp, type.inlineEmoji)
                } else {
                    hero.label
                }
                views.setTextViewText(R.id.dday_hero_title, title)
                sp(views, R.id.dday_hero_emoji, type.heroEmoji)
                sp(views, R.id.dday_hero_title, type.heroTitle)
                views.setTextViewText(R.id.dday_hero_count, hero.count)
                views.setTextColor(R.id.dday_hero_count, DdayColors.countColor(hero.tone, palette))
                sp(views, R.id.dday_hero_count, type.heroCount)
                // 초소형은 날짜·📌 줄까지 숨겨 제목과 숫자만 남긴다.
                val tail = if (tiny) View.GONE else View.VISIBLE
                views.setTextViewText(R.id.dday_hero_date, if (tiny) "" else dateLine(hero))
                views.setTextColor(R.id.dday_hero_date, palette.base.sub)
                sp(views, R.id.dday_hero_date, type.heroDate)
                views.setViewVisibility(R.id.dday_hero_date, tail)
                views.setTextColor(R.id.dday_hero_title, palette.base.title)
                views.setTextColor(R.id.dday_hero_pin, palette.base.sub)
                views.setViewVisibility(R.id.dday_hero_pin, if (hero.pinned && !tiny) View.VISIBLE else View.GONE)
            }

            /* ── 목록(2~3번째) ─────────────────────────────────────── */
            for (i in ROWS.indices) {
                val item = plan.items.getOrNull(i + 1)
                if (item == null) {
                    views.setViewVisibility(ROWS[i], View.GONE)
                    views.setTextViewText(ROW_EMOJI[i], "")
                    views.setTextViewText(ROW_TITLE[i], "")
                    views.setTextViewText(ROW_DATE[i], "")
                    views.setTextViewText(ROW_COUNT[i], "")
                    continue
                }
                views.setViewVisibility(ROWS[i], View.VISIBLE)
                views.setTextViewText(ROW_EMOJI[i], item.emoji)
                sp(views, ROW_EMOJI[i], type.rowEmoji)
                views.setTextViewText(ROW_TITLE[i], item.label + if (item.pinned) " 📌" else "")
                views.setTextColor(ROW_TITLE[i], palette.base.title)
                sp(views, ROW_TITLE[i], type.rowTitle)
                views.setTextViewText(ROW_DATE[i], dateLine(item))
                views.setTextColor(ROW_DATE[i], palette.base.sub)
                sp(views, ROW_DATE[i], type.rowDate)
                views.setTextViewText(ROW_COUNT[i], item.count)
                views.setTextColor(ROW_COUNT[i], DdayColors.countColor(item.tone, palette))
                sp(views, ROW_COUNT[i], type.rowCount)
            }

            /* ── 누르는 곳 ─────────────────────────────────────────── */
            val open = openDday(context, appWidgetId)
            views.setOnClickPendingIntent(R.id.dday_root, open)
            views.setOnClickPendingIntent(R.id.dday_title, open)
            views.setOnClickPendingIntent(R.id.dday_hero, open)
            views.setOnClickPendingIntent(R.id.dday_hero_bg, open)
            views.setOnClickPendingIntent(R.id.dday_hero_emoji, open)
            views.setOnClickPendingIntent(R.id.dday_hero_title, open)
            views.setOnClickPendingIntent(R.id.dday_hero_count, open)
            views.setOnClickPendingIntent(R.id.dday_hero_date, open)
            for (i in ROWS.indices) {
                views.setOnClickPendingIntent(ROWS[i], open)
                views.setOnClickPendingIntent(ROW_TITLE[i], open)
                views.setOnClickPendingIntent(ROW_COUNT[i], open)
            }
            views.setOnClickPendingIntent(
                R.id.dday_refresh,
                actionIntent(context, appWidgetId, WidgetRefresh.ACTION_REFRESH, REQ_REFRESH),
            )
            return views
        }

        /** 날짜 줄 — `2026.12.29 · 매년`, 오늘이면 `· 바로 오늘!`. */
        private fun dateLine(item: DdayItem): String = buildString {
            append(item.dateText)
            if (item.note.isNotEmpty()) append(" · ").append(item.note)
            if (item.tone == DdayTone.TODAY) append(" · 바로 오늘!")
        }

        private fun clearHero(views: RemoteViews) {
            views.setTextViewText(R.id.dday_hero_emoji, "")
            views.setTextViewText(R.id.dday_hero_title, "")
            views.setTextViewText(R.id.dday_hero_count, "")
            views.setTextViewText(R.id.dday_hero_date, "")
            views.setViewVisibility(R.id.dday_hero_pin, View.GONE)
        }

        /* --------------------------------------------------------- 인텐트 */

        private fun flags(): Int = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        private fun requestCode(appWidgetId: Int, code: Int): Int = appWidgetId * 1000 + code

        private fun actionIntent(context: Context, appWidgetId: Int, action: String, code: Int): PendingIntent {
            val intent = Intent(context, DdayWidgetProvider::class.java).apply {
                this.action = action
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            return PendingIntent.getBroadcast(context, requestCode(appWidgetId, code), intent, flags())
        }

        /** 위젯을 누르면 웹앱(`우리 둘`)이 기본 브라우저에서 열린다. */
        private fun openDday(context: Context, appWidgetId: Int): PendingIntent {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                data = Uri.parse(AppLinks.WEB_APP_URL)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            return PendingIntent.getActivity(context, requestCode(appWidgetId, REQ_OPEN), intent, flags())
        }
    }
}
