#include "app.h"

#include <cstdarg>
#include <cstdio>

#include <shlwapi.h>

namespace {

FILE* g_logExe = nullptr;
FILE* g_logLocal = nullptr;
std::wstring g_logPath;        /* 주 로그(실행 파일 옆 또는 AppData) */
std::wstring g_logExePath;
std::wstring g_logLocalPath;

void WriteLine(FILE* f, const wchar_t* text) {
    if (!f) return;
    std::string utf8 = WideToUtf8(text);
    fwrite(utf8.data(), 1, utf8.size(), f);
    fwrite("\r\n", 1, 2, f);
    fflush(f);
}

}  // namespace

void LogInit() {
    if (g_logExe || g_logLocal) return;

    // ① 실행 파일 옆 (설치 폴더가 쓰기 가능하면 여기 — 김진현 님이 찾기 쉽다)
    std::wstring exeLog = JoinPath(g_app.exeDir, L"desktop_calendar.log");
    g_logExePath = exeLog;
    g_logExe = _wfopen(exeLog.c_str(), L"ab");
    if (g_logExe) g_logPath = exeLog;

    // ② %LOCALAPPDATA%\DesktopCalendar (항상 쓰기 가능)
    std::wstring localDir = LocalAppDataDir();
    EnsureDir(localDir);
    std::wstring localLog = JoinPath(localDir, L"desktop_calendar.log");
    g_logLocalPath = localLog;
    g_logLocal = _wfopen(localLog.c_str(), L"ab");
    if (!g_logExe && g_logLocal) g_logPath = localLog;

    // ③ 마지막 수단: %TEMP%
    if (!g_logExe && !g_logLocal) {
        wchar_t tmp[MAX_PATH];
        DWORD n = GetTempPathW(MAX_PATH, tmp);
        std::wstring tempLog = JoinPath(std::wstring(tmp, n), L"desktop_calendar.log");
        g_logLocal = _wfopen(tempLog.c_str(), L"ab");
        if (g_logLocal) g_logPath = tempLog;
    }

    LogLine(L"================ DesktopCalendar v%s 시작 ================", DC_APP_VERSION);
    LogLine(L"실행 파일: %s", ExePath().c_str());
    LogLine(L"데이터 폴더: %s", g_app.dataDir.c_str());
    // v1.0.6: 두 곳에 같은 내용이 남는다는 것을 로그 첫머리에 분명히 적는다.
    if (g_logExe) {
        LogLine(L"실행 기록(실행 파일 옆): %s", g_logExePath.c_str());
    } else {
        LogLine(L"실행 기록(실행 파일 옆): 쓰기 불가 — 아래 AppData 파일을 보세요");
    }
    if (g_logLocal) LogLine(L"실행 기록(AppData): %s", g_logLocalPath.c_str());
}

void LogLine(const wchar_t* fmt, ...) {
    wchar_t body[2048];
    va_list ap;
    va_start(ap, fmt);
    // v1.0.15 — `_vsnwprintf` 는 `%s` 를 **좁은(char) 문자열**로 읽어, wchar_t* 를 넘기던
    //   모든 로그가 깨졌다(`일정 추가: %s` → `(?…)`). `wvnsprintfW`(shlwapi)는 W 버전에서
    //   `%s` 가 wchar_t* 라 호출부를 그대로 두고도 바르게 나온다.
    int n = wvnsprintfW(body, 2048, fmt, ap);
    va_end(ap);
    if (n < 0) body[0] = L'\0';
    body[2047] = L'\0';

    std::wstring line = L"[" + NowStamp() + L"] " + body;
    WriteLine(g_logExe, line.c_str());
    if (g_logLocal != g_logExe) WriteLine(g_logLocal, line.c_str());
    OutputDebugStringW((line + L"\n").c_str());
}

std::wstring LogFilePath() { return g_logPath; }
