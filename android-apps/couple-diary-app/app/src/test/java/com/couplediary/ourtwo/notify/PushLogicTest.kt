package com.couplediary.ourtwo.notify

import com.couplediary.ourtwo.data.FcmTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.1.11 · 상대방 업데이트 푸시(FCM)의 판단·문구·등록 본문을 네트워크 없이 확인한다.
 */
class PushLogicTest {

    @Test
    fun `내 기기에서 올린 푸시는 보여 주지 않는다`() {
        assertFalse(PushLogic.shouldShow(true, "dev-phone001", "dev-phone001"))
        assertTrue(PushLogic.shouldShow(true, "dev-other999", "dev-phone001"))
    }

    @Test
    fun `알림을 꺼 두었으면 보여 주지 않는다`() {
        assertFalse(PushLogic.shouldShow(false, "dev-other999", "dev-phone001"))
    }

    @Test
    fun `발신 기기 정보가 없으면 보여 준다`() {
        // 예전 클라이언트가 device_id 없이 보낸 경우 — 알림 자체는 의미가 있다.
        assertTrue(PushLogic.shouldShow(true, "", "dev-phone001"))
        assertTrue(PushLogic.shouldShow(true, "dev-other999", ""))
    }

    @Test
    fun `서버가 준 문구를 그대로 쓴다`() {
        val m = PushLogic.message(
            mapOf(
                "title" to "💑 자기 · 새 업데이트",
                "body" to "SM-S938N 에서 일정 '겨울 여행' 추가",
                "device_id" to "dev-other999",
                "summary" to "일정 '겨울 여행' 추가",
                "tab" to "일정",
                "type" to "couple_update",
            ),
        )
        assertEquals("💑 자기 · 새 업데이트", m.title)
        assertEquals("SM-S938N 에서 일정 '겨울 여행' 추가", m.body)
        assertEquals("dev-other999", m.deviceId)
        assertEquals("일정", m.tab)
    }

    @Test
    fun `문구가 없으면 기기 이름과 요약으로 만든다`() {
        val m = PushLogic.message(
            mapOf("device_id" to "dev-other999", "device_name" to "자기 폰", "summary" to "메모 '여행 준비' 추가"),
        )
        assertEquals(PushLogic.FALLBACK_TITLE, m.title)
        assertEquals("자기 폰 에서 메모 '여행 준비' 추가", m.body)
    }

    @Test
    fun `기기 이름도 요약도 없으면 안내 문구`() {
        val m = PushLogic.message(emptyMap())
        assertEquals("상대 기기 에서 기록을 바꿨어요", m.body)
    }

    @Test
    fun `등록 본문은 표의 열과 맞는다`() {
        val body = FcmTokens.upsertBody(
            appId = PushLogic.APP_ID,
            userId = "user-1",
            deviceId = "dev-phone001",
            deviceName = "SM-S938N",
            token = "FCM_TOKEN",
            enabled = true,
        )
        assertTrue(body.contains("\"app_id\":\"couple-diary\""))
        assertTrue(body.contains("\"user_id\":\"user-1\""))
        assertTrue(body.contains("\"device_id\":\"dev-phone001\""))
        assertTrue(body.contains("\"fcm_token\":\"FCM_TOKEN\""))
        assertTrue(body.contains("\"enabled\":true"))
        assertTrue(body.contains("\"platform\":\"android\""))
    }

    @Test
    fun `등록 주소는 app_id 와 device_id 로 덮어쓴다`() {
        assertEquals(
            "https://x.supabase.co/rest/v1/fcm_tokens?on_conflict=app_id,device_id",
            FcmTokens.upsertUrl("https://x.supabase.co/"),
        )
        val deviceUrl = FcmTokens.deviceUrl("https://x.supabase.co", "couple-diary", "dev-1")
        assertTrue(deviceUrl.contains("app_id=eq.couple-diary"))
        assertTrue(deviceUrl.contains("device_id=eq.dev-1"))
        assertEquals("{\"enabled\":false}", FcmTokens.enabledBody(false))
    }
}
