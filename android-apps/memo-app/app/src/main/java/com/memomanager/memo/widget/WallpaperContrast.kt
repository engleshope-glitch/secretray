package com.memomanager.memo.widget

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.os.Build

/**
 * 홈 화면 배경화면이 어두운지 판단한다 (v1.0.4).
 *
 * 위젯을 **투명 (0%)** 로 두면 위젯 바탕이 완전히 비어 배경화면이 그대로 드러난다.
 * v1.0.3 은 이때도 "배경 테마" 만 보고 글자색을 골라서, 라이트 모드 + 어두운 배경화면이면
 * 검정 글자가 어두운 배경 위에 놓여 보이지 않았다. 이제 그 조합에서만 배경화면 색을 읽어
 * (`WallpaperManager.getWallpaperColors(FLAG_SYSTEM)`) 어두우면 흰색 계열 글자를 쓴다.
 *
 * 판단 순서:
 * 1. `WallpaperColors.HINT_SUPPORTS_DARK_TEXT` (0x1) — 배경화면이 밝아 **어두운 글자가 읽힌다** → 밝은 배경화면.
 * 2. `WallpaperColors.HINT_SUPPORTS_DARK_THEME` (0x2) — 배경화면이 어두워 **어두운 테마가 어울린다** → 어두운 배경화면.
 * 3. 힌트가 없으면 대표색(primary)으로 흰 글자/검정 글자 중 **대비가 더 큰 쪽**을 고른다(WCAG 상대 휘도).
 *
 * 배경화면을 읽지 못하면(구버전·권한·오류·색 정보 없음) `null` 을 돌려주고, 부르는 쪽이
 * 기기의 다크모드 여부로 폴백한다 — v1.0.3 과 같은 동작이다.
 */
object WallpaperContrast {

    /** `WallpaperColors.HINT_SUPPORTS_DARK_TEXT`(프레임워크 값 1)와 같은 값 — 단위 테스트가 프레임워크 상수와 대조한다. */
    const val HINT_SUPPORTS_DARK_TEXT = 0x1

    /** `WallpaperColors.HINT_SUPPORTS_DARK_THEME`(프레임워크 값 2)와 같은 값 — 단위 테스트가 프레임워크 상수와 대조한다. */
    const val HINT_SUPPORTS_DARK_THEME = 0x2

    /**
     * 지금 홈 화면 배경화면이 어두운가.
     *
     * 색 힌트(`getColorHints`)는 API 31 부터 읽을 수 있어서, 그 아래에서는 대표색의 휘도만 쓴다.
     *
     * @return 어두우면 `true`, 밝으면 `false`, 알 수 없으면 `null`.
     */
    fun isDarkWallpaper(context: Context): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return null
        return try {
            val manager = WallpaperManager.getInstance(context.applicationContext)
            val colors = manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) ?: return null
            decide(
                hints = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) colors.colorHints else 0,
                primaryRgb = colors.primaryColor?.toArgb(),
            )
        } catch (e: Exception) {
            // 배경화면을 읽을 수 없는 기기·상황(권한·일부 런처) — 다크모드로 폴백한다.
            null
        }
    }

    /**
     * 색 정보로 배경화면의 밝기를 정한다(안드로이드 비의존 — 단위 테스트 대상).
     *
     * @param hints `WallpaperColors.getColorHints()`
     * @param primaryRgb 대표색 ARGB(없으면 `null`)
     */
    internal fun decide(hints: Int, primaryRgb: Int?): Boolean? = when {
        hints and HINT_SUPPORTS_DARK_TEXT != 0 -> false
        hints and HINT_SUPPORTS_DARK_THEME != 0 -> true
        primaryRgb == null -> null
        else -> prefersLightText(primaryRgb)
    }

    /**
     * 이 색 위에서 흰 글자와 검정 글자 중 **대비가 더 큰 쪽이 흰색**인가.
     *
     * 두 대비가 같아지는 지점(상대 휘도 ≈ 0.179, 대략 `#767676`)을 기준으로 가른다.
     */
    internal fun prefersLightText(rgb: Int): Boolean {
        val l = luminance(rgb)
        return contrast(l, LUMINANCE_WHITE) >= contrast(l, LUMINANCE_BLACK)
    }

    /** WCAG 상대 휘도(0 = 검정, 1 = 흰색). */
    internal fun luminance(rgb: Int): Double {
        val r = channel((rgb shr 16) and 0xFF)
        val g = channel((rgb shr 8) and 0xFF)
        val b = channel(rgb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /** 두 휘도의 WCAG 대비율(1 ~ 21). */
    internal fun contrast(a: Double, b: Double): Double {
        val bright = maxOf(a, b) + 0.05
        val dark = minOf(a, b) + 0.05
        return bright / dark
    }

    private const val LUMINANCE_WHITE = 1.0
    private const val LUMINANCE_BLACK = 0.0

    /** sRGB 채널(0~255) → 선형 휘도 성분(0~1). */
    private fun channel(value: Int): Double {
        val c = value / 255.0
        return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }
}
