// v1.0.31 단위 테스트 — 안내 토스트(잠깐 뜨는 한 줄)의 **자리**
//
//   김진현 님 피클 요청(2026-12-11)
//     "분류 칩(전체 · 업무 · 개인 · 기념일 · ＋)을 누르면 그 줄 **위에** 안내 토스트가 겹쳐
//      칩과 ＋ 가 가려진다. 토스트를 창 하단으로 옮겨 칩 줄을 절대 가리지 않게 해 달라."
//
//   v1.0.30 은 토스트를 `L.footer.t`(일정 목록 패널의 **위 끝**)에 매달았다:
//       y = footer.t − h − Dp(10)
//   목록이 **오른쪽 기둥**으로 가면 footer.t 가 머리말 바로 아래라, 토스트가 칩 줄까지 올라간다.
//
//   확인하는 것
//     ① `vc::ToastRect` 가 어느 배치에서도 **머리말·분류 칩 줄과 겹치지 않는다**(칩·＋ 포함)
//     ② 창 아래 끝에 붙는다 — 아래 여백 = Dp(12) (안내 줄이 없을 때)
//     ③ 가로 가운데
//     ④ 일정 목록이 **아래 줄**이면 목록의 줄을 가리지 않는다(= 격자 맨 아랫줄 위) — v1.0.30 그대로
//     ⑤ 클릭 통과 안내 줄이 있으면 그 줄 **위**
//     ⑥ 아주 낮은 창에서도 **창 안**에 남고, 칩 줄 아래다
//     ⑦ 회귀 방지 — v1.0.30 식(y = footer.t − h − 10)은 실기기 배치에서 정말 칩을 덮는다
//     ⑧ DPI(96/120/144) · 글자 크기(85/100/130%) · 글씨체 · 토스트 높이
//     ⑨ 세 패널의 자리 5가지 조합 × 창 크기 4가지
//
//   g++ -std=c++17 -O2 -o test_v131 tests/test_v131.cpp native/src/core.cpp native/src/json.cpp \
//       native/src/astro.cpp native/src/terms.cpp native/src/lunar.cpp native/src/holidays.cpp
#include <cstdio>
#include <string>
#include <vector>

#include "../native/src/font_core.h"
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

static std::string Num(int v) { return std::to_string(v); }

// ── 문서 ──────────────────────────────────────────────
static dc::Json Ev(const char* id, const char* date, const char* time, const char* title,
                   const char* kind) {
    dc::Json e = dc::Json::Object();
    e.set("id", dc::Json(id));
    e.set("date", dc::Json(date));
    e.set("endDate", dc::Json(""));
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

static dc::Json Cat(const char* id, const char* name, const char* color) {
    dc::Json c = dc::Json::Object();
    c.set("id", dc::Json(id));
    c.set("name", dc::Json(name));
    c.set("color", dc::Json(color));
    c.set("createdAt", dc::Json("2026-01-01T00:00:00.000Z"));
    c.set("updatedAt", dc::Json("2026-01-01T00:00:00.000Z"));
    return c;
}

// 칩 줄에 `전체 · 업무 · 개인 · 기념일` + `＋` 가 서는 문서(실기기 화면과 같은 분류)
static dc::Json Doc() {
    dc::Json doc = dc::Json::Object();
    dc::Json events = dc::Json::Array();
    events.push(Ev("e1", "2026-12-11", "14:00", "도전 3차 강평 일고", "work"));
    events.push(Ev("e2", "2026-12-11", "09:00", "경영검토 회의", "work"));
    events.push(Ev("e3", "2026-12-11", "", "월급", "personal"));
    events.push(Ev("e4", "2026-12-12", "", "김진현 생일", "anniversary"));
    events.push(Ev("e5", "2026-12-13", "10:30", "주간 점검", "personal"));
    doc.set("events", events);
    dc::Json cats = dc::Json::Array();
    cats.push(Cat("work", "업무", "blue"));
    cats.push(Cat("personal", "개인", "green"));
    cats.push(Cat("anniversary", "기념일", "rose"));
    doc.set("eventCategories", cats);
    return doc;
}

struct Zones {
    int z0 = vc::ZoneCenter, z1 = vc::ZoneRight, z2 = vc::ZoneBottom;
    int splitL = 0, splitR = 0, splitB = 0;
};

static vc::Frame Build(const dc::Json& doc, const std::string& filter, int w, int h, int dpi = 96,
                       int scale = 100, bool clickThrough = false, const Zones& zones = Zones(),
                       int face = fc::kFaceRound) {
    vc::FrameInput in;
    in.w = w;
    in.h = h;
    in.dpi = dpi;
    in.fontScale = scale;
    in.fontFamily = face;
    in.today = dc::Date{2026, 12, 11};
    in.selected = dc::Date{2026, 12, 11};
    in.monthShift = 0;
    in.eventFilter = filter;
    in.showTodos = false;
    in.clickThrough = clickThrough;
    in.layout.zone[vc::kPanelCalendar] = zones.z0;
    in.layout.zone[vc::kPanelTodo] = zones.z1;
    in.layout.zone[vc::kPanelList] = zones.z2;
    in.layout.splitL = zones.splitL;
    in.layout.splitR = zones.splitR;
    in.layout.splitB = zones.splitB;
    in.doc = &doc;
    vc::Frame f;
    vc::BuildFrame(&f, in);
    return f;
}

static bool Overlap(const vc::VRect& a, const vc::VRect& b) {
    if (a.empty() || b.empty()) return false;
    return a.l < b.r && b.l < a.r && a.t < b.b && b.t < a.b;
}

static std::string Rc(const vc::VRect& r) {
    return "(" + Num(r.l) + "," + Num(r.t) + "," + Num(r.r) + "," + Num(r.b) + ")";
}

// 한 프레임에서 지켜야 하는 것들 — 배치와 무관한 공통 규칙
static void CheckLayout(const vc::Frame& f, int toastH, const std::string& tag) {
    const vc::VRect t = vc::ToastRect(f, toastH);
    const int dpi = f.dpi;
    const std::string where = tag + " toast=" + Rc(t);

    Check(!t.empty() && t.r > t.l && t.b > t.t, tag + " — 토스트 사각형이 비어 있지 않다", where);
    // ① 창 안
    Check(t.l >= 0 && t.t >= 0 && t.r <= f.w && t.b <= f.h, tag + " — 창 안에 있다", where);
    // ② 머리말·분류 칩 줄과 **겹치지 않는다** (이번 판의 핵심)
    Check(!Overlap(t, f.header), tag + " — 머리말과 겹치지 않는다", where + " header=" + Rc(f.header));
    Check(!Overlap(t, f.catRow), tag + " — 분류 칩 줄과 겹치지 않는다", where + " catRow=" + Rc(f.catRow));
    Check(t.t >= f.catRow.b, tag + " — 토스트 위 끝이 칩 줄 아래", where + " catRow.b=" +
                                                                       Num(f.catRow.b));
    // ③ 칩·＋ 단추를 하나도 덮지 않는다(실기기 제보 그대로)
    int covered = 0;
    for (const auto& c : f.chips) {
        if (Overlap(t, c.rc)) covered++;
    }
    Check(covered == 0, tag + " — 분류 칩을 하나도 가리지 않는다", where + " covered=" +
                                                                     Num(covered));
    Check(!Overlap(t, f.catManage), tag + " — 칩 줄 끝 ＋ 를 가리지 않는다",
          where + " catManage=" + Rc(f.catManage));
    // ④ 가로 가운데
    const int mid = (t.l + t.r) / 2;
    Check(mid >= f.w / 2 - 1 && mid <= f.w / 2 + 1, tag + " — 가로 가운데", where + " w=" + Num(f.w));
    // ⑤ 아래 여백 Dp(12) — 목록이 아래 줄도 아니고 안내 줄도 없으면 창 아래에 붙는다
    const bool listBottom = f.listShown && f.layoutZone[vc::kPanelList] == vc::ZoneBottom &&
                            !f.footer.empty();
    const bool hasHint = f.hintShown && !f.hintRc.empty();
    if (!listBottom && !hasHint) {
        const int gap = f.h - t.b;
        Check(gap >= 0 && gap <= vc::DpAt(12, dpi) + 1, tag + " — 창 아래에 붙는다(gap<=Dp(12))",
              where + " gap=" + Num(gap));
    }
    // ⑥ 안내 줄(클릭 통과)이 있으면 그 줄 위
    if (f.hintShown && !f.hintRc.empty()) {
        Check(!Overlap(t, f.hintRc) && t.b <= f.hintRc.t, tag + " — 단축키 안내 줄 위",
              where + " hint=" + Rc(f.hintRc));
    }
    // ⑦ 일정 목록이 아래 줄이면 목록의 줄을 가리지 않는다
    if (f.listShown && f.layoutZone[vc::kPanelList] == vc::ZoneBottom && !f.footer.empty()) {
        Check(t.b <= f.footer.t, tag + " — 아래 목록 줄을 가리지 않는다",
              where + " footer.t=" + Num(f.footer.t));
    }
}

int main() {
    const dc::Json doc = Doc();
    const int kToastH = 30;

    // ══════════════════════════════════════════════════════════════
    // ① 실기기 제보 그대로 — 창이 넓고 일정 목록이 **오른쪽 기둥**
    //    (1920 폭 · 낮은 창 · '업무' 칩을 누른 상태)
    // ══════════════════════════════════════════════════════════════
    {
        Zones listRight;
        listRight.z0 = vc::ZoneCenter;
        listRight.z1 = vc::ZoneHidden;
        listRight.z2 = vc::ZoneRight;
        const vc::Frame f = Build(doc, "work", 1600, 620, 96, 100, false, listRight);
        const vc::VRect t = vc::ToastRect(f, kToastH);
        CheckLayout(f, kToastH, "실기기(1600×620 · 목록 오른쪽)");
        Check(f.catRow.b > 0, "실기기 — 칩 줄이 있다");
        // v1.0.30 식 자리는 이 배치에서 칩 줄을 덮었다(그래서 이 판에서 고쳤다).
        const vc::VRect oldRc{t.l, f.footer.t - vc::DpAt(kToastH, 96) - vc::DpAt(10, 96), t.r,
                              f.footer.t - vc::DpAt(10, 96)};
        bool oldCoveredChip = false;
        for (const auto& c : f.chips) {
            if (Overlap(oldRc, c.rc)) oldCoveredChip = true;
        }
        Check(oldCoveredChip, "회귀 확인 — v1.0.30 식 자리는 이 배치에서 칩을 덮는다",
              "old=" + Rc(oldRc) + " catRow=" + Rc(f.catRow));
        // 새 자리는 그 위가 아니라 **아래**다
        Check(t.t >= f.grid.t, "실기기 — 새 자리는 격자 안쪽(아래)", Rc(t) + " grid=" + Rc(f.grid));
    }

    // 넓은 창 크기 몇 가지 × 목록 자리 — 모두 같은 규칙
    {
        const int kW[4] = {1920, 1600, 1200, 620};
        const int kH[4] = {560, 620, 820, 900};
        for (int i = 0; i < 4; i++) {
            Zones listRight;
            listRight.z2 = vc::ZoneRight;
            const vc::Frame f = Build(doc, "work", kW[i], kH[i], 96, 100, false, listRight);
            CheckLayout(f, kToastH, "목록 오른쪽 " + Num(kW[i]) + "×" + Num(kH[i]));
        }
    }

    // ══════════════════════════════════════════════════════════════
    // ② 세 패널의 자리 5가지 조합 — 어디로 옮겨도 칩 줄을 가리지 않는다
    // ══════════════════════════════════════════════════════════════
    {
        std::vector<std::pair<std::string, Zones>> combos;
        {
            Zones z;   // 기본 — 달력 가운데 · 할 일 오른쪽 · 목록 아래
            combos.push_back({"기본(목록 아래)", z});
        }
        {
            Zones z;
            z.z0 = vc::ZoneCenter;
            z.z1 = vc::ZoneLeft;
            z.z2 = vc::ZoneRight;
            combos.push_back({"세 기둥(목록 오른쪽)", z});
        }
        {
            Zones z;
            z.z1 = vc::ZoneBottom;
            z.z2 = vc::ZoneRight;
            combos.push_back({"맞바꿈(할 일 아래 · 목록 오른쪽)", z});
        }
        {
            Zones z;
            z.z0 = vc::ZoneRight;
            z.z1 = vc::ZoneCenter;
            z.z2 = vc::ZoneBottom;
            combos.push_back({"달력 오른쪽(목록 아래)", z});
        }
        {
            Zones z;
            z.z0 = vc::ZoneBottom;
            z.z1 = vc::ZoneCenter;
            z.z2 = vc::ZoneRight;
            combos.push_back({"달력 아래(목록 오른쪽)", z});
        }
        for (const auto& c : combos) {
            const vc::Frame f = Build(doc, "work", 1200, 820, 96, 100, false, c.second);
            CheckLayout(f, kToastH, c.first);
        }
    }

    // ══════════════════════════════════════════════════════════════
    // ③ 창 크기 — 최소(380×560)에서도 창 안·칩 아래
    // ══════════════════════════════════════════════════════════════
    {
        const int kW[5] = {380, 548, 620, 900, 1200};
        const int kH[5] = {560, 800, 820, 700, 560};
        for (int i = 0; i < 5; i++) {
            const vc::Frame f = Build(doc, "work", kW[i], kH[i]);
            const vc::VRect t = vc::ToastRect(f, kToastH);
            CheckLayout(f, kToastH, "기본 배치 " + Num(kW[i]) + "×" + Num(kH[i]));
            Check(t.r - t.l > 0, "폭이 남는다 " + Num(kW[i]), Rc(t));
        }
        // 아주 낮은 창(칩 줄 + 한 줄) — 칩을 가리지 않는 쪽을 먼저 지킨다
        const vc::Frame low = Build(doc, "work", 1200, 150);
        const vc::VRect t = vc::ToastRect(low, kToastH);
        Check(t.t >= low.catRow.b, "아주 낮은 창 — 그래도 칩 줄 아래",
              Rc(t) + " catRow.b=" + Num(low.catRow.b));
        Check(t.b <= low.h && t.t >= 0, "아주 낮은 창 — 창 안", Rc(t) + " h=" + Num(low.h));
    }

    // ══════════════════════════════════════════════════════════════
    // ④ 클릭 통과 안내 줄이 있으면 그 줄 **위**
    // ══════════════════════════════════════════════════════════════
    {
        const vc::Frame f = Build(doc, "work", 620, 820, 96, 100, true);
        Check(f.hintShown, "클릭 통과 — 안내 줄이 있다");
        if (f.hintShown) CheckLayout(f, kToastH, "클릭 통과 620×820");
        Zones listRight;
        listRight.z2 = vc::ZoneRight;
        const vc::Frame f2 = Build(doc, "work", 1200, 820, 96, 100, true, listRight);
        if (f2.hintShown) CheckLayout(f2, kToastH, "클릭 통과 · 목록 오른쪽");
    }

    // ══════════════════════════════════════════════════════════════
    // ⑤ DPI · 글자 크기 · 글씨체 · 토스트 높이
    // ══════════════════════════════════════════════════════════════
    {
        const int kDpi[3] = {96, 120, 144};
        for (int i = 0; i < 3; i++) {
            Zones listRight;
            listRight.z2 = vc::ZoneRight;
            const vc::Frame f = Build(doc, "work", 1600, 620, kDpi[i], 100, false, listRight);
            const int h = vc::DpAt(kToastH, kDpi[i]);
            CheckLayout(f, h, "DPI " + Num(kDpi[i]) + "%");
            // 아래 여백이 DPI 를 따라 커진다
            const vc::VRect t = vc::ToastRect(f, h);
            Check(f.h - t.b == vc::DpAt(12, kDpi[i]), "DPI " + Num(kDpi[i]) + "% — 아래 여백",
                  Num(f.h - t.b));
        }
        const int kScale[3] = {85, 100, 130};
        for (int i = 0; i < 3; i++) {
            Zones listRight;
            listRight.z2 = vc::ZoneRight;
            const vc::Frame f = Build(doc, "work", 1600, 620, 96, kScale[i], false, listRight);
            CheckLayout(f, kToastH, "글자 " + Num(kScale[i]) + "%");
        }
        const int kFace[3] = {fc::kFaceRound, fc::kFacePretendard, fc::kFaceMalgun};
        for (int i = 0; i < 3; i++) {
            Zones listRight;
            listRight.z2 = vc::ZoneRight;
            const vc::Frame f = Build(doc, "work", 1600, 620, 96, 100, false, listRight, kFace[i]);
            CheckLayout(f, kToastH, "글씨체 " + Num(kFace[i]));
        }
        const int kHeights[4] = {24, 30, 34, 40};
        Zones listRight;
        listRight.z2 = vc::ZoneRight;
        const vc::Frame f = Build(doc, "work", 1600, 620, 96, 100, false, listRight);
        for (int i = 0; i < 4; i++) {
            CheckLayout(f, kHeights[i], "토스트 높이 " + Num(kHeights[i]));
        }
    }

    // ══════════════════════════════════════════════════════════════
    // ⑥ 칩을 고른 화면 · 아무것도 안 고른 화면 — 자리는 같다(칩 상태와 무관)
    // ══════════════════════════════════════════════════════════════
    {
        Zones listRight;
        listRight.z2 = vc::ZoneRight;
        const vc::Frame a = Build(doc, "all", 1600, 620, 96, 100, false, listRight);
        const vc::Frame b = Build(doc, "work", 1600, 620, 96, 100, false, listRight);
        const vc::Frame c = Build(doc, "work,personal", 1600, 620, 96, 100, false, listRight);
        const vc::VRect ra = vc::ToastRect(a, kToastH);
        const vc::VRect rb = vc::ToastRect(b, kToastH);
        const vc::VRect rc = vc::ToastRect(c, kToastH);
        Check(ra.l == rb.l && ra.t == rb.t && ra.r == rb.r && ra.b == rb.b,
              "칩을 골라도 토스트 자리는 그대로(전체)", Rc(ra) + " / " + Rc(rb));
        Check(rb.l == rc.l && rb.t == rc.t && rb.r == rc.r && rb.b == rc.b,
              "칩을 골라도 토스트 자리는 그대로(다중)", Rc(rb) + " / " + Rc(rc));
        CheckLayout(b, kToastH, "업무만");
        CheckLayout(c, kToastH, "업무+개인");
    }

    // ══════════════════════════════════════════════════════════════
    // ⑦ 다중 선택 칩 줄이 두 줄로 접힌 화면(분류가 여럿) — 그래도 칩 줄 아래
    // ══════════════════════════════════════════════════════════════
    {
        dc::Json many = Doc();
        dc::Json cats = many["eventCategories"];
        cats.push(Cat("edu", "교육/연수", "amber"));
        cats.push(Cat("bid", "입찰/견적", "violet"));
        cats.push(Cat("buy", "구매/지출", "teal"));
        cats.push(Cat("home", "집안일", "green"));
        many.set("eventCategories", cats);
        const vc::Frame f = Build(many, "work", 380, 1200);
        CheckLayout(f, kToastH, "칩 두 줄 · 좁은 창");
        Check(f.catRows >= 1, "칩 줄 수", Num(f.catRows));
    }

    std::printf("test_v131: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
