# ⛳ 골프 샷 분석 (Golf Shot Analyzer)

연습장 **임팩트비전(Impact Vision)** 타석 화면에 뜨는 숫자를 모아 **풀스윙(장타)** 과
**어프로치(웨지)** 를 분석하는 안드로이드 앱입니다.
**타석 화면 사진을 여러 장 고르면 기기 안에서 글자를 읽어(OCR) 바로 등록**합니다.
등록이 끝난 사진은 갤러리 휴지통으로 정리할 수 있습니다(기본 켜짐).
기록은 기기 안에만 남습니다.

- Kotlin + Android **WebView + Native Bridge** (화면 `assets/index.html`, 파일·사진·OCR·뒤로가기만 네이티브)
- `minSdk 26` (Android 8.0) / `targetSdk 35` (Android 15)
- 패키지 `com.golfanalyzer.app` · 앱 이름 **골프 샷 분석** · 버전 **1.0.3** (versionCode 4)
- OCR: **Google ML Kit `text-recognition-korean:16.0.1` (번들형)** — 모델이 APK 안에 있어 **오프라인 동작**
- **표준 시스템 바 레이아웃**(`setDecorFitsSystemWindows(true)` + 루트 레이아웃 인셋) · 라이트/다크 자동 · Android 뒤로가기 지원

## 화면 구성

| 탭 | 내용 |
| --- | --- |
| **사진으로 한 번에 등록** (풀스윙·어프로치 탭 맨 위) | 사진 **5~30장 일괄 선택** → 온디바이스 OCR → 자동 파싱 → **원탭 저장**(자동 저장 기본 ON) · **등록한 사진 갤러리 휴지통 정리**(기본 ON) · 확인 창에서 클럽/풀스윙·어프로치/목표 거리 수정 · 되돌리기 · 중복(Ball 번호) 자동 제외 · 숫자 없는 그래프 화면 자동 스킵 |
| **풀스윙** | 기계 우측 패널 10개 항목 입력(비거리·캐리·런·헤드스피드·볼스피드·발사각·좌우거리·방향각·백스핀·사이드스핀) + 스매시 자동 계산, 최근 5타 요약표, 샷 기록 |
| **어프로치** | 목표 거리(거리변경)·클럽(PW·50°·52°·56°·SW·60°)·스윙 크기(7시/8시/9시/풀) · 캐리/런/비거리 · 헤드/볼스피드 · 좌우거리/방향각 · 백스핀/사이드스핀 · 사진, 최근 5타 표(목표 열 포함), 기록 |
| **분석** | 풀스윙/어프로치 전환, 클럽별 필터, KPI 판정(스매시·발사각·백스핀, 어프로치는 MAE·±3m/±5m 안착률), 진단 문구, 탄도(거리×높이), 좌우 탄착 분포, 클럽별 평균 막대, 어프로치 스윙 크기·목표 거리표 |
| **백업** | `shots` + `approaches` 통합 JSON 내보내기/불러오기(중복 id 무시), 예시 데이터, 전체 삭제 |

### 사진 자동 등록이 읽는 것

| 화면 | 읽는 값 |
| --- | --- |
| 우측 상세 패널 | 비거리 · 캐리 · 런 · 헤드스피드 · 볼스피드 · 발사각 · 좌우거리 · 방향각 · 백스핀 · 사이드스핀 (+ 스매시 자동 계산) |
| 우측 상단 최근 5타 표 | `Club · Distance · Carry · Ball.Spd · Angle · Direction`, `Ball : 083` |
| 우측 하단 클럽 아이콘 | `7 Iron` · `Driver` · `SW` · `PW` · `50°` |
| 어프로치 화면 | 목표 거리 `70.01m` + `+1.01m` → 어프로치 분류 · 목표 반영 |

- **클럽은 `Club` 열과 오른쪽 아래 클럽 아이콘에서만** 읽습니다. `50m` 거리·`50mm` 티 높이·축 눈금 `50`·
  방향각 `5.6` 같은 숫자는 클럽 후보에서 제외하고, `SW` 를 `5W` 로 오인식해도 `SW` 로 매핑합니다(v1.0.2).
- 유틸리티는 번호까지 읽습니다 — `U4`/`H4`/`4U`/`4H`/`4 Utility` → **`4U`(4번 유틸)** (v1.0.3).

- 상세 패널이 잘린 사진은 **5타 표의 마지막 줄**을 그 샷으로 씁니다.
- 보정: L/R·좌/우·유니코드 마이너스, `14.5°`→`14.50m`, `124.6m`→`1246m`, `7I`→`17`,
  옆 칸이 붙은 `129.6m124.6m`, 비스듬한 촬영으로 값이 반 줄 밀린 경우, 차트 축 눈금 혼입.

### 기계 표기 그대로

- 화면의 `L36.8m` / `R5.6°` / `L835` 같은 **좌우 표기**를 그대로 입력할 수 있습니다.
  저장은 왼쪽 = 음수, 오른쪽 = 양수로 통일합니다(`-` `+` 부호, `좌` `우` 도 인식).
- 요약표의 `Direction` 은 기계처럼 **왼쪽 − / 오른쪽 +** 로 표시합니다.
- 비거리는 `캐리 + 런` 자동 계산. 기계가 보여 주는 값을 그대로 적으면 그 값을 유지합니다(반올림 0.1m 차이 보존).
- 스매시 팩터는 기계에 없으므로 `볼스피드 ÷ 헤드스피드` 로 자동 계산하고, 직접 고칠 수도 있습니다.
- 속도 단위는 `m/s`(기본) ↔ `mph` 전환. 저장은 항상 m/s 기준입니다.
- 웨지 스매시는 실측(1.22~1.24)을 반영해 적정 상한을 1.24~1.30 으로 조금 넓혔습니다.

## 실측 데이터 파일

| 파일 | 내용 |
| --- | --- |
| `driver-10-shots.json` | 2026-12-03 드라이버 실측 **8타**(Ball 001~008, 사진 10장) |
| `practice-shots-sample.json` | 위 8타 + 웨지·어프로치 **20타**(SW 12·PW 8, Ball 041~060, 사진 20장) = **28타 통합본** |

두 파일 모두 앱의 **백업 › JSON 불러오기** 로 그대로 넣을 수 있습니다(같은 id 는 한 번만).
사진 10장·20장 중 일부는 탄도/탄착 그래프 화면이라 샷 값이 없고, 5타 요약표에만 있는 샷은
헤드스피드·좌우거리·백스핀 등이 `null` 입니다. 자세한 판독 근거는 두 파일의 `memo`·`note` 에 적었습니다.

## 계산식

`memory/clones/.../0-golf-formulas.md`(트랙맨·한국 아마추어 기준)를 그대로 따릅니다.

- 스매시 = 볼스피드 ÷ 헤드스피드
- 비거리 = 캐리 + 런, 런 = 비거리 − 캐리
- 탄도 높이(추정) = `0.55 × 캐리 × tan(발사각)` — 기계에 높이 항목이 없어 그래프용으로만 사용
- 어프로치 거리 오차 = 실제 비거리 − 목표, 안착률 = `hypot(거리오차, 좌우편차)` ≤ 3m / 5m 비율
- 편향(평균) / 일관성(표준편차): |평균| > 8m → 에이밍, 표준편차 > 15m → 일관성 점검
- 탄도 4분면(발사각·백스핀) 진단, 드라이버는 볼스피드 × 3.25~3.45 로 기대 캐리 비교

## 빌드

```sh
cd deliverables/golf-app
./gw.sh testDebugUnitTest      # 단위 테스트 40건
./gw.sh :app:lintRelease       # Lint 0 errors
./gw.sh assembleRelease        # 서명된 release APK (약 23MB, OCR 모델 포함)
cp app/build/outputs/apk/release/app-release.apk app-release.apk
```

서명 키: `keystore/golf-analyzer.jks` (별칭 `golfanalyzer`, `keystore.properties`)
인증서 SHA-256: `4D:1D:2B:B0:0A:3F:57:60:69:E2:98:83:03:BD:DC:01:27:16:D9:FA:40:C3:D5:12:CE:7F:B3:AA:A2:59:16:8E`
ABI: `arm64-v8a`, `armeabi-v7a` (`ndk.abiFilters`)

## 웹 화면 검증

```sh
export LD_LIBRARY_PATH=/workspace/.local/pwlibs/usr/lib/x86_64-linux-gnu
python3 qa/verify.py            # 117 checks (입력·자동계산·필터·차트·JSON·사진·뒤로가기·단위·다크·y축)
python3 qa/verify-ocr.py        # 77 checks (사진 자동 등록·확인 창·되돌리기·중복·진행률·사진 정리·4번 유틸)
python3 qa/verify-practice.py   # 25 checks (실측 28타 불러오기·SW/PW 분석)
```

결과는 `docs/테스트-결과.md`, 화면 캡처는 `docs/screens/` 에 있습니다.
실제 사진에서 뽑은 OCR 줄(`qa/ocr-samples/*.tsv`)은 단위 테스트 `ImpactVisionRealOcrTest` 가 읽습니다.

## 폴더 구조

```
golf-app/
├── app/src/main/assets/index.html              화면·로직 (단일 파일)
├── app/src/main/java/com/golfanalyzer/app/
│   ├── MainActivity.kt                         WebView · 표준 시스템 바(루트 인셋) · 뒤로가기 · 사진 선택 · 사진 여러 장 → OCR · 등록 사진 휴지통
│   ├── GolfBridge.kt                           JS 브리지(JSON 저장/공유, 사진, pickShots/cleanupShots/ocrStatus)
│   ├── MediaUris.kt                            포토 피커 URI → 갤러리 항목 URI 변환
│   ├── OcrEngine.kt                            ML Kit 한국어 온디바이스 OCR 래퍼(백그라운드)
│   └── core/
│       ├── ShotMath.kt                         계산식
│       └── ImpactVisionParser.kt               타석 화면 OCR 줄 → 샷 (순수 Kotlin, 단위 테스트 대상)
├── app/src/test/java/.../
│   ├── MediaUrisTest.kt                        2건 (포토 피커 URI → MediaStore ID)
│   └── core/
│       ├── ShotMathTest.kt                     11건
│       ├── ImpactVisionParserTest.kt           20건 (실측 좌표·문자열, 클럽 오인식 차단, U4/H4)
│       └── ImpactVisionRealOcrTest.kt          7건 (실제 사진 OCR 줄)
├── driver-10-shots.json                        드라이버 실측 8타
├── practice-shots-sample.json                  실측 28타 통합본
├── qa/verify.py · verify-ocr.py · verify-practice.py · ocr-samples/
├── docs/사용안내.md · docs/테스트-결과.md · docs/screens/
├── parts-v101/ · parts-v102/ · parts-v103/     APK 8MB 이하 분할 zip(전송용)
└── keystore/golf-analyzer.jks
```
