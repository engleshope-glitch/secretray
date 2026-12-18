#include "app.h"

#include <commctrl.h>
#include <objbase.h>

#include <string>

#include "resource.h"

namespace {

LONG WINAPI CrashFilter(EXCEPTION_POINTERS* info) {
    DWORD code = info && info->ExceptionRecord ? info->ExceptionRecord->ExceptionCode : 0;
    LogLine(L"치명적 예외: 0x%08lX", code);
    return EXCEPTION_EXECUTE_HANDLER;
}

void EnableDpiAwareness() {
    typedef BOOL(WINAPI * PFN_SetProcessDpiAwarenessContext)(DPI_AWARENESS_CONTEXT);
    HMODULE user32 = GetModuleHandleW(L"user32.dll");
    if (user32) {
        auto fn = reinterpret_cast<PFN_SetProcessDpiAwarenessContext>(
            reinterpret_cast<void*>(GetProcAddress(user32, "SetProcessDpiAwarenessContext")));
        if (fn) fn(reinterpret_cast<DPI_AWARENESS_CONTEXT>(-4));   // PER_MONITOR_AWARE_V2
    }
}

// v1.0.25 — 부팅 자동 실행에서 바탕화면이 아직 없을 때 잠시 기다린다.
//   Run 키로 켜진 프로그램은 Explorer 가 뜨는 도중에 시작될 수 있고, 그때는 Progman/WorkerW 가
//   아직 없다. 없는데 붙이려 하면 '항상 위'로 굳어 버려 사용자 눈에는 '자동 실행이 안 된 것'과
//   같다. 창을 만들기 전(메시지 루프 전)에만 쓰므로 기다려도 화면이 멈추지 않는다.
bool WaitForShellReady(int timeoutMs) {
    const DWORD started = GetTickCount();
    int waited = 0;
    for (;;) {
        HWND progman = FindWindowW(L"Progman", nullptr);
        HWND defView = progman ? FindWindowExW(progman, nullptr, L"SHELLDLL_DefView", nullptr) : nullptr;
        HWND worker = FindWindowW(L"WorkerW", nullptr);
        if (progman && (defView || worker)) {
            if (waited > 0) {
                LogLine(L"부팅 자동 실행: 바탕화면 준비를 %dms 기다렸습니다 (Progman=%p DefView=%p WorkerW=%p)",
                        waited, progman, defView, worker);
            }
            return true;
        }
        const DWORD elapsed = GetTickCount() - started;
        if (static_cast<int>(elapsed) >= timeoutMs) {
            LogLine(L"부팅 자동 실행: %dms 동안 기다렸지만 바탕화면이 준비되지 않았습니다 "
                    L"(Progman=%p DefView=%p WorkerW=%p) — 잠시 뒤 다시 붙여 봅니다",
                    waited, progman, defView, worker);
            return false;
        }
        Sleep(100);
        waited += 100;
    }
}

}  // namespace

int WINAPI wWinMain(HINSTANCE hInst, HINSTANCE hPrev, LPWSTR cmdLine, int showCmd) {
    (void)hPrev;
    (void)cmdLine;
    (void)showCmd;

    g_app.inst = hInst;
    g_app.exeDir = ExeDirOf(ExePath());
    g_app.dataDir = LocalAppDataDir();
    EnsureDir(g_app.dataDir);
    g_app.cachePath = JoinPath(g_app.dataDir, L"cache.tsv");       // v1.0.10 이하에서 옮겨 온다
    g_app.docPath = JoinPath(g_app.dataDir, L"document.json");
    g_app.sessionPath = JoinPath(g_app.dataDir, L"session.dat");
    g_app.settingsPath = JoinPath(g_app.dataDir, L"settings.ini");
    g_app.webDir = JoinPath(g_app.dataDir, L"web");

    // v1.0.25 — 부팅 자동 실행은 **작업 폴더가 C:\Windows\System32** 에서 시작된다.
    //   지금 코드에 상대 경로는 없지만(모든 경로가 ExePath·LOCALAPPDATA 기준), 한 곳이라도
    //   실수로 상대 경로가 들어오면 부팅에서만 깨진다. 시작할 때 실행 파일 폴더로 맞추고
    //   바꾸기 전 값을 로그에 남긴다(진단용).
    g_app.launchedAtBoot = sc::LaunchHasStartupArg(cmdLine ? cmdLine : L"");
    {
        wchar_t cwdBefore[MAX_PATH * 2] = {0};
        GetCurrentDirectoryW(MAX_PATH * 2, cwdBefore);
        if (!g_app.exeDir.empty() && sc::WorkingDirectoryDiffers(cwdBefore, g_app.exeDir)) {
            SetCurrentDirectoryW(g_app.exeDir.c_str());
            g_app.cwdChanged = true;
            g_app.cwdBefore = cwdBefore;
        }
    }

    // 중복 실행 — 이미 떠 있으면 그 창만 앞으로 보여 주고 끝난다(설정은 건드리지 않는다).
    //   v1.0.26 — 부팅 때 Run 키와 시작프로그램 바로가기가 **둘 다** 켜면 두 프로세스가 거의 동시에
    //   시작한다. 진 쪽은 이긴 쪽의 창이 아직 없을 수 있어(창을 만들기 전), 잠시 기다렸다 다시 찾는다.
    // 겹쳐 실행 판별용 이름은 **판이 올라가도 그대로 둔다** — 예전 판이 떠 있는데 새 판을 켜도
    // "이미 실행 중"으로 알아채야 하기 때문이다(v1.0.34).
    HANDLE once = CreateMutexW(nullptr, FALSE, L"Local\\DesktopCalendar.v1.0.33");
    if (once && GetLastError() == ERROR_ALREADY_EXISTS) {
        HWND existing = nullptr;
        const int waitMs = g_app.launchedAtBoot ? 2000 : 4000;
        for (int i = 0; i < waitMs / 100 && !existing; i++) {   // 최대 4초 — 창이 뜨기를 기다린다
            existing = FindWindowW(L"DesktopCalendarV133Wnd", nullptr);
            if (existing) break;
            Sleep(100);
        }
        LogInit();
        // v1.0.33 — **이 경로가 제보 증상의 주원인이었다.**
        //   v1.0.32 까지는 이긴 쪽에게 `WM_DC_RESCUE`(보이게 복구)를 보냈는데, 그 함수는
        //   투명도를 100%로 되돌리고 배치를 '일반 창'으로 바꾸고 창 위치·크기를 기본값으로
        //   되돌린 뒤 **그대로 저장**한다(사람이 틀릴 때만 쓰려고 만든 함수였다).
        //   그래서 **윈도우를 시작할 때마다** 사용자의 창 위치·크기·투명도·배치가
        //   초기값으로 돌아갔다. 이제 두 번째 프로세스는 설정을 건드리지 않는다.
        switch (sc::DuplicateLaunchAction(g_app.launchedAtBoot, existing != nullptr)) {
            case sc::kDuplicateQuietExit:
                LogLine(L"부팅 자동 실행이 두 번 걸렸습니다(Run 키 + 시작프로그램) — 이미 떠 있는 창을 그대로 두고 종료합니다(설정 유지)");
                break;
            case sc::kDuplicateShowWindow:
                LogLine(L"이미 실행 중 — 그 창을 앞으로 가져옵니다(중복 실행 · 설정은 그대로)");
                PostMessageW(existing, WM_DC_SHOW, 0, 0);
                break;
            case sc::kDuplicateNothing:
            default:
                LogLine(L"이미 실행 중입니다(창을 찾지 못했습니다) — 이번 실행은 끝냅니다");
                break;
        }
        if (once) CloseHandle(once);
        return 0;
    }
    {
        const wchar_t* kOldClasses[] = {L"DesktopCalendarV132Wnd", L"DesktopCalendarV131Wnd", L"DesktopCalendarV130Wnd", L"DesktopCalendarV127Wnd", L"DesktopCalendarV126Wnd", L"DesktopCalendarV125Wnd", L"DesktopCalendarV124Wnd", L"DesktopCalendarV122Wnd", L"DesktopCalendarV121Wnd", L"DesktopCalendarV120Wnd", L"DesktopCalendarV119Wnd", L"DesktopCalendarV118Wnd", L"DesktopCalendarV117Wnd", L"DesktopCalendarV116Wnd", L"DesktopCalendarV115Wnd", L"DesktopCalendarV114Wnd", L"DesktopCalendarV113Wnd", L"DesktopCalendarV112Wnd", L"DesktopCalendarV111Wnd", L"DesktopCalendarV110Wnd", L"DesktopCalendarV109Wnd",
                                        L"DesktopCalendarV108Wnd", L"DesktopCalendarV107Wnd",
                                        L"DesktopCalendarV106Wnd", L"DesktopCalendarV105Wnd",
                                        L"DesktopCalendarV104Wnd"};
        for (const wchar_t* cls : kOldClasses) {
            HWND older = FindWindowW(cls, nullptr);
            if (!older) continue;
            DWORD pid = 0;
            GetWindowThreadProcessId(older, &pid);
            PostMessageW(older, WM_CLOSE, 0, 0);
            bool ended = false;
            if (pid) {
                HANDLE proc = OpenProcess(SYNCHRONIZE, FALSE, pid);
                if (proc) {
                    ended = WaitForSingleObject(proc, 4000) == WAIT_OBJECT_0;
                    CloseHandle(proc);
                }
            }
            for (int i = 0; i < 20 && IsWindow(older); i++) Sleep(100);
            LogInit();
            LogLine(L"이전 버전 창을 닫았습니다(%s) — PID %lu · 프로세스 %s", cls, pid,
                    ended ? L"종료됨" : L"아직 살아 있음");
            break;
        }
    }

    LogInit();
    LogLine(L"프로그램 시작 — 바탕화면 달력 v" DC_APP_VERSION L" (네이티브 렌더러)");
    LogLine(L"시작 방식: %s · 명령줄=%.200s", g_app.launchedAtBoot ? L"부팅 자동 실행(--startup)" : L"직접 실행",
            cmdLine ? cmdLine : L"");
    // v1.0.26 — 내려받은 실행 파일의 '인터넷에서 받음' 표시를 지운다.
    //   표시가 남아 있으면 부팅 때 SmartScreen 이 **조용히** 막을 수 있다(사용자는 "자동 실행이
    //   안 된다"고만 느낀다). 사용자가 한 번 직접 켠 이 순간이 지울 수 있는 유일한 기회다.
    StartupClearMarkOfTheWeb();
    if (g_app.cwdChanged) {
        LogLine(L"작업 폴더를 실행 파일 폴더로 바꿨습니다: \"%s\" → \"%s\"", g_app.cwdBefore.c_str(),
                g_app.exeDir.c_str());
    }
    // v1.0.20 — 둥근 글꼴(나눔스퀘어라운드)을 실행 파일 리소스에서 이 프로세스에 등록한다.
    //   화면·대화상자를 만들기 전에 해야 CreateFont 가 그 글꼴을 찾는다. 실패하면 맑은 고딕.
    EmbeddedFontsLoad();
    SetUnhandledExceptionFilter(CrashFilter);

    EnableDpiAwareness();
    // v1.0.14: 일정 추가·설정 창의 날짜/시각 고르는 칸(DateTimePicker)을 쓰려면 공용 컨트롤 초기화가 필요하다.
    INITCOMMONCONTROLSEX icc = {sizeof(icc), ICC_DATE_CLASSES | ICC_STANDARD_CLASSES | ICC_WIN95_CLASSES};
    InitCommonControlsEx(&icc);
    HRESULT hr = CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED | COINIT_DISABLE_OLE1DDE);
    LogLine(L"COM 초기화: 0x%08lX", static_cast<unsigned long>(hr));

    g_app.icon = static_cast<HICON>(LoadImageW(hInst, MAKEINTRESOURCEW(IDI_APP), IMAGE_ICON,
                                               GetSystemMetrics(SM_CXICON),
                                               GetSystemMetrics(SM_CYICON), LR_DEFAULTCOLOR));
    g_app.iconSmall = static_cast<HICON>(LoadImageW(hInst, MAKEINTRESOURCEW(IDI_APP), IMAGE_ICON,
                                                    GetSystemMetrics(SM_CXSMICON),
                                                    GetSystemMetrics(SM_CYSMICON), LR_DEFAULTCOLOR));
    if (!g_app.icon) LogLine(L"아이콘을 읽지 못했습니다 (계속 실행)");

    SYSTEMTIME now;
    GetLocalTime(&now);
    g_app.selected = dc::Date{now.wYear, now.wMonth, now.wDay};

    SettingsLoad();
    // v1.0.26 — 설정에 저장된 글씨체를 적용한다(내장 등록은 위에서 이미 끝났다).
    //   쓸 수 없는 값이면 기본 글씨체로 되돌리고, 되돌린 값을 설정에 남긴다.
    //   v1.0.29 — 사용자 추가·PC 설치 폰트까지 담는 `fontFaceKey` 를 먼저 보고, 없으면 예전 번호.
    g_app.st.fontFace = UiFaceResolveSetting(g_app.st.faceKey, g_app.st.fontFace);
    g_app.st.faceKey = UiFaceKeyOf(g_app.st.fontFace);
    LogLine(L"글씨체: %s(%d · %s)", UiFaceLabelOf(g_app.st.fontFace), g_app.st.fontFace,
            g_app.st.faceKey.c_str());
    // v1.0.25 — 자동 실행 등록 상태를 **실제로 부팅 때 켜지는지**로 판단하고, 설정은 켜져 있는데
    //   등록이 없거나 옛 경로·옛 형식이면 여기서 스스로 고친다(압축을 새 폴더에 푼 뒤가 흔한 경우).
    StartupEnsure(L"프로그램 시작");
    StartupLog(L"시작");
    if (dc::SessionLoad(g_app.sessionPath, &g_app.session)) {
        LogLine(L"저장된 로그인을 불러왔습니다 — %s", Utf8ToWide(g_app.session.email).c_str());
    } else {
        g_app.session = dc::Session();
    }
    dc::RtPublishSession();   // v1.0.37 — 실시간 수신 스레드가 볼 로그인 사본

    if (!WindowCreate()) {
        // 부팅 자동 실행에서는 조용히 실패한다 — 로그만 남긴다(아무도 없는 화면에 팝업을 띄우지 않는다).
        LogLine(L"창 생성 실패 — 종료합니다");
        if (!g_app.launchedAtBoot) {
            MessageBoxW(nullptr,
                        L"달력 창을 만들지 못했습니다.\n\n실행 기록을 확인해 주세요:\n"
                        L"%LOCALAPPDATA%\\DesktopCalendar\\desktop_calendar.log",
                        L"바탕화면 달력", MB_OK | MB_ICONERROR);
        }
        return 1;
    }
    g_app.dpi = DpiOfWindow(g_app.hwnd);

    // 창이 아직 화면에 올라가지 않았을 때 그 자리의 바탕화면 밝기를 재 둔다.
    //   투명도가 낮으면 글자색을 바탕화면에 맞춰 고르는 데 쓴다(v1.0.13).
    SampleDesktopLuminance();

    // 실행 즉시 달력 — 스플래시·'여는 중' 화면이 없다.
    WebPrepareAssets();
    // v1.0.25 — 부팅 직후에는 바탕화면(Progman/WorkerW)이 아직 없을 수 있다.
    //   자동 실행일 때만, 최대 3초까지 조용히 기다린다(그래도 없으면 아래에서 '항상 위'로 뜨고,
    //   타이머로 다시 붙여 본다 — WindowApplyMode).
    if (g_app.launchedAtBoot && g_app.st.mode == MODE_DESKTOP) WaitForShellReady(8000);
    if (g_app.launchedAtBoot && g_app.st.mode == MODE_DESKTOP) g_app.bootIntentMode = MODE_DESKTOP;
    WindowShow();
    TrayAdd();
    WindowApplyMode();
    if (g_app.st.mode == MODE_NORMAL) {
        SetForegroundWindow(g_app.hwnd);
        SetWindowPos(g_app.hwnd, HWND_TOPMOST, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
        SetWindowPos(g_app.hwnd, HWND_NOTOPMOST, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
    } else if (g_app.st.mode == MODE_TOP) {
        SetForegroundWindow(g_app.hwnd);
    }

    StoreLoadDoc();
    NativeRefreshEvents();
    WindowRepaint();
    NotifyInit();       // v1.0.38 — 중복 방지 기록을 불러온다(알림 타이머보다 먼저)
    NotifyCheckNow();   // 시작 직후 한 번 — 꺼 두었던 사이 도래한 알림을 잡아 준다
    LogLine(L"창 표시 완료 (%dx%d · 투명도 %d%%)", g_app.st.w, g_app.st.h, g_app.st.opacity);
    StartupLog(L"창 표시");
    if (g_app.startupFailed) {
        g_app.startupFailed = false;
        BalloonNotify(L"시작프로그램을 등록하지 못했습니다",
                      L"설정(⚙)에서 'Windows 시작 시 자동 실행'을 다시 눌러 주세요.\n"
                      L"실행 기록에 원인이 남아 있습니다.");
    }

    SetTimer(g_app.hwnd, DC_TIMER_CLOCK, 60000, nullptr);
    SetTimer(g_app.hwnd, DC_TIMER_SYNC, 20000, nullptr);
    SetTimer(g_app.hwnd, DC_TIMER_NOTIFY, 20000, nullptr);   // v1.0.38 — 일정·할 일 알림
    TrayUpdateTip();

    if (g_app.session.valid()) {
        SyncStart(false);
    } else if (!g_app.st.syncHintShown) {
        // 웹 위젯의 로그인(localStorage)은 네이티브로 옮길 수 없다 — 첫 한 번만 로그인 창을 띄운다.
        g_app.st.syncHintShown = true;
        SettingsSave();
        SetTimer(g_app.hwnd, DC_TIMER_FIRSTLOGIN, 1200, nullptr);
    }
    // v1.0.37 — 실시간(WebSocket) 수신 스레드. 로그인 전이면 로그인을 기다렸다가 붙는다.
    dc::RtStart();

    MSG msg;
    while (GetMessageW(&msg, nullptr, 0, 0)) {
        TranslateMessage(&msg);
        DispatchMessageW(&msg);
    }
    // v1.0.37 — 실시간 수신 스레드부터 정리하고 끝낸다.
    dc::RtStop();
    LogLine(L"프로그램 종료");
    if (once) CloseHandle(once);
    CoUninitialize();
    return 0;
}
