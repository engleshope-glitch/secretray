# Android 앱 소스 (12종)

김진현 님 계정의 기존 Android 앱 11종과 2026-12-19 신규 추가된 **부자재 재고관리**(`sub-material-inventory-app/`) **빌드용 소스 전체**입니다. 서명 키·비밀번호·APK·빌드 산출물은
저장소 정책상 포함하지 않았습니다(`pickle-chat-app` 은 저장소 최상위 `../pickle-chat-app/` 에 있습니다).

- 앱별 폴더에 Android 프로젝트가 그대로 들어 있습니다: `app/src`(main·test), `app/build.gradle.kts`,
  `app/proguard-rules.pro`, `build.gradle.kts`, `settings.gradle.kts`, `gradle/wrapper`, `gradlew`,
  `gradle.properties`, `README.md`, `docs/`
- 빌드 환경(11종 공통): JDK **17**, AGP **8.7.3**, Kotlin **2.0.21**, Gradle wrapper **8.9**, compileSdk/targetSdk **35**, minSdk **26**
- 각 앱 README·`docs/` 에 화면·데이터 형식·변경 이력이 있습니다.

## 빠진 것 (일부러 뺐습니다)

| 뺀 것 | 이유 |
|---|---|
| `keystore/`, `*.jks`, `*.keystore`, `keystore.properties` | 서명 개인 키·비밀번호. `.jks`/`.keystore` 12종은 따로 전달된 `handoff-keystore-files-only.zip` 과 각 금고 항목(`KEYSTORE_PASSWORD_<앱>`)으로 붙이면 됩니다. |
| `app/google-services.json` | Firebase 클라이언트 설정(프로젝트 번호·API 키). FCM 을 쓰는 앱은 `couple-diary-app` 하나이고, 이 파일이 없으면 gradle 이 Firebase 플러그인을 자동으로 끄고 빌드만 합니다(푸시만 빠짐). |
| `local.properties`, `.gradle/`, `.kotlin/`, `build/`, `.cxx/` | 로컬 경로·캐시·산출물 |
| `*.apk`, `*.aab`, `parts-v*/` 분할 zip, `cd-v*-b64-*.txt` | 빌드 산출물·전송용 조각 |
| `docs/screens`, `qa/` 안의 화면 캡처 PNG | 개인 화면 캡처 |
| `golf-app/driver-10-shots.json` | 개인 연습 기록 내보내기(`practice-shots-sample.json` 은 예시라 남겨 둠) |
| `.github/workflows/` | Pickle GitHub 연결에 `workflows` 쓰기 권한이 없어 푸시가 거부됩니다. `galaxy-cleaner` 의 원본 워크플로는 `deliverables/galaxy-cleaner/.github/workflows/build-apk.yml` 에 있고, GitHub 웹에서 직접 올리면 됩니다. |

## 서명 붙여 빌드하기

1. `keystore.properties` 를 앱 폴더 루트에 만듭니다(저장소에 올리지 않음):
   ```
   storeFile=keystore/<앱>.jks
   storePassword=<키스토어 비밀번호>
   keyAlias=<alias>
   keyPassword=<키스토어 비밀번호>
   ```
   `keystore.properties` 가 없으면 `hasReleaseSigning = false` 가 되어 **서명 없이(release unsigned)** 빌드됩니다.
2. `./gradlew :app:assembleRelease` (또는 각 앱의 `build.sh`·`gw.sh`). 산출물: `app/build/outputs/apk/release/`
3. 서명 확인: `apksigner verify --verbose app-release.apk`
4. `build.sh`·`gw.sh` 는 방울 쪽 작업 환경 경로를 적어 둔 도우미라, 다른 환경에서는 그냥 `./gradlew` 를 쓰면 됩니다.

`keystore.properties` 의 **별칭(alias)** 은 아래 표에, 각 앱 `docs/`·`README.md` 에 인증서 SHA-256 지문이 적혀 있습니다.
비밀번호 값은 문서에 남기지 않았습니다(원본 문서에 있던 평문은 치환).

## 앱별 요약

| 앱 | 폴더 | 앱 이름 | applicationId | versionName / versionCode | 서명 설정 | FCM |
|---|---|---|---|---|---|---|
| 일정관리 | `calendar-app/` | 일정관리 | `com.calendarmanager.calendar` | 1.2.12 / 24 | 지정 없음 — AGP 기본(minSdk 26 → v2 서명) | — |
| 차계부 | `car-log-app/` | 차계부 | `com.carlog.app` | 1.0.1 / 2 | **v1 끔, v2·v3 켬** (`enableV1Signing=false`) | — |
| 우리 둘 | `couple-diary-app/` | 우리 둘 | `com.couplediary.ourtwo` | 1.1.16 / 17 | 지정 없음 — AGP 기본(v2), 같은 키로 덮어쓰기 | **사용** (`firebase-messaging`, `UpdateMessagingService`) |
| 배차문자 | `dispatch-sms-app/` | 배차문자 | `com.daedong.dispatchsms` | 1.0.3 / 4 | **v1·v2 명시** (`enableV1Signing=true`, `enableV2Signing=true`) | — |
| 저장공간 정리 | `galaxy-cleaner/` | 저장공간 정리 | `com.galaxycleaner` | 1.0.2 / 3 | 지정 없음 — AGP 기본(v2) | — |
| 원터치 게임 런처 | `game-launcher/` | 원터치 게임 런처 | `com.gamelauncher.app` | 1.0.0 / 1 | 지정 없음 — AGP 기본(v2) | — |
| 골프 샷 분석 | `golf-app/` | 골프 샷 분석 | `com.golfanalyzer.app` | 1.0.3 / 4 | 지정 없음 — AGP 기본(v2) | — |
| 가계부 | `ledger-app/` | 가계부 | `com.ledgermanager.ledger` | 1.0.14 / 15 | 지정 없음 — AGP 기본(v2) | — |
| 메모관리 | `memo-app/` | 메모관리 | `com.memomanager.memo` | 1.0.12 / 13 | 지정 없음 — AGP 기본(v2) | — |
| 원판재고 관리 | `panel-inventory-app/` | 원판재고 관리 | `com.panelinventory.app` | 1.0.1 / 2 | 지정 없음 — AGP 기본(v2) | — |
| 할일관리 | `todo-app/` | 할일관리 | `com.todomanager.todo` | 1.0.11 / 12 | 지정 없음 — AGP 기본(v2), 키스토어 형식 JKS | — |
| 부자재 재고관리 (신규 2026-12-19) | `sub-material-inventory-app/` | 부자재 재고 | `com.submaterialinventory.app` | 1.0.0 / 1 | 지정 없음 — AGP 기본(v2), 새 키스토어 `submaterialinventory` · 금고 `KEYSTORE_PASSWORD_SUB_MATERIAL_INVENTORY` | — |

- 디버그 빌드는 11종 모두 `applicationIdSuffix = ".debug"`, `versionNameSuffix = "-debug"` 입니다
  (단, `couple-diary-app` 은 Firebase 패키지 일치 때문에 suffix 를 두지 않고 `-debug` 이름만 붙입니다).
- 키스토어 별칭: `calendarmanager`, `carlog`, `couplediary`, `dispatchsms`(파일 `dispatch-sms.jks`), `galaxycleaner`,
  `gamelauncher`, `golfanalyzer`, `ledgermanager`, `memomanager`, `panelinventory`, `todomanager`, `submaterialinventory`(2026-12-19 신규).
- 서버 연결은 대부분 Supabase(`zzrgjdzybrjemkorrlmj` · publishable 키 앱 내장)이고, `couple-diary-app` 은 별도 프로젝트
  (`ltksbnrgvqwjfqdrcmjf`)를 씁니다. 두 키 모두 웹앱(`../index.html` 등)에 이미 공개된 **클라이언트용 publishable 키**입니다.
