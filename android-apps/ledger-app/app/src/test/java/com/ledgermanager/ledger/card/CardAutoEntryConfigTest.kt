package com.ledgermanager.ledger.card

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.18 — 카드 자동 등록이 기기에서 조용히 막히지 않도록 고정한 설정들.
 *
 *  1. Android 11+ 패키지 가시성: `<queries>` 가 없으면 `getApplicationInfo` 가 실패해
 *     알림을 보낸 앱의 한국어 라벨(카드사·월렛·메시지)을 읽지 못한다.
 *  2. 알림 리스너 서비스 선언(BIND_NOTIFICATION_LISTENER_SERVICE + intent-filter).
 *  3. Android 13+ 사이드로드 '제한된 설정' 안내와 앱 정보 바로가기 버튼.
 *  4. 웹앱 파서(금액 ₩·일시불·KB Pay·하나Pay·신한 SOL)가 네이티브 파서와 같은 규칙을 갖는다.
 */
class CardAutoEntryConfigTest {

    private fun find(relative: String): File {
        val candidates = listOf(File("src/main/$relative"), File("app/src/main/$relative"))
        return candidates.firstOrNull { it.exists() }
            ?: throw AssertionError("파일을 찾지 못했습니다: $candidates")
    }

    private fun text(relative: String): String = find(relative).readText()

    @Test
    fun `매니페스트에 패키지 가시성 queries 와 알림 리스너가 있다`() {
        val manifest = text("AndroidManifest.xml")
        assertTrue("queries 블록", manifest.contains("<queries>"))
        assertTrue("런처 앱 가시성", manifest.contains("android.intent.category.LAUNCHER"))
        assertTrue("삼성월렛 패키지", manifest.contains("com.samsung.android.spay"))
        assertTrue(
            "알림 리스너 서비스",
            manifest.contains("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"),
        )
        assertTrue(
            "알림 리스너 intent-filter",
            manifest.contains("android.service.notification.NotificationListenerService"),
        )
    }

    @Test
    fun `알림 리스너가 본문 extras 를 합치고 진단 상태를 남긴다`() {
        val service = text("java/com/ledgermanager/ledger/card/CardNotificationListenerService.kt")
        assertTrue("notificationText 사용", service.contains("CardAlertParser.notificationText"))
        assertTrue("큰 본문", service.contains("Notification.EXTRA_BIG_TEXT"))
        assertTrue("줄 목록", service.contains("Notification.EXTRA_TEXT_LINES"))
        assertTrue("연결 상태", service.contains("onListenerConnected"))
        assertTrue("끊김 상태", service.contains("onListenerDisconnected"))
        assertFalse(
            "알 수 없는 패키지의 앱 정보를 읽지 못해도 중단하지 않는다",
            service.contains("throw"),
        )
    }

    @Test
    fun `설정 화면에 제한된 설정 안내와 앱 정보 버튼이 있다`() {
        val screen = text("java/com/ledgermanager/ledger/ui/SettingsScreen.kt")
        assertTrue("제한된 설정 안내", screen.contains("제한된 설정"))
        assertTrue("앱 정보 버튼", screen.contains("앱 정보 · 제한된 설정"))
        assertTrue("앱 정보 인텐트", screen.contains("ACTION_APPLICATION_DETAILS_SETTINGS"))
        assertTrue("리스너 상세 설정", screen.contains("ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS"))
        assertTrue("마지막 알림 시각", screen.contains("최근에 받은 알림 시각"))
    }

    @Test
    fun `웹앱 파서도 같은 규칙을 쓴다`() {
        val html = text("assets/www/index.html")
        assertTrue("₩ 금액", html.contains("[₩￦]"))
        assertTrue("일시불 결제 문구", html.contains("CARD_ALERT_PAY_RE = /(승인|결제|출금|사용|이용|충전|구매|일시불|할부)/"))
        assertTrue("KB Pay", html.contains("KB\\s*Pay"))
        assertTrue("하나Pay", html.contains("하나\\s*Pay"))
        assertTrue("신한 SOL", html.contains("신한\\s*SOL"))
        assertTrue("이용내역 안내 제외", html.contains("이용\\s*내역"))
        assertTrue("앱 안 카드 카드의 새 결제 확인 단추", html.contains("data-action=\"card-inbox-check\">⚡ 새 결제 지금 확인"))
        assertTrue("앱 안 카드의 제한된 설정 안내", html.contains("제한된 설정 허용"))
    }
}
