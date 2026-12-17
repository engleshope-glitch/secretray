// 24절기 — 태양 황경 15°마다. 절기 이름과 그 날짜.
#pragma once

#include <string>
#include <vector>

#include "core.h"

namespace dc {

struct SolarTerm { double longitude; const char* name; };

const std::vector<SolarTerm>& AllSolarTerms();

// 그 해(1~12월)의 절기 날짜표 (YYYY-MM-DD → 이름)
const std::vector<std::pair<std::string, std::string>>& SolarTermsOfYear(int year);
// 그 해의 중기(황경 30°의 배수)
const std::vector<std::pair<std::string, std::string>>& MajorTermsOfYear(int year);

std::string SolarTermOf(const Date& d);       // 없으면 빈 문자열
std::string MajorSolarTermOf(const Date& d);  // 없으면 빈 문자열

}  // namespace dc
