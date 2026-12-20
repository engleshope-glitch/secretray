#!/usr/bin/env python3
"""쌀먹 대시보드용 소셜 조회수 일일 스냅샷 수집기 (로그인·API 키 불필요).

대상 4개 플랫폼 중 공개 페이지만으로 조회수를 읽을 수 있는 곳만 실제 값을 모은다.
  · 네이버 클립 @parwen11  — creatorhub-api 프로필/피드 JSON (클립별 count 합)
  · 틱톡 @danjam_lab       — 공개 embed 페이지의 videoList playCount 합
  · 인스타그램 @gguljam_note — 공개 조회수 없음(로그인 필요) → views=null, note 만 기록
  · 핀터레스트 misiclofi    — 공개 조회수 없음(소유자 분석 전용) → views=null, note 만 기록
숫자를 읽지 못한 플랫폼은 절대 추정하지 않고 null + note 로 남긴다.

결과는 repos/secretray/ssalmeok/social-views.json 에 날짜별 history 로 쌓이고,
직전 스냅샷 대비 증감(delta_views) 을 함께 계산한다.
(유튜브는 tools/yt_views.py 가 youtube-views.json 을 따로 갱신 → 대시보드에서 합쳐 보여 줌)

사용법:
  python3 repos/secretray/tools/social_views.py
  python3 repos/secretray/tools/social_views.py --store /tmp/s.json --day 2026-12-20
"""
import argparse
import gzip
import json
import os
import re
import sys
import time
import urllib.parse
import urllib.request
from datetime import datetime, timedelta, timezone

KST = timezone(timedelta(hours=9))
UA = {
    "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                  " (KHTML, like Gecko) Chrome/131.0 Safari/537.36",
    "Accept-Language": "ko-KR,ko;q=0.9",
}

DEFAULT_STORE = "repos/secretray/ssalmeok/social-views.json"

# 공용 단톡방 요청(2026-12-20) 기준 4개 플랫폼.
# kind: naver_clip | tiktok = 공개 수집 가능, unsupported = 공개 조회수 없음(링크·안내만)
PLATFORMS = [
    {
        "key": "naver_clip",
        "name": "네이버 클립",
        "handle": "@parwen11",
        "url": "https://clip.naver.com/@parwen11",
        "kind": "naver_clip",
        "clipId": "parwen11",
    },
    {
        "key": "instagram",
        "name": "인스타그램",
        "handle": "@gguljam_note",
        "url": "https://www.instagram.com/gguljam_note/",
        "kind": "unsupported",
        "note": "공개 조회수 비공개 (로그인 필요)",
    },
    {
        "key": "tiktok",
        "name": "틱톡",
        "handle": "@danjam_lab",
        "url": "https://www.tiktok.com/@danjam_lab",
        "kind": "tiktok",
        "uniqueId": "danjam_lab",
    },
    {
        "key": "pinterest",
        "name": "핀터레스트",
        "handle": "misiclofi",
        "url": "https://www.pinterest.com/misiclofi/",
        "kind": "unsupported",
        "note": "공개 조회수 비공개 (소유자 분석 전용)",
    },
]


def fetch(url, headers=None, retries=3):
    last = None
    h = dict(UA)
    if headers:
        h.update(headers)
    for i in range(retries):
        try:
            req = urllib.request.Request(url, headers=h)
            with urllib.request.urlopen(req, timeout=30) as f:
                data = f.read()
                if f.headers.get("Content-Encoding") == "gzip":
                    data = gzip.decompress(data)
                return data.decode("utf-8", "replace")
        except Exception as e:  # noqa: BLE001
            last = e
            if i < retries - 1:
                time.sleep(2 + 2 * i)
    raise last


def fetch_json(url, headers=None):
    return json.loads(fetch(url, headers=headers))


# ---------------------------------------------------------------- 네이버 클립
NAVER_API = "https://creatorhub-api.naver.com/api/v9.0"
NAVER_HEADERS = {
    "Accept": "application/json",
    "Referer": "https://clip.naver.com/@parwen11",
}


def collect_naver_clip(clip_id):
    """프로필 → 피드 첫 카드(session 발급) → 피드 목록 순서로 공개 클립을 모은다.

    각 카드의 content.count 가 화면에 보이는 재생/조회수이고,
    합계 = 프로필의 전체 공개 클립 조회수 합.
    """
    prof = fetch_json(f"{NAVER_API}/clip/profiles?clipId={urllib.parse.quote(clip_id)}&expandFields=naverMate",
                      headers=NAVER_HEADERS)
    profile_id = (prof.get("body") or {}).get("profileId")
    if not profile_id:
        raise ValueError("naver profileId missing")
    rec = json.dumps({"targetProfileId": profile_id, "open": True, "tab": "all"},
                     separators=(",", ":"))
    items, seen = [], set()

    def add(card_content):
        if not isinstance(card_content, dict):
            return 0
        mid = card_content.get("mediaId")
        if not mid or mid in seen:
            return 0
        seen.add(mid)
        items.append(card_content)
        return 1

    q = urllib.parse.urlencode({"recType": "CLIP_PC", "recId": rec,
                                "playback": "false", "deviceType": "html5_mo"})
    first = fetch_json(f"{NAVER_API}/feed/content?{q}", headers=NAVER_HEADERS)
    body = first.get("body") or {}
    add(((body.get("card") or {}).get("content")))
    sess = body.get("session") or {}
    sid = sess.get("id")
    has_more = bool(sess.get("hasMore"))

    guard = 0
    while sid and has_more and guard < 20:
        guard += 1
        q2 = urllib.parse.urlencode({"recType": "CLIP_PC", "recId": rec,
                                     "playback": "false", "sessionId": sid, "count": "17"})
        r = fetch_json(f"{NAVER_API}/feed/contents?{q2}", headers=NAVER_HEADERS)
        rb = r.get("body") or {}
        added = 0
        for c in rb.get("cards") or []:
            ct = c.get("content") if isinstance(c, dict) else None
            added += add(ct)
        sess = rb.get("session") or {}
        has_more = bool(sess.get("hasMore"))
        if not added:
            break

    if not items:
        return None
    views, counted = 0, 0
    for it in items:
        c = it.get("count")
        if isinstance(c, bool):
            continue
        if isinstance(c, (int, float)) or (isinstance(c, str) and c.isdigit()):
            views += int(c)
            counted += 1
    if not counted:
        return None
    return {"views": views, "posts": len(items), "counted": counted}


# ---------------------------------------------------------------- 틱톡
def collect_tiktok(unique_id):
    """공개 embed 페이지(/embed/@아이디)의 JSON 에 있는 videoList[].playCount 합."""
    html = fetch(f"https://www.tiktok.com/embed/@{unique_id}")
    data = None
    for s in re.findall(r"<script[^>]*>(.*?)</script>", html, re.S):
        if '"playCount"' in s and '"videoList"' in s:
            try:
                data = json.loads(s)
                break
            except ValueError:
                continue
    if data is None:
        raise ValueError("tiktok embed data missing")

    def find_lists(o):
        if isinstance(o, dict):
            for k, v in o.items():
                if k == "videoList" and isinstance(v, list):
                    yield v
                else:
                    yield from find_lists(v)
        elif isinstance(o, list):
            for v in o:
                yield from find_lists(v)

    vids, seen = [], set()
    for lst in find_lists(data):
        for it in lst:
            if not isinstance(it, dict):
                continue
            vid = str(it.get("id") or "")
            author = it.get("authorUniqueId")
            if not vid or vid in seen:
                continue
            if author and author != unique_id:
                continue
            if it.get("playCount") is None:
                continue
            seen.add(vid)
            vids.append(it)
        if vids:
            break
    if not vids:
        return None
    views = sum(int(v.get("playCount") or 0) for v in vids)
    return {"views": views, "posts": len(vids), "counted": len(vids)}


COLLECTORS = {
    "naver_clip": lambda p: collect_naver_clip(p["clipId"]),
    "tiktok": lambda p: collect_tiktok(p["uniqueId"]),
}


def main(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("--store", default=DEFAULT_STORE)
    ap.add_argument("--day", default=None, help="YYYY-MM-DD (기본: 한국 기준 오늘)")
    a = ap.parse_args(argv)

    day = a.day or datetime.now(KST).date().isoformat()
    now = datetime.now(KST).strftime("%Y-%m-%d %H:%M")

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

    out = []
    for p in PLATFORMS:
        row = {
            "key": p["key"],
            "name": p["name"],
            "handle": p["handle"],
            "url": p["url"],
        }
        if p["kind"] == "unsupported":
            row.update({"views": None, "posts": None, "delta_views": None,
                        "first_record": False, "note": p.get("note", "공개 조회수 없음")})
            out.append(row)
            continue
        try:
            r = COLLECTORS[p["kind"]](p)
        except Exception as e:  # noqa: BLE001
            r = None
            row["error"] = f"{type(e).__name__}: {e}"[:160]
        if not r:
            row.update({"views": None, "posts": None, "delta_views": None,
                        "first_record": False})
            if "error" not in row:
                row["error"] = "no_public_data"
            out.append(row)
            continue
        row.update({"views": r["views"], "posts": r["posts"]})
        prev = None
        if prev_day:
            prow = history.get(prev_day) or {}
            if isinstance(prow.get("platforms"), dict):
                prow = prow["platforms"].get(p["key"]) or {}
            pv = prow.get("views") if isinstance(prow, dict) else None
            if isinstance(pv, int):
                prev = pv
        if prev is None:
            row.update({"delta_views": None, "first_record": True})
        else:
            row.update({"delta_views": row["views"] - prev, "first_record": False,
                        "prev_date": prev_day, "prev_views": prev})
        out.append(row)
        print(json.dumps(row, ensure_ascii=False))

    ok = [r for r in out if isinstance(r.get("views"), int)]
    snapshot_platforms = {}
    for r in out:
        snapshot_platforms[r["key"]] = {"views": r.get("views"), "posts": r.get("posts")}
    total_views = sum(r["views"] for r in ok)
    total_posts = sum(r.get("posts") or 0 for r in ok)

    history[day] = {
        "updatedAt": now,
        "platforms": snapshot_platforms,
        "totalViews": total_views,
    }
    for d in sorted(history)[:-60]:
        history.pop(d, None)

    payload = {
        "app": "ssalmeok-social-views",
        "kind": "social-views",
        "schema": 1,
        "unit": "views",
        "updatedAt": now,
        "date": day,
        "platforms": out,
        "totals": {
            "views": total_views,
            "posts": total_posts,
            "platforms_counted": len(ok),
            "platforms_total": len(out),
        },
        "history": history,
    }

    os.makedirs(os.path.dirname(a.store) or ".", exist_ok=True)
    tmp = a.store + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(payload, f, ensure_ascii=False, indent=1)
    os.replace(tmp, a.store)
    print(f"[saved] {a.store} · {day} · 공개 합계 {total_views}회 / {total_posts}개 "
          f"({len(ok)}/{len(out)}개 플랫폼)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
