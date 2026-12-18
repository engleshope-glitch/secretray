// v1.0.37 — Supabase Realtime(WebSocket) 실시간 수신
//
//   로그인한 동안 백그라운드에서 Supabase Realtime WebSocket 에 붙어 secretary_state 행이 바뀌면
//   메인 창에 WM_DC_RT_SYNC 를 보낸다 → 즉시 pull & 화면 갱신.
//   끊기거나 WebSocket 을 못 쓰는 환경이면 스스로 다시 붙고(백오프), 그동안 20초 주기 동기화가 백업이다.
#pragma once

#include <string>

namespace dc {

void RtStart();        // 앱 시작 때 한 번 — 수신 스레드를 띄운다(로그인 전이면 로그인을 기다린다)
void RtStop();         // 앱 종료 — 스레드를 깨워 끝낸다
void RtPublishSession();   // 로그인·로그아웃·토큰 갱신 뒤 호출 — 세션 사본을 갱신하고 연결을 다시 보게 한다
void RtNoteOwnPush(const std::string& rowUpdatedAt);   // 이 PC 가 방금 올린 행의 updated_at — 에코 무시용

}  // namespace dc
