using System;
using System.Collections.Generic;

// Yahoo!フリマ通知監視 (PLAN_YAHOO_FURIMA_NOTIFY.md) の通知キュー中核。
// HTTP・JSON 変換・永続化ファイル IO は FurimaServerNative.Notify.cs 側が担い、
// ここは状態遷移だけを持つ (単体テストで直接検証できるようにするため)。
// C# 5 互換で書くこと (tools/*.cs 規約: 文字列補間・?.・nameof 禁止)。

public class NotifyEvent
{
    public long id { get; set; }
    public string site { get; set; }
    public string page { get; set; }
    public string kind { get; set; }
    public string dedupKey { get; set; }
    public long ts { get; set; }
    public string title { get; set; }
    public long receivedAt { get; set; }
}

public class NotifyHeartbeat
{
    public string site { get; set; }
    public string page { get; set; }
    public long lastSeenAt { get; set; }
    public long droppedCount { get; set; }
    public string status { get; set; }
    public bool alertSent { get; set; }
}

public class NotifyQueueState
{
    public string epoch { get; set; }
    public long nextId { get; set; }
    public long ackCursor { get; set; }
    public List<NotifyEvent> events { get; set; }
    public List<NotifyHeartbeat> heartbeats { get; set; }
}

public static class NotifyQueue
{
    public const int MaxTitleLength = 200;
    public const int MaxEventsRetained = 1000;
    public const long RetentionMs = 30L * 24L * 60L * 60L * 1000L;

    private static readonly HashSet<string> AllowedKinds = new HashSet<string>
    {
        "purchase", "shipping_progress", "cancel", "consult",
        "question", "message", "login_required", "parse_error"
    };

    private static readonly HashSet<string> AllowedPages = new HashSet<string>
    {
        "todo", "notification"
    };

    private static readonly HashSet<string> AllowedHeartbeatStatus = new HashSet<string>
    {
        "ok", "login_required", "parse_error"
    };

    public static NotifyQueueState CreateEmpty()
    {
        return new NotifyQueueState
        {
            epoch = Guid.NewGuid().ToString("N"),
            nextId = 1,
            ackCursor = 0,
            events = new List<NotifyEvent>(),
            heartbeats = new List<NotifyHeartbeat>()
        };
    }

    // 永続化から読み戻した状態の欠落フィールドを補う。epoch が無い場合は
    // 新規生成する (カーソル破綻を epoch 不一致として検知させるため)。
    public static void Normalize(NotifyQueueState state)
    {
        if (state == null) return;
        if (string.IsNullOrEmpty(state.epoch)) state.epoch = Guid.NewGuid().ToString("N");
        if (state.events == null) state.events = new List<NotifyEvent>();
        if (state.heartbeats == null) state.heartbeats = new List<NotifyHeartbeat>();
        long maxId = 0;
        foreach (NotifyEvent ev in state.events)
        {
            if (ev != null && ev.id > maxId) maxId = ev.id;
        }
        if (state.nextId <= maxId) state.nextId = maxId + 1;
        if (state.nextId < 1) state.nextId = 1;
        if (state.ackCursor < 0) state.ackCursor = 0;
    }

    public static bool IsAllowedKind(string kind)
    {
        return kind != null && AllowedKinds.Contains(kind);
    }

    public static bool IsAllowedPage(string page)
    {
        return page != null && AllowedPages.Contains(page);
    }

    public static bool IsAllowedHeartbeatStatus(string status)
    {
        return status != null && AllowedHeartbeatStatus.Contains(status);
    }

    // サイト識別子は将来の監視対象追加 (メルカリ等) を見据えて自由文字列だが、
    // 形式は英小文字・数字・ハイフン 1〜32 文字に制限する。
    public static bool IsValidSite(string site)
    {
        if (string.IsNullOrEmpty(site) || site.Length > 32) return false;
        foreach (char c in site)
        {
            bool ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-';
            if (!ok) return false;
        }
        return true;
    }

    public static bool IsValidDedupKey(string key)
    {
        if (string.IsNullOrEmpty(key) || key.Length > 128) return false;
        foreach (char c in key)
        {
            bool ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
                      (c >= '0' && c <= '9') || c == '-' || c == '_';
            if (!ok) return false;
        }
        return true;
    }

    // title のサニタイズ: 改行・制御文字を空白化し、連続空白を潰して上限で切る。
    public static string SanitizeTitle(string title)
    {
        if (string.IsNullOrEmpty(title)) return "";
        var sb = new System.Text.StringBuilder();
        bool lastWasSpace = true; // 先頭の空白を落とす
        foreach (char c in title)
        {
            bool isSpace = char.IsWhiteSpace(c) || char.IsControl(c);
            if (isSpace)
            {
                if (!lastWasSpace) sb.Append(' ');
                lastWasSpace = true;
            }
            else
            {
                sb.Append(c);
                lastWasSpace = false;
            }
            if (sb.Length >= MaxTitleLength) break;
        }
        string result = sb.ToString().Trim();
        if (result.Length > MaxTitleLength) result = result.Substring(0, MaxTitleLength).TrimEnd();
        return result;
    }

    // 保持上限 (30日 / 1000件) を適用する。ack 済みかどうかに関わらず古い順に落とす。
    public static void Prune(NotifyQueueState state, long nowMs)
    {
        if (state == null || state.events == null) return;
        long threshold = nowMs - RetentionMs;
        state.events.RemoveAll(delegate(NotifyEvent ev)
        {
            return ev == null || ev.receivedAt < threshold;
        });
        while (state.events.Count > MaxEventsRetained)
        {
            state.events.RemoveAt(0);
        }
    }

    // イベントを登録する。同じ dedupKey が保持分にあれば重複として保存しない。
    // 戻り値: 保存したら採番した id、重複なら 0。
    public static long AddEvent(NotifyQueueState state, NotifyEvent ev, long nowMs)
    {
        if (state == null || ev == null) return 0;
        Normalize(state);
        foreach (NotifyEvent existing in state.events)
        {
            if (existing != null && string.Equals(existing.dedupKey, ev.dedupKey, StringComparison.Ordinal))
            {
                return 0;
            }
        }
        ev.id = state.nextId;
        state.nextId++;
        ev.receivedAt = nowMs;
        ev.title = SanitizeTitle(ev.title);
        state.events.Add(ev);
        Prune(state, nowMs);
        return ev.id;
    }

    // heartbeat を上書き更新する。lastSeenAt は拡張側 ts ではなく
    // サーバー受信時刻 nowMs を使う (M4: PC時計の巻き戻りで更新が
    // 止まらないように)。受信できたら復旧とみなし alertSent を戻す。
    // droppedCount は ACK (報告完了) でクリアされるまで最大値を保持する (M2)。
    public static void UpdateHeartbeat(NotifyQueueState state, string site, string page,
        long nowMs, long droppedCount, string status)
    {
        if (state == null) return;
        Normalize(state);
        NotifyHeartbeat found = null;
        foreach (NotifyHeartbeat hb in state.heartbeats)
        {
            if (hb != null && hb.site == site && hb.page == page) { found = hb; break; }
        }
        if (found == null)
        {
            found = new NotifyHeartbeat { site = site, page = page };
            state.heartbeats.Add(found);
        }
        found.lastSeenAt = nowMs;
        found.alertSent = false;
        if (droppedCount > found.droppedCount) found.droppedCount = droppedCount;
        found.status = status;
    }

    // ackCursor より後のイベントを返す (カーソルは進めない)。
    public static List<NotifyEvent> GetUnacked(NotifyQueueState state, int maxCount)
    {
        var result = new List<NotifyEvent>();
        if (state == null || state.events == null) return result;
        foreach (NotifyEvent ev in state.events)
        {
            if (ev != null && ev.id > state.ackCursor)
            {
                result.Add(ev);
                if (maxCount > 0 && result.Count >= maxCount) break;
            }
        }
        return result;
    }

    // ACK でカーソルを前進させる。後退はしない。epoch 不一致は false。
    public static bool Ack(NotifyQueueState state, string epoch, long cursor)
    {
        if (state == null) return false;
        Normalize(state);
        if (!string.Equals(state.epoch, epoch, StringComparison.Ordinal)) return false;
        if (cursor > state.ackCursor)
        {
            long maxId = state.nextId - 1;
            state.ackCursor = cursor > maxId ? maxId : cursor;
        }
        // ACK は報告完了の合図。報告済み droppedCount をクリアする (M2)。
        // 拡張側も送信成功で 0 に戻るため、次回 heartbeat で復活しない。
        foreach (NotifyHeartbeat hb in state.heartbeats)
        {
            if (hb != null) hb.droppedCount = 0;
        }
        return true;
    }
}
