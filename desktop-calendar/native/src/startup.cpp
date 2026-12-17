// 자동 실행(부팅 시 시작) — 레지스트리 · 시작프로그램 폴더 입출력 (v1.0.25 → v1.0.26)
//
//   판정 규칙은 startup_core.h(순수 함수)에 있고, 이 파일은 그 규칙에 필요한 값을 읽고 쓴다.
//
//   v1.0.26 — "v1.0.25 에서도 부팅하면 안 켜진다" 제보를 받고 **등록 경로를 둘로** 늘렸다.
//     · ① HKCU\Software\Microsoft\Windows\CurrentVersion\Run 값 (v1.0.25 까지의 유일한 경로)
//         - 정책(`DisableCurrentVersionRun`)이 켜진 PC 에서는 Explorer 가 **이 키를 아예 보지 않는다**
//           (보안 프로그램·회사 관리 PC 에서 흔하다). 값은 멀쩡히 있는데 부팅 때 안 켜지는 이유다.
//         - Windows '시작 앱' 스위치(`StartupApproved\Run`)가 12바이트 '사용 안 함'으로 남아 있어도 안 켜진다.
//     · ② %APPDATA%\Microsoft\Windows\Start Menu\Programs\Startup\DesktopCalendar.lnk 바로가기
//         - Run 키 정책과 무관하게 Explorer 가 시작프로그램 폴더를 직접 실행한다.
//     · 둘을 함께 등록하고, **둘 중 하나라도 이 파일을 가리키면 '켜짐'** 으로 본다.
//       둘 다 켜져 부팅 때 두 번 실행돼도 단일 인스턴스 뮤텍스(main.cpp)가 두 번째를 곧바로 끝낸다.
//
//   또 하나: 내려받은 파일에는 '인터넷에서 받음' 표시(Zone.Identifier)가 붙는다. 표시가 붙은
//   실행 파일은 **부팅 때 조용히 차단**될 수 있다(아무도 없는 화면이라 SmartScreen 이 물어볼 수도 없다).
//   그래서 실행에 성공한 김에(사용자가 한 번 직접 켰을 때) 그 표시를 지운다 — 다음 부팅부터는
//   표시 없는 파일이라 차단되지 않는다.
#include "app.h"

#include <shlobj.h>

#include <string>
#include <vector>

#include "startup_core.h"

namespace {

const wchar_t* kRunKey = L"Software\\Microsoft\\Windows\\CurrentVersion\\Run";
const wchar_t* kApprovedKey =
    L"Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\StartupApproved\\Run";
const wchar_t* kPolicyKey = L"Software\\Microsoft\\Windows\\CurrentVersion\\Policies\\Explorer";
const wchar_t* kValueName = L"DesktopCalendar";

std::wstring ErrText(DWORD code) {
    wchar_t buf[64];
    swprintf(buf, 64, L"오류 %lu", static_cast<unsigned long>(code));
    return std::wstring(buf);
}

std::wstring HexBytes(const unsigned char* data, size_t size) {
    if (!data || size == 0) return L"없음";
    std::wstring out;
    wchar_t buf[16];
    for (size_t i = 0; i < size && i < 16; i++) {
        swprintf(buf, 16, L"%02X", data[i]);
        if (i) out += L" ";
        out += buf;
    }
    if (size > 16) {
        swprintf(buf, 16, L" ...(%u)", static_cast<unsigned>(size));
        out += buf;
    }
    return out;
}

// 값 읽기 — REG_SZ · REG_EXPAND_SZ 둘 다 받는다.
//   `%LOCALAPPDATA%` 처럼 환경 변수로 등록한 값(다른 프로그램이 만든 것)도 풀어서 본다.
bool ReadCommand(std::wstring* command, DWORD* err) {
    if (command) command->clear();
    HKEY key;
    LONG rc = RegOpenKeyExW(HKEY_CURRENT_USER, kRunKey, 0, KEY_READ, &key);
    if (rc != ERROR_SUCCESS) {
        if (err) *err = static_cast<DWORD>(rc);
        return false;
    }
    wchar_t buf[2048];
    DWORD size = sizeof(buf), type = 0;
    rc = RegQueryValueExW(key, kValueName, nullptr, &type, reinterpret_cast<LPBYTE>(buf), &size);
    RegCloseKey(key);
    if (rc == ERROR_FILE_NOT_FOUND) {
        if (err) *err = ERROR_FILE_NOT_FOUND;
        return false;
    }
    if (rc != ERROR_SUCCESS) {
        if (err) *err = static_cast<DWORD>(rc);
        return false;
    }
    if (type != REG_SZ && type != REG_EXPAND_SZ) {
        if (err) *err = ERROR_INVALID_DATATYPE;
        return false;
    }
    size_t chars = size / sizeof(wchar_t);
    if (chars > 0 && buf[chars - 1] == L'\0') chars--;
    std::wstring value(buf, chars);
    if (type == REG_EXPAND_SZ) {
        wchar_t expanded[2048];
        DWORD n = ExpandEnvironmentStringsW(value.c_str(), expanded, 2048);
        if (n > 0 && n <= 2048) value = std::wstring(expanded);
    }
    if (command) *command = value;
    return true;
}

// Windows '시작 앱' 스위치의 **원본 바이트**(보통 12바이트)를 읽는다.
bool ReadApprovedBlob(std::vector<unsigned char>* out, bool* present) {
    if (out) out->clear();
    if (present) *present = false;
    HKEY key;
    if (RegOpenKeyExW(HKEY_CURRENT_USER, kApprovedKey, 0, KEY_READ, &key) != ERROR_SUCCESS) return false;
    unsigned char buf[64];
    DWORD size = sizeof(buf), type = 0;
    const LONG rc = RegQueryValueExW(key, kValueName, nullptr, &type, buf, &size);
    RegCloseKey(key);
    if (rc != ERROR_SUCCESS || size == 0) return false;
    if (present) *present = true;
    if (out) out->assign(buf, buf + (size < sizeof(buf) ? size : sizeof(buf)));
    return true;
}

// '사용 안 함' 기록을 지운다(작업 관리자에서 '사용'으로 켜는 것과 같은 뜻).
bool ClearApprovedValue(std::wstring* detail) {
    HKEY key;
    if (RegOpenKeyExW(HKEY_CURRENT_USER, kApprovedKey, 0, KEY_SET_VALUE, &key) != ERROR_SUCCESS) {
        if (detail) *detail = L"시작 앱 기록을 열지 못했습니다";
        return false;
    }
    const LONG rc = RegDeleteValueW(key, kValueName);
    RegCloseKey(key);
    if (rc == ERROR_SUCCESS) {
        if (detail) *detail = L"Windows 시작 앱의 '사용 안 함' 기록을 지웠습니다";
        return true;
    }
    if (rc == ERROR_FILE_NOT_FOUND) return true;   // 이미 없음 = 사용
    if (detail) *detail = ErrText(static_cast<DWORD>(rc));
    return false;
}

// 12바이트 '사용' 값을 **직접 쓴다** — 지우기만 하면 Explorer 가 옛 '꺼짐'을 다시 읽는 경우가 있다.
//   (v1.0.25 는 지우기만 했다.)
bool WriteApprovedEnabled(std::wstring* detail) {
    HKEY key;
    if (RegCreateKeyExW(HKEY_CURRENT_USER, kApprovedKey, 0, nullptr, 0, KEY_SET_VALUE, nullptr, &key,
                        nullptr) != ERROR_SUCCESS) {
        if (detail) *detail = L"시작 앱 기록 키를 열지 못했습니다";
        return false;
    }
    unsigned char blob[sc::kApprovedBlobBytes];
    sc::ApprovedEnabledBlob(blob);
    const LONG rc = RegSetValueExW(key, kValueName, 0, REG_BINARY, blob, sc::kApprovedBlobBytes);
    RegCloseKey(key);
    if (rc != ERROR_SUCCESS) {
        if (detail) *detail = ErrText(static_cast<DWORD>(rc));
        return false;
    }
    if (detail) *detail = L"Windows 시작 앱에 '사용' 값(12바이트)을 썼습니다";
    return true;
}

// 관리 정책이 Run 키를 막고 있는가 — 막혀 있으면 이 키는 **아무 효과도 없다**.
//   `DisableCurrentVersionRun` = 1 이면 Explorer 가 HKCU Run 키를 처리하지 않는다.
int ReadDword(HKEY root, const wchar_t* sub, const wchar_t* name) {
    HKEY key;
    if (RegOpenKeyExW(root, sub, 0, KEY_READ, &key) != ERROR_SUCCESS) return -1;
    DWORD value = 0, size = sizeof(value), type = 0;
    const LONG rc = RegQueryValueExW(key, name, nullptr, &type, reinterpret_cast<LPBYTE>(&value), &size);
    RegCloseKey(key);
    if (rc != ERROR_SUCCESS || type != REG_DWORD) return -1;
    return static_cast<int>(value);
}

bool RunKeyPolicyBlocked() {
    return ReadDword(HKEY_CURRENT_USER, kPolicyKey, L"DisableCurrentVersionRun") == 1 ||
           ReadDword(HKEY_LOCAL_MACHINE, kPolicyKey, L"DisableCurrentVersionRun") == 1;
}

// ── 바로가기(.lnk) ──────────────────────────────────────
std::wstring AppDataDir() {
    wchar_t buf[MAX_PATH * 2] = {0};
    if (SHGetFolderPathW(nullptr, CSIDL_APPDATA, nullptr, 0, buf) != S_OK) return std::wstring();
    return std::wstring(buf);
}

std::wstring ShortcutPath() { return sc::StartupShortcutPath(AppDataDir()); }

bool EnsureDirTree(const std::wstring& dir) {
    if (dir.empty()) return false;
    if (DirExists(dir)) return true;
    std::wstring::size_type pos = dir.find(L':');
    pos = (pos == std::wstring::npos) ? 0 : pos + 2;
    while ((pos = dir.find(L'\\', pos)) != std::wstring::npos) {
        const std::wstring part = dir.substr(0, pos);
        CreateDirectoryW(part.c_str(), nullptr);
        pos++;
    }
    CreateDirectoryW(dir.c_str(), nullptr);
    return DirExists(dir);
}

// 바로가기를 읽어 대상·인자를 돌려준다.
bool ReadShortcutTarget(const std::wstring& lnk, std::wstring* target, std::wstring* args) {
    if (target) target->clear();
    if (args) args->clear();
    if (!FileExists(lnk)) return false;
    IShellLinkW* link = nullptr;
    if (FAILED(CoCreateInstance(CLSID_ShellLink, nullptr, CLSCTX_INPROC_SERVER, IID_IShellLinkW,
                                reinterpret_cast<void**>(&link))) ||
        !link) {
        return false;
    }
    IPersistFile* file = nullptr;
    bool ok = false;
    if (SUCCEEDED(link->QueryInterface(IID_IPersistFile, reinterpret_cast<void**>(&file))) && file) {
        if (SUCCEEDED(file->Load(lnk.c_str(), STGM_READ))) {
            wchar_t buf[MAX_PATH * 2] = {0};
            if (SUCCEEDED(link->GetPath(buf, MAX_PATH * 2, nullptr, SLGP_UNCPRIORITY)) && buf[0]) {
                if (target) *target = buf;
                ok = true;
            }
            wchar_t abuf[512] = {0};
            if (SUCCEEDED(link->GetArguments(abuf, 512))) {
                if (args) *args = abuf;
            }
        }
        file->Release();
    }
    link->Release();
    return ok;
}

bool WriteShortcut(const std::wstring& lnk, const std::wstring& exePath, std::wstring* error) {
    const std::wstring appData = AppDataDir();
    const std::wstring dir = appData.empty() ? std::wstring() : sc::StartupFolderDir(appData);
    if (dir.empty() || !EnsureDirTree(dir)) {
        if (error) *error = L"시작프로그램 폴더를 찾지 못했습니다";
        return false;
    }
    IShellLinkW* link = nullptr;
    if (FAILED(CoCreateInstance(CLSID_ShellLink, nullptr, CLSCTX_INPROC_SERVER, IID_IShellLinkW,
                                reinterpret_cast<void**>(&link))) ||
        !link) {
        if (error) *error = L"바로가기를 만들 COM 개체를 열지 못했습니다";
        return false;
    }
    link->SetPath(exePath.c_str());
    link->SetArguments(sc::StartupShortcutArgs().c_str());
    link->SetWorkingDirectory(ExeDirOf(exePath).c_str());
    link->SetDescription(L"바탕화면 달력");
    link->SetIconLocation(exePath.c_str(), 0);
    HRESULT hr = E_FAIL;
    IPersistFile* file = nullptr;
    if (SUCCEEDED(link->QueryInterface(IID_IPersistFile, reinterpret_cast<void**>(&file))) && file) {
        hr = file->Save(lnk.c_str(), TRUE);
        file->Release();
    }
    link->Release();
    if (FAILED(hr)) {
        if (error) *error = L"바로가기를 저장하지 못했습니다";
        return false;
    }
    return true;
}

// 내려받은 실행 파일의 '인터넷에서 받음' 표시(Zone.Identifier)를 지운다.
//   표시가 남아 있으면 부팅 때 SmartScreen 이 **조용히** 막을 수 있다.
bool RemoveMarkOfTheWeb(std::wstring* detail) {
    const std::wstring zone = ExePath() + L":Zone.Identifier";
    const DWORD attr = GetFileAttributesW(zone.c_str());
    if (attr == INVALID_FILE_ATTRIBUTES) {
        if (detail) *detail = L"표시 없음";
        return true;
    }
    if (DeleteFileW(zone.c_str())) {
        if (detail) *detail = L"인터넷에서 받음 표시를 지웠습니다";
        return true;
    }
    if (detail) *detail = ErrText(GetLastError());
    return false;
}

}  // namespace

// ── 조회 ────────────────────────────────────────────────
//   Run 값 + 시작프로그램 바로가기를 함께 본다(둘 중 하나라도 이 파일이면 켜짐).
sc::Registration StartupRegistration() {
    std::wstring command;
    DWORD err = 0;
    const bool runPresent = ReadCommand(&command, &err);
    std::vector<unsigned char> blob;
    bool approvedPresent = false;
    ReadApprovedBlob(&blob, &approvedPresent);
    const bool disabled = approvedPresent ? sc::ApprovedDisabled(blob.data(), blob.size()) : false;
    std::wstring target;
    const std::wstring lnk = ShortcutPath();
    const bool folderPresent = !lnk.empty() && ReadShortcutTarget(lnk, &target, nullptr);
    return sc::EvaluateRegistration(runPresent, command, disabled, folderPresent, target, ExePath(),
                                    RunKeyPolicyBlocked());
}

sc::StartupState StartupQuery(std::wstring* command, bool* registeredOut) {
    std::wstring cmd;
    DWORD err = 0;
    const bool runPresent = ReadCommand(&cmd, &err);
    if (command) *command = cmd;
    if (registeredOut) *registeredOut = runPresent;
    const sc::Registration r = StartupRegistration();
    return r.state;
}

bool IsStartupEnabled() {
    const sc::Registration r = StartupRegistration();
    return r.state != sc::StartupMissing;
}

std::wstring StartupStatusLine() {
    const sc::Registration r = StartupRegistration();
    std::wstring text;
    if (r.state == sc::StartupOk) {
        text = L"켜짐";
        if (r.runOk && r.folderOk) {
            // v1.0.33 — 둘 다 있으면 다음 시작에 하나로 정리합니다(중복 실행 방지).
            text += L" — 레지스트리 Run + 시작프로그램 바로가기 (중복 — 다음 시작에 하나로 정리합니다)";
        } else if (r.runOk) {
            text += L" — 레지스트리 Run";
        } else {
            text += L" — 시작프로그램 바로가기";
        }
        if (r.policyBlocked && r.folderOk) text += L" (Run 키는 정책으로 막혀 있어 바로가기로 켭니다)";
    } else {
        text = sc::StartupStateText(r.state, L"");
    }
    return text;
}

const wchar_t* StartupStateName() {
    const sc::Registration r = StartupRegistration();
    return sc::StartupStateLabel(r.state);
}

// ── 쓰기 ────────────────────────────────────────────────
namespace {

// v1.0.33 — 한 경로만 남기기 위한 삭제 도우미(없으면 성공으로 본다).
bool RemoveRunValue(std::wstring* why) {
    HKEY key;
    if (RegOpenKeyExW(HKEY_CURRENT_USER, kRunKey, 0, KEY_SET_VALUE, &key) != ERROR_SUCCESS) return true;
    const LONG rc = RegDeleteValueW(key, kValueName);
    RegCloseKey(key);
    if (rc == ERROR_SUCCESS || rc == ERROR_FILE_NOT_FOUND) return true;
    if (why) *why = ErrText(static_cast<DWORD>(rc));
    return false;
}

bool RemoveShortcut(std::wstring* why) {
    const std::wstring lnk = ShortcutPath();
    if (lnk.empty() || !FileExists(lnk)) return true;
    if (DeleteFileW(lnk.c_str())) return true;
    if (why) *why = ErrText(GetLastError());
    return false;
}

}  // namespace

// ── 자동 실행 등록 ──────────────────────────────
//   v1.0.33 — **한 경로만 남긴다**(제보 2026-12-14: 부팅 두 번 실행이 설정을 초기화).
//     · Run 키가 정책으로 막힌 PC → 시작프로그램 바로가기
//     · 그 외 → 레지스트리 Run 하나
//   고른 경로가 실패하면(보안 프로그램·권한) 다른 경로로 한 번 대신하고,
//   성공한 **하나**만 남기고 나머지는 지운다(중복 실행 방지).
bool StartupWrite(bool enable, std::wstring* error) {
    if (error) error->clear();
    const std::wstring lnk = ShortcutPath();

    if (!enable) {
        std::wstring runWhy, lnkWhy;
        const bool runGone = RemoveRunValue(&runWhy);
        ClearApprovedValue(nullptr);
        const bool lnkGone = RemoveShortcut(&lnkWhy);
        const bool ok = runGone && lnkGone;
        if (!ok && error) {
            *error = L"자동 실행을 끌지 못했습니다.\n" + runWhy + L"\n" + lnkWhy;
        }
        g_app.st.startup = false;
        LogLine(L"자동 실행: 등록 해제 — Run 값 %s · 바로가기 %s",
                runGone ? L"지움" : L"실패", lnk.empty() ? L"없음" : (lnkGone ? L"지움" : L"실패"));
        return ok;
    }

    const bool policy = RunKeyPolicyBlocked();
    const sc::StartupPath wanted = sc::ChooseStartupPath(policy);
    const std::wstring cmd = sc::BuildStartupCommand(ExePath());

    // ① Run 키 — 쓴 값을 **다시 읽어** 확인한다(보안 프로그램이 조용히 되돌리는 경우 가능).
    auto writeRun = [&](std::wstring* why) -> bool {
        HKEY key;
        LONG rc = RegCreateKeyExW(HKEY_CURRENT_USER, kRunKey, 0, nullptr, 0,
                                  KEY_SET_VALUE | KEY_QUERY_VALUE, nullptr, &key, nullptr);
        if (rc != ERROR_SUCCESS) {
            if (why) *why = L"Run 키를 열지 못했습니다 (" + ErrText(static_cast<DWORD>(rc)) + L")";
            return false;
        }
        rc = RegSetValueExW(key, kValueName, 0, REG_SZ, reinterpret_cast<const BYTE*>(cmd.c_str()),
                            static_cast<DWORD>((cmd.size() + 1) * sizeof(wchar_t)));
        RegCloseKey(key);
        if (rc != ERROR_SUCCESS) {
            if (why) *why = L"시작프로그램 값을 쓰지 못했습니다 (" + ErrText(static_cast<DWORD>(rc)) + L")";
            return false;
        }
        std::wstring back;
        DWORD err = 0;
        std::wstring backExe;
        const bool readBack = ReadCommand(&back, &err);
        sc::ParseCommand(back, &backExe, nullptr);
        if (!readBack || !sc::SamePath(backExe, ExePath())) {
            if (why) *why = L"등록했지만 다시 읽으니 값이 다릅니다(보안 프로그램이 막았을 수 있습니다)";
            return false;
        }
        LogLine(L"자동 실행: Run 값 등록 완료 — \"%s\" (다시 읽어 확인함)", back.c_str());
        return true;
    };

    // ② 시작프로그램 폴더 바로가기 — 대상·인자를 다시 읽어 확인한다.
    auto writeShortcut = [&](std::wstring* why) -> bool {
        if (lnk.empty()) {
            if (why) *why = L"시작프로그램 폴더를 찾지 못했습니다";
            return false;
        }
        if (!WriteShortcut(lnk, ExePath(), why)) return false;
        std::wstring target;
        std::wstring args;
        if (!ReadShortcutTarget(lnk, &target, &args) || !sc::SamePath(target, ExePath())) {
            if (why) *why = L"바로가기를 만들었지만 대상이 이 파일이 아닙니다";
            return false;
        }
        LogLine(L"자동 실행: 시작프로그램 바로가기 등록 완료 — \"%s\" (인자 \"%s\")",
                lnk.c_str(), args.c_str());
        return true;
    };

    sc::StartupPath chosen = wanted;
    std::wstring why1, why2;
    bool ok = (wanted == sc::kStartupPathRun) ? writeRun(&why1) : writeShortcut(&why1);
    if (!ok) {
        LogLine(L"자동 실행: %s 등록 실패 — %s", sc::StartupPathLabel(wanted), why1.c_str());
        chosen = (wanted == sc::kStartupPathRun) ? sc::kStartupPathShortcut : sc::kStartupPathRun;
        ok = (chosen == sc::kStartupPathRun) ? writeRun(&why2) : writeShortcut(&why2);
        if (ok) {
            LogLine(L"자동 실행: 다른 경로(%s)로 대신 등록했습니다", sc::StartupPathLabel(chosen));
        }
    }
    if (!ok) {
        if (error) {
            *error = L"자동 실행을 등록하지 못했습니다.\n" + why1 + L"\n" + why2;
        }
        LogLine(L"자동 실행: 등록 실패 — 두 경로 모두 실패");
        return false;
    }

    // 'Windows 시작 앱' 스위치 — Run 경로를 쓸 때만 뜻이 있다.
    if (chosen == sc::kStartupPathRun) {
        std::wstring approvedWhy;
        WriteApprovedEnabled(&approvedWhy);
        LogLine(L"자동 실행: 시작 앱 스위치 — %s", approvedWhy.c_str());
    }

    // ③ 다른 쪽은 **지운다** — 둘 다 있으면 부팅 때 두 번 실행된다.
    std::wstring dupWhy;
    const bool dupGone = (chosen == sc::kStartupPathRun) ? RemoveShortcut(&dupWhy) : RemoveRunValue(&dupWhy);
    LogLine(L"자동 실행: 중복 경로 정리 — %s (%s)", dupGone ? L"완료" : L"실패",
            dupGone ? (chosen == sc::kStartupPathRun ? L"바로가기 지움" : L"Run 값 지움")
                    : dupWhy.c_str());

    g_app.st.startup = true;
    LogLine(L"자동 실행: 등록 완료 — 경로 %s · Run 정책 차단=%s",
            sc::StartupPathLabel(chosen), policy ? L"예" : L"아니오");
    return true;
}

void ToggleStartup(bool enable) {
    std::wstring error;
    if (!StartupWrite(enable, &error)) {
        if (g_app.trayAdded) BalloonNotify(L"시작프로그램 설정을 바꾸지 못했습니다", error.c_str());
        StartupLog(L"설정 변경 실패");
        return;
    }
    SettingsSave();
    StartupLog(enable ? L"메뉴에서 켬" : L"메뉴에서 끔");
}

// ── 진단 ────────────────────────────────────────────────
void StartupLog(const wchar_t* phase) {
    const sc::Registration r = StartupRegistration();
    std::vector<unsigned char> blob;
    bool approvedPresent = false;
    ReadApprovedBlob(&blob, &approvedPresent);
    std::wstring target, args;
    const std::wstring lnk = ShortcutPath();
    if (!lnk.empty()) ReadShortcutTarget(lnk, &target, &args);
    wchar_t cwd[MAX_PATH * 2] = {0};
    GetCurrentDirectoryW(MAX_PATH * 2, cwd);

    LogLine(L"자동 실행 진단(%s): 설정=%s · 상태=%s · Run=%s · 등록경로=\"%s\" · 현재파일=\"%s\" · "
            L"경로일치=%s · 인자=%s · 시작앱=%s[%s] · 바로가기=%s(대상 \"%s\" 인자 \"%s\") · "
            L"Run정책차단=%s · 시작방식=%s · 작업폴더=%s",
            phase ? phase : L"", g_app.st.startup ? L"켜짐" : L"꺼짐", sc::StartupStateLabel(r.state),
            r.runPresent ? L"있음" : L"없음", r.runExe.c_str(), ExePath().c_str(),
            r.runSamePath ? L"예" : L"아니오", r.runHasArg ? L"--startup 있음" : L"--startup 없음",
            sc::ApprovedBlobLabel(blob.data(), blob.size()), HexBytes(blob.data(), blob.size()).c_str(),
            lnk.empty() ? L"없음" : (FileExists(lnk) ? L"있음" : L"없음"), target.c_str(), args.c_str(),
            r.policyBlocked ? L"예(DisableCurrentVersionRun)" : L"아니오",
            g_app.launchedAtBoot ? L"부팅 자동 실행" : L"직접 실행", cwd);
    if (r.policyBlocked) {
        LogLine(L"자동 실행: 이 PC 는 정책이 Run 키를 막고 있습니다 — 시작프로그램 바로가기로 켭니다");
    }
    if (sc::StartupHasDuplicate(r.runOk, r.folderOk)) {
        LogLine(L"자동 실행: Run 값과 바로가기가 **둘 다** 있습니다 — 부팅 때 두 번 실행되므로 하나로 정리합니다");
    }
    if (r.state == sc::StartupOtherPath) {
        LogLine(L"자동 실행: 등록된 경로가 지금 파일과 다릅니다 — 저장하면 이 파일로 다시 등록합니다");
    } else if (r.state == sc::StartupNoArg) {
        LogLine(L"자동 실행: 등록 값에 --startup 인자가 없습니다 — 저장하면 새 형식으로 다시 등록합니다");
    } else if (r.state == sc::StartupDisabled) {
        LogLine(L"자동 실행: Windows '시작 앱'에서 꺼져 있습니다 — 저장하면 되살립니다");
    } else if (r.state == sc::StartupFolderOther) {
        LogLine(L"자동 실행: 시작프로그램 바로가기가 다른 파일을 가리킵니다 — 저장하면 고칩니다");
    }
}

// 시작할 때 — 사용자가 켜 두었는데 등록이 없거나 틀렸으면 **스스로 고친다**.
//   (압축을 새 폴더에 풀어 실행 파일이 옮겨진 뒤가 가장 흔한 경우다.)
void StartupEnsure(const wchar_t* why) {
    const sc::Registration r = StartupRegistration();
    if (!g_app.st.startup) {
        // 설정은 꺼짐 — 등록이 남아 있으면 로그만 남긴다(사용자가 메뉴에서 켠 것일 수 있다).
        if (r.state != sc::StartupMissing) {
            g_app.st.startup = true;
            SettingsSave();
            LogLine(L"자동 실행: 설정 파일은 꺼짐인데 등록이 있어 켜짐으로 맞춥니다 (%s)",
                    why ? why : L"");
        } else {
            LogLine(L"자동 실행: 꺼짐 — 부팅할 때 켜지지 않습니다 (%s)", why ? why : L"");
            return;
        }
    }

    // v1.0.33 — 이제는 **한 경로만** 유지한다.
    //   ① 고른 경로(Run 정책이면 바로가기, 아니면 Run) 가 이 파일이 아니면 고친다
    //   ② **둘 다 등록되어 있으면** 하나를 지운다(제보 2026-12-14: 부팅 두 번 실행)
    const sc::StartupPath wantPath = sc::ChooseStartupPath(r.policyBlocked);
    const bool wantOk = (wantPath == sc::kStartupPathRun) ? r.runOk : r.folderOk;
    const bool duplicate = sc::StartupHasDuplicate(r.runOk, r.folderOk);
    const bool needFix = (r.state != sc::StartupOk) || !wantOk || duplicate;
    if (!needFix) {
        LogLine(L"자동 실행: 정상 — Run + 바로가기 모두 이 파일입니다 (%s)", why ? why : L"");
        return;
    }
    LogLine(L"자동 실행: 등록을 맞추는 중 — %s (Run %s · 바로가기 %s · 정책 %s)",
            sc::StartupStateLabel(r.state), r.runOk ? L"정상" : L"아님", r.folderOk ? L"정상" : L"아님",
            r.policyBlocked ? L"막힘" : L"없음");
    std::wstring error;
    if (StartupWrite(true, &error)) {
        LogLine(L"자동 실행: 등록 정리 완료");
    } else {
        LogLine(L"자동 실행: 등록을 맞추지 못했습니다 — %s", error.c_str());
        if (g_app.trayAdded) {
            BalloonNotify(L"시작프로그램을 등록하지 못했습니다",
                          L"설정에서 다시 시도해 주세요. 실행 기록에 원인이 남아 있습니다.");
        } else {
            g_app.startupFailed = true;
        }
    }
    SettingsSave();
}

// 시작할 때 한 번 — '인터넷에서 받음' 표시를 지워 부팅 때 SmartScreen 이 조용히 막지 않게 한다.
void StartupClearMarkOfTheWeb() {
    std::wstring detail;
    const bool ok = RemoveMarkOfTheWeb(&detail);
    LogLine(L"자동 실행: 내려받은 파일 표시(Zone.Identifier) — %s%s", detail.c_str(),
            ok ? L"" : L" (지우지 못했습니다)");
}
