/*
 * 우리 둘 Android 브리지 (app v1.1.25)
 *
 * 웹앱(index.html)은 손대지 않고 앱에서만 필요한 동작을 덧붙인다.
 * MainActivity 가 페이지 로드가 끝날 때마다 아래 파일을 그대로 실행한다.
 *  - **기기 ID(v1.1.8)**: 네이티브가 가진 기기 고유 ID 를 웹앱에 넘겨 한 기기 = 한 deviceId 로 맞춘다.
 *  - **상대방 업데이트 알림(v1.1.11)**: FCM 푸시 수신 토글·권한 상태를 웹 설정 카드와 연결한다.
 *  - Google 연결(v1.1.12): 웹앱이 만든 Authorization Code Flow 주소를 기본 브라우저로 열고,
 *    돌아온 code 를 웹앱에 돌려준다(교환은 Edge Function, 앱에는 client_secret 없음)
 *  - 사진 다운로드·JSON 내보내기: WebView blob 대신 기기 저장소(Pictures/Download)에 저장
 *  - 뒤로 가기: 웹앱이 한 겹씩 닫게 넘긴다(라이트박스 → 모달·시트 → 사진 달 폴더).
 *    웹앱이 처리하지 못했을 때만 아래의 시트 닫기 목록으로 보완한다.
 *  - 설정 화면: 웹 버전 바로가기 / 주소 복사 / Google 리디렉션 주소 복사
 *  - **홈 화면 월간 위젯**: 앱의 일정·분류·D-day·하트를 앱 저장소로 밀어 위젯이 그리게 하고,
 *    위젯에서 날짜·`+`를 누르면 그 날짜/새 일정 화면으로 데려간다. 위젯 모양 설정 카드도 붙인다.
 *  - **홈 화면 D-day 위젯**: 같은 사본으로 D-day 만 크게 보여 준다. 표시할 D-day·파스텔톤 설정 카드를 붙인다.
 *  - **위젯 설정 열기(v1.1.5)**: 홈 화면에서 위젯을 길게 눌러 `설정` 을 누르면 그 위젯 카드로 데려간다.
 *    배경 투명도(0% 완전 투명·50% 반투명·100% 불투명)는 미리보기에서도 카드·알약까지 똑같이 반영된다.
 *
 * v1.1.0 의 Supabase 이메일 로그인은 웹앱이 직접 한다(앱은 관여하지 않는다).
 * 로그인 세션은 WebView 의 localStorage(jinhyun.couple.auth.v1)에 그대로 남는다.
 */
(function () {
  'use strict';
  var A = window.CoupleAndroid;
  if (!A || window.__coupleBridgeReady) return;
  window.__coupleBridgeReady = true;

  var pendingAuth = null;
  var VERSION = '';
  var WEB_URL = '';
  var REDIRECT_URI = '';
  try { VERSION = String(A.appVersion() || ''); } catch (e) {}
  try { WEB_URL = String(A.webUrl() || ''); } catch (e) {}
  try { REDIRECT_URI = String(A.redirectUri() || ''); } catch (e) {}

  /* ───────────── ⓪ 기기 ID · 상대방 업데이트 알림 (v1.1.8 / v1.1.11) ───────────── */
  /* 웹앱이 부팅 때도 네이티브 ID 를 채택하지만, 다시 한 번 맞춰 둔다(설정 카드가 바뀐 이름으로 그려지게). */
  try {
    var nativeDeviceId = String(A.deviceId ? (A.deviceId() || '') : '');
    var nativeDeviceName = String(A.deviceName ? (A.deviceName() || '') : '');
    if (nativeDeviceId && window.App && App.adoptDeviceId) App.adoptDeviceId(nativeDeviceId, nativeDeviceName, 'android');
  } catch (e) {}

  /* 설정 카드가 읽는 알림 상태·토글. 네이티브가 FCM 토큰 등록/중지를 맡는다. */
  window.CoupleNotify = {
    state: function () {
      try { return String(A.notifyState ? (A.notifyState() || '{}') : '{}'); } catch (e) { return '{}'; }
    },
    set: function (on) {
      var next = '{}';
      try { next = String(A.setUpdateNotify ? (A.setUpdateNotify(!!on) || '{}') : '{}'); } catch (e) { next = '{}'; }
      return next;
    },
    ask: function () {
      try { if (A.requestNotifyPermission) A.requestNotifyPermission(); } catch (e) {}
    }
  };

  function toast(message) {
    try { A.toast(String(message == null ? '' : message)); } catch (e) {}
  }

  function closeSheet(id, action) {
    var el = document.getElementById(id);
    if (!el || el.hidden) return false;
    try {
      if (window.App && App._actions && App._actions[action]) { App._actions[action](); return true; }
    } catch (e) {}
    el.hidden = true;
    return true;
  }

  /** 연결이 끝나면 📸 사진 탭으로 데려간다(설정 시트가 열려 있으면 닫고). */
  function goPhotos() {
    try {
      closeSheet('settingsSheet', 'close-settings');
      if (window.App && App.setTab) { App.setTab('photos'); }
      if (window.App && App.renderAll) { App.renderAll(); }
    } catch (e) {}
  }

  function injectToken(token) {
    if (!token || !token.value) return false;
    var t = {
      value: String(token.value),
      exp: +token.exp || (Date.now() + 3600 * 1000),
      scope: String(token.scope || '')
    };
    try {
      App.test.setToken(t);
      return true;
    } catch (e) {
      try { Drive.setToken(t); return true; } catch (e2) { return false; }
    }
  }

  function parse(json) {
    try { return JSON.parse(String(json || '{}')); } catch (e) { return {}; }
  }

  /* ───────────────────────── ① Google 연결 ───────────────────────── */
  if (window.Drive && typeof window.Drive.connect === 'function') {
    var drive = window.Drive;

    /* v1.1.12 · 웹앱이 만든 Authorization Code Flow 주소를 기본 브라우저로 연다.
       웹앱의 connect() 는 PKCE·state·redirect_uri 를 만들고 openAuth(url) 로 넘겨 준다.
       앱은 브라우저를 열고 돌아온 `?code=…&state=…` 를 그대로 resolve 한다 — 코드 교환은
       웹앱이 Edge Function(google-drive-oauth)으로 한다(앱에는 client_secret 이 없다). */
    var webConnect = drive.connect;
    drive.connect = function (clientId, opts) {
      var o = Object.assign({}, opts || {});
      if (REDIRECT_URI) o.redirectUri = REDIRECT_URI;
      if (typeof A.startGoogleAuthUrl !== 'function') {
        /* 예전 앱(≤v1.1.11)이면 내장 방식(Implicit Flow)으로 되돌아간다. */
        var cid = String(clientId || '').trim();
        var scope = String(o.scope || 'https://www.googleapis.com/auth/drive');
        if (pendingAuth) {
          try { pendingAuth.reject(new Error('이미 Google 연결을 진행 중이에요')); } catch (e) {}
          pendingAuth = null;
        }
        return new Promise(function (resolve, reject) {
          pendingAuth = { resolve: resolve, reject: reject };
          try { A.startGoogleAuth(cid, scope); } catch (e) { pendingAuth = null; reject(new Error('Google 연결을 시작하지 못했어요')); }
        });
      }
      o.openAuth = function (url, meta) {
        if (pendingAuth) {
          try { pendingAuth.reject(new Error('이미 Google 연결을 진행 중이에요')); } catch (e) {}
        }
        return new Promise(function (resolve, reject) {
          pendingAuth = { resolve: resolve, reject: reject };
          try {
            A.startGoogleAuthUrl(String(url || ''), String((meta && meta.state) || ''));
          } catch (e) {
            pendingAuth = null;
            reject(new Error('Google 연결을 시작하지 못했어요'));
          }
        });
      };
      try {
        return webConnect.call(drive, clientId, o).then(function (res) {
          goPhotos();
          return res;
        });
      } catch (e) {
        return Promise.reject(e);
      }
    };

    /* 사진 다운로드는 앱이 토큰을 달아 직접 받아 저장한다(blob 은 저장소로 떨어지지 않는다) */
    var webDownload = drive.download;
    drive.download = function (fileId, name) {
      var id = String(fileId || '');
      if (id) {
        try {
          A.downloadDriveFile(id, String(name || 'photo'));
          return Promise.resolve(true);
        } catch (e) {}
      }
      return webDownload.apply(drive, arguments);
    };
  }

  /* ─────────────── ② JSON 내보내기 등 blob 다운로드 ─────────────── */
  function saveBlobUrl(url, name) {
    fetch(url).then(function (res) { return res.blob(); }).then(function (blob) {
      var reader = new FileReader();
      reader.onload = function () {
        try {
          A.saveDataUrl(String(name), String(blob.type || ''), String(reader.result || ''));
        } catch (e) {
          toast('파일을 저장하지 못했어요');
        }
      };
      reader.onerror = function () { toast('파일을 저장하지 못했어요'); };
      reader.readAsDataURL(blob);
    }).catch(function () { toast('파일을 저장하지 못했어요'); });
  }

  try {
    if (window.HTMLAnchorElement && HTMLAnchorElement.prototype) {
      var originalClick = HTMLAnchorElement.prototype.click;
      HTMLAnchorElement.prototype.click = function () {
        var href = String(this.href || '');
        var name = this.getAttribute('download');
        if (name && /^blob:/i.test(href)) {
          saveBlobUrl(href, name);
          return;
        }
        return originalClick.apply(this, arguments);
      };
    }
  } catch (e) {}

  /* ───────────────────────── ③ 뒤로 가기 ───────────────────────── */
  /* v1.1.13 · 우선순위는 웹앱이 정한다(window.__coupleBackStep).
     라이트박스 → 모달·바텀시트(설정·검색 포함) → 사진 탭의 열린 달 폴더 순으로 한 겹만 닫는다.
     웹앱이 없거나 처리하지 못했을 때만 아래 시트 닫기로 보완한다. */
  window.__handleCoupleBack = function () {
    try {
      if (typeof window.__coupleBackStep === 'function' && window.__coupleBackStep()) return true;
    } catch (e) {}
    try {
      if (closeSheet('modal', 'close-modal')) return true;
      if (closeSheet('lightbox', 'lb-close')) return true;
      if (closeSheet('searchSheet', 'close-search')) return true;
      if (closeSheet('settingsSheet', 'close-settings')) return true;
    } catch (e) {}
    return false;
  };

  /* ───────────────── ④ 앱 → 웹 으로 돌려주는 결과 ───────────────── */
  window.CoupleDroid = {
    /** 사용자가 'Google 연결'을 눌러 시작한 승인의 결과 */
    onAuth: function (json) {
      var r = parse(json);
      var p = pendingAuth;
      pendingAuth = null;
      var token = r && r.token;
      if (r && r.ok && token && token.value && injectToken(token)) {
        goPhotos();
        if (p) {
          try { p.resolve({ connected: true, exp: +token.exp || 0 }); } catch (e) {}
        } else {
          toast('Google에 연결했어요');
        }
      } else {
        var msg = (r && r.error) || 'Google 연결을 하지 못했어요';
        if (p) { try { p.reject(new Error(msg)); } catch (e) {} } else { toast(msg); }
      }
    },

    /**
     * v1.1.12 · 승인 화면에서 돌아온 결과(Authorization Code Flow).
     * { ok:true, mode:'code', query:'?code=…&state=…', redirectUri } — 웹앱의 connect() 가
     * 이 문자열을 받아 Edge Function 으로 교환한다. 실패면 이유를 그대로 전한다.
     */
    onAuthCode: function (json) {
      var r = parse(json);
      var p = pendingAuth;
      pendingAuth = null;
      if (r && r.ok && r.query) {
        if (p) { try { p.resolve(String(r.query)); } catch (e) {} }
        return;
      }
      var msg = (r && r.error) || 'Google 연결을 하지 못했어요';
      if (p) { try { p.reject(new Error(msg)); } catch (e) {} } else { toast(msg); }
    },

    /** 앱을 다시 켰을 때 남아 있던 토큰을 조용히 되살린다(로그인 창 없음) */
    onToken: function (json) {
      var r = parse(json);
      var token = r && r.token;
      if (token && token.value && injectToken(token)) {
        try { App.renderAll(); } catch (e) {}
      }
    },

    /** 위젯에서 온 요청 — 날짜 칸 / `+` / `연월` / `D-day` / `↻`. */
    onWidgetRequest: function (json) {
      var r = parse(json);
      var type = String(r.type || '');
      var date = String(r.date || '');
      if (type === 'day' || type === 'add') {
        selectDay(date);
        pushWidgetState(true);
        if (type === 'add') {
          try { App.openEventModal(date ? { date: date } : {}); } catch (e) {}
        }
      } else if (type === 'calendar') {
        try { App.setTab('calendar'); App.renderAll(); } catch (e) {}
      } else if (type === 'dday') {
        openDday();
      } else if (type === 'settings') {
        openWidgetSettings(String(r.section || 'month'));
      } else if (type === 'sync') {
        try { App.sync.now(); } catch (e) {}
        setTimeout(function () { pushWidgetState(true); }, 1500);
      }
    },

    onSaved: function (message) {
      if (message) toast(message);
    },

    /**
     * 내비게이션 바 높이(CSS px) — 앱이 WebView 를 화면 아래 끝까지 늘려 두고
     * 이 값만큼만 웹앱이 비우게 한다. 하단 탭 바 배경이 화면 끝까지 이어지고
     * 아이콘은 제스처 바 위에 앉는다.
     */
    onInsets: function (json) {
      var r = parse(json);
      var px = Number(r && r.bottom);
      if (!isFinite(px) || px < 0) px = 0;
      try {
        document.documentElement.style.setProperty('--app-bottom-inset', px + 'px');
      } catch (e) {}
    }
  };

  function selectDay(date) {
    try {
      if (date && /^\d{4}-\d{2}-\d{2}$/.test(date)) {
        App.ui.selected = date;
        App.ui.calY = +date.slice(0, 4);
        App.ui.calM = +date.slice(5, 7) - 1;
      }
    } catch (e) {}
    try { App.setTab('calendar'); App.renderAll(); } catch (e) {}
  }

  /** D-day 위젯을 눌렀을 때 — 앱 위쪽 `우리의 D-DAY` 자리로 데려간다. */
  function openDday() {
    try { App.setTab('calendar'); App.renderAll(); } catch (e) {}
    try {
      var wrap = document.querySelector('.dday-wrap');
      if (wrap && wrap.scrollIntoView) wrap.scrollIntoView({ block: 'start', behavior: 'smooth' });
    } catch (e) {}
  }

  /**
   * 홈 화면에서 위젯을 **길게 눌러 `설정`** 을 누르면(또는 새 위젯을 추가할 때) 부른다.
   * `⚙ 설정` 을 열고 그 위젯 카드로 스크롤한 뒤 잠깐 강조한다.
   */
  function openWidgetSettings(section) {
    var id = String(section) === 'dday' ? 'coupleDdayCard' : 'coupleWidgetCard';
    try {
      var btn = document.getElementById('settingsBtn');
      if (btn) btn.click();
    } catch (e) {}
    var tries = 0;
    (function land() {
      tries += 1;
      var box = document.getElementById('settingsBody');
      var el = document.getElementById(id);
      if (!el && box && tries <= 6) {
        try { decorateSettings(); } catch (e) {}
        el = document.getElementById(id);
      }
      if (!el) {
        if (tries <= 10) setTimeout(land, 90);
        return;
      }
      try { el.scrollIntoView({ block: 'start', behavior: 'smooth' }); } catch (e) {}
      try {
        el.style.transition = 'box-shadow .25s';
        el.style.boxShadow = '0 0 0 3px #d97b90';
        setTimeout(function () { try { el.style.boxShadow = 'none'; } catch (e) {} }, 1800);
      } catch (e) {}
    })();
    toast(String(section) === 'dday' ? 'D-day 위젯 설정을 열었어요' : '달력 위젯 설정을 열었어요');
  }

  /* ───────────────── ⑤ 설정 화면: 웹 버전 · 앱 정보 ───────────────── */
  function decorateSettings() {
    var box = document.getElementById('settingsBody');
    /* v1.1.11 · 알림 카드는 네이티브 상태(FCM 토큰·권한)로 다시 그린다. */
    try { if (window.App && App.refreshNotifyCard) App.refreshNotifyCard(); } catch (e) {}
    if (!box || box.querySelector('#coupleAppCard')) { decorateWidgetCard(); return; }
    var cards = box.querySelectorAll('.sheet-card');
    for (var i = 0; i < cards.length; i++) {
      var h = cards[i].querySelector('h3');
      if (!h) continue;
      if (h.textContent.indexOf('홈 화면에 추가') < 0) continue;
      cards[i].id = 'coupleAppCard';
      cards[i].innerHTML =
        '<h3>🌐 웹 버전 · 앱 정보</h3>' +
        '<p class="sheet-sub">PC나 다른 기기에서는 웹 버전을 열어 같은 내용을 볼 수 있어요.</p>' +
        '<div class="btn-row">' +
        '<button class="ghost-btn" type="button" data-couple-act="web-open">웹 버전 열기</button>' +
        '<button class="ghost-btn" type="button" data-couple-act="web-copy">주소 복사</button>' +
        '</div>' +
        '<div class="btn-row" style="margin-top:8px">' +
        '<button class="ghost-btn" type="button" data-couple-act="redirect-copy">Google 리디렉션 주소 복사</button>' +
        '</div>' +
        '<p class="settings-note">우리 둘 Android v' + VERSION + ' · ' + WEB_URL + '</p>' +
        '<p class="settings-note">사진(Google Drive)을 쓰려면 Google Cloud 콘솔 → 사용자 인증 정보 → OAuth 클라이언트의 ' +
        '<b>승인된 리디렉션 URI</b>에 <b>' + REDIRECT_URI + '</b> 가 등록되어 있어야 해요. 앱이 그 주소로 승인 결과를 받습니다.</p>';
      decorateWidgetCard();
      return;
    }
    decorateWidgetCard();
  }

  /* ────────────── ⑥ 홈 화면 월간 위젯: 자료 밀기 + 설정 카드 ────────────── */

  var widgetStyle = { transparency: 100, font: 'normal', theme: 'system', textColor: 'auto' };
  var lastSnapshot = '';
  var widgetTimer = null;

  function loadWidgetStyle() {
    // 카드를 다시 그릴 때는 배경화면 판정도 새로 잰다(배경화면을 바꾼 뒤 설정을 열면 바로 반영).
    wallpaperEnvCache = null;
    try {
      var raw = A.widgetStyle ? A.widgetStyle() : '';
      var s = parse(raw);
      if (s && typeof s === 'object') {
        widgetStyle = {
          transparency: typeof s.transparency === 'number' ? s.transparency : 100,
          font: String(s.font || 'normal'),
          theme: String(s.theme || 'system'),
          textColor: String(s.textColor || 'auto')
        };
      }
    } catch (e) {}
  }

  function plainList(list, mapper) {
    var out = [];
    var src = list && list.length ? list : [];
    for (var i = 0; i < src.length; i += 1) {
      try { var item = mapper(src[i]); if (item) out.push(item); } catch (e) {}
      if (out.length >= 600) break;
    }
    return out;
  }

  /** 위젯이 그릴 자료 — 일정·분류·D-day·하트만 골라 앱으로 보낸다. */
  function widgetSnapshot() {
    var s = null;
    try { s = window.App && App.state ? App.state() : null; } catch (e) {}
    if (!s) return null;
    return {
      v: 1,
      savedAt: new Date().toISOString(),
      updatedAt: (s.meta && s.meta.updatedAt) || '',
      cats: plainList(s.cats, function (c) {
        if (!c || !c.key) return null;
        return { key: String(c.key), label: String(c.label || ''), emoji: String(c.emoji || ''), color: String(c.color || '') };
      }),
      events: plainList(s.events, function (e) {
        if (!e || !e.date || !e.title) return null;
        return {
          id: String(e.id || ''), date: String(e.date), end: String(e.end || ''),
          time: String(e.time || ''), title: String(e.title), cat: String(e.cat || 'etc')
        };
      }),
      ddays: plainList(s.ddays, function (d) {
        if (!d || !d.date) return null;
        return {
          id: String(d.id || ''), date: String(d.date), mode: String(d.mode || 'until'),
          repeat: String(d.repeat || 'none'), label: String(d.label || ''), emoji: String(d.emoji || ''),
          pinned: !!d.pinned
        };
      }),
      hearts: (s.hearts && typeof s.hearts === 'object') ? s.hearts : {}
    };
  }

  function pushWidgetState(force) {
    if (!A.pushWidgetState) return;
    var payload = widgetSnapshot();
    if (!payload) return;
    var json = JSON.stringify(payload);
    if (!force && json === lastSnapshot) return;
    lastSnapshot = json;
    try { A.pushWidgetState(json); } catch (e) {}
  }

  function pushWidgetAuth() {
    if (!A.pushWidgetAuth) return;
    try {
      var raw = window.localStorage.getItem('jinhyun.couple.auth.v1');
      if (!raw) { A.pushWidgetAuth(''); return; }
      var s = JSON.parse(raw) || {};
      A.pushWidgetAuth(JSON.stringify({
        access_token: String(s.access_token || ''),
        refresh_token: String(s.refresh_token || ''),
        user_id: String(s.user_id || ''),
        expires_at: Number(s.expires_at) || 0,
        email: String(s.email || '')
      }));
    } catch (e) {}
  }

  /** 웹앱이 저장할 때마다 위젯 자료를 새로 밀어 준다(일정·분류·D-day·하트 변경 → 위젯 즉시 갱신). */
  function hookStorage() {
    try {
      var proto = window.Storage && Storage.prototype;
      if (!proto || proto.__coupleHooked) return;
      proto.__coupleHooked = true;
      var rawSet = proto.setItem;
      var rawRemove = proto.removeItem;
      proto.setItem = function (key, value) {
        rawSet.apply(this, arguments);
        try {
          if (key === 'jinhyun.couple.v1') { setTimeout(function () { pushWidgetState(true); }, 80); }
          if (key === 'jinhyun.couple.auth.v1') { setTimeout(pushWidgetAuth, 80); }
        } catch (e) {}
      };
      proto.removeItem = function (key) {
        rawRemove.apply(this, arguments);
        try {
          if (key === 'jinhyun.couple.auth.v1') { setTimeout(pushWidgetAuth, 80); }
          if (key === 'jinhyun.couple.v1') { setTimeout(function () { pushWidgetState(true); }, 80); }
        } catch (e) {}
      };
      // '전부 비우기' 처럼 저장소를 통째로 지우는 경우도 있다.
      if (proto.clear) {
        var rawClear = proto.clear;
        proto.clear = function () {
          rawClear.apply(this, arguments);
          try { setTimeout(function () { pushWidgetState(true); pushWidgetAuth(); }, 80); } catch (e) {}
        };
      }
    } catch (e) {}
  }

  /** 앱이 화면에 보이는 동안 가끔 한 번 더 확인한다(저장을 거치지 않는 변경까지). */
  function startWidgetPoller() {
    if (widgetTimer) return;
    widgetTimer = setInterval(function () {
      try {
        if (document.visibilityState && document.visibilityState !== 'visible') return;
      } catch (e) {}
      pushWidgetState(false);
      pushWidgetAuth();
    }, 8000);
  }

  function esc(s) {
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }

  var FONT_STEPS = [['small', '작게'], ['normal', '보통'], ['large', '크게'], ['xlarge', '아주 크게']];
  var THEMES = [['system', '시스템'], ['light', '라이트'], ['dark', '다크']];
  var COLORS = [['auto', '자동'], ['white', '흰색'], ['black', '검정']];
  /* 100% 가 **불투명**이다. 0% 를 "투명도 0"으로 오해하지 않게 숫자 아래에 말을 붙인다(v1.1.5). */
  var TRANSPARENCY = [[0, '0%', '완전 투명'], [50, '50%', '반투명'], [100, '100%', '불투명']];
  var TRANSPARENCY_NOTE = '0% = 배경 없이 배경화면이 그대로 · 100% = 꽉 찬 카드';

  function widgetStyleChoices(key, options, current, act) {
    act = act || 'widget-style';
    // 선택지가 한 줄에 고르게 놓이도록 격자로 그린다(3개는 3칸, 4개는 2×2).
    var html = '<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(78px,1fr));gap:6px;margin:0 0 2px">';
    for (var i = 0; i < options.length; i += 1) {
      var value = options[i][0];
      var label = options[i][1];
      var caption = options[i][2];
      var on = String(current) === String(value);
      html += '<button class="ghost-btn" type="button" data-couple-act="' + act + '"' +
        ' data-key="' + esc(key) + '" data-value="' + esc(value) + '"' +
        ' style="min-height:34px;padding:6px 8px;line-height:1.15;' +
        (on ? 'border-color:#d97b90;color:#c05f78;font-weight:800;background:#ffedf1;' : '') +
        '"><span style="font-size:12.5px;font-weight:800">' + esc(label) + '</span>' +
        (caption ? '<span style="display:block;font-size:9.5px;font-weight:600;opacity:.7;margin-top:1px">' +
          esc(caption) + '</span>' : '') +
        '</button>';
    }
    return html + '</div>';
  }

  /* ── 미리보기 색 도우미 — 실제 위젯(DdayWidgetProvider)과 같은 규칙을 눈으로 보이게 ── */

  /** `#251e4c` + 알파 → `rgba(37,30,76,.45)`. */
  function rgbaHex(hex, alpha) {
    var h = String(hex || '').replace('#', '');
    if (h.length === 3) h = h[0] + h[0] + h[1] + h[1] + h[2] + h[2];
    var n = parseInt(h, 16);
    if (!isFinite(n)) return 'rgba(255,255,255,' + alpha + ')';
    return 'rgba(' + ((n >> 16) & 255) + ',' + ((n >> 8) & 255) + ',' + (n & 255) + ',' + alpha + ')';
  }

  /** 한 색을 그라데이션 한 겹으로 — `background-image` 에는 색을 바로 못 쓴다. */
  function solidLayer(color) {
    return 'linear-gradient(' + color + ',' + color + ')';
  }

  /** 투명도 0%(완전 투명)일 때 비치는 바탕 — 테마에 맞춰 어두운/밝은 빗금. */
  function hatchOf(dark) {
    return dark
      ? 'repeating-linear-gradient(45deg,#2d2536,#2d2536 8px,#241d2b 8px,#241d2b 16px)'
      : 'repeating-linear-gradient(45deg,#f7eee9,#f7eee9 8px,#f1e5df 8px,#f1e5df 16px)';
  }

  /** [under] 위에 [color] 를 [alpha] 만큼 얹은 배경(겹). 0이면 그대로, 1이면 꽉 찬 색. */
  function over(color, alpha, under) {
    if (alpha <= 0) return under;
    if (alpha >= 1) return solidLayer(color);
    return solidLayer(rgbaHex(color, alpha)) + ',' + under;
  }

  /** 위젯 설정의 투명도(0/50/100) → 미리보기 알파. 실제 위젯: 바깥 50%=0.72, 카드 50%=0.45, 알약 50%=0.55. */
  function alphaOf(percent, half) {
    if (percent === 0) return 0;
    return percent === 50 ? half : 1;
  }

  /*
   * 미리보기의 바탕 톤 — 실제 위젯(WidgetColors.isDark)과 같은 규칙이다(v1.1.7).
   *  - 글자색을 흰색/검정으로 직접 골랐으면 그 색에 맞는 톤
   *  - 테마가 라이트/다크면 그 테마
   *  - 테마 `시스템` + 배경 `0%(완전 투명)` + `자동` 이면 **실제 배경화면 밝기**(위젯이 잰 값)
   *  - 그 밖의 시스템은 기기 다크 모드
   */
  function previewDark(theme, textColor, transparency) {
    if (textColor === 'white') return true;
    if (textColor === 'black') return false;
    if (theme === 'dark') return true;
    if (theme === 'light') return false;
    if (Number(transparency) === 0) {
      var env = wallpaperEnv();
      if (env && typeof env.dark === 'boolean') return !!env.dark;
    }
    try { return !!(window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches); } catch (e) { return false; }
  }

  /** 위젯이 잰 배경화면 판정(앱이 알려 준 값) — 카드 한 장 그리는 동안만 기억한다. */
  var wallpaperEnvCache = null;
  function wallpaperEnv() {
    if (wallpaperEnvCache) return wallpaperEnvCache;
    var env = {};
    try {
      var raw = A.widgetEnv ? A.widgetEnv() : '';
      env = parse(raw) || {};
    } catch (e) { env = {}; }
    wallpaperEnvCache = env;
    return env;
  }

  /** 설정 카드의 진단 한 줄 — 왜 이 글자색이 나오는지. */
  function wallpaperNote(style) {
    if (Number(style.transparency) !== 0 || style.theme !== 'system' || style.textColor !== 'auto') return '';
    var env = wallpaperEnv();
    if (!env || env.known !== true) {
      return '<p class="settings-note">지금 배경화면 밝기를 읽지 못해 기기 다크 모드를 따릅니다. ' +
        '글자가 묻히면 <b>테마: 다크</b> 또는 <b>글자색: 흰색</b>을 골라 주세요.</p>';
    }
    var pct = Math.round((Number(env.brightness) || 0) * 100);
    var how = env.source === 'bitmap' ? '배경화면 사진 표본' : '배경화면 대표색·힌트';
    return '<p class="settings-note">지금 배경화면은 <b>' +
      (env.dark ? '어두워서 글자를 흰색으로' : '밝아서 글자를 짙게') +
      '</b> 그립니다 · 평균 밝기 ' + pct + '% (' + how + ')</p>';
  }

  function widgetPreview() {
    var dark = previewDark(widgetStyle.theme, widgetStyle.textColor, widgetStyle.transparency);
    var ink = widgetStyle.textColor === 'white' ? '#ffffff'
      : widgetStyle.textColor === 'black' ? '#2a2226'
        : (dark ? '#f6ecf2' : '#4c3c43');
    var sub = widgetStyle.textColor === 'white' ? 'rgba(255,255,255,.82)'
      : widgetStyle.textColor === 'black' ? 'rgba(42,34,38,.8)'
        : (dark ? '#d6c5ce' : '#6c5a62');
    var bg = dark ? '#251e2c' : '#fffdfb';
    // 투명도 0% 면 **테마에 맞는 빗금**(어두운 테마 → 어두운 빗금)이라 흰 글자도 읽힌다.
    var alpha = alphaOf(widgetStyle.transparency, 0.72);
    var scale = widgetStyle.font === 'small' ? 0.85 : widgetStyle.font === 'large' ? 1.15 : widgetStyle.font === 'xlarge' ? 1.3 : 1;
    var box = 'border-radius:16px;padding:9px 10px;border:1px solid ' + (dark ? 'rgba(255,255,255,.10)' : 'rgba(74,52,60,.10)') + ';';
    box += 'background-color:transparent;background-image:' + over(bg, alpha, hatchOf(dark)) + ';';

    var chip = dark ? 'rgba(244,163,182,.45)' : 'rgba(244,163,182,.55)';
    return '<div style="' + box + 'margin:2px 0 12px">' +
      '<div style="display:flex;align-items:center;gap:6px">' +
      '<span style="color:' + ink + ';font-weight:800;font-size:' + (12 * scale).toFixed(1) + 'px">‹ 2026년 12월 ›</span>' +
      '<span style="color:' + sub + ';font-size:10px;margin-left:auto">오늘 · ↻</span>' +
      '</div>' +
      '<div style="display:flex;gap:4px;margin:7px 0 6px">' +
      '<span style="background:' + chip + ';color:' + ink + ';border-radius:9px;padding:1px 7px;font-size:10px">전체</span>' +
      // 선택되지 않은 분류 칩 — 다크는 **어두운 반투명**, 라이트는 옅은 흰색(실제 위젯과 같은 톤).
      '<span style="background:' + (dark ? 'rgba(51,40,53,.45)' : 'rgba(255,255,255,.55)') +
        ';color:' + sub + ';border-radius:9px;padding:1px 7px;font-size:10px">데이트</span>' +
      '</div>' +
      '<div style="display:grid;grid-template-columns:repeat(7,1fr);gap:2px;color:' + ink + ';font-size:' + (10 * scale).toFixed(1) + 'px;text-align:center">' +
      '<span style="color:' + sub + '">일</span><span>월</span><span>화</span><span>수</span><span>목</span><span>금</span><span style="color:' + sub + '">토</span>' +
      '<span>7</span><span>8</span><span>9</span><span>10</span><span>11</span><span>12</span><span>13</span>' +
      '<span style="background:rgba(244,163,182,.28);border-radius:5px">14</span>' +
      '<span>15</span><span>16</span><span>17</span><span>18</span><span>19</span><span>20</span>' +
      '</div>' +
      '<div style="display:flex;gap:3px;margin-top:5px">' +
      '<span style="flex:1;background:' + chip + ';border-radius:5px;height:9px"></span>' +
      '<span style="color:#d1687a;font-size:9px">🩷🩷</span>' +
      '</div>' +
      '</div>';
  }

  function decorateWidgetCard() {
    var box = document.getElementById('settingsBody');
    if (!box) return;
    var old = document.getElementById('coupleWidgetCard');
    if (old) old.parentNode.removeChild(old);
    loadWidgetStyle();
    var card = document.createElement('div');
    card.className = 'sheet-card';
    card.id = 'coupleWidgetCard';
    card.innerHTML =
      '<h3>🗓 홈 화면 월간 달력 위젯</h3>' +
      '<p class="sheet-sub">홈 화면 위젯 모양을 여기서 맞춰요. 누르면 위젯에 <b>바로</b> 반영됩니다.</p>' +
      widgetPreview() +
      wallpaperNote(widgetStyle) +
      '<p class="settings-note" style="margin:2px 0 4px"><b>배경 투명도</b> · ' + esc(TRANSPARENCY_NOTE) + '</p>' +
      widgetStyleChoices('transparency', TRANSPARENCY, widgetStyle.transparency) +
      '<p class="settings-note" style="margin:10px 0 4px"><b>글자 크기</b></p>' +
      widgetStyleChoices('font', FONT_STEPS, widgetStyle.font) +
      '<p class="settings-note" style="margin:10px 0 4px"><b>테마</b></p>' +
      widgetStyleChoices('theme', THEMES, widgetStyle.theme) +
      '<p class="settings-note" style="margin:10px 0 4px"><b>글자색</b></p>' +
      widgetStyleChoices('textColor', COLORS, widgetStyle.textColor) +
      '<p class="settings-note" style="margin-top:10px">위젯 추가 — 홈 화면을 길게 누르기 → <b>위젯</b> → <b>우리 둘 월간 달력</b>. ' +
      '위젯을 <b>길게 눌러 설정</b>을 누르면 이 화면이 바로 열립니다. ' +
      '날짜를 누르면 그 날짜로, <b>＋</b>는 새 일정, <b>↻</b>는 서버 최신 내용과 맞춥니다.</p>';
    // 위젯 설정은 **설정 탭 맨 위**에 둔다 — v1.1.4 까지 아래쪽에 묻혀 찾기 어렵다는 피드백(v1.1.5).
    box.insertBefore(card, box.firstChild);
    decorateDdayCard();
  }

  /* ───────── ⑦ 홈 화면 D-day 위젯: 표시할 D-day · 파스텔톤 설정 ───────── */

  var ddayStyle = { transparency: 100, font: 'normal', theme: 'system', textColor: 'auto', pastel: true, pick: '' };

  function loadDdayStyle() {
    wallpaperEnvCache = null;
    try {
      var raw = A.ddayWidgetStyle ? A.ddayWidgetStyle() : '';
      var s = parse(raw);
      if (s && typeof s === 'object') {
        ddayStyle = {
          transparency: typeof s.transparency === 'number' ? s.transparency : 100,
          font: String(s.font || 'normal'),
          theme: String(s.theme || 'system'),
          textColor: String(s.textColor || 'auto'),
          pastel: s.pastel === undefined ? true : !!s.pastel,
          pick: String(s.pick || '')
        };
      }
    } catch (e) {}
  }

  /** 지금 앱에 있는 D-day 목록 — `표시할 D-day` 를 고르는 데 쓴다. */
  function ddayList() {
    var s = null;
    try { s = window.App && App.state ? App.state() : null; } catch (e) {}
    var src = (s && s.ddays) || [];
    var out = [];
    for (var i = 0; i < src.length && out.length < 40; i += 1) {
      var d = src[i];
      if (!d || !d.date) continue;
      out.push({
        id: String(d.id || ''),
        emoji: String(d.emoji || '💗'),
        label: String(d.label || '디데이'),
        pinned: !!d.pinned
      });
    }
    return out;
  }

  /** 설정 카드 안의 작은 D-day 위젯 미리보기. */
  function ddayPreview() {
    var dark = previewDark(ddayStyle.theme, ddayStyle.textColor, ddayStyle.transparency);
    var ink = ddayStyle.textColor === 'white' ? '#ffffff'
      : ddayStyle.textColor === 'black' ? '#2a2226'
        : (dark ? '#f6ecf2' : '#4c3c43');
    var sub = ddayStyle.textColor === 'white' ? 'rgba(255,255,255,.82)'
      : ddayStyle.textColor === 'black' ? 'rgba(42,34,38,.8)'
        : (dark ? '#d6c5ce' : '#6c5a62');
    var scale = ddayStyle.font === 'small' ? 0.85 : ddayStyle.font === 'large' ? 1.15 : ddayStyle.font === 'xlarge' ? 1.3 : 1;
    /* 바탕 → D-day 카드 → 알약 순서로 **같은 투명도**를 겹쳐 그린다(실제 위젯과 같은 규칙).
       0%(완전 투명)면 셋 다 사라져 배경화면(빗금) 위에 글자만 남는다 — v1.1.4 는 카드가 흰색으로 남아
       흰 글자가 사라졌다. */
    var outer = ddayStyle.pastel
      ? (dark ? '#332a3c' : '#fdf6f9')
      : (dark ? '#251e2c' : '#fffdfb');
    var outerAlpha = alphaOf(ddayStyle.transparency, 0.72);
    var heroTone = ddayStyle.pastel
      ? (dark ? '#3d2e40' : '#fbf0f6')
      : (dark ? '#2a2230' : '#ffffff');
    var heroAlpha = alphaOf(ddayStyle.transparency, 0.45);
    var pillAlpha = alphaOf(ddayStyle.transparency, 0.55);
    var pillTone = ddayStyle.pastel ? '#f4a3b6' : '#f1bcc9';
    // 겹 순서: 빗금(배경화면) → 바깥 바탕 → D-day 카드 → 알약.
    var outerLayers = over(outer, outerAlpha, hatchOf(dark));
    // 0%(완전 투명)이면 그 층은 **그리지 않는다**(`none`) — 카드가 없으면 바깥 바탕이, 알약이 없으면 카드가 그대로 비친다.
    var heroLayers = heroAlpha <= 0 ? 'none' : over(heroTone, heroAlpha, outerLayers);
    // 알약은 카드보다 조금 진한 강조색 — 파스텔이면 42%, 심플이면 16% 쪽으로 섞는다.
    var pillLayers = pillAlpha <= 0
      ? 'none'
      : over(pillTone, pillAlpha * (ddayStyle.pastel ? 0.42 : 0.16), heroLayers);
    var card = 'border-radius:16px;padding:10px 12px;border:1px solid ' +
      (dark ? 'rgba(255,255,255,.10)' : 'rgba(74,52,60,.10)') + ';';
    card += 'background-color:transparent;background-image:' + outerLayers + ';';
    var hero = 'border-radius:13px;padding:8px 10px;margin-top:6px;background-color:transparent;background-image:' +
      heroLayers + ';';
    var pill = 'border-radius:999px;background-color:transparent;background-image:' + pillLayers + ';';
    var list = ddayList();
    var item = null;
    for (var i = 0; i < list.length; i += 1) {
      if (ddayStyle.pick && list[i].id === ddayStyle.pick) { item = list[i]; break; }
    }
    // 고른 D-day 가 있을 때만 그 이름을 보여 준다(아니면 샘플 — 숫자·날짜는 모양용 샘플).
    var emoji = item ? item.emoji : '✈️';
    var label = item ? item.label : '겨울 여행';
    var pin = item && item.pinned ? ' 📌' : '';
    return '<div style="' + card + 'margin:2px 0 12px">' +
      '<div style="display:flex;align-items:center;gap:6px">' +
      '<span style="color:' + sub + ';font-size:10px">우리의 D-DAY</span>' +
      '<span style="color:' + sub + ';font-size:10px;margin-left:auto">↻</span>' +
      '</div>' +
      '<div style="' + hero + '">' +
      '<div style="display:flex;align-items:center;gap:5px">' +
      '<span style="font-size:' + (15 * scale).toFixed(1) + 'px">' + esc(emoji) + '</span>' +
      '<span style="color:' + ink + ';font-weight:800;font-size:' + (13 * scale).toFixed(1) + 'px">' +
      esc(label) + pin + '</span>' +
      '</div>' +
      '<div style="margin-top:5px">' +
      '<span style="display:inline-block;' + pill + 'color:' + ink +
      ';padding:1px 12px;font-weight:800;font-size:' + (22 * scale).toFixed(1) + 'px">D-23</span>' +
      '</div>' +
      '<div style="color:' + sub + ';font-size:' + (10 * scale).toFixed(1) + 'px;margin-top:4px">2026.12.29</div>' +
      '</div>' +
      '</div>';
  }

  /** `자동 · 핀 우선` + 앱의 D-day 칩. */
  function ddayPickChoices(current) {
    var items = [{ id: '', emoji: '✨', label: '자동 · 핀 우선' }].concat(ddayList());
    var html = '<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(98px,1fr));gap:6px;margin:0 0 2px">';
    for (var i = 0; i < items.length; i += 1) {
      var it = items[i];
      var on = String(current || '') === String(it.id);
      var text = it.id === '' ? it.label : (it.emoji + ' ' + it.label + (it.pinned ? ' 📌' : ''));
      html += '<button class="ghost-btn" type="button" data-couple-act="dday-pick"' +
        ' data-value="' + esc(it.id) + '" style="min-height:34px;padding:6px 8px;font-size:12.5px;' +
        (on ? 'border-color:#d97b90;color:#c05f78;font-weight:800;background:#ffedf1;' : '') +
        '">' + esc(text) + '</button>';
    }
    return html + '</div>';
  }

  function decorateDdayCard() {
    var box = document.getElementById('settingsBody');
    if (!box) return;
    var old = document.getElementById('coupleDdayCard');
    if (old && old.parentNode) old.parentNode.removeChild(old);
    loadDdayStyle();
    var hasDday = ddayList().length > 0;
    var card = document.createElement('div');
    card.className = 'sheet-card';
    card.id = 'coupleDdayCard';
    card.innerHTML =
      '<h3>🎯 홈 화면 D-day 위젯</h3>' +
      '<p class="sheet-sub">우리의 D-day 를 홈 화면에 크게 띄워요. 4×2 가 기본이고 키우면 2~3개까지 목록으로, <b>1×1</b> 까지 줄이면 제목과 숫자만 보여요. 위젯 목록에서 <b>우리 둘 D-day 1×1</b> 을 고르면 처음부터 한 칸짜리로 놓을 수도 있어요(v1.1.18). 누르면 <b>바로</b> 반영됩니다.</p>' +
      ddayPreview() +
      wallpaperNote(ddayStyle) +
      '<p class="settings-note" style="margin:2px 0 4px"><b>표시할 D-day</b>' + (hasDday ? '' : ' · 아직 D-day가 없어요') + '</p>' +
      ddayPickChoices(ddayStyle.pick) +
      '<p class="settings-note" style="margin:10px 0 4px"><b>파스텔톤</b></p>' +
      widgetStyleChoices('pastel', [[true, '파스텔'], [false, '심플']], ddayStyle.pastel, 'dday-style') +
      '<p class="settings-note" style="margin:10px 0 4px"><b>배경 투명도</b> · ' + esc(TRANSPARENCY_NOTE) + '</p>' +
      widgetStyleChoices('transparency', TRANSPARENCY, ddayStyle.transparency, 'dday-style') +
      '<p class="settings-note" style="margin:10px 0 4px"><b>글자 크기</b></p>' +
      widgetStyleChoices('font', FONT_STEPS, ddayStyle.font, 'dday-style') +
      '<p class="settings-note" style="margin:10px 0 4px"><b>테마</b></p>' +
      widgetStyleChoices('theme', THEMES, ddayStyle.theme, 'dday-style') +
      '<p class="settings-note" style="margin:10px 0 4px"><b>글자색</b></p>' +
      widgetStyleChoices('textColor', COLORS, ddayStyle.textColor, 'dday-style') +
      '<p class="settings-note" style="margin-top:10px">위젯 추가 — 홈 화면을 길게 누르기 → <b>위젯</b> → <b>우리 둘 D-day</b>(또는 <b>우리 둘 D-day 1×1</b>). ' +
      '놓을 때 D-day가 여러 개면 <b>어떤 D-day를 띄울지</b> 간단히 고르고 바로 홈 화면으로 돌아갑니다(v1.1.19 · 1개면 묻지 않고 바로). ' +
      '위젯을 <b>길게 눌러 설정</b>을 누르면 그 위젯이 보여 줄 D-day를 바꿀 수 있고, 모양은 이 카드에서 맞춥니다. ' +
      '누르면 앱 위 <b>우리의 D-DAY</b> 로, <b>↻</b> 는 서버 최신 내용과 맞춥니다. ' +
      '<b>그날부터</b> 세는 D-day 는 시작일을 1일째로 세요 — 시작일 당일 <b>D+1</b>, 100일은 시작일+99일입니다.</p>';
    // 월간 위젯 카드 **바로 아래**에 붙인다(설정 탭 맨 위 = 위젯 설정 두 장).
    var month = document.getElementById('coupleWidgetCard');
    if (month && month.parentNode === box) box.insertBefore(card, month.nextSibling);
    else box.insertBefore(card, box.firstChild);
  }

  /*
   * 설정 시트를 열 때마다 웹앱이 `#settingsBody` 를 새로 그린다. 그때 우리 카드를 다시 붙이는데,
   * 카드를 붙이는 것 자체가 다시 '바뀜'이라 그대로 두면 끝없이 반복된다(화면이 멈춤).
   * 그래서 ① 카드가 이미 있으면 아무 것도 하지 않고 ② 붙이는 동안에는 다시 들어오지 않는다.
   */
  var widgetCardBusy = false;
  function onSettingsMutated() {
    if (widgetCardBusy) return;
    var box = document.getElementById('settingsBody');
    if (!box) return;
    // 세 카드(앱 정보 · 월간 위젯 · D-day 위젯)가 모두 있으면 아무 것도 하지 않는다.
    if (box.querySelector('#coupleAppCard') && box.querySelector('#coupleWidgetCard') &&
        box.querySelector('#coupleDdayCard')) return;
    widgetCardBusy = true;
    try { decorateSettings(); } catch (e) {}
    setTimeout(function () { widgetCardBusy = false; }, 0);
  }

  try {
    var watch = document.getElementById('settingsBody');
    if (watch && window.MutationObserver) {
      new MutationObserver(onSettingsMutated).observe(watch, { childList: true, subtree: false });
    }
  } catch (e) {}

  document.addEventListener('click', function (ev) {
    var el = ev.target;
    while (el && el !== document.body && (!el.getAttribute || !el.getAttribute('data-couple-act'))) {
      el = el.parentNode;
    }
    if (!el || !el.getAttribute || !el.getAttribute('data-couple-act')) return;
    var act = el.getAttribute('data-couple-act');
    if (act === 'web-open') { try { A.openWebVersion(); } catch (e) {} }
    if (act === 'web-copy') { try { A.copyWebLink(); } catch (e) {} }
    if (act === 'redirect-copy') { try { A.copyRedirectUri(); } catch (e) {} }
    if (act === 'widget-style') {
      var key = el.getAttribute('data-key');
      var value = el.getAttribute('data-value');
      if (key === 'transparency') value = Number(value);
      if (key) { widgetStyle[key] = value; }
      try { A.setWidgetStyle(JSON.stringify(widgetStyle)); } catch (e) {}
      decorateWidgetCard();
      toast('월간 위젯 모양을 바꿨어요');
    }
    if (act === 'dday-style') {
      var dkey = el.getAttribute('data-key');
      var dvalue = el.getAttribute('data-value');
      if (dkey === 'transparency') dvalue = Number(dvalue);
      if (dkey === 'pastel') dvalue = String(dvalue) === 'true';
      if (dkey) { ddayStyle[dkey] = dvalue; }
      try { A.setDdayWidgetStyle(JSON.stringify(ddayStyle)); } catch (e) {}
      decorateDdayCard();
      toast('D-day 위젯 모양을 바꿨어요');
    }
    if (act === 'dday-pick') {
      ddayStyle.pick = String(el.getAttribute('data-value') || '');
      try { A.setDdayWidgetStyle(JSON.stringify(ddayStyle)); } catch (e) {}
      decorateDdayCard();
      toast(ddayStyle.pick ? '이 D-day를 위젯에 고정했어요' : '핀 고정·가까운 순서로 보여 줄게요');
    }
    ev.preventDefault();
  }, true);

  decorateSettings();

  /* 페이지가 뜬 직후 + 저장할 때마다 + 8초마다 위젯 자료를 밀어 준다. */
  try {
    hookStorage();
    setTimeout(function () { pushWidgetState(true); pushWidgetAuth(); }, 60);
    setTimeout(function () { pushWidgetState(true); pushWidgetAuth(); }, 1200);
    startWidgetPoller();
    document.addEventListener('visibilitychange', function () {
      if (document.visibilityState === 'visible') { pushWidgetState(true); pushWidgetAuth(); }
    });
  } catch (e) {}
})();
