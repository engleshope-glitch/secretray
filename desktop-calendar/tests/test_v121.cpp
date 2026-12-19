// v1.0.21 단위 테스트 — ① 분류 ⚙ 위치(달력 패널 끝) ② 웹 일정수첩 열기 ③ 기념일 동기화·집계
//                        ④ 24색 팔레트 (v1.0.40 — 48색으로 늘어남: 기존 24색은 그대로)
//
//   실기기 피드백(2026-12-08 · 김진현 님)에서 나온 것들을 **숫자로** 다시 확인한다.
//     1. 분류 칩 줄의 ⚙ 가 달력 패널의 **오른쪽 끝**에 붙는다 — 세 패널 자리를 어떻게 바꿔도,
//        창 폭이 좁아도(380·548·620) ⚙ 는 `calPanel.r` 에서 한 칸(28~36px) 안쪽에 있다.
//        (v1.0.20 은 창 맨 오른쪽 `contentR` 이어서 할 일 패널 위로 밀려 있었다.)
//     2. 기념일(`kind:"anniversary"`)은 **해마다 돌아오는 날** — rrule 이 없어도 매년 회차로
//        펼쳐지고, 칩 집계에도 들어간다. 반복 회차가 이미 저장된 경우(localSeries)는 겹치지 않는다.
//     3. 팔레트가 6색 → **24색**. 앞의 6색 이름·값은 v1.0.20 그대로(기존 분류 색이 안 바뀐다).
//        이름은 중복이 없고, 막대 색은 **흰 글자가 읽히는** 밝기(대비 4.5:1 이상)여야 한다.
//     4. `웹 일정수첩 열기` — 실행 파일에 박아 둔 낡은 HTML 사본 대신 **살아 있는 주소**를 쓴다.
//
//   g++ -std=c++17 -O2 -o test_v121 tests/test_v121.cpp native/src/core.cpp \
//       native/src/json.cpp native/src/astro.cpp native/src/terms.cpp \
//       native/src/lunar.cpp native/src/holidays.cpp
#include <cmath>
#include <cstdio>
#include <string>
#include <vector>

#include "../native/src/palette_core.h"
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

static dc::Json Ev(const char* id, const char* date, const char* endDate, const char* time,
                   const char* title, const char* kind, const char* color = "",
                   const char* rrule = "") {
    dc::Json e = dc::Json::Object();
    e.set("id", dc::Json(id));
    e.set("date", dc::Json(date));
    e.set("time", dc::Json(time));
    e.set("endDate", dc::Json(endDate));
    e.set("endTime", dc::Json(""));
    e.set("title", dc::Json(title));
    e.set("kind", dc::Json(kind));
    e.set("color", dc::Json(color));
    e.set("done", dc::Json(false));
    e.set("rrule", dc::Json(rrule));
    return e;
}

static dc::Json MakeDoc() {
    dc::Json doc = dc::Json::Object();
    dc::Json events = dc::Json::Array();
    events.push(Ev("e1", "2026-12-05", "", "", "종일 일정", "work", "blue"));
    events.push(Ev("e2", "2026-12-05", "", "09:00", "시간 일정", "personal", "green"));
    events.push(Ev("e3", "2026-12-03", "2026-12-06", "", "여러 날 일정", "work", "blue"));
    doc.set("events", events);
    dc::Json cats = dc::Json::Array();
    const char* ids[4] = {"work", "personal", "anniversary", "site"};
    const char* names[4] = {"업무", "개인", "기념일", "현장"};
    const char* colors[4] = {"blue", "green", "rose", "teal"};
    for (int i = 0; i < 4; i++) {
        dc::Json c = dc::Json::Object();
        c.set("id", dc::Json(ids[i]));
        c.set("name", dc::Json(names[i]));
        c.set("color", dc::Json(colors[i]));
        cats.push(c);
    }
    doc.set("eventCategories", cats);
    dc::Json todos = dc::Json::Array();
    for (int i = 0; i < 3; i++) {
        dc::Json t = dc::Json::Object();
        t.set("id", dc::Json(("t" + std::to_string(i)).c_str()));
        t.set("text", dc::Json(("할 일 " + std::to_string(i)).c_str()));
        t.set("kind", dc::Json(i % 2 == 0 ? "work" : "personal"));
        t.set("done", dc::Json(false));
        t.set("createdAt", dc::Json("2026-12-01T00:00:00.000Z"));
        todos.push(t);
    }
    doc.set("todos", todos);
    return doc;
}

static vc::Frame Build(const dc::Json& doc, int w, int h, const vc::PanelLayout& L, int dpi = 96,
                       int scale = 100) {
    vc::FrameInput in;
    in.w = w;
    in.h = h;
    in.dpi = dpi;
    in.fontScale = scale;
    in.today = dc::Date{2026, 12, 5};
    in.selected = in.today;
    in.showTodos = true;
    in.layout = L;
    in.doc = &doc;
    vc::Frame f;
    vc::BuildFrame(&f, in);
    return f;
}

static const vc::Chip* ChipOf(const vc::Frame& f, const std::string& id) {
    for (const auto& c : f.chips) {
        if (c.id == id) return &c;
    }
    return nullptr;
}

static double Linear(double c) {
    return c <= 0.04045 ? c / 12.92 : std::pow((c + 0.055) / 1.055, 2.4);
}

static double Luminance(const int* rgb) {
    return 0.2126 * Linear(rgb[0] / 255.0) + 0.7152 * Linear(rgb[1] / 255.0) +
           0.0722 * Linear(rgb[2] / 255.0);
}

static double Contrast(const int* a, const int* b) {
    const double la = Luminance(a), lb = Luminance(b);
    const double hi = std::max(la, lb), lo = std::min(la, lb);
    return (hi + 0.05) / (lo + 0.05);
}

static double Lum(const int rgb[3]) {
    auto ch = [](int v) {
        const double c = v / 255.0;
        return c <= 0.04045 ? c / 12.92 : std::pow((c + 0.055) / 1.055, 2.4);
    };
    return 0.2126 * ch(rgb[0]) + 0.7152 * ch(rgb[1]) + 0.0722 * ch(rgb[2]);
}

int main() {
    const dc::Json doc = MakeDoc();

    // ── 1) 분류 ⚙ 는 달력 패널의 오른쪽 끝 ──────────────────────
    {
        // 기본 배치(달력 가운데 · 할 일 오른쪽 · 일정 목록 아래) — 실기기 창 크기 1200×700
        vc::PanelLayout L;
        for (int i = 0; i < vc::PresetCount; i++) {
            const vc::PanelLayout P = vc::PresetLayout(i);
            for (int width : {1200, 900, 620, 548}) {
                const vc::Frame f = Build(doc, width, 700, P);
                if (!f.calShown || f.catManage.empty()) continue;
                const std::string tag = "프리셋 " + std::to_string(i) + " · 폭 " +
                                        std::to_string(width);
                Check(f.catManage.r == f.calPanel.r, "⚙ 오른쪽 끝 = 달력 패널 오른쪽 끝 " + tag,
                      std::to_string(f.catManage.r) + " vs " + std::to_string(f.calPanel.r));
                Check(f.catManage.r <= f.card.r - 16, "⚙ 가 창 밖으로 나가지 않는다 " + tag);
                // 칩도 달력 패널 안에 머문다
                bool inside = true;
                for (const auto& c : f.chips) {
                    if (c.rc.r > f.calPanel.r || c.rc.l < f.calPanel.l) inside = false;
                }
                Check(inside, "분류 칩이 달력 패널 폭 안에 있다 " + tag);
                // ⚙ 는 칩을 침범하지 않는다
                bool clear = true;
                for (const auto& c : f.chips) {
                    if (c.rc.r > f.catManage.l) clear = false;
                }
                Check(clear, "⚙ 가 칩을 가리지 않는다 " + tag);
            }
        }
        // 할 일 패널을 끈 화면(☑ off) — 달력이 창 폭을 다 쓰므로 ⚙ 는 창 오른쪽 끝
        vc::FrameInput in;
        in.w = 900;
        in.h = 700;
        in.today = dc::Date{2026, 12, 5};
        in.selected = in.today;
        in.showTodos = false;
        in.doc = &doc;
        vc::Frame f;
        vc::BuildFrame(&f, in);
        Check(f.catManage.r == f.calPanel.r, "할 일 패널을 꺼도 ⚙ 는 달력 끝",
              std::to_string(f.catManage.r) + " vs " + std::to_string(f.calPanel.r));
        Check(f.catManage.r == f.card.r - vc::DpAt(16, 96), "그때는 창 오른쪽 여백까지 쓴다");
    }

    // ── 2) 기념일 — 해마다 돌아오는 날 ────────────────────────
    {
        dc::Json d = MakeDoc();
        dc::Json& ev = d["events"];
        // 생일: 몇 년 전 날짜로 한 번 저장(rrule 없음) — v1.0.20 은 그 해에만 보였다
        ev.push(Ev("ann1", "1987-02-07", "", "", "내 생일", "anniversary", "rose"));
        // 이미 회차가 저장된(localSeries) 경우 — 겹쳐 세지 않는다
        dc::Json child = Ev("ann2", "2026-12-12", "", "", "결혼기념일", "anniversary", "rose",
                            "FREQ=YEARLY");
        child.set("localSeries", dc::Json(true));
        child.set("recurring", dc::Json("ann2m"));
        d["events"].push(child);
        dc::Json master = Ev("ann2m", "2015-12-12", "", "", "결혼기념일", "anniversary", "rose",
                             "FREQ=YEARLY");
        d["events"].push(master);

        const dc::Json& cdoc = d;
        const auto dec2015 = dc::BuildEventViews(cdoc, dc::Date{2015, 12, 1}, dc::Date{2015, 12, 31});
        const auto feb2026 = dc::BuildEventViews(cdoc, dc::Date{2026, 2, 1}, dc::Date{2026, 2, 28});
        const auto feb2027 = dc::BuildEventViews(cdoc, dc::Date{2027, 2, 1}, dc::Date{2027, 2, 28});
        int feb26 = 0, feb27 = 0;
        for (const auto& v : feb2026) {
            if (v.kind == "anniversary" && v.title == "내 생일") feb26++;
        }
        for (const auto& v : feb2027) {
            if (v.kind == "anniversary" && v.title == "내 생일") feb27++;
        }
        Check(feb26 == 1, "rrule 없는 기념일이 2026년 2월에 보인다", std::to_string(feb26));
        Check(feb27 == 1, "rrule 없는 기념일이 2027년 2월에도 보인다", std::to_string(feb27));
        const auto feb1987 = dc::BuildEventViews(cdoc, dc::Date{1987, 2, 1}, dc::Date{1987, 2, 28});
        int f87 = 0;
        for (const auto& v : feb1987) {
            if (v.title == "내 생일") f87++;
        }
        Check(f87 == 1, "저장된 해(1987)에도 한 번만 보인다(중복 없음)", std::to_string(f87));

        // 결혼기념일(2026-12-12) — 12월 화면에 한 번만
        const auto dec2026 = dc::BuildEventViews(cdoc, dc::Date{2026, 12, 1}, dc::Date{2026, 12, 31});
        int wed = 0;
        for (const auto& v : dec2026) {
            if (v.title == "결혼기념일") wed++;
        }
        Check(wed == 1, "저장된 회차 + 머리가 겹치지 않는다", std::to_string(wed));
        const auto dec2027 = dc::BuildEventViews(cdoc, dc::Date{2027, 12, 1}, dc::Date{2027, 12, 31});
        int wed27 = 0;
        for (const auto& v : dec2027) {
            if (v.title == "결혼기념일") wed27++;
        }
        Check(wed27 == 1, "이듬해 12월에도 보인다", std::to_string(wed27));
        (void)dec2015;

        // 칩 집계 — 2026년 12월 화면에서 `기념일 N건`
        const vc::Frame f = Build(cdoc, 1200, 700, vc::PanelLayout());
        const vc::Chip* chip = ChipOf(f, "anniversary");
        Check(chip != nullptr, "기념일 칩이 있다");
        // v1.0.23 — 칩은 폰·웹과 같이 **전체 누계**를 센다. 이 문서에는 기념일이 3건(1987 생일 ·
        //   2015 결혼기념일 머리 · 2026 회차) 있고, 그 달(12월)에 보이는 것은 1건이다.
        Check(chip && chip->count == 3, "기념일 칩이 전체 3건으로 집계된다(v1.0.23)",
              chip ? std::to_string(chip->count) : "-");

        // `repeat: "yearly"` 변형(예전 저장분)도 매년으로 읽는다
        dc::Json r = MakeDoc();
        dc::Json old = Ev("old1", "2010-06-01", "", "", "옛 기념일", "anniversary", "rose");
        old.set("repeat", dc::Json("yearly"));
        r["events"].push(old);
        const auto jun2026 = dc::BuildEventViews(r, dc::Date{2026, 6, 1}, dc::Date{2026, 6, 30});
        int readOld = 0;
        for (const auto& v : jun2026) {
            if (v.title == "옛 기념일") readOld++;
        }
        Check(readOld == 1, "repeat=yearly 변형도 매년 회차로 읽는다", std::to_string(readOld));

        // 기념일이 아닌 일정은 매년으로 펼치지 않는다(업무 일정은 그 해에만)
        const auto feb26work = dc::BuildEventViews(cdoc, dc::Date{2027, 12, 1}, dc::Date{2027, 12, 31});
        int workCount = 0;
        for (const auto& v : feb26work) {
            if (v.kind == "work") workCount++;
        }
        Check(workCount == 0, "업무 일정은 해마다 펼치지 않는다", std::to_string(workCount));

        // 목록(그 날)에도 기념일이 나온다
        const auto day = dc::EventsOnDay(cdoc, dc::Date{2026, 12, 12});
        int onDay = 0;
        for (const auto& v : day) {
            if (v.kind == "anniversary") onDay++;
        }
        Check(onDay == 1, "2026-12-12 목록에 기념일이 한 건", std::to_string(onDay));
    }

    // ── 3) 48색 팔레트 (v1.0.40: 기존 24색 유지 + 밝은 24색) ─────────────
    {
        Check(dc::ColorCount() == 48, "팔레트가 48색", std::to_string(dc::ColorCount()));
        const dc::ColorDef* k = dc::ColorDefs();
        // 앞의 6색은 v1.0.20 값 그대로(저장된 분류 색이 달라지면 안 된다)
        const int oldBar[6][3] = {{90, 104, 154}, {72, 122, 104}, {154, 74, 96},
                                  {108, 90, 152}, {150, 110, 46}, {44, 108, 120}};
        const int oldFgL[6][3] = {{86, 104, 170}, {56, 120, 96}, {176, 80, 100},
                                  {110, 90, 170}, {176, 120, 36}, {40, 120, 136}};
        const int oldFgD[6][3] = {{122, 146, 226}, {86, 160, 132}, {206, 112, 132},
                                  {146, 124, 214}, {206, 152, 62}, {74, 158, 172}};
        const char* oldNames[6] = {"blue", "green", "rose", "violet", "amber", "teal"};
        for (int i = 0; i < 6; i++) {
            const std::string tag = "색 " + std::to_string(i);
            Check(std::string(k[i].name) == oldNames[i], "앞 6색 이름 그대로 " + tag);
            for (int c = 0; c < 3; c++) {
                Check(k[i].bar[c] == oldBar[i][c], "앞 6색 막대값 그대로 " + tag);
                Check(k[i].fgLight[c] == oldFgL[i][c], "앞 6색 라이트 글자값 그대로 " + tag);
                Check(k[i].fgDark[c] == oldFgD[i][c], "앞 6색 다크 글자값 그대로 " + tag);
            }
        }
        // 이름 중복 없음 · 이름→번호 왕복
        for (int i = 0; i < dc::ColorCount(); i++) {
            for (int j = i + 1; j < dc::ColorCount(); j++) {
                Check(std::string(k[i].name) != std::string(k[j].name),
                      "색 이름이 겹치지 않는다", std::string(k[i].name) + "/" + k[j].name);
            }
            Check(dc::ColorIndexByName(k[i].name) == i, "이름→번호 왕복",
                  std::string(k[i].name));
        }
        Check(dc::ColorIndexByName("magenta") == 19, "새 색 이름을 찾는다");
        Check(dc::ColorIndexByName("no-such-color") == -1, "모르는 색은 -1");
        Check(std::string(dc::ColorNameAt(-5)) == "blue", "번호가 범위를 벗어나면 첫 색");
        Check(std::string(dc::ColorNameAt(999)) == "blue", "번호가 범위를 벗어나면 첫 색");

        // 기존 24색(0~23)은 v1.0.21 값 그대로 — 막대 위 흰 글씨 대비(앞 6색은 v1.0.15~20 값 그대로라 하한을 낮춘다)
        //   · 라이트/다크 글자색 대비도 확인한다.
        // v1.0.40 의 밝은 24색(24~47)은 대표색을 밝게 보여 주는 색이라 막대 바탕으로 쓸 때는
        //   반투명 채움 + fgLight/fgDark 글자로 그린다(흰 글씨를 얹지 않는다) — 글자 대비만 4.5:1 이상이면 된다.
        const int white[3] = {250, 252, 255};
        const int lightBg[3] = {255, 255, 255};
        const int darkBg[3] = {36, 41, 58};
        for (int i = 0; i < dc::ColorCount(); i++) {
            const std::string tag = k[i].name;
            const bool legacy6 = (i < 6);
            const bool legacy24 = (i < dc::ColorLegacyCountValue);
            const double wantFgL = legacy6 ? 3.7 : 4.5;
            const double wantFgD = legacy6 ? 4.1 : 4.5;
            if (legacy24) {
                const double cw = Contrast(k[i].bar, white);
                Check(cw >= (legacy6 ? 4.4 : 4.5), "막대 위 흰 글씨 대비 " + tag, std::to_string(cw));
            } else {
                // 밝은 24색은 대표색이 밝다(상대 휘도 0.28 초과).
                Check(Lum(k[i].bar) > 0.28, "밝은 색 대표색이 밝다 " + tag, std::to_string(Lum(k[i].bar)));
            }
            const double cl = Contrast(k[i].fgLight, lightBg);
            Check(cl >= wantFgL, "라이트 카드 글자 대비 " + tag, std::to_string(cl));
            const double cd = Contrast(k[i].fgDark, darkBg);
            Check(cd >= wantFgD, "다크 카드 글자 대비 " + tag, std::to_string(cd));
        }
        // 48색이 서로 구분된다(색 점으로 봐도 같은 색이 아니다)
        int tooClose = 0;
        for (int i = 0; i < dc::ColorCount(); i++) {
            for (int j = i + 1; j < dc::ColorCount(); j++) {
                const int d = std::abs(k[i].bar[0] - k[j].bar[0]) +
                              std::abs(k[i].bar[1] - k[j].bar[1]) +
                              std::abs(k[i].bar[2] - k[j].bar[2]);
                if (d < 25) tooClose++;
            }
        }
        Check(tooClose == 0, "가까운 색 쌍이 없다(합 25 이상)", std::to_string(tooClose));

        // 팔레트가 화면 팔레트로 옮겨진다 — 프리셋 48칸이 채워지고 앞 6색은 예전 값
        const vc::Palette dark = vc::PaletteFor(true);
        const vc::Palette light = vc::PaletteFor(false);
        Check(dark.bar[23].r == k[23].bar[0] && dark.barFg[23].r == k[23].fgDark[0],
              "다크 팔레트 24번째 색");
        Check(dark.bar[24].r == k[24].bar[0] && dark.barFg[24].r == k[24].fgDark[0] &&
                  light.barFg[47].r == k[47].fgLight[0],
              "48색 팔레트의 밝은 24색 칸(24·48번째)");
        Check(light.barFg[19].r == k[19].fgLight[0] && light.barFg[19].g == k[19].fgLight[1],
              "라이트 팔레트 20번째 글자색");
        Check(dark.bar[0].r == 90 && dark.bar[0].g == 104 && dark.bar[0].b == 154,
              "0번(blue)은 v1.0.20 그대로");
        Check(dark.barSoft[5].r > 0 && dark.barSoft[5].r < dark.bar[0].r + 200,
              "여러 날 띠 색도 채워진다");

        // 분류 색 이름이 24색 모두 **저장 가능**해야 한다(모르는 이름으로 떨어지지 않는다)
        dc::Json d = MakeDoc();
        bool addOk = true;
        for (int i = 0; i < dc::ColorCount(); i++) {
            std::string err;
            const std::string name = "분류" + std::to_string(i);
            if (!dc::AddEventCategory(&d, name, k[i].name, dc::NowIso(), &err)) addOk = false;
            bool found = false;
            for (const auto& c : dc::EventCatsAlive(d)) {
                if (c.name == name && c.color == k[i].name) found = true;
            }
            if (!found) addOk = false;
        }
        Check(addOk, "48색 모두 분류에 저장되고 그대로 읽힌다");
        // 할 일 분류도 같은 팔레트
        Check(dc::TodoColorIndexOf("magenta") == 19, "할 일 분류도 48색을 읽는다");
        Check(dc::TodoColorIndexOf("strawberry") == 24, "할 일 분류도 밝은 24색을 읽는다");
        Check(dc::ValidTodoCatColor("magenta") && dc::ValidTodoCatColor("strawberry") &&
                  !dc::ValidTodoCatColor("no-such"),
              "할 일 분류 색 검사도 48색");
        // 칩·막대 색 번호가 프리셋 48 안에서 논다
        for (const auto& c : dc::EventCatsAlive(d)) {
            const int idx = vc::CategoryColorIndex(d, c.id);
            Check(idx >= 0 && idx < vc::kPresetCount, "분류 색 번호가 프리셋 안", c.name);
        }
    }

    // ── 4) 기념일 색·칩이 24색 팔레트에서도 제자리 ────────────────
    {
        dc::Json d = MakeDoc();
        dc::Json& cats = d["eventCategories"];
        for (auto& c : cats.itemsMutable()) {
            if (c["id"].asString() == "anniversary") c.set("color", dc::Json("magenta"));
        }
        const vc::Frame f = Build(d, 1200, 700, vc::PanelLayout());
        const vc::Chip* chip = ChipOf(f, "anniversary");
        Check(chip && chip->colorIndex == 19, "기념일 칩 색이 magenta(19)",
              chip ? std::to_string(chip->colorIndex) : "-");
    }

    std::printf("\nv1.0.21 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
