package com.memomanager.memo.core

import com.memomanager.memo.core.json.Json
import com.memomanager.memo.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 분류 색 24색 이름표 (v1.0.11).
 *
 * `DesktopCalendar v1.0.21`·`일정수첩 v1.30` 과 **같은 ID·같은 순서·같은 대표 값**인지,
 * 배지 글자가 바탕과 충분히 대비되는지(라이트·다크), 예전 파스텔 이름·`lavender` 가 그대로 읽히는지,
 * 새 색이 저장 문서를 왕복해도 값이 바뀌지 않는지를 고정한다.
 */
class MemoPaletteTest {

    /** 일정수첩 v1.30 변경사항의 24색 이름표 — 순서까지 같아야 한다. */
    private val expected: List<Triple<String, String, Int>> = listOf(
        Triple("blue", "파랑", 0x5A689A),
        Triple("green", "초록", 0x487A68),
        Triple("rose", "분홍", 0x9A4A60),
        Triple("violet", "보라", 0x6C5A98),
        Triple("amber", "주황", 0x966E2E),
        Triple("teal", "청록", 0x2C6C78),
        Triple("red", "빨강", 0xC0392B),
        Triple("coral", "산호", 0xBC563A),
        Triple("orange", "오렌지", 0xAC6019),
        Triple("yellow", "노랑", 0x8D7017),
        Triple("lime", "라임", 0x637C1F),
        Triple("mint", "민트", 0x2C8267),
        Triple("forest", "숲색", 0x2E7A4E),
        Triple("aqua", "물빛", 0x237E84),
        Triple("sky", "하늘", 0x3976BE),
        Triple("indigo", "남보라", 0x4A4EA8),
        Triple("navy", "남색", 0x2B3A6B),
        Triple("purple", "자주", 0x7A4AA8),
        Triple("plum", "자두", 0x8E3F86),
        Triple("magenta", "자홍", 0xA83A99),
        Triple("pink", "연분홍", 0xB8437E),
        Triple("brown", "갈색", 0x8A5A34),
        Triple("slate", "슬레이트", 0x5A667A),
        Triple("gray", "회색", 0x70747B),
    )

    @Test
    fun `고르는 색은 24색이고 순서와 ID 가 다른 앱과 같다`() {
        assertEquals(24, MemoColor.palette.size)
        assertEquals(MemoColor.GRID_COLUMNS, 8)
        MemoColor.palette.forEachIndexed { index, color ->
            val (wire, label, rgb) = expected[index]
            assertEquals("${index + 1}번째 색 ID", wire, color.wire)
            assertEquals("${index + 1}번째 색 이름", label, color.label)
            assertEquals("${index + 1}번째 대표 색", rgb, color.rgb)
        }
        // 같은 색 값이 두 번 들어가지 않는다(그리드에서 구분이 안 되는 칸이 없게).
        assertEquals(24, MemoPalette.distinctCount())
        assertEquals(24, MemoColor.palette.map { it.wire }.distinct().size)
    }

    @Test
    fun `예전 파스텔 다섯 이름을 그대로 읽고 lavender 는 그리드에 넣지 않는다`() {
        assertEquals(MemoColor.YELLOW, MemoColor.of("yellow"))
        assertEquals(MemoColor.SKY, MemoColor.of("sky"))
        assertEquals(MemoColor.MINT, MemoColor.of("mint"))
        assertEquals(MemoColor.PINK, MemoColor.of("pink"))
        assertEquals(MemoColor.LAVENDER, MemoColor.of("lavender"))
        assertEquals(MemoColor.LAVENDER, MemoColor.of("  lavender  "))
        // 레거시 색은 이름표에 남아 있지만 고르는 24색에는 없다.
        assertFalse(MemoColor.LAVENDER.inPalette)
        assertFalse(MemoColor.palette.contains(MemoColor.LAVENDER))
        assertEquals(24, MemoColor.wires.filter { it != "lavender" }.size)
    }

    @Test
    fun `모르는 색 값은 예전처럼 노랑으로 읽는다`() {
        assertEquals(MemoColor.YELLOW, MemoColor.of("neon"))
        assertEquals(MemoColor.YELLOW, MemoColor.of(""))
        assertEquals(MemoColor.YELLOW, MemoColor.of(null))
        assertFalse(MemoColor.knows("neon"))
        assertTrue(MemoColor.knows("forest"))
    }

    @Test
    fun `배지 글자는 라이트와 다크 모두에서 바탕과 4_5 대 1 이상 대비된다`() {
        for (color in MemoColor.entries) {
            for (dark in listOf(false, true)) {
                val fg = MemoPalette.badgeAccentArgb(color, dark)
                val bg = MemoPalette.containerArgb(color, dark)
                val ratio = MemoPalette.contrastRatio(fg, bg)
                assertTrue(
                    "${color.wire}(${if (dark) "다크" else "라이트"}) 대비 $ratio",
                    ratio >= MemoPalette.MIN_CONTRAST - 0.01,
                )
                // v1.1.4 — 알파가 0 이면 Compose Color(Int) 가 완전 투명으로 그린다.
                assertEquals("${color.wire} 배지 글자 알파", 0xFF, MemoPalette.alpha(fg))
                assertEquals("${color.wire} 배지 바탕 알파", 0xFF, MemoPalette.alpha(bg))
            }
        }
    }

    @Test
    fun `배지 바탕은 라이트에서 옅고 다크에서 어둡다`() {
        for (color in MemoColor.palette) {
            val light = MemoPalette.containerArgb(color, dark = false)
            val dark = MemoPalette.containerArgb(color, dark = true)
            assertTrue("${color.wire} 라이트 배지", MemoPalette.luminance(light) > 0.75)
            assertTrue("${color.wire} 다크 배지", MemoPalette.luminance(dark) < 0.15)
        }
    }

    @Test
    fun `색 칸의 표시는 칸 색과 눈에 띄게 다르다`() {
        for (color in MemoColor.palette) {
            for (dark in listOf(false, true)) {
                val mark = MemoPalette.onSwatchArgb(color, dark)
                val swatch = MemoPalette.swatchArgb(color, dark)
                // 큰 그래픽 기준(3:1) 이상.
                assertTrue(
                    "${color.wire} 칸 표시 대비",
                    MemoPalette.contrastRatio(mark, swatch) >= 3.0,
                )
            }
        }
    }

    @Test
    fun `칸 색은 대표 색이고 다크에서는 밝힌 값을 쓴다`() {
        assertEquals(0xFF2E7A4E.toInt(), MemoPalette.swatchArgb(MemoColor.FOREST))
        assertEquals(0xFF3B9B63.toInt(), MemoPalette.swatchArgb(MemoColor.FOREST, dark = true))
        assertEquals(0xFF5A689A.toInt(), MemoPalette.swatchArgb(MemoColor.BLUE))
        assertEquals("#2E7A4E", MemoPalette.hex(MemoPalette.swatchArgb(MemoColor.FOREST)))
    }

    @Test
    fun `위젯처럼 정해진 바탕 위에서도 분류 색이 읽힌다`() {
        for (color in MemoColor.palette) {
            val onLight = MemoPalette.accentOn(color, WidgetStyle.LIGHT_BG)
            val onDark = MemoPalette.accentOn(color, WidgetStyle.DARK_BG)
            assertTrue(
                "${color.wire} 밝은 위젯 대비",
                MemoPalette.contrastRatio(onLight, WidgetStyle.LIGHT_BG) >= MemoPalette.MIN_CONTRAST - 0.01,
            )
            assertTrue(
                "${color.wire} 어두운 위젯 대비",
                MemoPalette.contrastRatio(onDark, WidgetStyle.DARK_BG) >= MemoPalette.MIN_CONTRAST - 0.01,
            )
            // 어두운 바탕에서는 밝은 쪽, 밝은 바탕에서는 어두운 쪽으로 칠한다.
            assertTrue("${color.wire} 어두운 바탕", MemoPalette.luminance(onDark) > MemoPalette.luminance(WidgetStyle.DARK_BG))
            assertTrue("${color.wire} 밝은 바탕", MemoPalette.luminance(onLight) < MemoPalette.luminance(WidgetStyle.LIGHT_BG))
        }
    }

    @Test
    fun `새 색을 고른 분류는 저장 문서를 왕복해도 색이 그대로다`() {
        val stored = MemoKinds.add(emptyList(), "숲", "🌳", MemoColor.FOREST, "2026-12-08T00:00:00.000Z")!!
        val doc = JsonValue.Obj.of("memoKinds" to MemoKinds.toArray(stored))
        val parsed = MemoKinds.parse(doc)
        assertEquals(1, parsed.size)
        assertEquals(MemoColor.FOREST, parsed.first().color)
        assertEquals("forest", parsed.first().color.wire)

        // 문서를 다시 문자열로 만들어도 값이 바뀌지 않는다.
        val json = Json.encode(doc)
        assertTrue(json.contains("\"color\":\"forest\""))
        val again = MemoKinds.parse(Json.parseObjectOrNull(json))
        assertEquals(MemoColor.FOREST, again.first().color)
    }

    @Test
    fun `메모의 색 값도 새 24색을 그대로 보존한다`() {
        val memo = Memos.fromJson(
            Json.parseObjectOrNull("""{"id":"mm_1","text":"한 줄","color":"plum","kind":"k_x"}""")!!,
        )!!
        assertEquals(MemoColor.PLUM, memo.color)
        assertEquals("plum", memo.color.wire)
        assertTrue(Json.encode(memo.toJson()).contains("\"color\":\"plum\""))
    }

    @Test
    fun `분류를 고칠 때 새 색으로 바꿀 수 있다`() {
        val created = MemoKinds.add(emptyList(), "쇼핑", "🛒", MemoColor.PINK, "2026-12-08T00:00:00.000Z")!!
        val id = created.first().id
        val change = MemoKinds.rename(
            created,
            emptyList(),
            id,
            "쇼핑",
            "🛒",
            MemoColor.NAVY,
            "2026-12-08T01:00:00.000Z",
        )
        assertNotNull(change)
        assertEquals(MemoColor.NAVY, change!!.kinds.first { it.id == id }.color)
    }

    @Test
    fun `기본 분류의 색도 24색 안에 있다`() {
        for (def in MemoKinds.defaults) {
            assertTrue("${def.id} 색", def.color.inPalette)
        }
        assertEquals(MemoColor.SKY, MemoKinds.defaults.first { it.id == MemoKinds.WORK }.color)
        assertEquals(MemoColor.MINT, MemoKinds.defaults.first { it.id == MemoKinds.PERSONAL }.color)
    }

    @Test
    fun `대비 계산은 WCAG 기준값을 따른다`() {
        // 흰색과 검정은 21:1.
        assertEquals(21.0, MemoPalette.contrastRatio(0xFFFFFF, 0x000000), 0.01)
        assertEquals(1.0, MemoPalette.contrastRatio(0xFFFFFF, 0xFFFFFF), 0.01)
        // 어두운 바탕 판단.
        assertTrue(MemoPalette.isDark(0x1C1C21))
        assertFalse(MemoPalette.isDark(0xFFFFFF))
    }

    @Test
    fun `새 분류의 미리 고른 색은 노랑에서 시작해 24색을 돌려 쓴다`() {
        assertEquals(MemoColor.YELLOW, MemoPalette.defaultColorFor(0))
        assertEquals(MemoColor.LIME, MemoPalette.defaultColorFor(1))
        // 24개를 돌면 다시 노랑.
        assertEquals(MemoColor.YELLOW, MemoPalette.defaultColorFor(24))
        for (i in 0 until 24) {
            assertTrue(MemoPalette.defaultColorFor(i).inPalette)
        }
    }

    // ------------------------------ v1.1.3: 메모 카드 바탕 ------------------------------

    @Test
    fun `메모 카드 바탕은 24색 모두 라이트와 다크에서 제목과 보조 글자 대비가 4_5 대 1 이상이다`() {
        for (color in MemoColor.entries) {
            for (dark in listOf(false, true)) {
                val bg = MemoPalette.cardArgb(color, dark)
                val title = MemoPalette.cardTitleArgb(color, dark)
                val sub = MemoPalette.cardSubArgb(color, dark)
                val titleRatio = MemoPalette.contrastRatio(title, bg)
                val subRatio = MemoPalette.contrastRatio(sub, bg)
                val where = if (dark) "다크" else "라이트"
                assertTrue("${color.wire}($where) 제목 대비 $titleRatio", titleRatio >= MemoPalette.MIN_CONTRAST - 0.01)
                assertTrue("${color.wire}($where) 보조 대비 $subRatio", subRatio >= MemoPalette.MIN_CONTRAST - 0.01)
            }
        }
    }

    @Test
    fun `메모 카드 바탕은 라이트에서 밝고 다크에서 어둡고 원래 바탕색과 눈에 띄게 다르다`() {
        for (color in MemoColor.palette) {
            val light = MemoPalette.cardArgb(color, dark = false)
            val dark = MemoPalette.cardArgb(color, dark = true)
            assertTrue("${color.wire} 라이트 카드", MemoPalette.luminance(light) > 0.6)
            assertTrue("${color.wire} 다크 카드", MemoPalette.luminance(dark) < 0.15)
            assertFalse("${color.wire} 라이트 카드는 흰 바탕 그대로가 아니다", MemoPalette.close(light, MemoPalette.LIGHT_SURFACE, 4))
            assertFalse("${color.wire} 다크 카드는 어두운 바탕 그대로가 아니다", MemoPalette.close(dark, MemoPalette.DARK_SURFACE, 4))
        }
    }

    @Test
    fun `기본 분류 배지 글자도 배지 바탕과 4_5 대 1 이상으로 보정된다`() {
        val personal = MemoPalette.readableOn(0x1B8A63, 0xDDF3E9)
        assertTrue(MemoPalette.contrastRatio(personal, 0xDDF3E9) >= MemoPalette.MIN_CONTRAST - 0.01)
        val work = MemoPalette.readableOn(0x4F46E5, 0xE0E7FF)
        assertTrue(MemoPalette.contrastRatio(work, 0xE0E7FF) >= MemoPalette.MIN_CONTRAST - 0.01)
    }

    @Test
    fun `색 고르는 시트는 24색 그리드를 쓴다`() {
        val sheet = listOf(
            java.io.File("src/main/java/com/memomanager/memo/ui/KindManagerSheet.kt"),
            java.io.File("app/src/main/java/com/memomanager/memo/ui/KindManagerSheet.kt"),
        ).first { it.exists() }.readText().filterNot { it.isWhitespace() }
        assertTrue("24색 그리드", sheet.contains("ColorSwatchGrid(selected=color,onSelect={color=it})"))
        assertTrue("그리드에 24색", sheet.contains("valcolors=if(selected.inPalette)MemoColor.paletteelseMemoColor.palette+MemoColor.LAVENDER"))
        assertTrue("8칸 기준", sheet.contains("if(eight>=minCell)returnMemoColor.GRID_COLUMNS"))
        // 예전 파스텔 가로 칩(5색)은 더 이상 쓰지 않는다.
        assertFalse("예전 5색 칩 제거", sheet.contains("pastelContainer(item)"))
        assertTrue("칸마다 색 이름", sheet.contains("contentDescription=\""))
    }
}
