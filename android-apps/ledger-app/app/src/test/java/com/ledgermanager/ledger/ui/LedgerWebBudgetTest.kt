package com.ledgermanager.ledger.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.15 (가계부 v2.37) — 새 기능 세 가지가 웹 자산·앱 다리 양쪽에 제대로 붙어 있는지 고정한다.
 *
 *  1. **💰 예산 진행률** — 설정 › 결산 설정에 `setBudget` 칸, 결산 탭에 `budgetCard`, 계산은 `budgetPlan`.
 *     예산은 `meta.budget` 하나로 저장되어 JSON 백업·클라우드 동기화가 그대로 따라온다.
 *  2. **🔍 내역 검색** — `entrySearch` 칸과 `filterEntriesBySearch`.
 *  3. **📊 CSV 내보내기** — `export-csv` 단추, `ledgerCsv`, 앱은 `LedgerAndroid.saveCsv` 로 다운로드 폴더에 저장.
 *
 * 순수 계산 자체는 `tools/test-web-logic.mjs`(Node)와 `BackupFileTest`(JVM)가 숫자로 검사하고,
 * 여기서는 화면·다리 연결이 빠지지 않았는지만 본다. 실기기 없이 소스를 직접 읽는다.
 */
class LedgerWebBudgetTest {

    private fun find(relative: String): File {
        val candidates = listOf(File("src/main/$relative"), File("app/src/main/$relative"))
        return candidates.firstOrNull { it.exists() }
            ?: throw AssertionError("파일을 찾지 못했습니다: $candidates")
    }

    private fun text(relative: String): String = find(relative).readText()

    private fun projectFile(relative: String): File {
        val candidates = listOf(File(relative), File("../$relative"))
        return candidates.firstOrNull { it.exists() }
            ?: throw AssertionError("파일을 찾지 못했습니다: $candidates")
    }

    private val html: String by lazy { text("assets/www/index.html") }
    private val main: String by lazy { text("java/com/ledgermanager/ledger/MainActivity.kt") }

    /** 작은따옴표·큰따옴표가 섞인 코드 조각을 그대로 찾기 위한 도우미. */
    private fun has(fragment: String): Boolean = html.contains(fragment)

    /* ---------------- 1. 예산 ---------------- */

    @Test
    fun `예산 계산 함수와 테스트 구간이 있다`() {
        assertTrue("budgetPlan 이 없습니다", has("function budgetPlan("))
        assertTrue("순수 로직 구간 표시가 없습니다", has("@test-pure:start"))
        assertTrue("순수 로직 구간 끝 표시가 없습니다", has("@test-pure:end"))
        // Node 테스트(tools/test-web-logic.mjs)가 이 표시 사이를 그대로 읽는다.
        assertTrue("Node 테스트 하네스가 있습니다", projectFile("tools/test-web-logic.mjs").exists())
    }

    @Test
    fun `예산은 meta 한 곳에 저장된다`() {
        assertTrue("defaultMeta 에 budget 기본값", has("budget: 0"))
        assertTrue(
            "normalizeData 가 백업의 budget 을 읽는다",
            has("d.meta.budget = Math.max(0, Math.round(Number(m.budget) || 0))")
        )
        assertTrue(
            "설정 제출이 budget 을 저장한다",
            has("state.data.meta.budget = Math.max(0, parseAmount(bEl.value))")
        )
    }

    @Test
    fun `설정 화면에 예산 입력칸이 있고 결산 탭에 카드가 있다`() {
        assertTrue("setBudget 입력칸", has("id=\"setBudget\""))
        assertTrue("결산 탭 예산 카드", has("function budgetCardHtml("))
        assertTrue("예산 카드가 요약 화면에 붙어 있다", has("heroHtml(c) + budgetCardHtml(c)"))
        assertTrue("카드에서 설정을 연다", has("data-action=\"budget-edit\""))
        assertTrue("budget-edit 처리", has("case 'budget-edit': openModal('settings'); break;"))
        assertTrue("비우면 끄는 규칙 안내", has("비우거나 0 이면 예산 안내를 갑니다"))
    }

    @Test
    fun `하루 권장 지출은 남은 날로 나눈다`() {
        assertTrue("dailyAllowance 계산", has("dailyAllowance: daily"))
        assertTrue("오늘 …까지 쓸 수 있어요 문구", has("까지 쓸 수 있어요</div>"))
        assertFalse("예산을 수입으로 나누는 계산을 쓰지 않는다", has("budget / c.income"))
    }

    /** 제미나이(@gemini) 2026-12-16 제안 문구를 그대로 쓴다 — 나중에 바꾸면 여기서 드러난다. */
    @Test
    fun `제미나이 제안 문구를 따른다`() {
        assertTrue("① 예산의 …% 사용", has("'예산의 ' + plan.pct + '% 사용'"))
        assertTrue("② 남은 금액", has("'<span>남은 금액 <b>'"))
        assertTrue("③ 예산 초과!", has("'예산 초과!'"))
        assertTrue("초과 금액은 만 원 단위로", has("' 초과)</span>'"))
        assertTrue("짧은 금액 표기 함수", has("function manWonShort("))
    }

    /* ---------------- 2. 검색 ---------------- */

    @Test
    fun `내역 탭에 검색칸이 있다`() {
        assertTrue("entrySearch 입력칸", has("id=\"entrySearch\""))
        assertTrue("검색어 지우기 단추", has("data-action=\"entry-search-clear\""))
        assertTrue("검색 필터 호출", has("filterEntriesBySearch(list, searchQ"))
        assertTrue(
            "입력 이벤트로 목록 다시 그리기",
            has("state.entrySearch = String(t.value == null ? '' : t.value)")
        )
    }

    /* ---------------- 3. CSV ---------------- */

    @Test
    fun `CSV 내보내기 단추와 파일 만들기`() {
        assertTrue("export-csv 단추", has("data-action=\"export-csv\""))
        assertTrue("export-csv 처리", has("case 'export-csv': exportCsv(); break;"))
        assertTrue("CSV 만들기", has("ledgerCsv(rows, csvContext())"))
        assertTrue("엑셀용 BOM", has("'\\uFEFF' + csvJoin(rows)"))
        assertTrue("파일 이름", has("'가계부-내역-' + compactDate(ymd(new Date())) + '.csv'"))
    }

    @Test
    fun `앱은 CSV 를 다운로드 폴더에 text csv 로 저장한다`() {
        assertTrue("웹이 saveCsv 를 부른다", has("LedgerAndroid.saveCsv(fileName, csvTextAll)"))
        assertTrue("다리 메서드", main.contains("fun saveCsv(name: String?, content: String?)"))
        assertTrue(
            "MIME 은 확장자로",
            main.contains("saveToDownloads(safeName, content, BackupFile.mimeFor(safeName))")
        )
        assertTrue("CSV 기본 이름", main.contains("BackupFile.FALLBACK_CSV"))
        // 예전 JSON 저장도 같은 길을 쓴다(중복 코드 없음).
        assertTrue("JSON 도 같은 저장 길", main.contains("saveTextFile(name, content, BackupFile.FALLBACK_JSON)"))
    }
}
