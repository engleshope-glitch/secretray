package com.ledgermanager.ledger.card

import com.ledgermanager.ledger.core.CardNotificationInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 진짜 Supabase 주소로 소켓을 열어 보는 확인.
 *
 * 카드 알림을 넣는 RPC(`ingest_card_notification`)가 실제로 살아 있는지, 우리가 보내는 본문 모양이
 * 받아들여지는지(토큰이 틀리면 `{"ok":false,"error":"invalid_token"}`) 확인한다.
 * 네트워크가 없는 환경에서는 건너뛴다.
 */
class SupabaseLiveTest {

    @Test
    fun `실제 Supabase RPC 가 응답한다`() {
        val client = SupabaseClient()
        val input = CardNotificationInput(
            appLabel = "현대카드",
            title = "현대카드",
            body = "[현대카드] 12/02 15:20 스타벅스 강남점 12,500원 일시불 승인",
            postedAtMillis = System.currentTimeMillis(),
        )
        val res = client.ingest("lk_000000000000000000000000", input)
        assumeTrue("네트워크가 없어 실제 연결 확인을 건너뜁니다", !res.offline)
        assertEquals(200, res.status)
        assertTrue("응답: ${res.body}", res.body.contains("invalid_token"))
    }

    @Test
    fun `서버 주소와 키가 웹앱과 같다`() {
        assertEquals("https://zzrgjdzybrjemkorrlmj.supabase.co", SyncConfig.URL)
        assertTrue(SyncConfig.KEY.startsWith("sb_publishable_"))
        assertEquals("/rest/v1/rpc/ingest_card_notification", SyncConfig.RPC_INGEST)
    }
}
