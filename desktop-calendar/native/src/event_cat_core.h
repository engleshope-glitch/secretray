// 일정 분류(eventCategories) 관리 — Win32 비의존 순수 계산 (v1.0.16)
//
//   일정수첩(웹) v1.21 · 일정관리 v1.2.4 와 **같은 문서 모양·같은 규칙**을 쓴다.
//
//     eventCategories: [ { "id":"work", "name":"업무", "color":"blue",
//                          "createdAt":"…", "updatedAt":"…", "deleted":false,
//                          "priority":"top"|"normal"|"bottom"|"bottomFixed" }, … ]
//
//   v1.0.28 — **달력 표시 우선순위**(priority). 날짜 칸에 여러 분류의 일정이 겹칠 때
//     제일 위(top) → 기본(normal) → 제일 아래(bottom) 순으로 위쪽에 놓는다.
//     · 이 키가 없는 예전 문서(폰 일정수첩·일정관리·이 앱의 지난 판이 쓴 것)는 **기본**으로 읽는다.
//     · 다른 앱이 이 키를 모르더라도 분류 객체를 통째로 다루므로 값이 사라지지 않고,
//       혹시 빠진 채로 올라와도 병합에서 한쪽에 있던 값을 살린다(sync_core.h).
//   v1.0.30 — **하단고정**(bottomFixed)을 네 번째 값으로 더한다. 그 분류의 일정은 날짜 칸의
//     **맨 아래(바닥)** 에 붙여 그린다 — 그날 다른 일정이 몇 개든 자리가 움직이지 않는다
//     (view_core.h 의 `하단 밴드`). 다른 값과 달리 위 밴드의 정렬에 끼지 않는다.
//
//   · id 는 동기화의 열쇠 — 만든 뒤 바꾸지 않는다(이름·색만 고친다).
//   · 기본 세 분류(work·personal·anniversary)는 **지울 수 없다**(다른 앱·위젯·구글 동기화가 쓴다).
//     이름·색은 바꿀 수 있다.
//   · 화면 순서는 **기본 세 분류가 먼저(고정 순서), 그다음 맞춤 분류(배열 순서)** — 웹과 같다.
//   · 지운 분류는 목록에서 빼지 않고 `deleted:true`(tombstone)로 남긴다 — 다른 기기의 예전 목록이
//     되살리지 않게. 그 분류의 일정은 지우지 않고 `personal`(없으면 work)로 옮긴다.
#pragma once

#include <algorithm>
#include <cstdio>
#include <ctime>
#include <string>
#include <vector>

#include "json.h"
#include "palette_core.h"

namespace dc {

inline bool IsBuiltInEventKind(const std::string& id) {
    return id == "work" || id == "personal" || id == "anniversary";
}

inline std::string DefaultEventCatName(const std::string& id) {
    if (id == "work") return "업무";
    if (id == "personal") return "개인";
    if (id == "anniversary") return "기념일";
    return id;
}

inline std::string DefaultEventCatColor(const std::string& id) {
    if (id == "work") return "blue";
    if (id == "personal") return "green";
    if (id == "anniversary") return "rose";
    return "violet";
}

// ── v1.0.28: 분류별 달력 표시 우선순위 ───────────────────────
//   값은 작을수록 위. 같은 값이면 지난 판의 정렬 규칙(시작일 → 종일/다일 → 끝일 → 시각 → 제목).
inline constexpr int EventPriorityTop = 0;         // 제일 위
inline constexpr int EventPriorityNormal = 1;      // 기본 (키가 없을 때의 값)
inline constexpr int EventPriorityBottom = 2;      // 제일 아래
inline constexpr int EventPriorityBottomFixed = 3;  // 하단고정 (v1.0.30 — 칸 바닥에 붙인다)
inline constexpr int EventPriorityCount = 4;
inline constexpr int EventPriorityKeep = -1;    // 이름·색만 고칠 때 — 우선순위는 그대로

inline bool ValidEventPriority(int p) { return p >= 0 && p < EventPriorityCount; }

inline std::string EventPriorityKey(int p) {
    if (p == EventPriorityTop) return "top";
    if (p == EventPriorityBottom) return "bottom";
    if (p == EventPriorityBottomFixed) return "bottomFixed";   // v1.0.30
    return "normal";
}

// 저장된 값 읽기 — "top"·"bottom"·"bottomFixed" 만 알아본다. 없음·모르는 값·다른 앱의 표기는 **기본**.
inline int EventPriorityFromKey(const std::string& raw) {
    if (raw == "top") return EventPriorityTop;
    if (raw == "bottom") return EventPriorityBottom;
    if (raw == "bottomFixed") return EventPriorityBottomFixed;   // v1.0.30
    return EventPriorityNormal;
}

inline const wchar_t* EventPriorityLabel(int p) {
    if (p == EventPriorityTop) return L"제일 위";
    if (p == EventPriorityBottom) return L"제일 아래";
    if (p == EventPriorityBottomFixed) return L"하단고정";   // v1.0.30
    return L"기본";
}

// v1.0.30 — 이 값이면 날짜 칸의 **바닥 밴드**에 그린다(위 밴드 정렬에는 끼지 않는다).
inline bool EventPriorityIsBottomFixed(int p) { return p == EventPriorityBottomFixed; }

struct EventCat {
    std::string id;
    std::string name;
    std::string color;   // 팔레트 이름 — palette_core.h 의 24색(blue·green·…·gray)
    bool builtIn = false;
    int priority = EventPriorityNormal;   // v1.0.28 — 달력 표시 위치
};

// 보이는 분류 — 기본 세 분류 앞(고정 순서), 그다음 맞춤 분류(배열 순서). 삭제 표시는 뺀다.
inline std::vector<EventCat> EventCatsAlive(const Json& doc) {
    std::vector<EventCat> out;
    struct Stored {
        std::string id;
        std::string name;
        std::string color;
        std::string priority;   // v1.0.28 — 없으면 기본
        bool deleted = false;
    };
    std::vector<Stored> stored;
    const Json& list = doc["eventCategories"];
    if (list.isArray()) {
        for (const auto& c : list.items()) {
            if (!c.isObject()) continue;
            Stored s;
            s.id = c["id"].asString();
            s.name = c["name"].asString();
            s.color = c["color"].asString();
            s.priority = c["priority"].asString();   // v1.0.28
            s.deleted = c["deleted"].asBool();
            if (s.id.empty()) continue;
            bool dup = false;
            for (const auto& prev : stored) {
                if (prev.id == s.id) dup = true;
            }
            if (dup) continue;
            stored.push_back(s);
        }
    }
    auto storedOf = [&](const std::string& id) -> const Stored* {
        for (const auto& s : stored) {
            if (s.id == id) return &s;
        }
        return nullptr;
    };
    auto dead = [&](const std::string& id) {
        const Stored* s = storedOf(id);
        return s && s->deleted;
    };

    static const char* kDef[3] = {"work", "personal", "anniversary"};
    for (int i = 0; i < 3; i++) {
        const std::string id = kDef[i];
        if (dead(id)) continue;
        EventCat c;
        c.id = id;
        c.name = DefaultEventCatName(id);
        c.color = DefaultEventCatColor(id);
        c.builtIn = true;
        if (const Stored* s = storedOf(id)) {
            if (!s->name.empty()) c.name = s->name;
            if (!s->color.empty()) c.color = s->color;
            c.priority = EventPriorityFromKey(s->priority);   // v1.0.28
        }
        out.push_back(c);
    }
    for (const auto& s : stored) {
        if (s.deleted) continue;
        if (IsBuiltInEventKind(s.id)) continue;
        EventCat c;
        c.id = s.id;
        c.name = s.name.empty() ? s.id : s.name;
        c.color = s.color.empty() ? "violet" : s.color;
        c.priority = EventPriorityFromKey(s.priority);   // v1.0.28
        out.push_back(c);
    }
    return out;
}

// 분류 id → 우선순위(0·1·2). 문서에 없는 분류(지운 맞춤 분류의 옛 일정 등)는 **기본**.
//   화면 계산(BuildFrame)은 이 표를 한 번 만들어 두고 쓴다(정렬에서 여러 번 묻는다).
struct EventPriorityMap {
    std::vector<std::pair<std::string, int>> list;
    int of(const std::string& kind) const {
        for (const auto& kv : list) {
            if (kv.first == kind) return kv.second;
        }
        return EventPriorityNormal;
    }
    int rankOf(const std::string& kind) const { return of(kind); }
};

inline EventPriorityMap EventPrioritiesOf(const Json& doc) {
    EventPriorityMap m;
    for (const auto& c : EventCatsAlive(doc)) m.list.push_back({c.id, c.priority});
    return m;
}

inline int EventCatPriorityOf(const Json& doc, const std::string& id) {
    for (const auto& c : EventCatsAlive(doc)) {
        if (c.id == id) return c.priority;
    }
    return EventPriorityNormal;
}

inline std::string EventCatNameOf(const Json& doc, const std::string& id) {
    for (const auto& c : EventCatsAlive(doc)) {
        if (c.id == id) return c.name;
    }
    return DefaultEventCatName(id);
}

inline std::string EventCatColorOf(const Json& doc, const std::string& id) {
    for (const auto& c : EventCatsAlive(doc)) {
        if (c.id == id) return c.color;
    }
    return DefaultEventCatColor(id);
}

inline std::string NewEventCategoryId() {
    unsigned long long a = static_cast<unsigned long long>(std::time(nullptr));
    static unsigned counter = 0;
    unsigned long long b = (a * 6364136223846793005ull + (++counter) * 1442695040888963407ull) >> 20;
    char buf[40];
    snprintf(buf, sizeof(buf), "cat%llx%llx", a, b & 0xFFFFFFull);
    return buf;
}

inline std::string CleanCatName(const std::string& raw) {
    std::string s;
    s.reserve(raw.size());
    bool prevSpace = false;
    for (char c : raw) {
        const unsigned char u = static_cast<unsigned char>(c);
        if (u == '\t' || u == '\r' || u == '\n' || u == ' ') {
            if (!prevSpace) s.push_back(' ');
            prevSpace = true;
            continue;
        }
        prevSpace = false;
        s.push_back(c);
        if (s.size() >= 120) break;   // UTF-8 여유
    }
    while (!s.empty() && s.back() == ' ') s.pop_back();
    while (!s.empty() && s.front() == ' ') s.erase(s.begin());
    return s;
}

// v1.0.21 — 팔레트가 6색에서 24색으로 늘었고, v1.0.40 은 밝은 24색을 더해 48색 + 직접 고른 #RRGGBB 를 쓴다
//   (이름·값 목록은 palette_core.h 한 곳에 있다).
//   모르는 이름(다른 앱이 새로 만든 색)은 그대로 저장하지 않고 기본색으로 떨어뜨린다.
inline bool ValidCatColor(const std::string& c) { return IsCatColorToken(c); }

// 배열을 **기본 세 분류 → 맞춤(주어진 순서)** 로 다시 쓰고, 삭제 표시(tombstone)는 뒤에 그대로 둔다.
inline void WriteEventCategories(Json* doc, const std::vector<EventCat>& alive,
                                 const std::string& nowIso) {
    if (!doc) return;
    struct Old {
        std::string id;
        Json value;
    };
    std::vector<Old> olds;
    const Json& list = (*doc)["eventCategories"];
    if (list.isArray()) {
        for (const auto& c : list.items()) {
            if (!c.isObject()) continue;
            olds.push_back({c["id"].asString(), c});
        }
    }
    auto findOld = [&](const std::string& id) -> const Json* {
        for (const auto& o : olds) {
            if (o.id == id) return &o.value;
        }
        return nullptr;
    };
    Json arr = Json::Array();
    for (const auto& c : alive) {
        Json item = Json::Object();
        if (const Json* old = findOld(c.id)) {
            // 모르는 필드(emoji 등)를 그대로 살린다
            for (const auto& kv : old->members()) item.set(kv.first, kv.second);
        }
        item.set("id", Json(c.id));
        item.set("name", Json(CleanCatName(c.name)));
        const std::string cc = CleanCatColor(c.color);
        item.set("color", Json(cc.empty() ? DefaultEventCatColor(c.id) : cc));
        // v1.0.28 — 표시 우선순위. 늘 적어 두어 다음에 읽을 때 뜻이 흐려지지 않게 한다.
        item.set("priority", Json(EventPriorityKey(ValidEventPriority(c.priority) ? c.priority
                                                                                 : EventPriorityNormal)));
        if (!item.has("createdAt")) item.set("createdAt", Json(nowIso));
        arr.push(item);
    }
    // 삭제 표시는 남긴다(다른 기기가 되살리지 못하게)
    for (const auto& o : olds) {
        if (o.id.empty()) continue;
        if (!o.value["deleted"].asBool()) continue;
        bool already = false;
        for (const auto& c : alive) {
            if (c.id == o.id) already = true;
        }
        if (!already) arr.push(o.value);
    }
    (*doc)["eventCategories"] = arr;
}

inline bool AddEventCategory(Json* doc, const std::string& name, const std::string& color,
                             const std::string& nowIso, std::string* error) {
    if (!doc) return false;
    const std::string clean = CleanCatName(name);
    if (clean.empty()) {
        if (error) *error = "분류 이름을 적어 주세요";
        return false;
    }
    std::vector<EventCat> alive = EventCatsAlive(*doc);
    for (const auto& c : alive) {
        if (c.name == clean) {
            if (error) *error = "같은 이름의 분류가 있습니다";
            return false;
        }
    }
    EventCat c;
    c.id = NewEventCategoryId();
    c.name = clean;
    const std::string cc = CleanCatColor(color);
    c.color = cc.empty() ? "violet" : cc;
    c.priority = EventPriorityNormal;   // v1.0.28 — 새 분류는 '기본'
    alive.push_back(c);

    // 새 분류는 문서에 바로 적는다(배열 순서 = 화면 순서)
    Json& list = (*doc)["eventCategories"];
    if (!list.isArray()) list = Json::Array();
    Json item = Json::Object();
    item.set("id", Json(c.id));
    item.set("name", Json(c.name));
    item.set("color", Json(c.color));
    item.set("priority", Json(EventPriorityKey(c.priority)));   // v1.0.28
    item.set("createdAt", Json(nowIso));
    item.set("updatedAt", Json(nowIso));
    list.push(item);
    WriteEventCategories(doc, EventCatsAlive(*doc), nowIso);
    return true;
}

// 이름·색·우선순위를 함께 고친다. priority 에 EventPriorityKeep(-1)을 주면 **지금 값을 그대로** 둔다
//   (이름만 고치는 예전 호출이 사용자의 우선순위 설정을 지우지 않게 — v1.0.28).
inline bool UpdateEventCategoryFull(Json* doc, const std::string& id, const std::string& name,
                                    const std::string& color, int priority,
                                    const std::string& nowIso, std::string* error) {
    if (!doc || id.empty()) return false;
    const std::string clean = CleanCatName(name);
    if (clean.empty()) {
        if (error) *error = "분류 이름을 적어 주세요";
        return false;
    }
    std::vector<EventCat> alive = EventCatsAlive(*doc);
    bool found = false;
    for (auto& c : alive) {
        if (c.id != id) continue;
        found = true;
        c.name = clean;
        const std::string cc = CleanCatColor(color);
        if (!cc.empty()) c.color = cc;
        if (ValidEventPriority(priority)) c.priority = priority;
    }
    if (!found) {
        if (error) *error = "분류를 찾지 못했습니다";
        return false;
    }
    WriteEventCategories(doc, alive, nowIso);
    // updatedAt 을 갱신(다른 앱이 최신을 가릴 수 있게)
    Json& list = (*doc)["eventCategories"];
    if (list.isArray()) {
        for (auto& c : list.itemsMutable()) {
            if (c.isObject() && c["id"].asString() == id) c.set("updatedAt", Json(nowIso));
        }
    }
    return true;
}

inline bool UpdateEventCategory(Json* doc, const std::string& id, const std::string& name,
                                const std::string& color, const std::string& nowIso,
                                std::string* error) {
    return UpdateEventCategoryFull(doc, id, name, color, EventPriorityKeep, nowIso, error);
}

// v1.0.28 — 표시 우선순위만 바꾼다(이름·색은 그대로). 분류 관리 창의 세 칸 단추가 쓴다.
inline bool SetEventCategoryPriority(Json* doc, const std::string& id, int priority,
                                     const std::string& nowIso, std::string* error = nullptr) {
    if (!doc || id.empty()) return false;
    if (!ValidEventPriority(priority)) {
        if (error) *error = "표시 순서 값이 잘못되었습니다";
        return false;
    }
    std::string name;
    std::string color;
    bool found = false;
    for (const auto& c : EventCatsAlive(*doc)) {
        if (c.id != id) continue;
        found = true;
        name = c.name;
        color = c.color;
    }
    if (!found) {
        if (error) *error = "분류를 찾지 못했습니다";
        return false;
    }
    return UpdateEventCategoryFull(doc, id, name, color, priority, nowIso, error);
}

// 분류를 지운다 — 기본 세 분류는 지울 수 없다. 그 분류의 일정은 personal(없으면 work)로 옮긴다.
inline bool DeleteEventCategory(Json* doc, const std::string& id, const std::string& nowIso,
                                std::string* error) {
    if (!doc || id.empty()) return false;
    if (IsBuiltInEventKind(id)) {
        if (error) *error = "기본 분류(업무·개인·기념일)는 지울 수 없습니다";
        return false;
    }
    std::vector<EventCat> alive = EventCatsAlive(*doc);
    bool found = false;
    for (const auto& c : alive) {
        if (c.id == id) found = true;
    }
    if (!found) {
        if (error) *error = "분류를 찾지 못했습니다";
        return false;
    }
    // 일정 옮기기
    Json* events = doc->find("events");
    const std::string moveTo = "personal";
    if (events && events->isArray()) {
        for (auto& e : events->itemsMutable()) {
            if (!e.isObject()) continue;
            if (e["kind"].asString() == id) e.set("kind", Json(moveTo));
        }
    }
    // tombstone
    Json& list = (*doc)["eventCategories"];
    if (!list.isArray()) list = Json::Array();
    bool stamped = false;
    for (auto& c : list.itemsMutable()) {
        if (!c.isObject() || c["id"].asString() != id) continue;
        c.set("deleted", Json(true));
        c.set("updatedAt", Json(nowIso));
        stamped = true;
    }
    if (!stamped) {
        Json item = Json::Object();
        item.set("id", Json(id));
        item.set("name", Json(DefaultEventCatName(id)));
        item.set("color", Json(DefaultEventCatColor(id)));
        item.set("createdAt", Json(nowIso));
        item.set("updatedAt", Json(nowIso));
        item.set("deleted", Json(true));
        list.push(item);
    }
    // 남은 분류 목록을 다시 쓴다(지운 것은 빠진다)
    std::vector<EventCat> remain;
    for (const auto& c : alive) {
        if (c.id != id) remain.push_back(c);
    }
    WriteEventCategories(doc, remain, nowIso);
    return true;
}

// 맞춤 분류 순서 바꾸기 — 기본 세 분류는 순서를 바꿀 수 없다(웹·앱과 같은 규칙).
inline bool MoveEventCategory(Json* doc, const std::string& id, int delta,
                              const std::string& nowIso) {
    if (!doc || id.empty() || delta == 0) return false;
    if (IsBuiltInEventKind(id)) return false;
    std::vector<EventCat> alive = EventCatsAlive(*doc);
    std::vector<EventCat> customs;
    for (const auto& c : alive) {
        if (!c.builtIn) customs.push_back(c);
    }
    int idx = -1;
    for (size_t i = 0; i < customs.size(); i++) {
        if (customs[i].id == id) idx = static_cast<int>(i);
    }
    if (idx < 0) return false;
    const int target = idx + delta;
    if (target < 0 || target >= static_cast<int>(customs.size())) return false;
    std::swap(customs[static_cast<size_t>(idx)], customs[static_cast<size_t>(target)]);

    std::vector<EventCat> next;
    for (const auto& c : alive) {
        if (c.builtIn) next.push_back(c);
    }
    for (const auto& c : customs) next.push_back(c);
    WriteEventCategories(doc, next, nowIso);
    // 순서가 바뀌었으니 살아 있는 분류의 updatedAt 을 갱신한다(웹과 같은 규칙)
    Json& list = (*doc)["eventCategories"];
    if (list.isArray()) {
        for (auto& c : list.itemsMutable()) {
            if (c.isObject() && !c["deleted"].asBool()) c.set("updatedAt", Json(nowIso));
        }
    }
    return true;
}

}  // namespace dc
