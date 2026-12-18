# 원판재고 관리 — Android APK

복합판넬 원판 재고 관리 웹앱(`panel-inventory/index.html`, v1.0.8)을 그대로 품은 안드로이드 앱.

- **패키지** `com.panelinventory.app` · **버전** 1.1.5 (versionCode 8) · minSdk 26 / targetSdk 35
- **APK** `app-release.apk` (설치용)
- **구조** WebView + `assets/www` · Compose 미사용 · 페이지 무수정(주입 스크립트 3개)
- **문서** `변경사항-v1.1.5.md` · `변경사항-v1.1.4.md` · `변경사항-v1.1.3.md` · `변경사항-v1.1.2.md` · `변경사항-v1.1.1.md` · `변경사항-v1.1.0.md` · `변경사항-v1.0.1.md` · `변경사항-v1.0.0.md` · `사용안내.md` · `docs/테스트-결과.md` · `docs/qa-webview-report.txt`

## 빌드

```sh
./build.sh :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
```

이 환경 기준: JDK 17(`/workspace/.toolchain/jdk-17.0.21.1+2`), Android SDK 35(`/workspace/.toolchain/sdk`),
Gradle 캐시(`/workspace/tmp/gradle-home`).

서명 정보는 **환경변수 우선**이다(비밀번호를 파일에 남기지 않는다):

```sh
PANEL_INVENTORY_STORE_FILE=/workspace/keystores/panel-inventory/keystore/panel-inventory.jks \
KEYSTORE_PASSWORD_PANEL_INVENTORY="$KEYSTORE_PASSWORD_PANEL_INVENTORY" \
./build.sh :app:assembleRelease
```

`keystore.properties`(storeFile·storePassword·keyAlias·keyPassword)가 있으면 그 값을 쓰고,
둘 다 없으면 서명 없는 릴리스가 만들어진다. 키스토어·비밀번호는 공개 저장소에 올리지 않는다.

## 웹앱 갱신

```sh
cp ../panel-inventory/index.html app/src/main/assets/www/index.html   # 저장소 루트의 panel-inventory/
cp ../panel-inventory/sw.js app/src/main/assets/www/sw.js
# app/build.gradle.kts 의 versionCode/versionName 을 올린 뒤 다시 빌드(같은 키로 v2 서명)
```

## 코드 지도

| 경로 | 역할 |
|---|---|
| `app/src/main/java/com/panelinventory/app/MainActivity.kt` | WebView·인셋·뒤로가기·JS 다리(조각 저장 `beginSave`/`appendSave`/`endSave`/`cancelSave`)·파일 저장/공유·파일 선택 |
| `.../core/WebBridgeScript.kt` | 페이지에 주입하는 스크립트(내려받기 가로채기 — xlsx·csv·json, 48KB 조각 전송, 뒤로가기, `--safe-b`) |
| `.../core/ChunkedSave.kt` | 조각(base64) 받기·임시 파일 쓰기·64MB 상한·취소/실패 정리 (순수 로직) |
| `.../core/ExportFile.kt` | 파일 이름·base64·MIME·저장 완료 제목 (순수 로직) |
| `.../core/FilePickerMimes.kt` | `accept` 확장자 → 문서 선택기 MIME (xlsx·xls·csv·json) |
| `.../ui/InsetsPolicy.kt` | 상태 바·내비게이션 바·키보드 인셋 규칙 |
| `tools/qa_webview.py` | WebView 환경 QA(98항목 — 조각 백업·복원·엑셀/CSV·검색·입력검증·42501/401 구분) |
| `tools/make_launcher_icon.py` | 런처 아이콘 생성 — 청록 배경 + 넓고 얇은 알루미늄 복합판넬 판재 3장 글리프(저장소에 없는 drawable 을 만든다) |

## 주의

- 앱은 웹앱 파일을 **내장**한다. 웹앱이 바뀌면 APK도 다시 빌드해야 반영된다(오프라인 동작을 위한 선택).
- 키스토어를 잃으면 기존 설치 위에 업데이트할 수 없다. `keystore/` 와 `keystore.properties`(또는 금고의 비밀번호)를 함께 보관한다.
- 런처 아이콘 리소스가 비어 있으면 리소스 링크가 실패한다 — `python3 tools/make_launcher_icon.py` 로 만든다.
