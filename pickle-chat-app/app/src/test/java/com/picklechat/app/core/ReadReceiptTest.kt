package com.picklechat.app.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadReceiptTest {

    @Test
    fun `알린 글까지 받아 왔으면 지운다`() {
        assertTrue(ReadReceipt.covers(cursor = 160, notifiedId = 160))
        assertTrue(ReadReceipt.covers(cursor = 163, notifiedId = 160))
    }

    @Test
    fun `알린 글보다 앞이면 남긴다`() {
        assertFalse(ReadReceipt.covers(cursor = 159, notifiedId = 160))
        assertFalse(ReadReceipt.covers(cursor = 0, notifiedId = 160))
    }

    @Test
    fun `알린 적이 없으면 지울 것도 없다`() {
        assertFalse(ReadReceipt.covers(cursor = 160, notifiedId = 0))
        assertFalse(ReadReceipt.covers(cursor = 0, notifiedId = 0))
    }
}
