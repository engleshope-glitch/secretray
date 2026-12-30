package com.calendarmanager.calendar.core

/**
 * 앱을 **일반 실행**(런처 아이콘)했을 때 처음 열릴 화면 — v1.1.5 · 기본값 달력(v1.2.19).
 *
 * - `목록` : 아래 탭의 `일정`(오늘·다가오는·지난 일정 목록). v1.1.4 까지의 첫 화면과 같다.
 * - `달력` : 월간 달력 탭(오늘 날짜 선택).
 *
 * **v1.2.19 — 항상 달력이 우선**: 김진현 님 요청(`#3490`) *"항상 달력이 우선이고"* 에 맞춰
 * 기본값([DEFAULT])을 `달력`으로 바꿨다. 저장된 값이 없는 기기(첫 설치·업데이트 직후)는 달력으로 연다.
 * 설정에서 `목록`을 **직접 골라 저장해 둔** 기기(저장소에 `"list"` 가 남은 경우)만 그 선택을 그대로 따른다.
 *
 * 위젯·알림처럼 인텐트에 목적지가 정해진 진입에서는 이 설정을 쓰지 않는다([StartRouting]).
 * 값은 기기 저장소(SharedPreferences `start_screen.v1`)에 [wire] 문자열로 남는다.
 */
enum class StartScreen(val label: String, val wire: String) {

    /** 일정 목록(아래 탭 `일정`). */
    LIST("목록", "list"),

    /** 월간 달력. */
    CALENDAR("달력", "calendar");

    /** 이 화면이 가리키는 탭 값 — 위젯 인텐트의 `EXTRA_TAB` 과 같은 문자열을 쓴다. */
    val tab: String
        get() = if (this == CALENDAR) StartRouting.TAB_CALENDAR else StartRouting.TAB_LIST

    companion object {
        /** v1.2.19 부터 기본값은 **달력** — 저장된 값이 없거나 알 수 없으면 달력으로 연다. */
        val DEFAULT: StartScreen = CALENDAR

        /** 저장된 문자열을 읽는다. 값이 없거나 알 수 없으면 기본값. */
        fun of(wire: String?): StartScreen =
            entries.firstOrNull { it.wire == wire?.trim() } ?: DEFAULT
    }
}

/**
 * 앱을 열 때 인텐트가 함께 들고 온 목적지.
 *
 * - [dateKey] : 위젯 날짜 칸·일정 알림이 넘기는 날짜(`yyyy-MM-dd`)
 * - [tab]     : 위젯 제목 등이 넘기는 탭(`calendar`)
 * - [mainAction] : 런처 아이콘으로 연 경우(`android.intent.action.MAIN`)인지
 * - [addNow]  : 위젯 `+` 가 넘기는 표시 — 처음 화면 위에 **새 일정 추가 시트**를 바로 연다(v1.2.8)
 *
 * 화면을 고르는 판단은 [StartRouting] 한 곳에서만 한다(단위 테스트로 검증).
 */
data class LaunchTarget(
    val dateKey: String? = null,
    val tab: String? = null,
    val mainAction: Boolean = false,
    val addNow: Boolean = false,
) {
    /** 위젯·알림이 화면을 지정했는가. */
    val hasDestination: Boolean
        get() = !dateKey.isNullOrBlank() ||
            tab == StartRouting.TAB_CALENDAR ||
            tab == StartRouting.TAB_LIST

    companion object {
        /** 목적지가 없는 일반 실행. */
        val PLAIN = LaunchTarget(mainAction = true)
    }
}

/** 인텐트 목적지와 시작 화면 설정으로 **이번에 처음 보여 줄 화면**을 고른다. */
object StartRouting {

    /** 런처 아이콘 인텐트의 액션(문자열로 두어 순수 Kotlin 테스트에서 쓴다). */
    const val ACTION_MAIN = "android.intent.action.MAIN"

    const val TAB_LIST = "list"
    const val TAB_CALENDAR = "calendar"

    /**
     * 위젯 `+`(새 일정) 표시 이름 — v1.2.8.
     *
     * MainActivity 가 이 이름으로 `EXTRA_ADD` 를 읽고 [LaunchTarget.addNow] 로 옮긴다.
     * (값은 위젯·앱이 함께 쓰는 공개 이름이라 여기 두고, 단위 테스트가 같은 문자열을 확인한다.)
     */
    const val EXTRA_ADD = "com.calendarmanager.calendar.extra.ADD"

    /**
     * - 위젯·알림이 탭이나 날짜를 지정했으면 **그 목적지**를 따른다(설정은 무시).
     * - 목적지가 없으면(런처 아이콘·목적지 없는 인텐트) 설정에 저장된 시작 화면을 따른다.
     */
    fun screenFor(target: LaunchTarget, saved: StartScreen): StartScreen = when {
        target.tab == TAB_CALENDAR -> StartScreen.CALENDAR
        target.tab == TAB_LIST -> StartScreen.LIST
        !target.dateKey.isNullOrBlank() -> StartScreen.CALENDAR
        else -> saved
    }

    /** 목적지가 없는 일반 실행인가 — 이때만 시작 화면 설정이 적용된다. */
    fun isPlainLaunch(target: LaunchTarget): Boolean = !target.hasDestination

    /**
     * 이 인텐트가 **새 일정 추가 시트**를 바로 열어야 하는가 — v1.2.8 위젯 `+`.
     *
     * 시작 화면 설정(달력/목록)과 무관하게 시트를 연다: [screenFor] 가 정한 화면 위에 시트가 겹친다.
     * (위젯 `+` 는 탭·날짜를 넘기지 않으므로, 뒤에 보이는 화면은 사용자가 고른 시작 화면 그대로다.)
     */
    fun opensAddSheet(target: LaunchTarget): Boolean = target.addNow

    /**
     * 새 일정 시트가 처음 채워 둘 날짜 — 인텐트가 날짜를 들고 왔으면 그 날, 없으면 오늘.
     * (날짜 형식이 아닌 값은 무시한다 — 위젯 extras 는 믿을 수 없다.)
     */
    fun addSheetDate(target: LaunchTarget, today: String): String =
        target.dateKey?.takeIf { Dates.parseDateKey(it) != null } ?: today
}
