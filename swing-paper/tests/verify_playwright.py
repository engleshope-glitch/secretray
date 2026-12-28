#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""실전모의투자(swing-paper) v2.0.0 — Playwright Chromium 검증 스크립트

v2.0.0 변경: KRX 실전 규칙 반영
  ① 이름 — 헤더·<title>·manifest = `실전모의투자` (부제 `SK증권 02 · KRX 실전 규칙 · 모의투자`),
     URL(/secretray/swing-paper/)·localStorage 키(swing-paper-v1) 100% 유지.
  ② KRX 정규장 시간 게이트 — 평일 09:00~15:30 KST(주말·2026 KRX 휴장일 제외)만 `● 장중 · 정규장 운영 중`,
     그 밖에는 `장 마감` + `정규장(09:00~15:30)이 끝나서 지금은 예약 주문만 가능해요` 안내로
     시장가 즉시 체결 비활성화 → 익일 시초가 예약 / 지정가 예약만 접수.
     설정 탭 `장 시간 무시(연습 테스트 모드)` 토글(기본 OFF).
     시세 신선도: 장중 시세가 20분 이상 오래되면 `장중 14:37 (N분 지연)` 표시.
  ③ KRX 공식 호가단위 — 개별주 7단계 / ETF 2단계. 지정가 ± 버튼 1호가씩, 입력·손절·목표 계산가 자동 정렬.
  ④ 20일 일봉 순수 SVG 차트(캔들 20 + MA5/MA20 + 거래량) + 시가·고가·저가·거래량 스트립 — 매수 탭·종목 상세 시트.
  ⑤ APP_VERSION 2.0.2 · sw.js CACHE `swing-paper-v2.0.2`.

검증 구성(시각은 페이지 Date를 고정해 결정적으로 재현):
  A) 장중 시뮬레이션(2026-12-28 월 10:30 KST 고정 · INTRADAY 픽스처 · 390×844 라이트):
     헤더/배지 → 매수 탭 차트·OHLCV → 예산 차단 → 시장가 매수(최신 시세 재확인) →
     지정가 ± 틱(ETF 5원·개별주 100원)·호가 정렬 → 지정가 예약 →
     자동 손절(호가 정렬 손절가)·지정가 체결·자동 익절 → 매도 시트 시장가 고정 → 수동 매도 → 설정 → 백업
  A2) 장 마감 시뮬레이션(2026-12-28 월 16:10 KST 고정 · CLOSE 픽스처):
     `장 마감` 배지·안내·시장가 비활성 → 익일 시초가 예약 접수 → 지정가 예약 →
     매도 시트 시장가 차단(시드 보유) → 연습 테스트 모드(장 시간 무시) ON → 시장가 매수 가능
  A3) 다음 정규장 시초가 체결(2026-12-29 화 09:10 KST 고정 · 12/29 INTRADAY 픽스처):
     익일 시초가 예약이 12/29 시초가 80,500원에 체결(open_fill) · 지정가 예약은 유지
  A4) prices.json 재확인 실패 시 체결 차단
  B) 360·390·1280 × 라이트/다크 × (장중/장 마감): 가로 넘침 0 · 터치 ≥44px · 글자 잘림 0 ·
     차트 렌더(캔들 20·MA5·MA20·거래량) · 배지/버튼 상태 · 콘솔/페이지 오류 0 · 매도 시트 넘침 0
  C) 실측 prices.json + 실제 현재 시각: 장 상태 배지·시세 배지·차트·호가단위 일치
"""
from __future__ import annotations

import argparse
import http.server
import json
import pathlib
import re
import socketserver
import sys
import tempfile
import threading
from datetime import datetime, timedelta, timezone

try:
    from playwright.sync_api import sync_playwright
except Exception as e:  # pragma: no cover
    print("playwright를 불러오지 못했습니다:", e)
    sys.exit(2)

KST = timezone(timedelta(hours=9))
HERE = pathlib.Path(__file__).resolve().parent
APP_DIR = HERE.parent
REPO_ROOT = APP_DIR.parent

TAB_ORDER = ["summary", "buy", "candidates", "journal", "settings"]
TAB_LABELS = ["요약", "매수", "후보", "일지", "설정"]

# v2.0.0 — 2026 KRX 휴장일(주말 제외 17일) + 2027-01-01 신정 (app과 동일 목록)
KRX_HOLIDAYS = {
    "2026-01-01", "2026-02-16", "2026-02-17", "2026-02-18", "2026-03-02",
    "2026-05-01", "2026-05-05", "2026-05-25", "2026-06-03", "2026-07-17",
    "2026-08-17", "2026-09-24", "2026-09-25", "2026-10-05", "2026-10-09",
    "2026-12-25", "2026-12-31", "2027-01-01",
}

# 고정 시각 (UTC) — 2026-12-28 월요일(거래일)
CLOCK_OPEN = "2026-12-28T01:30:00Z"       # 10:30 KST — 정규장 운영 중
CLOCK_CLOSED = "2026-12-28T07:10:00Z"     # 16:10 KST — 장 마감
CLOCK_NEXTDAY = "2026-12-29T00:10:00Z"    # 12/29(화) 09:10 KST — 정규장 운영 중
ASOF_OPEN = "2026-12-28T01:30:00Z"        # 장중 시세 시각 = 현재 시각 → 지연 0
ASOF_NEXTDAY = "2026-12-29T00:05:00Z"     # 12/29 09:05 KST

OPEN_0930 = "2026-12-28T00:30:00Z"        # 09:30 KST


class Handler(http.server.SimpleHTTPRequestHandler):
    PRICES_FIXTURE_PATH = None

    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=str(REPO_ROOT), **kwargs)

    def translate_path(self, path):
        clean = path.split("?", 1)[0].split("#", 1)[0]
        if Handler.PRICES_FIXTURE_PATH and clean == "/swing-paper/prices.json":
            return Handler.PRICES_FIXTURE_PATH
        return super().translate_path(path)

    def log_message(self, *args):
        pass

    def end_headers(self):
        # 로컬 검증 중 픽스처를 같은 URL로 여러 번 바꿔 쓰므로 HTTP 캐시(304)를 막는다
        self.send_header("Cache-Control", "no-store, max-age=0")
        super().end_headers()


def set_price(fixture, code, close, open_=None, high=None, low=None):
    """픽스처의 한 종목 현재가를 바꾼다(같은 날 캔들 마지막 봉도 맞춰 차트·시세 일관성 유지)."""
    it = fixture["items"][code]
    prev = int(it.get("prevClose") or close)
    close = int(close)
    it["close"] = close
    it["change"] = close - prev
    it["changePct"] = round(it["change"] / prev * 100.0, 2) if prev > 0 else 0.0
    it["fits300k"] = bool(close <= 300000)
    if open_ is not None:
        it["open"] = int(open_)
    if high is not None:
        it["high"] = int(high)
    if low is not None:
        it["low"] = int(low)
    cs = it.get("candles")
    if isinstance(cs, list) and cs:
        last = cs[-1]
        last[1] = int(it.get("open") or close)
        last[2] = int(max(it.get("high") or close, last[1], close))
        last[3] = int(min(it.get("low") or close, last[1], close))
        last[4] = close
        if it.get("volume"):
            last[5] = int(it["volume"])
    return it


def build_open_fixture(real):
    """장중 시뮬레이션(2026-12-28 10:30 KST) — 실측 12/28 종가·캔들·OHLCV를 INTRADAY로."""
    items = {}
    for code, it in real["items"].items():
        oitem = dict(it)
        close = int(it["close"])
        prev = int(it.get("prevClose") or close)
        oitem.update({
            "close": close, "prevClose": prev, "change": close - prev,
            "changePct": round((close - prev) / prev * 100.0, 2) if prev else 0.0,
            "tradeDate": "2026-12-28", "priceType": "INTRADAY", "asOf": ASOF_OPEN,
            "fits300k": bool(close <= 300000),
        })
        items[code] = oitem
    out = dict(real)
    out["updatedAt"] = ASOF_OPEN
    out["items"] = items
    return out


def build_closed_fixture(real):
    """장 마감(2026-12-28 16:10 KST) — 실측 12/28 확정 종가 그대로(CLOSE)."""
    items = {}
    for code, it in real["items"].items():
        citem = dict(it)
        citem.update({"priceType": "CLOSE", "asOf": None, "tradeDate": "2026-12-28"})
        if not isinstance(citem.get("candles"), list) or not citem["candles"]:
            raise RuntimeError("prices.json에 candles가 없습니다 — update_prices.py를 먼저 실행하세요")
        items[code] = citem
    out = dict(real)
    out["updatedAt"] = "2026-12-28T07:13:24Z"
    out["items"] = items
    return out


def build_nextday_fixture(closed_fixture):
    """다음 정규장(2026-12-29 09:05 KST) — KODEX 200 시초가 80,500 · 현재가 80,800."""
    fx = json.loads(json.dumps(closed_fixture))
    items = fx["items"]
    for code, it in items.items():
        trade = "2026-12-29"
        it["tradeDate"] = trade
        it["priceType"] = "INTRADAY"
        it["asOf"] = ASOF_NEXTDAY
        it["prevClose"] = int(it["close"])
        it["change"] = 0
        it["changePct"] = 0.0
    # KODEX 200: 12/29 시초가 80,500·현재 80,800 · 고 81,000 · 저 80,200
    k = items["069500"]
    prev = int(k["prevClose"])
    k.update({"open": 80500, "high": 81000, "low": 80200, "volume": 12000000, "close": 80800})
    k["change"] = 80800 - prev
    k["changePct"] = round(k["change"] / prev * 100.0, 2)
    k["candles"] = list(k["candles"]) + [["2026-12-29", 80500, 81000, 80200, 80800, 12000000]]
    fx["updatedAt"] = ASOF_NEXTDAY
    return fx


def write_fixture(path_obj, fixture):
    path_obj.write_text(json.dumps(fixture, ensure_ascii=False), encoding="utf-8")


def start_server(port: int = 0):
    socketserver.TCPServer.allow_reuse_address = True
    httpd = socketserver.TCPServer(("127.0.0.1", port), Handler)
    threading.Thread(target=httpd.serve_forever, daemon=True).start()
    return httpd, httpd.server_address[1]


RESULTS: list[tuple[str, bool, str]] = []


def check(name: str, cond: bool, detail: str = ""):
    ok = bool(cond)
    RESULTS.append((name, ok, detail if not ok else ""))
    print(("PASS " if ok else "FAIL ") + name + ((" · " + str(detail)[:300]) if (detail and not ok) else ""), flush=True)


def kst_dt(iso):
    return datetime.strptime(iso, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=timezone.utc) + timedelta(hours=9)


def is_trading_day_kst(d: datetime) -> bool:
    ds = d.strftime("%Y-%m-%d")
    return d.weekday() < 5 and ds not in KRX_HOLIDAYS


def expected_market_label(now_kst: datetime):
    """실제 현재 시각(KST) 기준 기대 장 상태 (앱 규칙과 동일)."""
    minutes = now_kst.hour * 60 + now_kst.minute
    if is_trading_day_kst(now_kst):
        if 9 * 60 <= minutes < 15 * 60 + 30:
            return "open"
        return "closed"
    return "closed"


def current_market_currency():
    return None


OVERFLOW_JS = """
() => {
  const iw = window.innerWidth;
  const out = [];
  document.querySelectorAll('body *').forEach(el => {
    const cs = getComputedStyle(el);
    if (cs.display === 'none' || cs.visibility === 'hidden') return;
    const r = el.getBoundingClientRect();
    if (r.width === 0 && r.height === 0) return;
    if (r.right > iw + 0.5 || r.left < -0.5) {
      let p = el.parentElement, inScroller = false;
      while (p && p !== document.body) {
        const pcs = getComputedStyle(p);
        if (['auto','scroll','hidden','clip'].includes(pcs.overflowX)) { inScroller = true; break; }
        p = p.parentElement;
      }
      if (!inScroller) out.push({tag: el.tagName, cls: String(el.className).slice(0,60), left: Math.round(r.left), right: Math.round(r.right)});
    }
  });
  return {iw, sw: document.documentElement.scrollWidth, bsw: document.body.scrollWidth, overflow: out.slice(0, 8)};
}
"""

TOUCH_JS = """
() => {
  const bad = [];
  document.querySelectorAll('button, input, select, textarea, [role="tab"]').forEach(el => {
    const cs = getComputedStyle(el);
    if (el.type === 'file' || el.hidden || cs.display === 'none' || cs.visibility === 'hidden') return;
    const r = el.getBoundingClientRect();
    if (r.width === 0 || r.height === 0) return;
    if (r.height < 43.5 || r.width < 43.5) {
      bad.push({tag: el.tagName, id: el.id, cls: String(el.className).slice(0,40), w: Math.round(r.width*10)/10, h: Math.round(r.height*10)/10, txt: (el.textContent || el.getAttribute('aria-label') || '').trim().slice(0,20)});
    }
  });
  return bad;
}
"""

TRUNC_JS = """
() => {
  const out = [];
  const root = document.querySelector('.panel.on');
  if (!root) return out;
  root.querySelectorAll('*').forEach(el => {
    const cs = getComputedStyle(el);
    if (cs.display === 'none' || cs.visibility === 'hidden') return;
    if (el.children.length > 0) return;
    if (el.scrollWidth > el.clientWidth + 1 && ['hidden','clip'].includes(cs.overflowX)) {
      out.push({tag: el.tagName, cls: String(el.className).slice(0,40), txt: (el.textContent||'').trim().slice(0,40), sw: el.scrollWidth, cw: el.clientWidth});
    }
  });
  return out.slice(0, 8);
}
"""

TABS_JS = """
() => Array.from(document.querySelectorAll('.tab')).map(b => {
  const r = b.getBoundingClientRect();
  return {t: b.textContent.trim(), tab: b.getAttribute('data-tab'), top: Math.round(r.top*10)/10, h: Math.round(r.height*10)/10, w: Math.round(r.width*10)/10};
})
"""

CHART_JS = """
() => {
  const card = document.getElementById('chartCard');
  if (!card) return {card: false};
  const svg = card.querySelector('svg.candle-chart');
  const strip = card.querySelector('.ohlcv-strip');
  const legend = card.querySelector('.chart-legend');
  const bodies = card.querySelectorAll('.candle-body').length;
  const vols = card.querySelectorAll('.vol-bar').length;
  const ma5 = card.querySelectorAll('.ma5-line').length;
  const ma20 = card.querySelectorAll('.ma20-line').length;
  const svgRect = svg ? svg.getBoundingClientRect() : null;
  return {
    card: true,
    svg: !!svg,
    candles: svg ? svg.getAttribute('data-candles') : null,
    code: svg ? svg.getAttribute('data-chart-code') : null,
    bodies, vols, ma5, ma20,
    strip: strip ? strip.textContent.replace(/\\s+/g, ' ').trim() : '',
    legend: legend ? legend.textContent.replace(/\\s+/g, ' ').trim() : '',
    w: svgRect ? Math.round(svgRect.width) : 0,
    h: svgRect ? Math.round(svgRect.height) : 0,
    hasVarUp: svg ? svg.outerHTML.includes('var(--up)') : false,
    hasVarDown: svg ? svg.outerHTML.includes('var(--down)') : false,
  };
}
"""

FIXED_CLOCK_JS = """
(fixedIso) => {
  const FIXED = Date.parse(fixedIso);
  const RealDate = Date;
  class FakeDate extends RealDate {
    constructor(...args) {
      if (args.length === 0) super(FIXED);
      else super(...args);
    }
    static now() { return FIXED; }
    static parse(s) { return RealDate.parse(s); }
    static UTC(...a) { return RealDate.UTC(...a); }
  }
  window.Date = FakeDate;
  return FIXED;
}
"""


def new_context(browser, width, height, scheme, timezone_id="Asia/Seoul", dsf=1, service_workers=None, clock_iso=None):
    kw = dict(viewport={"width": width, "height": height}, color_scheme=scheme,
              locale="ko-KR", timezone_id=timezone_id, device_scale_factor=dsf)
    if service_workers is not None:
        kw["service_workers"] = service_workers
    ctx = browser.new_context(**kw)
    if clock_iso:
        ctx.add_init_script(f"({FIXED_CLOCK_JS})({json.dumps(clock_iso)});")
    return ctx


def attach_errors(page, bucket):
    page.on("console", lambda m: bucket.append("console:" + m.text) if m.type == "error" else None)
    page.on("pageerror", lambda e: bucket.append("pageerror:" + str(e)))


def wait_loaded(page):
    page.wait_for_selector("#panel-summary .hero-num", timeout=15000)
    page.wait_for_function(
        "() => { const el = document.querySelector('#panel-candidates .auto-line'); return el && el.textContent && !el.textContent.includes('불러오는 중'); }",
        timeout=10000)
    page.wait_for_timeout(120)


def open_app(page, base, path="/swing-paper/index.html"):
    page.goto(base + path, wait_until="load")
    wait_loaded(page)


def wait_toast(page, text, timeout=5000):
    page.wait_for_function("(t) => { const el = document.getElementById('toast'); return el && el.textContent.includes(t); }", arg=text, timeout=timeout)


def get_state(page):
    return page.evaluate("JSON.parse(localStorage.getItem('swing-paper-v1'))")


def seed_state(page, base, state, path="/swing-paper/index.html"):
    page.goto(base + path, wait_until="load")
    wait_loaded(page)
    page.evaluate("(s) => { localStorage.clear(); localStorage.setItem('swing-paper-v1', JSON.stringify(s)); }", state)
    page.reload(wait_until="load")
    wait_loaded(page)


def go_tab(page, tab):
    page.click(f'[data-act="tab"][data-tab="{tab}"]')
    page.wait_for_timeout(150)


def seeded_state():
    """레이아웃 검증용 시드 — 미확인 자동 체결 알림 1 + 지정가·익일 시초가 예약 각 1 + 보유 1 + 기록 2."""
    return {
        "app": "swing-paper", "schema": 1,
        "createdAt": "2026-12-21T00:00:00.000Z", "createdDate": "2026-12-21",
        "updatedAt": "2026-12-28T03:00:00.000Z",
        "settings": {"capital": 1000000, "feePct": 0.01, "feeMode": "basic", "circuitLimit": 50000, "theme": "system", "ignoreMarketHours": False},
        "watchlist": [
            {"id": "w1", "code": "069500", "name": "KODEX 200", "type": "ETF", "price": 0},
            {"id": "w2", "code": "229200", "name": "KODEX 코스닥150", "type": "ETF", "price": 0},
            {"id": "w3", "code": "360750", "name": "TIGER 미국S&P500", "type": "ETF", "price": 0},
            {"id": "w4", "code": "005930", "name": "삼성전자", "type": "STOCK", "price": 0},
            {"id": "w5", "code": "000660", "name": "SK하이닉스", "type": "STOCK", "price": 0},
        ],
        "hiddenCandidates": [],
        "pendingOrders": [
            {"id": "o1", "code": "069500", "name": "KODEX 200", "type": "ETF", "orderType": "limit", "limitPrice": 75000, "qty": 3,
             "createdAt": "2026-12-28T03:00:00.000Z", "createdDate": "2026-12-28", "sessionDate": "", "memo": ""},
            {"id": "o2", "code": "005930", "name": "삼성전자", "type": "STOCK", "orderType": "next_open", "limitPrice": 179000, "qty": 1,
             "createdAt": "2026-12-28T07:00:00.000Z", "createdDate": "2026-12-28", "sessionDate": "2026-12-29", "memo": ""},
        ],
        "autoEvents": [
            {"id": "e1", "kind": "auto_take", "label": "자동 익절 체결", "code": "229200", "name": "KODEX 코스닥150",
             "price": 12270, "qty": 25, "limitPrice": 0, "netPnl": 12345, "returnPct": 3.2,
             "at": "2026-12-28T03:05:00.000Z", "seen": False, "fillQuoteLabel": "종가 12/24", "tradeId": "t1",
             "message": "KODEX 코스닥150 12,270원 (종가 12/24) · 목표 +5% 도달 → 자동익절 순수익 +12,345원"},
        ],
        "positions": [
            {"id": "p1", "code": "069500", "name": "KODEX 200", "type": "ETF", "entryPrice": 81000, "qty": 3,
             "entryAmount": 243000, "entryFee": 24, "currentPrice": 81000, "priceManual": False,
             "openedAt": "2026-12-24T00:40:00.000Z", "openedDate": "2026-12-24", "memo": "",
             "fillAt": "2026-12-24T00:40:00.000Z", "fillQuoteLabel": "종가 12/24", "fillKind": "market"},
        ],
        "trades": [
            {"id": "t1", "code": "229200", "name": "KODEX 코스닥150", "type": "ETF", "entryPrice": 11650, "exitPrice": 12270,
             "qty": 25, "entryAmount": 291250, "entryFee": 29, "sellAmount": 306750, "sellFee": 31, "sellTax": 0,
             "netPnl": 15440, "returnPct": 5.3, "openedAt": "2026-12-24T00:30:00.000Z", "openedDate": "2026-12-24",
             "closedAt": "2026-12-28T03:05:00.000Z", "closedDate": "2026-12-28", "reason": "auto_take",
             "fillQuoteLabel": "종가 12/24", "filledAt": "2026-12-28T03:05:00.000Z", "memo": "자동 익절"},
            {"id": "t2", "code": "005930", "name": "삼성전자", "type": "STOCK", "entryPrice": 183000, "exitPrice": 179000,
             "qty": 1, "entryAmount": 183000, "entryFee": 18, "sellAmount": 179000, "sellFee": 18, "sellTax": 358,
             "netPnl": -4394, "returnPct": -2.4, "openedAt": "2026-12-23T00:30:00.000Z", "openedDate": "2026-12-23",
             "closedAt": "2026-12-24T03:05:00.000Z", "closedDate": "2026-12-24", "reason": "auto_stop",
             "fillQuoteLabel": "종가 12/24", "filledAt": "2026-12-24T03:05:00.000Z", "memo": "자동 손절"},
        ],
    }


def assert_chart(page, label, code="069500", open_=80000, high=81240, low=79380, vol="1,540만주"):
    c = page.evaluate(CHART_JS)
    check(f"[{label}] 매수 탭 20일 일봉 SVG 차트: 캔들 20개 · MA5 1 · MA20 1 · 거래량 막대 20",
          c.get("card") and c.get("svg") and c.get("candles") == "20" and c.get("code") == code
          and c.get("bodies") == 20 and c.get("vols") == 20 and c.get("ma5") == 1 and c.get("ma20") == 1
          and c.get("hasVarUp") and c.get("hasVarDown") and c.get("w") > 200 and c.get("h") > 80, str(c)[:260])
    strip = c.get("strip", "")
    check(f"[{label}] OHLCV 스트립: 시가 {open_:,} · 고가 {high:,} · 저가 {low:,} · 거래량 {vol}",
          f"시가 {open_:,}" in strip and f"고가 {high:,}" in strip and f"저가 {low:,}" in strip and f"거래량 {vol}" in strip,
          strip[:200])
    legend = c.get("legend", "")
    check(f"[{label}] 차트 범례: 상승·하락·MA5·MA20 값", "상승" in legend and "하락" in legend and "MA5" in legend and "MA20" in legend
          and "원" in legend, legend[:160])
    return c


def run_flow_open(browser, base, fixture, fixture_path, closed_fixture):
    """A) 장중 시뮬레이션(2026-12-28 월 10:30 KST) 핵심 흐름 — 390×844 라이트."""
    write_fixture(fixture_path, fixture)
    ctx = new_context(browser, 390, 844, "light", clock_iso=CLOCK_OPEN)
    page = ctx.new_page()
    errs = []
    attach_errors(page, errs)
    bursts = []
    page.on("request", lambda r: bursts.append(r.url) if "prices.json?t=" in r.url else None)

    open_app(page, base)
    check("[open] APP_VERSION 2.0.2", page.evaluate("window.SwingCalc && window.SwingCalc.APP_VERSION") == "2.0.2")
    check("[open] 헤더 이름 '실전모의투자' · 부제 'SK증권 02 · KRX 실전 규칙 · 모의투자'",
          page.inner_text(".brand h1").strip() == "실전모의투자"
          and page.inner_text(".brand p").strip() == "SK증권 02 · KRX 실전 규칙 · 모의투자",
          page.inner_text(".brand")[:80])
    check("[open] <title> 실전모의투자", page.title() == "실전모의투자", page.title())
    check("[open] 장중 시뮬레이션: 히어로 장 배지 '● 장중' · '정규장 운영 중'",
          page.inner_text("#marketSessionBadge").strip() == "● 장중"
          and page.inner_text("#marketSessionLabel").strip() == "정규장 운영 중",
          page.inner_text("#summaryGateStrip"))
    check("[open] 시세 배지 '장중 10:30' (지연 없음)", page.inner_text("#marketStamp").strip() == "장중 10:30",
          page.inner_text("#marketStamp"))
    check("[open] 빈 계좌 첫 화면: 자동 체결 배너·예약 카드 없음",
          page.locator("#fillAlertBanner").count() == 0 and page.locator("#pendingCard").count() == 0)

    # ── 매수 탭: 게이트 + 주문 방식(시장가/지정가) + 시세 ──
    go_tab(page, "buy")
    check("[open] 매수 탭 장 배지 '● 장중' · '정규장 운영 중' · 09:00~15:30 KST",
          page.inner_text("#buyMarketBadge").strip() == "● 장중"
          and page.inner_text("#buyMarketLabel").strip() == "정규장 운영 중"
          and "09:00~15:30 KST" in page.inner_text("#buyGateStrip"), page.inner_text("#buyGateStrip"))
    check("[open] 주문 방식 토글: 시장가·지정가 2버튼 · 시장가 기본 선택 · 장 마감 안내 없음",
          page.locator('[data-act="order-mode"]').count() == 2
          and page.locator('[data-act="order-mode"][data-mode="market"]').get_attribute("aria-pressed") == "true"
          and page.locator('[data-act="order-mode"][data-mode="limit"]').get_attribute("aria-pressed") == "false"
          and page.locator("#marketOffBtn").count() == 0 and page.locator("#marketGateNote").count() == 0)
    locked_txt = page.inner_text("#buyPrice")
    check("[open] 매수 잠금 가격 '79,630원 · 시장가 체결 · 장중 10:30'",
          "79,630원" in locked_txt and "시장가 체결 · 장중 10:30" in locked_txt, locked_txt)
    check("[open] 매수 시세 스트립: 현재가 79,630원 · '장중 12/28 10:30 기준'",
          "79,630원" in page.inner_text("#buyQuote") and "장중 12/28 10:30 기준" in page.inner_text("#buyQuote"),
          page.inner_text("#buyQuote")[:160])
    check("[open] 매수 프리뷰: 시장가 · 즉시 체결 · 총 필요금액 238,914원",
          "시장가 · 즉시 체결" in page.inner_text("#buyPreview") and "238,914원" in page.inner_text("#buyPreview"),
          page.inner_text("#buyPreview")[:200])
    check("[open] 매수 버튼 '시장가 모의 매수 등록' · 활성",
          page.inner_text("#buySubmit") == "시장가 모의 매수 등록" and not page.is_disabled("#buySubmit"),
          page.inner_text("#buySubmit"))

    # ── 20일 일봉 SVG 차트 + 시/고/저/거래량 ──
    assert_chart(page, "open")

    # 1회 예산(30만 원) 초과 → 체결 차단
    page.fill("#buyQty", "4")
    page.wait_for_timeout(150)
    err_txt = page.inner_text("#buyErr")
    check("[open] 4주(318,520원 > 30만) → 예산 초과 안내 + 버튼 비활성",
          ("1회 예산 300,000원을 넘어 체결할 수 없어요 (+18,520원)" in err_txt) and page.is_disabled("#buySubmit"), err_txt)
    page.fill("#buyQty", "3")
    page.wait_for_timeout(150)
    check("[open] 3주 복귀 → 안내 숨김 + 버튼 활성", page.is_hidden("#buyErr") and not page.is_disabled("#buySubmit"))

    # ── 시장가 매수: 최신 prices.json 재확인 후 체결 ──
    bursts.clear()
    page.click("#buySubmit")
    wait_toast(page, "시장가 매수 체결")
    page.wait_for_timeout(250)
    st = get_state(page)
    pos0 = st["positions"][0] if st.get("positions") else {}
    check("[open] 시장가 매수: 체결 직전 prices.json?t= 재조회", len(bursts) >= 1, str(bursts[:2]))
    check("[open] 시장가 매수 체결: 79,630원 × 3주 · 수수료 24 · fillKind market · '장중 10:30'",
          len(st["positions"]) == 1 and pos0.get("entryPrice") == 79630 and pos0.get("qty") == 3
          and pos0.get("entryFee") == 24 and pos0.get("fillKind") == "market"
          and pos0.get("fillQuoteLabel") == "장중 10:30" and bool(pos0.get("fillAt")),
          json.dumps(pos0, ensure_ascii=False)[:260])
    check("[open] 시장가 매수 토스트 '시장가 매수 체결 · KODEX 200 79,630원 × 3주 (장중 10:30)'",
          "시장가 매수 체결" in page.inner_text("#toast") and "79,630원 × 3주" in page.inner_text("#toast")
          and "장중 10:30" in page.inner_text("#toast"), page.inner_text("#toast"))

    # ── 지정가 모드: ± 1호가 틱(ETF 5원) · 호가 정렬 · 예약 주문 ──
    page.click('[data-act="order-mode"][data-mode="limit"]')
    page.wait_for_timeout(150)
    check("[open] 지정가 모드: #buyLimitPrice · ± 틱 버튼 2개 · 현재가 호가로 프리필 79630",
          page.locator("#buyLimitPrice").count() == 1 and page.locator('[data-act="limit-step"]').count() == 2
          and page.input_value("#buyLimitPrice") == "79630",
          page.input_value("#buyLimitPrice") if page.locator("#buyLimitPrice").count() else "no input")
    hint0 = page.inner_text("#tickHint")
    check("[open] 호가단위 힌트: 'KRX 호가단위 5원 (ETF …)' · 1호가씩 안내",
          "KRX 호가단위 5원" in hint0 and "ETF" in hint0 and "1호가씩" in hint0, hint0)
    page.click('[data-act="limit-step"][data-dir="1"]')
    page.wait_for_timeout(100)
    v_plus = page.input_value("#buyLimitPrice")
    page.click('[data-act="limit-step"][data-dir="-1"]')
    page.click('[data-act="limit-step"][data-dir="-1"]')
    page.wait_for_timeout(100)
    v_minus = page.input_value("#buyLimitPrice")
    check("[open] ETF ± 틱: 79,630 → + 79,635 → − 79,630 → − 79,625",
          v_plus == "79635" and v_minus == "79625", f"{v_plus} / {v_minus}")
    # 호가단위에 맞지 않는 입력은 blur(change) 때 자동 정렬 — KODEX 200은 ETF(5원 호가) → 70,123 → 70,125
    page.fill("#buyLimitPrice", "70123")
    page.locator("#buyLimitPrice").blur()
    page.wait_for_timeout(200)
    check("[open] ETF 호가 정렬: 70,123 → 5원 호가 70,125원 · 토스트 'KRX 호가단위로 70,125원에 맞췄어요'",
          page.input_value("#buyLimitPrice") == "70125" and "KRX 호가단위로 70,125원에 맞췄어요" in page.inner_text("#toast"),
          page.input_value("#buyLimitPrice") + " / " + page.inner_text("#toast"))
    check("[open] ETF 호가 힌트 계속 'KRX 호가단위 5원'", "KRX 호가단위 5원" in page.inner_text("#tickHint"),
          page.inner_text("#tickHint"))

    # 개별주(삼성전자 179,000원) = 100원 호가 · 호가 정렬 179,123 → 179,100 확인
    page.select_option("#buyStock", "w4")
    page.wait_for_timeout(200)
    hint_stock = page.inner_text("#tickHint")
    page.click('[data-act="limit-step"][data-dir="1"]')
    page.wait_for_timeout(100)
    v_stock = page.input_value("#buyLimitPrice")
    page.click('[data-act="limit-step"][data-dir="-1"]')
    page.click('[data-act="limit-step"][data-dir="-1"]')
    page.wait_for_timeout(100)
    v_stock2 = page.input_value("#buyLimitPrice")
    page.fill("#buyLimitPrice", "179123")
    page.locator("#buyLimitPrice").blur()
    page.wait_for_timeout(200)
    v_stock3 = page.input_value("#buyLimitPrice")
    check("[open] 개별주 삼성전자 179,000원: 호가단위 100원 · + 179,100 → − 179,000 → − 178,900 · 179,123 → 179,100",
          "KRX 호가단위 100원" in hint_stock and v_stock == "179100" and v_stock2 == "178900" and v_stock3 == "179100",
          f"{hint_stock} / {v_stock} / {v_stock2} / {v_stock3}")
    page.select_option("#buyStock", "w1")
    page.wait_for_timeout(200)

    # KODEX 200 지정가 70,000원 × 3주 예약
    page.fill("#buyLimitPrice", "70000")
    page.fill("#buyQty", "3")
    page.wait_for_timeout(150)
    prev_txt = page.inner_text("#buyPreview")
    check("[open] 지정가 프리뷰: '지정가 · 도달 시 체결' · 12.1% 낮아요 · 예약 필요금액 210,021원",
          "지정가 · 도달 시 체결" in prev_txt and "12.1% 낮아요" in prev_txt and "210,021원" in prev_txt, prev_txt[:260])
    check("[open] 지정가 버튼 '지정가 예약 주문'", page.inner_text("#buySubmit") == "지정가 예약 주문", page.inner_text("#buySubmit"))
    page.click("#buySubmit")
    wait_toast(page, "지정가 예약 주문")
    page.wait_for_timeout(200)
    st = get_state(page)
    po = st["pendingOrders"][0] if st.get("pendingOrders") else {}
    check("[open] 지정가 예약 접수: pendingOrders 1건 · orderType limit · 70,000원 × 3주",
          len(st["pendingOrders"]) == 1 and po.get("orderType") == "limit" and po.get("limitPrice") == 70000
          and po.get("qty") == 3 and len(st["positions"]) == 1,
          json.dumps(po, ensure_ascii=False)[:220])

    go_tab(page, "summary")
    pend_txt = page.inner_text("#pendingCard") if page.locator("#pendingCard").count() else ""
    check("[open] 요약 예약 카드: '지정가' 태그 · 70,000원 × 3주 · 예약 210,021원 · 취소 버튼",
          "지정가" in pend_txt and "70,000원" in pend_txt and "× 3주" in pend_txt and "210,021원" in pend_txt
          and page.locator('[data-act="pending-cancel"]').count() == 1, pend_txt[:260])
    page.click('[data-act="pending-cancel"]')
    wait_toast(page, "지정가 주문을 취소했어요")
    page.wait_for_timeout(150)
    st = get_state(page)
    check("[open] 예약 취소 → pendingOrders 0 · 카드 사라짐 · 토스트 되돌리기",
          len(st["pendingOrders"]) == 0 and page.locator("#pendingCard").count() == 0
          and page.locator('[data-act="toast-undo"]').count() == 1, str(st["pendingOrders"]))
    page.click('[data-act="toast-undo"]')
    page.wait_for_timeout(200)
    st = get_state(page)
    check("[open] 되돌리기 → pendingOrders 복구 · 카드 재표시",
          len(st["pendingOrders"]) == 1 and page.locator("#pendingCard").count() == 1)

    # ── 자동 손절: 79,630원(ETF) 보유 → 76,500원(≤ 손절가 77,240원 = -3% · ETF 5원 호가) ──
    set_price(fixture, "069500", 76500)
    write_fixture(fixture_path, fixture)
    page.click('[data-act="refresh-prices"]')
    wait_toast(page, "자동 손절 체결")
    page.wait_for_timeout(300)
    st = get_state(page)
    check("[open] 자동 손절 체결: 보유에서 제거 · 거래 1건(auto_stop) · 지정가 예약은 유지(76,500 > 70,000)",
          len(st["positions"]) == 0 and len(st["trades"]) == 1 and len(st["pendingOrders"]) == 1)
    t_stop = st["trades"][0] if st.get("trades") else {}
    check("[open] 자동 손절 손익: 76,500원 청산 · 수수료 23 · 거래세 0(ETF) · 순수익 -9,437원 · '장중 10:30'",
          t_stop.get("reason") == "auto_stop" and t_stop.get("exitPrice") == 76500 and t_stop.get("sellFee") == 23
          and t_stop.get("sellTax") == 0 and t_stop.get("netPnl") == -9437 and t_stop.get("fillQuoteLabel") == "장중 10:30"
          and bool(t_stop.get("closedDate")), json.dumps(t_stop, ensure_ascii=False)[:320])
    check("[open] 자동 손절 사유에 호가 정렬된 손절가 77,240원 명시",
          "손절가 77,240원" in (t_stop.get("memo") or ""), t_stop.get("memo"))
    ev = st["autoEvents"][0] if st.get("autoEvents") else {}
    check("[open] autoEvents: 자동손절 알림(미확인) · 가격 76,500 · 순수익 -9,437",
          ev.get("kind") == "auto_stop" and ev.get("seen") is False and ev.get("price") == 76500
          and ev.get("netPnl") == -9437 and ev.get("label") == "자동 손절 체결",
          json.dumps(ev, ensure_ascii=False)[:260])
    ban = page.inner_text("#fillAlertBanner") if page.locator("#fillAlertBanner").count() else ""
    check("[open] 상단 자동 체결 알림 배너: '자동 손절 체결' · 손절 -3% · 확인 버튼",
          "자동 손절 체결" in ban and "손절 -3%" in ban and page.locator('[data-act="auto-dismiss"]').count() == 1, ban[:260])
    page.click('[data-act="auto-dismiss"]')
    wait_toast(page, "체결 알림을 닫았어요")
    page.wait_for_timeout(150)

    # ── 지정가 체결: 현재가 69,500원 ≤ 지정가 70,000원 → 현재가로 체결 ──
    set_price(fixture, "069500", 69500)
    write_fixture(fixture_path, fixture)
    page.click('[data-act="refresh-prices"]')
    wait_toast(page, "지정가 체결")
    page.wait_for_timeout(300)
    st = get_state(page)
    pos = st["positions"][0] if st.get("positions") else {}
    ev = st["autoEvents"][0] if st.get("autoEvents") else {}
    check("[open] 지정가 체결: 현재가 69,500원으로 체결 · 3주 · 수수료 21 · fillKind limit · '장중 10:30'",
          len(st["pendingOrders"]) == 0 and len(st["positions"]) == 1 and pos.get("entryPrice") == 69500
          and pos.get("qty") == 3 and pos.get("entryFee") == 21 and pos.get("fillKind") == "limit"
          and pos.get("fillQuoteLabel") == "장중 10:30", json.dumps(pos, ensure_ascii=False)[:280])
    check("[open] limit_fill 알림(미확인) · label '지정가 체결' · 70,000원 이하 → 69,500원",
          ev.get("kind") == "limit_fill" and ev.get("seen") is False and ev.get("price") == 69500
          and ev.get("label") == "지정가 체결" and ev.get("limitPrice") == 70000, json.dumps(ev, ensure_ascii=False)[:260])
    page.click('[data-act="auto-dismiss"]')
    page.wait_for_timeout(200)

    # ── 자동 익절: 69,500원 보유 → 73,000원(≥ 목표 69,500×1.05=72,975 → 100원 호가 73,000원) ──
    set_price(fixture, "069500", 73000)
    write_fixture(fixture_path, fixture)
    page.click('[data-act="refresh-prices"]')
    wait_toast(page, "자동 익절 체결")
    page.wait_for_timeout(300)
    st = get_state(page)
    t_take = st["trades"][0] if st.get("trades") else {}
    check("[open] 자동 익절 체결: 73,000원 청산 · 수수료 22 · 순수익 +10,457원 · reason auto_take",
          len(st["positions"]) == 0 and len(st["trades"]) == 2 and t_take.get("reason") == "auto_take"
          and t_take.get("exitPrice") == 73000 and t_take.get("sellFee") == 22 and t_take.get("sellTax") == 0
          and t_take.get("netPnl") == 10457 and t_take.get("fillQuoteLabel") == "장중 10:30",
          json.dumps(t_take, ensure_ascii=False)[:320])
    ev = st["autoEvents"][0] if st.get("autoEvents") else {}
    check("[open] autoEvents: 자동익절 알림 · 목표 +5% · 순수익 +10,457",
          ev.get("kind") == "auto_take" and ev.get("price") == 73000 and ev.get("netPnl") == 10457
          and "목표 +5%" in (ev.get("message") or ""), json.dumps(ev, ensure_ascii=False)[:260])
    page.click('[data-act="auto-dismiss"]')
    page.wait_for_timeout(200)

    # ── 일지: 자동손절/자동익절 태그 + 복기 시트 ──
    go_tab(page, "journal")
    cards = page.locator(".trade")
    c0 = cards.nth(0).inner_text() if cards.count() >= 1 else ""
    c1 = cards.nth(1).inner_text() if cards.count() >= 2 else ""
    check("[open] 일지 거래 카드 2장: 자동익절·자동손절 태그 · 체결 시세 기준 '장중 10:30'",
          cards.count() == 2 and "자동익절" in c0 and "자동손절" in c1
          and "체결 시세 기준 · 장중 10:30" in c0 and "체결 시세 기준 · 장중 10:30" in c1, (c0 + " || " + c1)[:320])
    cards.nth(0).click()
    page.wait_for_timeout(200)
    sheet_txt = page.inner_text("#sheetBody")
    check("[open] 거래 복기 시트: 사유 자동익절 · 체결 시세 기준 장중 10:30 · 매도(시장가)",
          "자동익절" in sheet_txt and "장중 10:30" in sheet_txt and "매도(시장가)" in sheet_txt, sheet_txt[:240])
    page.click('[data-act="sheet-close"]')
    page.wait_for_timeout(150)

    # ── 수동 시장가 매수 → 매도 시트(장중 허용) → 최신 시세 재확인 후 체결 ──
    set_price(fixture, "069500", 80000)
    write_fixture(fixture_path, fixture)
    go_tab(page, "summary")
    page.click('[data-act="refresh-prices"]')
    wait_toast(page, "시세 새로고침 완료 · 장중 10:30")
    page.wait_for_timeout(200)
    go_tab(page, "buy")
    page.click('[data-act="order-mode"][data-mode="market"]')
    page.wait_for_timeout(150)
    check("[open] 시세 갱신 후 매수 시장가 고정 80,000원 · 수량 3주",
          "80,000원" in page.inner_text("#buyPrice") and page.input_value("#buyQty") == "3",
          page.inner_text("#buyPrice") + " / " + page.input_value("#buyQty"))
    bursts.clear()
    page.click("#buySubmit")
    wait_toast(page, "시장가 매수 체결")
    page.wait_for_timeout(250)
    st = get_state(page)
    pos = st["positions"][0] if st.get("positions") else {}
    check("[open] 2차 시장가 매수: 80,000원 × 3주 · 수수료 24 · fillKind market · 재확인 요청 ≥1",
          pos.get("entryPrice") == 80000 and pos.get("entryFee") == 24 and pos.get("fillKind") == "market" and len(bursts) >= 1,
          json.dumps(pos, ensure_ascii=False)[:220])
    go_tab(page, "summary")
    page.click('.hold-card [data-act="sell-open"]')
    page.wait_for_timeout(200)
    sell_body = page.inner_text("#sheetBody")
    check("[open] 매도 시트(장중): 시장가 고정 80,000원 · '시장가 체결 · 장중 10:30' · 장 마감 안내 없음",
          page.inner_text("#sheetTitle") == "시장가 매도" and "80,000원" in page.inner_text("#sellPrice")
          and "시장가 체결 · 장중 10:30" in page.inner_text("#sellPrice") and page.locator("#sellGateNote").count() == 0
          and not page.is_disabled("#sellSubmit") and "-48원" in page.inner_text("#sellPreview"),
          sell_body[:260] + " | " + page.inner_text("#sellPreview"))
    set_price(fixture, "069500", 80500)
    write_fixture(fixture_path, fixture)
    bursts.clear()
    page.click("#sellSubmit")
    wait_toast(page, "시장가 매도 체결")
    page.wait_for_timeout(300)
    st = get_state(page)
    t_manual = st["trades"][0] if st.get("trades") else {}
    check("[open] 매도 체결: 최신 시세 재확인 후 80,500원 · 수수료 24 · 순수익 +1,452원 · reason manual",
          len(bursts) >= 1 and len(st["positions"]) == 0 and len(st["trades"]) == 3
          and t_manual.get("reason") == "manual" and t_manual.get("exitPrice") == 80500
          and t_manual.get("sellFee") == 24 and t_manual.get("sellTax") == 0 and t_manual.get("netPnl") == 1452
          and t_manual.get("fillQuoteLabel") == "장중 10:30",
          json.dumps(t_manual, ensure_ascii=False)[:320])

    # ── 설정: v2.0.0 · KRX 장 운영 카드 · 연습 테스트 모드 토글(기본 OFF) · 안내 ──
    go_tab(page, "settings")
    stxt = page.inner_text("#panel-settings")
    check("[open] 설정: v2.0.2 · KRX 장 운영 · 호가단위 카드 · 정규장 09:00~15:30 · 지금 상태 '● 장중'",
          "v2.0.2" in stxt and "KRX 장 운영 · 호가단위" in stxt and "평일 09:00 ~ 15:30 KST" in stxt
          and "● 장중 · 정규장 운영 중" in stxt and "개별주 7단계 · ETF 2단계" in stxt,
          page.inner_text("#marketRuleCard")[:300])
    check("[open] 설정: '장 시간 무시 (연습 테스트 모드)' 토글 기본 OFF (aria-checked=false)",
          page.locator("#setIgnoreMarketHours").count() == 1
          and page.locator("#setIgnoreMarketHours").get_attribute("aria-checked") == "false")
    check("[open] 설정 안내: 실전 규칙(정규장·익일 시초가·호가·지연) 문구",
          "정규장(평일 09:00~15:30 KST · 주말·휴장일 제외)에만 가능" in stxt and "익일 시초가 예약" in stxt
          and "(N분 지연)" in stxt and "호가단위" in stxt, stxt[-400:])

    # ── 백업 export ──
    with page.expect_download() as dl_info:
        page.click('[data-act="export"]')
    dl = dl_info.value
    tmpfile = pathlib.Path(tempfile.mkdtemp(prefix="swing-export-")) / "backup.json"
    dl.save_as(str(tmpfile))
    backup = json.loads(tmpfile.read_text(encoding="utf-8"))
    bdata = backup.get("data", {})
    check("[open] 백업 JSON export: ignoreMarketHours·pendingOrders·autoEvents·fillKind·trade reason 보존",
          backup.get("app") == "swing-paper" and bdata.get("settings", {}).get("ignoreMarketHours") is False
          and isinstance(bdata.get("pendingOrders"), list) and isinstance(bdata.get("autoEvents"), list)
          and len(bdata.get("autoEvents", [])) >= 3 and bdata.get("trades", [{}])[0].get("reason") == "manual",
          str(list(bdata.keys()))[:220])

    check("[open] 콘솔·페이지 오류 0 (장중 핵심 흐름 전체)", len(errs) == 0, str(errs[:3]))
    ctx.close()


def run_flow_closed(browser, base, closed_fixture, fixture_path):
    """A2) 장 마감 시뮬레이션(2026-12-28 월 16:10 KST · CLOSE 픽스처) — 390×844 라이트."""
    write_fixture(fixture_path, closed_fixture)
    ctx = new_context(browser, 390, 844, "light", clock_iso=CLOCK_CLOSED)
    page = ctx.new_page()
    errs = []
    attach_errors(page, errs)
    open_app(page, base)

    check("[closed] 히어로 장 배지 '장 마감' · 라벨 '장 마감' · 다음 정규장 12/29(화) 09:00",
          page.inner_text("#marketSessionBadge").strip() == "장 마감"
          and page.inner_text("#marketSessionLabel").strip() == "장 마감"
          and "다음 정규장 12/29(화) 09:00" in page.inner_text("#summaryGateStrip"),
          page.inner_text("#summaryGateStrip"))
    check("[closed] 시세 배지 '종가 12/28'", page.inner_text("#marketStamp").strip() == "종가 12/28",
          page.inner_text("#marketStamp"))

    go_tab(page, "buy")
    check("[closed] 매수 탭 장 배지 '장 마감' · 다음 정규장 12/29(화) 09:00",
          page.inner_text("#buyMarketBadge").strip() == "장 마감"
          and "다음 정규장 12/29(화) 09:00" in page.inner_text("#buyGateStrip"), page.inner_text("#buyGateStrip"))
    off = page.locator("#marketOffBtn")
    check("[closed] 시장가 즉시 체결 비활성 버튼: disabled · '장 마감으로 비활성화'",
          off.count() == 1 and off.is_disabled() and "장 마감으로 비활성화" in off.inner_text()
          and page.locator('[data-act="order-mode"][data-mode="market"]').count() == 0, off.inner_text() if off.count() else "none")
    check("[closed] 장 마감 안내: '정규장(09:00~15:30)이 끝나서 지금은 예약 주문만 가능해요'",
          page.inner_text("#marketGateNote").strip() == "정규장(09:00~15:30)이 끝나서 지금은 예약 주문만 가능해요",
          page.inner_text("#marketGateNote"))
    check("[closed] 주문 모드: 익일 시초가 예약 + 지정가 예약 (2버튼) · 익일 시초가 기본 선택",
          page.locator('[data-act="order-mode"]').count() == 2
          and page.locator('[data-act="order-mode"][data-mode="next_open"]').get_attribute("aria-pressed") == "true"
          and page.locator('[data-act="order-mode"][data-mode="limit"]').get_attribute("aria-pressed") == "false",
          str(page.locator('[data-act="order-mode"]').count()))
    locked_txt = page.inner_text("#buyPrice")
    check("[closed] 익일 시초가 잠금 카드: '79,630원 · 기준 시세 · 종가 12/28' · 다음 정규장 12/29(화) 09:00 시초가",
          "79,630원" in locked_txt and "기준 시세 · 종가 12/28" in locked_txt
          and "12/29(화) 09:00" in page.inner_text("#buyCard"), locked_txt)
    pv = page.inner_text("#buyPreview")
    check("[closed] 익일 시초가 프리뷰: '익일 시초가 예약' · '정규장 12/29(화) 09:00 시초가' · 238,914원",
          "익일 시초가 예약" in pv and "정규장 12/29(화) 09:00 시초가" in pv and "238,914원" in pv, pv[:260])
    check("[closed] 매수 버튼 '익일 시초가 예약 주문' · 활성",
          page.inner_text("#buySubmit") == "익일 시초가 예약 주문" and not page.is_disabled("#buySubmit"),
          page.inner_text("#buySubmit"))
    assert_chart(page, "closed")

    # 익일 시초가 예약 접수
    page.click("#buySubmit")
    wait_toast(page, "익일 시초가 예약 주문")
    page.wait_for_timeout(200)
    st = get_state(page)
    po = st["pendingOrders"][0] if st.get("pendingOrders") else {}
    check("[closed] 익일 시초가 예약 접수: orderType next_open · sessionDate 2026-12-29 · 기준 시세 79,630원 × 3주",
          len(st["pendingOrders"]) == 1 and po.get("orderType") == "next_open" and po.get("sessionDate") == "2026-12-29"
          and po.get("limitPrice") == 79630 and po.get("qty") == 3 and po.get("createdDate") == "2026-12-28",
          json.dumps(po, ensure_ascii=False)[:240])
    go_tab(page, "summary")
    pend_txt = page.inner_text("#pendingCard") if page.locator("#pendingCard").count() else ""
    check("[closed] 요약 예약 카드: '익일 시초가' 태그 · 기준 시세 79,630원 · 정규장 12/29(화) 09:00 시초가로 체결",
          "익일 시초가" in pend_txt and "기준 시세 79,630원" in pend_txt
          and "정규장 12/29(화) 09:00 시초가로 체결" in pend_txt, pend_txt[:260])

    # 지정가 예약도 함께 접수 (장 마감에도 가능)
    go_tab(page, "buy")
    page.click('[data-act="order-mode"][data-mode="limit"]')
    page.wait_for_timeout(150)
    hint = page.inner_text("#tickHint")
    page.click('[data-act="limit-step"][data-dir="-1"]')
    page.wait_for_timeout(100)
    tick_val = page.input_value("#buyLimitPrice")
    page.fill("#buyLimitPrice", "70000")
    page.fill("#buyQty", "3")
    page.wait_for_timeout(150)
    check("[closed] 지정가 예약: 호가 힌트 'KRX 호가단위 5원' · − 틱 79,630→79,625 · 버튼 '지정가 예약 주문'",
          "KRX 호가단위 5원" in hint and tick_val == "79625" and page.inner_text("#buySubmit") == "지정가 예약 주문",
          f"{hint} / {tick_val} / {page.inner_text('#buySubmit')}")
    page.click("#buySubmit")
    wait_toast(page, "지정가 예약 주문")
    page.wait_for_timeout(200)
    st = get_state(page)
    check("[closed] 예약 2건: 익일 시초가 + 지정가(70,000원 × 3주) · 지정가는 orderType limit",
          len(st["pendingOrders"]) == 2 and st["pendingOrders"][1].get("orderType") == "limit"
          and st["pendingOrders"][1].get("limitPrice") == 70000,
          json.dumps(st["pendingOrders"], ensure_ascii=False)[:260])
    state_for_nextday = st

    # ── 연습 테스트 모드(장 시간 무시) 토글 ON → 장 마감에도 시장가 매수 가능 ──
    go_tab(page, "settings")
    tog = page.locator("#setIgnoreMarketHours")
    check("[closed] 설정 토글 기본 OFF", tog.get_attribute("aria-checked") == "false")
    tog.click()
    page.wait_for_timeout(250)
    st = get_state(page)
    check("[closed] 연습 테스트 모드 ON: settings.ignoreMarketHours=true · aria-checked=true · 토스트",
          st["settings"].get("ignoreMarketHours") is True
          and page.locator("#setIgnoreMarketHours").get_attribute("aria-checked") == "true"
          and "연습 테스트 모드 ON" in page.inner_text("#toast"), page.inner_text("#toast"))
    check("[closed] 설정 '지금 상태' = '연습 모드 · 장 시간 무시 (장 마감)'",
          "연습 모드 · 장 시간 무시" in page.inner_text("#settingsMarketState"), page.inner_text("#settingsMarketState"))
    go_tab(page, "buy")
    check("[closed] 연습 모드 매수 탭: 배지 '연습 모드' · 시장가 버튼 다시 활성(3버튼)",
          page.inner_text("#buyMarketBadge").strip() == "연습 모드"
          and page.locator('[data-act="order-mode"][data-mode="market"]').count() == 1
          and page.locator('[data-act="order-mode"]').count() == 3
          and "연습 테스트 모드가 켜져 있어" in page.inner_text("#marketGateNote"),
          page.inner_text("#buyGateStrip"))
    page.click('[data-act="order-mode"][data-mode="market"]')
    page.wait_for_timeout(150)
    check("[closed] 연습 모드 시장가: 버튼 '시장가 모의 매수 등록' 활성 · 시장가 고정 카드",
          page.inner_text("#buySubmit") == "시장가 모의 매수 등록" and not page.is_disabled("#buySubmit")
          and "시장가 체결 · 종가 12/28" in page.inner_text("#buyPrice"), page.inner_text("#buyPrice"))
    page.click("#buySubmit")
    wait_toast(page, "시장가 매수 체결")
    page.wait_for_timeout(250)
    st2 = get_state(page)
    pos = st2["positions"][0] if st2.get("positions") else {}
    check("[closed] 연습 모드 시장가 매수 체결(종가 12/28): 79,630원 × 3주 · fillKind market",
          pos.get("entryPrice") == 79630 and pos.get("qty") == 3 and pos.get("fillKind") == "market"
          and pos.get("fillQuoteLabel") == "종가 12/28", json.dumps(pos, ensure_ascii=False)[:240])

    check("[closed] 콘솔·페이지 오류 0 (장 마감 흐름)", len(errs) == 0, str(errs[:3]))
    ctx.close()
    return state_for_nextday


def run_sell_gate_closed(browser, base, closed_fixture, fixture_path):
    """A2-b) 장 마감 + 보유 포지션 시드: 매도 시트의 시장가 매도 차단."""
    write_fixture(fixture_path, closed_fixture)
    ctx = new_context(browser, 390, 844, "light", clock_iso=CLOSED_CLOCK_FOR_SELL)
    page = ctx.new_page()
    errs = []
    attach_errors(page, errs)
    seed_state(page, base, seeded_state())
    page.click('.hold-card [data-act="sell-open"]')
    page.wait_for_timeout(200)
    body = page.inner_text("#sheetBody")
    sub = page.locator("#sellSubmit")
    check("[closed] 매도 시트: 장 마감 안내 표시 · '매도 체결' 버튼 비활성('장 마감 — 시장가 매도 불가')",
          page.locator("#sellGateNote").count() == 1
          and "정규장(09:00~15:30)이 끝나서 지금은 예약 주문만 가능해요" in page.inner_text("#sellGateNote")
          and sub.is_disabled() and "장 마감 — 시장가 매도 불가" in sub.inner_text(), body[:260])
    check("[closed] 매도 시트: 보유 평단·손절/목표 호가 정렬값 표시 (81,000원 ETF → 손절 78,570 · +5% 85,050)",
          "손절 -3% 78,570원" in body and "85,050" in body, body[:300])
    check("[closed] 콘솔·페이지 오류 0 (매도 게이트)", len(errs) == 0, str(errs[:3]))
    ctx.close()


CLOSED_CLOCK_FOR_SELL = CLOCK_CLOSED


def run_nextday(browser, base, nextday_fixture, fixture_path, state_for_nextday):
    """A3) 다음 정규장(12/29 09:10 KST) — 익일 시초가 예약이 12/29 시초가 80,500원에 체결."""
    write_fixture(fixture_path, nextday_fixture)
    ctx = new_context(browser, 390, 844, "light", clock_iso=CLOCK_NEXTDAY)
    page = ctx.new_page()
    errs = []
    attach_errors(page, errs)
    seed_state(page, base, state_for_nextday)
    page.wait_for_timeout(400)
    st = get_state(page)
    pos = st["positions"][0] if st.get("positions") else {}
    check("[nextday] 익일 시초가 예약 체결: 12/29 시초가 80,500원 × 3주 · fillKind next_open · 수수료 24",
          len(st["positions"]) == 1 and pos.get("entryPrice") == 80500 and pos.get("qty") == 3
          and pos.get("entryFee") == 24 and pos.get("fillKind") == "next_open"
          and pos.get("fillQuoteLabel") == "장중 09:05" and pos.get("openedDate") == "2026-12-29",
          json.dumps(pos, ensure_ascii=False)[:260])
    ev = st["autoEvents"][0] if st.get("autoEvents") else {}
    check("[nextday] open_fill 알림: '익일 시초가 체결' · 80,500원 · 메시지 '익일 시초가 80,500원에 체결'",
          ev.get("kind") == "open_fill" and ev.get("label") == "익일 시초가 체결" and ev.get("price") == 80500
          and "익일 시초가 80,500원에 체결" in (ev.get("message") or ""), json.dumps(ev, ensure_ascii=False)[:260])
    check("[nextday] 지정가 예약(70,000원)은 유지: 80,800 > 70,000",
          len(st["pendingOrders"]) == 1 and st["pendingOrders"][0].get("orderType") == "limit"
          and st["pendingOrders"][0].get("limitPrice") == 70000, str(st.get("pendingOrders"))[:200])
    ban = page.inner_text("#fillAlertBanner") if page.locator("#fillAlertBanner").count() else ""
    check("[nextday] 상단 알림 배너: '익일 시초가 체결' 표시", "익일 시초가 체결" in ban, ban[:240])
    check("[nextday] 장중 전환: 히어로 '● 장중' · '정규장 운영 중' · 시세 배지 '장중 09:05'",
          page.inner_text("#marketSessionBadge").strip() == "● 장중"
          and page.inner_text("#marketSessionLabel").strip() == "정규장 운영 중"
          and page.inner_text("#marketStamp").strip() == "장중 09:05",
          page.inner_text("#summaryGateStrip") + " / " + page.inner_text("#marketStamp"))
    go_tab(page, "summary")
    hold_txt = page.inner_text(".hold-card") if page.locator(".hold-card").count() else ""
    check("[nextday] 요약 보유 카드: '익일 시초가 체결' 스탬프 · 평균매수가 80,500원",
          "익일 시초가 체결" in hold_txt and "80,500원" in hold_txt, hold_txt[:260])
    check("[nextday] 콘솔·페이지 오류 0", len(errs) == 0, str(errs[:3]))
    ctx.close()


def run_network_failure(browser, base, open_fixture, fixture_path):
    """A4) prices.json 재확인 실패 시 체결 차단 (장중 시뮬레이션 · 별도 컨텍스트)."""
    write_fixture(fixture_path, open_fixture)
    ctx = new_context(browser, 390, 844, "light", service_workers="block", clock_iso=CLOCK_OPEN)
    page = ctx.new_page()
    errs = []
    attach_errors(page, errs)
    open_app(page, base)
    go_tab(page, "buy")
    pattern = re.compile(r".*/swing-paper/prices\.json\?t=\d+")
    page.route(pattern, lambda route: route.abort())
    page.click("#buySubmit")
    wait_toast(page, "최신 시세를 확인하지 못해 체결하지 않았어요")
    page.wait_for_timeout(300)
    st = get_state(page)
    check("[netfail] prices.json?t= 실패 → 체결 차단(positions 0) · 버튼 복구",
          len(st["positions"]) == 0 and not page.is_disabled("#buySubmit")
          and page.inner_text("#buySubmit") == "시장가 모의 매수 등록",
          json.dumps(st["positions"], ensure_ascii=False)[:120] + " / " + page.inner_text("#buySubmit"))
    page.unroute(pattern)
    ctx.close()


def run_layout(browser, base, fixture_path, open_fixture, closed_fixture, shots_dir):
    """B) 360·390·1280 × 라이트/다크 × (장중 / 장 마감) 레이아웃·넘침·터치·잘림·차트·콘솔."""
    seed = seeded_state()
    states = [("open", CLOCK_OPEN, open_fixture), ("closed", CLOCK_CLOSED, closed_fixture)]
    for state_name, clock, fixture in states:
        write_fixture(fixture_path, fixture)
        for (w, h) in [(360, 800), (390, 844), (1280, 800)]:
            for scheme in ["light", "dark"]:
                ctx = new_context(browser, w, h, scheme, clock_iso=clock)
                page = ctx.new_page()
                errs = []
                attach_errors(page, errs)
                seed_state(page, base, seed)
                tag = f"{state_name} {w}x{h} {scheme}"
                check(f"[{tag}] 테마 {scheme} 반영", page.evaluate("document.documentElement.dataset.theme") == scheme)
                check(f"[{tag}] 시드 유지: 자동 체결 알림 배너·예약 카드(2건)·보유 1종목",
                      page.locator("#fillAlertBanner").count() == 1 and page.locator("#pendingCard").count() == 1
                      and page.locator(".hold-card").count() == 1,
                      f"{page.locator('#fillAlertBanner').count()}/{page.locator('#pendingCard').count()}/{page.locator('.hold-card').count()}")
                if state_name == "open":
                    want_badge, want_label = "● 장중", "정규장 운영 중"
                else:
                    want_badge, want_label = "장 마감", "장 마감"
                check(f"[{tag}] 히어로 장 배지 '{want_badge}' · '{want_label}'",
                      page.inner_text("#marketSessionBadge").strip() == want_badge
                      and page.inner_text("#marketSessionLabel").strip() == want_label,
                      page.inner_text("#summaryGateStrip"))
                for tab in TAB_ORDER:
                    go_tab(page, tab)
                    ov = page.evaluate(OVERFLOW_JS)
                    check(f"[{tag}] {tab} 가로 넘침 0", ov["sw"] <= ov["iw"] and ov["bsw"] <= ov["iw"] and not ov["overflow"], str(ov)[:240])
                    bad = page.evaluate(TOUCH_JS)
                    check(f"[{tag}] {tab} 터치 타겟 ≥44px", len(bad) == 0, str(bad)[:240])
                    trunc = page.evaluate(TRUNC_JS)
                    check(f"[{tag}] {tab} 글자 잘림(…) 0", len(trunc) == 0, str(trunc)[:240])
                tabs = page.evaluate(TABS_JS)
                check(f"[{tag}] 탭바 5개 1줄 (요약·매수·후보·일지·설정)",
                      len(tabs) == 5 and [t["tab"] for t in tabs] == TAB_ORDER and [t["t"] for t in tabs] == TAB_LABELS
                      and len({t["top"] for t in tabs}) == 1 and all(abs(t["h"] - 56) < 0.6 for t in tabs)
                      and all(t["w"] >= 43.5 for t in tabs), str(tabs))
                # 매수 탭: 차트·게이트·주문 방식
                go_tab(page, "buy")
                c = page.evaluate(CHART_JS)
                check(f"[{tag}] 매수 탭 일봉 SVG 차트: 캔들 20 · MA5/MA20 · 거래량 20 · OHLCV 스트립",
                      c.get("svg") and c.get("candles") == "20" and c.get("bodies") == 20 and c.get("vols") == 20
                      and c.get("ma5") == 1 and c.get("ma20") == 1 and "시가" in c.get("strip", "")
                      and "거래량" in c.get("strip", "") and c.get("w") > 200, str(c)[:200])
                if state_name == "open":
                    check(f"[{tag}] 매수 탭(장중): '● 장중' · 시장가·지정가 2버튼 · 시장가 기본",
                          page.inner_text("#buyMarketBadge").strip() == "● 장중"
                          and page.locator('[data-act="order-mode"]').count() == 2
                          and page.locator('[data-act="order-mode"][data-mode="market"]').get_attribute("aria-pressed") == "true")
                else:
                    check(f"[{tag}] 매수 탭(장 마감): '장 마감' · 시장가 비활성 · 익일 시초가 예약 기본 · 안내",
                          page.inner_text("#buyMarketBadge").strip() == "장 마감"
                          and page.locator("#marketOffBtn").is_disabled()
                          and page.locator('[data-act="order-mode"]').count() == 2
                          and page.locator('[data-act="order-mode"][data-mode="next_open"]').get_attribute("aria-pressed") == "true"
                          and "정규장(09:00~15:30)이 끝나서 지금은 예약 주문만 가능해요" in page.inner_text("#marketGateNote"))
                if w == 390 and scheme == "light":
                    page.screenshot(path=str(shots_dir / f"verify-swing-paper-v200-local-buy-{state_name}.png"), full_page=True)
                    go_tab(page, "summary")
                    page.screenshot(path=str(shots_dir / f"verify-swing-paper-v200-local-summary-{state_name}.png"))
                    go_tab(page, "buy")
                # 종목 상세 시트(차트 버튼 → 일봉 시트)
                go_tab(page, "candidates")
                page.click('[data-act="cand-seg"][data-seg="mine"]')
                page.wait_for_timeout(120)
                page.click('.wl-card [data-act="chart-open"]')
                page.wait_for_timeout(200)
                sheet = page.evaluate("""() => {
                  const b = document.getElementById('sheetBody');
                  const svg = b ? b.querySelector('svg.candle-chart') : null;
                  return {open: document.getElementById('sheetBackdrop').classList.contains('on'),
                          title: document.getElementById('sheetTitle').textContent,
                          svg: !!svg, candles: svg ? svg.getAttribute('data-candles') : null,
                          strip: b ? (b.querySelector('.ohlcv-strip')||{}).textContent : ''};
                }""")
                sheet_ov = page.evaluate(OVERFLOW_JS)
                bad_sheet = page.evaluate(TOUCH_JS)
                check(f"[{tag}] 종목 상세 시트: 일봉 차트·OHLCV · 넘침 0 · 터치 ≥44px",
                      sheet["open"] and "20일 일봉" in sheet["title"] and sheet["svg"] and sheet["candles"] == "20"
                      and "시가" in (sheet["strip"] or "") and sheet_ov["sw"] <= sheet_ov["iw"]
                      and not sheet_ov["overflow"] and len(bad_sheet) == 0,
                      f"{sheet} | ov={str(sheet_ov)[:120]} | bad={str(bad_sheet)[:120]}")
                if w == 390 and scheme == "light" and state_name == "closed":
                    page.screenshot(path=str(shots_dir / "verify-swing-paper-v200-local-chart-sheet.png"))
                page.click('[data-act="sheet-close"]')
                page.wait_for_timeout(120)
                # 매도 시트: 장중 허용 / 장 마감 차단 · 넘침/터치
                go_tab(page, "summary")
                page.click('.hold-card [data-act="sell-open"]')
                page.wait_for_timeout(200)
                sheet_ov = page.evaluate(OVERFLOW_JS)
                bad_sheet = page.evaluate(TOUCH_JS)
                sell_locked = page.inner_text("#sellPrice")
                if state_name == "open":
                    check(f"[{tag}] 매도 시트(장중): 79,630원 고정('시장가 체결 · 장중 10:30') · 매도 체결 활성 · 넘침 0 · 터치 ≥44px",
                          "79,630원" in sell_locked and "시장가 체결 · 장중 10:30" in sell_locked
                          and not page.is_disabled("#sellSubmit")
                          and sheet_ov["sw"] <= sheet_ov["iw"] and not sheet_ov["overflow"] and len(bad_sheet) == 0,
                          f"{sell_locked[:80]} | ov={str(sheet_ov)[:120]} | bad={str(bad_sheet)[:120]}")
                else:
                    check(f"[{tag}] 매도 시트(장 마감): 79,630원 고정('종가 12/28') · 장 마감 안내 · 매도 체결 비활성 · 넘침 0",
                          "79,630원" in sell_locked and "시장가 체결 · 종가 12/28" in sell_locked
                          and page.locator("#sellGateNote").count() == 1 and page.is_disabled("#sellSubmit")
                          and sheet_ov["sw"] <= sheet_ov["iw"] and not sheet_ov["overflow"] and len(bad_sheet) == 0,
                          f"{sell_locked[:80]} | ov={str(sheet_ov)[:120]} | bad={str(bad_sheet)[:120]}")
                if w == 390 and scheme == "light" and state_name == "closed":
                    page.screenshot(path=str(shots_dir / "verify-swing-paper-v200-local-sell.png"))
                page.click('[data-act="sheet-close"]')
                page.wait_for_timeout(120)
                # 일지 태그
                go_tab(page, "journal")
                jtxt = page.inner_text("#panel-journal")
                check(f"[{tag}] 일지: 자동익절·자동손절 태그 표시", "자동익절" in jtxt and "자동손절" in jtxt, jtxt[:200])
                check(f"[{tag}] 콘솔·페이지 오류 0", len(errs) == 0, str(errs[:2]))
                ctx.close()


def run_live(browser, base, real_prices):
    """C) 실측 prices.json + 실제 현재 시각 — 장 상태 배지·시세 배지·차트·호가단위 일치."""
    Handler.PRICES_FIXTURE_PATH = None
    now_kst = datetime.now(KST)
    want = expected_market_label(now_kst)
    k200 = real_prices["items"]["069500"]
    k200_close = int(k200["close"])
    k200_open = int(k200["open"])
    k200_high = int(k200["high"])
    k200_low = int(k200["low"])
    vol = int(k200["volume"])
    entry = next(it for it in real_prices["items"].values())
    if entry.get("priceType") == "INTRADAY" and entry.get("asOf"):
        d = datetime.strptime(entry["asOf"], "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=timezone.utc) + timedelta(hours=9)
        stamp = f"장중 {d.hour:02d}:{d.minute:02d}"
    else:
        td = max(it["tradeDate"] for it in real_prices["items"].values())
        stamp = f"종가 {td[5:7]}/{td[8:10]}"
    ctx = new_context(browser, 390, 844, "light")
    page = ctx.new_page()
    errs = []
    attach_errors(page, errs)
    open_app(page, base)
    badge = page.inner_text("#marketSessionBadge").strip()
    label = page.inner_text("#marketSessionLabel").strip()
    if want == "open":
        check("[live] 실측 현재 시각 장중: '● 장중' · '정규장 운영 중'", badge == "● 장중" and label == "정규장 운영 중", badge + " / " + label)
    else:
        check("[live] 실측 현재 시각 장 마감: '장 마감' · '장 마감' · 다음 정규장 안내", badge == "장 마감" and label == "장 마감"
              and "다음 정규장" in page.inner_text("#summaryGateStrip"), page.inner_text("#summaryGateStrip"))
    check("[live] 히어로 시세 배지 = 실측 시세 기준(지연 없음)", page.inner_text("#marketStamp").strip() == stamp,
          f"ui={page.inner_text('#marketStamp').strip()} expected={stamp}")
    check("[live] 헤더 '실전모의투자' · <title> 실전모의투자", page.inner_text(".brand h1").strip() == "실전모의투자" and page.title() == "실전모의투자")
    go_tab(page, "buy")
    c = page.evaluate(CHART_JS)
    check("[live] 매수 탭 일봉 차트: 실측 20캔들 · MA5/MA20 · 거래량 · OHLCV 실측값",
          c.get("svg") and c.get("candles") == "20" and c.get("bodies") == 20 and c.get("ma5") == 1
          and c.get("ma20") == 1 and f"시가 {k200_open:,}" in c.get("strip", "")
          and f"고가 {k200_high:,}" in c.get("strip", "") and f"저가 {k200_low:,}" in c.get("strip", "")
          and "거래량" in c.get("strip", ""), str(c)[:240])
    check("[live] 매수 시세 스트립 실측 현재가", f"{k200_close:,}원" in page.inner_text("#buyQuote"), page.inner_text("#buyQuote")[:160])
    if want == "open":
        check("[live] 매수 탭 장중: 시장가 기본 선택 · '● 장중'", page.inner_text("#buyMarketBadge").strip() == "● 장중"
              and page.locator('[data-mode="market"]').count() == 1)
        locked = page.inner_text("#buyPrice")
        check("[live] 매수 탭 시장가 고정 실측 현재가", f"{k200_close:,}원" in locked and "시장가 체결 · " in locked, locked[:120])
    else:
        check("[live] 매수 탭 장 마감: 안내 · 시장가 비활성 · 익일 시초가 예약 기본",
              page.inner_text("#buyMarketBadge").strip() == "장 마감"
              and page.locator("#marketOffBtn").is_disabled()
              and page.locator('[data-mode="next_open"]').get_attribute("aria-pressed") == "true"
              and "정규장(09:00~15:30)이 끝나서 지금은 예약 주문만 가능해요" in page.inner_text("#marketGateNote"),
              page.inner_text("#buyGateStrip"))
        locked = page.inner_text("#buyPrice")
        check("[live] 익일 시초가 기준 시세 실측값", f"{k200_close:,}원" in locked and f"종가 {k200['tradeDate'][5:7]}/{k200['tradeDate'][8:10]}" in locked, locked[:140])
    # 지정가 모드 호가단위 틱
    page.click('[data-act="order-mode"][data-mode="limit"]')
    page.wait_for_timeout(150)
    tick0 = page.input_value("#buyLimitPrice")
    page.click('[data-act="limit-step"][data-dir="1"]')
    page.wait_for_timeout(100)
    tick1 = page.input_value("#buyLimitPrice")
    check("[live] 지정가 틱: 실측 현재가에서 +1호가(5원) · 'KRX 호가단위 5원'",
          int(tick1) - int(tick0) == 5 and "KRX 호가단위 5원" in page.inner_text("#tickHint"),
          f"{tick0} → {tick1} / {page.inner_text('#tickHint')}")
    ov = page.evaluate(OVERFLOW_JS)
    check("[live] 실측 시세 화면 가로 넘침 0", ov["sw"] <= ov["iw"] and not ov["overflow"], str(ov)[:200])
    check("[live] 콘솔·페이지 오류 0", len(errs) == 0, str(errs[:2]))
    ctx.close()


def run():
    ap = argparse.ArgumentParser()
    ap.add_argument("--shots", default="/workspace/downloads")
    ap.add_argument("--port", type=int, default=0)
    ap.add_argument("--extra", default="", help="픽스처·보조 파일 폴더(기본: 임시 폴더)")
    args = ap.parse_args()
    shots_dir = pathlib.Path(args.shots)
    shots_dir.mkdir(parents=True, exist_ok=True)
    extra_dir = pathlib.Path(args.extra) if args.extra else pathlib.Path(tempfile.mkdtemp(prefix="swing-v200-"))
    extra_dir.mkdir(parents=True, exist_ok=True)

    httpd, port = start_server(args.port)
    base = f"http://127.0.0.1:{port}"
    real_prices = json.loads((APP_DIR / "prices.json").read_text(encoding="utf-8"))
    closed_fixture = build_closed_fixture(real_prices)
    open_fixture = build_open_fixture(real_prices)
    nextday_fixture = build_nextday_fixture(closed_fixture)
    fixture_path = extra_dir / "prices-fixture.json"
    write_fixture(fixture_path, closed_fixture)
    Handler.PRICES_FIXTURE_PATH = str(fixture_path)

    with sync_playwright() as p:
        browser = p.chromium.launch()
        flow_open = json.loads(json.dumps(open_fixture))
        run_flow_open(browser, base, flow_open, fixture_path, closed_fixture)
        state_for_nextday = run_flow_closed(browser, base, closed_fixture, fixture_path)
        run_sell_gate_closed(browser, base, closed_fixture, fixture_path)
        run_nextday(browser, base, nextday_fixture, fixture_path, state_for_nextday)
        run_network_failure(browser, base, open_fixture, fixture_path)
        run_layout(browser, base, fixture_path, open_fixture, closed_fixture, shots_dir)
        run_live(browser, base, real_prices)
        browser.close()

    passed = sum(1 for _, ok, _ in RESULTS if ok)
    failed = len(RESULTS) - passed
    print(f"\n===== {passed} passed / {failed} failed (total {len(RESULTS)}) =====")
    if failed:
        for n, ok, d in RESULTS:
            if not ok:
                print("FAILED:", n, "·", d)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(run())
