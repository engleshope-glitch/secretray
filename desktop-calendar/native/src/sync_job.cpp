// 동기화 한 번 — 네트워크는 UI 를 멈추지 않도록 별도 스레드에서 돌린다.
//
//   순서(일정수첩·웹 위젯과 같은 규칙)
//     ① 토큰이 만료됐으면 새로 고침
//     ② 서버 문서를 읽는다(GET secretary_state)
//     ③ DecideSyncPlan 으로 올릴지/받을지 정한다
//        · 서버 행이 없다        → 올린다
//        · 이 PC 에 못 올린 변경 → 서버 문서를 바탕으로 events 만 갈아 끼워 올린다
//        · 서버가 더 최근        → 내려받는다(지운 일정 tombstone 은 받지 않는다)
//     ④ 내려받아 걸러 낸 것이 있으면, 서버에서도 사라지게 한 번 올린다
//
//   올릴 때는 **서버 문서를 바탕으로** events·eventCategories·deletedEvents 만 바꾼다.
//   그래서 다른 앱의 todos·memos·ledger 등은 절대 덮어쓰지 않는다.
#include "app.h"

#include <cstdio>

namespace {

struct SyncJobCtx {
    HWND hwnd = nullptr;
    dc::Session session;
    dc::Json doc;
    bool dirty = false;
    bool todosDirty = false;
    bool memoDirty = false;               // v1.0.42 — 메모 영역에 아직 못 올린 변경
    bool manual = false;
    int revision = 0;
    std::string eventsAtStart;
    std::string todosAtStart;
    std::string memosAtStart;
    std::vector<std::string> changedIds;   // v1.0.23 — 이 PC 에서 고친 일정 id
    std::string knownRowUpdatedAt;         // v1.0.41 — 지난번에 본 행의 updated_at(가벼운 확인용)
};

DWORD WINAPI SyncThreadProc(LPVOID param) {
    SyncJobCtx* ctx = static_cast<SyncJobCtx*>(param);
    SyncOutcome* out = new SyncOutcome();
    out->revision = ctx->revision;
    out->eventsAtStart = ctx->eventsAtStart;
    out->todosAtStart = ctx->todosAtStart;
    out->memosAtStart = ctx->memosAtStart;
    dc::Session session = ctx->session;

    auto finish = [&](bool ok, const std::string& message) {
        out->ok = ok;
        out->message = message;
        out->accessToken = session.accessToken;
        out->refreshToken = session.refreshToken;
        out->userId = session.userId;
        out->expiresAtMs = session.expiresAtMs;
        if (g_app.hwnd && IsWindow(g_app.hwnd)) {
            PostMessageW(g_app.hwnd, WM_DC_SYNC_DONE, 0, reinterpret_cast<LPARAM>(out));
        } else {
            delete out;
        }
        delete ctx;
        return 0;
    };

    if (!session.valid()) return finish(false, "로그인이 필요합니다");
    if (session.needsRefresh(dc::NowMs())) {
        std::string err;
        if (!dc::AuthRefresh(&session, &err)) return finish(false, err);
        LogLine(L"로그인 토큰을 새로 고쳤습니다");
    }

    // v1.0.41 — 가벼운 확인(select=updated_at · 수십 바이트). 지난번과 같은 시각이면 전체 data 를 받지 않는다.
    //   실시간이 붙어 있어도 20초마다 전체 JSON 을 내려받아 Supabase Egress 가 커지던 것(2026-12-22)을 줄인다.
    //   수동 동기화 · 올리지 못한 로컬 변경 · 아직 한 번도 못 본 상태에서는 건너뛰지 않는다.
    if (!ctx->manual && !ctx->dirty && !ctx->todosDirty && !ctx->memoDirty &&
        !ctx->knownRowUpdatedAt.empty()) {
        bool probeHasRow = false;
        std::string probeUpdatedAt, probeError;
        if (dc::PullUpdatedAt(session, &probeHasRow, &probeUpdatedAt, &probeError) && probeHasRow) {
            const long long seen = rt::ParseIsoUtcMs(ctx->knownRowUpdatedAt);
            const long long now = rt::ParseIsoUtcMs(probeUpdatedAt);
            if (seen > 0 && now > 0 && seen == now) {
                out->doc = ctx->doc;
                out->stamp = dc::DomainCompareStamp(ctx->doc, "events");
                out->rowUpdatedAt = probeUpdatedAt;
                return finish(true, "이미 최신입니다");
            }
        }
    }

    dc::Json remote;
    bool hasRow = false;
    std::string rowUpdatedAt;
    std::string error;
    if (!dc::PullDoc(session, &remote, &hasRow, &rowUpdatedAt, &error)) {
        // 401 이면 한 번 더: 토큰 새로 고침 후 재시도
        if (error.find("만료") != std::string::npos) {
            std::string err2;
            if (dc::AuthRefresh(&session, &err2) &&
                dc::PullDoc(session, &remote, &hasRow, &rowUpdatedAt, &err2)) {
                error.clear();
            } else {
                return finish(false, err2.empty() ? error : err2);
            }
        }
        if (!error.empty()) return finish(false, error);
    }

    std::string localStamp = dc::DomainCompareStamp(ctx->doc, "events");
    std::string remoteStamp = hasRow ? dc::DomainCompareStamp(remote, "events") : "";
    // v1.0.23 — 시각만 보지 않고 **내용**도 함께 본다. 시각이 같아도 내용이 다르면 서버 문서를 받는다.
    //   ("이미 최신"으로 낡은 사본에 갇히던 자리 — 실기기 2026-12-08 로그가 계속 '이미 최신')
    const bool sameContent = hasRow && dc::SameEventsContent(ctx->doc, remote);
    dc::SyncPlan plan = dc::DecideSyncPlan(hasRow, localStamp, remoteStamp, ctx->dirty,
                                           dc::HasVisibleEvents(ctx->doc),
                                           hasRow && dc::HasVisibleEvents(remote), sameContent);
    {
        const dc::DocDiag mine = dc::DiagnoseDoc(ctx->doc);
        LogLine(L"이 PC 문서: %s", Utf8ToWide(dc::DocDiagText(mine)).c_str());
        if (hasRow) {
            const dc::DocDiag theirs = dc::DiagnoseDoc(remote);
            LogLine(L"서버 문서: %s", Utf8ToWide(dc::DocDiagText(theirs)).c_str());
        }
        const wchar_t* what = plan == dc::SYNC_PUSH ? L"올리기"
                             : plan == dc::SYNC_ADOPT ? L"받기"
                                                      : L"그대로";
        LogLine(L"동기화 판단: 이 PC events=%s · 서버 events=%s · 서버 행 updated_at=%s · 내용 %s → %s",
                Utf8ToWide(localStamp.empty() ? "(없음)" : localStamp).c_str(),
                Utf8ToWide(remoteStamp.empty() ? "(없음)" : remoteStamp).c_str(),
                Utf8ToWide(rowUpdatedAt.empty() ? "(없음)" : rowUpdatedAt).c_str(),
                sameContent ? L"같음" : L"다름", what);
        if (!sameContent && hasRow && plan == dc::SYNC_ADOPT && !ctx->dirty)
            LogLine(L"시각은 같지만 내용이 달라 서버 문서를 받습니다");
    }

    // v1.0.16 — 할 일(todos) 영역도 **따로** 판단한다.
    //   할 일만 바뀌었는데 일정을 올리거나, 일정만 바뀌었는데 할 일을 덮어쓰면 안 된다.
    const std::string localTodoStamp = dc::DomainCompareStamp(ctx->doc, "todos");
    const std::string remoteTodoStamp = hasRow ? dc::DomainCompareStamp(remote, "todos") : "";
    const dc::SyncPlan todoPlan =
        dc::DecideSyncPlan(hasRow, localTodoStamp, remoteTodoStamp, ctx->todosDirty,
                           dc::HasTodos(ctx->doc), hasRow && dc::HasTodos(remote));

    // v1.0.42 — 메모(memos) 영역도 따로 판단한다.
    //   · 이 PC 에 못 올린 메모 변경(memoDirty)이 있으면 **언제나 올리기(병합)** — 서버가 더 새로워도
    //     id 기준 LWW + tombstone 병합이라 폰·웹에서 고친 메모를 덮어쓰지 않는다.
    //   · 그 밖에는 일정·할 일과 같은 규칙(더 새로운 쪽 · 같으면 내용 비교).
    const std::string localMemoStamp = dc::DomainCompareStamp(ctx->doc, "memos");
    const std::string remoteMemoStamp = hasRow ? dc::DomainCompareStamp(remote, "memos") : "";
    dc::SyncPlan memoPlan;
    if (!hasRow || ctx->memoDirty) {
        memoPlan = dc::SYNC_PUSH;
    } else {
        memoPlan = dc::DecideSyncPlan(hasRow, localMemoStamp, remoteMemoStamp, false,
                                      dc::HasMemos(ctx->doc), hasRow && dc::HasMemos(remote),
                                      hasRow && dc::SameMemosContent(ctx->doc, remote));
    }
    {
        const wchar_t* what = memoPlan == dc::SYNC_PUSH ? L"올리기"
                             : memoPlan == dc::SYNC_ADOPT ? L"받기"
                                                          : L"그대로";
        LogLine(L"동기화 판단(메모): 이 PC memos=%s · 서버 memos=%s · 내용 %s → %s",
                Utf8ToWide(localMemoStamp.empty() ? "(없음)" : localMemoStamp).c_str(),
                Utf8ToWide(remoteMemoStamp.empty() ? "(없음)" : remoteMemoStamp).c_str(),
                hasRow && dc::SameMemosContent(ctx->doc, remote) ? L"같음" : L"다름", what);
    }

    const bool pushEvents = (plan == dc::SYNC_PUSH);
    bool pushTodos = (todoPlan == dc::SYNC_PUSH);
    const bool pushMemos = (memoPlan == dc::SYNC_PUSH);
    // v1.0.18 — 이 PC 의 할 일이 통째로 비었는데 서버에 할 일이 있으면, 그 올리기로 서버 목록을
    //   지우지 않는다(새 PC·설정 초기화 직후 서버의 할 일이 사라지던 위험). 이 경우 다음 동기화에서
    //   서버 것을 받아 온다(이 PC 목록이 비었으므로 판단은 자동으로 '받기'가 된다).
    bool todosGuarded = false;
    // v1.0.38 — 보관함(todoTrash)에 지운 항목이 있으면 '의도적으로 마지막 할 일까지 지운 것'이므로
    //   지키지 않고 그대로 올린다(안 그러면 다음 내려받기에서 지운 할 일이 되살아난다).
    if (pushTodos && !dc::HasTodos(ctx->doc) && !dc::HasTodoTrash(ctx->doc) && hasRow &&
        dc::HasTodos(remote)) {
        pushTodos = false;
        todosGuarded = true;
        LogLine(L"이 PC 에 할 일이 없어 서버의 할 일을 지우지 않았습니다(받아 옵니다)");
    }

    if (!pushEvents && !pushTodos && !pushMemos && hasRow) {
        if (plan == dc::SYNC_NOTHING && todoPlan == dc::SYNC_NOTHING &&
            memoPlan == dc::SYNC_NOTHING) {
            out->doc = ctx->doc;
            out->stamp = localStamp.empty() ? remoteStamp : localStamp;
            out->rowUpdatedAt = rowUpdatedAt;   // v1.0.41 — 다음 가벼운 확인의 기준
            return finish(true, "이미 최신입니다");
        }
        // 내려받기 — 문서 통째로(다른 영역도 그대로), 지운 일정 tombstone 은 지키다.
        dc::Json adopted = ctx->doc;
        int dropped = dc::AdoptRemoteDoc(&adopted, remote);
        out->doc = adopted;
        out->adopted = true;
        out->dropped = dropped;
        out->stamp = dc::EventsStamp(adopted);
        out->rowUpdatedAt = rowUpdatedAt;   // v1.0.41 — 다음 가벼운 확인의 기준(아래 push 가 성공하면 새 시각으로 덮어쓴다)
        if (todosGuarded) LogLine(L"서버의 할 일 %d건을 받았습니다", static_cast<int>(adopted["todos"].size()));
        if (dropped > 0) {
            dc::DomainPush push;
            push.events = true;
            push.eventsStamp = dc::NowIso();
            dc::Json merged = dc::MergeDomainsIntoRemote(remote, adopted, push);
            std::string pushError;
            if (dc::PushDoc(session, merged, &pushError, &out->rowUpdatedAt)) {
                out->doc = merged;
                out->pushed = true;
                out->eventsPushed = true;
                out->stamp = push.eventsStamp;
                LogLine(L"지운 일정 %d건을 서버에서도 지웠습니다", dropped);
            } else {
                out->rowUpdatedAt.clear();   // v1.0.41 — 다시 시도해야 하므로 가벼운 확인을 건너뛰게 둔다
                LogLine(L"지운 일정 정리를 올리지 못했습니다 — 다음 동기화에서 다시 시도합니다");
            }
        }
        // v1.0.17 — 서버가 더 새 것을 받았는데 화면 내용이 달라졌으면 한 줄로 알려 준다.
        //   (설정 창만 보고 있으면 바뀐 것이 없어 보이던 문제)
        out->changed = (dc::EventsStamp(out->doc) != dc::EventsStamp(ctx->doc)) ||
                       (dc::TodosStamp(out->doc) != dc::TodosStamp(ctx->doc)) ||
                       (dc::MemosStamp(out->doc) != dc::MemosStamp(ctx->doc));
        return finish(true, "서버 문서를 받았습니다");
    }

    // 올리기 — 서버 문서를 바탕으로 이 PC 에서 바꾼 영역만 갈아 끼운다.
    dc::DomainPush push;
    push.events = pushEvents;
    push.todos = pushTodos;
    push.memos = pushMemos;
    const std::string stamp = dc::NowIso();
    if (pushEvents) push.eventsStamp = stamp;
    if (pushTodos) push.todosStamp = stamp;
    if (pushMemos) push.memosStamp = stamp;
    // 메모 병합의 '최신 영역 쪽' — 이 PC 메모 시각이 서버보다 새롭거나, 못 올린 변경이 있고 서버보다 앞서지 않을 때.
    push.memosLocalNewer = dc::StampCompare(localMemoStamp, remoteMemoStamp) > 0 ||
                           (ctx->memoDirty && dc::StampCompare(localMemoStamp, remoteMemoStamp) >= 0);
    dc::EventMergeStat stat;
    dc::EventMergeOptions opt;
    // 이 PC 시각이 서버보다 뒤(더 최근)면 예전처럼 이 PC 것이 이긴다. 그렇지 않으면 이 PC 에서
    // 실제로 고친 id 만 이긴다 — 폰에서 고친 내용이 이 PC 의 낡은 사본으로 돌아가지 않게(v1.0.23).
    opt.localNewer = dc::StampCompare(localStamp, remoteStamp) > 0;
    opt.changedIds = &ctx->changedIds;
    dc::Json merged = dc::MergeDomainsIntoRemote(remote, ctx->doc, push, &stat, opt);
    if (!dc::PushDoc(session, merged, &error, &out->rowUpdatedAt)) return finish(false, error);
    out->doc = merged;
    out->pushed = true;
    out->eventsPushed = pushEvents;
    out->todosPushed = pushTodos;
    out->memosPushed = pushMemos;
    out->clearChanged = pushEvents;
    out->stamp = pushEvents ? stamp : dc::EventsStamp(merged);
    LogLine(L"서버에 올렸습니다 (events %d건 · 서버에서 %d건 유지 · 서버 내용으로 맞춘 %d건 · 이 PC 것 %d건 · todos %d건 · memos %d건 · 올린 영역: %s%s%s)",
            static_cast<int>(merged["events"].size()), stat.keptRemoteOnly, stat.tookRemoteNewer,
            stat.keptLocalSameId, static_cast<int>(merged["todos"].size()),
            static_cast<int>(merged["memos"].size()),
            pushEvents ? L"일정" : L"", pushTodos ? L"할 일" : L"", pushMemos ? L" 메모" : L"");
    if (pushEvents && stat.keptRemoteOnly > 0) {
        LogLine(L"서버에만 있던 일정 %d건을 지우지 않고 함께 두었습니다", stat.keptRemoteOnly);
    }
    if (pushEvents && stat.tookRemoteNewer > 0) {
        LogLine(L"이 PC 가 예전에 받아 둔 사본 %d건을 서버의 최신 내용으로 맞추었습니다",
                stat.tookRemoteNewer);
    }
    (void)todosGuarded;
    return finish(true, "서버에 올렸습니다");
}

}  // namespace

bool SyncBusy() { return g_app.syncBusy; }

void SyncStart(bool manual) {
    if (!g_app.session.valid()) {
        if (manual) {
            // 로그인부터 — 바로 로그인 창을 띄운다(설정 창 위에서 불려도 겹치지 않게).
            if (DialogLogin(g_app.hwnd)) {
                TrayUpdateTip();
                if (g_app.session.valid()) {
                    SyncStart(true);
                    return;
                }
            } else {
                SetStatus(L"로그인하지 않으면 이 PC 에만 저장됩니다", 3200);
            }
            WindowRepaint();
        }
        g_app.syncState = 0;
        return;
    }
    if (g_app.syncBusy) {
        if (manual) SetStatus(L"이미 동기화 중입니다", 1800);
        return;
    }
    g_app.syncBusy = true;
    g_app.syncState = 1;
    g_app.syncManual = manual;
    g_app.syncMessage.clear();
    WindowRepaint();

    SyncJobCtx* ctx = new SyncJobCtx();
    ctx->hwnd = g_app.hwnd;
    ctx->session = g_app.session;
    ctx->doc = g_app.doc;
    ctx->dirty = g_app.docDirty;
    ctx->todosDirty = g_app.todoDirty;
    ctx->memoDirty = g_app.memoDirty;
    ctx->manual = manual;
    ctx->revision = g_app.docRevision;
    ctx->eventsAtStart = dc::DomainCompareStamp(g_app.doc, "events");
    ctx->todosAtStart = dc::DomainCompareStamp(g_app.doc, "todos");
    ctx->memosAtStart = dc::DomainCompareStamp(g_app.doc, "memos");

    ctx->changedIds = g_app.changedEventIds;
    ctx->knownRowUpdatedAt = g_app.lastRowUpdatedAt;

    HANDLE thread = CreateThread(nullptr, 0, SyncThreadProc, ctx, 0, nullptr);
    if (!thread) {
        delete ctx;
        g_app.syncBusy = false;
        g_app.syncState = 3;
        g_app.syncMessage = L"동기화를 시작하지 못했습니다";
        LogLine(L"동기화 스레드를 만들지 못했습니다");
        return;
    }
    CloseHandle(thread);
    LogLine(L"동기화 시작%s", manual ? L" (사용자 요청)" : L"");
}

void SyncHandleOutcome(SyncOutcome* outcome) {
    if (!outcome) return;
    g_app.syncBusy = false;

    if (!outcome->accessToken.empty()) {
        bool tokenChanged = (outcome->accessToken != g_app.session.accessToken);
        g_app.session.accessToken = outcome->accessToken;
        if (!outcome->refreshToken.empty()) g_app.session.refreshToken = outcome->refreshToken;
        if (!outcome->userId.empty()) g_app.session.userId = outcome->userId;
        if (outcome->expiresAtMs > 0) g_app.session.expiresAtMs = outcome->expiresAtMs;
        if (tokenChanged && g_app.session.valid()) dc::SessionSave(g_app.sessionPath, g_app.session);
        // v1.0.37 — 토큰이 새로 고쳐졌으면 실시간 연결도 새 토큰으로 다시 붙게 한다.
        if (tokenChanged) dc::RtPublishSession();
    }

    if (!outcome->ok) {
        g_app.rtSyncPending = false;
        g_app.syncState = 3;
        g_app.syncMessage = Utf8ToWide(outcome->message);
        LogLine(L"동기화 실패: %s", g_app.syncMessage.c_str());
        if (g_app.syncManual) SetStatus(g_app.syncMessage.empty() ? L"동기화하지 못했습니다" : g_app.syncMessage.c_str(), 4200);
        delete outcome;
        WindowRepaint();
        return;
    }

    // v1.0.17 — 동기화하는 동안 바뀐 영역을 **그 영역만** 다시 올린다.
    //   v1.0.16 은 무엇이 바뀌든 일정·할 일을 모두 '못 올림'으로 표시해,
    //   같은 할 일을 20초마다 다시 올리는 일이 있었다.
    const bool eventsChanged =
        dc::DomainCompareStamp(g_app.doc, "events") != outcome->eventsAtStart;
    const bool todosChanged =
        dc::DomainCompareStamp(g_app.doc, "todos") != outcome->todosAtStart;
    const bool memosChanged =
        dc::DomainCompareStamp(g_app.doc, "memos") != outcome->memosAtStart;
    const bool localChanged = eventsChanged || todosChanged || memosChanged;
    if (localChanged) {
        // 동기화하는 동안 이 PC 에서 고친 영역만 다시 올린다(방금 넣은 것이 사라지면 안 된다).
        if (eventsChanged) g_app.docDirty = true;
        if (todosChanged) g_app.todoDirty = true;
        if (memosChanged) g_app.memoDirty = true;
        LogLine(L"동기화 중에 문서가 바뀌었습니다(일정 %s · 할 일 %s · 메모 %s) — 그 영역은 다음 동기화에서 올립니다",
                eventsChanged ? L"바뀜" : L"그대로", todosChanged ? L"바뀜" : L"그대로",
                memosChanged ? L"바뀜" : L"그대로");
    } else if (outcome->doc.isObject()) {
        if (outcome->adopted) {
            StoreApplyRemote(outcome->doc, outcome->dropped > 0);
            if (outcome->changed) SetStatus(L"다른 기기의 변경을 받았습니다", 2600);
        } else {
            g_app.doc = outcome->doc;
            g_app.localStamp = outcome->stamp;
            if (outcome->eventsPushed) g_app.docDirty = false;
            if (outcome->todosPushed) g_app.todoDirty = false;
            if (outcome->memosPushed) g_app.memoDirty = false;
            if (outcome->clearChanged) EventChangesClear();
            if (outcome->pushed) StoreSaveDoc();
            NativeRefreshEvents();
            const dc::DocDiag d = dc::DiagnoseDoc(g_app.doc);
            LogLine(L"화면 문서: %s", Utf8ToWide(dc::DocDiagText(d)).c_str());
        }
    }
    if (!outcome->stamp.empty()) g_app.lastSyncAt = outcome->stamp;
    if (!outcome->rowUpdatedAt.empty()) g_app.lastRowUpdatedAt = outcome->rowUpdatedAt;   // v1.0.41
    // v1.0.17 — 설정에 로컬 시각으로 보여 준다. 20초마다 파일을 쓰지 않도록 분이 바뀔 때만 저장.
    {
        const std::string local = LocalNowIso();
        const bool minuteChanged = g_app.st.lastSyncLocal.size() < 16 ||
                                   g_app.st.lastSyncLocal.substr(0, 16) != local.substr(0, 16);
        g_app.st.lastSyncLocal = local;
        if (minuteChanged) SettingsSave();
    }
    g_app.syncState = 2;
    g_app.syncMessage = Utf8ToWide(outcome->message);
    LogLine(L"동기화 완료: %s", g_app.syncMessage.c_str());
    if (g_app.syncManual) SetStatus(L"동기화했습니다", 2200);
    // v1.0.37 — 이 PC 가 올린 행이 실시간으로 되돌아올 때는 곧바로 다시 받지 않는다(에코 무시).
    if (outcome->pushed && !outcome->rowUpdatedAt.empty()) dc::RtNoteOwnPush(outcome->rowUpdatedAt);
    delete outcome;
    TrayUpdateTip();
    WindowRepaint();
    // v1.0.37 — 동기화 중에 실시간 알림이 와서 미뤄 둔 것이 있으면 곧바로 한 번 더 받는다.
    if (g_app.rtSyncPending) {
        g_app.rtSyncPending = false;
        if (g_app.session.valid() && !g_app.exiting && !g_app.syncBusy) SyncStart(false);
    }
}

void SyncMaybeRefreshToken() {
    if (!g_app.session.valid()) return;
    if (!g_app.session.needsRefresh(dc::NowMs())) return;
    // 배경 갱신은 동기화 스레드가 한다(여기서는 표시만).
    LogLine(L"로그인 토큰이 곧 만료됩니다 — 다음 동기화에서 새로 고칩니다");
}
