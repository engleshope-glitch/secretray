// v1.0.34 단위 테스트 — **할 일의 시작일·종료일(기간)**
//
//   김진현 님 피클 요청(2026-12-17)
//     "할일 추가/편집할 때 체크박스로 시작일·종료일을 고르게. 시작일만·종료일만·둘 다·둘 다 없음이 다 되고,
//      기본은 둘 다 해제. 날짜가 있는 할 일은 달력·목록에 알기 쉽게 표시."
//
//   문서 키는 세 앱이 같다 — 일정수첩 웹 v1.36 · 할일관리 v1.0.13:
//     `startDate` = 시작일, `due.date` = 종료일(마감). 넣지 않은 기간은 키를 만들지 않는다.
//   (문서 읽기·쓰기·보존 규칙은 tests/test_todo.cpp 12) 절이 자세히 본다. 여기서는 **화면**이다.)
//
//   여기서 검사하는 것
//     1  목록 줄 설명이 기간을 말로 푼다 — `업무 · 12.18~12.20` · `업무 · 12.18~` · `업무 · 12/20 마감`
//     2  종료일이 지난 기간 할 일만 붉게(overdue) 표시된다 — 시작일만 있는 일은 끝이 없으므로 붉지 않다
//     3  기간이 없으면 예전처럼 분류 이름만 적는다
//     4  달력 칸에는 기간 할 일을 **그리지 않는다** — v1.0.30 부터 할 일은 오른쪽 패널 몫이다(회귀 확인)
//
//   g++ -std=c++17 -O2 -o test_v134 tests/test_v134.cpp native/src/json.cpp native/src/core.cpp \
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

/* 비교 실패 메시지에 쓰려고 wstring → UTF-8 로 풀어 본다(시험용 최소 변환) */
static std::string Narrow(const std::wstring& w) {
    std::string out;
    for (wchar_t ch : w) {
        const unsigned int c = static_cast<unsigned int>(ch);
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
static std::string Wide(const std::wstring& w) { return Narrow(w); }

static dc::Json Todo(const char* id, const char* text, const char* start, const char* due,
                     const char* createdAt = "2026-12-01T00:00:00.000Z", bool done = false) {
    dc::Json t = dc::Json::Object();
    t.set("id", dc::Json(id));
    t.set("text", dc::Json(text));
    t.set("kind", dc::Json("work"));
    t.set("pinned", dc::Json(false));
    t.set("done", dc::Json(done));
    t.set("createdAt", dc::Json(createdAt));
    if (start[0]) t.set("startDate", dc::Json(start));
    if (due[0]) {
        dc::Json d = dc::Json::Object();
        d.set("date", dc::Json(due));
        t.set("due", d);
    }
    return t;
}

static const vc::TodoRow* RowOf(const vc::Frame& f, const std::string& id) {
    for (const auto& r : f.todoRows) {
        if (r.id == id) return &r;
    }
    return nullptr;
}

static vc::Frame BuildPanel(int w, int h, const dc::Json& doc) {
    vc::FrameInput in;
    in.w = w;
    in.h = h;
    in.dpi = 96;
    in.fontScale = 100;
    in.today = dc::Date{2026, 12, 19};
    in.selected = dc::Date{2026, 12, 19};
    in.showTodos = true;
    in.todoFilter = "all";
    in.doc = &doc;
    vc::Frame f;
    vc::BuildFrame(&f, in);
    return f;
}

int main() {
    dc::Json doc = dc::Json::Object();
    doc.set("events", dc::Json::Array());
    dc::Json cats = dc::Json::Array();
    {
        dc::Json w = dc::Json::Object();
        w.set("id", dc::Json("work"));
        w.set("name", dc::Json("업무"));
        w.set("color", dc::Json("green"));
        cats.push(w);
    }
    doc.set("todoCategories", cats);

    dc::Json todos = dc::Json::Array();
    todos.push(Todo("p1", "둘 다", "2026-12-18", "2026-12-20"));
    todos.push(Todo("p2", "시작만", "2026-12-18", ""));
    todos.push(Todo("p3", "종료만", "", "2026-12-20"));
    todos.push(Todo("p4", "기간 없음", "", ""));
    todos.push(Todo("p5", "지난 기간", "2026-12-10", "2026-12-12"));
    todos.push(Todo("p6", "지난 시작만", "2026-12-10", ""));
    doc.set("todos", todos);

    // ── 1) 목록 줄 설명 ────────────────────────────
    {
        const vc::Frame f = BuildPanel(1200, 820, doc);
        const vc::TodoRow* p1 = RowOf(f, "p1");
        const vc::TodoRow* p2 = RowOf(f, "p2");
        const vc::TodoRow* p3 = RowOf(f, "p3");
        const vc::TodoRow* p4 = RowOf(f, "p4");
        Check(p1 != nullptr, "둘 다 할 일이 패널에 있다");
        Check(p2 != nullptr && p3 != nullptr && p4 != nullptr, "네 경우가 모두 패널에 있다");
        if (p1) Check(p1->metaText == L"업무 · 12.18~12.20", "기간(둘 다) 표기", Wide(p1->metaText));
        if (p2) Check(p2->metaText == L"업무 · 12.18~", "시작일만 표기", Wide(p2->metaText));
        if (p3) Check(p3->metaText == L"업무 · 12/20 마감", "종료일만은 예전처럼 마감 표기",
                      Wide(p3->metaText));
        if (p4) Check(p4->metaText == L"업무", "기간이 없으면 분류 이름만", Wide(p4->metaText));

        // ── 2) 붉은 표시 ──────────────────────────
        const vc::TodoRow* p5 = RowOf(f, "p5");
        const vc::TodoRow* p6 = RowOf(f, "p6");
        Check(p1 && !p1->overdue, "오늘이 기간 안인 일은 붉지 않다");
        Check(p3 && !p3->overdue, "내일이 종료일인 일은 붉지 않다(오늘 12/19)");
        Check(p5 && p5->overdue, "종료일이 지난 기간은 붉다");
        /* 시작일만 있는 일은 끝이 정해져 있지 않으므로 그날이 지나도 "기한 지남"이 아니다 —
           계속 하는 일이라 붉게 칠하지 않는다(끝이 있는 일만 붉다). */
        Check(p6 && !p6->overdue, "시작일만 있는 일은 지나도 붉지 않다(끝이 없다)");
    }

    // ── 3) 좁은 창에서도 기간이 잘리지 않는다 ─────────
    {
        const vc::Frame f = BuildPanel(620, 820, doc);
        const vc::TodoRow* p1 = RowOf(f, "p1");
        Check(p1 != nullptr && p1->metaText == L"업무 · 12.18~12.20", "좁은 창에서도 기간 표기 그대로");
    }

    // ── 4) 달력 칸에는 할 일을 그리지 않는다(회귀) ─────
    {
        const vc::Frame f = BuildPanel(1200, 820, doc);
        // 달력 칸(cells)의 막대는 일정만 — 할 일 id(p1…)가 섞이면 안 된다.
        bool leaked = false;
        for (const auto& c : f.cells) {
            for (const auto& b : c.bars) {
                if (b.id.size() == 2 && b.id[0] == 'p') leaked = true;
            }
        }
        Check(!leaked, "달력 칸에 할 일이 섞이지 않는다");
    }

    std::printf("\nv1.0.34 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
