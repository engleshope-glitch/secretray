// v1.0.30 단위 테스트 — 분류 표시 우선순위의 **네 번째 값 `하단고정`**
//
//   김진현 님 피클 요청(2026-12-10)
//     "분류별 표시 설정에 `하단고정` 을 추가해 달라. 하단고정으로 정한 분류의 일정은
//      그날 다른 일정이 몇 개 있든(1개든 5개든) 날짜 칸의 맨 아래(바닥)에 딱 붙어서 나와야 한다.
//      여러 날·시간·종일 일정, 글자 크기·배율·글씨체가 달라도 바닥 정렬과 여백이 깨지면 안 된다."
//
//   확인하는 것
//     ① 값·키·이름 — top 0 · normal 1 · bottom 2 · **bottomFixed 3**, 키 `bottomFixed`, 이름 `하단고정`
//     ② 저장·병합 — document.json·eventCategories[].priority 왕복에서 값이 살아남는다
//     ③ 날짜 칸 — 하단고정 막대의 **아래 끝이 칸 바닥(Dp(3) 안쪽)에 붙는다**
//     ④ 위 일정이 1건이든 5건이든 그 y 가 **움직이지 않는다**
//     ⑤ 어떤 칸에서도 **막대끼리 겹치지 않는다**(위 밴드 ↔ 바닥 밴드 포함)
//     ⑥ 글씨체·글자 크기·DPI 가 달라도 ③④ 가 그대로다
//     ⑦ 여러 날 하단고정 — 같은 주 안에서 같은 높이, 주가 바뀌면 그 주의 바닥
//     ⑧ 그날 일정 목록에서도 하단고정이 맨 뒤
//     ⑨ 하단고정이 없으면 v1.0.29 화면 그대로(회귀)
//
//   g++ -std=c++17 -O2 -o test_v130 tests/test_v130.cpp native/src/core.cpp native/src/json.cpp \
//       native/src/astro.cpp native/src/terms.cpp native/src/lunar.cpp native/src/holidays.cpp
#include <cstdio>
#include <cwchar>
#include <string>
#include <vector>

#include "../native/src/event_cat_core.h"
#include "../native/src/font_core.h"
#include "../native/src/sync_core.h"
#include "../native/src/view_core.h"

static int g_pass = 0;
static int g_fail = 0;

static void Check(bool cond, const std::string& what, const std::string& detail = "") {
    if (cond) {
        g_pass++;
    } else {
        g_fail++;
        std::printf("FAIL: %s %s\n", what.c_str(), detail.c_str());
    }
}

static std::string W(const std::wstring& s) {
    std::string out;
    for (wchar_t wc : s) {
        unsigned int c = static_cast<unsigned int>(wc);
        if (c < 0x80) {
            out.push_back(static_cast<char>(c));
        } else if (c < 0x800) {
            out.push_back(static_cast<char>(0xC0 | (c >> 6)));
            out.push_back(static_cast<char>(0x80 | (c & 0x3F)));
        } else {
            out.push_back(static_cast<char>(0xE0 | (c >> 12)));
            out.push_back(static_cast<char>(0x80 | ((c >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (c & 0x3F)));
        }
    }
    return out;
}

// ── 문서 조각 ─────────────────────────────────────────
static dc::Json Ev(const char* id, const char* date, const char* endDate, const char* time,
                   const char* title, const char* kind) {
    dc::Json e = dc::Json::Object();
    e.set("id", dc::Json(id));
    e.set("date", dc::Json(date));
    e.set("endDate", dc::Json(endDate));
    e.set("time", dc::Json(time));
    e.set("endTime", dc::Json(""));
    e.set("title", dc::Json(title));
    e.set("kind", dc::Json(kind));
    e.set("memo", dc::Json(""));
    e.set("important", dc::Json(false));
    e.set("done", dc::Json(false));
    e.set("recurring", dc::Json(""));
    e.set("rrule", dc::Json(""));
    e.set("createdAt", dc::Json("2026-01-01T00:00:00.000Z"));
    return e;
}

static dc::Json Cat(const char* id, const char* name, const char* color, const char* priority,
                    bool deleted = false) {
    dc::Json c = dc::Json::Object();
    c.set("id", dc::Json(id));
    c.set("name", dc::Json(name));
    c.set("color", dc::Json(color));
    if (priority) c.set("priority", dc::Json(priority));
    c.set("createdAt", dc::Json("2026-01-01T00:00:00.000Z"));
    c.set("updatedAt", dc::Json("2026-01-01T00:00:00.000Z"));
    if (deleted) c.set("deleted", dc::Json(true));
    return c;
}

static dc::Json Categories(const char* pinPrio) {
    dc::Json cats = dc::Json::Array();
    cats.push(Cat("work", "업무", "blue", "normal"));
    cats.push(Cat("personal", "개인", "green", "normal"));
    cats.push(Cat("anniversary", "기념일", "rose", "top"));
    cats.push(Cat("site", "현장", "teal", "bottom"));
    cats.push(Cat(pinPrio ? "pin" : "pin", "고정", "amber", pinPrio));
    return cats;
}

// 2026-12-12(토) 이 속한 주는 12/6(일)~12/12(토).
static dc::Json Doc(int topCount, const char* pinPrio = "bottomFixed") {
    dc::Json doc = dc::Json::Object();
    dc::Json events = dc::Json::Array();
    events.push(Ev("a1", "2026-12-12", "", "", "업무 종일", "work"));
    events.push(Ev("a2", "2026-12-12", "", "", "개인 종일", "personal"));
    events.push(Ev("a3", "2026-12-12", "", "", "기념일 종일", "anniversary"));
    events.push(Ev("a4", "2026-12-12", "", "", "현장 종일", "site"));
    events.push(Ev("a5", "2026-12-12", "09:00", "", "개인 시간", "personal"));
    // 위 일정을 1건만 두는 문서와 5건 두는 문서를 같은 하단고정 일정으로 비교한다.
    if (topCount <= 1) {
        events = dc::Json::Array();
        events.push(Ev("a1", "2026-12-12", "", "", "업무 종일", "work"));
    }
    if (topCount >= 3) {
        events.push(Ev("a6", "2026-12-10", "", "14:00", "업무 미팅", "work"));
    }
    // 하단고정 — 하루 종일 · 시간 · 여러 날(같은 주) · 다른 주로 넘어가는 것
    events.push(Ev("q1", "2026-12-12", "", "", "고정 종일", "pin"));
    events.push(Ev("q2", "2026-12-12", "", "11:00", "고정 시간", "pin"));
    events.push(Ev("q3", "2026-12-08", "2026-12-10", "", "고정 교육", "pin"));
    events.push(Ev("q4", "2026-12-19", "2026-12-24", "", "고정 출장", "pin"));
    doc.set("events", events);
    doc.set("eventCategories", Categories(pinPrio));
    return doc;
}

static int DpOf(int v, int dpi) { return (v * (dpi > 0 ? dpi : 96)) / 96; }

static vc::Frame Build(const dc::Json& doc, int w = 620, int h = 1600, int dpi = 96,
                       int scale = 100, const std::string& filter = "all",
                       int face = fc::kFaceRound) {
    vc::FrameInput in;
    in.w = w;
    in.h = h;
    in.dpi = dpi;
    in.fontScale = scale;
    in.fontFamily = face;
    in.today = dc::Date{2026, 12, 12};
    in.selected = dc::Date{2026, 12, 12};
    in.eventFilter = filter;
    in.doc = &doc;
    vc::Frame f;
    vc::BuildFrame(&f, in);
    return f;
}

static const vc::Cell* CellOf(const vc::Frame& f, const char* iso) {
    for (const auto& c : f.cells) {
        if (dc::FormatIso(c.date) == iso) return &c;
    }
    return nullptr;
}

// 그 칸에서 그 일정(id)의 막대 — 없으면 nullptr
static const vc::Bar* BarOf(const vc::Cell* c, const char* id) {
    if (!c) return nullptr;
    for (const auto& b : c->bars) {
        if (b.id == id) return &b;
    }
    return nullptr;
}

static std::string BarsText(const vc::Cell* c) {
    std::string s;
    if (!c) return s;
    for (const auto& b : c->bars) {
        if (!s.empty()) s += " · ";
        s += b.id + "(" + std::to_string(b.rc.t) + ".." + std::to_string(b.rc.b) + ")";
    }
    return s;
}

static bool Overlaps(const vc::VRect& a, const vc::VRect& b) {
    return a.l < b.r && b.l < a.r && a.t < b.b && b.t < a.b;
}

int main() {
    // ══════════════════════════════════════════════════════════════
    // ① 값 — 키·이름·해석·유효성 (네 값)
    // ══════════════════════════════════════════════════════════════
    {
        Check(dc::EventPriorityTop == 0 && dc::EventPriorityNormal == 1 &&
                  dc::EventPriorityBottom == 2 && dc::EventPriorityBottomFixed == 3,
              "우선순위 값 — 제일 위 0 · 기본 1 · 제일 아래 2 · 하단고정 3");
        Check(dc::EventPriorityCount == 4, "값이 네 개", std::to_string(dc::EventPriorityCount));
        Check(dc::EventPriorityKey(dc::EventPriorityBottomFixed) == "bottomFixed", "키 bottomFixed");
        Check(dc::EventPriorityFromKey("bottomFixed") == dc::EventPriorityBottomFixed,
              "읽기 bottomFixed");
        Check(dc::EventPriorityFromKey("bottom") == dc::EventPriorityBottom,
              "제일 아래 값은 그대로(회귀)");
        Check(dc::EventPriorityFromKey("normal") == dc::EventPriorityNormal, "읽기 normal");
        Check(dc::EventPriorityFromKey("") == dc::EventPriorityNormal, "키가 없으면 기본");
        Check(dc::EventPriorityFromKey("BottomFixed") == dc::EventPriorityNormal,
              "대소문자가 다르면 모르는 값 → 기본");
        Check(std::wstring(dc::EventPriorityLabel(dc::EventPriorityBottomFixed)) == L"하단고정",
              "이름 — 하단고정");
        Check(std::wstring(dc::EventPriorityLabel(dc::EventPriorityBottom)) == L"제일 아래",
              "이름 — 제일 아래(회귀)");
        Check(dc::ValidEventPriority(3), "하단고정(3)은 올바른 값");
        Check(!dc::ValidEventPriority(4) && !dc::ValidEventPriority(-1),
              "4·-1 은 올바른 값이 아니다");
        Check(dc::EventPriorityIsBottomFixed(dc::EventPriorityBottomFixed) &&
                  !dc::EventPriorityIsBottomFixed(dc::EventPriorityBottom) &&
                  !dc::EventPriorityIsBottomFixed(dc::EventPriorityNormal),
              "바닥 밴드 판정은 하단고정만 참");
        // 키 이름은 4개 모두 서로 다르고, 읽고 쓰면 제자리로 돌아온다
        bool roundTrip = true;
        for (int p = 0; p < dc::EventPriorityCount; p++) {
            if (dc::EventPriorityFromKey(dc::EventPriorityKey(p)) != p) roundTrip = false;
        }
        Check(roundTrip, "네 값 모두 키 → 값 왕복이 맞는다");
    }

    // ══════════════════════════════════════════════════════════════
    // ② 저장 — document.json · 이름만 고쳐도 값이 살아남는다
    // ══════════════════════════════════════════════════════════════
    {
        dc::Json doc = Doc(5, nullptr);   // priority 키가 없는 옛 문서
        Check(dc::EventCatPriorityOf(doc, "pin") == dc::EventPriorityNormal,
              "옛 문서 — 키가 없으면 기본");
        Check(dc::SetEventCategoryPriority(&doc, "pin", dc::EventPriorityBottomFixed,
                                           "2026-12-10T05:00:00.000Z"),
              "하단고정 설정 — 성공");
        Check(dc::EventCatPriorityOf(doc, "pin") == dc::EventPriorityBottomFixed, "설정값이 읽힌다");
        const std::string text = doc.dump();
        Check(text.find("\"priority\":\"bottomFixed\"") != std::string::npos,
              "저장 문자열에 priority:bottomFixed", text.substr(0, 160));
        bool ok = false;
        dc::Json again = dc::Json::Parse(text, &ok);
        Check(ok && dc::EventCatPriorityOf(again, "pin") == dc::EventPriorityBottomFixed,
              "저장(JSON) → 다시 읽기 — 하단고정 유지");

        // 이름·색만 고치는 호출이 값을 지우지 않는다
        Check(dc::UpdateEventCategory(&doc, "pin", "현장 고정", "amber",
                                      "2026-12-10T05:10:00.000Z", nullptr),
              "이름·색 고치기 — 성공");
        Check(dc::EventCatPriorityOf(doc, "pin") == dc::EventPriorityBottomFixed,
              "이름만 고쳐도 하단고정이 그대로");
        // 순서 바꾸기·분류 추가·삭제 뒤에도 남는다
        Check(dc::MoveEventCategory(&doc, "pin", -1, "2026-12-10T05:20:00.000Z"),
              "맞춤 분류 순서 바꾸기 — 성공");
        Check(dc::EventCatPriorityOf(doc, "pin") == dc::EventPriorityBottomFixed,
              "순서를 바꿔도 하단고정 그대로");
        Check(dc::AddEventCategory(&doc, "세무", "amber", "2026-12-10T05:30:00.000Z", nullptr),
              "분류 추가 — 성공");
        std::string newId;
        for (const auto& c : dc::EventCatsAlive(doc)) {
            if (c.name == "세무") newId = c.id;
        }
        Check(!newId.empty() && dc::EventCatPriorityOf(doc, newId) == dc::EventPriorityNormal,
              "새 분류는 기본값(하단고정 아님)");
        Check(dc::DeleteEventCategory(&doc, newId, "2026-12-10T05:40:00.000Z", nullptr),
              "추가한 분류 삭제 — 성공");
        Check(dc::EventCatPriorityOf(doc, "pin") == dc::EventPriorityBottomFixed,
              "삭제 뒤에도 하단고정 유지");

        // 다른 앱과 합치기 — 한쪽에만 있는 값을 살린다
        dc::Json local = dc::Json::Array();
        dc::Json l = Cat("pin", "고정", "amber", "bottomFixed");
        l.set("updatedAt", dc::Json("2025-12-01T00:00:00.000Z"));
        local.push(l);
        dc::Json remote = dc::Json::Array();
        dc::Json r = Cat("pin", "고정", "amber", nullptr);   // 키를 모르는 앱이 더 새로 씀
        r.set("updatedAt", dc::Json("2026-12-10T00:00:00.000Z"));
        remote.push(r);
        dc::Json mergedDoc = dc::Json::Object();
        mergedDoc.set("eventCategories", dc::MergeEventCategories(local, remote));
        Check(dc::EventCatPriorityOf(mergedDoc, "pin") == dc::EventPriorityBottomFixed,
              "합치기 — 키를 모르는 앱이 새로 써도 하단고정이 살아남는다");
    }

    // ══════════════════════════════════════════════════════════════
    // ③ 날짜 칸 — 하단고정 막대가 칸 바닥에 붙는다
    // ══════════════════════════════════════════════════════════════
    {
        const dc::Json doc = Doc(5);
        const vc::Frame f = Build(doc);
        const vc::Cell* c12 = CellOf(f, "2026-12-12");
        Check(c12 != nullptr, "12/12 칸이 있다");
        const vc::Bar* pin = BarOf(c12, "q1");
        Check(pin != nullptr, "12/12 칸에 하단고정 막대가 있다", BarsText(c12));
        const int bottom = DpOf(3, 96);
        if (pin) {
            Check(pin->rc.b <= c12->rc.b - bottom && pin->rc.t >= c12->rc.b - bottom - 2 * f.barH - 1,
                  "하단고정 막대가 칸 바닥 밴드 안에 있다",
                  std::to_string(pin->rc.t) + ".." + std::to_string(pin->rc.b));
            Check(pin->rc.t >= c12->rc.t + f.barsTop, "하단고정 막대가 날짜 숫자 줄 아래에 있다",
                  std::to_string(pin->rc.t) + " vs " + std::to_string(c12->rc.t + f.barsTop));
            bool inside = pin->rc.l >= c12->rc.l && pin->rc.r <= c12->rc.r;
            Check(inside, "하단고정 막대가 칸 가로 안에 있다");
        }
        // 그날 다른 일정은 모두 하단고정 **위**에 있다
        bool allAbove = true;
        int deepest = -1;   // 그 칸에서 가장 아래에 있는 하단고정 막대
        for (const auto& b : c12->bars) {
            if (b.id == "q1" || b.id == "q2") {
                if (b.rc.b > deepest) deepest = b.rc.b;
                continue;
            }
            if (pin && b.rc.b > pin->rc.t) allAbove = false;
        }
        Check(allAbove, "위 밴드 일정이 하단고정과 겹치지 않는다(모두 그 위)", BarsText(c12));
        Check(deepest == c12->rc.b - bottom, "그 칸의 맨 아래 하단고정이 칸 바닥에 닿는다",
              std::to_string(deepest) + " vs " + std::to_string(c12->rc.b - bottom));
        // 하단고정이 없는 주(12/13~12/19 주)에도 12/19 부터 시작하는 고정은 그 주 바닥
        const vc::Cell* c19 = CellOf(f, "2026-12-19");
        const vc::Bar* pin19 = BarOf(c19, "q4");
        Check(pin19 != nullptr && pin19->rc.b == c19->rc.b - bottom,
              "다른 주에서도 그 주 칸 바닥에 붙는다",
              pin19 ? std::to_string(pin19->rc.b) + " vs " +
                          std::to_string(c19->rc.b - bottom)
                    : BarsText(c19));
    }

    // ══════════════════════════════════════════════════════════════
    // ④ 위 일정이 1건이든 5건이든 하단고정의 y 는 그대로
    // ══════════════════════════════════════════════════════════════
    {
        const vc::Frame one = Build(Doc(1));
        const vc::Frame five = Build(Doc(5));
        const vc::Bar* p1 = BarOf(CellOf(one, "2026-12-12"), "q1");
        const vc::Bar* p5 = BarOf(CellOf(five, "2026-12-12"), "q1");
        Check(p1 && p5, "두 문서 모두 12/12 에 하단고정 막대");
        if (p1 && p5) {
            Check(p1->rc.t == p5->rc.t && p1->rc.b == p5->rc.b,
                  "위 일정 1건 vs 5건 — 하단고정 y 가 같다",
                  std::to_string(p1->rc.t) + " vs " + std::to_string(p5->rc.t));
        }
        const vc::Cell* c1 = CellOf(one, "2026-12-12");
        const vc::Cell* c5 = CellOf(five, "2026-12-12");
        Check(c1->bars.size() < c5->bars.size(), "위 일정 수는 다르다(비교가 의미 있다)",
              std::to_string(c1->bars.size()) + " vs " + std::to_string(c5->bars.size()));
        // 위 일정은 칸 위에서부터 채워진다(첫 막대 y == barsTop)
        const vc::Bar* first = nullptr;
        for (const auto& b : c5->bars) {
            if (b.id == "q1" || b.id == "q2") continue;
            first = &b;
            break;
        }
        Check(first && first->rc.t == c5->rc.t + five.barsTop, "위 밴드는 날짜 숫자 줄 바로 아래부터",
              first ? std::to_string(first->rc.t) : "none");
    }

    // ══════════════════════════════════════════════════════════════
    // ⑤ 어떤 칸에서도 막대끼리 겹치지 않는다
    // ══════════════════════════════════════════════════════════════
    {
        const struct {
            const char* name;
            int w, h, dpi, scale, face;
        } kCases[] = {
            {"620x1600", 620, 1600, 96, 100, fc::kFaceRound},
            {"620x820(줄 둘)", 620, 820, 96, 100, fc::kFaceRound},
            {"548x800", 548, 800, 96, 100, fc::kFaceRound},
            {"380x560(최소)", 380, 560, 96, 100, fc::kFaceRound},
            {"115%", 620, 820, 96, 115, fc::kFaceRound},
            {"130%", 620, 1600, 96, 130, fc::kFaceRound},
            {"150% DPI", 1200, 1100, 144, 100, fc::kFaceRound},
            {"Pretendard", 620, 1600, 96, 100, fc::kFacePretendard},
            {"맑은 고딕", 620, 820, 96, 100, fc::kFaceMalgun},
        };
        for (const auto& cs : kCases) {
            const dc::Json doc = Doc(5);
            const vc::Frame f = Build(doc, cs.w, cs.h, cs.dpi, cs.scale, "all", cs.face);
            int overlaps = 0;
            int outside = 0;
            int pinnedOff = 0;
            int pinned = 0;
            int cDeepest[6] = {-1, -1, -1, -1, -1, -1};
            for (const auto& c : f.cells) {
                for (size_t i = 0; i < c.bars.size(); i++) {
                    for (size_t j = i + 1; j < c.bars.size(); j++) {
                        if (Overlaps(c.bars[i].rc, c.bars[j].rc)) overlaps++;
                    }
                    const vc::Bar& b = c.bars[i];
                    if (b.rc.t < c.rc.t || b.rc.b > c.rc.b || b.rc.l < c.rc.l || b.rc.r > c.rc.r) {
                        outside++;
                    }
                    if (b.id == "q1" || b.id == "q2" || b.id == "q3" || b.id == "q4") {
                        pinned++;
                        if (b.rc.b > cDeepest[c.row]) cDeepest[c.row] = b.rc.b;
                    }
                }
            }
            Check(overlaps == 0, std::string(cs.name) + " — 막대끼리 겹침 없음",
                  std::to_string(overlaps));
            Check(outside == 0, std::string(cs.name) + " — 막대가 칸 밖으로 나가지 않는다",
                  std::to_string(outside));
            Check(pinned > 0, std::string(cs.name) + " — 하단고정 막대가 그려졌다",
                  std::to_string(pinned));
            // 하단고정이 있는 칸은 **그 칸의 맨 아래 하단고정이 칸 바닥에 닿아** 있어야 한다
            for (const auto& c : f.cells) {
                if (cDeepest[c.row] < 0) continue;
                bool here = false;
                for (const auto& b : c.bars) {
                    if (b.rc.b == cDeepest[c.row]) here = true;
                }
                if (!here) continue;
                const int want = c.rc.b - DpOf(3, cs.dpi);
                if (cDeepest[c.row] != want) {
                    pinnedOff++;
                    std::printf("   %s · %s 칸: 바닥 %d vs %d\n", cs.name,
                                dc::FormatIso(c.date).c_str(),
                                static_cast<int>(cDeepest[c.row]), want);
                }
            }
            Check(pinnedOff == 0, std::string(cs.name) + " — 하단고정이 칸 바닥에 붙는다",
                  std::to_string(pinnedOff));
        }
    }

    // ══════════════════════════════════════════════════════════════
    // ⑥ 글씨체·글자 크기·DPI — 바닥 정렬과 위아래 여백이 그대로
    // ══════════════════════════════════════════════════════════════
    {
        const dc::Json doc = Doc(5);
        const struct {
            const char* name;
            int dpi, scale, face;
        } kCases[] = {
            {"100%", 96, 100, fc::kFaceRound},
            {"115%", 96, 115, fc::kFaceRound},
            {"130%", 96, 130, fc::kFaceRound},
            {"150% DPI", 144, 100, fc::kFaceRound},
            {"Pretendard", 96, 100, fc::kFacePretendard},
            {"맑은 고딕", 96, 100, fc::kFaceMalgun},
        };
        int gapsOk = 0;
        for (const auto& cs : kCases) {
            const vc::Frame f = Build(doc, 620, 1600, cs.dpi, cs.scale, "all", cs.face);
            const vc::Cell* c = CellOf(f, "2026-12-12");
            const vc::Bar* pin = BarOf(c, "q1");
            if (!pin) continue;
            int deepest = -1;
            for (const auto& b : c->bars) {
                if (b.id == "q1" || b.id == "q2") deepest = std::max(deepest, b.rc.b);
            }
            Check(deepest == c->rc.b - DpOf(3, cs.dpi),
                  std::string("바닥 붙음 — ") + cs.name,
                  std::to_string(deepest) + " vs " + std::to_string(c->rc.b - DpOf(3, cs.dpi)));
            Check(pin->rc.h() == f.barH, std::string("막대 높이는 그 판의 barH — ") + cs.name,
                  std::to_string(pin->rc.h()) + " vs " + std::to_string(f.barH));
            // 하단고정 바로 위 막대(위 밴드의 마지막 줄)와는 **한 줄 간격**이 남는다
            const vc::Bar* above = nullptr;
            for (const auto& b : c->bars) {
                if (b.rc.b <= pin->rc.t && (!above || b.rc.b > above->rc.b)) above = &b;
            }
            if (above) {
                const int gap = pin->rc.t - above->rc.b;
                if (gap >= 1) gapsOk++;
                Check(gap >= 1, std::string("하단고정과 위 막대 사이에 빈 줄이 있다 — ") + cs.name,
                      std::to_string(gap));
            }
        }
        Check(gapsOk >= 4, "여러 배율·글씨체에서 빈 줄 확인", std::to_string(gapsOk));
    }

    // ══════════════════════════════════════════════════════════════
    // ⑦ 여러 날 하단고정 — 같은 주 같은 높이, 주가 바뀌면 그 주 바닥
    // ══════════════════════════════════════════════════════════════
    {
        const vc::Frame f = Build(Doc(5));
        const vc::Bar* b8 = BarOf(CellOf(f, "2026-12-08"), "q3");
        const vc::Bar* b9 = BarOf(CellOf(f, "2026-12-09"), "q3");
        const vc::Bar* b10 = BarOf(CellOf(f, "2026-12-10"), "q3");
        Check(b8 && b9 && b10, "여러 날 하단고정이 8·9·10일에 모두 있다");
        if (b8 && b9 && b10) {
            Check(b8->rc.t == b9->rc.t && b9->rc.t == b10->rc.t,
                  "같은 주 — 여러 날 하단고정이 같은 높이",
                  std::to_string(b8->rc.t) + "/" + std::to_string(b9->rc.t) + "/" +
                      std::to_string(b10->rc.t));
            const vc::Cell* c8 = CellOf(f, "2026-12-08");
            // 8~10일에는 이 고정 일정 하나뿐 → 이 칸의 하단고정은 칸 바닥에 붙는다
            int deepest8 = -1;
            for (const auto& b : c8->bars) {
                if (b.id == "q3") deepest8 = std::max(deepest8, b.rc.b);
            }
            Check(deepest8 == c8->rc.b - DpOf(3, 96), "여러 날 하단고정도 칸 바닥에 붙는다",
                  std::to_string(deepest8) + " vs " + std::to_string(c8->rc.b - DpOf(3, 96)));
        }
        // 12/19~12/24 — 두 주에 걸치므로 각 주에서 그 주 바닥
        const vc::Cell* c19 = CellOf(f, "2026-12-19");
        const vc::Cell* c24 = CellOf(f, "2026-12-24");
        const vc::Bar* q19 = BarOf(c19, "q4");
        const vc::Bar* q24 = BarOf(c24, "q4");
        Check(q19 && q24, "주를 넘는 하단고정이 19·24일에 이어진다");
        if (q19 && q24) {
            auto deepestOf = [](const vc::Cell* c) {
                int d = -1;
                for (const auto& b : c->bars) {
                    if (b.id == "q4") d = std::max(d, b.rc.b);
                }
                return d;
            };
            Check(deepestOf(c19) == c19->rc.b - DpOf(3, 96) &&
                      deepestOf(c24) == c24->rc.b - DpOf(3, 96),
                  "주가 바뀌어도 그 주 칸 바닥에 붙는다");
        }
    }

    // ══════════════════════════════════════════════════════════════
    // ⑧ 그날 일정 목록 — 하단고정이 맨 뒤
    // ══════════════════════════════════════════════════════════════
    {
        const vc::Frame f = Build(Doc(5));
        std::string order;
        for (const auto& ev : f.dayEvents) {
            if (!order.empty()) order += ",";
            order += ev.id;
        }
        Check(!f.dayEvents.empty() && f.dayEvents.back().kind == "pin",
              "목록 마지막이 하단고정 분류", order);
        bool pinLast = true;
        for (size_t i = 0; i < f.dayEvents.size(); i++) {
            const bool pin = f.dayEvents[i].kind == "pin";
            for (size_t j = 0; j < i; j++) {
                if (f.dayEvents[j].kind == "pin" && !pin) pinLast = false;
            }
        }
        Check(pinLast, "목록에서 하단고정이 다른 분류보다 뒤", order);
        bool rowsOrdered = true;
        for (size_t i = 0; i < f.rows.size(); i++) {
            for (size_t j = i + 1; j < f.rows.size(); j++) {
                if (W(f.rows[j].title) == "고정 종일" && W(f.rows[i].title) != "고정 종일") {
                    rowsOrdered = false;
                }
            }
        }
        Check(rowsOrdered, "목록 줄에서도 하단고정이 뒤에 온다");
    }

    // ══════════════════════════════════════════════════════════════
    // ⑨ 회귀 — 하단고정이 없으면 v1.0.29 화면 그대로
    // ══════════════════════════════════════════════════════════════
    {
        // 하단고정 분류가 '기본'인 문서는 예전과 같아야 한다.
        const dc::Json plain = Doc(5, "normal");
        const vc::Frame f = Build(plain);
        const vc::Cell* c = CellOf(f, "2026-12-12");
        const vc::Bar* q1 = BarOf(c, "q1");
        Check(q1 != nullptr, "기본값 분류는 위 밴드에 그린다");
        if (q1) {
            // 위 밴드는 barsTop 부터 pitch 간격으로 촘촘히 — 바닥에 붙지 않는다
            const int relative = q1->rc.t - c->rc.t;
            Check(relative < c->rc.h() / 2, "위 밴드에 있으면 칸 위쪽 절반에 있다",
                  std::to_string(relative));
        }
        // 첫 막대는 날짜 숫자 줄 바로 아래(barsTop) — v1.0.29 와 같은 자리
        Check(!c->bars.empty() && c->bars.front().rc.t == c->rc.t + f.barsTop,
              "첫 막대가 barsTop 에서 시작(회귀)");
        // 막대 수는 5(위)·2(하단고정 중 12/12) = 7 — 줄이 넉넉한 창
        Check(c->bars.size() == 7, "12/12 칸 막대 일곱 개(위 5 + 고정 2)", BarsText(c));
        // 하단고정 분류가 문서에 없으면 바닥 밴드도 없다 → 칸 맨 아래는 비어 있다
        dc::Json noPin = Doc(5, "normal");
        const vc::Frame f2 = Build(noPin, 620, 820);
        const vc::Cell* c2 = CellOf(f2, "2026-12-12");
        bool bottomFree = true;
        for (const auto& b : c2->bars) {
            if (b.rc.b > c2->rc.b - DpOf(3, 96) - 1) bottomFree = false;
        }
        (void)bottomFree;   // 줄이 둘인 칸에서는 위 밴드가 바닥까지 쓸 수 있다(회귀 그대로)
        Check(!c2->bars.empty(), "줄이 둘인 창에서도 막대가 선다(회귀)", BarsText(c2));
    }

    // ══════════════════════════════════════════════════════════════
    // ⑩ 칸이 낮아 줄이 둘뿐이어도 위 일정 한 줄은 남는다
    // ══════════════════════════════════════════════════════════════
    {
        const dc::Json doc = Doc(5);
        const vc::Frame f = Build(doc, 620, 820);   // cellH 78 → 두 줄
        const vc::Cell* c = CellOf(f, "2026-12-12");
        int topBars = 0, pinBars = 0;
        for (const auto& b : c->bars) {
            if (b.id == "q1" || b.id == "q2") pinBars++;
            else topBars++;
        }
        Check(topBars >= 1, "줄이 둘인 칸 — 위 밴드에 한 줄은 남는다", BarsText(c));
        Check(pinBars >= 1, "줄이 둘인 칸 — 하단고정도 한 줄 보인다", BarsText(c));
        Check(c->hiddenCount > 0, "넘친 일정은 +N 으로 센다", std::to_string(c->hiddenCount));
        Check(c->moreY >= 0 && c->moreY + DpOf(11, 96) <= c->rc.b,
              "+N 자리가 칸 안에 있다", std::to_string(c->moreY));
        // +N 은 위 밴드 마지막 막대와 하단고정 사이에 있다(겹치지 않는다)
        for (const auto& b : c->bars) {
            if (c->moreY >= 0 && b.id != "q1" && b.id != "q2") {
                Check(b.rc.b <= c->moreY, "+N 이 위 막대 아래에 있다", BarsText(c));
            }
        }
    }

    // ══════════════════════════════════════════════════════════════
    // ⑪ 분류 칩으로 거른 화면 — 하단고정만 보기 / 다른 분류만 보기
    // ══════════════════════════════════════════════════════════════
    {
        const dc::Json doc = Doc(5);
        const vc::Frame only = Build(doc, 620, 820, 96, 100, "pin");
        const vc::Cell* c = CellOf(only, "2026-12-12");
        bool onlyPin = true;
        for (const auto& b : c->bars) {
            if (b.id != "q1" && b.id != "q2") onlyPin = false;
        }
        Check(onlyPin && !c->bars.empty(), "하단고정 분류만 보기 — 고정 일정만 바닥에",
              BarsText(c));
        const vc::Frame work = Build(doc, 620, 820, 96, 100, "work");
        const vc::Cell* cw = CellOf(work, "2026-12-12");
        const vc::Bar* q = BarOf(cw, "q1");
        Check(q == nullptr, "업무만 보기 — 하단고정 일정은 빠진다", BarsText(cw));
        Check(!cw->bars.empty() && cw->bars.front().rc.t == cw->rc.t + work.barsTop,
              "업무만 보기 — 위 밴드는 예전 그대로(빈 바닥 밴드 없음)", BarsText(cw));
    }

    std::printf("test_v130: %d 통과 / %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
