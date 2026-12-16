package com.memomanager.memo.core

import com.memomanager.memo.core.json.Json
import com.memomanager.memo.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.7 사용자 맞춤 분류 — 추가·이름 변경·삭제, 동적 필터, 저장·병합 규칙.
 *
 * 기본 분류 `업무`/`개인` 은 웹과 같은 `work`/`personal` 키를 유지하고 문서에 쓰지 않는다.
 * 사용자가 만든 분류만 `memoKinds` 에 저장되며, 삭제는 tombstone(`deleted`)으로 남겨
 * 다른 기기와 동기화할 때 되살아나지 않게 한다.
 */
class MemoKindsTest {

    private val now = "2026-12-03T09:00:00.000Z"

    private fun memo(id: String, kind: String, at: String = "2026-12-02T00:00:00.000Z") =
        Memo.ofText(id = id, text = "메모 $id", kind = kind, createdAt = at, updatedAt = at)

    private fun stored(vararg defs: MemoKindDef): List<MemoKindDef> = defs.toList()

    private fun def(id: String, name: String, at: String = "2026-12-03T08:00:00.000Z", deleted: Boolean = false) =
        MemoKindDef(
            id = id,
            name = name,
            color = MemoColor.PINK,
            emoji = "🛒",
            createdAt = at,
            updatedAt = at,
            deleted = deleted,
        )

    // ------------------------------ 기본값 ------------------------------

    @Test
    fun `기본 분류는 업무와 개인 두 가지`() {
        assertEquals(2, MemoKinds.defaults.size)
        assertEquals(listOf("work", "personal"), MemoKinds.defaults.map { it.id })
        assertEquals(listOf("업무", "개인"), MemoKinds.defaults.map { it.name })
        assertTrue(MemoKinds.isBuiltIn("work"))
        assertTrue(MemoKinds.isBuiltIn("personal"))
        assertFalse(MemoKinds.isBuiltIn("k_shop"))
    }

    @Test
    fun `화면에는 기본 두 분류가 먼저, 맞춤 분류가 뒤에 온다`() {
        val visible = MemoKinds.visible(stored(def("k_shop", "쇼핑"), def("k_fam", "가족")))
        assertEquals(listOf("work", "personal", "k_shop", "k_fam"), visible.map { it.id })
    }

    @Test
    fun `삭제 표시된 분류는 화면에 보이지 않는다`() {
        val visible = MemoKinds.visible(stored(def("k_shop", "쇼핑"), def("k_old", "옛날", deleted = true)))
        assertEquals(listOf("work", "personal", "k_shop"), visible.map { it.id })
    }

    @Test
    fun `목록에 없는 분류를 쓰는 메모도 이름을 살려 보여 준다`() {
        val memo = Memo.ofText("mm_1", "우유 사기", kind = "k_shop", kindName = "쇼핑", createdAt = "a", updatedAt = "a")
        val visible = MemoKinds.visible(emptyList(), listOf(memo))
        assertEquals("쇼핑", MemoKinds.labelOf("k_shop", visible))
    }

    @Test
    fun `이름이 비면 기타로 보여 준다`() {
        val memo = Memo.ofText("mm_1", "x", kind = "k_unknown", createdAt = "a", updatedAt = "a")
        val visible = MemoKinds.visible(emptyList(), listOf(memo))
        assertEquals("기타", MemoKinds.labelOf("k_unknown", visible))
        assertEquals("업무", MemoKinds.labelOf("work", visible))
    }

    // ------------------------------ 추가 ------------------------------

    @Test
    fun `분류를 추가하면 이름·색·이모지가 저장된다`() {
        val next = MemoKinds.add(emptyList(), "  쇼핑 ", "🛒", MemoColor.PINK, now)!!
        val added = next.last()
        assertEquals("쇼핑", added.name)
        assertEquals(MemoColor.PINK, added.color)
        assertEquals("🛒", added.emoji)
        assertEquals(now, added.createdAt)
        assertEquals(now, added.updatedAt)
        assertTrue(added.id.startsWith("k_"))
        assertFalse(added.builtIn)
        assertEquals("🛒 쇼핑", added.label)
    }

    @Test
    fun `빈 이름이나 같은 이름은 추가하지 않는다`() {
        val first = MemoKinds.add(emptyList(), "쇼핑", "", MemoColor.SKY, now)!!
        assertNull(MemoKinds.add(first, "   ", "", MemoColor.SKY, now))
        assertNull(MemoKinds.add(first, "쇼핑", "", MemoColor.SKY, now))
        assertNull(MemoKinds.add(first, "  쇼핑  ", "", MemoColor.SKY, now))
        // 기본 분류 이름과 겹쳐도 안 된다.
        assertNull(MemoKinds.add(first, "업무", "", MemoColor.SKY, now))
        // 대소문자만 다른 이름도 같은 이름으로 본다.
        val english = MemoKinds.add(first, "Shopping", "", MemoColor.SKY, now)!!
        assertNull(MemoKinds.add(english, "shopping", "", MemoColor.SKY, now))
    }

    @Test
    fun `이름은 12자까지`() {
        val next = MemoKinds.add(emptyList(), "가".repeat(20), "", MemoColor.SKY, now)!!
        assertEquals(12, next.last().name.length)
    }

    @Test
    fun `분류는 20개까지 만들 수 있다`() {
        var list = emptyList<MemoKindDef>()
        for (i in 1..MemoKinds.MAX_KINDS) {
            list = MemoKinds.add(list, "분류$i", "", MemoColor.SKY, now)!!
        }
        assertEquals(MemoKinds.MAX_KINDS, MemoKinds.customCount(list))
        assertNull(MemoKinds.add(list, "하나더", "", MemoColor.SKY, now))
    }

    @Test
    fun `이모지는 8자까지만 남긴다`() {
        assertEquals("🛒", MemoKinds.cleanEmoji("  🛒 \n"))
        assertEquals(MemoKinds.MAX_EMOJI, MemoKinds.cleanEmoji("👨\u200D👩\u200D👧\u200D👦👨\u200D👩\u200D👧\u200D👦").length)
    }

    // ------------------------------ 이름·색 바꾸기 ------------------------------

    @Test
    fun `분류 이름을 바꾸면 메모의 이름 사본도 함께 바뀐다`() {
        val kinds = stored(def("k_shop", "쇼핑"))
        val memos = listOf(memo("mm_1", "k_shop"), memo("mm_2", MemoKinds.WORK))
        val change = MemoKinds.rename(kinds, memos, "k_shop", "장보기", "🛍", MemoColor.SKY, now)!!
        assertEquals("장보기", change.kinds.first { it.id == "k_shop" }.name)
        assertEquals("장보기", change.memos.first { it.id == "mm_1" }.kindName)
        assertEquals("", change.memos.first { it.id == "mm_2" }.kindName)
        // 메모 분류 id 는 그대로라 필터·개수가 흔들리지 않는다.
        assertEquals("k_shop", change.memos.first { it.id == "mm_1" }.kind)
        assertEquals(2, change.memos.size)
    }

    @Test
    fun `기본 분류는 이름을 바꿀 수 없다`() {
        assertNull(MemoKinds.rename(emptyList(), emptyList(), MemoKinds.WORK, "회사", "", MemoColor.SKY, now))
    }

    @Test
    fun `빈 이름이나 겹치는 이름으로는 바꿀 수 없다`() {
        val kinds = stored(def("k_shop", "쇼핑"), def("k_fam", "가족"))
        assertNull(MemoKinds.rename(kinds, emptyList(), "k_shop", "  ", "", MemoColor.SKY, now))
        assertNull(MemoKinds.rename(kinds, emptyList(), "k_shop", "가족", "", MemoColor.SKY, now))
        assertNull(MemoKinds.rename(kinds, emptyList(), "k_none", "새 이름", "", MemoColor.SKY, now))
    }

    // ------------------------------ 삭제 ------------------------------

    @Test
    fun `분류를 지워도 그 분류의 메모는 개인으로 옮겨져 남는다`() {
        val kinds = stored(def("k_shop", "쇼핑"), def("k_fam", "가족"))
        val memos = listOf(
            memo("mm_1", "k_shop"),
            memo("mm_2", "k_shop"),
            memo("mm_3", "k_fam"),
            memo("mm_4", MemoKinds.WORK),
        )
        val change = MemoKinds.remove(kinds, memos, "k_shop", now)!!
        // 메모는 하나도 사라지지 않는다.
        assertEquals(4, change.memos.size)
        assertEquals(2, change.memos.count { it.kind == MemoKinds.FALLBACK })
        assertEquals("", change.memos.first { it.id == "mm_1" }.kindName)
        // 삭제는 표시로 남겨 다른 기기에서 되살아나지 않게 한다.
        val tomb = change.kinds.first { it.id == "k_shop" }
        assertTrue(tomb.deleted)
        assertEquals(now, tomb.updatedAt)
        // 화면 목록에서는 빠진다.
        assertEquals(listOf("work", "personal", "k_fam"), MemoKinds.visible(change.kinds).map { it.id })
        // 남은 분류의 메모는 그대로다.
        assertEquals("k_fam", change.memos.first { it.id == "mm_3" }.kind)
    }

    @Test
    fun `기본 분류는 지울 수 없다`() {
        assertNull(MemoKinds.remove(emptyList(), emptyList(), MemoKinds.PERSONAL, now))
        assertNull(MemoKinds.remove(emptyList(), emptyList(), MemoKinds.WORK, now))
    }

    @Test
    fun `이미 지운 분류는 다시 지우지 않는다`() {
        val kinds = stored(def("k_shop", "쇼핑", deleted = true))
        assertNull(MemoKinds.remove(kinds, emptyList(), "k_shop", now))
    }

    // ------------------------------ 저장 · 읽기 ------------------------------

    @Test
    fun `분류 JSON 은 id·name·color·emoji·시각 순서로 쓴다`() {
        val def = MemoKindDef(
            id = "k_shop",
            name = "쇼핑",
            color = MemoColor.PINK,
            emoji = "🛒",
            createdAt = "2026-12-03T00:00:00.000Z",
            updatedAt = "2026-12-03T01:00:00.000Z",
        )
        assertEquals(
            """{"id":"k_shop","name":"쇼핑","color":"pink","emoji":"🛒",""" +
                """"createdAt":"2026-12-03T00:00:00.000Z","updatedAt":"2026-12-03T01:00:00.000Z"}""",
            Json.encode(def.toJson()),
        )
        val tomb = def.copy(deleted = true)
        assertTrue(Json.encode(tomb.toJson()).endsWith(""","deleted":true}"""))
    }

    @Test
    fun `문서에 쓴 분류 목록을 그대로 읽는다`() {
        val doc = JsonValue.Obj.of(
            MemoKinds.KEY to MemoKinds.toArray(
                listOf(def("k_shop", "쇼핑"), def("k_old", "옛날", deleted = true)),
            ),
        )
        val parsed = MemoKinds.parse(doc)
        assertEquals(listOf("k_shop", "k_old"), parsed.map { it.id })
        assertEquals("쇼핑", parsed.first().name)
        assertEquals(MemoColor.PINK, parsed.first().color)
        assertEquals("🛒", parsed.first().emoji)
        assertTrue(parsed.last().deleted)
    }

    @Test
    fun `기본 분류는 문서에 쓰지 않고 코드의 이름을 쓴다`() {
        val arr = MemoKinds.toArray(MemoKinds.defaults)
        assertEquals(0, arr.size)
        // 문서에 누가 기본 분류를 적어 두어도 코드가 기준이다.
        val doc = JsonValue.Obj.of(
            MemoKinds.KEY to JsonValue.Arr().add(
                JsonValue.Obj.of("id" to JsonValue.Str("work"), "name" to JsonValue.Str("회사")),
            ),
        )
        assertEquals(0, MemoKinds.parse(doc).size)
        assertEquals("업무", MemoKinds.visible(MemoKinds.parse(doc)).first().name)
    }

    @Test
    fun `이름이 빈 분류 항목은 읽지 않는다`() {
        val doc = JsonValue.Obj.of(
            MemoKinds.KEY to JsonValue.Arr().add(
                JsonValue.Obj.of("id" to JsonValue.Str("k_x"), "name" to JsonValue.Str("   ")),
            ),
        )
        assertEquals(0, MemoKinds.parse(doc).size)
    }

    // ------------------------------ 동기화 병합 ------------------------------

    @Test
    fun `두 기기의 분류 목록을 id 로 합친다`() {
        val local = listOf(def("k_shop", "쇼핑"), def("k_idea", "아이디어"))
        val remote = listOf(def("k_fam", "가족"), def("k_shop", "장보기"))
        val merged = MemoKinds.merge(local, remote)
        // 원격 순서를 먼저 두고 이 기기에만 있는 분류를 뒤에 붙인다.
        assertEquals(listOf("k_fam", "k_shop", "k_idea"), merged.map { it.id })
        // 같은 시각이면 원격을 남긴다(이미 다른 기기에 올라간 이름).
        assertEquals("장보기", merged.first { it.id == "k_shop" }.name)
    }

    @Test
    fun `더 새로운 이름이 이긴다`() {
        val local = listOf(def("k_shop", "장보기", at = "2026-12-03T10:00:00.000Z"))
        val remote = listOf(def("k_shop", "쇼핑", at = "2026-12-03T09:00:00.000Z"))
        assertEquals("장보기", MemoKinds.merge(local, remote).first().name)
        val older = listOf(def("k_shop", "쇼핑", at = "2026-12-03T08:00:00.000Z"))
        assertEquals("쇼핑", MemoKinds.merge(older, remote).first().name)
    }

    @Test
    fun `삭제 표시가 더 새로우면 다른 기기에서도 지워진다`() {
        val local = listOf(def("k_shop", "쇼핑", deleted = true, at = "2026-12-03T11:00:00.000Z"))
        val remote = listOf(def("k_shop", "쇼핑", at = "2026-12-03T09:00:00.000Z"))
        val merged = MemoKinds.merge(local, remote)
        assertTrue(merged.first().deleted)
        assertEquals(listOf("work", "personal"), MemoKinds.visible(merged).map { it.id })
    }

    @Test
    fun `병합 결과도 20개를 넘지 않는다`() {
        val many = (1..30).map { def("k_$it", "분류$it") }
        assertEquals(MemoKinds.MAX_KINDS, MemoKinds.merge(many, many).size)
    }

    @Test
    fun `분류가 없던 문서와 합쳐도 이 기기 분류가 남는다`() {
        val local = listOf(def("k_shop", "쇼핑"))
        assertEquals(local.map { it.id }, MemoKinds.merge(local, emptyList()).map { it.id })
    }

    // ------------------------------ 문서 연결 ------------------------------

    @Test
    fun `문서의 분류와 메모를 함께 읽어 화면 목록을 만든다`() {
        val doc = MemoDocument.withMemos(
            TestDocs.empty(),
            listOf(memo("mm_1", "k_shop")),
            now,
            listOf(def("k_shop", "쇼핑")),
        )
        val kinds = MemoKinds.forDocument(doc)
        assertEquals(listOf("work", "personal", "k_shop"), kinds.map { it.id })
        assertNotNull(MemoKinds.defOf("k_shop", kinds))
    }
}
