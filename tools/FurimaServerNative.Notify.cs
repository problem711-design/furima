using System;
using System.Collections.Generic;
using System.IO;
using System.Net;
using System.Text;
using Newtonsoft.Json;
using Newtonsoft.Json.Linq;

// Yahoo!フリマ通知監視 (PLAN_YAHOO_FURIMA_NOTIFY.md) の通知キュー HTTP 層。
// 認証は FurimaServerNative.Auth.cs の /api/notify/* 分岐で済んでいる前提。
// 状態遷移は NotifyQueue.cs、ここは入出力検証と永続化だけを担う。
// C# 5 互換で書くこと (文字列補間・?.・nameof 禁止)。

internal partial class FurimaServerNative
{
    private static readonly object notifyLock = new object();
    private static NotifyQueueState notifyState = null;
    private const int NotifyMaxBodyBytes = 32 * 1024;
    private const int NotifyMaxEventsPerPost = 100;

    private static string GetNotifyQueuePath()
    {
        string dir = SyncStore.SyncDir;
        if (string.IsNullOrEmpty(dir)) return "";
        return Path.Combine(dir, "notify_queue.json");
    }

    // notifyLock 保持中に呼ぶこと。初回だけファイルから読み、無ければ新規作成する。
    private static NotifyQueueState LoadNotifyStateLocked()
    {
        if (notifyState != null) return notifyState;
        string path = GetNotifyQueuePath();
        NotifyQueueState loaded = null;
        if (!string.IsNullOrEmpty(path) && (File.Exists(path) || File.Exists(path + ".bak")))
        {
            bool recovered;
            string errDetail;
            loaded = AtomicFileWriter.ReadJsonWithBackup<NotifyQueueState>(
                path,
                delegate(NotifyQueueState s) { return s != null && !string.IsNullOrEmpty(s.epoch); },
                out recovered,
                out errDetail);
            if (loaded == null && !string.IsNullOrEmpty(errDetail))
            {
                string corrupt = AtomicFileWriter.QuarantineCorruptFile(path);
                Console.WriteLine("[警告] notify_queue.json の読み込みに失敗しました: " + errDetail +
                    (string.IsNullOrEmpty(corrupt) ? "" : " (退避: " + corrupt + ")"));
            }
        }
        notifyState = loaded != null ? loaded : NotifyQueue.CreateEmpty();
        NotifyQueue.Normalize(notifyState);
        return notifyState;
    }

    // notifyLock 保持中に呼ぶこと。保存失敗は false (呼び出し側で 500 にする)。
    private static bool SaveNotifyStateLocked()
    {
        string path = GetNotifyQueuePath();
        if (string.IsNullOrEmpty(path))
        {
            notifyState = null;
            return false;
        }
        try
        {
            AtomicFileWriter.WriteTextAtomic(path,
                JsonConvert.SerializeObject(notifyState, Formatting.Indented), true);
            return true;
        }
        catch (Exception ex)
        {
            Console.WriteLine("[警告] notify_queue.json の保存に失敗しました: " + ex.Message);
            // 未永続化の変更をメモリに残さない (M3)。次回アクセスで
            // ファイルから読み直す。呼び出し側は 500 を返すため、
            // 拡張側は保持して再送し、dedupKey で二重登録は防げる。
            notifyState = null;
            return false;
        }
    }

    private static long NotifyNowMs()
    {
        return DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
    }

    private static void SendNotifyError(HttpListenerResponse res, int status, string message)
    {
        res.StatusCode = status;
        SendJson(res, new Dictionary<string, object>
        {
            { "status", "error" },
            { "message", message }
        });
    }

    // リクエストボディを上限付きで読み、JObject として返す。失敗時は null。
    private static JObject ReadNotifyJsonBody(HttpListenerRequest req, HttpListenerResponse res)
    {
        byte[] bytes;
        bool tooLarge;
        if (!TryReadStreamWithLimit(req.InputStream, NotifyMaxBodyBytes, out bytes, out tooLarge))
        {
            SendNotifyError(res, tooLarge ? 413 : 400,
                tooLarge ? "リクエストが大きすぎます" : "リクエスト形式が不正です");
            return null;
        }
        try
        {
            string text = Encoding.UTF8.GetString(bytes);
            if (string.IsNullOrWhiteSpace(text)) return new JObject();
            JObject obj = JObject.Parse(text);
            return obj;
        }
        catch
        {
            SendNotifyError(res, 400, "リクエスト形式が不正です");
            return null;
        }
    }

    private static string GetStringField(JObject obj, string name)
    {
        if (obj == null) return null;
        JToken token = obj[name];
        if (token == null || token.Type != JTokenType.String) return null;
        return token.Value<string>();
    }

    private static long GetLongField(JObject obj, string name, long fallback)
    {
        if (obj == null) return fallback;
        JToken token = obj[name];
        if (token == null) return fallback;
        if (token.Type == JTokenType.Integer) return token.Value<long>();
        return fallback;
    }

    // POST /api/notify/events (拡張からの登録。書き込み専用トークン認証済み)
    private static void HandleNotifyPostEvents(HttpListenerRequest req, HttpListenerResponse res)
    {
        JObject body = ReadNotifyJsonBody(req, res);
        if (body == null) return;

        long nowMs = NotifyNowMs();
        var incoming = new List<NotifyEvent>();
        JToken eventsToken = body["events"];
        if (eventsToken != null && eventsToken.Type != JTokenType.Null)
        {
            JArray eventsArray = eventsToken as JArray;
            if (eventsArray == null || eventsArray.Count > NotifyMaxEventsPerPost)
            {
                SendNotifyError(res, 400, "events の形式が不正です");
                return;
            }
            foreach (JToken item in eventsArray)
            {
                JObject evObj = item as JObject;
                if (evObj == null)
                {
                    SendNotifyError(res, 400, "events の形式が不正です");
                    return;
                }
                string site = GetStringField(evObj, "site");
                string page = GetStringField(evObj, "page");
                string kind = GetStringField(evObj, "kind");
                string dedupKey = GetStringField(evObj, "dedupKey");
                string title = GetStringField(evObj, "title") ?? "";
                long ts = GetLongField(evObj, "ts", 0);
                if (!NotifyQueue.IsValidSite(site) || !NotifyQueue.IsAllowedPage(page) ||
                    !NotifyQueue.IsAllowedKind(kind) || !NotifyQueue.IsValidDedupKey(dedupKey))
                {
                    SendNotifyError(res, 400, "イベントの項目が不正です");
                    return;
                }
                if (ts <= 0 || ts > nowMs + 24L * 60L * 60L * 1000L)
                {
                    ts = nowMs;
                }
                incoming.Add(new NotifyEvent
                {
                    site = site,
                    page = page,
                    kind = kind,
                    dedupKey = dedupKey,
                    ts = ts,
                    title = title
                });
            }
        }

        string hbSite = null;
        string hbPage = null;
        string hbStatus = null;
        long hbDropped = 0;
        bool hasHeartbeat = false;
        JObject hbObj = body["heartbeat"] as JObject;
        if (hbObj != null)
        {
            hbSite = GetStringField(hbObj, "site");
            hbPage = GetStringField(hbObj, "page");
            hbStatus = GetStringField(hbObj, "status");
            // heartbeat の ts は参考値。lastSeenAt は受信時刻で記録する (M4)。
            hbDropped = GetLongField(hbObj, "droppedCount", 0);
            if (!NotifyQueue.IsValidSite(hbSite) || !NotifyQueue.IsAllowedPage(hbPage) ||
                !NotifyQueue.IsAllowedHeartbeatStatus(hbStatus) || hbDropped < 0)
            {
                SendNotifyError(res, 400, "heartbeat の項目が不正です");
                return;
            }
            hasHeartbeat = true;
        }

        int accepted = 0;
        int duplicates = 0;
        lock (notifyLock)
        {
            NotifyQueueState state = LoadNotifyStateLocked();
            foreach (NotifyEvent ev in incoming)
            {
                long id = NotifyQueue.AddEvent(state, ev, nowMs);
                if (id > 0) accepted++;
                else duplicates++;
            }
            if (hasHeartbeat)
            {
                NotifyQueue.UpdateHeartbeat(state, hbSite, hbPage, nowMs, hbDropped, hbStatus);
            }
            NotifyQueue.Prune(state, nowMs);
            if (!SaveNotifyStateLocked())
            {
                SendNotifyError(res, 500, "通知キューの保存に失敗しました");
                return;
            }
        }

        SendJson(res, new Dictionary<string, object>
        {
            { "status", "ok" },
            { "accepted", accepted },
            { "duplicates", duplicates },
            { "serverTime", nowMs }
        });
    }

    // GET /api/notify/events (Muse からの参照。カーソルは進めない)
    private static void HandleNotifyGetEvents(HttpListenerResponse res)
    {
        long nowMs = NotifyNowMs();
        Dictionary<string, object> payload;
        lock (notifyLock)
        {
            NotifyQueueState state = LoadNotifyStateLocked();
            NotifyQueue.Prune(state, nowMs);
            List<NotifyEvent> unacked = NotifyQueue.GetUnacked(state, 0);

            var eventList = new List<Dictionary<string, object>>();
            long maxId = state.ackCursor;
            foreach (NotifyEvent ev in unacked)
            {
                eventList.Add(new Dictionary<string, object>
                {
                    { "id", ev.id },
                    { "site", ev.site ?? "" },
                    { "page", ev.page ?? "" },
                    { "kind", ev.kind ?? "" },
                    { "dedupKey", ev.dedupKey ?? "" },
                    { "ts", ev.ts },
                    { "title", ev.title ?? "" },
                    { "receivedAt", ev.receivedAt }
                });
                if (ev.id > maxId) maxId = ev.id;
            }

            var heartbeatList = new List<Dictionary<string, object>>();
            foreach (NotifyHeartbeat hb in state.heartbeats)
            {
                if (hb == null) continue;
                heartbeatList.Add(new Dictionary<string, object>
                {
                    { "site", hb.site ?? "" },
                    { "page", hb.page ?? "" },
                    { "lastSeenAt", hb.lastSeenAt },
                    { "droppedCount", hb.droppedCount },
                    { "status", hb.status ?? "" },
                    { "alertSent", hb.alertSent }
                });
            }

            payload = new Dictionary<string, object>
            {
                { "status", "ok" },
                { "epoch", state.epoch },
                { "ackCursor", state.ackCursor },
                { "maxId", maxId },
                { "events", eventList },
                { "heartbeats", heartbeatList },
                { "serverTime", nowMs }
            };
        }
        SendJson(res, payload);
    }

    // POST /api/notify/ack (報告成功後にカーソルを前進させる)
    private static void HandleNotifyAck(HttpListenerRequest req, HttpListenerResponse res)
    {
        JObject body = ReadNotifyJsonBody(req, res);
        if (body == null) return;
        string epoch = GetStringField(body, "epoch");
        long cursor = GetLongField(body, "cursor", -1);
        if (string.IsNullOrEmpty(epoch) || cursor < 0)
        {
            SendNotifyError(res, 400, "epoch と cursor が必要です");
            return;
        }

        lock (notifyLock)
        {
            NotifyQueueState state = LoadNotifyStateLocked();
            if (!NotifyQueue.Ack(state, epoch, cursor))
            {
                SendNotifyError(res, 409, "epoch が一致しません。再取得してください");
                return;
            }
            // heartbeat 途絶アラート済みフラグの更新も同じ入口で受ける (任意)。
            JArray alertArray = body["heartbeatAlertSent"] as JArray;
            if (alertArray != null)
            {
                foreach (JToken item in alertArray)
                {
                    JObject entry = item as JObject;
                    if (entry == null) continue;
                    string site = GetStringField(entry, "site");
                    string page = GetStringField(entry, "page");
                    foreach (NotifyHeartbeat hb in state.heartbeats)
                    {
                        if (hb != null && hb.site == site && hb.page == page)
                        {
                            hb.alertSent = true;
                        }
                    }
                }
            }
            if (!SaveNotifyStateLocked())
            {
                SendNotifyError(res, 500, "通知キューの保存に失敗しました");
                return;
            }
            SendJson(res, new Dictionary<string, object>
            {
                { "status", "ok" },
                { "epoch", state.epoch },
                { "ackCursor", state.ackCursor }
            });
        }
    }
}
