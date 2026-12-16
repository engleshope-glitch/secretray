-- ============================================================================
--  🥒 피클 단톡방 — 사진(이미지) 업로드 지원 SQL  (v1.3.0)
--  사용법: Supabase 대시보드 → 왼쪽 SQL Editor → 아래 전체를 붙여넣고 RUN
--  · 여러 번 실행해도 안전합니다 (다시 실행해도 데이터·버킷은 그대로).
--  · 메시지 표에 image_url 칸을 추가하고, Storage 버킷 pickle-chat-images 를
--    만들어 "누구나 읽기 + 공개 키(anon)로 올리기"를 허용합니다.
--  · 실행이 끝나면 웹앱(pickle-chat)의 📷 버튼이 바로 동작합니다.
--    (사진 기능이 들어간 웹앱 v1.3.0 배포가 함께 필요합니다.)
--  · 이 방은 원래 "공개 링크형"입니다. 사진도 같은 수준으로 공개됩니다.
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1) 메시지 표에 이미지 주소 칸 추가
--    · content(본문)는 그대로 둡니다. 사진만 보낼 때는 content = '' 로 저장하고
--      image_url 에 사진 주소를 넣습니다.
--    · 사진 크기(가로·세로)는 이미 있는 meta 칸에 넣습니다. 예:
--      {"image": {"w": 1080, "h": 1440, "bytes": 182734, "mime": "image/jpeg"}}
-- ---------------------------------------------------------------------------
alter table public.pickle_chat_messages add column if not exists image_url text;

comment on column public.pickle_chat_messages.image_url is
  '사진 메시지의 공개 URL (Storage 버킷 pickle-chat-images). 글만 있으면 null';

-- 사진 메시지를 시간순으로 훑을 때를 위한 인덱스(사진이 있는 줄만)
create index if not exists pickle_chat_messages_image_idx
  on public.pickle_chat_messages (created_at)
  where image_url is not null;

-- ---------------------------------------------------------------------------
-- 2) Storage 버킷 만들기 — 공개 읽기
--    · public = true : 사진 주소를 아는 사람은 로그인 없이 볼 수 있습니다.
--    · 업로드 용량·형식을 서버에서 제한합니다(앱에서 한 번 더 줄여 올립니다).
-- ---------------------------------------------------------------------------
insert into storage.buckets (id, name, public)
values ('pickle-chat-images', 'pickle-chat-images', true)
on conflict (id) do update set public = true;

-- 8MB 까지, 이미지 형식만 (앱은 보통 200~400KB 로 줄여 올립니다)
update storage.buckets
   set file_size_limit   = 8388608,
       allowed_mime_types = array['image/jpeg','image/png','image/webp','image/gif']
 where id = 'pickle-chat-images';

-- ---------------------------------------------------------------------------
-- 3) Storage 접근 정책 (RLS)
--    · 읽기 : 누구나 (사진 보기)
--    · 올리기 : 누구나 (웹앱이 공개 키로 업로드)
--    · 지우기·덮어쓰기 : 열지 않습니다. 같은 이름을 다시 쓰지 않도록 앱이
--      파일 이름을 매번 새로 만듭니다(덮어쓰기 사고 방지).
-- ---------------------------------------------------------------------------
drop policy if exists "pickle-chat-images read"   on storage.objects;
drop policy if exists "pickle-chat-images upload" on storage.objects;

create policy "pickle-chat-images read"
  on storage.objects for select
  to anon, authenticated
  using (bucket_id = 'pickle-chat-images');

create policy "pickle-chat-images upload"
  on storage.objects for insert
  to anon, authenticated
  with check (bucket_id = 'pickle-chat-images');

-- (선택) 사진을 지우는 기능까지 열려면 아래 두 줄의 주석을 풀어 실행하세요.
--  이 방은 공개 링크형이라 누구나 지울 수 있게 됩니다.
-- drop policy if exists "pickle-chat-images delete" on storage.objects;
-- create policy "pickle-chat-images delete"
--   on storage.objects for delete
--   to anon, authenticated
--   using (bucket_id = 'pickle-chat-images');

-- ---------------------------------------------------------------------------
-- 4) PostgREST 스키마 캐시 새로고침
--    ("Could not find the 'image_url' column" 오류 방지)
-- ---------------------------------------------------------------------------
notify pgrst, 'reload schema';

-- ============================================================================
--  확인용 (선택)
--   select id, left(content, 20) as content, image_url
--     from public.pickle_chat_messages
--    where image_url is not null
--    order by created_at desc
--    limit 5;
--
--   select id, name, public, file_size_limit, allowed_mime_types
--     from storage.buckets where id = 'pickle-chat-images';
-- ============================================================================
