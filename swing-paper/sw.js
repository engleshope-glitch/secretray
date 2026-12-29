/* 실전모의투자(swing-paper) v2.2.0 — Network-first 서비스 워커 (GitHub Pages 하위 경로 대응 · 상대경로 ./)
   · v2.2.0: 피클 리그(pickle-league.json) 추가·캐시 이름 갱신.
   · v2.1.0: ETF 스윙 추천 5종·'ETF 추천' 필터 반영에 맞춰 캐시 이름을 올린다.
   · v2.0.2: 뒤로가기 2번 종료 가드(첫 사용자 터치 뒤 설치)에 맞춰 캐시 이름을 올린다.
   · v2.0.1: 뒤로가기 2번 종료 가드 추가에 맞춰 캐시 이름을 올린다.
   · 새 버전을 올리면 새로고침 한 번으로 바로 반영된다(캐시가 옛 화면을 붙잡지 않는다).
   · install → 앱 껍데기를 미리 받아 두고 skipWaiting, activate → 옛 캐시 삭제 + clients.claim.
   · fetch 핸들러가 있어야 Chrome·삼성 인터넷의 '홈 화면에 추가'(PWA 설치) 요건을 통과한다.
   · 모든 GET: 네트워크 우선 → 성공하면 캐시 갱신, 실패(오프라인)하면 캐시로 대신 응답. */
const CACHE = 'swing-paper-v2.2.0';
const ASSETS = [
  './',
  './index.html',
  './manifest.webmanifest',
  './prices.json',
  './pickle-league.json',
  './icon.svg',
  './icon-192.png',
  './icon-512.png',
  './icon-maskable-512.png',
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
        return caches.match(key).then((hit) => hit || (req.mode === 'navigate' ? caches.match('./') : undefined));
      })
  );
});
