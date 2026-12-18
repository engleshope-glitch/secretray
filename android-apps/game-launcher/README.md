# 원터치 게임 런처 (com.gamelauncher.app)

게임 실행 전에 손으로 맞추던 설정(방해 금지·밝기·음량·화면 회전·백그라운드 정리)을
버튼 한 번으로 적용하고, 게임을 마치면 실행 전 값으로 되돌리는 Android 앱입니다.

- Kotlin + Jetpack Compose (Material 3, 다크 모드 기반)
- minSdk 26 / targetSdk 35 / versionName 1.0.1 (versionCode 2)
- 인터넷 권한 없음

## v1.0.1 — 게임별 프로필
- **여러 게임을 등록하고 게임마다 커스텀 프로필을 따로 저장·전환**합니다.
  게임을 추가하면(패키지 기준) 그 게임만의 옵션 한 벌이 생기고, 프로필 칩을 누르면 즉시 전환됩니다.
  프로필 이름(예: 기본·고성능·절전)을 바꾸거나 프로필을 삭제할 수 있습니다(최소 1개 유지).
- **넓힌 선택지** — 방해 금지 강도(우선 순위 알림만/알람만/완전 무음), 게임 권장 설정
  (해상도 QHD+·FHD+·HD+·SD, 프레임 30·60·90·120·144·165, 성능 모드 절전·균형·고성능·최대),
  기존 밝기·음량·회전·백그라운드 정리·종료 후 복원.
- 해상도·프레임·성능 모드는 안드로이드가 다른 앱에 직접 적용할 수 없어, 프로필에 저장하고
  프로젝트 카드와 실행 안내(토스트)에 권장 설정으로 보여 줍니다.
- 예전(v1.0.0)의 옵션 1세트·대상 게임 1개 저장값은 첫 실행 때 자동으로 프로필 1개로 옮겨집니다.

## 산출물

| 파일 | 설명 |
| --- | --- |
| `app-release.apk` | 서명된 릴리스 APK (v2 서명) |
| `docs/사용안내.md` | 기능 안내 + 실기기 권한 허용 순서 |
| `docs/테스트-결과.md` | 단위 테스트·Lint·서명 결과, 수동 확인 체크리스트 |

## 빌드

```sh
# JDK 17 + Android SDK 35 환경
./build.sh :app:testDebugUnitTest     # 단위 테스트 90건
./build.sh :app:lintRelease           # Lint (Error 0)
./build.sh :app:assembleRelease       # app/build/outputs/apk/release/app-release.apk
```

서명 정보는 `keystore.properties`(커밋 제외)와 `keystore/game-launcher.jks` 에 있습니다.
`versionCode` 를 올려 같은 키스토어로 다시 빌드하면 덮어쓰기 업데이트가 됩니다.

## 구조

```
app/src/main/java/com/gamelauncher/app
├── MainActivity.kt                 메인 화면(시스템 바 여백 처리 포함)
├── LaunchProxyActivity.kt          위젯·바로가기용 투명 실행 통로
├── core/                           안드로이드에 의존하지 않는 순수 로직 (단위 테스트 대상)
│   ├── values/Conversions.kt       밝기·음량 퍼센트 <-> 시스템 값
│   ├── values/Formatters.kt        용량·온도·시각 표기
│   ├── options/LaunchOptions.kt    옵션 묶음, 켠 항목 필터, 스냅샷 필요 여부
│   ├── options/ProfileOptions.kt   해상도·프레임·성능 모드·방해 금지 강도 선택지
│   ├── options/RotationMode.kt     가로/세로/자동 회전
│   ├── profile/GameProfile.kt      게임별 프로필 모델
│   ├── profile/ProfileCodec.kt     프로필 목록 저장 문자열 변환(순수)
│   ├── snapshot/SettingsSnapshot.kt  실행 전 설정 스냅샷(저장/복원 형식)
│   ├── snapshot/SnapshotSummary.kt   복원 배너·알림 문구
│   ├── cleanup/CleanupPlanner.kt   정리 대상 계산(런처·대상 게임·제외 앱 보호)
│   ├── game/InstalledGame.kt       설치 앱 목록 검색·정렬
│   └── status/DeviceStatus.kt      배터리·RAM·저장공간 값과 발열 단계
├── data/                           안드로이드 연동
│   ├── DeviceStatusReader.kt       BatteryManager / ActivityManager / StatFs 실값 읽기
│   ├── SystemSettingsController.kt 방해 금지·밝기·음량·회전 적용/복원, 권한 확인
│   ├── AppCatalog.kt               <queries> 기반 실행 앱 목록·게임 실행 인텐트
│   ├── CleanupRunner.kt            killBackgroundProcesses + 전경 앱 보호
│   ├── LaunchCoordinator.kt        정리 → 스냅샷 → 적용 → 알림 → 실행
│   ├── RestoreNotifier.kt          실행 중 [설정 복원] 알림
│   ├── GameLauncherPrefs.kt        게임별 프로필·즐겨찾기·스냅샷 저장(예전 저장값 자동 이전)
│   └── HomeScreenHelper.kt         위젯/바로가기 고정
├── service/CleanerAccessibilityService.kt  정리 보조(선택)
├── receiver/RestoreReceiver.kt     알림 버튼 처리
├── widget/LaunchWidgetProvider.kt  1×1 / 2×1 위젯
└── ui/                             Compose 화면·테마·ViewModel
```

테스트: `app/src/test/java/com/gamelauncher/app/core/**` (9개 클래스, 90건)
