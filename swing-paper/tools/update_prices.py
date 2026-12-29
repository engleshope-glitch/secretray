#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""실전모의투자(swing-paper) — KRX 시세·SNS 전략 관찰 후보 자동 갱신 스크립트 v2.1.0

· 기본 유니버스 20종목(국내 ETF 11 + 대형주 9)의 **가장 최근 완료된 거래일** 일별 OHLCV를
  네이버 금융 일별 시세(siseJson.naver)에서 가져와 다음을 `swing-paper/prices.json`에 쓴다.
    - 종가/등락률 + `priceType`("CLOSE" | "INTRADAY") + (장중이면) `asOf`(UTC ISO)
    - v2.0.0: 최근 20거래일 일봉 배열 `candles` (`[["YYYY-MM-DD", open, high, low, close, volume], ...]`,
      오래된 순) + 최신 일봉의 `open` / `high` / `low` / `volume` (당일 시가·고가·저가·거래량)
    - 1회 예산 30만 원 기준 `fits300k` (1주 ≤ 300,000원)
    - 일봉 OHLCV로 계산한 지표: MA5·MA20·20일선 이격·Wilder RSI(14)·20일 평균 거래량비·
      전일 변동폭·변동성 돌파 참고가(K=0.5)·20일 고가 대비 조정률·20일 평균 거래대금
    - SNS 자동매매·스윙 기준 신호 `signals`(20일선 눌림목/RIS 등) + 전략 설명 `strategies`
· v2.1.0: **ETF 스윙 추천 5종**(`ETF_PICKS` — 비레버리지·비인버스, 20일 평균 거래대금 100억 이상,
  1주 30만 원 이하, 역할 분산)을 유니버스에 추가하고 `etfPicks` 메타데이터(선정 이유 1줄)를 내보낸다.
· **장중 시세(평일 09:00~15:35 KST)**: 네이버 모바일 실시간 시세(polling.finance.naver.com)에서
  현재가를 받아 `priceType: "INTRADAY"`·`asOf`로 저장한다(실패 시 오늘 siseJson 행으로 대체).
  기술 지표(MA·RSI·거래량비·전일 변동폭)는 장중 반나절 거래량에 왜곡되지 않도록
  **직전 완료 거래일 종가까지의 일봉**으로만 계산한다.
· **장 마감 뒤(15:35 KST~다음 날 09:00, 주말·휴장)**: `priceType: "CLOSE"`와 최근 완료 거래일을 저장한다.
· 인증·캡차 없이 동작하며 외부 패키지가 필요 없다(파이썬 표준 라이브러리만).
· 항목별 조회 실패 시 기존 prices.json의 값을 유지하고 `stale: true`로 표시한다(0을 쓰지 않는다).
· 데이터가 바뀌지 않으면 updatedAt도 그대로 두어(파일 무변경) 불필요한 커밋을 만들지 않는다.

사용:
  python3 swing-paper/tools/update_prices.py
  python3 swing-paper/tools/update_prices.py --codes 035420,051910   # 추가 종목
  python3 swing-paper/tools/update_prices.py --self-test             # 네트워크 없이 로직 점검
"""
from __future__ import annotations

import argparse
import ast
import json
import math
import os
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timedelta, timezone

KST = timezone(timedelta(hours=9))
SOURCE = "naver-finance-siseJson"
SISE_URL = "https://api.finance.naver.com/siseJson.naver?symbol={code}&requestType=1&startTime={start}&endTime={end}&timeframe=day"
POLL_URL = "https://polling.finance.naver.com/api/realtime/domestic/stock/{code}"
MARKET_CLOSE_HM = (15, 35)   # 이 시각(KST) 전에는 오늘 행을 장중 값으로 보고 지표에서 제외한다
MARKET_OPEN_HM = (9, 0)      # KRX 정규장 시작
MARKET_LAST_HM = (15, 35)    # 장중 시세(INTRADAY)로 저장하는 마지막 시각
BUDGET_LIMIT = 300000        # 1회 예산 30만 원 — 1주가 이보다 비싸면 30만 초과(분할 불가)
HISTORY_DAYS = 150           # 일봉 이력 조회 기간(달력일) — 약 100거래일
CANDLE_DAYS = 20             # v2.0.0: 일봉 차트용 최근 거래일 수
AVG_TURNOVER_MIN = 100 * 100_000_000  # 고유동성 ETF 기준: 20일 평균 거래대금 100억 원

DEFAULT_WATCHLIST = [
    {"code": "069500", "name": "KODEX 200", "type": "ETF"},
    {"code": "229200", "name": "KODEX 코스닥150", "type": "ETF"},
    {"code": "360750", "name": "TIGER 미국S&P500", "type": "ETF"},
    {"code": "005930", "name": "삼성전자", "type": "STOCK"},
    {"code": "000660", "name": "SK하이닉스", "type": "STOCK"},
    {"code": "091160", "name": "KODEX 반도체", "type": "ETF"},
    {"code": "133690", "name": "TIGER 미국나스닥100", "type": "ETF"},
    {"code": "305720", "name": "KODEX 2차전지산업", "type": "ETF"},
    {"code": "035420", "name": "NAVER", "type": "STOCK"},
    {"code": "035720", "name": "카카오", "type": "STOCK"},
    {"code": "005380", "name": "현대차", "type": "STOCK"},
    {"code": "068270", "name": "셀트리온", "type": "STOCK"},
    {"code": "105560", "name": "KB금융", "type": "STOCK"},
    {"code": "055550", "name": "신한지주", "type": "STOCK"},
    {"code": "034020", "name": "두산에너빌리티", "type": "STOCK"},
    # v2.1.0: ETF 스윙 추천 5종 (모두 국내 상장 비레버리지·비인버스 ETF)
    {"code": "458730", "name": "TIGER 미국배당다우존스", "type": "ETF"},
    {"code": "466920", "name": "SOL 조선TOP3플러스", "type": "ETF"},
    {"code": "487240", "name": "KODEX AI전력핵심설비", "type": "ETF"},
    {"code": "418670", "name": "TIGER 글로벌AI사이버보안", "type": "ETF"},
    {"code": "411060", "name": "ACE KRX금현물", "type": "ETF"},
]
DEFAULT_TYPES = {w["code"]: w["type"] for w in DEFAULT_WATCHLIST}

# v2.1.0: ETF 스윙 추천 5종 — 유동성(20일 평균 거래대금 100억 이상) · 1주 30만 원 이하 ·
# 비레버리지·비인버스 · 역할(배당·섹터·안전자산) 분산. 앱(prices.json)이 이 이유를 카드에 그린다.
ETF_PICKS = [
    {"code": "458730", "role": "배당", "reason": "미국 배당성장 대표 기업 분산 — 배당·분기 배당 ETF, 거래대금 200억대"},
    {"code": "466920", "role": "조선", "reason": "국내 조선 빅3 집중 — 수주 사이클 수혜 섹터, 거래대금 200억대"},
    {"code": "487240", "role": "AI 전력", "reason": "AI 데이터센터 전력·냉각 핵심 설비 — 거래대금 900억대 고유동성"},
    {"code": "418670", "role": "AI 보안", "reason": "글로벌 AI 사이버보안 기업 분산 — 최근 3개월 강세 섹터, 거래대금 100억대"},
    {"code": "411060", "role": "금", "reason": "KRX 금현물 시세 추종 — 시장 조정 방어용 안전자산, 거래대금 100억대"},
]

# SNS·유튜브에서 널리 쓰는 단기 스윙/자동매매 기준 4가지 + ETF 기본 후보 기준.
# 앱(prices.json)은 이 문구를 그대로 읽어 '전략 기준' 범례를 그린다.
STRATEGIES = [
    {
        "id": "pullback_ma20",
        "name": "20일선 눌림목",
        "formula": "20일선 상승 중 · 종가가 20일선 위(또는 -0.5% 이내) · 20일선 이격 -0.5~+5% · 최근 20일 고가 대비 1~12% 조정 · RSI(14) 40~65",
        "explain": "상승 추세에서 가격이 20일 이동평균선 부근까지 눌렸다가 지지받는 자리를 매수 후보로 보는 SNS·유튜브 단기 스윙 단골 기준이에요.",
    },
    {
        "id": "rsi_rebound",
        "name": "RSI(14) 과매도 반등",
        "formula": "Wilder RSI(14) 50 이하 · 전일 RSI보다 상승 반전 · 직전 거래일 종가 상승 (RSI 30 이하면 과매도 표시)",
        "explain": "최근 14거래일의 평균 상승폭과 하락폭 비율로 매수세가 과하게 꺾였는지 보는 지표예요. 50 아래에서 위로 돌아서면 반등 시작으로 봐요.",
    },
    {
        "id": "vol_breakout",
        "name": "거래량 급증 돌파",
        "formula": "거래량 ≥ 직전 20거래일 평균 × 1.5 · 직전 거래일 등락률 +1~+8% · 종가 ≥ 5일선 · 5일선 ≥ 20일선 · RSI(14) 45~75",
        "explain": "평소보다 훨씬 많은 거래량과 함께 가격이 5일선·20일선 위로 올라서는 날을 '수급이 들어온 돌파 신호'로 보는 기준이에요.",
    },
    {
        "id": "vb_watch",
        "name": "변동성 돌파 (K=0.5)",
        "formula": "실전 규칙: 다음 날 시초가 + 전일 변동폭(고가-저가) × 0.5 이상 오르면 매수 → 다음 날 시초가에 매도. 관찰 조건: 전일 변동폭 ≥ 종가의 1.5% · 종가 > 5일선. 참고 돌파가 = 종가 + 전일 변동폭 × 0.5",
        "explain": "래리 윌리엄스의 단타 자동매매 규칙이에요. 어제 많이 흔들린 종목이 오늘 그 폭의 절반 이상 위로 밀면 사서 다음 날 아침에 파는 방식이에요.",
    },
    {
        "id": "high_liquidity_etf",
        "name": "고유동성 ETF",
        "formula": "국내 상장 ETF · 20일 평균 거래대금 100억 원 이상 · 1주 30만 원 이하(직전 종가 기준)",
        "explain": "거래세 0%인 국내 ETF 중 체결이 활발하고 30만 원 1회 예산 안에서 1주를 살 수 있는 기본 관찰 후보예요.",
    },
    {
        "id": "etf_swing_pick",
        "name": "ETF 스윙 추천 5종",
        "formula": "국내 상장 비레버리지·비인버스 ETF · 20일 평균 거래대금 100억 원 이상 · 1주 30만 원 이하 · 역할(배당·섹터·안전자산) 분산 · 손절 -3% / 익절 +5~7% 기본 스윙 룰",
        "explain": "거래세 0%인 국내 ETF 중 체결이 활발하고 30만 원 1회 예산에 맞는 5종을 골라 관찰 후보에 추가했어요. 매수 전에 손절가(-3%)·목표가(+5~7%)를 호가단위에 맞춰 확인하세요.",
    },
]


def now_kst(now_utc: datetime | None = None) -> datetime:
    base = now_utc or datetime.now(timezone.utc)
    if base.tzinfo is None:
        base = base.replace(tzinfo=timezone.utc)
    return base.astimezone(KST)


def _num(v):
    if v is None:
        return None
    if isinstance(v, (int, float)):
        return float(v)
    s = str(v).strip().replace(",", "")
    if not s:
        return None
    try:
        return float(s)
    except ValueError:
        return None


def _clean(v: float):
    """정수에 가까우면 int로, 아니면 소수 4자리로 저장한다."""
    i = int(round(v))
    return i if abs(v - i) < 1e-9 else round(v, 4)


def parse_rows(text: str) -> list[dict]:
    """siseJson 응답(파이썬 리스트 리터럴 형태)을 [{date, open, high, low, close, volume}]로 바꾼다."""
    text = (text or "").strip()
    if not text:
        raise ValueError("빈 응답")
    rows = ast.literal_eval(text)
    if not isinstance(rows, list) or len(rows) < 2:
        raise ValueError("행이 부족한 응답")
    out = []
    for row in rows[1:]:
        if not isinstance(row, (list, tuple)) or len(row) < 5:
            continue
        raw_date = str(row[0]).strip()
        if len(raw_date) != 8 or not raw_date.isdigit():
            continue
        close = _num(row[4])
        if close is None or close <= 0:
            continue
        open_ = _num(row[1]) if len(row) > 1 else None
        high = _num(row[2]) if len(row) > 2 else None
        low = _num(row[3]) if len(row) > 3 else None
        vol = _num(row[5]) if len(row) > 5 else None
        out.append({
            "date": raw_date,
            "open": _clean(open_ if open_ is not None else close),
            "high": _clean(high if high is not None else close),
            "low": _clean(low if low is not None else close),
            "close": _clean(close),
            "volume": _clean(vol if vol is not None and vol >= 0 else 0.0),
        })
    if not out:
        raise ValueError("유효한 일별 행 없음")
    out.sort(key=lambda r: r["date"])
    return out


def usable_rows(rows: list[dict], now: datetime) -> list[dict]:
    """지표 계산에 쓸 '완료된 거래일' 행만 고른다.

    - 15:35 KST 전(장중 포함)에는 오늘 행을 제외한다.
    - 15:35 KST 이후에는 오늘 행(확정 종가)을 포함한다.
    """
    kst = now.astimezone(KST) if now.tzinfo else now.replace(tzinfo=KST)
    today = kst.strftime("%Y%m%d")
    before_close = (kst.hour, kst.minute) < MARKET_CLOSE_HM
    return [r for r in rows if not (before_close and r["date"] == today)]


def iso_date(yyyymmdd: str) -> str:
    """'20261228' → '2026-12-28'."""
    d = str(yyyymmdd or "").strip()
    return f"{d[:4]}-{d[4:6]}-{d[6:8]}" if len(d) == 8 and d.isdigit() else ""


def build_candles(rows: list[dict], days: int = CANDLE_DAYS) -> list[list]:
    """v2.0.0: 일봉 차트용 최근 `days`거래일 배열 — [["YYYY-MM-DD", open, high, low, close, volume], ...] (오래된 순)."""
    out: list[list] = []
    for r in (rows or [])[-days:]:
        d = iso_date(r.get("date"))
        close = _num(r.get("close"))
        if not d or close is None or close <= 0:
            continue
        o = _num(r.get("open"))
        h = _num(r.get("high"))
        l = _num(r.get("low"))
        v = _num(r.get("volume"))
        out.append([
            d,
            _clean(o if o is not None and o > 0 else close),
            _clean(h if h is not None and h > 0 else max(o or close, close)),
            _clean(l if l is not None and l > 0 else min(o or close, close)),
            _clean(close),
            _clean(v if v is not None and v >= 0 else 0.0),
        ])
    return out


def latest_completed_close(rows: list[dict], now: datetime) -> dict:
    """가장 최근 완료된 거래일의 종가·전일 종가를 고른다."""
    usable = usable_rows(rows, now)
    if not usable:
        raise ValueError("완료된 거래일 행 없음")
    last = usable[-1]
    prev = usable[-2] if len(usable) >= 2 else None
    close = int(round(float(last["close"])))
    prev_close = int(round(float(prev["close"]))) if prev else close
    change = close - prev_close
    change_pct = round(change / prev_close * 100.0, 2) if prev_close > 0 else 0.0
    d = last["date"]
    return {
        "close": close,
        "prevClose": prev_close,
        "change": change,
        "changePct": change_pct,
        "tradeDate": f"{d[:4]}-{d[4:6]}-{d[6:8]}",
    }


def is_market_hours(now: datetime) -> bool:
    """평일 09:00~15:35 KST이면 True (이때는 장중 시세 INTRADAY로 저장)."""
    kst = now.astimezone(KST) if now.tzinfo else now.replace(tzinfo=KST)
    if kst.weekday() >= 5:
        return False
    hm = (kst.hour, kst.minute)
    return MARKET_OPEN_HM <= hm <= MARKET_LAST_HM


def fetch_daily(code: str, start: str, end: str, timeout: int = 20) -> list[dict]:
    url = SISE_URL.format(code=code, start=start, end=end)
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 (swing-paper price updater)"})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        text = resp.read().decode("utf-8", "replace")
    return parse_rows(text)


def parse_polling_price(text: str) -> dict:
    """네이버 모바일 실시간 시세 응답에서 현재가·체결시각·장 상태를 꺼낸다."""
    data = json.loads(text)
    datas = data.get("datas") if isinstance(data, dict) else None
    if not isinstance(datas, list) or not datas:
        raise ValueError("실시간 시세 데이터 없음")
    d = datas[0] if isinstance(datas[0], dict) else {}
    price = _num(d.get("closePriceRaw"))
    if price is None or price <= 0:
        price = _num(d.get("closePrice"))
    if price is None or price <= 0:
        raise ValueError("실시간 현재가 없음")
    return {
        "price": int(round(price)),
        "name": str(d.get("stockName") or "").strip(),
        "marketStatus": str(d.get("marketStatus") or "").strip().upper(),
        "tradedAt": str(d.get("localTradedAt") or "").strip(),
    }


def fetch_polling(code: str, timeout: int = 15) -> dict:
    url = POLL_URL.format(code=code)
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 (swing-paper price updater)"})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        text = resp.read().decode("utf-8", "replace")
    return parse_polling_price(text)


def is_intraday_today(info: dict, now: datetime) -> bool:
    """그 실시간 시세가 오늘(KST) 장중 체결 값인지 확인한다(휴장일의 어제 값 방지)."""
    kst = now.astimezone(KST) if now.tzinfo else now.replace(tzinfo=KST)
    today_iso = kst.strftime("%Y-%m-%d")
    traded = str((info or {}).get("tradedAt") or "")
    if traded:
        return traded[:10] == today_iso
    return str((info or {}).get("marketStatus") or "") == "OPEN"


def wilder_rsi(closes: list[float], period: int = 14):
    """Wilder RSI — 첫 평균은 단순평균, 이후 (이전평균×(n-1)+당일)/n으로 평활한다."""
    if len(closes) < period + 1:
        return None
    gains = []
    losses = []
    for i in range(1, len(closes)):
        diff = closes[i] - closes[i - 1]
        gains.append(max(diff, 0.0))
        losses.append(max(-diff, 0.0))
    avg_gain = sum(gains[:period]) / period
    avg_loss = sum(losses[:period]) / period
    for i in range(period, len(gains)):
        avg_gain = (avg_gain * (period - 1) + gains[i]) / period
        avg_loss = (avg_loss * (period - 1) + losses[i]) / period
    if avg_loss == 0:
        return 100.0
    rs = avg_gain / avg_loss
    return 100.0 - 100.0 / (1.0 + rs)


def compute_indicators(rows: list[dict]) -> dict | None:
    """완료된 일봉(rows)만으로 지표를 계산한다. 21거래일 미만이면 None."""
    if not rows or len(rows) < 21:
        return None
    closes = [float(r["close"]) for r in rows]
    highs = [float(r["high"]) for r in rows]
    lows = [float(r["low"]) for r in rows]
    vols = [float(r.get("volume") or 0.0) for r in rows]
    close = closes[-1]
    if close <= 0:
        return None

    ma5 = sum(closes[-5:]) / 5.0
    ma20 = sum(closes[-20:]) / 20.0
    ma20_5ago = (sum(closes[-25:-5]) / 20.0) if len(closes) >= 25 else None
    rsi = wilder_rsi(closes, 14)
    rsi_prev = wilder_rsi(closes[:-1], 14)

    prior = rows[-21:-1]  # 직전 20거래일(마지막 완료일 제외)
    prior_vols = vols[-21:-1]
    avg_vol = (sum(prior_vols) / len(prior_vols)) if prior_vols else 0.0
    vol_ratio = (vols[-1] / avg_vol) if avg_vol > 0 else 0.0

    prev_range = max(0.0, highs[-1] - lows[-1])
    prev_range_pct = (prev_range / close * 100.0) if close > 0 else 0.0
    high20 = max(highs[-20:])
    dd_high20 = ((high20 - close) / high20 * 100.0) if high20 > 0 else 0.0
    avg_turnover = sum(float(r["volume"] or 0.0) * float(r["close"]) for r in prior) / len(prior)
    prev_close = closes[-2] if len(closes) >= 2 else close
    day_change_pct = ((close - prev_close) / prev_close * 100.0) if prev_close > 0 else 0.0
    last_date = rows[-1]["date"]
    as_of_date = f"{last_date[:4]}-{last_date[4:6]}-{last_date[6:8]}"

    return {
        "asOfDate": as_of_date,
        "close": int(round(close)),
        "ma5": round(ma5, 2),
        "ma20": round(ma20, 2),
        "ma20Rising": bool(ma20_5ago is not None and ma20 > ma20_5ago),
        "distMa20Pct": round((close - ma20) / ma20 * 100.0, 2) if ma20 > 0 else 0.0,
        "rsi14": round(rsi, 2) if rsi is not None else None,
        "rsi14Prev": round(rsi_prev, 2) if rsi_prev is not None else None,
        "volRatio20": round(vol_ratio, 2),
        "prevRange": int(round(prev_range)),
        "prevRangePct": round(prev_range_pct, 2),
        "vbTarget": int(math.floor(close + 0.5 * prev_range + 0.5)),
        "ddHigh20Pct": round(dd_high20, 2),
        "avgTurnover20": int(round(avg_turnover)),
        "dayChangePct": round(day_change_pct, 2),
        "historyDays": len(rows),
    }


def _fmt_won(n) -> str:
    return f"{int(round(float(n))):,}"


def _fmt_turnover(won) -> str:
    v = float(won or 0)
    if v >= 1_000_000_000_000:
        return f"{v / 1_000_000_000_000:.1f}조원"
    return f"{v / 100_000_000:,.0f}억원"


def evaluate_signals(item_type: str, ind: dict | None, budget_limit: int = BUDGET_LIMIT) -> list[dict]:
    """완료 일봉 지표(ind)로 SNS 전략 매칭 신호를 만든다. [{id, label, reason}]."""
    if not ind:
        return []
    sigs = []
    close = ind.get("close")
    ma5 = ind.get("ma5")
    ma20 = ind.get("ma20")
    dist = ind.get("distMa20Pct")
    rsi = ind.get("rsi14")
    rsi_prev = ind.get("rsi14Prev")
    vol = ind.get("volRatio20")
    dd = ind.get("ddHigh20Pct")
    rng_pct = ind.get("prevRangePct")
    day_chg = ind.get("dayChangePct")
    rising = bool(ind.get("ma20Rising"))

    # ① 20일선 눌림목
    if (rising and dist is not None and -0.5 <= dist <= 5.0
            and dd is not None and 1.0 <= dd <= 12.0
            and vol is not None and rsi is not None and 40.0 <= rsi <= 65.0):
        sigs.append({
            "id": "pullback_ma20",
            "label": "20일선 눌림목",
            "reason": f"20일선 {dist:+.2f}% · RSI {rsi:.1f} · 거래량 {vol:.2f}x · 20일 고가 대비 -{dd:.1f}%",
        })

    # ② RSI(14) 과매도 반등
    if (rsi is not None and rsi_prev is not None and rsi <= 50.0
            and rsi > rsi_prev and day_chg is not None and day_chg > 0):
        zone = " · 과매도(≤30)" if rsi <= 30 else ""
        sigs.append({
            "id": "rsi_rebound",
            "label": "RSI 반등",
            "reason": f"RSI {rsi:.1f} (전일 {rsi_prev:.1f} → 반등) · 직전 거래일 {day_chg:+.2f}%{zone}",
        })

    # ③ 거래량 급증 돌파
    if (vol is not None and vol >= 1.5
            and day_chg is not None and 1.0 <= day_chg <= 8.0
            and close is not None and ma5 is not None and ma20 is not None
            and close >= ma5 and ma5 >= ma20
            and rsi is not None and 45.0 <= rsi <= 75.0):
        sigs.append({
            "id": "vol_breakout",
            "label": "거래량 돌파",
            "reason": f"거래량 {vol:.2f}x (20일 평균 대비) · 직전 거래일 {day_chg:+.2f}% · 5일선·20일선 위 · RSI {rsi:.1f}",
        })

    # ④ 변동성 돌파 (래리 윌리엄스, K=0.5) 관찰
    if (rng_pct is not None and rng_pct >= 1.5
            and close is not None and ma5 is not None and close > ma5):
        sigs.append({
            "id": "vb_watch",
            "label": "변동성 돌파",
            "reason": f"직전 거래일 변동폭 {rng_pct:.2f}% · 참고 돌파가 {_fmt_won(ind.get('vbTarget', 0))}원 (종가+{_fmt_won(ind.get('prevRange', 0))}×0.5) · 5일선 위",
        })

    # ⑤ 고유동성 ETF (거래세 0% · 1회 예산 안)
    if (item_type == "ETF"
            and float(ind.get("avgTurnover20") or 0) >= AVG_TURNOVER_MIN
            and close is not None and close <= budget_limit):
        sigs.append({
            "id": "high_liquidity_etf",
            "label": "고유동성 ETF",
            "reason": f"ETF 거래세 0% · 20일 평균 거래대금 {_fmt_turnover(ind.get('avgTurnover20'))} · 1주 {_fmt_won(close)}원",
        })

    return sigs


def _core(item: dict | None) -> dict:
    item = item or {}
    return {
        "close": item.get("close"),
        "prevClose": item.get("prevClose"),
        "change": item.get("change"),
        "changePct": item.get("changePct"),
        "tradeDate": item.get("tradeDate"),
        "stale": bool(item.get("stale", False)),
        "priceType": item.get("priceType") or "CLOSE",
        "asOf": item.get("asOf"),
        "fits300k": item.get("fits300k"),
        "open": item.get("open"),
        "high": item.get("high"),
        "low": item.get("low"),
        "volume": item.get("volume"),
        "candles": item.get("candles"),
        "indicators": item.get("indicators"),
        "signals": item.get("signals") or [],
    }


def merge_prices(prev: dict | None, fetched: dict, now_iso: str, types: dict | None = None,
                 names: dict | None = None, strategies: list | None = None,
                 etf_picks: list | None = None) -> tuple[dict, bool]:
    """기존 prices.json과 이번 조회 결과를 합친다.

    fetched: { code: {ok: bool, data?: {...}, error?: str} }
    반환: (new_prices, changed)
    """
    prev = prev if isinstance(prev, dict) else {}
    prev_items = prev.get("items") if isinstance(prev.get("items"), dict) else {}
    types = types or DEFAULT_TYPES
    if names is None:
        names = {w["code"]: w["name"] for w in DEFAULT_WATCHLIST}
    managed = [w["code"] for w in DEFAULT_WATCHLIST]
    items = dict(prev_items)

    for code, res in fetched.items():
        base = {"name": names.get(code) or items.get(code, {}).get("name", code),
                "type": types.get(code, items.get(code, {}).get("type", "STOCK"))}
        if res.get("ok") and isinstance(res.get("data"), dict):
            item = {
                "name": base["name"],
                "type": base["type"],
                **res["data"],
                "stale": False,
            }
        else:
            old = items.get(code)
            if isinstance(old, dict) and isinstance(old.get("close"), (int, float)) and old.get("close") is not None:
                item = dict(old)
                item["name"] = old.get("name", base["name"])
                item["type"] = old.get("type", base["type"])
                item["stale"] = True
                if res.get("error"):
                    item["error"] = str(res["error"])[:160]
            else:
                item = {
                    "name": base["name"],
                    "type": base["type"],
                    "close": None,
                    "prevClose": None,
                    "change": None,
                    "changePct": None,
                    "tradeDate": None,
                    "stale": True,
                    "error": str(res.get("error") or "조회 실패")[:160],
                }
        items[code] = item

    # 기본 유니버스 순서를 앞에 두고, 나머지(추가 종목)는 코드 순으로 뒤에 붙인다
    ordered_codes = [c for c in managed if c in items] + sorted([c for c in items if c not in managed])
    new_items = {c: items[c] for c in ordered_codes}

    old_core = {c: _core(prev_items.get(c)) for c in ordered_codes}
    new_core = {c: _core(new_items.get(c)) for c in ordered_codes}
    changed = (old_core != new_core) or (prev.get("source") != SOURCE)
    if strategies is not None:
        changed = changed or (prev.get("strategies") != strategies)
    if etf_picks is not None:
        changed = changed or (prev.get("etfPicks") != etf_picks)
    updated_at = now_iso if (changed or not prev.get("updatedAt")) else prev["updatedAt"]
    out = {"updatedAt": updated_at, "source": SOURCE}
    if strategies is not None:
        out["strategies"] = strategies
    elif isinstance(prev.get("strategies"), list):
        out["strategies"] = prev["strategies"]
    if etf_picks is not None:
        out["etfPicks"] = etf_picks
    elif isinstance(prev.get("etfPicks"), list):
        out["etfPicks"] = prev["etfPicks"]
    out["items"] = new_items
    return out, changed


def update(out_path: str, extra_codes: list[str] | None = None, now_utc: datetime | None = None,
           timeout: int = 20) -> dict:
    now = (now_utc or datetime.now(timezone.utc))
    if now.tzinfo is None:
        now = now.replace(tzinfo=timezone.utc)
    now_iso = now.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    kst = now_kst(now)
    end = kst.strftime("%Y%m%d")
    start = (kst - timedelta(days=HISTORY_DAYS)).strftime("%Y%m%d")
    today_s = kst.strftime("%Y%m%d")
    today_iso = kst.strftime("%Y-%m-%d")
    in_session = is_market_hours(kst)

    types = dict(DEFAULT_TYPES)
    codes = [w["code"] for w in DEFAULT_WATCHLIST]
    names = {w["code"]: w["name"] for w in DEFAULT_WATCHLIST}
    for c in (extra_codes or []):
        c = "".join(ch for ch in str(c) if ch.isdigit())[:6]
        if len(c) == 6 and c not in codes:
            codes.append(c)
            names.setdefault(c, c)
            types.setdefault(c, "STOCK")

    prev = None
    if os.path.exists(out_path):
        try:
            with open(out_path, "r", encoding="utf-8") as f:
                prev = json.load(f)
        except Exception as e:  # 손상된 기존 파일은 무시하고 새로 만든다
            print(f"[warn] 기존 prices.json을 읽지 못했습니다: {e}", file=sys.stderr)

    fetched = {}
    for code in codes:
        try:
            rows = fetch_daily(code, start, end, timeout=timeout)
            usable = usable_rows(rows, kst)
            if len(usable) < 21:
                raise ValueError(f"완료 거래일 이력 부족({len(usable)}일)")
            picked = latest_completed_close(rows, kst)
            ind = compute_indicators(usable)
            sigs = evaluate_signals(types.get(code, "STOCK"), ind)

            price_type = "CLOSE"
            as_of = None
            close_price = int(picked["close"])
            prev_close = int(picked["prevClose"])
            trade_date = picked["tradeDate"]

            if in_session:
                intraday = None
                try:
                    poll = fetch_polling(code, timeout=min(timeout, 15))
                    if is_intraday_today(poll, kst) and poll.get("price", 0) > 0:
                        intraday = int(poll["price"])
                except Exception:
                    intraday = None
                if intraday is None:
                    today_row = next((r for r in rows if r["date"] == today_s), None)
                    if today_row is not None and float(today_row.get("close") or 0) > 0:
                        intraday = int(round(float(today_row["close"])))
                if intraday is not None and intraday > 0:
                    # 직전 완료 거래일 종가 대비 장중 등락률
                    base_close = int(round(float(usable[-1]["close"])))
                    close_price = intraday
                    prev_close = base_close
                    trade_date = today_iso
                    price_type = "INTRADAY"
                    as_of = now_iso

            change = close_price - prev_close
            change_pct = round(change / prev_close * 100.0, 2) if prev_close > 0 else 0.0
            # v2.0.0: 최근 20거래일 일봉 + 최신 일봉의 시가·고가·저가·거래량 (장중이면 오늘 행, 마감 뒤면 확정 일봉)
            candles = build_candles(rows)
            day_row = rows[-1]
            data = {
                "close": close_price,
                "prevClose": prev_close,
                "change": change,
                "changePct": change_pct,
                "tradeDate": trade_date,
                "priceType": price_type,
                "asOf": as_of,
                "fits300k": bool(close_price <= BUDGET_LIMIT),
                "open": day_row.get("open"),
                "high": day_row.get("high"),
                "low": day_row.get("low"),
                "volume": day_row.get("volume"),
                "candles": candles,
                "indicators": ind,
                "signals": sigs,
            }
            fetched[code] = {"ok": True, "data": data}
            tag = "장중" if price_type == "INTRADAY" else "종가"
            sig_names = ",".join(s["id"] for s in sigs) or "-"
            print(f"[ok]   {code} {names.get(code, '')}: {tag} {trade_date} {close_price:,}원 ({change_pct:+.2f}%) · 일봉 {len(candles)}개 · 신호 {sig_names}")
        except Exception as e:
            msg = f"{type(e).__name__}: {e}"
            fetched[code] = {"ok": False, "error": msg}
            print(f"[fail] {code} {names.get(code, '')}: {msg}", file=sys.stderr)
        if code != codes[-1]:
            time.sleep(0.25)  # 연속 요청 예의

    merged, changed = merge_prices(prev, fetched, now_iso, types, names, strategies=STRATEGIES, etf_picks=ETF_PICKS)

    os.makedirs(os.path.dirname(os.path.abspath(out_path)), exist_ok=True)
    tmp = out_path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(merged, f, ensure_ascii=False, indent=2)
        f.write("\n")
    os.replace(tmp, out_path)
    print(f"[done] {out_path} · changed={changed} · updatedAt={merged['updatedAt']}")
    return merged


def _sample_rows(n: int = 30) -> list[dict]:
    rows = []
    for i in range(n):
        d = (datetime(2026, 11, 1) + timedelta(days=i)).strftime("%Y%m%d")
        close = 100 + i * 10
        rows.append({"date": d, "open": close - 5, "high": close + 5, "low": close - 10,
                     "close": close, "volume": 1000 + i * 10})
    return rows


def _ind(**over) -> dict:
    base = {
        "asOfDate": "2026-12-24", "close": 10000, "ma5": 9900.0, "ma20": 9500.0, "ma20Rising": False,
        "distMa20Pct": 5.26, "rsi14": 55.0, "rsi14Prev": 55.0, "volRatio20": 1.0, "prevRange": 50,
        "prevRangePct": 0.5, "vbTarget": 10025, "ddHigh20Pct": 4.0, "avgTurnover20": 5_000_000_000,
        "dayChangePct": 0.5, "historyDays": 60,
    }
    base.update(over)
    return base


def self_test() -> int:
    now_open = datetime(2026, 12, 28, 12, 0, tzinfo=KST)  # 장중
    rows = [
        {"date": "20261223", "close": 182300},
        {"date": "20261224", "close": 183900},
        {"date": "20261228", "close": 181100},
    ]
    r = latest_completed_close(rows, now_open)
    assert r["tradeDate"] == "2026-12-24" and r["close"] == 183900 and r["prevClose"] == 182300, r
    assert r["change"] == 1600 and abs(r["changePct"] - 0.88) < 0.01, r

    now_closed = datetime(2026, 12, 28, 16, 5, tzinfo=KST)
    r2 = latest_completed_close(rows, now_closed)
    assert r2["tradeDate"] == "2026-12-28" and r2["close"] == 181100 and r2["prevClose"] == 183900, r2

    # 금요일 크리스마스 휴장 → 다음 주 월요일 장 시작 전엔 24일 종가 유지
    r3 = latest_completed_close(rows[:2], now_open)
    assert r3["tradeDate"] == "2026-12-24" and r3["close"] == 183900, r3

    # 장중 시세 판정: 평일 09:00~15:35 KST만 INTRADAY
    assert is_market_hours(datetime(2026, 12, 28, 9, 0, tzinfo=KST)) is True
    assert is_market_hours(datetime(2026, 12, 28, 12, 0, tzinfo=KST)) is True
    assert is_market_hours(datetime(2026, 12, 28, 15, 35, tzinfo=KST)) is True
    assert is_market_hours(datetime(2026, 12, 28, 15, 36, tzinfo=KST)) is False
    assert is_market_hours(datetime(2026, 12, 28, 8, 59, tzinfo=KST)) is False
    assert is_market_hours(datetime(2026, 12, 27, 12, 0, tzinfo=KST)) is False  # 일요일

    # parse_rows: OHLCV를 모두 보존한다
    sample = ("[['날짜', '시가', '고가', '저가', '종가', '거래량', '외국인소진율'],\n"
              " ['20261223', 180600, 185700, 179100, 182300, 16117509, 45.56],\n"
              " ['20261224', 184100, 185000, 181600, 183900, 12222643, 45.55]]")
    pr = parse_rows(sample)
    assert len(pr) == 2 and pr[1]["date"] == "20261224" and pr[1]["close"] == 183900, pr
    assert pr[1]["open"] == 184100 and pr[1]["high"] == 185000 and pr[1]["low"] == 181600, pr[1]
    assert pr[1]["volume"] == 12222643, pr[1]

    # 실시간 시세 응답 파싱
    poll = parse_polling_price(json.dumps({"pollingInterval": 7000, "datas": [{
        "itemCode": "005930", "stockName": "삼성전자", "closePrice": "181,300",
        "closePriceRaw": "181300", "marketStatus": "OPEN",
        "localTradedAt": "2026-12-28T12:29:58.123456+09:00"}]}))
    assert poll["price"] == 181300 and poll["marketStatus"] == "OPEN", poll
    assert is_intraday_today(poll, now_open) is True
    assert is_intraday_today(poll, datetime(2026, 12, 29, 10, 0, tzinfo=KST)) is False
    poll_fallback = parse_polling_price('{"datas":[{"closePrice":"80,400"}]}')
    assert poll_fallback["price"] == 80400, poll_fallback

    # 지표: 합성 상승 추세 30일
    srows = _sample_rows(30)
    # v2.0.0: 최근 20거래일 일봉 배열 — 오래된 순 · [YYYY-MM-DD, open, high, low, close, volume]
    sc = build_candles(srows)
    assert len(sc) == CANDLE_DAYS == 20, len(sc)
    assert sc[0] == ["2026-11-11", 195, 205, 190, 200, 1100], sc[0]
    assert sc[-1] == ["2026-11-30", 385, 395, 380, 390, 1290], sc[-1]
    assert all(len(c) == 6 and len(c[0]) == 10 and c[0][4] == "-" for c in sc), sc
    assert build_candles(srows[:3])[0] == ["2026-11-01", 95, 105, 90, 100, 1000], build_candles(srows[:3])
    assert iso_date("20261228") == "2026-12-28" and iso_date("bad") == ""
    ind = compute_indicators(srows)
    assert ind is not None, ind
    assert ind["asOfDate"] == srows[-1]["date"][:4] + "-" + srows[-1]["date"][4:6] + "-" + srows[-1]["date"][6:8], ind
    assert ind["close"] == 390 and ind["ma5"] == 370.0 and ind["ma20"] == 295.0, ind
    assert ind["ma20Rising"] is True and ind["distMa20Pct"] == 32.2, ind
    assert ind["rsi14"] == 100.0 and ind["rsi14Prev"] == 100.0, ind
    assert ind["volRatio20"] == round(1290 / 1185, 2), ind
    assert ind["prevRange"] == 15 and ind["prevRangePct"] == 3.85 and ind["vbTarget"] == 398, ind
    assert ind["ddHigh20Pct"] == 1.27 and ind["dayChangePct"] == 2.63 and ind["historyDays"] == 30, ind
    exp_turn = sum(r["volume"] * r["close"] for r in srows[-21:-1]) / 20.0
    assert ind["avgTurnover20"] == int(round(exp_turn)), ind
    assert compute_indicators(srows[:20]) is None  # 21거래일 미만

    # Wilder RSI: 하락만 이어지면 0
    assert wilder_rsi([100 - i for i in range(20)]) == 0.0

    # 신호 규칙
    assert [s["id"] for s in evaluate_signals("STOCK", ind)] == ["vb_watch"], evaluate_signals("STOCK", ind)

    pull = _ind(ma20Rising=True, close=10000, ma5=9900, ma20=9900, distMa20Pct=1.0, ddHigh20Pct=4.0,
                rsi14=55.0, rsi14Prev=56.0, volRatio20=1.0, prevRangePct=0.5, dayChangePct=-0.5)
    assert [s["id"] for s in evaluate_signals("STOCK", pull)] == ["pullback_ma20"], evaluate_signals("STOCK", pull)

    rsi = _ind(distMa20Pct=8.0, rsi14=46.0, rsi14Prev=44.0, dayChangePct=0.8, prevRangePct=1.0)
    assert [s["id"] for s in evaluate_signals("STOCK", rsi)] == ["rsi_rebound"], evaluate_signals("STOCK", rsi)

    volb = _ind(distMa20Pct=8.0, ma20Rising=False, close=10000, ma5=9900, ma20=9800, volRatio20=1.6,
                dayChangePct=3.0, rsi14=60.0, rsi14Prev=61.0, prevRangePct=1.0)
    assert [s["id"] for s in evaluate_signals("STOCK", volb)] == ["vol_breakout"], evaluate_signals("STOCK", volb)

    vb = _ind(distMa20Pct=1.0, ma20Rising=False, close=10000, ma5=9900, ma20=9500, ddHigh20Pct=0.5,
              prevRangePct=2.0)
    assert [s["id"] for s in evaluate_signals("STOCK", vb)] == ["vb_watch"], evaluate_signals("STOCK", vb)

    etf = _ind(distMa20Pct=8.0, close=50000, ma5=49000, ma20=48000, rsi14=60.0, rsi14Prev=61.0,
               ddHigh20Pct=0.2, prevRangePct=0.5, dayChangePct=0.1, avgTurnover20=20_000_000_000)
    assert [s["id"] for s in evaluate_signals("ETF", etf)] == ["high_liquidity_etf"], evaluate_signals("ETF", etf)
    cheap_etf = dict(etf, avgTurnover20=1_000_000_000)
    assert evaluate_signals("ETF", cheap_etf) == []
    assert evaluate_signals("STOCK", etf) == []
    assert evaluate_signals("STOCK", None) == []
    for s in evaluate_signals("STOCK", ind) + evaluate_signals("STOCK", pull) + evaluate_signals("ETF", etf):
        assert s["label"] and s["reason"], s

    prev = {"updatedAt": "2026-12-27T07:05:00Z", "source": SOURCE, "items": {
        "005930": {"name": "삼성전자", "type": "STOCK", "close": 182300, "prevClose": 180000, "change": 2300, "changePct": 1.28, "tradeDate": "2026-12-23", "stale": False}
    }}
    f = {"005930": {"ok": True, "data": r}}
    m, changed = merge_prices(prev, f, "2026-12-28T03:05:00Z")
    assert changed is True and m["updatedAt"] == "2026-12-28T03:05:00Z", m
    m2, changed2 = merge_prices(m, f, "2026-12-29T07:05:00Z")
    assert changed2 is False and m2["updatedAt"] == m["updatedAt"], m2
    # 실패 시 기존 값 유지 + stale, 값이 없으면 0 대신 null
    m3, changed3 = merge_prices(prev, {"005930": {"ok": False, "error": "HTTPError 429"}}, "2026-12-28T03:05:00Z")
    assert changed3 is True and m3["items"]["005930"]["close"] == 182300 and m3["items"]["005930"]["stale"] is True, m3
    fresh, _ = merge_prices(None, {"005930": {"ok": False, "error": "timeout"}}, "2026-12-28T03:05:00Z")
    assert fresh["items"]["005930"]["close"] is None and fresh["items"]["005930"]["stale"] is True, fresh

    # 확장 스키마(장중/지표/신호/전략) + 변경 감지
    full = dict(r, priceType="INTRADAY", asOf="2026-12-28T03:05:00Z", fits300k=True,
                indicators=ind, signals=evaluate_signals("STOCK", ind))
    m4, changed4 = merge_prices(prev, {"005930": {"ok": True, "data": full}}, "2026-12-28T03:05:00Z", strategies=STRATEGIES)
    assert changed4 is True and m4["strategies"] == STRATEGIES and m4["items"]["005930"]["priceType"] == "INTRADAY", m4
    assert m4["items"]["005930"]["signals"][0]["id"] == "vb_watch", m4
    m5, changed5 = merge_prices(m4, {"005930": {"ok": True, "data": full}}, "2026-12-28T03:20:00Z", strategies=STRATEGIES)
    assert changed5 is False and m5["updatedAt"] == "2026-12-28T03:05:00Z", m5
    full2 = dict(full, asOf="2026-12-28T03:20:00Z")
    m6, changed6 = merge_prices(m4, {"005930": {"ok": True, "data": full2}}, "2026-12-28T03:20:00Z", strategies=STRATEGIES)
    assert changed6 is True and m6["updatedAt"] == "2026-12-28T03:20:00Z", m6
    close_data = dict(full, priceType="CLOSE", asOf=None)
    m7, changed7 = merge_prices(m4, {"005930": {"ok": True, "data": close_data}}, "2026-12-28T07:05:00Z", strategies=STRATEGIES)
    assert changed7 is True and m7["items"]["005930"]["asOf"] is None and m7["items"]["005930"]["priceType"] == "CLOSE", m7
    # 전략 문구가 바뀌면 커밋 대상
    m8, changed8 = merge_prices(m7, {"005930": {"ok": True, "data": close_data}}, "2026-12-28T07:20:00Z", strategies=STRATEGIES[:4])
    assert changed8 is True and len(m8["strategies"]) == 4, m8
    # v2.0.0: candles / 시가·고가·저가·거래량이 바뀌면 변경으로 감지한다
    with_cc = dict(close_data, open=80000, high=81240, low=79380, volume=15400647, candles=sc)
    m9, changed9 = merge_prices(m7, {"005930": {"ok": True, "data": with_cc}}, "2026-12-28T07:25:00Z", strategies=STRATEGIES[:4])
    assert changed9 is True and m9["items"]["005930"]["candles"][-1][4] == 390, m9["items"]["005930"]["candles"][-1]
    assert m9["items"]["005930"]["open"] == 80000 and m9["items"]["005930"]["volume"] == 15400647, m9["items"]["005930"]["volume"]
    m10, changed10 = merge_prices(m9, {"005930": {"ok": True, "data": with_cc}}, "2026-12-28T07:30:00Z", strategies=STRATEGIES[:4])
    assert changed10 is False and m10["updatedAt"] == m9["updatedAt"], m10
    cc2 = list(sc); cc2[-1] = list(cc2[-1]); cc2[-1][4] = 391
    m11, changed11 = merge_prices(m9, {"005930": {"ok": True, "data": dict(with_cc, candles=cc2)}}, "2026-12-28T07:35:00Z", strategies=STRATEGIES[:4])
    assert changed11 is True and m11["items"]["005930"]["candles"][-1][4] == 391, m11["items"]["005930"]["candles"][-1]
    # 실패 시 기존 candles·시가·고가·저가·거래량도 유지
    m12, _ = merge_prices(m9, {"005930": {"ok": False, "error": "timeout"}}, "2026-12-28T07:40:00Z", strategies=STRATEGIES[:4])
    assert m12["items"]["005930"]["stale"] is True and m12["items"]["005930"]["candles"] == sc, m12["items"]["005930"]["candles"]

    assert len(DEFAULT_WATCHLIST) == 20
    assert sum(1 for w in DEFAULT_WATCHLIST if w["type"] == "ETF") == 11
    assert sum(1 for w in DEFAULT_WATCHLIST if w["type"] == "STOCK") == 9
    assert [w["code"] for w in DEFAULT_WATCHLIST[:5]] == ["069500", "229200", "360750", "005930", "000660"]
    assert len({w["code"] for w in DEFAULT_WATCHLIST}) == 20
    assert {s["id"] for s in STRATEGIES} >= {"pullback_ma20", "rsi_rebound", "vol_breakout", "vb_watch", "etf_swing_pick"}

    # v2.1.0: ETF 스윙 추천 5종 — 유니버스 ETF · 30만 원 이하 · 비레버리지/비인버스 · 이유 1줄
    assert len(ETF_PICKS) == 5
    assert len({p["code"] for p in ETF_PICKS}) == 5
    by_code = {w["code"]: w for w in DEFAULT_WATCHLIST}
    assert all(p["code"] in by_code and by_code[p["code"]]["type"] == "ETF" for p in ETF_PICKS), ETF_PICKS
    assert all(p["reason"] and p["role"] for p in ETF_PICKS)
    banned = ("레버리지", "인버스", "2X", "3X")
    assert not any(b in by_code[p["code"]]["name"] for p in ETF_PICKS for b in banned), ETF_PICKS
    # etfPicks 메타데이터를 merge_prices가 내보내고 변경을 감지한다
    m13, changed13 = merge_prices(prev, {"005930": {"ok": True, "data": close_data}},
                                  "2026-12-28T07:45:00Z", strategies=STRATEGIES, etf_picks=ETF_PICKS)
    assert m13.get("etfPicks") == ETF_PICKS and changed13 is True, m13.get("etfPicks")
    m14, changed14 = merge_prices(m13, {"005930": {"ok": True, "data": close_data}},
                                  "2026-12-28T07:50:00Z", strategies=STRATEGIES, etf_picks=ETF_PICKS)
    assert changed14 is False and m14.get("etfPicks") == ETF_PICKS, m14.get("etfPicks")
    # etf_picks 인자를 생략하면 기존 etfPicks를 보존한다
    m15, _ = merge_prices(m13, {"005930": {"ok": True, "data": close_data}},
                          "2026-12-28T07:55:00Z", strategies=STRATEGIES)
    assert m15.get("etfPicks") == ETF_PICKS, m15.get("etfPicks")

    print("self-test OK")
    return 0


def _parse_now_arg(s: str | None) -> datetime | None:
    if not s:
        return None
    dt = datetime.fromisoformat(s.replace("Z", "+00:00"))
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=KST)
    return dt.astimezone(timezone.utc)


def main() -> int:
    ap = argparse.ArgumentParser(description="실전모의투자(swing-paper) KRX 시세·관찰 후보 갱신")
    ap.add_argument("--out", default=os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "prices.json"))
    ap.add_argument("--codes", default="", help="추가로 갱신할 6자리 종목코드(쉼표 구분)")
    ap.add_argument("--timeout", type=int, default=20)
    ap.add_argument("--now", default="", help="테스트용 기준 시각 ISO(예: 2026-12-28T16:05:00+09:00)")
    ap.add_argument("--self-test", action="store_true")
    args = ap.parse_args()
    if args.self_test:
        return self_test()
    extra = [c.strip() for c in args.codes.split(",") if c.strip()]
    update(args.out, extra_codes=extra, now_utc=_parse_now_arg(args.now), timeout=args.timeout)
    return 0


if __name__ == "__main__":
    sys.exit(main())
