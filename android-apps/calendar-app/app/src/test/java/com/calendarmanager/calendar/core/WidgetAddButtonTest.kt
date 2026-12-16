package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.8 월간 위젯 `+`(새 일정) 클릭의 신원 — [WidgetAddButton].
 *
 * `PendingIntent` 는 requestCode 와 `Intent.filterEquals`(extras 제외)로만 구분되므로, `+` 인텐트가
 * 같은 액티비티를 여는 `연월`·`오늘`·날짜 칸 클릭과 섞이지 않도록 고유 requestCode + data URI 를 주는지 확인한다.
 */
class WidgetAddButtonTest {

    @Test
    fun `위젯마다 data URI 가 다르다`() {
        val a = WidgetAddButton.dataUri(11)
        val b = WidgetAddButton.dataUri(12)
        assertNotEquals(a, b)
        assertEquals("calwidget://add/11", a)
        // 다른 위젯 클릭들의 URI 와도 겹치지 않는다.
        assertNotEquals(WidgetAddButton.dataUri(3), WidgetMonthNav.dataUri(3))
        assertNotEquals(WidgetAddButton.dataUri(3), WidgetTabRequests.dataUri(3, EventFilter.ALL))
    }

    @Test
    fun `위젯마다 요청 번호가 다르고 연월 클릭과 구간이 겹치지 않는다`() {
        val codes = (0 until 64).map { WidgetAddButton.requestCode(it) }
        assertEquals("위젯마다 다르다", codes.size, codes.toSet().size)
        // `연월` 클릭은 400 + appWidgetId — 위젯 id 가 1023 까지여도 1423 이라 겹치지 않는다.
        for (id in 0 until 64) {
            assertTrue(
                "id $id: ${WidgetAddButton.requestCode(id)} > 400+1023",
                WidgetAddButton.requestCode(id) > 400 + 1023,
            )
        }
    }

    @Test
    fun `인텐트 표시 이름은 앱과 위젯이 같이 쓰는 한 가지 문자열이다`() {
        assertEquals("com.calendarmanager.calendar.extra.ADD", StartRouting.EXTRA_ADD)
    }
}
