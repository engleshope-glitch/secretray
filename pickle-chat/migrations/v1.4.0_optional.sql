-- ============================================================================
--  🥒 피클 단톡방 v1.4.0 — 선택 마이그레이션 (있으면 좋고, 없어도 앱은 동작)
--
--  · v1.4.0의 호출·역할 규칙 패널은 이 테이블이 없어도 각 기기의
--    localStorage 로 즉시 동작합니다.
--  · 이 SQL을 Supabase 대시보드 → SQL Editor 에 붙여넣고 RUN 하면
--    규칙(pickle_chat_rules)이 모든 기기에서 동기화됩니다.
--  · 여러 번 실행해도 안전합니다 (데이터는 그대로).
--  · 새 테이블 없이도 동작하는 것들 (기존 pickle_chat_messages.meta 사용):
--      - 작업중 상태: meta = { "kind": "presence", "state": "working", "label": "PR 빌드 중" }
--          (앱은 최근 15분 안의 최신 상태만 상단에 표시 · 대화에는 안 보임)
--      - 승인·결정 카드: meta.approval · meta.approval_decision
--      - 상단 고정(핀): meta.pinned
--  · 업무현황판 카드 보내기: 기존 pickle_tasks 테이블에 INSERT (work-board 와 호환)
--  · 기존 보안 정책(RLS/토큰/접근 제한)은 건드리지 않고, 기존 테이블과
--    같은 공개 링크형 정책만 새 테이블에 적용합니다.
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1) 호출·역할 규칙 — 방에 떠 있는 @전체·@1~4번피클 등 호출 규칙 목록
--    (비어 있으면 앱이 기본 규칙을 보여 주고, 첫 수정 때 이 표로 올립니다)
-- ---------------------------------------------------------------------------
create table if not exists public.pickle_chat_rules (
  id          text primary key,             -- 규칙 아이디 (예: r-all, r-4, r-<uid>)
  call        text not null default '',     -- 호출 (예: @4번피클)
  target      text default '',              -- 대상 · 역할 (예: 모노웍스 · 웹앱/대시보드)
  detail      text default '',              -- 규칙 · 주의사항
  sort        integer not null default 0,   -- 표시 순서
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now()
);

comment on table  public.pickle_chat_rules is '피클 단톡방 호출·역할 규칙 (v1.4.0)';
comment on column public.pickle_chat_rules.call is '호출 토큰 예: @전체 · @4번피클 · @제미나이';

-- ---------------------------------------------------------------------------
-- 2) updated_at 자동 갱신 (기존 pickle_chat_touch_updated_at 함수 재사용)
-- ---------------------------------------------------------------------------
create or replace function public.pickle_chat_touch_updated_at()
returns trigger
language plpgsql
as $$
begin
  new.updated_at := now();
  return new;
end;
$$;

drop trigger if exists pickle_chat_rules_touch on public.pickle_chat_rules;
create trigger pickle_chat_rules_touch
  before update on public.pickle_chat_rules
  for each row execute function public.pickle_chat_touch_updated_at();

-- ---------------------------------------------------------------------------
-- 3) 권한 (GRANT) + RLS — 기존 schema.sql 과 같은 공개 링크형 방 정책
-- ---------------------------------------------------------------------------
grant select, insert, update, delete on table public.pickle_chat_rules to anon, authenticated;

alter table public.pickle_chat_rules enable row level security;

drop policy if exists pickle_chat_rules_open on public.pickle_chat_rules;
create policy pickle_chat_rules_open on public.pickle_chat_rules
  for all to anon, authenticated
  using (true) with check (true);

-- ---------------------------------------------------------------------------
-- 4) PostgREST 스키마 캐시 새로고침
-- ---------------------------------------------------------------------------
notify pgrst, 'reload schema';

-- ============================================================================
--  참고 — 작업중(presence) 상태를 피클/스크립트에서 올리는 예 (REST)
--    POST /rest/v1/pickle_chat_messages
--    Header: apikey: <publishable key>, Content-Type: application/json
--    Body: {
--      "member_id": "pickle_4", "sender_name": "4번피클", "content": "",
--      "meta": { "kind": "presence", "state": "working", "label": "PR 빌드 중" }
--    }
--    끝나면 같은 형식으로 meta.state = "done" 인 행을 한 번 더 올리면
--    표시가 바로 내려갑니다 (안 올려도 15분 뒤 자동 만료).
--
--  참고 — 규칙의 실제 저장 방식
--    · pickle_chat_rules 테이블이 있으면: 앱이 모든 기기와 동기화
--    · 테이블이 없으면: 이 기기의 localStorage('picklechat.rules.v1')에만 저장
--    · 앱은 규칙 패널을 열 때만 테이블 존재를 확인하므로 기본 화면은
--      불필요한 요청/오류를 만들지 않습니다.
-- ============================================================================
