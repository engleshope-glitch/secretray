# 단모음 키보드 (Danmoum Keyboard)

삼성/구글 **단모음(Danmoum) 자판**을 기반으로 **오타 방지**와 **클립보드 특화** 기능을 더한 Android 커스텀 키보드(입력기) 앱입니다.
설치한 뒤 두 단계(키보드 활성화 → 기본 키보드 선택)만 거치면 어디서든 사용할 수 있습니다.

- 패키지: `com.customkeyboard.danmoum`
- 버전: `v1.0.5` (versionCode 6)
- minSdk 26 / targetSdk 35 / compileSdk 35
- 언어: Kotlin (안드로이드 프레임워크 View + 순수 Kotlin 오토마타)
- 소스 저장소: `engleshope-glitch/secretray` 의 `android-apps/danmoum-keyboard-app/` (별도 비공개 저장소 생성 권한이 없어 기존 앱 소스와 같은 위치에 올렸습니다)

## 주요 기능

### ① 단모음 한글 배열 + 오타 방지
- **단모음 배열(삼성 기본 키보드와 동일)**: 1줄 `ㅂㅈㄷㄱㅅ ㅗㅐㅔ`, 2줄 `ㅁㄴㅇㄹㅎ ㅓㅏㅣ`, 3줄 `(빈칸) ㅋㅌㅊㅍ ㅜㅡ ⌫`, 하단 줄 `!#1 · 한/영 · , · 스페이스 · . · ↵`. (시프트 키 방식일 때만 3줄 빈칸 자리에 `⇧`)
- 정확한 한글 오토마타: 초성·중성·종성 조합, 겹받침(ㄳㄵㄶㄺㄻㄼㄽㄾㄿㅀㅄ), 도깨비불, 자소 단위 백스페이스, 겹모음(ㅘㅙㅚㅝㅞㅟㅢ).
- 쌍자음(ㄲㄸㅃㅆㅉ)·겹모음(ㅑㅕㅛㅠㅒㅖ) 입력 방식 3가지 선택:
  - **두 번 탭**(기본, 삼성 단모음 방식) — 같은 키를 연타 인식 간격 안에 두 번 탭. 받침 자리의 `ㅅ+ㅅ`은 받침 `ㅆ`(`겠`·`있`·`었`·`갔`), `ㄱ+ㄱ`은 받침 `ㄲ`(`밖`·`닦`)으로 조합되고, 뒤에 모음이 오면 도깨비불로 넘어갑니다(`게써`, `하꾜`). 겹받침 뒤에서 그 둘째 자음을 연타하면 겹받침을 나눠 다음 글자를 쌍자음으로 시작합니다(`될`+ㄱ+ㄱ+ㅏ=`될까`, `할`+ㅂ+ㅂ+ㅜ=`할뿐`, `안`+ㅈ+ㅈ+ㅏ=`안짜`). 삼성 단모음처럼 `학교`가 `하꾜`, `읽고`가 `일꼬`가 되는 오타는 남습니다(기본 320ms, 150~500ms 조절).
  - **길게 누르기** — 키를 길게 눌러 입력. 받침과 다음 자음을 합치지 않아 `학교→하꾜`·`될까→됡가` 오타가 없습니다. (이 방식에서 ㄱㄷㅂㅅㅈ·ㅏㅓㅗㅜㅐㅔ 12개 키는 길게 누르기가 쌍자음·겹모음이고, 나머지 키는 기호)
  - **시프트 키** — ⇧ 키 뒤에 자음·모음을 누르면 쌍자음·겹모음. 역시 `하꾜`·`됡가` 오타가 없습니다.
- **오타 방지**: 키 간격·좌우 여백·키 높이·글자 크기 자유 조절, 터치 근접 보정(여백을 눌러도 가장 가까운 키 중심의 키로 인식), 키 팝업 미리보기, 누른 채 다른 키로 밀어 교정, 스페이스바 좌우 스와이프 커서 이동, 백스페이스 길게 누르기(연속 삭제/단어 삭제).
- 한/영 전환, 숫자·기호 레이어(`!#1`, 삼성 기본 키보드 특수문자 1/2·2/2페이지와 같은 배열 — 1페이지에 `?` `!` `₩` `,` 등, `1/2`·`2/2` 키로 페이지 전환), 이모지 패널.
- **꾹 누르기(롱프레스) 기호**(v1.0.5): 한글 단모음 1~3줄 자모 키와 영문 QWERTY 1~3줄 글자 키, `,`(→`!`)·`.`(→`?`)에 기호를 매핑해 키 오른쪽 위에 작게 표시합니다. 두 번 탭(기본)·시프트 모드에서 키를 꾹 누르면 햅틱과 함께 기호가 입력되며, 합성 중인 한글은 먼저 확정됩니다. 백스페이스(연속/단어 삭제)·스페이스(띄어쓰기·커서 스와이프)의 길게 누르기 동작은 그대로입니다.
- **스페이스 좌우 스와이프 커서 이동**: `InputConnection.getExtractedText` + `setSelection`으로 텍스트 안에서만 커서를 옮겨(방향키 이벤트를 보내지 않아 WebView 등에서 포커스가 빠지거나 키보드가 내려가지 않음). 합성 중 글자는 먼저 확정하고, 맨 앞/끝에서는 멈춥니다. 하단 내비게이션 바 인셋만큼 여백을 둬 제스처 영역과 겹치지 않습니다.

### ② 클립보드 특화 상단 툴바
- 상단 툴바: **📋 클립보드 · 😊 이모지 · 123(숫자열 토글) · ⌨(숨기기) · ⚙ 설정**
- **클립보드 1탭**: 최근 복사한 항목(최대 50건, `ClipboardManager.OnPrimaryClipChangedListener` + SharedPreferences 영구 저장)과 **자주 쓰는 문구 고정(핀)** 탭이 열리고, 항목을 한 번 누르면 바로 입력됩니다.
- 최근 항목의 ☆를 누르면 고정 문구로 저장, ✕로 삭제. 고정 문구 추가·수정은 설정 화면에서 할 수 있습니다.

### ③ 자유 커스텀 설정 화면
- 설치 직후 **[1. 키보드 활성화] → [2. 기본 키보드로 선택]** 안내 카드(상태 표시).
- 키보드 높이(50~150%, 아주작게 55%·작게 75%·보통 100%·크게 125% 프리셋), 키 간격(0~10dp), 모서리 둥글기(2~24dp), 글자 크기(12~30sp), 좌우 여백(0~16dp). 높이를 100% 아래로 낮추면 키 줄 높이·행 간격·상하 패딩·상단 툴바 여백만 줄고 **글자 크기는 줄이지 않습니다**(v1.0.5).
- 상단 숫자열 고정, 키 팝업, 터치 근접 보정, 스페이스 커서 이동, 클립보드 자동 기록, 진동 ON/OFF·세기(약/중/강).
- 테마 6종: 라이트, 다크, 소프트 인디고, 딥 그린, 웜 샌드, 미드나잇.
- 단모음 쌍자음 입력 방식(시프트/길게 누르기/두 번 탭) + 연타 인식 간격, 백스페이스 길게 누르기 방식.
- 고정 문구 관리(추가·수정·삭제), 클립보드 기록 개수 확인·전체 삭제.

## 설치 방법
1. `danmoum-keyboard-v1.0.5-release.apk`를 기기에 설치합니다.
2. 앱을 열고 **1. 키보드 활성화** → 설정 목록에서 '단모음 키보드'를 켭니다.
3. 앱으로 돌아와 **2. 기본 키보드로 선택** → '단모음 키보드'를 고릅니다.

## 빌드 방법
로컬 빌드 툴체인(JDK 17, Android SDK 35, Gradle 8.9 캐시)으로 빌드합니다. `build.sh`가 환경을 잡아 줍니다.

```sh
# 단위 테스트 + 린트
./build.sh :app:testReleaseUnitTest :app:lintRelease

# 서명 릴리스 APK (키스토어 비밀번호는 환경변수로만 주입 — 파일·저장소에 남기지 않음)
DANMOUM_KEYSTORE_FILE=/workspace/keystores/danmoum-keyboard/keystore/danmoum-keyboard.jks \
DANMOUM_KEY_ALIAS=danmoum \
KEYSTORE_PASSWORD_DANMOUM_KEYBOARD="$KEYSTORE_PASSWORD_DANMOUM_KEYBOARD" \
./build.sh :app:assembleRelease
```

- 금고 항목: `KEYSTORE_PASSWORD_DANMOUM_KEYBOARD`
- 키스토어: `keystores/danmoum-keyboard/keystore/danmoum-keyboard.jks` (PKCS12, alias `danmoum`, RSA 4096)
- 인증서 SHA-256: `50:D2:2D:DD:EB:C5:9F:5E:90:20:A5:6E:9B:41:CF:00:BE:0F:CC:56:84:6E:83:7F:31:19:77:E4:FF:2D:60:48`
- 서명: v2·v3 (v1 미사용)

## 프로젝트 구조
```
app/src/main/java/com/customkeyboard/danmoum/
  core/     Hangul.kt · HangulAutomaton.kt · WordDelete.kt · ClipboardStore.kt
            KeyboardSettings.kt · KeyLayouts.kt · KeyboardGeometry.kt  (순수 Kotlin, JVM 테스트 대상)
  data/     Prefs.kt · ClipboardRepository.kt           (SharedPreferences 저장)
  ime/      DanmoumImeService.kt · KeyboardView.kt · KeyboardRootView.kt
            ClipboardPanelView.kt · EmojiPanelView.kt · KeyboardTheme.kt
  MainActivity.kt                                       (설정 화면)
app/src/test/java/com/customkeyboard/danmoum/           (단위·Robolectric 테스트 170개)
docs/        사용안내.md · 테스트-결과.md · 테스트-결과-v1.0.1.md · 테스트-결과-v1.0.2.md · 테스트-결과-v1.0.3.md · 테스트-결과-v1.0.4.md · 테스트-결과-v1.0.5.md
```
