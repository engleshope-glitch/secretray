package com.todomanager.todo.widget

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import com.todomanager.todo.core.WidgetStyle
import com.todomanager.todo.data.TodoPrefs

/**
 * 위젯 리시버와 [TodoWidgetService] 가 **같은 색·글자 크기**로 그리도록 한곳에서 계산한다.
 *
 * 배경 투명도·테마·글자색·글자 크기는 설정에서 고른 [TodoPrefs.widgetStyle] 을 따르고,
 * `투명(0%) + 자동 글자색` 일 때만 홈 화면 배경화면의 밝기를 읽어 글자를 뒤집는다
 * (배경화면을 못 읽으면 휴대폰 다크 모드로 대신 판단한다).
 */
internal object WidgetRender {

    private const val TAG = "TodoWidget"

    /** 이번에 칠할 색과 글자 크기. */
    data class Look(val colors: WidgetStyle.Colors, val sizes: WidgetStyle.TextSizes)

    /** 지금 휴대폰이 다크 모드인지 — 테마 「시스템(자동)」의 기준. */
    fun systemDark(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    /** 설정에 저장된 위젯 스타일 → 실제 ARGB 색과 sp 크기. */
    fun look(context: Context, prefs: TodoPrefs = TodoPrefs(context)): Look {
        val style = prefs.widgetStyle
        val dark = systemDark(context)
        val colors = WidgetStyle.colors(
            style = style,
            systemDark = dark,
            // 투명(0%) + 자동 글자색일 때만 배경화면을 읽는다(아니면 null → 다크 모드로 판단).
            wallpaperSupportsDarkText = if (WidgetStyle.needsWallpaperProbe(style, dark)) {
                wallpaperSupportsDarkText(context)
            } else {
                null
            },
        )
        return Look(colors = colors, sizes = WidgetStyle.sizes(style.fontSize))
    }

    /**
     * 홈 화면 배경화면이 **어두운 글자를 받아 주는지**(= 밝은 배경화면인지).
     * 배경 투명도 0% + 자동 글자색일 때만 부른다.
     */
    private fun wallpaperSupportsDarkText(context: Context): Boolean? {
        // getWallpaperColors 는 API 27(8.1)부터다. minSdk 26 에서는 다크 모드로 대신 판단한다.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return null
        return try {
            val manager = WallpaperManager.getInstance(context)
            val colors = manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) ?: return null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // 안드로이드가 배경화면을 분석해 둔 힌트(31+).
                (colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0
            } else {
                // 27~30 에는 colorHints 가 없어 대표색으로 같은 판단을 한다(AA 4.5:1).
                val primary = colors.primaryColor ?: return null
                WidgetStyle.supportsDarkText(primary.toArgb())
            }
        } catch (t: Throwable) {
            // 배경화면을 읽지 못하는 것은 흔한 일이다(권한·라이브 배경화면). 위젯은 그대로 그린다.
            Log.w(TAG, "배경화면 밝기를 읽지 못해 다크 모드 설정으로 판단합니다", t)
            null
        }
    }
}
