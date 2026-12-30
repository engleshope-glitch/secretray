// v1.0.42 단위 테스트 — 메모(memos · memoTrash) 보기·편집·양방향 동기화 + 메모 표시/위치 설정
//
//   복사해 둔 기존 규칙
//     g++ -std=c++17 -O2 -o test_v1042 tests/test_v1042.cpp native/src/json.cpp native/src/core.cpp \
//         native/src/holidays.cpp native/src/terms.cpp native/src/lunar.cpp native/src/astro.cpp
//
//   확인하는 것
//     1. 메모 정리 — 제목/본문/text 합성(300자)·제목 60자·CRLF·제어문자·legacy text 해석
//     2. CRUD — 추가·수정(모르는 필드 보존)·고정·삭제(memoTrash)·복구·영구 삭제·정렬
//     3. 동기화 병합 — id 기준 updatedAt LWW · 삭제 tombstone · 복구(최신 쪽 산 것) · 보관함 합집합
//        · memoKinds 합치기 · 다른 영역(events·todos·기타) 보존 · 메모 표시 OFF 와 데이터 보존
//     4. 화면 배치 — 메모 위치(탭/오른쪽/왼쪽/아래) × 표시 ON/OFF × 창 크기·DPI·글자 크기
//        에서 달력·패널·메모가 겹치지 않음 · 탭 `할 일 | 메모` 자리
//     5. 설정 배선 — showMemo · memoPosition 영구 저장(settings.ini) · 설정 창 단추 · 동작 배선
#include <cstdio>
#include <fstream>
#include <sstream>
#include <string>
#include <vector>

#include "../native/src/memo_core.h"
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
    doc.set("events", dc::Json::Array());
    doc.set("todos", dc::Json::Array());
    dc::Json meta = dc::Json::Object();
    meta.set("createdAt", dc::Json("2026-12-29T00:00:00.000Z"));
    meta.set("updatedAt", dc::Json("2026-12-29T00:00:00.000Z"));
    meta.set("domains", dc::Json::Object());
    doc.set("meta", meta);
    return doc;
}

static dc::Json MemoObj(const std::string& id, const std::string& text, const std::string& updated) {
    dc::Json m = dc::Json::Object();
    m.set("id", dc::Json(id));
    m.set("text", dc::Json(text));
    m.set("color", dc::Json("yellow"));
    m.set("kind", dc::Json("work"));
    m.set("pinned", dc::Json(false));
    m.set("createdAt", dc::Json(updated));
    m.set("updatedAt", dc::Json(updated));
    return m;
}

static bool Inside(const vc::VRect& r, const vc::VRect& outer) {
    if (r.empty()) return true;
    return r.l >= outer.l && r.t >= outer.t && r.r <= outer.r && r.b <= outer.b;
}

static bool Overlap(const vc::VRect& a, const vc::VRect& b) {
    if (a.empty() || b.empty()) return false;
    if (a.l == b.l && a.t == b.t && a.r == b.r && a.b == b.b) return false;   // 같은 상자(탭)
    return a.l < b.r && b.l < a.r && a.t < b.b && b.t < a.b;
}

static std::string ReadSrc(const std::string& rel) {
    std::ifstream f(rel);
    std::stringstream ss;
    ss << f.rdbuf();
    return ss.str();
}

static vc::Frame BuildFrame(const dc::Json& doc, int w, int h, const vc::PanelLayout& L,
                            bool showTodos, bool showMemo, const std::string& pos, int tab,
                            int dpi = 96, int fontScale = 100, int memoScroll = 0) {
    vc::Frame f;
    vc::FrameInput in;
    in.w = w;
    in.h = h;
    in.dpi = dpi;
    in.fontScale = fontScale;
    in.today = dc::Date{2026, 12, 29};
    in.selected = dc::Date{2026, 12, 29};
    in.showTodos = showTodos;
    in.showMemo = showMemo;
    in.memoPosition = pos;
    in.panelTab = tab;
    in.memoScroll = memoScroll;
    in.layout = L;
    in.doc = &doc;
    vc::BuildFrame(&f, in);
    return f;
}

int main() {
    // ── 1) 정리 규칙 ─────────────────────────────────────
    {
        Check(dc::CleanMemoText("  a  \r\nb\t \r\n\r\nc  ") == "a\nb\n\nc", "본문 정리(CRLF·줄끝 공백·앞뒤)");
        Check(dc::CleanMemoText(std::string("ab\0cd", 5)) == "abcd", "제어 문자 제거");
        Check(dc::CleanMemoTitle("  여러   줄\n제목  ") == "여러 줄 제목", "제목 한 줄·공백 접기");
        const std::string longTitle(80, 'T');
        Check(dc::MemoCharCount(dc::CleanMemoTitle(longTitle)) == 60, "제목 60자 제한");
        const std::string title = "메모";
        const std::string body(400, 'x');
        const dc::MemoFields f = [&] {
            dc::MemoFields ff;
            dc::NormalizeMemoFields(title, body, &ff);
            return ff;
        }();
        Check(dc::MemoCharCount(f.text) == 300, "한 덩어리 본문 합계 300자");
        Check(f.text.rfind("메모\n", 0) == 0, "text = 제목 + 줄바꿈 + 본문");
        Check(f.body.size() == 300 - 2 - 1, "본문 한도 = 300 - 제목 - 1", std::to_string(f.body.size()));
        dc::MemoFields empty;
        Check(!dc::NormalizeMemoFields("  ", " \n ", &empty), "제목·본문 둘 다 비면 메모 아님");

        dc::MemoFields r;
        Check(dc::ResolveMemoFields("", "", "옛 메모 한 줄", &r) && r.text == "옛 메모 한 줄" && r.title.empty(),
              "legacy text 만 있는 메모");
        Check(dc::ResolveMemoFields("제목", "본문", "제목\n본문", &r) && r.title == "제목" && r.body == "본문",
              "title/body/text 가 같으면 그대로");
        Check(dc::ResolveMemoFields("제목", "옛본문", "제목\n새본문", &r) && r.title == "제목" && r.body == "새본문",
              "다른 앱이 text 를 고치면 text 기준");
    }

    // ── 2) CRUD · 문서 모양 · 모르는 필드 보존 ────────────
    {
        dc::Json doc = MakeDoc();
        dc::MemoInput in;
        in.title = "장보기";
        in.body = "우유\n계란";
        std::string err;
        Check(dc::AddMemoToDoc(&doc, in, "2026-12-29T01:00:00.000Z", &err), "메모 추가");
        Check(doc["memos"].isArray() && doc["memos"].size() == 1, "memos[] 에 들어감");
        const dc::Json& m = doc["memos"].at(0);
        Check(m["id"].asString().rfind("mm_", 0) == 0, "id mm_…");
        Check(m["text"].asString() == "장보기\n우유\n계란", "text 합성");
        Check(m["title"].asString() == "장보기" && m["body"].asString() == "우유\n계란", "title·body");
        Check(m["color"].asString() == "yellow" && m["kind"].asString() == "work", "기본 color·kind");
        Check(m["pinned"].asBool() == false, "기본 pinned false");
        Check(m["createdAt"].asString() == "2026-12-29T01:00:00.000Z" &&
                  m["updatedAt"].asString() == "2026-12-29T01:00:00.000Z",
              "createdAt·updatedAt");
        Check(dc::MemosStamp(doc) == "2026-12-29T01:00:00.000Z", "meta.domains.memos 갱신");

        // 제목 없이 추가 → title·body 키 없음
        dc::MemoInput plain;
        plain.body = "메모만";
        Check(dc::AddMemoToDoc(&doc, plain, "2026-12-29T01:05:00.000Z", &err), "제목 없는 메모 추가");
        const dc::Json& pm = doc["memos"].at(1);
        Check(!pm.has("title") && !pm.has("body") && pm["text"].asString() == "메모만",
              "제목 없는 메모는 예전과 같은 모양");

        // 모르는 필드 보존 + 수정
        dc::Json custom = MemoObj("mm_custom", "원래", "2026-12-29T00:00:00.000Z");
        custom.set("color", dc::Json("mint"));
        custom.set("kind", dc::Json("k_site"));
        custom.set("kindName", dc::Json("현장"));
        dc::Json extra = dc::Json::Object();
        extra.set("from", dc::Json("memo-app"));
        custom.set("extras", extra);
        doc["memos"].push(custom);
        dc::MemoInput upd;
        upd.title = "새 제목";
        upd.body = "새 본문";
        upd.pinned = true;
        Check(dc::UpdateMemoInDoc(&doc, "mm_custom", upd, "2026-12-29T02:00:00.000Z", &err), "메모 수정");
        dc::Json* cm = dc::FindMemo(&doc, "mm_custom");
        Check(cm != nullptr, "수정한 메모 찾기");
        if (cm) {
            Check((*cm)["text"].asString() == "새 제목\n새 본문" && (*cm)["pinned"].asBool(), "내용·고정 반영");
            Check((*cm)["color"].asString() == "mint" && (*cm)["kind"].asString() == "k_site" &&
                      (*cm)["kindName"].asString() == "현장",
                  "color·kind·kindName 보존");
            Check((*cm)["extras"].isObject() && (*cm)["extras"]["from"].asString() == "memo-app",
                  "모르는 필드(extras) 보존");
            Check((*cm)["createdAt"].asString() == "2026-12-29T00:00:00.000Z" &&
                      (*cm)["updatedAt"].asString() == "2026-12-29T02:00:00.000Z",
                  "createdAt 유지 · updatedAt 갱신");
        }
        // 제목을 지우면 title·body 키를 뺀다
        dc::MemoInput notitle;
        notitle.body = "본문만";
        Check(dc::UpdateMemoInDoc(&doc, "mm_custom", notitle, "2026-12-29T02:10:00.000Z", &err),
              "제목 지우고 수정");
        cm = dc::FindMemo(&doc, "mm_custom");
        Check(cm && !cm->has("title") && !cm->has("body") && (*cm)["text"].asString() == "본문만",
              "제목 없어지면 title·body 제거");

        // 정렬 — 고정 먼저 · 만든 시각 최근 순
        dc::Json sdoc = MakeDoc();
        dc::Json a = MemoObj("mm_a", "오래됨", "2026-12-28T00:00:00.000Z");
        dc::Json b = MemoObj("mm_b", "최근", "2026-12-29T00:00:00.000Z");
        dc::Json c = MemoObj("mm_c", "고정", "2026-12-27T00:00:00.000Z");
        c.set("pinned", dc::Json(true));
        sdoc["memos"] = dc::Json::Array();
        sdoc["memos"].push(a);
        sdoc["memos"].push(b);
        sdoc["memos"].push(c);
        const std::vector<dc::MemoItem> sorted = dc::MemoItemsOf(sdoc);
        Check(sorted.size() == 3 && sorted[0].id == "mm_c" && sorted[1].id == "mm_b" &&
                  sorted[2].id == "mm_a",
              "정렬: 고정 먼저 · 최근 만든 것 위");

        // 고정 토글
        Check(dc::ToggleMemoPinned(&doc, "mm_custom", "2026-12-29T03:00:00.000Z"), "고정 토글");
        cm = dc::FindMemo(&doc, "mm_custom");
        Check(cm && (*cm)["pinned"].asBool() == true, "고정 켜짐");

        // 삭제 → memoTrash · 복구 · 영구 삭제
        Check(dc::MoveMemoToTrash(&doc, "mm_custom", "2026-12-29T04:00:00.000Z"), "삭제 → 보관함");
        Check(dc::FindMemo(&doc, "mm_custom") == nullptr, "목록에서 빠짐");
        Check(dc::MemoTrashCount(doc) == 1, "보관함 1건");
        const std::vector<dc::Json> tr = dc::MemoTrashEntriesOf(doc);
        Check(tr.size() == 1 && tr[0]["id"].asString() == "mm_custom" &&
                  tr[0]["deletedAt"].asString() == "2026-12-29T04:00:00.000Z" &&
                  tr[0]["extras"]["from"].asString() == "memo-app",
              "보관함 원소: deletedAt + 모르는 필드 보존");
        Check(dc::RestoreMemoFromTrash(&doc, "mm_custom", "2026-12-29T05:00:00.000Z"), "보관함에서 복구");
        cm = dc::FindMemo(&doc, "mm_custom");
        Check(cm && !cm->has("deletedAt"), "복구: deletedAt 제거");
        Check(cm && (*cm)["updatedAt"].asString() == "2026-12-29T05:00:00.000Z",
              "복구: updatedAt 되살린 시각");
        Check(dc::MemoTrashCount(doc) == 0, "보관함 비었음");
        Check(dc::MoveMemoToTrash(&doc, "mm_custom", "2026-12-29T06:00:00.000Z"), "다시 삭제");
        Check(dc::PurgeMemoFromTrash(&doc, "mm_custom", "2026-12-29T06:10:00.000Z"), "영구 삭제");
        Check(dc::MemoTrashCount(doc) == 0 && doc.has("memoTrash") && doc["memoTrash"].size() == 0,
              "영구 삭제 후 빈 [] 남음");
        Check(dc::MoveMemoToTrash(&doc, doc["memos"].at(0)["id"].asString(), "2026-12-29T06:20:00.000Z"),
              "하나 더 삭제");
        Check(dc::PurgeAllMemoTrash(&doc, "2026-12-29T06:30:00.000Z") == 1, "보관함 전체 비우기");
        Check(doc["memoTrash"].isArray() && doc["memoTrash"].size() == 0, "전체 비우기 → []");
    }

    // ── 3) 동기화 병합 ───────────────────────────────────
    {
        // 3-1) updatedAt LWW: 서버(폰)가 더 새로 고친 메모는 서버 것을 남긴다
        dc::Json local = MakeDoc();
        dc::Json remote = MakeDoc();
        const char* t0 = "2026-12-29T01:00:00.000Z";
        dc::Json lm = MemoObj("mm_1", "이 PC 옛 내용", t0);
        dc::Json rm = MemoObj("mm_1", "폰 새 내용", "2026-12-29T02:00:00.000Z");
        local["memos"] = dc::Json::Array();
        local["memos"].push(lm);
        remote["memos"] = dc::Json::Array();
        remote["memos"].push(rm);
        local["meta"]["domains"].set("memos", dc::Json(t0));
        remote["meta"]["domains"].set("memos", dc::Json("2026-12-29T02:00:00.000Z"));
        dc::Json merged = remote;
        dc::MergeMemoDomainInto(&merged, local, remote, false, "2026-12-29T03:00:00.000Z");
        Check(merged["memos"].size() == 1 && merged["memos"].at(0)["text"].asString() == "폰 새 내용",
              "LWW: updatedAt 새 쪽(원격)이 이김");
        // 반대: 이 PC 가 더 새로 고침 → 이 PC 것
        dc::Json lm2 = MemoObj("mm_1", "이 PC 새 내용", "2026-12-29T04:00:00.000Z");
        local["memos"].at(0) = lm2;
        merged = remote;
        dc::MergeMemoDomainInto(&merged, local, remote, true, "2026-12-29T04:00:00.000Z");
        Check(merged["memos"].size() == 1 && merged["memos"].at(0)["text"].asString() == "이 PC 새 내용",
              "LWW: updatedAt 새 쪽(이 PC)이 이김");

        // 3-2) 한쪽에만 있는 메모는 살린다 · 모르는 필드 보존
        dc::Json onlyLocal = MemoObj("mm_local", "이 PC 에만", "2026-12-29T01:00:00.000Z");
        onlyLocal.set("kindName", dc::Json("현장"));
        dc::Json onlyRemote = MemoObj("mm_remote", "서버에만", "2026-12-29T01:00:00.000Z");
        local["memos"].push(onlyLocal);
        remote["memos"].push(onlyRemote);
        merged = remote;
        dc::MergeMemoDomainInto(&merged, local, remote, true, "2026-12-29T05:00:00.000Z");
        bool hasLocal = false, hasRemote = false, kindKept = false;
        for (const auto& m : merged["memos"].items()) {
            if (m["id"].asString() == "mm_local") {
                hasLocal = true;
                if (m["kindName"].asString() == "현장") kindKept = true;
            }
            if (m["id"].asString() == "mm_remote") hasRemote = true;
        }
        Check(hasLocal && hasRemote, "양쪽에만 있는 메모 모두 유지");
        Check(kindKept, "병합해도 모르는 필드(kindName) 보존");
        Check(merged["meta"]["domains"]["memos"].asString() == "2026-12-29T05:00:00.000Z",
              "병합 후 meta.domains.memos = stamp");
        Check(merged["meta"]["updatedAt"].asString() >= "2026-12-29T05:00:00.000Z",
              "meta.updatedAt 은 뒤로 가지 않음");

        // 3-3) 삭제 tombstone — 폰에서 지운 메모가 이 PC 올리기로 되살아나지 않는다
        dc::Json ldoc = MakeDoc();
        dc::Json rdoc = MakeDoc();
        ldoc["memos"] = dc::Json::Array();
        ldoc["memos"].push(MemoObj("mm_del", "지워질 메모", t0));
        dc::Json rtrash = MemoObj("mm_del", "지워질 메모", t0);
        rtrash.set("deletedAt", dc::Json("2026-12-29T02:00:00.000Z"));
        rdoc["memos"] = dc::Json::Array();
        rdoc["memoTrash"] = dc::Json::Array();
        rdoc["memoTrash"].push(rtrash);
        ldoc["meta"]["domains"].set("memos", dc::Json(t0));
        rdoc["meta"]["domains"].set("memos", dc::Json("2026-12-29T02:00:00.000Z"));
        dc::Json m2 = rdoc;
        dc::MergeMemoDomainInto(&m2, ldoc, rdoc, false, "2026-12-29T03:00:00.000Z");
        Check(m2["memos"].size() == 0, "tombstone: 지운 메모는 살아 있는 목록에서 빠짐");
        Check(m2["memoTrash"].size() == 1 && m2["memoTrash"].at(0)["id"].asString() == "mm_del",
              "tombstone: 보관함에 남음");

        // 반대: 이 PC 에서 지운 메모도 서버의 살아 있는 사본을 이긴다
        dc::Json ldoc2 = MakeDoc();
        dc::Json rdoc2 = MakeDoc();
        dc::Json ltrash = MemoObj("mm_del2", "이 PC 에서 지움", t0);
        ltrash.set("deletedAt", dc::Json("2026-12-29T02:00:00.000Z"));
        ldoc2["memos"] = dc::Json::Array();
        ldoc2["memoTrash"] = dc::Json::Array();
        ldoc2["memoTrash"].push(ltrash);
        rdoc2["memos"] = dc::Json::Array();
        rdoc2["memos"].push(MemoObj("mm_del2", "이 PC 에서 지움", t0));
        ldoc2["meta"]["domains"].set("memos", dc::Json("2026-12-29T02:00:00.000Z"));
        rdoc2["meta"]["domains"].set("memos", dc::Json(t0));
        dc::Json m3 = rdoc2;
        dc::MergeMemoDomainInto(&m3, ldoc2, rdoc2, true, "2026-12-29T03:00:00.000Z");
        Check(m3["memos"].size() == 0 && m3["memoTrash"].size() == 1,
              "이 PC 에서 지운 메모도 tombstone 이 이김");

        // 3-4) 복구 — 최신 쪽(웹)에 다시 살아 있으면 옛 tombstone 을 걷는다
        dc::Json ldoc3 = MakeDoc();
        dc::Json rdoc3 = MakeDoc();
        dc::Json oldTomb = MemoObj("mm_rest", "되살린 메모", t0);
        oldTomb.set("deletedAt", dc::Json("2026-12-29T02:00:00.000Z"));
        ldoc3["memos"] = dc::Json::Array();
        ldoc3["memoTrash"] = dc::Json::Array();
        ldoc3["memoTrash"].push(oldTomb);
        rdoc3["memos"] = dc::Json::Array();
        rdoc3["memos"].push(MemoObj("mm_rest", "되살린 메모", t0));
        rdoc3["memoTrash"] = dc::Json::Array();
        ldoc3["meta"]["domains"].set("memos", dc::Json("2026-12-29T02:00:00.000Z"));
        rdoc3["meta"]["domains"].set("memos", dc::Json("2026-12-29T04:00:00.000Z"));
        dc::Json m4 = rdoc3;
        dc::MergeMemoDomainInto(&m4, ldoc3, rdoc3, false, "2026-12-29T05:00:00.000Z");
        Check(m4["memos"].size() == 1 && m4["memoTrash"].size() == 0,
              "복구: 최신 쪽에 산 메모가 있으면 tombstone 을 걷는다");

        // 3-5) 보관함 합집합 — 같은 id 는 더 늦게 지운 쪽
        dc::Json ldoc4 = MakeDoc();
        dc::Json rdoc4 = MakeDoc();
        dc::Json tA = MemoObj("mm_tA", "A", t0);
        tA.set("deletedAt", dc::Json("2026-12-29T01:00:00.000Z"));
        dc::Json tB1 = MemoObj("mm_tB", "B", t0);
        tB1.set("deletedAt", dc::Json("2026-12-29T01:00:00.000Z"));
        dc::Json tB2 = MemoObj("mm_tB", "B", t0);
        tB2.set("deletedAt", dc::Json("2026-12-29T03:00:00.000Z"));
        ldoc4["memos"] = dc::Json::Array();
        rdoc4["memos"] = dc::Json::Array();
        ldoc4["memoTrash"] = dc::Json::Array();
        ldoc4["memoTrash"].push(tB1);
        rdoc4["memoTrash"] = dc::Json::Array();
        rdoc4["memoTrash"].push(tA);
        rdoc4["memoTrash"].push(tB2);
        dc::Json m5 = rdoc4;
        dc::MergeMemoDomainInto(&m5, ldoc4, rdoc4, true, "2026-12-29T04:00:00.000Z");
        bool hasA = false, hasB = false, bNewer = false;
        for (const auto& e : m5["memoTrash"].items()) {
            if (e["id"].asString() == "mm_tA") hasA = true;
            if (e["id"].asString() == "mm_tB") {
                hasB = true;
                if (e["deletedAt"].asString() == "2026-12-29T03:00:00.000Z") bNewer = true;
            }
        }
        Check(hasA && hasB && bNewer, "보관함 합집합 · 같은 id 는 늦게 지운 쪽");
        Check(m5["memoTrash"].size() == 2, "보관함 중복 없음");
    }

    // ── 4) 영역 푸시 · 다른 영역 보존 · 표시 OFF 보존 ─────
    {
        dc::Json local = MakeDoc();
        dc::Json remote = MakeDoc();
        remote.set("ledger", dc::Json::Object());
        remote["ledger"].set("note", dc::Json("원격 원장"));
        remote["events"].push(dc::Json::Object());
        remote["events"].at(0).set("id", dc::Json("ev_r"));
        remote["events"].at(0).set("title", dc::Json("서버 일정"));
        remote["todos"].push(dc::Json::Object());
        remote["todos"].at(0).set("id", dc::Json("td_r"));
        remote["todos"].at(0).set("text", dc::Json("서버 할 일"));
        local["events"].push(dc::Json::Object());
        local["events"].at(0).set("id", dc::Json("ev_l"));
        local["events"].at(0).set("title", dc::Json("이 PC 일정"));
        dc::Json lm = MemoObj("mm_push", "이 PC 메모", "2026-12-29T02:00:00.000Z");
        local["memos"] = dc::Json::Array();
        local["memos"].push(lm);
        dc::Json rm = MemoObj("mm_remote2", "서버 메모", "2026-12-29T01:00:00.000Z");
        remote["memos"] = dc::Json::Array();
        remote["memos"].push(rm);
        dc::Json mk = dc::Json::Object();
        mk.set("id", dc::Json("k_site"));
        mk.set("name", dc::Json("현장"));
        mk.set("updatedAt", dc::Json("2026-12-29T00:00:00.000Z"));
        local["memoKinds"] = dc::Json::Array();
        local["memoKinds"].push(mk);
        dc::DomainPush push;
        push.memos = true;
        push.memosStamp = "2026-12-29T03:00:00.000Z";
        dc::Json out = dc::MergeDomainsIntoRemote(remote, local, push);
        Check(out["events"].size() == 1 && out["events"].at(0)["id"].asString() == "ev_r",
              "메모만 올릴 때 서버 events 보존");
        Check(out["todos"].size() == 1 && out["todos"].at(0)["id"].asString() == "td_r",
              "메모만 올릴 때 서버 todos 보존");
        Check(out["ledger"]["note"].asString() == "원격 원장", "메모만 올릴 때 다른 영역 보존");
        Check(out["memos"].size() == 2, "메모 병합 업로드: 양쪽 메모");
        Check(out.has("memoTrash") == false, "보관함 키가 양쪽에 없으면 새로 만들지 않음");
        Check(out["memoKinds"].size() == 1 && out["memoKinds"].at(0)["id"].asString() == "k_site",
              "memoKinds 도 함께 올림");
        Check(out["meta"]["domains"]["memos"].asString() == "2026-12-29T03:00:00.000Z",
              "meta.domains.memos 스탬프");

        // 메모 표시 OFF — 문서의 memos/memoTrash 는 손대지 않는다(화면만 숨김)
        dc::Json doc = MakeDoc();
        dc::Json m = MemoObj("mm_keep", "꺼도 남는 메모", "2026-12-29T01:00:00.000Z");
        doc["memos"] = dc::Json::Array();
        doc["memos"].push(m);
        vc::PanelLayout L;
        const vc::Frame off = BuildFrame(doc, 1200, 820, L, true, false, "tab", 1);
        Check(!off.memoShown && !off.panelTabMemo, "메모 표시 OFF → 메모 화면 없음");
        Check(doc["memos"].size() == 1 && doc["memos"].at(0)["text"].asString() == "꺼도 남는 메모",
              "메모 표시 OFF 여도 문서의 memos 는 그대로");

        // 내려받기 — 서버에 memos 키가 없으면 이 PC 메모를 지우지 않는다
        dc::Json ldoc = MakeDoc();
        ldoc["memos"] = dc::Json::Array();
        ldoc["memos"].push(MemoObj("mm_local_only", "로컬 메모", "2026-12-29T01:00:00.000Z"));
        ldoc["memoTrash"] = dc::Json::Array();
        dc::Json rdoc = MakeDoc();
        rdoc.set("ledger", dc::Json::Object());
        dc::AdoptRemoteDoc(&ldoc, rdoc);
        Check(ldoc["memos"].size() == 1 && ldoc["memos"].at(0)["id"].asString() == "mm_local_only",
              "서버가 memos 키를 떨어뜨려도 이 PC 메모 보존");
        dc::Json rdoc2 = MakeDoc();
        rdoc2["memos"] = dc::Json::Array();
        rdoc2["memos"].push(MemoObj("mm_srv", "서버 메모", "2026-12-29T01:00:00.000Z"));
        rdoc2["memoTrash"] = dc::Json::Array();
        dc::AdoptRemoteDoc(&ldoc, rdoc2);
        Check(ldoc["memos"].size() == 1 && ldoc["memos"].at(0)["id"].asString() == "mm_srv",
              "서버에 memos 가 있으면 서버 것을 받는다");
        Check(ldoc.has("memoTrash") && ldoc["memoTrash"].isArray(), "메모 보관함도 받는다");
    }

    // ── 5) 화면 배치 — 메모 위치 × 표시 ON/OFF × 크기·DPI·글자 ──
    {
        Check(std::string(vc::MemoPositionKey(vc::MemoPosTab)) == "tab" &&
                  std::string(vc::MemoPositionKey(vc::MemoPosRight)) == "right" &&
                  std::string(vc::MemoPositionKey(vc::MemoPosLeft)) == "left" &&
                  std::string(vc::MemoPositionKey(vc::MemoPosBottom)) == "bottom",
              "메모 위치 키");
        Check(vc::MemoPositionFromKey("right") == vc::MemoPosRight &&
                  vc::MemoPositionFromKey("bogus") == vc::MemoPosTab &&
                  vc::MemoPositionFromKey("") == vc::MemoPosTab,
              "메모 위치 해석 · 모르는 값은 탭");
        Check(vc::MemoPositionLabel(vc::MemoPosRight)[0] != 0 &&
                  vc::MemoPositionLabel(vc::MemoPosLeft)[0] != 0 &&
                  vc::MemoPositionLabel(vc::MemoPosBottom)[0] != 0,
              "메모 위치 이름");

        vc::PanelLayout dup;
        dup.zone[vc::kPanelTodo] = vc::ZoneRight;
        dup.zone[vc::kPanelMemo] = vc::ZoneRight;   // 같은 자리
        dup = vc::NormalizeLayout(dup);
        Check(dup.zone[vc::kPanelMemo] == vc::ZoneRight && dup.zone[vc::kPanelTodo] == vc::ZoneHidden,
              "메모를 별도 자리로 고르면 그 자리를 먼저 잡는다");
        const vc::PanelLayout base = vc::NormalizeLayout(vc::PanelLayout());
        Check(base.zone[vc::kPanelMemo] == vc::ZoneHidden, "기본 배치에서 메모는 별도 칸 없음(탭)");

        dc::Json doc = MakeDoc();
        dc::Json e = dc::Json::Object();
        e.set("id", dc::Json("ev1"));
        e.set("date", dc::Json("2026-12-29"));
        e.set("title", dc::Json("일정"));
        doc["events"].push(e);
        dc::Json td = dc::Json::Object();
        td.set("id", dc::Json("td1"));
        td.set("text", dc::Json("할 일"));
        doc["todos"].push(td);
        doc["memos"] = dc::Json::Array();
        dc::Json m1 = MemoObj("mm_1", "첫째 메모", "2026-12-29T01:00:00.000Z");
        m1.set("title", dc::Json("첫째"));
        m1.set("body", dc::Json("본문 첫째"));
        m1.set("text", dc::Json("첫째\n본문 첫째"));
        dc::Json m2 = MemoObj("mm_2", "둘째\n줄", "2026-12-29T02:00:00.000Z");
        m2.set("pinned", dc::Json(true));
        doc["memos"].push(m1);
        doc["memos"].push(m2);

        const std::vector<std::string> positions = {"tab", "right", "left", "bottom"};
        const int sizes[4][2] = {{1200, 820}, {900, 760}, {620, 820}, {380, 560}};
        const int dpis[2] = {96, 144};
        const int scales[2] = {100, 130};
        int problems = 0;
        int memoVisibleWide = 0, memoVisibleWideTotal = 0;
        std::string firstProblem;
        for (const auto& pos : positions) {
            for (int showMemo = 0; showMemo <= 1; showMemo++) {
                for (int showTodos = 0; showTodos <= 1; showTodos++) {
                    for (int dpi : dpis) {
                        for (int scale : scales) {
                            for (const auto& sz : sizes) {
                                const vc::PanelLayout L = vc::NormalizeLayout(vc::PanelLayout());
                                const vc::Frame f = BuildFrame(doc, sz[0], sz[1], L, showTodos != 0,
                                                               showMemo != 0, pos, 1, dpi, scale);
                                const vc::VRect content{vc::DpAt(16, dpi),
                                                        f.catRow.b + vc::DpAt(4, dpi),
                                                        sz[0] - vc::DpAt(16, dpi), 0};
                                const vc::VRect body{content.l, content.t,
                                                     sz[0] - vc::DpAt(16, dpi),
                                                     sz[1] - vc::DpAt(16, dpi)};
                                auto fail = [&](const std::string& why) {
                                    problems++;
                                    if (firstProblem.empty()) {
                                        firstProblem = why + " pos=" + pos +
                                                       " memo=" + std::to_string(showMemo) +
                                                       " todo=" + std::to_string(showTodos) +
                                                       " " + std::to_string(sz[0]) + "x" +
                                                       std::to_string(sz[1]) + " dpi=" +
                                                       std::to_string(dpi) + " fs=" +
                                                       std::to_string(scale);
                                    }
                                };
                                if (!f.calShown) fail("달력이 숨었다");
                                if (!Inside(f.calPanel, body)) fail("달력이 창 밖");
                                if (f.listShown && !Inside(f.listPanel, body)) fail("목록이 창 밖");
                                if (f.todoShown && !Inside(f.panel, body)) fail("할 일 패널이 창 밖");
                                if (f.memoShown && !Inside(f.memoBox, body)) fail("메모 패널이 창 밖");
                                if (Overlap(f.calPanel, f.listPanel)) fail("달력·목록 겹침");
                                if (Overlap(f.calPanel, f.panel)) fail("달력·할 일 겹침");
                                if (Overlap(f.calPanel, f.memoBox)) fail("달력·메모 겹침");
                                if (Overlap(f.listPanel, f.panel)) fail("목록·할 일 겹침");
                                if (Overlap(f.listPanel, f.memoBox)) fail("목록·메모 겹침");
                                if (Overlap(f.panel, f.memoBox)) fail("할 일·메모 겹침");
                                if (showMemo == 0) {
                                    if (f.memoShown || f.panelTabMemo || f.memoSeparate)
                                        fail("메모 OFF 인데 메모가 보임");
                                } else if (showMemo == 1 && sz[0] >= 900) {
                                    memoVisibleWideTotal++;
                                    if (f.memoShown) memoVisibleWide++;
                                    if (!f.memoShown) fail("넓은 창에서 메모가 안 보임");
                                }
                                if (f.memoShown) {
                                    if (f.memoRows.empty()) fail("메모가 있는데 줄이 없음");
                                    for (const auto& r : f.memoRows) {
                                        if (!Inside(r.rc, f.memoBox)) fail("메모 줄이 상자 밖");
                                    }
                                }
                                if (pos == "tab" && showMemo == 1 && showTodos == 1 && f.todoShown) {
                                    if (!f.sideTabs) fail("탭 모드인데 탭이 없음");
                                    if (f.sideTabs &&
                                        (f.panelTabTodoRc.w() <= 0 || f.panelTabMemoRc.w() <= 0))
                                        fail("탭 폭이 0");
                                    if (Overlap(f.panelTabTodoRc, f.panelTabMemoRc))
                                        fail("할 일·메모 탭 겹침");
                                } else if (pos != "tab" && showMemo == 1 && f.memoShown) {
                                    if (!f.memoSeparate) fail("별도 위치인데 별도 칸이 아님");
                                }
                            }
                        }
                    }
                }
            }
        }
        Check(problems == 0, "메모 위치·표시 × 크기·DPI·글자 배치 겹침 0",
              firstProblem + (problems > 0 ? " (총 " + std::to_string(problems) + "건)" : ""));
        Check(memoVisibleWideTotal > 0 && memoVisibleWide == memoVisibleWideTotal,
              "넓은 창에서 메모 표시 ON · 위치 4가지 모두 보임",
              std::to_string(memoVisibleWide) + "/" + std::to_string(memoVisibleWideTotal));

        // 탭 전환 — 할 일 탭이면 메모가 안 보이고 할 일이 보인다
        const vc::Frame todoTab = BuildFrame(doc, 1200, 820, vc::PanelLayout(), true, true, "tab", 0);
        Check(todoTab.sideTabs && !todoTab.panelTabMemo && !todoTab.memoShown && todoTab.todoShown,
              "할 일 탭 활성 → 할 일 목록만 보임");
        const vc::Frame memoTab = BuildFrame(doc, 1200, 820, vc::PanelLayout(), true, true, "tab", 1);
        Check(memoTab.sideTabs && memoTab.panelTabMemo && memoTab.memoShown, "메모 탭 활성 → 메모 보임");
        Check(memoTab.memoRows.size() == 2 && memoTab.memoRows[0].pinned == true,
              "메모 줄 2개 · 고정 먼저");
        Check(!memoTab.memoRows[0].titleText.empty(), "메모 줄 제목 글자");

        // 할 일 패널을 꺼 둔 채 메모 탭만 → 메모 전용 상자
        const vc::Frame memoOnly = BuildFrame(doc, 1200, 820, vc::PanelLayout(), false, true, "tab", 1);
        Check(memoOnly.todoShown && memoOnly.memoShown && !memoOnly.sideTabs && memoOnly.panelTabMemo,
              "할 일 OFF · 메모 표시 ON → 메모 전용 상자");

        // 오른쪽 별도 칸 + 할 일 오른쪽 기본 → 규칙(Normalize)에서 할 일은 숨고 메모가 오른쪽
        const vc::Frame sepRight = BuildFrame(doc, 1200, 820, vc::PanelLayout(), true, true, "right", 1);
        Check(sepRight.memoShown && sepRight.memoSeparate && !sepRight.todoShown,
              "메모 오른쪽 별도 칸 → 오른쪽은 메모, 할 일은 숨음(겹치지 않음)");
        // 왼쪽은 기본 할 일 오른쪽과 양립한다
        const vc::Frame sepLeft = BuildFrame(doc, 1200, 820, vc::PanelLayout(), true, true, "left", 1);
        Check(sepLeft.memoShown && sepLeft.memoSeparate && sepLeft.todoShown &&
                  !Overlap(sepLeft.panel, sepLeft.memoBox),
              "메모 왼쪽 별도 칸 → 할 일(오른쪽)과 함께 보임 · 겹치지 않음");
    }

    // ── 6) 설정 배선 · 버전 ──────────────────────────────
    {
        const std::string settings = ReadSrc("native/src/settings.cpp");
        const std::string dialogs = ReadSrc("native/src/dialogs.cpp");
        const std::string apph = ReadSrc("native/src/app.h");
        const std::string viewcore = ReadSrc("native/src/view_core.h");
        const std::string nativeview = ReadSrc("native/src/native_view.cpp");
        const std::string rc = ReadSrc("native/app.rc");
        Check(settings.find("\"showMemo\"") != std::string::npos &&
                  settings.find("\"memoPosition\"") != std::string::npos,
              "settings.ini 저장·읽기: showMemo · memoPosition");
        Check(settings.find("put(\"showMemo\"") != std::string::npos &&
                  settings.find("memoPosition=") != std::string::npos,
              "SettingsSave 에 showMemo · memoPosition 기록");
        Check(dialogs.find("ID_SET_MEMO_SHOW") != std::string::npos &&
                  dialogs.find("ID_SET_MEMO_POS") != std::string::npos,
              "설정 창에 메모 표시 · 메모 위치 단추");
        Check(dialogs.find("L\"메모 표시\"") != std::string::npos &&
                  dialogs.find("L\"오른쪽 별도 칸\"") != std::string::npos &&
                  dialogs.find("L\"왼쪽\"") != std::string::npos &&
                  dialogs.find("L\"아래쪽\"") != std::string::npos,
              "설정 창 문구 — 메모 표시 · 위치 선택지");
        Check(apph.find("bool showMemo = true;") != std::string::npos &&
                  apph.find("std::string memoPosition = \"tab\";") != std::string::npos,
              "설정 기본값: 메모 표시 true · 위치 tab");
        // v1.0.43 — 버전은 다음 판에서 오른다. 여기서는 "1.0.42 이상"과 app.rc·app.h 가 같은지만 본다.
        const size_t vpos = apph.find("#define DC_APP_VERSION L\"");
        std::string ver;
        if (vpos != std::string::npos) {
            const size_t a = apph.find('"', vpos);
            const size_t b = apph.find('"', a + 1);
            if (a != std::string::npos && b != std::string::npos) ver = apph.substr(a + 1, b - a - 1);
        }
        Check(ver >= "1.0.42" && !ver.empty(), "app.h 버전 1.0.42 이상", ver);
        std::string verRc = ver;   // 1.0.43 → 1,0,43,0 · 1.0.43.0
        std::string verDots = ver;
        std::string verComma;
        if (ver.size() >= 6) {
            verComma = ver.substr(0, 1) + "," + ver.substr(2, 1) + "," + ver.substr(4, 2) + ",0";
        }
        Check(!verComma.empty() && rc.find(verComma) != std::string::npos &&
                  rc.find(verDots + ".0") != std::string::npos,
              "app.rc 버전이 app.h 와 같다(" + verComma + " · " + verDots + ".0)");
        Check(viewcore.find("kPanelMemo") != std::string::npos &&
                  viewcore.find("MemoPosTab") != std::string::npos &&
                  viewcore.find("MemoPosBottom") != std::string::npos,
              "view_core 에 메모 패널·위치");
        Check(nativeview.find("NA_MEMO_ADD") != std::string::npos &&
                  nativeview.find("NA_MEMO_SEARCH") != std::string::npos &&
                  nativeview.find("NA_MEMO_TRASH") != std::string::npos &&
                  nativeview.find("DrawMemoContent") != std::string::npos,
              "native_view 메모 동작·그리기 배선");
        Check(dialogs.find("DialogMemoEdit") != std::string::npos &&
                  dialogs.find("DialogMemoSearch") != std::string::npos &&
                  dialogs.find("DialogMemoTrash") != std::string::npos &&
                  dialogs.find("CopyTextToClipboard") != std::string::npos,
              "메모 보기·수정(복사) · 검색 · 보관함 대화상자");
    }

    std::printf("\nv1.0.42 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
