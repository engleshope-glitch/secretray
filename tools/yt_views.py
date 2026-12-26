#!/usr/bin/env python3
"""쌀먹 대시보드용 유튜브 3채널 누적 조회수 일일 스냅샷 수집기 (로그인·API 키 불필요).

채널의 공개 탭(/videos, /shorts)에서 영상 ID를 모으고, 각 영상 페이지의
"viewCount"를 읽어 채널 누적 조회수(= 공개 영상 조회수 합)를 구한다.
결과는 repos/secretray/ssalmeok/youtube-views.json 에 날짜별 history 로 쌓이고,
직전 스냅샷 대비 증감(delta_views) 을 함께 계산한다.
(방울이 쓰는 side-income.json 과는 분리 → 커밋 충돌 없음)

사용법:
  python3 scripts/yt_views.py                       # 기본 3채널 · 기본 저장 경로
  python3 scripts/yt_views.py --store /tmp/t.json --date 2026-12-17
  python3 scripts/yt_views.py --channels "https://www.youtube.com/@calmmoment-y4g"

주의: 공개 페이지는 유튜브 집계 지연이 있어 몇 분~몇 시간 늦을 수 있다.
하루 단위 비교에는 영향이 없다.
"""
import argparse
import concurrent.futures
import gzip
import json
import os
import re
import sys
import time
import urllib.request
from datetime import datetime, timedelta, timezone

KST = timezone(timedelta(hours=9))
UA = {
    "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                  " (KHTML, like Gecko) Chrome/126.0 Safari/537.36",
    "Accept-Language": "ko-KR,ko;q=0.9",
}

DEFAULT_STORE = "repos/secretray/ssalmeok/youtube-views.json"

# 병렬 조회 설정 (2026-12-27: 영상별 직렬 조회 + sleep(1) 로 120~180초 타임아웃이 나던 것을
# 채널 탭·영상 페이지 모두 ThreadPoolExecutor 병렬 수집으로 바꿔 수 초 내에 끝낸다)
FETCH_TIMEOUT = 15
FETCH_RETRIES = 2
WORKERS = 6

# 단톡방 id 315 (방울) 로 받은 유튜브 3채널 공개 URL
CHANNELS = [
    {
        "key": "misic_lofi",
        "name": "misic lofi",
        "handle": "@misiclofi-u8e",
        "channelId": "UCWruqrW_SV5v_0NdKufPHcA",
        "url": "https://www.youtube.com/channel/UCWruqrW_SV5v_0NdKufPHcA",
    },
    {
        "key": "deep_rain_sleep",
        "name": "빗소리 수면 Deep Rain Sleep",
        "handle": "@deeprainsleepasmr-s7z",
        "channelId": "UCvN9O6GxeEnAOueC7BHctbg",
        "url": "https://www.youtube.com/channel/UCvN9O6GxeEnAOueC7BHctbg",
    },
    {
        "key": "calm_moment",
        "name": "잠깐 힐링 Calm Moment",
        "handle": "@calmmoment-y4g",
        "channelId": "UCn4TmIuvgdy7iubRwVfo98Q",
        "url": "https://www.youtube.com/channel/UCn4TmIuvgdy7iubRwVfo98Q",
    },
]


def log(verbose, msg):
    """--verbose 일 때 stderr 로 단계별 진행·소요 시간을 남긴다(stdout JSON 파싱 방해 없음)."""
    if verbose:
        print(f"[yt_views] {msg}", file=sys.stderr, flush=True)


def fetch(url, retries=FETCH_RETRIES, timeout=FETCH_TIMEOUT):
    last = None
    for i in range(retries):
        try:
            req = urllib.request.Request(url, headers=UA)
            with urllib.request.urlopen(req, timeout=timeout) as f:
                data = f.read()
                if f.headers.get("Content-Encoding") == "gzip":
                    data = gzip.decompress(data)
                return data.decode("utf-8", "replace")
        except Exception as e:  # noqa: BLE001
            last = e
            if i < retries - 1:
                time.sleep(1 + i)
    raise last


def channel_path(target):
    """'@foo', 'foo', 'https://www.youtube.com/@foo', 채널 URL → 경로 조각."""
    s = str(target).strip().rstrip("/")
    m = re.search(r"youtube\.com/(@[\w.\-]+|channel/UC[\w-]{20,})", s)
    if m:
        return m.group(1)
    if s.startswith("@"):
        return s
    if s.startswith("UC") and len(s) > 20:
        return "channel/" + s
    return "@" + s


def video_ids(page_html):
    ids, out = set(), []
    for v in re.findall(r'"videoId":"([\w-]{11})"', page_html):
        if v not in ids:
            ids.add(v)
            out.append(v)
    return out


def parse_view_count(h):
    """정확한 조회수만 읽는다(탭 페이지의 '1.2천회' 같은 반올림 값은 쓰지 않음)."""
    # 1) 일반 영상: playerResponse 의 "viewCount":"12345"
    m = re.search(r'"viewCount":"(\d+)"', h)
    if m:
        return int(m.group(1))
    # 2) 쇼츠 등 일부 /watch 페이지: "videoViewCountRenderer":{"viewCount":{"simpleText":"조회수 1,133회"}}
    m2 = re.search(r'"videoViewCountRenderer":\{"viewCount":\{"simpleText":"[^\d]*([\d,]+)', h)
    if m2:
        return int(m2.group(1).replace(",", ""))
    m3 = re.search(r'([\d,]+)회', h)
    return int(m3.group(1).replace(",", "")) if m3 else None


def view_count(vid):
    h = fetch("https://www.youtube.com/watch?v=" + vid)
    return parse_view_count(h)


def view_count_safe(vid):
    try:
        return view_count(vid)
    except Exception:  # noqa: BLE001
        return None


def parse_subscribers(page_html):
    """유튜브 채널 공개 페이지에서 구독자 수를 정수로 읽는다(0명·비공개로 생략되면 None)."""
    # 1) 한국어: "구독자 3명", "구독자 1.2만명", "구독자 3.5천명"
    #    (1MB HTML 에서 영문 정규식이 실패할 때마다 ~0.5s 백트래킹하므로, 없을 때는 먼저 걸러낸다)
    if "구독자" in page_html:
        m = re.search(r'구독자\s*([\d.,]+)\s*(억|만|천)?\s*명', page_html)
        if m:
            val = float(m.group(1).replace(",", ""))
            unit = m.group(2)
            if unit == "억":
                val *= 100_000_000
            elif unit == "만":
                val *= 10_000
            elif unit == "천":
                val *= 1_000
            return int(round(val))
    # 2) 영어: "1.2K subscribers", "3 subscribers"
    if "subscriber" in page_html.lower():
        m2 = re.search(r'([\d.,]+)\s*([KMB])?\s*subscribers?\b', page_html, re.I)
        if m2:
            val = float(m2.group(1).replace(",", ""))
            unit = (m2.group(2) or "").upper()
            if unit == "B":
                val *= 1_000_000_000
            elif unit == "M":
                val *= 1_000_000
            elif unit == "K":
                val *= 1_000
            return int(round(val))
    return None


def collect_all(channels, verbose=False):
    """모든 채널의 탭 페이지와 영상 /watch 페이지를 ThreadPoolExecutor 로 병렬 수집한다.

    - 1단계: 채널별 홈·videos·shorts 탭(3×N 페이지)을 한 풀에서 병렬로 받아
      구독자 수와 공개 영상 ID 를 모은다.
    - 2단계: 영상 ID 마다 /watch?v=... 페이지의 정확한 "viewCount" 를 병렬로 읽는다.
      실패(ID 누락)가 있으면 그 ID 들만 한 번 더 병렬 재시도한다.
    채널 순서를 유지한 리스트(channels 와 같은 길이)를 돌려준다.
    """
    t0 = time.time()
    tab_urls = []
    for idx, ch in enumerate(channels):
        path = channel_path(ch["url"])
        tab_urls.append((idx, "home", f"https://www.youtube.com/{path}"))
        tab_urls.append((idx, "videos", f"https://www.youtube.com/{path}/videos"))
        tab_urls.append((idx, "shorts", f"https://www.youtube.com/{path}/shorts"))

    pages = [{} for _ in channels]
    with concurrent.futures.ThreadPoolExecutor(max_workers=WORKERS) as ex:
        fut_map = {ex.submit(fetch, url): (idx, tab) for idx, tab, url in tab_urls}
        for fut in concurrent.futures.as_completed(fut_map):
            idx, tab = fut_map[fut]
            try:
                pages[idx][tab] = fut.result()
            except Exception as e:  # noqa: BLE001
                log(verbose, f"{channels[idx]['key']} {tab} fetch failed: {e!r}")
    log(verbose, f"tabs: {len(tab_urls)} pages in {time.time() - t0:.2f}s")

    channel_ids, subscribers = [], []
    for idx, ch in enumerate(channels):
        p = pages[idx]
        subs = parse_subscribers(p.get("home", "") or "")
        ids = []
        for tab in ("videos", "shorts"):
            h = p.get(tab) or ""
            if not h:
                continue
            if subs is None:
                subs = parse_subscribers(h)
            for v in video_ids(h):
                if v not in ids:
                    ids.append(v)
        channel_ids.append(ids)
        subscribers.append(subs)
        log(verbose, f"{ch['key']}: {len(ids)} videos · subscribers={subs}")

    all_ids, seen = [], set()
    for ids in channel_ids:
        for v in ids:
            if v not in seen:
                seen.add(v)
                all_ids.append(v)

    counts = {}

    def fetch_counts(ids, label):
        if not ids:
            return
        st = time.time()
        with concurrent.futures.ThreadPoolExecutor(max_workers=WORKERS) as ex:
            fut_map = {ex.submit(view_count_safe, v): v for v in ids}
            for fut in concurrent.futures.as_completed(fut_map):
                counts[fut_map[fut]] = fut.result()
        ok = sum(1 for v in ids if counts.get(v) is not None)
        log(verbose, f"{label}: {len(ids)} watch pages in {time.time() - st:.2f}s · ok {ok}/{len(ids)}")

    fetch_counts(all_ids, "watch#1")
    missing_ids = [v for v in all_ids if counts.get(v) is None]
    if missing_ids:
        log(verbose, f"retry missing ids: {', '.join(missing_ids)}")
        fetch_counts(missing_ids, "watch#2(retry)")

    results = []
    for idx in range(len(channels)):
        ids = channel_ids[idx]
        if not ids:
            results.append(None)
            continue
        missing = [v for v in ids if counts.get(v) is None]
        total = sum(counts[v] for v in ids if counts.get(v) is not None)
        results.append({
            "videos": len(ids),
            "counted": len(ids) - len(missing),
            "views": total,
            "missing": missing,
            "subscribers": subscribers[idx],
        })
    log(verbose, f"collected {len(all_ids)} unique videos in {time.time() - t0:.2f}s")
    return results


def main(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("--channels", default="", help="쉼표로 구분한 핸들/URL (기본: 3채널)")
    ap.add_argument("--store", default=DEFAULT_STORE)
    ap.add_argument("--day", default=None, help="YYYY-MM-DD (기본: 한국 기준 오늘)")
    ap.add_argument("--verbose", "-v", action="store_true",
                    help="stderr 에 단계별 진행·소요 시간 로그 출력(기본은 요약 1줄만)")
    a = ap.parse_args(argv)

    day = a.day or datetime.now(KST).date().isoformat()
    now = datetime.now(KST).strftime("%Y-%m-%d %H:%M")

    channels = list(CHANNELS)
    if a.channels:
        channels = []
        for t in (x.strip() for x in a.channels.split(",")):
            if not t:
                continue
            p = channel_path(t)
            channels.append({
                "key": re.sub(r"[^a-z0-9]+", "_", p.lstrip("@").lower()).strip("_"),
                "name": p.lstrip("@"),
                "handle": p if p.startswith("@") else "",
                "channelId": p.split("/")[-1] if p.startswith("channel/") else "",
                "url": "https://www.youtube.com/" + p,
            })

    store = {}
    if os.path.exists(a.store):
        try:
            with open(a.store, encoding="utf-8") as f:
                store = json.load(f)
        except (OSError, ValueError):
            store = {}
    history = store.get("history") if isinstance(store.get("history"), dict) else {}

    prev_day = None
    for d in sorted(history):
        if d < day and isinstance(history.get(d), dict):
            prev_day = d

    t_start = time.time()
    collected = collect_all(channels, verbose=a.verbose)

    out = []
    for ch, r in zip(channels, collected):
        row = {
            "key": ch["key"],
            "name": ch["name"],
            "handle": ch["handle"],
            "channelId": ch["channelId"],
            "url": ch["url"],
        }
        if r is None:
            row.update({"views": None, "videos": None, "subscribers": None,
                        "delta_views": None, "delta_subscribers": None,
                        "first_record": False, "error": "no_public_videos"})
        else:
            row.update({
                "views": r["views"],
                "videos": r["videos"],
                "subscribers": r.get("subscribers"),
                "counted": r["counted"],
                "missing": r["missing"],
            })
            prev = None
            prev_subs = None
            if prev_day:
                prow = history.get(prev_day) or {}
                if isinstance(prow.get("channels"), dict):
                    prow = prow["channels"].get(ch["key"]) or {}
                else:  # 예전 형식(flat) 호환
                    prow = prow.get(ch["key"]) or {}
                pv = prow.get("views") if isinstance(prow, dict) else None
                if isinstance(pv, int):
                    prev = pv
                ps = prow.get("subscribers") if isinstance(prow, dict) else None
                if isinstance(ps, int):
                    prev_subs = ps
            if prev is None:
                row.update({"delta_views": None, "first_record": True})
            else:
                row.update({"delta_views": row["views"] - prev, "first_record": False,
                            "prev_date": prev_day, "prev_views": prev})
            if isinstance(row.get("subscribers"), int) and isinstance(prev_subs, int):
                row["delta_subscribers"] = row["subscribers"] - prev_subs
            else:
                row["delta_subscribers"] = None
        out.append(row)
        print(json.dumps(row, ensure_ascii=False))

    views_ok = [r["views"] for r in out if isinstance(r.get("views"), int)]
    videos_ok = [r["videos"] for r in out if isinstance(r.get("videos"), int)]
    subs_ok = [r["subscribers"] for r in out if isinstance(r.get("subscribers"), int)]
    total_subs = sum(subs_ok) if subs_ok else None
    snapshot = {
        "date": day,
        "updatedAt": now,
        "channels": [
            {"key": r["key"], "name": r["name"], "views": r["views"],
             "videos": r["videos"], "subscribers": r.get("subscribers"),
             "delta_views": r["delta_views"],
             "delta_subscribers": r.get("delta_subscribers"),
             "first_record": r["first_record"]}
            for r in out
        ],
        "totalViews": sum(views_ok),
        "totalVideos": sum(videos_ok),
        "totalSubscribers": total_subs,
    }

    merged = []
    for r in out:
        hrow = {k: r[k] for k in ("key", "name", "views", "videos", "subscribers") if k in r}
        if isinstance(r.get("views"), int):
            hrow["views"] = r["views"]
        merged.append(hrow)
    history[day] = {
        "updatedAt": now,
        "channels": {
            r["key"]: {
                "views": r.get("views"),
                "videos": r.get("videos"),
                "subscribers": r.get("subscribers"),
            }
            for r in out
        },
        "totalViews": snapshot["totalViews"],
        "totalSubscribers": total_subs,
    }
    # 최근 60일만 보관(대시보드 추이 표시용)
    for d in sorted(history)[:-60]:
        history.pop(d, None)

    payload = {
        "app": "ssalmeok-youtube-views",
        "kind": "youtube-views",
        "schema": 1,
        "unit": "views",
        "updatedAt": now,
        "date": day,
        "channels": out,
        "totals": {
            "views": snapshot["totalViews"],
            "videos": snapshot["totalVideos"],
            "subscribers": total_subs,
        },
        "history": history,
    }

    os.makedirs(os.path.dirname(a.store) or ".", exist_ok=True)
    tmp = a.store + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(payload, f, ensure_ascii=False, indent=1)
    os.replace(tmp, a.store)
    sub_msg = f" / 구독 {total_subs}명" if total_subs is not None else ""
    print(f"[saved] {a.store} · {day} · 총 {snapshot['totalViews']}회 / {snapshot['totalVideos']}편{sub_msg}")
    n_missing = sum(len(r.get("missing") or []) for r in out)
    print(f"[yt_views] {len(out)}ch · {snapshot['totalVideos']} videos · missing {n_missing} · "
          f"{time.time() - t_start:.2f}s", file=sys.stderr, flush=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
