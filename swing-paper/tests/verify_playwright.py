#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""100만 원 단기 스윙 모의일지 v1.0.4 — Playwright Chromium 검증 스크립트

v1.0.4 변경: 요약 탭을 증권앱형 자산 대시보드로 개편 — ① 상단 자산 히어로 카드(총 평가자산·총 평가손익(세금·수수료 반영 청산 추정)·투자원금(매입금액)/주문가능 예수금·시세 기준 배지 `장중 HH:MM`/`종가 MM/DD`·`새로고침` 버튼),
② 보유 종목 카드(현재가·전일대비 등락·평가금액·평가손익(세금·수수료 반영 추정)·평균매수가×수량·손절↔현재가↔목표 미니 게이지·[2583] 자동주문·직접 매도),
③ 빈 계좌 CTA(`매수 탭에서 첫 모의 매수하기`) + `오늘 관찰 시세 TOP 3`, ④ 3분할 한도는 얇은 보조 바로 유지, ⑤ 매수 탭 시세 스트립에 전일대비 등락 금액 추가.
v1.0.3 변경: ① `내 목록` 카드 바로 삭제 + 토스트 `삭제됨 · 되돌리기`, ② `관찰 후보` 카드 `숨기기`(관심 없음) + 토스트 `숨김 처리됨 · 되돌리기`,
③ `설정` 탭 `숨긴 관찰 후보` 섹션(개별 `다시 보기` / `전체 복구`), 숨긴 종목은 후보 목록·필터 카운트·세그먼트 배지에서 즉시 제외.
v1.0.2: 워치리스트 탭을 `매수`(빠른 매수 + 손절·목표 계산기)와 `후보`(내 목록 / 관찰 후보 세그먼트)로 분리, 하단 탭 5개(요약·매수·후보·일지·설정).

서빙: 이 저장소 루트를 로컬 HTTP(127.0.0.1)로 열어 `/swing-paper/index.html`을 검사한다.
  · 핵심 흐름은 12/24 종가 기반 결정적 CLOSE 픽스처(prices.json을 12/24 종가·CLOSE로 되돌린 것)로 확인하고,
    마지막에 저장소의 실측 prices.json(장중 INTRADAY 또는 종가 CLOSE)으로 `장중`/`종가` 배지를 확인한다.
검사 항목:
  1) 360×800 · 390×844 · 1280×800 × 라이트/다크: 가로 넘침 0, 콘솔/페이지 오류 0, 터치 타겟 ≥44px, 탭바 5개 1줄
  2) 핵심 흐름: 하단 탭 5개 · 요약 · 매수 탭(종목 선택 16개·현재가 배지·빈 매수가 자동 적용·최대 수량·메모·모의 매수 등록·[2583] 복사·손절/목표 계산) ·
     후보 탭(내 목록/관찰 후보 세그먼트·수동 현재가·내 목록→매수하기·관찰 후보→매수하기 자동 채움·직전 선택 종목 기억) ·
     매매일지(손절/익절 원탭 체결·복기 메모) · 설정 · 테마 · 백업 내보내기/불러오기 · 안전장치 배너 · 오프라인 폴백
  3) 관찰 후보 · SNS 전략 기준: 15종목 카드·전략 태그·이유·30만 이하/초과·필터 칩 6개·접이식 범례·관찰 추가·등록됨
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


def candidate_counts(prices_obj, hidden_codes=()):
    """fixture 기준 6개 필터 칩의 기대 카운트(숨긴 코드 제외)."""
    hidden = set(hidden_codes)
    counts = {"all": 0, "pullback_ma20": 0, "rsi_rebound": 0, "vol_breakout": 0, "vb_watch": 0, "fit300k": 0}
    for code, it in prices_obj["items"].items():
        if code in hidden:
            continue
        counts["all"] += 1
        if it.get("fits300k"):
            counts["fit300k"] += 1
        for s in (it.get("signals") or []):
            if s.get("id") in counts:
                counts[s["id"]] += 1
    return counts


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
  return {t: b.textContent.trim(), tab: b.getAttribute('data-tab'), top: Math.round(r.top*10)/10, h: Math.round(r.height*10)/10, w: Math.round(r.width*10)/10};
})
"""


def new_context(browser, width, height, scheme, timezone_id="Asia/Seoul", dsf=1):
    return browser.new_context(viewport={"width": width, "height": height}, color_scheme=scheme,
                              locale="ko-KR", timezone_id=timezone_id, device_scale_factor=dsf)


def attach_errors(page, bucket):
    page.on("console", lambda m: bucket.append("console:" + m.text) if m.type == "error" else None)
    page.on("pageerror", lambda e: bucket.append("pageerror:" + str(e)))


def open_app(page, base):
    page.goto(base + "/swing-paper/index.html", wait_until="load")
    page.wait_for_selector("#panel-summary .hero-num", timeout=15000)
    # prices.json 로딩이 끝나 후보 탭 상태줄이 바뀔 때까지 기다린다
    page.wait_for_function("() => { const el = document.querySelector('#panel-candidates .auto-line'); return el && el.textContent && !el.textContent.includes('불러오는 중'); }", timeout=10000)


def selected_option_text(page, sel):
    return page.evaluate("(id) => { const s = document.getElementById(id); return s && s.options[s.selectedIndex] ? s.options[s.selectedIndex].textContent : ''; }", sel)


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

        # ── 1) 뷰포트 × 테마: 렌더·넘침·터치 타겟·콘솔 오류·탭바 5개 ──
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
                # 다섯 탭 모두 넘침 0 + 터치 44px + 잘림 0 + 콘솔 오류 0
                for tab in TAB_ORDER:
                    page.click(f'[data-act="tab"][data-tab="{tab}"]')
                    page.wait_for_timeout(120)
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

        # ── v1.0.4: 빈 계좌 요약 히어로 · 3분할 보조 바 · CTA · TOP 3 · 새로고침 ──
        hero_card = page.inner_text("#heroCard")
        check("v1.0.4 히어로: 총 평가자산 1,000,000원 · 총 평가손익 0원 (0.00%)",
              all(x in hero_card for x in ["총 평가자산", "총 평가손익", "0원", "(0.00%)"]), hero_card[:260])
        check("v1.0.4 히어로: 세금·수수료 반영 실제 청산 추정 기준 · 투자원금(매입금액) 0원 · 주문가능 예수금 1,000,000원",
              "세금·수수료 반영 실제 청산 추정 기준" in hero_card and "투자원금 (매입금액)" in hero_card
              and "주문가능 예수금" in hero_card and "1,000,000원" in hero_card, hero_card[:320])
        check("v1.0.4 히어로: 시세 기준 배지 '종가 12/24' · 새로고침 버튼",
              page.inner_text("#marketStamp").strip() == "종가 12/24" and page.locator('[data-act="refresh-prices"]').count() == 1
              and "새로고침" in page.inner_text("#refreshBtn"), page.inner_text("#marketStamp") + " / " + page.inner_text("#refreshBtn"))
        check("v1.0.4 히어로: 무료 자동 갱신·모의투자 안내 문구",
              "무료 자동 갱신(GitHub Actions, 장중 15분 주기 · 혼잡 시 지연 가능) · 모의투자" in hero_card, hero_card[-160:])
        split_bar = page.inner_text(".split-bar")
        check("v1.0.4 3분할 한도 얇은 보조 바: 30만 · 30만 · 현금 40만 · 1분할 0 / 300,000원",
              "3분할 한도" in split_bar and "30만 · 30만 · 현금 40만" in split_bar and "1분할 0 / 300,000원" in split_bar
              and page.locator(".gauge.thin").count() == 1, split_bar[:240])
        empty_txt = page.inner_text("#holdEmpty")
        check("v1.0.4 빈 계좌: 첫 모의 매수 CTA + 오늘 관찰 시세 TOP 3",
              "매수 탭에서 첫 모의 매수하기" in empty_txt and "오늘 관찰 시세 TOP 3" in empty_txt
              and page.locator(".top3-row").count() == 3, empty_txt[:300])
        top_rows = page.evaluate("() => Array.from(document.querySelectorAll('.top3-row')).map(r => r.getAttribute('data-top-code'))")
        check("v1.0.4 빈 계좌 TOP 3: KODEX 200 · 삼성전자 · SK하이닉스", top_rows == ["069500", "005930", "000660"], str(top_rows))
        k200_fx = prices["items"]["069500"]
        top0 = page.locator('.top3-row[data-top-code="069500"]').inner_text()
        check("v1.0.4 TOP 3 첫 줄: KODEX 200 종가 81,495원 · 전일대비 +710원 (+0.88%)",
              f"{k200_fx['close']:,}원" in top0 and f"{k200_fx['change']:+,}원" in top0 and f"{k200_fx['changePct']:+.2f}%" in top0, top0)
        burst_urls = []
        page.on("request", lambda r: burst_urls.append(r.url) if "prices.json?t=" in r.url else None)
        page.click('[data-act="refresh-prices"]')
        page.wait_for_timeout(600)
        check("v1.0.4 새로고침: prices.json?t= 캐시 버스트 재조회 + 완료 토스트",
              any("prices.json?t=" in u for u in burst_urls) and "시세 새로고침 완료" in page.inner_text("#toast"),
              str(burst_urls) + " / " + page.inner_text("#toast"))
        page.click('#holdEmpty [data-act="go-buy-empty"]')
        page.wait_for_timeout(150)
        check("v1.0.4 빈 계좌 CTA → 매수 탭 이동", page.get_attribute('[data-act="tab"][data-tab="buy"]', "aria-selected") == "true")
        page.click('[data-act="tab"][data-tab="summary"]')
        page.wait_for_timeout(150)

        # ── 2a) 매수 탭: 종목 선택·현재가·빠른 매수 입력 폼·계산기 ──
        page.click('[data-act="tab"][data-tab="buy"]')
        page.wait_for_timeout(150)
        check("매수 탭: 기본 선택 KODEX 200 · ETF", "KODEX 200" in selected_option_text(page, "buyStock") and "ETF" in selected_option_text(page, "buyStock"), selected_option_text(page, "buyStock"))
        opt_count = page.evaluate("() => document.getElementById('buyStock').options.length")
        opt_texts = page.evaluate("() => Array.from(document.getElementById('buyStock').options).map(o => o.textContent)")
        check("매수 탭: 종목 선택지 = 내 목록 5 + 관찰 후보 10 + 직접 입력 1 (16개)", opt_count == 16 and any("관찰 후보" in t for t in opt_texts) and any("직접 입력" in t for t in opt_texts), f"{opt_count} · {opt_texts[:3]}")
        check("매수 탭: 매수가·수량 자동 프리필(81,495 × 3주)", page.input_value("#buyPrice") == "81495" and page.input_value("#buyQty") == "3",
              page.input_value("#buyPrice") + "/" + page.input_value("#buyQty"))
        check("매수 탭: 매수가 placeholder '비우면 … 자동'", "비우면 81,495원 자동" in page.get_attribute("#buyPrice", "placeholder"), page.get_attribute("#buyPrice", "placeholder"))
        quote = page.inner_text("#buyQuote")
        check("매수 탭 현재가: 종가 배지·81,495원·+0.88%·종가 기준 12/24 15:30", all(x in quote for x in ["종가", "81,495원", "+0.88%", "종가 기준 12/24 15:30"]), quote[:260])
        check("매수 탭 안내: ETF 거래세 0%·수수료 0.01%·1회 예산 300,000원·보유 현금 1,000,000원",
              all(x in quote for x in ["ETF · 매도 거래세 0%", "수수료 0.01%", "1회 예산 300,000원", "보유 현금 1,000,000원"]), quote[:320])
        check("매수 탭: 1회 예산 300,000원 표시(카드 상단)", "1회 예산 300,000원" in page.inner_text("#buyCard .card-head"), page.inner_text("#buyCard .card-head"))
        pv = page.inner_text("#buyPreview")
        check("빠른 매수 미리보기: 244,485원 + 수수료 24원 = 총 244,509원", all(x in pv for x in ["244,485원", "24원", "244,509원"]), pv[:220])
        check("빠른 매수 미리보기: 손절 79,050 · 목표 85,570 / 87,200원", "손절 79,050원 · 목표 85,570 / 87,200원" in pv, pv[:260])
        check("매수 탭: 최대 수량 버튼 · 예산 힌트", page.locator('[data-act="buy-max"]').count() == 1 and "1회 예산 300,000원 기준 최대 3주" in page.inner_text("#buyBudgetHint"), page.inner_text("#buyBudgetHint"))
        check("매수 탭: 메모 한 줄 입력칸", page.locator("#buyMemo").count() == 1 and page.input_value("#buyMemo") == "")

        calc_text = page.inner_text("#calcDynamic")
        check("계산기: 손절 79,050 · 목표 85,570/87,200", all(x in calc_text for x in ["79,050원", "85,570원", "87,200원"]), calc_text[:260])
        check("계산기: ETF 왕복 비용 거래세 0", "거래세 0원" in calc_text, calc_text[:260])
        check("계산기: [2583] 복사 문구(+5%)", "KODEX 200 · 손절 79,050원 / 익절 85,570원" in calc_text, calc_text[:320])
        page.click('[data-act="calc-tp"][data-pct="7"]')
        page.wait_for_timeout(80)
        check("계산기: +7% 전환 시 복사 문구", "KODEX 200 · 손절 79,050원 / 익절 87,200원" in page.inner_text("#calcDynamic"))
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
        check("계산기: 개별주 전환 시 거래세 489원", "거래세 489원" in calc_stock, calc_stock[:260])
        check("매수 탭: 개별주 전환 시 안내 문구 갱신", "개별주 · 매도 거래세 0.20%" in page.inner_text("#buyQuote"), page.inner_text("#buyQuote")[:220])
        page.click('[data-act="calc-type"][data-type="ETF"]')
        page.wait_for_timeout(80)

        # 매수가 비우면 현재가/종가 자동 적용
        page.fill("#buyPrice", "")
        page.wait_for_timeout(120)
        pv_auto = page.inner_text("#buyPreview")
        check("매수가 비움 → 자동 종가 81,495원 적용 안내", "현재가 81,495원을 자동 적용했어요" in pv_auto and "244,509원" in pv_auto, pv_auto[:260])
        check("매수가 비움 → 계산기·수량 유지(79,050 / 3주)", "79,050원" in page.inner_text("#calcDynamic") and page.input_value("#buyQty") == "3")
        # 다른 매수가 입력 → 수량 자동 재계산
        page.fill("#buyPrice", "80000")
        page.wait_for_timeout(120)
        pv_80 = page.inner_text("#buyPreview")
        check("매수가 80,000 입력 → 매수금액 240,000·총 240,024원", "240,000원" in pv_80 and "240,024원" in pv_80, pv_80[:220])
        page.fill("#buyPrice", "")
        page.wait_for_timeout(120)
        check("매수가 다시 비움 → 자동 종가 복귀(244,509원)", "244,509원" in page.inner_text("#buyPreview") and "자동 적용" in page.inner_text("#buyPreview"))

        # 최대 수량 자동 채우기 버튼
        page.fill("#buyQty", "1")
        page.wait_for_timeout(100)
        page.click('[data-act="buy-max"]')
        page.wait_for_timeout(120)
        check("최대 수량 버튼 → 30만 이하 최대 3주", page.input_value("#buyQty") == "3" and "최대 3주" in page.inner_text("#toast"), page.input_value("#buyQty") + " / " + page.inner_text("#toast"))

        # 1회 예산 초과 경고(비차단): 4주 → 325,980원 > 300,000
        page.fill("#buyQty", "4")
        page.wait_for_timeout(100)
        pv_over = page.inner_text("#buyPreview")
        check("빠른 매수: 30만 원 초과 경고 배지(등록 가능)", "1회 예산 300,000원 초과" in pv_over and page.is_enabled('[data-act="buy-submit"]'), pv_over[:240])
        page.fill("#buyQty", "3")
        page.wait_for_timeout(100)

        # 메모 한 줄 + 모의 매수 등록(탭 안에서 즉시)
        page.fill("#buyMemo", "20일선 지지 확인 후 진입")
        page.wait_for_timeout(80)
        page.click('[data-act="buy-submit"]')
        page.wait_for_timeout(220)
        check("모의 매수 등록: 시트 없이 탭에서 즉시 등록 · 토스트", page.locator("#sheetBackdrop.on").count() == 0 and "모의 매수 등록 · 244,485원" in page.inner_text("#toast"), page.inner_text("#toast"))
        st_after_buy = page.evaluate("() => JSON.parse(localStorage.getItem('swing-paper-v1'))")
        pos0 = (st_after_buy.get("positions") or [{}])[0]
        check("모의 매수 등록: localStorage 포지션(069500·81,495×3·수수료 24·메모)",
              len(st_after_buy.get("positions", [])) == 1 and pos0.get("code") == "069500" and pos0.get("name") == "KODEX 200"
              and pos0.get("entryPrice") == 81495 and pos0.get("qty") == 3 and pos0.get("entryFee") == 24
              and pos0.get("entryAmount") == 244485 and pos0.get("memo") == "20일선 지지 확인 후 진입", str(pos0)[:240])
        check("모의 매수 등록 후 메모 초기화", page.input_value("#buyMemo") == "")
        page.click('[data-act="tab"][data-tab="summary"]')
        page.wait_for_timeout(150)
        stxt0 = page.inner_text("#panel-summary")
        check("요약 반영: 현재 자산 999,976원 · 보유 원금 244,509원 · 평가손익 0원",
              "999,976" in page.inner_text("#panel-summary .hero-num") and "244,509원" in stxt0 and "0원" in stxt0, stxt0[:360])
        check("요약 반영: 3분할 1분할 244,485 / 300,000원", "244,485 / 300,000원" in stxt0, stxt0[:360])
        # ── v1.0.4: 모의 매수 직후 보유 종목 카드 (수익 0 · 매도 비용 반영 추정 -48원) ──
        hcard = page.locator('article.hold-card[data-hold]').first.inner_text()
        check("v1.0.4 보유 종목 카드: KODEX 200 · ETF · 069500 · 현재가 81,495원 · 전일대비 +710원 (+0.88%)",
              all(x in hcard for x in ["KODEX 200", "ETF", "069500", "81,495원", "+710원 (+0.88%)"]), hcard[:240])
        check("v1.0.4 보유 종목 카드: 평가금액 244,485원 · 평가손익 -48원 · -0.02% (세금·수수료 반영 추정)",
              "평가금액" in hcard and "244,485원" in hcard and "평가손익 · 세금·수수료 반영 추정" in hcard
              and "-48원" in hcard and "-0.02%" in hcard, hcard[:320])
        check("v1.0.4 보유 종목 카드: 평균매수가 1주 81,495원 × 3주 · 미니 게이지 · [2583] 자동주문 · 직접 매도",
              "내 평균매수가 1주 81,495원 × 3주" in hcard and page.locator('article.hold-card .pg-track').count() == 1
              and "[2583] 자동주문" in hcard and "손절 -3% 79,050원" in hcard and "목표 +5% 85,570" in hcard
              and page.locator('article.hold-card [data-act="sell-open"]').count() == 1, hcard[-260:])
        hero_after = page.inner_text("#heroCard")
        check("v1.0.4 히어로 반영: 총 평가손익 -48원 (-0.01%) · 투자원금 244,509원 · 주문가능 예수금 755,491원",
              "-48원" in hero_after and "(-0.01%)" in hero_after and "244,509원" in hero_after
              and "755,491원" in hero_after, hero_after[:300])

        # ── 2b) 후보 탭 — 세그먼트(내 목록 / 관찰 후보) ──
        page.click('[data-act="tab"][data-tab="candidates"]')
        page.wait_for_timeout(150)
        seg_state = page.evaluate("""() => Array.from(document.querySelectorAll('[data-act="cand-seg"]')).map(b => ({seg: b.getAttribute('data-seg'), t: b.textContent.trim(), on: b.getAttribute('aria-pressed')}))""")
        check("후보 탭: 세그먼트 2개(내 목록 5 / 관찰 후보 15) · 기본 내 목록",
              len(seg_state) == 2 and seg_state[0]["t"] == "내 목록 5" and seg_state[1]["t"] == "관찰 후보 15"
              and seg_state[0]["on"] == "true" and seg_state[1]["on"] == "false", str(seg_state))
        wl_text = page.inner_text("#panel-candidates")
        check("후보 탭: 자동 종가 상태줄(평일 장중 15분 · 마감 16:05 자동 갱신)", "평일 장중 15분 · 마감 16:05 자동 갱신" in wl_text and "종가 기준 12/24 15:30" in wl_text, wl_text[:220])
        check("내 목록: 기본 5종목 카드", page.locator("article.wl-card").count() == 5, str(page.locator("article.wl-card").count()))
        k200_card = page.locator("article.wl-card").filter(has_text="KODEX 200").first.inner_text()
        check("내 목록: KODEX 200 종가 81,495원 +0.88% · 보유 3주", "81,495원" in k200_card and "+0.88%" in k200_card and "보유 3주" in k200_card and "종가 기준 12/24 15:30" in k200_card, k200_card[:260])
        sk_card = page.locator("article.wl-card").filter(has_text="SK하이닉스").first.inner_text()
        check("내 목록: SK하이닉스 종가 1,175,000원 -1.01%", "1,175,000원" in sk_card and "-1.01%" in sk_card, sk_card[:200])
        check("후보 탭: 계산기 카드 제거(매수 탭으로 이동)", page.locator("#panel-candidates #calcCard").count() == 0)
        check("내 목록 카드: 매수하기 버튼 5개 · 타점 계산 버튼 제거",
              page.locator('#panel-candidates [data-act="watch-buy"]').count() == 5 and page.locator('#panel-candidates [data-act="watch-calc"]').count() == 0)
        buy_txts = page.evaluate("""() => Array.from(document.querySelectorAll('#panel-candidates [data-act="watch-buy"]')).map(b => b.textContent.trim())""")
        check("내 목록 카드: 버튼 라벨 '매수하기'", all(t == "매수하기" for t in buy_txts), str(buy_txts))

        # 수동 현재가 입력 → 수동 우선, 비우면 자동 종가 복귀
        page.fill("#wp-w1", "80000")
        page.wait_for_timeout(120)
        lv = page.inner_text("#wlv-w1")
        check("내 목록: 수동 현재가 입력 시 수동 기준 계산", "기준 ·" not in lv and "종가" not in lv and "장중" not in lv and "손절 77,600" in lv, lv)
        check("내 목록: 수동 값 저장", "80000" in page.input_value("#wp-w1"))
        page.fill("#wp-w1", "")
        page.wait_for_timeout(120)
        lv2 = page.inner_text("#wlv-w1")
        check("내 목록: 수동 비우면 종가 기준 복귀", "종가 81,495 기준" in lv2, lv2)

        # 내 목록 → 매수하기: 매수 탭으로 이동 + 종목·현재가 자동 채움
        page.locator("article.wl-card").filter(has_text="KODEX 코스닥150").locator('[data-act="watch-buy"]').click()
        page.wait_for_timeout(220)
        check("내 목록 매수하기 → 매수 탭 이동", page.get_attribute('[data-act="tab"][data-tab="buy"]', "aria-selected") == "true")
        kosdaq_fx = prices["items"]["229200"]
        check("내 목록 매수하기 → 종목·현재가·수량 자동 채움(11,690 × 25)",
              "KODEX 코스닥150" in selected_option_text(page, "buyStock")
              and page.input_value("#buyPrice") == str(kosdaq_fx["close"])
              and page.input_value("#buyQty") == str(int(300000 // kosdaq_fx["close"])),
              selected_option_text(page, "buyStock") + " / " + page.input_value("#buyPrice") + " / " + page.input_value("#buyQty"))
        check("내 목록 매수하기 → 현재가 배지 11,690원·종가 기준", "11,690원" in page.inner_text("#buyQuote") and "종가 기준 12/24 15:30" in page.inner_text("#buyQuote"), page.inner_text("#buyQuote")[:200])
        check("직전 선택 종목 기억(swing-paper-ui-v1 lastStock)", page.evaluate("() => JSON.parse(localStorage.getItem('swing-paper-ui-v1') || '{}').lastStock") == "w2",
              page.evaluate("() => localStorage.getItem('swing-paper-ui-v1')"))
        check("후보 → 매수 이동 토스트", "매수 탭에서 열었어요" in page.inner_text("#toast"), page.inner_text("#toast"))

        # ── 2c) 관찰 후보 세그먼트 (v1.0.1 기능 유지) ──
        page.click('[data-act="tab"][data-tab="candidates"]')
        page.wait_for_timeout(120)
        page.click('[data-act="cand-seg"][data-seg="candidates"]')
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
        check("관찰 후보: 모든 카드에 매수하기 버튼(15개)", page.locator('article.cand-card [data-act="cand-buy"]').count() == 15, str(page.locator('article.cand-card [data-act="cand-buy"]').count()))
        cbuy_txts = page.evaluate("""() => Array.from(document.querySelectorAll('article.cand-card [data-act="cand-buy"]')).map(b => b.textContent.trim())""")
        check("관찰 후보: 카드 버튼 라벨 '매수하기' · 기존 계산기 적용 제거", all(t == "매수하기" for t in cbuy_txts) and page.locator('[data-act="cand-calc"]').count() == 0, str(cbuy_txts[:3]))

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
        toast_txt = page.inner_text("#toast")
        st_after_add = page.evaluate("() => JSON.parse(localStorage.getItem('swing-paper-v1'))")
        check("관찰 추가: 토스트 안내", "NAVER 관심종목에 추가했어요" in toast_txt, toast_txt)
        check("관찰 추가: localStorage watchlist에 035420", any(w.get("code") == "035420" for w in st_after_add.get("watchlist", [])), str([w.get("code") for w in st_after_add.get("watchlist", [])]))
        nav_card = page.locator('article.cand-card[data-cand="035420"]').inner_text()
        check("관찰 추가: 카드 버튼 '등록됨' 전환", page.locator('article.cand-card[data-cand="035420"] [data-act="cand-add"]').count() == 0 and "등록됨" in nav_card, nav_card[-60:])
        seg_labels = page.evaluate("""() => Array.from(document.querySelectorAll('[data-act="cand-seg"]')).map(b => b.textContent.trim())""")
        check("관찰 추가: 세그먼트 카운트 갱신(내 목록 6 / 관찰 후보 15)", seg_labels == ["내 목록 6", "관찰 후보 15"], str(seg_labels))
        page.click('[data-act="cand-seg"][data-seg="mine"]')
        page.wait_for_timeout(150)
        wl_text_new = page.inner_text("#panel-candidates")
        nav_wl = page.locator("article.wl-card").filter(has_text="NAVER").first.inner_text()
        check("관찰 추가: 내 목록 6종목 + NAVER 카드에 종가 표시", page.locator("article.wl-card").count() == 6 and "NAVER" in nav_wl and f"{f_items['035420']['close']:,}원" in nav_wl, nav_wl[:220])
        check("내 목록: NAVER 카드에 매수하기 버튼", page.locator("article.wl-card").filter(has_text="NAVER").locator('[data-act="watch-buy"]').count() == 1)

        # 관찰 후보 → 매수하기: 미등록 후보 TIGER 미국나스닥100 (133690) → 매수 탭 자동 채움
        page.click('[data-act="cand-seg"][data-seg="candidates"]')
        page.wait_for_timeout(150)
        cand_133 = f_items["133690"]
        page.locator('article.cand-card[data-cand="133690"] [data-act="cand-buy"]').click()
        page.wait_for_timeout(250)
        calc_price = page.input_value("#buyPrice")
        calc_qty = page.input_value("#buyQty")
        stock_sel = selected_option_text(page, "buyStock")
        calc_txt = page.inner_text("#calcDynamic")
        exp_qty = int(300000 // cand_133["close"])
        check("관찰 후보 매수하기 → 매수 탭 이동", page.get_attribute('[data-act="tab"][data-tab="buy"]', "aria-selected") == "true")
        check("관찰 후보 매수하기 → 가격·수량 프리필", calc_price == str(cand_133["close"]) and calc_qty == str(exp_qty), calc_price + "/" + calc_qty + f" (exp {cand_133['close']}/{exp_qty})")
        check("관찰 후보 매수하기 → 종목 선택 '관찰 후보' 표시", "TIGER 미국나스닥100" in stock_sel and "관찰 후보" in stock_sel, stock_sel)
        check("관찰 후보 매수하기 → ETF 거래세 0% 계산 반영", ("거래세 0원" in calc_txt) and ("ETF · 매도 거래세 0%" in page.inner_text("#buyQuote")), calc_txt[:220])
        exp_stop = int(cand_133["close"] * 0.97 + 0.5)
        exp_tp5 = int(cand_133["close"] * 1.05 + 0.5)
        check("관찰 후보 매수하기 → 손절 -3%·목표 +5% 계산 반영", f"{exp_stop:,}원" in calc_txt and f"{exp_tp5:,}원" in calc_txt, calc_txt[:260])
        check("관찰 후보 매수하기 → 직전 선택 종목 저장", page.evaluate("() => JSON.parse(localStorage.getItem('swing-paper-ui-v1') || '{}').lastStock") == "__cand:133690",
              page.evaluate("() => localStorage.getItem('swing-paper-ui-v1')"))

        # 새로고침 후에도 직전 선택한 종목 기억
        page.reload(wait_until="load")
        page.wait_for_selector("#panel-summary .hero-num")
        page.wait_for_timeout(300)
        page.click('[data-act="tab"][data-tab="buy"]')
        page.wait_for_timeout(200)
        sel_after_reload = selected_option_text(page, "buyStock")
        check("직전 선택 종목 기억: 새로고침 후 매수 탭에 TIGER 미국나스닥100 유지", "TIGER 미국나스닥100" in sel_after_reload, sel_after_reload)
        check("직전 선택 종목 기억: 새로고침 후에도 매수가 자동 프리필", page.input_value("#buyPrice") == str(cand_133["close"]) and page.input_value("#buyQty") == str(exp_qty),
              page.input_value("#buyPrice") + "/" + page.input_value("#buyQty"))

        # ── 2d) 매매일지: 보유 포지션(매수 탭 등록분) 평가·손절/익절 체결 ──
        page.click('[data-act="tab"][data-tab="journal"]')
        page.wait_for_timeout(150)
        jtxt = page.inner_text("#panel-journal")
        check("매매일지: 보유 포지션 1 · 종가 기준", "보유 포지션" in jtxt and "종가 기준" in jtxt and "81,495원" in jtxt, jtxt[:320])
        check("매매일지: 포지션 현재가 입력 = 자동 종가 81495", page.input_value("[data-cur-id]") == "81495", page.input_value("[data-cur-id]"))
        check("매매일지: 평가손익 0원", "0원 (0.0%)" in jtxt, jtxt[:320])
        check("매매일지: 매수 메모 표시 없음(복기 전) · 보유 1건", page.locator("article.pos-card").count() == 1)

        cur_input = page.locator("[data-cur-id]").first
        cur_input.fill("83000")
        cur_input.press("Enter")
        page.wait_for_timeout(150)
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

        # 매매일지 빈 상태 버튼 → 매수 탭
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
        page.click('[data-act="tab"][data-tab="settings"]')
        page.click('[data-act="set-theme"][data-theme="system"]')
        page.wait_for_timeout(100)
        check("테마: 시스템 복귀(라이트)", page.evaluate("document.documentElement.dataset.theme") == "light")

        # 안전장치 배너 조건 (실현 +12,175원 → 한도 12,000원)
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
        check("초기화 후 후보 탭: 내 목록 5 · 기본 세그먼트", page.locator('[data-act="cand-seg"][data-seg="mine"]').get_attribute("aria-pressed") == "true")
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

        # 매매일지 빈 상태의 '매수 탭으로 가기' 버튼 (거래 0 상태로 새 컨텍스트에서 확인은 아래 3-a와 동일 경로)
        check("핵심 흐름 콘솔·페이지 오류 0", len(errs) == 0, str(errs)[:260])

        # 추가 검증용 스크린샷
        page.click('[data-act="tab"][data-tab="summary"]')
        page.wait_for_timeout(150)
        page.screenshot(path=str(extra_dir / "summary-light.png"))
        page.click('[data-act="tab"][data-tab="buy"]')
        page.wait_for_timeout(150)
        page.screenshot(path=str(extra_dir / "buy-light.png"), full_page=True)
        page.click('[data-act="tab"][data-tab="candidates"]')
        page.wait_for_timeout(150)
        page.screenshot(path=str(extra_dir / "candidates-mine-light.png"), full_page=True)
        page.click('[data-act="cand-seg"][data-seg="candidates"]')
        page.wait_for_timeout(200)
        page.screenshot(path=str(extra_dir / "candidates-list-light.png"), full_page=True)
        page.click('[data-act="tab"][data-tab="journal"]')
        page.wait_for_timeout(150)
        page.screenshot(path=str(extra_dir / "journal-light.png"), full_page=True)
        ctx.close()

        # ── 3) 안전장치 배너 + 오프라인 종가 폴백 + 빈 일지 → 매수 탭 ──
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
        # 빈 일지 → '매수 탭으로 가기'
        page.click('[data-act="tab"][data-tab="journal"]')
        page.wait_for_timeout(150)
        jempty = page.inner_text("#panel-journal")
        check("빈 일지 안내: 매수 탭에서 모의 매수", "매수 탭에서 종목을 골라" in jempty and page.locator('[data-act="go-buy"]').count() == 1, jempty[:200])
        page.click('[data-act="go-buy"]')
        page.wait_for_timeout(150)
        check("빈 일지 버튼 → 매수 탭 이동", page.get_attribute('[data-act="tab"][data-tab="buy"]', "aria-selected") == "true")
        check("배너 테스트 콘솔 오류 0", len(errs2) == 0, str(errs2)[:200])
        ctx.close()

        # 오프라인/누락 폴백: prices.json 요청 차단 → 첫 방문(캐시 없음)이면 안내, 캐시 있으면 캐시 사용
        ctx = new_context(browser, 390, 844, "light")
        page = ctx.new_page()
        errs3 = []
        attach_errors(page, errs3)
        page.route("**/prices.json", lambda route: route.abort())
        open_app(page, base)
        page.click('[data-act="tab"][data-tab="candidates"]')
        page.wait_for_timeout(120)
        wtxt = page.inner_text("#panel-candidates")
        check("오프라인 첫 방문: 종가 없음 안내(수동 입력 가능)", "불러올 수 없어요" in wtxt and page.locator("#wp-w1").is_enabled(), wtxt[:200])
        page.fill("#wp-w1", "81000")
        page.wait_for_timeout(120)
        check("오프라인: 수동 가격 입력으로 계산 동작", "손절 78,570" in page.inner_text("#wlv-w1"), page.inner_text("#wlv-w1"))
        # 오프라인 매수 탭: 시세 없음 안내 + 직접 입력 가능
        page.click('[data-act="tab"][data-tab="buy"]')
        page.wait_for_timeout(150)
        check("오프라인 매수 탭: 시세 없음 안내", "시세가 없어요 — 매수가를 직접 입력해 주세요" in page.inner_text("#buyQuote") and page.locator('[data-act="buy-submit"]').is_disabled(), page.inner_text("#buyQuote")[:200])
        page.fill("#buyPrice", "81000")
        page.fill("#buyQty", "3")
        page.wait_for_timeout(120)
        check("오프라인 매수 탭: 직접 입력으로 등록 가능(243,024원)", page.is_enabled('[data-act="buy-submit"]') and "243,024원" in page.inner_text("#buyPreview"), page.inner_text("#buyPreview")[:200])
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
        page.click('[data-act="tab"][data-tab="candidates"]')
        wtxt2 = page.inner_text("#panel-candidates")
        check("오프라인 캐시: 저장된 종가 표시", "81,495원" in wtxt2 and "종가 기준 12/24 15:30" in wtxt2, wtxt2[:200])
        ctx.close()

        # ── 4) 후보 세그먼트 + 범례 펼침: 360/390/1280 × 라이트/다크 넘침·터치·잘림·오류 ──
        for (w, h) in [(360, 800), (390, 844), (1280, 800)]:
            for scheme in ["light", "dark"]:
                ctx2 = new_context(browser, w, h, scheme)
                pg = ctx2.new_page()
                e2 = []
                attach_errors(pg, e2)
                open_app(pg, base)
                pg.click('[data-act="tab"][data-tab="candidates"]')
                pg.wait_for_timeout(120)
                # 내 목록 화면
                ov0 = pg.evaluate(OVERFLOW_JS)
                bad0 = pg.evaluate(TOUCH_JS)
                tr0 = pg.evaluate(TRUNC_JS)
                tag = f"{w}x{h} {scheme}"
                check(f"[{tag}] 후보·내 목록 가로 넘침 0", ov0["sw"] <= ov0["iw"] and ov0["bsw"] <= ov0["iw"] and not ov0["overflow"], str(ov0)[:240])
                check(f"[{tag}] 후보·내 목록 터치 ≥44px·글자 잘림 0", len(bad0) == 0 and len(tr0) == 0, str(bad0)[:140] + str(tr0)[:140])
                # 관찰 후보 화면 + 범례 펼침
                pg.click('[data-act="cand-seg"][data-seg="candidates"]')
                pg.wait_for_selector("#candSection")
                pg.locator("details.strat-legend summary").click()
                pg.wait_for_timeout(120)
                ov = pg.evaluate(OVERFLOW_JS)
                bad = pg.evaluate(TOUCH_JS)
                trunc = pg.evaluate(TRUNC_JS)
                check(f"[{tag}] 관찰 후보+범례 가로 넘침 0", ov["sw"] <= ov["iw"] and ov["bsw"] <= ov["iw"] and not ov["overflow"], str(ov)[:240])
                check(f"[{tag}] 관찰 후보+범례 터치 ≥44px·글자 잘림 0", len(bad) == 0 and len(trunc) == 0, str(bad)[:140] + str(trunc)[:140])
                check(f"[{tag}] 관찰 후보+범례 콘솔·페이지 오류 0", len(e2) == 0, str(e2)[:200])
                # v1.0.3: 숨기기 → 안내 줄 · 되돌리기 토스트 · 설정 숨긴 관찰 후보 섹션
                pg.locator('[data-act="cand-hide"]').first.click()
                pg.wait_for_timeout(160)
                ov_h = pg.evaluate(OVERFLOW_JS)
                bad_h = pg.evaluate(TOUCH_JS)
                tr_h = pg.evaluate(TRUNC_JS)
                note_cnt = pg.locator('[data-act="go-hidden-settings"]').count()
                note_txt = pg.inner_text('[data-act="go-hidden-settings"]') if note_cnt else ""
                check(f"[{tag}] 숨기기 후 후보 화면 가로 넘침 0", ov_h["sw"] <= ov_h["iw"] and ov_h["bsw"] <= ov_h["iw"] and not ov_h["overflow"], str(ov_h)[:240])
                check(f"[{tag}] 숨기기 후 후보 화면 터치 ≥44px·글자 잘림 0 (되돌리기 토스트 포함)", len(bad_h) == 0 and len(tr_h) == 0, str(bad_h)[:140] + str(tr_h)[:140])
                check(f"[{tag}] 숨기기 후 안내 줄 '숨긴 종목 1개 · 설정에서 복구'", note_cnt == 1 and note_txt.strip() == "숨긴 종목 1개 · 설정에서 복구", note_txt)
                pg.click('[data-act="tab"][data-tab="settings"]')
                pg.wait_for_timeout(160)
                ov_s = pg.evaluate(OVERFLOW_JS)
                bad_s = pg.evaluate(TOUCH_JS)
                tr_s = pg.evaluate(TRUNC_JS)
                hrow = pg.locator('#hiddenSection .hidden-row').count()
                check(f"[{tag}] 설정 숨긴 관찰 후보 섹션 가로 넘침 0", ov_s["sw"] <= ov_s["iw"] and ov_s["bsw"] <= ov_s["iw"] and not ov_s["overflow"], str(ov_s)[:240])
                check(f"[{tag}] 설정 숨긴 관찰 후보 섹션 터치 ≥44px·글자 잘림 0", len(bad_s) == 0 and len(tr_s) == 0 and hrow == 1, str(bad_s)[:140] + str(tr_s)[:140] + f" rows={hrow}")
                check(f"[{tag}] 설정 숨긴 관찰 후보 콘솔·페이지 오류 0", len(e2) == 0, str(e2)[:200])
                ctx2.close()

        # ── 4-b) v1.0.3: 내 목록 바로 삭제 + 되돌리기 · 관찰 후보 숨기기 + 필터 카운트 · 설정 복구 ──
        ctx = new_context(browser, 390, 844, "light")
        page = ctx.new_page()
        errs_v103 = []
        attach_errors(page, errs_v103)
        open_app(page, base)

        def stored_state():
            return page.evaluate("() => JSON.parse(localStorage.getItem('swing-paper-v1') || '{}')")

        def chip_counts():
            out = {}
            for c in page.evaluate("""() => Array.from(document.querySelectorAll('[data-act="cand-filter"]')).map(b => b.innerText.trim().replace(/\\s+/g, ' '))"""):
                parts = c.rsplit(" ", 1)
                out[parts[0]] = int(parts[1]) if len(parts) == 2 and parts[1].isdigit() else None
            return out

        def seg_labels():
            return page.evaluate("""() => Array.from(document.querySelectorAll('[data-act="cand-seg"]')).map(b => b.textContent.trim())""")

        # 설정 탭 기본(숨긴 종목 0개)
        page.click('[data-act="tab"][data-tab="settings"]')
        page.wait_for_timeout(150)
        set0 = page.inner_text("#hiddenSection")
        check("v1.0.3 설정: 숨긴 관찰 후보 섹션(0개) — '숨긴 종목이 없어요'",
              "숨긴 관찰 후보" in set0 and "숨긴 종목이 없어요" in set0 and page.locator("#hiddenSection .hidden-row").count() == 0
              and page.locator('[data-act="hidden-restore-all"]').count() == 0, set0[:200])

        # 1) 내 목록 카드 바로 삭제 버튼
        page.click('[data-act="tab"][data-tab="candidates"]')
        page.wait_for_timeout(150)
        del_btns = page.evaluate("""() => Array.from(document.querySelectorAll('article.wl-card [data-act="watch-delete"]')).map(b => { const r = b.getBoundingClientRect(); return {t: b.textContent.trim(), al: b.getAttribute('aria-label'), h: Math.round(r.height * 10) / 10, w: Math.round(r.width * 10) / 10}; })""")
        check("v1.0.3 내 목록: 카드마다 바로 삭제 버튼 5개 · 라벨 '삭제'", len(del_btns) == 5 and all(b["t"] == "삭제" for b in del_btns), str(del_btns))
        check("v1.0.3 내 목록: 삭제 버튼 aria-label에 종목명", all(b["al"] and b["al"].endswith(" 삭제") for b in del_btns) and any(b["al"] == "KODEX 200 삭제" for b in del_btns), str([b["al"] for b in del_btns]))
        check("v1.0.3 내 목록: 삭제 버튼 터치 ≥44px", all(b["h"] >= 44 and b["w"] >= 44 for b in del_btns), str(del_btns))
        check("v1.0.3 내 목록: 편집(연필) 버튼 유지 5개 · 매수하기 5개",
              page.locator('[data-act="watch-edit"]').count() == 5 and page.locator('#panel-candidates [data-act="watch-buy"]').count() == 5)

        # 2) 바로 삭제 → 토스트 '삭제됨 · 되돌리기' → 되돌리기 복원
        page.locator('article.wl-card').filter(has_text="KODEX 코스닥150").locator('[data-act="watch-delete"]').click()
        page.wait_for_timeout(140)
        toast_del = page.inner_text("#toast").replace("\n", " ")
        check("v1.0.3 바로 삭제: 카드 4개 · 세그먼트 '내 목록 4'",
              page.locator("article.wl-card").count() == 4 and seg_labels()[0] == "내 목록 4", str(seg_labels()) + f" cards={page.locator('article.wl-card').count()}")
        check("v1.0.3 바로 삭제: 토스트 '삭제됨 · 되돌리기'", "삭제됨" in toast_del and "되돌리기" in toast_del and page.locator('[data-act="toast-undo"]').count() == 1, toast_del)
        check("v1.0.3 바로 삭제: localStorage watchlist에서 즉시 제거(4개)",
              [w.get("code") for w in stored_state().get("watchlist", [])] == ["069500", "360750", "005930", "000660"],
              str([w.get("code") for w in stored_state().get("watchlist", [])]))
        page.click('[data-act="toast-undo"]')
        page.wait_for_timeout(140)
        undo_txt = page.inner_text("#toast").replace("\n", " ")
        check("v1.0.3 삭제 되돌리기: 카드 5개 복원 · 세그먼트 '내 목록 5'",
              page.locator("article.wl-card").count() == 5 and seg_labels()[0] == "내 목록 5", str(seg_labels()))
        check("v1.0.3 삭제 되돌리기: 원래 순서·아이디 그대로 복원",
              [w.get("id") for w in stored_state().get("watchlist", [])] == ["w1", "w2", "w3", "w4", "w5"],
              str([w.get("id") for w in stored_state().get("watchlist", [])]))
        check("v1.0.3 삭제 되돌리기: 안내 토스트", "관심종목으로 되돌렸어요" in undo_txt, undo_txt)

        # 3) 관찰 후보 숨기기 — 즉시 목록·카운트·배지 반영 + 토스트 '숨김 처리됨 · 되돌리기'
        page.click('[data-act="cand-seg"][data-seg="candidates"]')
        page.wait_for_selector("#candSection")
        page.wait_for_timeout(180)
        hide_btns = page.evaluate("""() => Array.from(document.querySelectorAll('article.cand-card [data-act="cand-hide"]')).map(b => { const r = b.getBoundingClientRect(); return {t: b.textContent.trim(), al: b.getAttribute('aria-label'), h: Math.round(r.height * 10) / 10, w: Math.round(r.width * 10) / 10}; })""")
        check("v1.0.3 관찰 후보: 숨기기 버튼 15개 · 라벨 '숨기기'", len(hide_btns) == 15 and all(b["t"] == "숨기기" for b in hide_btns), str(hide_btns[:2]))
        check("v1.0.3 관찰 후보: 숨기기 버튼 aria-label에 종목명", all(b["al"] and b["al"].endswith(" 숨기기") for b in hide_btns) and any(b["al"] == "KODEX 200 숨기기" for b in hide_btns), str([b["al"] for b in hide_btns[:4]]))
        check("v1.0.3 관찰 후보: 숨기기 버튼 터치 ≥44px", all(b["h"] >= 44 and b["w"] >= 44 for b in hide_btns), str(hide_btns[:2]))
        check("v1.0.3 관찰 후보: 숨긴 종목 0개일 때 안내 줄 없음", page.locator('[data-act="go-hidden-settings"]').count() == 0)
        base_counts = candidate_counts(prices)
        check("v1.0.3 관찰 후보: 초기 칩 카운트", chip_counts() == {"전체": base_counts["all"], "20일선 눌림목": base_counts["pullback_ma20"], "RSI 반등": base_counts["rsi_rebound"], "거래량 돌파": base_counts["vol_breakout"], "변동성 돌파": base_counts["vb_watch"], "30만 이하만": base_counts["fit300k"]}, str(chip_counts()))

        # KODEX 200(069500) 숨기기 → 즉시 빠짐 → 되돌리기
        page.locator('[data-act="cand-hide"][data-code="069500"]').click()
        page.wait_for_timeout(150)
        hide_txt = page.inner_text("#toast").replace("\n", " ")
        after1 = candidate_counts(prices, ["069500"])
        check("v1.0.3 숨기기: 카드 14개 · 069500 카드 즉시 제외", page.locator("article.cand-card").count() == 14 and page.locator('article.cand-card[data-cand="069500"]').count() == 0, str(page.locator("article.cand-card").count()))
        check("v1.0.3 숨기기: 세그먼트 배지 '관찰 후보 14'", seg_labels() == ["내 목록 5", "관찰 후보 14"], str(seg_labels()))
        check("v1.0.3 숨기기: 토스트 '숨김 처리됨 · 되돌리기'", "숨김 처리됨" in hide_txt and "되돌리기" in hide_txt and page.locator('[data-act="toast-undo"]').count() == 1, hide_txt)
        check("v1.0.3 숨기기: localStorage hiddenCandidates=['069500']", stored_state().get("hiddenCandidates") == ["069500"], str(stored_state().get("hiddenCandidates")))
        check("v1.0.3 숨기기: 필터 칩 카운트 즉시 감소(전체 14 · 20일선 2 · RSI 4 · 30만 12)",
              chip_counts() == {"전체": after1["all"], "20일선 눌림목": after1["pullback_ma20"], "RSI 반등": after1["rsi_rebound"], "거래량 돌파": after1["vol_breakout"], "변동성 돌파": after1["vb_watch"], "30만 이하만": after1["fit300k"]}, str(chip_counts()))
        check("v1.0.3 숨기기: 맨 아래 안내 줄 '숨긴 종목 1개 · 설정에서 복구'",
              page.locator('[data-act="go-hidden-settings"]').count() == 1 and page.inner_text('[data-act="go-hidden-settings"]').strip() == "숨긴 종목 1개 · 설정에서 복구",
              page.inner_text('[data-act="go-hidden-settings"]') if page.locator('[data-act="go-hidden-settings"]').count() else "(none)")
        check("v1.0.3 숨기기: 내 목록은 그대로(세그먼트 '내 목록 5' — 별개 동작)", seg_labels()[0] == "내 목록 5")
        # 되돌리기
        page.click('[data-act="toast-undo"]')
        page.wait_for_timeout(140)
        undo_hide_txt = page.inner_text("#toast").replace("\n", " ")
        check("v1.0.3 숨김 되돌리기: 카드 15개 · 069500 복귀 · 배지 '관찰 후보 15'", page.locator("article.cand-card").count() == 15 and page.locator('article.cand-card[data-cand="069500"]').count() == 1 and seg_labels() == ["내 목록 5", "관찰 후보 15"], str(seg_labels()))
        check("v1.0.3 숨김 되돌리기: hiddenCandidates=[] · 안내 줄 사라짐", stored_state().get("hiddenCandidates") == [] and page.locator('[data-act="go-hidden-settings"]').count() == 0, str(stored_state().get("hiddenCandidates")))
        check("v1.0.3 숨김 되돌리기: 칩 카운트 복원 · 토스트 안내", chip_counts() == {"전체": base_counts["all"], "20일선 눌림목": base_counts["pullback_ma20"], "RSI 반등": base_counts["rsi_rebound"], "거래량 돌파": base_counts["vol_breakout"], "변동성 돌파": base_counts["vb_watch"], "30만 이하만": base_counts["fit300k"]} and "다시 보이게 했어요" in undo_hide_txt, undo_hide_txt)

        # 4) 두 종목 숨기기(내 목록에 있는 069500 + 내 목록에 없는 035420 NAVER) → 필터별 카운트·내 목록 유지
        page.locator('[data-act="cand-hide"][data-code="069500"]').click()
        page.wait_for_timeout(120)
        page.locator('[data-act="cand-hide"][data-code="035420"]').click()
        page.wait_for_timeout(150)
        after2 = candidate_counts(prices, ["069500", "035420"])
        check("v1.0.3 두 종목 숨기기: 카드 13개 · 배지 '관찰 후보 13' · 안내 '숨긴 종목 2개 · 설정에서 복구'",
              page.locator("article.cand-card").count() == 13 and seg_labels() == ["내 목록 5", "관찰 후보 13"]
              and page.locator('[data-act="go-hidden-settings"]').count() == 1 and page.inner_text('[data-act="go-hidden-settings"]').strip() == "숨긴 종목 2개 · 설정에서 복구",
              str(seg_labels()) + " / " + (page.inner_text('[data-act="go-hidden-settings"]') if page.locator('[data-act="go-hidden-settings"]').count() else "(none)"))
        check("v1.0.3 두 종목 숨기기: hiddenCandidates=['069500','035420']", stored_state().get("hiddenCandidates") == ["069500", "035420"], str(stored_state().get("hiddenCandidates")))
        check("v1.0.3 두 종목 숨기기: 칩 카운트 반영", chip_counts() == {"전체": after2["all"], "20일선 눌림목": after2["pullback_ma20"], "RSI 반등": after2["rsi_rebound"], "거래량 돌파": after2["vol_breakout"], "변동성 돌파": after2["vb_watch"], "30만 이하만": after2["fit300k"]}, str(chip_counts()))

        # 필터 카운트 감소·숨긴 종목 제외 확인
        for fid, label in [("pullback_ma20", "20일선 눌림목"), ("rsi_rebound", "RSI 반등"), ("fit300k", "30만 이하만")]:
            page.click(f'[data-act="cand-filter"][data-filter="{fid}"]')
            page.wait_for_timeout(130)
            codes_f = page.evaluate("""() => Array.from(document.querySelectorAll('article.cand-card')).map(a => a.getAttribute('data-cand'))""")
            pill_ok = True
            if fid != "fit300k":
                pill_ok = page.evaluate("""(label) => Array.from(document.querySelectorAll('article.cand-card')).every(a => Array.from(a.querySelectorAll('.sig-pill')).some(p => p.textContent.trim() === label))""", label)
            check(f"v1.0.3 숨김 후 필터 {fid}: {after2[fid]}개 카드 · 숨긴 종목 제외", len(codes_f) == after2[fid] and "069500" not in codes_f and "035420" not in codes_f and pill_ok, f"{len(codes_f)} vs {after2[fid]} · {codes_f}")
        page.click('[data-act="cand-filter"][data-filter="all"]')
        page.wait_for_timeout(130)
        check("v1.0.3 숨김 후 전체 필터 복귀: 13개", page.locator("article.cand-card").count() == 13)

        # 내 목록은 유지(관찰 후보에서 숨겨도 내 목록 카드는 그대로)
        page.click('[data-act="cand-seg"][data-seg="mine"]')
        page.wait_for_timeout(130)
        mine_txt = page.inner_text("#panel-candidates")
        check("v1.0.3 숨겨도 내 목록 유지: 카드 5개 · KODEX 200 카드 남음",
              page.locator("article.wl-card").count() == 5 and page.locator("article.wl-card").filter(has_text="KODEX 200").count() == 1, mine_txt[:160])
        check("v1.0.3 숨겨도 세그먼트 '내 목록 5 / 관찰 후보 13'", seg_labels() == ["내 목록 5", "관찰 후보 13"], str(seg_labels()))
        page.click('[data-act="cand-seg"][data-seg="candidates"]')
        page.wait_for_selector("#candSection")
        page.wait_for_timeout(150)

        # 5) 안내 줄 탭 → 설정 탭 이동 + 숨긴 관찰 후보 목록(개별 다시 보기 · 전체 복구)
        page.click('[data-act="go-hidden-settings"]')
        page.wait_for_timeout(200)
        check("v1.0.3 안내 줄 탭 → 설정 탭 이동", page.get_attribute('[data-act="tab"][data-tab="settings"]', "aria-selected") == "true")
        hsec = page.inner_text("#hiddenSection")
        rows = page.evaluate("""() => Array.from(document.querySelectorAll('#hiddenSection .hidden-row')).map(r => ({code: r.getAttribute('data-hidden-code'), t: r.innerText.replace(/\\s+/g, ' ').trim()}))""")
        check("v1.0.3 설정 숨긴 관찰 후보: 2개 행 — 종목명(코드) 표시",
              len(rows) == 2 and rows[0]["code"] == "069500" and rows[1]["code"] == "035420"
              and "KODEX 200 (069500)" in rows[0]["t"] and "NAVER (035420)" in rows[1]["t"], str(rows))
        check("v1.0.3 설정 숨긴 관찰 후보: 행마다 '다시 보기' + '전체 복구' 버튼",
              page.locator('#hiddenSection [data-act="hidden-restore"]').count() == 2
              and all(t.strip() == "다시 보기" for t in page.evaluate("""() => Array.from(document.querySelectorAll('#hiddenSection [data-act="hidden-restore"]')).map(b => b.textContent)"""))
              and page.locator('#hiddenSection [data-act="hidden-restore-all"]').count() == 1
              and page.inner_text('#hiddenSection [data-act="hidden-restore-all"]').strip() == "전체 복구", hsec[:240])
        hb = page.evaluate("""() => Array.from(document.querySelectorAll('#hiddenSection button')).map(b => { const r = b.getBoundingClientRect(); return {t: b.textContent.trim(), h: Math.round(r.height * 10) / 10, w: Math.round(r.width * 10) / 10}; })""")
        check("v1.0.3 설정 숨긴 관찰 후보: 버튼 터치 ≥44px", len(hb) == 3 and all(b["h"] >= 44 and b["w"] >= 44 for b in hb), str(hb))

        # 6) 새로고침 후 숨김 유지(localStorage)
        page.reload(wait_until="load")
        page.wait_for_selector("#panel-summary .hero-num")
        page.wait_for_function("() => { const el = document.querySelector('#panel-candidates .auto-line'); return el && el.textContent && !el.textContent.includes('불러오는 중'); }", timeout=10000)
        check("v1.0.3 새로고침: hiddenCandidates 유지", stored_state().get("hiddenCandidates") == ["069500", "035420"], str(stored_state().get("hiddenCandidates")))
        page.click('[data-act="tab"][data-tab="candidates"]')
        page.wait_for_timeout(150)
        page.click('[data-act="cand-seg"][data-seg="candidates"]')
        page.wait_for_selector("#candSection")
        page.wait_for_timeout(180)
        check("v1.0.3 새로고침 후 관찰 후보: 13개 · 배지 '관찰 후보 13' · 안내 줄 유지",
              page.locator("article.cand-card").count() == 13 and seg_labels() == ["내 목록 5", "관찰 후보 13"] and page.locator('[data-act="go-hidden-settings"]').count() == 1,
              str(seg_labels()) + f" cards={page.locator('article.cand-card').count()}")

        # 7) 설정 — 개별 '다시 보기' → 1종목 복구
        page.click('[data-act="tab"][data-tab="settings"]')
        page.wait_for_timeout(150)
        page.locator('#hiddenSection [data-act="hidden-restore"][data-code="069500"]').click()
        page.wait_for_timeout(180)
        rest_txt = page.inner_text("#toast").replace("\n", " ")
        check("v1.0.3 개별 복구: '다시 보기' → 069500 복구 · 행 1개(035420)",
              stored_state().get("hiddenCandidates") == ["035420"] and page.locator("#hiddenSection .hidden-row").count() == 1
              and page.locator('#hiddenSection .hidden-row[data-hidden-code="035420"]').count() == 1
              and "069500" not in page.inner_text("#hiddenSection"), page.inner_text("#hiddenSection")[:200])
        check("v1.0.3 개별 복구: 토스트 안내", "KODEX 200 다시 보이게 했어요" in rest_txt, rest_txt)
        page.click('[data-act="tab"][data-tab="candidates"]')
        page.wait_for_timeout(150)
        page.click('[data-act="cand-seg"][data-seg="candidates"]')
        page.wait_for_selector("#candSection")
        page.wait_for_timeout(180)
        check("v1.0.3 개별 복구 후 관찰 후보: 14개 · 069500 복귀 · 035420 숨김 유지",
              page.locator("article.cand-card").count() == 14 and page.locator('article.cand-card[data-cand="069500"]').count() == 1
              and page.locator('article.cand-card[data-cand="035420"]').count() == 0 and seg_labels() == ["내 목록 5", "관찰 후보 14"]
              and page.inner_text('[data-act="go-hidden-settings"]').strip() == "숨긴 종목 1개 · 설정에서 복구",
              str(seg_labels()) + f" cards={page.locator('article.cand-card').count()}")

        # 8) 설정 — '전체 복구' → 모두 복구 · 0개 안내
        page.click('[data-act="tab"][data-tab="settings"]')
        page.wait_for_timeout(150)
        page.click('#hiddenSection [data-act="hidden-restore-all"]')
        page.wait_for_timeout(180)
        all_txt = page.inner_text("#toast").replace("\n", " ")
        set_end = page.inner_text("#hiddenSection")
        check("v1.0.3 전체 복구: hiddenCandidates=[] · '숨긴 종목이 없어요' · 버튼 제거",
              stored_state().get("hiddenCandidates") == [] and "숨긴 종목이 없어요" in set_end
              and page.locator("#hiddenSection .hidden-row").count() == 0
              and page.locator('#hiddenSection [data-act="hidden-restore"]').count() == 0
              and page.locator('#hiddenSection [data-act="hidden-restore-all"]').count() == 0, set_end[:200])
        check("v1.0.3 전체 복구: 토스트 안내", "1개를 모두 복구했어요" in all_txt, all_txt)
        page.click('[data-act="tab"][data-tab="candidates"]')
        page.wait_for_timeout(150)
        page.click('[data-act="cand-seg"][data-seg="candidates"]')
        page.wait_for_selector("#candSection")
        page.wait_for_timeout(180)
        check("v1.0.3 전체 복구 후 관찰 후보: 15개 · 배지 '관찰 후보 15' · 안내 줄 사라짐",
              page.locator("article.cand-card").count() == 15 and seg_labels() == ["내 목록 5", "관찰 후보 15"] and page.locator('[data-act="go-hidden-settings"]').count() == 0
              and chip_counts() == {"전체": base_counts["all"], "20일선 눌림목": base_counts["pullback_ma20"], "RSI 반등": base_counts["rsi_rebound"], "거래량 돌파": base_counts["vol_breakout"], "변동성 돌파": base_counts["vb_watch"], "30만 이하만": base_counts["fit300k"]},
              str(seg_labels()) + f" cards={page.locator('article.cand-card').count()}")

        # 9) 기존 연필(편집) 모달의 삭제는 그대로 유지
        page.click('[data-act="cand-seg"][data-seg="mine"]')
        page.wait_for_timeout(130)
        page.locator('article.wl-card').filter(has_text="SK하이닉스").locator('[data-act="watch-edit"]').click()
        page.wait_for_timeout(150)
        modal_ok = page.locator("#wlDelete").count() == 1 and page.locator("#wlSave").count() == 1 and page.input_value("#wlName") == "SK하이닉스"
        page.click("#wlDelete")
        page.wait_for_timeout(150)
        confirm_txt = page.inner_text("#sheetBody")
        page.click("#confirmBtn")
        page.wait_for_timeout(180)
        check("v1.0.3 편집 모달 삭제 유지: 시트 → 확인 → 관심종목에서 제외(4개)",
              modal_ok and "SK하이닉스" in confirm_txt and page.locator("article.wl-card").count() == 4
              and "000660" not in [w.get("code") for w in stored_state().get("watchlist", [])]
              and "관심종목에서 뺐어요" in page.inner_text("#toast"), confirm_txt[:160])

        check("v1.0.3 삭제·숨기기·복구 흐름 콘솔·페이지 오류 0", len(errs_v103) == 0, str(errs_v103)[:260])
        ctx.close()

        # ── 5) 실측 prices.json의 장중/종가 배지 (픽스처 해제) ──
        Handler.PRICES_FIXTURE_PATH = None
        real_type = (real_prices["items"].get("069500") or {}).get("priceType", "CLOSE")
        ctx = new_context(browser, 390, 844, "light")
        page = ctx.new_page()
        errs_r = []
        attach_errors(page, errs_r)
        open_app(page, base)
        # 매수 탭 실측 배지
        page.click('[data-act="tab"][data-tab="buy"]')
        page.wait_for_timeout(200)
        buy_quote = page.inner_text("#buyQuote")
        k200_real = real_prices["items"]["069500"]
        check("실측 매수 탭: KODEX 200 가격·등락률 반영", f"{k200_real['close']:,}원" in buy_quote and f"{k200_real['changePct']:+.2f}%" in buy_quote, buy_quote[:200])
        # 후보 탭 실측 배지
        page.click('[data-act="tab"][data-tab="candidates"]')
        page.wait_for_timeout(200)
        auto_txt = page.inner_text("#panel-candidates .auto-line")
        k200_card = page.locator('article.wl-card').filter(has_text="KODEX 200").first.inner_text()
        page.click('[data-act="cand-seg"][data-seg="candidates"]')
        page.wait_for_selector("#candSection")
        page.wait_for_timeout(200)
        k200_cand = page.locator('article.cand-card[data-cand="069500"]').inner_text()
        check("실측 시세: 상태줄 '평일 장중 15분 · 마감 16:05 자동 갱신'", "평일 장중 15분 · 마감 16:05 자동 갱신" in auto_txt, auto_txt)
        if real_type == "INTRADAY":
            as_of = k200_real.get("asOf") or ""
            try:
                dt = datetime.strptime(as_of, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=timezone.utc) + timedelta(hours=9)
                kst_label = f"{dt.month:02d}/{dt.day:02d} {dt.hour:02d}:{dt.minute:02d}"
            except Exception:
                kst_label = ""
            check("실측 시세: 장중 배지(상태줄·매수 탭·내 목록·후보)", auto_txt.splitlines()[0] == "장중" and "장중" in buy_quote and "장중" in k200_card and "장중" in k200_cand, auto_txt + " | " + buy_quote[:100])
            check("실측 시세: 장중 기준 시각(asOf KST)", bool(kst_label) and f"장중 {kst_label} 기준" in auto_txt and f"장중 {kst_label} 기준" in buy_quote and f"장중 {kst_label} 기준" in k200_card and f"장중 {kst_label} 기준" in k200_cand, f"{kst_label} / {auto_txt} / {buy_quote[:120]}")
            check("실측 시세: 종가 기준 배지 없음", "종가 기준" not in auto_txt and "종가 기준" not in buy_quote and "종가 기준" not in k200_card, auto_txt + " | " + buy_quote[:120])
        else:
            check("실측 시세: 종가 배지(상태줄·매수 탭·내 목록·후보)", auto_txt.splitlines()[0] == "종가" and "종가 기준" in auto_txt and "종가 기준" in buy_quote and "종가 기준" in k200_card and "종가 기준" in k200_cand, auto_txt + " | " + buy_quote[:120])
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

        # ── 5-b) v1.0.4: 가상 보유 2종목(수익 1 · 손실 1) — 360·390·1280 × 라이트/다크 ──
        Handler.PRICES_FIXTURE_PATH = str(fixture_path)
        kos = prices["items"]["229200"]["close"]   # 11,690
        samc = prices["items"]["005930"]["close"]  # 183,900

        def holdings_state(theme):
            p1_entry, p1_qty = 11650, 25
            p1_fee = round(p1_entry * p1_qty * 0.0001)   # 29
            p2_entry, p2_qty = 186000, 1
            p2_fee = round(p2_entry * p2_qty * 0.0001)   # 19
            return {
                "app": "swing-paper", "schema": 1,
                "createdAt": "2026-12-20T00:00:00.000Z", "createdDate": "2026-12-20",
                "updatedAt": "2026-12-28T05:00:00.000Z",
                "settings": {"capital": 1000000, "feePct": 0.01, "feeMode": "basic", "circuitLimit": 50000, "theme": theme},
                "watchlist": [
                    {"id": "w1", "code": "069500", "name": "KODEX 200", "type": "ETF", "price": 0},
                    {"id": "w2", "code": "229200", "name": "KODEX 코스닥150", "type": "ETF", "price": 0},
                    {"id": "w3", "code": "360750", "name": "TIGER 미국S&P500", "type": "ETF", "price": 0},
                    {"id": "w4", "code": "005930", "name": "삼성전자", "type": "STOCK", "price": 0},
                    {"id": "w5", "code": "000660", "name": "SK하이닉스", "type": "STOCK", "price": 0},
                ],
                "hiddenCandidates": [],
                "positions": [
                    {"id": "p1", "code": "229200", "name": "KODEX 코스닥150", "type": "ETF", "entryPrice": p1_entry, "qty": p1_qty,
                     "entryAmount": p1_entry * p1_qty, "entryFee": p1_fee, "currentPrice": p1_entry, "priceManual": False,
                     "openedAt": "2026-12-24T00:40:00.000Z", "openedDate": "2026-12-24", "memo": ""},
                    {"id": "p2", "code": "005930", "name": "삼성전자", "type": "STOCK", "entryPrice": p2_entry, "qty": p2_qty,
                     "entryAmount": p2_entry * p2_qty, "entryFee": p2_fee, "currentPrice": p2_entry, "priceManual": False,
                     "openedAt": "2026-12-24T01:10:00.000Z", "openedDate": "2026-12-24", "memo": ""},
                ],
                "trades": [],
            }

        p1_mv = kos * 25                                   # 292,250
        p1_net = p1_mv - round(p1_mv * 0.0001) - (11650 * 25 + 29)          # 942 (+0.32%)
        p2_mv = samc                                       # 183,900
        p2_net = p2_mv - round(p2_mv * 0.0001) - round(p2_mv * 0.002) - (186000 + 19)  # -2,505 (-1.35%)
        assets_exp = 1000000 - (11650 * 25 + 29) - (186000 + 19) + p1_mv + p2_mv     # 998,852
        tot_pnl = p1_net + p2_net                          # -1,563
        assert p1_net == 942 and p2_net == -2505 and assets_exp == 998852 and tot_pnl == -1563, (p1_net, p2_net, assets_exp, tot_pnl)

        for (w, h) in [(360, 800), (390, 844), (1280, 800)]:
            for scheme in ["light", "dark"]:
                tag = f"v1.0.4 보유2 {w}x{h} {scheme}"
                ctx = new_context(browser, w, h, scheme, dsf=2)
                ctx.add_init_script("localStorage.setItem('swing-paper-v1', %s);" % json.dumps(json.dumps(holdings_state(scheme), ensure_ascii=False)))
                page = ctx.new_page()
                errs_h = []
                attach_errors(page, errs_h)
                open_app(page, base)
                page.wait_for_timeout(200)
                hc_txt = page.inner_text("#heroCard")
                check(f"[{tag}] 히어로: 총 평가자산 {assets_exp:,}원 · 총 평가손익 {tot_pnl:,}원 (-0.16%) · 파랑(손실)",
                      f"{assets_exp:,}원" in hc_txt and f"{tot_pnl:,}원" in hc_txt and "(-0.16%)" in hc_txt
                      and "down" in page.get_attribute("#heroCard .hero-pnl", "class"), hc_txt[:260])
                check(f"[{tag}] 히어로: 투자원금(매입금액) 477,298원 · 주문가능 예수금 522,702원 · 종가 12/24 배지",
                      "477,298원" in hc_txt and "522,702원" in hc_txt and page.inner_text("#marketStamp").strip() == "종가 12/24", hc_txt[:260])
                cards = page.locator("article.hold-card[data-hold]")
                check(f"[{tag}] 보유 종목 카드 2개", cards.count() == 2, cards.count())
                c1 = page.locator('article.hold-card[data-hold="p1"]').inner_text()
                check(f"[{tag}] KODEX 코스닥150 카드: 11,690원 · 전일대비 -65원 (-0.55%) · 평가금액 292,250원 · 평가손익 +942원 (+0.32%)",
                      all(x in c1 for x in ["KODEX 코스닥150", "ETF", "229200", "11,690원", "-65원 (-0.55%)", "292,250원", "+942원", "+0.32%", "내 평균매수가 1주 11,650원 × 25주"]), c1[:300])
                c2 = page.locator('article.hold-card[data-hold="p2"]').inner_text()
                check(f"[{tag}] 삼성전자 카드: 183,900원 · 전일대비 +1,600원 (+0.88%) · 평가금액 183,900원 · 평가손익 -2,505원 (-1.35%) · 개별주",
                      all(x in c2 for x in ["삼성전자", "개별주", "005930", "183,900원", "+1,600원 (+0.88%)", "183,900원", "-2,505원", "-1.35%", "내 평균매수가 1주 186,000원 × 1주"]), c2[:300])
                check(f"[{tag}] 미니 게이지: 손절/목표 라벨 · 마커 위치(p1 33.4% · p2 18.7%) · [2583] 자동주문 · 직접 매도 2개",
                      all(x in c1 for x in ["손절 -3% 11,301원", "목표 +5% 12,233", "+7% 12,466원", "[2583] 자동주문"]) and page.locator('article.hold-card[data-hold="p1"] .pg-mark').get_attribute("style").replace(" ", "").endswith("left:33.4%")
                      and page.locator('article.hold-card[data-hold="p2"] .pg-mark').get_attribute("style").replace(" ", "").endswith("left:18.7%")
                      and "손절 -3% 180,420원" in c2 and "목표 +5% 195,300" in c2 and "199,020원" in c2
                      and page.locator('article.hold-card [data-act="sell-open"]').count() == 2, c1[-260:])
                # 손익 색상 — 한국 관례 빨강(수익)/파랑(손실) · 라이트/다크 토큰
                col1 = page.evaluate("getComputedStyle(document.querySelector('article.hold-card[data-hold=\"p1\"] .he-right .stat-v')).color")
                col2 = page.evaluate("getComputedStyle(document.querySelector('article.hold-card[data-hold=\"p2\"] .he-right .stat-v')).color")
                exp1 = "rgb(201, 42, 42)" if scheme == "light" else "rgb(255, 135, 135)"
                exp2 = "rgb(28, 92, 214)" if scheme == "light" else "rgb(116, 168, 255)"
                check(f"[{tag}] 평가손익 색상: 수익 빨강 {exp1} · 손실 파랑 {exp2}", col1 == exp1 and col2 == exp2, f"{col1} / {col2}")
                ov_h = page.evaluate(OVERFLOW_JS)
                check(f"[{tag}] 요약 가로 넘침 0", ov_h["sw"] <= ov_h["iw"] and ov_h["bsw"] <= ov_h["iw"] and not ov_h["overflow"], str(ov_h)[:200])
                bad_h = page.evaluate(TOUCH_JS)
                check(f"[{tag}] 요약 터치 타겟 ≥44px", len(bad_h) == 0, str(bad_h)[:200])
                if w == 390 and scheme == "light":
                    page.locator('article.hold-card[data-hold="p1"] [data-act="sell-open"]').click()
                    page.wait_for_timeout(200)
                    sheet_txt = page.inner_text("#sheetBody")
                    check("[v1.0.4 보유2 390x844 light] 직접 매도 → 매도 시트(코스닥150·현재가)", page.locator("#sheetBackdrop.on").count() == 1 and "KODEX 코스닥150" in sheet_txt and "매도가" in sheet_txt, sheet_txt[:160])
                    page.click('[data-act="sheet-close"]')
                    page.wait_for_timeout(120)
                    page.screenshot(path=str(extra_dir / f"v104-holdings-{w}x{h}-{scheme}.png"))
                if w == 390 and scheme == "dark":
                    page.screenshot(path=str(extra_dir / f"v104-holdings-{w}x{h}-{scheme}.png"))
                check(f"[{tag}] 콘솔·페이지 오류 0", len(errs_h) == 0, str(errs_h)[:200])
                ctx.close()

        # 빈 계좌 상태도 360·390·1280 × 라이트/다크 (넘침 0 · 터치 ≥44 · 콘솔 0 · TOP3/CTA)
        for (w, h) in [(360, 800), (390, 844), (1280, 800)]:
            for scheme in ["light", "dark"]:
                tag = f"v1.0.4 빈계좌 {w}x{h} {scheme}"
                ctx = new_context(browser, w, h, scheme, dsf=2)
                page = ctx.new_page()
                errs_e = []
                attach_errors(page, errs_e)
                open_app(page, base)
                page.wait_for_timeout(200)
                ov_e = page.evaluate(OVERFLOW_JS)
                bad_e = page.evaluate(TOUCH_JS)
                check(f"[{tag}] 히어로 1,000,000원 · 빈 계좌 CTA · TOP 3 3줄",
                      "1,000,000원" in page.inner_text("#heroCard") and page.locator('#holdEmpty [data-act="go-buy-empty"]').count() == 1
                      and page.locator(".top3-row").count() == 3, page.inner_text("#heroCard")[:120])
                check(f"[{tag}] 가로 넘침 0 · 터치 ≥44px · 콘솔 오류 0",
                      ov_e["sw"] <= ov_e["iw"] and ov_e["bsw"] <= ov_e["iw"] and not ov_e["overflow"] and len(bad_e) == 0 and len(errs_e) == 0,
                      str(ov_e)[:120] + str(bad_e)[:120] + str(errs_e)[:120])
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
            out = shots_dir / f"preview-swing-paper-v104-{scheme}.png"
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
                page.click('[data-act="tab"][data-tab="buy"]')
                page.wait_for_timeout(250)
                page.screenshot(path=str(extra_dir / "demo-buy-light.png"), full_page=True)
                page.click('[data-act="tab"][data-tab="candidates"]')
                page.wait_for_timeout(250)
                page.screenshot(path=str(extra_dir / "demo-candidates-mine-light.png"), full_page=True)
                page.click('[data-act="cand-seg"][data-seg="candidates"]')
                page.wait_for_timeout(250)
                page.screenshot(path=str(extra_dir / "demo-candidates-list-light.png"), full_page=True)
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
