package com.couplediary.ddaywidget.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * D-day 여러 개 중 **위젯별로 하나 고르기**(2026-12-25 요구) — 선택·위젯별 저장·폴백을 검증한다.
 */
class WidgetPickTest {

    private val snapshot = WidgetSnapshot(
        cats = WidgetSnapshot.DEFAULT_CATS,
        events = emptyList(),
        ddays = listOf(
            WidgetDday("dd-1", "2026-08-30", "since", "none", "사귄 날", "🩷", pinned = false),
            WidgetDday("dd-2", "2026-12-30", "until", "none", "겨울 여행", "✈️", pinned = false),
            WidgetDday("dd-3", "2027-01-01", "until", "none", "새해", "🎉", pinned = true),
        ),
        hearts = emptyMap(),
        updatedAt = "2026-12-25T03:00:00.000Z",
        savedAt = "",
    )

    private val today = "2026-12-25"

    private fun main(): File {
        val candidates = listOf(File("src/main"), File("app/src/main"), File("../app/src/main"))
        return candidates.firstOrNull { it.isDirectory }
            ?: throw AssertionError("app/src/main 을 찾지 못했어요: " + File(".").absolutePath)
    }

    private fun text(path: String): String = File(main(), path).readText()

    @Test
    fun pickingAWidgetShowsOnlyThatDday() {
        val picked = WidgetDdayPlan.items(snapshot, today, pick = "dd-2", max = 1)
        assertEquals(1, picked.items.size)
        assertEquals("겨울 여행", picked.items[0].label)
        assertEquals("D-5", picked.items[0].count)
        assertTrue(picked.hasData)
        assertFalse(picked.empty)
    }

    @Test
    fun twoWidgetsCanShowDifferentDdaysAtOnce() {
        val a = WidgetDdayPlan.items(snapshot, today, pick = "dd-1", max = 1).items.first()
        val b = WidgetDdayPlan.items(snapshot, today, pick = "dd-2", max = 1).items.first()
        assertEquals("사귄 날", a.label)
        assertEquals("겨울 여행", b.label)
        assertTrue(a.id != b.id)
    }

    @Test
    fun autoFallsBackToPinnedThenNearest() {
        // 고르지 않음(자동) → 핀 고정 먼저
        val auto = WidgetDdayPlan.items(snapshot, today, pick = "", max = 1)
        assertEquals("새해", auto.items[0].label)
        // 핀 고정이 없으면 가장 가까운 날
        val noPin = snapshot.copy(ddays = snapshot.ddays.map { it.copy(pinned = false) })
        val nearest = WidgetDdayPlan.items(noPin, today, pick = "", max = 1)
        assertEquals("겨울 여행", nearest.items[0].label)
    }

    @Test
    fun deletedPickedDdayFallsBackSafely() {
        // 서버에서 고른 D-day(dd-2)가 지워진 뒤에도 크래시 없이 가까운/핀 고정 D-day 로 돌아간다.
        val afterDelete = snapshot.copy(ddays = snapshot.ddays.filter { it.id != "dd-2" })
        val plan = WidgetDdayPlan.items(afterDelete, today, pick = "dd-2", max = 1)
        assertEquals(1, plan.items.size)
        assertEquals("새해", plan.items[0].label)
        // D-day 가 하나도 없으면 안내(empty)만 — null 아님.
        val none = WidgetDdayPlan.items(afterDelete.copy(ddays = emptyList()), today, pick = "dd-2", max = 1)
        assertTrue(none.empty)
        assertTrue(none.items.isEmpty())
        // 사본 자체가 없으면 hasData=false → "로그인하면 보여요".
        assertFalse(WidgetDdayPlan.items(null, today, pick = "dd-2", max = 1).hasData)
    }

    @Test
    fun pickerLoadsServerListAndSavesPerWidgetId() {
        val picker = text("java/com/couplediary/ddaywidget/widget/DdayPickerConfigureActivity.kt")
        assertTrue("서버에서 최신 D-day 목록 받기", picker.contains("WidgetSync.pull(app)"))
        assertTrue("여러 개면 목록", picker.contains("DdayPickPrompt.MULTI -> showPicker(id, plan.choices)"))
        assertTrue("위젯 id 별 저장", picker.contains("prefs.ddayPick(appWidgetId)") && picker.contains("setDdayPick(appWidgetId, saveId)"))
        val login = text("java/com/couplediary/ddaywidget/LoginActivity.kt")
        assertTrue("앱 화면 위젯별 목록", login.contains("refreshWidgetPickers") && login.contains("showWidgetPicker"))
        assertTrue("앱 화면에서 위젯 id 별 저장", login.contains("prefs.setDdayPick(appWidgetId, picked)"))
        val dday = text("java/com/couplediary/ddaywidget/widget/DdayWidgetProvider.kt")
        val tiny = text("java/com/couplediary/ddaywidget/widget/DdayTinyWidgetProvider.kt")
        assertTrue("기본 위젯 위젯별 pick", dday.contains("prefs.ddayPick(appWidgetId) ?: style.pick"))
        assertTrue("1×1 위젯 위젯별 pick", tiny.contains("prefs.ddayPick(appWidgetId) ?: style.pick"))
    }
}
