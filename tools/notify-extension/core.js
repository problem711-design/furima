// core.js — サイト非依存の共通経路（差分・dedup・状態遷移・送信キュー）。
// DOM / chrome API 非依存の純粋関数群。永続化と実送信は background.js。
//
// ブラウザでは globalThis.NotifyCore、Node では module.exports。
(function (global) {
  "use strict";

  var QUEUE_CAP = 200; // 送信待ちイベント上限
  var SEEN_CAP = 1000; // ページ別に覚える dedupKey 上限（FIFO）
  // サーバー受付上限（100件 / 32KB）より十分小さく切る（H2対策）。
  var CHUNK_MAX_EVENTS = 50;
  var CHUNK_MAX_BYTES = 20 * 1024;

  function createPageState() {
    return {
      baselineDone: false, // 初回は記録のみで通知しない
      seen: [], // dedupKey の配列（古い順）
      status: "ok", // "ok" | "login_required" | "parse_error"
      statusCounter: 0, // 合成イベントの dedup 材料（遷移ごとに増える）
      lastCheckAt: null,
    };
  }

  function createState() {
    return {
      pages: {}, // key: site + ":" + page → createPageState()
      queue: [], // 送信待ちイベント（仕様形式そのまま）
      droppedCount: 0, // キュー溢れで捨てた件数（次回 heartbeat に含める）
      lastAuthErrorAt: null,
      lastAuthErrorStatus: null,
      lastSendErrorAt: null,
      lastSendAt: null,
    };
  }

  function pageKey(siteId, page) {
    return siteId + ":" + page;
  }

  function getPageState(state, siteId, page) {
    var key = pageKey(siteId, page);
    if (!state.pages[key]) state.pages[key] = createPageState();
    return state.pages[key];
  }

  // 1回分のチェック結果を処理し、送るべきイベントと次状態を返す。
  // input: { site, page, status, ts,
  //          items: [{ itemId, kind, title, dedupKey }] }
  // 返り値: { events, heartbeatStatus }
  //   events の合成イベント（login_required / parse_error）は
  //   dedupKey が null で、itemId に "status:<kind>:<counter>" が入る。
  //   呼び出し側（background）が dedupKey を計算して itemId を落とす。
  //   通常イベントも itemId を含むので、送信前に落とすこと。
  function planCheck(pageState, input) {
    var events = [];
    // 回線断・タイムアウト・5xx（M1）: 状態も lastCheckAt も変えず静かに
    // スキップする。parse_error イベントは生成しない。継続すれば
    // heartbeat 途絶として検知される。
    if (input.status === "network_error") {
      return { events: events, heartbeatStatus: "network_error", skipped: true };
    }
    pageState.lastCheckAt = input.ts;

    if (input.status !== "ok") {
      // 状態遷移時のみ1回送る。同じ異常が続く間は送らない。
      if (pageState.status !== input.status) {
        pageState.statusCounter += 1;
        events.push({
          site: input.site,
          page: input.page,
          kind: input.status,
          itemId:
            "status:" + input.status + ":" + pageState.statusCounter,
          dedupKey: null,
          ts: input.ts,
          title: "",
        });
      }
      pageState.status = input.status;
      // baseline / seen は保持する。復旧時に、異常前から見えていた項目を
      // 再通知せず、異常中に増えた項目だけを通知するため。
      return { events: events, heartbeatStatus: input.status };
    }

    pageState.status = "ok";

    if (!pageState.baselineDone) {
      // 初回は記録のみ通知しない。ページ別に独立しているため、
      // 片方未取得でも他方は誤爆しない。
      pageState.seen = input.items.map(function (it) {
        return it.dedupKey;
      });
      pageState.baselineDone = true;
      trimSeen(pageState);
      return { events: events, heartbeatStatus: "ok" };
    }

    var seenSet = {};
    pageState.seen.forEach(function (k) {
      seenSet[k] = true;
    });
    input.items.forEach(function (it) {
      if (!seenSet[it.dedupKey]) {
        events.push({
          site: input.site,
          page: input.page,
          kind: it.kind,
          itemId: it.itemId,
          dedupKey: it.dedupKey,
          ts: input.ts,
          title: it.title || "",
        });
        seenSet[it.dedupKey] = true;
      }
      // 見えた項目は全て seen に入れる（消えて再出現しても再通知しない）。
      if (pageState.seen.indexOf(it.dedupKey) === -1) {
        pageState.seen.push(it.dedupKey);
      }
    });
    trimSeen(pageState);
    return { events: events, heartbeatStatus: "ok" };
  }

  function trimSeen(pageState) {
    if (pageState.seen.length > SEEN_CAP) {
      pageState.seen = pageState.seen.slice(
        pageState.seen.length - SEEN_CAP
      );
    }
  }

  // キューへ積む。上限を超えたら古い順に捨て、捨てた件数を返す。
  function enqueueEvents(state, newEvents) {
    state.queue = state.queue.concat(newEvents);
    var dropped = 0;
    if (state.queue.length > QUEUE_CAP) {
      dropped = state.queue.length - QUEUE_CAP;
      state.queue = state.queue.slice(dropped);
      state.droppedCount += dropped;
    }
    return dropped;
  }

  // JSON 文字列の UTF-8 バイト数（TextEncoder が無い環境では上限側に倒す）。
  function utf8Bytes(text) {
    if (typeof TextEncoder !== "undefined") {
      return new TextEncoder().encode(text).length;
    }
    return text.length * 3;
  }

  // 送信キューを、サーバー受付上限（100件 / 32KB）に確実に収まる
  // チャンクへ分割する（H2）。heartbeat を同梱する分として
  // overheadBytes を各チャンクの予算から差し引く。
  // 1件だけで上限を超えるイベントも単独チャンクとして返す
  // （送信側で 413 時にさらに割る／最終的に破棄する判断をする）。
  function chunkEvents(events, overheadBytes) {
    var budget = CHUNK_MAX_BYTES - (overheadBytes || 0);
    if (budget < 1024) budget = 1024;
    var chunks = [];
    var current = [];
    var currentBytes = 2; // "[]"
    (events || []).forEach(function (ev) {
      var evBytes = utf8Bytes(JSON.stringify(ev)) + 1; // カンマ分
      if (
        current.length > 0 &&
        (current.length >= CHUNK_MAX_EVENTS || currentBytes + evBytes > budget)
      ) {
        chunks.push(current);
        current = [];
        currentBytes = 2;
      }
      current.push(ev);
      currentBytes += evBytes;
    });
    if (current.length > 0) chunks.push(current);
    return chunks;
  }

  // 送信結果の分類:
  //   "success" … 2xx。そのチャンク分だけキューから削除
  //   "discard" … 400/401/403。再送せず破棄し lastAuthErrorAt に記録
  //   "too_large" … 413。チャンクを割って再送（単独でも駄目なら破棄）
  //   "retain"  … 通信断・タイムアウト・5xx・その他。保持して次回再送
  function classifySendStatus(httpStatus) {
    if (httpStatus === null || httpStatus === undefined) return "retain";
    if (httpStatus >= 200 && httpStatus < 300) return "success";
    if (httpStatus === 413) return "too_large";
    if (httpStatus === 400 || httpStatus === 401 || httpStatus === 403) {
      return "discard";
    }
    return "retain";
  }

  // チャンク1件分の送信結果を state に反映する。
  // chunkCount: そのチャンクのイベント件数（キュー先頭からその分を落とす。
  // 送信はロック内で直列実行されるため先頭が当該チャンクで安定する）。
  // heartbeatDelivered: このチャンクに heartbeat が同梱され成功したか。
  function applyChunkOutcome(state, chunkCount, httpStatus, ts, heartbeatDelivered) {
    var outcome = classifySendStatus(httpStatus);
    if (outcome === "success") {
      state.queue = state.queue.slice(chunkCount);
      if (heartbeatDelivered) state.droppedCount = 0;
      state.lastSendAt = ts;
    } else if (outcome === "discard") {
      state.queue = state.queue.slice(chunkCount);
      state.lastAuthErrorAt = ts;
      state.lastAuthErrorStatus = httpStatus;
      // droppedCount は heartbeat 未達のため保持し、次回に含める。
    } else if (outcome === "retain") {
      state.lastSendErrorAt = ts;
      // queue / droppedCount はそのまま保持。
    }
    // too_large は呼び出し側が分割再送するため state を変えない。
    return outcome;
  }

  // 旧API（全件一括送信前提）。互換のため残すが新規コードでは使わない。
  function applySendOutcome(state, httpStatus, ts) {
    var outcome = classifySendStatus(httpStatus);
    if (outcome === "success") {
      state.queue = [];
      state.droppedCount = 0;
      state.lastSendAt = ts;
    } else if (outcome === "discard") {
      state.queue = [];
      state.lastAuthErrorAt = ts;
      state.lastAuthErrorStatus = httpStatus;
    } else {
      state.lastSendErrorAt = ts;
    }
    return outcome;
  }

  var api = {
    QUEUE_CAP: QUEUE_CAP,
    SEEN_CAP: SEEN_CAP,
    createPageState: createPageState,
    createState: createState,
    pageKey: pageKey,
    getPageState: getPageState,
    planCheck: planCheck,
    enqueueEvents: enqueueEvents,
    chunkEvents: chunkEvents,
    CHUNK_MAX_EVENTS: CHUNK_MAX_EVENTS,
    CHUNK_MAX_BYTES: CHUNK_MAX_BYTES,
    classifySendStatus: classifySendStatus,
    applyChunkOutcome: applyChunkOutcome,
    applySendOutcome: applySendOutcome,
  };

  global.NotifyCore = api;
  if (typeof module !== "undefined" && module.exports) {
    module.exports = api;
  }
})(typeof globalThis !== "undefined" ? globalThis : this);
