// v1.0.24 단위 테스트 — 달력 막대 글자의 세로 정중앙
//
//   실기기 피드백(2026-12-08 · 김진현 님 PC): 12일 칸의 `경형 인의초 원판 입고` · `휴무` 막대에서
//   **글자가 아래 테두리 선에 거의 닿아 보이고 위쪽 여백이 더 넓다**. 확대 크롭으로 재어 보니
//   잉크 위 2줄 · 아래 1줄 — 정확히 1px 내려앉아 있었다. 원인은 두 가지였다.
//
//     1. canvas_core.h `InkCenterOffsetY` 가 (inkTop+inkBottom)/2 로 먼저 반으로 나눠 0.5px 을
//        **아래로** 버렸다. 한글 10px 글자의 잉크는 9~11줄(홀수)이라 거의 늘 0.5px 이 남았고,
//        그것이 매번 아래로 붙어 1px 이 되었다.
//     2. 막대 15px · 글자 10px → 테두리 2줄을 빼면 안쪽 13줄에 잉크 10줄. 여백이 위아래 1.5px 뿐이라
//        반 픽셀만 틀어져도 '닿은' 것처럼 보였다.
//
//   이 테스트는 ① 새 이동량 계산(반 픽셀을 아래로, 아래로 치우치지 않음) ② 막대 높이가 글자 크기에서
//   나오는지(잉크 위아래 2px 이상) ③ 줄 간격이 예전과 같아 **한 줄에 서는 막대 수가 줄지 않는지**를
//   숫자로 확인한다.
//
//   g++ -std=c++17 -O2 -o test_v124 tests/test_v124.cpp native/src/core.cpp native/src/json.cpp \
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

// ── 문서 만들기(막대가 여러 줄 서도록 일정을 넣는다) ──────────────
static dc::Json Ev(const char* id, const char* date, const char* endDate, const char* time,
                   const char* title, const char* kind) {
    dc::Json e = dc::Json::Object();
    e.set("id", dc::Json(id));
    e.set("date", dc::Json(date));
    e.set("time", dc::Json(time));
    e.set("endDate", dc::Json(endDate));
    e.set("endTime", dc::Json(""));
    e.set("title", dc::Json(title));
    e.set("kind", dc::Json(kind));
    e.set("memo", dc::Json(""));
    e.set("important", dc::Json(false));
    e.set("done", dc::Json(false));
    e.set("recurring", dc::Json(""));
    e.set("googleRecurringId", dc::Json(""));
    e.set("createdAt", dc::Json("2026-01-01T00:00:00.000Z"));
    e.set("googleEventId", dc::Json(""));
    e.set("googleUpdated", dc::Json(""));
    e.set("googleSig", dc::Json(""));
    e.set("rrule", dc::Json(""));
    e.set("localSeries", dc::Json(false));
    e.set("googleRruleSig", dc::Json(""));
    e.set("gcalEventType", dc::Json(""));
    return e;
}

// 12일 칸에 실기기와 같은 세 줄(종일 둘 + 시간 하나)을 세운다.
static dc::Json BusyDoc() {
    dc::Json doc = dc::Json::Object();
    dc::Json events = dc::Json::Array();
    events.push(Ev("e1", "2026-12-12", "", "", "경형 인의초 원판 입고", "work"));
    events.push(Ev("e2", "2026-12-12", "", "", "휴무", "personal"));
    events.push(Ev("e3", "2026-12-12", "", "09:00", "월급", "work"));
    events.push(Ev("e4", "2026-12-12", "", "13:00", "자기♥️", "anniversary"));
    events.push(Ev("e5", "2026-12-02", "2026-12-04", "", "관리감독자 교육", "work"));
    doc.set("events", events);
    return doc;
}

static vc::Frame Build(const dc::Json& doc, int w, int h, int dpi = 96, int fontScale = 100) {
    vc::FrameInput in;
    in.w = w;
    in.h = h;
    in.dpi = dpi;
    in.fontScale = fontScale;
    in.today = dc::Date{2026, 12, 12};
    in.selected = dc::Date{2026, 12, 12};
    in.eventFilter = "all";
    in.doc = &doc;
    vc::Frame f;
    vc::BuildFrame(&f, in);
    return f;
}

// 한 칸에 선 줄 수(세로 위치가 다른 막대 개수)
static int LaneCount(const vc::Frame& f) {
    int most = 0;
    for (const auto& c : f.cells) {
        std::vector<int> tops;
        for (const auto& b : c.bars) {
            bool seen = false;
            for (int t : tops) {
                if (t == b.rc.t) seen = true;
            }
            if (!seen) tops.push_back(b.rc.t);
        }
        if (static_cast<int>(tops.size()) > most) most = static_cast<int>(tops.size());
    }
    return most;
}

// v1.0.23 까지의 줄 간격 — 회귀 비교용(15px 막대 + 2px 간격 · view_core 의 DpAt 는 내림).
static int OldPitch(int dpi) { return vc::DpAt(15, dpi) + vc::DpAt(2, dpi); }

int main() {
    // ── 1) 잉크 중심 이동량 — 반 픽셀을 아래로, 아래로 치우치지 않는다 ──────────
    {
        // 실기기 값: 막대 15px · 잉크 10줄(pad 만큼 내려 그린다)
        //   잉크가 2~11(상자 기준) → 중심 6.5, 상자 중심 7 → 0.5px 아래로 → floor(0.5) = 0
        Check(dc::InkCenterOffsetY(15, 12, 21, 10) == 0,
              "잉크 중심이 반 픽셀 위면 그대로(반 픽셀은 아래 여백으로)",
              std::to_string(dc::InkCenterOffsetY(15, 12, 21, 10)));
        //   잉크가 1~10 → 중심 5.5, 1.5px 아래로 → 1
        Check(dc::InkCenterOffsetY(15, 11, 20, 10) == 1,
              "1.5px 위면 1px 내린다", std::to_string(dc::InkCenterOffsetY(15, 11, 20, 10)));
        //   예전(v1.0.19) 계산은 같은 경우에 2 를 냈다 — 그것이 1px 내려앉은 원인.
        Check(((15 - 1) / 2 - (((12 + 21) / 2) - 10)) == 1,
              "예전 식은 0.5px 를 아래로 버려 1px 아래로 갔다(원인 재현)");

        // 아래로 치우치지 않는다: 어떤 잉크 위치든 '목표 이동량'의 반올림보다 크지 않다.
        bool noBias = true;
        for (int h = 12; h <= 30; h++) {
            for (int inkH = 6; inkH <= h; inkH++) {
                for (int top = 0; top + inkH - 1 < h; top++) {
                    const int pad = 7;
                    const int bottom = top + inkH - 1;
                    const int shift2 = (h - 1) - (top + bottom);   // pad 는 상쇄된다
                    const int dy = dc::InkCenterOffsetY(h, top + pad, bottom + pad, pad);
                    if (2 * dy > shift2 + 1) noBias = false;       // 반 픽셀보다 더 내려가지 않는다
                    if (2 * dy < shift2 - 1) noBias = false;       // 반 픽셀보다 더 올라가지도 않는다
                }
            }
        }
        Check(noBias, "모든 상자·잉크 높이에서 이동량이 반 픽셀 안쪽이다");

        // 잉크가 없으면 0
        Check(dc::InkCenterOffsetY(15, 4, 3, 0) == 0, "잉크가 없으면 0");
    }

    // ── 2) 막대 16px · 잉크 10줄 → 위아래 여백이 **똑같이** 3줄 ─────────────
    {
        // 10px 나눔스퀘어라운드 한글의 잉크는 기준선 위 8 · 아래 1 = 10줄(FreeType 실측).
        //   마스크에 pad 만큼 내려 그리므로 상자 기준 잉크는 pad+2 ~ pad+11.
        for (int pad : {0, 7, 16}) {
            const int top = pad + 2, bottom = pad + 11;
            const int dy = dc::InkCenterOffsetY(16, top, bottom, pad);
            const int slackTop = dc::InkSlackTop(16, top, bottom, pad);
            const int slackBottom = dc::InkSlackBottom(16, top, bottom, pad);
            Check(slackTop == slackBottom && slackTop == 3,
                  "16px 막대에서 잉크 위아래 여백이 3줄로 같다 (pad " + std::to_string(pad) + ")",
                  std::to_string(slackTop) + "/" + std::to_string(slackBottom) + " dy=" +
                      std::to_string(dy));
        }
        // 예전 15px 막대에서는 같은 잉크가 3/2 로 갈라졌다(실기기 스크린샷과 같은 값)
        const int oldDy = ((15 - 1) / 2 - (((12 + 21) / 2) - 10));
        Check(oldDy == 1, "15px 막대에서 1px 내려앉던 값 재현");
    }

    // ── 3) 막대 높이·간격은 글자 크기에서 나온다 ─────────────────────
    {
        const vc::BarLane base = vc::BarLaneMetrics(100, 96);
        Check(base.barH == 16 && base.barGap == 1 && base.pitch == 17,
              "100% · 96dpi → 막대 16px · 간격 1px · 간격합 17px",
              std::to_string(base.barH) + "/" + std::to_string(base.barGap) + "/" +
                  std::to_string(base.pitch));
        Check(base.fontPx == 10, "막대 글자 10px(native_view MakeFont(10) 과 같다)");

        for (int dpi : {96, 120, 144, 168, 192, 240}) {
            for (int fs : {85, 100, 115, 130}) {
                const vc::BarLane l = vc::BarLaneMetrics(fs, dpi);
                // 잉크(≈글자px) 위아래로 테두리 1줄 + 여백 2줄 이상
                Check(l.barH - l.fontPx >= 5,
                      "막대 높이가 글자보다 5px 이상 크다 (dpi " + std::to_string(dpi) + " · " +
                          std::to_string(fs) + "%)",
                      std::to_string(l.barH) + " vs " + std::to_string(l.fontPx));
                Check(l.barGap >= 1, "막대 사이가 최소 1px (dpi " + std::to_string(dpi) + " · " +
                                         std::to_string(fs) + "%)");
                // 글자 크기가 같으면 줄 간격이 예전보다 줄지 않는다 → 한 줄에 서는 막대 수가 같다
                if (fs == 100) {
                    Check(l.pitch >= OldPitch(dpi),
                          "글자 100% 에서 줄 간격이 v1.0.23 이상 (dpi " + std::to_string(dpi) + ")",
                          std::to_string(l.pitch) + " vs " + std::to_string(OldPitch(dpi)));
                }
            }
        }
    }

    // ── 4) 실제 배치 — 가장 좁은 창에서도 막대가 서고, 줄 수가 줄지 않는다 ─────
    {
        const dc::Json doc = BusyDoc();
        struct Case {
            int w, h, dpi;
        } cases[] = {{380, 560, 96}, {548, 800, 96}, {620, 820, 96}, {1200, 820, 96},
                     {620, 820, 144}, {1200, 820, 192}};
        for (const Case& c : cases) {
            const vc::Frame f = Build(doc, c.w, c.h, c.dpi);
            const vc::BarLane lane = vc::BarLaneMetrics(100, c.dpi);
            int bars = 0;
            bool heightOk = true, insideOk = true;
            for (const auto& cell : f.cells) {
                for (const auto& b : cell.bars) {
                    bars++;
                    if (b.rc.h() != lane.barH) heightOk = false;
                    if (!(b.rc.t >= cell.rc.t && b.rc.b <= cell.rc.b)) insideOk = false;
                }
            }
            const std::string where = std::to_string(c.w) + "x" + std::to_string(c.h) +
                                      " · dpi " + std::to_string(c.dpi);
            Check(bars > 0, "막대가 하나 이상 선다 (" + where + ")");
            Check(heightOk, "막대 높이가 BarLaneMetrics 값과 같다 (" + where + ")");
            Check(insideOk, "막대가 칸 밖으로 나가지 않는다 (" + where + ")");
            Check(LaneCount(f) >= 1, "한 칸에 최소 한 줄 (" + where + ")");
        }

        // 줄 수는 예전(15+2)과 같아야 한다 — 높이를 여러 가지로 훑어 확인.
        int compared = 0;
        for (int h = 420; h <= 1000; h += 7) {
            for (int w : {380, 620, 1200}) {
                const vc::Frame f = Build(doc, w, h, 96);
                const int cellH = f.cellH;
                const int barsTop = vc::DpAt(4, 96) + vc::DpAt(22, 96) + vc::DpAt(1, 96);
                const int room = cellH - vc::DpAt(3, 96) - barsTop;
                const int oldLanes = room > 0 ? room / OldPitch(96) : 0;
                const int newLanes = room > 0 ? room / (f.barH + f.barGap) : 0;
                if (newLanes < oldLanes) {
                    Check(false, "줄 수가 줄었다", std::to_string(w) + "x" + std::to_string(h));
                }
                compared++;
            }
        }
        Check(compared > 100, "여러 창 크기에서 줄 수를 비교했다", std::to_string(compared));
    }

    std::printf("v1.0.24 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
