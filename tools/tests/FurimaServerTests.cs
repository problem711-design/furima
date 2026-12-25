using System;
using System.Collections.Generic;
using System.IO;
using System.Net;
using System.Reflection;
using System.Text;
using Newtonsoft.Json.Linq;

public static class FurimaServerTests
{
    private static int passed = 0;
    private static int failed = 0;

    private static void AssertTrue(bool cond, string message)
    {
        if (!cond) throw new Exception("Assertion failed: " + message);
    }

    private static void AssertEquals(string expected, string actual, string message)
    {
        if (!string.Equals(expected, actual, StringComparison.Ordinal))
        {
            throw new Exception(message + " (expected='" + expected + "', actual='" + actual + "')");
        }
    }

    private static void RunTest(string name, Action body)
    {
        try
        {
            body();
            passed++;
            Console.WriteLine("[PASS] " + name);
        }
        catch (Exception ex)
        {
            failed++;
            Console.WriteLine("[FAIL] " + name + ": " + ex.Message);
        }
    }

    public static int Main(string[] args)
    {
        string tempRoot = Path.Combine(Path.GetTempPath(), "furima_cs_tests_" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(tempRoot);
        try
        {
            RunTest("DashboardHtml embeds FurimaDashboard.html and escapes authToken", () =>
            {
                string html = DashboardHtml.GetHtml("tok'123");
                AssertTrue(html.Contains("<!DOCTYPE html>"), "HTML header missing");
                AssertTrue(html.Contains("const AUTH_TOKEN = 'tok\\'123';"), "Escaped AUTH_TOKEN missing");
                AssertTrue(!html.Contains("__AUTH_TOKEN__"), "Placeholder was not replaced");
            });

            RunTest("AtomicFileWriter writes .bak and recovers when primary file is missing", () =>
            {
                string path = Path.Combine(tempRoot, "sample.json");
                AtomicFileWriter.WriteTextAtomic(path, "{\"v\":1}", true);
                AtomicFileWriter.WriteTextAtomic(path, "{\"v\":2}", true);
                AssertTrue(File.Exists(path + ".bak"), ".bak file missing");
                File.Delete(path);

                bool recovered;
                string err;
                var loaded = AtomicFileWriter.ReadJsonWithBackup<Dictionary<string, int>>(path, d => d != null && d.ContainsKey("v"), out recovered, out err);
                AssertTrue(recovered, "Should recover from .bak when primary is missing");
                AssertTrue(loaded != null && loaded["v"] == 1, "Recovered value mismatch");
            });

            RunTest("ReferencePhotoStore recovers from .bak alone and restores primary json", () =>
            {
                string syncDir = Path.Combine(tempRoot, "sync_ref_test");
                Directory.CreateDirectory(syncDir);
                SyncStore.SetSyncDirForTest(syncDir);
                ReferencePhotoStore.ResetCacheForTest();

                string refPath = Path.Combine(syncDir, "claude_references.json");
                string md5 = "0123456789abcdef0123456789abcdef";
                string json = "{\"references\":[{\"md5\":\"" + md5 + "\",\"displayName\":\"test\",\"fileName\":\"ref.jpg\",\"addedAt\":12345}]}";
                File.WriteAllText(refPath + ".bak", json, Encoding.UTF8);

                var refs = ReferencePhotoStore.GetEntries();
                AssertTrue(refs.Count == 1, "Expected 1 recovered reference, got " + refs.Count);
                AssertEquals(md5, refs[0].md5, "Recovered MD5 mismatch");
                AssertTrue(File.Exists(refPath), "Primary claude_references.json should be restored on disk");
            });

            RunTest("ClaudeJobStore.IsValidMd5 validates 32-char lowercase hex", () =>
            {
                AssertTrue(ReferencePhotoStore.IsValidMd5("0123456789abcdef0123456789abcdef"), "Valid MD5 rejected");
                AssertTrue(!ReferencePhotoStore.IsValidMd5("0123456789ABCDEF0123456789ABCDEF"), "Uppercase should be rejected");
                AssertTrue(!ReferencePhotoStore.IsValidMd5("short"), "Short string should be rejected");
            });

            RunTest("FurimaServerNative.MatchesIfNoneMatch handles quoted, weak, multi, and wildcard ETags", () =>
            {
                string h = "abcdef0123456789abcdef0123456789";
                string etag = "\"" + h + "\"";
                AssertTrue(FurimaServerNative.MatchesIfNoneMatch(etag, etag, h), "Exact ETag failed");
                AssertTrue(FurimaServerNative.MatchesIfNoneMatch("W/" + etag, etag, h), "Weak ETag failed");
                AssertTrue(FurimaServerNative.MatchesIfNoneMatch("\"other\", " + etag, etag, h), "Multi-ETag failed");
                AssertTrue(FurimaServerNative.MatchesIfNoneMatch("*", etag, h), "Wildcard failed");
                AssertTrue(!FurimaServerNative.MatchesIfNoneMatch("\"different\"", etag, h), "Non-matching ETag matched");
            });

            RunTest("FurimaServerNative.DetectImageExtension detects JPEG/PNG/GIF/WEBP magic bytes", () =>
            {
                AssertEquals(".png", FurimaServerNative.DetectImageExtension(new byte[] { 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A }), "PNG detection failed");
                AssertEquals(".jpg", FurimaServerNative.DetectImageExtension(new byte[] { 0xFF, 0xD8, 0xFF, 0xE0 }), "JPG detection failed");
                AssertEquals(".gif", FurimaServerNative.DetectImageExtension(new byte[] { 0x47, 0x49, 0x46, 0x38, 0x39, 0x61 }), "GIF detection failed");
            });

            RunTest("FurimaServerNative.IsTrustedClaudeIp validates exact IP, IPv4-mapped IPv6, and rejects forwarded/untrusted", () =>
            {
                string trusted = "100.64.10.20";
                AssertTrue(FurimaServerNative.IsTrustedClaudeIp(IPAddress.Parse("100.64.10.20"), false, trusted), "Exact IPv4 should match");
                AssertTrue(FurimaServerNative.IsTrustedClaudeIp(IPAddress.Parse("::ffff:100.64.10.20"), false, trusted), "IPv4-mapped IPv6 should match");
                AssertTrue(!FurimaServerNative.IsTrustedClaudeIp(IPAddress.Parse("100.64.10.20"), true, trusted), "Forwarded header must be rejected");
                AssertTrue(!FurimaServerNative.IsTrustedClaudeIp(IPAddress.Parse("100.64.10.21"), false, trusted), "Different IP must be rejected");
                AssertTrue(!FurimaServerNative.IsTrustedClaudeIp(IPAddress.Parse("100.64.10.20"), false, ""), "Empty config must be rejected");
            });

            RunTest("FurimaServerNative.IsTrustedUiIp matches registered entries only and rejects forwarded/untrusted", () =>
            {
                var entries = new List<TrustedUiIpEntry>
                {
                    new TrustedUiIpEntry { ip = "100.64.10.20", label = "自宅 PC" },
                    new TrustedUiIpEntry { ip = "100.64.10.30", label = "" }
                };
                AssertTrue(FurimaServerNative.IsTrustedUiIp(IPAddress.Parse("100.64.10.20"), false, entries), "Exact IPv4 should match");
                AssertTrue(FurimaServerNative.IsTrustedUiIp(IPAddress.Parse("100.64.10.30"), false, entries), "Second entry should match regardless of label");
                AssertTrue(FurimaServerNative.IsTrustedUiIp(IPAddress.Parse("::ffff:100.64.10.20"), false, entries), "IPv4-mapped IPv6 should match");
                AssertTrue(!FurimaServerNative.IsTrustedUiIp(IPAddress.Parse("100.64.10.20"), true, entries), "Forwarded header must be rejected");
                AssertTrue(!FurimaServerNative.IsTrustedUiIp(IPAddress.Parse("100.64.10.21"), false, entries), "Different IP must be rejected");
                AssertTrue(!FurimaServerNative.IsTrustedUiIp(IPAddress.Parse("100.64.10.20"), false, new List<TrustedUiIpEntry>()), "Empty list must be rejected");
                AssertTrue(!FurimaServerNative.IsTrustedUiIp(IPAddress.Parse("100.64.10.20"), false, null), "Null entries must be rejected");
                var mappedEntries = new List<TrustedUiIpEntry>
                {
                    new TrustedUiIpEntry { ip = "::ffff:100.64.10.40", label = "mapped" }
                };
                AssertTrue(FurimaServerNative.IsTrustedUiIp(IPAddress.Parse("100.64.10.40"), false, mappedEntries), "IPv4-mapped entry should match plain IPv4 remote");
            });

            RunTest("SyncStore persists trustedUiIps across store.json reload, returns defensive copies, and SaveDefaultSettings preserves them", () =>
            {
                string baseDir = Path.Combine(tempRoot, "sync_trusted_ui_ips");
                Directory.CreateDirectory(baseDir);
                string token = "toktest456";
                SyncStore.Initialize(baseDir, ref token);
                var entries = new List<TrustedUiIpEntry>
                {
                    new TrustedUiIpEntry { ip = "100.64.10.20", label = "自宅 PC" },
                    new TrustedUiIpEntry { ip = "100.64.10.30", label = "" }
                };
                AssertTrue(SyncStore.SetTrustedUiIps(entries), "SetTrustedUiIps failed");
                // 呼び出し側が渡したリスト／エントリを後から書き換えても保存内容に影響しないこと
                entries.Add(new TrustedUiIpEntry { ip = "100.64.10.99", label = "mutated" });
                entries[0].ip = "100.64.10.98";
                var loaded = SyncStore.GetTrustedUiIps();
                AssertTrue(loaded.Count == 2, "Expected 2 entries after caller mutation, got " + loaded.Count);
                AssertEquals("100.64.10.20", loaded[0].ip, "Stored ip mutated by caller list change");
                // 取得したリストを書き換えても保存内容に影響しないこと (防御的コピー)
                loaded[0].ip = "100.64.10.97";
                loaded.Clear();
                AssertTrue(SyncStore.GetTrustedUiIps().Count == 2, "GetTrustedUiIps defensive copy failed");

                // SaveDefaultSettings で trustedUiIps が消去されないこと
                var defaults = SyncStore.GetDefaultSettings();
                SyncStore.SaveDefaultSettings(defaults);
                AssertTrue(SyncStore.GetTrustedUiIps().Count == 2, "trustedUiIps lost after SaveDefaultSettings");

                // 再読込でも保持されること
                string token2 = "";
                SyncStore.Initialize(baseDir, ref token2);
                var reloaded = SyncStore.GetTrustedUiIps();
                AssertTrue(reloaded.Count == 2, "Expected 2 entries after reload, got " + reloaded.Count);
                AssertEquals("100.64.10.20", reloaded[0].ip, "Reloaded ip mismatch");
                AssertEquals("自宅 PC", reloaded[0].label, "Reloaded label mismatch");
                AssertEquals("100.64.10.30", reloaded[1].ip, "Reloaded second ip mismatch");
            });

            RunTest("SyncStore.TryAddTrustedUiIp rejects duplicates and 16-entry cap and 41-char label", () =>
            {
                string baseDir = Path.Combine(tempRoot, "sync_trusted_ui_atomic");
                Directory.CreateDirectory(baseDir);
                string token = "toktest789";
                SyncStore.Initialize(baseDir, ref token);
                AssertTrue(SyncStore.SetTrustedUiIps(new List<TrustedUiIpEntry>()), "Clear list failed");

                AssertTrue(SyncStore.TryAddTrustedUiIp("100.64.10.20", "自宅 PC") == null, "First add should succeed");
                AssertTrue(SyncStore.TryAddTrustedUiIp("100.64.10.20", "重複") == "duplicate", "Duplicate add should be rejected");
                AssertTrue(SyncStore.GetTrustedUiIps().Count == 1, "Duplicate add changed the list");
                AssertTrue(SyncStore.TryAddTrustedUiIp("100.64.10.21", new string('あ', 41)) == "label", "41-char label should be rejected");
                AssertTrue(SyncStore.GetTrustedUiIps().Count == 1, "Over-long label add changed the list");
                AssertTrue(SyncStore.TryAddTrustedUiIp("100.64.10.21", new string('あ', 40)) == null, "40-char label should be accepted");
                AssertTrue(SyncStore.GetTrustedUiIps().Count == 2, "Expected 2 entries after 40-char label add");

                for (int i = 1; i <= 14; i++)
                {
                    string ip = "100.64.10." + (30 + i).ToString();
                    AssertTrue(SyncStore.TryAddTrustedUiIp(ip, "") == null, "Add " + ip + " should succeed");
                }
                AssertTrue(SyncStore.GetTrustedUiIps().Count == 16, "Expected 16 entries at cap");
                AssertTrue(SyncStore.TryAddTrustedUiIp("100.64.10.99", "") == "limit", "17th add should be rejected");
                AssertTrue(SyncStore.GetTrustedUiIps().Count == 16, "Over-cap add changed the list");
            });

            RunTest("SyncStore.RemoveTrustedUiIp skips store.json write when IP is absent", () =>
            {
                string baseDir = Path.Combine(tempRoot, "sync_trusted_ui_remove");
                Directory.CreateDirectory(baseDir);
                string token = "toktest101";
                SyncStore.Initialize(baseDir, ref token);
                AssertTrue(SyncStore.SetTrustedUiIps(new List<TrustedUiIpEntry>()), "Clear list failed");
                AssertTrue(SyncStore.TryAddTrustedUiIp("100.64.10.20", "自宅 PC") == null, "Add should succeed");
                AssertTrue(SyncStore.TryAddTrustedUiIp("100.64.10.30", "") == null, "Second add should succeed");

                string storePath = Path.Combine(baseDir, "store.json");
                string beforeJson = File.ReadAllText(storePath, Encoding.UTF8);
                AssertTrue(SyncStore.RemoveTrustedUiIp("100.64.10.200") == "notfound", "Removing absent IP should report notfound");
                AssertEquals(beforeJson, File.ReadAllText(storePath, Encoding.UTF8), "Removing absent IP rewrote store.json");
                AssertTrue(SyncStore.GetTrustedUiIps().Count == 2, "Absent remove changed the list");

                AssertTrue(SyncStore.RemoveTrustedUiIp("100.64.10.20") == null, "Removing present IP should succeed");
                AssertTrue(SyncStore.GetTrustedUiIps().Count == 1, "Expected 1 entry after remove");
                AssertTrue(SyncStore.RemoveTrustedUiIp("100.64.10.20") == "notfound", "Re-removing should report notfound");
            });

            RunTest("SyncStore.SetTrustedUiIps rolls back in-memory list when store.json write fails", () =>
            {
                string baseDir = Path.Combine(tempRoot, "sync_trusted_ui_rollback");
                Directory.CreateDirectory(baseDir);
                string token = "toktest202";
                SyncStore.Initialize(baseDir, ref token);
                // まず通常の store.json に 1 件登録しておく (空リストからの失敗だけでは
                // 「元のリストへ復旧」と「空に初期化」を区別できないため)
                AssertTrue(SyncStore.TryAddTrustedUiIp("100.64.10.10", "既存 PC") == null, "Initial add should succeed");
                // store.json の場所にディレクトリを置き、以降の書き込みを必ず失敗させる
                File.Delete(Path.Combine(baseDir, "store.json"));
                Directory.CreateDirectory(Path.Combine(baseDir, "store.json"));
                var entries = new List<TrustedUiIpEntry>
                {
                    new TrustedUiIpEntry { ip = "100.64.10.20", label = "自宅 PC" }
                };
                AssertTrue(!SyncStore.SetTrustedUiIps(entries), "SetTrustedUiIps should fail when store.json is unwritable");
                var afterSet = SyncStore.GetTrustedUiIps();
                AssertTrue(afterSet.Count == 1 && afterSet[0].ip == "100.64.10.10", "Failed save must restore previous in-memory list");
                AssertTrue(SyncStore.TryAddTrustedUiIp("100.64.10.30", "") == "save", "TryAdd should report save failure");
                AssertTrue(SyncStore.GetTrustedUiIps().Count == 1, "Failed TryAdd must not change in-memory list");
            });

            RunTest("SyncStore persists lastClaudePatrolContactAt across store.json reload and SaveDefaultSettings", () =>
            {
                string baseDir = Path.Combine(tempRoot, "sync_patrol_contact");
                Directory.CreateDirectory(baseDir);
                string token = "toktest123";
                SyncStore.Initialize(baseDir, ref token);
                AssertTrue(SyncStore.SetTrustedMuseIp("100.64.1.50"), "SetTrustedMuseIp failed");
                long ts = 1790000123456L;
                SyncStore.SetLastClaudePatrolContactAt(ts, true);
                AssertTrue(SyncStore.GetLastClaudePatrolContactAt() == ts, "Patrol contact timestamp mismatch in memory");

                var defaults = SyncStore.GetDefaultSettings();
                SyncStore.SaveDefaultSettings(defaults);

                string token2 = "";
                SyncStore.Initialize(baseDir, ref token2);
                AssertEquals("100.64.1.50", SyncStore.GetTrustedMuseIp(), "trustedMuseIp lost on reload");
                AssertTrue(SyncStore.GetLastClaudePatrolContactAt() == ts, "lastClaudePatrolContactAt lost on reload");

                // Initialize 直後は間引きタイマーがリセットされ、forcePersist=false でも即座に store.json へ永続化される
                long ts2 = ts + 1000L;
                SyncStore.SetLastClaudePatrolContactAt(ts2, false);
                string token3 = "";
                SyncStore.Initialize(baseDir, ref token3);
                AssertTrue(SyncStore.GetLastClaudePatrolContactAt() == ts2, "lastClaudePatrolContactAt with forcePersist=false should persist right after Initialize");
            });

            RunTest("ClaudeJobStore.WakeOnStartupIfExecutable bumps revision only when approved/processing jobs exist", () =>
            {
                string syncDir = Path.Combine(tempRoot, "wake_startup_test");
                Directory.CreateDirectory(syncDir);
                SyncStore.SetSyncDirForTest(syncDir);
                ClaudeJobStore.ResetCacheForTest();

                var waitingJob = new ClaudeJob
                {
                    itemId = 1,
                    itemUuid = "uuid-wait",
                    itemTitle = "wait item",
                    queue = "waiting",
                    templateId = "t1",
                    templateName = "tmpl",
                    photos = new List<ClaudeJobPhoto> { new ClaudeJobPhoto { md5 = "0123456789abcdef0123456789abcdef", fileName = "a.jpg" } }
                };
                ClaudeJobStore.CreateJob(waitingJob);
                long revBefore = ClaudeJobStore.GetRevision();
                AssertTrue(!ClaudeJobStore.WakeOnStartupIfExecutable(), "Waiting job alone should not trigger startup wake");
                AssertTrue(ClaudeJobStore.GetRevision() == revBefore, "Revision should not change when no executable jobs");

                var patrolJob = new ClaudeJob
                {
                    itemId = 2,
                    itemUuid = "uuid-app",
                    itemTitle = "approved item",
                    queue = "patrol",
                    templateId = "t1",
                    templateName = "tmpl",
                    photos = new List<ClaudeJobPhoto> { new ClaudeJobPhoto { md5 = "abcdef0123456789abcdef0123456789", fileName = "b.jpg" } }
                };
                var createdPatrol = ClaudeJobStore.CreateJob(patrolJob);
                ClaudeJobStore.MutateJob(createdPatrol.jobId, j =>
                {
                    j.status = "approved";
                    j.jobToken = "tok-keep";
                    return true;
                });
                long revAfterApprove = ClaudeJobStore.GetRevision();
                ClaudeJobStore.ResetCacheForTest();

                AssertTrue(ClaudeJobStore.WakeOnStartupIfExecutable(), "Approved job should trigger startup wake");
                AssertTrue(ClaudeJobStore.GetRevision() == revAfterApprove + 1, "Revision should increment by 1 on startup wake");
                var reloaded = ClaudeJobStore.GetJob(createdPatrol.jobId);
                AssertEquals("approved", reloaded.status, "Startup wake must not mutate job status");
                AssertEquals("tok-keep", reloaded.jobToken, "Startup wake must not mutate jobToken");
            });

            RunTest("P3 Plan B: approval_pending and approved never auto-drop to waiting; expired processing stops as done_with_errors", () =>
            {
                string syncDir = Path.Combine(tempRoot, "p3_plan_b_test");
                Directory.CreateDirectory(syncDir);
                SyncStore.SetSyncDirForTest(syncDir);
                ClaudeJobStore.ResetCacheForTest();

                long oldTs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds() - (120L * 60L * 1000L);

                var pendingJob = ClaudeJobStore.CreateJob(new ClaudeJob
                {
                    itemId = 10,
                    itemUuid = "uuid-p",
                    itemTitle = "pending item",
                    queue = "patrol",
                    templateId = "t1",
                    templateName = "tmpl",
                    photos = new List<ClaudeJobPhoto> { new ClaudeJobPhoto { md5 = "11111111111111111111111111111111", fileName = "p.jpg" } }
                });
                ClaudeJobStore.MutateJob(pendingJob.jobId, j => { j.approvalRequestedAt = oldTs; return true; });
                AssertTrue(!FurimaServerNative.ApplyApprovalPendingExpiry(ClaudeJobStore.GetJob(pendingJob.jobId)), "approval_pending should not auto-expire");
                AssertEquals("approval_pending", ClaudeJobStore.GetJob(pendingJob.jobId).status, "approval_pending should remain approval_pending");

                var approvedJob = ClaudeJobStore.CreateJob(new ClaudeJob
                {
                    itemId = 11,
                    itemUuid = "uuid-a",
                    itemTitle = "approved item",
                    queue = "patrol",
                    templateId = "t1",
                    templateName = "tmpl",
                    photos = new List<ClaudeJobPhoto> { new ClaudeJobPhoto { md5 = "22222222222222222222222222222222", fileName = "a.jpg" } }
                });
                ClaudeJobStore.MutateJob(approvedJob.jobId, j =>
                {
                    j.status = "approved";
                    j.jobToken = "tok-app";
                    j.jobTokenExpiresAt = oldTs;
                    return true;
                });
                AssertTrue(!FurimaServerNative.ApplyTokenExpiry(ClaudeJobStore.GetJob(approvedJob.jobId)), "approved should not expire or drop to waiting");
                AssertEquals("approved", ClaudeJobStore.GetJob(approvedJob.jobId).status, "approved must remain approved");

                var procJob = ClaudeJobStore.CreateJob(new ClaudeJob
                {
                    itemId = 12,
                    itemUuid = "uuid-proc",
                    itemTitle = "processing item",
                    queue = "patrol",
                    templateId = "t1",
                    templateName = "tmpl",
                    photos = new List<ClaudeJobPhoto> { new ClaudeJobPhoto { md5 = "33333333333333333333333333333333", fileName = "proc.jpg" } }
                });
                ClaudeJobStore.MutateJob(procJob.jobId, j =>
                {
                    j.status = "processing";
                    j.jobToken = "tok-proc";
                    j.jobTokenExpiresAt = oldTs;
                    return true;
                });
                AssertTrue(FurimaServerNative.ApplyTokenExpiry(ClaudeJobStore.GetJob(procJob.jobId)), "expired processing should terminate");
                var afterProc = ClaudeJobStore.GetJob(procJob.jobId);
                AssertEquals("done_with_errors", afterProc.status, "expired processing with 0 results must become done_with_errors, never waiting");
                AssertTrue(afterProc.errors != null && afterProc.errors.Count == 1, "expired processing should record timeout error");
                AssertTrue(string.IsNullOrEmpty(afterProc.jobToken), "jobToken must be cleared on expiry termination");
            });

            RunTest("ClaudeJobStore.CountExecutableJobs counts approved and processing only", () =>
            {
                string syncDir = Path.Combine(tempRoot, "exec_count_test");
                Directory.CreateDirectory(syncDir);
                SyncStore.SetSyncDirForTest(syncDir);
                ClaudeJobStore.ResetCacheForTest();

                var j1 = ClaudeJobStore.CreateJob(new ClaudeJob { itemId = 1, itemUuid = "u1", itemTitle = "w", queue = "waiting", templateId = "t1", templateName = "t" });
                var j2 = ClaudeJobStore.CreateJob(new ClaudeJob { itemId = 2, itemUuid = "u2", itemTitle = "p", queue = "patrol", templateId = "t1", templateName = "t" });
                var j3 = ClaudeJobStore.CreateJob(new ClaudeJob { itemId = 3, itemUuid = "u3", itemTitle = "a", queue = "patrol", templateId = "t1", templateName = "t" });
                ClaudeJobStore.MutateJob(j2.jobId, j => { j.status = "processing"; return true; });
                ClaudeJobStore.MutateJob(j3.jobId, j => { j.status = "approved"; return true; });
                AssertTrue(ClaudeJobStore.CountExecutableJobs() == 2, "Expected 2 executable jobs, got " + ClaudeJobStore.CountExecutableJobs());
            });

            RunTest("DashboardHtml.GetEditorHtml embeds auth token cleanly", () =>
            {
                string editorHtml = DashboardHtml.GetEditorHtml("ed'tok\\1");
                AssertTrue(!editorHtml.Contains("__AUTH_TOKEN__"), "__AUTH_TOKEN__ placeholder remained in GetEditorHtml");
                AssertTrue(editorHtml.Contains("ed\\'tok\\\\1"), "Auth token was not JS-escaped in GetEditorHtml");
            });

            RunTest("IsIgnoredAutoImportPath excludes _editor_workspace and keeps normal item photos", () =>
            {
                string syncDir = Path.Combine(tempRoot, "editor_ignore_test");
                Directory.CreateDirectory(syncDir);
                SyncStore.SetSyncDirForTest(syncDir);

                AssertTrue(FurimaServerNative.IsIgnoredAutoImportPath(Path.Combine(syncDir, "_editor_workspace")), "_editor_workspace root must be ignored");
                AssertTrue(FurimaServerNative.IsIgnoredAutoImportPath(Path.Combine(Path.Combine(syncDir, "_editor_workspace"), Path.Combine("projects", "item_1.json"))), "_editor_workspace projects must be ignored");
                AssertTrue(FurimaServerNative.IsIgnoredAutoImportPath(Path.Combine(Path.Combine(syncDir, "_editor_workspace"), Path.Combine("masks", "item_1.png"))), "_editor_workspace masks must be ignored");
                AssertTrue(!FurimaServerNative.IsIgnoredAutoImportPath(Path.Combine(Path.Combine(syncDir, "12_bracelet"), "photo_abcd1234.jpg")), "Normal item photo must not be ignored");
            });

            RunTest("Editor key validation and workspace project/mask/asset CRUD round-trip", () =>
            {
                string syncDir = Path.Combine(tempRoot, "editor_crud_test");
                Directory.CreateDirectory(syncDir);
                SyncStore.SetSyncDirForTest(syncDir);

                AssertTrue(FurimaServerNative.IsValidEditorKey("item_12_abcdef01"), "Valid key rejected");
                AssertTrue(!FurimaServerNative.IsValidEditorKey("../secret"), "Path traversal key must be rejected");
                AssertTrue(!FurimaServerNative.IsValidEditorKey("a/b"), "Slash key must be rejected");
                AssertTrue(!FurimaServerNative.IsValidEditorAssetId("bad..id"), "Traversal asset id must be rejected");

                byte[] pngBytes = new byte[] { 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D };
                string maskUrl = "data:image/png;base64," + Convert.ToBase64String(pngBytes);
                var projObj = new JObject();
                projObj["itemId"] = 12;
                projObj["itemUuid"] = "uuid-12";
                projObj["sourceMd5"] = "abcdef0123456789abcdef0123456789";
                projObj["mode"] = "whitebg";
                projObj["maskDataUrl"] = maskUrl;

                long updatedAt;
                string saveErr;
                AssertTrue(FurimaServerNative.SaveEditorProjectInternal("item_12_abcdef01", projObj, out updatedAt, out saveErr), "SaveEditorProjectInternal failed: " + saveErr);
                AssertTrue(updatedAt > 0, "updatedAt should be set");

                var list = FurimaServerNative.ListEditorProjectsInternal();
                AssertTrue(list.Count == 1, "Expected 1 editor project, got " + list.Count);
                AssertEquals("item_12_abcdef01", Convert.ToString(list[0]["projectKey"]), "Project key mismatch");
                AssertTrue((bool)list[0]["hasMask"], "hasMask should be true");

                var loaded = FurimaServerNative.LoadEditorProjectInternal("item_12_abcdef01");
                AssertTrue(loaded != null, "LoadEditorProjectInternal returned null");
                AssertEquals(maskUrl, (string)loaded["maskDataUrl"], "maskDataUrl round-trip mismatch");

                string assetErr;
                AssertTrue(FurimaServerNative.SaveEditorAssetInternal("stamps", "bad", new byte[] { 1, 2, 3 }, 10, 10, out assetErr) == null, "Non-image asset must be rejected");
                var stamp = FurimaServerNative.SaveEditorAssetInternal("stamps", "ShopLogo", pngBytes, 100, 50, out assetErr);
                AssertTrue(stamp != null, "SaveEditorAssetInternal failed: " + assetErr);

                var assets = FurimaServerNative.ListEditorAssetsInternal();
                var stampsList = assets["stamps"] as List<Dictionary<string, object>>;
                AssertTrue(stampsList != null && stampsList.Count == 1, "Expected 1 stamp asset");

                byte[] readBytes;
                string readMime;
                AssertTrue(FurimaServerNative.TryReadEditorAssetBytesInternal("stamps", Convert.ToString(stamp["id"]), out readBytes, out readMime), "TryReadEditorAssetBytesInternal failed");
                AssertEquals("image/png", readMime, "MIME mismatch");
                AssertTrue(FurimaServerNative.DeleteEditorAssetInternal("stamps", Convert.ToString(stamp["id"])), "DeleteEditorAssetInternal failed");
                AssertTrue(FurimaServerNative.DeleteEditorProjectInternal("item_12_abcdef01"), "DeleteEditorProjectInternal failed");
                AssertTrue(FurimaServerNative.LoadEditorProjectInternal("item_12_abcdef01") == null, "Deleted project should be null");
            });

            RunTest("Editor optimistic locking, monotonic updatedAt, workspace version, settings, and corrupt-file guards", () =>
            {
                string syncDir = Path.Combine(tempRoot, "editor_review_fixes_test");
                Directory.CreateDirectory(syncDir);
                SyncStore.SetSyncDirForTest(syncDir);

                var proj = new JObject();
                proj["itemId"] = 21;
                proj["sourceMd5"] = "0123456789abcdef0123456789abcdef";
                proj["expectedUpdatedAt"] = 0;

                long ts1, ts2, tsConflict;
                string err1, err2, errConflict, errBadType;
                bool c1, c2, cConflict, cBadType;

                AssertTrue(FurimaServerNative.SaveEditorProjectInternal("item_21_01234567", proj, out ts1, out err1, out c1), "Initial save failed: " + err1);
                AssertTrue(!c1 && ts1 > 0, "Initial save should set positive updatedAt without conflict");

                proj["expectedUpdatedAt"] = ts1;
                AssertTrue(FurimaServerNative.SaveEditorProjectInternal("item_21_01234567", proj, out ts2, out err2, out c2), "Second save failed: " + err2);
                AssertTrue(!c2 && ts2 > ts1, "updatedAt must strictly increase across consecutive saves");

                proj["expectedUpdatedAt"] = ts1;
                AssertTrue(!FurimaServerNative.SaveEditorProjectInternal("item_21_01234567", proj, out tsConflict, out errConflict, out cConflict), "Stale expectedUpdatedAt must fail");
                AssertTrue(cConflict && tsConflict == ts2, "Stale save must report conflict=true and current server updatedAt");

                proj["expectedUpdatedAt"] = "not-an-integer";
                AssertTrue(!FurimaServerNative.SaveEditorProjectInternal("item_21_01234567", proj, out tsConflict, out errBadType, out cBadType), "Non-integer expectedUpdatedAt must fail");
                AssertTrue(!cBadType, "Non-integer expectedUpdatedAt must fail as validation error, not conflict");

                var ver = FurimaServerNative.GetEditorWorkspaceVersionInternal();
                AssertTrue(Convert.ToInt64(ver["projectsUpdatedAt"]) >= ts2, "Workspace version must reflect latest projectsUpdatedAt");

                var settings = new JObject();
                settings["guideMode"] = "full";
                AssertTrue(FurimaServerNative.SaveEditorSettingsInternal(settings), "SaveEditorSettingsInternal failed");
                var loadedSettings = FurimaServerNative.LoadEditorSettingsInternal();
                AssertEquals("full", loadedSettings.Value<string>("guideMode"), "Loaded settings mismatch");

                var tplArr = new JArray();
                var tplObj = new JObject();
                tplObj["id"] = "tpl1";
                tplObj["name"] = "MyLayout";
                tplArr.Add(tplObj);
                AssertTrue(FurimaServerNative.SaveUserTemplatesInternal(tplArr), "SaveUserTemplatesInternal failed");
                var loadedTpls = FurimaServerNative.LoadUserTemplatesInternal();
                AssertTrue(loadedTpls.Count == 1, "Expected 1 user template");

                string tplFile = Path.Combine(FurimaServerNative.GetEditorWorkspaceDir(), "user_templates.json");
                File.WriteAllText(tplFile, "{ broken json", Encoding.UTF8);
                AssertTrue(FurimaServerNative.LoadUserTemplatesInternal().Count == 0, "Corrupt user_templates.json should return empty safely");

                string stampsDir = Path.Combine(Path.Combine(FurimaServerNative.GetEditorWorkspaceDir(), "assets"), "stamps");
                Directory.CreateDirectory(stampsDir);
                string corruptIdx = Path.Combine(stampsDir, "index.json");
                File.WriteAllText(corruptIdx, "{ broken index", Encoding.UTF8);
                byte[] pngBytes = new byte[] { 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D };
                string assetErr;
                AssertTrue(FurimaServerNative.SaveEditorAssetInternal("stamps", "ShouldAbort", pngBytes, 10, 10, out assetErr) == null, "SaveEditorAssetInternal must abort when index.json is corrupt");
                AssertEquals("{ broken index", File.ReadAllText(corruptIdx, Encoding.UTF8), "Corrupt index.json must not be overwritten");
            });

            RunTest("SyncStore persists FeePresetConfig store fields across SaveDefaultSettings and store.json reload", () =>
            {
                string baseDir = Path.Combine(tempRoot, "sync_preset_store_fields");
                Directory.CreateDirectory(baseDir);
                string token = "toktest301";
                SyncStore.Initialize(baseDir, ref token);

                var defaults = SyncStore.GetDefaultSettings();
                defaults.activePresetId = "yahoo_furima";
                defaults.presets = new List<FeePresetConfig>
                {
                    new FeePresetConfig { id = "yahoo_furima", name = "Yahoo!フリマ (基本)", feeRatePercent = 5, shippingCost = 210, expenseCost = 55, isStore = true, storeId = "yahoo_furima", storeColor = "#EF4444", csvFormatHint = "yahoo_furima" },
                    new FeePresetConfig { id = "yupaket_mini", name = "ゆうパケットポストmini", feeRatePercent = 5, shippingCost = 160, expenseCost = 20, isStore = false, storeId = "yahoo_furima", storeColor = "", csvFormatHint = "" },
                    new FeePresetConfig { id = "custom_shop", name = "カスタム店", feeRatePercent = 8, shippingCost = 300, expenseCost = 40, isStore = true, storeId = "custom_shop", storeColor = "#123456", csvFormatHint = "generic" }
                };
                // ストア分離後は stores が正。独自ストアは stores にも登録されている
                // 前提で保存する (stores に無い isStore プリセットは復活させず
                // legacy 導出で isStore=false に戻るのが新意味論)。
                defaults.stores.Add(new SalesStoreConfig { id = "custom_shop", name = "カスタム店", storeColor = "#123456", csvFormatHint = "generic" });
                SyncStore.SaveDefaultSettings(defaults);

                // GetDefaultSettings (Clone 経由) でも新4フィールドが欠落しないこと
                var loaded = SyncStore.GetDefaultSettings();
                var yahoo = loaded.presets.Find(p => p.id == "yahoo_furima");
                AssertTrue(yahoo != null, "yahoo_furima preset missing after SaveDefaultSettings");
                AssertTrue(yahoo.isStore, "yahoo_furima isStore lost after SaveDefaultSettings");
                AssertEquals("yahoo_furima", yahoo.storeId, "yahoo_furima storeId mismatch");
                AssertEquals("#EF4444", yahoo.storeColor, "yahoo_furima storeColor mismatch");
                AssertEquals("yahoo_furima", yahoo.csvFormatHint, "yahoo_furima csvFormatHint mismatch");
                var yupaket = loaded.presets.Find(p => p.id == "yupaket_mini");
                AssertTrue(yupaket != null, "yupaket_mini preset missing after SaveDefaultSettings");
                AssertTrue(!yupaket.isStore, "yupaket_mini must stay isStore=false when other stores exist");
                AssertEquals("yahoo_furima", yupaket.storeId, "yupaket_mini parent storeId mismatch");
                var custom = loaded.presets.Find(p => p.id == "custom_shop");
                AssertTrue(custom != null, "custom_shop preset missing after SaveDefaultSettings");
                AssertTrue(custom.isStore, "custom_shop isStore lost after SaveDefaultSettings");
                AssertEquals("custom_shop", custom.storeId, "custom_shop storeId mismatch");
                AssertEquals("#123456", custom.storeColor, "custom_shop storeColor mismatch");
                AssertEquals("generic", custom.csvFormatHint, "custom_shop csvFormatHint mismatch");
                var customStore = loaded.stores.Find(s => s.id == "custom_shop");
                AssertTrue(customStore != null, "custom_shop store missing after SaveDefaultSettings");
                AssertEquals("カスタム店", customStore.name, "custom_shop store name mismatch");
                AssertEquals("#123456", customStore.storeColor, "custom_shop store color mismatch");
                AssertEquals("generic", customStore.csvFormatHint, "custom_shop store csvFormatHint mismatch");

                // store.json 再読込でも保持されること
                string token2 = "";
                SyncStore.Initialize(baseDir, ref token2);
                var reloaded = SyncStore.GetDefaultSettings();
                var yahoo2 = reloaded.presets.Find(p => p.id == "yahoo_furima");
                AssertTrue(yahoo2 != null && yahoo2.isStore, "yahoo_furima isStore lost on store.json reload");
                AssertEquals("yahoo_furima", yahoo2.storeId, "yahoo_furima storeId lost on reload");
                AssertEquals("#EF4444", yahoo2.storeColor, "yahoo_furima storeColor lost on reload");
                AssertEquals("yahoo_furima", yahoo2.csvFormatHint, "yahoo_furima csvFormatHint lost on reload");
                var yupaket2 = reloaded.presets.Find(p => p.id == "yupaket_mini");
                AssertTrue(yupaket2 != null && !yupaket2.isStore, "yupaket_mini must stay isStore=false on reload");
                AssertEquals("yahoo_furima", yupaket2.storeId, "yupaket_mini storeId lost on reload");
                var custom2 = reloaded.presets.Find(p => p.id == "custom_shop");
                AssertTrue(custom2 != null && custom2.isStore, "custom_shop isStore lost on reload");
                AssertEquals("#123456", custom2.storeColor, "custom_shop storeColor lost on reload");
                AssertEquals("generic", custom2.csvFormatHint, "custom_shop csvFormatHint lost on reload");

                // 再読込した設定をそのまま SaveDefaultSettings しても保持されること
                SyncStore.SaveDefaultSettings(reloaded);
                string token3 = "";
                SyncStore.Initialize(baseDir, ref token3);
                var reloaded2 = SyncStore.GetDefaultSettings();
                var yahoo3 = reloaded2.presets.Find(p => p.id == "yahoo_furima");
                AssertTrue(yahoo3 != null && yahoo3.isStore, "yahoo_furima isStore lost after re-save and reload");
                AssertEquals("#EF4444", yahoo3.storeColor, "yahoo_furima storeColor lost after re-save and reload");
                AssertEquals("yahoo_furima", yahoo3.csvFormatHint, "yahoo_furima csvFormatHint lost after re-save and reload");
            });

            RunTest("SyncStore auto-corrects isStore when loading legacy store.json without store fields", () =>
            {
                string baseDir = Path.Combine(tempRoot, "sync_preset_legacy_store_json");
                Directory.CreateDirectory(baseDir);
                string syncPath = Path.Combine(baseDir, "sync");
                string escapedPath = syncPath.Replace("\\", "\\\\").Replace("\"", "\\\"");
                // 旧形式 store.json: プリセットに isStore/storeId/storeColor/csvFormatHint が無い
                string legacyJson =
                    "{\"storeId\":\"legacy-store-id-1\",\"path\":\"" + escapedPath + "\",\"authToken\":\"legacytoken123\"," +
                    "\"defaultSettings\":{\"defaultFeeRatePercent\":5,\"defaultShippingCost\":210,\"defaultExpenseCost\":55," +
                    "\"activePresetId\":\"yahoo_furima\",\"presets\":[" +
                    "{\"id\":\"yahoo_furima\",\"name\":\"Yahoo!フリマ (基本)\",\"feeRatePercent\":5,\"shippingCost\":210,\"expenseCost\":55}," +
                    "{\"id\":\"mercari\",\"name\":\"メルカリ\",\"feeRatePercent\":10,\"shippingCost\":210,\"expenseCost\":55}," +
                    "{\"id\":\"rakuma\",\"name\":\"楽天ラクマ\",\"feeRatePercent\":10,\"shippingCost\":180,\"expenseCost\":55}," +
                    "{\"id\":\"yupaket_mini\",\"name\":\"ゆうパケットポストmini\",\"feeRatePercent\":5,\"shippingCost\":160,\"expenseCost\":20}" +
                    "],\"titleTemplates\":[],\"descriptionTemplates\":[],\"promptTemplates\":[],\"settingsUpdatedAt\":0}}";
                File.WriteAllText(Path.Combine(baseDir, "store.json"), legacyJson, Encoding.UTF8);

                string token = "";
                SyncStore.Initialize(baseDir, ref token);
                var loaded = SyncStore.GetDefaultSettings();
                AssertTrue(loaded.presets != null && loaded.presets.Count == 4, "Expected 4 legacy presets, got " + (loaded.presets == null ? -1 : loaded.presets.Count));
                foreach (string storePresetId in new string[] { "yahoo_furima", "mercari", "rakuma" })
                {
                    var preset = loaded.presets.Find(p => p.id == storePresetId);
                    AssertTrue(preset != null, storePresetId + " preset missing from legacy store.json");
                    AssertTrue(preset.isStore, storePresetId + " should be auto-corrected to isStore=true");
                    AssertEquals(storePresetId, preset.storeId, storePresetId + " storeId should be auto-filled with its id");
                    AssertTrue(string.IsNullOrEmpty(preset.storeColor), storePresetId + " storeColor should be empty for legacy data");
                    AssertTrue(string.IsNullOrEmpty(preset.csvFormatHint), storePresetId + " csvFormatHint should be empty for legacy data");
                }
                var yupaket = loaded.presets.Find(p => p.id == "yupaket_mini");
                AssertTrue(yupaket != null, "yupaket_mini preset missing from legacy store.json");
                AssertTrue(!yupaket.isStore, "yupaket_mini must stay isStore=false after legacy auto-correction");

                // 補正結果を SaveDefaultSettings で保存し、再読込しても維持されること
                SyncStore.SaveDefaultSettings(loaded);
                string token2 = "";
                SyncStore.Initialize(baseDir, ref token2);
                var reloaded = SyncStore.GetDefaultSettings();
                var yahoo = reloaded.presets.Find(p => p.id == "yahoo_furima");
                AssertTrue(yahoo != null && yahoo.isStore, "yahoo_furima isStore correction lost after save and reload");
                AssertEquals("yahoo_furima", yahoo.storeId, "yahoo_furima storeId correction lost after save and reload");
                var yupaket2 = reloaded.presets.Find(p => p.id == "yupaket_mini");
                AssertTrue(yupaket2 != null && !yupaket2.isStore, "yupaket_mini must stay isStore=false after save and reload");
            });

            RunTest("Phase1a helpers: actualFeeCost 0/null distinction, profit, listedStores normalization", () =>
            {
                // CalcProfitWithActualFee: 実績0 (無料) は料率計算より優先、null は料率計算
                AssertTrue(FurimaServerNative.CalcProfitWithActualFee(1200, 10, 210, 55, 0) == 935, "actualFeeCost=0 must override rate");
                AssertTrue(FurimaServerNative.CalcProfitWithActualFee(1200, 10, 210, 55, null) == 815, "actualFeeCost=null must use rate");
                AssertTrue(FurimaServerNative.CalcProfitWithActualFee(1200, 10, 210, 55, 59) == 876, "actualFeeCost=59 must be reflected");
                AssertTrue(FurimaServerNative.CalcProfitWithActualFee(300, 10, 210, 55, 59) == 0, "profit display clamps at 0");

                // ParseNullableIntSafe: null/キー無し相当と 0 を区別する
                AssertTrue(FurimaServerNative.ParseNullableIntSafe(null) == null, "null must stay null");
                AssertTrue(FurimaServerNative.ParseNullableIntSafe(0) == 0, "0 must stay 0");
                AssertTrue(FurimaServerNative.ParseNullableIntSafe("59") == 59, "numeric string must parse");
                AssertTrue(FurimaServerNative.ParseNullableIntSafe("abc") == null, "unparseable must be null");

                // GetItemActualFeeCostSafe: キー無し/null は null、0 は保持、負値は 0
                var noKey = new Dictionary<string, object>();
                AssertTrue(FurimaServerNative.GetItemActualFeeCostSafe(noKey) == null, "missing key must be null");
                var nullVal = new Dictionary<string, object> { { "actualFeeCost", null } };
                AssertTrue(FurimaServerNative.GetItemActualFeeCostSafe(nullVal) == null, "explicit null must be null");
                var zeroVal = new Dictionary<string, object> { { "actualFeeCost", 0 } };
                AssertTrue(FurimaServerNative.GetItemActualFeeCostSafe(zeroVal) == 0, "0 fee must be kept");
                var negVal = new Dictionary<string, object> { { "actualFeeCost", -5 } };
                AssertTrue(FurimaServerNative.GetItemActualFeeCostSafe(negVal) == 0, "negative fee must clamp to 0");

                // NormalizeListedStores: trim・空除去・重複排除・出現順維持
                AssertEquals("yahoo_furima,mercari", FurimaServerNative.NormalizeListedStores(" yahoo_furima, mercari,,yahoo_furima "), "listedStores normalization");
                AssertEquals("", FurimaServerNative.NormalizeListedStores(""), "empty listedStores");
                AssertEquals("", FurimaServerNative.NormalizeListedStores(null), "null listedStores");
            });

            RunTest("Phase3 reconcile update: sold apply, actualFeeCost null keeps, listedStores append, non-sold reset", () =>
            {
                // AppendListedStore: 追記・重複排除・空は無操作
                AssertEquals("mercari,yahoo_furima", FurimaServerNative.AppendListedStore("mercari", "yahoo_furima"), "append store");
                AssertEquals("yahoo_furima", FurimaServerNative.AppendListedStore("yahoo_furima", " yahoo_furima "), "append duplicate store");
                AssertEquals("yahoo_furima", FurimaServerNative.AppendListedStore("yahoo_furima", ""), "append empty store");
                AssertEquals("yahoo_furima", FurimaServerNative.AppendListedStore("", "yahoo_furima"), "append to empty listedStores");

                var item = new Dictionary<string, object>
                {
                    { "id", 123 }, { "title", "旧タイトル" }, { "description", "説明" },
                    { "status", "LISTED" }, { "statusLabel", "出品中" },
                    { "price", 1200 }, { "soldPrice", 0 }, { "profit", 0 },
                    { "shippingCost", 210 }, { "feeRatePercent", 5 }, { "expenseCost", 55 },
                    { "useCustomSettings", false }, { "listedStores", "mercari" },
                    { "soldStore", "" }, { "costPrice", 0 }, { "actualFeeCost", null },
                    { "externalOrderId", "" }, { "soldAt", null },
                    { "createdAt", 1000L }, { "updatedAt", 1000L }, { "syncedToPhone", true }
                };
                var entry = JObject.Parse(
                    "{\"itemId\":123,\"status\":\"SOLD\",\"soldAt\":1797473340000,\"soldPrice\":1200," +
                    "\"actualFeeCost\":59,\"shippingCost\":160,\"externalOrderId\":\"z724736152\"," +
                    "\"soldStore\":\"yahoo_furima\",\"title\":null}");
                AssertTrue(FurimaServerNative.ApplyReconcileUpdateToItem(item, entry, "yahoo_furima", 2000L, 5, 55), "reconcile update must apply");
                AssertEquals("SOLD", (string)item["status"], "status must become SOLD");
                AssertEquals("売却済み", (string)item["statusLabel"], "statusLabel must follow status");
                AssertEquals("旧タイトル", (string)item["title"], "title null must keep existing title");
                AssertTrue(Convert.ToInt64(item["soldAt"]) == 1797473340000L, "soldAt must be applied");
                AssertTrue(Convert.ToInt32(item["soldPrice"]) == 1200, "soldPrice must be applied");
                AssertTrue(Convert.ToInt32(item["actualFeeCost"]) == 59, "actualFeeCost 59 must be applied");
                AssertTrue(Convert.ToInt32(item["shippingCost"]) == 160, "shippingCost must be applied");
                AssertTrue(Convert.ToBoolean(item["useCustomSettings"]), "shippingCost must set useCustomSettings");
                AssertEquals("mercari,yahoo_furima", (string)item["listedStores"], "soldStore must be appended to listedStores");
                AssertEquals("z724736152", (string)item["externalOrderId"], "externalOrderId must be applied");
                // profit = 1200 - 59 (実績) - 160 (送料) - 55 (経費) = 926
                AssertTrue(Convert.ToInt32(item["profit"]) == 926, "profit must reflect actualFeeCost, got " + item["profit"]);
                AssertTrue(Convert.ToInt64(item["updatedAt"]) == 2000L, "updatedAt must be nowMs");
                AssertTrue(!Convert.ToBoolean(item["syncedToPhone"]), "syncedToPhone must become false");

                // actualFeeCost null / キー無しは「変更なし」(既存実績を消さない)
                var nullFee = JObject.Parse("{\"itemId\":123,\"status\":\"SOLD\",\"actualFeeCost\":null,\"shippingCost\":null}");
                AssertTrue(FurimaServerNative.ApplyReconcileUpdateToItem(item, nullFee, "yahoo_furima", 3000L, 5, 55), "null fee update must apply");
                AssertTrue(Convert.ToInt32(item["actualFeeCost"]) == 59, "actualFeeCost null must keep existing fee");
                AssertTrue(Convert.ToInt32(item["shippingCost"]) == 160, "shippingCost null must keep existing shipping");
                AssertTrue(Convert.ToInt64(item["soldAt"]) == 1797473340000L, "soldAt missing must keep existing soldAt");

                // actualFeeCost 0 (無料) は保持し、負値は 0 に丸める
                var zeroFee = JObject.Parse("{\"itemId\":123,\"status\":\"SOLD\",\"actualFeeCost\":0}");
                AssertTrue(FurimaServerNative.ApplyReconcileUpdateToItem(item, zeroFee, "yahoo_furima", 4000L, 5, 55), "zero fee update must apply");
                AssertTrue(Convert.ToInt32(item["actualFeeCost"]) == 0, "actualFeeCost 0 must be kept");
                var negFee = JObject.Parse("{\"itemId\":123,\"status\":\"SOLD\",\"actualFeeCost\":-10}");
                AssertTrue(FurimaServerNative.ApplyReconcileUpdateToItem(item, negFee, "yahoo_furima", 5000L, 5, 55), "negative fee update must apply");
                AssertTrue(Convert.ToInt32(item["actualFeeCost"]) == 0, "negative actualFeeCost must clamp to 0");

                // 不正ステータスは適用せず false (辞書不変)
                var badStatus = JObject.Parse("{\"itemId\":123,\"status\":\"MERGED\"}");
                AssertTrue(!FurimaServerNative.ApplyReconcileUpdateToItem(item, badStatus, "yahoo_furima", 6000L, 5, 55), "invalid status must be rejected");
                AssertEquals("SOLD", (string)item["status"], "rejected update must not change status");

                // 注記9: 非売却系へ戻すと売却系項目をクリアし、listedStores は残す
                var relist = JObject.Parse("{\"itemId\":123,\"status\":\"LISTED\"}");
                AssertTrue(FurimaServerNative.ApplyReconcileUpdateToItem(item, relist, "yahoo_furima", 7000L, 5, 55), "relist update must apply");
                AssertTrue(Convert.ToInt32(item["soldPrice"]) == 0, "soldPrice must reset on relist");
                AssertTrue(item["soldAt"] == null, "soldAt must reset on relist");
                AssertEquals("", (string)item["soldStore"], "soldStore must reset on relist");
                AssertTrue(item["actualFeeCost"] == null, "actualFeeCost must reset on relist");
                // Build 13: 非売却へ戻してもストア別ID・派生 externalOrderId は保持する
                AssertEquals("z724736152", (string)item["externalOrderId"], "externalOrderId must survive relist");
                AssertEquals("{\"yahoo_furima\":\"z724736152\"}", (string)item["externalOrderIds"], "externalOrderIds must survive relist");
                AssertEquals("mercari,yahoo_furima", (string)item["listedStores"], "listedStores must survive relist");
            });

            RunTest("Phase3 reconcile update: custom promotion inherits defaults, soldStore not overwritten", () =>
            {
                // 非カスタム商品 (古い料率10%・梱包費999が残っている) へ CSV 送料を反映して
                // カスタムへ昇格する場合、entry 未指定の料率・梱包費は既定値を引き継ぐ
                var stale = new Dictionary<string, object>
                {
                    { "id", 124 }, { "title", "昇格テスト" }, { "description", "" },
                    { "status", "LISTED" }, { "statusLabel", "出品中" },
                    { "price", 2000 }, { "soldPrice", 0 }, { "profit", 0 },
                    { "shippingCost", 210 }, { "feeRatePercent", 10 }, { "expenseCost", 999 },
                    { "useCustomSettings", false }, { "listedStores", "yahoo_furima" },
                    { "soldStore", "" }, { "costPrice", 0 }, { "actualFeeCost", null },
                    { "externalOrderId", "" }, { "soldAt", null },
                    { "createdAt", 1000L }, { "updatedAt", 1000L }, { "syncedToPhone", true }
                };
                var shipOnly = JObject.Parse(
                    "{\"itemId\":124,\"status\":\"SOLD\",\"soldPrice\":2000,\"shippingCost\":160}");
                AssertTrue(FurimaServerNative.ApplyReconcileUpdateToItem(stale, shipOnly, "yahoo_furima", 2000L, 7, 80),
                    "promotion update must apply");
                AssertTrue(Convert.ToBoolean(stale["useCustomSettings"]), "shippingCost must promote to custom");
                AssertTrue(Convert.ToInt32(stale["feeRatePercent"]) == 7,
                    "feeRatePercent must inherit default on promotion, got " + stale["feeRatePercent"]);
                AssertTrue(Convert.ToInt32(stale["expenseCost"]) == 80,
                    "expenseCost must inherit default on promotion, got " + stale["expenseCost"]);
                AssertTrue(Convert.ToInt32(stale["shippingCost"]) == 160, "shippingCost must be applied");
                // profit = 2000 - 140 (料率7%) - 160 (送料) - 80 (梱包費) = 1620
                AssertTrue(Convert.ToInt32(stale["profit"]) == 1620,
                    "profit must use inherited defaults, got " + stale["profit"]);
                // soldStore 未指定・既存空なら fallbackStoreId で補完する
                AssertEquals("yahoo_furima", (string)stale["soldStore"], "empty soldStore must fall back to storeId");

                // entry が梱包費を指定した場合はその値を優先し、料率だけ既定値を引き継ぐ
                var stale2 = new Dictionary<string, object>(stale);
                stale2["useCustomSettings"] = false;
                stale2["feeRatePercent"] = 10;
                stale2["expenseCost"] = 999;
                var withExpense = JObject.Parse(
                    "{\"itemId\":124,\"status\":\"SOLD\",\"soldPrice\":2000,\"shippingCost\":160,\"expenseCost\":30}");
                AssertTrue(FurimaServerNative.ApplyReconcileUpdateToItem(stale2, withExpense, "yahoo_furima", 3000L, 7, 80),
                    "promotion with expense must apply");
                AssertTrue(Convert.ToInt32(stale2["expenseCost"]) == 30, "explicit expenseCost must win over default");
                AssertTrue(Convert.ToInt32(stale2["feeRatePercent"]) == 7, "unspecified feeRatePercent must inherit default");

                // 既にカスタムだった商品は既定値で上書きしない
                var custom = new Dictionary<string, object>(stale);
                custom["useCustomSettings"] = true;
                custom["feeRatePercent"] = 10;
                custom["expenseCost"] = 999;
                AssertTrue(FurimaServerNative.ApplyReconcileUpdateToItem(custom, shipOnly, "yahoo_furima", 4000L, 7, 80),
                    "already-custom update must apply");
                AssertTrue(Convert.ToInt32(custom["feeRatePercent"]) == 10, "custom feeRatePercent must be kept");
                AssertTrue(Convert.ToInt32(custom["expenseCost"]) == 999, "custom expenseCost must be kept");

                // soldStore 未指定でも既存値があれば fallbackStoreId で上書きしない
                var otherStore = new Dictionary<string, object>(stale);
                otherStore["soldStore"] = "mercari";
                otherStore["listedStores"] = "mercari";
                var noStore = JObject.Parse("{\"itemId\":124,\"status\":\"SOLD\",\"soldPrice\":2000}");
                AssertTrue(FurimaServerNative.ApplyReconcileUpdateToItem(otherStore, noStore, "yahoo_furima", 5000L, 7, 80),
                    "no-store update must apply");
                AssertEquals("mercari", (string)otherStore["soldStore"], "existing soldStore must not be overwritten by fallback");
            });

            RunTest("Phase3 reconcile create: defaults, createdAt=soldAt, profit, invalid status rejected", () =>
            {
                var entry = JObject.Parse(
                    "{\"title\":\"未登録商品タイトル\",\"status\":\"SOLD\",\"soldAt\":1797473340000," +
                    "\"price\":1200,\"soldPrice\":1200,\"actualFeeCost\":0,\"shippingCost\":210," +
                    "\"expenseCost\":55,\"costPrice\":0,\"externalOrderId\":\"z727865006\"," +
                    "\"soldStore\":\"yahoo_furima\",\"listedStores\":\"yahoo_furima\"}");
                var created = FurimaServerNative.BuildReconcileCreatedItem(entry, 456, "uuid-456", 9000L, "yahoo_furima", 5, 210, 55);
                AssertTrue(created != null, "reconcile create must build an item");
                AssertTrue(Convert.ToInt32(created["id"]) == 456, "created id mismatch");
                AssertEquals("uuid-456", (string)created["syncUuid"], "created syncUuid mismatch");
                AssertEquals("SOLD", (string)created["status"], "created status mismatch");
                AssertTrue(Convert.ToInt64(created["createdAt"]) == 1797473340000L, "createdAt must default to soldAt");
                AssertTrue(Convert.ToInt64(created["soldAt"]) == 1797473340000L, "soldAt mismatch");
                AssertTrue(Convert.ToInt64(created["updatedAt"]) == 9000L, "updatedAt must be nowMs");
                AssertTrue(!Convert.ToBoolean(created["syncedToPhone"]), "created syncedToPhone must be false");
                AssertTrue(Convert.ToBoolean(created["useCustomSettings"]), "explicit shipping/expense must set useCustomSettings");
                AssertEquals("yahoo_furima", (string)created["listedStores"], "created listedStores mismatch");
                AssertEquals("z727865006", (string)created["externalOrderId"], "created externalOrderId mismatch");
                // profit = 1200 - 0 (実績無料) - 210 - 55 = 935
                AssertTrue(Convert.ToInt32(created["profit"]) == 935, "created profit must reflect actualFeeCost=0, got " + created["profit"]);

                // 全項目任意: 空エントリでもエラーにせず、既定値で SOLD 作成 (createdAt=now)
                var empty = FurimaServerNative.BuildReconcileCreatedItem(new JObject(), 457, "uuid-457", 9500L, "yahoo_furima", 5, 210, 55);
                AssertTrue(empty != null, "empty create entry must not error");
                AssertEquals("SOLD", (string)empty["status"], "empty create must default to SOLD");
                AssertTrue(Convert.ToInt64(empty["createdAt"]) == 9500L, "createdAt must fall back to nowMs without soldAt");
                AssertEquals("yahoo_furima", (string)empty["soldStore"], "soldStore must fall back to storeId");
                AssertEquals("yahoo_furima", (string)empty["listedStores"], "listedStores must fall back to storeId");
                AssertTrue(empty["actualFeeCost"] == null, "actualFeeCost must stay null when unspecified");

                // 不正ステータスは null (呼び出し側でスキップ件数に数える)
                var bad = JObject.Parse("{\"title\":\"x\",\"status\":\"MERGED\"}");
                AssertTrue(FurimaServerNative.BuildReconcileCreatedItem(bad, 458, "uuid-458", 9600L, "yahoo_furima", 5, 210, 55) == null,
                    "invalid status create must be rejected");
            });
            RunTest("Store separation step1: stores migration, normalization, legacy derivation", () =>
            {
                // マイグレーション: 既定3ストア名整理 + 独自ストア保持 + yupaket_mini 除外
                var presets = new List<FeePresetConfig>
                {
                    new FeePresetConfig { id = "yahoo_furima", name = "Yahoo!フリマ (基本)", feeRatePercent = 5, shippingCost = 210, expenseCost = 55, isStore = true, storeId = "yahoo_furima", storeColor = "#EF4444", csvFormatHint = "yahoo_furima" },
                    new FeePresetConfig { id = "mercari", name = "メルカリ (ネコポス/ゆうパケット)", feeRatePercent = 10, shippingCost = 210, expenseCost = 55, isStore = true, storeId = "mercari", storeColor = "#DC2626", csvFormatHint = "" },
                    new FeePresetConfig { id = "rakuma", name = "楽天ラクマ (かんたんラクマパック)", feeRatePercent = 10, shippingCost = 180, expenseCost = 55, isStore = true, storeId = "rakuma", storeColor = "#2563EB", csvFormatHint = "" },
                    new FeePresetConfig { id = "yupaket_mini", name = "ゆうパケットポストmini", feeRatePercent = 5, shippingCost = 160, expenseCost = 20, isStore = false, storeId = "yahoo_furima", storeColor = "", csvFormatHint = "" },
                    new FeePresetConfig { id = "custom_shop", name = "自前ショップ (送料込み)", feeRatePercent = 0, shippingCost = 0, expenseCost = 0, isStore = true, storeId = "custom_shop", storeColor = "#123456", csvFormatHint = "custom" }
                };
                var migrated = DefaultSettingsConfig.MigrateStoresFromPresets(presets);
                AssertTrue(migrated.Count == 4, "migration must produce 4 stores, got " + migrated.Count);
                AssertEquals("Yahoo!フリマ", migrated[0].name, "yahoo store name must be purified");
                AssertEquals("メルカリ", migrated[1].name, "mercari store name must be purified");
                AssertEquals("楽天ラクマ", migrated[2].name, "rakuma store name must be purified");
                AssertEquals("自前ショップ (送料込み)", migrated[3].name, "custom store name must be kept");
                AssertEquals("#123456", migrated[3].storeColor, "custom store color must be kept");

                // stores 欠落 (null) 設定の正規化でマイグレーション復元される
                var settings = new DefaultSettingsConfig
                {
                    defaultFeeRatePercent = 5,
                    defaultShippingCost = 210,
                    defaultExpenseCost = 55,
                    activePresetId = "yahoo_furima",
                    presets = presets,
                    stores = null,
                    titleTemplates = new List<TextTemplateConfig>(),
                    descriptionTemplates = new List<TextTemplateConfig>(),
                    promptTemplates = new List<TextTemplateConfig>(),
                    settingsUpdatedAt = 0
                };
                DefaultSettingsConfig.NormalizeStoresAndPresets(settings);
                AssertTrue(settings.stores != null && settings.stores.Count == 4,
                    "stores must be restored by migration, got " + (settings.stores == null ? -1 : settings.stores.Count));
                AssertEquals("Yahoo!フリマ", settings.stores[0].name, "restored yahoo store name mismatch");

                // 0件保護: stores 空 + プリセット無しでも既定ストアへ戻る
                var emptySettings = new DefaultSettingsConfig
                {
                    presets = new List<FeePresetConfig>(),
                    stores = new List<SalesStoreConfig>(),
                    titleTemplates = new List<TextTemplateConfig>(),
                    descriptionTemplates = new List<TextTemplateConfig>(),
                    promptTemplates = new List<TextTemplateConfig>()
                };
                DefaultSettingsConfig.NormalizeStoresAndPresets(emptySettings);
                AssertTrue(emptySettings.stores != null && emptySettings.stores.Count == 3,
                    "empty stores must fall back to default stores");

                // legacy 導出: stores にあるプリセットは isStore=true、無いものは false へ戻る
                var deriveSettings = new DefaultSettingsConfig
                {
                    presets = new List<FeePresetConfig>
                    {
                        new FeePresetConfig { id = "mercari", name = "メルカリ便", feeRatePercent = 10, shippingCost = 210, expenseCost = 55, isStore = false, storeId = "", storeColor = "", csvFormatHint = "" },
                        new FeePresetConfig { id = "rakuma", name = "楽天ラクマ便", feeRatePercent = 10, shippingCost = 180, expenseCost = 55, isStore = true, storeId = "rakuma", storeColor = "#2563EB", csvFormatHint = "" },
                        new FeePresetConfig { id = "yupaket_mini", name = "ゆうパケットポストmini", feeRatePercent = 5, shippingCost = 160, expenseCost = 20, isStore = false, storeId = "mercari", storeColor = "", csvFormatHint = "" }
                    },
                    stores = new List<SalesStoreConfig>
                    {
                        new SalesStoreConfig { id = "mercari", name = "メルカリ", storeColor = "#DC2626", csvFormatHint = "" }
                    },
                    titleTemplates = new List<TextTemplateConfig>(),
                    descriptionTemplates = new List<TextTemplateConfig>(),
                    promptTemplates = new List<TextTemplateConfig>()
                };
                DefaultSettingsConfig.NormalizeStoresAndPresets(deriveSettings);
                var mercariPreset = deriveSettings.presets.Find(x => x.id == "mercari");
                AssertTrue(mercariPreset != null && mercariPreset.isStore, "mercari preset must derive isStore=true");
                AssertEquals("#DC2626", mercariPreset.storeColor, "mercari preset color must derive from store");
                // stores が存在する場合は stores を正とし、isStore プリセットが
                // 残っていても削除済みストアを復活させない (マイグレーション復元は
                // stores 欠落 / 空のときのみ)
                var rakumaStore = deriveSettings.stores.Find(x => x.id == "rakuma");
                AssertTrue(rakumaStore == null, "deleted rakuma store must not be resurrected");
                AssertTrue(deriveSettings.stores.Count == 1, "stores must stay authoritative, got " + deriveSettings.stores.Count);
                var rakumaPreset = deriveSettings.presets.Find(x => x.id == "rakuma");
                AssertTrue(rakumaPreset != null && !rakumaPreset.isStore, "rakuma preset must derive isStore=false");
                AssertEquals("", rakumaPreset.storeId, "rakuma preset storeId must be cleared");
                AssertEquals("", rakumaPreset.storeColor, "rakuma preset color must be cleared");
                var yupaketPreset = deriveSettings.presets.Find(x => x.id == "yupaket_mini");
                AssertTrue(yupaketPreset != null && !yupaketPreset.isStore, "yupaket_mini must stay shipping preset");
                AssertEquals("mercari", yupaketPreset.storeId, "yupaket_mini parent store must be kept");
            });

            RunTest("Store separation step1: stores persist across SaveDefaultSettings and store.json reload", () =>
            {
                string baseDir = Path.Combine(tempRoot, "sync_stores_separation");
                Directory.CreateDirectory(baseDir);
                string token = "toktest401";
                SyncStore.Initialize(baseDir, ref token);

                var settings = SyncStore.GetDefaultSettings();
                AssertTrue(settings.stores != null && settings.stores.Count == 3,
                    "default settings must contain 3 stores");
                AssertEquals("Yahoo!フリマ", settings.stores[0].name, "default yahoo store name mismatch");

                settings.stores = new List<SalesStoreConfig>
                {
                    new SalesStoreConfig { id = "yahoo_furima", name = "Yahoo!フリマ", storeColor = "#EF4444", csvFormatHint = "yahoo_furima" },
                    new SalesStoreConfig { id = "custom_shop", name = "自前ショップ", storeColor = "#123456", csvFormatHint = "custom" }
                };
                SyncStore.SaveDefaultSettings(settings);

                var loaded = SyncStore.GetDefaultSettings();
                // stores が存在する場合は削除済みストア (mercari / rakuma) を復活させない
                AssertTrue(loaded.stores != null && loaded.stores.Count == 2, "stores lost or resurrected after save");
                var custom = loaded.stores.Find(x => x.id == "custom_shop");
                AssertTrue(custom != null, "custom store missing after save");
                AssertEquals("自前ショップ", custom.name, "custom store name mismatch after save");
                AssertEquals("#123456", custom.storeColor, "custom store color mismatch after save");

                string token2 = "";
                SyncStore.Initialize(baseDir, ref token2);
                var reloaded = SyncStore.GetDefaultSettings();
                var custom2 = reloaded.stores == null ? null : reloaded.stores.Find(x => x.id == "custom_shop");
                AssertTrue(custom2 != null, "custom store missing after store.json reload");
                AssertEquals("自前ショップ", custom2.name, "custom store name lost on reload");
                AssertEquals("custom", custom2.csvFormatHint, "custom store hint lost on reload");
            });

            RunTest("NotifyQueue: dedup, ack cursor, epoch mismatch", () =>
            {
                var state = NotifyQueue.CreateEmpty();
                long now = 1766130000000L;
                var ev1 = new NotifyEvent { site = "yahoo-furima", page = "notification", kind = "consult", dedupKey = "abc123", ts = now, title = "商品A" };
                long id1 = NotifyQueue.AddEvent(state, ev1, now);
                AssertTrue(id1 == 1, "first id should be 1");
                var dup = new NotifyEvent { site = "yahoo-furima", page = "notification", kind = "consult", dedupKey = "abc123", ts = now + 3600000L, title = "商品A" };
                AssertTrue(NotifyQueue.AddEvent(state, dup, now + 3600000L) == 0, "duplicate dedupKey must be rejected");
                var ev2 = new NotifyEvent { site = "yahoo-furima", page = "todo", kind = "purchase", dedupKey = "def456", ts = now, title = "" };
                AssertTrue(NotifyQueue.AddEvent(state, ev2, now) == 2, "second id should be 2");
                AssertTrue(NotifyQueue.GetUnacked(state, 0).Count == 2, "unacked should be 2 before ack");
                AssertTrue(!NotifyQueue.Ack(state, "wrong-epoch", 2), "epoch mismatch must fail");
                AssertTrue(NotifyQueue.Ack(state, state.epoch, 1), "ack 1 should succeed");
                AssertTrue(NotifyQueue.GetUnacked(state, 0).Count == 1, "unacked should be 1 after ack 1");
                AssertTrue(NotifyQueue.Ack(state, state.epoch, 0), "ack backwards should be no-op success");
                AssertTrue(state.ackCursor == 1, "cursor must not go backwards");
                AssertTrue(NotifyQueue.Ack(state, state.epoch, 9999), "ack beyond max should clamp");
                AssertTrue(state.ackCursor == 2, "cursor should clamp to max id");
            });

            RunTest("NotifyQueue: sanitize title and validation", () =>
            {
                AssertEquals("a b c", NotifyQueue.SanitizeTitle("  a\r\n b\t\tc  "), "control chars and spaces must collapse");
                string longTitle = new string('あ', 300);
                AssertTrue(NotifyQueue.SanitizeTitle(longTitle).Length == 200, "title must cap at 200");
                AssertTrue(NotifyQueue.IsValidSite("yahoo-furima"), "site yahoo-furima valid");
                AssertTrue(!NotifyQueue.IsValidSite("Yahoo!"), "site with symbols invalid");
                AssertTrue(!NotifyQueue.IsValidSite(""), "empty site invalid");
                AssertTrue(NotifyQueue.IsAllowedKind("purchase"), "kind purchase allowed");
                AssertTrue(!NotifyQueue.IsAllowedKind("like"), "kind like not allowed");
                AssertTrue(NotifyQueue.IsAllowedPage("todo"), "page todo allowed");
                AssertTrue(!NotifyQueue.IsAllowedPage("liked"), "page liked not allowed");
                AssertTrue(NotifyQueue.IsValidDedupKey("aB09-_"), "dedupKey charset valid");
                AssertTrue(!NotifyQueue.IsValidDedupKey("a b"), "dedupKey with space invalid");
            });

            RunTest("NotifyQueue: heartbeat per page and prune retention", () =>
            {
                var state = NotifyQueue.CreateEmpty();
                long now = 1766130000000L;
                NotifyQueue.UpdateHeartbeat(state, "yahoo-furima", "todo", now, 0, "ok");
                NotifyQueue.UpdateHeartbeat(state, "yahoo-furima", "notification", now, 3, "ok");
                AssertTrue(state.heartbeats.Count == 2, "heartbeats are per page");
                state.heartbeats[0].alertSent = true;
                NotifyQueue.UpdateHeartbeat(state, "yahoo-furima", "todo", now + 3600000L, 0, "ok");
                AssertTrue(!state.heartbeats[0].alertSent, "new heartbeat resets alertSent");
                AssertTrue(state.heartbeats[1].droppedCount == 3, "droppedCount kept");
                // M4: 受信時刻基準。時計が巻き戻っても lastSeenAt は受信時刻で更新され
                // alertSent が解除される (拡張 ts は渡さない設計)。
                state.heartbeats[0].alertSent = true;
                NotifyQueue.UpdateHeartbeat(state, "yahoo-furima", "todo", now - 7200000L, 0, "ok");
                AssertTrue(state.heartbeats[0].lastSeenAt == now - 7200000L,
                    "lastSeenAt must use server receive time");
                AssertTrue(!state.heartbeats[0].alertSent,
                    "heartbeat receipt must reset alertSent even after clock rollback");
                // M2: ACK (報告完了) で droppedCount がクリアされ、以後 0 のまま。
                AssertTrue(NotifyQueue.Ack(state, state.epoch, 0), "ack for droppedCount clear");
                AssertTrue(state.heartbeats[1].droppedCount == 0,
                    "droppedCount must clear on ack");
                NotifyQueue.UpdateHeartbeat(state, "yahoo-furima", "notification", now + 7200000L, 0, "ok");
                AssertTrue(state.heartbeats[1].droppedCount == 0,
                    "droppedCount must stay cleared after ack");

                var old = new NotifyEvent { site = "yahoo-furima", page = "todo", kind = "purchase", dedupKey = "old1", ts = now, title = "" };
                NotifyQueue.AddEvent(state, old, now - NotifyQueue.RetentionMs - 1000L);
                var fresh = new NotifyEvent { site = "yahoo-furima", page = "todo", kind = "purchase", dedupKey = "new1", ts = now, title = "" };
                NotifyQueue.AddEvent(state, fresh, now);
                AssertTrue(state.events.Count == 1 && state.events[0].dedupKey == "new1",
                    "events older than retention must be pruned");
            });

            RunTest("NotifyQueue: token compare", () =>
            {
                AssertTrue(FurimaServerNative.TokenEquals("Bearer abc", "Bearer abc"), "equal tokens match");
                AssertTrue(!FurimaServerNative.TokenEquals("Bearer abc", "Bearer abd"), "different tokens rejected");
                AssertTrue(!FurimaServerNative.TokenEquals("Bearer abc", "Bearer abcd"), "length mismatch rejected");
                AssertTrue(!FurimaServerNative.TokenEquals(null, "Bearer abc"), "null rejected");
            });

            RunTest("ExternalOrderIds: parse, serialize, normalize, merge, derive", () =>
            {
                AssertEquals("{}", FurimaServerNative.NormalizeExternalOrderIds(null), "null -> empty json");
                AssertEquals("{}", FurimaServerNative.NormalizeExternalOrderIds(""), "empty -> empty json");
                AssertEquals("{}", FurimaServerNative.NormalizeExternalOrderIds("not-json"), "invalid json -> empty json");
                AssertEquals(
                    "{\"mercari\":\"m1\",\"yahoo_furima\":\"z1\"}",
                    FurimaServerNative.NormalizeExternalOrderIds(" { \"yahoo_furima\": \" z1 \", \"mercari\": \"m1\", \"empty\": \"  \", \"nil\": null } "),
                    "sorted normalized map"
                );
                AssertEquals(
                    "{\"mercari\":\"m1\",\"yahoo_furima\":\"z2\"}",
                    FurimaServerNative.MergeExternalOrderIds("{\"mercari\":\"m1\",\"yahoo_furima\":\"z1\"}", "{\"yahoo_furima\":\"z2\"}"),
                    "merge keeps other store IDs"
                );
                AssertEquals(
                    "{\"mercari\":\"m1\"}",
                    FurimaServerNative.SetStoreExternalOrderId("{\"mercari\":\"m1\",\"yahoo_furima\":\"z1\"}", "yahoo_furima", "  "),
                    "blank order id removes only target store"
                );
                AssertEquals("m1", FurimaServerNative.DerivePrimaryExternalOrderId("{\"mercari\":\"m1\",\"yahoo_furima\":\"z1\"}", "mercari"), "soldStore priority");
                AssertEquals("z1", FurimaServerNative.DerivePrimaryExternalOrderId("{\"mercari\":\"m1\",\"yahoo_furima\":\"z1\"}", ""), "yahoo_furima fallback");
                AssertEquals("r1", FurimaServerNative.DerivePrimaryExternalOrderId("{\"rakuma\":\"r1\"}", ""), "sorted first fallback");
                AssertEquals("", FurimaServerNative.DerivePrimaryExternalOrderId("{}", "mercari"), "empty map -> empty string");
            });

            RunTest("ExternalOrderIds: ApplyReconcileUpdate keeps IDs on non-sold and merges per store", () =>
            {
                var item = new Dictionary<string, object>
                {
                    { "id", 10 },
                    { "title", "テスト商品" },
                    { "description", "" },
                    { "status", "SOLD" },
                    { "price", 1200 },
                    { "soldPrice", 1200 },
                    { "shippingCost", 210 },
                    { "feeRatePercent", 5 },
                    { "expenseCost", 55 },
                    { "useCustomSettings", false },
                    { "listedStores", "mercari,yahoo_furima" },
                    { "soldStore", "yahoo_furima" },
                    { "costPrice", 100 },
                    { "actualFeeCost", 60 },
                    { "externalOrderIds", "{\"mercari\":\"m-keep\"}" },
                    { "externalOrderId", "m-keep" },
                    { "soldAt", 1766130000000L }
                };
                var patch = JObject.Parse("{\"status\":\"SOLD\",\"soldStore\":\"yahoo_furima\",\"externalOrderIds\":\"{\\\"yahoo_furima\\\":\\\"z-new\\\"}\"}");
                AssertTrue(FurimaServerNative.ApplyReconcileUpdateToItem(item, patch, "yahoo_furima", 1766130001000L, 5, 55), "reconcile update succeeded");
                AssertEquals("{\"mercari\":\"m-keep\",\"yahoo_furima\":\"z-new\"}", item["externalOrderIds"].ToString(), "other store ID preserved");
                AssertEquals("z-new", item["externalOrderId"].ToString(), "derived primary follows soldStore");

                var revert = JObject.Parse("{\"status\":\"LISTED\"}");
                AssertTrue(FurimaServerNative.ApplyReconcileUpdateToItem(item, revert, "yahoo_furima", 1766130002000L, 5, 55), "revert to LISTED succeeded");
                AssertEquals("{\"mercari\":\"m-keep\",\"yahoo_furima\":\"z-new\"}", item["externalOrderIds"].ToString(), "IDs retained when returning to LISTED");
                AssertEquals("z-new", item["externalOrderId"].ToString(), "derived primary falls back to yahoo_furima");
                AssertEquals("", item["soldStore"].ToString(), "soldStore cleared when returning to LISTED");
            });

            RunTest("ExternalOrderIds: BuildReconcileCreatedItem normalizes and derives", () =>
            {
                var entry = JObject.Parse("{\"title\":\"新規\",\"status\":\"LISTED\",\"price\":1000,\"externalOrderIds\":\"{\\\"mercari\\\":\\\"m-1\\\"}\"}");
                var created = FurimaServerNative.BuildReconcileCreatedItem(entry, 99, "uuid-99", 1766130003000L, "yahoo_furima", 5, 210, 55);
                AssertTrue(created != null, "created item not null");
                AssertEquals("{\"mercari\":\"m-1\"}", created["externalOrderIds"].ToString(), "externalOrderIds kept on LISTED create");
                AssertEquals("m-1", created["externalOrderId"].ToString(), "derived primary uses sorted first");
            });

        }
        finally
        {
            try { Directory.Delete(tempRoot, true); } catch { }
        }

        Console.WriteLine(string.Format("C# Tests: {0} passed, {1} failed", passed, failed));
        return failed == 0 ? 0 : 1;
    }
}
