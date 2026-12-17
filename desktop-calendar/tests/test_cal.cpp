// 순수 계산 코드 검증 — Linux 에서 실행 (Windows GUI 코드와 무관)
#include <cstdio>
#include <map>
#include <string>
#include <vector>

#include "../native/src/core.h"
#include "../native/src/holidays.h"
#include "../native/src/lunar.h"
#include "../native/src/terms.h"

using namespace dc;

static int g_pass = 0;
static int g_fail = 0;

static void Check(bool cond, const std::string& what, const std::string& detail = "") {
    if (cond) {
        g_pass++;
    } else {
        g_fail++;
        std::printf("FAIL: %s %s\n", what.c_str(), detail.c_str());
    }
}

static void EqStr(const std::string& got, const std::string& want, const std::string& what) {
    Check(got == want, what, "got=" + got + " want=" + want);
}

static std::string IsoOfLunar(int y, int m, int d, bool leap = false) {
    Date out;
    if (!LunarToSolar(y, m, d, leap, &out)) return "none";
    return FormatIso(out);
}

int main() {
    // 1) 설날
    struct { int y; const char* d; } seollal[] = {
        {2020, "2020-01-25"}, {2021, "2021-02-12"}, {2022, "2022-02-01"}, {2023, "2023-01-22"},
        {2024, "2024-02-10"}, {2025, "2025-01-29"}, {2026, "2026-02-17"}, {2027, "2027-02-07"},
    };
    for (const auto& c : seollal) EqStr(IsoOfLunar(c.y, 1, 1), c.d, "설날 " + std::to_string(c.y));

    // 2) 추석
    struct { int y; const char* d; } chuseok[] = {
        {2020, "2020-10-01"}, {2021, "2021-09-21"}, {2022, "2022-09-10"}, {2023, "2023-09-29"},
        {2024, "2024-09-17"}, {2025, "2025-10-06"}, {2026, "2026-09-25"},
    };
    for (const auto& c : chuseok) EqStr(IsoOfLunar(c.y, 8, 15), c.d, "추석 " + std::to_string(c.y));

    // 3) 부처님오신날
    struct { int y; const char* d; } buddha[] = {
        {2023, "2023-05-27"}, {2024, "2024-05-15"}, {2025, "2025-05-05"}, {2026, "2026-05-24"},
    };
    for (const auto& c : buddha) EqStr(IsoOfLunar(c.y, 4, 8), c.d, "부처님 " + std::to_string(c.y));

    // 4) 양력 → 음력 왕복
    const char* roundTrip[] = {"2026-02-17", "2026-09-25", "2024-02-10", "2025-10-06", "2026-12-03"};
    for (const char* key : roundTrip) {
        bool ok = false;
        Date d = ParseIso(key, &ok);
        LunarDate l;
        Check(ok && SolarToLunar(d, &l), std::string("음력 변환 ") + key);
        Date back;
        bool conv = LunarToSolar(l.year, l.month, l.day, l.leap, &back);
        EqStr(conv ? FormatIso(back) : "none", key, std::string("왕복 ") + key);
    }

    // 5) 윤달
    EqStr(IsoOfLunar(2025, 6, 1, true), "2025-07-25", "2025 윤6월 1일");
    EqStr(IsoOfLunar(2025, 6, 1, false), "2025-06-25", "2025 6월 1일");

    // 6) 설날 연휴 3일
    {
        int count = 0;
        std::vector<std::string> dates;
        for (const auto& h : HolidaysOfYear(2026)) {
            if (h.name.compare(0, 6, "설날") == 0) {
                count++;
                dates.push_back(FormatIso(h.date));
            }
        }
        Check(count == 3, "설날 연휴 3일", "count=" + std::to_string(count));
        for (const char* want : {"2026-02-16", "2026-02-17", "2026-02-18"}) {
            bool found = false;
            for (const auto& s : dates) if (s == want) found = true;
            Check(found, std::string("설날 연휴 ") + want);
        }
    }

    // 7) 대체공휴일 2026
    {
        std::map<std::string, std::string> map;
        for (const auto& h : HolidaysOfYear(2026)) map[FormatIso(h.date)] = h.name;
        EqStr(map["2026-03-02"], "삼일절 대체", "2026-03-02");
        EqStr(map["2026-05-25"], "부처님오신날 대체", "2026-05-25");
        EqStr(map["2026-08-17"], "광복절 대체", "2026-08-17");
        EqStr(map["2026-10-05"], "개천절 대체", "2026-10-05");
        Check(map.find("2026-01-02") == map.end(), "2026-01-02 대체 없음");
        Check(map.find("2026-06-08") == map.end(), "2026-06-08 대체 없음");
    }

    // 8) 대체공휴일 2025
    {
        std::map<std::string, std::string> map;
        for (const auto& h : HolidaysOfYear(2025)) map[FormatIso(h.date)] = h.name;
        EqStr(map["2025-03-03"], "삼일절 대체", "2025-03-03");
        EqStr(map["2025-05-06"], "어린이날·부처님오신날 대체", "2025-05-06");
        EqStr(map["2025-10-08"], "추석 대체", "2025-10-08");
    }

    // 9) 한글날·개천절 대체 없음
    {
        std::map<std::string, std::string> map;
        for (const auto& h : HolidaysOfYear(2026)) map[FormatIso(h.date)] = h.name;
        EqStr(map["2026-10-09"], "한글날", "2026-10-09");
        Check(map.find("2026-10-12") == map.end(), "2026-10-12 없음");
    }

    // 10) 선거일
    {
        bool ok = false;
        EqStr(HolidayNameOf(ParseIso("2026-06-03", &ok)), "지방 선거", "2026-06-03 선거일");
        EqStr(HolidayNameOf(ParseIso("2024-04-10", &ok)), "국회의원 선거", "2024-04-10 선거일");
    }

    // 11) 24절기 2025
    {
        const char* expected[][2] = {
            {"2025-01-05", "소한"}, {"2025-01-20", "대한"}, {"2025-02-03", "입춘"}, {"2025-02-18", "우수"},
            {"2025-03-05", "경칩"}, {"2025-03-20", "춘분"}, {"2025-04-04", "청명"}, {"2025-04-20", "곡우"},
            {"2025-05-05", "입하"}, {"2025-05-21", "소만"}, {"2025-06-05", "망종"}, {"2025-06-21", "하지"},
            {"2025-07-07", "소서"}, {"2025-07-22", "대서"}, {"2025-08-07", "입추"}, {"2025-08-23", "처서"},
            {"2025-09-07", "백로"}, {"2025-09-23", "추분"}, {"2025-10-08", "한로"}, {"2025-10-23", "상강"},
            {"2025-11-07", "입동"}, {"2025-11-22", "소설"}, {"2025-12-07", "대설"}, {"2025-12-22", "동지"},
        };
        for (const auto& e : expected) {
            bool ok = false;
            EqStr(SolarTermOf(ParseIso(e[0], &ok)), e[1], std::string("2025 절기 ") + e[0]);
        }
    }

    // 12) 24절기 2026
    {
        const char* expected[][2] = {
            {"2026-01-05", "소한"}, {"2026-01-20", "대한"}, {"2026-02-04", "입춘"}, {"2026-02-19", "우수"},
            {"2026-03-05", "경칩"}, {"2026-03-20", "춘분"}, {"2026-04-05", "청명"}, {"2026-04-20", "곡우"},
            {"2026-05-05", "입하"}, {"2026-05-21", "소만"}, {"2026-06-06", "망종"}, {"2026-06-21", "하지"},
            {"2026-07-07", "소서"}, {"2026-07-23", "대서"}, {"2026-08-07", "입추"}, {"2026-08-23", "처서"},
            {"2026-09-07", "백로"}, {"2026-09-23", "추분"}, {"2026-10-08", "한로"}, {"2026-10-23", "상강"},
            {"2026-11-07", "입동"}, {"2026-11-22", "소설"}, {"2026-12-07", "대설"}, {"2026-12-22", "동지"},
        };
        for (const auto& e : expected) {
            bool ok = false;
            EqStr(SolarTermOf(ParseIso(e[0], &ok)), e[1], std::string("2026 절기 ") + e[0]);
        }
    }

    // 13) 절기 간격 13~17일, 한 해 24개
    for (int year : {2024, 2025, 2026, 2027}) {
        const auto& table = SolarTermsOfYear(year);
        Check(table.size() == 24, std::to_string(year) + " 절기 24개",
              "count=" + std::to_string(table.size()));
        for (size_t i = 1; i < table.size(); i++) {
            bool ok1 = false, ok2 = false;
            Date a = ParseIso(table[i - 1].first, &ok1);
            Date b = ParseIso(table[i].first, &ok2);
            int gap = DaysBetween(a, b);
            Check(gap >= 13 && gap <= 17, std::to_string(year) + " 절기 간격", table[i].first);
        }
    }

    // 14) 동지 12/21~22
    for (int year : {2024, 2025, 2026, 2027}) {
        Date ws = WinterSolsticeOf(year);
        Check(ws.m == 12 && (ws.d == 21 || ws.d == 22),
              std::to_string(year) + " 동지", FormatIso(ws));
    }

    // 15) 12월 3일 음력 표기 (앱 캡션용)
    {
        bool ok = false;
        Date d = ParseIso("2026-12-03", &ok);
        std::printf("2026-12-03 음력 = %s (절기 %s)\n", LunarText(d).c_str(), SolarTermOf(d).c_str());
        Check(!LunarText(d).empty(), "음력 표기");
    }

    // 16) 요일·윤년
    {
        bool ok = false;
        Check(WeekdayOf(ParseIso("2026-12-03", &ok)) == 4, "2026-12-03 목요일");
        Check(WeekdayOf(ParseIso("2026-12-06", &ok)) == 0, "2026-12-06 일요일");
        Check(DaysInMonth(2024, 2) == 29, "2024-02 29일");
        Check(DaysInMonth(2026, 2) == 28, "2026-02 28일");
    }

    std::printf("\n%d passed, %d failed\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
