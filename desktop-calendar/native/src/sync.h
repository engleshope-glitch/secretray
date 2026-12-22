// Supabase 와 직접 이야기한다 — WinHTTP + JSON (WebView2·브라우저 없이).
//
//   · 로그인: POST /auth/v1/token?grant_type=password  (이메일·비밀번호)
//             403/400 이면 서버가 준 설명을 그대로 사람 말로 바꿔 보여 준다.
//   · 새로 고침: POST /auth/v1/token?grant_type=refresh_token
//   · 내려받기: GET  /rest/v1/secretary_state?user_id=eq.<id>&select=data,updated_at
//   · 올리기  : POST /rest/v1/secretary_state?on_conflict=user_id  (Prefer: resolution=merge-duplicates)
//   세션(토큰)은 Windows DPAPI 로 암호화해 앱 데이터 폴더에 둔다 — 평문으로 남기지 않는다.
#pragma once

#include <string>
#include <utility>
#include <vector>

#include "json.h"

namespace dc {

const char* SupabaseUrl();
const char* SupabaseKey();

struct Session {
    std::string accessToken;
    std::string refreshToken;
    std::string userId;
    std::string email;
    long long expiresAtMs = 0;

    bool valid() const { return !accessToken.empty() && !userId.empty(); }
    bool needsRefresh(long long nowMs) const {
        return !refreshToken.empty() && expiresAtMs > 0 && expiresAtMs - nowMs < 60000;
    }
};

struct HttpResult {
    bool ok = false;      // 2xx
    int status = 0;       // HTTP 상태(0 = 연결 실패)
    bool offline = false; // 연결 자체가 안 됨
    std::string body;     // 응답 본문(UTF-8)
    std::string error;    // 사람이 읽을 짧은 설명
};

// https 전용(우리 주소는 늘 https) — 필요하면 http 도 받는다.
HttpResult HttpRequest(const std::wstring& method, const std::string& url,
                       const std::vector<std::pair<std::string, std::string>>& headers,
                       const std::string& body, int timeoutMs = 8000);

long long NowMs();

// ── 세션 저장(DPAPI) ──────────────────────────────────
bool SessionLoad(const std::wstring& path, Session* out);
bool SessionSave(const std::wstring& path, const Session& s);
void SessionClear(const std::wstring& path);

// ── Supabase ─────────────────────────────────────────
bool AuthSignIn(const std::string& email, const std::string& password, Session* out,
                std::string* error);
bool AuthRefresh(Session* s, std::string* error);
// 행이 없으면 hasRow=false, 오류면 false 를 돌려주고 error 를 채운다.
bool PullDoc(const Session& s, Json* data, bool* hasRow, std::string* rowUpdatedAt,
             std::string* error);
// v1.0.41 — 가벼운 확인: updated_at 한 칸만 읽는다(같으면 data 를 안 받는다 · Supabase Egress 절감).
bool PullUpdatedAt(const Session& s, bool* hasRow, std::string* rowUpdatedAt, std::string* error);
// v1.0.37 — sentUpdatedAt(선택): 실제로 올린 행의 updated_at — 실시간 에코를 거르는 데 쓴다.
bool PushDoc(const Session& s, const Json& data, std::string* error, std::string* sentUpdatedAt = nullptr);

// 서버가 준 오류를 사용자에게 보여 줄 한 줄로 바꾼다.
std::string ExplainAuthError(int status, const std::string& body);

}  // namespace dc
