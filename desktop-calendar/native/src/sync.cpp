#include "sync.h"

#include <windows.h>
#include <winhttp.h>
#include <wincrypt.h>

#include <cstdio>
#include <cstring>

#include "app.h"
#include "sync_core.h"

namespace dc {

namespace {

// 프로젝트 공용 값(일정수첩·일정관리·웹 위젯과 같은 곳)
const char kUrl[] = "https://zzrgjdzybrjemkorrlmj.supabase.co";
const char kKey[] = "sb_publishable_1O-0pNy8_vOFMr51HHgxxg_qkt8d4wm";

std::wstring Widen(const std::string& utf8) {
    if (utf8.empty()) return std::wstring();
    int n = MultiByteToWideChar(CP_UTF8, 0, utf8.c_str(), static_cast<int>(utf8.size()), nullptr, 0);
    std::wstring out(static_cast<size_t>(n), L'\0');
    MultiByteToWideChar(CP_UTF8, 0, utf8.c_str(), static_cast<int>(utf8.size()), &out[0], n);
    return out;
}

struct UrlParts {
    bool https = true;
    std::wstring host;
    std::wstring path;   // "/rest/v1/..."
    INTERNET_PORT port = 443;
};

bool ParseUrl(const std::string& url, UrlParts* out) {
    std::string rest = url;
    if (rest.rfind("https://", 0) == 0) {
        out->https = true;
        out->port = 443;
        rest = rest.substr(8);
    } else if (rest.rfind("http://", 0) == 0) {
        out->https = false;
        out->port = 80;
        rest = rest.substr(7);
    } else {
        return false;
    }
    size_t slash = rest.find('/');
    std::string host = (slash == std::string::npos) ? rest : rest.substr(0, slash);
    std::string path = (slash == std::string::npos) ? "/" : rest.substr(slash);
    if (host.empty()) return false;
    size_t colon = host.find(':');
    if (colon != std::string::npos) {
        int p = atoi(host.c_str() + colon + 1);
        if (p > 0) out->port = static_cast<INTERNET_PORT>(p);
        host = host.substr(0, colon);
    }
    out->host = Widen(host);
    out->path = Widen(path);
    return true;
}

}  // namespace

const char* SupabaseUrl() { return kUrl; }
const char* SupabaseKey() { return kKey; }

long long NowMs() {
    FILETIME ft;
    GetSystemTimeAsFileTime(&ft);
    ULARGE_INTEGER u;
    u.LowPart = ft.dwLowDateTime;
    u.HighPart = ft.dwHighDateTime;
    // 1601-01-01 → 1970-01-01 사이 100ns 간격
    return static_cast<long long>(u.QuadPart / 10000ull) - 11644473600000ll;
}

HttpResult HttpRequest(const std::wstring& method, const std::string& url,
                       const std::vector<std::pair<std::string, std::string>>& headers,
                       const std::string& body, int timeoutMs) {
    HttpResult out;
    UrlParts parts;
    if (!ParseUrl(url, &parts)) {
        out.error = "주소를 이해하지 못했습니다";
        return out;
    }

    HINTERNET session = WinHttpOpen(L"DesktopCalendar/" DC_APP_VERSION,
                                    WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY, WINHTTP_NO_PROXY_NAME,
                                    WINHTTP_NO_PROXY_BYPASS, 0);
    if (!session) {
        // 자동 프록시를 모르는 예전 Windows — 기본 설정으로 다시
        session = WinHttpOpen(L"DesktopCalendar/" DC_APP_VERSION, WINHTTP_ACCESS_TYPE_DEFAULT_PROXY,
                              WINHTTP_NO_PROXY_NAME, WINHTTP_NO_PROXY_BYPASS, 0);
    }
    if (!session) {
        out.offline = true;
        out.error = "인터넷 연결을 열지 못했습니다";
        return out;
    }
    WinHttpSetTimeouts(session, timeoutMs, timeoutMs, timeoutMs, timeoutMs);

    HINTERNET conn = WinHttpConnect(session, parts.host.c_str(), parts.port, 0);
    if (!conn) {
        out.offline = true;
        out.error = "서버에 연결하지 못했습니다";
        WinHttpCloseHandle(session);
        return out;
    }
    DWORD flags = parts.https ? WINHTTP_FLAG_SECURE : 0;
    HINTERNET req = WinHttpOpenRequest(conn, method.c_str(), parts.path.c_str(), nullptr,
                                       WINHTTP_NO_REFERER, WINHTTP_DEFAULT_ACCEPT_TYPES, flags);
    if (!req) {
        out.offline = true;
        out.error = "요청을 만들지 못했습니다";
        WinHttpCloseHandle(conn);
        WinHttpCloseHandle(session);
        return out;
    }

    std::wstring headerBlock;
    for (const auto& h : headers) {
        headerBlock += Widen(h.first);
        headerBlock += L": ";
        headerBlock += Widen(h.second);
        headerBlock += L"\r\n";
    }
    BOOL sent = WinHttpSendRequest(
        req, headerBlock.empty() ? WINHTTP_NO_ADDITIONAL_HEADERS : headerBlock.c_str(),
        headerBlock.empty() ? 0 : static_cast<DWORD>(-1L),
        body.empty() ? WINHTTP_NO_REQUEST_DATA : const_cast<char*>(body.data()),
        static_cast<DWORD>(body.size()), static_cast<DWORD>(body.size()), 0);
    if (!sent) {
        DWORD err = GetLastError();
        out.offline = (err == ERROR_WINHTTP_CANNOT_CONNECT || err == ERROR_WINHTTP_TIMEOUT ||
                       err == ERROR_WINHTTP_NAME_NOT_RESOLVED);
        char buf[128];
        snprintf(buf, sizeof(buf), "요청을 보내지 못했습니다 (WinHTTP %lu)", static_cast<unsigned long>(err));
        out.error = buf;
        WinHttpCloseHandle(req);
        WinHttpCloseHandle(conn);
        WinHttpCloseHandle(session);
        return out;
    }
    if (!WinHttpReceiveResponse(req, nullptr)) {
        DWORD err = GetLastError();
        out.offline = true;
        char buf[128];
        snprintf(buf, sizeof(buf), "응답을 받지 못했습니다 (WinHTTP %lu)", static_cast<unsigned long>(err));
        out.error = buf;
        WinHttpCloseHandle(req);
        WinHttpCloseHandle(conn);
        WinHttpCloseHandle(session);
        return out;
    }

    DWORD status = 0, size = sizeof(status);
    WinHttpQueryHeaders(req, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER,
                        WINHTTP_HEADER_NAME_BY_INDEX, &status, &size, WINHTTP_NO_HEADER_INDEX);
    out.status = static_cast<int>(status);

    std::string data;
    char buf[4096];
    DWORD read = 0;
    while (WinHttpReadData(req, buf, sizeof(buf), &read) && read > 0) {
        data.append(buf, read);
        if (data.size() > 8u * 1024u * 1024u) break;   // 문서가 이보다 클 일은 없다
        read = 0;
    }
    out.body = data;
    out.ok = (status >= 200 && status < 300);

    WinHttpCloseHandle(req);
    WinHttpCloseHandle(conn);
    WinHttpCloseHandle(session);
    return out;
}

// ── 세션 저장: DPAPI 로 암호화해 파일에 둔다 ────────────────
namespace {

std::string SessionSerialize(const Session& s) {
    Json j = Json::Object();
    j.set("access_token", Json(s.accessToken));
    j.set("refresh_token", Json(s.refreshToken));
    j.set("user_id", Json(s.userId));
    j.set("email", Json(s.email));
    j.set("expires_at", Json(s.expiresAtMs));
    return j.dump();
}

bool SessionParse(const std::string& text, Session* s) {
    if (!s) return false;
    bool ok = false;
    Json j = Json::Parse(text, &ok);
    if (!ok || !j.isObject()) return false;
    s->accessToken = j["access_token"].asString();
    s->refreshToken = j["refresh_token"].asString();
    s->userId = j["user_id"].asString();
    s->email = j["email"].asString();
    s->expiresAtMs = static_cast<long long>(j["expires_at"].asNumber(0));
    return s->valid();
}

}  // namespace

bool SessionLoad(const std::wstring& path, Session* out) {
    std::vector<unsigned char> bytes;
    if (!ReadAllBytes(path, &bytes) || bytes.size() < 8) return false;
    DATA_BLOB in;
    in.pbData = bytes.data();
    in.cbData = static_cast<DWORD>(bytes.size());
    DATA_BLOB plain;
    if (!CryptUnprotectData(&in, nullptr, nullptr, nullptr, nullptr, 0, &plain)) return false;
    std::string text(reinterpret_cast<char*>(plain.pbData), plain.cbData);
    LocalFree(plain.pbData);
    return SessionParse(text, out);
}

bool SessionSave(const std::wstring& path, const Session& s) {
    std::string text = SessionSerialize(s);
    DATA_BLOB in;
    in.pbData = reinterpret_cast<BYTE*>(const_cast<char*>(text.data()));
    in.cbData = static_cast<DWORD>(text.size());
    DATA_BLOB enc;
    if (!CryptProtectData(&in, L"DesktopCalendar 로그인", nullptr, nullptr, nullptr, 0, &enc)) {
        LogLine(L"로그인 정보를 암호화하지 못했습니다 — 저장하지 않습니다");
        return false;
    }
    bool ok = WriteAllBytes(path, enc.pbData, enc.cbData);
    LocalFree(enc.pbData);
    return ok;
}

void SessionClear(const std::wstring& path) { DeleteFileW(path.c_str()); }

// ── 인증 ────────────────────────────────────────────
std::string ExplainAuthError(int status, const std::string& body) {
    std::string msg;
    bool ok = false;
    Json j = Json::Parse(body, &ok);
    if (ok && j.isObject()) {
        for (const char* key : {"error_description", "msg", "message", "error"}) {
            std::string v = j[key].asString();
            if (!v.empty()) {
                msg = v;
                break;
            }
        }
    }
    if (msg.empty() && !body.empty() && body.size() < 200 && body[0] != '{') msg = body;
    std::string lower;
    for (char c : msg) lower.push_back(static_cast<char>(c >= 'A' && c <= 'Z' ? c - 'A' + 'a' : c));

    if (status == 0) return "인터넷 연결을 확인해 주세요";
    if (status == 429 || lower.find("rate limit") != std::string::npos)
        return "잠시 뒤 다시 시도해 주세요 (요청 한도)";
    if (lower.find("invalid login") != std::string::npos ||
        lower.find("invalid credentials") != std::string::npos)
        return "이메일 또는 비밀번호가 맞지 않아요";
    if (lower.find("email not confirmed") != std::string::npos)
        return "아직 이메일 인증이 안 됐어요. 메일함의 인증 링크를 먼저 눌러 주세요";
    if (lower.find("signups not allowed") != std::string::npos || lower.find("signup is disabled") != std::string::npos)
        return "새 가입은 받지 않아요. 전에 만든 계정으로 로그인해 주세요";
    if (lower.find("invalid email") != std::string::npos || lower.find("unable to validate email") != std::string::npos)
        return "이메일 주소를 다시 확인해 주세요";
    if (status == 401) return "로그인이 만료됐어요. 다시 로그인해 주세요";
    if (!msg.empty()) return "로그인하지 못했습니다: " + msg;
    return "로그인하지 못했습니다 (HTTP " + std::to_string(status) + ")";
}

namespace {

bool ParseSessionResponse(const std::string& body, Session* out, std::string* error) {
    bool ok = false;
    Json j = Json::Parse(body, &ok);
    if (!ok || !j.isObject()) {
        if (error) *error = "로그인 응답을 이해하지 못했습니다";
        return false;
    }
    std::string token = j["access_token"].asString();
    if (token.empty()) {
        if (error) *error = "로그인 응답에 토큰이 없습니다";
        return false;
    }
    Session s;
    s.accessToken = token;
    s.refreshToken = j["refresh_token"].asString();
    const Json& user = j["user"];
    s.userId = user["id"].asString();
    s.email = user["email"].asString();
    double expiresIn = j["expires_in"].asNumber(3600);
    double expiresAt = j["expires_at"].asNumber(0);
    s.expiresAtMs = expiresAt > 0 ? static_cast<long long>(expiresAt * 1000.0)
                                  : NowMs() + static_cast<long long>(expiresIn * 1000.0);
    if (s.userId.empty()) {
        if (error) *error = "로그인 응답에 사용자 정보가 없습니다";
        return false;
    }
    if (out) {
        // 새로 고침 응답에는 user 가 없을 수 있다 — 이전 값을 유지한다.
        if (s.email.empty() && out->email.size()) s.email = out->email;
        if (s.userId.empty() && out->userId.size()) s.userId = out->userId;
        if (s.refreshToken.empty() && out->refreshToken.size()) s.refreshToken = out->refreshToken;
        *out = s;
    }
    return true;
}

}  // namespace

bool AuthSignIn(const std::string& email, const std::string& password, Session* out,
                std::string* error) {
    std::string body = "{\"email\":\"" + JsonEscape(email) + "\",\"password\":\"" +
                       JsonEscape(password) + "\"}";
    HttpResult r = HttpRequest(
        L"POST", std::string(SupabaseUrl()) + "/auth/v1/token?grant_type=password",
        {{"apikey", SupabaseKey()},
         {"Content-Type", "application/json"},
         {"Accept", "application/json"}},
        body, 12000);
    if (!r.ok) {
        if (error) *error = ExplainAuthError(r.offline ? 0 : r.status, r.body);
        return false;
    }
    Session s;
    if (!ParseSessionResponse(r.body, &s, error)) return false;
    if (s.email.empty()) s.email = email;
    if (out) *out = s;
    LogLine(L"Supabase 로그인 성공 — %s (user %s)", Widen(s.email).c_str(),
            Widen(s.userId).c_str());
    return true;
}

bool AuthRefresh(Session* s, std::string* error) {
    if (!s || s->refreshToken.empty()) {
        if (error) *error = "로그인이 만료됐어요. 설정에서 다시 로그인해 주세요";
        return false;
    }
    std::string body = "{\"refresh_token\":\"" + JsonEscape(s->refreshToken) + "\"}";
    HttpResult r = HttpRequest(
        L"POST", std::string(SupabaseUrl()) + "/auth/v1/token?grant_type=refresh_token",
        {{"apikey", SupabaseKey()},
         {"Content-Type", "application/json"},
         {"Accept", "application/json"}},
        body, 12000);
    if (!r.ok) {
        if (error) *error = ExplainAuthError(r.offline ? 0 : r.status, r.body);
        return false;
    }
    return ParseSessionResponse(r.body, s, error);
}

bool PullDoc(const Session& s, Json* data, bool* hasRow, std::string* rowUpdatedAt,
             std::string* error) {
    if (hasRow) *hasRow = false;
    std::string url = std::string(SupabaseUrl()) + "/rest/v1/secretary_state?user_id=eq." +
                      s.userId + "&select=data,updated_at";
    HttpResult r = HttpRequest(L"GET", url,
                               {{"apikey", SupabaseKey()},
                                {"Authorization", "Bearer " + s.accessToken},
                                {"Accept", "application/json"}},
                               "", 10000);
    if (!r.ok) {
        if (error) {
            if (r.offline) {
                *error = "인터넷 연결을 확인해 주세요";
            } else if (r.status == 401) {
                *error = "로그인이 만료됐어요. 다시 로그인해 주세요";
            } else {
                *error = "일정을 내려받지 못했습니다 (HTTP " + std::to_string(r.status) + ")";
            }
        }
        return false;
    }
    bool ok = false;
    Json rows = Json::Parse(r.body, &ok);
    if (!ok || !rows.isArray()) {
        if (error) *error = "서버 응답을 이해하지 못했습니다";
        return false;
    }
    if (rows.size() == 0) return true;   // 행이 아직 없다
    const Json& row = rows.at(0);
    if (data) *data = row["data"];
    if (rowUpdatedAt) *rowUpdatedAt = row["updated_at"].asString();
    if (hasRow) *hasRow = true;
    return true;
}

// v1.0.41 — updated_at 한 칸만 읽는 가벼운 확인(수십 바이트).
//   여기서 지난번과 같은 시각이면 PullDoc(전체 data)을 건너뛴다 — 20초 백업 동기화가 Supabase Egress 를
//   키우던 것을 줄인다(2026-12-22).
bool PullUpdatedAt(const Session& s, bool* hasRow, std::string* rowUpdatedAt, std::string* error) {
    if (hasRow) *hasRow = false;
    std::string url = std::string(SupabaseUrl()) + "/rest/v1/secretary_state?user_id=eq." +
                      s.userId + "&select=updated_at";
    HttpResult r = HttpRequest(L"GET", url,
                               {{"apikey", SupabaseKey()},
                                {"Authorization", "Bearer " + s.accessToken},
                                {"Accept", "application/json"}},
                               "", 10000);
    if (!r.ok) {
        if (error) {
            if (r.offline) {
                *error = "인터넷 연결을 확인해 주세요";
            } else if (r.status == 401) {
                *error = "로그인이 만료됐어요. 다시 로그인해 주세요";
            } else {
                *error = "일정 변경을 확인하지 못했습니다 (HTTP " + std::to_string(r.status) + ")";
            }
        }
        return false;
    }
    bool ok = false;
    Json rows = Json::Parse(r.body, &ok);
    if (!ok || !rows.isArray()) {
        if (error) *error = "서버 응답을 이해하지 못했습니다";
        return false;
    }
    if (rows.size() == 0) return true;   // 행이 아직 없다
    if (rowUpdatedAt) *rowUpdatedAt = rows.at(0)["updated_at"].asString();
    if (hasRow) *hasRow = true;
    return true;
}

bool PushDoc(const Session& s, const Json& data, std::string* error, std::string* sentUpdatedAt) {
    const std::string stamp = NowIso();
    Json body = Json::Object();
    body.set("user_id", Json(s.userId));
    body.set("data", data);
    body.set("updated_at", Json(stamp));
    std::string url = std::string(SupabaseUrl()) + "/rest/v1/secretary_state?on_conflict=user_id";
    HttpResult r = HttpRequest(L"POST", url,
                               {{"apikey", SupabaseKey()},
                                {"Authorization", "Bearer " + s.accessToken},
                                {"Content-Type", "application/json"},
                                {"Accept", "application/json"},
                                {"Prefer", "resolution=merge-duplicates,return=minimal"}},
                               body.dump(), 12000);
    if (!r.ok) {
        if (error) {
            if (r.offline) {
                *error = "인터넷 연결을 확인해 주세요";
            } else if (r.status == 401) {
                *error = "로그인이 만료됐어요. 다시 로그인해 주세요";
            } else {
                *error = "일정을 올리지 못했습니다 (HTTP " + std::to_string(r.status) + ")";
            }
        }
        return false;
    }
    if (sentUpdatedAt) *sentUpdatedAt = stamp;
    return true;
}

}  // namespace dc
