package com.calendarmanager.calendar.widget

import android.app.UiModeManager
import android.app.WallpaperManager
import android.app.WallpaperColors
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.util.TypedValue
import android.widget.RemoteViews
import com.calendarmanager.calendar.R
import com.calendarmanager.calendar.core.CategoryColor
import com.calendarmanager.calendar.core.EventCategory
import com.calendarmanager.calendar.core.WidgetFontSize
import com.calendarmanager.calendar.core.WidgetFontSizes
import com.calendarmanager.calendar.core.WidgetPalette
import com.calendarmanager.calendar.core.WidgetStyle
import com.calendarmanager.calendar.core.WidgetStyles
import com.calendarmanager.calendar.core.WidgetThemeChoice
import com.calendarmanager.calendar.core.WidgetTransparency
import com.calendarmanager.calendar.core.WidgetTypeScale
import com.calendarmanager.calendar.data.CalendarPrefs

/**
 * 위젯 두 종이 함께 쓰는 스타일 해석 — 설정(배경 투명도·테마·글자색·글자 크기) + 기기 다크 모드.
 *
 * 색 계산은 순수 로직([WidgetStyles])이 하고, 여기서는 배경 drawable 을 고르고
 * RemoteViews 에 색·글자 크기를 넣는 일만 한다.
 */
object WidgetStyling {

    fun style(context: Context): WidgetStyle = CalendarPrefs(context).widgetStyle

    /** 달력 날짜 숫자(·요일·월 이름) 크기. */
    fun dateSize(context: Context): WidgetFontSize = style(context).dateSize

    /** 일정 제목(칩·`+N`·오늘 일정 줄) 크기. */
    fun titleSize(context: Context): WidgetFontSize = style(context).titleSize

    /** 기기 다크 모드인가 — `configuration.uiMode` 가 정의되지 않은 경우까지 한 번 더 확인한다. */
    fun isSystemDark(context: Context): Boolean {
        val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        if (mode == Configuration.UI_MODE_NIGHT_YES) return true
        if (mode == Configuration.UI_MODE_NIGHT_NO) return false
        // UI_MODE_NIGHT_UNDEFINED — 위젯 프로세스에서 설정을 못 읽었을 수 있으니 기기 설정을 본다.
        return runCatching {
            val manager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
            manager?.nightMode == UiModeManager.MODE_NIGHT_YES
        }.getOrDefault(false)
    }

    /**
     * 배경화면이 어두운가 — 배경이 완전히 투명한 위젯의 글자색 ‘자동’ 판단에 쓴다.
     *
     * Android 12(API 31) 이상은 [WallpaperColors.HINT_SUPPORTS_DARK_TEXT] 로,
     * 그 이전(API 27~30)은 배경화면 대표 색의 밝기로 판단한다.
     * 권한·예외·라이브 배경화면처럼 알 수 없으면 null(기기 다크 모드로 대체한다).
     */
    fun wallpaperDark(context: Context): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return null
        return runCatching {
            val manager = WallpaperManager.getInstance(context)
            val colors = manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) ?: return@runCatching null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT) == 0
            } else {
                // 힌트가 없던 버전 — 대표 색이 어두우면 흰 글자가 필요하다.
                Color.luminance(colors.primaryColor.toArgb()) < 0.5f
            }
        }.getOrNull()
    }

    /**
     * 두 위젯이 실제로 칠할 팔레트.
     *
     * 테마 `다크`(또는 `시스템`+다크 모드)면 투명도와 상관없이 어두운 배경 기준의 흰색 계열 글자색이 나오고,
     * 배경이 완전히 투명할 때는 배경화면 밝기까지 본다([WidgetStyles.resolve]).
     */
    fun palette(context: Context): WidgetPalette {
        val style = style(context)
        val systemDark = isSystemDark(context)
        // 배경화면 조회는 IPC 라 정말 필요할 때(테마 시스템 + 완전 투명)만 한다.
        val wallpaper = if (style.theme == WidgetThemeChoice.SYSTEM && style.transparency == WidgetTransparency.CLEAR) {
            wallpaperDark(context)
        } else {
            null
        }
        return WidgetStyles.resolve(style, systemDark, wallpaper)
    }

    /** 선택한 글자 크기(날짜 축·제목 축)의 역할별 sp 값. */
    fun textScale(context: Context): WidgetTypeScale =
        WidgetFontSizes.of(dateSize(context), titleSize(context))

    /** 기기 글자 크기 배율 — 줄 높이를 어림할 때 쓴다. */
    fun fontScale(context: Context): Float =
        context.resources.configuration.fontScale.takeIf { it > 0f } ?: 1f

    /** 배경 모양(둥근 모서리 + 알파) — 투명도·테마에 맞는 drawable. */
    fun backgroundRes(style: WidgetStyle, palette: WidgetPalette): Int = when {
        style.transparency == WidgetTransparency.CLEAR -> R.drawable.widget_bg_clear
        style.transparency == WidgetTransparency.HALF && palette.dark -> R.drawable.widget_bg_dark_half
        style.transparency == WidgetTransparency.HALF -> R.drawable.widget_bg_light_half
        palette.dark -> R.drawable.widget_bg_dark_100
        else -> R.drawable.widget_bg_light_100
    }

    /** 분류 색 → 위젯에 칠할 ARGB(점·막대·탭 강조). */
    fun categoryColor(palette: WidgetPalette, category: EventCategory?): Int =
        (category?.color ?: CategoryColor.BLUE).argb(palette.dark)

    /** RemoteViews 의 글자 크기를 sp 로 바꾼다(두 위젯 공통). */
    fun applyTextSize(views: RemoteViews, viewId: Int, sp: Float) {
        views.setTextViewTextSize(viewId, TypedValue.COMPLEX_UNIT_SP, sp)
    }

    /** 같은 크기를 여러 뷰에 한꺼번에 적용한다. */
    fun applyTextSize(views: RemoteViews, viewIds: IntArray, sp: Float) {
        for (id in viewIds) applyTextSize(views, id, sp)
    }

    /**
     * 위젯 옵션의 최소 높이(dp) — 칸에 들어갈 줄 수를 정하는 데 쓴다.
     * 옵션을 못 읽으면 [fallbackDp].
     */
    fun minHeight(context: Context, appWidgetId: Int, fallbackDp: Int): Int = runCatching {
        val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(appWidgetId)
        options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, fallbackDp) ?: fallbackDp
    }.getOrDefault(fallbackDp).let { if (it > 0) it else fallbackDp }

    /**
     * 위젯 옵션의 현재 폭(dp) — 여러 날 막대 비트맵을 그릴 때 칸 경계를 맞추는 데 쓴다(v1.1.9).
     *
     * 런처는 현재 크기를 `OPTION_APPWIDGET_MIN_WIDTH`(세로) / `MAX_WIDTH`(가로)로 알려 준다.
     * 둘 다 없으면 [fallbackDp].
     */
    fun width(context: Context, appWidgetId: Int, fallbackDp: Int): Int = runCatching {
        val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(appWidgetId)
        val min = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
        val max = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0) ?: 0
        if (min > 0) min else max
    }.getOrDefault(fallbackDp).let { if (it > 0) it else fallbackDp }
}
