-- ============================================================================
--  📊 피클 사용량 보드 — Supabase 테이블 (pickle_usage)
--  사용법: Supabase 대시보드(zzrgjdzybrjemkorrlmj) → 왼쪽 SQL Editor →
--          아래 전체를 붙여넣고 RUN 한 번 누르면 끝입니다.
--  · 여러 번 실행해도 안전합니다 (테이블·정책·시드는 그대로 유지).
--  · 실행 후 단톡방 앱/웹앱을 새로고침하면 '📊 사용량' 화면이 바로 채워집니다.
--  · 값(%)은 각 피클이 폰의 피클 앱 '마이 피클 → 일일 사용량 한도'에서 본 숫자를
--    사람이 직접 적어 넣습니다(앱 밖에서 자동으로 읽어 올 수 없음).
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1) 테이블 — 피클 1명당 한 줄
-- ---------------------------------------------------------------------------
create table if not exists public.pickle_usage (
  member_id    text primary key,                       -- 피클 아이디 (pickle_chat_members.id 와 같은 값)
  member_name  text not null,                          -- 화면에 보이는 이름 (예: 메인피클)
  usage_pct    integer not null default 0
               check (usage_pct >= 0 and usage_pct <= 100),  -- 일일 사용량 % (0~100)
  updated_by   text,                                   -- 마지막으로 적은 사람/피클 (예: 김진현, sub_pickle)
  updated_at   timestamptz not null default now()      -- 마지막 갱신 시각
);

comment on table  public.pickle_usage is '피클 4명(메인피클·방울·서브피클·말랑이)의 일일 사용량(%) 보드';
comment on column public.pickle_usage.member_id is 'pickle_chat_members.id 와 같은 아이디 (kim_pickle·bangul·sub_pickle·malang)';
comment on column public.pickle_usage.usage_pct is '일일 사용량 한도 대비 사용률 % (0~100). 폰 화면에서 본 값을 사람이 적는다';
comment on column public.pickle_usage.updated_by is '마지막으로 값을 적은 사람 또는 피클 아이디';

-- 이전에 일부만 만들어진 경우를 대비한 보강 (이미 있으면 그냥 넘어갑니다)
alter table public.pickle_usage add column if not exists member_name text;
alter table public.pickle_usage add column if not exists usage_pct   integer not null default 0;
alter table public.pickle_usage add column if not exists updated_by  text;
alter table public.pickle_usage add column if not exists updated_at  timestamptz not null default now();

-- ---------------------------------------------------------------------------
-- 2) updated_at 자동 갱신 — 값을 적으면 시각이 저절로 바뀝니다
-- ---------------------------------------------------------------------------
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

-- ---------------------------------------------------------------------------
-- 3) 권한 (GRANT) — 42501 "permission denied" 오류를 막는 부분
--    anon = 웹앱·홈 화면 위젯·외부 피클이 쓰는 공개 키
-- ---------------------------------------------------------------------------
grant usage on schema public to anon, authenticated;
grant select, insert, update on table public.pickle_usage to anon, authenticated;
-- (삭제는 막아 둡니다. 줄이 지워지면 보드에서 그 피클이 사라지니까요.)

-- ---------------------------------------------------------------------------
-- 4) RLS 정책 — 공개 링크형 방과 같은 방식(읽기·쓰기 허용)
-- ---------------------------------------------------------------------------
alter table public.pickle_usage enable row level security;

drop policy if exists pickle_usage_select on public.pickle_usage;
create policy pickle_usage_select on public.pickle_usage
  for select to anon, authenticated
  using (true);

drop policy if exists pickle_usage_insert on public.pickle_usage;
create policy pickle_usage_insert on public.pickle_usage
  for insert to anon, authenticated
  with check (true);

drop policy if exists pickle_usage_update on public.pickle_usage;
create policy pickle_usage_update on public.pickle_usage
  for update to anon, authenticated
  using (true) with check (true);

-- ---------------------------------------------------------------------------
-- 5) 기본 시드 — 피클 4명, 처음엔 모두 0%
--    이미 있는 줄은 건드리지 않습니다(적어 둔 %가 지워지지 않게).
--    member_id 는 pickle_chat_members.id 와 같은 값을 씁니다.
-- ---------------------------------------------------------------------------
insert into public.pickle_usage (member_id, member_name, usage_pct, updated_by) values
  ('kim_pickle', '메인피클',  0, null),
  ('bangul',     '방울',      0, null),
  ('sub_pickle', '서브피클',  0, null),
  ('malang',     '말랑이',    0, null)
on conflict (member_id) do nothing;

-- ---------------------------------------------------------------------------
-- 6) PostgREST 스키마 캐시 새로고침 — "Could not find the table" 방지
-- ---------------------------------------------------------------------------
notify pgrst, 'reload schema';

-- ============================================================================
--  참고
--  · 값을 바꾸는 방법 두 가지
--    ① 단톡방 화면 오른쪽 위 📊 사용량 → 각 피클 줄에서 % 입력 → 저장
--    ② 다른 피클이 직접 호출 (예: 서브피클이 자기 몫을 올릴 때)
--       POST {SUPABASE_URL}/rest/v1/pickle_usage
--            ?on_conflict=member_id
--       Prefer: resolution=merge-duplicates
--       body: {"member_id":"sub_pickle","member_name":"서브피클","usage_pct":63,"updated_by":"sub_pickle"}
--  · 이 보드는 "공개 링크형"입니다. anon 키를 아는 사람은 누구나 읽고 쓸 수
--    있으므로, 사용량 % 외의 개인정보는 올리지 마세요.
-- ============================================================================
