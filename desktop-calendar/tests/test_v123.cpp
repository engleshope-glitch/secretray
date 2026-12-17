// v1.0.23 단위 테스트 — ① 시각이 같아도 내용이 다르면 서버 것을 받는가 ② id 충돌에서 폰이 고친
//                         내용을 살리는가 ③ 문서 진단(기념일·회차·tombstone·날짜형식)
//                        ④ 기념일 칩을 고르면 '다가오는 기념일' 목록이 서는가
//
//   실기기(2026-12-08 · 김진현 님 PC) 로그에서 나온 것들을 숫자로 다시 확인한다.
//     · 13:46~13:49 여덟 번 `동기화 완료: 이미 최신입니다` — 양쪽 `meta.domains.events` 가 같았다.
//     · 13:46:35 올리기 `events 125건 · 서버에서 0건 유지`.
//     · 폰 12월 24건 vs PC 12월 20건 — 4건이 화면에 없었다.
//   그래서 v1.0.23 은 ⑴ 시각이 같아도 **내용**을 비교하고 ⑵ id 가 겹칠 때 **이 PC 에서 고친 것만**
//   이기게 하고 ⑶ 로그에 내용 진단을 남긴다.
//
//   g++ -std=c++17 -O2 -o test_v123 tests/test_v123.cpp native/src/core.cpp native/src/json.cpp \
//       native/src/astro.cpp native/src/terms.cpp native/src/lunar.cpp native/src/holidays.cpp
#include <cstdio>
#include <string>
#include <vector>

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

static dc::Json Ev(const char* id, const char* date, const char* title, const char* kind,
                   const char* rrule = "", bool localSeries = false,
                   const char* recurring = "", const char* endDate = "") {
    dc::Json e = dc::Json::Object();
    e.set("id", dc::Json(id));
    e.set("date", dc::Json(date));
    e.set("time", dc::Json(""));
    e.set("endDate", dc::Json(endDate));
    e.set("endTime", dc::Json(""));
    e.set("title", dc::Json(title));
    e.set("kind", dc::Json(kind));
    e.set("memo", dc::Json(""));
    e.set("important", dc::Json(false));
    e.set("done", dc::Json(false));
    e.set("recurring", dc::Json(recurring));
    e.set("googleRecurringId", dc::Json(""));
    e.set("createdAt", dc::Json("2026-01-01T00:00:00.000Z"));
    e.set("googleEventId", dc::Json(""));
    e.set("googleUpdated", dc::Json(""));
    e.set("googleSig", dc::Json(""));
    e.set("rrule", dc::Json(rrule));
    e.set("localSeries", dc::Json(localSeries));
    e.set("googleRruleSig", dc::Json(""));
    e.set("gcalEventType", dc::Json(""));
    return e;
}

static dc::Json Doc(const dc::Json& events, const char* stamp) {
    dc::Json doc = dc::Json::Object();
    doc.set("events", events);
    dc::Json meta = dc::Json::Object();
    meta.set("createdAt", dc::Json("2026-01-01T00:00:00.000Z"));
    meta.set("updatedAt", dc::Json(stamp));
    dc::Json domains = dc::Json::Object();
    domains.set("events", dc::Json(stamp));
    meta.set("domains", domains);
    doc.set("meta", meta);
    doc.set("version", dc::Json("1.16"));
    return doc;
}

static dc::Json Tomb(const char* id) {
    dc::Json t = dc::Json::Object();
    t.set("id", dc::Json(id));
    t.set("at", dc::Json("2026-12-08T00:00:00.000Z"));
    return t;
}

int main() {
    // ── 1) 내용 비교(SameEventsContent) ─────────────────────────────
    {
        dc::Json a = dc::Json::Array();
        a.push(Ev("e1", "2026-12-05", "오마카세", "personal"));
        a.push(Ev("e2", "2026-12-15", "월급", "work"));
        dc::Json b = dc::Json::Array();
        b.push(Ev("e2", "2026-12-15", "월급", "work"));   // 순서만 다르다
        b.push(Ev("e1", "2026-12-05", "오마카세", "personal"));
        Check(dc::SameEventsContent(Doc(a, "S"), Doc(b, "S")),
              "순서만 다르면 같은 내용으로 본다");
        dc::Json c = dc::Json::Array();
        c.push(Ev("e1", "2026-12-05", "오마카세 20만", "personal"));   // 제목이 다르다
        c.push(Ev("e2", "2026-12-15", "월급", "work"));
        Check(!dc::SameEventsContent(Doc(a, "S"), Doc(c, "S")),
              "제목이 다르면 다른 내용으로 본다");
        dc::Json d = dc::Json::Array();
        d.push(Ev("e1", "2026-12-06", "오마카세", "personal"));   // 날짜가 다르다
        d.push(Ev("e2", "2026-12-15", "월급", "work"));
        Check(!dc::SameEventsContent(Doc(a, "S"), Doc(d, "S")),
              "날짜가 다르면 다른 내용으로 본다");
        dc::Json e = dc::Json::Array();
        e.push(Ev("e1", "2026-12-05", "오마카세", "personal"));
        e.push(Ev("e2", "2026-12-15", "월급", "work"));
        e.push(Ev("e3", "2026-12-24", "카드결제금액", "personal"));   // 한 건 더
        Check(!dc::SameEventsContent(Doc(a, "S"), Doc(e, "S")),
              "건수가 다르면 다른 내용으로 본다");
    }

    // ── 2) 동기화 판단 — 시각이 같아도 내용이 다르면 '받기' ─────────────
    {
        const std::string s = "2026-12-08T04:46:35.000Z";
        Check(dc::DecideSyncPlan(true, s, s, false, true, true, true) == dc::SYNC_NOTHING,
              "시각·내용이 모두 같으면 아무것도 하지 않는다");
        Check(dc::DecideSyncPlan(true, s, s, false, true, true, false) == dc::SYNC_ADOPT,
              "시각이 같아도 내용이 다르면 서버 문서를 받는다");
        Check(dc::DecideSyncPlan(true, s, s, true, true, true, false) == dc::SYNC_PUSH,
              "이 PC 에 못 올린 변경이 있으면 올린다(내용이 달라도)");
        Check(dc::DecideSyncPlan(true, "2026-12-08T05:00:00.000Z", s, false, true, true, false) ==
                  dc::SYNC_PUSH,
              "이 PC 시각이 더 최근이고 내용이 다르면 올린다");
        Check(dc::DecideSyncPlan(true, s, "2026-12-08T05:00:00.000Z", false, true, true, false) ==
                  dc::SYNC_ADOPT,
              "서버 시각이 더 최근이면 내용과 무관하게 받는다");
        Check(dc::DecideSyncPlan(false, "", "", false, false, false, false) == dc::SYNC_PUSH,
              "서버에 행이 없으면 올린다");
    }

    // ── 3) id 가 겹칠 때 누가 이기는가 ─────────────────────────────
    {
        dc::Json local = dc::Json::Array();
        local.push(Ev("e1", "2026-12-05", "오마카세", "personal"));
        local.push(Ev("e2", "2026-12-15", "월급", "work"));
        local.push(Ev("e9", "2026-12-30", "이 PC 에서만 만든 것", "work"));
        dc::Json remote = dc::Json::Array();
        remote.push(Ev("e1", "2026-12-06", "오마카세 20만", "personal"));   // 폰에서 옮기고 고침
        remote.push(Ev("e2", "2026-12-15", "월급", "work"));                // 같다
        remote.push(Ev("e7", "2026-12-24", "카드결제금액", "personal"));    // 폰에만 있던 것
        dc::Json tombs = dc::Json::Array();

        // (a) 이 PC 시각이 더 최근 → 예전처럼 이 PC 것이 이긴다
        dc::EventMergeOptions newer;
        newer.localNewer = true;
        dc::EventMergeStat s1;
        dc::Json m1 = dc::MergeEventListById(local, remote, tombs, &s1, newer);
        Check(m1.size() == 4, "합치면 4건", std::to_string(m1.size()));
        Check(s1.local == 3 && s1.keptRemoteOnly == 1,
              "이 PC 것이 이기고 서버에만 있던 1건을 살린다");

        // (b) 시각이 같고 이 PC 에서 고친 기록이 없다 → 서버 내용이 이긴다
        dc::EventMergeOptions same;
        same.localNewer = false;
        dc::EventMergeStat s2;
        dc::Json m2 = dc::MergeEventListById(local, remote, tombs, &s2, same);
        Check(m2.size() == 4, "합치면 4건(중복 없음)", std::to_string(m2.size()));
        Check(s2.tookRemoteNewer == 1, "서버 내용으로 맞춘 1건", std::to_string(s2.tookRemoteNewer));
        Check(s2.keptRemoteOnly == 1, "서버에만 있던 1건 유지");
        bool foundRemoteEdit = false;
        for (const auto& e : m2.items()) {
            if (e["id"].asString() == "e1" && e["date"].asString() == "2026-12-06" &&
                e["title"].asString() == "오마카세 20만")
                foundRemoteEdit = true;
        }
        Check(foundRemoteEdit, "폰에서 옮긴 e1(12/6 오마카세 20만)이 살아남는다");

        // (c) 시각이 같아도 이 PC 에서 고친 id 는 이 PC 것이 이긴다
        std::vector<std::string> changed{"e1"};
        same.changedIds = &changed;
        dc::EventMergeStat s3;
        dc::Json m3 = dc::MergeEventListById(local, remote, tombs, &s3, same);
        bool keptLocalEdit = false;
        for (const auto& e : m3.items()) {
            if (e["id"].asString() == "e1" && e["date"].asString() == "2026-12-05") keptLocalEdit = true;
        }
        Check(keptLocalEdit, "이 PC 에서 고친 e1 은 이 PC 것(12/5)이 이긴다");
        Check(s3.keptLocalSameId == 1, "이 PC 것이 이긴 id 충돌 1건");

        // (d) 지운 표시가 있으면 어느 쪽이든 지운다
        dc::Json tomb2 = dc::Json::Array();
        tomb2.push(Tomb("e7"));
        dc::EventMergeStat s4;
        dc::Json m4 = dc::MergeEventListById(local, remote, tomb2, &s4, same);
        Check(m4.size() == 3, "tombstone 에 있는 서버 일정은 넣지 않는다", std::to_string(m4.size()));
        Check(s4.droppedByTombstone == 1, "tombstone 으로 버린 1건");
    }

    // ── 4) MergeDomainsIntoRemote 가 옵션을 지킨다 ─────────────────
    {
        dc::Json local = Doc(dc::Json::Array(), "2026-12-08T04:46:35.000Z");
        dc::Json le = dc::Json::Array();
        le.push(Ev("e1", "2026-12-05", "오마카세", "personal"));
        local.set("events", le);
        local.set("deletedEvents", dc::Json::Array());
        dc::Json remote = Doc(dc::Json::Array(), "2026-12-08T04:46:35.000Z");
        dc::Json re = dc::Json::Array();
        re.push(Ev("e1", "2026-12-06", "오마카세 20만", "personal"));
        re.push(Ev("e7", "2026-12-24", "카드결제금액", "personal"));
        remote.set("events", re);
        remote.set("deletedEvents", dc::Json::Array());

        dc::DomainPush push;
        push.events = true;
        push.eventsStamp = "2026-12-08T05:00:00.000Z";
        dc::EventMergeStat st;
        dc::EventMergeOptions opt;
        opt.localNewer = false;
        dc::Json merged = dc::MergeDomainsIntoRemote(remote, local, push, &st, opt);
        Check(merged["events"].size() == 2, "올릴 문서에 2건", std::to_string(merged["events"].size()));
        Check(st.tookRemoteNewer == 1, "올릴 때 서버 최신 내용으로 맞춘 1건");
        Check(merged["meta"]["domains"]["events"].asString() == "2026-12-08T05:00:00.000Z",
              "올린 영역 시각이 새 시각으로 바뀐다");
    }

    // ── 5) 문서 진단 ─────────────────────────────────────────
    {
        dc::Json events = dc::Json::Array();
        events.push(Ev("e1", "2026-12-05", "오마카세", "personal"));
        events.push(Ev("e2", "1987-02-07", "생일 축하합니다!", "anniversary"));
        events.push(Ev("e3", "1970-05-15", "할머니생신", "anniversary", "FREQ=YEARLY"));
        events.push(Ev("e4", "2026-03-15", "월급", "work", "FREQ=MONTHLY"));
        events.push(Ev("e5", "2026-04-15", "월급", "work", "", true, "e4"));
        events.push(Ev("e6", "2026-12-31T00:00:00Z", "형식이 이상한 날짜", "work"));
        events.push(Ev("e7", "2026-12-09", "   ", "work"));
        dc::Json doc = Doc(events, "S");
        dc::Json tombs = dc::Json::Array();
        tombs.push(Tomb("e8"));
        doc.set("deletedEvents", tombs);

        dc::DocDiag d = dc::DiagnoseDoc(doc);
        Check(d.total == 7, "전체 7건", std::to_string(d.total));
        Check(d.anniversary == 2, "기념일 2건", std::to_string(d.anniversary));
        Check(d.personal == 1 && d.work == 4, "개인 1 · 업무 4");
        Check(d.withRrule == 2, "반복 머리 2건", std::to_string(d.withRrule));
        Check(d.localSeries == 1, "회차 1건", std::to_string(d.localSeries));
        Check(d.badDate == 1, "날짜형식 이상 1건", std::to_string(d.badDate));
        Check(d.emptyTitle == 1, "제목 없음 1건", std::to_string(d.emptyTitle));
        Check(d.tombstones == 1, "tombstone 1건", std::to_string(d.tombstones));
        Check(d.minYear == 1970 && d.maxYear == 2026, "기간 1970~2026",
              std::to_string(d.minYear) + "~" + std::to_string(d.maxYear));
        const std::string text = dc::DocDiagText(d);
        Check(text.find("기념일 2") != std::string::npos, "진단 글에 기념일 건수가 들어간다", text);
        Check(text.find("tombstone 1") != std::string::npos, "진단 글에 tombstone 이 들어간다");
    }

    // ── 6) 기념일 칩 → '다가오는 기념일' 목록 ──────────────────────
    {
        dc::Json events = dc::Json::Array();
        events.push(Ev("a1", "1987-02-07", "생일 축하합니다!", "anniversary"));      // 반복 없음 → 매년
        events.push(Ev("a2", "1990-04-06", "자기❤️ 생일", "anniversary", "FREQ=YEARLY"));
        events.push(Ev("a3", "1970-05-15", "할머니생신", "anniversary", "FREQ=YEARLY"));
        events.push(Ev("a4", "1960-11-25", "외할아버지 기일", "anniversary", "FREQ=YEARLY"));
        events.push(Ev("w1", "2026-12-15", "월급", "work", "FREQ=MONTHLY"));
        dc::Json doc = Doc(events, "S");

        vc::FrameInput in;
        in.w = 1200;
        in.h = 800;
        in.dpi = 96;
        in.fontScale = 100;
        in.today = dc::Date{2026, 12, 8};
        in.selected = dc::Date{2026, 12, 8};
        in.doc = &doc;
        in.eventFilter = "anniversary";
        in.showTodos = true;
        vc::Frame frame;
        vc::BuildFrame(&frame, in);
        Check(frame.anniversaryList, "기념일 칩을 고르면 다가오는 기념일 목록");
        Check(frame.listTotal == 4, "앞으로 1년 기념일 4건(업무는 빠진다)",
              std::to_string(frame.listTotal));
        Check(frame.headline.find(L"다가오는 기념일") != std::wstring::npos, "머리줄 문구");
        Check(!frame.rows.empty() && frame.rows[0].time.find(L"D-") != std::wstring::npos,
              "첫 줄이 D-day 로 시작한다");
        // 오늘(12/8)부터 가장 가까운 기념일은 2/7 → D-61
        if (!frame.rows.empty()) {
            Check(frame.rows[0].time == L"D-61 · 2.07", "2.07 생일이 D-61",
                  std::string(frame.rows[0].time.begin(), frame.rows[0].time.end()));
        }
        // v1.0.23 — 칩은 폰·웹과 같은 **전체 누계**(기념일 4), 그 달 건수는 제목 아래 따로
        int annChip = -1;
        for (const auto& c : frame.chips) {
            if (c.id == "anniversary") annChip = c.count;
        }
        Check(annChip == 4, "기념일 칩은 전체 누계 4건(12월 0건이 아니다)", std::to_string(annChip));
        // 12월에 보이는 것은 월급(12/15) 하나 — 기념일은 0
        Check(frame.monthCount == 1, "제목 아래 '이 달' 은 12월에 보이는 1건",
              std::to_string(frame.monthCount));
        Check(frame.monthCountLabel == L"이 달 1건", "제목 아래 문구는 '이 달 1건'");

        // 기념일이 아닌 칩에서는 예전처럼 그 날 목록
        vc::FrameInput in2 = in;
        in2.eventFilter = "all";
        vc::Frame f2;
        vc::BuildFrame(&f2, in2);
        Check(!f2.anniversaryList, "'전체' 칩에서는 그 날 목록");
        Check(f2.headline.find(L"12월 8일") != std::wstring::npos, "머리줄이 날짜로 돌아온다");
    }

    // ── 7) 기념일 목록의 정렬·중복 (회차가 이미 있어도 한 번만) ─────────
    {
        dc::Json events = dc::Json::Array();
        events.push(Ev("a1", "1987-02-07", "생일 축하합니다!", "anniversary"));
        // 폰이 만들어 둔 회차(2027-02-07)가 함께 있는 경우
        events.push(Ev("a1_c", "2027-02-07", "생일 축하합니다!", "anniversary", "", true, "a1"));
        dc::Json doc = Doc(events, "S");
        dc::Json tombs = dc::Json::Array();
        doc.set("deletedEvents", tombs);
        vc::FrameInput in;
        in.w = 1200;
        in.h = 800;
        in.dpi = 96;
        in.today = dc::Date{2026, 12, 8};
        in.selected = dc::Date{2026, 12, 8};
        in.doc = &doc;
        in.eventFilter = "anniversary";
        vc::Frame frame;
        vc::BuildFrame(&frame, in);
        Check(frame.listTotal == 1, "회차가 있어도 한 번만 센다", std::to_string(frame.listTotal));
    }

    // ── 8) 분류 칩이 켜지면 그 사실이 화면에 적힌다 (실기기 오해의 직접 원인) ─────
    //   실기기(2026-12-08 13:47:52 스크린샷): `업무 16건` 칩이 채워진 채였고, 그 화면에서
    //   개인 일정이 안 보여 "동기화가 안 됐다"고 판단했다. 데이터는 모두 문서에 있었다.
    {
        dc::Json events = dc::Json::Array();
        events.push(Ev("w1", "2026-12-15", "월급", "work"));
        events.push(Ev("p1", "2026-12-05", "오마카세 예약", "personal"));
        events.push(Ev("p2", "2026-12-24", "카드결제금액확인", "personal"));
        events.push(Ev("p3", "2026-12-08", "승우 저녁", "personal"));
        dc::Json doc = Doc(events, "S");
        doc.set("deletedEvents", dc::Json::Array());
        dc::Json cats = dc::Json::Array();
        const char* ids[3] = {"work", "personal", "anniversary"};
        const char* names[3] = {"업무", "개인", "기념일"};
        for (int i = 0; i < 3; i++) {
            dc::Json c = dc::Json::Object();
            c.set("id", dc::Json(ids[i]));
            c.set("name", dc::Json(names[i]));
            cats.push(c);
        }
        doc.set("eventCategories", cats);

        vc::FrameInput in;
        in.w = 1580;
        in.h = 1023;
        in.dpi = 96;
        in.fontScale = 115;   // 실기기 설정(font=115)
        in.today = dc::Date{2026, 12, 8};
        in.selected = dc::Date{2026, 12, 8};
        in.doc = &doc;
        in.eventFilter = "work";
        in.showTodos = true;
        vc::Frame fw;
        vc::BuildFrame(&fw, in);
        Check(fw.listTotal == 0, "'업무'만 보면 12/8 목록은 비어 있다", std::to_string(fw.listTotal));
        Check(fw.hiddenByFilter == 1, "숨은 개인 일정 1건을 센다", std::to_string(fw.hiddenByFilter));
        Check(fw.filterLabel == L"업무", "고른 분류 이름을 들고 있다");
        Check(fw.headline.find(L"업무만 보는 중") != std::wstring::npos,
              "머리줄에 '업무만 보는 중'이 적힌다");

        vc::FrameInput all = in;
        all.eventFilter = "all";
        vc::Frame fa;
        vc::BuildFrame(&fa, all);
        Check(fa.listTotal == 1, "12/8 전체 목록 1건", std::to_string(fa.listTotal));
        Check(fa.hiddenByFilter == 0, "전체에서는 숨는 일정이 없다");
        Check(fa.headline.find(L"업무만 보는 중") == std::wstring::npos,
              "전체에서는 '만 보는 중'이 붙지 않는다");

        int allC = -1, workC = -1, persC = -1, annC = -1;
        for (const auto& c : fa.chips) {
            if (c.id == "all") allC = c.count;
            if (c.id == "work") workC = c.count;
            if (c.id == "personal") persC = c.count;
            if (c.id == "anniversary") annC = c.count;
        }
        Check(allC == 4 && workC == 1 && persC == 3 && annC == 0,
              "칩 집계 전체 4 · 업무 1 · 개인 3 · 기념일 0",
              std::to_string(allC) + "/" + std::to_string(workC) + "/" + std::to_string(persC) +
                  "/" + std::to_string(annC));

        bool salaryBar = false;
        for (const auto& c : fw.cells) {
            if (dc::FormatIso(c.date) != "2026-12-15") continue;
            salaryBar = !c.bars.empty();
        }
        Check(salaryBar, "'업무' 필터에서 12/15 월급 막대가 보인다");

        // '기념일' 칩 — 12월에는 0건이지만 목록에는 앞으로 1년 기념일이 선다(7)
        dc::Json ann = dc::Json::Array();
        ann.push(Ev("b1", "1987-02-07", "생일 축하합니다!", "anniversary"));
        ann.push(Ev("b2", "1960-11-25", "외할아버지 기일", "anniversary"));
        dc::Json doc2 = Doc(ann, "S");
        doc2.set("deletedEvents", dc::Json::Array());
        doc2.set("eventCategories", cats);
        vc::FrameInput in3 = in;
        in3.doc = &doc2;
        in3.eventFilter = "anniversary";
        vc::Frame fann;
        vc::BuildFrame(&fann, in3);
        Check(fann.anniversaryList, "기념일 칩 → 다가오는 기념일 목록");
        Check(fann.listTotal == 2, "앞으로 1년 기념일 2건", std::to_string(fann.listTotal));
        Check(fann.rows.size() == 2 && fann.rows[0].time == L"D-61 · 2.07",
              "가장 가까운 기념일이 D-61 · 2.07");
    }

    std::printf("\nv1.0.23 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
