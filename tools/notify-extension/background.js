// background.js — サービスワーカー。
// 定期実行（chrome.alarms）、差分処理、localhost サーバーへの送信を担う。
// fetch（Yahoo側）は同一オリジン必須のため内容スクリプト側で行い、
// ここでは結果を受け取って処理するだけ。
importScripts("sites.js", "extract.js", "core.js");

"use strict";

var STATE_KEY = "notifyStateV1";
var TOKEN_KEY = "notifyToken";
var PORT_KEY = "serverPort";
var DEFAULT_PORT = 8080;
var SEND_TIMEOUT_MS = 10000;
var IMMEDIATE_THROTTLE_MS = 120000; // ページ再読込連打の間引き
var ALARM_PREFIX = "check:";

// ---------------------------------------------------------------- 状態保存

async function loadState() {
  var stored = await chrome.storage.local.get(STATE_KEY);
  var state = Object.assign(NotifyCore.createState(), stored[STATE_KEY] || {});
  // ページ別状態の欠けたフィールドを補う（将来の形式変更に備える）。
  Object.keys(state.pages).forEach(function (key) {
    state.pages[key] = Object.assign(
      NotifyCore.createPageState(),
      state.pages[key]
    );
  });
  return state;
}

async function saveState(state) {
  var obj = {};
  obj[STATE_KEY] = state;
  await chrome.storage.local.set(obj);
}

// 状態の read-modify-write を直列化する（2ページ同時処理の競合防止）。
var lockChain = Promise.resolve();
function withLock(fn) {
  var run = lockChain.then(fn, fn);
  lockChain = run.then(
    function () {},
    function () {}
  );
  return run;
}

// ---------------------------------------------------------------- タブ接続
// tabs 権限なしで済ませるため、内容スクリプト側から長寿命 Port を張る。
// タブを閉じれば Port が切断され、登録は自動で消える。

var ports = []; // [{ port, page, connectedAt }]
var pendingChecks = {}; // requestId → { resolve, port, timer }
var nextRequestId = 1;

chrome.runtime.onConnect.addListener(function (port) {
  if (port.name !== "notify") return;
  var entry = { port: port, page: null, connectedAt: Date.now() };
  ports.push(entry);

  port.onMessage.addListener(function (message) {
    if (!message) return;
    if (message.type === "register") {
      entry.page = message.page;
      ensureAlarms();
    } else if (message.type === "checkResponse") {
      var pending = pendingChecks[message.requestId];
      if (pending) {
        delete pendingChecks[message.requestId];
        clearTimeout(pending.timer);
        pending.resolve(message.result);
      }
    }
  });

  port.onDisconnect.addListener(function () {
    ports = ports.filter(function (e) {
      return e !== entry;
    });
    // この Port 待ちのチェックは失敗として解決し、次のタブを試させる。
    Object.keys(pendingChecks).forEach(function (requestId) {
      var pending = pendingChecks[requestId];
      if (pending.port === port) {
        delete pendingChecks[requestId];
        clearTimeout(pending.timer);
        pending.resolve(null);
      }
    });
  });
});

// Port 経由で1タブにチェックを依頼する。応答が無ければ null。
function askPort(entry, page) {
  return new Promise(function (resolve) {
    var requestId = nextRequestId++;
    var timer = setTimeout(function () {
      delete pendingChecks[requestId];
      resolve(null);
    }, 25000); // 内容スクリプト側 fetch タイムアウト(15秒)より長く
    pendingChecks[requestId] = { resolve: resolve, port: entry.port, timer: timer };
    try {
      entry.port.postMessage({ type: "check", page: page, requestId: requestId });
    } catch (e) {
      delete pendingChecks[requestId];
      clearTimeout(timer);
      resolve(null);
    }
  });
}

// ---------------------------------------------------------------- 定期実行

function alarmName(siteId, page) {
  return ALARM_PREFIX + siteId + ":" + page;
}

// 1時間おき＋ランダム揺らぎ（±5分）。一回限りアラームを毎回張り直す。
function scheduleNext(siteId, page) {
  var delayMinutes = 60 + (Math.random() * 10 - 5);
  return chrome.alarms.create(alarmName(siteId, page), {
    delayInMinutes: delayMinutes,
  });
}

// 初回はページごとに30分ずらして開始する（2ページのタイミング分離）。
async function ensureAlarms() {
  for (var s = 0; s < NotifySites.SITES.length; s++) {
    var site = NotifySites.SITES[s];
    for (var p = 0; p < site.pages.length; p++) {
      var name = alarmName(site.id, site.pages[p].page);
      var existing = await chrome.alarms.get(name);
      if (!existing) {
        await chrome.alarms.create(name, {
          delayInMinutes: 1 + p * 30,
        });
      }
    }
  }
}

chrome.runtime.onInstalled.addListener(function () {
  ensureAlarms();
});
chrome.runtime.onStartup.addListener(function () {
  ensureAlarms();
});

chrome.alarms.onAlarm.addListener(function (alarm) {
  if (alarm.name.indexOf(ALARM_PREFIX) !== 0) return;
  var rest = alarm.name.slice(ALARM_PREFIX.length);
  var sep = rest.lastIndexOf(":");
  var siteId = rest.slice(0, sep);
  var page = rest.slice(sep + 1);
  // 失敗しても次回が来るよう、先に次を張る。
  scheduleNext(siteId, page);
  requestCheck(siteId, page);
});

// ---------------------------------------------------------------- チェック依頼

// 接続中のタブ（新しい順）にチェックを依頼する。
// どちらのページのタブでも両ページを fetch できる（同一オリジン）。
// タブが無ければその回はスキップ（heartbeat 途絶で検知される設計）。
async function requestCheck(siteId, page) {
  var candidates = ports.slice().sort(function (a, b) {
    return b.connectedAt - a.connectedAt;
  });
  for (var i = 0; i < candidates.length; i++) {
    var result = await askPort(candidates[i], page);
    if (!result || result.busy) continue;
    return processResult(result, false);
  }
  return { skipped: true, reason: "no-tab" };
}

// ---------------------------------------------------------------- 結果処理と送信

var ITEM_KINDS = NotifySites.NOTIFY_KINDS.filter(function (k) {
  return k !== "login_required" && k !== "parse_error";
});

async function processResult(result, immediate) {
  // 入力検証（内容スクリプト由来でも形は確認する）。
  var site = result && NotifySites.getSite(result.site);
  if (!site) return { skipped: true, reason: "unknown-site" };
  var pageDef = NotifySites.getPageDef(site, result.page);
  if (!pageDef) return { skipped: true, reason: "unknown-page" };
  var status = ["ok", "login_required", "parse_error"].includes(result.status)
    ? result.status
    : "parse_error";

  var rawItems = Array.isArray(result.items) ? result.items.slice(0, 200) : [];
  var items = [];
  for (var i = 0; i < rawItems.length; i++) {
    var it = rawItems[i];
    if (!it || ITEM_KINDS.indexOf(it.kind) === -1) continue;
    if (!/^[A-Za-z0-9:_-]{1,64}$/.test(String(it.itemId || ""))) continue;
    items.push({
      itemId: String(it.itemId),
      kind: it.kind,
      title: NotifyExtract.sanitizeTitle(it.title || ""),
      dedupKey: await NotifyExtract.dedupKeyFor(
        site.id,
        pageDef.page,
        String(it.itemId),
        it.kind
      ),
    });
  }

  return withLock(async function () {
    var ts = Date.now();
    var state = await loadState();
    var pageState = NotifyCore.getPageState(state, site.id, pageDef.page);

    // ページ再読込による即時チェックの連打を間引く。
    // ただし状態が変わる場合（再ログイン復旧など）は通す。
    if (
      immediate &&
      status === "ok" &&
      pageState.status === "ok" &&
      pageState.lastCheckAt &&
      ts - pageState.lastCheckAt < IMMEDIATE_THROTTLE_MS
    ) {
      return { skipped: true, reason: "throttled" };
    }

    var planned = NotifyCore.planCheck(pageState, {
      site: site.id,
      page: pageDef.page,
      status: status,
      items: items,
      ts: ts,
    });

    // 合成イベントの dedupKey を計算し、内部用 itemId を落として
    // 仕様形式 {site,page,kind,dedupKey,ts,title} に整える。
    var events = [];
    for (var j = 0; j < planned.events.length; j++) {
      var ev = planned.events[j];
      var key =
        ev.dedupKey ||
        (await NotifyExtract.dedupKeyFor(site.id, pageDef.page, ev.itemId, ev.kind));
      events.push({
        site: ev.site,
        page: ev.page,
        kind: ev.kind,
        dedupKey: key,
        ts: ev.ts,
        title: ev.title,
      });
    }

    NotifyCore.enqueueEvents(state, events);

    var heartbeat = {
      site: site.id,
      page: pageDef.page,
      ts: ts,
      droppedCount: state.droppedCount,
      status: planned.heartbeatStatus,
    };

    // 送信前に保存する。送信中にワーカーが落ちてもイベントは残り、
    // 再送時の重複は dedupKey でサーバー側が弾ける。
    await saveState(state);

    var sendOutcome = await sendToServer(state, heartbeat);
    await saveState(state);
    return { events: events.length, status: status, send: sendOutcome };
  });
}

async function sendToServer(state, heartbeat) {
  var settings = await chrome.storage.local.get([TOKEN_KEY, PORT_KEY]);
  var token = settings[TOKEN_KEY];
  if (!token) {
    // トークン未設定: イベントは保持し、設定後の次回チェックで送る。
    return "no-token";
  }
  var port = parseInt(settings[PORT_KEY], 10);
  if (!port || port < 1 || port > 65535) port = DEFAULT_PORT;

  var payload = { events: state.queue.slice(), heartbeat: heartbeat };
  var controller = new AbortController();
  var timer = setTimeout(function () {
    controller.abort();
  }, SEND_TIMEOUT_MS);
  var httpStatus = null;
  try {
    var response = await fetch(
      "http://127.0.0.1:" + port + "/api/notify/events",
      {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: "Bearer " + token,
        },
        body: JSON.stringify(payload),
        signal: controller.signal,
      }
    );
    httpStatus = response.status;
  } catch (e) {
    httpStatus = null; // 通信断・タイムアウト → 保持して次回再送
  } finally {
    clearTimeout(timer);
  }
  return NotifyCore.applySendOutcome(state, httpStatus, Date.now());
}

// ---------------------------------------------------------------- メッセージ

chrome.runtime.onMessage.addListener(function (message, sender, sendResponse) {
  if (!message) return false;

  if (message.type === "result" && message.result) {
    processResult(message.result, !!message.immediate).then(
      sendResponse,
      function () {
        sendResponse({ skipped: true, reason: "error" });
      }
    );
    return true;
  }

  if (message.type === "manualCheck") {
    // オプションページからの手動チェック（全サイト・全ページを順に）。
    (async function () {
      var results = {};
      for (var s = 0; s < NotifySites.SITES.length; s++) {
        var site = NotifySites.SITES[s];
        for (var p = 0; p < site.pages.length; p++) {
          var page = site.pages[p].page;
          results[site.id + ":" + page] = await requestCheck(site.id, page);
        }
      }
      return results;
    })().then(sendResponse, function () {
      sendResponse({ error: true });
    });
    return true;
  }

  return false;
});

// ツールバーのアイコンでオプションページを開く。
chrome.action.onClicked.addListener(function () {
  chrome.runtime.openOptionsPage();
});
