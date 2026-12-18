// v1.0.38 — PC 알림(일정·할 일) 판정 규칙 — Win32 비의존 순수 계산
//
//   일정수첩 웹 v1.18(events[].reminder 분) · 일정관리 v1.2.1(Alarm) · 할일관리 v1.0.17(due.remind.at)과
//   **같은 필드·같은 뜻**을 읽는다.
//
//     일정  events[]  : reminder = 시작 몇 분 전 정수 분(0 = 정각, 10·30·60·1440 …). 없음/null/'' = 알림 없음.
//                       종일 일정(시간 없음)은 그날 **오전 9시**를 시작으로 본다(일정관리 Alarm.ALL_DAY_HOUR).
//                       완료(done)한 일정은 울리지 않는다.
//     할 일 todos[]   : due.date(YYYY-MM-DD) + due.remind.at("HH:mm") — 예전 due.remind.before(분)도 읽는다
//                       (todo_core.h TodoAlertClockOf). 완료한 할 일은 울리지 않는다.
//
//   반복 일정은 BuildEventViews 가 회차마다 시작 날짜가 든 EventView 를 내므로 회차마다 알림을 계산한다.
//   알림이 울려야 하는 시각(fireAt)이 지금을 지났고 **늦게라도 잡아 주는 창(grace)** 안이면 '도래'다.
//   같은 회차·같은 울림 시각은 key 가 같으므로 중복 알림을 거를 수 있다.
//
//   이 파일의 함수는 모두 헤더 하나로 끝나 Linux 단위 시험(tests/test_v1038.cpp)에서 그대로 불러 쓴다.
#pragma once

#include <algorithm>
#include <cstdio>
#include <cstdlib>
#include <string>
#include <vector>

#include "core.h"
#include "json.h"
#include "sync_core.h"
#include "todo_core.h"

namespace notify {

using dc::AddDays;
using dc::BuildEventViews;
using dc::CivilFromDays;
using dc::CleanTodoText;
using dc::Date;
using dc::DaysFromCivil;
using dc::EventView;
using dc::IsTodoDate;
using dc::Json;
using dc::NormalizeReminderMinutes;
using dc::ParseIso;
using dc::TodoAlertClockOf;
using dc::TrimTodo;

// 늦게라도 잡아 주는 창 — 타이머(20초)가 한 번 놓치거나 PC 가 잠깐 잠들었다 깼을 때를 위해.
constexpr long long kGraceMs = 10LL * 60 * 1000;
// 중복 알림 방지 기록을 남겨 두는 기간.
constexpr long long kKeepMs = 14LL * 24 * 60 * 60 * 1000;
// 기록 최대 개수.
constexpr size_t kMaxNotified = 500;

// 알림 이름 — `없음` · `정각` · `10분 전` · `1시간 전` · `1일 전` · `1시간 30분 전`
//   일정수첩 sReminderLabel 과 같은 규칙. 없는 알림(-1)은 "없음".
inline std::string ReminderLabelKo(int minutes) {
    if (minutes < 0) return "없음";
    if (minutes == 0) return "정각";
    const int days = minutes / 1440;
    const int hours = (minutes % 1440) / 60;
    const int mins = minutes % 60;
    std::string out;
    auto addPart = [&](const std::string& part) {
        if (!out.empty()) out += " ";
        out += part;
    };
    if (days > 0) addPart(std::to_string(days) + "일");
    if (hours > 0) addPart(std::to_string(hours) + "시간");
    if (mins > 0) addPart(std::to_string(mins) + "분");
    out += " 전";
    return out;
}

// "HH:MM" → 분(0..1439), 아니면 -1.
inline int ParseClockMinutes(const std::string& clock) {
    if (clock.size() != 5 || clock[2] != ':') return -1;
    for (size_t i = 0; i < 5; i++) {
        if (i == 2) continue;
        if (clock[i] < '0' || clock[i] > '9') return -1;
    }
    const int h = std::atoi(clock.substr(0, 2).c_str());
    const int m = std::atoi(clock.substr(3, 2).c_str());
    if (h < 0 || h > 23 || m < 0 || m > 59) return -1;
    return h * 60 + m;
}

// 로컬 벽시계(연·월·일·시·분)를 같은 기준의 밀리초로. (시간대 변환 없음 — 비교용 눈금)
//   1970-01-01 00:00 을 0 으로 하는 '벽시계 밀리초'. now 도 같은 변환으로 만든다.
inline long long WallMs(int y, int m, int d, int hh, int mm, int ss = 0, int ms = 0) {
    const long long days = DaysFromCivil(y, m, d);
    return ((days * 24LL + hh) * 60LL + mm) * 60000LL + ss * 1000LL + ms;
}

inline long long WallMsOfDateClock(const std::string& dateIso, const std::string& clock) {
    bool ok = false;
    const Date d = ParseIso(dateIso, &ok);
    const int mins = ParseClockMinutes(clock);
    if (!ok || !d.valid() || mins < 0) return 0;
    return WallMs(d.y, d.m, d.d, mins / 60, mins % 60);
}

// 벽시계 밀리초 → 연·월·일·시·분·초
inline void CivilFromWallMs(long long wallMs, int* y, int* m, int* d, int* hh, int* mm, int* ss) {
    long long days = wallMs / 86400000LL;
    long long rem = wallMs % 86400000LL;
    if (rem < 0) {
        rem += 86400000LL;
        days -= 1;
    }
    const Date dt = CivilFromDays(static_cast<int>(days));
    if (y) *y = dt.y;
    if (m) *m = dt.m;
    if (d) *d = dt.d;
    if (hh) *hh = static_cast<int>(rem / 3600000LL);
    if (mm) *mm = static_cast<int>((rem % 3600000LL) / 60000LL);
    if (ss) *ss = static_cast<int>((rem % 60000LL) / 1000LL);
}

// `12월 18일`
inline std::string DateLabelKo(const std::string& dateIso) {
    bool ok = false;
    const Date d = ParseIso(dateIso, &ok);
    if (!ok) return dateIso;
    return std::to_string(d.m) + "월 " + std::to_string(d.d) + "일";
}

struct ReminderHit {
    std::string key;      // 중복 알림 방지 키 — "ev|<id>|<시작일>|<울림ms>" / "td|<id>|<울림ms>"
    std::string kind;     // "event" | "todo"
    std::string id;
    std::string title;    // 풍선 알림 제목
    std::string body;     // 풍선 알림 본문
    long long fireAtMs = 0;    // 알림이 울려야 하는 시각(벽시계 ms)
    long long targetAtMs = 0;  // 일정 시작(종일 09:00) / 할 일 알림 시각
    int reminderMinutes = 0;   // 일정: 시작 몇 분 전. 할 일: 0
};

struct NotifiedEntry {
    std::string key;
    long long firedAtMs = 0;
};

inline bool KeyNotified(const std::vector<std::string>& keys, const std::string& key) {
    return std::find(keys.begin(), keys.end(), key) != keys.end();
}

// 문서의 일정·할 일에서 지금(nowWallMs) 울려야 할 알림을 모은다.
//   · 이미 울린 key(notifiedKeys)는 뺀다.
//   · fireAt <= now 이고 now - fireAt <= graceMs 인 것만.
//   · 울림 시각이 빠른 순.
inline std::vector<ReminderHit> DueReminders(const Json& doc, long long nowWallMs,
                                             const std::vector<std::string>& notifiedKeys,
                                             long long graceMs = kGraceMs) {
    std::vector<ReminderHit> hits;
    if (!doc.isObject()) return hits;

    // ── 일정 ──────────────────────────────────────────
    struct EvRem { std::string id; int minutes; };
    std::vector<EvRem> rems;
    const Json& events = doc["events"];
    if (events.isArray()) {
        for (const auto& e : events.items()) {
            if (!e.isObject()) continue;
            const std::string id = e["id"].asString();
            if (id.empty()) continue;
            const int minutes = NormalizeReminderMinutes(e["reminder"]);
            if (minutes < 0) continue;
            bool found = false;
            for (auto& r : rems) {
                if (r.id != id) continue;
                found = true;
                // 머리 일정(localSeries 가 아닌 쪽)의 값을 우선한다.
                if (!e["localSeries"].asBool()) r.minutes = minutes;
                break;
            }
            if (!found) rems.push_back(EvRem{id, minutes});
        }
    }
    if (!rems.empty()) {
        long long days = nowWallMs / 86400000LL;
        if (nowWallMs % 86400000LL < 0) days -= 1;
        const Date today = CivilFromDays(static_cast<int>(days));
        // 알림은 최대 30일 전까지 — 오늘부터 31일 뒤까지의 회차를 본다.
        const std::vector<EventView> views = BuildEventViews(doc, today, AddDays(today, 31));
        for (const auto& v : views) {
            if (v.done) continue;
            int minutes = -1;
            for (const auto& r : rems) {
                if (r.id == v.id) {
                    minutes = r.minutes;
                    break;
                }
            }
            if (minutes < 0) continue;
            const std::string clock = v.time.empty() ? std::string("09:00") : v.time;
            const long long startMs = WallMsOfDateClock(v.startKey, clock);
            if (startMs <= 0) continue;
            const long long fireMs = startMs - static_cast<long long>(minutes) * 60000LL;
            if (fireMs > nowWallMs) continue;
            if (nowWallMs - fireMs > graceMs) continue;
            char keyBuf[64];
            std::snprintf(keyBuf, sizeof(keyBuf), "|%lld", fireMs);
            ReminderHit h;
            h.key = "ev|" + v.id + "|" + v.startKey + keyBuf;
            if (KeyNotified(notifiedKeys, h.key)) continue;
            h.kind = "event";
            h.id = v.id;
            h.title = v.title;
            h.body = "[일정] " + DateLabelKo(v.startKey) +
                     (v.time.empty() ? " 종일" : " " + v.time) + " · " + ReminderLabelKo(minutes);
            h.fireAtMs = fireMs;
            h.targetAtMs = startMs;
            h.reminderMinutes = minutes;
            hits.push_back(h);
        }
    }

    // ── 할 일 ──────────────────────────────────────────
    const Json& todos = doc["todos"];
    if (todos.isArray()) {
        for (size_t i = 0; i < todos.size(); i++) {
            const Json& t = todos.at(i);
            if (!t.isObject()) continue;
            if (t["done"].asBool()) continue;
            const std::string title = CleanTodoText(t["text"].asString());
            if (title.empty()) continue;
            const Json& due = t["due"];
            if (!due.isObject()) continue;
            const std::string date = TrimTodo(due["date"].asString());
            if (!IsTodoDate(date)) continue;
            const std::string clock = TodoAlertClockOf(due);
            if (clock.empty()) continue;
            const long long fireMs = WallMsOfDateClock(date, clock);
            if (fireMs <= 0) continue;
            if (fireMs > nowWallMs) continue;
            if (nowWallMs - fireMs > graceMs) continue;
            std::string id = t["id"].asString();
            if (id.empty()) id = "idx" + std::to_string(i);
            char keyBuf[64];
            std::snprintf(keyBuf, sizeof(keyBuf), "|%lld", fireMs);
            ReminderHit h;
            h.key = "td|" + id + keyBuf;
            if (KeyNotified(notifiedKeys, h.key)) continue;
            h.kind = "todo";
            h.id = id;
            h.title = title;
            h.body = "[할 일] " + DateLabelKo(date) + " " + clock + " 알림";
            h.fireAtMs = fireMs;
            h.targetAtMs = fireMs;
            h.reminderMinutes = 0;
            hits.push_back(h);
        }
    }

    std::stable_sort(hits.begin(), hits.end(), [](const ReminderHit& a, const ReminderHit& b) {
        if (a.fireAtMs != b.fireAtMs) return a.fireAtMs < b.fireAtMs;
        if (a.kind != b.kind) return a.kind < b.kind;
        return a.key < b.key;
    });
    return hits;
}

// 오래된 기록을 버리고 최근 것만 남긴다(최신 순 → 최대 kMaxNotified개).
inline std::vector<NotifiedEntry> PruneNotified(std::vector<NotifiedEntry> list, long long nowMs,
                                                long long keepMs = kKeepMs) {
    std::vector<NotifiedEntry> kept;
    for (const auto& e : list) {
        if (e.key.empty()) continue;
        if (nowMs >= e.firedAtMs && nowMs - e.firedAtMs > keepMs) continue;
        kept.push_back(e);
    }
    std::stable_sort(kept.begin(), kept.end(), [](const NotifiedEntry& a, const NotifiedEntry& b) {
        if (a.firedAtMs != b.firedAtMs) return a.firedAtMs > b.firedAtMs;
        return a.key > b.key;
    });
    if (kept.size() > kMaxNotified) kept.resize(kMaxNotified);
    return kept;
}

// 기록 목록을 key 목록으로(시험·판정용).
inline std::vector<std::string> NotifiedKeysOf(const std::vector<NotifiedEntry>& list) {
    std::vector<std::string> out;
    for (const auto& e : list) out.push_back(e.key);
    return out;
}

}  // namespace notify
