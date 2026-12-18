-- ============================================================================
--  🧰 부자재 재고관리(sub-material-inventory) — Supabase 테이블
--
--  사용법: Supabase 대시보드(zzrgjdzybrjemkorrlmj) → 왼쪽 SQL Editor →
--          아래 전체를 붙여넣고 RUN 한 번 누르면 끝입니다.
--  · 여러 번 실행해도 안전합니다 (if not exists / or replace / drop policy if exists).
--  · 원판재고(panel-inventory) · 자재관리(material-inventory)와 같은 Supabase
--    프로젝트·같은 계정을 씁니다. 앱에서 이메일로 로그인하면 동기화됩니다.
--  · 테이블은 한 줄(user_id 당 한 행)이고, data(jsonb) 안에 품목(items) ·
--    입출고 기록(transactions) · 삭제 표시(tombstones)가 함께 들어갑니다.
--  · 실행 후 웹앱 https://engleshope-glitch.github.io/secretray/sub-material-inventory/
--    을 열어 [☰ → 로그인] 하면 폰·PC가 자동으로 같은 재고를 봅니다.
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1) 테이블 — 사용자 1명당 한 줄 (앱 하나의 자료 한 벌)
-- ---------------------------------------------------------------------------
create table if not exists public.sub_material_inventory_state (
  user_id    uuid primary key references auth.users (id) on delete cascade,
  data       jsonb not null default '{}'::jsonb,      -- 품목·입출고 기록·삭제 표시
  updated_at timestamptz not null default now()       -- 마지막 저장 시각 (3~4초 폴링 확인용)
);

comment on table  public.sub_material_inventory_state is '부자재 재고관리 앱: 사용자별 품목·입출고 기록 단일 상태 행';
comment on column public.sub_material_inventory_state.data is 'jsonb: { version, items[], transactions[], tombstones{}, createdAt, updatedAt }';
comment on column public.sub_material_inventory_state.updated_at is '마지막으로 저장된 시각. 앱은 이 값이 바뀌면 전체 자료를 다시 받아 병합한다';

-- 이전에 일부만 만들어진 경우를 대비한 보강
alter table public.sub_material_inventory_state add column if not exists data jsonb not null default '{}'::jsonb;
alter table public.sub_material_inventory_state add column if not exists updated_at timestamptz not null default now();

-- ---------------------------------------------------------------------------
-- 2) updated_at 자동 갱신 — 앱이 보낸 updated_at 대신 서버 시각으로 맞춘다
-- ---------------------------------------------------------------------------
create or replace function public.sub_material_inventory_touch_updated_at()
returns trigger
language plpgsql
as $$
begin
  new.updated_at := now();
  return new;
end;
$$;

drop trigger if exists sub_material_inventory_touch on public.sub_material_inventory_state;
create trigger sub_material_inventory_touch
  before insert or update on public.sub_material_inventory_state
  for each row execute function public.sub_material_inventory_touch_updated_at();

-- ---------------------------------------------------------------------------
-- 3) 권한 (GRANT) — 42501 "permission denied" 오류를 막는 부분
--    로그인한 사용자(authenticated)만 자기 행에 접근합니다.
-- ---------------------------------------------------------------------------
grant usage on schema public to authenticated;
grant select, insert, update, delete on table public.sub_material_inventory_state to authenticated;

-- ---------------------------------------------------------------------------
-- 4) RLS 정책 — 자기(user_id = auth.uid()) 행만 읽고 쓴다
-- ---------------------------------------------------------------------------
alter table public.sub_material_inventory_state enable row level security;

drop policy if exists sub_material_inventory_own_state on public.sub_material_inventory_state;
create policy sub_material_inventory_own_state on public.sub_material_inventory_state
  for all to authenticated
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);

-- ---------------------------------------------------------------------------
-- 5) 실시간 Realtime — 다른 기기의 저장을 3~4초 안에(소켓으로는 즉시) 받아 온다
--    (이미 발행 목록에 있으면 duplicate_object 를 조용히 넘어간다)
-- ---------------------------------------------------------------------------
do $$
begin
  alter publication supabase_realtime add table public.sub_material_inventory_state;
exception
  when duplicate_object then null;
  when undefined_object then null;
end $$;

-- ---------------------------------------------------------------------------
-- 6) PostgREST 스키마 캐시 새로고침 — "Could not find the table" 방지
-- ---------------------------------------------------------------------------
notify pgrst, 'reload schema';

-- ============================================================================
--  참고
--  · 앱의 병합 규칙: 같은 id 는 updatedAt 이 더 새로운 사본을 남기고,
--    삭제한 항목은 tombstones[id] 에 시각을 남겨 다른 기기에서 되살아나지 않게 합니다.
--  · 자료를 완전히 지우려면 SQL Editor 에서
--      delete from public.sub_material_inventory_state where user_id = auth.uid();
--    대신 앱 메뉴의 JSON 백업으로 먼저 보관해 두세요.
--  · 이 테이블은 로그인한 본인만 읽고 씁니다(RLS). anon 키로는 접근되지 않습니다.
-- ============================================================================
