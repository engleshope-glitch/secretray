// 할 일(todos) 영역 — Win32 비의존 순수 계산 (v1.0.16)
//
//   문서 모양은 **일정수첩(웹) v1.14+ · 할일관리(폰) v1.0.5+ 와 같다**.
//
//     todos: [ { "id":"td_…", "text":"…", "kind":"work",
//                "pinned":false, "done":false, "createdAt":"2026-12-07T01:00:00.000Z" }, … ]
//     todoCategories: [ { "id":"work", "name":"업무", "emoji":"💼", "color":"green", "createdAt":"" }, … ]
//
//   · 분류 목록이 없으면 화면에서 기본 두 분류(업무·개인)를 쓴다(문서에는 쓰지 않는다 —
//     일정수첩과 같은 규칙. 예전 저장분에 새 키를 더하지 않는다).
//   · 우리가 모르는 필드(`memo`·`doneAt`·`series` …)는 **지우지 않고 그대로** 둔다.
//     (할일관리도 모르는 필드를 extras 로 들고 다닌다.)
//
//   v1.0.34 — **시작일·종료일(기간)**, 김진현님 요청(2026-12-17).
//     · 시작일 `startDate` · 종료일 `due.date` — 일정수첩 웹 v1.36 · 할일관리 v1.0.13 과 **같은 키**.
//     · 넷 다 된다: 시작일만 · 종료일만 · 둘 다 · 둘 다 없음(기본 — 체크박스 둘 다 꺼짐).
//     · v1.0.33 이하가 종료일을 적던 `dueDate`(그리고 `endDate`)는 **읽어서** `due.date` 로 모은다
//       — 같은 값이 두 곳에 남지 않게 새로 쓸 때 `dueDate`·`endDate` 키는 지운다.
//     · 모르는 필드는 그대로 두므로 startDate/due 를 모르는 예전 판과 섞여도 값이 사라지지 않는다.
//   · 이 파일은 `todos` 영역만 만진다. events·memos·ledger·settings 등은 손대지 않는다.
//   · 순서는 일정수첩 `sSortTodos` 와 같다 — **미완료 먼저 · 고정(★) 먼저 · 최근 것 위**.
#pragma once

#include <algorithm>
#include <cstdio>
#include <ctime>
#include <string>
#include <vector>

#include "core.h"
#include "json.h"
#include "palette_core.h"

namespace dc {

constexpr size_t kTodoTextMax = 200;
constexpr size_t kTodoMax = 1000;
constexpr size_t kTodoCategoryMax = 12;
constexpr size_t kTodoMemoMax = 300;

// ── 문자열 다듬기 ────────────────────────────────────
inline std::string TrimTodo(const std::string& in) {
    size_t b = 0, e = in.size();
    while (b < e) {
        const char c = in[b];
        if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
            b++;
        } else {
            break;
        }
    }
    while (e > b) {
        const char c = in[e - 1];
        if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
            e--;
        } else {
            break;
        }
    }
    return in.substr(b, e - b);
}

// 본문 정리 — 줄바꿈·탭은 한 칸 공백으로, 앞뒤 공백 제거, 길이 제한(UTF-8 여유 4배).
inline std::string CleanTodoText(const std::string& in, size_t maxChars = kTodoTextMax) {
    std::string s;
    s.reserve(in.size());
    bool prevSpace = false;
    for (char c : in) {
        const unsigned char u = static_cast<unsigned char>(c);
        if (u == '\t' || u == '\r' || u == '\n') {
            if (!prevSpace) s.push_back(' ');
            prevSpace = true;
            continue;
        }
        if (u == ' ') {
            if (!prevSpace) s.push_back(' ');
            prevSpace = true;
            continue;
        }
        prevSpace = false;
        s.push_back(c);
        if (s.size() >= maxChars * 4) break;
    }
    return TrimTodo(s);
}

// 분류 id — 소문자 영숫자·`_`·`-` 만. 비었거나 이상하면 `work`(일정수첩 `sNormalizeTodoKind`).
inline std::string NormalizeTodoKind(const std::string& raw) {
    std::string v = TrimTodo(raw);
    if (v.empty() || v.size() > 40) return "work";
    for (char c : v) {
        const bool ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
                        (c >= '0' && c <= '9') || c == '_' || c == '-';
        if (!ok) return "work";
    }
    for (char& c : v) {
        if (c >= 'A' && c <= 'Z') c = static_cast<char>(c - 'A' + 'a');
    }
    return v;
}

inline bool IsTodoDate(const std::string& s) {
    if (s.size() != 10) return false;
    bool ok = false;
    const Date d = ParseIso(s, &ok);
    return ok && d.valid() && FormatIso(d) == s;
}

inline bool ValidTodoCatColor(const std::string& c) { return IsColorName(c); }

// 팔레트 이름 → 번호. v1.0.21 — 일정 분류와 **같은 24색**( palette_core.h ).
//   모르는 이름은 0(첫 색) — v1.0.20 과 같은 기본값.
inline int TodoColorIndexOf(const std::string& colorName) {
    const int idx = ColorIndexByName(colorName);
    return idx >= 0 ? idx : 0;
}

// 색이 비어 있는 맞춤 분류에 돌려 쓸 색 — v1.0.21 은 24색을 돌려 쓴다.
//   앞의 여섯은 v1.0.20 과 같은 순서(green·blue·violet·amber·rose·teal)라 기존 저장분의
//   색 없는 분류가 다른 색으로 바뀌지 않는다.
inline const char* TodoFallbackColor(size_t i) {
    static const char* kColors[24] = {
        "green", "blue", "violet", "amber", "rose", "teal", "mint", "indigo",
        "orange", "pink", "sky", "brown", "lime", "plum", "aqua", "coral",
        "navy", "yellow", "red", "purple", "magenta", "forest", "slate", "gray"};
    return kColors[i % 24];
}

// ── 분류(todoCategories) ─────────────────────────────
//
//   v1.0.19 — 일정수첩·할일관리의 `todoCategories` 규칙을 그대로 따른다(v1.0.19 의 분류 관리):
//     · 기본 두 분류(work·personal)는 **지울 수 없다**(이름·색은 바꿀 수 있다)
//     · 맞춤 분류는 추가·이름/색 수정·순서 바꾸기·삭제가 된다
//     · 지운 맞춤 분류는 배열에서 빼지 않고 `deleted:true`(tombstone)로 남긴다 —
//       다른 기기의 예전 목록이 되살리지 못하게. 그 분류의 할 일은 기본 분류(`work`)로 옮긴다.
//     · 모르는 필드(`emoji`·`extras` …)는 지우지 않고 그대로 둔다
struct TodoCategory {
    std::string id;
    std::string name;
    std::string emoji;
    std::string color;   // 팔레트 이름 — 일정 분류와 같은 24색(blue·green·…·gray)
    int colorIndex = 0;
    bool builtIn = false;   // v1.0.19 — 기본 분류(삭제 불가)
};

inline bool IsBuiltInTodoKind(const std::string& id) {
    return id == "work" || id == "personal";
}

inline std::string DefaultTodoCatName(const std::string& id) {
    if (id == "work") return "업무";
    if (id == "personal") return "개인";
    return id;
}

inline std::string DefaultTodoCatColor(const std::string& id) {
    if (id == "work") return "green";
    if (id == "personal") return "blue";
    return "violet";
}

inline std::vector<TodoCategory> DefaultTodoCategories() {
    std::vector<TodoCategory> out;
    TodoCategory w;
    w.id = "work";
    w.name = "업무";
    w.emoji = "\xF0\x9F\x92\xBC";   // 💼
    w.color = "green";
    w.colorIndex = TodoColorIndexOf(w.color);
    out.push_back(w);
    TodoCategory p;
    p.id = "personal";
    p.name = "개인";
    p.emoji = "\xF0\x9F\x8F\xA0";   // 🏠
    p.color = "blue";
    p.colorIndex = TodoColorIndexOf(p.color);
    out.push_back(p);
    return out;
}

// 보이는 분류 — 기본 두 분류(work·personal)가 앞(고정 순서), 그다음 맞춤 분류(배열 순서).
//   `deleted:true` 는 뺀다. 문서는 건드리지 않는다(화면·배치용).
inline std::vector<TodoCategory> TodoCategoriesOf(const Json& doc) {
    struct Stored {
        std::string id;
        std::string name;
        std::string emoji;
        std::string color;
        bool deleted = false;
    };
    std::vector<Stored> stored;
    const Json& list = doc["todoCategories"];
    if (list.isArray()) {
        for (size_t i = 0; i < list.size(); i++) {
            const Json& c = list.at(i);
            if (!c.isObject()) continue;
            Stored st;
            st.id = NormalizeTodoKind(c["id"].asString());
            if (c["id"].asString().empty()) continue;
            st.name = TrimTodo(c["name"].asString());
            st.emoji = c["emoji"].asString();
            st.color = c["color"].asString();
            st.deleted = c["deleted"].asBool();
            bool dup = false;
            for (const auto& prev : stored) {
                if (prev.id == st.id) dup = true;
            }
            if (dup) continue;
            stored.push_back(st);
        }
    }
    auto storedOf = [&](const std::string& id) -> const Stored* {
        for (const auto& st : stored) {
            if (st.id == id) return &st;
        }
        return nullptr;
    };
    auto dead = [&](const std::string& id) {
        const Stored* st = storedOf(id);
        return st && st->deleted;
    };
    std::vector<TodoCategory> out;
    auto push = [&](const std::string& id, const std::string& name, const std::string& color,
                    const std::string& emoji, bool builtIn) {
        TodoCategory cat;
        cat.id = id;
        cat.name = name;
        cat.color = color;
        cat.emoji = emoji;
        cat.colorIndex = TodoColorIndexOf(cat.color);
        cat.builtIn = builtIn;
        out.push_back(cat);
    };
    static const char* kDef[2] = {"work", "personal"};
    for (int i = 0; i < 2; i++) {
        const std::string id = kDef[i];
        if (dead(id)) continue;
        std::string name = DefaultTodoCatName(id);
        std::string color = DefaultTodoCatColor(id);
        std::string emoji;
        if (const Stored* st = storedOf(id)) {
            if (!st->name.empty()) name = st->name;
            if (!st->color.empty()) color = st->color;
            emoji = st->emoji;
        }
        push(id, name, color, emoji, true);
    }
    int customIndex = 0;
    for (const auto& st : stored) {
        if (st.deleted) continue;
        if (IsBuiltInTodoKind(st.id)) continue;
        if (out.size() >= kTodoCategoryMax) break;
        const std::string name = st.name.empty() ? st.id : st.name;
        const std::string color = st.color.empty() ? TodoFallbackColor(customIndex) : st.color;
        push(st.id, name, color, st.emoji, false);
        customIndex++;
    }
    if (out.empty()) out = DefaultTodoCategories();
    return out;
}

// 문서의 분류 배열을 다시 쓴다 — 기본 두 분류 → 맞춤(주어진 순서), 지운 표시는 뒤에 그대로.
//   모르는 필드(emoji·extras …)는 그대로 살린다(다른 앱이 더한 것을 지우지 않는다).
inline void WriteTodoCategories(Json* doc, const std::vector<TodoCategory>& alive,
                                const std::string& nowIso) {
    if (!doc) return;
    struct Old {
        std::string id;
        Json value;
    };
    std::vector<Old> olds;
    const Json& list = (*doc)["todoCategories"];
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
            for (const auto& kv : old->members()) item.set(kv.first, kv.second);
        }
        item.set("id", Json(c.id));
        item.set("name", Json(CleanTodoText(c.name, 40)));
        item.set("color", Json(ValidTodoCatColor(c.color) ? c.color : DefaultTodoCatColor(c.id)));
        if (!item.has("createdAt")) item.set("createdAt", Json(nowIso));
        item.remove("deleted");
        arr.push(item);
    }
    for (const auto& o : olds) {
        if (o.id.empty()) continue;
        if (!o.value["deleted"].asBool()) continue;
        bool already = false;
        for (const auto& c : alive) {
            if (c.id == o.id) already = true;
        }
        if (!already) arr.push(o.value);
    }
    (*doc)["todoCategories"] = arr;
}

inline std::string NewTodoCategoryId() {
    unsigned long long a = static_cast<unsigned long long>(std::time(nullptr));
    static unsigned counter = 0;
    unsigned long long b = (a * 6364136223846793005ull + (++counter) * 1442695040888963407ull) >> 21;
    char buf[40];
    snprintf(buf, sizeof(buf), "tc%llx%llx", a, b & 0xFFFFFFull);
    return buf;
}

// 분류 추가 — 이름 중복은 막는다. 새 분류는 배열 끝(=화면에서 맞춤 분류의 끝)에 붙는다.
inline bool AddTodoCategory(Json* doc, const std::string& name, const std::string& color,
                            const std::string& nowIso, std::string* error) {
    if (!doc) return false;
    const std::string clean = CleanTodoText(name, 40);
    if (clean.empty()) {
        if (error) *error = "분류 이름을 적어 주세요";
        return false;
    }
    std::vector<TodoCategory> alive = TodoCategoriesOf(*doc);
    if (alive.size() >= kTodoCategoryMax) {
        if (error) *error = "분류가 너무 많습니다 (최대 12개)";
        return false;
    }
    for (const auto& c : alive) {
        if (c.name == clean) {
            if (error) *error = "같은 이름의 분류가 있습니다";
            return false;
        }
    }
    TodoCategory c;
    c.id = NewTodoCategoryId();
    c.name = clean;
    c.color = ValidTodoCatColor(color) ? color : "violet";
    c.colorIndex = TodoColorIndexOf(c.color);
    Json& list = (*doc)["todoCategories"];
    if (!list.isArray()) list = Json::Array();
    Json item = Json::Object();
    item.set("id", Json(c.id));
    item.set("name", Json(c.name));
    item.set("color", Json(c.color));
    item.set("createdAt", Json(nowIso));
    item.set("updatedAt", Json(nowIso));
    list.push(item);
    return true;
}

// 분류 이름·색 바꾸기 — 기본 두 분류도 이름·색은 바꿀 수 있다(일정수첩과 같은 규칙).
inline bool UpdateTodoCategory(Json* doc, const std::string& id, const std::string& name,
                               const std::string& color, const std::string& nowIso,
                               std::string* error) {
    if (!doc || id.empty()) return false;
    const std::string clean = CleanTodoText(name, 40);
    if (clean.empty()) {
        if (error) *error = "분류 이름을 적어 주세요";
        return false;
    }
    std::vector<TodoCategory> alive = TodoCategoriesOf(*doc);
    bool found = false;
    for (auto& c : alive) {
        if (c.id != id) continue;
        found = true;
        c.name = clean;
        if (ValidTodoCatColor(color)) {
            c.color = color;
            c.colorIndex = TodoColorIndexOf(c.color);
        }
    }
    if (!found) {
        if (error) *error = "분류를 찾지 못했습니다";
        return false;
    }
    WriteTodoCategories(doc, alive, nowIso);
    Json& list = (*doc)["todoCategories"];
    if (list.isArray()) {
        for (auto& c : list.itemsMutable()) {
            if (c.isObject() && c["id"].asString() == id) c.set("updatedAt", Json(nowIso));
        }
    }
    return true;
}

// 분류 지우기 — 기본 두 분류는 지울 수 없다. 그 분류의 할 일은 기본 분류(`work`)로 옮긴다.
//   지운 분류는 tombstone 으로 남긴다(다른 기기가 되살리지 못하게).
inline bool DeleteTodoCategory(Json* doc, const std::string& id, const std::string& nowIso,
                               std::string* error) {
    if (!doc || id.empty()) return false;
    if (IsBuiltInTodoKind(id)) {
        if (error) *error = "기본 분류(업무·개인)는 지울 수 없습니다";
        return false;
    }
    std::vector<TodoCategory> alive = TodoCategoriesOf(*doc);
    bool found = false;
    for (const auto& c : alive) {
        if (c.id == id) found = true;
    }
    if (!found) {
        if (error) *error = "분류를 찾지 못했습니다";
        return false;
    }
    // 할 일 옮기기 — 기본 분류 '업무'(없으면 '개인')
    std::string moveTo = "work";
    bool hasWork = false;
    for (const auto& c : alive) {
        if (c.id == "work") hasWork = true;
    }
    if (!hasWork) moveTo = "personal";
    Json* todos = doc->find("todos");
    if (todos && todos->isArray()) {
        for (auto& t : todos->itemsMutable()) {
            if (!t.isObject()) continue;
            if (NormalizeTodoKind(t["kind"].asString()) == id) t.set("kind", Json(moveTo));
        }
    }
    // tombstone
    Json& list = (*doc)["todoCategories"];
    if (!list.isArray()) list = Json::Array();
    bool stamped = false;
    std::string stampName;
    for (const auto& c : alive) {
        if (c.id == id) stampName = c.name;
    }
    for (auto& c : list.itemsMutable()) {
        if (!c.isObject() || NormalizeTodoKind(c["id"].asString()) != id) continue;
        c.set("deleted", Json(true));
        c.set("updatedAt", Json(nowIso));
        stamped = true;
    }
    if (!stamped) {
        Json item = Json::Object();
        item.set("id", Json(id));
        item.set("name", Json(stampName.empty() ? id : stampName));
        item.set("color", Json("violet"));
        item.set("createdAt", Json(nowIso));
        item.set("updatedAt", Json(nowIso));
        item.set("deleted", Json(true));
        list.push(item);
    }
    std::vector<TodoCategory> remain;
    for (const auto& c : alive) {
        if (c.id != id) remain.push_back(c);
    }
    WriteTodoCategories(doc, remain, nowIso);
    return true;
}

// 맞춤 분류 순서 바꾸기 — 기본 두 분류는 순서를 바꿀 수 없다(화면에서 늘 앞).
inline bool MoveTodoCategory(Json* doc, const std::string& id, int delta,
                             const std::string& nowIso) {
    if (!doc || id.empty() || delta == 0) return false;
    if (IsBuiltInTodoKind(id)) return false;
    std::vector<TodoCategory> alive = TodoCategoriesOf(*doc);
    std::vector<TodoCategory> customs;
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
    std::vector<TodoCategory> next;
    for (const auto& c : alive) {
        if (c.builtIn) next.push_back(c);
    }
    for (const auto& c : customs) next.push_back(c);
    // 배열을 화면 순서대로 다시 쓴다(맞춤 분류 순서 = 배열 순서)
    WriteTodoCategories(doc, next, nowIso);
    Json& list = (*doc)["todoCategories"];
    if (list.isArray()) {
        for (auto& c : list.itemsMutable()) {
            if (c.isObject() && !c["deleted"].asBool()) c.set("updatedAt", Json(nowIso));
        }
    }
    return true;
}

// 분류 이름 — 목록에 없으면 id 그대로(일정수첩 `sEnsureKnownTodoCategories`).
inline std::string TodoKindLabel(const Json& doc, const std::string& kind) {
    const std::string k = NormalizeTodoKind(kind);
    for (const auto& c : TodoCategoriesOf(doc)) {
        if (c.id == k) return c.name;
    }
    return k;
}

// 화면에 쓸 분류 목록 — 할 일이 쓰는 분류 id 가 목록에 없으면 더한다(사라지지 않게).
inline std::vector<TodoCategory> TodoCategoriesWithUsed(const Json& doc) {
    std::vector<TodoCategory> out = TodoCategoriesOf(doc);
    const Json& list = doc["todos"];
    if (list.isArray()) {
        for (size_t i = 0; i < list.size(); i++) {
            const Json& t = list.at(i);
            if (!t.isObject()) continue;
            const std::string kind = NormalizeTodoKind(t["kind"].asString());
            bool known = false;
            for (const auto& c : out) {
                if (c.id == kind) known = true;
            }
            if (known) continue;
            if (out.size() >= kTodoCategoryMax) break;
            TodoCategory cat;
            cat.id = kind;
            cat.name = kind;
            cat.color = TodoFallbackColor(out.size());
            cat.colorIndex = TodoColorIndexOf(cat.color);
            out.push_back(cat);
        }
    }
    return out;
}

// ── 할 일 하나 ───────────────────────────────────────
struct TodoItem {
    std::string id;
    std::string text;
    std::string kind = "work";
    bool pinned = false;
    bool done = false;
    std::string createdAt;
    std::string dueDate;   // 종료일·마감(YYYY-MM-DD) — 문서의 `due.date` (v1.0.34)
    std::string startDate; // 시작일(YYYY-MM-DD) — 문서의 `startDate` (v1.0.34). 없으면 빈 값
    std::string memo;      // 이 앱이 더한 선택 항목 — 다른 앱은 모르는 필드
};

// ── 기간(시작일·종료일) 읽기 ──────────────────────────
//   종료일은 **`due.date` 하나**로 통일한다(v1.0.34). 예전 판이 적은 `dueDate`·`endDate`,
//   그리고 다른 앱이 `due` 를 문자열로 적은 경우도 같은 종료일로 읽는다.
inline std::string TodoEndDateOf(const Json& t) {
    const Json& due = t["due"];
    if (due.isObject()) {
        const std::string d = TrimTodo(due["date"].asString());
        if (IsTodoDate(d)) return d;
    } else if (due.isString()) {
        const std::string d = TrimTodo(due.asString());
        if (IsTodoDate(d)) return d;
    }
    std::string legacy = TrimTodo(t["endDate"].asString());
    if (!IsTodoDate(legacy)) legacy = TrimTodo(t["dueDate"].asString());
    return IsTodoDate(legacy) ? legacy : std::string();
}

inline std::string TodoStartDateOf(const Json& t) {
    const std::string d = TrimTodo(t["startDate"].asString());
    return IsTodoDate(d) ? d : std::string();
}

// 문서의 todos → 정렬된 목록(빈 본문·중복 id 는 뺀다)
inline std::vector<TodoItem> TodoItemsOf(const Json& doc) {
    std::vector<TodoItem> out;
    const Json& list = doc["todos"];
    if (!list.isArray()) return out;
    std::vector<std::string> seen;
    for (size_t i = 0; i < list.size() && out.size() < kTodoMax; i++) {
        const Json& t = list.at(i);
        if (!t.isObject()) continue;
        const std::string text = CleanTodoText(t["text"].asString());
        if (text.empty()) continue;
        TodoItem it;
        it.id = t["id"].asString();
        if (it.id.empty()) it.id = "idx" + std::to_string(out.size());
        if (std::find(seen.begin(), seen.end(), it.id) != seen.end()) continue;
        seen.push_back(it.id);
        it.text = text;
        it.kind = NormalizeTodoKind(t["kind"].asString());
        it.pinned = t["pinned"].asBool();
        it.done = t["done"].asBool();
        it.createdAt = t["createdAt"].asString();
        it.dueDate = TodoEndDateOf(t);
        it.startDate = TodoStartDateOf(t);
        it.memo = TrimTodo(t["memo"].asString());
        out.push_back(it);
    }
    // 일정수첩 sSortTodos — 미완료 먼저, 고정 먼저, 최근 것 위(같으면 id 내림차순).
    std::sort(out.begin(), out.end(), [](const TodoItem& a, const TodoItem& b) {
        if (a.done != b.done) return !a.done;
        if (a.pinned != b.pinned) return a.pinned;
        if (a.createdAt != b.createdAt) return a.createdAt > b.createdAt;
        return a.id > b.id;
    });
    return out;
}

struct TodoCounts {
    int undone = 0;
    int done = 0;
};

inline TodoCounts CountTodos(const std::vector<TodoItem>& items) {
    TodoCounts c;
    for (const auto& t : items) {
        if (t.done) {
            c.done++;
        } else {
            c.undone++;
        }
    }
    return c;
}

// ── 기간 표기 (v1.0.34) ────────────────────────────────
//   화면·시험·위젯 미리보기가 같은 글자를 쓰도록 한곳에서 만든다.
//     시작일만   `12.18~`
//     둘 다      `12.18~12.20`
//     종료일만   ``            (예전처럼 `12/20 마감` 을 view 가 만든다)
//     둘 다 없음 ``
inline std::string TodoShortDay(const std::string& isoDate) {
    if (isoDate.size() != 10) return isoDate;
    const int m = std::atoi(isoDate.substr(5, 2).c_str());
    const int d = std::atoi(isoDate.substr(8, 2).c_str());
    char buf[16];
    std::snprintf(buf, sizeof(buf), "%d.%02d", m, d);
    return buf;
}

inline std::string TodoPeriodLabel(const TodoItem& t) {
    if (t.startDate.empty()) return "";
    std::string out = TodoShortDay(t.startDate) + "~";
    if (!t.dueDate.empty()) out += TodoShortDay(t.dueDate);
    return out;
}

// 사람이 읽는 한 줄 — `12.18~12.20 · 3일` · `시작 12.18~` · `마감 12.20` · ``
inline std::string TodoPeriodText(const TodoItem& t) {
    if (!t.startDate.empty() && !t.dueDate.empty()) {
        bool ok1 = false, ok2 = false;
        const Date a = ParseIso(t.startDate, &ok1);
        const Date b = ParseIso(t.dueDate, &ok2);
        int span = (ok1 && ok2) ? DaysBetween(a, b) + 1 : 0;
        std::string out = TodoShortDay(t.startDate) + "~" + TodoShortDay(t.dueDate);
        if (span > 1) out += " · " + std::to_string(span) + "일";
        return out;
    }
    if (!t.startDate.empty()) return "시작 " + TodoShortDay(t.startDate) + "~";
    if (!t.dueDate.empty()) return "마감 " + TodoShortDay(t.dueDate);
    return "";
}

// 오늘(YYYY-MM-DD)이 기간 안인가 — 시작일·종료일 양끝을 포함한다.
inline bool TodoCoversDay(const std::string& startDate, const std::string& dueDate, const std::string& today) {
    if (startDate.empty() && dueDate.empty()) return false;
    bool ok = false;
    const Date t = ParseIso(today, &ok);
    if (!ok) return false;
    bool ok1 = false, ok2 = false;
    const Date from = ParseIso(startDate.empty() ? dueDate : startDate, &ok1);
    const Date to = ParseIso(dueDate.empty() ? startDate : dueDate, &ok2);
    if (!ok1 || !ok2) return false;
    return t >= from && t <= to;
}

// ── 영역 시각(누가 더 최근인가) ────────────────────────
//   일정(events)과 같은 규칙 — `meta.domains.todos`, 없으면 `meta.updatedAt`.
inline std::string TodosStamp(const Json& doc) {
    const Json& meta = doc["meta"];
    if (meta.isObject()) {
        const Json& domains = meta["domains"];
        if (domains.isObject()) {
            const std::string s = domains["todos"].asString();
            if (!s.empty()) return s;
        }
        const std::string u = meta["updatedAt"].asString();
        if (!u.empty()) return u;
    }
    return "";
}

inline void TouchTodos(Json* doc, const std::string& stamp) {
    if (!doc) return;
    Json& meta = (*doc)["meta"];
    const std::string prev = meta["updatedAt"].asString();
    if (StampCompare(stamp, prev) > 0) meta.set("updatedAt", Json(stamp));   // 문서 시각은 뒤로 가지 않게
    Json& domains = meta["domains"];
    if (!domains.isObject()) domains = Json::Object();
    domains.set("todos", Json(stamp));
}

// ── 추가 · 수정 · 체크 · 고정 · 삭제 ────────────────────
struct TodoInput {
    std::string text;
    std::string kind = "work";
    bool pinned = false;
    std::string dueDate;   // 종료일 — 빈 값이면 쓰지 않는다
    std::string startDate; // 시작일 — 빈 값이면 쓰지 않는다 (v1.0.34)
    std::string memo;      // 빈 값이면 쓰지 않는다
};

// 문서의 `due` 를 [due] 로 바꾼다 — due 안의 다른 값(time·repeat·remind·모르는 값)은 그대로 둔다.
//   [due] 가 비면 `due.date` 만 지우고, 남은 값이 없으면 `due` 키를 통째로 뺀다.
//   예전 판이 적은 `dueDate`·`endDate` 는 새로 쓰지 않는다(같은 값이 두 곳에 남지 않게).
inline void WriteTodoDates(Json* item, const std::string& startDate, const std::string& dueDate) {
    if (!item) return;
    const std::string start = IsTodoDate(TrimTodo(startDate)) ? TrimTodo(startDate) : std::string();
    if (start.empty()) {
        item->remove("startDate");
    } else {
        item->set("startDate", Json(start));
    }
    const std::string due = IsTodoDate(TrimTodo(dueDate)) ? TrimTodo(dueDate) : std::string();
    Json* box = item->find("due");
    if (!due.empty()) {
        if (box && box->isObject()) {
            box->set("date", Json(due));
        } else {
            Json obj = Json::Object();
            obj.set("date", Json(due));
            item->set("due", obj);
        }
    } else if (box && box->isObject()) {
        box->remove("date");
        if (box->members().empty()) item->remove("due");
    } else if (box) {
        item->remove("due");
    }
    item->remove("dueDate");
    item->remove("endDate");
}

inline std::string NewTodoId() {
    unsigned long long a = static_cast<unsigned long long>(std::time(nullptr));
    static unsigned counter = 0;
    unsigned long long b = (a * 6364136223846793005ull + (++counter) * 1442695040888963407ull) >> 19;
    char buf[40];
    snprintf(buf, sizeof(buf), "td%llx%llx", a, b & 0xFFFFFFFull);
    return buf;
}

// 모르는 필드는 그대로 두고 아는 필드만 바꾼다(다른 앱이 더한 필드를 지우지 않는다).
inline void ApplyTodoFields(Json* item, const TodoInput& in, const std::string& nowIso, bool isNew) {
    if (!item) return;
    item->set("text", Json(CleanTodoText(in.text)));
    item->set("kind", Json(NormalizeTodoKind(in.kind)));
    item->set("pinned", Json(in.pinned));
    if (isNew) {
        item->set("done", Json(false));
        item->set("createdAt", Json(nowIso));
    }
    WriteTodoDates(item, in.startDate, in.dueDate);
    std::string memo;
    for (char c : in.memo) {
        if (c == '\r') continue;
        if (memo.size() >= kTodoMemoMax * 4) break;
        memo.push_back(c);
    }
    memo = TrimTodo(memo);
    if (memo.empty()) {
        item->remove("memo");
    } else {
        item->set("memo", Json(memo));
    }
}

inline bool AddTodoToDoc(Json* doc, const TodoInput& in, const std::string& nowIso,
                         std::string* error) {
    if (!doc) return false;
    const std::string text = CleanTodoText(in.text);
    if (text.empty()) {
        if (error) *error = "할 일 내용을 적어 주세요";
        return false;
    }
    Json& list = (*doc)["todos"];
    if (!list.isArray()) list = Json::Array();
    if (list.size() >= kTodoMax) {
        if (error) *error = "할 일이 너무 많습니다 (최대 1000개)";
        return false;
    }
    Json item = Json::Object();
    item.set("id", Json(NewTodoId()));
    item.set("text", Json(text));
    item.set("kind", Json(NormalizeTodoKind(in.kind)));
    item.set("pinned", Json(in.pinned));
    item.set("done", Json(false));
    item.set("createdAt", Json(nowIso));
    const std::string due = TrimTodo(in.dueDate);
    if (IsTodoDate(due)) {
        Json obj = Json::Object();
        obj.set("date", Json(due));
        item.set("due", obj);
    }
    const std::string start = TrimTodo(in.startDate);
    if (IsTodoDate(start)) item.set("startDate", Json(start));
    const std::string memo = TrimTodo(in.memo);
    if (!memo.empty()) item.set("memo", Json(memo));
    list.push(item);
    TouchTodos(doc, nowIso);
    return true;
}

inline Json* FindTodo(Json* doc, const std::string& id) {
    if (!doc || id.empty()) return nullptr;
    Json* list = doc->find("todos");
    if (!list || !list->isArray()) return nullptr;
    for (auto& t : list->itemsMutable()) {
        if (t.isObject() && t["id"].asString() == id) return &t;
    }
    return nullptr;
}

inline bool UpdateTodoInDoc(Json* doc, const std::string& id, const TodoInput& in,
                            const std::string& nowIso, std::string* error) {
    Json* item = FindTodo(doc, id);
    if (!item) {
        if (error) *error = "할 일을 찾지 못했습니다";
        return false;
    }
    if (CleanTodoText(in.text).empty()) {
        if (error) *error = "할 일 내용을 적어 주세요";
        return false;
    }
    ApplyTodoFields(item, in, nowIso, false);
    TouchTodos(doc, nowIso);
    return true;
}

inline bool SetTodoDone(Json* doc, const std::string& id, bool done, const std::string& nowIso) {
    Json* item = FindTodo(doc, id);
    if (!item) return false;
    item->set("done", Json(done));
    TouchTodos(doc, nowIso);
    return true;
}

inline bool ToggleTodoDone(Json* doc, const std::string& id, const std::string& nowIso) {
    Json* item = FindTodo(doc, id);
    if (!item) return false;
    item->set("done", Json(!(*item)["done"].asBool()));
    TouchTodos(doc, nowIso);
    return true;
}

inline bool SetTodoPinned(Json* doc, const std::string& id, bool pinned, const std::string& nowIso) {
    Json* item = FindTodo(doc, id);
    if (!item) return false;
    item->set("pinned", Json(pinned));
    TouchTodos(doc, nowIso);
    return true;
}

inline bool ToggleTodoPinned(Json* doc, const std::string& id, const std::string& nowIso) {
    Json* item = FindTodo(doc, id);
    if (!item) return false;
    item->set("pinned", Json(!(*item)["pinned"].asBool()));
    TouchTodos(doc, nowIso);
    return true;
}

inline bool DeleteTodoFromDoc(Json* doc, const std::string& id, const std::string& nowIso) {
    if (!doc || id.empty()) return false;
    Json* list = doc->find("todos");
    if (!list || !list->isArray()) return false;
    Json kept = Json::Array();
    bool removed = false;
    for (const auto& t : list->items()) {
        if (t.isObject() && t["id"].asString() == id) {
            removed = true;
            continue;
        }
        kept.push(t);
    }
    if (!removed) return false;
    doc->set("todos", kept);
    TouchTodos(doc, nowIso);
    return true;
}

}  // namespace dc
