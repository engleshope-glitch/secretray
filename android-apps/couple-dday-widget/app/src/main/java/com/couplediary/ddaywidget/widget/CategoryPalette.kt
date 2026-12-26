package com.couplediary.ddaywidget.widget

/**
 * 분류 색 24색 — **웹앱 `CAT_PALETTE`(v1.1.7) 와 한 글자도 다른 곳이 없는 표**.
 *
 * 일정수첩 v1.30 · 일정관리 v1.2.12 · DesktopCalendar v1.0.21 이 함께 쓰는 **같은 ID·순서·대표색**이라
 * 어느 앱에서 같은 색을 골라도 같은 이름이 오간다. 저장값은 ID(`blue`~`gray`)이고,
 * 예전 저장분의 hex(`#f4a3b6` 등)는 그대로 읽는다.
 *
 * 위젯은 이 표를 셋으로 쓴다.
 *  - [entryOf] : `couple_state` 의 `cats[].color` 가 ID 인지 확인하고 대표색을 찾는다.
 *  - [light]/[dark] : 라이트에서는 대표색, 다크에서는 **색마다 따로 정한 밝은 톤**(웹앱과 같은 값)으로 칠한다.
 *  - [ids] : 테스트가 웹앱 표와 개수·순서를 대조한다.
 */
object CategoryPalette {

    /** 한 색 — [id] 는 저장값, [label] 은 화면 이름, [light]/[dark] 는 ARGB. */
    data class Entry(val id: String, val label: String, val light: Int, val dark: Int)

    val entries: List<Entry> = listOf(
        Entry("blue", "파랑", 0xFF5A689A.toInt(), 0xFFB5BDD9.toInt()),
        Entry("green", "초록", 0xFF487A68.toInt(), 0xFFB5D9CC.toInt()),
        Entry("rose", "장미", 0xFF9A4A60.toInt(), 0xFFDEAFBC.toInt()),
        Entry("violet", "보라", 0xFF6C5A98.toInt(), 0xFFBFB5D9.toInt()),
        Entry("amber", "황토", 0xFF966E2E.toInt(), 0xFFDECCAF.toInt()),
        Entry("teal", "청록", 0xFF2C6C78.toInt(), 0xFFAFD7DE.toInt()),
        Entry("red", "빨강", 0xFFC0392B.toInt(), 0xFFDEB4AF.toInt()),
        Entry("coral", "산호", 0xFFBC563A.toInt(), 0xFFDEB9AF.toInt()),
        Entry("orange", "주황", 0xFFAC6019.toInt(), 0xFFDEC6AF.toInt()),
        Entry("yellow", "노랑", 0xFF8D7017.toInt(), 0xFFD8C897.toInt()),
        Entry("lime", "라임", 0xFF637C1F.toInt(), 0xFFC6D897.toInt()),
        Entry("mint", "민트", 0xFF2C8267.toInt(), 0xFFAFDED0.toInt()),
        Entry("forest", "숲초록", 0xFF2E7A4E.toInt(), 0xFFAFDEC3.toInt()),
        Entry("aqua", "물빛", 0xFF237E84.toInt(), 0xFFAFDCDE.toInt()),
        Entry("sky", "하늘", 0xFF3976BE.toInt(), 0xFFAFC5DE.toInt()),
        Entry("indigo", "남보라", 0xFF4A4EA8.toInt(), 0xFFAFB1DE.toInt()),
        Entry("navy", "남색", 0xFF2B3A6B.toInt(), 0xFFAFBADE.toInt()),
        Entry("purple", "자보라", 0xFF7A4AA8.toInt(), 0xFFC7AFDE.toInt()),
        Entry("plum", "자두", 0xFF8E3F86.toInt(), 0xFFDEAFDA.toInt()),
        Entry("magenta", "자홍", 0xFFA83A99.toInt(), 0xFFDEAFD8.toInt()),
        Entry("pink", "분홍", 0xFFB8437E.toInt(), 0xFFDEAFC7.toInt()),
        Entry("brown", "갈색", 0xFF8A5A34.toInt(), 0xFFDEC4AF.toInt()),
        Entry("slate", "회청", 0xFF5A667A.toInt(), 0xFFBCC4D1.toInt()),
        Entry("gray", "회색", 0xFF70747B.toInt(), 0xFFC4C6CA.toInt()),
    )

    /** 저장값 목록 — 웹앱 `CAT_PALETTE` 의 ID 순서 그대로. */
    val ids: List<String> = entries.map { it.id }

    /** ID 로 색 찾기(대소문자·앞뒤 공백은 무시). 24색 밖의 값이면 null. */
    fun entryOf(value: String?): Entry? = byId[value.orEmpty().trim().lowercase()]

    /** 24색 ID 인가 — 위젯 사본을 만들 때 hex 와 구별한다. */
    fun isId(value: String?): Boolean = entryOf(value) != null

    private val byId: Map<String, Entry> = entries.associateBy { it.id }
}
