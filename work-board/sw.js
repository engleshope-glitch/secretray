/* 피클 업무 현황판 — v7.3 뒤로가기 2번 종료 가드(첫 사용자 터치 뒤 설치) + v7.1 의견·첨삭(카드 인용·단톡방 전송) + v7 디자인 전면 개편(토큰·KPI·필터·카드) + 팀별 보기(메인·1~4번) + 모바일 콤팩트 카드 */
const CACHE = 'pickle-work-board-v7.3';
const SHELL = ['./', './index.html', './manifest.json', './icon-192.png', './icon-512.png'];

self.addEventListener('install', (e) => {
  self.skipWaiting();
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll(SHELL).catch(() => {})));
});

self.addEventListener('activate', (e) => {
  e.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k)))
    ).then(() => self.clients.claim())
  );
});

self.addEventListener('fetch', (e) => {
  const url = e.request.url;
  if (e.request.method !== 'GET' || url.includes('supabase.co') || url.includes('unpkg.com') || url.includes('jsdelivr.net')) {
    return;
  }
  e.respondWith(
    fetch(e.request)
      .then((res) => {
        if (res && res.ok) {
          const copy = res.clone();
          caches.open(CACHE).then((c) => c.put(e.request, copy));
        }
        return res;
      })
      .catch(() => caches.match(e.request).then((r) => r || caches.match('./index.html')))
  );
});
