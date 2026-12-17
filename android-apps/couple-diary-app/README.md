# 💑 우리 둘 · Android 앱 (v1.1.17)

커플 다이어리 웹앱 **우리 둘 v1.1.14** 을 안드로이드 앱으로 감싸고, 홈 화면 위젯 **두 가지**(월간 달력 · D-day)와 **상대방 업데이트 실시간 푸시(FCM)** 를 더했습니다.
웹앱 파일을 **한 글자도 고치지 않고** `assets/www` 에 그대로 넣고, 앱에서만 필요한 동작을 다리(`bridge.js`)로 더합니다.

- 배포 파일: **`app-release.apk`** (서명 완료 · v2) · 같은 파일 `app-release-v1.1.17.apk`
- 패키지: `com.couplediary.ourtwo` · **versionCode 18 · versionName 1.1.17** · minSdk 26 · targetSdk 35
- 서명: v1.0.0 ~ v1.1.16 과 **같은 키** (SHA-256 `41:A4:34:51:…:5C:F0:68`) → 기존 앱 위에 덮어 설치(데이터 유지)
- 문서: [`docs/사용안내.md`](docs/사용안내.md) · [`docs/테스트-결과-v1.1.17.md`](docs/테스트-결과-v1.1.17.md) · [`docs/변경사항-v1.1.17.md`](docs/변경사항-v1.1.17.md) · [`docs/빌드-및-설치.md`](docs/빌드-및-설치.md) · [`docs/변경사항-v1.1.16.md`](docs/변경사항-v1.1.16.md) · [`docs/변경사항-v1.1.15.md`](docs/변경사항-v1.1.15.md) · [`docs/변경사항-v1.1.14.md`](docs/변경사항-v1.1.14.md) · [`docs/변경사항-v1.1.13.md`](docs/변경사항-v1.1.13.md) · [`docs/변경사항-v1.1.12.md`](docs/변경사항-v1.1.12.md) · [`docs/변경사항-v1.1.11.md`](docs/변경사항-v1.1.11.md) · [`docs/변경사항-v1.1.10.md`](docs/변경사항-v1.1.10.md) · [`docs/변경사항-v1.1.9.md`](docs/변경사항-v1.1.9.md) · [`docs/변경사항-v1.1.8.md`](docs/변경사항-v1.1.8.md) · [`docs/변경사항-v1.1.7.md`](docs/변경사항-v1.1.7.md) · [`docs/변경사항-v1.1.6.md`](docs/변경사항-v1.1.6.md) · [`docs/변경사항-v1.1.4.md`](docs/변경사항-v1.1.4.md) · [`docs/변경사항-v1.1.3.md`](docs/변경사항-v1.1.3.md)

## 웹앱과 100% 같은 화면

`app/src/main/assets/www/index.html` 은 `deliverables/couple-diary/index.html`(v1.1.12)과 바이트 단위로 같습니다
(SHA-256 `7874806b…dde92`, 442KB). 5개 탭, D-day 배너, 달력 한 줄 머리(`< 2026년 12월 > [오늘/6] ↻`)·
날짜별 🩷/❤️ 하트 카운터·다일 막대·하루 색상 칩, 통합 검색, **사진 그리드·라이트박스(Bearer 썸네일, fileId 중복 제거)**, 메모,
**👶 아이들 설정(0~5명)·담당 칩 다중 토글**, **이메일 로그인 실시간 동기화(`couple_state`)**, Google Drive 사진(한 번 연결하면 **서버가 토큰을 자동 갱신**)까지 모두 웹앱 그대로입니다.

## 홈 화면 위젯

### ① 월간 달력 위젯 (v1.1.2 신규)

| 부분 | 내용 |
| --- | --- |
| 상단 | `< 2026년 12월 > [오늘/6] + ↻` (v1.1.5 에서 **헤더 62dp·연월 24sp·오늘 상자 38×42dp·칩 28dp/12.5sp** 로 확대) — 화살표·`+`·`↻` 는 배경 없는 아이콘, `오늘` 은 투명 바탕 + 테두리 두 줄 네모 |
| 분류 칩 | `전체` + 커플 분류(커스텀 포함). 한 줄 6칸을 넘으면 **두 줄로 접힘**, 칩을 누르면 그 분류만 |
| 달력 | 오늘 파스텔 강조 · **여러 날 일정 연속 막대(가운데 정렬·말줄임 없음)** · 하루 일정 색 칩 · 날짜별 **🩷/❤️**(D-day 최소 🩷 1개, 1~3개 나란히·4개 이상 `×N`) · `+N` |
| 누르기 | 날짜 칸 → 앱의 그 날짜 · `+` → 새 일정 시트 · 연월 → 일정 탭 · `‹ ›` → 달 이동 · `[오늘]` → 이번 달 · `↻` → 서버 최신으로 |
| 모양 | 앱 ⚙ 설정 **맨 위** 🗓 위젯 카드(또는 위젯 **길게 눌러 `설정`**): 투명도 `0% 완전 투명`/`50% 반투명`/`100% 불투명` · 글자 크기 4단계 · 테마 · 글자색 + 미리보기, 누르면 바로 반영 |

### ② D-day 위젯 (v1.1.3 신규 · v1.1.4 `1×1` 초소형)

| 부분 | 내용 |
| --- | --- |
| 크기 | 4×2 기본, 키우면 4×3·4×4 → **모서리를 끌어 `1×1` 한 칸까지** |
| `1×1` | 머리·날짜·목록·여백을 숨기고 **짧은 제목 + 큰 `D-22`** 만 가운데에(폭에 맞춰 제목 5~8자·숫자 크기 역산, 90dp 미만은 이모지 숨김) |
| 머리 | `우리의 D-DAY` + `↻` |
| 큰 카드 | **📌 핀 고정한 D-day**(없으면 가장 가까운 D-day) — 이모지 · 이름 · `D-22`/`D-DAY`/`D+700` · 날짜(매년 · 바로 오늘!) |
| 목록 | 위젯을 키우면 2~3개까지 (핀 고정 → 가까운 날 → 지난 날) |
| 빈 상태 | “D-day를 추가해 보세요 💗” · 앱을 안 열었으면 “앱을 열면 우리의 D-day가 여기 보여요” · 한 칸에서는 짧은 두 줄 |
| 누르기 | 위젯 어디든 → 앱의 **`우리의 D-DAY` 자리**로 · `↻` → 서버 최신으로(두 위젯 함께) |
| 모양 | 앱 ⚙ 설정 **맨 위** 🎯 홈 화면 D-day 위젯 카드(또는 위젯 **길게 눌러 `설정`**): **표시할 D-day · 파스텔톤** · 투명도 · 글자 크기 · 테마 · 글자색 + 미리보기 (`1×1` 에서도 같은 모양) |

위젯은 WebView 를 열지 않습니다. 앱이 페이지의 `couple_state` 에서 **분류·일정·D-day·하트만** 골라 저장소에 사본으로 두고,
웹앱이 저장할 때마다 브리지가 밀어 주어 **바로** 다시 그립니다. `↻` 는 브리지가 밀어 둔 로그인 세션으로
Supabase `couple_state` 를 **읽어** 오고(토큰 만료 시 자동 갱신), 서버 값이 더 새로울 때만 덮어씁니다.

## 앱이 더한 것 (브리지)

| 기능 | 웹 브라우저 | Android 앱 |
| --- | --- | --- |
| 로그인 동기화 | 이메일·비밀번호 (Supabase Auth) | **웹앱이 그대로** — 세션은 WebView `localStorage`(`jinhyun.couple.auth.v1`) 에 유지 |
| Google 승인 | 팝업(모바일은 현재 탭 이동) | **기본 브라우저 + 앱 안 로컬 복귀 서버**(`127.0.0.1:8765`) → `Drive.setToken` |
| 사진 저장 | blob 다운로드 | 앱이 토큰으로 받아 **`Pictures/우리 둘`** 에 저장(`Drive.download` 를 브리지가 가로챔) |
| 사진 올리기 | 파일 선택기 | `ACTION_OPEN_DOCUMENT` **멀티 선택** |
| 썸네일 | Bearer 토큰으로 받기(v1.1.5) | **웹앱이 그대로** — 예전 `drive.google.com/thumbnail` 주소가 나오면 앱이 토큰으로 대신 받아 캐시(24MB, 예비 경로) |
| JSON 내보내기 | blob 다운로드 | `Download/우리 둘/*.json` |
| 뒤로 가기 | 브라우저 히스토리 | 모달·라이트박스·검색·설정을 한 단계씩 닫고, 마지막엔 두 번 눌러 종료 |
| 화면 아래 여백 | `env(safe-area-inset-bottom)` | 앱이 **`--app-bottom-inset`(CSS px)** 으로 내비게이션 바 높이를 넘겨 탭 바가 화면 끝에 붙음 |
| 기기 ID | `localStorage` `jinhyun.couple.device.v1` | **네이티브가 만든 ID 를 웹뷰가 그대로 사용**(`CoupleAndroid.deviceId()`) — 한 기기 = 한 deviceId |
| 상대 알림 | 설정 카드 안내(VS "Android 앱에서") | **FCM 실시간 푸시** — `FirebaseMessagingService` 수신, 채널 `couple_updates`, 발신 기기 제외, 탭 시 앱 열기, 설정에서 켜기/끄기 |
| 설정 | 홈 화면에 추가 | **웹 버전 열기 · 주소 복사 · Google 리디렉션 주소 복사 · 앱 버전(1.1.14) · 🔔 상대방 업데이트 알림** + 🗓/🎯 위젯 카드(맨 위) |
| 홈 화면 | — | **월간 달력 위젯 · D-day 위젯** · 위젯 **길게 눌러 `설정`** → 앱의 그 위젯 카드 |

Google 로그인은 **버튼을 눌렀을 때만** 시작합니다(앱 실행 시 자동 팝업 없음).
WebView 안에서는 구글이 `403 disallowed_useragent` 로 막기 때문에 승인 화면은 항상 외부 브라우저에서 엽니다.
자세한 준비(콘솔에 `http://127.0.0.1:8765/oauth2redirect` 등록)는 `docs/사용안내.md` 4장을 보세요.

## v1.1.17 에서 바뀐 것 (내장 웹앱 v1.1.14 · 백업·검색·내보내기·오프라인 안내)

- 내장 웹앱 **v1.1.14** (바이트 동일): JSON 백업·복원 **미리보기**(건수 비교) · 복원 방식(되돌리기/합치기) · 복원·비우기 전 **자동 사본**과 **되돌리기**, **미백업 권유 띠**, **초성·월별 검색**, **텍스트·사진 목록 CSV 내보내기**, **오프라인/동기화 오류 띠와 자동 재시도**, 보조 글자 대비·터치 영역 확대. 상세는 `../../couple-diary/변경사항-v1.1.14.md`.
- `Saving.kt`: 내보내기 확장자 `csv` → `text/csv`, `md` → `text/markdown`(둘 다 `Download/우리 둘`).
- `app/build.gradle.kts`: 서명 정보를 환경변수(`KEYSTORE_PASSWORD_COUPLE_DIARY`, `COUPLE_DIARY_STORE_FILE`, `COUPLE_DIARY_KEY_ALIAS`)에서도 읽음. `google-services.json` 은 `.gitignore` 로 차단.
- 브리지 첫 줄 버전 표기 `app v1.1.17`. 위젯·FCM·OAuth·뒤로가기 코드는 그대로입니다.

## v1.1.14 에서 바뀐 것 (내장 웹앱 v1.1.11 · 다중 선택 보강)

- 내장 웹앱 **v1.1.11** (바이트 동일): 사진 업로드 30개 상한 제거·2개씩 큐·진행 요약·실패 재시도, Drive 목록 `nextPageToken` 끝까지, 화면 120장씩 점진 렌더.
- `onShowFileChooser` 보강: accept 확장자→MIME(`MimeTypeMap`), `ACTION_OPEN_DOCUMENT`→`ACTION_GET_CONTENT` 대체, 결과는 `clipData`·`data`·`EXTRA_STREAM` 모두 읽고 중복 제거(`parsePickedUris`).
- 브리지 첫 줄 버전 표기 `app v1.1.14`. 위젯·FCM·OAuth·동영상 전체 화면 코드는 그대로입니다.

## v1.1.11 에서 더한 것 (FCM 실시간 푸시)

| 파일 | 역할 |
| --- | --- |
| `notify/UpdateMessagingService.kt` | FCM 수신 — 발신 기기/알림 꺼짐이으면 건너뛰고, 아니면 상단 알림. 새 토큰은 저장 후 서버 표에 다시 등록 |
| `notify/UpdatePush.kt` | 채널 `couple_updates` 생성, 알림 하나(같은 tag/id)로 덮어쓰기, 탭 시 앱 열기, 상태 JSON(`notifyState`) |
| `notify/PushLogic.kt` | 발신 기기 제외·문구 생성 (네트워크 없이 단위 테스트) |
| `data/FcmRegistration.kt` | `fcm_tokens` upsert(앱 시작·로그인·새 토큰·토글 켜기), 끄면 `enabled=false` |
| `Bridge.kt` / `bridge.js` | `deviceId()`·`deviceName()`·`notifyState()`·`setUpdateNotify()`·`requestNotifyPermission()` ↔ `window.CoupleNotify` |
| `res/drawable/ic_notify_update.xml` | 상태바 작은 아이콘(흰 하트) |

- **15분 주기 WorkManager 폴링은 넣지 않았습니다**(요청대로 FCM 으로 전환). `androidx.work` 의존성도 없습니다.
- `app/google-services.json`(project `our-two-c9f52`)이 있을 때만 Firebase 플러그인이 켜집니다. 파일이 없으면 빌드는 되지만 푸시는 오지 않습니다.
- 서버 준비: `../couple-diary/fcm-tokens.sql` · `../couple-diary/supabase/functions/send-fcm-push/index.ts` · `../couple-diary/푸시(FCM)-설정.md`

## v1.1.10 에서 바뀐 것 (웹앱 v1.1.7 내장 + 위젯 24색)

앱의 **위젯 색 해석**을 고치고(`CategoryPalette.kt` 신규, `WidgetSnapshot`·`WidgetColors` 수정),
브리지는 첫 줄 버전 표기(`app v1.1.10`)만 바뀌었습니다. 나머지 Kotlin·매니페스트는 v1.1.9 그대로입니다.

- **웹앱 v1.1.7 을 그대로 내장** — 분류 색이 **24색 팔레트**(ID `blue`~`gray`)가 되고, 색마다 **다크 모드 밝은 톤**을 가집니다.
  예전 hex 색은 화면·백업·서버 문서에서 한 글자도 바뀌지 않습니다(하위 호환). 상세는 `deliverables/couple-diary/변경사항-v1.1.7.md`.
- **위젯이 24색 ID 를 읽는다** — v1.1.9 의 `WidgetSnapshot.color()` 는 `#RRGGBB` 만 통과시켜
  새 저장값(`rose` 등)을 전부 기본 장미색(`#f4a3b6`)으로 바꿨습니다. 그대로 담았다면 월간 위젯의 분류 칩·막대·하루 칩이
  **모든 분류 같은 분홍**이 됩니다. 이제 ID 를 그대로 담고, `WidgetColors.categoryColor()` 가
  라이트=대표색 / 다크=그 색의 밝은 톤(웹앱 `CAT_PALETTE.dark` 와 같은 값)으로 풀어 칠합니다.
- **기본 분류 5색** — 데이트 `rose #9A4A60` · 아이들 `amber #966E2E` · 여행 `teal #2C6C78` · 기념일 `violet #6C5A98` · 기타 `slate #5A667A`.
- **예전 hex 는 v1.1.9 와 똑같이** — 라이트 그대로, 다크에서 18% 밝게. 24색 밖의 값만 기본 장미색.
- **D-day 위젯은 영향 없음** — 분류 색을 쓰지 않습니다(파스텔·심플 고정).
- v1.1.9 의 설정 정리(사람 카드 제거), v1.1.8 사진 썸네일·현재 탭 OAuth, v1.1.7 위젯 수정은 **그대로**입니다.

## v1.1.8 에서 바뀐 것 (웹앱 v1.1.5 내장)

앱 Kotlin·위젯 코드는 바뀌지 않았습니다. **versionCode 만 9 로 올려 웹앱 v1.1.5 를 담았습니다.**

- **📸 사진 카드에 실제 썸네일** — `<img src="drive.google.com/thumbnail…">` 는 Google 쿠키가 있어야 열려,
  쿠키가 없는 WebView·PWA 에서는 403(깨진 그림)이었습니다. 이제 웹앱이 **서명 썸네일(`thumbnailLink`) → `Authorization: Bearer` + `files/{id}?alt=media` → `blob:`**
  순서로 직접 받고, 실패하면 카드 안내 + 라이트박스 **다시 시도**를 보여 줍니다.
- **사진 한 장 = Drive `fileId` 하나** — 부팅·서버 병합·목록 재조회·업로드에서 중복을 접고, 기존에 쌓인 중복도 자동 정리해 서버에 반영합니다.
- **날짜 배지** — Drive 목록에서 들어온 사진도 파일 이름/만든 날짜에서 찍은 날을 채워 배지를 답니다.
- **PC·태블릿 Google 연결** — 팝업 대신 **현재 탭 리디렉션**으로 통일(승인 뒤 팝업 창에 앱이 남던 문제 수정).
- v1.1.7 위젯 수정(월간 글자색·다크 칩·`1×1` D-day `🩷`)과 👶 아이들 설정은 **그대로**입니다.

## v1.1.7 에서 고친 것

- **월간 위젯 글자색 — 원인 규명 후 재수정**: 실기기 설정은 `0% 완전 투명 · 테마 시스템 · 글자색 자동` + **라이트 모드 폰**이었습니다.
  v1.1.4 는 **색 힌트**(`HINT_SUPPORTS_DARK_TEXT` 없음 → 어두운 배경)만 봐서 흰 글자가 나왔는데, v1.1.6 은
  **대표색 하나의 상대 밝기**(≤0.25/≥0.45)를 힌트보다 먼저 봤고, 밤하늘 사진에서 양자화된 대표색이 밝게 뽑혀 '밝다'로 뒤집혔습니다.
  → 이제 **세 대표색 가중 평균 + 힌트**로 판정하고, **힌트가 없으면 어두운 배경**(v1.1.4 와 같은 결과)으로 봅니다.
  밝기 눈금도 perceived brightness(중간 회색 0.5)로 통일했습니다. (`배경화면 그림 픽셀`을 읽는 `getDrawable` 은 Android 14 부터
  특권 권한이라 쓸 수 없습니다.)
- **설정 카드 진단 한 줄**: `지금 배경화면은 어두워서 글자를 흰색으로 그립니다 · 평균 밝기 12% (배경화면 대표색·힌트)` —
  미리보기 톤도 같은 판정을 씁니다(`A.widgetEnv()` 새 브리지).
- **다크 테마 분류 칩**: 선택 안 된 칩이 `setColorFilter`(SRC_ATOP) 때문에 **불투명 흰 알약**이었습니다.
  톤은 `setColorFilter`(불투명), 알파는 **`setImageAlpha`** 로 따로 줘 **어두운 반투명 칩**(`#332835` 50%) + 밝은 글씨로.
- **`1×1` D-day 이모지**: 폭 90dp 미만이면 무조건 숨기던 규칙을 없애고, 좁은 칸은 이모지를 **제목 글자 안**에 넣어
  `🩷 사귄 날` 로 그립니다(글자 폭 em 계산 — 한글 0.9 · 띄어쓰기 0.35 · 이모지 1.1). 넓은 초소형은 종전처럼 별도 이모지.

## v1.1.6 에서 고친 것

- **월간 달력 위젯 글자색 복구**: 실기기에서 `배경 0% 완전 투명 · 테마 다크 · 글자색 자동` 인데 연월·`[오늘]`·`＋`·`↻`·
  평일 요일·평일 날짜가 **어두운 회색**으로 묻혔다(v1.1.4 는 흰색). 원인은 ① v1.1.5 `WidgetColors.isDark` 가 투명 배경에서
  **배경화면 판정을 테마보다 앞세운 것** ② 그 판정이 API 31+ 에서 `HINT_SUPPORTS_DARK_TEXT` **힌트 하나만** 봐
  별이 총총한 밤하늘 배경화면을 "밝다"고 오판한 것. → **테마를 먼저** 보고(테마 `시스템` 일 때만 배경화면), 판정은
  **대표색 상대 밝기**를 먼저(≤0.25 어두움 / ≥0.45 밝음) 어중간할 때만 힌트를 봅니다(`WidgetEnv.wallpaperIsDark`).
- **판정 코드 하나로**: `MonthWidgetProvider` 안에 복제돼 있던 `systemDark`/`wallpaperDark` 를 지우고 두 위젯 모두 `WidgetEnv` 사용.
- **글자색을 직접 고르면 카드 톤도 그 색에 맞춤** (흰 글자 → 어두운 카드) — 어떤 조합에서도 글자가 사라지지 않습니다.
- **설정 미리보기도 같은 규칙**(`previewDark`) — 미리보기와 실제 위젯의 톤이 어긋나지 않습니다.
- **`1×1` D-day 위젯은 손대지 않았습니다**(실기기에서 정상이던 외형 유지). 배경화면 IPC 도 테마 `시스템` + 투명 + 자동일 때만.

## v1.1.5 에서 고친 것

- **`1×1` D-day 위젯 “하얀 빈 네모”**: 원인은 ① D-day 카드·알약이 배경 투명도를 무시하고 흰색 불투명으로 그려짐
  ② `setColorFilter`(SRC_ATOP)가 색의 알파를 버려 반투명이 안 먹힘 ③ 글자색 `자동` 이 테마만 보고 흰 글자를 골라
  **흰 카드 위 흰 글자**가 된 것. → 카드·알약에 `setImageAlpha` 로 실제 투명도(0%면 아예 안 그림), `자동` 은
  **배경화면 밝기**를 우선해 대비색을 고르고, `심플` 카드는 테마 카드색(다크 `#2A2230`/라이트 `#FFFFFF`)을 씁니다.
- **배경 투명도가 카드·알약까지** 적용(0/50/100%) · 표기를 `0% 완전 투명`/`50% 반투명`/`100% 불투명` 으로.
- **위젯 `설정`**: 두 `appwidget-provider` 에 `android:configure` + `widgetFeatures="reconfigurable"` → 홈 화면에서
  위젯을 **길게 눌러 `설정`** 을 누르면 앱의 그 위젯 카드로 바로(새 위젯 추가 때도 같은 화면). 투명 액티비티라 깜빡임 없음.
- **앱 ⚙ 설정 맨 위**에 🗓/🎯 위젯 카드(아래쪽에 묻혀 있던 것을 올림).
- **설정 미리보기**: 투명 0%일 때 테마에 맞는 빗금(다크 → 어두운 빗금) + 카드·알약 투명도까지 겹쳐 그림.
- **월간 위젯 상단 1·2번째 줄 확대**: 헤더 48→62dp · 연월 20→24sp · 오늘 38×42dp(8/17sp) · ＋21→24dp · 칩 24→28dp(12.5sp).

## v1.1.4 에서 더한 것

- **D-day 위젯 `1×1` 초소형**: `minResize 40×40dp` 로 한 칸까지 줄이고, `WidgetDdayPlan.layout()` 이 `TINY` 로 판정하면
  머리·날짜·목록·📌·여백을 숨기고 **짧은 제목 + 큰 숫자**만 칸에 맞춰 그립니다(`tinyLabel`, 폭에서 역산한 글자 크기).
- **웹앱 v1.1.4 내장**: 👶 아이들 설정(0~5명·이름) · 담당 **칩 다중 토글** · 사람/`아이들` 필터 · 다중 배지.
- 위젯 사본 파서는 `settings.children`·`people(k1~k5)`·`who:[…]` 를 읽지 않고 넘어가 v1.1.3 데이터와 **함께 호환**됩니다.

## v1.1.3 에서 더한 것

- **D-day 위젯**: 큰 카드 1개 + (키우면) 목록 2개. 웹앱과 같은 D-day 계산(`D-N`/`D-DAY`/`D+N`, 매년 반복, `since`),
  핀 고정 우선 정렬, 특정 D-day 고정 선택, 파스텔/심플·투명도·글자 크기·테마·글자색.
- **두 위젯의 한 몸**: 앱에서 D-day·일정을 저장하면 두 위젯이 함께 다시 그려지고, `↻` 도 한 번 받아 둘 다 맞춥니다(`WidgetRefresh`).
- **하단 탭 바 밀착**: WebView 를 화면 아래 끝까지 늘리고 내비게이션 바 높이를 `--app-bottom-inset`(CSS px)으로 전달.
  평소 아래 패딩 0, 키보드가 열렸을 때만 IME 높이.
- **웹앱 v1.1.3 내장**: 상단 `우리의 D-DAY` 여백 · 탭 바 밀착 · `⚙ 분류` 칩 겹침 수정.
- v1.1.0·v1.1.2 기능(월간 위젯 포함)은 그대로입니다.

## 검증 요약

- 단위 테스트 **222/222** (debug) · **222/222** (release) — v1.1.11 에서 `PushLogicTest`(8)·`PushConfigTest`(7)를 더하고, 기준본을 v1.1.8(고정 해시 `7d771a11…`)으로 교체했습니다
- `lint`(debug)·`lintRelease` **오류 0건** (경고 7 — 버전 안내·백업 속성 등 기존 항목)
- `apksigner verify` **v2 true** (인증서 SHA-256 `41:A4:34:51:…:5C:F0:68` — v1.0.0 과 동일, v1.1.9 APK 와도 같은 인증서), `aapt2 dump badging` → `versionCode='12' versionName='1.1.11'`
- 내장 `assets/www/index.html` · `sw.js` 가 웹앱 기준본과 **바이트 동일** (SHA-256 `7d771a11…`, 캐시 `couple-diary-v1.1.8`), APK 안 자산도 같음
- **웹앱 E2E 69/69** (`qa/run_qa_v118.py` — 기기 ID·변경 요약·병합·알림 카드·푸시 호출·실패 시 저장 유지 · 콘솔 오류 0) · **브리지 92/92** · **OAuth 복귀 25/25** · **승인 복귀 페이지 7/7** — 이번 환경에서도 Chromium 실행 가능(`LD_LIBRARY_PATH=/workspace/.browserlibs/root/usr/lib/x86_64-linux-gnu`)
- 위젯 24색 대응 — 사본(`WidgetSnapshot`)·색 해석(`WidgetColors.categoryColor`)·월간 위젯 경로 테스트와 기본 5색 실색 검사 통과. 레이아웃·투명도·글자 크기·테마는 변경 없음
- 위젯 등록 확인 — APK 매니페스트에 `MonthWidgetProvider`·`DdayWidgetProvider` 둘 다, 설정 액티비티 2종 포함
- APK SHA-256 `fe68cab5535a17f555554947185005c84d6029774d7b7ac8db487b420fb77b1a` (2,866,144 bytes)
- 자세한 근거와 실기기 확인 목록: [`docs/테스트-결과.md`](docs/테스트-결과.md)

## 빌드

```bash
python3 tools/sync_assets.py                     # 웹앱 → assets 복사(해시 동일 확인)
python3 tools/gen_widget_layout.py               # (월간 위젯 레이아웃을 고쳤을 때) 42칸 XML·id 생성
./build.sh :app:testDebugUnitTest :app:testReleaseUnitTest
./build.sh :app:lintRelease
./build.sh :app:assembleRelease
cp app/build/outputs/apk/release/app-release.apk ./app-release.apk
cp app/build/outputs/apk/release/app-release.apk ./app-release-v1.1.11.apk
```

같은 키스토어(`keystore/couple-diary-release.jks`)로 `versionCode` 를 올려 다시 빌드하면 덮어쓰기 업데이트됩니다.
