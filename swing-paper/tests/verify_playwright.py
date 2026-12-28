#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""100만 원 단기 스윙 모의일지 v1.0.1 — Playwright Chromium 검증 스크립트

서빙: 이 저장소 루트를 로컬 HTTP(127.0.0.1)로 열어 `/swing-paper/index.html`을 검사한다.
  · 핵심 흐름은 12/24 종가 기반 결정적 CLOSE 픽스처(prices.json을 12/24 종가·CLOSE로 되돌린 것)로 확인하고,
    마지막에 저장소의 실측 prices.json(장중 INTRADAY 또는 종가 CLOSE)으로 `장중`/`종가` 배지를 확인한다.
검사 항목:
  1) 360×800 · 390×844 · 1280×800 × 라이트/다크: 가로 넘침 0, 콘솔/페이지 오류 0, 터치 타겟 ≥44px, 탭바 1줄
  2) 핵심 흐름: 자동 종가(prices.json) 표시·수동 현재가 우선·타점 계산기·[2583] 복사·모의 매수/매도·복기 메모·
     손절/익절 원탭 체결·안전장치 배너·테마 전환·백업 내보내기/불러오기·오프라인 폴백
  3) 관찰 후보 · SNS 전략 기준(v1.0.1): 15종목 카드·전략 태그·이유·30만 이하/초과·필터 칩·접이식 범례·관찰 추가·계산기 적용
  4) 실측 prices.json: priceType(장중/종가) 배지·asOf 시각·상태 문구
  5) 미리보기 스크린샷: 390×844 라이트/다크 메인(요약) 화면 → --shots 경로
사용:
  LD_LIBRARY_PATH=... PLAYWRIGHT_BROWSERS_PATH=... python3 swing-paper/tests/verify_playwright.py --shots /workspace/downloads
"""
from __future__ import annotations

import argparse
import http.server
import json
import pathlib
import socketserver
import sys
import tempfile
import threading
import time
import urllib.parse
from datetime import datetime, timedelta, timezone

os_env_ok = True
try:
    from playwright.sync_api import sync_playwright
except Exception as e:  # pragma: no cover
    print("playwright를 불러오지 못했습니다:", e)
    sys.exit(2)

KST = timezone(timedelta(hours=9))
HERE = pathlib.Path(__file__).resolve().parent
APP_DIR = HERE.parent
REPO_ROOT = APP_DIR.parent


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
    """실측(장중/종가) prices.json에서 12/24 종가 기준의 결정적 CLOSE 픽스처를 만든다.
    지표·신호는 이미 완료 일봉(12/24)으로 계산돼 있으므로 그대로 두고, 표시 가격만 12/24 종가로 되돌린다."""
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


def start_server(port: int = 0):
    socketserver.TCPServer.allow_reuse_address = True
    httpd = socketserver.TCPServer(("127.0.0.1", port), Handler)
    threading.Thread(target=httpd.serve_forever, daemon=True).start()
    return httpd, httpd.server_address[1]


RESULTS: list[tuple[str, bool, str]] = []


def check(name: str, cond: bool, detail: str = ""):
    ok = bool(cond)
    RESULTS.append((name, ok, detail if not ok else ""))
    print(("PASS " if ok else "FAIL ") + name + ((" · " + str(detail)[:260]) if (detail and not ok) else ""), flush=True)


def demo_state(prices):
    """미리보기·요약 검증용 샘플 상태 (기본 관심종목은 manual price 0 → 12/24 종가 픽스처 사용)."""
    k200 = prices["items"]["069500"]["close"]      # 81,495
    kosdaq = prices["items"]["229200"]["close"]    # 11,690
    sam = prices["items"]["005930"]["close"]       # 183,900
    # 거래 1: KODEX 200 80,200 → 81,495 × 3 (ETF 수수료 0.01%, 거래세 0)
    t1_entry, t1_exit, q1 = 80200, k200, 3
    t1_fee_b = round(t1_entry * q1 * 0.0001)
    t1_fee_s = round(t1_exit * q1 * 0.0001)
    t1_net = t1_exit * q1 - t1_fee_s - (t1_entry * q1 + t1_fee_b)
    # 거래 2: 삼성전자 186,000 → 183,900 × 1 (개별주 수수료 0.01% + 거래세 0.20%)
    t2_entry, t2_exit, q2 = 186000, sam, 1
    t2_fee_b = round(t2_entry * q2 * 0.0001)
    t2_fee_s = round(t2_exit * q2 * 0.0001)
    t2_tax = round(t2_exit * q2 * 0.002)
    t2_net = t2_exit * q2 - t2_fee_s - t2_tax - (t2_entry * q2 + t2_fee_b)
    # 보유: KODEX 코스닥150 11,650 × 25 → 자동 종가 11,690로 평가
    p_entry, pq = 11650, 25
    p_fee = round(p_entry * pq * 0.0001)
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
        "positions": [
            {"id": "p1", "code": "229200", "name": "KODEX 코스닥150", "type": "ETF",
             "entryPrice": p_entry, "qty": pq, "entryAmount": p_entry * pq, "entryFee": p_fee,
             "currentPrice": p_entry, "priceManual": False,
             "openedAt": "2026-12-24T00:40:00.000Z", "openedDate": "2026-12-24", "memo": ""}
        ],
        "trades": [
            {"id": "t1", "code": "069500", "name": "KODEX 200", "type": "ETF",
             "entryPrice": t1_entry, "exitPrice": t1_exit, "qty": q1,
             "entryAmount": t1_entry * q1, "entryFee": t1_fee_b,
             "sellAmount": t1_exit * q1, "sellFee": t1_fee_s, "sellTax": 0,
             "netPnl": t1_net, "returnPct": t1_net / (t1_entry * q1 + t1_fee_b) * 100,
             "openedAt": "2026-12-22T00:30:00.000Z", "openedDate": "2026-12-22",
             "closedAt": "2026-12-23T05:10:00.000Z", "closedDate": "2026-12-23",
             "memo": "20일선 지지 확인 후 진입 → +5% 기준 넘어 종가에 정리"},
            {"id": "t2", "code": "005930", "name": "삼성전자", "type": "STOCK",
             "entryPrice": t2_entry, "exitPrice": t2_exit, "qty": q2,
             "entryAmount": t2_entry * q2, "entryFee": t2_fee_b,
             "sellAmount": t2_exit * q2, "sellFee": t2_fee_s, "sellTax": t2_tax,
             "netPnl": t2_net, "returnPct": t2_net / (t2_entry * q2 + t2_fee_b) * 100,
             "openedAt": "2026-12-23T01:05:00.000Z", "openedDate": "2026-12-23",
             "closedAt": "2026-12-24T05:20:00.000Z", "closedDate": "2026-12-24",
             "memo": "거래량 부족한데 들어감 — 진입 조건 다시 확인"},
        ],
    }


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
  return {t: b.textContent.trim(), top: Math.round(r.top*10)/10, h: Math.round(r.height*10)/10, w: Math.round(r.width*10)/10};
})
"""


def new_context(browser, width, height, scheme, timezone_id="Asia/Seoul", dsf=1):
    ctx = browser.new_context(viewport={"width": width, "height": height}, color_scheme=scheme,
                              locale="ko-KR", timezone_id=timezone_id, device_scale_factor=dsf)
    return ctx


def attach_errors(page, bucket):
    page.on("console", lambda m: bucket.append("console:" + m.text) if m.type == "error" else None)
    page.on("pageerror", lambda e: bucket.append("pageerror:" + str(e)))


def open_app(page, base):
    page.goto(base + "/swing-paper/index.html", wait_until="load")
    page.wait_for_selector("#panel-summary .hero-num", timeout=15000)
    # prices.json 로딩이 끝나 자동 종가 줄이 나타날 때까지 기다린다
    page.wait_for_function("() => { const el = document.querySelector('#panel-watchlist .auto-line'); return el && el.textContent && !el.textContent.includes('불러오는 중'); }", timeout=10000)


def run():
    ap = argparse.ArgumentParser()
    ap.add_argument("--shots", default="/workspace/downloads")
    ap.add_argument("--port", type=int, default=0)
    ap.add_argument("--extra", default="", help="추가 검증 스크린샷 저장 폴더(기본: 임시 폴더)")
    args = ap.parse_args()
    shots_dir = pathlib.Path(args.shots)
    shots_dir.mkdir(parents=True, exist_ok=True)
    if args.extra:
        extra_dir = pathlib.Path(args.extra)
        extra_dir.mkdir(parents=True, exist_ok=True)
    else:
        extra_dir = pathlib.Path(tempfile.mkdtemp(prefix="swing-shots-"))

    httpd, port = start_server(args.port)
    base = f"http://127.0.0.1:{port}"
    real_prices = json.loads((APP_DIR / "prices.json").read_text(encoding="utf-8"))
    prices = build_close_fixture(real_prices)
    fixture_path = extra_dir / "prices-fixture-close.json"
    fixture_path.write_text(json.dumps(prices, ensure_ascii=False), encoding="utf-8")
    Handler.PRICES_FIXTURE_PATH = str(fixture_path)

    with sync_playwright() as p:
        browser = p.chromium.launch()

        # ── 1) 뷰포트 × 테마: 렌더·넘침·터치 타겟·콘솔 오류 ──
        for (w, h) in [(360, 800), (390, 844), (1280, 800)]:
            for scheme in ["light", "dark"]:
                ctx = new_context(browser, w, h, scheme)
                page = ctx.new_page()
                errs = []
                attach_errors(page, errs)
                open_app(page, base)
                tag = f"{w}x{h} {scheme}"
                check(f"[{tag}] 시스템 테마 기본값 반영", page.evaluate("document.documentElement.dataset.theme") == scheme,
                      page.evaluate("document.documentElement.dataset.theme"))
                # 네 탭 모두 넘침 0 + 터치 44px + 콘솔 오류 0
                for tab in ["summary", "watchlist", "journal", "settings"]:
                    page.click(f'[data-act="tab"][data-tab="{tab}"]')
                    page.wait_for_timeout(120)
                    ov = page.evaluate(OVERFLOW_JS)
                    check(f"[{tag}] {tab} 가로 넘침 0", ov["sw"] <= ov["iw"] and ov["bsw"] <= ov["iw"] and not ov["overflow"], str(ov)[:240])
                    bad = page.evaluate(TOUCH_JS)
                    check(f"[{tag}] {tab} 터치 타겟 ≥44px", len(bad) == 0, str(bad)[:240])
                    trunc = page.evaluate(TRUNC_JS)
                    check(f"[{tag}] {tab} 글자 잘림(…) 0", len(trunc) == 0, str(trunc)[:240])
                tabs = page.evaluate(TABS_JS)
                check(f"[{tag}] 탭바 4개 1줄", len(tabs) == 4 and len({t["top"] for t in tabs}) == 1 and all(abs(t["h"] - 56) < 0.6 for t in tabs), str(tabs))
                check(f"[{tag}] 콘솔·페이지 오류 0", len(errs) == 0, str(errs)[:240])
                ctx.close()

        # ── 2) 핵심 흐름 (390×844 라이트) ──
        ctx = new_context(browser, 390, 844, "light")
        ctx.grant_permissions(["clipboard-read", "clipboard-write"], origin=base)
        page = ctx.new_page()
        errs = []
        attach_errors(page, errs)
        open_app(page, base)

        # 첫 화면 요약
        hero = page.inner_text("#panel-summary .hero-num")
        check("초기 요약: 현재 자산 1,000,000원", "1,000,000" in hero, hero)
        check("초기 요약: 검증 D+1", "D+1" in page.inner_text("#panel-summary"), page.inner_text("#panel-summary")[:120])
        check("초기 요약: 승률/손익비 –", page.inner_text("#panel-summary").count("–") >= 2)

        # 자동 종가 표시
        page.click('[data-act="tab"][data-tab="watchlist"]')
        page.wait_for_timeout(150)
        wl_text = page.inner_text("#panel-watchlist")
        check("워치리스트: 자동 종가 기준 배지", "종가 기준 12/24 15:30" in wl_text, wl_text[:200])
        check("워치리스트: KODEX 200 종가 81,495원 +0.88%", "81,495원" in wl_text and "+0.88%" in wl_text, wl_text[:300])
        check("워치리스트: SK하이닉스 종가 1,175,000원 -1.01%", "1,175,000원" in wl_text and "-1.01%" in wl_text)
        check("워치리스트: 기본 5종목", page.locator("article.wl-card").count() == 5, str(page.locator("article.wl-card").count()))
        # 가격 입력 전 계산기가 자동 종가로 채워졌는지 (KODEX 200 81,495 × 3주)
        check("계산기 기본값: 자동 종가 81,495 · 수량 3주", page.input_value("#calcPrice") == "81495" and page.input_value("#calcQty") == "3",
              page.input_value("#calcPrice") + "/" + page.input_value("#calcQty"))
        calc_text = page.inner_text("#calcDynamic")
        check("계산기: 손절 79,050 · 익절 85,570/87,200", all(x in calc_text for x in ["79,050원", "85,570원", "87,200원"]), calc_text[:260])
        check("계산기: ETF 왕복 비용 거래세 0", "거래세 0원" in calc_text, calc_text[:260])
        check("계산기: [2583] 복사 문구(+5%)", "KODEX 200 · 손절 79,050원 / 익절 85,570원" in calc_text, calc_text[:320])
        # +7% 전환 → 문구 변경
        page.click('[data-act="calc-tp"][data-pct="7"]')
        page.wait_for_timeout(80)
        check("계산기: +7% 전환 시 복사 문구", "KODEX 200 · 손절 79,050원 / 익절 87,200원" in page.inner_text("#calcDynamic"))
        # 복사 버튼 → 클립보드
        page.click('[data-act="calc-copy"]')
        page.wait_for_timeout(250)
        try:
            clip = page.evaluate("navigator.clipboard.readText()")
        except Exception as e:
            clip = "ERR:" + str(e)
        check("[2583] 복사 → 클립보드 일치", clip == "KODEX 200 · 손절 79,050원 / 익절 87,200원", clip)
        page.click('[data-act="calc-tp"][data-pct="5"]')

        # 종목 타입 전환(개별주) 시 거래세 반영
        page.click('[data-act="calc-type"][data-type="STOCK"]')
        page.wait_for_timeout(100)
        calc_stock = page.inner_text("#calcDynamic")
        # 81,495 × 3 = 244,485 → 매도 거래세 0.20% = 489원 (반올림)
        check("계산기: 개별주 전환 시 거래세 489원", "거래세 489원" in calc_stock, calc_stock[:260])
        page.click('[data-act="calc-type"][data-type="ETF"]')
        page.wait_for_timeout(80)

        # 수동 현재가 입력 → 수동 우선, 비우면 자동 종가 복귀
        page.fill("#wp-w1", "80000")
        page.wait_for_timeout(120)
        lv = page.inner_text("#wlv-w1")
        check("워치리스트: 수동 현재가 입력 시 수동 기준 계산", "기준 ·" not in lv and "종가" not in lv and "장중" not in lv and "손절 77,600" in lv, lv)
        check("워치리스트: 수동 값 저장", "80000" in page.input_value("#wp-w1"))
        page.fill("#wp-w1", "")
        page.wait_for_timeout(120)
        lv2 = page.inner_text("#wlv-w1")
        check("워치리스트: 수동 비우면 종가 기준 복귀", "종가 81,495 기준" in lv2, lv2)
        check("워치리스트: 계산기는 수동 입력과 별개", page.input_value("#calcPrice") == "81495")

        # 모의 매수 시트: 자동 종가 기본 참조
        page.locator("article.wl-card").filter(has_text="KODEX 200").locator('[data-act="watch-buy"]').click()
        page.wait_for_selector("#buyPrice")
        check("매수 시트: 자동 종가 81,495 프리필 · 3주", page.input_value("#buyPrice") == "81495" and page.input_value("#buyQty") == "3",
              page.input_value("#buyPrice") + "/" + page.input_value("#buyQty"))
        buy_txt = page.inner_text(".sheet-body")
        check("매수 시트: 종가 안내 문구", "종가 81,495원" in buy_txt and "종가 기준 12/24 15:30" in buy_txt, buy_txt[:260])
        check("매수 시트: 총 필요금액 244,509원", "244,509원" in page.inner_text("#buyPreview"), page.inner_text("#buyPreview")[:200])
        # 예산 초과 경고(비차단): 4주로 올리면 325,980원 > 300,000
        page.fill("#buyQty", "4")
        page.wait_for_timeout(100)
        pv = page.inner_text("#buyPreview")
        check("매수 시트: 30만 원 초과 경고 배지", "1회 예산 300,000원 초과" in pv and page.is_enabled("#buySubmit"), pv[:200])
        page.fill("#buyQty", "3")
        page.wait_for_timeout(100)
        page.click("#buySubmit")
        page.wait_for_timeout(200)
        check("매수 등록 → 시트 닫힘", page.locator("#sheetBackdrop.on").count() == 0)

        # 매매일지: 보유 포지션에 자동 종가 기준 평가
        page.click('[data-act="tab"][data-tab="journal"]')
        page.wait_for_timeout(150)
        jtxt = page.inner_text("#panel-journal")
        check("매매일지: 보유 포지션 1 · 종가 기준", "보유 포지션" in jtxt and "종가 기준" in jtxt and "81,495원" in jtxt, jtxt[:320])
        check("매매일지: 포지션 현재가 입력 = 자동 종가 81495", page.input_value("[data-cur-id]") == "81495", page.input_value("[data-cur-id]"))
        check("매매일지: 평가손익 0원", "0원 (0.0%)" in jtxt, jtxt[:320])

        # 수동 현재가 → 평가손익 갱신 + 종가 적용 버튼
        cur_input = page.locator("[data-cur-id]").first
        cur_input.fill("83000")
        cur_input.press("Enter")
        page.wait_for_timeout(150)
        # change 이벤트 강제(모바일 blur와 동일)
        cur_input.dispatch_event("change")
        page.wait_for_timeout(180)
        jtxt2 = page.inner_text("#panel-journal")
        check("매매일지: 현재가 수동 83,000 → 평가손익 +4,515원", "83000" in page.input_value("[data-cur-id]") and "+4,515원" in jtxt2, jtxt2[:320])
        check("매매일지: 수동 입력 후 참고 종가 + 종가 적용 버튼", "참고 종가" in jtxt2 and page.locator('[data-act="pos-apply-close"]').count() == 1)
        page.click('[data-act="pos-apply-close"]')
        page.wait_for_timeout(180)
        check("매매일지: 종가 적용 → 다시 종가 기준(평가손익 0원)", "종가 기준" in page.inner_text("#panel-journal") and page.locator('[data-act="pos-apply-close"]').count() == 0)

        # +5% 익절 원탭 체결 → 매도 시트 프리필·순수익·복기 메모
        page.click('[data-act="sell-open"][data-mode="tp5"]')
        page.wait_for_selector("#sellPrice")
        check("매도 시트: +5% 익절가 85,570 프리필", page.input_value("#sellPrice") == "85570", page.input_value("#sellPrice"))
        spv = page.inner_text("#sellPreview")
        # 85,570×3=256,710; 수수료 26; 거래세 0; 원금 244,509 → +12,175
        check("매도 시트: 실현 순수익 +12,175원 (+5.0%)", "+12,175원" in spv and "+5.0%" in spv, spv[:300])
        page.fill("#sellMemo", "5% 익절 규칙대로 마감")
        page.click("#sellSubmit")
        page.wait_for_timeout(200)

        # 요약: 실현 순수익·비용·승률
        page.click('[data-act="tab"][data-tab="summary"]')
        page.wait_for_timeout(150)
        stxt = page.inner_text("#panel-summary")
        check("요약: 누적 실현 순수익 +12,175원", "+12,175원" in stxt, stxt[:360])
        check("요약: 총 수수료·세금 50원 (매수 24 + 매도 26)", "50원" in stxt, stxt[:360])
        check("요약: 승률 100% · 거래 1회", "100%" in stxt and "1회" in stxt, stxt[:360])
        check("요약: 현재 자산 1,012,175원", "1,012,175" in stxt, page.inner_text("#panel-summary .hero-num"))
        check("요약: 3분할 게이지 — 1분할 0 / 300,000원", "0 / 300,000원" in stxt, stxt[:360])

        page.click('[data-act="tab"][data-tab="journal"]')
        page.wait_for_timeout(150)
        jtxt3 = page.inner_text("#panel-journal")
        check("매매일지: 거래 기록 +12,175원 + 복기 메모", "+12,175원" in jtxt3 and "5% 익절 규칙대로 마감" in jtxt3, jtxt3[:360])

        # 복기 메모 수정 시트
        page.click('[data-act="trade-open"]')
        page.wait_for_selector("#tradeMemo")
        check("복기 시트: 메모 프리필", "5% 익절 규칙대로 마감" in page.input_value("#tradeMemo"))
        page.fill("#tradeMemo", "익절 규칙 준수 — 다음에도 +5%에서 정리")
        page.click("#tradeSave")
        page.wait_for_timeout(180)
        check("복기 메모 저장 반영", "익절 규칙 준수" in page.inner_text("#panel-journal"))

        # 설정: 수수료 프리셋 0.0044% 전환 + 커스텀 입력
        page.click('[data-act="tab"][data-tab="settings"]')
        page.wait_for_timeout(150)
        page.click('[data-act="set-fee"][data-mode="prime"]')
        page.wait_for_timeout(150)
        sset = page.inner_text("#panel-settings")
        check("설정: 평생우대 0.0044% 적용 표시", "현재 적용: 0.0044%" in sset, sset[:300])
        page.fill("#setCustomFee", "0.015")
        page.locator("#setCustomFee").dispatch_event("change")
        page.wait_for_timeout(180)
        check("설정: 직접 입력 0.015% 적용", "현재 적용: 0.015%" in page.inner_text("#panel-settings"))
        page.click('[data-act="set-fee"][data-mode="basic"]')
        page.wait_for_timeout(120)

        # 테마 토글 + 저장
        theme_before = page.evaluate("document.documentElement.dataset.theme")
        page.click("#themeBtn")
        page.wait_for_timeout(120)
        theme_after = page.evaluate("document.documentElement.dataset.theme")
        check("테마 토글: 라이트→다크 전환", theme_before == "light" and theme_after == "dark", f"{theme_before}->{theme_after}")
        page.reload(wait_until="load")
        page.wait_for_selector("#panel-summary .hero-num")
        check("테마: 새로고침 후 다크 유지", page.evaluate("document.documentElement.dataset.theme") == "dark")
        # 시스템 테마로 복귀
        page.click('[data-act="tab"][data-tab="settings"]')
        page.click('[data-act="set-theme"][data-theme="system"]')
        page.wait_for_timeout(100)
        check("테마: 시스템 복귀(라이트)", page.evaluate("document.documentElement.dataset.theme") == "light")

        # 안전장치 배너: 한도를 현재 실현손익 이하로 임시 조정해 확인 (실현 +12,175원 → 한도 12,000원)
        page.fill("#setCircuit", "12000")
        page.locator("#setCircuit").dispatch_event("change")
        page.wait_for_timeout(180)
        check("안전장치: 실현 손익이 한도 이하 → 배너 없음 (+12,175 > -12,000)", page.locator("#banner.on").count() == 0)
        page.fill("#setCircuit", "50000")
        page.locator("#setCircuit").dispatch_event("change")
        page.wait_for_timeout(120)
        page.click('[data-act="set-circuit-5pct"]')
        page.wait_for_timeout(120)
        check("설정: 자본금 5% 버튼 → 50,000원", page.input_value("#setCircuit") == "50000")

        # 백업 내보내기
        with page.expect_download(timeout=10000) as dl_info:
            page.click('[data-act="export"]')
        dl = dl_info.value
        bpath = extra_dir / "backup.json"
        dl.save_as(str(bpath))
        bdata = json.loads(bpath.read_text(encoding="utf-8"))
        check("백업 내보내기: 파일명·형식", dl.suggested_filename.startswith("swing-paper-backup-") and bdata.get("app") == "swing-paper" and bdata.get("data", {}).get("trades", [None])[0].get("netPnl") == 12175)
        # 초기화 후 불러오기
        page.click('[data-act="reset"]')
        page.wait_for_timeout(100)
        page.click("#confirmBtn")
        page.wait_for_timeout(180)
        check("초기화: 거래 0 · 자산 1,000,000원", page.locator("#banner.on").count() == 0 and "1,000,000" in page.inner_text("#panel-summary .hero-num"))
        page.click('[data-act="tab"][data-tab="settings"]')
        page.set_input_files("#importFile", str(bpath))
        page.wait_for_timeout(250)
        page.click("#confirmBtn")
        page.wait_for_timeout(250)
        check("백업 불러오기: 거래·실현 손익 복원", "1,012,175" in page.inner_text("#panel-summary .hero-num") or page.locator("#toast.on").count() == 1)
        page.click('[data-act="tab"][data-tab="summary"]')
        page.wait_for_timeout(120)
        check("백업 불러오기 후 요약 복원", "+12,175원" in page.inner_text("#panel-summary") and "1,012,175" in page.inner_text("#panel-summary .hero-num"), page.inner_text("#panel-summary")[:240])

        # 잘못된 백업 파일 → 오류 안내(알림창 금지)
        badf = extra_dir / "bad.json"
        badf.write_text("{not json", encoding="utf-8")
        page.click('[data-act="tab"][data-tab="settings"]')
        page.set_input_files("#importFile", str(badf))
        page.wait_for_timeout(220)
        check("잘못된 백업: 오류 문구 표시", "읽지 못했어요" in page.inner_text("#toast") or "읽지 못했어요" in page.inner_text("#panel-settings"), page.inner_text("#toast"))

        check("핵심 흐름 콘솔·페이지 오류 0", len(errs) == 0, str(errs)[:260])

        # 추가 검증용 스크린샷
        page.screenshot(path=str(extra_dir / "summary-light.png"))
        page.click('[data-act="tab"][data-tab="watchlist"]')
        page.wait_for_timeout(150)
        page.screenshot(path=str(extra_dir / "watchlist-light.png"), full_page=True)
        page.click('[data-act="tab"][data-tab="journal"]')
        page.wait_for_timeout(150)
        page.screenshot(path=str(extra_dir / "journal-light.png"), full_page=True)
        ctx.close()

        # ── 3) 안전장치 배너 + 오프라인 종가 폴백 ──
        ctx = new_context(browser, 390, 844, "light")
        page = ctx.new_page()
        errs2 = []
        attach_errors(page, errs2)
        st = demo_state(prices)
        st["trades"] = [{
            "id": "tl", "code": "069500", "name": "KODEX 200", "type": "STOCK",
            "entryPrice": 10000, "exitPrice": 9700, "qty": 30,
            "entryAmount": 300000, "entryFee": 30, "sellAmount": 291000, "sellFee": 29, "sellTax": 582,
            "netPnl": -9641, "returnPct": -3.21,
            "openedAt": "2026-12-26T01:00:00.000Z", "openedDate": "2026-12-26",
            "closedAt": "2026-12-27T02:00:00.000Z", "closedDate": "2026-12-27", "memo": ""
        }]
        st["positions"] = []
        st["settings"]["circuitLimit"] = 9000
        ctx.add_init_script("localStorage.setItem('swing-paper-v1', %s);" % json.dumps(json.dumps(st, ensure_ascii=False)))
        open_app(page, base)
        check("안전장치: 실현 -9,641원 ≤ -9,000원 → 매매 중단 배너", page.locator("#banner.on").count() == 1 and "매매 중단 · 2주 복기" in page.inner_text("#banner"), page.inner_text("#banner")[:200])
        # 한도 20,000원으로 늘리면 배너 해제
        page.click('[data-act="tab"][data-tab="settings"]')
        page.fill("#setCircuit", "20000")
        page.locator("#setCircuit").dispatch_event("change")
        page.wait_for_timeout(200)
        check("안전장치: 한도 20,000원으로 변경 → 배너 해제", page.locator("#banner.on").count() == 0)
        check("배너 테스트 콘솔 오류 0", len(errs2) == 0, str(errs2)[:200])
        ctx.close()

        # 오프라인/누락 폴백: prices.json 요청 차단 → 첫 방문(캐시 없음)이면 안내, 캐시 있으면 캐시 사용
        ctx = new_context(browser, 390, 844, "light")
        page = ctx.new_page()
        errs3 = []
        attach_errors(page, errs3)
        page.route("**/prices.json", lambda route: route.abort())
        open_app(page, base)
        wtxt = page.inner_text("#panel-watchlist")
        check("오프라인 첫 방문: 종가 없음 안내(수동 입력 가능)", "불러올 수 없어요" in wtxt and page.locator("#wp-w1").is_enabled(), wtxt[:200])
        page.click('[data-act="tab"][data-tab="watchlist"]')
        page.wait_for_timeout(120)
        page.fill("#wp-w1", "81000")
        page.wait_for_timeout(120)
        check("오프라인: 수동 가격 입력으로 계산 동작", "손절 78,570" in page.inner_text("#wlv-w1"), page.inner_text("#wlv-w1"))
        # 콘솔 오류는 네트워크 차단에 따른 fetch 실패뿐인지 확인(앱 자체 pageerror 0)
        check("오프라인: 페이지 오류 0", not any(e.startswith("pageerror:") for e in errs3), str(errs3)[:200])
        ctx.close()

        # 오프라인 캐시: 방금 전 캐시를 심고 prices.json 차단 → 캐시 종가 표시
        ctx = new_context(browser, 390, 844, "light")
        ctx.add_init_script("localStorage.setItem('swing-paper-prices-v1', %s);" % json.dumps(json.dumps({
            "updatedAt": prices["updatedAt"], "source": prices["source"], "items": prices["items"]
        }, ensure_ascii=False)))
        page = ctx.new_page()
        page.route("**/prices.json", lambda route: route.abort())
        page.goto(base + "/swing-paper/index.html", wait_until="load")
        page.wait_for_selector("#panel-summary .hero-num")
        page.wait_for_timeout(300)
        page.click('[data-act="tab"][data-tab="watchlist"]')
        wtxt2 = page.inner_text("#panel-watchlist")
        check("오프라인 캐시: 저장된 종가 표시", "81,495원" in wtxt2 and "종가 기준 12/24 15:30" in wtxt2, wtxt2[:200])
        ctx.close()

        # ── 4) 관찰 후보 · SNS 전략 기준 (v1.0.1) ──
        ctx = new_context(browser, 390, 844, "light")
        page = ctx.new_page()
        errs_c = []
        attach_errors(page, errs_c)
        open_app(page, base)
        page.click('[data-act="tab"][data-tab="watchlist"]')
        page.wait_for_selector("#candSection")
        page.wait_for_timeout(200)

        f_items = prices["items"]
        exp_counts = {"all": 0, "pullback_ma20": 0, "rsi_rebound": 0, "vol_breakout": 0, "vb_watch": 0, "fit300k": 0}
        for code, it in f_items.items():
            exp_counts["all"] += 1
            if it.get("fits300k"):
                exp_counts["fit300k"] += 1
            for s in (it.get("signals") or []):
                exp_counts[s["id"]] = exp_counts.get(s["id"], 0) + 1

        check("관찰 후보: 전체 15종목 카드", page.locator("article.cand-card").count() == 15, str(page.locator("article.cand-card").count()))
        sec_text = page.inner_text("#candSection")
        check("관찰 후보: 제목·지표 기준일 12/24 종가", "관찰 후보 · SNS 전략 기준" in sec_text and "직전 거래일 (12/24) 종가 지표" in sec_text, sec_text[:240])
        check("관찰 후보: 1회 예산 30만·투자 권유 아님 안내", "1회 예산 30만 원" in sec_text and "투자 권유 아님" in sec_text, sec_text[:240])

        chips = page.evaluate("""() => Array.from(document.querySelectorAll('[data-act="cand-filter"]')).map(b => ({f: b.getAttribute('data-filter'), t: b.innerText.trim(), on: b.getAttribute('aria-pressed')}))""")
        chip_map = {c["f"]: c for c in chips}
        check("관찰 후보: 필터 칩 6개", len(chips) == 6 and all(k in chip_map for k in ["all", "pullback_ma20", "rsi_rebound", "vol_breakout", "vb_watch", "fit300k"]), str(chips))
        check("관찰 후보: 전체 칩 선택 상태", chip_map.get("all", {}).get("on") == "true", str(chip_map.get("all")))
        for fid in ["all", "pullback_ma20", "rsi_rebound", "vol_breakout", "vb_watch", "fit300k"]:
            check(f"관찰 후보: 칩 카운트 {fid}={exp_counts[fid]}", chip_map.get(fid, {}).get("t", "").endswith(str(exp_counts[fid])), chip_map.get(fid, {}).get("t", ""))

        first_code = page.locator("article.cand-card").first.get_attribute("data-cand")
        first_txt = page.locator("article.cand-card").first.inner_text()
        k200_fx = f_items["069500"]
        k200_pct = f"{k200_fx['changePct']:+.2f}%"
        check("관찰 후보: 1순위 KODEX 200 (신호 3개)", first_code == "069500", str(first_code))
        check("관찰 후보: 종목명·코드·ETF 배지", "KODEX 200" in first_txt and "069500" in first_txt and "ETF" in first_txt, first_txt[:160])
        check("관찰 후보: 12/24 종가·등락률", f"{k200_fx['close']:,}원" in first_txt and k200_pct in first_txt, first_txt[:200])
        check("관찰 후보: 30만 이하 OK 배지", "30만 이하 OK" in first_txt, first_txt[:160])
        check("관찰 후보: 종가 배지·시각(CLOSE 픽스처)", "종가" in first_txt and "종가 기준 12/24 15:30" in first_txt and "장중" not in first_txt, first_txt[:200])
        for label in ["20일선 눌림목", "RSI 반등", "고유동성 ETF"]:
            check(f"관찰 후보: 전략 태그 {label}", label in first_txt, first_txt[:260])
        for s in k200_fx["signals"]:
            check(f"관찰 후보: 이유 문구 {s['id']}", s["reason"] in first_txt, s["reason"])
        check("관찰 후보: 등록된 종목은 등록됨(비활성)", page.locator('article.cand-card[data-cand="069500"] button[disabled]').count() == 1 and "등록됨" in first_txt, first_txt[-60:])
        check("관찰 후보: 미등록 종목은 관찰 추가 버튼", page.locator('article.cand-card[data-cand="035420"] [data-act="cand-add"]').count() == 1)
        check("관찰 후보: 미등록 종목은 계산기 적용 버튼", page.locator('article.cand-card[data-cand="035420"] [data-act="cand-calc"]').count() == 1)

        sk_txt = page.locator('article.cand-card[data-cand="000660"]').inner_text()
        check("관찰 후보: SK하이닉스 30만 초과 (분할 불가)·매칭 없음", "30만 초과 (분할 불가)" in sk_txt and "지금은 매칭된 SNS 전략이 없어요" in sk_txt, sk_txt[:220])
        check("관찰 후보: 신호 0개 종목은 맨 뒤", page.locator("article.cand-card").last.get_attribute("data-cand") == "000660")
        hdc_txt = page.locator('article.cand-card[data-cand="005380"]').inner_text()
        check("관찰 후보: 현대차 거래량 돌파 + 30만 초과", "거래량 돌파" in hdc_txt and "30만 초과 (분할 불가)" in hdc_txt, hdc_txt[:260])
        ind_txt = page.locator('article.cand-card[data-cand="005930"]').inner_text()
        check("관찰 후보: 지표 요약 줄(20일선·RSI·거래량·참고 돌파가)", "20일선 183,990원" in ind_txt and "RSI" in ind_txt and "거래량" in ind_txt and "변동성 돌파 참고가" in ind_txt, ind_txt[:300])

        for fid, label in [("pullback_ma20", "20일선 눌림목"), ("rsi_rebound", "RSI 반등"), ("vol_breakout", "거래량 돌파"), ("vb_watch", "변동성 돌파")]:
            page.click(f'[data-act="cand-filter"][data-filter="{fid}"]')
            page.wait_for_timeout(120)
            n = page.locator("article.cand-card").count()
            codes_f = page.evaluate("""() => Array.from(document.querySelectorAll('article.cand-card')).map(a => a.getAttribute('data-cand'))""")
            has_pill = page.evaluate("""(label) => Array.from(document.querySelectorAll('article.cand-card')).every(a => Array.from(a.querySelectorAll('.sig-pill')).some(p => p.textContent.trim() === label))""", label)
            pressed = page.get_attribute(f'[data-act="cand-filter"][data-filter="{fid}"]', "aria-pressed")
            check(f"관찰 후보 필터 {fid}: {exp_counts[fid]}개 카드", n == exp_counts[fid], f"{n} vs {exp_counts[fid]} · {codes_f}")
            check(f"관찰 후보 필터 {fid}: 모든 카드에 '{label}' 태그", has_pill, str(codes_f))
            check(f"관찰 후보 필터 {fid}: 칩 선택 표시", pressed == "true", str(pressed))
        page.click('[data-act="cand-filter"][data-filter="fit300k"]')
        page.wait_for_timeout(120)
        n_fit = page.locator("article.cand-card").count()
        fit_txt = page.inner_text("#candSection")
        check("관찰 후보 필터 fit300k: 13개 · 30만 초과 없음", n_fit == exp_counts["fit300k"] and "30만 초과" not in fit_txt, f"{n_fit}, excess={'30만 초과' in fit_txt}")
        check("관찰 후보 필터 fit300k: 모든 카드 30만 이하 OK", page.locator("article.cand-card .badge.fit-ok").count() == n_fit)
        page.click('[data-act="cand-filter"][data-filter="all"]')
        page.wait_for_timeout(120)
        check("관찰 후보 필터 전체 복귀: 15개", page.locator("article.cand-card").count() == 15)

        # 전략 기준 접이식 범례
        check("관찰 후보: 접이식 전략 범례", page.locator("details.strat-legend").count() == 1)
        before_open = page.inner_text("details.strat-legend")
        check("관찰 후보: 범례 접힘 상태에선 공식 숨김", "래리 윌리엄스" not in before_open, before_open[:100])
        page.locator("details.strat-legend summary").click()
        page.wait_for_timeout(150)
        legend_txt = page.inner_text("details.strat-legend")
        check("관찰 후보: 범례 펼침 — SNS 4가지 기준", all(x in legend_txt for x in ["20일선 눌림목", "RSI(14) 과매도 반등", "거래량 급증 돌파", "변동성 돌파 (K=0.5)", "래리 윌리엄스"]), legend_txt[:320])
        check("관찰 후보: 범례 — 공식·면책", "시초가 + 전일 변동폭" in legend_txt and "과거 지표 기반 관찰 필터예요" in legend_txt and "투자 권유·수익 보장이 아니며" in legend_txt, legend_txt[:320])
        ov_legend = page.evaluate(OVERFLOW_JS)
        check("관찰 후보: 범례 펼침 후 가로 넘침 0", ov_legend["sw"] <= ov_legend["iw"] and not ov_legend["overflow"], str(ov_legend)[:200])

        # '관찰 추가' — 미등록 NAVER (035420) → 관심종목 6개 + 등록됨 전환
        page.locator('article.cand-card[data-cand="035420"] [data-act="cand-add"]').click()
        page.wait_for_timeout(200)
        wl_count = page.locator("article.wl-card").count()
        toast_txt = page.inner_text("#toast")
        st_after_add = page.evaluate("() => JSON.parse(localStorage.getItem('swing-paper-v1'))")
        check("관찰 추가: 관심종목 6개로 증가", wl_count == 6, str(wl_count))
        check("관찰 추가: 토스트 안내", "NAVER 관심종목에 추가했어요" in toast_txt, toast_txt)
        check("관찰 추가: localStorage watchlist에 035420", any(w.get("code") == "035420" for w in st_after_add.get("watchlist", [])), str([w.get("code") for w in st_after_add.get("watchlist", [])]))
        nav_card = page.locator('article.cand-card[data-cand="035420"]').inner_text()
        check("관찰 추가: 카드 버튼 '등록됨' 전환", page.locator('article.cand-card[data-cand="035420"] [data-act="cand-add"]').count() == 0 and "등록됨" in nav_card, nav_card[-60:])
        wl_text_new = page.inner_text("#panel-watchlist")
        check("관찰 추가: 관심종목 카드에 NAVER 종가 표시", "NAVER" in wl_text_new and f"{f_items['035420']['close']:,}원" in wl_text_new, wl_text_new[:260])

        # '계산기 적용' — 관심종목에 없는 미등록 후보 TIGER 미국나스닥100 (133690)
        cand_133 = f_items["133690"]
        page.click('[data-act="cand-filter"][data-filter="all"]')
        page.wait_for_timeout(120)
        page.locator('article.cand-card[data-cand="133690"] [data-act="cand-calc"]').click()
        page.wait_for_timeout(250)
        calc_price = page.input_value("#calcPrice")
        calc_qty = page.input_value("#calcQty")
        stock_sel = page.evaluate("() => { const s = document.getElementById('calcStock'); return s.options[s.selectedIndex] ? s.options[s.selectedIndex].textContent : ''; }")
        calc_txt = page.inner_text("#calcDynamic")
        exp_qty = int(300000 // cand_133["close"])
        check("계산기 적용: 133690 후보 가격·수량 프리필", calc_price == str(cand_133["close"]) and calc_qty == str(exp_qty), calc_price + "/" + calc_qty + f" (exp {cand_133['close']}/{exp_qty})")
        check("계산기 적용: 종목 선택 '관찰 후보' 표시", "TIGER 미국나스닥100" in stock_sel and "관찰 후보" in stock_sel, stock_sel)
        check("계산기 적용: ETF 거래세 0%", "거래세 0원" in calc_txt and "ETF" in calc_txt or "ETF · 세금 0%" in page.inner_text("#calcCard"), calc_txt[:220])
        exp_stop = int(cand_133["close"] * 0.97 + 0.5)
        exp_tp5 = int(cand_133["close"] * 1.05 + 0.5)
        check("계산기 적용: 손절 -3%·익절 +5% 계산 반영", f"{exp_stop:,}원" in calc_txt and f"{exp_tp5:,}원" in calc_txt, calc_txt[:260])
        check("관찰 후보 흐름 콘솔·페이지 오류 0", len(errs_c) == 0, str(errs_c)[:240])
        ctx.close()

        # 관찰 후보 + 범례 펼침: 360/390/1280 × 라이트/다크 넘침·터치·잘림·오류
        for (w, h) in [(360, 800), (390, 844), (1280, 800)]:
            for scheme in ["light", "dark"]:
                ctx2 = new_context(browser, w, h, scheme)
                pg = ctx2.new_page()
                e2 = []
                attach_errors(pg, e2)
                open_app(pg, base)
                pg.click('[data-act="tab"][data-tab="watchlist"]')
                pg.wait_for_selector("#candSection")
                pg.locator("details.strat-legend summary").click()
                pg.wait_for_timeout(120)
                ov = pg.evaluate(OVERFLOW_JS)
                bad = pg.evaluate(TOUCH_JS)
                trunc = pg.evaluate(TRUNC_JS)
                tag = f"{w}x{h} {scheme}"
                check(f"[{tag}] 관찰 후보+범례 가로 넘침 0", ov["sw"] <= ov["iw"] and ov["bsw"] <= ov["iw"] and not ov["overflow"], str(ov)[:240])
                check(f"[{tag}] 관찰 후보+범례 터치 ≥44px·글자 잘림 0", len(bad) == 0 and len(trunc) == 0, str(bad)[:140] + str(trunc)[:140])
                check(f"[{tag}] 관찰 후보+범례 콘솔·페이지 오류 0", len(e2) == 0, str(e2)[:200])
                ctx2.close()

        # ── 5) 실측 prices.json의 장중/종가 배지 (픽스처 해제) ──
        Handler.PRICES_FIXTURE_PATH = None
        real_type = (real_prices["items"].get("069500") or {}).get("priceType", "CLOSE")
        ctx = new_context(browser, 390, 844, "light")
        page = ctx.new_page()
        errs_r = []
        attach_errors(page, errs_r)
        open_app(page, base)
        page.click('[data-act="tab"][data-tab="watchlist"]')
        page.wait_for_selector("#candSection")
        page.wait_for_timeout(200)
        auto_txt = page.inner_text("#panel-watchlist .auto-line")
        k200_real = real_prices["items"]["069500"]
        k200_card = page.locator('article.wl-card').filter(has_text="KODEX 200").first.inner_text()
        k200_cand = page.locator('article.cand-card[data-cand="069500"]').inner_text()
        check("실측 시세: 상태줄 '평일 장중 15분 · 마감 16:05 자동 갱신'", "평일 장중 15분 · 마감 16:05 자동 갱신" in auto_txt, auto_txt)
        if real_type == "INTRADAY":
            as_of = k200_real.get("asOf") or ""
            try:
                dt = datetime.strptime(as_of, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=timezone.utc) + timedelta(hours=9)
                kst_label = f"{dt.month:02d}/{dt.day:02d} {dt.hour:02d}:{dt.minute:02d}"
            except Exception:
                kst_label = ""
            check("실측 시세: 장중 배지(상태줄·워치리스트·후보)", auto_txt.splitlines()[0] == "장중" and "장중" in k200_card and "장중" in k200_cand, auto_txt + " | " + k200_card[:100])
            check("실측 시세: 장중 기준 시각(asOf KST)", bool(kst_label) and f"장중 {kst_label} 기준" in auto_txt and f"장중 {kst_label} 기준" in k200_card and f"장중 {kst_label} 기준" in k200_cand, f"{kst_label} / {auto_txt} / {k200_card[:120]}")
            check("실측 시세: 워치리스트 종가 기준 배지 없음", "종가 기준" not in auto_txt and "종가 기준" not in k200_card, auto_txt + " | " + k200_card[:120])
        else:
            check("실측 시세: 종가 배지(상태줄·워치리스트·후보)", auto_txt.splitlines()[0] == "종가" and "종가 기준" in auto_txt and "종가 기준" in k200_card and "종가 기준" in k200_cand, auto_txt + " | " + k200_card[:120])
        check("실측 시세: KODEX 200 가격·등락률 반영", f"{k200_real['close']:,}원" in k200_card and f"{k200_real['changePct']:+.2f}%" in k200_card, k200_card[:200])
        missing_price = []
        for code, it in real_prices["items"].items():
            t = page.locator(f'article.cand-card[data-cand="{code}"]').inner_text()
            if f"{it['close']:,}원" not in t:
                missing_price.append(code)
        check("실측 시세: 후보 15종목 가격 일치", len(missing_price) == 0, str(missing_price))
        ov_r = page.evaluate(OVERFLOW_JS)
        check("실측 시세: 가로 넘침 0 · 콘솔 오류 0", ov_r["sw"] <= ov_r["iw"] and not ov_r["overflow"] and len(errs_r) == 0, str(ov_r)[:180] + str(errs_r)[:140])
        ctx.close()

        # ── 6) 미리보기 스크린샷 (390×844, 데모 상태) ──
        Handler.PRICES_FIXTURE_PATH = str(fixture_path)  # 미리보기는 12/24 종가 픽스처로
        st = demo_state(prices)
        init_js = "localStorage.setItem('swing-paper-v1', %s);" % json.dumps(json.dumps(st, ensure_ascii=False))
        for scheme in ["light", "dark"]:
            ctx = new_context(browser, 390, 844, scheme, dsf=2)
            ctx.add_init_script(init_js)
            page = ctx.new_page()
            errs4 = []
            attach_errors(page, errs4)
            page.goto(base + "/swing-paper/index.html", wait_until="load")
            page.wait_for_selector("#panel-summary .hero-num")
            page.wait_for_function("() => document.querySelector('#panel-summary .hero-num') && document.querySelector('#panel-summary .hero-num').textContent.includes('1,002,303')", timeout=10000)
            page.wait_for_timeout(500)
            out = shots_dir / f"preview-swing-paper-v101-{scheme}.png"
            page.screenshot(path=str(out))
            # 데모 상태 요약 수치 확인(라이트에서만)
            if scheme == "light":
                s = page.inner_text("#panel-summary")
                check("데모 요약: 현재 자산 1,002,303원", "1,002,303" in s, s[:240])
                check("데모 요약: 누적 실현 순수익 +1,332원", "+1,332원" in s, s[:300])
                check("데모 요약: 승률 50% · 평균 손익비 1.53", "50%" in s and "1.53" in s, s[:300])
                check("데모 요약: D+7 (첫 거래일 12/22 기준)", "D+7" in s, s[:160])
                check("데모 스크린샷 저장", out.exists() and out.stat().st_size > 20000, str(out))
                # 3분할 게이지 291,250 / 300,000
                check("데모 요약: 3분할 게이지 291,250 / 300,000원", "291,250 / 300,000원" in s, s[:360])
                # 다른 탭도 데모 스크린샷
                page.click('[data-act="tab"][data-tab="watchlist"]')
                page.wait_for_timeout(250)
                page.screenshot(path=str(extra_dir / "demo-watchlist-light.png"), full_page=True)
                page.click('[data-act="tab"][data-tab="journal"]')
                page.wait_for_timeout(250)
                page.screenshot(path=str(extra_dir / "demo-journal-light.png"), full_page=True)
            else:
                check("다크 스크린샷 저장", out.exists() and out.stat().st_size > 20000, str(out))
                check("다크 테마 변수 적용", page.evaluate("getComputedStyle(document.body).backgroundColor") == "rgb(16, 18, 22)",
                      page.evaluate("getComputedStyle(document.body).backgroundColor"))
            check(f"데모 {scheme} 콘솔 오류 0", len(errs4) == 0, str(errs4)[:240])
            ctx.close()

        browser.close()
    httpd.shutdown()

    passed = sum(1 for _, ok, _ in RESULTS if ok)
    failed = len(RESULTS) - passed
    print(f"\n===== {passed} passed / {failed} failed (total {len(RESULTS)}) =====")
    print("추가 스크린샷:", extra_dir)
    if failed:
        print("실패 목록:")
        for n, ok, d in RESULTS:
            if not ok:
                print(" -", n, "·", d)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(run())
