#pragma once

#define IDI_APP 101
/* 201 은 비워 둔다 — v1.0.20 까지 `IDR_INDEX_HTML`(12월 3일자 index.html 사본)이었고,
   v1.0.21 에서 실행 파일에서 뺐다(빈 화면으로 열리던 원인). 번호는 다시 쓰지 않는다. */
#define IDR_WEBVIEW2_LOADER 202
#define IDR_WIDGET_HTML 203       /* v1.0.3 초경량 달력 위젯 화면 */
/* v1.0.20 — 둥근 글꼴(나눔스퀘어라운드, SIL OFL 1.1)을 실행 파일에 넣는다.
   Windows 에 기본 설치된 한글 글꼴에는 둥근 글꼴이 없어서, 사용자 PC 에 글꼴을
   설치하지 않아도 되게 리소스로 들고 다니며 AddFontMemResourceEx 로 등록한다. */
#define IDR_FONT_ROUND_R 211      /* NanumSquareRound Regular */
#define IDR_FONT_ROUND_B 212      /* NanumSquareRound Bold */
/* v1.0.26 — 설정에서 고르는 글씨체(모두 SIL OFL 1.1). v1.0.20 의 둥근 글꼴에 두 벌을 더한다.
   · 213/214 Pretendard Regular/Bold  · 215 배달의민족 주아(Regular 한 벌)
   번호 201·202·203 은 v1.0.21~25 에서 비운 자리라 다시 쓰지 않는다. */
#define IDR_FONT_PRETENDARD_R 213  /* Pretendard Regular */
#define IDR_FONT_PRETENDARD_B 214  /* Pretendard Bold */
/* v1.0.29 — 215 는 비웠다: 배달의민족 주아를 기본 목록에서 뺐기 때문에 실행 파일에 넣지 않는다.
   번호는 다시 쓰지 않는다. 216 부터는 내장 글꼴을 늘릴 때 쓴다. */
