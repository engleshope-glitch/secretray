package com.couplediary.ddaywidget.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 위젯이 읽는 자료(`couple_state`) 해석 — 웹앱 v1.1.2 의 실제 저장 모양을 그대로 넣어本다.
 * 깨진 값·모르는 키가 섞여도 위젯이 멈추지 않아야 한다.
 */
class WidgetSnapshotTest {

    private fun state(extra: String = ""): String = """
    {
      "version": 2,
      "meta": {"createdAt": "2026-11-01T00:00:00.000Z", "updatedAt": "2026-12-06T10:12:00.000Z"},
      "settings": {"hideDone": false},
      "cats": [
        {"key":"date","label":"데이트","emoji":"💑","color":"#f4a3b6"},
        {"key":"kids","label":"아이들","emoji":"👶","color":"#f3c877"},
        {"key":"trip","label":"여행","emoji":"✈️","color":"#8fd2bd"},
        {"key":"anniv","label":"기념일","emoji":"🎂","color":"#b9a5e8"},
        {"key":"etc","label":"기타","emoji":"📌","color":"#efad8f"},
        {"key":"study","label":"공부","emoji":"📚","color":"#9ec7f0"}
      ],
      "people": [{"key":"a","label":"진현"}],
      "hearts": {
        "2026-12-10": {"pink": 2, "red": 1, "updatedAt": "2026-12-06T09:00:00.000Z"},
        "2026-12-29": {"pink": 0, "red": 0, "updatedAt": "2026-12-06T09:00:00.000Z"},
        "2026-13-40": {"pink": 5, "red": 5},
        "2026-12-11": {"pink": 120, "red": -3}
      },
      "ddays": [
        {"id":"dd1","emoji":"✈️","label":"겨울 여행","date":"2026-12-29","mode":"until","repeat":"none","pinned":true},
        {"id":"dd2","emoji":"💗","label":"사귄 날","date":"2020-03-14","mode":"since","repeat":"yearly"}
      ],
      "events": [
        {"id":"e1","date":"2026-12-05","end":"","time":"19:30","title":"영상통화","cat":"date","who":"b","memo":"아이들 재운 뒤"},
        {"id":"e2","date":"2026-12-29","end":"2027-01-02","time":"","title":"겨울 여행","cat":"trip"},
        {"id":"e3","date":"2026-12-10","end":"2026-12-10","time":"","title":"같은 날 종료","cat":"etc"},
        {"id":"e4","date":"2026-12-11","end":"2026-12-09","time":"","title":"거꾸로 종료","cat":"etc"},
        {"id":"e5","date":"2026-12-31","end":"","time":"9:5","title":"잘못된 시간","cat":"없는분류"},
        {"id":"e6","date":"2026-12-31","end":"","time":"07:05","title":"","cat":"date"},
        {"id":"e1","date":"2026-12-12","end":"","time":"","title":"중복 id","cat":"date"},
        {"id":"e7","date":"2026-12-31","end":"","time":"07:05","title":"분류 없는 것","cat":"없는분류"}
      ],
      "todos": [], "wishes": [], "reviews": [], "notes": [], "photos": [],
      "tombstones": {}
      $extra
    }
    """.trimIndent()

    @Test
    fun `v1_1_2 저장본에서 일정_분류_Dday_하트를 읽는다`() {
        val snapshot = WidgetSnapshot.parse(state())
        assertNotNull(snapshot)
        val s = snapshot!!
        assertEquals("2026-12-06T10:12:00.000Z", s.updatedAt)
        assertEquals(6, s.cats.size)
        assertEquals("study", s.cats.last().key)
        // 중복 id(e1)는 한 번만, 제목 없는 일정은 버린다.
        assertEquals(listOf("e1", "e2", "e3", "e4", "e5", "e7"), s.events.map { it.id })
        // 분류가 없으면 기타로.
        assertEquals("etc", s.events.first { it.id == "e7" }.cat)
        // 종료일이 같거나 이르면 여러 날 일정이 아니다.
        assertFalse(s.events.first { it.id == "e3" }.isSpan)
        assertFalse(s.events.first { it.id == "e4" }.isSpan)
        assertTrue(s.events.first { it.id == "e2" }.isSpan)
        // 시간이 잘못되면 빈 값, 맞으면 HH:mm.
        assertEquals("", s.events.first { it.id == "e5" }.time)
        assertEquals("07:05", s.events.first { it.id == "e7" }.time)
        assertEquals(2, s.ddays.size)
        assertEquals("until", s.ddays[0].mode)
        assertEquals("yearly", s.ddays[1].repeat)
        // 📌 고정 — 위젯이 핀 우선으로 고르는 근거다.
        assertTrue(s.ddays[0].pinned)
        assertFalse(s.ddays[1].pinned)
    }

    @Test
    fun `하트는 날짜별로 0에서 99로 자르고 잘못된 날짜는 버린다`() {
        val s = WidgetSnapshot.parse(state())!!
        assertEquals(WidgetHeart(2, 1), s.hearts["2026-12-10"])
        // 0/0 은 표시할 것이 없어 저장하지 않는다.
        assertNull(s.hearts["2026-12-29"])
        assertNull(s.hearts["2026-13-40"])
        assertEquals(WidgetHeart(99, 0), s.hearts["2026-12-11"])
    }

    @Test
    fun `옛 이름 dayHearts 도 읽는다`() {
        val raw = """{"events":[],"dayHearts":{"2026-12-01":{"pink":3,"red":0}}}"""
        val s = WidgetSnapshot.parse(raw)!!
        assertEquals(WidgetHeart(3, 0), s.hearts["2026-12-01"])
    }

    @Test
    fun `저장본이 없거나 망가졌으면 null`() {
        assertNull(WidgetSnapshot.parse(null))
        assertNull(WidgetSnapshot.parse(""))
        assertNull(WidgetSnapshot.parse("이건 JSON 이 아니에요"))
        assertNull(WidgetSnapshot.parse("[1,2,3]"))
    }

    @Test
    fun `분류가 없으면 웹앱 기본 분류를 쓴다`() {
        val s = WidgetSnapshot.parse("""{"events":[],"cats":[]}""")!!
        assertEquals(listOf("date", "kids", "trip", "anniv", "etc"), s.cats.map { it.key })
        assertEquals("데이트", s.cats.first().label)
    }

    @Test
    fun `toJson 으로 다시 써도 같은 내용이다`() {
        val first = WidgetSnapshot.parse(state())!!
        val again = WidgetSnapshot.parse(first.toJson())!!
        assertEquals(first.cats, again.cats)
        assertEquals(first.events, again.events)
        assertEquals(first.ddays, again.ddays)
        assertEquals(first.hearts, again.hearts)
        assertEquals(first.updatedAt, again.updatedAt)
        // 사본은 필요한 것만 담아 작다(사진·메모 본문은 들어가지 않는다).
        assertFalse(first.toJson().contains("todos"))
        assertFalse(first.toJson().contains("photos"))
    }

    @Test
    fun `저장본이 비었는지 판단한다`() {
        assertTrue(WidgetSnapshot.parse("""{"events":[],"ddays":[],"hearts":{}}""")!!.isEmpty)
        assertFalse(WidgetSnapshot.parse(state())!!.isEmpty)
    }

    @Test
    fun `이상한 분류 색은 기본 장미색으로`() {
        val s = WidgetSnapshot.parse(
            """{"events":[],"cats":[{"key":"x","label":"X","emoji":"","color":"무지개"}]}""",
        )!!
        assertEquals("#f4a3b6", s.cats.first().color)
    }

    @Test
    fun `24색 ID 분류 색은 그대로 사본에 담는다`() {
        // v1.1.10 — 웹앱 v1.1.7 은 `rose` 같은 ID 를 저장한다.
        // 예전 `color()` 는 hex 만 받아 ID 를 기본 장미색으로 바꿔 버렸다(분류 색이 전부 같은 분홍).
        val s = WidgetSnapshot.parse(
            """{"events":[],"cats":[""" +
                """{"key":"date","label":"데이트","emoji":"","color":"rose"},""" +
                """{"key":"trip","label":"여행","emoji":"","color":"Teal"},""" +
                """{"key":"etc","label":"기타","emoji":"","color":"#8FD2BD"}]}""",
        )!!
        assertEquals(listOf("rose", "teal", "#8fd2bd"), s.cats.map { it.color })
    }

    @Test
    fun `기본 분류 다섯 색은 위젯에서 서로 다른 색으로 칠해진다`() {
        // 웹앱 v1.1.7 의 DEFAULT_CATS — 사본 → 위젯 색까지 두 단계를 그대로 태운다.
        val s = WidgetSnapshot.parse(
            """{"events":[],"cats":[""" +
                """{"key":"date","label":"데이트","emoji":"","color":"rose"},""" +
                """{"key":"kids","label":"아이들","emoji":"","color":"amber"},""" +
                """{"key":"trip","label":"여행","emoji":"","color":"teal"},""" +
                """{"key":"anniv","label":"기념일","emoji":"","color":"violet"},""" +
                """{"key":"etc","label":"기타","emoji":"","color":"slate"}]}""",
        )!!
        val light = s.cats.map { WidgetColors.categoryColor(it.color, dark = false) }
        val dark = s.cats.map { WidgetColors.categoryColor(it.color, dark = true) }
        // v1.1.9 까지는 다섯 개가 모두 기본 장미색으로 떨어져 막대·칩이 한 색이었다.
        assertEquals(5, light.toSet().size)
        assertEquals(5, dark.toSet().size)
        assertEquals(listOf(0xFF9A4A60, 0xFF966E2E, 0xFF2C6C78, 0xFF6C5A98, 0xFF5A667A).map { it.toInt() }, light)
        assertEquals(listOf(0xFFDEAFBC, 0xFFDECCAF, 0xFFAFD7DE, 0xFFBFB5D9, 0xFFBCC4D1).map { it.toInt() }, dark)
        assertFalse(WidgetColors.DEFAULT_CATEGORY in light)
    }
}
