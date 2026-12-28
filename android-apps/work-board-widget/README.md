# 피클 업무현황판 위젯 (v1.1.0)

김진현님 요청(`#2980`·`#2992`·`#2995`, v1.1.0 피드백 `#3015` "글자가 너무 작아… 위젯 설정 바꿀 수 있게", `#3017` "위젯도 탭별로 볼 수 있도록")으로 만든 **홈 화면 대형 다크 업무현황판 위젯** 전용 초경량 Android 앱입니다.
패키지 `com.pickle.workboardwidget` · 앱 이름 `업무현황판 위젯` · 위젯 이름 `피클 업무현황판` · `versionCode 2` / `versionName 1.1.0`.

- **데이터**: `work-board/index.html` 과 같은 Supabase REST 공개 publishable key 로 `pickle_tasks` 를 **읽기 전용** 조회
  (`https://zzrgjdzybrjemkorrlmj.supabase.co/rest/v1/pickle_tasks?select=id,title,status,owner,category,summary,priority,updated_at&order=priority.desc,updated_at.desc`).

## v1.1.0 변경점

- **기본 글자 크기 대폭 확대** — 설치/업데이트 직후 기본값은 `크게(1.25x)`: 헤더 18sp · KPI 숫자 24sp · KPI 라벨 13sp · 탭 15sp · 칩 12.5sp · 제목 18sp · 보조 줄 14.5sp · 루틴 13.5sp.
- **글자 크기 프리셋 4단계** (RemoteViews `setTextViewTextSize(SP)` 로 모든 텍스트에 일괄 적용)
  | 프리셋 | 헤더 | KPI 숫자 | KPI 라벨 | 칩 | 제목 | 보조 | 루틴 | 탭 |
  |---|---|---|---|---|---|---|---|---|
  | 보통 (1.0x) | 15 | 20 | 11 | 10.5 | 14.5 | 12 | 11.5 | 12.5 |
  | **크게 (1.25x) [기본]** | 18 | 24 | 13 | 12.5 | 18 | 14.5 | 13.5 | 15 |
  | 아주 크게 (1.45x) | 20 | 28 | 14.5 | 13.5 | 21 | 16.5 | 15 | 17.5 |
  | 특대 (1.65x) | 22 | 31 | 16 | 14.5 | 24 | 18.5 | 16.5 | 19.5 |
- **위젯 내부 탭 바** — KPI 아래 가로 4등분: `진행`(기본) · `로그` · `루틴` · `완료`. 버튼 높이 38dp·`minWidth` 균등.
  - `PendingIntent`(`ACTION_SET_TAB` + `EXTRA_TAB` + `EXTRA_APPWIDGET_ID`, 위젯·탭마다 고유 requestCode) 브로드캐스트 → 선택 탭을 `SharedPreferences("workboard-widget-v1")` 에 저장하고 **캐시된 JSON 으로 즉시** 다시 그린다(네트워크 대기 없음).
  - 선택 탭은 `#33FFFFFF` 알약 배경 + 탭 색 글자(진행 시안 `#4FC3F7` · 로그 앰버 `#FFB74D` · 루틴 보라 `#B388FF` · 완료 초록 `#66BB6A`).
  - 탭별 규칙: `진행` 진행 중(priority↓→최신 갱신↓) · `로그` `[문제/개선/변경/특이점]` 태그가 달린 항목(진행 중 제외 — 웹 v7과 같은 규칙, 최신 갱신↓) · `루틴` 정기 루틴(priority↓→최신) · `완료` 최근 완료(최신 갱신↓).
- **설정 화면 (`MainActivity`)** — 실시간 미리보기(탭 전환도 눌러서 미리 보기, 배경 투명도가 보이도록 가짜 배경화면 위에 그림) + 컨트롤:
  - 글자 크기: `보통` · `크게` · `아주 크게` · `특대`
  - 표시 항목 수: `자동` · `3줄` · `4줄` · `5줄` · `6줄` (기본 자동 — 높이·글자 크기·토글에 맞춰 3~6줄)
  - 배경 진하기: `진하게 95%` · `기본 90%` · `반투명 72%` · `투명 45%` (둥근 모서리 20dp 유지한 drawable 교체)
  - 보조 줄(담당·요약) 표시/숨김(숨기면 제목 2줄까지 크게) · 상단 KPI 숫자 표시/숨김 · 하단 루틴 한 줄 표시/숨김
  - 설정은 누르는 즉시 저장되고 홈 화면의 **모든 위젯 인스턴스에 즉시 적용**(토스트+상태 줄).
  - 하단 버튼: `적용하고 위젯 새로고침` · `업무현황판 웹 열기`
  - `workboard_widget_info.xml` 의 `android:configure` 로 연결 — 위젯을 처음 놓을 때도 같은 설정 화면이 열리고, 확인/뒤로 가기 시 `RESULT_OK` + `EXTRA_APPWIDGET_ID` 로 위젯을 추가한다.
- **위젯 헤더 `⚙` 설정 버튼** — `↻` 옆 38×38dp(32dp↑ 탭 영역) 아이콘, 누르면 `MainActivity` 설정 화면을 바로 연다. 헤더는 제목+`최근 갱신 HH:mm`(+오프라인) 세로 2줄 구조로 바꿔 큰 글씨에서도 잘리지 않게 했다.

## 위젯 레이아웃 (`res/layout/widget_workboard.xml`)

- 딥 다크 카드 기본 90% `#E611161D` · 미세 테두리 `#33FFFFFF` · 둥근 모서리 `20dp` (배경 진하기 4종: `#F211161D` / `#E611161D` / `#B811161D` / `#7311161D`).
- **헤더**: `피클 업무 현황판` + `최근 갱신 HH:mm` + `(오프라인)` 배지 + `⚙` + `↻`. 위젯을 누르면 `https://engleshope-glitch.github.io/secretray/work-board/` 열림.
- **KPI 스트립**: 전체(흰색) / 진행 중(시안) / 루틴(보라) / 완료(초록).
- **탭 바**: 진행 / 로그 / 루틴 / 완료.
- **메인 카드(자동 3~6줄)**: 선택한 탭의 항목, 왼쪽 태그 칩 + 굵은 제목(앞머리 `[태그]` 제거) + `담당자 · 태그 · 요약 첫 줄` 보조 줄.
- **하단 컴팩트**: 정기 루틴 `루틴 10건 · 아침 브리핑 · 조회수 갱신 · 단톡방 감시 …` 한 줄 말줄임.
- **자동 줄 수** — 헤더·KPI·탭 바·루틴 줄·글자 크기를 실측 근사(줄 높이 1.17×sp)로 빼고 남는 높이로 3~6줄 계산. 예) 크게(1.25x) 4×5(≈380dp) → 4줄 · KPI 숨김 → 5줄 · KPI+루틴 숨김 → 6줄.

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
  MainActivity.kt             설정 화면(실시간 미리보기·컨트롤·configure)
  core/json/Json.kt           최소 JSON 파서
  data/WorkBoardLogic.kt      분류·KPI·강조 목록·탭별 rowsForTab·루틴 요약·자동 줄 수·색 (순수 Kotlin)
  data/WidgetSettings.kt      글자 크기 4단계·줄 수·배경 4단계·탭 4종·설정 모델 (순수 Kotlin)
  data/WorkBoardSettingsStore.kt  SharedPreferences("workboard-widget-v1") 설정·선택 탭 저장
  data/WidgetVisuals.kt       설정 → 배경 리소스·탭 배경·제목 줄 수·표시 줄 수 (RemoteViews·미리보기 공용)
  data/WorkBoardApi.kt        Supabase REST 읽기 전용 GET
  data/WorkBoardStore.kt      SharedPreferences 캐시(원문·갱신 시각·실패 여부)
  data/WorkBoardRepository.kt 받기 → 저장/실패 표시 → 위젯 다시 그리기
  widget/WorkBoardWidgetProvider.kt  RemoteViews 렌더·탭/↻/30분 갱신·⚙ 설정·탭 시 웹 열기
app/src/test/java/com/pickle/workboardwidget/  단위 테스트(로직·설정·탭)
```

## 빌드

```sh
./build.sh :app:assembleDebug :app:testDebugUnitTest :app:lintRelease
```

- JDK 17 · Android SDK 35 · Gradle 8.9. 결과 APK: `app/build/outputs/apk/debug/app-debug.apk` (디버그 키 서명 → 바로 설치 가능).
- 배포 APK: `releases/work-board-widget-v1.1.0.apk` (release 브랜치 `release/work-board-widget-v1.1.0`).
