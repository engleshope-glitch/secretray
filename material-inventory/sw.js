/* 자재관리 v2.0.13 (출고 통합판) — Network-first 서비스 워커
   온라인: 항상 네트워크에서 받아 캐시를 갱신한다(새로고침만으로 최신 반영).
   오프라인: 마지막으로 받아 둔 캐시로 연다. */
const CACHE = 'material-inventory-v2.0.13';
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

self.addEventListener('install', event => {
  event.waitUntil(
    caches.open(CACHE).then(cache => Promise.all(
      ASSETS.map(url => cache.add(url).catch(() => null))
    )).then(() => self.skipWaiting())
  );
});

self.addEventListener('activate', event => {
  event.waitUntil(
    caches.keys().then(keys => Promise.all(
      keys.filter(k => k !== CACHE).map(k => caches.delete(k))
    )).then(() => self.clients.claim())
  );
});

function offline() {
  return new Response('오프라인 상태예요. 인터넷에 연결되면 다시 열립니다.', {
    status: 503, statusText: 'Offline', headers: { 'Content-Type': 'text/plain; charset=utf-8' }
  });
}

self.addEventListener('fetch', event => {
  const req = event.request;
  if (req.method !== 'GET') return;
  let url;
  try { url = new URL(req.url); } catch (e) { return; }
  /* 다른 주소(Supabase API 등)는 캐시하지 않고 그대로 네트워크로 보낸다. */
  if (url.origin !== self.location.origin) return;

  event.respondWith(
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
