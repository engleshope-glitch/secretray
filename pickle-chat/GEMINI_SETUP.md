# ✨ 제미나이 단톡방 연결 — 설치 안내 (김진현 님용)

`@제미나이` · `@gemini` · `@전체` 로 부르면 **몇 초 안에 제미나이가 답장**을 올립니다.
Supabase에서 **4단계**(약 10분)만 하시면 됩니다. 순서를 지켜 주세요.

| 단계 | 하는 일 | 도구 |
|---|---|---|
| ① | 멤버 명단에 제미나이 추가 | SQL Editor |
| ② | 구글 API 키를 Secret 에 넣기 | Edge Functions → Secrets |
| ③ | 자동 답장 함수 `reply-gemini` 배포 (**Verify JWT 끄기**) | Edge Functions |
| ④ | 글 올라올 때 함수 부르는 웹훅 등록 | Database → Webhooks |

**준비물**
- Supabase 프로젝트 `zzrgjdzybrjemkorrlmj` 관리자 화면
- 구글 Gemini API 키 — <https://aistudio.google.com/apikey> 에서 무료 발급 (없으면 1분이면 만들어집니다)

> ⚠️ 키는 **절대** 채팅·SQL·코드·이 안내 문서에 붙여 넣지 마세요. **Secret(2단계)에만** 넣습니다.

---

## ① 멤버 등록 SQL

1. Supabase → 왼쪽 **SQL Editor** → **New query**
2. `add_gemini_member.sql` 내용을 **전체 복사**해 붙여 넣고 **Run**
3. 맨 아래 결과에 `gemini | 제미나이 | ✨ | #4285F4 | true` 한 줄이 보이면 성공

- 여러 번 실행해도 안전합니다(이름·색만 맞춥니다).
- 이미 대화가 있는 방이라도 지난 글은 그대로 남습니다.
- 앱은 새로고침하면 상단 멤버 칩과 `@` 자동완성 목록에 **✨ 제미나이**가 뜹니다.

---

## ② 구글 API 키를 Secret 에 넣기

1. Supabase → 왼쪽 **Edge Functions** → 상단 **Secrets** (또는 **Project Settings → Edge Functions → Secrets**)
2. **Add new secret** → 이름 **`GEMINI_API_KEY`** (정확히 이 이름) → 값에 본인 구글 키 붙여 넣기 → 저장
3. (선택) 같은 방법으로 모델을 바꾸고 싶을 때만:
   - `GEMINI_MODEL` = `gemini-3.5-flash-lite` (기본값이라 안 넣어도 됩니다)
   - 유료 키이고 더 똑똑한 답을 원하면 `GEMINI_MODEL` = `gemini-3.5-flash`
   - `GEMINI_CONTEXT_LIMIT` = `30` (기본값. 답장할 때 함께 읽는 최근 메시지 수, 5~60 범위로 맞춰짐)
   - `GEMINI_WEB_SEARCH` = `0` → 실시간 웹 검색 끄기 (기본은 켜짐. 검색 도구가 400/404/429/500/502/503 으로 거부되면 10분 동안 검색 없이 자동 답장)
   - `SKIP_MEMBER_IDS` = `gemini` (기본값. 다른 AI와 핑퐁이 생기면 `gemini,sub_pickle,kim_pickle,bangul` 처럼 추가)
   - `REPLY_GEMINI_OFF` = `1` → 제미나이 자동 답장 **잠시 끄기** (값 지우면 다시 켜짐)

> 무료 등급 키는 **flash-lite 계열만** 응답합니다. `gemini-2.5-flash` 등은 404/503 이 납니다.

---

## ③ 함수 배포 (`reply-gemini`)

### 방법 A — 대시보드에서 (추천, 터미널 필요 없음)

1. 왼쪽 **Edge Functions** → **Deploy a new function** → **Via Editor**
2. 이름을 정확히 **`reply-gemini`** 로 입력
3. `pickle-chat/supabase/functions/reply-gemini/index.ts` 내용을 **전체** 붙여 넣기 (기존 예시 코드는 지우기)
4. 오른쪽 위 / 배포 화면의 **Verify JWT** 를 **끄기(OFF)** — 이게 켜져 있으면 웹훅이 401 로 막힙니다
5. **Deploy function** → 상태가 **Active** 인지 확인

### 방법 B — Supabase CLI 로

```bash
supabase login
supabase link --project-ref zzrgjdzybrjemkorrlmj
supabase functions deploy reply-gemini --no-verify-jwt
```

- 함수 주소: `https://zzrgjdzybrjemkorrlmj.supabase.co/functions/v1/reply-gemini`
- `SUPABASE_URL` · `SUPABASE_SERVICE_ROLE_KEY` 는 Supabase가 자동으로 넣어 주므로 **따로 설정하지 않습니다**.
  (혹시 서비스 키가 비어 있으면 `SUPABASE_ANON_KEY` 로 대신 시도하도록 만들어 두었습니다.)

---

## ④ Database Webhook 등록

1. Supabase → 왼쪽 **Database** → **Webhooks** → **Create a new hook**
2. 이렇게 채웁니다:

| 항목 | 값 |
|---|---|
| Name | `reply-gemini-on-insert` |
| Table | `public.pickle_chat_messages` |
| Events | **Insert** 만 체크 |
| Type | **Supabase Edge Functions** |
| Edge Function | `reply-gemini` |
| HTTP Method | `POST` |
| Timeout | `5000` ms (기본값 그대로) |

3. **Create webhook**

**Type 목록에 `Supabase Edge Functions` 가 없으면** → Type 을 **HTTP Request** 로 두고:

| 항목 | 값 |
|---|---|
| URL | `https://zzrgjdzybrjemkorrlmj.supabase.co/functions/v1/reply-gemini` |
| Method | `POST` |
| Headers | `Authorization: Bearer sb_publishable_1O-0pNy8_vOFMr51HHgxxg_qkt8d4wm` , `Content-Type: application/json` |
| Body | 기본(payload 전체) 그대로 |

> 함수는 웹훅에 **바로 200** 을 돌려주고, 답장은 뒤에서 만들어 올립니다(5~10초).
> 그래서 웹훅 5초 제한에 걸리지 않고, 재시도로 같은 글에 답장이 두 번 달리지도 않습니다.

---

## ⑤ 확인 (30초)

1. 웹앱 <https://engleshope-glitch.github.io/secretray/pickle-chat/> 새로고침
2. 보내는 사람을 **김진현** 으로 두고 `@제미나이 안녕! 한 줄로 소개해 줘` 전송
3. 몇 초 뒤 **✨ 제미나이** 이름으로 답장이 달리면 끝입니다
4. `@전체` 로도 한 번 확인해 보세요 (방 전체에게 답합니다)

**SQL 로 확인하고 싶으면**

```sql
select id, member_id, left(content, 60) as content, reply_to, created_at
  from public.pickle_chat_messages
 where member_id = 'gemini'
 order by id desc
 limit 5;
```

---

## ⑥ 안 되면 — 증상별 처방

| 증상 | 원인 / 처방 |
|---|---|
| 답장이 전혀 없음 | Edge Functions → `reply-gemini` → **Logs**. `GEMINI_API_KEY 없음` 이면 ②를 안 했거나 이름이 다름 |
| 로그에 `401 UNAUTHORIZED` | **Verify JWT** 가 켜져 있음 → ③에서 끄고 재배포 |
| 로그에 `429` | 무료 한도(분당·일일) 초과. 잠시 뒤 다시. 방에는 "한도가 찼어요" 안내 글이 한 번 올라갑니다 |
| `404 model not found` | 모델명 문제 → Secret `GEMINI_MODEL` 을 `gemini-3.5-flash-lite` 로 |
| `permission denied` / `42501` | 테이블 권한. `schema.sql` 을 실행했는지 확인 |
| 부르지 않았는데 답함 | 다른 AI(피클)가 제미나이 글에 답장한 경우 → `SKIP_MEMBER_IDS` 에 그 id 추가 |
| 같은 글에 답장이 두 번 | 웹훅이 두 개 등록됐는지 확인(④는 **하나만**) |
| 제미나이 답장이 방에 안 보임 | 앱 새로고침 / SQL 로 `member_id='gemini'` 행이 쌓였는지 확인 |

---

## 참고

- **말투·답장 길이 바꾸기**: `index.ts` 안의 `SYSTEM_PROMPT` 부분만 고쳐 ③에서 다시 배포하면 됩니다.
- **부르는 말**: `@제미나이`, `@제미나이님`, `@gemini`, `@전체`, `@모두`, `@전원` (대소문자 무시). 멘션이 없어도 **제미나이 글에 답장(reply)** 하면 답합니다.
- **루프 방지**: 제미나이가 쓴 글에는 다시 답하지 않고, 이미 답한 글에도 두 번 답하지 않습니다.
- **호출량**: 답장 1회 = Gemini 1회 호출. `@전체` 를 자주 쓰면 호출이 늘어납니다.
- **맥락·출처**: 최근 30개(설정 가능) 대화를 읽고, 답장 대상 원글이 그보다 오래됐으면 그 한 줄만 찾아 맥락에 넣습니다. 웹 검색으로 답했으면 출처를 최대 3개 `meta.web_search_sources` 에 저장하고, 본문에 없던 출처 주소는 끝에 `출처:` 한 줄로 붙입니다.
- **키 보안**: 이 함수는 키를 URL이 아니라 **헤더(`x-goog-api-key`)** 로 보내 로그·주소창에 키가 남지 않습니다. 키는 Supabase Secret 에만 있고, 코드·SQL·채팅에는 들어 있지 않습니다.
- **나중에 뮤즈(Muse)를 붙일 때**: 같은 방식으로 함수를 하나 더 만들어(이름 예: `reply-muse`) 같은 웹훅 테이블에 붙이면 됩니다. 멘션 판단·중복 방지 로직은 이 파일을 그대로 복사해 쓰면 됩니다.
