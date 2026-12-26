# 🎯 우리 둘 디데이 — D-day 위젯 전용 초경량 안드로이드 앱 (v1.0.2)

기존 **우리 둘** 앱(`android-apps/couple-diary-app/`, `com.couplediary.ourtwo`)의 D-day 위젯만 떼어 낸
**초경량 전용 앱**입니다. 기존 앱은 한 글자도 고치지 않았고, 패키지가 달라 **공존 설치**됩니다.

| 항목 | 값 |
| --- | --- |
| 앱 이름 | 우리 둘 디데이 (`app_name`) |
| applicationId · namespace | `com.couplediary.ddaywidget` (기존 앱 `com.couplediary.ourtwo` 와 다름) |
| versionCode · versionName | `3` · `1.0.2` |
| minSdk · targetSdk · compileSdk | 26 · 35 · 35 |
| 빌드 | JDK 17 · AGP 8.7.3 · Kotlin 2.0.21 · Gradle wrapper 8.9 |
| 외부 라이브러리 | **없음** (프레임워크 위젯 API + `HttpURLConnection` + JUnit 테스트만) |

## 무엇이 들어 있고, 무엇이 빠졌나

**들어 있음**
- **D-day 위젯 2종** — `우리 둘 D-day`(4×2 기본, 1×1~4×4 크기 조절) · `우리 둘 D-day 1×1`(1×1 기본, 크기 조절)
- 위젯 코드는 기존 앱의 `WidgetSync` · `CouplePrefs` · `DdayStyle` · `WidgetDdayPlan` · `WidgetSnapshot` · `WidgetStyle` · `WidgetDates` · `WidgetEnv` · `CategoryPalette` · `core/json/Json` 를 **그대로 가져와** 패키지만 바꿨습니다.
- **이메일 로그인 화면 1장** (`LoginActivity`) — Supabase Auth `/auth/v1/token?grant_type=password` → `CouplePrefs.saveSession` 저장 → 곧바로 `couple_state` 에서 사본 받기. `지금 동기화` · `웹앱 열기` · `로그아웃` 버튼.
- **위젯 꾸미기 설정 화면** (`WidgetStyleActivity`, v1.0.1) — `LoginActivity` 맨 위의 `🎨 위젯 꾸미기 설정` 버튼으로 열고, 바꾸는 즉시 저장 + 미리보기 갱신 + 두 위젯에 바로 반영(아래 참고).
- 위젯을 누르면 `Intent.ACTION_VIEW` 로 **웹앱**(`https://engleshope-glitch.github.io/couple-diary/`)이 열립니다.
- `↻` 버튼(기본 위젯) — 저장된 세션(만료 시 `refresh_token` 자동 갱신)으로 Supabase `couple_state` 를 **읽기만** 해서 최신 사본으로 다시 그립니다.

**빠짐** — WebView·웹 에셋(약 3MB 폰트 포함)·FCM 푸시·Google Drive·Google 로그인·월간 달력 위젯·
웹앱 브리지. 위젯 모양(파스텔·투명도·글자 크기·테마·글자색·표시할 D-day)은 v1.0.1 부터 이 앱 안의
**위젯 꾸미기 설정** 화면에서 바꿉니다(저장 키·형식은 기존 `couple-diary-app` 과 같습니다).

## 위젯 꾸미기 설정 (v1.0.1 · 2026-12-25)

> 김진현님 피드백 `#2459` "위젯 설정은 안되네" · `#2461` "배경이나 이런걸 바꾸고싶은데 안되서"

- 앱을 열면 맨 위에 `🎨 위젯 꾸미기 설정` 버튼 → `WidgetStyleActivity` (버튼 아래에 지금 모양 한 줄 요약).
- **`DdayStyle` 의 필드를 빠짐없이 노출**하고, 바꾸는 즉시 `CouplePrefs.saveDdayStyle()` 저장 ·
  미리보기 카드 갱신 · `DdayWidgetProvider.updateAll()` + `DdayTinyWidgetProvider.updateAll()` 로 홈 화면 위젯에 바로 반영합니다.

| 항목 | 선택지 |
| --- | --- |
| 배경 스타일 (파스텔톤) | `파스텔` · `심플` |
| 배경 투명도 (슬라이더) | `0% 완전 투명` · `50% 반투명` · `100% 불투명` |
| **디데이 숫자 크기** (v1.0.2) | `작게` · `보통` · `크게` · `아주 크게` (`DdayStyle.countFont`) |
| **제목 크기** (v1.0.2) | `작게` · `보통` · `크게` · `아주 크게` (`DdayStyle.titleFont`) |
| 테마 | `시스템` · `라이트` · `다크` |
| 글자색 | `자동` · `흰색` · `검정` |
| 표시할 D-day (기본) | `자동 (핀 고정 → 가까운 날)` · 서버 D-day 목록 |
| 기본값 복원 | `DdayStyle.DEFAULT` 로 되돌리고 두 위젯 바로 갱신 |

- 미리보기 카드는 실제 위젯과 같은 `DdayColors.resolve` · `backgroundOf` 계산으로 배경·카드·알약 투명도·글자색·글자 크기를 칠합니다.
- 위젯별로 따로 고른 D-day(`dday_pick_<appWidgetId>`, `#2453`)는 그대로 우선이고, 여기서 고른 값(`DdayStyle.pick`)은
  아직 따로 고르지 않은 위젯에 적용됩니다.
- 두 Provider 와 **가로 wide 레이아웃**(`widget_dday_wide.xml`)까지 같은 배경·글자 크기·글자색을 적용합니다
  (`WidgetStyleUiTest` 9개가 검증).

## 숫자·제목 글자 크기 분리 (v1.0.2 · 2026-12-25)

> 김진현님 피드백 `#2465` "심플해서 좋은데 디데이 숫자하고 제목하고 글자크기를 따로 지정할수 있으면 좋겠어"

- **`DdayStyle` 에 `countFont`(디데이 숫자) · `titleFont`(제목) 추가** — 기존 `font` 는 보조 글자·하위 호환 폴백용으로 유지합니다.
  v1.0.0/v1.0.1 저장 JSON(`{"font":"…"}`만 있고 새 키 없음)은 **기존 `font` 값을 숫자·제목 크기로 그대로 물려받아** 설정이 깨지지 않습니다.
  `기본값 복원` 시 두 값 모두 `보통(NORMAL)` 으로 돌아갑니다.
- **꾸미기 화면(`WidgetStyleActivity`)** — 예전 단일 `글자 크기` 대신 **`디데이 숫자 크기`** 와 **`제목 크기`** 두 줄로 분리했습니다.
  바꾸면 즉시 저장 → 미리보기 카드의 숫자(`28sp × countFont`)와 제목·이모지·날짜(`titleFont`)가 각각 독립적으로 변하고 →
  두 위젯(`updateAll`)에 바로 반영됩니다. `LoginActivity` 요약 문구도 `숫자 … · 제목 …` 로 보여 줍니다.
- **세 레이아웃 모두 독립 적용** — 카드형(`DdayType.of`, 숫자 `countK`/제목 `titleK`), 가로형(`buildWideViews`, 숫자 `countFont`·제목 `titleFont` + 폭 상한),
  초소형 1×1(`tinyOnlySizes(countScale=…, titleScale=…)`, 폭/높이 상한 유지). 기존 4단계 자동 정렬(`#2451`)·위젯별 D-day 선택(`#2453`)은 그대로입니다.
- 단위 테스트: `WidgetFontSplitTest` 10개 추가(하위 호환 JSON 파싱 · 독립 저장/복원 · 기본값 복원 · 요약 · 3종 레이아웃 적용 · 초소형 폭 상한) → 전체 120개.

## 크기 조절 — 각 크기마다 저절로 정렬 (2026-12-25 요구 반영)

두 위젯 모두 `android:resizeMode="horizontal|vertical"` ·
`minResizeWidth/Height="40dp"` · `maxResizeWidth/Height="420dp"` 이고,
`onAppWidgetOptionsChanged()` 에서 새 가로·세로 dp(`OPTION_APPWIDGET_MIN_WIDTH/HEIGHT` 등)를 읽어
**배치·글자 크기·정렬·여백을 다시 계산**합니다.

| 위젯 크기(대략) | 배치 | 내용 |
| --- | --- | --- |
| **1×1** (≈56×56dp) | 초소형 · 세로 중앙 정렬 | 제목(`🩷 사귄 날`) 위 · 숫자(`D-22`) 아래, 머리·날짜·목록·여백 숨김 |
| **2×1** (≈110×50dp) | 초소형 · 세로 중앙 정렬 | 같은 초소형 배치를 폭·높이에 맞춰 글자 크기만 조절 |
| **3×1 · 4×1** (≈180~250×50~80dp) | **가로 균형 정렬** (`widget_dday_wide.xml`) | 왼쪽 이모지+제목·날짜, 오른쪽 큰 숫자. 높이 46dp 이상이면 날짜 줄 표시 |
| **4×2** (≈250×110~150dp, 기본) | 카드형 (`widget_dday.xml`) | 머리(`우리의 D-DAY` + `↻`) · 파스텔 카드(이모지·제목·`D-22` 알약·날짜·📌) |
| **4×3 ~ 4×4** (≈190~300dp+) | 카드형 + 비례 확대 | 글자·숫자 최대 1.35배, 여백 가로 최대 1.5배·세로 최대 1.7배, 목록 2~3개 |

- 숫자는 글자 수(`D-22` 4자 ~ `D+2459` 6자)로 폭을 나눠 상한을 두므로 **가로로 잘리지 않습니다**.
- 1×1 전용 위젯(`우리 둘 D-day 1×1`)을 키우면: 1×1·2×1 은 초소형 그대로, 3×1·4×1 은 가로 균형 배치,
  4×2 이상은 카드형 배치(`DdayWidgetProvider.buildViews`)로 넘어갑니다.
- 글자 크기·여백 계산은 순수 함수(`WidgetDdayPlan.isWide` · `DdayType.of`)에 두고 단위 테스트
  (`WidgetResponsiveTest` · `WidgetDdayPlanTest`)로 고정했습니다.

## D-day 여러 개 중 고르기 — 위젯마다 따로 (2026-12-25 요구 반영)

- **위젯을 홈 화면에 놓을 때**: `DdayWidgetConfigureActivity` · `DdayTinyWidgetConfigureActivity` 가 먼저
  서버(`couple_state`)에서 최신 D-day 목록을 한 번 받아(`WidgetSync.pull`) `WidgetDdayPlan.pickPlan` 으로
  D-day 가 여러 개면 `어떤 D-day를 띄울까요?` 목록을 띄웁니다(1개면 묻지 않고 바로, 0개면 안내만 그리는 위젯을 놓음).
- **길게 눌러 `설정`(reconfigure)**: `widgetFeatures="reconfigurable"` + 같은 `configure` 액티비티로 같은 목록을 다시 띄웁니다.
- **앱 화면(`LoginActivity`)**: `홈 화면 위젯별 D-day` 목록에 지금 놓인 위젯 인스턴스(`appWidgetId`)마다
  현재 띄우는 D-day 와 크기(dp)를 보여 주고, 누르면 `자동` + D-day 목록에서 그 위젯만의 D-day 를 고릅니다.
- **위젯 id 별 저장**: 고른 D-day id 는 `CouplePrefs.setDdayPick(appWidgetId, id)` → `SharedPreferences` `dday_pick_<appWidgetId>`.
  그래서 홈 화면에 위젯을 여러 개 놓아 **서로 다른 D-day 를 동시에** 띄울 수 있습니다(4×2 위젯과 1×1 위젯도 각각 따로).
  고르지 않으면 `자동` — 핀 고정 먼저, 그다음 가까운 날 순([WidgetDdayPlan.sorted]).
- **안전한 폴백**: 고른 D-day 가 서버에서 삭제·변경되어 목록에 없으면 `WidgetDdayPlan.items` 가
  자동으로 핀 고정 → 가장 가까운 D-day 로 돌아가고, D-day 가 하나도 없으면 안내 문구를 그립니다.
  앱 화면에는 `선택한 D-day 없음 → 가까운 D-day` 라고 표시됩니다.
- 단위 테스트: `WidgetPickTest`(선택·위젯별 동시 표시·자동/삭제 폴백·화면 연결).

## 로그인한 사람의 기록만 읽습니다

- 세션은 이 앱의 저장소(`SharedPreferences` `couple_widget`)에만 저장됩니다. 비밀번호는 저장하지 않습니다
  (마지막 이메일만 칸에 미리 채우려고 저장).
- `↻`·`지금 동기화` 는 `couple_state?user_id=eq.<내 id>` 를 **읽기(GET)만** 합니다. 앱에서 기록을 고치거나 올리지 않습니다.
- 로그아웃하면 이 기기의 세션 사본을 지웁니다(위젯의 마지막 사본은 남아 마지막 화면을 계속 보여 줍니다).
- Supabase 주소·publishable key 는 기존 `WidgetSync.kt` 에 이미 있던 공개 값만 그대로 씁니다 — 비밀 키 없음.

## 빌드

### 1) 이 환경(로컬)에서 — `build.sh`

```sh
./build.sh :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease
```

- 산출물: `app/build/outputs/apk/debug/app-debug.apk`(디버그 키 서명 → 바로 설치 가능) ·
  `app/build/outputs/apk/release/app-release-unsigned.apk`
- 릴리스 서명: `keystore.properties`(저장소에 올리지 않음) 또는 환경변수
  `DDay_WIDGET_STORE_FILE` · `KEYSTORE_PASSWORD_COUPLE_DIARY` · `DDay_WIDGET_KEY_ALIAS` 를 주면 서명된
  `app-release.apk` 가 만들어집니다(기존 `couple-diary-app` 의 `couplediary` 키스토어를 그대로 쓸 수 있습니다 —
  패키지가 달라 같은 키로 서명해도 공존 설치에 문제 없습니다).

### 2) GitHub Actions — `github-workflows/build-couple-dday-widget.yml`

- `workflow_dispatch`(수동 실행) · `push`(`android-apps/couple-dday-widget/**` 변경 시) · `pull_request` 로 돌며
  `testDebugUnitTest` → `assembleDebug` + `assembleRelease` → APK 를 아티팩트 `couple-dday-widget-apk` 로 올립니다.
- **지금은 `.github/workflows/` 가 아니라 이 폴더(`github-workflows/`)에 있습니다.** Pickle GitHub 연결(앱)에는
  `workflows` 쓰기 권한이 없어 `.github/workflows/` 파일이 담긴 푸시가 거부됩니다(`android-apps/README.md` 의 같은 기록).
  활성화하려면 GitHub 웹에서 저장소 → **Add file → Create new file** → 경로
  `.github/workflows/build-couple-dday-widget.yml` 에 이 파일 내용을 붙여넣어 올리거나(`workflows` 권한이 있는 토큰으로
  같은 경로에 옮겨 커밋), GitHub Settings → Actions 가 켜져 있는지 확인하면 됩니다.
  로컬 빌드는 이미 확인했으므로 이 워크플로 없이도 APK 가 만들어집니다.

## 실기기 설치 전 확인

- Android 8.0(API 26) 이상.
- 홈 화면 길게 누르기 → 위젯 → **우리 둘 D-day** / **우리 둘 D-day 1×1** 추가.
- 앱 목록의 **우리 둘 디데이** 를 열어 이메일·비밀번호로 로그인 → 위젯에 둘의 D-day 가 보이는지 확인.
- 맨 위 **🎨 위젯 꾸미기 설정** 에서 배경(파스텔/심플) · 투명도 · 디데이 숫자 크기 · 제목 크기 · 테마 · 글자색 · 표시할 D-day 를 바꾸면
  미리보기와 홈 화면 위젯이 곧바로 바뀌는지 확인(기본값 복원 버튼 포함).
- 위젯 추가 시 D-day 가 여러 개면 어떤 D-day 를 띄울지 목록이 뜹니다(1개면 바로). 길게 눌러 `설정` 으로 바꿀 수 있습니다.
- 디버그 APK 는 AGP 디버그 키로 서명되어 있어 기존 우리 둘 앱과 서명이 다릅니다. 같은 패키지가 아니므로 공존 설치는 되지만,
  나중에 릴리스 키(`couplediary`)로 서명한 APK 로 바꿔 설치할 때는 한 번 지우고 설치해야 할 수 있습니다.
