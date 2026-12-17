// 글씨체(글꼴) 고르기 — **Win32 와 무관한 규칙**만 모은 곳 (v1.0.26 → v1.0.29)
//
//   김진현 님 요청(2026-12-09): "설정에서 글씨체를 고를 수 있게 해 달라" → v1.0.26 에서 4종.
//   김진현 님 요청(2026-12-10, v1.0.29): "**내 폰트를 직접 추가**하고, PC 에 설치된 폰트도 고르게".
//     · 기본 내장은 **나눔스퀘어라운드(기본) · Pretendard · 맑은 고딕(시스템)** 3종만 남긴다.
//       배달의민족 주아는 기본 목록에서 뺀다(취향). 예전 설정 값 `fontFace=2`(주아)는
//       **자동으로 기본(나눔스퀘어라운드)으로 돌린다** — 화면이 깨지지 않는다(NormalizeFace).
//     · `+ 폰트 추가` 로 고른 `.ttf`/`.otf` 는 사용자 데이터 폴더의 `fonts/` 에 보관하고
//       (v1.0.29 CustomFontsDir), 목록에서 지울 수도 있다.
//     · PC 에 설치된 한글 폰트는 EnumFontFamiliesExW(HANGUL_CHARSET) 로 열거한다
//       — `@` 로 시작하는 세로쓰기 벌은 빼고, 내장·추가 폰트와 이름이 겹치면 뺀다.
//
// 이 파일이 들고 있는 것
//   · 글씨체 id(내장 · 사용자 추가 · PC 설치) · 설정 키 · 이름 비교 규칙
//   · 글씨체별 **막대 글자 잉크 높이 표**(내장 3종 — native/tools/gen_font_ink.py 가 잰 값)
//   · 내장하지 않은 글씨체의 **런타임 잉크 표**(앱이 GDI 로 재어 채운다 — MeasureRuntimeInk)
//   · 사용자 폰트 파일 이름 다듬기·중복 처리, 설치 폰트 목록 정리(순수 함수)
//
//   왜 잉크 높이 표가 글씨체마다 필요한가:
//     달력 칸의 일정 막대 높이는 '그 글씨체가 실제로 칠하는 줄 수'에서 거꾸로 잡는다
//     (v1.0.25 — 115% 에서 글자가 잘리던 것을 고친 방식). 글씨체가 바뀌면 같은 글자
//     크기에서도 잉크가 1~3줄 달라지므로, 표도 글씨체별로 있어야 막대 글자가 위아래로
//     치우치거나 테두리에 닿지 않는다. 내장하지 않은 폰트(사용자 추가·PC 설치)는 미리
//     잴 수 없어 **앱이 시작할 때 실제로 그려 재어** 런타임 표를 채운다(v1.0.29).
#pragma once

#include <cwchar>
#include <string>
#include <vector>

namespace fc {

// 글꼴 이름 비교·보관에 쓰는 버퍼 크기(글꼴 파일의 이름은 모두 40자 안쪽이다).
constexpr int LF_NAME_CAP = 64;

// ── 글씨체 id ───────────────────────────────────────────
//   내장 3종은 **번호를 바꾸지 않는다** — 예전 설정(fontFace=0/1/3)이 그대로 살아야 한다.
//   번호 2 는 v1.0.29 에서 비었다(배달의민족 주아). 그 값은 기본으로 돌린다.
enum Face {
    kFaceRound = 0,        // 나눔스퀘어라운드 (기본값 · 지금까지 쓰던 글씨체)
    kFacePretendard = 1,   // Pretendard (깔끔)
    kFaceRetiredJua = 2,   // v1.0.29 — 기본 목록에서 뺀 주아(빈 자리). 이 값은 기본으로.
    kFaceMalgun = 3,       // 맑은 고딕 (Windows 기본 · 내장하지 않음)
    kFaceCount = 4,        // 내장 번호 자리 수(2 는 빈 자리) — 배열 크기로만 쓴다
};

// 내장 글씨체 번호(2 는 없다) — 목록·로그는 이 배열을 돈다.
constexpr int kBuiltinFaceCount = 3;
inline const int* BuiltinFaces() {
    static const int kFaces[kBuiltinFaceCount] = {kFaceRound, kFacePretendard, kFaceMalgun};
    return kFaces;
}

// 사용자 추가 폰트 · PC 설치 폰트의 id 대역 — 100 부터, 1000 부터.
constexpr int kFaceCustomBase = 100;
constexpr int kFaceSystemBase = 1000;
constexpr int kFaceMaxCustom = 24;
constexpr int kFaceMaxSystem = 256;

enum FaceKind {
    kKindBuiltin = 0,   // 실행 파일에 넣었거나 Windows 기본(맑은 고딕)
    kKindCustom = 1,    // 사용자가 `+ 폰트 추가` 로 넣은 파일(fonts/ 에 보관)
    kKindSystem = 2,    // Windows 에 설치된 폰트
};

inline int FaceKindOf(int id) {
    if (id >= kFaceSystemBase) return kKindSystem;
    if (id >= kFaceCustomBase) return kKindCustom;
    return kKindBuiltin;
}

inline bool IsBuiltinFace(int id) {
    for (int i = 0; i < kBuiltinFaceCount; i++) {
        if (BuiltinFaces()[i] == id) return true;
    }
    return false;
}

inline bool FaceValid(int id) {
    if (IsBuiltinFace(id)) return true;
    if (id >= kFaceCustomBase && id < kFaceCustomBase + kFaceMaxCustom) return true;
    if (id >= kFaceSystemBase && id < kFaceSystemBase + kFaceMaxSystem) return true;
    return false;
}

// 예전 설정의 주아(2)인가 — 화면에 "주아 → 기본으로 바꿨습니다"라고 알리려고 따로 둔다.
inline bool FaceIsRetiredJua(int id) { return id == kFaceRetiredJua; }

// 설정 파일에 남는 값이 이상해도(손으로 고쳤거나 옛 판) 기본 글씨체로 돌아간다.
//   v1.0.29 — 2(주아)도 기본으로 돌린다.
inline int NormalizeFace(int id) { return FaceValid(id) ? id : kFaceRound; }

// ── 설정 키 ─────────────────────────────────────────────
//   내장  : `round` · `pretendard` · `malgun`  (settings.ini 의 `fontFaceKey=`)
//   추가  : `custom:<파일 이름>`               (fonts/ 안의 파일 이름)
//   설치  : `sys:<패밀리 이름>`                (GDI 가 아는 이름, UTF-8 로 적는다)
//   v1.0.26~28 은 `fontFace=<번호>` 만 적었다 — 그 값도 계속 읽는다(SettingsLoad).
inline const wchar_t* FaceKey(int id) {
    switch (NormalizeFace(id)) {
        case kFacePretendard: return L"pretendard";
        case kFaceMalgun: return L"malgun";
        case kFaceRound: return L"round";
        default: return L"";   // 사용자 추가·PC 설치 — 키는 fonts.cpp 가 만든다
    }
}

inline std::wstring FaceKeyCustom(const std::wstring& fileName) {
    return std::wstring(L"custom:") + fileName;
}

inline std::wstring FaceKeySystem(const std::wstring& family) {
    return std::wstring(L"sys:") + family;
}

enum KeyKind {
    kKeyBuiltin = 0,
    kKeyCustom = 1,
    kKeySystem = 2,
    kKeyLegacyJua = 3,   // 옛 `jua` — 기본으로 돌린다
    kKeyUnknown = 4,
};

struct FaceKeyRef {
    int kind = kKeyBuiltin;
    int builtinFace = kFaceRound;
    std::wstring name;   // custom: 파일 이름 · sys: 패밀리 이름
};

inline bool KeySame(const std::wstring& a, const wchar_t* b) {
    if (!b) return false;
    const size_t n = wcslen(b);
    if (a.size() != n) return false;
    for (size_t i = 0; i < n; i++) {
        wchar_t x = a[i];
        if (x >= L'A' && x <= L'Z') x = static_cast<wchar_t>(x - L'A' + L'a');
        if (x != b[i]) return false;
    }
    return true;
}

inline FaceKeyRef ParseFaceKey(const std::wstring& key) {
    FaceKeyRef out;
    if (key.empty()) {
        out.kind = kKeyUnknown;
        return out;
    }
    if (key.size() > 7 && KeySame(key.substr(0, 7), L"custom:")) {
        out.kind = kKeyCustom;
        out.name = key.substr(7);
        return out;
    }
    if (key.size() > 4 && KeySame(key.substr(0, 4), L"sys:")) {
        out.kind = kKeySystem;
        out.name = key.substr(4);
        return out;
    }
    if (KeySame(key, L"jua")) {
        out.kind = kKeyLegacyJua;
        out.builtinFace = kFaceRound;
        return out;
    }
    if (KeySame(key, L"pretendard")) {
        out.kind = kKeyBuiltin;
        out.builtinFace = kFacePretendard;
        return out;
    }
    if (KeySame(key, L"malgun")) {
        out.kind = kKeyBuiltin;
        out.builtinFace = kFaceMalgun;
        return out;
    }
    if (KeySame(key, L"round")) {
        out.kind = kKeyBuiltin;
        out.builtinFace = kFaceRound;
        return out;
    }
    out.kind = kKeyUnknown;
    return out;
}

// 예전 방식(번호만 있는 설정)에서 이름을 얻는다 — 로그·안내용.
inline int FaceFromKey(const wchar_t* key) {
    if (!key) return kFaceRound;
    return ParseFaceKey(std::wstring(key)).builtinFace;
}

// 설정 창의 드롭다운에 보이는 이름 — 앞머리에 쓰임새를 붙여 고르기 쉽게.
inline const wchar_t* FaceLabel(int id) {
    switch (NormalizeFace(id)) {
        case kFacePretendard: return L"깔끔 — Pretendard";
        case kFaceMalgun: return L"시스템 — 맑은 고딕";
        case kFaceRound: return L"기본 — 나눔스퀘어라운드";
        default: return L"(다른 글씨체)";
    }
}

// ── GDI 에 넘기는 패밀리 이름 후보 (v1.0.27 → v1.0.29) ───────────
//   v1.0.26 은 이름을 **한 개만** 정해 두고 그 이름이 아니면 글씨체를 못 쓰는 것으로 봤다.
//   실제 글꼴 파일의 name 테이블에는 이름이 여러 벌 들어 있고(native/tools/dump_font_names.py),
//   GDI 는 로캘에 따라 한글 이름으로 부르기도 한다 — 그래서 한 이름만 맞춰 보면 놓친다.
//
//   각 줄이 그 글꼴 파일에서 확인한 이름이다(앞의 것이 GDI 의 기본 이름 = nameID 1 영문):
//     · 나눔스퀘어라운드  nameID 1 = `NanumSquareRound Regular` / `NanumSquareRound Bold`
//                        nameID 16(묶음 이름) = `NanumSquareRound` · 한글 = `나눔스퀘어라운드 …`
//     · Pretendard        nameID 1 = `Pretendard` (R/B 같은 패밀리 · 굵기로 고른다) · `Pretendard Regular`
//     · 맑은 고딕         nameID 1 = `Malgun Gothic` · 한글 Windows 에서는 `맑은 고딕`
//   사용자 추가 폰트는 그 파일의 name 표에서 뽑은 후보를 쓴다(font_sfnt.h Names::Candidates).
//   fonts.cpp 의 ResolveFace() 가 이 후보를 차례로 시험해 **실제로 먹히는 이름**을 쓴다.
inline int FaceNameCandidates(int id, bool bold, const wchar_t* out[], int max) {
    static const wchar_t* kRoundR[] = {L"NanumSquareRound Regular", L"NanumSquareRound",
                                       L"나눔스퀘어라운드 Regular", L"나눔스퀘어라운드"};
    static const wchar_t* kRoundB[] = {L"NanumSquareRound Bold", L"NanumSquareRound",
                                       L"나눔스퀘어라운드 Bold", L"나눔스퀘어라운드"};
    static const wchar_t* kPretendard[] = {L"Pretendard", L"Pretendard Regular", L"Pretendard Bold"};
    static const wchar_t* kMalgun[] = {L"Malgun Gothic", L"맑은 고딕"};

    const wchar_t** list = nullptr;
    int n = 0;
    switch (NormalizeFace(id)) {
        case kFacePretendard: list = kPretendard; n = 3; break;
        case kFaceMalgun: list = kMalgun; n = 2; break;
        default:
            if (bold) { list = kRoundB; n = 4; }
            else { list = kRoundR; n = 4; }
            break;
    }
    if (!out || max <= 0) return 0;
    if (n > max) n = max;
    for (int i = 0; i < n; i++) out[i] = list[i];
    return n;
}

// 글꼴 이름 비교 — GDI 가 돌려준 이름과 우리가 부른 이름이 같은 글씨체인가.
//   · 앞의 `@` 는 세로쓰기 벌을 뜻하므로 무시한다
//   · 공백·대소문자는 GDI 가 마음대로 붙였다 뗄 수 있다(`BM JUA` / `BMJUA` 는 다른 이름이지만
//     `NanumSquareRound  Regular` 처럼 공백만 다른 경우가 있다) → 공백을 지우고 소문자로 맞춘다.
inline bool FaceNameSame(const wchar_t* a, const wchar_t* b) {
    if (!a || !b) return false;
    auto norm = [](const wchar_t* s, wchar_t* dst, int cap) {
        int n = 0;
        for (; *s && n < cap - 1; s++) {
            wchar_t c = *s;
            if (c == L' ' || c == L'\t' || c == L'\r' || c == L'\n') continue;
            if (c == L'@' && n == 0) continue;
            if (c >= L'A' && c <= L'Z') c = static_cast<wchar_t>(c - L'A' + L'a');
            dst[n++] = c;
        }
        dst[n] = 0;
        return n;
    };
    wchar_t na[LF_NAME_CAP];
    wchar_t nb[LF_NAME_CAP];
    norm(a, na, LF_NAME_CAP);
    norm(b, nb, LF_NAME_CAP);
    for (int i = 0;; i++) {
        if (na[i] != nb[i]) return false;
        if (!na[i]) return true;
    }
}

// 두 이름이 같은 글씨체인가(이름 표기 차이는 무시).
inline bool FaceNameSameW(const std::wstring& a, const std::wstring& b) {
    return FaceNameSame(a.c_str(), b.c_str());
}

// GDI 패밀리 이름의 **기본값**(후보 중 첫 번째). 후보 시험이 모두 실패했을 때 쓴다.
//   나눔스퀘어라운드는 Regular/Bold 가 **다른 패밀리 이름**으로 들어 있어(원본 그대로 —
//   이름을 바꾸지 않는다) 굵은 벌도 이름으로 고른다.
//   Pretendard 는 한 패밀리에 Regular/Bold 가 들어 있어 이름은 같고 굵기(lfWeight)로 고른다.
inline const wchar_t* FaceFamily(int id, bool bold) {
    const wchar_t* cand[8] = {};
    const int n = FaceNameCandidates(id, bold, cand, 8);
    return n > 0 ? cand[0] : L"Malgun Gothic";
}

// 굵은 벌이 글꼴 안에 들어 있는가 — 없으면 lfWeight 를 보통으로 두어야 GDI 가
// 가짜 굵게(획을 겹쳐 찍기)로 뭉개지 않는다.
inline bool FaceHasBold(int id) { return true; }

// 굵은 글씨를 **굵기(lfWeight)로** 고르는 글씨체인가 — 나머지는 이름으로 고른다.
inline bool FaceBoldByWeight(int id) {
    const int f = NormalizeFace(id);
    return f == kFacePretendard || f == kFaceMalgun;
}

// 실행 파일 안에 들어 있는 글씨체인가(맑은 고딕은 Windows 기본 글꼴).
inline bool FaceEmbedded(int id) { return NormalizeFace(id) != kFaceMalgun; }

// ── 막대 글자 잉크 높이 표 ───────────────────────────────
//   native/tools/gen_font_ink.py 가 글꼴 파일을 글자 크기 8~48px 로 한 글자씩 그려
//   '베이스라인 위 + 아래' 잉크를 재고, GDI 의 셀 높이(OS/2 usWin) 기준으로 옮겨 만든 표다.
//   (FreeType 은 px = em 으로 그리지만, GDI 는 lfHeight=-px 일 때 셀 높이를 px 로 맞춘다.)
//   값은 **올림 + 1줄** 안전 여백 — 반올림으로 한 줄이 모자라지 않게.
constexpr int kInkMinPx = 8;
constexpr int kInkMaxPx = 48;
constexpr int kInkSlots = kInkMaxPx - kInkMinPx + 1;

//   ① 나눔스퀘어라운드 — v1.0.25 에서 실기기로 검증한 표를 **그대로** 쓴다(100% 16px 회귀 없음).
inline const unsigned char kInk0[] = {
     9, 10, 10, 12, 13, 13, 14, 15, 16, 17, 19, 19, 20, 21, 22, 23,
    24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39,
    40, 41, 42, 43, 44, 45, 46, 47, 48,
};
//   ② Pretendard — upem 2048, 셀 2443 (GDI 보정 0.838)
inline const unsigned char kInk1[] = {
     8,  9, 10, 12, 12, 12, 13, 14, 15, 16, 17, 17, 17, 19, 20, 20,
    21, 22, 23, 23, 24, 25, 26, 27, 27, 28, 29, 29, 31, 32, 33, 33,
    33, 35, 35, 36, 37, 38, 38, 39, 40,
};
//   ③ 맑은 고딕 — 파일을 들고 있지 않아 잴 수 없다. 나눔스퀘어라운드보다 셀이 크고
//      (usWin 2226+557 / upem 2048 → GDI 보정 0.74) 글자는 오히려 작게 그려지므로,
//      ①의 표가 **안전한 쪽**이다(막대가 조금 넉넉할 뿐 글자가 닿지 않는다).
inline const unsigned char* const kInk3 = kInk0;

// ── 런타임 잉크 표 (v1.0.29) ─────────────────────────────
//   내장하지 않은 글씨체(사용자 추가 · PC 설치)는 표를 미리 만들 수 없다.
//   앱(fonts.cpp)이 시작할 때·폰트를 추가할 때 그 글씨체로 실제 글자를 그려 잉크를 재고
//   여기에 넣는다. 못 쟀으면 `px + 2`(넉넉한 쪽)로 본다 — 막대가 조금 길 뿐 글자는 안전하다.
struct RuntimeInk {
    bool valid = false;
    unsigned char rows[kInkSlots] = {};
};

constexpr int kRuntimeInkSlots = kFaceMaxCustom + kFaceMaxSystem;
inline RuntimeInk g_runtimeInk[kRuntimeInkSlots];

// id → 런타임 표 자리(-1 = 내장 글씨체라 필요 없다).
inline int RuntimeIndex(int id) {
    if (id >= kFaceSystemBase && id < kFaceSystemBase + kFaceMaxSystem) {
        return kFaceMaxCustom + (id - kFaceSystemBase);
    }
    if (id >= kFaceCustomBase && id < kFaceCustomBase + kFaceMaxCustom) {
        return id - kFaceCustomBase;
    }
    return -1;
}

inline void SetRuntimeInk(int id, const unsigned char* rows, int count) {
    const int at = RuntimeIndex(id);
    if (at < 0 || !rows || count <= 0) return;
    const int n = count < kInkSlots ? count : kInkSlots;
    for (int i = 0; i < n; i++) g_runtimeInk[at].rows[i] = rows[i];
    for (int i = n; i < kInkSlots; i++) g_runtimeInk[at].rows[i] = 0;
    g_runtimeInk[at].valid = true;
}

inline void ClearRuntimeInk(int id) {
    const int at = RuntimeIndex(id);
    if (at < 0) return;
    g_runtimeInk[at].valid = false;
}

inline bool HasRuntimeInk(int id) {
    const int at = RuntimeIndex(id);
    return at >= 0 && g_runtimeInk[at].valid;
}

inline const unsigned char* InkTable(int face) {
    return NormalizeFace(face) == kFacePretendard ? kInk1 : kInk0;
}

// 글자 px → 그 글씨체가 칠하는 잉크 줄 수. 표 밖의 크기는 `px + 2`(넉넉한 쪽)로 본다.
//   v1.0.29 — 내장하지 않은 글씨체(사용자 추가·PC 설치)는 런타임 표를 본다.
//     아직 재지 못했으면 **px + 2** — 내장 글씨체 표를 빌려 쓰면 잉크가 작아 막대 글자가
//     테두리에 닿을 수 있다(넉넉한 쪽이 안전하다).
inline int InkRows(int face, int fontPx) {
    const int f = NormalizeFace(face);
    if (fontPx < kInkMinPx || fontPx > kInkMaxPx) return fontPx + 2;
    const int at = RuntimeIndex(f);
    if (at >= 0) {
        if (g_runtimeInk[at].valid) return g_runtimeInk[at].rows[fontPx - kInkMinPx];
        return fontPx + 2;
    }
    return InkTable(f)[fontPx - kInkMinPx];
}

// ── 사용자 폰트 파일 (순수 함수) ─────────────────────────
//   v1.0.29 — `+ 폰트 추가` 로 고른 파일을 사용자 데이터 폴더의 `fonts/` 에 **복사**해 둔다.
//   파일 이름은 그 폴더 안에서 유일해야 하고(같은 이름을 다시 넣으면 ` (2)` 를 붙인다),
//   Windows 가 싫어하는 글자(`\ / : * ? " < > |`)는 지운다.
inline bool IsFontFileExtension(const std::wstring& name) {
    auto ends = [&](const wchar_t* ext) {
        const size_t n = wcslen(ext);
        if (name.size() < n) return false;
        for (size_t i = 0; i < n; i++) {
            wchar_t c = name[name.size() - n + i];
            if (c >= L'A' && c <= L'Z') c = static_cast<wchar_t>(c - L'A' + L'a');
            if (c != ext[i]) return false;
        }
        return true;
    };
    return ends(L".ttf") || ends(L".otf");
}

// 경로에서 파일 이름만 — `C:\a\b\폰트.ttf` → `폰트.ttf`
inline std::wstring FileNameOf(const std::wstring& path) {
    const size_t at = path.find_last_of(L"\\/");
    return at == std::wstring::npos ? path : path.substr(at + 1);
}

// 확장자를 뺀 이름 — `폰트.ttf` → `폰트`
inline std::wstring StemOf(const std::wstring& name) {
    const size_t dot = name.find_last_of(L'.');
    if (dot == std::wstring::npos || dot == 0) return name;
    return name.substr(0, dot);
}

inline std::wstring ExtensionOf(const std::wstring& name) {
    const size_t dot = name.find_last_of(L'.');
    if (dot == std::wstring::npos || dot + 1 >= name.size()) return std::wstring();
    return name.substr(dot);
}

// 폴더에 넣어도 되는 파일 이름으로 다듬는다(확장자는 그대로 — 지원 형식이 아니면 `.ttf`).
inline std::wstring SanitizeFontFileName(const std::wstring& pathOrName) {
    std::wstring name = FileNameOf(pathOrName);
    std::wstring ext = ExtensionOf(name);
    if (!IsFontFileExtension(name)) {
        name = StemOf(name) + L".ttf";
        ext = L".ttf";
    }
    std::wstring stem = StemOf(name);
    std::wstring clean;
    for (wchar_t c : stem) {
        if (c == L'\\' || c == L'/' || c == L':' || c == L'*' || c == L'?' || c == L'"' ||
            c == L'<' || c == L'>' || c == L'|' || c == L'\t' || c == L'\r' || c == L'\n') {
            clean.push_back(L'_');
        } else {
            clean.push_back(c);
        }
    }
    // 앞뒤 공백·마침표는 Windows 가 싫어한다.
    size_t a = 0, b = clean.size();
    while (a < b && (clean[a] == L' ' || clean[a] == L'.')) a++;
    while (b > a && (clean[b - 1] == L' ' || clean[b - 1] == L'.')) b--;
    clean = clean.substr(a, b - a);
    if (clean.empty()) clean = L"font";
    // 이름이 너무 길면 Windows 경로 한계(260자)에 걸린다 — 앞부분만 남긴다.
    const size_t kMaxStem = 96;
    if (clean.size() > kMaxStem) clean = clean.substr(0, kMaxStem);
    return clean + ext;
}

// 같은 이름이 이미 있으면 `이름 (2).ttf` 처럼 번호를 붙인다.
inline std::wstring UniqueFontFileName(const std::wstring& want,
                                       const std::vector<std::wstring>& taken) {
    auto exists = [&](const std::wstring& name) {
        for (const auto& t : taken) {
            if (FaceNameSameW(t, name)) return true;
        }
        return false;
    };
    if (!exists(want)) return want;
    const std::wstring stem = StemOf(want);
    const std::wstring ext = ExtensionOf(want);
    for (int i = 2; i < 100; i++) {
        wchar_t buf[32];
        swprintf(buf, 32, L" (%d)", i);
        const std::wstring next = stem + buf + ext;
        if (!exists(next)) return next;
    }
    return stem + L" (99)" + ext;
}

// ── 설치 폰트 목록 정리 (순수 함수) ──────────────────────
//   `@` 로 시작하는 이름은 세로쓰기 벌이라 뺀다(같은 글씨체가 두 번 보인다).
inline bool IsVerticalFaceName(const wchar_t* name) {
    return name && name[0] == L'@';
}

// 목록에 넣어도 되는 이름인가 — 비었거나 `@` 로 시작하거나 공백뿐이면 아니다.
inline bool IsUsableFaceName(const wchar_t* name) {
    if (!name || !*name) return false;
    if (IsVerticalFaceName(name)) return false;
    for (const wchar_t* p = name; *p; p++) {
        if (*p != L' ' && *p != L'\t') return true;
    }
    return false;
}

// 한글 이름을 앞에, 그다음 영문 — 같은 무리에서는 코드포인트 순서(가나다/ABC).
inline bool HasHangulW(const std::wstring& s) {
    for (wchar_t c : s) {
        const unsigned u = static_cast<unsigned>(c);
        if ((u >= 0xAC00 && u <= 0xD7A3) || (u >= 0x1100 && u <= 0x11FF) ||
            (u >= 0x3130 && u <= 0x318F)) {
            return true;
        }
    }
    return false;
}

inline bool FaceNameLess(const std::wstring& a, const std::wstring& b) {
    const bool ka = HasHangulW(a);
    const bool kb = HasHangulW(b);
    if (ka != kb) return ka;   // 한글이 먼저
    return a < b;
}

// 새 이름들을 받아 **중복·세로쓰기를 걸러** 목록에 더한다. 더한 개수를 돌려준다.
//   skip 은 이미 목록에 있는 것(내장·사용자 추가 폰트 이름) — 이름 비교는 FaceNameSame.
inline int MergeFaceNames(const std::vector<std::wstring>& found, std::vector<std::wstring>* out,
                          const std::vector<std::wstring>& skip) {
    if (!out) return 0;
    std::vector<std::wstring> all = skip;
    all.insert(all.end(), out->begin(), out->end());
    int added = 0;
    for (const auto& raw : found) {
        // 앞뒤 공백은 GDI 가 붙여 주는 경우가 있다 — 목록에서는 지운다.
        std::wstring name = raw;
        size_t a = 0, b = name.size();
        while (a < b && (name[a] == L' ' || name[a] == L'\t')) a++;
        while (b > a && (name[b - 1] == L' ' || name[b - 1] == L'\t')) b--;
        name = name.substr(a, b - a);
        if (!IsUsableFaceName(name.c_str())) continue;
        bool dup = false;
        for (const auto& s : all) {
            if (FaceNameSameW(s, name)) { dup = true; break; }
        }
        if (dup) continue;
        out->push_back(name);
        all.push_back(name);
        added++;
    }
    return added;
}

}  // namespace fc
