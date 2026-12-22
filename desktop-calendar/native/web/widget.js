/* =============================================================================
   DesktopCalendar v1.0.6 — 초경량 달력·일정 위젯 (웹 화면)

   남긴 것  : 월간 달력(공휴일·대체공휴일·24절기·주차·다일 막대·완료 취소선)
              고른 날 일정 확인·빠른 추가/수정/완료/삭제
              분류 필터(전체·업무·개인·기념일 + 맞춤 분류 eventCategories)
              Supabase 로그인 + secretary_state 양방향 동기화(events 영역만 병합)
   뺀 것    : 할 일 · 메모 · AI 비서 · 바로가기 탭, 사이드/하단 메뉴, 홈 타일 …
   ============================================================================= */
(function () {
  'use strict';

  var VERSION = '1.0.10';
  var DOCKEY = 'jinhyun.secretary.v1';          /* 일정수첩·일정관리와 같은 저장 문서 */
  var DEVKEY = 'jinhyun.secretary.device.v1';   /* 기기별 표시 설정(일정수첩과 같은 키) */
  var AUTHKEY = 'jinhyun.secretary.auth.v1';    /* 로그인 세션(일정수첩과 같은 키) */
  var PREFKEY = 'dc.widget.v1';                 /* 위젯 전용(투명도·글자 크기·테마·필터) */

  var SYNC = {
    URL: 'https://zzrgjdzybrjemkorrlmj.supabase.co',
    KEY: 'sb_publishable_1O-0pNy8_vOFMr51HHgxxg_qkt8d4wm',
    TABLE: 'secretary_state',
    PULL_MS: 15000,
    PUSH_DELAY: 800
  };

  var OP_STEPS = [100, 80, 60, 40, 20, 0];   /* 배경 불투명도 — 0 = 배경 완전 투명(글씨만) */
  var MODE_STEPS = [{ v: 0, t: '바탕화면 고정' }, { v: 1, t: '항상 위' }, { v: 2, t: '일반 창' }];
  var MODE_NOTES = {
    0: '바탕화면 아이콘 아래에 깔립니다. 다른 창에 가려지지 않고, 아이콘은 달력 위에서 그대로 클릭·드래그됩니다. 이 모드에서 달력 자체는 마우스로 눌리지 않습니다(보기 전용) — 조작은 트레이 아이콘 메뉴로 합니다.',
    1: '다른 창보다 위에 떠 있어 바로 조작할 수 있습니다.',
    2: '다른 창을 누르면 달력이 그 뒤로 가립니다.'
  };
  var ZOOM_STEPS = [{ v: 85, t: '작게' }, { v: 100, t: '보통' }, { v: 115, t: '크게' }, { v: 130, t: '아주 크게' }];
  var ANNIV_STEPS = [{ v: 'default', t: '기본' }, { v: 'always', t: '항상' }, { v: 'only', t: '기념일만' }];
  var THEME_STEPS = [{ v: 'auto', t: '자동' }, { v: 'light', t: '라이트' }, { v: 'dark', t: '다크' }];

  var doc = null;       /* 저장 문서(일정수첩과 같은 모양) */
  var dev = null;       /* 기기별 표시 설정 */
  var prefs = null;     /* 위젯 설정 */
  var host = { mode: 1, transparent: 1, click: 0, frame: 0 };   /* 창(호스트)이 알려 준 상태 */
  var view = { month: '', sel: '' };
  var dirty = false, syncing = false, syncState = 'local', lastSyncAt = '', syncErr = '', lastRemoteUpdatedAt = '';
  var pullTimer = null, pushTimer = null;
  var editing = null, editingOcc = '', delArmed = false;
  var importantOn = false, doneOn = false;

  function $(id) { return document.getElementById(id); }
  function post(m) { try { if (window.chrome && chrome.webview) chrome.webview.postMessage(m); } catch (e) {} }
  function readJSON(k) { try { var r = localStorage.getItem(k); return r ? JSON.parse(r) : null; } catch (e) { return null; } }
  function writeJSON(k, v) { try { localStorage.setItem(k, JSON.stringify(v)); return true; } catch (e) { return false; } }
  function dropKey(k) { try { localStorage.removeItem(k); } catch (e) {} }
  function addDays(key, n) {
    var d = sParseDateKey(key);
    if (!d) return key;
    return sDateKey(new Date(d.getFullYear(), d.getMonth(), d.getDate() + n));
  }
  function todayKey() { return sDateKey(new Date()); }
  function clamp(v, lo, hi) { return v < lo ? lo : (v > hi ? hi : v); }

  /* ======================================================================
     v1.0.5: 일정관리 APK v1.2.0 · 일정수첩 웹앱 v1.18 과 **같은** 색·막대 규칙
       · 색 이름 여섯 가지(blue·green·rose·violet·amber·teal)의 순서·값·라이트/다크 짝
       · 기본값 업무=blue · 개인=green · 기념일=rose, 맞춤 분류는 저장된 color
       · 2일 이상(다일)·1일 종일(시간 없음) → 둥근 색 막대(Pill)
       · 1일 정확한 시간 지정 → 배경 없이 앞 세로 막대(|) + 제목
       · 막대 바탕색은 흰 글자 대비 4.5:1 이 되도록 어둡게 보정(sPillFill)
     값은 deliverables/secretray-v118/index.html 과 deliverables/calendar-app
     (core/CategoryColor.kt · core/BarStyle.kt · ui/theme/Theme.kt)에서 그대로 옮겼다.
     ====================================================================== */
  var EVENT_CATEGORY_PALETTE = ['blue', 'green', 'rose', 'violet', 'amber', 'teal'];
  var EVENT_CATEGORY_DEFAULT_COLOR = { work: 'blue', personal: 'green', anniversary: 'rose' };
  var EVENT_CATEGORY_TONES = {
    light: {
      blue:   { fg: '#2E4BD8', soft: '#E1E6FF', bar: '#2E4BD8' },
      green:  { fg: '#0E7B55', soft: '#DDF3E9', bar: '#0E7B55' },
      rose:   { fg: '#B3375A', soft: '#FBE1E8', bar: '#B3375A' },
      violet: { fg: '#5B3FD6', soft: '#EAE4FF', bar: '#5B3FD6' },
      amber:  { fg: '#8A5200', soft: '#FBEFD9', bar: '#8A5200' },
      teal:   { fg: '#00676E', soft: '#D9F2F3', bar: '#00676E' }
    },
    dark: {
      blue:   { fg: '#A9BAFF', soft: '#26346F', bar: '#22347A' },
      green:  { fg: '#7FD6B4', soft: '#184434', bar: '#14503E' },
      rose:   { fg: '#FFA3B8', soft: '#54202E', bar: '#6B2138' },
      violet: { fg: '#C4B0FF', soft: '#322A5C', bar: '#3B2B87' },
      amber:  { fg: '#F2B45A', soft: '#4A3210', bar: '#5C3A08' },
      teal:   { fg: '#6FD8DE', soft: '#123C40', bar: '#0C4247' }
    }
  };
  var PILL_TEXT = '#FFFFFF';
  var PILL_MAX_LUMINANCE = 0.175;   /* 1.05 / (L + 0.05) = 4.5 → L ≈ 0.183 (앱은 여유를 두어 0.175) */
  function sChannelLinear(c) { c = c / 255; return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 3); }
  function sHexLuminance(hex) {
    var v = String(hex || '').replace('#', '');
    if (v.length !== 6) return 1;
    return 0.2126 * sChannelLinear(parseInt(v.slice(0, 2), 16)) +
      0.7152 * sChannelLinear(parseInt(v.slice(2, 4), 16)) +
      0.0722 * sChannelLinear(parseInt(v.slice(4, 6), 16));
  }
  /* 분류 막대 색 → 흰 글자 대비 4.5:1 이상이 되는 바탕색 (색조 유지, 채널을 같은 비율로 곱함) */
  function sPillFill(hex) {
    var v = String(hex || '').replace('#', '').toUpperCase();
    if (v.length !== 6 || !/^[0-9A-F]{6}$/.test(v)) return '#2E4BD8';
    if (sHexLuminance(v) <= PILL_MAX_LUMINANCE) return '#' + v;
    var r0 = parseInt(v.slice(0, 2), 16), g0 = parseInt(v.slice(2, 4), 16), b0 = parseInt(v.slice(4, 6), 16);
    var factor = 1, out = '#' + v;
    for (var i = 0; i < 32; i++) {
      factor *= 0.94;
      var r = Math.round(r0 * factor), g = Math.round(g0 * factor), b = Math.round(b0 * factor);
      out = '#' + ('0' + r.toString(16)).slice(-2) + ('0' + g.toString(16)).slice(-2) + ('0' + b.toString(16)).slice(-2);
      if (sHexLuminance(out) <= PILL_MAX_LUMINANCE) return out.toUpperCase();
    }
    return out.toUpperCase();
  }
  /* 분류 id → 색 이름. 저장된 색이 아는 이름이면 그 색, 아니면 앱과 같은 기본값. */
  function sEventCategoryColor(k) {
    var v = sNormalizeEventKind(k);
    var cat = sEventCategoryOf(doc, v);
    var name = cat ? sNormalizeEventCategoryColor(cat.color) : '';
    if (EVENT_CATEGORY_PALETTE.indexOf(name) >= 0) return name;
    if (EVENT_CATEGORY_DEFAULT_COLOR[v]) return EVENT_CATEGORY_DEFAULT_COLOR[v];
    var h = 0;
    for (var i = 0; i < v.length; i++) { h = (h * 31 + v.charCodeAt(i)) & 0x7FFFFFFF; }
    return EVENT_CATEGORY_PALETTE[h % EVENT_CATEGORY_PALETTE.length];
  }
  /* 분류 색의 테마별 값 — 달력 칩이 인라인 CSS 변수로 받아 쓴다(테마를 바꿔도 다시 그리지 않아도 된다) */
  function sCategoryCss(k) {
    var name = sEventCategoryColor(k);
    var l = EVENT_CATEGORY_TONES.light[name], d = EVENT_CATEGORY_TONES.dark[name];
    return '--cat:' + l.fg + ';--cat-soft:' + l.soft + ';--cat-d:' + d.fg + ';--cat-soft-d:' + d.soft +
      ';--bar:' + l.bar + ';--bar-d:' + d.bar +
      ';--barfill:' + sPillFill(l.bar) + ';--barfill-d:' + sPillFill(d.bar);
  }
  function sTone(k, dark) {
    var name = sEventCategoryColor(k);
    return (dark ? EVENT_CATEGORY_TONES.dark : EVENT_CATEGORY_TONES.light)[name];
  }
  /* 일정이 둥근 색 막대(Pill)로 그려지는가 — 앱 BarStyle.isPill 과 같은 규칙.
     ① 2일 이상(다일) 일정(시간 유무 무관) ② 1일 종일·시간 미지정 → 막대
     ③ 1일 정확한 시간 지정 → `|` + 제목 */
  function sIsPillEvent(ev, spanDays) {
    return (spanDays || 1) > 1 || !sIsTime(ev && ev.time);
  }
  /* 일정수첩 core 의 sIsTime 이 빠져 있던 자리(반복 UNTIL 계산에서도 쓴다) */
  function sIsTime(v) { return typeof v === 'string' && /^([01]\d|2[0-3]):[0-5]\d$/.test(v); }

  /* ── 저장 문서 ─────────────────────────────────────── */
  function loadDoc() {
    var d = readJSON(DOCKEY);
    if (!d || typeof d !== 'object' || Array.isArray(d)) d = {};
    if (!Array.isArray(d.events)) d.events = [];
    if (!d.meta || typeof d.meta !== 'object') d.meta = { createdAt: sNowIso(), updatedAt: sNowIso() };
    if (!d.meta.createdAt) d.meta.createdAt = sNowIso();
    if (!d.meta.updatedAt) d.meta.updatedAt = sNowIso();
    if (!d.settings || typeof d.settings !== 'object') d.settings = { theme: 'auto' };
    return d;
  }
  function saveDoc() { writeJSON(DOCKEY, doc); }

  function loadDev() {
    var raw = readJSON(DEVKEY) || {};
    return {
      anniversary: (raw.anniversary === 'always' || raw.anniversary === 'only') ? raw.anniversary : 'default',
      holidays: raw.holidays !== false,
      terms: raw.terms === true,
      weekNumbers: raw.weekNumbers === true
    };
  }
  function saveDev() {
    var raw = readJSON(DEVKEY) || {};
    raw.anniversary = dev.anniversary;
    raw.holidays = dev.holidays;
    raw.terms = dev.terms;
    raw.weekNumbers = dev.weekNumbers;
    writeJSON(DEVKEY, raw);
  }

  function loadPrefs() {
    var raw = readJSON(PREFKEY) || {};
    var op = Number(raw.opacity);
    var zoom = Number(raw.zoom);
    var theme = (raw.theme === 'light' || raw.theme === 'dark') ? raw.theme : 'auto';
    var filter = typeof raw.filter === 'string' && raw.filter ? raw.filter : 'all';
    return {
      opacity: (op >= 0 && op <= 100) ? Math.round(op) : 100,
      zoom: (zoom >= 80 && zoom <= 160) ? Math.round(zoom) : 100,
      theme: theme,
      filter: filter
    };
  }
  function savePrefs() { writeJSON(PREFKEY, prefs); }

  /* ── 일정 ──────────────────────────────────────────── */
  function isValidEvent(e) {
    return !!e && typeof e === 'object' && !Array.isArray(e) &&
      typeof e.date === 'string' && !!sParseDateKey(e.date) &&
      String(e.title || '').replace(/\s+/g, '') !== '';
  }
  function spanOf(e) {
    var s = e.date;
    var en = (typeof e.endDate === 'string' && sParseDateKey(e.endDate) && e.endDate >= s) ? e.endDate : s;
    return { s: s, e: en };
  }
  function findEvent(id) {
    var list = doc.events || [];
    for (var i = 0; i < list.length; i++) if (list[i] && String(list[i].id) === String(id)) return list[i];
    return null;
  }

  /* 그 기간에 걸친 일정(회차 포함) 목록 */
  function instancesFor(fromKey, toKey) {
    var out = [], list = doc.events || [], i, k;
    var children = {};
    for (i = 0; i < list.length; i++) {
      var c = list[i];
      if (c && c.localSeries === true && c.recurring) children[c.recurring + '|' + c.date] = 1;
    }
    for (i = 0; i < list.length; i++) {
      var e = list[i];
      if (!isValidEvent(e)) continue;
      var sp = spanOf(e);
      if (sp.e >= fromKey && sp.s <= toKey) {
        out.push({ id: String(e.id || ('idx' + i)), ev: e, start: sp.s, end: sp.e, occ: sp.s, series: !!e.rrule || !!e.recurring });
      }
      if (!e.rrule) continue;
      var parsed = sRruleParse(e.rrule);
      if (parsed.mode === 'none') continue;
      var spanDays = Math.max(1, (sDayDiff(sp.s, sp.e) || 0) + 1);
      var from = fromKey > e.date ? fromKey : e.date;
      for (k = 0; k < 62; k++) {
        var day = addDays(from, k);
        if (day > toKey) break;
        if (day === e.date) continue;                       /* 머리 일정은 위에서 이미 넣었다 */
        if (children[String(e.id) + '|' + day]) continue;    /* 이미 저장된 회차 */
        if (!occursOn(e.date, parsed, day)) continue;
        var endKey = spanDays > 1 ? addDays(day, spanDays - 1) : day;
        if (endKey < fromKey || day > toKey) continue;
        out.push({ id: String(e.id || ('idx' + i)), ev: e, start: day, end: endKey, occ: day, series: true });
      }
    }
    return out;
  }
  /* RRULE 이 그 날짜에 회차를 두는가 — COUNT·UNTIL 은 sRruleDates 가 그대로 지킨다 */
  function occursOn(startKey, parsed, dayKey) {
    if (dayKey < startKey) return false;
    var arr = sRruleDates(startKey, parsed, dayKey, 400);
    return arr.length > 0 && arr[arr.length - 1] === dayKey;
  }

  function matchFilter(e) {
    var f = prefs.filter || 'all';
    var k = sNormalizeEventKind(e.kind);
    var m = dev.anniversary;
    if (f === 'all') return !(m === 'only' && k === 'anniversary');
    if (k === f) return true;
    if (m === 'always' && k === 'anniversary') return true;   /* 업무·개인 필터에도 기념일을 함께 */
    return false;
  }

  function cmpInstance(a, b) {
    if (a.start !== b.start) return a.start < b.start ? -1 : 1;
    var ta = a.ev.time || '', tb = b.ev.time || '';
    if (ta !== tb) return ta < tb ? -1 : 1;
    var ra = sEventKindRank(a.ev.kind), rb = sEventKindRank(b.ev.kind);
    if (ra !== rb) return ra - rb;
    return String(a.ev.title || '') < String(b.ev.title || '') ? -1 : 1;
  }

  /* v1.0.5: 점 색도 분류 색 팔레트(eventCategories[].color)에서 온다 */
  function kindDot(e) {
    return sTone(e.kind, effectiveTheme() === 'dark').fg;
  }
  function kindLabel(e) { return sEventKindLabel(e.kind, doc); }

  /* ── 테마 ──────────────────────────────────────────── */
  function effectiveTheme() {
    if (prefs.theme === 'light' || prefs.theme === 'dark') return prefs.theme;
    try { return window.matchMedia('(prefers-color-scheme: light)').matches ? 'light' : 'dark'; } catch (e) { return 'dark'; }
  }
  function applyTheme() {
    var th = effectiveTheme();
    document.documentElement.setAttribute('data-theme', th);
    post({ t: 'theme', v: th });
    applyGlass();
  }
  function setTheme(v) {
    prefs.theme = (v === 'light' || v === 'dark') ? v : 'auto';
    savePrefs(); applyTheme(); renderSettings();
  }
  function cycleTheme() {
    var order = ['auto', 'light', 'dark'];
    var i = order.indexOf(prefs.theme);
    setTheme(order[(i + 1) % order.length]);
    toast(prefs.theme === 'auto' ? '테마: 시스템 설정' : (prefs.theme === 'light' ? '테마: 라이트' : '테마: 다크'));
  }

  /* ── 투명도 · 글자 크기 ────────────────────────────── */
  /* 배경만 투명해진다 — CSS 변수 --glass(0~1)가 배경 rgba 의 알파로만 쓰인다.
     글자 색은 알파 1 그대로라 배경을 0% 로 낮춰도 날짜·일정은 선명하게 남는다. */
  function applyGlass() {
    var a = clamp(Number(prefs.opacity) || 0, 0, 100) / 100;
    if (!host.transparent) a = 1;   /* 불투명 창 모드에서는 배경을 꽉 채운다 */
    var root = document.documentElement;
    root.style.setProperty('--glass', String(a));
    root.setAttribute('data-glass', String(Math.round(a * 100)));
    root.classList.toggle('glass-low', a < 0.55);
  }
  function setOpacity(v, fromHost) {
    v = clamp(Math.round(Number(v) || 0), 0, 100);
    prefs.opacity = v;
    savePrefs();
    applyGlass();
    refreshOpacityUI();
    if (!fromHost) post({ t: 'opacity', v: v });
  }
  function setMode(v) {
    if (v !== 0 && v !== 1 && v !== 2) return;
    host.mode = v;
    post({ t: 'mode', v: v });
    renderSettings();
  }
  function refreshOpacityUI() {
    var txt = prefs.opacity + '%';
    if ($('opNow')) $('opNow').textContent = txt;
    if ($('opVal')) $('opVal').textContent = txt;
    if ($('opValPop')) $('opValPop').textContent = txt;
    ['opSegSettings', 'opSegPop'].forEach(function (boxId) {
      var box = $(boxId);
      if (!box) return;
      var btns = box.querySelectorAll('[data-op]');
      for (var i = 0; i < btns.length; i++) {
        btns[i].classList.toggle('on', Number(btns[i].getAttribute('data-op')) === prefs.opacity);
      }
    });
    if ($('opRange')) $('opRange').value = prefs.opacity;
    if ($('opRangePop')) $('opRangePop').value = prefs.opacity;
  }
  function setZoom(v) {
    v = clamp(Math.round(Number(v) || 100), 80, 160);
    prefs.zoom = v;
    savePrefs();
    post({ t: 'zoom', v: v });
    renderSettings();
  }

  /* ── 그리기 ────────────────────────────────────────── */
  function renderAll() {
    renderHeader();
    renderCalendar();
    renderFilters();
    renderDay();
    renderSettings();
  }

  function renderHeader() {
    var d = sParseDateKey(view.month + '-01');
    if (!d) return;
    $('mMonth').textContent = (d.getMonth() + 1) + '월';
    $('mYear').textContent = d.getFullYear();
  }

  function cellHtml(cell) {
    var cls = 'cell';
    if (cell.out) cls += ' out';
    if (cell.sun) cls += ' sun';
    if (cell.sat) cls += ' sat';
    if (cell.key === view.sel) cls += ' sel';
    if (cell.key === todayKey()) cls += ' today';
    var mark = '';
    var dm = sDayMark(cell.key, dev.holidays, dev.terms);
    if (dm) {
      mark = '<span class="mark ' + (dm.kind === 'holiday' ? ('hol' + (dm.sub ? ' sub' : '')) : 'term') + '">' +
        sEsc(dm.name) + '</span>';
    }
    var wk = '';
    if (dev.weekNumbers && cell.sun) {
      var lab = sWeekOfMonthLabel(cell.key, view.month);
      if (lab) wk = '<span class="wk">' + sEsc(lab.replace('주차', '')) + '주</span>';
    }
    return '<button type="button" class="' + cls + '" data-day="' + cell.key + '" title="' + cell.key + '">' +
      '<span class="dnum">' + cell.day + '</span>' + wk + mark + '</button>';
  }

  function barTitle(it) {
    var e = it.ev, parts = [];
    parts.push(e.title || '');
    if (e.time) parts.push(sFormatTime(e.time));
    if (it.end !== it.start) parts.push(sFormatShortDay(it.start) + ' ~ ' + sFormatShortDay(it.end));
    parts.push(kindLabel(e));
    if (it.series) parts.push('반복');
    if (e.important === true) parts.push('중요');
    if (e.done) parts.push('완료');
    return parts.join(' · ');
  }

  function renderCalendar() {
    var cells = sCalendarCells(view.month);
    var grid = $('grid');
    if (!cells.length || !grid) return;
    var gh = grid.clientHeight || 0;
    var rowH = Math.max(32, Math.floor(gh / 6));
    var compact = rowH < 46;
    grid.classList.toggle('compact', compact);
    var barH = compact ? 11 : 13;
    var step = compact ? 12 : 14;
    var lanes = 1;
    var html = '';
    for (var w = 0; w < 6; w++) {
      var row = cells.slice(w * 7, w * 7 + 7);
      var wStart = row[0].key, wEnd = row[6].key;
      var items = instancesFor(wStart, wEnd).filter(function (it) { return matchFilter(it.ev); });
      var segs = [], hidden = 0, i;
      for (i = 0; i < items.length; i++) {
        var it = items[i];
        var sIdx = sDayDiff(wStart, it.start);
        var eIdx = sDayDiff(wStart, it.end);
        if (sIdx === null || eIdx === null) continue;
        sIdx = clamp(sIdx, 0, 6); eIdx = clamp(eIdx, 0, 6);
        if (eIdx < sIdx) continue;
        var totalSpan = (sDayDiff(it.start, it.end) || 0) + 1;
        segs.push({ it: it, s: sIdx, e: eIdx, lane: 0, span: totalSpan, multi: totalSpan > 1,
                    contL: it.start < wStart, allDay: !sIsTime(it.ev.time) });
      }
      /* v1.0.5: 일정수첩 v1.18 의 sCalendarItemOrder 와 같은 순서 —
         여러 날 막대 위 → 지난주에서 이어온 막대 → 날짜 → 긴 일정 → 종일 → 시간 → 분류(업무·개인·기념일·맞춤) */
      segs.sort(function (a, b) {
        if (a.multi !== b.multi) return a.multi ? -1 : 1;
        if (a.multi && a.contL !== b.contL) return a.contL ? -1 : 1;
        if (a.it.ev.date !== b.it.ev.date) return a.it.ev.date < b.it.ev.date ? -1 : 1;
        if (a.span !== b.span) return b.span - a.span;
        if (a.allDay !== b.allDay) return a.allDay ? -1 : 1;
        var at = a.it.ev.time || '', bt = b.it.ev.time || '';
        if (at !== bt) return at < bt ? -1 : 1;
        var ra = sEventKindRank(a.it.ev.kind), rb = sEventKindRank(b.it.ev.kind);
        if (ra !== rb) return ra - rb;
        var ta = String(a.it.ev.title || ''), tb = String(b.it.ev.title || '');
        if (ta === tb) return String(a.it.ev.id) < String(b.it.ev.id) ? -1 : 1;
        return ta < tb ? -1 : 1;
      });
      var laneEnd = [];
      for (i = 0; i < segs.length; i++) {
        var sg = segs[i], lane = 0;
        while (laneEnd[lane] !== undefined && laneEnd[lane] >= sg.s) lane++;
        sg.lane = lane;
        laneEnd[lane] = sg.e;
      }
      var hasMark = false;
      if (!compact) {
        for (i = 0; i < 7; i++) {
          if (row[i].out) continue;   /* 이번 달 칸의 표시만 막대 높이에 반영한다 */
          if (sDayMark(row[i].key, dev.holidays, dev.terms)) { hasMark = true; break; }
        }
      }
      var barTop = compact ? 19 : (hasMark ? 29 : 21);
      lanes = Math.max(1, Math.floor((rowH - barTop) / step));
      html += '<div class="week">';
      for (i = 0; i < 7; i++) html += cellHtml(row[i]);
      for (i = 0; i < segs.length; i++) {
        var s2 = segs[i];
        if (s2.lane >= lanes) { hidden++; continue; }
        var e2 = s2.it.ev;
        /* v1.0.5: 일정관리 v1.2.0 · 일정수첩 v1.18 과 같은 막대 규칙과 색.
           다일·종일 → 둥근 색 막대(Pill) / 시간 지정 1일 → 앞 세로 막대(|) + 제목 */
        var pill = sIsPillEvent(e2, s2.span);
        var cls2 = 'bar ' + (pill ? 'is-pill' : 'is-stripe') + (e2.done === true ? ' done' : '') +
          (s2.contL ? ' cl' : '') + (s2.it.end > wEnd ? ' cr' : '');
        var left = (s2.s * 100 / 7).toFixed(4);
        var width = ((s2.e - s2.s + 1) * 100 / 7).toFixed(4);
        var label = String(e2.title || '');
        html += '<button type="button" class="' + cls2 + '" data-ev="' + sEsc(e2.id) + '" data-occ="' + s2.it.occ +
          '" style="left:calc(' + left + '% + 2px);width:calc(' + width + '% - 4px);height:' + barH + 'px;' +
          'line-height:' + (barH - 2) + 'px;top:' + (barTop + s2.lane * step) + 'px;' + sCategoryCss(e2.kind) +
          '" title="' + sEsc(barTitle(s2.it)) + '">' +
          (pill ? '' : '<i class="cs" aria-hidden="true"></i>') +
          '<span class="cn">' + sEsc(label) + '</span></button>';
      }
      if (hidden > 0) {
        html += '<span class="more" style="top:' + (barTop + (lanes - 1) * step) + 'px">+' + hidden + '</span>';
      }
      html += '</div>';
    }
    grid.innerHTML = html;
  }

  function renderFilters() {
    var box = $('filters');
    if (!box) return;
    var cats = sEventCategories(doc);
    var ids = {}, i;
    for (i = 0; i < cats.length; i++) ids[cats[i].id] = 1;
    if (prefs.filter !== 'all' && !ids[prefs.filter]) prefs.filter = 'all';
    var html = '<button type="button" class="fchip' + (prefs.filter === 'all' ? ' on' : '') + '" data-f="all">전체</button>';
    for (i = 0; i < cats.length; i++) {
      var c = cats[i];
      var name = (c.emoji ? c.emoji + ' ' : '') + c.name;
      html += '<button type="button" class="fchip' + (prefs.filter === c.id ? ' on' : '') + '" data-f="' + sEsc(c.id) +
        '" data-color="' + sEsc(c.color || '') + '">' + sEsc(name) + '</button>';
    }
    box.innerHTML = html;
  }

  function fmtDayTitle(key) {
    var d = sParseDateKey(key);
    if (!d) return '';
    var base = (d.getMonth() + 1) + '월 ' + d.getDate() + '일 (' + sWeekdayKo(d) + ')';
    if (key === todayKey()) base += ' · 오늘';
    return base;
  }

  function renderDay() {
    var k = view.sel;
    $('dName').textContent = fmtDayTitle(k);
    var list = instancesFor(k, k).filter(function (it) { return matchFilter(it.ev); }).sort(cmpInstance);
    $('dCount').textContent = list.length ? (list.length + '개') : '';
    var html = '', i;
    if (!list.length) {
      html = '<div class="empty">이날은 일정이 없습니다 · <b>+ 일정</b>으로 바로 추가할 수 있어요</div>';
    } else {
      for (i = 0; i < list.length; i++) {
        var it = list[i], e = it.ev;
        var meta = [];
        if (e.time) meta.push(sFormatTime(e.time));
        if (it.end !== it.start) meta.push(sFormatShortDay(it.start) + ' ~ ' + sFormatShortDay(it.end));
        meta.push(kindLabel(e));
        if (e.rrule || it.series) meta.push('🔁 반복');
        if (e.important === true) meta.push('★ 중요');
        html += '<div class="ev' + (e.done === true ? ' done' : '') + '" data-ev="' + sEsc(e.id) + '" data-occ="' + it.occ + '">' +
          '<button type="button" class="chk' + (e.done === true ? ' on' : '') + '" data-done="' + sEsc(e.id) +
          '" title="완료 표시" aria-label="완료 표시">✓</button>' +
          '<span class="kdot" style="background:' + kindDot(e) + '"></span>' +
          '<div class="main"><div class="evtitle">' + sEsc(e.title) + '</div>' +
          '<div class="evmeta">' + sEsc(meta.join(' · ')) + '</div></div></div>';
      }
    }
    $('dayList').innerHTML = html;
  }

  /* ── 설정 패널 ─────────────────────────────────────── */
  function segHtml(items, current, attr) {
    var out = '';
    for (var i = 0; i < items.length; i++) {
      var it = items[i];
      out += '<button type="button" class="' + (String(it.v) === String(current) ? 'on' : '') + '" ' + attr + '="' +
        sEsc(it.v) + '">' + sEsc(it.t) + '</button>';
    }
    return out;
  }

  function renderSettings() {
    if (!$('setPanel')) return;
    var opHtml = '';
    for (var i = 0; i < OP_STEPS.length; i++) {
      opHtml += '<button type="button" class="' + (OP_STEPS[i] === prefs.opacity ? 'on' : '') + '" data-op="' + OP_STEPS[i] + '">' +
        OP_STEPS[i] + '%</button>';
    }
    if ($('opSegSettings')) $('opSegSettings').innerHTML = opHtml;
    if ($('opSegPop')) $('opSegPop').innerHTML = opHtml;
    refreshOpacityUI();

    if ($('placeSeg')) $('placeSeg').innerHTML = segHtml(MODE_STEPS, host.mode, 'data-mode');
    if ($('placeNote')) $('placeNote').textContent = MODE_NOTES[host.mode] || '';
    if ($('clickNote')) {
      $('clickNote').textContent = host.click
        ? '마우스 클릭 통과: 켜짐 — 달력을 눌러도 뒤(아이콘·다른 창)가 눌립니다. 트레이 메뉴 또는 Ctrl+Alt+D 로 끕니다.'
        : '마우스 클릭 통과: 꺼짐 — 트레이 메뉴 또는 Ctrl+Alt+D 로 켜고 끕니다.';
    }
    if ($('annivSeg')) $('annivSeg').innerHTML = segHtml(ANNIV_STEPS, dev.anniversary, 'data-anniv');
    if ($('zoomSeg')) $('zoomSeg').innerHTML = segHtml(ZOOM_STEPS, prefs.zoom, 'data-zoom');
    if ($('themeSeg')) $('themeSeg').innerHTML = segHtml(THEME_STEPS, prefs.theme, 'data-theme');

    if ($('swHoliday')) $('swHoliday').classList.toggle('on', !!dev.holidays);
    if ($('swTerms')) $('swTerms').classList.toggle('on', !!dev.terms);
    if ($('swWeek')) $('swWeek').classList.toggle('on', !!dev.weekNumbers);
    renderCloud();
  }

  function lastSyncText() {
    if (!lastSyncAt) return '아직 동기화 전';
    var d = new Date(lastSyncAt);
    if (isNaN(d.getTime())) return '';
    return sPad2(d.getHours()) + ':' + sPad2(d.getMinutes()) + ' 동기화';
  }
  function syncLabel() {
    if (syncState === 'syncing') return '동기화 중…';
    if (syncState === 'error') return syncErr || '동기화 오류';
    if (syncState === 'synced') return '동기화됨';
    return '이 PC에만 저장';
  }

  function renderCloud() {
    var out = $('cloudOut'), inn = $('cloudIn');
    if (!out || !inn) return;
    var s = sess();
    if (!s) {
      out.classList.add('hidden');
      inn.classList.remove('hidden');
      return;
    }
    inn.classList.add('hidden');
    out.classList.remove('hidden');
    out.innerHTML =
      '<div class="cloudbox"><b title="' + sEsc(s.email || '') + '">' + sEsc(s.email || '로그인됨') + '</b></div>' +
      '<div class="cloudbox"><span>' + sEsc(syncLabel()) + '</span><span class="sp"></span><span>' +
      sEsc(lastSyncText()) + '</span></div>' +
      '<div class="formfoot">' +
      '<button class="btn" id="syncNowBtn" type="button">지금 동기화</button>' +
      '<button class="btn danger" id="signOutBtn" type="button">로그아웃</button>' +
      '</div>';
  }

  function setSync(state) {
    syncState = state;
    var btn = $('syncBtn');
    if (btn) {
      btn.className = 'sdot ' + state;
      btn.title = '클라우드: ' + syncLabel();
    }
    renderCloud();
  }

  /* ── 모달 · 팝오버 ─────────────────────────────────── */
  function openSettings() {
    closeOpacityPop();
    $('setWrap').classList.remove('hidden');
    $('gearBtn').classList.add('on');
    renderSettings();
  }
  function closeSettings() {
    $('setWrap').classList.add('hidden');
    $('gearBtn').classList.remove('on');
  }
  function settingsOpen() { return !$('setWrap').classList.contains('hidden'); }

  function openOpacityPop() {
    var pop = $('opPop');
    pop.classList.remove('hidden');
    var r = $('opBtn').getBoundingClientRect();
    var pr = pop.getBoundingClientRect();
    var left = Math.min(Math.max(6, r.right - pr.width), window.innerWidth - pr.width - 6);
    var top = r.bottom + 6;
    if (top + pr.height > window.innerHeight - 6) top = Math.max(6, r.top - pr.height - 6);
    pop.style.left = Math.max(6, left) + 'px';
    pop.style.top = top + 'px';
  }
  function closeOpacityPop() { $('opPop').classList.add('hidden'); }
  function opacityPopOpen() { return !$('opPop').classList.contains('hidden'); }

  /* ── 일정 편집 ─────────────────────────────────────── */
  function fillKindSelect(current) {
    var sel = $('evKind');
    var cats = sEventCategories(doc);
    var html = '', found = false;
    for (var i = 0; i < cats.length; i++) {
      var c = cats[i];
      var name = (c.emoji ? c.emoji + ' ' : '') + c.name;
      if (c.id === current) found = true;
      html += '<option value="' + sEsc(c.id) + '">' + sEsc(name) + '</option>';
    }
    if (!found && current) html += '<option value="' + sEsc(current) + '">기타</option>';
    sel.innerHTML = html;
    sel.value = current || 'work';
    if (!sel.value) sel.value = 'work';
  }

  function openEditor(id, occ) {
    editing = id ? findEvent(id) : null;
    editingOcc = occ || '';
    delArmed = false;
    var e = editing;
    $('evHead').textContent = e ? '일정 수정' : '일정 추가';
    $('evTitle').value = e ? (e.title || '') : '';
    $('evDate').value = e ? e.date : (occ || view.sel);
    $('evTime').value = e ? (e.time || '') : '';
    $('evEnd').value = (e && e.endDate) ? e.endDate : '';
    $('evMemo').value = e ? (e.memo || '') : '';
    importantOn = e ? e.important === true : false;
    doneOn = e ? e.done === true : false;
    $('swImportant').classList.toggle('on', importantOn);
    $('swDone').classList.toggle('on', doneOn);
    var startKind = e ? sNormalizeEventKind(e.kind)
      : ((prefs.filter !== 'all' && prefs.filter !== 'anniversary') ? prefs.filter : 'work');
    fillKindSelect(startKind);
    var hint = '';
    if (e && e.rrule) hint = '반복 일정입니다. 여기서 고치면 모든 회차가 함께 바뀝니다.';
    else if (e && e.recurring) hint = '반복 일정의 한 회차입니다. 고치면 이 시리즈 전체가 함께 바뀝니다.';
    else if (e && e.googleEventId) hint = '구글 캘린더와 연결된 일정입니다. 일정수첩·일정관리 앱과 함께 맞춰집니다.';
    $('evHint').textContent = hint;
    $('evDel').classList.toggle('hidden', !e);
    $('evDel').textContent = '삭제';
    $('evDel').classList.remove('warn');
    $('evWrap').classList.remove('hidden');
    setTimeout(function () { try { $('evTitle').focus(); } catch (err) {} }, 30);
  }
  function closeEditor() {
    $('evWrap').classList.add('hidden');
    editing = null; editingOcc = ''; delArmed = false;
  }

  function saveForm() {
    var title = sClean($('evTitle').value, 120);
    var date = $('evDate').value;
    if (!title) { toast('제목을 적어 주세요'); $('evTitle').focus(); return; }
    if (!sParseDateKey(date)) { toast('날짜를 확인해 주세요'); $('evDate').focus(); return; }
    var time = $('evTime').value;
    if (!/^\d{2}:\d{2}$/.test(time)) time = '';
    var end = $('evEnd').value;
    if (!sParseDateKey(end) || end < date) end = '';
    var kind = sNormalizeEventKind($('evKind').value);
    var memo = sClean($('evMemo').value, 300);
    var wasEdit = !!editing;

    if (editing) {
      editing.title = title;
      editing.date = date;
      editing.time = time;
      editing.endDate = end;
      editing.kind = kind;
      editing.memo = memo;
      editing.important = importantOn;
      editing.done = doneOn;
    } else {
      doc.events.push({
        id: sUid('ev'), date: date, time: time, endDate: end, title: title, kind: kind, memo: memo,
        important: importantOn, done: doneOn,
        recurring: '', googleRecurringId: '', createdAt: sNowIso(),
        googleEventId: '', googleUpdated: '', googleSig: '',
        rrule: '', localSeries: false, googleRruleSig: '', gcalEventType: ''
      });
    }
    touchEvents();
    saveDoc();
    view.sel = date;                     /* 저장한 날로 화면을 옮겨 결과를 바로 보여 준다 */
    view.month = date.slice(0, 7);
    renderAll();
    pushCache();
    markDirty();
    closeEditor();
    toast(wasEdit ? '일정을 고쳤습니다' : '일정을 추가했습니다');
  }

  function deleteEditing() {
    if (!editing) return;
    if (!delArmed) {
      delArmed = true;
      $('evDel').textContent = '정말 삭제?';
      $('evDel').classList.add('warn');
      return;
    }
    var id = String(editing.id);
    doc.events = (doc.events || []).filter(function (e) {
      if (!e) return false;
      if (String(e.id) === id) return false;
      if (e.localSeries === true && String(e.recurring || '') === id) return false;  /* 반복 회차도 함께 */
      return true;
    });
    touchEvents();
    saveDoc();
    renderAll();
    pushCache();
    markDirty();
    closeEditor();
    toast('일정을 삭제했습니다');
  }

  function toggleDone(id) {
    var e = findEvent(id);
    if (!e) return;
    e.done = !(e.done === true);
    touchEvents();
    saveDoc();
    renderAll();
    pushCache();
    markDirty();
  }

  function touchEvents() {
    if (!doc.meta) doc.meta = {};
    var now = sNowIso();
    doc.meta.updatedAt = now;
    if (!doc.meta.domains || typeof doc.meta.domains !== 'object') doc.meta.domains = {};
    doc.meta.domains.events = now;      /* events 영역만 수정 시각을 올린다 */
  }

  /* ── GDI 대체 화면에 일정 캐시 넘기기 ───────────────── */
  function pushCache() {
    try {
      var evs = (doc && Array.isArray(doc.events)) ? doc.events : [];
      var lines = ['cache'];
      for (var i = 0; i < evs.length && i < 400; i++) {
        var e = evs[i];
        if (!e || !e.date) continue;
        var start = String(e.date).slice(0, 10);
        var end = e.endDate ? String(e.endDate).slice(0, 10) : start;
        var title = String(e.title || '').replace(/[\t\r\n]/g, ' ').slice(0, 60);
        lines.push(start + '\t' + end + '\t' + title + '\t' + String(e.kind || 'work') +
          '\t' + (sIsTime(e.time) ? e.time : '') + '\t' + sEventCategoryColor(e.kind));
      }
      post(lines.join('\n'));
    } catch (err) {}
  }

  /* ── 클라우드 동기화 (Supabase REST) ─────────────────
     · 일정수첩·일정관리와 같은 계정·같은 표(secretary_state)를 쓴다.
     · 올릴 때는 **서버에 있던 문서를 바탕으로 events/eventCategories 만 갈아 끼운다**
       → 할 일(todos)·메모(memos·notes)·AI·바로가기는 절대 덮어쓰지 않는다.
     · 내려받을 때도 events 영역만 반영한다.
     ==================================================== */
  function sess() {
    var s = readJSON(AUTHKEY);
    return (s && s.access_token && s.user_id) ? s : null;
  }
  function saveSess(s) {
    if (s) writeJSON(AUTHKEY, s); else dropKey(AUTHKEY);
  }
  function normSession(j) {
    if (!j || !j.access_token) return null;
    var u = j.user || {};
    var exp = Number(j.expires_at);
    if (!exp && j.expires_in) exp = Math.floor(Date.now() / 1000) + Number(j.expires_in);
    return {
      access_token: String(j.access_token),
      refresh_token: String(j.refresh_token || ''),
      user_id: String(u.id || ''),
      email: String(u.email || ''),
      token_type: 'bearer',
      expires_at: exp ? exp * 1000 : Date.now() + 3300000
    };
  }
  function api(path, opts) {
    opts = opts || {};
    var headers = { apikey: SYNC.KEY };
    if (opts.body !== undefined) headers['Content-Type'] = 'application/json';
    if (opts.token) headers['Authorization'] = 'Bearer ' + opts.token;
    if (opts.headers) { for (var k in opts.headers) headers[k] = opts.headers[k]; }
    var init = { method: opts.method || 'GET', headers: headers };
    if (opts.body !== undefined) init.body = JSON.stringify(opts.body);
    return fetch(SYNC.URL + path, init).then(function (res) {
      return res.text().then(function (txt) {
        var data = null;
        try { data = txt ? JSON.parse(txt) : null; } catch (e) { data = txt; }
        return { ok: res.ok, status: res.status, data: data };
      });
    }).catch(function () { return { ok: false, status: 0, offline: true, data: null }; });
  }
  function errorText(res) {
    var d = res && res.data;
    var m = '';
    if (typeof d === 'string') m = d;
    else if (d) m = String(d.error_description || d.msg || d.message || d.error || '');
    m = m.toLowerCase();
    if (!res || res.offline) return '인터넷 연결을 확인해 주세요';
    if (res.status === 429 || m.indexOf('rate limit') >= 0) return '잠시 뒤 다시 시도해 주세요 (요청 한도)';
    if (m.indexOf('invalid login') >= 0 || m.indexOf('invalid credentials') >= 0) return '이메일 또는 비밀번호가 맞지 않아요';
    if (m.indexOf('email not confirmed') >= 0) return '아직 이메일 인증이 안 됐어요. 메일함의 인증 링크를 먼저 눌러 주세요';
    if (m.indexOf('signups not allowed') >= 0 || m.indexOf('signup is disabled') >= 0) return '새 가입은 받지 않아요. 전에 만든 계정으로 로그인해 주세요';
    if (m.indexOf('invalid email') >= 0 || m.indexOf('unable to validate email') >= 0) return '이메일 주소를 다시 확인해 주세요';
    return '잠시 뒤에 다시 시도해 주세요';
  }
  function ensureToken() {
    var s = sess();
    if (!s) return Promise.reject({ code: 'no-session' });
    if (Number(s.expires_at) - Date.now() > 60000 || !s.refresh_token) return Promise.resolve(s.access_token);
    return api('/auth/v1/token?grant_type=refresh_token', {
      method: 'POST', body: { refresh_token: s.refresh_token }
    }).then(function (r) {
      if (!r.ok || !r.data || !r.data.access_token) { saveSess(null); throw { code: 'refresh' }; }
      var next = normSession(r.data);
      if (!next) { saveSess(null); throw { code: 'refresh' }; }
      next.user_id = next.user_id || s.user_id;
      next.email = next.email || s.email;
      saveSess(next);
      return next.access_token;
    });
  }
  function authed(path, opts) {
    return ensureToken().then(function (tok) {
      var o = {};
      for (var k in opts) o[k] = opts[k];
      o.token = tok;
      return api(path, o);
    });
  }

  function localStamp() {
    if (doc && doc.meta && doc.meta.domains && doc.meta.domains.events) return String(doc.meta.domains.events);
    return (doc && doc.meta && doc.meta.updatedAt) ? String(doc.meta.updatedAt) : '';
  }
  function remoteStamp(data) {
    if (!data || typeof data !== 'object') return '';
    var m = data.meta || {};
    if (m.domains && m.domains.events) return String(m.domains.events);
    return m.updatedAt ? String(m.updatedAt) : '';
  }

  function pullRemote() {
    var s = sess();
    if (!s) return Promise.resolve(null);
    return authed('/rest/v1/' + SYNC.TABLE + '?user_id=eq.' + encodeURIComponent(s.user_id) + '&select=data,updated_at', {})
      .then(function (r) {
        if (!r.ok) throw { code: 'pull', status: r.status, offline: r.offline };
        var rows = Array.isArray(r.data) ? r.data : [];
        var row = rows[0] || null;
        return row ? { data: row.data, updated_at: row.updated_at } : null;
      });
  }

  /* v1.0.41 — 두 시각 문자열이 같은 순간인지 ('.000Z' 와 '+00:00' 꼴을 Date.parse 로 맞춘다) */
  function sameStamp(a, b) {
    if (!a || !b) return false;
    var ta = Date.parse(a), tb = Date.parse(b);
    return !isNaN(ta) && !isNaN(tb) && ta === tb;
  }
  /* v1.0.41 — 가벼운 확인: updated_at 한 칸만 받는다(바뀐 경우에만 data 를 내려받는다 · Supabase Egress 절감) */
  function pullUpdatedAt() {
    var s = sess();
    if (!s) return Promise.resolve('');
    return authed('/rest/v1/' + SYNC.TABLE + '?user_id=eq.' + encodeURIComponent(s.user_id) + '&select=updated_at', {})
      .then(function (r) {
        if (!r.ok) throw { code: 'pull', status: r.status, offline: r.offline };
        var rows = Array.isArray(r.data) ? r.data : [];
        return (rows[0] && rows[0].updated_at) ? String(rows[0].updated_at) : '';
      });
  }

  function pushDoc(remote) {
    var s = sess();
    if (!s) return Promise.reject({ code: 'no-session' });
    var ts = sNowIso();
    var base = (remote && remote.data && typeof remote.data === 'object' && !Array.isArray(remote.data))
      ? JSON.parse(JSON.stringify(remote.data))            /* 다른 영역(할 일·메모…)은 서버 것을 그대로 둔다 */
      : JSON.parse(JSON.stringify(doc));
    base.events = JSON.parse(JSON.stringify(doc.events || []));
    if (doc.eventCategories !== undefined) base.eventCategories = JSON.parse(JSON.stringify(doc.eventCategories));
    if (!base.meta || typeof base.meta !== 'object') base.meta = {};
    if (!base.meta.domains || typeof base.meta.domains !== 'object') base.meta.domains = {};
    base.meta.domains.events = ts;
    base.meta.updatedAt = ts;
    if (!base.version) base.version = doc.version || '1.15';
    return authed('/rest/v1/' + SYNC.TABLE + '?on_conflict=user_id', {
      method: 'POST',
      headers: { Prefer: 'resolution=merge-duplicates,return=representation', Accept: 'application/json' },
      body: { user_id: s.user_id, data: base, updated_at: ts }
    }).then(function (r) {
      if (!r.ok) throw { code: 'push', status: r.status, offline: r.offline, message: errorText(r) };
      doc = base;
      dirty = false;
      lastSyncAt = ts;
      lastRemoteUpdatedAt = ts;
      saveDoc();
      return ts;
    });
  }

  function adoptRemote(row) {
    var d = row.data || {};
    doc.events = Array.isArray(d.events) ? d.events : [];
    if (d.eventCategories !== undefined) doc.eventCategories = d.eventCategories;
    if (!doc.meta) doc.meta = {};
    if (!doc.meta.domains || typeof doc.meta.domains !== 'object') doc.meta.domains = {};
    var st = remoteStamp(d);
    if (st) doc.meta.domains.events = st;
    if (d.meta && d.meta.updatedAt) doc.meta.updatedAt = d.meta.updatedAt;
    saveDoc();
    renderAll();
    pushCache();
  }

  function syncNow(manual) {
    if (!sess()) { setSync('local'); return Promise.resolve(); }
    if (syncing) return Promise.resolve();
    syncing = true;
    syncErr = '';
    setSync('syncing');
    /* v1.0.41 — 평소(수동 아님 · 올릴 변경 없음)엔 updated_at 만 먼저 확인해, 그대로면 전체 data 를 안 받는다 */
    var first = (!manual && !dirty && lastRemoteUpdatedAt)
      ? pullUpdatedAt().then(function (stamp) {
          if (sameStamp(stamp, lastRemoteUpdatedAt)) return null;
          return pullRemote().then(function (row) { return { row: row }; });
        })
      : pullRemote().then(function (row) { return { row: row }; });
    return first.then(function (got) {
      if (!got) return null;
      var row = got.row;
      if (row && row.updated_at) lastRemoteUpdatedAt = row.updated_at;
      var ls = localStamp(), rs = row ? remoteStamp(row.data) : '';
      if (!row) return pushDoc(null);
      if (dirty) return pushDoc(row);
      if (ls && rs) {
        if (ls > rs) return pushDoc(row);          /* 이 PC 가 더 최근 — 올린다 */
        if (rs > ls) { adoptRemote(row); return null; }  /* 다른 기기가 더 최근 — 내려받는다 */
      } else if (rs) {
        adoptRemote(row); return null;
      } else if (ls) {
        return pushDoc(row);
      } else if (!(doc.events || []).length && row.data && Array.isArray(row.data.events) && row.data.events.length) {
        adoptRemote(row); return null;             /* 예전 저장분: 이 PC 가 비었으면 클라우드를 따른다 */
      }
      lastSyncAt = row.updated_at || lastSyncAt;
      return null;
    }).then(function () {
      syncing = false;
      setSync(sess() ? 'synced' : 'local');
      renderCloud();
    }).catch(function (err) {
      syncing = false;
      if (err && err.status === 401) {
        syncErr = '로그인이 만료되었어요. 설정에서 다시 로그인해 주세요';
        saveSess(null);
        stopPullTimer();
      } else {
        syncErr = (err && (err.message || (err.offline ? '인터넷 연결을 확인해 주세요' : '동기화하지 못했습니다'))) ||
          '동기화하지 못했습니다';
        if (err && err.code === 'push' && err.message) syncErr = err.message;
      }
      setSync('error');
      if (manual) toast(syncErr);
    });
  }

  function signIn(email, password) {
    if (!email || !password) { toast('이메일과 비밀번호를 적어 주세요'); return Promise.resolve(null); }
    setSync('syncing');
    $('signBtn').disabled = true;
    return api('/auth/v1/token?grant_type=password', { method: 'POST', body: { email: email, password: password } })
      .then(function (r) {
        $('signBtn').disabled = false;
        if (!r.ok) throw { code: 'auth', message: errorText(r) };
        var ns = normSession(r.data);
        if (!ns || !ns.user_id) throw { code: 'bad', message: '로그인 응답을 이해하지 못했습니다' };
        saveSess(ns);
        $('signPass').value = '';
        renderCloud();
        startPullTimer();
        toast('로그인했습니다 · 일정을 맞추는 중');
        return syncNow(true);
      })
      .catch(function (err) {
        $('signBtn').disabled = false;
        setSync(sess() ? 'synced' : 'local');
        toast((err && err.message) || '로그인하지 못했습니다');
        return null;
      });
  }
  function signOut() {
    saveSess(null);
    stopPullTimer();
    dirty = false;
    lastRemoteUpdatedAt = '';
    setSync('local');
    renderCloud();
    toast('로그아웃했습니다 · 일정은 이 PC에 그대로 있습니다');
  }

  function startPullTimer() {
    if (pullTimer) clearInterval(pullTimer);
    pullTimer = setInterval(function () { syncNow(false); }, SYNC.PULL_MS);
  }
  function stopPullTimer() {
    if (pullTimer) { clearInterval(pullTimer); pullTimer = null; }
  }

  function markDirty() {
    if (!sess()) { setSync('local'); return; }
    dirty = true;
    setSync('syncing');
    if (pushTimer) clearTimeout(pushTimer);
    pushTimer = setTimeout(function () { pushTimer = null; syncNow(false); }, SYNC.PUSH_DELAY);
  }

  /* ── 토스트 ───────────────────────────────────────── */
  var toastTimer = null;
  function toast(msg) {
    var t = $('toast');
    if (!t) return;
    t.textContent = msg;
    t.classList.add('show');
    if (toastTimer) clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { t.classList.remove('show'); }, 2200);
  }

  /* ── 이벤트 연결 ───────────────────────────────────── */
  function onClick(ev) {
    var t = ev.target;
    if (!t || !t.closest) return;
    /* 버튼 안의 글자(<b>·<span>)를 눌러도 그 버튼을 누른 것으로 본다 */
    var el = t.closest('button') || t;

    var opBtn = el.closest('#opSegSettings [data-op], #opSegPop [data-op]');
    if (opBtn) { setOpacity(Number(opBtn.getAttribute('data-op'))); return; }

    var place = el.closest('#placeSeg [data-mode]');
    if (place) { setMode(Number(place.getAttribute('data-mode'))); return; }

    var chip = el.closest('[data-f]');
    if (chip) { prefs.filter = chip.getAttribute('data-f'); savePrefs(); renderFilters(); renderCalendar(); renderDay(); return; }

    var anniv = el.closest('[data-anniv]');
    if (anniv) { dev.anniversary = anniv.getAttribute('data-anniv'); saveDev(); renderSettings(); renderCalendar(); renderDay(); return; }

    var zoom = el.closest('[data-zoom]');
    if (zoom) { setZoom(Number(zoom.getAttribute('data-zoom'))); return; }

    var theme = el.closest('#themeSeg [data-theme]');
    if (theme) { setTheme(theme.getAttribute('data-theme')); return; }

    var done = el.closest('[data-done]');
    if (done) { ev.stopPropagation(); toggleDone(done.getAttribute('data-done')); return; }

    var evEl = el.closest('[data-ev]');
    if (evEl) { openEditor(evEl.getAttribute('data-ev'), evEl.getAttribute('data-occ') || ''); return; }

    var day = el.closest('[data-day]');
    if (day) { selectDay(day.getAttribute('data-day')); return; }

    var id = el.id;
    if (id === 'prevBtn') { shiftMonth(-1); return; }
    if (id === 'nextBtn') { shiftMonth(1); return; }
    if (id === 'todayBtn') { gotoToday(); return; }
    if (id === 'gearBtn') {
      if (!$('evWrap').classList.contains('hidden')) { closeEditor(); return; }
      if (settingsOpen()) closeSettings(); else openSettings();
      return;
    }
    if (id === 'setClose') { closeSettings(); return; }
    if (id === 'opBtn') { if (opacityPopOpen()) closeOpacityPop(); else openOpacityPop(); return; }
    if (id === 'syncBtn') {
      if (!sess()) { openSettings(); } else { syncNow(true); }
      return;
    }
    if (id === 'addBtn') { openEditor(null, view.sel); return; }
    if (id === 'evClose') { closeEditor(); return; }
    if (id === 'evDel') { deleteEditing(); return; }
    if (id === 'signBtn') { signIn(($('signEmail').value || '').trim(), $('signPass').value || ''); return; }
    if (id === 'syncNowBtn') { syncNow(true); return; }
    if (id === 'signOutBtn') { signOut(); return; }
    if (id === 'swHoliday') { dev.holidays = !dev.holidays; saveDev(); renderSettings(); renderCalendar(); return; }
    if (id === 'swTerms') { dev.terms = !dev.terms; saveDev(); renderSettings(); renderCalendar(); return; }
    if (id === 'swWeek') { dev.weekNumbers = !dev.weekNumbers; saveDev(); renderSettings(); renderCalendar(); return; }
    if (id === 'swImportant') { importantOn = !importantOn; $('swImportant').classList.toggle('on', importantOn); return; }
    if (id === 'swDone') { doneOn = !doneOn; $('swDone').classList.toggle('on', doneOn); return; }

    /* 바깥(어두운 배경) 클릭으로 닫기 */
    if (t.id === 'setWrap') { closeSettings(); return; }
    if (t.id === 'evWrap') { closeEditor(); return; }
    if (el.id !== 'opPop' && !el.closest('#opPop') && opacityPopOpen() && !el.closest('#opBtn')) closeOpacityPop();
  }

  function onKey(ev) {
    if (ev.key === 'Escape') {
      if (!$('opPop').classList.contains('hidden')) { closeOpacityPop(); return; }
      if (!$('evWrap').classList.contains('hidden')) { closeEditor(); return; }
      if (settingsOpen()) { closeSettings(); return; }
    }
    if (ev.key === 'Enter' && (ev.target === $('signEmail') || ev.target === $('signPass'))) {
      ev.preventDefault();
      signIn(($('signEmail').value || '').trim(), $('signPass').value || '');
    }
  }

  function selectDay(key) {
    view.sel = key;
    if (key.slice(0, 7) !== view.month) view.month = key.slice(0, 7);
    renderHeader();
    renderCalendar();
    renderDay();
  }
  function shiftMonth(n) {
    var d = sParseDateKey(view.month + '-01');
    if (!d) return;
    var nx = new Date(d.getFullYear(), d.getMonth() + n, 1);
    view.month = sDateKey(nx).slice(0, 7);
    var t = todayKey();
    view.sel = (t.slice(0, 7) === view.month) ? t : view.month + '-01';
    renderAll();
  }
  function gotoToday() {
    view.month = todayKey().slice(0, 7);
    view.sel = todayKey();
    renderAll();
  }

  function onHostMessage(ev) {
    var d = (ev && ev.data) || {};
    if (d.t === 'state') {
      if (typeof d.frame === 'number') host.frame = d.frame;
      if (typeof d.mode === 'number') host.mode = d.mode;
      if (typeof d.transparent === 'number') host.transparent = d.transparent;
      if (typeof d.click === 'number') host.click = d.click;
      if (typeof d.opacity === 'number') setOpacity(d.opacity, true);
      if (typeof d.zoom === 'number') { prefs.zoom = clamp(Math.round(d.zoom), 80, 160); savePrefs(); renderSettings(); }
      applyGlass();
      if ($('placeNote')) renderSettings();
    } else if (d.t === 'opacity' && typeof d.v === 'number') {
      setOpacity(d.v, true);
    } else if (d.t === 'theme-toggle') {
      cycleTheme();
    } else if (d.t === 'zoom' && typeof d.v === 'number') {
      prefs.zoom = clamp(Math.round(d.v), 80, 160); savePrefs(); renderSettings();
    } else if (d.t === 'open-settings') {
      openSettings();
    } else if (d.t === 'cache') {
      pushCache();
    } else if (d.t === 'paint-check') {
      /* 호스트가 화면 표시를 확인하려고 물어보면 다시 알린다 */
      tellPainted(true, '');
    } else if (d.t === 'frame-mode') {
      /* v1.0.10: 호스트가 '그림으로 표시' 모드로 들어갔다 — 바뀔 때마다 새 그림을 뜨게 한다 */
      host.frame = d.on ? 1 : 0;
      if (host.frame) askFrameRepaint();
    } else if (d.t === 'gpu-probe') {
      postGpu();
    }
  }

  /* v1.0.6: 스크립트 오류를 호스트 실행 기록에 그대로 남긴다.
     ("화면이 안 뜨는 이유"를 다음 피드백에서 바로 알기 위해서) */
  function reportErr(msg, at) {
    try { post({ t: 'js-error', msg: String(msg || ''), at: String(at || '') }); } catch (e) {}
  }
  try {
    window.onerror = function (msg, src, line, col) {
      reportErr(msg, (src || '') + ':' + line + ':' + col);
      return false;
    };
    window.addEventListener('unhandledrejection', function (e) {
      var r = e && e.reason ? (e.reason.message || e.reason) : 'promise';
      reportErr(r, 'unhandledrejection');
    }, false);
  } catch (e) {}

  /* v1.0.6: '화면을 그렸다' 신호에는 지금 페이지가 보이는 상태인지(visibilityState)도 같이 담는다.
     호스트는 이 값 + 실제 화면 사진으로 '정말 칠해졌는가'를 판단한다. */
  function tellPainted(ok, err) {
    var cells = 0;
    try { cells = document.querySelectorAll('#grid .cell').length; } catch (e) {}
    var vis = 'visible';
    try { vis = document.visibilityState || 'visible'; } catch (e) {}
    /* v1.0.8: 호스트가 '화면이 정말 그려졌는가'를 판단할 수 있게 크기·글자 수까지 알린다.
       (창 사진 PrintWindow 로는 DirectComposition 화면을 볼 수 없는 PC 가 있다) */
    var vw = 0, vh = 0, txt = 0;
    try {
      vw = Math.round(window.innerWidth || 0);
      vh = Math.round(window.innerHeight || 0);
      txt = ((document.body && document.body.innerText) || '').length;
    } catch (e) {}
    post({ t: 'painted', v: VERSION, cells: cells, vis: vis,
           w: vw, h: vh, text: txt, ok: ok ? 1 : 0, err: err ? String(err) : '' });
    askFrameRepaint();
  }

  /* v1.0.10: 브라우저가 어떤 렌더러로 그리는지 호스트에 알린다.
     --disable-gpu 같은 인자가 브라우저까지 도달했는지 호스트가 확인할 수 있는 유일한 근거다. */
  function postGpu() {
    var r = '';
    try {
      var c = document.createElement('canvas');
      c.width = 16; c.height = 16;
      var gl = c.getContext('webgl') || c.getContext('experimental-webgl');
      if (gl) {
        var ext = gl.getExtension('WEBGL_debug_renderer_info');
        r = String(ext ? gl.getParameter(ext.UNMASKED_RENDERER_WEBGL) : gl.getParameter(gl.RENDERER));
      }
    } catch (e) { r = ''; }
    post({ t: 'gpu', r: r, ua: String(navigator.userAgent || '') });
  }

  /* v1.0.10: '그림으로 표시' 모드 — 화면이 바뀌는 조작이 있을 때마다 호스트가 새 그림을 뜨게 한다. */
  var frameRepaintTimer = null;
  function askFrameRepaint() {
    if (!host.frame) return;
    if (frameRepaintTimer) return;
    frameRepaintTimer = setTimeout(function () { frameRepaintTimer = null; post({ t: 'repaint' }); }, 140);
  }

  var resizeTimer = null;
  function onResize() {
    if (resizeTimer) clearTimeout(resizeTimer);
    resizeTimer = setTimeout(function () { resizeTimer = null; renderCalendar(); }, 70);
  }

  /* ── 시작 ─────────────────────────────────────────── */
  /* v1.0.5~: 호스트는 위젯의 '그렸다' 신호를 받아야 '여는 중' 화면을 끈다.
     v1.0.6: 그 신호가 **어떤 경우에도** 나가도록 두 단계로 나눈다.
       ① 달력을 그린다 → ② 첫 화면이 그려진 직후 바로 알린다.
       나머지 준비(동기화·버튼 연결 등)는 그 뒤에 따로 감싸서 실행한다.
       → 예전에는 준비 중 한 곳에서 예외가 나면 신호가 안 나가 스플래시에 멈춀다. */
  function boot() {
    var renderErr = '';
    try {
      doc = loadDoc();
      dev = loadDev();
      prefs = loadPrefs();
      var t = todayKey();
      view.month = t.slice(0, 7);
      view.sel = t;

      applyTheme();
      renderAll();
      refreshOpacityUI();
      applyGlass();
    } catch (e) {
      renderErr = (e && e.message) ? e.message : String(e);
      reportErr('boot: ' + renderErr, 'boot');
    }

    /* 첫 화면이 실제로 그려진 뒤 바로 알린다 */
    try {
      requestAnimationFrame(function () {
        requestAnimationFrame(function () { tellPainted(!renderErr, renderErr); });
      });
    } catch (e) {
      setTimeout(function () { tellPainted(!renderErr, renderErr); }, 60);
    }
    setTimeout(function () { tellPainted(!renderErr, renderErr); }, 500);

    /* 페이지 보임 상태 · 크기 변경 때 다시 알리기 */
    try {
      document.addEventListener('visibilitychange', function () {
        post({ t: 'visibility', v: document.visibilityState || 'visible' });
      }, false);
      window.addEventListener('resize', function () { setTimeout(function () { tellPainted(true, ''); }, 120); }, false);
    } catch (e) {}

    bootRest();
  }

  /* 나머지 준비 — 한 곳이 실패해도 화면과 '그렸다' 신호에는 영향이 없다. */
  function bootRest() {
    try {
      /* 바탕화면 아이콘·파일을 달력 위로 끌어다 놓아도 사이트로 이동하지 않게 막는다.
         (호스트의 AllowExternalDrop=FALSE + 주소 이동 차단의 3차 방어) */
      ['dragenter', 'dragover', 'dragleave', 'drop'].forEach(function (n) {
        window.addEventListener(n, function (e) { e.preventDefault(); e.stopPropagation(); }, true);
      });

      if (window.chrome && chrome.webview && chrome.webview.addEventListener) {
        chrome.webview.addEventListener('message', onHostMessage);
      }

      ['opRange', 'opRangePop'].forEach(function (id) {
        var el = $(id);
        if (el) el.addEventListener('input', function (e) { setOpacity(Number(e.target.value)); });
      });
      if (window.ResizeObserver) new ResizeObserver(onResize).observe($('grid'));

      document.addEventListener('click', onClick, false);
      document.addEventListener('keydown', onKey, false);
      ['pointerup', 'pointerdown', 'wheel', 'keyup'].forEach(function (n) {
        window.addEventListener(n, askFrameRepaint, true);
      });
      postGpu();
      window.addEventListener('resize', onResize, false);
      if ($('evForm')) $('evForm').addEventListener('submit', function (ev) { ev.preventDefault(); saveForm(); });

      if (window.matchMedia) {
        var mq = window.matchMedia('(prefers-color-scheme: dark)');
        if (mq.addEventListener) mq.addEventListener('change', applyTheme);
      }

      pushCache();
      post({ t: 'state-request' });     /* 창이 기억한 투명도·글자 크기를 바로 받아 온다 */

      if (sess()) {
        setSync('synced');
        syncNow(false);
        startPullTimer();
        window.addEventListener('focus', function () { syncNow(false); });
      } else {
        setSync('local');
      }

      if (document.fonts && document.fonts.ready) document.fonts.ready.then(renderCalendar);
      setTimeout(renderCalendar, 60);
    } catch (e) {
      reportErr('setup: ' + ((e && e.message) ? e.message : String(e)), 'setup');
    }
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', boot);
  else boot();
  /* 검사(E2E)에서 쓰는 최소 노출 */
  window.__dcWidget = {
    version: VERSION,
    state: function () { return { view: view, prefs: prefs, dev: dev, host: host, dirty: dirty, syncState: syncState }; },
    doc: function () { return doc; },
    instances: instancesFor,
    openSettings: openSettings,
    sync: function () { return syncNow(true); },
    /* v1.0.5 검사용 — 일정관리 앱·일정수첩과 같은 색·막대 규칙 */
    palette: function () { return EVENT_CATEGORY_PALETTE.slice(); },
    tones: function (dark) { return dark ? EVENT_CATEGORY_TONES.dark : EVENT_CATEGORY_TONES.light; },
    categoryColor: function (k) { return sEventCategoryColor(k); },
    pillFill: function (hex) { return sPillFill(hex); },
    isPill: function (ev, spanDays) { return sIsPillEvent(ev, spanDays); },
    luminance: function (hex) { return sHexLuminance(hex); }
  };
})();
