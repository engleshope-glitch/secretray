package com.ledgermanager.ledger.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.17 (가계부 v2.39) — 김진현 님 요청(`id 254`·`id 255`).
 *
 *  1. **구독·고정지출은 결제일 당일부터 적용** — 날짜가 지난 뒤가 아니다.
 *     · 판정은 `recurringAppliedBy(date, today)` 한 함수(`YYYY-MM-DD` 문자열 비교, 같은 날 = true).
 *     · 달력의 도래 필터(`onlyDueBy`)와 내역 목록의 `due` 표시가 모두 이 함수를 쓴다.
 *     · 결산 탭은 주기 전체 예정분까지 더해 계산하는 기존 규칙 그대로.
 *  2. **내역 확인은 달력이 기본** — 앱을 열면 내역 탭이 달력 보기로 열리고 목록으로 전환할 수 있다.
 *
 * 실제 날짜 경계 계산은 `tools/test-web-logic.mjs`(Node)가 숫자로 검사하고,
 * 여기서는 화면·기본값 연결이 빠지지 않았는지 소스를 읽어 고정한다.
 */
class LedgerDueDateTest {

    private fun find(relative: String): File {
        val candidates = listOf(File("src/main/$relative"), File("app/src/main/$relative"))
        return candidates.firstOrNull { it.exists() }
            ?: throw AssertionError("파일을 찾지 못했습니다: $candidates")
    }

    private val html: String by lazy { find("assets/www/index.html").readText() }

    /* ---------------- 1. 결제일 당일 적용 (id 254) ---------------- */

    @Test
    fun `결제일 당일 적용 판정 함수는 같은 날을 포함한다`() {
        assertTrue("recurringAppliedBy 가 없습니다", html.contains("function recurringAppliedBy(dateYmd, todayYmd){"))
        // 같은 날 = true (<=). 날짜가 지난 뒤(<)만 적용되면 안 된다.
        assertTrue("같은 날을 포함하는 비교여야 합니다", html.contains("return !!d && !!t && d <= t;"))
        assertFalse("날짜가 지난 뒤에만 적용하는 < 비교가 남아 있습니다", html.contains("d < t;"))
        // 순수 로직 테스트 구간(@test-pure) 안에 있어야 Node 테스트가 직접 검사한다.
        val pureStart = html.indexOf("/* ===== @test-pure:start")
        val pureEnd = html.indexOf("/* ===== @test-pure:end")
        val fnAt = html.indexOf("function recurringAppliedBy(")
        assertTrue("recurringAppliedBy 가 순수 로직 구간 안에 있어야 합니다", fnAt in (pureStart + 1) until pureEnd)
    }

    @Test
    fun `달력 도래 필터와 내역 정기결제 표시가 모두 당일 적용 함수를 쓴다`() {
        assertTrue("onlyDueBy 가 recurringAppliedBy 를 씁니다",
            html.contains("return (lines || []).filter(function(it){ return recurringAppliedBy(it.date, lim); });"))
        assertTrue("내역 목록 due 도 recurringAppliedBy 를 씁니다",
            html.contains("due: recurringAppliedBy(ymd(date), todayYmd)"))
        assertFalse("내역 목록에 예전 문자열 비교가 남아 있습니다", html.contains("due: ymd(date) <= todayYmd"))
        assertTrue("결제일 당일부터라는 달력 안내",
            html.contains("고정지출·구독·할부는 결제일 당일부터 이 결산 주기 달력에 표시돼요"))
        assertTrue("월간 달력 안내도 당일부터",
            html.contains("고정지출·구독·할부는 결제일 당일부터 달력에 표시돼요"))
    }

    @Test
    fun `고정지출과 구독 모두 같은 도래 경로를 쓴다`() {
        // 달력 회차: fixed·subs 모두 calExtrasForMonth / calCycleExtras 를 거쳐 onlyDueBy 로 필터된다.
        assertTrue("월간 달력이 onlyDueBy 를 쓴다", html.contains("return onlyDueBy(out, todayYmd);"))
        assertTrue("고정지출 회차", html.contains("push('fixed', f, f.amount);"))
        assertTrue("구독 회차", html.contains("push('sub', s, s.amount);"))
        assertTrue("결산주기 고정지출 회차", html.contains("push('fixed', f, f.amount, dueDateInCycle(f.day || CYCLE_START_DAY, key));"))
        assertTrue("결산주기 구독 회차", html.contains("push('sub', sb, sb.amount, dueDateInCycle(sb.day || CYCLE_START_DAY, key));"))
    }

    /* ---------------- 2. 내역 확인은 달력 우선 (id 255) ---------------- */

    @Test
    fun `내역 탭 기본 보기는 달력이다`() {
        assertTrue("state 기본값이 달력이어야 합니다",
            html.contains("entryView: 'calendar',   /* v2.39 — 내역 확인은 달력이 기본(목록은 전환해서 본다, id 255) */"))
        assertTrue("시작 시 달력으로 열어야 합니다",
            html.contains("state.entryView = 'calendar';   /* v2.39 — 앱을 열면 내역 확인은 달력부터(id 255) */"))
        assertFalse("시작 시 목록으로 여는 옛 코드가 남아 있습니다", html.contains("state.entryView = 'list';"))
        assertFalse("state 기본값이 목록인 옛 코드가 남아 있습니다", html.contains("entryView: 'list',"))
    }

    @Test
    fun `보기 전환 단추가 달력에 활성 표시로 시작한다`() {
        val calBtn = """<button type="button" class="on" data-entry-view="calendar" aria-pressed="true">달력</button>"""
        val listBtn = """<button type="button" data-entry-view="list" aria-pressed="false">목록</button>"""
        assertTrue("달력 단추가 기본 활성", html.contains(calBtn))
        assertTrue("목록 단추는 기본 비활성", html.contains(listBtn))
        assertTrue("달력으로 전환", html.contains("setEntryView(viewBtn.getAttribute('data-entry-view'));"))
        assertTrue("목록도 계속 고를 수 있다", html.contains("var next = v === 'calendar' ? 'calendar' : 'list';"))
    }
}
