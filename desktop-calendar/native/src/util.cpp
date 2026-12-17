#include "app.h"

#include <cstdio>
#include <cstring>

namespace {

std::wstring EnvOr(const wchar_t* name, const wchar_t* fallback) {
    wchar_t buf[1024];
    DWORD n = GetEnvironmentVariableW(name, buf, 1024);
    if (n == 0 || n >= 1024) return fallback;
    return std::wstring(buf, n);
}

}  // namespace

UINT CurrentDpi() { return g_app.dpi ? g_app.dpi : 96; }

UINT DpiOfWindow(HWND hwnd) {
    // GetDpiForWindow 은 Windows 10 1607+ 에만 있다. 없으면 화면 DC 로 대신한다.
    typedef UINT(WINAPI * PFN_GetDpiForWindow)(HWND);
    static PFN_GetDpiForWindow fn = nullptr;
    static bool tried = false;
    if (!tried) {
        tried = true;
        HMODULE user32 = GetModuleHandleW(L"user32.dll");
        if (user32) {
            fn = reinterpret_cast<PFN_GetDpiForWindow>(
                reinterpret_cast<void*>(GetProcAddress(user32, "GetDpiForWindow")));
        }
    }
    if (fn && hwnd) {
        UINT dpi = fn(hwnd);
        if (dpi >= 72 && dpi <= 480) return dpi;
    }
    HDC dc = GetDC(nullptr);
    UINT dpi = 96;
    if (dc) {
        int v = GetDeviceCaps(dc, LOGPIXELSX);
        ReleaseDC(nullptr, dc);
        if (v >= 72 && v <= 480) dpi = static_cast<UINT>(v);
    }
    return dpi;
}

int Dp(int value) { return MulDiv(value, static_cast<int>(CurrentDpi()), 96); }

std::wstring Utf8ToWide(const std::string& s) {
    if (s.empty()) return std::wstring();
    int n = MultiByteToWideChar(CP_UTF8, 0, s.data(), static_cast<int>(s.size()), nullptr, 0);
    std::wstring out(static_cast<size_t>(n), L'\0');
    MultiByteToWideChar(CP_UTF8, 0, s.data(), static_cast<int>(s.size()), &out[0], n);
    return out;
}

std::string WideToUtf8(const std::wstring& s) {
    if (s.empty()) return std::string();
    int n = WideCharToMultiByte(CP_UTF8, 0, s.data(), static_cast<int>(s.size()), nullptr, 0, nullptr, nullptr);
    std::string out(static_cast<size_t>(n), '\0');
    WideCharToMultiByte(CP_UTF8, 0, s.data(), static_cast<int>(s.size()), &out[0], n, nullptr, nullptr);
    return out;
}

std::wstring ExePath() {
    wchar_t buf[MAX_PATH * 4];
    DWORD n = GetModuleFileNameW(nullptr, buf, static_cast<DWORD>(sizeof(buf) / sizeof(buf[0])));
    return std::wstring(buf, n);
}

std::wstring ExeDirOf(const std::wstring& exePath) {
    size_t pos = exePath.find_last_of(L"\\/");
    if (pos == std::wstring::npos) return L".";
    return exePath.substr(0, pos);
}

std::wstring JoinPath(const std::wstring& a, const std::wstring& b) {
    if (a.empty()) return b;
    wchar_t last = a[a.size() - 1];
    if (last == L'\\' || last == L'/') return a + b;
    return a + L"\\" + b;
}

bool DirExists(const std::wstring& path) {
    DWORD attr = GetFileAttributesW(path.c_str());
    return attr != INVALID_FILE_ATTRIBUTES && (attr & FILE_ATTRIBUTE_DIRECTORY);
}

bool FileExists(const std::wstring& path) {
    DWORD attr = GetFileAttributesW(path.c_str());
    return attr != INVALID_FILE_ATTRIBUTES && !(attr & FILE_ATTRIBUTE_DIRECTORY);
}

bool EnsureDir(const std::wstring& path) {
    if (path.empty()) return false;
    if (DirExists(path)) return true;
    // 부모부터 만든다
    size_t pos = path.find_last_of(L"\\/");
    if (pos != std::wstring::npos && pos > 2) {
        EnsureDir(path.substr(0, pos));
    }
    if (CreateDirectoryW(path.c_str(), nullptr)) return true;
    return DirExists(path);
}

bool WriteAllBytes(const std::wstring& path, const void* data, size_t size) {
    FILE* f = _wfopen(path.c_str(), L"wb");
    if (!f) return false;
    size_t written = size ? fwrite(data, 1, size, f) : 0;
    fclose(f);
    return written == size;
}

bool ReadAllBytes(const std::wstring& path, std::vector<unsigned char>* out) {
    FILE* f = _wfopen(path.c_str(), L"rb");
    if (!f) return false;
    fseek(f, 0, SEEK_END);
    long len = ftell(f);
    fseek(f, 0, SEEK_SET);
    if (len < 0) {
        fclose(f);
        return false;
    }
    out->resize(static_cast<size_t>(len));
    size_t got = len ? fread(out->data(), 1, static_cast<size_t>(len), f) : 0;
    fclose(f);
    return got == static_cast<size_t>(len);
}

bool ReadAllTextUtf8(const std::wstring& path, std::string* out) {
    std::vector<unsigned char> bytes;
    if (!ReadAllBytes(path, &bytes)) return false;
    std::string text(bytes.begin(), bytes.end());
    // UTF-8 BOM 은 떼어 낸다.
    if (text.size() >= 3 && static_cast<unsigned char>(text[0]) == 0xEF &&
        static_cast<unsigned char>(text[1]) == 0xBB && static_cast<unsigned char>(text[2]) == 0xBF) {
        text = text.substr(3);
    }
    *out = std::move(text);
    return true;
}

bool WriteAllTextUtf8(const std::wstring& path, const std::string& text) {
    // 임시 파일에 쓴 뒤 바꿔치기 — 쓰다 만 파일로 일정이 사라지지 않게.
    std::wstring tmp = path + L".tmp";
    if (!WriteAllBytes(tmp, text.data(), text.size())) return false;
    if (MoveFileExW(tmp.c_str(), path.c_str(), MOVEFILE_REPLACE_EXISTING | MOVEFILE_WRITE_THROUGH)) {
        return true;
    }
    DeleteFileW(tmp.c_str());
    return false;
}

std::wstring LocalAppDataDir() {
    std::wstring base = EnvOr(L"LOCALAPPDATA", L"");
    if (base.empty()) {
        wchar_t tmp[MAX_PATH];
        DWORD n = GetTempPathW(MAX_PATH, tmp);
        base = std::wstring(tmp, n);
    }
    return JoinPath(base, L"DesktopCalendar");
}

std::wstring NowStamp() {
    SYSTEMTIME st;
    GetLocalTime(&st);
    wchar_t buf[32];
    swprintf(buf, 32, L"%04d-%02d-%02d %02d:%02d:%02d", st.wYear, st.wMonth, st.wDay, st.wHour,
             st.wMinute, st.wSecond);
    return std::wstring(buf);
}

// v1.0.17 — 동기화 상태 표시용 **로컬** 시각 (UTC 가 아니다).
//   v1.0.16 실기기: 서버 시각(UTC)을 그대로 잘라 `마지막 06:42` 로 보여 주어,
//   15:42 에 동기화한 것이 9시간 전처럼 보였다.
std::string LocalNowIso() {
    SYSTEMTIME st;
    GetLocalTime(&st);
    char buf[32];
    snprintf(buf, sizeof(buf), "%04d-%02d-%02dT%02d:%02d:%02d", st.wYear, st.wMonth, st.wDay,
             st.wHour, st.wMinute, st.wSecond);
    return std::string(buf);
}

const wchar_t* WeekdayKo(int w) {
    static const wchar_t* kNames[7] = {L"일", L"월", L"화", L"수", L"목", L"금", L"토"};
    if (w < 0 || w > 6) return L"?";
    return kNames[w];
}

std::wstring FormatMonthKo(int y, int m) {
    wchar_t buf[64];
    swprintf(buf, 64, L"%d년 %d월", y, m);
    return std::wstring(buf);
}

std::wstring FormatDateKo(const dc::Date& d) {
    wchar_t buf[96];
    swprintf(buf, 96, L"%d년 %d월 %d일 (%s)", d.y, d.m, d.d, WeekdayKo(dc::WeekdayOf(d)));
    return std::wstring(buf);
}
