package com.couplediary.ourtwo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * 앱에 넣은 웹앱 자산이 기준본(`deliverables/couple-diary/`)과 같은지 확인한다.
 * 웹앱 파일을 고치면 assets 로 다시 복사해야 한다는 것을 빌드 단계에서 잡아 준다.
 */
class WebAssetsTest {

    private fun root(): File {
        val candidates = listOf(
            File("src/main/assets"),
            File("app/src/main/assets"),
            File("../app/src/main/assets"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: throw AssertionError("assets 폴더를 찾지 못했어요: " + File(".").absolutePath)
    }

    private fun webAppDir(): File? {
        val candidates = listOf(
            File("../../couple-diary"),
            File("../couple-diary"),
            File("../../../couple-diary"),
            File("../../../../couple-diary"),
            File("/workspace/deliverables/couple-diary"),
            File("/workspace/repos/couple-diary"),
        )
        return candidates.firstOrNull { File(it, "index.html").isFile }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    @Test
    fun `웹앱 파일이 assets 에 있다`() {
        val assets = root()
        for (name in listOf("index.html", "manifest.webmanifest", "sw.js", "icons/icon-192.png")) {
            assertTrue("assets/www/$name 가 필요해요", File(assets, "www/$name").isFile)
        }
        assertTrue("assets/www/fonts/pretendard-variable.css 가 필요해요", File(assets, "www/fonts/pretendard-variable.css").isFile)
        assertTrue("assets/android/bridge.js 가 필요해요", File(assets, "android/bridge.js").isFile)
    }

    /**
     * 앱은 웹앱 **v1.1.22** 을 그대로 담는다 — D-day 카드+다가오는 기념일 좌우 2열 나란히 · 달력 한 달 전체가 폰 한 화면에 · 범례 한 줄.
     *
     * 기준본(`repos/couple-diary/index.html`)은 웹앱 작업이 **동시에** 고칠 수 있으므로,
     * 기준본이 아직 v1.1.22 을 선언할 때만 바이트 동일을 요구한다. 기준본이 다음 버전으로 넘어갔으면
     * 내장본은 **고정된 v1.1.22 해시**와 같은지만 본다(그때는 웹앱을 다시 복사하고 앱 버전을 올리는 별도 작업).
     */
    @Test
    fun `index_html 은 v1_1_22 기준본과 같은 파일이다`() {
        val mine = File(root(), "www/index.html")
        val hash = sha256(mine)
        val baseline = webAppDir()
        val baselineHtml = baseline?.let { File(it, "index.html") }?.takeIf { it.isFile }
        val baselineIsSame = baselineHtml != null &&
            baselineHtml.readText().contains("var APP_VERSION = '1.1.22'")
        if (baselineIsSame) {
            assertEquals(
                "index.html 이 기준본과 다릅니다 — 웹앱 파일을 assets/www 로 다시 복사해 주세요",
                sha256(baselineHtml!!),
                hash,
            )
        } else {
            assertEquals(
                "내장 웹앱은 v1.1.22 그대로여야 합니다(기준본이 다음 버전으로 넘어갔습니다)",
                "5e04365807d9589bc16624ee6b2e3a836c19b4c28dbf1eb649f96012f357506a",
                hash,
            )
        }
    }

    /** 서비스 워커의 캐시 이름이 내장 웹앱 버전과 같아야 새 화면으로 갱신된다. */
    @Test
    fun `sw_js 는 v1_1_22 캐시본이다`() {
        val mine = File(root(), "www/sw.js")
        val js = mine.readText()
        assertTrue("캐시 이름", js.contains("'couple-diary-v1.1.22'"))
        assertFalse("옛 캐시 이름", js.contains("'couple-diary-v1.1.21'"))
        assertTrue("font CSS 미리 받기", js.contains("'./fonts/pretendard-variable.css'"))
        val baseline = webAppDir()
        val baselineSw = baseline?.let { File(it, "sw.js") }?.takeIf { it.isFile }
        if (baselineSw != null) {
            assertEquals(
                "sw.js 가 기준본과 다릅니다 — 웹앱 파일을 assets/www 로 다시 복사해 주세요",
                sha256(baselineSw),
                sha256(mine),
            )
        }
    }

    @Test
    fun `웹앱의 5개 탭과 사진 선택기가 그대로다`() {
        val html = File(root(), "www/index.html").readText()
        for (tab in listOf("일정", "할일", "리뷰", "사진", "메모")) {
            assertTrue("탭 이름 $tab", html.contains(tab))
        }
        assertTrue("멀티 사진 선택", html.contains("id=\"photoFile\""))
        assertTrue("사진·영상 선택", html.contains("accept=\"image/*,video/*\""))
        assertTrue("여러 장", html.contains("multiple"))
        assertTrue("전체 검색", html.contains("id=\"globalSearch\""))
    }

    @Test
    fun `웹앱은 v1_1_15 D-day 시작일 포함까지 담은 기준본이다`() {
        val html = File(root(), "www/index.html").readText()
        assertTrue("내장 서버", html.contains("https://ltksbnrgvqwjfqdrcmjf.supabase.co"))
        assertTrue("couple_state 테이블", html.contains("couple_state"))
        assertTrue("Auth 세션 저장 키", html.contains("jinhyun.couple.auth.v1"))
        assertTrue("버전 표시", html.contains("var APP_VERSION = '1.1.22'") && html.contains("우리 둘 v' + esc(C.APP_VERSION)"))
        assertTrue("기기 ID 저장 키", html.contains("jinhyun.couple.device.v1"))
        assertTrue("마지막 변경 요약", html.contains("lastUpdate"))
        assertTrue("변경 요약 이름", html.contains("changeSummary"))
        assertTrue("FCM 푸시 함수", html.contains("/functions/v1/send-fcm-push"))
        assertTrue("하트 저장(hearts)", html.contains("state.hearts"))
        assertTrue("D-day 최소 하트", html.contains("dday"))
        assertTrue("머리 한 줄(오늘 버튼)", html.contains("[오늘"))
        // v1.1.0 에서 없어진 것 — 남아 있으면 옛 초대 흐름과 충돌한다
        assertFalse("초대 해시가 남아 있습니다", html.contains("#join="))
        assertFalse("옛 방 테이블이 남아 있습니다", html.contains("couple_rooms"))
        assertFalse("옛 서버 설정 입력이 남아 있습니다", html.contains("settings.supabase"))
        // v1.1.5 — 사진 한 장 = Drive fileId 하나 · 쿠키 없는 썸네일 경로 · PC 현재 탭 OAuth
        assertTrue("fileId 중복 제거", html.contains("function dedupePhotos"))
        assertTrue("Bearer 이미지 로더", html.contains("async function imageUrl"))
        assertTrue("서명 썸네일", html.contains("thumbnailLink"))
        assertTrue("서명 썸네일 실패 시 원본", html.contains("alt=media"))
        assertTrue("현재 탭 OAuth", html.contains("startRedirect("))
        // v1.1.6 — 설정의 중복 ‘💑 사람 · 담당’ 카드를 화면에서 뺐지만 데이터·연동은 그대로다
        assertFalse("설정의 사람 카드가 남아 있습니다", html.contains("id=\"peopleCard\""))
        assertFalse("담당 관리 바로가기가 남아 있습니다", html.contains("manage-people"))
        assertTrue("아이들 설정 카드는 유지", html.contains("id=\"kidsCard\""))
        assertTrue("사람 데이터 정규화 유지", html.contains("function normalizePeople"))
        // v1.1.10 — 사진 탭의 동영상(video/*)·GIF(image/gif) 지원
        assertTrue("동영상 썸네일 재생 배지", html.contains("class=\"ph-play\""))
        assertTrue("동영상 길이 표기", html.contains("function fmtDur"))
        assertTrue("라이트박스 video 요소", html.contains("id=\"lbVideo\""))
        assertTrue("동영상 blob 로더", html.contains("async function mediaUrl"))
        assertTrue("동영상 썸네일 전용", html.contains("thumbOnly"))
        assertTrue("GIF 원본 유지", html.contains("isGifFile"))
        assertTrue("동영상 용량 상한", html.contains("VIDEO_LIMIT"))
        assertTrue("blob 정리", html.contains("releaseLbVideo"))
        // v1.1.11 — 업로드 30개 제한 해제·소수 동시 큐·Drive 다중 페이지·점진 렌더·폴더/끌어다 놓기
        assertFalse("업로드 30개 상한이 남아 있습니다", html.contains("arr.slice(0, 30)"))
        assertTrue("동시 업로드 2개 큐", html.contains("UPLOAD_CONCURRENCY = 2"))
        assertTrue("대량 업로드 묶음 실행", html.contains("async function runUploadBatch"))
        assertTrue("실패 재시도", html.contains("data-act=\"retry-uploads\""))
        assertTrue("목록 pageSize 1000", html.contains("PHOTO_PAGE_SIZE = 1000"))
        assertTrue("nextPageToken 끝까지", html.contains("seen[nextTok]"))
        assertTrue("120장씩 점진 렌더", html.contains("var PHOTO_CHUNK = 120"))
        assertTrue("더 보기", html.contains("photo-more"))
        assertTrue("화면 밖 카드 생략", html.contains("content-visibility:auto"))
        assertTrue("폴더째 올리기", html.contains("id=\"photoFolderInput\"") && html.contains("webkitdirectory"))
        assertTrue("끌어다 놓기", html.contains("id=\"photoDrop\""))
        assertTrue("폴더 재귀 탐색", html.contains("webkitGetAsEntry") && html.contains("async function collectDropEntry"))
        assertFalse("옛 5페이지 제한이 남아 있습니다", html.contains("i < 5; i += 1"))
        // v1.1.12 — 사진 날짜(EXIF → 파일 이름 → 올린 날) · 월별 폴더 · 날짜별 섹션
        assertTrue("EXIF 촬영일", html.contains("imageMediaMetadata(time,width,height)"))
        assertTrue("날짜 결정 함수", html.contains("function photoDateInfo"))
        assertTrue("EXIF 파서", html.contains("function photoExifDay"))
        assertTrue("파일 이름 날짜", html.contains("function photoNameDay"))
        assertTrue("날짜 출처 저장", html.contains("dateSrc"))
        assertTrue("월별 폴더 카드", html.contains("class=\"photo-month\""))
        assertTrue("월 폴더 열기", html.contains("data-act=\"open-month\""))
        assertTrue("날짜별 섹션", html.contains("function photoDayHeadHtml") && html.contains("class=\"photo-day\""))
        assertTrue("보기 전환", html.contains("id=\"photoViewSeg\"") && html.contains("data-act=\"photo-view\""))
        assertTrue("돌아가기", html.contains("data-act=\"photo-month-back\""))
        assertTrue("월 단위 필터", html.contains("function photoMonthItems"))
        assertTrue("라이트박스 날짜 출처", html.contains("function photoDateLabel"))
        assertFalse("월별 폴더 보기가 기본 아님", html.contains("photoView: 'day'"))
        // v1.1.14 — 뒤로가기 한 겹씩: 라이트박스 → 창 → 사진 탭의 열린 달 폴더
        assertTrue("뒤로가기 한 겹 함수", html.contains("function backStep"))
        assertTrue("달 폴더를 닫는 분기", html.contains("ui.photoMonth = '';"))
        assertTrue("앱 진입점", html.contains("window.__coupleBackStep"))
        assertTrue("앱(WebView) 판별", html.contains("function backNative"))
        assertTrue("브라우저 history 표시", html.contains("history.pushState({ coupleBack: 1 }"))
        assertTrue("popstate 처리", html.contains("addEventListener('popstate'"))
        assertTrue("닫을 것 확인", html.contains("function backCanStep"))
        // v1.1.14 — 백업·복원 미리보기/자동 사본/되돌리기 · 초성·월별 검색 · 텍스트·CSV · 오프라인 띠 · 시인성
        assertTrue("초성 검색", html.contains("function choseong"))
        assertTrue("초성 낱말 맞춤", html.contains("choFlat.indexOf(t) >= 0"))
        assertTrue("검색 월 목록", html.contains("function searchMonths"))
        assertTrue("검색 월 필터", html.contains("function itemInMonth") && html.contains("id=\"searchMonth\""))
        assertTrue("불러오기 미리보기", html.contains("function openImportPreview") && html.contains("class=\"imp-table\""))
        assertTrue("복원 방식 선택", html.contains("name=\"impMode\"") && html.contains("data-act=\"import-apply\""))
        assertTrue("복원 전 자동 사본", html.contains("function takeSnapshot") && html.contains("function undoRestore") && html.contains("data-act=\"undo-restore\""))
        assertTrue("비우기 전 자동 사본", html.contains("takeSnapshot('전부 비우기 전')"))
        assertTrue("백업 권유 띠", html.contains("id=\"backupNudge\"") && html.contains("data-act=\"backup-snooze\""))
        assertTrue("백업 시각 기록", html.contains("jinhyun.couple.backup.v1") && html.contains("function recordBackupDone"))
        assertTrue("텍스트 내보내기", html.contains("function exportText") && html.contains("data-act=\"export-text\""))
        assertTrue("사진 목록 CSV", html.contains("function exportPhotoCsv") && html.contains("data-act=\"export-csv\""))
        assertTrue("CSV 따옴표 처리", html.contains("function csvCell"))
        assertTrue("오프라인 안내 띠", html.contains("id=\"syncBanner\"") && html.contains("function renderSyncBanner") && html.contains("data-act=\"sync-retry\""))
        assertTrue("오프라인 재시도 예약", html.contains("retryPushTimer = setTimeout(function () { push(); }, 8000)"))
        assertTrue("보조 글자색 대비 상향", html.contains("--muted:#76666d"))
        assertTrue("터치 영역 확대", html.contains("@media(pointer:coarse)"))
        // v1.1.15 — D-day 시작일 포함: 시작일 당일 D+1(1일째), 100일 = 시작일 + 99일 · 그날 당일 D-DAY(D-0 제거)
        assertTrue("시작일 포함 셈 함수", html.contains("function sinceCount"))
        assertTrue("시작일을 1일째로", html.contains("시작일을 1일째"))
        assertTrue("그날부터 선택지", html.contains("그날부터 (1일째부터)"))
        assertTrue("그날 당일은 D-DAY", html.contains("info.days > 0 ? 'D-' : (info.days < 0 ? 'D+' : '')"))
        assertTrue("sinceCount 를 코어에 내보냄", html.contains("sinceCount: sinceCount"))
        // v1.1.15 — 윤년 2월 29일 매년 반복은 그해 마지막 날(위젯과 같은 규칙)
        assertTrue("윤년 2월 29일 보정", html.contains("Math.min(d.getDate(), last)"))
        // v1.1.16 — 실시간 WebSocket 재연결 한도 제거(상한 60초 지수 백오프) · online 즉시 재연결
        assertTrue("재연결 간격 상한 60초", html.contains("WS_RETRY_MAX = 60000"))
        assertTrue("백오프 계산", html.contains("Math.min(WS_RETRY_MAX, WS_RETRY_BASE * Math.pow(2, Math.min(attempt - 1, 10)))"))
        assertFalse("재연결 6회 한도가 남아 있습니다", html.contains("attempt > 6"))
        assertTrue("재연결 한도 없음 주석", html.contains("재연결 횟수 제한을 두지 않는다"))
        assertTrue("online 즉시 재연결", html.contains("function reconnectWsIfClosed") && html.contains("window.addEventListener('online'"))
        // v1.1.17 — 1차 정렬 다듬기: 좌우 16px 기준선 · 카드 패딩 16/20px · 탭바 라벨 11px · 이모지 고정폭 .em
        assertTrue("본문 좌우 16px 기준선(v1.1.22 위 여백 6px)", html.contains(".app-main{max-width:1080px;margin:0 auto;padding:6px 16px"))
        assertTrue("이모지 고정폭 span", html.contains(".em{display:inline-block;width:1.3em;min-width:1.3em;text-align:center;line-height:1;font-style:normal;flex:none}"))
        assertTrue("이모지 헬퍼", html.contains("function emIcon(e)") && html.contains("function emLabel(e, label)"))
        assertTrue("탭바 라벨 11px", html.contains("border-radius:14px;font-size:11px;font-weight:700;color:var(--muted)"))
        // v1.1.18 — 백업 권유 한 달(30일)에 1번: 기준 30일 · 미루기 30일 · 버튼/토스트 30일 뒤
        assertTrue("백업 권유 30일 기준", html.contains("meta.sig !== sig && days >= 30"))
        assertFalse("3일 기준이 남아 있지 않다", html.contains("days >= 3)"))
        assertTrue("미루기 30일 버튼", html.contains("data-act=\"backup-snooze\">30일 뒤</button>"))
        assertTrue("미루기 30일 기한", html.contains("Date.now() + 30 * 86400000"))
        assertTrue("미루기 30일 토스트", html.contains("30일 뒤에 다시 알려 드릴게요"))
        assertFalse("3일 뒤 문구가 남아 있지 않다", html.contains("3일 뒤"))
        // v1.1.19 — 뒤로가기 2번 종료 가드: 첫 뒤로가기 토스트 · 2초 armed · 가드 히스토리 · 열린 창만 닫기
        assertTrue("종료 가드 2초", html.contains("EXIT_GUARD_MS = 2000"))
        assertTrue("첫 뒤로가기 종료 안내", html.contains("EXIT_GUARD_TOAST = '한 번 더 뒤로가기를 누르면 종료됩니다'"))
        assertTrue("가드 히스토리 표시", html.contains("history.pushState({ __backExitGuard: 1 }, '')"))
        assertTrue("가드 상태 검사 노출", html.contains("backState: function ()"))
        // v1.1.20 — 위시리스트 필터 칩(전체 · 가고 싶어요 · 다녀왔어요) 아래 여백 16px
        assertTrue("위시 필터 칩 아래 여백 14px", html.contains("#wishChips{margin-bottom:14px}"))
        assertTrue("위시 필터 칩 세 가지", html.contains("['all', '전체'], ['want', '가고 싶어요'], ['visited', '다녀왔어요']"))
        // v1.1.21 — Pretendard Variable 자체 호스팅 · 자동 D-day 기념일 제안 · SVG 탭바 · 토스트 위치
        assertTrue("Pretendard CSS 링크", html.contains("<link rel=\"stylesheet\" href=\"./fonts/pretendard-variable.css\">"))
        assertTrue("자동 기념일 기준 찾기", html.contains("function annivAnchor(ddays)"))
        assertTrue("자동 기념일 제안 계산", html.contains("function annivSuggestions(ddays, todayK)"))
        assertTrue("자동 기념일 제안 카드", html.contains("id=\"annivSuggest\"") && html.contains("data-act=\"add-anniv\""))
        assertTrue("빈 상태 사귄 날 추가", html.contains("data-act=\"add-saju\"") && html.contains("100일 · 200일 · 1주년을 자동으로 제안"))
        assertTrue("기념일 코어 노출", html.contains("annivSuggestions: annivSuggestions"))
        assertTrue("SVG 탭바 심볼", listOf("i-tab-cal", "i-tab-todo", "i-tab-review", "i-tab-photos", "i-tab-memo").all { html.contains("<symbol id=\"$it\"") })
        assertFalse("이모지 탭바가 남아 있지 않다", html.contains("<span class=\"tb-ic\">📅</span>"))
        assertFalse("이모지 grayscale 필터가 남아 있지 않다", html.contains("filter:grayscale(.55)"))
        assertTrue("SVG 탭 활성/비활성 굵기", html.contains(".tabbar button .tb-ic svg{width:23px;height:23px;stroke-width:1.75") && html.contains(".tabbar button.on .tb-ic svg{stroke-width:2.15}"))
        assertTrue("토스트 막대 높이 실측", html.contains("window.innerHeight - tr.top") && html.contains("querySelector('.modal:not([hidden]) .modal-foot')"))
        assertTrue("토스트 폭 제한", html.contains("max-width:min(340px,calc(100vw - 48px))"))
        // v1.1.22 — D-day 카드+다가오는 기념일 좌우 2열 나란히 · 달력 한 달 전체가 폰 한 화면에
        assertTrue("D-day 2열 줄 id", html.contains("id=\"ddayRow\"") && html.contains("class=\"dday-row\""))
        assertTrue("D-day 2열 그리드", html.contains(".dday-row{display:grid;grid-template-columns:minmax(0,1fr) minmax(0,1fr);gap:10px;align-items:stretch}"))
        assertTrue("D-day 왼쪽 칸(트랙+점)", html.contains("class=\"dday-main\"") && html.contains("class=\"dday-track\" id=\"ddayTrack\""))
        assertFalse("큰 D-day 추가 타일 제거", html.contains("class=\"dday-add\""))
        assertTrue("기념일 카드 2열 컴팩트 항목", html.contains("class=\"an-l1\"") && html.contains("class=\"an-sub\""))
        assertTrue("제안 없음(single)·안내(is-guide) 상태 전환", html.contains("'dday-row' + (box.hidden ? ' single' : '') + (guide ? ' is-guide' : '')"))
        assertTrue("달력 분류 줄 패딩 제거", html.contains(".cal-card .cat-row{padding:0;border-top:0}"))
        assertTrue("달력 칸 최소 높이 44px", html.contains(".cal-cell{min-height:max(44px,calc(var(--ltop) + var(--lcount) * (var(--lrow) + var(--lgap)) + 10px))}"))
        assertTrue("범례 한 줄 nowrap", html.contains(".cal-legend{display:flex;flex-wrap:nowrap;overflow-x:auto"))
        assertTrue("PC 2열(제안 280~400px)", html.contains(".dday-row{grid-template-columns:minmax(0,1fr) minmax(280px,400px);gap:14px}"))
    }

    @Test
    fun `웹앱은 v1_1_21 Pretendard Variable 자체 호스팅을 담는다`() {
        val assets = root()
        val css = File(assets, "www/fonts/pretendard-variable.css")
        assertTrue("fonts/pretendard-variable.css 가 필요해요", css.isFile)
        val cssText = css.readText()
        assertTrue("@font-face 92개", Regex("@font-face").findAll(cssText).count() == 92)
        assertTrue("Variable 굵기", cssText.contains("font-weight: 45 920"))
        assertTrue("font-display swap", cssText.contains("font-display: swap"))
        assertTrue("unicode-range 조각", cssText.contains("unicode-range:"))
        assertTrue("OFL 라이선스", File(assets, "www/fonts/OFL.txt").isFile)
        val woffs = File(assets, "www/fonts").listFiles { f -> f.name.startsWith("PretendardVariable.subset.") && f.name.endsWith(".woff2") } ?: emptyArray()
        assertEquals("woff2 92조각", 92, woffs.size)
        var bad = 0
        for (w in woffs) {
            val head = ByteArray(4)
            w.inputStream().use { it.read(head) }
            if (String(head, Charsets.ISO_8859_1) != "wOF2") bad += 1
        }
        assertEquals("모든 조각이 wOF2", 0, bad)
    }

    @Test
    fun `웹앱은 24색 분류 팔레트를 갖고 예전 hex 를 그대로 읽는다`() {
        val html = File(root(), "www/index.html").readText()
        // v1.1.7 — 일정수첩 v1.30·일정관리 v1.2.12·DesktopCalendar v1.0.21 과 같은 24색 ID.
        assertTrue("팔레트 표", html.contains("var CAT_PALETTE = ["))
        assertTrue("첫 색 blue", html.contains("{ id: 'blue',"))
        assertTrue("마지막 색 gray", html.contains("{ id: 'gray',"))
        assertTrue("장미 rose", html.contains("{ id: 'rose',"))
        // 저장값은 ID, 예전 hex 는 그대로 보존.
        assertTrue("색 정규화", html.contains("function safeCatColor"))
        assertTrue("해석", html.contains("function resolveColor"))
        // 기본 분류 5색이 24색 ID 로 바뀌었다.
        assertTrue("데이트 rose", html.contains("color: 'rose'"))
        assertTrue("아이들 amber", html.contains("color: 'amber'"))
    }

    @Test
    fun `핀치 줌을 막지 않는다`() {
        val html = File(root(), "www/index.html").readText()
        val head = html.take(4000)
        assertFalse("user-scalable=no 를 쓰면 안 됩니다", head.contains("user-scalable=no"))
        assertFalse("maximum-scale=1 을 쓰면 안 됩니다", head.contains("maximum-scale=1"))
    }

    @Test
    fun `브리지는 앱 기능을 모두 건다`() {
        val js = File(root(), "android/bridge.js").readText()
        assertTrue("네이티브 다리 감지", js.contains("window.CoupleAndroid"))
        assertTrue("Google 연결 가로채기", js.contains("drive.connect = function"))
        assertTrue("사진 저장", js.contains("downloadDriveFile"))
        assertTrue("뒤로 가기", js.contains("__handleCoupleBack"))
        assertTrue("웹 버전 카드", js.contains("data-couple-act"))
        assertTrue("토큰 주입", js.contains("App.test.setToken"))
        assertTrue("위젯 자료 밀기", js.contains("pushWidgetState"))
        assertTrue("위젯 요청", js.contains("onWidgetRequest"))
    }
}
