package com.memomanager.memo.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 위젯 `↻` 결과 → 토스트 문구 선택 로직.
 * `↻` 를 직접 눌렀을 때만 이 문구가 뜨고, 30분 백그라운드 동기화는 조용히 지나간다.
 */
class WidgetRefreshMessagesTest {

    @Test
    fun `결과마다 정해진 문구를 돌려준다`() {
        assertEquals("동기화 완료", WidgetRefreshMessages.textFor(WidgetRefreshResult.SYNCED))
        assertEquals("최신 상태예요", WidgetRefreshMessages.textFor(WidgetRefreshResult.UP_TO_DATE))
        assertEquals("먼저 로그인해 주세요", WidgetRefreshMessages.textFor(WidgetRefreshResult.NOT_LOGGED_IN))
        assertEquals("오프라인 상태예요", WidgetRefreshMessages.textFor(WidgetRefreshResult.OFFLINE))
        assertEquals("동기화에 실패했어요", WidgetRefreshMessages.textFor(WidgetRefreshResult.FAILED))
    }

    @Test
    fun `모든 결과에 문구가 있고 서로 겹치지 않는다`() {
        val texts = WidgetRefreshResult.entries.map { WidgetRefreshMessages.textFor(it) }
        assertEquals(WidgetRefreshResult.entries.size, texts.size)
        assertTrue(texts.all { it.isNotBlank() })
        assertEquals(texts.size, texts.toSet().size)
    }

    @Test
    fun `토스트는 한 줄로 짧게 보여 준다`() {
        // 토스트는 두 줄이면 잘리므로 결과 문구에 줄바꿈을 두지 않는다.
        for (result in WidgetRefreshResult.entries) {
            val text = WidgetRefreshMessages.textFor(result)
            assertTrue(text, !text.contains('\n'))
            assertTrue(text, text.length <= 20)
        }
    }
}
