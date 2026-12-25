# 開発進捗・引き継ぎログ (Progress & Handover Log)

**現在バージョン: `v1.7 (Build 13)` (`versionName = "1.7"`, `versionCode = 1713`)**（2026-12-25 時点）

本ドキュメントは、第2世代アーキテクチャ（母艦PCマスターサーバー型 ＆ MD5ハッシュ差分同期構成）の現行構成、実装・レビュー規則、および主要マイルストーンを管理するための引き継ぎ台帳です。過去のフェーズ別詳細ログ・計画書・レビュー台帳は [`docs/archive/`](docs/archive/) に整理・保管しています。

---

## 1. 現行アーキテクチャ構成（Phase D リファクタリング後）

| 領域 | 構成・主要ファイル |
| --- | --- |
| **Android アプリ (`app/`)** | Kotlin / Jetpack Compose / Material 3 / Room / Navigation Compose / CameraX (`targetSdk = 35`, `compileSdk = 36`, `minSdk = 24`) |
| ├ データ・同期層 | `FleaMarketRepository.kt`, `SyncTombstoneStore.kt`, `TrashAndMergeRepository.kt`, `PhotoStorageManager.kt`, `DefaultSettingsManager.kt`, `CsvExporter.kt`, `data/local/` |
| ├ 通信・サービス層 | `PcServerClient.kt`（窓口）, `PcServerTransport.kt`, `PcClaudeApiClient.kt`, `PcDeltaSyncUploader.kt`, `ServerItemMergeEngine.kt`, `PcSyncForegroundService.kt`, `SyncCoordinator.kt`, `ClaudeLabelDerivation.kt` |
| ├ 緊急ローカル Web サーバー | `LocalWebServer.kt`（Ktor CIO・12桁認証コード必須・同一オリジン CORS）, `WebDashboardHtml.kt` |
| └ ViewModel・UI 層 | `FleaMarketViewModel.kt`, `ItemFilterSorter.kt`, `MaintenanceExportHelper.kt`, `ClaudeWorkflowController.kt`, `PcSyncController.kt`, `ui/screens/*`, `ui/components/*` |
| **PC 母艦サーバー (`tools/`)** | C# 5 (.NET Framework 4.x `csc.exe` ビルド、9分割 `partial class`) |
| ├ サーバー本体 | `FurimaServerNative.Core.cs`, `.Auth.cs`, `.Persistence.cs`, `.Sync.cs`, `.Items.cs`, `.Photos.cs`, `.MuseRef.cs`, `.Claude.cs`, `.ClaudeDelivery.cs` |
| ├ ストア・UI・補助ツール | `SyncStore.cs`, `ClaudeJobStore.cs`, `TunnelQrForm.cs`（WinForms＋トレイ＋再起動）, `DashboardHtml.cs`（埋め込みリソース `tools/web/dashboard.html`, `tools/web/editor.html`）, `FurimaSyncNative.cs` |
| **自動テスト ＆ CI** | `.github/workflows/build-check.yml`: Windows C# ビルド＆`tools/tests/FurimaServerTests.cs` (`furima-server-tests.exe`), `node --test tools/tests/*.mjs`, Android `assembleDebug` ＆ `testDebugUnitTest`（Robolectric 含む） |

---

## 2. 開発・実装・レビュー基本原則（継承ルール）

1. **小規模逐次実装 ＆ 最小限の変更**:
   - 機能追加や構造変更は計画書を策定したうえで、影響範囲の小さいフェーズ／バッチ単位で進める。関係のない既存コードや安定した画面レイアウト・配色は勝手に変更しない。
2. **仕様・レビュー・進捗の連動規則**:
   - 着工前に計画書とレビュー指摘の合意を確認し、仕様変更やレビュー是正が発生した場合は該当計画書（および必要に応じ本ファイル）も同時に更新する。
   - 過去の完了済み詳細ログ・旧計画書は `docs/archive/` を参照し、`PROGRESS.md` には現行運用・規則・主要マイルストーンの要点のみを簡潔に保つ。
3. **C# 5 互換厳守（PC サーバー側）**:
   - `tools/*.cs` は Windows CI（`.NET Framework v4.0.30319 csc.exe`）でコンパイルするため、C# 6 以降の構文（`?.`、`$""` 文字列補間、`=>` 式メンバー、`out var`、`nameof` 等）を使用しない。
4. **検証・ビルド最適化**:
   - 純粋な Web UI（`tools/web/dashboard.html`）調整や軽微な文言修正時は `node --test tools/tests/*.mjs` と構文検証を優先し、不要な全量ビルドで作業コストを増やさない。
   - ロジック変更・リリース時は CI（`build-check.yml`）で C# 実ビルド／単体テスト、JS テスト、Android ビルド＆単体テストの全通過を確認する。
5. **厳格なバージョン表記・同時統一更新規則**:
   - 新機能マイルストーンで `v1.x` を更新し、バグ修正・小規模改善ごとに `Build N` を加算する。Android `versionCode` は `major * 1000 + minor * 100 + build`（例: `v1.6 (Build 2)` → `1602`）で単調増加を維持する。
   - バージョン更新時は次の **4 箇所を必ず同時に統一** する:
     1. `app/build.gradle.kts`（`versionName` / `versionCode`）
     2. `tools/web/dashboard.html`（管理画面ヘッダ／バージョン表示）
     3. `app/src/main/java/com/example/myapplication/data/server/WebDashboardHtml.kt`（緊急 Web 管理画面）
     4. `tools/tests/photo-sync-integrity-build17.test.mjs`（バージョン一致検証テスト）
6. **実機直接インストール設定の維持**:
   - `gradle.properties` の `android.injected.testOnly=false` および安定版 `targetSdk`・署名設定を維持する（生成済み `.apk` / `.exe` / `store.json` 等は `.gitignore` 対象とし Git 追跡しない）。
7. **Git コミット ＆ GitHub 同期**:
   - 各フェーズ／修正の完了ごとに変更ファイルのみを選択的にステージして `commit` し、`main` ブランチへ同期する。`.idea/` 等の個人環境差分やビルド成果物の混入を避ける。

---

## 3. 主要マイルストーン履歴（整理版）

### `v1.7 (Build 13)` — 2026-12-25（最新）
- 対象: `PLAN_SELECT_ALL_STORE_IDS_CSV_SYNC.md` (rev 2) に基づく 3 機能を PC / Android 両方へ実装。
- **商品リスト全選択**: PC ダッシュボードに表示中のみ全選択/全解除ボタンを追加し、検索語・検索範囲・ストア・ステータス絞り込み変更時に選択をクリアする統一挙動へ変更。Android `ItemListScreen.kt` 選択モード上部バーに「全選択／全解除」を追加。両プラットフォームの一括編集モーダルに出品ストア置き換え方式の注意文を明記。
- **ストア別商品ID**: `externalOrderIds`（正規ソート JSON オブジェクト文字列、既定 `"{}"`）を正本として Room v7→v8 Migration（`MIGRATION_7_8`）および PC `items_data.json` 起動時ロードで既存 `externalOrderId` を `yahoo_furima` へ冪等移行。旧 `externalOrderId` は単方向派生値（`soldStore` → `yahoo_furima` → 先頭）として維持し、通常 CSV（18列）・確定申告 CSV（17列）契約を維持。非売却へ戻しても ID を保持（複製・まとめ親は空クリア）。全ステータス編集・ストア数連動入力・非選択時保持・売却時候補選択＋直接入力・検索範囲 `ALL` 全値対象化を実装。
- **CSV正本同期**: 42文字切り詰め判定（生文字列のコードポイント数 → 比較時のみ空白除去）を固定し、`isCsvRowSyncedWithItem` にタイトル判定を統合、`onCsvReconcileStoreChange` でストア切替時の再マッチングを追加。従来の「タイトルもCSV表記に揃える」一括チェックボックスは廃止し、42文字以下不一致=自動上書き / 42文字超不一致=警告＋行別チェック（初期OFF）へ一本化。
- バージョン表記 4 か所を `v1.7 (Build 13)` / `versionCode = 1713` へ統一。

### `v1.7 (Build 12)` — 2026-12-18

ストア分離・絞り込み検索強化・設定プルダウン化（計画書 `PLAN_STORE_SEPARATION_FILTER_DROPDOWNS.md`）のステップ2（PC UI）とステップ3（Android UI）を一括実装。これで同計画のステップ1〜3が揃う。

- ヘッダー絞り込み（PC / Android 共通）: ストア複数選択チェックボックス付きドロップダウン（「すべて（制限なし）」=空集合、全解除で全ストアへ自動復帰、削除済みストアID・「未設定」も選択可能、閉じた表示は要約ラベル）、ステータス単一選択、検索対象（全体 / タイトル / 本文）へ刷新。判定は状態連動（下書き・出品中は `listedStores` 基準、発送準備中・売却済は `soldStore` 基準、複数選択は OR）。PC は右パネルの単一ストア絞り込みをヘッダーへ一本化（旧要素はテスト契約のため非表示で保持）
- 売上集計の複数ストア合算: PC 売上パネル・月別/サイト別内訳・明細・確定申告 CSV「現在の絞り込み条件で出力」、Android 売上分析（サマリー・ストア別内訳・月別推移・CSV・売却日未設定警告）が選択ストア集合の合算に対応。内訳行タップで単体選択／再タップ解除のショートカット付き。検索対象も売上検索連動集計に反映
- 設定の全項目ドロップダウン化（PC / Android 共通）: ストア・発送プリセット・タイトル・商品説明・画像加工プロンプトの5カテゴリを「ドロップダウン選択＋選択中1件の編集カード＋新規追加」形式へ統一。ストア管理（追加・名前/色/CSV形式ヒント編集・削除、最後の1件は削除不可）を新設し、ストア削除時は親参照プリセットの legacy フィールドも掃除して保存・同期で復活しないよう整合。発送プリセット編集に親ストア選択を追加（Android の新規プリセット親ストア UI もここで揃えた）。プリセット側の「ストアとして使う」トグルは廃止し、ストアの増減はストア管理からのみ行う（`stores` を正とする）
- 編集チップの独立ストア化（Android）: 出品ストア・成約ストアの選択チップをプリセット依存から独立ストア一覧ベースへ切替。新規追加ストアが商品編集・一括編集・クイック操作で選べ、削除済みIDは「id（削除済み）」として識別可能に残る。表示名は純粋なストア名（例「Yahoo!フリマ」）になる
- テスト: JS 契約テスト追加（検索範囲・トグル/全解除復帰・削除済みID収集・削除時 legacy 掃除と同期復活防止・売上複数合算、node テスト 93/93 合格）、Android 単体テスト追加（`StoreSeparationStep3Test`: 一覧の状態連動・検索範囲、売上合算、削除済みID抽出、align/delete ヘルパー、ドロップダウン操作）。バージョン表記 4 か所を Build 12 / 1712 へ統一
- 整合修正（レビュー前）: PC でストアプリセット自体を削除すると対応ストアも消えていた従来挙動を Android に統一し、プリセット削除・isStore 解除ではストアが消えないよう変更（ストア削除はストア管理からのみ、最後の1件ガードはストア管理側に存続）。node テスト 94/94 合格
- レビュー: 高1・中2・低3を全件修正済み（PC: ストア保存・削除後にプリセットフォーム DOM を再同期し削除ストア復活・ストア色巻き戻りを防止、プリセット保存は非表示色欄 DOM を読まず既存色を保持、回帰テスト追加。Android: 一覧ヘッダードロップダウンの contentPadding を詰めて狭幅省略を緩和、自身の id が登録ストアと一致するプリセットの親ストア変更を PC と統一して不可化。軽微: Escape 閉じ時のフォーカス復帰、中間幅ヘッダー折り返し、売上内訳の空表示文言分離）
- Hydrogen 再レビュー（PC 側）: 前回指摘の修正を確認、新規[中]1件（プリセットドロップダウン切替時に選択カードが再描画されず「標準にする」「削除」が旧プリセットに作用する）を修正済み。切替ハンドラを選択状態更新＋`renderSettingsModalLists()` 再描画へ変更しストア側パターンに統一、回帰テスト追加
- Hydrogen 再レビュー（Android 側）: 前回指摘の修正を確認、新規[低]3件（実質4項目）を修正済み（`alignPresetsWithStores` のダングリング親ストア参照掃除＋テスト追加、売上画面の削除済みストア候補に `listedStores` 由来も含める、一覧ヘッダーの weight 配分調整で検索範囲ドロップダウンの省略緩和、ストア複数選択ドロップダウンの空IDガード）
- Hydrogen 再レビュー（Android 分割3）: 新規[中]1件を修正済み（`alignPresetsWithStores` で同名IDプリセットを `isStore=true` / `storeId=自身の id` に固定し、案A「親ストア変更不可」をデータ整合でも担保。他ストア配下化は正規化で戻し、色・CSVヒントはストア側へ導出。テストを新意味論へ更新し、他ストア配下の検証は同名でない通常プリセットで維持。なお PC 側 JS には `alignPresetsWithStores` 相当が無く `deriveLegacyPresetStoreFields` のみのため、同ケースのデータ整合は PC 側では未担保で意味論が揃っていない）
- CI 失敗修正: CI #147（Build 11）・#148（Build 12）で PC server ジョブの C# テスト1件（`custom_shop isStore lost after SaveDefaultSettings`）が失敗。原因は実バグではなくテスト前提が旧いケースで、テストが独自ストア `custom_shop` をプリセット側にだけ登録し `stores` に入れていなかったため、ステップ1の新意味論（`stores` が正、`stores` に無い isStore プリセットは復活させず legacy 導出で `isStore=false` に戻す）で落ちていた。テスト側で `custom_shop` を `stores` にも登録し、ストア自体の保存保持も検証するよう更新（保存→再読込でストア情報が保持される意図は維持）。Android ジョブは両 CI とも success
- **push 承認待ち（ユーザー承認後に 1 回だけ push）**

### `v1.7 (Build 11)` — 2026-12-18

ストア分離・絞り込み検索強化・設定プルダウン化（計画書 `PLAN_STORE_SEPARATION_FILTER_DROPDOWNS.md`）のステップ1（基盤・サーバー同期・マイグレーション）を実装。UI 刷新はステップ2（PC）・ステップ3（Android）で、既存 UI の見た目・操作は変更していない。

- 独立ストアモデル: 設定に `stores` 配列（`id` / `name` / `storeColor` / `csvFormatHint`、JSON キー `"stores"`）を新設し、発送プリセットは手数料率・送料・経費・親ストア参照（`storeId`）の純粋なプリセットへ分離。手数料率は従来どおりプリセット単体で保持（確定決定2）。PC サーバー側の型名は同期フォルダ設定 `StoreConfig` と衝突しない `SalesStoreConfig`
- マイグレーション: `stores` 欠落の旧 JSON（Android ローカル保存・PC `store.json`・同期受信）を検知したら、isStore プリセットの実効ストアIDをそのまま `stores[].id` へ継承して復元。初回移行時のみ既定3ストア名を純粋なサイト名（「Yahoo!フリマ」「メルカリ」「楽天ラクマ」）へ整理し、独自追加ストアは既存の名称・ID・色のまま移行。`listedStores` / `soldStore` は書き換えない
- 双方向同期互換: プリセットの legacy フィールド（`isStore` / `storeColor` / `csvFormatHint`）は読み書きとも維持し、`stores` を正として導出する互換層を追加。既存 UI のプリセット isStore 切替・削除・色変更は保存時に `stores` へ反映され、最後の1件のストアは正規化でも0件にならない（0件保護）。旧クライアント送信（`stores` 無し）はサーバー側でマイグレーション復元、旧サーバー応答（`stores` キー無し）は Android 側で復元
- 判定ヘルパー基盤: 状態連動ストア判定 `matchesStoreSetByStatus`（下書き・出品中は `listedStores` 基準、発送準備中・売却済は `soldStore` 基準、空集合＝全ストア、`__UNSET__` 判定）、売上判定 `matchesSalesTargetStores`、複数ストア選択の要約ラベル生成、検索対象 `searchScope`（ALL / TITLE / DESCRIPTION）の型定義を Android（Kotlin）と PC ダッシュボード（JS）の両方に用意（UI 組み込みはステップ2/3）
- テスト: Android 単体テスト（マイグレーション・0件保護・legacy 導出・プリセット操作反映・判定ヘルパー・DTO 互換）、JS 契約テスト（`tools/tests/store-separation.test.mjs`、CI の Node テスト一覧にも登録）、C# テスト（マイグレーション・正規化・永続化）を追加。バージョン表記 4 か所を Build 11 / 1711 へ統一
- レビュー: 高1・中2・低2（確定申告 CSV テストの純粋ストア名期待値更新、独自ストアのリネーム追随、マイグレーション復元を `stores` 欠落/空時のみに限定して削除済みストア復活を防止し新規追加はプリセット変化同期で明示追加、JS の空白のみ ID/名称正規化、CI への JS テスト登録）を全件修正済み
- main へ統合済み（再レビューで merge 可能判定）

### `v1.7 (Build 10)` — 2026-12-18

売上・複数ストア・CSV 対応（計画書 `PLAN_SALES_DASHBOARD_STORES_CSV.md`）の Phase 3（公式 CSV 突き合わせ、Step 3-1/3-2）を実装。これで同計画の Phase 1〜3 が揃う。

- 一括突合反映 API: PC サーバーに `POST /api/items/batch-reconcile`（`HandleBatchReconcileItems`）を追加。`updates`（既存商品へ売却日・売却価格・実績手数料・送料・成約ストア・外部商品IDを反映し、出品ストアへ成約ストアを追記、利益再計算、まとめ親は子表示名も連動）と `creates`（アプリ未登録の売却品を新規作成、`createdAt` は売却日を初期値）をロック内で原子的に適用し、revision 更新と保存は最後に 1 回だけ。不在・ゴミ箱・まとめ子・不正ステータスの件は全体を落とさずスキップ件数として返し、全フィールド完全任意（キー無し / null は変更なし。実績手数料の明示 null も既存実績値を消さない）
- CSV 突き合わせモーダル: PC ダッシュボードに Yahoo!フリマ公式 CSV（Shift-JIS / UTF-8 自動判別）の読み込み・突き合わせプレビュー・一括反映 UI を追加。外部商品IDの確定一致、タイトル＋決済金額の高精度候補、要確認の低精度候補、未登録（新規作成選択可）を区分表示し、受取連絡待ち行と同期済み行は既定で適用対象外
- 計画書訂正: 実 CSV ファイル検証結果を計画書 §5 に反映（10 列構成、タイトル切り詰め 42 文字、売上＝決済金額−販売手数料−送料の検算式、決済金額が売却価格の源泉・販売手数料「-」は 0 円、受取連絡待ち行の形式、末尾カンマは実ファイルに無し）
- テスト: C# テストに突合適用ロジック（売却反映・実績手数料 null 維持/0 保持/負値丸め・出品ストア追記・非売却系リセット・新規作成の既定値と利益計算）の検証を追加。バージョン表記 4 か所を Build 10 / 1710 へ統一
- レビュー: AIStudio 経由で実施（レビュー文書 `docs/REVIEW_PHASE3_YAHOO_CSV.md`）。高0・中2・低3（カスタム設定昇格時の既定値引き継ぎ、同期済み判定の実効送料・販売ストア確認、soldStore 上書き防止、対象なし選択時のチェック自動解除、初期ストアの csvFormatHint 判定）を全件修正済み
- push 済み（コミット `ff39fba`、CI #144 Success）

### `v1.7 (Build 9)` — 2026-12-18

売上・複数ストア・CSV 対応（計画書 `PLAN_SALES_DASHBOARD_STORES_CSV.md`）の Phase 2（集計ダッシュボード・確定申告 CSV バッチ、Step 2-1/2-2）を実装。公式 CSV 突き合わせ（Phase 3）は後続バッチ。

- 集計コントロール: PC ダッシュボードのサイドバーと Android 売上分析画面に、期間選択（今週/今月/先月/今年/去年/全期間/任意期間）・ストア絞り込み（未設定含む）・「発送準備中も売上に含める」トグル（既定 ON）・検索キーワード連動トグル（既定 ON、連動中バッジ表示。ステータスフィルタとは連動させない）を追加。検索対象に外部商品IDを追加
- 集計ロジック統一: 期間判定は売却日（soldAt）のみとし、売却日未設定の売却系商品は全期間でも集計に入れず「⚠ 売却日未設定: X件」警告として別枠表示（クリック/タップで対象商品を確認・編集可能）。利益は未クランプ raw 値（実績手数料優先、原価控除後の純利益はマイナスもそのまま）で集計し、カード表示の 0 クランプは維持
- 詳細集計: PC に月別・ストア別集計モーダル（月別サマリー表・ストア別表・月×ストア明細ドリルダウン）、Android 売上分析画面にストア別内訳カード・月別サマリーカードを追加。現在の絞り込み条件を反映
- カード表示: PC カードに出品ストア/成約ストアの色付きバッジと、他ストア出品が残っている売却系への「他ストア取下げ確認」チップ、カード一覧のストア絞り込みを追加
- 確定申告用売上 CSV: 既存 18 列管理 CSV とは別関数で両プラットフォームに実装（UTF-8 BOM + CRLF + RFC4180、17 列、売却日昇順・未設定は末尾、ゴミ箱とまとめ子は除外、摘要・要確認メモ自動出力）。出力範囲（現在の絞り込み条件／全期間）を選ぶダイアログ付き。全期間出力では売却日未設定もメモ付きで含める
- テスト: PC 契約テスト 5 件（集計ヘルパー・期間境界・確定申告 CSV 17 列等）、Android 単体テスト 12 件（確定申告 CSV・TimeRange・検索連動・ストア絞り込み）を追加。バージョン表記 4 か所を Build 9 / 1709 へ統一
- レビュー: AIStudio 経由で実施（レビュー文書 `docs/REVIEW_PHASE2_SALES_DASHBOARD.md`）。高0・中3・低4（PC 設定取得後の再描画漏れ、集計モーダル合計行の出品中件数不整合、今週の開始曜日ズレの月曜始まり統一、一覧上部バーの圧迫と赤字色、取下げ確認チップの誤表示、Android 去年（LAST_YEAR）追加と出品中件数定義の統一、売却日未設定行のタッチターゲット）を全件修正済み
- push 済み（コミット `88149c7`、CI #143 Success。初回は Robolectric 成果物取得失敗のため失敗ジョブ再実行で成功）

### `v1.7 (Build 8)` — 2026-12-18

売上・複数ストア・CSV 対応（計画書 `PLAN_SALES_DASHBOARD_STORES_CSV.md`）の Phase 1b（編集 UI・設定 UI バッチ、Step 1-5）を実装。集計/確定申告 CSV（Phase 2）・公式 CSV 突き合わせ（Phase 3）は後続バッチ。

- 設定 UI: PC ダッシュボードと Android のプリセット編集にストア属性（ストアバッジ、isStore 切替、色、親ストア指定）を追加。最後の1件のストアは外せないよう制御しヒント表示（保存時正規化の自動昇格と衝突しないため）
- 商品編集 UI: PC 編集/追加/一括編集モーダルと Android 編集画面に、出品ストア複数チップ・成約ストア単一チップ・売却日入力（PC は datetime-local、Android は Material3 DatePicker）・外部商品ID・実績手数料（空欄=料率自動）・仕入れ原価を追加。全項目完全任意
- プリセットチップ連動: ストア系プリセット適用で出品ストアへ自動追加し、実績手数料入力をクリア（注記9）
- 成約ストア選択: 出品ストア2件以上で成約ストア未設定のまま売却系へ変更する際、PC は選択を促す表示、Android クイックアクションは選択ダイアログを挟む（いずれも任意、未選択保存可）
- 詳細表示: Android 詳細画面に売却日・出品/成約ストア・外部ID・原価・実績手数料を表示
- バージョン表記 4 か所を Build 8 / 1708 へ統一
- レビュー: AIStudio 経由で実施（レビュー文書 `docs/REVIEW_PHASE1B_SALES_UI.md`）。高0・中3・低5（最後のストアプリセット削除ガード Android/PC、ストア OFF 時の storeId/storeColor 残留、未知ストアチップ二重表示、プリセット適用時の成約ストア補完、売却日入力の秒表示、非ストアの色保存、新規追加モーダルの初期出品ストア）を全件修正済み
- push 済み（コミット `0e3b7e4`、CI #142 Success）

### `v1.7 (Build 7)` — 2026-12-17

売上・複数ストア・CSV 対応（計画書 `PLAN_SALES_DASHBOARD_STORES_CSV.md`、ユーザー決定 2026-12-17）の Phase 1a（データ基盤バッチ）を実装。編集 UI（Step 1-5）・集計/確定申告 CSV（Phase 2）・公式 CSV 突き合わせ（Phase 3）は後続バッチ。

- データモデル: 商品に `listedStores`（出品中ストア・複数）/ `soldStore`（成約ストア・単一）/ `costPrice`（仕入れ原価）/ `actualFeeCost`（実績手数料、null=料率自動計算）/ `externalOrderId`（外部商品ID・文字列）の 5 フィールドを追加（Room v6→v7 マイグレーション、同期 DTO、PC itemsDb 共通）。全項目完全任意で、未入力でもエラーにしない
- ストア統合: 費用プリセットに `isStore` / `storeId` / `storeColor` / `csvFormatHint` を追加し、既存プリセット（Yahoo!フリマ/メルカリ/楽天ラクマ）をストアとして扱う。旧データ（Gson/store.json に新フィールドが無い）では正規化で自動補正し、ゆうパケットポストmini は配送専用プリセットとして Yahoo!フリマに紐付け
- 利益計算: `actualFeeCost` 優先の実効手数料と、クランプなしの粗利/純利益（原価控除後）/振込予定額の計算を集約。既存の一覧利益表示は従来通り 0 クランプ（実績手数料は反映）
- 同期競合: `soldAt` と新 5 フィールドは updatedAt が新しい側を正とする LWW に統一（旧クライアントでキーが無い場合は既存値維持、非売却系では実績手数料等をリセット）
- リポジトリ/API: 単体・一括編集で売却日/出品ストア/成約ストア/原価/実績手数料/外部ID を扱える基盤を追加（Android Repository・PC ハンドラ双方）。複製・まとめ出品の引き継ぎ/リセット規則（注記9）を両側で統一
- テスト: プリセット正規化の旧データ互換、利益計算、複製/まとめ引き継ぎ、同期競合解決、Room マイグレーション、PC 側プリセット保存・旧データ補正のテストを追加。バージョン表記 4 か所を Build 7 / 1707 へ統一
- レビュー: Gemini Hydrogen で Android編/PC編に分けて実施。Android編 第1回 高2・中1・低2（同期マージの非売却クリア漏れ、Moshi 明示 null 対策、テスト追加等）を全件検証のうえ修正し第2回で指摘なし。PC編 第1回 中1（PC側が新しい場合に古い非売却データで売却実績が消える経路→勝者側判定へ修正、Android側も同パターンで合わせて修正）・低1（C# ヘルパーテスト追加）を修正し第2回で指摘なし。Android側の勝者側判定修正も追加レビューで指摘なし
- push 済み（コミット `75f5b73`、CI #140 Success）

### `v1.7 (Build 6)` — 2026-12-10

別 PC からの画面アクセス許可（Tailscale 許可リスト）を実装（計画書 `PLAN_TAILSCALE_UI_ACCESS.md`、ユーザー決定 2026-12-10）。データの実体は従来通りサーバー 1 台のみで、PC 間同期ではない。

- 許可リスト: `StoreConfig.trustedUiIps`（`{ ip, label }` のリスト、サーバー専用領域でスマホ同期対象外）を新設。`SyncStore.GetTrustedUiIps`（防御的コピーを返却）と `SetTrustedUiIps`（保存失敗時はメモリ上のリストを元の状態へロールバック）を追加し、追加・削除は `TryAddTrustedUiIp` / `RemoveTrustedUiIp` が読取・検証・保存を一つのロックで原子的に実施（同時リクエストでのロストアップデート・上限超過を防止、不在 IP の削除は書き込みなし）
- 判定: `FurimaServerNative.IsTrustedUiIp`（RemoteEndPoint のみで判定、転送ヘッダ付きは不一致、IPv4-mapped IPv6 を正規化）を新設し、`AuthenticateRequest` の管理画面 `/`・エディタ `/editor`・`/api/editor/*` の分岐で「ループバックまたは許可リスト登録アドレス（いずれも転送ヘッダなし）」を通すよう拡張。トンネル経由は引き続き拒否し、それ以外の認証仕様は不変
- 設定 API: `GET/POST/DELETE /api/server/trusted-ui-ips` を新設。取得は通常認証の範囲、追加・削除はサーバー再起動と同じ PC ローカル限定チェックをハンドラ内で強制。検証は既存 `TryNormalizeTrustedIp` を流用し、重複登録と 17 件目を 400 で拒否（上限 16 件、端末名は任意・40 文字まで）。`/api/server/status` に `trustedUiIpCount` を追加
- ダッシュボード設定 UI: Muse 許可アドレス欄の直後に「別 PC からの画面アクセス許可」ブロックを追加（一覧表示は `createElement`＋`textContent`＋`dataset` で構築し、削除は委譲ハンドラ、アドレス＋端末名の追加フォーム、未登録時の状態表示）
- テスト: `FurimaServerTests.cs` に `IsTrustedUiIp` の単体テスト（完全一致・2 件目・ラベル無関係・mapped 一致・転送拒否・別 IP 拒否・空リスト・null）と、永続化・再読込・防御的コピー・`SaveDefaultSettings` 後の保持・重複/16 件上限/40 文字境界・不在 IP 削除の書き込みスキップ・保存失敗ロールバック（登録済み 1 件が保持されることまで確認）のテストを追加。node テスト 51/51 合格。バージョン表記 4 か所を Build 6 / 1706 へ統一
- レビュー: Gemini Hydrogen 第 1 回で中 2 件（保存失敗時の不整合、追加・削除の競合）・低 3 件を指摘され、全件をコードで検証のうえ修正（属性エスケープの件は両クォート処理済みを確認し DOM 構築へ変更して解消）。第 2 回で第 1 回指摘の是正完了と高・中の不存在を確認、低 1 件（ロールバックテストの補強）を追加対応済み
- push 済み（コミット `286005e`、CI #135 Success）

### `v1.7 (Build 5)` — 2026-12-07
PC母艦サーバーから別タブ配信される専用ブレスレット画像エディタ (`/editor`) を新設。
- サーバー基盤と安全隔離: `FurimaServerNative.Editor.cs` と埋め込みリソース `FurimaEditor.html` (`tools/web/editor.html`) を追加。`/editor` および `/api/editor/*` は PC ローカル直接アクセス（ループバックかつ非転送）限定とし、作業領域 `syncDir/_editor_workspace/`（設計図 JSON・マスク PNG・基準背景 `bg_refs`・共通ロゴ `stamps`）を `IsIgnoredAutoImportPath` で自動取込対象から完全除外
- 光学白バック均一化＆切り抜きパイプライン: 基準空背景または自動外周推定による除算フラット補正（水晶等の半透明エッジと接地影を損なわず撮影者影・照明ムラを除去）、白点クリップ、多角形外周白消し、色差フラッド透過、境界デフリンジ、擬似接地影、復元/透過/白ブラシをブラウザ内 Canvas `ImageData` で実装（編集中は軽量プレビュー、書き出し時に原本フル解像度で再合成）
- 石名図解・定型テンプレ・ミューズ連携: 商品説明文からの石名自動ピックアップ＋定番辞書パレット、引き出し線＋白フチ日本語ラベル、3テンプレート（ブレスレット図解 / 2×3チャーム一覧 / 付属品・案内シート）、共通ロゴ配置、ミューズ送信＆完了結果 `resultMd5` のキャンバス直接読込を実装。管理画面ヘッダ・写真カード・ライトボックスにも別タブ起動導線を追加
- ビルド・テスト整備: `build-exe.bat`・`.github/workflows/build-check.yml` へ新 `.cs` / `FurimaEditor.html` リソースと `tools/tests/editor-workspace.test.mjs` を組み込み、`FurimaServerTests.cs` に除外パス・鍵検証・CRUD テストを追加（4箇所のバージョン表記を `v1.7 (Build 5)` / `1705` に統一）

### `v1.7 (Build 4)` — 2026-12-04

番号の付け方を「番号だけ」モードへ統一し、写真ごとの番号指定を追加（ユーザー指示 2026-12-04）。

- 背景: AI 加工と番号をセットで頼むと、エラーにはならないが使えない写真が混ざり実運用が滞った。番号は専用モードで後から振る形に統一する
- ワーカー後付け番号の廃止: AI 加工の結果写真へワーカーが番号を打つ運用を取りやめ。送信 UI の「番号を振る」チェックを Android (ClaudeSendDialog) と PC ダッシュボードの両方から撤去し、コールバック引数・呼び出し側・A4DialogUiTest を追随。ジョブの `stampNumber` フィールドと API/DTO の受け口は旧データ互換のため残置（無効）
- 写真ごとの番号指定: `ClaudeJobPhoto.number`（0 = 未指定）を新設。作成ハンドラが `photos[].number`（1..999 の整数のみ採用）を読み、番号だけモードの実効番号は「指定があればその番号、無ければ選択順の位置」。ダッシュボードは番号だけモード時に写真ごとの番号入力欄（既定は選択順）を表示し、確認画面にも割り当て番号を出す
- 是正: Build 3 のダッシュボード送信処理で `listText` を宣言前に参照していた不具合（番号だけ送信が実行時エラーになる）を修正。宣言を分岐の前へ移動し、node テストに宣言位置の固定を追加
- node テスト 25/25 合格（新規テスト「番号の統一 (Build 4)」含む）。バージョン表記 4 か所を Build 4 / 1704 へ統一
- Gemini (Hydrogen) レビュー: 高・中なし、低 2 件（番号入力欄の値・md5 のエスケープ統一、範囲外・小数入力を表示と実効値が食い違う前に onchange で正規化）はいずれもコードで確認のうえ是正済み

### `v1.7 (Build 3)` — 2026-12-04

新機能「番号だけ」モード（Muse送りの stampOnly）を追加した。計画書: `PLAN_STAMP_ONLY.md`

- AI 加工をせず、元写真に位置番号（§46 の番号スタンプ仕様）だけを振った結果写真を返す。サーバー側だけの変更（PC サーバー C# ＋ PC ダッシュボード）。Android アプリは変更なし
- 写真ビューアの送信行に加工方法セレクトを追加（「AIで加工する」/「番号だけ」）。「番号だけ」選択時はテンプレート・送り先・参考画像・番号チェックを無効化し、送信ボタンは写真選択のみで有効になる
- サーバー: `ClaudeJob.stampOnly` を追加。作成時に `stampOnly: true` を受けるとテンプレート/プロンプトを不要とし、参考画像は 400 で拒否。作成直後に `ProcessStampOnlyJob` が同期で処理し、完了状態（done / done_with_errors）で応答する。承認・巡回・トークンの仕組みは通らない
- 番号描画は `stamp_number.py` の C# 移植（白い円＋濃グレーの縁、半径＝幅の 5.5%、JPEG 品質 92）。元写真は `TryBuildClaudeDeliveryCopy` で配達用コピー化（EXIF 正立化＋長辺 2048px キャップ）してから描画する。結果ファイルは `<base>_ai.jpg`（連番規則は結果投稿ハンドラと同一）で商品フォルダへ保存し、商品の写真として登録する
- ジョブ一覧に「番号だけ」バッジを追加。公開 JSON に `stampOnly` を含める
- node テスト 24/24 合格（新規テスト「番号だけモード」含む）。バージョン表記 4 か所を Build 3 / 1703 へ統一
- **push 承認待ち**

### `v1.7 (Build 2)` — 2026-12-03

新機能「もう一度出品する」（商品複製）を追加した。計画書: `PLAN_ITEM_DUPLICATE_RELIST.md`

- 既存商品を丸ごと複製し、ステータス「下書き済み」(DRAFT_DONE) の新規商品を作成する。元商品（売却データ含む）には一切触れない
- 引き継ぎ: タイトル・説明・価格・送料/手数料/経費（個別設定フラグ含む）・写真（全件、並び順、MD5）。リセット: 売却価格・売却日時・共有済みフラグ・まとめ関連・同期 UUID（新規発行）
- 入り口は 3 か所: Android 商品詳細画面のボタン、Android クイックアクション、PC ダッシュボードの商品カード「複製」ボタン。複製後は新しい商品の編集画面（PC は編集モーダル）を開く
- まとめ商品・まとめの子・ゴミ箱内は複製不可（Android は入り口を非表示、PC サーバーは 400 で拒否）
- Android: `FleaMarketRepository.duplicateItemForRelist`（写真レコードを新規複製し実ファイルは共有、同期状態は PENDING にリセット）＋ ViewModel 橋渡し＋単体テスト `DuplicateRelistTest` を追加
- PC: `POST /api/items/{id}/duplicate`（`HandleDuplicateItem`）を追加。写真は MD5 参照を引き継ぎ、新商品フォルダと説明文 txt を作成、`syncedToPhone = false` でスマホへ同期
- バージョン表記 4 か所を Build 2 / 1702 へ統一
- **push 済み（2026-12-03、陛下の承認により実施。本コミット）**

### `v1.7 (Build 1)` — 2026-12-03

UI 改善バッチの締めとして、バージョンを v1.7 へ上げた（Build は 1 から再開、versionCode = 1701）。内容は 1 件のみ:

- 最終再レビューの承認時に残った任意対応の低 1 件に対応: 一覧ヘッダーの集計 Row 内側の「売上」テキストへ `Modifier.weight(1f, fill = false)` を付け、極端な狭幅＋文字拡大時でも後続の「 | 利益: 」と利益額が押し潰されないようにした
- バージョン表記 4 か所（build.gradle.kts の versionName / versionCode、ダッシュボード、埋め込みバッジ、整合性テストの期待値）を `v1.7 (Build 1)` / 1701 へ統一
- **push 済み（2026-12-03、陛下の指示により実施。本コミット）**

### `v1.6 (Build 36)` — 2026-12-03

Build 35 の CI（build-check #114）が Android コンパイルで失敗したため、その修正のみのバッチ。原因は Build 35 で詳細画面の TopAppBar タイトルへ `TextOverflow.Ellipsis` を使った際、`ItemDetailScreen.kt` に `androidx.compose.ui.text.style.TextOverflow` の import が無かったこと（CI ログで確認したコンパイルエラーはこの 1 件のみ）:

- `ItemDetailScreen.kt` へ `TextOverflow` の import を 1 行追加（変更はこれだけ）
- バージョン表記 4 か所を Build 36 / 1636 へ統一
- **push 済み（2026-12-03、陛下の承認により実施。本コミット）**

### `v1.6 (Build 35)` — 2026-12-03

Build 34 のレビュー（レビュー担当エージェント、引き継ぎ書 §1.7）で挙がった残存・新規指摘（高 0・中 2・低 4）への是正バッチ。対象は Android 13 ファイルとバージョン表記:

- **中 1（新規回帰）**: Build 34 で Checkbox / RadioButton を表示専用（ハンドラ null）にした 4 つの選択行で、Material 3 内部の 48dp 領域付与が外れてタップ領域が 48dp 未満に縮小していた。親 Row へ `.minimumInteractiveComponentSize()` を付与（写真プレビューの選択行、送信ダイアログの送り先・番号・参考画像の 3 行）
- **中 2（既存未完）**: 詳細画面の売上・利益サマリーカードで style 未指定だった 8 テキスト（ラベル 4・金額 4）を、同カード内の既存行に合わせて `textRoles.bodySmall` / `textRoles.metric` へ統一
- **低 1**: 一覧ヘッダーの期間トグルと集計行の横幅競合に、集計 Row への `weight(1f, fill = false)`＋右寄せ配分で対応
- **低 2**: カメラ完了ボタンの無効時文字を半透明白（alpha 0.6）にし、解像度ピルはタップ領域だけを外側 Box で確保して背景ピルの見た目を元の高さに戻した
- **低 3**: 未使用 import 13 件を削除（10 ファイル。いずれも単語境界で未使用を確認済み）
- **低 4**: 期間トグル行と送信ダイアログの送り先リストへ `.selectableGroup()` を付与。詳細画面の TopAppBar タイトルへ `textRoles.title` と ellipsis を適用
- バージョン表記 4 か所を Build 35 / 1635 へ統一
- **push 済み（2026-12-03、陛下の承認により実施。本コミット）**。レビューはレビュー担当エージェントへ依頼中（引き継ぎ書 §1.8）

### `v1.6 (Build 34)` — 2026-12-03

最終再レビュー（全 19 単位）の Android 側指摘（高 4・中 24・低 33）への是正バッチ。対象は Android の画面・部品 25 ファイルとテスト 4 ファイル、バージョン表記:

- **高 4 件すべて是正**: ①同期詳細ダイアログの「今すぐ再同期」がダイアログを閉じてしまい結果表示が成立しなかった問題（`onDismiss()` を外し、`A3FeedbackUiTest` に「押しても閉じない」検証を追加）。②詳細画面のアクションボタン 3 件の `.height(48.dp)` 固定 → `.heightIn(min = 48.dp)`。③クイックアクションダイアログ本文へ縦スクロール追加。④カメラ「完了」ボタンへ `disabledContentColor` 追加（無効時に読めない問題）と `.heightIn` 化
- **中 24 件を是正**: 期間トグル／アイコンボタン／スライダー等のタップ領域 48dp 化（9 か所）、写真選択 UI のクリックノード二重化の解消（編集・プレビュー・ゴミ箱の 3 画面で `toggleable` + `Role.Checkbox` 化し Checkbox は表示専用に）、ハードコード色の意味色トークン／テーマロールへの移行（ステータスバッジ・同期状態・重大警告バナー・削除系の赤・分析カードのアイコン色ほか）、承認待ちバナーのタップ領域とセマンティクス、個別費用設定行の Switch 圧迫対策、プレビューの取得エラー文字のコントラスト是正（暗背景用の明赤へ統一）
- **低 33 件のうち 26 件を是正**: 未使用 import の削除（8 ファイル計 54 件）、`maxLines` への ellipsis 追加、ダイアログ見出し・本文への `textRoles` 適用、未使用パラメータ `onSelectToggle` の撤去（呼び出し側・テスト含む）、`NumberFormat` の `remember` 化、変数挿入行の `FlowRow` 化、書き込み専用変数 `cameraPhotoUri` の撤去、売上分析の副次金額への `metric`（tnum）適用ほか
- **見送り（低 7 件、理由つき）**: テストファイルのパッケージ配置変更（実害がなく配置換え自体が別種の機械的変更のため）、実コンポーザブルを呼ばない UI テストの強化と FilterChip 高さ・ダイアログ拡大検証のテスト追加（テスト整備として別バッチが適切）、`ClaudeWorkflowController` の広域 catch の CancellationException 扱い（監視ループは再送出済みで、残りは値取得用フォールバックのため別途精査）、クイックアクションの「まとめ解除」アイコン色（対応トークンがなく新規トークン追加は設計判断のため）
- バージョン表記 4 か所を Build 34 / 1634 へ統一
- **push 済み（2026-12-03、陛下の承認により実施。本コミット）**。レビューはレビュー担当エージェントへ依頼中（引き継ぎ書 §1.7）

### `v1.6 (Build 33)` — 2026-12-03

Build 32 の再レビュー（レビュー担当エージェント、引き継ぎ書 §1.5）で挙がった新規指摘（高 1・中 1・低 2）の是正バッチ。対象は `tools/web/dashboard.html` とテストのみ:

- **高**: `createItem` の写真アップロード失敗通知が効いていなかった。`closeAddModal()` が `pendingAddPhotoFiles` を空にした後で件数を判定していたため通知が絶対に発火しない作りになっていた。登録直前に `expectedPhotos` へ退避して判定するよう是正
- **中**: Muse ジョブ操作（移動・取消・確認・エラー解消・送信）と参考画像操作（削除・フォルダを開く・参考画像として保存）の失敗通知を、自動消滅する `showToast` から残る `notifyError` へ統一（8 関数）
- **低**: `jsStr` に `&` のエスケープを追加（HTML 属性パース時の文字参照デコードで JS 構文が壊れる経路を遮断）。商品カードと参考画像一覧のサムネイル img へ `alt` を追加。§52 テストの対象を全 17 モーダルへ拡張（confirm-modal を追加）しタイトルを是正。新規テストへ Escape チェーンの処理順序と `jsStr` の `&` エスケープの検証を追加
- バージョン表記 4 か所を Build 33 / 1633 へ統一
- **push 済み（2026-12-03、陛下の指示により実施。本コミット）**。再レビューはレビュー担当エージェントへ依頼中（引き継ぎ書 §1.6）

### `v1.6 (Build 32)` — 2026-12-03

UI 改善計画 最終再レビュー（全 19 単位、`docs/UI_REVIEW_HANDOVER_2026-12-03.md`）のブラウザ側指摘（高 2・中 12・低 8）の是正バッチ。対象は `tools/web/dashboard.html` とテストのみ:

- **高**: `#claude-custom-register-modal` をモーダル基盤へ登録（backdrop 閉鎖・フォーカス管理・Escape チェーン。あわせて `role="dialog"` / `aria-modal` / `aria-label` を付与）。従来は表示中に Escape を押すと背面の写真ビューアーが閉じて取り残されていた。全 17 モーダルの登録漏れを検出する node テストを追加
- **高**: 商品カードのコピーボタンの `onclick` 属性内シングルクォート未エスケープを是正。文字列リテラル化ヘルパー `jsStr`（`'` と `<` を unicode エスケープ化）を新設し、コピーボタン 3 件と Muse ジョブ操作ボタン群（移動・取消・確認・エラー解消・カードへ移動）の ID 埋め込みにも適用
- **中**: 設定画面のプリセット／定型文リストのアイコンのみボタンへ `aria-label` 追加。テンプレート選択リストの未選択行 `opacity-60` → `opacity-80`（文字コントラスト AA 確保）。参考画像ピッカーの入れ子ボタン解消（親の `role="button"` を外し実ボタン化、削除ボタンへ `aria-label`、img へ `alt`）。商品カード／ビューアー写真のサムネイルへキーボード操作（Enter/Space）を追加。ギャラリー・写真ゴミ箱・フォルダ取込の失敗通知を自動消滅する `showToast` から残る `notifyError` へ変更し、写真アップロードは全失敗／一部失敗を失敗として通知するよう変更（従来は「0枚の写真を追加しました！」と表示）。Muse ジョブ操作とまとめ作成／解除・削除・復元・完全削除・ゴミ箱空に二重送信防止（`guardedOp` による実行中キーの再入抑止）を追加
- **低**: 見出しとして使われていた `<label>` 5 件を `<span>` へ。ドロップゾーン内の file input ネスト解消（3 か所）と重複した inline `onclick` の削除。無効な Tailwind クラス `py-0.2` → `py-px`。カードへ移動時の `scrollIntoView` が `prefers-reduced-motion` を尊重するよう変更。ライトボックス／ゴミ箱サムネイルの `src` エスケープ漏れと `alt` 欠落を是正。編集／追加モーダルの写真削除ボタンを 20px → 24px 化し `aria-label` を追加。テスト内の旧ファイル名表記（DashboardHtml.cs）を現行名へ整理
- 見送り（低）: `<button>` への一律 `type="button"` 付与は行わない。ダッシュボード内に `<form>` 要素が存在せず、submit として誤動作する経路がないため
- バージョン表記 4 か所を Build 32 / 1632 へ統一
- **push 済み（2026-12-03、陛下の指示により実施。本コミット）**。再レビューはレビュー担当エージェントへ依頼中（引き継ぎ書 §1.5）

### `v1.6 (Build 31)` — 2026-12-03

CI 失敗の是正その5（スクロール操作がテストをハングさせた）:

- Build 30 の CI #104: 単体テストのステップが通常約 40 秒のところ 15 分以上終わらずハング。Build 30 で入れた `performScrollTo()` が Robolectric 環境で終わらないのが原因と判断し、実行はキャンセルした
- 是正: スクロールをやめ、座標を使わないセマンティクスのクリック動作（`performSemanticsAction(SemanticsActions.OnClick)`）で行を直接クリックする方式へ変更。画面外の行でも座標に依存せずトグルできる。本体コードの変更なし
- バージョン表記 4 か所を Build 31 / 1631 へ統一
- **push 済み（2026-12-03、コミット `aa3e5a5`）。CI #105 成功**

### `v1.6 (Build 30)` — 2026-12-03

CI 失敗の是正その4（テストのクリックが画面外の行に届いていなかった）:

- Build 29 の CI #103: 同じピッカーテストが今度は `waitUntil` のタイムアウトで失敗し、ファイル名が最後まで現れなかった。原因の切り分け結果、非同期待ちの問題ではなく「参考画像を添付する」行へのクリック自体が届いていなかったと判断: 送信ダイアログ本体は縦スクロール（`verticalScroll`）で、この行はフォント 1.5 倍では表示領域の外にあり、座標クリックが空振りしていた（例外は出ない）
- 是正: 行を `performScrollTo()` で表示してからクリックするよう変更。あわせて選択済み行の確認も、スクロール位置に左右されない存在確認へ変更（未選択なら送信自体が無効化され、送信結果の確認で検出できる）。本体コードの変更なし
- バージョン表記 4 か所を Build 30 / 1630 へ統一
- **push 済み（2026-12-03、陛下の指示により実施、コミット `b9c7c14`）。CI #104 はテストステップがハングしキャンセル、Build 31 で是正**

### `v1.6 (Build 29)` — 2026-12-03

CI 失敗の是正その3（テストの非同期待ち不足）:

- Build 28 の CI #102: コンパイルは全て通過しテストが実行されたが、56 件中 1 件だけ失敗 — `A4DialogUiTest` の参考画像ピッカーテストがファイル名の表示確認（235 行目）で AssertionError。ピッカーの参考画像取得は `LaunchedEffect` の非同期処理で、テストの `waitForIdle()` だけでは取得完了前に確認へ進んでいた
- 是正: ファイル名がグリッドに現れるまで `waitUntil` で待ち、確認は表示位置ではなく存在（`assertExists`）に変更（続くグリッド項目タップ〜確定〜送信の一連操作が実際の検証として残る）。本体コードの変更なし
- バージョン表記 4 か所を Build 29 / 1629 へ統一
- **push 済み（2026-12-03、陛下の承認により実施、コミット `9f78fc4`）。CI #103 は同じテストが待機タイムアウトで失敗（原因は待ちではなくクリック未達と切り分け）、Build 30 で是正**

### `v1.6 (Build 28)` — 2026-12-03

CI 失敗の是正その2（テスト側の import 誤り）:

- Build 27 の CI #101: 本体コンパイルと APK ビルドは通過したが、`compileDebugUnitTestKotlin` で失敗。原因は Build 26 で拡充した `A4DialogUiTest.kt` の `import androidx.compose.ui.test.onNode` — このプロジェクトの ui-test 版では `onNode` はトップレベル関数ではなくルールのメンバー関数のため import できない（実際の呼び出しは全て `composeTestRule.onNode(...)` で import 不要）
- 是正: 誤った import 1 行を削除したのみ。テスト内容の変更なし
- 教訓: テストコードの import も「その版に実在するか」を他のテストファイルの使用実績で照合する（CI #91 の教訓の再発。import 行自体が未解決参照になり得る）
- バージョン表記 4 か所を Build 28 / 1628 へ統一
- **push 済み（2026-12-03、陛下の承認により実施、コミット `17ae334`）。コンパイルは通過したが CI #102 はテスト 1 件（ピッカーの非同期待ち不足）で失敗し、Build 29 で是正**

### `v1.6 (Build 27)` — 2026-12-03

CI 失敗の是正（A5 の import 整理漏れ）:

- Build 25（A5）の push 後 CI #99 と Build 26 の CI #100 がともに Android `compileDebugKotlin` で失敗。原因は A5 の色移行で import を整理した際の漏れ: `ClaudeJobCancelDialog.kt` は移行で新規に使う `MaterialTheme` の import が無く、既存の `Color(0xFFE11D48)` 用の `Color` import も欠落。`SalesAnalysisScreen.kt` は残っていた 16 進カラー指定（分析カードのアクセント色）用の `Color` import が欠落していた（いずれも未解決参照エラー計 8 件）
- 是正: 欠けていた import 3 件を追加したのみ（`ClaudeJobCancelDialog.kt` に `MaterialTheme` と `Color`、`SalesAnalysisScreen.kt` に `Color`）。表示・動作の変更なし
- 教訓: 色移行で import を消す前に、そのファイル内の残存使用（16 進カラー・型指定・`.copy` 等）を必ず grep で確認する。レビューでも検出されなかったため、移行バッチでは「import 削除＝使用ゼロの grep 証跡」を必須とする
- バージョン表記 4 か所を Build 27 / 1627 へ統一
- **push 済み（2026-12-03、陛下の承認により実施、コミット `84b04c5`）。本体は通過したが CI #101 はテスト側の import 誤りで失敗し、Build 28 で是正**

### `v1.6 (Build 26)` — 2026-12-03

Android UI 改善 Batch A4c/A4d 是正（事後レビュー指摘の反映）:

- A4c（Build 17）の事後レビュー第 1 回（Gemini API・Hydrogen、2026-12-03 10:49 取得。12-02 夜は 13 試行で未達、12-03 午前の再試行 3 回目・キー2で成功。キー1は 10:40 に 429 のため当日は使用せずキー2・3のみで取得）: 中 1 件・低 2 件
  - [中] 出品設定価格の行でラベル「出品設定価格:」が無指定（既定 16sp）のまま価格が metric 13sp へ縮小し主従が逆転 → ラベルへ `style = bodySmall`（同カード内の「売却成立日時:」ラベルと同じ）を指定し、ラベル 12sp＜価格 13sp Bold の序列に是正。価格を title へ上げる案は「主たる金額は metric」の基準維持のため不採用
  - [低] 商品説明文の `lineHeight = 18.sp` 明示は `body` の lineHeight（18.sp）と同値のため削除（見た目不変）。`.sp` の import も除去（他に使用なし）
  - [低] `A4DetailUiTest` の再現性: 価格・純利益行を実画面と同じ 2 つの SpaceBetween 行で組み（幅 360.dp の狭幅端末想定）、チップは 3 列グリッドの 1 セル相当（104.dp 正方形）内の BottomStart 配置へ。Text 直書きのため画面本体の style 誤りは検知できない限界は残る
- A4d（Build 18）の事後レビュー第 1 回（Gemini API・Hydrogen、2026-12-02 19:08 取得）: プロダクションコード 4 ファイルの移行差分は指摘なし。テスト観点で中 1 件・低 1 件
  - [中] `A4DialogUiTest` が `ClaudeSendDialog`（26 件変更）・`ClaudeApprovalDialog`（8 件変更）をカバーしていない。特に 10sp→11sp へ拡大した「写真」プレースホルダ（固定 48dp 枠）や `job.itemTitle`（maxLines=2）、参考画像ファイル名（maxLines=1）の 1.5 倍拡大時のレイアウト崩れリスクが高い箇所
  - [低] 完了ダイアログのテストが表示のみでボタン操作（`onAcknowledge` / `onCloseForNow`）を検証していない。パッケージ `com.example` は他バッチの `A4*UiTest` と一致しているため変更なし（レビューも「揃えているなら問題なし」と明記）
- 是正内容（A4c はプロダクション 1 ファイル＋テスト 1 ファイル、A4d はテストのみ）: `ItemDetailScreen` の上記 2 件、`A4DetailUiTest` の構造是正、`A4DialogUiTest` を 2 件→7 件に拡充（承認ダイアログのプレースホルダ分岐＋承認操作、送信ダイアログの基本表示＋送信操作＋参考画像ピッカーの一連操作、完了ダイアログの「確認」「いったん閉じる」操作検証）。Kotlin の UI テストはローカル実行不可のため CI で確認する
- バージョン表記 4 か所を Build 26 / 1626 へ統一
- レビュー（Gemini API・Hydrogen、第 2 回、2026-12-03 10:53 取得、試行 1 回目・キー2で成功）: 指摘なし（第 1 回の A4c・A4d 計 7 点の是正をすべて確認。価格ラベルの序列、lineHeight 削除、テストの構造是正、承認・送信・完了ダイアログの操作検証を妥当と評価）。これで Build 26 のレビューループは完了
- **push 済み（2026-12-03、陛下の承認により A5 の直後に実施、コミット `26b4643`）。ただし CI #100 は Build 25 由来の import 欠落で失敗し、Build 27 で是正**

### `v1.6 (Build 25)` — 2026-12-02

Android UI 改善 Batch A5（色＋仕上げ）:

- 通常面の中性色（Gray/DarkGray/LightGray の直書き）を MaterialTheme.colorScheme の役割へ移行した（8 ファイル、計 27 件）。補助テキスト・ラベル・空状態 → onSurfaceVariant、強調値（売上分析の「利益」）→ onSurface、サムネイル未選択枠 → outlineVariant、区切り線 → outlineVariant、写真プレースホルダ地と下書きチップ地 → surfaceVariant。移行前の Color.Gray は白地で 3.54:1 しかなく、移行先の役割はテーマ追従で両テーマとも可読性が担保される
- 移行しなかったもの（計画どおり）: 写真上のスクリム（Black alpha）と白アイコン/白文字、Muse ラベル色そのもの（共有導出で固定の体系）、QR コードの白地（走査に必須）、プライマリ色面上の白（ヘッダーバッジ）。カメラ・写真プレビューの重畳も対象外
- A4a からの引き継ぎを実施: 一覧の検索バーの textStyle を `LocalTextStyle.current.merge(FurimaTheme.textRoles.bodySmall)` 形式へ変更（将来役割に色が付いても入力欄の文字色が上書きされない形）
- コントラスト実測（WCAG 相対輝度比、A1 意味色）: バッジ対 5 種と出品前チェック対はライト 5.30〜8.06:1 / ダーク 6.92〜9.28:1 で全て 4.5:1 以上 → チップ背景のライト/ダーク分離は不要と判断し、同値のまま維持する。実測を `A5ContrastTest` として固定した
- 実測で残った論点（本バッチでは変更しない）: ステータス/Muse ラベルのチップ背景＋白文字は一部が 3.2〜4.1:1（発送準備中 3.19、出品中/完了 3.77、下書き済み 3.74、開始待ち 4.10）。両テーマ同値でテーマ間の問題ではなく、色そのものは既存のラベル体系の同一性に関わるため、暗色化するかどうかは陛下の判断として残す
- バージョン表記 4 か所を Build 25 / 1625 へ統一
- レビュー（Gemini API・Hydrogen、第 1 回）: UI 側の差分 8 ファイルは指摘なし。`A5ContrastTest` へ中 1 件（輝度計算が alpha を無視している。現状は全色不透明のため実測値は正しいが、将来の半透明色に備えて前提を明示すべき）→ `assertPair` 内で alpha == 1f を検証する形で是正し、未使用になった `Color` の import 3 件も除去（レビューの補足指摘）。レビューの区別指摘も記録: 本テストが担保するのは A1 意味色「定義」のコントラストであり、意味色が UI に未接続の現状では画面描画の実色ではない。配線バッチ完了後に描画実色を担保する
- レビュー（Gemini API・Hydrogen、第 2 回、2026-12-02 20:24 取得）: 指摘なし（第 1 回の是正内容と差分全体を確認し問題ないことを確認。`assertPair` の alpha 検証と 3 ファイルの import 除去をコードで確認済み）。これで A5 のレビューループは完了
- **push 済み（2026-12-03、陛下の承認により実施、コミット `d20d774`）。ただし CI #99 は import 欠落で失敗し、Build 27 で是正**

### `v1.6 (Build 24)` — 2026-12-02

Android UI 改善 Batch A4j（レイアウト＋タイポグラフィ移行・カメラ）:

- CameraXCaptureDialog（11 件）と Camera2ProControls（7 件）の直接指定を A1 の文字役割へ移行し、fontSize 直接指定を 0 件にした。色は変更なし（A5 の担当）
- 割り当て: カメラ上の操作ラベル・チップ・数値表示（11sp・10sp）はすべて hud へ。状態メッセージ 13sp と「完了」ボタン 13sp は body、撮影エラー 12sp は bodySmall
- カメラ HUD の拡大上限（計画 §9、2026-12-02 に陛下が「一応付ける。サイズは任せる」と決定）: `CameraXCaptureDialog` の入口で LocalDensity の fontScale を 1.3 倍で頭打ちにして内側へ提供する（上限値は Muse の裁量で 1.3 に決定。プレビュー視認性と読みやすさの釣り合い）。Camera2ProControls も同じダイアログ内にあるため一括で効く
- 不要になった `androidx.compose.ui.unit.sp` の import を両ファイルから除去
- テスト: カメラ画面は実機・権限前提のため、本バッチでは新規 UI テストを追加しない
- バージョン表記 4 か所を Build 24 / 1624 へ統一
- レビューについて: 陛下の指示（2026-12-02）により、A4e〜A4j は一括で Google AI Studio のレビューに回し、全部通ったら陛下が push する。Muse 側は一括ステージング（android-a4-bulk）と合本引き継ぎファイルを用意した
- レビュー是正（AI Studio 一括レビュー結果 `docs/REVIEW_ANDROID_A4E_TO_A4J.md`、重大度「高」なし・「中」6 件を全件コードで検証のうえ反映）:
  - A4e: PhotoPreviewDialog のピル 2 件（画質バッジ・Muse ラベル）を caption → badge に是正。原本取得ボタンと Undo の固定 `.height(48.dp)` を `.heightIn(min = 48.dp)` へ。ItemQuickActionDialog の主価格を body → metric + Bold へ
  - A4f: TrashScreen の期限ピルを caption → badge へ、カード主価格を body → metric + Bold へ
  - A4g: PcSyncScreen の冗長な lineHeight 明示 2 件（役割定義と同値）を削除し、`.sp` import も除去
  - A4h: 「設定を保存する」ボタンの固定 `.height(48.dp)` を `.heightIn(min = 48.dp)` へ
  - A4i: 「利益率」ピルを caption → badge へ、CSV 出力ボタンの固定 `.height(50.dp)` を `.heightIn(min = 50.dp)` へ
  - A4j: 「Auto戻し」ボタンの固定 `.height(32.dp)` を `.heightIn(min = 48.dp)` へ（A2 の操作系 48dp 基準に合わせた）。スライダー横ラベルの固定 `.width(...)` 3 件を `.widthIn(min = ...)` へ。AppRoles の hud に「カメラ重畳は hud で統一、通常画面のピルは badge」という使い分けをコメントで明記
  - 台帳ルールの明記（レビュー低指摘への回答）: 主要金額は原則 metric。ただし元 20sp 級の画面最大ヒーロー数値（詳細の純利益・売上分析の総売上/総純利益）は title + Bold とする。MergeItemsDialog の確定純利益はダイアログ内サマリーのため metric + Bold で統一する
  - 見送った低指摘: A4h ドロップダウン内テキストの bodySmall 揃え（後続調整候補）、A4g「差分同期＆容量解放」ボタンの maxLines（経過観察）

### `v1.6 (Build 23)` — 2026-12-02（最新）

Android UI 改善 Batch A4i（レイアウト＋タイポグラフィ移行・売上分析）:

- SalesAnalysisScreen の直接指定 29 件を A1 の文字役割へ移行し、fontSize 直接指定を 0 件にした。色は変更なし（A5 の担当）
- 個別判断: 画面題字 17sp は title へ。総売上金額・総純利益額の 20sp は、役割に 20sp が無く画面最大の数字として残すため title + Bold とした（A4c の純利益 20sp と同じ扱い。metric は 13sp で小さすぎる）。節見出し 15sp は body + Bold、残りは機械変換（14sp=body / 12sp=bodySmall / 11sp=caption）
- 不要になった `androidx.compose.ui.unit.sp` の import を除去
- テスト: 売上分析画面は ViewModel 前提のため、本バッチでは新規 UI テストを追加しない（A4f〜A4h と同じ制約）
- バージョン表記 4 か所を Build 23 / 1623 へ統一
- レビューについて: 陛下の指示（2026-12-02）により、A4e〜A4j は一括で Google AI Studio のレビューに回し、全部通ったら陛下が push する。Muse 側は一括ステージング（android-a4-bulk）と合本引き継ぎファイルを用意した

### `v1.6 (Build 22)` — 2026-12-02（最新）

Android UI 改善 Batch A4h（レイアウト＋タイポグラフィ移行・設定＆容量）:

- SettingsStorageScreen（35 件）と SettingsStorageHelpers（6 件）の直接指定を A1 の文字役割へ移行し、fontSize 直接指定を 0 件にした。色は変更なし（A5 の担当）
- 個別判断: 画面題字 17sp とテンプレート編集バーの題字 16sp は title へ。節見出し 15sp ×5 は body + Bold。「デフォルト」10sp は Surface のピル型チップのため badge、その他の 10sp（注意書き）は caption。残りは機械変換（14sp・13sp=body / 12sp=bodySmall / 11sp=caption）
- 不要になった `androidx.compose.ui.unit.sp` の import を両ファイルから除去
- テスト: 設定画面は ViewModel 前提のため、本バッチでは新規 UI テストを追加しない（A4f・A4g と同じ制約）
- バージョン表記 4 か所を Build 22 / 1622 へ統一
- レビューについて: 陛下の指示（2026-12-02）により、A4e〜A4j は一括で Google AI Studio のレビューに回し、全部通ったら陛下が push する。Muse 側は一括ステージング（android-a4-bulk）と合本引き継ぎファイルを用意した

### `v1.6 (Build 21)` — 2026-12-02（最新）

Android UI 改善 Batch A4g（レイアウト＋タイポグラフィ移行・PC連携）:

- PcSyncScreen の直接指定 23 件を A1 の文字役割へ移行し、fontSize 直接指定を 0 件にした。色は変更なし（A5 の担当）
- 個別判断: 画面題字 17sp と節見出し 16sp は title へ（元の Bold は維持）。節見出し 15sp は body + Bold。残りは機械変換（13sp=body / 12sp=bodySmall / 11sp=caption）
- 説明文 2 件の lineHeight（18.sp / 17.sp）は移行後の役割と対で既存の行間を保つため明示のまま維持（A4c・A4f と同じ扱い）。`.sp` の import はこの 2 件のために残る
- テスト: PcSyncScreen は ViewModel 前提のため、本バッチでは新規 UI テストを追加しない（A4f と同じ制約。移行は機械変換＋見出しの個別判断のみで、既存テスト群が回帰を見る）
- バージョン表記 4 か所を Build 21 / 1621 へ統一
- レビューについて: 陛下の指示（2026-12-02）により、A4e〜A4j は一括で Google AI Studio のレビューに回し、全部通ったら陛下が push する。Muse 側は一括ステージング（android-a4-bulk）と合本引き継ぎファイルを用意した

### `v1.6 (Build 20)` — 2026-12-02（最新）

Android UI 改善 Batch A4f（レイアウト＋タイポグラフィ移行・ゴミ箱）:

- TrashScreen の直接指定 12 件を A1 の文字役割へ移行し、fontSize 直接指定を 0 件にした（14sp=body / 13sp=body / 12sp=bodySmall / 11sp・10sp=caption の機械変換、元の fontWeight は維持）。色は変更なし（A5 の担当）
- 案内文の `lineHeight = 16.sp` は bodySmall と対で既存の行間を保つため明示のまま維持（A4c の商品説明文と同じ扱い）。`.sp` の import はこの 1 件のために残る
- テスト: TrashScreen は ViewModel＋DB 前提で単体テストの対象にしにくく、本バッチでは新規 UI テストを追加しない（移行は機械変換のみで、既存テスト群が回帰を見る）。この制約はレビューへも明示する
- バージョン表記 4 か所を Build 20 / 1620 へ統一
- レビューについて: 陛下の指示（2026-12-02）により、A4e〜A4j は一括で Google AI Studio のレビューに回し、全部通ったら陛下が push する。Muse 側は一括ステージング（android-a4-bulk）と合本引き継ぎファイルを用意した

### `v1.6 (Build 19)` — 2026-12-02

Android UI 改善 Batch A4e（レイアウト＋タイポグラフィ移行・その他ダイアログ群）:

- 残りのダイアログ・バナー 5 ファイル（MergeItemsDialog / BatchEditDialog / PhotoPreviewDialog / ItemQuickActionDialog / ListingValidationBanner）の直接指定 59 件を A1 の文字役割へ移行し、fontSize 直接指定を 0 件にした。色は変更なし（A5 の担当）
- 個別判断: ダイアログの題字 18sp は title（16sp）へ（役割体系に合わせた縮小、元の Bold は維持）。MergeItemsDialog の「確定純利益」18sp は主要金額のため metric + Bold（A4b の純利益と同じ扱い）。ItemQuickActionDialog のステータスバッジ 10sp はピル型のため badge、その他の 10sp（注意書き・No Photo）は caption。15sp の商品タイトルは body + Bold
- 不要になった `androidx.compose.ui.unit.sp` の import を 5 ファイルから除去
- テスト: `A4OtherDialogUiTest` を追加（出品前チェックバナーの 1.5 倍での表示）。参照シンボルと文言はツリーで事前確認済み
- バージョン表記 4 か所を Build 19 / 1619 へ統一
- **push 承認待ち（陛下の承認後に 1 回だけ push）**

### `v1.6 (Build 18)` — 2026-12-02

Android UI 改善 Batch A4d（レイアウト＋タイポグラフィ移行・送信系ダイアログ）:

- Muse 送信系ダイアログ 4 ファイル（ClaudeSendDialog / ClaudeApprovalDialog / ClaudeCompletionDialog / ClaudeJobCancelDialog）の直接指定 40 件を A1 の文字役割へ移行し、fontSize 直接指定を 0 件にした。色は変更なし（A5 の担当）
- 移行はサイズ基準の機械変換（14sp・13sp=body / 12sp=bodySmall / 11sp・10sp=caption）＋元の fontWeight 維持。10sp の 2 件（参考画像のファイル名、「写真」プレースホルダ）はいずれも背景なしの小ラベルのため badge でなく caption とした（badge はピル型チップ用という A4a の線引きを維持）
- 不要になった `androidx.compose.ui.unit.sp` の import を 4 ファイルから除去
- テスト: `A4DialogUiTest` を追加（取消・完了ダイアログの 1.5 倍での表示と確定操作）。参照シンボルとボタンの文言はツリーで事前確認済み
- 残りのダイアログ群（MergeItemsDialog / BatchEditDialog / PhotoPreviewDialog / ItemQuickActionDialog / ListingValidationBanner、計 59 件）は次のバッチで扱う
- バージョン表記 4 か所を Build 18 / 1618 へ統一
- レビューについて: Gemini API（Hydrogen）の 503 混雑が続いているため、陛下の指示（2026-12-02）により API レビューを経ずに push し、レビューは A4c（Build 17）と合わせて Google AI Studio で陛下が実施する。指摘が出たら次バッチ以降で反映する

### `v1.6 (Build 17)` — 2026-12-02

Android UI 改善 Batch A4c（レイアウト＋タイポグラフィ移行・詳細）:

- 詳細画面（ItemDetailScreen）の直接指定 17 件を A1 の文字役割へ移行し、fontSize 直接指定を 0 件にした。色は変更なし（A5 の担当）
- 移行基準は A4a/A4b の確定基準を継承: 13sp=body / 12sp=bodySmall / 11sp=caption / バッジ=badge、元の fontWeight は引数で維持。14sp の見出し（同梱商品・商品説明文）→ body＋Bold、15sp の純利益ラベル → body＋Bold（A4b の前例どおり）
- 金額の扱い: 価格（16sp Bold）は主たる金額として metric＋Bold（A4a の基準）。純利益の金額（20sp Bold）は画面の結論数字として title＋Bold とし、価格より大きい序列を保った（役割に 20sp 相当が無いための判断）
- 商品説明文は lineHeight = 18.sp の明示を維持（役割の行高で置き換えず、従来の行間をそのまま保つ）
- 下限是正: 写真上の Muse ラベルチップの 8sp → badge（11sp）。A4b と同型
- テスト: `A4DetailUiTest` を追加（価格・純利益の 1.5 倍表示、写真チップ表示）。参照シンボルの実在はツリーで事前確認済み。詳細全画面は ViewModel＋DB が必要なため対象外
- バージョン表記 4 か所を Build 17 / 1617 へ統一
- レビューについて: Gemini API（Hydrogen）の 503 混雑が続いており、第 1 回の試行 4 回がすべて 503 で取得できなかった。陛下の指示（2026-12-02）により、A4b と同様に API レビューを経ずに 1 回 push し、レビューは Google AI Studio で陛下が実施する。判断点（価格の metric 化、純利益の title 化、lineHeight 明示の維持）は AI Studio への引き継ぎに明記した

### `v1.6 (Build 16)` — 2026-12-01

Android UI 改善 Batch A4b（レイアウト＋タイポグラフィ移行・編集）:

- 編集画面（ItemEditScreen）とテンプレート部品（ItemEditHelpers）の直接指定 28 件を A1 の文字役割へ移行し、両ファイルの fontSize 直接指定を 0 件にした。色は変更なし（A5 の担当）
- 移行基準は A4a の確定基準を継承: 16sp 見出し=title / 13sp=body / 12sp=bodySmall / 11sp=caption / バッジ=badge、元の fontWeight は引数で維持。金額の metric は主たる金額のみ → 編集では「純利益」（16sp）に適用
- 役割に無いサイズの扱い: 14sp（セクション見出し・カメラ選択肢）→ body（13sp）＋太さ維持。15sp（保存中表示）→ body＋Bold
- 下限是正: 写真上の Muse ラベルチップと送信順番号の 8sp → badge（11sp）
- A2 先送りの密集箇所（編集分）の判断: 加工取消のタップ領域は既に 56×32dp の透明オーバーレイで実チップより大きく取られている。高さを 48dp へ広げると写真セル自体のタップ／長押し領域を大きく侵食するため、現状維持とした
- 不要になった `androidx.compose.ui.unit.sp` の import を両ファイルから除去
- テスト: `A4EditUiTest` を追加（テンプレート選択ドロップダウンの 1.5 倍での表示・選択、写真チップ 2 種の表示）。参照シンボルの実在はツリーで事前確認済み（Build 15 の教訓）。編集全画面は ViewModel＋DB が必要なため対象外
- バージョン表記 4 か所を Build 16 / 1616 へ統一
- レビュー是正（AI Studio レビュー反映）: `ItemEditScreen` のカメラ・ギャラリー・保存ボタン 4 箇所を固定 `.height(...)` から `.heightIn(min = ...)`（ギャラリーは `48.dp` 下限、カメラ 2 ボタンは `maxLines = 2`）へ変更し拡大時の文字切れを防止。`ItemEditHelpers` の `TemplateInsertDropdown` 内 `OutlinedTextField` も `FurimaTheme.textRoles.bodySmall` へ統一。写真オーバーレイを `EditPhotoOverlayBadges` として共通化し、加工取消のタップ領域が拡大時のチップ幅へ追従するよう `widthIn(min = 56.dp).heightIn(min = 32.dp)` でチップを包む構造に改めたうえで、`A4EditUiTest` を実コンポーザブル＋`90.dp` 枠＋タップ境界検証へ更新した（なお「純利益」の `metric` 13sp 化と大見出し `titleMedium` 残置は現行方針・A5 送りとして維持）

### `v1.6 (Build 15)` — 2026-12-01

CI 修正（テストのみ・アプリ本体の変更なし）:

- Build 14 の CI #91 が `A4ListUiTest` のコンパイルエラーで失敗した: テーマのラッパーにアクセサ object の `FurimaTheme` を使っていたが、テーマ本体のコンポーザブルは `MyApplicationTheme`（Theme.kt）。`FurimaTheme` は役割・色へのアクセサ object でありラッパーには使えない。6 か所を `MyApplicationTheme { ... }` へ置き換え、import を追加した（`FurimaTheme.textRoles` の参照はそのまま）
- 教訓: テスト追加時は参照するシンボルの実在をツリーで確認する（レビューの差分確認だけでは名前解決の誤りを見落とす）。A4b 以降のテスト作成で適用する
- バージョン表記 4 か所を Build 15 / 1615 へ。node テスト 21/21 通過（ミラーで確認）

### `v1.6 (Build 14)` — 2026-12-01

Android UI 改善 Batch A4a（レイアウト＋タイポグラフィ移行・一覧）:

- 一覧まわりの 3 ファイル（商品一覧・商品カード・ヘッダー部品）の直接指定フォント全 41 件を、A1 で定義した文字の役割（見出し/本文/補助/バッジ/数値）へ移行した。色は A5 の担当のため変更なし
- 下限の是正: 9sp・10sp だったバッジ類と注記（未同期・送信済み・まとめ・Muse ラベル・写真枚数・ステータスチップ・個別設定の注記）を 11sp の役割へ引き上げた
- 強調の維持: 元の太字・中太字は役割の標準の太さと違う箇所では引数で明示して残した（価格は等幅数字の数値役割＋太字、並び替えの選択中表示、バー内ボタン等）
- 検証: フォント拡大 1.5 倍相当でカードと同期バッジの表示・操作を確認する Robolectric テスト `A4ListUiTest` を追加した（計画 §7 の A4 ゲート）。一覧には A2 から先送りの密集箇所はない（写真グリッドは編集=A4b で扱う）
- レビュー指摘への対応と方針の明記: 金額の metric は主価格（13sp）のみとし、副次金額（売上・利益など 11〜12sp）は caption/bodySmall に留める（A4b 以降もこの基準で移行する）。検索バーの textStyle 直接渡しは textRoles に色がないことを確認済みのため現状維持とし、A5 で textRoles に色を入れる際は `LocalTextStyle.current.merge(...)` 形にすること（引き継ぎ）
- Gemini Hydrogen コードレビュー（API 直送）: 第 1 回は高 2・中 2・低 2 — (1) [高] FilterChip の `height(28.dp)` 固定（1.5 倍で文字切れの恐れ）(2) [高] `A4ListUiTest` の観点不足（バッジ未描画・幅 200dp・画面/ダイアログ未検証・表示崩れのアサーションなし）(3) [中] 検索バーの textStyle 直接渡しとプレースホルダーのサイズ不揃い (4) [中] metric 適用範囲の一貫性 (5) [低] badge への冗長な `fontWeight = Medium` (6) [低] import 位置の不整列。全件コードで検証し正当と判断して修正（FilterChip 5 件と同型の検索バーを `heightIn(min = ...)` へ、プレースホルダーを bodySmall へ統一、冗長指定を除去、import を material3 グループ末尾へ、テストを拡充）。第 2 回は高 1・中 1・低 1 — (1) [高] テストの `fetchSemanticsNode` import 誤りと `waitUntilExactlyOneExists` の import/Opt-in 欠落 (2) [中] Density 基準の不整合 (3) [低] 一時ファイルの削除タイミング。全件修正（安定 API の `waitUntil`＋`onAllNodesWithText` へ置き換え、Density を変数化して統一、try/finally で削除）。第 3 回は**指摘なし**で確定。なおテスト拡充中に既存テストのコンパイル不可（`onSelectToggle` の指定漏れ）を発見し、あわせて修正した。一覧全画面の 1.5 倍テストは ViewModel＋DB＋同期スタックが必要なため対象外（A3 と同じ理由）

### `v1.6 (Build 13)` — 2026-12-01

Android UI 改善 Batch A3（文言・フィードバック）:

- ゴミ箱移動の完了通知に「元に戻す」導線: 一覧の単品移動・一括移動を Toast から画面内通知（Snackbar）に変え、アクションから既存の復元処理をその場で呼ぶ。詳細画面の移動は直後に画面遷移するため従来どおり Toast（確認ダイアログで復元可能性を明示済み）
- 失敗の返し先を発生場所に寄せた: PC連携の同期失敗は既存の Snackbar 受け皿で「再試行」つき表示（同期開始処理を一本化して再試行と共用）、QR 読取エラーと通知許可の案内も同じ受け皿へ。一覧の同期詳細ダイアログ内の再試行結果は、ダイアログ内の一行表示に変更（背後の Snackbar には流さない）
- 編集画面: Muse 送信エラーは Snackbar＋「再送する」（送信ダイアログを開き直す。写真の選択状態は失敗時に保持される）、保存エラーとカメラ起動 URI 作成失敗は Snackbar（長め表示）、送信前ガイダンス 3 件（保存してから送る等）も Snackbar へ。編集画面に Snackbar の受け皿を追加
- ダイアログ内発生の失敗はダイアログ内表示: 写真プレビューの原本取得失敗、カメラ撮影の失敗 2 件（保存先ファイル作成・撮影そのもの）
- 文言の明確化（復元手段のない削除のみ）: 設定のプリセット削除・テンプレート削除、写真プレビューの写真削除の確認文に「元に戻せません」を追加。ゴミ箱の完全削除は既に明記済みのため変更なし
- 据え置き（判断理由を台帳に記録）: アプリ層（ViewModel）の ZIP/CSV・共有の失敗は画面の受け皿を持たないため Toast のまま。編集の「空写真を除外して保存」は直後に保存成功で画面遷移するため Snackbar では見えず Toast のまま。標準カメラの長い案内は外部カメラ起動中に表示されるため Toast のまま。MainActivity の Muse 操作メッセージは既存の一回限り通知チャンネルのため変更なし
- テストについて: 画面単位の Snackbar 遷移はフル画面コンポーズ（ViewModel＋DB＋同期スタック）が必要なため対象外とし、部品単位で検証できる範囲（同期詳細ダイアログの再試行表示と呼び出し、写真プレビューの原本取得エラー表示）の Robolectric テスト `A3FeedbackUiTest` を追加した
- CI 修正（同梱）: Build 12 の CI #89 は `A2SemanticsUiTest` のコンパイルエラーで失敗した（レビューで指定した `assertTouchWidthIsAtLeast` / `assertTouchHeightIsAtLeast` が本プロジェクトの ui-test 版に存在しない）。タッチ境界（`touchBoundsInRoot`）を密度換算して 48dp 以上を直接検証する形に置き換えた。アプリ本体の変更はなし

### `v1.6 (Build 12)` — 2026-12-01

Android UI 改善 Batch A2（操作・a11y 基礎）:

- 選択状態の意味付け: 商品カード（一覧の選択モード）、編集画面の写真グリッド、売上集計の期間トグル、まとめ買い選択トグルに semantics の `selected` を付与（従来は色・枠線のみ）
- カスタム clickable の役割と名前: 同期バッジとカメラのシャッター、写真の削除・加工取消のタップ領域に Role.Button とクリックラベルを付与。商品カードと写真グリッドのタップ対象に名前（商品写真 n 等）を付与
- タップ領域: 一覧の小さいアイコンボタン 2 件（38dp 指定）を取り除き、標準 IconButton のタップ領域（48dp）に委ねた。密集箇所（写真グリッド等）の配置変更を伴う領域拡大は Batch A4 へ送る（計画どおり）
- アイコン単独操作の名前は総点検の結果、不足なし（null 指定は全てテキスト併記の装飾アイコンだった）
- A0 棚卸しの訂正: パーレンなし `.clickable { }` 形式を見落としており、カスタム clickable は 5 か所ではなく実際は約 27 か所だった。本バッチでは主要導線（一覧・編集・カメラ）の意味付け対象に絞って是正し、残り（詳細・ゴミ箱・ダイアログ内）は各バッチの対象画面で扱う
- 検証: Robolectric UI テスト `A2SemanticsUiTest` を追加（カードの selected、同期バッジのクリックラベルと 48dp）
- Gemini Hydrogen コードレビュー（API 直送）: 第 1 回は高 2・中 2・低 2 — (1) [高] テストが存在しない `SemanticsProperties.OnClickLabel` を参照（クリックラベルは `SemanticsActions.OnClick` の label に格納される）(2) [高] 同期バッジの 48dp 検証は boundsInRoot でなくタッチ境界で見るべき (3) [中] 写真グリッドの名前が親子で重複 (4) [中] トグルの背景円が 48dp に膨らみリップルとずれる (5)(6) [低] Role/ラベルの粒度統一と削除ボタンの名前の寄せ先。全件コードで検証し正当と判断して修正（テストのマッチャーとタッチ境界検証への変更、名前はタップ対象側へ一本化し内側は null、トグル背景は `iconButtonColors` の containerColor へ、期間トグルに Role.RadioButton、写真グリッドにクリックラベル追加）。第 2 回は import 不足 1 件（高）のみ → 追加。第 3 回は**指摘なし**で確定
- **push 承認待ち（陛下の承認後に 1 回だけ push）**

### `v1.6 (Build 11)` — 2026-12-01

Android UI 改善 Batch A1（テーマの土台）:

- アプリ独自の役割定義を新設（`ui/theme/AppRoles.kt`）: 文字の役割 7 種（タイトル / 本文 / 本文下限 12sp / 補助 11sp / バッジ / 数値 tnum / カメラ HUD）と、意味色（商品ステータス・Muse ラベル・同期状態・バッジ対・出品前チェック重大色・利益色・情報アクセント）をライト/ダークの組で定義
- `MaterialTheme.typography` の標準スロットは変更しない（標準部品と未指定テキストへの一斉影響を回避）。意味色の供給は `Theme.kt` 経由の CompositionLocal で行い、テーマ切替・テストのダーク差し替えに追従させる
- 本バッチは定義と供給の仕組みのみで、既存画面の見た目は無変更（画面側の移行は Batch A4/A5）。チップ背景色は両テーマ同値を初期値とし、A5 で実測して必要なら分ける
- 計画: ローカル計画書 `PLAN_UI_SKILLS_ANDROID.md`（Hydrogen 計画レビュー 3 ラウンドで合意済み）。Batch A0 棚卸し完了済み
- Gemini Hydrogen コードレビュー（API 直送、2026-12-01 夕方）: 午前〜昼は全キー 503 混雑で未実施だったが、17:20 の再試行で 6 回目（3 本目キー）に通過。第 1 回は高 1・低 2 — (1) [高] `AppRolesTest` の `Color.value` ビット演算が誤り（sRGB は ARGB を上位 32bit に格納するため `and 0xFFFFFFFF` は常に 0 でテスト必敗。Compose 公式の符号化表で検証済み）(2) [低] `@Immutable` 未付与 (3) [低] ライト値の一致テストが 6 色のみ。3 件ともコードで検証し正当と判断して修正（Color 同士の比較へ変更＋全 31 色を網羅、両 data class に `@Immutable` 付与）。再レビュー（第 2 回）は**指摘なし**で確定。バージョン 4 か所（gradle 1611 / dashboard.html / WebDashboardHtml.kt / node テスト期待値）は Build 11 で統一済み、node テストも通過
- **push 承認待ち（陛下の承認後に 1 回だけ push）**

### `v1.6 (Build 10)` — 2026-11-30

UI 改善 Batch 5（モーション）:

- モーダルの入場アニメーション: 全ダイアログ（role='dialog'）に 150ms のフェードイン、中央配置カード型モーダルには 180ms のわずかな拡大（scale 0.98→1）を CSS keyframes で付与。表示切替（hidden 解除）で自動再生されるため JS の開閉処理は無変更。退場は従来どおり即時（display 切替の性質上、退場アニメーションは全閉鎖経路への遅延挿入が必要になるため対象外とした）
- トースト: 入場 300ms は維持し、退場のみ 150ms に短縮（非表示化のタイミングで transitionDuration をインライン指定し、再表示時に復元）。テストで固定されているクラス名（translate-y-20 / opacity-0）と _hideTimer 方式は変更なし
- prefers-reduced-motion 対応: OS の「動きを減らす」設定時にアニメーション・transition を実質無効化する全体ゲートを新設

### `v1.6 (Build 9)` — 2026-11-30

UI 改善 Batch 4 のレビュー修正（Hydrogen レビュー: 高 2・中 2・低 1、全件をコードで検証のうえ修正）:

- 暗背景上の slate-500 化の取りこぼし是正: クリーンアップモーダルの暗ヘッダー（bg-slate-900）の補助文と閉じるボタンを slate-300 へ、フローティング一括操作バー（bg-slate-900/95）の「選択クリア」と「まとめる」無効時文字を slate-300 へ（Batch 4 の一括置換で明背景前提の 500 に倒れ、暗背景で悪化していた箇所）
- Claude ジョブの「手動へ」ボタン: bg-orange-500（白文字 2.80:1）hover で明る化 → bg-orange-700 / hover 800 に是正
- hover で明るくなる実色ボタンの残存を全件是正: 一括編集（indigo 600→hover 700）、まとめる（purple 600→hover 700）、フォルダを開く（indigo 700→hover 800）、ジョブ確認（violet 600→hover 700）
- ステータス選択チップの枠色を背景に合わせて 700 に統一（DRAFT_DONE の teal、LISTED の emerald）

### `v1.6 (Build 8)` — 2026-11-30

UI 改善 Batch 4（色＋UI 仕上げ）:

- コントラスト是正（Batch 0 の実測表に基づく）: 白背景の slate-400 文字（2.56:1、38 件）を slate-500（4.76:1）へ。ただしライトボックス内の暗背景パネル上の 1 件は slate-300 へ振り替え（暗背景では slate-500 の方が下がるため）
- 白文字バッジ・ボタン: emerald-600（3.77）→ emerald-700（5.48）、teal-600（3.74）→ teal-700（5.47）、amber-600（3.19）→ amber-700（5.02。バッジ・ステータス・選択チップの枠色含む）
- 文字色: 利益等の emerald-600 文字 → emerald-700、amber-600 文字 → amber-700、rose-500 文字（3.67）→ rose-600、amber-500 アイコン（2.99）→ amber-600
- hover 方向の統一: 実色ボタンは全て「hover で 1 段暗く」に統一（従来は emerald/teal/rose の一部が hover で明るくなり不揃いだった）。emerald/teal は hover 800、amber は hover 800、rose は hover 700（rose-600 基準）
- 意味色トークンの整合: Batch 1 で置いた CSS 変数（--color-success=emerald-700 / --color-warning=amber-700 / --color-error=rose-600）と、今回是正した Tailwind 側の意味色が一致することを確認（変数側は元々是正後の色を指していた）

### `v1.6 (Build 7)` — 2026-11-30

UI 改善 Batch 3（レイアウト＋タイポグラフィ）:

- ヘッダー: 幅 559px 以下（PC の分割ウィンドウ表示やズーム時）では高さ固定を解除して折り返し、絞り込み・検索・接続状態の行が全幅で表示されるようにした（従来は固定幅要素が潰れて横にはみ出していた）。絞り込みのチップ／プルダウン切替（§51）や構造は変更なし
- 数字表示: `body` に tabular-nums を適用し、価格・件数・統計などの桁幅を固定（3 秒ポーリング更新時の桁揺れ防止）
- 最小文字サイズ: 9px（18 件）と 10px（93 件）の極小文字を全て 11px に引き上げ（写真上のバッジ・ファイル名・文字数カウント・各種ラベル等）
- 切り捨て対策: 動的に差し替わる省略表示ラベル（ビューア題名・ライトボックス題名・参考画像プレビュー名・写真ゴミ箱プレビュー題名）に全文の title 属性を連動させ、ホバーで全文を確認可能に
- ビューアの操作ヒント文（チェックボックスの案内）を狭幅でも常時表示に変更（従来は sm 未満で消え、Muse 送信が無効な理由が分からなかった）
- モーダル内のスクロール領域に overscroll-behavior: contain を適用し、背景ページへのスクロール伝播を防止

### `v1.6 (Build 6)` — 2026-11-30

UI 改善 Batch 2b（確認の画面内化）:

- `confirm()` 全 19 件を画面内ダイアログ `showConfirm()`（Promise 返却、呼び出し元は `await`）へ置換。対象は破壊系・状態変更系の全件（完全削除・ゴミ箱を空に・クリーンアップ実行・写真削除・参考画像削除・プリセット/テンプレート削除・ゴミ箱移動・まとめ解除・ジョブ取消・サーバー再起動・Muse 送信確認 ×2 ほか）
- ダイアログは専用モーダル（`confirm-modal`）で表示し、破壊系は実行ボタンを赤系＋具体的なラベル（「完全に削除する」等）、それ以外は通常色＋動作ラベル（「送信する」「ゴミ箱へ移動する」等）
- 同時に複数呼ばれた場合は直列化して 1 つずつ表示（二重表示・二重実行の防止）。Escape と背景クリックはキャンセル扱い。フォーカス管理（Batch 1 の仕組み）にも登録し、開いたらダイアログ内へ・閉じたら元の要素へ復帰、初期フォーカスは「キャンセル」（誤実行防止）
- 呼び出し元 19 関数はすべて元から `async` で、`if (!confirm(...)) return;` の形が統一されていたため、制御フローの変更は `await` 追加のみ

### `v1.6 (Build 5)` — 2026-11-30

UI 改善 Batch 2a（通知の画面内化）:

- `alert()` 全 48 件を画面内通知へ置換: エラー/バリデーション 46 件は共通ヘルパー `notifyError`、完了通知 2 件（サーバー再起動の送信完了=常駐表示、クリーンアップ完了）は `notifyInfo`。通知は右下のスタック表示（同一文は重複させず件数表示で集約、表示は最新 3 件まで、自動消去 8 秒、閉じるボタン付き）
- 文言の是正: `(Status` のコロン欠け 4 件を `(Status:` に統一
- 読み込み失敗の可視化: 商品データの取得失敗時にエラーパネル＋「再読み込み」ボタンを表示し、成功時に自動で消す（従来は無言で空表示だった）
- 空状態の分岐: 商品未登録時（登録方法の案内）、ゴミ箱が空のとき、全件がゴミ箱に入っているとき、検索・絞り込みで 0 件のとき（条件変更の案内）の 4 通りに文言を分けた

### `v1.6 (Build 4)` — 2026-11-30
- **PC ダッシュボード UI 改善 Batch 1（操作の基礎）**（計画: [PLAN_UI_SKILLS_DASHBOARD.md](PLAN_UI_SKILLS_DASHBOARD.md)、Batch 0 棚卸しに基づく）:
  - 土台: `<style>` に CSS 変数の枠組み（フォーカス色・意味色・通知/確認 UI の土台）を新設し、`:focus-visible` の全体ルール、ボタンのリセット用クラス、スキップリンクを追加。トーストに `role="status"` を付与（クラス名・タイマー変数は既存テストの固定条件を維持）。
  - キーボード到達性: 写真追加ドロップゾーン ×3（Enter/Space 対応）、参考画像ピッカー/写真ゴミ箱グリッド（同）、テンプレート名とジョブタイトルのボタン化、参考画像管理グリッドのボタン化、編集モーダル写真のキーボード原寸表示。
  - モーダル: 全 15 件に `role="dialog"` / `aria-modal` / `aria-label` を付与。閉じるボタン 16 件に `aria-label="閉じる"`。Escape の一元化（従来 7 件のみ対応だった残り 8 件も閉じられるように）。フォーカス管理を追加（開いたらモーダル内へ移動、閉じたら元の要素へ復帰、Tab はモーダル内に留める。MutationObserver 方式で既存の開閉関数には不干渉）。
  - ラベル: 未関連だった入力 47 件を解消（既存ラベルへの `for` 付与 24 件、ラベル新設 3 件＋見出しの label 化 1 件、補助コントロールへの `aria-label` 付与）。未関連は 0 件になった。
  - バージョン表記を 4 か所同時更新。既存 node テスト 3 本（13+5+3 件）は全件合格をローカルで確認済み。

### `v1.6 (Build 3)` — 2026-11-27
- **商品カード警告の実情対応（タイトル65文字化＋写真枚数警告の撤廃）**:
  - タイトル長警告の閾値を 40 → **65**（Yahoo!フリマの現行制限）に変更。PCダッシュボード（警告判定・カード表示・入力カウンタ・3フォームのラベル／初期表示）と Android アプリ（`ListingValidationBanner.kt`）の両側。警告文言は両側とも「Yahoo!フリマ上限 65文字超過」に統一した。
  - 写真枚数の警告（10枚超過）を両側とも削除した（元々ハードキャップは無く警告のみ。保管から選んで出品する運用のため）。「写真 0枚」の警告は存続。
  - バージョン表記を 4 か所同時更新（`app/build.gradle.kts` / `tools/web/dashboard.html` / `WebDashboardHtml.kt` / バージョン一致検証テスト）。
  - **新運用の初回テスト**: Muse 実装 → Gemini API（gemini-4-hydrogen）へ差分を直接送ってレビュー → Muse が検証、のループで実施。レビューは 1 往復で指摘ゼロ（503 混雑のため再試行 2 回を要した）。中間 push なし、push は最終形で 1 回のみ。

### `v1.6 (Build 2)` — 2026-11-27
- **母艦サーバー再起動機能 ＆ セキュリティ強化**:
  - `FurimaServerNative.Core.cs` / `TunnelQrForm.cs` / `tools/web/dashboard.html` に、WinForms ボタン・トレイメニュー・Web 管理画面（`POST /api/server/restart`）からの再起動機能を追加（`--wait-pid=` で旧プロセス終了待機後に 8080 再確保）。
  - `TunnelQrForm.cs` に 25 秒無通信時の待機表示復帰タイマーとトンネル発行中表示を追加。
  - レビュー指摘対応として `POST /api/server/restart` を `HasForwardedHeaders(req)` 拒否＋ループバック限定の PC ローカル専用へ厳格化し、`TunnelQrForm.cs` の未使用 `SetTunnelIssuing()` 削除と `StringFormat` の `using` 復元を実施。
  - 冗長化していた `PROGRESS.md` を現行構成・規則継承のまま整理し、全バージョン表記を **`v1.6 (Build 2)` (`1602`)** へ統一。

### `v1.6 (Build 1)` — 2026-11-25〜26
- **Muse 自動巡回の拾い漏れ・到達性修正（[PLAN_PATROL_RELIABILITY_FIX.md](PLAN_PATROL_RELIABILITY_FIX.md) / Phase P1〜P5 ＋ レビュー是正）**:
  - **P1**: 監視コンタクト（`lastClaudeWatchContactAt`、メモリ）と実巡回コンタクト（`lastClaudePatrolContactAt`、`store.json` 30秒間引き保存）を分離記録し、ダッシュボード表示と `trustedMuseIp` 未設定警告を追加。
  - **P2**: サーバー起動時自動ウェイク（実行可能ジョブ存在時のみリビジョン更新）と「巡回を起こし直す」ボタン（`POST /api/claude/wake`）を追加。
  - **P3**: 案B（`approval_pending` / `approved` の自動待機落ち完全廃止）を確定し、`processing` はサーバー再起動時の期限延長なし（`ClaudeDelivery.cs` の通常処理中 1 枚ごと +30 分スライディング延長は維持）＋期限切れ時は `waiting` へ戻さず `done` / `done_with_errors` で終端停止へ統一。
  - **P4 / P5**: `/api/claude/revision` へ `executableCount` / `serverBootId` を同梱。`TryStartHttpListener` の待ち受けモード（`all` / `localhost`）可視化と既定ポート 8080 の 300ms×5 回リトライを実装。
  - **レビュー是正**: `wakeClaudePatrol()` の `lastKnownClaudeRevision` 先行上書きを除去し、`SyncStore._lastClaudePatrolPersistMs` を `Initialize()` / `SetSyncDirForTest()` で初期化。

### 全体コードレビュー ＆ 安定化・モノリス分割（[REVIEW_FULL_CODEBASE_AUDIT.md](REVIEW_FULL_CODEBASE_AUDIT.md) / Phase A〜D）— 2026-11-24〜25
- **Phase A（クラッシュ・データ保全・セキュリティ）**: `HandleRequest` 外側例外捕捉、PC 全 JSON ストアのアトミック保存＋`.bak` 復旧、`lockObj` 外参照の解消、`LocalWebServer.kt` 認証コード必須化・同一オリジン CORS・パストラバーサル防止、`WebDashboardHtml.kt` XSS 対策、まとめ買い検証強化。
- **Phase B（軽量化・ロック競合解消）**: 写真配信ロック縮小＋ETag/304、状態監視ポーリングの I/O キャッシュ化、Android 側 4 秒二重ポーリング統合、`PROFIT_DESC` 再計算修正、`CancellationException` 再スロー、Main スレッド `File.exists()` 排除。
- **Phase C（UI/UX 不具合是正・§51〜§52）**: `ItemEditScreen` 状態退避＋一時写真掃除、他画面でのバックグラウンド同期追従、PC 管理画面のヘッダ 1 行化・モーダルスクロール枠分離・トースト最前面化（`z-[200]`）・ドラッグアウト誤クローズ防止（`bindSafeBackdropClose`）。
- **Phase D（モノリス分割・リポ整理・テスト拡充）**: 追跡バイナリ／未使用 Vite テンプレート整理、過去ドキュメントの `docs/archive/` 退避、C# サーバー 9 分割＆ `FurimaSyncNative` 近代化＆ `FurimaServerTests.cs` 導入、Android データ層／ViewModel／UI 分割＆ Robolectric UI テスト追加。

### 過去バージョン実績サマリ（詳細は `docs/archive/` 参照）
- **`v1.5 (Build 18〜20)`**: タップ順送信統一・PC ライトボックス Muse チェック（6-14 / Build 18）、参考画像コレクション機能（6-13 / Build 19）、番号スタンプ任意選択（6-15 / Build 20）。
- **`v1.4 (Build 14〜17)`**: 手動/待機/巡回キュー・即時実行・加工ラベル連動（6-8〜6-10 / Build 14〜16）、空 MD5 ゴースト遮断・画面オフ同期耐性強化・救済削除（Build 17）。
- **`v1.0〜v1.3 (Build 1〜13)`**: 母艦 PC マスターサーバー構成・MD5 差分同期・CameraX 撮影・まとめ機能・「Muse に送る」パイプライン基盤・ミューズカラム構築。

---

## 4. ドキュメント索引 ＆ バックログメモ

- **現行計画・監査ドキュメント**:
  - [PLAN_PATROL_RELIABILITY_FIX.md](PLAN_PATROL_RELIABILITY_FIX.md)（巡回信頼性修正計画）
  - [REVIEW_FULL_CODEBASE_AUDIT.md](REVIEW_FULL_CODEBASE_AUDIT.md)（全体コードレビュー報告書 ＆ Phase A〜D 完了記録）
- **アーカイブ（完了済み計画・レビュー・旧ログ）**: [`docs/archive/`](docs/archive/)
  - `PROGRESS_ARCHIVE_PHASE1.md`, `PROGRESS_ARCHIVE_PHASE2.md`, `PROGRESS_ARCHIVE_PHASE3-5.md`
  - `PLAN_CLAUDE_SEND_PHASE5.md`, `PLAN_CLAUDE_SEND_PHASE6.md`, `PLAN_PHOTO_SYNC_INTEGRITY_FIX.md`, `PLAN_SYNC_STATUS_AND_MEMORY.md`, `PLAN_CAMERA_AND_PREVIEW_FIX.md` 他
  - `REVIEW_CLAUDE_SEND_PHASE5.md`, `REVIEW_CLAUDE_SEND_PHASE6.md`, `REVIEW_PROGRESS_PHASE6.md`
- **今後の参考メモ（急ぎではないバックログ）**:
  - **Android タブレット・折りたたみ端末対応（Play ストア `targetSdk 36` 見据え）**: 向き固定はすでに無いため基礎はあるが、将来的に `selectedTab` 等の `rememberSaveable` 化、`GridCells.Adaptive`、最大幅制限（`widthIn`）・`NavigationRail` 対応、`CameraXCaptureDialog` 横画面調整が候補。
  - **超大規模データ時（商品千件超）の最適化**: `items_data.json` の遅延フラッシュ／インデント省略化、PC 一覧検索のデバウンス・ページング導入。
