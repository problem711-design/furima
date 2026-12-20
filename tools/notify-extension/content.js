// content.js — 対象2ページでのみ動く内容スクリプト。
//
// 役割は fetch（同一オリジンGET）と解析だけ。閲覧のみで、
// 返信・出品等の操作は一切しない能力しか持たない:
//   - DOM を書き換えない、クリックしない、フォームを送らない
//   - fetch は GET のみ、対象2ページのURLのみ
//
// どちらのページのタブからでも両ページを fetch できる（同一オリジン）。
// そのため常駐タブはどちらか1枚でよい。タブが閉じていれば
// サービスワーカー側でその回をスキップし、heartbeat 途絶で検知される。
(function () {
  "use strict";

  var site = NotifySites.getSite("yahoo-furima");
  var FETCH_TIMEOUT_MS = 15000;
  var checking = false;

  function ownPageDef() {
    return NotifySites.pageDefForPath(site, location.pathname);
  }

  // 1ページ分を fetch して解析結果を返す。
  // 返り値: { site, page, status, items: [{itemId, kind, title}] }
  async function checkPage(page) {
    var pageDef = NotifySites.getPageDef(site, page);
    if (!pageDef) {
      return { site: site.id, page: page, status: "parse_error", items: [] };
    }
    var controller = new AbortController();
    var timer = setTimeout(function () {
      controller.abort();
    }, FETCH_TIMEOUT_MS);
    var response;
    try {
      response = await fetch(pageDef.url, {
        method: "GET",
        credentials: "include",
        redirect: "manual", // ログイン切れのリダイレクトを検知するため
        cache: "no-store",
        headers: { Accept: "text/html" },
        signal: controller.signal,
      });
    } catch (e) {
      // 通信断・タイムアウト。heartbeat 上は parse_error として扱う。
      return { site: site.id, page: page, status: "parse_error", items: [] };
    } finally {
      clearTimeout(timer);
    }

    // redirect:"manual" ではリダイレクト時に opaqueredirect になる。
    if (response.type === "opaqueredirect" || response.status === 0) {
      return {
        site: site.id,
        page: page,
        status: "login_required",
        items: [],
      };
    }
    // 万一リダイレクトを辿っていたら、/my/ 外への遷移はログイン切れ扱い。
    if (response.redirected) {
      try {
        var finalPath = new URL(response.url).pathname;
        if (finalPath.indexOf("/my/") !== 0) {
          return {
            site: site.id,
            page: page,
            status: "login_required",
            items: [],
          };
        }
      } catch (e) {
        /* URL解析失敗時は本文判定に任せる */
      }
    }
    if (!response.ok) {
      return {
        site: site.id,
        page: page,
        status:
          response.status === 401 || response.status === 403
            ? "login_required"
            : "parse_error",
        items: [],
      };
    }

    var html;
    try {
      html = await response.text();
    } catch (e) {
      return { site: site.id, page: page, status: "parse_error", items: [] };
    }
    var assessed = NotifyExtract.assessPage(site, pageDef, html);
    return {
      site: site.id,
      page: page,
      status: assessed.status,
      items: assessed.items,
    };
  }

  async function runCheck(page) {
    if (checking) return { busy: true };
    checking = true;
    try {
      return await checkPage(page);
    } finally {
      checking = false;
    }
  }

  var own = ownPageDef();

  // サービスワーカーへ長寿命 Port を張る（tabs 権限なしで
  // ワーカー側からチェック依頼を受け取るため）。
  // ワーカーが再起動して切断されたら張り直す。
  function connect() {
    if (!chrome.runtime || !chrome.runtime.id) return; // 拡張無効化後
    var port;
    try {
      port = chrome.runtime.connect({ name: "notify" });
    } catch (e) {
      return;
    }
    port.onMessage.addListener(function (message) {
      if (message && message.type === "check" && message.page) {
        runCheck(message.page).then(
          function (result) {
            try {
              port.postMessage({
                type: "checkResponse",
                requestId: message.requestId,
                result: result,
              });
            } catch (e) {
              /* 切断済みならワーカー側が次タブを試す */
            }
          },
          function () {
            try {
              port.postMessage({
                type: "checkResponse",
                requestId: message.requestId,
                result: {
                  site: site.id,
                  page: message.page,
                  status: "parse_error",
                  items: [],
                },
              });
            } catch (e) {
              /* 同上 */
            }
          }
        );
      }
    });
    port.onDisconnect.addListener(function () {
      void chrome.runtime.lastError;
      setTimeout(connect, 5000);
    });
    if (own) {
      port.postMessage({ type: "register", page: own.page });
    }
  }
  connect();

  // 起動時: 自ページを1回チェックする。
  // - インストール直後のベースライン取得
  // - 再ログイン後にこのページへ戻ってきた際の login_required 自動解除
  // 短時間の再読み込み連打はサービスワーカー側で間引く。
  if (own) {
    setTimeout(function () {
      runCheck(own.page).then(function (result) {
        if (result && !result.busy) {
          chrome.runtime.sendMessage(
            { type: "result", result: result, immediate: true },
            function () {
              void chrome.runtime.lastError;
            }
          );
        }
      });
    }, 1000);
  }
})();
