# 🥒 피클 단톡방 Android 앱 v1.0.0

배포된 단톡방 웹앱(<https://engleshope-glitch.github.io/secretray/pickle-chat/>)을 폰에 앱으로 설치해
쓰기 위한 Android 껍데기(WebView) 앱입니다. 화면·기능은 웹앱 그대로이고, 앱은 폰에만 있는 것들을 붙입니다.

| 항목 | 값 |
|---|---|
| 패키지 | `com.picklechat.app` (범용 — 특정인·회사명 없음) |
| 버전 | versionCode `1` / versionName `1.0.0` |
| 최소·대상 SDK | minSdk 26 (Android 8.0) / targetSdk 35 |
| 스택 | Kotlin 2.0.21 · Android Gradle Plugin 8.7.3 · Activity + WebView + SwipeRefreshLayout + WorkManager |
| APK | `app-release-v1.0.0.apk` (2,172,523 bytes) |
| SHA-256 | `de08ce369be641220f83ee21d748f9258392290c678afecca087d6539b5fef99` |
| 서명 | v2 · v3 (`keystore/picklechat-release.keystore`, 인증서 SHA-256 `bb68bda2…f2493f`) |

## 앱이 더하는 것

| 기능 | 내용 |
|---|---|
| 풀스크린 WebView | 상태 바·내비게이션 바·키보드 인셋을 직접 계산. 주소창 없이 웹앱 전체 화면 |
| 세션 유지 | `localStorage`·DOM Storage 를 켜서 발신자 칩·마지막 화면이 앱을 껐다 켜도 남음 |
| 당겨서 새로고침 | 대화 목록이 **맨 위일 때만** 동작(대화 중간에서 끌어도 걸리지 않음). 웹앱의 [지금 동기화] 버튼도 그대로 |
| 뒤로가기 | 열린 시트를 먼저 닫고, 없으면 히스토리 뒤로, 그것도 없으면 앱 종료 |
| 파일 선택 | `<input type="file">` → 안드로이드 문서 선택기(accept 확장자를 MIME 으로 변환) |
| 파일 저장 | SQL 모달의 `파일 저장`(`a[download]`)을 가로채 이름 그대로 **다운로드 폴더**에 저장(Android 10+ 권한 불필요) |
| 새 메시지 알림 | 앱 밖에 있을 때 15분마다 Supabase 를 읽어 새 글을 알림으로. **연결 정보 → 🔔 새 메시지 알림**에서 켜고 끔 |
| 오류 화면 | 인터넷이 없거나 페이지가 안 열리면 "다시 시도" 화면 |

## 주입 스크립트 (페이지는 그대로)

`WebBridgeScript.kt` 가 안드로이드에만 필요한 것을 덧붙입니다. 웹앱 `index.html` 은 한 글자도 고치지 않습니다.

1. `DOC_START_JS` — 페이지 스크립트보다 먼저 `fetch` 를 감싸 Supabase 주소·공개 키를 알아냄(알림 점검이 같은 값을 씀)
2. `DOWNLOAD_HOOK` — `a[download]` 클릭을 가로채 파일 이름·내용을 앱으로
3. `FEED_HOOK` — 대화 목록이 맨 위인지 앱에 알림
4. `SETTINGS_HOOK` — 연결 정보 시트에 '새 메시지 알림' 버튼 추가
5. `SNAPSHOT_JS` — 마지막으로 읽은 메시지 번호·접속 정보를 앱에 전달
6. `BACK_JS` — 뒤로가기 한 번에 열린 시트 닫기

## 빌드

```bash
./build.sh :app:testReleaseUnitTest   # 단위 테스트 65개
./build.sh :app:lintRelease           # Lint (오류 0)
./build.sh :app:assembleRelease       # app/build/outputs/apk/release/app-release.apk
```

`build.sh` 는 작은 빌드 환경용입니다(JDK 17 · Android SDK 35 · Gradle 8.9, 데몬 없이 1워커).
서명 정보는 `keystore.properties`(로컬 보관)에 있고, 없으면 서명 없이 빌드됩니다.

## 폴더

```
app/src/main/java/com/picklechat/app/
  MainActivity.kt            WebView · 인셋 · 다리(JS↔앱) · 파일 저장 · 알림 설정
  core/AppLinks.kt           앱 안/밖 주소 판단
  core/WebBridgeScript.kt    주입 스크립트
  core/AlertSnapshot.kt      페이지가 준 상태 파싱(주소·키 검증)
  core/MessageAlert.kt       알림 제목·본문 규칙
  core/MessagePoller.kt      백그라운드 점검 로직(HTTP 주입 가능)
  core/DownloadName.kt       파일 이름 다듬기
  core/FilePickerMimes.kt    accept → 문서 선택기 MIME
  core/RefreshGate.kt        당겨서 새로고침 조건
  alarm/…                    AlertPrefs · Worker · Notifier · Scheduler · HttpUrlGet
  ui/…                       InsetsPolicy · ChatSwipeRefresh
app/src/test/…               단위 테스트 65개
tools/make_launcher_icon.py  런처 아이콘(말풍선+오이) 생성
tools/qa_webview.py          페이지 주입 스크립트 QA(Playwright)
docs/                        테스트 결과 · 서명 키 · 사용 안내
```

## 검사

```bash
python3 tools/qa_webview.py --shots     # Playwright Chromium 이 필요합니다
```

이번 빌드 환경에는 Chromium 이 쓰는 `libnspr4`·`libnss3` 가 없어 위 스크립트는 돌지 않았고,
같은 항목을 관리형 브라우저(Chrome)에서 같은 스크립트로 확인했습니다. 자세한 내용은
[docs/테스트-결과.md](docs/테스트-결과.md) 5절.
