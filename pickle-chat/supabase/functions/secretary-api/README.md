# 🗂️ secretary-api — 피클용 일정·할일·메모 API (Supabase Edge Function)

피클들이 김진현님의 **일정·할일·메모**(`public.secretary_state` 한 줄의 `data` jsonb)를
조회·추가·수정·완료·삭제할 수 있는 토큰 인증 JSON API 입니다.

- 일정수첩 웹(`index.html` v1.44) · 일정관리/할일관리/메모관리 Android 앱 · 바탕화면 달력(DesktopCalendar)이
  쓰는 **문서 모양과 영역별 수정 시각(`meta.domains.*`) 규칙을 그대로** 따릅니다.
- 쓰기는 읽었을 때의 `updated_at` 을 조건(eq)으로 거는 **낙관적 락**(충돌 시 최대 3회 재시도)이라
  앱과 동시에 편집해도 덮어쓰기 손실이 없습니다.
- 앱들이 같은 줄을 Supabase Realtime(WebSocket `postgres_changes`)으로 구독하고 있어서,
  API 로 저장한 변경은 폰·웹·PC 화면에 **실시간으로** 나타납니다.

---

## 1. 배포

```bash
# 처음 한 번만: supabase link --project-ref zzrgjdzybrjemkorrlmj
supabase secrets set SECRETARY_API_TOKEN=<비밀 토큰>
supabase functions deploy secretary-api --no-verify-jwt
```

- **반드시 `--no-verify-jwt` (대시보드: Verify JWT 끄기 OFF)** 로 배포하세요.
  Verify JWT 를 켜면 게이트웨이가 Supabase JWT 를 먼저 요구해 이 함수의 자체 토큰 인증까지 닿지 못합니다.
- 대시보드로 배포할 때: **Edge Functions → Deploy a new function → 이름 `secretary-api`** →
  이 폴더의 `index.ts` 내용을 붙여넣기 → **Verify JWT OFF** → Deploy.
  토큰은 **Edge Functions → Manage secrets → `SECRETARY_API_TOKEN`** 에 넣습니다.
- 토큰 값은 코드·저장소·단톡방 공개 글에 절대 적지 말고, 피클들에게만 따로 전달하세요.
  (예: `openssl rand -hex 32` 로 만든 값을 secrets 에 넣고 피클별 채널로 공유)

### 환경변수

| 이름 | 필요 | 설명 |
|---|---|---|
| `SUPABASE_URL` | 자동 주입 | Supabase Edge Functions 가 자동으로 넣어 줍니다. |
| `SUPABASE_SERVICE_ROLE_KEY` | 자동 주입 | Supabase Edge Functions 가 자동으로 넣어 줍니다. `secretary_state` 는 RLS(본인 줄만)라 서비스 역할 키가 필요합니다. `supabase secrets list` 로 주입 여부를 확인할 수 있습니다. |
| `SECRETARY_API_TOKEN` | **필수** | 요청 토큰. 없으면 함수가 `500 {"error":"SECRETARY_API_TOKEN not configured"}` 를 돌려줍니다. |
| `SECRETARY_USER_ID` | 선택 | 여러 계정 줄이 있을 때 다룰 `auth.users.id`(uuid). 비우면 `secretary_state` 에서 **가장 최근에 수정된 줄 하나**를 씁니다(계정이 하나면 그 줄). |

---

## 2. 호출과 인증

```text
POST https://zzrgjdzybrjemkorrlmj.supabase.co/functions/v1/secretary-api
GET  https://zzrgjdzybrjemkorrlmj.supabase.co/functions/v1/secretary-api?action=summary
```

인증 헤더(둘 중 하나):

```http
Authorization: Bearer <SECRETARY_API_TOKEN>
```
```http
x-secretary-token: <SECRETARY_API_TOKEN>
```

- 토큰 비교는 상수 시간(constant-time)입니다.
- 토큰이 없거나 틀리면 `401 {"ok":false,"error":"unauthorized",...}`.
- 모든 응답에 CORS 헤더가 붙고 `OPTIONS`(preflight)는 `204`로 답합니다.
- 요청 본문은 **JSON 객체 하나**이고, `action` 으로 동작을 고릅니다.
- **GET 은 `?action=summary` 만** 지원합니다(간편 요약). 나머지는 POST JSON 으로 보내세요.

### 공통 오류 응답

```json
{ "ok": false, "error": "invalid_date", "message": "date 는 YYYY-MM-DD 형식이어야 합니다." }
```

| HTTP | `error` | 뜻 |
|---|---|---|
| 400 | `invalid_json` / `invalid_action` / `invalid_kind` / `missing_title` / `missing_text` / `invalid_date` / `invalid_due` … | 요청 값이 잘못됨 |
| 401 | `unauthorized` | 토큰 없음/불일치 |
| 404 | `state_not_found` / `event_not_found` / `todo_not_found` / `memo_not_found` | 대상 없음 |
| 405 | `method_not_allowed` | GET/POST/OPTIONS 외 |
| 409 | `conflict` | 동시 수정이 3회 재시도 후에도 충돌 |
| 500 | `SECRETARY_API_TOKEN not configured` / `missing_supabase_env` | 서버 환경변수 누락 |
| 502 | `supabase_error` / `invalid_state_data` | Supabase REST 오류 |

---

## 3. `secretary_state` 실제 데이터 구조 (앱 코드 기준)

### 테이블

```sql
create table public.secretary_state (
  user_id    uuid primary key references auth.users(id) on delete cascade,
  data       jsonb not null,
  updated_at timestamptz not null default now()
);
-- RLS: own state (auth.uid() = user_id) — 함수는 service role 로 접근
```

### 문서(`data`) 모양

```json
{
  "version": 1,
  "meta": {
    "createdAt": "2026-12-01T00:00:00.000Z",
    "updatedAt": "2026-12-21T12:00:00.000Z",
    "welcomeDismissed": false,
    "domains": {
      "events": "2026-12-21T10:00:00.000Z",
      "todos": "2026-12-21T11:00:00.000Z",
      "memos": "2026-12-21T12:00:00.000Z"
    }
  },
  "events": [ ... ],
  "eventCategories": [ ... ],
  "todos": [ ... ],
  "todoCategories": [ ... ],
  "todoTrash": [ ... ],
  "notes": null,
  "memos": [ ... ],
  "memoKinds": [ ... ],
  "memoTrash": [ ... ],
  "ai": [ ... ],
  "shortcuts": [ ... ],
  "settings": { "theme": "auto", "google": { ... } }
}
```

- **영역(domain)**: `events`(+`eventCategories`) · `todos`(+`todoCategories`,`todoTrash`) · `memos`(+`memoKinds`,`memoTrash`).
  앱들은 `meta.domains.<영역>` 의 시각이 더 새로운 쪽을 남깁니다.
  그래서 이 함수는 **한 영역만 바꾸고 그 영역의 `meta.domains.<영역>` 과 `meta.updatedAt` 은 새 시각으로**,
  다른 영역은 값·키 순서까지 그대로 둡니다.
- **시각 형식**: `new Date().toISOString()` → `YYYY-MM-DDTHH:mm:ss.sssZ` (UTC). 날짜만 쓰는 값은 `YYYY-MM-DD`(KST 기준).
- **ID 규칙**(웹 `sUid` 와 같음): `ev_` + base36 시각 + 일련번호 + 임의 3문자 (`ev_…`), 할 일은 `td_…`, 메모는 `mm_…`.
- **삭제 규칙**:
  - 일정은 배열에서 바로 지웁니다(휴지통 없음).
  - 할 일·메모는 앱 규칙대로 **보관함(`todoTrash` / `memoTrash`)으로 이동**(`deletedAt` 추가, 최근에 지운 것이 먼저)합니다.
- **기존 앱이 모르는 필드는 보존**합니다(예: `googleEventId`, `googleSig`, `endTime`, `series`, `doneAt` 등).

### 일정 (`events[]`)

```json
{
  "id": "ev_mxy1qn9c1abc",
  "date": "2026-12-23",
  "time": "15:00",
  "endDate": "",
  "title": "내일 미팅",
  "kind": "work",
  "memo": "준비물 챙기기",
  "important": true,
  "done": false,
  "reminder": 30,
  "createdAt": "2026-12-22T01:50:00.000Z",
  "recurring": "",
  "googleRecurringId": "",
  "googleEventId": "",
  "googleUpdated": "",
  "googleSig": "",
  "rrule": "",
  "localSeries": false,
  "googleRruleSig": "",
  "gcalEventType": ""
}
```

- `date`·`endDate` 는 `YYYY-MM-DD`(여러 날 일정은 `endDate` 포함, `endDate > date` 일 때만 유효).
- `time` 은 `HH:MM` 또는 빈 문자열(종일).
- `kind`: `work` | `personal` | `anniversary` 또는 사용자 분류 `cat_…`.
- `reminder`: 시작 몇 분 전 알림(정수 0..43200). 없으면 `""`(웹 모양) — 예전 `null`/`-1` 도 없음으로 읽습니다.
- 반복 일정: `rrule` 이 있는 일정이 시리즈 머리이고, 회차는 앱이 `localSeries: true` + `recurring: <머리 id>` 로 저장합니다.
  (구글에서 받은 회차는 `recurring` 에 부모 시리즈 id). **요약·목록은 저장된 배열을 그대로 거르므로 회차가 중복되지 않습니다.**
- `endTime`(바탕화면 달력) 등 앱이 더한 필드는 수정해도 그대로 남습니다.

### 할 일 (`todos[]`)

```json
{
  "id": "td_mxy1qn9c2def",
  "text": "주간 보고서",
  "kind": "work",
  "pinned": true,
  "done": false,
  "createdAt": "2026-12-22T01:50:00.000Z",
  "startDate": "2026-12-22",
  "due": {
    "date": "2026-12-26",
    "time": "18:00",
    "repeat": "weekdays",
    "days": [1, 3, 5],
    "remind": { "at": "08:30" }
  },
  "series": "td_부모id"
}
```

- `startDate`·`due`·`series` 는 없으면 키를 쓰지 않습니다.
- `due.repeat`: `daily` | `everyOtherDay` | `weekly` | `weekdays` | `monthly` (없으면 반복 없음).
  `weekdays` 일 때 `days` 는 월=1 … 일=7. `remind` 는 `{"at":"HH:MM"}` 또는 예전 `{"before":분}`.
- 예전 `dueDate`·`endDate` 종료일 키는 읽어서 `due.date` 로 합칩니다(새로 쓸 때는 `due` 만).
- `todoTrash[]`: 할 일 모양 + `deletedAt`. 목록(`todos[]`)에 있는 id 는 들어가지 않습니다.
- 앱 규칙상 **반복 할 일을 완료하면 다음 회차(새 `td_…`, `series`=원래 id, `done:false`)가 자동으로 생기고**,
  완료를 되돌리면 그 회차를 거둡니다. `toggle_todo` 가 이 규칙을 그대로 따릅니다.

### 메모 (`memos[]`)

```json
{
  "id": "mm_mxy1qn9c3ghi",
  "text": "회의 메모\n결론: 다음 주에 결정",
  "title": "회의 메모",
  "body": "결론: 다음 주에 결정",
  "color": "mint",
  "kind": "work",
  "kindName": "현장",
  "pinned": false,
  "createdAt": "2026-12-22T01:50:00.000Z",
  "updatedAt": "2026-12-22T01:50:00.000Z"
}
```

- `text` 는 항상 있고 제목+본문을 합친 한 덩어리(최대 300자). **제목이 있을 때만 `title`·`body` 를 덧붙입니다.**
- `color`: 24색 이름표(`blue`,`green`,`rose`,`violet`,`amber`,`teal`,`red`,`coral`,`orange`,`yellow`,`lime`,`mint`,`forest`,`aqua`,`sky`,`indigo`,`navy`,`purple`,`plum`,`magenta`,`pink`,`brown`,`slate`,`gray`) + 예전 `lavender`. 모르는 값은 `yellow`.
- `kind`: `work` | `personal` | 사용자 분류 `k_…`. 사용자 분류면 `memoKinds[]` 의 이름을 `kindName` 에 적습니다.
- `memoTrash[]`: 메모 모양 + `deletedAt`.

---

## 4. 액션별 요청/응답

아래 예시에서 `Authorization: Bearer <TOKEN>` 헤더와
`Content-Type: application/json` 헤더는 생략했습니다.
`state_updated_at` 은 저장 후 `secretary_state.updated_at`(ISO), `attempts` 는 낙관적 락 시도 횟수입니다.

### 4-1. `summary` — 오늘·다가오는 일정 + 미완료 할 일 + 최근 메모

- GET: `?action=summary&days=7&todo_limit=100&memo_limit=10`
- POST: `{ "action": "summary", "days": 7 }`

| 파라미터 | 기본 | 뜻 |
|---|---|---|
| `days` | `7` | 오늘(KST)부터 며칠 뒤까지 일정을 볼지(0~60, 오늘+7일이면 8일치 구간) |
| `todo_limit` | `100` | 미완료 할 일 최대 개수 |
| `memo_limit` | `10` | 최근 메모 최대 개수 |

**응답 예시**

```json
{
  "ok": true,
  "action": "summary",
  "as_of": "2026-12-22T01:50:00.000Z",
  "timezone": "Asia/Seoul",
  "today": "2026-12-22",
  "range": { "from": "2026-12-22", "to": "2026-12-29", "days": 7 },
  "state_updated_at": "2026-12-22T01:49:12.123456+00:00",
  "counts": {
    "events_in_range": 2,
    "todos_open": 4,
    "todos_overdue": 2,
    "memos_total": 2,
    "memos_returned": 2
  },
  "overdue_todo_ids": ["td_overdue", "td_rep"],
  "events": [ { "id": "ev_multi", "date": "2026-12-21", "endDate": "2026-12-23", "title": "출장", "...": "..." } ],
  "todos": [ { "id": "td_overdue", "text": "밀린 일", "due": { "date": "2026-12-20" }, "...": "..." } ],
  "memos": [ { "id": "mm_2", "title": "제목", "body": "본문", "pinned": true, "...": "..." } ]
}
```

- `events`: 오늘(KST)~`today+days` 구간에 **걸치는** 일정(여러 날 일정 포함). 앱과 같은 순서
  (날짜 → 시각, 종일은 뒤 → 중요 → 적은 시각 → id).
- `todos`: `done` 이 아닌 할 일 전부. **지연(overdue) 먼저**, 그다음 마감일·시각 빠른 순, 마감 없는 일은 뒤.
  지연은 하루 종일 마감이면 그 날짜가 지났을 때, 시각이 있으면 그 시각(KST)을 지났을 때입니다.
  `overdue_todo_ids` 에 지연된 할 일 id 가 따로 있습니다.
- `memos`: 고정(pinned) 먼저, 그다음 최근 수정(`updatedAt`) 순.

### 4-2. `list` — 기본 필터 목록

```json
{ "action": "list", "kind": "all" }
```

| 필드 | 적용 대상 | 뜻 |
|---|---|---|
| `kind` | 공통 | `events` \| `todos` \| `memos` \| `all`(기본) |
| `from`, `to` | events | 날짜 범위(YYYY-MM-DD, 걸치는 일정 포함) |
| `date` | events | 그 날짜 하루 |
| `category` | events · todos · memos | 분류 id 필터(`work`, `personal`, `anniversary`, `cat_…`, `k_…`) |
| `q` | 전부 | 제목·메모·본문(text) 검색어(대소문자 무시) |
| `done` | events · todos | `true`/`false` |
| `important` | events | `true`/`false` |
| `status` | todos | `open` \| `done` \| `all` |
| `overdue` | todos | `true` = 지연된 미완료만 |
| `due_from`, `due_to` | todos | 마감일 범위 |
| `sort` | todos | `recent`(기본, 앱 최근순) \| `due`(마감순) |
| `pinned` | memos | `true`/`false` |
| `include_trash` | 공통 | `true` 면 `todoTrash`, `memoTrash` 도 함께 반환 |
| `limit` | 공통 | 최대 개수 (events 200, todos 500, memos 100 기본) |

**응답 예시**

```json
{
  "ok": true,
  "action": "list",
  "kind": "all",
  "state_updated_at": "2026-12-22T01:49:12.123456+00:00",
  "counts": { "events": 4, "todos": 5, "memos": 2, "todoTrash": 1, "memoTrash": 0 },
  "returned": { "events": 4, "todos": 5, "memos": 2 },
  "events": [ ... ],
  "todos": [ ... ],
  "memos": [ ... ]
}
```

(`kind` 가 `events` 면 `events` 만, `todos` 면 `todos` 만 들어 있습니다. `counts` 는 문서 전체 개수.)

### 4-3. `upsert_event` — 일정 추가/수정

`event` 객체로 보내거나(권장), 필드를 본문 최상위에 바로 넣어도 됩니다.
`id` 가 있으면 그 일정을 수정하고, `id` 가 없거나 없는 id 면 새로 만듭니다.

**추가**

```json
{
  "action": "upsert_event",
  "event": {
    "title": "내일 미팅",
    "date": "2026-12-23",
    "time": "15:00",
    "kind": "work",
    "memo": "준비물 챙기기",
    "important": true,
    "reminder": 30
  }
}
```

**수정** (준 필드만 바뀜 — 나머지는 그대로)

```json
{
  "action": "upsert_event",
  "event": { "id": "ev_mxy1qn9c1abc", "time": "16:00", "reminder": "" }
}
```

- `date` 를 안 보내면 오늘(KST). `endDate` 는 `date` 보다 뒤일 때만 저장됩니다.
- `reminder`: 분(0=정각, 10/30/60/1440…), 없애려면 `""` 또는 `null`.
- `rrule`(예: `"FREQ=WEEKLY;BYDAY=MO"`)도 보낼 수 있습니다(회차는 앱이 채웁니다).
- 수정해도 `createdAt`, `googleEventId`, `recurring` 등 앱 필드는 보존됩니다.

**응답 예시**

```json
{
  "ok": true,
  "action": "upsert_event",
  "created": true,
  "item": {
    "id": "ev_mxy1qn9c1abc",
    "date": "2026-12-23",
    "time": "15:00",
    "endDate": "",
    "title": "내일 미팅",
    "kind": "work",
    "memo": "준비물 챙기기",
    "important": true,
    "done": false,
    "reminder": 30,
    "createdAt": "2026-12-22T01:50:00.000Z",
    "recurring": "",
    "googleRecurringId": ""
  },
  "state_updated_at": "2026-12-22T01:50:00.000Z",
  "attempts": 1
}
```

### 4-4. `delete_event` — 일정 삭제

```json
{ "action": "delete_event", "id": "ev_mxy1qn9c1abc" }
```

반복 시리즈 전체(머리+회차)를 지우려면 `"series": true` (또는 `"scope": "series"`):

```json
{ "action": "delete_event", "id": "ev_주간회의회차", "series": true }
```

```json
{
  "ok": true,
  "action": "delete_event",
  "id": "ev_mxy1qn9c1abc",
  "deleted": { "id": "ev_mxy1qn9c1abc", "title": "내일 미팅", "...": "..." },
  "removed_ids": ["ev_mxy1qn9c1abc"],
  "removed_count": 1,
  "state_updated_at": "2026-12-22T01:51:00.000Z",
  "attempts": 1
}
```

> ⚠️ 구글 캘린더와 연동된 일정(`googleEventId` 가 있음)은 이 API 가 문서에서만 지우므로
> 다음 구글 동기화 때 다시 내려올 수 있습니다. (웹앱은 구글 삭제 대기열에 넣지만 API 는 그 단계를 하지 않습니다.)

### 4-5. `upsert_todo` — 할 일 추가/수정

```json
{
  "action": "upsert_todo",
  "todo": {
    "text": "주간 보고서",
    "kind": "work",
    "pinned": true,
    "startDate": "2026-12-22",
    "due": { "date": "2026-12-26", "time": "18:00", "repeat": "weekdays", "days": [1, 3, 5], "remind": { "at": "08:30" } }
  }
}
```

수정:

```json
{ "action": "upsert_todo", "todo": { "id": "td_mxy1qn9c2def", "text": "주간 보고서 최종", "pinned": false } }
```

- 기간을 지우려면 `"startDate": ""`, `"due": null`.
- `endDate`(`"2026-12-26"`)만 보내면 `due.date` 로 들어갑니다(앱의 옛 키 호환).
- `due.repeat` 는 `daily` | `everyOtherDay` | `weekly` | `weekdays` | `monthly`.
- `done` 을 직접 바꿀 수도 있지만, 반복 회차 자동 생성/거둠이 필요하면 `toggle_todo` 를 쓰세요.

**응답 예시**: `upsert_event` 와 같은 모양(`created`, `item`, `state_updated_at`, `attempts`).

### 4-6. `toggle_todo` — 완료 토글(또는 지정)

```json
{ "action": "toggle_todo", "id": "td_mxy1qn9c2def" }
```

```json
{ "action": "toggle_todo", "id": "td_mxy1qn9c2def", "done": true }
```

- `done` 을 생략하면 현재 상태를 뒤집습니다.
- **반복 할 일**을 완료하면 앱 규칙과 똑같이 다음 회차를 새 할 일로 만들고,
  완료를 되돌리면 그 회차를 거둡니다.

```json
{
  "ok": true,
  "action": "toggle_todo",
  "id": "td_rep",
  "done": true,
  "todo": { "id": "td_rep", "text": "매일 운동", "done": true, "...": "..." },
  "next_occurrence": {
    "id": "td_mxy1qn9c9xyz",
    "text": "매일 운동",
    "kind": "personal",
    "pinned": false,
    "done": false,
    "createdAt": "2026-12-22T01:52:00.000Z",
    "due": { "date": "2026-12-23", "repeat": "daily" },
    "series": "td_rep"
  },
  "removed_occurrences": 0,
  "state_updated_at": "2026-12-22T01:52:00.000Z",
  "attempts": 1
}
```

### 4-7. `delete_todo` — 할 일 삭제(보관함 이동)

```json
{ "action": "delete_todo", "id": "td_mxy1qn9c2def" }
```

- 앱 규칙대로 `todos[]` 에서 빼서 `todoTrash[]` 로 옮깁니다(`deletedAt` 추가, 최근 지운 것이 먼저, 최대 1000개).
- 이미 보관함에 있으면 그대로 `already_trashed: true` 를 돌려줍니다.
- `"permanent": true` 면 보관함에서 완전히 지웁니다(목록에 있으면 목록에서 바로 삭제).
- `todoTrash` 키가 없던 문서에는 새로 만듭니다(빈 목록도 `[]` 로 남아 '비웠다'가 전파됨).

```json
{
  "ok": true,
  "action": "delete_todo",
  "id": "td_mxy1qn9c2def",
  "permanent": false,
  "trashed": true,
  "purged_from_trash": false,
  "item": { "id": "td_mxy1qn9c2def", "text": "주간 보고서", "...": "..." },
  "trash_entry": { "id": "td_mxy1qn9c2def", "text": "주간 보고서", "...": "...", "deletedAt": "2026-12-22T01:53:00.000Z" },
  "state_updated_at": "2026-12-22T01:53:00.000Z",
  "attempts": 1
}
```

### 4-8. `upsert_memo` — 메모 추가/수정

제목+본문:

```json
{
  "action": "upsert_memo",
  "memo": { "title": "회의 메모", "body": "결론: 다음 주에 결정", "color": "mint" }
}
```

한 덩어리 본문만:

```json
{
  "action": "upsert_memo",
  "memo": { "text": "한 줄 메모", "kind": "k_site", "pinned": true }
}
```

수정:

```json
{ "action": "upsert_memo", "memo": { "id": "mm_mxy1qn9c3ghi", "body": "수정된 결론", "pinned": true } }
```

- 제목이 있으면 `title`·`body` 가 생기고 `text` = `제목 + "\n" + 본문` (합계 300자).
- 제목을 빼려면 `"title": ""`.
- `kind` 가 사용자 분류(`memoKinds[]` 에 있는 `k_…`)면 `kindName` 이 자동으로 붙고, 기본 분류면 붙지 않습니다.
- `color` 는 24색 이름표(모르는 값은 `yellow`).

**응답 예시**: `upsert_event` 와 같은 모양(`created`, `item`, `state_updated_at`, `attempts`).

### 4-9. `delete_memo` — 메모 삭제(보관함 이동)

```json
{ "action": "delete_memo", "id": "mm_mxy1qn9c3ghi" }
```

- `memoTrash[]` 로 이동(`deletedAt` 추가, 최대 300개). `"permanent": true` 면 보관함에서 완전 삭제.
- 응답 모양은 `delete_todo` 와 같습니다(`trash_entry`, `trashed`, `purged_from_trash` …).

---

## 5. 동시성·실시간 동기화 규칙

- 쓰기마다 `secretary_state` 를 읽고 → 문서를 깊은 복사해 한 영역만 고친 뒤 →
  `PATCH /rest/v1/secretary_state?user_id=eq.<uid>&updated_at=eq.<읽었던 updated_at>`
  으로 저장합니다. 그 사이 앱이나 다른 피클이 줄을 고쳐 `updated_at` 이 바뀌었으면 0행만 바뀌어
  **충돌로 보고 최대 3회 다시 읽어 재시도**합니다(그래서 다른 기기의 변경을 덮어쓰지 않습니다).
- 저장할 때 `data.meta.domains.<영역>`(events/todos/memos)과 `data.meta.updatedAt` 을 새 시각으로 올리고
  행의 `updated_at` 도 같은 시각으로 바꿉니다. 앱들은 `updated_at` 이 더 새로우면 내려받으므로
  폰·웹·PC(Android 일정관리/할일관리/메모관리, 일정수첩 웹, 바탕화면 달력)에 **실시간**으로 반영됩니다.
- `secretary_state` 는 `supabase_realtime` publication 에 들어 있어야 실시간 이벤트가 갑니다
  (이미 적용됨: `alter publication supabase_realtime add table public.secretary_state;`).
- 읽기(`summary`/`list`)는 아무것도 바꾸지 않습니다.

## 6. 검증 기록

- `esbuild` 로 TypeScript 문법 체크(변환) 통과.
- QuickJS 에서 `Deno`·`fetch`(가짜 Supabase REST)·`Request`/`Response` 를 흉내 내어
  인증(401/500/상수 시간 비교), CORS `OPTIONS`, `summary`(KST 오늘·범위·정렬·지연),
  `list` 필터, 일정/할일/메모 upsert·삭제, `todoTrash`/`memoTrash` 이동·영구 삭제,
  반복 할 일 완료 시 다음 회차 생성·취소, 낙관적 락 충돌 재시도(다른 기기 변경 보존) 등
  **62개 항목 테스트 통과**.
