/* 완성자재 출고현황 웹앱 v1.0.3 — Network-first 서비스 워커
   온라인: 항상 네트워크에서 받아 캐시를 갱신한다. 오프라인: 캐시로 연다. */
const CACHE = 'finished-outbound-v1.0.3';
const ASSETS = [
  './',
  './index.html',
  './manifest.webmanifest',
  './icon.svg',
  './icons/icon-192.png',
  './icons/icon-512.png',
  './icons/icon-maskable-512.png',
  './icons/apple-touch-icon.png'
];

self.addEventListener('install', e => {
  self.skipWaiting();
  e.waitUntil(
    caches.open(CACHE).then(c => Promise.all(
      ASSETS.map(url => c.add(url).catch(() => null))
    )).catch(() => {})
  );
});

self.addEventListener('activate', e => {
  e.waitUntil(
    caches.keys()
      .then(keys => Promise.all(keys.filter(k => k !== CACHE).map(k => caches.delete(k))))
      .then(() => self.clients.claim())
  );
});

function offline() {
  return new Response('오프라인 상태예요. 인터넷에 연결되면 다시 열립니다.', {
    status: 503, statusText: 'Offline', headers: { 'Content-Type': 'text/plain; charset=utf-8' }
  });
}

self.addEventListener('fetch', e => {
  const req = e.request;
  if (req.method !== 'GET') return;
  let url;
  try { url = new URL(req.url); } catch (err) { return; }
  /* Supabase 등 다른 주소는 서비스 워커가 가로채지 않는다. */
  if (url.origin !== location.origin) return;

  e.respondWith(
    fetch(req).then(res => {
      if (res && res.ok) {
        const copy = res.clone();
        caches.open(CACHE).then(c => c.put(req, copy)).catch(() => {});
      }
      return res;
    }).catch(() => caches.match(req).then(hit => {
      if (hit) return hit;
      if (req.mode === 'navigate') return caches.match('./index.html').then(page => page || offline());
      return offline();
    }))
  );
});
