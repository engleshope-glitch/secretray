package com.ledgermanager.ledger.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * 카드 결제 알림 한국어 파서 — 카드사별 문구 · 할부 · 취소/거절/입금 · 금액 잡음(잔액/누적) · 중복.
 * 규칙은 가계부 웹앱 v2.21 의 `parseCardNotification` 과 같다.
 */
class CardAlertParserTest {

    private fun ms(kst: String): Long =
        LocalDateTime.parse(kst).toInstant(ZoneOffset.ofHours(9)).toEpochMilli()

    private fun parse(
        app: String,
        title: String = "",
        body: String,
        at: String = "2026-12-02T15:20:00",
    ): CardAlert = CardAlertParser.parse(
        CardNotificationInput(app, title, body, ms(at)),
    )

    @Test
    fun `현대카드 - 금액·가맹점·분류·일시불`() {
        val p = parse("현대카드", body = "[현대카드] 12/02 15:20 스타벅스 강남점 12,500원 일시불 승인")
        assertTrue(p.ok)
        assertEquals(CardKind.PAYMENT, p.kind)
        assertEquals(12_500L, p.amount)
        assertEquals("현대카드", p.method)
        assertEquals("스타벅스 강남점", p.merchant)
        assertEquals("식비", p.category)
        assertEquals(0, p.installmentMonths)
        assertEquals("2026-12-02", p.date)
    }

    @Test
    fun `삼성카드 - 누적 금액이 뒤에 붙어도 결제 금액을 고른다`() {
        val p = parse("삼성카드", body = "삼성카드 12월 02일 15:20 스타벅스 12,500원 일시불 승인 (누적 1,234,567원)")
        assertTrue(p.ok)
        assertEquals(12_500L, p.amount)
        assertEquals("스타벅스", p.merchant)
    }

    @Test
    fun `롯데카드 - 금액이 가맹점보다 먼저 오는 문구`() {
        val p = parse("롯데카드", body = "롯데카드 12/02 15:20 12,500원 스타벅스 강남점 승인")
        assertTrue(p.ok)
        assertEquals(12_500L, p.amount)
        assertEquals("스타벅스 강남점", p.merchant)
    }

    @Test
    fun `KB국민카드`() {
        val p = parse("KB국민카드", body = "KB국민카드 12/02 15:20 스타벅스 12,500원 일시불 승인")
        assertTrue(p.ok)
        assertEquals("KB국민카드", p.method)
        assertEquals(12_500L, p.amount)
    }

    @Test
    fun `신한카드 - 이름이 섞인 문구에서도 가맹점을 남긴다`() {
        val p = parse("신한카드", body = "신한카드 승인 홍길동 12/02 15:20 (일시불) 스타벅스 12,500원")
        assertTrue(p.ok)
        assertEquals("신한카드", p.method)
        assertTrue(p.merchant.contains("스타벅스"))
    }

    @Test
    fun `하나카드·우리카드·NH농협카드·BC카드`() {
        val cases = mapOf(
            "하나카드" to "하나카드 12/02 15:20 스타벅스 12,500원 일시불 승인",
            "우리카드" to "우리카드 12/02 15:20 스타벅스 12,500원 일시불 승인",
            "NH농협카드" to "NH농협카드 12/02 15:20 스타벅스 12,500원 일시불 승인",
            "BC카드" to "BC카드 12/02 15:20 스타벅스 12,500원 일시불 승인",
        )
        for ((app, body) in cases) {
            val p = parse(app, body = body)
            assertTrue("$app 파싱 실패 · ${p.reason}", p.ok)
            assertEquals(app, p.method)
            assertEquals(12_500L, p.amount)
        }
    }

    @Test
    fun `할부 - 3개월`() {
        val p = parse("현대카드", body = "현대카드 12/02 15:20 이마트 120,000원 3개월 할부 승인")
        assertTrue(p.ok)
        assertEquals(120_000L, p.amount)
        assertEquals(3, p.installmentMonths)
        assertEquals("생활비", p.category)
    }

    @Test
    fun `일시불이면 할부 개월은 0`() {
        val p = parse("현대카드", body = "현대카드 12/02 15:20 이마트 120,000원 일시불 승인 3개월 무이자")
        assertTrue(p.ok)
        assertEquals(0, p.installmentMonths)
    }

    @Test
    fun `승인취소는 넣지 않는다`() {
        val p = parse("현대카드", body = "현대카드 12/02 15:20 스타벅스 12,500원 승인취소")
        assertFalse(p.ok)
        assertEquals(CardKind.CANCEL, p.kind)
        assertEquals("취소·환불 알림", p.reason)
    }

    @Test
    fun `환불도 취소로 본다`() {
        val p = parse("삼성카드", body = "삼성카드 12/02 15:20 스타벅스 12,500원 환불 완료")
        assertFalse(p.ok)
        assertEquals(CardKind.CANCEL, p.kind)
    }

    @Test
    fun `한도초과 거절은 넣지 않는다`() {
        val p = parse("신한카드", body = "신한카드 12/02 15:20 스타벅스 12,500원 한도초과 거절")
        assertFalse(p.ok)
        assertEquals(CardKind.DECLINED, p.kind)
    }

    @Test
    fun `입금 알림은 지출로 넣지 않는다`() {
        val p = parse("카카오뱅크", body = "카카오뱅크 12/02 15:20 홍길동 500,000원 입금")
        assertFalse(p.ok)
        assertEquals(CardKind.INCOME, p.kind)
    }

    @Test
    fun `청구·명세서 안내는 넣지 않는다`() {
        val p = parse("삼성카드", body = "삼성카드 12월 결제 예정 금액 1,234,000원 안내")
        assertFalse(p.ok)
        assertEquals(CardKind.NOTICE, p.kind)
    }

    @Test
    fun `잔액이 앞에 있으면 결제 금액을 고른다`() {
        val p = parse("현대카드", body = "현대카드 12/02 잔액 1,234,567원 스타벅스 12,500원 승인")
        assertTrue(p.ok)
        assertEquals(12_500L, p.amount)
    }

    @Test
    fun `금액이 없으면 넣지 않는다`() {
        val p = parse("현대카드", body = "현대카드 스타벅스 승인")
        assertFalse(p.ok)
        assertEquals("금액을 찾지 못함", p.reason)
    }

    @Test
    fun `빈 알림`() {
        val p = parse("현대카드", body = "   ")
        assertFalse(p.ok)
        assertEquals(CardKind.UNKNOWN, p.kind)
    }

    @Test
    fun `한국 날짜 - UTC 15시 30분은 다음 날`() {
        val input = CardNotificationInput(
            "현대카드", "", "현대카드 스타벅스 12,500원 승인",
            java.time.Instant.parse("2026-12-01T15:30:00Z").toEpochMilli(),
        )
        assertEquals("2026-12-02", CardAlertParser.parse(input).date)
    }

    @Test
    fun `가맹점 이름은 40자까지만`() {
        val long = "가".repeat(80)
        val p = parse("현대카드", body = "현대카드 12/02 15:20 $long 12,500원 승인")
        assertTrue(p.ok)
        assertTrue(p.merchant.length <= 40)
    }

    @Test
    fun `카테고리 - 쿠팡이츠는 식비`() {
        val p = parse("현대카드", body = "현대카드 12/02 15:20 쿠팡이츠 18,000원 승인")
        assertEquals("식비", p.category)
    }

    @Test
    fun `중복 - 같은 날짜 같은 금액 3분 안`() {
        val a = parse("현대카드", body = "현대카드 12/02 15:20 스타벅스 12,500원 승인", at = "2026-12-02T15:20:00")
        val recent = listOf(CardSignature("2026-12-02", 12_500L, ms("2026-12-02T15:22:00")))
        assertTrue(CardAlertParser.isDuplicate(a, recent))
    }

    @Test
    fun `중복 - 3분이 지나면 다른 결제로 본다`() {
        val a = parse("현대카드", body = "현대카드 12/02 15:20 스타벅스 12,500원 승인", at = "2026-12-02T15:20:00")
        val recent = listOf(CardSignature("2026-12-02", 12_500L, ms("2026-12-02T15:23:30")))
        assertFalse(CardAlertParser.isDuplicate(a, recent))
    }

    @Test
    fun `중복 - 금액이나 날짜가 다르면 아니다`() {
        val a = parse("현대카드", body = "현대카드 12/02 15:20 스타벅스 12,500원 승인", at = "2026-12-02T15:20:00")
        assertFalse(CardAlertParser.isDuplicate(a, listOf(CardSignature("2026-12-02", 12_000L, ms("2026-12-02T15:21:00")))))
        assertFalse(CardAlertParser.isDuplicate(a, listOf(CardSignature("2026-12-01", 12_500L, ms("2026-12-02T15:21:00")))))
    }

    @Test
    fun `중복 - 결제가 아닌 알림은 중복 판단 대상이 아니다`() {
        val cancel = parse("현대카드", body = "현대카드 12/02 15:20 스타벅스 12,500원 승인취소", at = "2026-12-02T15:20:00")
        assertFalse(CardAlertParser.isDuplicate(cancel, listOf(CardSignature("2026-12-02", 12_500L, ms("2026-12-02T15:20:00")))))
    }

    @Test
    fun `카드 앱 알림인지 판별`() {
        assertTrue(CardAlertParser.isCardSource("현대카드", "com.hyundaicard.appcard", "", "스타벅스 12,500원 승인"))
        assertTrue(CardAlertParser.isCardSource("알림", "com.example.chat", "", "현대카드 12,500원 승인"))
        assertFalse(CardAlertParser.isCardSource("카카오톡", "com.kakao.talk", "홍길동", "안녕하세요"))
        assertFalse(CardAlertParser.isCardSource("배달의민족", "com.baedal.app", "", "주문이 접수됐어요"))
    }

    @Test
    fun `토큰 모양은 lk + 24자리 16진수`() {
        val token = com.ledgermanager.ledger.card.SupabaseClient.newToken()
        assertTrue(Regex("^lk_[0-9a-f]{24}$").matches(token))
    }
}
