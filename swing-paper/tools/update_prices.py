#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""100만 원 단기 스윙 모의일지 — KRX 종가 자동 갱신 스크립트

· 기본 관심종목 5개(069500·229200·360750·005930·000660)의 **가장 최근 완료된 거래일 종가**를
  네이버 금융 일별 시세(siseJson.naver)에서 가져와 `swing-paper/prices.json`에 쓴다.
· 인증·캡차 없이 동작하며 외부 패키지가 필요 없다(파이썬 표준 라이브러리만).
· 장 마감(15:30 KST) 전에 실행되면 오늘 행(장중 스냅샷)은 제외하고 직전 거래일 종가를 쓴다.
  15:35 KST 이후부터는 오늘 종가를 포함한다(워크플로 스케줄 16:05 KST).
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
import os
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timedelta, timezone

KST = timezone(timedelta(hours=9))
SOURCE = "naver-finance-siseJson"
SISE_URL = "https://api.finance.naver.com/siseJson.naver?symbol={code}&requestType=1&startTime={start}&endTime={end}&timeframe=day"
MARKET_CLOSE_HM = (15, 35)  # 이 시각(KST) 전에는 오늘 행을 장중 값으로 보고 제외한다

DEFAULT_WATCHLIST = [
    {"code": "069500", "name": "KODEX 200", "type": "ETF"},
    {"code": "229200", "name": "KODEX 코스닥150", "type": "ETF"},
    {"code": "360750", "name": "TIGER 미국S&P500", "type": "ETF"},
    {"code": "005930", "name": "삼성전자", "type": "STOCK"},
    {"code": "000660", "name": "SK하이닉스", "type": "STOCK"},
]
DEFAULT_TYPES = {w["code"]: w["type"] for w in DEFAULT_WATCHLIST}


def now_kst(now_utc: datetime | None = None) -> datetime:
    base = now_utc or datetime.now(timezone.utc)
    if base.tzinfo is None:
        base = base.replace(tzinfo=timezone.utc)
    return base.astimezone(KST)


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
        close = float(row[4])
        if close <= 0:
            continue
        out.append({"date": raw_date, "close": int(round(close))})
    if not out:
        raise ValueError("유효한 일별 행 없음")
    out.sort(key=lambda r: r["date"])
    return out


def latest_completed_close(rows: list[dict], now: datetime) -> dict:
    """가장 최근 완료된 거래일의 종가·전일 종가를 고른다.

    - 오늘 행이 있고 지금이 15:35 KST 전이면(장중) 오늘 행을 제외한다.
    - 오늘 행이 있고 15:35 KST 이후면 오늘 종가를 쓴다.
    """
    kst = now.astimezone(KST) if now.tzinfo else now.replace(tzinfo=KST)
    today = kst.strftime("%Y%m%d")
    before_close = (kst.hour, kst.minute) < MARKET_CLOSE_HM
    usable = [r for r in rows if not (before_close and r["date"] == today)]
    if not usable:
        raise ValueError("완료된 거래일 행 없음")
    last = usable[-1]
    prev = usable[-2] if len(usable) >= 2 else None
    close = int(last["close"])
    prev_close = int(prev["close"]) if prev else close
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


def fetch_daily(code: str, start: str, end: str, timeout: int = 20) -> list[dict]:
    url = SISE_URL.format(code=code, start=start, end=end)
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 (swing-paper price updater)"})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        text = resp.read().decode("utf-8", "replace")
    return parse_rows(text)


def _core(item: dict | None) -> dict:
    item = item or {}
    return {
        "close": item.get("close"),
        "prevClose": item.get("prevClose"),
        "change": item.get("change"),
        "changePct": item.get("changePct"),
        "tradeDate": item.get("tradeDate"),
        "stale": bool(item.get("stale", False)),
    }


def merge_prices(prev: dict | None, fetched: dict, now_iso: str, types: dict | None = None, names: dict | None = None) -> tuple[dict, bool]:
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
        base = {"name": names.get(code) or items.get(code, {}).get("name", code), "type": types.get(code, items.get(code, {}).get("type", "STOCK"))}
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

    # 기본 5개 순서를 앞에 두고, 나머지(추가 종목)는 코드 순으로 뒤에 붙인다
    ordered_codes = [c for c in managed if c in items] + sorted([c for c in items if c not in managed])
    new_items = {c: items[c] for c in ordered_codes}

    old_core = {c: _core(prev_items.get(c)) for c in ordered_codes}
    new_core = {c: _core(new_items.get(c)) for c in ordered_codes}
    changed = (old_core != new_core) or (prev.get("source") != SOURCE)
    updated_at = now_iso if (changed or not prev.get("updatedAt")) else prev["updatedAt"]
    out = {"updatedAt": updated_at, "source": SOURCE, "items": new_items}
    return out, changed


def update(out_path: str, extra_codes: list[str] | None = None, now_utc: datetime | None = None, timeout: int = 20) -> dict:
    now = (now_utc or datetime.now(timezone.utc))
    if now.tzinfo is None:
        now = now.replace(tzinfo=timezone.utc)
    now_iso = now.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    kst = now_kst(now)
    end = kst.strftime("%Y%m%d")
    start = (kst - timedelta(days=24)).strftime("%Y%m%d")

    types = dict(DEFAULT_TYPES)
    codes = [w["code"] for w in DEFAULT_WATCHLIST]
    names = {w["code"]: w["name"] for w in DEFAULT_WATCHLIST}
    for c in (extra_codes or []):
        c = "".join(ch for ch in str(c) if ch.isdigit())[:6]
        if len(c) == 6 and c not in codes:
            codes.append(c)
            names.setdefault(c, c)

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
            picked = latest_completed_close(rows, kst)
            fetched[code] = {"ok": True, "data": picked}
            print(f"[ok]   {code} {names.get(code, '')}: {picked['tradeDate']} 종가 {picked['close']:,}원 ({picked['changePct']:+.2f}%)")
        except Exception as e:
            msg = f"{type(e).__name__}: {e}"
            fetched[code] = {"ok": False, "error": msg}
            print(f"[fail] {code} {names.get(code, '')}: {msg}", file=sys.stderr)
        if code != codes[-1]:
            time.sleep(0.25)  # 연속 요청 예의

    merged, changed = merge_prices(prev, fetched, now_iso, types, names)

    os.makedirs(os.path.dirname(os.path.abspath(out_path)), exist_ok=True)
    tmp = out_path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(merged, f, ensure_ascii=False, indent=2)
        f.write("\n")
    os.replace(tmp, out_path)
    print(f"[done] {out_path} · changed={changed} · updatedAt={merged['updatedAt']}")
    return merged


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
    print("self-test OK")
    return 0


def main() -> int:
    ap = argparse.ArgumentParser(description="swing-paper KRX 종가 갱신")
    ap.add_argument("--out", default=os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "prices.json"))
    ap.add_argument("--codes", default="", help="추가로 갱신할 6자리 종목코드(쉼표 구분)")
    ap.add_argument("--timeout", type=int, default=20)
    ap.add_argument("--self-test", action="store_true")
    args = ap.parse_args()
    if args.self_test:
        return self_test()
    extra = [c.strip() for c in args.codes.split(",") if c.strip()]
    update(args.out, extra_codes=extra, timeout=args.timeout)
    return 0


if __name__ == "__main__":
    sys.exit(main())
