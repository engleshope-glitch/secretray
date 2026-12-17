// 한국 음력 ↔ 양력 변환 (한국천문연구원 월력요항과 같은 정의)
#pragma once

#include <string>
#include <vector>

#include "core.h"

namespace dc {

struct LunarMonth {
    int number = 1;   // 1~12
    bool leap = false;
    Date start;
    Date next;
};

const std::vector<LunarMonth>& LunarMonths(int lunarYear);

Date WinterSolsticeOf(int year);
bool LunarToSolar(int year, int month, int day, bool leap, Date* out);
struct LunarDate {
    int year = 0, month = 0, day = 0;
    bool leap = false;
};
bool SolarToLunar(const Date& solar, LunarDate* out);

std::string LunarMonthName(int month, bool leap);
std::string LunarText(const Date& solar);  // "10.25" 형태 (없으면 빈 문자열)

}  // namespace dc
