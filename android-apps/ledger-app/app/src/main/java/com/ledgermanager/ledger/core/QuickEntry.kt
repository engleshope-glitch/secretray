package com.ledgermanager.ledger.core

/**
 * 홈 화면 `빠른 기록(+)` 위젯 ↔ 앱 사이의 약속.
 *
 * 위젯을 누르면 [ACTION_QUICK_ENTRY] 로 앱이 열리고, 금액 입력칸에 바로 입력할 수 있는
 * '빠른 기록' 화면으로 들어간다. (이번 달 지출·예산 요약 숫자는 위젯에 넣지 않는다 — 확정 사양)
 *
 * v1.0.5 부터는 앱 첫 화면을 ⚙ 설정 › 시작 화면에서 고를 수 있다. 위젯으로 들어올 때는
 * 그 설정과 상관없이 언제나 `내역 › 빠른 기록` 이어야 하므로, 콜드 스타트 URL 에
 * [QUICK_ENTRY_QUERY] 를 붙여 첫 화면부터 빠른 기록으로 열리게 한다. (웹 쪽: index.html 의 launchRoute)
 */
object QuickEntry {

    const val ACTION_QUICK_ENTRY = "com.ledgermanager.ledger.action.QUICK_ENTRY"

    /** 위젯 인텐트에 함께 실리는 이름. 값이 true 면 곧바로 빠른 기록으로 들어간다. */
    const val EXTRA_OPEN_QUICK_ENTRY = "EXTRA_OPEN_QUICK_ENTRY"

    /** 위젯 딥링크(같은 인텐트가 여러 번 겹치지 않게 data 로 구분한다). */
    const val DEEP_LINK = "ledger://quick-entry"

    /** 콜드 스타트에서 첫 화면부터 빠른 기록으로 열게 하는 주소 표시. */
    const val QUICK_ENTRY_QUERY = "quick=1"

    /** 앱을 열 때 빠른 기록으로 들어가야 하는지. 액션이나 extra 어느 쪽으로 와도 받는다. */
    fun shouldOpenQuickEntry(action: String?, extra: Boolean): Boolean =
        extra || action == ACTION_QUICK_ENTRY

    /**
     * WebView 에 실을 주소. 위젯 진입이면 [QUICK_ENTRY_QUERY] 를 붙여 첫 화면부터 내역 › 빠른 기록으로 간다.
     * (시작 화면 설정보다 위젯 진입이 우선한다)
     */
    fun launchUrl(base: String, quickEntry: Boolean): String =
        if (!quickEntry) base else base + (if (base.contains('?')) "&" else "?") + QUICK_ENTRY_QUERY
}
