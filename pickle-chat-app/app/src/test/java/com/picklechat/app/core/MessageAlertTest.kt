package com.picklechat.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageAlertTest {

    private fun msg(id: Long, sender: String = "방울", content: String = "확인했습니다") =
        ChatMessage(id, sender, content)

    @Test
    fun `제목은 방 이름과 개수`() {
        assertEquals("🥒 피클 단톡방 · 새 메시지", MessageAlert.title(1))
        assertEquals("🥒 피클 단톡방 · 새 메시지 3개", MessageAlert.title(3))
        assertEquals("🥒 피클 단톡방 · 새 메시지", MessageAlert.title(0))
    }

    @Test
    fun `본문은 가장 최근 글 한 줄`() {
        val body = MessageAlert.body(listOf(msg(19, "김진현", "단톡방 확인 부탁해")))
        assertEquals("김진현: 단톡방 확인 부탁해", body)
    }

    @Test
    fun `여러 개면 남은 개수를 붙인다`() {
        val body = MessageAlert.body(
            listOf(msg(19, "김진현", "첫 글"), msg(20, "방울", "둘째 글"), msg(21, "서브피클", "마지막 글")),
        )
        assertEquals("서브피클: 마지막 글 · 외 2개", body)
    }

    @Test
    fun `순서가 뒤섞여 와도 가장 큰 번호를 쓴다`() {
        val body = MessageAlert.body(listOf(msg(30, "나중", "나중 글"), msg(22, "먼저", "먼저 글")))
        assertEquals("나중: 나중 글 · 외 1개", body)
    }

    @Test
    fun `줄바꿈은 한 줄로 눌러 담는다`() {
        val body = MessageAlert.body(
            listOf(msg(1, "방울", "1) APK 제작:\n착수했습니다!\n\n완료되면 알려 드릴게요")),
        )
        assertEquals("방울: 1) APK 제작: 착수했습니다! 완료되면 알려 드릴게요", body)
    }

    @Test
    fun `긴 글은 잘라 낸다`() {
        val long = "가".repeat(300)
        val body = MessageAlert.body(listOf(msg(1, "방울", long)))
        assertTrue(body.endsWith("…"))
        assertTrue(body.length <= MessageAlert.MAX_TEXT + "방울: ".length)
    }

    @Test
    fun `보낸 사람이 없으면 새 글로`() {
        assertEquals("새 글: 확인했습니다", MessageAlert.body(listOf(msg(1, "", "확인했습니다"))))
    }

    @Test
    fun `본문이 비면 안내 문구`() {
        assertEquals("방울: 새 메시지가 도착했어요", MessageAlert.body(listOf(msg(1, "방울", "   "))))
        assertEquals("", MessageAlert.body(emptyList()))
    }

    @Test
    fun `Supabase 응답을 읽는다`() {
        val json = """[{"id":19,"sender_name":"김진현","content":"확인"},{"id":20,"sender_name":"방울","content":"네"}]"""
        val rows = MessageAlert.parseRows(json)
        assertEquals(2, rows.size)
        assertEquals(19L, rows[0].id)
        assertEquals("김진현", rows[0].sender)
        assertEquals("네", rows[1].content)
    }

    @Test
    fun `id 없는 줄·깨진 응답은 건너뛴다`() {
        assertEquals(0, MessageAlert.parseRows("{\"message\":\"no\"}").size)
        assertEquals(0, MessageAlert.parseRows("").size)
        assertEquals(0, MessageAlert.parseRows(null).size)
        assertEquals(1, MessageAlert.parseRows("""[{"id":0,"content":"x"},{"id":5,"content":"y"}]""").size)
    }

    @Test
    fun `번호 순으로 정렬한다`() {
        val rows = MessageAlert.parseRows("""[{"id":9},{"id":4},{"id":7}]""")
        assertEquals(listOf(4L, 7L, 9L), rows.map { it.id })
    }
}
