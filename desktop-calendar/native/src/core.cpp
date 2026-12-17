#include "core.h"

#include <cstdio>

namespace dc {

int DaysFromCivil(int y, int m, int d) {
    // Howard Hinnant 의 civil_from_days 역변환 (1900~2200 범위에서 충분)
    y -= m <= 2;
    const int era = (y >= 0 ? y : y - 399) / 400;
    const unsigned yoe = static_cast<unsigned>(y - era * 400);
    const unsigned doy = static_cast<unsigned>((153 * (m + (m > 2 ? -3 : 9)) + 2) / 5 + d - 1);
    const unsigned doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    return era * 146097 + static_cast<int>(doe) - 719468;
}

Date CivilFromDays(int z) {
    z += 719468;
    const int era = (z >= 0 ? z : z - 146096) / 146097;
    const unsigned doe = static_cast<unsigned>(z - era * 146097);
    const unsigned yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
    const int y = static_cast<int>(yoe) + era * 400;
    const unsigned doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    const unsigned mp = (5 * doy + 2) / 153;
    const unsigned d = doy - (153 * mp + 2) / 5 + 1;
    const unsigned m = mp + (mp < 10 ? 3 : -9);
    return Date{y + (m <= 2), static_cast<int>(m), static_cast<int>(d)};
}

Date AddDays(const Date& base, int days) {
    return CivilFromDays(DaysFromCivil(base.y, base.m, base.d) + days);
}

int DaysBetween(const Date& a, const Date& b) {
    return DaysFromCivil(b.y, b.m, b.d) - DaysFromCivil(a.y, a.m, a.d);
}

int WeekdayOf(const Date& d) {
    // 1970-01-01 은 목요일(4)
    int z = DaysFromCivil(d.y, d.m, d.d);
    int w = (z + 4) % 7;
    if (w < 0) w += 7;
    return w;
}

bool IsLeapYear(int y) { return (y % 4 == 0 && y % 100 != 0) || (y % 400 == 0); }

int DaysInMonth(int y, int m) {
    static const int days[12] = {31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};
    if (m < 1 || m > 12) return 0;
    if (m == 2 && IsLeapYear(y)) return 29;
    return days[m - 1];
}

std::string FormatIso(const Date& d) {
    char buf[16];
    std::snprintf(buf, sizeof(buf), "%04d-%02d-%02d", d.y, d.m, d.d);
    return std::string(buf);
}

Date ParseIso(const std::string& s, bool* ok) {
    int y = 0, m = 0, d = 0;
    bool good = s.size() >= 10 && std::sscanf(s.c_str(), "%d-%d-%d", &y, &m, &d) == 3;
    if (good) {
        if (m < 1 || m > 12 || d < 1 || d > 31) good = false;
    }
    if (ok) *ok = good;
    if (!good) return Date{};
    return Date{y, m, d};
}

}  // namespace dc
