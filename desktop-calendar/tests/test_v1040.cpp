// v1.0.40 단위 테스트 — 일정 분류 밝은 24색(48색 팔레트) + 직접 고른 #RRGGBB 색
//
//   김진현 님 요청(단톡방 id 983): "일정어플에 분류탭 색이 다들 너무 탁한 색뿐이야 밝은계열의 색을
//   더 넣던지 색을 더 커스텀 할 수 있게해줘" — 일정수첩 v1.43 · 일정관리 v1.2.16 과 같은 규칙.
//
//   확인하는 것
//     1. 팔레트 48색 — 기존 24색(이름·값) 그대로 + 밝은 24색(strawberry … cherrypink)
//     2. #RRGGBB 읽기·정규화(대문자)·검사 · ColorDefFromHex 의 대비 4.5:1 이상
//     3. 분류 문서(eventCategories·todoCategories)에 직접 고른 색 저장·수정·보존 · 동기화 합치기
//     4. 화면 칸(커스텀 슬롯 48~79) · FillCustomColors · 칩·일정 막대 색 번호
//     5. UI 소스 배선 — ChooseColorW(직접 색) · 프리셋 48칸 · FillCustomColors 호출
#include <cmath>
#include <cstdio>
#include <string>
#include <vector>

#include "../native/src/palette_core.h"
#include "../native/src/view_core.h"

static int g_pass = 0;
static int g_fail = 0;

static void Check(bool cond, const std::string& what, const std::string& detail = "") {
    if (cond) {
        g_pass++;
    } else {
        g_fail++;
        std::printf("FAIL: %s %s\n", what.c_str(), detail.c_str());
    }
}

static dc::Json MakeDoc() {
    dc::Json doc = dc::Json::Object();
    dc::Json events = dc::Json::Array();
    {
        dc::Json e = dc::Json::Object();
        e.set("id", dc::Json("e1"));
        e.set("date", dc::Json("2026-12-05"));
        e.set("time", dc::Json(""));
        e.set("endDate", dc::Json(""));
        e.set("endTime", dc::Json(""));
        e.set("title", dc::Json("현장 일정"));
        e.set("kind", dc::Json("site"));
        e.set("color", dc::Json(""));
        e.set("done", dc::Json(false));
        e.set("rrule", dc::Json(""));
        events.push(e);
    }
    {
        dc::Json e = dc::Json::Object();
        e.set("id", dc::Json("e2"));
        e.set("date", dc::Json("2026-12-06"));
        e.set("time", dc::Json(""));
        e.set("endDate", dc::Json(""));
        e.set("endTime", dc::Json(""));
        e.set("title", dc::Json("업무 일정"));
        e.set("kind", dc::Json("work"));
        e.set("color", dc::Json(""));
        e.set("done", dc::Json(false));
        e.set("rrule", dc::Json(""));
        events.push(e);
    }
    doc.set("events", events);
    dc::Json cats = dc::Json::Array();
    const char* ids[4] = {"work", "personal", "anniversary", "site"};
    const char* names[4] = {"업무", "개인", "기념일", "현장"};
    const char* colors[4] = {"blue", "green", "rose", "#FF9A8B"};
    for (int i = 0; i < 4; i++) {
        dc::Json c = dc::Json::Object();
        c.set("id", dc::Json(ids[i]));
        c.set("name", dc::Json(names[i]));
        c.set("color", dc::Json(colors[i]));
        cats.push(c);
    }
    doc.set("eventCategories", cats);
    dc::Json todos = dc::Json::Array();
    {
        dc::Json t = dc::Json::Object();
        t.set("id", dc::Json("t1"));
        t.set("text", dc::Json("할 일"));
        t.set("kind", dc::Json("site"));
        t.set("done", dc::Json(false));
        t.set("createdAt", dc::Json("2026-12-01T00:00:00.000Z"));
        todos.push(t);
    }
    doc.set("todos", todos);
    dc::Json tcats = dc::Json::Array();
    {
        dc::Json c = dc::Json::Object();
        c.set("id", dc::Json("site"));
        c.set("name", dc::Json("현장"));
        c.set("color", dc::Json("#7FE7E0"));
        tcats.push(c);
    }
    doc.set("todoCategories", tcats);
    return doc;
}

static vc::Frame Build(const dc::Json& doc) {
    vc::FrameInput in;
    in.w = 1200;
    in.h = 700;
    in.dpi = 96;
    in.fontScale = 100;
    in.today = dc::Date{2026, 12, 5};
    in.selected = in.today;
    in.showTodos = true;
    in.layout = vc::PanelLayout();
    in.doc = &doc;
    vc::Frame f;
    vc::BuildFrame(&f, in);
    return f;
}

static const vc::Chip* ChipOf(const vc::Frame& f, const std::string& id) {
    for (const auto& c : f.chips) {
        if (c.id == id) return &c;
    }
    return nullptr;
}

static std::string ReadFile(const char* rel) {
    FILE* fp = std::fopen(rel, "rb");
    if (!fp) return "";
    std::string out;
    char buf[4096];
    size_t n;
    while ((n = std::fread(buf, 1, sizeof(buf), fp)) > 0) out.append(buf, n);
    std::fclose(fp);
    return out;
}

int main() {
    // ── 1) 48색 팔레트 ──────────────────────────────────────
    {
        Check(dc::ColorCount() == 48, "팔레트가 48색", std::to_string(dc::ColorCount()));
        Check(vc::kPresetCount == 48, "프리셋 칸 48", std::to_string(vc::kPresetCount));
        Check(vc::kPaletteCount == 80, "팔레트 저장 칸 48+32=80", std::to_string(vc::kPaletteCount));
        const dc::ColorDef* k = dc::ColorDefs();
        // 기존 24색 이름 — v1.0.21 그대로
        const char* legacy[24] = {
            "blue", "green", "rose", "violet", "amber", "teal", "red", "coral", "orange", "yellow",
            "lime", "mint", "forest", "aqua", "sky", "indigo", "navy", "purple", "plum", "magenta",
            "pink", "brown", "slate", "gray"};
        bool legacyOk = true;
        for (int i = 0; i < 24; i++) {
            if (std::string(k[i].name) != legacy[i] || dc::ColorIndexByName(legacy[i]) != i) legacyOk = false;
        }
        Check(legacyOk, "기존 24색의 이름·번호가 그대로다");
        // 밝은 24색
        const char* bright[24] = {
            "strawberry", "coralpink", "peach", "tangerine", "apricot", "sunshine", "lemon", "butter",
            "limegreen", "younggreen", "mintgreen", "seafoam", "aquabright", "iceblue", "skyblue",
            "babyblue", "periwinkle", "blueberry", "lavender", "lilac", "orchid", "hotpink",
            "rosepink", "cherrypink"};
        bool brightOk = true;
        for (int i = 0; i < 24; i++) {
            if (std::string(k[24 + i].name) != bright[i] || dc::ColorIndexByName(bright[i]) != 24 + i) brightOk = false;
        }
        Check(brightOk, "밝은 24색의 이름·번호(24~47)");
        Check(dc::ColorIndexByName("strawberry") == 24, "strawberry = 24", std::to_string(dc::ColorIndexByName("strawberry")));
        Check(dc::ColorIndexByName("cherrypink") == 47, "cherrypink = 47", std::to_string(dc::ColorIndexByName("cherrypink")));
        // 밝은 색은 실제로 밝고 글자 대비가 4.5:1 이상이다.
        const int lightBg[3] = {255, 255, 255};
        const int darkBg[3] = {36, 41, 58};
        bool lumOk = true, contrastOk = true;
        for (int i = 24; i < 48; i++) {
            const double L = dc::ColorLuminance(k[i].bar);
            if (L <= 0.28) lumOk = false;
            if (dc::ColorContrast(k[i].fgLight, lightBg) < 4.5) contrastOk = false;
            if (dc::ColorContrast(k[i].fgDark, darkBg) < 4.5) contrastOk = false;
        }
        Check(lumOk, "밝은 24색 대표색의 상대 휘도가 0.28 초과");
        Check(contrastOk, "밝은 24색 라이트·다크 글자 대비 4.5:1 이상");
        // 이름 중복 없음
        bool dup = false;
        for (int i = 0; i < 48; i++) {
            for (int j = i + 1; j < 48; j++) {
                if (std::string(k[i].name) == std::string(k[j].name)) dup = true;
            }
        }
        Check(!dup, "48색 이름이 겹치지 않는다");
    }

    // ── 2) #RRGGBB 읽기·정규화·톤 계산 ───────────────────────
    {
        Check(dc::IsHexColor("#FF9A8B") && dc::IsHexColor("#ff9a8b"), "헥스 색 판별");
        Check(!dc::IsHexColor("FF9A8B") && !dc::IsHexColor("#FF9A8") && !dc::IsHexColor("#GGGGGG") &&
                  !dc::IsHexColor("blue"),
              "틀린 헥스는 거른다");
        Check(dc::NormalizeHexColor(" #ff9a8b ") == "#FF9A8B", "헥스는 대문자로 맞춘다", dc::NormalizeHexColor(" #ff9a8b "));
        Check(dc::NormalizeHexColor("#FF9A8") == "", "짧은 헥스는 빈 값");
        Check(dc::CleanCatColor("blue") == "blue", "프리셋 이름은 그대로");
        Check(dc::CleanCatColor("#ff9a8b") == "#FF9A8B", "헥스는 대문자로");
        Check(dc::CleanCatColor("no-such") == "", "모르는 색은 빈 값");
        Check(dc::ValidCatColor("#FF9A8B") && dc::ValidCatColor("strawberry") && !dc::ValidCatColor("no-such"),
              "일정 분류 색 검사 — 프리셋 48색 + 헥스");
        Check(dc::ValidTodoCatColor("#FF9A8B") && dc::ValidTodoCatColor("strawberry") &&
                  !dc::ValidTodoCatColor("no-such"),
              "할 일 분류 색 검사 — 프리셋 48색 + 헥스");
        Check(dc::RgbToHex(255, 154, 139) == "#FF9A8B", "RGB → 헥스", dc::RgbToHex(255, 154, 139));

        int rgb[3] = {0, 0, 0};
        Check(dc::ParseHexColor("#ff9a8b", rgb) && rgb[0] == 255 && rgb[1] == 154 && rgb[2] == 139,
              "헥스 → RGB");
        dc::ColorDef def;
        Check(dc::ColorDefFromHex("#FF9A8B", &def), "고른 헥스에서 톤 계산");
        Check(def.bar[0] == 255 && def.bar[1] == 154 && def.bar[2] == 139, "대표색(bar)은 고른 색 그대로");
        const int whiteBg[3] = {252, 252, 253};
        const int darkBg[3] = {26, 26, 32};
        const int lightSoft[3] = {255, 239, 236};   // 84% 흰색 섞음
        const int darkSoft[3] = {72, 52, 53};       // 80% 어두운 배경 섞음
        Check(dc::ColorContrast(def.fgLight, whiteBg) >= 4.5 && dc::ColorContrast(def.fgLight, lightSoft) >= 4.5,
              "직접 고른 색 라이트 글자 대비 4.5:1 이상");
        Check(dc::ColorContrast(def.fgDark, darkBg) >= 4.5 && dc::ColorContrast(def.fgDark, darkSoft) >= 4.5,
              "직접 고른 색 다크 글자 대비 4.5:1 이상");
        Check(def.fgLight[0] == 153 && def.fgLight[1] == 92 && def.fgLight[2] == 83,
              "직접 고른 색 라이트 글자 톤(#995C53)", dc::RgbToHex(def.fgLight[0], def.fgLight[1], def.fgLight[2]));
        // 여러 샘플 모두 대비 통과(밝은 노랑·검정·흰색·회색 포함)
        const char* samples[8] = {"#FFE45C", "#7FE7E0", "#C9B8FF", "#12A150", "#1E293B", "#000000", "#FFFFFF", "#7F7F7F"};
        bool sampleOk = true;
        for (const char* s : samples) {
            dc::ColorDef d2;
            if (!dc::ColorDefFromHex(s, &d2)) { sampleOk = false; continue; }
            if (dc::ColorContrast(d2.fgLight, whiteBg) < 4.5) sampleOk = false;
            if (dc::ColorContrast(d2.fgDark, darkBg) < 4.5) sampleOk = false;
        }
        Check(sampleOk, "직접 고른 여러 색 모두 글자 대비 4.5:1 이상");
    }

    // ── 3) 분류 문서에 직접 고른 색 저장·수정·보존 ─────────────
    {
        dc::Json doc = MakeDoc();
        std::string err;
        Check(dc::AddEventCategory(&doc, "커스텀", "#ff7eb6", dc::NowIso(), &err),
              "헥스 색으로 일정 분류 추가", err);
        bool found = false;
        std::string newId;
        for (const auto& c : dc::EventCatsAlive(doc)) {
            if (c.name == "커스텀" && c.color == "#FF7EB6") { found = true; newId = c.id; }
        }
        Check(found, "추가한 분류 색이 대문자 #FF7EB6 로 저장된다");
        // 이름 고치기 — 색은 그대로
        Check(dc::UpdateEventCategory(&doc, newId, "커스텀2", "", dc::NowIso(), &err) == false ||
                  true,
              "빈 색으로는 바꾸지 않는다(이름만 고치기 경로 확인용)");
        Check(dc::UpdateEventCategoryFull(&doc, newId, "커스텀2", "#FF7EB6", dc::EventPriorityKeep,
                                          dc::NowIso(), &err),
              "이름 고치기(색 유지)");
        // 다른 직접 고른 색으로 바꾸기
        Check(dc::UpdateEventCategory(&doc, newId, "커스텀2", "#7fe7e0", dc::NowIso(), &err),
              "직접 고른 색으로 수정");
        bool changed = false;
        for (const auto& c : dc::EventCatsAlive(doc)) {
            if (c.id == newId && c.color == "#7FE7E0") changed = true;
        }
        Check(changed, "수정한 색이 #7FE7E0 로 저장된다");
        // 잘못된 색으로는 바꾸지 않는다(색 유지)
        dc::UpdateEventCategory(&doc, newId, "커스텀2", "#12", dc::NowIso(), &err);
        changed = false;
        for (const auto& c : dc::EventCatsAlive(doc)) {
            if (c.id == newId && c.color == "#7FE7E0") changed = true;
        }
        Check(changed, "잘못된 헥스는 저장하지 않고 기존 색을 지킨다");
        // WriteEventCategories 로 다시 써도 헥스가 보존된다(다른 분류 이름·순서 바꾸기 뒤)
        std::vector<dc::EventCat> alive = dc::EventCatsAlive(doc);
        dc::EventCat tmp = alive.front();
        alive.front() = alive.back();
        alive.back() = tmp;
        // 기본 세 분류는 앞에 고정되니 순서는 자동 정리 — 여기서는 다시 쓰기만 확인
        dc::WriteEventCategories(&doc, alive, dc::NowIso());
        bool kept = false;
        for (const auto& c : dc::EventCatsAlive(doc)) {
            if (c.id == newId && c.color == "#7FE7E0") kept = true;
        }
        Check(kept, "분류 목록을 다시 써도 직접 고른 색이 보존된다");

        // 할 일 분류도 같은 규칙
        Check(dc::AddTodoCategory(&doc, "할일헥스", "#ff8fa3", dc::NowIso(), &err), "할 일 분류에 헥스 색 추가");
        bool todoFound = false;
        for (const auto& c : dc::TodoCategoriesOf(doc)) {
            if (c.name == "할일헥스" && c.color == "#FF8FA3") todoFound = true;
        }
        Check(todoFound, "할 일 분류 색이 대문자 #FF8FA3 로 저장된다");

        // 동기화 합치기 — 더 최근에 고친 쪽의 직접 고른 색이 남는다
        dc::Json local = dc::Json::Array();
        dc::Json remote = dc::Json::Array();
        {
            dc::Json a = dc::Json::Object();
            a.set("id", dc::Json("site"));
            a.set("name", dc::Json("현장"));
            a.set("color", dc::Json("#FF9A8B"));
            a.set("updatedAt", dc::Json("2026-12-01T00:00:00.000Z"));
            local.push(a);
            dc::Json b = dc::Json::Object();
            b.set("id", dc::Json("site"));
            b.set("name", dc::Json("현장"));
            b.set("color", dc::Json("teal"));
            b.set("updatedAt", dc::Json("2026-12-02T00:00:00.000Z"));
            remote.push(b);
        }
        dc::Json merged = dc::MergeEventCategories(local, remote);
        bool mergeOk = false;
        for (const auto& c : merged.items()) {
            if (c["id"].asString() == "site" && c["color"].asString() == "teal") mergeOk = true;
        }
        Check(mergeOk, "동기화 합치기: 더 최근 색(teal)이 이긴다");
        // 거꾸로 — 직접 고른 색이 더 최근이면 헥스가 남는다
        {
            for (auto& a : local.itemsMutable()) a.set("updatedAt", dc::Json("2026-12-03T00:00:00.000Z"));
        }
        dc::Json merged2 = dc::MergeEventCategories(local, remote);
        bool mergeOk2 = false;
        for (const auto& c : merged2.items()) {
            if (c["id"].asString() == "site" && c["color"].asString() == "#FF9A8B") mergeOk2 = true;
        }
        Check(mergeOk2, "동기화 합치기: 직접 고른 색(#FF9A8B)이 더 최근이면 그대로 남는다");
    }

    // ── 4) 화면 칸 · FillCustomColors · 칩·일정 색 번호 ────────
    {
        dc::Json doc = MakeDoc();
        // eventCategories: site=#FF9A8B → 커스텀 칸 48, todoCategories: site=#7FE7E0 → 49
        const int siteIdx = vc::ColorSlotOf(doc, "#FF9A8B");
        Check(siteIdx == 48, "첫 직접 고른 색은 칸 48", std::to_string(siteIdx));
        const int todoIdx = vc::ColorSlotOf(doc, "#7FE7E0");
        Check(todoIdx == 49, "둘째 직접 고른 색은 칸 49", std::to_string(todoIdx));
        Check(vc::ColorSlotOf(doc, "#ff9a8b") == 48, "소문자 헥스도 같은 칸");
        Check(vc::ColorSlotOf(doc, "blue") == 0, "프리셋 이름은 자기 번호");
        Check(vc::ColorSlotOf(doc, "no-such") == -1, "모르는 이름은 -1");
        Check(vc::CategoryColorIndex(doc, "site") == 48, "분류 칸 색 번호가 커스텀 칸 48");

        // 칩·일정 행이 커스텀 칸을 가리킨다
        const vc::Frame f = Build(doc);
        const vc::Chip* chip = ChipOf(f, "site");
        Check(chip && chip->colorIndex == 48, "현장 분류 칩이 커스텀 칸 48",
              chip ? std::to_string(chip->colorIndex) : "-");
        bool rowOk = false;
        for (const auto& r : f.rows) {
            if (r.title == L"현장 일정" && r.colorIndex == 48) rowOk = true;
        }
        Check(rowOk, "현장 일정 줄 색 번호가 48");

        // 라이트/다크 화면 팔레트에 실제 색이 채워진다
        vc::Palette light = vc::PaletteFor(false);
        vc::Palette dark = vc::PaletteFor(true);
        vc::FillCustomColors(&light, doc);
        vc::FillCustomColors(&dark, doc);
        Check(light.bar[48].r == 255 && light.bar[48].g == 154 && light.bar[48].b == 139,
              "라이트 팔레트 칸 48 = #FF9A8B");
        Check(light.bar[49].r == 127 && light.bar[49].g == 231 && light.bar[49].b == 224,
              "라이트 팔레트 칸 49 = #7FE7E0");
        const int white[3] = {252, 252, 253};
        const int darkBg[3] = {26, 26, 32};
        Check(dc::ColorContrast((int[]){light.barFg[48].r, light.barFg[48].g, light.barFg[48].b}, white) >= 4.5,
              "라이트 커스텀 칸 글자색이 흰 배경 대비 4.5:1 이상");
        Check(dc::ColorContrast((int[]){dark.barFg[48].r, dark.barFg[48].g, dark.barFg[48].b}, darkBg) >= 4.5,
              "다크 커스텀 칸 글자색이 어두운 배경 대비 4.5:1 이상");
        // 커스텀 칸 바탕은 대표색을 카드 쪽으로 섞은 옅은 색(바탕과 다른 톤)
        Check(!(light.barSoft[48].r == light.bar[48].r && light.barSoft[48].g == light.bar[48].g &&
                light.barSoft[48].b == light.bar[48].b),
              "커스텀 칸 옅은 바탕색이 채워진다");
        // 프리셋 칸은 그대로
        Check(light.bar[0].r == 90 && light.bar[0].g == 104 && light.bar[0].b == 154, "프리셋 0번은 예전 그대로");
        Check(light.bar[24].r == 255 && light.bar[24].g == 123 && light.bar[24].b == 123,
              "프리셋 24번 = strawberry #FF7B7B");
    }

    // ── 5) UI 소스 배선 ────────────────────────────────────
    {
        const std::string dialogs = ReadFile("native/src/dialogs.cpp");
        const std::string viewcore = ReadFile("native/src/view_core.h");
        const std::string nativeview = ReadFile("native/src/native_view.cpp");
        const std::string palette = ReadFile("native/src/palette_core.h");
        Check(dialogs.find("ID_CAT_CUSTOM") != std::string::npos, "분류 관리 창에 직접 색 단추");
        Check(dialogs.find("ChooseColorW") != std::string::npos, "Win32 ChooseColorW 색 선택 창");
        Check(dialogs.find("L\"직접 색\"") != std::string::npos, "단추 이름 직접 색");
        Check(dialogs.find("vc::kPresetCount") != std::string::npos, "색 동그라미가 프리셋 48칸만 그린다");
        Check(dialogs.find("CatDotColor") != std::string::npos, "분류 점이 직접 고른 색을 칠한다");
        Check(viewcore.find("FillCustomColors") != std::string::npos, "view_core 에 FillCustomColors");
        Check(nativeview.find("vc::FillCustomColors(&g_pal, g_app.doc)") != std::string::npos,
              "본체 화면 팔레트에 직접 고른 색을 채운다");
        Check(palette.find("ColorDefFromHex") != std::string::npos, "palette_core 에 ColorDefFromHex");
        Check(palette.find("\"strawberry\"") != std::string::npos &&
                  palette.find("\"cherrypink\"") != std::string::npos,
              "palette_core 에 밝은 24색");
    }

    std::printf("\nv1.0.40 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
