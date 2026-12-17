// v1.0.11 단위 테스트 — Linux 에서 실행 (Win32 없이 계산만 확인)
//
//   A. JSON      : 서버 문서를 손실 없이 읽고 쓰는가(다른 영역 보존의 전제)
//   B. 캔버스     : 미리 곱한 알파 합성·둥근 모서리·최소 알파(클릭 통과 방지)
//   C. 일정 계산  : 다일/종일 Pill · 시간 세로막대 · 반복 · 오늘/완료
//   D. 삭제       : tombstone 으로 지우고, 서버에서 되살아나지 않게 거르는가
//   E. 병합       : events 만 갈아 끼우고 todos·memos·ledger·eventCategories 는 그대로인가
//   F. 동기화 판단 : 누가 더 최근인가
//
//   g++ -std=c++17 -O2 -o test_native tests/test_native.cpp native/src/json.cpp native/src/core.cpp
#include <cstdio>
#include <string>
#include <vector>

#include "../native/src/canvas_core.h"
#include "../native/src/json.h"
#include "../native/src/sync_core.h"

using namespace dc;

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

static Json MakeEvent(const std::string& id, const std::string& date, const std::string& endDate,
                      const std::string& time, const std::string& title, const std::string& kind,
                      bool done = false, const std::string& rrule = "") {
    Json e = Json::Object();
    e.set("id", Json(id));
    e.set("date", Json(date));
    e.set("endDate", Json(endDate));
    e.set("time", Json(time));
    e.set("title", Json(title));
    e.set("kind", Json(kind));
    e.set("done", Json(done));
    e.set("rrule", Json(rrule));
    return e;
}

static Json MakeDoc() {
    Json doc = Json::Object();
    doc.set("version", Json("1.15"));
    Json events = Json::Array();
    events.push(MakeEvent("ev1", "2026-12-04", "", "09:00", "업무 회의", "work"));
    events.push(MakeEvent("ev2", "2026-12-03", "2026-12-05", "", "워크숍", "personal"));
    events.push(MakeEvent("ev3", "2026-12-04", "", "", "종일 행사", "anniversary"));
    events.push(MakeEvent("ev4", "2026-12-04", "", "", "끝난 일", "work", true));
    events.push(MakeEvent("ev5", "2026-01-06", "", "", "매주 화요일", "work", false,
                          "FREQ=WEEKLY;BYDAY=TU"));
    doc.set("events", events);
    Json cats = Json::Array();
    Json c1 = Json::Object();
    c1.set("id", Json("work"));
    c1.set("name", Json("업무"));
    c1.set("color", Json("blue"));
    cats.push(c1);
    doc.set("eventCategories", cats);
    Json meta = Json::Object();
    meta.set("createdAt", Json("2026-12-01T00:00:00.000Z"));
    meta.set("updatedAt", Json("2026-12-04T10:00:00.000Z"));
    Json domains = Json::Object();
    domains.set("events", Json("2026-12-04T10:00:00.000Z"));
    meta.set("domains", domains);
    doc.set("meta", meta);
    return doc;
}

int main() {
    // ══════════════════════════════════════════════════════════
    // A. JSON
    // ══════════════════════════════════════════════════════════
    {
        std::string text =
            "{\"events\":[{\"id\":\"ev1\",\"title\":\"회의 — 중요\",\"done\":true,\"n\":3}],"
            "\"todos\":[{\"id\":\"t1\",\"title\":\"장보기\"}],"
            "\"ledger\":{\"items\":[{\"amount\":1200}]},"
            "\"memos\":\"줄\\n바꿈\",\"empty\":null}";
        bool ok = false;
        Json j = Json::Parse(text, &ok);
        Check(ok, "JSON: 서버 문서를 읽는다");
        Check(j["events"].size() == 1, "JSON: 배열 크기");
        Check(j["events"].at(0)["title"].asString() == "회의 — 중요", "JSON: 한글 문자열",
              j["events"].at(0)["title"].asString());
        Check(j["events"].at(0)["done"].asBool(), "JSON: 참/거짓");
        Check(j["events"].at(0)["n"].asInt() == 3, "JSON: 숫자");
        Check(j["todos"].at(0)["title"].asString() == "장보기", "JSON: 다른 영역(todos) 보존");
        Check(j["ledger"]["items"].at(0)["amount"].asInt() == 1200, "JSON: 중첩 숫자");
        Check(j["memos"].asString() == "줄\n바꿈", "JSON: 이스케이프된 줄바꿈");
        Check(j["empty"].isNull(), "JSON: null");

        std::string dumped = j.dump();
        bool ok2 = false;
        Json back = Json::Parse(dumped, &ok2);
        Check(ok2, "JSON: 다시 읽힌다(dump 왕복)");
        Check(back["todos"].at(0)["title"].asString() == "장보기", "JSON: 왕복해도 todos 그대로");
        Check(back["events"].at(0)["title"].asString() == "회의 — 중요", "JSON: 왕복해도 한글 그대로");

        bool okBad = true;
        Json bad = Json::Parse("{\"a\":}", &okBad);
        Check(!okBad, "JSON: 깨진 문서는 실패로 알린다", std::to_string(okBad));
        (void)bad;

        bool okU = false;
        Json u = Json::Parse("\"\\ud55c\\uae00\"", &okU);
        Check(okU && u.asString() == "한글", "JSON: \\u 이스케이프를 UTF-8 로", u.asString());
        Check(JsonEscape("a\"b\\c\n") == "a\\\"b\\\\c\\n", "JSON: 쓰기 이스케이프", JsonEscape("a\"b\\c\n"));
    }

    // ══════════════════════════════════════════════════════════
    // B. 캔버스(퍼픽셀 알파)
    // ══════════════════════════════════════════════════════════
    {
        unsigned char px[4] = {0, 0, 0, 0};
        BlendPixel(px, Rgb(255, 255, 255), 1.0, 1.0);
        Check(px[0] == 255 && px[1] == 255 && px[2] == 255 && px[3] == 255,
              "CANVAS: 불투명 흰색을 투명 위에 얹으면 흰색 255");

        unsigned char px2[4] = {0, 0, 0, 0};
        BlendPixel(px2, Rgb(0, 0, 0), 0.5, 1.0);
        Check(px2[3] >= 127 && px2[3] <= 128, "CANVAS: 알파 50%", std::to_string(px2[3]));
        Check(px2[0] == 0 && px2[1] == 0 && px2[2] == 0, "CANVAS: 미리 곱한 검정은 0");

        // 투명도 0 이면 배경이 남지 않는다 — v1.0.10 이 실패했던 지점
        unsigned char px3[4] = {0, 0, 0, 0};
        BlendPixel(px3, Rgb(17, 23, 38), 0.0, 1.0);
        Check(px3[3] == 0, "CANVAS: 투명도 0% → 알파 0", std::to_string(px3[3]));

        // 둥근 모서리 — 가운데 1, 바깥 0, 모서리는 그 사이
        Check(RoundRectCoverage(50, 50, 0, 0, 100, 100, 14) == 1.0, "CANVAS: 둥근 사각형 안쪽");
        Check(RoundRectCoverage(-1, 50, 0, 0, 100, 100, 14) == 0.0, "CANVAS: 바깥은 0");
        Check(RoundRectCoverage(0.2, 0.2, 0, 0, 100, 100, 14) == 0.0, "CANVAS: 모서리 밖은 0");
        // 모서리 호를 지나는 픽셀은 0 과 1 사이(부드러운 가장자리)
        double partial = -1.0;
        for (int x = 0; x < 20; x++) {
            double cov = RoundRectCoverage(x, 0, 0, 0, 100, 100, 14);
            if (cov > 0.0 && cov < 1.0) partial = cov;
        }
        Check(partial > 0.0 && partial < 1.0, "CANVAS: 모서리는 부드럽게(0~1)", std::to_string(partial));

        // 최소 알파 — 알파 0 픽셀은 Windows 가 클릭을 뒤로 통과시킨다
        unsigned char buf[4 * 4] = {0};
        int changed = EnforceMinAlpha(buf, 2, 2, 8, 1);
        Check(changed == 4, "CANVAS: 알파 0 픽셀을 알파 1로(클릭 유지)", std::to_string(changed));
        Check(buf[3] == 1 && buf[7] == 1, "CANVAS: 최소 알파 1");
        // 미리 곱한 값의 불변식: 색 <= 알파
        bool invariant = true;
        for (int i = 0; i < 4; i++) {
            if (buf[i * 4 + 0] > buf[i * 4 + 3] || buf[i * 4 + 1] > buf[i * 4 + 3] ||
                buf[i * 4 + 2] > buf[i * 4 + 3]) {
                invariant = false;
            }
        }
        Check(invariant, "CANVAS: 색 ≤ 알파(미리 곱한 값의 불변식)");

        // 알파 통계 — 진단 로그에 쓰는 값
        unsigned char stat[4 * 4] = {0};
        stat[3] = 255;
        stat[4 * 3 + 3] = 0;
        AlphaStats s = AnalyzeAlpha(stat, 2, 2, 8);
        Check(s.minA == 0 && s.maxA == 255, "CANVAS: 알파 최소/최대", std::to_string(s.minA) + "/" + std::to_string(s.maxA));
        Check(s.transparentPermille == 750, "CANVAS: 거의 투명한 픽셀 비율", std::to_string(s.transparentPermille));

        // 늘리기 — 알파가 그대로 따라온다
        unsigned char src[8] = {1, 2, 3, 4, 5, 6, 7, 8};
        unsigned char dst[32] = {0};
        ScalePremultipliedNearest(src, 2, 1, 8, dst, 4, 1, 16);
        Check(dst[3] == 4 && dst[7] == 4 && dst[11] == 8 && dst[15] == 8,
              "CANVAS: 늘리기에서 알파 유지");
    }

    // ══════════════════════════════════════════════════════════
    // C. 일정 계산
    // ══════════════════════════════════════════════════════════
    {
        Check(IsIsoDate("2026-12-04"), "EVENT: 날짜 형식");
        Check(!IsIsoDate("2026-13-04") && !IsIsoDate("2026-2-4"), "EVENT: 잘못된 날짜");
        Check(IsTimeText("09:30") && !IsTimeText("9:30") && !IsTimeText("24:00"), "EVENT: 시간 형식");
        Check(CleanTitle("  제목   입니다 \n") == "제목 입니다", "EVENT: 제목 공백 정리",
              CleanTitle("  제목   입니다 \n"));

        Json doc = MakeDoc();
        std::vector<EventView> day = EventsOnDay(doc, ParseIso("2026-12-04"));
        // ev1(09:00) · ev2(다일) · ev3(종일) · ev4(완료) = 4건 (+반복 없음)
        Check(day.size() == 4, "EVENT: 12/4 일정 4건", std::to_string(day.size()));
        const EventView* timed = nullptr;
        const EventView* multi = nullptr;
        const EventView* allday = nullptr;
        const EventView* done = nullptr;
        for (const auto& v : day) {
            if (v.id == "ev1") timed = &v;
            if (v.id == "ev2") multi = &v;
            if (v.id == "ev3") allday = &v;
            if (v.id == "ev4") done = &v;
        }
        Check(timed && timed->timed && !timed->multiDay, "EVENT: 1일 시간 일정 → 세로 막대");
        Check(multi && multi->multiDay, "EVENT: 다일 일정 → Pill");
        Check(allday && !allday->timed && !allday->multiDay, "EVENT: 1일 종일 → Pill");
        Check(done && done->done, "EVENT: 완료 표시");
        Check(!day.empty() && day.front().time.empty(), "EVENT: 시간 없는 일정이 먼저 정렬");

        // 다일 일정은 기간 안의 모든 날에 나온다
        std::vector<EventView> d5 = EventsOnDay(doc, ParseIso("2026-12-05"));
        bool hasMulti = false;
        for (const auto& v : d5) {
            if (v.id == "ev2") hasMulti = true;
        }
        Check(hasMulti, "EVENT: 다일 일정이 마지막 날에도 보인다");
        std::vector<EventView> d6 = EventsOnDay(doc, ParseIso("2026-12-06"));
        bool hasMulti6 = false;
        for (const auto& v : d6) {
            if (v.id == "ev2") hasMulti6 = true;
        }
        Check(!hasMulti6, "EVENT: 기간이 끝나면 보이지 않는다");

        // 반복 — 매주 화요일
        std::vector<EventView> tue = EventsOnDay(doc, ParseIso("2026-12-01"));
        bool weekly = false;
        for (const auto& v : tue) {
            if (v.id == "ev5") weekly = true;
        }
        Check(weekly, "EVENT: 매주 화요일 반복이 12/1(화)에 나온다");
        std::vector<EventView> wed = EventsOnDay(doc, ParseIso("2026-12-02"));
        bool weeklyWed = false;
        for (const auto& v : wed) {
            if (v.id == "ev5") weeklyWed = true;
        }
        Check(!weeklyWed, "EVENT: 수요일에는 나오지 않는다");

        // 격자 범위 계산 — 42칸(6주)
        std::vector<EventView> grid = BuildEventViews(doc, ParseIso("2026-11-29"), ParseIso("2027-01-09"));
        Check(grid.size() >= 4, "EVENT: 격자 범위로 한 번에 계산", std::to_string(grid.size()));

        // 반복 규칙 자체
        Rrule r = ParseRrule("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE");
        Check(r.active && r.interval == 2 && r.byday.size() == 2, "RRULE: 격주 월·수");
        Date start = ParseIso("2026-12-07");   // 월
        Check(RruleOccursOn(start, r, ParseIso("2026-12-09")), "RRULE: 같은 주 수요일은 회차");
        Check(!RruleOccursOn(start, r, ParseIso("2026-12-16")), "RRULE: 다음 주는 건너뛴다(격주)");
        Check(RruleOccursOn(start, r, ParseIso("2026-12-21")), "RRULE: 2주 뒤 월요일은 회차");
        Rrule ru = ParseRrule("FREQ=DAILY;UNTIL=20261210");
        Check(ru.until == "2026-12-10", "RRULE: UNTIL 날짜", ru.until);
        Check(!RruleOccursOn(ParseIso("2026-12-01"), ru, ParseIso("2026-12-11")), "RRULE: UNTIL 이후 제외");
        Rrule rc = ParseRrule("FREQ=DAILY;COUNT=3");
        Check(RruleOccursOn(ParseIso("2026-12-01"), rc, ParseIso("2026-12-03")), "RRULE: COUNT 안쪽");
        Check(!RruleOccursOn(ParseIso("2026-12-01"), rc, ParseIso("2026-12-04")), "RRULE: COUNT 넘으면 제외");
        Rrule rm = ParseRrule("FREQ=MONTHLY");
        Check(RruleOccursOn(ParseIso("2026-01-15"), rm, ParseIso("2026-12-15")), "RRULE: 매월 같은 날");
        Check(!RruleOccursOn(ParseIso("2026-01-15"), rm, ParseIso("2026-12-16")), "RRULE: 매월 다른 날 제외");
    }

    // ══════════════════════════════════════════════════════════
    // D. 추가 · 삭제(tombstone)
    // ══════════════════════════════════════════════════════════
    {
        Json doc = MakeDoc();
        EventInput in;
        in.title = "  새 일정  ";
        in.date = "2026-12-10";
        in.endDate = "2026-12-11";
        in.time = "14:00";
        in.kind = "work";
        std::string err;
        Check(AddEventToDoc(&doc, in, "2026-12-04T12:00:00.000Z", &err), "ADD: 일정을 넣는다", err);
        Check(doc["events"].size() == 6, "ADD: events +1");
        std::string addedId;
        {
            const Json& added = doc["events"].at(doc["events"].size() - 1);
            Check(added["title"].asString() == "새 일정", "ADD: 제목 공백 정리", added["title"].asString());
            Check(added["endDate"].asString() == "2026-12-11", "ADD: 종료 날짜");
            Check(added["time"].asString() == "14:00", "ADD: 시간");
            Check(!added["createdAt"].asString().empty(), "ADD: 만든 시각 남김");
            addedId = added["id"].asString();
        }

        EventInput bad;
        bad.title = "   ";
        bad.date = "2026-12-10";
        Check(!AddEventToDoc(&doc, bad, "x", &err), "ADD: 빈 제목은 거절");
        EventInput bad2;
        bad2.title = "제목";
        bad2.date = "2026-12-32";
        Check(!AddEventToDoc(&doc, bad2, "x", &err), "ADD: 잘못된 날짜는 거절");

        std::string id = addedId;
        Check(DeleteEventFromDoc(&doc, id, "2026-12-04T13:00:00.000Z"), "DELETE: 일정을 지운다");
        Check(doc["events"].size() == 5, "DELETE: events -1");
        Check(IsDeleted(doc, id), "DELETE: tombstone 을 남긴다");

        // 다른 기기가 예전 목록을 그대로 올려도 지운 일정은 다시 살아나지 않는다
        Json pushed = EventsWithoutTombstones(doc);
        bool resurrect = false;
        for (const auto& e : pushed.items()) {
            if (e["id"].asString() == id) resurrect = true;
        }
        Check(!resurrect, "DELETE: 올리기 직전에 걸러 낸다(되살아나지 않음)");

        // 서버가 그 일정을 다시 보내 와도 받지 않는다
        Json remote = MakeDoc();
        Json extra = MakeEvent(id, "2026-12-10", "", "", "되살아난 일정", "work");
        remote["events"].push(extra);
        int dropped = AdoptRemoteEvents(&doc, remote);
        Check(dropped == 1, "DELETE: 서버에서 되살아난 1건을 버린다", std::to_string(dropped));
        bool stillThere = false;
        for (const auto& e : doc["events"].items()) {
            if (e["id"].asString() == id) stillThere = true;
        }
        Check(!stillThere, "DELETE: 내려받아도 지운 일정은 없다");
    }

    // ══════════════════════════════════════════════════════════
    // E. 병합 — events 만, 다른 영역은 그대로
    // ══════════════════════════════════════════════════════════
    {
        Json remote = Json::Object();
        Json todos = Json::Array();
        Json t = Json::Object();
        t.set("id", Json("t1"));
        t.set("title", Json("할 일은 건드리지 않는다"));
        todos.push(t);
        remote.set("todos", todos);
        Json memos = Json::Array();
        Json m = Json::Object();
        m.set("id", Json("m1"));
        m.set("text", Json("메모도 그대로"));
        memos.push(m);
        remote.set("memos", memos);
        Json ledger = Json::Object();
        ledger.set("total", Json(12345));
        remote.set("ledger", ledger);
        Json cats = Json::Array();
        Json c = Json::Object();
        c.set("id", Json("work"));
        c.set("name", Json("업무"));
        c.set("color", Json("blue"));
        cats.push(c);
        remote.set("eventCategories", cats);
        Json meta = Json::Object();
        Json domains = Json::Object();
        domains.set("events", Json("2026-12-03T00:00:00.000Z"));
        meta.set("domains", domains);
        remote.set("meta", meta);
        Json remoteEvents = Json::Array();
        remoteEvents.push(MakeEvent("r1", "2026-12-01", "", "", "서버 일정", "work"));
        remote.set("events", remoteEvents);

        Json local = MakeDoc();
        std::string id = local["events"].at(0)["id"].asString();
        DeleteEventFromDoc(&local, id, "2026-12-04T14:00:00.000Z");

        Json merged = MergeEventsIntoRemote(remote, local, "2026-12-04T15:00:00.000Z");
        Check(merged["todos"].at(0)["title"].asString() == "할 일은 건드리지 않는다",
              "MERGE: todos 보존");
        Check(merged["memos"].at(0)["text"].asString() == "메모도 그대로", "MERGE: memos 보존");
        Check(merged["ledger"]["total"].asInt() == 12345, "MERGE: ledger 보존");
        Check(merged["eventCategories"].at(0)["color"].asString() == "blue",
              "MERGE: eventCategories 보존");
        Check(merged["events"].size() == 4, "MERGE: events 는 이 PC 것(지운 1건 제외)",
              std::to_string(merged["events"].size()));
        Check(EventsStamp(merged) == "2026-12-04T15:00:00.000Z", "MERGE: events 수정 시각 갱신");
        bool keptDeleted = false;
        for (const auto& e : merged["events"].items()) {
            if (e["id"].asString() == id) keptDeleted = true;
        }
        Check(!keptDeleted, "MERGE: 지운 일정은 올리지 않는다");
        Check(merged["deletedEvents"].isArray() && merged["deletedEvents"].size() == 1,
              "MERGE: tombstone 도 함께 올린다(다른 기기가 되살리지 않게)");
    }

    // ══════════════════════════════════════════════════════════
    // E2. v1.0.18 — 서버 일정을 지우지 않는 올리기
    //   실기기 로그: 예전 캐시 1건만 있는 새 PC 가 `서버에 올렸습니다 (events 1건 …)` 로 서버의 126건을
    //   지울 수 있었다. 올릴 때 일정은 **id 로 합집합**이고, 지운 표시만 지운다.
    // ══════════════════════════════════════════════════════════
    {
        // 서버: 일정 126건 중 하나, 이 PC: 예전 캐시에서 옮긴 1건
        Json remote = Json::Object();
        Json remoteEvents = Json::Array();
        for (int i = 0; i < 126; i++) {
            remoteEvents.push(MakeEvent("srv" + std::to_string(i), "2026-12-0" + std::to_string(1 + i % 9),
                                        "", "", "서버 일정 " + std::to_string(i), "work"));
        }
        remote.set("events", remoteEvents);
        Json meta = Json::Object();
        Json domains = Json::Object();
        domains.set("events", Json("2026-12-07T12:29:00Z"));
        meta.set("domains", domains);
        remote.set("meta", meta);

        Json local = Json::Object();
        Json localEvents = Json::Array();
        localEvents.push(MakeEvent("legacy1", "2026-12-09", "", "", "예전 캐시 일정", "work"));
        local.set("events", localEvents);

        DomainPush push;
        push.events = true;
        push.eventsStamp = "2026-12-07T12:31:56Z";
        EventMergeStat stat;
        Json merged = MergeDomainsIntoRemote(remote, local, push, &stat);
        Check(merged["events"].size() == 127,
              "MERGE18: 서버 126건 + 이 PC 1건 = 127건(서버 일정을 지우지 않는다)",
              std::to_string(merged["events"].size()));
        Check(stat.keptRemoteOnly == 126, "MERGE18: 살린 서버 일정 수",
              std::to_string(stat.keptRemoteOnly));

        bool hasLocal = false;
        for (const auto& e : merged["events"].items()) {
            if (e["id"].asString() == "legacy1") hasLocal = true;
        }
        Check(hasLocal, "MERGE18: 이 PC 일정도 들어간다");

        // 이 PC 에서 지운 일정(tombstone)은 서버에서도 지운다 — 지운 표시가 이긴다.
        Json local2 = local;
        Json tombs = Json::Array();
        Json t = Json::Object();
        t.set("id", Json("srv5"));
        t.set("at", Json("2026-12-07T12:30:00Z"));
        tombs.push(t);
        local2.set("deletedEvents", tombs);
        Json merged2 = MergeDomainsIntoRemote(remote, local2, push);
        Check(merged2["events"].size() == 126, "MERGE18: 지운 표시 1건만 서버에서도 뺀다",
              std::to_string(merged2["events"].size()));
        bool stillThere = false;
        for (const auto& e : merged2["events"].items()) {
            if (e["id"].asString() == "srv5") stillThere = true;
        }
        Check(!stillThere, "MERGE18: 지운 일정은 서버 문서에서도 사라진다");

        // 같은 id 가 양쪽에 있으면 이 PC 것이 이긴다(제목을 이 PC 에서 고쳤을 수 있다).
        Json local3 = Json::Object();
        Json le = Json::Array();
        le.push(MakeEvent("srv0", "2026-12-01", "", "", "이 PC 에서 고친 제목", "work"));
        local3.set("events", le);
        Json merged3 = MergeDomainsIntoRemote(remote, local3, push);
        std::string title0;
        for (const auto& e : merged3["events"].items()) {
            if (e["id"].asString() == "srv0") title0 = e["title"].asString();
        }
        Check(title0 == "이 PC 에서 고친 제목", "MERGE18: 같은 id 는 이 PC 것이 이긴다", title0);
        Check(merged3["events"].size() == 126, "MERGE18: 같은 id 는 두 번 들어가지 않는다",
              std::to_string(merged3["events"].size()));

        // 지운 표시 목록도 합친다 — 서버의 지운 표시가 사라지면 다른 기기에서 되살아난다.
        Json remoteWithTomb = remote;
        Json rt = Json::Array();
        Json e1 = Json::Object();
        e1.set("id", Json("srv9"));
        e1.set("at", Json("2026-12-06T00:00:00Z"));
        rt.push(e1);
        remoteWithTomb.set("deletedEvents", rt);
        Json merged4 = MergeDomainsIntoRemote(remoteWithTomb, local2, push);
        bool keptRemoteTomb = false, keptLocalTomb = false;
        for (const auto& tt : merged4["deletedEvents"].items()) {
            if (tt["id"].asString() == "srv9") keptRemoteTomb = true;
            if (tt["id"].asString() == "srv5") keptLocalTomb = true;
        }
        Check(keptRemoteTomb && keptLocalTomb, "MERGE18: 지운 표시는 양쪽 것을 합친다");
    }

    // ══════════════════════════════════════════════════════════
    // F. 동기화 판단
    // ══════════════════════════════════════════════════════════
    {
        Check(DecideSyncPlan(false, "", "", false, false, false) == SYNC_PUSH,
              "SYNC: 서버에 행이 없으면 올린다");
        Check(DecideSyncPlan(true, "2026-12-04T10:00:00Z", "2026-12-04T09:00:00Z", false, true, true) ==
                  SYNC_PUSH,
              "SYNC: 이 PC 가 더 최근이면 올린다");
        Check(DecideSyncPlan(true, "2026-12-04T09:00:00Z", "2026-12-04T10:00:00Z", false, true, true) ==
                  SYNC_ADOPT,
              "SYNC: 서버가 더 최근이면 받는다");
        Check(DecideSyncPlan(true, "2026-12-04T10:00:00Z", "2026-12-04T10:00:00Z", false, true, true) ==
                  SYNC_NOTHING,
              "SYNC: 같으면 아무것도 안 한다");
        Check(DecideSyncPlan(true, "2026-12-04T12:00:00Z", "2026-12-04T10:00:00Z", true, true, true) ==
                  SYNC_PUSH,
              "SYNC: 못 올린 변경이 있고 이 PC 가 더 최근이면 올린다");
        Check(DecideSyncPlan(true, "2026-12-04T09:00:00Z", "2026-12-04T10:00:00Z", true, true, true) ==
                  SYNC_ADOPT,
              "SYNC: 못 올렸어도 서버가 더 최근이면 서버를 받는다(새 쪽이 이긴다)");
        Check(DecideSyncPlan(true, "", "2026-12-04T10:00:00Z", false, false, true) == SYNC_ADOPT,
              "SYNC: 이 PC 가 비었으면 서버를 따른다");
        Check(DecideSyncPlan(true, "", "", false, true, false) == SYNC_PUSH,
              "SYNC: 시각 표시가 없어도 이 PC 에만 일정이 있으면 올린다");
        Check(DecideSyncPlan(true, "", "", false, true, true) == SYNC_ADOPT,
              "SYNC: 시각 표시가 없는 예전 저장분은 서버를 따른다");

        // 시각 비교는 글자가 아니라 값으로 — 웹(toISOString)과 폰(Instant.toString)의 모양이 다르다
        Check(StampCompare("2026-12-07T06:42:58Z", "2026-12-07T06:42:58.000Z") == 0,
              "STAMP: 밀리초 표기가 달라도 같은 시각");
        Check(StampCompare("2026-12-07T06:42:59Z", "2026-12-07T06:42:58.500Z") > 0,
              "STAMP: 1초 뒤가 더 새 것");
        Check(StampCompare("2026-12-07T15:42:58+09:00", "2026-12-07T06:42:58Z") == 0,
              "STAMP: 시간대가 달라도 같은 시각");
        Check(StampCompare("", "2026-12-07T06:42:58Z") < 0, "STAMP: 빈 값은 앞선다");
    }

    // ══════════════════════════════════════════════════════════
    // G. 예전 캐시 옮기기
    // ══════════════════════════════════════════════════════════
    {
        std::string tsv = "cache\n2026-12-04\t2026-12-05\t워크숍\twork\t09:00\tblue\n"
                          "2026-12-10\t2026-12-10\t종일 행사\tpersonal\t\tgreen\n";
        Json doc = DocFromCacheTsv(tsv, "2026-12-04T00:00:00.000Z");
        Check(doc["events"].size() == 2, "CACHE: 예전 캐시 2건을 옮긴다",
              std::to_string(doc["events"].size()));
        Check(doc["events"].at(0)["title"].asString() == "워크숍", "CACHE: 제목");
        Check(doc["events"].at(0)["time"].asString() == "09:00", "CACHE: 시간");
        Check(doc["events"].at(0)["endDate"].asString() == "2026-12-05", "CACHE: 종료 날짜");
    }

    // ══════════════════════════════════════════════════════════
    // H. 중복 표시 제거 (v1.0.12 — 실기기에서 '근무'·'대한알미늄'이 두 줄로 보이던 문제)
    // ══════════════════════════════════════════════════════════
    {
        Json doc = Json::Object();
        Json events = Json::Array();
        // 같은 서명(제목·날짜·시간) 두 건 — 구글 연동과 일정수첩이 함께 올린 경우
        events.push(MakeEvent("ev1", "2026-12-04", "", "", "근무", "work"));
        events.push(MakeEvent("ev2", "2026-12-04", "", "", "근무", "work"));
        // 같은 googleEventId 두 건
        Json g1 = MakeEvent("ev3", "2026-12-05", "", "09:00", "대한알미늄 복명", "work");
        g1.set("googleEventId", Json("gcal-1"));
        Json g2 = MakeEvent("ev4", "2026-12-05", "", "09:00", "대한알미늄 복명", "work");
        g2.set("googleEventId", Json("gcal-1"));
        events.push(g1);
        events.push(g2);
        // 같은 id 두 건
        events.push(MakeEvent("ev5", "2026-12-06", "", "", "월급", "personal"));
        events.push(MakeEvent("ev5", "2026-12-06", "", "", "월급", "personal"));
        // deleted: true
        Json del = MakeEvent("ev6", "2026-12-07", "", "", "지운 일정", "work");
        del.set("deleted", Json(true));
        events.push(del);
        // tombstone
        events.push(MakeEvent("ev7", "2026-12-08", "", "", "되살아나면 안 되는 일정", "work"));
        // 같은 제목이라도 날짜가 다르면 따로 보여야 한다
        events.push(MakeEvent("ev8", "2026-12-09", "", "", "근무", "work"));
        // 날짜는 같아도 시간이 다르면 따로
        events.push(MakeEvent("ev9", "2026-12-04", "", "14:00", "근무", "work"));
        doc.set("events", events);
        Json tomb = Json::Array();
        Json t = Json::Object();
        t.set("id", Json("ev7"));
        tomb.push(t);
        doc.set("deletedEvents", tomb);

        std::vector<EventView> v = BuildEventViews(doc, Date{2026, 12, 1}, Date{2026, 12, 31}, 100);
        int work = 0, alu = 0, salary = 0;
        bool anyDeleted = false, anyTomb = false;
        for (const auto& e : v) {
            if (e.title == "근무") work++;
            if (e.title == "대한알미늄 복명") alu++;
            if (e.title == "월급") salary++;
            if (e.title == "지운 일정") anyDeleted = true;
            if (e.title == "되살아나면 안 되는 일정") anyTomb = true;
        }
        Check(work == 3, "DEDUPE: 같은 서명 2건 → 1건, 다른 날/시간은 그대로",
              std::to_string(work));
        Check(alu == 1, "DEDUPE: 같은 googleEventId 2건 → 1건", std::to_string(alu));
        Check(salary == 1, "DEDUPE: 같은 id 2건 → 1건", std::to_string(salary));
        Check(!anyDeleted, "DEDUPE: deleted: true 는 그리지 않는다");
        Check(!anyTomb, "DEDUPE: tombstone 일정은 그리지 않는다");

        // 지우면 같은 줄로 보이던 중복 쌍도 함께 사라져야 한다(보이는 것이 지워진다)
        Json doc2 = Json::Object();
        Json ev2 = Json::Array();
        ev2.push(MakeEvent("a1", "2026-12-04", "", "", "근무", "work"));
        ev2.push(MakeEvent("a2", "2026-12-04", "", "", "근무", "work"));
        ev2.push(MakeEvent("a3", "2026-12-05", "", "", "근무", "work"));
        doc2.set("events", ev2);
        Check(DeleteEventFromDoc(&doc2, "a1", "2026-12-04T10:00:00.000Z"), "DEDUPE: 삭제 성공");
        Check(doc2["events"].size() == 1, "DEDUPE: 같은 줄 중복도 함께 지운다",
              std::to_string(doc2["events"].size()));
        Check(doc2["events"].at(0)["id"].asString() == "a3", "DEDUPE: 다른 날 일정은 남는다");
        Check(IsDeleted(doc2, "a2"), "DEDUPE: 중복 쌍도 tombstone 에 남는다");
    }

    // ══════════════════════════════════════════════════════════
    // I. 기존 일정 수정 (v1.0.17 — 일정수첩·일정관리와 같은 규칙)
    // ══════════════════════════════════════════════════════════
    {
        Json doc = MakeDoc();
        doc["events"].at(0).set("googleEventId", Json("gcal-77"));
        doc["events"].at(0).set("createdAt", Json("2026-11-01T00:00:00.000Z"));

        EventInput in;
        in.title = "  업무 회의 (변경)  ";
        in.date = "2026-12-06";
        in.endDate = "2026-12-07";
        in.time = "14:00";
        in.endTime = "15:30";
        in.kind = "personal";
        in.memo = "장소 바꿈";
        in.important = true;
        std::string err;
        Check(UpdateEventInDoc(&doc, "ev1", in, "2026-12-06T05:00:00.000Z", true, &err),
              "EDIT: 일정을 고친다", err);
        const Json& e = doc["events"].at(0);
        Check(e["title"].asString() == "업무 회의 (변경)", "EDIT: 제목(앞뒤 공백 정리)",
              e["title"].asString());
        Check(e["date"].asString() == "2026-12-06", "EDIT: 시작 날짜");
        Check(e["endDate"].asString() == "2026-12-07", "EDIT: 종료 날짜");
        Check(e["time"].asString() == "14:00", "EDIT: 시작 시각");
        Check(e["endTime"].asString() == "15:30", "EDIT: 종료 시각");
        Check(e["kind"].asString() == "personal", "EDIT: 분류");
        Check(e["important"].asBool(), "EDIT: 중요(★)");
        Check(e["done"].asBool(), "EDIT: 완료 여부");
        Check(e["googleEventId"].asString() == "gcal-77", "EDIT: 모르는 필드(googleEventId) 보존");
        Check(e["createdAt"].asString() == "2026-11-01T00:00:00.000Z", "EDIT: createdAt 보존");
        Check(doc["meta"]["domains"]["events"].asString() == "2026-12-06T05:00:00.000Z",
              "EDIT: meta.domains.events 갱신", doc["meta"]["domains"]["events"].asString());
        Check(doc["events"].size() == 5, "EDIT: 다른 일정은 그대로");

        // 시각을 비우면 종일이 되고, 종료 시각은 함께 지워진다
        EventInput allDay;
        allDay.title = "업무 회의 (변경)";
        allDay.date = "2026-12-06";
        std::string err2;
        Check(UpdateEventInDoc(&doc, "ev1", allDay, "2026-12-06T06:00:00.000Z", false, &err2),
              "EDIT: 종일로 바꾼다", err2);
        Check(doc["events"].at(0)["time"].asString().empty() &&
                  doc["events"].at(0)["endTime"].asString().empty() &&
                  doc["events"].at(0)["endDate"].asString().empty(),
              "EDIT: 종일이면 시각·종료 날짜가 빈다");
        Check(!doc["events"].at(0)["done"].asBool(), "EDIT: 완료를 다시 끈다");

        // 없는 id
        std::string err3;
        Check(!UpdateEventInDoc(&doc, "nope", in, "2026-12-06T05:00:00.000Z", false, &err3),
              "EDIT: 없는 일정은 실패하고 알려 준다");
        Check(!err3.empty(), "EDIT: 실패 이유를 남긴다");
    }

    // ══════════════════════════════════════════════════════════
    // J. 반복 회차 → 머리 일정 수정 · 반복 끄기 (v1.0.17)
    // ══════════════════════════════════════════════════════════
    {
        Json doc = Json::Object();
        Json events = Json::Array();
        Json head = MakeEvent("ev1", "2026-12-01", "", "", "매주 회의", "work", false,
                              "FREQ=WEEKLY;BYDAY=TU");
        events.push(head);
        Json child = MakeEvent("ev1-1208", "2026-12-08", "", "", "매주 회의", "work", false,
                               "FREQ=WEEKLY;BYDAY=TU");
        child.set("localSeries", Json(true));
        child.set("recurring", Json("ev1"));
        events.push(child);
        doc.set("events", events);

        EventInput in;
        in.title = "매주 회의(시간 변경)";
        in.date = "2026-12-01";
        in.time = "10:00";
        in.rrule = "FREQ=WEEKLY;BYDAY=TU";
        std::string err;
        Check(UpdateEventInDoc(&doc, "ev1-1208", in, "2026-12-02T00:00:00.000Z", false, &err),
              "SERIES: 회차 id 로 와도 머리를 고친다", err);
        Check(doc["events"].at(0)["title"].asString() == "매주 회의(시간 변경)",
              "SERIES: 머리 제목이 바뀐다");

        // 반복을 끄면 이 기기가 펼쳐 둔 회차를 지운다
        EventInput off;
        off.title = "매주 회의(시간 변경)";
        off.date = "2026-12-01";
        off.time = "10:00";
        std::string err2;
        Check(UpdateEventInDoc(&doc, "ev1", off, "2026-12-03T00:00:00.000Z", false, &err2),
              "SERIES: 반복을 끈다", err2);
        Check(doc["events"].size() == 1, "SERIES: localSeries 회차를 지운다",
              std::to_string(doc["events"].size()));
        Check(doc["events"].at(0)["rrule"].asString().empty(), "SERIES: rrule 이 빈다");
    }

    // ══════════════════════════════════════════════════════════
    // K. 분류 합치기 (v1.0.17 — 폰에서 바꾼 색이 되돌아가지 않게)
    // ══════════════════════════════════════════════════════════
    {
        auto cat = [](const std::string& id, const std::string& name, const std::string& color,
                      const std::string& updated, bool deleted = false) {
            Json c = Json::Object();
            c.set("id", Json(id));
            c.set("name", Json(name));
            c.set("color", Json(color));
            c.set("updatedAt", Json(updated));
            if (deleted) c.set("deleted", Json(true));
            return c;
        };
        Json local = Json::Array();
        Json remote = Json::Array();
        local.push(cat("work", "업무", "blue", "2026-12-01T00:00:00.000Z"));
        remote.push(cat("work", "업무", "rose", "2026-12-05T00:00:00.000Z"));   // 폰에서 색 변경
        local.push(cat("c1", "현장", "violet", "2026-12-02T00:00:00.000Z"));
        remote.push(cat("c1", "현장", "violet", "2026-12-02T00:00:00.000Z", true));  // 폰에서 삭제
        remote.push(cat("c2", "새 분류", "teal", "2026-12-06T00:00:00.000Z"));

        Json merged = MergeEventCategories(local, remote);
        Check(merged.size() == 3, "CATS: id 로 합집합", std::to_string(merged.size()));
        std::string workColor, c1Deleted, c2Name;
        bool c1Has = false;
        for (const auto& c : merged.items()) {
            if (c["id"].asString() == "work") workColor = c["color"].asString();
            if (c["id"].asString() == "c1") {
                c1Has = true;
                c1Deleted = c["deleted"].asBool() ? "y" : "n";
            }
            if (c["id"].asString() == "c2") c2Name = c["name"].asString();
        }
        Check(workColor == "rose", "CATS: updatedAt 이 새 쪽(폰) 색이 남는다", workColor);
        Check(c1Has && c1Deleted == "y", "CATS: 어느 쪽이든 지운 표시가 이긴다");
        Check(c2Name == "새 분류", "CATS: 한쪽에만 있는 분류도 남는다");
        Check(merged.at(0)["id"].asString() != "c1", "CATS: 지운 표시는 뒤로");
    }

    std::printf("\n%d/%d 통과\n", g_pass, g_pass + g_fail);
    if (g_fail) {
        std::printf("실패 %d건\n", g_fail);
        return 1;
    }
    return 0;
}
