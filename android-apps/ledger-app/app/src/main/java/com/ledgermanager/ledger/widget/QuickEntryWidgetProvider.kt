package com.ledgermanager.ledger.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.util.TypedValue
import android.widget.RemoteViews
import com.ledgermanager.ledger.MainActivity
import com.ledgermanager.ledger.R
import com.ledgermanager.ledger.core.QuickEntry
import com.ledgermanager.ledger.core.WidgetStyle
import com.ledgermanager.ledger.core.WidgetTextSize
import com.ledgermanager.ledger.core.WidgetTransparency
import com.ledgermanager.ledger.data.CardPrefs

/**
 * 홈 화면 `＋ 빠른 기록` 아이콘형 위젯.
 *
 * 확정 사양대로 **이번 달 지출·남은 예산 요약 숫자는 넣지 않는다.** 깔끔한 아이콘 하나만 두고,
 * 누르면 가계부 앱이 열리면서 `빠른 기록`(금액 입력칸)으로 바로 들어간다.
 *
 * 모양은 설정 › **위젯 스타일**([WidgetStyle])을 따른다 — 배경 투명도(투명·반투명·불투명),
 * 배경 테마(시스템·라이트·다크), 글자/아이콘 색(자동·흰색·검정).
 * 메모·할일·일정 위젯과 같은 바탕색·같은 규칙을 써서 홈 화면에서 한 벌처럼 보인다.
 * 고르지 않았으면 불투명 · 시스템 · 자동(= v1.0.1 과 같은 홈 테마 연동)이다.
 *
 * 투명(0%)일 때는 바탕도 테두리도 없이 완전히 투명하고, `자동` 글자색은 배경화면 밝기까지 보고
 * 고른다([WallpaperContrast]).
 */
class QuickEntryWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (id in appWidgetIds) appWidgetManager.updateAppWidget(id, buildViews(context))
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle,
    ) {
        appWidgetManager.updateAppWidget(appWidgetId, buildViews(context))
    }

    companion object {

        /** 테두리 그림은 흐리지 않고 그대로 보여 준다. */
        private const val OPAQUE_ALPHA = 0xFF

        /** 떠 있는 위젯을 모두 다시 그린다(없으면 아무 일도 하지 않는다). */
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(context.applicationContext, QuickEntryWidgetProvider::class.java),
            )
            if (ids == null || ids.isEmpty()) return
            for (id in ids) manager.updateAppWidget(id, buildViews(context))
        }

        fun buildViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_quick_entry)
            val style = CardPrefs(context).widgetStyle
            val systemDark = isSystemDark(context)
            applyStyle(
                views = views,
                style = style,
                systemDark = systemDark,
                // 0% 투명 + 시스템 테마 + 라이트모드 + 자동일 때만 배경화면을 읽는다(읽기 실패 시 null).
                wallpaperDark = if (style.needsWallpaperContrast(systemDark)) {
                    WallpaperContrast.isDarkWallpaper(context)
                } else {
                    null
                },
            )
            val label = context.getString(R.string.widget_entry_label)
            views.setTextViewText(R.id.widget_label, label)
            views.setContentDescription(R.id.widget_root, context.getString(R.string.widget_open_quick_entry))
            views.setOnClickPendingIntent(R.id.widget_root, quickEntry(context))
            return views
        }

        /**
         * 설정에서 고른 스타일을 위젯 뷰에 입힌다.
         *
         * - 배경: 바탕이 어두운 쪽([WidgetStyle.backgroundIsDark])이면 어두운 그림, 아니면 밝은 그림을 깔고
         *   투명도를 그림의 알파로만 준다(`setImageAlpha`) — 글자는 흐려지지 않는다.
         *   **0%** 는 바탕도 테두리도 없는 완전 투명 그림(`widget_bg_transparent`)을 써서 배경화면만 비친다.
         * - 글자: `＋` 와 `빠른 기록` 을 같은 색으로 칠한다.
         * - 글자 크기: 레이아웃 기본 sp([WidgetTextSize])를 그대로 쓴다(1×1 크기가 작아 크기 선택은 두지 않는다).
         *
         * @param wallpaperDark 0% 투명일 때 홈 화면 배경화면이 어두운가(그 외에는 보지 않는다).
         */
        internal fun applyStyle(
            views: RemoteViews,
            style: WidgetStyle,
            systemDark: Boolean,
            wallpaperDark: Boolean? = null,
        ) {
            val darkBackground = style.backgroundIsDark(systemDark, wallpaperDark)
            if (style.transparency == WidgetTransparency.TRANSPARENT) {
                // 0% — 바탕도 테두리도 없이 완전히 투명하다(배경화면만 보인다).
                views.setImageViewResource(R.id.widget_background, R.drawable.widget_bg_transparent)
                views.setInt(R.id.widget_background, "setImageAlpha", OPAQUE_ALPHA)
            } else {
                // 투명도는 [WidgetStyle.backgroundArgb] 가 계산한 알파를 그대로 쓴다(128 · 255).
                val background = style.backgroundArgb(systemDark, wallpaperDark)
                views.setImageViewResource(
                    R.id.widget_background,
                    if (darkBackground) R.drawable.widget_bg_dark else R.drawable.widget_bg_light,
                )
                views.setInt(R.id.widget_background, "setImageAlpha", Color.alpha(background))
            }

            views.setTextColor(R.id.widget_plus, style.plusArgb(systemDark, wallpaperDark))
            views.setTextColor(R.id.widget_label, style.textArgb(systemDark, wallpaperDark))
            views.setTextViewTextSize(
                R.id.widget_plus,
                TypedValue.COMPLEX_UNIT_SP,
                WidgetTextSize.PLUS_SP,
            )
            views.setTextViewTextSize(
                R.id.widget_label,
                TypedValue.COMPLEX_UNIT_SP,
                WidgetTextSize.LABEL_SP,
            )
        }

        /** 기기(홈 화면)가 다크 모드인가 — `시스템(자동)` 테마가 따를 값. */
        private fun isSystemDark(context: Context): Boolean =
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES

        private fun quickEntry(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                action = QuickEntry.ACTION_QUICK_ENTRY
                data = Uri.parse(QuickEntry.DEEP_LINK)
                putExtra(QuickEntry.EXTRA_OPEN_QUICK_ENTRY, true)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            return PendingIntent.getActivity(
                context,
                1001,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
