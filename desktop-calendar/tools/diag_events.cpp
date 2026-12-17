// document.json 진단기 — 실기기 문서를 그대로 넣어 "왜 그 일정이 화면에 안 나오는가"를 항목별로 찍는다.
//
//   사용:
//     g++-14 -std=c++17 -O2 -o diag_events tools/diag_events.cpp \
//        native/src/json.cpp native/src/core.cpp native/src/astro.cpp native/src/terms.cpp \
//        native/src/lunar.cpp native/src/holidays.cpp
//     ./diag_events document.json 2026-12-01 2026-12-31
//
//   출력:
//     · 문서 요약(events 수, 종류별, localSeries/tombstone/deleted 수, meta.domains.events)
//     · 화면에 그려지는 목록(BuildEventViews — 칩 집계와 같은 함수) 건수·종류별
//     · 걸러진 일정마다 **이유**(날짜 형식·제목 없음·deleted·tombstone·기간 밖)
#include <cstdio>
#include <map>
#include <set>
#include <string>
#include <vector>

#include "core.h"
#include "json.h"
#include "sync_core.h"

namespace {

std::string ReadFile(const char* path) {
    FILE* f = std::fopen(path, "rb");
    if (!f) return std::string();
    std::string out;
    char buf[8192];
    size_t n;
    while ((n = std::fread(buf, 1, sizeof(buf), f)) > 0) out.append(buf, n);
    std::fclose(f);
    return out;
}

}  // namespace

int main(int argc, char** argv) {
    if (argc < 2) {
        std::fprintf(stderr, "usage: diag_events <document.json> [YYYY-MM-DD from] [YYYY-MM-DD to]\n");
        return 2;
    }
    const std::string text = ReadFile(argv[1]);
    if (text.empty()) {
        std::fprintf(stderr, "파일을 읽지 못했습니다: %s\n", argv[1]);
        return 1;
    }
    bool ok = false;
    dc::Json doc = dc::Json::Parse(text, &ok);
    if (!ok || !doc.isObject()) {
        std::fprintf(stderr, "JSON 을 읽지 못했습니다 (ok=%d size=%zu)\n", ok ? 1 : 0, text.size());
        return 1;
    }

    dc::Date from = dc::ParseIso("2026-12-01");
    dc::Date to = dc::ParseIso("2026-12-31");
    if (argc >= 3) from = dc::ParseIso(argv[2]);
    if (argc >= 4) to = dc::ParseIso(argv[3]);

    const dc::Json& events = doc["events"];
    std::printf("문서: %zu 바이트 · events %d건\n", text.size(), static_cast<int>(events.size()));
    std::printf("meta.domains.events = \"%s\" · meta.updatedAt = \"%s\"\n",
                dc::DomainCompareStamp(doc, "events").c_str(),
                doc["meta"]["updatedAt"].asString().c_str());

    std::map<std::string, int> kindCount;
    int localSeries = 0, deleted = 0, badDate = 0, noTitle = 0, withRrule = 0;
    std::map<std::string, int> dateLen;
    for (const auto& e : events.items()) {
        if (!e.isObject()) continue;
        kindCount[e["kind"].asString()]++;
        if (e["localSeries"].asBool()) localSeries++;
        if (e["deleted"].asBool()) deleted++;
        if (e["rrule"].asString().size()) withRrule++;
        const std::string d = e["date"].asString();
        dateLen[std::to_string(d.size())]++;
        if (!dc::IsIsoDate(d)) badDate++;
        std::string t = e["title"].asString();
        if (t.find_first_not_of(" \t\r\n") == std::string::npos) noTitle++;
    }
    std::printf("종류별:");
    for (const auto& kv : kindCount) std::printf(" %s=%d", kv.first.c_str(), kv.second);
    std::printf("\nlocalSeries(회차) %d · deleted %d · rrule 있음 %d · 날짜형식 이상 %d · 제목 없음 %d\n",
                localSeries, deleted, withRrule, badDate, noTitle);
    std::printf("date 길이 분포:");
    for (const auto& kv : dateLen) std::printf(" %s자=%d", kv.first.c_str(), kv.second);
    std::printf("\n");

    std::vector<dc::EventView> views = dc::BuildEventViews(doc, from, to, 2000);
    std::map<std::string, int> shown;
    for (const auto& v : views) shown[v.kind]++;
    std::printf("\n[화면] %s ~ %s → %zu건\n", dc::FormatIso(from).c_str(), dc::FormatIso(to).c_str(),
                views.size());
    for (const auto& kv : shown) std::printf("  %s=%d", kv.first.c_str(), kv.second);
    std::printf("\n");
    for (const auto& v : views) {
        std::printf("  %s | %-9s | %s | %s%s\n", v.startKey.c_str(), v.kind.c_str(),
                    v.timed ? v.time.c_str() : "종일", v.title.c_str(),
                    v.recurring ? " (반복)" : "");
    }

    // 걸러진 이유
    const std::string fromKey = dc::FormatIso(from), toKey = dc::FormatIso(to);
    std::printf("\n[걸러짐] 기간 밖·형식 문제로 화면에 안 나온 일정\n");
    int n = 0;
    for (const auto& e : events.items()) {
        if (!e.isObject()) continue;
        const std::string id = e["id"].asString();
        const std::string d = e["date"].asString();
        std::string en = e["endDate"].asString();
        if (!dc::IsIsoDate(en) || en < d) en = d;
        std::string why;
        if (!dc::EventIsValid(e)) {
            if (e["deleted"].asBool()) why = "deleted=true";
            else if (!dc::IsIsoDate(d)) why = "date 형식(" + d + ")";
            else why = "제목 없음";
        } else if (!dc::IsDeleted(doc, id)) {
            const bool overlaps = !(en < fromKey) && !(d > toKey);
            if (!overlaps) continue;   // 그냥 기간 밖 — 목록에 넣지 않는다
        } else {
            why = "tombstone(deletedEvents)";
        }
        if (why.empty()) continue;
        n++;
        if (n <= 60)
            std::printf("  %s | %-10s | %s | %s | %s\n", d.c_str(), e["kind"].asString().c_str(),
                        e["title"].asString().c_str(), e["localSeries"].asBool() ? "회차" : "머리",
                        why.c_str());
    }
    if (n == 0) std::printf("  (없음)\n");
    else std::printf("  … 모두 %d건\n", n);
    return 0;
}
