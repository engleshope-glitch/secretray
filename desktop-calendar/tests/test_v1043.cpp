// v1.0.43 단위 테스트 — 일정 목록에서 바로 완료 체크(토글)
//
//   김진현 님 피클 요청(단톡방 #3437)
//     "일정 완료가 꼭 일정 팝업을 들어가야하네 그거 체크표시 일정목록에서도 되도록 해줘"
//
//   확인하는 것
//     1. 완료 토글 규칙 — done 만 뒤집고 **다른 필드(제목·날짜·반복·모르는 필드·알림)는 그대로**
//     2. 저장·동기화가 팝업(`UpdateEventInDoc` + done)과 **똑같다** — events 배열 결과·`meta.domains.events`
//        스탬프·`meta.updatedAt`·올리기 판단(SYNC_PUSH)·다른 영역(memos·todos) 보존
//     3. 반복 일정의 보이는 회차(localSeries) id 로 와도 머리 일정의 done 만 바뀐다
//     4. 없는 id·빈 id → false, 문서는 한 글자도 안 바뀐다
//     5. 목록 각 줄의 **체크 상자 자리** — 줄 안·시간 열 왼쪽·× 와 겹치지 않음,
//        창 크기 5종 × DPI 96/144 × 글자 100/130 × 패널 배치에서도 그대로
//     6. hit-test 분리 — 체크 상자 = 완료 토글, 줄 본문 = 수정 창, × = 삭제, 줄 밖 = 없음
//     7. 그리기 — 완료 줄은 할 일 체크와 같은 모양(채움+체크), 미완료는 테두리
//     8. 배선 — NA_EVENT_CHECK · 저장/스탬프/dirty/동기화/이벤트 변경 기록 · 팝업을 열지 않음
//     9. v1.0.42 회귀 없음 — 메모 탭·메모 줄·할 일 체크 자리 그대로 · 버전 1.0.43
//
//   g++ -std=c++17 -O2 -o test_v1043 tests/test_v1043.cpp native/src/json.cpp native/src/core.cpp \
//       native/src/holidays.cpp native/src/terms.cpp native/src/lunar.cpp native/src/astro.cpp
#include <cstdio>
#include <fstream>
#include <sstream>
#include <string>
#include <vector>

#include "../native/src/memo_core.h"
#include "../native/src/sync_core.h"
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

static std::string Num(long long v) { return std::to_string(v); }

static std::string ReadSrc(const std::string& rel) {
    std::ifstream f(rel);
    std::stringstream ss;
    ss << f.rdbuf();
    return ss.str();
}

static dc::Json MakeDoc() {
    dc::Json doc = dc::Json::Object();
    doc.set("events", dc::Json::Array());
    doc.set("eventCategories", dc::Json::Array());
    doc.set("todos", dc::Json::Array());
    doc.set("memos", dc::Json::Array());
    dc::Json meta = dc::Json::Object();
    meta.set("createdAt", dc::Json("2026-12-20T00:00:00.000Z"));
    meta.set("updatedAt", dc::Json("2026-12-20T00:00:00.000Z"));
    dc::Json domains = dc::Json::Object();
    domains.set("events", dc::Json("2026-12-20T00:00:00.000Z"));
    domains.set("todos", dc::Json("2026-12-20T00:00:00.000Z"));
    domains.set("memos", dc::Json("2026-12-20T00:00:00.000Z"));
    meta.set("domains", domains);
    doc.set("meta", meta);
    return doc;
}

// 2026-12-29 에 일정 세 건 — 종일 · 시간 · 여러 날
static dc::Json Doc() {
    dc::Json doc = MakeDoc();
    dc::EventInput a;
    a.title = "현장 답사";
    a.date = "2026-12-29";
    a.kind = "work";
    std::string err;
    dc::AddEventToDoc(&doc, a, "2026-12-20T00:00:00.000Z", &err);

    dc::EventInput b;
    b.title = "거래처 미팅";
    b.date = "2026-12-29";
    b.time = "14:00";
    b.endTime = "15:00";
    b.kind = "work";
    b.memo = "계약서 지참";
    b.important = true;
    b.reminder = 30;
    dc::AddEventToDoc(&doc, b, "2026-12-20T00:00:00.000Z", &err);

    dc::EventInput c;
    c.title = "출장";
    c.date = "2026-12-28";
    c.endDate = "2026-12-30";
    c.kind = "personal";
    dc::AddEventToDoc(&doc, c, "2026-12-20T00:00:00.000Z", &err);
    return doc;
}

static std::string IdAt(const dc::Json& doc, size_t i) {
    return doc["events"].at(i)["id"].asString();
}

// events 배열에서 id 로 찾은 일정의 JSON 글자
static std::string EventDump(const dc::Json& doc, const std::string& id) {
    for (const auto& e : doc["events"].items()) {
        if (e["id"].asString() == id) return e.dump();
    }
    return std::string("<없음>");
}

// done 만 빼고 같은가(다른 필드는 한 글자도 안 바뀌었는가)
static std::string DumpWithoutDone(const std::string& eventDump, bool* hasDone) {
    // {"id":"e1","date":"…","done":false,…} — `"done":true`/`"done":false` 한 토막만 뺀다.
    std::string s = eventDump;
    const std::string key = "\"done\":";
    const size_t pos = s.find(key);
    if (hasDone) *hasDone = (pos != std::string::npos);
    if (pos == std::string::npos) return s;
    size_t end = pos + key.size();
    while (end < s.size() && s[end] != ',' && s[end] != '}') end++;
    if (end < s.size() && s[end] == ',') end++;   // 뒤 쉼표까지
    return s.substr(0, pos) + s.substr(end);
}

static bool Inside(const vc::VRect& r, const vc::VRect& outer) {
    if (r.empty()) return false;
    return r.l >= outer.l && r.r <= outer.r && r.t >= outer.t && r.b <= outer.b;
}

static bool Overlap(const vc::VRect& a, const vc::VRect& b) {
    if (a.empty() || b.empty()) return false;
    return a.l < b.r && b.l < a.r && a.t < b.b && b.t < a.b;
}

static vc::Frame Build(const dc::Json& doc, int w, int h, int dpi = 96, int fontScale = 100,
                       const vc::PanelLayout& L = vc::PanelLayout(), bool showMemo = false,
                       int panelTab = 0, const std::string& memoPos = "tab") {
    vc::Frame f;
    vc::FrameInput in;
    in.w = w;
    in.h = h;
    in.dpi = dpi;
    in.fontScale = fontScale;
    in.today = dc::Date{2026, 12, 29};
    in.selected = dc::Date{2026, 12, 29};
    in.showTodos = true;
    in.showMemo = showMemo;
    in.memoPosition = memoPos;
    in.panelTab = panelTab;
    in.layout = L;
    in.doc = &doc;
    vc::BuildFrame(&f, in);
    return f;
}

// ── 1) 완료 토글 규칙 ────────────────────────────────────
static void TestToggleRules() {
    dc::Json doc = Doc();
    const std::string id = IdAt(doc, 0);
    const std::string before = EventDump(doc, id);
    const std::string beforeAll = doc.dump();
    std::vector<std::string> others;
    for (size_t i = 1; i < doc["events"].size(); i++) others.push_back(EventDump(doc, IdAt(doc, i)));

    bool done = false;
    Check(dc::ToggleEventDoneInDoc(&doc, id, "2026-12-29T05:00:00.000Z", &done),
          "목록 체크 토글 — 첫 번째 일정");
    Check(done, "미완료 → 완료");
    bool hadDone = false;
    const std::string after = EventDump(doc, id);
    const std::string afterNoDone = DumpWithoutDone(after, &hadDone);
    bool hadDoneBefore = false;
    Check(hadDone, "토글한 일정에 done 키가 있다");
    Check(afterNoDone == DumpWithoutDone(before, &hadDoneBefore),
          "완료 토글은 done 외 다른 필드를 건드리지 않는다", afterNoDone + " ≠ " + before);

    // 다른 일정·다른 영역은 그대로
    for (size_t i = 1; i < doc["events"].size(); i++) {
        const std::string other = IdAt(doc, i);
        Check(EventDump(doc, other) == others[i - 1],
              "다른 일정은 그대로 (" + other + ")");
    }
    Check(doc.dump().find("\"memos\":[]") != std::string::npos, "memos 영역 보존");

    // 스탬프 — 일정 영역 시각과 문서 시각이 뒤로 가지 않고 오른다
    Check(dc::EventsStamp(doc) == "2026-12-29T05:00:00.000Z", "meta.domains.events 스탬프가 토글 시각",
          dc::EventsStamp(doc));
    Check(doc["meta"]["updatedAt"].asString() == "2026-12-29T05:00:00.000Z",
          "meta.updatedAt 도 토글 시각", doc["meta"]["updatedAt"].asString());

    // 다시 누르면 미완료로 돌아온다
    Check(dc::ToggleEventDoneInDoc(&doc, id, "2026-12-29T05:01:00.000Z", &done), "두 번째 토글");
    Check(!done, "완료 → 미완료");
    bool d1 = false, d2 = false;
    Check(DumpWithoutDone(EventDump(doc, id), &d1) == DumpWithoutDone(DumpWithoutDone(before, &d2), &d2),
          "두 번 토글하면 done 만 원래대로");

    // 팝업도 늘 '지금' 시각을 넘긴다 — 앱은 NowIso 를 넘기고 그 시각이 그대로 일정 영역 스탬프가 된다
    const std::string nativeSrc = ReadSrc("native/src/native_view.cpp");
    Check(nativeSrc.find("const std::string now = dc::NowIso();") != std::string::npos &&
              nativeSrc.find("dc::ToggleEventDoneInDoc(&g_app.doc, id, now") != std::string::npos,
          "앱은 NowIso 를 넘겨 토글한다(팝업 저장과 같은 시각 규칙)");

    // 없는 id · 빈 id
    dc::Json keep = Doc();
    const std::string keepDump = keep.dump();
    Check(!dc::ToggleEventDoneInDoc(&keep, "없는-id", "2026-12-29T05:02:00.000Z", &done),
          "없는 id 는 false");
    Check(!dc::ToggleEventDoneInDoc(&keep, "", "2026-12-29T05:02:00.000Z", &done), "빈 id 는 false");
    Check(keep.dump() == keepDump, "실패하면 문서는 그대로");
    (void)beforeAll;
}

// ── 2) 팝업 저장과 100% 같은 결과 ─────────────────────────
static void TestSameAsPopup() {
    // 같은 문서 두 벌: (가) 목록 체크, (나) 일정 수정 창의 `완료` 체크 저장
    const dc::Json base = Doc();
    dc::Json viaList = base;
    dc::Json viaPopup = base;
    const std::string now = "2026-12-29T06:00:00.000Z";
    const std::string id = IdAt(base, 0);

    bool done = false;
    Check(dc::ToggleEventDoneInDoc(&viaList, id, now, &done), "목록 체크로 완료");
    Check(done, "목록 체크 결과 완료");

    // 팝업이 하는 일 그대로 — 지금 값을 그대로 EventInput 에 옮기고 done 만 참으로
    const dc::Json& src = viaPopup["events"].at(0);
    dc::EventInput in;
    in.title = src["title"].asString();
    in.date = src["date"].asString();
    in.endDate = src["endDate"].asString();
    in.time = src["time"].asString();
    in.endTime = src["endTime"].asString();
    in.kind = src["kind"].asString();
    in.memo = src["memo"].asString();
    in.rrule = src["rrule"].asString();
    in.important = src["important"].asBool();
    in.reminder = dc::NormalizeReminderMinutes(src["reminder"]);
    std::string err;
    Check(dc::UpdateEventInDoc(&viaPopup, id, in, now, true, &err), "팝업 저장(완료) 성공", err);
    Check(viaList["events"].dump() == viaPopup["events"].dump(),
          "목록 체크와 팝업 저장의 events 결과가 같다");

    // 시간·알림·중요·메모가 있는 일정도 같다(두 번째 일정)
    dc::Json l2 = base;
    dc::Json p2 = base;
    const std::string id2 = IdAt(base, 1);
    dc::ToggleEventDoneInDoc(&l2, id2, now, &done);
    const dc::Json& s2 = p2["events"].at(1);
    dc::EventInput in2;
    in2.title = s2["title"].asString();
    in2.date = s2["date"].asString();
    in2.endDate = s2["endDate"].asString();
    in2.time = s2["time"].asString();
    in2.endTime = s2["endTime"].asString();
    in2.kind = s2["kind"].asString();
    in2.memo = s2["memo"].asString();
    in2.rrule = s2["rrule"].asString();
    in2.important = s2["important"].asBool();
    in2.reminder = dc::NormalizeReminderMinutes(s2["reminder"]);
    dc::UpdateEventInDoc(&p2, id2, in2, now, true, &err);
    Check(l2["events"].dump() == p2["events"].dump(),
          "시간·알림·중요가 있는 일정도 팝업 저장과 같다");
    Check(p2["events"].at(1)["reminder"].asInt(-1) == 30, "알림 값이 살아 있다");

    // 올리기 판단 — 서버 문서(옛 사본)에 대해 '이 PC 가 올린다'
    dc::Json remote = base;   // 완료 전 사본
    const std::string remoteStamp = dc::EventsStamp(remote);
    const bool dirty = true;   // NA_EVENT_CHECK 가 docDirty 를 세운다
    Check(dc::DecideSyncPlan(true, dc::EventsStamp(viaList), remoteStamp, dirty, true, true) ==
              dc::SYNC_PUSH,
          "완료 토글 뒤에는 올리기(SYNC_PUSH)로 판단된다");
    // 병합해 올린 문서에 완료가 그대로 남고 다른 영역은 서버 것을 유지
    remote.set("memos", dc::Json::Array());
    dc::Json memosDoc = remote;
    dc::Json m = dc::Json::Object();
    m.set("id", dc::Json("mm_otherdevice"));
    memosDoc["memos"].push(m);
    dc::Json merged = dc::MergeEventsIntoRemote(memosDoc, viaList, dc::EventsStamp(viaList));
    Check(merged["events"].at(0)["done"].asBool(), "올린 문서에 완료 상태가 들어간다");
    Check(merged["memos"].size() == 1 && merged["memos"].at(0)["id"].asString() == "mm_otherdevice",
          "다른 기기의 메모는 올리기에서 살아남는다");
    Check(dc::EventsStamp(merged) == dc::EventsStamp(viaList), "올린 문서의 일정 스탬프가 토글 시각");
}

// ── 3) 반복 일정(localSeries) ────────────────────────────
static void TestSeriesOccurrence() {
    dc::Json doc = MakeDoc();
    dc::EventInput in;
    in.title = "주간 회의";
    in.date = "2026-12-01";
    in.kind = "work";
    in.rrule = "FREQ=WEEKLY;BYDAY=TU";
    std::string err;
    dc::AddEventToDoc(&doc, in, "2026-12-20T00:00:00.000Z", &err);
    const std::string headId = IdAt(doc, 0);

    // 폰·웹이 펼친 보이는 회차(localSeries) 한 건 — 12/29
    dc::Json occ = dc::Json::Object();
    for (const auto& pair : doc["events"].at(0).members()) {
        occ.set(pair.first, pair.second);
    }
    occ.set("id", dc::Json("e_occ1229"));
    occ.set("date", dc::Json("2026-12-29"));
    occ.set("recurring", dc::Json(headId));
    occ.set("localSeries", dc::Json(true));
    doc["events"].push(occ);

    const std::string occBefore = EventDump(doc, "e_occ1229");
    const std::string headBefore = EventDump(doc, headId);
    const size_t countBefore = doc["events"].size();

    bool done = false;
    Check(dc::ToggleEventDoneInDoc(&doc, "e_occ1229", "2026-12-29T07:00:00.000Z", &done),
          "보이는 회차 id 로 완료 토글");
    Check(done, "회차 토글 → 완료");
    Check(doc["events"].size() == countBefore, "회차를 더 만들거나 지우지 않는다");
    Check(EventDump(doc, "e_occ1229") == occBefore, "보이는 회차 사본은 그대로(팝업 저장과 같은 규칙)");
    Check(doc["events"].at(0)["done"].asBool(), "머리 일정의 done 이 바뀐다");
    bool hd = false;
    Check(DumpWithoutDone(EventDump(doc, headId), &hd) == DumpWithoutDone(headBefore, &hd),
          "머리 일정도 done 외에는 그대로");

    // 반복이 없는 일정은 자기 자신이 바뀐다
    dc::Json doc2 = Doc();
    const std::string two = IdAt(doc2, 2);
    Check(dc::ToggleEventDoneInDoc(&doc2, two, "2026-12-29T07:01:00.000Z", &done), "여러 날 일정 토글");
    Check(doc2["events"].at(2)["done"].asBool(), "여러 날 일정 자기 done 이 바뀐다");
}

// ── 4) 목록 체크 상자의 자리 ─────────────────────────────
static void TestRowCheckLayout() {
    const dc::Json doc = Doc();
    struct Size {
        int w, h;
    } sizes[] = {{1400, 900}, {1200, 820}, {1000, 760}, {880, 700}, {760, 660}};
    int combos = 0, rowsSeen = 0;
    for (const auto& sz : sizes) {
        for (int dpi : {96, 144}) {
            for (int fs : {100, 130}) {
                vc::PanelLayout L;
                // 기본 배치 + 목록을 왼쪽·오른쪽으로 옮긴 배치도 함께
                for (int layout = 0; layout < 2; layout++) {
                    if (layout == 1) {
                        L.zone[vc::kPanelList] = vc::ZoneRight;
                        L.zone[vc::kPanelTodo] = vc::ZoneBottom;
                    }
                    const vc::Frame f = Build(doc, sz.w, sz.h, dpi, fs, L);
                    combos++;
                    const std::string tag = " (" + Num(sz.w) + "x" + Num(sz.h) + " dpi" +
                                            Num(dpi) + " fs" + Num(fs) + " L" + Num(layout) + ")";
                    if (!f.listShown || f.rows.empty()) continue;
                    Check(f.listCheckW > 0, "목록 체크 상자 자리 폭이 있다" + tag,
                          Num(f.listCheckW));
                    for (const auto& r : f.rows) {
                        rowsSeen++;
                        Check(Inside(r.check, r.rc), "체크 상자가 줄 안에 있다" + tag);
                        Check(!r.check.empty(), "체크 상자가 비어 있지 않다" + tag);
                        Check(r.check.r <= r.dot.l, "체크 상자가 시간·분류 표시 왼쪽" + tag,
                              Num(r.check.r) + " > " + Num(r.dot.l));
                        Check(!Overlap(r.check, r.del), "체크 상자가 × 와 겹치지 않는다" + tag);
                        Check(r.check.r <= r.rc.l + f.titleX, "체크 상자가 제목 시작보다 왼쪽" + tag);
                        Check(r.check.l >= r.rc.l, "체크 상자가 줄 왼쪽 밖으로 나가지 않는다" + tag);
                        Check(r.check.w() >= vc::DpAt(12, dpi), "체크 상자가 너무 작지 않다" + tag,
                              Num(r.check.w()));
                        Check(r.check.h() >= vc::DpAt(12, dpi), "체크 상자 높이" + tag,
                              Num(r.check.h()));
                        Check(r.check.b <= r.rc.b && r.check.t >= r.rc.t, "체크 상자가 줄 위아래 안" + tag);
                    }
                }
                L = vc::PanelLayout();
            }
        }
    }
    Check(combos >= 40, "많은 창 크기·DPI·글자 크기·배치를 확인했다", Num(combos));
    Check(rowsSeen > 0, "확인한 목록 줄이 있다", Num(rowsSeen));

    // 좁은 목록(분류 이름 자리 0)에서도 체크 상자와 제목이 겹치지 않는다
    vc::PanelLayout narrow;
    narrow.zone[vc::kPanelList] = vc::ZoneRight;
    narrow.zone[vc::kPanelTodo] = vc::ZoneBottom;
    const vc::Frame fn = Build(doc, 760, 660, 96, 100, narrow);
    Check(fn.listPanel.w() > 0 && fn.listPanel.w() <= vc::DpAt(300, 96) && fn.listKindW == 0,
          "좁은 목록 기둥(분류 이름 자리 0)", Num(fn.listPanel.w()));
    for (const auto& r : fn.rows) {
        Check(!Overlap(r.check, r.del), "좁은 목록 — 체크 상자와 × 가 겹치지 않는다");
    }
}

// ── 5) hit-test 분리 ────────────────────────────────────
static void TestHitSplit() {
    dc::Json doc = Doc();
    // 둘째 일정을 완료로 만들어 두고(완료 줄에서도 체크 자리가 그대로인지)
    bool done = false;
    dc::ToggleEventDoneInDoc(&doc, IdAt(doc, 1), "2026-12-29T05:30:00.000Z", &done);
    const vc::Frame f = Build(doc, 1200, 820);
    Check(!f.rows.empty(), "목록에 줄이 있다");

    int checked = 0, bodies = 0, dels = 0, nones = 0;
    for (const auto& r : f.rows) {
        // 체크 상자 가운데 → 완료 토글
        Check(vc::EventRowHitAt(r, r.check.cx(), r.check.cy()) == vc::EventRowHitCheck,
              "체크 상자 가운데는 체크", r.id);
        // 체크 상자 맨 왼쪽 위 모서리(안쪽 1px)
        Check(vc::EventRowHitAt(r, r.check.l, r.check.t) == vc::EventRowHitCheck,
              "체크 상자 모서리도 체크", r.id);
        // 체크 상자 바로 오른쪽(시간 표시 자리) → 본문
        Check(vc::EventRowHitAt(r, r.check.r + 1, r.check.cy()) == vc::EventRowHitBody,
              "체크 상자 오른쪽은 본문", r.id);
        // 제목 자리 → 본문(수정 창)
        Check(vc::EventRowHitAt(r, r.rc.l + f.titleX + 4, r.rc.cy()) == vc::EventRowHitBody,
              "제목 자리는 본문(수정 창)", r.id);
        // 줄 오른쪽 끝(× 옆) → 본문
        Check(vc::EventRowHitAt(r, r.del.l - 3, r.rc.cy()) == vc::EventRowHitBody,
              "× 왼쪽은 본문", r.id);
        // × → 삭제
        Check(vc::EventRowHitAt(r, r.del.cx(), r.del.cy()) == vc::EventRowHitDelete,
              "× 는 삭제", r.id);
        // 줄 위·아래 밖 → 없음
        Check(vc::EventRowHitAt(r, r.rc.l + f.titleX + 4, r.rc.t - 2) == vc::EventRowHitNone,
              "줄 위는 없음", r.id);
        Check(vc::EventRowHitAt(r, r.rc.l + f.titleX + 4, r.rc.b + 2) == vc::EventRowHitNone,
              "줄 아래는 없음", r.id);
        // 체크 상자 왼쪽 바깥(줄 안, 여백 2px 안쪽 자리) → 본문
        if (r.check.l > r.rc.l) {
            Check(vc::EventRowHitAt(r, r.rc.l, r.rc.cy()) == vc::EventRowHitBody,
                  "체크 상자 왼쪽 여백은 본문", r.id);
        }
        if (vc::EventRowHitAt(r, r.check.cx(), r.check.cy()) == vc::EventRowHitCheck) checked++;
        if (vc::EventRowHitAt(r, r.rc.l + f.titleX + 4, r.rc.cy()) == vc::EventRowHitBody) bodies++;
        if (vc::EventRowHitAt(r, r.del.cx(), r.del.cy()) == vc::EventRowHitDelete) dels++;
        if (vc::EventRowHitAt(r, 0, 0) == vc::EventRowHitNone) nones++;
    }
    Check(checked == static_cast<int>(f.rows.size()), "모든 줄에 체크 자리가 있다", Num(checked));
    Check(bodies == static_cast<int>(f.rows.size()), "모든 줄의 본문이 남아 있다", Num(bodies));
    Check(dels == static_cast<int>(f.rows.size()), "모든 줄의 × 가 남아 있다", Num(dels));
    Check(nones == static_cast<int>(f.rows.size()), "줄 밖은 아무 동작도 아니다", Num(nones));

    // 완료된 줄도 체크 자리·제목·done 이 그대로다(그리기 확인용)
    bool doneRowSeen = false;
    for (const auto& r : f.rows) {
        if (!r.done) continue;
        doneRowSeen = true;
        Check(!r.check.empty(), "완료된 줄에도 체크 상자가 있다", r.id);
        Check(vc::EventRowHitAt(r, r.check.cx(), r.check.cy()) == vc::EventRowHitCheck,
              "완료된 줄의 체크 상자도 체크", r.id);
    }
    Check(doneRowSeen, "완료된 줄을 하나 확인했다");

    // 기념일 목록(다가오는 기념일)에도 체크 자리는 같은 규칙으로 잡힌다 — 줄 구조가 같다
    dc::Json ann = MakeDoc();
    dc::EventInput a;
    a.title = "생일";
    a.date = "1990-02-07";
    a.kind = "anniversary";
    a.rrule = "FREQ=YEARLY";
    std::string err;
    dc::AddEventToDoc(&ann, a, "2026-12-20T00:00:00.000Z", &err);
    const vc::Frame fa = Build(ann, 1200, 820);
    for (const auto& r : fa.rows) {
        Check(!r.check.empty() && Inside(r.check, r.rc), "기념일 목록 줄에도 체크 상자", r.id);
        Check(vc::EventRowHitAt(r, r.check.cx(), r.check.cy()) == vc::EventRowHitCheck,
              "기념일 목록 체크 자리", r.id);
    }
}

// ── 6) 그리기·배선 ──────────────────────────────────────
static void TestWiring() {
    const std::string apph = ReadSrc("native/src/app.h");
    const std::string viewcore = ReadSrc("native/src/view_core.h");
    const std::string nativeview = ReadSrc("native/src/native_view.cpp");
    const std::string sync = ReadSrc("native/src/sync_core.h");
    const std::string rc = ReadSrc("native/app.rc");

    Check(apph.find("NA_EVENT_CHECK") != std::string::npos, "app.h 에 NA_EVENT_CHECK 동작");
    // v1.0.44 — 버전은 다음 판에서 오른다. 여기서는 "1.0.43 이상"과 app.rc·app.h 가 같은지만 본다.
    const size_t vpos = apph.find("#define DC_APP_VERSION L\"");
    std::string ver;
    if (vpos != std::string::npos) {
        const size_t a = apph.find('"', vpos);
        const size_t b = apph.find('"', a + 1);
        if (a != std::string::npos && b != std::string::npos) ver = apph.substr(a + 1, b - a - 1);
    }
    Check(ver >= "1.0.43" && !ver.empty(), "app.h 버전 1.0.43 이상", ver);
    std::string verComma;
    if (ver.size() >= 6) {
        verComma = ver.substr(0, 1) + "," + ver.substr(2, 1) + "," + ver.substr(4, 2) + ",0";
    }
    Check(!verComma.empty() && rc.find(verComma) != std::string::npos &&
              rc.find(ver + ".0") != std::string::npos,
          "app.rc 버전이 app.h 와 같다(" + verComma + " · " + ver + ".0)");
    Check(rc.find("1,0,42,0") == std::string::npos, "app.rc 에 예전 버전이 남지 않았다");

    Check(sync.find("ToggleEventDoneInDoc") != std::string::npos,
          "sync_core 에 완료 토글 함수");
    Check(sync.find("localSeries") != std::string::npos &&
              sync.find("ToggleEventDoneInDoc") < sync.find("EventSignatureOfJson"),
          "토글 함수가 localSeries 규칙을 쓴다");
    Check(viewcore.find("VRect check;") != std::string::npos, "Row 에 체크 상자 자리");
    Check(viewcore.find("EventRowHitCheck") != std::string::npos &&
              viewcore.find("EventRowHitAt") != std::string::npos,
          "view_core 에 hit-test 판정 함수");
    Check(viewcore.find("listCheckW") != std::string::npos, "목록 체크 상자 자리 폭");

    // hit-test 배선 — 체크 상자를 본문·× 보다 **뒤에** 넣어 먼저 잡히게
    const size_t rowHot = nativeview.find("for (const auto& r : g_frame.rows)");
    Check(rowHot != std::string::npos, "목록 줄 hit-test 자리");
    if (rowHot != std::string::npos) {
        const std::string block = nativeview.substr(rowHot, 1200);
        const size_t body = block.find("NA_EVENT, r.id");
        const size_t del = block.find("NA_DELETE, r.id");
        const size_t chk = block.find("NA_EVENT_CHECK");
        Check(body != std::string::npos && del != std::string::npos && chk != std::string::npos,
              "목록 줄에 본문·×·체크 hit-test 가 모두 있다");
        Check(chk > body && chk > del,
              "체크 상자를 마지막에 넣어 본문·× 보다 먼저 잡힌다");
        Check(block.find("r.check") != std::string::npos, "체크 상자 사각형으로 hit-test");
    }

    // 그리기 — 완료 줄은 할 일 체크와 같은 모양
    const size_t draw = nativeview.find("// v1.0.43 — 완료 체크 상자: 할 일 체크와 같은 모양");
    Check(draw != std::string::npos, "목록 줄에 체크 상자를 그린다");
    if (draw != std::string::npos) {
        const std::string block = nativeview.substr(draw, 900);
        Check(block.find("DrawTodoCheck") != std::string::npos, "완료면 체크 획을 그린다");
        Check(block.find("FillRoundRectC") != std::string::npos, "완료면 채운 네모");
        Check(block.find("StrokeRoundRectC") != std::string::npos, "미완료면 테두리 네모");
    }

    // 동작 — 저장·스탬프·변경 표시·동기화·이벤트 변경 기록, 그리고 팝업을 열지 않는다
    const size_t act = nativeview.find("case NA_EVENT_CHECK:");
    Check(act != std::string::npos, "NA_EVENT_CHECK 동작 처리");
    if (act != std::string::npos) {
        const size_t next = nativeview.find("case NA_", act + 10);
        const std::string block = nativeview.substr(act, next == std::string::npos ? 1500 : next - act);
        Check(block.find("ToggleEventDoneInDoc") != std::string::npos, "토글 함수를 부른다");
        Check(block.find("StoreSaveDoc()") != std::string::npos, "로컬 저장(StoreSaveDoc)");
        Check(block.find("g_app.docDirty = true") != std::string::npos, "dirty 표시");
        Check(block.find("g_app.docRevision += 1") != std::string::npos, "화면 다시 그리기 표시");
        Check(block.find("dc::EventsStamp(g_app.doc)") != std::string::npos, "일정 스탬프 갱신");
        Check(block.find("EventChangeNote(id)") != std::string::npos, "이 PC 에서 고친 일정 기록");
        Check(block.find("SyncStart(false)") != std::string::npos, "바로 동기화");
        Check(block.find("NativeRefreshEvents()") != std::string::npos, "목록 다시 계산");
        Check(block.find("DialogEventEdit") == std::string::npos, "체크 상자는 일정 팝업을 열지 않는다");
        Check(block.find("SetStatus") != std::string::npos, "완료/취소 안내 한 줄");
    }
    // 팝업 저장 쪽 규칙도 그대로다(회귀)
    const std::string dialogs = ReadSrc("native/src/dialogs.cpp");
    Check(dialogs.find("dc::UpdateEventInDoc(&g_app.doc, g_add->editId, in, now, done, &error)") !=
              std::string::npos,
          "일정 팝업의 완료 저장 경로는 그대로");
    // 창을 여는 동작 이름표에 넣지 않는다(로그에 '창'으로 남지 않게)
    const size_t names = nativeview.find("const wchar_t* ActionName(int action)");
    if (names != std::string::npos) {
        const std::string block = nativeview.substr(names, 900);
        Check(block.find("NA_EVENT_CHECK") == std::string::npos,
              "ActionName 에는 넣지 않는다(창을 열지 않으므로)");
    }
}

// ── 7) v1.0.42 회귀 없음 ────────────────────────────────
static void TestRegression() {
    dc::Json doc = Doc();
    dc::MemoInput mi;
    mi.title = "메모";
    mi.body = "본문";
    std::string err;
    dc::AddMemoToDoc(&doc, mi, "2026-12-29T01:00:00.000Z", &err);
    dc::TodoInput ti;
    ti.text = "할 일";
    ti.kind = "work";
    dc::AddTodoToDoc(&doc, ti, "2026-12-29T01:00:00.000Z", &err);

    const vc::Frame tabTodo = Build(doc, 1200, 820, 96, 100, vc::PanelLayout(), true, 0);
    const vc::Frame tabMemo = Build(doc, 1200, 820, 96, 100, vc::PanelLayout(), true, 1);
    Check(tabTodo.todoShown && !tabTodo.panelTabMemo, "v1.0.42 — 할 일 탭 그대로");
    Check(tabMemo.panelTabMemo && !tabMemo.memoRows.empty(), "v1.0.42 — 메모 탭·메모 줄 그대로");
    Check(!tabTodo.todoRows.empty(), "v1.0.42 — 할 일 줄 그대로");
    for (const auto& t : tabTodo.todoRows) {
        Check(!t.box.empty() && Inside(t.box, t.rc), "할 일 체크 자리 그대로", t.id);
    }
    // 메모 탭에서도 목록 줄의 체크 상자가 살아 있다
    for (const auto& r : tabMemo.rows) {
        Check(!r.check.empty(), "메모 탭에서도 일정 목록 체크 상자", r.id);
    }
    // 메모 위치 네 가지 모두 목록 체크 상자가 그대로
    for (const char* pos : {"tab", "right", "left", "bottom"}) {
        const vc::Frame f = Build(doc, 1200, 820, 96, 100, vc::PanelLayout(), true, 1, pos);
        for (const auto& r : f.rows) {
            Check(Inside(r.check, r.rc), std::string("메모 위치 ") + pos + " — 체크 상자 줄 안", r.id);
        }
        Check(!f.memoRows.empty(), std::string("메모 위치 ") + pos + " — 메모 목록 그대로");
    }
    // 일정 목록의 완료 표시(취소선)는 그대로 그 정보를 들고 있다
    dc::Json doneDoc = Doc();
    bool done = false;
    dc::ToggleEventDoneInDoc(&doneDoc, IdAt(doneDoc, 0), "2026-12-29T05:00:00.000Z", &done);
    const vc::Frame f = Build(doneDoc, 1200, 820);
    bool seen = false;
    for (const auto& r : f.rows) {
        if (r.id == IdAt(doneDoc, 0)) {
            seen = true;
            Check(r.done, "토글한 일정 줄이 done 으로 그려진다");
        }
    }
    Check(seen, "토글한 일정 줄이 목록에 있다");
    // 토글한 뒤에도 목록 건수·줄 수가 그대로
    Check(f.listTotal == 3, "목록 건수 그대로", Num(f.listTotal));
}

int main() {
    TestToggleRules();
    TestSameAsPopup();
    TestSeriesOccurrence();
    TestRowCheckLayout();
    TestHitSplit();
    TestWiring();
    TestRegression();
    std::printf("\nv1.0.43 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
