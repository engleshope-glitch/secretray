# 피클 업무현황판 위젯 (v1.2.0)

김진현님 요청(`#2980`·`#2992`·`#2995`, v1.1.0 피드백 `#3015` "글자가 너무 작아… 위젯 설정 바꿀 수 있게", `#3017` "위젯도 탭별로 볼 수 있도록", v1.1.1 피드백 `#3030`·`#3032`·`#3034`·`#3036`·`#3038`, v1.2.0 피드백 `#3041` "다 좋은데 탭 별로 색이 다르면 좋겠고 테두리도 없앨수있으면 좋겠고 줄도 제한없이 스크롤되면 좋겠어")으로 만든 **홈 화면 대형 다크 업무현황판 위젯** 전용 초경량 Android 앱입니다.
패키지 `com.pickle.workboardwidget` · 앱 이름 `업무현황판 위젯` · 위젯 이름 `피클 업무현황판` · `versionCode 4` / `versionName 1.2.0`.

- **데이터**: `work-board/index.html` 과 같은 Supabase REST 공개 publishable key 로 `pickle_tasks` 를 **읽기 전용** 조회
  (`https://zzrgjdzybrjemkorrlmj.supabase.co/rest/v1/pickle_tasks?select=id,title,status,owner,category,summary,priority,updated_at&order=priority.desc,updated_at.desc`).

## v1.2.0 변경점

- **탭별 고유 색 분리 (`#3041`)** — 4개 탭이 한눈에 구분되도록 명확한 탭별 포인트 컬러를 적용하고, 비활성 탭도 같은 색의 **75% 알파(`0xBF`)** 로 라벨·숫자를 물들여 선택 안 해도 탭별 색이 보이게 했다(다크 배경에서 AA 가독성 — 단위 테스트로 대비 검증).
  | 탭 | 포인트 컬러 | 선택 카드 틴트 배경 | 선택 카드 테두리(ON) |
  |---|---|---|---|
  | `진행` | 블루 `#60A5FA` | `#2E60A5FA` | `#60A5FA` 1.5dp |
  | `로그` | 앰버 `#FBBF24` | `#2EFBBF24` | `#FBBF24` 1.5dp |
  | `루틴` | 민트 `#34D399` | `#2E34D399` | `#34D399` 1.5dp |
  | `완료` | 퍼플 `#C084FC` | `#2EC084FC` | `#C084FC` 1.5dp |
  - 비활성 카드는 기존처럼 `#14FFFFFF` 표면(+테두리 ON 이면 1dp hairline `#24FFFFFF`)이고, 라벨·숫자는 탭 색 75% 알파.
  - `MainActivity` 실시간 미리보기도 같은 색·같은 규칙(`WidgetVisuals.tabCardBackgroundRes`).
- **외곽 테두리 ON/OFF (`#3041`)** — `SharedPreferences("workboard-widget-v1")` 의 **`cfg_show_border`**(boolean, 기본 `true`).
  - `⚙ 설정` 에 **`테두리 표시`** (표시 / 숨김) 2버튼 추가. 누르는 즉시 저장·전 위젯 반영.
  - `OFF`: 위젯 바깥 hairline(`wb_bg_border`) `View.GONE` + 탭 카드·태그 칩·하단 루틴 줄의 1dp 외곽선을 모두 뺀 **flat 배경 drawable**(`*_flat`)로 교체. 선택 탭의 은은한 컬러 틴트 배경은 유지.
  - `배경 투명도 0% + 테두리 OFF` 조합이면 완전 깔끔한 무테두리 플로팅 위젯이 된다.
  - 미리보기에도 즉시 반영(외곽 `GradientDrawable` stroke 생략 + flat 리소스).
- **줄 수 제한 없는 스크롤 — `ListView` + `RemoteViewsService` (`#3041`)**
  - 고정 `LinearLayout` 3~6줄 제한을 없애고 Android 공식 `ListView` + `RemoteViewsService` 로 전환.
    - `widget/WorkBoardListService.kt` : `RemoteViewsService` + `RemoteViewsFactory` — `onDataSetChanged` 에서 캐시(SharedPreferences)만 동기적으로 읽어 네트워크 대기·ANR 없이 선택한 탭의 **전체 항목**(`WorkBoardLogic.allRowsForTab`)을 반환.
    - `res/layout/item_wb_row.xml` : 스크롤 한 행(태그 칩 + 제목 1~2줄 + 보조 줄). 행에도 글자 크기 4단계·보조 줄 3단계·테두리 ON/OFF·태그 색을 그대로 반영.
    - `WorkBoardWidgetProvider` : `setRemoteAdapter(wb_list_view, Intent(WorkBoardListService) + appWidgetId + Uri(toUri(URI_INTENT_SCHEME)))`, `setEmptyView(wb_list_view, wb_empty_view)`, `setPendingIntentTemplate` + 행마다 `setOnClickFillInIntent` → 행 클릭 시 업무현황판 웹(`https://engleshope-glitch.github.io/secretray/work-board/`) 열기.
    - 탭 전환(`ACTION_SET_TAB`)·새로고침(`ACTION_REFRESH`)·설정 저장·30분 갱신·크기 변경·`APPWIDGET_UPDATE` 마다 `notifyAppWidgetViewDataChanged(appWidgetId, R.id.wb_list_view)` 호출로 즉시 반영.
  - `AndroidManifest.xml` 에 `<service android:name=".widget.WorkBoardListService" android:permission="android.permission.BIND_REMOTEVIEWS" android:exported="false" />` 등록.
  - **`표시 항목 수` 설정 정리**: 기본은 전체 스크롤이므로 3~6줄 버튼을 없애고 `목록 표시 — 전체 스크롤 (기본)` 한 줄 안내로 단순화. `RowMode` 모델·`cfg_row_mode` 저장·`WidgetVisuals.effectiveRows` 는 하위 호환용으로 남김(테스트 유지).
  - 행 클릭 템플릿(`FLAG_MUTABLE` 필요, API 31+ 에서만 지정)은 **명시적 인텐트**(`MainActivity` + `ACTION_OPEN_WEB`)라서 `MainActivity` 가 웹만 열고 바로 종료한다.

## v1.1.1 에서 유지한 것

- **한 줄 4칸 탭·숫자 카드** — 진행/로그/루틴/완료 카드에 라벨 + 큰 숫자(`tnum`), 누르면 캐시에서 즉시 탭 전환. `로그` 숫자는 로그 탭 목록과 같은 필터(`WorkBoardLogic.logCount`). 헤더 `총 N건 · 갱신 HH:mm`.
- **글자 크기 프리셋 4단계** (기본 `크게 1.25x`) — 헤더 18 / 탭 숫자 24 / 탭 라벨 13 / 칩 12.5 / 제목 18 / 보조 14.5 / 루틴 13.5sp (`보통 1.0x`, `아주 크게 1.45x`, `특대 1.65x`).
- **보조 줄 3단계** `숨김`(제목 2줄) / `담당만` / `세부 내용`(기본) — `cfg_sub_line_mode`, 옛 `cfg_show_sub_line` 마이그레이션.
- **배경 진하기 슬라이더** `SeekBar` 0%(완전 투명) ~ 100%(완전 불투명), 기본 90% — `ImageView(wb_bg_image)` + `setImageAlpha(0~255)` 로 둥근 모서리 유지, `cfg_bg_opacity_pct` (+ 옛 `cfg_background`/`cfg_bg_alpha` 마이그레이션).
- **다크 SaaS 카드 톤** — 배경 `#0F141A` · 카드 `#14FFFFFF` · hairline `#24FFFFFF` · 제목 `#F5F7FA` bold · 보조·메타 `#9AA5B4`.
- 상단 탭·숫자 카드 / 하단 루틴 한 줄 표시·숨김 토글, 헤더 `⚙` 설정·`↻` 새로고침, 본문 탭 → 업무현황판 웹 열기, `android:configure` 첫 배치 설정.

## 위젯 레이아웃 (`res/layout/widget_workboard.xml`)

- 루트 `FrameLayout`: `wb_bg_image`(불투명 둥근 `#0F141A`, `setImageAlpha`) + `wb_bg_border`(1dp hairline `#24FFFFFF`, 테두리 OFF 면 `GONE`) + `wb_content`(패딩 14/11dp, 세로).
- **헤더**: `피클 업무 현황판` + `총 N건 · 갱신 HH:mm` + `(오프라인)` 배지 + `⚙` + `↻`.
- **한 줄 탭·숫자 카드**: `진행` / `로그` / `루틴` / `완료` — 탭별 고유 색.
- **목록 (`FrameLayout weight=1`)**: `ListView(wb_list_view)`(구분선 투명, 스크롤바 없음) + 빈 안내 `TextView(wb_empty_view)` — 행 레이아웃 `item_wb_row.xml`.
- **하단 컴팩트**: 정기 루틴 `루틴 N건 · 아침 브리핑 · …` 한 줄 말줄임.

## 크기·갱신·오프라인

- `minWidth 250dp` · `minHeight 250dp` · `targetCellWidth=4` · `targetCellHeight=5` · `resizeMode=horizontal|vertical` · 자유 리사이즈(180~600dp).
- 자동 갱신: `updatePeriodMillis=1800000`(30분). `APPWIDGET_UPDATE` 때 캐시를 먼저 그리고 곧바로 서버에서 새로 받는다. `↻`(ACTION_REFRESH)는 앱을 열지 않아도 `goAsync` 작업 스레드에서 새로 받는다.
- 오프라인: 실패하면 마지막 응답 원문(SharedPreferences `workboard-widget-v1`)을 `(오프라인)` 배지와 함께 그대로 표시.

## 권한

- `INTERNET`, `ACCESS_NETWORK_STATE` 뿐. 읽기 전용이라 쓰기·저장 권한 없음. `WorkBoardListService` 는 `BIND_REMOTEVIEWS` 로 위젯 호스트만 바인딩.
- cleartext 금지(`usesCleartextTraffic=false`).

## 코드 구조

```
app/src/main/java/com/pickle/workboardwidget/
  AppLinks.kt                 업무현황판 웹 주소
  MainActivity.kt             설정 화면(실시간 미리보기·컨트롤·배경 슬라이더·테두리 토글·configure·ACTION_OPEN_WEB)
  core/json/Json.kt           최소 JSON 파서
  data/WorkBoardLogic.kt      분류·탭 숫자(forTab/logCount)·탭별 rowsForTab/allRowsForTab·보조 줄 모드·루틴 요약·색 (순수 Kotlin)
  data/WidgetSettings.kt      글자 크기 4단계·배경 불투명도 0~100%·테두리·보조 줄 3단계·탭 4종(탭 색) (순수 Kotlin)
  data/WorkBoardSettingsStore.kt  SharedPreferences("workboard-widget-v1") 설정·선택 탭 저장 (+ 옛 키 마이그레이션)
  data/WidgetVisuals.kt       설정 → 탭 카드·칩·루틴 배경(테두리 ON/OFF)·제목 줄 수 (RemoteViews·미리보기 공용)
  data/WorkBoardApi.kt        Supabase REST 읽기 전용 GET
  data/WorkBoardStore.kt      SharedPreferences 캐시(원문·갱신 시각·실패 여부)
  data/WorkBoardRepository.kt 받기 → 저장/실패 표시 → 위젯 다시 그리기
  widget/WorkBoardWidgetProvider.kt  RemoteViews 렌더·탭/↻/30분 갱신·ListView setRemoteAdapter·목록 갱신 알림
  widget/WorkBoardListService.kt     RemoteViewsService + RemoteViewsFactory — 스크롤 목록 행 생성
app/src/main/res/layout/
  widget_workboard.xml        위젯 레이아웃 (헤더·탭 카드·ListView·빈 안내·루틴 줄)
  item_wb_row.xml             스크롤 목록 한 행
  activity_main.xml           설정 화면
app/src/test/java/com/pickle/workboardwidget/  단위 테스트(로직·설정·탭 색·테두리·무제한 행·보조 줄 모드·배경 %)
```

## 빌드

```sh
./build.sh :app:assembleDebug :app:testDebugUnitTest :app:lintRelease
```

- JDK 17 · Android SDK 35 · Gradle 8.9. 결과 APK: `app/build/outputs/apk/debug/app-debug.apk` (디버그 키 서명 → 바로 설치 가능).
- 배포 APK: `releases/work-board-widget-v1.2.0.apk` (release 브랜치 `release/work-board-widget-v1.2.0`).
- 이전 배포: `releases/work-board-widget-v1.1.1.apk` (`release/work-board-widget-v1.1.1`) · `work-board-widget-v1.1.0.apk` (`release/work-board-widget-v1.1.0`) · `work-board-widget-v1.0.0.apk` (`release/work-board-widget-v1.0.0`).
