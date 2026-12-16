package com.memomanager.memo.core

import com.memomanager.memo.core.json.Json
import com.memomanager.memo.core.json.JsonValue

/**
 * 일정수첩 v1.12 저장 문서를 흉내 낸 표본.
 * 실제 저장분처럼 다른 영역(일정·할 일·참고 메모·AI·바로가기·설정)이 가득 차 있고,
 * 숫자 표기(1.50, 1e21, -0.0, 큰 정수)와 이스케이프도 섞어 두었다.
 */
object TestDocs {

    const val SAMPLE_JSON: String = """
{
  "version": 1,
  "meta": {
    "createdAt": "2026-01-05T01:02:03.004Z",
    "updatedAt": "2026-12-01T10:00:00.000Z",
    "welcomeDismissed": true,
    "domains": {
      "events": "2026-12-01T10:00:00.000Z",
      "todos": "2026-11-30T09:00:00.000Z",
      "notes": "2026-11-20T09:00:00.000Z",
      "memos": "2026-11-29T12:00:00.000Z",
      "ai": "2026-10-01T09:00:00.000Z",
      "shortcuts": "2026-10-01T09:00:00.000Z",
      "settings": "2026-09-01T09:00:00.000Z"
    }
  },
  "events": [
    {
      "id": "ev_1",
      "date": "2026-12-03",
      "time": "09:30",
      "endDate": "",
      "title": "현장 자재 점검",
      "kind": "work",
      "memo": "현장 담당자 010-0000-0000",
      "important": true,
      "done": false,
      "createdAt": "2026-11-01T00:00:00.000Z",
      "googleEventId": "abc123def",
      "googleUpdated": "2026-11-02T03:04:05.000Z",
      "googleSig": "a=1&b=2",
      "rrule": "",
      "localSeries": false
    },
    {
      "id": "ev_2",
      "date": "2026-12-05",
      "time": "",
      "title": "가족 모임",
      "kind": "personal",
      "done": true,
      "createdAt": "2026-11-03T00:00:00.000Z"
    }
  ],
  "todos": [
    {
      "id": "td_1",
      "text": "견적서 보내기",
      "kind": "work",
      "done": false,
      "pinned": true,
      "createdAt": "2026-11-05T00:00:00.000Z"
    },
    {
      "id": "td_2",
      "text": "주말에 장보기",
      "kind": "personal",
      "done": true,
      "pinned": false,
      "createdAt": "2026-11-06T00:00:00.000Z"
    }
  ],
  "notes": {
    "free": "예전 참고 메모 영역",
    "count": 3,
    "list": [1, 2, 3]
  },
  "ai": [
    {
      "id": "ai_pickle",
      "name": "피클",
      "role": "생활 · 일정 · 재무 총괄",
      "url": "pickle://",
      "emoji": "🥒",
      "color": "indigo",
      "prompt": "너는 나의 하루를 정리하는 AI 비서야.\n[요청]\n{{input}}"
    }
  ],
  "shortcuts": [
    {
      "id": "sc_ledger",
      "name": "가계부",
      "url": "https://example.com/ledger/",
      "emoji": "💸"
    }
  ],
  "settings": {
    "theme": "auto",
    "google": {
      "clientId": "1234-abc.apps.googleusercontent.com",
      "connected": true,
      "email": "kim@example.com",
      "connectedAt": "2026-05-01T00:00:00.000Z",
      "lastSyncAt": "",
      "lastError": "",
      "pendingDeletes": [],
      "dirty": [],
      "serverToken": false,
      "serverEmail": "",
      "serverSince": ""
    },
    "misc": {
      "ratio": 1.50,
      "big": 9007199254740993,
      "exp": 1e21,
      "neg": -0.0,
      "nil": null
    }
  },
  "memos": [
    {
      "id": "mm_remote1",
      "text": "원격에 있던 메모",
      "color": "sky",
      "kind": "personal",
      "pinned": false,
      "createdAt": "2026-11-29T00:00:00.000Z",
      "updatedAt": "2026-11-29T00:00:00.000Z"
    }
  ]
}
"""

    fun sample(): JsonValue.Obj = Json.parse(SAMPLE_JSON) as JsonValue.Obj

    /** 이 기기의 메모 목록(고정 1개 + 일반 2개). */
    fun localMemos(): List<Memo> = listOf(
        Memo.ofText(
            id = "mm_local1",
            text = "지붕 자재 발주 확인",
            kind = MemoKinds.WORK,
            pinned = true,
            createdAt = "2026-12-02T01:00:00.000Z",
            updatedAt = "2026-12-02T01:00:00.000Z",
        ),
        Memo.ofText(
            id = "mm_local2",
            text = "주말에 현장 들르기",
            color = MemoColor.MINT,
            kind = MemoKinds.PERSONAL,
            createdAt = "2026-12-02T02:00:00.000Z",
            updatedAt = "2026-12-02T02:00:00.000Z",
        ),
    )

    /** 메모가 든 이 기기 문서. */
    fun localDocument(stamp: String = "2026-12-02T03:00:00.000Z"): JsonValue.Obj =
        MemoDocument.withMemos(empty(created = "2026-01-05T01:02:03.004Z"), localMemos(), stamp)

    fun empty(created: String = "2026-12-02T03:00:00.000Z"): JsonValue.Obj =
        JsonValue.Obj.of(
            "version" to JsonValue.Num("1"),
            "meta" to JsonValue.Obj.of(
                "createdAt" to JsonValue.Str(created),
                "updatedAt" to JsonValue.Str(created),
            ),
            "memos" to JsonValue.Arr(),
        )
}
