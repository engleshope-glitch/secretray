// 천문 계산 — 한국천문연구원(KASI) 월력요항과 같은 정의
//  ① 삭(朔, 새 달) 시각  ② 태양의 겉보기 황경(24절기)
// .NET v1.0.1 Core/Astro.cs 를 그대로 옮긴 것. 1950~2050년 날짜 판정에 충분한 정밀도.
#pragma once

#include "core.h"

namespace dc {

constexpr double kJ2000 = 2451545.0;

double JulianFromCivilUtc(int y, int m, int d, double hourUtc = 0.0);
Date KstDateFromJd(double jdUt);          // UT 율리우스일 → 한국표준시 날짜
double DeltaTSeconds(double year);
double SunApparentLongitude(double jdTt);
double NewMoon(double k);                 // k번째 삭(UT 율리우스일)
double SolarLongitudeInstant(double targetLongitude, int year);

}  // namespace dc
