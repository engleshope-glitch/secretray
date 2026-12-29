// 일정 문서 보관 — document.json (UTF-8) 에 통째로 둔다.
//
//   · 문서는 secretary_state.data 와 **같은 모양**이다. 우리는 events 만 고치지만,
//     다른 영역(todos·memos·ledger·eventCategories …)도 그대로 들고 다니고 저장한다.
//     그래서 지금 UI 에 없어도 데이터는 보존되고, 나중에 할 일·메모 패널을 붙이면
//     g_app.doc["todos"] / ["memos"] 를 그대로 읽어 쓰면 된다.
//   · v1.0.10 이하의 cache.tsv(시작일·끝·제목·분류·시간·색)가 있으면 한 번 옮겨 온다.
#include "app.h"

#include <string>

namespace {

void EnsureDocShape() {
    if (!g_app.doc.isObject()) g_app.doc = dc::Json::Object();
    if (!g_app.doc.has("events") || !g_app.doc["events"].isArray()) {
        g_app.doc.set("events", dc::Json::Array());
    }
    if (!g_app.doc.has("eventCategories")) g_app.doc.set("eventCategories", dc::Json::Array());
    if (!g_app.doc.has("meta") || !g_app.doc["meta"].isObject()) {
        dc::Json meta = dc::Json::Object();
        meta.set("createdAt", dc::Json(dc::NowIso()));
        meta.set("updatedAt", dc::Json(dc::NowIso()));
        meta.set("domains", dc::Json::Object());
        g_app.doc.set("meta", meta);
    }
}

}  // namespace

namespace {

std::wstring ChangedEventsPath() { return JoinPath(LocalAppDataDir(), L"changed-events.txt"); }

}  // namespace

void EventChangesLoad() {
    g_app.changedEventIds.clear();
    std::string text;
    if (!ReadAllTextUtf8(ChangedEventsPath(), &text)) return;
    size_t pos = 0;
    while (pos < text.size() && g_app.changedEventIds.size() < 500) {
        size_t end = text.find('\n', pos);
        if (end == std::string::npos) end = text.size();
        std::string line = text.substr(pos, end - pos);
        pos = end + 1;
        while (!line.empty() && (line.back() == '\r' || line.back() == ' ')) line.pop_back();
        if (line.empty()) continue;
        bool dup = false;
        for (const auto& s : g_app.changedEventIds) {
            if (s == line) dup = true;
        }
        if (!dup) g_app.changedEventIds.push_back(line);
    }
    if (!g_app.changedEventIds.empty()) {
        LogLine(L"이 PC 에서 고친 일정 기록 %d건을 불러왔습니다(올릴 때 이 내용이 이깁니다)",
                static_cast<int>(g_app.changedEventIds.size()));
    }
}

void EventChangeNote(const std::string& id) {
    if (id.empty()) return;
    for (const auto& s : g_app.changedEventIds) {
        if (s == id) return;
    }
    if (g_app.changedEventIds.size() >= 500) g_app.changedEventIds.erase(g_app.changedEventIds.begin());
    g_app.changedEventIds.push_back(id);
    std::string text;
    for (const auto& s : g_app.changedEventIds) {
        text += s;
        text += '\n';
    }
    WriteAllTextUtf8(ChangedEventsPath(), text);
}

void EventChangesClear() {
    if (!g_app.changedEventIds.empty()) {
        LogLine(L"이 PC 에서 고친 일정 기록 %d건을 비웠습니다(서버와 맞았습니다)",
                static_cast<int>(g_app.changedEventIds.size()));
    }
    g_app.changedEventIds.clear();
    DeleteFileW(ChangedEventsPath().c_str());
}

bool StoreLoadDoc() {
    g_app.doc = dc::Json();
    std::string text;
    bool parsed = false;
    if (ReadAllTextUtf8(g_app.docPath, &text)) {
        bool ok = false;
        dc::Json j = dc::Json::Parse(text, &ok);
        if (ok && j.isObject()) {
            g_app.doc = j;
            parsed = true;
            LogLine(L"일정 문서를 읽었습니다: %s", g_app.docPath.c_str());
        } else {
            LogLine(L"일정 문서를 읽지 못했습니다(형식 오류) — 서버/캐시에서 다시 채웁니다");
        }
    }

    if (!parsed) {
        // v1.0.10 이하의 캐시를 한 번 옮긴다.
        std::string cache;
        if (ReadAllTextUtf8(g_app.cachePath, &cache) && !cache.empty()) {
            dc::Json migrated = dc::DocFromCacheTsv(cache, dc::NowIso());
            size_t n = migrated["events"].size();
            if (n > 0) {
                g_app.doc = migrated;
                g_app.docDirty = true;
                LogLine(L"예전 일정 캐시에서 %d건을 옮겼습니다", static_cast<int>(n));
            }
        }
        if (!g_app.doc.isObject()) {
            g_app.doc = dc::Json::Object();
            g_app.docDirty = false;
        }
    }

    EnsureDocShape();
    g_app.localStamp = dc::EventsStamp(g_app.doc);
    g_app.docLoaded = true;
    NativeRefreshEvents();
    size_t count = g_app.doc["events"].size();
    LogLine(L"일정 %d건 · 다른 영역: %s · 메모 %d건", static_cast<int>(count),
            g_app.doc.has("todos") || g_app.doc.has("memos") ? L"보존 중" : L"없음",
            static_cast<int>(dc::MemoItemsOf(g_app.doc).size()));
    // v1.0.23 — "그 일정이 왜 화면에 없나"를 로그만 보고 알 수 있게 문서 전체를 진단해 남긴다.
    const dc::DocDiag diag = dc::DiagnoseDoc(g_app.doc);
    LogLine(L"문서 진단: %s", Utf8ToWide(dc::DocDiagText(diag)).c_str());
    if (diag.tombstones > 0) {
        std::wstring ids;
        const dc::Json& tomb = g_app.doc["deletedEvents"];
        int shown = 0;
        for (const auto& t : tomb.items()) {
            if (!t.isObject()) continue;
            if (shown++ >= 12) break;
            if (!ids.empty()) ids += L", ";
            ids += Utf8ToWide(t["id"].asString());
        }
        LogLine(L"지운 표시(tombstone) %d건: %s%s", diag.tombstones, ids.c_str(),
                diag.tombstones > 12 ? L" …" : L"");
    }
    EventChangesLoad();
    return true;
}

bool StoreSaveDoc() {
    EnsureDocShape();
    std::string text = g_app.doc.dump();
    if (!WriteAllTextUtf8(g_app.docPath, text)) {
        LogLine(L"일정 문서를 저장하지 못했습니다: %s", g_app.docPath.c_str());
        return false;
    }
    return true;
}

void StoreTouchLocal() {
    std::string now = dc::NowIso();
    dc::TouchEvents(&g_app.doc, now);
    g_app.localStamp = now;
    g_app.docDirty = true;
}

void StoreApplyRemote(const dc::Json& remote, bool dropped) {
    if (!remote.isObject()) return;
    int droppedCount = dc::AdoptRemoteDoc(&g_app.doc, remote);
    if (dropped && droppedCount == 0) droppedCount = 1;
    EnsureDocShape();
    g_app.localStamp = dc::EventsStamp(g_app.doc);
    g_app.docDirty = false;
    g_app.todoDirty = false;
    g_app.memoDirty = false;
    EventChangesClear();   // 서버 문서를 받았으니 '이 PC 에서 고친 id' 기록은 끝났다
    StoreSaveDoc();
    NativeRefreshEvents();
    LogLine(L"서버 문서를 받았습니다: 일정 %d건 · 할 일 %d건 · 메모 %d건%s",
            static_cast<int>(g_app.doc["events"].size()),
            static_cast<int>(g_app.doc["todos"].size()),
            static_cast<int>(dc::MemoItemsOf(g_app.doc).size()),
            droppedCount > 0 ? L" (지운 일정이 되살아나지 않게 걸러 냄)" : L"");
    const dc::DocDiag diag = dc::DiagnoseDoc(g_app.doc);
    LogLine(L"서버 문서 진단: %s", Utf8ToWide(dc::DocDiagText(diag)).c_str());
}
