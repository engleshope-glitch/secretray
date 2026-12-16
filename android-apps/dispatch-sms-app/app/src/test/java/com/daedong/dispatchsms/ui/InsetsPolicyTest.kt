package com.daedong.dispatchsms.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 하단 인셋 규칙 — v1.0.2 에서 고친 "키보드 위 흰 여백" 의 판단 근거.
 *
 * 값은 픽셀(px)입니다. 실제 기기에서는 내비게이션 바가 0(제스처)~약 130px(3버튼)이고,
 * 키보드가 올라오면 ime 인셋이 그보다 훨씬 큽니다.
 */
class InsetsPolicyTest {

    @Test
    fun `키보드가 없으면 탭 바를 그린다`() {
        // 제스처 내비게이션: 내비게이션 바 인셋 0, 키보드 없음.
        assertFalse(InsetsPolicy.isKeyboardVisible(imeBottom = 0, navigationBarBottom = 0))
        assertTrue(InsetsPolicy.tabBarVisible(imeBottom = 0, navigationBarBottom = 0))

        // 3버튼 내비게이션: 내비게이션 바만 있고 키보드는 없음.
        assertFalse(InsetsPolicy.isKeyboardVisible(imeBottom = 0, navigationBarBottom = 126))
        assertTrue(InsetsPolicy.tabBarVisible(imeBottom = 0, navigationBarBottom = 126))
    }

    @Test
    fun `Android 10 이하에서 ime 가 내비게이션 바 높이로 보고돼도 키보드로 보지 않는다`() {
        // 예전 기기는 키보드가 없어도 ime 인셋을 내비게이션 바 높이로 돌려줍니다.
        // "0보다 큰가"로 판단하면 탭 바가 늘 숨겨지므로, "내비게이션 바보다 큰가"로 봅니다.
        assertFalse(InsetsPolicy.isKeyboardVisible(imeBottom = 126, navigationBarBottom = 126))
        assertTrue(InsetsPolicy.tabBarVisible(imeBottom = 126, navigationBarBottom = 126))
    }

    @Test
    fun `키보드가 올라오면 탭 바를 숨긴다`() {
        assertTrue(InsetsPolicy.isKeyboardVisible(imeBottom = 900, navigationBarBottom = 0))
        assertFalse(InsetsPolicy.tabBarVisible(imeBottom = 900, navigationBarBottom = 0))

        // 3버튼 내비게이션 + 키보드: 키보드 높이가 내비게이션 바보다 훨씬 큽니다.
        assertTrue(InsetsPolicy.isKeyboardVisible(imeBottom = 1026, navigationBarBottom = 126))
        assertFalse(InsetsPolicy.tabBarVisible(imeBottom = 1026, navigationBarBottom = 126))
    }

    @Test
    fun `내비게이션 바보다 작은 ime 인셋은 키보드로 보지 않는다`() {
        assertFalse(InsetsPolicy.isKeyboardVisible(imeBottom = 24, navigationBarBottom = 126))
        assertTrue(InsetsPolicy.tabBarVisible(imeBottom = 24, navigationBarBottom = 126))
    }

    @Test
    fun `탭 바 표시는 키보드 표시의 반대다`() {
        val samples = listOf(
            0 to 0,
            0 to 126,
            126 to 126,
            900 to 0,
            1026 to 126,
            24 to 126,
        )
        for ((ime, nav) in samples) {
            assertTrue(
                "ime=$ime nav=$nav",
                InsetsPolicy.tabBarVisible(ime, nav) != InsetsPolicy.isKeyboardVisible(ime, nav),
            )
        }
    }
}
