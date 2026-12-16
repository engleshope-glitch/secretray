-- ============================================================================
--  🥒 피클 단톡방 — FCM 토큰 테이블 (v1.2.0 실시간 푸시)
--  사용법: Supabase 대시보드 → 왼쪽 SQL Editor → 아래 전체를 붙여넣고 RUN
--  · 여러 번 실행해도 안전합니다(있으면 그대로 둡니다).
--  · 앱(안드로이드)이 자기 FCM 토큰을 이 표에 올리고, Edge Function 이 이 표를
--    읽어 푸시를 보냅니다. 토큰 하나당 한 줄(주 키 = token).
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1) 테이블
-- ---------------------------------------------------------------------------
create table if not exists public.pickle_chat_fcm_tokens (
  token       text primary key,                    -- FCM 등록 토큰(기기마다 하나)
  member_id   text,                                -- 이 토큰을 올린 멤버 id (예: sub_pickle)
  platform    text not null default 'android',     -- 지금은 android 만 씁니다
  updated_at  timestamptz not null default now()   -- 마지막으로 토큰을 올린 시각
);

comment on table  public.pickle_chat_fcm_tokens is '피클 단톡방 FCM 등록 토큰 — 앱이 올리고 Edge Function 이 읽습니다';
comment on column public.pickle_chat_fcm_tokens.member_id is 'pickle_chat_members.id (없으면 null). 이 값이 메시지의 member_id 와 같으면 푸시를 보내지 않습니다(내 글은 알리지 않음)';

-- 이전에 일부만 만들어진 경우를 대비한 보강
alter table public.pickle_chat_fcm_tokens add column if not exists member_id  text;
alter table public.pickle_chat_fcm_tokens add column if not exists platform   text not null default 'android';
alter table public.pickle_chat_fcm_tokens add column if not exists updated_at timestamptz not null default now();

create index if not exists pickle_chat_fcm_tokens_member_idx
  on public.pickle_chat_fcm_tokens (member_id);

-- ---------------------------------------------------------------------------
-- 2) 권한 (GRANT) — 42501 "permission denied" 를 막는 부분
-- ---------------------------------------------------------------------------
grant usage on schema public to anon, authenticated;
grant select, insert, update, delete on table public.pickle_chat_fcm_tokens to anon, authenticated;

-- ---------------------------------------------------------------------------
-- 3) RLS — 앱이 공개 키(anon)만으로 자기 토큰을 올릴 수 있게 열어 둡니다
--    (단톡방 메시지 표와 같은 "공개 링크형" 방식입니다)
-- ---------------------------------------------------------------------------
alter table public.pickle_chat_fcm_tokens enable row level security;

drop policy if exists pickle_chat_fcm_tokens_open on public.pickle_chat_fcm_tokens;
create policy pickle_chat_fcm_tokens_open on public.pickle_chat_fcm_tokens
  for all to anon, authenticated
  using (true) with check (true);

-- ---------------------------------------------------------------------------
-- 4) PostgREST 스키마 캐시 새로고침 — "Could not find the table" 방지
-- ---------------------------------------------------------------------------
notify pgrst, 'reload schema';

-- ============================================================================
--  확인용 (선택)
--  select * from public.pickle_chat_fcm_tokens order by updated_at desc;
-- ============================================================================
