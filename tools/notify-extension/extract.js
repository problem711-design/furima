// extract.js — HTML文字列からの通知抽出（DOM非依存の純粋関数群）。
//
// クラス名は styled-components のハッシュで不安定なため一切使わない。
// 抽出の手がかりは次の3つだけ:
//   1. <main> 要素の範囲
//   2. 種類ラベルの文言（sites.js の labelToKind）
//   3. リンク先URLのパターン（sites.js の classifyLink）
//
// 本文・ユーザー名は読まない。title は質問通知の本文中「…」内のみ試みる。
//
// ブラウザでは globalThis.NotifyExtract、Node では module.exports。
(function (global) {
  "use strict";

  var TITLE_MAX = 200;

  function decodeEntities(s) {
    return String(s)
      .replace(/&#x([0-9a-fA-F]+);/g, function (_, hex) {
        return String.fromCodePoint(parseInt(hex, 16));
      })
      .replace(/&#(\d+);/g, function (_, dec) {
        return String.fromCodePoint(parseInt(dec, 10));
      })
      .replace(/&quot;/g, '"')
      .replace(/&apos;/g, "'")
      .replace(/&#39;/g, "'")
      .replace(/&nbsp;/g, " ")
      .replace(/&lt;/g, "<")
      .replace(/&gt;/g, ">")
      .replace(/&amp;/g, "&"); // &amp; は最後に解く（二重デコード防止）
  }

  // HTML断片 → プレーンテキスト。script/style の中身は捨てる。
  function stripTags(html) {
    var noScript = String(html)
      .replace(/<script\b[\s\S]*?<\/script\s*>/gi, " ")
      .replace(/<style\b[\s\S]*?<\/style\s*>/gi, " ");
    var text = noScript.replace(/<[^>]*>/g, " ");
    return normalizeSpace(decodeEntities(text));
  }

  function normalizeSpace(s) {
    return String(s).replace(/\s+/g, " ").trim();
  }

  // title サニタイズ: 改行・制御文字除去、空白圧縮、最大200文字。
  function sanitizeTitle(s) {
    if (!s) return "";
    var cleaned = String(s)
      .replace(/[\u0000-\u001F\u007F]/g, " ")
      .replace(/\s+/g, " ")
      .trim();
    if (cleaned.length > TITLE_MAX) cleaned = cleaned.slice(0, TITLE_MAX);
    return cleaned;
  }

  // <main>...</main> の中身を取り出す。無ければ null。
  // main の入れ子は想定しない（HTML仕様上も不可）。
  function extractMainHtml(html) {
    var m = String(html).match(/<main\b[^>]*>([\s\S]*?)<\/main\s*>/i);
    return m ? m[1] : null;
  }

  // main 内の全アンカーを { href, text, start, end } で返す。
  // start/end は mainHtml 内の位置（前後文脈の切り出し用）。
  function findAnchors(mainHtml) {
    var anchors = [];
    var re = /<a\b[^>]*?href\s*=\s*(?:"([^"]*)"|'([^']*)')[^>]*>([\s\S]*?)<\/a\s*>/gi;
    var m;
    while ((m = re.exec(mainHtml)) !== null) {
      anchors.push({
        href: decodeEntities(m[1] !== undefined ? m[1] : m[2] || ""),
        text: stripTags(m[3]),
        start: m.index,
        end: m.index + m[0].length,
      });
    }
    return anchors;
  }

  // ラベル一覧を長い順に（「いいね！した商品へのいいね」が
  // 「いいね！」に先に食われないように）。
  function sortedLabels(site) {
    return Object.keys(site.labelToKind).sort(function (a, b) {
      return b.length - a.length;
    });
  }

  // テキスト中からラベルを探す。複数あれば「最後に現れるもの」を返す
  // （直前文脈では項目に最も近いラベルが末尾側に来るため）。
  function findLabelLast(site, text) {
    if (!text) return null;
    var labels = sortedLabels(site);
    var best = null;
    var bestPos = -1;
    for (var i = 0; i < labels.length; i++) {
      var pos = text.lastIndexOf(labels[i]);
      if (pos > bestPos) {
        bestPos = pos;
        best = labels[i];
      }
    }
    return best;
  }

  // テキスト中から最初に現れるラベル（直後文脈用）。
  function findLabelFirst(site, text) {
    if (!text) return null;
    var labels = sortedLabels(site);
    var best = null;
    var bestPos = Infinity;
    for (var i = 0; i < labels.length; i++) {
      var pos = text.indexOf(labels[i]);
      if (pos !== -1 && pos < bestPos) {
        bestPos = pos;
        best = labels[i];
      }
    }
    return best;
  }

  // 質問通知の商品名: 本文中の「…」内のみ。取れなければ空。
  function extractQuotedTitle(text) {
    if (!text) return "";
    var m = String(text).match(/「([^」]{1,300})」/);
    return m ? sanitizeTitle(m[1]) : "";
  }

  function containsLoginPhrase(site, text) {
    if (!text) return false;
    for (var i = 0; i < site.loginPhrases.length; i++) {
      if (text.indexOf(site.loginPhrases[i]) !== -1) return true;
    }
    return false;
  }

  // ページHTMLを評価する。
  // 返り値: {
  //   status: "ok" | "parse_error" | "login_required",
  //   items: [{ itemId, kind, title }],   // 通知対象のみ
  //   notificationLinkCount: number,      // 対象外含む通知リンク数
  //   empty: boolean,                     // 空状態文言あり
  // }
  //
  // parse_error 判定（「0件」では判定しない）:
  //   - main 要素が無い
  //   - やること: 空状態文言も項目リンクも無い
  //   - お知らせ: 通知リンクが1件も無い
  // ただしログイン要求文言があれば login_required を優先する。
  // 通常コンテナが確認できた場合はログイン文言があっても ok。
  function assessPage(site, pageDef, html) {
    var mainHtml = extractMainHtml(html);
    if (mainHtml === null) {
      var wholeText = stripTags(html);
      return {
        status: containsLoginPhrase(site, wholeText)
          ? "login_required"
          : "parse_error",
        items: [],
        notificationLinkCount: 0,
        empty: false,
      };
    }

    var mainText = stripTags(mainHtml);
    var empty = !!(
      pageDef.emptyText && mainText.indexOf(pageDef.emptyText) !== -1
    );
    var anchors = findAnchors(mainHtml);

    var notificationLinkCount = 0;
    var itemLinkCount = 0;
    // 同一項目への複数アンカー（サムネ＋本文など）を itemId+kind で統合。
    var byKey = {};
    var order = [];

    for (var i = 0; i < anchors.length; i++) {
      var anchor = anchors[i];
      var url;
      try {
        url = new URL(anchor.href, site.origin);
      } catch (e) {
        continue;
      }
      if (site.linkHosts.indexOf(url.hostname) === -1) continue;
      var classified = site.classifyLink(url);
      if (!classified) continue;

      notificationLinkCount++;
      if (classified.linkType !== "topics") itemLinkCount++;
      if (!classified.itemId) continue; // キャンペーン等は対象外

      // ラベル探索: アンカー内 → 直前文脈（前アンカー終端から）→ 直後文脈。
      // アンカー内ではラベルが先頭要素のため最初の出現を採る
      // （本文中に「キャンセル」等の単語があっても引っ張られない）。
      var label = findLabelFirst(site, anchor.text);
      var contextText = anchor.text;
      if (!label) {
        var prevEnd = i > 0 ? anchors[i - 1].end : 0;
        var beforeText = stripTags(mainHtml.slice(prevEnd, anchor.start));
        label = findLabelLast(site, beforeText.slice(-300));
        if (label) contextText = beforeText + " " + anchor.text;
      }
      if (!label) {
        var nextStart =
          i + 1 < anchors.length ? anchors[i + 1].start : mainHtml.length;
        var afterText = stripTags(mainHtml.slice(anchor.end, nextStart));
        label = findLabelFirst(site, afterText.slice(0, 500));
        if (label) contextText = anchor.text + " " + afterText;
      }

      var kind;
      if (label !== null && label !== undefined) {
        kind = site.labelToKind[label]; // null = 対象外
      } else {
        kind = site.kindFromLink(pageDef.page, classified.linkType);
      }
      if (!kind) continue;

      // title は質問のみ「…」内から。他 kind は商品名が取れない前提で空。
      var title =
        kind === "question" ? extractQuotedTitle(contextText) : "";

      var key = classified.itemId + "|" + kind;
      if (byKey[key]) {
        if (!byKey[key].title && title) byKey[key].title = title;
      } else {
        byKey[key] = { itemId: classified.itemId, kind: kind, title: title };
        order.push(key);
      }
    }

    var items = order.map(function (k) {
      return byKey[k];
    });

    var valid;
    if (pageDef.page === "todo") {
      valid = empty || itemLinkCount > 0;
    } else {
      valid = notificationLinkCount > 0;
    }

    if (!valid) {
      return {
        status: containsLoginPhrase(site, mainText)
          ? "login_required"
          : "parse_error",
        items: [],
        notificationLinkCount: notificationLinkCount,
        empty: empty,
      };
    }

    return {
      status: "ok",
      items: items,
      notificationLinkCount: notificationLinkCount,
      empty: empty,
    };
  }

  // dedupKey: SHA-256(site + page + 項目ID + kind)。
  // 相対表示時刻は含めないため、時刻表示が変わっても不変。
  // ブラウザ（https / service worker）と Node 19+ の両方で
  // globalThis.crypto.subtle が使える。
  function dedupKeyFor(siteId, page, itemId, kind) {
    var input = [siteId, page, itemId, kind].join("|");
    var bytes = new TextEncoder().encode(input);
    return global.crypto.subtle.digest("SHA-256", bytes).then(function (buf) {
      var hex = "";
      var view = new Uint8Array(buf);
      for (var i = 0; i < view.length; i++) {
        hex += view[i].toString(16).padStart(2, "0");
      }
      return hex;
    });
  }

  var api = {
    TITLE_MAX: TITLE_MAX,
    decodeEntities: decodeEntities,
    stripTags: stripTags,
    sanitizeTitle: sanitizeTitle,
    extractMainHtml: extractMainHtml,
    findAnchors: findAnchors,
    extractQuotedTitle: extractQuotedTitle,
    containsLoginPhrase: containsLoginPhrase,
    assessPage: assessPage,
    dedupKeyFor: dedupKeyFor,
  };

  global.NotifyExtract = api;
  if (typeof module !== "undefined" && module.exports) {
    module.exports = api;
  }
})(typeof globalThis !== "undefined" ? globalThis : this);
