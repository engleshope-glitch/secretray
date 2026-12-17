// v1.0.19 단위 테스트 — 실기기 피드백 네 가지를 **숫자로** 확인한다.
//
//   1. 분류 칩 폭 = 실제 글자 폭(MeasureTextPx) → 이름이 잘리지 않는다
//      · 자를 꽂으면(SetTextMeasureHook) 그 값대로 폭이 늘어난다
//      · 이름에 배정된 폭(nameW)이 잰 값보다 작지 않다 (= DT_END_ELLIPSIS 가 붙지 않는다)
//      · 칩끼리 겹치지 않고, ⚙ 관리 단추 자리를 침범하지 않는다
//      · 한 줄에 다 못 넣으면 둘째 줄로 접는다(최대 2줄 — 그 뒤는 chipsHidden)
//   2. 종일 = 박스 / 시간 = 세로 막대 (스타일 반전)
//   3. 박스 안 글자의 세로 정중앙 — InkCenterOffsetY
//   4. 마우스 클릭 통과 안내 줄 — 켜졌을 때만, 실제 단축키 문구, 창 안에 들어간다
//   5. 할 일 분류(todoCategories) 관리 — 기본 보호 · tombstone · 할 일 옮기기 · 순서
//
//   g++ -std=c++17 -O2 -o test_v119 tests/test_v119.cpp native/src/json.cpp native/src/core.cpp \
//       native/src/astro.cpp native/src/terms.cpp native/src/lunar.cpp native/src/holidays.cpp
#include <cstdio>
#include <string>
#include <vector>

#include "../native/src/canvas_core.h"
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

// ── 가짜 자 — 글자 하나를 폭 20px 로 잰다(넉넉히 큰 값이라 배치가 눈에 띄게 달라진다)
static int g_measureCalls = 0;
static int g_measurePx = 20;
static int FakeMeasure(const wchar_t* text, int px) {
    (void)px;
    g_measureCalls++;
    int n = 0;
    while (text[n] != L'\0') n++;
    return n * g_measurePx;
}

static dc::Json Ev(const char* id, const char* date, const char* endDate, const char* time,
                   const char* title, const char* kind) {
    dc::Json e = dc::Json::Object();
    e.set("id", dc::Json(id));
    e.set("date", dc::Json(date));
    e.set("time", dc::Json(time));
    e.set("endDate", dc::Json(endDate));
    e.set("title", dc::Json(title));
    e.set("kind", dc::Json(kind));
    return e;
}

static dc::Json ManyCatDoc() {
    dc::Json doc = dc::Json::Object();
    dc::Json events = dc::Json::Array();
    events.push(Ev("ev1", "2026-12-02", "2026-12-04", "", "관리감독자 교육", "work"));
    events.push(Ev("ev2", "2026-12-03", "", "09:00", "경영검토 회의", "work"));
    events.push(Ev("ev3", "2026-12-07", "", "", "단발 종일", "personal"));
    doc.set("events", events);

    dc::Json cats = dc::Json::Array();
    const char* ids[8] = {"work", "personal", "anniversary", "site", "edu", "bid", "trip", "tax"};
    const char* names[8] = {"업무", "개인", "기념일", "현장 관리", "교육/연수", "입찰/견적", "출장",
                            "세무"};
    const char* colors[8] = {"blue", "green", "rose", "teal", "violet", "amber", "blue", "green"};
    for (int i = 0; i < 8; i++) {
        dc::Json c = dc::Json::Object();
        c.set("id", dc::Json(ids[i]));
        c.set("name", dc::Json(names[i]));
        c.set("color", dc::Json(colors[i]));
        cats.push(c);
    }
    doc.set("eventCategories", cats);

    dc::Json todos = dc::Json::Array();
    auto todo = [&](const char* id, const char* text, const char* kind) {
        dc::Json t = dc::Json::Object();
        t.set("id", dc::Json(id));
        t.set("text", dc::Json(text));
        t.set("kind", dc::Json(kind));
        t.set("done", dc::Json(false));
        t.set("createdAt", dc::Json("2026-12-05T00:00:00.000Z"));
        todos.push(t);
    };
    todo("td1", "견적서 마감", "work");
    todo("td2", "비타민 사기", "personal");
    todo("td3", "안전점검 서류", "site");
    doc.set("todos", todos);

    dc::Json tcats = dc::Json::Array();
    const char* tids[6] = {"work", "personal", "site", "edu", "buy", "home"};
    const char* tnames[6] = {"업무", "개인", "현장", "교육", "구매/지출", "집안일"};
    const char* tcolors[6] = {"green", "blue", "teal", "violet", "amber", "rose"};
    for (int i = 0; i < 6; i++) {
        dc::Json c = dc::Json::Object();
        c.set("id", dc::Json(tids[i]));
        c.set("name", dc::Json(tnames[i]));
        c.set("color", dc::Json(tcolors[i]));
        tcats.push(c);
    }
    doc.set("todoCategories", tcats);
    return doc;
}

static vc::Frame Build(const dc::Json& doc, int w, int h, bool todos = false,
                       bool clickThrough = false, const char* filter = "all") {
    vc::FrameInput in;
    in.w = w;
    in.h = h;
    in.dpi = 96;
    in.fontScale = 100;
    in.today = dc::Date{2026, 12, 5};
    in.selected = dc::Date{2026, 12, 5};
    in.eventFilter = filter;
    in.showTodos = todos;
    in.clickThrough = clickThrough;
    in.doc = &doc;
    vc::Frame f;
    vc::BuildFrame(&f, in);
    return f;
}

static bool Overlap(const vc::VRect& a, const vc::VRect& b) {
    return !(a.r <= b.l || b.r <= a.l || a.b <= b.t || b.b <= a.t);
}

int main() {
    dc::Json doc = ManyCatDoc();

    // ── 1) 칩 폭은 어림값이 아니라 재는 값으로 ───────────────
    {
        vc::SetTextMeasureHook(nullptr);
        vc::Frame est = Build(doc, 620, 820);
        vc::SetTextMeasureHook(&FakeMeasure);
        g_measureCalls = 0;
        vc::Frame real = Build(doc, 620, 820);
        Check(g_measureCalls > 8, "배치가 실제 자(MeasureTextPx)를 쓴다",
              "호출 " + std::to_string(g_measureCalls));

        // 같은 칩(전체)이 자를 꽂은 쪽에서 더 넓다 — 폭이 '실제 글자 폭'을 따르는 증거
        const vc::Chip* a = nullptr;
        const vc::Chip* b = nullptr;
        for (const auto& c : est.chips) {
            if (c.id == "work") a = &c;
        }
        for (const auto& c : real.chips) {
            if (c.id == "work") b = &c;
        }
        Check(a && b, "업무 칩이 양쪽에 있다");
        if (a && b) {
            Check(b->rc.w() > a->rc.w(), "자를 꽂으면 칩이 그 값만큼 넓어진다",
                  std::to_string(a->rc.w()) + " → " + std::to_string(b->rc.w()));
        }
        vc::SetTextMeasureHook(nullptr);
    }

    // ── 2) 이름이 잘리지 않는다 (nameW ≥ 실제 이름 폭) ────────
    {
        vc::SetTextMeasureHook(&FakeMeasure);
        vc::Frame f = Build(doc, 620, 820);
        vc::SetTextMeasureHook(nullptr);
        const int chipFont = vc::DpAt(11, 96);
        bool allFit = true;
        for (const auto& c : f.chips) {
            const int need = c.name.size() * 20;   // FakeMeasure 와 같은 값
            if (c.nameW < need) {
                allFit = false;
                std::printf("  좁음: %s nameW=%d need=%d\n", c.id.c_str(), c.nameW, need);
            }
        }
        Check(!f.chips.empty() && allFit, "칩 이름에 배정된 폭이 실제 글자 폭 이상(말줄임 없음)");
        (void)chipFont;
    }

    // ── 3) 칩끼리 겹치지 않고, ⚙ 단추를 침범하지 않는다 ──────
    {
        for (int w : {620, 380, 1200}) {
            vc::Frame f = Build(doc, w, 820, w >= 700);
            bool overlap = false;
            for (size_t i = 0; i < f.chips.size(); i++) {
                for (size_t j = i + 1; j < f.chips.size(); j++) {
                    if (Overlap(f.chips[i].rc, f.chips[j].rc)) overlap = true;
                }
            }
            Check(!overlap, "칩끼리 겹치지 않는다 (창 " + std::to_string(w) + ")");
            bool clash = false;
            for (const auto& c : f.chips) {
                if (Overlap(c.rc, f.catManage)) clash = true;
                if (c.rc.l < f.catRow.l || c.rc.r > f.catRow.r) clash = true;
                if (c.rc.t < f.catRow.t || c.rc.b > f.catRow.b) clash = true;
            }
            Check(!clash, "칩이 ⚙ 단추·줄 경계를 침범하지 않는다 (창 " + std::to_string(w) + ")");
            Check(!f.catManage.empty() && f.catManage.r == f.catRow.r,
                  "⚙ 단추가 칩 줄 오른쪽 끝에 있다 (창 " + std::to_string(w) + ")");
            Check(f.catManage.b <= f.catRow.b && f.catManage.t >= f.catRow.t,
                  "⚙ 단추가 칩 줄 높이 안에 있다 (창 " + std::to_string(w) + ")");
        }
    }

    // ── 4) 두 줄로 접힌다 (많은 분류) ────────────────────────
    {
        vc::Frame f = Build(doc, 620, 820);
        Check(f.catRows == 2, "분류가 많으면 칩 줄이 두 줄로 접힌다",
              "catRows=" + std::to_string(f.catRows));
        int maxRow = 0;
        for (const auto& c : f.chips) {
            if (c.row > maxRow) maxRow = c.row;
        }
        Check(maxRow == f.catRows - 1, "칩의 row 가 실제 줄 수와 맞는다");
        // 접힌 줄은 아래로 내려간다
        bool lowered = false;
        for (const auto& c : f.chips) {
            if (c.row == 1 && c.rc.t > f.catRow.t) lowered = true;
        }
        Check(lowered, "둘째 줄 칩이 실제로 아래에 그려진다");
        // 격자는 칩 줄 아래에서 시작한다
        Check(f.week.t >= f.catRow.b && f.grid.t > f.week.t, "격자가 칩 줄 아래에서 시작한다");
        // 분류가 적으면 한 줄
        dc::Json small = dc::Json::Object();
        small.set("events", dc::Json::Array());
        dc::Json cats = dc::Json::Array();
        for (const char* id : {"work", "personal", "anniversary"}) {
            dc::Json c = dc::Json::Object();
            c.set("id", dc::Json(id));
            c.set("name", dc::Json("업무"));
            cats.push(c);
        }
        small.set("eventCategories", cats);
        vc::Frame f1 = Build(small, 620, 820);
        Check(f1.catRows == 1, "분류가 적으면 한 줄");
        Check(!f1.chips.empty() && f1.catManage.t == f1.chips.front().rc.t,
              "한 줄일 때 ⚙ 단추가 칩과 같은 높이");
    }

    // ── 4-1) 최소 크기 — '칩 두 줄'보다 '일정 막대'를 살린다 ──
    {
        vc::Frame f = Build(doc, 380, 560);
        int bars = 0;
        for (const auto& c : f.cells) bars += static_cast<int>(c.bars.size());
        Check(f.catRows == 1, "380x560 에서는 칩을 한 줄로 둔다(막대 자리 확보)",
              "rows=" + std::to_string(f.catRows));
        Check(bars > 0, "380x560 에서도 일정 막대가 보인다", "bars=" + std::to_string(bars));
        Check(f.chipsHidden > 0, "그때 남는 칩은 … 로 센다",
              "hidden=" + std::to_string(f.chipsHidden));
        Check(f.week.t >= f.catRow.b && f.grid.t > f.week.t, "최소 크기에서도 순서가 유지된다");
        const int lastR = f.chips.empty() ? f.catRow.l : f.chips.back().rc.r;
        Check(f.catManage.l - lastR >= 8, "숨은 칩이 있으면 `…` 자리를 비워 둔다(표시 없는 숨김 없음)",
              std::to_string(f.catManage.l - lastR) + "px");
    }

    // ── 5) 할 일 패널의 칩 줄도 같은 규칙 ────────────────────
    {
        vc::Frame f = Build(doc, 1200, 820, true);
        Check(f.todoShown, "넓은 창에서 할 일 패널이 보인다");
        Check(!f.panelChipsManage.empty(), "할 일 칩 줄에 ⚙ 단추가 있다");
        Check(f.panelChipsManage.r == f.panelChips.r, "할 일 ⚙ 단추가 줄 오른쪽 끝");
        bool clash = false;
        for (const auto& c : f.todoChips) {
            if (Overlap(c.rc, f.panelChipsManage)) clash = true;
        }
        Check(!clash && !f.todoChips.empty(), "할 일 칩이 ⚙ 단추를 침범하지 않는다");
        Check(f.todoChipRows == 2, "할 일 분류가 많으면 두 줄로 접힌다",
              "rows=" + std::to_string(f.todoChipRows));
        Check(f.panelList.t > f.panelChips.b, "할 일 목록이 칩 줄 아래에서 시작한다");
        bool allFit = true;
        vc::SetTextMeasureHook(&FakeMeasure);
        vc::Frame fm = Build(doc, 1200, 820, true);
        vc::SetTextMeasureHook(nullptr);
        for (const auto& c : fm.todoChips) {
            const int need = c.name.size() * 20;
            if (c.nameW < need) allFit = false;
        }
        Check(allFit, "할 일 칩 이름도 잘리지 않는다");
    }

    // ── 6) 종일 = 박스 · 시간 = 세로 막대 ────────────────────
    {
        vc::Frame f = Build(doc, 620, 820);
        bool boxMulti = false, boxSingle = false, stripeTimed = false;
        for (const auto& c : f.cells) {
            for (const auto& b : c.bars) {
                if (b.label == L"관리감독자 교육" && b.style == vc::BarSoft && b.pill) boxMulti = true;
                if (b.label == L"단발 종일" && b.style == vc::BarPill && b.pill) boxSingle = true;
                if (b.label == L"경영검토 회의" && b.style == vc::BarStripe && !b.pill)
                    stripeTimed = true;
            }
        }
        Check(boxMulti, "여러 날 종일 = 이어지는 박스");
        Check(boxSingle, "하루 종일 = 둥근 박스");
        Check(stripeTimed, "시간 일정 = 앞 세로 막대");
        Check(vc::BarStyleIsBox(vc::BarPill) && vc::BarStyleIsBox(vc::BarSoft) &&
                  !vc::BarStyleIsBox(vc::BarStripe),
              "BarStyleIsBox 규칙(박스는 종일뿐)");
    }

    // ── 7) 박스 안 글자의 세로 정중앙 ────────────────────────
    //   v1.0.24 — 0.5px 를 아래로 버리지 않게 고쳤다(잉크 높이가 홀수면 예전보다 1px 위로).
    //   아래 두 기대값은 그 새 규칙 기준이다(자세한 경우는 tests/test_v124.cpp).
    {
        // 잉크가 상자의 위쪽에 치우쳐 있으면 그만큼 아래로 내린다(반 픽셀은 아래로)
        Check(dc::InkCenterOffsetY(15, 5, 14, 3) == 0, "잉크 중심이 0.5px 위 → 그대로(반 픽셀은 아래)",
              std::to_string(dc::InkCenterOffsetY(15, 5, 14, 3)));
        // 잉크 중심이 1.5px 위 → 1px 내린다(반 픽셀은 아래)
        Check(dc::InkCenterOffsetY(15, 2, 13, 2) == 1, "잉크가 위쪽이면 그만큼 내린다",
              std::to_string(dc::InkCenterOffsetY(15, 2, 13, 2)));
        // 잉크가 아래쪽(0~6)이면 위로 올린다
        Check(dc::InkCenterOffsetY(15, 0, 6, 0) == 4, "잉크가 아래쪽이면 위로",
              std::to_string(dc::InkCenterOffsetY(15, 0, 6, 0)));
        // 글자가 상자와 거의 같은 높이면 거의 안 움직인다
        Check(dc::InkCenterOffsetY(15, 1, 13, 0) == 0, "잉크가 상자를 채우면 그대로",
              std::to_string(dc::InkCenterOffsetY(15, 1, 13, 0)));
        // 잉크가 없으면 0
        Check(dc::InkCenterOffsetY(15, 4, 3, 0) == 0, "잉크가 없으면 0");
    }

    // ── 8) 마우스 클릭 통과 안내 줄 ──────────────────────────
    {
        vc::Frame off = Build(doc, 620, 820, false, false);
        Check(!off.hintShown && off.hintText.empty(), "클릭 통과가 꺼져 있으면 안내 줄이 없다");

        for (int w : {380, 620, 1200}) {
            vc::Frame on = Build(doc, w, 820, w >= 700, true);
            Check(on.hintShown, "클릭 통과면 안내 줄이 보인다 (창 " + std::to_string(w) + ")");
            Check(!on.hintText.empty(), "안내 문구가 비어 있지 않다");
            // v1.0.20 — 아래 목록이 오른쪽 기둥으로 갈 수 있으므로 안내 줄은 **카드 폭**
            //   (= 머리말 폭)에 맞춘다.
            Check(on.hintRc.l == on.header.l && on.hintRc.r == on.header.r,
                  "안내 줄이 카드 폭에 맞는다");
            Check(on.hintRc.t >= on.footer.b, "안내 줄이 하단 목록 아래에 있다");
            Check(on.hintRc.b <= 820 - vc::DpAt(16, 96) + 2, "안내 줄이 카드 안(아래 여백 포함)에 있다");
            // 문구 폭이 줄 폭을 넘지 않는다(넘으면 DT_END_ELLIPSIS 로 또 잘린다)
            const int textW = vc::TextWidthEstimate(on.hintText, vc::DpAt(11, 96));
            Check(textW <= on.hintRc.w(), "안내 문구가 줄 폭 안에 들어간다 (창 " + std::to_string(w) + ")",
                  std::to_string(textW) + " > " + std::to_string(on.hintRc.w()));
        }

        // 실제 등록 단축키와 문구가 맞는가 (window.cpp WindowRegisterHotkey)
        const std::vector<std::wstring> segs = vc::ShortcutHintSegments();
        const wchar_t* want[4] = {L"Ctrl+Alt+D", L"Ctrl+Alt+N", L"Ctrl+Alt+T", L"Ctrl+Alt+R"};
        const wchar_t* what[4] = {L"해제", L"일정", L"할 일", L"복구"};
        Check(segs.size() == 4, "단축키 안내는 네 개(D·N·T·R)");
        for (int i = 0; i < 4 && i < static_cast<int>(segs.size()); i++) {
            const bool hasKey = segs[static_cast<size_t>(i)].find(want[i]) != std::wstring::npos;
            const bool hasWhat = segs[static_cast<size_t>(i)].find(what[i]) != std::wstring::npos;
            Check(hasKey && hasWhat,
                  std::string("안내 문구가 실제 단축키와 맞는다: ") + std::string(want[i], want[i] + 5));
        }
        // 넓은 창에서는 네 개가 모두 들어간다
        vc::Frame wide = Build(doc, 1200, 820, true, true);
        for (int i = 0; i < 4; i++) {
            Check(wide.hintText.find(want[i]) != std::wstring::npos,
                  std::string("넓은 창에서는 ") + std::string(want[i], want[i] + 5) + " 까지 보인다");
        }
        // 좁은 창에서는 잘려도 D(해제)는 반드시 보인다 — 클릭 통과에서 빠져나오는 열쇠
        vc::Frame narrow = Build(doc, 380, 820, false, true);
        Check(narrow.hintText.find(L"Ctrl+Alt+D") != std::wstring::npos,
              "좁은 창에서도 해제(D) 단축키는 보인다");
        // 안내 줄이 생기면 목록 영역이 그만큼 줄어든다(겹치지 않는다)
        vc::Frame on2 = Build(doc, 620, 820, false, true);
        vc::Frame off2 = Build(doc, 620, 820, false, false);
        Check(on2.footer.t < off2.footer.t && on2.grid.h() < off2.grid.h(),
              "안내 줄이 생기면 하단이 그만큼 위로 올라간다(목록·격자가 줄어든다)",
              std::to_string(off2.footer.t) + " → " + std::to_string(on2.footer.t));
        Check(on2.footer.b < on2.hintRc.t, "하단 목록과 안내 줄이 겹치지 않는다");
    }

    // ── 9) 할 일 분류(todoCategories) 관리 ───────────────────
    {
        dc::Json d = ManyCatDoc();
        std::string err;

        // 기본 두 분류는 지울 수 없다
        Check(!dc::DeleteTodoCategory(&d, "work", dc::NowIso(), &err), "기본 분류(업무)는 지울 수 없다");
        Check(err.find("기본") != std::string::npos, "기본 분류 삭제 오류 문구", err);
        Check(!dc::DeleteTodoCategory(&d, "personal", dc::NowIso(), &err),
              "기본 분류(개인)는 지울 수 없다");
        // 이름·색은 바꿀 수 있다
        Check(dc::UpdateTodoCategory(&d, "work", "회사일", "rose", dc::NowIso(), &err),
              "기본 분류도 이름·색은 바꿀 수 있다");
        std::string workName;
        for (const auto& c : dc::TodoCategoriesOf(d)) {
            if (c.id == "work") workName = c.name;
        }
        Check(workName == "회사일", "바꾼 이름이 목록에 반영된다", workName);

        // 맞춤 분류 추가
        const size_t before = dc::TodoCategoriesOf(d).size();
        Check(dc::AddTodoCategory(&d, "여행", "amber", dc::NowIso(), &err), "맞춤 분류 추가");
        Check(dc::TodoCategoriesOf(d).size() == before + 1, "추가 후 목록이 하나 늘었다");
        Check(!dc::AddTodoCategory(&d, "여행", "amber", dc::NowIso(), &err),
              "같은 이름은 두 번 넣을 수 없다");

        // 맞춤 분류 삭제 — tombstone + 그 분류의 할 일은 기본(work)으로
        std::string siteId = "site";
        dc::Json withSite = ManyCatDoc();
        Check(dc::DeleteTodoCategory(&withSite, siteId, dc::NowIso(), &err), "맞춤 분류 삭제");
        bool aliveHasSite = false;
        for (const auto& c : dc::TodoCategoriesOf(withSite)) {
            if (c.id == siteId) aliveHasSite = true;
        }
        Check(!aliveHasSite, "지운 분류는 화면 목록에 없다");
        const dc::Json& list = withSite["todoCategories"];
        bool tomb = false;
        for (const auto& c : list.items()) {
            if (c["id"].asString() == siteId && c["deleted"].asBool()) tomb = true;
        }
        Check(tomb, "지운 분류는 deleted:true(tombstone)로 남는다");
        bool moved = true;
        for (const auto& t : dc::TodoItemsOf(withSite)) {
            if (t.kind == siteId) moved = false;
            if (t.id == "td3" && t.kind != "work") moved = false;
        }
        Check(moved, "지운 분류의 할 일은 기본 분류(업무)로 옮겨간다");

        // 순서 바꾸기 — 기본은 못 바꾸고, 맞춤끼리는 바뀐다
        dc::Json o = ManyCatDoc();
        Check(!dc::MoveTodoCategory(&o, "work", 1, dc::NowIso()), "기본 분류는 순서를 못 바꾼다");
        std::vector<std::string> orderBefore, orderAfter;
        for (const auto& c : dc::TodoCategoriesOf(o)) orderBefore.push_back(c.id);
        Check(dc::MoveTodoCategory(&o, "buy", -1, dc::NowIso()), "맞춤 분류 순서 바꾸기");
        for (const auto& c : dc::TodoCategoriesOf(o)) orderAfter.push_back(c.id);
        Check(orderBefore != orderAfter, "순서가 실제로 바뀌었다");
        Check(orderAfter.size() >= 3 && orderAfter[0] == "work" && orderAfter[1] == "personal",
              "기본 두 분류는 늘 앞");

        // 모르는 필드(emoji)는 지우지 않는다
        dc::Json k = ManyCatDoc();
        dc::Json& kl = k["todoCategories"];
        for (auto& c : kl.itemsMutable()) {
            if (c["id"].asString() == "work") c.set("emoji", dc::Json("\xF0\x9F\x92\xBC"));
        }
        Check(dc::UpdateTodoCategory(&k, "work", "업무2", "green", dc::NowIso(), &err),
              "이름 바꾸기(emoji 보존 확인용)");
        bool emojiKept = false;
        for (const auto& c : k["todoCategories"].items()) {
            if (c["id"].asString() == "work" && c["emoji"].asString().size() == 4) emojiKept = true;
        }
        Check(emojiKept, "다른 앱이 넣은 emoji 필드를 지우지 않는다");
    }

    // ── 10) 할 일 분류 동기화 — 지운 표시가 되살아나지 않는다 ──
    {
        dc::Json local = ManyCatDoc();
        dc::Json remote = ManyCatDoc();
        std::string err;
        Check(dc::DeleteTodoCategory(&local, "site", dc::NowIso(), &err), "로컬에서 분류 삭제(병합용)");
        // 서버에는 아직 살아 있는 목록 — 합쳐도 지운 표시가 이긴다
        const dc::Json merged = dc::MergeCategoryList(local["todoCategories"],
                                                      remote["todoCategories"]);
        bool siteAlive = false;
        for (const auto& c : merged.items()) {
            if (c["id"].asString() == "site" && !c["deleted"].asBool()) siteAlive = true;
        }
        Check(!siteAlive, "올릴 때 지운 할 일 분류가 서버 목록에서 되살아나지 않는다");
    }

    std::printf("\nv1.0.19 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
