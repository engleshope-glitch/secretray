package com.todomanager.todo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 위젯 스타일 — 배경 투명도·테마·글자색이 **어떤 ARGB 로 칠해지는지** 그대로 확인한다.
 * 위젯 리시버는 이 값을 RemoteViews 에 넘기기만 하므로, 여기서 색이 맞으면 화면 색도 맞는다.
 */
class WidgetStyleTest {

    // ------------------------------ 기본값 · 저장값 ------------------------------

    @Test
    fun `기본 위젯 스타일은 불투명 시스템 자동 보통이다`() {
        val style = WidgetStyle.Style.DEFAULT
        assertEquals(WidgetStyle.Transparency.OPAQUE, style.transparency)
        assertEquals(WidgetStyle.Theme.SYSTEM, style.theme)
        assertEquals(WidgetStyle.TextColor.AUTO, style.textColor)
        assertEquals(WidgetStyle.FontSize.NORMAL, style.fontSize)
    }

    @Test
    fun `모르는 저장값이나 빈 값은 기본값으로 돌아간다`() {
        assertEquals(WidgetStyle.Transparency.OPAQUE, WidgetStyle.Transparency.of("???"))
        assertEquals(WidgetStyle.Transparency.OPAQUE, WidgetStyle.Transparency.of(null))
        assertEquals(WidgetStyle.Transparency.OPAQUE, WidgetStyle.Transparency.of(""))
        assertEquals(WidgetStyle.Theme.SYSTEM, WidgetStyle.Theme.of("sepia"))
        assertEquals(WidgetStyle.Theme.SYSTEM, WidgetStyle.Theme.of(null))
        assertEquals(WidgetStyle.TextColor.AUTO, WidgetStyle.TextColor.of("red"))
        assertEquals(WidgetStyle.TextColor.AUTO, WidgetStyle.TextColor.of(null))
        assertEquals(WidgetStyle.FontSize.NORMAL, WidgetStyle.FontSize.of("huge"))
        assertEquals(WidgetStyle.FontSize.NORMAL, WidgetStyle.FontSize.of(null))
        // v1.0.3 전에 저장된 값에는 글자 크기 키가 없다 → 보통.
        assertEquals(WidgetStyle.FontSize.NORMAL, WidgetStyle.FontSize.of(""))
    }

    @Test
    fun `저장 문자열은 그대로 되읽힌다`() {
        WidgetStyle.Transparency.entries.forEach {
            assertEquals(it, WidgetStyle.Transparency.of(it.wire))
        }
        WidgetStyle.Theme.entries.forEach {
            assertEquals(it, WidgetStyle.Theme.of(it.wire))
        }
        WidgetStyle.TextColor.entries.forEach {
            assertEquals(it, WidgetStyle.TextColor.of(it.wire))
        }
        WidgetStyle.FontSize.entries.forEach {
            assertEquals(it, WidgetStyle.FontSize.of(it.wire))
        }
        // 대소문자·앞뒤 공백이 섞여도 같은 값.
        assertEquals(WidgetStyle.Theme.DARK, WidgetStyle.Theme.of(" Dark "))
        assertEquals(WidgetStyle.TextColor.WHITE, WidgetStyle.TextColor.of("WHITE"))
        assertEquals(WidgetStyle.FontSize.XLARGE, WidgetStyle.FontSize.of(" XLarge "))
    }

    // ------------------------------ 투명도 ------------------------------

    @Test
    fun `투명도 퍼센트는 알파 0 128 255 가 된다`() {
        assertEquals(0, WidgetStyle.Transparency.TRANSPARENT.alpha)
        assertEquals(128, WidgetStyle.Transparency.TRANSLUCENT.alpha)
        assertEquals(255, WidgetStyle.Transparency.OPAQUE.alpha)
        assertEquals(0, WidgetStyle.Transparency.TRANSPARENT.percent)
        assertEquals(50, WidgetStyle.Transparency.TRANSLUCENT.percent)
        assertEquals(100, WidgetStyle.Transparency.OPAQUE.percent)
    }

    @Test
    fun `투명 배경은 알파 0 이고 RGB 는 그대로 남는다`() {
        val colors = WidgetStyle.colors(
            WidgetStyle.Style(transparency = WidgetStyle.Transparency.TRANSPARENT, theme = WidgetStyle.Theme.LIGHT),
            systemDark = false,
        )
        assertEquals(0x00FFFFFF, colors.background)
        assertEquals(0, WidgetStyle.alphaOf(colors.background))
        assertEquals(0x00FFFFFF, colors.background and 0x00FFFFFF)
    }

    @Test
    fun `반투명 배경은 알파 128 이다`() {
        val colors = WidgetStyle.colors(
            WidgetStyle.Style(transparency = WidgetStyle.Transparency.TRANSLUCENT, theme = WidgetStyle.Theme.DARK),
            systemDark = true,
        )
        assertEquals(0x801C1C21.toInt(), colors.background)
        assertEquals(128, WidgetStyle.alphaOf(colors.background))
    }

    @Test
    fun `불투명 배경은 완전히 가린다`() {
        val light = WidgetStyle.colors(WidgetStyle.Style(theme = WidgetStyle.Theme.LIGHT), systemDark = true)
        val dark = WidgetStyle.colors(WidgetStyle.Style(theme = WidgetStyle.Theme.DARK), systemDark = false)
        assertEquals(0xFFFFFFFF.toInt(), light.background)
        assertEquals(0xFF1C1C21.toInt(), dark.background)
        assertEquals(255, WidgetStyle.alphaOf(light.background))
        assertEquals(255, WidgetStyle.alphaOf(dark.background))
    }

    @Test
    fun `테두리도 투명도만큼 함께 옅어진다`() {
        val opaque = WidgetStyle.colors(WidgetStyle.Style(theme = WidgetStyle.Theme.LIGHT), systemDark = false)
        val half = WidgetStyle.colors(
            WidgetStyle.Style(transparency = WidgetStyle.Transparency.TRANSLUCENT, theme = WidgetStyle.Theme.LIGHT),
            systemDark = false,
        )
        val clear = WidgetStyle.colors(
            WidgetStyle.Style(transparency = WidgetStyle.Transparency.TRANSPARENT, theme = WidgetStyle.Theme.LIGHT),
            systemDark = false,
        )
        // 라이트 테두리 원래 알파 0x1F(31) → 50% 면 15, 0% 면 0.
        assertEquals(0x1F20212B, opaque.stroke)
        assertEquals(15, WidgetStyle.alphaOf(half.stroke))
        assertEquals(0, WidgetStyle.alphaOf(clear.stroke))
        // RGB 는 그대로(색이 아니라 진하기만 바뀐다).
        assertEquals(0x20212B, half.stroke and 0x00FFFFFF)
        assertEquals(0x20212B, clear.stroke and 0x00FFFFFF)
    }

    // ------------------------------ 테마 ------------------------------

    @Test
    fun `라이트 테마는 흰 배경에 어두운 글자`() {
        val colors = WidgetStyle.colors(WidgetStyle.Style(theme = WidgetStyle.Theme.LIGHT), systemDark = true)
        assertFalse(colors.dark)
        assertEquals(0xFFFFFFFF.toInt(), colors.background)
        assertEquals(0xFF1B1B1F.toInt(), colors.title)
        assertEquals(0xFF2A2A31.toInt(), colors.text)
        assertEquals(0xFF74747F.toInt(), colors.sub)
        // v1.0.21 — 강조색은 앱 primary 인디고, 완료 체크(checkOn)는 성공 의미의 초록 유지.
        assertEquals(0xFF4F46E5.toInt(), colors.accent)
        assertEquals(0xFF0E8F62.toInt(), colors.checkOn)
    }

    @Test
    fun `다크 테마는 어두운 배경에 밝은 글자`() {
        val colors = WidgetStyle.colors(WidgetStyle.Style(theme = WidgetStyle.Theme.DARK), systemDark = false)
        assertTrue(colors.dark)
        assertEquals(0xFF1C1C21.toInt(), colors.background)
        assertEquals(0xFFF3F3F6.toInt(), colors.title)
        assertEquals(0xFFE4E4EA.toInt(), colors.text)
        assertEquals(0xFF9A9AA6.toInt(), colors.sub)
        assertEquals(0xFFA5B4FC.toInt(), colors.accent)
        assertEquals(0xFF4FBF8F.toInt(), colors.checkOn)
    }

    @Test
    fun `시스템 테마는 휴대폰 다크 모드를 따른다`() {
        val style = WidgetStyle.Style(theme = WidgetStyle.Theme.SYSTEM)

        val day = WidgetStyle.colors(style, systemDark = false)
        val night = WidgetStyle.colors(style, systemDark = true)

        assertFalse(day.dark)
        assertTrue(night.dark)
        assertEquals(0xFFFFFFFF.toInt(), day.background)
        assertEquals(0xFF1C1C21.toInt(), night.background)
        assertEquals(0xFF1B1B1F.toInt(), day.title)
        assertEquals(0xFFF3F3F6.toInt(), night.title)
        assertEquals(0xFF2A2A31.toInt(), day.text)
        assertEquals(0xFFE4E4EA.toInt(), night.text)
        assertNotEquals(day.background, night.background)
    }

    // ------------------------------ 글자색 ------------------------------

    @Test
    fun `자동 글자색은 테마 밝기에 맞춘다`() {
        val auto = WidgetStyle.Style(textColor = WidgetStyle.TextColor.AUTO)

        val day = WidgetStyle.colors(auto.copy(theme = WidgetStyle.Theme.LIGHT), systemDark = false)
        val night = WidgetStyle.colors(auto.copy(theme = WidgetStyle.Theme.DARK), systemDark = false)

        assertEquals(0xFF1B1B1F.toInt(), day.title)
        assertEquals(0xFFF3F3F6.toInt(), night.title)
    }

    @Test
    fun `흰색 글자는 제목 문구 부가안내 아이콘을 모두 흰색으로`() {
        val colors = WidgetStyle.colors(
            WidgetStyle.Style(theme = WidgetStyle.Theme.LIGHT, textColor = WidgetStyle.TextColor.WHITE),
            systemDark = false,
        )
        assertEquals(0xFFFFFFFF.toInt(), colors.title)
        assertEquals(0xFFFFFFFF.toInt(), colors.text)
        assertEquals(0xFFFFFFFF.toInt(), colors.icon)
        // 부가 안내는 한 단계 옅게(80%) — 그래도 같은 흰색 계열.
        assertEquals(0xCCFFFFFF.toInt(), colors.sub)
        assertEquals(0xFFFFFF, colors.sub and 0x00FFFFFF)
    }

    @Test
    fun `검정 글자는 제목 문구 부가안내 아이콘을 모두 검정으로`() {
        val colors = WidgetStyle.colors(
            WidgetStyle.Style(theme = WidgetStyle.Theme.LIGHT, textColor = WidgetStyle.TextColor.BLACK),
            systemDark = false,
        )
        assertEquals(0xFF000000.toInt(), colors.title)
        assertEquals(0xFF000000.toInt(), colors.text)
        assertEquals(0xFF000000.toInt(), colors.icon)
        assertEquals(0xCC000000.toInt(), colors.sub)
    }

    @Test
    fun `글자색을 고정해도 분류 배지와 완료 동그라미는 테마 색을 지킨다`() {
        val colors = WidgetStyle.colors(
            WidgetStyle.Style(theme = WidgetStyle.Theme.DARK, textColor = WidgetStyle.TextColor.BLACK),
            systemDark = false,
        )
        assertEquals(0xFFB5D9CC.toInt(), colors.work)
        assertEquals(0xFFB5BDD9.toInt(), colors.personal)
        assertEquals(0xFF4FBF8F.toInt(), colors.checkOn)
        assertEquals(0xFF000000.toInt(), colors.text)
    }

    @Test
    fun `투명도와 글자색은 서로 간섭하지 않는다`() {
        val style = WidgetStyle.Style(
            transparency = WidgetStyle.Transparency.TRANSLUCENT,
            theme = WidgetStyle.Theme.DARK,
            textColor = WidgetStyle.TextColor.WHITE,
        )
        val colors = WidgetStyle.colors(style, systemDark = true)
        assertEquals(128, WidgetStyle.alphaOf(colors.background))
        assertEquals(0xFFFFFFFF.toInt(), colors.text)
        assertEquals(255, WidgetStyle.alphaOf(colors.text))
    }

    @Test
    fun `같은 설정이면 언제나 같은 색이 나온다`() {
        val style = WidgetStyle.Style(
            transparency = WidgetStyle.Transparency.TRANSLUCENT,
            theme = WidgetStyle.Theme.SYSTEM,
            textColor = WidgetStyle.TextColor.AUTO,
        )
        assertEquals(
            WidgetStyle.colors(style, systemDark = true),
            WidgetStyle.colors(style, systemDark = true),
        )
    }

    // ------------------------------ 투명 0% 의 배경화면 대비 (v1.0.3) ------------------------------

    @Test
    fun `테마가 실제로 어두운지 판단한다`() {
        assertTrue(WidgetStyle.themeDark(WidgetStyle.Theme.DARK, systemDark = false))
        assertTrue(WidgetStyle.themeDark(WidgetStyle.Theme.SYSTEM, systemDark = true))
        assertFalse(WidgetStyle.themeDark(WidgetStyle.Theme.LIGHT, systemDark = true))
        assertFalse(WidgetStyle.themeDark(WidgetStyle.Theme.SYSTEM, systemDark = false))
    }

    @Test
    fun `배경화면은 투명 배경의 자동 글자색에서만 확인한다`() {
        fun probe(style: WidgetStyle.Style, systemDark: Boolean) = WidgetStyle.needsWallpaperProbe(style, systemDark)
        val clear = WidgetStyle.Style(transparency = WidgetStyle.Transparency.TRANSPARENT)
        val half = WidgetStyle.Style(transparency = WidgetStyle.Transparency.TRANSLUCENT)

        // 투명 + 자동 + 아직 어두운 글자(라이트·시스템 라이트)일 때만 확인한다.
        assertTrue(probe(clear.copy(theme = WidgetStyle.Theme.LIGHT), systemDark = false))
        assertTrue(probe(clear.copy(theme = WidgetStyle.Theme.SYSTEM), systemDark = false))
        // 다크 테마(또는 시스템 다크)는 배경화면과 상관없이 흰 글자 → 확인할 필요 없음.
        assertFalse(probe(clear.copy(theme = WidgetStyle.Theme.DARK), systemDark = false))
        assertFalse(probe(clear.copy(theme = WidgetStyle.Theme.SYSTEM), systemDark = true))
        // 반투명·불투명은 배경 면이 보이므로 확인하지 않는다.
        assertFalse(probe(half.copy(theme = WidgetStyle.Theme.LIGHT), systemDark = false))
        assertFalse(probe(WidgetStyle.Style(theme = WidgetStyle.Theme.LIGHT), systemDark = false))
        // 글자색을 고정했으면 확인하지 않는다.
        assertFalse(
            probe(
                clear.copy(theme = WidgetStyle.Theme.LIGHT, textColor = WidgetStyle.TextColor.WHITE),
                systemDark = false,
            ),
        )
    }

    @Test
    fun `투명 배경이고 배경화면이 어두우면 라이트 테마도 흰 글자`() {
        val style = WidgetStyle.Style(
            transparency = WidgetStyle.Transparency.TRANSPARENT,
            theme = WidgetStyle.Theme.LIGHT,
            textColor = WidgetStyle.TextColor.AUTO,
        )
        val colors = WidgetStyle.colors(style, systemDark = false, wallpaperSupportsDarkText = false)

        assertTrue(colors.dark)
        assertEquals(0xFFF3F3F6.toInt(), colors.title)
        assertEquals(0xFFE4E4EA.toInt(), colors.text)
        assertEquals(0xFF9A9AA6.toInt(), colors.sub)
        assertEquals(colors.title, colors.icon)
        // 배경은 여전히 완전히 비어 있다(글자색만 뒤집힌다).
        assertEquals(0, WidgetStyle.alphaOf(colors.background))
    }

    @Test
    fun `투명 배경이고 배경화면이 어두우면 시스템 라이트 모드도 흰 글자`() {
        val style = WidgetStyle.Style(
            transparency = WidgetStyle.Transparency.TRANSPARENT,
            theme = WidgetStyle.Theme.SYSTEM,
            textColor = WidgetStyle.TextColor.AUTO,
        )
        val colors = WidgetStyle.colors(style, systemDark = false, wallpaperSupportsDarkText = false)
        assertTrue(colors.dark)
        assertEquals(0xFFF3F3F6.toInt(), colors.title)
        assertEquals(0xFFE4E4EA.toInt(), colors.text)
    }

    @Test
    fun `투명 배경이고 배경화면이 밝으면 검정 계열 글자`() {
        val style = WidgetStyle.Style(
            transparency = WidgetStyle.Transparency.TRANSPARENT,
            theme = WidgetStyle.Theme.SYSTEM,
            textColor = WidgetStyle.TextColor.AUTO,
        )
        val colors = WidgetStyle.colors(style, systemDark = false, wallpaperSupportsDarkText = true)
        assertFalse(colors.dark)
        assertEquals(0xFF1B1B1F.toInt(), colors.title)
        assertEquals(0xFF2A2A31.toInt(), colors.text)
    }

    @Test
    fun `배경화면을 모르면 휴대폰 다크 모드로 판단한다`() {
        val style = WidgetStyle.Style(
            transparency = WidgetStyle.Transparency.TRANSPARENT,
            theme = WidgetStyle.Theme.SYSTEM,
            textColor = WidgetStyle.TextColor.AUTO,
        )
        val day = WidgetStyle.colors(style, systemDark = false, wallpaperSupportsDarkText = null)
        val night = WidgetStyle.colors(style, systemDark = true, wallpaperSupportsDarkText = null)
        assertFalse(day.dark)
        assertTrue(night.dark)
        assertEquals(0xFF1B1B1F.toInt(), day.title)
        assertEquals(0xFFF3F3F6.toInt(), night.title)
        // 기본값(인자 생략)도 「모름」과 같다.
        assertEquals(day, WidgetStyle.colors(style, systemDark = false))
    }

    @Test
    fun `다크 테마는 투명도와 배경화면과 무관하게 흰 글자`() {
        WidgetStyle.Transparency.entries.forEach { transparency ->
            val style = WidgetStyle.Style(
                transparency = transparency,
                theme = WidgetStyle.Theme.DARK,
                textColor = WidgetStyle.TextColor.AUTO,
            )
            listOf(null, true, false).forEach { wallpaper ->
                val colors = WidgetStyle.colors(style, systemDark = false, wallpaperSupportsDarkText = wallpaper)
                assertTrue("$transparency / $wallpaper", colors.dark)
                assertEquals(0xFFF3F3F6.toInt(), colors.title)
                assertEquals(0xFFE4E4EA.toInt(), colors.text)
            }
        }
    }

    @Test
    fun `시스템 다크 모드도 투명도와 무관하게 흰 글자`() {
        WidgetStyle.Transparency.entries.forEach { transparency ->
            val style = WidgetStyle.Style(transparency = transparency, theme = WidgetStyle.Theme.SYSTEM)
            val colors = WidgetStyle.colors(style, systemDark = true, wallpaperSupportsDarkText = true)
            assertTrue("$transparency", colors.dark)
            assertEquals(0xFFF3F3F6.toInt(), colors.title)
        }
    }

    @Test
    fun `고정 글자색은 배경화면을 따르지 않는다`() {
        val style = WidgetStyle.Style(
            transparency = WidgetStyle.Transparency.TRANSPARENT,
            theme = WidgetStyle.Theme.LIGHT,
            textColor = WidgetStyle.TextColor.BLACK,
        )
        val colors = WidgetStyle.colors(style, systemDark = false, wallpaperSupportsDarkText = false)
        assertFalse(colors.dark)
        assertEquals(0xFF000000.toInt(), colors.text)
        assertEquals(0xFF000000.toInt(), colors.icon)
        assertEquals(0xCC000000.toInt(), colors.sub)
    }

    @Test
    fun `투명 배경의 자동 글자색은 배경화면과 충분히 대비된다`() {
        val style = WidgetStyle.Style(
            transparency = WidgetStyle.Transparency.TRANSPARENT,
            theme = WidgetStyle.Theme.LIGHT,
            textColor = WidgetStyle.TextColor.AUTO,
        )
        val onDark = WidgetStyle.colors(style, systemDark = false, wallpaperSupportsDarkText = false)
        val onLight = WidgetStyle.colors(style, systemDark = false, wallpaperSupportsDarkText = true)
        // 제목·본문은 WCAG AA(4.5:1) 이상 — 어두운/밝은 배경화면 모두.
        listOf(0xFF000000.toInt(), 0xFF101014.toInt()).forEach { wallpaper ->
            assertTrue(contrast(onDark.title, wallpaper) >= 4.5)
            assertTrue(contrast(onDark.text, wallpaper) >= 4.5)
            assertTrue(contrast(onDark.sub, wallpaper) >= 4.5)
        }
        listOf(0xFFFFFFFF.toInt(), 0xFFF2F2F4.toInt()).forEach { wallpaper ->
            assertTrue(contrast(onLight.title, wallpaper) >= 4.5)
            assertTrue(contrast(onLight.text, wallpaper) >= 4.5)
            // 부가 안내(80% 회색)는 한 단계 옅은 보조 문구라 4.0:1 을 기준으로 둔다
            // (순백 배경화면에서는 4.5:1 을 넘고, 살짝 회색인 배경화면에서 4.1:1).
            assertTrue(contrast(onLight.sub, wallpaper) >= 4.0)
        }
    }

    @Test
    fun `불투명 배경의 글자는 배경과 4_5 이상 대비된다`() {
        listOf(
            WidgetStyle.Style(theme = WidgetStyle.Theme.LIGHT),
            WidgetStyle.Style(theme = WidgetStyle.Theme.DARK),
        ).forEach { style ->
            val colors = WidgetStyle.colors(style, systemDark = false)
            assertEquals(255, WidgetStyle.alphaOf(colors.background))
            assertTrue("${style.theme} title", contrast(colors.title, colors.background) >= 4.5)
            assertTrue("${style.theme} text", contrast(colors.text, colors.background) >= 4.5)
            assertTrue("${style.theme} sub", contrast(colors.sub, colors.background) >= 4.5)
        }
    }

    // ------------------------------ 글자 크기 (v1.0.3 · v1.0.4 상향) ------------------------------

    @Test
    fun `보통 글자 크기는 레이아웃 기준 크기 그대로`() {
        val sizes = WidgetStyle.sizes(WidgetStyle.FontSize.NORMAL)
        assertEquals(16f, sizes.title)
        assertEquals(13f, sizes.count)
        assertEquals(14.5f, sizes.text)
        assertEquals(12f, sizes.kind)
        assertEquals(13f, sizes.empty)
        assertEquals(12f, sizes.more)
    }

    @Test
    fun `크게와 아주 크게는 같은 비율로 커진다`() {
        val large = WidgetStyle.sizes(WidgetStyle.FontSize.LARGE)
        assertEquals(18.5f, large.title)
        assertEquals(15f, large.count)
        assertEquals(16.5f, large.text)
        assertEquals(14f, large.kind)
        assertEquals(15f, large.empty)
        assertEquals(14f, large.more)

        val xlarge = WidgetStyle.sizes(WidgetStyle.FontSize.XLARGE)
        assertEquals(21f, xlarge.title)
        assertEquals(17f, xlarge.count)
        assertEquals(19f, xlarge.text)
        assertEquals(15.5f, xlarge.kind)
        assertEquals(17f, xlarge.empty)
        assertEquals(15.5f, xlarge.more)
    }

    @Test
    fun `v1_0_4 글자 크기는 실기기 목표 범위를 넘는다`() {
        // 김진현 님 실기기 피드백: 위젯 글자가 시스템 일반 텍스트보다 작아 보였다.
        // 보통 본문 14.5~15sp · 크게 16.5~17sp · 아주 크게 19~19.5sp 를 지킨다.
        val normal = WidgetStyle.sizes(WidgetStyle.FontSize.NORMAL)
        val large = WidgetStyle.sizes(WidgetStyle.FontSize.LARGE)
        val xlarge = WidgetStyle.sizes(WidgetStyle.FontSize.XLARGE)

        assertTrue("보통 본문 ${normal.text}", normal.text in 14.5f..15f)
        assertTrue("크게 본문 ${large.text}", large.text in 16.5f..17f)
        assertTrue("아주 크게 본문 ${xlarge.text}", xlarge.text in 19f..19.5f)

        // 제목 16sp · 남은 개수/빈 안내 13sp · 분류 배지 12~12.5sp
        assertEquals(16f, normal.title)
        assertEquals(13f, normal.count)
        assertEquals(13f, normal.empty)
        assertTrue("배지 ${normal.kind}", normal.kind in 12f..12.5f)
        // 보통은 v1.0.3 의 12.5sp 본문보다 확실히 크다.
        assertTrue(normal.text > 12.5f)
    }

    @Test
    fun `작게는 보통보다 한 단계 작고 예전 보통 본문 크기와 같다`() {
        val small = WidgetStyle.sizes(WidgetStyle.FontSize.SMALL)
        assertEquals(13.5f, small.title)
        assertEquals(11f, small.count)
        assertEquals(12.5f, small.text)
        assertEquals(10f, small.kind)
        assertEquals(11f, small.empty)
        assertEquals(10f, small.more)
        // v1.0.3 의 「보통」 본문(12.5sp)과 같은 크기 — 한 단계 작게 쓸 수 있다.
        assertEquals(12.5f, small.text)
    }

    @Test
    fun `글자 크기는 0_5sp 단위이고 작게부터 아주 크게까지 커진다`() {
        WidgetStyle.FontSize.entries.forEach { fontSize ->
            val sizes = WidgetStyle.sizes(fontSize)
            listOf(
                sizes.title, sizes.count, sizes.text, sizes.kind, sizes.empty, sizes.more,
            ).forEach { sp ->
                assertEquals("$fontSize $sp", 0f, (sp * 2f) % 1f, 0.0001f)
                assertTrue("$fontSize $sp", sp >= 9f)
            }
        }
        val small = WidgetStyle.sizes(WidgetStyle.FontSize.SMALL)
        val normal = WidgetStyle.sizes(WidgetStyle.FontSize.NORMAL)
        val large = WidgetStyle.sizes(WidgetStyle.FontSize.LARGE)
        val xlarge = WidgetStyle.sizes(WidgetStyle.FontSize.XLARGE)
        val picks: List<(WidgetStyle.TextSizes) -> Float> = listOf(
            { it.title }, { it.count }, { it.text }, { it.kind }, { it.empty }, { it.more },
        )
        picks.forEach { pick ->
            assertTrue("작게 < 보통", pick(small) < pick(normal))
            assertTrue("보통 < 크게", pick(normal) < pick(large))
            assertTrue("크게 < 아주 크게", pick(large) < pick(xlarge))
        }
    }

    @Test
    fun `글자 크기는 네 단계이고 기본값은 보통이다`() {
        assertEquals(4, WidgetStyle.FontSize.entries.size)
        assertEquals(WidgetStyle.FontSize.NORMAL, WidgetStyle.FontSize.DEFAULT)
        assertEquals(0.85f, WidgetStyle.FontSize.SMALL.scale)
        assertEquals(1.0f, WidgetStyle.FontSize.NORMAL.scale)
        assertEquals(1.15f, WidgetStyle.FontSize.LARGE.scale)
        assertEquals(1.3f, WidgetStyle.FontSize.XLARGE.scale)
    }

    @Test
    fun `글자 크기는 색을 바꾸지 않는다`() {
        val base = WidgetStyle.Style(
            transparency = WidgetStyle.Transparency.TRANSLUCENT,
            theme = WidgetStyle.Theme.SYSTEM,
            textColor = WidgetStyle.TextColor.AUTO,
        )
        val normal = WidgetStyle.colors(base.copy(fontSize = WidgetStyle.FontSize.NORMAL), systemDark = true)
        WidgetStyle.FontSize.entries.forEach { fontSize ->
            assertEquals(normal, WidgetStyle.colors(base.copy(fontSize = fontSize), systemDark = true))
        }
    }

    // ------------------------------ 배경화면 대표색 판단 (API 27~30 폴백) ------------------------------

    @Test
    fun `배경화면 대표색이 밝으면 어두운 글자를 받아 준다`() {
        // 흰색·연회색·중간 회색은 검정 글자로 AA(4.5:1)를 넘는다.
        assertTrue(WidgetStyle.supportsDarkText(0xFFFFFFFF.toInt()))
        assertTrue(WidgetStyle.supportsDarkText(0xFFEEEEF2.toInt()))
        assertTrue(WidgetStyle.supportsDarkText(0xFF808080.toInt()))
        // 어두운 색은 넘지 못한다 → 흰 글자가 필요하다.
        assertFalse(WidgetStyle.supportsDarkText(0xFF000000.toInt()))
        assertFalse(WidgetStyle.supportsDarkText(0xFF1C1C21.toInt()))
        assertFalse(WidgetStyle.supportsDarkText(0xFF3A3A44.toInt()))
    }

    @Test
    fun `명암 대비는 검정과 흰색 사이가 21대1`() {
        assertEquals(21.0, WidgetStyle.contrast(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0.01)
        assertEquals(1.0, WidgetStyle.contrast(0xFF123456.toInt(), 0xFF123456.toInt()), 0.0001)
    }

    // ------------------------------ 도우미 ------------------------------

    /** 두 색의 명암 대비 — 위젯 색이 읽히는지 확인한다. */
    private fun contrast(a: Int, b: Int): Double = WidgetStyle.contrast(a, b)
}
