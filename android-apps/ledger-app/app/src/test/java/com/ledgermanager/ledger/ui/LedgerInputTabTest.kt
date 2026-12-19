package com.ledgermanager.ledger.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.16 (가계부 v2.38) — 김진현 님 요청(`id 246`)으로 **기록 입력란을 내역 화면에서 떼어 냈다**.
 *
 *  · 하단 탭: 결산 · 내역 · **기록** · 고정 · 구독 · 할부 (6개)
 *  · 입력 폼(`#entryForm`)은 `data-view="input"` 섹션에만 있고, 내역 탭에는 목록·검색·필터만 남는다.
 *  · 위젯(＋ 빠른 기록) 진입·달력의 `이 날짜로 기록 추가`·카드 알림 붙여넣기는 모두 기록 탭으로 모인다.
 *  · 저장·수정(내역 줄 → 수정 모달)·삭제·정기 결제 흐름은 그대로다.
 *
 * 실기기·에뮬레이터 없이 소스를 직접 읽어 확인하고, 실제 화면 동작은 저장소 밖 jsdom 검증(17건)으로 확인했다.
 */
class LedgerInputTabTest {

    private fun find(relative: String): File {
        val candidates = listOf(File("src/main/$relative"), File("app/src/main/$relative"))
        return candidates.firstOrNull { it.exists() }
            ?: throw AssertionError("파일을 찾지 못했습니다: $candidates")
    }

    private val html: String by lazy { find("assets/www/index.html").readText() }

    /** 앞 문자열이 뒤 문자열보다 먼저 나오는지 — 섹션 경계를 확인할 때 쓴다. */
    private fun order(vararg needles: String) {
        var last = -1
        needles.forEach { n ->
            val at = html.indexOf(n)
            assertTrue("'$n' 를 찾지 못했습니다", at >= 0)
            assertTrue("'$n' 의 순서가 어긋났습니다", at > last)
            last = at
        }
    }

    @Test
    fun `하단 탭에 기록 탭이 내역 다음에 있다`() {
        // v1.0.21(웹 v2.44) — 가운데 ＋ 기록 버튼은 파란 강조용 class="tab-add" 가 붙는다
        order("""<button data-tab="entries" class="on">""", """<button data-tab="input" class="tab-add">""", """<button data-tab="fixed">""")
        assertTrue("기록 탭 이름", html.contains("<span class=\"short\">기록</span>"))
        // 탭 세는 법: data-tab 버튼 6개
        val tabs = Regex("""<button data-tab="[a-z]+""").findAll(html).count()
        assertTrue("data-tab 버튼이 6개여야 합니다: $tabs", tabs == 6)
    }

    @Test
    fun `입력 폼은 기록 탭 섹션 안에만 있다`() {
        order("""data-view="entries"""", """data-view="input"""", """id="entryForm"""", """data-view="fixed"""")
        // 내역 섹션 첫머리부터 기록 섹션 시작 전까지 사이에 entryForm 이 없어야 한다.
        val entriesStart = html.indexOf("""data-view="entries"""")
        val inputStart = html.indexOf("""data-view="input"""")
        val formAt = html.indexOf("""id="entryForm"""")
        assertTrue("내역 섹션 안에 입력 폼이 남아 있습니다", formAt > inputStart)
        assertTrue("기록 섹션이 내역 섹션보다 뒤에 있어야 합니다", inputStart > entriesStart)
    }

    @Test
    fun `내역 탭에는 목록·검색·필터만 남는다`() {
        val entriesBlock = html.substring(html.indexOf("""data-view="entries""""), html.indexOf("""data-view="input""""))
        assertFalse("내역 탭에 금액칸이 남아 있습니다", entriesBlock.contains("id=\"entryAmount\""))
        assertFalse("내역 탭에 저장 버튼이 남아 있습니다", entriesBlock.contains("id=\"entrySubmit\""))
        assertTrue("검색칸은 그대로", entriesBlock.contains("id=\"entrySearch\""))
        assertTrue("결제수단 필터는 그대로", entriesBlock.contains("id=\"filterMethod\""))
        assertTrue("날짜별 내역 호스트는 그대로", entriesBlock.contains("id=\"entryList\""))
    }

    @Test
    fun `위젯과 달력과 붙여넣기가 모두 기록 탭으로 모인다`() {
        // 위젯 진입(빠른 기록) — 예전 '내역 › 목록' 대신 기록 탭
        assertTrue("빠른 기록 딥링크가 기록 탭을 연다", html.contains("return { tab:'input', quick:true };"))
        assertTrue("__openQuickEntry 가 기록 탭으로", html.contains("setTab('input');"))
        // id 248 — 달력·목록에서 바로 적는 빠른 기록 시트
        assertTrue("달력 → 그 날짜로 시트", html.contains("openQuickEntrySheet(state.calDay);"))
        assertTrue("＋ 기록 단추", html.contains("data-action=\"quick-entry\""))
        assertTrue("＋ 기록 처리", html.contains("case 'quick-entry': openQuickEntrySheet(); break;"))
        // 카드 알림 붙여넣기 뒤 폼이 있는 탭으로
        assertTrue("붙여넣기 → 기록 탭", html.contains("setTab('input');   /* v2.38 — 붙여넣기로 채운 칸은 기록 탭에 있다 */"))
    }

    @Test
    fun `시작 화면 설정에서 기록 탭을 고를 수 있다`() {
        assertTrue("START_TABS 에 기록", html.contains("{ key:'input',   label:'기록',   icon:'＋' }"))
        // 시작 탭 정리 함수는 소문자만 남기므로 'input' 이 그대로 통과한다.
        assertTrue("startTabIds 가 START_TABS 순서를 쓴다", html.contains("function startTabIds(){"))
    }

    @Test
    fun `저장·수정·삭제·정기 결제 흐름은 그대로다`() {
        assertTrue("저장 처리", html.contains("function submitEntry(e){"))
        assertTrue("저장 후 폼 초기화", html.contains("resetEntryForm(true);"))
        assertTrue("저장 후 화면 다시 그리기", html.contains("renderAll();"))
        assertTrue("수정 모달(내역 줄)", html.contains("data-action=\"edit-entry\""))
        assertTrue("삭제", html.contains("case 'delete-entry':"))
        assertTrue("고정지출·구독·할부 탭", html.contains("""data-view="fixed"""") && html.contains("""data-view="subs"""") && html.contains("""data-view="inst""""))
    }


    /** id 248 — 입력 폼 하나를 기록 탭과 시트가 나눠 쓴다(중복 폼 없음). */
    @Test
    fun `빠른 기록 시트가 같은 입력 폼을 옮겨 쓴다`() {
        assertTrue("기록 탭 폼 자리", html.contains("id=\"inputFormHost\""))
        assertTrue("시트 폼 자리", html.contains("id=\"quickEntryHost\""))
        assertTrue("시트로 옮기기", html.contains("function mountQuickEntryForm(){"))
        assertTrue("제자리로 돌리기", html.contains("function unmountQuickEntryForm(){"))
        assertTrue("시트 열기", html.contains("function openQuickEntrySheet(dateYmd){"))
        assertTrue("모달 종류", html.contains("m.type === 'quickEntry'"))
        // 모달을 다시 그려도 폼이 사라지지 않도록, 그리기 전에 먼저 제자리로 돌린다.
        assertTrue("renderModal 첫머리에서 복귀", html.contains("    unmountQuickEntryForm();\n    if (!state.modal) {"))
        // 시트에서 저장하면 시트를 닫아 목록을 바로 보여 준다.
        assertTrue("저장 후 시트 닫기", html.contains("if (fromQuickSheet) closeModal();"))
        // 폼은 하나 — 내역 탭에도 기록 탭에도 중복 정의가 없다.
        assertEquals("entryForm 은 하나", 1, Regex("id=\"entryForm\"").findAll(html).count())
    }

    @Test
    fun `빈 목록 안내가 기록 탭을 가리킨다`() {
        assertTrue("안내 문구", html.contains("기록 탭에서 새 내역을 적을 수 있습니다."))
        assertFalse("옛 안내 문구", html.contains("위 입력칸에서 바로 추가할 수 있습니다."))
    }
}
