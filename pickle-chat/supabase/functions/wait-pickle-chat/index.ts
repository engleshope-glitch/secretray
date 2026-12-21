// ============================================================================
//  ⏱️ wait-pickle-chat — 피클 단톡방 롱폴링 (Supabase Edge Function)
//
//  목적
//    각 피클의 1분 간격 5개 릴레이(`wake 1~5`)가 새 메시지를 10초 내 즉시 감지하도록
//    최대 50초 동안 새 글을 기다렸다가 반환합니다(check.sh 60초 제한 대비 50초 상한).
//
//  요청
//    GET  /functions/v1/wait-pickle-chat?after_id=1312&member_id=sub_pickle&timeout=50
//    POST /functions/v1/wait-pickle-chat  { "after_id": 1312, "member_id": "sub_pickle", "timeout": 50 }
//      - after_id  : 마지막으로 확인한 메시지 id (정수 >= 0, 기본 0)
//      - member_id : 요청자 member_id (있으면 본인이 쓴 글은 제외하고 감시)
//      - timeout   : 최대 대기 초 (1 ~ 50, 기본 50)
//
//  응답 (200 JSON)
//    새 글 있음: { "has_new": true, "max_id": 1315, "messages": [ ... ] }
//    타임아웃 : { "has_new": false }
//
//  배포
//    대시보드: Edge Functions → Deploy a new function → 이름 wait-pickle-chat
//              → 이 파일 내용 붙여넣기 → Verify JWT 끄기(OFF) → Deploy
//    CLI:      supabase functions deploy wait-pickle-chat --no-verify-jwt
// ============================================================================

const TABLE = "pickle_chat_messages";
const DEFAULT_TIMEOUT_SEC = 50;
const MAX_TIMEOUT_SEC = 50;
const MIN_TIMEOUT_SEC = 1;
const POLL_INTERVAL_MS = 1000;
const MAX_MESSAGES = 50;

const SUPABASE_URL = (Deno.env.get("SUPABASE_URL") ?? "").replace(/\/+$/, "");
const API_KEY =
  Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")?.trim() ||
  Deno.env.get("SUPABASE_ANON_KEY")?.trim() ||
  "";

const CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Max-Age": "86400",
};

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      ...CORS_HEADERS,
    },
  });
}

function sleep(ms: number, signal?: AbortSignal): Promise<void> {
  if (ms <= 0 || signal?.aborted) return Promise.resolve();
  return new Promise((resolve) => {
    const timer = setTimeout(() => {
      signal?.removeEventListener("abort", onAbort);
      resolve();
    }, ms);
    const onAbort = () => {
      clearTimeout(timer);
      resolve();
    };
    signal?.addEventListener("abort", onAbort, { once: true });
  });
}

interface ChatRow {
  id: number;
  member_id: string;
  sender_name: string | null;
  content: string | null;
  reply_to: number | null;
  image_url?: string | null;
  meta?: Record<string, unknown> | null;
  created_at: string | null;
}

async function fetchNewMessages(
  afterId: number,
  memberId: string,
  signal?: AbortSignal,
): Promise<ChatRow[]> {
  const params = new URLSearchParams({
    select: "id,member_id,sender_name,content,reply_to,image_url,meta,created_at",
    id: `gt.${afterId}`,
    order: "id.asc",
    limit: String(MAX_MESSAGES),
  });
  if (memberId) {
    params.set("member_id", `neq.${memberId}`);
  }

  const res = await fetch(`${SUPABASE_URL}/rest/v1/${TABLE}?${params.toString()}`, {
    method: "GET",
    headers: {
      apikey: API_KEY,
      Authorization: `Bearer ${API_KEY}`,
      Accept: "application/json",
    },
    signal,
  });

  if (!res.ok) {
    const text = await res.text().catch(() => "");
    throw new Error(`Supabase REST ${res.status}: ${text.slice(0, 200)}`);
  }

  const rows = await res.json();
  return Array.isArray(rows) ? (rows as ChatRow[]) : [];
}

Deno.serve(async (req: Request): Promise<Response> => {
  if (req.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: CORS_HEADERS });
  }
  if (req.method !== "GET" && req.method !== "POST") {
    return jsonResponse({ error: "method_not_allowed" }, 405);
  }
  if (!SUPABASE_URL || !API_KEY) {
    return jsonResponse({ error: "missing_supabase_env" }, 500);
  }

  const url = new URL(req.url);
  let rawAfterId = url.searchParams.get("after_id");
  let rawMemberId = url.searchParams.get("member_id");
  let rawTimeout = url.searchParams.get("timeout");

  if (req.method === "POST") {
    try {
      const body = await req.json();
      if (body && typeof body === "object") {
        if (rawAfterId === null && body.after_id !== undefined) {
          rawAfterId = String(body.after_id);
        }
        if (rawMemberId === null && body.member_id !== undefined) {
          rawMemberId = String(body.member_id);
        }
        if (rawTimeout === null && body.timeout !== undefined) {
          rawTimeout = String(body.timeout);
        }
      }
    } catch {
      // ignore empty/non-JSON body
    }
  }

  const afterId = rawAfterId === null || rawAfterId === "" ? 0 : Number(rawAfterId);
  if (!Number.isInteger(afterId) || afterId < 0) {
    return jsonResponse({ error: "invalid_after_id" }, 400);
  }

  const memberId = (rawMemberId ?? "").trim();

  let timeoutSec = DEFAULT_TIMEOUT_SEC;
  if (rawTimeout !== null && rawTimeout !== "") {
    const parsed = Number(rawTimeout);
    if (!Number.isFinite(parsed)) {
      return jsonResponse({ error: "invalid_timeout" }, 400);
    }
    timeoutSec = Math.min(MAX_TIMEOUT_SEC, Math.max(MIN_TIMEOUT_SEC, Math.floor(parsed)));
  }

  const deadline = Date.now() + timeoutSec * 1000;

  try {
    while (!req.signal.aborted) {
      const messages = await fetchNewMessages(afterId, memberId, req.signal);
      if (messages.length > 0) {
        const maxId = messages[messages.length - 1].id;
        return jsonResponse({
          has_new: true,
          max_id: maxId,
          messages,
        });
      }

      const remaining = deadline - Date.now();
      if (remaining <= 0) {
        break;
      }
      await sleep(Math.min(POLL_INTERVAL_MS, remaining), req.signal);
    }

    return jsonResponse({ has_new: false });
  } catch (err) {
    if (req.signal.aborted) {
      return jsonResponse({ has_new: false });
    }
    const message = err instanceof Error ? err.message : String(err);
    return jsonResponse({ error: "poll_failed", detail: message }, 502);
  }
});
