// sites.js — サイト別設定表。
//
// 将来メルカリ等を追加する場合は、ここにサイト定義を1つ足し、
// manifest.json の content_scripts.matches に対象ページを足すだけでよい。
// 差分検知・dedup・heartbeat・送信・失敗保持（core.js / background.js）は
// サイト非依存の共通経路であり、サイト追加時に触る必要はない。
//
// このファイルは DOM 非依存の純粋モジュール:
//   - ブラウザ（content script / service worker）では globalThis.NotifySites
//   - Node（単体テスト）では module.exports
(function (global) {
  "use strict";

  // 通知対象 kind の全体集合（共通経路側の許可リストとしても使う）。
  var NOTIFY_KINDS = [
    "purchase", // 新規購入・要発送（やること側想定）
    "shipping_progress", // 発送・配送・取引完了の進捗
    "cancel", // キャンセル
    "consult", // まとめ買いの相談
    "question", // 商品への質問
    "message", // 取引メッセージ
    "login_required", // ログイン切れ（合成イベント）
    "parse_error", // 解析不能（合成イベント）
  ];

  var SITES = [
    {
      id: "yahoo-furima",
      origin: "https://paypayfleamarket.yahoo.co.jp",
      // リンク先として許容するホスト（取引ページは -sec サブドメイン）。
      linkHosts: [
        "paypayfleamarket.yahoo.co.jp",
        "paypayfleamarket-sec.yahoo.co.jp",
      ],
      pages: [
        {
          page: "todo",
          url: "https://paypayfleamarket.yahoo.co.jp/my/todo",
          path: "/my/todo",
          // 空状態文言。これがあれば「項目0件でも正常」と判定する。
          emptyText: "やることはまだありません",
        },
        {
          page: "notification",
          url: "https://paypayfleamarket.yahoo.co.jp/my/notification",
          path: "/my/notification",
          emptyText: null,
        },
      ],
      // 種類ラベル（赤字）→ kind。null は「通知対象外」。
      // スパイクで確認済みの8種が先頭ブロック。
      labelToKind: {
        "お知らせ": null, // キャンペーン等は全てこのラベル。対象外。
        "いいね！": null,
        "取引完了": "shipping_progress",
        "商品への質問": "question",
        "取引メッセージ": "message",
        "商品の値下げ": null,
        "まとめ買いの相談": "consult",
        "いいね！した商品へのいいね": null,
        // --- 以下は未確認（やること項目DOM未確認のため推測で用意） ---
        // 実購入時に実際のラベル文言を確認して調整すること。
        "購入されました": "purchase",
        "新規購入": "purchase",
        "発送してください": "purchase",
        "発送しました": "shipping_progress",
        "配送中": "shipping_progress",
        "取引キャンセル": "cancel",
        "キャンセル": "cancel",
      },
      // ログイン要求らしい文言。ただし通常コンテナ（main＋項目/空状態）が
      // 確認できた場合はこちらを優先しない（ヘッダ等への混入で誤爆しないため）。
      loginPhrases: [
        "ログインしてください",
        "ログインが必要です",
        "ログインしてご利用",
        "ログインして確認",
        "再度ログイン",
      ],
      // リンク先パターン判定。href（絶対URL化済み）を受け取り、
      // { itemId, linkType } または null を返す。
      // itemId は dedupKey の材料になる正規化済み項目ID。
      classifyLink: function (url) {
        var m;
        // 取引ページ: /item/z数字/trade/seller
        m = url.pathname.match(/^\/item\/(z\d+)\/trade\/seller\/?$/);
        if (m) return { itemId: m[1], linkType: "trade" };
        // 質問ページ: /item/z数字/questioner
        m = url.pathname.match(/^\/item\/(z\d+)\/questioner\/?$/);
        if (m) return { itemId: m[1], linkType: "questioner" };
        // まとめ買い相談: /bulk/数字
        m = url.pathname.match(/^\/bulk\/(\d+)\/?$/);
        if (m) return { itemId: "bulk:" + m[1], linkType: "bulk" };
        // 商品ページ: /item/z数字
        m = url.pathname.match(/^\/item\/(z\d+)\/?$/);
        if (m) return { itemId: m[1], linkType: "item" };
        // キャンペーン等: /topics/...（通知リンクとしては数えるが対象外）
        if (/^\/topics\//.test(url.pathname)) {
          return { itemId: null, linkType: "topics" };
        }
        return null;
      },
      // ラベルが取れなかった場合の、リンク種別＋ページからの kind 推定。
      // null を返したら通知対象外（推測で誤爆させない）。
      kindFromLink: function (page, linkType) {
        if (linkType === "bulk") return "consult";
        if (linkType === "questioner") return "question";
        if (page === "todo" && (linkType === "trade" || linkType === "item")) {
          // やることに出る取引・商品リンクは要発送（新規購入）想定。
          return "purchase";
        }
        // お知らせ側の trade リンクは取引メッセージ/取引完了のどちらか
        // ラベルなしでは判別できないため推測しない。
        // お知らせ側の item リンクはいいね系が主のため対象外。
        return null;
      },
    },
  ];

  function getSite(siteId) {
    for (var i = 0; i < SITES.length; i++) {
      if (SITES[i].id === siteId) return SITES[i];
    }
    return null;
  }

  function getPageDef(site, page) {
    for (var i = 0; i < site.pages.length; i++) {
      if (site.pages[i].page === page) return site.pages[i];
    }
    return null;
  }

  // pathname（末尾スラッシュ許容）からページ定義を引く。
  function pageDefForPath(site, pathname) {
    var normalized = pathname.replace(/\/+$/, "") || "/";
    for (var i = 0; i < site.pages.length; i++) {
      if (site.pages[i].path === normalized) return site.pages[i];
    }
    return null;
  }

  var api = {
    NOTIFY_KINDS: NOTIFY_KINDS,
    SITES: SITES,
    getSite: getSite,
    getPageDef: getPageDef,
    pageDefForPath: pageDefForPath,
  };

  global.NotifySites = api;
  if (typeof module !== "undefined" && module.exports) {
    module.exports = api;
  }
})(typeof globalThis !== "undefined" ? globalThis : this);
