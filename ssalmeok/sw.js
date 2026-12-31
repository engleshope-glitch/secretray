/* 쌀먹 대시보드 v1.4.2 — Network-first 서비스 워커 (GitHub Pages 하위 경로 대응 · 상대경로 ./)
   · v1.4.2: 체험단 탭(레뷰 등 · 상태/유형 필터 · D-day · 리뷰 마감 경고) + experiences.json 프리캐시 — 캐시 이름을 올린다.
   · v1.4.1: 경품 응모 상태 필터 칩 · 미당첨/탈락 확정 응모 자동 삭제 — 캐시 이름을 올린다.
   · v1.4.0: UI/UX 전면 개편(핵심 지표 히어로 · 탭·카드 정리 · 라이트/다크 토큰) — 캐시 이름을 올린다.
   · v1.3.23: 뒤로가기 2번 종료 가드(첫 사용자 터치 뒤 설치)에 맞춰 캐시 이름을 올린다.
   · v1.3.22: 승인 대기 버튼 클릭 시 피클 공용 단톡방 자동 알림(설정에서 끄기) 추가 — 캐시 이름을 올린다.
   · v1.3.21: 중단된 설문 패널을 활성 카드·루틴·요약에서 빼고 과거 수익 기록은 유지 — 캐시 이름을 올린다.
   · v1.3.20: 설정 모달에 '계정 동기화'(Supabase 로그인 · ssalmeok_state 병합 동기화) 추가에 맞춰 캐시 이름을 올린다.
   · v1.3.19: 상단 '승인 대기 N건' 확인 체크리스트(approvals.json) 추가에 맞춰 캐시 이름을 올린다.
   · 새 버전을 올리면 새로고침 한 번으로 바로 반영된다(캐시가 옛 화면을 붙잡지 않는다).
   · install → 앱 껍데기를 미리 받아 두고 skipWaiting, activate → 옛 캐시 삭제 + clients.claim.
   · fetch 핸들러가 있어야 Chrome·삼성 인터넷의 '홈 화면에 추가'(PWA 설치) 요건을 통과한다.
   · 모든 GET: 네트워크 우선 → 성공하면 캐시 갱신, 실패(오프라인)하면 캐시로 대신 응답.
     data.json·side-income.json 은 늘 최신을 먼저 보되 오프라인이면 캐시를 쓴다(같은 규칙). */
const CACHE = 'ssalmeok-dashboard-v1.4.2';
const ASSETS = [
  './',
  './index.html',
  './manifest.webmanifest',
  './data.json',
  './side-income.json',
  './youtube-views.json',
  './social-views.json',
  './experiences.json',
  './approvals.json',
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
