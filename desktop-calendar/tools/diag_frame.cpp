// 화면 배치 진단기 — 실제 document.json 으로 vc::BuildFrame 을 돌려, 어느 칸에 어떤 막대가
// 실제로 서는지(그리고 왜 서지 않는지)를 찍는다.
//
//   g++-14 -std=c++17 -O2 -Inative/src -o diag_frame tools/diag_frame.cpp \
//       native/src/json.cpp native/src/core.cpp native/src/astro.cpp native/src/terms.cpp \
//       native/src/lunar.cpp native/src/holidays.cpp
//   ./diag_frame document.json 1580 1023 2026-12-08
#include <cstdio>
#include <cstdlib>
#include <string>

#include "core.h"
#include "json.h"
#include "view_core.h"

int main(int argc, char** argv) {
    if (argc < 2) {
        std::fprintf(stderr, "usage: diag_frame <document.json> [w] [h] [today]\n");
        return 2;
    }
    FILE* f = std::fopen(argv[1], "rb");
    if (!f) {
        std::fprintf(stderr, "열지 못함: %s\n", argv[1]);
        return 1;
    }
    std::string text;
    char buf[8192];
    size_t n;
    while ((n = std::fread(buf, 1, sizeof(buf), f)) > 0) text.append(buf, n);
    std::fclose(f);
    bool ok = false;
    dc::Json doc = dc::Json::Parse(text, &ok);
    if (!ok || !doc.isObject()) {
        std::fprintf(stderr, "JSON 파싱 실패\n");
        return 1;
    }

    int w = argc > 2 ? atoi(argv[2]) : 1580;
    int h = argc > 3 ? atoi(argv[3]) : 1023;
    dc::Date today = argc > 4 ? dc::ParseIso(argv[4]) : dc::Date{2026, 12, 8};

    vc::FrameInput in;
    in.w = w;
    in.h = h;
    in.dpi = 96;
    in.fontScale = argc > 6 ? atoi(argv[6]) : 100;
    in.today = today;
    in.selected = today;
    in.doc = &doc;
    in.eventFilter = argc > 5 ? argv[5] : "all";
    in.showTodos = true;
    in.showHoliday = true;
    in.showTerms = true;
    vc::Frame fr;
    vc::BuildFrame(&fr, in);

    std::printf("프레임 %dx%d · 달력보임=%d · 목록보임=%d · 칩:", w, h, fr.calShown ? 1 : 0,
                fr.listShown ? 1 : 0);
    for (const auto& c : fr.chips) {
        std::printf(" %s=%d", c.id.c_str(), c.count);
    }
    std::printf("\n셀 높이 %d · 막대 높이 %d · barsTop %d · 줄(lane) 최대 %d\n", fr.cellH, fr.barH,
                fr.barsTop, fr.cellH > 0 ? (fr.cellH - 3 - fr.barsTop) / (fr.barH + fr.barGap) : 0);
    std::printf("monthEvents %d · dayEvents %d\n", static_cast<int>(fr.monthEvents.size()),
                static_cast<int>(fr.dayEvents.size()));

    std::printf("\n[칸별 막대] (칠 = 일자 · 숨김 = 그 칸에서 자리를 못 받은 일정 수)\n");
    for (const auto& c : fr.cells) {
        bool interesting = !c.bars.empty() || c.hiddenCount > 0;
        if (!interesting) continue;
        std::printf("  %s%s: 막대 %d · 숨김 %d\n", dc::FormatIso(c.date).c_str(),
                    c.inMonth ? "" : "(다른 달)", static_cast<int>(c.bars.size()), c.hiddenCount);
        for (const auto& b : c.bars) {
            std::printf("      - id=%s style=%d rc=(%d,%d %dx%d)\n", b.id.c_str(),
                        static_cast<int>(b.style), b.rc.l, b.rc.t, b.rc.w(), b.rc.h());
        }
    }

    std::printf("\n[월 단위 목록(monthEvents)]\n");
    for (const auto& ev : fr.monthEvents) {
        std::printf("  %s | %-10s | %s | %s\n", ev.startKey.c_str(), ev.kind.c_str(),
                    ev.title.c_str(), ev.timed ? ev.time.c_str() : "종일");
    }
    return 0;
}
