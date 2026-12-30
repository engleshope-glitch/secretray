// 일정 문서(secretary_state.data) 다루기 — Win32 비의존 순수 계산
//
//   · 문서 모양은 일정수첩·일정관리와 같은 것을 그대로 쓴다(evers 필드 이름 그대로).
//     { events:[...], eventCategories:[...], settings:{...}, meta:{createdAt, updatedAt, domains:{events}},
//       todos:[...], memos:[...], ledger:{...}, … }
//   · v1.0.11 은 UI 에서 '일정'만 다루지만(할 일·메모 없음), **문서는 통째로 들고 다니며**
//     events 영역만 갈아 끼운다. 그래서 다른 앱의 todos·memos·ledger·eventCategories 가 절대 사라지지 않고,
//     나중에 할 일·메모 패널을 붙일 때 그 영역을 그대로 읽어 쓰면 된다.
//   · 삭제는 tombstone(doc.deletedEvents)으로 남긴다 — 다른 기기가 예전 목록을 올려도
//     지운 일정이 되살아나지 않게, 올리기 직전에 tombstone 에 있는 id 를 걸러 낸다.
#pragma once

#include <algorithm>
#include <cstdio>
#include <cstdlib>
#include <ctime>
#include <string>
#include <vector>

#include "core.h"
#include "json.h"
#include "memo_core.h"
#include "todo_core.h"

namespace dc {

// ── 시간·id ──────────────────────────────────────────
inline std::string NowIso() {
    std::time_t t = std::time(nullptr);
    std::tm tmv{};
#if defined(_WIN32)
    gmtime_s(&tmv, &t);
#else
    gmtime_r(&t, &tmv);
#endif
    char buf[32];
    snprintf(buf, sizeof(buf), "%04d-%02d-%02dT%02d:%02d:%02d.000Z", tmv.tm_year + 1900, tmv.tm_mon + 1,
             tmv.tm_mday, tmv.tm_hour, tmv.tm_min, tmv.tm_sec);
    return buf;
}

inline std::string NewEventId() {
    // 규칙: ev + 16진 시각 + 난수 — 일정수첩의 sUid('ev') 와 같은 접두사를 쓴다.
    unsigned long long a = static_cast<unsigned long long>(std::time(nullptr));
    static unsigned counter = 0;
    unsigned long long b = (a * 6364136223846793005ull + (++counter) * 1442695040888963407ull) >> 17;
    char buf[40];
#if defined(_WIN32)
    snprintf(buf, sizeof(buf), "ev%llx%llx", a, b & 0xFFFFFFull);
#else
    snprintf(buf, sizeof(buf), "ev%llx%llx", a, b & 0xFFFFFFull);
#endif
    return buf;
}

inline bool IsIsoDate(const std::string& s) {
    if (s.size() != 10 || s[4] != '-' || s[7] != '-') return false;
    for (int i = 0; i < 10; i++) {
        if (i == 4 || i == 7) continue;
        if (s[static_cast<size_t>(i)] < '0' || s[static_cast<size_t>(i)] > '9') return false;
    }
    bool ok = false;
    Date d = ParseIso(s, &ok);
    return ok && d.valid();   // ParseIso 는 잘못된 값이면 Date{} 를 주므로 ok 를 함께 본다
}

inline bool IsTimeText(const std::string& v) {
    if (v.size() != 5 || v[2] != ':') return false;
    if (v[0] < '0' || v[0] > '2') return false;
    if (v[1] < '0' || v[1] > '9') return false;
    if (v[0] == '2' && v[1] > '3') return false;   // 24:00 은 없다
    if (v[3] < '0' || v[3] > '5') return false;
    if (v[4] < '0' || v[4] > '9') return false;
    return true;
}

// ── 반복 일정(RRULE) — 일정수첩이 쓰는 모양만 읽는다 ─────────
//   FREQ=DAILY|WEEKLY|MONTHLY|YEARLY, INTERVAL=n, BYDAY=MO,TU…, UNTIL=YYYYMMDD(…), COUNT=n
struct Rrule {
    bool active = false;
    std::string freq;      // DAILY / WEEKLY / MONTHLY / YEARLY
    int interval = 1;
    std::vector<int> byday;   // 0=일 … 6=토
    std::string until;        // YYYY-MM-DD
    int count = 0;
};

inline int DayCodeOf(const std::string& code) {
    static const char* kCodes[7] = {"SU", "MO", "TU", "WE", "TH", "FR", "SA"};
    for (int i = 0; i < 7; i++) {
        if (code == kCodes[i]) return i;
    }
    return -1;
}

inline Rrule ParseRrule(const std::string& raw) {
    Rrule r;
    std::string s = raw;
    if (s.rfind("RRULE:", 0) == 0) s = s.substr(6);
    if (s.empty()) return r;
    std::vector<std::pair<std::string, std::string>> map;
    size_t pos = 0;
    while (pos <= s.size()) {
        size_t end = s.find(';', pos);
        if (end == std::string::npos) end = s.size();
        std::string part = s.substr(pos, end - pos);
        pos = end + 1;
        size_t eq = part.find('=');
        if (eq == std::string::npos || eq == 0) continue;
        map.emplace_back(part.substr(0, eq), part.substr(eq + 1));
        if (end == s.size()) break;
    }
    for (const auto& kv : map) {
        if (kv.first == "FREQ") r.freq = kv.second;
        else if (kv.first == "INTERVAL") {
            int v = atoi(kv.second.c_str());
            r.interval = v > 0 ? v : 1;
        } else if (kv.first == "BYDAY") {
            size_t p = 0;
            while (p <= kv.second.size()) {
                size_t e = kv.second.find(',', p);
                if (e == std::string::npos) e = kv.second.size();
                int code = DayCodeOf(kv.second.substr(p, e - p));
                if (code >= 0) r.byday.push_back(code);
                p = e + 1;
                if (e == kv.second.size()) break;
            }
        } else if (kv.first == "UNTIL") {
            const std::string& u = kv.second;
            // v1.0.45 — 날짜(YYYYMMDD)와 일시(YYYYMMDDTHHMMSSZ) 둘 다 앞 8자리 날짜만 읽는다.
            bool digits = u.size() >= 8;
            for (size_t i = 0; i < 8 && digits; i++) {
                if (u[i] < '0' || u[i] > '9') digits = false;
            }
            if (digits) {
                const std::string iso = u.substr(0, 4) + "-" + u.substr(4, 2) + "-" + u.substr(6, 2);
                if (IsIsoDate(iso)) r.until = iso;
            }
        } else if (kv.first == "COUNT") {
            int v = atoi(kv.second.c_str());
            if (v > 0) r.count = v;
        }
    }
    r.active = (r.freq == "DAILY" || r.freq == "WEEKLY" || r.freq == "MONTHLY" || r.freq == "YEARLY");
    if (!r.active) r.freq.clear();
    return r;
}

// ── v1.0.45: 반복 회차 계산 — 웹 일정수첩(sRruleDates)과 같은 규칙 ──────────
//   · 주간/격주는 **월요일 시작 주**를 기준으로 센다(구글 기본 WKST=MO 와 같다).
//     BYDAY 가 여러 요일이면 그 주의 그 요일들이 모두 회차다.
//   · COUNT 는 첫 회차(시작 날)부터 센 실제 회차 수다(없는 날은 건너뛴다).
inline Date WeekStartMonday(const Date& d) {
    const int back = (WeekdayOf(d) + 6) % 7;   // 월=0 … 일=6
    return AddDays(d, -back);
}

// COUNT 를 빼고 규칙(주기·요일·UNTIL)만 보고 day 가 회차인가.
inline bool RrulePatternMatches(const Date& start, const Rrule& r, const Date& day) {
    if (!r.active || day < start) return false;
    if (!r.until.empty() && FormatIso(day) > r.until) return false;
    const int iv = r.interval > 0 ? r.interval : 1;
    if (r.freq == "DAILY") {
        return DaysBetween(start, day) % iv == 0;
    }
    if (r.freq == "WEEKLY") {
        const int weeks = DaysBetween(WeekStartMonday(start), WeekStartMonday(day)) / 7;
        if (weeks < 0 || weeks % iv != 0) return false;
        const int wd = WeekdayOf(day);
        if (!r.byday.empty()) {
            return std::find(r.byday.begin(), r.byday.end(), wd) != r.byday.end();
        }
        return wd == WeekdayOf(start);
    }
    if (r.freq == "MONTHLY") {
        const int months = (day.y - start.y) * 12 + (day.m - start.m);
        if (months < 0 || months % iv != 0) return false;
        return day.d == start.d;
    }
    if (r.freq == "YEARLY") {
        const int years = day.y - start.y;
        if (years < 0 || years % iv != 0) return false;
        return day.m == start.m && day.d == start.d;
    }
    return false;
}

// day 가 start 부터 세어 몇 번째 회차인가(1부터). day 가 회차가 아니면 0.
inline int RruleOccurrenceIndex(const Date& start, const Rrule& r, const Date& day) {
    if (!RrulePatternMatches(start, r, day)) return 0;
    const int iv = r.interval > 0 ? r.interval : 1;
    if (r.freq == "DAILY") return DaysBetween(start, day) / iv + 1;
    if (r.freq == "WEEKLY") {
        std::vector<int> days = r.byday;
        if (days.empty()) days.push_back(WeekdayOf(start));
        std::sort(days.begin(), days.end());
        days.erase(std::unique(days.begin(), days.end()), days.end());
        const int k = static_cast<int>(days.size());
        const int w = DaysBetween(WeekStartMonday(start), WeekStartMonday(day)) / 7;
        const int sw = WeekdayOf(start);
        int firstWeek = 0;   // 시작 주에서 시작 날 이후(같은 요일 포함)의 고른 요일 수
        for (int d : days) {
            if (d >= sw) firstWeek++;
        }
        const int dw = WeekdayOf(day);
        if (w == 0) {
            int n = 0;
            for (int d : days) {
                if (d >= sw && d <= dw) n++;
            }
            return n;
        }
        const int alignedBefore = w / iv;   // 시작 주(0)부터 day 주 전까지의 맞은 주 수
        int n = firstWeek + (alignedBefore - 1) * k;
        for (int d : days) {
            if (d <= dw) n++;
        }
        return n;
    }
    if (r.freq == "MONTHLY") {
        const int months = (day.y - start.y) * 12 + (day.m - start.m);
        int n = 0;
        for (int m = 0; m <= months; m += iv) {
            const int mm = start.m - 1 + m;
            const int y = start.y + mm / 12;
            const int mo = mm % 12 + 1;
            if (start.d <= DaysInMonth(y, mo)) n++;   // 31일·윤년 2/29 처럼 없는 달은 건너뛴다
        }
        return n;
    }
    if (r.freq == "YEARLY") {
        const int years = day.y - start.y;
        int n = 0;
        for (int k = 0; k <= years; k += iv) {
            const int y = start.y + k;
            if (start.m != 2 || start.d != 29 || IsLeapYear(y)) n++;
        }
        return n;
    }
    return 0;
}

// start(첫 날)부터 day 까지 회차를 세어 day 가 회차인지 판정한다.
inline bool RruleOccursOn(const Date& start, const Rrule& r, const Date& day) {
    if (!RrulePatternMatches(start, r, day)) return false;
    if (r.count > 0 && RruleOccurrenceIndex(start, r, day) > r.count) return false;
    return true;
}

// [start, to] 사이의 회차 날짜 목록(첫 회차=시작 날 포함). 최대 max 개. v1.0.45
inline std::vector<Date> RruleOccurrenceDates(const Date& start, const Rrule& r, const Date& to,
                                              int max = 180) {
    std::vector<Date> out;
    if (!r.active || !start.valid() || max <= 0) return out;
    Date cursor = start;
    int guard = 0;
    while (!(to < cursor) && guard < 4000 && static_cast<int>(out.size()) < max) {
        if (RruleOccursOn(start, r, cursor)) out.push_back(cursor);
        cursor = AddDays(cursor, 1);
        guard++;
    }
    return out;
}

// ── 화면에 그릴 일정 한 칸(회차 포함) ───────────────────
struct EventView {
    std::string id;        // 머리 일정 id(회차도 머리 id 를 쓴다)
    std::string googleEventId;   // 구글 캘린더에서 온 일정이면 그 id(중복 판정에 쓴다)
    std::string title;
    std::string kind;      // work / personal / anniversary / 맞춤 id
    std::string color;     // 팔레트 이름(blue·green·rose·violet·amber·teal) 또는 빈 값
    std::string time;      // "HH:MM" (비었으면 종일)
    std::string endTime;   // "HH:MM" — 시작 시각이 있고 끝 시각을 적었을 때만(없으면 빈 값)
    std::string memo;
    bool done = false;
    bool important = false;
    bool multiDay = false;
    bool timed = false;     // 1일 + 시간 지정 → 세로 막대
    bool recurring = false;
    Date start;
    Date end;
    std::string startKey;
    std::string endKey;
};

inline bool EventIsValid(const Json& e) {
    if (!e.isObject()) return false;
    if (e["deleted"].asBool()) return false;   // 지운 표시(deleted: true)는 그리지 않는다
    if (!IsIsoDate(e["date"].asString())) return false;
    std::string title = e["title"].asString();
    // 공백만 있는 제목은 버린다
    bool hasChar = false;
    for (char c : title) {
        if (c != ' ' && c != '\t' && c != '\n' && c != '\r') {
            hasChar = true;
            break;
        }
    }
    return hasChar;
}

// 화면에 같은 줄로 보이는 두 일정인가 — 제목·날짜·시간이 모두 같으면 같은 일정으로 본다.
//   (구글 캘린더 연동과 일정수첩이 함께 올리면 서버 events 에 같은 일정이 두 건 쌓이는 일이 있다.
//    실기기 스크린샷에서 '근무'·'휴무'·'월급'·'카드결제금'이 두 줄로 보인 원인이다.)
inline std::string EventSignature(const EventView& v) {
    std::string s = v.title;
    s += '\x1f';
    s += v.startKey;
    s += '\x1f';
    s += v.endKey;
    s += '\x1f';
    s += v.timed ? "T" : "A";
    s += v.time;
    return s;
}

// 표시용 중복 제거 — 같은 id(같은 회차)·같은 googleEventId(같은 회차)·같은 서명은 한 건만 남긴다.
//   서버 데이터는 건드리지 않는다(다른 앱과 충돌하지 않게 화면에서만 정리한다).
inline void DedupeEventViews(std::vector<EventView>* list) {
    if (!list || list->size() < 2) return;
    std::vector<EventView> out;
    std::vector<std::string> sigs, idKeys, gids;
    out.reserve(list->size());
    for (const auto& v : *list) {
        std::string sig = EventSignature(v);
        if (std::find(sigs.begin(), sigs.end(), sig) != sigs.end()) continue;
        std::string idKey = v.id + "|" + v.startKey;
        if (std::find(idKeys.begin(), idKeys.end(), idKey) != idKeys.end()) continue;
        if (!v.googleEventId.empty()) {
            std::string gid = v.googleEventId + "|" + v.startKey;
            if (std::find(gids.begin(), gids.end(), gid) != gids.end()) continue;
            gids.push_back(gid);
        }
        sigs.push_back(sig);
        idKeys.push_back(idKey);
        out.push_back(v);
    }
    *list = out;
}

inline void SortEventViews(std::vector<EventView>* list) {
    std::sort(list->begin(), list->end(), [](const EventView& a, const EventView& b) {
        if (!(a.start == b.start)) return a.start < b.start;
        if (a.time != b.time) return a.time < b.time;
        if (a.kind != b.kind) return a.kind < b.kind;
        return a.title < b.title;
    });
}

// 예전/다른 변형이 적어 둔 반복 표기를 RRULE 로 — `yearly` · `매년` 같은 값.
//   일정수첩 v1.12 이후는 `rrule` 하나만 쓰지만, 그 전 저장분이나 다른 앱이 `repeat` 에
//   적어 둔 값이 있으면 살려 준다(v1.0.21 — 기념일이 매년 표시되지 않던 자리).
inline std::string RepeatTextToRrule(const std::string& raw) {
    std::string v;
    for (char c : raw) {
        if (c >= 'A' && c <= 'Z') v.push_back(static_cast<char>(c - 'A' + 'a'));
        else v.push_back(c);
    }
    while (!v.empty() && (v.front() == ' ' || v.front() == '\t')) v.erase(v.begin());
    while (!v.empty() && (v.back() == ' ' || v.back() == '\t')) v.pop_back();
    if (v.empty()) return std::string();
    if (v.rfind("freq=", 0) == 0 || v.rfind("rrule:", 0) == 0) return v;
    if (v == "yearly" || v == "annual" || v == "annually" || v == "매년" || v == "year") {
        return "FREQ=YEARLY";
    }
    if (v == "monthly" || v == "매월") return "FREQ=MONTHLY";
    if (v == "weekly" || v == "매주") return "FREQ=WEEKLY";
    if (v == "biweekly" || v == "격주") return "FREQ=WEEKLY;INTERVAL=2";
    if (v == "daily" || v == "매일") return "FREQ=DAILY";
    return std::string();
}

// 문서에서 [from, to] 사이에 보이는 일정(반복 회차 포함). 최대 max 개.
inline std::vector<std::string> ReadExdates(const Json& e);   // v1.0.45 — 아래에 정의
inline bool IsExdate(const Json& e, const std::string& isoDate);
inline std::vector<EventView> BuildEventViews(const Json& doc, const Date& from, const Date& to,
                                              size_t max = 400) {
    std::vector<EventView> out;
    const Json& events = doc["events"];
    if (!events.isArray()) return out;
    const std::string fromKey = FormatIso(from);
    const std::string toKey = FormatIso(to);

    // 지운 일정(tombstone)은 서버에 남아 있어도 그리지 않는다.
    std::vector<std::string> deadIds;
    const Json& tomb = doc["deletedEvents"];
    if (tomb.isArray()) {
        for (const auto& t : tomb.items()) {
            if (t.isObject()) deadIds.push_back(t["id"].asString());
        }
    }

    // 이미 저장된 회차(localSeries)는 머리와 중복되므로 표시에서 뺀다(일정수첩과 같은 규칙).
    std::vector<std::string> childKeys;
    for (const auto& e : events.items()) {
        if (!e.isObject()) continue;
        if (!e["localSeries"].asBool()) continue;
        std::string series = e["recurring"].asString();
        std::string d = e["date"].asString();
        if (!series.empty() && !d.empty()) childKeys.push_back(series + "|" + d);
    }

    // v1.0.45 — 머리 일정의 exdates(이 회차만 빼기). 그 날짜의 회차는 그리지 않는다.
    std::vector<std::pair<std::string, std::vector<std::string>>> seriesEx;
    for (const auto& e : events.items()) {
        if (!e.isObject()) continue;
        const std::string eid = e["id"].asString();
        if (eid.empty()) continue;
        std::vector<std::string> ex = ReadExdates(e);
        if (!ex.empty()) seriesEx.emplace_back(eid, ex);
    }

    for (const auto& e : events.items()) {
        if (out.size() >= max) break;
        if (!EventIsValid(e)) continue;
        {
            std::string eid = e["id"].asString();
            if (!eid.empty() &&
                std::find(deadIds.begin(), deadIds.end(), eid) != deadIds.end()) {
                continue;
            }
        }
        // exdates 에 들어 있는 날의 저장 회차(localSeries)는 그리지 않는다(머리의 빼기 규칙과 같다).
        if (e["localSeries"].asBool()) {
            const std::string series = e["recurring"].asString();
            const std::string cd = e["date"].asString().substr(0, 10);
            bool excluded = false;
            for (const auto& sx : seriesEx) {
                if (sx.first == series &&
                    std::find(sx.second.begin(), sx.second.end(), cd) != sx.second.end()) {
                    excluded = true;
                    break;
                }
            }
            if (excluded) continue;
        }
        std::string s = e["date"].asString().substr(0, 10);
        std::string en = e["endDate"].asString();
        if (!IsIsoDate(en) || en < s) en = s;
        Date sd = ParseIso(s);
        Date ed = ParseIso(en);
        std::string title = e["title"].asString();
        // 분류 id — 일정수첩·일정관리는 `kind` 를 쓴다. 예전 저장분·다른 변형이 적어 둔
        // `cat`/`category` 도 읽어 준다(v1.0.21: 모르는 모양이면 기념일이 업무로 섞였다).
        std::string kind = e["kind"].asString();
        if (kind.empty()) kind = e["cat"].asString();
        if (kind.empty()) kind = e["category"].asString();
        if (kind.empty()) kind = "work";
        std::string time = e["time"].asString();
        bool timed = IsTimeText(time);

        // 반복 — 표준은 `rrule`(예: FREQ=YEARLY). 예전 변형이 적어 둔 `repeat`(yearly·매년)도 읽는다.
        std::string rruleText = e["rrule"].asString();
        if (rruleText.empty()) rruleText = RepeatTextToRrule(e["repeat"].asString());

        // ── v1.0.21: 기념일은 **해마다 돌아오는 날** ──────────────────
        //   실기기(2026-12-08): 기념일 칩이 `0건`. 두 앱 모두 기념일을 별도 배열이 아니라
        //   `events[].kind = "anniversary"` 로 저장하고, 반복은 rrule 이 있을 때만 붙는다.
        //   그래서 생일처럼 **몇 년 전 날짜로 한 번 저장한 기념일**은 그 해에만 보였다.
        //   → rrule 이 없는 기념일은 매년 회차로 펼친다(서버 데이터는 그대로 두는 표시 규칙).
        bool yearlyAnniversary = false;
        Rrule r = ParseRrule(rruleText);
        if (!r.active && kind == "anniversary" && e["deleted"].asBool() == false &&
            e["localSeries"].asBool() == false) {
            r.active = true;
            r.freq = "YEARLY";
            r.interval = 1;
            yearlyAnniversary = true;
        }

        auto push = [&](const Date& ws, const Date& we) {
            EventView v;
            v.id = e["id"].asString();
            if (v.id.empty()) v.id = "idx" + std::to_string(out.size());
            v.googleEventId = e["googleEventId"].asString();
            v.title = title;
            v.kind = kind;
            v.color = e["color"].asString();
            v.time = timed ? time : "";
            // 끝 시각 — 일정수첩·일정관리에는 없는 추가 항목이라, 없으면 빈 값으로 둔다.
            //   시작보다 이르거나 같으면 쓰지 않는다(잘못 적힌 값으로 목록이 깨지지 않게).
            std::string endTime = e["endTime"].asString();
            v.endTime = (timed && IsTimeText(endTime) && endTime > time) ? endTime : "";
            v.memo = e["memo"].asString();
            v.done = e["done"].asBool();
            v.important = e["important"].asBool();
            v.start = ws;
            v.end = we;
            v.startKey = FormatIso(ws);
            v.endKey = FormatIso(we);
            v.multiDay = (we > ws);
            v.timed = timed && !v.multiDay;
            v.recurring = !rruleText.empty() || yearlyAnniversary;
            out.push_back(v);
        };

        bool overlaps = !(en < fromKey) && !(s > toKey);
        // v1.0.45 — rrule 이 없는 머리(기념일 등)는 exdates 날을 그리지 않는다.
        //   rrule 이 있는 머리는 웹 일정수첩 v1.48 과 같이 exdates 에 있어도 그 날 머리를 그대로 보인다
        //   (머리 날짜만 빼기는 머리를 다음 회차로 옮기는 방식 — ExcludeHeadOccurrenceFromDoc).
        if (overlaps && (!rruleText.empty() || !IsExdate(e, s))) push(sd, ed);

        if (!r.active) continue;
        int span = DaysBetween(sd, ed);
        if (span < 0) span = 0;

        // 첫 날부터 to 까지 하루씩 보며 회차를 만든다(최대 400회차, 2년).
        Date cursor = sd;
        if (cursor < from) cursor = from;
        int guard = 0;
        for (; !(to < cursor) && guard < 800; cursor = AddDays(cursor, 1), guard++) {
            if (cursor == sd) continue;   // 머리는 위에서 넣었다
            if (!RruleOccursOn(sd, r, cursor)) continue;
            if (IsExdate(e, FormatIso(cursor))) continue;   // v1.0.45 — 뺀 회차
            if (!childKeys.empty()) {
                std::string key = e["id"].asString() + "|" + FormatIso(cursor);
                if (std::find(childKeys.begin(), childKeys.end(), key) != childKeys.end()) continue;
            }
            Date occEnd = span > 0 ? AddDays(cursor, span) : cursor;
            if (FormatIso(occEnd) < fromKey || FormatIso(cursor) > toKey) continue;
            push(cursor, occEnd);
            if (out.size() >= max) break;
        }
    }
    SortEventViews(&out);
    DedupeEventViews(&out);
    return out;
}

// 그 날에 보이는 일정(정렬됨)
inline std::vector<EventView> EventsOnDay(const Json& doc, const Date& day, size_t max = 200) {
    std::vector<EventView> all = BuildEventViews(doc, day, day, max);
    std::vector<EventView> out;
    std::string key = FormatIso(day);
    for (auto& v : all) {
        if (key >= v.startKey && key <= v.endKey) out.push_back(v);
    }
    return out;
}

// ── 분류 색·이름 (eventCategories 보존 + 읽기) ─────────────
inline std::string KindColor(const Json& doc, const std::string& kind) {
    const Json& cats = doc["eventCategories"];
    if (cats.isArray()) {
        for (const auto& c : cats.items()) {
            if (!c.isObject()) continue;
            if (c["id"].asString() == kind) {
                std::string color = c["color"].asString();
                if (!color.empty()) return color;
            }
        }
    }
    return "";
}

inline std::string KindLabel(const Json& doc, const std::string& kind) {
    const Json& cats = doc["eventCategories"];
    if (cats.isArray()) {
        for (const auto& c : cats.items()) {
            if (!c.isObject()) continue;
            if (c["id"].asString() == kind) {
                std::string name = c["name"].asString();
                if (!name.empty()) return name;
            }
        }
    }
    if (kind == "work") return "업무";
    if (kind == "personal") return "개인";
    if (kind == "anniversary") return "기념일";
    return "기타";
}

// ── 삭제 tombstone ───────────────────────────────────
inline bool IsDeleted(const Json& doc, const std::string& id) {
    const Json& tomb = doc["deletedEvents"];
    if (!tomb.isArray()) return false;
    for (const auto& t : tomb.items()) {
        if (t.isObject() && t["id"].asString() == id) return true;
    }
    return false;
}

inline void AddTombstone(Json* doc, const std::string& id, const std::string& at) {
    if (!doc || id.empty()) return;
    Json& tomb = (*doc)["deletedEvents"];
    if (!tomb.isArray()) tomb = Json::Array();
    for (auto& t : tomb.itemsMutable()) {
        if (t.isObject() && t["id"].asString() == id) {
            t.set("at", Json(at));
            return;
        }
    }
    Json rec = Json::Object();
    rec.set("id", Json(id));
    rec.set("at", Json(at));
    tomb.push(rec);
}

// 오래된 tombstone 은 200개만 남긴다(문서가 계속 커지지 않게). 최근 것이 뒤에 있다고 본다.
inline void PruneTombstones(Json* doc, size_t keep = 200) {
    if (!doc) return;
    Json* tomb = doc->find("deletedEvents");
    if (!tomb || !tomb->isArray()) return;
    auto& items = tomb->itemsMutable();
    if (items.size() <= keep) return;
    items.erase(items.begin(), items.begin() + static_cast<long>(items.size() - keep));
}

// tombstone 에 있는 id 를 뺀 events 배열(사본)
inline Json EventsWithoutTombstones(const Json& doc) {
    Json out = Json::Array();
    const Json& events = doc["events"];
    if (!events.isArray()) return out;
    for (const auto& e : events.items()) {
        if (!e.isObject()) continue;
        std::string id = e["id"].asString();
        if (!id.empty() && IsDeleted(doc, id)) continue;
        out.push(e);
    }
    return out;
}

// ── v1.0.18: 올릴 때 일정은 **id 로 합친다** ───────────────────
//   v1.0.17 은 서버 문서의 events 를 이 PC 목록으로 **통째로** 갈아 끼웠다. 그래서 새 PC
//   (예전 캐시 1건)에서 로그인하면 서버의 126건이 1건으로 줄 수 있었다 —
//   실기기 로그: `예전 일정 캐시에서 1건을 옮겼습니다` 직후 `서버에 올렸습니다 (events 1건 …)`.
//   규칙
//     · 이 PC 에 있는 일정이 이긴다(제목·날짜·완료를 이 PC 에서 고쳤을 수 있다).
//     · 이 PC 에 없는 서버 일정은 **살린다**(다른 기기에서 만든 것).
//     · 어느 쪽이든 지운 표시(tombstone)가 있으면 지운다 — 지운 표시가 이긴다.
struct EventMergeStat {
    int local = 0;             // 이 PC 것
    int keptRemoteOnly = 0;    // 이 PC 에 없어서 살린 서버 것
    int droppedByTombstone = 0;
    int tookRemoteNewer = 0;   // v1.0.23 — 같은 id 인데 서버 내용으로 바꿔 끽 것(폰에서 고친 것)
    int keptLocalSameId = 0;   // v1.0.23 — 같은 id 이고 이 PC 것이 이긴 것
};

// 일정 하나를 가리키는 열쇠 — id 가 있으면 id, 없으면(아주 예전 저장분) 내용.
inline std::string RawEventKey(const Json& e) {
    std::string id = e["id"].asString();
    if (!id.empty()) return "id:" + id;
    return "c:" + e["date"].asString() + "|" + e["endDate"].asString() + "|" +
           e["time"].asString() + "|" + e["title"].asString();
}

inline bool TombstoneHas(const Json& tombstones, const std::string& id) {
    if (id.empty() || !tombstones.isArray()) return false;
    for (const auto& t : tombstones.items()) {
        if (t.isObject() && t["id"].asString() == id) return true;
    }
    return false;
}

// 지운 표시 두 목록을 합친다 — 같은 id 면 이 PC(at) 것이 남는다.
inline Json MergeTombstones(const Json& local, const Json& remote) {
    Json out = Json::Array();
    std::vector<std::string> ids;
    auto add = [&](const Json& list) {
        if (!list.isArray()) return;
        for (const auto& t : list.items()) {
            if (!t.isObject()) continue;
            const std::string id = t["id"].asString();
            if (id.empty()) continue;
            bool dup = false;
            for (const auto& s : ids) {
                if (s == id) dup = true;
            }
            if (dup) continue;
            ids.push_back(id);
            out.push(t);
        }
    };
    add(local);
    add(remote);
    return out;
}

// v1.0.23 — 합칠 때 같은 id 를 만났을 때 **어느 쪽 내용을 쓸지** 정하는 규칙.
//   v1.0.22 까지는 무조건 이 PC 것이 이겼다. 그런데 두 기기의 `meta.domains.events` 가 같은 값이면
//   (한쪽이 올린 뒤 다른 쪽이 그대로 받아 두면 늘 그렇다) 이 PC 가 낡은 사본을 들고 있어도
//   시각만 보고 "이미 최신"이라 판단해 영원히 안 받고, 올릴 때는 낡은 사본으로 서버 것을 덮어썼다.
//   실기기(2026-12-08): 폰 12월 24건 · 이 PC 12월 20건 — 4건이 화면에서만 사라진 것처럼 보였다.
//
//   그래서 아래 두 가지를 함께 본다.
//     · `localNewer`  : 이 PC 시각이 서버보다 **뒤**(엄밀히 더 최근)면 이 PC 것이 이긴다(예전과 같다).
//     · `changedIds`  : 그렇지 않을 때(시각이 같거나 이 PC 가 앞)에도, **이 PC 에서 실제로 고친** id 만 이긴다.
//   나머지 id 충돌은 서버 내용을 쓴다 — 폰에서 고친 내용이 이 PC 의 낡은 사본으로 되돌아가지 않게.
struct EventMergeOptions {
    bool localNewer = true;                          // 이 PC 시각이 서버보다 최근인가
    const std::vector<std::string>* changedIds = nullptr;   // 이 PC 에서 고친 일정 id
};

inline bool IdInList(const std::vector<std::string>* list, const std::string& id) {
    if (!list || id.empty()) return false;
    for (const auto& s : *list) {
        if (s == id) return true;
    }
    return false;
}

// 이 PC 일정 + (이 PC 에 없는) 서버 일정 — 지운 표시에 있는 id 는 뺄다.
inline Json MergeEventListById(const Json& localEvents, const Json& remoteEvents,
                               const Json& tombstones, EventMergeStat* stat = nullptr,
                               const EventMergeOptions& opt = EventMergeOptions()) {
    Json out = Json::Array();
    std::vector<std::string> seen;
    auto indexOf = [&](const std::string& key) -> size_t {
        for (size_t i = 0; i < seen.size(); i++) {
            if (seen[i] == key) return i;
        }
        return static_cast<size_t>(-1);
    };
    auto put = [&](const Json& e, bool fromLocal) {
        if (!e.isObject()) return;
        const std::string id = e["id"].asString();
        if (TombstoneHas(tombstones, id)) {
            if (stat) stat->droppedByTombstone++;
            return;
        }
        const std::string key = RawEventKey(e);
        const size_t found = indexOf(key);
        if (found != static_cast<size_t>(-1)) {
            // 같은 id 가 이미 들어 있다 — 내용이 같으면 그대로 두고, 다를 때만 규칙을 따른다.
            if (fromLocal) return;
            Json& cur = out.itemsMutable()[found];
            if (cur.dump() == e.dump()) return;   // 같은 내용 — 셈하지 않는다
            if (!opt.localNewer && !IdInList(opt.changedIds, id)) {
                cur = e;   // 서버(폰·웹)에서 고친 내용을 살린다
                if (stat) stat->tookRemoteNewer++;
            } else if (stat) {
                stat->keptLocalSameId++;
            }
            return;
        }
        seen.push_back(key);
        out.push(e);
        if (stat) {
            if (fromLocal) stat->local++;
            else stat->keptRemoteOnly++;
        }
    };
    if (localEvents.isArray()) {
        for (const auto& e : localEvents.items()) put(e, true);
    }
    if (remoteEvents.isArray()) {
        for (const auto& e : remoteEvents.items()) put(e, false);
    }
    return out;
}

// ── 스탬프(누가 더 최근인가) ────────────────────────────
inline std::string EventsStamp(const Json& doc) {
    const Json& meta = doc["meta"];
    if (meta.isObject()) {
        const Json& domains = meta["domains"];
        if (domains.isObject()) {
            std::string s = domains["events"].asString();
            if (!s.empty()) return s;
        }
        std::string u = meta["updatedAt"].asString();
        if (!u.empty()) return u;
    }
    return "";
}

inline void TouchEvents(Json* doc, const std::string& stamp) {
    if (!doc) return;
    Json& meta = (*doc)["meta"];
    const std::string prev = meta["updatedAt"].asString();
    if (StampCompare(stamp, prev) > 0) meta.set("updatedAt", Json(stamp));   // 문서 시각은 뒤로 가지 않게
    Json& domains = meta["domains"];
    if (!domains.isObject()) domains = Json::Object();
    domains.set("events", Json(stamp));
}

// ── 영역 시각 비교용 (v1.0.17) ─────────────────────────
//   일정관리 EventSync.decide · 할일관리 TodoSync.decide 와 같은 규칙을 쓰기 위한 값.
//   `meta.domains` 가 있으면 **그 영역에 적힌 시각만** 본다(다른 영역의 시각으로 대신하지 않는다).
//   `meta.domains` 자체가 없는 예전 저장분만 문서 시각(meta.updatedAt)을 쓴다.
inline std::string DomainOwnStamp(const Json& doc, const std::string& key) {
    const Json& meta = doc["meta"];
    if (!meta.isObject()) return std::string();
    const Json& domains = meta["domains"];
    if (!domains.isObject()) return std::string();
    return domains[key].asString();
}

inline std::string DomainCompareStamp(const Json& doc, const std::string& key) {
    const Json& meta = doc["meta"];
    if (meta.isObject() && meta["domains"].isObject()) return DomainOwnStamp(doc, key);
    return meta.isObject() ? meta["updatedAt"].asString() : std::string();
}

// 그 영역에 보이는 내용이 있는가 — 시각 표시가 둘 다 없는 예전 저장분을 가릴 때 쓴다.
inline bool HasVisibleEvents(const Json& doc) {
    const Json& events = doc["events"];
    if (!events.isArray()) return false;
    for (const auto& e : events.items()) {
        if (!EventIsValid(e)) continue;
        if (!e["id"].asString().empty() && IsDeleted(doc, e["id"].asString())) continue;
        return true;
    }
    return false;
}

inline bool HasTodos(const Json& doc) {
    const Json& todos = doc["todos"];
    if (!todos.isArray()) return false;
    for (const auto& t : todos.items()) {
        if (!t.isObject()) continue;
        if (!t["text"].asString().empty()) return true;
    }
    return false;
}

// 원격 문서를 바탕으로 events·eventCategories·deletedEvents 만 갈아 끼운 사본을 만든다.
//   · 다른 영역(todos·memos·ledger·settings·기타)은 원격 것을 **그대로** 둔다.
inline Json MergeEventsIntoRemote(const Json& remote, const Json& local, const std::string& stamp) {
    Json base = remote.isObject() ? remote : Json::Object();
    base.set("events", EventsWithoutTombstones(local));
    if (local.has("eventCategories")) base.set("eventCategories", local["eventCategories"]);
    if (local.has("deletedEvents")) base.set("deletedEvents", local["deletedEvents"]);
    TouchEvents(&base, stamp);
    if (!base.has("version")) base.set("version", Json("1.16"));
    return base;
}

// ── v1.0.16: 영역별 합치기 ────────────────────────
//   올릴 때는 **서버 문서를 바탕**으로, 이 PC 에서 바꾼 영역만 갈아 끼운다.
//   그래서 할 일만 바꿨는데 일정이 지워지거나, 그 반대가 되지 않는다.
struct DomainPush {
    bool events = false;
    bool todos = false;
    bool memos = false;            // v1.0.42 — 메모(memos·memoTrash·memoKinds)
    std::string eventsStamp;
    std::string todosStamp;
    std::string memosStamp;
    bool memosLocalNewer = true;   // v1.0.42 — 메모 영역 시각이 이 PC 쪽이 더 새롭거나 같음
};

// ── v1.0.17: 분류 목록 합치기 ─────────────────────────────
//   일정수첩 sMergeEventCategoryLists · 일정관리 Categories.merge 와 같은 규칙.
//     · id 로 합집합. 어느 쪽이든 deleted 표시가 있으면 지운 것으로 본다(지운 표시가 이긴다).
//     · 양쪽에 있으면 `updatedAt` 이 더 새 쪽을 남긴다(같으면 원격).
//     · 순서: 살아 있는 분류의 updatedAt 이 가장 최근인 쪽의 배열 순서를 먼저, 나머지를 뒤에.
//             지운 표시는 맨 뒤(같으면 원격 순서).
//   그래서 폰에서 바꾼 분류 색·이름이 이 PC 의 올리기 때문에 되돌아가지 않는다.
struct EventCatEntry {
    std::string id;
    std::string updated;
    bool deleted = false;
    Json value;
};

inline std::vector<EventCatEntry> ReadEventCatEntries(const Json& list) {
    std::vector<EventCatEntry> out;
    if (!list.isArray()) return out;
    for (const auto& c : list.items()) {
        if (!c.isObject()) continue;
        EventCatEntry e;
        e.id = c["id"].asString();
        if (e.id.empty()) continue;
        bool dup = false;
        for (const auto& prev : out) {
            if (prev.id == e.id) dup = true;
        }
        if (dup) continue;
        e.updated = c["updatedAt"].asString();
        e.deleted = c["deleted"].asBool();
        e.value = c;
        out.push_back(e);
    }
    return out;
}

inline Json MergeEventCategories(const Json& localList, const Json& remoteList) {
    const std::vector<EventCatEntry> local = ReadEventCatEntries(localList);
    const std::vector<EventCatEntry> remote = ReadEventCatEntries(remoteList);
    Json out = Json::Array();
    if (local.empty() && remote.empty()) return out;

    auto deadOf = [&](const std::string& id) {
        for (const auto& c : local) {
            if (c.id == id && c.deleted) return true;
        }
        for (const auto& c : remote) {
            if (c.id == id && c.deleted) return true;
        }
        return false;
    };
    // 1) id 별로 합친다 — 원격 순서를 기본으로, 이 PC 것도 함께.
    std::vector<EventCatEntry> merged;
    std::vector<std::string> order;
    for (const auto& c : remote) {
        order.push_back(c.id);
        merged.push_back(c);
    }
    for (const auto& c : local) {
        bool found = false;
        for (auto& m : merged) {
            if (m.id != c.id) continue;
            found = true;
            if (c.updated > m.updated) {
                // v1.0.28 — 표시 순서(priority): 이 키를 모르는 앱(폰 일정수첩·일정관리)이 새로 쓴
                //   분류 객체에는 이 키가 없다. 그런 객체가 이기더라도 **한쪽에 있던 값을 살린다** —
                //   우선순위 설정이 폰에서 일정 하나 고쳤다는 이유로 사라지지 않게.
                const bool carryPrio = !c.value.has("priority") && m.value.has("priority");
                const Json oldPrio = carryPrio ? m.value["priority"] : Json();
                m = c;
                if (carryPrio) m.value.set("priority", oldPrio);
            } else if (!m.value.has("priority") && c.value.has("priority")) {
                m.value.set("priority", c.value["priority"]);
            }
            break;
        }
        if (!found) {
            order.push_back(c.id);
            merged.push_back(c);
        }
    }
    // 2) 지운 표시가 어느 쪽에든 있으면 지운 것으로
    for (auto& m : merged) {
        if (!deadOf(m.id)) continue;
        if (!m.deleted) {
            m.value.set("deleted", Json(true));
            m.deleted = true;
        }
    }
    // 3) 순서 — 살아 있는 분류의 updatedAt 이 가장 최근인 쪽의 배열 순서를 먼저
    auto newestLive = [](const std::vector<EventCatEntry>& list) {
        std::string m;
        for (const auto& c : list) {
            if (c.deleted) continue;
            if (c.updated > m) m = c.updated;
        }
        return m;
    };
    const std::string ls = newestLive(local);
    const std::string rs = newestLive(remote);
    const std::vector<EventCatEntry>& base = (ls > rs) ? local : remote;
    const std::vector<EventCatEntry>& other = (ls > rs) ? remote : local;
    std::vector<std::string> rank;
    for (const auto& c : base) {
        if (c.deleted) continue;
        if (std::find(rank.begin(), rank.end(), c.id) == rank.end()) rank.push_back(c.id);
    }
    for (const auto& c : other) {
        if (c.deleted) continue;
        if (std::find(rank.begin(), rank.end(), c.id) == rank.end()) rank.push_back(c.id);
    }
    auto rankOf = [&](const std::string& id) {
        for (size_t i = 0; i < rank.size(); i++) {
            if (rank[i] == id) return static_cast<int>(i);
        }
        return 1000;
    };
    std::stable_sort(merged.begin(), merged.end(), [&](const EventCatEntry& a, const EventCatEntry& b) {
        if (a.deleted != b.deleted) return !a.deleted;   // 살아 있는 분류가 앞, 지운 표시는 뒤
        return rankOf(a.id) < rankOf(b.id);
    });
    for (const auto& m : merged) out.push(m.value);
    return out;
}

// v1.0.19 — 분류 병합은 영역을 가리지 않는다. 같은 규칙(id 합집합 · 지운 표시가 이김 ·
//   updatedAt 이 새 쪽)을 일정 분류(eventCategories)와 할 일 분류(todoCategories)에 함께 쓴다.
inline Json MergeCategoryList(const Json& localList, const Json& remoteList) {
    return MergeEventCategories(localList, remoteList);
}

// ── v1.0.42: 메모 영역 합치기 ───────────────────────────────
//   일정수첩(웹) · 메모관리(폰) 와 같은 문서 모양(`memos` · `memoTrash` · `memoKinds`)을
//   **id 기준 양방향 병합**한다. 다른 앱이 고친 메모를 이 PC 의 낡은 사본이 덮어쓰지 않게.
//     · 같은 id → `updatedAt` 이 더 새 쪽(Last-Write-Wins). 같으면 최신 영역 쪽.
//     · 지운 메모는 `memoTrash` tombstone(deletedAt)으로 — 살아 있는 사본보다 새로 지운 것이면 이긴다.
//     · 최신 영역 쪽에 그 id 가 살아 있으면(되살리기·복구) tombstone 보다 산 쪽이 이긴다.
//     · 보관함은 id 로 합집합, 같은 id 는 더 늦게 지운 쪽.
//     · 모르는 필드는 고른 객체를 통째로 쓰므로 그대로 보존된다.
struct MemoMergeStat {
    int local = 0;
    int remoteOnly = 0;
    int tookRemoteNewer = 0;
    int keptLocalSameId = 0;
    int droppedDeleted = 0;
    int restored = 0;
    int trashed = 0;
};

inline void MergeMemoDomainInto(Json* base, const Json& local, const Json& remote,
                                bool localSideNewer, const std::string& stamp,
                                MemoMergeStat* stat = nullptr) {
    if (!base) return;
    struct Entry {
        std::string id;
        Json value;
    };
    auto collect = [](const Json& doc, const char* key) {
        std::vector<Entry> out;
        const Json& arr = doc[key];
        if (!arr.isArray()) return out;
        for (const auto& v : arr.items()) {
            if (!MemoFromJson(v, nullptr)) continue;
            const std::string id = v["id"].asString();
            bool dup = false;
            for (const auto& e : out) {
                if (e.id == id) dup = true;
            }
            if (dup) continue;
            out.push_back(Entry{id, v});
            if (out.size() >= kMemoMax) break;
        }
        return out;
    };
    auto findIn = [](const std::vector<Entry>& list, const std::string& id) -> const Json* {
        for (const auto& e : list) {
            if (e.id == id) return &e.value;
        }
        return nullptr;
    };
    const std::vector<Entry> lLive = collect(local, "memos");
    const std::vector<Entry> rLive = collect(remote, "memos");
    const std::vector<Entry> lTrash = collect(local, kMemoTrashKey);
    const std::vector<Entry> rTrash = collect(remote, kMemoTrashKey);

    // 살아 있는 id 순서 — 이 PC 목록 먼저, 서버에만 있는 것 뒤에.
    std::vector<std::string> order;
    for (const auto& e : lLive) order.push_back(e.id);
    for (const auto& e : rLive) {
        if (std::find(order.begin(), order.end(), e.id) == order.end()) order.push_back(e.id);
    }

    Json liveOut = Json::Array();
    std::vector<std::string> liveIds;
    auto trashPick = [&](const std::string& id) -> const Json* {
        const Json* lt = findIn(lTrash, id);
        const Json* rt = findIn(rTrash, id);
        if (!lt) return rt;
        if (!rt) return lt;
        const int c = StampCompare((*lt)["deletedAt"].asString(), (*rt)["deletedAt"].asString());
        if (c > 0) return lt;
        if (c < 0) return rt;
        return localSideNewer ? lt : rt;
    };
    for (const auto& id : order) {
        const Json* ll = findIn(lLive, id);
        const Json* rl = findIn(rLive, id);
        const Json* chosen = nullptr;
        if (ll && rl) {
            const int c = StampCompare((*ll)["updatedAt"].asString(), (*rl)["updatedAt"].asString());
            if (c > 0) {
                chosen = ll;
                if (stat) stat->keptLocalSameId++;
            } else if (c < 0) {
                chosen = rl;
                if (stat) stat->tookRemoteNewer++;
            } else {
                chosen = localSideNewer ? ll : rl;
                if (stat) {
                    if (localSideNewer) stat->keptLocalSameId++;
                    else stat->tookRemoteNewer++;
                }
            }
        } else if (ll) {
            chosen = ll;
            if (stat) stat->local++;
        } else if (rl) {
            chosen = rl;
            if (stat) stat->remoteOnly++;
        }
        if (!chosen) continue;
        const Json* tomb = trashPick(id);
        bool keepLive = true;
        if (tomb) {
            const bool liveOnNewerSide = localSideNewer ? (ll != nullptr) : (rl != nullptr);
            if (liveOnNewerSide) {
                if (stat) stat->restored++;          // 최신 쪽에서 되살린 메모 — tombstone 을 걷는다
            } else if (StampCompare((*tomb)["deletedAt"].asString(),
                                    (*chosen)["updatedAt"].asString()) >= 0) {
                keepLive = false;                    // 지운 것이 더 새롭다 — 지운 표시가 이긴다
                if (stat) stat->droppedDeleted++;
            } else {
                if (stat) stat->restored++;
            }
        }
        if (!keepLive) continue;
        if (liveOut.size() >= kMemoMax) continue;
        liveOut.push(*chosen);
        liveIds.push_back(id);
    }

    // 보관함 — 살아 있는 id 는 빼고, id 로 합쳐 더 늦게 지운 것을 남긴다.
    std::vector<std::string> trashOrder;
    for (const auto& e : lTrash) trashOrder.push_back(e.id);
    for (const auto& e : rTrash) {
        if (std::find(trashOrder.begin(), trashOrder.end(), e.id) == trashOrder.end()) {
            trashOrder.push_back(e.id);
        }
    }
    std::vector<Entry> trashOut;
    for (const auto& id : trashOrder) {
        if (std::find(liveIds.begin(), liveIds.end(), id) != liveIds.end()) continue;
        const Json* t = trashPick(id);
        if (!t) continue;
        trashOut.push_back(Entry{id, *t});
        if (trashOut.size() >= kMemoTrashMax) break;
    }
    std::stable_sort(trashOut.begin(), trashOut.end(), [](const Entry& a, const Entry& b) {
        const int c = StampCompare(a.value["deletedAt"].asString(), b.value["deletedAt"].asString());
        if (c != 0) return c > 0;
        return a.id > b.id;
    });
    if (stat) stat->trashed = static_cast<int>(trashOut.size());

    const bool hasMemosKey = local.has("memos") || remote.has("memos") || liveOut.size() > 0;
    if (hasMemosKey) base->set("memos", liveOut);
    const bool hasTrashKey = local.has(kMemoTrashKey) || remote.has(kMemoTrashKey) ||
                             !trashOut.empty();
    if (hasTrashKey) {
        Json trashArr = Json::Array();
        for (const auto& e : trashOut) trashArr.push(e.value);
        base->set(kMemoTrashKey, trashArr);
    }
    if (local.has("memoKinds") || remote.has("memoKinds")) {
        base->set("memoKinds", MergeCategoryList(local["memoKinds"], remote["memoKinds"]));
    }
    if (!stamp.empty()) TouchMemos(base, stamp);
}

inline std::string MemosContentText(const Json& doc) {
    std::vector<std::string> lines;
    const Json& arr = doc["memos"];
    if (arr.isArray()) {
        for (const auto& m : arr.items()) {
            if (!MemoFromJson(m, nullptr)) continue;
            lines.push_back("m|" + m["id"].asString() + "|" + m["updatedAt"].asString() + "|" +
                            m["text"].asString() + "|" + m["title"].asString() + "|" +
                            m["body"].asString() + "|" + (m["pinned"].asBool() ? "1" : "0"));
        }
    }
    const Json& tr = doc[kMemoTrashKey];
    if (tr.isArray()) {
        for (const auto& t : tr.items()) {
            if (!MemoFromJson(t, nullptr)) continue;
            lines.push_back("t|" + t["id"].asString() + "|" + t["deletedAt"].asString());
        }
    }
    std::sort(lines.begin(), lines.end());
    std::string out;
    for (const auto& l : lines) {
        out += l;
        out.push_back('\n');
    }
    return out;
}

inline bool SameMemosContent(const Json& a, const Json& b) {
    return MemosContentText(a) == MemosContentText(b);
}

inline Json MergeDomainsIntoRemote(const Json& remote, const Json& local, const DomainPush& push,
                                   EventMergeStat* stat = nullptr,
                                   const EventMergeOptions& opt = EventMergeOptions()) {
    Json base = remote.isObject() ? remote : Json::Object();
    if (push.events) {
        // v1.0.18 — id 로 합친다: 서버에만 있는 일정을 지우지 않는다(이 PC 것 우선, 지운 표시가 이김).
        //   v1.0.23 — id 가 겹칠 때는 EventMergeOptions 규칙(이 PC 시각이 더 최근이거나, 이 PC 에서
        //   실제로 고친 id 만 이 PC 것)을 따른다. 폰에서 고친 내용이 낡은 사본으로 돌아가지 않게.
        const Json tombs = MergeTombstones(local["deletedEvents"], remote["deletedEvents"]);
        base.set("events", MergeEventListById(local["events"], remote["events"], tombs, stat, opt));
        // 분류는 id 로 합친다 — 폰·웹에서 바꾼 이름·색·지운 표시가 이 PC 의 올리기로 되돌아가지 않게.
        if (local.has("eventCategories") || remote.has("eventCategories")) {
            base.set("eventCategories",
                     MergeEventCategories(local["eventCategories"], remote["eventCategories"]));
        }
        base.set("deletedEvents", tombs);
        TouchEvents(&base, push.eventsStamp);
    }
    if (push.todos) {
        if (local.has("todos")) {
            base.set("todos", local["todos"]);
        } else {
            base.set("todos", Json::Array());
        }
        // v1.0.38 — 보관함(todoTrash)은 할 일과 같은 영역이다. 이 PC 에 키가 있으면 이 PC 보관함을
        //   올린다(영구 삭제·전체 비우기가 다른 기기에서 되살아나지 않게 — 할일관리 TodoSync 와 같다).
        if (local.has(kTodoTrashKey)) {
            base.set(kTodoTrashKey, TodoTrashArrayFrom(local));
        }
        // v1.0.19 — 할 일 분류도 id 로 합친다. 폰·웹에서 지운 분류(tombstone)가
        //   이 PC 의 올리기로 되살아나지 않고, 폰에서 바꾼 이름·색도 되돌아가지 않는다.
        if (local.has("todoCategories") || remote.has("todoCategories")) {
            base.set("todoCategories",
                     MergeCategoryList(local["todoCategories"], remote["todoCategories"]));
        }
        TouchTodos(&base, push.todosStamp);
    }
    if (push.memos) {
        // v1.0.42 — id 기준 LWW + tombstone 양방향 병합. 다른 앱(폰·웹)이 고친 메모를 덮어쓰지 않는다.
        MergeMemoDomainInto(&base, local, remote, push.memosLocalNewer, push.memosStamp);
    }
    if (!base.has("version")) base.set("version", Json("1.16"));
    return base;
}

// 원격 문서의 events 를 받아들인다(tombstone 에 있는 id 는 받지 않는다).
//   돌려주는 값: 실제로 버린(되살아나려던) 일정 수
inline int AdoptRemoteEvents(Json* local, const Json& remote) {    if (!local || !remote.isObject()) return 0;
    int dropped = 0;
    Json events = Json::Array();
    const Json& re = remote["events"];
    if (re.isArray()) {
        for (const auto& e : re.items()) {
            if (!e.isObject()) continue;
            std::string id = e["id"].asString();
            if (!id.empty() && IsDeleted(*local, id)) {
                dropped++;
                continue;
            }
            events.push(e);
        }
    }
    local->set("events", events);
    // 분류는 합친다 — 이 PC 에서 지운 분류(tombstone)가 서버의 예전 목록에서 되살아나지 않게.
    if (remote.has("eventCategories") || local->has("eventCategories")) {
        local->set("eventCategories",
                   MergeEventCategories((*local)["eventCategories"], remote["eventCategories"]));
    }
    // 원격에 있는데 우리가 모르는 영역도 통째로 보관한다(나중에 쓸 수 있게).
    for (const auto& kv : remote.members()) {
        const std::string& k = kv.first;
        if (k == "events" || k == "eventCategories" || k == "meta" || k == "deletedEvents") continue;
        local->set(k, kv.second);
    }
    std::string stamp = EventsStamp(remote);
    if (!stamp.empty()) TouchEvents(local, stamp);
    return dropped;
}

// ── v1.0.16: 문서 통째로 받기(events·todos·기타 모든 영역) ─────────
//   지운 일정 tombstone 은 우리 것을 그대로 둔다(되살아나지 않게).
inline int AdoptRemoteDoc(Json* local, const Json& remote) {
    if (!local || !remote.isObject()) return 0;
    const int dropped = AdoptRemoteEvents(local, remote);
    if (remote.has("todos")) {
        local->set("todos", remote["todos"]);
    } else {
        local->set("todos", Json::Array());
    }
    // 할 일 분류 — 이 PC 에서 지운 분류(tombstone)가 서버의 예전 목록에서 되살아나지 않게 합친다.
    if (remote.has("todoCategories") || local->has("todoCategories")) {
        local->set("todoCategories",
                   MergeCategoryList((*local)["todoCategories"], remote["todoCategories"]));
    }
    // v1.0.38 — 보관함(todoTrash). 원격이 키를 갖고 있으면 원격 보관함을 따르고,
    //   원격이 이 기능을 모르는 문서(키 없음)면 이 PC 보관함을 목록과 겹치지 않게 살린다.
    AdoptTodoTrashFromRemote(local, remote);
    // v1.0.42 — 메모: 원격이 키를 갖고 있으면 그대로 받고, 키가 없으면(모르는 앱이 떨어뜨림) 이 PC 것을 지킨다.
    if (remote.has("memos")) {
        local->set("memos", remote["memos"]);
    }
    if (remote.has("memoKinds") || local->has("memoKinds")) {
        local->set("memoKinds", MergeCategoryList((*local)["memoKinds"], remote["memoKinds"]));
    }
    AdoptMemoTrashFromRemote(local, remote);
    if (remote.has("meta")) local->set("meta", remote["meta"]);
    return dropped;
}

// ── 일정 추가·삭제 ───────────────────────────────────
// v1.0.38 — 일정 알림(일정수첩 v1.18 · 일정관리 v1.2.1 과 같은 `events[].reminder`).
//   일정 시작 **몇 분 전**에 알릴지 — 정수 분(0 = 정각, 10 · 30 · 60 · 1440 …), 최대 30일.
//   -1 은 알림 없음. 문서에 값이 없거나 null·빈 글자여도 알림 없음이다.
constexpr int kReminderNone = -1;
constexpr int kReminderMaxMinutes = 30 * 24 * 60;

inline int NormalizeReminderMinutes(const Json& raw) {
    long long n = -1;
    if (raw.isNumber()) {
        n = raw.asInt(-1);
    } else if (raw.isString()) {
        const std::string v = TrimTodo(raw.asString());
        if (v.empty()) return kReminderNone;
        for (char c : v) {
            if (c < '0' || c > '9') return kReminderNone;
        }
        n = std::atoll(v.c_str());
    }
    if (n < 0 || n > kReminderMaxMinutes) return kReminderNone;
    return static_cast<int>(n);
}

struct EventInput {
    std::string title;
    std::string date;      // YYYY-MM-DD
    std::string endDate;   // 비었으면 하루
    std::string time;      // "HH:MM" 또는 빈 값(종일)
    std::string endTime;   // "HH:MM" 또는 빈 값(끝 시각 없음)
    std::string kind = "work";
    std::string memo;
    std::string rrule;     // 비었으면 반복 안 함
    bool important = false;
    int reminder = kReminderNone;   // v1.0.38 — 시작 몇 분 전 알림(-1 = 없음)
};

// ── 반복(RRULE) 만들기 — 화면·테스트·미리보기가 같은 함수를 쓴다 ────────────
//   일정수첩(웹)·일정관리(폰)와 같은 모양으로 낸다: FREQ=…;INTERVAL=…;BYDAY=…
//   mode: none / daily / weekly / biweekly / monthly / yearly
inline const char* kRepeatModes[6] = {"none", "daily", "weekly", "biweekly", "monthly", "yearly"};
inline const wchar_t* RepeatLabelKo(const std::string& mode) {
    if (mode == "daily") return L"매일";
    if (mode == "weekly") return L"매주";
    if (mode == "biweekly") return L"격주";
    if (mode == "monthly") return L"매월";
    if (mode == "yearly") return L"매년";
    return L"반복 안 함";
}

inline std::string BuildRrule(const std::string& mode, const Date& start) {
    if (mode == "daily") return "FREQ=DAILY";
    if (mode == "weekly" || mode == "biweekly") {
        static const char* kByDay[7] = {"SU", "MO", "TU", "WE", "TH", "FR", "SA"};
        int wd = WeekdayOf(start);
        if (wd < 0 || wd > 6) wd = 0;
        std::string s = "FREQ=WEEKLY;";
        if (mode == "biweekly") s += "INTERVAL=2;";
        s += "BYDAY=";
        s += kByDay[wd];
        return s;
    }
    if (mode == "monthly") return "FREQ=MONTHLY";
    if (mode == "yearly") return "FREQ=YEARLY";
    return std::string();
}

inline bool IsRepeatMode(const std::string& mode) {
    for (const char* m : kRepeatModes) {
        if (mode == m) return true;
    }
    return false;
}

// ── v1.0.45: 반복 설정(화면 값) ↔ RRULE — 웹 일정수첩 sRruleBuild 와 같은 문자열 ──
//   endMode: never(계속 반복) / until(종료 날짜) / count(횟수)
inline const char* kRepeatEndModes[3] = {"never", "until", "count"};
struct RepeatSettings {
    std::string mode = "none";      // none/daily/weekly/biweekly/monthly/yearly
    std::vector<int> byday;         // 0=일 … 6=토 (매주·격주)
    std::string endMode = "never";  // never / until / count
    std::string until;              // YYYY-MM-DD
    int count = 0;                  // 2..100 (빌드는 2..200 까지 받는다)
};

// UNTIL 값 — 종일은 YYYYMMDD, 시간 일정은 그날 23:59:59(현지)를 UTC 일시로(웹 sRruleUntilUtc 와 같음).
inline std::string RruleUntilValue(const std::string& isoDate, bool timed) {
    if (!IsIsoDate(isoDate)) return std::string();
    const std::string compact = isoDate.substr(0, 4) + isoDate.substr(5, 2) + isoDate.substr(8, 2);
    if (!timed) return compact;
    std::tm tmv{};
    tmv.tm_year = atoi(isoDate.substr(0, 4).c_str()) - 1900;
    tmv.tm_mon = atoi(isoDate.substr(5, 2).c_str()) - 1;
    tmv.tm_mday = atoi(isoDate.substr(8, 2).c_str());
    tmv.tm_hour = 23;
    tmv.tm_min = 59;
    tmv.tm_sec = 59;
    tmv.tm_isdst = -1;
    const std::time_t t = std::mktime(&tmv);
    if (t == static_cast<std::time_t>(-1)) return compact;
    std::tm g{};
#if defined(_WIN32)
    gmtime_s(&g, &t);
#else
    gmtime_r(&t, &g);
#endif
    char buf[32];
    snprintf(buf, sizeof(buf), "%04d%02d%02dT%02d%02d%02dZ", g.tm_year + 1900, g.tm_mon + 1, g.tm_mday,
             g.tm_hour, g.tm_min, g.tm_sec);
    return buf;
}

// 반복 설정 → RRULE. 웹 일정수첩 sRruleBuild 와 같은 차례( FREQ;INTERVAL;BYDAY;BYMONTHDAY;COUNT/UNTIL ).
inline std::string BuildRruleFor(const RepeatSettings& s, const Date& start, bool timed = false) {
    std::string out;
    if (s.mode == "daily") {
        out = "FREQ=DAILY";
    } else if (s.mode == "weekly" || s.mode == "biweekly") {
        static const char* kCodes[7] = {"SU", "MO", "TU", "WE", "TH", "FR", "SA"};
        std::vector<int> days;
        for (int d : s.byday) {
            if (d >= 0 && d <= 6 && std::find(days.begin(), days.end(), d) == days.end()) days.push_back(d);
        }
        // 시작 날짜 요일은 첫 회차이므로 늘 포함한다
        if (start.valid() && std::find(days.begin(), days.end(), WeekdayOf(start)) == days.end()) {
            days.push_back(WeekdayOf(start));
        }
        if (days.empty()) return std::string();
        std::sort(days.begin(), days.end());
        out = "FREQ=WEEKLY";
        if (s.mode == "biweekly") out += ";INTERVAL=2";
        out += ";BYDAY=";
        for (size_t i = 0; i < days.size(); i++) {
            if (i) out += ",";
            out += kCodes[days[i]];
        }
    } else if (s.mode == "monthly") {
        out = "FREQ=MONTHLY;BYMONTHDAY=" + std::to_string(start.valid() ? start.d : 1);
    } else if (s.mode == "yearly") {
        out = "FREQ=YEARLY";
    } else {
        return std::string();   // none(또는 모르는 값)
    }
    if (s.endMode == "count") {
        int n = s.count;
        if (n < 2) n = 2;
        if (n > 200) n = 200;
        out += ";COUNT=" + std::to_string(n);
    } else if (s.endMode == "until" && IsIsoDate(s.until)) {
        const std::string v = RruleUntilValue(s.until, timed);
        if (!v.empty()) out += ";UNTIL=" + v;
    }
    return out;
}

// 저장된 RRULE → 반복 설정(화면 값)
inline RepeatSettings RepeatSettingsFromRrule(const std::string& raw, const Date& start = Date()) {
    RepeatSettings s;
    const Rrule r = ParseRrule(raw);
    if (!r.active) return s;
    if (r.freq == "DAILY") s.mode = "daily";
    else if (r.freq == "WEEKLY") s.mode = (r.interval >= 2) ? "biweekly" : "weekly";
    else if (r.freq == "MONTHLY") s.mode = "monthly";
    else if (r.freq == "YEARLY") s.mode = "yearly";
    s.byday = r.byday;
    if ((s.mode == "weekly" || s.mode == "biweekly") && s.byday.empty() && start.valid()) {
        s.byday.push_back(WeekdayOf(start));
    }
    if (r.count > 0) {
        s.endMode = "count";
        s.count = r.count;
    } else if (!r.until.empty()) {
        s.endMode = "until";
        s.until = r.until;
    }
    return s;
}

// 우리 편집기(없음/매일/매주/격주/매월/매년 + 요일·UNTIL·COUNT)로 다 나타낼 수 있는 RRULE 인가.
//   구글의 특수 규칙(BYSETPOS·BYMONTH·서수 BYDAY · WKST · INTERVAL=3 등)은 false —
//   손대지 않았을 때 원문을 그대로 보존하는 데 쓴다.
inline bool RruleIsSimpleEditable(const std::string& raw, const Date& start = Date()) {
    std::string s = raw;
    if (s.rfind("RRULE:", 0) == 0) s = s.substr(6);
    std::string clean;
    for (char c : s) {
        if (c == ' ' || c == '\t' || c == '\r' || c == '\n') continue;
        clean.push_back(c);
    }
    if (clean.empty()) return true;
    auto allDigits = [](const std::string& x) {
        if (x.empty()) return false;
        for (char c : x) {
            if (c < '0' || c > '9') return false;
        }
        return true;
    };
    bool ok = true;
    bool seenFreq = false, seenInterval = false, seenByday = false, seenUntil = false, seenCount = false,
         seenMonthday = false;
    std::string freq;
    int interval = 1;
    size_t pos = 0;
    while (pos <= clean.size() && ok) {
        size_t end = clean.find(';', pos);
        if (end == std::string::npos) end = clean.size();
        const std::string part = clean.substr(pos, end - pos);
        pos = end + 1;
        const size_t eq = part.find('=');
        if (part.empty() || eq == std::string::npos || eq == 0 || eq + 1 >= part.size()) {
            ok = false;
            break;
        }
        const std::string k = part.substr(0, eq);
        const std::string v = part.substr(eq + 1);
        if (k == "FREQ") {
            if (seenFreq || !(v == "DAILY" || v == "WEEKLY" || v == "MONTHLY" || v == "YEARLY")) {
                ok = false;
                break;
            }
            seenFreq = true;
            freq = v;
        } else if (k == "INTERVAL") {
            if (seenInterval || !allDigits(v)) {
                ok = false;
                break;
            }
            seenInterval = true;
            interval = atoi(v.c_str());
        } else if (k == "BYDAY") {
            if (seenByday) {
                ok = false;
                break;
            }
            seenByday = true;
            bool any = false;
            bool bad = false;
            size_t p = 0;
            while (p <= v.size()) {
                size_t e = v.find(',', p);
                if (e == std::string::npos) e = v.size();
                const std::string code = v.substr(p, e - p);
                if (code.size() != 2 || DayCodeOf(code) < 0) {
                    bad = true;
                    break;
                }
                any = true;
                p = e + 1;
                if (e == v.size()) break;
            }
            if (bad || !any) {
                ok = false;
                break;
            }
        } else if (k == "UNTIL") {
            if (seenUntil) {
                ok = false;
                break;
            }
            seenUntil = true;
            bool good = (v.size() == 8) ||
                        (v.size() == 16 && v[8] == 'T' && (v[15] == 'Z' || v[15] == 'z'));
            if (good) {
                for (size_t i = 0; i < 8; i++) {
                    if (v[i] < '0' || v[i] > '9') good = false;
                }
                if (v.size() == 16) {
                    for (size_t i = 9; i < 15; i++) {
                        if (v[i] < '0' || v[i] > '9') good = false;
                    }
                }
            }
            if (good) {
                const std::string iso = v.substr(0, 4) + "-" + v.substr(4, 2) + "-" + v.substr(6, 2);
                if (!IsIsoDate(iso)) good = false;
            }
            if (!good) {
                ok = false;
                break;
            }
        } else if (k == "COUNT") {
            if (seenCount || !allDigits(v)) {
                ok = false;
                break;
            }
            seenCount = true;
            const int n = atoi(v.c_str());
            if (n < 2 || n > 200) ok = false;
        } else if (k == "BYMONTHDAY") {
            if (seenMonthday || !allDigits(v)) {
                ok = false;
                break;
            }
            seenMonthday = true;
            const int d = atoi(v.c_str());
            if (d < 1 || d > 31) ok = false;
            if (start.valid() && d != start.d) ok = false;
        } else {
            ok = false;   // WKST·BYSETPOS·BYMONTH 등 — 모르는 규칙은 손대지 않는다
            break;
        }
        if (end == clean.size()) break;
    }
    if (!ok || !seenFreq) return false;
    if (seenByday && freq != "WEEKLY") return false;
    if (seenMonthday && freq != "MONTHLY") return false;
    if (seenUntil && seenCount) return false;
    if (seenInterval) {
        if (freq == "WEEKLY") {
            if (interval != 1 && interval != 2) return false;
        } else if (interval != 1) {
            return false;
        }
    }
    return true;
}

// 편집 창이 저장할 RRULE 을 정한다 — 원문 보존(특수 RRULE·손대지 않은 규칙) 규칙을 한 곳에 모은다.
//   · editing 이고 원문이 있으며 손대지 않았을 때: 단순 규칙은 시작 날짜를 그대로 두었으면 원문 그대로,
//     특수한 규칙(구글 등)은 날짜를 바꿔도 원문 그대로 보존한다.
//   · 아니면 지금 설정으로 새로 만든다(mode 가 none 이면 빈 문자열).
inline std::string ResolveEditedRrule(const std::string& original, bool editing, bool touched,
                                      const Date& start, const std::string& originalDate,
                                      const RepeatSettings& rs, bool timed = false) {
    const bool simpleOriginal = original.empty() || RruleIsSimpleEditable(original, start);
    const bool dateKept = FormatIso(start) == originalDate;
    if (editing && !original.empty() && !touched && (!simpleOriginal || dateKept)) return original;
    if (rs.mode == "none") return std::string();
    return BuildRruleFor(rs, start, timed);
}

inline std::string RepeatWeekdayKo(int wd) {
    static const char* k[7] = {"일", "월", "화", "수", "목", "금", "토"};
    return (wd >= 0 && wd < 7) ? k[wd] : "";
}

// 반복 설정 한 줄 요약 — "매주 월·수 · 계속 반복"
inline std::string RepeatSummaryKo(const RepeatSettings& s, const Date& start) {
    if (s.mode == "none") return "반복 안 함";
    std::string head;
    if (s.mode == "daily") {
        head = "매일";
    } else if (s.mode == "weekly" || s.mode == "biweekly") {
        std::vector<int> days;
        for (int d : s.byday) {
            if (d >= 0 && d <= 6 && std::find(days.begin(), days.end(), d) == days.end()) days.push_back(d);
        }
        if (start.valid() && std::find(days.begin(), days.end(), WeekdayOf(start)) == days.end()) {
            days.push_back(WeekdayOf(start));
        }
        std::sort(days.begin(), days.end());
        std::string names;
        for (size_t i = 0; i < days.size(); i++) {
            if (i) names += "·";
            names += RepeatWeekdayKo(days[i]);
        }
        head = (s.mode == "biweekly" ? "격주" : "매주");
        if (!names.empty()) head += " " + names;
    } else if (s.mode == "monthly") {
        head = "매월 " + std::to_string(start.valid() ? start.d : 1) + "일";
    } else if (s.mode == "yearly") {
        head = start.valid() ? ("매년 " + std::to_string(start.m) + "월 " + std::to_string(start.d) + "일")
                             : "매년";
    }
    std::string tail;
    if (s.endMode == "count" && s.count >= 2) tail = " · 총 " + std::to_string(s.count) + "회";
    else if (s.endMode == "until" && IsIsoDate(s.until)) tail = " · " + s.until + "까지";
    else tail = " · 계속 반복";
    return head + tail;
}

// 현재 설정으로 만들어지는 일정의 미리보기 1줄 — 요약 + 다음 회차 3개
inline std::string RepeatPreview(const RepeatSettings& s, const Date& start, bool timed = false) {
    if (s.mode == "none") return "반복 안 함";
    std::string line = RepeatSummaryKo(s, start);
    if (!start.valid()) return line;
    const Rrule r = ParseRrule(BuildRruleFor(s, start, timed));
    const std::vector<Date> dates = RruleOccurrenceDates(start, r, AddDays(start, 800), 4);
    if (dates.empty()) {
        line += " — 회차 없음";
        return line;
    }
    line += " — ";
    const size_t show = dates.size() > 3 ? 3 : dates.size();
    for (size_t i = 0; i < show; i++) {
        if (i) line += ", ";
        line += std::to_string(dates[i].m) + "/" + std::to_string(dates[i].d) + "(" +
                RepeatWeekdayKo(WeekdayOf(dates[i])) + ")";
    }
    if (dates.size() > 3) line += " …";
    return line;
}

// ── v1.0.45: 이 회차만 빼기(exdates) — 웹 일정수첩과 같은 규약 ──────────────
//   머리 일정의 `exdates`: 빼는 회차의 날짜 배열 ["YYYY-MM-DD", …] (오름차순·중복 없음).
inline std::vector<std::string> ReadExdates(const Json& e) {
    std::vector<std::string> out;
    const Json& arr = e["exdates"];
    if (!arr.isArray()) return out;
    for (const auto& v : arr.items()) {
        if (!v.isString()) continue;
        const std::string d = v.asString();
        if (!IsIsoDate(d)) continue;
        if (std::find(out.begin(), out.end(), d) == out.end()) out.push_back(d);
    }
    std::sort(out.begin(), out.end());
    return out;
}

inline bool IsExdate(const Json& e, const std::string& isoDate) {
    if (isoDate.empty()) return false;
    const Json& arr = e["exdates"];
    if (!arr.isArray()) return false;
    for (const auto& v : arr.items()) {
        if (v.isString() && v.asString() == isoDate) return true;
    }
    return false;
}

inline Json ExdatesJson(const std::vector<std::string>& dates) {
    std::vector<std::string> clean;
    for (const auto& d : dates) {
        if (!IsIsoDate(d)) continue;
        if (std::find(clean.begin(), clean.end(), d) == clean.end()) clean.push_back(d);
    }
    std::sort(clean.begin(), clean.end());
    Json arr = Json::Array();
    for (const auto& d : clean) arr.push(Json(d));
    return arr;
}

inline void SetExdatesOnEvent(Json* e, const std::vector<std::string>& dates) {
    if (!e) return;
    const Json arr = ExdatesJson(dates);
    if (arr.size() == 0) e->remove("exdates");
    else e->set("exdates", arr);
}

inline std::string CleanTitle(const std::string& in, size_t maxChars = 120) {
    std::string s;
    s.reserve(in.size());
    bool prevSpace = false;
    for (char c : in) {
        unsigned char u = static_cast<unsigned char>(c);
        if (u == '\t' || u == '\r' || u == '\n') {
            if (!prevSpace) s.push_back(' ');
            prevSpace = true;
            continue;
        }
        if (u == ' ') {
            if (!prevSpace) s.push_back(' ');
            prevSpace = true;
            continue;
        }
        prevSpace = false;
        s.push_back(c);
        if (s.size() >= maxChars * 4) break;   // UTF-8 여유
    }
    while (!s.empty() && s.back() == ' ') s.pop_back();
    while (!s.empty() && s.front() == ' ') s.erase(s.begin());
    return s;
}

// 새 일정 한 건을 문서에 넣는다. 실패하면 error 에 이유를 적는다.
inline bool AddEventToDoc(Json* doc, const EventInput& in, const std::string& nowIso,
                          std::string* error) {
    if (!doc) return false;
    std::string title = CleanTitle(in.title);
    if (title.empty()) {
        if (error) *error = "제목을 적어 주세요";
        return false;
    }
    if (!IsIsoDate(in.date)) {
        if (error) *error = "시작 날짜를 확인해 주세요";
        return false;
    }
    std::string end = in.endDate;
    if (!IsIsoDate(end) || end < in.date) end = "";
    std::string time = IsTimeText(in.time) ? in.time : "";
    std::string endTime;
    if (!time.empty() && IsTimeText(in.endTime) && in.endTime > time) endTime = in.endTime;
    std::string kind = in.kind.empty() ? "work" : in.kind;
    std::string rrule = in.rrule;
    if (rrule.rfind("RRULE:", 0) == 0) rrule = rrule.substr(6);

    Json ev = Json::Object();
    ev.set("id", Json(NewEventId()));
    ev.set("date", Json(in.date));
    ev.set("time", Json(time));
    ev.set("endTime", Json(endTime));
    ev.set("endDate", Json(end));
    ev.set("title", Json(title));
    ev.set("kind", Json(kind));
    ev.set("memo", Json(in.memo.substr(0, 300)));
    ev.set("important", Json(in.important));
    ev.set("done", Json(false));
    ev.set("recurring", Json(""));
    ev.set("googleRecurringId", Json(""));
    ev.set("createdAt", Json(nowIso));
    ev.set("googleEventId", Json(""));
    ev.set("googleUpdated", Json(""));
    ev.set("googleSig", Json(""));
    ev.set("rrule", Json(rrule));
    ev.set("localSeries", Json(false));
    ev.set("googleRruleSig", Json(""));
    ev.set("gcalEventType", Json(""));
    if (in.reminder >= 0 && in.reminder <= kReminderMaxMinutes) {
        ev.set("reminder", Json(in.reminder));   // v1.0.38 — 알림 시각(시작 몇 분 전)
    }

    Json& events = (*doc)["events"];
    if (!events.isArray()) events = Json::Array();
    events.push(ev);
    TouchEvents(doc, nowIso);
    return true;
}

// ── v1.0.17: 기존 일정 수정 ─────────────────────────────
//   일정수첩 `C.updateEvent` · 일정관리 EventEdits 와 같은 규칙
//     · 모르는 필드(googleEventId·googleUpdated·createdAt …)는 **그대로 둔다**.
//     · 반복(rrule)을 지우면 이 기기가 만들어 둔 회차(localSeries)도 함께 지운다.
//     · 완료 여부(done)는 목록 체크와 같은 값이다.
inline int RegenerateLocalSeries(Json* doc, const std::string& masterId, const std::string& nowIso,
                                 const Date* horizonOverride = nullptr, int maxOccurrences = 180);
inline void PruneSeriesExdatesForMaster(Json* master);
inline bool UpdateEventInDoc(Json* doc, const std::string& id, const EventInput& in,
                             const std::string& nowIso, bool done, std::string* error) {
    if (!doc || id.empty()) {
        if (error) *error = "고칠 일정을 찾지 못했습니다";
        return false;
    }
    std::string title = CleanTitle(in.title);
    if (title.empty()) {
        if (error) *error = "제목을 적어 주세요";
        return false;
    }
    if (!IsIsoDate(in.date)) {
        if (error) *error = "시작 날짜를 확인해 주세요";
        return false;
    }
    std::string end = in.endDate;
    if (!IsIsoDate(end) || end < in.date) end = "";
    std::string time = IsTimeText(in.time) ? in.time : "";
    std::string endTime;
    if (!time.empty() && IsTimeText(in.endTime) && in.endTime > time) endTime = in.endTime;
    std::string kind = in.kind.empty() ? "work" : in.kind;
    std::string rrule = in.rrule;
    if (rrule.rfind("RRULE:", 0) == 0) rrule = rrule.substr(6);

    Json* events = doc->find("events");
    if (!events || !events->isArray()) {
        if (error) *error = "일정 문서를 읽지 못했습니다";
        return false;
    }
    Json* target = nullptr;
    for (auto& e : events->itemsMutable()) {
        if (e.isObject() && e["id"].asString() == id) {
            target = &e;
            break;
        }
    }
    // 화면에 보이는 회차(localSeries)의 id 로 왔으면 머리 일정을 고친다.
    if (target && target->has("localSeries") && (*target)["localSeries"].asBool()) {
        const std::string series = (*target)["recurring"].asString();
        if (!series.empty()) {
            for (auto& e : events->itemsMutable()) {
                if (e.isObject() && e["id"].asString() == series) {
                    target = &e;
                    break;
                }
            }
        }
    }
    if (!target) {
        if (error) *error = "그 일정을 찾지 못했습니다 (다른 기기에서 지웠을 수 있습니다)";
        return false;
    }
    const std::string realId = (*target)["id"].asString();

    target->set("date", Json(in.date));
    target->set("time", Json(time));
    target->set("endTime", Json(endTime));
    target->set("endDate", Json(end));
    target->set("title", Json(title));
    target->set("kind", Json(kind));
    target->set("memo", Json(in.memo.substr(0, 300)));
    target->set("important", Json(in.important));
    target->set("done", Json(done));
    target->set("rrule", Json(rrule));
    // v1.0.38 — 알림 시각. 없음(-1)이면 키를 지운다(일정수첩 sUpdateEvent·일정관리와 같은 뜻).
    if (in.reminder >= 0 && in.reminder <= kReminderMaxMinutes) {
        target->set("reminder", Json(in.reminder));
    } else {
        target->remove("reminder");
    }

    // v1.0.45 — 반복(rrule)이 있으면 localSeries 회차를 지금 설정에 맞춰 다시 만든다/정리한다.
    //   exdates(이 회차만 빼기)는 머리에 그대로 두고, 그 날짜는 회차를 만들지 않는다.
    if (!rrule.empty()) {
        PruneSeriesExdatesForMaster(target);
        RegenerateLocalSeries(doc, realId, nowIso);
    } else {
        // 반복을 끄면 이 기기가 펼쳐 둔 회차를 지운다(일정수첩 removeSeriesOccurrences 와 같다).
        //   v1.0.45 — 지운 회차 id 에 tombstone 을 남겨 다른 기기가 다시 올려도 되살아나지 않게.
        Json kept = Json::Array();
        std::vector<std::string> deadIds;
        for (const auto& e : events->items()) {
            if (e.isObject() && e["localSeries"].asBool() && e["recurring"].asString() == realId) {
                const std::string eid = e["id"].asString();
                if (!eid.empty()) deadIds.push_back(eid);
                continue;
            }
            kept.push(e);
        }
        if (!deadIds.empty()) {
            doc->set("events", kept);
            for (const auto& did : deadIds) AddTombstone(doc, did, nowIso);
            PruneTombstones(doc);
        }
        // 반복이 아니게 되었으면 exdates 도 지운다(기념일은 해마다 펼쳐지므로 남긴다).
        Json* evs = doc->find("events");
        if (evs && evs->isArray()) {
            for (auto& e : evs->itemsMutable()) {
                if (e.isObject() && e["id"].asString() == realId) {
                    if (e["kind"].asString() != "anniversary") e.remove("exdates");
                    break;
                }
            }
        }
    }
    TouchEvents(doc, nowIso);
    return true;
}

// ── v1.0.43: 일정 목록 체크 상자 — 완료(done)만 뒤집는다 ─────────────
//   일정 수정 창의 `완료` 체크를 저장할 때(UpdateEventInDoc)와 **같은 규칙**:
//     · 화면에 보이는 회차(localSeries)의 id 로 왔으면 머리 일정의 done 을 바꾼다.
//     · 다른 필드(제목·날짜·반복·모르는 필드 등)는 한 글자도 건드리지 않는다.
//     · meta.domains.events · meta.updatedAt 을 TouchEvents 로 올린다(팝업 저장과 같음).
//   바뀐 완료 상태를 doneAfter 로 돌려준다. 찾지 못하면 false.
inline bool ToggleEventDoneInDoc(Json* doc, const std::string& id, const std::string& nowIso,
                                 bool* doneAfter = nullptr) {
    if (!doc || id.empty()) return false;
    Json* events = doc->find("events");
    if (!events || !events->isArray()) return false;
    Json* target = nullptr;
    for (auto& e : events->itemsMutable()) {
        if (e.isObject() && e["id"].asString() == id) {
            target = &e;
            break;
        }
    }
    // 화면에 보이는 회차(localSeries)의 id 로 왔으면 머리 일정을 고친다(UpdateEventInDoc 과 같음).
    if (target && target->has("localSeries") && (*target)["localSeries"].asBool()) {
        const std::string series = (*target)["recurring"].asString();
        if (!series.empty()) {
            for (auto& e : events->itemsMutable()) {
                if (e.isObject() && e["id"].asString() == series) {
                    target = &e;
                    break;
                }
            }
        }
    }
    if (!target) return false;
    const bool next = !(*target)["done"].asBool();
    target->set("done", Json(next));
    TouchEvents(doc, nowIso);
    if (doneAfter) *doneAfter = next;
    return true;
}

// 문서의 일정 한 건을 화면 서명으로 — 중복 쌍을 함께 지울 때 같은 서명인지 본다.
inline std::string EventSignatureOfJson(const Json& e) {
    if (!e.isObject()) return std::string();
    std::string s = e["title"].asString();
    s += '\x1f';
    s += e["date"].asString().substr(0, 10);
    s += '\x1f';
    std::string end = e["endDate"].asString();
    if (!IsIsoDate(end) || end < e["date"].asString().substr(0, 10)) end = e["date"].asString().substr(0, 10);
    s += end;
    s += '\x1f';
    std::string time = e["time"].asString();
    bool timed = IsTimeText(time);
    s += timed ? "T" : "A";
    if (timed) s += time;
    return s;
}

// ── v1.0.45: 반복 시리즈 해석 · 회차 재생성 · 삭제 ───────────────────────
struct EventSeriesInfo {
    bool exists = false;
    bool localSeries = false;    // 넘긴 id 가 펼쳐진 회차인가
    bool recurring = false;      // 반복 일정(머리이거나 회차)인가
    bool simple = false;         // 머리 RRULE 이 편집기로 고칠 수 있는 단순 규칙인가
    std::string id;
    std::string masterId;
    std::string masterDate;
    std::string occurrenceDate;  // 회차면 그 날짜, 머리면 머리 날짜
    std::string title;
};

inline const Json* FindEventById(const Json& doc, const std::string& id) {
    const Json& events = doc["events"];
    if (!events.isArray() || id.empty()) return nullptr;
    for (const auto& e : events.items()) {
        if (e.isObject() && e["id"].asString() == id) return &e;
    }
    return nullptr;
}

inline bool EventHasRruleText(const Json& e) {
    if (!e.isObject()) return false;
    if (ParseRrule(e["rrule"].asString()).active) return true;
    return ParseRrule(RepeatTextToRrule(e["repeat"].asString())).active;
}

// 이 일정이 반복(또는 회차)으로 보이는가 — rrule · repeat · localSeries · 기념일 · 펼쳐둔 회차 유무.
inline bool EventIsRecurringInDoc(const Json& doc, const Json& e) {
    if (!e.isObject()) return false;
    if (e["localSeries"].asBool()) return true;
    if (EventHasRruleText(e)) return true;
    if (e["kind"].asString() == "anniversary") return true;   // rrule 이 없어도 해마다 펼쳐진다
    const std::string id = e["id"].asString();
    if (!id.empty()) {
        const Json& events = doc["events"];
        if (events.isArray()) {
            for (const auto& c : events.items()) {
                if (c.isObject() && c["localSeries"].asBool() && c["recurring"].asString() == id) return true;
            }
        }
    }
    return false;
}

inline EventSeriesInfo ResolveEventSeries(const Json& doc, const std::string& id) {
    EventSeriesInfo info;
    const Json* e = FindEventById(doc, id);
    if (!e) return info;
    info.exists = true;
    info.id = id;
    info.localSeries = (*e)["localSeries"].asBool();
    std::string masterId = id;
    if (info.localSeries) {
        const std::string series = (*e)["recurring"].asString();
        if (!series.empty()) masterId = series;
    }
    const Json* master = FindEventById(doc, masterId);
    if (master) {
        info.masterId = masterId;
        info.masterDate = (*master)["date"].asString().substr(0, 10);
        info.title = (*master)["title"].asString();
        info.recurring = EventIsRecurringInDoc(doc, *master);
        info.simple = info.recurring && RruleIsSimpleEditable((*master)["rrule"].asString(), ParseIso(info.masterDate));
    } else {
        info.masterId = id;
        info.masterDate = (*e)["date"].asString().substr(0, 10);
        info.title = (*e)["title"].asString();
        info.recurring = EventIsRecurringInDoc(doc, *e);
        info.simple = false;
    }
    info.occurrenceDate = info.localSeries ? (*e)["date"].asString().substr(0, 10) : info.masterDate;
    return info;
}

inline Date LocalTodayDate() {
    const std::time_t t = std::time(nullptr);
    std::tm tmv{};
#if defined(_WIN32)
    localtime_s(&tmv, &t);
#else
    localtime_r(&t, &tmv);
#endif
    return Date{tmv.tm_year + 1900, tmv.tm_mon + 1, tmv.tm_mday};
}

// 머리 일정의 rrule·exdates 에 맞춰 localSeries 회차(2회차부터)를 맞춘다.
//   · 웹 일정수첩 sGenerateSeries 와 같은 모양(최대 180회차, 시작일+730일 또는 오늘+365일 중 먼 날까지).
//   · 날짜가 같은 기존 회차는 id 를 그대로 두고 내용만 머리에 맞춘다(동기화 때 중복이 생기지 않게).
//   · 규칙에서 빠진 날짜의 회차는 지우고 tombstone 을 남긴다.
//   · exdates 에 있는 날짜는 만들지 않는다.
inline int RegenerateLocalSeries(Json* doc, const std::string& masterId, const std::string& nowIso,
                                 const Date* horizonOverride, int maxOccurrences) {
    if (!doc || masterId.empty()) return 0;
    Json* events = doc->find("events");
    if (!events || !events->isArray()) return 0;
    auto findMaster = [&]() -> Json* {
        if (!events || !events->isArray()) return nullptr;
        for (auto& e : events->itemsMutable()) {
            if (e.isObject() && e["id"].asString() == masterId) return &e;
        }
        return nullptr;
    };
    Json* master = findMaster();
    if (!master) return 0;

    const std::string rruleText = (*master)["rrule"].asString();
    const Rrule r = ParseRrule(rruleText);
    const std::string masterDate = (*master)["date"].asString().substr(0, 10);
    bool startOk = false;
    const Date start = ParseIso(masterDate, &startOk);
    const std::vector<std::string> ex = ReadExdates(*master);

    struct Child {
        std::string id;
        std::string date;
    };
    auto collectChildren = [&]() {
        std::vector<Child> out;
        for (const auto& e : events->items()) {
            if (e.isObject() && e["localSeries"].asBool() && e["recurring"].asString() == masterId) {
                out.push_back(Child{e["id"].asString(), e["date"].asString().substr(0, 10)});
            }
        }
        return out;
    };

    // 만들 날짜 — 첫 회차(머리 날짜)는 머리가 그리므로 2회차부터.
    std::vector<std::string> wanted;
    if (r.active && startOk && start.valid() && maxOccurrences > 1) {
        Date horizon = AddDays(start, 730);
        if (horizonOverride) {
            horizon = *horizonOverride;
        } else {
            const Date today = LocalTodayDate();
            const Date farDate = AddDays(today, 365);
            if (horizon < farDate) horizon = farDate;
        }
        const std::vector<Date> dates = RruleOccurrenceDates(start, r, horizon, maxOccurrences);
        for (size_t i = 1; i < dates.size(); i++) {
            const std::string iso = FormatIso(dates[i]);
            if (std::find(ex.begin(), ex.end(), iso) != ex.end()) continue;
            wanted.push_back(iso);
        }
    }

    // 1) 규칙에서 빠진 날짜(또는 exdates)의 기존 회차는 지우고 tombstone 을 남긴다
    std::vector<std::string> dropIds;
    for (const auto& c : collectChildren()) {
        if (std::find(wanted.begin(), wanted.end(), c.date) == wanted.end()) {
            if (!c.id.empty()) dropIds.push_back(c.id);
        }
    }
    if (!dropIds.empty()) {
        Json kept = Json::Array();
        for (const auto& e : events->items()) {
            if (!e.isObject()) continue;
            const std::string eid = e["id"].asString();
            if (!eid.empty() && std::find(dropIds.begin(), dropIds.end(), eid) != dropIds.end()) continue;
            kept.push(e);
        }
        doc->set("events", kept);
        events = doc->find("events");
        for (const auto& did : dropIds) AddTombstone(doc, did, nowIso);
        PruneTombstones(doc);
    }
    master = findMaster();
    if (!master) return 0;

    const std::string title = (*master)["title"].asString();
    std::string kind = (*master)["kind"].asString();
    if (kind.empty()) kind = "work";
    const std::string memo = (*master)["memo"].asString();
    const std::string time = IsTimeText((*master)["time"].asString()) ? (*master)["time"].asString() : "";
    const std::string mEndTime = (*master)["endTime"].asString();
    const std::string endTime = (!time.empty() && IsTimeText(mEndTime) && mEndTime > time) ? mEndTime : "";
    const bool important = (*master)["important"].asBool();
    const std::string color = (*master)["color"].asString();
    const int reminder = NormalizeReminderMinutes((*master)["reminder"]);
    int span = 0;
    const std::string mdEnd = (*master)["endDate"].asString();
    if (IsIsoDate(mdEnd) && mdEnd > masterDate) {
        bool okEnd = false;
        const Date e2 = ParseIso(mdEnd, &okEnd);
        if (okEnd) span = DaysBetween(start, e2);
        if (span < 0) span = 0;
    }

    auto applyFields = [&](Json* child, const std::string& occIso) {
        child->set("title", Json(title));
        child->set("kind", Json(kind));
        child->set("memo", Json(memo));
        child->set("time", Json(time));
        child->set("endTime", Json(endTime));
        child->set("important", Json(important));
        child->set("recurring", Json(masterId));
        child->set("googleRecurringId", Json(masterId));
        child->set("localSeries", Json(true));
        if (!color.empty()) child->set("color", Json(color));
        if (reminder >= 0) child->set("reminder", Json(reminder));
        else child->remove("reminder");
        std::string endIso;
        if (span > 0) {
            bool okDate = false;
            const Date d0 = ParseIso(occIso, &okDate);
            if (okDate) endIso = FormatIso(AddDays(d0, span));
        }
        child->set("endDate", Json(endIso));
    };

    // 2) 기존 회차 내용을 머리에 맞춘다
    for (auto& e : events->itemsMutable()) {
        if (!e.isObject() || !e["localSeries"].asBool() || e["recurring"].asString() != masterId) continue;
        const std::string d = e["date"].asString().substr(0, 10);
        if (std::find(wanted.begin(), wanted.end(), d) != wanted.end()) applyFields(&e, d);
    }

    // 3) 없는 날짜의 회차를 새로 만든다
    for (const auto& iso : wanted) {
        bool have = false;
        for (const auto& e : events->items()) {
            if (e.isObject() && e["localSeries"].asBool() && e["recurring"].asString() == masterId &&
                e["date"].asString().substr(0, 10) == iso) {
                have = true;
                break;
            }
        }
        if (have) continue;
        Json child = Json::Object();
        child.set("id", Json(NewEventId()));
        child.set("date", Json(iso));
        child.set("time", Json(time));
        child.set("endTime", Json(endTime));
        child.set("endDate", Json(""));
        child.set("title", Json(title));
        child.set("kind", Json(kind));
        child.set("memo", Json(memo));
        child.set("important", Json(important));
        child.set("done", Json(false));
        child.set("createdAt", Json(nowIso));
        child.set("recurring", Json(masterId));
        child.set("googleRecurringId", Json(masterId));
        child.set("localSeries", Json(true));
        child.set("googleEventId", Json(""));
        child.set("googleUpdated", Json(""));
        child.set("googleSig", Json(""));
        child.set("rrule", Json(""));
        child.set("googleRruleSig", Json(""));
        child.set("gcalEventType", Json(""));
        applyFields(&child, iso);
        events->push(child);
    }
    int count = 0;
    for (const auto& e : events->items()) {
        if (e.isObject() && e["localSeries"].asBool() && e["recurring"].asString() == masterId) count++;
    }
    return count;
}

// exdates 설정(바뀐 목록) — 반복 일정이 아니면 false.
//   exdates 에 있는 날의 회차는 지우고 tombstone 을 남긴 뒤, 규칙이 있으면 회차를 다시 맞춘다.
inline bool SetEventExdatesInDoc(Json* doc, const std::string& id, const std::vector<std::string>& dates,
                                 const std::string& nowIso) {
    if (!doc || id.empty()) return false;
    const EventSeriesInfo info = ResolveEventSeries(*doc, id);
    if (!info.exists || !info.recurring) return false;
    const std::string masterId = info.masterId;
    Json* events = doc->find("events");
    if (!events || !events->isArray()) return false;
    Json* master = nullptr;
    for (auto& e : events->itemsMutable()) {
        if (e.isObject() && e["id"].asString() == masterId) {
            master = &e;
            break;
        }
    }
    if (!master) return false;
    SetExdatesOnEvent(master, dates);
    const std::vector<std::string> ex = ReadExdates(*master);
    Json kept = Json::Array();
    std::vector<std::string> deadIds;
    for (const auto& e : events->items()) {
        if (!e.isObject()) continue;
        const std::string eid = e["id"].asString();
        const bool child = eid != masterId && e["recurring"].asString() == masterId &&
                           IsIsoDate(e["date"].asString().substr(0, 10));
        if (child && std::find(ex.begin(), ex.end(), e["date"].asString().substr(0, 10)) != ex.end()) {
            if (!eid.empty()) deadIds.push_back(eid);
            continue;
        }
        kept.push(e);
    }
    if (!deadIds.empty()) {
        doc->set("events", kept);
        for (const auto& did : deadIds) AddTombstone(doc, did, nowIso);
        PruneTombstones(doc);
    }
    master = nullptr;
    events = doc->find("events");
    if (events && events->isArray()) {
        for (auto& e : events->itemsMutable()) {
            if (e.isObject() && e["id"].asString() == masterId) {
                master = &e;
                break;
            }
        }
    }
    if (master && ParseRrule((*master)["rrule"].asString()).active) {
        RegenerateLocalSeries(doc, masterId, nowIso);
    }
    TouchEvents(doc, nowIso);
    return true;
}

// RRULE 안의 COUNT=n 을 COUNT=newCount 로 바꿔 문자열을 돌려준다(없으면 그대로).
inline std::string RruleWithCount(const std::string& rrule, int newCount) {
    const size_t pos = rrule.find("COUNT=");
    if (pos == std::string::npos) return rrule;
    size_t end = pos + 6;
    while (end < rrule.size() && rrule[end] >= '0' && rrule[end] <= '9') end++;
    return rrule.substr(0, pos) + "COUNT=" + std::to_string(newCount) + rrule.substr(end);
}

// 반복 규칙·시작 날짜가 바뀐 뒤: exdates 中 새 반복에 실제로 있는 날짜(머리 날짜 제외)만 남깃다.
//   웹 일정수첩 v1.48 sPruneSeriesExdates 와 같은 규칙.
inline void PruneSeriesExdatesForMaster(Json* master) {
    if (!master || !master->has("exdates")) return;
    const Rrule r = ParseRrule((*master)["rrule"].asString());
    if (!r.active) {
        master->remove("exdates");
        return;
    }
    const std::string masterDate = (*master)["date"].asString().substr(0, 10);
    bool ok = false;
    const Date start = ParseIso(masterDate, &ok);
    if (!ok) {
        master->remove("exdates");
        return;
    }
    Date horizon = AddDays(start, 730);
    {
        const Date today = LocalTodayDate();
        const Date farDate = AddDays(today, 365);
        if (horizon < farDate) horizon = farDate;
    }
    const std::vector<Date> raw = RruleOccurrenceDates(start, r, horizon, 400);
    std::vector<std::string> keep;
    for (const auto& x : ReadExdates(*master)) {
        if (x == masterDate) continue;
        bool hit = false;
        for (const auto& d : raw) {
            if (FormatIso(d) == x) {
                hit = true;
                break;
            }
        }
        if (hit) keep.push_back(x);
    }
    SetExdatesOnEvent(master, keep);
}

// 머리(첫 회차) 날짜만 빼기 — 웹 일정수첩 v1.48 sSeriesExcludeDate 와 같은 규칙:
//   머리를 다음 남는 회차로 옮기고, COUNT 가 있으면 남은 횟수만큼 줄인다(newCount = count - idx).
//   남는 회차가 하나면 반복을 끝내 단일 일정으로 바꾸고, 남는 회차가 없으면 머리를 두고 exdates 에 남깃다.
inline bool ExcludeHeadOccurrenceFromDoc(Json* doc, const std::string& masterId, const std::string& nowIso) {
    if (!doc || masterId.empty()) return false;
    auto findMaster = [&]() -> Json* {
        Json* events = doc->find("events");
        if (!events || !events->isArray()) return nullptr;
        for (auto& e : events->itemsMutable()) {
            if (e.isObject() && e["id"].asString() == masterId) return &e;
        }
        return nullptr;
    };
    Json* master = findMaster();
    if (!master) return false;
    const std::string oldDate = (*master)["date"].asString().substr(0, 10);
    bool startOk = false;
    const Date start = ParseIso(oldDate, &startOk);
    if (!startOk) return false;
    const Rrule parsed = ParseRrule((*master)["rrule"].asString());
    if (!parsed.active) {
        // rrule 없는 기념일(해마다 펼침) — exdate 에만 적는다
        std::vector<std::string> ex = ReadExdates(*master);
        if (std::find(ex.begin(), ex.end(), oldDate) == ex.end()) ex.push_back(oldDate);
        SetExdatesOnEvent(master, ex);
        TouchEvents(doc, nowIso);
        return true;
    }

    int span = 0;
    const std::string oldEnd = (*master)["endDate"].asString();
    if (IsIsoDate(oldEnd) && oldEnd > oldDate) {
        bool okEnd = false;
        const Date e2 = ParseIso(oldEnd, &okEnd);
        if (okEnd) span = DaysBetween(start, e2);
        if (span < 0) span = 0;
    }

    std::vector<std::string> ex = ReadExdates(*master);
    if (std::find(ex.begin(), ex.end(), oldDate) == ex.end()) ex.push_back(oldDate);
    std::sort(ex.begin(), ex.end());

    Date horizon = AddDays(start, 730);
    {
        const Date today = LocalTodayDate();
        const Date farDate = AddDays(today, 365);
        if (horizon < farDate) horizon = farDate;
    }
    const std::vector<Date> raw = RruleOccurrenceDates(start, parsed, horizon, 400);
    std::string nextKey;
    int idx = -1;
    for (size_t i = 1; i < raw.size(); i++) {
        const std::string k = FormatIso(raw[i]);
        if (std::find(ex.begin(), ex.end(), k) == ex.end()) {
            nextKey = k;
            idx = static_cast<int>(i);
            break;
        }
    }
    if (nextKey.empty()) {
        // 남는 회차가 없다 — 머리를 두고 exdates 에 남긴다(웹 head-empty 와 같음)
        SetExdatesOnEvent(master, ex);
        TouchEvents(doc, nowIso);
        return true;
    }

    // localSeries 회차를 모두 지우고 tombstone 을 남긴다(다른 기기가 다시 올려도 되살아나지 않게)
    auto dropChildren = [&]() {
        Json* events = doc->find("events");
        if (!events || !events->isArray()) return;
        Json kept = Json::Array();
        std::vector<std::string> deadIds;
        for (const auto& e : events->items()) {
            if (e.isObject() && e["localSeries"].asBool() && e["recurring"].asString() == masterId) {
                const std::string eid = e["id"].asString();
                if (!eid.empty()) deadIds.push_back(eid);
                continue;
            }
            kept.push(e);
        }
        if (!deadIds.empty()) {
            doc->set("events", kept);
            for (const auto& did : deadIds) AddTombstone(doc, did, nowIso);
            PruneTombstones(doc);
        }
    };

    const int newCount = parsed.count > 0 ? parsed.count - idx : 0;
    if (parsed.count > 0 && newCount <= 1) {
        // 남는 회차가 하나 — 머리를 그 날로 옮기고 반복을 끝내 단일 일정으로
        master = findMaster();
        if (!master) return false;
        (*master).set("date", Json(nextKey));
        if (span > 0) {
            bool okDate = false;
            const Date nd = ParseIso(nextKey, &okDate);
            if (okDate) (*master).set("endDate", Json(FormatIso(AddDays(nd, span))));
        }
        (*master).set("rrule", Json(""));
        (*master).remove("exdates");
        if ((*master).has("googleRruleSig")) (*master).set("googleRruleSig", Json(""));
        dropChildren();
        TouchEvents(doc, nowIso);
        return true;
    }

    master = findMaster();
    if (!master) return false;
    if (parsed.count > 0) {
        (*master).set("rrule", Json(RruleWithCount((*master)["rrule"].asString(), newCount)));
    }
    (*master).set("date", Json(nextKey));
    if (span > 0) {
        bool okDate = false;
        const Date nd = ParseIso(nextKey, &okDate);
        if (okDate) (*master).set("endDate", Json(FormatIso(AddDays(nd, span))));
    }
    // 옮긴 날보다 앞선 exdates 는 지나간 자리라 지운다(웹 sSeriesExcludeDate 와 같음)
    std::vector<std::string> keepEx;
    for (const auto& x : ex) {
        if (x > nextKey) keepEx.push_back(x);
    }
    SetExdatesOnEvent(master, keepEx);
    RegenerateLocalSeries(doc, masterId, nowIso);
    TouchEvents(doc, nowIso);
    return true;
}

// 이 회차만 삭제 — 회차(localSeries) 날짜면 머리의 exdates 에 넣고 그 회차를 지우고 tombstone 을 남긴다.
//   머리(첫 회차) 날짜면 웹 일정수첩 v1.48 과 같이 머리를 다음 회차로 옮기고 COUNT 를 줄인다.
inline bool DeleteEventOccurrenceFromDoc(Json* doc, const std::string& id, const std::string& occurrenceDate,
                                         const std::string& nowIso) {
    if (!doc || id.empty()) return false;
    const EventSeriesInfo info = ResolveEventSeries(*doc, id);
    if (!info.exists || !info.recurring) return false;
    std::string date = occurrenceDate;
    if (info.localSeries && IsIsoDate(info.occurrenceDate)) date = info.occurrenceDate;
    if (!IsIsoDate(date)) date = info.occurrenceDate;
    if (!IsIsoDate(date)) return false;
    const Json* master = FindEventById(*doc, info.masterId);
    if (!master) return false;
    if (date == info.masterDate && ParseRrule((*master)["rrule"].asString()).active) {
        return ExcludeHeadOccurrenceFromDoc(doc, info.masterId, nowIso);
    }
    std::vector<std::string> ex = ReadExdates(*master);
    if (std::find(ex.begin(), ex.end(), date) == ex.end()) ex.push_back(date);
    return SetEventExdatesInDoc(doc, info.masterId, ex, nowIso);
}

// 시리즈 전체 삭제 — 머리 id 와 모든 localSeries 회차를 지우고 tombstone 을 남긴다.
//   회차(localSeries) id 가 넘어와도 머리를 찾아 시리즈 전체를 지운다.
inline bool DeleteEventSeriesFromDoc(Json* doc, const std::string& id, const std::string& nowIso) {
    if (!doc || id.empty()) return false;
    Json* events = doc->find("events");
    if (!events || !events->isArray()) return false;
    const EventSeriesInfo info = ResolveEventSeries(*doc, id);
    if (!info.exists) return false;
    const std::string masterId = info.masterId;
    std::string masterSig;
    for (const auto& e : events->items()) {
        if (e.isObject() && e["id"].asString() == masterId) {
            masterSig = EventSignatureOfJson(e);
            break;
        }
    }
    bool removed = false;
    Json kept = Json::Array();
    std::vector<std::string> deadIds;
    for (const auto& e : events->items()) {
        if (!e.isObject()) continue;
        bool drop = false;
        if (e["id"].asString() == masterId) drop = true;
        if (!drop && e["localSeries"].asBool() && e["recurring"].asString() == masterId) drop = true;
        if (!drop && !masterSig.empty() && EventSignatureOfJson(e) == masterSig) drop = true;
        if (drop) {
            removed = true;
            const std::string eid = e["id"].asString();
            if (!eid.empty()) deadIds.push_back(eid);
            continue;
        }
        kept.push(e);
    }
    if (!removed) return false;
    doc->set("events", kept);
    if (deadIds.empty()) deadIds.push_back(masterId);
    for (const auto& did : deadIds) AddTombstone(doc, did, nowIso);
    PruneTombstones(doc);
    TouchEvents(doc, nowIso);
    return true;
}

// 일정 한 건 삭제 — 반복 회차(localSeries)와 화면에서 같은 줄로 보이던 중복 쌍도 함께 지우고
//   지운 id 마다 tombstone 을 남긴다(보이는 것이 지워지고, 다른 기기가 되살리지 못하게).
//   v1.0.45 — 회차(localSeries) id 가 넘어오면 머리를 찾아 **시리즈 전체**를 지운다.
//   (예전에는 그 회차 한 건만 지워서 머리가 같은 날 회차를 다시 그려 '삭제해도 살아나는' 일이 있었다.)
inline bool DeleteEventFromDoc(Json* doc, const std::string& id, const std::string& nowIso) {
    if (!doc || id.empty()) return false;
    Json* events = doc->find("events");
    if (!events || !events->isArray()) return false;

    for (const auto& e : events->items()) {
        if (e.isObject() && e["id"].asString() == id && e["localSeries"].asBool()) {
            const std::string series = e["recurring"].asString();
            bool masterFound = false;
            if (!series.empty()) {
                for (const auto& m : events->items()) {
                    if (m.isObject() && m["id"].asString() == series) {
                        masterFound = true;
                        break;
                    }
                }
            }
            if (masterFound) return DeleteEventSeriesFromDoc(doc, series, nowIso);
            break;
        }
    }

    std::string targetSig;
    for (const auto& e : events->items()) {
        if (e.isObject() && e["id"].asString() == id) {
            targetSig = EventSignatureOfJson(e);
            break;
        }
    }

    bool removed = false;
    Json kept = Json::Array();
    std::vector<std::string> deadIds;
    for (const auto& e : events->items()) {
        if (!e.isObject()) continue;
        bool drop = false;
        if (e["id"].asString() == id) drop = true;
        if (e["localSeries"].asBool() && e["recurring"].asString() == id) drop = true;
        if (!drop && !targetSig.empty() && EventSignatureOfJson(e) == targetSig) drop = true;
        if (drop) {
            removed = true;   // 일치하는 항목과 같은 화면 줄의 중복을 함께 지운다
            std::string eid = e["id"].asString();
            if (!eid.empty()) deadIds.push_back(eid);
            continue;
        }
        kept.push(e);
    }
    if (!removed) return false;
    doc->set("events", kept);
    if (deadIds.empty()) deadIds.push_back(id);
    for (const auto& did : deadIds) AddTombstone(doc, did, nowIso);
    PruneTombstones(doc);
    TouchEvents(doc, nowIso);
    return true;
}

// ── 예전 v1.0.10 의 cache.tsv 를 문서로 옮긴다 ─────────────
//   "시작일\t끝나는날\t제목\t종류\t시간\t색" — 400건까지.
inline Json DocFromCacheTsv(const std::string& text, const std::string& nowIso) {
    Json doc = Json::Object();
    Json events = Json::Array();
    size_t pos = 0;
    bool first = true;
    int count = 0;
    while (pos <= text.size() && count < 400) {
        size_t end = text.find('\n', pos);
        if (end == std::string::npos) end = text.size();
        std::string line = text.substr(pos, end - pos);
        pos = end + 1;
        if (!line.empty() && line.back() == '\r') line.pop_back();
        if (first) {
            first = false;
            if (line == "cache") continue;
        }
        if (line.empty()) {
            if (pos > text.size()) break;
            continue;
        }
        std::vector<std::string> f;
        size_t start = 0;
        while (true) {
            size_t tab = line.find('\t', start);
            if (tab == std::string::npos) {
                f.push_back(line.substr(start));
                break;
            }
            f.push_back(line.substr(start, tab - start));
            start = tab + 1;
        }
        if (f.size() < 4 || !IsIsoDate(f[0])) {
            if (pos > text.size()) break;
            continue;
        }
        EventInput in;
        in.date = f[0];
        in.endDate = (f[1] != f[0]) ? f[1] : "";
        in.title = f[2];
        in.kind = f[3].empty() ? "work" : f[3];
        if (f.size() > 4) in.time = f[4];
        std::string err;
        AddEventToDoc(&doc, in, nowIso, &err);
        count++;
        if (pos >= text.size()) break;
    }
    doc.set("eventCategories", Json::Array());
    TouchEvents(&doc, nowIso);
    return doc;
}

// ── 동기화 판단(순수 함수) ─────────────────────────────
enum SyncPlan {
    SYNC_NOTHING = 0,   // 서로 같다 — 아무것도 하지 않는다
    SYNC_PUSH = 1,      // 이 PC 가 더 최근(또는 서버에 행이 없다) → 올린다
    SYNC_ADOPT = 2,     // 서버가 더 최근 → 내려받는다
};

// v1.0.17 — 일정관리 EventSync.decide · 할일관리 TodoSync.decide 와 **같은 규칙**.
//   · 서버에 행이 없으면 올린다.
//   · 못 올린 변경이 있으면 올린다. 단 서버가 더 최근이면 서버를 받는다(새 쪽이 이긴다).
//   · 시각 표시가 둘 다 없으면(예전 저장분) 이 PC 에만 내용이 있을 때 올리고, 아니면 서버를 받는다.
//   · 그 밖에는 더 새로운 쪽이 이긴다. 같으면 아무것도 하지 않는다.
inline SyncPlan DecideSyncPlan(bool hasRemote, const std::string& localStamp,
                               const std::string& remoteStamp, bool dirty, bool localHas,
                               bool remoteHas, bool sameContent = true) {
    if (!hasRemote) return SYNC_PUSH;          // 첫 저장
    if (dirty) {
        if (!remoteStamp.empty() && StampCompare(remoteStamp, localStamp) > 0)
            return SYNC_ADOPT;                                                   // remote-newer
        return SYNC_PUSH;                                                        // local-dirty
    }
    if (localStamp.empty() && remoteStamp.empty()) {
        return (localHas && !remoteHas) ? SYNC_PUSH : SYNC_ADOPT;   // legacy
    }
    if (remoteStamp.empty()) return SYNC_PUSH;   // local-stamped
    if (localStamp.empty()) return SYNC_ADOPT;   // remote-stamped
    const int cmp = StampCompare(localStamp, remoteStamp);
    if (cmp > 0) return SYNC_PUSH;
    if (cmp < 0) return SYNC_ADOPT;
    // v1.0.23 — 시각이 같아도 **내용이 다르면** '이미 최신'으로 넘기지 않는다.
    //   시각만 보면, 두 기기가 같은 시각을 들고 내용만 달라진 상태(한쪽이 올린 뒤 다른 쪽이 시각을
    //   그대로 둔 채 다른 내용을 만든 경우)에서 이 PC 가 영원히 낡은 사본에 갇힌다.
    //   이 PC 에 못 올린 변경이 없으므로 서버 문서를 받는다(서버가 여러 기기의 공통본).
    if (!sameContent) return SYNC_ADOPT;
    return SYNC_NOTHING;
}

// ── v1.0.23: 내용 비교·진단 ────────────────────────────
//   `meta.domains.events` 는 **시각**만 적는다. 두 기기의 시각이 같아도 들어 있는 일정이 다를 수
//   있는데(올린 쪽이 시각을 올리지 않았거나, 다른 앱이 events 만 바꿨거나), v1.0.22 는 시각만 보고
//   '이미 최신'이라 넘겼다. 그래서 내용을 한 값으로 졸아 비교한다(정렬해서 비교 — 배열 순서는 무시).
// 일정 내용을 한 줄씩 적어 정렬한 글자 — 해시·진단 로그에 쓴다.
inline std::string EventsContentText(const Json& doc) {
    std::vector<std::string> lines;
    const Json& events = doc["events"];
    if (events.isArray()) {
        for (const auto& e : events.items()) {
            if (!e.isObject()) continue;
            std::string line = e["id"].asString();
            line += '|';
            line += e["date"].asString().substr(0, 10);
            line += '|';
            line += e["time"].asString();
            line += '|';
            line += e["endDate"].asString().substr(0, 10);
            line += '|';
            line += e["title"].asString();
            line += '|';
            line += e["kind"].asString();
            line += '|';
            line += e["rrule"].asString();
            line += '|';
            line += e["done"].asBool() ? "1" : "0";
            line += '|';
            line += e["deleted"].asBool() ? "1" : "0";
            line += '|';
            line += e["localSeries"].asBool() ? "1" : "0";
            line += '|';
            line += std::to_string(NormalizeReminderMinutes(e["reminder"]));
            // v1.0.45 — 이 회차만 빼기(exdates)도 내용 비교에 넣는다(바뀌면 동기화가 알아챈다).
            line += '|';
            {
                const std::vector<std::string> ex = ReadExdates(e);
                for (size_t i = 0; i < ex.size(); i++) {
                    if (i) line += ',';
                    line += ex[i];
                }
            }
            lines.push_back(line);
        }
    }
    std::sort(lines.begin(), lines.end());
    std::string out;
    for (const auto& l : lines) {
        out += l;
        out.push_back('\n');
    }
    return out;
}

inline unsigned long long EventsContentHash(const Json& doc) {
    const std::string sig = EventsContentText(doc);
    unsigned long long h = 1469598103934665603ull;   // FNV-1a 64
    for (char c : sig) {
        h ^= static_cast<unsigned char>(c);
        h *= 1099511628211ull;
    }
    return h;
}

inline bool SameEventsContent(const Json& a, const Json& b) {
    return EventsContentHash(a) == EventsContentHash(b);
}

// 실기기 로그에 남길 문서 진단 — "왜 그 일정이 화면에 없나"를 로그만 보고 좁힐 수 있게.
struct DocDiag {
    int total = 0;
    int work = 0, personal = 0, anniversary = 0, custom = 0;
    int noKind = 0;            // kind 가 비어 work 로 본 것
    int withRrule = 0;         // 반복 머리
    int localSeries = 0;       // 이 기기가 펌친 회차
    int deletedFlag = 0;        // deleted: true
    int tombstones = 0;        // deletedEvents 수
    int badDate = 0;           // date 가 YYYY-MM-DD 가 아님(화면에서 빠짐)
    int emptyTitle = 0;        // 제목이 비어 빠짐
    int minYear = 0, maxYear = 0;
};

inline DocDiag DiagnoseDoc(const Json& doc) {
    DocDiag d;
    const Json& events = doc["events"];
    if (events.isArray()) {
        for (const auto& e : events.items()) {
            if (!e.isObject()) continue;
            d.total++;
            std::string kind = e["kind"].asString();
            if (kind.empty()) d.noKind++;
            if (kind.empty() || kind == "work") d.work++;
            else if (kind == "personal") d.personal++;
            else if (kind == "anniversary") d.anniversary++;
            else d.custom++;
            if (!e["rrule"].asString().empty()) d.withRrule++;
            if (e["localSeries"].asBool()) d.localSeries++;
            if (e["deleted"].asBool()) d.deletedFlag++;
            const std::string date = e["date"].asString();
            if (!IsIsoDate(date)) d.badDate++;
            std::string t = e["title"].asString();
            if (t.find_first_not_of(" \t\r\n") == std::string::npos) d.emptyTitle++;
            if (IsIsoDate(date)) {
                const int y = atoi(date.substr(0, 4).c_str());
                if (d.minYear == 0 || y < d.minYear) d.minYear = y;
                if (y > d.maxYear) d.maxYear = y;
            }
        }
    }
    const Json& tomb = doc["deletedEvents"];
    if (tomb.isArray()) d.tombstones = static_cast<int>(tomb.size());
    return d;
}

inline std::string DocDiagText(const DocDiag& d) {
    char buf[512];
    snprintf(buf, sizeof(buf),
             "일정 %d건 (업무 %d · 개인 %d · 기념일 %d · 맞춤 %d%s) · 반복머리 %d · 회차 %d · "
             "삭제표시 %d건 · tombstone %d건 · 날짜형식 이상 %d · 제목 없음 %d · 기간 %d~%d",
             d.total, d.work, d.personal, d.anniversary, d.custom,
             d.noKind > 0 ? " (분류 없음 일부)" : "", d.withRrule, d.localSeries, d.deletedFlag,
             d.tombstones, d.badDate, d.emptyTitle, d.minYear, d.maxYear);
    return buf;
}

}  // namespace dc
