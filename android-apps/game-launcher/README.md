# 원터치 게임 런처 (com.gamelauncher.app)

게임 실행 전에 손으로 맞추던 설정(방해 금지·밝기·음량·화면 회전·백그라운드 정리)을
버튼 한 번으로 적용하고, 게임을 마치면 실행 전 값으로 되돌리는 Android 앱입니다.

- Kotlin + Jetpack Compose (Material 3, 다크 모드 기반)
- minSdk 26 / targetSdk 35 / versionName 1.0.0 (versionCode 1)
- 인터넷 권한 없음

## 산출물

| 파일 | 설명 |
| --- | --- |
| `app-release.apk` | 서명된 릴리스 APK (v2 서명, 10.3 MiB) |
| `docs/사용안내.md` | 기능 안내 + 실기기 권한 허용 순서 |
| `docs/테스트-결과.md` | 단위 테스트·Lint·서명 결과, 수동 확인 체크리스트 |

## 빌드

```sh
# JDK 17 + Android SDK 35 환경
tools/gw.sh :app:testDebugUnitTest     # 단위 테스트 79건
tools/gw.sh :app:lintDebug             # Lint (Error 0)
tools/gw.sh :app:assembleRelease       # app/build/outputs/apk/release/app-release.apk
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
│   ├── options/RotationMode.kt     가로/세로/자동 회전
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
│   ├── GameLauncherPrefs.kt        옵션·대상·즐겨찾기·스냅샷 저장
│   └── HomeScreenHelper.kt         위젯/바로가기 고정
├── service/CleanerAccessibilityService.kt  정리 보조(선택)
├── receiver/RestoreReceiver.kt     알림 버튼 처리
├── widget/LaunchWidgetProvider.kt  1×1 / 2×1 위젯
└── ui/                             Compose 화면·테마·ViewModel
```

테스트: `app/src/test/java/com/gamelauncher/app/core/**` (8개 클래스, 79건)
