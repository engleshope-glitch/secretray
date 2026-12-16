#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
월간 달력 위젯의 레이아웃(widget_month.xml)과 뷰 id 배열(WidgetIds.kt)을 만든다.

42칸(6주 × 7일)을 손으로 쓰면 빠뜨리기 쉬워서 생성한다. 규칙을 바꾸면 이 파일을 고치고
   python3 tools/gen_widget_layout.py
를 다시 돌린 뒤 빌드한다. (만들어진 두 파일도 저장소에 함께 둔다 — 빌드가 스크립트에 기대지 않게.)
"""
import pathlib

HERE = pathlib.Path(__file__).resolve().parent
APP = HERE.parent
RES = APP / 'app' / 'src' / 'main' / 'res'
KT = APP / 'app' / 'src' / 'main' / 'java' / 'com' / 'couplediary' / 'ourtwo' / 'widget'

WEEKS = 6
DAYS = 7
CELLS = WEEKS * DAYS
CHIPS = 2

HEADER = '''
    <!-- 상단 연월 줄 — `< 2026년 12월 > [오늘/6] + ↻` (일정관리 v1.2.11 과 같은 시안).
         화살표·`+`·`↻` 는 배경 없는 아이콘이고, `오늘` 은 투명 바탕 + 테두리 두 줄 네모다.
         색·글자 크기는 MonthWidgetProvider 가 설정(테마·글자색·글자 크기)에 맞춰 넣는다. -->
    <LinearLayout
        android:id="@+id/month_header"
        android:layout_width="match_parent"
        android:layout_height="62dp"
        android:baselineAligned="false"
        android:gravity="center_vertical"
        android:orientation="horizontal">

        <TextView
            android:id="@+id/month_prev"
            android:layout_width="0dp"
            android:layout_height="62dp"
            android:layout_weight="1"
            android:background="@android:color/transparent"
            android:contentDescription="@string/widget_prev_month"
            android:gravity="center"
            android:includeFontPadding="false"
            android:text="@string/widget_prev_arrow"
            android:textColor="@color/widget_sub"
            android:textSize="34sp" />

        <TextView
            android:id="@+id/month_label"
            android:layout_width="0dp"
            android:layout_height="62dp"
            android:layout_weight="5.6"
            android:contentDescription="@string/widget_open_calendar"
            android:ellipsize="end"
            android:gravity="center"
            android:includeFontPadding="false"
            android:maxLines="1"
            android:textColor="@color/widget_title"
            android:textSize="24sp"
            android:textStyle="bold" />

        <TextView
            android:id="@+id/month_next"
            android:layout_width="0dp"
            android:layout_height="62dp"
            android:layout_weight="1"
            android:background="@android:color/transparent"
            android:contentDescription="@string/widget_next_month"
            android:gravity="center"
            android:includeFontPadding="false"
            android:text="@string/widget_next_arrow"
            android:textColor="@color/widget_sub"
            android:textSize="34sp" />

        <!-- `오늘` — 테두리(38×42dp) 안에 위 작은 `오늘` + 아래 큰 오늘 날짜 숫자. 누르면 이번 달로. -->
        <FrameLayout
            android:id="@+id/month_today"
            android:layout_width="44dp"
            android:layout_height="62dp"
            android:background="@android:color/transparent"
            android:contentDescription="@string/widget_today_button_description">

            <ImageView
                android:id="@+id/month_today_box"
                android:layout_width="38dp"
                android:layout_height="42dp"
                android:layout_gravity="center"
                android:importantForAccessibility="no"
                android:scaleType="fitXY"
                android:src="@drawable/widget_today_ring" />

            <LinearLayout
                android:layout_width="match_parent"
                android:layout_height="match_parent"
                android:gravity="center"
                android:importantForAccessibility="no"
                android:orientation="vertical">

                <TextView
                    android:id="@+id/month_today_label"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:gravity="center"
                    android:includeFontPadding="false"
                    android:maxLines="1"
                    android:text="@string/widget_today_button"
                    android:textColor="@color/widget_title"
                    android:textSize="8sp" />

                <TextView
                    android:id="@+id/month_today_text"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:gravity="center"
                    android:includeFontPadding="false"
                    android:maxLines="1"
                    android:textColor="@color/widget_title"
                    android:textSize="17sp" />
            </LinearLayout>
        </FrameLayout>

        <!-- `+` 새 일정 — 앱의 일정 추가 시트를 바로 연다. -->
        <FrameLayout
            android:id="@+id/month_add"
            android:layout_width="0dp"
            android:layout_height="62dp"
            android:layout_weight="1.3"
            android:background="@android:color/transparent"
            android:contentDescription="@string/widget_add_event">

            <ImageView
                android:id="@+id/month_add_icon"
                android:layout_width="24dp"
                android:layout_height="24dp"
                android:layout_gravity="center"
                android:importantForAccessibility="no"
                android:scaleType="fitCenter"
                android:src="@drawable/ic_widget_add" />
        </FrameLayout>

        <ImageButton
            android:id="@+id/month_refresh"
            android:layout_width="0dp"
            android:layout_height="62dp"
            android:layout_weight="1"
            android:background="@android:color/transparent"
            android:contentDescription="@string/widget_refresh"
            android:padding="6dp"
            android:scaleType="fitCenter"
            android:src="@drawable/ic_widget_refresh" />
    </LinearLayout>
'''

TABS_ROW = '''
            <LinearLayout
                android:id="@+id/month_tabs_row{r}"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:baselineAligned="false"
                android:gravity="center_vertical"
                android:orientation="horizontal"
                android:visibility="{vis}">
{slots}
            </LinearLayout>
'''

TAB_SLOT = '''                <FrameLayout
                    android:id="@+id/widget_tab_{n}"
                    android:layout_width="0dp"
                    android:layout_height="28dp"
                    android:layout_marginEnd="4dp"
                    android:layout_weight="1"
                    android:visibility="gone">

                    <ImageView
                        android:id="@+id/widget_tab_{n}_bg"
                        android:layout_width="match_parent"
                        android:layout_height="match_parent"
                        android:importantForAccessibility="no"
                        android:scaleType="fitXY"
                        android:src="@drawable/widget_tab_bg" />

                    <TextView
                        android:id="@+id/widget_tab_{n}_text"
                        android:layout_width="match_parent"
                        android:layout_height="match_parent"
                        android:ellipsize="end"
                        android:gravity="center"
                        android:includeFontPadding="false"
                        android:maxLines="1"
                        android:paddingStart="6dp"
                        android:paddingEnd="6dp"
                        android:textColor="@color/widget_sub"
                        android:textSize="12.5sp" />
                </FrameLayout>
'''


def tabs() -> str:
    out = []
    n = 1
    for row in (1, 2):
        slots = []
        for _ in range(6):
            slots.append(TAB_SLOT.format(n=n))
            n += 1
        out.append(TABS_ROW.format(r=row, vis='visible' if row == 1 else 'gone', slots=''.join(slots).rstrip('\n')))
    return '''
    <!-- 분류 필터 칩 — `전체` + 커플 분류. 한 줄(6칸)을 넘으면 아래 줄로 접는다(최대 12칸, 그보다 많으면 `⋯`). -->
    <LinearLayout
        android:id="@+id/month_tabs"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginBottom="8dp"
        android:orientation="vertical">
''' + ''.join(out) + '''    </LinearLayout>
'''


def weeks() -> str:
    out = ['''
    <!-- 달력 본체 — 6주 격자. 주마다 배경 비트맵(오늘 파스텔 강조) + 막대 비트맵(여러 날 일정·하트)을 깔고,
         그 위에 날짜 숫자·칸 칩을 실제 뷰로 올린다(글자가 늘리거나 줄여도 흐려지지 않게). -->
    <LinearLayout
        android:id="@+id/month_weeks"
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1"
        android:orientation="vertical">
''']
    for w in range(1, WEEKS + 1):
        numbers = []
        for d in range(1, DAYS + 1):
            idx = (w - 1) * DAYS + d
            numbers.append('''                <TextView
                    android:id="@+id/day_{i}"
                    android:layout_width="0dp"
                    android:layout_height="wrap_content"
                    android:layout_weight="1"
                    android:gravity="center"
                    android:includeFontPadding="false"
                    android:maxLines="1"
                    android:paddingTop="1dp"
                    android:textColor="@color/widget_day"
                    android:textSize="12.5sp" />'''.format(i=idx))
        hits = []
        cells = []
        for d in range(1, DAYS + 1):
            idx = (w - 1) * DAYS + d
            hits.append('''                    <FrameLayout
                        android:id="@+id/hit_{i}"
                        android:layout_width="0dp"
                        android:layout_height="match_parent"
                        android:layout_weight="1" />'''.format(i=idx))
            chip_slots = []
            for s in range(1, CHIPS + 1):
                chip_slots.append('''                    <FrameLayout
                        android:id="@+id/chip_{s}_{i}"
                        android:layout_width="match_parent"
                        android:layout_height="wrap_content"
                        android:visibility="gone">

                        <ImageView
                            android:id="@+id/chip_bg_{s}_{i}"
                            android:layout_width="match_parent"
                            android:layout_height="match_parent"
                            android:importantForAccessibility="no"
                            android:scaleType="fitXY"
                            android:src="@drawable/widget_chip_bg" />

                        <TextView
                            android:id="@+id/chip_text_{s}_{i}"
                            android:layout_width="match_parent"
                            android:layout_height="wrap_content"
                            android:gravity="center"
                            android:includeFontPadding="false"
                            android:ellipsize="end"
                            android:maxLines="1"
                            android:paddingStart="1dp"
                            android:paddingTop="1dp"
                            android:paddingEnd="1dp"
                            android:paddingBottom="1dp"
                            android:textColor="@color/widget_day"
                            android:textSize="9.5sp" />
                    </FrameLayout>'''.format(s=s, i=idx))
            cells.append('''                <LinearLayout
                    android:id="@+id/cell_{i}"
                    android:layout_width="0dp"
                    android:layout_height="match_parent"
                    android:layout_weight="1"
                    android:orientation="vertical">
{chips}
                    <TextView
                        android:id="@+id/more_{i}"
                        android:layout_width="match_parent"
                        android:layout_height="wrap_content"
                        android:gravity="center"
                        android:includeFontPadding="false"
                        android:maxLines="1"
                        android:visibility="gone"
                        android:textColor="@color/widget_sub"
                        android:textSize="9sp" />
                </LinearLayout>'''.format(i=idx, chips='\n'.join(chip_slots)))
        out.append('''        <FrameLayout
            android:id="@+id/month_week_{w}"
            android:layout_width="match_parent"
            android:layout_height="0dp"
            android:layout_weight="1">

            <ImageView
                android:id="@+id/week_bg_{w}"
                android:layout_width="match_parent"
                android:layout_height="match_parent"
                android:importantForAccessibility="no"
                android:scaleType="fitXY"
                android:visibility="gone" />

            <LinearLayout
                android:layout_width="match_parent"
                android:layout_height="match_parent"
                android:gravity="top"
                android:orientation="vertical">

                <LinearLayout
                    android:id="@+id/day_row_{w}"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:baselineAligned="false"
                    android:orientation="horizontal">
{numbers}
                </LinearLayout>

                <!-- 여러 날 일정의 연속 막대 + 날짜별 하트 — 한 장의 비트맵으로 그린다(칸을 가로지르는 가운데 정렬). -->
                <FrameLayout
                    android:id="@+id/span_row_{w}"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content">

                    <ImageView
                        android:id="@+id/span_image_{w}"
                        android:layout_width="match_parent"
                        android:layout_height="wrap_content"
                        android:adjustViewBounds="true"
                        android:importantForAccessibility="no"
                        android:scaleType="fitXY"
                        android:src="@android:color/transparent" />

                    <LinearLayout
                        android:layout_width="match_parent"
                        android:layout_height="match_parent"
                        android:baselineAligned="false"
                        android:orientation="horizontal">
{hits}
                    </LinearLayout>
                </FrameLayout>

                <LinearLayout
                    android:id="@+id/chip_row_{w}"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:baselineAligned="false"
                    android:orientation="horizontal">
{cells}
                </LinearLayout>
            </LinearLayout>
        </FrameLayout>'''.format(
            w=w,
            numbers='\n'.join(numbers),
            hits='\n'.join(hits),
            cells='\n'.join(cells),
        ))
    out.append('    </LinearLayout>\n')
    return ''.join(out)


WEEKDAYS = '''
    <LinearLayout
        android:id="@+id/month_weekdays"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginBottom="1dp"
        android:baselineAligned="false"
        android:gravity="center_vertical"
        android:orientation="horizontal">
''' + '\n'.join('''        <TextView
            android:id="@+id/weekday_{n}"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:gravity="center"
            android:includeFontPadding="false"
            android:text="@string/{label}"
            android:textColor="@color/widget_sub"
            android:textSize="11sp" />'''.format(n=i + 1, label=label) for i, label in enumerate(['widget_week_sun', 'widget_week_mon', 'widget_week_tue', 'widget_week_wed', 'widget_week_thu', 'widget_week_fri', 'widget_week_sat'])) + '''
    </LinearLayout>
'''


def layout() -> str:
    head = '''<?xml version="1.0" encoding="utf-8"?>
<!-- 우리 둘 월간 달력 위젯 (v1.1.2).
     이 파일은 tools/gen_widget_layout.py 가 만든다(6주 × 7일 = 42칸). 손으로 고치지 말고 스크립트를 고칠 것.
     · 상단: `< 연월 > [오늘/날짜] + ↻`
     · 분류 필터 칩 2줄(한 줄 6칸)
     · 달력: 주마다 `week_bg_N`(오늘 파스텔) · `span_image_N`(여러 날 막대 + 하트 비트맵) · 날짜 숫자 · 하루 일정 칩 · `+N`
     실제 글자·색·보임 여부는 MonthWidgetProvider 가 RemoteViews 로 채운다. -->
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools"
    android:id="@+id/month_root"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="@drawable/widget_bg_light_100"
    android:orientation="vertical"
    android:paddingStart="8dp"
    android:paddingTop="2dp"
    android:paddingEnd="6dp"
    android:paddingBottom="2dp"
    tools:ignore="SmallSp,TooManyViews,NestedWeights">
'''
    hint = '''
    <!-- 앱을 한 번도 열지 않았을 때만 보이는 안내(자료가 들어오면 숨긴다). -->
    <TextView
        android:id="@+id/month_hint"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:gravity="center"
        android:includeFontPadding="false"
        android:text="@string/widget_empty_hint"
        android:textColor="@color/widget_sub"
        android:textSize="10.5sp"
        android:visibility="gone" />
'''
    return head + HEADER + tabs() + hint + WEEKDAYS + weeks() + '</LinearLayout>\n'


def ids_kt() -> str:
    def arr(name: str, values: list, rows: int = 1) -> str:
        body = []
        if rows == 1:
            for i in range(0, len(values), 7):
                body.append('        ' + ', '.join(values[i:i + 7]) + ',')
        else:
            for row in values:
                body.append('        intArrayOf(' + ', '.join(row) + '),')
        return '    val %s = %s\n' % (
            name,
            ('intArrayOf(\n' + '\n'.join(body) + '\n    )') if rows == 1 else ('arrayOf(\n' + '\n'.join(body) + '\n    )'),
        )

    def one(name: str, values: list) -> str:
        return arr(name, values, 1)

    day = ['R.id.day_%d' % i for i in range(1, CELLS + 1)]
    cell = ['R.id.cell_%d' % i for i in range(1, CELLS + 1)]
    hit = ['R.id.hit_%d' % i for i in range(1, CELLS + 1)]
    more = ['R.id.more_%d' % i for i in range(1, CELLS + 1)]
    week_bg = ['R.id.week_bg_%d' % w for w in range(1, WEEKS + 1)]
    span_image = ['R.id.span_image_%d' % w for w in range(1, WEEKS + 1)]
    span_row = ['R.id.span_row_%d' % w for w in range(1, WEEKS + 1)]
    week = ['R.id.month_week_%d' % w for w in range(1, WEEKS + 1)]
    chip = [[('R.id.chip_%d_%d' % (s, i)) for i in range(1, CELLS + 1)] for s in range(1, CHIPS + 1)]
    chip_bg = [[('R.id.chip_bg_%d_%d' % (s, i)) for i in range(1, CELLS + 1)] for s in range(1, CHIPS + 1)]
    chip_text = [[('R.id.chip_text_%d_%d' % (s, i)) for i in range(1, CELLS + 1)] for s in range(1, CHIPS + 1)]
    tab = ['R.id.widget_tab_%d' % i for i in range(1, 13)]
    tab_bg = ['R.id.widget_tab_%d_bg' % i for i in range(1, 13)]
    tab_text = ['R.id.widget_tab_%d_text' % i for i in range(1, 13)]
    tab_rows = ['R.id.month_tabs_row1', 'R.id.month_tabs_row2']
    weekday = ['R.id.weekday_%d' % i for i in range(1, 8)]

    header = '''package com.couplediary.ourtwo.widget

import com.couplediary.ourtwo.R

/**
 * 위젯 레이아웃(`res/layout/widget_month.xml`)의 뷰 id — `tools/gen_widget_layout.py` 가 만든다.
 * 42칸(6주 × 7일)을 손으로 나열하면 빠뜨리기 쉬워서 생성하고, 만든 파일을 함께 저장한다.
 */
internal object WidgetIds {
    const val CELLS = %d
    const val WEEKS = %d
    const val CHIPS = %d

''' % (CELLS, WEEKS, CHIPS)
    body = ''
    for name, values, rows in (
        ('DAYS', day, 1), ('CELLS_ID', cell, 1), ('HITS', hit, 1), ('MORE', more, 1),
        ('WEEKS_ID', week, 1), ('WEEK_BG', week_bg, 1), ('SPAN_IMAGE', span_image, 1), ('SPAN_ROW', span_row, 1),
        ('CHIP', chip, 2), ('CHIP_BG', chip_bg, 2), ('CHIP_TEXT', chip_text, 2),
        ('TABS', tab, 1), ('TAB_BG', tab_bg, 1), ('TAB_TEXT', tab_text, 1), ('TAB_ROWS', tab_rows, 1),
        ('WEEKDAY', weekday, 1),
    ):
        body += arr(name, values, rows)
    return header + body + '}\n'


def main() -> None:
    (RES / 'layout').mkdir(parents=True, exist_ok=True)
    (RES / 'layout' / 'widget_month.xml').write_text(layout(), encoding='utf-8')
    (KT / 'WidgetIds.kt').write_text(ids_kt(), encoding='utf-8')
    print('wrote', RES / 'layout' / 'widget_month.xml')
    print('wrote', KT / 'WidgetIds.kt')


if __name__ == '__main__':
    main()
