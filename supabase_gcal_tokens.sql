-- ============================================================================
-- 일정수첩 v1.11 · 구글 캘린더 영구 로그인 토큰 테이블
--   Supabase 대시보드 → SQL Editor 에 이 파일 전체를 붙여넣고 RUN 하세요.
--   여러 번 실행해도 안전합니다(if not exists / or replace).
--
--   · refresh_token 은 Edge Function(gcal-token)만 읽고 씁니다.
--   · RLS 를 켜고 정책을 하나도 만들지 않아, 앱(anon·authenticated)에서는
--     SELECT 조차 할 수 없습니다. service_role(Edge Function)만 RLS 를 우회합니다.
-- ============================================================================

create table if not exists public.gcal_tokens (
  user_id       uuid        primary key references auth.users (id) on delete cascade,
  refresh_token text        not null,
  scope         text        not null default '',
  token_type    text        not null default 'Bearer',
  email         text        not null default '',
  created_at    timestamptz not null default now(),
  updated_at    timestamptz not null default now()
);

comment on table  public.gcal_tokens is '일정수첩 v1.11: 사용자별 구글 캘린더 refresh token (Edge Function gcal-token 전용)';
comment on column public.gcal_tokens.refresh_token is '구글 OAuth refresh token — 클라이언트에 절대 내려보내지 않는다';

-- ---------------------------------------------------------------------------
-- 1) RLS: 켜기만 하고 정책은 만들지 않는다 = 로그인 사용자도 직접 접근 불가
-- ---------------------------------------------------------------------------
alter table public.gcal_tokens enable row level security;

-- 테이블 권한도 회수해 둔다(정책이 없어도 막히지만, 이중으로 잠근다)
revoke all on table public.gcal_tokens from anon, authenticated;

-- Edge Function 은 service_role 키로 접근한다 (RLS 우회 + 아래 권한)
grant select, insert, update, delete on table public.gcal_tokens to service_role;

-- ---------------------------------------------------------------------------
-- 2) updated_at 자동 갱신
-- ---------------------------------------------------------------------------
create or replace function public.gcal_tokens_touch_updated_at()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
  new.updated_at = now();
  return new;
end;
$$;

drop trigger if exists gcal_tokens_touch on public.gcal_tokens;
create trigger gcal_tokens_touch
  before update on public.gcal_tokens
  for each row execute function public.gcal_tokens_touch_updated_at();

-- ---------------------------------------------------------------------------
-- 3) 확인 (선택) — 아래 결과가 rls_enabled = true 로 나오면 정상
-- ---------------------------------------------------------------------------
-- select relname, relrowsecurity as rls_enabled
--   from pg_class where oid = 'public.gcal_tokens'::regclass;
--
-- select grantee, privilege_type
--   from information_schema.role_table_grants
--  where table_schema = 'public' and table_name = 'gcal_tokens'
--  order by grantee, privilege_type;
