/* ==========================================================================
   🥒 피클 단톡방 — Service Worker (Network-first)
   · 화면(index.html)은 항상 네트워크를 먼저 시도하고, 실패하면 캐시로 동작합니다.
   · Supabase(다른 출처) 요청은 캐시하지 않습니다.
   ========================================================================== */
var CACHE = 'pickle-chat-v1.3.4';
var CORE = [
  './',
  './index.html',
  './manifest.webmanifest',
  './schema.sql',
  './sql/add_pickle_usage_table.sql',
  './icons/icon.svg',
  './icons/icon-192.png',
  './icons/icon-512.png',
  './icons/apple-touch-icon.png'
];

self.addEventListener('install', function (e) {
  e.waitUntil(
    caches.open(CACHE).then(function (c) {
      return Promise.all(CORE.map(function (u) {
        return c.add(u).catch(function () { /* 없는 파일은 넘어감 */ });
      }));
    }).then(function () { return self.skipWaiting(); })
  );
});

self.addEventListener('activate', function (e) {
  e.waitUntil(
    caches.keys().then(function (keys) {
      return Promise.all(keys.filter(function (k) { return k !== CACHE; }).map(function (k) { return caches.delete(k); }));
    }).then(function () { return self.clients.claim(); })
  );
});

self.addEventListener('fetch', function (e) {
  var req = e.request;
  if (req.method !== 'GET') return;
  var url;
  try { url = new URL(req.url); } catch (err) { return; }
  if (url.origin !== self.location.origin) return;            /* Supabase 등 외부 요청은 그대로 */
  if (url.pathname.indexOf('/pickle-chat/') < 0) return;

  e.respondWith(
    fetch(req).then(function (res) {
      if (res && res.ok) {
        var copy = res.clone();
        caches.open(CACHE).then(function (c) { c.put(req, copy); }).catch(function () {});
      }
      return res;
    }).catch(function () {
      return caches.match(req).then(function (hit) {
        if (hit) return hit;
        if (req.mode === 'navigate') return caches.match('./index.html');
        return new Response('', { status: 504, statusText: 'offline' });
      });
    })
  );
});
