#include "holidays.h"

#include <algorithm>
#include <map>
#include <set>

#include "lunar.h"

namespace dc {
namespace {

std::map<int, std::vector<Holiday>> g_cache;

struct BaseItem {
    Date date;
    std::string name;
};

bool StartsWith(const std::string& s, const std::string& prefix) {
    return s.size() >= prefix.size() && s.compare(0, prefix.size(), prefix) == 0;
}

std::string Join(const std::vector<std::string>& items, const std::string& sep) {
    std::string out;
    for (size_t i = 0; i < items.size(); i++) {
        if (i) out += sep;
        out += items[i];
    }
    return out;
}

bool OverlapsOther(const std::vector<BaseItem>& base, const Date& d, const std::string& family) {
    for (const auto& item : base) {
        if (!(item.date == d)) continue;
        if (!StartsWith(item.name, family)) return true;
    }
    return false;
}

Date NextFreeWeekday(const std::map<std::string, Holiday>& map, const std::set<std::string>& baseKeys,
                     const Date& date) {
    Date d = AddDays(date, 1);
    for (int i = 0; i < 30; i++, d = AddDays(d, 1)) {
        int w = WeekdayOf(d);
        if (w == 0 || w == 6) continue;  // 일·토
        std::string key = FormatIso(d);
        if (map.count(key) || baseKeys.count(key)) continue;
        return d;
    }
    return d;
}

void PutSub(std::map<std::string, Holiday>& map, const Date& date, const std::string& name) {
    std::string key = FormatIso(date);
    if (map.count(key)) return;
    Holiday h;
    h.date = date;
    h.name = name + " 대체";
    h.substitute = true;
    map[key] = h;
}

void AddLunarBase(std::vector<BaseItem>& list, int year, int month, int day, const std::string& name,
                  int before, int after) {
    Date solar;
    if (!LunarToSolar(year, month, day, false, &solar)) return;
    for (int offset = before; offset <= after; offset++) {
        BaseItem item;
        item.date = AddDays(solar, offset);
        item.name = (offset == 0) ? name : (name + " 연휴");
        list.push_back(item);
    }
}

void BuildYear(int year, std::vector<Holiday>* out) {
    std::vector<BaseItem> base;

    auto add = [&](int m, int d, const std::string& name) {
        BaseItem item;
        item.date = Date{year, m, d};
        item.name = name;
        base.push_back(item);
    };

    add(1, 1, "신정");
    add(3, 1, "삼일절");
    add(5, 5, "어린이날");
    add(6, 6, "현충일");
    add(8, 15, "광복절");
    add(10, 3, "개천절");
    add(10, 9, "한글날");
    add(12, 25, "기독탄신일");

    AddLunarBase(base, year, 1, 1, "설날", -1, 1);
    AddLunarBase(base, year, 8, 15, "추석", -1, 1);
    {
        Date solar;
        if (LunarToSolar(year, 4, 8, false, &solar)) {
            BaseItem item;
            item.date = solar;
            item.name = "부처님오신날";
            base.push_back(item);
        }
    }

    static const struct {
        const char* date;
        const char* name;
    } kElectionDays[] = {
        {"2020-04-15", "국회의원 선거"}, {"2022-03-09", "대통령 선거"}, {"2022-06-01", "지방 선거"},
        {"2024-04-10", "국회의원 선거"}, {"2025-06-03", "대통령 선거"}, {"2026-06-03", "지방 선거"},
        {"2028-04-12", "국회의원 선거"},
    };
    for (const auto& e : kElectionDays) {
        bool ok = false;
        Date d = ParseIso(e.date, &ok);
        if (ok && d.y == year) {
            BaseItem item;
            item.date = d;
            item.name = e.name;
            base.push_back(item);
        }
    }

    std::sort(base.begin(), base.end(),
              [](const BaseItem& a, const BaseItem& b) { return a.date < b.date; });

    std::map<std::string, Holiday> map;
    for (const auto& item : base) {
        std::string key = FormatIso(item.date);
        if (map.count(key)) continue;  // 같은 날짜는 먼저 넣은 이름
        Holiday h;
        h.date = item.date;
        h.name = item.name;
        map[key] = h;
    }

    std::set<std::string> baseKeys;
    for (const auto& item : base) baseKeys.insert(FormatIso(item.date));

    // 설날·추석 연휴
    if (year >= 2014) {
        struct Family { const char* name; int month; int day; };
        const Family families[2] = {{"설날", 1, 1}, {"추석", 8, 15}};
        for (const auto& fam : families) {
            Date solar;
            if (!LunarToSolar(year, fam.month, fam.day, false, &solar)) continue;
            Date days[3] = {AddDays(solar, -1), solar, AddDays(solar, 1)};
            bool need = false;
            for (const auto& d : days) {
                if (WeekdayOf(d) == 0 || OverlapsOther(base, d, fam.name)) need = true;
            }
            if (!need) continue;
            Date sub = NextFreeWeekday(map, baseKeys, days[2]);
            PutSub(map, sub, fam.name);
        }
    }

    // 단일 공휴일
    struct Single {
        std::string name;
        Date date;
        int fromYear;
    };
    std::vector<Single> singles{
        {"삼일절", Date{year, 3, 1}, 2021},
        {"어린이날", Date{year, 5, 5}, 2014},
        {"광복절", Date{year, 8, 15}, 2021},
        {"개천절", Date{year, 10, 3}, 2021},
        {"한글날", Date{year, 10, 9}, 2021},
        {"기독탄신일", Date{year, 12, 25}, 2023},
    };
    if (year >= 2023) {
        Date buddha;
        if (LunarToSolar(year, 4, 8, false, &buddha)) {
            singles.push_back({"부처님오신날", buddha, 2023});
        }
    }

    // 같은 날짜에 두 공휴일이 겹치면 한 번만 대체한다.
    std::map<std::string, std::vector<std::string>> groups;
    for (const auto& s : singles) {
        if (year < s.fromYear) continue;
        groups[FormatIso(s.date)].push_back(s.name);
    }
    for (const auto& group : groups) {
        bool ok = false;
        Date date = ParseIso(group.first, &ok);
        if (!ok) continue;
        const std::vector<std::string>& names = group.second;
        int w = WeekdayOf(date);
        bool isWeekend = (w == 0 || w == 6);
        bool conflict = false;
        for (const auto& n : names) {
            if (OverlapsOther(base, date, n)) conflict = true;
        }
        if (!isWeekend && !conflict) continue;
        Date sub = NextFreeWeekday(map, baseKeys, date);
        PutSub(map, sub, Join(names, "·"));
    }

    out->clear();
    for (const auto& kv : map) out->push_back(kv.second);
}

}  // namespace

const std::vector<Holiday>& HolidaysOfYear(int year) {
    auto it = g_cache.find(year);
    if (it != g_cache.end()) return it->second;
    std::vector<Holiday> list;
    BuildYear(year, &list);
    auto res = g_cache.emplace(year, std::move(list));
    return res.first->second;
}

std::string HolidayNameOf(const Date& d) {
    const std::string key = FormatIso(d);
    for (const auto& h : HolidaysOfYear(d.y)) {
        if (FormatIso(h.date) == key) return h.name;
    }
    return std::string();
}

bool IsHoliday(const Date& d) { return !HolidayNameOf(d).empty(); }

}  // namespace dc
