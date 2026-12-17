// 웹 폴더를 준비한다 — v1.0.21 부터는 **아무 파일도 꺼내지 않는다**.
//   v1.0.20 까지는 실행 파일에 박아 둔 12월 3일자 `index.html` 사본을 `data/web` 에 풀어
//   `Edge로 열기` 로 넘겼는데, 그 사본이 낡아 실기기에서 빈 화면이 떴다(2026-12-08 보고).
//   이제 `웹 일정수첩 열기` 는 살아 있는 주소(https://engleshope-glitch.github.io/secretray/)를
//   열고, 사본은 실행 파일 리소스에서 뺐다(약 0.48MB 감소).
#include "app.h"

#include "resource.h"

bool WebPrepareAssets() {
    g_app.webDir = JoinPath(g_app.dataDir, L"web");
    if (!EnsureDir(g_app.webDir)) {
        LogLine(L"웹 폴더를 만들지 못했습니다: %s", g_app.webDir.c_str());
        return false;
    }
    // 예전 버전이 풀어 둔 낡은 사본을 지운다 — 남아 있으면 사용자가 그것을 열어 또 빈 화면을 본다.
    const std::wstring stale = JoinPath(g_app.webDir, L"index.html");
    if (FileExists(stale)) {
        if (DeleteFileW(stale.c_str())) {
            LogLine(L"예전 버전의 낡은 전체 화면 사본을 지웠습니다: %s", stale.c_str());
        } else {
            LogLine(L"낡은 전체 화면 사본을 지우지 못했습니다: %s", stale.c_str());
        }
    }
    return true;
}
