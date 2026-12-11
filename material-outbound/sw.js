/* 출고관리(v1.x) 자리 정리용 서비스 워커 — 자재관리 v2.0.0 통합판에서 내려받습니다.
   예전 캐시(finished-outbound / material-outbound)를 지우고 스스로 등록을 풉니다.
   이 파일은 새 통합 앱과 무관하며, 남아 있던 옛 화면이 되살아나지 않게 하는 역할만 합니다. */
self.addEventListener('install', function (e) { self.skipWaiting(); });

self.addEventListener('activate', function (e) {
  e.waitUntil(
    caches.keys().then(function (keys) {
      return Promise.all(keys.filter(function (k) {
        return k.indexOf('finished-outbound') >= 0 || k.indexOf('material-outbound') >= 0;
      }).map(function (k) { return caches.delete(k); }));
    }).then(function () { return self.registration.unregister(); })
      .then(function () { return self.clients.claim(); })
  );
});

self.addEventListener('fetch', function () { /* 네트워크로 그대로 보낸다 */ });
