package com.calendarmanager.calendar.widget

import com.calendarmanager.calendar.data.SyncStatus
import org.junit.Assert.assertEquals
import org.junit.Test

/** 위젯 ↻ 를 눌렀을 때의 안내 문구 — 사용자가 바로 읽을 수 있어야 한다. */
class WidgetSyncSupportTest {

    @Test
    fun `로그인하지 않았으면 먼저 로그인을 안내한다`() {
        assertEquals("먼저 로그인해 주세요", WidgetSyncSupport.resultMessage(false, false, SyncStatus.LOCAL))
    }

    @Test
    fun `오프라인이면 오프라인 상태를 알린다`() {
        assertEquals("오프라인 상태예요", WidgetSyncSupport.resultMessage(true, false, SyncStatus.OFFLINE))
    }

    @Test
    fun `실패하면 실패를 알린다`() {
        assertEquals("동기화하지 못했어요", WidgetSyncSupport.resultMessage(true, false, SyncStatus.ERROR))
    }

    @Test
    fun `성공하면 동기화 완료를 알린다`() {
        assertEquals("동기화 완료", WidgetSyncSupport.resultMessage(true, true, SyncStatus.SYNCED))
    }
}
