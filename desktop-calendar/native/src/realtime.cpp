// v1.0.37 — Supabase Realtime(WebSocket) 실시간 수신
//
//   · WinHTTP WebSocket 으로 붙는다:
//       WinHttpSetOption(req, WINHTTP_OPTION_UPGRADE_TO_WEB_SOCKET) → WinHttpSendRequest → WinHttpReceiveResponse
//       → WinHttpWebSocketCompleteUpgrade → WinHttpWebSocketSend / WinHttpWebSocketReceive
//     WebSocket 함수들은 winhttp.dll 에서 GetProcAddress 로 얻는다. mingw-w64 헤더·libwinhttp.a 에는 이 심볼들이
//     모두 있어 정적 링크도 된다(검증함) — 다만 예전 Windows 의 winhttp.dll 에는 없을 수 있어, 그때 앱이 뜨지
//     못하는 일 없이 20초 주기 동기화만으로 내려가도록 동적 로드를 쓴다.
//   · 프로토콜(couple-diary 와 같은 Phoenix 채널 v1.0.0 — realtime_core.h):
//       join realtime:public:secretary_state:user_id=eq.<uid> · heartbeat 25초 · postgres_changes 수신
//   · 스레드 두 개:
//       worker(작업 스레드)  — 연결·가입·하트비트(25초)·세션 변화 감지·재연결 백오프(2.5s→30s)
//       receiver(받는 스레드) — WinHttpWebSocketReceive 로 블록해 있다가 메시지를 읽는다
//     WinHTTP 는 send 와 receive 를 다른 스레드에서 동시에 써도 된다(Concurrency in WinHTTP).
//   · postgres_changes 가 오면(g_user_id 가 같고, 이 PC 가 올린 에코가 아니면)
//       PostMessage(hwnd, WM_DC_RT_SYNC) → 메인 창이 곧바로 SyncStart(false) (pull & 화면 갱신)
//   · 끊김: WinHttpWebSocketClose 가 블록된 Receive 를 깨운다(ERROR_WINHTTP_OPERATION_CANCELLED) → 정리 → 백오프.
//     그동안 DC_TIMER_SYNC(20초)가 백업으로 계속 돈다.
#include "realtime.h"

#include "app.h"

#include <winhttp.h>

#include <atomic>
#include <cstdio>
#include <string>

#include "realtime_core.h"

namespace {

// ── winhttp.dll 에서 얻는 WebSocket 함수들 ─────────────
typedef HINTERNET(WINAPI* PFN_WebSocketCompleteUpgrade)(HINTERNET, DWORD_PTR);
typedef DWORD(WINAPI* PFN_WebSocketSend)(HINTERNET, WINHTTP_WEB_SOCKET_BUFFER_TYPE, void*, DWORD);
typedef DWORD(WINAPI* PFN_WebSocketReceive)(HINTERNET, void*, DWORD, DWORD*,
                                            WINHTTP_WEB_SOCKET_BUFFER_TYPE*);
typedef DWORD(WINAPI* PFN_WebSocketClose)(HINTERNET, USHORT, void*, DWORD);
typedef DWORD(WINAPI* PFN_WebSocketQueryCloseStatus)(HINTERNET, USHORT*, void*, DWORD, DWORD*);

struct WsApi {
    PFN_WebSocketCompleteUpgrade completeUpgrade = nullptr;
    PFN_WebSocketSend send = nullptr;
    PFN_WebSocketReceive receive = nullptr;
    PFN_WebSocketClose close = nullptr;
    PFN_WebSocketQueryCloseStatus queryClose = nullptr;
    bool ok() const {
        return completeUpgrade && send && receive && close && queryClose;
    }
};

WsApi LoadWsApi() {
    WsApi api;
    HMODULE h = GetModuleHandleW(L"winhttp.dll");
    if (!h) h = LoadLibraryW(L"winhttp.dll");
    if (!h) return api;
    api.completeUpgrade = reinterpret_cast<PFN_WebSocketCompleteUpgrade>(
        reinterpret_cast<void*>(GetProcAddress(h, "WinHttpWebSocketCompleteUpgrade")));
    api.send = reinterpret_cast<PFN_WebSocketSend>(
        reinterpret_cast<void*>(GetProcAddress(h, "WinHttpWebSocketSend")));
    api.receive = reinterpret_cast<PFN_WebSocketReceive>(
        reinterpret_cast<void*>(GetProcAddress(h, "WinHttpWebSocketReceive")));
    api.close = reinterpret_cast<PFN_WebSocketClose>(
        reinterpret_cast<void*>(GetProcAddress(h, "WinHttpWebSocketClose")));
    api.queryClose = reinterpret_cast<PFN_WebSocketQueryCloseStatus>(
        reinterpret_cast<void*>(GetProcAddress(h, "WinHttpWebSocketQueryCloseStatus")));
    return api;
}

// ── 공유 상태(UI 스레드 ↔ worker) ──────────────────────
CRITICAL_SECTION g_lock;
bool g_init = false;
dc::Session g_sharedSession;          // UI 스레드가 RtPublishSession 으로 갱신
std::string g_lastPushStamp;          // 이 PC 가 마지막으로 올린 행의 updated_at
long long g_lastPushTickMs = 0;

// v1.0.38 — 설정 창이 읽는 실시간 연결 상태(모두 g_lock 안에서만 만진다)
rt::ConnState g_connState = rt::ConnState::Disconnected;
bool g_wsSupported = true;
int g_failedAttempts = 0;
long long g_lastRecvTickMs = 0;
long long g_connectedTickMs = 0;
long long g_retryAtTickMs = 0;
std::string g_lastError;

void StatusSet(rt::ConnState state, int failed, long long retryAt, const std::string& error) {
    if (!g_init) return;
    EnterCriticalSection(&g_lock);
    g_connState = state;
    g_failedAttempts = failed;
    g_retryAtTickMs = retryAt;
    g_lastError = error;
    LeaveCriticalSection(&g_lock);
}

void StatusConnecting() { StatusSet(rt::ConnState::Connecting, 0, 0, std::string()); }

void StatusConnected() {
    if (!g_init) return;
    const long long now = static_cast<long long>(GetTickCount64());
    EnterCriticalSection(&g_lock);
    g_connState = rt::ConnState::Connected;
    g_failedAttempts = 0;
    g_retryAtTickMs = 0;
    g_lastError.clear();
    g_connectedTickMs = now;
    g_lastRecvTickMs = now;
    LeaveCriticalSection(&g_lock);
}

void StatusTouchRecv() {
    if (!g_init) return;
    const long long now = static_cast<long long>(GetTickCount64());
    EnterCriticalSection(&g_lock);
    g_lastRecvTickMs = now;
    LeaveCriticalSection(&g_lock);
}

void StatusNoteError(const std::string& error) {
    if (!g_init) return;
    EnterCriticalSection(&g_lock);
    g_lastError = error;
    LeaveCriticalSection(&g_lock);
}

void StatusUnsupported() {
    if (!g_init) return;
    EnterCriticalSection(&g_lock);
    g_wsSupported = false;
    g_connState = rt::ConnState::Disconnected;
    g_lastError = "이 Windows 의 winhttp.dll 에 WebSocket 함수가 없습니다";
    LeaveCriticalSection(&g_lock);
}

HANDLE g_wakeEvent = nullptr;         // auto-reset — 세션이 바뀌었다(또는 곧바로 다시 보라)
HANDLE g_stopEvent = nullptr;         // manual-reset — 끝내라
HANDLE g_thread = nullptr;
std::atomic<bool> g_stopRequested{false};

long long TickNow() { return static_cast<long long>(GetTickCount64()); }

void EnsureInit() {
    if (g_init) return;
    InitializeCriticalSection(&g_lock);
    g_wakeEvent = CreateEventW(nullptr, FALSE, FALSE, nullptr);
    g_stopEvent = CreateEventW(nullptr, TRUE, FALSE, nullptr);
    g_init = true;
}

struct SessionSnap {
    bool valid = false;
    std::string accessToken;
    std::string userId;
};

SessionSnap SnapshotSession() {
    SessionSnap out;
    EnterCriticalSection(&g_lock);
    out.valid = g_sharedSession.valid();
    out.accessToken = g_sharedSession.accessToken;
    out.userId = g_sharedSession.userId;
    LeaveCriticalSection(&g_lock);
    return out;
}

// ── 연결 하나 ────────────────────────────────────────
struct Conn {
    HINTERNET session = nullptr;
    HINTERNET connect = nullptr;
    HINTERNET ws = nullptr;
};

void CloseConn(Conn* c) {
    if (c->ws) {
        WinHttpCloseHandle(c->ws);
        c->ws = nullptr;
    }
    if (c->connect) {
        WinHttpCloseHandle(c->connect);
        c->connect = nullptr;
    }
    if (c->session) {
        WinHttpCloseHandle(c->session);
        c->session = nullptr;
    }
}

bool OpenSocket(const WsApi& api, const SessionSnap& s, Conn* c, std::string* error) {
    *error = "";
    const std::string wsUrl = rt::BuildWebSocketUrl(dc::SupabaseUrl(), dc::SupabaseKey(), s.accessToken);
    rt::WsEndpoint ep;
    if (!rt::SplitWebSocketEndpoint(wsUrl, &ep)) {
        *error = "실시간 주소를 이해하지 못했습니다";
        return false;
    }

    HINTERNET hs = WinHttpOpen(L"DesktopCalendar/" DC_APP_VERSION, WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY,
                               WINHTTP_NO_PROXY_NAME, WINHTTP_NO_PROXY_BYPASS, 0);
    if (!hs) {
        hs = WinHttpOpen(L"DesktopCalendar/" DC_APP_VERSION, WINHTTP_ACCESS_TYPE_DEFAULT_PROXY,
                         WINHTTP_NO_PROXY_NAME, WINHTTP_NO_PROXY_BYPASS, 0);
    }
    if (!hs) {
        *error = "WinHTTP 를 열지 못했습니다";
        return false;
    }
    // 연결·핸드셰이크 시간 제한. 업그레이드 뒤의 WinHttpWebSocketReceive 에는 이 값이 걸리지 않는다.
    WinHttpSetTimeouts(hs, 10000, 10000, 10000, 15000);

    HINTERNET hc = WinHttpConnect(hs, Utf8ToWide(ep.host).c_str(), static_cast<INTERNET_PORT>(ep.port), 0);
    if (!hc) {
        char buf[96];
        snprintf(buf, sizeof(buf), "서버에 연결하지 못했습니다 (WinHTTP %lu)",
                 static_cast<unsigned long>(GetLastError()));
        *error = buf;
        WinHttpCloseHandle(hs);
        return false;
    }

    HINTERNET hr = WinHttpOpenRequest(hc, L"GET", Utf8ToWide(ep.path).c_str(), nullptr, WINHTTP_NO_REFERER,
                                      WINHTTP_DEFAULT_ACCEPT_TYPES, ep.secure ? WINHTTP_FLAG_SECURE : 0);
    if (!hr) {
        char buf[96];
        snprintf(buf, sizeof(buf), "실시간 요청을 만들지 못했습니다 (WinHTTP %lu)",
                 static_cast<unsigned long>(GetLastError()));
        *error = buf;
        WinHttpCloseHandle(hc);
        WinHttpCloseHandle(hs);
        return false;
    }

    auto fail = [&](const char* what) {
        char buf[128];
        snprintf(buf, sizeof(buf), "%s (WinHTTP %lu)", what, static_cast<unsigned long>(GetLastError()));
        *error = buf;
        WinHttpCloseHandle(hr);
        WinHttpCloseHandle(hc);
        WinHttpCloseHandle(hs);
        return false;
    };

    if (!WinHttpSetOption(hr, WINHTTP_OPTION_UPGRADE_TO_WEB_SOCKET, nullptr, 0))
        return fail("WebSocket 업그레이드를 설정하지 못했습니다");
    if (!WinHttpSendRequest(hr, WINHTTP_NO_ADDITIONAL_HEADERS, 0, WINHTTP_NO_REQUEST_DATA, 0, 0, 0))
        return fail("WebSocket 요청을 보내지 못했습니다");
    if (!WinHttpReceiveResponse(hr, nullptr))
        return fail("WebSocket 응답을 받지 못했습니다");

    DWORD status = 0, size = sizeof(status);
    WinHttpQueryHeaders(hr, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER, WINHTTP_HEADER_NAME_BY_INDEX,
                        &status, &size, WINHTTP_NO_HEADER_INDEX);
    if (status != 101) {
        *error = "WebSocket 업그레이드 응답이 HTTP " + std::to_string(status) + " 입니다";
        WinHttpCloseHandle(hr);
        WinHttpCloseHandle(hc);
        WinHttpCloseHandle(hs);
        return false;
    }

    HINTERNET hws = api.completeUpgrade(hr, 0);
    if (!hws) return fail("WebSocket 업그레이드를 마치지 못했습니다");
    WinHttpCloseHandle(hr);   // 업그레이드 뒤에는 요청 핸들을 쓰지 않는다 (MS 예제와 같음)

    c->session = hs;
    c->connect = hc;
    c->ws = hws;
    return true;
}

bool SendText(const WsApi& api, HINTERNET ws, const std::string& text) {
    const DWORD e = api.send(ws, WINHTTP_WEB_SOCKET_UTF8_MESSAGE_BUFFER_TYPE, const_cast<char*>(text.data()),
                             static_cast<DWORD>(text.size()));
    if (e != NO_ERROR) {
        LogLine(L"실시간: 보내지 못했습니다 (WinHTTP %lu)", static_cast<unsigned long>(e));
        return false;
    }
    return true;
}

// ── 받는 스레드 ───────────────────────────────────────
struct RecvCtx {
    HWND hwnd = nullptr;
    HINTERNET ws = nullptr;
    const WsApi* api = nullptr;
    HANDLE done = nullptr;
    std::string userId;
    volatile LONG joined = 0;   // 0 가입 응답 기다림 · 1 들어감 · 2 오류
    std::atomic<long long> lastRecvTick{0};
    std::string lastError;
};

void HandleServerMessage(RecvCtx* ctx, const std::string& text) {
    const rt::RealtimeMessage m = rt::ParseRealtimeMessage(text);
    if (m.kind == rt::MsgKind::Reply) {
        if (m.status == "ok") {
            if (InterlockedCompareExchange(&ctx->joined, 1, 0) == 0) {
                StatusConnected();
                LogLine(L"실시간: 연결됨 — secretary_state 가 바뀌면 즉시 받습니다 (하트비트 %d초 · 백업 동기화 20초)",
                        rt::kHeartbeatMs / 1000);
            }
        } else if (!m.status.empty()) {
            StatusNoteError("채널 응답이 오류입니다 (" + m.status + ")");
            LogLine(L"실시간: 채널 응답이 오류입니다 (%s)", Utf8ToWide(m.status).c_str());
            InterlockedExchange(&ctx->joined, 2);
        }
        return;
    }
    if (m.kind == rt::MsgKind::Error) {
        StatusNoteError("서버가 채널 오류(phx_error)를 보냈습니다");
        LogLine(L"실시간: 서버가 채널 오류(phx_error)를 보냈습니다");
        InterlockedExchange(&ctx->joined, 2);
        return;
    }
    if (m.kind == rt::MsgKind::PostgresChange) {
        if (!m.recordUserId.empty() && m.recordUserId != ctx->userId) return;
        std::string lastStamp;
        long long lastTick = 0;
        EnterCriticalSection(&g_lock);
        lastStamp = g_lastPushStamp;
        lastTick = g_lastPushTickMs;
        LeaveCriticalSection(&g_lock);
        if (rt::IsOwnEcho(m.recordUpdatedAt, lastStamp, lastTick, TickNow(), rt::kEchoGuardMs)) {
            LogLine(L"실시간: 이 PC 가 올린 변경의 에코라 건너뜁니다 (updated_at=%s)",
                    Utf8ToWide(m.recordUpdatedAt).c_str());
            return;
        }
        LogLine(L"실시간: 서버 행이 바뀌었습니다 (updated_at=%s) — 곧바로 동기화합니다",
                Utf8ToWide(m.recordUpdatedAt).c_str());
        if (ctx->hwnd && IsWindow(ctx->hwnd)) PostMessageW(ctx->hwnd, WM_DC_RT_SYNC, 0, 0);
        return;
    }
    // presence·system 등 나머지는 쓰지 않는다.
}

DWORD WINAPI RecvThreadProc(LPVOID param) {
    RecvCtx* ctx = static_cast<RecvCtx*>(param);
    std::string accum;
    char buf[8192];
    for (;;) {
        if (g_stopRequested.load()) break;
        DWORD bytes = 0;
        WINHTTP_WEB_SOCKET_BUFFER_TYPE type = WINHTTP_WEB_SOCKET_UTF8_MESSAGE_BUFFER_TYPE;
        const DWORD err = ctx->api->receive(ctx->ws, buf, sizeof(buf), &bytes, &type);
        if (err == ERROR_WINHTTP_TIMEOUT) continue;   // 시간 초과를 돌려줘도 연결은 살아 있다
        if (err != NO_ERROR) {
            char msg[96];
            snprintf(msg, sizeof(msg), "WinHTTP %lu", static_cast<unsigned long>(err));
            ctx->lastError = msg;
            break;
        }
        ctx->lastRecvTick.store(TickNow());
        StatusTouchRecv();
        if (type == WINHTTP_WEB_SOCKET_CLOSE_BUFFER_TYPE) {
            USHORT status = 0;
            char reason[124] = {0};
            DWORD reasonLen = 0;
            ctx->api->queryClose(ctx->ws, &status, reason, sizeof(reason), &reasonLen);
            char msg[128];
            snprintf(msg, sizeof(msg), "서버가 연결을 닫았습니다 (status %u)", static_cast<unsigned>(status));
            ctx->lastError = msg;
            break;
        }
        if (type == WINHTTP_WEB_SOCKET_BINARY_MESSAGE_BUFFER_TYPE ||
            type == WINHTTP_WEB_SOCKET_BINARY_FRAGMENT_BUFFER_TYPE) {
            if (type == WINHTTP_WEB_SOCKET_BINARY_MESSAGE_BUFFER_TYPE) accum.clear();
            continue;
        }
        if (bytes > 0) accum.append(buf, bytes);
        if (type == WINHTTP_WEB_SOCKET_UTF8_FRAGMENT_BUFFER_TYPE) {
            if (accum.size() > 1024u * 1024u) {
                ctx->lastError = "메시지가 너무 큽니다";
                break;
            }
            continue;
        }
        // UTF8_MESSAGE_BUFFER_TYPE — 완성된 메시지
        std::string text;
        text.swap(accum);
        HandleServerMessage(ctx, text);
    }
    SetEvent(ctx->done);
    return 0;
}

// ── 작업 스레드(연결·가입·하트비트·재연결) ─────────────
DWORD WINAPI WorkerProc(LPVOID) {
    const WsApi api = LoadWsApi();
    if (!api.ok()) {
        StatusUnsupported();
        LogLine(L"실시간: 이 Windows 의 winhttp.dll 에 WebSocket 함수가 없어 20초 주기 동기화로만 동작합니다");
        return 0;
    }
    LogLine(L"실시간: 수신 스레드를 시작했습니다 (heartbeat %d초 · 재연결 2.5초→30초 · 백업 동기화 20초)",
            rt::kHeartbeatMs / 1000);

    int failed = 0;            // 연속 실패 횟수 — 재연결 백오프 단계
    bool loggedWaiting = false;
    int refCounter = 0;
    std::string lastDisconnectError;

    while (!g_stopRequested.load()) {
        const SessionSnap snap = SnapshotSession();
        if (!snap.valid) {
            if (!loggedWaiting) {
                StatusSet(rt::ConnState::Disconnected, 0, 0, std::string());
                LogLine(L"실시간: 로그인을 기다리는 중입니다");
                loggedWaiting = true;
            }
            WaitForSingleObject(g_wakeEvent, 1000);
            continue;
        }
        loggedWaiting = false;

        // ── 재연결 백오프(끊긴 뒤) ────────────────────
        if (failed > 0) {
            const long long delay = rt::ReconnectDelayMs(failed);
            const long long until = TickNow() + delay;
            StatusSet(rt::ConnState::Reconnecting, failed, until, lastDisconnectError);
            LogLine(L"실시간: %lldms 뒤 다시 연결합니다 (연속 실패 %d회)", delay, failed);
            bool stopWait = false;
            bool sessionNowInvalid = false;
            bool sessionNowChanged = false;
            while (!g_stopRequested.load() && TickNow() < until) {
                const long long remain = until - TickNow();
                const DWORD waitMs = static_cast<DWORD>(remain > 500 ? 500 : (remain < 10 ? 10 : remain));
                HANDLE hs[2] = {g_stopEvent, g_wakeEvent};
                const DWORD w = WaitForMultipleObjects(2, hs, FALSE, waitMs);
                if (w == WAIT_OBJECT_0) {
                    stopWait = true;
                    break;
                }
                if (w == WAIT_OBJECT_0 + 1) {
                    const SessionSnap ns = SnapshotSession();
                    if (!ns.valid) {
                        sessionNowInvalid = true;
                        break;
                    }
                    if (ns.accessToken != snap.accessToken || ns.userId != snap.userId) {
                        sessionNowChanged = true;
                        break;
                    }
                }
            }
            if (stopWait) break;
            if (sessionNowInvalid) {
                failed = 0;
                continue;
            }
            if (sessionNowChanged) {
                failed = 0;   // 새 토큰으로 바로 다시 시도
                continue;
            }
        }

        // ── 연결 + 가입 ───────────────────────────────
        StatusConnecting();
        Conn c;
        std::string error;
        if (!OpenSocket(api, snap, &c, &error)) {
            if (!g_stopRequested.load()) {
                LogLine(L"실시간: 연결하지 못했습니다 — %s", Utf8ToWide(error).c_str());
            }
            CloseConn(&c);
            failed += 1;
            lastDisconnectError = error;
            continue;
        }

        ++refCounter;
        const int joinRef = refCounter;
        RecvCtx ctx;
        ctx.hwnd = g_app.hwnd;
        ctx.ws = c.ws;
        ctx.api = &api;
        ctx.userId = snap.userId;
        ctx.done = CreateEventW(nullptr, TRUE, FALSE, nullptr);
        if (!ctx.done || !SendText(api, c.ws, rt::BuildJoinMessage(rt::kTable, snap.userId, snap.accessToken, joinRef))) {
            if (ctx.done) CloseHandle(ctx.done);
            api.close(c.ws, WINHTTP_WEB_SOCKET_SUCCESS_CLOSE_STATUS, nullptr, 0);
            CloseConn(&c);
            failed += 1;
            lastDisconnectError = "채널 가입 메시지를 보내지 못했습니다";
            continue;
        }
        LogLine(L"실시간: 연결했습니다 — 채널 가입을 기다립니다");

        HANDLE recvThread = CreateThread(nullptr, 0, RecvThreadProc, &ctx, 0, nullptr);
        if (!recvThread) {
            LogLine(L"실시간: 받는 스레드를 만들지 못했습니다");
            api.close(c.ws, WINHTTP_WEB_SOCKET_SUCCESS_CLOSE_STATUS, nullptr, 0);
            CloseHandle(ctx.done);
            CloseConn(&c);
            failed += 1;
            continue;
        }

        const long long connStart = TickNow();
        long long lastHeartbeat = connStart;
        bool joinedEver = false;
        bool sessionChanged = false;
        bool stopNow = false;
        std::string endReason;

        // ── 연결 유지(가입 응답·하트비트·끊김 감시) ────────
        for (;;) {
            if (g_stopRequested.load()) {
                stopNow = true;
                endReason = "종료";
                break;
            }
            HANDLE waits[3] = {g_stopEvent, g_wakeEvent, ctx.done};
            const long long now = TickNow();
            const long long remainHb = lastHeartbeat + rt::kHeartbeatMs - now;
            const DWORD waitMs = remainHb < 10 ? 10 : (remainHb > 1000 ? 1000 : static_cast<DWORD>(remainHb));
            const DWORD w = WaitForMultipleObjects(3, waits, FALSE, waitMs);
            if (w == WAIT_OBJECT_0) {
                stopNow = true;
                endReason = "종료";
                break;
            }
            if (w == WAIT_OBJECT_0 + 1) {
                const SessionSnap ns = SnapshotSession();
                if (!ns.valid) {
                    sessionChanged = true;
                    endReason = "로그아웃";
                    break;
                }
                if (ns.accessToken != snap.accessToken || ns.userId != snap.userId) {
                    sessionChanged = true;
                    endReason = "로그인 정보 갱신";
                    break;
                }
            } else if (w == WAIT_OBJECT_0 + 2) {
                break;   // 받는 스레드가 끝났다(끊김)
            }
            const long long t = TickNow();
            if (ctx.joined == 2) {
                endReason = "채널 오류";
                break;
            }
            if (ctx.joined == 0 && t - connStart > rt::kJoinTimeoutMs) {
                endReason = "가입 응답 시간 초과";
                break;
            }
            if (ctx.joined == 1) {
                if (!joinedEver) {
                    joinedEver = true;
                    failed = 0;   // 연결이 됐으니 백오프를 처음으로
                }
                const long long lastRecv = ctx.lastRecvTick.load();
                if (lastRecv > 0 && t - lastRecv > rt::kStaleRecvMs) {
                    endReason = "수신이 오래 없음";
                    break;
                }
            }
            if (t - lastHeartbeat >= rt::kHeartbeatMs) {
                ++refCounter;
                if (!SendText(api, c.ws, rt::BuildHeartbeatMessage(refCounter))) {
                    endReason = "하트비트를 보내지 못했습니다";
                    break;
                }
                lastHeartbeat = t;
            }
        }

        // ── 정리 — WinHttpWebSocketClose 가 블록된 Receive 를 깨운다 ──
        api.close(c.ws, WINHTTP_WEB_SOCKET_SUCCESS_CLOSE_STATUS, nullptr, 0);
        const DWORD waitDone = WaitForSingleObject(ctx.done, 5000);
        if (waitDone != WAIT_OBJECT_0) {
            LogLine(L"실시간: 받는 스레드가 제때 끝나지 않았습니다");
        }
        CloseHandle(recvThread);
        CloseHandle(ctx.done);
        CloseConn(&c);

        const bool wasJoined = joinedEver || ctx.joined == 1;
        if (stopNow) {
            StatusSet(rt::ConnState::Disconnected, 0, 0, "종료");
            LogLine(L"실시간: 수신을 끝냅니다");
            break;
        }
        if (sessionChanged) {
            LogLine(L"실시간: %s — 새 로그인 정보로 다시 연결합니다", Utf8ToWide(endReason).c_str());
            failed = 0;
            continue;
        }
        if (!endReason.empty()) {
            lastDisconnectError = endReason;
            LogLine(L"실시간: 연결을 끊습니다 — %s", Utf8ToWide(endReason).c_str());
        } else if (!ctx.lastError.empty()) {
            lastDisconnectError = ctx.lastError;
            LogLine(L"실시간: 연결이 끊겼습니다 — %s", Utf8ToWide(ctx.lastError).c_str());
        } else {
            lastDisconnectError = "연결이 끊겼습니다";
        }
        {
            // 채널 응답 오류처럼 받는 스레드가 남긴 이유가 있으면 그것을 보여 준다.
            EnterCriticalSection(&g_lock);
            if (g_lastError.empty()) g_lastError = lastDisconnectError;
            else lastDisconnectError = g_lastError;
            g_connState = rt::ConnState::Disconnected;
            g_retryAtTickMs = 0;
            LeaveCriticalSection(&g_lock);
        }
        // 오래 붙어 있었다면 첫 재시도(2.5초)부터, 금방 끊겼으면 단계를 올린다.
        if (wasJoined && TickNow() - connStart >= 5000) {
            failed = 1;
        } else {
            failed += 1;
        }
    }
    return 0;
}

}  // namespace

namespace dc {

void RtPublishSession() {
    EnsureInit();
    EnterCriticalSection(&g_lock);
    g_sharedSession = g_app.session;
    LeaveCriticalSection(&g_lock);
    if (g_wakeEvent) SetEvent(g_wakeEvent);
}

void RtNoteOwnPush(const std::string& rowUpdatedAt) {
    EnsureInit();
    EnterCriticalSection(&g_lock);
    g_lastPushStamp = rowUpdatedAt;
    g_lastPushTickMs = TickNow();
    LeaveCriticalSection(&g_lock);
}

void RtStart() {
    EnsureInit();
    if (g_thread) return;
    g_stopRequested.store(false);
    ResetEvent(g_stopEvent);
    g_thread = CreateThread(nullptr, 0, WorkerProc, nullptr, 0, nullptr);
    if (!g_thread) {
        LogLine(L"실시간: 수신 스레드를 만들지 못했습니다 — 20초 주기 동기화로만 동작합니다");
    }
}

void RtStop() {
    if (!g_init) return;
    g_stopRequested.store(true);
    SetEvent(g_stopEvent);
    SetEvent(g_wakeEvent);
    if (g_thread) {
        const DWORD w = WaitForSingleObject(g_thread, 6000);
        if (w != WAIT_OBJECT_0) LogLine(L"실시간: 수신 스레드가 제때 끝나지 않았습니다");
        CloseHandle(g_thread);
        g_thread = nullptr;
    }
}

rt::StatusInfo RtGetStatus() {
    rt::StatusInfo out;
    if (!g_init) {
        out.nowTickMs = static_cast<long long>(GetTickCount64());
        return out;
    }
    EnterCriticalSection(&g_lock);
    out.state = g_connState;
    out.loggedIn = g_sharedSession.valid();
    out.supported = g_wsSupported;
    out.failedAttempts = g_failedAttempts;
    out.lastRecvTickMs = g_lastRecvTickMs;
    out.connectedTickMs = g_connectedTickMs;
    out.retryAtTickMs = g_retryAtTickMs;
    out.lastError = g_lastError;
    LeaveCriticalSection(&g_lock);
    out.nowTickMs = static_cast<long long>(GetTickCount64());
    return out;
}

std::string RtStatusText() {
    return rt::BuildStatusLine(RtGetStatus());
}

}  // namespace dc
