package com.ledgermanager.ledger.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 홈 화면 위젯 → 빠른 기록 진입 규칙(위젯 인텐트의 약속). */
class QuickEntryTest {

    @Test
    fun `위젯 액션으로 와도 빠른 기록`() {
        assertTrue(QuickEntry.shouldOpenQuickEntry(QuickEntry.ACTION_QUICK_ENTRY, false))
    }

    @Test
    fun `extra 만으로 와도 빠른 기록`() {
        assertTrue(QuickEntry.shouldOpenQuickEntry(null, true))
    }

    @Test
    fun `보통 실행(런처 아이콘)은 빠른 기록 아님`() {
        assertFalse(QuickEntry.shouldOpenQuickEntry("android.intent.action.MAIN", false))
        assertFalse(QuickEntry.shouldOpenQuickEntry(null, false))
    }

    @Test
    fun `약속한 이름이 바뀌지 않았는지`() {
        assertEquals("EXTRA_OPEN_QUICK_ENTRY", QuickEntry.EXTRA_OPEN_QUICK_ENTRY)
        assertEquals("com.ledgermanager.ledger.action.QUICK_ENTRY", QuickEntry.ACTION_QUICK_ENTRY)
        assertEquals("ledger://quick-entry", QuickEntry.DEEP_LINK)
        assertEquals("quick=1", QuickEntry.QUICK_ENTRY_QUERY)
    }

    /* ---- v1.0.5: 시작 화면 설정보다 위젯 진입이 우선 ---- */

    @Test
    fun `보통 실행은 시작 화면 설정을 따른다 - 주소를 건드리지 않는다`() {
        val base = "https://appassets.androidplatform.net/index.html"
        assertEquals(base, QuickEntry.launchUrl(base, false))
    }

    @Test
    fun `위젯 콜드 스타트는 첫 화면부터 빠른 기록 주소로 연다`() {
        val base = "https://appassets.androidplatform.net/index.html"
        assertEquals(base + "?quick=1", QuickEntry.launchUrl(base, true))
    }

    @Test
    fun `이미 물음표가 있는 주소에도 붙일 수 있다`() {
        assertEquals("https://h/index.html?a=1&quick=1", QuickEntry.launchUrl("https://h/index.html?a=1", true))
    }
}
