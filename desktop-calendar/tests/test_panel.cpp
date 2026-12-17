// v1.0.16 오른쪽 `할 일` 패널 배치 테스트 — 앱과 같은 BuildFrame() 을 Linux 에서 돌린다.
//
//   확인하는 것
//     1  패널이 켜지면 달력은 왼쪽, 패널은 오른쪽 — 서로 겹치지 않는다
//     2  패널 폭은 창의 30%(208~352) · 달력은 최소 340px 를 지킨다
//     3  창이 아주 좁으면(380) 패널은 숨고 달력이 창을 다 쓴다
//     4  패널 안 줄: 목록 칸을 벗어나지 않고, 체크상자·제목·★·× 가 겹치지 않는다
//     5  완료한 일은 아래, 남은 일이 위 / 분류 칩으로 거를 수 있다
//     6  머리말 아이콘(☑·📌·⚙·↻)이 서로 겹치지 않고 오른쪽 끝에 붙는다
//
//   g++ -std=c++17 -O2 -o test_panel tests/test_panel.cpp native/src/core.cpp native/src/json.cpp \
//       native/src/astro.cpp native/src/terms.cpp native/src/lunar.cpp native/src/holidays.cpp
#include <cstdio>
#include <string>
#include <vector>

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

static dc::Json Todo(const char* id, const char* text, const char* kind, bool pinned, bool done,
                     const char* createdAt, const char* due = "") {
    dc::Json t = dc::Json::Object();
    t.set("id", dc::Json(id));
    t.set("text", dc::Json(text));
    t.set("kind", dc::Json(kind));
    t.set("pinned", dc::Json(pinned));
    t.set("done", dc::Json(done));
    t.set("createdAt", dc::Json(createdAt));
    if (due[0]) t.set("dueDate", dc::Json(due));
    return t;
}

static dc::Json MakeDoc() {
    dc::Json doc = dc::Json::Object();
    dc::Json events = dc::Json::Array();
    dc::Json ev = dc::Json::Object();
    ev.set("id", dc::Json("ev1"));
    ev.set("date", dc::Json("2026-12-05"));
    ev.set("title", dc::Json("회의"));
    ev.set("kind", dc::Json("work"));
    events.push(ev);
    doc.set("events", events);
    dc::Json cats = dc::Json::Array();
    dc::Json c1 = dc::Json::Object();
    c1.set("id", dc::Json("work"));
    c1.set("name", dc::Json("업무"));
    c1.set("color", dc::Json("blue"));
    cats.push(c1);
    doc.set("eventCategories", cats);

    dc::Json todos = dc::Json::Array();
    todos.push(Todo("t1", "보고서 마감", "work", true, false, "2026-12-05T01:00:00.000Z",
                    "2026-12-08"));
    todos.push(Todo("t2", "도면 보내기", "work", false, false, "2026-12-06T01:00:00.000Z",
                    "2026-12-01"));
    todos.push(Todo("t3", "비타민 사기", "personal", false, false, "2026-12-04T01:00:00.000Z"));
    todos.push(Todo("t4", "차 검사", "personal", false, false, "2026-12-03T01:00:00.000Z"));
    todos.push(Todo("t5", "결산 정리", "work", false, true, "2026-12-02T01:00:00.000Z"));
    todos.push(Todo("t6", "책상 정리", "personal", false, true, "2026-12-01T01:00:00.000Z"));
    doc.set("todos", todos);

    dc::Json tc = dc::Json::Array();
    dc::Json tw = dc::Json::Object();
    tw.set("id", dc::Json("work"));
    tw.set("name", dc::Json("업무"));
    tw.set("color", dc::Json("green"));
    tc.push(tw);
    dc::Json tp = dc::Json::Object();
    tp.set("id", dc::Json("personal"));
    tp.set("name", dc::Json("개인"));
    tp.set("color", dc::Json("blue"));
    tc.push(tp);
    doc.set("todoCategories", tc);
    return doc;
}

static vc::Frame Build(int w, int h, bool showTodos, const dc::Json& doc,
                       const std::string& todoFilter = "all", int dpi = 96) {
    vc::FrameInput in;
    in.w = w;
    in.h = h;
    in.dpi = dpi;
    in.fontScale = 100;
    in.today = dc::Date{2026, 12, 5};
    in.selected = dc::Date{2026, 12, 5};
    in.showTodos = showTodos;
    in.todoFilter = todoFilter;
    in.doc = &doc;
    vc::Frame f;
    vc::BuildFrame(&f, in);
    return f;
}

int main() {
    const dc::Json doc = MakeDoc();

    // ── 1) 넓은 창(실기기) — 달력 + 패널 ─────────────
    {
        const vc::Frame f = Build(1200, 820, true, doc);
        Check(f.todoShown, "넓은 창에서 패널이 보인다");
        Check(f.panel.r == 1200 - 16, "패널 오른쪽은 창 안쪽 여백", std::to_string(f.panel.r));
        Check(f.panel.w() == 352, "패널 폭은 최대 352", std::to_string(f.panel.w()));
        Check(f.grid.r <= f.panel.l, "달력이 패널을 침범하지 않는다",
              std::to_string(f.grid.r) + "/" + std::to_string(f.panel.l));
        Check(f.panel.l - f.grid.r >= 8, "달력과 패널 사이에 여백");
        Check(f.grid.w() >= 340, "달력 최소 폭 340 유지", std::to_string(f.grid.w()));
        // v1.0.20 — 머리말·분류 칩 줄은 **창 폭 전체**를 쓴다(달력을 어디로 옮겨도 같은 자리).
        //   아래 목록은 가운데 칸 폭을 쓰므로 달력 오른쪽 한계와 같다.
        Check(f.header.r == 1200 - 16, "머리말은 창 오른쪽 끝까지",
              std::to_string(f.header.r));
        Check(f.footer.r == f.grid.r, "아래 목록은 달력과 같은 오른쪽 한계");
        Check(f.rSync.r == f.header.r, "↻ 가 머리말 오른쪽 끝");
        Check(f.rTodo.r <= f.rPin.l && f.rPin.r <= f.rSettings.l && f.rSettings.r <= f.rSync.l,
              "☑·📌·⚙·↻ 가 겹치지 않는다");
        Check(f.rOpacity.r <= f.rTodo.l, "◐ 와 ☑ 가 겹치지 않는다");
        Check(f.rTitle.r <= f.rToday.l || f.rToday.r <= f.rOpacity.l, "제목·오늘칸·아이콘이 겹치지 않는다");
    }

    // ── 2) 창 폭별 패널 폭 ──────────────────────────
    {
        const vc::Frame f620 = Build(620, 820, true, doc);
        Check(f620.todoShown, "620px 에서도 패널이 보인다");
        Check(f620.panel.w() == 208, "최소 폭 208", std::to_string(f620.panel.w()));
        Check(f620.grid.w() >= 340, "620 에서도 달력 340 이상", std::to_string(f620.grid.w()));

        const vc::Frame f800 = Build(800, 820, true, doc);
        Check(f800.panel.w() == 240, "800px → 30% = 240", std::to_string(f800.panel.w()));

        const vc::Frame f380 = Build(380, 560, true, doc);
        Check(!f380.todoShown, "아주 좁으면 패널을 숨긴다");
        Check(f380.grid.r == 380 - 16, "숨으면 달력이 창을 다 쓴다", std::to_string(f380.grid.r));

        const vc::Frame off = Build(1200, 820, false, doc);
        Check(!off.todoShown && off.grid.r == 1200 - 16, "끄면 패널 자리가 없다");
        Check(off.todoRows.empty(), "끄면 할 일 줄도 만들지 않는다");

        Check(vc::TodoPanelWidth(1200, 96) == 352 && vc::TodoPanelWidth(380, 96) == 0,
              "TodoPanelWidth 규칙");
        Check(vc::TodoPanelMinWindowWidth(96) == 592, "필요 최소 창 폭 592",
              std::to_string(vc::TodoPanelMinWindowWidth(96)));
        // 144dpi 에서 1200px = 800 논리 px — 30% = 360 이 최소·최대 사이에 든다
        const vc::Frame hi = Build(1200, 820, true, doc, "all", 144);
        Check(hi.panel.w() == 360, "고DPI 에서도 같은 규칙(30%)", std::to_string(hi.panel.w()));
        // v1.0.20 — 자리가 모자라면 **패널을 줄여서 둔다**(숨기는 마지막 수단).
        //   달력은 최소 폭(CenterMinWidth)까지만 양보한다.
        const vc::Frame hiNarrow = Build(800, 700, true, doc, "all", 144);
        Check(hiNarrow.todoShown, "고DPI 좁은 창에서도 패널은 남는다(줄여서)", "");
        Check(hiNarrow.grid.w() >= vc::CenterMinWidth(144), "달력은 최소 폭을 지킨다",
              std::to_string(hiNarrow.grid.w()));
        Check(hiNarrow.panel.w() < vc::TodoPanelAutoWidth(800, 144), "패널이 줄어 자리를 내준다",
              std::to_string(hiNarrow.panel.w()));
    }

    // ── 3) 줄 배치 ──────────────────────────────────
    {
        const vc::Frame f = Build(1200, 820, true, doc);
        Check(f.todoTotal == 6, "할 일 6개", std::to_string(f.todoTotal));
        Check(f.todoUndone == 4 && f.todoDone == 2, "남은 4 · 완료 2");
        Check(!f.todoRows.empty(), "줄이 있다");
        bool inside = true;
        bool ordered = true;
        bool lastDone = false;
        for (const auto& r : f.todoRows) {
            if (r.rc.t < f.panelList.t || r.rc.b > f.panelList.b) inside = false;
            if (r.rc.l < f.panel.l || r.rc.r > f.panel.r) inside = false;
            if (lastDone && !r.done) ordered = false;
            lastDone = r.done;
            if (r.title.r > r.star.l) inside = false;
            if (r.box.l < r.rc.l || r.box.r > r.title.l) inside = false;
        }
        Check(inside, "모든 줄·상자·제목이 칸 안에 있다");
        Check(ordered, "완료한 일은 아래로 정렬");
        Check(f.todoRows.front().id == "t1", "★ 고정이 맨 위", f.todoRows.front().id);
        Check(f.todoRows.front().pinned, "맨 위는 ★");
        Check(f.todoRows[1].id == "t2", "다음은 최근 것", f.todoRows[1].id);
        Check(f.todoRows[1].overdue, "마감일이 지난 일은 표시(overdue)");
        Check(!f.todoRows.front().overdue, "마감일이 남았으면 overdue 아님");
        Check(f.todoRows.front().metaText.find(L"12/8") != std::wstring::npos,
              "둘째 줄에 마감일이 보인다");
        Check(f.todoRows.back().done, "마지막 줄은 완료");
        Check(f.todoRows.front().metaText.find(L"업무") != std::wstring::npos, "분류 이름이 보인다");
    }

    // ── 4) 분류 칩 ──────────────────────────────────
    {
        const vc::Frame f = Build(1200, 820, true, doc);
        Check(f.todoChips.size() >= 3, "전체 + 분류 칩", std::to_string(f.todoChips.size()));
        Check(f.todoChips.front().isAll && f.todoChips.front().count == 4, "전체 = 남은 4",
              std::to_string(f.todoChips.front().count));
        Check(f.todoChips.front().on, "처음에는 '전체'가 켜져 있다");
        bool workChip = false;
        for (const auto& c : f.todoChips) {
            if (c.id == "work") workChip = (c.count == 2);
        }
        Check(workChip, "업무 칩 = 남은 2");
        bool inside = true;
        for (const auto& c : f.todoChips) {
            if (c.rc.r > f.panel.r || c.rc.l < f.panel.l) inside = false;
        }
        Check(inside, "칩이 패널 안에 있다");

        const vc::Frame only = Build(1200, 820, true, doc, "work");
        Check(only.todoFilter == "work", "거른 분류가 배치에 들어간다");
        Check(only.todoTotal == 3, "업무만 3개", std::to_string(only.todoTotal));
        bool allWork = true;
        for (const auto& r : only.todoRows) {
            if (r.metaText.find(L"업무") == std::wstring::npos) allWork = false;
        }
        Check(allWork, "업무 줄만 남는다");

        const vc::Frame wrong = Build(1200, 820, true, doc, "없는분류");
        Check(wrong.todoFilter == "all", "없는 분류를 고르고 있었으면 전체로");
    }

    // ── 5) 아주 좁은 창의 달력 ──────────────────────
    {
        const vc::Frame f = Build(380, 560, true, doc);
        Check(f.grid.w() > 0 && f.grid.b > f.grid.t, "좁은 창에서도 격자가 있다");
        Check(f.cells.size() == 42, "42칸 유지");
        bool outside = false;
        for (const auto& c : f.cells) {
            if (c.rc.r > 380) outside = true;
        }
        Check(!outside, "칸이 창 밖으로 나가지 않는다");
    }

    std::printf("\n패널 배치 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
