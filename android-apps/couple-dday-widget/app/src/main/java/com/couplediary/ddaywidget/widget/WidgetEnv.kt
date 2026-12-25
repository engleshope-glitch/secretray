package com.couplediary.ddaywidget.widget

import android.annotation.SuppressLint
import android.app.UiModeManager
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import android.util.Log
import kotlin.math.pow

/**
 * 위젯이 색을 고를 때 보는 기기 환경 — 기기 다크 모드와 배경화면 밝기.
 * (월간 위젯·D-day 위젯이 같은 계산을 함께 쓴다.)
 *
 * v1.1.7 — `0% 완전 투명 + 테마 시스템 + 글자색 자동` 의 판정을 다시 세웠다.
 *
 * 왜 v1.1.6 이 실기기에서 라이트 팔레트를 골랐나(코드로 확인되는 경로):
 *  - v1.1.4 는 `WallpaperColors` 의 **색 힌트**만 봤다 — `HINT_SUPPORTS_DARK_TEXT` 가 없으면
 *    '어두운 배경' → 흰 글자. 같은 폰·같은 밤하늘 배경화면에서 그게 맞았다.
 *  - v1.1.6 은 **대표색(primaryColor) 하나의 밝기**를 힌트보다 먼저 봤다. 그런데 `WallpaperColors`
 *    의 대표색은 '화면에서 가장 넓은 면적의 색'이 아니라 **양자화된 대표색**이라, 별·은하수·안개가
 *    섞인 사진에서는 중간~밝은 색이 뽑힐 수 있다. 그 값이 문턱(상대 밝기 0.25/0.45)을 넘자
 *    '밝은 배경' 으로 단정해 짙은 글자를 골랐다. 기기가 라이트 모드여서 폴백도 라이트였다.
 *  - 참고로 배경화면 **그림 픽셀**을 직접 읽는 길(`WallpaperManager.getDrawable`)은 Android 14 부터
 *    `READ_WALLPAPER_INTERNAL`/`MANAGE_EXTERNAL_STORAGE`(권한) 가 없으면 막힌다 — 일반 앱은 못 쓴다.
 *    그래서 공개 API 인 `getWallpaperColors` 의 **세 대표색 + 힌트**로 판정한다.
 *
 * 규칙(우선순위)
 *  1. 확실히 밝은 배경(perceived brightness ≥ 0.72) → 짙은 글자
 *  2. 확실히 어두운 배경(≤ 0.22) → 흰 글자
 *  3. 그 사이면 **색 힌트**를 따른다 — `HINT_SUPPORTS_DARK_THEME` → 흰 글자, `DARK_TEXT` 만 → 짙은 글자
 *  4. 힌트가 하나도 없으면 **어두운 배경**으로 본다(v1.1.4 와 같다 — 밤하늘·사진 배경화면에서
 *     짙은 글자를 골라 글자가 묻는 것이 가장 나쁘다).
 */
object WidgetEnv {

    private const val TAG = "CoupleWidgetEnv"

    /**
     * perceived brightness(0..1, 중간 회색 = 0.5) 눈금의 문턱.
     * 밝은 쪽을 넉넉히(0.78) 잡는 이유: 어두운 사진이라도 대표색은 중간~밝게 뽑힐 수 있어서,
     * '힌트'를 뒤집을 만한 확신(아주 밝은 벽지)일 때만 밝기로 단정한다.
     */
    private const val BRIGHT_ABOVE = 0.78f
    private const val DARK_BELOW = 0.22f
    private const val MID_BELOW = 0.45f

    /** 같은 판정을 매번 다시 하지 않는다(위젯은 몇 초마다 다시 그려질 수 있다). */
    private const val CACHE_MS = 30_000L

    /** 배경화면 판정 결과 — 무엇을 보고 그렇게 정했는지 함께 남긴다(설정 카드 진단·로그). */
    data class WallpaperProbe(
        /** 바탕이 어두운가 — true 면 흰 글자(어두운 팔레트). */
        val dark: Boolean,
        /** 근거 — `colors`(WallpaperColors 대표색+힌트) · `none`(읽지 못함). */
        val source: String,
        /** 판정에 쓴 가중 평균 밝기 0..1(중간 회색 0.5). 읽지 못했으면 -1. */
        val brightness: Float,
        /** 색 힌트(API 31+) — 진단용. */
        val hints: Int,
    )

    private var cachedProbe: WallpaperProbe? = null
    private var cachedKnown = false
    private var cachedAtMs = 0L

    fun systemDark(context: Context): Boolean {
        val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        if (mode == Configuration.UI_MODE_NIGHT_YES) return true
        if (mode == Configuration.UI_MODE_NIGHT_NO) return false
        return runCatching {
            (context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)
                ?.nightMode == UiModeManager.MODE_NIGHT_YES
        }.getOrDefault(false)
    }

    /** WCAG 상대 밝기(0..1) — 색 위에 읽히는 글자색을 고를 때 쓴다([WidgetColors.textOn]). */
    fun relativeLuminance(argb: Int): Float {
        fun channel(shift: Int): Float {
            val v = ((argb shr shift) and 0xFF) / 255f
            return if (v <= 0.03928f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
        }
        return 0.2126f * channel(16) + 0.7152f * channel(8) + 0.0722f * channel(0)
    }

    /** 사람 눈에 보이는 밝기(0..1) — sRGB 값의 가중 평균이라 **중간 회색이 0.5** 다. */
    fun perceivedBrightness(argb: Int): Float {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (0.299f * r + 0.587f * g + 0.114f * b) / 255f
    }

    /** 대표색 여러 개의 가중 평균 밝기 — primary 가 가장 넓은 면적을 뜻하므로 크게 본다. */
    fun weightedBrightness(primary: Int, secondary: Int? = null, tertiary: Int? = null): Float {
        var sum = perceivedBrightness(primary) * 0.6f
        var weight = 0.6f
        if (secondary != null) {
            sum += perceivedBrightness(secondary) * 0.25f
            weight += 0.25f
        }
        if (tertiary != null) {
            sum += perceivedBrightness(tertiary) * 0.15f
            weight += 0.15f
        }
        return sum / weight
    }

    /**
     * 밝기 + 색 힌트 → 바탕이 어두운가.
     *
     * 확실히 밝거나(≥0.78) 확실히 어두우면(≤0.22) 밝기가 이기고, 그 사이는 **힌트**를 따른다.
     * 힌트가 하나도 없으면 어두운 배경으로 본다 — v1.1.4 가 그랬고, 밤하늘 사진 배경화면에서
     * 짙은 글자를 골라 글자가 묻히는 것보다 흰 글자가 안전하다.
     */
    @SuppressLint("InlinedApi")
    fun decideDark(brightness: Float, colorHints: Int = 0): Boolean {
        if (brightness >= BRIGHT_ABOVE) return false
        if (brightness <= DARK_BELOW) return true
        val darkTextHint = colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
        val darkThemeHint = colorHints and WallpaperColors.HINT_SUPPORTS_DARK_THEME != 0
        return when {
            darkThemeHint && !darkTextHint -> true
            darkTextHint && !darkThemeHint -> false
            darkTextHint -> brightness < MID_BELOW
            // 힌트가 하나도 없다 — 색 정보가 애매한 배경화면(사진·라이브). 흰 글자가 안전하다.
            else -> true
        }
    }

    /** 대표색(들)만으로 판정. */
    @SuppressLint("InlinedApi")
    fun wallpaperIsDark(
        primary: Int,
        secondary: Int? = null,
        tertiary: Int? = null,
        colorHints: Int = 0,
    ): Boolean = decideDark(weightedBrightness(primary, secondary, tertiary), colorHints)

    /**
     * 배경화면이 어두운가 — 배경 0%(완전 투명) + 테마 `시스템` + 글자색 `자동` 일 때만 쓴다.
     * 읽지 못하면 null(그때는 기기 다크 모드를 따른다).
     */
    fun wallpaperDark(context: Context): Boolean? = wallpaperProbe(context)?.dark

    /** 배경화면 판정 + 근거. [force] 면 캐시를 건너뛰고 다시 잰다(설정 카드가 열릴 때). */
    @SuppressLint("InlinedApi")
    fun wallpaperProbe(context: Context, force: Boolean = false): WallpaperProbe? {
        val app = context.applicationContext
        val now = SystemClock.elapsedRealtime()
        synchronized(this) {
            if (!force && cachedKnown && now - cachedAtMs < CACHE_MS) return cachedProbe
        }

        val colors = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            runCatching {
                WallpaperManager.getInstance(app).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            }.getOrNull()
        } else {
            null
        }
        val hints = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) colors?.colorHints ?: 0 else 0
        val primary = colors?.let { runCatching { it.primaryColor.toArgb() }.getOrNull() }
        val probe = if (primary == null) {
            null
        } else {
            val secondary = runCatching { colors.secondaryColor?.toArgb() }.getOrNull()
            val tertiary = runCatching { colors.tertiaryColor?.toArgb() }.getOrNull()
            val brightness = weightedBrightness(primary, secondary, tertiary)
            WallpaperProbe(
                dark = decideDark(brightness, hints),
                source = "colors",
                brightness = brightness,
                hints = hints,
            )
        }
        synchronized(this) {
            cachedProbe = probe
            cachedKnown = true
            cachedAtMs = now
        }
        Log.i(
            TAG,
            "배경화면 판정: " + if (probe == null) {
                "읽지 못함(기기 다크 모드로 대신함)"
            } else {
                "dark=${probe.dark} source=${probe.source} " +
                    "brightness=${"%.3f".format(probe.brightness)} hints=0x${Integer.toHexString(probe.hints)}"
            },
        )
        return probe
    }
}
