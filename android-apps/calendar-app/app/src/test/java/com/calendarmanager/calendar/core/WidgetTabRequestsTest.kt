package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 위젯 분류 탭 클릭 `PendingIntent` 의 신원 — v1.1.8.
 *
 * `PendingIntent` 는 requestCode + `Intent.filterEquals`(action·data·component …)로 합쳐지고
 * **extras 는 보지 않는다.** 그래서 탭마다 data URI 와 requestCode 가 모두 달라야 한다.
 */
class WidgetTabRequestsTest {

    private val categories = Categories.normalize(
        listOf(
            EventCategory("work", "업무"),
            EventCategory("personal", "개인"),
            EventCategory("anniversary", "기념일"),
            EventCategory("cat_1", "여행"),
        ),
    )
    private val tabs = WidgetTabs.tabs(categories)

    @Test
    fun `같은 위젯의 모든 탭이 서로 다른 요청 번호와 data URI 를 갖는다`() {
        val codes = mutableSetOf<Int>()
        val uris = mutableSetOf<String>()
        for (widget in listOf(17, 42, 1337)) {
            tabs.forEachIndexed { index, tab ->
                codes.add(WidgetTabRequests.requestCode(widget, index, 5000))
                uris.add(WidgetTabRequests.dataUri(widget, tab))
            }
        }
        assertEquals(tabs.size * 3, codes.size)
        assertEquals(tabs.size * 3, uris.size)
    }

    @Test
    fun `요청 번호가 같아도 data URI 가 다르면 다른 PendingIntent 다`() {
        // 위젯 id 하위 10비트가 같으면 요청 번호는 겹칠 수 있다 — 그때를 data URI 가 막는다.
        val a = WidgetTabRequests.requestCode(5, 0, 3000)
        val b = WidgetTabRequests.requestCode(5 + 1024, 0, 3000)
        assertEquals(a, b)
        assertNotEquals(
            WidgetTabRequests.dataUri(5, EventFilter.WORK),
            WidgetTabRequests.dataUri(5 + 1024, EventFilter.WORK),
        )
    }

    @Test
    fun `분류마다 data URI 가 다르고 전체 탭은 all 로 적힌다`() {
        assertEquals("calwidget://tab/9/all", WidgetTabRequests.dataUri(9, EventFilter.ALL))
        assertEquals("calwidget://tab/9/work", WidgetTabRequests.dataUri(9, EventFilter.WORK))
        assertEquals("calwidget://tab/9/cat_1", WidgetTabRequests.dataUri(9, EventFilter("cat_1")))
        assertNotEquals(
            WidgetTabRequests.dataUri(9, EventFilter.WORK),
            WidgetTabRequests.dataUri(9, EventFilter.PERSONAL),
        )
    }

    @Test
    fun `요청 번호는 탭 순번과 위젯 id 로 정해지고 범위를 벗어나지 않는다`() {
        // 두 위젯 종류의 시작 번호가 달라 서로 겹치지 않는다.
        val today = WidgetTabRequests.requestCode(9, 2, 3000)
        val month = WidgetTabRequests.requestCode(9, 2, 5000)
        assertEquals(today + 2000, month)
        // 분류가 아무리 많아도(64개 상한) 요청 번호는 유한 범위 안에 머문다.
        val code = WidgetTabRequests.requestCode(Int.MAX_VALUE, 200, 5000)
        assertTrue(code in 5000..(5000 + 0x03FF * 64 + 63))
    }
}
