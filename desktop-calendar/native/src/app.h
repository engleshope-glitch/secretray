// DesktopCalendar v1.0.15 — 공용 정의
//
// v1.0.11 에서 메인 화면을 네이티브(GDI + 퍼픽셀 ARGB)로 그리기 시작했고,
// v1.0.12 는 실기기 스크린샷에서 나온 기하(잘림·겹침·이어짐) 문제를 고쳤고,
// v1.0.13 은 클릭 통과·윤곽선 글씨·다일 막대 글자를 고쳤다.
// v1.0.14 는 v1.0.13 실기기(2026-12-05 11:06)의 네 가지를 고친 판이다.
//   · 바탕화면에 고정하면 달력이 사라지던 것(24H2) — 자식 창(SetParent)을 버리고
//     최상위 WS_POPUP + 소유자(GWLP_HWNDPARENT) + 맨 아래 z 순서로.
//   · 검정 바탕인데 밝기를 253/255 로 오측정해 글씨가 안 보이던 것 — PaintDesktop 으로
//     바탕화면만 재고, 사용자가 고르는 `글자색(자동/흰색/검정)` 을 더한다.
//   · 설정 창에서 테마·글자색·투명도(0~100%)·글자 크기를 고르는 즉시 반영.
//   · `+ 일정` 입력을 일정수첩·일정관리와 같은 항목·흐름으로(달력/시계 고르기·반복·메모·중요).
//
// v1.0.15 는 v1.0.14 실사용 확인 뒤에 온 다섯 가지 요청을 고친 판이다.
//   · 창 **아래 테두리로 세로 크기 조절**이 안 되던 것 — 테두리 잡기를 WM_NCHITTEST 뿐 아니라
//     WM_LBUTTONDOWN 에서도 직접(WM_NCLBUTTONDOWN) 시작한다.
//   · 화면을 **일정수첩 v1.28 · 일정관리 v1.2.11** 스타일로 — `< 2026년 12월 >` · `[오늘/날짜]`
//     두 줄 네모 · 상단 분류 칩 줄(eventCategories 연동) · 오늘 칸 파스텔 채움.
//   · 종일은 **배경 없이**, 시간 일정은 **분류색 알약**(v1.0.14 는 반대) · 일정 글씨 굵기 제거.
//   · **바탕화면 고정에서도 `+` · 머리말 버튼이 눌리게** — v1.0.14 는 고정 상태의 클릭을 버렸다.
//   · 일정 추가·설정 **팝업의 버튼이 하나도 듣지 않던 것**(창 클래스 하나를 세 프로시저가 나눠 쓴 탓)
//     · 제목 표시줄 요일 깨짐 · 라벨 잘림 · 모던한 팝업 디자인.
// v1.0.16 은 v1.0.15 실사용(2026-12-07 바탕화면 스크린샷) 뒤에 온 요청을 담은 판이다.
//   · 달력 **오른쪽에 `할 일` 사이드 패널** — 와이드 모니터에서 달력과 나란히 선다.
//     머리말 `☑` 로 켜고 끄며 상태를 settings.ini 에 기억한다. 창이 아주 좁으면 숨는다.
//   · 패널 안에서 **완료 체크 · 추가 · 수정 · 삭제 · 중요(★) · 분류 거르기**.
//   · 일정수첩·할일관리와 **같은 Supabase `todos`** 를 읽고 쓴다 — events·memos·ledger 등은
//     한 글자도 건드리지 않는다(올릴 때 영역별로 따로 합친다).
//
// v1.0.25 는 v1.0.24 실사용(2026-12-09) 제보 두 건을 고친 판이다.
//   ① **부팅 시 자동 실행이 안 된다** — 레지스트리 값의 '존재'만 보던 판정을
//      '이 파일로 · --startup 인자와 함께 · Windows 시작 앱이 켠 채 등록됐는가'로 바꾸고,
//      쓴 값을 다시 읽어 확인하고, 시작할 때 스스로 고치고, 진단을 남긴다(startup_core.h·startup.cpp).
//      부팅 직후 바탕화면이 없으면 기다렸다 다시 붙이고, 작업 폴더를 실행 파일 폴더로 맞춘다.
//   ② **글자 크기 115% 에서 일정 막대 글자가 잘린다** — 막대 높이를 '글자 + 5px'가 아니라
//      **잉크 높이 표**에서 거꾸로 잡는다(115% 18px · 100% 는 그대로 16px). view_core.h BarLaneMetrics.
#pragma once

#ifndef UNICODE
#define UNICODE
#endif
#ifndef _UNICODE
#define _UNICODE
#endif

#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif

#include <windows.h>
#include <shellapi.h>

#include <string>
#include <vector>

#include "canvas.h"
#include "core.h"
#include "json.h"
#include "realtime.h"
#include "settings_core.h"
#include "startup_core.h"
#include "sync.h"
#include "sync_core.h"
#include "todo_core.h"
#include "view_core.h"

// ── 버전 ─────────────────────────────────────────────
#define DC_APP_VERSION L"1.0.45"
#define DC_APP_NAME L"바탕화면 달력"
#define DC_CONFIG_VERSION 130
#define DC_VISIBLE_RESET_VERSION 105   // v1.0.5 의 '보이는 창' 일회성 복구 기준
static_assert(DC_VISIBLE_RESET_VERSION == stc::kVisibleResetVersion, "일회성 복구 기준은 settings_core.h 와 같아야 한다");

// ── 사용자 메시지 ─────────────────────────────────────
#define WM_DC_TRAY (WM_APP + 1)
#define WM_DC_SYNC_DONE (WM_APP + 2)   // 동기화 스레드가 끝났다(SyncOutcome*)
#define WM_DC_TOAST (WM_APP + 3)       // 잠깐 뜨는 알림 지우기
#define WM_DC_RESCUE (WM_APP + 7)      // Ctrl+Alt+R·트레이 — 보이게 복구(설정을 기본값으로 되돌린다)
#define WM_DC_SHOW (WM_APP + 8)        // v1.0.33 — 두 번 실행: 창만 앞으로. **설정은 건드리지 않는다**
#define WM_DC_RT_SYNC (WM_APP + 9)     // v1.0.37 — 실시간(WebSocket)으로 서버 행이 바뀜 → 곧바로 내려받는다

// ── 타이머 ───────────────────────────────────────────
#define DC_TIMER_CLOCK 1      // 1분마다 시계·날짜 갱신
#define DC_TIMER_SYNC 2       // 주기적 동기화(20초)
#define DC_TIMER_TOAST 3      // 알림 지우기
#define DC_TIMER_FLASH 4      // 창을 다시 그려야 할 때(부드러운 갱신)
#define DC_TIMER_FIRSTLOGIN 5 // 첫 실행 — 로그인 창을 한 번 띄운다
#define DC_TIMER_STARTUP_RETRY 6   // v1.0.25 — 부팅 직후 바탕화면이 준비되면 다시 붙인다
#define DC_TIMER_HIGHLIGHT 7       // v1.0.32 — 검색에서 찾은 일정의 강조를 걷는다
#define DC_TIMER_NOTIFY 8          // v1.0.38 — 일정·할 일 알림 시각이 됐는지 20초마다 본다

// ── 화면 배치 모드 ───────────────────────────────────
enum WindowMode {
    MODE_DESKTOP = 0,  // 바탕화면에 고정(아이콘 아래)
    MODE_TOP = 1,      // 항상 위
    MODE_NORMAL = 2,   // 일반 창
};

// 클릭 통과 규칙은 view_core.h 가 갖고 있다(앱·미리보기·테스트가 같은 값).
static_assert(MODE_DESKTOP == vc::ModeDesktopValue(), "클릭 통과는 '바탕화면 고정'에서만");

// 로그·알림에 쓰는 배치 이름 — 번호만 남기면 로그를 읽을 때 헷갈린다(v1.0.14).
inline const wchar_t* ModeLabel(int mode) {
    if (mode == MODE_DESKTOP) return L"바탕화면 고정";
    if (mode == MODE_TOP) return L"항상 위";
    return L"일반 창";
}

struct Settings {
    int x = -1000000, y = -1000000;
    int w = 0, h = 0;
    int mode = MODE_NORMAL;
    int opacity = 100;      // 배경 불투명도 0~100 (0 = 배경 완전 투명, 글씨는 그대로)
    int fontScale = 100;    // 85 / 100 / 115 / 130
    // v1.0.26 — 글씨체(font_core.h 의 fc::Face). 0 = 나눔스퀘어라운드(지금까지 쓰던 기본값).
    //   기존 사용자의 설정에는 이 키가 없으므로 **없으면 0** — 화면이 바뀌지 않는다.
    //   v1.0.29 — 사용자 추가·PC 설치 폰트는 번호로 가릴 수 없어 `fontFaceKey`(문자열)를 쓴다:
    //     `round` · `pretendard` · `malgun` · `custom:<파일>` · `sys:<패밀리 이름>`
    //     번호(fontFace)도 함께 적어 두어 예전 판으로 되돌아가도 화면이 깨지지 않는다.
    int fontFace = fc::kFaceRound;
    std::wstring faceKey;   // v1.0.29 — 설정에 적힌 글씨체 키(없으면 번호만 있던 예전 설정)
    int theme = 0;          // 0 시스템, 1 라이트, 2 다크
    int textColor = 0;      // v1.0.14: 0 자동, 1 흰색, 2 검정
    bool startup = false;
    bool showHoliday = true;
    bool showTerms = true;
    bool showWeek = false;
    bool trayHintShown = false;
    bool clickThrough = false;
    std::string eventFilter = "all";   // v1.0.15: 상단 분류 칩("all" 또는 분류 id)
    bool todoPanel = false;            // v1.0.16: 할 일 패널 켜기/끄기(settings.ini 에 기억)
    // v1.0.42 — 메모 표시(기본 켜짐) · 메모 위치(tab/right/left/bottom). 꺼도 서버의 memos 는 지우지 않는다.
    bool showMemo = true;
    std::string memoPosition = "tab";
    // v1.0.20 — 세 패널(달력·할 일·일정 목록)의 **자리**와 경계 너비.
    //   panelZone[0]=달력 · [1]=할 일 · [2]=일정 목록 (vc::PanelZone 값)
    //   splitL/splitR/splitB = 왼쪽/오른쪽/아래 경계에서 잡은 너비(px, 96dpi 기준)
    int panelZone[4] = {0, 2, 3, 0};   // 달력 가운데 · 할 일 오른쪽 · 일정 목록 아래 · 메모 숨김(기본값)
    int splitL = 0, splitR = 0, splitB = 0;   // 0 = 자동(기본값으로 계산)
    int configVersion = DC_CONFIG_VERSION;
    bool migrated105 = false;
    // 로그인(표시용). 토큰은 session.dat(DPAPI) 에 따로 둔다.
    std::string syncEmail;
    std::string lastSyncLocal;      // v1.0.17: 마지막으로 동기화가 끝난 **로컬** 시각(YYYY-MM-DDTHH:MM:SS)

    bool syncHintShown = false;
};

// 화면에서 누를 수 있는 곳
struct HotRect {
    RECT rc;
    int action;
    std::string id;   // 일정 id 등
    int param = 0;
};

enum NativeAction {
    NA_NONE = 0,
    NA_PREV, NA_NEXT, NA_TODAY,
    NA_OPACITY,     // ◐ — 투명도 고르기
    NA_PIN,         // ● — 바탕화면 고정 켜기/끄기
    NA_SETTINGS,    // ⚙ — 설정 창
    NA_ADD,         // ＋ 일정
    NA_DELETE,      // 선택일 목록의 × (id)
    NA_DAY,         // 날짜 칸 (param = y*10000+m*100+d)
    NA_EVENT,       // 달력 막대 클릭 → 그 날 선택 + 목록 강조 (id)
    NA_LIST_UP, NA_LIST_DOWN,
    NA_SYNC,        // ↻ — 지금 동기화
    NA_FILTER,      // 상단 분류 칩 (id = 분류 id 또는 "all")
    NA_TODO_TOGGLE, // v1.0.16: 머리말 ☑ — 할 일 패널 켜기/끄기
    NA_TODO_ADD,    // 패널 ＋ 할 일
    NA_TODO_EDIT,   // 패널 줄 클릭 → 수정 (id)
    NA_TODO_CHECK,  // 완료 체크 네모 (id)
    NA_TODO_STAR,   // ★ 중요 (id)
    NA_TODO_DELETE, // × 삭제 (id)
    NA_TODO_FILTER, // 패널 분류 칩 (id)
    NA_CAT_MANAGE,  // v1.0.19: 달력 분류 칩 줄 끝 ⚙ — eventCategories 관리
    NA_TODO_CAT_MANAGE,  // v1.0.19: 할 일 분류 칩 줄 끝 ⚙ — todoCategories 관리
    NA_TOAST_DISMISS,    // v1.0.31: 안내 토스트를 눌렀다 → 그 자리에서 닫는다(밑의 칩은 눌리지 않는다)
    NA_SEARCH,           // v1.0.32: 머리말 🔍 — 일정 검색 창
    NA_TODO_TRASH,       // v1.0.38: 할 일 패널 🗑 — todoTrash 보관함(복구·영구 삭제)
    // v1.0.42 — 메모 탭·패널
    NA_PANEL_TAB,        // 패널 머리 탭 (param 0 할 일 · 1 메모)
    NA_MEMO_ADD,         // + 메모
    NA_MEMO_EDIT,        // 메모 줄 클릭 → 보기·수정 (id)
    NA_MEMO_TRASH,       // 🗑 메모 보관함(memoTrash)
    NA_MEMO_SEARCH,      // 🔍 메모 검색 창
    NA_EVENT_CHECK,      // v1.0.43 — 일정 목록 체크 상자: 완료↔미완료 (id)
};

struct AppState {
    HINSTANCE inst = nullptr;
    HWND hwnd = nullptr;
    HICON icon = nullptr;
    HICON iconSmall = nullptr;
    UINT dpi = 96;

    std::wstring exeDir;
    std::wstring dataDir;
    std::wstring webDir;
    std::wstring settingsPath;
    std::wstring cachePath;     // v1.0.10 이하의 일정 캐시(있으면 한 번 옮긴다)
    std::wstring docPath;       // document.json — 일정 문서(UTF-8 JSON)
    std::wstring sessionPath;   // session.dat — DPAPI 로 암호화한 로그인

    Settings st;

    bool engineStarted = false;
    bool exiting = false;
    bool trayAdded = false;
    bool pinnedDesktop = false;
    bool dragging = false;
    bool recreating = false;
    bool hotkeyRegistered = false;
    // v1.0.16 — 테두리 크기 조절을 시스템에 맡기지 않고 직접 한다.
    //   v1.0.18 — 끌기(창 옮기기)도 직접 한다. 둘 다 "시작 사각형 + 커서 이동량"으로만 계산한다.
    int resizeEdge = 0;                       // vc::EdgeCode (0 = 아님)
    // v1.0.20 — 패널 경계(스플리터) 끌기. 1=왼쪽 · 2=오른쪽 · 3=아래
    int splitEdge = 0;
    int splitHover = 0;
    int splitStartL = 0, splitStartR = 0, splitStartB = 0;
    POINT splitStartCursor{0, 0};
    RECT resizeStartRect{0, 0, 0, 0};
    POINT resizeStartCursor{0, 0};
    UINT taskbarCreatedMsg = 0;

    // 네이티브 화면
    int monthShift = 0;             // 0 = 이번 달
    dc::Date selected;
    // v1.0.44 — 이전달/다음달 칸을 눌러 달이 넘어간 직후의 더블클릭을 그 날짜로 처리하기 위한 기록
    bool lastMonthSwitchClick = false;
    dc::Date lastMonthSwitchDay;
    RECT lastMonthSwitchRc{0, 0, 0, 0};
    DWORD lastMonthSwitchTick = 0;
    std::vector<HotRect> hots;
    RECT hoverRect{0, 0, 0, 0};
    RECT hoverRow{0, 0, 0, 0};
    dc::Canvas canvas;
    bool painted = false;
    int listScroll = 0;             // 선택일 목록 스크롤(줄 단위)
    // v1.0.32 — 검색에서 찾은 일정: 그 날로 이동해 목록에서 잠깐 강조해 보여 준다.
    std::string highlightId;
    DWORD highlightUntil = 0;
    int todoScroll = 0;             // v1.0.16: 할 일 패널 스크롤(줄 단위)
    std::string todoFilter = "all"; // v1.0.16: 패널 분류 칩(켜 둔 동안만)
    int memoScroll = 0;             // v1.0.42: 메모 패널 스크롤
    int panelTab = 1;               // v1.0.42: 공유 패널 탭 (0 할 일 · 1 메모 — 새 기능이라 메모부터)

    // 알림(잠깐 뜨는 한 줄)
    std::wstring toast;
    DWORD toastUntil = 0;

    // 문서 (secretary_state.data 전체 — events 만 우리가 고친다)
    dc::Json doc;
    bool docLoaded = false;
    bool docDirty = false;          // events 영역에 아직 못 올린 변경이 있는가
    bool todoDirty = false;         // v1.0.16: todos 영역에 아직 못 올린 변경이 있는가
    bool memoDirty = false;         // v1.0.42: memos/memoTrash 에 아직 못 올린 변경이 있는가
    int docRevision = 0;            // 이 PC 에서 바꾼 횟수 — 동기화 도중 바뀌었는지 판단
    std::string localStamp;         // meta.domains.events — 마지막으로 반영/올린 시각
    std::vector<std::string> changedEventIds;   // v1.0.23: 이 PC 에서 고친 일정 id(올릴 때 이김)
    std::vector<dc::EventView> monthEvents;
    std::vector<dc::EventView> dayEvents;
    bool anniversaryList = false;   // v1.0.23: 기념일 칩 → 목록이 '다가오는 기념일'인가

    // 동기화
    dc::Session session;
    int syncState = 0;              // 0 로컬만 · 1 동기화 중 · 2 동기화됨 · 3 오류
    std::wstring syncMessage;
    std::string lastSyncAt;         // 서버 문서의 영역 시각(UTC)
    std::string lastRowUpdatedAt;   // v1.0.41: 마지막으로 본 secretary_state 행의 updated_at — 가벼운 확인(select=updated_at)용
    bool syncBusy = false;
    bool syncManual = false;
    DWORD lastSyncTick = 0;
    DWORD syncRequestedTick = 0;
    bool rtSyncPending = false;     // v1.0.37 — 동기화 중에 온 실시간 알림: 끝나면 곧바로 한 번 더

    // 바탕화면 고정 상태 (v1.0.14 — 자식 창이 아니라 **소유자 + 맨 아래 정렬**)
    HWND pinParent = nullptr;      // 소유자(Progman/WorkerW) — GWLP_HWNDPARENT
    HWND pinInsertAfter = nullptr; // z 순서 기준 창(배경 WorkerW) 또는 nullptr(맨 아래)
    bool pinLayered = false;
    bool pinVerified = false;      // 붙인 뒤 실제로 화면에 보이는지 확인했는가
    bool pinCovered = false;       // 다른 창에 가려져 보이지 않는가

    // 바탕화면 밝기 — 배경이 거의 투명할 때 글자색을 정하는 데 쓴다(시작할 때 한 번 잰다).
    bool desktopDark = true;
    int desktopLuma = -1;

    // ── v1.0.25 — 부팅 자동 실행 진단 ──────────────────
    //   `--startup` 으로 켜졌는가. 부팅 직후에는 Progman/WorkerW 가 아직 없을 수 있어
    //   바탕화면 붙이기를 몇 번 다시 시도한다(성공하면 원래 배치로 돌아간다).
    bool launchedAtBoot = false;
    int startupRetries = 0;      // 지금까지 다시 붙여 본 횟수
    bool bootPinRetry = false;   // 이번 시도가 '부팅 재시도'인가
    int bootIntentMode = -1;     // 부팅 때 사용자가 골라 둔 배치(-1 = 없음)
    bool cwdChanged = false;     // v1.0.25 — 작업 폴더를 실행 파일 폴더로 바꿨는가(진단)
    bool startupFailed = false;  // v1.0.25 — 자동 실행 등록에 실패(트레이가 생긴 뒤 알린다)
    std::wstring cwdBefore;

    // ── v1.0.33 — 부팅 직후 화면 미구성에서 창 사각형을 덮어쓰지 않기 ─────
    //   `savedGeometry` = 사용자가 마지막으로 정한(설정 파일에 있는) 창 사각형.
    //   `geomGuarded` = 지금 창 사각형을 아직 저장하면 안 된다(지금 화면이 임시일 수 있다).
    //     → SettingsSave 는 이때 savedGeometry 를 적는다. 사용자가 직접 옮기거나 크기를 바꾸면 풀린다.
    vc::WinRect savedGeometry;
    bool geomGuarded = false;
    bool geomRefitPending = false;
    // 읽지 못한 settings.ini 를 덮어쓰기 전에 보관했는가
    bool settingsDamaged = false;
    bool settingsBadKept = false;

    std::wstring statusLine;
};

extern AppState g_app;

// scale.h
int Dp(int value);
UINT CurrentDpi();
UINT DpiOfWindow(HWND hwnd);

// util.cpp
std::wstring Utf8ToWide(const std::string& s);
std::string WideToUtf8(const std::wstring& s);
std::wstring ExePath();
std::wstring ExeDirOf(const std::wstring& exePath);
std::wstring JoinPath(const std::wstring& a, const std::wstring& b);
bool DirExists(const std::wstring& path);
bool EnsureDir(const std::wstring& path);
bool FileExists(const std::wstring& path);
bool WriteAllBytes(const std::wstring& path, const void* data, size_t size);
bool ReadAllBytes(const std::wstring& path, std::vector<unsigned char>* out);
bool ReadAllTextUtf8(const std::wstring& path, std::string* out);
bool WriteAllTextUtf8(const std::wstring& path, const std::string& text);
std::wstring LocalAppDataDir();
std::wstring NowStamp();
std::wstring FormatDateKo(const dc::Date& d);
std::wstring FormatMonthKo(int y, int m);
const wchar_t* WeekdayKo(int w);

// bootlog.cpp
void LogInit();
void LogLine(const wchar_t* fmt, ...);
std::wstring LogFilePath();

// settings.cpp
void SettingsLoad();
void SettingsSave();
void SettingsResetWindow();
// v1.0.33 — 창 사각형 저장 규칙(부팅 직후 화면 미구성 방어)
vc::WinRect SettingsGeometryToStore();   // 설정에 적을 창 사각형(가드 중이면 저장값)
void SettingsAdoptLiveGeometry();        // 지금 창 사각형을 새 저장값으로 삼는다(사용자가 직접 옮김·크기 변경)

// desktop_layer.cpp — 바탕화면 아이콘 아래 레이어에 붙이기
bool DesktopLayerPin(HWND hwnd);
bool DesktopLayerUnpin(HWND hwnd);

// webassets.cpp — Edge 로 열 '일정수첩 전체 화면' 파일 꺼내기
bool WebPrepareAssets();

// store.cpp — 일정 문서 보관(다른 영역 todos·memos 도 그대로 보관)
bool StoreLoadDoc();     // document.json → g_app.doc (없으면 cache.tsv 에서 한 번 옮긴다)
bool StoreSaveDoc();     // g_app.doc → document.json
void StoreApplyRemote(const dc::Json& remote, bool dropped);   // 서버 문서 반영

// v1.0.23 — 이 PC 에서 **고친** 일정 id 기록(작은 파일). 올릴 때 id 가 겹치면 이 id 만 이 PC 것이 이긴다.
void EventChangesLoad();
void EventChangeNote(const std::string& id);
void EventChangesClear();
void StoreTouchLocal();  // 수정 시각 갱신

// window.cpp
bool WindowCreate();
void WindowShow();
void WindowEnsureTodoPanelWidth();   // v1.0.16 — 패널이 보이도록 창을 넓힌다
int WindowEdgeAtCursor();             // v1.0.16 — 지금 커서가 창의 어느 테두리 위인가
void SampleDesktopLuminance();   // 바탕화면 밝기 재기(투명도가 낮을 때 글자색 결정)
bool WindowPinLooksVisible();    // 바탕화면 고정 뒤 실제로 보이는지 확인
void WindowApplyMode(bool announce = false);
void WindowApplyOpacity();
void WindowRepaint();
void WindowRescue(const wchar_t* why = nullptr);
void WindowApplyClickThrough();
void WindowToggleClickThrough(bool announce);
void WindowRegisterHotkey();
void SetStatus(const wchar_t* text, int ms = 4000);
void ShowContextMenu(int screenX, int screenY);
void TrayAdd();
void TrayRemove();
void TrayUpdateTip();
void OpenInEdge();
void ToggleStartup(bool enable);
bool IsStartupEnabled();
// v1.0.25 — 자동 실행(부팅 시 시작). 판정은 startup_core.h, 레지스트리는 startup.cpp.
bool StartupWrite(bool enable, std::wstring* error);
sc::StartupState StartupQuery(std::wstring* command, bool* registeredOut = nullptr);
// v1.0.26 — Run 값 + 시작프로그램 바로가기를 **함께** 본 등록 상태.
sc::Registration StartupRegistration();
void StartupClearMarkOfTheWeb();   // 내려받은 파일 표시(Zone.Identifier) 지우기
std::wstring StartupStatusLine();
const wchar_t* StartupStateName();
void StartupLog(const wchar_t* phase);      // 진단 한 줄(레지스트리·경로·인자·Windows 시작 앱·작업 폴더)
void StartupEnsure(const wchar_t* why);     // 설정은 켜져 있는데 등록이 틀렸으면 스스로 고친다
void BalloonNotify(const wchar_t* title, const wchar_t* text);
void ShowAboutBox();
void ShowLogInExplorer();

// native_view.cpp
bool SystemUsesDarkTheme();
void NativeLayout();
void NativeDraw(dc::Canvas& canvas, int width, int height);
void NativeHitTest(int x, int y, int* action, std::string* id, int* param);
void NativeActivate(int action, const std::string& id, int param);
void NativeRefreshEvents();
void NativeWheel(int delta);          // 격자 위 → 달 이동, 목록 위 → 목록 스크롤
int NativeSplitAt(int x, int y);      // v1.0.20 — 경계(스플리터) 위인가: 1 왼쪽 · 2 오른쪽 · 3 아래
int NativeSplitWidth(int which);      // v1.0.20 — 지금 잡힌 기둥 너비·아래 줄 높이(끌기 시작값)
bool NativeIsHeaderArea(int x, int y); // 머리말 빈 곳은 창을 끄는 손잡이

// fonts.cpp — 내장 글꼴 등록 · 설정에서 고른 글씨체
void EmbeddedFontsLoad();
bool EmbeddedFontsReady();
int UiFace();                      // 지금 고른 글씨체(fc::Face)
int UiFaceSet(int face);           // 글씨체 바꾸기 — 쓸 수 없으면 기본으로 되돌린다
bool UiFaceAvailable(int face);    // 그 글씨체를 지금 그릴 수 있는가
const wchar_t* UiFaceName(bool bold);
int UiFaceWeight(bool bold);
// v1.0.29 — 사용자 추가 폰트·PC 설치 폰트
std::wstring CustomFontsDir();                  // 사용자 데이터 폴더의 fonts/
int UiFaceCount();                              // 설정 목록의 글씨체 수
int UiFaceIdAt(int index);                      // 목록 순서 → 글씨체 id
const wchar_t* UiFaceLabelOf(int face);          // 목록에 보이는 이름("추가 — 내폰트" 등)
int UiFaceKindOf(int face);                     // fc::kKindBuiltin / Custom / System
bool UiFaceCanRemove(int face);                  // 사용자가 추가한 폰트인가(지울 수 있다)
std::wstring UiFaceKeyOf(int face);             // 설정에 적는 키
int UiFaceFindByKey(const std::wstring& key);    // 키 → 글씨체 id (-1 = 없음)
int UiFaceResolveSetting(const std::wstring& key, int legacyId);   // 설정 → 지금 글씨체
int UiFaceAddFromFile(const wchar_t* srcPath, std::wstring* error, std::wstring* note);
int UiFaceRemove(int face, std::wstring* error);  // 지운 뒤의 지금 글씨체 id
void UiFaceEnsureInk(int face);                  // 추가·설치 폰트의 막대 잉크를 (처음 한 번) 잰다

// dialogs.cpp
bool DialogAddEvent(HWND owner, const dc::Date& date);
bool DialogEventEdit(HWND owner, const dc::Date& date, const std::string& eventId,
                     bool* deleted = nullptr);   // v1.0.17 — 기존 일정 수정
// v1.0.45 — 반복 일정 삭제 범위 고르기: 0 취소 · 1 이 회차만 · 2 전체 반복
int DialogDeleteRepeatChoice(HWND owner, const std::string& titleUtf8, const std::string& dateIso);
bool DialogSettings(HWND owner);
bool DialogLogin(HWND owner);
bool DialogTodoEdit(HWND owner, const std::string& todoId);   // v1.0.16 — 빈 id 면 추가
bool DialogManageCategories(HWND owner);                       // v1.0.16 — eventCategories 관리
bool DialogManageTodoCategories(HWND owner);                    // v1.0.19 — todoCategories 관리
// v1.0.32 — 일정 검색(제목·메모·분류·날짜). 찾은 일정이 있으면 true 와 그 id·날짜를 돌려준다.
bool DialogEventSearch(HWND owner, std::string* eventId, dc::Date* date);
// v1.0.38 — 할 일 보관함(todoTrash) — 복구·영구 삭제·전체 비우기. 바뀐 것이 있으면 true.
bool DialogTodoTrash(HWND owner);
// v1.0.42 — 메모 보기·수정(빈 id 면 새 메모) · 메모 검색(고른 id 를 돌려준다) · 메모 보관함(memoTrash)
bool DialogMemoEdit(HWND owner, const std::string& memoId);
bool DialogMemoSearch(HWND owner, std::string* memoId);
bool DialogMemoTrash(HWND owner);

// notify.cpp — v1.0.38 Windows 알림(일정·할 일)
void NotifyInit();
void NotifyCheckNow();

// sync_job.cpp — 동기화 한 번(백그라운드 스레드)
struct SyncOutcome {
    bool ok = false;
    bool pushed = false;
    bool adopted = false;
    bool eventsPushed = false;     // v1.0.16: 이번에 올린 영역
    bool todosPushed = false;
    bool memosPushed = false;       // v1.0.42
    int dropped = 0;
    int revision = 0;               // 동기화를 시작할 때의 docRevision
    std::string eventsAtStart;      // v1.0.17: 동기화 중에 그 영역이 바뀌었는지 따로 본다
    std::string todosAtStart;
    std::string memosAtStart;
    bool changed = false;           // v1.0.17: 서버에서 받은 내용이 화면과 달랐는가
    bool clearChanged = false;      // v1.0.23: 올리기/받기 뒤 '이 PC 에서 고친 id' 기록을 비운다
    std::string rowUpdatedAt;       // v1.0.37: 이번에 올린 행의 updated_at — 실시간 에코를 거르는 데 쓴다
    std::string message;
    std::string stamp;
    std::string accessToken, refreshToken, userId;
    long long expiresAtMs = 0;
    dc::Json doc;
};

void SyncStart(bool manual);
bool SyncBusy();
void SyncHandleOutcome(SyncOutcome* outcome);
void SyncMaybeRefreshToken();   // 만료가 가까우면 미리 새로 고침(UI 스레드, 짧게)

// util.cpp — 로컬 시각(YYYY-MM-DDTHH:MM:SS)
std::string LocalNowIso();

// ── v1.0.20: 지금 배치(세 패널의 자리·경계 너비) ────────────
//   설정(settings.ini)에 있는 값을 vc::PanelLayout 으로 옮기고, 규칙에 맞게 바로잡는다.
inline vc::PanelLayout CurrentPanelLayout() {
    vc::PanelLayout L;
    for (int i = 0; i < vc::kPanelCount; i++) L.zone[i] = g_app.st.panelZone[i];
    L.splitL = g_app.st.splitL;
    L.splitR = g_app.st.splitR;
    L.splitB = g_app.st.splitB;
    return vc::NormalizeLayout(L);
}

// 배치를 바꾸고 설정에 남긴다(규칙에 맞게 바로잡은 값을 돌려준다).
inline vc::PanelLayout ApplyPanelLayout(const vc::PanelLayout& want) {
    vc::PanelLayout L = vc::NormalizeLayout(want);
    for (int i = 0; i < vc::kPanelCount; i++) g_app.st.panelZone[i] = L.zone[i];
    g_app.st.todoPanel = (L.zone[vc::kPanelTodo] != vc::ZoneHidden);   // ☑ 토글과 같은 뜻
    g_app.st.splitL = L.splitL;
    g_app.st.splitR = L.splitR;
    g_app.st.splitB = L.splitB;
    SettingsSave();
    NativeRefreshEvents();
    WindowRepaint();
    return L;
}
