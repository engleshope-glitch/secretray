# 피클 업무현황판 위젯 (v1.1.1)

김진현님 요청(`#2980`·`#2992`·`#2995`, v1.1.0 피드백 `#3015` "글자가 너무 작아… 위젯 설정 바꿀 수 있게", `#3017` "위젯도 탭별로 볼 수 있도록", v1.1.1 피드백 `#3030` "탭이랑 숫자랑 따로 할 필요가 없을거같은데?", `#3032` "보조줄 넣는거 담당만 혹은 세부내용표시 2가지로", `#3034` 사이트 참고 다크 SaaS 톤, `#3036`·`#3038` "배경 투명도 … 바형태로 만들어")으로 만든 **홈 화면 대형 다크 업무현황판 위젯** 전용 초경량 Android 앱입니다.
패키지 `com.pickle.workboardwidget` · 앱 이름 `업무현황판 위젯` · 위젯 이름 `피클 업무현황판` · `versionCode 3` / `versionName 1.1.1`.

- **데이터**: `work-board/index.html` 과 같은 Supabase REST 공개 publishable key 로 `pickle_tasks` 를 **읽기 전용** 조회
  (`https://zzrgjdzybrjemkorrlmj.supabase.co/rest/v1/pickle_tasks?select=id,title,status,owner,category,summary,priority,updated_at&order=priority.desc,updated_at.desc`).

## v1.1.1 변경점

- **한 줄 4칸 탭·숫자 카드 (KPI 스트립 + 탭 바 통합)** — v1.1.0 에서 세로로 쌓여 있던 `전체/진행/루틴/완료` KPI 줄과 `진행/로그/루틴/완료` 탭 바를 **가로 4등분 카드 한 줄**로 합쳤다. 카드마다 라벨 + 큰 숫자를 함께 보여 주고, 카드를 누르면 그 탭으로 캐시에서 즉시 전환된다.
  | 카드 | 숫자 | 활성 포인트 컬러 |
  |---|---|---|
  | 진행 (기본) | 진행 중 항목 수 | 시안 `#4FC3F7` |
  | 로그 | **로그 탭에 실제로 나오는 항목 수**(진행 중 제외 + `[문제/개선/변경/특이점]` 태그) | 앰버 `#FFB74D` |
  | 루틴 | 정기 루틴 수 | 보라 `#B388FF` |
  | 완료 | 완료 항목 수 | 초록 `#66BB6A` |
  - 기본 카드: 표면 `#14FFFFFF` + 1dp hairline `#24FFFFFF`, 둥근 모서리 12dp.
  - 선택 카드: 표면 `#2AFFFFFF` + 탭 포인트 컬러 1.5dp 테두리 + 라벨·숫자 포인트 컬러 (다크 배경에서 한눈에 구분).
  - 설정 `상단 탭·숫자 카드 표시` 로 이 한 줄을 통째로 표시/숨김할 수 있다(옛 `상단 KPI 숫자` 토글).
  - 전체 건수는 헤더 부제 **`총 31건 · 갱신 18:13`** 으로 옮겨 추가 높이 없이 그대로 유지한다.
  - `진행`=진행 중(priority↓→최신) · `로그`=진행 중 아닌 로그 태그 항목(최신순) · `루틴`=정기 루틴(priority↓→최신) · `완료`=최근 완료(최신순) — 탭별 규칙은 v1.1.0 과 같다.
- **확보한 ~46dp 높이로 항목 줄이 한 줄 더** — 크게(1.25x) 4×5(≈380dp) 기준 자동 줄 수가 **4줄 → 5줄**. `maxRowsForHeight` 를 한 줄 탭·숫자 카드 높이(`tabStripHeightDp`) 기준으로 다시 계산했다(보통 1.0x 380dp → 6줄, 아주 크게 → 4줄, 특대 → 3줄, 460dp → 6줄).
- **보조 줄 3단계 (`숨김` / `담당만` / `세부 내용`[기본])** — 옛 boolean 토글을 3버튼 선택으로 바꿨다.
  - `숨김`: 보조 줄 없이 제목 2줄까지 크게.
  - `담당만`: `2번피클` 처럼 담당자 한 명만 짧게(없으면 `미지정`).
  - `세부 내용`: 기존처럼 `담당자 · 상태 · 요약 첫 줄`.
  - 저장은 `cfg_sub_line_mode`(`none`/`owner`/`detail`). v1.1.0 에서 올라오면 옛 `cfg_show_sub_line`(`false`→`NONE`, `true`/없음→`DETAIL`)로 자동 마이그레이션.
- **배경 진하기 슬라이더 (`0%` 완전 투명 ~ `100%` 완전 불투명, 기본 90%)** — 고정 버튼 대신 `SeekBar` + 옆에 현재 `%` 실시간 표시.
  - 위젯: `ImageView(widget_bg_image, scaleType=fitXY)` 가 불투명 둥근 배경 drawable(`widget_wb_bg_solid`, `#0F141A` · radius 20dp)을 그리고, RemoteViews `setImageAlpha(0~255)` 로 알파만 바꾼다 → **Bitmap 재생성 없이 0~100% 어느 값에서도 둥근 모서리 유지**. 1dp hairline 테두리(`widget_wb_bg_border`, `#24FFFFFF`)는 별도 위 레이어라 0% 에서도 카드 윤곽이 남는다.
  - 0%(완전 투명)일 때 위젯 바깥 배경은 `#00000000` 완전 투명, 안쪽 탭 카드(`#14FFFFFF`)·글자는 그대로 읽힌다.
  - `onProgressChanged` 에서 미리보기만 부드럽게 즉시 갱신, `onStopTrackingTouch` 에서 `cfg_bg_opacity_pct`(0~100) 저장 + 모든 위젯 인스턴스 즉시 반영.
  - 하위 호환: 옛 `cfg_background`(`95`/`90`/`72`/`45`) → 그대로 %, 옛 `cfg_bg_alpha`(0~100 이면 % 로, 101~255 면 알파를 % 로 환산) → 자동 마이그레이션.
- **다크 SaaS 카드 톤 정리 (`#3034` 사이트 참고)** — 어두운 표면 위계: 배경 `#0F141A`(90% = `#E60F141A`) · 카드 `#14FFFFFF` · 1dp hairline `#24FFFFFF` · 활성 `#2AFFFFFF` + 포인트 컬러 1.5dp 테두리. 제목 `#F5F7FA` bold · 보조 줄·메타 `#9AA5B4` · 숫자 `tnum`(tabular) 굵게(비활성 `#C9D2DE`, 활성 포인트 컬러). 태그 칩·하단 루틴 줄도 같은 카드 표면 + hairline 으로 맞추고, 탭 카드 간격 4dp·안쪽 여백 4dp 로 균등 정렬.

## v1.1.0 에서 유지한 것

- **글자 크기 프리셋 4단계** (RemoteViews `setTextViewTextSize(SP)` 로 모든 텍스트에 일괄 적용, 기본 `크게 1.25x`)
  | 프리셋 | 헤더 | 탭 숫자(=KPI 숫자) | 탭 라벨 | 칩 | 제목 | 보조 | 루틴 |
  |---|---|---|---|---|---|---|---|
  | 보통 (1.0x) | 15 | 20 | 11 | 10.5 | 14.5 | 12 | 11.5 |
  | **크게 (1.25x) [기본]** | 18 | 24 | 13 | 12.5 | 18 | 14.5 | 13.5 |
  | 아주 크게 (1.45x) | 20 | 28 | 14.5 | 13.5 | 21 | 16.5 | 15 |
  | 특대 (1.65x) | 22 | 31 | 16 | 14.5 | 24 | 18.5 | 16.5 |
- 표시 항목 수 `자동` · `3줄` · `4줄` · `5줄` · `6줄`, 하단 루틴 한 줄 토글, 헤더 `⚙` 설정 버튼, `↻` 새로고침, 본문 탭 → 업무현황판 웹(`work-board v7.1`) 열기.
- 설정 화면(`MainActivity`) 실시간 미리보기 — 위젯과 같은 규칙(`GradientDrawable` 로 같은 배경 알파·hairline, 같은 한 줄 탭·숫자 카드)으로 즉시 다시 그리고, 미리보기의 탭·숫자 카드를 눌러 탭 전환도 미리 볼 수 있다. 설정은 누르는 즉시 저장·전 위젯 반영(슬라이더는 손을 뗀 순간 저장).
- `android:configure` 연결로 위젯 첫 배치 때도 같은 설정 화면이 열리고 `RESULT_OK` 로 위젯을 추가한다.

## 위젯 레이아웃 (`res/layout/widget_workboard.xml`)

- 루트 `FrameLayout`: `widget_bg_image`(불투명 둥근 `#0F141A`, `setImageAlpha`) + `widget_bg_border`(1dp hairline `#24FFFFFF`) + `wb_content`(패딩 14/11dp).
- **헤더**: `피클 업무 현황판` + `총 N건 · 갱신 HH:mm` + `(오프라인)` 배지 + `⚙` + `↻`.
- **한 줄 탭·숫자 카드**: `진행` / `로그` / `루틴` / `완료` — 각 카드 라벨 + 숫자(`fontFeatureSettings="tnum"`).
- **메인 카드(자동 3~6줄)**: 선택한 탭의 항목, 왼쪽 태그 칩 + 굵은 제목(앞머리 `[태그]` 제거) + 보조 줄(숨김/담당만/세부 내용).
- **하단 컴팩트**: 정기 루틴 `루틴 10건 · 아침 브리핑 · 조회수 갱신 · 단톡방 감시 …` 한 줄 말줄임.
- **자동 줄 수** — 헤더·탭 카드 한 줄·루틴 줄·글자 크기를 실측 근사(줄 높이 1.17×sp)로 빼고 남는 높이로 3~6줄 계산. 예) 크게(1.25x) 4×5(≈380dp) → 5줄 · 탭 카드 숨김 → 6줄.

## 크기·갱신·오프라인

- `minWidth 250dp` · `minHeight 250dp` · `targetCellWidth=4` · `targetCellHeight=5` · `resizeMode=horizontal|vertical` · 자유 리사이즈(180~600dp).
- 자동 갱신: `updatePeriodMillis=1800000`(30분). `APPWIDGET_UPDATE` 때 캐시를 먼저 그리고 곧바로 서버에서 새로 받는다. `↻`(ACTION_REFRESH)는 앱을 열지 않아도 `goAsync` 작업 스레드에서 새로 받는다.
- 오프라인: 실패하면 마지막 응답 원문(SharedPreferences `workboard-widget-v1`)을 `(오프라인)` 배지와 함께 그대로 표시.

## 권한

- `INTERNET`, `ACCESS_NETWORK_STATE` 뿐. 읽기 전용이라 쓰기·저장 권한 없음.
- cleartext 금지(`usesCleartextTraffic=false`).

## 코드 구조

```
app/src/main/java/com/pickle/workboardwidget/
  AppLinks.kt                 업무현황판 웹 주소
  MainActivity.kt             설정 화면(실시간 미리보기·컨트롤·배경 슬라이더·configure)
  core/json/Json.kt           최소 JSON 파서
  data/WorkBoardLogic.kt      분류·탭 숫자(forTab/logCount)·탭별 rowsForTab·보조 줄 모드·루틴 요약·자동 줄 수·색 (순수 Kotlin)
  data/WidgetSettings.kt      글자 크기 4단계·줄 수·배경 불투명도 0~100%·보조 줄 3단계·탭 4종·설정 모델 (순수 Kotlin)
  data/WorkBoardSettingsStore.kt  SharedPreferences("workboard-widget-v1") 설정·선택 탭 저장 (+ 옛 키 마이그레이션)
  data/WidgetVisuals.kt       설정 → 탭 카드 배경·제목 줄 수·표시 줄 수 (RemoteViews·미리보기 공용)
  data/WorkBoardApi.kt        Supabase REST 읽기 전용 GET
  data/WorkBoardStore.kt      SharedPreferences 캐시(원문·갱신 시각·실패 여부)
  data/WorkBoardRepository.kt 받기 → 저장/실패 표시 → 위젯 다시 그리기
  widget/WorkBoardWidgetProvider.kt  RemoteViews 렌더·탭/↻/30분 갱신·⚙ 설정·탭 시 웹 열기
app/src/test/java/com/pickle/workboardwidget/  단위 테스트(로직·설정·탭·보조 줄 모드·배경 %)
```

## 빌드

```sh
./build.sh :app:assembleDebug :app:testDebugUnitTest :app:lintRelease
```

- JDK 17 · Android SDK 35 · Gradle 8.9. 결과 APK: `app/build/outputs/apk/debug/app-debug.apk` (디버그 키 서명 → 바로 설치 가능).
- 배포 APK: `releases/work-board-widget-v1.1.1.apk` (release 브랜치 `release/work-board-widget-v1.1.1`).
- 이전 배포: `releases/work-board-widget-v1.1.0.apk` (`release/work-board-widget-v1.1.0`) · `releases/work-board-widget-v1.0.0.apk` (`release/work-board-widget-v1.0.0`).
