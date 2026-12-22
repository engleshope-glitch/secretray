# 🚗 차계부 Android (com.carlog.app)

웹앱 `car-log/`(저장소 루트, v1.1.1)을 그대로 품은 안드로이드 앱입니다.
페이지는 **한 글자도 고치지 않고** `app/src/main/assets/www/` 에 들어 있고,
안드로이드에만 필요한 동작(파일 저장·가져오기, 하단 안전영역, 뒤로가기, 소모품 알림)은
`core/WebBridgeScript.kt` 의 주입 스크립트로 붙입니다.

## 구조

```
app/src/main/assets/www/            웹앱 그대로 (index.html·sw.js·manifest·icons)
app/src/main/java/com/carlog/app/
  MainActivity.kt                   WebView 껍데기 · 알림 설정 화면 · 파일 저장/공유
  core/ExportFile.kt                내보내기 파일 이름·MIME·base64 (순수 계산)
  core/FilePickerMimes.kt           <input type=file> accept → 안드로이드 MIME
  core/WebBridgeScript.kt           페이지에 넣는 JS 조각들
  core/AlertSettings.kt             알림 설정(켜기·시각·임박 기준)
  core/AlertSnapshot.kt             페이지 → 앱 소모품 요약(줄 형식) 읽고 쓰기
  core/MaintAlert.kt                교체 필요/임박 판정과 알림 문구
  core/NextRun.kt                   매일 점검 첫 실행까지 남은 시간
  alarm/AlertPrefs.kt               기기 저장소(요약·설정·마지막 알림 날짜)
  alarm/MaintNotifier.kt            알림 채널·알림 띄우기·알림 탭 이동
  alarm/MaintCheckWorker.kt         WorkManager 하루 1회 점검
  alarm/MaintScheduler.kt           점검 작업 걸기/풀기
  ui/InsetsPolicy.kt                상태 바·내비게이션 바·키보드 인셋 규칙
app/src/test/java/...               61개 단위 테스트
tools/make_launcher_icon.py         런처 아이콘(adaptive·monochrome·legacy)
tools/qa_webview.py                 내장 페이지 QA (Playwright, 64개 항목)
docs/                               사용안내 · 테스트-결과 · 서명-키 · QA 보고서
```

## 빌드

```sh
./build.sh :app:testReleaseUnitTest   # 단위 테스트
./build.sh :app:lintRelease           # Lint (오류 0건이어야 통과)
./build.sh :app:assembleRelease       # app/build/outputs/apk/release/app-release.apk
python3 tools/qa_webview.py           # 내장 페이지 QA
```

서명은 `keystore.properties`(또는 환경변수 `CARLOG_STORE_FILE`·`KEYSTORE_PASSWORD_CAR_LOG`)로
자동(v2·v3)입니다. 비밀번호를 저장소·명령줄에 남기지 않으려면 환경변수를 쓰세요:

```sh
CARLOG_STORE_FILE=/절대경로/carlog-release.keystore KEYSTORE_PASSWORD_CAR_LOG="$KEYSTORE_PASSWORD_CAR_LOG" \
  ./build.sh :app:assembleRelease
```

자세한 값은 `docs/서명-키.md` 를 보세요.

## 웹앱을 고쳤을 때

1. `car-log/index.html`(과 sw.js·icons)을 고칩니다.
2. 같은 파일을 `app/src/main/assets/www/` 로 다시 복사합니다.
3. `versionCode`/`versionName` 을 올리고 빌드합니다.
4. 페이지의 함수 이름(`window.__carlog`, `window.__carCore.maintStatus`, `renderAll`, `openSettings`,
   `closeSheet`, `#backdrop`)이 바뀌었다면 `core/WebBridgeScript.kt` 도 함께 맞추고
   `WebBridgeScriptTest`·`tools/qa_webview.py` 를 다시 돌립니다.
