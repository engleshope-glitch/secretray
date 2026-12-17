// v1.0.29 단위 테스트 — 사용자 폰트 추가 · PC 설치 폰트 목록 · 설정 키 · 잉크 자동 보정
//
//   김진현 님 요청(2026-12-10): "설정에서 **원하는 폰트를 직접 추가**하고, PC 에 설치된 폰트도
//   고를 수 있게. 내장은 나눔스퀘어라운드 · Pretendard · 맑은 고딕만." (v1.0.28 → v1.0.29)
//
//   여기서 확인하는 것 — Win32 없이 검사할 수 있는 규칙 전부
//     ① sfnt(name 표) 파서 — 실제 글꼴 파일에서 한글 이름·영문 이름·스타일을 뽑는다
//     ② 사용자 폰트 파일 이름 다듬기 · 중복 이름 · 확장자
//     ③ 설정 키(`custom:파일` · `sys:패밀리` · `round` …)와 폐기된 주아(값 2)의 폴백
//     ④ 설치 폰트 목록 정리 — `@` 세로쓰기 제외 · 내장/추가 폰트와 중복 제거 · 한글 먼저
//     ⑤ 내장하지 않은 폰트의 **런타임 잉크 표** — 막대 높이·여백·115% 보정이 그 값에서 나온다
//
//   g++ -std=c++17 -O2 -o test_v129 tests/test_v129.cpp native/src/core.cpp native/src/json.cpp \
//       native/src/astro.cpp native/src/terms.cpp native/src/lunar.cpp native/src/holidays.cpp
#include <cstdio>
#include <cwchar>
#include <fstream>
#include <string>
#include <vector>

#include "../native/src/font_core.h"
#include "../native/src/font_sfnt.h"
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

static std::vector<unsigned char> ReadFont(const char* name) {
    const char* prefixes[] = {"native/assets/", "../native/assets/", "assets/",
                              "../../native/assets/"};
    for (const char* p : prefixes) {
        std::ifstream in(std::string(p) + name, std::ios::binary);
        if (!in) continue;
        std::vector<unsigned char> bytes((std::istreambuf_iterator<char>(in)),
                                         std::istreambuf_iterator<char>());
        if (!bytes.empty()) return bytes;
    }
    return std::vector<unsigned char>();
}

// 내장 글씨체 3종이 쓰는 작은 표 — 테스트용 '두꺼운 글씨체'(잉크가 px 보다 3줄 두껍다).
static void FillThickInk(unsigned char rows[], int extra) {
    for (int i = 0; i < fc::kInkSlots; i++) {
        rows[i] = static_cast<unsigned char>(fc::kInkMinPx + i + extra);
    }
}

int main() {
    // ══════════════════════════════════════════════════════════════
    // ① sfnt name 표 — 실제 글꼴 파일에서 이름을 뽑는다
    // ══════════════════════════════════════════════════════════════
    {
        const std::vector<unsigned char> round = ReadFont("NanumSquareRoundR.ttf");
        Check(!round.empty(), "나눔스퀘어라운드 파일을 읽었다", std::to_string(round.size()) + "B");
        const fsfnt::View view(round.data(), static_cast<unsigned long>(round.size()));
        Check(view.Ok() && view.TagIs("\0\1\0\0"), "TrueType 머리말(0x00010000)");
        Check(view.Problem().empty(), "등록할 수 있는 형식", W(view.Problem()));
        Check(view.HasGlyphData(), "글자 모양(glyf+loca) 표가 있다");
        const fsfnt::Names names =
            fsfnt::ReadNames(round.data(), static_cast<unsigned long>(round.size()));
        Check(names.ok, "name 표를 읽었다");
        Check(names.korean, "한글 이름이 들어 있다");
        Check(W(names.Display()) == "나눔스퀘어라운드", "표시 이름은 한글 nameID 16",
              W(names.Display()));
        Check(W(names.Style()) == "Regular", "스타일은 Regular", W(names.Style()));
        bool hasGdiName = false, hasKoGdiName = false;
        for (const auto& s : names.id1) {
            if (W(s) == "NanumSquareRound Regular") hasGdiName = true;
            if (W(s) == "나눔스퀘어라운드 Regular") hasKoGdiName = true;
        }
        Check(hasGdiName, "GDI 가 아는 nameID 1(영문)도 있다");
        Check(hasKoGdiName, "nameID 1 의 한글 이름도 있다");
        std::wstring cand[12] = {};
        const int n = names.Candidates(cand, 12);
        Check(n >= 3, "GDI 에 부를 이름 후보가 셋 이상", std::to_string(n));
        // 첫 후보는 nameID 1 의 이름 — 한글 Windows 에서 GDI 가 부르는 한글 이름이 먼저 온다.
        Check(W(cand[0]) == "나눔스퀘어라운드 Regular" || W(cand[0]) == "NanumSquareRound Regular",
              "첫 후보 = nameID 1(GDI 가 부르는 이름)", W(cand[0]));
        bool candHasEn = false;
        for (int i = 0; i < n; i++) {
            if (W(cand[i]) == "NanumSquareRound Regular") candHasEn = true;
        }
        Check(candHasEn, "영문 이름도 후보에 있다(로캘에 상관없이)");
        Check(W(cand[0]) == W(names.id1.front()), "첫 후보는 nameID 1 의 첫 이름",
              W(cand[0]) + " / " + W(names.id1.front()));

        // 굵은 벌은 같은 파일이 아니라 다른 이름을 가진 파일이다
        const std::vector<unsigned char> bold = ReadFont("NanumSquareRoundB.ttf");
        const fsfnt::Names bnames =
            fsfnt::ReadNames(bold.data(), static_cast<unsigned long>(bold.size()));
        Check(W(bnames.Style()) == "Bold", "굵은 벌의 스타일은 Bold", W(bnames.Style()));
        Check(W(bnames.Display()) == "나눔스퀘어라운드", "굵은 벌도 같은 패밀리 이름",
              W(bnames.Display()));
    }
    {
        // Pretendard — 한 패밀리 안의 Regular/Bold(이름은 하나)
        const std::vector<unsigned char> pre = ReadFont("Pretendard-Regular.otf");
        Check(!pre.empty(), "Pretendard 파일을 읽었다");
        const fsfnt::View view(pre.data(), static_cast<unsigned long>(pre.size()));
        Check(view.TagIs("OTTO"), "OpenType(CFF) 머리말");
        Check(view.Problem().empty(), "CFF 글꼴도 등록할 수 있는 형식", W(view.Problem()));
        const fsfnt::Names names =
            fsfnt::ReadNames(pre.data(), static_cast<unsigned long>(pre.size()));
        Check(W(names.Display()) == "Pretendard", "영문 이름밖에 없으면 영문을 쓴다",
              W(names.Display()));
        Check(!names.korean, "Pretendard 에는 한글 이름이 없다");
        Check(W(names.Style()) == "Regular", "스타일 Regular");
    }
    {
        // 사용자가 가져올 만한 파일 — 한글 이름만 있는 주아(내장 목록에서는 빠졌지만 파서 시험용)
        const std::vector<unsigned char> jua = ReadFont("BMJUA_ttf.ttf");
        Check(!jua.empty(), "시험용 글꼴 파일을 읽었다");
        const fsfnt::Names names = fsfnt::ReadNames(jua.data(), static_cast<unsigned long>(jua.size()));
        Check(W(names.Display()) == "배달의민족 주아", "한글 이름 우선(nameID 16)", W(names.Display()));
        bool hasBmJua = false;
        for (const auto& s : names.id1) {
            if (W(s) == "BM JUA") hasBmJua = true;
        }
        Check(hasBmJua, "nameID 1 에 GDI 가 아는 영문 이름(BM JUA)이 있다");
    }
    {
        // 글꼴이 아닌 파일 — 이유를 남기고 거절한다
        std::vector<unsigned char> junk(4096, 0);
        junk[0] = 'M'; junk[1] = 'Z';
        const fsfnt::View view(junk.data(), static_cast<unsigned long>(junk.size()));
        Check(!view.Problem().empty(), "글꼴이 아닌 파일은 이유를 돌려준다");
        Check(!view.Problem().empty() && W(view.Problem()).find("sfnt") != std::string::npos,
              "이유: sfnt 머리말 없음", W(view.Problem()));
        const fsfnt::Names names = fsfnt::ReadNames(junk.data(), static_cast<unsigned long>(junk.size()));
        Check(!names.ok && names.Empty(), "이름 표가 없으면 빈 결과");
        const fsfnt::View empty(nullptr, 0);
        Check(!empty.Problem().empty(), "빈 파일도 거절");
    }

    // ══════════════════════════════════════════════════════════════
    // ② 사용자 폰트 파일 이름 — 확장자 · 금지 문자 · 중복
    // ══════════════════════════════════════════════════════════════
    {
        Check(fc::IsFontFileExtension(L"내폰트.ttf") && fc::IsFontFileExtension(L"폰트.OTF"),
              ".ttf/.otf 를 받는다(대문자 포함)");
        Check(!fc::IsFontFileExtension(L"폰트.ttc") && !fc::IsFontFileExtension(L"a.png"),
              "다른 확장자는 받지 않는다");
        Check(W(fc::FileNameOf(L"C:\\Users\\me\\Downloads\\내폰트.ttf")) == "내폰트.ttf",
              "경로에서 파일 이름만 뽑는다", W(fc::FileNameOf(L"C:\\a\\b.ttf")));
        Check(W(fc::SanitizeFontFileName(L"C:\\a\\b\\내 폰트.ttf")) == "내 폰트.ttf",
              "정상 이름은 그대로", W(fc::SanitizeFontFileName(L"C:\\a\\b\\내 폰트.ttf")));
        Check(W(fc::SanitizeFontFileName(L"a:b*c?.otf")) == "a_b_c_.otf",
              "Windows 가 싫어하는 글자는 _ 로", W(fc::SanitizeFontFileName(L"a:b*c?.otf")));
        Check(W(fc::SanitizeFontFileName(L"  .이름.  .ttf")) == "이름.ttf",
              "앞뒤 공백·마침표를 지운다", W(fc::SanitizeFontFileName(L"  .이름.  .ttf")));
        Check(W(fc::SanitizeFontFileName(L"이름")) == "이름.ttf", "확장자가 없으면 .ttf",
              W(fc::SanitizeFontFileName(L"이름")));
        Check(W(fc::SanitizeFontFileName(L"...")) == "font.ttf", "이름이 비면 font.ttf",
              W(fc::SanitizeFontFileName(L"...")));
        std::wstring longName(300, L'가');
        longName += L".ttf";
        Check(fc::SanitizeFontFileName(longName).size() <= 100, "너무 긴 이름은 줄인다",
              std::to_string(fc::SanitizeFontFileName(longName).size()));

        std::vector<std::wstring> taken = {L"내폰트.ttf", L"내폰트 (2).ttf"};
        Check(W(fc::UniqueFontFileName(L"내폰트.ttf", taken)) == "내폰트 (3).ttf",
              "같은 이름이 있으면 (3) 을 붙인다", W(fc::UniqueFontFileName(L"내폰트.ttf", taken)));
        Check(W(fc::UniqueFontFileName(L"새폰트.ttf", taken)) == "새폰트.ttf",
              "없는 이름은 그대로", W(fc::UniqueFontFileName(L"새폰트.ttf", taken)));
        Check(W(fc::UniqueFontFileName(L"내폰트.TTF", taken)).find(" (3)") != std::string::npos,
              "대소문자가 달라도 같은 이름으로 본다");
    }

    // ══════════════════════════════════════════════════════════════
    // ③ 설정 키 — 내장 · 사용자 추가 · PC 설치 · 폐기된 주아
    // ══════════════════════════════════════════════════════════════
    {
        Check(fc::ParseFaceKey(L"round").kind == fc::kKeyBuiltin &&
                  fc::ParseFaceKey(L"round").builtinFace == fc::kFaceRound,
              "round → 기본");
        Check(fc::ParseFaceKey(L"malgun").builtinFace == fc::kFaceMalgun, "malgun → 맑은 고딕");
        Check(fc::ParseFaceKey(L"jua").kind == fc::kKeyLegacyJua, "jua → 폐기(기본으로 돌린다)");
        Check(fc::ParseFaceKey(L"없는키").kind == fc::kKeyUnknown, "모르는 키");
        Check(fc::ParseFaceKey(L"").kind == fc::kKeyUnknown, "빈 키");

        const std::wstring custom = fc::FaceKeyCustom(L"내폰트.ttf");
        Check(W(custom) == "custom:내폰트.ttf", "추가 폰트 키", W(custom));
        const fc::FaceKeyRef cref = fc::ParseFaceKey(custom);
        Check(cref.kind == fc::kKeyCustom && W(cref.name) == "내폰트.ttf", "추가 폰트 키를 되읽는다",
              W(cref.name));

        const std::wstring sys = fc::FaceKeySystem(L"나눔고딕");
        Check(W(sys) == "sys:나눔고딕", "설치 폰트 키", W(sys));
        const fc::FaceKeyRef sref = fc::ParseFaceKey(sys);
        Check(sref.kind == fc::kKeySystem && W(sref.name) == "나눔고딕", "설치 폰트 키를 되읽는다",
              W(sref.name));

        // id 대역 — 내장 0/1/3, 추가 100~, 설치 1000~
        Check(fc::FaceKindOf(fc::kFaceRound) == fc::kKindBuiltin, "0 은 내장");
        Check(fc::FaceKindOf(fc::kFaceMalgun) == fc::kKindBuiltin, "3 은 내장");
        Check(fc::FaceKindOf(fc::kFaceCustomBase) == fc::kKindCustom, "100 은 사용자 추가");
        Check(fc::FaceKindOf(fc::kFaceCustomBase + fc::kFaceMaxCustom - 1) == fc::kKindCustom,
              "추가 폰트 마지막 번호");
        Check(fc::FaceKindOf(fc::kFaceSystemBase) == fc::kKindSystem, "1000 은 PC 설치");
        Check(!fc::IsBuiltinFace(fc::kFaceRetiredJua), "2 는 내장이 아니다(주아 자리)");
        Check(fc::FaceKindOf(5) == fc::kKindBuiltin && !fc::FaceValid(5), "5 는 내장 대역이지만 없는 값");
        Check(!fc::FaceValid(fc::kFaceCustomBase + fc::kFaceMaxCustom), "추가 폰트 대역을 넘으면 없는 값");
        Check(fc::NormalizeFace(fc::kFaceCustomBase + 3) == fc::kFaceCustomBase + 3,
              "사용자 추가 폰트 id 는 그대로 둔다");
        Check(fc::NormalizeFace(fc::kFaceSystemBase + 7) == fc::kFaceSystemBase + 7,
              "PC 설치 폰트 id 는 그대로 둔다");
        Check(fc::NormalizeFace(77777) == fc::kFaceRound, "이상한 값은 기본으로");
        Check(fc::FaceIsRetiredJua(2) && !fc::FaceIsRetiredJua(0), "폐기 값 판별");

        // 예전 설정(번호만)도 살아 있다 — 0/1/3 은 그대로, 2 는 기본으로
        Check(fc::NormalizeFace(0) == 0 && fc::NormalizeFace(1) == 1 && fc::NormalizeFace(3) == 3,
              "v1.0.26~28 의 번호 설정이 그대로 살아 있다");
        Check(fc::NormalizeFace(2) == 0, "v1.0.26~28 의 주아(2)는 기본으로 폴백");
    }

    // ══════════════════════════════════════════════════════════════
    // ④ PC 설치 폰트 목록 정리 — @ 제외 · 중복 제거 · 한글 먼저
    // ══════════════════════════════════════════════════════════════
    {
        Check(fc::IsVerticalFaceName(L"@굴림"), "@ 로 시작하면 세로쓰기 벌");
        Check(!fc::IsUsableFaceName(L"@굴림"), "세로쓰기 벌은 목록에서 뺀다");
        Check(!fc::IsUsableFaceName(L"") && !fc::IsUsableFaceName(nullptr), "빈 이름은 뺀다");
        Check(!fc::IsUsableFaceName(L"   "), "공백뿐인 이름은 뺀다");
        Check(fc::IsUsableFaceName(L"굴림"), "보통 이름은 넣는다");
        Check(fc::IsUsableFaceName(L"Malgun Gothic"), "영문 이름도 넣는다");

        std::vector<std::wstring> found = {L"@굴림", L"굴림", L"굴림", L"맑은 고딕",
                                           L" Malgun Gothic", L"나눔고딕", L"HY엽서M",
                                           L"Bahnschrift", L"@바탕", L"바탕"};
        std::vector<std::wstring> skip = {L"NanumSquareRound", L"Pretendard", L"맑은 고딕"};
        std::vector<std::wstring> out;
        const int added = fc::MergeFaceNames(found, &out, skip);
        // 굴림(중복 2회 → 1) · Malgun Gothic(영문 이름 — 내장의 후보와는 다른 문자열) · 나눔고딕 ·
        //   HY엽서M · Bahnschrift · 바탕 = 6. @굴림·@바탕 과 내장 '맑은 고딕' 은 빠진다.
        Check(added == 6, "중복·@·내장 이름을 뺀 6개만 더한다", std::to_string(added));
        bool hasGulim = false, hasMalgun = false, hasNanum = false;
        for (const auto& s : out) {
            if (W(s) == "굴림") hasGulim = true;
            if (W(s) == "맑은 고딕") hasMalgun = true;
            if (W(s) == "나눔고딕") hasNanum = true;
        }
        Check(hasGulim, "굴림은 한 번만 들어간다(@굴림과 겹치지 않는다)");
        Check(!hasMalgun, "내장(맑은 고딕)과 같은 이름은 뺀다");
        Check(hasNanum, "설치 폰트(나눔고딕)는 들어간다");

        std::sort(out.begin(), out.end(), fc::FaceNameLess);
        Check(fc::HasHangulW(out.front()), "정렬하면 한글 이름이 앞에 온다", W(out.front()));
        Check(!fc::HasHangulW(out.back()), "영문 이름은 뒤에 온다", W(out.back()));
        // 한글이 들어간 이름은 모두 영문만인 이름보다 앞에 온다
        bool asciiAfterHangul = true, seenAscii = false;
        for (const auto& s : out) {
            if (fc::HasHangulW(s)) {
                if (seenAscii) asciiAfterHangul = false;
            } else {
                seenAscii = true;
            }
        }
        Check(asciiAfterHangul, "한글 이름이 모두 영문 이름보다 앞에 온다");
        Check(fc::FaceNameLess(L"굴림", L"나눔고딕"), "한글끼리 가나다 순(ㄱ < ㄴ)");
        // 이름 비교는 공백·대소문자를 무시한다(BM JUA / BMJUA)
        Check(fc::FaceNameSameW(L"Malgun Gothic", L"malgungothic"), "이름 비교 — 공백 무시");
        Check(fc::FaceNameSameW(L"@굴림", L"굴림"), "이름 비교 — @ 무시");
        std::vector<std::wstring> empty;
        Check(fc::MergeFaceNames({}, &empty, {}) == 0, "빈 목록은 아무것도 더하지 않는다");
        Check(fc::MergeFaceNames({L"@바탕"}, &empty, {}) == 0, "@ 뿐이면 더하지 않는다");
    }

    // ══════════════════════════════════════════════════════════════
    // ⑤ 런타임 잉크 — 내장하지 않은 폰트는 재어 둔 값으로 막대를 잡는다
    // ══════════════════════════════════════════════════════════════
    {
        // 재기 전 — 넉넉한 쪽(px + 2)
        const int custom = fc::kFaceCustomBase;      // 사용자 추가 1번
        const int system = fc::kFaceSystemBase;      // PC 설치 1번
        Check(!fc::HasRuntimeInk(custom) && !fc::HasRuntimeInk(system), "처음에는 런타임 표가 없다");
        Check(fc::InkRows(custom, 10) == 12, "재기 전에는 px + 2(넉넉한 쪽)",
              std::to_string(fc::InkRows(custom, 10)));

        unsigned char thick[fc::kInkSlots] = {};
        FillThickInk(thick, 3);
        fc::SetRuntimeInk(custom, thick, fc::kInkSlots);
        Check(fc::HasRuntimeInk(custom), "사용자 추가 폰트의 잉크 표가 들어간다");
        Check(fc::InkRows(custom, 10) == 13, "10px 글씨체가 13줄을 칠한다", std::to_string(fc::InkRows(custom, 10)));
        Check(fc::InkRows(system, 10) == 12, "다른 글씨체에는 영향이 없다");

        // 막대 높이·여백 — 잉크가 두꺼운 글씨체도 위아래 2px 이상 남는다
        const vc::BarLane lane = vc::BarLaneMetrics(100, 96, custom);
        Check(lane.inkH == 13, "막대 잉크는 그 글씨체의 표에서", std::to_string(lane.inkH));
        Check(lane.barH == lane.inkH + 6, "막대 높이 = 잉크 + 여백 2×2 + 테두리 1×2",
              std::to_string(lane.barH));
        Check(lane.barH - lane.inkH - 2 >= 4, "위아래 여백 2px 이상", std::to_string(lane.barH));
        const vc::BarLane lane115 = vc::BarLaneMetrics(115, 96, custom);
        Check(lane115.inkH == fc::InkRows(custom, lane115.fontPx), "115% 잉크도 그 표에서");
        Check(lane115.barH >= lane115.inkH + 6, "115% 막대도 여백을 지킨다",
              std::to_string(lane115.barH) + "/" + std::to_string(lane115.inkH));

        // 기본 글씨체(내장)는 영향이 없다 — v1.0.25 값 그대로
        Check(fc::InkRows(fc::kFaceRound, 10) == 10 && fc::InkRows(fc::kFaceRound, 11) == 12,
              "내장 기본 글씨체의 표는 그대로(회귀 없음)");

        // 표 밖의 크기 · 지우기
        Check(fc::InkRows(custom, 4) == 6, "표 밖(작은 쪽)은 px + 2");
        Check(fc::InkRows(custom, 60) == 62, "표 밖(큰 쪽)은 px + 2");
        fc::ClearRuntimeInk(custom);
        Check(!fc::HasRuntimeInk(custom) && fc::InkRows(custom, 10) == 12, "지우면 다시 넉넉한 쪽");

        // PC 설치 폰트도 같은 규칙
        unsigned char thin[fc::kInkSlots] = {};
        for (int i = 0; i < fc::kInkSlots; i++) thin[i] = static_cast<unsigned char>(fc::kInkMinPx + i - 1);
        fc::SetRuntimeInk(system, thin, fc::kInkSlots);
        Check(fc::InkRows(system, 10) == 9, "설치 폰트는 잰 값 그대로", std::to_string(fc::InkRows(system, 10)));
        const vc::BarLane slane = vc::BarLaneMetrics(100, 96, system);
        Check(slane.barH == std::max(16, slane.inkH + 6), "얇은 글씨체도 최소 16px 막대(회귀 없음)",
              std::to_string(slane.barH));
        // id 대역을 넘는 값은 표를 받지 않는다
        fc::SetRuntimeInk(fc::kFaceSystemBase + fc::kFaceMaxSystem, thin, fc::kInkSlots);
        Check(fc::RuntimeIndex(fc::kFaceSystemBase + fc::kFaceMaxSystem) < 0, "대역 밖 id 는 표가 없다");
        Check(fc::RuntimeIndex(fc::kFaceRound) < 0, "내장 글씨체는 런타임 표를 쓰지 않는다");
    }

    // ══════════════════════════════════════════════════════════════
    // ⑥ 실제 배치 — 재어 둔 잉크로 막대가 칸 안에서 온전하다(115% 포함)
    // ══════════════════════════════════════════════════════════════
    {
        unsigned char thick[fc::kInkSlots] = {};
        FillThickInk(thick, 2);                       // 잉크가 px 보다 2줄 두꺼운 글씨체
        const int custom = fc::kFaceCustomBase;
        fc::SetRuntimeInk(custom, thick, fc::kInkSlots);

        dc::Json doc = dc::Json::Object();
        dc::Json events = dc::Json::Array();
        const char* titles[] = {"경형 인의초 원판 입고", "휴무", "월급", "자기♥"};
        for (int i = 0; i < 4; i++) {
            dc::Json e = dc::Json::Object();
            e.set("id", dc::Json(("e" + std::to_string(i)).c_str()));
            e.set("date", dc::Json("2026-12-12"));
            e.set("time", dc::Json(""));
            e.set("endDate", dc::Json(""));
            e.set("endTime", dc::Json(""));
            e.set("title", dc::Json(titles[i]));
            e.set("kind", dc::Json("work"));
            e.set("memo", dc::Json(""));
            e.set("important", dc::Json(false));
            e.set("done", dc::Json(false));
            e.set("recurring", dc::Json(""));
            e.set("recently", dc::Json(false));
            events.push(e);
        }
        doc.set("events", events);

        struct Case {
            int w, h, dpi, fs;
            const char* name;
            bool expectBars;   // 칸이 충분히 높아 막대가 서는 화면인가
        } cases[] = {
            {380, 560, 96, 100, "최소 창", false},
            {548, 800, 96, 100, "실기기 크기", true},
            {548, 800, 96, 115, "실기기 · 115%", true},
            {620, 820, 96, 130, "130%", true},
            {620, 820, 144, 115, "150% DPI · 115%", false},
        };
        for (const Case& c : cases) {
            vc::FrameInput in;
            in.w = c.w;
            in.h = c.h;
            in.dpi = c.dpi;
            in.fontScale = c.fs;
            in.fontFamily = custom;
            in.today = dc::Date{2026, 12, 12};
            in.selected = dc::Date{2026, 12, 12};
            in.eventFilter = "all";
            in.doc = &doc;
            vc::Frame f;
            vc::BuildFrame(&f, in);
            const vc::BarLane lane = vc::BarLaneMetrics(c.fs, c.dpi, custom);
            const int border = (1 * c.dpi + 48) / 96;
            const std::string tag = std::string("추가 폰트 ") + c.name;
            Check(f.barH >= lane.inkH + border * 2 + 2, "칸이 좁아도 잉크는 지킨다", tag);
            Check(f.barH <= lane.barH, "막대는 이상적인 높이를 넘지 않는다", tag);
            bool any = false, outOfCell = false;
            for (const auto& cell : f.cells) {
                for (const auto& b : cell.bars) {
                    any = true;
                    if (b.rc.t < cell.rc.t || b.rc.b > cell.rc.b) outOfCell = true;
                }
            }
            if (c.expectBars) Check(any, "막대가 한 줄이라도 선다", tag);
            Check(!outOfCell, "막대가 칸 위아래로 나가지 않는다", tag);
        }
        fc::ClearRuntimeInk(custom);
    }

    std::printf("test_v129: %d 통과 / %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
