// v1.0.27 단위 테스트 — ① 글씨체 이름 후보(한글·영문)와 이름 비교 규칙 ② 분류 칩 다중 선택
//
//   김진현 님 실기기 제보(2026-12-10)
//     · "폰트가 1개 뿐인데?" — 설정 창 글씨체 목록에 나눔스퀘어라운드 하나만 보였다.
//       로그: `AddFontMemResourceEx` 는 리소스 211~215 모두 성공했는데 `EnumFontFamiliesExW`
//       이름 대조에서 네 글씨체가 모두 탈락. → 등록 성공 = 사용 가능으로 바꾸고, 그릴 이름은
//       후보(영문 nameID 1 · 한글 · nameID 16)를 차례로 시험해 정한다.
//     · "분류 칩을 2개·3개 이상 다중 선택(토글)해 여러 분류의 일정을 함께 보고 싶다.
//        '전체'를 누르면 모두." → eventFilter 를 분류 id 조합(쉼표)으로.
//
//   g++ -std=c++17 -O2 -o test_v127 tests/test_v127.cpp native/src/core.cpp native/src/json.cpp \
//       native/src/astro.cpp native/src/terms.cpp native/src/lunar.cpp native/src/holidays.cpp
#include <cstdio>
#include <cwchar>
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

// ── 문서 ──────────────────────────────────────────────
static dc::Json Ev(const char* id, const char* date, const char* time, const char* title,
                   const char* kind) {
    dc::Json e = dc::Json::Object();
    e.set("id", dc::Json(id));
    e.set("date", dc::Json(date));
    e.set("time", dc::Json(time));
    e.set("endDate", dc::Json(""));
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

static dc::Json Doc() {
    dc::Json doc = dc::Json::Object();
    dc::Json events = dc::Json::Array();
    events.push(Ev("e1", "2026-12-12", "", "경형 인의초 원판 입고", "work"));
    events.push(Ev("e2", "2026-12-12", "", "휴무", "personal"));
    events.push(Ev("e3", "2026-12-12", "09:00", "월급", "work"));
    events.push(Ev("e4", "2026-12-12", "", "자기♥", "anniversary"));
    events.push(Ev("e5", "2026-12-14", "", "맞춤 분류 일정", "cat_custom"));
    doc.set("events", events);
    return doc;
}

static vc::Frame Build(const dc::Json& doc, const std::string& filter, int w = 620, int h = 820) {
    vc::FrameInput in;
    in.w = w;
    in.h = h;
    in.dpi = 96;
    in.fontScale = 100;
    in.today = dc::Date{2026, 12, 12};
    in.selected = dc::Date{2026, 12, 12};
    in.eventFilter = filter;
    in.doc = &doc;
    vc::Frame f;
    vc::BuildFrame(&f, in);
    return f;
}

static bool HasEvent(const std::vector<dc::EventView>& list, const std::string& id) {
    for (const auto& ev : list) {
        if (ev.id == id) return true;
    }
    return false;
}

static const vc::Chip* ChipOf(const vc::Frame& f, const std::string& id) {
    for (const auto& c : f.chips) {
        if (c.id == id) return &c;
    }
    return nullptr;
}

int main() {
    // ══════════════════════════════════════════════════════════════
    // ① 글씨체 이름 후보 — 한글·영문, nameID 1 · 16
    // ══════════════════════════════════════════════════════════════
    {
        const wchar_t* cand[8] = {};
        int n = fc::FaceNameCandidates(fc::kFaceRound, false, cand, 8);
        Check(n == 4, "나눔스퀘어라운드 보통 — 후보 4개", std::to_string(n));
        Check(std::wstring(cand[0]) == L"NanumSquareRound Regular",
              "첫 후보는 글꼴 파일의 nameID 1(영문)");
        Check(std::wstring(cand[1]) == L"NanumSquareRound", "nameID 16(묶음 이름)도 후보");
        Check(std::wstring(cand[2]) == L"나눔스퀘어라운드 Regular", "한글 패밀리 이름도 후보");

        n = fc::FaceNameCandidates(fc::kFaceRound, true, cand, 8);
        Check(std::wstring(cand[0]) == L"NanumSquareRound Bold", "굵은 벌은 다른 패밀리 이름");

        n = fc::FaceNameCandidates(fc::kFacePretendard, false, cand, 8);
        Check(std::wstring(cand[0]) == L"Pretendard", "Pretendard 패밀리 이름");
        Check(std::wstring(fc::FaceFamily(fc::kFacePretendard, true)) == L"Pretendard",
              "Pretendard 는 굵기도 같은 이름(굵기로 고른다)");

        // v1.0.29 — 주아는 기본 목록에서 뺐다. 그 값(2)은 기본 글씨체 후보로 돌아간다.
        n = fc::FaceNameCandidates(fc::kFaceRetiredJua, false, cand, 8);
        Check(n == 4 && std::wstring(cand[0]) == L"NanumSquareRound Regular",
              "폐기된 값 2 는 기본 글씨체 후보를 돌려준다(폴백)");
        Check(fc::FaceFromKey(L"jua") == fc::kFaceRound, "예전 'jua' 키 → 기본");

        n = fc::FaceNameCandidates(fc::kFaceMalgun, false, cand, 8);
        Check(n == 2 && std::wstring(cand[0]) == L"Malgun Gothic" &&
                  std::wstring(cand[1]) == L"맑은 고딕",
              "맑은 고딕 — 영문·한글 이름 두 가지");
        // 모두 다르고 빈 이름이 없다
        for (int face = 0; face < fc::kFaceCount; face++) {
            for (int b = 0; b < 2; b++) {
                const wchar_t* c[8] = {};
                const int m = fc::FaceNameCandidates(face, b, c, 8);
                Check(m >= 2, "글씨체마다 후보가 둘 이상", std::to_string(face) + "/" + std::to_string(b));
                for (int i = 0; i < m; i++) {
                    Check(c[i] && wcslen(c[i]) > 0, "빈 후보가 없다");
                    Check(std::wstring(c[i]) == std::wstring(fc::FaceFamily(face, b)) || i > 0,
                          "첫 후보가 기본 이름이다");
                }
            }
        }
    }

    // ══════════════════════════════════════════════════════════════
    // ② 이름 비교 — GDI 가 공백·대소문자·@ 를 붙여 돌려줘도 같은 글씨체로 본다
    // ══════════════════════════════════════════════════════════════
    {
        Check(fc::FaceNameSame(L"BM JUA", L"bm jua"), "대소문자 무시");
        Check(fc::FaceNameSame(L"NanumSquareRound Regular", L"NanumSquareRoundRegular"),
              "공백 무시");
        Check(fc::FaceNameSame(L"@BM JUA", L"BM JUA"), "세로쓰기 @ 무시");
        Check(fc::FaceNameSame(L"배달의민족 주아", L"배달의민족주아"), "한글 이름의 공백 무시");
        Check(fc::FaceNameSame(L"BM JUA", L"BMJUA"), "붙여 쓴 이름도 같은 글씨체로 본다(공백 무시)");
        Check(!fc::FaceNameSame(L"Pretendard", L"NanumSquareRound Regular"), "다른 글씨체");
        Check(!fc::FaceNameSame(L"", L"BM JUA"), "빈 이름은 같지 않다");
        Check(!fc::FaceNameSame(nullptr, L"BM JUA"), "없는 이름은 같지 않다");
    }

    // ══════════════════════════════════════════════════════════════
    // ③ 분류 칩 다중 선택 — 조합 문자열 규칙
    // ══════════════════════════════════════════════════════════════
    {
        Check(vc::FilterIsAll("all") && vc::FilterIsAll(""), "'all'·빈 값은 전체");
        Check(!vc::FilterIsAll("work"), "한 분류는 전체가 아니다");
        Check(!vc::FilterIsAll("work,personal"), "두 분류는 전체가 아니다");

        Check(vc::FilterHasKind("all", "work") && vc::FilterHasKind("all", "personal"),
              "전체면 모든 분류가 보인다");
        Check(vc::FilterHasKind("work", "work") && !vc::FilterHasKind("work", "personal"),
              "한 분류만 보면 그 분류만");
        Check(vc::FilterHasKind("work,personal", "work") &&
                  vc::FilterHasKind("work,personal", "personal") &&
                  !vc::FilterHasKind("work,personal", "anniversary"),
              "조합이면 고른 것들의 합집합");

        // 토글: 꺼진 칩을 누르면 더하고, 켜진 칩을 누르면 끈다.
        Check(vc::FilterToggle("all", "work") == "work", "전체에서 '업무' → 업무만");
        Check(vc::FilterToggle("work", "personal") == "work,personal", "'업무'에서 '개인' → 둘 다");
        Check(vc::FilterToggle("work,personal", "anniversary") == "work,personal,anniversary",
              "3개까지 더한다");
        Check(vc::FilterToggle("work,personal", "work") == "personal",
              "켜진 칩을 다시 누르면 꺼진다");
        Check(vc::FilterToggle("work", "work") == "all", "마지막 하나를 끄면 '전체'로");
        Check(vc::FilterToggle("work,personal,anniversary", "all") == "all",
              "'전체' 칩은 모두 보기");
        Check(vc::FilterToggle("work,personal", "") == "all", "빈 id(전체 칩)는 모두 보기");
        Check(vc::FilterToggle("work,work", "personal") == "work,personal",
              "같은 분류가 두 번 들어가지 않는다");

        std::vector<std::pair<std::string, std::wstring>> cats = {
            {"work", L"업무"}, {"personal", L"개인"}, {"anniversary", L"기념일"}};
        Check(vc::FilterNormalize("personal,work", cats) == "work,personal",
              "조합은 칩 순서(분류 순서)로 맞춘다");
        Check(vc::FilterNormalize("work,없는분류", cats) == "work", "없는 분류는 뺀다");
        Check(vc::FilterNormalize("없는분류", cats) == "all", "아무것도 남지 않으면 '전체'");
        Check(vc::FilterNormalize("", cats) == "all", "빈 값은 '전체'");
        Check(W(vc::FilterLabelOf("work,personal", cats)) == "업무 · 개인",
              "머리줄 이름 — 업무 · 개인");
        Check(vc::FilterLabelOf("all", cats).empty(), "전체면 이름이 없다");
        Check(vc::FilterKinds("work,personal").size() == 2, "고른 분류 개수");
        Check(vc::FilterKinds("all").empty(), "전체면 고른 분류가 없다");
    }

    // ══════════════════════════════════════════════════════════════
    // ④ 화면 — 달력·목록·칩·머리줄이 같은 조합을 따른다
    // ══════════════════════════════════════════════════════════════
    {
        const dc::Json doc = Doc();

        // 전체 (회귀 — v1.0.23 그대로)
        vc::Frame all = Build(doc, "all");
        Check(all.filter == "all", "전체 — filter 값", all.filter);
        Check(all.filterLabel.empty(), "전체 — 머리줄에 분류 이름 없음");
        Check(all.chips.size() >= 2, "칩이 있다");
        const vc::Chip* cAll = ChipOf(all, "all");
        const vc::Chip* cWork = ChipOf(all, "work");
        Check(cAll && cAll->on, "전체 칩이 켜져 있다");
        Check(cWork && !cWork->on, "전체일 때 개별 칩은 꺼져 있다");
        Check(HasEvent(all.monthEvents, "e1") && HasEvent(all.monthEvents, "e2") &&
                  HasEvent(all.monthEvents, "e3") && HasEvent(all.monthEvents, "e4"),
              "전체 — 이 달 일정 모두");
        Check(all.dayEvents.size() == 4, "전체 — 그 날(12/12) 일정 4건",
              std::to_string(all.dayEvents.size()));

        // 한 분류 (회귀)
        vc::Frame one = Build(doc, "work");
        Check(one.filter == "work", "한 분류 — 그대로");
        Check(one.filterCount == 1, "한 분류 — 개수 1");
        Check(HasEvent(one.dayEvents, "e1") && HasEvent(one.dayEvents, "e3") &&
                  !HasEvent(one.dayEvents, "e2"),
              "한 분류 — 업무만");
        Check(W(one.filterLabel) == "업무", "한 분류 — 머리줄 '업무'", W(one.filterLabel));
        Check(W(one.headline).find("업무만 보는 중") != std::string::npos,
              "한 분류 — 머리줄 문구", W(one.headline));

        // 두 분류 — 합집합
        vc::Frame two = Build(doc, "work,personal");
        Check(two.filter == "work,personal", "두 분류 — 조합 유지", two.filter);
        Check(two.filterCount == 2, "두 분류 — 개수 2");
        Check(HasEvent(two.dayEvents, "e1") && HasEvent(two.dayEvents, "e3") &&
                  HasEvent(two.dayEvents, "e2") && !HasEvent(two.dayEvents, "e4"),
              "두 분류 — 업무+개인의 합집합(기념일은 빠진다)");
        Check(HasEvent(two.monthEvents, "e1") && HasEvent(two.monthEvents, "e2") &&
                  !HasEvent(two.monthEvents, "e4"),
              "두 분류 — 달력 막대도 합집합");
        const vc::Chip* w2 = ChipOf(two, "work");
        const vc::Chip* p2 = ChipOf(two, "personal");
        const vc::Chip* a2 = ChipOf(two, "anniversary");
        const vc::Chip* all2 = ChipOf(two, "all");
        Check(w2 && w2->on && p2 && p2->on && a2 && !a2->on, "칩 — 고른 두 개가 켜진다");
        Check(all2 && !all2->on, "칩 — 개별 선택이면 '전체'는 꺼진다");
        Check(W(two.filterLabel) == "업무 · 개인", "두 분류 — 머리줄 이름", W(two.filterLabel));
        Check(W(two.headline).find("업무 · 개인 보는 중") != std::string::npos,
              "두 분류 — 머리줄 문구", W(two.headline));

        // 세 분류 — 기념일이 함께 켜지면 '다가오는 기념일' 모드가 아니라 그 날 목록
        vc::Frame three = Build(doc, "work,personal,anniversary");
        Check(three.filterCount == 3, "세 분류 — 개수 3");
        Check(!three.anniversaryList, "셋을 고르면 기념일 전용 목록이 아니다");
        Check(HasEvent(three.dayEvents, "e4"), "세 분류 — 기념일 일정도 그 날 목록에");

        // 기념일 하나만 — v1.0.23 의 '다가오는 기념일' 그대로
        vc::Frame anniv = Build(doc, "anniversary");
        Check(anniv.anniversaryList, "기념일 하나만 — 다가오는 기념일 목록(회귀)");

        // 없는 분류 — '전체'로 되돌린다
        vc::Frame bad = Build(doc, "없는분류,work");
        Check(bad.filter == "work", "없는 분류가 섞이면 남은 것만", bad.filter);
        vc::Frame bad2 = Build(doc, "없는분류");
        Check(bad2.filter == "all", "전부 없으면 '전체'", bad2.filter);

        // 숨긴 일정 수 — 두 분류를 보면 '기념일 1건이 숨겨졌다'
        Check(two.hiddenByFilter == 1, "두 분류 — 숨은 일정 1건(기념일)",
              std::to_string(two.hiddenByFilter));
    }

    // ══════════════════════════════════════════════════════════════
    // ⑤ 설정 값 — '작게' 창에서도 조합이 유지된다(레이아웃 회귀)
    // ══════════════════════════════════════════════════════════════
    {
        const dc::Json doc = Doc();
        for (int w : {380, 548, 620, 1200}) {
            vc::Frame f = Build(doc, "work,personal", w, 820);
            Check(f.filter == "work,personal", "좁은 창에서도 조합 유지 w=" + std::to_string(w),
                  f.filter);
            Check(f.filterCount == 2, "좁은 창에서도 개수 2 w=" + std::to_string(w));
            int on = 0;
            for (const auto& c : f.chips) {
                if (c.on) on++;
            }
            Check(on == 2, "켜진 칩 2개 w=" + std::to_string(w), std::to_string(on));
        }
    }

    std::printf("test_v127: %d 통과 / %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
