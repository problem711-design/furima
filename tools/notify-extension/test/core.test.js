"use strict";
const { test } = require("node:test");
const assert = require("node:assert/strict");

const core = require("../core.js");

function item(itemId, kind, dedupKey) {
  return { itemId, kind, title: "", dedupKey };
}
function check(pageState, status, items, ts) {
  return core.planCheck(pageState, {
    site: "yahoo-furima",
    page: "notification",
    status,
    items,
    ts: ts || 1000,
  });
}

test("ベースライン: 初回は記録のみ、2回目以降の新着だけ通知", () => {
  const ps = core.createPageState();
  const a = item("z1", "message", "key-a");
  const b = item("z2", "question", "key-b");

  const first = check(ps, "ok", [a]);
  assert.equal(first.events.length, 0);
  assert.equal(ps.baselineDone, true);

  const second = check(ps, "ok", [b, a]); // b が新着
  assert.equal(second.events.length, 1);
  assert.equal(second.events[0].dedupKey, "key-b");
  assert.equal(second.events[0].kind, "question");

  const third = check(ps, "ok", [b, a]); // 変化なし
  assert.equal(third.events.length, 0);
});

test("ページ別ベースラインは独立（片方未取得でも他方は誤爆しない）", () => {
  const state = core.createState();
  const todo = core.getPageState(state, "yahoo-furima", "todo");
  const notif = core.getPageState(state, "yahoo-furima", "notification");

  // お知らせだけ先にベースライン取得
  check(notif, "ok", [item("z1", "message", "k1")]);
  // やることは初回なので、項目があっても通知しない
  const todoFirst = core.planCheck(todo, {
    site: "yahoo-furima", page: "todo", status: "ok",
    items: [item("z9", "purchase", "k9")], ts: 1000,
  });
  assert.equal(todoFirst.events.length, 0);
  // お知らせ側の新着は通常どおり通知される
  const notifNext = check(notif, "ok", [
    item("z2", "message", "k2"),
    item("z1", "message", "k1"),
  ]);
  assert.equal(notifNext.events.length, 1);
});

test("状態遷移時のみ1回送る（login_required / parse_error）", () => {
  const ps = core.createPageState();
  check(ps, "ok", [item("z1", "message", "k1")]); // baseline

  const e1 = check(ps, "login_required", []);
  assert.equal(e1.events.length, 1);
  assert.equal(e1.events[0].kind, "login_required");
  assert.equal(e1.heartbeatStatus, "login_required");

  const e2 = check(ps, "login_required", []); // 継続中は送らない
  assert.equal(e2.events.length, 0);

  // 復旧: 異常前から見えていた項目は再通知せず、異常中の新着だけ通知
  const e3 = check(ps, "ok", [
    item("z2", "message", "k2"),
    item("z1", "message", "k1"),
  ]);
  assert.equal(e3.events.length, 1);
  assert.equal(e3.events[0].dedupKey, "k2");
  assert.equal(ps.status, "ok");

  // 再度ログイン切れ → もう1回送り、dedup材料（counter）が変わる
  const e4 = check(ps, "login_required", []);
  assert.equal(e4.events.length, 1);
  assert.notEqual(e4.events[0].itemId, e1.events[0].itemId);

  // parse_error への遷移も1回だけ
  const e5 = check(ps, "parse_error", []);
  assert.equal(e5.events.length, 1);
  assert.equal(e5.events[0].kind, "parse_error");
  assert.equal(check(ps, "parse_error", []).events.length, 0);
});

test("送信キュー上限200件・溢れたら古い順に捨てdroppedCount加算", () => {
  const state = core.createState();
  const many = [];
  for (let i = 0; i < 250; i++) many.push({ dedupKey: "k" + i });
  const dropped = core.enqueueEvents(state, many);
  assert.equal(dropped, 50);
  assert.equal(state.queue.length, 200);
  assert.equal(state.queue[0].dedupKey, "k50"); // 古い順に破棄
  assert.equal(state.droppedCount, 50);
});

test("送信結果の分類と反映（成功/破棄/保持）", () => {
  assert.equal(core.classifySendStatus(200), "success");
  assert.equal(core.classifySendStatus(204), "success");
  assert.equal(core.classifySendStatus(400), "discard");
  assert.equal(core.classifySendStatus(401), "discard");
  assert.equal(core.classifySendStatus(403), "discard");
  assert.equal(core.classifySendStatus(500), "retain");
  assert.equal(core.classifySendStatus(503), "retain");
  assert.equal(core.classifySendStatus(null), "retain"); // 通信断・タイムアウト

  // 保持: キューと droppedCount が残る
  const s1 = core.createState();
  s1.queue = [{ dedupKey: "a" }];
  s1.droppedCount = 3;
  assert.equal(core.applySendOutcome(s1, 500, 111), "retain");
  assert.equal(s1.queue.length, 1);
  assert.equal(s1.droppedCount, 3);
  assert.equal(s1.lastSendErrorAt, 111);

  // 破棄: キューは消え lastAuthErrorAt に記録、droppedCount は保持
  const s2 = core.createState();
  s2.queue = [{ dedupKey: "a" }];
  s2.droppedCount = 3;
  assert.equal(core.applySendOutcome(s2, 401, 222), "discard");
  assert.equal(s2.queue.length, 0);
  assert.equal(s2.lastAuthErrorAt, 222);
  assert.equal(s2.lastAuthErrorStatus, 401);
  assert.equal(s2.droppedCount, 3);

  // 成功: キューと droppedCount がリセットされる
  const s3 = core.createState();
  s3.queue = [{ dedupKey: "a" }];
  s3.droppedCount = 3;
  assert.equal(core.applySendOutcome(s3, 200, 333), "success");
  assert.equal(s3.queue.length, 0);
  assert.equal(s3.droppedCount, 0);
  assert.equal(s3.lastSendAt, 333);
});

test("H2: 101件・200件でもチャンク分割でサーバー上限に収まる", () => {
  const mk = (n) =>
    Array.from({ length: n }, (_, i) => ({
      site: "yahoo-furima", page: "notification", kind: "message",
      dedupKey: "k" + i, ts: 1000, title: "",
    }));
  for (const n of [101, 200]) {
    const chunks = core.chunkEvents(mk(n), 200);
    assert.equal(chunks.flat().length, n);
    for (const c of chunks) {
      assert.ok(c.length <= 50, "chunk event cap");
      assert.ok(
        Buffer.byteLength(JSON.stringify({ events: c }), "utf8") < 32 * 1024,
        "chunk byte cap"
      );
    }
  }
});

test("H2: titleが長いイベントでもバイト上限で分割される", () => {
  const events = Array.from({ length: 100 }, (_, i) => ({
    site: "yahoo-furima", page: "notification", kind: "question",
    dedupKey: "k" + i, ts: 1000, title: "あ".repeat(200),
  }));
  const chunks = core.chunkEvents(events, 200);
  assert.ok(chunks.length > 2);
  for (const c of chunks) {
    assert.ok(
      Buffer.byteLength(JSON.stringify({ events: c }), "utf8") <= 20 * 1024,
      "20KB budget"
    );
  }
});

test("H2: チャンク成功分だけキューから削除される", () => {
  const s = core.createState();
  s.queue = [{ dedupKey: "a" }, { dedupKey: "b" }, { dedupKey: "c" }];
  s.droppedCount = 5;
  // heartbeat 同梱チャンク成功で droppedCount リセット
  assert.equal(core.applyChunkOutcome(s, 2, 200, 111, true), "success");
  assert.deepEqual(s.queue.map((e) => e.dedupKey), ["c"]);
  assert.equal(s.droppedCount, 0);
  // 400 はそのチャンクだけ破棄
  assert.equal(core.applyChunkOutcome(s, 1, 400, 222, false), "discard");
  assert.equal(s.queue.length, 0);
  assert.equal(s.lastAuthErrorStatus, 400);
});

test("H2: 413は too_large 分類で state を変えない", () => {
  assert.equal(core.classifySendStatus(413), "too_large");
  const s = core.createState();
  s.queue = [{ dedupKey: "a" }];
  assert.equal(core.applyChunkOutcome(s, 1, 413, 111, false), "too_large");
  assert.equal(s.queue.length, 1);
});

test("M1: network_error は状態も lastCheckAt も変えずイベントなし", () => {
  const ps = core.createPageState();
  check(ps, "ok", [item("z1", "message", "k1")], 1000);
  const before = ps.lastCheckAt;
  const r = check(ps, "network_error", [], 2000);
  assert.equal(r.events.length, 0);
  assert.equal(r.skipped, true);
  assert.equal(ps.status, "ok");
  assert.equal(ps.lastCheckAt, before);
  // 復旧後の新着は通常どおり通知される
  const next = check(ps, "ok", [item("z2", "message", "k2")], 3000);
  assert.equal(next.events.length, 1);
});
