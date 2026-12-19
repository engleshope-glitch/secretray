package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 오늘 강조(v1.2.2 → 칸 채움 v1.2.4) 규칙 검증 — 앱 달력·월간 위젯·미리보기가 함께 쓰는 값이다.
 *
 * 강조는 **은은해야** 하므로(채움 20% 안팎) 눈에 튀지 않는 범위를 지키고,
 * 그럼에도 날짜 숫자는 배경과 충분한 대비(WCAG AA 4.5:1 이상)를 유지하며,
 * 채운 칸이 배경과는 한눈에 구분되는지 확인한다.
 */
class TodayStyleTest {

    /* v1.2.17 — 위젯 강조색이 앱 primary(#4F46E5)와 다크 primary(#A5B4FC)로 통일됐다 */
    private val accentLight = 0xFF4F46E5.toInt()
    private val accentDark = 0xFFA5B4FC.toInt()

    private fun alphaOf(color: Int): Int = (color ushr 24) and 0xFF

    private fun rgbOf(color: Int): Int = color and 0x00FFFFFF

    @Test
    fun `채움색은 강조색 RGB 를 그대로 두고 알파만 옅게 준다`() {
        for (accent in listOf(accentLight, accentDark)) {
            val fill = TodayStyle.fillArgb(accent)
            assertEquals(rgbOf(accent), rgbOf(fill))
            val alpha = alphaOf(fill) / 255f
            assertEquals(TodayStyle.FILL_ALPHA, alpha, 0.01f)
            // 칸 전체를 채우므로 10% 보다는 진하되, 30% 를 넘으면 일정 막대 색과 섞여 탁해진다.
            assertTrue("채움 알파가 너무 옅다: $alpha", alpha >= 0.15f)
            assertTrue("채움 알파가 너무 진하다: $alpha", alpha <= 0.30f)
        }
    }

    @Test
    fun `고른 날짜 테두리는 오늘 채움보다 옅고 반투명이다`() {
        val fill = alphaOf(TodayStyle.fillArgb(accentLight))
        val selected = alphaOf(TodayStyle.selectedRingArgb(accentLight))
        assertTrue("고른 날짜 테두리가 반투명이어야 한다", selected < 255)
        assertTrue("고른 날짜 테두리가 20% 아래면 보이지 않는다", selected / 255f >= 0.2f)
        assertTrue("테두리는 채움보다 옅어야 오늘 칸이 도드라진다", selected < fill + 255 / 3)
    }

    @Test
    fun `오늘 칸 배경은 칸 폭 안에 들어가고 칸 높이를 채운다`() {
        val density = 2f
        val columnPx = 48f
        val cellPx = 120f
        val bounds = TodayStyle.cellBounds(column = 3, columnPx = columnPx, heightPx = cellPx, density = density)
        val left = bounds[0]
        val top = bounds[1]
        val right = bounds[2]
        val bottom = bounds[3]
        // 그 칸(3번째) 안에 있고, 이웃한 칸(2·4번째)을 침범하지 않는다.
        assertTrue(left >= columnPx * 3)
        assertTrue(right <= columnPx * 4)
        assertTrue(right > left)
        // 위아래는 살짝 띄우되 칸 높이를 거의 다 채운다(칸 전체 강조).
        assertTrue(top > 0f)
        assertTrue(bottom < cellPx)
        assertTrue("칸 높이의 90% 이상을 채워야 한다", (bottom - top) >= cellPx * 0.9f)
        // 모서리는 둥글게 — 0 보다 크고 칸 높이의 절반보다 작다.
        val corner = TodayStyle.cornerPx(density)
        assertTrue(corner > 0f)
        assertTrue(corner <= cellPx / 2f)
        // 밀도가 없거나 칸이 아주 좁아도 사각형은 뒤집히지 않는다.
        val tiny = TodayStyle.cellBounds(0, 2f, 3f, 0f)
        assertTrue(tiny[2] > tiny[0])
        assertTrue(tiny[3] > tiny[1])
    }

    @Test
    fun `오늘 숫자는 라이트·다크·투명 위젯에서 모두 읽힌다`() {
        val cases = listOf(
            // 이름, 위젯 스타일, 기기 다크 모드, 배경화면 다크, 칸 아래 바탕색(투명 위젯일 때)
            Quad("라이트 불투명", WidgetStyle(theme = WidgetThemeChoice.LIGHT), false, null, 0xFFFFFFFF.toInt()),
            Quad("다크 불투명", WidgetStyle(theme = WidgetThemeChoice.DARK), true, null, 0xFF1C1C21.toInt()),
            Quad(
                "투명 · 어두운 배경화면",
                WidgetStyle(theme = WidgetThemeChoice.SYSTEM, transparency = WidgetTransparency.CLEAR),
                false,
                true,
                0xFF101014.toInt(),
            ),
            Quad(
                "투명 · 밝은 배경화면",
                WidgetStyle(theme = WidgetThemeChoice.SYSTEM, transparency = WidgetTransparency.CLEAR),
                false,
                false,
                0xFFF7F7FA.toInt(),
            ),
            Quad(
                "흰 글자 고정",
                WidgetStyle(theme = WidgetThemeChoice.DARK, textColor = WidgetTextColor.WHITE),
                true,
                null,
                0xFF1C1C21.toInt(),
            ),
            Quad(
                "검정 글자 고정",
                WidgetStyle(theme = WidgetThemeChoice.LIGHT, textColor = WidgetTextColor.BLACK),
                false,
                null,
                0xFFFFFFFF.toInt(),
            ),
        )
        for (case in cases) {
            val palette = WidgetStyles.resolve(case.style, case.systemDark, case.wallpaperDark)
            val under = if (palette.alpha == 0) case.wallpaper else palette.background
            // 오늘 칸(파스텔 반투명 강조색)을 바탕 위에 얹은 실제 색.
            val cell = composite(TodayStyle.fillArgb(palette.accent), under)
            val ratio = contrast(palette.todayText or 0xFF000000.toInt(), cell)
            assertTrue(
                "${case.name}: 오늘 숫자 대비 ${"%.1f".format(ratio)}:1 이 너무 낮다",
                ratio >= 4.5,
            )
            // 채운 칸 자체도 바탕과 한눈에 달라 보여야 오늘이 표시된다(채널 차이 12 이상).
            assertTrue("${case.name}: 오늘 칸이 바탕과 구분되지 않는다", channelGap(cell, under) >= 12)
        }
    }

    private data class Quad(
        val name: String,
        val style: WidgetStyle,
        val systemDark: Boolean,
        val wallpaperDark: Boolean?,
        val wallpaper: Int,
    )

    /** 반투명 [fg] 를 불투명 [bg] 위에 얹은 색. */
    private fun composite(fg: Int, bg: Int): Int {
        val a = alphaOf(fg) / 255f
        fun blend(shift: Int): Int {
            val f = (fg ushr shift) and 0xFF
            val b = (bg ushr shift) and 0xFF
            return Math.round(f * a + b * (1f - a))
        }
        return (0xFF shl 24) or (blend(16) shl 16) or (blend(8) shl 8) or blend(0)
    }

    /** 두 색에서 가장 크게 벌어진 채널 차이. */
    private fun channelGap(a: Int, b: Int): Int {
        fun ch(color: Int, shift: Int): Int = (color ushr shift) and 0xFF
        return maxOf(
            Math.abs(ch(a, 16) - ch(b, 16)),
            Math.abs(ch(a, 8) - ch(b, 8)),
            Math.abs(ch(a, 0) - ch(b, 0)),
        )
    }

    private fun luminance(color: Int): Double {
        fun channel(shift: Int): Double {
            val c = ((color ushr shift) and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    private fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        val hi = maxOf(la, lb)
        val lo = minOf(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }
}
