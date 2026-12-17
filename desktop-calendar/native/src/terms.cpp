#include "terms.h"

#include <algorithm>
#include <cmath>
#include <map>

#include "astro.h"

namespace dc {
namespace {

std::map<int, std::vector<std::pair<std::string, std::string>>> g_yearCache;
std::map<int, std::vector<std::pair<std::string, std::string>>> g_majorCache;

std::string Lookup(const std::vector<std::pair<std::string, std::string>>& table, const Date& d) {
    const std::string key = FormatIso(d);
    for (const auto& kv : table) {
        if (kv.first == key) return kv.second;
    }
    return std::string();
}

}  // namespace

const std::vector<SolarTerm>& AllSolarTerms() {
    static const std::vector<SolarTerm> kTerms = {
        {315, "입춘"}, {330, "우수"}, {345, "경칩"}, {0, "춘분"},   {15, "청명"},  {30, "곡우"},
        {45, "입하"},  {60, "소만"},  {75, "망종"},  {90, "하지"},  {105, "소서"}, {120, "대서"},
        {135, "입추"}, {150, "처서"}, {165, "백로"}, {180, "추분"}, {195, "한로"}, {210, "상강"},
        {225, "입동"}, {240, "소설"}, {255, "대설"}, {270, "동지"}, {285, "소한"}, {300, "대한"},
    };
    return kTerms;
}

const std::vector<std::pair<std::string, std::string>>& SolarTermsOfYear(int year) {
    auto it = g_yearCache.find(year);
    if (it != g_yearCache.end()) return it->second;

    std::vector<std::pair<std::string, std::string>> table;
    for (const auto& term : AllSolarTerms()) {
        double jd = SolarLongitudeInstant(term.longitude, year);
        Date date = KstDateFromJd(jd);
        if (date.y != year) continue;
        table.emplace_back(FormatIso(date), std::string(term.name));
    }
    std::sort(table.begin(), table.end(),
              [](const std::pair<std::string, std::string>& a,
                 const std::pair<std::string, std::string>& b) { return a.first < b.first; });
    auto res = g_yearCache.emplace(year, std::move(table));
    return res.first->second;
}

const std::vector<std::pair<std::string, std::string>>& MajorTermsOfYear(int year) {
    auto it = g_majorCache.find(year);
    if (it != g_majorCache.end()) return it->second;

    std::vector<std::pair<std::string, std::string>> table;
    for (const auto& term : AllSolarTerms()) {
        if (std::fabs(std::fmod(term.longitude, 30.0)) > 0.001) continue;
        double jd = SolarLongitudeInstant(term.longitude, year);
        Date date = KstDateFromJd(jd);
        if (date.y != year) continue;
        table.emplace_back(FormatIso(date), std::string(term.name));
    }
    std::sort(table.begin(), table.end(),
              [](const std::pair<std::string, std::string>& a,
                 const std::pair<std::string, std::string>& b) { return a.first < b.first; });
    auto res = g_majorCache.emplace(year, std::move(table));
    return res.first->second;
}

std::string SolarTermOf(const Date& d) { return Lookup(SolarTermsOfYear(d.y), d); }

std::string MajorSolarTermOf(const Date& d) { return Lookup(MajorTermsOfYear(d.y), d); }

}  // namespace dc
