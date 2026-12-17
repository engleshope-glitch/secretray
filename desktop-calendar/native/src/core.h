// DesktopCalendar v1.0.2 — 날짜 계산 공통 (Windows 비의존)
#pragma once

#include <string>
#include <vector>
#include <cstdint>

namespace dc {

struct Date {
    int y = 1970, m = 1, d = 1;

    bool valid() const { return y >= 1900 && y <= 2200 && m >= 1 && m <= 12 && d >= 1 && d <= 31; }
    bool operator==(const Date& o) const { return y == o.y && m == o.m && d == o.d; }
    bool operator!=(const Date& o) const { return !(*this == o); }
    bool operator<(const Date& o) const {
        if (y != o.y) return y < o.y;
        if (m != o.m) return m < o.m;
        return d < o.d;
    }
    bool operator>(const Date& o) const { return o < *this; }
    bool operator<=(const Date& o) const { return !(o < *this); }
    bool operator>=(const Date& o) const { return !(*this < o); }
};

// 1970-01-01 부터의 일수
int DaysFromCivil(int y, int m, int d);
Date CivilFromDays(int z);
Date AddDays(const Date& base, int days);
int DaysBetween(const Date& a, const Date& b);   // b - a
int WeekdayOf(const Date& d);                    // 0=일요일 … 6=토요일
bool IsLeapYear(int y);
int DaysInMonth(int y, int m);

std::string FormatIso(const Date& d);            // YYYY-MM-DD
Date ParseIso(const std::string& s, bool* ok = nullptr);

// ── ISO 시각 비교 (v1.0.17) ──────────────────────────
//   글자만 비교하면 "06:42:58.000Z" 와 "06:42:58Z"(Instant.toString 은 0밀리초를 뺀다)처럼
//   모양이 다른 값에서 어느 쪽이 새 것인지 틀린다. 시각으로 풀어서 비교한다.
// "YYYY-MM-DDTHH:MM:SS[.sss][Z|±hh:mm]" → epoch ms (읽지 못하면 0)
inline long long IsoStampToMillis(const std::string& raw) {
    if (raw.size() < 19) return 0;
    auto num = [&](size_t pos, size_t len, int* out) {
        int v = 0;
        for (size_t i = 0; i < len; i++) {
            const char c = raw[pos + i];
            if (c < '0' || c > '9') return false;
            v = v * 10 + (c - '0');
        }
        *out = v;
        return true;
    };
    int y = 0, mo = 0, d = 0, h = 0, mi = 0, s = 0;
    if (!num(0, 4, &y) || !num(5, 2, &mo) || !num(8, 2, &d) || !num(11, 2, &h) ||
        !num(14, 2, &mi) || !num(17, 2, &s))
        return 0;
    if (mo < 1 || mo > 12 || d < 1 || d > 31 || h < 0 || h > 23 || mi < 0 || mi > 59)
        return 0;
    size_t p = 19;
    long long ms = 0;
    if (p < raw.size() && raw[p] == '.') {
        p++;
        int digits = 0;
        long long frac = 0;
        while (p < raw.size() && raw[p] >= '0' && raw[p] <= '9' && digits < 9) {
            frac = frac * 10 + (raw[p] - '0');
            p++;
            digits++;
        }
        while (digits < 3) {
            frac *= 10;
            digits++;
        }
        while (digits > 3) {
            frac /= 10;
            digits--;
        }
        ms = frac;
    }
    long long offsetMin = 0;
    if (p < raw.size() && (raw[p] == '+' || raw[p] == '-')) {
        const int sign = (raw[p] == '-') ? -1 : 1;
        int oh = 0, om = 0;
        if (p + 2 < raw.size()) oh = (raw[p + 1] - '0') * 10 + (raw[p + 2] - '0');
        const size_t colon = raw.find(':', p + 1);
        if (colon != std::string::npos && colon + 2 < raw.size())
            om = (raw[colon + 1] - '0') * 10 + (raw[colon + 2] - '0');
        offsetMin = sign * (oh * 60 + om);
    }
    const long long days = DaysFromCivil(y, mo, d);
    return ((days * 24 + h) * 60 + mi) * 60000LL + s * 1000LL + ms - offsetMin * 60000LL;
}

// a 와 b 를 시각으로 비교 — 둘 다 못 읽으면 글자 비교.  a 가 뒤면 1, 같으면 0, 앞이면 -1.
inline int StampCompare(const std::string& a, const std::string& b) {
    if (a.empty() && b.empty()) return 0;
    if (a.empty()) return -1;
    if (b.empty()) return 1;
    const long long am = IsoStampToMillis(a);
    const long long bm = IsoStampToMillis(b);
    if (am > 0 && bm > 0) return am == bm ? 0 : (am > bm ? 1 : -1);
    return a == b ? 0 : (a > b ? 1 : -1);
}


}  // namespace dc
