# 갤럭시 저장공간 정리 (Galaxy Cleaner)

갤럭시(안드로이드 15/16, `targetSdk 35`)에서 **스크린샷·다운로드 / 찌꺼기 / 통화 녹음**을
기간별로 훑어보고, 사용자가 고른 항목만 안전하게 정리하는 앱입니다.

Kotlin + Jetpack Compose + Material 3 로 만들었고, 한국어 UI 에 다크 모드를 지원합니다.

---

## 1. 이 앱이 하는 일

### ① 스크린샷 · 다운로드 기간별 정리 (카메라 원본 보호)
- 기본 스캔 대상은 **`Pictures/Screenshots`, `DCIM/Screenshots`, `Download`** 세 폴더뿐이며,
  폴더별로 켜고 끌 수 있습니다.
- 기간 칩: **오늘 / 이번 주 / 7일 이상 / 30일 이상 / 전체** — 각 칩에 파일 개수가 표시되고,
  화면 위에는 현재 목록의 개수·총 용량과 선택된 개수·용량이 나옵니다.
- 썸네일 미리보기, 항목별 체크 해제, `휴지통으로 이동`(Android 11+ 시스템 확인 창) 또는 `완전 삭제`.
- 삭제는 **200개 단위 청크**로 백그라운드에서 처리합니다. 2만 개(19,882개 · 25.12 GB)를 한 번에 지워도
  화면이 멈추지 않고, `1,250 / 19,882개 삭제 중…` 진행률과 `중단` 버튼이 나옵니다.
  끝나면 실제로 남은 개수·용량을 다시 세어 요약해 줍니다.
- **`DCIM/Camera` 원본 사진은 스캔 단계와 삭제 직전 단계에서 두 번 걸러집니다.**
  어떤 설정을 바꿔도 이 폴더의 파일은 목록에 나타나지 않습니다.

### ② 찌꺼기 · 불필요 파일 정리
| 항목 | 기준 |
| --- | --- |
| 오래된 APK 설치 파일 | `Download` 등의 `.apk`, **7일 이상** 지난 것 |
| 임시·찌꺼기 파일 | `.tmp`, `.temp`, `.log`, `.bak`, **1일 이상** 지난 것 |
| 0바이트 파일 | 크기 0, **1일 이상** 지난 것 |
| 오래된 대용량 다운로드 | **50MB 이상 · 30일 이상** |
| 빈 폴더 | 하위 폴더까지 통틀어 파일이 하나도 없는 폴더 |

- 항목별 파일 개수와 확보 가능 용량을 보여 주고, **기본은 전부 미선택**입니다.
  사용자가 직접 체크한 항목만 정리합니다.
- 빈 폴더는 휴지통을 거치지 않고 바로 삭제됩니다(전체 파일 접근 권한 필요).

### ③ 오래된 통화 녹음 기간별 정리
- 삼성 기본 통화 녹음 폴더(`Recordings/Call`, `Call`, `Recordings/Call recordings`, `Sounds/Call`)의
  `.m4a` 등 오디오 파일을 스캔합니다.
- 기간 칩: **30일 이상 / 90일 이상 / 6개월 이상 / 1년 이상 / 전체** (개수 표시).
- 파일 이름에서 **상대방 이름·전화번호와 녹음 날짜를 분리해** 보여 주고,
  `MediaPlayer` 로 **미리 듣기**(재생/정지, 진행 막대, 재생 시간)를 제공합니다.
- 개별 체크 해제 후 선택한 항목만 휴지통 이동/삭제.

### ④ 선택 저장 · 고급 필터 · 최근 정리 기록 (v1.0.3)
- **선택 영구 저장** — 마지막으로 고른 정리 기간(스크린샷·다운로드), 대상 폴더, 통화 녹음 기간,
  고급 필터 값을 SharedPreferences 에 저장해 앱을 껐다 켜도 그대로 유지합니다.
- **고급 필터(직접 고르기)** — 기본 기간 필터 위에 다음을 겹쳐서 적용할 수 있습니다.
  - 최소 파일 크기: 없음 / 100KB / 1MB / 5MB / 10MB / 50MB / 100MB 이상
  - 직접 기간: 없음 / 3·7·14·30·90·180·365일 이상 지난 파일만
  - 제외할 확장자: jpg·jpeg·png·webp·gif·mp4·apk·zip·pdf·txt·log·m4a (눌러서 제외/해제)
- **최근 정리 기록** — 화면 맨 위 카드에 정리 결과(일시·확보 용량·건수·정리한 곳·휴지통/삭제)를
  최근 10건까지 저장해 보여 줍니다. '기록 지우기'로 비울 수 있습니다.

---

## 2. 안전장치

1. **카메라 원본 보호** — `CameraGuard` 가 `DCIM/Camera` 경로를 정규화해 판별하고,
   스캐너와 삭제 컨트롤러 양쪽에서 제외합니다. 단위 테스트로 고정되어 있습니다.
2. **기본값이 안전한 방향** — 스크린샷·녹음은 기본 선택(체크 해제 방식), 찌꺼기는 기본 미선택(체크 방식).
3. **실행 전 확인 대화상자** — 개수와 용량을 숫자로 보여 주고, 삭제는 "되돌릴 수 없음"을 명시합니다.
4. **시스템 확인 창** — Android 11+ 에서는 `MediaStore.createTrashRequest` /
   `createDeleteRequest` 로 OS 자체 확인 창을 한 번 더 거칩니다.
5. **휴지통 우선** — `휴지통으로 이동`을 기본 동작으로 두고, `삭제`는 색으로 구분해 따로 눌러야 합니다.
6. **청크 처리(대량 삭제 안전)** — URI 2만 개를 한 번에 시스템에 넘기면 Binder 한도(1MB)를 넘어 ANR 이 나므로,
   삭제·휴지통 이동은 항상 200개(최대 250개)씩 나눠 `Dispatchers.IO` 에서 순차 처리합니다.
   묶음마다 진행률을 갱신하고, `중단`(플래그·`Job.cancel`)을 확인합니다.
7. **실패 보고** — 권한이 없거나 일부 파일을 지우지 못하면 "N개는 삭제하지 못했습니다"로 알립니다.

---

## 3. 설치

### 이미 빌드된 APK
```
deliverables/galaxy-cleaner/app-release.apk   ← 릴리스 서명본 (권장)
deliverables/galaxy-cleaner/app-debug.apk     ← 디버그 빌드
```

1. APK 를 갤럭시로 옮깁니다(USB, 클라우드, 메신저 등).
2. 파일 앱에서 APK 를 눌러 설치합니다. "출처를 알 수 없는 앱" 허용을 한 번 켜야 합니다.
3. 처음 실행하면 권한 카드가 나옵니다. **권한 허용** → 사진/오디오 접근을 허용합니다.
4. 찌꺼기·빈 폴더까지 정리하려면 **모든 파일 접근 설정** → 해당 앱 → "모든 파일 관리 허용"을 켭니다.

> 릴리스 APK 는 전달된 폴더에 들어 있는 자체 서명 키(`keystore/galaxy-cleaner.jks`)로 서명했습니다.
> 개인 설치용이며, 나중에 직접 빌드해 덮어쓰려면 **같은 키**로 서명해야 업데이트가 됩니다.

### adb 로 설치
```bash
adb install -r app-release.apk
```

---

## 4. 권한 안내

| 기능 | Android 13+ | Android 12 이하 |
| --- | --- | --- |
| 스크린샷·다운로드 이미지 | `READ_MEDIA_IMAGES` (14+ 는 선택 접근도 허용) | `READ_EXTERNAL_STORAGE` |
| 통화 녹음 | `READ_MEDIA_AUDIO` | `READ_EXTERNAL_STORAGE` |
| 찌꺼기·빈 폴더 | `MANAGE_EXTERNAL_STORAGE` (선택) | `WRITE_EXTERNAL_STORAGE` |

- `MANAGE_EXTERNAL_STORAGE` 는 **선택**입니다. 허용하지 않아도 스크린샷·통화 녹음 정리는 그대로 동작합니다.
  (Android 11 부터 `Download` 폴더의 일반 파일은 이 권한 없이는 목록에 보이지 않습니다.)
- 다만 **대량 영구 삭제**는 `모든 파일 접근`이 있으면 확인 창 없이 백그라운드에서 한 번에 처리되고,
  없으면 200개마다 시스템 확인 창이 뜹니다. 앱이 그 차이를 미리 안내합니다.
  휴지통 이동은 권한과 무관하게 시스템 확인 창이 필요합니다(200개 단위).
- Android 14 의 "일부 사진만 허용"을 고르면 선택한 사진만 스캔됩니다(앱이 상태를 표시합니다).

---

## 5. 빌드

```bash
# 요구 사항: JDK 17, Android SDK (platform 35, build-tools 35.0.0)
export ANDROID_HOME=$HOME/Android/Sdk

./gradlew testDebugUnitTest     # 단위 테스트
./gradlew assembleDebug         # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease       # app/build/outputs/apk/release/app-release.apk
```

- `keystore.properties` 가 있으면 릴리스가 서명됩니다.
  ```properties
  storeFile=keystore/galaxy-cleaner.jks
  storePassword=<keystore.properties 참고>
  keyAlias=galaxycleaner
  keyPassword=<keystore.properties 참고>
  ```
- 파일이 없으면 `app-release-unsigned.apk` 가 나옵니다.
- Android Studio: `Open` → 이 폴더 선택 → Gradle 동기화 → `Run`.
- GitHub Actions: `.github/workflows/build-apk.yml` 이 push/수동 실행 시
  테스트 → 디버그/릴리스 APK 빌드 → 아티팩트 업로드까지 수행합니다.

---

## 6. 프로젝트 구조

```
app/src/main/java/com/galaxycleaner/
├── MainActivity.kt              # Compose 진입점(엣지투엣지)
├── GalaxyCleanerApp.kt
├── core/                        # 안드로이드에 의존하지 않는 순수 로직 (단위 테스트 대상)
│   ├── model/
│   │   ├── MediaFile.kt         # 파일 한 건 표현
│   │   ├── PeriodFilter.kt      # 오늘/이번 주/7일/30일/전체
│   │   ├── Categories.kt        # 찌꺼기 항목, 녹음 기간, 이름 해석 결과
│   │   └── ScanFolder.kt        # 스캔 대상 폴더
│   └── logic/
│       ├── CameraGuard.kt       # DCIM/Camera 보호
│       ├── JunkRules.kt         # 찌꺼기 판정 규칙
│       ├── RecordingRules.kt    # 통화 녹음 폴더 판정
│       ├── RecordingNameParser.kt
│       ├── EmptyFolderFinder.kt
│       ├── FileGrouper.kt       # 기간 그룹·요약, 중복 제거
│       ├── Selection.kt
│       ├── DeleteChunking.kt    # 200개 청크 분할·진행률 문구
│       ├── BulkDeleteRunner.kt  # 청크 순차 실행·취소·집계
│       ├── ChunkedDeleteSession.kt # MediaStore 확인 창 순차 흐름
│       ├── DeletePolicy.kt      # 직접 삭제 vs 시스템 확인 선택
│       ├── DeleteSummary.kt     # 완료/중단 요약
│       └── SizeFormatter.kt
├── data/                        # 안드로이드 연동
│   ├── StorageScanner.kt        # MediaStore 조회 + 파일 시스템 순회 + 썸네일
│   ├── TrashController.kt       # 휴지통/삭제/빈 폴더 삭제
│   └── PermissionState.kt       # 버전별 권한 상태
├── audio/AudioPreviewPlayer.kt  # 통화 녹음 미리 듣기
└── ui/
    ├── CleanerApp.kt            # 탭·상단바·하단 실행바·확인 대화상자
    ├── CleanerViewModel.kt      # 스캔/선택/삭제 상태·백그라운드 삭제 실행
    ├── CleanerUiState.kt
    ├── DeleteUiState.kt         # 진행률·중단·요약 상태
    ├── Format.kt
    ├── components/              # 썸네일, 파일 행, 요약 카드, 권한 카드, 실행 바
    ├── screens/                 # 스크린샷 / 찌꺼기 / 통화 녹음 화면
    └── theme/                   # Material 3 색·타이포(다크 모드)
```

`app/src/test/java/com/galaxycleaner/core/` 에 순수 로직 단위 테스트가 있습니다.

---

## 7. 알려진 한계

- 통화 녹음은 **삼성 기본 녹음 폴더 이름**을 기준으로 찾습니다. 제조사/모델에 따라 폴더가 다르면
  파일이 보이지 않을 수 있고, 그때는 `Recordings` 루트 전체를 보조로 스캔합니다.
- `MANAGE_EXTERNAL_STORAGE` 는 Google Play 정책상 일반 배포가 제한되는 권한입니다.
  이 앱은 개인 설치(사이드로드)를 전제로 하며, Play 스토어 배포용이 아닙니다.
- 휴지통 이동은 Android 11+ 에서만 가능합니다(그 이전 버전은 즉시 삭제).
- `모든 파일 접근` 없이 2만 개를 영구 삭제하면 시스템 확인 창이 200개마다(약 100번) 표시됩니다.
  Android 가 앱 대신 승인하는 방법을 제공하지 않기 때문이며, 권한을 켜면 한 번에 처리됩니다.
- 삭제 확인 창의 최종 승인은 항상 사용자가 OS 화면에서 누릅니다(앱이 대신 누르지 않습니다).

---

## 8. 변경 이력

| 버전 | 날짜 | 내용 |
| --- | --- | --- |
| 1.0.3 | 2026-12-18 | 선택 영구 저장(기간·폴더·녹음 기간·고급 필터) · 고급 필터(최소 크기/직접 기간/확장자 제외) · 상단 최근 정리 기록(일시·확보 용량·건수) · 잠긴 화면 파일 복원. `versionCode 4` |
| 1.0.2 | 2026-12-02 | 대량 삭제 ANR 수정 — 19,882개 삭제 시 응답 없음. 200개 청크·백그라운드 코루틴, 진행률/중단/요약 UI, 대량 안내. `versionCode 3` |
| 1.0.1 | 2026-12-02 | 태블릿·폰 edge-to-edge 인셋 수정 — 하단 `휴지통`/`삭제` 실행 바가 내비게이션 바에 가리던 문제 해결(`safeDrawing` 인셋, `values-v27` 테마로 컷아웃 대응), 상단 바·목록 여백 점검. `versionCode 2` |
| 1.0.0 | 2026-12-02 | 최초 릴리스 — 스크린샷·다운로드 / 찌꺼기 / 통화 녹음 정리 |
