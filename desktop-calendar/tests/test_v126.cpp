// v1.0.26 단위 테스트 — ① 설정에서 고르는 글씨체 3종(기본·깔끔·귀여운) ② 글씨체별 막대 높이 보정
//                       ③ 부팅 자동 실행 두 경로(레지스트리 Run + 시작프로그램 바로가기)
//
//   김진현 님 요청(2026-12-09)
//     · "설정에서 글씨체를 고를 수 있게" — 기본(나눔스퀘어라운드) · 깔끔(Pretendard) · 귀여운(주아)
//     · "어떤 글씨체를 골라도 막대 글자가 위아래로 치우치거나 잘리지 않게" (115% 포함)
//     · "v1.0.25 에서도 부팅하면 자동 실행이 안 된다" — 등록 경로를 둘로 늘리고 판정을 합쳤다
//
//   g++ -std=c++17 -O2 -o test_v126 tests/test_v126.cpp native/src/core.cpp native/src/json.cpp \
//       native/src/astro.cpp native/src/terms.cpp native/src/lunar.cpp native/src/holidays.cpp
#include <cstdio>
#include <string>
#include <vector>

#include "../native/src/font_core.h"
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

static vc::Frame Build(const dc::Json& doc, int w, int h, int dpi, int fontScale, int face) {
    vc::FrameInput in;
    in.w = w;
    in.h = h;
    in.dpi = dpi;
    in.fontScale = fontScale;
    in.fontFamily = face;
    in.today = dc::Date{2026, 12, 12};
    in.selected = dc::Date{2026, 12, 12};
    in.eventFilter = "all";
    in.doc = &doc;
    vc::Frame f;
    vc::BuildFrame(&f, in);
    return f;
}

int main() {
    // ══════════════════════════════════════════════════════════════
    // ① 글씨체 — id · 이름 · 설정 키
    // ══════════════════════════════════════════════════════════════
    {
        // v1.0.29 — 내장은 3종(기본·깔끔·맑은 고딕). 주아(2) 자리는 비었고 그 값은 기본으로 돌린다.
        Check(fc::kBuiltinFaceCount == 3, "내장 글씨체는 3종");
        Check(!fc::FaceValid(fc::kFaceRetiredJua), "주아 자리(2)는 이제 없는 글씨체");
        Check(fc::NormalizeFace(fc::kFaceRetiredJua) == fc::kFaceRound,
              "예전 설정 값 2(주아)는 기본(나눔스퀘어라운드)으로");
        Check(fc::kFaceRound == 0, "기본 글씨체의 설정 값은 0 (예전 설정과 같은 기본값)");
        Check(fc::NormalizeFace(0) == 0 && fc::NormalizeFace(3) == 3, "정상 값은 그대로");
        Check(fc::NormalizeFace(-1) == fc::kFaceRound, "음수는 기본으로");
        Check(fc::NormalizeFace(9) == fc::kFaceRound, "모르는 값은 기본으로");
        Check(!fc::FaceValid(4), "4 이상은 없는 글씨체");

        // 설정 키 ↔ 값 — settings.ini 의 `fontFace=` 로 저장된다
        Check(fc::FaceFromKey(L"round") == fc::kFaceRound, "round → 기본");
        Check(fc::FaceFromKey(L"pretendard") == fc::kFacePretendard, "pretendard → 깔끔");
        Check(fc::ParseFaceKey(L"jua").kind == fc::kKeyLegacyJua,
              "예전 키 'jua' 는 폐기된 글씨체로 알아본다");
        Check(fc::FaceFromKey(L"jua") == fc::kFaceRound, "jua → 기본(폴백)");
        Check(fc::FaceFromKey(L"malgun") == fc::kFaceMalgun, "malgun → 맑은 고딕");
        Check(fc::FaceFromKey(L"PRETENDARD") == fc::kFacePretendard, "대문자도 받는다");
        Check(fc::FaceFromKey(L"이상한값") == fc::kFaceRound, "모르는 키는 기본");
        for (int i = 0; i < fc::kBuiltinFaceCount; i++) {
            const int id = fc::BuiltinFaces()[i];
            Check(fc::FaceFromKey(fc::FaceKey(id)) == id, "키를 다시 값으로 되돌린다",
                  W(fc::FaceKey(id)));
            Check(std::wstring(fc::FaceLabel(id)).size() > 0, "설정 목록에 보이는 이름이 있다");
        }

        // GDI 패밀리 이름 — 실제로 등록하는 이름 그대로
        Check(std::wstring(fc::FaceFamily(fc::kFaceRound, false)) == L"NanumSquareRound Regular",
              "기본 보통 = NanumSquareRound Regular");
        Check(std::wstring(fc::FaceFamily(fc::kFaceRound, true)) == L"NanumSquareRound Bold",
              "기본 굵게 = NanumSquareRound Bold (이름이 따로다)");
        Check(std::wstring(fc::FaceFamily(fc::kFacePretendard, false)) == L"Pretendard" &&
                  std::wstring(fc::FaceFamily(fc::kFacePretendard, true)) == L"Pretendard",
              "Pretendard 는 한 패밀리 안의 두 굵기");
        Check(std::wstring(fc::FaceFamily(fc::kFaceMalgun, false)) == L"Malgun Gothic",
              "맑은 고딕은 Windows 기본 글꼴 이름");

        // 굵은 벌 유무 — 주아는 한 벌뿐(가짜 굵게로 뭉개지 않게 보통 굵기로 그린다)
        Check(fc::FaceHasBold(fc::kFaceRound) && fc::FaceHasBold(fc::kFacePretendard) &&
                  fc::FaceHasBold(fc::kFaceMalgun),
              "기본·Pretendard·맑은 고딕은 굵은 벌이 있다");
        Check(!fc::FaceEmbedded(fc::kFaceMalgun), "맑은 고딕은 내장하지 않는다");
        Check(fc::FaceEmbedded(fc::kFaceRound) && fc::FaceEmbedded(fc::kFacePretendard),
              "두 글씨체는 실행 파일에 내장한다");
    }

    // ── 잉크 높이 표 ─────────────────────────────────
    {
        const int n = fc::kInkMaxPx - fc::kInkMinPx + 1;
        Check(n == 41, "잉크 표는 8~48px (41개)");
        for (int fi = 0; fi < fc::kBuiltinFaceCount; fi++) {
            const int face = fc::BuiltinFaces()[fi];
            bool mono = true, bigEnough = true, nonzero = true;
            const unsigned char* t = fc::InkTable(face);
            for (int i = 0; i < n; i++) {
                if (t[i] == 0) nonzero = false;
                if (i > 0 && t[i] < t[i - 1]) mono = false;
                // GDI 는 lfHeight=-px 일 때 **셀 높이**를 px 로 맞춘다 → 글씨체에 따라 잉크가
                // px 보다 작을 수 있다(Pretendard 0.838 · 주아 0.912 · 기본 0.905).
                // 그래도 글자의 80% 아래로 떨어지면 표가 틀린 것이다.
                if (t[i] * 10 < (fc::kInkMinPx + i) * 8) bigEnough = false;
            }
            const std::string tag = "face " + std::to_string(face);
            Check(mono, "잉크 표는 단조 증가", tag);
            Check(bigEnough, "잉크가 글자 px 의 80% 이상", tag);
            Check(nonzero, "빈 칸이 없다", tag);
            Check(fc::InkRows(face, 4) == 6 && fc::InkRows(face, 60) == 62,
                  "표 밖은 px + 2 (넉넉한 쪽)", tag);
        }
        // 글씨체마다 값이 다르다 — 같은 표를 돌려쓰면 '자동 보정'이 아니다
        Check(fc::InkRows(fc::kFacePretendard, 13) < fc::InkRows(fc::kFaceRound, 13),
              "Pretendard 는 같은 px 에서 잉크가 작다(GDI 셀 보정 0.838)",
              std::to_string(fc::InkRows(fc::kFacePretendard, 13)) + " vs " +
                  std::to_string(fc::InkRows(fc::kFaceRound, 13)));
        Check(fc::InkRows(fc::kFaceMalgun, 10) == fc::InkRows(fc::kFaceRound, 10),
              "맑은 고딕은 기본 표를 안전한 쪽으로 쓴다");
        // v1.0.25 값이 그대로 — 기본 글씨체 회귀 없음
        Check(fc::InkRows(fc::kFaceRound, 10) == 10 && fc::InkRows(fc::kFaceRound, 11) == 12,
              "기본 글씨체의 10px=10줄 · 11px=12줄 (v1.0.25 그대로)");
    }

    // ── 막대 높이 — 글씨체 × 글자 크기 × DPI ─────────────
    {
        const int scales[] = {85, 100, 115, 130};
        const int dpis[] = {96, 120, 144, 168, 192, 240};
        int checked = 0;
        for (int fi = 0; fi < fc::kBuiltinFaceCount; fi++) {
            const int face = fc::BuiltinFaces()[fi];
            for (int fs : scales) {
                for (int dpi : dpis) {
                    const vc::BarLane lane = vc::BarLaneMetrics(fs, dpi, face);
                    const int border = (1 * dpi + 48) / 96;
                    const std::string tag = "face " + std::to_string(face) + " " +
                                            std::to_string(fs) + "%@" + std::to_string(dpi);
                    Check(lane.inkH == fc::InkRows(face, lane.fontPx), "inkH 는 그 글씨체의 표", tag);
                    Check(lane.barH - lane.inkH - border * 2 >= 4, "위아래 여백 2px 이상", tag);
                    Check(lane.pitch == lane.barH + lane.barGap, "줄 간격 = 막대 + 간격", tag);
                    Check(lane.barGap >= 1, "막대 사이 간격 ≥ 1px", tag);
                    Check(lane.fontPx == vc::BarFontPx(fs, dpi), "글자 px 일치", tag);
                    checked++;
                }
            }
        }
        Check(checked == 72, "3글씨체 × 4크기 × 6DPI = 72가지", std::to_string(checked));

        // 96dpi 의 실제 값 — 기본 글씨체는 v1.0.25 와 같다
        const vc::BarLane r100 = vc::BarLaneMetrics(100, 96, fc::kFaceRound);
        const vc::BarLane r115 = vc::BarLaneMetrics(115, 96, fc::kFaceRound);
        const vc::BarLane r130 = vc::BarLaneMetrics(130, 96, fc::kFaceRound);
        Check(r100.barH == 16 && r100.barGap == 1 && r100.pitch == 17,
              "기본 100%: 막대 16 · 간격 1 · 줄간격 17 (v1.0.25 그대로)");
        Check(r115.barH == 18, "기본 115%: 막대 18px (v1.0.25 그대로)", std::to_string(r115.barH));
        Check(r130.barH == 19, "기본 130%: 막대 19px", std::to_string(r130.barH));
        // 글씨체를 바꾸면 막대 높이도 그 글씨체에 맞춰 달라진다(적어도 한 곳은)
        int differ = 0;
        for (int fs : scales) {
            for (int dpi : dpis) {
                const int base = vc::BarLaneMetrics(fs, dpi, fc::kFaceRound).barH;
                for (int fi = 1; fi < fc::kBuiltinFaceCount; fi++) {
                    const int face = fc::BuiltinFaces()[fi];
                    if (vc::BarLaneMetrics(fs, dpi, face).barH != base) differ++;
                }
            }
        }
        Check(differ > 0, "글씨체가 바뀌면 막대 높이가 달라진다(자동 보정)", std::to_string(differ));
    }

    // ── 실제 배치 — 글씨체를 바꿔도 막대가 칸 안에서 온전하다 ──
    {
        const dc::Json doc = BusyDoc();
        struct Case {
            int w, h, dpi, fs;
            const char* name;
        } cases[] = {
            {380, 560, 96, 100, "최소 창"},
            {548, 800, 96, 100, "실기기 크기"},
            {548, 800, 96, 115, "실기기 · 115%"},
            {620, 820, 96, 115, "115%"},
            {620, 820, 96, 130, "130%"},
            {1200, 820, 96, 100, "넓은 창"},
            {620, 820, 144, 115, "150% DPI · 115%"},
            {1200, 1400, 192, 130, "200% DPI · 130%"},
        };
        int frameCount = 0;
        for (int fi = 0; fi < fc::kBuiltinFaceCount; fi++) {
            const int face = fc::BuiltinFaces()[fi];
            for (const Case& c : cases) {
                const vc::Frame f = Build(doc, c.w, c.h, c.dpi, c.fs, face);
                const vc::BarLane lane = vc::BarLaneMetrics(c.fs, c.dpi, face);
                const int border = (1 * c.dpi + 48) / 96;
                const std::string tag = "face " + std::to_string(face) + " " + c.name;
                Check(f.barH >= lane.inkH + border * 2 + 2, "칸이 좁아도 잉크는 지킨다", tag);
                Check(f.barH <= lane.barH, "막대는 이상적인 높이를 넘지 않는다", tag);
                bool anyBar = false, badHeight = false, outOfCell = false, overlap = false;
                for (const auto& cell : f.cells) {
                    for (const auto& b : cell.bars) {
                        anyBar = true;
                        if (b.rc.h() != f.barH) badHeight = true;
                        if (b.rc.t < cell.rc.t || b.rc.b > cell.rc.b) outOfCell = true;
                        if (b.rc.l < cell.rc.l - 1 || b.rc.r > cell.rc.r + 1) overlap = true;
                    }
                }
                Check(anyBar, "막대가 한 줄이라도 선다", tag);
                Check(!badHeight, "막대 높이가 배치 값과 같다", tag);
                Check(!outOfCell, "막대가 칸 위아래로 나가지 않는다", tag);
                Check(!overlap, "막대가 칸 좌우로 나가지 않는다", tag);
                frameCount++;
            }
        }
        Check(frameCount == 24, "3글씨체 × 8화면 = 24 배치를 확인", std::to_string(frameCount));

        // 기본 글씨체(설정에 값이 없는 기존 사용자)는 v1.0.25 와 **똑같은 배치**다
        const vc::Frame a = Build(doc, 548, 800, 96, 115, fc::kFaceRound);
        vc::FrameInput in;
        in.w = 548;
        in.h = 800;
        in.dpi = 96;
        in.fontScale = 115;
        in.today = dc::Date{2026, 12, 12};
        in.selected = dc::Date{2026, 12, 12};
        in.eventFilter = "all";
        in.doc = &doc;   // fontFamily 를 넣지 않는다 = 기본값
        vc::Frame b;
        vc::BuildFrame(&b, in);
        Check(a.barH == b.barH && a.barGap == b.barGap && a.cellW == b.cellW && a.cellH == b.cellH,
              "글씨체를 넣지 않은 기본 배치는 0번 글씨체와 같다");
        Check(b.barH == 18, "115% 기본 배치 막대 18px (v1.0.25 그대로)", std::to_string(b.barH));
    }

    // ══════════════════════════════════════════════════════════════
    // ② 자동 실행 — 두 경로(레지스트리 + 시작프로그램 바로가기)
    // ══════════════════════════════════════════════════════════════
    const std::wstring exe = L"C:\\Users\\파르웬\\Desktop\\DesktopCalendar\\DesktopCalendar.exe";
    const std::wstring good = sc::BuildStartupCommand(exe);

    {
        const std::wstring appData = L"C:\\Users\\파르웬\\AppData\\Roaming";
        const std::wstring folder = sc::StartupFolderDir(appData);
        Check(folder.find(L"Microsoft\\Windows\\Start Menu\\Programs\\Startup") != std::wstring::npos,
              "시작프로그램 폴더 경로", W(folder));
        const std::wstring lnk = sc::StartupShortcutPath(appData);
        Check(lnk == folder + L"\\DesktopCalendar.lnk", "바로가기 파일 경로", W(lnk));
        Check(sc::StartupShortcutArgs() == L"--startup", "바로가기 인자도 --startup");
        Check(sc::StartupFolderDir(L"") .empty(), "AppData 가 없으면 빈 값");
    }

    // 시작 앱 스위치 — 12바이트 '사용' 값
    {
        unsigned char blob[sc::kApprovedBlobBytes];
        sc::ApprovedEnabledBlob(blob);
        Check(sc::kApprovedBlobBytes == 12, "시작 앱 값은 12바이트");
        Check(blob[0] == 0x02, "첫 바이트 0x02 = 사용");
        bool rest = true;
        for (int i = 1; i < 12; i++)
            if (blob[i] != 0) rest = false;
        Check(rest, "나머지 11바이트는 0 (시각 없음)");
        Check(sc::ApprovedEnabled(blob, 12), "쓴 값을 '사용'으로 읽는다");
        Check(!sc::ApprovedDisabled(blob, 12), "'사용'은 꺼짐이 아니다");
        Check(std::wstring(sc::ApprovedBlobLabel(blob, 12)) == L"사용", "라벨 = 사용");
        const unsigned char off[12] = {0x03, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        Check(std::wstring(sc::ApprovedBlobLabel(off, 12)) == L"사용 안 함", "라벨 = 사용 안 함");
        Check(std::wstring(sc::ApprovedBlobLabel(off, 5)) == L"알 수 없는 형식",
              "12바이트가 아니면 형식을 알린다");
        Check(std::wstring(sc::ApprovedBlobLabel(nullptr, 0)) == L"기록 없음(사용)",
              "기록이 없으면 사용");
    }

    // 두 경로를 합친 판정 — 실기기에서 났던 경우를 그대로 만든다
    {
        auto R = [&](bool run, const std::wstring& cmd, bool off, bool folder,
                     const std::wstring& target, bool policy = false) {
            return sc::EvaluateRegistration(run, cmd, off, folder, target, exe, policy);
        };
        const std::wstring lnkTarget = exe;

        const sc::Registration none = R(false, L"", false, false, L"");
        Check(none.state == sc::StartupMissing, "둘 다 없으면 등록 안 됨");

        const sc::Registration runOnly = R(true, good, false, false, L"");
        Check(runOnly.state == sc::StartupOk && runOnly.runOk && !runOnly.folderOk,
              "Run 값만 있어도 켜짐");

        const sc::Registration folderOnly = R(false, L"", false, true, lnkTarget);
        Check(folderOnly.state == sc::StartupOk && folderOnly.folderOk,
              "시작프로그램 바로가기만 있어도 켜짐(새 경로)");

        const sc::Registration both = R(true, good, false, true, lnkTarget);
        Check(both.state == sc::StartupOk && both.runOk && both.folderOk, "둘 다면 정상");

        // Run 키가 정책으로 막힌 PC — Run 은 남아 있는데 Explorer 가 안 본다.
        //   바로가기가 있으면 켜지고, 정책 사실이 진단에 남는다.
        const sc::Registration policy = R(true, good, false, true, lnkTarget, true);
        Check(policy.state == sc::StartupOk && policy.policyBlocked && policy.folderOk,
              "Run 키가 정책으로 막혀도 바로가기로 켜진다");

        // 바로가기가 다른 파일을 가리킨다(예전 폴더) — 켜지지 않는다
        const std::wstring oldPath =
            L"C:\\Users\\파르웬\\Downloads\\DesktopCalendar-v1.0.25\\DesktopCalendar.exe";
        const sc::Registration wrongFolder = R(false, L"", false, true, oldPath);
        Check(wrongFolder.state == sc::StartupFolderOther && !wrongFolder.folderOk,
              "바로가기가 다른 파일이면 '다른 파일' 상태");
        Check(std::wstring(sc::StartupStateLabel(sc::StartupFolderOther)).find(L"바로가기") !=
                  std::wstring::npos,
              "상태 이름에 '바로가기'가 보인다");
        Check(W(sc::StartupStateText(sc::StartupFolderOther, L"")).find("바로가기") !=
                  std::string::npos,
              "상태 문구도 바로가기를 알린다");

        // 예전 판의 경로가 Run 에 남아 있고 바로가기는 정상 → 켜짐(하나라도 맞으면)
        const sc::Registration mixed = R(true, sc::BuildStartupCommand(oldPath), false, true, exe);
        Check(mixed.state == sc::StartupOk && mixed.folderOk && !mixed.runSamePath,
              "Run 이 옛 경로여도 바로가기가 맞으면 켜짐");

        // 옛 판정(상태 이름)도 그대로 — Run 만 볼 때의 진단
        Check(R(true, sc::BuildStartupCommand(oldPath), false, false, L"").state ==
                  sc::StartupOtherPath,
              "Run 만 옛 경로면 '다른 경로'");
        Check(R(true, L"\"" + exe + L"\"", false, false, L"").state == sc::StartupNoArg,
              "Run 에 인자가 없으면 '인자 없음'");
        Check(R(true, good, true, false, L"").state == sc::StartupDisabled,
              "시작 앱이 꺼져 있고 바로가기도 없으면 '꺼짐'");
        Check(R(true, L"", false, false, L"").state == sc::StartupInvalid, "빈 값은 잘못된 등록");
    }

    // 등록 명령 — 따옴표·한글 경로·공백 경로
    {
        Check(good == L"\"" + exe + L"\" --startup", "등록 명령 형식", W(good));
        std::wstring parsed;
        bool arg = false;
        Check(sc::ParseCommand(good, &parsed, &arg) && sc::SamePath(parsed, exe) && arg,
              "한글 경로 + 따옴표를 다시 해석한다");
        const std::wstring spaced = L"C:\\Program Files\\DesktopCalendar\\DesktopCalendar.exe";
        std::wstring p2;
        bool a2 = false;
        Check(sc::ParseCommand(sc::BuildStartupCommand(spaced), &p2, &a2) && sc::SamePath(p2, spaced) &&
                  a2,
              "공백 있는 경로도 그대로 해석한다");
        Check(sc::LaunchHasStartupArg(L"\"C:\\a\\b.exe\" --startup") &&
                  sc::LaunchHasStartupArg(L"\"C:\\a\\b.exe\" /startup") &&
                  !sc::LaunchHasStartupArg(L"\"C:\\a\\b.exe\""),
              "부팅 실행 인자 판정");
    }

    std::printf("v1.0.26 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
