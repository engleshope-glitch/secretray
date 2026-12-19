package com.memomanager.memo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.1.4 — 분류 칩(KindChip)·분류 배지·메모 카드 글자 대비·불투명도 검증.
 *
 * v1.1.3 은 대비 보정 색([MemoPalette.readableOn]·[MemoPalette.badgeAccentArgb] 등)의
 * 알파를 `and 0xFFFFFF` 로 지워 `0x00RRGGBB` 를 돌려주었다. Compose `Color(Int)` 는 알파 0 인 색을
 * **완전히 투명**하게 그리므로, 다크 모드에서 선택된 분류 칩(`개인`·`업무`)의 글자가 보이지 않았다
 * (분류 배지 글자·메모 카드 제목/요약도 같은 원인으로 투명해졌다).
 *
 * 여기서는 선택/비선택 × 기본 분류(`업무`·`개인`) × 맞춤 분류 24색 × 라이트/다크의 대비(4.5:1 이상)와
 * 알파(0xFF)를 모두 고정한다.
 */
class KindChipContrastTest {

    private fun isOpaque(argb: Int): Boolean = MemoPalette.alpha(argb) == 0xFF

    @Test
    fun `선택된 기본 분류 칩은 라이트와 다크에서 글자와 바탕 대비가 4_5 대 1 이상이고 불투명하다`() {
        for (def in MemoKinds.defaults) {
            for (dark in listOf(false, true)) {
                val where = "${def.name}(${if (dark) "다크" else "라이트"})"
                val fg = MemoPalette.kindAccentArgb(def, dark)
                val bg = MemoPalette.kindContainerArgb(def, dark)
                assertTrue("$where 글자 알파 ${MemoPalette.alpha(fg)}", isOpaque(fg))
                assertTrue("$where 바탕 알파 ${MemoPalette.alpha(bg)}", isOpaque(bg))
                val ratio = MemoPalette.contrastRatio(fg, bg)
                assertTrue("$where 선택 칩 대비 $ratio", ratio >= MemoPalette.MIN_CONTRAST - 0.01)
            }
        }
    }

    @Test
    fun `맞춤 분류 24색도 라이트와 다크에서 선택 칩 대비가 4_5 대 1 이상이고 불투명하다`() {
        assertEquals(24, MemoColor.palette.size)
        for (color in MemoColor.palette) {
            val def = MemoKindDef(id = "k_${color.wire}", name = color.label, color = color)
            for (dark in listOf(false, true)) {
                val where = "${color.wire}(${if (dark) "다크" else "라이트"})"
                val fg = MemoPalette.kindAccentArgb(def, dark)
                val bg = MemoPalette.kindContainerArgb(def, dark)
                assertTrue("$where 글자 알파 ${MemoPalette.alpha(fg)}", isOpaque(fg))
                assertTrue("$where 바탕 알파 ${MemoPalette.alpha(bg)}", isOpaque(bg))
                val ratio = MemoPalette.contrastRatio(fg, bg)
                assertTrue("$where 선택 칩 대비 $ratio", ratio >= MemoPalette.MIN_CONTRAST - 0.01)
            }
        }
    }

    @Test
    fun `선택 칩의 바탕은 메모 카드나 화면 바탕과 구분되게 칠해진다`() {
        for (dark in listOf(false, true)) {
            val surface = MemoPalette.chipSurfaceArgb(dark)
            for (def in MemoKinds.defaults) {
                val bg = MemoPalette.kindContainerArgb(def, dark)
                assertTrue(
                    "${def.name}(${if (dark) "다크" else "라이트"}) 선택 바탕이 바탕색 그대로가 아니다",
                    !MemoPalette.close(bg, surface, tolerance = 4),
                )
            }
        }
    }

    @Test
    fun `비선택 분류 칩 글자는 라이트와 다크 바탕과 4_5 대 1 이상이고 불투명하다`() {
        for (dark in listOf(false, true)) {
            val where = if (dark) "다크" else "라이트"
            val fg = MemoPalette.idleChipLabelArgb(dark)
            val bg = MemoPalette.chipSurfaceArgb(dark)
            assertTrue("$where 비선택 글자 알파 ${MemoPalette.alpha(fg)}", isOpaque(fg))
            assertTrue("$where 바탕 알파 ${MemoPalette.alpha(bg)}", isOpaque(bg))
            val ratio = MemoPalette.contrastRatio(fg, bg)
            assertTrue("$where 비선택 칩 대비 $ratio", ratio >= MemoPalette.MIN_CONTRAST - 0.01)
        }
    }

    @Test
    fun `대비 보정을 거치는 모든 색은 불투명하다 — v1_1_3 회귀 고정`() {
        for (color in MemoColor.entries) {
            for (dark in listOf(false, true)) {
                val where = "${color.wire}(${if (dark) "다크" else "라이트"})"
                assertTrue("$where 배지 글자", isOpaque(MemoPalette.badgeAccentArgb(color, dark)))
                assertTrue("$where 배지 바탕", isOpaque(MemoPalette.containerArgb(color, dark)))
                assertTrue("$where 카드 바탕", isOpaque(MemoPalette.cardArgb(color, dark)))
                assertTrue("$where 카드 제목", isOpaque(MemoPalette.cardTitleArgb(color, dark)))
                assertTrue("$where 카드 보조", isOpaque(MemoPalette.cardSubArgb(color, dark)))
                assertTrue("$where 색 칸", isOpaque(MemoPalette.swatchArgb(color, dark)))
                assertTrue("$where 색 칸 표시", isOpaque(MemoPalette.onSwatchArgb(color, dark)))
                val widgetBg = if (dark) 0xFF101318.toInt() else 0xFFF6FAFE.toInt()
                assertTrue("$where 위젯 강조", isOpaque(MemoPalette.accentOn(color, widgetBg)))
            }
        }
        for (dark in listOf(false, true)) {
            val theme = MemoThemePalette.of(dark)
            assertTrue("기본 업무 글자", isOpaque(MemoPalette.readableOn(theme.primary, theme.primaryContainer)))
            assertTrue("기본 개인 글자", isOpaque(MemoPalette.readableOn(theme.tertiary, theme.tertiaryContainer)))
        }
    }

    @Test
    fun `메모 카드 제목과 보조 글자는 라이트와 다크에서 대비 4_5 대 1 이상이다`() {
        for (color in MemoColor.palette) {
            for (dark in listOf(false, true)) {
                val bg = MemoPalette.cardArgb(color, dark)
                val title = MemoPalette.cardTitleArgb(color, dark)
                val sub = MemoPalette.cardSubArgb(color, dark)
                val where = "${color.wire}(${if (dark) "다크" else "라이트"})"
                assertTrue("$where 제목 대비", MemoPalette.contrastRatio(title, bg) >= MemoPalette.MIN_CONTRAST - 0.01)
                assertTrue("$where 보조 대비", MemoPalette.contrastRatio(sub, bg) >= MemoPalette.MIN_CONTRAST - 0.01)
            }
        }
    }

    @Test
    fun `KindChip 은 선택 라벨 색을 Text 에 직접 지정하고 선택 바탕은 분류 배지와 같은 쌍을 쓴다`() {
        val src = listOf(
            java.io.File("src/main/java/com/memomanager/memo/ui/MemoApp.kt"),
            java.io.File("app/src/main/java/com/memomanager/memo/ui/MemoApp.kt"),
        ).first { it.exists() }.readText().filterNot { it.isWhitespace() }
        val chip = src.substringAfter("internal fun KindChip(").substringBefore("private fun SectionLabel")
        assertTrue("분류 정의를 받는다", chip.contains("def:MemoKindDef?"))
        assertTrue("글자 색 직접 지정", chip.contains("color=if(selected)accentelseidle"))
        assertTrue("선택 바탕 = kindContainer", chip.contains("selectedContainerColor=activeContainer"))
        assertTrue("선택 글자 = kindAccent", chip.contains("selectedLabelColor=accent"))
        assertTrue("선택 바탕은 kindContainer(def)", chip.contains("valactiveContainer=kindContainer(def)"))
        assertTrue("선택 글자는 kindAccent(def)", chip.contains("valaccent=kindAccent(def)"))
    }
}
