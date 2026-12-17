package com.todomanager.todo.core

import com.todomanager.todo.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/**
 * v1.0.17 반복 선택지 — 칩은 **없음 · 요일별 · 매월** 셋이고,
 * 예전 저장값(매일·매주·격일)은 창을 열 때 뜻이 바뀌지 않게 옮겨진다.
 */
class RepeatChoicesTest {

    /** 2026-12-16 은 수요일(3). */
    private val wed: LocalDate = LocalDate.of(2026, 12, 16)

    private fun due(
        repeat: TodoRepeat,
        date: LocalDate = wed,
        days: Set<Int> = emptySet(),
        time: LocalTime? = null,
    ) = TodoDue(date = date, time = time, repeat = repeat, days = days)

    @Test
    fun `칩은 없음 요일별 매월 셋`() {
        assertEquals(
            listOf(TodoRepeat.NONE, TodoRepeat.WEEKDAYS, TodoRepeat.MONTHLY),
            RepeatChoices.OPTIONS,
        )
        assertEquals("없음", RepeatChoices.label(TodoRepeat.NONE))
        assertEquals("요일별", RepeatChoices.label(TodoRepeat.WEEKDAYS))
        assertEquals("매월", RepeatChoices.label(TodoRepeat.MONTHLY))
        assertTrue(RepeatChoices.hasChip(TodoRepeat.MONTHLY))
        // 예전 저장값은 칩이 없다 — 값은 살아 있지만 창에서 새로 고를 수는 없다.
        assertFalse(RepeatChoices.hasChip(TodoRepeat.DAILY))
        assertFalse(RepeatChoices.hasChip(TodoRepeat.WEEKLY))
        assertFalse(RepeatChoices.hasChip(TodoRepeat.EVERY_OTHER_DAY))
        assertEquals(7, RepeatChoices.ALL_DAYS.size)
    }

    @Test
    fun `매일은 요일별 월~일 전체로 열린다`() {
        val pick = RepeatChoices.from(due(TodoRepeat.DAILY), wed)
        assertEquals(TodoRepeat.WEEKDAYS, pick.repeat)
        assertEquals(setOf(1, 2, 3, 4, 5, 6, 7), pick.days)
        // 목록·위젯에는 예전처럼 `매일` 로 보인다.
        assertEquals("매일", pick.applyTo(due(TodoRepeat.DAILY)).repeatLabel())
    }

    @Test
    fun `매주는 마감일의 요일 하나로 열린다`() {
        val pick = RepeatChoices.from(due(TodoRepeat.WEEKLY), wed)
        assertEquals(TodoRepeat.WEEKDAYS, pick.repeat)
        assertEquals(setOf(3), pick.days)
        assertEquals("수", pick.applyTo(due(TodoRepeat.WEEKLY)).repeatLabel())
    }

    @Test
    fun `요일별은 저장된 요일 그대로 열린다`() {
        val pick = RepeatChoices.from(due(TodoRepeat.WEEKDAYS, days = setOf(1, 3, 5)), wed)
        assertEquals(TodoRepeat.WEEKDAYS, pick.repeat)
        assertEquals(setOf(1, 3, 5), pick.days)
        assertEquals("월·수·금", pick.applyTo(due(TodoRepeat.WEEKDAYS, days = setOf(1, 3, 5))).repeatLabel())
    }

    @Test
    fun `요일별에 요일이 없으면 마감 요일 하나`() {
        val pick = RepeatChoices.from(due(TodoRepeat.WEEKDAYS), wed)
        assertEquals(TodoRepeat.WEEKDAYS, pick.repeat)
        assertEquals(setOf(3), pick.days)
    }

    @Test
    fun `매월과 없음은 그대로 열린다`() {
        val monthly = RepeatChoices.from(due(TodoRepeat.MONTHLY), wed)
        assertEquals(TodoRepeat.MONTHLY, monthly.repeat)
        assertTrue(monthly.days.isEmpty())
        assertEquals("매월", monthly.applyTo(due(TodoRepeat.MONTHLY)).repeatLabel())

        val none = RepeatChoices.from(due(TodoRepeat.NONE), wed)
        assertEquals(TodoRepeat.NONE, none.repeat)
        assertTrue(none.days.isEmpty())

        val empty = RepeatChoices.from(null, wed)
        assertEquals(TodoRepeat.NONE, empty.repeat)
        assertTrue(empty.days.isEmpty())
    }

    @Test
    fun `격일은 칩이 없어도 그대로 열리고 그대로 남는다`() {
        val original = due(TodoRepeat.EVERY_OTHER_DAY)
        val pick = RepeatChoices.from(original, wed)
        assertEquals(TodoRepeat.EVERY_OTHER_DAY, pick.repeat)
        assertEquals("격일", pick.repeat.label())
        // 건드리지 않고 확인을 눌러도 격일 그대로 — 요일을 끼워 넣지 않는다.
        val saved = pick.applyTo(original)
        assertEquals(TodoRepeat.EVERY_OTHER_DAY, saved.repeat)
        assertTrue(saved.days.isEmpty())
        assertEquals(original.nextRepeatDate(), saved.nextRepeatDate())
        assertEquals(LocalDate.of(2026, 12, 18), saved.nextRepeatDate())
    }

    @Test
    fun `옮겨도 다음 회차 날짜는 같다`() {
        val daily = due(TodoRepeat.DAILY)
        val dailyPick = RepeatChoices.from(daily, wed)
        assertEquals(daily.nextRepeatDate(), dailyPick.applyTo(daily).nextRepeatDate())

        val weekly = due(TodoRepeat.WEEKLY)
        val weeklyPick = RepeatChoices.from(weekly, wed)
        assertEquals(weekly.nextRepeatDate(), weeklyPick.applyTo(weekly).nextRepeatDate())
        assertEquals(LocalDate.of(2026, 12, 23), weeklyPick.applyTo(weekly).nextRepeatDate())
    }

    @Test
    fun `저장 모양 — 매일로 옮겨도 요일별 저장이고 마감 시각은 그대로`() {
        val original = due(TodoRepeat.DAILY, time = LocalTime.of(14, 30))
        val saved = RepeatChoices.from(original, wed).applyTo(original)
        assertEquals(TodoRepeat.WEEKDAYS, saved.repeat)
        assertEquals(LocalTime.of(14, 30), saved.time)
        val json = saved.toJson()
        assertEquals("weekdays", json.string("repeat"))
        assertEquals(7, (json[TodoDue.KEY_DAYS] as JsonValue.Arr).items.size)
    }

    @Test
    fun `요일별이 아니면 요일을 남기지 않는다`() {
        val monthly = RepeatChoices.Pick(TodoRepeat.MONTHLY, setOf(1, 2)).applyTo(due(TodoRepeat.MONTHLY))
        assertTrue(monthly.days.isEmpty())
        assertEquals(null, monthly.toJson()[TodoDue.KEY_DAYS])

        val none = RepeatChoices.Pick(TodoRepeat.NONE, setOf(3)).applyTo(due(TodoRepeat.NONE))
        assertTrue(none.days.isEmpty())
        assertTrue(none.toJson()["repeat"] == null)
    }

    @Test
    fun `요일별에서 요일을 비우면 마감 요일 하나로 채운다`() {
        val pick = RepeatChoices.Pick(TodoRepeat.WEEKDAYS, emptySet())
        assertEquals(setOf(3), pick.daysOr(wed))
        assertEquals(setOf(3), pick.applyTo(due(TodoRepeat.WEEKDAYS)).days)
    }
}
