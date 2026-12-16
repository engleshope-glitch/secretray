package com.picklechat.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PushPayloadTest {

    private fun data(vararg pairs: Pair<String, String>): Map<String, String> =
        mapOf(*pairs)

    @Test
    fun `푸시 데이터를 그대로 읽는다`() {
        val push = PushPayload.parse(
            data(
                "id" to "139",
                "member_id" to "bangul",
                "sender_name" to "방울",
                "content" to "확인했습니다",
                "reply_to" to "135",
                "created_at" to "2026-12-16T01:20:00+00:00",
            ),
        )
        assertEquals(139L, push?.id)
        assertEquals("bangul", push?.memberId)
        assertEquals("방울", push?.sender)
        assertEquals("확인했습니다", push?.content)
        assertEquals(135L, push?.replyTo)
    }

    @Test
    fun `답장이 없으면 reply_to 는 null`() {
        val blank = PushPayload.parse(data("id" to "140", "reply_to" to ""))
        assertEquals(null, blank?.replyTo)

        val missing = PushPayload.parse(data("id" to "141"))
        assertEquals(null, missing?.replyTo)
    }

    @Test
    fun `번호가 없거나 0 이하면 알릴 수 없는 푸시로 본다`() {
        assertNull(PushPayload.parse(null))
        assertNull(PushPayload.parse(data("member_id" to "bangul")))
        assertNull(PushPayload.parse(data("id" to "")))
        assertNull(PushPayload.parse(data("id" to "0")))
        assertNull(PushPayload.parse(data("id" to "-3")))
        assertNull(PushPayload.parse(data("id" to "abc")))
    }

    @Test
    fun `앞뒤 공백은 다듬는다`() {
        val push = PushPayload.parse(
            data("id" to " 142 ", "member_id" to " bangul ", "sender_name" to " 방울 "),
        )
        assertEquals(142L, push?.id)
        assertEquals("bangul", push?.memberId)
        assertEquals("방울", push?.sender)
    }

    @Test
    fun `내가 쓴 글인지 가른다`() {
        val mine = PushMessage(1L, "sub_pickle", "서브피클", "내 글", null)
        val other = PushMessage(2L, "bangul", "방울", "남의 글", null)

        assertTrue(PushPayload.isSelf(mine, "sub_pickle"))
        assertFalse(PushPayload.isSelf(other, "sub_pickle"))
        // 아직 보내는 사람을 고르지 않았으면(빈 값) 누구 글도 '내 글'이 아니다.
        assertFalse(PushPayload.isSelf(mine, ""))
        assertFalse(PushPayload.isSelf(mine, null))
    }

    @Test
    fun `이미 알린 번호 이하는 중복으로 본다`() {
        val push = PushMessage(140L, "bangul", "방울", "안녕", null)
        assertTrue(PushPayload.isDuplicate(push, 140L))
        assertTrue(PushPayload.isDuplicate(push, 145L))
        assertFalse(PushPayload.isDuplicate(push, 139L))
        assertFalse(PushPayload.isDuplicate(push, 0L))
    }

    @Test
    fun `알림 문구용 한 줄로 바뀐다`() {
        val push = PushMessage(143L, "kimjinhyun", "김진현", "지금 확인 부탁해", 140L)
        val chat = PushPayload.toChatMessage(push)
        assertEquals(143L, chat.id)
        assertEquals("김진현", chat.sender)
        assertEquals("지금 확인 부탁해", chat.content)
        assertEquals("김진현: 지금 확인 부탁해", MessageAlert.body(listOf(chat)))
    }

    @Test
    fun `긴 본문도 알림에서는 한 줄로 눌린다`() {
        val long = "가".repeat(200) + "\n둘째 줄"
        val push = PushMessage(144L, "bangul", "방울", long, null)
        val body = MessageAlert.body(listOf(PushPayload.toChatMessage(push)))
        assertTrue(body.startsWith("방울: 가"))
        assertFalse(body.contains("\n"))
        assertTrue(body.endsWith("…"))
    }
}
