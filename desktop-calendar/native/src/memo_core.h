// 메모(memos) 영역 — Win32 비의존 순수 계산 (v1.0.42)
//
//   문서 모양은 **일정수첩(웹) v1.14+ · 메모관리(폰) v1.0.7+ 와 같다**.
//
//     memos: [ { "id":"mm_…", "text":"제목\n본문", "title":"제목", "body":"본문",
//                "color":"yellow", "kind":"work", "pinned":false,
//                "createdAt":"2026-12-29T01:00:00.000Z", "updatedAt":"2026-12-29T01:00:00.000Z" }, … ]
//     memoTrash: [ { …메모와 같은 모양…, "deletedAt":"2026-12-29T02:00:00.000Z" }, … ]
//     memoKinds: [ { "id":"k_…", "name":"…", "color":"…", … }, … ]   (맞춤 분류 — id 로 합친다)
//
//   · `text` 는 **항상** 쓴다(제목 + 줄바꿈 + 본문, 합계 300자 — 웹·구버전이 읽는 한 덩어리 본문).
//   · 제목이 있을 때만 `title`·`body` 를 덧붙인다 — 제목 없이 적은 메모는 예전과 같은 모양이다.
//   · 분류(kind)·색(color)·kindName 과 **모르는 필드**는 지우지 않고 그대로 둔다.
//   · 보관함(memoTrash)은 memos 와 **같은 영역**(meta.domains.memos)이다. 새 영역 시각을 만들지 않는다.
//   · 보관함은 목록과 겹치지 않는다(목록에 있는 id 는 보관함에서 뺀다).
//   · 이 파일은 `memos`·`memoTrash` 만 만진다. events·todos·ledger·settings 등은 손대지 않는다.
#pragma once

#include <algorithm>
#include <cstdio>
#include <ctime>
#include <string>
#include <vector>

#include "core.h"
#include "json.h"

namespace dc {

constexpr size_t kMemoMax = 300;        // 일정수첩 SECRETARY.LIMITS.memos · 메모관리 Memos.MAX_COUNT
constexpr size_t kMemoTextMax = 300;    // 한 덩어리 text 최대 글자(UTF-8 코드포인트)
constexpr size_t kMemoTitleMax = 60;    // 제목 최대 글자
constexpr size_t kMemoTrashMax = 300;

inline const char* const kMemoTrashKey = "memoTrash";

// ── UTF-8 글자 수 세기·자르기 ────────────────────────────
inline size_t MemoCharCount(const std::string& s) {
    size_t n = 0;
    for (unsigned char c : s) {
        if ((c & 0xC0) != 0x80) n++;
    }
    return n;
}

inline size_t MemoByteCut(const std::string& s, size_t maxChars) {
    size_t n = 0;
    for (size_t i = 0; i < s.size(); i++) {
        const unsigned char c = static_cast<unsigned char>(s[i]);
        if ((c & 0xC0) != 0x80) {
            if (n == maxChars) return i;
            n++;
        }
    }
    return s.size();
}

inline std::string MemoTruncateChars(const std::string& s, size_t maxChars) {
    const size_t cut = MemoByteCut(s, maxChars);
    return cut >= s.size() ? s : s.substr(0, cut);
}

inline std::string MemoTrimWs(const std::string& s) {
    size_t a = 0, b = s.size();
    auto isWs = [](unsigned char c) { return c == ' ' || c == '\t' || c == '\n' || c == '\r'; };
    while (a < b && isWs(static_cast<unsigned char>(s[a]))) a++;
    while (b > a && isWs(static_cast<unsigned char>(s[b - 1]))) b--;
    return s.substr(a, b - a);
}

// 본문 정리 — 일정수첩 `sClean(raw, max)` 과 같은 규칙.
inline std::string CleanMemoText(const std::string& raw, size_t maxChars = 0) {
    std::string s;
    s.reserve(raw.size());
    for (size_t i = 0; i < raw.size(); i++) {
        const unsigned char c = static_cast<unsigned char>(raw[i]);
        if (c == '\r') {
            if (i + 1 < raw.size() && raw[i + 1] == '\n') continue;   // CRLF → LF (다음 LF 가 남는다)
            s.push_back('\n');
            continue;
        }
        if (c < 0x20 && c != '\n' && c != '\t') continue;
        if (c == 0x7F) continue;
        s.push_back(static_cast<char>(c));
    }
    std::string t;
    t.reserve(s.size());
    size_t lineStart = 0;
    for (size_t i = 0; i <= s.size(); i++) {
        if (i == s.size() || s[i] == '\n') {
            size_t end = i;
            while (end > lineStart && (s[end - 1] == ' ' || s[end - 1] == '\t')) end--;
            t.append(s, lineStart, end - lineStart);
            if (i < s.size()) t.push_back('\n');
            lineStart = i + 1;
        }
    }
    t = MemoTrimWs(t);
    if (maxChars > 0) t = MemoTruncateChars(t, maxChars);
    return t;
}

// 제목 정리 — 한 줄로 누르고(줄바꿈·연속 공백은 한 칸), 60자까지(일정수첩 sCleanMemoTitle).
inline std::string CleanMemoTitle(const std::string& raw) {
    const std::string cleaned = CleanMemoText(raw, 0);
    std::string one;
    one.reserve(cleaned.size());
    bool inWs = false;
    for (char ch : cleaned) {
        const unsigned char c = static_cast<unsigned char>(ch);
        if (c == ' ' || c == '\t' || c == '\n') {
            inWs = true;
            continue;
        }
        if (inWs && !one.empty()) one.push_back(' ');
        inWs = false;
        one.push_back(ch);
    }
    one = MemoTrimWs(one);
    if (MemoCharCount(one) > kMemoTitleMax) one = MemoTrimWs(MemoTruncateChars(one, kMemoTitleMax));
    return one;
}

inline size_t MemoBodyLimitForTitle(const std::string& title) {
    const std::string t = CleanMemoTitle(title);
    const size_t tc = MemoCharCount(t);
    if (tc == 0) return kMemoTextMax;
    if (tc + 1 >= kMemoTextMax) return 0;
    return kMemoTextMax - tc - 1;
}

// 웹·구버전이 읽는 한 덩어리 본문 — 제목이 있으면 `제목\n본문`, 합계 300자 이하.
inline std::string ComposeMemoText(const std::string& title, const std::string& body) {
    const std::string t = CleanMemoTitle(title);
    std::string b = CleanMemoText(body, 0);
    if (t.empty()) return MemoTruncateChars(b, kMemoTextMax);
    if (b.empty()) return t;
    const size_t room = MemoBodyLimitForTitle(t);
    if (room == 0) return t;
    b = MemoTruncateChars(b, room);
    return t + "\n" + b;
}

struct MemoFields {
    std::string title;
    std::string body;
    std::string text;
};

// 사용자가 적은 제목·본문을 저장 모양으로 정리한다. 둘 다 비면 false.
inline bool NormalizeMemoFields(const std::string& rawTitle, const std::string& rawBody, MemoFields* out) {
    const std::string t = CleanMemoTitle(rawTitle);
    std::string b = CleanMemoText(rawBody, 0);
    if (t.empty() && b.empty()) return false;
    if (!t.empty()) {
        const size_t room = MemoBodyLimitForTitle(t);
        if (MemoCharCount(b) > room) b = MemoTrimWs(MemoTruncateChars(b, room));
    } else {
        b = MemoTruncateChars(b, kMemoTextMax);
    }
    if (out) {
        out->title = t;
        out->body = b;
        out->text = ComposeMemoText(t, b);
    }
    return true;
}

// 문서에서 읽은 title·body·text 를 하나의 제목·본문으로 맞춘다(일정수첩 sResolveMemoFields·메모관리 resolve).
inline bool ResolveMemoFields(const std::string& rawTitle, const std::string& rawBody,
                              const std::string& rawText, MemoFields* out) {
    const std::string t = CleanMemoTitle(rawTitle);
    const std::string b = CleanMemoText(rawBody, 0);
    const std::string raw = CleanMemoText(rawText, 0);
    if (raw.empty()) return NormalizeMemoFields(t, b, out);
    if (t.empty() && b.empty()) return NormalizeMemoFields("", raw, out);
    const std::string composed = ComposeMemoText(t, b);
    const bool same = raw == composed ||
                      (MemoCharCount(raw) >= kMemoTextMax && composed.rfind(raw, 0) == 0);
    if (same) return NormalizeMemoFields(t, b, out);
    if (!t.empty() && raw.rfind(t, 0) == 0) {
        std::string rest = raw.substr(t.size());
        if (!rest.empty() && rest[0] == '\n') rest.erase(0, 1);
        return NormalizeMemoFields(t, rest, out);
    }
    return NormalizeMemoFields("", raw, out);
}

// ── 메모 한 건 ─────────────────────────────────────────
struct MemoItem {
    std::string id;
    std::string title;
    std::string body;
    std::string text;
    std::string kind;      // 기본 work / personal / k_…
    std::string kindName;
    std::string color;     // 24색 이름 또는 lavender
    bool pinned = false;
    std::string createdAt;
    std::string updatedAt;

    std::string displayTitle() const {
        if (!title.empty()) return title;
        const std::string b = CleanMemoText(body.empty() ? text : body, 0);
        size_t pos = 0;
        while (pos <= b.size()) {
            size_t nl = b.find('\n', pos);
            if (nl == std::string::npos) nl = b.size();
            const std::string line = MemoTrimWs(b.substr(pos, nl - pos));
            if (!line.empty()) return line;
            if (nl >= b.size()) break;
            pos = nl + 1;
        }
        return "";
    }

    std::string summary() const {
        if (!title.empty()) {
            if (!body.empty()) return CleanMemoText(body, 0);
            const std::string raw = CleanMemoText(text, 0);
            if (raw.rfind(title, 0) == 0) {
                std::string rest = raw.substr(title.size());
                if (!rest.empty() && rest[0] == '\n') rest.erase(0, 1);
                return rest;
            }
            return raw;
        }
        const std::string b = CleanMemoText(text.empty() ? body : text, 0);
        if (b.empty()) return "";
        const size_t nl = b.find('\n');
        if (nl == std::string::npos) return "";
        return MemoTrimWs(b.substr(nl + 1));
    }
};

// 저장 문서의 한 원소 → MemoItem. 잘못된 원소(제목·본문 모두 빔)는 false.
inline bool MemoFromJson(const Json& obj, MemoItem* out) {
    if (!obj.isObject()) return false;
    const std::string id = obj["id"].asString();
    if (id.empty()) return false;
    const std::string bodyRaw = obj.has("body") ? obj["body"].asString()
                                                : (obj.has("content") ? obj["content"].asString() : "");
    MemoFields f;
    if (!ResolveMemoFields(obj["title"].asString(), bodyRaw, obj["text"].asString(), &f)) return false;
    if (!out) return true;
    out->id = id;
    out->title = f.title;
    out->body = f.body;
    out->text = f.text;
    out->kind = obj["kind"].asString();
    if (out->kind.empty()) out->kind = "work";
    out->kindName = obj["kindName"].asString();
    out->color = obj["color"].asString();
    if (out->color.empty()) out->color = "yellow";
    out->pinned = obj["pinned"].asBool();
    out->createdAt = obj["createdAt"].asString();
    if (out->createdAt.empty()) out->createdAt = obj["updatedAt"].asString();
    out->updatedAt = obj["updatedAt"].asString();
    if (out->updatedAt.empty()) out->updatedAt = out->createdAt;
    return true;
}

inline bool MemoSortLess(const MemoItem& a, const MemoItem& b) {
    if (a.pinned != b.pinned) return a.pinned;
    if (a.createdAt != b.createdAt) return a.createdAt > b.createdAt;
    return a.id > b.id;
}

// 문서의 memos[] → 정렬된 목록(고정 먼저 · 최근 만든 것 위 · id 내림차순). 중복 id 는 처음 것만.
inline std::vector<MemoItem> MemoItemsOf(const Json& doc) {
    std::vector<MemoItem> out;
    const Json& arr = doc["memos"];
    if (!arr.isArray()) return out;
    std::vector<std::string> seen;
    for (const auto& o : arr.items()) {
        if (out.size() >= kMemoMax) break;
        MemoItem m;
        if (!MemoFromJson(o, &m)) continue;
        if (std::find(seen.begin(), seen.end(), m.id) != seen.end()) continue;
        seen.push_back(m.id);
        out.push_back(m);
    }
    std::stable_sort(out.begin(), out.end(), MemoSortLess);
    return out;
}

inline bool HasMemos(const Json& doc) {
    const Json& arr = doc["memos"];
    if (!arr.isArray()) return false;
    for (const auto& o : arr.items()) {
        if (MemoFromJson(o, nullptr)) return true;
    }
    return false;
}

// ── 영역 시각(누가 더 최근인가) ─────────────────────────
inline std::string MemosStamp(const Json& doc) {
    const Json& meta = doc["meta"];
    if (meta.isObject()) {
        const Json& domains = meta["domains"];
        if (domains.isObject()) {
            const std::string s = domains["memos"].asString();
            if (!s.empty()) return s;
        }
        const std::string u = meta["updatedAt"].asString();
        if (!u.empty()) return u;
    }
    return "";
}

inline void TouchMemos(Json* doc, const std::string& stamp) {
    if (!doc) return;
    Json& meta = (*doc)["meta"];
    if (!meta.isObject()) meta = Json::Object();
    const std::string prev = meta["updatedAt"].asString();
    if (StampCompare(stamp, prev) > 0) meta.set("updatedAt", Json(stamp));
    Json& domains = meta["domains"];
    if (!domains.isObject()) domains = Json::Object();
    domains.set("memos", Json(stamp));
}

// ── 추가 · 수정 · 고정 · 삭제 · 복구 ───────────────────
struct MemoInput {
    std::string title;
    std::string body;
    bool pinned = false;
};

// 웹 `sUid('mm')` 와 같은 모양: mm_ + base36 시각 + 일련번호 + 임의 3글자.
inline std::string NewMemoId() {
    static unsigned counter = 0;
    const long long ms = static_cast<long long>(std::time(nullptr)) * 1000LL + 137;
    unsigned long long x = static_cast<unsigned long long>(ms) * 2654435761ull +
                           (++counter) * 40503ull + 1013904223ull;
    auto base36 = [](unsigned long long v, char* out, int* len) {
        char tmp[32];
        int n = 0;
        do {
            const int d = static_cast<int>(v % 36);
            tmp[n++] = static_cast<char>(d < 10 ? '0' + d : 'a' + (d - 10));
            v /= 36;
        } while (v > 0 && n < 31);
        for (int i = 0; i < n; i++) out[i] = tmp[n - 1 - i];
        *len = n;
    };
    char t[32], seq[32], rnd[32];
    int tl = 0, sl = 0, rl = 0;
    base36(static_cast<unsigned long long>(ms), t, &tl);
    base36(counter, seq, &sl);
    base36((x >> 7) % (36ull * 36ull * 36ull), rnd, &rl);
    std::string id = "mm_";
    id.append(t, static_cast<size_t>(tl));
    id.append(seq, static_cast<size_t>(sl));
    while (rl < 3) rnd[rl++] = '0';
    id.append(rnd + (rl - 3), 3);
    return id;
}

inline Json* FindMemo(Json* doc, const std::string& id) {
    if (!doc || id.empty()) return nullptr;
    Json* list = doc->find("memos");
    if (!list || !list->isArray()) return nullptr;
    for (auto& m : list->itemsMutable()) {
        if (m.isObject() && m["id"].asString() == id) return &m;
    }
    return nullptr;
}

// 저장 문서 모양의 메모 한 건(키 순서는 웹·폰과 같게).
inline Json MemoToJson(const std::string& id, const MemoFields& f, bool pinned,
                       const std::string& nowIso) {
    Json item = Json::Object();
    item.set("id", Json(id));
    item.set("text", Json(f.text));
    if (!f.title.empty()) {
        item.set("title", Json(f.title));
        item.set("body", Json(f.body));
    }
    item.set("color", Json("yellow"));
    item.set("kind", Json("work"));
    item.set("pinned", Json(pinned));
    item.set("createdAt", Json(nowIso));
    item.set("updatedAt", Json(nowIso));
    return item;
}

inline bool AddMemoToDoc(Json* doc, const MemoInput& in, const std::string& nowIso,
                         std::string* error = nullptr) {
    if (!doc) return false;
    MemoFields f;
    if (!NormalizeMemoFields(in.title, in.body, &f)) {
        if (error) *error = "메모 내용을 적어 주세요";
        return false;
    }
    Json& list = (*doc)["memos"];
    if (!list.isArray()) list = Json::Array();
    if (list.size() >= kMemoMax) {
        if (error) *error = "메모가 너무 많습니다 (최대 300개)";
        return false;
    }
    Json item = MemoToJson(NewMemoId(), f, in.pinned, nowIso);
    list.push(item);
    TouchMemos(doc, nowIso);
    return true;
}

// 아는 필드만 바꾸고 모르는 필드(color·kind·kindName·다른 앱이 더한 값)는 그대로 둔다.
inline bool UpdateMemoInDoc(Json* doc, const std::string& id, const MemoInput& in,
                            const std::string& nowIso, std::string* error = nullptr) {
    Json* item = FindMemo(doc, id);
    if (!item) {
        if (error) *error = "메모를 찾지 못했습니다";
        return false;
    }
    MemoFields f;
    if (!NormalizeMemoFields(in.title, in.body, &f)) {
        if (error) *error = "메모 내용을 적어 주세요";
        return false;
    }
    item->set("text", Json(f.text));
    if (!f.title.empty()) {
        item->set("title", Json(f.title));
        item->set("body", Json(f.body));
    } else {
        item->remove("title");
        item->remove("body");
    }
    item->set("pinned", Json(in.pinned));
    item->set("updatedAt", Json(nowIso));
    TouchMemos(doc, nowIso);
    return true;
}

inline bool ToggleMemoPinned(Json* doc, const std::string& id, const std::string& nowIso) {
    Json* item = FindMemo(doc, id);
    if (!item) return false;
    item->set("pinned", Json(!(*item)["pinned"].asBool()));
    item->set("updatedAt", Json(nowIso));
    TouchMemos(doc, nowIso);
    return true;
}

// ── 보관함(memoTrash) ─────────────────────────────────
inline std::vector<Json> MemoTrashSorted(std::vector<Json> list) {
    std::stable_sort(list.begin(), list.end(), [](const Json& a, const Json& b) {
        const int c = StampCompare(a["deletedAt"].asString(), b["deletedAt"].asString());
        if (c != 0) return c > 0;
        return a["id"].asString() > b["id"].asString();
    });
    return list;
}

inline std::vector<std::string> MemoLiveIdsOf(const Json& doc) {
    std::vector<std::string> out;
    const Json& list = doc["memos"];
    if (list.isArray()) {
        for (const auto& m : list.items()) {
            if (!m.isObject()) continue;
            const std::string id = m["id"].asString();
            if (!id.empty()) out.push_back(id);
        }
    }
    return out;
}

// 문서의 보관함 목록(최근에 지운 것 먼저) — 잘못된 원소·중복 id·목록에 있는 id 는 건너뛴다.
inline std::vector<Json> MemoTrashEntriesOf(const Json& doc) {
    std::vector<Json> out;
    std::vector<std::string> seen;
    const std::vector<std::string> live = MemoLiveIdsOf(doc);
    const Json& arr = doc[kMemoTrashKey];
    if (arr.isArray()) {
        for (const auto& e : arr.items()) {
            if (out.size() >= kMemoTrashMax) break;
            if (!MemoFromJson(e, nullptr)) continue;
            const std::string id = e["id"].asString();
            if (std::find(live.begin(), live.end(), id) != live.end()) continue;
            if (std::find(seen.begin(), seen.end(), id) != seen.end()) continue;
            seen.push_back(id);
            out.push_back(e);
        }
    }
    return MemoTrashSorted(out);
}

inline void WriteMemoTrash(Json* doc, const std::vector<Json>& entries) {
    if (!doc) return;
    const std::vector<Json> sorted = MemoTrashSorted(entries);
    Json arr = Json::Array();
    for (size_t i = 0; i < sorted.size() && i < kMemoTrashMax; i++) arr.push(sorted[i]);
    doc->set(kMemoTrashKey, arr);
}

inline int MemoTrashCount(const Json& doc) {
    return static_cast<int>(MemoTrashEntriesOf(doc).size());
}

inline bool HasMemoTrash(const Json& doc) { return !MemoTrashEntriesOf(doc).empty(); }

// 보관함으로 옮긴다 — memos[] 에서 빼고 deletedAt 을 붙여 memoTrash[] 에 넣는다(모르는 필드 그대로).
inline bool MoveMemoToTrash(Json* doc, const std::string& id, const std::string& nowIso) {
    if (!doc || id.empty()) return false;
    Json* list = doc->find("memos");
    if (!list || !list->isArray()) return false;
    Json kept = Json::Array();
    bool removed = false;
    Json moved;
    for (const auto& m : list->items()) {
        if (m.isObject() && m["id"].asString() == id) {
            if (!removed) moved = m;
            removed = true;
            continue;
        }
        kept.push(m);
    }
    if (!removed) return false;
    doc->set("memos", kept);
    Json entry = moved;
    entry.set("deletedAt", Json(nowIso));
    std::vector<Json> next;
    for (const auto& e : MemoTrashEntriesOf(*doc)) {
        if (e["id"].asString() != id) next.push_back(e);
    }
    next.push_back(entry);
    WriteMemoTrash(doc, next);
    TouchMemos(doc, nowIso);
    return true;
}

// 보관함에서 목록으로 되살린다 — 목록이 가득 차면 false.
//   updatedAt 을 되살린 시각으로 올린다 — 다른 기기에 남은 옛 tombstone(deletedAt) 이 다시 지우지 않게.
inline bool RestoreMemoFromTrash(Json* doc, const std::string& id, const std::string& nowIso) {
    if (!doc || id.empty()) return false;
    const std::vector<Json> trash = MemoTrashEntriesOf(*doc);
    bool found = false;
    Json entry;
    std::vector<Json> rest;
    for (const auto& e : trash) {
        if (!found && e["id"].asString() == id) {
            found = true;
            entry = e;
        } else {
            rest.push_back(e);
        }
    }
    if (!found) return false;
    std::vector<MemoItem> live = MemoItemsOf(*doc);
    if (live.size() >= kMemoMax) return false;
    Json item = entry;
    item.remove("deletedAt");
    item.set("updatedAt", Json(nowIso));
    Json next = Json::Array();
    next.push(item);
    const Json& memos = (*doc)["memos"];
    if (memos.isArray()) {
        for (const auto& m : memos.items()) next.push(m);
    }
    doc->set("memos", next);
    WriteMemoTrash(doc, rest);
    TouchMemos(doc, nowIso);
    return true;
}

inline bool PurgeMemoFromTrash(Json* doc, const std::string& id, const std::string& nowIso) {
    if (!doc || id.empty()) return false;
    const std::vector<Json> trash = MemoTrashEntriesOf(*doc);
    bool removed = false;
    std::vector<Json> rest;
    for (const auto& e : trash) {
        if (e["id"].asString() == id) {
            removed = true;
            continue;
        }
        rest.push_back(e);
    }
    if (!removed) return false;
    WriteMemoTrash(doc, rest);
    TouchMemos(doc, nowIso);
    return true;
}

inline int PurgeAllMemoTrash(Json* doc, const std::string& nowIso) {
    if (!doc) return 0;
    const int n = MemoTrashCount(*doc);
    if (n == 0) return 0;
    WriteMemoTrash(doc, std::vector<Json>());
    TouchMemos(doc, nowIso);
    return n;
}

// 내려받을 때(원격이 키를 갖고 있으면 원격 보관함을 따른다). 원격에 키가 없으면 이 PC 보관함을 살린다.
inline void AdoptMemoTrashFromRemote(Json* local, const Json& remote) {
    if (!local || !remote.isObject()) return;
    if (remote.has(kMemoTrashKey) && remote[kMemoTrashKey].isArray()) {
        local->set(kMemoTrashKey, remote[kMemoTrashKey]);
        return;
    }
    if (local->has(kMemoTrashKey)) WriteMemoTrash(local, MemoTrashEntriesOf(*local));
}

// 올릴 때 — 목록에 있는 id 를 뺀 보관함 배열.
inline Json MemoTrashArrayFrom(const Json& doc) {
    Json arr = Json::Array();
    for (const auto& e : MemoTrashEntriesOf(doc)) arr.push(e);
    return arr;
}

}  // namespace dc
