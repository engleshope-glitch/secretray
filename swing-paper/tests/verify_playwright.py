#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""100만 원 단기 스윙 모의일지 v1.1.0 — Playwright Chromium 검증 스크립트

v1.1.0 변경: 임의 가격 입력을 없애고 실제 시장 시세 체결 중심으로 개편
  ① 매수 탭 — 매수 가격을 최신 prices.json 현재가로 고정 표시(잠금 아이콘 + `시장가 체결 · 장중 HH:MM`/`종가 MM/DD` 배지),
     `시장가 · 즉시 체결` / `지정가 · 도달 시 체결` 토글. 시장가 매수는 `모의 매수 등록` 시 `prices.json?t=Date.now()`를
     다시 확인한 뒤 그 현재가로 체결(체결 시각·시세 스냅샷을 일지에 기록). 1회 예산(30만 원)·예수금 초과는 안내와 함께 차단.
     지정가는 `pendingOrders`에 접수되어 이후 시세 갱신 때 `현재가 ≤ 지정가`이면 현재가로 자동 체결.
  ② 매도 시트 — 매도 가격도 현재 시세 고정 표시(가격 입력·빠른 가격 칩 제거). `매도 체결` 시 최신 시세 재확인 뒤
     수수료·거래세 자동 차감 후 일지 기록. 요약/일지에서 직접 매도 진입.
  ③ 자동 손절/익절 — 앱을 열거나 prices.json을 새로 불러올 때 보유 종목 현재가가 손절가(-3%) 이하 또는 1차 목표(+5%)
     이상이면 시장가로 자동 청산 + 상단 `자동 체결 알림` 배너·토스트 + 일지 `자동손절`/`자동익절` 태그.
  ④ 하위 호환 — localStorage 키 `swing-paper-v1` 유지, pendingOrders·autoEvents 기본 [].
  ⑤ APP_VERSION 1.1.0 · sw.js CACHE `swing-paper-v1.1.0`.

검증 구성:
  A) 결정적 CLOSE 픽스처(12/24 종가) 핵심 흐름 (390×844 라이트):
     빈 계좌 → 매수 탭 시장가 고정·토글 → 예산 초과 차단 → 시장가 매수(최신 시세 재확인) →
     지정가 예약(+취소/되돌리기) → 자동 손절 → 지정가 체결 → 자동 익절 → 매도 시트 시장가 고정 →
     최신 시세로 수동 매도(재확인 후 체결가 바뀜) → 일지 태그/복기 시트 → 설정 안내/버전 → 백업 export
  A2) prices.json 재확인 실패 시 체결 차단 (별도 컨텍스트)
  B) 360×800 · 390×844 · 1280×800 × 라이트/다크: 시드 상태(미확인 자동 체결 알림 + 지정가 예약 + 보유 + 기록)로
     다섯 탭 가로 넘침 0 · 터치 타겟 ≥44px · 글자 잘림 0 · 탭바 5개 1줄 · 콘솔/페이지 오류 0 + 매도 시트 넘침 0
  C) 실측 prices.json(장중 INTRADAY 또는 종가 CLOSE) — 히어로 배지·매수 탭 시장가 고정 배지가 실시세와 일치
  미리보기 스크린샷: --shots 경로에 verify-swing-paper-v110-local-{summary,buy,sell}.png (390×844)

서빙: 이 저장소 루트를 로컬 HTTP(127.0.0.1)로 열어 `/swing-paper/index.html`을 검사한다.
사용:
  LD_LIBRARY_PATH=/workspace/tmp/sysroot/usr/lib/x86_64-linux-gnu:/workspace/tmp/sysroot/lib/x86_64-linux-gnu \
  PLAYWRIGHT_BROWSERS_PATH=/workspace/tmp/pw-browsers \
  python3 swing-paper/tests/verify_playwright.py --shots /workspace/downloads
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


# 12/24(마지막 완료 거래일)의 기본 5종목 전일(12/23) 종가 — v1.0.0 실측 스냅샷
PREV_CLOSE_24 = {"069500": 80785, "229200": 11755, "360750": 24255, "005930": 182300, "000660": 1187000}


def build_close_fixture(real):
    """실측(장중/종가) prices.json에서 12/24 종가 기준의 결정적 CLOSE 픽스처를 만든다."""
    items = {}
    for code, it in real["items"].items():
        ind = it.get("indicators") or {}
        close = int(ind.get("close") or it["close"])
        if code in PREV_CLOSE_24:
            prev = PREV_CLOSE_24[code]
        else:
            pct = float(ind.get("dayChangePct") or 0.0)
            prev = int(round(close / (1 + pct / 100.0))) if pct != -100 else close
        change = close - prev
        change_pct = round(change / prev * 100.0, 2) if prev > 0 else 0.0
        citem = dict(it)
        citem.update({
            "close": close, "prevClose": prev, "change": change, "changePct": change_pct,
            "tradeDate": ind.get("asOfDate") or "2026-12-24",
            "priceType": "CLOSE", "asOf": None,
            "fits300k": bool(close <= 300000),
        })
        items[code] = citem
    out = dict(real)
    out["updatedAt"] = "2026-12-28T03:05:14Z"
    out["items"] = items
    return out


def set_price(fixture, code, close):
    """픽스처의 한 종목 현재가를 바꾼다(결정적 CLOSE 유지)."""
    it = fixture["items"][code]
    prev = int(it.get("prevClose") or close)
    it["close"] = int(close)
    it["change"] = int(close) - prev
    it["changePct"] = round(it["change"] / prev * 100.0, 2) if prev > 0 else 0.0
    it["fits300k"] = bool(close <= 300000)
    return it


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


def market_stamp(items):
    intra = [it for it in items.values() if it.get("priceType") == "INTRADAY" and it.get("asOf")]
    if intra:
        latest = max(intra, key=lambda it: it["asOf"])
        dt = kst_dt(latest["asOf"])
        return "INTRADAY", f"장중 {dt.hour:02d}:{dt.minute:02d}"
    dates = [it.get("tradeDate") for it in items.values() if it.get("tradeDate")]
    if dates:
        d = max(dates)
        return "CLOSE", f"종가 {d[5:7]}/{d[8:10]}"
    return "NONE", "시세 없음"


def item_stamp(it):
    if it.get("priceType") == "INTRADAY" and it.get("asOf"):
        dt = kst_dt(it["asOf"])
        return f"장중 {dt.hour:02d}:{dt.minute:02d}"
    d = it.get("tradeDate") or "2026-12-24"
    return f"종가 {d[5:7]}/{d[8:10]}"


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


def new_context(browser, width, height, scheme, timezone_id="Asia/Seoul", dsf=1, service_workers=None):
    kw = dict(viewport={"width": width, "height": height}, color_scheme=scheme,
              locale="ko-KR", timezone_id=timezone_id, device_scale_factor=dsf)
    if service_workers is not None:
        kw["service_workers"] = service_workers
    return browser.new_context(**kw)


def attach_errors(page, bucket):
    page.on("console", lambda m: bucket.append("console:" + m.text) if m.type == "error" else None)
    page.on("pageerror", lambda e: bucket.append("pageerror:" + str(e)))


def wait_loaded(page):
    page.wait_for_selector("#panel-summary .hero-num", timeout=15000)
    page.wait_for_function(
        "() => { const el = document.querySelector('#panel-candidates .auto-line'); return el && el.textContent && !el.textContent.includes('불러오는 중'); }",
        timeout=10000)
    page.wait_for_timeout(120)


def open_app(page, base):
    page.goto(base + "/swing-paper/index.html", wait_until="load")
    wait_loaded(page)


def wait_toast(page, text, timeout=5000):
    page.wait_for_function("(t) => { const el = document.getElementById('toast'); return el && el.textContent.includes(t); }", arg=text, timeout=timeout)


def get_state(page):
    return page.evaluate("JSON.parse(localStorage.getItem('swing-paper-v1'))")


def seed_state(page, base, state):
    page.goto(base + "/swing-paper/index.html", wait_until="load")
    wait_loaded(page)
    page.evaluate("(s) => { localStorage.clear(); localStorage.setItem('swing-paper-v1', JSON.stringify(s)); }", state)
    page.reload(wait_until="load")
    wait_loaded(page)


def go_tab(page, tab):
    page.click(f'[data-act="tab"][data-tab="{tab}"]')
    page.wait_for_timeout(150)


def seeded_state():
    """v1.1.0 레이아웃 검증용 시드 상태 — 미확인 자동 체결 알림 1건 + 지정가 예약 1건 + 보유 1건 + 기록 2건."""
    return {
        "app": "swing-paper", "schema": 1,
        "createdAt": "2026-12-21T00:00:00.000Z", "createdDate": "2026-12-21",
        "updatedAt": "2026-12-28T03:00:00.000Z",
        "settings": {"capital": 1000000, "feePct": 0.01, "feeMode": "basic", "circuitLimit": 50000, "theme": "system"},
        "watchlist": [
            {"id": "w1", "code": "069500", "name": "KODEX 200", "type": "ETF", "price": 0},
            {"id": "w2", "code": "229200", "name": "KODEX 코스닥150", "type": "ETF", "price": 0},
            {"id": "w3", "code": "360750", "name": "TIGER 미국S&P500", "type": "ETF", "price": 0},
            {"id": "w4", "code": "005930", "name": "삼성전자", "type": "STOCK", "price": 0},
            {"id": "w5", "code": "000660", "name": "SK하이닉스", "type": "STOCK", "price": 0},
        ],
        "hiddenCandidates": [],
        "pendingOrders": [
            {"id": "o1", "code": "069500", "name": "KODEX 200", "type": "ETF", "limitPrice": 75000, "qty": 3,
             "createdAt": "2026-12-28T03:00:00.000Z", "createdDate": "2026-12-28", "memo": ""},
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
             "fillAt": "2026-12-24T00:40:00.000Z", "fillQuoteLabel": "장중 14:37", "fillKind": "market"},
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


def run_flow(browser, base, fixture, fixture_path, base_fixture):
    """A) 결정적 CLOSE 픽스처(12/24 종가) 핵심 흐름 — 390×844 라이트."""
    write_fixture(fixture_path, base_fixture)
    ctx = new_context(browser, 390, 844, "light")
    page = ctx.new_page()
    errs = []
    attach_errors(page, errs)
    bursts = []
    page.on("request", lambda r: bursts.append(r.url) if "prices.json?t=" in r.url else None)

    open_app(page, base)
    check("[flow] APP_VERSION 1.1.0", page.evaluate("window.SwingCalc && window.SwingCalc.APP_VERSION") == "1.1.0")
    check("[flow] 빈 계좌 첫 화면: 자동 체결 배너·예약 카드 없음",
          page.locator("#fillAlertBanner").count() == 0 and page.locator("#pendingCard").count() == 0,
          page.inner_text("#panel-summary")[:160])
    check("[flow] 빈 계좌 히어로: 시세 배지 '종가 12/24' · 총 평가자산 1,000,000원",
          page.inner_text("#marketStamp").strip() == "종가 12/24" and "1,000,000원" in page.inner_text("#heroCard"),
          page.inner_text("#marketStamp") + " / " + page.inner_text("#heroCard")[:120])

    # ── 매수 탭: 시장가 고정 + 시장가/지정가 토글 ──
    go_tab(page, "buy")
    check("[flow] 매수 탭: 시장가 고정 표시(#buyPrice[data-locked]) — 편집 input 없음",
          page.locator("#buyPrice[data-locked='true']").count() == 1 and page.locator("input#buyPrice").count() == 0,
          f"locked={page.locator('#buyPrice').count()} input={page.locator('input#buyPrice').count()}")
    locked_txt = page.inner_text("#buyPrice")
    check("[flow] 매수 잠금 가격 '81,495원 · 시장가 체결 · 종가 12/24' 배지",
          "81,495원" in locked_txt and "시장가 체결 · 종가 12/24" in locked_txt, locked_txt)
    check("[flow] 매수 가격 잠금 아이콘 SVG 존재", page.locator("#buyPrice .lock-ic svg").count() == 1)
    om_market = page.locator('[data-act="order-mode"][data-mode="market"]')
    om_limit = page.locator('[data-act="order-mode"][data-mode="limit"]')
    check("[flow] 주문 방식 토글: 시장가·지정가 버튼 · 시장가 기본 선택",
          om_market.get_attribute("aria-pressed") == "true" and om_limit.get_attribute("aria-pressed") == "false"
          and "시장가" in om_market.inner_text() and "지정가" in om_limit.inner_text(),
          om_market.inner_text() + " / " + om_limit.inner_text())
    check("[flow] 매수 시세 스트립: 현재가 81,495원 · 종가 기준 12/24",
          "81,495원" in page.inner_text("#buyQuote") and "종가 기준 12/24" in page.inner_text("#buyQuote"),
          page.inner_text("#buyQuote")[:160])
    check("[flow] 매수 프리뷰: 시장가 · 즉시 체결 · 총 필요금액 244,509원",
          "시장가 · 즉시 체결" in page.inner_text("#buyPreview") and "244,509원" in page.inner_text("#buyPreview"),
          page.inner_text("#buyPreview")[:200])
    check("[flow] 매수 버튼 '시장가 모의 매수 등록' · 활성",
          page.inner_text("#buySubmit") == "시장가 모의 매수 등록" and not page.is_disabled("#buySubmit"),
          page.inner_text("#buySubmit"))
    check("[flow] 매수 탭 정직 안내 문구(무료 GitHub Actions prices.json 현재가 체결)",
          "시세 기준 체결: 무료 GitHub Actions prices.json (장중 약 15분 주기 · 혼잡 시 지연 가능)의 현재가로 체결돼요" in page.inner_text("#buyCard"),
          page.inner_text("#buyCard")[-260:])

    # 1회 예산(30만 원) 초과 → 체결 차단
    page.fill("#buyQty", "4")
    page.wait_for_timeout(150)
    err_txt = page.inner_text("#buyErr")
    check("[flow] 4주(325,980원 > 30만) → 예산 초과 안내 + 버튼 비활성",
          ("1회 예산 300,000원을 넘어 체결할 수 없어요 (+25,980원)" in err_txt) and page.is_disabled("#buySubmit"), err_txt)
    page.fill("#buyQty", "3")
    page.wait_for_timeout(150)
    check("[flow] 3주 복귀 → 안내 숨김 + 버튼 활성", page.is_hidden("#buyErr") and not page.is_disabled("#buySubmit"))

    # ── 시장가 매수: 최신 prices.json 재확인 후 체결 ──
    bursts.clear()
    page.click("#buySubmit")
    wait_toast(page, "시장가 매수 체결")
    page.wait_for_timeout(250)
    st = get_state(page)
    pos0 = st["positions"][0] if st.get("positions") else {}
    check("[flow] 시장가 매수: 체결 직전 prices.json?t= 재조회", len(bursts) >= 1, str(bursts[:2]))
    check("[flow] 시장가 매수 체결 내용: 81,495원 × 3주 · 수수료 24 · fillKind market · 스냅샷 '종가 12/24'",
          len(st["positions"]) == 1 and pos0.get("entryPrice") == 81495 and pos0.get("qty") == 3
          and pos0.get("entryFee") == 24 and pos0.get("fillKind") == "market"
          and pos0.get("fillQuoteLabel") == "종가 12/24" and bool(pos0.get("fillAt")),
          json.dumps(pos0, ensure_ascii=False)[:260])
    toast_txt = page.inner_text("#toast")
    check("[flow] 시장가 매수 토스트: '시장가 매수 체결 · KODEX 200 81,495원 × 3주 (종가 12/24)'",
          "시장가 매수 체결" in toast_txt and "81,495원 × 3주" in toast_txt and "종가 12/24" in toast_txt, toast_txt)

    go_tab(page, "summary")
    hold_txt = page.inner_text(".hold-card")
    check("[flow] 요약 보유 카드: 1종목 · 체결 스냅샷 '시세 종가 12/24 · 시장가 체결' · 시세 자동 체결 안내",
          page.locator(".hold-card").count() == 1 and "시세 종가 12/24" in hold_txt and "시장가 체결" in hold_txt
          and "시세 자동 체결" in hold_txt, hold_txt[:260])

    # ── 지정가 예약 주문 접수 → 요약 카드 → 취소/되돌리기 ──
    go_tab(page, "buy")
    page.click('[data-act="order-mode"][data-mode="limit"]')
    page.wait_for_timeout(150)
    check("[flow] 지정가 모드: #buyLimitPrice 표시 · 잠금 가격 카드 숨김",
          page.locator("#buyLimitPrice").count() == 1 and page.locator("#buyPrice").count() == 0)
    page.fill("#buyLimitPrice", "70000")
    page.fill("#buyQty", "3")
    page.wait_for_timeout(150)
    prev_txt = page.inner_text("#buyPreview")
    check("[flow] 지정가 프리뷰: '지정가 · 도달 시 체결' · 14.1% 아래 · 예약 필요금액 210,021원",
          "지정가 · 도달 시 체결" in prev_txt and "14.1% 낮아요" in prev_txt and "210,021원" in prev_txt, prev_txt[:260])
    check("[flow] 지정가 버튼 '지정가 예약 주문'", page.inner_text("#buySubmit") == "지정가 예약 주문", page.inner_text("#buySubmit"))
    page.click("#buySubmit")
    wait_toast(page, "지정가 예약 주문")
    page.wait_for_timeout(200)
    st = get_state(page)
    po = st["pendingOrders"][0] if st.get("pendingOrders") else {}
    check("[flow] 지정가 예약 접수: pendingOrders 1건 · 70,000원 × 3주 · 체결 전",
          len(st["pendingOrders"]) == 1 and po.get("limitPrice") == 70000 and po.get("qty") == 3 and len(st["positions"]) == 1,
          json.dumps(po, ensure_ascii=False)[:220])
    check("[flow] 예약 금액이 주문가능 예수금에서 제외 안내(매수 시세 줄)",
          "예약 210,021원" in page.inner_text("#buyQuote"), page.inner_text("#buyQuote")[-160:])

    go_tab(page, "summary")
    pend_txt = page.inner_text("#pendingCard") if page.locator("#pendingCard").count() else ""
    check("[flow] 요약 지정가 예약 카드: 70,000원 × 3주 · 예약 210,021원 · 취소 버튼",
          "지정가 70,000원" in pend_txt and "× 3주" in pend_txt and "210,021원" in pend_txt
          and page.locator('[data-act="pending-cancel"]').count() == 1, pend_txt[:260])
    page.click('[data-act="pending-cancel"]')
    wait_toast(page, "지정가 주문을 취소했어요")
    page.wait_for_timeout(150)
    st = get_state(page)
    check("[flow] 예약 취소 → pendingOrders 0 · 카드 사라짐 · 토스트 되돌리기",
          len(st["pendingOrders"]) == 0 and page.locator("#pendingCard").count() == 0
          and page.locator('[data-act="toast-undo"]').count() == 1, str(st["pendingOrders"]))
    page.click('[data-act="toast-undo"]')
    page.wait_for_timeout(200)
    st = get_state(page)
    check("[flow] 되돌리기 → pendingOrders 복구 · 카드 재표시",
          len(st["pendingOrders"]) == 1 and page.locator("#pendingCard").count() == 1)

    # ── 자동 손절: KODEX 200 81,495원 보유 → 77,000원(≤ 손절가 79,050원) ──
    set_price(fixture, "069500", 77000)
    write_fixture(fixture_path, fixture)
    page.click('[data-act="refresh-prices"]')
    wait_toast(page, "자동 손절 체결")
    page.wait_for_timeout(300)
    st = get_state(page)
    check("[flow] 자동 손절 체결: 보유에서 제거 · 거래 1건(auto_stop) · 지정가 예약은 유지(77,000 > 70,000)",
          len(st["positions"]) == 0 and len(st["trades"]) == 1 and len(st["pendingOrders"]) == 1, str([len(st["positions"]), len(st["trades"]), len(st["pendingOrders"])]))
    t_stop = st["trades"][0] if st.get("trades") else {}
    check("[flow] 자동 손절 손익: 77,000원 청산 · 수수료 23 · 거래세 0(ETF) · 순수익 -13,532원 · fillQuoteLabel '종가 12/24'",
          t_stop.get("reason") == "auto_stop" and t_stop.get("exitPrice") == 77000 and t_stop.get("sellFee") == 23
          and t_stop.get("sellTax") == 0 and t_stop.get("netPnl") == -13532 and t_stop.get("fillQuoteLabel") == "종가 12/24"
          and bool(t_stop.get("closedDate")), json.dumps(t_stop, ensure_ascii=False)[:320])
    ev = st["autoEvents"][0] if st.get("autoEvents") else {}
    check("[flow] autoEvents: 자동손절 알림(미확인) · 가격 77,000 · 순수익 -13,532",
          ev.get("kind") == "auto_stop" and ev.get("seen") is False and ev.get("price") == 77000
          and ev.get("netPnl") == -13532 and ev.get("label") == "자동 손절 체결",
          json.dumps(ev, ensure_ascii=False)[:260])
    ban = page.inner_text("#fillAlertBanner") if page.locator("#fillAlertBanner").count() else ""
    check("[flow] 상단 자동 체결 알림 배너: '자동 손절 체결' · 손절 -3% 도달 · 확인 버튼",
          "자동 손절 체결" in ban and "손절 -3%" in ban and "자동손절" in ban and page.locator('[data-act="auto-dismiss"]').count() == 1,
          ban[:260])
    page.click('[data-act="auto-dismiss"]')
    wait_toast(page, "체결 알림을 닫았어요")
    page.wait_for_timeout(150)
    st = get_state(page)
    check("[flow] 알림 닫기 → 배너 제거 · autoEvents seen=true",
          page.locator("#fillAlertBanner").count() == 0 and all(e.get("seen") for e in st["autoEvents"]))

    # ── 지정가 체결: 현재가 69,500원 ≤ 지정가 70,000원 → 현재가로 체결 ──
    set_price(fixture, "069500", 69500)
    write_fixture(fixture_path, fixture)
    page.click('[data-act="refresh-prices"]')
    wait_toast(page, "지정가 체결")
    page.wait_for_timeout(300)
    st = get_state(page)
    pos = st["positions"][0] if st.get("positions") else {}
    ev = st["autoEvents"][0] if st.get("autoEvents") else {}
    check("[flow] 지정가 체결: 현재가 69,500원으로 체결(지정가 70,000 아님) · 3주 · 수수료 21 · fillKind limit · 종가 12/24",
          len(st["pendingOrders"]) == 0 and len(st["positions"]) == 1 and pos.get("entryPrice") == 69500
          and pos.get("qty") == 3 and pos.get("entryFee") == 21 and pos.get("fillKind") == "limit"
          and pos.get("fillQuoteLabel") == "종가 12/24", json.dumps(pos, ensure_ascii=False)[:280])
    check("[flow] limit_fill 알림(미확인) · label '지정가 체결' · 현재가 69,500원",
          ev.get("kind") == "limit_fill" and ev.get("seen") is False and ev.get("price") == 69500
          and ev.get("label") == "지정가 체결" and ev.get("limitPrice") == 70000,
          json.dumps(ev, ensure_ascii=False)[:260])
    ban = page.inner_text("#fillAlertBanner") if page.locator("#fillAlertBanner").count() else ""
    check("[flow] 지정가 체결 배너: '지정가 체결' · 70,000원 이하 → 69,500원 체결",
          "지정가 체결" in ban and "70,000원 이하" in ban and "69,500원" in ban, ban[:260])
    page.click('[data-act="auto-dismiss"]')
    page.wait_for_timeout(200)

    # ── 자동 익절: 69,500원 보유 → 73,000원(≥ 1차 목표 72,975원) ──
    set_price(fixture, "069500", 73000)
    write_fixture(fixture_path, fixture)
    page.click('[data-act="refresh-prices"]')
    wait_toast(page, "자동 익절 체결")
    page.wait_for_timeout(300)
    st = get_state(page)
    check("[flow] 자동 익절 체결: 보유 0 · 거래 2건", len(st["positions"]) == 0 and len(st["trades"]) == 2,
          str([len(st["positions"]), len(st["trades"])]))
    t_take = st["trades"][0] if st.get("trades") else {}
    check("[flow] 자동 익절 손익: 73,000원 청산 · 수수료 22 · 거래세 0 · 순수익 +10,457원 · reason auto_take",
          t_take.get("reason") == "auto_take" and t_take.get("exitPrice") == 73000 and t_take.get("sellFee") == 22
          and t_take.get("sellTax") == 0 and t_take.get("netPnl") == 10457 and t_take.get("fillQuoteLabel") == "종가 12/24",
          json.dumps(t_take, ensure_ascii=False)[:320])
    ev = st["autoEvents"][0] if st.get("autoEvents") else {}
    check("[flow] autoEvents: 자동익절 알림(미확인) · 가격 73,000 · 순수익 +10,457 · 목표 +5%",
          ev.get("kind") == "auto_take" and ev.get("seen") is False and ev.get("price") == 73000
          and ev.get("netPnl") == 10457 and ev.get("label") == "자동 익절 체결" and "목표 +5%" in (ev.get("message") or ""),
          json.dumps(ev, ensure_ascii=False)[:260])
    ban = page.inner_text("#fillAlertBanner") if page.locator("#fillAlertBanner").count() else ""
    check("[flow] 자동 익절 배너: '자동 익절 체결' · 자동익절 순수익 +10,457원",
          "자동 익절 체결" in ban and "자동익절" in ban and "+10,457원" in ban, ban[:260])
    page.click('[data-act="auto-dismiss"]')
    page.wait_for_timeout(200)

    # ── 일지: 자동손절/자동익절 태그 + 복기 시트 ──
    go_tab(page, "journal")
    cards = page.locator(".trade")
    c0 = cards.nth(0).inner_text() if cards.count() >= 1 else ""
    c1 = cards.nth(1).inner_text() if cards.count() >= 2 else ""
    check("[flow] 일지 거래 카드 2장: 자동익절·자동손절 태그 · 체결 시세 기준 '종가 12/24'",
          cards.count() == 2 and "자동익절" in c0 and "자동손절" in c1
          and "체결 시세 기준 · 종가 12/24" in c0 and "체결 시세 기준 · 종가 12/24" in c1,
          (c0 + " || " + c1)[:320])
    cards.nth(0).click()
    page.wait_for_timeout(200)
    sheet_txt = page.inner_text("#sheetBody")
    check("[flow] 거래 복기 시트: 매도 사유 '자동익절' · 체결 시세 기준 '종가 12/24' · 매도(시장가)",
          "매도 사유" in sheet_txt and "자동익절" in sheet_txt and "체결 시세 기준" in sheet_txt
          and "종가 12/24" in sheet_txt and "매도(시장가)" in sheet_txt, sheet_txt[:260])
    page.click('[data-act="sheet-close"]')
    page.wait_for_timeout(150)

    # ── 수동 시장가 매도: 매수(80,000원) → 시세 변경(80,500원) 후 매도 체결 → 최신 시세 재확인 ──
    set_price(fixture, "069500", 80000)
    write_fixture(fixture_path, fixture)
    go_tab(page, "summary")
    bursts.clear()
    page.click('[data-act="refresh-prices"]')
    wait_toast(page, "시세 새로고침 완료 · 종가 12/24")
    page.wait_for_timeout(200)
    check("[flow] 새로고침(자동 이벤트 없음): 토스트 '시세 새로고침 완료 · 종가 12/24'",
          "시세 새로고침 완료 · 종가 12/24" in page.inner_text("#toast"), page.inner_text("#toast"))
    go_tab(page, "buy")
    page.click('[data-act="order-mode"][data-mode="market"]')
    page.wait_for_timeout(150)
    check("[flow] 시세 갱신 후 매수 시장가 고정 80,000원 · 수량 3주 자동",
          "80,000원" in page.inner_text("#buyPrice") and page.input_value("#buyQty") == "3",
          page.inner_text("#buyPrice") + " / " + page.input_value("#buyQty"))
    bursts.clear()
    page.click("#buySubmit")
    wait_toast(page, "시장가 매수 체결")
    page.wait_for_timeout(250)
    st = get_state(page)
    pos = st["positions"][0] if st.get("positions") else {}
    check("[flow] 2차 시장가 매수: 80,000원 × 3주 · 수수료 24 · 재확인 요청 1회 이상",
          pos.get("entryPrice") == 80000 and pos.get("entryFee") == 24 and pos.get("fillKind") == "market" and len(bursts) >= 1,
          json.dumps(pos, ensure_ascii=False)[:220] + " / " + str(bursts[:1]))

    go_tab(page, "summary")
    page.click('.hold-card [data-act="sell-open"]')
    page.wait_for_timeout(200)
    check("[flow] 매도 시트 열림: 제목 '시장가 매도' · 잠금 가격 80,000원 · '매도 가격 · 시장가 고정' · '시장가 체결 · 종가 12/24'",
          page.locator("#sheetBackdrop.on").count() == 1 and page.inner_text("#sheetTitle") == "시장가 매도"
          and page.inner_text("#sheetBody").find("매도 가격 · 시장가 고정") >= 0
          and "80,000원" in page.inner_text("#sellPrice") and "시장가 체결 · 종가 12/24" in page.inner_text("#sellPrice")
          and page.locator("#sellPrice[data-locked='true']").count() == 1, page.inner_text("#sheetBody")[:260])
    check("[flow] 매도 시트: 편집 input·빠른 가격 칩 제거 · 최신 시세 재확인 안내 · 예상 순수익 -48원",
          page.locator("input#sellPrice").count() == 0 and page.locator("[data-sell-price]").count() == 0
          and "최신 prices.json 시세를 다시 확인한 뒤 현재가로 체결" in page.inner_text("#sheetBody")
          and "-48원" in page.inner_text("#sellPreview") and "매도 수수료" in page.inner_text("#sellPreview"),
          page.inner_text("#sheetBody")[:320])

    # 체결 직전 시세가 80,500원으로 바뀐 상황 → 최신 시세 재확인 후 80,500원으로 체결
    set_price(fixture, "069500", 80500)
    write_fixture(fixture_path, fixture)
    bursts.clear()
    page.click("#sellSubmit")
    wait_toast(page, "시장가 매도 체결")
    page.wait_for_timeout(300)
    st = get_state(page)
    t_manual = st["trades"][0] if st.get("trades") else {}
    check("[flow] 매도 체결: 최신 시세 재확인(prices.json?t=) 후 80,500원으로 체결 · 수수료 24 · 순수익 +1,452원 · reason manual",
          len(bursts) >= 1 and len(st["positions"]) == 0 and len(st["trades"]) == 3
          and t_manual.get("reason") == "manual" and t_manual.get("exitPrice") == 80500
          and t_manual.get("sellFee") == 24 and t_manual.get("sellTax") == 0 and t_manual.get("netPnl") == 1452
          and t_manual.get("fillQuoteLabel") == "종가 12/24",
          json.dumps(t_manual, ensure_ascii=False)[:320] + " / " + str(bursts[:1]))
    check("[flow] 매도 후 시트 닫힘 · 토스트 '시장가 매도 체결 · 순수익 +1,452원 (종가 12/24)'",
          page.locator("#sheetBackdrop.on").count() == 0 and "시장가 매도 체결" in page.inner_text("#toast")
          and "+1,452원" in page.inner_text("#toast"), page.inner_text("#toast"))

    go_tab(page, "journal")
    c0 = page.locator(".trade").nth(0).inner_text()
    check("[flow] 일지 수동 매도 카드: '수동매도' 태그 · 체결 시세 기준 '종가 12/24'",
          "수동매도" in c0 and "체결 시세 기준 · 종가 12/24" in c0, c0[:220])

    # ── 설정: 버전·자동 손절/익절 안내·시세 기반 정직 안내 ──
    go_tab(page, "settings")
    stxt = page.inner_text("#panel-settings")
    check("[flow] 설정 안내 v1.1.0 · 자동 체결 기준 행 · 정직 안내",
          "v1.1.0" in stxt and "현재가 ≤ 손절가 (-3%)" in stxt and "현재가 ≥ 1차 목표 (+5%)" in stxt
          and "prices.json의 현재가(장중 또는 종가)로만 체결돼요" in stxt
          and "장중 약 15분 주기(혼잡 시 지연 가능)" in stxt and "자동손절" in stxt and "자동익절" in stxt,
          stxt[:320])

    # ── 백업 export: pendingOrders/autoEvents/reason 보존 ──
    with page.expect_download() as dl_info:
        page.click('[data-act="export"]')
    dl = dl_info.value
    tmpfile = pathlib.Path(tempfile.mkdtemp(prefix="swing-export-")) / "backup.json"
    dl.save_as(str(tmpfile))
    backup = json.loads(tmpfile.read_text(encoding="utf-8"))
    bdata = backup.get("data", {})
    check("[flow] 백업 JSON export: pendingOrders·autoEvents·trades.reason·fillQuoteLabel 포함",
          backup.get("app") == "swing-paper" and isinstance(bdata.get("pendingOrders"), list)
          and isinstance(bdata.get("autoEvents"), list) and len(bdata.get("autoEvents", [])) >= 3
          and bdata.get("trades", [{}])[0].get("reason") == "manual"
          and bdata.get("trades", [{}])[0].get("fillQuoteLabel") == "종가 12/24",
          str(list(bdata.keys()))[:220])

    check("[flow] 콘솔·페이지 오류 0 (핵심 흐름 전체)", len(errs) == 0, str(errs[:3]))
    ctx.close()


def run_network_failure(browser, base, fixture_path, base_fixture):
    """A2) prices.json 재확인 실패 시 체결 차단 (별도 컨텍스트 — 실패 요청 로그 격리 · SW 우회)."""
    write_fixture(fixture_path, base_fixture)
    ctx = new_context(browser, 390, 844, "light", service_workers="block")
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


def run_layout(browser, base, fixture_path, base_fixture, shots_dir):
    """B) 360·390·1280 × 라이트/다크: 시드 상태 레이아웃·넘침·터치·잘림·콘솔."""
    write_fixture(fixture_path, base_fixture)
    seed = seeded_state()
    for (w, h) in [(360, 800), (390, 844), (1280, 800)]:
        for scheme in ["light", "dark"]:
            ctx = new_context(browser, w, h, scheme)
            page = ctx.new_page()
            errs = []
            attach_errors(page, errs)
            seed_state(page, base, seed)
            tag = f"{w}x{h} {scheme}"
            check(f"[{tag}] 테마 {scheme} 반영", page.evaluate("document.documentElement.dataset.theme") == scheme,
                  page.evaluate("document.documentElement.dataset.theme"))
            check(f"[{tag}] 시드 유지: 자동 체결 알림 배너·지정가 예약 카드·보유 1종목 표시",
                  page.locator("#fillAlertBanner").count() == 1 and page.locator("#pendingCard").count() == 1
                  and page.locator(".hold-card").count() == 1,
                  f"{page.locator('#fillAlertBanner').count()}/{page.locator('#pendingCard').count()}/{page.locator('.hold-card').count()}")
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
            # 매수 탭: 잠금 가격 + 시장가/지정가 토글
            go_tab(page, "buy")
            locked = page.inner_text("#buyPrice")
            check(f"[{tag}] 매수 탭: 시장가 고정 81,495원 · '시장가 체결 · 종가 12/24' · 시장가/지정가 토글",
                  "81,495원" in locked and "시장가 체결 · 종가 12/24" in locked
                  and page.locator('[data-act="order-mode"][data-mode="market"]').count() == 1
                  and page.locator('[data-act="order-mode"][data-mode="limit"]').count() == 1, locked[:160])
            if w == 390 and scheme == "light":
                page.screenshot(path=str(shots_dir / "verify-swing-paper-v110-local-buy.png"))
                go_tab(page, "summary")
                page.screenshot(path=str(shots_dir / "verify-swing-paper-v110-local-summary.png"), full_page=True)
            # 매도 시트: 고정 가격 + 시트 넘침/터치
            go_tab(page, "summary")
            page.click('.hold-card [data-act="sell-open"]')
            page.wait_for_timeout(200)
            sheet_ov = page.evaluate(OVERFLOW_JS)
            bad_sheet = page.evaluate(TOUCH_JS)
            sell_locked = page.inner_text("#sellPrice")
            check(f"[{tag}] 매도 시트: 81,495원 고정('시장가 체결 · 종가 12/24') · 입력칸 없음 · 시트 넘침 0 · 터치 ≥44px",
                  "81,495원" in sell_locked and "시장가 체결 · 종가 12/24" in sell_locked
                  and page.locator("input#sellPrice").count() == 0 and page.locator("[data-sell-price]").count() == 0
                  and sheet_ov["sw"] <= sheet_ov["iw"] and not sheet_ov["overflow"] and len(bad_sheet) == 0,
                  f"{sell_locked[:80]} | ov={str(sheet_ov)[:140]} | bad={str(bad_sheet)[:140]}")
            if w == 390 and scheme == "light":
                page.screenshot(path=str(shots_dir / "verify-swing-paper-v110-local-sell.png"))
            page.click('[data-act="sheet-close"]')
            page.wait_for_timeout(120)
            # 일지 태그
            go_tab(page, "journal")
            jtxt = page.inner_text("#panel-journal")
            check(f"[{tag}] 일지: 자동익절·자동손절 태그 표시",
                  "자동익절" in jtxt and "자동손절" in jtxt, jtxt[:200])
            check(f"[{tag}] 콘솔·페이지 오류 0", len(errs) == 0, str(errs[:2]))
            ctx.close()


def run_live(browser, base, real_prices):
    """C) 실측 prices.json — 히어로 배지·매수 탭 시장가 고정 배지가 실시세와 일치."""
    Handler.PRICES_FIXTURE_PATH = None
    typ, stamp = market_stamp(real_prices["items"])
    stale_any = any(bool(it.get("stale")) for it in real_prices["items"].values())
    expected_badge = stamp + (" · 지연" if stale_any else "")
    k200 = real_prices["items"]["069500"]
    k200_close = int(k200["close"])
    ctx = new_context(browser, 390, 844, "light")
    page = ctx.new_page()
    errs = []
    attach_errors(page, errs)
    open_app(page, base)
    check("[live] 히어로 시세 배지 = 실측 시세 기준", page.inner_text("#marketStamp").strip() == expected_badge,
          f"ui={page.inner_text('#marketStamp').strip()} expected={expected_badge}")
    go_tab(page, "buy")
    locked = page.inner_text("#buyPrice")
    exp_item_stamp = item_stamp(k200)
    check("[live] 매수 탭 시장가 고정 가격·배지 = 실측 현재가",
          f"{k200_close:,}원" in locked and f"시장가 체결 · {exp_item_stamp}" in locked,
          f"ui={locked[:120]} expected={k200_close:,}원 / 시장가 체결 · {exp_item_stamp}")
    check("[live] 매수 시세 스트립에 실측 현재가·기준 시각", f"{k200_close:,}원" in page.inner_text("#buyQuote"),
          page.inner_text("#buyQuote")[:160])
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
    extra_dir = pathlib.Path(args.extra) if args.extra else pathlib.Path(tempfile.mkdtemp(prefix="swing-shots-"))
    extra_dir.mkdir(parents=True, exist_ok=True)

    httpd, port = start_server(args.port)
    base = f"http://127.0.0.1:{port}"
    real_prices = json.loads((APP_DIR / "prices.json").read_text(encoding="utf-8"))
    base_fixture = build_close_fixture(real_prices)
    fixture_path = extra_dir / "prices-fixture-close.json"
    write_fixture(fixture_path, base_fixture)
    Handler.PRICES_FIXTURE_PATH = str(fixture_path)

    with sync_playwright() as p:
        browser = p.chromium.launch()
        flow_fixture = json.loads(json.dumps(base_fixture))
        run_flow(browser, base, flow_fixture, fixture_path, base_fixture)
        run_network_failure(browser, base, fixture_path, base_fixture)
        run_layout(browser, base, fixture_path, base_fixture, shots_dir)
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
