# 부수입 3단계 데이터 (`side-income.json`)

쌀먹 대시보드 v1.1.0 부터 홈의 **부수입 3단계** 카드와 **부수입** 탭이 이 파일 하나를 읽습니다.
예약 루틴(네이버페이 08:30·19:05, 설문 패널 18:30, 유튜브 월·수·금 14:00)이 실행된 뒤
**이 파일만 갱신해서 커밋·푸시하면 화면에 바로 반영**됩니다. (`index.html` 은 건드리지 않습니다.)

- 화면은 열 때마다 `fetch('./side-income.json', { cache: 'no-store' })` 로 다시 읽습니다.
- `data.json` 은 김진현 님 쪽이 매일 커밋하므로 **읽기 전용**입니다. 이 파일과 섞지 마세요.
- 원본 스키마 사본: `deliverables/side-income/ledger.json` (값이 같습니다).

## 스키마

```jsonc
{
  "app": "ssalmeok-dashboard",
  "kind": "side-income",
  "schema": 1,
  "currency": "KRW",
  "monthlyGoal": 50000,              // v1.2.0 · 월간 목표 금액(원). 기기 설정이 있으면 그 값이 우선
  "updatedAt": "2026-12-15 00:35",   // 화면에 "데이터 기준"으로 그대로 표시
  "totalEarned": 817,                // 없으면 channels.*.earned 합계로 계산
  "channels": {
    "naverPay": {
      "label": "네이버페이 앱테크",
      "schedule": "매일 08:30 · 19:05",
      "earned": 317,                 // 이 채널 누적 수익(원)
      "balance": 28112,              // 보유 포인트 잔액
      "cookies": 3770,               // 페이펫 쿠키 개수
      "status": "자동 실행 중",       // 배지: 실행 중/가동/공개 → 초록, 점검/대기 → 노랑
      "tasks": ["08:30 클릭 적립", "19:05 페이펫 쿠키"]   // 선택
    },
    "surveys": {
      "label": "설문 패널 3종",
      "schedule": "매일 18:30",
      "earned": 500,
      "embrain": 0, "ovey": 500, "surveylink": 0,
      "status": "엠브레인·오베이 가동",
      "pending": "오베이 참여 대기 1건(30원)"              // 선택
    },
    "youtube": {
      "label": "유튜브 misic lofi",
      "schedule": "월·수·금 14:00",
      "earned": 0,
      "videos": 1,
      "estimated": 0, "actual": 0,   // 예상/실제 수익
      "status": "EP.01 공개됨"
    }
  },
  "daily": [                          // 채널별 일별 집계 — '2026-12-14' 또는 '12-14' 둘 다 허용
    { "date": "2026-12-14", "naverPay": 317, "surveys": 500, "youtube": 0 }
  ],
  "entries": [                        // 루틴별 실행 내역(타임라인)
    {
      "date": "2026-12-14",
      "channel": "naverPay",          // naverPay | surveys | youtube (없으면 source 로 추정)
      "source": "네이버페이",
      "title": "클릭 미션 20건 + 다시보기",
      "amount": 317,
      "note": "잔액 28,112원"
    }
  ]
}
```

## v1.2.0 추가 키

- `monthlyGoal` — 이번 달 목표 금액(원). 홈의 **월간 목표 게이지**가 이 값을 기본으로 쓰고,
  화면에서 `목표 수정`으로 바꾼 값(브라우저 `localStorage`)이 있으면 그 값이 우선합니다.
  없으면 50,000원입니다.
- 이상 감지(`이상 감지 · 점검 필요` 배너·채널 배지)는 `entries`(실행 기록)와 `daily`(수익 기록)만 보고 판단합니다.
  채널별 마지막 기록이 기준 일수(기본 3일, 화면에서 변경) 이상 끊기면 경고하고,
  수익화 전 유튜브(`actual`·`earned`가 0)는 실행 기록 대신 **업로드 주기 7일** 기준으로 봅니다.
  따라서 루틴이 돌았는데 수익이 0원이어도 `entries`에 실행 내역을 남기면 경고가 붙지 않습니다.

## 갱신 규칙

1. `updatedAt` 을 실행 시각(`YYYY-MM-DD HH:MM`, Asia/Seoul)으로 바꿉니다.
2. `channels` 의 `earned`·`balance`·`cookies`·`status` 등 바뀐 값만 고칩니다.
3. 오늘 날짜의 `daily` 행이 없으면 추가하고, 있으면 채널 금액을 **더하지 말고 갱신된 값으로 적습니다**
   (같은 날 두 번 실행되면 합산이 아니라 최신 누적값 기준).
4. `entries` 에 실행 내역을 append 합니다. 금액이 없는 루틴(쿠키 수령, 영상 공개)은 `amount: 0` 과 `note` 로 남깁니다.
5. `totalEarned` 는 채널 `earned` 합계와 맞춥니다.
6. `node -e "JSON.parse(require('fs').readFileSync('ssalmeok/side-income.json','utf8'))"` 같은 방법으로 JSON 유효성을 확인한 뒤
   `git pull --rebase` → commit → push 합니다. 푸시 후 새로고침 한 번이면 반영됩니다.
