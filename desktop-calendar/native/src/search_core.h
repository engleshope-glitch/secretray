// DesktopCalendar v1.0.32 — 일정 검색 (제목·메모·분류·날짜·시간)
//
//   김진현 님 피클 요청(2026-12-11)
//     "상단 머리말/툴바에 🔍 검색을 넣어 **제목·내용·메모 등으로 일정을 바로 검색**해
//      해당 날짜/일정으로 이동하거나 목록으로 볼 수 있게 해 달라."
//
//   이 파일은 **Windows 없이 도는 순수 코드**만 둔다 — 앱(dialogs.cpp) · 단위 테스트
//   (tests/test_v132.cpp) · 픽셀 미리보기가 **같은 함수**를 쓴다(찾는 규칙이 갈라지지 않게).
//
//   규칙
//     ① 찾는 곳: 제목 · 메모 · 분류 이름 · 날짜(여러 표기) · 시각
//     ② 띄어 쓴 말은 **모두** 들어 있어야 한다(AND). 영문은 대소문자를 가리지 않는다.
//     ③ 반복 일정은 **오늘에서 가장 가까운 회차**로 이동한다(생일처럼 몇 년 전에 저장한 기념일도
//        올해 회차를 찾는다). 회차가 없으면 저장된 날짜.
//     ④ 지운 일정(tombstone)·제목 없는 일정은 찾지 않는다(화면에 없는 일정).
//     ⑤ 차례 — 맞은 자리가 좋은 것(제목 앞) → 오늘에서 가까운 날 → 날짜 순.
#pragma once

#include <algorithm>
#include <cstddef>
#include <cstdlib>
#include <string>
#include <vector>

#include "core.h"
#include "json.h"
#include "sync_core.h"

namespace srch {

// 어느 자리에서 맞았나 — 숫자가 작을수록 화면에서 위에 보인다.
enum SearchField {
    kFieldTitle = 0,
    kFieldCategory = 1,
    kFieldMemo = 2,
    kFieldDate = 3,
};

struct Hit {
    std::string id;         // 일정 id(회차도 머리 id)
    std::string title;
    std::string memo;
    std::string kind;       // 분류 id
    std::string color;      // 팔레트 이름(빈 값이면 분류 색)
    std::string time;       // "HH:MM" 또는 빈 값(종일)
    std::string endTime;
    std::string dateKey;    // 이동할 날(회차의 첫 날) YYYY-MM-DD
    std::string endKey;     // 회차의 끝 날
    dc::Date date{};
    bool multiDay = false;
    bool timed = false;
    bool recurring = false;
    bool done = false;
    bool important = false;
    int score = 0;
    int field = kFieldDate;
    std::string snippet;    // 메모 발췌(맞은 자리 주변) — 없으면 빈 값
};

// ── UTF-8 (바이트를 글자 단위로) ───────────────────────
inline int Utf8CharLen(const std::string& s, size_t i) {
    const unsigned char c = static_cast<unsigned char>(s[i]);
    if ((c & 0x80) == 0x00) return 1;
    if ((c & 0xE0) == 0xC0) return 2;
    if ((c & 0xF0) == 0xE0) return 3;
    if ((c & 0xF8) == 0xF0) return 4;
    return 1;
}

inline size_t Utf8Count(const std::string& s) {
    size_t n = 0;
    for (size_t i = 0; i < s.size(); n++) {
        const int len = Utf8CharLen(s, i);
        i += static_cast<size_t>(len);
    }
    return n;
}

// 글자 위치(0부터) → 바이트 위치
inline std::vector<size_t> Utf8Offsets(const std::string& s) {
    std::vector<size_t> off;
    off.reserve(s.size() + 1);
    size_t i = 0;
    while (i < s.size()) {
        off.push_back(i);
        i += static_cast<size_t>(Utf8CharLen(s, i));
    }
    off.push_back(s.size());
    return off;
}

// 글자 몇 개만 앞에서 자른다(바이트가 글자 중간에서 끊기지 않게)
inline std::string Utf8Prefix(const std::string& s, size_t chars) {
    const std::vector<size_t> off = Utf8Offsets(s);
    if (chars >= off.size() - 1) return s;
    return s.substr(0, off[chars]);
}

// 메모 발췌 — 맞은 자리 앞뒤로 글자 수를 센다.
inline std::string Snippet(const std::string& text, size_t byteAt, size_t before = 12,
                           size_t after = 26) {
    if (text.empty()) return std::string();
    const std::vector<size_t> off = Utf8Offsets(text);
    const size_t nchars = off.size() - 1;
    if (byteAt >= text.size()) {
        std::string head = Utf8Prefix(text, after + before);
        if (nchars > after + before) head += "…";
        return head;
    }
    size_t index = 0;
    for (size_t i = 0; i < nchars; i++) {
        if (off[i] <= byteAt) index = i;
        else break;
    }
    const size_t first = index > before ? index - before : 0;
    const size_t last = std::min(nchars, index + after);
    std::string out;
    if (first > 0) out += "…";
    out += text.substr(off[first], off[last] - off[first]);
    if (last < nchars) out += "…";
    return out;
}

// ── 글자 정리 ────────────────────────────────────────
inline std::string LowerAscii(const std::string& s) {
    std::string o = s;
    for (char& c : o) {
        if (c >= 'A' && c <= 'Z') c = static_cast<char>(c - 'A' + 'a');
    }
    return o;
}

inline bool IsSpaceChar(char c) {
    return c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\v' || c == '\f';
}

// 소문자 + 줄바꿈·탭을 빈칸으로 + 빈칸 여러 개를 하나로 + 앞뒤 빈칸 제거
inline std::string NormalizeText(const std::string& s) {
    std::string o;
    o.reserve(s.size());
    bool pendingSpace = false;
    for (char c : s) {
        if (IsSpaceChar(c)) {
            if (!o.empty()) pendingSpace = true;
            continue;
        }
        if (pendingSpace) {
            o.push_back(' ');
            pendingSpace = false;
        }
        o.push_back((c >= 'A' && c <= 'Z') ? static_cast<char>(c - 'A' + 'a') : c);
    }
    return o;
}

// 띄어 쓴 말 — 모두 들어 있어야 한다(AND). 대소문자 무시.
inline std::vector<std::string> QueryTokens(const std::string& query) {
    std::vector<std::string> out;
    std::string cur;
    auto flush = [&]() {
        if (!cur.empty()) {
            out.push_back(LowerAscii(cur));
            cur.clear();
        }
    };
    for (char c : query) {
        if (IsSpaceChar(c)) {
            flush();
            continue;
        }
        cur.push_back(c);
    }
    flush();
    return out;
}

inline bool Contains(const std::string& hay, const std::string& needle) {
    if (needle.empty()) return false;
    return hay.find(needle) != std::string::npos;
}

inline bool StartsWith(const std::string& hay, const std::string& needle) {
    if (needle.empty() || hay.size() < needle.size()) return false;
    return hay.compare(0, needle.size(), needle) == 0;
}

// ── 날짜 표기(찾기용) ─────────────────────────────────
//   "2026-12-03" · "2026년 12월 3일" · "12월 3일" · "12/3" · "12-3" · "2026년12월" …
//   사람이 어느 쪽으로 쳐도 찾게 여러 모양을 한 줄에 모아 둔다(찾을 때만 쓰는 값).
inline std::string Pad2(int v) {
    std::string s = std::to_string(v);
    return s.size() < 2 ? ("0" + s) : s;
}

inline std::string DateHay(const dc::Date& d, const std::string& startKey,
                           const std::string& endKey, const std::string& time,
                           const std::string& endTime) {
    if (!d.valid()) return std::string();
    std::string h;
    auto add = [&](const std::string& piece) {
        if (piece.empty()) return;
        if (!h.empty()) h.push_back(' ');
        h += piece;
    };
    const std::string iso = startKey.size() >= 10 ? startKey.substr(0, 10) : dc::FormatIso(d);
    add(iso);                                        // 2026-12-03
    add(iso.substr(0, 7));                           // 2026-12
    add(std::to_string(d.y) + "년 " + std::to_string(d.m) + "월 " + std::to_string(d.d) + "일");
    add(std::to_string(d.y) + "년" + std::to_string(d.m) + "월" + std::to_string(d.d) + "일");
    add(std::to_string(d.y) + "년 " + std::to_string(d.m) + "월");
    add(std::to_string(d.m) + "월 " + std::to_string(d.d) + "일");
    add(std::to_string(d.m) + "월" + std::to_string(d.d) + "일");
    add(std::to_string(d.m) + "월");
    add(std::to_string(d.m) + "/" + std::to_string(d.d));
    add(std::to_string(d.m) + "/" + Pad2(d.d));
    add(std::to_string(d.m) + "-" + std::to_string(d.d));
    if (!endKey.empty() && endKey != startKey && endKey.size() >= 10) {
        const dc::Date e = dc::ParseIso(endKey);
        if (e.valid()) {
            add(std::to_string(e.m) + "월 " + std::to_string(e.d) + "일");
            add(std::to_string(e.m) + "/" + std::to_string(e.d));
        }
    }
    if (!time.empty()) {
        add(time);                                   // 14:00
        int hour = std::atoi(time.substr(0, 2).c_str());
        add(std::to_string(hour) + "시");
        if (!endTime.empty()) add(endTime);
    }
    return NormalizeText(h);
}

// ── 반복 일정의 '오늘에서 가장 가까운 회차' ────────────────
inline dc::Date NearestOccurrence(const dc::Date& start, const dc::Date& end,
                                  const dc::Rrule& r, const dc::Date& today) {
    if (!r.active) return start;
    if (!(today < start) && !(end < today)) return start;   // 지금 진행 중(여러 날)
    if (today < start) return start;                        // 아직 시작 전 — 첫 회차
    // 앞으로 2년 → 뒤로 2년(매년·매월·매주·매일 모두 2년 안에 반드시 한 번은 돌아온다)
    for (int d = 0; d <= 730; d++) {
        const dc::Date t = dc::AddDays(today, d);
        if (dc::RruleOccursOn(start, r, t)) return t;
    }
    for (int d = 1; d <= 730; d++) {
        const dc::Date t = dc::AddDays(today, -d);
        if (dc::RruleOccursOn(start, r, t)) return t;
    }
    return start;
}

// 일정 한 건의 찾기용 글 — 제목 · 메모 · 분류 · 날짜
struct Haystack {
    std::string title;
    std::string memo;
    std::string category;
    std::string date;
};

inline Haystack MakeHaystack(const dc::Json& doc, const dc::Json& e, const Hit& hit) {
    Haystack h;
    h.title = NormalizeText(e["title"].asString());
    h.memo = NormalizeText(e["memo"].asString());
    h.category = NormalizeText(dc::KindLabel(doc, hit.kind) + " " + hit.kind);
    h.date = DateHay(hit.date, hit.dateKey, hit.endKey, hit.time, hit.endTime);
    return h;
}

// 한 말이 어디서 맞았나 — {field, score}. 못 맞으면 field = -1.
struct FieldScore {
    int field = -1;
    int score = 0;
};

inline FieldScore MatchToken(const Haystack& hay, const std::string& token) {
    FieldScore best;
    if (Contains(hay.title, token)) {
        best.field = kFieldTitle;
        best.score = StartsWith(hay.title, token) ? 100 : 80;
    }
    if (Contains(hay.category, token) && best.score < 60) {
        best.field = kFieldCategory;
        best.score = 60;
    }
    if (Contains(hay.memo, token) && best.score < 50) {
        best.field = kFieldMemo;
        best.score = 50;
    }
    // 날짜·시각은 **두 글자 이상**일 때만 본다 — "3" 같은 한 글자가 모든 날짜에 걸리지 않게.
    if (Utf8Count(token) >= 2 && Contains(hay.date, token) && best.score < 40) {
        best.field = kFieldDate;
        best.score = 40;
    }
    return best;
}

// ── 찾기 ─────────────────────────────────────────────
//   doc 전체의 일정을 찾는다(보고 있는 달과 상관없이). max 개까지만.
inline std::vector<Hit> SearchEvents(const dc::Json& doc, const std::string& query,
                                     const dc::Date& today, size_t max = 120) {
    std::vector<Hit> out;
    const std::vector<std::string> tokens = QueryTokens(query);
    if (tokens.empty()) return out;
    const dc::Json& events = doc["events"];
    if (!events.isArray()) return out;

    for (const auto& e : events.items()) {
        if (!dc::EventIsValid(e)) continue;
        const std::string id = e["id"].asString();
        if (!id.empty() && dc::IsDeleted(doc, id)) continue;

        std::string startKey = e["date"].asString().substr(0, 10);
        std::string kind = e["kind"].asString();
        if (kind.empty()) kind = e["cat"].asString();
        if (kind.empty()) kind = e["category"].asString();
        if (kind.empty()) kind = "work";
        std::string time = e["time"].asString();
        const bool timed = dc::IsTimeText(time);
        std::string endTime = e["endTime"].asString();
        if (!timed || !dc::IsTimeText(endTime) || !(endTime > time)) endTime.clear();

        Hit hit;
        hit.id = id.empty() ? std::string("idx") : id;
        hit.title = e["title"].asString();
        hit.memo = e["memo"].asString();
        hit.kind = kind;
        hit.color = e["color"].asString();
        hit.time = timed ? time : std::string();
        hit.endTime = hit.time.empty() ? std::string() : endTime;
        hit.done = e["done"].asBool();
        hit.important = e["important"].asBool();

        const dc::Date start = dc::ParseIso(startKey);
        std::string endRaw = e["endDate"].asString();
        if (!dc::IsIsoDate(endRaw) || endRaw < startKey) endRaw = startKey;
        const dc::Date end = dc::ParseIso(endRaw);
        if (!start.valid()) continue;

        std::string rruleText = e["rrule"].asString();
        if (rruleText.empty()) rruleText = dc::RepeatTextToRrule(e["repeat"].asString());
        dc::Rrule r = dc::ParseRrule(rruleText);
        // 일정수첩·일정관리와 같은 규칙 — 반복 표시가 없는 기념일은 해마다 돌아온다.
        if (!r.active && kind == "anniversary" && !e["localSeries"].asBool()) {
            r.active = true;
            r.freq = "YEARLY";
            r.interval = 1;
        }

        int span = dc::DaysBetween(start, end);
        if (span < 0) span = 0;
        const dc::Date occ = NearestOccurrence(start, end, r, today);
        hit.date = occ;
        hit.dateKey = dc::FormatIso(occ);
        hit.endKey = dc::FormatIso(span > 0 ? dc::AddDays(occ, span) : occ);
        hit.multiDay = span > 0;
        hit.timed = timed && !hit.multiDay;
        hit.recurring = r.active;

        const Haystack hay = MakeHaystack(doc, e, hit);
        int score = 0;
        int field = kFieldDate;
        std::string memoToken;
        bool matched = true;
        for (const auto& token : tokens) {
            const FieldScore fs = MatchToken(hay, token);
            if (fs.field < 0) {
                matched = false;
                break;
            }
            score += fs.score;
            if (fs.field < field) field = fs.field;
            if (fs.field == kFieldMemo && memoToken.empty()) memoToken = token;
        }
        if (!matched) continue;

        // 완료한 일정은 뒤로 — 찾기는 하되 아래쪽에 보인다.
        if (hit.done) score -= 15;
        hit.score = score;
        hit.field = field;
        if (!memoToken.empty()) {
            // 발췌는 **원문**(정리 전)에서 그 말이 있는 자리부터 — 메모가 길어도 맞은 곳이 보인다.
            const std::string original = e["memo"].asString();
            const size_t at = LowerAscii(original).find(memoToken);
            hit.snippet = Snippet(original, at == std::string::npos ? 0 : at);
        } else if (!hit.memo.empty()) {
            hit.snippet = Snippet(hit.memo, hit.memo.size());
        }
        out.push_back(hit);
    }

    std::stable_sort(out.begin(), out.end(), [&](const Hit& a, const Hit& b) {
        if (a.score != b.score) return a.score > b.score;
        const int da = std::abs(dc::DaysBetween(today, a.date));
        const int db = std::abs(dc::DaysBetween(today, b.date));
        if (da != db) return da < db;
        if (a.dateKey != b.dateKey) return a.dateKey < b.dateKey;
        return a.title < b.title;
    });
    if (out.size() > max) out.resize(max);
    return out;
}

// ── 검색 창의 자리 ────────────────────────────────────
//   대화상자(dialogs.cpp) · 미리보기(dialog_preview.py) · 테스트가 같은 수치를 쓴다.
//   글자 크기(fontScale)는 검색 창에서 바꾸지 않으므로 DPI 만 따른다.
struct Box {
    int x = 0, y = 0, w = 0, h = 0;
    int r() const { return x + w; }
    int b() const { return y + h; }
};

struct DialogMetrics {
    int w = 0, h = 0;      // 클라이언트 폭·높이
    Box field;             // 검색 입력칸 판
    Box hint;              // 결과 수 · 안내 줄
    Box list;              // 결과 목록 판(줄들이 이 안에 선다)
    Box close;             // 닫기 단추
    int rowH = 0;          // 한 줄 높이
    int rows = 0;          // 한 번에 보이는 줄 수
};

inline DialogMetrics DialogLayout(int dpi) {
    const int dpiUse = dpi <= 0 ? 96 : dpi;
    auto dp = [dpiUse](int v) { return dpiUse * v / 96; };
    DialogMetrics m;
    m.w = dp(520);
    m.h = dp(438);
    const int pad = dp(18);
    m.field = Box{pad, dp(16), m.w - pad * 2, dp(38)};
    m.hint = Box{pad + dp(2), m.field.b() + dp(8), m.w - pad * 2 - dp(2), dp(18)};
    m.close = Box{m.w - pad - dp(86), m.h - pad - dp(34), dp(86), dp(34)};
    const int listTop = m.hint.b() + dp(6);
    const int listBottom = m.close.y - dp(14);
    m.list = Box{pad, listTop, m.w - pad * 2, std::max(dp(40), listBottom - listTop)};
    m.rowH = dp(52);
    m.rows = std::max(1, m.list.h / m.rowH);
    return m;
}

// 목록 안의 y → 줄 번호(0부터). 목록 밖이면 -1.
inline int RowIndexAtY(const DialogMetrics& m, int y) {
    if (y < m.list.y || y >= m.list.b()) return -1;
    const int index = (y - m.list.y) / (m.rowH > 0 ? m.rowH : 1);
    if (index < 0 || index >= m.rows) return -1;
    return index;
}

// 그 줄의 위쪽 y (스크롤 반영) — index 는 결과의 **전체 번호**(scroll 부터 보인다)
inline int RowTopY(const srch::DialogMetrics& m, int index, int scroll) {
    return m.list.y + (index - scroll) * m.rowH;
}

inline int ClampScroll(int scroll, int total, const DialogMetrics& m) {
    const int maxScroll = std::max(0, total - m.rows);
    if (scroll < 0) return 0;
    return scroll > maxScroll ? maxScroll : scroll;
}

// 고른 줄이 보이도록 스크롤을 맞춘다.
inline int ScrollToShow(int scroll, int selected, int total, const DialogMetrics& m) {
    int s = ClampScroll(scroll, total, m);
    if (selected < s) s = selected;
    if (selected >= s + m.rows) s = selected - m.rows + 1;
    return ClampScroll(s, total, m);
}

}  // namespace srch
