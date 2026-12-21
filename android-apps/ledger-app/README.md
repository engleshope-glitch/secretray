# 가계부 (Android)

`repos/ledger/index.html`(가계부 v2.46)을 앱 안에 그대로 담고, 안드로이드에서만 되는 것들을 네이티브로 붙인 앱입니다.

| 항목 | 값 |
| --- | --- |
| 패키지 | `com.ledgermanager.ledger` |
| 라벨 | 가계부 |
| 버전 | 1.0.23 (versionCode 24) |
| minSdk / targetSdk | 26 / 35 |
| 서명 | 범용 키스토어 `keystore/ledger-manager.jks` · `CN=Ledger Manager, O=Ledger Manager, C=KR` (인증서 SHA-256 `f7a4ecae…911e6994`) |
| 산출물 | `app-release.apk` |

## 무엇이 들어 있나

1. **가계부 본체** — `app/src/main/assets/www/index.html`(v2.46, `repos/ledger/index.html` = 배포본과 바이트 동일)과 자체 호스팅 폰트 `assets/www/fonts/`(Pretendard Variable, CSS + woff2 92조각). 앱은 이 파일을 `https://appassets.androidplatform.net/` 로 가로채서 연다. **v1.0.21** — 웹의 화면 테마(자동/라이트/다크)가 바뀌면 `LedgerAndroid.setTheme('dark'|'light')` 를 불러 상태바·내비게이션 바 아이콘과 배경(`#F2F4F6` / `#0F1115`)을 함께 맞춘다. **v1.0.22** — 웹 v2.45의 토큰 만료(`재로그인 필요`)·오프라인(`오프라인 대기`) 상태 구분을 그대로 담는다. **v1.0.23** — 웹 v2.46의 구독·고정지출 카드 중복 건너뛰기를 그대로 담는다.
   - https 출처라 `localStorage`·클립보드·Supabase 통신이 PC 브라우저와 같게 동작한다.
   - `SUPABASE_URL`·`SUPABASE_ANON_KEY`(publishable), 테이블 `ledger_state`, RPC `ingest_card_notification`,
     `ledger_inbox` 폴링·`ledger_webhook_tokens` 토큰 등 **모두 원본 index.html 코드에서 그대로 확인해 맞췄다**.
2. **홈 화면 위젯 `빠른 기록(+)`** — 아이콘형 1×1. 지출·예산 숫자는 넣지 않는다(확정 사양).
   누르면 `EXTRA_OPEN_QUICK_ENTRY=true` 로 앱이 열리고 금액 입력칸에 포커스된다.
   백그라운드에 있다가 위젯으로 다시 들어와도(`onNewIntent`) 열린 창을 모두 닫고 빠른 기록으로 간다(v1.0.4, `window.__openQuickEntry()`).
   **시작 화면 설정(v1.0.5)** 과 상관없이 위젯 진입은 늘 `내역 › 빠른 기록` — 콜드 스타트는 `?quick=1` 로 첫 화면부터 연다(`QuickEntry.launchUrl`).
   **위젯 스타일**(v1.0.2 기능, v1.0.9 부터 `⚙ 설정 › ☁️ 클라우드 동기화` 바로 아래 `🎨 위젯 설정` 메뉴에서 진입) — 배경 투명도(0/50/100%) · 배경 테마(시스템/라이트/다크) ·
   글자/아이콘 색(자동/흰색/검정) + 미리보기. 메모·할일·일정 위젯과 같은 바탕색을 쓴다.
3. **카드 결제 알림 자동 입력** — `NotificationListenerService` 로 카드사 앱 알림을 읽어
   결제(승인)만 골라 Supabase `ingest_card_notification` RPC 로 보낸다. MacroDroid 불필요.
   - 한국 카드사 문구 파서(현대·삼성·롯데·신한·KB국민·하나·우리·NH농협·BC·카카오뱅크/페이·토스·네이버페이·삼성월렛)
   - 취소·거절·입금·광고 제외, 같은 날짜·금액 3분 중복 1건만
   - 오프라인/로그인 만료 시 기기에 쌓아 두고 WorkManager 로 재전송
   - 설정: 알림 접근 권한 상태·바로가기, 자동 입력 ON/OFF, 최근 인식/기록 로그
4. **APK 전용 화면 두 개** — 웹앱 설정 › `☁️ 클라우드 동기화` 바로 아래 **`🎨 위젯 설정`** 카드 → `WidgetStyleActivity`, 그 아래 **`🌐 웹 버전`** 카드(v1.0.10 — `🌐 웹 버전으로 열기`=기본 브라우저, `주소 복사`), 그리고 `⚡ 카드 알림 자동 입력` 카드 › `⚙ 알림 권한 · 자동 입력 설정` → `SettingsActivity`(v1.0.8 에서 완전히 분리)
   - `WidgetStyleActivity`/`WidgetStyleScreen`: 배경 투명도·테마·글자/아이콘 색 + 미리보기, 고르면 즉시 저장·위젯 다시 그리기
   - 카드 알림 자동 입력 스위치, 알림 접근 권한, 최근 기록, **PC용 링크 복사/공유**
   - 웹 설정 카드의 `고급 · 개발용 도구`(접힘)에 SQL 복사·파서 테스트
   - **뒤로가기**: `MainActivity` 가 `window.__handleLedgerBack()` 을 먼저 호출해 열린 모달/시트를 한 단계씩 닫는다(v1.0.3).
5. **백업** — 웹앱의 `JSON으로 내보내기` 가 브라우저 다운로드 대신 **다운로드 폴더에 파일로 저장**된다(브리지).
   `JSON 가져오기` 는 안드로이드 파일 선택기로 동작한다.

## 소스 구조

```
app/src/main/
  assets/www/index.html            가계부 v2.46 (⚙ 설정 › 클라우드 동기화 아래 🎨 위젯 설정 → 🌐 웹 버전 + 앱 브리지)
  assets/www/sw.js·manifest.webmanifest·icon*.png·apple-touch-icon.png   웹 배포본과 같은 PWA 자산(v2.46)
  assets/www/fonts/                Pretendard Variable 자체 호스팅 (pretendard-variable.css + woff2 92조각 + OFL.txt)
  assets/www/quotes.json           빈 시세 파일(앱은 배포본 시세를 쓴다)
  res/drawable-*dpi/ic_launcher_foreground.png·ic_launcher_monochrome.png   v1.0.5 플랫 런처 아이콘(tools/make_launcher_icon.py)
  java/com/ledgermanager/ledger/
    MainActivity.kt                WebView 호스트 · 자산 가로채기 · LedgerAndroid 브리지 · 위젯 진입
    SettingsActivity.kt            APK 전용 설정(Compose)
    ui/SettingsScreen.kt           설정 화면(Scaffold + WindowInsets.safeDrawing, imePadding 중복 없음)
    ui/InsetsPolicy.kt             아래쪽 인셋(내비게이션 바·키보드)을 한 번만 적용하는 규칙 (v1.0.1)
    core/WidgetStyle.kt            위젯 색 계산(투명도·테마·글자색, 순수 코틀린 · 단위 테스트 21건) (v1.0.2)
    core/BackupFile.kt             다운로드 폴더 저장 이름·MIME 규칙(순수 코틀린 · 단위 테스트 10건) (v1.0.15)
    core/QuickEntry.kt             위젯 → 빠른 기록 규칙 · 콜드 스타트 주소(?quick=1) (v1.0.5)
    widget/WallpaperContrast.kt    투명(0%) 위젯의 배경화면 밝기 판단 (v1.0.2)
    card/CardAlert.kt              알림 → 결제 해석(순수 코틀린, 웹앱과 같은 규칙) + 중복 판정
    card/CardNotificationListenerService.kt  알림 수신·필터·대기열·로그
    card/CardGateway.kt            로그인 연장 · 토큰 확보 · RPC 전송 · 재시도
    card/SupabaseClient.kt         REST 호출(웹앱과 같은 표/함수)
    card/HttpClient.kt             HttpURLConnection 래퍼(예외를 결과로)
    data/CardPrefs.kt              세션·토큰·대기열·로그·위젯 스타일 저장
    data/AuthSession.kt            웹앱 localStorage 로그인 정보 호환
    work/CardDrainWorker.kt        네트워크 복구 시 대기열 재전송
    widget/QuickEntryWidgetProvider.kt  아이콘형 위젯 — 스타일 적용
```

## 빌드

```sh
cd deliverables/ledger-app
./build.sh :app:testDebugUnitTest     # 단위 테스트
./build.sh :app:lintDebug             # lint (오류 0)
./build.sh :app:assembleRelease       # 서명된 release APK
node tools/test-web-logic.mjs         # 웹 순수 로직 테스트(47건, Node 18+)
cp app/build/outputs/apk/release/app-release.apk app-release.apk
```

`build.sh` 는 캐시된 툴체인(`/workspace/.toolchain`, Gradle 홈 `/workspace/tmp/gradle-home`)을 쓰고
`--no-daemon --max-workers=1` 로 돈다. 서명 정보는 `keystore.properties`(저장소 밖) **또는** 환경 변수
`LEDGER_KEYSTORE_FILE`·`LEDGER_KEYSTORE_PASSWORD`·`LEDGER_KEYSTORE_ALIAS` 로 준다(비밀번호를 파일에 남기지 않을 때, v1.0.15).

## 변경 이력

- **v1.0.23** — 가계부 v2.46 반영(**구독·고정지출 카드 중복 건너뛰기**): 활성 구독(`data.subs`)·고정지출(`data.fixed`)과 같은 결산 주기·같은 금액·같은 이름/별칭/키워드의 카드 결제 알림은 내역(`entries`)에 넣지 않고 건너뛴다(결산 자동 합산과의 중복 집계 방지). 한/영 별칭(넷플릭스↔netflix 등) 내장, 구독·고정지출 모달에 `카드 알림 매칭 키워드 (쉼표 구분)`(`matchKeywords`) 입력칸 추가, `applyCardInboxRows`·붙여넣기·파서 테스트에 `구독·고정지출 중복으로 건너뜀` 표시. `repos/ledger` v2.46 `index.html`·`sw.js`(`ledger-v2.46`)를 자산에 바이트 동일로 복사. 네이티브 변경 없음 · 테스트 137건(신규 1) · lint 오류 0. `docs/변경사항-v1.0.23.md` · `docs/테스트-결과-v1.0.23.md`
- **v1.0.22** — 가계부 v2.45 반영(**토큰 만료·오프라인 상태 구분**): 클라우드 동기화 실패가 로그인 토큰 만료·갱신 실패(`res.auth === true` 또는 HTTP 401·403)이면 `SYNC_LABEL.auth` **`재로그인 필요`** 경고 배지로 표시하고 실시간 재연결 루프를 멈추며(`stopRealtime()`), 실제 네트워크 끊김이나 일시적 서버 오류만 **`오프라인 대기`**로 남긴다. `지금 동기화`가 토큰 만료로 실패하면 `로그인이 만료됐어요 · 설정에서 다시 로그인해 주세요` 토스트, 설정 카드 안내 문구도 재로그인 안내로 바뀐다. `repos/ledger` v2.45 `index.html`·`sw.js`(`ledger-v2.45`)를 자산에 바이트 동일로 복사. 네이티브 변경 없음 · 테스트 136건(신규 1) · lint 오류 0. `docs/변경사항-v1.0.22.md` · `docs/테스트-결과-v1.0.22.md`
- **v1.0.21** — 가계부 v2.44 반영(**Pretendard 자체 호스팅 · 화면 테마 자동/라이트/다크 · 대비 보정 · ＋ 기록 강조**): `fonts/pretendard-variable.css`+woff2 92조각을 번들에 넣어 오프라인에서도 Pretendard Variable 로 그리고(자산 가로채기에 `woff2 → font/woff2` 이미 있음), 설정 › 🎨 화면 테마에서 자동/라이트/다크를 고르면 `localStorage` 유지·`meta theme-color` 교체. 네이티브: `LedgerAndroid.setTheme('dark'|'light')` 브리지 → `isAppearanceLightStatusBars/NavigationBars`·`root/webView` 배경(`app_bg_dark #0F1115`)을 웹 테마에 맞춘다. 라이트 `--muted #576270`·`--line #E5E8EB`, 다크 `--muted #9AA4B2`(모두 4.5:1 이상), 하단 탭바 가운데 `＋ 기록` 파란 강조 버튼(모바일 원형·데스크톱 알약). `repos/ledger` v2.44 자산을 바이트 동일로 복사(이전 v2.43 뒤로가기 가드 포함). 테스트 135건 · lint 오류 0. `docs/변경사항-v1.0.21.md` · `docs/테스트-결과-v1.0.21.md`
- **v1.0.20** — 가계부 v2.42 반영(**1차 정렬 다듬기**): 좌우 기준선 16px 통일(헤더·본문·시트·데스크톱 탭바), 카드 패딩 16px(820px 이상 20px), `.card-h` 가운데 정렬, 간격 스케일(4·8·12·16), 달력 셀 금액 10.5px(370px 이하 10px·데스크톱 11px), `.icon-btn.xs` 40px, 라이트 `--muted #6B7684` 대비 개선. 기능·저장 스키마 변경 없음. `repos/ledger/index.html`·`sw.js`(`ledger-v2.42`)를 자산에 바이트 동일로 복사. 네이티브 변경 없음 · 테스트 134건(신규 1) · lint 오류 0. `docs/변경사항-v1.0.20.md` · `docs/테스트-결과-v1.0.20.md`
- **v1.0.19** — 가계부 v2.41 반영(**실시간 WebSocket 동기화**): 로그인하면 Supabase Realtime(`wss://…/realtime/v1/websocket`, `phx_join` + `postgres_changes` `user_id` 필터)에 붙어 다른 기기의 `ledger_state` 변경을 즉시 pull, `updated_at` 에코 무시(깜빡임 없음), 저장 디바운스 800→300ms, 끊기면 지수 백오프(상한 60초) 재연결, `online` 이벤트 시 즉시 재연결, 실시간 중 폴링 90초 백업, 설정 카드에 실시간 연결 상태 표시. `repos/ledger/index.html`·`sw.js`(`ledger-v2.41`)를 자산에 바이트 동일로 복사. 네이티브 변경 없음 · 테스트 133건(신규 1) · lint 오류 0. `docs/변경사항-v1.0.19.md` · `docs/테스트-결과-v1.0.19.md`
- **v1.0.18** — 카드 자동 등록 수정: ① **Android 11+ 패키지 가시성 `<queries>`** — `getApplicationInfo` 가 실패해 알림을 보낸 앱의 한국어 라벨(카드사·월렛·메시지)을 읽지 못하던 문제 수정(삼성월렛 등 패키지 이름만으로 남던 앱이 필터에 걸리지 않던 것 포함). ② **알림 본문 extras 합치기** — 잘린 `EXTRA_TEXT` 대신 `EXTRA_BIG_TEXT`·`EXTRA_TEXT_LINES`·`EXTRA_SUMMARY_TEXT` 를 합쳐 전체 문구로 파싱. ③ **파서 보강(네이티브+웹 동일)** — 삼성월렛 `₩19,800` 금액, `일시불`·`할부`만 적힌 알림, KB Pay·하나Pay·신한 SOL 앱 이름, 승인번호 숫자 제거, `이용내역` 안내 제외. ④ **Android 13+ 제한된 설정 안내** — 설정 화면에 앱 정보(제한된 설정 허용) 버튼·리스너 상세 설정 바로가기·서비스 연결 상태·마지막 알림 수신 시각 표시. ⑤ 웹앱에 `⚡ 새 결제 지금 확인` 버튼 추가. 테스트 264건(debug 132 + release 132, +26) · 웹 카드 파서 9건(신규) · 웹 순수 로직 47건 · lint 오류 0. `docs/변경사항-v1.0.18.md` · `docs/테스트-결과-v1.0.18.md`
- **v1.0.17** — 가계부 v2.39 반영(요청 id 254·255): ① **구독·고정지출은 결제일 당일부터 적용** — 날짜가 지난 뒤가 아니라 결제일 `당일`부터 달력(결산주기·월간)의 하루 금액·그날 내역·합계에 들어갑니다(`due <= 오늘`). 판정을 순수 함수 `recurringAppliedBy(date, today)` 하나로 모으고 달력 도래 필터(`onlyDueBy`)와 내역 목록의 `due` 표시가 같은 함수를 쓰도록 정리했습니다. 결산 탭은 주기 전체 예정분까지 더하는 기존 규칙 그대로. ② **내역 확인은 달력이 기본** — 앱을 열면 내역 탭이 달력 보기로 열리고 `목록 | 달력` 으로 목록 전환 가능(다음에 열면 다시 달력). 달력 안내 문구도 `결제일 당일부터 표시돼요` 로 다듬었습니다. 테스트 238건(+10) · 웹 순수 로직 47건(+6) · 화면 검증 4건(신규) · lint 오류 0. `docs/변경사항-v1.0.17.md` · `docs/테스트-결과-v1.0.17.md`
- **v1.0.16** — 가계부 v2.38 반영(요청 id 246·248): **입력란을 기록 탭으로 분리** — 하단 탭이 `결산 · 내역 · ＋기록 · 고정 · 구독 · 할부` 6개가 되고, 내역 탭은 기간·목록/달력·검색·필터만 남습니다. **내역·달력에서 바로 기록** — 내역 탭의 `＋ 기록` 단추가 빠른 기록 시트를 열고(금액칸 포커스), 달력의 `＋ 이 날짜로 기록 추가` 는 고른 날짜가 채워진 시트를 엽니다. 저장하면 시트가 닫히고 목록에 바로 반영되며, 시트를 닫아도 적던 값이 남습니다. 폼은 **하나**(`#entryForm`)를 시트로 옮겨 담았다 되돌리는 방식이라 저장·수정·삭제·할부·카드 붙여넣기 흐름이 그대로 동작합니다. 설정 › 시작 화면에 `기록` 추가, 위젯·`?quick=1` 도 기록 탭. 테스트 228건(+16) · 화면 검증 23건 · lint 오류 0. `docs/변경사항-v1.0.16.md` · `docs/테스트-결과-v1.0.16.md`
- **v1.0.15** — 가계부 v2.37 반영: 세 가지를 한 번에. ① **💰 예산 진행률** — `⚙ 설정 › 🎯 결산 설정` 의 `이번 결산 예산` 으로 결산 기간 지출 예산을 정하면 결산 탭에 `예산의 62% 사용 (남은 금액 76만 원)` 카드, **하루 권장 지출**(`오늘 9.5만 원까지 쓸 수 있어요` = 남은 예산 ÷ 남은 날), 페이스 안내, 초과 시 `예산 초과! (약 29만 원 초과)` 가 빨간 카드로 섭니다(문구는 제미나이 제안). ② **🔍 내역 검색** — 내역 탭 목록 위 검색칸이 메모·분류·결제수단·계좌·금액(`12,500`)·날짜(`12.16`)·구매성격을 훑고, 지금 고른 필터 위에 한 번 더 겁니다. ③ **📊 CSV 내보내기** — `설정 › 백업` 에서 내역 전체를 엑셀용 CSV(UTF-8 BOM·CRLF·수식 인젝션 방지)로 저장(앱은 다운로드 폴더, `LedgerAndroid.saveCsv`). 저장 키는 `meta.budget` 하나만 늘어 예전 데이터·백업·동기화와 호환. **네이티브**: `saveCsv` 다리 · `core/BackupFile.kt`(파일 이름·MIME 순수 함수) · 런처 아이콘 벡터 복원(인수인계 소스에 PNG 가 없어 빌드가 실패하던 것) · 서명 정보를 환경 변수로도 받기. 테스트 212건(+36) · 웹 로직 41건(신규) · lint 오류 0. `docs/변경사항-v1.0.15.md` · `docs/테스트-결과-v1.0.15.md`
- **v1.0.14** — 가계부 v2.36 반영: 두 요청을 한 번에. ② **달력에 필터**(분류 · 결제수단 · 유형(전체·지출·수입·이체·구독·고정지출·할부)) — 달력 칸 금액·합계·날짜별 내역이 함께 걸러지고 `전체 보기 ✕` 로 해제. ① **카드별·계좌별로 내역을 볼 때 구독·고정지출·할부 회차가 목록에서 빠져 금액이 어긋나던 문제** 수정(제보: "이번달 현대카드 지출내역을 확인하는데 구독내역들이 싹 다 빠져있어서 금액이 이상해"). 카드·계좌·분류로 걸러 볼 때 그 결제수단의 정기 결제를 같은 목록에 `고정지출`/`구독`/`할부 3/12` 배지로 넣고 합계에도 반영(결제일 미도래는 `예정`), 계좌 카드에 `정기 예정 내역` 목록과 `내역 보기`(계좌 필터)를 추가했다. 할부는 회차 금액으로만 한 번 잡아 원금과 겹치지 않는다. 네이티브 변경 없음(웹 자산 + 버전 두 줄). `docs/변경사항-v1.0.14.md`
- **v1.0.13** — 가계부 v2.34 반영: **금액 입력칸이 숫자 자판**(`inputmode="numeric"`)으로 열리고, 숫자 자판에 없는 `+ − × ÷` 와 `결과` 버튼을 금액칸 아래에 넣었다. 2단 그리드 안의 금액칸은 한 줄 전체로 옮겨 320px 에서도 버튼 폭 53px. 네이티브 변경 없음. `docs/변경사항-v1.0.13.md`
- **v1.0.12** — 가계부 v2.33 반영: **달력 칸 하루 금액 표기**를 10만원 미만은 `15,000`처럼 전체 금액(천 단위 콤마), 10만원 이상은 `10만`·`15.2만`으로 바꿨다. 부호(−/+)·색 규칙 그대로, 320px 폭에서도 잘리지 않는다(실측). 웹 자산·서명은 그대로, 버전 두 줄만 올렸다. `docs/변경사항-v1.0.12.md`
- **v1.0.11** — 가계부 v2.31 반영: 내역 줄의 **`할부 1/2`** 배지만 커 보이던 문제 수정 — 원인이던 CSS 클래스 이름 충돌(할부 카드 `.inst` ↔ 배지 `.badge.inst`)을 없애 할부 카드를 **`.inst-card`** 로 옮기고, 배지 크기는 `.badge` 한 곳에서만 정한다(`padding:3px 8px` · `10.5px` · `999px` · `700` · `line-height:1.45` → 높이 21.22px). `충동구매`·`할부 2개월`·`할부 1/2`·`고정`·`구독` 이 모두 같은 크기. 네이티브 변경 없음(웹 자산 + 버전 두 줄). `docs/변경사항-v1.0.11.md`
- **v1.0.10** — 가계부 v2.30 반영: `⚙ 설정` 에 **`🌐 웹 버전`** 카드 추가(`🎨 위젯 설정` 바로 아래 · 앱 전용). **`🌐 웹 버전으로 열기`** 는 기기 기본 브라우저(`Intent.ACTION_VIEW`)로 `https://engleshope-glitch.github.io/ledger/` 를 열고, **`주소 복사`** 는 클립보드에 넣고 `웹 주소를 복사했어요` 토스트를 띄운다(브리지 `openWebVersion()`·`copyWebLink()`). `docs/변경사항-v1.0.10.md`
- **v1.0.9** — 가계부 v2.29 반영: `⚙ 설정` 의 **`🎨 위젯 설정` 카드를 맨 위에서 `☁️ 클라우드 동기화` 바로 아래로 이동**(자주 쓰는 메뉴가 아니라는 요청). 카드 순서는 `🎯 결산 설정 → 🏷️ 항목 설정 → 🏠 시작 화면 → ☁️ 클라우드 동기화 → 🎨 위젯 설정 → ⚡ 카드 알림 자동 입력`. 네이티브 Kotlin·매니페스트·리소스 변경 없음(웹 자산 + 버전 두 줄). `docs/변경사항-v1.0.9.md`
- **v1.0.8** — 가계부 v2.28 반영: **`🎨 위젯 설정`을 `⚡ 카드 알림 자동 입력` 설정에서 완전히 분리**해 `⚙ 설정` 의 독립 메뉴로 만들었다(카드 전체를 누르면 바로 열림, v1.0.9 에서 클라우드 동기화 바로 아래로 이동). 카드 알림 설정 화면(`SettingsScreen`)에서는 위젯 스타일 카드를 없애고, 위젯 모양은 새 `WidgetStyleActivity`/`WidgetStyleScreen` 한 곳에서만 다룬다. `docs/변경사항-v1.0.8.md`
- **v1.0.7** — 가계부 v2.27 반영(할부 **`현재 회차`** 입력 → 시작 연월 역산·카드에 `15/18개월 · 3회 남음 · 잔액 · 완납월`, **`🔄 시세 업데이트` 무한 대기 수정** — AbortController + 5/6초 타임아웃 · 파일 폴백 · `finally` 로딩 해제 · 앱은 배포본 `quotes.json`). 네이티브 코드 변경 없음. `docs/변경사항-v1.0.7.md`
- **v1.0.6** — 가계부 v2.26 반영(헤더 로고 `.brand-mark` 파란 `₩` → **`#0CAE90` 에메랄드 + 흰 지갑·카드**, 파비콘 SVG data URI, `icon.svg`/`icon-180.png`/`icon-512.png` 교체) — 런처 아이콘과 한 그림으로 통일. 네이티브 코드 변경 없음. `docs/변경사항-v1.0.6.md`
- **v1.0.5** — 가계부 v2.25 반영(`⚙ 설정 › 🏠 시작 화면` 5탭·기본 내역, 첫 진입 탭 결정 순서, **웹에서 `⚡ 카드 알림 자동 입력` 카드 삭제**, `<title>가계부</title>`·고정 `15일` 문구 정리) + 위젯 콜드 스타트 `?quick=1` + **플랫 런처 아이콘 교체**(adaptive·monochrome, safe zone 32dp). `docs/변경사항-v1.0.5.md`
- **v1.0.4** — 가계부 v2.24 반영(`분류 변경 ▾` 통일 · 결산 › 분류별 `🏠 생활비 ▾` 시트 · `🏷️ 항목 설정` 카드 규격 · 필터/분류 변경 시 스크롤 유지) + `🎨 위젯 스타일` 독립 카드와 `openWidgetStyleSettings()` · 홈 위젯 백그라운드 재진입(`__openQuickEntry`). `docs/변경사항-v1.0.4.md`
- **v1.0.3** — 가계부 v2.23 반영(설정 `🎯 결산 설정` 간소화 · `항목 설정` 맨 위로 · 결산 탭 집중 집계 숨김 복구 · 하위 시트 ✕/뒤로가기로 이전 모달 복귀) + 카드 알림 설정 카드 단일화(`⚙ 앱 설정 열기`)·개발용 도구 접기 + 시스템 뒤로가기 연동. `docs/변경사항-v1.0.3.md`
- **v1.0.2** — 가계부 v2.22 반영(집중 집계 분류 선택 · 내역 빠른 필터 분류 선택 · 결산 기준일 선택 · 카드별 결산 분리) + `＋ 빠른 기록` 위젯 스타일(투명도·테마·글자색·미리보기). `docs/변경사항-v1.0.2.md`
- **v1.0.1** — 하단 탭 바 아래 두꺼운 흰 여백 수정(내비게이션 바 인셋 이중 적용 제거). `docs/변경사항-v1.0.1.md`
- v1.0.0 — 첫 배포

## 원본 웹앱에서 바꾼 점(범용화)

- `💕 데이트만` 필터 칩 → `💕 데이트` (v2.22 부터는 설정에서 고른 분류가 표시된다)
- `김진현님은 …` 개인화 주석 → 일반 문구
- 앱 브리지(`window.LedgerAndroid` / `window.LedgerApp`) 추가, APK 에서는 설정 카드가
  MacroDroid 대신 **앱 내장** 안내를 보여 준다(v2.25 부터 **웹에서는 이 카드 자체가 없다**).
- 그 외 기능·저장 키·동기화 스키마는 원본과 같다(기존 계정 데이터와 호환).
