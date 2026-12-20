"use strict";
const { test } = require("node:test");
const assert = require("node:assert/strict");

const sites = require("../sites.js");
const extract = require("../extract.js");

const site = sites.getSite("yahoo-furima");
const todoDef = sites.getPageDef(site, "todo");
const notifDef = sites.getPageDef(site, "notification");

// スパイクで確認した構造（ラベル／本文／相対時刻）を模したフィクスチャ。
// クラス名はハッシュ想定で、抽出が依存していないことも兼ねる。
function notifItem(label, body, href, time) {
  return (
    '<a class="sc-a1b2c3" href="' + href + '">' +
    '<div class="sc-d4e5f6">' + label + "</div>" +
    "<div>" + body + "</div>" +
    "<span>" + (time || "3分前") + "</span></a>"
  );
}
function page(itemsHtml) {
  return (
    "<html><head><title>お知らせ</title></head><body>" +
    "<header>ヘッダー</header><main>" + itemsHtml + "</main>" +
    "<footer>フッター</footer></body></html>"
  );
}

const TRADE = "https://paypayfleamarket-sec.yahoo.co.jp/item/z123456789/trade/seller";
const BULK = "https://paypayfleamarket.yahoo.co.jp/bulk/98765";
const QUESTION = "https://paypayfleamarket.yahoo.co.jp/item/z111222333/questioner";
const ITEM = "https://paypayfleamarket.yahoo.co.jp/item/z444555666";
const TOPICS = "https://paypayfleamarket.yahoo.co.jp/topics/campaign123";

test("ラベル→kind対応（確認済み8種）", () => {
  const cases = [
    ["お知らせ", TOPICS, null],
    ["いいね！", ITEM, null],
    ["取引完了", TRADE, "shipping_progress"],
    ["商品への質問", QUESTION, "question"],
    ["取引メッセージ", TRADE, "message"],
    ["商品の値下げ", ITEM, null],
    ["まとめ買いの相談", BULK, "consult"],
    ["いいね！した商品へのいいね", ITEM, null],
  ];
  for (const [label, href, expectedKind] of cases) {
    const r = extract.assessPage(
      site, notifDef, page(notifItem(label, "本文です", href))
    );
    assert.equal(r.status, "ok", label);
    if (expectedKind === null) {
      assert.equal(r.items.length, 0, label + " は対象外のはず");
    } else {
      assert.equal(r.items.length, 1, label);
      assert.equal(r.items[0].kind, expectedKind, label);
    }
  }
});

test("キャンペーン（お知らせ＋/topics/）は除外されるが正常判定", () => {
  const r = extract.assessPage(
    site, notifDef,
    page(notifItem("お知らせ", "クーポン配布中", TOPICS))
  );
  assert.equal(r.status, "ok");
  assert.equal(r.items.length, 0);
  assert.equal(r.notificationLinkCount, 1);
});

test("リンク先→項目ID抽出", () => {
  const cases = [
    [TRADE, "z123456789", "trade"],
    [QUESTION, "z111222333", "questioner"],
    [BULK, "bulk:98765", "bulk"],
    [ITEM, "z444555666", "item"],
    [ITEM + "/", "z444555666", "item"],
    [TOPICS, null, "topics"],
    ["https://paypayfleamarket.yahoo.co.jp/my/todo", null, null],
    // ホスト判定は classifyLink でなく assessPage 側（下で確認）
  ];
  for (const [href, expectedId, expectedType] of cases) {
    const url = new URL(href);
    const c = site.classifyLink(url);
    if (expectedType === null) {
      assert.equal(c, null, href);
    } else {
      assert.equal(c.itemId, expectedId, href);
      assert.equal(c.linkType, expectedType, href);
    }
  }
  // ホスト外リンクは抽出対象にならない
  const r = extract.assessPage(
    site, notifDef,
    page(notifItem("取引メッセージ", "本文", "https://example.com/item/z999/trade/seller"))
  );
  assert.equal(r.notificationLinkCount, 0);
  assert.equal(r.status, "parse_error");
});

test("dedupKey安定性（相対時刻が変わっても不変）", async () => {
  const html1 = page(notifItem("取引メッセージ", "本文", TRADE, "3分前"));
  const html2 = page(notifItem("取引メッセージ", "本文", TRADE, "2時間前"));
  const i1 = extract.assessPage(site, notifDef, html1).items[0];
  const i2 = extract.assessPage(site, notifDef, html2).items[0];
  const k1 = await extract.dedupKeyFor(site.id, "notification", i1.itemId, i1.kind);
  const k2 = await extract.dedupKeyFor(site.id, "notification", i2.itemId, i2.kind);
  assert.equal(k1, k2);
  assert.match(k1, /^[0-9a-f]{64}$/);
  // kind / page / 項目ID が変わればキーも変わる
  const k3 = await extract.dedupKeyFor(site.id, "notification", i1.itemId, "shipping_progress");
  const k4 = await extract.dedupKeyFor(site.id, "todo", i1.itemId, i1.kind);
  assert.notEqual(k1, k3);
  assert.notEqual(k1, k4);
});

test("空状態判定（やること）", () => {
  const empty = extract.assessPage(
    site, todoDef, page("<div>やることはまだありません</div>")
  );
  assert.equal(empty.status, "ok");
  assert.equal(empty.items.length, 0);
  assert.equal(empty.empty, true);

  // 空状態文言も項目リンクも無い → parse_error（0件だけでは判定しない）
  const broken = extract.assessPage(site, todoDef, page("<div>何か別の画面</div>"));
  assert.equal(broken.status, "parse_error");

  // 項目リンクがあれば空状態文言なしでも ok。やることの取引リンクは purchase 想定
  const withItem = extract.assessPage(
    site, todoDef, page(notifItem("発送してください", "本文", TRADE))
  );
  assert.equal(withItem.status, "ok");
  assert.equal(withItem.items[0].kind, "purchase");
});

test("parse_error判定（お知らせ・main欠落）", () => {
  const noLinks = extract.assessPage(site, notifDef, page("<div>お知らせ一覧</div>"));
  assert.equal(noLinks.status, "parse_error");

  const noMain = extract.assessPage(
    site, notifDef, "<html><body><div>エラー</div></body></html>"
  );
  assert.equal(noMain.status, "parse_error");
});

test("ログイン切れ判定", () => {
  const loginPage = extract.assessPage(
    site, notifDef,
    "<html><body><div>ログインしてください</div></body></html>"
  );
  assert.equal(loginPage.status, "login_required");

  // 通常コンテナが確認できれば、ログイン文言が混ざっていても ok
  const normal =
    "<html><body><main>" +
    notifItem("取引メッセージ", "本文", TRADE) +
    "<div>ログインしてご利用ください</div></main></body></html>";
  assert.equal(extract.assessPage(site, notifDef, normal).status, "ok");
});

test("title抽出とサニタイズ", () => {
  // 質問: 本文中の「…」内のみ
  const q = extract.assessPage(
    site, notifDef,
    page(notifItem("商品への質問", "「手作りブレスレット…」に質問があります", QUESTION))
  );
  assert.equal(q.items[0].title, "手作りブレスレット…");

  // 質問でも「」が無ければ空
  const q2 = extract.assessPage(
    site, notifDef,
    page(notifItem("商品への質問", "質問があります", QUESTION))
  );
  assert.equal(q2.items[0].title, "");

  // 質問以外は「」があっても title にしない（本文・商品名は読まない）
  const m = extract.assessPage(
    site, notifDef,
    page(notifItem("取引メッセージ", "「何か」について", TRADE))
  );
  assert.equal(m.items[0].title, "");

  // サニタイズ: 改行・制御文字除去、200文字上限
  assert.equal(extract.sanitizeTitle("a\nb\tc\u0001d"), "a b c d");
  assert.equal(extract.sanitizeTitle("あ".repeat(300)).length, 200);
  assert.equal(extract.sanitizeTitle(""), "");
  assert.equal(extract.sanitizeTitle(null), "");
});

test("ラベルがアンカー外（前後）にある構造でも抽出できる", () => {
  const labelBefore = page(
    "<div>商品への質問</div>" +
    '<a href="' + QUESTION + '">「天然石ブレスレット」に質問があります 5分前</a>'
  );
  const r1 = extract.assessPage(site, notifDef, labelBefore);
  assert.equal(r1.items.length, 1);
  assert.equal(r1.items[0].kind, "question");
  assert.equal(r1.items[0].title, "天然石ブレスレット");

  const labelAfter = page(
    '<a href="' + BULK + '"><img src="x.jpg"></a>' +
    "<div>まとめ買いの相談</div><div>相談が届いています</div>"
  );
  const r2 = extract.assessPage(site, notifDef, labelAfter);
  assert.equal(r2.items.length, 1);
  assert.equal(r2.items[0].kind, "consult");
  assert.equal(r2.items[0].itemId, "bulk:98765");
});

test("同一項目への複数アンカーは1件に統合される", () => {
  const html = page(
    '<a href="' + TRADE + '"><img src="x.jpg"></a>' +
    notifItem("取引メッセージ", "本文", TRADE)
  );
  const r = extract.assessPage(site, notifDef, html);
  assert.equal(r.items.length, 1);
  assert.equal(r.items[0].kind, "message");
});

test("本文中のラベル単語に引っ張られない（先頭ラベル優先）", () => {
  const r = extract.assessPage(
    site, notifDef,
    page(notifItem("取引メッセージ", "キャンセルは可能ですか", TRADE))
  );
  assert.equal(r.items.length, 1);
  assert.equal(r.items[0].kind, "message");
});

test("ラベルなしリンクの推定（bulk/questionerは確定、tradeは推測しない）", () => {
  const bulk = extract.assessPage(
    site, notifDef, page('<a href="' + BULK + '">相談</a>')
  );
  assert.equal(bulk.items[0].kind, "consult");

  const trade = extract.assessPage(
    site, notifDef, page('<a href="' + TRADE + '">取引</a>')
  );
  assert.equal(trade.status, "ok"); // 通知リンクとしては数える
  assert.equal(trade.items.length, 0); // kind不明のため通知しない
});
