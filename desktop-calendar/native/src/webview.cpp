// Edge WebView2 호스트 — 내장 HTML(일정수첩 화면)을 위젯 창에 띄운다.
// WebView2Loader.dll 을 실행 파일 리소스에서 꺼내 동적으로 불러오므로
// 배포물은 .exe 하나로 끝나고, 런타임이 없으면 조용히 실패하지 않고 네이티브 달력으로 넘어간다.
//
// v1.0.6: "페이지는 로드됐고 위젯도 '그렸다'고 보냈는데 화면에는 아무것도 안 보임" 을 고친다.
//   · 시도별 브라우저 인자(가림 계산 끔 · 소프트웨어 렌더링)로 다시 열어 본다.
//   · WebView2 자식 창(Chrome_WidgetWin…) **전부**의 상태를 남기고, 보이는 자식을 맨 위로 올린다.
//   · 화면을 실제로 떠서(PrintWindow) 칠해졌는지 본다 — '그렸다' 신호만 믿지 않는다.
// v1.0.7: v1.0.6 이 실기기에서 환경 생성 단계부터 실패한 것을 고친다.
//   · 직접 만든 ICoreWebView2EnvironmentOptions 를 없앴다(옵션 nullptr + 환경 변수로 인자 전달).
//   · 시도마다 사용자 데이터 폴더를 나누어 0x8007139F(같은 폴더·다른 인자) 충돌을 없앴다.
//   · 실패한 HRESULT 를 이름·설명과 함께 남긴다.
// v1.0.8: 화면 판정을 고친다 — v1.0.7 실기기 로그에서 웹 화면은 정상이었는데 GDI 사진만으로 버려졌다.
//   · 웹 화면 자식 창이 WS_EX_NOREDIRECTIONBITMAP(DirectComposition)이면 PrintWindow 로는 담기지 않는다.
//     그 사실을 감지해 '창 사진'을 판정 근거에서 뺀다(web_screen.h 의 WebPrintWindowIsBlind).
//   · ICoreWebView2::CapturePreview 로 렌더러가 실제로 그린 그림을 받아 픽셀을 본다(WIC 로 PNG 디코드).
//   · '숨기기 전' 로그를 실제로 숨기기 전에 남긴다(예전에는 put_IsVisible(FALSE) 뒤에 찍혀 보임=0 으로 보였다).
#include "app.h"

#include <objbase.h>
#include <tlhelp32.h>
#include <wincodec.h>
#include <dwmapi.h>

#include <algorithm>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>

#include <WebView2.h>

#include "resource.h"

#ifndef PW_RENDERFULLCONTENT
#define PW_RENDERFULLCONTENT 0x00000002
#endif

namespace {

typedef HRESULT(STDAPICALLTYPE* PFN_CreateCoreWebView2EnvironmentWithOptions)(
    PCWSTR browserExecutableFolder, PCWSTR userDataFolder,
    ICoreWebView2EnvironmentOptions* environmentOptions,
    ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler* environmentCreatedHandler);

PFN_CreateCoreWebView2EnvironmentWithOptions g_createEnv = nullptr;
EventRegistrationToken g_msgToken = {};
EventRegistrationToken g_navToken = {};
EventRegistrationToken g_procToken = {};

const wchar_t* kVirtualHost = L"app.local";

// 창 안에서 열어도 되는 주소인지 (가상 호스트의 우리 화면, 또는 우리 web 폴더의 파일)
std::wstring FileUrlPrefix(const std::wstring& dir) {
    std::wstring url = L"file:///";
    for (wchar_t ch : dir) {
        if (ch == L'\\') {
            url += L'/';
        } else if (ch == L' ') {
            url += L"%20";
        } else {
            url += ch;
        }
    }
    if (!url.empty() && url.back() != L'/') url += L'/';
    return url;
}

std::wstring g_webDir;
std::wstring g_widgetHtml;
bool g_webPrepared = false;

bool SystemUsesDarkTheme() {
    HKEY key;
    if (RegOpenKeyExW(HKEY_CURRENT_USER,
                      L"Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", 0, KEY_READ,
                      &key) != ERROR_SUCCESS) {
        return true;
    }
    DWORD value = 1;
    DWORD size = sizeof(value);
    DWORD type = 0;
    LONG r = RegQueryValueExW(key, L"AppsUseLightTheme", nullptr, &type,
                              reinterpret_cast<LPBYTE>(&value), &size);
    RegCloseKey(key);
    if (r != ERROR_SUCCESS) return true;
    return value == 0;      // AppsUseLightTheme = 0 이면 다크
}

// {"t":"opacity","v":60} 처럼 우리가 정한 모양의 메시지만 읽는다.
bool JsonRaw(const std::wstring& json, const wchar_t* key, size_t* pos) {
    std::wstring pat = L"\"" + std::wstring(key) + L"\"";
    size_t p = json.find(pat);
    if (p == std::wstring::npos) return false;
    p = json.find(L':', p + pat.size());
    if (p == std::wstring::npos) return false;
    p += 1;
    while (p < json.size() && (json[p] == L' ' || json[p] == L'\t')) ++p;
    *pos = p;
    return p < json.size();
}

bool JsonInt(const std::wstring& json, const wchar_t* key, int* out) {
    size_t p = 0;
    if (!JsonRaw(json, key, &p)) return false;
    wchar_t* end = nullptr;
    long v = wcstol(json.c_str() + p, &end, 10);
    if (end == json.c_str() + p) return false;
    *out = static_cast<int>(v);
    return true;
}

bool JsonString(const std::wstring& json, const wchar_t* key, std::wstring* out) {
    size_t p = 0;
    if (!JsonRaw(json, key, &p)) return false;
    if (json[p] != L'"') return false;
    size_t end = json.find(L'"', p + 1);
    if (end == std::wstring::npos) return false;
    *out = json.substr(p + 1, end - p - 1);
    return true;
}

void PostFail(const std::wstring& reason) {
    if (!g_app.hwnd) return;
    wchar_t* copy = new wchar_t[reason.size() + 1];
    wcscpy(copy, reason.c_str());
    PostMessageW(g_app.hwnd, WM_DC_WEB_FAILED, reinterpret_cast<WPARAM>(copy), 0);
}

template <typename T>
class ComBase : public T {
   public:
    ComBase() : m_ref(1) {}
    virtual ~ComBase() {}
    ULONG STDMETHODCALLTYPE AddRef() override {
        return static_cast<ULONG>(InterlockedIncrement(&m_ref));
    }
    ULONG STDMETHODCALLTYPE Release() override {
        LONG n = InterlockedDecrement(&m_ref);
        if (n == 0) delete this;
        return static_cast<ULONG>(n);
    }
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID riid, void** ppv) override {
        if (!ppv) return E_POINTER;
        *ppv = nullptr;
        if (riid == IID_IUnknown) {
            *ppv = static_cast<T*>(this);
            AddRef();
            return S_OK;
        }
        return E_NOINTERFACE;
    }

   private:
    LONG m_ref;
};

// ── 추가 브라우저 인자 — 환경 변수로 넘긴다 (v1.0.7) ────────────
//   v1.0.6 은 MinGW 에 WRL 이 없어 ICoreWebView2EnvironmentOptions 를 손으로 구현해 넘겼고,
//   실기기에서 시도 1(인자 없음)부터 9번 모두 0x80070057(E_INVALIDARG)로 거절당했다.
//   같은 PC 의 v1.0.5 는 옵션을 넘기지 않고(nullptr) 0x00000000 으로 성공했다.
//   → v1.0.7 은 옵션 객체를 없앤다. 인자는 WebView2 가 공식으로 읽는 환경 변수
//     WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS 로 넘기고, 생성이 끝나면 원래 값으로 되돌린다.
const wchar_t* kArgsEnvVar = L"WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS";
std::wstring g_prevArgsEnv;
bool g_hadPrevArgsEnv = false;
int g_argsEnvGeneration = -1;

// 우리가 걸어 둔 환경 변수를 원래대로 되돌린다(다른 WebView2 프로그램에 영향이 남지 않게).
void ArgsEnvRestore() {
    if (g_argsEnvGeneration < 0) return;
    SetEnvironmentVariableW(kArgsEnvVar, g_hadPrevArgsEnv ? g_prevArgsEnv.c_str() : nullptr);
    g_argsEnvGeneration = -1;
    g_prevArgsEnv.clear();
    g_hadPrevArgsEnv = false;
}

// 그 세대(시도)가 걸어 둔 값일 때만 되돌린다 — 늦게 도착한 옛 시도의 콜백이
// 지금 시도의 인자를 지우지 않게.
void ArgsEnvRestoreFor(int generation) {
    if (g_argsEnvGeneration == generation) ArgsEnvRestore();
}

void ArgsEnvSet(const std::wstring& args, int generation) {
    ArgsEnvRestore();
    wchar_t buf[32768];
    DWORD n = GetEnvironmentVariableW(kArgsEnvVar, buf, 32768);
    g_hadPrevArgsEnv = (n > 0 && n < 32768);
    if (g_hadPrevArgsEnv) g_prevArgsEnv.assign(buf, n);
    SetEnvironmentVariableW(kArgsEnvVar, args.empty() ? nullptr : args.c_str());
    g_argsEnvGeneration = generation;
}

// HRESULT 를 "0x8007139F (ERROR_INVALID_STATE — …)" 처럼 읽을 수 있게 만든다.
std::wstring HrText(long hr) {
    wchar_t buf[320];
    const wchar_t* name = dc::WebHrName(hr);
    const wchar_t* why = dc::WebHrExplain(hr);
    if (name && *name && why && *why) {
        swprintf(buf, 320, L"0x%08lX (%s — %s)", static_cast<unsigned long>(hr), name, why);
    } else if (name && *name) {
        swprintf(buf, 320, L"0x%08lX (%s)", static_cast<unsigned long>(hr), name);
    } else {
        swprintf(buf, 320, L"0x%08lX", static_cast<unsigned long>(hr));
    }
    return buf;
}

// 지금 이 PC 에서 돌고 있는 msedgewebview2.exe 수 — 폴더를 붙잡고 있는지 판단하는 참고값.
int CountWebView2Processes() {
    HANDLE snap = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    if (snap == INVALID_HANDLE_VALUE) return -1;
    PROCESSENTRY32W pe = {};
    pe.dwSize = sizeof(pe);
    int count = 0;
    if (Process32FirstW(snap, &pe)) {
        do {
            if (lstrcmpiW(pe.szExeFile, L"msedgewebview2.exe") == 0) count++;
        } while (Process32NextW(snap, &pe));
    }
    CloseHandle(snap);
    return count;
}

// 마지막 환경 생성 실패의 HRESULT·폴더 (창 쪽이 '다시 시도할 실패인가'를 판단한다)
long g_lastEnvError = 0;
std::wstring g_lastEnvFolder;

// ── 시도별 브라우저 인자 ─────────────────────────────
//   규칙은 web_screen.h(dc::WebAttemptArgs) 에 있고 Linux 테스트에서도 확인한다.
std::wstring AttemptArgsOf(int attempt) { return dc::WebAttemptArgs(attempt); }

// ── 문서 생성 시 주입하는 스크립트 ─────────────────────
// 위젯 화면(calendar-widget.html)이 먼저 그려지고, 이 스크립트는 **창 조작**만 맡는다.
// (화면이 스스로 못 뜨는 경우에도 창을 끌어 옮기고 메뉴를 열 수 있게 하는 안전장치)
const char* kInjectedScript = R"JS(
(function(){
  if (window.__dcHost) return;
  window.__dcHost = true;
  try { if (window.chrome && chrome.webview) chrome.webview.postMessage('host-ready'); } catch(e){}
  function post(m){ try { window.chrome.webview.postMessage(m); } catch(e){} }

  // 바탕화면 아이콘·파일을 달력 위로 끌어다 놓아도 사이트로 이동하지 않게 막는다(호스트 차단의 2차 방어).
  ['dragenter', 'dragover', 'dragleave', 'drop'].forEach(function (n) {
    window.addEventListener(n, function (e) { e.preventDefault(); e.stopPropagation(); }, true);
  });

  function style(){
    if (document.getElementById('dcHostStyle')) return;
    var s = document.createElement('style');
    s.id = 'dcHostStyle';
    s.textContent = '::-webkit-scrollbar{width:8px;height:8px}' +
      '::-webkit-scrollbar-thumb{background:rgba(130,140,170,.32);border-radius:8px}' +
      'html,body{overscroll-behavior:none}';
    (document.head || document.documentElement).appendChild(s);
  }

  function wire(){
    style();
    var head = document.getElementById('head');
    if (head) {
      head.addEventListener('mousedown', function(e){
        if (e.button !== 0) return;
        if (e.target && e.target.closest && e.target.closest('button,a,input,select,textarea,#grip')) return;
        post({t:'drag'});
      });
    }
    var grip = document.getElementById('grip');
    if (grip) grip.addEventListener('mousedown', function(e){ e.preventDefault(); post({t:'resize'}); });
    document.addEventListener('contextmenu', function(e){ e.preventDefault(); post({t:'menu'}); });
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', wire);
  else wire();

  // v1.0.10: 브라우저가 어떤 렌더러로 그리는지 호스트에 알린다.
  //   --disable-gpu 같은 인자가 브라우저까지 도달했는지 확인할 유일한 방법이다
  //   (CDP SystemInfo.getInfo 는 페이지 대상에서 0x80070057 로 거절된다).
  function reportGpu(){
    var r = '';
    try {
      var c = document.createElement('canvas');
      c.width = 16; c.height = 16;
      var gl = c.getContext('webgl') || c.getContext('experimental-webgl');
      if (gl) {
        var ext = gl.getExtension('WEBGL_debug_renderer_info');
        r = String(ext ? gl.getParameter(ext.UNMASKED_RENDERER_WEBGL) : gl.getParameter(gl.RENDERER));
      }
    } catch (e) { r = ''; }
    try { post({t:'gpu', r: r, ua: String(navigator.userAgent || '')}); } catch (e) {}
  }
  if (document.readyState === 'complete') setTimeout(reportGpu, 120);
  else window.addEventListener('load', function(){ setTimeout(reportGpu, 120); });

  // v1.0.10: '그림으로 표시' 모드 — 사용자가 누르고 고칠 때마다 호스트가 새 그림을 뜨게 한다.
  var frameOn = false;
  try {
    if (window.chrome && chrome.webview && chrome.webview.addEventListener) {
      chrome.webview.addEventListener('message', function(ev){
        var d = ev && ev.data;
        if (d && d.t === 'frame-mode') frameOn = !!d.on;
      });
    }
  } catch (e) {}
  var repaintPending = false;
  function askRepaint(){
    if (!frameOn) return;
    if (repaintPending) return;
    repaintPending = true;
    setTimeout(function(){ repaintPending = false; try { post({t:'repaint'}); } catch (e) {} }, 160);
  }
  ['pointerdown', 'pointerup', 'click', 'keydown', 'wheel'].forEach(function(n){
    window.addEventListener(n, askRepaint, true);
  });
})();
)JS";

// ── 웹 화면의 자식 창(WebView2 가 만드는 Chrome_WidgetWin…) 상태 ────────
//   v1.0.5: "로드 완료"만 보고 스플래시를 지우면, 실제로는 화면에 그리지 못한 채
//   흰 화면에 멈추는 일이 있었다. 그래서 자식 창이 **있고·보이고·크기가 맞는지**를 직접 본다.
//   v1.0.6: 자식 창이 하나가 아닐 수 있다(WebView2 는 합성용·내용용 창을 함께 만든다).
//           가장 큰 것 하나만 보면 **숨은 창을 골라 "보임=0"으로 잘못 판단**할 수 있어서
//           모든 자식 창을 모아 각각 기록하고, 보이는 자식을 기준으로 판단한다.
struct WebKid {
    HWND hwnd = nullptr;
    std::wstring cls;
    RECT rc = {0, 0, 0, 0};   // 부모(우리 창) 클라이언트 좌표
    bool visible = false;
    bool ownVisible = false;  // 자식 자신의 WS_VISIBLE
    LONG_PTR exStyle = 0;
    long long area = 0;
};

BOOL CALLBACK CollectWebChild(HWND child, LPARAM lparam) {
    auto* out = reinterpret_cast<std::vector<WebKid>*>(lparam);
    if (!out || !g_app.hwnd) return TRUE;
    wchar_t cls[80] = {0};
    if (!GetClassNameW(child, cls, 80)) return TRUE;
    if (wcsncmp(cls, L"Chrome_WidgetWin", 16) != 0 &&
        wcsncmp(cls, L"Chrome_RenderWidgetHostHWND", 27) != 0) {
        return TRUE;
    }
    RECT wr;
    if (!GetWindowRect(child, &wr)) return TRUE;
    POINT tl = {wr.left, wr.top};
    ScreenToClient(g_app.hwnd, &tl);
    long long w = wr.right - wr.left;
    long long h = wr.bottom - wr.top;
    WebKid kid;
    kid.hwnd = child;
    kid.cls = cls;
    kid.rc = RECT{tl.x, tl.y, tl.x + static_cast<LONG>(w), tl.y + static_cast<LONG>(h)};
    kid.visible = IsWindowVisible(child) != 0;
    kid.ownVisible = (GetWindowLongPtrW(child, GWL_STYLE) & WS_VISIBLE) != 0;
    kid.exStyle = GetWindowLongPtrW(child, GWL_EXSTYLE);
    kid.area = w * h;
    out->push_back(kid);
    return TRUE;
}

std::vector<WebKid> WebChildren() {
    std::vector<WebKid> kids;
    if (!g_app.hwnd) return kids;
    EnumChildWindows(g_app.hwnd, CollectWebChild, reinterpret_cast<LPARAM>(&kids));
    return kids;
}

// 보이는 자식 중 가장 큰 것(없으면 nullptr)
const WebKid* BestVisibleChild(const std::vector<WebKid>& kids) {
    const WebKid* best = nullptr;
    for (const auto& k : kids) {
        if (!k.visible) continue;
        if (!best || k.area > best->area) best = &k;
    }
    return best;
}

bool ExtractResource(int resId, const std::wstring& target, bool skipIfSameSize) {
    HRSRC res = FindResourceW(g_app.inst, MAKEINTRESOURCEW(resId), RT_RCDATA);
    if (!res) {
        LogLine(L"리소스 %d 를 찾지 못했습니다", resId);
        return false;
    }
    DWORD size = SizeofResource(g_app.inst, res);
    HGLOBAL data = LoadResource(g_app.inst, res);
    if (!data || size == 0) {
        LogLine(L"리소스 %d 읽기 실패", resId);
        return false;
    }
    const void* ptr = LockResource(data);
    if (!ptr) return false;

    if (skipIfSameSize) {
        // v1.0.5: 크기만 보지 않고 내용까지 비교한다 — 예전 화면 파일이 남아
        //         '그렸다' 신호를 보내지 않는 일을 막는다.
        std::vector<unsigned char> existing;
        if (ReadAllBytes(target, &existing) && existing.size() == size &&
            memcmp(existing.data(), ptr, size) == 0) {
            return true;
        }
    }
    if (!WriteAllBytes(target, ptr, size)) {
        LogLine(L"파일 쓰기 실패: %s", target.c_str());
        return false;
    }
    return true;
}

bool PrepareWebAssets() {
    if (g_webPrepared) return true;
    g_webDir = JoinPath(g_app.dataDir, L"web");
    if (!EnsureDir(g_webDir)) {
        LogLine(L"웹 폴더를 만들지 못했습니다: %s", g_webDir.c_str());
        return false;
    }
    g_widgetHtml = JoinPath(g_webDir, L"calendar-widget.html");
    if (!ExtractResource(IDR_WIDGET_HTML, g_widgetHtml, true)) return false;
    LogLine(L"위젯 화면 파일 준비: %s", g_widgetHtml.c_str());

    // v1.0.21 — 실행 파일에 박아 둔 index.html 사본은 없앴다('웹 일정수첩 열기'는 살아 있는
    //   웹 주소를 연다). 위젯 화면(calendar-widget.html)만 푼다.

    std::wstring loader = JoinPath(g_app.dataDir, L"WebView2Loader.dll");
    if (!ExtractResource(IDR_WEBVIEW2_LOADER, loader, true)) {
        LogLine(L"WebView2Loader.dll 준비 실패");
        return false;
    }
    g_webPrepared = true;
    return true;
}

class WebMessageHandler;
class NavigationHandler;
class ProcessFailedHandler;
class ControllerHandler;
class EnvironmentHandler;

// ── 사용자 데이터 폴더 이어받기 (v1.0.7) ─────────────────
//   시도 2·3 은 폴더가 다르기 때문에 그대로 두면 로그인(localStorage 의 세션)과 저장 문서가 사라진다.
//   → 그 폴더를 처음 쓸 때만 원래 폴더의 저장소를 복사해 온다.
//     (이미 만든 폴더는 그 안에 더 새로운 로그인이 있을 수 있으므로 건드리지 않는다)
bool PathIsDir(const std::wstring& path) {
    DWORD a = GetFileAttributesW(path.c_str());
    return a != INVALID_FILE_ATTRIBUTES && (a & FILE_ATTRIBUTE_DIRECTORY) != 0;
}

int CopyTree(const std::wstring& from, const std::wstring& to) {
    if (!PathIsDir(from)) {
        if (!FileExists(from)) return 0;
        size_t slash = to.find_last_of(L'\\');
        if (slash != std::wstring::npos) EnsureDir(to.substr(0, slash));
        return CopyFileW(from.c_str(), to.c_str(), FALSE) ? 1 : 0;
    }
    EnsureDir(to);
    int copied = 0;
    WIN32_FIND_DATAW fd;
    HANDLE h = FindFirstFileW((from + L"\\*").c_str(), &fd);
    if (h == INVALID_HANDLE_VALUE) return 0;
    do {
        if (lstrcmpW(fd.cFileName, L".") == 0 || lstrcmpW(fd.cFileName, L"..") == 0) continue;
        std::wstring src = from + L"\\" + fd.cFileName;
        std::wstring dst = to + L"\\" + fd.cFileName;
        if (fd.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) {
            copied += CopyTree(src, dst);
        } else if (CopyFileW(src.c_str(), dst.c_str(), FALSE)) {
            copied++;
        }
    } while (FindNextFileW(h, &fd));
    FindClose(h);
    return copied;
}

void InheritPrimaryProfile(const std::wstring& primary, const std::wstring& target) {
    // 이미 이어받았거나 이미 저장소가 있는 폴더는 건드리지 않는다
    //   (그 안에 더 새로운 로그인·문서가 있을 수 있다).
    std::wstring marker = target + L"\\EBWebView\\.dc-inherited";
    if (FileExists(marker) || PathIsDir(target + L"\\EBWebView\\Default\\Local Storage")) {
        LogLine(L"사용자 데이터 폴더가 이미 있어 그대로 씁니다: %s", target.c_str());
        return;
    }
    EnsureDir(target);
    if (!PathIsDir(primary + L"\\EBWebView")) {
        LogLine(L"이어받을 원래 프로필이 아직 없습니다(처음 사용): %s", primary.c_str());
        return;
    }
    // localStorage(로그인 세션) · 쿠키 · 환경 설정만 가져온다. 캐시는 복사하지 않는다.
    static const wchar_t* kItems[] = {
        L"EBWebView\\Local State",
        L"EBWebView\\Default\\Preferences",
        L"EBWebView\\Default\\Local Storage",
        L"EBWebView\\Default\\Session Storage",
        L"EBWebView\\Default\\Network\\Cookies",
        L"EBWebView\\Default\\Network\\Cookies-journal",
    };
    int copied = 0;
    for (const wchar_t* item : kItems) {
        copied += CopyTree(primary + L"\\" + item, target + L"\\" + item);
    }
    const char kMark[] = "inherited from webview2 (DesktopCalendar 1.0.7)";
    WriteAllBytes(marker, kMark, sizeof(kMark) - 1);
    LogLine(L"로그인·저장 문서 이어받기: %s → %s (%d개 파일)", primary.c_str(), target.c_str(), copied);
}

// ── 스크립트 주입 결과 (실패하면 로그만 남긴다) ───────
class ScriptHandler : public ComBase<ICoreWebView2AddScriptToExecuteOnDocumentCreatedCompletedHandler> {
   public:
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID riid, void** ppv) override {
        if (!ppv) return E_POINTER;
        *ppv = nullptr;
        if (riid == IID_IUnknown ||
            riid == IID_ICoreWebView2AddScriptToExecuteOnDocumentCreatedCompletedHandler) {
            *ppv = static_cast<ICoreWebView2AddScriptToExecuteOnDocumentCreatedCompletedHandler*>(this);
            AddRef();
            return S_OK;
        }
        return E_NOINTERFACE;
    }

    HRESULT STDMETHODCALLTYPE Invoke(HRESULT result, LPCWSTR id) override {
        (void)id;
        if (FAILED(result)) {
            LogLine(L"주입 스크립트 등록 실패 (HRESULT 0x%08lX)", static_cast<unsigned long>(result));
        } else {
            LogLine(L"주입 스크립트 등록 완료 (위젯 모드·드래그·일정 캐시)");
        }
        Release();
        return S_OK;
    }
};

// ── 메시지 처리 ─────────────────────────────────────
class WebMessageHandler : public ComBase<ICoreWebView2WebMessageReceivedEventHandler> {
   public:
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID riid, void** ppv) override {
        if (!ppv) return E_POINTER;
        *ppv = nullptr;
        if (riid == IID_IUnknown || riid == IID_ICoreWebView2WebMessageReceivedEventHandler) {
            *ppv = static_cast<ICoreWebView2WebMessageReceivedEventHandler*>(this);
            AddRef();
            return S_OK;
        }
        return E_NOINTERFACE;
    }

    HRESULT STDMETHODCALLTYPE Invoke(ICoreWebView2* sender,
                                     ICoreWebView2WebMessageReceivedEventArgs* args) override {
        (void)sender;
        if (!args) return S_OK;
        LPWSTR raw = nullptr;
        if (SUCCEEDED(args->TryGetWebMessageAsString(&raw)) && raw) {
            std::wstring text(raw);
            CoTaskMemFree(raw);
            if (text.compare(0, 5, L"cache") == 0) {
                NativeCacheSaveFromText(WideToUtf8(text));
            }
            return S_OK;
        }
        LPWSTR json = nullptr;
        if (SUCCEEDED(args->get_WebMessageAsJson(&json)) && json) {
            std::wstring text(json);
            CoTaskMemFree(json);
            HandleCommand(text);
        }
        return S_OK;
    }

   private:
    static int CellsOf(const std::wstring& json) {
        int cells = 0;
        JsonInt(json, L"cells", &cells);
        return cells;
    }

    static void HandleCommand(const std::wstring& json) {
        std::wstring type;
        if (!JsonString(json, L"t", &type)) return;

        if (type == L"drag") {
            ReleaseCapture();
            SendMessageW(g_app.hwnd, WM_NCLBUTTONDOWN, HTCAPTION, 0);
        } else if (type == L"resize") {
            ReleaseCapture();
            SendMessageW(g_app.hwnd, WM_NCLBUTTONDOWN, HTBOTTOMRIGHT, 0);
        } else if (type == L"menu") {
            PostMessageW(g_app.hwnd, WM_CONTEXTMENU, reinterpret_cast<WPARAM>(g_app.hwnd),
                         MAKELPARAM(-1, -1));
        } else if (type == L"opacity") {
            int v = 100;
            if (!JsonInt(json, L"v", &v)) return;
            if (v < 20) v = 20;
            if (v > 100) v = 100;
            if (v == g_app.st.opacity) return;
            g_app.st.opacity = v;
            WindowApplyOpacity();
            SettingsSave();
            LogLine(L"위젯에서 투명도 %d%% 로 바꿈", v);
        } else if (type == L"zoom") {
            int v = 100;
            if (!JsonInt(json, L"v", &v)) return;
            if (v < 80) v = 80;
            if (v > 160) v = 160;
            if (v == g_app.st.fontScale) return;
            g_app.st.fontScale = v;
            WebViewSetZoom(v / 100.0);
            SettingsSave();
            LogLine(L"위젯에서 글자 크기 %d%% 로 바꿈", v);
        } else if (type == L"mode") {
            int v = MODE_TOP;
            if (!JsonInt(json, L"v", &v)) return;
            if (v < MODE_DESKTOP || v > MODE_NORMAL) return;
            if (v == g_app.st.mode) return;
            g_app.st.mode = v;
            LogLine(L"위젯에서 창 배치를 %d 로 바꿈", v);
            WindowApplyMode(true);
            TrayUpdateTip();
        } else if (type == L"state-request") {
            WebPostState();
        } else if (type == L"repaint") {
            // v1.0.10: '그림으로 표시' 모드에서만 의미가 있다 — 페이지가 바뀌었으니 새 그림을 뜨다.
            if (g_app.frameMode) WebViewFrameCaptureStart();
        } else if (type == L"gpu") {
            // v1.0.10: 브라우저 렌더러 — 인자(--disable-gpu …)가 도달했는지 보는 근거
            std::wstring r, ua;
            JsonString(json, L"r", &r);
            JsonString(json, L"ua", &ua);
            g_app.webGpuRenderer = WideToUtf8(r);
            g_app.webUserAgent = WideToUtf8(ua);
            g_app.webGpuClass = static_cast<int>(dc::ClassifyGpuRenderer(g_app.webGpuRenderer));
            g_app.webGpuProbe = 2;
            LogLine(L"브라우저 렌더러: %s → %s",
                    r.empty() ? L"(WebGL 없음)" : r.c_str(),
                    dc::GpuRendererClassName(static_cast<dc::GpuRendererClass>(g_app.webGpuClass)));
            if (!ua.empty()) LogLine(L"브라우저 정보: %s", ua.c_str());
            LogLine(L"브라우저 인자 확인: gpu-compositing 끔=%d · disable-gpu=%d · 가림계산 끔=%d · 소프트웨어 렌더러=%d",
                    WebViewAttemptArgs(g_app.webAttempt).find(L"--disable-gpu-compositing") !=
                            std::wstring::npos
                        ? 1
                        : 0,
                    WebViewAttemptArgs(g_app.webAttempt).find(L"--disable-gpu ") != std::wstring::npos ? 1 : 0,
                    WebViewAttemptArgs(g_app.webAttempt).find(L"CalculateNativeWinOcclusion") !=
                            std::wstring::npos
                        ? 1
                        : 0,
                    g_app.webGpuClass == static_cast<int>(dc::GPU_SOFTWARE) ? 1 : 0);
        } else if (type == L"painted") {
            // v1.0.6: 위젯이 "화면을 그렸다"고 알린다 — 다만 이 신호는 **스크립트가 돌았다**는 뜻이고
            //         화면에 칠해졌다는 뜻은 아니다. 호스트가 화면을 따로 검사한다(WM_DC_WEB_PAINTED).
            std::wstring vis;
            if (JsonString(json, L"vis", &vis)) {
                bool pageVisible = (vis == L"visible");
                g_app.webPageVisible = pageVisible;
            }
            // v1.0.8: 위젯이 그린 달력 칸 수(42 = 6주)와 크기·글자 수를 함께 남긴다.
            //   '화면이 그려졌다'를 판단하는 두 번째 근거로 쓴다(캡처를 못 받은 PC 대비).
            g_app.webCells = CellsOf(json);
            int paintOk = 1;
            if (JsonInt(json, L"ok", &paintOk)) g_app.webPaintOk = (paintOk != 0);
            int iw = 0, ih = 0, itext = 0;
            JsonInt(json, L"w", &iw);
            JsonInt(json, L"h", &ih);
            JsonInt(json, L"text", &itext);
            LogLine(L"위젯 그렸다 신호: visibility=%s cells=%d 크기=%dx%d 글자=%d ok=%d",
                    g_app.webPageVisible ? L"visible" : L"hidden", g_app.webCells, iw, ih, itext,
                    g_app.webPaintOk ? 1 : 0);
            int ok = 1;
            if (JsonInt(json, L"ok", &ok) && ok == 0) {
                std::wstring err;
                if (JsonString(json, L"err", &err)) LogLine(L"위젯 그리기 오류: %s", err.c_str());
            }
            if (g_app.hwnd) PostMessageW(g_app.hwnd, WM_DC_WEB_PAINTED, 0, 0);
        } else if (type == L"visibility") {
            std::wstring vis;
            if (!JsonString(json, L"v", &vis)) return;
            bool pageVisible = (vis == L"visible");
            LogLine(L"위젯 페이지 보임 상태: %s", vis.c_str());
            if (g_app.hwnd) PostMessageW(g_app.hwnd, WM_DC_WEB_VIS, pageVisible ? 0 : 1, 0);
        } else if (type == L"js-error") {
            std::wstring msg, where;
            JsonString(json, L"msg", &msg);
            JsonString(json, L"at", &where);
            LogLine(L"위젯 스크립트 오류: %s (%s)", msg.c_str(), where.c_str());
        } else if (type == L"console") {
            std::wstring msg;
            if (JsonString(json, L"msg", &msg)) LogLine(L"위젯 콘솔: %s", msg.c_str());
        } else if (type == L"theme") {
            std::wstring v;
            if (!JsonString(json, L"v", &v)) return;
            bool dark = (v != L"light");
            WebViewSetBackground(dark);
            if (g_app.hwnd) InvalidateRect(g_app.hwnd, nullptr, TRUE);
        }
    }
};

// ── 창 안 주소 이동 차단 (드롭·링크로 달력이 다른 곳으로 날아가지 않게) ──
bool IsInternalUrl(const std::wstring& url) {
    if (url.empty()) return true;
    if (url.compare(0, 18, L"https://app.local/") == 0) return true;
    if (url.compare(0, 18, L"https://app.local") == 0) return true;
    if (url.compare(0, 6, L"about:") == 0) return true;
    if (url.compare(0, 8, L"file:///") == 0) {
        static const std::wstring prefix = FileUrlPrefix(g_webDir);
        if (url.compare(0, prefix.size(), prefix) == 0) return true;
    }
    return false;
}

class NavigationStartingHandler : public ComBase<ICoreWebView2NavigationStartingEventHandler> {
   public:
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID riid, void** ppv) override {
        if (!ppv) return E_POINTER;
        *ppv = nullptr;
        if (riid == IID_IUnknown || riid == IID_ICoreWebView2NavigationStartingEventHandler) {
            *ppv = static_cast<ICoreWebView2NavigationStartingEventHandler*>(this);
            AddRef();
            return S_OK;
        }
        return E_NOINTERFACE;
    }

    HRESULT STDMETHODCALLTYPE Invoke(ICoreWebView2* sender,
                                     ICoreWebView2NavigationStartingEventArgs* args) override {
        (void)sender;
        if (!args) return S_OK;
        LPWSTR uri = nullptr;
        std::wstring url;
        if (SUCCEEDED(args->get_Uri(&uri)) && uri) {
            url = uri;
            CoTaskMemFree(uri);
        }
        if (IsInternalUrl(url)) return S_OK;
        args->put_Cancel(TRUE);
        LogLine(L"창 안 이동 차단: %s", url.c_str());
        return S_OK;
    }
};

class NewWindowHandler : public ComBase<ICoreWebView2NewWindowRequestedEventHandler> {
   public:
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID riid, void** ppv) override {
        if (!ppv) return E_POINTER;
        *ppv = nullptr;
        if (riid == IID_IUnknown || riid == IID_ICoreWebView2NewWindowRequestedEventHandler) {
            *ppv = static_cast<ICoreWebView2NewWindowRequestedEventHandler*>(this);
            AddRef();
            return S_OK;
        }
        return E_NOINTERFACE;
    }

    HRESULT STDMETHODCALLTYPE Invoke(ICoreWebView2* sender,
                                     ICoreWebView2NewWindowRequestedEventArgs* args) override {
        (void)sender;
        if (!args) return S_OK;
        LPWSTR uri = nullptr;
        std::wstring url;
        if (SUCCEEDED(args->get_Uri(&uri)) && uri) {
            url = uri;
            CoTaskMemFree(uri);
        }
        args->put_Handled(TRUE);  // 새 창을 열지 않는다(달력이 바뀌는 사고 방지)
        LogLine(L"새 창 요청 차단: %s", url.c_str());
        return S_OK;
    }
};

class DownloadHandler : public ComBase<ICoreWebView2DownloadStartingEventHandler> {
   public:
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID riid, void** ppv) override {
        if (!ppv) return E_POINTER;
        *ppv = nullptr;
        if (riid == IID_IUnknown || riid == IID_ICoreWebView2DownloadStartingEventHandler) {
            *ppv = static_cast<ICoreWebView2DownloadStartingEventHandler*>(this);
            AddRef();
            return S_OK;
        }
        return E_NOINTERFACE;
    }

    HRESULT STDMETHODCALLTYPE Invoke(ICoreWebView2* sender,
                                     ICoreWebView2DownloadStartingEventArgs* args) override {
        (void)sender;
        if (args) args->put_Cancel(TRUE);
        LogLine(L"창 안 내려받기 요청 차단");
        return S_OK;
    }
};

// ── 페이지 로드 결과 ────────────────────────────────
class NavigationHandler : public ComBase<ICoreWebView2NavigationCompletedEventHandler> {
   public:
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID riid, void** ppv) override {
        if (!ppv) return E_POINTER;
        *ppv = nullptr;
        if (riid == IID_IUnknown || riid == IID_ICoreWebView2NavigationCompletedEventHandler) {
            *ppv = static_cast<ICoreWebView2NavigationCompletedEventHandler*>(this);
            AddRef();
            return S_OK;
        }
        return E_NOINTERFACE;
    }

    HRESULT STDMETHODCALLTYPE Invoke(ICoreWebView2* sender,
                                     ICoreWebView2NavigationCompletedEventArgs* args) override {
        (void)sender;
        BOOL ok = FALSE;
        if (args) args->get_IsSuccess(&ok);
        if (ok) {
            LogLine(L"웹 화면 로드 완료");
            if (g_app.hwnd) PostMessageW(g_app.hwnd, WM_DC_WEB_READY, 0, 0);
            WebPostState();
        } else {
            COREWEBVIEW2_WEB_ERROR_STATUS status = COREWEBVIEW2_WEB_ERROR_STATUS_UNKNOWN;
            if (args) args->get_WebErrorStatus(&status);
            wchar_t msg[256];
            swprintf(msg, 256, L"웹 화면 주소를 열지 못했습니다 (오류 %d)", static_cast<int>(status));
            LogLine(L"%s", msg);
            PostFail(msg);
        }
        return S_OK;
    }
};

// ── 프로세스 실패 ──────────────────────────────────
class ProcessFailedHandler : public ComBase<ICoreWebView2ProcessFailedEventHandler> {
   public:
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID riid, void** ppv) override {
        if (!ppv) return E_POINTER;
        *ppv = nullptr;
        if (riid == IID_IUnknown || riid == IID_ICoreWebView2ProcessFailedEventHandler) {
            *ppv = static_cast<ICoreWebView2ProcessFailedEventHandler*>(this);
            AddRef();
            return S_OK;
        }
        return E_NOINTERFACE;
    }

    HRESULT STDMETHODCALLTYPE Invoke(ICoreWebView2* sender,
                                     ICoreWebView2ProcessFailedEventArgs* args) override {
        (void)sender;
        COREWEBVIEW2_PROCESS_FAILED_KIND kind = COREWEBVIEW2_PROCESS_FAILED_KIND_BROWSER_PROCESS_EXITED;
        if (args) args->get_ProcessFailedKind(&kind);
        LogLine(L"웹뷰2 프로세스 실패: kind=%d", static_cast<int>(kind));
        if (kind == COREWEBVIEW2_PROCESS_FAILED_KIND_BROWSER_PROCESS_EXITED) {
            PostFail(L"웹뷰2 프로세스가 종료되었습니다");
        }
        return S_OK;
    }
};

// ── 컨트롤러 완료 ──────────────────────────────────
class ControllerHandler : public ComBase<ICoreWebView2CreateCoreWebView2ControllerCompletedHandler> {
   public:
    explicit ControllerHandler(int generation) : m_generation(generation) {}

    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID riid, void** ppv) override {
        if (!ppv) return E_POINTER;
        *ppv = nullptr;
        if (riid == IID_IUnknown ||
            riid == IID_ICoreWebView2CreateCoreWebView2ControllerCompletedHandler) {
            *ppv = static_cast<ICoreWebView2CreateCoreWebView2ControllerCompletedHandler*>(this);
            AddRef();
            return S_OK;
        }
        return E_NOINTERFACE;
    }

    HRESULT STDMETHODCALLTYPE Invoke(HRESULT result, ICoreWebView2Controller* controller) override {
        // v1.0.6: 시도를 넘긴 뒤에 도착한 옛 시도의 결과는 버린다(엉뚱한 컨트롤러가 붙는 일 방지).
        if (m_generation != g_app.webGeneration) {
            LogLine(L"옛 시도(%d)의 컨트롤러 결과를 무시합니다(지금 시도 %d)", m_generation,
                    g_app.webGeneration);
            if (controller) controller->Close();
            Release();
            return S_OK;
        }
        if (FAILED(result) || !controller) {
            wchar_t msg[256];
            swprintf(msg, 256, L"WebView2 화면을 붙이지 못했습니다 (HRESULT 0x%08lX)",
                     static_cast<unsigned long>(result));
            LogLine(L"%s", msg);
            PostFail(msg);
            Release();
            return S_OK;
        }
        LogLine(L"WebView2 컨트롤러 생성 완료 (시도 %d)", g_app.webAttempt + 1);
        g_app.webviewController = controller;
        controller->AddRef();
        // v1.0.6: 보임 → 크기 → 보임 순서로 확실히 잡는다.
        //   (크기가 0 인 상태에서 보임을 켜면 WebView2 가 자식 창을 숨긴 채로 남는 경우가 있다)
        controller->put_IsVisible(TRUE);
        RECT rc;
        GetClientRect(g_app.hwnd, &rc);
        RECT wr;
        GetWindowRect(g_app.hwnd, &wr);
        if (rc.right <= 0 || rc.bottom <= 0) {
            rc.right = 1;
            rc.bottom = 1;
            LogLine(L"경고: 창 크기가 0 입니다 — 웹 화면 크기를 1x1 로 둡니다");
        }
        HRESULT hrB = controller->put_Bounds(rc);
        HRESULT hrV = controller->put_IsVisible(TRUE);
        controller->put_ZoomFactor(g_app.st.fontScale / 100.0);
        LogLine(L"웹 화면 크기 지정: 클라이언트 %ldx%ld (창 %ldx%ld @%ld,%ld) bounds=0x%08lX visible=0x%08lX",
                rc.right, rc.bottom, wr.right - wr.left, wr.bottom - wr.top, wr.left, wr.top,
                static_cast<unsigned long>(hrB), static_cast<unsigned long>(hrV));

        // v1.0.4: 화면 배경을 투명(알파 0)으로 둔다 → CSS 의 rgba 배경만 비치고
        //         날짜·일정 글씨는 100% 불투명으로 선명하게 남는다.
        //         (불투명 창 모드에서는 테마 색을 그대로 깔아 준다)
        WebViewSetBackground(SystemUsesDarkTheme());

        // 바탕화면 아이콘·파일을 달력 위로 끌어다 놓아도 그 파일/사이트로 이동하지 않게 한다.
        ICoreWebView2Controller4* controller4 = nullptr;
        if (SUCCEEDED(controller->QueryInterface(IID_ICoreWebView2Controller4,
                                                 reinterpret_cast<void**>(&controller4))) &&
            controller4) {
            HRESULT dropHr = controller4->put_AllowExternalDrop(FALSE);
            controller4->Release();
            LogLine(L"외부 드롭 차단(AllowExternalDrop=FALSE) → 0x%08lX",
                    static_cast<unsigned long>(dropHr));
        } else {
            LogLine(L"ICoreWebView2Controller4 를 얻지 못해 외부 드롭 차단을 못 했습니다(주소 이동 차단으로 대신)");
        }

        ICoreWebView2* webview = nullptr;
        if (FAILED(controller->get_CoreWebView2(&webview)) || !webview) {
            PostFail(L"WebView2 화면 객체를 얻지 못했습니다");
            Release();
            return S_OK;
        }
        g_app.webview = webview;
        webview->AddRef();

        ICoreWebView2Settings* settings = nullptr;
        if (SUCCEEDED(webview->get_Settings(&settings)) && settings) {
            settings->put_IsScriptEnabled(TRUE);
            settings->put_AreDefaultScriptDialogsEnabled(TRUE);
            settings->put_IsWebMessageEnabled(TRUE);
            settings->put_AreDefaultContextMenusEnabled(FALSE);
            settings->put_AreDevToolsEnabled(FALSE);
            settings->put_IsStatusBarEnabled(FALSE);
            settings->put_IsZoomControlEnabled(FALSE);
            ICoreWebView2Settings3* s3 = nullptr;
            if (SUCCEEDED(settings->QueryInterface(IID_ICoreWebView2Settings3, reinterpret_cast<void**>(&s3))) &&
                s3) {
                s3->put_AreBrowserAcceleratorKeysEnabled(FALSE);
                s3->Release();
            }
            settings->Release();
        }

        {
            ICoreWebView2WebMessageReceivedEventHandler* msgHandler = new WebMessageHandler();
            webview->add_WebMessageReceived(msgHandler, &g_msgToken);
            msgHandler->Release();
            ICoreWebView2NavigationCompletedEventHandler* navHandler = new NavigationHandler();
            webview->add_NavigationCompleted(navHandler, &g_navToken);
            navHandler->Release();
            ICoreWebView2ProcessFailedEventHandler* procHandler = new ProcessFailedHandler();
            webview->add_ProcessFailed(procHandler, &g_procToken);
            procHandler->Release();
            EventRegistrationToken navStartToken = {};
            ICoreWebView2NavigationStartingEventHandler* navStart = new NavigationStartingHandler();
            webview->add_NavigationStarting(navStart, &navStartToken);
            navStart->Release();
            EventRegistrationToken newWinToken = {};
            ICoreWebView2NewWindowRequestedEventHandler* newWin = new NewWindowHandler();
            webview->add_NewWindowRequested(newWin, &newWinToken);
            newWin->Release();
            ICoreWebView2_4* webview4 = nullptr;
            if (SUCCEEDED(webview->QueryInterface(IID_ICoreWebView2_4, reinterpret_cast<void**>(&webview4))) &&
                webview4) {
                EventRegistrationToken dlToken = {};
                ICoreWebView2DownloadStartingEventHandler* dl = new DownloadHandler();
                webview4->add_DownloadStarting(dl, &dlToken);
                dl->Release();
                webview4->Release();
            }
        }

        std::wstring script = Utf8ToWide(kInjectedScript);
        webview->AddScriptToExecuteOnDocumentCreated(script.c_str(), new ScriptHandler());

        ICoreWebView2_3* webview3 = nullptr;
        // v1.0.6: 주소에 버전·시각을 붙여 **예전에 캐시된 화면 파일이 다시 로드되지 않게** 한다.
        wchar_t urlBuf[256];
        swprintf(urlBuf, 256, L"https://app.local/calendar-widget.html?dcv=" DC_APP_VERSION L"&n=%lu",
                 static_cast<unsigned long>(GetTickCount()));
        if (SUCCEEDED(webview->QueryInterface(IID_ICoreWebView2_3, reinterpret_cast<void**>(&webview3))) &&
            webview3) {
            webview3->SetVirtualHostNameToFolderMapping(kVirtualHost, g_webDir.c_str(),
                                                        COREWEBVIEW2_HOST_RESOURCE_ACCESS_KIND_ALLOW);
            webview3->Release();
            webview->Navigate(urlBuf);
        } else {
            std::wstring url = L"file:///" + g_webDir + L"/calendar-widget.html?dcv=" DC_APP_VERSION;
            for (auto& ch : url) {
                if (ch == L'\\') ch = L'/';
            }
            webview->Navigate(url.c_str());
        }
        LogLine(L"웹 화면 이동 요청: %s", urlBuf);
        WebViewEnsureVisible();
        WebViewLogChildTree(L"컨트롤러 생성 직후");
        Release();
        return S_OK;
    }

   private:
    int m_generation = 0;
};

// ── 환경 완료 ──────────────────────────────────────
class EnvironmentHandler
    : public ComBase<ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler> {
   public:
    explicit EnvironmentHandler(int generation) : m_generation(generation) {}

    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID riid, void** ppv) override {
        if (!ppv) return E_POINTER;
        *ppv = nullptr;
        if (riid == IID_IUnknown ||
            riid == IID_ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler) {
            *ppv = static_cast<ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler*>(this);
            AddRef();
            return S_OK;
        }
        return E_NOINTERFACE;
    }

    HRESULT STDMETHODCALLTYPE Invoke(HRESULT result, ICoreWebView2Environment* env) override {
        if (m_generation != g_app.webGeneration) {
            LogLine(L"옛 시도(%d)의 환경 결과를 무시합니다", m_generation);
            Release();
            return S_OK;
        }
        // v1.0.7: 우리가 걸었던 추가 인자 환경 변수를 바로 되돌린다.
        ArgsEnvRestoreFor(m_generation);
        if (FAILED(result) || !env) {
            g_lastEnvError = result;
            std::wstring detail = HrText(result);
            LogLine(L"WebView2 환경 생성 실패 — %s · 폴더: %s · msedgewebview2.exe %d개 실행 중",
                    detail.c_str(), g_lastEnvFolder.c_str(), CountWebView2Processes());
            wchar_t msg[512];
            swprintf(msg, 512, L"WebView2 환경을 만들지 못했습니다 (%s)", detail.c_str());
            PostFail(msg);
            Release();
            return S_OK;
        }
        LogLine(L"WebView2 환경 생성 완료 · 폴더: %s", g_lastEnvFolder.c_str());
        g_app.webviewEnv = env;
        env->AddRef();
        env->CreateCoreWebView2Controller(g_app.hwnd, new ControllerHandler(m_generation));
        Release();
        return S_OK;
    }

   private:
    int m_generation = 0;
};

}  // namespace

// ── 공개 API ───────────────────────────────────────

void WebPrepareAssets() { PrepareWebAssets(); }

bool WebViewAvailableOnSystem(std::wstring* version) {
    static const wchar_t* kClientsKey =
        L"Microsoft\\EdgeUpdate\\Clients\\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}";
    struct Root {
        HKEY root;
        const wchar_t* prefix;
    };
    const Root roots[] = {
        {HKEY_LOCAL_MACHINE, L"SOFTWARE\\WOW6432Node\\"},
        {HKEY_LOCAL_MACHINE, L"SOFTWARE\\"},
        {HKEY_CURRENT_USER, L"SOFTWARE\\"},
    };
    for (const auto& r : roots) {
        std::wstring path = std::wstring(r.prefix) + kClientsKey;
        HKEY key;
        if (RegOpenKeyExW(r.root, path.c_str(), 0, KEY_READ, &key) != ERROR_SUCCESS) continue;
        wchar_t pv[128] = {0};
        DWORD size = sizeof(pv);
        DWORD type = 0;
        bool ok = RegQueryValueExW(key, L"pv", nullptr, &type, reinterpret_cast<LPBYTE>(pv), &size) ==
                  ERROR_SUCCESS;
        RegCloseKey(key);
        if (ok && pv[0] && wcscmp(pv, L"0.0.0.0") != 0) {
            if (version) *version = pv;
            return true;
        }
    }

    // 레지스트리에 없어도 실제 폴더가 있으면 시도해 본다.
    const wchar_t* dirs[] = {
        L"C:\\Program Files (x86)\\Microsoft\\EdgeWebView\\Application",
        L"C:\\Program Files\\Microsoft\\EdgeWebView\\Application",
    };
    for (const wchar_t* dir : dirs) {
        WIN32_FIND_DATAW fd;
        std::wstring pattern = std::wstring(dir) + L"\\*";
        HANDLE h = FindFirstFileW(pattern.c_str(), &fd);
        if (h == INVALID_HANDLE_VALUE) continue;
        bool found = false;
        do {
            if (!(fd.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY)) continue;
            if (wcscmp(fd.cFileName, L".") == 0 || wcscmp(fd.cFileName, L"..") == 0) continue;
            found = true;
            break;
        } while (FindNextFileW(h, &fd));
        FindClose(h);
        if (found) {
            if (version) *version = L"폴더에서 확인";
            return true;
        }
    }
    return false;
}

std::wstring WebViewAttemptArgs(int attempt) { return AttemptArgsOf(attempt); }

// ══════════════════════════════════════════════════════════════════
// v1.0.10 — ICoreWebView2EnvironmentOptions 정식 구현
//
//   WebView2.h 의 vtable 그대로(추가 메서드 없음 · 순서 그대로) 구현한다.
//     QueryInterface  → IUnknown · IID_ICoreWebView2EnvironmentOptions (이게 v1.0.6 의 실패 원인)
//     get_AdditionalBrowserArguments → CoTaskMemAlloc 로 넘겨준다(호출자가 CoTaskMemFree)
//     get_TargetCompatibleBrowserVersion → **빈 문자열이 아니라 실제 버전 문자열**
//     get_Language → nullptr (기본값)
//   런타임이 이 버전보다 오래되면 환경 생성이 실패하므로, 지금 설치된 런타임 버전을 쓴다.
typedef HRESULT(STDAPICALLTYPE* PFN_GetAvailableCoreWebView2BrowserVersionString)(PCWSTR browserExecutableFolder,
                                                                                LPWSTR* versionInfo);

std::wstring TargetBrowserVersion(HMODULE loader) {
    if (loader) {
        auto fn = reinterpret_cast<PFN_GetAvailableCoreWebView2BrowserVersionString>(
            GetProcAddress(loader, "GetAvailableCoreWebView2BrowserVersionString"));
        if (fn) {
            LPWSTR v = nullptr;
            if (SUCCEEDED(fn(nullptr, &v)) && v) {
                std::wstring out(v);
                CoTaskMemFree(v);
                if (!out.empty()) return out;
            }
        }
    }
    // SDK 헤더가 알려 주는 값(WebView2EnvironmentOptions.h 의 CORE_WEBVIEW_TARGET_PRODUCT_VERSION)
    return L"131.0.2903.40";
}

class EnvOptions : public ICoreWebView2EnvironmentOptions {
   public:
    EnvOptions(const std::wstring& args, const std::wstring& version)
        : m_args(args), m_version(version), m_lang() {}
    virtual ~EnvOptions() {}

    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID riid, void** ppv) override {
        if (!ppv) return E_POINTER;
        *ppv = nullptr;
        if (riid == IID_IUnknown || riid == IID_ICoreWebView2EnvironmentOptions) {
            *ppv = static_cast<ICoreWebView2EnvironmentOptions*>(this);
            AddRef();
            return S_OK;
        }
        return E_NOINTERFACE;
    }
    ULONG STDMETHODCALLTYPE AddRef() override {
        return static_cast<ULONG>(InterlockedIncrement(&m_ref));
    }
    ULONG STDMETHODCALLTYPE Release() override {
        LONG n = InterlockedDecrement(&m_ref);
        if (n == 0) delete this;
        return static_cast<ULONG>(n);
    }

    HRESULT STDMETHODCALLTYPE get_AdditionalBrowserArguments(LPWSTR* value) override {
        return CopyOut(m_args, value);
    }
    HRESULT STDMETHODCALLTYPE put_AdditionalBrowserArguments(LPCWSTR value) override {
        m_args = value ? value : L"";
        return S_OK;
    }
    HRESULT STDMETHODCALLTYPE get_Language(LPWSTR* value) override {
        if (m_lang.empty()) {
            if (!value) return E_POINTER;
            *value = nullptr;
            return S_OK;
        }
        return CopyOut(m_lang, value);
    }
    HRESULT STDMETHODCALLTYPE put_Language(LPCWSTR value) override {
        m_lang = value ? value : L"";
        return S_OK;
    }
    HRESULT STDMETHODCALLTYPE get_TargetCompatibleBrowserVersion(LPWSTR* value) override {
        if (!value) return E_POINTER;
        *value = nullptr;
        std::wstring v = m_version.empty() ? std::wstring(L"131.0.2903.40") : m_version;
        return CopyOut(v, value);
    }
    HRESULT STDMETHODCALLTYPE put_TargetCompatibleBrowserVersion(LPCWSTR value) override {
        m_version = value ? value : L"";
        return S_OK;
    }
    HRESULT STDMETHODCALLTYPE get_AllowSingleSignOnUsingOSPrimaryAccount(BOOL* allow) override {
        if (!allow) return E_POINTER;
        *allow = m_sso;
        return S_OK;
    }
    HRESULT STDMETHODCALLTYPE put_AllowSingleSignOnUsingOSPrimaryAccount(BOOL allow) override {
        m_sso = allow;
        return S_OK;
    }

   private:
    static HRESULT CopyOut(const std::wstring& s, LPWSTR* out) {
        if (!out) return E_POINTER;
        *out = nullptr;
        if (s.empty()) return S_OK;
        size_t bytes = (s.size() + 1) * sizeof(wchar_t);
        wchar_t* p = static_cast<wchar_t*>(CoTaskMemAlloc(bytes));
        if (!p) return E_OUTOFMEMORY;
        memcpy(p, s.c_str(), bytes);
        *out = p;
        return S_OK;
    }

    LONG m_ref = 1;
    std::wstring m_args;
    std::wstring m_version;
    std::wstring m_lang;
    BOOL m_sso = FALSE;
};

// v1.0.7: 시도마다 (1) 사용자 데이터 폴더를 나누고 (2) 브라우저 인자는 환경 변수로 넘기고
//         (3) 환경 옵션 객체는 쓰지 않는다(nullptr — v1.0.5 와 같은 방식).
//   · 같은 폴더에 다른 인자로 환경을 만들면 WebView2 가 ERROR_INVALID_STATE(0x8007139F)로 거절한다.
//   · 시도 1 은 지금까지 쓰던 폴더(로그인·저장 문서 그대로), 시도 2·3 은 별도 폴더를 쓰고
//     처음 쓸 때 원래 폴더의 로그인·저장 문서를 이어받는다.
bool WebViewStartAttempt(HWND host, int attempt) {
    (void)host;
    g_lastEnvError = 0;
    g_lastEnvFolder.clear();
    WebViewCaptureCancel();   // v1.0.8: 새 시도 — 이전 시도의 화면 사진 결과는 쓰지 않는다
    if (!PrepareWebAssets()) return false;

    std::wstring loaderPath = JoinPath(g_app.dataDir, L"WebView2Loader.dll");
    HMODULE mod = LoadLibraryW(loaderPath.c_str());
    if (!mod) {
        // 실행 파일 옆에 있으면 그것을 쓴다
        std::wstring beside = JoinPath(g_app.exeDir, L"WebView2Loader.dll");
        mod = LoadLibraryW(beside.c_str());
    }
    if (!mod) {
        LogLine(L"WebView2Loader.dll 을 불러오지 못했습니다 (오류 %lu)", GetLastError());
        return false;
    }
    g_app.loaderModule = mod;
    g_createEnv = reinterpret_cast<PFN_CreateCoreWebView2EnvironmentWithOptions>(
        GetProcAddress(mod, "CreateCoreWebView2EnvironmentWithOptions"));
    if (!g_createEnv) {
        LogLine(L"WebView2Loader.dll 에서 함수를 찾지 못했습니다");
        return false;
    }

    // 시도별 사용자 데이터 폴더 (web_screen.h 의 dc::WebStageFolderName)
    std::wstring primary = JoinPath(g_app.dataDir, dc::WebStageFolderName(0));
    std::wstring userData = JoinPath(g_app.dataDir, dc::WebStageFolderName(attempt));
    if (userData != primary) InheritPrimaryProfile(primary, userData);
    EnsureDir(userData);

    std::wstring args = AttemptArgsOf(attempt);
    g_app.webGeneration += 1;
    int generation = g_app.webGeneration;
    g_lastEnvError = 0;
    g_lastEnvFolder = userData;

    // ── v1.0.10: 추가 인자를 **정식 COM 옵션 객체**로 넘긴다 ─────────────
    //   v1.0.7~1.0.9 는 옵션 nullptr + 환경 변수(WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS)로 넘겼다.
    //   환경 변수는 WebView2 가 공식으로 읽지만, 그 인자가 브라우저 프로세스에 도달했는지
    //   확인할 방법이 없었고(v1.0.9 의 SystemInfo.getInfo 는 0x80070057 로 실패),
    //   같은 폴더에 이미 떠 있는 브라우저 프로세스에 붙으면 적용되지 않는다.
    //   → v1.0.10 은 SDK 헤더의 vtable 과 100% 일치하는 옵션 객체를 넘긴다.
    //     (v1.0.6 이 9번 모두 0x80070057 로 거절당한 원인은 QueryInterface 가
    //      IID_ICoreWebView2EnvironmentOptions 에 E_NOINTERFACE 를 돌려주고
    //      TargetCompatibleBrowserVersion 이 nullptr 이었기 때문이다 — 둘 다 고쳤다.)
    //   그래도 거절되면 v1.0.7 방식(옵션 없음 + 환경 변수)으로 **같은 시도에서 한 번 더** 해 본다.
    HRESULT hr = E_FAIL;
    if (args.empty()) {
        LogLine(L"WebView2 환경 생성 — 폴더: %s · 옵션: 없음(nullptr) · 추가 인자: (없음)",
                userData.c_str());
        auto* handler = new EnvironmentHandler(generation);
        hr = g_createEnv(nullptr, userData.c_str(), nullptr, handler);
        if (FAILED(hr)) handler->Release();   // 호출이 거절되면 콜백이 오지 않는다
    } else {
        std::wstring target = TargetBrowserVersion(mod);
        auto* options = new EnvOptions(args, target);
        LogLine(L"WebView2 환경 생성 — 폴더: %s · 옵션: 정식 옵션 객체(대상 버전 %s) · 추가 인자: %s",
                userData.c_str(), target.c_str(), args.c_str());
        auto* handler = new EnvironmentHandler(generation);
        hr = g_createEnv(nullptr, userData.c_str(), options, handler);
        if (FAILED(hr)) handler->Release();
        options->Release();
        if (FAILED(hr)) {
            LogLine(L"정식 옵션 객체가 거절되었습니다 — %s · 환경 변수 방식으로 다시 시도합니다",
                    HrText(hr).c_str());
            g_app.webGeneration += 1;
            generation = g_app.webGeneration;
            ArgsEnvSet(args, generation);
            auto* handler2 = new EnvironmentHandler(generation);
            hr = g_createEnv(nullptr, userData.c_str(), nullptr, handler2);
            if (FAILED(hr)) {
                handler2->Release();
                ArgsEnvRestoreFor(generation);
            }
        } else {
            LogLine(L"옵션 객체로 인자를 넘겼습니다 (ICoreWebView2EnvironmentOptions)");
        }
    }
    if (FAILED(hr)) {
        g_lastEnvError = hr;
        LogLine(L"CreateCoreWebView2EnvironmentWithOptions → %s · msedgewebview2.exe %d개 실행 중",
                HrText(hr).c_str(), CountWebView2Processes());
        return false;
    }
    LogLine(L"CreateCoreWebView2EnvironmentWithOptions → 0x00000000 (환경을 만드는 중…) · msedgewebview2.exe %d개",
            CountWebView2Processes());
    return true;
}

long WebLastEnvironmentError() { return g_lastEnvError; }
std::wstring WebLastEnvironmentFolder() { return g_lastEnvFolder; }
int WebView2ProcessCount() { return CountWebView2Processes(); }

void WebViewResize(int w, int h) {
    if (!g_app.webviewController || w <= 0 || h <= 0) return;
    RECT rc = {0, 0, w, h};
    static_cast<ICoreWebView2Controller*>(g_app.webviewController)->put_Bounds(rc);
}

bool WebViewHasVisibleChild() { return BestVisibleChild(WebChildren()) != nullptr; }

// 자식 창 전부를 기록으로 남긴다(다음 피드백에서 원인을 바로 좁히기 위해).
int WebViewLogChildTree(const wchar_t* when) {
    std::vector<WebKid> kids = WebChildren();
    int visible = 0;
    for (const auto& k : kids) {
        if (k.visible) visible++;
        LogLine(L"웹 자식 창[%s]: %p %s rect=%d,%d %dx%d 보임=%d(자체=%d) ex=0x%08lX 부모=%p(%s)",
                when ? when : L"", k.hwnd, k.cls.c_str(), k.rc.left, k.rc.top, k.rc.right - k.rc.left,
                k.rc.bottom - k.rc.top, k.visible ? 1 : 0, k.ownVisible ? 1 : 0,
                static_cast<unsigned long>(k.exStyle), GetParent(k.hwnd),
                GetParent(k.hwnd) == g_app.hwnd ? L"직계" : L"하위");
    }
    RECT c;
    GetClientRect(g_app.hwnd, &c);
    LogLine(L"웹 자식 창[%s]: 모두 %d개 · 보임 %d개 · 클라이언트 %ldx%ld", when ? when : L"",
            static_cast<int>(kids.size()), visible, c.right, c.bottom);
    return visible;
}

// v1.0.5: 웹 화면이 정말 화면에 자리 잡았는가
bool WebViewChildState(HWND* child, RECT* rc, bool* visible) {
    if (child) *child = nullptr;
    if (visible) *visible = false;
    if (!g_app.hwnd) return false;
    std::vector<WebKid> kids = WebChildren();
    const WebKid* best = BestVisibleChild(kids);
    if (!best && !kids.empty()) best = &kids.front();
    if (!best) return false;
    if (child) *child = best->hwnd;
    if (rc) *rc = best->rc;
    if (visible) *visible = best->visible;
    if (!best->visible) return false;
    RECT client;
    GetClientRect(g_app.hwnd, &client);
    int cw = client.right, ch = client.bottom;
    if (cw <= 4 || ch <= 4) return false;
    int w = best->rc.right - best->rc.left, h = best->rc.bottom - best->rc.top;
    return w >= cw * 9 / 10 && h >= ch * 9 / 10;
}

// v1.0.6: 크기·보임을 다시 맞춘다.
//
// v1.0.9 — **자식 창을 직접 건드리지 않는다.**
//   v1.0.6~1.0.8 은 EnumChildWindows 로 WebView2 의 자식(Chrome_WidgetWin_0)과 **손자**
//   (Chrome_WidgetWin_1 · Chrome_RenderWidgetHostHWND)까지 ShowWindow(SW_SHOWNA) +
//   SetWindowPos(HWND_TOP, SWP_SHOWWINDOW) 로 강제로 보이고 맨 위로 올렸다.
//   WebView2 는 이 창 계층(DirectComposition 창 · 입력용 RenderWidgetHostHWND)을 스스로
//   관리하며, 바깥에서 순서를 바꾸면 DComp 표면이 안 보이거나 깨질 수 있다(Microsoft 안내).
//   실기기 증상도 같다 — 자식·손자는 보임=1 · 620x820 으로 완벽했는데 화면에는 스플래시만 남았다.
//   → v1.0.9 는 WebView2 공식 API 인 put_Bounds · put_IsVisible 만 쓰고,
//     자식 창은 **읽어서 로그로만 남긴다.**
bool WebViewEnsureVisible() {
    if (!g_app.hwnd) return false;
    auto* ctl = static_cast<ICoreWebView2Controller*>(g_app.webviewController);
    HRESULT hrBounds = E_NOINTERFACE;
    HRESULT hrVisible = E_NOINTERFACE;
    RECT client;
    GetClientRect(g_app.hwnd, &client);
    if (ctl) {
        if (client.right > 0 && client.bottom > 0) {
            hrBounds = ctl->put_Bounds(client);
            hrVisible = ctl->put_IsVisible(TRUE);
        }
    }
    if (client.right <= 0 || client.bottom <= 0) return false;

    // v1.0.9: 자식 창은 **직계(Chrome_WidgetWin_0)만** 본다.
    //   손자(Chrome_WidgetWin_1 = DirectComposition 창 · Chrome_RenderWidgetHostHWND = 입력용)는
    //   WebView2 가 스스로 관리하므로 건드리지 않는다 — 순서를 바꾸면 DComp 표면이 안 보일 수 있다.
    //   직계 자식이 숨겨져 있을 때만(WebView2 가 보임을 켜지 못한 경우) 보이게 한다.
    int visibleNow = 0;
    bool covering = false;
    std::vector<WebKid> after = WebChildren();
    for (const auto& k : after) {
        if (GetParent(k.hwnd) == g_app.hwnd && !k.ownVisible) {
            // v1.0.10: 컨트롤러를 만든 직후에는 WebView2 가 아직 이 창을 숨긴 채로 둔다
            //   (페이지 로드가 끝나면 스스로 보인다 — v1.0.9 로그의 '컨트롤러 생성 직후 … 보임=0(자체=0)'
            //    → '로드 완료 … 보임=1(자체=1)' 이 그 흐름이다). 그때 우리가 먼저 건드리면
            //    WebView2 의 표시 순서를 흔들 수 있으므로, **페이지가 준비된 뒤에도 숨겨져 있을 때만** 보이게 한다.
            if (!g_app.webReady && !g_app.webPainted) {
                LogLine(L"웹 화면 직계 자식이 아직 숨김(로드 전) — WebView2 에 맡깁니다: %p %s", k.hwnd,
                        k.cls.c_str());
                continue;
            }
            ShowWindow(k.hwnd, SW_SHOWNA);
            LogLine(L"웹 화면 직계 자식이 숨겨져 있어 보이게 했습니다: %p %s", k.hwnd, k.cls.c_str());
        }
    }
    after = WebChildren();
    for (const auto& k : after) {
        if (!k.visible) continue;
        visibleNow++;
        if ((k.rc.right - k.rc.left) >= client.right * 9 / 10 &&
            (k.rc.bottom - k.rc.top) >= client.bottom * 9 / 10) {
            covering = true;
        }
    }
    if (!covering || visibleNow == 0) {
        LogLine(L"웹 화면 자리 상태: bounds=0x%08lX visible=0x%08lX 자식 %d개(보임 %d개) → %s",
                static_cast<unsigned long>(hrBounds), static_cast<unsigned long>(hrVisible),
                static_cast<int>(after.size()), visibleNow,
                covering ? L"정상" : L"아직 안 덮음(WebView2 에 맡깁니다)");
    }
    return covering;
}

// v1.0.6: 화면을 실제로 떠 본다.
//   PrintWindow(PW_RENDERFULLCONTENT) 는 DirectComposition 으로 그린 내용까지 담아 준다.
//   두 가지를 본다.
//     ① 자식(웹 화면) 사진의 색 가짓수 — 한두 색뿐이면 아무것도 안 그려졌다.
//     ② 창 전체 사진이 '여는 중' 화면에서 **실제로 바뀌었는가** — 화면에 보이는 것이
//        그대로인지 아닌지를 직접 비교한다(자식 사진을 못 뜨는 PC 도 여기서 걸러진다).
namespace {
const int kSigCols = dc::kLumaCols;
const int kSigRows = dc::kLumaRows;

struct Shot {
    bool ok = false;
    int distinct = 0;
    std::vector<unsigned char> cells;   // kSigCols x kSigRows 휘도(0~255)
};

// 창의 클라이언트를 떠서 색 가짓수와 칸별 밝기를 낸다.
bool TakeShot(HWND wnd, Shot* out) {
    if (!wnd || !IsWindow(wnd) || !out) return false;
    RECT rc;
    GetClientRect(wnd, &rc);
    int w = rc.right;
    int h = rc.bottom;
    if (w <= 8 || h <= 8) return false;
    if (w > 900) w = 900;
    if (h > 900) h = 900;

    HDC screen = GetDC(nullptr);
    if (!screen) return false;
    HDC mem = CreateCompatibleDC(screen);
    HBITMAP bmp = CreateCompatibleBitmap(screen, w, h);
    HGDIOBJ old = nullptr;
    if (mem && bmp) old = SelectObject(mem, bmp);
    bool printed = false;
    if (mem && bmp) {
        printed = PrintWindow(wnd, mem, PW_CLIENTONLY | PW_RENDERFULLCONTENT) != 0;
    }
    if (printed) {
        BITMAPINFO bi = {};
        bi.bmiHeader.biSize = sizeof(BITMAPINFOHEADER);
        bi.bmiHeader.biWidth = w;
        bi.bmiHeader.biHeight = -h;   // 위→아래
        bi.bmiHeader.biPlanes = 1;
        bi.bmiHeader.biBitCount = 32;
        bi.bmiHeader.biCompression = BI_RGB;
        std::vector<unsigned char> pixels(static_cast<size_t>(w) * h * 4, 0);
        if (GetDIBits(mem, bmp, 0, static_cast<UINT>(h), pixels.data(), &bi, DIB_RGB_COLORS) != 0) {
            std::vector<unsigned char> seen(32768, 0);   // 5비트×3 = 32768 칸
            int distinct = 0;
            for (int y = 0; y < h; y += 4) {
                for (int x = 0; x < w; x += 4) {
                    size_t i = (static_cast<size_t>(y) * w + x) * 4;
                    unsigned key = ((pixels[i + 2] >> 3) << 10) | ((pixels[i + 1] >> 3) << 5) |
                                   (pixels[i] >> 3);
                    if (!seen[key]) {
                        seen[key] = 1;
                        distinct++;
                    }
                }
            }
            // 칸별 밝기는 web_screen.h 의 순수 함수가 만든다(화면 사진·위젯 사진과 같은 잣대).
            dc::LumaSignature(pixels.data(), w, h, w * 4, &out->cells);
            out->distinct = distinct;
            out->ok = true;
        }
    }
    if (old) SelectObject(mem, old);
    if (bmp) DeleteObject(bmp);
    if (mem) DeleteDC(mem);
    ReleaseDC(nullptr, screen);
    return out->ok;
}

// 두 사진의 칸별 밝기 차이(0~255 평균)
double ShotDiff(const std::vector<unsigned char>& a, const std::vector<unsigned char>& b) {
    if (a.empty() || a.size() != b.size()) return 999.0;
    long long sum = 0;
    for (size_t i = 0; i < a.size(); i++) {
        int d = static_cast<int>(a[i]) - static_cast<int>(b[i]);
        sum += d < 0 ? -d : d;
    }
    return static_cast<double>(sum) / static_cast<double>(a.size());
}
}  // namespace

bool WebViewCaptureSplash() {
    g_app.splashSig.clear();
    if (!g_app.hwnd) return false;
    Shot shot;
    if (!TakeShot(g_app.hwnd, &shot)) return false;
    g_app.splashSig = shot.cells;
    LogLine(L"'여는 중' 화면 사진 저장(%d색)", shot.distinct);
    return true;
}

// ══════════════════════════════════════════════════════════════════
// v1.0.9: "지금 모니터에 무엇이 보이는가" — 화면 DC 에서 직접 뜨는 화면 사진
//
//   v1.0.8 은 CapturePreview(렌더러 그림)로 판정했고, 그 그림이 정상이면 '확인'으로
//   확정했다. 그러나 사용자 화면에는 '여는 중' 화면이 그대로 남아 있었다.
//   PrintWindow 는 DirectComposition(WS_EX_NOREDIRECTIONBITMAP) 창의 내용을 담지 못하지만,
//   **화면 DC(GetDC(NULL))는 DWM 이 합성한 결과**이므로 DComp 로 그린 웹 화면도 그대로 담긴다.
//   즉 이 사진이 곧 사용자가 보는 화면이다.
bool WebViewScreenSignature(std::vector<unsigned char>* out) {
    if (!out) return false;
    out->clear();
    if (!g_app.hwnd || !IsWindow(g_app.hwnd)) return false;
    if (IsIconic(g_app.hwnd) || !IsWindowVisible(g_app.hwnd)) return false;

    RECT client;
    GetClientRect(g_app.hwnd, &client);
    int w = client.right - client.left;
    int h = client.bottom - client.top;
    if (w <= 8 || h <= 8) return false;

    POINT tl = {client.left, client.top};
    if (!ClientToScreen(g_app.hwnd, &tl)) return false;

    // 화면(모니터) 밖으로 나간 부분이 있으면 그 사진은 클라이언트 전체가 아니다 — 판단하지 않는다.
    MONITORINFO mi = {};
    mi.cbSize = sizeof(mi);
    HMONITOR mon = MonitorFromWindow(g_app.hwnd, MONITOR_DEFAULTTONEAREST);
    if (mon && GetMonitorInfoW(mon, &mi)) {
        if (tl.x < mi.rcMonitor.left || tl.y < mi.rcMonitor.top ||
            tl.x + w > mi.rcMonitor.right || tl.y + h > mi.rcMonitor.bottom) {
            return false;
        }
    }

    HDC screen = GetDC(nullptr);
    if (!screen) return false;
    HDC mem = CreateCompatibleDC(screen);
    HBITMAP bmp = mem ? CreateCompatibleBitmap(screen, w, h) : nullptr;
    HGDIOBJ old = (mem && bmp) ? SelectObject(mem, bmp) : nullptr;
    bool copied = false;
    if (mem && bmp) copied = BitBlt(mem, 0, 0, w, h, screen, tl.x, tl.y, SRCCOPY | CAPTUREBLT) != 0;

    bool ok = false;
    if (copied) {
        BITMAPINFO bi = {};
        bi.bmiHeader.biSize = sizeof(BITMAPINFOHEADER);
        bi.bmiHeader.biWidth = w;
        bi.bmiHeader.biHeight = -h;   // 위→아래
        bi.bmiHeader.biPlanes = 1;
        bi.bmiHeader.biBitCount = 32;
        bi.bmiHeader.biCompression = BI_RGB;
        std::vector<unsigned char> pixels(static_cast<size_t>(w) * h * 4, 0);
        if (GetDIBits(mem, bmp, 0, static_cast<UINT>(h), pixels.data(), &bi, DIB_RGB_COLORS) != 0) {
            dc::LumaSignature(pixels.data(), w, h, w * 4, out);
            ok = !out->empty();
        }
    }
    if (old) SelectObject(mem, old);
    if (bmp) DeleteObject(bmp);
    if (mem) DeleteDC(mem);
    ReleaseDC(nullptr, screen);
    return ok;
}

// v1.0.9: 표시 문제를 다음 피드백에서 바로 좁힐 수 있게 창 상태를 남긴다(읽기만).
void WebViewLogStyleDump(const wchar_t* when) {
    if (!g_app.hwnd) return;
    HWND host = g_app.hwnd;
    LONG_PTR style = GetWindowLongPtrW(host, GWL_STYLE);
    LONG_PTR ex = GetWindowLongPtrW(host, GWL_EXSTYLE);
    BOOL comp = FALSE;
    DwmIsCompositionEnabled(&comp);
    DWORD cloak = 0;
    DwmGetWindowAttribute(host, DWMWA_CLOAKED, &cloak, sizeof(cloak));
    RECT wr = {0, 0, 0, 0};
    GetWindowRect(host, &wr);

    LogLine(L"창 상태[%s]: style=0x%08lX ex=0x%08lX (%s%s%s%s · 부모=%p) 보임=%d 최소화=%d · 위치 %ld,%ld %ldx%ld",
            when ? when : L"", static_cast<unsigned long>(style), static_cast<unsigned long>(ex),
            (style & WS_CLIPCHILDREN) ? L"CLIPCHILDREN " : L"CLIPCHILDREN없음 ",
            (style & WS_VISIBLE) ? L"VISIBLE " : L"HIDDEN ",
            (ex & WS_EX_TOOLWINDOW) ? L"TOOLWINDOW " : L"",
            (ex & WS_EX_NOREDIRECTIONBITMAP) ? L"NOREDIRECTIONBITMAP" : L"표면있음",
            GetParent(host), IsWindowVisible(host) ? 1 : 0, IsIconic(host) ? 1 : 0,
            wr.left, wr.top, wr.right - wr.left, wr.bottom - wr.top);
    LogLine(L"DWM[%s]: 합성=%d · cloaked=%lu · 자식 창 계층:", when ? when : L"", comp ? 1 : 0,
            static_cast<unsigned long>(cloak));
    for (const auto& k : WebChildren()) {
        LogLine(L"  %p %s 부모=%p 직계=%s rect=%d,%d %dx%d 보임=%d(자체=%d) ex=0x%08lX", k.hwnd,
                k.cls.c_str(), GetParent(k.hwnd), GetParent(k.hwnd) == host ? L"예" : L"아니요",
                k.rc.left, k.rc.top, k.rc.right - k.rc.left, k.rc.bottom - k.rc.top,
                k.visible ? 1 : 0, k.ownVisible ? 1 : 0, static_cast<unsigned long>(k.exStyle));
    }
}

// ══════════════════════════════════════════════════════════════════
// v1.0.10: 브라우저 렌더러를 페이지에 직접 물어본다 — 인자가 브라우저까지 도달했는지 보는 근거
//
//   v1.0.9 는 CDP `SystemInfo.getInfo` 로 브라우저 명령줄을 읽으려 했지만 0x80070057
//   (E_INVALIDARG) 로 실패했다. SystemInfo 는 **브라우저 대상**에만 있는 도메인이고,
//   ICoreWebView2::CallDevToolsProtocolMethod 는 **페이지 대상**으로 보내기 때문이다.
//   → v1.0.10 은 페이지에 직접 묻는다(주입 스크립트의 {t:'gpu'}):
//       WebGL 의 UNMASKED_RENDERER_WEBGL — --disable-gpu 가 닿았다면 SwiftShader 로 바뀐다.
void WebViewRequestGpuInfo() {
    if (!g_app.webview) return;
    if (g_app.webGpuProbe == 2) return;      // 이미 받았다
    g_app.webGpuProbe = 1;
    WebViewPostJson(L"{\"t\":\"gpu-probe\"}");
    LogLine(L"브라우저 렌더러를 페이지에 물어봅니다 (WebGL UNMASKED_RENDERER_WEBGL)");
}

int WebViewSurfaceProbe(int* childColors, int* hostColors, double* screenChanged, bool* printBlind,
                        bool* childSameAsHost) {
    if (childColors) *childColors = -1;
    if (hostColors) *hostColors = -1;
    if (screenChanged) *screenChanged = -1;
    if (printBlind) *printBlind = false;
    if (childSameAsHost) *childSameAsHost = false;
    if (!g_app.hwnd) return -1;

    std::vector<WebKid> kids = WebChildren();
    const WebKid* best = BestVisibleChild(kids);
    if (!best && !kids.empty()) best = &kids.front();

    Shot childShot;
    if (best) TakeShot(best->hwnd, &childShot);
    Shot hostShot;
    TakeShot(g_app.hwnd, &hostShot);

    if (childColors) *childColors = childShot.ok ? childShot.distinct : -1;
    if (hostColors) *hostColors = hostShot.ok ? (hostShot.distinct) : -1;
    double diffToSplash = -1.0;
    if (hostShot.ok && !g_app.splashSig.empty()) {
        diffToSplash = ShotDiff(hostShot.cells, g_app.splashSig);
        if (screenChanged) *screenChanged = diffToSplash;
    }
    // v1.0.8: 이 PC 의 PrintWindow 를 믿을 수 있는지 — 자식 창과 부모 창 사진이 사실상 같으면
    //   자식 사진은 웹 화면이 아니라 부모가 그려 둔 '여는 중' 화면이다.
    bool same = false;
    if (childShot.ok && hostShot.ok) same = ShotDiff(childShot.cells, hostShot.cells) < 5.0;
    // v1.0.8: WebView2 는 합성용·내용용 창을 함께 만든다. 그중 하나라도
    //   WS_EX_NOREDIRECTIONBITMAP(DirectComposition) 이면 PrintWindow 로 웹 화면을 볼 수 없다.
    bool anyNoRedir = false;
    for (const auto& k : kids) {
        if ((static_cast<unsigned long>(k.exStyle) & dc::kWebExNoRedirectionBitmap) != 0) anyNoRedir = true;
    }
    unsigned long exStyle = best ? static_cast<unsigned long>(best->exStyle) : 0ul;
    bool blind = dc::WebPrintWindowIsBlind(
        anyNoRedir ? dc::kWebExNoRedirectionBitmap : 0ul, childShot.ok ? childShot.distinct : -1,
        diffToSplash < 0 ? -1 : static_cast<int>(diffToSplash * 10.0 + 0.5), same);
    if (printBlind) *printBlind = blind;
    if (childSameAsHost) *childSameAsHost = same;
    LogLine(L"화면 사진 검사: 자식=%s %d색 · 창=%s %d색 · '여는 중' 대비 차이 %.1f (자식 %p 보임 %s · ex=0x%08lX · 표면없는창=%d · GDI 사진 %s)",
            childShot.ok ? L"됨" : L"안됨", childShot.distinct, hostShot.ok ? L"됨" : L"안됨",
            hostShot.distinct, diffToSplash, best ? best->hwnd : nullptr,
            best && best->visible ? L"예" : L"아니요", exStyle, anyNoRedir ? 1 : 0,
            blind ? L"신뢰 안 함(DirectComposition — 웹 화면이 담기지 않음)" : L"사용 가능");
    if (!childShot.ok) return -1;
    if (childShot.distinct <= 2) return 0;   // 한두 색 = 아무것도 안 그려짐
    return 1;
}

// ══════════════════════════════════════════════════════════════════
// v1.0.8: WebView2 가 실제로 그린 그림을 받아 본다 — ICoreWebView2::CapturePreview
//
//   v1.0.7 실기기 로그의 웹 화면 자식 창은 ex=0x00200000 (WS_EX_NOREDIRECTIONBITMAP) 이었다.
//   DirectComposition 으로 합성해 그리는 창에는 GDI 리다이렉션 표면이 없어서 PrintWindow 가
//   웹 화면을 담지 못한다(부모의 '여는 중' 화면이 잡혀 '차이 0.0' 이 나온다).
//   CapturePreview 는 합성 방식과 무관하게 렌더러 출력을 PNG 로 준다 — 이것이 '그려졌다'의 근거다.
//
//   주의: CapturePreview 의 완료 콜백은 UI 스레드(우리 메시지 루프)에서 불린다.
//         요청한 자리에서 기다리면 콜백이 영영 오지 않으므로(교착), 결과는 메시지로 받는다.
namespace {

// MinGW 헤더는 DEFINE_GUID 를 선언만 하므로(GCC 5+ selectany 미지원) 값을 직접 둔다.
const IID kIID_IWICImagingFactory = {0xec5ec8a9, 0xc395, 0x4314,
                                     {0x9c, 0x77, 0x54, 0xd7, 0xa9, 0x35, 0xff, 0x70}};
const CLSID kCLSID_WICImagingFactory = {0xcacaf262, 0x9370, 0x4615,
                                        {0xa1, 0x3b, 0x9f, 0x55, 0x39, 0xda, 0x4c, 0x0a}};
const GUID kGUID_WICPixelFormat32bppBGRA = {0x6fddc324, 0x4e03, 0x4bfe,
                                            {0xb1, 0x85, 0x3d, 0x77, 0x76, 0x8d, 0xc9, 0x0f}};

WebCaptureInfo g_capture;
int g_capturePending = -1;   // 진행 중인 캡처의 시도 세대 (-1 = 없음)
bool g_framePending = false; // v1.0.10: '그림으로 표시' 모드에서 그림을 받는 중
int g_framePendingTicks = 0; // 그 요청이 몇 번의 주기를 넘겼는가(응답이 없으면 다시 요청)

bool StreamBytes(IStream* stream, std::vector<unsigned char>* out) {
    if (!stream || !out) return false;
    STATSTG st = {};
    if (FAILED(stream->Stat(&st, STATFLAG_NONAME))) return false;
    unsigned long long size = st.cbSize.QuadPart;
    if (size == 0 || size > 32ull * 1024ull * 1024ull) return false;
    LARGE_INTEGER zero = {};
    stream->Seek(zero, STREAM_SEEK_SET, nullptr);
    out->assign(static_cast<size_t>(size), 0);
    ULONG read = 0;
    if (FAILED(stream->Read(out->data(), static_cast<ULONG>(out->size()), &read))) {
        out->clear();
        return false;
    }
    out->resize(read);
    return !out->empty();
}

// PNG 사진을 WIC 로 풀어 위→아래 32bpp BGRA 픽셀로 만든다.
//   v1.0.10: 판정(AnalyzePreviewPng)과 '그림으로 표시'(DecodePreviewToFrame)가 같은 풀기를 쓴다.
bool DecodePngBgra(const std::vector<unsigned char>& png, int* outW, int* outH, int* outStride,
                   std::vector<unsigned char>* outPixels) {
    if (png.empty() || !outPixels) return false;
    IWICImagingFactory* factory = nullptr;
    HRESULT hr = CoCreateInstance(kCLSID_WICImagingFactory, nullptr, CLSCTX_INPROC_SERVER,
                                  kIID_IWICImagingFactory, reinterpret_cast<void**>(&factory));
    if (FAILED(hr) || !factory) {
        LogLine(L"화면 사진을 풀 WIC 를 열지 못했습니다 (0x%08lX)", static_cast<unsigned long>(hr));
        return false;
    }
    bool ok = false;
    IWICStream* wstream = nullptr;
    IWICBitmapDecoder* decoder = nullptr;
    IWICBitmapFrameDecode* frame = nullptr;
    IWICFormatConverter* conv = nullptr;
    do {
        if (FAILED(factory->CreateStream(&wstream)) || !wstream) break;
        if (FAILED(wstream->InitializeFromMemory(const_cast<BYTE*>(png.data()),
                                                 static_cast<DWORD>(png.size())))) break;
        if (FAILED(factory->CreateDecoderFromStream(wstream, nullptr, WICDecodeMetadataCacheOnDemand,
                                                    &decoder)) || !decoder) break;
        if (FAILED(decoder->GetFrame(0, &frame)) || !frame) break;
        if (FAILED(factory->CreateFormatConverter(&conv)) || !conv) break;
        if (FAILED(conv->Initialize(frame, kGUID_WICPixelFormat32bppBGRA, WICBitmapDitherTypeNone,
                                    nullptr, 0.0, WICBitmapPaletteTypeCustom))) break;
        UINT w = 0, h = 0;
        if (FAILED(conv->GetSize(&w, &h)) || w < 8 || h < 8) break;
        const UINT stride = w * 4;
        std::vector<BYTE> px(static_cast<size_t>(stride) * h, 0);
        if (FAILED(conv->CopyPixels(nullptr, stride, static_cast<UINT>(px.size()), px.data()))) break;
        *outPixels = std::move(px);
        if (outW) *outW = static_cast<int>(w);
        if (outH) *outH = static_cast<int>(h);
        if (outStride) *outStride = static_cast<int>(stride);
        ok = true;
    } while (false);
    if (conv) conv->Release();
    if (frame) frame->Release();
    if (decoder) decoder->Release();
    if (wstream) wstream->Release();
    factory->Release();
    return ok;
}

// PNG 사진을 풀어 '색 가짓수'와 '배경과 다른 픽셀 비율'을 낸다.
bool AnalyzePreviewPng(const std::vector<unsigned char>& png, WebCaptureInfo* info) {
    if (png.empty() || !info) return false;
    int w = 0, h = 0, stride = 0;
    std::vector<unsigned char> px;
    if (!DecodePngBgra(png, &w, &h, &stride, &px)) return false;

    // 색 가짓수·배경 대부 픽셀 비율 — 계산은 web_screen.h 의 순수 함수가 맡는다(Linux 테스트 대상).
    dc::WebPreviewStats stats = dc::AnalyzePreviewPixels(px.data(), w, h, stride);
    info->width = w;
    info->height = h;
    info->colors = stats.colors;
    info->inkPermille = stats.inkPermille;
    // v1.0.9: 실제 화면 사진과 비교할 칸별 밝기
    dc::LumaSignature(px.data(), w, h, stride, &info->sig);
    return true;
}

// v1.0.10: '그림으로 표시' 모드 — 받은 PNG 를 화면에 그릴 수 있는 픽셀로 바꾼다.
bool DecodePreviewToFrame(const std::vector<unsigned char>& png) {
    int w = 0, h = 0, stride = 0;
    std::vector<unsigned char> px;
    if (!DecodePngBgra(png, &w, &h, &stride, &px)) return false;
    if (stride != w * 4) {
        // 행 사이 여백을 없앤다(늘 그렇지는 않지만 안전하게).
        std::vector<unsigned char> tight(static_cast<size_t>(w) * h * 4);
        for (int y = 0; y < h; y++) {
            memcpy(tight.data() + static_cast<size_t>(y) * w * 4,
                   px.data() + static_cast<size_t>(y) * stride, static_cast<size_t>(w) * 4);
        }
        px.swap(tight);
    }
    g_app.frameBgra.swap(px);
    g_app.frameW = w;
    g_app.frameH = h;
    g_app.frameValid = true;
    return true;
}

}  // namespace

// v1.0.10: 이 사진을 무엇에 쓰는가 — 화면 판정(검사) 또는 '그림으로 표시'(그리기)
enum CapturePurpose { CAP_CHECK = 0, CAP_FRAME = 1 };

class CapturePreviewHandler : public ComBase<ICoreWebView2CapturePreviewCompletedHandler> {
   public:
    CapturePreviewHandler(int generation, bool quiet, IStream* stream, CapturePurpose purpose = CAP_CHECK)
        : m_generation(generation), m_quiet(quiet), m_stream(stream), m_purpose(purpose) {
        if (m_stream) m_stream->AddRef();
    }

    virtual ~CapturePreviewHandler() {
        if (m_stream) m_stream->Release();
    }

    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID riid, void** ppv) override {
        if (!ppv) return E_POINTER;
        *ppv = nullptr;
        if (riid == IID_IUnknown || riid == IID_ICoreWebView2CapturePreviewCompletedHandler) {
            *ppv = static_cast<ICoreWebView2CapturePreviewCompletedHandler*>(this);
            AddRef();
            return S_OK;
        }
        return E_NOINTERFACE;
    }

    HRESULT STDMETHODCALLTYPE Invoke(HRESULT errorCode) override {
        if (m_generation == g_app.webGeneration) {
            std::vector<unsigned char> png;
            bool havePng = SUCCEEDED(errorCode) && StreamBytes(m_stream, &png);
            if (m_purpose == CAP_FRAME) {
                // v1.0.10: '그림으로 표시' — 받은 그림을 그대로 보관하고 창에 알린다.
                bool drew = havePng && DecodePreviewToFrame(png);
                g_capturePending = -1;
                g_framePending = false;
                g_framePendingTicks = 0;
                if (!drew) {
                    LogLine(L"그림 표시: 새 그림을 받지 못했습니다 (0x%08lX · PNG %d바이트)",
                            static_cast<unsigned long>(errorCode), static_cast<int>(png.size()));
                }
                if (g_app.hwnd) PostMessageW(g_app.hwnd, WM_DC_WEB_FRAME, drew ? 1 : 0, 0);
            } else {
                WebCaptureInfo info;
                info.generation = m_generation;
                info.quiet = m_quiet;
                info.finished = true;
                info.hr = errorCode;
                if (havePng) {
                    info.pngBytes = static_cast<int>(png.size());
                    if (AnalyzePreviewPng(png, &info)) info.state = 1;
                }
                if (info.state == 0) info.state = 2;   // 시도했지만 쓸 만한 사진이 없다
                g_capture = info;
                g_capturePending = -1;
                if (g_app.hwnd) PostMessageW(g_app.hwnd, WM_DC_WEB_CAPTURE, 0, 0);
            }
        } else {
            LogLine(L"옛 시도(%d)의 화면 사진 결과를 버립니다(지금 시도 %d)", m_generation,
                    g_app.webGeneration);
            // v1.0.10: 세대가 바뀌었으면 그림 표시의 '받는 중' 표시도 풀어 준다(멈추지 않게).
            if (m_purpose == CAP_FRAME) g_framePending = false;
        }
        if (m_stream) {
            m_stream->Release();
            m_stream = nullptr;
        }
        Release();
        return S_OK;
    }

   private:
    int m_generation;
    bool m_quiet;
    IStream* m_stream;
    CapturePurpose m_purpose;
};

bool WebViewCaptureStart(bool quiet) {
    if (!g_app.webview || !g_app.webviewController) return false;
    if (g_capturePending == g_app.webGeneration) return true;   // 이미 받는 중
    IStream* stream = nullptr;
    if (FAILED(CreateStreamOnHGlobal(nullptr, TRUE, &stream)) || !stream) {
        LogLine(L"화면 사진을 담을 스트림을 만들지 못했습니다");
        return false;
    }
    g_capturePending = g_app.webGeneration;
    auto* web = static_cast<ICoreWebView2*>(g_app.webview);
    auto* handler = new CapturePreviewHandler(g_app.webGeneration, quiet, stream);
    HRESULT hr = web->CapturePreview(COREWEBVIEW2_CAPTURE_PREVIEW_IMAGE_FORMAT_PNG, stream, handler);
    stream->Release();   // 핸들러가 AddRef 해서 가지고 있다
    if (FAILED(hr)) {
        g_capturePending = -1;
        handler->Release();   // 호출이 거절되면 콜백이 오지 않는다
        LogLine(L"웹 화면 사진 요청(CapturePreview) → 0x%08lX", static_cast<unsigned long>(hr));
        return false;
    }
    LogLine(L"웹 화면 사진 요청(CapturePreview)%s — WebView2 가 그린 그림을 받아 봅니다",
            quiet ? L"(재확인)" : L"");
    return true;
}

void WebViewCaptureCancel() {
    g_capturePending = -1;
    g_capture = WebCaptureInfo();
}

WebCaptureInfo WebViewCaptureInfo() { return g_capture; }

// ══════════════════════════════════════════════════════════════════
// v1.0.10 — '그림으로 표시' 모드 (마지막 수단)
//
//   이 PC 에서는 WebView2 가 화면을 DirectComposition 으로 그리는데, 그 표면이 창에 제시되지
//   않는다(4가지 렌더러 설정에서 모두 같음 — v1.0.9 실기기 로그). 그래도 **렌더러는 정상으로
//   그린다**(CapturePreview 174색). 그래서 마지막 수단으로 그 그림을 받아 우리 창에 직접 그린다.
//
//   · 입력은 그대로 WebView2 자식 창이 받는다(창은 보이는 채로 두고 부모가 그 위에 그린다 —
//     WS_CLIPCHILDREN 을 꺼야 부모의 그림이 보인다).
//   · 페이지가 바뀌면(누르기·타이핑) 주입 스크립트가 {t:'repaint'} 로 알려 즉시 다시 뜬다.
void WebViewFrameEnter() {
    g_app.frameMode = true;
    g_app.frameValid = false;
    g_app.frameChecks = 0;
    g_app.frameBgra.clear();
    g_app.frameW = g_app.frameH = 0;
    g_framePending = false;
    g_framePendingTicks = 0;
    LogLine(L"그림으로 표시 모드 시작 — WebView2 가 그린 그림을 창에 직접 그립니다");
    WebViewPostJson(L"{\"t\":\"frame-mode\",\"on\":1}");
    // 창은 보이는 채로 두고 크기만 다시 맞춘다(입력은 이 창이 받는다).
    WebViewEnsureVisible();
    WebViewFrameCaptureStart();
}

void WebViewFrameLeave() {
    if (!g_app.frameMode) return;
    g_app.frameMode = false;
    g_app.frameValid = false;
    g_app.frameBgra.clear();
    g_app.frameW = g_app.frameH = 0;
    g_framePending = false;
    WebViewPostJson(L"{\"t\":\"frame-mode\",\"on\":0}");
    LogLine(L"그림으로 표시 모드 끝");
}

bool WebViewFrameCaptureStart() {
    if (!g_app.webview || !g_app.webviewController) return false;
    if (g_framePending) return true;    // 이미 받는 중
    IStream* stream = nullptr;
    if (FAILED(CreateStreamOnHGlobal(nullptr, TRUE, &stream)) || !stream) return false;
    auto* web = static_cast<ICoreWebView2*>(g_app.webview);
    auto* handler = new CapturePreviewHandler(g_app.webGeneration, true, stream, CAP_FRAME);
    HRESULT hr = web->CapturePreview(COREWEBVIEW2_CAPTURE_PREVIEW_IMAGE_FORMAT_PNG, stream, handler);
    stream->Release();
    if (FAILED(hr)) {
        handler->Release();
        LogLine(L"그림 표시: 화면 사진 요청(CapturePreview) → 0x%08lX", static_cast<unsigned long>(hr));
        return false;
    }
    g_framePending = true;
    return true;
}

// v1.0.10: 그림 표시 주기마다 부른다 — 그림이 오지 않으면(렌더러가 멈춘 경우) 다시 요청한다.
void WebViewFrameTick() {
    if (!g_app.frameMode) return;
    if (g_framePending) {
        g_framePendingTicks += 1;
        if (g_framePendingTicks < 3) return;   // 아직 기다린다
        LogLine(L"그림 표시: 그림이 시간 안에 오지 않아 다시 요청합니다");
        g_framePending = false;
        g_framePendingTicks = 0;
    }
    WebViewFrameCaptureStart();
}

bool WebViewHasFrame() { return g_app.frameMode && g_app.frameValid && g_app.frameW > 8 && g_app.frameH > 8; }

bool WebViewFrameSig(std::vector<unsigned char>* out) {
    if (!out) return false;
    out->clear();
    if (!WebViewHasFrame()) return false;
    dc::LumaSignature(g_app.frameBgra.data(), g_app.frameW, g_app.frameH, g_app.frameW * 4, out);
    return !out->empty();
}

bool WebViewFrameDraw(HDC hdc, const RECT& client) {
    if (!hdc || !WebViewHasFrame()) return false;
    int cw = client.right - client.left;
    int ch = client.bottom - client.top;
    if (cw <= 0 || ch <= 0) return false;
    BITMAPINFO bi = {};
    bi.bmiHeader.biSize = sizeof(BITMAPINFOHEADER);
    bi.bmiHeader.biWidth = g_app.frameW;
    bi.bmiHeader.biHeight = -g_app.frameH;   // 위→아래
    bi.bmiHeader.biPlanes = 1;
    bi.bmiHeader.biBitCount = 32;
    bi.bmiHeader.biCompression = BI_RGB;
    SetStretchBltMode(hdc, HALFTONE);
    SetBrushOrgEx(hdc, 0, 0, nullptr);
    int r = StretchDIBits(hdc, client.left, client.top, cw, ch, 0, 0, g_app.frameW, g_app.frameH,
                          g_app.frameBgra.data(), &bi, DIB_RGB_COLORS, SRCCOPY);
    return r != 0 && static_cast<unsigned long>(r) != GDI_ERROR;
}


// v1.0.6: 웹 화면을 확실히 숨긴다 — 내장 달력이 웹 자식 창에 가리지 않도록.
//   v1.0.8: 로그 순서를 고쳤다. 예전에는 put_IsVisible(FALSE) **뒤에** '숨기기 전' 로그를 찍어
//           자식 창이 보임=0 으로 찍혔고, 그것이 '화면이 안 보이는 이유'처럼 오해됐다.
void WebViewHideFully() {
    WebViewLogChildTree(L"숨기기 직전");   // 아직 아무것도 숨기지 않은 상태
    auto* ctl = static_cast<ICoreWebView2Controller*>(g_app.webviewController);
    if (ctl) ctl->put_IsVisible(FALSE);
    // v1.0.9: 우리 창의 직계 자식만 숨긴다. Close() 가 소멸시키지 못한 것만 정리한다.
    for (const auto& k : WebChildren()) {
        if (GetParent(k.hwnd) == g_app.hwnd) ShowWindow(k.hwnd, SW_HIDE);
    }
    WebViewClose();
    for (const auto& k : WebChildren()) {
        if (GetParent(k.hwnd) == g_app.hwnd) ShowWindow(k.hwnd, SW_HIDE);
    }
    LogLine(L"웹 화면 숨김 완료 (남은 자식 창 %d개)", static_cast<int>(WebChildren().size()));
}

// v1.0.5: 창을 다시 만들 때 WebView2 컨트롤러를 새 창으로 옮긴다(다시 만들지 않는다).
bool WebViewReparent(HWND newHost) {
    if (!g_app.webviewController || !newHost) return false;
    auto* ctl = static_cast<ICoreWebView2Controller*>(g_app.webviewController);
    HRESULT hr = ctl->put_ParentWindow(newHost);
    LogLine(L"웹 화면을 새 창으로 옮김(put_ParentWindow) → 0x%08lX", static_cast<unsigned long>(hr));
    if (FAILED(hr)) return false;
    RECT rc;
    GetClientRect(newHost, &rc);
    ctl->put_Bounds(rc);
    ctl->put_IsVisible(TRUE);
    WebViewSetBackground(SystemUsesDarkTheme());
    return WebViewEnsureVisible();
}

void WebViewRequestPaintCheck() { WebViewPostJson(L"{\"t\":\"paint-check\"}"); }

void WebViewSetZoom(double zoom) {
    if (!g_app.webviewController) return;
    if (zoom < 0.5) zoom = 0.5;
    if (zoom > 2.0) zoom = 2.0;
    static_cast<ICoreWebView2Controller*>(g_app.webviewController)->put_ZoomFactor(zoom);
}

void WebViewHide() {
    if (!g_app.webviewController) return;
    static_cast<ICoreWebView2Controller*>(g_app.webviewController)->put_IsVisible(FALSE);
}

void WebViewClose() {
    if (g_app.webviewController) {
        static_cast<ICoreWebView2Controller*>(g_app.webviewController)->Close();
        static_cast<ICoreWebView2Controller*>(g_app.webviewController)->Release();
        g_app.webviewController = nullptr;
    }
    if (g_app.webview) {
        static_cast<ICoreWebView2*>(g_app.webview)->Release();
        g_app.webview = nullptr;
    }
    if (g_app.webviewEnv) {
        static_cast<ICoreWebView2Environment*>(g_app.webviewEnv)->Release();
        g_app.webviewEnv = nullptr;
    }
}

void WebViewReload() {
    if (!g_app.webview) return;
    static_cast<ICoreWebView2*>(g_app.webview)->Reload();
}

void WebViewPostJson(const std::wstring& json) {
    if (!g_app.webview) return;
    static_cast<ICoreWebView2*>(g_app.webview)->PostWebMessageAsJson(json.c_str());
}

void WebPostState() {
    wchar_t buf[320];
    swprintf(buf, 320,
             L"{\"t\":\"state\",\"opacity\":%d,\"zoom\":%d,\"theme\":%d,\"mode\":%d,"
             L"\"transparent\":%d,\"click\":%d,\"frame\":%d}",
             g_app.st.opacity, g_app.st.fontScale, g_app.st.theme, g_app.st.mode,
             g_app.noRedirection ? 1 : 0, g_app.st.clickThrough ? 1 : 0,
             g_app.frameMode ? 1 : 0);
    WebViewPostJson(buf);
}

void WebViewSetBackground(bool dark) {
    if (!g_app.webviewController) return;
    // v1.0.5: 앱 설정의 테마(0 자동 · 1 라이트 · 2 다크)를 먼저 본다.
    if (g_app.st.theme == 1) dark = false;
    else if (g_app.st.theme == 2) dark = true;
    auto* ctl = static_cast<ICoreWebView2Controller*>(g_app.webviewController);
    ICoreWebView2Controller2* c2 = nullptr;
    if (SUCCEEDED(ctl->QueryInterface(IID_ICoreWebView2Controller2, reinterpret_cast<void**>(&c2))) && c2) {
        COREWEBVIEW2_COLOR bg;
        // v1.0.10: '그림으로 표시' 모드에서는 배경을 반드시 불투명으로 둔다.
        //   (알파 0 이면 받은 그림도 투명해 우리 창에 검게/비어 보인다)
        if (g_app.noRedirection && !g_app.frameMode) {
            // 표면 없는 창: 알파 0 이면 그 자리에 데스크톱이 그대로 비친다.
            bg.A = 0;
            bg.R = 0; bg.G = 0; bg.B = 0;
        } else {
            bg.A = 255;
            if (dark) {
                bg.R = 14; bg.G = 18; bg.B = 31;
            } else {
                bg.R = 248; bg.G = 249; bg.B = 252;
            }
        }
        c2->put_DefaultBackgroundColor(bg);
        c2->Release();
    }
}

void WebViewThemeToggle() { WebViewPostJson(L"{\"t\":\"theme-toggle\"}"); }
