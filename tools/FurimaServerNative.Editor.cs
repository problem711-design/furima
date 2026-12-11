using System;
using System.IO;
using System.Net;
using System.Text;
using System.Collections.Generic;
using Newtonsoft.Json;
using Newtonsoft.Json.Linq;

internal partial class FurimaServerNative
{
    private static readonly object editorLock = new object();
    private const int MaxEditorJsonBytes = 8 * 1024 * 1024;
    private const int MaxEditorAssetBytes = 15 * 1024 * 1024;
    // 全体レビュー [低]: プロジェクト保存専用の上限。マスクは Base64 (約1.33倍) で
    // JSON に埋め込まれるため、共通の 8MB ではアセット上限 15MB と噛み合わず、
    // バイナリ約6MB超のマスクを含む正当な下書きが常に 413 になっていた
    private const int MaxEditorProjectJsonBytes = 24 * 1024 * 1024;
    // P3: エディタ側ワークスペースの変化検出用カウンタ (保存/削除で進む。dataRevision と組み合わせて使う)
    private static long editorProjectsRevision = 0;
    private static long editorProjectsMaxUpdatedAt = 0;

    private static void ServeEditorHtml(HttpListenerResponse res)
    {
        string html = DashboardHtml.GetEditorHtml(authToken);
        byte[] bytes = Encoding.UTF8.GetBytes(html);
        res.ContentType = "text/html; charset=utf-8";
        res.ContentLength64 = bytes.Length;
        res.OutputStream.Write(bytes, 0, bytes.Length);
        res.OutputStream.Close();
    }

    internal static string GetEditorWorkspaceDir()
    {
        string baseDir = !string.IsNullOrEmpty(syncDir) ? syncDir : SyncStore.SyncDir;
        if (string.IsNullOrEmpty(baseDir)) return "";
        return Path.Combine(baseDir, "_editor_workspace");
    }

    internal static bool IsValidEditorKey(string key)
    {
        if (string.IsNullOrEmpty(key) || key.Length > 96) return false;
        for (int i = 0; i < key.Length; i++)
        {
            char c = key[i];
            bool ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '-';
            if (!ok) return false;
        }
        return true;
    }

    internal static bool IsValidEditorAssetKind(string kind)
    {
        return string.Equals(kind, "bg_refs", StringComparison.Ordinal) ||
               string.Equals(kind, "stamps", StringComparison.Ordinal) ||
               string.Equals(kind, "backgrounds", StringComparison.Ordinal);
    }

    internal static bool IsValidEditorAssetId(string id)
    {
        if (string.IsNullOrEmpty(id) || id.Length > 64) return false;
        for (int i = 0; i < id.Length; i++)
        {
            char c = id[i];
            bool ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '-';
            if (!ok) return false;
        }
        return true;
    }

    private static string GetEditorProjectsDir()
    {
        string ws = GetEditorWorkspaceDir();
        return string.IsNullOrEmpty(ws) ? "" : Path.Combine(ws, "projects");
    }

    private static string GetEditorMasksDir()
    {
        string ws = GetEditorWorkspaceDir();
        return string.IsNullOrEmpty(ws) ? "" : Path.Combine(ws, "masks");
    }

    private static string GetEditorAssetsDir(string kind)
    {
        string ws = GetEditorWorkspaceDir();
        if (string.IsNullOrEmpty(ws) || !IsValidEditorAssetKind(kind)) return "";
        return Path.Combine(Path.Combine(ws, "assets"), kind);
    }

    private static bool TryDecodeDataUrlImage(string dataUrl, out byte[] bytes, out string error)
    {
        bytes = null;
        error = "";
        if (string.IsNullOrEmpty(dataUrl))
        {
            error = "画像データが空です";
            return false;
        }
        string trimmed = dataUrl.Trim();
        int commaIdx = trimmed.IndexOf(',');
        if (!trimmed.StartsWith("data:image/", StringComparison.OrdinalIgnoreCase) || commaIdx < 0)
        {
            error = "Data URL 形式が不正です";
            return false;
        }
        string headerPart = trimmed.Substring(0, commaIdx);
        if (headerPart.IndexOf(";base64", StringComparison.OrdinalIgnoreCase) < 0)
        {
            error = "Base64 Data URL のみ対応しています";
            return false;
        }
        string b64 = trimmed.Substring(commaIdx + 1).Trim();
        try
        {
            bytes = Convert.FromBase64String(b64);
        }
        catch
        {
            error = "画像 Base64 のデコードに失敗しました";
            return false;
        }
        if (bytes == null || bytes.Length == 0 || bytes.Length > MaxEditorAssetBytes)
        {
            error = "画像サイズが不正または上限 (15MB) を超えています";
            return false;
        }
        if (!IsValidImageHeader(bytes, bytes.Length))
        {
            error = "有効な画像形式 (PNG/JPEG/WebP/GIF) ではありません";
            return false;
        }
        return true;
    }

    internal static List<Dictionary<string, object>> ListEditorProjectsInternal()
    {
        var result = new List<Dictionary<string, object>>();
        lock (editorLock)
        {
            string dir = GetEditorProjectsDir();
            if (string.IsNullOrEmpty(dir) || !Directory.Exists(dir)) return result;
            string[] files = Directory.GetFiles(dir, "*.json");
            foreach (string file in files)
            {
                try
                {
                    string key = Path.GetFileNameWithoutExtension(file);
                    if (!IsValidEditorKey(key)) continue;
                    string text = File.ReadAllText(file, Encoding.UTF8);
                    if (string.IsNullOrEmpty(text)) continue;
                    JObject obj = JObject.Parse(text);
                    var summary = new Dictionary<string, object>();
                    summary["projectKey"] = key;
                    summary["itemId"] = ParseIntSafe(obj["itemId"], 0);
                    summary["itemUuid"] = obj.Value<string>("itemUuid") ?? "";
                    summary["sourceMd5"] = obj.Value<string>("sourceMd5") ?? "";
                    summary["activeBaseMd5"] = obj.Value<string>("activeBaseMd5") ?? "";
                    summary["mode"] = obj.Value<string>("mode") ?? "whitebg";
                    summary["templateType"] = obj.Value<string>("templateType") ?? "bracelet";
                    summary["updatedAt"] = ParseLongSafe(obj["updatedAt"], 0);
                    summary["annotationCount"] = (obj["annotations"] is JArray) ? ((JArray)obj["annotations"]).Count : 0;
                    string masksDir = GetEditorMasksDir();
                    bool hasMask = !string.IsNullOrEmpty(masksDir) && File.Exists(Path.Combine(masksDir, key + ".png"));
                    summary["hasMask"] = hasMask;
                    result.Add(summary);
                }
                catch { }
            }
            result.Sort(delegate(Dictionary<string, object> a, Dictionary<string, object> b)
            {
                long ta = a.ContainsKey("updatedAt") ? Convert.ToInt64(a["updatedAt"]) : 0L;
                long tb = b.ContainsKey("updatedAt") ? Convert.ToInt64(b["updatedAt"]) : 0L;
                return tb.CompareTo(ta);
            });
        }
        return result;
    }

    internal static JObject LoadEditorProjectInternal(string key)
    {
        if (!IsValidEditorKey(key)) return null;
        lock (editorLock)
        {
            string dir = GetEditorProjectsDir();
            if (string.IsNullOrEmpty(dir)) return null;
            string path = Path.Combine(dir, key + ".json");
            if (!File.Exists(path)) return null;
            string text = File.ReadAllText(path, Encoding.UTF8);
            if (string.IsNullOrEmpty(text)) return null;
            JObject obj = JObject.Parse(text);
            obj["projectKey"] = key;
            string masksDir = GetEditorMasksDir();
            if (!string.IsNullOrEmpty(masksDir))
            {
                string maskPath = Path.Combine(masksDir, key + ".png");
                if (File.Exists(maskPath))
                {
                    byte[] maskBytes = File.ReadAllBytes(maskPath);
                    if (maskBytes != null && maskBytes.Length > 0)
                    {
                        obj["maskDataUrl"] = "data:image/png;base64," + Convert.ToBase64String(maskBytes);
                    }
                }
            }
            return obj;
        }
    }

    internal static bool SaveEditorProjectInternal(string key, JObject payload, out long updatedAt, out string error)
    {
        bool conflict;
        return SaveEditorProjectInternal(key, payload, out updatedAt, out error, out conflict);
    }

    // P3: 楽観ロック対応の保存。payload に expectedUpdatedAt (整数) が含まれていれば、
    // サーバー側の現行 updatedAt (ファイルが無ければ 0) と照合し、不一致なら conflict=true で失敗する。
    // 新規下書きでもサーバー側に既存ファイルがあれば (updatedAt > 0 != 期待値 0) 競合になる。
    // 競合時は updatedAt にサーバー側の現行値を入れて返す。expectedUpdatedAt 自体は保存データに残さない。
    internal static bool SaveEditorProjectInternal(string key, JObject payload, out long updatedAt, out string error, out bool conflict)
    {
        updatedAt = 0;
        error = "";
        conflict = false;
        if (!IsValidEditorKey(key))
        {
            error = "プロジェクトキーが不正です";
            return false;
        }
        if (payload == null)
        {
            error = "プロジェクトデータが不正です";
            return false;
        }
        lock (editorLock)
        {
            string dir = GetEditorProjectsDir();
            string masksDir = GetEditorMasksDir();
            if (string.IsNullOrEmpty(dir) || string.IsNullOrEmpty(masksDir))
            {
                error = "ワークスペースフォルダが未設定です";
                return false;
            }
            Directory.CreateDirectory(dir);
            Directory.CreateDirectory(masksDir);

            string projectPath = Path.Combine(dir, key + ".json");
            // 既存の updatedAt は照合の有無にかかわらず読む (単調増加の底上げにも使う)。
            // ファイルが無ければ 0、読めなければ -1
            long existingUpdatedAt = 0;
            if (File.Exists(projectPath))
            {
                try
                {
                    string existingText = File.ReadAllText(projectPath, Encoding.UTF8);
                    if (!string.IsNullOrEmpty(existingText))
                    {
                        JObject existingObj = JObject.Parse(existingText);
                        existingUpdatedAt = ParseLongSafe(existingObj["updatedAt"], 0);
                    }
                }
                catch
                {
                    existingUpdatedAt = -1; // 読めない既存ファイルは安全側に倒して競合扱いにする
                }
            }

            JToken expTok = payload["expectedUpdatedAt"];
            if (expTok != null)
            {
                // 全体レビュー [低]: 整数以外 (文字列等) の expectedUpdatedAt は照合を
                // 素通りさせずエラーにする (従来は型違いで無条件に上書きできた)
                if (expTok.Type != JTokenType.Integer)
                {
                    error = "expectedUpdatedAt が不正です";
                    return false;
                }
                long expected = (long)expTok;
                if (existingUpdatedAt != expected)
                {
                    conflict = true;
                    updatedAt = existingUpdatedAt;
                    error = "他の画面で保存されています";
                    return false;
                }
            }

            JObject copy = (JObject)payload.DeepClone();
            copy.Remove("expectedUpdatedAt");
            copy["projectKey"] = key;
            // 全体レビュー [中]: updatedAt の単調増加を保証する。同一ミリ秒の連続保存や
            // 時刻の巻き戻しで同値・減少すると、楽観ロックの照合をすり抜けて
            // 古い内容で上書きされ得た
            updatedAt = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
            long updatedAtFloor = existingUpdatedAt > editorProjectsMaxUpdatedAt ? existingUpdatedAt : editorProjectsMaxUpdatedAt;
            if (updatedAt <= updatedAtFloor) updatedAt = updatedAtFloor + 1;
            copy["updatedAt"] = updatedAt;

            string maskPath = Path.Combine(masksDir, key + ".png");
            // 全体レビュー [低]: マスクとプロジェクトJSONの非原子更新への対策。
            // 既存マスクを控えておき、JSON 書き込みが失敗したらマスクを元へ戻す
            bool oldMaskExists = File.Exists(maskPath);
            byte[] oldMaskBytes = null;
            if (oldMaskExists)
            {
                try { oldMaskBytes = File.ReadAllBytes(maskPath); } catch { oldMaskBytes = null; }
            }
            JToken maskTok = copy["maskDataUrl"];
            if (maskTok != null && maskTok.Type == JTokenType.String)
            {
                string maskUrl = (string)maskTok;
                if (string.IsNullOrEmpty(maskUrl))
                {
                    if (File.Exists(maskPath))
                    {
                        try { File.Delete(maskPath); } catch { }
                    }
                    copy["hasMask"] = false;
                }
                else
                {
                    byte[] maskBytes;
                    string decErr;
                    if (!TryDecodeDataUrlImage(maskUrl, out maskBytes, out decErr))
                    {
                        error = "マスク画像が不正です: " + decErr;
                        return false;
                    }
                    if (!string.Equals(DetectImageMimeType(maskBytes), "image/png", StringComparison.Ordinal))
                    {
                        error = "マスク画像は PNG 形式である必要があります";
                        return false;
                    }
                    AtomicFileWriter.WriteBytesAtomic(maskPath, maskBytes, false);
                    copy["hasMask"] = true;
                }
                copy.Remove("maskDataUrl");
            }
            else if (maskTok != null && maskTok.Type == JTokenType.Null)
            {
                if (File.Exists(maskPath))
                {
                    try { File.Delete(maskPath); } catch { }
                }
                copy["hasMask"] = false;
                copy.Remove("maskDataUrl");
            }
            else
            {
                copy["hasMask"] = File.Exists(maskPath);
            }

            string projectJson = copy.ToString(Formatting.None);
            try
            {
                AtomicFileWriter.WriteTextAtomic(projectPath, projectJson, false);
            }
            catch
            {
                // JSON が旧いままマスクだけ新しくならないよう、控えたマスクへ戻す
                try
                {
                    if (oldMaskBytes != null) AtomicFileWriter.WriteBytesAtomic(maskPath, oldMaskBytes, false);
                    else if (!oldMaskExists && File.Exists(maskPath)) File.Delete(maskPath);
                }
                catch { }
                error = "プロジェクトの保存に失敗しました";
                return false;
            }
            editorProjectsRevision++;
            if (updatedAt > editorProjectsMaxUpdatedAt) editorProjectsMaxUpdatedAt = updatedAt;
            return true;
        }
    }

    internal static bool DeleteEditorProjectInternal(string key)
    {
        if (!IsValidEditorKey(key)) return false;
        lock (editorLock)
        {
            string dir = GetEditorProjectsDir();
            string masksDir = GetEditorMasksDir();
            bool deleted = false;
            if (!string.IsNullOrEmpty(dir))
            {
                string path = Path.Combine(dir, key + ".json");
                if (File.Exists(path))
                {
                    File.Delete(path);
                    deleted = true;
                }
            }
            if (!string.IsNullOrEmpty(masksDir))
            {
                string maskPath = Path.Combine(masksDir, key + ".png");
                if (File.Exists(maskPath))
                {
                    try { File.Delete(maskPath); } catch { }
                }
            }
            if (deleted) editorProjectsRevision++;
            return deleted;
        }
    }

    // P3 (§2): 変化検出専用の軽量バージョン。商品データ側の dataRevision と
    // エディタ下書き側のリビジョン/最終更新時刻を合成し、クライアントは文字列の不一致だけで変化を判定する
    internal static Dictionary<string, object> GetEditorWorkspaceVersionInternal()
    {
        lock (editorLock)
        {
            long dataRev = GetDataRevision();
            return new Dictionary<string, object>
            {
                { "status", "ok" },
                { "version", dataRev + ":" + editorProjectsRevision + ":" + editorProjectsMaxUpdatedAt },
                { "dataRevision", dataRev },
                { "editorRevision", editorProjectsRevision },
                { "projectsUpdatedAt", editorProjectsMaxUpdatedAt }
            };
        }
    }

    private static List<Dictionary<string, object>> ReadEditorAssetIndexLocked(string kind)
    {
        bool loadFailed;
        return ReadEditorAssetIndexLocked(kind, out loadFailed);
    }

    // 全体レビュー [中]: 「ファイルが無い (空で正常)」と「読込・解釈に失敗した」を
    // 区別する版。失敗時も空リストを返すが loadFailed=true になる。書き込み経路は
    // これを見て保存を中止し、索引の全上書きを防ぐ (読み取り専用経路は従来どおり)
    private static List<Dictionary<string, object>> ReadEditorAssetIndexLocked(string kind, out bool loadFailed)
    {
        loadFailed = false;
        var list = new List<Dictionary<string, object>>();
        string dir = GetEditorAssetsDir(kind);
        if (string.IsNullOrEmpty(dir)) return list;
        string idxPath = Path.Combine(dir, "index.json");
        if (!File.Exists(idxPath)) return list;
        try
        {
            string raw = File.ReadAllText(idxPath, Encoding.UTF8);
            if (string.IsNullOrEmpty(raw)) { loadFailed = true; return list; }
            JArray arr = JArray.Parse(raw);
            foreach (JToken tok in arr)
            {
                JObject obj = tok as JObject;
                if (obj == null) continue;
                string id = obj.Value<string>("id") ?? "";
                string fileName = obj.Value<string>("fileName") ?? "";
                if (!IsValidEditorAssetId(id) || string.IsNullOrEmpty(fileName)) continue;
                if (!File.Exists(Path.Combine(dir, fileName))) continue;
                var entry = new Dictionary<string, object>();
                entry["id"] = id;
                entry["kind"] = kind;
                entry["name"] = obj.Value<string>("name") ?? id;
                entry["fileName"] = fileName;
                entry["mimeType"] = obj.Value<string>("mimeType") ?? "image/png";
                entry["width"] = ParseIntSafe(obj["width"], 0);
                entry["height"] = ParseIntSafe(obj["height"], 0);
                entry["createdAt"] = ParseLongSafe(obj["createdAt"], 0);
                entry["url"] = "/api/editor/assets/" + kind + "/" + id;
                list.Add(entry);
            }
        }
        catch { loadFailed = true; }
        return list;
    }

    private static void WriteEditorAssetIndexLocked(string kind, List<Dictionary<string, object>> entries)
    {
        string dir = GetEditorAssetsDir(kind);
        if (string.IsNullOrEmpty(dir)) return;
        Directory.CreateDirectory(dir);
        string idxPath = Path.Combine(dir, "index.json");
        AtomicFileWriter.WriteTextAtomic(idxPath, JsonConvert.SerializeObject(entries), false);
    }

    internal static Dictionary<string, object> ListEditorAssetsInternal()
    {
        lock (editorLock)
        {
            var bgRefs = ReadEditorAssetIndexLocked("bg_refs");
            var stamps = ReadEditorAssetIndexLocked("stamps");
            var backgrounds = ReadEditorAssetIndexLocked("backgrounds");
            return new Dictionary<string, object>
            {
                { "bg_refs", bgRefs },
                { "stamps", stamps },
                { "backgrounds", backgrounds }
            };
        }
    }

    internal static Dictionary<string, object> SaveEditorAssetInternal(string kind, string name, byte[] bytes, int width, int height, out string error)
    {
        error = "";
        if (!IsValidEditorAssetKind(kind))
        {
            error = "アセット種別が不正です";
            return null;
        }
        if (bytes == null || bytes.Length == 0 || bytes.Length > MaxEditorAssetBytes)
        {
            error = "アセット画像が空または上限 (15MB) 超過です";
            return null;
        }
        if (!IsValidImageHeader(bytes, bytes.Length))
        {
            error = "有効な画像形式ではありません";
            return null;
        }
        string mime = DetectImageMimeType(bytes);
        string ext = DetectImageExtension(bytes);
        string cleanName = (name ?? "").Replace("\r", "").Replace("\n", "").Trim();
        if (cleanName.Length > 80) cleanName = cleanName.Substring(0, 80);
        if (string.IsNullOrEmpty(cleanName))
        {
            cleanName = kind == "bg_refs" ? "基準白背景" : (kind == "backgrounds" ? "背景画像" : "共通スタンプ");
        }
        string id = kind + "_" + DateTimeOffset.UtcNow.ToUnixTimeMilliseconds() + "_" + Guid.NewGuid().ToString("N").Substring(0, 6);
        string fileName = id + ext;

        lock (editorLock)
        {
            string dir = GetEditorAssetsDir(kind);
            if (string.IsNullOrEmpty(dir))
            {
                error = "ワークスペースフォルダが未設定です";
                return null;
            }
            Directory.CreateDirectory(dir);
            AtomicFileWriter.WriteBytesAtomic(Path.Combine(dir, fileName), bytes, false);
            bool indexLoadFailed;
            var list = ReadEditorAssetIndexLocked(kind, out indexLoadFailed);
            if (indexLoadFailed)
            {
                // 索引が読めない状態で書き足すと既存の登録が索引から消えるため中止する
                try { File.Delete(Path.Combine(dir, fileName)); } catch { }
                error = "アセット索引の読み込みに失敗したため、登録を中止しました";
                return null;
            }
            var entry = new Dictionary<string, object>
            {
                { "id", id },
                { "kind", kind },
                { "name", cleanName },
                { "fileName", fileName },
                { "mimeType", string.IsNullOrEmpty(mime) ? "image/png" : mime },
                { "width", width },
                { "height", height },
                { "createdAt", DateTimeOffset.UtcNow.ToUnixTimeMilliseconds() },
                { "url", "/api/editor/assets/" + kind + "/" + id }
            };
            list.Insert(0, entry);
            WriteEditorAssetIndexLocked(kind, list);
            return entry;
        }
    }

    internal static bool TryReadEditorAssetBytesInternal(string kind, string id, out byte[] bytes, out string mimeType)
    {
        bytes = null;
        mimeType = "image/png";
        if (!IsValidEditorAssetKind(kind) || !IsValidEditorAssetId(id)) return false;
        lock (editorLock)
        {
            string dir = GetEditorAssetsDir(kind);
            if (string.IsNullOrEmpty(dir)) return false;
            var list = ReadEditorAssetIndexLocked(kind);
            Dictionary<string, object> found = null;
            foreach (var e in list)
            {
                if (e != null && e.ContainsKey("id") && string.Equals(Convert.ToString(e["id"]), id, StringComparison.Ordinal))
                {
                    found = e;
                    break;
                }
            }
            if (found == null) return false;
            string fileName = Convert.ToString(found["fileName"]);
            string filePath = Path.Combine(dir, fileName);
            if (!File.Exists(filePath)) return false;
            bytes = File.ReadAllBytes(filePath);
            string detected = DetectImageMimeType(bytes);
            mimeType = !string.IsNullOrEmpty(detected) ? detected : Convert.ToString(found["mimeType"]);
            return true;
        }
    }

    internal static bool DeleteEditorAssetInternal(string kind, string id)
    {
        if (!IsValidEditorAssetKind(kind) || !IsValidEditorAssetId(id)) return false;
        lock (editorLock)
        {
            string dir = GetEditorAssetsDir(kind);
            if (string.IsNullOrEmpty(dir)) return false;
            bool indexLoadFailed;
            var list = ReadEditorAssetIndexLocked(kind, out indexLoadFailed);
            if (indexLoadFailed) return false; // 読めない索引は書き換えない (全上書き防止)
            int removed = 0;
            var next = new List<Dictionary<string, object>>();
            foreach (var e in list)
            {
                if (e != null && e.ContainsKey("id") && string.Equals(Convert.ToString(e["id"]), id, StringComparison.Ordinal))
                {
                    removed++;
                    string fn = Convert.ToString(e["fileName"]);
                    string fp = Path.Combine(dir, fn);
                    if (!string.IsNullOrEmpty(fn) && File.Exists(fp))
                    {
                        try { File.Delete(fp); } catch { }
                    }
                }
                else
                {
                    next.Add(e);
                }
            }
            if (removed > 0)
            {
                WriteEditorAssetIndexLocked(kind, next);
            }
            return removed > 0;
        }
    }

    private static void HandleGetEditorWorkspaceVersion(HttpListenerResponse res)
    {
        SendJson(res, GetEditorWorkspaceVersionInternal());
    }

    // ===== P5/P7: エディタ設定とユーザーテンプレート (ワークスペース直下の独立ファイル) =====
    // 下書き (projects) とは別ファイルにし、プロジェクト保存の楽観ロックとは干渉させない
    private static string GetEditorSettingsPath()
    {
        string workspaceDir = GetEditorWorkspaceDir();
        if (string.IsNullOrEmpty(workspaceDir)) return "";
        return Path.Combine(workspaceDir, "editor_settings.json");
    }

    private static string GetUserTemplatesPath()
    {
        string workspaceDir = GetEditorWorkspaceDir();
        if (string.IsNullOrEmpty(workspaceDir)) return "";
        return Path.Combine(workspaceDir, "user_templates.json");
    }

    internal static JObject LoadEditorSettingsInternal()
    {
        lock (editorLock)
        {
            string path = GetEditorSettingsPath();
            if (!string.IsNullOrEmpty(path) && File.Exists(path))
            {
                try
                {
                    JObject parsed = JObject.Parse(File.ReadAllText(path, Encoding.UTF8));
                    if (parsed != null) return parsed;
                }
                catch { }
            }
            return new JObject();
        }
    }

    internal static bool SaveEditorSettingsInternal(JObject settings)
    {
        if (settings == null) return false;
        lock (editorLock)
        {
            string path = GetEditorSettingsPath();
            if (string.IsNullOrEmpty(path)) return false;
            try
            {
                Directory.CreateDirectory(Path.GetDirectoryName(path));
                AtomicFileWriter.WriteTextAtomic(path, settings.ToString(Formatting.None), false);
                return true;
            }
            catch { return false; }
        }
    }

    // M3: ユーザーテンプレート読み書きの本体 (ロックなし)。呼び出し側で editorLock を保持すること。
    // ハンドラの Read〜Modify〜Write を1つの lock で囲うために分離した
    private static JArray LoadUserTemplatesNoLock()
    {
        string path = GetUserTemplatesPath();
        if (!string.IsNullOrEmpty(path) && File.Exists(path))
        {
            try
            {
                JToken parsed = JToken.Parse(File.ReadAllText(path, Encoding.UTF8));
                JArray arr = parsed as JArray;
                if (arr != null) return arr;
            }
            catch { }
        }
        return new JArray();
    }

    // 全体レビュー [中]: ファイルが存在するのに読めない/配列でない場合に true。
    // LoadUserTemplatesNoLock はその場合も空配列を返すため、書き込み経路はこの判定で
    // 「既存テンプレートを空で上書きする」事故を防ぐ (判定も editorLock 内で呼ぶこと)
    private static bool UserTemplatesFileUnreadableNoLock()
    {
        string path = GetUserTemplatesPath();
        if (string.IsNullOrEmpty(path) || !File.Exists(path)) return false;
        try
        {
            JToken parsed = JToken.Parse(File.ReadAllText(path, Encoding.UTF8));
            return !(parsed is JArray);
        }
        catch { return true; }
    }

    private static bool SaveUserTemplatesNoLock(JArray templates)
    {
        if (templates == null) return false;
        string path = GetUserTemplatesPath();
        if (string.IsNullOrEmpty(path)) return false;
        try
        {
            Directory.CreateDirectory(Path.GetDirectoryName(path));
            AtomicFileWriter.WriteTextAtomic(path, templates.ToString(Formatting.None), false);
            return true;
        }
        catch { return false; }
    }

    internal static JArray LoadUserTemplatesInternal()
    {
        lock (editorLock)
        {
            return LoadUserTemplatesNoLock();
        }
    }

    internal static bool SaveUserTemplatesInternal(JArray templates)
    {
        if (templates == null) return false;
        lock (editorLock)
        {
            return SaveUserTemplatesNoLock(templates);
        }
    }

    private static bool TryReadJsonBody(HttpListenerRequest req, HttpListenerResponse res, out JObject payload)
    {
        payload = null;
        byte[] bodyBytes;
        bool tooLarge;
        if (!TryReadStreamWithLimit(req.InputStream, MaxEditorJsonBytes, out bodyBytes, out tooLarge))
        {
            res.StatusCode = tooLarge ? 413 : 400;
            SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", tooLarge ? "データが大きすぎます (上限 8MB)" : "読み込みエラー" } });
            return false;
        }
        string jsonStr = Encoding.UTF8.GetString(bodyBytes);
        if (string.IsNullOrEmpty(jsonStr))
        {
            res.StatusCode = 400;
            SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "空のリクエストです" } });
            return false;
        }
        try { payload = JObject.Parse(jsonStr); }
        catch
        {
            res.StatusCode = 400;
            SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "JSONの形式が正しくありません" } });
            return false;
        }
        return true;
    }

    private static void HandleGetEditorSettings(HttpListenerResponse res)
    {
        SendJson(res, new Dictionary<string, object> { { "status", "ok" }, { "settings", LoadEditorSettingsInternal() } });
    }

    private static void HandleSaveEditorSettings(HttpListenerRequest req, HttpListenerResponse res)
    {
        JObject settings;
        if (!TryReadJsonBody(req, res, out settings)) return;
        if (!SaveEditorSettingsInternal(settings))
        {
            res.StatusCode = 500;
            SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "設定の保存に失敗しました" } });
            return;
        }
        SendJson(res, new Dictionary<string, object> { { "status", "ok" } });
    }

    private static void HandleListUserTemplates(HttpListenerResponse res)
    {
        SendJson(res, new Dictionary<string, object> { { "status", "ok" }, { "templates", LoadUserTemplatesInternal() } });
    }

    private static void HandleSaveUserTemplate(HttpListenerRequest req, HttpListenerResponse res, bool isUpdate, string templateId)
    {
        if (isUpdate && string.IsNullOrEmpty((templateId ?? "").Trim()))
        {
            res.StatusCode = 400;
            SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "テンプレートIDが指定されていません" } });
            return;
        }
        JObject payload;
        if (!TryReadJsonBody(req, res, out payload)) return;
        JObject template = payload["template"] as JObject;
        if (template == null)
        {
            res.StatusCode = 400;
            SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "テンプレートが指定されていません" } });
            return;
        }
        // M3: Read〜Modify〜Write の全体を1つの lock で囲い、同時リクエストでの上書き消失を防ぐ
        lock (editorLock)
        {
            JArray list = LoadUserTemplatesNoLock();
            if (UserTemplatesFileUnreadableNoLock())
            {
                res.StatusCode = 500;
                SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "テンプレートの読み込みに失敗したため、保存を中止しました" } });
                return;
            }
            string id = isUpdate ? (templateId ?? "") : Guid.NewGuid().ToString("N");
            if (!isUpdate)
            {
                template["id"] = id;
                list.Add(template);
            }
            else
            {
                bool replaced = false;
                for (int i = 0; i < list.Count; i++)
                {
                    JObject item = list[i] as JObject;
                    if (item != null && string.Equals(item.Value<string>("id"), id, StringComparison.OrdinalIgnoreCase))
                    {
                        template["id"] = id;
                        list[i] = template;
                        replaced = true;
                        break;
                    }
                }
                if (!replaced)
                {
                    res.StatusCode = 404;
                    SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "上書き対象のテンプレートが見つかりません" } });
                    return;
                }
            }
            if (!SaveUserTemplatesNoLock(list))
            {
                res.StatusCode = 500;
                SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "テンプレートの保存に失敗しました" } });
                return;
            }
            SendJson(res, new Dictionary<string, object> { { "status", "ok" }, { "templateId", id } });
        }
    }

    private static void HandleDeleteUserTemplate(HttpListenerResponse res, string templateId)
    {
        if (string.IsNullOrEmpty((templateId ?? "").Trim()))
        {
            res.StatusCode = 400;
            SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "テンプレートIDが指定されていません" } });
            return;
        }
        // M3: Read〜Modify〜Write の全体を1つの lock で囲い、同時リクエストでの上書き消失を防ぐ
        lock (editorLock)
        {
            JArray list = LoadUserTemplatesNoLock();
            if (UserTemplatesFileUnreadableNoLock())
            {
                res.StatusCode = 500;
                SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "テンプレートの読み込みに失敗したため、削除を中止しました" } });
                return;
            }
            JArray next = new JArray();
            bool removed = false;
            foreach (JToken token in list)
            {
                JObject item = token as JObject;
                if (item != null && string.Equals(item.Value<string>("id"), templateId ?? "", StringComparison.OrdinalIgnoreCase))
                {
                    removed = true;
                    continue;
                }
                next.Add(token);
            }
            if (!removed)
            {
                res.StatusCode = 404;
                SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "削除対象のテンプレートが見つかりません" } });
                return;
            }
            if (!SaveUserTemplatesNoLock(next))
            {
                res.StatusCode = 500;
                SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "テンプレートの削除に失敗しました" } });
                return;
            }
            SendJson(res, new Dictionary<string, object> { { "status", "ok" } });
        }
    }

    private static void HandleListEditorProjects(HttpListenerResponse res)
    {
        var projects = ListEditorProjectsInternal();
        SendJson(res, new Dictionary<string, object>
        {
            { "status", "ok" },
            { "projects", projects }
        });
    }

    private static void HandleGetEditorProject(HttpListenerResponse res, string key)
    {
        if (!IsValidEditorKey(key))
        {
            res.StatusCode = 400;
            SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "不正なプロジェクトキーです" } });
            return;
        }
        try
        {
            JObject proj = LoadEditorProjectInternal(key);
            if (proj == null)
            {
                res.StatusCode = 404;
                SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "プロジェクトが見つかりません" } });
                return;
            }
            var payload = new JObject();
            payload["status"] = "ok";
            payload["project"] = proj;
            byte[] bytes = Encoding.UTF8.GetBytes(payload.ToString(Formatting.None));
            res.ContentType = "application/json; charset=utf-8";
            res.ContentLength64 = bytes.Length;
            res.OutputStream.Write(bytes, 0, bytes.Length);
            res.OutputStream.Close();
        }
        catch (Exception ex)
        {
            res.StatusCode = 500;
            SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", ex.Message } });
        }
    }

    private static void HandleSaveEditorProject(HttpListenerRequest req, HttpListenerResponse res, string key)
    {
        if (!IsValidEditorKey(key))
        {
            res.StatusCode = 400;
            SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "不正なプロジェクトキーです" } });
            return;
        }
        try
        {
            byte[] bodyBytes;
            bool tooLarge;
            if (!TryReadStreamWithLimit(req.InputStream, MaxEditorProjectJsonBytes, out bodyBytes, out tooLarge))
            {
                res.StatusCode = tooLarge ? 413 : 400;
                SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", tooLarge ? "プロジェクトデータが大きすぎます (上限 24MB)" : "読み込みエラー" } });
                return;
            }
            string jsonStr = Encoding.UTF8.GetString(bodyBytes);
            if (string.IsNullOrEmpty(jsonStr))
            {
                res.StatusCode = 400;
                SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "空のリクエストです" } });
                return;
            }
            JObject payload = JObject.Parse(jsonStr);
            long updatedAt;
            string error;
            bool conflict;
            if (!SaveEditorProjectInternal(key, payload, out updatedAt, out error, out conflict))
            {
                if (conflict)
                {
                    // P3: 楽観ロック競合は 409 で返し、クライアントに警告UI + ユーザー選択をさせる
                    res.StatusCode = 409;
                    SendJson(res, new Dictionary<string, object>
                    {
                        { "status", "conflict" },
                        { "message", error },
                        { "serverUpdatedAt", updatedAt }
                    });
                    return;
                }
                res.StatusCode = 400;
                SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", error } });
                return;
            }
            SendJson(res, new Dictionary<string, object>
            {
                { "status", "ok" },
                { "projectKey", key },
                { "updatedAt", updatedAt }
            });
        }
        catch (Exception ex)
        {
            res.StatusCode = 400;
            SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "プロジェクト保存に失敗しました: " + ex.Message } });
        }
    }

    private static void HandleDeleteEditorProject(HttpListenerResponse res, string key)
    {
        if (!IsValidEditorKey(key))
        {
            res.StatusCode = 400;
            SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "不正なプロジェクトキーです" } });
            return;
        }
        bool deleted = DeleteEditorProjectInternal(key);
        SendJson(res, new Dictionary<string, object>
        {
            { "status", "ok" },
            { "deleted", deleted }
        });
    }

    private static void HandleListEditorAssets(HttpListenerResponse res)
    {
        var assets = ListEditorAssetsInternal();
        assets["status"] = "ok";
        SendJson(res, assets);
    }

    private static void HandleCreateEditorAsset(HttpListenerRequest req, HttpListenerResponse res)
    {
        try
        {
            byte[] bodyBytes;
            bool tooLarge;
            if (!TryReadStreamWithLimit(req.InputStream, MaxPhotoUploadBytes, out bodyBytes, out tooLarge))
            {
                res.StatusCode = tooLarge ? 413 : 400;
                SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", tooLarge ? "サイズ上限超過です" : "読み込みに失敗しました" } });
                return;
            }
            string jsonStr = Encoding.UTF8.GetString(bodyBytes);
            JObject obj = JObject.Parse(jsonStr);
            string kind = (obj.Value<string>("kind") ?? "").Trim();
            string name = obj.Value<string>("name") ?? "";
            string dataUrl = obj.Value<string>("dataUrl") ?? "";
            int width = Math.Max(0, ParseIntSafe(obj["width"], 0));
            int height = Math.Max(0, ParseIntSafe(obj["height"], 0));

            byte[] imgBytes;
            string decErr;
            if (!TryDecodeDataUrlImage(dataUrl, out imgBytes, out decErr))
            {
                res.StatusCode = 400;
                SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", decErr } });
                return;
            }
            string saveErr;
            var entry = SaveEditorAssetInternal(kind, name, imgBytes, width, height, out saveErr);
            if (entry == null)
            {
                res.StatusCode = 400;
                SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", saveErr } });
                return;
            }
            SendJson(res, new Dictionary<string, object>
            {
                { "status", "ok" },
                { "asset", entry }
            });
        }
        catch (Exception ex)
        {
            res.StatusCode = 400;
            SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "アセット登録に失敗しました: " + ex.Message } });
        }
    }

    private static void HandleGetEditorAssetFile(HttpListenerRequest req, HttpListenerResponse res, string kind, string id)
    {
        byte[] bytes;
        string mimeType;
        if (!TryReadEditorAssetBytesInternal(kind, id, out bytes, out mimeType))
        {
            res.StatusCode = 404;
            res.Close();
            return;
        }
        string etag = "\"" + id + "\"";
        if (MatchesIfNoneMatch(req != null ? req.Headers["If-None-Match"] : null, etag, id))
        {
            res.StatusCode = 304;
            res.Headers.Add("Cache-Control", "public, max-age=31536000, immutable");
            res.Headers.Add("ETag", etag);
            res.Close();
            return;
        }
        res.ContentType = mimeType;
        res.Headers.Add("Cache-Control", "public, max-age=31536000, immutable");
        res.Headers.Add("ETag", etag);
        res.ContentLength64 = bytes.Length;
        res.OutputStream.Write(bytes, 0, bytes.Length);
        res.OutputStream.Close();
    }

    private static void HandleDeleteEditorAsset(HttpListenerResponse res, string kind, string id)
    {
        if (!IsValidEditorAssetKind(kind) || !IsValidEditorAssetId(id))
        {
            res.StatusCode = 400;
            SendJson(res, new Dictionary<string, object> { { "status", "error" }, { "message", "アセット指定が不正です" } });
            return;
        }
        bool deleted = DeleteEditorAssetInternal(kind, id);
        SendJson(res, new Dictionary<string, object>
        {
            { "status", "ok" },
            { "deleted", deleted }
        });
    }
}
