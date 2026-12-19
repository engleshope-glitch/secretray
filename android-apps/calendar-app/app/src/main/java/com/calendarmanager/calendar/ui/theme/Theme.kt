package com.calendarmanager.calendar.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.calendarmanager.calendar.core.CategoryColor
import com.calendarmanager.calendar.core.CategoryColorMath
import com.calendarmanager.calendar.core.EventCategory

/**
 * 담백한 일정·달력 화면에 맞춘 색.
 * - primary: 차분한 인디고(업무)
 * - tertiary: 초록(개인)
 * - 기념일은 화면에서 장미색으로 따로 칠한다.
 */
private val LightColors = lightColorScheme(
    // 2026-12-18 디자인 1차 — 웹 일정수첩과 같은 인디고(#4F46E5)로 통일(보고서 ⑨).
    primary = Color(0xFF4F46E5),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE0E7FF),
    onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = Color(0xFF5A5F72),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEDEFF5),
    onSecondaryContainer = Color(0xFF2A2E3A),
    tertiary = Color(0xFF1B8A63),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFDDF3E9),
    onTertiaryContainer = Color(0xFF073B29),
    background = Color(0xFFFCFCFD),
    onBackground = Color(0xFF1B1B1F),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1B1B1F),
    surfaceVariant = Color(0xFFF3F3F8),
    onSurfaceVariant = Color(0xFF6B6B78),
    surfaceContainerHigh = Color(0xFFF7F7FB),
    outline = Color(0xFF8E8E9A),
    outlineVariant = Color(0xFFE3E3EA),
    error = Color(0xFFC0263C),
    onError = Color(0xFFFFFFFF),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA5B4FC),
    onPrimary = Color(0xFF1E1B4B),
    primaryContainer = Color(0xFF3730A3),
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = Color(0xFFC3C7D6),
    onSecondary = Color(0xFF2A2E3A),
    secondaryContainer = Color(0xFF2C2F3A),
    onSecondaryContainer = Color(0xFFE3E6F0),
    tertiary = Color(0xFF7FD6B4),
    onTertiary = Color(0xFF073B29),
    tertiaryContainer = Color(0xFF1B4B39),
    onTertiaryContainer = Color(0xFFDDF3E9),
    background = Color(0xFF121216),
    onBackground = Color(0xFFF0F0F4),
    surface = Color(0xFF1A1A20),
    onSurface = Color(0xFFF0F0F4),
    surfaceVariant = Color(0xFF24242B),
    onSurfaceVariant = Color(0xFFA0A0AC),
    surfaceContainerHigh = Color(0xFF202027),
    outline = Color(0xFF8A8A96),
    outlineVariant = Color(0xFF2E2E36),
    error = Color(0xFFFF8A9B),
    onError = Color(0xFF4A0A16),
)

/** 한 분류 색의 화면 색 세 가지 — 글자·배경 알약·달력 막대. */
data class CategoryTone(val fg: Color, val container: Color, val bar: Color)

/** 분류 색 하나의 세 톤 — 글자(fg) · 알약 바탕(container) · 달력 막대(bar). */
data class KindColors(
    /** 다크 모드인가(홈 위젯 색과 맞추는 데 쓴다). */
    val dark: Boolean,
    val tones: Map<CategoryColor, CategoryTone>,
) {
    /**
     * 이 색의 화면 톤. 프리셋 48색은 위 표에서, 직접 고른 `#RRGGBB` 색은 [CategoryColorMath] 가
     * 밝기로 계산한 톤(대비 4.5:1 이상)을 쓴다. 표에 없는 모르는 색은 기본(파랑).
     */
    fun tone(color: CategoryColor): CategoryTone {
        tones[color]?.let { return it }
        if (!color.isCustom) return tones.getValue(CategoryColor.BLUE)
        val hex = color.wire
        return if (dark) {
            CategoryTone(
                fg = Color(CategoryColorMath.darkFg(hex)),
                container = Color(CategoryColorMath.darkContainer(hex)),
                bar = Color(CategoryColorMath.darkBar(hex)),
            )
        } else {
            CategoryTone(
                fg = Color(CategoryColorMath.lightFg(hex)),
                container = Color(CategoryColorMath.lightContainer(hex)),
                bar = Color(CategoryColorMath.parseHex(hex) ?: 0xFF5A689A.toInt()),
            )
        }
    }
}

/**
 * 일정 분류 색 — 라이트/다크에서 각각 읽기 좋은 톤.
 *
 * v1.2.12 스물네 색에서 v1.2.16 에 밝은 24색을 더해 **마흔여덟 색**이며, **색 id 와 대표색은 일정수첩 v1.43 · DesktopCalendar v1.40 과 같다**
 * ([CategoryColor] 와 같은 순서·같은 값). 앱에서는 그 대표색을 `글자(fg) · 배경 알약(soft) ·
 * 달력 막대(bar)` 세 톤으로 나눠 쓴다 — 알약은 대표색을 아주 옅게 깐 것이고, 막대는 대표색 그대로다.
 * 분류를 못 찾으면 기본(파랑)으로 칠한다.
 */
val lightKindColors = KindColors(
    dark = false,
    tones = mapOf(
        CategoryColor.BLUE to CategoryTone(Color(0xFF58669B.toInt()), Color(0xFFE8EAF3.toInt()), Color(0xFF5A689A.toInt())),
        CategoryColor.GREEN to CategoryTone(Color(0xFF437563.toInt()), Color(0xFFE8F2EF.toInt()), Color(0xFF487A68.toInt())),
        CategoryColor.ROSE to CategoryTone(Color(0xFF9C485F.toInt()), Color(0xFFF4E6EA.toInt()), Color(0xFF9A4A60.toInt())),
        CategoryColor.VIOLET to CategoryTone(Color(0xFF6B589A.toInt()), Color(0xFFEBE8F2.toInt()), Color(0xFF6C5A98.toInt())),
        CategoryColor.AMBER to CategoryTone(Color(0xFF8B6528.toInt()), Color(0xFFF8F0E2.toInt()), Color(0xFF966E2E.toInt())),
        CategoryColor.TEAL to CategoryTone(Color(0xFF2A6D7A.toInt()), Color(0xFFE4F4F7.toInt()), Color(0xFF2C6C78.toInt())),
        CategoryColor.RED to CategoryTone(Color(0xFFBD3426.toInt()), Color(0xFFFAE3E0.toInt()), Color(0xFFC0392B.toInt())),
        CategoryColor.CORAL to CategoryTone(Color(0xFFAB4B31.toInt()), Color(0xFFF8E7E2.toInt()), Color(0xFFBC563A.toInt())),
        CategoryColor.ORANGE to CategoryTone(Color(0xFFA25814.toInt()), Color(0xFFFBEDDF.toInt()), Color(0xFFAC6019.toInt())),
        CategoryColor.YELLOW to CategoryTone(Color(0xFF886B13.toInt()), Color(0xFFFBF4DF.toInt()), Color(0xFF8D7017.toInt())),
        CategoryColor.LIME to CategoryTone(Color(0xFF5F781B.toInt()), Color(0xFFF3F9E1.toInt()), Color(0xFF637C1F.toInt())),
        CategoryColor.MINT to CategoryTone(Color(0xFF277B60.toInt()), Color(0xFFE3F7F1.toInt()), Color(0xFF2C8267.toInt())),
        CategoryColor.FOREST to CategoryTone(Color(0xFF2C7B4D.toInt()), Color(0xFFE4F6EC.toInt()), Color(0xFF2E7A4E.toInt())),
        CategoryColor.AQUA to CategoryTone(Color(0xFF1F797F.toInt()), Color(0xFFE1F8F9.toInt()), Color(0xFF237E84.toInt())),
        CategoryColor.SKY to CategoryTone(Color(0xFF306AAE.toInt()), Color(0xFFE2ECF8.toInt()), Color(0xFF3976BE.toInt())),
        CategoryColor.INDIGO to CategoryTone(Color(0xFF484CAA.toInt()), Color(0xFFE5E6F5.toInt()), Color(0xFF4A4EA8.toInt())),
        CategoryColor.NAVY to CategoryTone(Color(0xFF29396D.toInt()), Color(0xFFE4E8F6.toInt()), Color(0xFF2B3A6B.toInt())),
        CategoryColor.PURPLE to CategoryTone(Color(0xFF7A48AA.toInt()), Color(0xFFEDE5F5.toInt()), Color(0xFF7A4AA8.toInt())),
        CategoryColor.PLUM to CategoryTone(Color(0xFF903D88.toInt()), Color(0xFFF5E5F3.toInt()), Color(0xFF8E3F86.toInt())),
        CategoryColor.MAGENTA to CategoryTone(Color(0xFFAB379B.toInt()), Color(0xFFF7E3F4.toInt()), Color(0xFFA83A99.toInt())),
        CategoryColor.PINK to CategoryTone(Color(0xFFAE3C76.toInt()), Color(0xFFF7E4ED.toInt()), Color(0xFFB8437E.toInt())),
        CategoryColor.BROWN to CategoryTone(Color(0xFF8C5A32.toInt()), Color(0xFFF6ECE4.toInt()), Color(0xFF8A5A34.toInt())),
        CategoryColor.SLATE to CategoryTone(Color(0xFF59667B.toInt()), Color(0xFFEAECF0.toInt()), Color(0xFF5A667A.toInt())),
        CategoryColor.GRAY to CategoryTone(Color(0xFF666A71.toInt()), Color(0xFFECEDEE.toInt()), Color(0xFF70747B.toInt())),
        CategoryColor.STRAWBERRY to CategoryTone(Color(0xFFA14E4E.toInt()), Color(0xFFFFEAEA.toInt()), Color(0xFFFF7B7B.toInt())),
        CategoryColor.CORALPINK to CategoryTone(Color(0xFF995662.toInt()), Color(0xFFFFEDF0.toInt()), Color(0xFFFF8FA3.toInt())),
        CategoryColor.PEACH to CategoryTone(Color(0xFF916447.toInt()), Color(0xFFFFF2EA.toInt()), Color(0xFFFFB07C.toInt())),
        CategoryColor.TANGERINE to CategoryTone(Color(0xFF995F29.toInt()), Color(0xFFFFF0E1.toInt()), Color(0xFFFF9F45.toInt())),
        CategoryColor.APRICOT to CategoryTone(Color(0xFF836A51.toInt()), Color(0xFFFFF7EF.toInt()), Color(0xFFFFCE9E.toInt())),
        CategoryColor.SUNSHINE to CategoryTone(Color(0xFF83671F.toInt()), Color(0xFFFFF6E0.toInt()), Color(0xFFFFC93C.toInt())),
        CategoryColor.LEMON to CategoryTone(Color(0xFF7C7234.toInt()), Color(0xFFFFFBE7.toInt()), Color(0xFFFFE96B.toInt())),
        CategoryColor.BUTTER to CategoryTone(Color(0xFF767152.toInt()), Color(0xFFFFFDF2.toInt()), Color(0xFFFFF3B0.toInt())),
        CategoryColor.LIMEGREEN to CategoryTone(Color(0xFF5F7430.toInt()), Color(0xFFF5FCE6.toInt()), Color(0xFFC3EE62.toInt())),
        CategoryColor.YOUNGGREEN to CategoryTone(Color(0xFF5A7942.toInt()), Color(0xFFF1FAEA.toInt()), Color(0xFFA6E07A.toInt())),
        CategoryColor.MINTGREEN to CategoryTone(Color(0xFF3C7B5B.toInt()), Color(0xFFE8FBF1.toInt()), Color(0xFF6FE3A8.toInt())),
        CategoryColor.SEAFOAM to CategoryTone(Color(0xFF3F756A.toInt()), Color(0xFFEAFBF7.toInt()), Color(0xFF7BE3CF.toInt())),
        CategoryColor.AQUABRIGHT to CategoryTone(Color(0xFF33797D.toInt()), Color(0xFFE5FAFB.toInt()), Color(0xFF5FE0E8.toInt())),
        CategoryColor.ICEBLUE to CategoryTone(Color(0xFF50777F.toInt()), Color(0xFFEFFBFE.toInt()), Color(0xFF9BE8F7.toInt())),
        CategoryColor.SKYBLUE to CategoryTone(Color(0xFF3B6E99.toInt()), Color(0xFFE6F4FF.toInt()), Color(0xFF63B8FF.toInt())),
        CategoryColor.BABYBLUE to CategoryTone(Color(0xFF58718A.toInt()), Color(0xFFF0F8FF.toInt()), Color(0xFFA3D2FF.toInt())),
        CategoryColor.PERIWINKLE to CategoryTone(Color(0xFF5864A1.toInt()), Color(0xFFEDEFFF.toInt()), Color(0xFF8C9EFF.toInt())),
        CategoryColor.BLUEBERRY to CategoryTone(Color(0xFF5465A8.toInt()), Color(0xFFE9EDFD.toInt()), Color(0xFF7890F0.toInt())),
        CategoryColor.LAVENDER to CategoryTone(Color(0xFF6F6399.toInt()), Color(0xFFF4F1FF.toInt()), Color(0xFFB9A6FF.toInt())),
        CategoryColor.LILAC to CategoryTone(Color(0xFF7A638B.toInt()), Color(0xFFF9F2FD.toInt()), Color(0xFFD7AEF5.toInt())),
        CategoryColor.ORCHID to CategoryTone(Color(0xFF925A88.toInt()), Color(0xFFFBEDF9.toInt()), Color(0xFFE88FD8.toInt())),
        CategoryColor.HOTPINK to CategoryTone(Color(0xFFA14672.toInt()), Color(0xFFFFE8F3.toInt()), Color(0xFFFF6FB5.toInt())),
        CategoryColor.ROSEPINK to CategoryTone(Color(0xFF915B72.toInt()), Color(0xFFFFF0F6.toInt()), Color(0xFFFFA0C8.toInt())),
        CategoryColor.CHERRYPINK to CategoryTone(Color(0xFFA1485E.toInt()), Color(0xFFFDE8ED.toInt()), Color(0xFFF26D8E.toInt())),
    ),
)

val darkKindColors = KindColors(
    dark = true,
    tones = mapOf(
        CategoryColor.BLUE to CategoryTone(Color(0xFFB5BDD9.toInt()), Color(0xFF282F45.toInt()), Color(0xFF3A4466.toInt())),
        CategoryColor.GREEN to CategoryTone(Color(0xFFB5D9CC.toInt()), Color(0xFF29453B.toInt()), Color(0xFF3B6656.toInt())),
        CategoryColor.ROSE to CategoryTone(Color(0xFFDEAFBC.toInt()), Color(0xFF4A242E.toInt()), Color(0xFF6E3343.toInt())),
        CategoryColor.VIOLET to CategoryTone(Color(0xFFBFB5D9.toInt()), Color(0xFF312945.toInt()), Color(0xFF473B66.toInt())),
        CategoryColor.AMBER to CategoryTone(Color(0xFFDECCAF.toInt()), Color(0xFF4D3C21.toInt()), Color(0xFF7D5B24.toInt())),
        CategoryColor.TEAL to CategoryTone(Color(0xFFAFD7DE.toInt()), Color(0xFF21464D.toInt()), Color(0xFF296B77.toInt())),
        CategoryColor.RED to CategoryTone(Color(0xFFDEB4AF.toInt()), Color(0xFF4D2521.toInt()), Color(0xFF7D2C24.toInt())),
        CategoryColor.CORAL to CategoryTone(Color(0xFFDEB9AF.toInt()), Color(0xFF4D2A21.toInt()), Color(0xFF7D3724.toInt())),
        CategoryColor.ORANGE to CategoryTone(Color(0xFFDEC6AF.toInt()), Color(0xFF4D3621.toInt()), Color(0xFF7D4F24.toInt())),
        CategoryColor.YELLOW to CategoryTone(Color(0xFFD8C897.toInt()), Color(0xFF4D4221.toInt()), Color(0xFF7D6724.toInt())),
        CategoryColor.LIME to CategoryTone(Color(0xFFC6D897.toInt()), Color(0xFF414D21.toInt()), Color(0xFF657D24.toInt())),
        CategoryColor.MINT to CategoryTone(Color(0xFFAFDED0.toInt()), Color(0xFF214D3F.toInt()), Color(0xFF277A60.toInt())),
        CategoryColor.FOREST to CategoryTone(Color(0xFFAFDEC3.toInt()), Color(0xFF214D33.toInt()), Color(0xFF2A764A.toInt())),
        CategoryColor.AQUA to CategoryTone(Color(0xFFAFDCDE.toInt()), Color(0xFF214A4D.toInt()), Color(0xFF24777D.toInt())),
        CategoryColor.SKY to CategoryTone(Color(0xFFAFC5DE.toInt()), Color(0xFF21354D.toInt()), Color(0xFF244D7D.toInt())),
        CategoryColor.INDIGO to CategoryTone(Color(0xFFAFB1DE.toInt()), Color(0xFF22234C.toInt()), Color(0xFF303271.toInt())),
        CategoryColor.NAVY to CategoryTone(Color(0xFFAFBADE.toInt()), Color(0xFF212B4D.toInt()), Color(0xFF2C3D74.toInt())),
        CategoryColor.PURPLE to CategoryTone(Color(0xFFC7AFDE.toInt()), Color(0xFF37224C.toInt()), Color(0xFF513071.toInt())),
        CategoryColor.PLUM to CategoryTone(Color(0xFFDEAFDA.toInt()), Color(0xFF4C2248.toInt()), Color(0xFF71306A.toInt())),
        CategoryColor.MAGENTA to CategoryTone(Color(0xFFDEAFD8.toInt()), Color(0xFF4D2147.toInt()), Color(0xFF79276E.toInt())),
        CategoryColor.PINK to CategoryTone(Color(0xFFDEAFC7.toInt()), Color(0xFF4D2137.toInt()), Color(0xFF782951.toInt())),
        CategoryColor.BROWN to CategoryTone(Color(0xFFDEC4AF.toInt()), Color(0xFF4D3421.toInt()), Color(0xFF774C2A.toInt())),
        CategoryColor.SLATE to CategoryTone(Color(0xFFBCC4D1.toInt()), Color(0xFF2F353F.toInt()), Color(0xFF444D5D.toInt())),
        CategoryColor.GRAY to CategoryTone(Color(0xFFC4C6CA.toInt()), Color(0xFF343639.toInt()), Color(0xFF4C4F54.toInt())),
        CategoryColor.STRAWBERRY to CategoryTone(Color(0xFFFF7B7B.toInt()), Color(0xFF482D32.toInt()), Color(0xFFB05555.toInt())),
        CategoryColor.CORALPINK to CategoryTone(Color(0xFFFF8FA3.toInt()), Color(0xFF48313A.toInt()), Color(0xFFA55D6A.toInt())),
        CategoryColor.PEACH to CategoryTone(Color(0xFFFFB07C.toInt()), Color(0xFF483832.toInt()), Color(0xFF926547.toInt())),
        CategoryColor.TANGERINE to CategoryTone(Color(0xFFFF9F45.toInt()), Color(0xFF483527.toInt()), Color(0xFF9B612A.toInt())),
        CategoryColor.APRICOT to CategoryTone(Color(0xFFFFCE9E.toInt()), Color(0xFF483E39.toInt()), Color(0xFF896F55.toInt())),
        CategoryColor.SUNSHINE to CategoryTone(Color(0xFFFFC93C.toInt()), Color(0xFF483D26.toInt()), Color(0xFF896C20.toInt())),
        CategoryColor.LEMON to CategoryTone(Color(0xFFFFE96B.toInt()), Color(0xFF48432F.toInt()), Color(0xFF796F33.toInt())),
        CategoryColor.BUTTER to CategoryTone(Color(0xFFFFF3B0.toInt()), Color(0xFF48453D.toInt()), Color(0xFF797454.toInt())),
        CategoryColor.LIMEGREEN to CategoryTone(Color(0xFFC3EE62.toInt()), Color(0xFF3C442D.toInt()), Color(0xFF637832.toInt())),
        CategoryColor.YOUNGGREEN to CategoryTone(Color(0xFFA6E07A.toInt()), Color(0xFF364232.toInt()), Color(0xFF597942.toInt())),
        CategoryColor.MINTGREEN to CategoryTone(Color(0xFF6FE3A8.toInt()), Color(0xFF2B423B.toInt()), Color(0xFF3C7A5A.toInt())),
        CategoryColor.SEAFOAM to CategoryTone(Color(0xFF7BE3CF.toInt()), Color(0xFF2D4243.toInt()), Color(0xFF427A6F.toInt())),
        CategoryColor.AQUABRIGHT to CategoryTone(Color(0xFF5FE0E8.toInt()), Color(0xFF284248.toInt()), Color(0xFF33797D.toInt())),
        CategoryColor.ICEBLUE to CategoryTone(Color(0xFF9BE8F7.toInt()), Color(0xFF34434B.toInt()), Color(0xFF4E757D.toInt())),
        CategoryColor.SKYBLUE to CategoryTone(Color(0xFF63B8FF.toInt()), Color(0xFF293A4D.toInt()), Color(0xFF4077A5.toInt())),
        CategoryColor.BABYBLUE to CategoryTone(Color(0xFFA3D2FF.toInt()), Color(0xFF353F4D.toInt()), Color(0xFF587189.toInt())),
        CategoryColor.PERIWINKLE to CategoryTone(Color(0xFF8C9EFF.toInt()), Color(0xFF31344D.toInt()), Color(0xFF616DB0.toInt())),
        CategoryColor.BLUEBERRY to CategoryTone(Color(0xFF8198F1.toInt()), Color(0xFF2D324A.toInt()), Color(0xFF586AB0.toInt())),
        CategoryColor.LAVENDER to CategoryTone(Color(0xFFB9A6FF.toInt()), Color(0xFF3A364D.toInt()), Color(0xFF786CA5.toInt())),
        CategoryColor.LILAC to CategoryTone(Color(0xFFD7AEF5.toInt()), Color(0xFF40384B.toInt()), Color(0xFF836A95.toInt())),
        CategoryColor.ORCHID to CategoryTone(Color(0xFFE88FD8.toInt()), Color(0xFF433145.toInt()), Color(0xFF965D8C.toInt())),
        CategoryColor.HOTPINK to CategoryTone(Color(0xFFFF6FB5.toInt()), Color(0xFF482B3E.toInt()), Color(0xFFB04D7D.toInt())),
        CategoryColor.ROSEPINK to CategoryTone(Color(0xFFFFA0C8.toInt()), Color(0xFF483542.toInt()), Color(0xFF9B627A.toInt())),
        CategoryColor.CHERRYPINK to CategoryTone(Color(0xFFF37393.toInt()), Color(0xFF452B36.toInt()), Color(0xFFB25068.toInt())),
    ),
)

/** 분류의 글자색·배경 알약색. 분류를 못 찾으면 기본(파랑)으로 칠한다. */
fun categoryColors(category: EventCategory?, colors: KindColors): Pair<Color, Color> {
    val tone = colors.tone(category?.color ?: CategoryColor.BLUE)
    return tone.fg to tone.container
}

/** 분류별 달력 막대 바탕색. */
fun kindBarColor(category: EventCategory?, colors: KindColors): Color =
    colors.tone(category?.color ?: CategoryColor.BLUE).bar

@Composable
fun CalendarTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
