using System;
using System.IO;
using System.Text;
using Newtonsoft.Json;
using Newtonsoft.Json.Linq;
using System.Collections.Generic;
using System.Security.Cryptography;

public class FeePresetConfig
{
    public string id { get; set; }
    public string name { get; set; }
    public int feeRatePercent { get; set; }
    public int shippingCost { get; set; }
    public int expenseCost { get; set; }
    // Phase 1a (売上/ストア管理): ストア属性。旧 JSON にキーが無い場合は
    // isStore=false / 文字列 null で読まれるため、NormalizeFeePresets で補正する。
    public bool isStore { get; set; }
    public string storeId { get; set; }
    public string storeColor { get; set; }
    public string csvFormatHint { get; set; }
}

// ストア分離ステップ1: 販路としての「ストア」独立エンティティ。
// 同期フォルダ設定の StoreConfig と名称衝突しないよう SalesStoreConfig とする。
// JSON キーは DefaultSettingsConfig.stores ("stores")。手数料率は持たない (確定決定2)。
public class SalesStoreConfig
{
    public string id { get; set; }
    public string name { get; set; }
    public string storeColor { get; set; }
    public string csvFormatHint { get; set; }
}

public class TextTemplateConfig
{
    public string id { get; set; }
    public string name { get; set; }
    public string content { get; set; }
}

public class DefaultSettingsConfig
{
    public int defaultFeeRatePercent { get; set; }
    public int defaultShippingCost { get; set; }
    public int defaultExpenseCost { get; set; }
    public string activePresetId { get; set; }
    public List<FeePresetConfig> presets { get; set; }
    // ストア分離ステップ1: 独立ストア一覧。旧 JSON では null (キー無し) になるため、
    // 読込・保存時の正規化でプリセットからマイグレーションして復元する。
    public List<SalesStoreConfig> stores { get; set; }
    public List<TextTemplateConfig> titleTemplates { get; set; }
    public List<TextTemplateConfig> descriptionTemplates { get; set; }
    public List<TextTemplateConfig> promptTemplates { get; set; }
    public long settingsUpdatedAt { get; set; }

    public static DefaultSettingsConfig CreateDefault()
    {
        return new DefaultSettingsConfig
        {
            defaultFeeRatePercent = 5,
            defaultShippingCost = 210,
            defaultExpenseCost = 55,
            activePresetId = "yahoo_furima",
            presets = new List<FeePresetConfig>
            {
                new FeePresetConfig { id = "yahoo_furima", name = "Yahoo!フリマ (基本)", feeRatePercent = 5, shippingCost = 210, expenseCost = 55, isStore = true, storeId = "yahoo_furima", storeColor = "#EF4444", csvFormatHint = "yahoo_furima" },
                new FeePresetConfig { id = "mercari", name = "メルカリ (ネコポス/ゆうパケット)", feeRatePercent = 10, shippingCost = 210, expenseCost = 55, isStore = true, storeId = "mercari", storeColor = "#DC2626", csvFormatHint = "" },
                new FeePresetConfig { id = "rakuma", name = "楽天ラクマ (かんたんラクマパック)", feeRatePercent = 10, shippingCost = 180, expenseCost = 55, isStore = true, storeId = "rakuma", storeColor = "#2563EB", csvFormatHint = "" },
                new FeePresetConfig { id = "yupaket_mini", name = "ゆうパケットポストmini", feeRatePercent = 5, shippingCost = 160, expenseCost = 20, isStore = false, storeId = "yahoo_furima", storeColor = "", csvFormatHint = "" }
            },
            stores = CreateDefaultStores(),
            titleTemplates = new List<TextTemplateConfig>(),
            descriptionTemplates = new List<TextTemplateConfig>(),
            promptTemplates = new List<TextTemplateConfig>(),
            settingsUpdatedAt = 0
        };
    }

    public static List<SalesStoreConfig> CreateDefaultStores()
    {
        return new List<SalesStoreConfig>
        {
            new SalesStoreConfig { id = "yahoo_furima", name = "Yahoo!フリマ", storeColor = "#EF4444", csvFormatHint = "yahoo_furima" },
            new SalesStoreConfig { id = "mercari", name = "メルカリ", storeColor = "#DC2626", csvFormatHint = "" },
            new SalesStoreConfig { id = "rakuma", name = "楽天ラクマ", storeColor = "#2563EB", csvFormatHint = "" }
        };
    }

    // 初回マイグレーション時のみ既定3ストア名を純粋なサイト名へ整理する (確定決定3)。
    private static string PureStoreName(string storeId)
    {
        if (storeId == "yahoo_furima") return "Yahoo!フリマ";
        if (storeId == "mercari") return "メルカリ";
        if (storeId == "rakuma") return "楽天ラクマ";
        return null;
    }

    private static string EffectivePresetStoreId(FeePresetConfig preset)
    {
        if (preset == null) return "";
        if (!string.IsNullOrWhiteSpace(preset.storeId)) return preset.storeId;
        return preset.isStore ? (preset.id ?? "") : "";
    }

    // 旧形式 (stores 欠落) からのマイグレーション。isStore プリセットの実効ストアIDを
    // そのまま stores[].id へ継承し、既定3ストアだけ純粋なサイト名へ整理する。
    // ユーザー独自追加ストアは既存の名称・ID・色・ヒントのまま移行する。
    public static List<SalesStoreConfig> MigrateStoresFromPresets(List<FeePresetConfig> presets)
    {
        var result = new List<SalesStoreConfig>();
        if (presets == null) return result;
        var seen = new HashSet<string>();
        foreach (var preset in presets)
        {
            if (preset == null || !preset.isStore) continue;
            string storeId = EffectivePresetStoreId(preset);
            if (string.IsNullOrWhiteSpace(storeId) || seen.Contains(storeId)) continue;
            seen.Add(storeId);
            string pureName = PureStoreName(storeId);
            result.Add(new SalesStoreConfig
            {
                id = storeId,
                name = pureName != null ? pureName : (string.IsNullOrEmpty(preset.name) ? storeId : preset.name),
                storeColor = preset.storeColor ?? "",
                csvFormatHint = preset.csvFormatHint ?? ""
            });
        }
        return result;
    }

    // stores とプリセット legacy フィールドの整合正規化 (Android 側と同じ意味論)。
    // - presets の isStore 自動昇格 (NormalizeFeePresets) を先に行う。
    // - stores の null 文字列補正・空ID/重複除去。
    // - マイグレーション復元は stores が欠落 (null / 空) のときのみ。stores が
    //   存在する場合は stores を正とし、isStore プリセットが残っていても
    //   削除済みストアを復活させない (新規追加はクライアント側の
    //   syncStoresWithPresetChanges が明示追加する。サーバーに同等処理は無い)。
    // - それでも0件なら既定ストアへ戻す (0件保護)。
    // - stores を正としてプリセットの isStore / storeColor / csvFormatHint を導出する
    //   (旧クライアント・既存 UI の isStore 前提を壊さない互換層)。
    // 変更があった場合に true を返す (読込時の再保存判定用)。
    public static bool NormalizeStoresAndPresets(DefaultSettingsConfig settings)
    {
        if (settings == null) return false;
        bool changed = NormalizeFeePresets(settings.presets);
        var seen = new HashSet<string>();
        var normalized = new List<SalesStoreConfig>();
        if (settings.stores != null)
        {
            foreach (var store in settings.stores)
            {
                if (store == null) { changed = true; continue; }
                string id = store.id ?? "";
                if (string.IsNullOrWhiteSpace(id) || seen.Contains(id)) { changed = true; continue; }
                seen.Add(id);
                if (string.IsNullOrWhiteSpace(store.name)) { store.name = id; changed = true; }
                if (store.storeColor == null) { store.storeColor = ""; changed = true; }
                if (store.csvFormatHint == null) { store.csvFormatHint = ""; changed = true; }
                normalized.Add(store);
            }
        }
        else
        {
            changed = true;
        }
        if (normalized.Count == 0)
        {
            foreach (var migrated in MigrateStoresFromPresets(settings.presets))
            {
                if (!seen.Contains(migrated.id))
                {
                    seen.Add(migrated.id);
                    normalized.Add(migrated);
                    changed = true;
                }
            }
        }
        if (normalized.Count == 0)
        {
            normalized = CreateDefaultStores();
            changed = true;
        }
        if (settings.stores == null || settings.stores.Count != normalized.Count)
        {
            changed = true;
        }
        settings.stores = normalized;

        // legacy フィールド導出: 自身の id と一致するストアがあり、storeId が空か
        // 自身の id のプリセットだけ isStore とする。storeId が他ストアを指す
        // プリセットは発送プリセットとして isStore=false のまま。
        var storeById = new Dictionary<string, SalesStoreConfig>();
        foreach (var store in normalized) storeById[store.id] = store;
        if (settings.presets != null)
        {
            foreach (var preset in settings.presets)
            {
                if (preset == null) continue;
                string presetId = preset.id ?? "";
                SalesStoreConfig store;
                bool hasStore = storeById.TryGetValue(presetId, out store);
                string presetStoreId = preset.storeId ?? "";
                if (hasStore && (string.IsNullOrWhiteSpace(presetStoreId) || presetStoreId == presetId))
                {
                    if (!preset.isStore) { preset.isStore = true; changed = true; }
                    if (preset.storeId != presetId) { preset.storeId = presetId; changed = true; }
                    string color = store.storeColor ?? "";
                    string hint = store.csvFormatHint ?? "";
                    if (preset.storeColor != color) { preset.storeColor = color; changed = true; }
                    if (preset.csvFormatHint != hint) { preset.csvFormatHint = hint; changed = true; }
                }
                else if (preset.isStore && !hasStore &&
                    (string.IsNullOrWhiteSpace(presetStoreId) || presetStoreId == presetId))
                {
                    preset.isStore = false;
                    preset.storeId = "";
                    preset.storeColor = "";
                    preset.csvFormatHint = "";
                    changed = true;
                }
            }
        }
        return changed;
    }

    public DefaultSettingsConfig Clone()
    {
        var copy = new DefaultSettingsConfig
        {
            defaultFeeRatePercent = this.defaultFeeRatePercent,
            defaultShippingCost = this.defaultShippingCost,
            defaultExpenseCost = this.defaultExpenseCost,
            activePresetId = this.activePresetId,
            settingsUpdatedAt = this.settingsUpdatedAt,
            presets = new List<FeePresetConfig>(),
            stores = new List<SalesStoreConfig>(),
            titleTemplates = new List<TextTemplateConfig>(),
            descriptionTemplates = new List<TextTemplateConfig>(),
            promptTemplates = new List<TextTemplateConfig>()
        };
        if (this.presets != null)
        {
            foreach (var p in this.presets)
            {
                if (p == null) continue;
                copy.presets.Add(new FeePresetConfig
                {
                    id = p.id,
                    name = p.name,
                    feeRatePercent = p.feeRatePercent,
                    shippingCost = p.shippingCost,
                    expenseCost = p.expenseCost,
                    isStore = p.isStore,
                    storeId = p.storeId ?? "",
                    storeColor = p.storeColor ?? "",
                    csvFormatHint = p.csvFormatHint ?? ""
                });
            }
        }
        if (this.stores != null)
        {
            foreach (var store in this.stores)
            {
                if (store == null) continue;
                copy.stores.Add(new SalesStoreConfig
                {
                    id = store.id,
                    name = store.name,
                    storeColor = store.storeColor ?? "",
                    csvFormatHint = store.csvFormatHint ?? ""
                });
            }
        }
        if (this.titleTemplates != null)
        {
            foreach (var t in this.titleTemplates)
            {
                if (t == null) continue;
                copy.titleTemplates.Add(new TextTemplateConfig { id = t.id, name = t.name, content = t.content });
            }
        }
        if (this.descriptionTemplates != null)
        {
            foreach (var t in this.descriptionTemplates)
            {
                if (t == null) continue;
                copy.descriptionTemplates.Add(new TextTemplateConfig { id = t.id, name = t.name, content = t.content });
            }
        }
        if (this.promptTemplates != null)
        {
            foreach (var t in this.promptTemplates)
            {
                if (t == null) continue;
                copy.promptTemplates.Add(new TextTemplateConfig { id = t.id, name = t.name, content = t.content });
            }
        }
        return copy;
    }

    // Phase 1a: プリセットのストア属性正規化 (Android 側 normalizeFeePresets と同じ意味論)。
    // 旧データ (isStore キー無し) では全プリセット isStore=false で読まれるため、
    // isStore==true が 1 件も無い場合は yupaket_mini 以外で storeId 未設定のものを
    // ストアへ昇格し storeId=id を補う。null 文字列は "" に補正する。
    // 変更があった場合に true を返す (読込時の再保存判定用)。
    public static bool NormalizeFeePresets(List<FeePresetConfig> presets)
    {
        if (presets == null) return false;
        bool hasStore = false;
        foreach (var p in presets)
        {
            if (p != null && p.isStore) { hasStore = true; break; }
        }
        bool changed = false;
        foreach (var p in presets)
        {
            if (p == null) continue;
            if (p.storeId == null) { p.storeId = ""; changed = true; }
            if (p.storeColor == null) { p.storeColor = ""; changed = true; }
            if (p.csvFormatHint == null) { p.csvFormatHint = ""; changed = true; }
            if (!hasStore && p.id != "yupaket_mini" && string.IsNullOrWhiteSpace(p.storeId))
            {
                p.isStore = true;
                p.storeId = p.id ?? "";
                changed = true;
            }
        }
        return changed;
    }
}

// 別 PC 画面許可リストの 1 件分。ip は正規化済みの単一アドレス、label は任意の端末名。
public class TrustedUiIpEntry
{
    public string ip { get; set; }
    public string label { get; set; }
}

public class StoreConfig
{
    public string storeId { get; set; }
    public string path { get; set; }
    public string authToken { get; set; }
    // フェーズ 6-3 (案2): Muse 端末の許可アドレス。サーバー専用領域であり、
    // スマホと同期される DefaultSettingsConfig には絶対に入れない (同期で上書き消去されるため)。
    public string trustedMuseIp { get; set; }
    // 別 PC からの画面アクセス許可リスト。サーバー専用領域であり、
    // スマホと同期される DefaultSettingsConfig には絶対に入れない (同期で上書き消去されるため)。
    public List<TrustedUiIpEntry> trustedUiIps { get; set; }
    // 通知監視 (PLAN_YAHOO_FURIMA_NOTIFY.md): 拡張へ渡す書き込み専用トークンと
    // Muse 側読み取り専用トークン。マスター authToken とは権限分離し、
    // スマホと同期される DefaultSettingsConfig には絶対に入れない。
    public string notifyWriteToken { get; set; }
    public string notifyReadToken { get; set; }
    public long lastClaudePatrolContactAt { get; set; }
    public string createdAt { get; set; }
    public DefaultSettingsConfig defaultSettings { get; set; }
}

public class DeletedUuidEntry
{
    public string uuid { get; set; }
    public long deletedAt { get; set; }
}

public class PhotoTrashEntry
{
    public string trashId { get; set; }
    public int originalItemId { get; set; }
    public string originalItemUuid { get; set; }
    public string originalItemTitle { get; set; }
    public int originalChildItemId { get; set; }
    public string originalChildItemTitle { get; set; }
    public string md5Hash { get; set; }
    public string fileName { get; set; }
    public string originalFilePath { get; set; }
    public string trashFilePath { get; set; }
    public int displayOrder { get; set; }
    public long trashedAt { get; set; }
    public long fileSizeBytes { get; set; }
}

public static class AtomicFileWriter
{
    public static void WriteBytesAtomic(string path, byte[] bytes, bool keepBackup)
    {
        if (string.IsNullOrEmpty(path)) throw new ArgumentNullException("path");
        if (bytes == null) bytes = new byte[0];
        string dir = Path.GetDirectoryName(path);
        if (!string.IsNullOrEmpty(dir) && !Directory.Exists(dir))
        {
            Directory.CreateDirectory(dir);
        }
        string tmpPath = path + "." + Guid.NewGuid().ToString("N").Substring(0, 8) + ".tmp";
        string bakPath = path + ".bak";
        try
        {
            using (var fs = new FileStream(tmpPath, FileMode.Create, FileAccess.Write, FileShare.None, 81920, FileOptions.WriteThrough))
            {
                fs.Write(bytes, 0, bytes.Length);
                fs.Flush(true);
            }
            if (File.Exists(path))
            {
                try
                {
                    File.Replace(tmpPath, path, keepBackup ? bakPath : null, true);
                    tmpPath = null;
                    return;
                }
                catch
                {
                    if (keepBackup)
                    {
                        try { File.Copy(path, bakPath, true); } catch { }
                    }
                    File.Copy(tmpPath, path, true);
                }
            }
            else
            {
                try
                {
                    File.Move(tmpPath, path);
                    tmpPath = null;
                    return;
                }
                catch
                {
                    File.Copy(tmpPath, path, true);
                }
            }
        }
        finally
        {
            if (!string.IsNullOrEmpty(tmpPath) && File.Exists(tmpPath))
            {
                try { File.Delete(tmpPath); } catch { }
            }
        }
    }

    public static void WriteTextAtomic(string path, string content, bool keepBackup)
    {
        byte[] bytes = new UTF8Encoding(false).GetBytes(content ?? "");
        WriteBytesAtomic(path, bytes, keepBackup);
    }

    public static string QuarantineCorruptFile(string path)
    {
        try
        {
            if (string.IsNullOrEmpty(path) || !File.Exists(path)) return "";
            string stamp = DateTime.Now.ToString("yyyyMMddHHmmss");
            string corruptPath = path + ".corrupt." + stamp;
            if (File.Exists(corruptPath))
            {
                corruptPath = path + ".corrupt." + stamp + "." + Guid.NewGuid().ToString("N").Substring(0, 6);
            }
            File.Move(path, corruptPath);
            return corruptPath;
        }
        catch
        {
            return "";
        }
    }

    public static T ReadJsonWithBackup<T>(string path, Func<T, bool> validator, out bool recoveredFromBackup, out string errorDetail) where T : class
    {
        recoveredFromBackup = false;
        errorDetail = "";
        if (string.IsNullOrEmpty(path)) return null;

        if (File.Exists(path))
        {
            try
            {
                string json = File.ReadAllText(path, Encoding.UTF8);
                T obj = JsonConvert.DeserializeObject<T>(json);
                if (obj != null && (validator == null || validator(obj)))
                {
                    return obj;
                }
                errorDetail = "JSONがnullまたは不正な形式です";
            }
            catch (Exception ex)
            {
                errorDetail = ex.Message;
            }
        }

        string bakPath = path + ".bak";
        if (File.Exists(bakPath))
        {
            try
            {
                string bakJson = File.ReadAllText(bakPath, Encoding.UTF8);
                T bakObj = JsonConvert.DeserializeObject<T>(bakJson);
                if (bakObj != null && (validator == null || validator(bakObj)))
                {
                    recoveredFromBackup = true;
                    return bakObj;
                }
            }
            catch (Exception ex)
            {
                if (string.IsNullOrEmpty(errorDetail)) errorDetail = ex.Message;
                else errorDetail = errorDetail + " / .bak: " + ex.Message;
            }
        }
        return null;
    }
}

public static class SyncStore
{
    private static readonly object _configLock = new object();
    private static readonly object _tombstoneLock = new object();
    private static readonly object _photoTrashLock = new object();
    private static string _storeJsonPath = "";
    private static StoreConfig _currentConfig = null;
    private static string _storeId = "";
    private static string _syncDir = "";
    private static string _authToken = "";
    private static string _notifyWriteToken = "";
    private static string _notifyReadToken = "";
    private static long _lastClaudePatrolPersistMs = 0;
    private const long PatrolContactPersistIntervalMs = 30000L;
    private static Dictionary<string, long> _deletedUuidMap = null;
    private static List<PhotoTrashEntry> _photoTrashList = null;

    public static string StoreId { get { return _storeId; } }
    public static string SyncDir { get { return _syncDir; } }
    public static string AuthToken { get { return _authToken; } }
    public static string NotifyWriteToken { get { return _notifyWriteToken; } }
    public static string NotifyReadToken { get { return _notifyReadToken; } }

    // 通知トークンは暗号学的乱数で生成する (L5)。32バイトを16進64文字で。
    private static string GenerateNotifyToken()
    {
        byte[] bytes = new byte[32];
        using (var rng = new RNGCryptoServiceProvider())
        {
            rng.GetBytes(bytes);
        }
        var sb = new StringBuilder(bytes.Length * 2);
        foreach (byte b in bytes) sb.Append(b.ToString("x2"));
        return sb.ToString();
    }

    // テスト用: 通知トークンを直接設定する。
    internal static void SetNotifyTokensForTest(string writeToken, string readToken)
    {
        lock (_configLock)
        {
            _notifyWriteToken = writeToken ?? "";
            _notifyReadToken = readToken ?? "";
        }
    }

    internal static void SetSyncDirForTest(string dir)
    {
        lock (_configLock)
        {
            _syncDir = dir ?? "";
            _lastClaudePatrolPersistMs = 0;
        }
    }

    private static string GetDeletedUuidsJsonPath()
    {
        if (string.IsNullOrEmpty(_syncDir)) return "";
        return Path.Combine(_syncDir, "deleted_uuids.json");
    }

    private static Dictionary<string, long> LoadDeletedUuidMapLocked()
    {
        if (_deletedUuidMap != null) return _deletedUuidMap;
        _deletedUuidMap = new Dictionary<string, long>(StringComparer.OrdinalIgnoreCase);
        string path = GetDeletedUuidsJsonPath();
        if (string.IsNullOrEmpty(path) || (!File.Exists(path) && !File.Exists(path + ".bak"))) return _deletedUuidMap;

        try
        {
            bool recovered;
            string errDetail;
            var entries = AtomicFileWriter.ReadJsonWithBackup<List<DeletedUuidEntry>>(path, list => list != null, out recovered, out errDetail);
            if (entries != null)
            {
                if (recovered)
                {
                    Console.WriteLine("[復旧] deleted_uuids.json を .bak から復元しました");
                    try { AtomicFileWriter.WriteTextAtomic(path, JsonConvert.SerializeObject(entries, Formatting.Indented), false); } catch { }
                }
                long cutoff = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds() - (90L * 24L * 60L * 60L * 1000L);
                foreach (var entry in entries)
                {
                    if (entry == null || string.IsNullOrEmpty(entry.uuid)) continue;
                    string clean = entry.uuid.Trim();
                    if (clean.Length == 0) continue;
                    if (entry.deletedAt <= 0 || entry.deletedAt >= cutoff)
                    {
                        _deletedUuidMap[clean] = entry.deletedAt;
                    }
                }
            }
            else if (!string.IsNullOrEmpty(errDetail))
            {
                string corrupt = AtomicFileWriter.QuarantineCorruptFile(path);
                Console.WriteLine("[警告] deleted_uuids.json の読み込みに失敗しました: " + errDetail + (string.IsNullOrEmpty(corrupt) ? "" : " (退避: " + corrupt + ")"));
            }
        }
        catch (Exception ex)
        {
            Console.WriteLine("[警告] deleted_uuids.json の読み込みに失敗しました: " + ex.Message);
        }
        return _deletedUuidMap;
    }

    private static void SaveDeletedUuidMapLocked()
    {
        string path = GetDeletedUuidsJsonPath();
        if (string.IsNullOrEmpty(path) || _deletedUuidMap == null) return;
        try
        {
            long cutoff = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds() - (90L * 24L * 60L * 60L * 1000L);
            var list = new List<DeletedUuidEntry>();
            var expiredKeys = new List<string>();
            foreach (var pair in _deletedUuidMap)
            {
                if (pair.Value > 0 && pair.Value < cutoff)
                {
                    expiredKeys.Add(pair.Key);
                }
                else
                {
                    list.Add(new DeletedUuidEntry { uuid = pair.Key, deletedAt = pair.Value });
                }
            }
            foreach (var k in expiredKeys)
            {
                _deletedUuidMap.Remove(k);
            }
            string dir = Path.GetDirectoryName(path);
            if (!string.IsNullOrEmpty(dir) && !Directory.Exists(dir))
            {
                Directory.CreateDirectory(dir);
            }
            AtomicFileWriter.WriteTextAtomic(path, JsonConvert.SerializeObject(list, Formatting.Indented), true);
        }
        catch (Exception ex)
        {
            Console.WriteLine("[警告] deleted_uuids.json の保存に失敗しました: " + ex.Message);
        }
    }

    public static void RecordPermanentlyDeletedUuid(string uuid)
    {
        if (string.IsNullOrEmpty(uuid)) return;
        string clean = uuid.Trim();
        if (clean.Length == 0) return;
        lock (_tombstoneLock)
        {
            var map = LoadDeletedUuidMapLocked();
            map[clean] = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
            SaveDeletedUuidMapLocked();
        }
    }

    public static void RecordPermanentlyDeletedUuids(IEnumerable<string> uuids)
    {
        if (uuids == null) return;
        lock (_tombstoneLock)
        {
            var map = LoadDeletedUuidMapLocked();
            long now = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
            bool changed = false;
            foreach (var uuid in uuids)
            {
                if (string.IsNullOrEmpty(uuid)) continue;
                string clean = uuid.Trim();
                if (clean.Length == 0) continue;
                map[clean] = now;
                changed = true;
            }
            if (changed)
            {
                SaveDeletedUuidMapLocked();
            }
        }
    }

    public static bool IsUuidPermanentlyDeleted(string uuid)
    {
        if (string.IsNullOrEmpty(uuid)) return false;
        string clean = uuid.Trim();
        if (clean.Length == 0) return false;
        lock (_tombstoneLock)
        {
            var map = LoadDeletedUuidMapLocked();
            long deletedAt;
            if (!map.TryGetValue(clean, out deletedAt)) return false;
            long cutoff = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds() - (90L * 24L * 60L * 60L * 1000L);
            if (deletedAt > 0 && deletedAt < cutoff)
            {
                map.Remove(clean);
                return false;
            }
            return true;
        }
    }

    public static List<string> GetPermanentlyDeletedUuids()
    {
        lock (_tombstoneLock)
        {
            var map = LoadDeletedUuidMapLocked();
            long cutoff = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds() - (90L * 24L * 60L * 60L * 1000L);
            var list = new List<string>();
            foreach (var pair in map)
            {
                if (pair.Value <= 0 || pair.Value >= cutoff)
                {
                    list.Add(pair.Key);
                }
            }
            return list;
        }
    }

    public static DefaultSettingsConfig GetDefaultSettings()
    {
        lock (_configLock)
        {
            if (_currentConfig != null && _currentConfig.defaultSettings != null)
            {
                if (_currentConfig.defaultSettings.presets == null || _currentConfig.defaultSettings.presets.Count == 0)
                {
                    _currentConfig.defaultSettings.presets = DefaultSettingsConfig.CreateDefault().presets;
                }
                // ストア分離ステップ1: stores 欠落 (旧 store.json) はここでも復元する。
                DefaultSettingsConfig.NormalizeStoresAndPresets(_currentConfig.defaultSettings);
                if (_currentConfig.defaultSettings.titleTemplates == null)
                {
                    _currentConfig.defaultSettings.titleTemplates = new List<TextTemplateConfig>();
                }
                if (_currentConfig.defaultSettings.descriptionTemplates == null)
                {
                    _currentConfig.defaultSettings.descriptionTemplates = new List<TextTemplateConfig>();
                }
                if (_currentConfig.defaultSettings.promptTemplates == null)
                {
                    _currentConfig.defaultSettings.promptTemplates = new List<TextTemplateConfig>();
                }
                // フェーズ 6-8 (§41.4): ディープコピーを返す。呼び出し側が戻り値を変更しても
                // 保持中の設定へ影響しない (列挙中の変更例外の防止も兼ねる)
                return _currentConfig.defaultSettings.Clone();
            }
            return DefaultSettingsConfig.CreateDefault();
        }
    }

    // フェーズ 6-8 是正 (レビュー 67-2): 設定の更新保存。settingsUpdatedAt は保持中の値と
    // 現在時刻のどちらより大きい値へ _configLock 内で単調増加させてから保存する。
    // クライアント時計の進み具合に引きずられてサーバー側の値が逆行するのを防ぐ。
    public static void SaveDefaultSettingsMonotonic(DefaultSettingsConfig settings)
    {
        if (settings == null) return;
        lock (_configLock)
        {
            long existing = 0;
            if (_currentConfig != null && _currentConfig.defaultSettings != null)
            {
                existing = _currentConfig.defaultSettings.settingsUpdatedAt;
            }
            long now = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
            settings.settingsUpdatedAt = Math.Max(existing + 1, now);
            SaveDefaultSettings(settings);
        }
    }

    // フェーズ 6-8 (§40.4): 設定の比較〜保存を _configLock 内で不可分に行う。
    // incoming の settingsUpdatedAt が保持中より新しい場合だけ保存し、保存したら true を返す。
    public static bool SaveDefaultSettingsIfNewer(DefaultSettingsConfig incoming)
    {
        if (incoming == null) return false;
        lock (_configLock)
        {
            long current = 0;
            if (_currentConfig != null && _currentConfig.defaultSettings != null)
            {
                current = _currentConfig.defaultSettings.settingsUpdatedAt;
            }
            if (incoming.settingsUpdatedAt <= current) return false;
            SaveDefaultSettings(incoming);
            return true;
        }
    }

    // フェーズ 6-8 (§35.4 / §40.4 / §41.4): 手打ちプロンプトのテンプレート登録。
    // 同名検査・追加・保存を _configLock 内で不可分に行う。同名 (Trim 後・大文字小文字を
    // 区別しない) は上書きせずエラーとし、空名もエラーとする。登録時はリストを複製して
    // 差し替え (コピーオンライト)、settingsUpdatedAt を単調増加させる。
    public static bool TryRegisterPromptTemplate(string name, string content, out string error)
    {
        error = null;
        // レビュー 67-3: 改行は空白へ置換してから確定する (タイトルに改行を残さない)
        string trimmed = (name ?? "").Replace("\r\n", " ").Replace("\r", " ").Replace("\n", " ").Trim();
        if (trimmed.Length == 0)
        {
            error = "テンプレート名が空です";
            return false;
        }
        lock (_configLock)
        {
            if (_currentConfig == null)
            {
                _currentConfig = new StoreConfig
                {
                    storeId = _storeId,
                    path = _syncDir,
                    authToken = _authToken,
                    createdAt = DateTime.Now.ToString("yyyy-MM-ddTHH:mm:ssK")
                };
            }
            if (_currentConfig.defaultSettings == null)
            {
                _currentConfig.defaultSettings = DefaultSettingsConfig.CreateDefault();
            }
            var settings = _currentConfig.defaultSettings;
            if (settings.promptTemplates == null)
            {
                settings.promptTemplates = new List<TextTemplateConfig>();
            }
            foreach (var t in settings.promptTemplates)
            {
                if (t != null && string.Equals((t.name ?? "").Trim(), trimmed, StringComparison.OrdinalIgnoreCase))
                {
                    error = "同名のテンプレートが既にあります: " + trimmed;
                    return false;
                }
            }
            var newList = new List<TextTemplateConfig>(settings.promptTemplates);
            newList.Add(new TextTemplateConfig
            {
                id = Guid.NewGuid().ToString(),
                name = trimmed,
                content = content ?? ""
            });
            settings.promptTemplates = newList;
            long now = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
            settings.settingsUpdatedAt = Math.Max(settings.settingsUpdatedAt + 1, now);
            SaveDefaultSettings(settings);
            return true;
        }
    }

    public static void SaveDefaultSettings(DefaultSettingsConfig settings)
    {
        if (settings == null) return;
        lock (_configLock)
        {
            if (_currentConfig == null)
            {
                _currentConfig = new StoreConfig
                {
                    storeId = _storeId,
                    path = _syncDir,
                    authToken = _authToken,
                    createdAt = DateTime.Now.ToString("yyyy-MM-ddTHH:mm:ssK")
                };
            }
            if (settings.presets == null || settings.presets.Count == 0)
            {
                settings.presets = DefaultSettingsConfig.CreateDefault().presets;
            }
            // Phase 1a + ストア分離ステップ1: 保存時にもストア属性と stores を正規化する
            // (旧クライアントからの stores 無し設定はプリセットからマイグレーション復元し、
            // ストアが全滅しないようにする)。Monotonic / IfNewer / テンプレート登録も
            // すべてこの保存経路を通る。
            DefaultSettingsConfig.NormalizeStoresAndPresets(settings);
            if (settings.titleTemplates == null)
            {
                settings.titleTemplates = new List<TextTemplateConfig>();
            }
            if (settings.descriptionTemplates == null)
            {
                settings.descriptionTemplates = new List<TextTemplateConfig>();
            }
            if (settings.promptTemplates == null)
            {
                settings.promptTemplates = new List<TextTemplateConfig>();
            }
            _currentConfig.defaultSettings = settings;
            if (!string.IsNullOrEmpty(_storeJsonPath))
            {
                try
                {
                    AtomicFileWriter.WriteTextAtomic(_storeJsonPath, JsonConvert.SerializeObject(_currentConfig, Formatting.Indented), true);
                }
                catch (Exception ex)
                {
                    Console.WriteLine("[警告] store.json の設定保存に失敗しました: " + ex.Message);
                }
            }
        }
    }

    // フェーズ 6-3 (案2): 許可アドレスの取得。StoreConfig のトップレベルに保持し、
    // SaveDefaultSettings (スマホ同期) では一切触らない。
    public static string GetTrustedMuseIp()
    {
        lock (_configLock)
        {
            if (_currentConfig != null && !string.IsNullOrEmpty(_currentConfig.trustedMuseIp))
            {
                return _currentConfig.trustedMuseIp;
            }
            return "";
        }
    }

    public static long GetLastClaudePatrolContactAt()
    {
        lock (_configLock)
        {
            if (_currentConfig != null && _currentConfig.lastClaudePatrolContactAt > 0)
            {
                return _currentConfig.lastClaudePatrolContactAt;
            }
            return 0;
        }
    }

    public static void SetLastClaudePatrolContactAt(long unixMs)
    {
        SetLastClaudePatrolContactAt(unixMs, false);
    }

    public static void SetLastClaudePatrolContactAt(long unixMs, bool forcePersist)
    {
        if (unixMs <= 0) return;
        lock (_configLock)
        {
            if (_currentConfig == null)
            {
                _currentConfig = new StoreConfig
                {
                    storeId = _storeId,
                    path = _syncDir,
                    authToken = _authToken,
                    createdAt = DateTime.Now.ToString("yyyy-MM-ddTHH:mm:ssK")
                };
            }
            if (unixMs > _currentConfig.lastClaudePatrolContactAt)
            {
                _currentConfig.lastClaudePatrolContactAt = unixMs;
            }
            bool due = forcePersist || _lastClaudePatrolPersistMs == 0 || (unixMs - _lastClaudePatrolPersistMs) >= PatrolContactPersistIntervalMs;
            if (due && !string.IsNullOrEmpty(_storeJsonPath))
            {
                try
                {
                    AtomicFileWriter.WriteTextAtomic(_storeJsonPath, JsonConvert.SerializeObject(_currentConfig, Formatting.Indented), true);
                    _lastClaudePatrolPersistMs = unixMs;
                }
                catch (Exception ex)
                {
                    Console.WriteLine("[警告] store.json の最終巡回時刻保存に失敗しました: " + ex.Message);
                }
            }
        }
    }

    // レビュー 24-5: 保存の成否を呼び出し側へ返す (失敗を成功応答で握り潰さない)
    public static bool SetTrustedMuseIp(string ip)
    {
        lock (_configLock)
        {
            if (_currentConfig == null)
            {
                _currentConfig = new StoreConfig
                {
                    storeId = _storeId,
                    path = _syncDir,
                    authToken = _authToken,
                    createdAt = DateTime.Now.ToString("yyyy-MM-ddTHH:mm:ssK")
                };
            }
            _currentConfig.trustedMuseIp = ip ?? "";
            if (!string.IsNullOrEmpty(_storeJsonPath))
            {
                try
                {
                    AtomicFileWriter.WriteTextAtomic(_storeJsonPath, JsonConvert.SerializeObject(_currentConfig, Formatting.Indented), true);
                }
                catch (Exception ex)
                {
                    Console.WriteLine("[警告] store.json の許可アドレス保存に失敗しました: " + ex.Message);
                    return false;
                }
            }
            return true;
        }
    }

    // 別 PC 画面許可リストの取得。呼び出し側が書き換えても保存内容に影響しないよう、
    // リストとエントリの複製を返す。未設定・未保存なら空リスト。
    public static List<TrustedUiIpEntry> GetTrustedUiIps()
    {
        lock (_configLock)
        {
            var result = new List<TrustedUiIpEntry>();
            if (_currentConfig != null && _currentConfig.trustedUiIps != null)
            {
                foreach (var e in _currentConfig.trustedUiIps)
                {
                    if (e == null) continue;
                    result.Add(new TrustedUiIpEntry { ip = e.ip ?? "", label = e.label ?? "" });
                }
            }
            return result;
        }
    }

    // 別 PC 画面許可リストの保存。SetTrustedMuseIp と同じく成否を呼び出し側へ返す。
    public static bool SetTrustedUiIps(List<TrustedUiIpEntry> entries)
    {
        lock (_configLock)
        {
            if (_currentConfig == null)
            {
                _currentConfig = new StoreConfig
                {
                    storeId = _storeId,
                    path = _syncDir,
                    authToken = _authToken,
                    createdAt = DateTime.Now.ToString("yyyy-MM-ddTHH:mm:ssK")
                };
            }
            var copy = new List<TrustedUiIpEntry>();
            if (entries != null)
            {
                foreach (var e in entries)
                {
                    if (e == null) continue;
                    copy.Add(new TrustedUiIpEntry { ip = e.ip ?? "", label = e.label ?? "" });
                }
            }
            // 書き込み失敗時はメモリ上のリストも元のままに戻す (書き込み前に差し替えた
            // ものを catch で復旧しないと、保存に失敗したはずの変更が再起動まで認証を通過してしまう)。
            var previous = _currentConfig.trustedUiIps;
            _currentConfig.trustedUiIps = copy;
            if (!string.IsNullOrEmpty(_storeJsonPath))
            {
                try
                {
                    AtomicFileWriter.WriteTextAtomic(_storeJsonPath, JsonConvert.SerializeObject(_currentConfig, Formatting.Indented), true);
                }
                catch (Exception ex)
                {
                    _currentConfig.trustedUiIps = previous;
                    Console.WriteLine("[警告] store.json の画面許可リスト保存に失敗しました: " + ex.Message);
                    return false;
                }
            }
            return true;
        }
    }

    // 別 PC 画面許可リストの原子的追加。読取・重複/上限検証・保存を一つのロックで
    // 実施し、同時リクエストによるロストアップデートと上限超過を防ぐ。
    // 戻り値: null=成功、"duplicate"=重複、"limit"=16件上限、"label"=端末名40文字超、"save"=保存失敗。
    public static string TryAddTrustedUiIp(string normalizedIp, string label)
    {
        lock (_configLock)
        {
            if (label != null && label.Length > 40) return "label";
            var entries = GetTrustedUiIps();
            foreach (var e in entries)
            {
                if (e != null && string.Equals(e.ip, normalizedIp, StringComparison.Ordinal)) return "duplicate";
            }
            if (entries.Count >= 16) return "limit";
            entries.Add(new TrustedUiIpEntry { ip = normalizedIp, label = label ?? "" });
            if (!SetTrustedUiIps(entries)) return "save";
            return null;
        }
    }

    // 別 PC 画面許可リストの原子的削除。読取・除外・保存を一つのロックで実施する。
    // 戻り値: null=削除して保存、"notfound"=存在せず書き込みなし、"save"=保存失敗。
    public static string RemoveTrustedUiIp(string normalizedIp)
    {
        lock (_configLock)
        {
            var entries = GetTrustedUiIps();
            var kept = new List<TrustedUiIpEntry>();
            bool found = false;
            foreach (var e in entries)
            {
                if (e != null && string.Equals(e.ip, normalizedIp, StringComparison.Ordinal))
                {
                    found = true;
                    continue;
                }
                kept.Add(e);
            }
            if (!found) return "notfound";
            if (!SetTrustedUiIps(kept)) return "save";
            return null;
        }
    }

    public static void Initialize(string baseDir, ref string serverAuthToken)
    {
        lock (_configLock)
        {
            _lastClaudePatrolPersistMs = 0;
        }
        string storeJsonPath = Path.Combine(baseDir, "store.json");
        _storeJsonPath = storeJsonPath;

        if (File.Exists(storeJsonPath) || File.Exists(storeJsonPath + ".bak"))
        {
            try
            {
                bool recovered;
                string errDetail;
                StoreConfig cfg = AtomicFileWriter.ReadJsonWithBackup<StoreConfig>(
                    storeJsonPath,
                    c => c != null && !string.IsNullOrEmpty(c.storeId) && !string.IsNullOrEmpty(c.path),
                    out recovered,
                    out errDetail
                );
                if (cfg != null)
                {
                    if (recovered)
                    {
                        Console.WriteLine("[復旧] store.json を .bak から復元しました");
                    }
                    _storeId = cfg.storeId;
                    _syncDir = cfg.path;
                    bool dirty = recovered;
                    if (string.IsNullOrEmpty(cfg.authToken))
                    {
                        _authToken = !string.IsNullOrEmpty(serverAuthToken) ? serverAuthToken : Guid.NewGuid().ToString("N").Substring(0, 12);
                        cfg.authToken = _authToken;
                        dirty = true;
                    }
                    else
                    {
                        _authToken = cfg.authToken;
                    }
                    // 通知監視トークン: 無ければ生成して store.json へ書き戻す。
                    if (string.IsNullOrEmpty(cfg.notifyWriteToken))
                    {
                        cfg.notifyWriteToken = GenerateNotifyToken();
                        dirty = true;
                    }
                    if (string.IsNullOrEmpty(cfg.notifyReadToken))
                    {
                        cfg.notifyReadToken = GenerateNotifyToken();
                        dirty = true;
                    }
                    _notifyWriteToken = cfg.notifyWriteToken;
                    _notifyReadToken = cfg.notifyReadToken;
                    if (cfg.defaultSettings == null)
                    {
                        cfg.defaultSettings = DefaultSettingsConfig.CreateDefault();
                        dirty = true;
                    }
                    // Phase 1a + ストア分離ステップ1: 旧 store.json (isStore / stores
                    // キー無し) の読込後正規化。補正が入ったら dirty として書き戻す。
                    if (DefaultSettingsConfig.NormalizeStoresAndPresets(cfg.defaultSettings))
                    {
                        dirty = true;
                    }
                    _currentConfig = cfg;
                    if (dirty)
                    {
                        try
                        {
                            AtomicFileWriter.WriteTextAtomic(storeJsonPath, JsonConvert.SerializeObject(cfg, Formatting.Indented), !recovered);
                        }
                        catch {}
                    }
                    if (!Directory.Exists(_syncDir))
                    {
                        Directory.CreateDirectory(_syncDir);
                    }
                    serverAuthToken = _authToken;
                    return;
                }
                else if (!string.IsNullOrEmpty(errDetail))
                {
                    string corrupt = AtomicFileWriter.QuarantineCorruptFile(storeJsonPath);
                    Console.WriteLine("[警告] store.json の読み込みに失敗しました: " + errDetail + (string.IsNullOrEmpty(corrupt) ? "" : " (退避: " + corrupt + ")"));
                }
            }
            catch (Exception ex)
            {
                Console.WriteLine("[警告] store.json の読み込みに失敗しました: " + ex.Message);
            }
        }

        // store.json が無いか無効な場合、新規作成
        _storeId = Guid.NewGuid().ToString();
        _syncDir = Path.Combine(baseDir, "出品写真_PC保存用");
        _authToken = !string.IsNullOrEmpty(serverAuthToken) ? serverAuthToken : Guid.NewGuid().ToString("N").Substring(0, 12);
        Directory.CreateDirectory(_syncDir);

        _notifyWriteToken = GenerateNotifyToken();
        _notifyReadToken = GenerateNotifyToken();
        StoreConfig newCfg = new StoreConfig
        {
            storeId = _storeId,
            path = _syncDir,
            authToken = _authToken,
            notifyWriteToken = _notifyWriteToken,
            notifyReadToken = _notifyReadToken,
            createdAt = DateTime.Now.ToString("yyyy-MM-ddTHH:mm:ssK"),
            defaultSettings = DefaultSettingsConfig.CreateDefault()
        };
        _currentConfig = newCfg;

        serverAuthToken = _authToken;

        try
        {
            string newJson = JsonConvert.SerializeObject(newCfg, Formatting.Indented);
            AtomicFileWriter.WriteTextAtomic(storeJsonPath, newJson, true);
        }
        catch (Exception ex)
        {
            Console.WriteLine("[エラー] store.json の作成に失敗しました: " + ex.Message);
        }
    }

    public static void BackupItemsJson(string itemsJsonPath)
    {
        try
        {
            if (File.Exists(itemsJsonPath))
            {
                string dir = Path.GetDirectoryName(itemsJsonPath);
                string prevPath = Path.Combine(dir, "items_data.prev.json");
                File.Copy(itemsJsonPath, prevPath, true);
            }
        }
        catch (Exception ex)
        {
            Console.WriteLine("[警告] items_data.prev.json バックアップ作成失敗: " + ex.Message);
        }
    }

    public static List<Dictionary<string, object>> NormalizePhotosList(object rawPhotos)
    {
        var result = new List<Dictionary<string, object>>();
        var enumerable = rawPhotos as System.Collections.IEnumerable;
        if (enumerable == null || rawPhotos is string) return result;

        foreach (var elem in enumerable)
        {
            if (elem == null) continue;
            if (elem is Dictionary<string, object>)
            {
                result.Add(new Dictionary<string, object>((Dictionary<string, object>)elem));
            }
            else if (elem is JObject)
            {
                var converted = ((JObject)elem).ToObject<Dictionary<string, object>>();
                if (converted != null) result.Add(converted);
            }
        }
        return result;
    }

    public static int CountMissingFiles(List<Dictionary<string, object>> itemsDb, Dictionary<string, string> hashToFilePathMap)
    {
        HashSet<string> missingHashes = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        if (itemsDb == null) return 0;

        foreach (var item in itemsDb)
        {
            if (item == null) continue;
            bool isTrashed = false;
            if (item.ContainsKey("isDeleted") && item["isDeleted"] != null)
            {
                try { if (Convert.ToBoolean(item["isDeleted"])) isTrashed = true; } catch { }
            }
            if (!isTrashed && item.ContainsKey("deletedAt") && item["deletedAt"] != null)
            {
                try { if (Convert.ToInt64(item["deletedAt"]) > 0) isTrashed = true; } catch { }
            }
            if (isTrashed) continue;

            if (item.ContainsKey("photos") && item["photos"] != null)
            {
                foreach (var photo in NormalizePhotosList(item["photos"]))
                {
                    if (photo != null && photo.ContainsKey("md5Hash") && photo["md5Hash"] != null)
                    {
                        string hash = photo["md5Hash"].ToString().Trim();
                        if (!string.IsNullOrEmpty(hash))
                        {
                            string filePath;
                            bool exists = hashToFilePathMap.TryGetValue(hash, out filePath) && !string.IsNullOrEmpty(filePath) && File.Exists(filePath);
                            if (!exists)
                            {
                                missingHashes.Add(hash);
                            }
                        }
                    }
                }
            }
        }
        return missingHashes.Count;
    }

    public static List<KeyValuePair<string, string>> SnapshotPhotoPathsForMissingCheck(
        List<Dictionary<string, object>> itemsDb,
        Dictionary<string, string> hashToFilePathMap)
    {
        var list = new List<KeyValuePair<string, string>>();
        if (itemsDb == null) return list;
        var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach (var item in itemsDb)
        {
            if (item == null) continue;
            if (item.ContainsKey("photos") && item["photos"] != null)
            {
                foreach (var photo in NormalizePhotosList(item["photos"]))
                {
                    if (photo != null && photo.ContainsKey("md5Hash") && photo["md5Hash"] != null)
                    {
                        string hash = photo["md5Hash"].ToString().Trim();
                        if (!string.IsNullOrEmpty(hash) && seen.Add(hash))
                        {
                            string filePath = "";
                            if (hashToFilePathMap != null)
                            {
                                string mapped;
                                if (hashToFilePathMap.TryGetValue(hash, out mapped) && !string.IsNullOrEmpty(mapped))
                                {
                                    filePath = mapped;
                                }
                            }
                            list.Add(new KeyValuePair<string, string>(hash, filePath));
                        }
                    }
                }
            }
        }
        return list;
    }

    public static int CountMissingFilesFromSnapshot(List<KeyValuePair<string, string>> snapshot)
    {
        if (snapshot == null || snapshot.Count == 0) return 0;
        int missing = 0;
        for (int i = 0; i < snapshot.Count; i++)
        {
            string fp = snapshot[i].Value;
            if (string.IsNullOrEmpty(fp) || !File.Exists(fp))
            {
                missing++;
            }
        }
        return missing;
    }

    public static long GetDirectorySizeBytes(string dirPath)
    {
        if (string.IsNullOrEmpty(dirPath) || !Directory.Exists(dirPath)) return 0;
        long total = 0;
        try
        {
            var files = Directory.GetFiles(dirPath, "*.*", SearchOption.AllDirectories);
            foreach (var f in files)
            {
                try
                {
                    FileInfo fi = new FileInfo(f);
                    total += fi.Length;
                }
                catch { }
            }
        }
        catch { }
        return total;
    }

    public static string FormatBytes(long bytes)
    {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return (bytes / 1024.0).ToString("F1") + " KB";
        if (bytes < 1024 * 1024 * 1024) return (bytes / (1024.0 * 1024.0)).ToString("F1") + " MB";
        return (bytes / (1024.0 * 1024.0 * 1024.0)).ToString("F1") + " GB";
    }

    public class CleanupCandidate
    {
        public int itemId { get; set; }
        public string title { get; set; }
        public string status { get; set; }
        public string soldAtText { get; set; }
        public string photoHash { get; set; }
        public string fileName { get; set; }
        public string filePath { get; set; }
        public long sizeBytes { get; set; }
        public string sizeFormatted { get; set; }
    }

    public class CleanupPreviewResult
    {
        public long totalStorageBytes { get; set; }
        public string totalStorageFormatted { get; set; }
        public int candidateCount { get; set; }
        public long reclaimableBytes { get; set; }
        public string reclaimableFormatted { get; set; }
        public List<CleanupCandidate> candidates { get; set; }

        public CleanupPreviewResult()
        {
            candidates = new List<CleanupCandidate>();
        }
    }

    public static CleanupPreviewResult GetCleanupCandidates(List<Dictionary<string, object>> itemsDb, Dictionary<string, string> hashToFilePathMap, string syncDir)
    {
        var result = new CleanupPreviewResult();
        result.totalStorageBytes = GetDirectorySizeBytes(syncDir);
        result.totalStorageFormatted = FormatBytes(result.totalStorageBytes);

        if (itemsDb == null || hashToFilePathMap == null) return result;

        // 親IDごとのステータス辞書を構築（MERGED子が売却済み親に属するか判定するため）
        var statusById = new Dictionary<int, string>();
        foreach (var item in itemsDb)
        {
            if (item == null || !item.ContainsKey("id") || item["id"] == null) continue;
            try
            {
                int iid = Convert.ToInt32(item["id"]);
                string st = item.ContainsKey("status") && item["status"] != null ? item["status"].ToString().Trim() : "";
                statusById[iid] = st;
            }
            catch { }
        }

        // アクティブ商品（LISTED / DRAFT、または未売却親に属するMERGED子）が参照するハッシュ・ファイルパスを保護
        var protectedHashes = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        var protectedPaths = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach (var item in itemsDb)
        {
            if (item == null) continue;
            string st = item.ContainsKey("status") && item["status"] != null ? item["status"].ToString().Trim() : "";
            if (string.Equals(st, "SOLD", StringComparison.OrdinalIgnoreCase)) continue;

            if (string.Equals(st, "MERGED", StringComparison.OrdinalIgnoreCase))
            {
                int pid = 0;
                if (item.ContainsKey("mergedParentId") && item["mergedParentId"] != null)
                {
                    try { pid = Convert.ToInt32(item["mergedParentId"]); } catch { pid = 0; }
                }
                string parentStatus;
                if (pid > 0 && statusById.TryGetValue(pid, out parentStatus) &&
                    string.Equals(parentStatus, "SOLD", StringComparison.OrdinalIgnoreCase))
                {
                    continue;
                }
            }

            if (item.ContainsKey("photos") && item["photos"] != null)
            {
                foreach (var photo in NormalizePhotosList(item["photos"]))
                {
                    if (photo == null || !photo.ContainsKey("md5Hash") || photo["md5Hash"] == null) continue;
                    string pHash = photo["md5Hash"].ToString().Trim();
                    if (string.IsNullOrEmpty(pHash)) continue;
                    protectedHashes.Add(pHash);
                    string pPath;
                    if (hashToFilePathMap.TryGetValue(pHash, out pPath) && !string.IsNullOrEmpty(pPath))
                    {
                        protectedPaths.Add(pPath);
                    }
                }
            }
        }

        DateTime cutoff = DateTime.Now.AddDays(-30);
        var addedPaths = new HashSet<string>(StringComparer.OrdinalIgnoreCase);

        foreach (var item in itemsDb)
        {
            if (item == null) continue;

            string status = item.ContainsKey("status") ? (item["status"] ?? "").ToString().Trim() : "";
            string statusLabel = item.ContainsKey("statusLabel") ? (item["statusLabel"] ?? "").ToString() : "";

            // MERGED 単体や「まとめ売却済」子ラベルでは削除対象にせず、SOLD 本体のみ判定する
            bool isSold = string.Equals(status, "SOLD", StringComparison.OrdinalIgnoreCase);
            if (!isSold) continue;

            // soldAt の解析
            DateTime soldDate = DateTime.MinValue;
            bool hasValidSoldAt = false;

            if (item.ContainsKey("soldAt") && item["soldAt"] != null)
            {
                try
                {
                    long epochMs = Convert.ToInt64(item["soldAt"]);
                    if (epochMs > 0)
                    {
                        soldDate = DateTimeOffset.FromUnixTimeMilliseconds(epochMs).LocalDateTime;
                        hasValidSoldAt = true;
                    }
                }
                catch { }
            }

            if (item.ContainsKey("photos") && item["photos"] != null)
            {
                foreach (var photo in NormalizePhotosList(item["photos"]))
                {
                    if (photo == null || !photo.ContainsKey("md5Hash") || photo["md5Hash"] == null) continue;

                    string hash = photo["md5Hash"].ToString().Trim();
                    if (string.IsNullOrEmpty(hash)) continue;
                    if (protectedHashes.Contains(hash)) continue;

                    string filePath;
                    if (hashToFilePathMap.TryGetValue(hash, out filePath) && !string.IsNullOrEmpty(filePath) && File.Exists(filePath))
                    {
                        if (protectedPaths.Contains(filePath) || addedPaths.Contains(filePath)) continue;

                        FileInfo fi = new FileInfo(filePath);

                        DateTime targetDate = hasValidSoldAt ? soldDate : fi.LastWriteTime;

                        if (targetDate <= cutoff)
                        {
                            int id = item.ContainsKey("id") ? Convert.ToInt32(item["id"]) : 0;
                            string title = item.ContainsKey("title") ? (item["title"] ?? "無題").ToString() : "無題";

                            addedPaths.Add(filePath);
                            result.candidates.Add(new CleanupCandidate
                            {
                                itemId = id,
                                title = title,
                                status = statusLabel,
                                soldAtText = targetDate.ToString("yyyy/MM/dd"),
                                photoHash = hash,
                                fileName = fi.Name,
                                filePath = filePath,
                                sizeBytes = fi.Length,
                                sizeFormatted = FormatBytes(fi.Length)
                            });

                            result.reclaimableBytes += fi.Length;
                        }
                    }
                }
            }
        }

        result.candidateCount = result.candidates.Count;
        result.reclaimableFormatted = FormatBytes(result.reclaimableBytes);
        return result;
    }

    public static int ExecuteCleanup(List<CleanupCandidate> candidates, out long freedBytes)
    {
        int deletedCount = 0;
        freedBytes = 0;

        if (candidates == null) return 0;

        foreach (var c in candidates)
        {
            try
            {
                if (!string.IsNullOrEmpty(c.filePath) && File.Exists(c.filePath))
                {
                    FileInfo fi = new FileInfo(c.filePath);
                    long size = fi.Length;
                    File.Delete(c.filePath);
                    deletedCount++;
                    freedBytes += size;
                    Console.WriteLine("  -> [30日クリーンアップ] 削除成功: " + fi.Name + " (" + FormatBytes(size) + ")");
                }
            }
            catch (Exception ex)
            {
                Console.WriteLine("[30日クリーンアップ] ファイル削除失敗: " + c.filePath + " (" + ex.Message + ")");
            }
        }

        return deletedCount;
    }

    public static string GetPhotoTrashDir()
    {
        if (string.IsNullOrEmpty(_syncDir)) return "";
        return Path.Combine(_syncDir, "_photo_trash");
    }

    private static string GetPhotoTrashJsonPath()
    {
        if (string.IsNullOrEmpty(_syncDir)) return "";
        return Path.Combine(_syncDir, "photo_trash.json");
    }

    private static List<PhotoTrashEntry> LoadPhotoTrashLocked()
    {
        if (_photoTrashList != null) return _photoTrashList;
        _photoTrashList = new List<PhotoTrashEntry>();
        string path = GetPhotoTrashJsonPath();
        if (string.IsNullOrEmpty(path) || (!File.Exists(path) && !File.Exists(path + ".bak"))) return _photoTrashList;

        try
        {
            bool recovered;
            string errDetail;
            var entries = AtomicFileWriter.ReadJsonWithBackup<List<PhotoTrashEntry>>(path, list => list != null, out recovered, out errDetail);
            if (entries != null)
            {
                if (recovered)
                {
                    Console.WriteLine("[復旧] photo_trash.json を .bak から復元しました");
                    try { AtomicFileWriter.WriteTextAtomic(path, JsonConvert.SerializeObject(entries, Formatting.Indented), false); } catch { }
                }
                foreach (var entry in entries)
                {
                    if (entry == null || string.IsNullOrEmpty(entry.trashId)) continue;
                    _photoTrashList.Add(entry);
                }
            }
            else if (!string.IsNullOrEmpty(errDetail))
            {
                string corrupt = AtomicFileWriter.QuarantineCorruptFile(path);
                Console.WriteLine("[警告] photo_trash.json の読み込みに失敗しました: " + errDetail + (string.IsNullOrEmpty(corrupt) ? "" : " (退避: " + corrupt + ")"));
            }
        }
        catch (Exception ex)
        {
            Console.WriteLine("[警告] photo_trash.json の読み込みに失敗しました: " + ex.Message);
        }
        return _photoTrashList;
    }

    private static void SavePhotoTrashLocked()
    {
        string path = GetPhotoTrashJsonPath();
        if (string.IsNullOrEmpty(path) || _photoTrashList == null) return;
        try
        {
            string dir = Path.GetDirectoryName(path);
            if (!string.IsNullOrEmpty(dir) && !Directory.Exists(dir))
            {
                Directory.CreateDirectory(dir);
            }
            AtomicFileWriter.WriteTextAtomic(path, JsonConvert.SerializeObject(_photoTrashList, Formatting.Indented), true);
        }
        catch (Exception ex)
        {
            Console.WriteLine("[警告] photo_trash.json の保存に失敗しました: " + ex.Message);
        }
    }

    public static List<PhotoTrashEntry> GetPhotoTrashEntries()
    {
        lock (_photoTrashLock)
        {
            var list = LoadPhotoTrashLocked();
            var copy = new List<PhotoTrashEntry>(list);
            copy.Sort((a, b) => b.trashedAt.CompareTo(a.trashedAt));
            return copy;
        }
    }

    public static PhotoTrashEntry GetPhotoTrashEntry(string trashId)
    {
        if (string.IsNullOrEmpty(trashId)) return null;
        lock (_photoTrashLock)
        {
            var list = LoadPhotoTrashLocked();
            for (int i = 0; i < list.Count; i++)
            {
                if (string.Equals(list[i].trashId, trashId, StringComparison.OrdinalIgnoreCase))
                {
                    return list[i];
                }
            }
            return null;
        }
    }

    public static void AddPhotoTrashEntries(IEnumerable<PhotoTrashEntry> entries)
    {
        if (entries == null) return;
        lock (_photoTrashLock)
        {
            var list = LoadPhotoTrashLocked();
            bool changed = false;
            foreach (var entry in entries)
            {
                if (entry == null || string.IsNullOrEmpty(entry.trashId)) continue;
                list.Add(entry);
                changed = true;
            }
            if (changed)
            {
                SavePhotoTrashLocked();
            }
        }
    }

    public static List<PhotoTrashEntry> RemovePhotoTrashEntries(IEnumerable<string> trashIds)
    {
        var removed = new List<PhotoTrashEntry>();
        if (trashIds == null) return removed;
        var targetSet = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach (var id in trashIds)
        {
            if (!string.IsNullOrEmpty(id)) targetSet.Add(id.Trim());
        }
        if (targetSet.Count == 0) return removed;

        lock (_photoTrashLock)
        {
            var list = LoadPhotoTrashLocked();
            var remaining = new List<PhotoTrashEntry>();
            for (int i = 0; i < list.Count; i++)
            {
                if (targetSet.Contains(list[i].trashId))
                {
                    removed.Add(list[i]);
                }
                else
                {
                    remaining.Add(list[i]);
                }
            }
            if (removed.Count > 0)
            {
                _photoTrashList = remaining;
                SavePhotoTrashLocked();
            }
        }
        return removed;
    }

    public static List<PhotoTrashEntry> ClearAllPhotoTrashEntries()
    {
        lock (_photoTrashLock)
        {
            var list = LoadPhotoTrashLocked();
            var removed = new List<PhotoTrashEntry>(list);
            if (list.Count > 0)
            {
                _photoTrashList = new List<PhotoTrashEntry>();
                SavePhotoTrashLocked();
            }
            return removed;
        }
    }
}
