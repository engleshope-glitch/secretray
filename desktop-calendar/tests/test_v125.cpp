// v1.0.25 단위 테스트 — ① 부팅 시 자동 실행(등록 판정) ② 글자 크기 115% 막대 글자 잘림
//
//   실기기 제보(2026-12-09 · 김진현 님 PC)
//     ① "설정에서 'Windows 시작 시 자동 실행'을 체크해도 부팅하면 안 켜진다"
//     ② "글자 크기를 115% 로 두면 일정 막대 글자가 칸을 벗어나 잘린다" (100%·130% 는 멀쩡)
//
//   ① 의 원인은 **판정**이었다 — v1.0.24 는 레지스트리 값이 '있는지'만 보고 켜짐으로 봤고, 설정 창은
//      `wantStartup != IsStartupEnabled()` 일 때만 등록했다. 압축을 새 폴더에 풀면 예전 판의 경로가
//      남아 체크는 켜져 보이는데 등록된 명령은 없는 파일을 가리켰다. 쓴 값의 반환값도 보지 않았고,
//      Windows '시작 앱' 스위치·`--startup` 인자도 없었다.
//      → startup_core.h 의 순수 함수들을 여기서 확인한다.
//   ② 의 원인은 **잉크가 글자 px 보다 2줄 더 나오는 것** — 10px 는 10줄인데 11px(115%)는 12줄이다.
//      v1.0.24 의 막대 높이(글자+5px = 16px)로는 테두리 2줄을 빼면 여백이 1px 뿐이었다.
//      → 막대 높이를 잉크 표에서 거꾸로 잡는지(잉크 + 여백 2px×2 + 테두리 1px×2)를 확인한다.
//
//   g++ -std=c++17 -O2 -o test_v125 tests/test_v125.cpp native/src/core.cpp native/src/json.cpp \
//       native/src/astro.cpp native/src/terms.cpp native/src/lunar.cpp native/src/holidays.cpp
#include <cstdio>
#include <string>
#include <vector>

#include "../native/src/startup_core.h"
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
    // UTF-32(wchar_t) → UTF-8 — 한글 문구를 그대로 비교한다.
    std::string out;
    for (wchar_t wc : s) {
        unsigned int c = static_cast<unsigned int>(wc);
        if (c < 0x80) {
            out.push_back(static_cast<char>(c));
        } else if (c < 0x800) {
            out.push_back(static_cast<char>(0xC0 | (c >> 6)));
            out.push_back(static_cast<char>(0x80 | (c & 0x3F)));
        } else if (c < 0x10000) {
            out.push_back(static_cast<char>(0xE0 | (c >> 12)));
            out.push_back(static_cast<char>(0x80 | ((c >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (c & 0x3F)));
        } else {
            out.push_back(static_cast<char>(0xF0 | (c >> 18)));
            out.push_back(static_cast<char>(0x80 | ((c >> 12) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | ((c >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (c & 0x3F)));
        }
    }
    return out;
}

// ── 문서 ──────────────────────────────────────────────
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

static dc::Json BusyDoc() {
    dc::Json doc = dc::Json::Object();
    dc::Json events = dc::Json::Array();
    events.push(Ev("e1", "2026-12-12", "", "", "경형 인의초 원판 입고", "work"));
    events.push(Ev("e2", "2026-12-12", "", "", "휴무", "personal"));
    events.push(Ev("e3", "2026-12-12", "", "09:00", "월급", "work"));
    events.push(Ev("e4", "2026-12-12", "", "13:00", "자기♥️", "anniversary"));
    events.push(Ev("e5", "2026-12-02", "2026-12-04", "", "관리감독자 교육", "work"));
    events.push(Ev("e6", "2026-12-12", "2026-12-14", "", "현장 점검", "work"));
    events.push(Ev("e7", "2026-12-12", "", "16:30", "입고", "work"));
    doc.set("events", events);
    return doc;
}

static vc::Frame Build(const dc::Json& doc, int w, int h, int dpi, int fontScale) {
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

static int OldPitch(int dpi) { return vc::DpAt(15, dpi) + vc::DpAt(2, dpi); }

int main() {
    // ══════════════════════════════════════════════════════════════
    // ① 자동 실행 — 등록 판정 (startup_core.h)
    // ══════════════════════════════════════════════════════════════
    const std::wstring exe = L"C:\\Users\\파르웬\\Desktop\\DesktopCalendar\\DesktopCalendar.exe";

    // 등록 명령 — 경로는 반드시 따옴표, 그리고 --startup
    {
        const std::wstring cmd = sc::BuildStartupCommand(exe);
        Check(cmd == L"\"" + exe + L"\" --startup", "등록 명령 = \"경로\" --startup", W(cmd));

        std::wstring parsed;
        bool arg = false;
        Check(sc::ParseCommand(cmd, &parsed, &arg), "등록 명령을 다시 해석한다");
        Check(parsed == exe, "해석한 경로가 원래 경로와 같다", W(parsed));
        Check(arg, "--startup 인자를 읽는다");
        Check(sc::SamePath(parsed, exe), "경로 비교(대소문자·따옴표 무시)");

        // 공백이 있는 폴더 — 따옴표가 없으면 경로가 잘린다(그래서 따옴표가 필요하다)
        const std::wstring spaced = L"C:\\Program Files\\DesktopCalendar\\DesktopCalendar.exe";
        Check(sc::BuildStartupCommand(spaced) == L"\"" + spaced + L"\" --startup",
              "공백 있는 경로도 따옴표로 감싼다");
        std::wstring noQuote;
        bool na = false;
        sc::ParseCommand(spaced + L" --startup", &noQuote, &na);
        Check(!sc::SamePath(noQuote, spaced), "따옴표가 없으면 경로가 잘린다(따옴표가 필요한 이유)");
    }

    // 경로 비교 — 대소문자·슬래시·끝 백슬래시·앞뒤 공백
    {
        Check(sc::SamePath(L"C:\\A\\B.EXE", L"c:/a/b.exe"), "대소문자·슬래시 무시");
        Check(sc::SamePath(L"\"C:\\A\\B.EXE\"", L"C:\\A\\B.EXE"), "따옴표 무시");
        Check(sc::SamePath(L"C:\\A\\B\\", L"C:\\A\\B"), "끝 백슬래시 무시");
        Check(!sc::SamePath(L"C:\\A\\B.EXE", L"C:\\A\\C.EXE"), "다른 파일은 다르다");
        Check(!sc::SamePath(L"", L"C:\\A\\B.EXE"), "빈 값은 같지 않다");
    }

    // 상태 판정 — 실기기에서 났던 경우를 그대로 만든다
    {
        const std::wstring good = sc::BuildStartupCommand(exe);
        Check(sc::Evaluate(false, L"", false, exe) == sc::StartupMissing, "값이 없으면 등록 안 됨");
        Check(sc::Evaluate(true, good, false, exe) == sc::StartupOk, "이 파일 + --startup = 정상");

        // ① 압축을 새 폴더에 푼 뒤 — 예전 판의 경로가 남아 있다(체크는 켜져 보이는데 실행이 안 됨)
        const std::wstring oldPath = L"C:\\Users\\파르웬\\Downloads\\DesktopCalendar-v1.0.24\\DesktopCalendar.exe";
        Check(sc::Evaluate(true, sc::BuildStartupCommand(oldPath), false, exe) == sc::StartupOtherPath,
              "예전 폴더 경로가 남아 있으면 '다른 경로' — 자동 실행이 안 되는 원인");

        // ② 옛 판이 만든 값 — 경로는 맞지만 인자가 없다
        Check(sc::Evaluate(true, L"\"" + exe + L"\"", false, exe) == sc::StartupNoArg,
              "경로는 맞고 인자만 없으면 '인자 없음'(다시 등록한다)");

        // ③ Windows '시작 앱'에서 꺼 둔 경우
        Check(sc::Evaluate(true, good, true, exe) == sc::StartupDisabled,
              "Windows 시작 앱이 꺼져 있으면 '꺼짐'");

        // ④ 값이 비었거나 해석할 수 없다
        Check(sc::Evaluate(true, L"", false, exe) == sc::StartupInvalid, "빈 값은 잘못된 등록");
    }

    // Windows 시작 앱 스위치 바이트
    {
        const unsigned char enabled[12] = {0x02, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        const unsigned char enabled6[12] = {0x06, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        const unsigned char disabled[12] = {0x03, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        const unsigned char disabled7[12] = {0x07, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        const unsigned char other[12] = {0x00, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        Check(!sc::ApprovedDisabled(enabled, 12), "0x02 = 사용");
        Check(!sc::ApprovedDisabled(enabled6, 12), "0x06 = 사용");
        Check(sc::ApprovedDisabled(disabled, 12), "0x03 = 사용 안 함");
        Check(sc::ApprovedDisabled(disabled7, 12), "0x07 = 사용 안 함");
        Check(!sc::ApprovedDisabled(other, 12), "모르는 값은 '꺼짐'으로 단정하지 않는다");
        Check(!sc::ApprovedDisabled(nullptr, 0), "값이 없으면 꺼짐이 아니다(기본 = 사용)");
    }

    // 상태 문구 — 설정 창에 그대로 보이는 말
    {
        Check(W(sc::StartupStateText(sc::StartupOk, L"x")).find("등록되어") != std::string::npos,
              "정상 문구");
        const std::string other = W(sc::StartupStateText(sc::StartupOtherPath, L"x"));
        Check(other.find("다른 위치") != std::string::npos, "다른 경로 문구", other);
        const std::string dis = W(sc::StartupStateText(sc::StartupDisabled, L"x"));
        Check(dis.find("시작 앱") != std::string::npos, "시작 앱 문구", dis);
    }

    // 부팅으로 켜졌는가 · 작업 폴더
    {
        Check(sc::LaunchHasStartupArg(L"--startup"), "--startup 을 알아본다");
        Check(sc::LaunchHasStartupArg(L"/startup"), "/startup 도 알아본다");
        Check(sc::LaunchHasStartupArg(L"--Startup"), "대소문자 무시");
        Check(!sc::LaunchHasStartupArg(L""), "인자가 없으면 직접 실행");
        Check(!sc::LaunchHasStartupArg(L"--safe-mode"), "다른 인자와 헷갈리지 않는다");
        Check(sc::WorkingDirectoryDiffers(L"C:\\Windows\\System32", L"C:\\App\\DesktopCalendar"),
              "부팅 실행의 작업 폴더(System32)를 실행 파일 폴더와 다르다고 본다");
        Check(!sc::WorkingDirectoryDiffers(L"C:\\App\\", L"c:\\app"), "같은 폴더면 다르지 않다");
    }

    // ══════════════════════════════════════════════════════════════
    // ② 막대 높이 — 잉크에서 거꾸로 (115% 잘림)
    // ══════════════════════════════════════════════════════════════
    // 글꼴 크기 식 — 앱(MakeFont)과 배치(BarFontPx)가 같은 값
    {
        Check(vc::ScaledFontPx(10, 100, 96) == 10, "10px · 100% · 96dpi = 10px");
        Check(vc::ScaledFontPx(10, 115, 96) == 11, "10px · 115% = 11px(11.5 의 몫)");
        Check(vc::ScaledFontPx(10, 130, 96) == 13, "10px · 130% = 13px");
        Check(vc::ScaledFontPx(10, 85, 96) == 8, "10px · 85% = 8px");
        Check(vc::ScaledFontPx(10, 100, 120) == 13, "10px · 100% · 120dpi = 13px(12.5 반올림)");
        Check(vc::ScaledFontPx(10, 115, 120) == 14, "10px · 115% · 120dpi = 14px");
        Check(vc::ScaledFontPx(10, 115, 144) == 17, "10px · 115% · 144dpi = 17px");
        Check(vc::ScaledFontPx(1, 85, 48) == 8, "최소 8px 아래로 내려가지 않는다");
        Check(vc::BarFontPx(115, 96) == vc::ScaledFontPx(10, 115, 96),
              "막대 글자 크기는 MakeFont 와 같은 식");
    }

    // 잉크 표 — 115% 가 왜 문제였는지 숫자로
    {
        Check(vc::BarInkRows(10) == 10, "10px 잉크 = 10줄");
        Check(vc::BarInkRows(11) == 12, "11px 잉크 = 12줄 (글자보다 2줄 더 — 115% 의 원인)");
        Check(vc::BarInkRows(13) == 13, "13px 잉크 = 13줄");
        Check(vc::BarInkRows(4) == 6, "표 밖(작은 값)은 넉넉하게 px+2");
        Check(vc::BarInkRows(60) == 62, "표 밖(큰 값)은 넉넉하게 px+2");
        bool mono = true;
        for (int px = vc::kBarInkMinPx + 1; px <= vc::kBarInkMaxPx; px++) {
            if (vc::BarInkRows(px) < vc::BarInkRows(px - 1)) mono = false;
            if (vc::BarInkRows(px) < px) mono = false;
        }
        Check(mono, "잉크 표는 단조 증가하고 글자 px 이상이다");
    }

    // 모든 글자 크기 × DPI — 잉크가 절대 상자에 닿지 않는다
    {
        const int scales[] = {85, 100, 115, 130};
        const int dpis[] = {96, 120, 144, 168, 192, 240};
        int checked = 0;
        for (int fs : scales) {
            for (int dpi : dpis) {
                const vc::BarLane lane = vc::BarLaneMetrics(fs, dpi);
                const int border = (1 * dpi + 48) / 96;
                const int padEach = (lane.barH - lane.inkH) / 2 - border;
                const std::string tag = std::to_string(fs) + "%@" + std::to_string(dpi);
                Check(lane.barH >= vc::DpAt(16, dpi) || lane.barH >= lane.inkH + border * 2 + 4,
                      "막대 높이 ≥ 잉크 + 테두리 + 여백", tag);
                Check(lane.barH - lane.inkH - border * 2 >= 4, "위아래 여백 2px 이상", tag);
                Check(padEach >= 2, "위아래 여백 2px 이상(계산)", tag + " pad=" + std::to_string(padEach));
                Check(lane.pitch == lane.barH + lane.barGap, "줄 간격 = 막대 + 간격", tag);
                Check(lane.barGap >= 1, "막대 사이 간격 ≥ 1px", tag);
                Check(lane.fontPx == vc::BarFontPx(fs, dpi), "글자 px 일치", tag);
                checked++;
            }
        }
        Check(checked == 24, "24가지(4크기 × 6DPI)를 확인했다", std::to_string(checked));
    }

    // 96dpi 의 실제 값 — 100% 는 예전과 같고 115% 만 커진다
    {
        const vc::BarLane l85 = vc::BarLaneMetrics(85, 96);
        const vc::BarLane l100 = vc::BarLaneMetrics(100, 96);
        const vc::BarLane l115 = vc::BarLaneMetrics(115, 96);
        const vc::BarLane l130 = vc::BarLaneMetrics(130, 96);
        Check(l85.barH == 16, "85% 막대 16px", std::to_string(l85.barH));
        Check(l100.barH == 16 && l100.barGap == 1 && l100.pitch == 17,
              "100% 막대 16 · 간격 1 · 줄간격 17 (v1.0.24 와 같다 — 줄 수가 줄지 않는다)");
        Check(l115.barH == 18, "115% 막대 18px (v1.0.24 는 16px — 그래서 잘렸다)", std::to_string(l115.barH));
        Check(l115.pitch == 19, "115% 줄간격 19px", std::to_string(l115.pitch));
        Check(l130.barH == 19, "130% 막대 19px", std::to_string(l130.barH));
        Check(l115.barH - l115.fontPx >= 6, "115%: 막대가 글자보다 6px 이상 크다",
              std::to_string(l115.barH - l115.fontPx));
    }

    // 예전 식(글자 + 5px)을 같은 조건에 넣으면 115% 에서 여백이 1px 뿐 — 원인 재현
    {
        const int fontPx = vc::BarFontPx(115, 96);          // 11
        const int oldBar = std::max(vc::DpAt(16, 96), fontPx + 5);   // 16 (v1.0.24)
        const int ink = vc::BarInkRows(fontPx);             // 12
        const int oldPad = (oldBar - ink) / 2 - 1;          // 테두리 1px 씩
        const int newPad = (vc::BarLaneMetrics(115, 96).barH - ink) / 2 - 1;
        Check(oldPad <= 1, "예전 막대(16px)에서는 잉크 12줄이 남기는 여백이 1px 이하", std::to_string(oldPad));
        Check(newPad >= 2, "새 막대(18px)에서는 여백이 2px 이상", std::to_string(newPad));
    }

    // 칸이 좁으면 한 줄이라도 서게 — 150% DPI · 115% · 620 창
    {
        const vc::BarLane full = vc::BarLaneMetrics(115, 144);
        Check(full.barH == 25, "144dpi 115% 의 '이상적인' 막대 높이", std::to_string(full.barH));
        const vc::BarLane fit = vc::FitLaneToHeight(full, 25, 144);
        Check(fit.barH == 24 && fit.barGap == 1, "칸 안쪽 25px 에 맞춰 막대 24 · 간격 1",
              std::to_string(fit.barH) + "/" + std::to_string(fit.barGap));
        Check(25 / fit.pitch == 1, "그래도 한 줄은 선다");
        const int border = (1 * 144 + 48) / 96;
        Check(fit.barH >= fit.inkH + border * 2 + 2, "줄여도 잉크 + 테두리 + 1px 은 남긴다");
        // 넉넉한 칸에서는 줄이지 않는다
        const vc::BarLane roomy = vc::FitLaneToHeight(full, 200, 144);
        Check(roomy.barH == full.barH, "칸이 넉넉하면 그대로 둔다");
    }

    // 실제 배치 — 막대 높이가 lane 값과 같고, 칸 밖으로 나가지 않고, 최소 한 줄이 선다
    {
        const dc::Json doc = BusyDoc();
        struct Case {
            int w, h, dpi, fs;
            const char* name;
        } cases[] = {
            {380, 560, 96, 100, "최소 창"},
            {548, 800, 96, 100, "실기기 크기"},
            {620, 820, 96, 100, "기본"},
            {620, 820, 96, 115, "115%"},
            {548, 800, 96, 115, "115% 실기기"},
            {620, 820, 96, 130, "130%"},
            {1200, 820, 96, 100, "넓은 창"},
            {620, 820, 120, 115, "125% DPI · 115%"},
            {620, 820, 144, 100, "150% DPI"},
            {620, 820, 144, 115, "150% DPI · 115%"},
            {1200, 1400, 192, 130, "200% DPI · 130%"},
        };
        for (const Case& c : cases) {
            const vc::Frame f = Build(doc, c.w, c.h, c.dpi, c.fs);
            const vc::BarLane lane = vc::BarLaneMetrics(c.fs, c.dpi);
            const int border = (1 * c.dpi + 48) / 96;
            Check(f.barH >= lane.inkH + border * 2 + 2, std::string("칸이 좁아도 잉크는 지킨다 ") + c.name,
                  std::to_string(f.barH) + " vs ink " + std::to_string(lane.inkH));
            bool anyBar = false, outOfCell = false, badHeight = false;
            for (const auto& cell : f.cells) {
                for (const auto& b : cell.bars) {
                    anyBar = true;
                    if (b.rc.h() != f.barH) badHeight = true;
                    if (b.rc.t < cell.rc.t || b.rc.b > cell.rc.b) outOfCell = true;
                }
            }
            Check(anyBar, std::string("막대가 한 줄이라도 선다 — ") + c.name);
            Check(!badHeight, std::string("막대 높이가 같다 — ") + c.name);
            Check(!outOfCell, std::string("막대가 칸 밖으로 나가지 않는다 — ") + c.name);
        }
    }

    // 회귀 — 100% 에서는 한 줄에 서는 막대 수가 v1.0.23 보다 줄지 않는다
    {
        const dc::Json doc = BusyDoc();
        int compared = 0;
        for (int h = 420; h <= 1000; h += 7) {
            for (int w : {380, 620, 1200}) {
                const vc::Frame f = Build(doc, w, h, 96, 100);
                const int barsTop = vc::DpAt(4, 96) + vc::DpAt(22, 96) + vc::DpAt(1, 96);
                const int room = f.cellH - vc::DpAt(3, 96) - barsTop;
                const int oldLanes = room > 0 ? room / OldPitch(96) : 0;
                const int newLanes = room > 0 ? room / (f.barH + f.barGap) : 0;
                if (newLanes < oldLanes) {
                    Check(false, "100% 에서 줄 수가 줄었다",
                          std::to_string(w) + "x" + std::to_string(h));
                }
                compared++;
            }
        }
        Check(compared > 200, "여러 창 크기에서 줄 수를 비교했다", std::to_string(compared));
    }

    std::printf("v1.0.25 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
