package com.memomanager.memo.core

import com.memomanager.memo.core.json.Json
import com.memomanager.memo.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class MemoTest {

    // ------------------------------ 본문 정리 ------------------------------

    @Test
    fun `본문은 CRLF 와 줄 끝 공백을 정리한다`() {
        val raw = "  첫 줄  \r\n둘째\t \n셋째  "
        assertEquals("첫 줄\n둘째\n셋째", Memos.cleanText(raw))
    }

    @Test
    fun `제어 문자는 버린다`() {
        assertEquals("ab", Memos.cleanText("a\u0000b\u0007"))
    }

    @Test
    fun `본문은 300자까지만 남긴다`() {
        val long = "가".repeat(400)
        assertEquals(300, Memos.cleanText(long).length)
    }

    @Test
    fun `빈 본문은 빈 문자열`() {
        assertEquals("", Memos.cleanText(null))
        assertEquals("", Memos.cleanText("   \n  "))
    }

    @Test
    fun `제목은 한 줄로 눌러 쓰고 60자까지`() {
        assertEquals("회의 준비", Memos.cleanTitle("  회의\n\n준비  "))
        assertEquals(60, Memos.cleanTitle("가".repeat(80)).length)
        assertEquals("", Memos.cleanTitle(null))
    }

    // ------------------------------ 제목 · 본문 ------------------------------

    @Test
    fun `제목과 본문을 나눠 갖고 text 로 합친다`() {
        val memo = Memo(
            id = "mm_1",
            title = "장보기",
            body = "우유\n계란",
            createdAt = "2026-12-02T00:00:00.000Z",
            updatedAt = "2026-12-02T00:00:00.000Z",
        )
        assertEquals("장보기\n우유\n계란", memo.text)
        assertEquals("장보기", memo.displayTitle)
        assertEquals("우유\n계란", memo.summary)
    }

    @Test
    fun `제목이 없으면 본문 첫 줄이 제목이 된다`() {
        val memo = Memo.ofText(
            id = "mm_1",
            text = "회의 준비\n자료 3부 챙기기",
            createdAt = "2026-12-02T00:00:00.000Z",
            updatedAt = "2026-12-02T00:00:00.000Z",
        )
        assertEquals("회의 준비", memo.displayTitle)
        assertEquals("자료 3부 챙기기", memo.summary)
        assertEquals("", Memo.ofText("mm_2", "한 줄만", createdAt = "x", updatedAt = "x").summary)
    }

    @Test
    fun `본문이 없으면 제목만 남는다`() {
        val memo = Memo(
            id = "mm_1",
            title = "아이디어",
            body = "",
            createdAt = "2026-12-02T00:00:00.000Z",
            updatedAt = "2026-12-02T00:00:00.000Z",
        )
        assertEquals("아이디어", memo.text)
        assertEquals("아이디어", memo.displayTitle)
        assertEquals("", memo.summary)
    }

    @Test
    fun `제목이 길면 본문이 300자 안에 들어가게 줄어든다`() {
        val title = "가".repeat(60)
        val combined = Memos.normalize(title, "나".repeat(400))!!
        assertEquals(60, combined.title.length)
        assertEquals(239, combined.body.length)
        assertEquals(300, combined.text.length)
        assertTrue(Memos.bodyLimit(title) == 239)
        assertEquals(Memos.MAX_TEXT, Memos.bodyLimit(""))
    }

    @Test
    fun `제목도 본문도 비면 메모로 만들지 않는다`() {
        assertNull(Memos.normalize("", ""))
        assertNull(Memos.normalize("   ", "\n"))
        assertEquals(Memos.TitleBody("제목", ""), Memos.normalize("제목", ""))
    }

    @Test
    fun `색을 넘기면 고친 메모의 색이 바뀌고 넘기지 않으면 그대로다`() {
        val memo = Memo.ofText(
            id = "mm_1",
            text = "내용",
            color = MemoColor.SKY,
            createdAt = "2026-12-02T00:00:00.000Z",
            updatedAt = "2026-12-02T00:00:00.000Z",
        )
        val recolored = memo.edited(
            title = "제목",
            body = "내용",
            color = MemoColor.ROSE,
            updatedAt = "2026-12-03T00:00:00.000Z",
        )
        assertEquals(MemoColor.ROSE, recolored.color)
        assertEquals("\"rose\"", Json.encode(recolored.toJson().get("color")!!))
        val kept = memo.edited(title = "제목", body = "내용", updatedAt = "2026-12-03T00:00:00.000Z")
        assertEquals(MemoColor.SKY, kept.color)
    }

    // ------------------------------ 변환 ------------------------------

    @Test
    fun `메모 JSON 은 웹과 같은 키 순서로 만든다`() {
        val memo = Memo.ofText(
            id = "mm_1",
            text = "내용",
            color = MemoColor.SKY,
            kind = MemoKinds.PERSONAL,
            pinned = true,
            createdAt = "2026-12-02T00:00:00.000Z",
            updatedAt = "2026-12-02T00:00:00.000Z",
        )
        assertEquals(
            """{"id":"mm_1","text":"내용","color":"sky","kind":"personal","pinned":true,""" +
                """"createdAt":"2026-12-02T00:00:00.000Z","updatedAt":"2026-12-02T00:00:00.000Z"}""",
            Json.encode(memo.toJson()),
        )
    }

    @Test
    fun `제목이 있으면 text 뒤에 title 과 body 가 붙는다`() {
        val memo = Memo(
            id = "mm_1",
            title = "장보기",
            body = "우유",
            kind = MemoKinds.WORK,
            createdAt = "2026-12-02T00:00:00.000Z",
            updatedAt = "2026-12-02T00:00:00.000Z",
        )
        assertEquals(
            """{"id":"mm_1","text":"장보기\n우유","title":"장보기","body":"우유",""" +
                """"color":"yellow","kind":"work","pinned":false,""" +
                """"createdAt":"2026-12-02T00:00:00.000Z","updatedAt":"2026-12-02T00:00:00.000Z"}""",
            Json.encode(memo.toJson()),
        )
    }

    @Test
    fun `맞춤 분류 메모는 kindName 을 함께 남긴다`() {
        val memo = Memo(
            id = "mm_1",
            title = "",
            body = "우유 사기",
            kind = "k_shop",
            kindName = "쇼핑",
            createdAt = "2026-12-02T00:00:00.000Z",
            updatedAt = "2026-12-02T00:00:00.000Z",
        )
        assertEquals("k_shop", memo.toJson().string("kind"))
        assertEquals("쇼핑", memo.toJson().string("kindName"))
        // 기본 분류에는 이름 사본을 쓰지 않는다(웹과 같은 모양 유지).
        assertEquals(null, Memo.ofText("mm_2", "x", createdAt = "a", updatedAt = "a").toJson().string("kindName"))
    }

    @Test
    fun `제목·본문이 든 메모를 다시 읽으면 그대로 돌아온다`() {
        val memo = Memo(
            id = "mm_1",
            title = "회의 준비",
            body = "자료 3부\n회의실 예약",
            kind = "k_work2",
            kindName = "회사",
            createdAt = "2026-12-02T00:00:00.000Z",
            updatedAt = "2026-12-02T00:00:00.000Z",
        )
        val back = Memos.fromJson(memo.toJson())!!
        assertEquals("회의 준비", back.title)
        assertEquals("자료 3부\n회의실 예약", back.body)
        assertEquals("k_work2", back.kind)
        assertEquals("회사", back.kindName)
        assertEquals(memo.text, back.text)
    }

    @Test
    fun `구버전 text 만 있는 메모도 제목·본문으로 읽는다`() {
        val legacy = Memos.fromJson(
            Json.parseObjectOrNull("""{"id":"mm_1","text":"지붕 자재 발주 확인\n오후 3시까지" }""")!!,
        )!!
        assertEquals("", legacy.title)
        assertEquals("지붕 자재 발주 확인\n오후 3시까지", legacy.body)
        assertEquals("지붕 자재 발주 확인", legacy.displayTitle)
        assertEquals("오후 3시까지", legacy.summary)
    }

    @Test
    fun `웹이 text 를 고치면 text 를 기준으로 되살린다`() {
        // title·body 는 남아 있지만 text 가 웹에서 바뀐 경우 — 내용이 사라지지 않아야 한다.
        val changed = Memos.fromJson(
            Json.parseObjectOrNull(
                """{"id":"mm_1","text":"회의 준비\n자료 5부로 늘리기","title":"회의 준비","body":"자료 3부"}""",
            )!!,
        )!!
        assertEquals("회의 준비", changed.title)
        assertEquals("자료 5부로 늘리기", changed.body)

        val replaced = Memos.fromJson(
            Json.parseObjectOrNull(
                """{"id":"mm_2","text":"웹에서 새로 쓴 메모","title":"옛 제목","body":"옛 본문"}""",
            )!!,
        )!!
        assertEquals("", replaced.title)
        assertEquals("웹에서 새로 쓴 메모", replaced.body)
    }

    @Test
    fun `없는 필드는 기본값으로 채운다`() {
        val memo = Memos.fromJson(Json.parseObjectOrNull("""{"text":"한 줄"}""")!!)!!
        assertEquals(MemoKinds.WORK, memo.kind)
        assertEquals("", memo.kindName)
        assertEquals(MemoColor.YELLOW, memo.color)
        assertEquals(false, memo.pinned)
        assertTrue(memo.id.startsWith("mm_"))
        assertEquals(memo.createdAt, memo.updatedAt)
    }

    @Test
    fun `본문이 빈 메모는 읽지 않는다`() {
        assertNull(Memos.fromJson(Json.parseObjectOrNull("""{"id":"mm_1","text":"   "}""")!!))
    }

    @Test
    fun `색은 정해진 값만 받고 모르는 분류 id 는 살려 둔다`() {
        val memo = Memos.fromJson(
            Json.parseObjectOrNull("""{"text":"x","kind":"k_shop","color":"neon"}""")!!,
        )!!
        assertEquals("k_shop", memo.kind)
        assertEquals(MemoColor.YELLOW, memo.color)
        assertEquals(MemoKinds.PERSONAL, Memos.cleanKindId("personal"))
        assertEquals(MemoColor.LAVENDER, MemoColor.of("lavender"))
    }

    @Test
    fun `문서에서 메모 목록을 읽고 300개까지만 받는다`() {
        val arr = JsonValue.Arr()
        for (i in 0 until 305) {
            arr.add(
                JsonValue.Obj.of(
                    "id" to JsonValue.Str("mm_$i"),
                    "text" to JsonValue.Str("메모 $i"),
                    "createdAt" to JsonValue.Str("2026-12-02T00:00:00.000Z"),
                ),
            )
        }
        val doc = JsonValue.Obj.of("memos" to arr)
        assertEquals(300, Memos.fromDocument(doc).size)
    }

    // ------------------------------ 정렬·필터 ------------------------------

    private fun memo(
        id: String,
        at: String,
        kind: String = MemoKinds.WORK,
        pinned: Boolean = false,
    ) = Memo.ofText(id = id, text = id, kind = kind, pinned = pinned, createdAt = at, updatedAt = at)

    @Test
    fun `고정 메모가 먼저, 그 안에서는 최근 것이 위`() {
        val list = listOf(
            memo("a", "2026-12-01T00:00:00.000Z"),
            memo("b", "2026-12-03T00:00:00.000Z"),
            memo("c", "2026-11-01T00:00:00.000Z", pinned = true),
            memo("d", "2026-12-02T00:00:00.000Z", pinned = true),
        )
        assertEquals(listOf("d", "c", "b", "a"), Memos.sort(list).map { it.id })
    }

    @Test
    fun `같은 시각이면 id 가 큰 쪽이 위`() {
        val at = "2026-12-02T00:00:00.000Z"
        assertEquals(listOf("mm_b", "mm_a"), Memos.sort(listOf(memo("mm_a", at), memo("mm_b", at))).map { it.id })
    }

    @Test
    fun `필터는 전체와 분류별로 나눈다`() {
        val list = listOf(
            memo("w1", "2026-12-01T00:00:00.000Z", MemoKinds.WORK),
            memo("p1", "2026-12-02T00:00:00.000Z", MemoKinds.PERSONAL),
            memo("p2", "2026-12-03T00:00:00.000Z", MemoKinds.PERSONAL, pinned = true),
            memo("s1", "2026-12-04T00:00:00.000Z", "k_shop"),
        )
        assertEquals(4, Memos.filter(list, MemoFilter.ALL).size)
        assertEquals(listOf("w1"), Memos.filter(list, MemoFilter.kind(MemoKinds.WORK)).map { it.id })
        assertEquals(listOf("p2", "p1"), Memos.filter(list, MemoFilter.kind(MemoKinds.PERSONAL)).map { it.id })
        // 사용자가 만든 분류도 같은 방식으로 걸러진다.
        assertEquals(listOf("s1"), Memos.filter(list, MemoFilter.kind("k_shop")).map { it.id })
        assertEquals(MemoFilter.ALL, MemoFilter.of(""))
        assertEquals(MemoFilter.kind(MemoKinds.WORK), MemoFilter.of("WORK"))
        assertEquals(MemoFilter.kind("k_shop"), MemoFilter.of("k_shop"))
    }

    @Test
    fun `개수는 전체·분류별·고정을 센다`() {
        val list = listOf(
            memo("w1", "2026-12-01T00:00:00.000Z"),
            memo("p1", "2026-12-02T00:00:00.000Z", MemoKinds.PERSONAL),
            memo("p2", "2026-12-03T00:00:00.000Z", MemoKinds.PERSONAL, pinned = true),
            memo("s1", "2026-12-04T00:00:00.000Z", "k_shop"),
        )
        val counts = Memos.counts(list)
        assertEquals(4, counts.all)
        assertEquals(1, counts.pinned)
        assertEquals(1, counts.ofKind(MemoKinds.WORK))
        assertEquals(2, counts.ofKind(MemoKinds.PERSONAL))
        assertEquals(1, counts.ofKind("k_shop"))
        assertEquals(0, counts.ofKind("k_none"))
        assertEquals(4, counts.of(MemoFilter.ALL))
        assertEquals(2, counts.of(MemoFilter.kind(MemoKinds.PERSONAL)))
    }

    // ------------------------------ 시각 ------------------------------

    @Test
    fun `시각은 웹과 같은 ISO 모양으로 쓴다`() {
        assertEquals("1970-01-01T00:00:00.000Z", Memos.toIso(0))
        val iso = "2026-12-02T08:00:00.500Z"
        assertEquals(iso, Memos.toIso(Memos.parseMillis(iso)!!))
    }

    @Test
    fun `다른 표기의 시각도 읽는다`() {
        val utc = Memos.parseMillis("2026-12-02T00:00:00.000Z")
        val seoul = Memos.parseMillis("2026-12-02T09:00:00+09:00")
        assertEquals(utc, seoul)
        assertEquals("2026-12-02T00:00:00.000Z", Memos.isoOr("2026-12-02T09:00:00+09:00", "x"))
        assertEquals("x", Memos.isoOr("읽을 수 없음", "x"))
        assertNull(Memos.parseMillis(null))
    }

    @Test
    fun `날짜 표시는 월-일과 연-월-일 두 가지`() {
        val iso = "2026-12-02T15:30:00.000Z"
        assertEquals("12.03", Memos.shortStamp(iso, ZoneOffset.ofHours(9)))
        assertEquals("2026.12.03", Memos.fullStamp(iso, ZoneOffset.ofHours(9)))
        assertEquals("", Memos.shortStamp(""))
    }

    @Test
    fun `새 메모 id 는 겹치지 않고 앞자리가 같다`() {
        val ids = (0 until 50).map { Memos.newId() }.toSet()
        assertEquals(50, ids.size)
        assertTrue(ids.all { it.startsWith("mm_") })
        assertNotEquals(Memos.newId(), Memos.newId())
    }
}
