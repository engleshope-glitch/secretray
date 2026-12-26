-- ============================================================================
-- 쌀먹 대시보드 v1.3.20 · 계정 동기화 테이블 (사용자별 개인 상태 1행)
--   Supabase 대시보드 → SQL Editor 에 이 파일 전체를 붙여넣고 RUN 하세요.
--   여러 번 실행해도 안전합니다(if not exists / drop policy if exists).
--
--   · 한 사람이 한 줄(user_id = auth.users.id)만 갖는다.
--   · 로그인한 본인만 자기 줄을 읽고·쓰고·지울 수 있다(RLS).
--   · 앱은 이메일·비밀번호 로그인(auth/v1/token)으로 받은 access token 을
--     Authorization: Bearer 헤더에 넣어 REST(/rest/v1/ssalmeok_state)로만 접근한다.
--   · data(jsonb) 내용: { v, app, state, layout, approvals }
--       state     — 수익·경품·설문 패널·루틴·설정(목표 금액·테마·점검 기준 등) 전체
--       layout    — 화면 타일 순서·숨김
--       approvals — 승인 대기 확인 체크(항목별 확인/보류 시각 포함)
-- ============================================================================

create table if not exists public.ssalmeok_state (
  user_id    uuid        primary key references auth.users (id) on delete cascade,
  data       jsonb       not null default '{}'::jsonb,
  updated_at timestamptz not null default now()
);

comment on table  public.ssalmeok_state is '쌀먹 대시보드 v1.3.20: 사용자별 개인 상태(수익·응모·루틴·타일 배치·승인 확인) 동기화';
comment on column public.ssalmeok_state.data is '앱 개인 상태 JSON ({ v, app, state, layout, approvals })';
comment on column public.ssalmeok_state.updated_at is '마지막 동기화 시각 (앱이 올린 ISO 시각, 서버 기본값 now())';

-- ---------------------------------------------------------------------------
-- 1) RLS — 본인 줄만 읽기·쓰기·지우기
-- ---------------------------------------------------------------------------
alter table public.ssalmeok_state enable row level security;
grant select, insert, update, delete on table public.ssalmeok_state to authenticated;

drop policy if exists ssalmeok_state_own_select on public.ssalmeok_state;
create policy ssalmeok_state_own_select on public.ssalmeok_state
  for select to authenticated using (auth.uid() = user_id);

drop policy if exists ssalmeok_state_own_insert on public.ssalmeok_state;
create policy ssalmeok_state_own_insert on public.ssalmeok_state
  for insert to authenticated with check (auth.uid() = user_id);

drop policy if exists ssalmeok_state_own_update on public.ssalmeok_state;
create policy ssalmeok_state_own_update on public.ssalmeok_state
  for update to authenticated using (auth.uid() = user_id) with check (auth.uid() = user_id);

drop policy if exists ssalmeok_state_own_delete on public.ssalmeok_state;
create policy ssalmeok_state_own_delete on public.ssalmeok_state
  for delete to authenticated using (auth.uid() = user_id);

-- 로그인 전(anon)에는 열지 않는다 — 정책·권한 모두 없음
revoke all on table public.ssalmeok_state from anon;

-- ---------------------------------------------------------------------------
-- 2) 확인 (선택) — rls_enabled = true, 정책 4개가 보이면 정상
-- ---------------------------------------------------------------------------
-- select relname, relrowsecurity as rls_enabled
--   from pg_class where oid = 'public.ssalmeok_state'::regclass;
-- select policyname, cmd from pg_policies
--   where schemaname = 'public' and tablename = 'ssalmeok_state' order by policyname;
