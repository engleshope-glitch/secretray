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

inline bool ValidTodoCatColor(const std::string& c) { return IsCatColorToken(c); }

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
        const std::string cc = CleanCatColor(c.color);
        item.set("color", Json(cc.empty() ? DefaultTodoCatColor(c.id) : cc));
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
    const std::string cc = CleanCatColor(color);
    c.color = cc.empty() ? "violet" : cc;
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
        const std::string cc = CleanCatColor(color);
        if (!cc.empty()) {
            c.color = cc;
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

// ── 반복·알림 (v1.0.35) ────────────────────────────────
//   김진현님 지시(2026-12-17, 단톡방 id 599) — 할일관리 v1.0.17 · 일정수첩 웹 v1.37 과 **같은 키·같은 규칙**.
//
//     "due": { "date":"2026-12-20", "repeat":"weekdays", "days":[1,3,5], "remind":{"at":"08:30"} }
//
//   · 반복은 없음·요일별·매월 셋뿐이다 — 매일은 요일별에서 월~일 일곱 칸 모두, 매주는 한 칸만.
//     예전 저장값(daily·weekly·everyOtherDay)도 **그대로 읽고** 다음 회차를 계산한다.
//   · 알림은 시계처럼 시:분 하나(remind.at). 예전 remind.before 는 마감 시각(하루 종일이면 09:00)에서
//     빼서 그 시각으로 보여 준다 — 창에서 확인을 누르면 at 으로 적힌다(사람이 보는 뜻은 그대로).
//   · days 는 요일별에서만 쓴다(다른 반복으로 바뀌면 키를 남기지 않는다).
inline std::string AsciiLower(std::string s) {
    for (char& c : s) {
        if (c >= 'A' && c <= 'Z') c = static_cast<char>(c - 'A' + 'a');
    }
    return s;
}

// 화면·저장에 쓰는 반복 값 — 모르면 `none`
inline std::string NormalizeTodoRepeat(const std::string& raw) {
    static const char* kWires[6] = {"none", "daily", "everyOtherDay", "weekly", "weekdays", "monthly"};
    const std::string v = AsciiLower(TrimTodo(raw));
    for (const char* w : kWires) {
        if (AsciiLower(w) == v) return w;
    }
    return "none";
}

inline bool TodoRepeatRepeats(const std::string& repeat) {
    return NormalizeTodoRepeat(repeat) != "none";
}

// "HH:mm" — 00:00 ~ 23:59
inline bool IsTodoClock(const std::string& s) {
    if (s.size() != 5 || s[2] != ':') return false;
    for (size_t i = 0; i < 5; i++) {
        if (i == 2) continue;
        if (s[i] < '0' || s[i] > '9') return false;
    }
    const int h = std::atoi(s.substr(0, 2).c_str());
    const int m = std::atoi(s.substr(3, 2).c_str());
    return h >= 0 && h <= 23 && m >= 0 && m <= 59;
}

// `HH:mm` 에서 분을 더하거나 뺄 때 — 하루를 넘어가면 00:00~23:59 로 돌린다.
inline std::string TodoClockShift(const std::string& base, int minutes) {
    const std::string b = IsTodoClock(base) ? base : "09:00";
    int total = std::atoi(b.substr(0, 2).c_str()) * 60 + std::atoi(b.substr(3, 2).c_str()) + minutes;
    total = ((total % 1440) + 1440) % 1440;
    char buf[8];
    std::snprintf(buf, sizeof(buf), "%02d:%02d", total / 60, total % 60);
    return buf;
}

// 마감 기준 시각 — due.time 이 없으면 하루 종일이라 그날 09:00 에서 센다(할일관리 TodoDue.at)
inline std::string TodoBaseClock(const Json& due) {
    const std::string t = TrimTodo(due["time"].asString());
    return IsTodoClock(t) ? t : "09:00";
}

// due.remind → 울리는 **시계 시각**. 알림이 없으면 빈 문자열.
inline std::string TodoAlertClockOf(const Json& due) {
    const Json& remind = due["remind"];
    if (!remind.isObject()) return "";
    const std::string at = TrimTodo(remind["at"].asString());
    if (IsTodoClock(at)) return at;
    const Json& before = remind["before"];
    long long minutes = -1;
    if (before.isNumber()) {
        minutes = before.asInt(-1);
    } else if (before.isString()) {
        const std::string v = TrimTodo(before.asString());
        bool digits = !v.empty();
        for (char c : v) {
            if (c < '0' || c > '9') digits = false;
        }
        if (digits) minutes = std::atoll(v.c_str());
    }
    if (minutes < 0 || minutes > 60LL * 24 * 60) return "";
    return TodoClockShift(TodoBaseClock(due), -static_cast<int>(minutes));
}

// days 배열 → 월→일 순서(1..7). 숫자·숫자 글자 모두 읽고 범위 밖·모르는 값은 버린다.
inline std::vector<int> ParseTodoDays(const Json& raw) {
    std::vector<int> out;
    if (!raw.isArray()) return out;
    for (size_t i = 0; i < raw.size(); i++) {
        const Json& item = raw.at(i);
        int day = -1;
        if (item.isNumber()) {
            day = static_cast<int>(item.asInt(-1));
        } else if (item.isString()) {
            const std::string v = TrimTodo(item.asString());
            bool digits = !v.empty();
            for (char c : v) {
                if (c < '0' || c > '9') digits = false;
            }
            if (digits) day = std::atoi(v.c_str());
        }
        if (day < 1 || day > 7) continue;
        bool seen = false;
        for (int d : out) {
            if (d == day) seen = true;
        }
        if (!seen) out.push_back(day);
    }
    std::sort(out.begin(), out.end());
    return out;
}

// 마감일의 요일(월=1 … 일=7)
inline int IsoWeekdayOf(const std::string& isoDate) {
    bool ok = false;
    const Date d = ParseIso(isoDate, &ok);
    if (!ok) return 0;
    const int w = WeekdayOf(d);
    return w == 0 ? 7 : w;
}

// 되풀이할 요일 — 요일별이고 고른 요일이 없으면 마감일의 요일 하나(언제나 월→일 순서)
inline std::vector<int> TodoRepeatDaysOf(const std::string& repeat, const std::vector<int>& days,
                                         const std::string& dueDate) {
    if (NormalizeTodoRepeat(repeat) != "weekdays") return std::vector<int>();
    std::vector<int> out = days;
    if (out.empty()) {
        const int own = IsoWeekdayOf(dueDate);
        if (own) out.push_back(own);
    }
    std::sort(out.begin(), out.end());
    return out;
}

// 고른 요일 이름 — `매일`(월~일 모두) · `평일` · `주말` · `월·수·금` (UTF-8)
inline std::string TodoWeekdayLabel(const std::vector<int>& days) {
    static const char* kNames[8] = {"", "월", "화", "수", "목", "금", "토", "일"};
    if (days.size() >= 7) return "매일";
    if (days.size() == 5 && days[0] == 1 && days[1] == 2 && days[4] == 5) return "평일";
    if (days.size() == 2 && days[0] == 6 && days[1] == 7) return "주말";
    std::string out;
    for (size_t i = 0; i < days.size(); i++) {
        if (i) out += "·";
        if (days[i] >= 1 && days[i] <= 7) out += kNames[days[i]];
    }
    return out;
}

// 반복 이름 — `매일` · `격일` · `매주` · `월·수·금` · `평일` · `매월`. 반복이 없으면 "".
inline std::string TodoRepeatLabelOf(const std::string& repeat, const std::vector<int>& days,
                                     const std::string& dueDate) {
    const std::string r = NormalizeTodoRepeat(repeat);
    if (r == "none") return "";
    if (r == "weekdays") return TodoWeekdayLabel(TodoRepeatDaysOf(r, days, dueDate));
    if (r == "daily") return "매일";
    if (r == "everyOtherDay") return "격일";
    if (r == "weekly") return "매주";
    return "매월";
}

// `⏰` 칩·목록의 한 줄 — `매일 · 08:30 알림` · `08:30 알림` · `반복 · 알림`(아무것도 없을 때)
inline std::string TodoExtraLabelOf(const std::string& repeat, const std::vector<int>& days,
                                    const std::string& dueDate, const std::string& alertClock) {
    std::string out = TodoRepeatLabelOf(repeat, days, dueDate);
    if (!alertClock.empty()) {
        if (!out.empty()) out += " · ";
        out += alertClock + " 알림";
    }
    return out.empty() ? "반복 · 알림" : out;
}

// 다음 회차 날짜 — [fromIso] **뒤**에 오는 반복일(반복이 없으면 "").
//   요일별은 고른 요일 중 [fromIso] 뒤에 처음 오는 요일이다(월·수·금이면 금 → 월).
inline std::string TodoNextRepeatDate(const std::string& repeatRaw, const std::vector<int>& days,
                                      const std::string& fromIso) {
    const std::string repeat = NormalizeTodoRepeat(repeatRaw);
    bool ok = false;
    const Date from = ParseIso(fromIso, &ok);
    if (!ok || repeat == "none") return "";
    if (repeat == "weekdays") {
        const std::vector<int> wanted = TodoRepeatDaysOf(repeat, days, fromIso);
        if (wanted.empty()) return "";
        for (int i = 1; i <= 7; i++) {
            const Date d = AddDays(from, i);
            const int w = WeekdayOf(d) == 0 ? 7 : WeekdayOf(d);
            for (int x : wanted) {
                if (x == w) return FormatIso(d);
            }
        }
        return "";
    }
    Date step = from;
    if (repeat == "daily") {
        step = AddDays(from, 1);
    } else if (repeat == "everyOtherDay") {
        step = AddDays(from, 2);
    } else if (repeat == "weekly") {
        step = AddDays(from, 7);
    } else if (repeat == "monthly") {
        // 매월 — 그 달에 없는 날은 그 달 마지막 날로 당긴다(1/31 → 2/28).
        int y = from.y, m = from.m + 1;
        if (m > 12) {
            m = 1;
            y++;
        }
        const int last = DaysInMonth(y, m);
        step = Date{y, m, from.d > last ? last : from.d};
    }
    return FormatIso(step);
}

// [todayIso] **뒤**의 첫 회차 날짜 — 반복이 없으면 "".
//   오늘보다 한참 지난 반복(3일 밀린 매일 할 일)도 오늘 뒤로 건너뛴다(할일관리 TodoRepeatPlan.nextDue).
inline std::string TodoNextDueDate(const std::string& repeat, const std::vector<int>& days,
                                   const std::string& dueDate, const std::string& todayIso) {
    if (!IsTodoDate(dueDate)) return "";
    std::string next = TodoNextRepeatDate(repeat, days, dueDate);
    int guard = 0;
    while (!next.empty() && !todayIso.empty() && next <= todayIso && guard < 400) {
        next = TodoNextRepeatDate(repeat, days, next);
        guard++;
    }
    if (next.empty()) return "";
    if (!todayIso.empty() && next <= todayIso) return "";
    return next;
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
    /* v1.0.35: 반복·알림 — 문서의 `due.repeat`·`due.days`·`due.remind` */
    std::string repeat = "none";        // none|daily|everyOtherDay|weekly|weekdays|monthly
    std::vector<int> repeatDays;        // 요일별에서만(월=1 … 일=7)
    std::string alertClock;             // 알림이 울리는 시:분("HH:mm"). 없으면 빈 값

    bool repeats() const { return TodoRepeatRepeats(repeat); }
    std::string repeatLabel() const { return TodoRepeatLabelOf(repeat, repeatDays, dueDate); }
    std::string extraLabel() const {
        return TodoExtraLabelOf(repeat, repeatDays, dueDate, alertClock);
    }
    bool hasExtras() const { return repeats() || !alertClock.empty(); }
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
        /* v1.0.35: 반복·알림 — due 안의 repeat·days·remind 를 읽는다 */
        const Json& dueBox = t["due"];
        if (dueBox.isObject()) {
            it.repeat = NormalizeTodoRepeat(dueBox["repeat"].asString());
            it.repeatDays = TodoRepeatDaysOf(it.repeat, ParseTodoDays(dueBox["days"]), it.dueDate);
            it.alertClock = TodoAlertClockOf(dueBox);
        }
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
    /* v1.0.35: 반복·알림 — `extrasSet` 이 참일 때만 due 에 쓴다.
       거짓이면 다른 앱이 적은 `repeat`·`days`·`remind` 를 **그대로 둔다**(모르는 값을 지우지 않는다). */
    bool extrasSet = false;
    std::string repeat = "none";
    std::vector<int> repeatDays;
    std::string alertClock;   // "HH:mm" — 빈 값이면 알림 없음
};

// 반복·알림 창(⏰)의 초안 (v1.0.35) — 창이 고른 값을 잠시 들고 있다가 저장할 때 [TodoInput] 으로 넘긴다.
//   앱(할일관리)의 RepeatChoices 와 같은 규칙으로 옮긴다:
//     daily  → 요일별 + 월~일 모두(목록에는 `매일`)
//     weekly → 요일별 + 마감일의 요일 한 칸
//     격일(everyOtherDay)은 요일로 나타낼 수 없어 칩 없이 그대로 둔다(그대로 저장된다).
struct TodoExtraDraft {
    std::string repeat = "none";
    std::vector<int> days;
    bool alertOn = false;
    std::string alertClock = "09:00";
};

inline TodoExtraDraft TodoExtraDraftFrom(const std::string& repeat, const std::vector<int>& days,
                                         const std::string& dueDate, const std::string& alertClock) {
    TodoExtraDraft d;
    const std::string r = NormalizeTodoRepeat(repeat);
    d.repeat = r;
    d.days = TodoRepeatDaysOf(r, days, dueDate);
    if (r == "daily") {
        d.repeat = "weekdays";
        d.days = {1, 2, 3, 4, 5, 6, 7};
    } else if (r == "weekly") {
        d.repeat = "weekdays";
        d.days = TodoRepeatDaysOf("weekdays", std::vector<int>(), dueDate);
    }
    d.alertOn = !alertClock.empty();
    d.alertClock = alertClock.empty() ? "09:00" : alertClock;
    return d;
}

// ── `due` 안의 반복·알림을 [in] 대로 적는다 (v1.0.35) ─────────
//   반복이 없으면 `repeat`·`days` 키를 남기지 않고, 알림이 없으면 `remind` 를 지운다.
//   `days` 는 요일별에서만 쓴다 — 고른 요일이 없으면 마감일의 요일 하나.
inline void WriteTodoExtras(Json* box, const TodoInput& in) {
    if (!box) return;
    const std::string repeat = NormalizeTodoRepeat(in.repeat);
    if (repeat == "none") {
        box->remove("repeat");
        box->remove("days");
    } else {
        box->set("repeat", Json(repeat));
        if (repeat == "weekdays") {
            const std::vector<int> days =
                TodoRepeatDaysOf(repeat, in.repeatDays, TrimTodo((*box)["date"].asString()));
            if (days.empty()) {
                box->remove("days");
            } else {
                Json arr = Json::Array();
                for (int d : days) arr.push(Json(d));
                box->set("days", arr);
            }
        } else {
            box->remove("days");
        }
    }
    if (IsTodoClock(in.alertClock)) {
        Json remind = Json::Object();
        remind.set("at", Json(in.alertClock));
        box->set("remind", remind);
    } else {
        box->remove("remind");
    }
}

// 문서의 `due` 를 [due] 로 바꾼다 — due 안의 다른 값(time·모르는 값)은 그대로 둔다.
//   [due] 가 비면 `due.date` 만 지우고, 남은 값이 없으면 `due` 키를 통째로 뺀다.
//   예전 판이 적은 `dueDate`·`endDate` 는 새로 쓰지 않는다(같은 값이 두 곳에 남지 않게).
//   v1.0.35: [in].extrasSet 이 참이면 due.repeat·days·remind 도 [in] 대로 다시 적는다.
inline void WriteTodoDates(Json* item, const TodoInput& in) {
    if (!item) return;
    const std::string start = IsTodoDate(TrimTodo(in.startDate)) ? TrimTodo(in.startDate) : std::string();
    if (start.empty()) {
        item->remove("startDate");
    } else {
        item->set("startDate", Json(start));
    }
    const std::string due = IsTodoDate(TrimTodo(in.dueDate)) ? TrimTodo(in.dueDate) : std::string();
    Json* box = item->find("due");
    if (!due.empty()) {
        if (box && box->isObject()) {
            box->set("date", Json(due));
        } else {
            Json obj = Json::Object();
            obj.set("date", Json(due));
            item->set("due", obj);
            box = item->find("due");
        }
        if (in.extrasSet) WriteTodoExtras(box, in);
    } else if (box && box->isObject()) {
        box->remove("date");
        /* 날짜가 없어지면 반복·알림도 함께 걷힌다(창에서 종료일을 끈 경우) */
        if (in.extrasSet) {
            box->remove("repeat");
            box->remove("days");
            box->remove("remind");
        }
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
    WriteTodoDates(item, in);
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
    (void)due;
    WriteTodoDates(&item, in);   /* v1.0.35: 시작일·종료일과 반복·알림을 한곳에서 적다 */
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

// ── 반복 할 일의 다음 회차 (v1.0.35) ───────────────────
//   반복은 "완료할 때 다음 회차를 새 할 일로 만든다"로 처리한다(할일관리 v1.0.12+ 와 같은 규칙).
//   끝낸 회차는 기록으로 남고, 다음 회차는 새 할 일이라 정렬·목록·동기화가 그대로 동작한다.
//   회차끼리 잇는 표시는 `series` — 처음 만든 할 일은 비어 있고, 자동으로 만든 회차는 원래 id 를 적는다.
//   그래서 완료를 **되돌리면** 방금 만든 회차를 정확히 찾아 거둔다(중복 회차 방지).
inline std::string TodoSeriesOf(const Json& item) {
    const std::string s = TrimTodo(item["series"].asString());
    return s.empty() ? item["id"].asString() : s;
}

// [todayIso] 뒤의 첫 회차 날짜 — 반복이 없거나 마감이 없으면 "".
inline std::string TodoNextOccurrenceDate(const Json& item, const std::string& todayIso) {
    const Json& due = item["due"];
    if (!due.isObject()) return "";
    const std::string repeat = NormalizeTodoRepeat(due["repeat"].asString());
    if (repeat == "none") return "";
    const std::string dueDate = TrimTodo(due["date"].asString());
    if (!IsTodoDate(dueDate)) return "";
    const std::vector<int> days = TodoRepeatDaysOf(repeat, ParseTodoDays(due["days"]), dueDate);
    return TodoNextDueDate(repeat, days, dueDate, todayIso);
}

// [item] 을 완료했을 때 새로 만들 **다음 회차 할 일**. 반복이 아니면 false.
//   제목·분류·중요·메모·시작일과 모르는 필드는 그대로 두고, id·적은 시각·마감일만 새로 준다.
inline bool AddTodoOccurrence(Json* doc, Json* item, const std::string& todayIso,
                              const std::string& nowIso) {
    if (!doc || !item) return false;
    const std::string next = TodoNextOccurrenceDate(*item, todayIso);
    if (next.empty()) return false;
    Json* list = doc->find("todos");
    if (!list || !list->isArray() || list->size() >= kTodoMax) return false;
    Json copy = *item;
    const std::string series = TodoSeriesOf(*item);
    copy.set("id", Json(NewTodoId()));
    copy.set("done", Json(false));
    copy.set("createdAt", Json(nowIso));
    copy.set("series", Json(series));
    copy.remove("doneAt");
    Json* box = copy.find("due");
    if (box && box->isObject()) box->set("date", Json(next));
    list->push(copy);
    TouchTodos(doc, nowIso);
    return true;
}

// 완료를 **되돌릴 때** 자동으로 만들었던 다음 회차를 거둔다(같은 series·같은 날짜·같은 제목이고 아직 안 끝난 것만).
inline int RevokeTodoOccurrence(Json* doc, const Json& item, const std::string& todayIso,
                                const std::string& nowIso) {
    if (!doc) return 0;
    const std::string next = TodoNextOccurrenceDate(item, todayIso);
    if (next.empty()) return 0;
    Json* list = doc->find("todos");
    if (!list || !list->isArray()) return 0;
    const std::string series = TodoSeriesOf(item);
    const std::string selfId = item["id"].asString();
    const std::string text = CleanTodoText(item["text"].asString());
    Json kept = Json::Array();
    int removed = 0;
    for (const auto& other : list->items()) {
        bool drop = false;
        if (other.isObject() && other["id"].asString() != selfId && !other["done"].asBool()) {
            const Json& due = other["due"];
            if (due.isObject() && TrimTodo(due["date"].asString()) == next &&
                TodoSeriesOf(other) == series && CleanTodoText(other["text"].asString()) == text) {
                drop = true;
            }
        }
        if (drop) {
            removed++;
            continue;
        }
        kept.push(other);
    }
    if (removed > 0) {
        doc->set("todos", kept);
        TouchTodos(doc, nowIso);
    }
    return removed;
}

// 완료 켜고 끄기 — 반복 할 일이면 다음 회차를 만들거나 거둔다.
//   [todayIso] 는 사람이 사는 곳의 오늘(YYYY-MM-DD). 비었으면 [nowIso] 의 날짜를 쓴다.
inline bool ToggleTodoDone(Json* doc, const std::string& id, const std::string& nowIso,
                           const std::string& todayIso = std::string()) {
    Json* item = FindTodo(doc, id);
    if (!item) return false;
    const bool done = !(*item)["done"].asBool();
    item->set("done", Json(done));
    const std::string today = IsTodoDate(TrimTodo(todayIso))
                                  ? TrimTodo(todayIso)
                                  : nowIso.substr(0, 10);
    if (done) {
        AddTodoOccurrence(doc, item, today, nowIso);
    } else {
        /* item 은 목록 배열 안을 가리킨다 — 거두기는 사본으로 처리해 포인터가 흔들리지 않게 한다. */
        const Json snapshot = *item;
        RevokeTodoOccurrence(doc, snapshot, today, nowIso);
    }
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

// ── v1.0.38: 보관함(todoTrash) ────────────────────────
//   일정수첩 웹 v1.35 · 할일관리 v1.0.11 APK 와 **같은 문서 키·같은 모양**.
//     "todoTrash": [ { …할 일 필드 그대로…, "deletedAt": "2026-12-18T05:00:00.000Z" }, … ]
//   · 지운 할 일은 todos[] 에서 빠지고 deletedAt 을 붙여 여기로 옮긴다(최근에 지운 것이 먼저).
//   · 보관함은 할 일과 **같은 영역**이다 — 새 도메인 시각을 만들지 않고 meta.domains.todos 를 함께 쓴다.
//   · 빈 보관함도 `[]` 로 남긴다 — '비웠다'는 사실이 클라우드까지 가야 다른 기기에서 되살아나지 않는다.
//   · 목록에 있는 id 는 보관함에서 뺀다(같은 항목이 양쪽에 있으면 안 된다).
inline const char* const kTodoTrashKey = "todoTrash";

inline bool TodoTrashEntryValid(const Json& e) {
    if (!e.isObject()) return false;
    if (e["id"].asString().empty()) return false;
    if (CleanTodoText(e["text"].asString()).empty()) return false;
    return true;
}

// 최근에 지운 것이 먼저. 지운 시각이 같으면 id 내림차순(일정수첩 sSortTrash·APK TodoTrash.sorted).
inline std::vector<Json> TodoTrashSorted(std::vector<Json> list) {
    std::stable_sort(list.begin(), list.end(), [](const Json& a, const Json& b) {
        const std::string ta = a["deletedAt"].asString();
        const std::string tb = b["deletedAt"].asString();
        if (ta != tb) return ta > tb;
        return a["id"].asString() > b["id"].asString();
    });
    return list;
}

// 목록(todos[])에 있는 id 들.
inline std::vector<std::string> TodoLiveIdsOf(const Json& doc) {
    std::vector<std::string> out;
    const Json& list = doc["todos"];
    if (list.isArray()) {
        for (const auto& t : list.items()) {
            if (t.isObject()) {
                const std::string id = t["id"].asString();
                if (!id.empty()) out.push_back(id);
            }
        }
    }
    return out;
}

// 문서의 보관함 목록(최근에 지운 것이 먼저) — 잘못된 원소·중복 id·목록에 있는 id 는 건너뛴다.
inline std::vector<Json> TodoTrashEntriesOf(const Json& doc) {
    std::vector<Json> out;
    std::vector<std::string> seen;
    const std::vector<std::string> live = TodoLiveIdsOf(doc);
    const Json& arr = doc[kTodoTrashKey];
    if (arr.isArray()) {
        for (const auto& e : arr.items()) {
            if (out.size() >= kTodoMax) break;
            if (!TodoTrashEntryValid(e)) continue;
            const std::string id = e["id"].asString();
            if (std::find(live.begin(), live.end(), id) != live.end()) continue;
            if (std::find(seen.begin(), seen.end(), id) != seen.end()) continue;
            seen.push_back(id);
            out.push_back(e);
        }
    }
    return TodoTrashSorted(out);
}

// 보관함 배열을 [entries] 로 다시 쓴다(정렬·최대 개수·빈 배열도 남긴다).
inline void WriteTodoTrash(Json* doc, const std::vector<Json>& entries) {
    if (!doc) return;
    const std::vector<Json> sorted = TodoTrashSorted(entries);
    Json arr = Json::Array();
    for (size_t i = 0; i < sorted.size() && i < kTodoMax; i++) arr.push(sorted[i]);
    doc->set(kTodoTrashKey, arr);
}

inline int TodoTrashCount(const Json& doc) {
    return static_cast<int>(TodoTrashEntriesOf(doc).size());
}

// 보관함에 뭔가 들어 있는가 — 할 일이 마지막 하나까지 지워진 "의도한 빈 목록"을 구분할 때 쓴다.
inline bool HasTodoTrash(const Json& doc) {
    return !TodoTrashEntriesOf(doc).empty();
}

// 보관함으로 옮긴다 — todos[] 에서 빼고 deletedAt 을 붙여 todoTrash[] 에 넣는다.
inline bool MoveTodoToTrash(Json* doc, const std::string& id, const std::string& nowIso) {
    if (!doc || id.empty()) return false;
    Json* list = doc->find("todos");
    if (!list || !list->isArray()) return false;
    Json kept = Json::Array();
    bool removed = false;
    Json moved;
    for (const auto& t : list->items()) {
        if (t.isObject() && t["id"].asString() == id) {
            if (!removed) moved = t;
            removed = true;
            continue;
        }
        kept.push(t);
    }
    if (!removed) return false;
    doc->set("todos", kept);
    Json entry = moved;
    entry.set("deletedAt", Json(nowIso));
    std::vector<Json> next;
    for (const auto& e : TodoTrashEntriesOf(*doc)) {
        if (e["id"].asString() != id) next.push_back(e);
    }
    next.push_back(entry);
    WriteTodoTrash(doc, next);
    TouchTodos(doc, nowIso);
    return true;
}

// 보관함에서 목록으로 되살린다 — 목록이 가득 차면 false(일정수첩·APK 와 같이 복구 실패).
inline bool RestoreTodoFromTrash(Json* doc, const std::string& id, const std::string& nowIso) {
    if (!doc || id.empty()) return false;
    const std::vector<Json> trash = TodoTrashEntriesOf(*doc);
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
    if (TodoItemsOf(*doc).size() >= kTodoMax) return false;
    Json item = entry;
    item.remove("deletedAt");
    Json nextTodos = Json::Array();
    nextTodos.push(item);
    const Json& todos = (*doc)["todos"];
    if (todos.isArray()) {
        for (const auto& t : todos.items()) nextTodos.push(t);
    }
    doc->set("todos", nextTodos);
    WriteTodoTrash(doc, rest);
    TouchTodos(doc, nowIso);
    return true;
}

// 보관함에서 한 건을 영구 삭제한다(되돌릴 수 없다).
inline bool PurgeTodoFromTrash(Json* doc, const std::string& id, const std::string& nowIso) {
    if (!doc || id.empty()) return false;
    const std::vector<Json> trash = TodoTrashEntriesOf(*doc);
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
    WriteTodoTrash(doc, rest);
    TouchTodos(doc, nowIso);
    return true;
}

// 보관함 전체 비우기 — 빈 배열(`[]`)로 남긴다.
inline int PurgeAllTodoTrash(Json* doc, const std::string& nowIso) {
    if (!doc) return 0;
    const int n = TodoTrashCount(*doc);
    if (n == 0) return 0;
    WriteTodoTrash(doc, std::vector<Json>());
    TouchTodos(doc, nowIso);
    return n;
}

// 내려받은 원격 문서를 받아들일 때의 보관함.
//   원격이 키를 갖고 있으면 원격 보관함을 따른다(영구 삭제가 되살아나지 않게).
//   원격에 키가 아예 없으면(이 기능을 모르는 앱이 저장하며 떨어뜨린 것) 이 PC 보관함을 살린다.
inline void AdoptTodoTrashFromRemote(Json* local, const Json& remote) {
    if (!local || !remote.isObject()) return;
    if (remote.has(kTodoTrashKey) && remote[kTodoTrashKey].isArray()) {
        std::vector<Json> out;
        std::vector<std::string> seen;
        const std::vector<std::string> live = TodoLiveIdsOf(*local);
        const Json& arr = remote[kTodoTrashKey];
        for (const auto& e : arr.items()) {
            if (out.size() >= kTodoMax) break;
            if (!TodoTrashEntryValid(e)) continue;
            const std::string id = e["id"].asString();
            if (std::find(live.begin(), live.end(), id) != live.end()) continue;
            if (std::find(seen.begin(), seen.end(), id) != seen.end()) continue;
            seen.push_back(id);
            out.push_back(e);
        }
        WriteTodoTrash(local, out);
        return;
    }
    if (local->has(kTodoTrashKey)) {
        // 목록에 있는 id 는 빼고 이 PC 보관함을 그대로 둔다.
        WriteTodoTrash(local, TodoTrashEntriesOf(*local));
    }
}

// 올릴 때 — 목록에 있는 id 를 뺀 보관함 배열(정렬·최대).
inline Json TodoTrashArrayFrom(const Json& doc) {
    Json arr = Json::Array();
    for (const auto& e : TodoTrashEntriesOf(doc)) arr.push(e);
    return arr;
}

// 문서의 `due.repeat`·`due.days`·`due.remind` 를 보존하는 기존 규칙은 그대로이고,
// 여기서는 삭제만 보관함으로 옮긴다(일정수첩 웹 sTrashItem · 할일관리 TodoTrash.add).
inline bool DeleteTodoFromDoc(Json* doc, const std::string& id, const std::string& nowIso) {
    return MoveTodoToTrash(doc, id, nowIso);
}

}  // namespace dc
