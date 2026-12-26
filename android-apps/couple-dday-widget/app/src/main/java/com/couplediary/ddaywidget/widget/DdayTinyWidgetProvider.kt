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
 * 홈 화면 **1×1 전용 D-day 위젯** (v1.1.18).
 *
 * 기존 D-day 위젯(4×2 기본, 모서리를 끌어 1×1 까지)과 **별개로** 런처 위젯 목록에 한 칸짜리로 따로 나온다.
 * 한 칸(1×1)에서는 **제목 한 줄 + 숫자 하나**만 가운데 정렬로 그린다.
 * 크기 조절이 켜져 있어(2026-12-25 요구) 늘이면 그 크기에 맞춰 글자를 키우고,
 * 3×1·4×1 처럼 넓고 낮아지면 가로 균형 배치, 4×2 이상이면 카드형 배치([DdayWidgetProvider.buildViews])로
 * 스스로 바뀐다.
 *
 *  - 보여 줄 D-day 는 기존 위젯과 같은 규칙 — 앱 ⚙ 설정의 `표시할 D-day`(고른 것 → 핀 고정 → 가까운 날).
 *  - 모양(투명도·글자 크기·테마·글자색·파스텔톤)도 기존 D-day 위젯과 **같은 설정**을 따른다.
 *  - 누르면 웹앱(`우리 둘`)이 기본 브라우저에서 열린다.
 *  - 날이 바뀌거나(DATE_CHANGED) 앱이 자료를 밀어 주면 다시 그린다([WidgetRefresh.updateAll]).
 *
 * 자료는 월간·D-day 위젯과 같은 사본([CouplePrefs.snapshot])을 쓴다.
 */
class DdayTinyWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (id in appWidgetIds) {
            runCatching { appWidgetManager.updateAppWidget(id, buildViews(context, id)) }
                .onFailure { Log.w(TAG, "1×1 D-day 위젯을 그리지 못했어요(id=$id)", it) }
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
        // 런처·기기마다 알려 주는 크기가 다르고, 사용자가 크기를 바꿀 수 있으므로
        // 새 가로·세로 dp로 글자 크기·정렬·배치를 다시 계산한다(1×1 세로 중앙 → 3×1 가로 균형 → 4×2 카드형).
        runCatching { appWidgetManager.updateAppWidget(appWidgetId, buildViews(context, appWidgetId)) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            WidgetRefresh.ACTION_REFRESH -> {
                val pending = goAsync()
                val app = context.applicationContext
                Thread {
                    WidgetRefresh.run(app)
                    pending.finish()
                }.apply { name = "couple-dday-tiny-widget-sync"; isDaemon = true }.start()
                return
            }

            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED,
            -> {
                updateAll(context.applicationContext)
                return
            }
        }
        super.onReceive(context, intent)
    }

    companion object {

        private const val TAG = "CoupleDdayTinyWidget"

        /** 런처가 크기를 아직 알려 주지 않았을 때 쓰는 한 칸 크기(≈56dp). */
        private const val FALLBACK_WIDTH_DP = 56f
        private const val FALLBACK_HEIGHT_DP = 56f

        private const val REQ_OPEN = 1

        /** 이 위젯의 모든 인스턴스를 다시 그린다. */
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(context.applicationContext, DdayTinyWidgetProvider::class.java),
            )
            if (ids == null || ids.isEmpty()) return
            for (id in ids) {
                runCatching { manager.updateAppWidget(id, buildViews(context, id)) }
                    .onFailure { Log.w(TAG, "1×1 D-day 위젯을 다시 그리지 못했어요(id=$id)", it) }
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

        private fun flags(): Int = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        private fun openDday(context: Context, appWidgetId: Int): PendingIntent {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                data = Uri.parse(AppLinks.WEB_APP_URL)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            return PendingIntent.getActivity(context, appWidgetId * 1000 + REQ_OPEN, intent, flags())
        }

        /** 한 칸짜리 위젯 한 장을 그린다. */
        fun buildViews(context: Context, appWidgetId: Int): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_dday_tiny)
            val prefs = CouplePrefs(context)
            val style = prefs.ddayStyle()
            // 배경이 완전 투명 + 테마 `시스템` + 글자색 `자동` 이면 실제 배경화면 밝기를 본다(기존 위젯과 같다).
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
            // 한 칸(또는 2×1)을 넘어 커지면 세로 카드형·가로 균형 배치(크기별 자동 정렬)로 넘긴다.
            if (!WidgetDdayPlan.isTiny(widthDp, heightDp) || WidgetDdayPlan.isWide(widthDp, heightDp)) {
                return DdayWidgetProvider.buildViews(context, appWidgetId)
            }
            val plan = WidgetDdayPlan.items(
                snapshot = prefs.snapshot(),
                today = WidgetDates.today(),
                // v1.1.19 — 이 위젯을 놓을 때 고른 D-day → 없으면 앱 설정의 `표시할 D-day` → 자동.
                pick = prefs.ddayPick(appWidgetId) ?: style.pick,
                max = 1,
            )
            val item = plan.items.firstOrNull()

            views.setInt(R.id.tiny_root, "setBackgroundResource", backgroundRes(palette.background(style)))

            if (item == null) {
                // 사본이 없거나 D-day 가 0개 — 한 칸에 들어가는 짧은 안내.
                val hint = context.getString(
                    if (!plan.hasData) R.string.widget_dday_tiny_hint else R.string.widget_dday_tiny_empty,
                )
                val sizes = WidgetDdayPlan.tinyOnlySizes(
                    widthDp, heightDp, 6,
                    countScale = style.countFont.scale,
                    titleScale = style.titleFont.scale,
                )
                views.setTextViewText(R.id.tiny_title, hint)
                views.setTextColor(R.id.tiny_title, palette.base.sub)
                sp(views, R.id.tiny_title, sizes.titleSp)
                views.setTextViewText(R.id.tiny_count, "")
                views.setViewVisibility(R.id.tiny_count, View.GONE)
                views.setOnClickPendingIntent(R.id.tiny_root, openDday(context, appWidgetId))
                return views
            }

            // v1.0.2 — 숫자는 `countFont`, 제목은 `titleFont` 배율을 따로 적용한다.
            val sizes = WidgetDdayPlan.tinyOnlySizes(
                widthDp, heightDp, item.count.length,
                countScale = style.countFont.scale,
                titleScale = style.titleFont.scale,
            )
            // 이모지는 제목 글자 안에 한 번만 넣는다 — 옆에 따로 그리는 뷰가 없어 아이콘이 겹치지 않는다.
            views.setViewVisibility(R.id.tiny_count, View.VISIBLE)
            views.setTextViewText(R.id.tiny_title, WidgetDdayPlan.tinyTitle(item.emoji, item.label, widthDp - 2f, true))
            views.setTextColor(R.id.tiny_title, palette.base.sub)
            sp(views, R.id.tiny_title, sizes.titleSp)
            views.setTextViewText(R.id.tiny_count, item.count)
            views.setTextColor(R.id.tiny_count, DdayColors.countColor(item.tone, palette))
            sp(views, R.id.tiny_count, sizes.countSp)
            views.setOnClickPendingIntent(R.id.tiny_root, openDday(context, appWidgetId))
            views.setOnClickPendingIntent(R.id.tiny_title, openDday(context, appWidgetId))
            views.setOnClickPendingIntent(R.id.tiny_count, openDday(context, appWidgetId))
            return views
        }
    }
}
