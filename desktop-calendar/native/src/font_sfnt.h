// 글꼴 파일(sfnt — TrueType `.ttf` · OpenType `.otf`)의 머리말·이름(name) 표 읽기
//                                                                   (v1.0.29 신규)
//
//   김진현 님 요청(2026-12-10): "설정에서 **원하는 폰트 파일을 직접 골라** 쓰고 싶다".
//   사용자가 고른 `.ttf` / `.otf` 는 우리가 미리 알 수 없는 파일이라, 그 파일 안의
//   `name` 표를 읽어 **목록에 보일 이름**(한글 이름 우선, 없으면 영문 nameID 1/16)과
//   **스타일**(Regular/Bold …)을 뽑아야 한다. GDI 에 부를 패밀리 이름 후보도 여기서 나온다.
//
//   Win32 와 무관한 순수 C++ 이라 Linux 단위 테스트(tests/test_v129.cpp)가 실제 글꼴
//   파일(native/assets/*.ttf · *.otf)을 그대로 읽어 확인한다.
//
//   sfnt 구조(요약)
//     offset 0 : sfntVersion (0x00010000 TrueType · "OTTO" CFF · "true" · "ttcf")
//     offset 4 : numTables (uint16)
//     offset 12: 표 레코드 numTables 개 — tag(4) checkSum(4) offset(4) length(4)
//     `name` 표: format(2) count(2) stringOffset(2) + count × 12바이트 레코드
//                레코드 = platformID(2) encodingID(2) languageID(2) nameID(2)
//                         length(2) offset(2)  ← 문자열은 name표 시작 + stringOffset + offset
//     문자열 인코딩
//       platform 0(Unicode) · platform 3(Windows) → UTF-16 **big-endian**
//       platform 1(Mac) → 1바이트 로만(ASCII 이름만 들어 있다)
#pragma once

#include <cstring>
#include <string>
#include <vector>

namespace fsfnt {

inline unsigned long Be32(const unsigned char* p) {
    return (static_cast<unsigned long>(p[0]) << 24) | (static_cast<unsigned long>(p[1]) << 16) |
           (static_cast<unsigned long>(p[2]) << 8) | static_cast<unsigned long>(p[3]);
}

inline unsigned Be16(const unsigned char* p) {
    return (static_cast<unsigned>(p[0]) << 8) | static_cast<unsigned>(p[1]);
}

// ── 파일 머리말 + 표 찾기 ───────────────────────────────
struct View {
    const unsigned char* base = nullptr;
    unsigned long size = 0;

    View() = default;
    View(const unsigned char* b, unsigned long s) : base(b), size(s) {}

    bool Ok() const { return base && size >= 12; }

    bool TagIs(const char* tag) const {
        return Ok() && std::memcmp(base, tag, 4) == 0;
    }

    // 표 하나의 (파일 안 위치, 길이). 여러 글꼴 모음(ttcf)은 첫 글꼴만 본다.
    bool Find(const char* tag, unsigned long* off, unsigned long* len) const {
        if (!Ok()) return false;
        long tableDir = 0;
        if (TagIs("ttcf")) {
            // ttcf: tag(4) version(4) numFonts(4) offsetTable[numFonts](4) …
            if (size < 16) return false;
            const unsigned long n = Be32(base + 8);
            if (n == 0 || size < 16 + 4) return false;
            tableDir = static_cast<long>(Be32(base + 12));
            if (tableDir < 0 || static_cast<unsigned long>(tableDir) + 12 > size) return false;
        }
        const unsigned char* dir = base + tableDir;
        if (tableDir + 12 > static_cast<long>(size)) return false;
        const unsigned long n = Be16(dir + 4);
        for (unsigned long i = 0; i < n && i < 1024; i++) {
            const unsigned long rec = static_cast<unsigned long>(tableDir) + 12 + i * 16;
            if (rec + 16 > size) return false;
            if (std::memcmp(base + rec, tag, 4) != 0) continue;
            const unsigned long o = Be32(base + rec + 8);
            const unsigned long l = Be32(base + rec + 12);
            if (o > size || l > size - o) return false;
            if (off) *off = o;
            if (len) *len = l;
            return true;
        }
        return false;
    }

    const wchar_t* Kind() const {
        if (!Ok()) return L"알 수 없음(머리말 없음)";
        if (TagIs("\0\1\0\0")) return L"TrueType(glyf)";
        if (TagIs("OTTO")) return L"OpenType(CFF)";
        if (TagIs("true") || TagIs("typ1")) return L"TrueType";
        if (TagIs("ttcf")) return L"글꼴 모음(ttcf)";
        return L"알 수 없는 형식";
    }

    // GDI 가 글자를 그리려면 글자 모양(glyf+loca 또는 CFF)이 있어야 한다.
    bool HasGlyphData() const {
        unsigned long off = 0, len = 0;
        if (Find("glyf", &off, &len) && Find("loca", &off, &len)) return true;
        return Find("CFF ", &off, &len) || Find("CFF2", &off, &len);
    }

    // "등록할 수 없는 형식"이면 그 이유(문제 없으면 빈 문자열).
    std::wstring Problem() const {
        if (!base || size < 256) return L"파일이 너무 작습니다";
        if (!Ok()) return L"sfnt 머리말을 읽지 못했습니다";
        // 글꼴 파일의 머리말은 아래 넷 중 하나다 — 아니면 글꼴 파일이 아니다.
        if (!TagIs("\0\1\0\0") && !TagIs("OTTO") && !TagIs("true") && !TagIs("typ1") &&
            !TagIs("ttcf")) {
            return L"sfnt 머리말이 아닙니다(글꼴 파일이 아닌 것 같습니다)";
        }
        unsigned long off = 0, len = 0;
        if (!Find("name", &off, &len)) return L"이름(name) 표가 없습니다";
        if (!Find("cmap", &off, &len)) return L"글자표(cmap) 표가 없습니다";
        if (!HasGlyphData()) return L"글자 모양(glyf/CFF) 표가 없습니다";
        return std::wstring();
    }
};

// ── 이름 표 ──────────────────────────────────────────────
//   nameID 1 = 패밀리 이름(GDI 가 아는 이름) · 2 = 스타일(하위 패밀리)
//   nameID 4 = 전체 이름 · 16 = 묶음(Typographic) 패밀리 · 17 = 묶음 스타일
//   OpenType 은 16/17 이 있으면 화면·목록에 그 이름을 쓰는 것이 옳다(1 에는 스타일이 붙는다).
struct Names {
    bool ok = false;                 // 이름 표를 읽었는가
    bool korean = false;             // 한글 이름이 들어 있었는가
    std::vector<std::wstring> id1;   // 패밀리 이름 — 여럿(GDI 는 nameID 1 로 부른다)
    std::vector<std::wstring> id16;  // 묶음 패밀리 이름
    std::vector<std::wstring> id4;   // 전체 이름
    std::vector<std::wstring> id2;   // 스타일
    std::vector<std::wstring> id17;  // 묶음 스타일

    // 목록에 보일 이름 — 한글 우선, nameID 16 → 1 순서(v1.0.29 요청 그대로).
    std::wstring Display() const;
    // 스타일 이름 — nameID 17 → 2.
    std::wstring Style() const;
    // GDI 에 부를 이름 후보 — nameID 1(원래 이름) → 16 → 4, 중복은 뺀다.
    int Candidates(std::wstring out[], int max) const;
    bool Empty() const { return id1.empty() && id16.empty() && id4.empty(); }
};

// 한글 음절·자모가 들어 있는가 — "한글 이름 우선" 판단에 쓴다.
inline bool HasHangul(const std::wstring& s) {
    for (wchar_t c : s) {
        const unsigned u = static_cast<unsigned>(c);
        if ((u >= 0xAC00 && u <= 0xD7A3) || (u >= 0x1100 && u <= 0x11FF) ||
            (u >= 0x3130 && u <= 0x318F)) {
            return true;
        }
    }
    return false;
}

namespace detail {

inline std::wstring DecodeUtf16Be(const unsigned char* p, unsigned len) {
    std::wstring out;
    for (unsigned i = 0; i + 1 < len; i += 2) {
        const unsigned u = (static_cast<unsigned>(p[i]) << 8) | static_cast<unsigned>(p[i + 1]);
        if (u == 0) continue;
        out.push_back(static_cast<wchar_t>(u));
    }
    return out;
}

inline std::wstring DecodeLatin1(const unsigned char* p, unsigned len) {
    std::wstring out;
    for (unsigned i = 0; i < len; i++) {
        if (p[i] == 0) continue;
        out.push_back(static_cast<wchar_t>(p[i]));
    }
    return out;
}

// 이 이름 문자열이 얼마나 좋은가 — 클수록 먼저 쓴다.
inline int Score(bool hangul, unsigned platform, unsigned lang) {
    if (hangul) return 100;
    if (lang == 0x412) return 90;          // 한국어(ko-KR)
    if (platform == 0) return 60;          // Unicode 플랫폼
    if (lang == 0x409) return 50;          // 영어(en-US)
    if (platform == 3) return 40;          // Windows(다른 언어)
    return 30;                             // Mac
}

}  // namespace detail

inline std::wstring TrimName(const std::wstring& s) {
    size_t a = 0, b = s.size();
    while (a < b && (s[a] == L' ' || s[a] == L'\t')) a++;
    while (b > a && (s[b - 1] == L' ' || s[b - 1] == L'\t')) b--;
    return s.substr(a, b - a);
}

inline Names ReadNames(const unsigned char* data, unsigned long size) {
    Names out;
    const View v(data, size);
    unsigned long off = 0, len = 0;
    if (!v.Find("name", &off, &len) || len < 6) return out;
    if (off + len > size) return out;
    const unsigned char* nt = data + off;
    const unsigned count = Be16(nt + 2);
    const unsigned strings = Be16(nt + 4);
    if (count == 0 || count > 4096) return out;

    // 순위를 매겨 담는다 — id 마다 (점수, 문자열) 목록.
    struct Rec {
        int score;
        std::wstring text;
    };
    std::vector<Rec> r1, r16, r4, r2, r17;

    for (unsigned i = 0; i < count; i++) {
        const unsigned long base = 6 + i * 12;
        if (base + 12 > len) break;
        const unsigned platform = Be16(nt + base);
        const unsigned encoding = Be16(nt + base + 2);
        const unsigned lang = Be16(nt + base + 4);
        const unsigned nameId = Be16(nt + base + 6);
        const unsigned slen = Be16(nt + base + 8);
        const unsigned soff = Be16(nt + base + 10);
        if (nameId != 1 && nameId != 2 && nameId != 4 && nameId != 16 && nameId != 17) continue;
        if (slen == 0) continue;
        const unsigned long at = static_cast<unsigned long>(strings) + soff;
        if (at + slen > len) continue;

        std::wstring text;
        if (platform == 0 || platform == 3) {
            if (encoding != 1 && encoding != 10 && platform == 3) continue;   // UCS-2/UTF-16 만
            text = detail::DecodeUtf16Be(nt + at, slen);
        } else if (platform == 1) {
            text = detail::DecodeLatin1(nt + at, slen);
        } else {
            continue;
        }
        text = TrimName(text);
        if (text.empty()) continue;
        const Rec rec{detail::Score(HasHangul(text), platform, lang), text};
        if (HasHangul(text)) out.korean = true;
        switch (nameId) {
            case 1: r1.push_back(rec); break;
            case 2: r2.push_back(rec); break;
            case 4: r4.push_back(rec); break;
            case 16: r16.push_back(rec); break;
            case 17: r17.push_back(rec); break;
            default: break;
        }
    }

    auto sortRanked = [](std::vector<Rec>* list) {
        // 점수가 높은 것부터, 같은 점수면 들어온 순서(파일 순서) 그대로.
        for (size_t i = 1; list && i < list->size(); i++) {
            Rec cur = (*list)[i];
            size_t j = i;
            while (j > 0 && (*list)[j - 1].score < cur.score) {
                (*list)[j] = (*list)[j - 1];
                j--;
            }
            (*list)[j] = cur;
        }
    };
    auto flatten = [](const std::vector<Rec>& list) {
        std::vector<std::wstring> out2;
        for (const auto& r : list) {
            bool dup = false;
            for (const auto& s : out2) {
                if (s == r.text) { dup = true; break; }
            }
            if (!dup) out2.push_back(r.text);
        }
        return out2;
    };
    sortRanked(&r1);
    sortRanked(&r16);
    sortRanked(&r4);
    sortRanked(&r2);
    sortRanked(&r17);
    out.id1 = flatten(r1);
    out.id16 = flatten(r16);
    out.id4 = flatten(r4);
    out.id2 = flatten(r2);
    out.id17 = flatten(r17);
    out.ok = true;
    return out;
}

inline std::wstring Names::Display() const {
    const std::vector<std::wstring>* list = !id16.empty() ? &id16 : &id1;
    if (list->empty()) {
        if (!id4.empty()) return id4.front();
        return std::wstring();
    }
    // 한글 이름이 있으면 그것부터(정렬이 점수 순이라 앞에 온다).
    for (const auto& s : *list) {
        if (HasHangul(s)) return s;
    }
    return list->front();
}

inline std::wstring Names::Style() const {
    if (!id17.empty()) return id17.front();
    if (!id2.empty()) return id2.front();
    return std::wstring();
}

inline int Names::Candidates(std::wstring out[], int max) const {
    if (!out || max <= 0) return 0;
    int n = 0;
    auto add = [&](const std::wstring& s) {
        if (s.empty() || n >= max) return;
        for (int i = 0; i < n; i++) {
            if (out[i] == s) return;
        }
        out[n++] = s;
    };
    for (const auto& s : id1) add(s);    // GDI 는 nameID 1 로 부른다(스타일이 붙은 이름)
    for (const auto& s : id16) add(s);
    for (const auto& s : id4) add(s);
    return n;
}

}  // namespace fsfnt
