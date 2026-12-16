#!/usr/bin/env python3
"""widget_month.xml 생성기 (v1.1.9) — 42칸을 같은 모양으로 찍어 낸다.

⚠ 주의 — 아래 HEADER 는 v1.1.9 판본이고, 실제 `res/layout/widget_month.xml` 의 상단 줄은
  v1.2.6(다섯 칸) → v1.2.8(`+` 를 더한 여섯 칸)에서 손으로 고쳤습니다. 이 생성기를 그대로 다시 돌리면
  상단 줄이 v1.1.9 판으로 되돌아가니, 돌리기 전에 아래 HEADER 를 현재 레이아웃과 맞추세요.
  (지금은 42칸을 다시 찍어야 할 때만 참고하는 문서로 둡니다.)

v1.1.8 → v1.1.9:
  - 주마다 `FrameLayout` 으로 감싸고 그 **아래(먼저 그려지는 자리)**에 `span_overlay_1~6` ImageView 를 둔다.
    Provider 가 주 단위 비트맵(여러 날 일정 연속 막대)을 그려 넣는다.
  - 칸마다 날짜 줄 아래에 **막대 자리 표시용 빈 줄**(`span_gap_{칸}_{줄}`, 최대 3개)을 둔다.
    Provider 가 그 주의 막대 줄 수만큼 VISIBLE 로 켜서 칸 칩을 아래로 민다(높이는 칩 글자 줄과 같다).
  - 헤더에 **`오늘` 버튼**(`month_today`)을 넣고, ‹ › 폭을 조금 줄여 월 이름 자리를 지킨다.

v1.1.6 → v1.1.7:
  - 각 주 맨 왼쪽에 **주차 칸**(`1`~`6`, 좁은 14dp 칼럼)을 둔다 — 설정에서 끄면 Provider 가 GONE.
  - 날짜 숫자 **오른쪽**에 공휴일·24절기 짧은 이름(7.5sp)을 붙인다 — 없으면 GONE.
"""

HEADER = '''<?xml version="1.0" encoding="utf-8"?>
<!-- ② 월간 달력 위젯 (v1.1.9) — 6주 격자가 위젯을 꽉 채우고, 날짜 숫자 아래에 일정 제목 칩이 들어간다.
     칸마다 칩 슬롯 3개 + `+N` 한 줄. 실제 개수·색은 MonthWidgetProvider 가 RemoteViews 로 채운다.
     v1.1.9: 주마다 `span_overlay_N` 비트맵(여러 날 일정 연속 막대) + 칸마다 막대 자리 빈 줄(`span_gap_*`).
     v1.1.7: 주 맨 왼쪽 주차 칼럼(`1`~`6`) + 날짜 숫자 옆 공휴일·24절기 짧은 이름.
     글자 크기는 설정 → 위젯 스타일 → 글자 크기(작게/보통/크게/아주 크게)에 따라 Provider 가 setTextViewTextSize 로 바꾼다.
     여기 값은 `보통` 기준이다. -->
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/month_root"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="@drawable/widget_bg"
    android:orientation="vertical"
    android:paddingStart="8dp"
    android:paddingTop="2dp"
    android:paddingEnd="6dp"
    android:paddingBottom="2dp">

    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:gravity="center_vertical"
        android:orientation="horizontal">

        <TextView
            android:id="@+id/month_prev"
            android:layout_width="34dp"
            android:layout_height="44dp"
            android:gravity="center"
            android:includeFontPadding="false"
            android:contentDescription="이전 달"
            android:text="‹"
            android:textColor="@color/widget_sub"
            android:textSize="22sp" />

        <TextView
            android:id="@+id/month_label"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:gravity="center"
            android:includeFontPadding="false"
            android:contentDescription="일정관리 달력 탭 열기"
            android:textColor="@color/widget_title"
            android:textSize="16.5sp"
            android:textStyle="bold" />

        <TextView
            android:id="@+id/month_next"
            android:layout_width="34dp"
            android:layout_height="44dp"
            android:gravity="center"
            android:includeFontPadding="false"
            android:contentDescription="다음 달"
            android:text="›"
            android:textColor="@color/widget_sub"
            android:textSize="22sp" />

        <!-- `오늘` — 다른 달을 보다가 이번 달로 돌아온다(v1.1.9). 이번 달이 아닐 때 Provider 가 강조색으로 칠한다. -->
        <TextView
            android:id="@+id/month_today"
            android:layout_width="wrap_content"
            android:layout_height="44dp"
            android:gravity="center"
            android:includeFontPadding="false"
            android:contentDescription="@string/widget_today_button_description"
            android:paddingStart="4dp"
            android:paddingEnd="4dp"
            android:text="@string/widget_today_button"
            android:textColor="@color/widget_sub"
            android:textSize="11sp" />

        <ImageButton
            android:id="@+id/month_refresh"
            android:layout_width="44dp"
            android:layout_height="48dp"
            android:background="@android:color/transparent"
            android:contentDescription="@string/widget_refresh"
            android:padding="11dp"
            android:scaleType="fitCenter"
            android:src="@drawable/ic_widget_refresh" />
    </LinearLayout>

    <!-- `전체 | 업무 | 개인 | …` 분류 탭 — 달력 칸이 좁아 한 줄 5칸만 두고, 4개를 넘으면 마지막 칸이 `⋯`. -->
    <LinearLayout
        android:id="@+id/month_tabs"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="0dp"
        android:baselineAligned="false"
        android:gravity="center_vertical"
        android:orientation="horizontal">
'''

WEEKDAYS = [
    ("weekday_1", "일", "@color/widget_sun"),
    ("weekday_2", "월", "@color/widget_sub"),
    ("weekday_3", "화", "@color/widget_sub"),
    ("weekday_4", "수", "@color/widget_sub"),
    ("weekday_5", "목", "@color/widget_sub"),
    ("weekday_6", "금", "@color/widget_sub"),
    ("weekday_7", "토", "@color/widget_sat"),
]

WEEKDAY_ROW_OPEN = '''    </LinearLayout>

    <LinearLayout
        android:id="@+id/month_weekdays"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:gravity="center_vertical"
        android:orientation="horizontal">

        <!-- 주차 칼럼과 같은 폭 — 설정에서 주차를 끄면 Provider 가 함께 GONE.
             (RemoteViews 는 자식으로 View 를 허용하지 않아 빈 LinearLayout 으로 둔다.) -->
        <LinearLayout
            android:id="@+id/month_week_spacer"
            android:layout_width="14dp"
            android:layout_height="1dp"
            android:orientation="horizontal"
            android:visibility="gone" />
'''

WEEKDAY_TMPL = '''        <TextView
            android:id="@+id/{id}"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:gravity="center"
            android:includeFontPadding="false"
            android:text="{text}"
            android:textColor="{color}"
            android:textSize="13sp" />
'''

GRID_OPEN = '''    </LinearLayout>

    <LinearLayout
        android:id="@+id/month_grid"
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1"
        android:orientation="horizontal">

        <!-- 주차 칼럼 — `1`~`6`. 설정에서 끄면 GONE. -->
        <LinearLayout
            android:id="@+id/month_week_col"
            android:layout_width="14dp"
            android:layout_height="match_parent"
            android:orientation="vertical"
            android:visibility="gone">
'''

WEEK_TMPL = '''            <TextView
                android:id="@+id/week_{n}"
                android:layout_width="match_parent"
                android:layout_height="0dp"
                android:layout_weight="1"
                android:gravity="top|center_horizontal"
                android:includeFontPadding="false"
                android:maxLines="1"
                android:textColor="@color/widget_sub"
                android:textSize="9sp" />
'''

COLUMN_OPEN = '''        </LinearLayout>

        <LinearLayout
            android:layout_width="0dp"
            android:layout_height="match_parent"
            android:layout_weight="1"
            android:orientation="vertical">
'''

ROW_OPEN = '''            <FrameLayout
                android:layout_width="match_parent"
                android:layout_height="0dp"
                android:layout_weight="1">

                <!-- 여러 날 일정 연속 막대(v1.1.9) — Provider 가 주 단위 비트맵을 넣는다.
                     칸보다 뒤(먼저 그려지는 자리)에 두어 칸 클릭을 가리지 않는다. -->
                <ImageView
                    android:id="@+id/span_overlay_{row}"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:contentDescription="@null"
                    android:scaleType="fitXY" />

                <LinearLayout
                    android:layout_width="match_parent"
                    android:layout_height="match_parent"
                    android:orientation="horizontal">
'''

SPACER_TMPL = '''                    <TextView
                        android:id="@+id/span_gap_{cell}_{lane}"
                        android:layout_width="match_parent"
                        android:layout_height="wrap_content"
                        android:includeFontPadding="false"
                        android:maxLines="1"
                        android:text=" "
                        android:textColor="@color/widget_text"
                        android:textSize="12sp"
                        android:visibility="gone" />
'''

CHIP_TMPL = '''                <LinearLayout
                    android:id="@+id/chip_{cell}_{slot}"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:orientation="horizontal"
                    android:gravity="center_vertical"
                    android:visibility="gone">

                    <ImageView
                        android:id="@+id/chip_{cell}_{slot}_bar"
                        android:layout_width="2dp"
                        android:layout_height="9dp"
                        android:layout_marginStart="1dp"
                        android:layout_marginEnd="2dp"
                        android:contentDescription="@null"
                        android:scaleType="fitXY"
                        android:src="@drawable/widget_chip_strip" />

                    <TextView
                        android:id="@+id/chip_{cell}_{slot}_text"
                        android:layout_width="0dp"
                        android:layout_height="wrap_content"
                        android:layout_weight="1"
                        android:ellipsize="end"
                        android:maxLines="1"
                        android:includeFontPadding="false"
                        android:textColor="@color/widget_text"
                        android:textSize="12sp" />
                </LinearLayout>
'''

CELL_TMPL = '''                <LinearLayout
                    android:id="@+id/cell_{cell}"
                    android:layout_width="0dp"
                    android:layout_height="match_parent"
                    android:layout_weight="1"
                    android:orientation="vertical"
                    android:gravity="center_horizontal">

                    <LinearLayout
                        android:layout_width="match_parent"
                        android:layout_height="wrap_content"
                        android:gravity="center"
                        android:orientation="horizontal">

                        <TextView
                            android:id="@+id/day_{cell}"
                            android:layout_width="wrap_content"
                            android:layout_height="wrap_content"
                            android:includeFontPadding="false"
                            android:gravity="center"
                            android:paddingStart="2dp"
                            android:paddingEnd="0dp"
                            android:textColor="@color/widget_text"
                            android:textSize="12.5sp" />

                        <TextView
                            android:id="@+id/label_{cell}"
                            android:layout_width="wrap_content"
                            android:layout_height="wrap_content"
                            android:ellipsize="end"
                            android:includeFontPadding="false"
                            android:maxLines="1"
                            android:maxWidth="15dp"
                            android:textColor="@color/widget_sub"
                            android:textSize="7sp"
                            android:visibility="gone" />
                    </LinearLayout>

{gaps}
{chips}
                    <TextView
                        android:id="@+id/chip_more_{cell}"
                        android:layout_width="match_parent"
                        android:layout_height="wrap_content"
                        android:ellipsize="end"
                        android:maxLines="1"
                        android:includeFontPadding="false"
                        android:paddingStart="5dp"
                        android:paddingEnd="2dp"
                        android:textColor="@color/widget_sub"
                        android:textSize="12sp"
                        android:visibility="gone" />
                </LinearLayout>
'''

ROW_CLOSE = '''                </LinearLayout>
            </FrameLayout>
'''


def main() -> None:
    out = [HEADER]

    # 분류 탭 칸 5개 — 모양은 v1.1.6 그대로.
    for i in range(1, 6):
        out.append(f'''        <FrameLayout
            android:id="@+id/widget_tab_{i}"
            android:layout_width="0dp"
            android:layout_weight="1"
            android:layout_height="26dp"
            android:layout_marginEnd="4dp"
            android:visibility="gone">

            <ImageView
                android:id="@+id/widget_tab_{i}_bg"
                android:layout_width="match_parent"
                android:layout_height="match_parent"
                android:importantForAccessibility="no"
                android:scaleType="fitXY"
                android:src="@drawable/widget_tab_bg" />

            <TextView
                android:id="@+id/widget_tab_{i}_text"
                android:layout_width="match_parent"
                android:layout_height="match_parent"
                android:gravity="center"
                android:ellipsize="end"
                android:includeFontPadding="false"
                android:maxLines="1"
                android:paddingStart="4dp"
                android:paddingEnd="4dp"
                android:textColor="@color/widget_sub"
                android:textSize="12sp" />
        </FrameLayout>
''')

    out.append(WEEKDAY_ROW_OPEN)
    for wid, text, color in WEEKDAYS:
        out.append(WEEKDAY_TMPL.format(id=wid, text=text, color=color))

    out.append(GRID_OPEN)
    for n in range(1, 7):
        out.append(WEEK_TMPL.format(n=n))
    out.append(COLUMN_OPEN)

    for row in range(6):
        out.append(ROW_OPEN.format(row=row + 1))
        for col in range(7):
            cell = row * 7 + col + 1
            chips = "".join(CHIP_TMPL.format(cell=cell, slot=slot) for slot in (1, 2, 3))
            gaps = "".join(SPACER_TMPL.format(cell=cell, lane=lane) for lane in (1, 2, 3))
            out.append(CELL_TMPL.format(cell=cell, chips=chips, gaps=gaps))
        out.append(ROW_CLOSE)
    out.append('''        </LinearLayout>
    </LinearLayout>
</LinearLayout>
''')

    path = "app/src/main/res/layout/widget_month.xml"
    with open(path, "w", encoding="utf-8") as f:
        f.write("".join(out))
    print(f"wrote {path}")


if __name__ == "__main__":
    main()
