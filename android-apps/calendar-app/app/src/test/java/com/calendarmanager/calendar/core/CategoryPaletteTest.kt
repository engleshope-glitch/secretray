package com.calendarmanager.calendar.core

import androidx.compose.ui.graphics.Color
import com.calendarmanager.calendar.ui.theme.darkKindColors
import com.calendarmanager.calendar.ui.theme.lightKindColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.16 분류 색 팔레트 — **마흔여덟 색**(기존 24색 + 밝은 24색)과 **직접 고른 `#RRGGBB` 색**.
 *
 * 색은 클라우드 문서(`eventCategories[].color`)에 **id 문자열 또는 `#RRGGBB`** 로 오간다.
 * 그래서 되돌아가면 안 되는 것은
 * ① 기존 24색의 id·순서·대표색(일정수첩 v1.30 · DesktopCalendar v1.0.21 과 같다)
 * ② 새 밝은 24색의 id·대표색(일정수첩 v1.43 · DesktopCalendar v1.40 과 같다)
 * ③ 기존 여섯 id 의 자리(업무=`blue` … 기존 분류가 색을 잃지 않아야 한다)
 * ④ 화면 톤(라이트·다크)의 대비 — 직접 고른 색도 밝기로 계산해 4.5:1 이상을 지킨다.
 *
 * 단위 테스트는 화면을 띄울 수 없으므로, 색 값·톤 표는 여기서 값으로, 칩 그리드·직접 고르기 배선은
 * `ui/CategoryPaletteWiringTest` 가 소스로 확인한다.
 */
class CategoryPaletteTest {

    /** 일정수첩 v1.43 · DesktopCalendar v1.40 과 공유하는 48색 id — **순서까지** 같아야 한다. */
    private val sharedIds = listOf(
        "blue", "green", "rose", "violet", "amber", "teal", "red", "coral", "orange", "yellow", "lime", "mint", "forest", "aqua", "sky", "indigo", "navy", "purple", "plum", "magenta", "pink", "brown", "slate", "gray", "strawberry", "coralpink", "peach", "tangerine", "apricot", "sunshine", "lemon", "butter", "limegreen", "younggreen", "mintgreen", "seafoam", "aquabright", "iceblue", "skyblue", "babyblue", "periwinkle", "blueberry", "lavender", "lilac", "orchid", "hotpink", "rosepink", "cherrypink"
    )

    /** 공유 대표색(라이트). 기존 24색은 v1.2.12 값 그대로, 새 24색은 밝은 대표색 그대로다. */
    private val sharedHex = mapOf(
        "blue" to 0xFF5A689A, "green" to 0xFF487A68, "rose" to 0xFF9A4A60, "violet" to 0xFF6C5A98,
        "amber" to 0xFF966E2E, "teal" to 0xFF2C6C78, "red" to 0xFFC0392B, "coral" to 0xFFBC563A,
        "orange" to 0xFFAC6019, "yellow" to 0xFF8D7017, "lime" to 0xFF637C1F, "mint" to 0xFF2C8267,
        "forest" to 0xFF2E7A4E, "aqua" to 0xFF237E84, "sky" to 0xFF3976BE, "indigo" to 0xFF4A4EA8,
        "navy" to 0xFF2B3A6B, "purple" to 0xFF7A4AA8, "plum" to 0xFF8E3F86, "magenta" to 0xFFA83A99,
        "pink" to 0xFFB8437E, "brown" to 0xFF8A5A34, "slate" to 0xFF5A667A, "gray" to 0xFF70747B,
        "strawberry" to 0xFFFF7B7B, "coralpink" to 0xFFFF8FA3, "peach" to 0xFFFFB07C, "tangerine" to 0xFFFF9F45,
        "apricot" to 0xFFFFCE9E, "sunshine" to 0xFFFFC93C, "lemon" to 0xFFFFE96B, "butter" to 0xFFFFF3B0,
        "limegreen" to 0xFFC3EE62, "younggreen" to 0xFFA6E07A, "mintgreen" to 0xFF6FE3A8, "seafoam" to 0xFF7BE3CF,
        "aquabright" to 0xFF5FE0E8, "iceblue" to 0xFF9BE8F7, "skyblue" to 0xFF63B8FF, "babyblue" to 0xFFA3D2FF,
        "periwinkle" to 0xFF8C9EFF, "blueberry" to 0xFF7890F0, "lavender" to 0xFFB9A6FF, "lilac" to 0xFFD7AEF5,
        "orchid" to 0xFFE88FD8, "hotpink" to 0xFFFF6FB5, "rosepink" to 0xFFFFA0C8, "cherrypink" to 0xFFF26D8E,
    )

    // ------------------------------ id · 대표색 ------------------------------

    @Test
    fun `분류 색은 마흔여덟 가지이고 아이디 순서가 공유 팔레트와 같다`() {
        assertEquals(48, CategoryColor.entries.size)
        assertEquals(sharedIds, CategoryColor.entries.map { it.wire })
        assertEquals(
            "색 id 는 서로 달라야 해요",
            CategoryColor.entries.size,
            CategoryColor.entries.map { it.wire }.toSet().size,
        )
    }

    @Test
    fun `기존 여섯 색의 아이디가 앞자리에 그대로 있다`() {
        // v1.2.11 이하에서 저장한 분류가 색을 잃지 않으려면 id·순서가 그대로여야 한다.
        assertEquals(
            listOf("blue", "green", "rose", "violet", "amber", "teal"),
            CategoryColor.DEFAULT_ORDER.take(6).map { it.wire },
        )
        assertEquals(CategoryColor.BLUE, CategoryColors.work)
        assertEquals(CategoryColor.GREEN, CategoryColors.personal)
        assertEquals(CategoryColor.ROSE, CategoryColors.anniversary)
        assertEquals("업무", Categories.defaultOf("work")!!.name)
    }

    @Test
    fun `기존 스물네 색이 앞자리에 그대로 있고 새 밝은 스물네 색이 뒤에 붙는다`() {
        assertEquals(
            listOf("blue", "green", "rose", "violet", "amber", "teal", "red", "coral", "orange", "yellow",
                "lime", "mint", "forest", "aqua", "sky", "indigo", "navy", "purple", "plum", "magenta",
                "pink", "brown", "slate", "gray"),
            CategoryColor.entries.take(24).map { it.wire },
        )
        assertEquals("strawberry", CategoryColor.entries[24].wire)
        assertEquals("cherrypink", CategoryColor.entries.last().wire)
        // 밝은 계열 24색은 모두 밝다(상대 휘도 0.28 초과 — 기존 여섯 색 0.09~0.25 보다 높다).
        val newColors = CategoryColor.entries.drop(24)
        assertEquals(24, newColors.size)
        assertTrue(
            "새 색 중 어두운 색이 있어요",
            newColors.all { luminance(Color(it.argb(false))) > 0.28 },
        )
        val lightestLegacy = CategoryColor.entries.take(24).maxOf { luminance(Color(it.argb(false))) }
        assertTrue(
            "새 색이 기존 색보다 밝아야 해요",
            newColors.map { luminance(Color(it.argb(false))) }.average() > lightestLegacy,
        )
    }

    @Test
    fun `마흔여덟 색의 대표색이 공유 값과 같다`() {
        val wrong = CategoryColor.entries.filter { it.argb(false) != sharedHex.getValue(it.wire).toInt() }
        assertTrue(
            "공유 대표색과 다른 색: " + wrong.joinToString { "${it.wire}=${hex(it.argb(false))}" },
            wrong.isEmpty(),
        )
    }

    @Test
    fun `모든 색은 불투명하고 라이트·다크 값이 겹치지 않는다`() {
        for (color in CategoryColor.entries) {
            val light = color.argb(false)
            val dark = color.argb(true)
            assertEquals("${color.wire} 라이트 색은 불투명해야 해요", 0xFF, (light ushr 24) and 0xFF)
            assertEquals("${color.wire} 다크 색은 불투명해야 해요", 0xFF, (dark ushr 24) and 0xFF)
        }
        // 기존 스물네 색은 라이트·다크 대표색이 다르다. 새 밝은 색은 밝아서 두 테마에 같은 대표색을 쓴다.
        for (color in CategoryColor.entries.take(24)) {
            assertNotEquals("${color.wire} 라이트·다크가 같아요", color.argb(false), color.argb(true))
        }
        assertEquals(
            "라이트 색이 겹쳐요",
            CategoryColor.entries.size,
            CategoryColor.entries.map { it.argb(false) }.toSet().size,
        )
        assertEquals(
            "다크 색이 겹쳐요",
            CategoryColor.entries.size,
            CategoryColor.entries.map { it.argb(true) }.toSet().size,
        )
    }

    @Test
    fun `색 이름표는 마흔여덟 개가 모두 다르다`() {
        val labels = CategoryColor.entries.map { it.label }
        assertTrue("빈 이름표가 있어요", labels.none { it.isBlank() })
        assertEquals("이름표가 겹쳐요: $labels", labels.size, labels.toSet().size)
    }

    // ------------------------------ 읽기 · 배정 ------------------------------

    @Test
    fun `저장된 색 이름을 그대로 되살린다`() {
        for (color in CategoryColor.entries) {
            assertEquals(color, CategoryColor.of(color.wire))
            assertEquals(color, CategoryColor.of("  " + color.wire.uppercase() + " "))
        }
        // 모르는 값·빈 값은 팔레트를 순서대로 돌려 배정한다(v1.2.11 과 같은 규칙).
        assertEquals(CategoryColor.BLUE, CategoryColor.of(null, 0))
        assertEquals(CategoryColor.GREEN, CategoryColor.of("", 1))
        assertEquals(CategoryColor.GRAY, CategoryColor.of("무지개", 23))
        assertEquals(CategoryColor.of("strawberry"), CategoryColor.of("무지개", 24))
        assertEquals(CategoryColor.BLUE, CategoryColor.of("무지개", 48))
    }

    @Test
    fun `직접 고른 헥스 색을 저장하고 그대로 읽는다`() {
        val custom = CategoryColor.of("#ff9a8b")
        assertTrue(custom.isCustom)
        assertEquals("#FF9A8B", custom.wire)
        assertEquals("#FF9A8B", custom.hex)
        assertEquals(0xFFFF9A8B.toInt(), custom.argb(false))
        assertEquals(custom, CategoryColor.of(" #FF9A8B "))
        assertEquals(custom, CategoryColor.custom("#ff9a8b"))
        // 형식이 틀린 헥스는 직접 고른 색이 아니다(팔레트로 떨어진다).
        assertNotNull(CategoryColor.custom("#FF9A8B"))
        assertNull(CategoryColor.custom("#FF9A8"))
        assertNull(CategoryColor.custom("#GGGGGG"))
        assertNull(CategoryColor.custom("FF9A8B"))
        assertNull(CategoryColor.custom("blue"))
        assertEquals(CategoryColor.BLUE, CategoryColor.of("#GGGGGG", 0))
        // 헥스 표기는 대문자로 맞춘다.
        assertEquals("#ABCDEF", CategoryColorMath.normalizeHex(" #abcdef "))
        assertEquals("#ABCDEF", CategoryColorMath.rgbHex(0xFFABCDEF.toInt()))
    }

    @Test
    fun `새 분류는 아직 쓰지 않은 색을 순서대로 받는다`() {
        assertEquals(CategoryColor.BLUE, Categories.nextColor(emptyList()))
        val used = listOf(Categories.DEFAULTS[0], Categories.DEFAULTS[1])
        assertEquals(CategoryColor.ROSE, Categories.nextColor(used))
        // 마흔여덟 색을 모두 쓰면 처음 색부터 다시 돈다.
        val all = CategoryColor.entries.map { EventCategory("cat_${it.wire}", it.label, "", it) }
        assertEquals(CategoryColor.BLUE, Categories.nextColor(all))
        // 직접 고른 색은 프리셋 자리를 차지하지 않는다.
        val withCustom = listOf(Categories.DEFAULTS[0], Categories.DEFAULTS[1],
            EventCategory("cat_custom", "직접", "", CategoryColor.custom("#FF9A8B")!!))
        assertEquals(CategoryColor.ROSE, Categories.nextColor(withCustom))
    }

    @Test
    fun `맞춤 분류는 새 색을 골라 저장하고 다시 읽는다`() {
        val saved = CategoryEdits.add(TestDocs.empty(), "여행", "✈️", CategoryColor.SKY)
        assertTrue(saved != null)
        val category = saved!!.live.first { it.id.startsWith("cat_") }
        assertEquals(CategoryColor.SKY, category.color)
        assertEquals("sky", category.toJson().string("color"))
        assertEquals(CategoryColor.SKY, Categories.fromDocument(saved.doc).first { it.id == category.id }.color)
    }

    @Test
    fun `직접 고른 색 분류도 문서에 헥스로 저장하고 다시 읽는다`() {
        val custom = CategoryColor.custom("#FF9A8B")!!
        val saved = CategoryEdits.add(TestDocs.empty(), "여행", "✈️", custom)
        assertNotNull(saved)
        val category = saved!!.live.first { it.id.startsWith("cat_") }
        assertEquals("#FF9A8B", category.toJson().string("color"))
        assertEquals("#FF9A8B", Categories.fromDocument(saved.doc).first { it.id == category.id }.color.wire)
        assertTrue(Categories.fromDocument(saved.doc).first { it.id == category.id }.color.isCustom)
        // 색 고치기 — 이름은 그대로, 색만 직접 고른 색으로.
        val updated = CategoryEdits.update(saved.doc, category.id, "출장", "🧳", CategoryColor.custom("#123456")!!)
        assertNotNull(updated)
        assertEquals("#123456", updated!!.live.first { it.id == category.id }.color.wire)
        // 기본 분류에 직접 고른 색을 넣어도 그대로 남는다.
        val workCustom = CategoryEdits.update(TestDocs.empty(), Categories.WORK, "업무", "💼", custom)
        assertNotNull(workCustom)
        assertEquals("#FF9A8B", workCustom!!.live.first { it.id == Categories.WORK }.color.wire)
    }

    // ------------------------------ 화면 톤 · 대비 ------------------------------

    @Test
    fun `마흔여덟 색 모두 라이트·다크 화면 톤이 있다`() {
        assertEquals(CategoryColor.entries.size, lightKindColors.tones.size)
        assertEquals(CategoryColor.entries.size, darkKindColors.tones.size)
        assertTrue(
            "톤이 빠진 색: " + CategoryColor.entries.filter { it !in lightKindColors.tones }.map { it.wire },
            CategoryColor.entries.all { it in lightKindColors.tones },
        )
        assertTrue(
            "다크 톤이 빠진 색: " + CategoryColor.entries.filter { it !in darkKindColors.tones }.map { it.wire },
            CategoryColor.entries.all { it in darkKindColors.tones },
        )
        // 색마다 글자(fg) 색이 서로 달라야 한다(같은 톤으로 뭉치면 고른 색이 구별되지 않는다).
        assertEquals(
            CategoryColor.entries.size,
            CategoryColor.entries.map { hex(lightKindColors.tone(it).fg) }.toSet().size,
        )
        assertEquals(
            CategoryColor.entries.size,
            CategoryColor.entries.map { hex(darkKindColors.tone(it).fg) }.toSet().size,
        )
        // 알약 바탕과 글자가 같은 색이면 안 된다.
        for (color in CategoryColor.entries) {
            assertNotEquals("${color.wire} 알약과 글자가 같아요", lightKindColors.tone(color).fg, lightKindColors.tone(color).container)
            assertNotEquals("${color.wire} 다크 알약과 글자가 같아요", darkKindColors.tone(color).fg, darkKindColors.tone(color).container)
        }
    }

    @Test
    fun `글자와 막대 대비가 4대4대1 이상이다`() {
        // 앱 배경(라이트 #FCFCFD)에 가까운 흰색, 다크 배경 #1A1A20 기준.
        val white = Color(0xFFFCFCFD)
        val darkBg = Color(0xFF1A1A20)
        for (color in CategoryColor.entries) {
            val light = lightKindColors.tone(color)
            val dark = darkKindColors.tone(color)
            assertTrue(
                "${color.wire} 라이트 글자가 배경에 묻혀요: ${contrast(light.fg, white)}",
                contrast(light.fg, white) >= 4.4,
            )
            assertTrue(
                "${color.wire} 라이트 알약 글자가 묻혀요: ${contrast(light.fg, light.container)}",
                contrast(light.fg, light.container) >= 4.4,
            )
            // 막대(Pill) 바탕은 흰 글자가 읽히는 밝기까지 어둡게 만든 뒤([BarStyle.pillFill]) 흰 글씨를 쓴다.
            val lightPill = Color(BarStyle.pillFill(hex(light.bar)))
            assertTrue(
                "${color.wire} 라이트 막대에 흰 글씨가 묻혀요: ${contrast(Color.White, lightPill)}",
                contrast(Color.White, lightPill) >= 4.4,
            )
            assertTrue(
                "${color.wire} 다크 글자가 배경에 묻혀요: ${contrast(dark.fg, darkBg)}",
                contrast(dark.fg, darkBg) >= 4.4,
            )
            assertTrue(
                "${color.wire} 다크 알약 글자가 묻혀요: ${contrast(dark.fg, dark.container)}",
                contrast(dark.fg, dark.container) >= 4.4,
            )
            assertTrue(
                "${color.wire} 다크 막대에 흰 글씨가 묻혀요: ${contrast(Color.White, dark.bar)}",
                contrast(Color.White, dark.bar) >= 4.4,
            )
        }
    }

    @Test
    fun `라이트 막대는 대표색 그대로이고 알약은 그보다 옅다`() {
        for (color in CategoryColor.entries) {
            val tone = lightKindColors.tone(color)
            assertEquals("${color.wire} 막대는 대표색과 같아야 해요", color.argb(false), hex(tone.bar))
            assertTrue(
                "${color.wire} 알약이 글자보다 어두워요", luminance(tone.container) > luminance(tone.fg),
            )
        }
    }

    @Test
    fun `직접 고른 색도 라이트·다크 톤이 계산되고 대비 4대4대1 이상이다`() {
        val white = Color(0xFFFCFCFD)
        val darkBg = Color(0xFF1A1A20)
        val samples = listOf("#FF9A8B", "#FFE45C", "#7FE7E0", "#C9B8FF", "#12A150", "#1E293B", "#000000", "#FFFFFF", "#7F7F7F")
        for (hexValue in samples) {
            val color = CategoryColor.custom(hexValue)!!
            assertTrue(color.isCustom)
            for ((name, kinds, bg) in listOf(
                Triple("라이트", lightKindColors, white),
                Triple("다크", darkKindColors, darkBg),
            )) {
                val tone = kinds.tone(color)
                val tag = "$hexValue($name)"
                assertTrue("$tag 글자가 배경에 묻혀요: ${contrast(tone.fg, bg)}", contrast(tone.fg, bg) >= 4.4)
                assertTrue("$tag 알약 글자가 묻혀요: ${contrast(tone.fg, tone.container)}", contrast(tone.fg, tone.container) >= 4.4)
                val pill = Color(BarStyle.pillFill(hex(tone.bar)))
                assertTrue("$tag 막대에 흰 글씨가 묻혀요: ${contrast(Color.White, pill)}", contrast(Color.White, pill) >= 4.4)
            }
            val lightTone = lightKindColors.tone(color)
            assertEquals("$hexValue 라이트 막대는 고른 색 그대로", color.argb(false), hex(lightTone.bar))
            assertNotEquals("$hexValue 다크 톤이 라이트와 같아요", lightTone.fg, darkKindColors.tone(color).fg)
        }
    }

    @Test
    fun `HSV 색 고르기 값과 헥스가 서로 돌아온다`() {
        // 기본 빨강·초록·파랑·노랑·흰색·검정
        assertEquals("#FF0000", CategoryColorMath.hexFromHsv(0f, 1f, 1f))
        assertEquals("#00FF00", CategoryColorMath.hexFromHsv(120f, 1f, 1f))
        assertEquals("#0000FF", CategoryColorMath.hexFromHsv(240f, 1f, 1f))
        assertEquals("#FFFF00", CategoryColorMath.hexFromHsv(60f, 1f, 1f))
        assertEquals("#FFFFFF", CategoryColorMath.hexFromHsv(0f, 0f, 1f))
        assertEquals("#000000", CategoryColorMath.hexFromHsv(0f, 0f, 0f))
        // 360° 는 0° 와 같다
        assertEquals("#FF0000", CategoryColorMath.hexFromHsv(360f, 1f, 1f))
        // 헥스 → HSV → 헥스 왕복
        for (h in listOf("#FF9A8B", "#4F46E5", "#22C55E", "#FACC15", "#0EA5E9")) {
            val argb = CategoryColorMath.parseHex(h)!!
            val (hue, sat, value) = CategoryColorMath.hsvFromArgb(argb)
            assertTrue(hue in 0f..360f)
            assertTrue(sat in 0f..1f)
            assertTrue(value in 0f..1f)
            assertEquals(h, CategoryColorMath.hexFromHsv(hue, sat, value))
        }
    }

    // ------------------------------ 도우미 ------------------------------

    private object CategoryColors {
        val work: CategoryColor = CategoryColor.of("blue")
        val personal: CategoryColor = CategoryColor.of("green")
        val anniversary: CategoryColor = CategoryColor.of("rose")
    }

    private fun hex(argb: Int): String = "#%08X".format(argb)

    private fun hex(color: Color): Int {
        fun c(v: Float) = (v * 255f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (c(color.red) shl 16) or (c(color.green) shl 8) or c(color.blue)
    }

    /** 상대 휘도(WCAG) — Compose Color 의 0~1 sRGB 성분으로 계산한다. */
    private fun luminance(color: Color): Double {
        fun channel(v: Float): Double {
            val c = v.toDouble()
            return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    @Test
    fun `색 id 는 비어 있지 않고 소문자 영문이다`() {
        for (color in CategoryColor.entries) {
            assertFalse(color.wire.isBlank())
            assertTrue("${color.wire} 는 소문자 영문이어야 해요", color.wire.all { it in 'a'..'z' })
            assertFalse(color.isCustom)
        }
    }
}
