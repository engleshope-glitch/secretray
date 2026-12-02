/**
 * 일정수첩 v1.11 — Supabase Edge Function: gcal-token
 * ============================================================================
 * 구글 캘린더 "영구 로그인"을 위한 토큰 중개소.
 *
 *   브라우저(GIS 코드 모델, popup)  ── authorization code ──▶  이 함수
 *   이 함수  ── client_secret + code ──▶  Google token endpoint  ──▶ refresh/access token
 *   이 함수  ── refresh_token 저장 ──▶  public.gcal_tokens (service_role, RLS)
 *   브라우저  ◀── access_token (1시간) ──  이 함수
 *
 * 배포
 *   1) supabase-gcal-tokens.sql 을 SQL Editor 에서 실행 (테이블 + RLS)
 *   2) supabase secrets set GOOGLE_CLIENT_ID=... GOOGLE_CLIENT_SECRET=...
 *      (SUPABASE_URL · SUPABASE_SERVICE_ROLE_KEY 는 런타임이 자동으로 넣어 준다)
 *   3) supabase functions deploy gcal-token
 *
 * 보안
 *   · client_secret 은 오직 이 서버 코드(Deno.env)에만 있다. 브라우저로 나가지 않는다.
 *   · 요청마다 Authorization: Bearer <supabase access token> 을 검증해 auth.uid() 를 얻고,
 *     그 사용자의 행만 읽고 쓰고 지운다.
 *   · refresh_token 은 어떤 응답에도 담지 않는다. 상태 조회(status)는 연결 여부만 알려 준다.
 *   · CORS 는 Authorization 헤더를 쓰는 API 라 쿠키 자격 증명 없이 '*' 로 둔다.
 *
 * 요청 (POST, JSON)
 *   { action: 'exchange', code, origin?, redirect_uri? }
 *   { action: 'refresh' }
 *   { action: 'status' }
 *   { action: 'disconnect' }
 * 응답 (JSON)
 *   exchange  { ok, access_token, expires_in, scope, token_type, email, refresh_saved, connected }
 *   refresh   { ok, access_token, expires_in, scope, email, rotated, updated_at }
 *   status    { ok, connected, email, scope, updated_at }
 *   disconnect{ ok, deleted, revoked }
 *   실패      { error, detail? }  · 401 unauthorized · 400 invalid_code/invalid_grant/no_refresh_token
 *               · 404 no_token · 500 not_configured/store_failed · 502 google_error
 * ============================================================================
 */

import { createClient } from 'npm:@supabase/supabase-js@2';

const GOOGLE_TOKEN_URL = 'https://oauth2.googleapis.com/token';
const GOOGLE_REVOKE_URL = 'https://oauth2.googleapis.com/revoke';
const TOKENS_TABLE = 'gcal_tokens';
const FETCH_TIMEOUT_MS = 15_000;

/** 어떤 출처의 앱에서도 호출할 수 있게 둔다. 인증은 쿠키가 아니라 Bearer JWT 로 한다. */
const CORS_HEADERS: Record<string, string> = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Headers': 'authorization, x-client-info, apikey, content-type, x-requested-with',
  'Access-Control-Allow-Methods': 'POST, OPTIONS',
  'Access-Control-Max-Age': '86400',
  'Vary': 'Origin',
};

type Json = Record<string, unknown>;
type TokenRow = {
  refresh_token: string;
  scope: string | null;
  email: string | null;
  updated_at: string | null;
};

function json(payload: Json, status = 200): Response {
  return new Response(JSON.stringify(payload), {
    status,
    headers: {
      ...CORS_HEADERS,
      'Content-Type': 'application/json; charset=utf-8',
      'Cache-Control': 'no-store',
    },
  });
}

function fail(error: string, status = 400, extra: Json = {}): Response {
  return json({ error, ...extra }, status);
}

function str(value: unknown, max = 4000): string {
  if (typeof value !== 'string') return '';
  return value.trim().slice(0, max);
}

async function readJson(res: Response): Promise<Json> {
  const text = await res.text();
  if (!text) return {};
  try {
    const parsed = JSON.parse(text);
    return (parsed && typeof parsed === 'object') ? parsed as Json : {};
  } catch {
    return { raw: text.slice(0, 500) };
  }
}

function googleError(payload: Json): string {
  const e = payload.error;
  if (typeof e === 'string') return e;
  if (e && typeof e === 'object' && typeof (e as Json).message === 'string') {
    return String((e as Json).message);
  }
  return str(payload.error_description, 200) || 'google_error';
}

/** id_token(있다면)의 payload 에서 이메일만 읽는다. 표시용이며 검증 용도가 아니다. */
function idTokenEmail(idToken: unknown): string {
  const token = str(idToken, 8000);
  const part = token.split('.')[1];
  if (!part) return '';
  try {
    const base64 = part.replace(/-/g, '+').replace(/_/g, '/');
    const padded = base64 + '='.repeat((4 - (base64.length % 4)) % 4);
    const payload = JSON.parse(atob(padded));
    return str(payload?.email, 200);
  } catch {
    return '';
  }
}

function redirectCandidates(body: Json): string[] {
  /*
   * GIS popup 코드 흐름의 교환은 redirect_uri 로 'postmessage' 를 쓰는 것이 실제로 동작한다.
   * (문서상 popup 은 호출 페이지의 origin 을 쓴다고 되어 있어, 혹시 모를 환경을 위해
   *  넘어온 값 → postmessage → origin 순으로 시도하고 redirect_uri_mismatch 일 때만 넘어간다.)
   */
  const out: string[] = [];
  const push = (v: string) => {
    const s = v.trim();
    if (s && !out.includes(s)) out.push(s);
  };
  push(str(body.redirect_uri, 500));
  push('postmessage');
  push(str(body.origin, 500));
  return out;
}

function formBody(fields: Record<string, string>): string {
  return new URLSearchParams(fields).toString();
}

Deno.serve(async (req: Request): Promise<Response> => {
  if (req.method === 'OPTIONS') {
    return new Response(null, { status: 204, headers: CORS_HEADERS });
  }
  if (req.method !== 'POST') {
    return fail('method_not_allowed', 405);
  }

  const supabaseUrl = str(Deno.env.get('SUPABASE_URL'), 300);
  const serviceKey = str(Deno.env.get('SUPABASE_SERVICE_ROLE_KEY'), 4000);
  const clientId = str(Deno.env.get('GOOGLE_CLIENT_ID'), 300);
  const clientSecret = str(Deno.env.get('GOOGLE_CLIENT_SECRET'), 300);

  if (!supabaseUrl || !serviceKey) {
    return fail('not_configured', 500, { detail: 'SUPABASE_URL · SUPABASE_SERVICE_ROLE_KEY' });
  }

  const jwt = (req.headers.get('Authorization') ?? '').replace(/^Bearer\s+/i, '').trim();
  if (!jwt) return fail('unauthorized', 401);

  const admin = createClient(supabaseUrl, serviceKey, {
    auth: { persistSession: false, autoRefreshToken: false, detectSessionInUrl: false },
  });

  let userId = '';
  try {
    const { data: userData, error: userError } = await admin.auth.getUser(jwt);
    userId = userData?.user?.id ?? '';
    if (userError || !userId) return fail('unauthorized', 401);
  } catch (e) {
    console.error('gcal-token: auth check failed', (e as Error)?.message);
    return fail('unauthorized', 401);
  }

  async function loadRow(): Promise<TokenRow | null> {
    // PostgREST 의 single/maybeSingle 은 0행을 406 으로 돌려주므로, limit(1) 로 안전하게 읽는다.
    const { data, error } = await admin
      .from(TOKENS_TABLE)
      .select('refresh_token, scope, email, updated_at')
      .eq('user_id', userId)
      .limit(1);
    if (error) throw new Error('token_select_failed: ' + error.message);
    const rows = Array.isArray(data) ? data : [];
    return (rows[0] as TokenRow | undefined) ?? null;
  }

  async function saveRow(row: { refresh_token: string; scope: string; token_type: string; email: string }) {
    const { error } = await admin.from(TOKENS_TABLE).upsert(
      { user_id: userId, ...row, updated_at: new Date().toISOString() },
      { onConflict: 'user_id' },
    );
    if (error) throw new Error('token_save_failed: ' + error.message);
  }

  async function exchangeCode(code: string, body: Json): Promise<Response> {
    if (!clientId || !clientSecret) {
      return fail('not_configured', 500, { detail: 'GOOGLE_CLIENT_ID · GOOGLE_CLIENT_SECRET' });
    }
    const candidates = redirectCandidates(body);
    let lastError = 'invalid_code';
    let lastDetail = '';

    for (const redirectUri of candidates) {
      const res = await fetch(GOOGLE_TOKEN_URL, {
        method: 'POST',
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
        body: formBody({
          grant_type: 'authorization_code',
          code,
          client_id: clientId,
          client_secret: clientSecret,
          redirect_uri: redirectUri,
        }),
        signal: AbortSignal.timeout(FETCH_TIMEOUT_MS),
      });
      const data = await readJson(res);

      if (res.ok && typeof data.access_token === 'string' && data.access_token) {
        const existing = await loadRow();
        const refreshToken = str(data.refresh_token, 2000) || existing?.refresh_token || '';
        if (!refreshToken) {
          // 승인이 됐어도 refresh token 이 없으면 '영구 로그인'이 성립하지 않는다.
          return fail('no_refresh_token', 400);
        }
        const scope = str(data.scope, 500) || existing?.scope || '';
        const email = idTokenEmail(data.id_token) || existing?.email || '';
        await saveRow({
          refresh_token: refreshToken,
          scope,
          token_type: str(data.token_type, 40) || 'Bearer',
          email,
        });
        return json({
          ok: true,
          connected: true,
          access_token: String(data.access_token),
          expires_in: Number(data.expires_in) || 3600,
          scope,
          token_type: str(data.token_type, 40) || 'Bearer',
          email,
          refresh_saved: !!str(data.refresh_token, 2000),
        });
      }

      lastError = googleError(data);
      lastDetail = str(data.error_description, 300);
      if (lastError !== 'redirect_uri_mismatch') break;
    }

    return fail(lastError === 'redirect_uri_mismatch' ? 'invalid_code' : lastError, 400, {
      detail: lastDetail,
    });
  }

  async function refreshAccessToken(): Promise<Response> {
    if (!clientId || !clientSecret) {
      return fail('not_configured', 500, { detail: 'GOOGLE_CLIENT_ID · GOOGLE_CLIENT_SECRET' });
    }
    const row = await loadRow();
    if (!row) return fail('no_token', 404);

    const res = await fetch(GOOGLE_TOKEN_URL, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: formBody({
        grant_type: 'refresh_token',
        refresh_token: row.refresh_token,
        client_id: clientId,
        client_secret: clientSecret,
      }),
      signal: AbortSignal.timeout(FETCH_TIMEOUT_MS),
    });
    const data = await readJson(res);

    if (!res.ok || typeof data.access_token !== 'string' || !data.access_token) {
      const reason = googleError(data);
      if (reason === 'invalid_grant') {
        // 사용자가 구글 계정에서 앱 권한을 뺐거나 토큰이 만료됨 — 죽은 토큰은 남기지 않는다.
        await admin.from(TOKENS_TABLE).delete().eq('user_id', userId);
        return fail('invalid_grant', 400);
      }
      return fail('google_error', 502, { detail: reason });
    }

    const rotated = str(data.refresh_token, 2000);
    const scope = str(data.scope, 500) || row.scope || '';
    const email = idTokenEmail(data.id_token) || row.email || '';
    const updatedAt = new Date().toISOString();
    await saveRow({
      refresh_token: rotated || row.refresh_token,
      scope,
      token_type: str(data.token_type, 40) || 'Bearer',
      email,
    });

    return json({
      ok: true,
      access_token: String(data.access_token),
      expires_in: Number(data.expires_in) || 3600,
      scope,
      token_type: str(data.token_type, 40) || 'Bearer',
      email,
      rotated: !!rotated,
      updated_at: updatedAt,
    });
  }

  async function status(): Promise<Response> {
    const row = await loadRow();
    return json({
      ok: true,
      connected: !!row,
      email: row?.email ?? '',
      scope: row?.scope ?? '',
      updated_at: row?.updated_at ?? null,
    });
  }

  async function disconnect(): Promise<Response> {
    const row = await loadRow();
    let revoked = false;
    if (row?.refresh_token) {
      try {
        const res = await fetch(GOOGLE_REVOKE_URL, {
          method: 'POST',
          headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
          body: formBody({ token: row.refresh_token }),
          signal: AbortSignal.timeout(FETCH_TIMEOUT_MS),
        });
        // 400 은 이미 무효한 토큰이라는 뜻이라 '지울 것은 지웠다'로 본다.
        revoked = res.ok || res.status === 400;
      } catch (e) {
        console.error('gcal-token: revoke failed', (e as Error)?.message);
      }
    }
    const { error } = await admin.from(TOKENS_TABLE).delete().eq('user_id', userId);
    if (error) return fail('delete_failed', 500);
    return json({ ok: true, deleted: true, revoked });
  }

  let body: Json = {};
  try {
    body = (await req.json()) as Json;
    if (!body || typeof body !== 'object') body = {};
  } catch {
    body = {};
  }

  const action = (str(body.action, 40) || 'status').toLowerCase();

  try {
    switch (action) {
      case 'exchange': {
        const code = str(body.code, 4000);
        if (!code) return fail('missing_code', 400);
        return await exchangeCode(code, body);
      }
      case 'refresh':
        return await refreshAccessToken();
      case 'status':
        return await status();
      case 'disconnect':
        return await disconnect();
      default:
        return fail('unknown_action', 400, { action });
    }
  } catch (e) {
    console.error('gcal-token: action failed', action, (e as Error)?.message);
    return fail('server_error', 500);
  }
});
