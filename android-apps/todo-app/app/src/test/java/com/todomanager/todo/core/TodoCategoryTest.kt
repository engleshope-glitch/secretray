package com.todomanager.todo.core

import com.todomanager.todo.core.json.Json
import com.todomanager.todo.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 사용자가 만드는 분류 — 기본값·정리·색 자동 배정·모르는 kind 처리. */
class TodoCategoryTest {

    private val now = "2026-12-03T01:00:00.000Z"

    private fun docWith(categoriesJson: String): JsonValue.Obj =
        Json.parseObjectOrNull("""{"todoCategories":$categoriesJson}""")!!

    @Test
    fun `분류가 없는 문서는 기본 업무 개인 두 가지`() {
        val list = Categories.fromDocument(null)
        assertEquals(2, list.size)
        assertEquals(Categories.WORK, list[0].id)
        assertEquals("업무", list[0].name)
        assertEquals("💼", list[0].emoji)
        assertEquals(CategoryColor.GREEN, list[0].color)
        assertEquals(Categories.PERSONAL, list[1].id)
        assertEquals("개인", list[1].name)
        assertEquals("🏠", list[1].emoji)
        assertEquals(CategoryColor.BLUE, list[1].color)
        // 문서 키가 아예 없으면 "저장된 목록 없음" 이다.
        assertTrue(!Categories.hasStored(Json.parseObjectOrNull("""{"todos":[]}""")))
        assertTrue(!Categories.hasStored(null))
    }

    @Test
    fun `저장된 목록과 색 이모지를 그대로 읽는다`() {
        val doc = docWith(
            """[
              {"id":"work","name":"회사","emoji":"🏢","color":"teal","createdAt":"$now"},
              {"id":"personal","name":"집","emoji":"","color":"rose","createdAt":"$now"},
              {"id":"cat_shop","name":"쇼핑","emoji":"🛍","color":"violet","createdAt":"$now"}
            ]""",
        )
        val list = Categories.fromDocument(doc)
        assertEquals(listOf("work", "personal", "cat_shop"), list.map { it.id })
        assertEquals("회사", list[0].name)
        assertEquals("🏢", list[0].emoji)
        assertEquals(CategoryColor.TEAL, list[0].color)
        // 이모지를 지운 분류는 기본 이모지를 되살리지 않는다.
        assertEquals("", list[1].emoji)
        assertEquals("쇼핑", list[2].name)
        assertEquals(CategoryColor.VIOLET, list[2].color)
        assertTrue(Categories.hasStored(doc))
    }

    @Test
    fun `이름 12자 이모지 8자까지만 남긴다`() {
        val longName = "가".repeat(30)
        val created = Categories.create(longName, "🌟".repeat(9), null, emptyList(), now)!!
        assertEquals(Categories.MAX_NAME, created.name.length)
        assertEquals(Categories.MAX_EMOJI, created.emoji.length)
    }

    @Test
    fun `id 가 겹치면 앞의 것만 남기고 이상한 id 는 거른다`() {
        val list = Categories.normalize(
            listOf(
                TodoCategory("work", "업무", "💼"),
                TodoCategory("work", "두번째 업무", "💼"),
                TodoCategory("bad id!", "이상한 id"),
                TodoCategory("", "빈 id"),
                TodoCategory("cat_a", ""),            // 이름 없음 → 버린다
                TodoCategory("cat_b", "  건강  "),
            ),
        )
        assertEquals(listOf("work", "cat_b"), list.map { it.id })
        assertEquals("업무", list[0].name)
        assertEquals("건강", list[1].name)
    }

    @Test
    fun `분류는 12개까지만`() {
        val many = (1..20).map { TodoCategory("cat_$it", "분류 $it") }
        assertEquals(Categories.MAX, Categories.normalize(many).size)
    }

    @Test
    fun `목록이 비어 있으면 기본 분류로 돌아간다`() {
        assertEquals(2, Categories.fromDocument(docWith("[]")).size)
    }

    @Test
    fun `새 분류는 안 쓴 색을 차례로 받는다`() {
        var existing = emptyList<TodoCategory>()
        val colors = ArrayList<CategoryColor>()
        repeat(Categories.MAX) { i ->
            val created = Categories.create("분류 $i", "", null, existing, now)!!
            colors.add(created.color)
            existing = existing + created
        }
        // 스물네 색이므로 분류 최대치(12개)까지는 같은 색이 겹치지 않는다.
        assertEquals(Categories.MAX, colors.toSet().size)
        assertEquals(CategoryColor.PALETTE.take(Categories.MAX), colors)
        // 팔레트를 다 쓰면 처음 색으로 돌아간다.
        val all = CategoryColor.PALETTE.mapIndexed { i, c -> TodoCategory("cat_$i", "x", "", c) }
        assertEquals(CategoryColor.PALETTE.first(), Categories.nextColor(all))
        // 고른 색은 그대로.
        val chosen = Categories.create("고른 색", "", CategoryColor.ROSE, Categories.defaults(), now)!!
        assertEquals(CategoryColor.ROSE, chosen.color)
    }

    @Test
    fun `이름이 비면 분류를 만들지 않는다`() {
        assertNull(Categories.create("   ", "", null, emptyList(), now))
        assertNull(Categories.create("하나", "", null, List(Categories.MAX) { TodoCategory("cat_$it", "x") }, now))
    }

    @Test
    fun `할 일에만 있는 모르는 kind 를 분류로 더한다`() {
        val todos = listOf(
            Todo("td_1", "a", Categories.WORK, createdAt = now),
            Todo("td_2", "b", "cat_old", createdAt = now),
        )
        val list = Categories.ensureKnown(Categories.defaults(), todos)
        assertEquals(3, list.size)
        assertEquals("cat_old", list.last().id)
        assertEquals("cat_old", list.last().name)
        // 이미 있으면 그대로.
        assertEquals(list, Categories.ensureKnown(list, todos))
    }

    @Test
    fun `모르는 kind 라도 임시 분류로 화면에 보인다`() {
        val resolved = Categories.resolve(Categories.defaults(), "cat_x")
        assertEquals("cat_x", resolved.id)
        assertEquals("cat_x", resolved.name)
    }

    @Test
    fun `삭제할 때 옮겨 갈 분류는 개인 먼저`() {
        val list = Categories.defaults() + TodoCategory("cat_a", "쇼핑")
        assertEquals(Categories.PERSONAL, Categories.fallbackFor(list, "cat_a")!!.id)
        // 개인을 지울 때는 첫 분류.
        assertEquals(Categories.WORK, Categories.fallbackFor(list, Categories.PERSONAL)!!.id)
    }

    @Test
    fun `로그인 첫 합치기는 원격을 먼저 두고 로컬만 더한다`() {
        val remote = Categories.defaults()
        val local = listOf(
            TodoCategory("work", "회사", "🏢", CategoryColor.TEAL),
            TodoCategory("cat_shop", "쇼핑", "🛍", CategoryColor.VIOLET),
        )
        val merged = Categories.merge(remote, local)
        assertEquals(3, merged.size)
        // 원격이 이미 아는 work 는 원격 이름을 지킨다.
        assertEquals("업무", merged[0].name)
        assertEquals("쇼핑", merged[2].name)
    }

    @Test
    fun `분류 목록은 JSON 왕복에 그대로 남는다`() {
        val list = Categories.defaults() +
            TodoCategory("cat_a", "가족", "👨‍👩‍👧", CategoryColor.AMBER, now)
        val encoded = Json.encode(Categories.toJson(list))
        val decoded = Categories.fromDocument(Json.parseObjectOrNull("""{"todoCategories":$encoded}"""))
        assertEquals(list.map { it.id }, decoded.map { it.id })
        assertEquals(list.map { it.name }, decoded.map { it.name })
        assertEquals(list.map { it.emoji }, decoded.map { it.emoji })
        assertEquals(list.map { it.color }, decoded.map { it.color })
    }

    @Test
    fun `색은 라이트와 다크에서 다르고 모르는 이름은 팔레트를 돈다`() {
        assertTrue(CategoryColor.GREEN.argb(true) != CategoryColor.GREEN.argb(false))
        assertEquals(CategoryColor.ROSE, CategoryColor.of("ROSE"))
        assertEquals(CategoryColor.of("  Mint "), CategoryColor.MINT)
        // 모르는 이름·빈 값이면 그 자리 순서의 팔레트 색.
        assertEquals(CategoryColor.PALETTE[0], CategoryColor.of("없는색", 0))
        assertEquals(CategoryColor.PALETTE[1], CategoryColor.of(null, 1))
        assertEquals(CategoryColor.PALETTE[2], CategoryColor.of("", 2))
    }

    @Test
    fun `분류 색은 스물네 가지이고 이름과 값이 모두 다르다`() {
        val palette = CategoryColor.PALETTE
        assertEquals(24, palette.size)
        assertEquals(24, palette.map { it.wire }.toSet().size)
        assertEquals(24, palette.map { it.label }.toSet().size)
        assertEquals(24, palette.map { it.argb(false) }.toSet().size)
        assertEquals(24, palette.map { it.argb(true) }.toSet().size)
        // 체크 표시 색은 칩 위에서 읽히는 쪽(흑/백)으로만 고른다.
        palette.forEach { c ->
            assertTrue(c.onColorArgb(false) == 0xFFFFFFFF.toInt() || c.onColorArgb(false) == 0xFF1B1B1F.toInt())
        }
    }

    @Test
    fun `색 id 는 일정수첩 일정관리 DesktopCalendar 와 같은 순서 그대로다`() {
        assertEquals(
            listOf(
                "blue", "green", "rose", "violet", "amber", "teal",
                "red", "coral", "orange", "yellow", "lime", "mint",
                "forest", "aqua", "sky", "indigo", "navy", "purple",
                "plum", "magenta", "pink", "brown", "slate", "gray",
            ),
            CategoryColor.PALETTE.map { it.wire },
        )
    }

    @Test
    fun `대표색과 다크 톤은 네 앱이 함께 쓰는 값 그대로다`() {
        // id → 라이트(대표색) / 다크 톤. 다른 앱 값이 하나라도 달라지면 이 표에서 걸린다.
        val table = mapOf(
            "blue" to (0xFF5A689A to 0xFFB5BDD9),
            "green" to (0xFF487A68 to 0xFFB5D9CC),
            "rose" to (0xFF9A4A60 to 0xFFDEAFBC),
            "violet" to (0xFF6C5A98 to 0xFFBFB5D9),
            "amber" to (0xFF966E2E to 0xFFDECCAF),
            "teal" to (0xFF2C6C78 to 0xFFAFD7DE),
            "red" to (0xFFC0392B to 0xFFDEB4AF),
            "coral" to (0xFFBC563A to 0xFFDEB9AF),
            "orange" to (0xFFAC6019 to 0xFFDEC6AF),
            "yellow" to (0xFF8D7017 to 0xFFD8C897),
            "lime" to (0xFF637C1F to 0xFFC6D897),
            "mint" to (0xFF2C8267 to 0xFFAFDED0),
            "forest" to (0xFF2E7A4E to 0xFFAFDEC3),
            "aqua" to (0xFF237E84 to 0xFFAFDCDE),
            "sky" to (0xFF3976BE to 0xFFAFC5DE),
            "indigo" to (0xFF4A4EA8 to 0xFFAFB1DE),
            "navy" to (0xFF2B3A6B to 0xFFAFBADE),
            "purple" to (0xFF7A4AA8 to 0xFFC7AFDE),
            "plum" to (0xFF8E3F86 to 0xFFDEAFDA),
            "magenta" to (0xFFA83A99 to 0xFFDEAFD8),
            "pink" to (0xFFB8437E to 0xFFDEAFC7),
            "brown" to (0xFF8A5A34 to 0xFFDEC4AF),
            "slate" to (0xFF5A667A to 0xFFBCC4D1),
            "gray" to (0xFF70747B to 0xFFC4C6CA),
        )
        assertEquals(table.keys.toList(), CategoryColor.PALETTE.map { it.wire })
        for (color in CategoryColor.PALETTE) {
            val expected = table.getValue(color.wire)
            assertEquals(color.wire, expected.first.toInt(), color.argb(dark = false))
            assertEquals(color.wire, expected.second.toInt(), color.argb(dark = true))
        }
    }

    @Test
    fun `모든 색은 밝은 배경과 어두운 배경 위에서 모두 읽힌다`() {
        val lightBg = 0xFFFCFCFD.toInt()
        val darkBg = 0xFF1C1C21.toInt()
        for (color in CategoryColor.PALETTE) {
            val onLight = TodoCategoryColors.contrast(color.argb(false), lightBg)
            val onDark = TodoCategoryColors.contrast(color.argb(true), darkBg)
            assertTrue("${color.wire} 라이트 대비 ${onLight}", onLight >= 4.0)
            assertTrue("${color.wire} 다크 대비 ${onDark}", onDark >= 5.0)
        }
    }

    @Test
    fun `색 고르기 그리드는 8 6 4 칸 모두 스물네 색을 빠짐없이 나눈다`() {
        for (columns in listOf(8, 6, 4)) {
            val rows = CategoryColor.rows(columns)
            assertEquals(24 / columns, rows.size)
            assertTrue(rows.all { it.size == columns })
            assertEquals(CategoryColor.PALETTE, rows.flatten())
        }
    }

    @Test
    fun `예전 여섯 색 이름은 그대로 읽히고 새 색도 저장 왕복한다`() {
        val legacy = docWith(
            """[
              {"id":"work","name":"업무","emoji":"💼","color":"teal"},
              {"id":"personal","name":"개인","emoji":"🏠","color":"violet"},
              {"id":"cat_a","name":"산책","emoji":"","color":"mint"}
            ]""",
        )
        val list = Categories.fromDocument(legacy)
        assertEquals(CategoryColor.TEAL, list[0].color)
        assertEquals(CategoryColor.VIOLET, list[1].color)
        assertEquals(CategoryColor.MINT, list[2].color)
        val encoded = Json.encode(Categories.toJson(list))
        val decoded = Categories.fromDocument(Json.parseObjectOrNull("""{"todoCategories":$encoded}"""))
        assertEquals(list.map { it.color }, decoded.map { it.color })
    }

    @Test
    fun `탭 이름은 이모지가 있으면 함께 보여 준다`() {
        assertEquals("💼 업무", Categories.defaults()[0].label())
        assertEquals("쇼핑", TodoCategory("cat_a", "쇼핑").label())
        assertEquals("전체", Categories.labelFor(Categories.defaults(), TodoFilter.All))
        assertEquals(
            "🏠 개인",
            Categories.labelFor(Categories.defaults(), TodoFilter.Category(Categories.PERSONAL)),
        )
    }

    @Test
    fun `분류 id 는 cat_ 으로 시작하고 겹치지 않는다`() {
        val ids = HashSet<String>()
        repeat(200) {
            val id = Categories.newId()
            assertTrue(id.startsWith("cat_"))
            ids.add(id)
        }
        assertEquals(200, ids.size)
        assertNotNull(Categories.create("새 분류"))
    }
}
