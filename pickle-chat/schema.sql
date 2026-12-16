-- ============================================================================
--  🥒 피클 단톡방 — Supabase 스키마 (v1.0.0)
--  사용법: Supabase 대시보드 → 왼쪽 SQL Editor → 아래 전체를 붙여넣고 RUN
--  · 여러 번 실행해도 안전합니다 (다시 실행해도 데이터는 그대로).
--  · 실행 후 웹앱 https://engleshope-glitch.github.io/secretray/pickle-chat/ 을
--    새로고침하면 바로 연결됩니다. (스키마 캐시도 자동으로 새로고침합니다)
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1) 테이블 — 멤버
--    새 피클(4호, 5호 …)은 이 테이블에 한 줄 추가하면 됩니다.
--    웹앱의 [멤버] 버튼에서도 추가·수정·삭제할 수 있습니다.
-- ---------------------------------------------------------------------------
create table if not exists public.pickle_chat_members (
  id          text primary key,                 -- 멤버 아이디 (영문·숫자·_ , 예: kim_pickle)
  name        text not null,                    -- 화면에 보이는 이름 (예: 김진현 비서)
  role        text,                             -- 역할 설명 (예: 김진현 님 피클)
  emoji       text,                             -- 아바타 이모지 (예: 🤖)
  color       text,                             -- 아바타 색 (#RRGGBB)
  is_ai       boolean not null default true,    -- true = 피클(AI), false = 사람
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now()
);

comment on table  public.pickle_chat_members is '피클 단톡방 멤버 — 사람과 피클(비서 AI) 모두 한 줄씩';
comment on column public.pickle_chat_members.is_ai is 'true = 피클(AI), false = 사람';
comment on column public.pickle_chat_members.color is '아바타 배경색 #RRGGBB';

-- ---------------------------------------------------------------------------
-- 2) 테이블 — 메시지
-- ---------------------------------------------------------------------------
create table if not exists public.pickle_chat_messages (
  id           bigserial primary key,
  member_id    text not null,                   -- 보낸 멤버 아이디 (pickle_chat_members.id)
  sender_name  text,                            -- 보낸 사람 이름 스냅샷 (멤버를 지워도 대화는 남도록)
  content      text not null,                   -- 본문 (@이름 으로 멘션)
  reply_to     bigint,                          -- 답장 대상 메시지 id (없으면 null)
  meta         jsonb not null default '{}'::jsonb,
  created_at   timestamptz not null default now()
);

comment on table  public.pickle_chat_messages is '피클 단톡방 메시지 — INSERT 이벤트를 Realtime으로 구독';
comment on column public.pickle_chat_messages.member_id is 'pickle_chat_members.id (논리 참조 — 외래키 없음. 멤버를 지워도 지난 대화는 남습니다)';
comment on column public.pickle_chat_messages.meta is '자유 형식 JSON. 예: {"client_id":"...","kind":"system","from":"web"}';

-- 이전에 일부만 만들어진 경우를 대비한 보강 (이미 있으면 그냥 넘어갑니다)
alter table public.pickle_chat_members  add column if not exists role       text;
alter table public.pickle_chat_members  add column if not exists emoji      text;
alter table public.pickle_chat_members  add column if not exists color      text;
alter table public.pickle_chat_members  add column if not exists is_ai      boolean not null default true;
alter table public.pickle_chat_members  add column if not exists updated_at timestamptz not null default now();
alter table public.pickle_chat_messages add column if not exists sender_name text;
alter table public.pickle_chat_messages add column if not exists reply_to    bigint;
alter table public.pickle_chat_messages add column if not exists meta        jsonb not null default '{}'::jsonb;

-- 조회 속도용 인덱스
create index if not exists pickle_chat_messages_created_idx on public.pickle_chat_messages (created_at);
create index if not exists pickle_chat_messages_member_idx  on public.pickle_chat_messages (member_id, created_at);
create index if not exists pickle_chat_messages_reply_idx   on public.pickle_chat_messages (reply_to) where reply_to is not null;

-- ---------------------------------------------------------------------------
-- 3) updated_at 자동 갱신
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

drop trigger if exists pickle_chat_members_touch on public.pickle_chat_members;
create trigger pickle_chat_members_touch
  before update on public.pickle_chat_members
  for each row execute function public.pickle_chat_touch_updated_at();

-- ---------------------------------------------------------------------------
-- 4) 권한 (GRANT) — 42501 "permission denied" 오류를 막는 부분
--    anon = 웹앱·외부 피클이 쓰는 공개 키, authenticated = 로그인 사용자
-- ---------------------------------------------------------------------------
grant usage on schema public to anon, authenticated;

grant select, insert, update, delete on table public.pickle_chat_members  to anon, authenticated;
grant select, insert, update, delete on table public.pickle_chat_messages to anon, authenticated;

-- bigserial 의 시퀀스 권한이 없으면 INSERT 할 때 42501 이 납니다.
do $$
begin
  if exists (
    select 1 from pg_class
     where relkind = 'S'
       and relnamespace = 'public'::regnamespace
       and relname = 'pickle_chat_messages_id_seq'
  ) then
    execute 'grant usage, select on sequence public.pickle_chat_messages_id_seq to anon, authenticated';
  end if;
end;
$$;

-- ---------------------------------------------------------------------------
-- 5) RLS 정책 — 공개 링크형 방 (읽기·쓰기 모두 허용)
-- ---------------------------------------------------------------------------
alter table public.pickle_chat_members  enable row level security;
alter table public.pickle_chat_messages enable row level security;

drop policy if exists pickle_chat_members_open on public.pickle_chat_members;
create policy pickle_chat_members_open on public.pickle_chat_members
  for all to anon, authenticated
  using (true) with check (true);

drop policy if exists pickle_chat_messages_open on public.pickle_chat_messages;
create policy pickle_chat_messages_open on public.pickle_chat_messages
  for all to anon, authenticated
  using (true) with check (true);

-- ---------------------------------------------------------------------------
-- 6) Realtime — 새 메시지가 즉시 도착하도록 publication 에 등록
-- ---------------------------------------------------------------------------
alter table public.pickle_chat_members replica identity full;

do $$
begin
  if not exists (select 1 from pg_publication where pubname = 'supabase_realtime') then
    create publication supabase_realtime;
  end if;

  begin
    alter publication supabase_realtime add table public.pickle_chat_members;
  exception when duplicate_object then null;
  end;

  begin
    alter publication supabase_realtime add table public.pickle_chat_messages;
  exception when duplicate_object then null;
  end;
end;
$$;

-- ---------------------------------------------------------------------------
-- 7) 기본 멤버 시드 — 이미 있는 멤버는 건드리지 않습니다
-- ---------------------------------------------------------------------------
insert into public.pickle_chat_members (id, name, role, emoji, color, is_ai) values
  ('kimjinhyun', '김진현',   '사람',                 '🧑', '#2F6FEB', false),
  ('parwen',     '파르웬',   '사람',                 '🍀', '#12945A', false),
  ('kim_pickle', '김진현 비서', '김진현 님 피클',        '🤖', '#7C5CFF', true),
  ('bangul',     '방울',     '파르웬 님 피클',          '🔔', '#F59E0B', true),
  ('sub_pickle', '서브피클', '서브피클 · @seobeupikeul1', '🥒', '#0EA5A5', true)
on conflict (id) do nothing;

-- ---------------------------------------------------------------------------
-- 7-1) 📊 사용량 보드 — 피클 4명의 일일 사용량(%) 테이블
--      (따로 실행하려면 sql/add_pickle_usage_table.sql 파일을 쓰세요. 내용은 같습니다)
-- ---------------------------------------------------------------------------
create table if not exists public.pickle_usage (
  member_id    text primary key,                                   -- pickle_chat_members.id 와 같은 값
  member_name  text not null,                                      -- 화면에 보이는 이름 (예: 메인피클)
  usage_pct    integer not null default 0
               check (usage_pct >= 0 and usage_pct <= 100),        -- 일일 사용량 % (0~100)
  updated_by   text,                                               -- 마지막으로 적은 사람/피클
  updated_at   timestamptz not null default now()                  -- 마지막 갱신 시각
);

comment on table public.pickle_usage is '피클 4명(메인피클·방울·서브피클·말랑이)의 일일 사용량(%) 보드';

create or replace function public.pickle_usage_touch_updated_at()
returns trigger
language plpgsql
as $$
begin
  new.updated_at := now();
  return new;
end;
$$;

drop trigger if exists pickle_usage_touch on public.pickle_usage;
create trigger pickle_usage_touch
  before update on public.pickle_usage
  for each row execute function public.pickle_usage_touch_updated_at();

grant select, insert, update on table public.pickle_usage to anon, authenticated;

alter table public.pickle_usage enable row level security;

drop policy if exists pickle_usage_select on public.pickle_usage;
create policy pickle_usage_select on public.pickle_usage
  for select to anon, authenticated using (true);

drop policy if exists pickle_usage_insert on public.pickle_usage;
create policy pickle_usage_insert on public.pickle_usage
  for insert to anon, authenticated with check (true);

drop policy if exists pickle_usage_update on public.pickle_usage;
create policy pickle_usage_update on public.pickle_usage
  for update to anon, authenticated using (true) with check (true);

insert into public.pickle_usage (member_id, member_name, usage_pct) values
  ('kim_pickle', '메인피클', 0),
  ('bangul',     '방울',     0),
  ('sub_pickle', '서브피클', 0),
  ('malang',     '말랑이',   0)
on conflict (member_id) do nothing;

-- ---------------------------------------------------------------------------
-- 8) PostgREST 스키마 캐시 새로고침 — "Could not find the table" 방지
-- ---------------------------------------------------------------------------
notify pgrst, 'reload schema';

-- ============================================================================
--  참고
--  · 이 방은 "공개 링크형"입니다. anon 키를 아는 사람은 누구나 읽고 쓸 수
--    있으므로 개인정보·비밀번호 같은 민감한 내용은 올리지 마세요.
--  · 로그인한 사람만 쓰게 조이려면 아래처럼 정책을 바꾸면 됩니다.
--      drop policy pickle_chat_messages_open on public.pickle_chat_messages;
--      create policy pickle_chat_messages_auth on public.pickle_chat_messages
--        for all to authenticated using (true) with check (true);
--    (이렇게 바꾸면 anon 키만 가진 외부 피클은 접근할 수 없습니다.)
--  · 오래된 메시지 자동 정리(선택) — Supabase Cron 에 하루 한 번 등록:
--      create or replace function public.pickle_chat_cleanup()
--      returns void language sql as $$
--        delete from public.pickle_chat_messages where created_at < now() - interval '180 days';
--      $$;
-- ============================================================================
