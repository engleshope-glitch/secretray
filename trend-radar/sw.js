/* 트렌드 레이더 v1.0.2 — Network-first 서비스 워커 (GitHub Pages 하위 경로 대응 · 상대경로 ./)
   · v1.0.2: 뒤로가기 2번 종료 가드(첫 사용자 터치 뒤 설치)에 맞춰 캐시 이름을 올린다.
   · v1.0.1: 뒤로가기 2번 종료 가드 추가에 맞춰 캐시 이름을 올린다.
   · data.json을 새로 커밋하면 열 때마다 최신 목록을 먼저 받아 온다(네트워크 우선).
   · 오프라인이면 마지막으로 받아 둔 index.html·data.json을 캐시에서 꺼낸다.
   · install → 앱 껍데기 미리 받기 + skipWaiting, activate → 옛 캐시 삭제 + clients.claim. */
const CACHE = 'trend-radar-v1.0.2';
const ASSETS = [
  './',
  './index.html',
  './data.json',
  './manifest.webmanifest',
  './icon.svg',
  './icon-192.png',
  './icon-512.png',
  './apple-touch-icon.png'
];

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CACHE)
      .then((cache) => cache.addAll(ASSETS))
      .catch(() => {})
      .then(() => self.skipWaiting())
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k))))
      .then(() => self.clients.claim())
  );
});

self.addEventListener('fetch', (event) => {
  const req = event.request;
  if (req.method !== 'GET') return;

  let url;
  try { url = new URL(req.url); } catch (e) { return; }
  if (url.origin !== self.location.origin) return;

  event.respondWith(
    fetch(req, { cache: 'no-cache' })
      .then((res) => {
        if (res && res.ok) {
          const copy = res.clone();
          const key = req.mode === 'navigate' ? './index.html' : req;
          caches.open(CACHE).then((c) => c.put(key, copy)).catch(() => {});
        }
        return res;
      })
      .catch(() => {
        const key = req.mode === 'navigate' ? './index.html' : req;
        return caches.match(key).then((hit) => {
          if (hit) return hit;
          /* data.json?t=... 처럼 쿼리가 붙어도 캐시해 둔 data.json을 꺼낸다 */
          if (url.pathname.endsWith('/data.json')) return caches.match('./data.json');
          return req.mode === 'navigate' ? caches.match('./') : undefined;
        });
      })
  );
});
