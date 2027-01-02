/* CAD 도면 면적 산출기 v1.0.0 — Network-first 서비스 워커 (GitHub Pages 하위 경로 대응 · 상대경로 ./)
   · 인터넷이 되면 항상 최신 파일을 먼저 받고 캐시에 복사한다.
   · 오프라인이면 마지막으로 받아 둔 껍데기(html·core·vendor·sample·manifest·icon)를 캐시에서 꺼낸다.
   · 도면 파일은 어디에도 저장·전송되지 않는다(전부 브라우저 메모리 안에서 처리). */
const CACHE = 'cad-area-v1.0.0';
const ASSETS = [
  './',
  './index.html',
  './cad-core.js',
  './sample-dxf.js',
  './vendor/xlsx.full.min.js',
  './manifest.webmanifest',
  './icon.svg'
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
          return req.mode === 'navigate' ? caches.match('./') : undefined;
        });
      })
  );
});
