package com.daedong.dispatchsms.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupReminderTest {

    private val day = 24L * 60 * 60 * 1000
    private val now = 1_800_000_000_000L

    @Test
    fun `백업한 적이 없으면 지난 날 수는 없다`() {
        assertNull(BackupReminder.daysSince(0L, now))
        assertNull(BackupReminder.daysSince(-1L, now))
    }

    @Test
    fun `지난 날 수를 하루 단위로 센다`() {
        assertEquals(0L, BackupReminder.daysSince(now - 1000L, now))
        assertEquals(1L, BackupReminder.daysSince(now - day, now))
        assertEquals(9L, BackupReminder.daysSince(now - 9 * day, now))
        // 시계가 거꾸로 가 있어도 음수를 만들지 않는다.
        assertEquals(0L, BackupReminder.daysSince(now + 5 * day, now))
    }

    @Test
    fun `내역이 없으면 백업을 권하지 않는다`() {
        assertFalse(BackupReminder.shouldNudge(0L, 0, now))
        assertNull(BackupReminder.message(0L, 0, now))
    }

    @Test
    fun `한 번도 백업 안 했으면 내역이 있을 때 권한다`() {
        assertTrue(BackupReminder.shouldNudge(0L, 3, now))
        val message = BackupReminder.message(0L, 3, now)
        assertTrue(message != null && message.contains("한 번도 백업하지 않았"))
    }

    @Test
    fun `일주일이 지나야 다시 권한다`() {
        assertFalse(BackupReminder.shouldNudge(now - 6 * day, 3, now))
        assertNull(BackupReminder.message(now - 6 * day, 3, now))
        assertTrue(BackupReminder.shouldNudge(now - 7 * day, 3, now))
        assertTrue(BackupReminder.message(now - 7 * day, 3, now)!!.contains("7일 전"))
    }

    @Test
    fun `어제 백업했으면 권하지 않는다`() {
        assertEquals(1L, BackupReminder.daysSince(now - day, now))
        assertFalse(BackupReminder.shouldNudge(now - day, 10, now))
    }
}
