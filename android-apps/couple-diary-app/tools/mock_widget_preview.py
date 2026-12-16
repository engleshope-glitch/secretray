#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
위젯 화면 **모형(설계 확인용)** — 실기기 화면이 아니다.

`widget_month.xml` 의 치수와 `WidgetLayoutMath`/`WidgetMonth`/`HeartLabel` 의 규칙을
파이썬으로 옮겨 그려, 내용이 칸 안에 들어가는지(겹침·넘침)를 눈으로 확인한다.
빌드·테스트에는 쓰지 않는다.

  python3 tools/mock_widget_preview.py            # → tools/qa-out/widget/mock-*.png
"""
import datetime
import pathlib

from PIL import Image, ImageDraw, ImageFont

HERE = pathlib.Path(__file__).resolve().parent
OUT = HERE / 'qa-out' / 'widget'
OUT.mkdir(parents=True, exist_ok=True)

FONT = '/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.otf'
FONT_BOLD = '/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.otf'

ROSE = (244, 163, 182)
INK = (76, 60, 67)
SUB = (108, 90, 98)
OUT_C = (201, 186, 192)
SUN = (209, 104, 122)
SAT = (126, 156, 196)
TODAY_TEXT = (192, 95, 120)
TODAY_FILL = (250, 226, 232)
CARD = (255, 253, 251)

CAT_COLORS = {'date': (244, 163, 182), 'trip': (143, 210, 189), 'anniv': (185, 165, 232), 'kids': (243, 200, 119), 'etc': (239, 173, 143)}
CAT_LABELS = [('all', '전체'), ('date', '💑데이트'), ('kids', '👶아이들'), ('trip', '✈여행'), ('anniv', '🎂기념일'), ('etc', '📌기타')]

EVENTS = [
    ('2026-12-05', '', '19:30', '영상통화', 'date'),
    ('2026-12-10', '', '14:00', '수원 데이트', 'date'),
    ('2026-12-10', '', '19:00', '저녁 약속', 'etc'),
    ('2026-12-14', '2026-12-18', '', '제주 여행', 'trip'),
    ('2026-12-17', '', '10:30', '아이들 발표회', 'kids'),
    ('2026-12-24', '', '', '크리스마스 이브', 'anniv'),
    ('2026-12-25', '', '', '성탄절', 'anniv'),
    ('2026-12-29', '2027-01-02', '', '겨울 여행', 'trip'),
    ('2026-12-31', '', '20:00', '한 해 마무리', 'date'),
    ('2027-01-05', '', '', '새해 첫 데이트', 'date'),
]
DDATES = ['2026-12-29', '2020-03-14']
HEARTS = {'2026-12-05': (2, 0), '2026-12-10': (3, 1), '2026-12-14': (9, 0), '2026-12-24': (1, 2), '2026-12-29': (0, 0)}


def dp(px, density):  # dp → px
    return px * density


def font(size, bold=False):
    return ImageFont.truetype(FONT_BOLD if bold else FONT, int(size))


def text_em(text):
    """글자 폭을 em 단위로 어림한다 — WidgetDdayPlan.textEm 과 같은 규칙."""
    em = 0.0
    for ch in text:
        cp = ord(ch)
        if cp == 32:
            em += 0.35
        elif 0x1100 <= cp <= 0x11FF or 0x3130 <= cp <= 0x318F or 0xAC00 <= cp <= 0xD7A3:
            em += 0.9
        elif cp >= 0x1F000 or 0x2600 <= cp <= 0x27BF:
            em += 1.1
        else:
            em += 0.55
    return em


def text_w(draw, s, f):
    return draw.textlength(s, font=f)


def month_grid(year, month):
    first = datetime.date(year, month, 1)
    start = first - datetime.timedelta(days=(first.weekday() + 1) % 7)
    days = (datetime.date(year + (month == 12), (month % 12) + 1, 1) - datetime.timedelta(days=1)).day
    weeks = max(5, ((first.weekday() + 1) % 7 + days + 6) // 7)
    out = []
    for w in range(weeks):
        row = []
        for d in range(7):
            dt = start + datetime.timedelta(days=w * 7 + d)
            row.append(dict(key=dt.isoformat(), day=dt.day, in_month=(dt.year == year and dt.month == month), dow=(dt.weekday() + 1) % 7))
        out.append(row)
    return out


def heart_label(pink, red, width_dp, sp):
    def est(s):
        w = 0.0
        for ch in s:
            o = ord(ch)
            if ch == ' ':
                w += sp * 0.30
            elif ch == '×':
                w += sp * 0.62
            elif ch.isdigit():
                w += sp * 0.56
            elif o >= 0x1F000:
                w += sp * 1.22
            elif 0x2600 <= o <= 0x27BF:
                w += sp * 1.10
            else:
                w += sp * 0.60
        return w
    def part(n, icon, compact):
        if n <= 0:
            return ''
        return icon * n if (not compact and n <= 3) else '%s×%d' % (icon, n)
    if pink <= 0 and red <= 0:
        return ''
    if pink == 0 or red == 0:
        n, icon = (pink, '♥') if pink else (red, '♥')
        return icon * n if n <= 3 else '%s×%d' % (icon, n)
    inline = ' '.join(x for x in [part(pink, '♥', False), part(red, '♡', False)] if x)
    compact = ' '.join(x for x in [part(pink, '♥', True), part(red, '♡', True)] if x)
    tiny = ''.join(x for x in [('♥%d' % pink) if pink else '', ('♡%d' % red) if red else ''] if x)
    if pink <= 3 and red <= 3 and est(inline) <= width_dp:
        return inline
    if est(compact) <= width_dp:
        return compact
    if est(tiny) <= width_dp:
        return tiny
    big, big_icon = (pink, '♥') if pink >= red else (red, '♡')
    big_compact = big_icon * big if big <= 3 else '%s×%d' % (big_icon, big)
    return big_compact if est(big_compact) <= width_dp else big_icon


def wallpaper_bg(W, H, dark):
    """배경 투명도 0% 모형에 쓰는 바탕 — 실기기 배경화면(밤하늘) 대신 평평한 색 몇 개로 흉내 낸다."""
    top = (10, 12, 22) if dark else (238, 232, 229)
    bottom = (18, 26, 34) if dark else (222, 214, 212)
    img = Image.new('RGB', (W, H), top)
    d = ImageDraw.Draw(img)
    for y in range(H):
        t = y / max(H - 1, 1)
        d.line([(0, y), (W, y)], fill=mix(top, bottom, t))
    if dark:
        # 별 — 같은 그림이 나오도록 자리를 고정한다.
        for i in range(70):
            sx = (i * 97 + 31) % W
            sy = (i * 53 + 17) % int(H * 0.75)
            r = 1 if i % 5 else 2
            d.ellipse([sx - r, sy - r, sx + r, sy + r], fill=(226, 232, 245))
    return img


def draw_widget(width_dp, height_dp, density, scale, dark=False, transparency=100):
    W, H = int(width_dp * density), int(height_dp * density)
    bg = (37, 30, 44) if dark else CARD
    if transparency == 0:
        # 배경 0%(완전 투명) — 카드 없이 배경화면 위에 글자만 얹힌다.
        img = wallpaper_bg(W, H, dark)
        d = ImageDraw.Draw(img)
    else:
        img = Image.new('RGB', (W, H), (253, 246, 241))
        d = ImageDraw.Draw(img)
        if transparency == 50:
            # 50%(반투명) — 배경화면 위에 테마 바탕을 72% 로 깐다(실제 위젯과 같은 알파).
            img.paste(wallpaper_bg(W, H, dark), (0, 0))
            d = ImageDraw.Draw(img)
            layer = Image.new('RGBA', img.size, (0, 0, 0, 0))
            ImageDraw.Draw(layer).rounded_rectangle(
                [0, 0, W - 1, H - 1], radius=dp(20, density), fill=tuple(bg) + (184,)
            )
            img.paste(Image.alpha_composite(img.convert('RGBA'), layer).convert('RGB'), (0, 0))
            d = ImageDraw.Draw(img)
        else:
            d.rounded_rectangle([0, 0, W - 1, H - 1], radius=dp(20, density), fill=bg)

    ink = (246, 236, 242) if dark else INK
    sub = (214, 197, 206) if dark else SUB
    out_c = (119, 105, 122) if dark else OUT_C
    # 반투명 칩을 얹을 바탕 — 투명(0%)이면 배경화면, 아니면 테마 카드.
    backdrop = ((14, 19, 28) if dark else (230, 223, 221)) if transparency == 0 else tuple(bg)
    pad_l, pad_t, pad_r, pad_b = dp(8, density), dp(2, density), dp(6, density), dp(2, density)
    x0, x1 = pad_l, W - pad_r
    y = pad_t

    # 헤더
    hh = dp(62, density)
    f_label = font(24 * scale * density, True)
    f_nav = font(34 * scale * density)
    cells = [1, 5.6, 1]
    fixed_today = dp(44, density)
    add_w = dp(0, density)
    rest = (x1 - x0) - fixed_today
    tot = sum(cells) + 1.3 + 1
    unit = rest / tot
    cx = x0
    d.text((cx + unit * 0.5 - text_w(d, '‹', f_nav) / 2, y + hh / 2 - 16 * scale * density), '‹', font=f_nav, fill=sub)
    cx += unit
    lab = '2026년 12월'
    d.text((cx + unit * 5.6 / 2 - text_w(d, lab, f_label) / 2, y + hh / 2 - 13 * scale * density), lab, font=f_label, fill=ink)
    cx += unit * 5.6
    d.text((cx + unit * 0.5 - text_w(d, '›', f_nav) / 2, y + hh / 2 - 16 * scale * density), '›', font=f_nav, fill=sub)
    cx += unit
    # 오늘 버튼
    bw, bh = dp(38, density), dp(42, density)
    bx = cx + (fixed_today - bw) / 2
    by = y + (hh - bh) / 2
    d.rounded_rectangle([bx, by, bx + bw, by + bh], radius=dp(10, density), outline=ink, width=max(1, int(1.5 * density)))
    f_tl = font(8 * scale * density)
    f_tt = font(17 * scale * density, True)
    d.text((bx + bw / 2 - text_w(d, '오늘', f_tl) / 2, by + dp(4, density)), '오늘', font=f_tl, fill=ink)
    d.text((bx + bw / 2 - text_w(d, '6', f_tt) / 2, by + dp(16, density)), '6', font=f_tt, fill=ink)
    cx += fixed_today
    add_cell = unit * 1.3
    f_add = font(20 * scale * density, True)
    d.text((cx + add_cell / 2 - text_w(d, '+', f_add) / 2, y + hh / 2 - 12 * scale * density), '+', font=f_add, fill=ink)
    cx += add_cell
    f_ref = font(16 * scale * density)
    d.text((cx + unit / 2 - text_w(d, '↻', f_ref) / 2, y + hh / 2 - 10 * scale * density), '↻', font=f_ref, fill=sub)
    y += hh

    # 분류 칩
    f_tab = font(12.5 * scale * density)
    ch_h = dp(28, density)
    n = len(CAT_LABELS)
    rows = 1 if n <= 6 else 2
    per = 6
    split = n if rows == 1 else (n + 1) // 2
    idx = 0
    for r in range(rows):
        count = split if r == 0 else n - split
        slot_w = (x1 - x0) / per
        for i in range(count):
            key, label = CAT_LABELS[idx]
            idx += 1
            px = x0 + i * slot_w
            selected = idx == 1
            # 선택 안 된 칩 = 톤(불투명) + 알파 — 실제 위젯은 setImageAlpha 로 준다(v1.1.7).
            # 다크는 어두운 반투명(#332835 45%), 라이트는 옅은 흰색(55%).
            if selected:
                fill = ROSE
            else:
                tone = (51, 40, 53) if dark else (255, 255, 255)
                alpha = 0.50 if dark else 0.55
                fill = tuple(int(round(b + (t - b) * alpha)) for b, t in zip(backdrop, tone))
            d.rounded_rectangle([px + dp(2, density), y, px + slot_w - dp(6, density), y + ch_h], radius=ch_h / 2, fill=fill)
            tw = text_w(d, label, f_tab)
            d.text((px + dp(2, density) + (slot_w - dp(8, density) - tw) / 2, y + ch_h / 2 - 8 * scale * density),
                   label, font=f_tab, fill=(255, 255, 255) if selected else sub)
        y += ch_h
    y += dp(8, density)

    # 요일
    f_wd = font(11 * scale * density)
    wd_h = dp(15, density)
    for i, label in enumerate(['일', '월', '화', '수', '목', '금', '토']):
        colw = (x1 - x0) / 7
        color = SUN if i == 0 else (SAT if i == 6 else sub)
        if dark:
            color = (240, 160, 179) if i == 0 else ((169, 198, 234) if i == 6 else sub)
        d.text((x0 + i * colw + colw / 2 - text_w(d, label, f_wd) / 2, y + dp(1, density)), label, font=f_wd, fill=color)
    y += wd_h

    # 달력
    weeks = month_grid(2026, 12)
    row_h = (H - dp(2, density) - y) / len(weeks)
    number_h = 12.5 * scale * density * 1.3
    hearts_h = 9.0 * scale * density
    lane_h = 13 * scale * density
    lines = max(0, min(4, int((row_h / density - 16.25 * scale - 9.0 * scale) / (13 * scale))))
    max_spans = 2 if lines >= 1 else 0
    max_chips_global = min(lines, 2)
    f_day = font(12.5 * scale * density)
    f_heart = font(7.2 * scale * density)
    f_chip = font(9.5 * scale * density)
    f_more = font(9 * scale * density)
    cell_w = (x1 - x0) / 7

    for week in weeks:
        top = y
        wk_start, wk_end = week[0]['key'], week[-1]['key']
        singles = {}
        for (date, end, time, title, cat) in EVENTS:
            if end and end > date:
                continue
            if wk_start <= date <= wk_end:
                singles.setdefault(date, []).append((time or '00:00', title, cat))
        spans = []
        for (date, end, time, title, cat) in EVENTS:
            if not (end and end > date):
                continue
            if end < wk_start or date > wk_end:
                continue
            sc = next(i for i, c in enumerate(week) if c['key'] >= date)
            ec = max(i for i, c in enumerate(week) if c['key'] <= end)
            spans.append((sc, ec, title, cat, date >= wk_start and week[sc]['key'] == date, end <= wk_end and week[ec]['key'] == end))
        spans.sort(key=lambda t: (t[0], -(t[1] - t[0])))
        occupied = [[False] * 7 for _ in range(max(1, max_spans))]
        placed, dropped = [], {}
        for (sc, ec, title, cat, sh, eh) in spans:
            lane = -1
            for l in range(max_spans):
                if not any(occupied[l][sc:ec + 1]):
                    lane = l
                    break
            if lane < 0:
                dropped[date if False else week[sc]['key']] = dropped.get(week[sc]['key'], 0) + 1
                continue
            for c in range(sc, ec + 1):
                occupied[lane][c] = True
            placed.append((sc, ec, title, cat, sh, eh, lane))
        lanes_used = max([p[6] + 1 for p in placed], default=0)

        # 오늘 강조
        today_col = next((i for i, c in enumerate(week) if c['key'] == '2026-12-06'), -1)
        if today_col >= 0:
            d.rounded_rectangle([x0 + today_col * cell_w + dp(1.5, density), top,
                                 x0 + (today_col + 1) * cell_w - dp(1.5, density), top + row_h - dp(1.5, density)],
                                radius=dp(7, density), fill=TODAY_FILL if not dark else (74, 51, 60))

        # 날짜 숫자
        for i, c in enumerate(week):
            if c['in_month']:
                color = TODAY_TEXT if c['key'] == '2026-12-06' else (SUN if c['dow'] == 0 else (SAT if c['dow'] == 6 else ink))
            else:
                color = out_c
            s = str(c['day'])
            d.text((x0 + i * cell_w + cell_w / 2 - text_w(d, s, f_day) / 2, top + dp(1, density)),
                   s, font=f_day, fill=color, stroke_width=0)

        # 하트 줄
        hy = top + number_h
        for i, c in enumerate(week):
            pink, red = HEARTS.get(c['key'], (0, 0))
            if c['key'] in DDATES and pink < 1:
                pink = 1
            label = heart_label(pink, red, cell_w / density - 3, 7.2 * scale)
            if label:
                tw = text_w(d, label, f_heart)
                d.text((x0 + (i + 1) * cell_w - dp(1.5, density) - tw, hy + dp(1, density)), label, font=f_heart,
                       fill=TODAY_TEXT if not dark else (244, 188, 203))

        # 막대
        sy = hy + hearts_h
        gap = dp(1.2, density)
        for (sc, ec, title, cat, sh, eh, lane) in placed:
            lt = sy + lane * lane_h + dp(1, density)
            lb = sy + (lane + 1) * lane_h - dp(1, density)
            left = x0 + sc * cell_w + (gap if sh else 0)
            right = x0 + (ec + 1) * cell_w - (gap if eh else 0)
            color = CAT_COLORS[cat]
            if dark:
                color = tuple(int(a + (255 - a) * 0.18) for a in color)
            d.rounded_rectangle([left, lt, right, lb], radius=(lb - lt) / 2, fill=color)
            lum = (0.299 * color[0] + 0.587 * color[1] + 0.114 * color[2]) / 255
            tcol = (58, 46, 52) if lum > 0.62 else (255, 255, 255)
            fs = 9.5 * scale * density
            while fs > 5 * density and text_w(d, title, font(fs, True)) > (right - left) - dp(5, density):
                fs -= 0.5 * density
            f = font(fs, True)
            d.text(((left + right) / 2 - text_w(d, title, f) / 2, lt + (lb - lt) / 2 - fs * 0.62), title, font=f, fill=tcol)

        # 칩
        cy = sy + lane_h * lanes_used
        for i, c in enumerate(week):
            items = sorted(singles.get(c['key'], []))
            chips_here = max(0, min(2, max_chips_global - lanes_used))
            slots = chips_here
            overflow = len(items) + dropped.get(c['key'], 0) > slots
            take = max(0, slots - 1) if overflow else slots
            shown = items[:take]
            for s_i, (tm, title, cat) in enumerate(shown):
                chy = cy + s_i * (9.5 * scale * density * 1.45 + dp(2, density))
                fill = tuple(int(a + (255 - a) * 0.80) for a in CAT_COLORS[cat])
                if dark:
                    fill = tuple(int(a + (42 - a) * 0.72) for a in CAT_COLORS[cat])
                left = x0 + i * cell_w + dp(1, density)
                right = x0 + (i + 1) * cell_w - dp(1, density)
                d.rounded_rectangle([left, chy, right, chy + 9.5 * scale * density * 1.45], radius=dp(6, density), fill=fill)
                tw = text_w(d, title, f_chip)
                d.text((left + (right - left) / 2 - tw / 2, chy + dp(1, density)), title, font=f_chip, fill=ink if not dark else (246, 236, 242))
            more = len(items) - len(shown) + dropped.get(c['key'], 0)
            if more > 0:
                my = cy + len(shown) * (9.5 * scale * density * 1.45 + dp(2, density))
                s = '+%d' % more
                d.text((x0 + i * cell_w + cell_w / 2 - text_w(d, s, f_more) / 2, my), s, font=f_more, fill=sub)
        y += row_h
    return img



# ───────────────────────────── D-day 위젯 (v1.1.3) ─────────────────────────────

DDAY_ITEMS = [
    ('✈️', '겨울 여행', 'D-23', '2026.12.29', True, False),
    ('💗', '사귄 날', 'D+670', '2025.01.06', True, True),
    ('🎂', '자기 생일', 'D-75', '2027.02.20 · 매년', False, False),
]


def mix(a, b, ratio):
    return tuple(int(a[i] + (b[i] - a[i]) * ratio) for i in range(3))


WALLPAPER = {'dark': (12, 12, 18), 'light': (233, 227, 229)}


def _rounded(img, box, radius, color, alpha):
    """[img] 위에 둥근 사각형을 [alpha] 만큼 얹는다(0=안 그림 · 1=꽉 참)."""
    if alpha <= 0:
        return
    if alpha >= 1:
        ImageDraw.Draw(img).rounded_rectangle(box, radius=radius, fill=tuple(color))
        return
    layer = Image.new('RGBA', img.size, (0, 0, 0, 0))
    ImageDraw.Draw(layer).rounded_rectangle(box, radius=radius, fill=tuple(color) + (int(round(alpha * 255)),))
    img.paste(Image.alpha_composite(img.convert('RGBA'), layer).convert('RGB'), (0, 0))


def _alpha(transparency, half):
    """설정의 배경 투명도(0/50/100) → 그릴 때 쓰는 알파. DdayColors.alphaOf 와 같다."""
    if transparency <= 0:
        return 0.0
    return half if transparency < 100 else 1.0


def _dday_colors(dark, pastel, transparency):
    """바깥 배경·카드·알약의 톤과 알파 — DdayColors.resolve 를 그대로 옮긴 것."""
    card = (42, 34, 48) if dark else (255, 255, 255)
    if pastel:
        outer = (59, 44, 61) if dark else (253, 246, 249)
        hero = mix(ROSE, card, 0.80 if dark else 0.84)
        pill = mix(ROSE, card, 0.62 if dark else 0.58)
    else:
        outer = (37, 30, 44) if dark else (255, 253, 251)
        hero = card
        pill = mix(ROSE, card, 0.82 if dark else 0.86)
    return outer, hero, pill, _alpha(transparency, 0.72), _alpha(transparency, 0.45), _alpha(transparency, 0.55)


def draw_dday(width_dp, height_dp, density, scale, dark=False, pastel=True, items=None, transparency=100):
    """D-day 위젯 모형 — DdayWidgetProvider 의 치수·색 규칙을 그대로 옮긴다.

    v1.1.5: 배경 투명도(0 완전 투명 · 50 반투명 · 100 불투명)를 바깥 배경뿐 아니라
    **D-day 카드·알약에도** 적용한다. 0% 면 배경화면(짙은 밤하늘 / 밝은 벽) 위에 글자만 남는다.
    """
    items = DDAY_ITEMS if items is None else items
    W, H = int(width_dp * density), int(height_dp * density)
    compact = height_dp < 150
    ink = (246, 236, 242) if dark else INK
    sub = (214, 197, 206) if dark else SUB
    outer, hero_tone, pill_tone, outer_a, hero_a, pill_a = _dday_colors(dark, pastel, transparency)

    img = Image.new('RGB', (W, H), WALLPAPER['dark' if dark else 'light'])
    _rounded(img, [0, 0, W - 1, H - 1], dp(20, density), outer, outer_a)
    d = ImageDraw.Draw(img)
    pad = dp(12, density)
    top = dp(8, density)
    # 헤더 28dp
    f_head = font(9.5 * scale * density)
    d.text((pad, top + dp(6, density)), '우리의 D-DAY', font=f_head, fill=sub)
    d.text((W - pad - text_w(d, '↻', font(12 * scale * density)), top + dp(4, density)), '↻',
           font=font(12 * scale * density), fill=sub)
    y = top + dp(28, density)
    free = H - y - dp(8, density)

    hero_emoji = font((15 if compact else 20) * scale * density)
    hero_title = font((12.5 if compact else 15) * scale * density, bold=True)
    hero_count = font((22 if compact else 32) * scale * density, bold=True)
    hero_date = font((9.5 if compact else 11) * scale * density)
    row_title = font(12 * scale * density, bold=True)
    row_date = font(8.5 * scale * density)
    row_count = font(14 * scale * density, bold=True)

    row_extra = (min(max(scale, 0.85), 1.3) - 1) * 60
    rows = 0
    if len(items) > 1 and height_dp >= 168 + row_extra * 0.7:
        rows = 1
    if len(items) > 2 and height_dp >= 200 + row_extra:
        rows = 2
    row_h = dp(4, density) + (12 * scale * density * 1.2) + (8.5 * scale * density * 1.2)
    hero_h = free - rows * row_h
    top_pad = dp(4, density)
    _rounded(img, [pad, y + top_pad, W - pad, y + top_pad + hero_h - top_pad],
             dp(18, density), hero_tone, hero_a)
    d = ImageDraw.Draw(img)
    e, label, count, date, pinned, _ = items[0]
    cy = y + top_pad + dp(8, density)
    emoji_w = text_w(d, e, hero_emoji)
    title_w = text_w(d, label, hero_title)
    total_w = emoji_w + dp(5, density) + title_w
    cx = pad + dp(10, density) + max(0, (W - 2 * pad - dp(20, density) - total_w) / 2)
    d.text((cx, cy), e, font=hero_emoji, fill=ink)
    d.text((cx + emoji_w + dp(5, density), cy + dp(2, density)), label, font=hero_title, fill=ink)
    if pinned:
        d.text((cx + total_w + dp(3, density), cy), '📌', font=font(10 * scale * density), fill=ink)
    cy += max(hero_emoji.size, hero_title.size) + dp(3, density)
    pill_w = text_w(d, count, hero_count) + dp(24, density)
    pill_h = hero_count.size + dp(3, density)
    px0 = pad + dp(10, density) + max(0, (W - 2 * pad - dp(20, density) - pill_w) / 2)
    _rounded(img, [px0, cy, px0 + pill_w, cy + pill_h], pill_h / 2, pill_tone, pill_a)
    d = ImageDraw.Draw(img)
    d.text((px0 + dp(12, density), cy + dp(1, density)), count, font=hero_count,
           fill=(sub if count.startswith('D+') else ink))
    cy += pill_h + dp(3, density)
    d.text((pad + dp(10, density) + max(0, (W - 2 * pad - dp(20, density) - text_w(d, date, hero_date)) / 2), cy),
           date, font=hero_date, fill=sub)
    used = (cy + hero_date.size + dp(8, density)) - (y + top_pad)
    overflow_hero = used > hero_h

    ry = y + hero_h
    for i in range(rows):
        e2, label2, count2, date2, pinned2, _ = items[i + 1]
        d.text((pad, ry + dp(3, density)), e2, font=font(14 * scale * density), fill=ink)
        d.text((pad + dp(20, density), ry + dp(2, density)), label2 + (' 📌' if pinned2 else ''),
               font=row_title, fill=ink)
        d.text((pad + dp(20, density), ry + dp(2, density) + row_title.size * 1.15), date2,
               font=row_date, fill=sub)
        cw = text_w(d, count2, row_count)
        d.text((W - pad - cw, ry + dp(5, density)), count2, font=row_count,
               fill=(sub if count2.startswith('D+') else ink))
        ry += row_h
    return img, overflow_hero


def draw_dday_tiny(width_dp, height_dp, density, scale, dark=False, pastel=True, item=None, transparency=100):
    """D-day 위젯 **1×1 초소형** 모형 — DdayWidgetProvider 의 tiny 분기를 그대로 옮긴다.

    머리·날짜·목록을 숨기고, 짧은 제목 + 큰 숫자만 한 칸 가운데에 그린다.
    v1.1.5: 배경 투명도 0% 면 카드·알약을 그리지 않아 글자가 배경화면 위에 바로 보인다
    (v1.1.4 는 카드가 흰색으로 남아 흰 글자가 사라졌다).
    반환값: (이미지, 내용이 칸을 넘쳤는가)
    """
    emoji, label, count, _date, pinned, _ = item or DDAY_ITEMS[0]
    W, H = int(width_dp * density), int(height_dp * density)
    ink = (246, 236, 242) if dark else INK
    sub = (214, 197, 206) if dark else SUB
    outer, hero_tone, pill_tone, outer_a, hero_a, pill_a = _dday_colors(dark, pastel, transparency)

    img = Image.new('RGB', (W, H), WALLPAPER['dark' if dark else 'light'])
    _rounded(img, [0, 0, W - 1, H - 1], dp(20, density), outer, outer_a)
    _rounded(img, [0, 0, W - 1, H - 1], dp(18, density), hero_tone, hero_a)
    d = ImageDraw.Draw(img)
    pad = dp(3, density)
    cap = min(scale, 1.15)
    room = max(20.0, width_dp - 10)
    fs_emoji = (9 if width_dp < 70 else 11) * cap
    chars = 5 if width_dp < 70 else (6 if width_dp < 100 else 8)
    # v1.1.7 — 폭 90dp 미만이라고 이모지를 무조건 숨기지 않는다(WidgetDdayPlan.tinyFit 과 같은 계산).
    #  · 좁은 1×1(<90dp): 이모지를 제목 글자 안에 넣는다(`🩷 사귄 날`) — 늘 보인다.
    #  · 넓은 초소형(≥90dp): 이모지를 따로 크게 두고 나란히.
    max_chars = chars
    text = label.strip()
    short = text if len(text) <= max_chars else text[:max_chars].rstrip() + '…'
    inline_emoji = width_dp < 90
    emoji_room = room - fs_emoji * 1.25 - 5
    em = text_em(short)
    if inline_emoji:
        fs_title = max(7.0, min((8.5 if width_dp < 70 else 10) * cap, room / (1.1 + 0.35 + em)))
        hidden_emoji = False
    else:
        with_emoji = min((8.5 if width_dp < 70 else 10) * cap, emoji_room / em)
        hidden_emoji = with_emoji < 7.0
        fs_title = max(7.0, with_emoji if not hidden_emoji else min((8.5 if width_dp < 70 else 10) * cap, room / em))
    # 숫자 글자 수(D-22 4자 ~ D+2459 6자)로 폭을 나눠 크기를 정하고, 높이로도 한 번 더 막는다.
    fs_count = min((16 if width_dp < 70 else 20) * cap,
                   max(9.0, room / (min(max(len(count), 4), 7) * 0.58)),
                   max(8.0, (height_dp - 16) * 0.62))

    f_e = font(fs_emoji * density)
    f_t = font(fs_title * density, True)
    if inline_emoji:
        short = (emoji + ' ' + short).strip()
        # 한 줄 TextView 의 ellipsize=end 를 흉내 낸다 — 칸을 넘으면 뒤를 줄인다.
        room_px = W - 2 * pad
        while len(short) > 2 and text_w(ImageDraw.Draw(Image.new('RGB', (1, 1))), short, f_t) > room_px:
            short = short[:-2].rstrip() + '…'
    f_c = font(fs_count * density, True)
    line_h = max(f_e.size, f_t.size)
    pill_h = f_c.size + dp(3, density)
    total = line_h + dp(3, density) + pill_h
    top = (H - total) / 2

    # 이모지 + 짧은 제목 (가운데) — 아주 좁으면 이모지는 숨긴다.
    emoji_w = text_w(d, emoji, f_e)
    title_w = text_w(d, short, f_t)
    row_w = title_w if (hidden_emoji or inline_emoji) else emoji_w + dp(5, density) + title_w
    cx = max(pad, (W - row_w) / 2)
    if not hidden_emoji and not inline_emoji:
        d.text((cx, top + (line_h - f_e.size) / 2), emoji, font=f_e, fill=ink)
        cx += emoji_w + dp(5, density)
    d.text((cx, top + (line_h - f_t.size) / 2), short, font=f_t, fill=ink)

    # 큰 숫자 알약 (가운데, 안쪽 여백 2dp)
    text_w_count = text_w(d, count, f_c)
    pill_w = text_w_count + dp(4, density)
    px0 = max(pad, (W - pill_w) / 2)
    py0 = top + line_h + dp(3, density)
    _rounded(img, [px0, py0, px0 + pill_w, py0 + pill_h], pill_h / 2, pill_tone, pill_a)
    d = ImageDraw.Draw(img)
    d.text((px0 + dp(2, density), py0 + dp(1, density)), count, font=f_c,
           fill=(sub if count.startswith('D+') else ink))

    overflow = (row_w > W - 2 * pad) or (pill_w > W - 2 * pad) or (total + 2 * pad > H)
    return img, overflow


def dday_previews():
    out = []
    for w, h, name in [(250, 120, '4x2'), (250, 172, '4x3'), (250, 210, '4x4')]:
        for dark in (False, True):
            img, overflow = draw_dday(w, h, 3.0, 1.0, dark=dark)
            path = OUT / ('dday-%s-%s.png' % (name, 'dark' if dark else 'light'))
            img.save(path)
            out.append((path, overflow))
            print('wrote', path, 'OVERFLOW' if overflow else 'ok')
    img, overflow = draw_dday(250, 210, 3.0, 1.3, dark=False, pastel=False)
    path = OUT / 'dday-4x4-simple-xlarge.png'
    img.save(path)
    out.append((path, overflow))
    print('wrote', path, 'OVERFLOW' if overflow else 'ok')

    # 1×1 초소형 — 제목 + 숫자만. 런처가 알려 주는 1칸 크기(≈56~70dp)와 글자 크기별로 확인.
    for w, h, name in [(56, 56, '1x1'), (64, 64, '1x1-64'), (70, 60, '1x1-short')]:
        for scale, label in [(1.0, ''), (1.3, '-xlarge')]:
            for dark in (False, True):
                img, overflow = draw_dday_tiny(w, h, 3.0, scale, dark=dark)
                path = OUT / ('dday-%s%s-%s.png' % (name, label, 'dark' if dark else 'light'))
                img.save(path)
                out.append((path, overflow))
                print('wrote', path, 'OVERFLOW' if overflow else 'ok')
    # 아주 긴 제목이 1×1 에서 어떻게 줄어드는지.
    img, overflow = draw_dday_tiny(
        56, 56, 3.0, 1.0,
        item=('✈️', '우리의첫만남기념일', 'D-22', '2026.12.29', False, False),
    )
    path = OUT / 'dday-1x1-long-title.png'
    img.save(path)
    out.append((path, overflow))
    print('wrote', path, 'OVERFLOW' if overflow else 'ok')
    # 가장 긴 숫자 표기(D+2459 · 6자)도 한 칸에 들어가는지.
    img, overflow = draw_dday_tiny(
        56, 56, 3.0, 1.0,
        item=('💗', '사귄 날', 'D+2459', '2025.01.06', True, True),
    )
    path = OUT / 'dday-1x1-long-count.png'
    img.save(path)
    out.append((path, overflow))
    print('wrote', path, 'OVERFLOW' if overflow else 'ok')

    # v1.1.5 — 배경 투명도(0 완전 투명 · 50 반투명 · 100 불투명) × 테마 × 파스텔/심플.
    # 김진현 님 실기기 조합(다크 + 투명 0% + 심플 + 자동)이 **흰 네모**가 아니라
    # 배경화면 위 글자로 보이는지 확인하는 모형.
    sajun = ('💗', '사귄 날', 'D+701', '2024.01.06', False, False)
    combos = [
        ('1x1-clear-dark-simple', 56, 56, dict(dark=True, pastel=False, transparency=0)),
        ('1x1-clear-dark-pastel', 56, 56, dict(dark=True, pastel=True, transparency=0)),
        ('1x1-half-dark-simple', 56, 56, dict(dark=True, pastel=False, transparency=50)),
        ('1x1-clear-light-simple', 56, 56, dict(dark=False, pastel=False, transparency=0)),
        ('1x1-solid-dark-simple', 56, 56, dict(dark=True, pastel=False, transparency=100)),
    ]
    for name, w, h, kw in combos:
        img, overflow = draw_dday_tiny(w, h, 3.0, 1.0, item=sajun, **kw)
        path = OUT / ('dday-%s.png' % name)
        img.save(path)
        out.append((path, overflow))
        print('wrote', path, 'OVERFLOW' if overflow else 'ok')
    for name, w, h, kw in [
        ('4x2-clear-dark-simple', 250, 120, dict(dark=True, pastel=False, transparency=0)),
        ('4x2-clear-light-pastel', 250, 120, dict(dark=False, pastel=True, transparency=0)),
        ('4x2-half-dark-simple', 250, 120, dict(dark=True, pastel=False, transparency=50)),
        ('4x2-solid-dark-pastel', 250, 120, dict(dark=True, pastel=True, transparency=100)),
    ]:
        img, overflow = draw_dday(w, h, 3.0, 1.0, **kw)
        path = OUT / ('dday-%s.png' % name)
        img.save(path)
        out.append((path, overflow))
        print('wrote', path, 'OVERFLOW' if overflow else 'ok')
    return out

def main():
    sizes = [(250, 280, '4x4'), (320, 380, '5x5'), (300, 320, '5x4')]
    for w, h, name in sizes:
        for dark in (False, True):
            img = draw_widget(w, h, 3.0, 1.0, dark)
            path = OUT / ('mock-%s-%s.png' % (name, 'dark' if dark else 'light'))
            img.save(path)
            print('wrote', path)
    img = draw_widget(320, 420, 3.0, 1.3, False)
    path = OUT / 'mock-5x6-xlarge.png'
    img.save(path)
    print('wrote', path)
    # v1.1.6 — 실기기 스크린샷(0% 완전 투명 · 다크 · 자동 · 밤하늘 배경화면) 재현.
    for tr, tag in ((0, 'clear'), (50, 'half')):
        img = draw_widget(320, 380, 3.0, 1.0, True, transparency=tr)
        path = OUT / ('mock-5x5-%s-dark-wallpaper.png' % tag)
        img.save(path)
        print('wrote', path)
    # v1.1.7 — 실기기 조합 그대로: 0% 완전 투명 · **시스템**(라이트 모드 폰) 이지만 배경화면이 밤하늘 → 흰 글자.
    # 같은 조합에서 배경화면을 못 읽어 라이트로 떨어진 v1.1.6 증상도 함께 그려 비교한다.
    for dark, tag in ((True, 'wallpaper-dark'), (False, 'wallpaper-light-fallback')):
        img = draw_widget(320, 380, 3.0, 1.15, dark, transparency=0)
        path = OUT / ('mock-5x5-clear-system-%s.png' % tag)
        img.save(path)
        print('wrote', path)
    dday_previews()


if __name__ == '__main__':
    main()