package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.1.5 「시작 화면 지정」 검증.
 *
 * 1) 설정 저장 — `StartScreen.wire` 왕복(SharedPreferences `start_screen.v1` 에 그대로 남는 문자열)
 * 2) 일반 실행 — 목적지가 없으면 저장된 시작 화면
 * 3) 위젯·알림 인텐트 예외 — 목적지가 있으면 언제나 그 목적지
 */
class StartScreenTest {

    // ------------------------------ 1. 설정 저장 ------------------------------

    @Test
    fun `기본 시작 화면은 v1_2_19 부터 달력이다`() {
        // v1.2.19 — 김진현 님 요청("항상 달력이 우선이고"): 저장된 값이 없으면 달력으로 연다.
        assertEquals(StartScreen.CALENDAR, StartScreen.DEFAULT)
        // 저장된 값이 없을 때(첫 설치·업데이트 직후)도 달력으로 연다.
        assertEquals(StartScreen.CALENDAR, StartScreen.of(null))
        assertEquals(StartScreen.CALENDAR, StartScreen.of(""))
    }

    @Test
    fun `설정에서 목록을 골라 저장한 기기는 목록을 따른다`() {
        // 내려온 기기의 저장값(명시적 선택)은 바꾸지 않는다 — 기본값만 달력으로 바뀌었다.
        assertEquals(StartScreen.LIST, StartScreen.of("list"))
        assertEquals(StartScreen.LIST, StartRouting.screenFor(LaunchTarget.PLAIN, StartScreen.LIST))
    }

    @Test
    fun `저장 문자열 왕복 — 달력과 목록`() {
        for (screen in StartScreen.entries) {
            assertEquals(screen, StartScreen.of(screen.wire))
            // 저장소에 남는 값은 짧은 소문자 문자열이다.
            assertTrue(screen.wire == "calendar" || screen.wire == "list")
        }
        assertEquals(StartScreen.CALENDAR, StartScreen.of("calendar"))
        assertEquals(StartScreen.LIST, StartScreen.of("list"))
        // 공백이 섞여도 읽는다.
        assertEquals(StartScreen.CALENDAR, StartScreen.of("  calendar  "))
    }

    @Test
    fun `알 수 없는 값은 기본값(달력)으로 돌아간다`() {
        assertEquals(StartScreen.CALENDAR, StartScreen.of("week"))
        assertEquals(StartScreen.CALENDAR, StartScreen.of("CALENDAR"))
        assertEquals(StartScreen.CALENDAR, StartScreen.of("목록"))
    }

    @Test
    fun `시작 화면과 위젯 인텐트 탭 값이 같은 낱말을 쓴다`() {
        assertEquals(StartRouting.TAB_CALENDAR, StartScreen.CALENDAR.tab)
        assertEquals(StartRouting.TAB_LIST, StartScreen.LIST.tab)
        // 화면 이름(label)은 설정 화면에 그대로 보이는 한국어다.
        assertEquals("목록", StartScreen.LIST.label)
        assertEquals("달력", StartScreen.CALENDAR.label)
    }

    // ------------------------------ 2. 일반 실행 ------------------------------

    @Test
    fun `목적지가 없는 실행은 저장된 시작 화면으로 연다`() {
        val plain = LaunchTarget.PLAIN
        assertTrue(StartRouting.isPlainLaunch(plain))
        assertEquals(StartScreen.LIST, StartRouting.screenFor(plain, StartScreen.LIST))
        assertEquals(StartScreen.CALENDAR, StartRouting.screenFor(plain, StartScreen.CALENDAR))
    }

    @Test
    fun `런처가 아닌 빈 인텐트도 일반 실행으로 본다`() {
        // 위젯의 제목/개수처럼 탭을 지정하지 않는 진입 — 목적지가 없으므로 시작 화면을 따른다.
        val empty = LaunchTarget()
        assertFalse(empty.hasDestination)
        assertTrue(StartRouting.isPlainLaunch(empty))
        assertEquals(StartScreen.CALENDAR, StartRouting.screenFor(empty, StartScreen.CALENDAR))
    }

    // ------------------------------ 3. 위젯·알림 예외 ------------------------------

    @Test
    fun `위젯 날짜 칸 — 저장된 시작 화면이 목록이어도 그 날짜의 달력을 연다`() {
        val day = LaunchTarget(dateKey = "2026-12-05", tab = StartRouting.TAB_CALENDAR)
        assertTrue(day.hasDestination)
        assertFalse(StartRouting.isPlainLaunch(day))
        assertEquals(StartScreen.CALENDAR, StartRouting.screenFor(day, StartScreen.LIST))
        assertEquals(StartScreen.CALENDAR, StartRouting.screenFor(day, StartScreen.CALENDAR))
    }

    @Test
    fun `일정 알림 — 달력 탭과 날짜를 함께 넘기면 달력으로 연다`() {
        val alarm = LaunchTarget(dateKey = "2026-12-03", tab = StartRouting.TAB_CALENDAR)
        for (saved in StartScreen.entries) {
            assertEquals(StartScreen.CALENDAR, StartRouting.screenFor(alarm, saved))
        }
    }

    @Test
    fun `달력 탭만 지정해도 시작 화면 설정을 무시한다`() {
        val calendarTab = LaunchTarget(tab = StartRouting.TAB_CALENDAR)
        assertTrue(calendarTab.hasDestination)
        assertEquals(StartScreen.CALENDAR, StartRouting.screenFor(calendarTab, StartScreen.LIST))
    }

    @Test
    fun `목록 탭을 지정하면 시작 화면이 달력이어도 목록을 연다`() {
        val listTab = LaunchTarget(tab = StartRouting.TAB_LIST)
        assertTrue(listTab.hasDestination)
        assertEquals(StartScreen.LIST, StartRouting.screenFor(listTab, StartScreen.CALENDAR))
    }

    @Test
    fun `날짜만 넘겨도 달력 목적지로 본다`() {
        // 탭 값이 빠진 옛 위젯·알림 인텐트도 날짜만 있으면 달력으로 연다.
        val dateOnly = LaunchTarget(dateKey = "2026-12-31")
        assertTrue(dateOnly.hasDestination)
        assertEquals(StartScreen.CALENDAR, StartRouting.screenFor(dateOnly, StartScreen.LIST))
    }

    @Test
    fun `빈 문자열 날짜는 목적지로 치지 않는다`() {
        val blankDate = LaunchTarget(dateKey = "")
        assertFalse(blankDate.hasDestination)
        assertEquals(StartScreen.LIST, StartRouting.screenFor(blankDate, StartScreen.LIST))
        assertEquals(StartScreen.CALENDAR, StartRouting.screenFor(blankDate, StartScreen.CALENDAR))
    }

    @Test
    fun `런처 액션 표시는 목적지 유무에 영향을 주지 않는다`() {
        assertEquals(StartRouting.ACTION_MAIN, "android.intent.action.MAIN")
        val launcherWithDate = LaunchTarget(dateKey = "2026-12-05", mainAction = true)
        assertTrue(launcherWithDate.hasDestination)
        assertEquals(StartScreen.CALENDAR, StartRouting.screenFor(launcherWithDate, StartScreen.LIST))
    }

    // ------------------------------ 4. 위젯 `+` — 새 일정 (v1.2.8) ------------------------------

    @Test
    fun `위젯 + 는 시작 화면이 무엇이든 새 일정 시트를 연다`() {
        // `+` 는 탭·날짜를 넘기지 않으므로 목적지가 없다 — 뒤 화면은 시작 화면 설정 그대로다.
        val plus = LaunchTarget(addNow = true)
        assertFalse(plus.hasDestination)
        assertTrue(StartRouting.opensAddSheet(plus))
        for (saved in StartScreen.entries) {
            assertEquals("시작 화면 $saved", saved, StartRouting.screenFor(plus, saved))
            assertTrue("시작 화면 $saved 에서도 시트가 열린다", StartRouting.opensAddSheet(plus))
        }
    }

    @Test
    fun `새 일정 시트 날짜는 인텐트의 날짜, 없으면 오늘`() {
        assertEquals("2026-12-05", StartRouting.addSheetDate(LaunchTarget(addNow = true), "2026-12-05"))
        assertEquals(
            "2026-12-31",
            StartRouting.addSheetDate(LaunchTarget(addNow = true, dateKey = "2026-12-31"), "2026-12-05"),
        )
        // 날짜 형식이 아닌 값은 무시하고 오늘로 연다(위젯 extras 는 믿지 않는다).
        assertEquals("2026-12-05", StartRouting.addSheetDate(LaunchTarget(addNow = true, dateKey = "2026-13-40"), "2026-12-05"))
        assertEquals("2026-12-05", StartRouting.addSheetDate(LaunchTarget(addNow = true, dateKey = ""), "2026-12-05"))
        assertEquals("2026-12-05", StartRouting.addSheetDate(LaunchTarget(addNow = true, dateKey = "오늘"), "2026-12-05"))
    }

    @Test
    fun `날짜 칸이나 일반 실행은 새 일정 시트를 열지 않는다`() {
        // v1.1.5·v1.2.6 의 진입이 그대로인지 — 시트는 `+` 인텐트에서만 열린다.
        assertFalse(StartRouting.opensAddSheet(LaunchTarget.PLAIN))
        assertFalse(StartRouting.opensAddSheet(LaunchTarget(dateKey = "2026-12-05", tab = StartRouting.TAB_CALENDAR)))
        assertFalse(StartRouting.opensAddSheet(LaunchTarget(tab = StartRouting.TAB_LIST)))
    }

    @Test
    fun `위젯 + 는 날짜를 함께 넘겨도 그 날짜의 시트로 연다`() {
        // 앞으로 `+` 가 날짜를 들고 오더라도 같은 규칙으로 열린다(달력 목적지 + 시트).
        val plus = LaunchTarget(addNow = true, dateKey = "2026-12-24", tab = StartRouting.TAB_CALENDAR)
        assertTrue(plus.hasDestination)
        assertTrue(StartRouting.opensAddSheet(plus))
        assertEquals(StartScreen.CALENDAR, StartRouting.screenFor(plus, StartScreen.LIST))
        assertEquals("2026-12-24", StartRouting.addSheetDate(plus, "2026-12-05"))
    }
}
