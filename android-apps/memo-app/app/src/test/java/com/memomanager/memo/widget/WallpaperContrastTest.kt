package com.memomanager.memo.widget

import android.app.WallpaperColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 배경화면 밝기 판단(v1.0.4) 검증.
 *
 * 위젯을 투명(0%)으로 두면 배경화면이 그대로 드러나므로, 어두운 배경화면 위에서
 * `자동` 글자색이 흰색 계열이 되려면 이 판단이 맞아야 한다.
 */
class WallpaperContrastTest {

    // ------------------------------ 힌트 ------------------------------

    @Test
    fun `힌트 값이 프레임워크 상수와 같다`() {
        // 프레임워크 상수는 컴파일 시 값으로 들어가므로, 안드로이드 없이도 이렇게 대조할 수 있다.
        assertEquals(WallpaperColors.HINT_SUPPORTS_DARK_TEXT, WallpaperContrast.HINT_SUPPORTS_DARK_TEXT)
        assertEquals(WallpaperColors.HINT_SUPPORTS_DARK_THEME, WallpaperContrast.HINT_SUPPORTS_DARK_THEME)
        // 값 자체도 고정해 둔다(프레임워크가 바뀌면 여기서 먼저 드러난다).
        assertEquals(1, WallpaperContrast.HINT_SUPPORTS_DARK_TEXT)
        assertEquals(2, WallpaperContrast.HINT_SUPPORTS_DARK_THEME)
    }

    @Test
    fun `어두운 글자가 읽힌다는 힌트는 밝은 배경화면이다`() {
        // HINT_SUPPORTS_DARK_TEXT — 배경화면이 밝아 어두운 글자가 읽힌다.
        assertEquals(false, WallpaperContrast.decide(WallpaperContrast.HINT_SUPPORTS_DARK_TEXT, 0x111111))
    }

    @Test
    fun `어두운 테마가 어울린다는 힌트는 어두운 배경화면이다`() {
        // HINT_SUPPORTS_DARK_THEME — 배경화면이 어두워 어두운 테마가 어울린다.
        assertEquals(true, WallpaperContrast.decide(WallpaperContrast.HINT_SUPPORTS_DARK_THEME, 0xFFFFFF))
    }

    @Test
    fun `힌트가 없으면 대표색으로 가른다`() {
        assertEquals(true, WallpaperContrast.decide(0, 0x101014))
        assertEquals(false, WallpaperContrast.decide(0, 0xF4F6FA))
    }

    @Test
    fun `색 정보가 없으면 알 수 없음이다`() {
        assertEquals(null, WallpaperContrast.decide(0, null))
        // 힌트가 비트 0 이 아닌 다른 값만 있어도 색이 없으면 모른다로 둔다.
        assertEquals(null, WallpaperContrast.decide(0x4, null))
    }

    // ------------------------------ 휘도 · 대비 ------------------------------

    @Test
    fun `검정은 검은 글자 흰색은 흰 글자를 고른다`() {
        assertTrue(WallpaperContrast.prefersLightText(0x000000))
        assertTrue(WallpaperContrast.prefersLightText(0x1C1C21))
        assertTrue(WallpaperContrast.prefersLightText(0x303A48))
        assertTrue(!WallpaperContrast.prefersLightText(0xFFFFFF))
        assertTrue(!WallpaperContrast.prefersLightText(0xF3F3F6))
        assertTrue(!WallpaperContrast.prefersLightText(0xDCE3EC))
    }

    @Test
    fun `휘도는 검정 0 흰색 1 이다`() {
        assertEquals(0.0, WallpaperContrast.luminance(0x000000), 0.0001)
        assertEquals(1.0, WallpaperContrast.luminance(0xFFFFFF), 0.0001)
        // 다크 위젯 바탕(#1C1C21)은 거의 검정.
        assertTrue(WallpaperContrast.luminance(0x1C1C21) < 0.05)
        // 라이트 위젯 바탕(#FFFFFF)은 1.
        assertEquals(1.0, WallpaperContrast.luminance(0xFFFFFF), 0.0001)
    }

    @Test
    fun `대비율은 흰색과 검정 사이에서 21 이다`() {
        assertEquals(21.0, WallpaperContrast.contrast(1.0, 0.0), 0.001)
        assertEquals(1.0, WallpaperContrast.contrast(0.4, 0.4), 0.0017)
    }

    @Test
    fun `흰 글자를 고르는 지점은 중간 회색 근처다`() {
        // 흰 글자/검은 글자의 대비가 같아지는 상대 휘도 ≈ 0.179 (#767676 부근).
        // 그보다 어두우면 흰 글자, 밝으면 검은 글자를 고른다.
        assertTrue(WallpaperContrast.prefersLightText(0x6A6A6A))
        assertTrue(!WallpaperContrast.prefersLightText(0x818181))
    }
}
