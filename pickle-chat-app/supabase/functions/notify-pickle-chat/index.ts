// ============================================================================
//  🥒 피클 단톡방 — 새 메시지 FCM 푸시 발송 (Supabase Edge Function)
//  함수 이름: notify-pickle-chat
//
//  흐름
//   ① Supabase Database Webhook: public.pickle_chat_messages 에 INSERT 가 생기면
//      이 함수를 부릅니다(본문에 record = 새 메시지 한 줄).
//   ② 서비스 계정 JSON(Secret: FIREBASE_SERVICE_ACCOUNT_JSON)으로 Google OAuth2
//      액세스 토큰을 만듭니다(RS256 JWT → token_uri 교환).
//   ③ public.pickle_chat_fcm_tokens 의 모든 토큰에 FCM v1 메시지를 보냅니다.
//      · data 전용 메시지(notification 없음) — 앱이 직접 알림을 만듭니다.
//      · 보낸 사람과 같은 member_id 의 토큰에는 보내지 않습니다(내 글은 알리지 않음).
//      · 더 이상 쓰이지 않는 토큰(UNREGISTERED/404)은 표에서 지웁니다.
//
//  읽음 동기화 (v1.3.12 웹앱 → PC에서 읽으면 폰 알림 자동 삭제)
//   · 웹앱이 { type: "read_sync", member_id, last_read_id } 를 POST 하면
//     그 member_id 의 토큰들에만 { type: "read_sync", member_id, last_read_id } data 전용
//     (notification 블록 없음) 고우선순위 푸시를 보냅니다.
//   · 앱(v1.3.5+)은 이 신호를 받으면 새 알림을 띄우지 않고 기존 단톡방 알림을 바로 지웁니다.
//   · 브라우저(GitHub Pages)에서 직접 부를 수 있게 CORS 헤더와 OPTIONS 응답을 넣었습니다.
//     Verify JWT 를 끈(OFF) 환경에서 Authorization 헤더 없이 동작합니다.
//
//  함수를 바꿨으면 대시보드 Edge Functions → notify-pickle-chat 편집기에 이 파일 전체를
//  다시 붙여 넣고 Deploy 합니다(Verify JWT OFF 유지).
//
//  필요한 Secret (Supabase → Edge Functions → Secrets)
//   · FIREBASE_SERVICE_ACCOUNT_JSON : Firebase 서비스 계정 비공개 키 JSON 전체
//     (SUPABASE_URL, SUPABASE_SERVICE_ROLE_KEY 는 Supabase 가 자동으로 넣어 줍니다)
//
//  배포 후 확인
//   curl -X POST "https://<프로젝트>.supabase.co/functions/v1/notify-pickle-chat" \
//        -H "Content-Type: application/json" -d '{"test":true}'
// ============================================================================

interface ServiceAccount {
  project_id: string;
  client_email: string;
  private_key: string;
}

interface WebhookPayload {
  type?: string;
  table?: string;
  schema?: string;
  record?: Record<string, unknown> | null;
  old_record?: Record<string, unknown> | null;
  test?: boolean;
  /** 읽음 동기화 요청(type: "read_sync") */
  member_id?: unknown;
  last_read_id?: unknown;
}

interface FcmTokenRow {
  token: string;
  member_id: string | null;
}

const FCM_SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
const GOOGLE_TOKEN_URL = "https://oauth2.googleapis.com/token";
const FCM_SEND_URL = "https://fcm.googleapis.com/v1/projects";
const TOKEN_TABLE = "pickle_chat_fcm_tokens";

/** 웹앱(GitHub Pages)이 브라우저에서 직접 부를 수 있게 하는 CORS 헤더. */
const CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Max-Age": "86400",
};

/** 같은 인스턴스가 살아 있는 동안 OAuth2 토큰을 재사용합니다(만료 5분 전에 새로 받음). */
let cachedAccessToken: { value: string; expiresAtMs: number } | null = null;

/* ------------------------------------------------------------------ 유틸 */

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", ...CORS_HEADERS },
  });
}

function bytesToBase64Url(bytes: Uint8Array): string {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function textToBase64Url(text: string): string {
  return bytesToBase64Url(new TextEncoder().encode(text));
}

function base64ToBytes(base64: string): Uint8Array {
  const binary = atob(base64);
  const out = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    out[i] = binary.charCodeAt(i);
  }
  return out;
}

/** 바이트 배열을 정확히 그 길이의 ArrayBuffer 로 복사합니다(WebCrypto 입력용). */
function exactBuffer(bytes: Uint8Array): ArrayBuffer {
  const copy = new Uint8Array(bytes.length);
  copy.set(bytes);
  return copy.buffer as ArrayBuffer;
}

/** PEM(-----BEGIN PRIVATE KEY----- …)을 바이너리(PKCS#8)로 바꿉니다. */
function pemToPkcs8(pem: string): Uint8Array {
  const body = pem
    .replace(/\\r/g, "")
    .replace(/\\n/g, "\n") // 혹시 한 줄로 붙여 넣어 "\n" 이 그대로 남은 경우
    .replace(/-----BEGIN [^-]+-----/g, "")
    .replace(/-----END [^-]+-----/g, "")
    .replace(/\s+/g, "");
  return base64ToBytes(body);
}

/* -------------------------------------------------- 서비스 계정 · OAuth2 */

function readServiceAccount(): ServiceAccount {
  const raw = Deno.env.get("FIREBASE_SERVICE_ACCOUNT_JSON");
  if (!raw || raw.trim().length === 0) {
    throw new Error("Secret FIREBASE_SERVICE_ACCOUNT_JSON 이(가) 없습니다.");
  }
  let text = raw.trim();
  // 붙여 넣을 때 따옴표가 함께 들어간 경우를 벗겨 냅니다.
  if (text.length > 1 && text.startsWith('"') && text.endsWith('"')) {
    text = text.slice(1, -1);
  }
  let parsed: Record<string, unknown>;
  try {
    parsed = JSON.parse(text) as Record<string, unknown>;
  } catch (_e) {
    throw new Error("FIREBASE_SERVICE_ACCOUNT_JSON 이 올바른 JSON 이 아닙니다.");
  }
  const projectId = String(parsed.project_id ?? "");
  const clientEmail = String(parsed.client_email ?? "");
  const privateKey = String(parsed.private_key ?? "");
  if (!projectId || !clientEmail || !privateKey) {
    throw new Error("서비스 계정 JSON 에 project_id / client_email / private_key 가 없습니다.");
  }
  return { project_id: projectId, client_email: clientEmail, private_key: privateKey };
}

async function signJwt(account: ServiceAccount): Promise<string> {
  const nowSec = Math.floor(Date.now() / 1000);
  const header = { alg: "RS256", typ: "JWT" };
  const claims = {
    iss: account.client_email,
    scope: FCM_SCOPE,
    aud: GOOGLE_TOKEN_URL,
    iat: nowSec,
    exp: nowSec + 3600,
  };
  const unsigned = textToBase64Url(JSON.stringify(header)) + "." +
    textToBase64Url(JSON.stringify(claims));
  const key = await crypto.subtle.importKey(
    "pkcs8",
    exactBuffer(pemToPkcs8(account.private_key)),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    key,
    new TextEncoder().encode(unsigned),
  );
  return unsigned + "." + bytesToBase64Url(new Uint8Array(signature));
}

async function accessToken(account: ServiceAccount): Promise<string> {
  const nowMs = Date.now();
  if (cachedAccessToken && cachedAccessToken.expiresAtMs - 300_000 > nowMs) {
    return cachedAccessToken.value;
  }
  const assertion = await signJwt(account);
  const res = await fetch(GOOGLE_TOKEN_URL, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }).toString(),
  });
  const text = await res.text();
  if (!res.ok) {
    throw new Error("Google OAuth2 토큰 교환 실패 (" + res.status + "): " + text.slice(0, 300));
  }
  const parsed = JSON.parse(text) as { access_token?: string; expires_in?: number };
  const value = String(parsed.access_token ?? "");
  if (!value) {
    throw new Error("Google OAuth2 응답에 access_token 이 없습니다.");
  }
  const expiresIn = Number(parsed.expires_in ?? 3600);
  cachedAccessToken = { value, expiresAtMs: nowMs + expiresIn * 1000 };
  return value;
}

/* ------------------------------------------------------------ 토큰 표 읽기 */

function supabaseEnv(): { url: string; key: string } {
  const url = Deno.env.get("SUPABASE_URL") ?? "";
  const key = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  if (!url || !key) {
    throw new Error("SUPABASE_URL / SUPABASE_SERVICE_ROLE_KEY 를 읽지 못했습니다.");
  }
  return { url: url.replace(/\/+$/, ""), key };
}

async function loadTokens(memberId?: string): Promise<FcmTokenRow[]> {
  const { url, key } = supabaseEnv();
  let query = `${url}/rest/v1/${TOKEN_TABLE}?select=token,member_id`;
  if (memberId) query += `&member_id=eq.${encodeURIComponent(memberId)}`;
  const res = await fetch(query, {
    headers: {
      apikey: key,
      Authorization: "Bearer " + key,
      Accept: "application/json",
    },
  });
  const text = await res.text();
  if (!res.ok) {
    throw new Error("토큰 표를 읽지 못했습니다 (" + res.status + "): " + text.slice(0, 200));
  }
  const rows = JSON.parse(text) as Array<Record<string, unknown>>;
  if (!Array.isArray(rows)) return [];
  const out: FcmTokenRow[] = [];
  for (const row of rows) {
    const token = String(row?.token ?? "").trim();
    if (!token) continue;
    const member = row?.member_id;
    out.push({ token, member_id: member == null || member === "" ? null : String(member) });
  }
  return out;
}

/** 더 이상 쓰이지 않는 토큰을 표에서 지웁니다. */
async function deleteToken(token: string): Promise<void> {
  try {
    const { url, key } = supabaseEnv();
    await fetch(`${url}/rest/v1/${TOKEN_TABLE}?token=eq.${encodeURIComponent(token)}`, {
      method: "DELETE",
      headers: { apikey: key, Authorization: "Bearer " + key },
    });
  } catch (_e) {
    // 지우지 못해도 푸시 결과에는 영향이 없습니다.
  }
}

/* --------------------------------------------------------------- FCM 발송 */

interface SendOutcome {
  ok: boolean;
  gone: boolean;
  detail: string;
}

async function sendToToken(
  projectId: string,
  bearer: string,
  token: string,
  data: Record<string, string>,
  ttl = "86400s",
): Promise<SendOutcome> {
  // notification 블록 없이 data 만 보냅니다 — 알림 문구·취소는 전부 앱이 직접 합니다.
  const res = await fetch(`${FCM_SEND_URL}/${projectId}/messages:send`, {
    method: "POST",
    headers: {
      Authorization: "Bearer " + bearer,
      "Content-Type": "application/json; charset=utf-8",
    },
    body: JSON.stringify({
      message: {
        token,
        data,
        android: {
          priority: "high",
          ttl,
        },
      },
    }),
  });
  const text = await res.text();
  if (res.ok) return { ok: true, gone: false, detail: "" };

  const lower = text.toLowerCase();
  const gone = res.status === 404 ||
    lower.includes("unregistered") ||
    lower.includes("not_found") ||
    lower.includes("notregistered");
  return { ok: false, gone, detail: res.status + ": " + text.slice(0, 200) };
}

/* --------------------------------------------------------------- 본문 처리 */

/** 웹훅 record → FCM data(모든 값은 문자열이어야 합니다). */
function toData(record: Record<string, unknown>): Record<string, string> {
  const replyTo = record.reply_to == null ? "" : String(record.reply_to);
  return {
    id: String(record.id ?? ""),
    member_id: String(record.member_id ?? ""),
    sender_name: String(record.sender_name ?? ""),
    content: String(record.content ?? ""),
    reply_to: replyTo,
    created_at: String(record.created_at ?? ""),
  };
}

/** 확인용 테스트 메시지 — 실제 앱에서 알림 모양을 바로 볼 수 있습니다. */
const TEST_DATA: Record<string, string> = {
  id: "0",
  member_id: "system",
  sender_name: "방울",
  content: "FCM 푸시 테스트입니다. 이 알림이 보이면 설정이 끝났어요!",
  reply_to: "",
  created_at: new Date().toISOString(),
};

/* ------------------------------------------------------- 읽음 동기화 (read_sync) */

/**
 * 웹앱이 PC에서 메시지를 읽었을 때 보내는 신호를, 그 멤버의 기기 토큰들로 내려보냅니다.
 *
 * 요청: { type: "read_sync", member_id: "kimjinhyun", last_read_id: 186 }
 * FCM : { type: "read_sync", member_id, last_read_id: "186" } — notification 블록 없는 data 전용,
 *        android.priority high (앱이 잠들어 있어도 바로 깨어나 알림을 지움)
 */
async function handleReadSync(
  body: WebhookPayload,
  account: ServiceAccount,
  bearer: string,
): Promise<Response> {
  const memberId = String(body?.member_id ?? "").trim();
  const rawLastRead = String(body?.last_read_id ?? "").trim();
  const lastReadId = Number(rawLastRead);
  if (
    !memberId ||
    memberId.length > 64 ||
    !rawLastRead ||
    !Number.isFinite(lastReadId) ||
    lastReadId < 0
  ) {
    return jsonResponse({
      ok: false,
      error: "member_id 와 last_read_id(0 이상의 숫자)가 필요합니다.",
    }, 400);
  }

  let tokens: FcmTokenRow[];
  try {
    tokens = await loadTokens(memberId);
  } catch (e) {
    return jsonResponse({ ok: false, error: message(e) }, 500);
  }
  if (tokens.length === 0) {
    return jsonResponse({
      ok: true,
      type: "read_sync",
      member_id: memberId,
      last_read_id: String(Math.floor(lastReadId)),
      tokens: 0,
      sent: 0,
      failed: 0,
      reason: "이 멤버의 등록된 토큰이 없습니다.",
    });
  }

  const data: Record<string, string> = {
    type: "read_sync",
    member_id: memberId,
    last_read_id: String(Math.floor(lastReadId)),
  };

  let sent = 0;
  let failed = 0;
  const errors: string[] = [];
  const results = await Promise.allSettled(
    tokens.map(async (row) => ({
      token: row.token,
      outcome: await sendToToken(account.project_id, bearer, row.token, data, "600s"),
    })),
  );
  for (const result of results) {
    if (result.status === "rejected") {
      failed++;
      errors.push(String(result.reason).slice(0, 200));
      continue;
    }
    if (result.value.outcome.ok) {
      sent++;
    } else {
      failed++;
      errors.push(result.value.outcome.detail);
    }
  }

  return jsonResponse({
    ok: true,
    type: "read_sync",
    member_id: memberId,
    last_read_id: data.last_read_id,
    tokens: tokens.length,
    sent,
    failed,
    errors: errors.slice(0, 5),
  });
}

/* ------------------------------------------------------------------- 핸들러 */

export async function handle(req: Request): Promise<Response> {
  // 브라우저 CORS 프리플라이트(Content-Type: application/json 요청 전에 OPTIONS 가 먼저 옵니다)
  if (req.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: CORS_HEADERS });
  }

  if (req.method === "GET") {
    let tokenCount = -1;
    try {
      tokenCount = (await loadTokens()).length;
    } catch (_e) {
      tokenCount = -1;
    }
    return jsonResponse({
      ok: true,
      function: "notify-pickle-chat",
      hint: 'POST {"test":true} 로 테스트 푸시, POST {"type":"read_sync","member_id":"…","last_read_id":186} 로 읽음 동기화.',
      tokens: tokenCount,
    });
  }

  if (req.method !== "POST") {
    return jsonResponse({ ok: false, error: "POST 만 받습니다." }, 405);
  }

  let body: WebhookPayload;
  try {
    body = await req.json() as WebhookPayload;
  } catch (_e) {
    return jsonResponse({ ok: false, error: "본문이 JSON 이 아닙니다." }, 400);
  }

  let account: ServiceAccount;
  try {
    account = readServiceAccount();
  } catch (e) {
    return jsonResponse({ ok: false, error: message(e) }, 500);
  }

  let bearer: string;
  try {
    bearer = await accessToken(account);
  } catch (e) {
    return jsonResponse({ ok: false, error: message(e) }, 500);
  }

  // PC(웹앱)에서 읽음 → 그 멤버의 기기들에 알림 취소 신호를 보냅니다.
  if (body?.type === "read_sync") {
    return handleReadSync(body, account, bearer);
  }

  const isTest = body?.test === true;
  const record = body?.record ?? null;
  if (!isTest && (!record || record.id == null)) {
    return jsonResponse({
      ok: false,
      error: "record 가 없습니다. Database Webhook(INSERT)으로 부르거나 {\"test\":true} 를 보내세요.",
    }, 400);
  }

  let tokens: FcmTokenRow[];
  try {
    tokens = await loadTokens();
  } catch (e) {
    return jsonResponse({ ok: false, error: message(e) }, 500);
  }

  if (tokens.length === 0) {
    return jsonResponse({ ok: true, sent: 0, failed: 0, skipped: 0, reason: "등록된 토큰이 없습니다." });
  }

  const data = isTest ? TEST_DATA : toData(record as Record<string, unknown>);
  const senderMember = String((record?.member_id ?? "") as string | number);

  let sent = 0;
  let failed = 0;
  let skipped = 0;
  const dropped: string[] = [];
  const errors: string[] = [];

  const results = await Promise.allSettled(
    tokens.map(async (row) => {
      // 내가 쓴 글은 알리지 않습니다.
      if (!isTest && row.member_id != null && senderMember !== "" && row.member_id === senderMember) {
        return { kind: "skipped" as const, token: row.token };
      }
      const outcome = await sendToToken(account.project_id, bearer, row.token, data);
      return { kind: "sent" as const, token: row.token, outcome };
    }),
  );

  for (const result of results) {
    if (result.status === "rejected") {
      failed++;
      errors.push(String(result.reason).slice(0, 200));
      continue;
    }
    if (result.value.kind === "skipped") {
      skipped++;
      continue;
    }
    if (result.value.outcome.ok) {
      sent++;
      continue;
    }
    failed++;
    errors.push(result.value.outcome.detail);
    if (result.value.outcome.gone) {
      dropped.push(result.value.token);
    }
  }

  for (const token of dropped) {
    await deleteToken(token);
  }

  return jsonResponse({
    ok: true,
    test: isTest,
    message_id: isTest ? null : String(record?.id ?? ""),
    tokens: tokens.length,
    sent,
    failed,
    skipped,
    dropped: dropped.length,
    errors: errors.slice(0, 5),
  });
}

Deno.serve(handle);

function message(e: unknown): string {
  if (e instanceof Error) return e.message;
  return String(e);
}
