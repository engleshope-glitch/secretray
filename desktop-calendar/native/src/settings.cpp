#include "app.h"

#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <map>
#include <string>

#include "view_core.h"

namespace {

// v1.0.33 — 본문 해석은 settings_core.h 의 순수 함수(stc::ParseIni)가 맡는다(단위 테스트가 같은 규칙).

int IntOf(const std::map<std::string, std::string>& m, const char* key, int fallback) {
    auto it = m.find(key);
    if (it == m.end()) return fallback;
    return std::atoi(it->second.c_str());
}

bool BoolOf(const std::map<std::string, std::string>& m, const char* key, bool fallback) {
    auto it = m.find(key);
    if (it == m.end()) return fallback;
    return it->second == "1" || it->second == "true";
}

}  // namespace

void SettingsResetWindow() {
    RECT work;
    SystemParametersInfoW(SPI_GETWORKAREA, 0, &work, 0);
    int w = Dp(620);
    int h = Dp(820);
    int screenW = work.right - work.left;
    int screenH = work.bottom - work.top;
    if (w > screenW - Dp(20)) w = screenW - Dp(20);
    if (h > screenH - Dp(20)) h = screenH - Dp(20);
    if (w < Dp(360)) w = Dp(360);
    if (h < Dp(440)) h = Dp(440);
    g_app.st.w = w;
    g_app.st.h = h;
    g_app.st.x = work.right - w - Dp(24);
    g_app.st.y = work.top + Dp(24);
}

void SettingsLoad() {
    g_app.settingsPath = JoinPath(g_app.dataDir, L"settings.ini");

    // v1.0.33 — '없음'과 '읽지 못함'을 구분한다.
    //   v1.0.32 는 읽기에 실패하면 빈 표 → 모든 값이 기본값이 되고, 그리고 바로 SettingsSave 가
    //   그 기본값을 되썼다(사용자 설정이 그 자리에서 사라짐). 이제는 보관하고 나서 쓴다.
    std::string iniText;
    const bool existed = FileExists(g_app.settingsPath);
    const bool readOk = ReadAllTextUtf8(g_app.settingsPath, &iniText);
    const std::map<std::string, std::string> m =
        readOk ? stc::ParseIni(iniText) : std::map<std::string, std::string>();
    const bool hasW = m.find("w") != m.end();
    const stc::InitKind init = stc::ClassifyInit(existed, readOk, iniText.size(), hasW);
    g_app.settingsDamaged = (init == stc::kInitDamaged);
    g_app.settingsBadKept = false;
    if (init == stc::kInitFirstRun) {
        LogLine(L"설정 파일이 없습니다 — 기본값으로 시작합니다: %s", g_app.settingsPath.c_str());
    } else if (init == stc::kInitDamaged) {
        LogLine(L"설정 파일을 읽지 못했습니다(잠김 · 0바이트 · 잘림) — 기본값으로 시작하고, "
                L"덮여쓰기 전에 원본을 settings.ini.bad 로 보관합니다: %s (%d 바이트)",
                g_app.settingsPath.c_str(), static_cast<int>(iniText.size()));
    } else {
        LogLine(L"설정 파일: %s (%d 바이트 · 키 %d개)", g_app.settingsPath.c_str(),
                static_cast<int>(iniText.size()), static_cast<int>(m.size()));
    }
    Settings defaults;
    Settings& s = g_app.st;
    s.x = IntOf(m, "x", defaults.x);
    s.y = IntOf(m, "y", defaults.y);
    s.w = IntOf(m, "w", defaults.w);
    s.h = IntOf(m, "h", defaults.h);
    s.mode = IntOf(m, "mode", defaults.mode);
    s.opacity = IntOf(m, "opacity", defaults.opacity);
    s.fontScale = IntOf(m, "fontScale", defaults.fontScale);
    // v1.0.26 — 글씨체. 이 키가 없는 예전 설정은 0(나눔스퀘어라운드) — 화면이 그대로다.
    //   v1.0.29 — **해석은 여기서 하지 않는다**. 사용자 추가·PC 설치 폰트는 글꼴 목록을 읽은 뒤에야
    //     가릴 수 있어서, 값을 그대로 두었다가 main 이 UiFaceResolveSetting 으로 정한다.
    //     예전 번호(2 = 주아)만 여기서 알아본다 — 기본으로 돌린다(font_core.h NormalizeFace).
    s.fontFace = IntOf(m, "fontFace", defaults.fontFace);
    s.faceKey.clear();
    {
        auto fk = m.find("fontFaceKey");
        if (fk != m.end() && !fk->second.empty()) s.faceKey = Utf8ToWide(fk->second);
    }
    s.theme = IntOf(m, "theme", defaults.theme);
    s.textColor = IntOf(m, "textColor", defaults.textColor);
    s.startup = BoolOf(m, "startup", defaults.startup);
    s.showHoliday = BoolOf(m, "showHoliday", defaults.showHoliday);
    s.showTerms = BoolOf(m, "showTerms", defaults.showTerms);
    s.showWeek = BoolOf(m, "showWeek", defaults.showWeek);
    s.trayHintShown = BoolOf(m, "trayHintShown", defaults.trayHintShown);
    s.clickThrough = BoolOf(m, "clickThrough", defaults.clickThrough);
    {
        auto ef = m.find("eventFilter");
        s.eventFilter = (ef != m.end() && !ef->second.empty()) ? ef->second : defaults.eventFilter;
    }
    // v1.0.42 — 메모 표시(기본 켜짐) · 메모 위치(tab/right/left/bottom)
    s.showMemo = BoolOf(m, "showMemo", defaults.showMemo);
    {
        auto mp = m.find("memoPosition");
        s.memoPosition = (mp != m.end() && !mp->second.empty()) ? mp->second : defaults.memoPosition;
        const int pos = vc::MemoPositionFromKey(s.memoPosition, vc::MemoPosTab);
        s.memoPosition = vc::MemoPositionKey(pos);
    }
    s.configVersion = IntOf(m, "configVersion", 0);
    s.migrated105 = BoolOf(m, "migrated105", false);
    s.syncHintShown = BoolOf(m, "syncHintShown", false);
    auto email = m.find("syncEmail");
    if (email != m.end()) s.syncEmail = email->second;
    // v1.0.17 — 마지막 동기화 시각(로컬). 다시 켜도 설정 창에 바로 보인다.
    auto lastSync = m.find("lastSyncLocal");
    if (lastSync != m.end()) s.lastSyncLocal = lastSync->second;

    /* v1.0.5 의 일회성 복구는 그대로 둔다(이미 복구한 설정은 건드리지 않는다). */
    if (stc::NeedsVisibleReset(s.migrated105, s.configVersion, !m.empty())) {
        LogLine(L"v1.0.5 설정 복구: mode=%d opacity=%d → 일반 창·불투명·100%%", s.mode, s.opacity);
        s.mode = MODE_NORMAL;
        s.opacity = 100;
        s.clickThrough = false;
        s.migrated105 = true;
    }
    if (s.configVersion < DC_CONFIG_VERSION) s.configVersion = DC_CONFIG_VERSION;

    if (s.opacity < 0 || s.opacity > 100) s.opacity = defaults.opacity;
    if (s.fontScale < 80 || s.fontScale > 160) s.fontScale = 100;
    if (s.mode < 0 || s.mode > 2) s.mode = MODE_NORMAL;
    if (s.theme < 0 || s.theme > 2) s.theme = 0;
    if (!vc::IsTextColorMode(s.textColor)) s.textColor = vc::TextColorAuto();

    // v1.0.13: 마우스 클릭 통과는 '바탕화면 고정'에서만 동작한다.
    //   v1.0.12 실기기 로그가 `mode=1 opacity=0 click=1` 이었다 — 항상 위/일반 창인데도
    //   예전 설정의 click=1 이 그대로 살아 창을 눌러도 전부 뒤로 통과했다.
    //   v1.0.14: 로그에 배치 **이름**을 같이 남긴다. 번호(mode=2)만 보고 '오판'으로 오해하지 않도록.
    if (!vc::ClickThroughAllowed(s.mode) && s.clickThrough) {
        LogLine(L"설정 정리: 클릭 통과는 '바탕화면 고정'에서만 쓸 수 있습니다 — 껐습니다(mode=%d %s)",
                s.mode, ModeLabel(s.mode));
        s.clickThrough = false;
    }

    // v1.0.33 — 창 사각형은 `stc::PlanGeometry` 가 정한다(규칙은 settings_core.h — 단위 테스트).
    //   v1.0.18~32 는 저장된 사각형을 지금 화면 안으로 맞추고 **그 값을 그대로 저장**했다.
    //   부팅 직후에는 화면이 아직 최종 해상도가 아닐 수 있어(임시 1024×768 등), 큰 창이
    //   작은 화면에 맞춰 줄어든 채로 저장되는 일이 있었다 — 제보된 '크기가 초기화되는' 증상.
    {
        const vc::WinRect saved = vc::WinRectOf(s.x, s.y, s.x + s.w, s.y + s.h);
        const vc::WinRect bounds =
            vc::WinRectOf(GetSystemMetrics(SM_XVIRTUALSCREEN), GetSystemMetrics(SM_YVIRTUALSCREEN),
                          GetSystemMetrics(SM_XVIRTUALSCREEN) + GetSystemMetrics(SM_CXVIRTUALSCREEN),
                          GetSystemMetrics(SM_YVIRTUALSCREEN) + GetSystemMetrics(SM_CYVIRTUALSCREEN));
        const stc::GeometryPlan plan =
            stc::PlanGeometry(saved, bounds, Dp(380), Dp(520), g_app.launchedAtBoot);
        switch (plan.kind) {
            case stc::kGeometryReset:
                LogLine(L"저장된 창 사각형이 없습니다/쓸 수 없습니다(%dx%d) — 기본 자리로 시작합니다",
                        s.w, s.h);
                SettingsResetWindow();
                break;
            case stc::kGeometrySaved:
                if (plan.guarded) {
                    LogLine(L"화면 영역을 아직 믿을 수 없습니다(%dx%d @%d,%d) — 저장된 창 사각형 "
                            L"%dx%d @%d,%d 를 그대로 두고 지금 창만 맞춥니다(저장은 미룸)",
                            bounds.w(), bounds.h(), bounds.l, bounds.t, saved.w(), saved.h(), saved.l,
                            saved.t);
                }
                s.x = plan.live.l;
                s.y = plan.live.t;
                s.w = plan.live.w();
                s.h = plan.live.h();
                break;
            case stc::kGeometryTemporary:
                LogLine(L"부팅 직후 화면(%dx%d @%d,%d)이 저장된 창(%dx%d @%d,%d)보다 작습니다 — "
                        L"지금은 %dx%d @%d,%d 로 보여 주고, **저장값은 지킵니다**(해상도가 제자리를 "
                        L"찾으면 그대로 되돌립니다)",
                        bounds.w(), bounds.h(), bounds.l, bounds.t, saved.w(), saved.h(), saved.l,
                        saved.t, plan.live.w(), plan.live.h(), plan.live.l, plan.live.t);
                s.x = plan.live.l;
                s.y = plan.live.t;
                s.w = plan.live.w();
                s.h = plan.live.h();
                break;
            case stc::kGeometryFit:
            default:
                LogLine(L"창 사각형을 화면 안으로 맞췄습니다: %dx%d @%d,%d → %dx%d @%d,%d",
                        saved.w(), saved.h(), saved.l, saved.t, plan.live.w(), plan.live.h(),
                        plan.live.l, plan.live.t);
                s.x = plan.live.l;
                s.y = plan.live.t;
                s.w = plan.live.w();
                s.h = plan.live.h();
                break;
        }
        if (plan.kind == stc::kGeometryReset) {
            // 기본 자리로 정했으면 그 값이 곳 저장 사각형이다.
            g_app.savedGeometry =
                vc::WinRectOf(s.x, s.y, s.x + s.w, s.y + s.h);
        } else {
            g_app.savedGeometry = plan.keep.empty() ? plan.live : plan.keep;
        }
        g_app.geomGuarded = plan.guarded;
        g_app.geomRefitPending = plan.refitLater;
    }

    // v1.0.16 — 할 일 패널. 처음 이 버전을 켰을 때(설정에 키가 없을 때)는
    //   창이 넓으면(760px 이상) 함께 보여 주고, 좁으면 예전과 똑같이 둔다.
    {
        auto tp = m.find("todoPanel");
        if (tp != m.end()) {
            s.todoPanel = (tp->second == "1" || tp->second == "true");
        } else {
            s.todoPanel = (s.w >= Dp(760));
        }
    }

    // v1.0.20 — 세 패널의 자리와 경계 너비.
    //   예전 설정(todoPanel 만 있음)은 **v1.0.19 화면 그대로** 옮긴다:
    //     할 일 켜짐 → 달력 가운데 · 할 일 오른쪽 · 일정 목록 아래
    //     할 일 꺼짐 → 달력 가운데 · 할 일 숨김 · 일정 목록 아래
    {
        const bool hasZones = m.find("panelCal") != m.end();
        vc::PanelLayout L;
        if (hasZones) {
            L.zone[vc::kPanelCalendar] = IntOf(m, "panelCal", vc::ZoneCenter);
            L.zone[vc::kPanelTodo] = IntOf(m, "panelTodoZone", s.todoPanel ? vc::ZoneRight : vc::ZoneHidden);
            L.zone[vc::kPanelList] = IntOf(m, "panelList", vc::ZoneBottom);
        } else {
            L.zone[vc::kPanelCalendar] = vc::ZoneCenter;
            L.zone[vc::kPanelTodo] = s.todoPanel ? vc::ZoneRight : vc::ZoneHidden;
            L.zone[vc::kPanelList] = vc::ZoneBottom;
        }
        // v1.0.42 — 메모 자리: 표시 중이고 위치가 탭이 아니면 그 칸을 쓴다(탭이면 별도 칸 없음).
        const int mpos = vc::MemoPositionFromKey(s.memoPosition, vc::MemoPosTab);
        L.zone[vc::kPanelMemo] = (s.showMemo && mpos != vc::MemoPosTab) ? vc::MemoPositionZone(mpos)
                                                                        : vc::ZoneHidden;
        L.splitL = IntOf(m, "splitL", 0);
        L.splitR = IntOf(m, "splitR", 0);
        L.splitB = IntOf(m, "splitB", 0);
        if (L.splitL < 0 || L.splitL > 2000) L.splitL = 0;
        if (L.splitR < 0 || L.splitR > 2000) L.splitR = 0;
        if (L.splitB < 0 || L.splitB > 2000) L.splitB = 0;
        L = vc::NormalizeLayout(L);
        // 할 일 패널을 껐으면 자리는 숨김으로 둔다(☑ 와 같은 뜻) — 켜면 저장된 자리로 돌아온다.
        if (!s.todoPanel) L.zone[vc::kPanelTodo] = vc::ZoneHidden;
        for (int i = 0; i < vc::kPanelCount; i++) s.panelZone[i] = L.zone[i];
        s.splitL = L.splitL;
        s.splitR = L.splitR;
        s.splitB = L.splitB;
        s.todoPanel = (L.zone[vc::kPanelTodo] != vc::ZoneHidden);
    }

    LogLine(L"설정 읽음: %dx%d @%d,%d mode=%d(%s) opacity=%d font=%d face=%s(%d) theme=%d text=%d click=%d todo=%d memo=%d(%s) sync=%s",
            s.w, s.h, s.x, s.y, s.mode, ModeLabel(s.mode), s.opacity, s.fontScale,
            s.faceKey.empty() ? L"(키 없음)" : s.faceKey.c_str(), s.fontFace, s.theme,
            s.textColor, s.clickThrough ? 1 : 0, s.todoPanel ? 1 : 0,
            s.showMemo ? 1 : 0, Utf8ToWide(s.memoPosition).c_str(),
            s.syncEmail.empty() ? L"없음" : Utf8ToWide(s.syncEmail).c_str());
    if (fc::FaceIsRetiredJua(s.fontFace) && s.faceKey.empty()) {
        LogLine(L"설정의 글씨체가 예전 '주아'(fontFace=2)입니다 — 기본(나눔스퀘어라운드)으로 바꿉니다");
    }
    LogLine(L"화면 배치: 달력=%s · 할 일=%s · 일정 목록=%s · 메모=%s (경계 %d/%d/%d)", vc::ZoneLabel(s.panelZone[0]),
            vc::ZoneLabel(s.panelZone[1]), vc::ZoneLabel(s.panelZone[2]),
            vc::ZoneLabel(s.panelZone[3]), s.splitL, s.splitR, s.splitB);
}

void SettingsSave() {
    const Settings& s = g_app.st;
    std::string text;
    char buf[256];
    auto put = [&](const char* key, int value) {
        snprintf(buf, sizeof(buf), "%s=%d\n", key, value);
        text += buf;
    };
    // v1.0.33 — 창 사각형. 부팅 직후 화면이 미구성일 때(가드)는 **저장된 사각형**을 지킨다.
    const vc::WinRect geo = SettingsGeometryToStore();
    put("x", geo.l);
    put("y", geo.t);
    put("w", geo.w());
    put("h", geo.h());
    put("mode", s.mode);
    put("opacity", s.opacity);
    put("fontScale", s.fontScale);
    put("fontFace", s.fontFace);   // v1.0.26 — 글씨체(0 기본 나눔스퀘어라운드)
    // v1.0.29 — 사용자 추가·PC 설치 폰트까지 담는 키. 번호(위)는 예전 판 호환용으로 함께 적는다.
    {
        const std::wstring key = UiFaceKeyOf(s.fontFace);
        text += "fontFaceKey=" + WideToUtf8(key) + "\n";
    }
    put("theme", s.theme);
    put("textColor", s.textColor);
    put("startup", s.startup ? 1 : 0);
    put("showHoliday", s.showHoliday ? 1 : 0);
    put("showTerms", s.showTerms ? 1 : 0);
    put("showWeek", s.showWeek ? 1 : 0);
    put("trayHintShown", s.trayHintShown ? 1 : 0);
    put("clickThrough", s.clickThrough ? 1 : 0);
    text += "eventFilter=" + (s.eventFilter.empty() ? std::string("all") : s.eventFilter) + "\n";
    put("todoPanel", s.todoPanel ? 1 : 0);
    // v1.0.42 — 메모 표시(ON/OFF) · 메모 위치(탭/오른쪽/왼쪽/아래)
    put("showMemo", s.showMemo ? 1 : 0);
    text += "memoPosition=" + s.memoPosition + "\n";
    // v1.0.20 — 세 패널의 자리(달력 · 할 일 · 일정 목록)와 경계 너비(96dpi 기준 px)
    put("panelCal", s.panelZone[vc::kPanelCalendar]);
    put("panelTodoZone", s.panelZone[vc::kPanelTodo]);
    put("panelList", s.panelZone[vc::kPanelList]);
    put("panelMemo", s.panelZone[vc::kPanelMemo]);
    put("splitL", s.splitL);
    put("splitR", s.splitR);
    put("splitB", s.splitB);
    put("configVersion", s.configVersion);
    put("migrated105", s.migrated105 ? 1 : 0);
    put("syncHintShown", s.syncHintShown ? 1 : 0);
    text += "syncEmail=" + s.syncEmail + "\n";
    text += "lastSyncLocal=" + s.lastSyncLocal + "\n";

    EnsureDir(g_app.dataDir);
    // 읽지 못한 설정 파일은 **지우기 전에** 원본을 남긴다(한 번만).
    if (g_app.settingsDamaged && !g_app.settingsBadKept) {
        const std::wstring bad = g_app.settingsPath + L".bad";
        if (MoveFileExW(g_app.settingsPath.c_str(), bad.c_str(), MOVEFILE_REPLACE_EXISTING)) {
            LogLine(L"읽지 못한 설정 파일을 보관했습니다: %s", bad.c_str());
        } else if (FileExists(g_app.settingsPath)) {
            LogLine(L"읽지 못한 설정 파일을 보관하지 못했습니다(오류 %lu): %s",
                    static_cast<unsigned long>(GetLastError()), g_app.settingsPath.c_str());
        }
        g_app.settingsBadKept = true;
    }
    // v1.0.33 — **원자적 저장** (임시 파일에 쓰고 MoveFileEx 로 바꿔치기).
    //   v1.0.32 는 settings.ini 를 바로 열어 썼다 — 쓰는 중에 전원이 끊기면 잘린 파일이 남고,
    //   다음 시작에서 그 파일을 기본값으로 덮었다. util.cpp 의 WriteAllTextUtf8 이 그 경로다.
    if (!WriteAllTextUtf8(g_app.settingsPath, text)) {
        LogLine(L"설정 저장 실패: %s", g_app.settingsPath.c_str());
        return;
    }
    g_app.settingsDamaged = false;
}

// ── v1.0.33 — 창 사각형 저장 규칙 ───────────────────────
//   `geomGuarded` 인 동안은 사용자가 마지막으로 정한 사각형(savedGeometry)을 지킨다.
//   부팅 직후 화면이 아직 최종이 아니어서 창을 잠시 줄여 보여 준 경우, 그 줄어든 값이
//   설정에 박히면 사용자의 크기가 영영 사라지기 때문이다.
vc::WinRect SettingsGeometryToStore() {
    const vc::WinRect live =
        vc::WinRectOf(g_app.st.x, g_app.st.y, g_app.st.x + g_app.st.w, g_app.st.y + g_app.st.h);
    return stc::SaveGeometry(g_app.geomGuarded, g_app.savedGeometry, live);
}

void SettingsAdoptLiveGeometry() {
    g_app.savedGeometry =
        vc::WinRectOf(g_app.st.x, g_app.st.y, g_app.st.x + g_app.st.w, g_app.st.y + g_app.st.h);
    if (g_app.geomGuarded) {
        LogLine(L"사용자가 창을 직접 옮기거나 크기를 바꿔 저장 사각형으로 삼습니다: %dx%d @%d,%d",
                g_app.st.w, g_app.st.h, g_app.st.x, g_app.st.y);
    }
    g_app.geomGuarded = false;
    g_app.geomRefitPending = false;
}

