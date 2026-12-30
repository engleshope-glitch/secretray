/* 일정수첩 v1.49 — Network-first 서비스 워커 (GitHub Pages 하위 경로 대응 · 상대경로 ./)
   · v1.49: 달력 좌우 스와이프로 달 넘기기 · 항상 달력 우선 · 저장 후 등록한 화면 유지에 맞춰 캐시 이름을 올린다.
   · v1.48: 반복 일정 회차별 수정·삭제(exdates · 이 회차만/시리즈 전체 선택 · 구글 반복 잠금 안내)에 맞춰 캐시 이름을 올린다.
   · v1.47: 뒤로가기 2번 종료 가드(첫 사용자 터치 뒤 설치)에 맞춰 캐시 이름을 올린다.
   · v1.46: 메모 본문 2,000자 상향은 Android 동기화 전까지 보류(300자 유지) · 할 일 상세 메모 입력/미리보기 · 할 일 정렬(최근순 ↔ 마감순)에 맞춰 캐시 이름을 올린다.
   · v1.45: 모바일 키보드가 열릴 때 시트가 가리지 않게 visualViewport(--vvh/--vvt)에 맞춤에 맞춰 캐시 이름을 올린다.
   · v1.44: Pretendard 자가호스팅(같은 출처의 woff2 폰트도 첫 요청 때 이 캐시에 담긴다) · 달력 글자 상향 · 헤더/토스트 정리에 맞춰 캐시 이름을 올린다.
   · v1.43: 일정 분류 색 48색 · 직접 고르기(#RRGGBB)에 맞춰 캐시 이름을 올린다.
   · v1.42: 웹앱 뒤로가기 2번 종료 가드 추가에 맞춰 캐시 이름을 올린다.
   · v1.41: 매니페스트 scope 를 ./index.html 로 좁혀(다른 하위 웹앱 링크에 일정수첩 WebAPK 아이콘이 뜨지 않게) 캐시 이름도 올린다.
   · 새 버전을 올리면 새로고침 한 번으로 바로 반영된다(캐시가 옛 화면을 붙잡지 않는다).
   · install → 앱 껍데기를 미리 받아 두고 skipWaiting, activate → 옛 캐시 삭제 + clients.claim.
   · fetch 핸들러가 있어야 Chrome·삼성 인터넷의 '홈 화면에 추가'(PWA 설치) 요건을 통과한다.
   · 모든 GET: 네트워크 우선 → 성공하면 캐시 갱신, 실패(오프라인)하면 캐시로 대신 응답. */
const CACHE = 'secretray-v1.49';
const ASSETS = [
  './',
  './index.html',
  './manifest.webmanifest',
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

  /* 구글 캘린더 등 바깥 출처는 건드리지 않는다(위에서 이미 걸러짐) */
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
