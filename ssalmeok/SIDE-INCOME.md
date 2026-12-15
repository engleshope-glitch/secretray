# 부수입 파이프라인 데이터 (`side-income.json`)

쌀먹 대시보드 v1.1.0 부터 홈의 **부수입 파이프라인** 카드와 **부수입** 탭이 이 파일 하나를 읽습니다.
v1.3.0 부터는 자동 적립 3개 파이프라인 외에 **운영·유입 채널 6개**(라쿠텐 인사이트·스레드·핀터레스트·네이버 클립·텔레그램 뉴스 브리핑·쿠팡 파트너스)도 같은 파일에 등록됩니다.

예약 루틴(네이버페이 08:30·19:05, 설문 패널 18:30, 유튜브 월·수·금 14:00, 텔레그램 08:00, 핀터레스트 화·목·토 15:00)이 실행된 뒤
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
  "updatedAt": "2026-12-15 11:15",   // 화면에 "데이터 기준"으로 그대로 표시
  "totalEarned": 1517,               // 없으면 channels.*.earned 합계로 계산
  "channels": {
    "naverPay": {
      "label": "네이버페이 앱테크",
      "schedule": "매일 08:30 · 19:05",
      "earned": 317,                 // 이 채널 누적 수익(원)
      "balance": 47080,              // 보유 포인트 잔액
      "cookies": 3770,               // 페이펫 쿠키 개수
      "status": "자동 실행 중",       // 배지: 실행 중/가동/공개/완료/정상/자동/발행/발송 → 초록, 점검/대기/보류/중단/미정 → 노랑
      "tasks": ["08:30 클릭 적립", "19:05 페이펫 쿠키"]   // 선택
    },
    "surveys": { "label": "설문 패널 3종", "earned": 1200, "embrain": 0, "ovey": 1200, "surveylink": 0, "status": "엠브레인·오베이 가동", "pending": "…" },
    "youtube": { "label": "유튜브 misic lofi", "videos": 1, "estimated": 0, "actual": 0, "status": "EP.01 공개됨" },

    // v1.3.0 · 운영·유입 채널
    "rakuten":   { "label": "라쿠텐 인사이트", "healthCheck": "external", "schedule": "매일 18:30 설문 메일",
                   "rows": [["출금 기준", "현금 3,000P · Npay 5,000P"], ["응답", "본인 응답 완료"]], "status": "가입 완료 · 본인 응답 완료" },
    "threads":   { "label": "스레드", "healthCheck": "external", "handle": "@lolofifimusic2026", "schedule": "화·금 10:00 자동 발행" },
    "pinterest": { "label": "핀터레스트", "healthCheck": "growth", "handle": "misiclofi", "schedule": "화·목·토 15:00 핀 업로드", "pins": 1 },
    "naverclip": { "label": "네이버 클립", "healthCheck": "setup", "handle": "@parwen11", "schedule": "숏폼 업로드 연동 진행 중" },
    "telegram":  { "label": "텔레그램 뉴스 브리핑", "healthCheck": "growth", "handle": "@kr_daily_brief_2026", "schedule": "매일 08:00 뉴스 요약" },
    "coupang":   { "label": "쿠팡 파트너스", "healthCheck": "growth", "partnerId": "AF3119591", "schedule": "상시 · 제휴 링크 연계" }
  },
  "daily": [                          // 채널별 일별 집계 — '2026-12-14' 또는 '12-14' 둘 다 허용
    { "date": "2026-12-15", "naverPay": 0, "surveys": 700, "youtube": 0 }
  ],
  "entries": [                        // 루틴별 실행 내역(타임라인)
    {
      "date": "2026-12-15",
      "channel": "surveys",           // 채널 키 9종 중 하나 (없으면 source 로 추정)
      "source": "오베이",
      "title": "온라인 쇼핑 이용 행태 설문 완료",
      "amount": 200,
      "note": "오베이머니 500 → 700원"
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

## v1.3.0 추가 키 — `healthCheck` (오경보 방지)

채널마다 이상 감지 방식을 정합니다. `side-income.json` 의 값이 `index.html` 기본값보다 우선합니다.
**키가 없으면 `auto`** 이므로 기존 3개 파이프라인의 동작은 그대로입니다.

| `healthCheck` | 뜻 | 경고 조건 |
|---|---|---|
| `auto` | 우리 쪽 루틴이 돌고 `entries`·`daily` 를 남기는 채널 | 기준 일수(기본 3일) 초과 시 `점검 필요` |
| `external` | 김진현 님 쪽에서 직접 운영 → 우리 기록이 없는 게 정상 | **경고하지 않음** (배지 `외부 운영`) |
| `growth` | 신규 유입 채널 → 아직 첫 기록이 없는 게 정상 | 첫 기록 전에는 경고 없음. 기록이 생기면 `max(기준 일수, 14일)` 초과 시 경고 |
| `setup` | 세팅 진행 중(연동 전) | **경고하지 않음** (배지 `세팅 중`) |

현재 지정: 라쿠텐 인사이트 `external` · 스레드 `external` · 핀터레스트 `growth` · 네이버 클립 `setup`
· 텔레그램 `growth` · 쿠팡 파트너스 `growth`. 네이버 클립 연동이 끝나 첫 업로드 기록이 쌓이면
`"healthCheck": "growth"` 로, 핀터레스트·텔레그램이 자체 루틴이 아닌 쪽으로 넘어가면 `auto` 로 바꿔 주세요.

## v1.3.0 추가 키 — 운영 채널 표시

- `schedule` — 카드·칩에 그대로 표시되는 주기 문구.
- `short` — 홈 요약용 짧은 문구(없으면 `schedule`).
- `rows` — `[[라벨, 값], …]` 배열. 카드 안에 라벨/값 줄로 표시(값이 비면 그 줄은 숨김).
  예: 계정 핸들, 보드 이름, 파트너 ID, 출금 기준.
- `handle` · `url` · `partnerId` · `pins` 등 그 밖의 필드는 자유롭게 추가해도 화면이 깨지지 않습니다(모르는 키는 무시).
- 채널을 새로 늘릴 때는 `index.html` 의 `SIDE_CHANNELS` 에 `key·label·full·icon·cls·group·check` 를 추가해야
  카드가 그려집니다. **`channels` 키만 늘리면 화면에는 나타나지 않습니다.**

차트(부수입 일별 추이)는 자동 적립 3종(`naverPay`·`surveys`·`youtube`) 기준입니다.
운영 채널의 수익은 카드의 누적 금액으로 보여 주고, 막대·범례에는 넣지 않습니다.

## 설문 패널 탭 — 라쿠텐 인사이트

`index.html` 의 `PANEL_PRESETS` 에 `preset-rakuten`(현금 3,000P / 네이버페이 5,000P, 가입 완료)을 넣었습니다.
`autoAdd: true` 프리셋은 이미 기록이 있는 기기에도 한 번 자동으로 추가되고,
사용자가 지운 경우(`deletedIds`)에는 다시 넣지 않습니다.

## 갱신 규칙

1. `updatedAt` 을 실행 시각(`YYYY-MM-DD HH:MM`, Asia/Seoul)으로 바꿉니다.
2. `channels` 의 `earned`·`balance`·`cookies`·`status` 등 바뀐 값만 고칩니다.
3. 오늘 날짜의 `daily` 행이 없으면 추가하고, 있으면 채널 금액을 **더하지 말고 갱신된 값으로 적습니다**
   (같은 날 두 번 실행되면 합산이 아니라 최신 누적값 기준).
4. `entries` 에 실행 내역을 append 합니다. 금액이 없는 루틴(핀 게시, 뉴스 브리핑 발송, 영상 공개, 쿠키 수령)은
   `amount: 0` 과 `note` 로 남깁니다. 실행 기록이 쌓이면 `growth` 채널도 자동으로 감시 대상이 됩니다.
5. `totalEarned` 는 채널 `earned` 합계와 맞춥니다.
6. `node -e "JSON.parse(require('fs').readFileSync('ssalmeok/side-income.json','utf8'))"` 같은 방법으로 JSON 유효성을 확인한 뒤
   `git pull --rebase` → commit → push 합니다. 푸시 후 새로고침 한 번이면 반영됩니다.
7. `data.json` 과 `index.html`·`sw.js` 는 이 파일 갱신 커밋에 함께 넣지 않습니다(HTML·SW는 버전 배포 커밋에서만).
