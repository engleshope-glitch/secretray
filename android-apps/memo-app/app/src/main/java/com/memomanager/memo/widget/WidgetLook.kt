package com.memomanager.memo.widget

import android.content.Context
import android.content.res.Configuration
import com.memomanager.memo.core.MemoColor
import com.memomanager.memo.core.MemoPalette
import com.memomanager.memo.core.WidgetStyle
import com.memomanager.memo.core.WidgetTextColor
import com.memomanager.memo.data.MemoPrefs

/**
 * 위젯 리시버([MemoWidgetProvider])와 목록 서비스([MemoWidgetService])가 **같은 색·글자 크기**로
 * 그리도록 한곳에서 계산한다 (v1.0.8).
 *
 * 배경 투명도·테마·글자색·글자 크기는 설정에서 고른 [MemoPrefs.widgetStyle] 을 따르고,
 * `투명(0%) + 자동 글자색` 일 때만 홈 화면 배경화면의 밝기를 읽어 글자를 뒤집는다
 * (배경화면을 못 읽으면 휴대폰 다크 모드로 대신 판단한다 — [WallpaperContrast]).
 */
internal object WidgetLook {

    /** 이번에 칠할 스타일과 그 기준값. 색은 [WidgetStyle] 의 함수로 계산한다. */
    data class Look(
        val style: WidgetStyle,
        val systemDark: Boolean,
        val wallpaperDark: Boolean?,
    ) {
        fun title(): Int = style.titleArgb(systemDark, wallpaperDark)

        fun text(): Int = style.textArgb(systemDark, wallpaperDark)

        fun sub(): Int = style.subArgb(systemDark, wallpaperDark)

        fun icon(): Int = style.iconArgb(systemDark, wallpaperDark)

        fun scaledSp(baseSp: Float): Float = style.scaledSp(baseSp)

        /** 위젯이 놓이는 바탕이 어두운가 — 분류 배지 색을 고를 기준(v1.0.11). */
        fun backgroundDark(): Boolean = style.backgroundIsDark(systemDark, wallpaperDark)

        /**
         * 분류 배지 글자색 — 위젯 바탕에 맞춰 고른 색을 칠한다(v1.0.11).
         *
         * 색은 24색 이름표의 색이고, 바탕과의 대비가 4.5:1 아래로 가지 않게 [MemoPalette] 가 다듬은 값이다.
         * 사용자가 글자색을 `흰색`·`검정` 으로 직접 고른 때는 그 선택을 지켜 한 가지 색으로 둔다(분류 배지도 같은 색).
         */
        fun kindArgb(color: MemoColor): Int = if (style.textColor == WidgetTextColor.AUTO) {
            MemoPalette.accentOn(color, if (backgroundDark()) WidgetStyle.DARK_BG else WidgetStyle.LIGHT_BG)
        } else {
            sub()
        }
    }

    /** 지금 휴대폰이 다크 모드인지 — 테마 `시스템(자동)` 의 기준. */
    fun systemDark(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    /** 설정에 저장된 위젯 스타일 → 이번에 칠할 색·크기의 기준값. */
    fun of(context: Context, prefs: MemoPrefs = MemoPrefs(context)): Look {
        val style = prefs.widgetStyle
        val dark = systemDark(context)
        return Look(
            style = style,
            systemDark = dark,
            // 0% 투명 + 시스템 테마 + 라이트모드 + 자동일 때만 배경화면을 읽는다(읽기 실패 시 null).
            wallpaperDark = if (style.needsWallpaperContrast(dark)) {
                WallpaperContrast.isDarkWallpaper(context)
            } else {
                null
            },
        )
    }
}
