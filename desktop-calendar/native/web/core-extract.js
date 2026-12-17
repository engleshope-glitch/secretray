/* 자동 생성 — build/extract-core.py 가 일정수첩(native/assets/index.html)에서 떼어 낸 코드.
   손으로 고치지 말고 원본을 고친 뒤 스크립트를 다시 돌린다. */


/* ===== 음력·공휴일·24절기·주차 ===== */
/* ---------------- v1.15: 음력 · 공휴일 · 24절기 · 주차 ----------------
   desktop-calendar(DesktopCalendar.Core)의 LunarCalendar·KoreanHolidays·Astro 를
   같은 정의로 옮긴 것. 1950~2050년 날짜 판정에 충분한 정밀도(삭 시각 수 분, 황경 0.01°).
   · 음력 달은 그 달의 삭(새 달)이 드는 한국 표준시(KST) 날짜에 시작한다.
   · 동지가 든 달이 11월이고, 중기(황경 30° 배수)가 없는 달이 윤달이다.
   · 공휴일은 양력 고정 + 음력(설날·추석 연휴, 부처님오신날) + 대체공휴일 + 알려진 선거일. */
var S_LUNAR_MONTHS = {}, S_TERM_YEAR = {}, S_MAJOR_YEAR = {}, S_HOLIDAY_YEAR = {};

function sJdFromYmd(y, m, d){ return Date.UTC(y, m - 1, d) / 86400000 + 2440587.5; }
function sYmdFromUtcMs(ms){ var dt = new Date(ms); return { y: dt.getUTCFullYear(), m: dt.getUTCMonth() + 1, d: dt.getUTCDate() }; }
function sKstYmd(jdUt){ return sYmdFromUtcMs((jdUt - 2440587.5) * 86400000 + 9 * 3600000); }
function sYmdKey(o){ return o.y + '-' + sPad2(o.m) + '-' + sPad2(o.d); }
function sYmdAddDays(o, n){ return sYmdFromUtcMs(Date.UTC(o.y, o.m - 1, o.d + n)); }
function sYmdCmp(a, b){ return (a.y - b.y) || (a.m - b.m) || (a.d - b.d); }
function sYmdDow(o){ return new Date(Date.UTC(o.y, o.m - 1, o.d)).getUTCDay(); }
function sRad(d){ return d * Math.PI / 180; }
function sNorm360(d){ var v = d % 360; return v < 0 ? v + 360 : v; }
function sDeltaTSeconds(year){
  var t = year - 2000;
  return (t >= -5 && t <= 60) ? (62.92 + 0.32217 * t + 0.005589 * t * t) : (63.86 + 0.33 * t - 0.005 * t * t);
}
/* 태양의 겉보기 황경(도). jdTt 는 TT 기준 율리우스일 */
function sSunApparentLongitude(jdTt){
  var t = (jdTt - 2451545.0) / 36525.0;
  var l0 = 280.46646 + 36000.76983 * t + 0.0003032 * t * t;
  var m = 357.52911 + 35999.05029 * t - 0.0001537 * t * t;
  var c = (1.914602 - 0.004817 * t - 0.000014 * t * t) * Math.sin(sRad(m)) +
          (0.019993 - 0.000101 * t) * Math.sin(sRad(2 * m)) +
          0.000289 * Math.sin(sRad(3 * m));
  var omega = 125.04 - 1934.136 * t;
  return sNorm360(l0 + c - 0.00569 - 0.00478 * Math.sin(sRad(omega)));
}
/* k번째 삭(朔)의 시각(UT 율리우스일), k=0 은 2000-01-06 */
function sNewMoonJd(k){
  var t = k / 1236.85, t2 = t * t, t3 = t2 * t, t4 = t3 * t;
  var jde = 2451550.09766 + 29.530588861 * k + 0.00015437 * t2 - 0.000000150 * t3 + 0.00000000073 * t4;
  var e = 1 - 0.002516 * t - 0.0000074 * t2;
  var m = 2.5534 + 29.10535670 * k - 0.0000014 * t2 - 0.00000011 * t3;
  var mp = 201.5643 + 385.81693528 * k + 0.0107582 * t2 + 0.00001238 * t3 - 0.000000058 * t4;
  var f = 160.7108 + 390.67050284 * k - 0.0016118 * t2 - 0.00000227 * t3 + 0.000000011 * t4;
  var omega = 124.7746 - 1.56375588 * k + 0.0020672 * t2 + 0.00000215 * t3;
  jde += -0.40720 * Math.sin(sRad(mp))
       + 0.17241 * e * Math.sin(sRad(m))
       + 0.01608 * Math.sin(sRad(2 * mp))
       + 0.01039 * Math.sin(sRad(2 * f))
       + 0.00739 * e * Math.sin(sRad(mp - m))
       - 0.00514 * e * Math.sin(sRad(mp + m))
       + 0.00208 * e * e * Math.sin(sRad(2 * m))
       - 0.00111 * Math.sin(sRad(mp - 2 * f))
       - 0.00057 * Math.sin(sRad(mp + 2 * f))
       + 0.00056 * e * Math.sin(sRad(2 * mp + m))
       - 0.00042 * Math.sin(sRad(3 * mp))
       + 0.00042 * e * Math.sin(sRad(m + 2 * f))
       + 0.00038 * e * Math.sin(sRad(m - 2 * f))
       - 0.00024 * e * Math.sin(sRad(2 * mp - m))
       - 0.00017 * Math.sin(sRad(omega))
       - 0.00007 * Math.sin(sRad(mp + 2 * m))
       + 0.00004 * Math.sin(sRad(2 * mp - 2 * f))
       + 0.00004 * Math.sin(sRad(3 * m))
       + 0.00003 * Math.sin(sRad(mp + m - 2 * f))
       + 0.00003 * Math.sin(sRad(2 * mp + 2 * f))
       - 0.00003 * Math.sin(sRad(mp + m + 2 * f))
       + 0.00003 * Math.sin(sRad(mp - m + 2 * f))
       - 0.00002 * Math.sin(sRad(mp - m - 2 * f))
       - 0.00002 * Math.sin(sRad(3 * mp + m))
       + 0.00002 * Math.sin(sRad(4 * mp));
  var A = [299.77 + 0.107408 * k - 0.009173 * t2, 251.88 + 0.016321 * k, 251.83 + 26.651886 * k,
           349.42 + 36.412478 * k, 84.66 + 18.206239 * k, 141.74 + 53.303771 * k,
           207.14 + 2.453732 * k, 154.84 + 7.306860 * k, 34.52 + 27.261239 * k,
           207.19 + 0.121824 * k, 291.34 + 1.844379 * k, 161.72 + 24.198154 * k,
           239.56 + 25.513099 * k, 331.55 + 3.592518 * k];
  var C = [0.000325, 0.000165, 0.000164, 0.000126, 0.000110, 0.000062, 0.000060,
           0.000056, 0.000047, 0.000042, 0.000040, 0.000037, 0.000035, 0.000023];
  for (var i = 0; i < A.length; i++) jde += C[i] * Math.sin(sRad(A[i]));
  var year = 2000.0 + k * 0.08085;
  return jde - sDeltaTSeconds(year) / 86400.0;
}
/* 어떤 태양 황경에 도달하는 시각(UT 율리우스일) — 그 해 근처에서 찾는다 */
function sSolarLongitudeInstant(targetLon, year){
  var jd = sJdFromYmd(year, 1, 1);
  var guess = jd + sNorm360(targetLon - 280.0) / 360.0 * 365.2422;
  for (var i = 0; i < 12; i++){
    var lon = sSunApparentLongitude(guess);
    var diff = sNorm360(targetLon - lon);
    if (diff > 180) diff -= 360;
    guess += diff / 0.9856473;
    if (Math.abs(diff) < 1e-6) break;
  }
  return guess;
}
function sWinterSolstice(year){ return sKstYmd(sSolarLongitudeInstant(270, year)); }
function sNewMoonOnOrBefore(ymd){
  var jd = sJdFromYmd(ymd.y, ymd.m, ymd.d) - 0.375 + 1.0;
  var k = Math.round((jd - 2451550.09766) / 29.530588861);
  var best = -Infinity;
  for (var i = -2; i <= 2; i++){
    var nm = sNewMoonJd(k + i);
    if (nm <= jd && nm > best) best = nm;
  }
  if (best === -Infinity) best = sNewMoonJd(k - 2);
  return sKstYmd(best);
}
function sNextNewMoon(kst){
  var jd = sJdFromYmd(kst.y, kst.m, kst.d) - 0.375;
  var k = Math.round((jd - 2451550.09766) / 29.530588861);
  var best = Infinity;
  for (var i = -1; i <= 3; i++){
    var nm = sNewMoonJd(k + i);
    if (nm > jd + 1.0 && nm < best) best = nm;
  }
  return sKstYmd(best);
}
/* 24절기 — 태양 황경 15°마다. 입춘(315°)부터 */
var S_TERMS = [
  [315, '입춘'], [330, '우수'], [345, '경칩'], [0, '춘분'], [15, '청명'], [30, '곡우'],
  [45, '입하'], [60, '소만'], [75, '망종'], [90, '하지'], [105, '소서'], [120, '대서'],
  [135, '입추'], [150, '처서'], [165, '백로'], [180, '추분'], [195, '한로'], [210, '상강'],
  [225, '입동'], [240, '소설'], [255, '대설'], [270, '동지'], [285, '소한'], [300, '대한']
];
function sSolarTermMap(year, majorOnly){
  var cache = majorOnly ? S_MAJOR_YEAR : S_TERM_YEAR;
  if (cache[year]) return cache[year];
  var map = {};
  for (var i = 0; i < S_TERMS.length; i++){
    var lon = S_TERMS[i][0];
    if (majorOnly && Math.abs(lon % 30) > 0.001) continue;
    var ymd = sKstYmd(sSolarLongitudeInstant(lon, year));
    if (ymd.y !== year) continue;
    map[sYmdKey(ymd)] = S_TERMS[i][1];
  }
  cache[year] = map;
  return map;
}
function sSolarTermName(dateKey){
  if (!dateKey) return '';
  var y = parseInt(String(dateKey).slice(0, 4), 10);
  if (!y) return '';
  var map = sSolarTermMap(y, false);
  return map[dateKey] || '';
}
function sLunarMonths(lunarYear){
  if (S_LUNAR_MONTHS[lunarYear]) return S_LUNAR_MONTHS[lunarYear];
  var startPrev = sNewMoonOnOrBefore(sWinterSolstice(lunarYear - 1));
  var startThis = sNewMoonOnOrBefore(sWinterSolstice(lunarYear));
  var starts = [startPrev], cursor = startPrev, guard = 0;
  while (sYmdCmp(cursor, startThis) < 0 && guard++ < 20){
    cursor = sNextNewMoon(cursor);
    if (sYmdCmp(cursor, starts[starts.length - 1]) <= 0) break;
    starts.push(cursor);
  }
  var months = [], number = 11, leapUsed = false;
  for (var i = 0; i < starts.length - 1; i++){
    var start = starts[i], next = starts[i + 1];
    var hasMajor = false;
    for (var d = start; sYmdCmp(d, next) < 0; d = sYmdAddDays(d, 1)){
      if (sSolarTermMap(d.y, true)[sYmdKey(d)]){ hasMajor = true; break; }
    }
    var isLeap = false;
    if (i > 0 && !hasMajor && !leapUsed){ isLeap = true; leapUsed = true; }
    else if (i > 0){ number = number % 12 + 1; }
    months.push({ number: number, leap: isLeap, start: start, next: next });
  }
  S_LUNAR_MONTHS[lunarYear] = months;
  return months;
}
/* 음력 날짜 → 양력 {y,m,d} (없는 날이면 null) */
function sLunarToSolar(year, month, day, isLeap){
  if (month < 1 || month > 12 || day < 1 || day > 30) return null;
  var ys = [year - 1, year, year + 1];
  for (var i = 0; i < ys.length; i++){
    var y = ys[i], months;
    try { months = sLunarMonths(y); } catch (e) { continue; }
    for (var j = 0; j < months.length; j++){
      var mo = months[j];
      if (mo.number !== month || mo.leap !== !!isLeap) continue;
      var solar = sYmdAddDays(mo.start, day - 1);
      if (sYmdCmp(solar, mo.next) >= 0) return null;
      if (solar.y === year) return solar;
      if (y === year) return solar;
    }
  }
  return null;
}

/* 대한민국 공휴일 — 양력 고정 + 음력 + 대체공휴일 + 알려진 선거일 */
var S_ELECTION_DAYS = [
  ['2020-04-15', '국회의원 선거'], ['2022-03-09', '대통령 선거'], ['2022-06-01', '지방 선거'],
  ['2024-04-10', '국회의원 선거'], ['2025-06-03', '대통령 선거'], ['2026-06-03', '지방 선거'],
  ['2028-04-12', '국회의원 선거']
];
function sHolidayMap(year){
  if (S_HOLIDAY_YEAR[year]) return S_HOLIDAY_YEAR[year];
  var base = [], i;
  function add(k, name){ base.push({ key: k, name: name }); }
  function addLunar(month, day, name, before, after){
    var s = sLunarToSolar(year, month, day);
    if (!s) return;
    for (var o = before; o <= after; o++){
      var d = sYmdAddDays(s, o);
      base.push({ key: sYmdKey(d), name: o === 0 ? name : name + ' 연휴' });
    }
  }
  add(year + '-01-01', '신정');
  add(year + '-03-01', '삼일절');
  add(year + '-05-05', '어린이날');
  add(year + '-06-06', '현충일');
  add(year + '-08-15', '광복절');
  add(year + '-10-03', '개천절');
  add(year + '-10-09', '한글날');
  add(year + '-12-25', '기독탄신일');
  addLunar(1, 1, '설날', -1, 1);
  addLunar(8, 15, '추석', -1, 1);
  addLunar(4, 8, '부처님오신날', 0, 0);
  for (i = 0; i < S_ELECTION_DAYS.length; i++){
    if (S_ELECTION_DAYS[i][0].slice(0, 4) === String(year)) add(S_ELECTION_DAYS[i][0], S_ELECTION_DAYS[i][1]);
  }
  var map = {};
  var sorted = base.slice().sort(function(a, b){ return a.key < b.key ? -1 : (a.key > b.key ? 1 : 0); });
  for (i = 0; i < sorted.length; i++){
    if (!map[sorted[i].key]) map[sorted[i].key] = { name: sorted[i].name, sub: false };
  }
  function baseKeysSet(){ var o = {}; for (var j = 0; j < base.length; j++) o[base[j].key] = 1; return o; }
  function overlapsOther(key, family){
    for (var j = 0; j < base.length; j++){
      if (base[j].key === key && String(base[j].name).indexOf(family) !== 0) return true;
    }
    return false;
  }
  function nextFreeWeekday(ymd){
    var d = sYmdAddDays(ymd, 1), keys = baseKeysSet();
    for (var n = 0; n < 30; n++, d = sYmdAddDays(d, 1)){
      var dow = sYmdDow(d);
      if (dow === 0 || dow === 6) continue;
      var k = sYmdKey(d);
      if (map[k] || keys[k]) continue;
      return d;
    }
    return d;
  }
  function putSub(ymd, name){
    var k = sYmdKey(ymd);
    if (map[k]) return;
    map[k] = { name: name + ' 대체', sub: true };
  }
  /* 설날·추석 연휴: 일요일이 끼거나 다른 공휴일과 겹치면 연휴 뒤 첫 평일로 */
  if (year >= 2014){
    var fams = [['설날', 1, 1], ['추석', 8, 15]];
    for (i = 0; i < fams.length; i++){
      var solar = sLunarToSolar(year, fams[i][1], fams[i][2]);
      if (!solar) continue;
      var days = [sYmdAddDays(solar, -1), solar, sYmdAddDays(solar, 1)];
      var need = false, j;
      for (j = 0; j < days.length; j++){
        if (sYmdDow(days[j]) === 0 || overlapsOther(sYmdKey(days[j]), fams[i][0])){ need = true; break; }
      }
      if (!need) continue;
      putSub(nextFreeWeekday(days[2]), fams[i][0]);
    }
  }
  /* 단일 공휴일: 토·일요일이거나 같은 날 다른 공휴일이 있으면 그 뒤 첫 평일로 */
  var singles = [
    { key: year + '-03-01', name: '삼일절', from: 2021, ymd: { y: year, m: 3, d: 1 } },
    { key: year + '-05-05', name: '어린이날', from: 2014, ymd: { y: year, m: 5, d: 5 } },
    { key: year + '-08-15', name: '광복절', from: 2021, ymd: { y: year, m: 8, d: 15 } },
    { key: year + '-10-03', name: '개천절', from: 2021, ymd: { y: year, m: 10, d: 3 } },
    { key: year + '-10-09', name: '한글날', from: 2021, ymd: { y: year, m: 10, d: 9 } },
    { key: year + '-12-25', name: '기독탄신일', from: 2023, ymd: { y: year, m: 12, d: 25 } }
  ];
  if (year >= 2023){
    var buddha = sLunarToSolar(year, 4, 8);
    if (buddha) singles.push({ key: sYmdKey(buddha), name: '부처님오신날', from: 2023, ymd: buddha });
  }
  /* 같은 날짜에 두 공휴일이 겹치면(예: 2025-05-05) 한 번만 대체한다 */
  var groups = {}, order = [];
  for (i = 0; i < singles.length; i++){
    if (year < singles[i].from) continue;
    if (!groups[singles[i].key]){ groups[singles[i].key] = []; order.push(singles[i].key); }
    groups[singles[i].key].push(singles[i]);
  }
  order.sort();
  for (i = 0; i < order.length; i++){
    var g = groups[order[i]];
    var ymd = g[0].ymd, dow = sYmdDow(ymd);
    var conflict = false;
    for (var n = 0; n < g.length; n++){ if (overlapsOther(order[i], g[n].name)){ conflict = true; break; } }
    if (dow !== 0 && dow !== 6 && !conflict) continue;
    var names = [];
    for (n = 0; n < g.length; n++) names.push(g[n].name);
    putSub(nextFreeWeekday(ymd), names.join('·'));
  }
  S_HOLIDAY_YEAR[year] = map;
  return map;
}
/* 날짜 키 → 공휴일 이름('' 이면 공휴일 아님) */
function sHolidayName(dateKey){
  if (!dateKey) return '';
  var y = parseInt(String(dateKey).slice(0, 4), 10);
  if (!y || y < 1950 || y > 2050) return '';
  var map = sHolidayMap(y);
  return (map[dateKey] && map[dateKey].name) || '';
}
function sHolidayIsSubstitute(dateKey){
  var y = parseInt(String(dateKey || '').slice(0, 4), 10);
  if (!y) return false;
  var map = sHolidayMap(y);
  return !!(map[dateKey] && map[dateKey].sub);
}
/* 그 주 일~토 중 목요일이 속한 달 기준 몇 주차인지 — 그 달이 아니면 '' */
function sWeekOfMonthLabel(dateKey, monthKey){
  var d = sParseDateKey(dateKey);
  if (!d) return '';
  var sun = new Date(d.getFullYear(), d.getMonth(), d.getDate() - d.getDay());
  var thu = new Date(sun.getFullYear(), sun.getMonth(), sun.getDate() + 4);
  var mk = thu.getFullYear() + '-' + sPad2(thu.getMonth() + 1);
  if (monthKey && mk !== monthKey) return '';
  return (Math.floor((thu.getDate() - 1) / 7) + 1) + '주차';
}
/* 그 날 달력에 함께 적을 이름 — 공휴일이 먼저, 없으면 24절기 */
function sDayMark(dateKey, showHolidays, showTerms){
  var hol = showHolidays ? sHolidayName(dateKey) : '';
  if (hol) return { name: hol, kind: 'holiday', sub: sHolidayIsSubstitute(dateKey) };
  var term = showTerms ? sSolarTermName(dateKey) : '';
  if (term) return { name: term, kind: 'term', sub: false };
  return null;
}


/* ===== 날짜 도우미 ===== */
/* ------------------------------ 날짜 ------------------------------ */
function sPad2(n){ return n < 10 ? '0' + n : '' + n; }

function sDateKey(d){
  if (!d || typeof d.getFullYear !== 'function') return '';
  return d.getFullYear() + '-' + sPad2(d.getMonth() + 1) + '-' + sPad2(d.getDate());
}

function sParseDateKey(s){
  if (typeof s !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(s)) return null;
  var p = s.split('-');
  var y = parseInt(p[0], 10), m = parseInt(p[1], 10), day = parseInt(p[2], 10);
  var dt = new Date(y, m - 1, day);
  if (dt.getFullYear() !== y || dt.getMonth() !== m - 1 || dt.getDate() !== day) return null;
  return dt;
}

function sDayDiff(fromKey, toKey){
  var a = sParseDateKey(fromKey), b = sParseDateKey(toKey);
  if (!a || !b) return null;
  var A = Date.UTC(a.getFullYear(), a.getMonth(), a.getDate());
  var B = Date.UTC(b.getFullYear(), b.getMonth(), b.getDate());
  return Math.round((B - A) / 86400000);
}

function sDday(dateKey, todayKey){
  var diff = sDayDiff(todayKey, dateKey);
  if (diff === null) return { days: null, label: '', tone: 'none' };
  var label = diff === 0 ? 'D-DAY' : (diff > 0 ? 'D-' + diff : 'D+' + (-diff));
  var tone = diff === 0 ? 'today' : (diff > 0 ? (diff <= 7 ? 'soon' : 'far') : 'past');
  return { days: diff, label: label, tone: tone };
}

function sWeekdayKo(d){ return ['일', '월', '화', '수', '목', '금', '토'][d.getDay()]; }

function sFormatDateKo(d){
  if (!d) return '';
  return d.getFullYear() + '년 ' + (d.getMonth() + 1) + '월 ' + d.getDate() + '일 ' + sWeekdayKo(d) + '요일';
}

function sFormatShortDay(dateKey){
  var d = sParseDateKey(dateKey);
  if (!d) return dateKey || '';
  return (d.getMonth() + 1) + '.' + sPad2(d.getDate()) + ' (' + sWeekdayKo(d) + ')';
}

function sFormatTime(hhmm){
  if (typeof hhmm !== 'string' || !/^\d{2}:\d{2}$/.test(hhmm)) return '';
  var h = parseInt(hhmm.slice(0, 2), 10), m = hhmm.slice(3);
  var ap = h < 12 ? '오전' : '오후';
  var h12 = h % 12;
  if (h12 === 0) h12 = 12;
  return ap + ' ' + h12 + ':' + m;
}

function sGreeting(hour){
  if (hour < 5) return '늦은 시간이네요';
  if (hour < 11) return '좋은 아침입니다';
  if (hour < 17) return '좋은 오후입니다';
  if (hour < 22) return '좋은 저녁입니다';
  return '하루 마무리 어떠세요';
}

/* 달력용 */
function sMonthKey(d){
  if (!d || typeof d.getFullYear !== 'function') return '';
  return d.getFullYear() + '-' + sPad2(d.getMonth() + 1);
}

function sMonthLabel(monthKey){
  var d = sParseDateKey(monthKey + '-01');
  if (!d) return monthKey || '';
  return d.getFullYear() + '년 ' + (d.getMonth() + 1) + '월';
}

/* 일요일 시작 6주(42칸) 달력 칸 */
function sCalendarCells(monthKey){
  var d = sParseDateKey(monthKey + '-01');
  if (!d) return [];
  var y = d.getFullYear(), m = d.getMonth();
  var start = new Date(y, m, 1 - new Date(y, m, 1).getDay());
  var cells = [];
  for (var i = 0; i < 42; i++){
    var cur = new Date(start.getFullYear(), start.getMonth(), start.getDate() + i);
    cells.push({
      key: sDateKey(cur),
      day: cur.getDate(),
      month: cur.getMonth(),
      sun: cur.getDay() === 0,
      sat: cur.getDay() === 6,
      out: cur.getMonth() !== m
    });
  }
  return cells;
}


/* ===== 문자열 도우미 ===== */
/* ------------------------------ 문자열 ------------------------------ */
function sNowIso(){ return new Date().toISOString(); }

function sIsoOr(v, fallback){
  if (typeof v === 'string' && v){
    var t = Date.parse(v);
    if (!isNaN(t)) return new Date(t).toISOString();
  }
  return fallback;
}

var sUidSeq = 0;
function sUid(prefix){
  sUidSeq += 1;
  return (prefix || 'id') + '_' + Date.now().toString(36) + sUidSeq.toString(36) + Math.random().toString(36).slice(2, 5);
}

function sClean(v, max){
  var s = (v === null || v === undefined) ? '' : String(v);
  s = s.replace(/\r\n?/g, '\n').replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]/g, '').replace(/[ \t]+$/gm, '').trim();
  if (max && s.length > max) s = s.slice(0, max);
  return s;
}

function sEsc(v){
  return String(v === null || v === undefined ? '' : v)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function sIsHttpUrl(u){
  return typeof u === 'string' && /^https?:\/\/[^\s"'<>]+$/i.test(u);
}

/* 앱 딥링크: 피클 앱을 여는 pickle:// 만 허용한다.
   허용 목록(http·https·pickle) 방식이라 javascript:, data:, vbscript:, file:, intent: 등은 모두 막힌다. */
function sIsAppUrl(u){
  return typeof u === 'string' && /^pickle:\/\/[^\s"'<>]*$/i.test(u);
}
function sIsSafeUrl(u){ return sIsHttpUrl(u) || sIsAppUrl(u); }
function sUrlKind(u){ return sIsAppUrl(u) ? 'app' : (sIsHttpUrl(u) ? 'web' : ''); }
function sUrlLabel(u){ return sIsAppUrl(u) ? '피클 앱' : sHost(u); }

function sHost(u){
  var m = /^https?:\/\/([^\/?#]+)/i.exec(u || '');
  if (!m) return '';
  return m[1].replace(/^www\./i, '');
}


/* ===== 분류 정규화 ===== */
/* ------------------------------ 정규화 ------------------------------ */
function sNormalizeTheme(t){ return (t === 'light' || t === 'dark') ? t : 'auto'; }
function sNormalizeUrl(u){ u = sClean(u, 300); return sIsHttpUrl(u) ? u : ''; }
function sNormalizeAIUrl(u){ u = sClean(u, 300); return sIsSafeUrl(u) ? u : ''; }
function sNormalizeColor(c){ return SECRETARY.AI_COLORS.indexOf(c) >= 0 ? c : ''; }

/* 일정 분류: 업무(work) / 개인(personal) / 기념일(anniversary) — v1.9 에서 기념일을 더했다.
   예전에 저장된 일정에는 이 값이 없으므로 업무로 본다(할 일과 같은 규칙).
   kind 는 events 배열 안의 필드라서 Supabase secretary_state 의 컬럼 구조(data jsonb)에는
   아무 영향이 없다 — 새 컬럼을 만들지 않고 저장·동기화된다. */
var SECRETARY_EVENT_KINDS = ['work', 'personal', 'anniversary'];
/* 일정 kind — 업무/개인/기념일 외에 일정관리 v1.1.6 이 만든 맞춤 분류(`cat_...`)도 그대로 살린다.
   v1.13 까지는 모르는 값을 `work` 로 덮어 다른 앱의 분류가 사라졌다. */
function sNormalizeEventKind(k){ return sCleanKindId(k) || 'work'; }


/* ===== 일정 맞춤 분류(eventCategories) ===== */
/* ------------------------------ v1.14: 일정 맞춤 분류(eventCategories) ------------------------------
   일정관리 v1.1.6 이 `data.eventCategories` 에 적는 목록을 **읽고 보존만** 한다(웹은 일정 분류를 만들지 않는다).
   할 일 분류(todoCategories)와 같은 모양으로 읽되, 모르는 색·긴 이름도 지우지 않는다.

   [{"id":"work","name":"업무","emoji":"","color":"green","createdAt":"..."}, ...]

   - 기본 세 분류(업무·개인·기념일)는 목록에 없어도 늘 쓸 수 있고, 웹에서는 지금까지의 색으로 보여 준다.
   - 맞춤 분류의 색은 아는 이름(green/blue/violet/amber/rose/teal)만 칠하고 모르면 기본 배지로 보인다.
   - 일정의 kind 가 목록에 없으면 이름을 `기타` 로 안전하게 보여 준다(업무로 덮지 않는다). */
var EVENT_CATEGORY_DEFAULTS = [
  { id: 'work', name: '업무' },
  { id: 'personal', name: '개인' },
  { id: 'anniversary', name: '기념일' }
];
function sIsBuiltInEventKind(id){ return id === 'work' || id === 'personal' || id === 'anniversary'; }
function sEventDefaultOf(id){
  for (var i = 0; i < EVENT_CATEGORY_DEFAULTS.length; i++) if (EVENT_CATEGORY_DEFAULTS[i].id === id) return EVENT_CATEGORY_DEFAULTS[i];
  return null;
}
function sNormalizeEventCategoryColor(c){
  if (typeof c !== 'string') return '';
  var v = c.trim().toLowerCase();
  return /^[a-z0-9_-]{1,20}$/.test(v) ? v : '';
}
function sNormalizeEventCategory(o){
  if (!o || typeof o !== 'object' || Array.isArray(o)) return null;
  var id = sCleanKindId(o.id);
  if (!id) return null;
  var builtIn = sEventDefaultOf(id);
  var name = sClean(o.name, 40).replace(/\n+/g, ' ').trim() || (builtIn ? builtIn.name : '');
  if (!name) return null;
  var emoji = (o.emoji === undefined || o.emoji === null) ? '' : sCleanEmoji(o.emoji);
  return { id: id, name: name, emoji: emoji, color: sNormalizeEventCategoryColor(o.color), createdAt: sIsoOr(o.createdAt, '') };
}
/* 목록 정리 — id 중복은 앞의 것. 개수는 제한하지 않는다(앱이 적은 것을 지우지 않는다). */
function sNormalizeEventCategories(list){
  var out = [], seen = {};
  if (!Array.isArray(list)) return out;
  for (var i = 0; i < list.length && out.length < 60; i++){
    var c = sNormalizeEventCategory(list[i]);
    if (!c || seen[c.id]) continue;
    seen[c.id] = 1;
    out.push(c);
  }
  return out;
}
function sEventCategoriesStored(data){
  if (!data || !Array.isArray(data.eventCategories)) return null;
  return sNormalizeEventCategories(data.eventCategories);
}
/* 화면에 쓸 목록 — 기본 세 분류를 앞에 두고, 저장된 맞춤 분류를 뒤에.
   기본 분류의 이름·이모지도 앱이 바꿨으면 그 이름을 따른다(색은 웹의 기본 색 유지). */
function sEventCategories(data){
  var stored = sEventCategoriesStored(data) || [];
  var byId = {}, seen = {}, out = [], i;
  for (i = 0; i < stored.length; i++) byId[stored[i].id] = stored[i];
  for (i = 0; i < EVENT_CATEGORY_DEFAULTS.length; i++){
    var d = EVENT_CATEGORY_DEFAULTS[i];
    var s = byId[d.id];
    out.push(s
      ? { id: d.id, name: s.name, emoji: s.emoji, color: s.color, createdAt: s.createdAt }
      : { id: d.id, name: d.name, emoji: '', color: '', createdAt: '' });
    seen[d.id] = 1;
  }
  for (i = 0; i < stored.length; i++){
    var c = stored[i];
    if (seen[c.id]) continue;
    seen[c.id] = 1;
    out.push(c);
  }
  return out;
}
function sEventCategoryOf(data, id){
  var list = sEventCategories(data);
  for (var i = 0; i < list.length; i++) if (list[i].id === id) return list[i];
  return null;
}
function sEventKindLabel(k, data){
  var v = sNormalizeEventKind(k);
  var cat = sEventCategoryOf(data, v);
  if (cat) return cat.name;
  var def = sEventDefaultOf(v);
  return def ? def.name : '기타';
}
/* 행 배지·달력 칩에 붙는 CSS 클래스 — 맞춤 분류는 고른 색으로 칠하고, 모르는 색은 기본 배지 */
var EVENT_CATEGORY_COLOR_CLASSES = ['green', 'blue', 'violet', 'amber', 'rose', 'teal'];
function sEventKindClass(k, data){
  var v = sNormalizeEventKind(k);
  if (v === 'personal') return 'k-personal';
  if (v === 'anniversary') return 'k-anniv';
  if (v === 'work') return 'k-work';
  var cat = sEventCategoryOf(data, v);
  if (cat && EVENT_CATEGORY_COLOR_CLASSES.indexOf(cat.color) >= 0) return 'k-custom c-' + cat.color;
  return 'k-custom';
}
/* 같은 날 여러 일정을 놓을 때의 순서: 업무 → 개인 → 기념일 → 맞춤 분류 */
function sEventKindRank(k){
  var v = sNormalizeEventKind(k);
  return v === 'work' ? 0 : (v === 'personal' ? 1 : (v === 'anniversary' ? 2 : 3));
}
function sNormalizeEventFilter(f){ return (f === 'work' || f === 'personal' || f === 'anniversary') ? f : 'all'; }

/* ===== 분류 id ===== */
/* ------------------------------ v1.14: 분류 id ------------------------------
   할 일·메모의 분류 id 는 `work`(업무)·`personal`(개인) 과 사용자가 만든
   `cat_...`(할 일)·`k_...`(메모) 다. v1.13 까지는 업무/개인만 알아 모르는 값을 `work` 로
   덮었지만, v1.14 부터는 다른 앱(할일관리 v1.0.5·메모관리 v1.0.7)이 적어 둔 분류 id 를
   그대로 살린다(비었거나 형식이 틀릴 때만 업무). */
function sCleanKindId(raw){
  var v = (typeof raw === 'string') ? raw.trim() : '';
  if (!v || v.length > 40) return '';
  if (!/^[A-Za-z0-9_-]+$/.test(v)) return '';
  return v.toLowerCase();
}
/* 할 일 분류(기념일은 일정 분류라 할 일에는 없다) */
function sNormalizeTodoKind(k){ return sCleanKindId(k) || 'work'; }


/* ===== 반복 일정(RRULE) ===== */
/* ---------- v1.12: 직접 만든 반복 일정 (Google Calendar RRULE 호환) ----------
   rrule 이 있는 일정이 시리즈의 머리(대표)다. 화면에 그리는 회차는 localSeries 로 표시해
   구글에 따로 올리지 않고, 머리만 recurrence 와 함께 POST/PATCH 한다. */
var SECRETARY_REPEAT = { MAX: 180, HORIZON_DAYS: 730 };

var S_DAY_CODES = ['SU', 'MO', 'TU', 'WE', 'TH', 'FR', 'SA'];
var S_DAY_KO = ['일', '월', '화', '수', '목', '금', '토'];
var S_REPEAT_FREQ = { daily: 'DAILY', weekly: 'WEEKLY', biweekly: 'WEEKLY', monthly: 'MONTHLY', yearly: 'YEARLY' };
var S_FREQ_REPEAT = { DAILY: 'daily', WEEKLY: 'weekly', MONTHLY: 'monthly', YEARLY: 'yearly' };
var S_REPEAT_LABEL = { none: '반복 안 함', daily: '매일', weekly: '매주', biweekly: '격주 (2주마다)', monthly: '매월', yearly: '매년' };

/* 저장·전송에 쓸 수 있는 RRULE 만 통과시킨다('RRULE:' 접두사는 떼고 보관) */
function sCleanRrule(v){
  var s = sClean(v, 300).replace(/^RRULE:/i, '').replace(/\s+/g, '');
  if (!s) return '';
  if (!/^FREQ=(DAILY|WEEKLY|MONTHLY|YEARLY)(;[A-Z]+=[^;]+)*$/.test(s)) return '';
  return s;
}

/* 시리즈 키 — rrule 이 있는 머리는 자기 id, 회차는 구글 recurringEventId/로컬 머리 id */
function sSeriesKeyOf(e){
  if (!e) return '';
  if (e.rrule) return String(e.id || '');
  return sEventRecurringId(e);
}

function sSeriesMembers(data, key){
  var k = String(key || ''), out = [], list = sList(data, 'events');
  if (!k) return out;
  for (var i = 0; i < list.length; i++){
    if (sSeriesKeyOf(list[i]) === k) out.push(list[i]);
  }
  return sSortEvents(out);
}

function sSeriesMasterOf(data, key){
  var e = sFind(data, 'events', String(key || ''));
  return (e && e.rrule) ? e : null;
}

/* RRULE 문자열 → 화면 설정 */
function sRruleParse(str){
  var out = { mode: 'none', interval: 1, byday: [], until: '', count: 0 };
  var s = sCleanRrule(str);
  if (!s) return out;
  var map = {}, parts = s.split(';');
  for (var i = 0; i < parts.length; i++){
    var eq = parts[i].indexOf('=');
    if (eq > 0) map[parts[i].slice(0, eq)] = parts[i].slice(eq + 1);
  }
  var freq = map.FREQ || '';
  var interval = parseInt(map.INTERVAL || '1', 10) || 1;
  out.interval = interval;
  out.mode = (freq === 'WEEKLY' && interval === 2) ? 'biweekly' : (S_FREQ_REPEAT[freq] || 'none');
  if (map.BYDAY){
    var ds = map.BYDAY.split(',');
    for (var j = 0; j < ds.length; j++){
      var idx = S_DAY_CODES.indexOf(String(ds[j]).toUpperCase());
      if (idx >= 0 && out.byday.indexOf(idx) < 0) out.byday.push(idx);
    }
  }
  if (map.UNTIL && /^\d{8}/.test(map.UNTIL)){
    out.until = map.UNTIL.slice(0, 4) + '-' + map.UNTIL.slice(4, 6) + '-' + map.UNTIL.slice(6, 8);
  }
  var n = parseInt(map.COUNT || '0', 10);
  if (n > 0) out.count = n;
  return out;
}

/* 종료 날짜를 그날 23:59:59(UTC)로 — 시간 일정은 UNTIL 이 UTC 일시여야 한다 */
function sRruleUntilUtc(dateKey){
  var d = sParseDateKey(dateKey);
  if (!d) return '';
  var end = new Date(d.getFullYear(), d.getMonth(), d.getDate(), 23, 59, 59, 0);
  return end.toISOString().replace(/[-:]/g, '').replace(/\.\d{3}Z$/, 'Z');
}

/* 반복 설정 → RRULE (시간 일정은 UNTIL 을 UTC 일시로, 종일 일정은 날짜로) */
function sRruleBuild(mode, opts, startKey, time){
  var freq = S_REPEAT_FREQ[mode];
  var d = sParseDateKey(startKey);
  if (!freq || !d) return '';
  var o = opts || {};
  var parts = ['FREQ=' + freq];
  if (mode === 'biweekly') parts.push('INTERVAL=2');
  if (freq === 'WEEKLY'){
    var days = (o.weekdays && o.weekdays.length) ? o.weekdays.slice() : [d.getDay()];
    days.sort(function(a, b){ return a - b; });
    var codes = [];
    for (var i = 0; i < days.length; i++) codes.push(S_DAY_CODES[days[i]]);
    parts.push('BYDAY=' + codes.join(','));
  }
  if (freq === 'MONTHLY') parts.push('BYMONTHDAY=' + d.getDate());
  if (o.endMode === 'count'){
    var n = Math.floor(Number(o.count));
    if (n >= 2) parts.push('COUNT=' + Math.min(n, 200));
  } else if (o.endMode === 'until' && sParseDateKey(o.until)){
    parts.push('UNTIL=' + (sIsTime(time) ? sRruleUntilUtc(o.until) : o.until.replace(/-/g, '')));
  }
  return parts.join(';');
}

/* 구글 기본 WKST(월요일) 기준 주 시작 — 격주 계산이 구글과 같아지도록 */
function sWeekStartKey(key){
  var d = sParseDateKey(key);
  if (!d) return '';
  var back = (d.getDay() + 6) % 7;   /* 월=0 */
  return sDateKey(new Date(d.getFullYear(), d.getMonth(), d.getDate() - back));
}

/* RRULE 회차 날짜 목록 — 시작일 포함. COUNT·UNTIL 을 지키고 최대 maxN 개. */
function sRruleDates(startKey, parsed, toKey, maxN){
  var start = sParseDateKey(startKey);
  if (!start || !parsed || parsed.mode === 'none') return [];
  var limit = sParseDateKey(toKey) || new Date(start.getFullYear() + 2, start.getMonth(), start.getDate());
  var cap = Math.min(Math.max(1, maxN || SECRETARY_REPEAT.MAX), 400);
  var countEnd = parsed.count > 0 ? parsed.count : 0;
  var until = sParseDateKey(parsed.until);
  var out = [];
  function stop(){ return (countEnd && out.length >= countEnd) || out.length >= cap; }
  var i, d;
  if (parsed.mode === 'daily'){
    var stepD = Math.max(1, parsed.interval);
    for (i = 0; !stop(); i++){
      d = new Date(start.getFullYear(), start.getMonth(), start.getDate() + i * stepD);
      if (d > limit) break;
      if (until && d > until) break;
      out.push(sDateKey(d));
    }
    return out;
  }
  if (parsed.mode === 'weekly' || parsed.mode === 'biweekly'){
    var days = (parsed.byday && parsed.byday.length) ? parsed.byday : [start.getDay()];
    var interval = parsed.mode === 'biweekly' ? 2 : Math.max(1, parsed.interval);
    var firstWeek = sWeekStartKey(startKey);
    for (i = 0; !stop(); i++){
      d = new Date(start.getFullYear(), start.getMonth(), start.getDate() + i);
      if (d > limit) break;
      if (until && d > until) break;
      var week = Math.round((sDayDiff(firstWeek, sWeekStartKey(sDateKey(d))) || 0) / 7);
      if (week % interval !== 0) continue;
      if (days.indexOf(d.getDay()) < 0) continue;
      out.push(sDateKey(d));
    }
    return out;
  }
  if (parsed.mode === 'monthly' || parsed.mode === 'yearly'){
    var stepM = Math.max(1, parsed.interval);
    for (i = 0; !stop(); i++){
      var addM = parsed.mode === 'monthly' ? i * stepM : i * 12 * stepM;
      d = new Date(start.getFullYear(), start.getMonth() + addM, start.getDate());
      if (d.getDate() !== start.getDate()) continue;   /* 31일·윤년 2/29 처럼 없는 날은 건너뛴다 */
      if (d > limit) break;
      if (until && d > until) break;
      out.push(sDateKey(d));
    }
    return out;
  }
  return out;
}

/* 배지에 쓸 짧은 주기 설명 — 우리가 만든 시리즈는 RRULE 에서 바로 읽는다 */
function sRruleSummary(rrule, startKey){
  var p = sRruleParse(rrule);
  if (p.mode === 'none') return '';
  var dayTxt = '';
  if (p.byday && p.byday.length){
    var names = [];
    for (var i = 0; i < p.byday.length; i++) names.push(S_DAY_KO[p.byday[i]]);
    dayTxt = ' ' + names.join('·');
  }
  var d = sParseDateKey(startKey);
  if (p.mode === 'daily') return '매일';
  if (p.mode === 'weekly') return '매주' + dayTxt;
  if (p.mode === 'biweekly') return '격주' + dayTxt;
  if (p.mode === 'monthly') return d ? ('매월 ' + d.getDate() + '일') : '매월';
  if (p.mode === 'yearly') return d ? ('매년 ' + (d.getMonth() + 1) + '월 ' + d.getDate() + '일') : '매년';
  return '';
}


/* ===== 이모지 ===== */
function sCleanEmoji(raw){
  var s = (raw === null || raw === undefined) ? '' : String(raw).replace(/[\n\r\t]/g, '').trim();
  return s.length > 8 ? s.slice(0, 8) : s;
}