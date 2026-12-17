// 자동 실행(부팅 시 시작) — **Win32 와 무관한 규칙**만 모은 곳 (v1.0.25)
//
//   실기기 제보(2026-12-09): "설정에서 'Windows 시작 시 자동 실행'을 체크해도 부팅하면 안 켜진다".
//   레지스트리(`HKCU\Software\Microsoft\Windows\CurrentVersion\Run`)에 값은 쓰고 있었지만,
//   v1.0.24 까지는
//     ① 값이 **있는지**만 보고 "켜짐"으로 판단했다 → 예전 판의 경로가 남아 있으면(압축을 새 폴더에
//        풀 때마다 흔하다) 체크는 그대로 켜져 보이는데 등록된 명령은 **없는 파일**을 가리켰다.
//        설정 창은 `wantStartup != IsStartupEnabled()` 일 때만 등록을 다시 했으므로 아무 일도 안 했다.
//     ② `RegSetValueExW` 의 반환값을 보지 않았다 → 보안 프로그램·정책이 막아도 조용히 실패했다.
//     ③ Windows 의 '시작 앱' 스위치(`StartupApproved\Run`)가 꺼져 있는지는 보지도 못했다.
//     ④ 실행 파일에 `--startup` 같은 표시가 없어, 로그에서 **부팅으로 켜진 것인지** 알 수 없었다.
//
//   이 파일은 그 판정을 순수 함수로 두어 앱·단위 테스트가 같은 규칙을 쓰게 한다
//   (레지스트리 입출력은 startup.cpp).
#pragma once

#include <cwchar>
#include <string>
#include <vector>

namespace sc {

// ── 등록 상태 ───────────────────────────────────────────
enum StartupState {
    StartupMissing = 0,   // 등록 값 없음
    StartupOk,            // 이 실행 파일로, --startup 인자와 함께 등록됨
    StartupNoArg,         // 경로는 이 실행 파일인데 --startup 인자가 없음(옛 판이 남긴 값)
    StartupOtherPath,     // 다른 폴더의 실행 파일을 가리킴(옮긴 뒤 남은 값 · 없는 파일)
    StartupInvalid,       // 값이 비었거나 명령을 해석할 수 없음
    StartupDisabled,      // 등록은 됐지만 Windows '시작 앱'에서 사용 안 함
    StartupFolderOther,   // v1.0.26 — 시작프로그램 폴더의 바로가기가 다른 파일을 가리킴
};

inline const wchar_t* StartupStateLabel(StartupState s) {
    switch (s) {
        case StartupOk: return L"등록됨";
        case StartupNoArg: return L"등록됨(인자 없음)";
        case StartupOtherPath: return L"다른 경로로 등록됨";
        case StartupInvalid: return L"등록 값이 잘못됨";
        case StartupDisabled: return L"Windows 시작 앱에서 꺼짐";
        case StartupFolderOther: return L"시작프로그램 바로가기가 다른 파일";
        default: return L"등록 안 됨";
    }
}

// ── 문자열 도우미 ───────────────────────────────────────
inline std::wstring TrimWs(const std::wstring& s) {
    size_t a = 0, b = s.size();
    while (a < b && (s[a] == L' ' || s[a] == L'\t' || s[a] == L'\r' || s[a] == L'\n')) a++;
    while (b > a && (s[b - 1] == L' ' || s[b - 1] == L'\t' || s[b - 1] == L'\r' || s[b - 1] == L'\n')) b--;
    return s.substr(a, b - a);
}

inline wchar_t LowerW(wchar_t c) {
    if (c >= L'A' && c <= L'Z') return static_cast<wchar_t>(c - L'A' + L'a');
    // 한글·기타 문자는 그대로 (경로 비교에 로캘을 쓰지 않는다)
    return c;
}

// 경로 비교용 정규화 — 앞뒤 공백·따옴표, `/` → `\`, 끝의 `\`, 대소문자.
inline std::wstring NormalizePath(const std::wstring& path) {
    std::wstring s = TrimWs(path);
    while (s.size() >= 2 && s.front() == L'"' && s.back() == L'"') s = TrimWs(s.substr(1, s.size() - 2));
    for (wchar_t& c : s) {
        if (c == L'/') c = L'\\';
        c = LowerW(c);
    }
    while (s.size() > 1 && s.back() == L'\\') s.pop_back();
    return s;
}

inline bool SamePath(const std::wstring& a, const std::wstring& b) {
    if (a.empty() || b.empty()) return false;
    return NormalizePath(a) == NormalizePath(b);
}

// ── 명령 줄 ────────────────────────────────────────────
// 등록할 명령: `"C:\...\DesktopCalendar.exe" --startup`
//   · 경로는 반드시 따옴표로 감싼다(`C:\Program Files\...` 처럼 공백이 있는 폴더).
//   · `--startup` 은 "부팅에서 켜졌다"를 로그·진단에 남기고, 셸(바탕화면)이 준비될 때까지
//     기다렸다 붙이는 데 쓴다.
inline std::wstring BuildStartupCommand(const std::wstring& exePath) {
    std::wstring path = TrimWs(exePath);
    if (path.size() >= 2 && path.front() == L'"' && path.back() == L'"') {
        path = path.substr(1, path.size() - 2);
    }
    return L"\"" + path + L"\" --startup";
}

// 명령에서 실행 파일 경로와 `--startup` 인자를 뽑는다.
//   `"C:\a b\c.exe" --startup` · `C:\a\c.exe --startup` · `C:\a\c.exe /startup` 모두 받는다.
inline bool ParseCommand(const std::wstring& command, std::wstring* exe, bool* hasStartupArg) {
    if (exe) exe->clear();
    if (hasStartupArg) *hasStartupArg = false;
    const std::wstring s = TrimWs(command);
    if (s.empty()) return false;

    std::wstring path;
    size_t rest = 0;
    if (s.front() == L'"') {
        const size_t close = s.find(L'"', 1);
        if (close == std::wstring::npos || close <= 1) return false;
        path = s.substr(1, close - 1);
        rest = close + 1;
    } else {
        // 따옴표가 없으면 첫 토막을 경로로 본다(공백이 있으면 잘리지만, v1.0.24 이하가
        // 그렇게 등록했을 수 있어 해석은 해 둔다 — 경로가 다르면 다시 등록한다).
        size_t sp = s.find(L' ');
        if (sp == std::wstring::npos) {
            path = s;
            rest = s.size();
        } else {
            path = s.substr(0, sp);
            rest = sp;
        }
    }
    if (path.empty()) return false;
    if (exe) *exe = path;

    const std::wstring tail = TrimWs(s.substr(rest));
    if (hasStartupArg && !tail.empty()) {
        std::wstring t = tail;
        for (wchar_t& c : t) c = LowerW(c);
        if (t.find(L"--startup") != std::wstring::npos || t.find(L"/startup") != std::wstring::npos) {
            *hasStartupArg = true;
        }
    }
    return true;
}

// ── Windows '시작 앱' 스위치 ────────────────────────────
//   `HKCU\...\Explorer\StartupApproved\Run` 의 값은 **12바이트** BLOB 이다.
//     · 첫 4바이트 = 상태(DWORD 리틀엔디언): 0x02 / 0x06 = 사용, 0x03 / 0x07 = 사용 안 함
//     · 나머지 8바이트 = 그 상태로 바꾼 시각(FILETIME). '사용'일 때는 보통 0.
//   v1.0.25 는 첫 바이트만 봤다 — 크기도 함께 보고, 켤 때는 **12바이트 '사용' 값을 직접 쓴다**
//   (값을 지우는 것만으로는 Explorer 가 옛 '꺼짐' 기록을 다시 읽는 경우가 있다).
constexpr int kApprovedBlobBytes = 12;

inline bool ApprovedDisabled(const unsigned char* data, size_t size) {
    if (!data || size < 1) return false;
    return data[0] == 0x03 || data[0] == 0x07;
}

inline bool ApprovedEnabled(const unsigned char* data, size_t size) {
    if (!data || size < 1) return false;
    return data[0] == 0x02 || data[0] == 0x06;
}

// 켤 때 쓰는 **12바이트 '사용' 값** — `02 00 00 00` + 시각 0.
inline void ApprovedEnabledBlob(unsigned char out[kApprovedBlobBytes]) {
    for (int i = 0; i < kApprovedBlobBytes; i++) out[i] = 0;
    out[0] = 0x02;
}

// 사람이 읽는 '시작 앱' 상태 — 진단 로그용(크기가 12가 아니면 그대로 알린다).
inline const wchar_t* ApprovedBlobLabel(const unsigned char* data, size_t size) {
    if (!data || size == 0) return L"기록 없음(사용)";
    if (size != kApprovedBlobBytes) return L"알 수 없는 형식";
    if (ApprovedDisabled(data, size)) return L"사용 안 함";
    if (ApprovedEnabled(data, size)) return L"사용";
    return L"알 수 없는 상태";
}

// ── 시작프로그램 폴더(바로가기) ──────────────────────
//   Run 키가 **정책**으로 막혀 있는 PC(보안 프로그램·회사 정책)가 있다.
//   (`HKCU\...\Policies\Explorer\DisableCurrentVersionRun` = 1 → Explorer 가 Run 키를 아예 안 본다)
//   그래서 **시작프로그램 폴더에 바로가기(.lnk)도 함께 만든다**: 둘 중 하나라도 살아 있으면
//   부팅 때 켜지고, 둘 다 켜져도 단일 인스턴스 뮤텍스가 중복 실행을 막는다.
inline std::wstring StartupFolderDir(const std::wstring& appDataDir) {
    if (appDataDir.empty()) return std::wstring();
    return appDataDir + L"\\Microsoft\\Windows\\Start Menu\\Programs\\Startup";
}

inline std::wstring StartupShortcutPath(const std::wstring& appDataDir) {
    const std::wstring dir = StartupFolderDir(appDataDir);
    if (dir.empty()) return std::wstring();
    return dir + L"\\DesktopCalendar.lnk";
}

// 바로가기에 넣는 인자 — Run 키와 같은 `--startup`.
inline std::wstring StartupShortcutArgs() { return L"--startup"; }

// ── 판정 ──────────────────────────────────────────────
//   registered — 레지스트리 값이 있는가
//   command    — 그 값(REG_SZ)
//   approvedDisabled — Windows 시작 앱 스위치가 꺼져 있는가
//   exePath    — 지금 실행 중인 파일
inline StartupState Evaluate(bool registered, const std::wstring& command, bool approvedDisabled,
                             const std::wstring& exePath) {
    if (!registered) return StartupMissing;
    std::wstring runExe;
    bool hasArg = false;
    if (!ParseCommand(command, &runExe, &hasArg)) return StartupInvalid;
    if (approvedDisabled) return StartupDisabled;
    if (!SamePath(runExe, exePath)) return StartupOtherPath;
    if (!hasArg) return StartupNoArg;
    return StartupOk;
}

// 사람이 읽는 한 줄 설명 — 설정 창의 상태 줄과 로그가 같이 쓴다.
inline std::wstring StartupStateText(StartupState s, const std::wstring& command) {
    switch (s) {
        case StartupOk:
            return L"켜짐 — 이 실행 파일로 등록되어 있습니다";
        case StartupNoArg:
            return L"켜짐 — 이 실행 파일이지만 옛 방식으로 등록되어 있습니다(저장하면 고칩니다)";
        case StartupOtherPath:
            return L"켜짐 — 다른 위치의 파일로 등록되어 있습니다(저장하면 이 파일로 고칩니다)";
        case StartupDisabled:
            return L"켜짐 — Windows '시작 앱'에서 사용 안 함으로 되어 있습니다(저장하면 되살립니다)";
        case StartupInvalid:
            return L"등록 값이 잘못되어 있어 부팅 때 실행되지 않습니다(저장하면 고칩니다)";
        case StartupFolderOther:
            return L"시작프로그램 바로가기가 다른 파일을 가리킵니다(저장하면 고칩니다)";
        default:
            if (!command.empty()) return L"꺼짐 — 등록 값은 있습니다";
            return L"꺼짐 — 부팅할 때 자동으로 켜지지 않습니다";
    }
}

// ── 두 등록 경로를 합쳐 판정 (v1.0.26) ─────────────────
//   runPresent     — HKCU Run 값이 있는가
//   runCommand     — 그 값
//   approvedDisabled — Windows '시작 앱'이 Run 값을 꺼 두었는가
//   folderPresent  — 시작프로그램 폴더에 바로가기가 있는가
//   folderTarget   — 그 바로가기가 가리키는 실행 파일
struct Registration {
    bool runPresent = false;
    bool runSamePath = false;
    bool runHasArg = false;
    bool runApprovedDisabled = false;
    bool runOk = false;
    bool folderPresent = false;
    bool folderOk = false;
    bool policyBlocked = false;   // Run 키를 Explorer 가 안 보는 정책
    StartupState state = StartupMissing;
    std::wstring runExe;
};

inline Registration EvaluateRegistration(bool runPresent, const std::wstring& runCommand,
                                         bool approvedDisabled, bool folderPresent,
                                         const std::wstring& folderTarget,
                                         const std::wstring& exePath, bool policyBlocked = false) {
    Registration r;
    r.runPresent = runPresent;
    r.runApprovedDisabled = approvedDisabled;
    r.folderPresent = folderPresent;
    r.policyBlocked = policyBlocked;
    if (runPresent) {
        bool hasArg = false;
        std::wstring runExe;
        const bool parsed = ParseCommand(runCommand, &runExe, &hasArg);
        r.runExe = runExe;
        r.runSamePath = parsed && SamePath(runExe, exePath);
        r.runHasArg = hasArg;
        r.runOk = parsed && r.runSamePath && hasArg && !approvedDisabled;
    }
    if (folderPresent) r.folderOk = SamePath(folderTarget, exePath);

    // 하나라도 "이 파일로 켜진다"면 정상 — 둘 다 켜져 있어도 단일 인스턴스가 중복을 막는다.
    if (r.runOk || r.folderOk) {
        r.state = StartupOk;
        return r;
    }
    if (runPresent) {
        if (approvedDisabled) r.state = StartupDisabled;
        else if (r.runExe.empty()) r.state = StartupInvalid;
        else if (!r.runSamePath) r.state = StartupOtherPath;
        else if (!r.runHasArg) r.state = StartupNoArg;
        else r.state = StartupInvalid;
        return r;
    }
    if (folderPresent) {
        r.state = StartupFolderOther;
        return r;
    }
    r.state = StartupMissing;
    return r;
}

// ── v1.0.33 — 부팅 자동 실행은 **한 경로만** 남긴다 ──────────
//   v1.0.26~32 는 Run 키와 시작프로그램 바로가기를 **둘 다** 등록했다
//   (정책이 Run 키를 막는 PC 대비). 그런데 부팅 때 프로세스가 **둘** 떠서,
//   두 번째가 첫 번째 창에 '보이게 복구'(설정 기본값 저장)를 보냈다(제보 2026-12-14).
//   이제 Run 키가 정책으로 막힌 PC 에서만 바로가기를 쓰고, 그 외에는 Run 키 하나만 남긴다.
enum StartupPath {
    kStartupPathRun = 0,       // HKCU\...\Run 값 (기본)
    kStartupPathShortcut = 1,  // 시작프로그램 폴더 바로가기(정책이 Run 키를 막을 때)
};

inline StartupPath ChooseStartupPath(bool runPolicyBlocked) {
    return runPolicyBlocked ? kStartupPathShortcut : kStartupPathRun;
}

inline const wchar_t* StartupPathLabel(StartupPath p) {
    return p == kStartupPathShortcut ? L"시작프로그램 바로가기" : L"레지스트리 Run";
}

// 둘 다 이 파일을 가리키면 부팅 때 두 번 실행된다 → 하나를 지워야 한다.
inline bool StartupHasDuplicate(bool runOk, bool folderOk) { return runOk && folderOk; }

// 두 번 째 프로세스가 할 일 — **설정을 건드리지 않는다**.
//   · 부팅 자동 실행이면 그냥 끝난다(보는 사람이 없는 화면 — 알림·복구 금지)
//   · 사용자가 직접 두 번 켜다면 창만 앞으로 (WM_DC_SHOW)
//   · 이긴 쪽의 창을 찾지 못했다면 아무 것도 하지 않는다
enum DuplicateLaunch {
    kDuplicateNothing = 0,   // 창을 못 찾음 — 그냥 끝난다
    kDuplicateQuietExit,     // 부팅 두 번 실행 — 조용히 끝난다
    kDuplicateShowWindow,    // 사용자가 직접 다시 실행 — 창만 앞으로
};

inline DuplicateLaunch DuplicateLaunchAction(bool launchedAtBoot, bool otherWindowFound) {
    if (!otherWindowFound) return kDuplicateNothing;
    return launchedAtBoot ? kDuplicateQuietExit : kDuplicateShowWindow;
}

// 부팅으로 켜졌는가 — 명령 줄에 `--startup` 이 있는가.
inline bool LaunchHasStartupArg(const std::wstring& commandLine) {
    std::wstring t = commandLine;
    for (wchar_t& c : t) c = LowerW(c);
    return t.find(L"--startup") != std::wstring::npos || t.find(L"/startup") != std::wstring::npos;
}

// 작업 폴더가 실행 파일 폴더가 아니면(부팅 자동 실행은 `C:\Windows\System32` 에서 시작된다)
// 상대 경로를 쓰는 코드가 없더라도 한 번 맞춰 둔다 — 진단 로그에 남긴다.
inline bool WorkingDirectoryDiffers(const std::wstring& cwd, const std::wstring& exeDir) {
    return !SamePath(cwd, exeDir);
}

}  // namespace sc
