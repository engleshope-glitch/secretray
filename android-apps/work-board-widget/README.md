# 피클 업무현황판 위젯 (v1.0.0)

김진현님 요청(`#2980`·`#2992`·`#2995`)으로 만든 **홈 화면 대형 다크 업무현황판 위젯** 전용 초경량 Android 앱입니다.
패키지 `com.pickle.workboardwidget` · 앱 이름 `업무현황판 위젯` · 위젯 이름 `피클 업무현황판`.

- **데이터**: `work-board/index.html` 과 같은 Supabase REST 공개 publishable key 로 `pickle_tasks` 를 **읽기 전용** 조회
  (`https://zzrgjdzybrjemkorrlmj.supabase.co/rest/v1/pickle_tasks?select=id,title,status,owner,category,summary,priority,updated_at&order=priority.desc,updated_at.desc`).
- **위젯 레이아웃** (`res/layout/widget_workboard.xml`)
  - 딥 다크 반투명 카드 `#E611161D` · 미세 테두리 `#33FFFFFF` · 둥근 모서리 `20dp`
  - **헤더**: `피클 업무 현황판` + `최근 갱신 HH:mm` + `(오프라인)` 배지 + `↻` 새로고침. 위젯(또는 헤더)을 누르면 `https://engleshope-glitch.github.io/secretray/work-board/` 열림.
  - **KPI 스트립**: 전체(흰색) / 진행 중(시안 `#4FC3F7`) / 루틴(보라 `#B388FF`) / 완료(초록 `#66BB6A`) — 19sp 큰 숫자.
  - **메인 큰 카드(최대 6줄)**: 진행 중 + `[문제/개선/변경/특이점]` 항목. 13.5sp 굵은 제목(앞머리 `[태그]` 제거) + 11sp `담당자 · 태그 · 요약 첫 줄` + 왼쪽 태그 칩. 진행 중은 priority 내림차순→최신 갱신순, 로그는 최신 갱신순→priority 최대 2줄(진행 중이 비면 남는 자리를 로그로 채움).
  - **하단 컴팩트**: 정기 루틴 `루틴 10건 · 아침 브리핑 · 조회수 갱신 · 단톡방 감시 …` 한 줄 말줄임.
- **크기**: `minWidth 250dp` · `minHeight 250dp` · `targetCellWidth=4` · `targetCellHeight=5` · `resizeMode=horizontal|vertical` · 자유 리사이즈(180~600dp).
  위젯 높이에 따라 큰 카드 줄 수: ≥360dp 6줄 · ≥310dp 5줄 · ≥265dp 4줄 · 그 미만 3줄.
- **자동 갱신**: `updatePeriodMillis=1800000`(30분). `APPWIDGET_UPDATE` 때 캐시를 먼저 그리고 곧바로 서버에서 새로 받는다. `↻`(ACTION_REFRESH)는 앱을 열지 않아도 `goAsync` 작업 스레드에서 새로 받는다(AlarmManager/WorkManager 없음).
- **오프라인**: 실패하면 마지막 응답 원문(SharedPreferences `workboard-widget-v1`)을 `(오프라인)` 배지와 함께 그대로 표시.
- **앱 실행 화면** (`MainActivity`): 위젯 추가 안내 + 현재 Supabase 데이터 미리보기(같은 규칙) + `↻ 지금 위젯 새로고침` + `업무현황판 웹 열기`. 앱을 열면 즉시 새로 받는다.

## 권한

- `INTERNET`, `ACCESS_NETWORK_STATE` 뿐. 읽기 전용이라 쓰기·저장 권한 없음.
- cleartext 금지(`usesCleartextTraffic=false`).

## 코드 구조

```
app/src/main/java/com/pickle/workboardwidget/
  AppLinks.kt                 업무현황판 웹 주소
  MainActivity.kt             앱 화면(미리보기·새로고침·웹 열기)
  core/json/Json.kt           최소 JSON 파서(우리 둘 디데이 위젯과 같은 구현)
  data/WorkBoardLogic.kt      분류·KPI·강조 목록·루틴 요약·줄 수·색 (순수 Kotlin, JVM 테스트)
  data/WorkBoardApi.kt        Supabase REST 읽기 전용 GET
  data/WorkBoardStore.kt      SharedPreferences 캐시(원문·갱신 시각·실패 여부)
  data/WorkBoardRepository.kt 받기 → 저장/실패 표시 → 위젯 다시 그리기
  widget/WorkBoardWidgetProvider.kt  RemoteViews 렌더·↻·30분 갱신·탭 시 웹 열기
app/src/test/java/com/pickle/workboardwidget/WorkBoardLogicTest.kt  단위 테스트
```

## 빌드

```sh
./build.sh :app:assembleDebug :app:testDebugUnitTest :app:lintRelease
```

- JDK 17 · Android SDK 35 · Gradle 8.9. 결과 APK: `app/build/outputs/apk/debug/app-debug.apk` (디버그 키 서명 → 바로 설치 가능).
- 릴리스 배포 APK 는 `releases/work-board-widget-v1.0.0.apk` (release 브랜치 `release/work-board-widget-v1.0.0`).
