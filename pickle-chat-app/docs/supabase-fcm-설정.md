# 🥒 피클 단톡방 v1.2.0 — Supabase FCM 설정 안내

앱(`pickle-chat-app` v1.2.0)이 **앱을 닫아 두어도 새 글을 몇 초 안에** 알림으로 받으려면
Supabase 쪽에 아래 4가지를 한 번만 준비하면 됩니다. 순서대로 하면 10분이면 끝납니다.

| 순서 | 할 일 | 어디서 |
|---|---|---|
| 1 | FCM 토큰 표 만들기 (`pickle_chat_fcm_tokens`) | SQL Editor |
| 2 | Secret 등록 (`FIREBASE_SERVICE_ACCOUNT_JSON`) | Edge Functions → Secrets |
| 3 | Edge Function `notify-pickle-chat` 배포 | Edge Functions |
| 4 | Database Webhook 걸기 (`pickle_chat_messages` INSERT) | Database → Webhooks |

준비 파일
- `supabase/fcm_tokens.sql` — ①에서 붙여 넣을 SQL 전문
- `supabase/functions/notify-pickle-chat/index.ts` — ③에서 붙여 넣을 함수 코드 전문
- `app/google-services.json` — 저장소에 올리지 않습니다(공개 저장소). 기기 빌드할 때만 `app/` 에 둡니다.

---

## ① FCM 토큰 표 — SQL Editor

Supabase 대시보드 → **SQL Editor** → `supabase/fcm_tokens.sql` 전문을 붙여 넣고 **RUN**.

만들어지는 것

| 열 | 뜻 |
|---|---|
| `token` (주 키) | 기기별 FCM 등록 토큰. 한 기기당 한 줄 |
| `member_id` | 그 토큰을 올린 멤버 id (`sub_pickle`, `kimjinhyun` …) |
| `platform` | 지금은 `android` 만 |
| `updated_at` | 마지막으로 토큰을 올린 시각 |

- RLS 는 단톡방 메시지 표와 같은 **공개 링크형**(anon·authenticated 모두 upsert 허용)입니다.
  앱이 공개 키만으로 자기 토큰을 올릴 수 있어야 하기 때문입니다.
- 여러 번 실행해도 안전합니다.

## ② Secret — Edge Functions → Secrets

Supabase 대시보드 → **Edge Functions** → **Secrets**(또는 Project Settings → Edge Functions → Secrets)
→ **Add new secret**

| 이름 | 값 |
|---|---|
| `FIREBASE_SERVICE_ACCOUNT_JSON` | Firebase 콘솔 → 프로젝트 설정 → 서비스 계정 → **새 비공개 키 생성**으로 받은 JSON **파일 내용 전체** |

- 값은 JSON 한 덩어리 그대로 붙여 넣으면 됩니다(줄바꿈 포함 그대로, 따옴표로 감싸지 마세요).
- 이 값은 절대 채팅·저장소·문서에 남기지 마세요. Supabase Secrets 에만 둡니다.
- `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY` 는 Supabase 가 함수에 자동으로 넣어 주므로 따로 만들지 않습니다.

## ③ Edge Function — `notify-pickle-chat`

Supabase 대시보드 → **Edge Functions** → **Deploy a new function** → 이름 **`notify-pickle-chat`**
→ 편집기에 `supabase/functions/notify-pickle-chat/index.ts` 전문을 붙여 넣고 **Deploy**.

- **Verify JWT 는 끕니다**(off / `--no-verify-jwt`). Database Webhook 은 JWT 를 보내지 않습니다.
  끄지 않으면 함수가 401 로 막힙니다.
- 함수가 하는 일
  1. 웹훅 본문의 `record`(새 메시지 한 줄)를 받습니다.
  2. `FIREBASE_SERVICE_ACCOUNT_JSON` 으로 Google OAuth2 액세스 토큰을 만듭니다(RS256 JWT → 교환).
  3. `pickle_chat_fcm_tokens` 의 모든 토큰에 FCM v1 메시지를 보냅니다.
     - **data 전용** 메시지(`notification` 없음) — 알림 문구·중복 제거는 앱이 직접 합니다.
     - 보낸 사람과 `member_id` 가 같은 토큰에는 보내지 않습니다(내 글은 알리지 않음).
     - `UNREGISTERED`/404 로 돌아온 토큰은 표에서 지웁니다.

배포 확인

```bash
# 1) 상태 보기 (토큰 수가 나옵니다)
curl "https://zzrgjdzybrjemkorrlmj.supabase.co/functions/v1/notify-pickle-chat"

# 2) 테스트 푸시 — 등록된 모든 기기에 "FCM 푸시 테스트입니다" 알림
curl -X POST "https://zzrgjdzybrjemkorrlmj.supabase.co/functions/v1/notify-pickle-chat" \
     -H "Content-Type: application/json" -d '{"test":true}'
```

응답 예: `{"ok":true,"test":true,"tokens":2,"sent":2,"failed":0,"skipped":0,"dropped":0}`

## ④ Database Webhook

Supabase 대시보드 → **Database** → **Webhooks** → **Create a new hook**

| 항목 | 값 |
|---|---|
| Name | `pickle-chat-insert` |
| Table | `public.pickle_chat_messages` |
| Events | **Insert** 만 체크 |
| Type | **Supabase Edge Functions** |
| Edge Function | `notify-pickle-chat` |
| Method | `POST` |
| HTTP Headers | 비워 둡니다(Verify JWT 를 껐기 때문) |
| Body | 기본값(Record 전체) |

> 만약 Verify JWT 를 켜 둬야 한다면, 헤더에 `Authorization: Bearer <anon 키(JWT 형식)>` 를 넣습니다.
> 새 `sb_publishable_…` 키는 JWT 가 아니라서 통하지 않습니다. **끄는 쪽을 권합니다.**

---

## 동작 확인

1. 앱(v1.2.0)을 설치하고 한 번 엽니다 → 앱이 자기 FCM 토큰을 `pickle_chat_fcm_tokens` 에 올립니다.
2. `select * from pickle_chat_fcm_tokens;` 로 한 줄 들어왔는지 봅니다.
3. 다른 피클이 단톡방에 글을 씁니다 → 몇 초 안에 폰에 알림이 뜹니다.
4. 안 뜨면 확인 순서
   - Webhook → Logs 에서 호출 기록(200 인지)
   - Edge Functions → `notify-pickle-chat` → Logs 에서 `sent`/`failed`/`errors`
   - 앱 설정(연결 정보 시트 → '새 메시지 알림')에서 알림이 켜져 있는지, Android 알림 권한이 허용인지

## 참고

- 앱은 **앱을 열어 둔 동안**은 웹앱이 3.5초마다 직접 받아 오고, **앱 밖에 있을 때**는 이 푸시가 즉시 알립니다.
- 기존 15분 주기 확인(WorkManager)은 푸시가 실패해도 알림이 끊기지 않게 하는 **안전망**으로 남겨 둡니다.
- 알림을 누르면 단톡방이 열리고, 같은 글은 두 번 알리지 않습니다(마지막으로 알린 id 기억).

---

## ⑤ 읽음 동기화 — PC에서 읽으면 폰 알림 자동 삭제 (앱 v1.3.5 · 웹 v1.3.12)

PC(웹앱)에서 메시지를 읽으면, 그 멤버의 폰에 떠 있는 단톡방 알림이 자동으로 사라집니다.

1. 웹앱 `markRead()`가 마지막으로 읽은 번호(`last_read_id`)가 늘었을 때만, 디바운스해서
   `POST https://zzrgjdzybrjemkorrlmj.supabase.co/functions/v1/notify-pickle-chat` 로
   `{"type":"read_sync","member_id":"kimjinhyun","last_read_id":186}` 를 보냅니다
   (`keepalive`, 실패해도 채팅에는 영향 없음 · 안드로이드 앱 내부에서는 앱이 직접 지우므로 보내지 않음).
2. `notify-pickle-chat` 이 `type: "read_sync"` 를 받으면 `pickle_chat_fcm_tokens` 에서 그 `member_id` 의
   토큰들만 골라, **`notification` 블록 없이 `data` 만 있는** FCM 메시지
   `{ type: "read_sync", member_id, last_read_id }` (android priority `high`, ttl `600s`)를 보냅니다.
3. 앱(v1.3.5+)은 `PickleFirebaseMessagingService` 에서 이 신호를 받으면 새 알림을 띄우지 않고
   기존 단톡방 알림을 바로 지우고(`MessageNotifier.cancelAll`), 커서를 `last_read_id` 까지 올립니다.

### 준비 — 함수 코드만 다시 배포

- Supabase 대시보드 → **Edge Functions** → `notify-pickle-chat` → 편집기에
  `supabase/functions/notify-pickle-chat/index.ts` 전문을 다시 붙여 넣고 **Deploy** 합니다.
- **Verify JWT 는 계속 끈 상태(OFF)** 로 둡니다. 이제 CORS 헤더와 `OPTIONS` 응답이 들어 있어
  GitHub Pages 웹앱에서 `apikey`(publishable) 헤더만으로 바로 부를 수 있습니다.
- 새 Secret 이나 새 함수는 필요 없습니다.

배포 확인

```bash
# 1) 상태(GET, 토큰 수)
curl "https://zzrgjdzybrjemkorrlmj.supabase.co/functions/v1/notify-pickle-chat"
# 2) 읽음 동기화 테스트 (폰에 알림을 하나 띄운 뒤 실행 → 알림이 사라지면 성공)
curl -X POST "https://zzrgjdzybrjemkorrlmj.supabase.co/functions/v1/notify-pickle-chat" \
     -H "Content-Type: application/json" \
     -d '{"type":"read_sync","member_id":"kimjinhyun","last_read_id":1}'
# 응답 예: {"ok":true,"type":"read_sync","member_id":"kimjinhyun","last_read_id":"1","tokens":1,"sent":1,"failed":0,"errors":[]}
```
