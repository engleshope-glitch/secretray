#include "astro.h"

#include <cmath>

namespace dc {
namespace {

constexpr double kPi = 3.14159265358979323846;

double Rad(double deg) { return deg * kPi / 180.0; }

double Norm360(double deg) {
    double v = std::fmod(deg, 360.0);
    if (v < 0) v += 360.0;
    return v;
}

}  // namespace

double JulianFromCivilUtc(int y, int m, int d, double hourUtc) {
    int yy = y;
    int mm = m;
    double dd = static_cast<double>(d) + hourUtc / 24.0;
    if (mm <= 2) {
        yy -= 1;
        mm += 12;
    }
    double a = std::floor(yy / 100.0);
    double b = 2 - a + std::floor(a / 4.0);
    return std::floor(365.25 * (yy + 4716)) + std::floor(30.6001 * (mm + 1)) + dd + b - 1524.5;
}

Date KstDateFromJd(double jdUt) {
    // UT → KST(+9h) → 그 날짜
    double shifted = jdUt + 9.0 / 24.0;
    long long z = static_cast<long long>(std::floor(shifted + 0.5));
    // 율리우스일 정수 → 그레고리력 날짜
    long long a = z;
    if (z >= 2299161LL) {
        double alpha = std::floor((static_cast<double>(z) - 1867216.25) / 36524.25);
        a = static_cast<long long>(z + 1 + alpha - std::floor(alpha / 4.0));
    }
    long long b = a + 1524;
    long long c = static_cast<long long>(std::floor((static_cast<double>(b) - 122.1) / 365.25));
    long long d0 = static_cast<long long>(std::floor(365.25 * static_cast<double>(c)));
    long long e = static_cast<long long>(std::floor((static_cast<double>(b - d0)) / 30.6001));
    int day = static_cast<int>(b - d0 - static_cast<long long>(std::floor(30.6001 * static_cast<double>(e))));
    int month = e < 14 ? static_cast<int>(e - 1) : static_cast<int>(e - 13);
    int year = month > 2 ? static_cast<int>(c - 4716) : static_cast<int>(c - 4715);
    return Date{year, month, day};
}

double DeltaTSeconds(double year) {
    double t = year - 2000.0;
    if (t >= -5.0 && t <= 60.0) return 62.92 + 0.32217 * t + 0.005589 * t * t;
    return 63.86 + 0.33 * t - 0.005 * t * t;
}

double SunApparentLongitude(double jdTt) {
    double t = (jdTt - kJ2000) / 36525.0;
    double l0 = 280.46646 + 36000.76983 * t + 0.0003032 * t * t;
    double m = 357.52911 + 35999.05029 * t - 0.0001537 * t * t;
    double c = (1.914602 - 0.004817 * t - 0.000014 * t * t) * std::sin(Rad(m)) +
               (0.019993 - 0.000101 * t) * std::sin(Rad(2 * m)) +
               0.000289 * std::sin(Rad(3 * m));
    double trueLong = l0 + c;
    double omega = 125.04 - 1934.136 * t;
    return Norm360(trueLong - 0.00569 - 0.00478 * std::sin(Rad(omega)));
}

double NewMoon(double k) {
    double t = k / 1236.85;
    double t2 = t * t;
    double t3 = t2 * t;
    double t4 = t3 * t;

    double jde = 2451550.09766 + 29.530588861 * k + 0.00015437 * t2 - 0.000000150 * t3 +
                 0.00000000073 * t4;
    double e = 1 - 0.002516 * t - 0.0000074 * t2;
    double m = 2.5534 + 29.10535670 * k - 0.0000014 * t2 - 0.00000011 * t3;
    double mp = 201.5643 + 385.81693528 * k + 0.0107582 * t2 + 0.00001238 * t3 - 0.000000058 * t4;
    double f = 160.7108 + 390.67050284 * k - 0.0016118 * t2 - 0.00000227 * t3 + 0.000000011 * t4;
    double omega = 124.7746 - 1.56375588 * k + 0.0020672 * t2 + 0.00000215 * t3;

    jde += -0.40720 * std::sin(Rad(mp)) + 0.17241 * e * std::sin(Rad(m)) +
           0.01608 * std::sin(Rad(2 * mp)) + 0.01039 * std::sin(Rad(2 * f)) +
           0.00739 * e * std::sin(Rad(mp - m)) - 0.00514 * e * std::sin(Rad(mp + m)) +
           0.00208 * e * e * std::sin(Rad(2 * m)) - 0.00111 * std::sin(Rad(mp - 2 * f)) -
           0.00057 * std::sin(Rad(mp + 2 * f)) + 0.00056 * e * std::sin(Rad(2 * mp + m)) -
           0.00042 * std::sin(Rad(3 * mp)) + 0.00042 * e * std::sin(Rad(m + 2 * f)) +
           0.00038 * e * std::sin(Rad(m - 2 * f)) - 0.00024 * e * std::sin(Rad(2 * mp - m)) -
           0.00017 * std::sin(Rad(omega)) - 0.00007 * std::sin(Rad(mp + 2 * m)) +
           0.00004 * std::sin(Rad(2 * mp - 2 * f)) + 0.00004 * std::sin(Rad(3 * m)) +
           0.00003 * std::sin(Rad(mp + m - 2 * f)) + 0.00003 * std::sin(Rad(2 * mp + 2 * f)) -
           0.00003 * std::sin(Rad(mp + m + 2 * f)) + 0.00003 * std::sin(Rad(mp - m + 2 * f)) -
           0.00002 * std::sin(Rad(mp - m - 2 * f)) - 0.00002 * std::sin(Rad(3 * mp + m)) +
           0.00002 * std::sin(Rad(4 * mp));

    const double a[14] = {
        299.77 + 0.107408 * k - 0.009173 * t2,
        251.88 + 0.016321 * k,
        251.83 + 26.651886 * k,
        349.42 + 36.412478 * k,
        84.66 + 18.206239 * k,
        141.74 + 53.303771 * k,
        207.14 + 2.453732 * k,
        154.84 + 7.306860 * k,
        34.52 + 27.261239 * k,
        207.19 + 0.121824 * k,
        291.34 + 1.844379 * k,
        161.72 + 24.198154 * k,
        239.56 + 25.513099 * k,
        331.55 + 3.592518 * k,
    };
    const double coeff[14] = {0.000325, 0.000165, 0.000164, 0.000126, 0.000110, 0.000062, 0.000060,
                              0.000056, 0.000047, 0.000042, 0.000040, 0.000037, 0.000035, 0.000023};
    for (int i = 0; i < 14; i++) jde += coeff[i] * std::sin(Rad(a[i]));

    double year = 2000.0 + k * 0.08085;
    return jde - DeltaTSeconds(year) / 86400.0;
}

double SolarLongitudeInstant(double targetLongitude, int year) {
    double jd = JulianFromCivilUtc(year, 1, 1);
    double delta = Norm360(targetLongitude - 280.0);
    double guess = jd + delta / 360.0 * 365.2422;
    for (int i = 0; i < 12; i++) {
        double lon = SunApparentLongitude(guess);
        double diff = Norm360(targetLongitude - lon);
        if (diff > 180.0) diff -= 360.0;
        guess += diff / 0.9856473;
        if (std::fabs(diff) < 1e-6) break;
    }
    return guess;
}

}  // namespace dc
