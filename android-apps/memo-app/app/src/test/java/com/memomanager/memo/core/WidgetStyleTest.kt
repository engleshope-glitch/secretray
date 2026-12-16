package com.memomanager.memo.core

import com.memomanager.memo.widget.WallpaperContrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 위젯 스타일(v1.0.3)의 ARGB 계산 검증.
 *
 * 설정 화면의 미리보기와 홈 화면 위젯이 **같은 함수**([WidgetStyle])로 색을 얻으므로,
 * 여기서 색을 고정해 두면 둘이 어긋나지 않는다.
 */
class WidgetStyleTest {

    private fun alphaOf(argb: Int): Int = (argb ushr 24) and 0xFF

    private fun rgbOf(argb: Int): Int = argb and 0xFFFFFF

    /** sp 비교는 부동소수 오차를 허용한다. */
    private fun assertSp(expected: Float, actual: Float) = assertEquals(expected, actual, 0.001f)

    // ------------------------------ 기본값 ------------------------------

    @Test
    fun `기본값은 v1_0_2 와 같은 불투명 시스템 자동이다`() {
        val style = WidgetStyle.DEFAULT
        assertEquals(WidgetTransparency.OPAQUE, style.transparency)
        assertEquals(WidgetTheme.SYSTEM, style.theme)
        assertEquals(WidgetTextColor.AUTO, style.textColor)
    }

    @Test
    fun `기본 위젯은 시스템 테마를 따르고 바탕이 불투명하다`() {
        val style = WidgetStyle.DEFAULT
        assertEquals(0xFFFFFFFF.toInt(), style.backgroundArgb(systemDark = false))
        assertEquals(0xFF1C1C21.toInt(), style.backgroundArgb(systemDark = true))
        // v1.0.2 위젯의 글자색(values / values-night)과 같은 값.
        assertEquals(0xFF1B1B1F.toInt(), style.titleArgb(systemDark = false))
        assertEquals(0xFF2A2A31.toInt(), style.textArgb(systemDark = false))
        assertEquals(0xFF74747F.toInt(), style.subArgb(systemDark = false))
        assertEquals(0xFFF3F3F6.toInt(), style.titleArgb(systemDark = true))
        assertEquals(0xFFE4E4EA.toInt(), style.textArgb(systemDark = true))
        assertEquals(0xFF9A9AA6.toInt(), style.subArgb(systemDark = true))
    }

    // ------------------------------ 투명도 ------------------------------

    @Test
    fun `투명도 알파는 0 128 255 다`() {
        assertEquals(0, WidgetTransparency.TRANSPARENT.alpha)
        assertEquals(128, WidgetTransparency.SEMI.alpha)
        assertEquals(255, WidgetTransparency.OPAQUE.alpha)
        assertEquals(0, WidgetTransparency.TRANSPARENT.percent)
        assertEquals(50, WidgetTransparency.SEMI.percent)
        assertEquals(100, WidgetTransparency.OPAQUE.percent)
    }

    @Test
    fun `투명 배경은 알파 0 이고 테마 바탕색은 그대로다`() {
        val transparent = WidgetStyle(transparency = WidgetTransparency.TRANSPARENT)
        val light = transparent.backgroundArgb(systemDark = false)
        val dark = transparent.backgroundArgb(systemDark = true)
        assertEquals(0, alphaOf(light))
        assertEquals(0, alphaOf(dark))
        assertEquals(0xFFFFFF, rgbOf(light))
        assertEquals(0x1C1C21, rgbOf(dark))
    }

    @Test
    fun `반투명 배경은 알파 128 이다`() {
        val semi = WidgetStyle(transparency = WidgetTransparency.SEMI)
        assertEquals(0x80FFFFFF.toInt(), semi.backgroundArgb(systemDark = false))
        assertEquals(0x801C1C21.toInt(), semi.backgroundArgb(systemDark = true))
    }

    @Test
    fun `불투명 배경은 알파 255 다`() {
        val opaque = WidgetStyle(transparency = WidgetTransparency.OPAQUE)
        assertEquals(0xFF, alphaOf(opaque.backgroundArgb(systemDark = false)))
        assertEquals(0xFF, alphaOf(opaque.backgroundArgb(systemDark = true)))
    }

    @Test
    fun `투명도를 바꿔도 글자색은 흐려지지 않는다`() {
        // 투명도는 배경 그림의 알파로만 준다 — 글자는 항상 불투명(255)이어야 읽힌다.
        for (transparency in WidgetTransparency.entries) {
            val style = WidgetStyle(transparency = transparency)
            for (dark in listOf(false, true)) {
                assertEquals(255, alphaOf(style.titleArgb(dark)))
                assertEquals(255, alphaOf(style.textArgb(dark)))
                assertNotEquals(0, alphaOf(style.subArgb(dark)))
            }
        }
    }

    // ------------------------------ 테마 ------------------------------

    @Test
    fun `시스템 테마는 기기 다크 여부를 따른다`() {
        val style = WidgetStyle(theme = WidgetTheme.SYSTEM)
        assertTrue(!style.isDark(systemDark = false))
        assertTrue(style.isDark(systemDark = true))
    }

    @Test
    fun `라이트 테마는 다크 기기에서도 밝게 그린다`() {
        val style = WidgetStyle(theme = WidgetTheme.LIGHT)
        assertTrue(!style.isDark(systemDark = true))
        assertEquals(0xFFFFFFFF.toInt(), style.backgroundArgb(systemDark = true))
        assertEquals(0xFF1B1B1F.toInt(), style.titleArgb(systemDark = true))
    }

    @Test
    fun `다크 테마는 라이트 기기에서도 어둡게 그린다`() {
        val style = WidgetStyle(theme = WidgetTheme.DARK)
        assertTrue(style.isDark(systemDark = false))
        assertEquals(0xFF1C1C21.toInt(), style.backgroundArgb(systemDark = false))
        assertEquals(0xFFF3F3F6.toInt(), style.titleArgb(systemDark = false))
    }

    // ------------------------------ 글자색 ------------------------------

    @Test
    fun `흰색 글자는 테마와 상관없이 흰색이다`() {
        val style = WidgetStyle(textColor = WidgetTextColor.WHITE)
        for (dark in listOf(false, true)) {
            assertEquals(0xFFFFFFFF.toInt(), style.titleArgb(dark))
            assertEquals(0xFFFFFFFF.toInt(), style.textArgb(dark))
            // 날짜·아이콘은 한 단계 옅은 흰색.
            assertEquals(0xCCFFFFFF.toInt(), style.subArgb(dark))
        }
    }

    @Test
    fun `검정 글자는 테마와 상관없이 검정이다`() {
        val style = WidgetStyle(textColor = WidgetTextColor.BLACK)
        for (dark in listOf(false, true)) {
            assertEquals(0xFF000000.toInt(), style.titleArgb(dark))
            assertEquals(0xFF000000.toInt(), style.textArgb(dark))
            assertEquals(0x99000000.toInt(), style.subArgb(dark))
        }
    }

    @Test
    fun `자동 글자는 배경 테마의 색을 쓴다`() {
        val lightTheme = WidgetStyle(theme = WidgetTheme.LIGHT, textColor = WidgetTextColor.AUTO)
        assertEquals(0xFF2A2A31.toInt(), lightTheme.textArgb(systemDark = true))
        val darkTheme = WidgetStyle(theme = WidgetTheme.DARK, textColor = WidgetTextColor.AUTO)
        assertEquals(0xFFE4E4EA.toInt(), darkTheme.textArgb(systemDark = false))
    }

    @Test
    fun `새로고침 아이콘 색은 날짜 색과 같다`() {
        val styles = listOf(
            WidgetStyle(),
            WidgetStyle(textColor = WidgetTextColor.WHITE),
            WidgetStyle(textColor = WidgetTextColor.BLACK),
            WidgetStyle(theme = WidgetTheme.DARK),
        )
        for (style in styles) {
            for (dark in listOf(false, true)) {
                assertEquals(style.subArgb(dark), style.iconArgb(dark))
            }
        }
    }

    // ------------------------------ 테두리 ------------------------------

    @Test
    fun `테두리는 반투명과 불투명에서 테마 색으로 남는다`() {
        for (transparency in listOf(WidgetTransparency.SEMI, WidgetTransparency.OPAQUE)) {
            val light = WidgetStyle(transparency = transparency, theme = WidgetTheme.LIGHT)
            val dark = WidgetStyle(transparency = transparency, theme = WidgetTheme.DARK)
            assertEquals(0x1F20212B, light.strokeArgb(systemDark = false))
            assertEquals(0x33FFFFFF, dark.strokeArgb(systemDark = false))
        }
    }

    @Test
    fun `투명 0퍼센트에는 테두리가 없다`() {
        // v1.0.5 — 할일관리와 같이 0% 는 배경도 테두리도 없이 완전히 투명하다(실기기 피드백).
        for (theme in WidgetTheme.entries) {
            for (systemDark in listOf(false, true)) {
                for (wallpaperDark in listOf(null, false, true)) {
                    val style = WidgetStyle(transparency = WidgetTransparency.TRANSPARENT, theme = theme)
                    assertEquals(
                        "$theme 시스템다크=$systemDark 배경화면=$wallpaperDark",
                        0x00000000,
                        style.strokeArgb(systemDark, wallpaperDark),
                    )
                }
            }
        }
    }

    // ------------------------------ 저장값 ------------------------------

    @Test
    fun `저장값에서 그대로 되살린다`() {
        val style = WidgetStyle.of(
            transparency = "semi",
            theme = "dark",
            textColor = "white",
        )
        assertEquals(WidgetTransparency.SEMI, style.transparency)
        assertEquals(WidgetTheme.DARK, style.theme)
        assertEquals(WidgetTextColor.WHITE, style.textColor)
    }

    @Test
    fun `모르는 저장값과 빈 값은 기본값으로 읽는다`() {
        val style = WidgetStyle.of(null, "", "보라색")
        assertEquals(WidgetStyle.DEFAULT, style)
        assertEquals(WidgetTransparency.OPAQUE, style.transparency)
        assertEquals(WidgetTheme.SYSTEM, style.theme)
        assertEquals(WidgetTextColor.AUTO, style.textColor)
    }

    @Test
    fun `모든 선택지의 저장 이름이 서로 다르고 왕복한다`() {
        val wires = WidgetTransparency.entries.map { it.wire } +
            WidgetTheme.entries.map { it.wire } +
            WidgetTextColor.entries.map { it.wire }
        assertEquals(wires.size, wires.toSet().size)

        for (item in WidgetTransparency.entries) {
            assertEquals(item, WidgetTransparency.of(item.wire))
        }
        for (item in WidgetTheme.entries) {
            assertEquals(item, WidgetTheme.of(item.wire))
        }
        for (item in WidgetTextColor.entries) {
            assertEquals(item, WidgetTextColor.of(item.wire))
        }
    }

    @Test
    fun `설정 화면에 보여 줄 이름에 투명도 퍼센트가 들어 있다`() {
        assertEquals("투명 (0%)", WidgetTransparency.TRANSPARENT.optionLabel)
        assertEquals("반투명 (50%)", WidgetTransparency.SEMI.optionLabel)
        assertEquals("불투명 (100%)", WidgetTransparency.OPAQUE.optionLabel)
    }

    // --------------------- v1.0.4: 어두운 배경 위의 자동 글자색 ---------------------

    @Test
    fun `다크 테마는 투명도와 상관없이 흰색 계열 글자다`() {
        // v1.0.3 버그: 다크 테마인데도 검정 글자가 나와 어두운 배경 위에서 보이지 않았다.
        // 다크 테마는 0%·50%·100% 모두 흰색 계열이어야 한다(시스템이 라이트든 다크든).
        for (systemDark in listOf(false, true)) {
            for (transparency in WidgetTransparency.entries) {
                val style = WidgetStyle(theme = WidgetTheme.DARK, transparency = transparency)
                assertTrue(style.backgroundIsDark(systemDark))
                for (wallpaperDark in listOf(null, false, true)) {
                    assertEquals(
                        "다크 테마 $transparency 시스템다크=$systemDark 배경화면=$wallpaperDark",
                        0xFFF3F3F6.toInt(),
                        style.titleArgb(systemDark, wallpaperDark),
                    )
                    assertEquals(0xFFE4E4EA.toInt(), style.textArgb(systemDark, wallpaperDark))
                    assertEquals(0xFF9A9AA6.toInt(), style.subArgb(systemDark, wallpaperDark))
                    assertEquals(style.subArgb(systemDark, wallpaperDark), style.iconArgb(systemDark, wallpaperDark))
                }
            }
        }
    }

    @Test
    fun `시스템 테마와 다크모드도 투명도와 상관없이 흰색 계열 글자다`() {
        for (transparency in WidgetTransparency.entries) {
            val style = WidgetStyle(theme = WidgetTheme.SYSTEM, transparency = transparency)
            for (wallpaperDark in listOf(null, false, true)) {
                assertTrue(style.backgroundIsDark(systemDark = true, wallpaperDark = wallpaperDark))
                assertEquals(0xFFF3F3F6.toInt(), style.titleArgb(systemDark = true, wallpaperDark = wallpaperDark))
                assertEquals(0xFFE4E4EA.toInt(), style.textArgb(systemDark = true, wallpaperDark = wallpaperDark))
                assertEquals(0xFF9A9AA6.toInt(), style.subArgb(systemDark = true, wallpaperDark = wallpaperDark))
            }
        }
    }

    @Test
    fun `투명 위젯이 어두운 배경화면 위에 놓이면 자동 글자가 흰색이다`() {
        // 라이트 모드 + 시스템 테마 + 투명 0% + 어두운 배경화면 — v1.0.3 에서 검정 글자가 나오던 조합.
        val style = WidgetStyle(transparency = WidgetTransparency.TRANSPARENT, theme = WidgetTheme.SYSTEM)
        assertTrue(style.backgroundIsDark(systemDark = false, wallpaperDark = true))
        assertEquals(0xFFF3F3F6.toInt(), style.titleArgb(systemDark = false, wallpaperDark = true))
        assertEquals(0xFFE4E4EA.toInt(), style.textArgb(systemDark = false, wallpaperDark = true))
        assertEquals(0xFF9A9AA6.toInt(), style.subArgb(systemDark = false, wallpaperDark = true))
    }

    @Test
    fun `투명 위젯이 밝은 배경화면 위에 놓이면 자동 글자가 검정 계열이다`() {
        val style = WidgetStyle(transparency = WidgetTransparency.TRANSPARENT, theme = WidgetTheme.SYSTEM)
        assertTrue(!style.backgroundIsDark(systemDark = false, wallpaperDark = false))
        assertEquals(0xFF1B1B1F.toInt(), style.titleArgb(systemDark = false, wallpaperDark = false))
        assertEquals(0xFF2A2A31.toInt(), style.textArgb(systemDark = false, wallpaperDark = false))
        assertEquals(0xFF74747F.toInt(), style.subArgb(systemDark = false, wallpaperDark = false))
    }

    @Test
    fun `배경화면 밝기를 모르면 시스템 다크 여부로 돌아간다`() {
        val transparent = WidgetStyle(transparency = WidgetTransparency.TRANSPARENT, theme = WidgetTheme.SYSTEM)
        assertEquals(0xFFF3F3F6.toInt(), transparent.titleArgb(systemDark = true, wallpaperDark = null))
        assertEquals(0xFF1B1B1F.toInt(), transparent.titleArgb(systemDark = false, wallpaperDark = null))
    }

    @Test
    fun `불투명과 반투명은 배경화면을 보지 않는다`() {
        for (transparency in listOf(WidgetTransparency.SEMI, WidgetTransparency.OPAQUE)) {
            val style = WidgetStyle(transparency = transparency, theme = WidgetTheme.SYSTEM)
            assertTrue(!style.backgroundIsDark(systemDark = false, wallpaperDark = true))
            assertEquals(0xFF1B1B1F.toInt(), style.titleArgb(systemDark = false, wallpaperDark = true))
        }
    }

    @Test
    fun `라이트 테마는 어두운 배경화면에서도 검정 계열이다`() {
        // 사용자가 고른 테마는 존중한다(투명 0% 라도 라이트를 고르면 검정 글자).
        val style = WidgetStyle(transparency = WidgetTransparency.TRANSPARENT, theme = WidgetTheme.LIGHT)
        assertTrue(!style.backgroundIsDark(systemDark = true, wallpaperDark = true))
        assertEquals(0xFF1B1B1F.toInt(), style.titleArgb(systemDark = true, wallpaperDark = true))
    }

    @Test
    fun `배경화면은 0퍼센트 시스템 테마 라이트모드 자동일 때만 읽는다`() {
        val reads = WidgetStyle(transparency = WidgetTransparency.TRANSPARENT, theme = WidgetTheme.SYSTEM)
        assertTrue(reads.needsWallpaperContrast(systemDark = false))
        assertTrue(!reads.needsWallpaperContrast(systemDark = true))
        assertTrue(!reads.copy(transparency = WidgetTransparency.SEMI).needsWallpaperContrast(systemDark = false))
        assertTrue(!reads.copy(theme = WidgetTheme.LIGHT).needsWallpaperContrast(systemDark = false))
        assertTrue(!reads.copy(theme = WidgetTheme.DARK).needsWallpaperContrast(systemDark = false))
        assertTrue(!reads.copy(textColor = WidgetTextColor.WHITE).needsWallpaperContrast(systemDark = false))
        assertTrue(!reads.copy(textColor = WidgetTextColor.BLACK).needsWallpaperContrast(systemDark = false))
    }

    @Test
    fun `투명 0퍼센트에는 테두리 색이 없다`() {
        // v1.0.5 — 0% 는 테두리까지 완전히 지워 배경화면만 비친다(할일관리와 같은 동작).
        val style = WidgetStyle(transparency = WidgetTransparency.TRANSPARENT, theme = WidgetTheme.SYSTEM)
        assertEquals(0, style.strokeArgb(systemDark = false, wallpaperDark = true))
        assertEquals(0, style.strokeArgb(systemDark = false, wallpaperDark = false))
        val dark = WidgetStyle(transparency = WidgetTransparency.TRANSPARENT, theme = WidgetTheme.DARK)
        assertEquals(0, dark.strokeArgb(systemDark = false, wallpaperDark = false))
    }

    @Test
    fun `자동 글자색은 어떤 조합에서도 바탕과 4_5 대 1 이상 대비를 낸다`() {
        // WCAG 본문 기준(4.5:1). 투명도 × 테마 × 기기 다크 × 배경화면 밝기의 모든 조합에서
        // 제목·문구·날짜·아이콘 색이 실제 바탕색과 충분히 대비되는지 한 번에 확인한다.
        for (transparency in WidgetTransparency.entries) {
            for (theme in WidgetTheme.entries) {
                for (systemDark in listOf(false, true)) {
                    for (wallpaperDark in listOf(null, false, true)) {
                        val style = WidgetStyle(transparency, theme, WidgetTextColor.AUTO)
                        val dark = style.backgroundIsDark(systemDark, wallpaperDark)
                        val backdrop = if (dark) 0x1C1C21 else 0xFFFFFF
                        val l = WallpaperContrast.luminance(backdrop)
                        val colors = mapOf(
                            "제목" to style.titleArgb(systemDark, wallpaperDark),
                            "문구" to style.textArgb(systemDark, wallpaperDark),
                            "날짜" to style.subArgb(systemDark, wallpaperDark),
                            "아이콘" to style.iconArgb(systemDark, wallpaperDark),
                        )
                        for ((name, argb) in colors) {
                            val ratio = WallpaperContrast.contrast(l, WallpaperContrast.luminance(argb))
                            assertTrue(
                                "$transparency/$theme 시스템다크=$systemDark 배경화면=$wallpaperDark $name 대비=${ratio}",
                                ratio >= 4.5,
                            )
                        }
                    }
                }
            }
        }
    }

    // ----------------------------- 글자 크기 (v1.0.4) -----------------------------

    @Test
    fun `글자 크기 기본은 보통이고 네 단계 배율을 쓴다`() {
        assertEquals(WidgetFontSize.NORMAL, WidgetStyle.DEFAULT.fontSize)
        assertSp(0.85f, WidgetFontSize.SMALL.scale)
        assertSp(1.0f, WidgetFontSize.NORMAL.scale)
        assertSp(1.15f, WidgetFontSize.LARGE.scale)
        assertSp(1.3f, WidgetFontSize.XLARGE.scale)
        // v1.0.6 — 할일관리·일정관리와 같은 4단계.
        assertEquals(4, WidgetFontSize.entries.size)
    }

    @Test
    fun `글자 크기 sp 계산은 0_1sp 단위로 반올림한다`() {
        val small = WidgetStyle(fontSize = WidgetFontSize.SMALL)
        assertSp(13.6f, small.scaledSp(WidgetTextSize.TITLE_SP)) // 16 × 0.85 = 13.6
        assertSp(11.1f, small.scaledSp(WidgetTextSize.COUNT_SP)) // 13 × 0.85 = 11.05 → 11.1
        assertSp(12.6f, small.scaledSp(WidgetTextSize.MEMO_SP)) // 14.8 × 0.85 = 12.58 → 12.6
        assertSp(10.6f, small.scaledSp(WidgetTextSize.DATE_SP)) // 12.5 × 0.85 = 10.625 → 10.6

        val normal = WidgetStyle(fontSize = WidgetFontSize.NORMAL)
        assertSp(16.0f, normal.scaledSp(WidgetTextSize.TITLE_SP))
        assertSp(14.8f, normal.scaledSp(WidgetTextSize.MEMO_SP))

        val large = WidgetStyle(fontSize = WidgetFontSize.LARGE)
        assertSp(18.4f, large.scaledSp(WidgetTextSize.TITLE_SP)) // 16 × 1.15 = 18.4
        assertSp(17.0f, large.scaledSp(WidgetTextSize.MEMO_SP)) // 14.8 × 1.15 = 17.02 → 17.0

        val huge = WidgetStyle(fontSize = WidgetFontSize.XLARGE)
        assertSp(20.8f, huge.scaledSp(WidgetTextSize.TITLE_SP)) // 16 × 1.3 = 20.8
        assertSp(19.2f, huge.scaledSp(WidgetTextSize.MEMO_SP)) // 14.8 × 1.3 = 19.24 → 19.2
    }

    @Test
    fun `메모 문구 크기는 작게부터 아주 크게까지 네 단계 목표 범위에 든다`() {
        // 실기기에서 시원하게 읽히는 수준: 작게 12.4~12.7 · 보통 14.5~15 · 크게 16.5~17 · 아주 크게 19~19.5
        // `작게` 는 v1.0.4 의 보통(12.5sp)과 비슷해 위젯이 빽빽해진다.
        assertTrue(WidgetStyle(fontSize = WidgetFontSize.SMALL).scaledSp(WidgetTextSize.MEMO_SP) in 12.4f..12.7f)
        assertTrue(WidgetStyle(fontSize = WidgetFontSize.NORMAL).scaledSp(WidgetTextSize.MEMO_SP) in 14.5f..15f)
        assertTrue(WidgetStyle(fontSize = WidgetFontSize.LARGE).scaledSp(WidgetTextSize.MEMO_SP) in 16.5f..17f)
        assertTrue(WidgetStyle(fontSize = WidgetFontSize.XLARGE).scaledSp(WidgetTextSize.MEMO_SP) in 19f..19.5f)
    }

    @Test
    fun `글자 크기는 투명도 테마 글자색과 상관없이 같은 값이다`() {
        for (transparency in WidgetTransparency.entries) {
            for (theme in WidgetTheme.entries) {
                for (textColor in WidgetTextColor.entries) {
                    val style = WidgetStyle(transparency, theme, textColor, WidgetFontSize.LARGE)
                    assertSp(18.4f, style.scaledSp(WidgetTextSize.TITLE_SP))
                }
            }
        }
    }

    @Test
    fun `글자 크기 저장값이 없거나 모르면 보통이고 예전 값은 그대로 읽힌다`() {
        assertEquals(WidgetFontSize.NORMAL, WidgetFontSize.of(null))
        assertEquals(WidgetFontSize.NORMAL, WidgetFontSize.of(""))
        assertEquals(WidgetFontSize.NORMAL, WidgetFontSize.of("거대"))
        assertEquals(WidgetFontSize.SMALL, WidgetFontSize.of("small"))
        assertEquals(WidgetFontSize.LARGE, WidgetFontSize.of("large"))
        assertEquals(WidgetFontSize.XLARGE, WidgetFontSize.of("xlarge"))
        assertEquals(WidgetFontSize.NORMAL, WidgetStyle.of(null, null, null).fontSize)
        // v1.0.5 까지 저장된 값도 그대로 살아난다(업데이트 후 설정이 유지된다).
        assertEquals(WidgetFontSize.LARGE, WidgetStyle.of("semi", "dark", "white", "large").fontSize)
        assertEquals(WidgetFontSize.XLARGE, WidgetStyle.of("transparent", "system", "auto", "xlarge").fontSize)
        assertEquals(WidgetFontSize.NORMAL, WidgetStyle.of("opaque", "system", "auto", "normal").fontSize)
    }

    @Test
    fun `글자 크기 선택지 이름이 서로 다르고 왕복한다`() {
        val wires = WidgetFontSize.entries.map { it.wire }
        assertEquals(wires.size, wires.toSet().size)
        for (item in WidgetFontSize.entries) {
            assertEquals(item, WidgetFontSize.of(item.wire))
        }
        assertEquals("작게", WidgetFontSize.SMALL.label)
        assertEquals("보통", WidgetFontSize.NORMAL.label)
        assertEquals("크게", WidgetFontSize.LARGE.label)
        assertEquals("아주 크게", WidgetFontSize.XLARGE.label)
        // v1.0.6 — 할일관리·일정관리와 같은 순서(작은 것부터).
        assertEquals(
            listOf("작게", "보통", "크게", "아주 크게"),
            WidgetFontSize.entries.map { it.label },
        )
    }
}
