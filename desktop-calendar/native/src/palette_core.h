// 분류 색 팔레트 — Win32 비의존 (v1.0.21 · v1.0.40)
//
//   v1.0.15~20 은 **6색**(blue·green·rose·violet·amber·teal)뿐이라 분류를 늘릴수록 같은 색이
//   겹쳤다. 김진현 님 요청(2026-12-08)으로 **24색**으로 넓혔고(v1.0.21),
//   v1.0.40 에 밝고 화사한 **24색**을 더해 **48색**이 되었다(일정수첩 v1.43 · 일정관리 v1.2.16 과 같은 id·값).
//
//   지켜야 하는 것 — **앞의 24색은 이름도 RGB 도 그대로** 둔다.
//     · 이미 Supabase 에 저장된 `eventCategories[].color` / `todoCategories[].color` 가
//       같은 이름을 쓰므로, 값이 1px 이라도 달라지면 폰·웹과 색이 어긋난다.
//     · 0~5 번은 v1.0.20 의 PaletteFor 값과 **완전히 같다**(단위 테스트가 확인한다).
//
//   v1.0.40 — **직접 고른 `#RRGGBB` 색**도 저장·렌더링한다(일정수첩 v1.43 · 일정관리 v1.2.16 과 같은 규칙).
//     · `IsHexColor` / `NormalizeHexColor`(대문자 #RRGGBB) / `CleanCatColor`(이름 또는 헥스)
//     · `ColorDefFromHex` — 고른 헥스에서 화면 톤(bar·fgLight·fgDark)을 밝기(휘도)로 계산한다.
//         라이트 글자: 흰 배경(#FCFCFD)·옅은 알약 바탕 모두에서 대비 4.6:1 이상이 될 때까지 같은 색조로 어둡게
//         다크 글자  : 어두운 배경(#1A1A20)·어두운 알약 바탕 모두에서 4.6:1 이상이 될 때까지 흰색 쪽으로 밝게
//
//   세 값의 쓰임
//     · bar    : 달력 막대·알약 바탕, 분류 색 점, 색 고르기 동그라미 — 흰 글자가 읽히는 밝기(기존 24색),
//                밝은 24색과 직접 고른 색은 대표색 그대로(막대는 반투명·글자는 barFg 로 그린다)
//     · fgLight: 라이트 카드 위 글자·왼쪽 세로 막대(흰 바탕 대비 4.5:1 이상)
//     · fgDark : 다크 카드 위 글자·왼쪽 세로 막대(어두운 바탕 대비 4.5:1 이상)
#pragma once

#include <cmath>
#include <cstdio>
#include <string>

namespace dc {

struct ColorDef {
    const char* name;
    int bar[3];
    int fgLight[3];
    int fgDark[3];
};

// 48색 — 순서가 곧 팔레트 번호다. 앞 24색은 v1.0.21 값 그대로, 뒤 24색이 v1.0.40 의 밝은 색이다.
inline const ColorDef* ColorDefs() {
    static const ColorDef k[48] = {
        // ── v1.0.15~20 의 6색 — 이름·값 그대로(바꾸면 기존 분류 색이 달라진다) ──
        {"blue", {90, 104, 154}, {86, 104, 170}, {122, 146, 226}},
        {"green", {72, 122, 104}, {56, 120, 96}, {86, 160, 132}},
        {"rose", {154, 74, 96}, {176, 80, 100}, {206, 112, 132}},
        {"violet", {108, 90, 152}, {110, 90, 170}, {146, 124, 214}},
        {"amber", {150, 110, 46}, {176, 120, 36}, {206, 152, 62}},
        {"teal", {44, 108, 120}, {40, 120, 136}, {74, 158, 172}},
        // ── v1.0.21 의 18색 ──
        {"red", {192, 57, 43}, {138, 26, 15}, {252, 93, 76}},
        {"coral", {188, 86, 58}, {135, 51, 28}, {252, 129, 95}},
        {"orange", {172, 96, 25}, {124, 61, 2}, {252, 152, 58}},
        {"yellow", {141, 112, 23}, {102, 78, 4}, {212, 172, 52}},
        {"lime", {99, 124, 31}, {69, 89, 12}, {152, 186, 60}},
        {"mint", {44, 130, 103}, {22, 94, 71}, {79, 195, 159}},
        {"forest", {46, 122, 78}, {25, 88, 51}, {80, 183, 124}},
        {"aqua", {35, 126, 132}, {15, 90, 95}, {67, 190, 198}},
        {"sky", {57, 118, 190}, {27, 77, 137}, {93, 166, 252}},
        {"indigo", {74, 78, 168}, {43, 46, 121}, {139, 144, 255}},
        {"navy", {43, 58, 107}, {24, 36, 77}, {114, 145, 247}},
        {"purple", {122, 74, 168}, {83, 43, 121}, {190, 125, 252}},
        {"plum", {142, 63, 134}, {102, 37, 96}, {213, 106, 202}},
        {"magenta", {168, 58, 153}, {121, 30, 109}, {252, 104, 224}},
        {"pink", {184, 67, 126}, {132, 36, 84}, {252, 108, 181}},
        {"brown", {138, 90, 52}, {99, 60, 28}, {207, 142, 91}},
        {"slate", {90, 102, 122}, {61, 71, 88}, {128, 149, 183}},
        {"gray", {112, 116, 123}, {79, 83, 89}, {150, 160, 178}},
        // ── v1.0.40: 밝고 화사한 24색 (일정수첩 v1.43 · 일정관리 v1.2.16 과 같은 id·값) ──
        {"strawberry", {255, 123, 123}, {161, 78, 78}, {255, 123, 123}},
        {"coralpink", {255, 143, 163}, {153, 86, 98}, {255, 143, 163}},
        {"peach", {255, 176, 124}, {145, 100, 71}, {255, 176, 124}},
        {"tangerine", {255, 159, 69}, {153, 95, 41}, {255, 159, 69}},
        {"apricot", {255, 206, 158}, {131, 106, 81}, {255, 206, 158}},
        {"sunshine", {255, 201, 60}, {131, 103, 31}, {255, 201, 60}},
        {"lemon", {255, 233, 107}, {124, 114, 52}, {255, 233, 107}},
        {"butter", {255, 243, 176}, {118, 113, 82}, {255, 243, 176}},
        {"limegreen", {195, 238, 98}, {95, 116, 48}, {195, 238, 98}},
        {"younggreen", {166, 224, 122}, {90, 121, 66}, {166, 224, 122}},
        {"mintgreen", {111, 227, 168}, {60, 123, 91}, {111, 227, 168}},
        {"seafoam", {123, 227, 207}, {63, 117, 106}, {123, 227, 207}},
        {"aquabright", {95, 224, 232}, {51, 121, 125}, {95, 224, 232}},
        {"iceblue", {155, 232, 247}, {80, 119, 127}, {155, 232, 247}},
        {"skyblue", {99, 184, 255}, {59, 110, 153}, {99, 184, 255}},
        {"babyblue", {163, 210, 255}, {88, 113, 138}, {163, 210, 255}},
        {"periwinkle", {140, 158, 255}, {88, 100, 161}, {140, 158, 255}},
        {"blueberry", {120, 144, 240}, {84, 101, 168}, {129, 152, 241}},
        {"lavender", {185, 166, 255}, {111, 99, 153}, {185, 166, 255}},
        {"lilac", {215, 174, 245}, {122, 99, 139}, {215, 174, 245}},
        {"orchid", {232, 143, 216}, {146, 90, 136}, {232, 143, 216}},
        {"hotpink", {255, 111, 181}, {161, 70, 114}, {255, 111, 181}},
        {"rosepink", {255, 160, 200}, {145, 91, 114}, {255, 160, 200}},
        {"cherrypink", {242, 109, 142}, {161, 72, 94}, {243, 115, 147}},
    };
    return k;
}

constexpr int ColorCountValue = 48;
constexpr int ColorLegacyCountValue = 24;   // v1.0.21 의 기존 24색

inline int ColorCount() { return ColorCountValue; }

// 모르는 이름이면 -1. (부르는 쪽이 기본색으로 떨어뜨린다)
inline int ColorIndexByName(const std::string& name) {
    if (name.empty()) return -1;
    const ColorDef* k = ColorDefs();
    for (int i = 0; i < ColorCountValue; i++) {
        if (name == k[i].name) return i;
    }
    return -1;
}

inline bool IsColorName(const std::string& name) { return ColorIndexByName(name) >= 0; }

inline const char* ColorNameAt(int i) {
    const ColorDef* k = ColorDefs();
    if (i < 0 || i >= ColorCountValue) i = 0;
    return k[i].name;
}

// ── v1.0.40: 직접 고른 #RRGGBB 색 ──────────────────────────────────────
inline int HexDigit(char c) {
    if (c >= '0' && c <= '9') return c - '0';
    if (c >= 'a' && c <= 'f') return c - 'a' + 10;
    if (c >= 'A' && c <= 'F') return c - 'A' + 10;
    return -1;
}

inline bool IsHexColor(const std::string& s) {
    if (s.size() != 7 || s[0] != '#') return false;
    for (int i = 1; i <= 6; i++) {
        if (HexDigit(s[static_cast<size_t>(i)]) < 0) return false;
    }
    return true;
}

// `#RRGGBB` → 대문자 표기. 형식이 틀리면 빈 문자열.
inline std::string NormalizeHexColor(const std::string& raw) {
    std::string v = raw;
    while (!v.empty() && (v.front() == ' ' || v.front() == '\t')) v.erase(v.begin());
    while (!v.empty() && (v.back() == ' ' || v.back() == '\t')) v.pop_back();
    if (!IsHexColor(v)) return "";
    for (size_t i = 1; i < v.size(); i++) {
        char& c = v[i];
        if (c >= 'a' && c <= 'f') c = static_cast<char>(c - 'a' + 'A');
    }
    return v;
}

inline bool ParseHexColor(const std::string& raw, int out[3]) {
    const std::string v = NormalizeHexColor(raw);
    if (v.empty() || !out) return false;
    out[0] = HexDigit(v[1]) * 16 + HexDigit(v[2]);
    out[1] = HexDigit(v[3]) * 16 + HexDigit(v[4]);
    out[2] = HexDigit(v[5]) * 16 + HexDigit(v[6]);
    return true;
}

inline std::string RgbToHex(int r, int g, int b) {
    char buf[8];
    snprintf(buf, sizeof(buf), "#%02X%02X%02X", r & 0xFF, g & 0xFF, b & 0xFF);
    return buf;
}

// 분류 색 토큰 — 프리셋 이름 또는 #RRGGBB.
inline bool IsCatColorToken(const std::string& s) { return IsColorName(s) || IsHexColor(s); }

// 저장할 색 문자열을 다듬는다 — 이름은 그대로, 헥스는 대문자 #RRGGBB. 형식이 틀리면 빈 문자열.
inline std::string CleanCatColor(const std::string& raw) {
    if (IsColorName(raw)) return raw;
    return NormalizeHexColor(raw);
}

inline double ChannelLinear(int c) {
    const double v = static_cast<double>(c) / 255.0;
    return v <= 0.04045 ? v / 12.92 : std::pow((v + 0.055) / 1.055, 2.4);
}

inline double ColorLuminance(const int rgb[3]) {
    return 0.2126 * ChannelLinear(rgb[0]) + 0.7152 * ChannelLinear(rgb[1]) + 0.0722 * ChannelLinear(rgb[2]);
}

inline double ColorContrast(const int a[3], const int b[3]) {
    const double la = ColorLuminance(a);
    const double lb = ColorLuminance(b);
    const double hi = la > lb ? la : lb;
    const double lo = la > lb ? lb : la;
    return (hi + 0.05) / (lo + 0.05);
}

inline int ClampByte(double v) {
    if (v < 0) return 0;
    if (v > 255) return 255;
    return static_cast<int>(std::lround(v));
}

// 고른 헥스에서 화면 톤을 계산한다 — 일정수첩 v1.43 · 일정관리 CategoryColorMath 와 같은 규칙.
inline bool ColorDefFromHex(const std::string& rawHex, ColorDef* out, const char* name = "") {
    int base[3];
    if (!ParseHexColor(rawHex, base) || !out) return false;
    const int whiteBg[3] = {252, 252, 253};
    const int darkBg[3] = {26, 26, 32};
    const double want = 4.6;
    // 라이트 알약 바탕 — 대표색을 흰색 쪽으로 84% 섞는다.
    int lightSoft[3];
    for (int i = 0; i < 3; i++) lightSoft[i] = ClampByte(base[i] * 0.16 + 255.0 * 0.84);
    // 라이트 글자 — 흰 배경·알약 바탕 모두 4.6:1 이상이 될 때까지 같은 색조로 어둡게.
    double f = 1.0;
    int fgLight[3] = {base[0], base[1], base[2]};
    for (int n = 0; n < 120; n++) {
        for (int i = 0; i < 3; i++) fgLight[i] = ClampByte(base[i] * f);
        if (ColorContrast(fgLight, whiteBg) >= want && ColorContrast(fgLight, lightSoft) >= want) break;
        f *= 0.95;
    }
    // 다크 알약 바탕 — 대표색을 어두운 배경 쪽으로 80% 섞는다.
    int darkSoft[3];
    for (int i = 0; i < 3; i++) darkSoft[i] = ClampByte(base[i] * 0.20 + darkBg[i] * 0.80);
    // 다크 글자 — 어두운 배경·알약 바탕 모두 4.6:1 이상이 될 때까지 흰색 쪽으로 밝게.
    int fgDark[3] = {base[0], base[1], base[2]};
    for (int j = 0; j <= 100; j++) {
        const double t = static_cast<double>(j) / 100.0;
        for (int i = 0; i < 3; i++) fgDark[i] = ClampByte(base[i] + (255 - base[i]) * t);
        if (ColorContrast(fgDark, darkBg) >= want && ColorContrast(fgDark, darkSoft) >= want) break;
    }
    out->name = name;
    for (int i = 0; i < 3; i++) {
        out->bar[i] = base[i];
        out->fgLight[i] = fgLight[i];
    }
    // fgDark 는 bar 와 이름이 구조체에 있어 바로 위에서 채운 뒤 복사한다.
    for (int i = 0; i < 3; i++) out->fgDark[i] = fgDark[i];
    return true;
}

}  // namespace dc
