// ============================================================================
//  🗂️ secretary-api — 피클용 일정·할일·메모(secretary_state) API
//  (Supabase Edge Function · Deno)
//
//  목적
//    피클들이 김진현님의 일정·할일·메모(Supabase `public.secretary_state` 한 줄의
//    `data` jsonb)를 조회·추가·수정·완료·삭제할 수 있게 합니다. 일정수첩 웹 ·
//    일정관리/할일관리/메모관리 Android · 바탕화면 달력(DesktopCalendar)이 쓰는
//    문서 모양과 영역별 수정 시각(`meta.domains.*`) 규칙을 그대로 따릅니다.
//
//  인증
//    환경변수 `SECRETARY_API_TOKEN` 과 아래 헤더 중 하나를 상수 시간 비교합니다.
//      Authorization: Bearer <token>
//      x-secretary-token: <token>
//
//  엔드포인트
//    GET  /functions/v1/secretary-api?action=summary&days=7
//    POST /functions/v1/secretary-api      { "action": "...", ... }
//      action: summary | list | upsert_event | delete_event |
//              upsert_todo | toggle_todo | delete_todo |
//              upsert_memo | delete_memo
//
//  환경변수 (코드에 값을 적지 않습니다)
//    SUPABASE_URL               — Supabase Edge Functions 가 자동 주입
//    SUPABASE_SERVICE_ROLE_KEY  — Supabase Edge Functions 가 자동 주입
//    SECRETARY_API_TOKEN        — `supabase secrets set SECRETARY_API_TOKEN=...`
//    SECRETARY_USER_ID (선택)   — 넣으면 이 user_id 의 줄만 다룹니다.
//                                 비우면 secretary_state 에서 가장 최근에 고친
//                                 줄 하나를 씁니다(계정이 하나라면 그 줄).
//
//  배포
//    supabase secrets set SECRETARY_API_TOKEN=<비밀 토큰>
//    supabase functions deploy secretary-api --no-verify-jwt
//
//  주의: Verify JWT 를 켜면(= --no-verify-jwt 없이 배포하면) 게이트웨이가
//  Supabase JWT 를 요구해 이 함수의 토큰 인증까지 닿지 못합니다. 반드시
//  Verify JWT OFF 로 배포하세요.
// ============================================================================

const TABLE = "secretary_state";
const MAX_RETRIES = 3; // 낙관적 락 충돌 시 최대 재시도 횟수(처음 시도 포함 최대 4번)
const KST_OFFSET_MS = 9 * 60 * 60 * 1000;
const DAY_MS = 24 * 60 * 60 * 1000;

const LIMIT_EVENTS = 3000;
const LIMIT_TODOS = 1000;
const LIMIT_MEMOS = 300;

const TODO_REPEATS = ["none", "daily", "everyOtherDay", "weekly", "weekdays", "monthly"];

// 일정수첩 v1.44 · 메모관리 v1.4 색 이름표(24색 + 예전 lavender)
const MEMO_COLORS = [
  "blue", "green", "rose", "violet", "amber", "teal",
  "red", "coral", "orange", "yellow", "lime", "mint", "forest", "aqua",
  "sky", "indigo", "navy", "purple", "plum", "magenta", "pink", "brown", "slate", "gray",
  "lavender",
];

const SUPABASE_URL = (Deno.env.get("SUPABASE_URL") ?? "").replace(/\/+$/, "");
const SERVICE_ROLE_KEY = (Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "").trim();
const API_TOKEN = (Deno.env.get("SECRETARY_API_TOKEN") ?? "").trim();
const PINNED_USER_ID = (Deno.env.get("SECRETARY_USER_ID") ?? "").trim();

const CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "authorization, x-secretary-token, x-client-info, apikey, content-type",
  "Access-Control-Max-Age": "86400",
};

// ----------------------------------------------------------------------------
//  공통 유틸
// ----------------------------------------------------------------------------

class HttpError extends Error {
  status: number;
  code: string;
  constructor(status: number, code: string, message?: string) {
    super(message ?? code);
    this.status = status;
    this.code = code;
  }
}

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

function hasOwn(obj: unknown, key: string): boolean {
  return !!obj && typeof obj === "object" && Object.prototype.hasOwnProperty.call(obj, key);
}

function isObj(v: unknown): v is Record<string, unknown> {
  return !!v && typeof v === "object" && !Array.isArray(v);
}

function deepClone<T>(v: T): T {
  return JSON.parse(JSON.stringify(v)) as T;
}

function nowIso(ms: number = Date.now()): string {
  return new Date(ms).toISOString();
}

function isoOr(v: unknown, fallback: string): string {
  if (typeof v === "string" && v) {
    const t = Date.parse(v);
    if (!Number.isNaN(t)) return new Date(t).toISOString();
  }
  return fallback;
}

function isTime(v: unknown): v is string {
  return typeof v === "string" && /^([01]\d|2[0-3]):[0-5]\d$/.test(v);
}

function isValidDateKey(v: unknown): v is string {
  if (typeof v !== "string" || !/^\d{4}-\d{2}-\d{2}$/.test(v)) return false;
  const t = Date.parse(`${v}T00:00:00Z`);
  if (Number.isNaN(t)) return false;
  return new Date(t).toISOString().slice(0, 10) === v;
}

function todayKst(nowMs: number = Date.now()): string {
  return new Date(nowMs + KST_OFFSET_MS).toISOString().slice(0, 10);
}

function addDaysKey(key: string, days: number): string {
  const t = Date.parse(`${key}T00:00:00Z`);
  return new Date(t + days * DAY_MS).toISOString().slice(0, 10);
}

function isoWeekday(key: string): number {
  const d = new Date(`${key}T00:00:00Z`).getUTCDay();
  return d === 0 ? 7 : d;
}

function pad2(n: number): string {
  return n < 10 ? "0" + n : String(n);
}

function clampInt(v: unknown, min: number, max: number, fallback: number): number {
  if (v === undefined || v === null || v === "") return fallback;
  const n = typeof v === "number" ? v : Number(String(v).trim());
  if (!Number.isFinite(n)) return fallback;
  return Math.min(max, Math.max(min, Math.floor(n)));
}

let uidSeq = 0;
/** 일정수첩 웹 `sUid(prefix)` 와 같은 모양: prefix_ + base36 시각 + 일련번호 + 임의 3문자 */
function uid(prefix: string): string {
  uidSeq += 1;
  return (
    prefix + "_" + Date.now().toString(36) + uidSeq.toString(36) +
    Math.random().toString(36).slice(2, 5)
  );
}

/** 일정수첩 `sClean` 과 같은 규칙 — CRLF→LF, 제어 문자 제거, 줄 끝 공백 제거, 앞뒤 공백 제거, 길이 제한 */
function clean(v: unknown, max = 0): string {
  let s = (v === null || v === undefined) ? "" : String(v);
  s = s.replace(/\r\n?/g, "\n")
    .replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]/g, "")
    .replace(/[ \t]+$/gm, "")
    .trim();
  if (max > 0 && s.length > max) s = s.slice(0, max);
  return s;
}

function cleanId(raw: unknown): string {
  const v = clean(raw, 0).trim();
  if (!v || v.length > 60) return "";
  return v;
}

function cleanKindId(raw: unknown): string {
  const v = typeof raw === "string" ? raw.trim() : "";
  if (!v || v.length > 40) return "";
  if (!/^[A-Za-z0-9_-]+$/.test(v)) return "";
  return v.toLowerCase();
}

function normalizeEventKind(k: unknown): string {
  return cleanKindId(k) || "work";
}

function normalizeTodoKind(k: unknown): string {
  return cleanKindId(k) || "work";
}

function normalizeMemoKind(k: unknown): string {
  return cleanKindId(k) || "work";
}

/** 일정 알림(시작 몇 분 전) — 0..43200(30일) 정수, 없으면 "" (웹 저장 모양) */
function normalizeReminder(v: unknown): number | "" {
  if (v === undefined || v === null || v === "") return "";
  if (v === -1) return "";
  const n = typeof v === "number" ? v : parseInt(String(v).trim(), 10);
  if (!Number.isFinite(n) || n < 0 || n > 30 * 24 * 60) return "";
  return Math.floor(n);
}

function normalizeEndDate(startKey: string, endKey: unknown): string {
  if (!isValidDateKey(startKey) || !isValidDateKey(endKey)) return "";
  return endKey > startKey ? endKey : "";
}

/** RRULE 문자열 — `RRULE:` 접두사 제거, 공백 제거, 허용 모양만 */
function cleanRrule(v: unknown): string {
  let s = clean(v, 300).replace(/^RRULE:/i, "").replace(/\s+/g, "");
  if (!s) return "";
  if (!/^FREQ=(DAILY|WEEKLY|MONTHLY|YEARLY)(;[A-Z]+=[^;]+)*$/.test(s)) return "";
  return s;
}

// ----------------------------------------------------------------------------
//  인증 (상수 시간 비교)
// ----------------------------------------------------------------------------

function constantTimeEqual(a: string, b: string): boolean {
  const enc = new TextEncoder();
  const ab = enc.encode(a);
  const bb = enc.encode(b);
  const len = Math.max(ab.length, bb.length);
  let diff = ab.length ^ bb.length;
  for (let i = 0; i < len; i++) {
    diff |= (ab[i] ?? 0) ^ (bb[i] ?? 0);
  }
  return diff === 0;
}

function extractToken(req: Request): string {
  const direct = req.headers.get("x-secretary-token");
  if (direct && direct.trim()) return direct.trim();
  const auth = req.headers.get("authorization") ?? "";
  const m = /^Bearer\s+(.+)$/i.exec(auth.trim());
  return m ? m[1].trim() : "";
}

function isAuthorized(req: Request): boolean {
  const given = extractToken(req);
  if (!given || !API_TOKEN) return false;
  return constantTimeEqual(given, API_TOKEN);
}

// ----------------------------------------------------------------------------
//  Supabase REST (service role) — secretary_state 한 줄 읽기/쓰기
// ----------------------------------------------------------------------------

interface RestResult {
  ok: boolean;
  status: number;
  body: unknown;
}

async function rest(path: string, init: RequestInit = {}): Promise<RestResult> {
  const headers: Record<string, string> = {
    apikey: SERVICE_ROLE_KEY,
    Authorization: `Bearer ${SERVICE_ROLE_KEY}`,
    Accept: "application/json",
    ...(init.headers as Record<string, string> | undefined ?? {}),
  };
  if (init.body !== undefined && !headers["Content-Type"]) {
    headers["Content-Type"] = "application/json";
  }
  const res = await fetch(`${SUPABASE_URL}/rest/v1/${path}`, { ...init, headers });
  const text = await res.text();
  let body: unknown = null;
  if (text) {
    try {
      body = JSON.parse(text);
    } catch {
      body = text;
    }
  }
  return { ok: res.ok, status: res.status, body };
}

function restErrorDetail(r: RestResult): string {
  const b = r.body;
  if (typeof b === "string") return b.slice(0, 300);
  if (isObj(b)) {
    const msg = b.message ?? b.error_description ?? b.msg ?? b.error ?? "";
    return String(msg).slice(0, 300);
  }
  return "";
}

async function resolveUserId(): Promise<string> {
  if (PINNED_USER_ID) return PINNED_USER_ID;
  const r = await rest(
    `${TABLE}?select=user_id,updated_at&order=updated_at.desc&limit=1`,
    { method: "GET" },
  );
  if (!r.ok) {
    throw new HttpError(502, "supabase_error", `secretary_state 조회 실패(${r.status}): ${restErrorDetail(r)}`);
  }
  const rows = Array.isArray(r.body) ? r.body as Array<Record<string, unknown>> : [];
  if (rows.length === 0) {
    throw new HttpError(404, "state_not_found", "secretary_state 에 저장된 줄이 없습니다.");
  }
  return String(rows[0].user_id);
}

interface StateRow {
  userId: string;
  data: Record<string, unknown>;
  updatedAt: string;
}

function parseData(raw: unknown): Record<string, unknown> {
  let data = raw;
  if (typeof data === "string") {
    try {
      data = JSON.parse(data);
    } catch {
      throw new HttpError(502, "invalid_state_data", "secretary_state.data 를 읽지 못했습니다.");
    }
  }
  if (!isObj(data)) {
    throw new HttpError(502, "invalid_state_data", "secretary_state.data 가 JSON 객체가 아닙니다.");
  }
  return data;
}

async function readState(userId?: string): Promise<StateRow> {
  const uidValue = userId ?? await resolveUserId();
  const params = new URLSearchParams({
    user_id: `eq.${uidValue}`,
    select: "data,updated_at",
    limit: "1",
  });
  const r = await rest(`${TABLE}?${params.toString()}`, { method: "GET" });
  if (!r.ok) {
    throw new HttpError(502, "supabase_error", `secretary_state 조회 실패(${r.status}): ${restErrorDetail(r)}`);
  }
  const rows = Array.isArray(r.body) ? r.body as Array<Record<string, unknown>> : [];
  if (rows.length === 0) {
    throw new HttpError(404, "state_not_found", "secretary_state 에 해당 계정의 줄이 없습니다.");
  }
  const row = rows[0];
  return {
    userId: uidValue,
    data: parseData(row.data),
    updatedAt: String(row.updated_at ?? ""),
  };
}

/**
 * 낙관적 락 쓰기 — 읽었을 때의 `updated_at` 을 조건(eq)으로 걸어 PATCH.
 * 그 사이에 앱(웹·Android·PC)이나 다른 피클이 줄을 고쳐 `updated_at` 이 바뀌었으면
 * 0행이 바뀌어 false 를 돌려줍니다(→ 다시 읽고 재시도).
 */
async function writeState(
  userId: string,
  data: Record<string, unknown>,
  stamp: string,
  prevUpdatedAt: string,
): Promise<boolean> {
  const params = new URLSearchParams({
    user_id: `eq.${userId}`,
    updated_at: `eq.${prevUpdatedAt}`,
  });
  const r = await rest(`${TABLE}?${params.toString()}`, {
    method: "PATCH",
    headers: {
      Prefer: "return=representation",
    },
    body: JSON.stringify({ data, updated_at: stamp }),
  });
  if (!r.ok) {
    throw new HttpError(502, "supabase_error", `secretary_state 저장 실패(${r.status}): ${restErrorDetail(r)}`);
  }
  if (Array.isArray(r.body)) return r.body.length > 0;
  // return=representation 이면 배열 — 예외적인 모양이면 성공으로 본다
  return true;
}

function touchDomain(data: Record<string, unknown>, domain: string, stamp: string): void {
  if (!isObj(data.meta)) data.meta = {};
  const meta = data.meta as Record<string, unknown>;
  if (!isObj(meta.domains)) meta.domains = {};
  const domains = meta.domains as Record<string, unknown>;
  domains[domain] = stamp;
  if (typeof meta.createdAt !== "string" || !meta.createdAt) meta.createdAt = stamp;
  const prev = typeof meta.updatedAt === "string" ? Date.parse(meta.updatedAt) : NaN;
  if (Number.isNaN(prev) || Date.parse(stamp) > prev) meta.updatedAt = stamp;
}

interface MutationResult<T> {
  result: T;
  updatedAt: string;
  attempts: number;
}

async function mutateState<T>(
  domain: string,
  fn: (data: Record<string, unknown>) => T,
): Promise<MutationResult<T>> {
  let userId: string | null = null;
  for (let attempt = 1; attempt <= MAX_RETRIES + 1; attempt++) {
    userId = userId ?? await resolveUserId();
    const state = await readState(userId);
    const data = deepClone(state.data);
    const result = fn(data);
    const stamp = nowIso();
    touchDomain(data, domain, stamp);
    const ok = await writeState(userId, data, stamp, state.updatedAt);
    if (ok) return { result, updatedAt: stamp, attempts: attempt };
  }
  throw new HttpError(409, "conflict", "secretary_state 가 동시에 수정되어 저장하지 못했습니다. 다시 시도해 주세요.");
}

// ----------------------------------------------------------------------------
//  일정(events) 정규화
// ----------------------------------------------------------------------------

function findItem(list: unknown, id: string): Record<string, unknown> | null {
  if (!Array.isArray(list)) return null;
  for (const item of list) {
    if (isObj(item) && item.id === id) return item;
  }
  return null;
}

function createEvent(data: Record<string, unknown>, input: Record<string, unknown>): Record<string, unknown> {
  if (hasOwn(input, "date") && input.date !== "" && !isValidDateKey(input.date)) {
    throw new HttpError(400, "invalid_date", "date 는 YYYY-MM-DD 형식이어야 합니다.");
  }
  const date = isValidDateKey(input.date) ? input.date : todayKst();
  const title = clean(input.title, 120);
  if (!title) throw new HttpError(400, "missing_title", "일정 제목(title)이 필요합니다.");

  const recurring = clean(input.recurring || input.googleRecurringId, 200);
  const googleRecurringId = clean(input.googleRecurringId || input.recurring, 200);
  const ev: Record<string, unknown> = {
    id: uid("ev"),
    date,
    time: isTime(input.time) ? input.time : "",
    endDate: normalizeEndDate(date, input.endDate),
    title,
    kind: normalizeEventKind(input.kind),
    memo: clean(input.memo, 300),
    important: input.important === true,
    done: input.done === true,
    reminder: normalizeReminder(input.reminder),
    createdAt: nowIso(),
    recurring,
    googleRecurringId,
  };
  if (isTime(input.endTime)) ev.endTime = input.endTime;
  const rrule = cleanRrule(input.rrule);
  if (rrule) ev.rrule = rrule;
  if (hasOwn(input, "localSeries")) ev.localSeries = input.localSeries === true;

  if (!Array.isArray(data.events)) data.events = [];
  const list = data.events as unknown[];
  if (list.length >= LIMIT_EVENTS) {
    throw new HttpError(400, "limit_reached", `일정은 최대 ${LIMIT_EVENTS}개까지 저장할 수 있습니다.`);
  }
  // id 를 직접 준 upsert 라면 그 id 를 쓴다(없거나 모양이 틀리면 새 id)
  const givenId = cleanId(input.id);
  if (givenId && !findItem(list, givenId)) ev.id = givenId;
  list.push(ev);
  return ev;
}

function applyEventUpdates(e: Record<string, unknown>, input: Record<string, unknown>): Record<string, unknown> {
  if (hasOwn(input, "title")) {
    const t = clean(input.title, 120);
    if (!t) throw new HttpError(400, "missing_title", "일정 제목(title)은 비울 수 없습니다.");
    e.title = t;
  }
  if (hasOwn(input, "date")) {
    if (!isValidDateKey(input.date)) throw new HttpError(400, "invalid_date", "date 는 YYYY-MM-DD 형식이어야 합니다.");
    e.date = input.date;
  }
  if (hasOwn(input, "time")) e.time = isTime(input.time) ? input.time : "";
  if (hasOwn(input, "endDate") || hasOwn(input, "date")) {
    const base = isValidDateKey(e.date) ? e.date : "";
    e.endDate = normalizeEndDate(base, hasOwn(input, "endDate") ? input.endDate : e.endDate);
  }
  if (hasOwn(input, "kind")) e.kind = normalizeEventKind(input.kind);
  if (hasOwn(input, "memo")) e.memo = clean(input.memo, 300);
  if (hasOwn(input, "important")) e.important = input.important === true;
  if (hasOwn(input, "done")) e.done = input.done === true;
  if (hasOwn(input, "reminder")) e.reminder = normalizeReminder(input.reminder);
  if (hasOwn(input, "rrule")) {
    const r = cleanRrule(input.rrule);
    if (r) e.rrule = r;
    else delete e.rrule;
  }
  if (hasOwn(input, "endTime")) {
    if (isTime(input.endTime)) e.endTime = input.endTime;
    else delete e.endTime;
  }
  if (hasOwn(input, "recurring")) e.recurring = clean(input.recurring, 200);
  if (hasOwn(input, "googleRecurringId")) e.googleRecurringId = clean(input.googleRecurringId, 200);
  if (hasOwn(input, "localSeries")) e.localSeries = input.localSeries === true;
  return e;
}

function upsertEvent(data: Record<string, unknown>, input: Record<string, unknown>): { item: Record<string, unknown>; created: boolean } {
  const id = cleanId(input.id);
  if (id) {
    const list = Array.isArray(data.events) ? data.events : [];
    const existing = findItem(list, id);
    if (existing) return { item: applyEventUpdates(existing, input), created: false };
  }
  return { item: createEvent(data, input), created: true };
}

function seriesKeyOf(e: Record<string, unknown>): string {
  if (e.rrule) return String(e.id || "");
  return clean(e.recurring || e.googleRecurringId, 200);
}

function deleteEvent(data: Record<string, unknown>, input: Record<string, unknown>): {
  id: string;
  deleted: Record<string, unknown>;
  removed_ids: string[];
  removed_count: number;
} {
  const id = cleanId(input.id);
  if (!id) throw new HttpError(400, "missing_id", "일정 id 가 필요합니다.");
  if (!Array.isArray(data.events)) throw new HttpError(404, "event_not_found", "일정을 찾지 못했습니다.");
  const list = data.events as unknown[];
  const target = findItem(list, id);
  if (!target) throw new HttpError(404, "event_not_found", `일정(${id})을 찾지 못했습니다.`);

  const wholeSeries = input.series === true || String(input.scope ?? "").toLowerCase() === "series";
  const key = wholeSeries ? seriesKeyOf(target) : "";
  const removed: Record<string, unknown>[] = [];
  const removedIds: string[] = [];
  for (let i = list.length - 1; i >= 0; i--) {
    const item = list[i];
    if (!isObj(item)) continue;
    const take = wholeSeries && key
      ? (item.id === key || seriesKeyOf(item) === key)
      : item.id === id;
    if (take) {
      removed.unshift(item);
      removedIds.unshift(String(item.id));
      list.splice(i, 1);
    }
  }
  return { id, deleted: target, removed_ids: removedIds, removed_count: removed.length };
}

// ----------------------------------------------------------------------------
//  할 일(todos) 정규화 · 반복 회차
// ----------------------------------------------------------------------------

function normalizeTodoDate(v: unknown): string {
  return isValidDateKey(typeof v === "string" ? v.trim() : v) ? String(v).trim() : "";
}

function normalizeTodoRepeat(v: unknown): string {
  const s = typeof v === "string" ? v.trim().toLowerCase() : "";
  for (const rep of TODO_REPEATS) {
    if (rep.toLowerCase() === s) return rep;
  }
  return "none";
}

function normalizeTodoDays(raw: unknown, repeat: string): number[] {
  if (normalizeTodoRepeat(repeat) !== "weekdays" || !Array.isArray(raw)) return [];
  const out: number[] = [];
  for (const item of raw) {
    let d = NaN;
    if (typeof item === "number") d = Math.floor(item);
    else if (typeof item === "string" && /^\d+$/.test(item.trim())) d = parseInt(item.trim(), 10);
    if (Number.isFinite(d) && d >= 1 && d <= 7 && !out.includes(d)) out.push(d);
  }
  out.sort((a, b) => a - b);
  return out;
}

function normalizeTodoRemind(raw: unknown): { at: string } | { before: number } | null {
  if (!isObj(raw)) return null;
  if (isTime(raw.at)) return { at: raw.at };
  let before = raw.before;
  if (typeof before === "string" && /^\d+$/.test(before.trim())) before = parseInt(before.trim(), 10);
  if (typeof before === "number" && Number.isFinite(before) && before >= 0 && before <= 60 * 24 * 60) {
    return { before: Math.floor(before) };
  }
  return null;
}

function normalizeTodoDue(raw: unknown): Record<string, unknown> | null {
  if (isObj(raw)) {
    const date = normalizeTodoDate(raw.date);
    if (!date) return null;
    const out = deepClone(raw) as Record<string, unknown>;
    out.date = date;
    if (out.time !== undefined && !isTime(out.time)) delete out.time;
    const repeat = normalizeTodoRepeat(out.repeat);
    if (repeat === "none") delete out.repeat;
    else out.repeat = repeat;
    const days = normalizeTodoDays(out.days, repeat);
    if (days.length) out.days = days;
    else delete out.days;
    const remind = normalizeTodoRemind(out.remind);
    if (remind) out.remind = remind;
    else delete out.remind;
    return out;
  }
  if (typeof raw === "string") {
    const only = normalizeTodoDate(raw);
    return only ? { date: only } : null;
  }
  return null;
}

function todoDueDate(t: Record<string, unknown>): string {
  const due = t.due;
  if (isObj(due) && isValidDateKey(due.date)) return due.date;
  return "";
}

function todoDueTime(t: Record<string, unknown>): string {
  const due = t.due;
  if (isObj(due) && isTime(due.time)) return due.time;
  return "";
}

function todoRepeatDaysOf(due: Record<string, unknown>): number[] {
  if (normalizeTodoRepeat(due.repeat) !== "weekdays") return [];
  let days = normalizeTodoDays(due.days, "weekdays");
  if (!days.length) {
    const date = normalizeTodoDate(due.date);
    const own = date ? isoWeekday(date) : 0;
    if (own) days = [own];
  }
  return days;
}

function addMonthClamped(key: string): string {
  const parts = key.split("-").map(Number);
  let y = parts[0];
  let m = parts[1] + 1;
  const d = parts[2];
  if (m > 12) { m = 1; y += 1; }
  const last = new Date(Date.UTC(y, m, 0)).getUTCDate();
  return `${y}-${pad2(m)}-${pad2(Math.min(d, last))}`;
}

function nextTodoRepeatDate(due: Record<string, unknown>, fromKey: string): string {
  const rep = normalizeTodoRepeat(due.repeat);
  if (!isValidDateKey(fromKey) || rep === "none") return "";
  if (rep === "weekdays") {
    const days = todoRepeatDaysOf(due);
    if (!days.length) return "";
    for (let i = 1; i <= 7; i++) {
      const d = addDaysKey(fromKey, i);
      if (days.includes(isoWeekday(d))) return d;
    }
    return "";
  }
  if (rep === "daily") return addDaysKey(fromKey, 1);
  if (rep === "everyOtherDay") return addDaysKey(fromKey, 2);
  if (rep === "weekly") return addDaysKey(fromKey, 7);
  if (rep === "monthly") return addMonthClamped(fromKey);
  return "";
}

/** [todayKey] 뒤의 첫 회차로 맞춘 due — 반복이 없거나 마감이 없으면 null */
function nextTodoDue(rawDue: unknown, todayKey: string): Record<string, unknown> | null {
  if (!isObj(rawDue)) return null;
  if (normalizeTodoRepeat(rawDue.repeat) === "none") return null;
  const date = normalizeTodoDate(rawDue.date);
  if (!date) return null;
  let next = nextTodoRepeatDate(rawDue, date);
  let guard = 0;
  while (next && !(next > todayKey) && guard < 400) {
    next = nextTodoRepeatDate(rawDue, next);
    guard++;
  }
  if (!next || !(next > todayKey)) return null;
  const out = deepClone(rawDue) as Record<string, unknown>;
  out.date = next;
  if (normalizeTodoRepeat(rawDue.repeat) === "weekdays") out.days = todoRepeatDaysOf(rawDue);
  return normalizeTodoDue(out) ?? out;
}

function applyTodoPeriod(item: Record<string, unknown>, f: Record<string, unknown>): void {
  if (hasOwn(f, "startDate")) {
    if (f.startDate === "" || f.startDate === null || f.startDate === undefined) {
      delete item.startDate;
    } else {
      const start = normalizeTodoDate(f.startDate);
      if (!start) throw new HttpError(400, "invalid_startDate", "startDate 는 YYYY-MM-DD 형식이어야 합니다.");
      item.startDate = start;
    }
  }
  const hasDue = hasOwn(f, "due");
  const hasEnd = hasOwn(f, "endDate") || hasOwn(f, "dueDate");
  if (hasDue || hasEnd) {
    if (hasDue) {
      const raw = f.due;
      if (raw === "" || raw === null || raw === undefined) {
        delete item.due;
      } else {
        const next = normalizeTodoDue(raw);
        if (!next) throw new HttpError(400, "invalid_due", "due.date 는 YYYY-MM-DD 형식이어야 합니다.");
        item.due = next;
      }
    } else {
      const raw = hasOwn(f, "endDate") ? f.endDate : f.dueDate;
      if (raw === "" || raw === null || raw === undefined) {
        delete item.due;
      } else {
        const d = normalizeTodoDate(raw);
        if (!d) throw new HttpError(400, "invalid_endDate", "endDate 는 YYYY-MM-DD 형식이어야 합니다.");
        const merged: Record<string, unknown> = isObj(item.due) ? deepClone(item.due) as Record<string, unknown> : {};
        merged.date = d;
        item.due = normalizeTodoDue(merged) ?? { date: d };
      }
    }
    delete item.dueDate;
    delete item.endDate;
  }
}

function createTodo(data: Record<string, unknown>, input: Record<string, unknown>): Record<string, unknown> {
  const text = clean(input.text, 200);
  if (!text) throw new HttpError(400, "missing_text", "할 일 내용(text)이 필요합니다.");
  const item: Record<string, unknown> = {
    id: uid("td"),
    text,
    kind: normalizeTodoKind(input.kind),
    pinned: input.pinned === true,
    done: input.done === true,
    createdAt: nowIso(),
  };
  applyTodoPeriod(item, input);
  const series = cleanId(input.series);
  if (series) item.series = series;

  if (!Array.isArray(data.todos)) data.todos = [];
  const list = data.todos as unknown[];
  if (list.length >= LIMIT_TODOS) {
    throw new HttpError(400, "limit_reached", `할 일은 최대 ${LIMIT_TODOS}개까지 저장할 수 있습니다.`);
  }
  const givenId = cleanId(input.id);
  if (givenId && !findItem(list, givenId)) item.id = givenId;
  list.push(item);
  return item;
}

function applyTodoUpdates(t: Record<string, unknown>, input: Record<string, unknown>): Record<string, unknown> {
  if (hasOwn(input, "text")) {
    const text = clean(input.text, 200);
    if (!text) throw new HttpError(400, "missing_text", "할 일 내용(text)은 비울 수 없습니다.");
    t.text = text;
  }
  if (hasOwn(input, "kind")) t.kind = normalizeTodoKind(input.kind);
  if (hasOwn(input, "pinned")) t.pinned = input.pinned === true;
  if (hasOwn(input, "done")) t.done = input.done === true;
  if (hasOwn(input, "series")) {
    const s = cleanId(input.series);
    if (s) t.series = s;
    else delete t.series;
  }
  applyTodoPeriod(t, input);
  return t;
}

function upsertTodo(data: Record<string, unknown>, input: Record<string, unknown>): { item: Record<string, unknown>; created: boolean } {
  const id = cleanId(input.id);
  if (id) {
    const list = Array.isArray(data.todos) ? data.todos : [];
    const existing = findItem(list, id);
    if (existing) return { item: applyTodoUpdates(existing, input), created: false };
  }
  return { item: createTodo(data, input), created: true };
}

function addTodoOccurrence(
  data: Record<string, unknown>,
  t: Record<string, unknown>,
  todayKey: string,
): Record<string, unknown> | null {
  const next = nextTodoDue(t.due, todayKey);
  if (!next) return null;
  if (!Array.isArray(data.todos)) data.todos = [];
  const list = data.todos as unknown[];
  if (list.length >= LIMIT_TODOS) return null;
  const item = deepClone(t) as Record<string, unknown>;
  item.id = uid("td");
  item.text = clean(t.text, 200);
  if (!item.text) return null;
  item.kind = normalizeTodoKind(t.kind);
  item.pinned = t.pinned === true;
  item.done = false;
  item.createdAt = nowIso();
  item.due = next;
  item.series = (typeof t.series === "string" && t.series) ? t.series : String(t.id);
  delete item.dueDate;
  delete item.endDate;
  delete item.deletedAt;
  delete item.doneAt;
  list.push(item);
  return item;
}

function revokeTodoOccurrence(
  data: Record<string, unknown>,
  t: Record<string, unknown>,
  todayKey: string,
): number {
  const next = nextTodoDue(t.due, todayKey);
  if (!next) return 0;
  const series = (typeof t.series === "string" && t.series) ? t.series : String(t.id);
  if (!Array.isArray(data.todos)) return 0;
  const list = data.todos as unknown[];
  let removed = 0;
  for (let i = list.length - 1; i >= 0; i--) {
    const o = list[i];
    if (!isObj(o) || o.id === t.id || o.done === true) continue;
    if ((typeof o.series === "string" ? o.series : "") !== series) continue;
    if (todoDueDate(o) !== String(next.date)) continue;
    if (o.text !== t.text) continue;
    list.splice(i, 1);
    removed++;
  }
  return removed;
}

function toggleTodo(data: Record<string, unknown>, input: Record<string, unknown>): Record<string, unknown> {
  const id = cleanId(input.id);
  if (!id) throw new HttpError(400, "missing_id", "할 일 id 가 필요합니다.");
  const t = findItem(data.todos, id);
  if (!t) throw new HttpError(404, "todo_not_found", `할 일(${id})을 찾지 못했습니다.`);
  const wantDone = hasOwn(input, "done") ? input.done === true : t.done !== true;
  t.done = wantDone;
  const today = todayKst();
  let occurrence: Record<string, unknown> | null = null;
  let removed = 0;
  if (wantDone) occurrence = addTodoOccurrence(data, t, today);
  else removed = revokeTodoOccurrence(data, t, today);
  return {
    todo: t,
    done: wantDone,
    next_occurrence: occurrence,
    removed_occurrences: removed,
  };
}

function sortTrash(list: unknown[]): unknown[] {
  return list.slice().sort((a, b) => {
    const ao = isObj(a) ? a : {};
    const bo = isObj(b) ? b : {};
    const ta = isoOr(ao.deletedAt, "");
    const tb = isoOr(bo.deletedAt, "");
    if (ta !== tb) return ta < tb ? 1 : -1;
    const ia = String(ao.id ?? "");
    const ib = String(bo.id ?? "");
    if (ia !== ib) return ia < ib ? 1 : -1;
    return 0;
  });
}

function addTrashEntry(data: Record<string, unknown>, key: string, entry: Record<string, unknown>, max: number): void {
  const prev = Array.isArray(data[key]) ? data[key] as unknown[] : [];
  const rest = prev.filter((x) => !(isObj(x) && x.id === entry.id));
  rest.push(entry);
  data[key] = sortTrash(rest).slice(0, max);
}

function deleteTrashable(
  data: Record<string, unknown>,
  kind: "todos" | "memos",
  input: Record<string, unknown>,
): Record<string, unknown> {
  const id = cleanId(input.id);
  if (!id) throw new HttpError(400, "missing_id", `${kind === "todos" ? "할 일" : "메모"} id 가 필요합니다.`);
  const permanent = input.permanent === true;
  const trashKey = kind === "todos" ? "todoTrash" : "memoTrash";
  const max = kind === "todos" ? LIMIT_TODOS : LIMIT_MEMOS;
  const notFound = kind === "todos" ? "todo_not_found" : "memo_not_found";

  if (!Array.isArray(data[kind])) data[kind] = [];
  const list = data[kind] as unknown[];
  const idx = list.findIndex((x) => isObj(x) && x.id === id);
  if (idx >= 0) {
    const [item] = list.splice(idx, 1) as Record<string, unknown>[];
    if (permanent) {
      return { id, permanent: true, trashed: false, purged_from_trash: false, item };
    }
    const entry = deepClone(item);
    entry.deletedAt = nowIso();
    addTrashEntry(data, trashKey, entry, max);
    return { id, permanent: false, trashed: true, purged_from_trash: false, item, trash_entry: entry };
  }
  const trash = Array.isArray(data[trashKey]) ? data[trashKey] as unknown[] : [];
  const ti = trash.findIndex((x) => isObj(x) && x.id === id);
  if (ti < 0) throw new HttpError(404, notFound, `${kind === "todos" ? "할 일" : "메모"}(${id})을 찾지 못했습니다.`);
  if (permanent) {
    const [removed] = trash.splice(ti, 1) as Record<string, unknown>[];
    return { id, permanent: true, trashed: false, purged_from_trash: true, item: removed };
  }
  return { id, permanent: false, trashed: true, purged_from_trash: false, already_trashed: true, trash_entry: trash[ti] };
}

// ----------------------------------------------------------------------------
//  메모(memos) 정규화
// ----------------------------------------------------------------------------

const MEMO_MAX_TEXT = 300;
const MEMO_MAX_TITLE = 60;

function cleanCategoryName(raw: unknown): string {
  return clean(raw, 12).replace(/\n+/g, " ").trim();
}

function cleanMemoTitle(raw: unknown): string {
  const s = clean(raw, 0).replace(/\n+/g, " ").replace(/\s+/g, " ").trim();
  return s.length > MEMO_MAX_TITLE ? s.slice(0, MEMO_MAX_TITLE).trim() : s;
}

function memoBodyLimit(title: string): number {
  const t = cleanMemoTitle(title);
  return t ? Math.max(0, MEMO_MAX_TEXT - t.length - 1) : MEMO_MAX_TEXT;
}

function composeMemoText(title: string, body: unknown): string {
  const t = cleanMemoTitle(title);
  const b = clean(body, 0);
  if (!t) return b.slice(0, MEMO_MAX_TEXT);
  if (!b) return t;
  const room = Math.max(0, MEMO_MAX_TEXT - t.length - 1);
  if (!room) return t;
  return t + "\n" + b.slice(0, room);
}

interface MemoFields {
  title: string;
  body: string;
  text: string;
}

function normalizeMemoFields(title: unknown, body: unknown): MemoFields | null {
  const t = cleanMemoTitle(title);
  let b = clean(body, 0);
  if (!t && !b) return null;
  if (t) {
    const room = memoBodyLimit(t);
    if (b.length > room) b = b.slice(0, room).trim();
  } else {
    b = b.slice(0, MEMO_MAX_TEXT);
  }
  return { title: t, body: b, text: composeMemoText(t, b) };
}

function resolveMemoFields(title: unknown, body: unknown, text: unknown): MemoFields | null {
  const t = cleanMemoTitle(title);
  const b = clean(body, 0);
  const raw = clean(text, 0);
  if (!raw) return normalizeMemoFields(t, b);
  if (!t && !b) return normalizeMemoFields("", raw);
  const composed = composeMemoText(t, b);
  const same = raw === composed || (raw.length >= MEMO_MAX_TEXT && composed.indexOf(raw) === 0);
  if (same) return normalizeMemoFields(t, b);
  if (t && raw.indexOf(t) === 0) return normalizeMemoFields(t, raw.slice(t.length).replace(/^\n/, ""));
  return normalizeMemoFields("", raw);
}

function normalizeMemoColor(c: unknown): string {
  return (typeof c === "string" && MEMO_COLORS.includes(c)) ? c : "yellow";
}

function memoKindNameFor(data: Record<string, unknown>, kind: string): string {
  if (kind === "work" || kind === "personal") return "";
  if (!Array.isArray(data.memoKinds)) return "";
  for (const k of data.memoKinds) {
    if (isObj(k) && k.id === kind && k.deleted !== true) return cleanCategoryName(k.name);
  }
  return "";
}

function applyMemoKind(m: Record<string, unknown>, data: Record<string, unknown>, kind: unknown): void {
  m.kind = normalizeMemoKind(kind);
  const name = memoKindNameFor(data, m.kind as string);
  if (name) m.kindName = name;
  else delete m.kindName;
}

function createMemo(data: Record<string, unknown>, input: Record<string, unknown>): Record<string, unknown> {
  const body = hasOwn(input, "body")
    ? input.body
    : (hasOwn(input, "content") ? input.content : input.text);
  const fields = normalizeMemoFields(input.title, body);
  if (!fields) throw new HttpError(400, "missing_memo_text", "메모 내용(text 또는 body)이 필요합니다.");
  const now = nowIso();
  const m: Record<string, unknown> = { id: uid("mm"), text: fields.text };
  if (fields.title) {
    m.title = fields.title;
    m.body = fields.body;
  }
  m.color = normalizeMemoColor(input.color);
  m.kind = normalizeMemoKind(input.kind);
  const kname = memoKindNameFor(data, m.kind as string);
  if (kname) m.kindName = kname;
  m.pinned = input.pinned === true;
  m.createdAt = now;
  m.updatedAt = now;

  if (!Array.isArray(data.memos)) data.memos = [];
  const list = data.memos as unknown[];
  if (list.length >= LIMIT_MEMOS) {
    throw new HttpError(400, "limit_reached", `메모는 최대 ${LIMIT_MEMOS}개까지 저장할 수 있습니다.`);
  }
  const givenId = cleanId(input.id);
  if (givenId && !findItem(list, givenId)) m.id = givenId;
  list.push(m);
  return m;
}

function applyMemoUpdates(m: Record<string, unknown>, data: Record<string, unknown>, input: Record<string, unknown>): Record<string, unknown> {
  const has = (k: string) => hasOwn(input, k);
  let next: MemoFields | null;
  if (has("title") || has("body") || has("text")) {
    const body = has("body")
      ? input.body
      : (has("text") ? input.text : (typeof m.body === "string" ? m.body : m.text));
    next = normalizeMemoFields(has("title") ? input.title : (typeof m.title === "string" ? m.title : ""), body);
  } else {
    next = resolveMemoFields(m.title ?? "", m.body ?? "", m.text ?? "");
  }
  if (!next) throw new HttpError(400, "missing_memo_text", "메모 내용은 비울 수 없습니다.");
  m.text = next.text;
  if (next.title) {
    m.title = next.title;
    m.body = next.body;
  } else {
    delete m.title;
    delete m.body;
  }
  if (has("color")) m.color = normalizeMemoColor(input.color);
  if (has("kind")) applyMemoKind(m, data, input.kind);
  if (has("pinned")) m.pinned = input.pinned === true;
  m.updatedAt = nowIso();
  return m;
}

function upsertMemo(data: Record<string, unknown>, input: Record<string, unknown>): { item: Record<string, unknown>; created: boolean } {
  const id = cleanId(input.id);
  if (id) {
    const list = Array.isArray(data.memos) ? data.memos : [];
    const existing = findItem(list, id);
    if (existing) return { item: applyMemoUpdates(existing, data, input), created: false };
  }
  return { item: createMemo(data, input), created: true };
}

// ----------------------------------------------------------------------------
//  정렬 · 조회(list) · 요약(summary)
// ----------------------------------------------------------------------------

function sortEvents(list: Record<string, unknown>[]): Record<string, unknown>[] {
  return list.slice().sort((a, b) => {
    const ad = String(a.date ?? "");
    const bd = String(b.date ?? "");
    if (ad !== bd) return ad < bd ? -1 : 1;
    const at = isTime(a.time) ? a.time : "99:99";
    const bt = isTime(b.time) ? b.time : "99:99";
    if (at !== bt) return at < bt ? -1 : 1;
    const ai = a.important === true;
    const bi = b.important === true;
    if (ai !== bi) return ai ? -1 : 1;
    const ac = String(a.createdAt ?? "");
    const bc = String(b.createdAt ?? "");
    if (ac !== bc) return ac < bc ? -1 : 1;
    const aid = String(a.id ?? "");
    const bid = String(b.id ?? "");
    return aid < bid ? -1 : aid > bid ? 1 : 0;
  });
}

function eventEndKey(e: Record<string, unknown>): string {
  const start = typeof e.date === "string" ? e.date : "";
  const end = typeof e.endDate === "string" ? e.endDate : "";
  return (end && end > start) ? end : start;
}

function eventInRange(e: Record<string, unknown>, from: string, to: string): boolean {
  const start = typeof e.date === "string" ? e.date : "";
  if (!isValidDateKey(start)) return false;
  const end = eventEndKey(e);
  if (from && end < from) return false;
  if (to && start > to) return false;
  return true;
}

function sortTodosRecent(list: Record<string, unknown>[]): Record<string, unknown>[] {
  return list.slice().sort((a, b) => {
    const ad = a.done === true, bd = b.done === true;
    if (ad !== bd) return ad ? 1 : -1;
    const ap = a.pinned === true, bp = b.pinned === true;
    if (ap !== bp) return ap ? -1 : 1;
    const ac = String(a.createdAt ?? ""), bc = String(b.createdAt ?? "");
    if (ac !== bc) return ac < bc ? 1 : -1;
    const aid = String(a.id ?? ""), bid = String(b.id ?? "");
    if (aid !== bid) return aid < bid ? 1 : -1;
    return 0;
  });
}

function sortTodosDue(list: Record<string, unknown>[]): Record<string, unknown>[] {
  return list.slice().sort((a, b) => {
    const ad = a.done === true, bd = b.done === true;
    if (ad !== bd) return ad ? 1 : -1;
    const ap = a.pinned === true, bp = b.pinned === true;
    if (ap !== bp) return ap ? -1 : 1;
    const add = todoDueDate(a) || "9999-99-99";
    const bdd = todoDueDate(b) || "9999-99-99";
    if (add !== bdd) return add < bdd ? -1 : 1;
    const at = todoDueTime(a) || "99:99";
    const bt = todoDueTime(b) || "99:99";
    if (at !== bt) return at < bt ? -1 : 1;
    const ac = String(a.createdAt ?? ""), bc = String(b.createdAt ?? "");
    if (ac !== bc) return ac < bc ? 1 : -1;
    const aid = String(a.id ?? ""), bid = String(b.id ?? "");
    if (aid !== bid) return aid < bid ? 1 : -1;
    return 0;
  });
}

function sortMemos(list: Record<string, unknown>[]): Record<string, unknown>[] {
  return list.slice().sort((a, b) => {
    const ap = a.pinned === true, bp = b.pinned === true;
    if (ap !== bp) return ap ? -1 : 1;
    const ac = String(a.createdAt ?? ""), bc = String(b.createdAt ?? "");
    if (ac !== bc) return ac < bc ? 1 : -1;
    const aid = String(a.id ?? ""), bid = String(b.id ?? "");
    if (aid !== bid) return aid < bid ? 1 : -1;
    return 0;
  });
}

function isTodoOverdue(t: Record<string, unknown>, today: string, nowMs: number): boolean {
  if (t.done === true) return false;
  const due = t.due;
  if (!isObj(due) || !isValidDateKey(due.date)) return false;
  if (isTime(due.time)) {
    const ms = Date.parse(`${due.date}T${due.time}:00+09:00`);
    return Number.isFinite(ms) && ms < nowMs;
  }
  return due.date < today;
}

function listEvents(data: Record<string, unknown>, input: Record<string, unknown>): Record<string, unknown>[] {
  let list = (Array.isArray(data.events) ? data.events : []).filter(isObj);
  const from = input.from === undefined || input.from === null ? "" : String(input.from).trim();
  const to = input.to === undefined || input.to === null ? "" : String(input.to).trim();
  if (from && !isValidDateKey(from)) throw new HttpError(400, "invalid_from", "from 은 YYYY-MM-DD 형식이어야 합니다.");
  if (to && !isValidDateKey(to)) throw new HttpError(400, "invalid_to", "to 는 YYYY-MM-DD 형식이어야 합니다.");
  if (input.date !== undefined && input.date !== null && input.date !== "") {
    if (!isValidDateKey(input.date)) throw new HttpError(400, "invalid_date", "date 는 YYYY-MM-DD 형식이어야 합니다.");
    const day = String(input.date);
    list = list.filter((e) => eventInRange(e, day, day));
  }
  if (from || to) list = list.filter((e) => eventInRange(e, from || "0000-01-01", to || "9999-12-31"));
  if (input.category !== undefined && input.category !== null && String(input.category).trim() !== "" && String(input.category).toLowerCase() !== "all") {
    const want = normalizeEventKind(input.category);
    list = list.filter((e) => normalizeEventKind(e.kind) === want);
  }
  if (hasOwn(input, "done")) list = list.filter((e) => (e.done === true) === (input.done === true));
  if (hasOwn(input, "important")) list = list.filter((e) => (e.important === true) === (input.important === true));
  if (typeof input.q === "string" && input.q.trim()) {
    const q = input.q.trim().toLowerCase();
    list = list.filter((e) => (String(e.title ?? "") + "\n" + String(e.memo ?? "")).toLowerCase().includes(q));
  }
  return sortEvents(list).slice(0, clampInt(input.limit, 1, LIMIT_EVENTS, 200));
}

function listTodos(data: Record<string, unknown>, input: Record<string, unknown>): Record<string, unknown>[] {
  let list = (Array.isArray(data.todos) ? data.todos : []).filter(isObj);
  const status = String(input.status ?? "").trim().toLowerCase();
  if (status) {
    if (status === "open" || status === "active" || status === "undone") list = list.filter((t) => t.done !== true);
    else if (status === "done" || status === "completed") list = list.filter((t) => t.done === true);
    else if (status !== "all") throw new HttpError(400, "invalid_status", "status 는 open|done|all 중 하나여야 합니다.");
  }
  if (hasOwn(input, "done")) list = list.filter((t) => (t.done === true) === (input.done === true));
  if (input.category !== undefined && input.category !== null && String(input.category).trim() !== "" && String(input.category).toLowerCase() !== "all") {
    const want = normalizeTodoKind(input.category);
    list = list.filter((t) => normalizeTodoKind(t.kind) === want);
  }
  if (typeof input.q === "string" && input.q.trim()) {
    const q = input.q.trim().toLowerCase();
    list = list.filter((t) => String(t.text ?? "").toLowerCase().includes(q));
  }
  const dueFrom = input.due_from ? String(input.due_from).trim() : "";
  const dueTo = input.due_to ? String(input.due_to).trim() : "";
  if (dueFrom && !isValidDateKey(dueFrom)) throw new HttpError(400, "invalid_due_from", "due_from 은 YYYY-MM-DD 형식이어야 합니다.");
  if (dueTo && !isValidDateKey(dueTo)) throw new HttpError(400, "invalid_due_to", "due_to 는 YYYY-MM-DD 형식이어야 합니다.");
  if (dueFrom || dueTo) {
    list = list.filter((t) => {
      const d = todoDueDate(t);
      if (!d) return false;
      if (dueFrom && d < dueFrom) return false;
      if (dueTo && d > dueTo) return false;
      return true;
    });
  }
  if (hasOwn(input, "overdue")) {
    const today = todayKst();
    const nowMs = Date.now();
    const want = input.overdue === true;
    list = list.filter((t) => isTodoOverdue(t, today, nowMs) === want);
  }
  const sorted = String(input.sort ?? "").toLowerCase() === "due" ? sortTodosDue(list) : sortTodosRecent(list);
  return sorted.slice(0, clampInt(input.limit, 1, LIMIT_TODOS, 500));
}

function listMemos(data: Record<string, unknown>, input: Record<string, unknown>): Record<string, unknown>[] {
  let list = (Array.isArray(data.memos) ? data.memos : []).filter(isObj);
  if (input.category !== undefined && input.category !== null && String(input.category).trim() !== "" && String(input.category).toLowerCase() !== "all") {
    const want = normalizeMemoKind(input.category);
    list = list.filter((m) => normalizeMemoKind(m.kind) === want);
  }
  if (hasOwn(input, "pinned")) list = list.filter((m) => (m.pinned === true) === (input.pinned === true));
  if (typeof input.q === "string" && input.q.trim()) {
    const q = input.q.trim().toLowerCase();
    list = list.filter((m) =>
      (String(m.title ?? "") + "\n" + String(m.body ?? "") + "\n" + String(m.text ?? "")).toLowerCase().includes(q)
    );
  }
  return sortMemos(list).slice(0, clampInt(input.limit, 1, LIMIT_MEMOS, 100));
}

function buildList(data: Record<string, unknown>, input: Record<string, unknown>, stateUpdatedAt: string): Record<string, unknown> {
  const kindRaw = String(input.kind ?? "all").trim().toLowerCase();
  if (!["events", "todos", "memos", "all"].includes(kindRaw)) {
    throw new HttpError(400, "invalid_kind", "kind 는 events|todos|memos|all 중 하나여야 합니다.");
  }
  const out: Record<string, unknown> = {
    ok: true,
    action: "list",
    kind: kindRaw,
    state_updated_at: stateUpdatedAt,
    counts: {
      events: Array.isArray(data.events) ? data.events.length : 0,
      todos: Array.isArray(data.todos) ? data.todos.length : 0,
      memos: Array.isArray(data.memos) ? data.memos.length : 0,
      todoTrash: Array.isArray(data.todoTrash) ? data.todoTrash.length : 0,
      memoTrash: Array.isArray(data.memoTrash) ? data.memoTrash.length : 0,
    },
  };
  const returned: Record<string, number> = {};
  if (kindRaw === "events" || kindRaw === "all") {
    const events = listEvents(data, input);
    out.events = events;
    returned.events = events.length;
  }
  if (kindRaw === "todos" || kindRaw === "all") {
    const todos = listTodos(data, input);
    out.todos = todos;
    returned.todos = todos.length;
  }
  if (kindRaw === "memos" || kindRaw === "all") {
    const memos = listMemos(data, input);
    out.memos = memos;
    returned.memos = memos.length;
  }
  if (input.include_trash === true) {
    out.todoTrash = Array.isArray(data.todoTrash) ? data.todoTrash : [];
    out.memoTrash = Array.isArray(data.memoTrash) ? data.memoTrash : [];
  }
  out.returned = returned;
  return out;
}

function buildSummary(data: Record<string, unknown>, input: Record<string, unknown>, stateUpdatedAt: string): Record<string, unknown> {
  const nowMs = Date.now();
  const today = todayKst(nowMs);
  const days = clampInt(input.days, 0, 60, 7);
  const to = addDaysKey(today, days);

  const eventsAll = (Array.isArray(data.events) ? data.events : []).filter(isObj);
  const events = sortEvents(eventsAll.filter((e) => eventInRange(e, today, to)));

  const todosAll = (Array.isArray(data.todos) ? data.todos : []).filter(isObj);
  const openTodos = todosAll.filter((t) => t.done !== true);
  const overdueIds: string[] = [];
  for (const t of openTodos) {
    if (isTodoOverdue(t, today, nowMs)) overdueIds.push(String(t.id ?? ""));
  }
  const overdueSet = new Set(overdueIds);
  const todos = openTodos.slice().sort((a, b) => {
    const ao = overdueSet.has(String(a.id ?? "")) ? 0 : 1;
    const bo = overdueSet.has(String(b.id ?? "")) ? 0 : 1;
    if (ao !== bo) return ao - bo;
    const ad = todoDueDate(a) || "9999-99-99";
    const bd = todoDueDate(b) || "9999-99-99";
    if (ad !== bd) return ad < bd ? -1 : 1;
    const at = todoDueTime(a) || "99:99";
    const bt = todoDueTime(b) || "99:99";
    if (at !== bt) return at < bt ? -1 : 1;
    const ap = a.pinned === true ? 0 : 1;
    const bp = b.pinned === true ? 0 : 1;
    if (ap !== bp) return ap - bp;
    const ac = String(a.createdAt ?? ""), bc = String(b.createdAt ?? "");
    if (ac !== bc) return ac < bc ? 1 : -1;
    const aid = String(a.id ?? ""), bid = String(b.id ?? "");
    return aid < bid ? 1 : aid > bid ? -1 : 0;
  }).slice(0, clampInt(input.todo_limit, 1, LIMIT_TODOS, 100));

  const memosAll = (Array.isArray(data.memos) ? data.memos : []).filter(isObj);
  const memos = memosAll.slice().sort((a, b) => {
    const ap = a.pinned === true ? 0 : 1;
    const bp = b.pinned === true ? 0 : 1;
    if (ap !== bp) return ap - bp;
    const au = String(a.updatedAt ?? a.createdAt ?? "");
    const bu = String(b.updatedAt ?? b.createdAt ?? "");
    if (au !== bu) return au < bu ? 1 : -1;
    const ac = String(a.createdAt ?? ""), bc = String(b.createdAt ?? "");
    if (ac !== bc) return ac < bc ? 1 : -1;
    const aid = String(a.id ?? ""), bid = String(b.id ?? "");
    return aid < bid ? 1 : aid > bid ? -1 : 0;
  }).slice(0, clampInt(input.memo_limit, 1, LIMIT_MEMOS, 10));

  return {
    ok: true,
    action: "summary",
    as_of: nowIso(nowMs),
    timezone: "Asia/Seoul",
    today,
    range: { from: today, to, days },
    state_updated_at: stateUpdatedAt,
    counts: {
      events_in_range: events.length,
      todos_open: openTodos.length,
      todos_overdue: overdueIds.length,
      memos_total: memosAll.length,
      memos_returned: memos.length,
    },
    overdue_todo_ids: overdueIds,
    events,
    todos,
    memos,
  };
}

// ----------------------------------------------------------------------------
//  라우팅
// ----------------------------------------------------------------------------

function itemInput(body: Record<string, unknown>, key: string): Record<string, unknown> {
  if (isObj(body[key])) return body[key] as Record<string, unknown>;
  return body;
}

Deno.serve(async (req: Request): Promise<Response> => {
  if (req.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: CORS_HEADERS });
  }
  if (req.method !== "GET" && req.method !== "POST") {
    return jsonResponse({ ok: false, error: "method_not_allowed" }, 405);
  }
  if (!API_TOKEN) {
    return jsonResponse({ ok: false, error: "SECRETARY_API_TOKEN not configured" }, 500);
  }
  if (!SUPABASE_URL || !SERVICE_ROLE_KEY) {
    return jsonResponse({ ok: false, error: "missing_supabase_env" }, 500);
  }
  if (!isAuthorized(req)) {
    return jsonResponse({ ok: false, error: "unauthorized", message: "토큰이 없거나 올바르지 않습니다." }, 401);
  }

  const url = new URL(req.url);
  let input: Record<string, unknown> = {};

  if (req.method === "GET") {
    for (const [k, v] of url.searchParams.entries()) input[k] = v;
    const action = String(url.searchParams.get("action") ?? "summary").trim() || "summary";
    input.action = action;
    if (action !== "summary") {
      return jsonResponse({ ok: false, error: "invalid_action", message: "GET 은 action=summary 만 지원합니다. 나머지는 POST JSON 으로 보내세요." }, 400);
    }
  } else {
    const raw = await req.text();
    if (raw.trim()) {
      try {
        const parsed = JSON.parse(raw);
        if (!isObj(parsed)) throw new Error("not_object");
        input = parsed;
      } catch {
        return jsonResponse({ ok: false, error: "invalid_json", message: "JSON 객체 본문이 필요합니다." }, 400);
      }
    }
    if (!input.action) {
      const qa = url.searchParams.get("action");
      if (qa) input.action = qa;
    }
  }

  const action = String(input.action ?? "").trim();

  try {
    switch (action) {
      case "summary": {
        const st = await readState();
        return jsonResponse(buildSummary(st.data, input, st.updatedAt));
      }
      case "list": {
        const st = await readState();
        return jsonResponse(buildList(st.data, input, st.updatedAt));
      }
      case "upsert_event": {
        const payload = itemInput(input, "event");
        const res = await mutateState("events", (data) => upsertEvent(data, payload));
        const r = res.result;
        return jsonResponse({
          ok: true,
          action,
          created: r.created,
          item: r.item,
          state_updated_at: res.updatedAt,
          attempts: res.attempts,
        });
      }
      case "delete_event": {
        const payload = itemInput(input, "event");
        const res = await mutateState("events", (data) => deleteEvent(data, payload));
        return jsonResponse({
          ok: true,
          action,
          id: res.result.id,
          deleted: res.result.deleted,
          removed_ids: res.result.removed_ids,
          removed_count: res.result.removed_count,
          state_updated_at: res.updatedAt,
          attempts: res.attempts,
        });
      }
      case "upsert_todo": {
        const payload = itemInput(input, "todo");
        const res = await mutateState("todos", (data) => upsertTodo(data, payload));
        const r = res.result;
        return jsonResponse({
          ok: true,
          action,
          created: r.created,
          item: r.item,
          state_updated_at: res.updatedAt,
          attempts: res.attempts,
        });
      }
      case "toggle_todo": {
        const payload = itemInput(input, "todo");
        const res = await mutateState("todos", (data) => toggleTodo(data, payload));
        return jsonResponse({
          ok: true,
          action,
          id: res.result.id,
          done: res.result.done,
          todo: res.result.todo,
          next_occurrence: res.result.next_occurrence,
          removed_occurrences: res.result.removed_occurrences,
          state_updated_at: res.updatedAt,
          attempts: res.attempts,
        });
      }
      case "delete_todo": {
        const payload = itemInput(input, "todo");
        const res = await mutateState("todos", (data) => deleteTrashable(data, "todos", payload));
        return jsonResponse({
          ...res.result,
          ok: true,
          action,
          state_updated_at: res.updatedAt,
          attempts: res.attempts,
        });
      }
      case "upsert_memo": {
        const payload = itemInput(input, "memo");
        const res = await mutateState("memos", (data) => upsertMemo(data, payload));
        const r = res.result;
        return jsonResponse({
          ok: true,
          action,
          created: r.created,
          item: r.item,
          state_updated_at: res.updatedAt,
          attempts: res.attempts,
        });
      }
      case "delete_memo": {
        const payload = itemInput(input, "memo");
        const res = await mutateState("memos", (data) => deleteTrashable(data, "memos", payload));
        return jsonResponse({
          ...res.result,
          ok: true,
          action,
          state_updated_at: res.updatedAt,
          attempts: res.attempts,
        });
      }
      default:
        return jsonResponse({
          ok: false,
          error: "invalid_action",
          message: "action: summary | list | upsert_event | delete_event | upsert_todo | toggle_todo | delete_todo | upsert_memo | delete_memo",
        }, 400);
    }
  } catch (err) {
    if (err instanceof HttpError) {
      return jsonResponse({ ok: false, error: err.code, message: err.message }, err.status);
    }
    const message = err instanceof Error ? err.message : String(err);
    return jsonResponse({ ok: false, error: "internal_error", detail: message }, 500);
  }
});
