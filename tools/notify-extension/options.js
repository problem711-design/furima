// options.js — トークン・ポート設定と状態表示。
(function () {
  "use strict";

  var TOKEN_KEY = "notifyToken";
  var PORT_KEY = "serverPort";
  var STATE_KEY = "notifyStateV1";
  var DEFAULT_PORT = 8080;

  var tokenInput = document.getElementById("token");
  var tokenState = document.getElementById("tokenState");
  var portInput = document.getElementById("port");
  var message = document.getElementById("message");
  var statusBox = document.getElementById("status");

  function fmtTime(ts) {
    if (!ts) return "—";
    return new Date(ts).toLocaleString("ja-JP");
  }

  async function refresh() {
    var settings = await chrome.storage.local.get([
      TOKEN_KEY,
      PORT_KEY,
      STATE_KEY,
    ]);
    tokenState.textContent = settings[TOKEN_KEY]
      ? "保存済み（変更する場合のみ入力してください）"
      : "未設定（未設定の間、イベントは送信されず保持されます）";
    portInput.value = settings[PORT_KEY] || DEFAULT_PORT;

    var state = settings[STATE_KEY];
    if (!state) {
      statusBox.textContent = "まだチェックが実行されていません。";
      return;
    }
    var lines = [];
    Object.keys(state.pages || {}).forEach(function (key) {
      var p = state.pages[key];
      lines.push(
        key +
          ": 状態=" +
          p.status +
          " / ベースライン=" +
          (p.baselineDone ? "取得済み" : "未取得") +
          " / 最終チェック=" +
          fmtTime(p.lastCheckAt)
      );
    });
    lines.push("送信待ちイベント: " + (state.queue || []).length + " 件");
    lines.push("溢れて破棄した件数（次回heartbeatに含む）: " + (state.droppedCount || 0));
    lines.push("最終送信成功: " + fmtTime(state.lastSendAt));
    lines.push("最終送信失敗（保持中）: " + fmtTime(state.lastSendErrorAt));
    lines.push(
      "最終認証エラー（破棄済み）: " +
        fmtTime(state.lastAuthErrorAt) +
        (state.lastAuthErrorStatus
          ? " (HTTP " + state.lastAuthErrorStatus + ")"
          : "")
    );
    statusBox.textContent = lines.join("\n");
  }

  document.getElementById("save").addEventListener("click", async function () {
    var port = parseInt(portInput.value, 10);
    // 送信先をフリマサーバーのポート範囲に限定する (L3)。
    if (!port || port < 8080 || port > 8129) {
      message.textContent = "ポートは8080〜8129で入力してください。";
      return;
    }
    var obj = {};
    obj[PORT_KEY] = port;
    if (tokenInput.value) {
      obj[TOKEN_KEY] = tokenInput.value.trim();
    }
    await chrome.storage.local.set(obj);
    tokenInput.value = "";
    message.textContent = "保存しました。";
    refresh();
  });

  document
    .getElementById("clearToken")
    .addEventListener("click", async function () {
      await chrome.storage.local.remove(TOKEN_KEY);
      tokenInput.value = "";
      message.textContent = "トークンを消去しました。";
      refresh();
    });

  document
    .getElementById("manualCheck")
    .addEventListener("click", async function () {
      message.textContent = "確認中…（対象ページのタブが必要です）";
      try {
        var results = await chrome.runtime.sendMessage({
          type: "manualCheck",
        });
        message.textContent = "確認結果: " + JSON.stringify(results);
      } catch (e) {
        message.textContent = "確認に失敗しました: " + e.message;
      }
      refresh();
    });

  refresh();
})();
