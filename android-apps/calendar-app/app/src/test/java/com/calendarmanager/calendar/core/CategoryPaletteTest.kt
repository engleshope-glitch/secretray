package com.calendarmanager.calendar.core

import androidx.compose.ui.graphics.Color
import com.calendarmanager.calendar.ui.theme.darkKindColors
import com.calendarmanager.calendar.ui.theme.lightKindColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.12 분류 색 팔레트 — **스물네 색**과 **일정수첩 v1.30 · DesktopCalendar v1.0.21 과 같은 색 id·대표색**.
 *
 * 색은 클라우드 문서(`eventCategories[].color`)에 **id 문자열**로 오간다. 그래서 되돌아가면 안 되는 것은
 * ① id 와 순서(다른 앱이 저장한 색을 그대로 읽어야 한다) ② 대표색 값(세 앱이 같은 색으로 보여야 한다)
 * ③ 기존 여섯 id 의 자리(업무=`blue` … 기존 분류가 색을 잃지 않아야 한다) ④ 화면 톤(라이트·다크)의 대비다.
 *
 * 단위 테스트는 화면을 띄울 수 없으므로, 색 값·톤 표는 여기서 값으로, 칩 그리드 배선은
 * `ui/CategoryPaletteWiringTest` 가 소스로 확인한다.
 */
class CategoryPaletteTest {

    /** 일정수첩 v1.30 · DesktopCalendar v1.0.21 과 공유하는 24색 id — **순서까지** 같아야 한다. */
    private val sharedIds = listOf(
        "blue", "green", "rose", "violet", "amber", "teal",
        "red", "coral", "orange", "yellow", "lime", "mint", "forest", "aqua", "sky",
        "indigo", "navy", "purple", "plum", "magenta", "pink", "brown", "slate", "gray",
    )

    /** 공유 대표색(라이트). */
    private val sharedHex = mapOf(
        "blue" to 0xFF5A689A, "green" to 0xFF487A68, "rose" to 0xFF9A4A60,
        "violet" to 0xFF6C5A98, "amber" to 0xFF966E2E, "teal" to 0xFF2C6C78,
        "red" to 0xFFC0392B, "coral" to 0xFFBC563A, "orange" to 0xFFAC6019,
        "yellow" to 0xFF8D7017, "lime" to 0xFF637C1F, "mint" to 0xFF2C8267,
        "forest" to 0xFF2E7A4E, "aqua" to 0xFF237E84, "sky" to 0xFF3976BE,
        "indigo" to 0xFF4A4EA8, "navy" to 0xFF2B3A6B, "purple" to 0xFF7A4AA8,
        "plum" to 0xFF8E3F86, "magenta" to 0xFFA83A99, "pink" to 0xFFB8437E,
        "brown" to 0xFF8A5A34, "slate" to 0xFF5A667A, "gray" to 0xFF70747B,
    )

    // ------------------------------ id · 대표색 ------------------------------

    @Test
    fun `분류 색은 스물네 가지이고 아이디 순서가 공유 팔레트와 같다`() {
        assertEquals(24, CategoryColor.entries.size)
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
    fun `스물네 색의 대표색이 공유 값과 같다`() {
        val wrong = CategoryColor.entries.filter { it.argb(false) != sharedHex.getValue(it.wire).toInt() }
        assertTrue(
            "공유 대표색과 다른 색: " + wrong.joinToString { "${it.wire}=${hex(it.argb(false))}" },
            wrong.isEmpty(),
        )
    }

    @Test
    fun `모든 색은 불투명하고 라이트·다크 값이 서로 다르며 겹치지 않는다`() {
        for (color in CategoryColor.entries) {
            val light = color.argb(false)
            val dark = color.argb(true)
            assertEquals("${color.wire} 라이트 색은 불투명해야 해요", 0xFF, (light ushr 24) and 0xFF)
            assertEquals("${color.wire} 다크 색은 불투명해야 해요", 0xFF, (dark ushr 24) and 0xFF)
            assertNotEquals("${color.wire} 라이트·다크가 같아요", light, dark)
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
    fun `색 이름표는 스물네 개가 모두 다르다`() {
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
        assertEquals(CategoryColor.BLUE, CategoryColor.of("무지개", 24))
    }

    @Test
    fun `새 분류는 아직 쓰지 않은 색을 순서대로 받는다`() {
        assertEquals(CategoryColor.BLUE, Categories.nextColor(emptyList()))
        val used = listOf(Categories.DEFAULTS[0], Categories.DEFAULTS[1])
        assertEquals(CategoryColor.ROSE, Categories.nextColor(used))
        // 스물네 색을 모두 쓰면 처음 색부터 다시 돈다.
        val all = CategoryColor.entries.map { EventCategory("cat_${it.wire}", it.label, "", it) }
        assertEquals(CategoryColor.BLUE, Categories.nextColor(all))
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

    // ------------------------------ 화면 톤 · 대비 ------------------------------

    @Test
    fun `스물네 색 모두 라이트·다크 화면 톤이 있다`() {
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
            assertTrue(
                "${color.wire} 라이트 막대에 흰 글씨가 묻혀요: ${contrast(Color.White, light.bar)}",
                contrast(Color.White, light.bar) >= 4.4,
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
                "${color.wire} 알약이 글자보다 어두워요",
                luminance(tone.container) > luminance(tone.fg),
            )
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
        }
    }
}
