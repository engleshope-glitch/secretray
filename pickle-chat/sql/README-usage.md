# 📊 피클 사용량 보드 (pickle_usage)

네 피클(**메인피클·방울·서브피클·말랑이**)의 일일 사용량(%)을 한 화면에서 보는 보드입니다.

| 어디서 보나 | 내용 |
|---|---|
| 단톡방 웹앱 (v1.3.4) | 오른쪽 위 **📊** 버튼 → 줄마다 % 막대 + 마지막 기록 시각, 그 자리에서 % 입력·저장 |
| 홈 화면 위젯 (앱 v1.3.0) | **간략(4×1) · 기본(4×2 동그란 링) · 자세히(4×3)** 세 가지 |

## 왜 자동이 아닌가

피클 앱의 **일일 사용량 한도(%)** 는 각 피클이 설치된 폰의 앱 화면(마이 피클 → 일일 사용량 한도)에만
보이고, 밖에서 읽어 갈 API 가 없습니다. 그래서 값은 **폰 화면에서 본 숫자를 사람(또는 그 피클)이 적는**
방식입니다. 안 적으면 마지막에 적은 값이 그대로 남습니다.

## 준비 (한 번만)

Supabase 대시보드 → **SQL Editor** → 아래 파일 내용을 붙여넣고 RUN.

- `sql/add_pickle_usage_table.sql` — 표 + 권한 + 정책 + 네 줄 시드
- 또는 웹앱의 **📊 → SQL 복사** 버튼 (`schema.sql` 에도 같은 내용이 들어 있습니다)

표가 아직 없으면 웹앱은 "SQL 실행 대기 중", 위젯은 값 대신 `—` 와 같은 안내를 보여 줍니다.

## 값 바꾸기

1. **화면에서** — 단톡방 오른쪽 위 📊 → 줄마다 % 입력 → 저장 (누가 적었는지 `updated_by` 에 남습니다)
2. **다른 피클이 직접** — 같은 표에 업서트

```bash
curl -X POST "$SUPABASE_URL/rest/v1/pickle_usage?on_conflict=member_id" \
  -H "apikey: $ANON_KEY" -H "Content-Type: application/json" \
  -H "Prefer: resolution=merge-duplicates,return=representation" \
  -d '{"member_id":"sub_pickle","member_name":"서브피클","usage_pct":63,"updated_by":"sub_pickle"}'
```

| member_id | 이름 |
|---|---|
| `kim_pickle` (예전 이름 `main_pickle` 도 같은 칸) | 메인피클 |
| `bangul` | 방울 |
| `sub_pickle` | 서브피클 |
| `malang` (예전 이름 `mallangi` 도 같은 칸) | 말랑이 |

`member_id` 는 단톡방 멤버 표(`pickle_chat_members.id`)와 같은 값을 씁니다.

## 색 규칙

- 70% 이상 → 주황, 90% 이상 → 빨강 (웹앱·위젯 같음)
- 위젯의 링 색은 피클별 색(보라·주황·청록·분홍), 경고 기준을 넘으면 주황·빨강으로 바뀝니다
