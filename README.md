# 비서실 · 김진현님 전용 (v1.2)

파일 하나로 동작하는 개인 대시보드 + AI 허브입니다. `index.html`만 있으면 되고, 빌드 과정·외부 라이브러리가 없습니다.
클라우드 동기화를 켜면 폰과 태블릿이 같은 내용을 봅니다.

- 앱: https://engleshope-glitch.github.io/secretray/
- 저장소: https://github.com/engleshope-glitch/secretray
- 실행: `index.html`을 폰(갤럭시)이나 태블릿 브라우저(크롬·삼성 인터넷)로 열기
- 홈 화면 추가: 주소를 연 뒤 크롬 `⋮ → 앱 설치`(또는 홈 화면에 추가). 매니페스트·아이콘·서비스 워커가 있어 크롬에서는 독립 설치형 앱(WebAPK)으로 설치되고 전체 화면으로 열립니다.

## 화면

| 탭 | 내용 |
| --- | --- |
| 홈 | 인사·날짜·시계, 오늘 일정 수/남은 할 일 수, 다음 일정, 대구 날씨·미세먼지 링크, 오늘·D-Day, 할 일 요약, AI 허브 미니, 바로가기 |
| 할 일 | 업무/개인/전체 필터, 빠른 메모 추가, 📌 고정, 완료 체크, 수정·삭제(되돌리기) |
| AI 허브 | 프롬프트 포장기, AI 카드(피클·제미나이·챗GPT·클로드 기본) 추가·수정·삭제, 프롬프트 복사·사이트 열기·피클 앱 열기 |
| 바로가기 | 가계부 기본 연결, 이름·주소·아이콘 자유 추가·수정·삭제 |
| 설정 | 클라우드 동기화(로그인·수동 동기화·로그아웃), 테마(자동/라이트/다크), 저장 상태, JSON 내보내기/불러오기, 전체 초기화 |

## 서비스 워커 (`sw.js`)

- 설치형 앱(WebAPK) 설치 요건을 채우기 위한 최소 구성입니다 (`install` / `activate` / `fetch`).
- 다른 출처 요청(Supabase API 등)은 **가로채지 않고 그대로 통과**시킵니다 — 로그인·동기화는 캐시되지 않습니다.
- 같은 출처는 **network-first**: 새 배포가 항상 먼저 보이고, 오프라인일 때만 캐시를 씁니다.
- `skipWaiting()` + `clients.claim()` 으로 새 버전이 바로 활성화됩니다.

## 피클 앱 열기 (`pickle://`)

- AI 카드의 주소는 `https://…`(사이트) 또는 `pickle://`(앱 딥링크)를 넣을 수 있습니다.
- 피클 카드의 기본 주소는 `pickle://` 이고, 카드 버튼이 **앱 열기**로 나옵니다. 누르면 프롬프트를 클립보드에 복사한 뒤 `window.location.href = 'pickle://'` 로 피클 앱을 부릅니다. 앱이 열리지 않으면 안내 토스트를 보고 직접 전환해 붙여넣으면 됩니다.
- 프롬프트 포장기의 **복사 + AI 열기**도 선택한 카드가 피클이면 같은 방식으로 동작합니다.
- 보안: 허용 목록 방식이라 `http:`, `https:`, `pickle:` 만 통과합니다. `javascript:`, `data:`, `vbscript:`, `file:`, `intent:` 등은 저장·정규화 단계에서 모두 버려집니다(불러오기·클라우드 동기화로 들어온 값 포함). 바로가기는 종전대로 `https://` 만 받습니다.

## 저장

- 키: `jinhyun.secretary.v1` (`localStorage`)
- `localStorage`를 못 쓰면 `sessionStorage` → 메모리 순서로 내려가고 설정 화면에 표시됩니다.
- 백업 JSON 형식: `{ "app": "jinhyun-secretary", "version": 1, "exportedAt": "...", "data": { ... } }`
  (`data`만 있는 파일도 불러올 수 있습니다.)

## 데이터 모양

```js
{
  version: 1,
  meta: { createdAt, updatedAt, welcomeDismissed },
  events:    [{ id, date:"YYYY-MM-DD", time:"HH:MM"|"", title, memo, important, done, createdAt }],
  todos:     [{ id, text, kind:"work"|"personal", pinned, done, createdAt }],
  ai:        [{ id, name, role, url, emoji, color, prompt }],   // prompt 안의 {{input}} 자리에 요청이 들어감
  shortcuts: [{ id, name, url, emoji }],
  settings:  { theme:"auto"|"light"|"dark" }
}
```

## 클라우드 동기화 (폰 ↔ 태블릿)

설정(⚙) 맨 위 **클라우드 동기화**에서 로그인하면, 같은 계정으로 로그인한 기기끼리 일정·할 일·AI 카드·바로가기가 자동으로 맞춰집니다
(Supabase Auth + PostgREST, `fetch` 만 사용, 테이블 `public.secretary_state` 한 줄).

- **새 가입은 받지 않습니다.** 가계부를 만들 때 쓴 이메일·비밀번호로 로그인합니다(같은 Supabase 프로젝트).
- 로그인 전에는 지금처럼 기기 안에만 저장됩니다. 로그아웃해도 기기 기록은 그대로 남습니다.
- 편집하면 800ms 뒤 클라우드에 올리고, 앱을 열거나 다시 화면으로 돌아올 때 최신 내용을 받아옵니다.
- 상태 배지: `로컬 저장` · `동기화 중...` · `동기화됨 ✓` · `동기화 오류`. 오류가 나도 기기 저장은 계속됩니다.
- 처음 로그인할 때 이 기기에 내용이 있으면 이 기기 것을 올리고, 기본 상태(빈 일정·기본 AI)면 클라우드 내용을 받아옵니다.
- 두 기기에서 동시에 고친 경우에는 나중에 저장한 쪽이 이깁니다.

테이블 (Supabase SQL Editor에서 한 번):

```sql
create table if not exists public.secretary_state (
  user_id uuid primary key references auth.users(id) on delete cascade,
  data jsonb not null,
  updated_at timestamptz not null default now()
);
alter table public.secretary_state enable row level security;
create policy "own state" on public.secretary_state
  for all using (auth.uid() = user_id) with check (auth.uid() = user_id);
grant select, insert, update on public.secretary_state to authenticated;
```

## 아이콘

`tools/make_icons.py` 로 생성합니다 (`icon.svg`, `icon-192.png`, `icon-512.png`, maskable 2종, iOS용 180px).

```bash
python3 tools/make_icons.py
```

## 검사

```bash
node projects/secretary-tests/run.js
```

- `<script>` 3개 `node --check` + vm 컴파일
- 일정·할 일·AI·바로가기 CRUD, D-Day 계산, 프롬프트 포장, 저장 계층, JSON 왕복
- 클라우드 동기화 엔진: 충돌 판단(planSync), 세션·토큰 갱신, 디바운스 올리기, 내려받기, 오프라인 오류, 로그아웃, 원격 데이터 직렬화 왕복
- 미니 DOM(`projects/secretary-tests/dom.js`)으로 실제 클릭·입력 흐름까지 검사 (탭 전환, 추가/수정/삭제/되돌리기, 테마, 내보내기/불러오기/초기화, 다시 열었을 때 복원, 모의 `fetch`로 로그인 → 배지 → 올리기)

## 백업

앱 안의 설정에서 JSON으로 내보내기/불러오기가 됩니다. 브라우저 저장소를 지우면 데이터가
사라지므로 가끔 내보내 두는 것을 권합니다.
