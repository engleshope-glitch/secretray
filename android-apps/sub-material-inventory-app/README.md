# 부자재 재고관리 — Android APK

부자재 재고관리 웹앱(`sub-material-inventory/index.html`, v1.0.0)을 그대로 품은 안드로이드 앱.

- **패키지** `com.submaterialinventory.app` · **버전** 1.0.0 (versionCode 1) · minSdk 26 / targetSdk 35
- **APK** `app-release.apk` (설치용) · 산출물 `downloads/sub-material-inventory-v1.0.0-release.apk`
- **구조** WebView + `assets/www` · Compose 미사용 · 페이지 무수정(주입 스크립트 3개)
- **문서** `변경사항-v1.0.0.md` · `사용안내.md` · `docs/테스트-결과.md` · `docs/qa-webview-report.txt`

## 빌드

```sh
./build.sh :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
```

이 환경 기준: JDK 17(`/workspace/.toolchain/jdk-17.0.21.1+2`), Android SDK 35(`/workspace/.toolchain/sdk`),
Gradle 캐시(`/workspace/tmp/gradle-home`).

서명 정보는 **환경변수 우선**이다(비밀번호를 파일에 남기지 않는다):

```sh
SUB_MATERIAL_INVENTORY_STORE_FILE=/workspace/keystores/sub-material-inventory/keystore/sub-material-inventory.jks \
KEYSTORE_PASSWORD_SUB_MATERIAL_INVENTORY="$KEYSTORE_PASSWORD_SUB_MATERIAL_INVENTORY" \
./build.sh :app:assembleRelease
```

`keystore.properties`(storeFile·storePassword·keyAlias·keyPassword)가 있으면 그 값을 쓰고,
둘 다 없으면 서명 없는 릴리스가 만들어진다. 키스토어·비밀번호는 공개 저장소에 올리지 않는다.
- 키스토어: `keystores/sub-material-inventory/keystore/sub-material-inventory.jks` (PKCS12, alias `submaterialinventory`, RSA 4096)
- 인증서 SHA-256: `A2:7B:26:05:57:65:B3:F0:27:8D:F5:62:88:BF:74:9E:5B:DA:D5:89:C4:5C:0A:E3:55:3B:96:EA:9C:0C:1D:1B`
- 금고 항목: `KEYSTORE_PASSWORD_SUB_MATERIAL_INVENTORY`

## 웹앱 갱신

```sh
cp ../sub-material-inventory/index.html app/src/main/assets/www/index.html   # 저장소 루트의 sub-material-inventory/
cp ../sub-material-inventory/sw.js app/src/main/assets/www/sw.js
cp ../sub-material-inventory/manifest.webmanifest ../sub-material-inventory/icon.svg app/src/main/assets/www/
cp ../sub-material-inventory/icons/*.png app/src/main/assets/www/icons/
# app/build.gradle.kts 의 versionCode/versionName 을 올린 뒤 다시 빌드(같은 키로 v2 서명)
```

## 코드 지도

| 경로 | 역할 |
|---|---|
| `app/src/main/java/com/submaterialinventory/app/MainActivity.kt` | WebView·인셋·뒤로가기·JS 다리(조각 저장 `beginSave`/`appendSave`/`endSave`/`cancelSave`)·파일 저장/공유·파일 선택 |
| `.../core/WebBridgeScript.kt` | 페이지에 주입하는 스크립트(내려받기 가로채기 — xlsx·csv·json, 48KB 조각 전송, 뒤로가기 `window.__SUB`, `--safe-b`) |
| `.../core/ChunkedSave.kt` | 조각(base64) 받기·임시 파일 쓰기·64MB 상한·취소/실패 정리 (순수 로직) |
| `.../core/ExportFile.kt` | 파일 이름·base64·MIME·저장 완료 제목 (순수 로직) |
| `.../core/FilePickerMimes.kt` | `accept` 확장자 → 문서 선택기 MIME (xlsx·xls·csv·json) |
| `.../ui/InsetsPolicy.kt` | 상태 바·내비게이션 바·키보드 인셋 규칙 |
| `tools/qa_webview.py` | WebView 환경 QA(41항목 — 조각 CSV/JSON 내보내기·복원·입출고·재고계산·42501/401 구분·BACK_JS) |
| `tools/make_launcher_icon.py` | 런처 아이콘 생성 — 앰버 배경 + 육각 너트·볼트 글리프(저장소에 없는 drawable 을 만든다) |

## 주의

- 앱은 웹앱 파일을 **내장**한다. 웹앱이 바뀌면 APK도 다시 빌드해야 반영된다(오프라인 동작을 위한 선택).
- 키스토어를 잃으면 기존 설치 위에 업데이트할 수 없다. `keystore/` 와 `keystore.properties`(또는 금고의 비밀번호)를 함께 보관한다.
- 런처 아이콘 리소스가 비어 있으면 리소스 링크가 실패한다 — `python3 tools/make_launcher_icon.py` 로 만든다.
