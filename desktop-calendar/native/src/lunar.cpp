#include "lunar.h"

#include <cmath>
#include <cstdio>
#include <map>

#include "astro.h"
#include "terms.h"

namespace dc {
namespace {

std::map<int, std::vector<LunarMonth>> g_cache;

// date 또는 그 이전의 가장 가까운 삭
Date NewMoonOnOrBefore(const Date& date) {
    double jd = JulianFromCivilUtc(date.y, date.m, date.d) - 0.375 + 1.0;
    double k = std::floor((jd - 2451550.09766) / 29.530588861 + 0.5);
    double best = -1e300;
    for (int i = -2; i <= 2; i++) {
        double nm = NewMoon(k + i);
        if (nm <= jd && nm > best) best = nm;
    }
    if (best < -1e299) best = NewMoon(k - 2);
    return KstDateFromJd(best);
}

Date NextNewMoon(const Date& kstDate) {
    double jd = JulianFromCivilUtc(kstDate.y, kstDate.m, kstDate.d) - 0.375;
    double k = std::floor((jd - 2451550.09766) / 29.530588861 + 0.5);
    double best = 1e300;
    for (int i = -1; i <= 3; i++) {
        double nm = NewMoon(k + i);
        if (nm > jd + 1.0 && nm < best) best = nm;
    }
    return KstDateFromJd(best);
}

bool ContainsMajorTerm(const Date& startInclusive, const Date& endExclusive) {
    for (Date d = startInclusive; d < endExclusive; d = AddDays(d, 1)) {
        if (!MajorSolarTermOf(d).empty()) return true;
    }
    return false;
}

void BuildMonths(int lunarYear, std::vector<LunarMonth>* out) {
    Date wsPrev = WinterSolsticeOf(lunarYear - 1);
    Date wsThis = WinterSolsticeOf(lunarYear);
    Date startOf11Prev = NewMoonOnOrBefore(wsPrev);
    Date startOf11This = NewMoonOnOrBefore(wsThis);

    std::vector<Date> starts{startOf11Prev};
    Date cursor = startOf11Prev;
    int guard = 0;
    while (cursor < startOf11This && guard++ < 20) {
        cursor = NextNewMoon(cursor);
        if (!(starts.back() < cursor)) break;
        starts.push_back(cursor);
    }

    int number = 11;
    bool leapUsed = false;
    for (size_t i = 0; i + 1 < starts.size(); i++) {
        LunarMonth m;
        m.start = starts[i];
        m.next = starts[i + 1];
        bool hasMajor = ContainsMajorTerm(m.start, m.next);
        if (i > 0 && !hasMajor && !leapUsed) {
            m.leap = true;
            leapUsed = true;
        } else if (i > 0) {
            number = number % 12 + 1;
        }
        m.number = number;
        out->push_back(m);
    }
}

}  // namespace

Date WinterSolsticeOf(int year) {
    double jd = SolarLongitudeInstant(270, year);
    return KstDateFromJd(jd);
}

const std::vector<LunarMonth>& LunarMonths(int lunarYear) {
    auto it = g_cache.find(lunarYear);
    if (it != g_cache.end()) return it->second;
    std::vector<LunarMonth> months;
    BuildMonths(lunarYear, &months);
    auto res = g_cache.emplace(lunarYear, std::move(months));
    return res.first->second;
}

bool LunarToSolar(int year, int month, int day, bool leap, Date* out) {
    if (month < 1 || month > 12 || day < 1 || day > 30) return false;
    const int years[3] = {year - 1, year, year + 1};
    for (int idx = 0; idx < 3; idx++) {
        int y = years[idx];
        const std::vector<LunarMonth>& months = LunarMonths(y);
        for (const auto& m : months) {
            if (m.number != month || m.leap != leap) continue;
            Date solar = AddDays(m.start, day - 1);
            if (!(solar < m.next)) return false;  // 그 달에 없는 날(29일까지인 달의 30일)
            if (solar.y == year || y == year) {
                if (out) *out = solar;
                return true;
            }
        }
    }
    return false;
}

bool SolarToLunar(const Date& solar, LunarDate* out) {
    for (int y = solar.y - 1; y <= solar.y + 1; y++) {
        const std::vector<LunarMonth>& months = LunarMonths(y);
        for (const auto& m : months) {
            if (solar < m.start) continue;
            if (!(solar < m.next)) continue;
            if (out) {
                out->year = y;
                out->month = m.number;
                out->day = DaysBetween(m.start, solar) + 1;
                out->leap = m.leap;
            }
            return true;
        }
    }
    return false;
}

std::string LunarMonthName(int month, bool leap) {
    static const char* names[12] = {"정월", "2월", "3월", "4월",  "5월",  "6월",
                                    "7월",  "8월", "9월", "10월", "11월", "12월"};
    std::string name;
    if (month >= 1 && month <= 12) {
        name = names[month - 1];
    } else {
        name = std::to_string(month) + "월";
    }
    return leap ? ("윤" + name) : name;
}

std::string LunarText(const Date& solar) {
    LunarDate l;
    if (!SolarToLunar(solar, &l)) return std::string();
    char buf[32];
    std::snprintf(buf, sizeof(buf), "%d.%d", l.month, l.day);
    return std::string(buf);
}

}  // namespace dc
