// 대한민국 공휴일(대체공휴일 포함) 계산 — v1.0.1 Core/KoreanHolidays.cs 를 옮긴 것
#pragma once

#include <string>
#include <vector>

#include "core.h"

namespace dc {

struct Holiday {
    Date date;
    std::string name;
    bool substitute = false;
};

const std::vector<Holiday>& HolidaysOfYear(int year);
std::string HolidayNameOf(const Date& d);   // 없으면 빈 문자열
bool IsHoliday(const Date& d);

}  // namespace dc
