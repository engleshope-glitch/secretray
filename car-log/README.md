# 🚗 차계부 v1.1.1

주유·정비·유지비를 한 곳에 모으는 차계부 웹앱입니다. 파일 하나(`index.html`)로 동작하고, 빌드 과정이 없습니다.

- 앱: https://engleshope-glitch.github.io/secretray/car-log/
- 저장소: https://github.com/engleshope-glitch/secretray (`car-log/`)
- 설치: 폰 브라우저(크롬·삼성 인터넷)로 열고 `⋮ → 앱 설치`(또는 홈 화면에 추가)

## 무엇을 하나

| 탭 | 내용 |
| --- | --- |
| 요약 | 차량 요약(현재 주행거리·최근 실연비·누적 연비·1km 비용), 이번 달 유지비(지난달·작년 같은 달 비교) 4칸, 항목 비중, 백업 권유, 최근 기록 |
| 주유 | 이번 달 주유 요약(지난달 평균 단가 비교), 누적 연비, 주유 기록 목록(구간 실연비 배지·월 고르기·찾기) |
| 정비 | 소모품별 교체 주기·다음 예정 km/일·남은 km/D-day·상태 배지, 교체 이력, `📅 일정 앱에 등록` |
| 기타 | 보험료·자동차세·하이패스·주차·세차·수리·과태료·기타, 월별 합계와 분류 비중 |
| 통계 | 12달 막대(주유·정비·기타), 월별 표(주유·정비·기타·합계·**주행거리·연비**), **작년 같은 기간 비교**, 연 요약, 항목별 비중, 차량별 비교 |

설정(⚙)에서 차량 관리, 클라우드 로그인, JSON 백업/복원, 가계부 호환 JSON/CSV·**전체 기록 CSV** 내보내기, 마지막 백업 날짜를 봅니다.

## 데이터

- 기기 저장: `localStorage` 키 `carlog.data.v1`
- 클라우드: 일정수첩·가계부와 **같은 Supabase 프로젝트**의 `public.secretary_state` 한 줄(`user_id`, `data jsonb`, `updated_at`)
  - 차계부 데이터는 `data.carLog` 에만 씁니다.
  - 저장할 때마다 원격 `data` 를 먼저 읽어 깊은 복사한 뒤 `carLog` 만 바꿔 올리므로 `events`·`todos`·`memos`·`ledger`·`notes`·`shortcuts`·`settings` 는 그대로 남습니다.
  - `📅 일정 앱에 등록` 은 같은 원격 문서의 `data.events` 에 일정을 추가합니다(일정수첩 v1.29 `events` 스키마와 동일).

```js
data.carLog = {
  version: 1,
  vehicles:    [{ id, name, model, fuelType, plate, odometer, memo, createdAt }],
  activeVehicleId,
  fuelLogs:    [{ id, vehicleId, date, amount, pricePerL, liters, odometer, full, station, memo, createdAt }],
  maintItems:  [{ id, vehicleId, presetKey, icon, name, intervalKm, intervalMonths, startOdometer, startDate, memo, createdAt }],
  maintLogs:   [{ id, vehicleId, itemId, date, odometer, cost, shop, memo, createdAt }],
  otherCosts:  [{ id, vehicleId, date, category, amount, memo, createdAt }],
  eventLinks:  [{ id, itemId, vehicleId, eventId, date, title, createdAt }],
  meta:        { updatedAt, lastBackupAt }
}
```

## 계산 규칙

- **구간 실연비**: 주행거리 순으로 정렬해 직전 주유와 이번 주유가 **모두 가득 주유**일 때만 `(이번 km − 직전 km) ÷ 이번 주유량`.
- **누적 연비**: `(마지막 km − 첫 km) ÷ (첫 주유를 뺀 주유량 합)`.
- **1km 주행비용**: 주유비 합계 ÷ 주행거리.
- **다음 교체 km/일**: 마지막 교체 기록(없으면 항목의 기준 주행거리·기준일) + 주기.
- **상태**: 남은 km 또는 남은 일수가 0 이하면 `교체 필요`, 남은 km ≤ max(500, 주기의 10%) 또는 남은 일수 ≤ 30 이면 `임박`, 그 밖은 `정상`.
- **월별 주행거리**: 주행거리 순으로 정렬해 `이번 − 직전` 구간 거리를 **이번 주유가 있는 달**에 더합니다.
- **월별 연비**: 그 달의 유효 구간(직전·이번 모두 가득 주유) 거리 합 ÷ 그 구간 주유량 합. 가득 주유가 한 번뿐인 달은 `null`.
- **작년 같은 기간**: 올해 1/1~오늘 vs 작년 1/1~작년 같은 날(2/29는 2/28). 주유·정비·기타·합계와 차액·증감률.
- **연비 배지**: 이 차의 누적 연비 대비 ±10% 안쪽 `ok`, −25%까지 `soon`, 그 아래 `due`.
- **백업 경과일**: `meta.lastBackupAt`(YYYY-MM-DD)부터 오늘까지. 없으면 `null` → 요약에 백업 권유.

## 가계부 호환 내보내기

`{ id, date, amount, category: '교통/차량', subCategory: '주유'|'정비'|기타 분류, method, account, memo, vehicleName, source: 'car-log' }` 형태의 JSON/CSV를 만듭니다.

## 검사

```bash
python3 qa/run_e2e.py            # 배포 주소로 E2E
python3 qa/run_e2e.py http://127.0.0.1:8099/   # 로컬(스크립트가 서버를 띄움)
```

Supabase 요청은 모의 서버로 가로채 `carLog` 외 영역 보존과 일정 등록 스키마를 확인합니다.
