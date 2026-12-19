package com.picklechat.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadSyncPayloadTest {

    private fun data(vararg pairs: Pair<String, String>): Map<String, String> =
        mapOf(*pairs)

    @Test
    fun `읽음 동기화 신호를 읽는다`() {
        val data = data(
            "type" to "read_sync",
            "member_id" to "kimjinhyun",
            "last_read_id" to "186",
        )
        assertTrue(ReadSyncPayload.isReadSync(data))
        val sync = ReadSyncPayload.parse(data)
        assertEquals("kimjinhyun", sync?.memberId)
        assertEquals(186L, sync?.lastReadId)
    }

    @Test
    fun `앞뒤 공백과 대문자 type 도 다듬는다`() {
        val sync = ReadSyncPayload.parse(
            data(
                "type" to " READ_SYNC ",
                "member_id" to " kimjinhyun ",
                "last_read_id" to " 190 ",
            ),
        )
        assertEquals("kimjinhyun", sync?.memberId)
        assertEquals(190L, sync?.lastReadId)
    }

    @Test
    fun `새 글 푸시나 다른 type 은 읽음 동기화가 아니다`() {
        val push = data("id" to "139", "member_id" to "bangul", "content" to "안녕")
        assertFalse(ReadSyncPayload.isReadSync(push))
        assertNull(ReadSyncPayload.parse(push))
        assertFalse(ReadSyncPayload.isReadSync(data("type" to "message", "last_read_id" to "139")))
        assertFalse(ReadSyncPayload.isReadSync(null))
        assertNull(ReadSyncPayload.parse(null))
    }

    @Test
    fun `읽은 번호가 없거나 0 이하면 처리하지 않는다`() {
        assertNull(ReadSyncPayload.parse(data("type" to "read_sync", "member_id" to "kimjinhyun")))
        assertNull(ReadSyncPayload.parse(data("type" to "read_sync", "last_read_id" to "")))
        assertNull(ReadSyncPayload.parse(data("type" to "read_sync", "last_read_id" to "0")))
        assertNull(ReadSyncPayload.parse(data("type" to "read_sync", "last_read_id" to "-5")))
        assertNull(ReadSyncPayload.parse(data("type" to "read_sync", "last_read_id" to "abc")))
    }

    @Test
    fun `내 멤버의 신호인지 가른다`() {
        val sync = ReadSync("kimjinhyun", 186L)
        assertTrue(ReadSyncPayload.isForMember(sync, "kimjinhyun"))
        assertFalse(ReadSyncPayload.isForMember(sync, "parwen"))
        // 기기에 보내는 사람이 아직 없거나 신호에 멤버가 비어 있으면 적용한다.
        assertTrue(ReadSyncPayload.isForMember(sync, ""))
        assertTrue(ReadSyncPayload.isForMember(sync, null))
        assertTrue(ReadSyncPayload.isForMember(ReadSync("", 186L), "parwen"))
    }

    @Test
    fun `커서는 앞으로만 간다`() {
        val sync = ReadSync("kimjinhyun", 186L)
        assertEquals(186L, ReadSyncPayload.nextCursor(100L, sync))
        assertEquals(186L, ReadSyncPayload.nextCursor(186L, sync))
        // 이미 더 앞까지 본 기기에서는 뒤로 돌리지 않는다.
        assertEquals(200L, ReadSyncPayload.nextCursor(200L, sync))
    }
}
