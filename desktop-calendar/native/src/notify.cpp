// v1.0.38 — Windows 알림(일정·할 일) — 트레이 풍선(Shell_NotifyIconW NIF_INFO)
//
//   · 판정은 notify_core.h(순수 계산 · Linux 시험). 여기는 파일 저장과 풍선 표시만 맡는다.
//   · 울린 알림 키(todoTrash 와 무관 — 알림 기록)는 `%LOCALAPPDATA%\DesktopCalendar\notified.json` 에
//     남겨 앱을 껐다 켜도 같은 알림이 두 번 울리지 않게 한다(14일 · 최대 500건 보관).
//   · DC_TIMER_NOTIFY(20초)마다 NotifyCheckNow() 가 돈다. 늦게라도 잡아 주는 창은 10분(notify_core).
//   · 알림 문구는 일정수첩 웹 v1.18·일정관리 v1.2.1·할일관리 v1.0.17 이 읽는 같은 필드를 따른다.
#include "app.h"

#include "notify_core.h"

#include <cstdio>

namespace {

std::vector<notify::NotifiedEntry> g_notified;
bool g_loaded = false;

std::wstring NotifiedPath() { return JoinPath(g_app.dataDir, L"notified.json"); }

void Save();

long long NowWallMs() {
    SYSTEMTIME st;
    GetLocalTime(&st);
    return notify::WallMs(st.wYear, st.wMonth, st.wDay, st.wHour, st.wMinute, st.wSecond, st.wMilliseconds);
}

void Load() {
    g_notified.clear();
    g_loaded = true;
    std::string text;
    if (!ReadAllTextUtf8(NotifiedPath(), &text) || text.empty()) return;
    bool ok = false;
    const dc::Json j = dc::Json::Parse(text, &ok);
    if (!ok || !j.isArray()) return;
    for (const auto& item : j.items()) {
        if (!item.isObject()) continue;
        const std::string key = item["key"].asString();
        if (key.empty()) continue;
        notify::NotifiedEntry e;
        e.key = key;
        e.firedAtMs = item["at"].asInt(0);
        g_notified.push_back(e);
    }
    size_t before = g_notified.size();
    g_notified = notify::PruneNotified(g_notified, NowWallMs());
    if (g_notified.size() != before) Save();
}

void Save() {
    dc::Json arr = dc::Json::Array();
    for (const auto& e : g_notified) {
        dc::Json o = dc::Json::Object();
        o.set("key", dc::Json(e.key));
        o.set("at", dc::Json(e.firedAtMs));
        arr.push(o);
    }
    WriteAllTextUtf8(NotifiedPath(), arr.dump());
}

}  // namespace

void NotifyInit() {
    Load();
    LogLine(L"알림: 중복 방지 기록 %d건을 불러왔습니다", static_cast<int>(g_notified.size()));
}

void NotifyCheckNow() {
    if (!g_loaded) Load();
    if (!g_app.doc.isObject() || g_app.exiting) return;
    const long long now = NowWallMs();
    const std::vector<std::string> keys = notify::NotifiedKeysOf(g_notified);
    const std::vector<notify::ReminderHit> hits = notify::DueReminders(g_app.doc, now, keys);
    if (hits.empty()) return;
    for (const auto& h : hits) {
        const std::wstring title = Utf8ToWide(h.title);
        const std::wstring body = Utf8ToWide(h.body);
        BalloonNotify(title.c_str(), body.c_str());
        LogLine(L"알림: %s — %s", title.c_str(), body.c_str());
        notify::NotifiedEntry e;
        e.key = h.key;
        e.firedAtMs = now;
        g_notified.push_back(e);
    }
    g_notified = notify::PruneNotified(g_notified, now);
    Save();
}
