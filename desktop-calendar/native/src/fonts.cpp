// 글씨체 — 내장 글꼴 등록 + **사용자 추가 폰트·PC 설치 폰트**까지 다룬다 (v1.0.20 → v1.0.29)
//
//   v1.0.20 요청: "전체 글자체를 둥근 글자체로" → 나눔스퀘어라운드를 실행 파일 리소스에 넣고
//   AddFontMemResourceEx 로 **이 프로세스에서만** 등록했다(사용자 PC 에 글꼴을 설치하지 않는다).
//
//   v1.0.26: 설정에서 글씨체를 고를 수 있게(내장 3종 + 맑은 고딕) + 글씨체마다 막대 높이 보정.
//   v1.0.27: 설정 창에 글씨체가 1개만 보이던 문제 —
//     "A font that is added by AddFontMemResourceEx ... **is not enumerable**"(MS 문서)이라
//     열거로 확인한 것이 원인이었다. → **등록 성공 여부**로 사용 가능을 판단하고, 그릴 이름은
//     후보를 실제로 만들어 GetTextFaceW 로 되물어 정하고(ResolveFace), 'head' 표를 내장 파일과
//     견주어 그 파일이 실제로 선택됐는지 확인한다(FontIdentity).
//
//   v1.0.29 요청(김진현 님, 2026-12-10): 혼합 방식
//     ① 기본 내장은 **나눔스퀘어라운드 · Pretendard · 맑은 고딕** 3종만. 주아는 뺀다
//        (예전 설정의 주아 값은 기본으로 돌린다 — font_core.h NormalizeFace).
//     ② `+ 폰트 추가` — GetOpenFileNameW 로 받은 `.ttf`/`.otf` 를 사용자 데이터 폴더의
//        `fonts/` 에 **복사·보관**하고, name 표에서 표시 이름·스타일을 뽑아(font_sfnt.h)
//        AddFontResourceExW(FR_PRIVATE) 로 등록한다. 목록에서 지울 수도 있다.
//     ③ PC 에 설치된 한글 폰트는 EnumFontFamiliesExW(HANGUL_CHARSET) 로 열거하되 `@`(세로쓰기)와
//        내장·추가 폰트와 겹치는 이름은 뺀다.
//     ④ 어떤 글씨체든 막대 높이·여백은 그 글씨체의 **실제 잉크**에서 거꾸로 잡는다 —
//        내장 3종은 v1.0.25~28 에서 검증한 표(font_core.h), 나머지는 시작할 때 GDI 로 그려
//        잰 값(fc::SetRuntimeInk)을 쓴다.
//
//   · 굵은 벌: 나눔스퀘어라운드는 R/B 가 **다른 패밀리 이름**이라 이름으로, Pretendard·맑은 고딕은
//     한 패밀리 안의 두 굵기라 lfWeight 로 고른다. 사용자 추가·PC 설치 폰트는 한 벌만 받으므로
//     **보통 굵기로만** 그린다(작은 글씨에서 가짜 굵게가 뭉개지지 않게).
//   · 등록에 실패하거나 쓸 수 없는 글씨체를 고르면 **나눔스퀘어라운드 → 맑은 고딕** 순으로
//     조용히 되돌아간다(화면이 깨지지 않는다). 무엇으로 그렸는지는 로그에 남는다.
#include "app.h"

#include <algorithm>
#include <cstring>
#include <cwchar>
#include <string>
#include <vector>

#include "font_core.h"
#include "font_sfnt.h"
#include "resource.h"

namespace {

// ── 글씨체 하나의 벌(보통/굵게) ──────────────────────────
struct FaceSlot {
    bool ready = false;                 // 이 벌로 그릴 수 있다
    bool registered = false;            // 등록(리소스·파일) 성공 — 맑은 고딕은 시스템 글꼴이라 다르다
    bool byFile = false;               // 디스크 파일에서 등록했다(RemoveFontResourceExW 로 뺀다)
    unsigned long bytes = 0;
    std::wstring filePath;              // byFile 일 때 그 파일
    unsigned long size = 0;
    const unsigned char* data = nullptr;    // 정체 확인용 바이트(내장=g_keepAlive, 파일=읽은 사본)
    std::wstring family;                // GDI 가 실제로 받아들이는 패밀리 이름
    std::vector<std::wstring> candidates;   // 시도할 이름(앞이 기본)
    int nameIndex = -1;                 // 후보 중 몇 번째가 먹혔는가
};

// ── 글씨체 하나 ──────────────────────────────────────────
struct FaceEntry {
    int id = fc::kFaceRound;
    int kind = fc::kKindBuiltin;
    bool systemFamily = false;   // Windows 에 설치된 글꼴(맑은 고딕처럼 내장하지 않고 시스템 것을 쓴다)
    std::wstring name;      // 사람이 읽는 이름(글꼴 파일의 이름 그대로)
    std::wstring label;     // 설정 목록에 보이는 이름("추가 — 내폰트")
    std::wstring key;       // 설정 키(custom:파일 / sys:이름 / round …)
    std::wstring source;    // 파일 경로(추가) 또는 패밀리 이름(설치) — 같은 글씨체인지 볼 때
    FaceSlot slot[2];       // 0 = 보통 · 1 = 굵게
    bool hasBold = true;    // 굵은 벌이 따로 있는가
    bool boldByWeight = true;   // 굵기를 lfWeight 로 고르는가(아니면 굵은 이름)
    bool embedded = false;  // 실행 파일에 넣은 글꼴
    bool measured = false;  // 잉크를 쟀는가
    unsigned char ink[fc::kInkSlots] = {};

    bool Ready() const { return slot[0].ready; }
};

std::vector<FaceEntry> g_entries;
// AddFontMemResourceEx 는 내부에 복사하지만 문서가 보장하지 않는 구현도 있고,
//   정체 확인(FontIdentity)이 이 바이트로 견주므로 프로그램이 끝날 때까지 들고 있는다.
std::vector<std::vector<unsigned char>> g_keepAlive;
bool g_tried = false;
int g_current = fc::kFaceRound;

FaceEntry* EntryOf(int id) {
    for (auto& e : g_entries) {
        if (e.id == id) return &e;
    }
    return nullptr;
}

const FaceEntry* EntryOfConst(int id) { return EntryOf(id); }

// ── 글꼴 만들기·이름 되묻기 ──────────────────────────────
HFONT MakeProbeFont(const wchar_t* family, int weight) {
    if (!family || !*family) return nullptr;
    LOGFONTW lf = {};
    lf.lfHeight = -20;
    lf.lfWeight = weight;
    lf.lfCharSet = DEFAULT_CHARSET;
    lf.lfOutPrecision = OUT_DEFAULT_PRECIS;
    lf.lfClipPrecision = CLIP_DEFAULT_PRECIS;
    lf.lfQuality = ANTIALIASED_QUALITY;
    lf.lfPitchAndFamily = DEFAULT_PITCH | FF_DONTCARE;
    wcsncpy(lf.lfFaceName, family, LF_FACESIZE - 1);
    lf.lfFaceName[LF_FACESIZE - 1] = 0;
    return CreateFontIndirectW(&lf);
}

std::wstring SelectedFaceName(HFONT font) {
    std::wstring name;
    if (!font) return name;
    HDC dc = CreateCompatibleDC(nullptr);
    if (!dc) return name;
    HGDIOBJ old = SelectObject(dc, font);
    wchar_t buf[LF_FACESIZE * 2] = {};
    if (GetTextFaceW(dc, static_cast<int>(sizeof(buf) / sizeof(buf[0])), buf) > 0) {
        name.assign(buf);
    }
    if (old && old != HGDI_ERROR) SelectObject(dc, old);
    DeleteDC(dc);
    return name;
}

// 그 글씨체를 GDI 가 실제로 그릴 수 있는 **이름**을 찾는다.
//   후보를 차례로 만들어 글꼴을 고르고 GetTextFaceW 로 되물어, 부른 이름(또는 같은 글씨체의
//   다른 후보 이름)이 그대로 돌아오면 그 이름이 GDI 가 아는 이름이다. 다르게 돌아오면 GDI 가
//   조용히 **다른 글꼴로 대신 그린 것**이다.
//   돌려주는 값: 먹힌 후보 번호(0 = 기본 이름) · -1 = 모든 후보 실패.
int ResolveFaceNames(const std::vector<std::wstring>& candidates, int weight, std::wstring* got,
                     std::wstring* saw) {
    std::wstring last;
    for (size_t i = 0; i < candidates.size(); i++) {
        HFONT f = MakeProbeFont(candidates[i].c_str(), weight);
        if (!f) continue;
        const std::wstring name = SelectedFaceName(f);
        DeleteObject(f);
        if (name.empty()) continue;
        last = name;
        bool ok = fc::FaceNameSameW(name, candidates[i]);
        for (size_t j = 0; !ok && j < candidates.size(); j++) {
            ok = fc::FaceNameSameW(name, candidates[j]);
        }
        if (ok) {
            if (got) *got = name;
            if (saw) *saw = name;
            return static_cast<int>(i);
        }
    }
    if (saw) *saw = last;
    return -1;
}

// GDI 가 고른 글꼴이 **우리가 넣은 그 파일**인가 — 'head' 표(54바이트)를 파일과 견준다.
//   head 표에는 파일마다 다른 checkSumAdjustment 가 들어 있어 바꿔치기를 잡아낸다.
//   1 = 같은 파일 · 0 = 확인할 수 없음(이 GDI 가 표를 안 준다) · -1 = 다른 글꼴
int FontIdentity(const FaceSlot& slot, HFONT font) {
    if (!slot.data || slot.size < 12 || !font) return 0;
    const fsfnt::View v(slot.data, slot.size);
    unsigned long off = 0, len = 0;
    if (!v.Find("head", &off, &len) || len < 54) return 0;
    HDC dc = CreateCompatibleDC(nullptr);
    if (!dc) return 0;
    HGDIOBJ old = SelectObject(dc, font);
    unsigned char buf[54] = {};
    const DWORD gotBytes = GetFontData(dc, 0x68656164UL /* 'head' */, 0, buf, 54);
    if (old && old != HGDI_ERROR) SelectObject(dc, old);
    DeleteDC(dc);
    if (gotBytes == GDI_ERROR || gotBytes != 54) return 0;
    return std::memcmp(buf, slot.data + off, 54) == 0 ? 1 : -1;
}

// 시스템에 그 이름의 글꼴이 있는가 — **시스템 글꼴에만** 쓰는 보조 확인.
//   (AddFontMemResourceEx 로 넣은 글꼴은 열거되지 않으므로 내장 글꼴에 쓰면 안 된다.)
bool SystemFamilyListed(const wchar_t* family) {
    if (!family || !*family) return false;
    LOGFONTW lf = {};
    lf.lfCharSet = DEFAULT_CHARSET;
    wcsncpy(lf.lfFaceName, family, LF_FACESIZE - 1);
    struct Ctx {
        const wchar_t* want;
        bool found;
    } ctx{family, false};
    HDC dc = GetDC(nullptr);
    if (!dc) return false;
    EnumFontFamiliesExW(
        dc, &lf,
        [](const LOGFONTW* found, const TEXTMETRICW*, DWORD, LPARAM param) -> int {
            Ctx* c = reinterpret_cast<Ctx*>(param);
            if (found && fc::FaceNameSame(found->lfFaceName, c->want)) {
                c->found = true;
                return 0;
            }
            return 1;
        },
        reinterpret_cast<LPARAM>(&ctx), 0);
    ReleaseDC(nullptr, dc);
    return ctx.found;
}

// ── 잉크 높이 재기 (v1.0.29) ─────────────────────────────
//   일정 제목에 실제로 들어오는 글자 — 받침·겹받침·ㅜ·ㅠ·ㅁ·ㅇ, 숫자, 기호.
//   (native/tools/gen_font_ink.py 와 같은 표본. 이모지는 GDI 가 두 칸으로 그려 넣지 않는다.)
const wchar_t* kInkSample =
    L"경형인의초원판입고휴무월급자기치과예약김장담그기정기점검회의"
    L"뷁흙뚫꿿닮쌌없앉젊핥몫뷔쉬위유규뉴듀류튜표효묘요용옹왕왜외웨"
    L"가나다라마바사아자차카타파하거너더러머버서어저처커터퍼허"
    L"0123456789년월일시분~-·:,.()[]{}<>+★♥☆※→←↑↓％%";

// 그 글씨체로 표본 글자를 **실제로 그려** 잉크가 차지하는 줄 수를 잰다.
//   0 = 잴 수 없음(그 글씨체가 GDI 에서 안 나온다).
int MeasureInkRowsAtPx(const std::wstring& family, int px) {
    if (family.empty() || px <= 0) return 0;
    LOGFONTW lf = {};
    lf.lfHeight = -px;
    lf.lfWeight = FW_NORMAL;
    lf.lfQuality = ANTIALIASED_QUALITY;
    lf.lfCharSet = DEFAULT_CHARSET;
    lf.lfPitchAndFamily = DEFAULT_PITCH | FF_DONTCARE;
    wcsncpy(lf.lfFaceName, family.c_str(), LF_FACESIZE - 1);
    lf.lfFaceName[LF_FACESIZE - 1] = 0;
    HFONT font = CreateFontIndirectW(&lf);
    if (!font) return 0;

    HDC screen = GetDC(nullptr);
    if (!screen) {
        DeleteObject(font);
        return 0;
    }
    HDC dc = CreateCompatibleDC(screen);
    ReleaseDC(nullptr, screen);
    if (!dc) {
        DeleteObject(font);
        return 0;
    }
    HGDIOBJ oldFont = SelectObject(dc, font);
    SIZE sz = {};
    GetTextExtentPoint32W(dc, kInkSample, static_cast<int>(wcslen(kInkSample)), &sz);

    const int pad = px * 2 + 4;
    const int w = std::max(16, static_cast<int>(sz.cx) + pad * 2);
    const int h = px * 4;
    BITMAPINFO bi = {};
    bi.bmiHeader.biSize = sizeof(BITMAPINFOHEADER);
    bi.bmiHeader.biWidth = w;
    bi.bmiHeader.biHeight = -h;   // 위 → 아래
    bi.bmiHeader.biPlanes = 1;
    bi.bmiHeader.biBitCount = 32;
    bi.bmiHeader.biCompression = BI_RGB;
    void* bits = nullptr;
    HBITMAP bmp = CreateDIBSection(dc, &bi, DIB_RGB_COLORS, &bits, nullptr, 0);
    if (!bmp || !bits) {
        if (bmp) DeleteObject(bmp);
        SelectObject(dc, oldFont);
        DeleteObject(font);
        DeleteDC(dc);
        return 0;
    }
    HGDIOBJ oldBmp = SelectObject(dc, bmp);
    // 바탕을 검정으로 채우고 흰 글자를 찍는다 — 잉크가 있는 줄만 밝다.
    RECT all = {0, 0, w, h};
    HBRUSH black = static_cast<HBRUSH>(GetStockObject(BLACK_BRUSH));
    FillRect(dc, &all, black);
    SetBkMode(dc, TRANSPARENT);
    SetTextColor(dc, RGB(255, 255, 255));
    TextOutW(dc, pad, px, kInkSample, static_cast<int>(wcslen(kInkSample)));
    GdiFlush();

    const unsigned char* p = static_cast<const unsigned char*>(bits);
    int top = -1, bottom = -1;
    for (int y = 0; y < h; y++) {
        const unsigned char* row = p + static_cast<size_t>(y) * w * 4;
        bool ink = false;
        for (int x = 0; x < w; x++) {
            const unsigned char b = row[x * 4 + 0], g = row[x * 4 + 1], r = row[x * 4 + 2];
            if (r > 8 || g > 8 || b > 8) {
                ink = true;
                break;
            }
        }
        if (ink) {
            if (top < 0) top = y;
            bottom = y;
        }
    }

    SelectObject(dc, oldBmp);
    SelectObject(dc, oldFont);
    DeleteObject(bmp);
    DeleteObject(font);
    DeleteDC(dc);
    if (top < 0 || bottom < top) return 0;
    return bottom - top + 1;   // 실제로 칠해진 줄 수
}

// 글씨체 하나의 잉크 표(px 8~48)를 재어 둔다 — 재지 못한 크기는 `px + 2`(넉넉한 쪽).
bool MeasureInk(FaceEntry* e) {
    if (!e || !e->Ready() || e->slot[0].family.empty()) return false;
    int failed = 0;
    for (int px = fc::kInkMinPx; px <= fc::kInkMaxPx; px++) {
        const int ink = MeasureInkRowsAtPx(e->slot[0].family, px);
        if (ink <= 0) {
            e->ink[px - fc::kInkMinPx] = static_cast<unsigned char>(std::min(255, px + 2));
            failed++;
            continue;
        }
        // 반올림으로 한 줄이 모자라지 않게 +1줄 안전 여백(내장 표와 같은 규칙).
        const int rows = std::min(255, ink + 1);
        e->ink[px - fc::kInkMinPx] = static_cast<unsigned char>(rows);
    }
    e->measured = failed < fc::kInkSlots;   // 하나라도 쟀으면 쓴다
    return e->measured;
}

// 잰 값을 런타임 표에 넣는다 — 내장 3종은 v1.0.25~28 에서 검증한 표를 그대로 쓴다(회귀 없음).
void ApplyRuntimeInk() {
    for (auto& e : g_entries) {
        const int at = fc::RuntimeIndex(e.id);
        if (at < 0) continue;
        if (e.measured) {
            fc::SetRuntimeInk(e.id, e.ink, fc::kInkSlots);
        } else {
            fc::ClearRuntimeInk(e.id);
        }
    }
}

// 새 id 를 매기고(추가·설치 폰트만 번호가 바뀐다) 런타임 잉크 표를 다시 채운다.
void AssignIds() {
    int custom = 0, system = 0;
    for (auto& e : g_entries) {
        if (e.kind == fc::kKindCustom) {
            e.id = fc::kFaceCustomBase + custom++;
        } else if (e.kind == fc::kKindSystem) {
            e.id = fc::kFaceSystemBase + system++;
        }
    }
    ApplyRuntimeInk();
}

// ── 등록 ────────────────────────────────────────────────
bool RegisterResourceBytes(int resId, const wchar_t* what, FaceSlot* out) {
    HRSRC res = FindResourceW(g_app.inst, MAKEINTRESOURCEW(resId), MAKEINTRESOURCEW(10));   // RT_RCDATA
    if (!res) {
        LogLine(L"글꼴 등록 실패(%s · 리소스 %d): 실행 파일에 그 리소스가 없습니다(오류 %lu)", what,
                resId, static_cast<unsigned long>(GetLastError()));
        return false;
    }
    const DWORD size = SizeofResource(g_app.inst, res);
    HGLOBAL mem = LoadResource(g_app.inst, res);
    const void* data = mem ? LockResource(mem) : nullptr;
    if (!data || size < 1024) {
        LogLine(L"글꼴 등록 실패(%s · 리소스 %d · %lu바이트): 리소스를 읽지 못했습니다(오류 %lu)", what,
                resId, static_cast<unsigned long>(size), static_cast<unsigned long>(GetLastError()));
        return false;
    }
    g_keepAlive.emplace_back();
    {
        const unsigned char* p = static_cast<const unsigned char*>(data);
        g_keepAlive.back().assign(p, p + size);
    }
    const unsigned char* bytes = g_keepAlive.back().data();
    const fsfnt::View view(bytes, size);
    const std::wstring problem = view.Problem();
    if (!problem.empty()) {
        LogLine(L"글꼴 등록 실패(%s · 리소스 %d · %lu바이트 · 형식 %s): %s", what, resId,
                static_cast<unsigned long>(size), view.Kind(), problem.c_str());
        return false;
    }
    DWORD count = 0;
    SetLastError(0);
    HANDLE h = AddFontMemResourceEx(g_keepAlive.back().data(), size, nullptr, &count);
    if (!h || count == 0) {
        LogLine(L"글꼴 등록 실패(%s · 리소스 %d · %lu바이트 · 형식 %s): AddFontMemResourceEx 가 "
                L"받지 않았습니다(오류 %lu — 이 함수는 확장 오류 정보를 주지 않습니다)",
                what, resId, static_cast<unsigned long>(size), view.Kind(),
                static_cast<unsigned long>(GetLastError()));
        return false;
    }
    out->registered = true;
    out->byFile = false;
    out->bytes = static_cast<unsigned long>(size);
    out->data = bytes;
    out->size = static_cast<unsigned long>(size);
    LogLine(L"글꼴 등록: %s (리소스 %d · %lu바이트 · 형식 %s · 글꼴 %lu개)", what, resId,
            static_cast<unsigned long>(size), view.Kind(), static_cast<unsigned long>(count));
    return true;
}

// 디스크의 글꼴 파일을 **이 프로세스에서만** 쓴다(FR_PRIVATE — 사용자 PC 에 설치하지 않는다).
//   v1.0.29 — `+ 폰트 추가` 로 고른 파일. 파일을 지우면 다음 시작 때 목록에서 빠진다.
bool RegisterFontFile(const std::wstring& path, const wchar_t* what, FaceSlot* out,
                      std::wstring* error) {
    std::vector<unsigned char> bytes;
    if (!ReadAllBytes(path, &bytes) || bytes.size() < 1024) {
        if (error) *error = L"글꼴 파일을 읽지 못했습니다: " + path;
        LogLine(L"글꼴 등록 실패(%s): 파일을 읽지 못했습니다 — %s", what, path.c_str());
        return false;
    }
    const fsfnt::View view(bytes.data(), static_cast<unsigned long>(bytes.size()));
    const std::wstring problem = view.Problem();
    if (!problem.empty()) {
        if (error) *error = L"이 파일은 글꼴로 쓸 수 없습니다 — " + problem;
        LogLine(L"글꼴 등록 실패(%s · %lu바이트 · 형식 %s): %s", what,
                static_cast<unsigned long>(bytes.size()), view.Kind(), problem.c_str());
        return false;
    }
    g_keepAlive.push_back(std::move(bytes));   // 정체 확인용 사본
    const unsigned char* data = g_keepAlive.back().data();
    const unsigned long size = static_cast<unsigned long>(g_keepAlive.back().size());

    SetLastError(0);
    const int added = AddFontResourceExW(path.c_str(), FR_PRIVATE, 0);
    if (added == 0) {
        if (error) *error = L"Windows 가 이 글꼴 파일을 받지 않았습니다: " + fc::FileNameOf(path);
        LogLine(L"글꼴 등록 실패(%s · %lu바이트 · 형식 %s): AddFontResourceExW 가 0을 돌려줬습니다"
                L"(오류 %lu)", what, size, view.Kind(), static_cast<unsigned long>(GetLastError()));
        return false;
    }
    out->registered = true;
    out->byFile = true;
    out->filePath = path;
    out->bytes = size;
    out->data = data;
    out->size = size;
    LogLine(L"글꼴 등록: %s (%s · %lu바이트 · 형식 %s · 글꼴 %d개 · 이 프로세스에서만)", what,
            path.c_str(), size, view.Kind(), added);
    return true;
}

// 등록한 벌의 **그릴 이름**을 정하고, 그 이름으로 만든 글꼴이 실제로 그 파일인지 확인한다.
void ResolveSlot(FaceEntry& e, int b) {
    FaceSlot& slot = e.slot[b];
    if (!slot.registered && !e.systemFamily && e.kind != fc::kKindSystem) {
        slot.ready = false;
        return;
    }
    const int weight = FW_NORMAL;
    std::wstring saw;
    const int idx = ResolveFaceNames(slot.candidates, weight, &slot.family, &saw);
    slot.nameIndex = idx;
    if (idx < 0) {
        if (!slot.candidates.empty()) slot.family = slot.candidates.front();
        if (e.systemFamily || e.kind == fc::kKindSystem) {
            slot.ready = !slot.family.empty() && SystemFamilyListed(slot.family.c_str());
        } else {
            // 등록은 됐는데 GDI 가 어떤 이름으로도 받아 주지 않는 경우(아주 드문 GDI).
            //   이름을 기본값으로 두고 계속 쓴다 — 등록 자체는 성공했으므로 목록에서 빼지 않는다.
            slot.ready = slot.registered;
        }
        LogLine(L"글씨체 '%s'%s: 이름을 확인하지 못했습니다(마지막으로 GDI 가 말한 이름 '%s') — "
                L"기본 이름 '%s' 로 %s",
                e.name.c_str(), b ? L"(굵게)" : L"", saw.c_str(), slot.family.c_str(),
                slot.ready ? L"그립니다" : L"쓸 수 없습니다");
        return;
    }
    slot.ready = true;
    if (idx > 0) {
        LogLine(L"글씨체 '%s'%s: 기본 이름 '%s' 대신 '%s' 로 그립니다(GDI 가 이 이름으로 받습니다)",
                e.name.c_str(), b ? L"(굵게)" : L"", slot.candidates.front().c_str(),
                slot.family.c_str());
    }
    if (e.kind == fc::kKindSystem) return;   // 시스템 글꼴은 파일 대조를 하지 않는다
    HFONT probe = MakeProbeFont(slot.family.c_str(), weight);
    const int ident = FontIdentity(slot, probe);
    if (probe) DeleteObject(probe);
    if (ident == 1) {
        LogLine(L"글씨체 '%s'%s: 넣은 그 글꼴 파일이 선택됩니다(이름 '%s')", e.name.c_str(),
                b ? L"(굵게)" : L"", slot.family.c_str());
    } else if (ident == -1) {
        LogLine(L"글씨체 '%s'%s: 이름은 맞는데 **다른 글꼴 파일**이 선택됩니다 — 화면 글씨가 "
                L"넣은 글꼴과 다를 수 있습니다", e.name.c_str(), b ? L"(굵게)" : L"");
    } else {
        LogLine(L"글씨체 '%s'%s: 이름 '%s' 확인(파일 대조는 이 GDI 가 지원하지 않습니다)",
                e.name.c_str(), b ? L"(굵게)" : L"", slot.family.c_str());
    }
}

// ── 목록 만들기 ─────────────────────────────────────────
void AddBuiltinEntry(int id, const wchar_t* name, const wchar_t* label, bool hasBold,
                     bool boldByWeight, bool embedded, bool systemFamily) {
    FaceEntry e;
    e.id = id;
    e.kind = fc::kKindBuiltin;
    e.systemFamily = systemFamily;
    e.name = name;
    e.label = label;
    e.key = fc::FaceKey(id);
    e.hasBold = hasBold;
    e.boldByWeight = boldByWeight;
    e.embedded = embedded;
    e.source = name;
    for (int b = 0; b < 2; b++) {
        const wchar_t* cand[8] = {};
        const int n = fc::FaceNameCandidates(id, b == 1, cand, 8);
        for (int i = 0; i < n; i++) e.slot[b].candidates.push_back(cand[i]);
    }
    g_entries.push_back(e);
}

// 내장 3종 등록 — 나눔스퀘어라운드(R/B) · Pretendard(R/B) · 맑은 고딕(시스템).
void LoadBuiltins() {
    AddBuiltinEntry(fc::kFaceRound, L"나눔스퀘어라운드", L"기본 — 나눔스퀘어라운드", true, false, true,
                    false);
    AddBuiltinEntry(fc::kFacePretendard, L"Pretendard", L"깔끔 — Pretendard", true, true, true, false);
    AddBuiltinEntry(fc::kFaceMalgun, L"맑은 고딕", L"시스템 — 맑은 고딕", true, true, false, true);

    FaceEntry* round = EntryOf(fc::kFaceRound);
    FaceEntry* preten = EntryOf(fc::kFacePretendard);
    FaceEntry* malgun = EntryOf(fc::kFaceMalgun);
    if (round) {
        RegisterResourceBytes(IDR_FONT_ROUND_R, L"NanumSquareRound Regular", &round->slot[0]);
        RegisterResourceBytes(IDR_FONT_ROUND_B, L"NanumSquareRound Bold", &round->slot[1]);
    }
    if (preten) {
        // Pretendard 는 한 패밀리 안의 Regular/Bold — 두 파일을 등록하고 굵기로 고른다.
        RegisterResourceBytes(IDR_FONT_PRETENDARD_R, L"Pretendard Regular", &preten->slot[0]);
        RegisterResourceBytes(IDR_FONT_PRETENDARD_B, L"Pretendard Bold", &preten->slot[1]);
        // 굵은 벌도 같은 패밀리 이름을 부른다.
        preten->slot[1].candidates = preten->slot[0].candidates;
    }
    if (malgun) {
        // 맑은 고딕은 내장하지 않는다 — 이름을 만들어 보고 안 되면 시스템 열거로 한 번 더 확인한다.
        malgun->slot[0].registered = false;
        malgun->slot[1] = malgun->slot[0];
    }
}

// 사용자가 넣은 폰트 파일들 — `fonts/` 안의 `.ttf`·`.otf` (이름 순서).
void LoadCustomFonts() {
    const std::wstring dir = CustomFontsDir();
    std::vector<std::wstring> files;
    WIN32_FIND_DATAW fd = {};
    HANDLE find = FindFirstFileW(JoinPath(dir, L"*").c_str(), &fd);
    if (find != INVALID_HANDLE_VALUE) {
        do {
            if (fd.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) continue;
            const std::wstring name = fd.cFileName;
            if (!fc::IsFontFileExtension(name)) continue;
            files.push_back(name);
        } while (FindNextFileW(find, &fd));
        FindClose(find);
    }
    std::sort(files.begin(), files.end(), fc::FaceNameLess);
    if (!files.empty()) LogLine(L"사용자 추가 폰트 폴더: %s (파일 %d개)", dir.c_str(), (int)files.size());

    for (const auto& fileName : files) {
        const std::wstring path = JoinPath(dir, fileName);
        std::vector<unsigned char> bytes;
        std::wstring label = fc::StemOf(fileName);
        fsfnt::Names names;
        if (ReadAllBytes(path, &bytes) && bytes.size() >= 1024) {
            names = fsfnt::ReadNames(bytes.data(), static_cast<unsigned long>(bytes.size()));
            const std::wstring shown = names.Display();
            if (!shown.empty()) label = shown;
        }
        FaceEntry e;
        e.kind = fc::kKindCustom;
        e.name = label;
        e.label = std::wstring(L"추가 — ") + label;
        e.key = fc::FaceKeyCustom(fileName);
        e.source = path;
        e.hasBold = false;         // 파일 한 벌만 받는다
        e.boldByWeight = false;
        e.embedded = false;
        // 이름 후보 — 그 파일의 name 표에서 뽑은 것을 쓴다(없으면 파일 이름).
        std::wstring cand[12] = {};
        const int n = names.Candidates(cand, 12);
        for (int i = 0; i < n; i++) e.slot[0].candidates.push_back(cand[i]);
        if (e.slot[0].candidates.empty()) e.slot[0].candidates.push_back(label);
        std::wstring err;
        if (!RegisterFontFile(path, label.c_str(), &e.slot[0], &err)) {
            LogLine(L"사용자 추가 폰트를 건너뜁니다: %s", err.c_str());
            continue;
        }
        e.slot[1] = e.slot[0];      // 굵은 벌은 같은 파일·같은 이름(가짜 굵게를 쓰지 않는다)
        ResolveSlot(e, 0);
        e.slot[1].family = e.slot[0].family;
        e.slot[1].ready = e.slot[0].ready;
        if (!e.Ready()) {
            LogLine(L"사용자 추가 폰트를 쓸 수 없습니다: %s", path.c_str());
            continue;
        }
        if (MeasureInk(&e)) {
            LogLine(L"사용자 추가 폰트 '%s': 잉크 10px %d줄 · 11px %d줄(실제로 그려 잼)",
                    e.name.c_str(), (int)e.ink[10 - fc::kInkMinPx], (int)e.ink[11 - fc::kInkMinPx]);
        }
        g_entries.push_back(e);
    }
}

// PC 에 설치된 **한글 글꼴**을 열거한다.
std::vector<std::wstring> EnumHangulFamilies() {
    std::vector<std::wstring> out;
    LOGFONTW lf = {};
    lf.lfCharSet = HANGUL_CHARSET;
    lf.lfFaceName[0] = 0;
    HDC dc = GetDC(nullptr);
    if (!dc) return out;
    EnumFontFamiliesExW(
        dc, &lf,
        [](const LOGFONTW* found, const TEXTMETRICW*, DWORD, LPARAM param) -> int {
            auto* list = reinterpret_cast<std::vector<std::wstring>*>(param);
            if (found && fc::IsUsableFaceName(found->lfFaceName)) {
                list->push_back(found->lfFaceName);
            }
            return 1;
        },
        reinterpret_cast<LPARAM>(&out), 0);
    ReleaseDC(nullptr, dc);
    return out;
}

void LoadSystemFonts() {
    const std::vector<std::wstring> found = EnumHangulFamilies();
    // 내장·추가 폰트와 이름이 겹치면 뺀다(같은 글씨체가 두 번 보이지 않게).
    std::vector<std::wstring> skip;
    for (const auto& e : g_entries) {
        skip.push_back(e.name);
        for (const auto& c : e.slot[0].candidates) skip.push_back(c);
    }
    std::vector<std::wstring> merged;
    fc::MergeFaceNames(found, &merged, skip);
    std::sort(merged.begin(), merged.end(), fc::FaceNameLess);
    if (static_cast<int>(merged.size()) > fc::kFaceMaxSystem) {
        merged.resize(fc::kFaceMaxSystem);
    }
    for (const auto& family : merged) {
        FaceEntry e;
        e.kind = fc::kKindSystem;
        e.name = family;
        e.label = std::wstring(L"설치 — ") + family;
        e.key = fc::FaceKeySystem(family);
        e.source = family;
        e.hasBold = false;      // 굵은 벌이 있는지 파일을 들고 있지 않아 알 수 없다
        e.boldByWeight = false;
        e.embedded = false;
        e.slot[0].candidates.push_back(family);
        e.slot[1].candidates = e.slot[0].candidates;
        g_entries.push_back(e);
    }
    LogLine(L"PC 설치 한글 글꼴: 열거 %d개 중 목록 %d개(@세로쓰기·내장과 겹침·이름없음 제외)",
            (int)found.size(), (int)merged.size());
}

// 목록을 다 만든 뒤: 이름 정하기 → 잉크 재기(내장은 표 그대로) → id 매기기.
void ResolveAll() {
    for (auto& e : g_entries) {
        if (e.kind == fc::kKindBuiltin) {
            ResolveSlot(e, 0);
            if (e.hasBold && (e.slot[1].registered || e.slot[1].ready || e.boldByWeight)) {
                ResolveSlot(e, 1);
            }
            if (!e.hasBold || (!e.slot[1].ready && !e.slot[1].registered)) {
                e.slot[1].family = e.slot[0].family;
                e.slot[1].ready = e.slot[0].ready;
            }
            if (e.slot[1].family.empty()) e.slot[1].family = e.slot[0].family;
            e.slot[0].ready = e.slot[0].ready || e.slot[0].registered;
            // 내장 폰트도 실제로 재어 본다 — 표와 크게 다르면 로그로 알린다(표는 그대로 쓴다).
            if (e.Ready() && MeasureInk(&e)) {
                LogLine(L"글씨체 '%s' 잉크 확인: 10px %d줄 · 11px %d줄 (표 %d · %d)",
                        e.name.c_str(), (int)e.ink[10 - fc::kInkMinPx],
                        (int)e.ink[11 - fc::kInkMinPx], fc::InkRows(e.id, 10), fc::InkRows(e.id, 11));
            }
        } else if (e.kind != fc::kKindBuiltin) {
            // 사용자 추가·설치 폰트 — **이름만 정해 둔다**. 잉크는 그 글씨체를 고를 때 잰다
            //   (설치 폰트가 수십 개일 수 있어 시작할 때 모두 재면 부팅이 느려진다).
            ResolveSlot(e, 0);
            e.slot[1] = e.slot[0];
            e.slot[1].family = e.slot[0].family;
            if (e.Ready()) {
                LogLine(L"글씨체 '%s' 사용 가능(이름 '%s' · 잉크는 고를 때 잼)", e.name.c_str(),
                        e.slot[0].family.c_str());
            } else {
                LogLine(L"글씨체 '%s': 이 PC 에서 그릴 수 없습니다(이름 후보 %d개 모두 실패)",
                        e.name.c_str(), (int)e.slot[0].candidates.size());
            }
        }
    }
    AssignIds();
    // 사용자 추가·설치 폰트의 런타임 잉크 표를 새 번호로 다시 넣는다(id 가 바뀌었을 수 있다).
    ApplyRuntimeInk();
}

// 네 글씨체 이상이 실제로 **서로 다른 글꼴**로 그려지는지 — 같은 글자를 재어 폭을 견준다.
//   (GDI 가 대신 그리면 두 글씨체의 폭이 똑같아진다.) 글씨체가 수십 개라 **앞의 몇 개만** 본다.
void LogFaceWidths() {
    const wchar_t* sample = L"가나다라마바사 ABC 123";
    struct Sample {
        int id;
        int width;
        std::wstring name;
    };
    std::vector<Sample> widths;
    int seen = 0;
    for (const auto& e : g_entries) {
        if (!e.Ready() || seen >= 12) continue;
        seen++;
        HFONT f = MakeProbeFont(e.slot[0].family.c_str(), FW_NORMAL);
        if (!f) continue;
        int width = 0;
        HDC dc = CreateCompatibleDC(nullptr);
        if (dc) {
            HGDIOBJ old = SelectObject(dc, f);
            SIZE sz = {};
            if (GetTextExtentPoint32W(dc, sample, static_cast<int>(wcslen(sample)), &sz)) {
                width = static_cast<int>(sz.cx);
            }
            if (old && old != HGDI_ERROR) SelectObject(dc, old);
            DeleteDC(dc);
        }
        DeleteObject(f);
        if (width > 0) widths.push_back(Sample{e.id, width, e.name});
    }
    std::wstring line;
    for (const auto& s : widths) {
        wchar_t piece[96];
        swprintf(piece, 96, L"%s %dpx", s.name.c_str(), s.width);
        if (!line.empty()) line += L" · ";
        line += piece;
    }
    LogLine(L"글씨체 폭 확인(같은 글자): %s", line.c_str());
    for (size_t a = 0; a < widths.size(); a++) {
        for (size_t b = a + 1; b < widths.size(); b++) {
            if (widths[a].width == widths[b].width && widths[a].name != widths[b].name) {
                LogLine(L"글씨체 '%s' 와 '%s' 의 글자 폭이 같습니다 — 같은 글꼴로 그려지고 있을 수 "
                        L"있습니다", widths[a].name.c_str(), widths[b].name.c_str());
            }
        }
    }
}

// 그 글씨체를 지금 그릴 수 있는가(내장 등록 성공 또는 Windows 에 있음).
bool FaceReady(int face) {
    const FaceEntry* e = EntryOfConst(fc::NormalizeFace(face));
    return e && e->Ready();
}

}  // namespace

// 사용자 추가 폰트를 보관하는 폴더 — 설정(settings.ini)과 같은 사용자 데이터 폴더 아래.
std::wstring CustomFontsDir() { return JoinPath(g_app.dataDir, L"fonts"); }

// 프로그램 시작 때 한 번 — 화면·대화상자보다 먼저.
void EmbeddedFontsLoad() {
    if (g_tried) return;
    g_tried = true;

    LoadBuiltins();
    LoadCustomFonts();
    LoadSystemFonts();
    ResolveAll();

    int readyCount = 0, customCount = 0, systemCount = 0, builtinReady = 0;
    for (const auto& e : g_entries) {
        if (!e.Ready()) continue;
        readyCount++;
        if (e.kind == fc::kKindCustom) customCount++;
        if (e.kind == fc::kKindSystem) systemCount++;
        if (e.kind == fc::kKindBuiltin) builtinReady++;
    }
    for (const auto& e : g_entries) {
        if (e.kind != fc::kKindBuiltin) continue;
        LogLine(L"내장 글씨체 %d(%s): %s · %s · 이름 '%s' · 보통 %lu바이트 · 굵게 %s",
                e.id, e.key.c_str(), e.Ready() ? L"사용 가능" : L"사용 불가",
                e.embedded ? L"내장" : L"시스템",
                e.slot[0].family.empty() ? L"(없음)" : e.slot[0].family.c_str(), e.slot[0].bytes,
                (e.slot[1].ready && e.hasBold) ? L"있음" : L"없음(같은 벌)");
    }
    LogLine(L"글씨체 목록: 모두 %d개(내장 %d · 사용자 추가 %d · PC 설치 %d) — 쓸 수 있는 것 %d개",
            (int)g_entries.size(), (int)g_entries.size() - customCount - systemCount, customCount,
            systemCount, readyCount);
    if (!g_entries.empty() && builtinReady < fc::kBuiltinFaceCount) {
        LogLine(L"내장 글씨체 %d/%d 만 쓸 수 있습니다 — 못 쓰는 글씨체는 설정 목록에서 빠집니다",
                builtinReady, fc::kBuiltinFaceCount);
    }
    if (!EntryOfConst(fc::kFaceRound) || !EntryOfConst(fc::kFaceRound)->Ready()) {
        LogLine(L"기본 글씨체를 쓰지 못합니다 — 맑은 고딕으로 그립니다(화면은 그대로 동작)");
    }
    LogFaceWidths();
}

bool EmbeddedFontsReady() {
    const FaceEntry* e = EntryOfConst(fc::kFaceRound);
    return e && e->Ready();
}

// ── 설정 창 목록 ────────────────────────────────────────
int UiFaceCount() { return static_cast<int>(g_entries.size()); }

int UiFaceIdAt(int index) {
    if (index < 0 || index >= static_cast<int>(g_entries.size())) return -1;
    return g_entries[static_cast<size_t>(index)].id;
}

const wchar_t* UiFaceLabelOf(int face) {
    const FaceEntry* e = EntryOfConst(fc::NormalizeFace(face));
    if (!e) return fc::FaceLabel(fc::kFaceRound);
    return e->label.c_str();
}

int UiFaceKindOf(int face) {
    const FaceEntry* e = EntryOfConst(fc::NormalizeFace(face));
    return e ? e->kind : fc::kKindBuiltin;
}

bool UiFaceCanRemove(int face) {
    const FaceEntry* e = EntryOfConst(fc::NormalizeFace(face));
    return e && e->kind == fc::kKindCustom;
}

std::wstring UiFaceKeyOf(int face) {
    const FaceEntry* e = EntryOfConst(fc::NormalizeFace(face));
    return e ? e->key : std::wstring(L"round");
}

int UiFaceFindByKey(const std::wstring& key) {
    if (key.empty()) return -1;
    const fc::FaceKeyRef ref = fc::ParseFaceKey(key);
    switch (ref.kind) {
        case fc::kKeyBuiltin:
            return FaceReady(ref.builtinFace) ? ref.builtinFace : -1;
        case fc::kKeyLegacyJua:
            return -1;
        case fc::kKeyCustom:
            for (const auto& e : g_entries) {
                if (e.kind == fc::kKindCustom && fc::FaceNameSameW(fc::FileNameOf(e.source), ref.name)) {
                    return e.id;
                }
            }
            return -1;
        case fc::kKeySystem:
            for (const auto& e : g_entries) {
                if (e.kind == fc::kKindSystem && fc::FaceNameSameW(e.name, ref.name)) return e.id;
            }
            return -1;
        default:
            return -1;
    }
}

// 설정에 저장된 글씨체를 적용한다 — 키(문자열)를 먼저 보고, 없으면 예전 번호(fontFace)를 쓴다.
int UiFaceResolveSetting(const std::wstring& key, int legacyId) {
    if (!key.empty()) {
        const fc::FaceKeyRef ref = fc::ParseFaceKey(key);
        if (ref.kind == fc::kKeyLegacyJua) {
            LogLine(L"글씨체 설정: 예전 '주아' 는 기본 목록에서 빠졌습니다 — 기본(나눔스퀘어라운드)으로 "
                    L"바꿉니다");
            return UiFaceSet(fc::kFaceRound);
        }
        const int found = UiFaceFindByKey(key);
        if (found >= 0) return UiFaceSet(found);
        LogLine(L"글씨체 설정 '%s' 를 찾지 못했습니다(파일이 지워졌거나 이 PC 에 그 폰트가 없습니다) — "
                L"기본(나눔스퀘어라운드)으로 그립니다", key.c_str());
        return UiFaceSet(fc::kFaceRound);
    }
    if (fc::FaceIsRetiredJua(legacyId)) {
        LogLine(L"글씨체 설정 값이 예전 '주아'(2)입니다 — 기본(나눔스퀘어라운드)으로 바꿉니다");
        return UiFaceSet(fc::kFaceRound);
    }
    return UiFaceSet(legacyId);
}

// `+ 폰트 추가` — 고른 파일을 fonts/ 에 복사하고 목록에 넣는다.
//   돌려주는 값: 새 글씨체 id(이미 있던 글씨체면 그 id) · -1 = 실패(error 에 이유).
int UiFaceAddFromFile(const wchar_t* srcPath, std::wstring* error, std::wstring* note) {
    if (error) error->clear();
    if (!srcPath || !*srcPath) {
        if (error) *error = L"고른 파일이 없습니다.";
        return -1;
    }
    const std::wstring path = srcPath;
    const std::wstring fileName = fc::FileNameOf(path);
    if (!fc::IsFontFileExtension(fileName)) {
        if (error) *error = L"글꼴 파일(.ttf / .otf)이 아닙니다: " + fileName;
        return -1;
    }
    std::vector<unsigned char> bytes;
    if (!ReadAllBytes(path, &bytes) || bytes.size() < 1024) {
        if (error) *error = L"파일을 읽지 못했습니다: " + path;
        return -1;
    }
    const fsfnt::Names names = fsfnt::ReadNames(bytes.data(), static_cast<unsigned long>(bytes.size()));
    if (names.Empty()) {
        if (error) *error = L"글꼴 이름(name 표)을 읽지 못했습니다 — 글꼴 파일이 맞는지 확인해 주세요.";
        return -1;
    }
    std::wstring label = names.Display();
    if (label.empty()) label = fc::StemOf(fileName);
    const std::wstring style = names.Style();

    // 이미 목록에 있는 글씨체인가 — 같은 것을 또 넣지 않고 그 글씨체를 고르게 한다.
    for (const auto& e : g_entries) {
        if (fc::FaceNameSameW(e.name, label)) {
            if (note) {
                *note = std::wstring(L"이미 목록에 있는 글씨체입니다: ") + e.name;
            }
            return e.id;
        }
    }

    const std::wstring dir = CustomFontsDir();
    if (!EnsureDir(dir)) {
        if (error) *error = L"폴더를 만들지 못했습니다: " + dir;
        return -1;
    }
    std::vector<std::wstring> taken;
    for (const auto& e : g_entries) {
        if (e.kind == fc::kKindCustom) taken.push_back(fc::FileNameOf(e.source));
    }
    const std::wstring stored = fc::UniqueFontFileName(fc::SanitizeFontFileName(fileName), taken);
    const std::wstring dest = JoinPath(dir, stored);
    if (!WriteAllBytes(dest, bytes.data(), bytes.size())) {
        if (error) *error = L"폰트 폴더에 복사하지 못했습니다: " + dest;
        return -1;
    }

    FaceEntry e;
    e.kind = fc::kKindCustom;
    e.name = label;
    e.label = std::wstring(L"추가 — ") + label;
    e.key = fc::FaceKeyCustom(stored);
    e.source = dest;
    e.hasBold = false;
    e.boldByWeight = false;
    std::wstring cand[12] = {};
    const int n = names.Candidates(cand, 12);
    for (int i = 0; i < n; i++) e.slot[0].candidates.push_back(cand[i]);
    if (e.slot[0].candidates.empty()) e.slot[0].candidates.push_back(label);
    std::wstring why;
    if (!RegisterFontFile(dest, label.c_str(), &e.slot[0], &why)) {
        DeleteFileW(dest.c_str());   // 쓸 수 없는 파일은 보관하지 않는다
        if (error) *error = why;
        return -1;
    }
    ResolveSlot(e, 0);
    e.slot[1] = e.slot[0];
    e.slot[1].family = e.slot[0].family;
    if (!e.Ready()) {
        RemoveFontResourceExW(dest.c_str(), FR_PRIVATE, 0);
        DeleteFileW(dest.c_str());
        if (error) *error = L"Windows 가 이 글꼴로 그리지 못합니다: " + label;
        return -1;
    }
    MeasureInk(&e);   // 넣은 자리에서 한 번 재어 바로 쓸 수 있게 한다
    g_entries.push_back(e);
    AssignIds();
    const int id = UiFaceFindByKey(e.key);
    LogLine(L"폰트 추가: '%s'%s → %s (id %d · 잉크 10px %d줄)", label.c_str(),
            style.empty() ? L"" : (std::wstring(L" (") + style + L")").c_str(), dest.c_str(), id,
            (int)fc::InkRows(id, 10));
    if (note) {
        note->clear();
        if (!style.empty() && !fc::FaceNameSameW(style, L"regular")) {
            *note = std::wstring(L"추가했습니다: ") + label + L" (" + style + L")";
        }
    }
    return id;
}

// 목록에서 사용자 추가 폰트를 지운다 — 파일도 함께 지운다(다음 실행에도 안 보이게).
//   돌려주는 값: 지운 뒤의 지금 글씨체 id.
int UiFaceRemove(int face, std::wstring* error) {
    if (error) error->clear();
    const int id = fc::NormalizeFace(face);
    FaceEntry* e = EntryOf(id);
    if (!e || e->kind != fc::kKindCustom) {
        if (error) *error = L"사용자가 추가한 폰트만 지울 수 있습니다.";
        return g_current;
    }
    const std::wstring name = e->name;
    const std::wstring path = e->source;
    if (e->slot[0].byFile) RemoveFontResourceExW(path.c_str(), FR_PRIVATE, 0);
    if (!DeleteFileW(path.c_str())) {
        const DWORD err = GetLastError();
        if (err != ERROR_FILE_NOT_FOUND) {
            LogLine(L"폰트 파일을 지우지 못했습니다(계속 목록에서 뺍니다): %s · 오류 %lu", path.c_str(),
                    static_cast<unsigned long>(err));
        }
    }
    const bool wasCurrent = (g_current == id);
    g_entries.erase(std::remove_if(g_entries.begin(), g_entries.end(),
                                   [&](const FaceEntry& x) { return x.id == id; }),
                    g_entries.end());
    AssignIds();
    LogLine(L"폰트 삭제: '%s' — %s", name.c_str(), path.c_str());
    if (wasCurrent) {
        g_current = fc::kFaceRound;
        return UiFaceSet(fc::kFaceRound);
    }
    return g_current;
}

// ── 지금 글씨체 ────────────────────────────────────────
int UiFace() { return g_current; }

// 글씨체를 바꾼다 — 쓸 수 없는 글씨체면 기본으로 되돌리고 로그를 남긴다.
int UiFaceSet(int face) {
    const int want = fc::NormalizeFace(face);
    if (want != face) {
        LogLine(L"글씨체 설정 값이 이상합니다(%d) — 기본으로 맞춥니다", face);
    }
    if (!FaceReady(want)) {
        LogLine(L"글씨체 '%s'(%d)를 쓸 수 없어 기본(나눔스퀘어라운드)으로 그립니다", UiFaceLabelOf(want),
                want);
        g_current = fc::kFaceRound;
        return g_current;
    }
    if (g_current != want) {
        LogLine(L"글씨체를 바꿉니다: %s → %s", UiFaceLabelOf(g_current), UiFaceLabelOf(want));
    }
    g_current = want;
    // v1.0.29 — 추가·설치 폰트는 이 순간(고를 때) 잉크를 재어 막대 높이를 맞춘다.
    UiFaceEnsureInk(g_current);
    return g_current;
}

bool UiFaceAvailable(int face) { return FaceReady(face); }

// v1.0.29 — 그 글씨체의 **막대 잉크**를 아직 재지 않았으면 지금 잰다.
//   내장 3종은 미리 만든 표(font_core.h)를 쓰므로 잴 필요가 없다. 추가·설치 폰트만 해당한다.
//   설치 폰트가 수십 개일 수 있어 **고를 때 한 번** 잰다(시작할 때 모두 재면 부팅이 느려진다).
void UiFaceEnsureInk(int face) {
    FaceEntry* e = EntryOf(fc::NormalizeFace(face));
    if (!e || !e->Ready() || e->kind == fc::kKindBuiltin) return;
    if (e->measured) {
        fc::SetRuntimeInk(e->id, e->ink, fc::kInkSlots);
        return;
    }
    if (!MeasureInk(e)) {
        LogLine(L"글씨체 '%s': 잉크를 재지 못했습니다 — 막대를 넉넉하게(px + 2) 잡습니다",
                e->name.c_str());
        return;
    }
    fc::SetRuntimeInk(e->id, e->ink, fc::kInkSlots);
    LogLine(L"글씨체 '%s' 잉크: 10px %d줄 · 11px %d줄 · 17px %d줄(실제로 그려 잼) — 막대 높이를 이 값에서 "
            L"잡습니다", e->name.c_str(), (int)e->ink[10 - fc::kInkMinPx],
            (int)e->ink[11 - fc::kInkMinPx], (int)e->ink[17 - fc::kInkMinPx]);
}

// 글자체 이름 — 쓸 수 없으면 나눔스퀘어라운드 → 맑은 고딕(예전과 같은 화면).
//   v1.0.27 — 이름은 **GDI 가 실제로 받아 주는 이름**(ResolveSlot 이 찾은 것)을 쓴다.
const wchar_t* UiFaceName(bool bold) {
    int face = FaceReady(g_current) ? g_current : fc::kFaceRound;
    const FaceEntry* e = EntryOfConst(face);
    if (e && e->Ready()) {
        const int b = (bold && e->hasBold && e->slot[1].ready) ? 1 : 0;
        if (!e->slot[b].family.empty()) return e->slot[b].family.c_str();
        return e->slot[0].family.c_str();
    }
    const FaceEntry* m = EntryOfConst(fc::kFaceMalgun);
    if (m && m->Ready() && !m->slot[0].family.empty()) return m->slot[0].family.c_str();
    return L"Malgun Gothic";
}

// 그 글자체에서 **굵기**를 어떻게 줄 것인가.
//   · 나눔스퀘어라운드 — R/B 가 각각 다른 이름(NanumSquareRound Regular / Bold) → 이름으로.
//     lfWeight 는 보통(FW_NORMAL)으로 두어야 GDI 가 가짜 굵게를 만들지 않는다.
//   · Pretendard·맑은 고딕 — 한 패밀리의 두 굵기라 lfWeight 로 고른다.
//   · 사용자 추가·PC 설치 폰트 — 한 벌만 받으므로 늘 보통(작은 글씨에서 가짜 굵게는 뭉갠다).
int UiFaceWeight(bool bold) {
    const FaceEntry* e = EntryOfConst(FaceReady(g_current) ? g_current : fc::kFaceRound);
    if (!e) return FW_NORMAL;
    if (e->kind != fc::kKindBuiltin) return FW_NORMAL;
    if (!bold) return FW_NORMAL;
    return e->boldByWeight ? FW_BOLD : FW_NORMAL;
}
