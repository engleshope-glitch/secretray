# 일정관리 (Android)

일정수첩(웹) v1.18 과 **같은 Supabase 문서·같은 일정 스키마**를 쓰는 안드로이드 일정 앱입니다.
할일관리·메모관리와 함께 세 번째로 분리된 앱이며, 이 앱은 `events`(일정)와 `eventCategories`(분류) 영역만 책임집니다.

- 패키지 `com.calendarmanager.calendar` · 라벨 `일정관리`
- 서명된 릴리스: `app-release.apk` (범용 키스토어 `CN=Calendar Manager`) · **v1.2.12 (versionCode 24)**
  - 이력용 사본: `app-release-v1.2.12.apk`(같은 파일) · 이전 버전 `app-release-v1.2.11.apk` · `app-release-v1.2.10.apk` · `app-release-v1.2.9.apk` · `app-release-v1.2.8.apk` · `app-release-v1.2.7.apk` · `app-release-v1.2.6.apk` · `app-release-v1.2.5.apk` · `app-release-v1.2.4.apk` · `app-release-v1.2.3.apk` · `app-release-v1.2.2.apk` · `app-release-v1.2.1.apk` · `app-release-v1.2.0.apk` · `app-release-v1.1.9.apk` · `app-release-v1.1.8.apk` · `app-release-v1.1.7.apk` · `app-release-v1.1.6.apk` · `app-release-v1.1.5.apk`
- Kotlin + Jetpack Compose + Material 3 · minSdk 26 · targetSdk 35

## 기능

- **분류 색 24색 — 일정수첩 v1.30 · DesktopCalendar v1.0.21 과 색 id 통일**(v1.2.12): 분류 색을 **6색 → 24색**으로 늘렸다
  - 기존 여섯(`blue`·`green`·`rose`·`violet`·`amber`·`teal`) + 새 열여덟(`red`·`coral`·`orange`·`yellow`·`lime`·`mint`·`forest`·`aqua`·`sky`·`indigo`·`navy`·`purple`·`plum`·`magenta`·`pink`·`brown`·`slate`·`gray`)
  - **id 와 대표색이 세 앱에서 같다** — 색은 `eventCategories[].color` 에 id 로 오가므로 어느 앱에서 고르든 같은 색(`core/EventCategory.kt` 의 `CategoryColor.LIGHT`/`DARK`)
  - 색 고르는 창은 **6칸 × 4줄 그리드**(넓으면 8칸, 좁으면 4칸) + 고른 칩 **테두리·체크**, 위에 색 이름 — `ui/CategoryManagement.kt`
  - 24색 × 라이트/다크 톤(글자·연한 알약·막대)은 `ui/theme/Theme.kt`, 위젯 기본 팔레트는 `core/WidgetStyle.kt` — 글자·막대 대비 **4.4:1 이상**을 단위 테스트로 고정
  - 기존 분류는 **id 가 그대로**라 이름·순서·연결이 그대로이고, 표시 톤만 공유 대표색으로 맞췄다
- **`오늘 / 6` 두 줄 버튼 — 앱 달력 · 월간 위젯 · 설정 미리보기 통일**(v1.2.11): 오른쪽 위 오늘 버튼을 **위 작은 `오늘` + 아래 큰 날짜 숫자**가 들어간 둥근 사각형으로 바꿨다
  - 상자는 **36×40dp · 모서리 10dp · 1.5dp 테두리** 하나로 앱(`ui/MonthScreen.kt`)·위젯(`res/layout/widget_month.xml`)·미리보기(`ui/WidgetStylePreview.kt`)가 같은 값을 쓴다(`core/MonthHeader.kt`)
  - **분홍 바탕 같은 채움색 없음** — 상자 속은 투명하고 테두리·두 줄 글자만 그 자리의 색을 따른다(앱 `onBackground`, 위젯 `palette.title` = 연월과 같은 색)
  - 글자 크기는 위젯이 `MonthHeader.sizes()` 의 `todayLabelSp`(숫자의 40%, 5.5~8sp) · `todaySp`(최대 19sp)를 받고, 좁은 위젯에서는 다른 글자와 같이 줄어든다
  - `오늘` 칸은 계속 **44dp 고정 폭**이라 v1.2.8 의 `+` 좌우 여백 균등 계산은 그대로 · 누르면 이번 달·오늘로(위젯은 그 위젯만)

- **일정 검색**(v1.2.10): **일정**·**달력** 두 탭 헤더의 `⚙` 왼쪽 **🔍** 로 검색 화면을 연다(`ui/SearchScreen.kt`)
  - 검색 칸에 **포커스·키보드 자동**, 검색어를 **적는 동안 바로** 결과가 바뀐다(‘검색’ 버튼 없음)
  - **제목 · 메모 · 장소 등 추가 필드(구글 `location` 등) · 분류 이름**에서 찾고 대소문자를 가리지 않는다.
    공백으로 나눈 낱말은 **모두** 들어 있어야 결과(AND) — `팀 자료`
  - 결과 한 줄: **날짜(+오늘·D-3, 여러 날은 `~12.05`) · 시간(없으면 `종일`) · 분류 배지 · 제목(맞은 부분 굵게+강조색) · 일치 내용 미리보기**(`메모 · 안전모 챙기기`)
  - 순서: **관련도**(제목 100 > 메모 40 > 장소 등 30 > 분류 20, 제목이 검색어와 같으면 +120 · 그 낱말로 시작 +50 · 낱말 경계 +20)
    → **오늘에 가까운 날짜**(앞으로 먼저, 지난 일정은 최근 것부터) → 날짜 → 시각 → id
  - 결과를 누르면 **그 날짜의 달력**으로 이동해 **그날 일정 목록으로 스크롤**하고 그 일정을 **약 3초 강조**
    (`CalendarViewModel.openSearchResult` → `SearchJump` → `MonthScreen` 의 `scroll.animateScrollTo`·`highlightId`) — 상세는 한 번 더 누르면 열린다
  - 검색어 나누기·일치·정렬·미리보기·강조 구간은 순수 Kotlin `core/EventSearch.kt` — 단위 테스트 29건
  - **검색칸 높이는 검색어 입력 전후가 같다** — 높이 56dp 고정 + `×` 자리(48dp)를 입력 전에도 비워 둔다(할일관리 v1.0.8 실기기 제보와 같은 문제 방지)
- **달력 날짜 더블탭 → 새 일정 바로 적기**(v1.2.9): 앱 본체 **달력 탭**에서 날짜 칸을 **두 번 톡톡** 누르면
  **그 날짜로 새 일정 입력 시트**가 바로 열린다(`ui/MonthScreen.kt` 의 `tapDay` → `openAddSheet(date)`)
  - **한 번 탭은 예전 그대로** — 그 날짜를 골라 아래 일정 목록을 보여 주고, **더블탭을 기다리지 않아 반응이 늦지 않는다**
    (`combinedClickable`·`detectTapGestures(onDoubleTap)` 을 쓰지 않고, `clickable` 이 곧바로 선택한 뒤 두 번째 탭만 추가로 본다)
  - 판단은 순수 Kotlin `core/DayTap.kt`(`DayTapDetector`) — **300ms**(Android 기본 더블탭 시간) 안에 **같은 칸**을 두 번 누를 때만 더블탭.
    다른 칸을 이어 누르면 각각 한 번 탭, 더블탭 한 번 뒤 세 번째 탭은 다시 한 번 탭
  - **시트 중복 방지** — `CalendarViewModel.openAddSheet()` 가 이미 시트가 열려 있으면 무시(v1.2.8 위젯 `+` 와 같은 가드)
  - 시트의 **시작 날짜 = 그 날짜**, 끝 날짜 = `하루` · 앞뒤 달의 흐린 날짜를 더블탭하면 그 달로 넘어가며 열린다
- **월간 위젯 `+`(새 일정) 버튼**(v1.2.8): 위젯 헤더를 여섯 칸 `< 2026년 12월 > [5] + ↻` 으로 늘리고, `[5]` 와 `↻` 사이에
  **배경 없는 24dp `+` 아이콘**(연월·`[5]` 와 같은 `WidgetPalette.title`)을 두었다(`res/layout/widget_month.xml` · `res/drawable/ic_widget_add.xml`)
  - **좌우 여백 균등** — `[5]` 칸을 가중치에서 **44dp 고정**(테두리 36dp + 좌우 4dp)으로 바꾸고 `↻` 는 칸 안 4dp 안쪽이라,
    `+` 아이콘을 칸 가운데에 두면 **어느 위젯 폭에서도 왼쪽 여백 = 오른쪽 여백**이 된다(`core/MonthHeader.kt` 의 `widgetLayout()`·`HeaderLayout`)
    · 단위 테스트가 250~600dp 모든 폭에서 0.01dp 오차로 확인
  - `+` 를 누르면 `MainActivity` 에 `EXTRA_ADD` 를 보내 **새 일정 추가 시트가 바로 열린다** — 탭·날짜를 넘기지 않으므로 뒤 화면은
    **시작 화면 설정 그대로**이고, 콜드 스타트·`onNewIntent` 모두 같은 경로(`core/StartScreen.kt` 의 `StartRouting.opensAddSheet`·`addSheetDate`)
  - **중복 실행 방지** — `CalendarViewModel.openAddSheet()` 는 이미 시트가 열려 있으면 아무것도 하지 않는다(적던 내용 보존)
  - `PendingIntent` 신원은 `core/WidgetAddButton.kt` — 위젯별 고유 requestCode(1500+) + data URI(`calwidget://add/{id}`)
    (같은 `MainActivity` 를 여는 `연월` 클릭과 extras 만 다르므로 합쳐지지 않게)
  - 설정 → 위젯 스타일의 월간 위젯 미리보기도 같은 여섯 칸·같은 색(`ui/WidgetStylePreview.kt`)
- **월간 위젯 상단 연월 줄 1.5배 · 일정수첩 스타일**(v1.2.5): 위젯 맨 윗줄을 `‹`(둥근 네모) · 굵은 `2026년 12월` + **틴트 알약 `오늘`** · `›`(둥근 네모) · `↻` 로 재구성하고 v1.2.4 대비 약 1.5배(줄 44→66dp, 월 이름 16.5→25sp, 버튼 34×44→약 40×54dp)로 키웠다(`widget/MonthWidgetProvider.kt` · `res/layout/widget_month.xml`)
  - 좁은 위젯에서는 **글자만** 줄여 잘리지 않게 한다 — `core/MonthHeader.kt` 가 위젯 폭·글자 설정·기기 글자 배율로 배율(1.5~0.5)을 계산하고(5% 안전 여유), 버튼은 가중치(1.05 : 5 : 1.05 : 1)로 함께 줄어든다
  - 알약은 테마 밝기로 색을 고르고(`WidgetStyles.todayPillColors`), 다른 달을 보고 있으면 진한 글자 + 굵게 — 네 조합 모두 대비 3:1 이상(단위 테스트)
  - 칸 높이 계산(`MonthMetrics.HEADER_DP` 48→66)과 설정 미리보기도 같은 값·같은 모양으로 맞췄다
- **분류 탭 직접 관리 · 동기화 순서 유지**(v1.2.4): 일정/달력 탭의 분류 줄 끝 `＋`(추가)·`관리`(수정·삭제·**▲▼ 순서**)로 분류를 바로 다룬다(`ui/CategoryManagement.kt`)
  - 순서는 `eventCategories` **배열 순서**로만 저장한다(`order` 숫자는 웹이 저장할 때 지워서 쓰지 않음 — 웹과 100% 호환)
  - 순서를 바꾼 쪽이 `updatedAt` 을 올리고, `Categories.merge` 는 **더 최근에 고친 쪽의 배열 순서**를 먼저 둔다 — 순서 변경 직후 동기화에서 되돌아가던 v1.2.3 결함 수정
  - 기본 세 분류는 탭 맨 앞 고정(웹과 같은 순서), 맞춤 분류끼리 자유롭게 이동
- **오늘 날짜 강조 — 칸 전체 파스텔 배경**(v1.2.4): 오늘 칸에 **강조색 20% 둥근 사각형**을 채운다(모서리 6dp) — 투명 위젯·어두운 배경화면에서도 한눈에 보인다(`core/TodayStyle.kt`)
  - 얇은 원·테두리(10%/42%) 대신 채운 면으로 바꾸고, 라이트·다크·투명(밝은/어두운 배경)·글자색 고정 6가지에서 **숫자 대비 4.5:1 이상**과 바탕과의 구분을 단위 테스트로 고정
  - 위젯은 `MonthMetrics.cellHeightDp`(위젯 높이 6등분)로 칸 높이를 구해 비트맵에 칠한다 · 앱 달력·설정 미리보기도 같은 값
- **중복 일정 차단 · 정리**(v1.2.3): 구글 캘린더에 같은 일정이 두 벌(쌍둥이) 있어도 **회차 사본을 더 만들지 않는다**(`Gcal.twinKey` + `plan.localTwin`)
  - 2026-12-05 제보(`근무`·`휴무`·`월급`·`카드결제금`이 위젯에서 2개씩)의 재발 방지 — 같은 날·같은 분류·같은 제목(메모는 비교하지 않음)이면 구글 사본을 로컬로 만들지 않고 `Plan.twins` 에 기록만 한다
  - PATCH 404 → POST 앞에 구글 목록을 대조해 **같은 내용의 일정에 다시 붙는다**(`alternateGid`) · 같은 `secretaryId` 가 둘이면 **아직 짝이 없는 행**에 연결(bySecret 목록화)
  - `⚙ 설정 → 중복 일정 정리` — 감지된 중복을 **미리보기로 먼저 보여 주고 확인을 누를 때만** 정리. 반복은 `localSeries` 회차를 남기고 사본만 지운다(`Gcal.duplicatePlan`)
  - 지운 구글 사본은 `pendingDeletes` + 기간 한정 tombstone(`ignoredGids`, 420일)으로 **다시 들어오지 않는다** — 구글 삭제가 실패해도 화면에 되살아나지 않는다
- **오늘 날짜 강조 — 살짝만 · 앱 달력과 월간 위젯 통일**(v1.2.2): 오늘은 **은은한 반투명 원(강조색 10%) + 1dp 테두리(42%) + 살짝 굵은 숫자**로만 도드라진다
  - 채운 원이 아니라 옅은 원이라 배경(라이트·다크·위젯 투명도 0/50/100%)을 가리지 않고, 숫자 대비는 WCAG AA(4.5:1) 이상을 유지한다(`core/TodayStyle.kt`)
  - 사용자가 고른 날짜는 **칸을 감싸는 옅은 둥근 사각형 + 1dp 테두리(32%)** — 오늘(작은 원)과 **모양**이 달라 다른 날을 골라도 오늘이 바로 구분되고, 오늘을 고른 칸에서는 원이 선택 테두리 안에 남는다
  - 월간 위젯은 RemoteViews 로 뷰 크기를 원으로 지정할 수 없어(API 31 미만 공통), 한 주 비트맵(`widget/MonthSpanPainter`)에 원을 그려 날짜 숫자 뒤에 깐다 — 칸 높이·폭에서 지름을 계산해 글자 가운데에 맞춘다
  - 설정 → 위젯 스타일의 실시간 미리보기도 같은 규칙으로 그린다
- **웹 버전 바로가기**(v1.2.2): `⚙ 설정 → 웹 버전 (일정수첩)` — **🌐 웹 버전으로 열기**(`Intent.ACTION_VIEW` 로 기본 브라우저) + **주소 복사**(클립보드 + `웹 주소를 복사했어요` 토스트)
  - 주소 `https://engleshope-glitch.github.io/secretray/` — 이 앱과 같은 Supabase 문서를 쓰는 일정수첩 웹 v1.18 이상

- **일정 알림 시간 선택 · 구글 기본 알림 제거**(v1.2.1): 일정마다 `없음`(기본값) / `정각` / `10분 전` / `30분 전` / `1시간 전` / `1일 전` / 직접 지정을 고른다
  - 고른 값은 일정 문서 `events[].reminder`(시작 몇 분 전 정수, `null`=없음)로 저장되어 **일정수첩(웹) v1.18 과 양방향으로 호환**된다(`core/Reminders.kt`)
  - 구글 캘린더 push 는 `events.insert`·`events.patch`·`update` 모두 **항상** `reminders: { useDefault: false, overrides: [] }` — 구글 기본 알림이 붙지 않는다(`Gcal.noReminders()`)
  - pull 시 구글 쪽 알림 정보로 `reminder` 를 **덮어쓰거나 지우지 않는다**(`Gcal.applyPlan` 은 reminder 를 건드리지 않음)
  - 실제 알림은 구글 연동 여부와 무관하게 **앱 로컬 알람(`AlarmManager`)** 만 울린다(`Alarms.settingOf`) — 같은 일정이 두 번 울리지 않는다
  - v1.2.0 이하에서 기기에만 두던 `alarms.v1` 설정은 일정을 열 때 `reminder` 분으로 환산해 이어 받는다(`Reminders.minutesOf`)

- **달력 일정 표시 규칙 — 앱 달력 · 월간 위젯 통일**(v1.2.0): 두 화면이 **같은 규칙**(`core/BarStyle.kt`)으로 일정을 그린다
  - **2일 이상(다일) 일정** → 시간 유무와 상관없이 칸을 감싸는 **둥근 색 막대(Pill)**
  - **하루 일정 · 시간 미지정(종일)** → **둥근 색 막대(Pill)**
  - **하루 일정 · 시간 지정** → 배경 없이 앞쪽 **세로 색 막대(`|`) + 제목** (위젯 배경·글자색 규칙을 그대로 따름)
  - 막대 위 글자는 **언제나 선명한 흰색**(`BarStyle.PILL_TEXT`)이고, 바탕은 분류 색의 색조를 지키며 흰 글자가 읽히는 밝기까지 내린다(`BarStyle.pillFill`)
    → 라이트 7.1~8.8:1 · 다크 4.9~5.3:1. 투명 위젯 0% + 어두운 배경화면에서 막대 글씨가 어둡게 나오던 v1.1.9 문제를 없앴다
  - 레인 배치는 `isPill` 기준으로 **막대가 위, `|` 줄이 아래**(`CalendarMonth.ITEM_ORDER`). 앱과 위젯이 같은 레인 계산을 쓰므로 같은 날짜의 같은 일정이 양쪽에서 같은 모양·같은 순서다
- **월간 위젯 여러 날 일정 연속 막대**(v1.1.9): `월간 달력` 위젯에서 2일 이상 이어지는 일정이 날짜 칸마다 끊기지 않고
  **한 주 안에서 시작일~종료일까지 하나의 가로 막대**로 이어져 보인다(앱 본체 달력과 같은 모양)
  - 레인 배치·주 경계 분할은 앱 본체 달력과 **같은 계산**(`core/CalendarMonth.kt` 의 `CalendarMonth.weeks`)을 그대로 쓴다 —
    한 주에 겹치는 여러 날 일정은 줄을 나누고(최대 3줄), 그 주의 칸 칩은 막대 줄만큼 아래로 밀리며, 다 못 넣은 일정은 `+N`
  - RemoteViews 는 칸 폭에 맞춘 스팬(weight)을 그릴 수 없어, **한 주(7칸) 폭의 고해상도 비트맵**을 칸 뒤에 깔아 막대를 그린다
    (`widget/MonthSpanPainter.kt`). 폭은 위젯 옵션의 현재 폭(dp), 줄 높이는 칸 칩과 같은 글자 줄 높이로 맞춰 칸 경계·글자와 정렬된다
  - 막대 글자색은 **언제나 선명한 흰색**이고 바탕은 흰 글자가 읽히는 밝기로 맞춘다(`core/BarStyle.kt` 의 `pillFill`) — 다크 테마의 파스텔 분류 색에서도 4.9:1 이상
  - 단일 일정 중 **시간이 있는 하루 일정**만 칸 안의 `|` 칩(세로 색 막대 + 제목)으로 남는다(v1.2.0)
  - 완료 일정은 취소선 + 흐림(v1.1.8 규칙), 이 달 밖 칸만 지나는 막대는 0.55 알파
  - ★매 갱신마다 6주의 오버레이 `VISIBLE`/`GONE` 과 칸마다의 막대 자리 빈 줄을 전부 명시해, 런처가 RemoteViews 를 다시 적용해도 지난 막대가 남지 않는다
- **월간 위젯 `오늘` 알약**(v1.1.9 → v1.2.5 알약): 헤더 `‹ 2026년 12월 (오늘) › ↻` 의 `오늘` 을 누르면 **이번 달로 즉시 복귀**
  — 이번 달이 아닌 달을 볼 때는 **진한 글자 + 굵게**. 위젯마다 보던 달을 기억하므로 누른 위젯만 바뀐다
  - 탭과 같은 규칙으로 고유 requestCode + data URI(`calwidget://today/{appWidgetId}`)를 주고 `commit()` 저장 뒤 `updateAppWidget`
  - 순수 로직 `core/WidgetMonthNav.kt`(`WidgetMonthNav`) 로 빼고 단위 테스트

- **위젯 분류 탭 즉시 반영**(v1.1.8 버그 수정): 두 위젯의 분류 탭을 누르면 탭 강조만 바뀌고 내용이 그대로 남던 문제를 고쳤다
  — 월간 위젯이 칸마다 **모든 칩 슬롯의 `VISIBLE`/`GONE` 을 매번 전송**하도록 바꾸고(런처가 RemoteViews 를 기존 뷰 위에
  다시 적용하므로 숨김 액션이 없으면 이전 칩이 남는다), 탭 `PendingIntent` 에 `(appWidgetId, 분류)` 마다 고유한
  requestCode + data URI(`calwidget://tab/{id}/{categoryId}`)를 주고, 선택 저장을 `apply()` → **`commit()`** 으로 바꿨다
  - 순수 로직 `core/WidgetData.kt` 의 `MonthChipSlots` · `core/WidgetTabRequests.kt`(`WidgetTabRequests`) 로 빼고 단위 테스트
- **완료 일정 표시**(v1.1.8): 제목 **취소선** + 글자·색 막대를 살짝 흐리게(목록 0.55 · 위젯 0.5)
  — 앱 목록, 달력 칩·막대, ‘고른 날 일정’, `오늘 일정`·`월간 달력` 위젯(`setPaintFlags` = `Paint.STRIKE_THRU_TEXT_FLAG`) 모두 같은 규칙
  - 순수 로직 `core/DoneStyle.kt`(`DoneStyle`) 한 곳에서 알파·흐림 색을 계산
- **달력 표시 설정**(v1.1.7): `⚙ 설정 → 달력 표시`
  - **기념일 일정 표시** 3가지 — ① 모든 탭에 항상 표시 ② 전체 + 기념일 탭만 표시(기본) ③ 기념일 탭에서만 표시
  - **공휴일 표시**(기본 켬): 대한민국 공휴일·대체공휴일(음력 설날·추석·부처님오신날, 양력 고정 공휴일, 선거일)을
    달력 날짜 색과 이름으로 보여 준다
  - **24절기 표시**(기본 켬): 입춘·우수·경칩…·동지를 달력과 월간 달력 위젯 날짜 옆에 보여 준다
  - **주차 표시**(기본 켬): `1주차`, `2주차`… — 한 주의 **목요일이 속한 달**을 기준으로 세어 앞뒤 달 경계 주가 겹치지 않는다
  - 앱 달력·일정 목록의 필터/개수, 두 위젯, 설정의 실시간 미리보기에 **바꾸는 즉시** 적용되고
    홈 화면 위젯도 바로 다시 그린다. 값은 기기 저장소(`anniversary_display.v1` · `show_holidays.v1` ·
    `show_solar_terms.v1` · `show_week_numbers.v1`)에만 두고 문서(`events`)는 건드리지 않는다
  - 순수 Kotlin `core/DisplayOptions.kt`(`AnniversaryDisplay`·`DisplayRules`·`WeekNumbers`) ·
    `core/KoreanHolidays.kt`(`Astro`·`LunarCalendar`·`SolarTerms`·`KoreanHolidays`) — `deliverables/desktop-calendar` 의
    검증된 계산을 그대로 옮기고 한국천문연구원 월력요항 값으로 단위 테스트
- **맞춤 분류**(v1.1.6): 기본 세 분류(`work` 업무 · `personal` 개인 · `anniversary` 기념일)는 id 고정·삭제 불가,
  사용자는 `cat_...` 분류를 **최대 20개** 더하고 이름·이모지·색(6색)을 고칠 수 있다
  - `⚙ 설정 → 일정 분류` 카드에서 추가·수정·삭제. 삭제하면 그 분류의 일정은 **`개인` 으로 옮겨지고** `deleted` tombstone 이 남아
    다른 기기에서 되살아나지 않는다
  - 일정 시트의 분류 칩, 목록 필터·개수, 달력 막대·배지, 알림 본문·색, 두 위젯의 탭까지 모두 같은 분류 목록을 쓴다
  - 문서 키 `eventCategories`(events 와 같은 영역)에 저장하고, 동기화 때 id 합집합(고친 시각이 새 쪽, tombstone 우선)으로 병합한다.
    `eventCategories` 가 없는 구버전·웹 문서를 받아도 이 기기 목록은 지워지지 않고, 모르는 `kind` 는 id 를 이름으로 안전하게 보여 준다
  - 순수 Kotlin `core/EventCategory.kt`(`Categories` · `CategoryEdits`) · `core/WidgetTabs.kt` 로 옮기고 단위 테스트로 검증
- **시작 화면 지정**(v1.1.5): `⚙ 설정 → 시작 화면` 에서 `목록` · `달력` 중 고른다(기본 `목록` = v1.1.4 첫 화면).
  앱을 닫았다 다시 열면(태스크 종료·백그라운드 뒤 런처 재실행 포함) 고른 화면으로 열리고,
  위젯 날짜 칸·일정 알림처럼 목적지가 정해진 인텐트는 그 목적지를 먼저 연다
  - 저장: 기기 저장소 `start_screen.v1`(`StartScreen.wire` = `list` / `calendar`), 문서(`events`)는 건드리지 않는다
  - 판단은 순수 Kotlin `core/StartScreen.kt`(`StartScreen` · `LaunchTarget` · `StartRouting`) 한 곳에서 하고 단위 테스트로 검증
- **일정 목록 탭**: `전체 | 업무 | 개인 | 기념일` 필터, 오늘/다가오는/지난 일정(접이식·펼침 유지),
  일괄 선택·분류 변경(반복 시리즈 전체), 완료 체크
- **달력 탭**: 월간 격자, 일정 막대·`|` 줄, 오늘 강조, 날짜별 일정 — **날짜를 두 번 누르면 그 날짜로 새 일정 시트**(v1.2.9)
  - **다일·종일 = 둥근 색 막대, 시간 있는 하루 일정 = `|` + 제목**(v1.2.0 — 월간 위젯과 같은 규칙)
  - **다크 모드 막대 대비**(v1.1.3): 막대 바탕을 짙은 남색·청록·와인으로, 글자는 선명한 흰색으로(대비 9.5:1 이상)
- **반복**: 매일/매주/격주/매월/매년 + 요일 + 종료(계속·횟수·날짜). Google RRULE 호환
  - 배지: `🔁 반복 · 매년 · 계속` / `🔁 반복 · 매주 · 6회` (날짜는 배지에 넣지 않음)
- **클라우드**: Supabase 로그인·회원가입, `user_id` 별 `doc.v1.{userId}`, `events` 영역만 무손실 동기화
- **구글 캘린더**: `gcal-token` 서버 승인 이어 쓰기 또는 브라우저 연결, RRULE·분류 양방향,
  읽기전용(생일 등) 제외, 4xx 사유 표시·대기열 비우기
- **위젯 2종**: ① 오늘/다가오는 일정 ② 월간 달력(6주 격자가 위젯을 꽉 채우고, 날짜 칸마다 **일정 제목 칩 + `+N`** — v1.1.1)
  - 미니 달력(v1.1.1): 여러 날 일정은 (v1.1.9 부터) 한 주 안에서 이어진 막대로 그리고, 막대 줄이 없는 낮은 위젯에서는 `endDate` 까지 날마다 칩, 칸 높이에 맞춰 칩 2~3개, 넘치면 `+N`
  - **미니 달력 칩 두 줄**(v1.1.3): 일정이 1~2개이고 칸에 여유가 있으면 칩이 두 줄로 감겨 긴 제목도 온전히 보이고,
    일정이 많으면 자동으로 한 줄 + `+N` 으로 전환. 오늘 강조는 칸 전체가 아니라 날짜 숫자에만 준다
  - **분류 탭**(v1.1.6): 두 위젯 위쪽 `전체 | 업무 | 개인 | 기념일 | 내 분류` — `PendingIntent` 브로드캐스트로 앱을 열지 않고 전환,
    **위젯 인스턴스마다** 선택을 기억(`widget_tabs.v1`), 위젯을 지우면 그 기억도 지운다.
    RemoteViews 제약상 고정 칸(오늘 8칸=2줄×4 · 월간 5칸 한 줄)을 쓰고, 넘치면 마지막 칸이 `⋯`
  - ↻ : `goAsync()` + 코루틴으로 클라우드 동기화 후 갱신 + 결과 토스트
  - 로그인 + 네트워크일 때 WorkManager 로 **30분마다** 백그라운드 동기화
  - **위젯 스타일**(v1.1.0): 배경 투명도 0/50/100% · 테마 시스템/라이트/다크 · 글자색 자동/흰색/검정
  - **위젯 글자 크기**(v1.1.3): `작게`(0.85×) · `보통`(1.0×) · `크게`(1.15×) · `아주 크게`(1.3×) 4단계를
    **날짜 숫자**와 **일정 제목**에 따로 고른다 — 두 위젯의 모든 글자에 `setTextViewTextSize` 로 즉시 적용
  - **실시간 미리보기**(v1.1.3): `⚙ 설정 → 위젯 스타일` 에서 투명도·테마·글자색·글자 크기를 바꾸면
    오늘 일정·월간 달력 위젯의 예시가 실제 비율(4×3 · 4×5)로 바로 바뀐다
  - **미리보기 제목 수정**(v1.1.4): ① 오늘 일정 위젯 예시 카드 제목이 `할 일` 로 나오던 오기를
    `오늘 일정`(`@string/widget_today_preview_title`)으로 고쳤다 — 코드 하드코딩 대신 문자열 자원을 쓴다
  - **글자색 자동 수정**(v1.1.2): 다크 테마·다크 모드·어두운 배경화면(투명 0%)에서 흰색 계열 보장
- **일정 알람**(v1.1.0): 시작 전 푸시 알림(프리셋 7종 + 직접 지정 N일·N시간·N분 전 / 날짜·시각),
  종일 일정은 오전 9시 기준, `AlarmManager` + 알림 채널, 재부팅 뒤 자동 재등록, 반복 회차마다 울림
  - 알람 설정은 문서(`events`)가 아니라 기기 저장소(`alarms.v1`)에 보관(일정수첩 스키마 그대로)
  - Android 13+ `POST_NOTIFICATIONS` 런타임 권한 안내/요청, `USE_EXACT_ALARM`

## 구조

```
app/src/main/java/com/calendarmanager/calendar/
  core/            스키마·날짜·RRULE·시리즈·달력 배치·위젯 데이터·구글 매핑 (순수 Kotlin)
  data/            Supabase·gcal-token·구글 캘린더 클라이언트, 저장소, 환경설정
  ui/              Compose 화면(일정·달력·설정·수정 시트)
  widget/          홈 화면 위젯 2종
  alarm/           일정 알람(AlarmManager·알림·재부팅 재등록)
  work/            WorkManager 주기 동기화
app/src/test/      단위 테스트 389개(실제 소켓 HTTP 통합 포함)
docs/              사용안내 · 테스트 결과 · 빌드/설치 · 변경사항-v1.2.12.md
```

## 빌드

`docs/빌드-및-설치.md` 를 참고하세요.

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
./gradlew :app:assembleRelease
```
