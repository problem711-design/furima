# 実装計画書: 売上ダッシュボード強化・売却日編集/CSV突合・ストア別/複数出品管理・確定申告CSV

- 起案日: 2026-12-17
- 状態: **計画のみ・未実装**（ユーザー承認後に Phase 1 から順次実装）
- 基準コミット: `cd5b699` (`origin/main`)
- 対象コンポーネント:
  - Android アプリ (`app/src/main/java/com/example/myapplication/...`)
  - PC サーバー (`tools/SyncStore.cs`, `tools/FurimaServerNative.*.cs`)
  - PC Web ダッシュボード (`tools/web/dashboard.html`)
  - テスト (`app/src/test/...`, `tools/tests/...`)
- 対象外（ビルド破壊防止の最小対応のみ）:
  - 緊急ローカル Web UI (`WebDashboardHtml.kt` / `LocalWebServer.kt` の既存UI構造変更は対象外。ただし `ItemEntity` コンストラクタ変更や `LocalItemDto` シリアライズでコンパイルが通ることだけは保証する)
  - 画像エディタ (`tools/web/editor.html`)、Tailscale 許可リスト (`FurimaServerNative.Auth.cs`)

---

## 0. 目的とユーザー決定事項（仕様の前提）

本計画は以下の 3 大要件を、矛盾や取り違えなく段階的に実装するための設計書である。

1. **売上ダッシュボード & CSV エクスポートの強化（業務・確定申告対応）**
   - 期間指定（今週・今月・先月・今年・去年・全期間・任意開始〜終了日）および月別推移表示。
   - **「`SOLD`（売却済み）のみ」と「`SOLD + SHIPPING`（発送準備中含む）」の切り替え式**。
   - 商品カードの **キーワード検索とダッシュボード集計の連動**（ステータス絞り込みではなく検索ワード・期間・ストアと連動）。
   - **仕入れ原価 (`costPrice`)** を項目として追加（当面は全品 `0` で入力任意。将来の個別原価計上に備える）。
   - 既存の管理用18列 CSV を壊さずに、**確定申告向け売上台帳 CSV** を別途出力可能にする。
2. **売却日の手動再登録 ＋ Yahoo!フリマ等公式 CSV 突き合わせ**
   - Android・PC 双方の単体編集・一括編集で **売却日 (`soldAt`)・実績手数料 (`actualFeeCost`)・仕入れ原価 (`costPrice`)** を手動編集可能にする。
   - PC Web 上で Yahoo!フリマ出力 CSV（`saleslist_*.csv`、**Shift-JIS / CP932**）を読み込み、アプリ側商品と突き合わせて `soldAt` / `soldPrice` / `actualFeeCost` / `shippingCost` / `soldStore` / `externalOrderId` / `SOLD` を一括反映する。
3. **売却サイト別の集計 ＆ 複数ストア同時出品管理**
   - **別モーダルは新設せず**、既存の設定画面（PC: `settings-modal` / Android: `SettingsStorageScreen`）内の **プリセット管理にストア属性を付与して統合**する。
   - **「現在出品中のストア（複数選択可: `listedStores`）」** と **「実際に売れたストア（単一選択: `soldStore`）」** をデータ上明確に分離する。
   - ストア未選択・外部商品ID（`z732628626` 等）未入力であっても **一切のエラー・保存ブロックを出さない（完全任意）**。

---

## 1. 【必読】実装時の取り違え・矛盾防止ルール（注記集）

実装担当エージェントは、コード変更前に以下の 9 項目を必ず確認し、厳守すること。

### 注記 1: 利益計算式と「赤字（マイナス）丸め」の扱い
現行の `ItemEntity.getCalculatedProfit` および `dashboard.html` の `calcModalProfit` は `(basePrice - fee - shipping - expense).coerceAtLeast(0)` と 0 円クランプしている。しかし `costPrice`（仕入れ原価）や送料超過を含む業務・確定申告集計でマイナスを 0 円に潰すと帳簿合計が合わなくなる。
- **統一数式**:
  - `basePrice = if (isSoldFamilyStatus(status) && soldPrice > 0) soldPrice else price`
  - `effectiveFeeRate = if (useCustomSettings) feeRatePercent else defaultSettings.defaultFeeRatePercent`
  - `calculatedFee = (basePrice * effectiveFeeRate) / 100`
  - **`effectiveFee = actualFeeCost ?: calculatedFee`** （`actualFeeCost` が `null` でないときだけ実績円額を優先）
  - `effectiveShipping = if (useCustomSettings) shippingCost else defaultSettings.defaultShippingCost`
  - `effectiveExpense = if (useCustomSettings) expenseCost else defaultSettings.defaultExpenseCost`
  - **`grossProfitRaw = basePrice - effectiveFee - effectiveShipping - effectiveExpense`**（梱包費差引後・原価控除前）
  - **`netProfitRaw = grossProfitRaw - costPrice`**（原価控除後の純利益）
  - **`payoutEstimateRaw = basePrice - effectiveFee - effectiveShipping`**（サイト売上履歴の「売上/受取予定額」との突合用）
- **運用ルール**:
  - 既存のカード・一覧上の簡易利益表示 `getCalculatedProfit(settings)` は既存テストとの互換のため `grossProfitRaw.coerceAtLeast(0)`（または `costPrice > 0` を考慮せず従来互換、一覧赤字警告は別判定）を維持してもよいが、**ダッシュボード統計・確定申告 CSV は必ず `grossProfitRaw` / `netProfitRaw`（マイナスもそのまま加算・出力）を使用すること**。
  - `ItemEntity.getNetProfit(settings)` と `ItemEntity.getPayoutEstimate(settings)` のような明示的メソッドを新設し、計算を 1 箇所に集約する。

### 注記 2: `CsvExporterTest.kt`（既存 18 列 CSV 契約）を絶対に壊さない
`app/src/test/java/com/example/CsvExporterTest.kt` は `CsvExporter.generateCsvContent(...)` のヘッダ先頭 `"ID,商品名,商品説明,ステータス,"` および数値列 `",4800,10,480,450,100,3770,"` を厳密に検証している。
- **対策**: 既存の `CsvExporter.generateCsvContent(...)` と PC 側 `downloadPcCsv()` の既存列構造は維持し、確定申告向け出力は **別関数** として実装する:
  - Android: `CsvExporter.generateTaxCsvContent(itemsWithPhotos, defaultSettings, includeShipping)` + `exportAndShareTaxCsv(...)`
  - PC Web: `downloadTaxCsv()`
- さらに両者の「対象行抽出ルール」を揃えること（Android `SalesAnalysisScreen` / `CsvExporter` に渡すリストも PC 側も、**確定申告 CSV では `deletedAt != null`（ゴミ箱）と `status == "MERGED"` / `mergedParentId > 0`（まとめ子商品）を必ず除外**する）。

### 注記 3: `soldAt` および新フィールドの同期競合（Last-Write-Wins の徹底）
現行の `ServerItemMergeEngine.kt` (`L282-286`: `serverSoldAt ?: existing.item.soldAt`) と `FurimaServerNative.Sync.cs` (`L272`: `phoneSoldAt > 0 ? phoneSoldAt : existingSoldAt`) は、片方が手動で `soldAt` を別の過去日に直した際、古い側で上書きされ得る。
- **統一ルール**:
  - `ServerItemMergeEngine.kt`（サーバーから Pull 時）: `existing != null` かつ `serverUpdatedAt >= existing.item.updatedAt`（または `existing.item.soldAt == null`）なら `serverSoldAt` を採用する。なお `existing.item.isDirty == true` の商品は既存どおり保護される。
  - `FurimaServerNative.Sync.cs`（スマホから Push 受信時）: `existingItem != null` で `phoneUpdatedAt < existingUpdatedAt` の場合は、`soldAt` 等をスマホの古い値で巻き戻さない（`phoneUpdatedAt >= existingUpdatedAt` のときのみスマホ値 `phoneSoldAt` を優先）。もし `existingSoldAt > 0` かつ `phoneSoldAt == 0` なら `existingSoldAt` を維持する。
  - 同様に `listedStores`, `soldStore`, `costPrice`, `actualFeeCost`, `externalOrderId` も **`updatedAt` が新しい方を正とする**（ただし旧クライアント互換でキー自体が JSON に存在しない場合は既存値を維持し、空上書きしない）。

### 注記 4: `soldAt ?: createdAt` フォールバックを売上期間集計から撤廃する
現行 `ItemFilterSorter.kt:134` と `SalesAnalysisScreen.kt:132,180` は `soldAt ?: createdAt` を使っている。これを残すと、`soldAt` 漏れ商品が「出品日基準の月」に勝手に混入し、サイト明細とズレる原因になる。
- **ルール**:
  - ダッシュボード期間集計・月別集計・確定申告 CSV では **`soldAt != null` のみ期間判定し、`soldAt == null`（または `<= 0`）の売却系商品は「売却日未設定」件数として別枠警告表示**する（全期間表示や未設定フィルタでは確認可能）。
  - 一方、写真30日自動削除（`MaintenanceExportHelper.kt:215` / `SyncStore.cs`）および一覧ソート（`ItemFilterSorter.kt:79`）は安全のため既存の `soldAt ?: createdAt` / `soldAt ?: 0L` を維持する。

### 注記 5: 3 つの JSON シリアライザ（Moshi / Gson / Newtonsoft.Json）の型と null 安全
設定・商品データは以下 3 経路でシリアライズされる。フィールド名・型・デフォルト値を**文字単位で完全一致**させること。
1. Android Room 永続化設定: `DefaultSettingsManager.kt` (**Gson**) — `FeePreset` の新フィールドは Kotlin デフォルト値付きにする（既存 JSON 文字列にキーが無くても落ちないが、Gson はデシリアライズ時に Kotlin デフォルトコンストラクタを通さず `null` / `0` / `false` を入れることがあるため、`loadSettings()` 内で正規化ヘルパを通すこと！ **※Gson で `Boolean = true` のフィールドが旧 JSON に無いと `false` になる罠に注意**）。
2. Android 同期 DTO: `SyncDtos.kt` (**Moshi `@JsonClass(generateAdapter = true)`**) — すべての新フィールドに `@param:Json(name = "...")` とデフォルト値を付ける。
3. PC サーバー: `SyncStore.cs`, `FurimaServerNative.Items.cs`, `FurimaServerNative.Sync.cs` (**Newtonsoft.Json + `Dictionary<string, object>`**) — `item.ContainsKey(...)` と null チェックを必ず行い、`ParseIntSafe` / `ParseNullableIntSafe` を使う。

### 注記 6: 旧クライアント／既存プリセットとの互換（`isStore` の初期値設計）
注記 5 の Gson 罠を避けるため、`FeePreset` の新フィールド **`isStore` のデフォルト値は `true` ではなく、「ストア判定を明示フラグ `excludeFromStoreList: Boolean = false` にするか、あるいは既定プリセット遷移時に `storeId` の有無で正規化する」** 設計にする方が安全である。
- **推奨の安全設計（取り違えゼロ方式）**:
  - `FeePreset` / `FeePresetConfig` / `SyncFeePresetDto` に以下 4 項目を追加する（すべてプリミティブのゼロ値＝安全なデフォルトになる向きで定義する）：
    - `isStore: Boolean = false`（※初回マイグレーション時・`DefaultSettings.defaultPresets` では `yahoo_furima`, `mercari`, `rakuma` に `isStore = true`、`yupaket_mini` には `isStore = false`, `storeId = "yahoo_furima"` を設定。さらに `DefaultSettingsManager.loadSettings()` と `SyncStore` 読込時に **`presets` 内に `isStore == true` が 1 件も無い旧データの場合は、id が `"yahoo_furima" | "mercari" | "rakuma"`（または `"yupaket_mini"` 以外）を自動マイグレーションで `isStore = true` に補正**する）
    - `storeId: String = ""`（`isStore == true` の場合、空なら自身の `id` をストアIDとして扱う。配送方法プリセットが特定ストアに紐づく場合はそのストアの `id` を指定可）
    - `storeColor: String = ""`（例: `"#E11D48"`。空文字ならデフォルト色）
    - `csvFormatHint: String = ""`（例: `"yahoo_furima"`。空文字なら汎用/タイトル+金額突合）
  - この定義なら、旧 JSON が Gson/Moshi で読まれて `isStore=false, storeId=""` になっても、1 回の正規化関数 `normalizePresets(...)` で既存環境が壊れず「Yahoo!フリマ / メルカリ / 楽天ラクマ」が自動的にストアとして認識される。

### 注記 7: `dashboard.html` の単一 `<script>` 制約と既存テスト契約
`tools/tests/dashboard-ui-phase6-16.test.mjs` は以下を契約として検証している:
- `html.match(/<script>([\s\S]*?)<\/script>/)` で **最初の `<script>` ブロック 1 つ**を取り出して `new vm.Script(...)` で構文検査している。
  - **禁止**: `dashboard.html` 内に 2 個目の `<script>` タグを増やすこと、ES module 構文（`import`/`export`）を書くこと。すべての新規 JS 関数は既存の `<script>` ブロック内に記述すること。
- 既存 ID（`stat-listed-count`, `stat-sold-count`, `stat-total-sales`, `stat-total-profit`, `stat-profit-margin`, `stat-avg-price`, `stat-total-fee`, `stat-total-shipping`, `stat-total-expense`, `filter-select`, `filter-opt-all` 等）は消さないこと。

### 注記 8: 識別子（`externalOrderId`）とストア（`listedStores` / `soldStore`）は完全任意・エラー禁止
- `externalOrderId` は **必ず `String`**（数値型禁止、`z732628626` 等英数字混在があるため）。
- `externalOrderId`, `listedStores`, `soldStore`, `actualFeeCost`, `costPrice` がすべて空／未指定／0 でも、保存・一括編集・同期・集計・CSV 出力・外部 CSV 突き合わせで **バリデーションエラーを絶対に出さない**。

### 注記 9: `actualFeeCost`・まとめ商品・複製の整合性
- **非売却系へ戻したとき**（`SOLD` / `SHIPPING` → `LISTED` / `DRAFT` / `DRAFT_DONE`）：
  - `soldPrice = 0`, `soldAt = null`, `soldStore = ""`, **`actualFeeCost = null`**, **`externalOrderId = ""`** にクリアする（キャンセル後の再出品で前回実績手数料や取引IDが残る事故を防ぐ）。※`listedStores` と `costPrice` は残す。
- **プリセットを単体編集・一括編集で手動適用したとき**：
  - 料率・送料・経費をプリセット値で上書きする場合、`actualFeeCost = null` にリセットする（明示的に実績手数料欄を入力した場合はそちらを優先）。
- **複製（`duplicateItemForRelist` / `HandleDuplicateItem`）**：
  - 新規複製側は `soldPrice = 0`, `soldAt = null`, `soldStore = ""`, `actualFeeCost = null`, `externalOrderId = ""` にリセット。`listedStores`, `costPrice`, 費用プリセット設定は元商品から引き継ぐ。
- **まとめ出品（`mergeItems` / `HandleMergeItems`）**：
  - 親商品の `costPrice` 初期値 = 子商品の `costPrice` 合計。
  - 親商品の `listedStores` 初期値 = 子商品の `listedStores` の重複排除和集合（空なら空）。
  - 親商品の `soldStore`, `externalOrderId` は空、`actualFeeCost` は `null`（`asStatus` が売却系の場合のみ指定があれば設定）。
- **まとめ解除（`unmergeItem`）**：
  - 子商品を `LISTED` に戻す際、子商品自身の元の `costPrice`・`listedStores` は子レコードにそのまま残っているため追加処理不要。

---

## 2. データモデル・スキーマ仕様

### 2-1. `ItemEntity` / `SyncItemDto` / PC `itemsDb` 共通フィールド

| フィールド名 | Kotlin 型 | C# Dictionary 値 | デフォルト値 | 用途・制約 |
| --- | --- | --- | --- | --- |
| `listedStores` | `String` | `string` | `""` | 出品中ストアIDのカンマ区切り（例: `"yahoo_furima,mercari"`）。重複・空白除去・順序正規化して保存。完全任意。 |
| `soldStore` | `String` | `string` | `""` | 実際に成約した **単一** ストアID（例: `"yahoo_furima"`）。未売却時は `""`。未設定のまま売却済も許容。 |
| `costPrice` | `Int` | `int` | `0` | 仕入れ原価（円、`>= 0`）。未入力時は `0`。 |
| `actualFeeCost` | `Int?` | `int?` (`null` or `int`) | `null` | 実績販売手数料（円固定、`>= 0`）。キャンペーン無料=`0` や 1円端数差（例:`59`）を保持。`null` 時は従来通り `(basePrice * feeRatePercent) / 100`。 |
| `externalOrderId` | `String` | `string` | `""` | 外部サイトの商品ID/取引ID（例: `"z732628626"`）。完全任意・文字列。CSV 突き合わせの再マッチ防止に使用。 |

### 2-2. `FeePreset` / `SyncFeePresetDto` / `FeePresetConfig` 共通フィールド

| フィールド名 | Kotlin 型 | C# 型 | デフォルト値 | 用途 |
| --- | --- | --- | --- | --- |
| `id` | `String` | `string` | 既存通り | プリセット一意ID |
| `name` | `String` | `string` | 既存通り | 表示名 |
| `feeRatePercent` | `Int` | `int` | 既存通り | 標準手数料率 (%) |
| `shippingCost` | `Int` | `int` | 既存通り | 標準送料 (円) |
| `expenseCost` | `Int` | `int` | 既存通り | 標準梱包・資材費 (円) |
| **`isStore`** | `Boolean` | `bool` | `false`（正規化あり） | `true` なら「出品・成約ストア」選択肢に表示する |
| **`storeId`** | `String` | `string` | `""` | このプリセットが紐づくストアID。`isStore == true` かつ空なら自身の `id` とみなす。配送専用プリセット（例:`yupaket_mini`）は `isStore=false, storeId="yahoo_furima"` として紐付け可能 |
| **`storeColor`** | `String` | `string` | `""` | カード／集計バッジ用 Hex 色（例 `"#E11D48"`）。空時はフォールバックパレット使用 |
| **`csvFormatHint`** | `String` | `string` | `""` | CSV 突き合わせ用ヒント（`"yahoo_furima"` 等、空時は汎用） |

---

## 3. Phase 1: データ基盤・同期・ストア統合・手動/一括編集

### Step 1-1: Android Room DB & Settings モデル
1. **`app/src/main/java/com/example/myapplication/data/local/ItemEntity.kt`**
   - 上記 5 カラム（`listedStores`, `soldStore`, `costPrice`, `actualFeeCost`, `externalOrderId`）を末尾に追加。
   - ヘルパメソッド追加:
     - `fun getEffectiveFeeCost(defaultSettings: DefaultSettings): Int` → `actualFeeCost ?: ((basePrice * getEffectiveFeeRatePercent(defaultSettings)) / 100)`
     - `fun getGrossProfitRaw(defaultSettings: DefaultSettings): Int` → `basePrice - getEffectiveFeeCost(defaultSettings) - getEffectiveShippingCost(defaultSettings) - getEffectiveExpenseCost(defaultSettings)`
     - `fun getNetProfitRaw(defaultSettings: DefaultSettings): Int` → `getGrossProfitRaw(defaultSettings) - costPrice`
     - `fun getPayoutEstimateRaw(defaultSettings: DefaultSettings): Int` → `basePrice - getEffectiveFeeCost(defaultSettings) - getEffectiveShippingCost(defaultSettings)`
     - `fun listedStoreList(): List<String>` → `listedStores.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()`
   - 既存 `getCalculatedProfit(defaultSettings)` は `getGrossProfitRaw(defaultSettings).coerceAtLeast(0)` とし、`actualFeeCost` 反映を全画面に一貫させる（`costPrice` を含めない理由：既存の出品時利益シミュレーションと既存テスト期待値を壊さないため。原価控除後は `getNetProfitRaw` を明示的に使う）。
2. **`app/src/main/java/com/example/myapplication/data/local/AppDatabase.kt`**
   - `@Database(..., version = 7, exportSchema = false)` へ更新。
   - `MIGRATION_6_7` を追加し、`addMigrations(MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)` に登録:
     ```sql
     ALTER TABLE items ADD COLUMN listedStores TEXT NOT NULL DEFAULT ''
     ALTER TABLE items ADD COLUMN soldStore TEXT NOT NULL DEFAULT ''
     ALTER TABLE items ADD COLUMN costPrice INTEGER NOT NULL DEFAULT 0
     ALTER TABLE items ADD COLUMN actualFeeCost INTEGER DEFAULT NULL
     ALTER TABLE items ADD COLUMN externalOrderId TEXT NOT NULL DEFAULT ''
     ```
3. **`app/src/main/java/com/example/myapplication/data/local/DefaultSettings.kt`**
   - `FeePreset` に `isStore: Boolean = false`, `storeId: String = ""`, `storeColor: String = ""`, `csvFormatHint: String = ""` を追加。
   - `defaultPresets` を更新:
     - `yahoo_furima`: `isStore = true, storeId = "yahoo_furima", storeColor = "#EF4444", csvFormatHint = "yahoo_furima"`
     - `mercari`: `isStore = true, storeId = "mercari", storeColor = "#DC2626"`
     - `rakuma`: `isStore = true, storeId = "rakuma", storeColor = "#2563EB"`
     - `yupaket_mini`: `isStore = false, storeId = "yahoo_furima"`
   - 正規化ヘルパ `fun normalizeFeePresets(presets: List<FeePreset>): List<FeePreset>` を追加:
     - `presets` 内に `isStore == true` が 0 件のとき（旧 JSON からの読み込み時）、`id != "yupaket_mini"` かつ `storeId.isBlank()` な既存プリセットを `isStore = true` に自動昇格させ、`storeId = p.id` を補う。
     - `DefaultSettings.storePresets()`（`isStore == true` 一覧）と `resolveStoreName(storeId)` を提供。
4. **`app/src/main/java/com/example/myapplication/data/DefaultSettingsManager.kt`**
   - `loadSettings()` および `updateSettings()` で `normalizeFeePresets(...)` を必ず通す。

### Step 1-2: 同期 DTO & Android Sync エンジン
1. **`app/src/main/java/com/example/myapplication/data/server/SyncDtos.kt`**
   - `SyncItemDto` に `listedStores: String = ""`, `soldStore: String = ""`, `costPrice: Int = 0`, `actualFeeCost: Int? = null`, `externalOrderId: String = ""` を追加。
   - `SyncFeePresetDto` に `isStore: Boolean = false`, `storeId: String = ""`, `storeColor: String = ""`, `csvFormatHint: String = ""` を追加。
   - `protocolVersion` は後方互換のため `4` のまま新フィールドを任意（デフォルト値付き）追加とする。
2. **`app/src/main/java/com/example/myapplication/data/server/PcServerTransport.kt`**
   - `toSyncSettingsDto` / `applyServerSettingsDto` で 4 フィールドをマッピングし、`applyServerSettingsDto` では `normalizeFeePresets` を通す。
3. **`app/src/main/java/com/example/myapplication/data/server/PcDeltaSyncUploader.kt`**
   - `SyncItemDto` 生成時に `listedStores`, `soldStore`, `costPrice`, `actualFeeCost`, `externalOrderId` を詰める。
4. **`app/src/main/java/com/example/myapplication/data/server/ServerItemMergeEngine.kt`**
   - `mergeServerItemsFromJson` でサーバー JSON から 5 フィールドを取得（`has(...) && !isNull(...)` で旧サーバー互換）。
   - `existing != null` 時の競合解決（注記 3）:
     - `val serverIsNewerOrEqual = serverUpdatedAt >= existing.item.updatedAt`
     - `resolvedSoldAt = if (isSoldFamilyStatus(status)) { if (serverIsNewerOrEqual) (serverSoldAt ?: existing.item.soldAt) else (existing.item.soldAt ?: serverSoldAt) } else null`
     - 新規5フィールドも `obj.has(key)` がある場合かつ `serverIsNewerOrEqual` のときサーバー値、それ以外は `existing.item` 値を維持する。
     - `actualFeeCost` は `isSoldFamilyStatus(status)` が false なら `null` に正規化。

### Step 1-3: Android Repository & LocalWebServer
1. **`app/src/main/java/com/example/myapplication/data/FleaMarketRepository.kt`**
   - `saveItem(...)` に引数を追加（デフォルト値付きにして既存呼び出し互換を保ちつつ全呼び出し元から渡す）:
     - `soldAtOverride: Long? = null`（非nullかつ `> 0` のときその値を使う。null なら従来通り `existingItem?.soldAt ?: now`）
     - `listedStores: String? = null`（null なら既存値維持、新規ならアクティブストア `defaultSettings.value.activeStoreIdOrPreset()`）
     - `soldStore: String? = null`
     - `costPrice: Int? = null`
     - `actualFeeCost: Int? = null` / `updateActualFeeCost: Boolean = false`（注：`null` を明示的にリセットしたい場合と未指定を区別するため `updateActualFeeCost` または明示渡しにする）
     - `externalOrderId: String? = null`
   - `updateItemStatus(...)`: ステータス変更で `SOLD`/`SHIPPING` に入る際、`listedStores` が 1 件だけで `soldStore` が空なら自動的にその 1 件を `soldStore` にセットする。非売却系へ戻す場合は注記 9 に従い `soldStore = ""`, `actualFeeCost = null`, `externalOrderId = ""` にリセット。
   - オーバーロードまたは新メソッド `updateItemStatusWithStore(item, newStatus, soldStore)` を追加（2ストア以上出品中の成約ダイアログ用）。
   - `duplicateItemForRelist(...)`: 注記 9 のとおり、`listedStores` と `costPrice` を引き継ぎ、`soldStore = ""`, `actualFeeCost = null`, `externalOrderId = ""`, `soldAt = null`, `soldPrice = 0` で複製。
2. **`app/src/main/java/com/example/myapplication/data/TrashAndMergeRepository.kt`**
   - `BatchEditSpec` に以下を追加:
     - `soldAtMillis: Long? = null`（`enableSoldAt = true` 時、売却系アイテムのみへ反映）
     - `listedStores: String? = null`（`enableListedStores = true` 時反映）
     - `soldStore: String? = null`（`enableSoldStore = true` 時、売却系アイテムのみへ反映）
     - `costPrice: Int? = null`（`enableCostPrice = true` 時反映）
   - `batchUpdateItems(...)`: 既存一括更新ロジックに上記を反映。`applyCostPreset = true` 時は `actualFeeCost = null` にリセット。非売却系へ変更された商品は `soldStore = ""`, `actualFeeCost = null`, `externalOrderId = ""` をクリア。
   - `mergeItems(...)`: 注記 9 のとおり、子商品の `costPrice` 合計と `listedStores` 和集合を親に引き継ぐ。
3. **`app/src/main/java/com/example/myapplication/data/server/LocalWebServer.kt`**
   - `LocalItemDto` 等が `ItemEntity` から読む箇所でコンパイル・既存動作が崩れないこと（`actualFeeCost` があれば `getEffectiveFeeCost` で利益計算させるだけで十分）。

### Step 1-4: PC C# サーバー層 (`tools/`)
1. **`tools/SyncStore.cs`**
   - `FeePresetConfig` に `isStore`, `storeId`, `storeColor`, `csvFormatHint` を追加、`CreateDefault()`・`Clone()`・読込後正規化（旧 `store.json` で `isStore` 全滅時に自動補正）を実装。
   - `StoreInfo` / `Item` の読み書きは既存の `Dictionary<string, object>` ベースなので、`LoadItemsDbFromDisk` で既存アイテムに新キーが無くても落ちないことを確認。
   - `DefaultSettingsConfig` 保存・比較（`SaveDefaultSettingsMonotonic`, `SaveDefaultSettingsIfNewer`）が `FeePresetConfig` の新4フィールドを欠落させないこと。
2. **`tools/FurimaServerNative.Items.cs`**
   - `ParseDefaultSettingsConfig(JObject)`: `FeePresetConfig` の `isStore`, `storeId`, `storeColor`, `csvFormatHint` をパース＋正規化。
   - `HandleCreateItem`: `listedStores`, `soldStore`, `costPrice`, `actualFeeCost`, `externalOrderId`, `soldAt`（任意指定があれば使用）を保存。利益計算は `actualFeeCost` 優先（`calcProfit = actualFeeCost ?? ((calcPrice * feeRate) / 100)`）。
   - `HandleUpdateItem`:
     - JSON に `soldAt` が明示送信され、`IsSoldFamily(status)` かつ `> 0` のときはその値で上書き（未送信・0以下なら従来通り `existingSoldAt > 0 ? existingSoldAt : nowMs`）。
     - `listedStores`, `soldStore`, `costPrice`, `actualFeeCost`, `externalOrderId` を受理・保存。
     - 注記 9 のルール通り、非売却系ステータスなら `soldPrice = 0`, `soldAt = null`, `soldStore = ""`, `actualFeeCost = null`, `externalOrderId = ""` に正規化。
     - `actualFeeCost` を考慮して `profit` を再計算して格納。
   - `HandleBatchUpdateItems`:
     - `soldAt`（任意、指定されたら売却系対象に適用）、`listedStores`（`applyListedStores` フラグ時）、`soldStore`（`applySoldStore` フラグ時）、`costPrice`（`applyCostPrice` フラグ時）を追加。
     - `applyCostPreset == true` の場合は `actualFeeCost = null` にクリア。
   - `HandleDuplicateItem` / `HandleMergeItems`:
     - Android 側（注記 9）と完全に同じルールで `costPrice` / `listedStores` / リセット項目を処理。
   - `商品情報_説明文.txt` の書き出しは既存形式を維持（破壊しない）。
3. **`tools/FurimaServerNative.Sync.cs`**
   - `HandleSyncItems` 内でアイテム受信時:
     - 5 フィールド（`listedStores`, `soldStore`, `costPrice`, `actualFeeCost`, `externalOrderId`）を辞書へ保存（受信 JSON にキーが無い旧スマホからの同期時は `existingItem` の値を保持）。
     - 注記 3 の `soldAt` 競合ルール：`existingItem != null && phoneUpdatedAt < existingUpdatedAt` なら `existingSoldAt` 優先、そうでなければ `phoneSoldAt > 0 ? phoneSoldAt : existingSoldAt`。
4. **`tools/FurimaServerNative.Core.cs`**
   - `GET /api/items` は `itemsDb` 辞書をそのままシリアライズしているため新フィールドも自動返却される。Phase 3 用に `POST /api/items/batch-reconcile` ルートを追加する（Phase 3 で詳細）。

### Step 1-5: 手動編集・ストア統合 UI（Android & PC Web）
1. **設定画面でのストア兼プリセット登録**
   - **PC Web (`tools/web/dashboard.html` — `#settings-modal`)**:
     - `#settings-presets-list` の各行に「ストアバッジ（例: `ストア`）」を表示。
     - プリセット追加/編集フォームに以下を追加:
       - チェックボックス `id='setting-preset-is-store'`（「出品・成約ストアとして使う」）
       - テキスト入力 `id='setting-preset-store-color'`（任意、色ピッカー `<input type='color'>` 連動）
       - セレクト `id='setting-preset-parent-store'`（`isStore` が OFF の配送プリセット時のみ任意で親ストア指定）
   - **Android (`SettingsStorageScreen.kt`)**:
     - プリセット追加・編集 `AlertDialog` に `Switch`（「出品・成約ストアとして使用」）と任意カラー選択チップを追加。
2. **商品編集・新規作成・一括編集**
   - **PC Web (`edit-modal` / `add-modal` / `batch-edit-modal`)**:
     - 「出品中のストア（複数選択チップ）」(`id='edit-listed-stores'`) と、売却系ステータス時に表示する以下を追加:
       - 「成約ストア（単一選択チップ/ドロップダウン）」(`id='edit-sold-store'`)
       - **「売却日」入力 (`<input type='datetime-local' id='edit-sold-at'>` または日付+時刻)** — 状態が `SOLD`/`SHIPPING` のとき表示・編集可。空欄のまま保存した場合は既存値（未設定なら現在時刻）になることを注記表示。
       - 「外部商品ID / 取引ID（任意）」(`id='edit-external-order-id'`)
       - 「実績手数料（円・空欄時は料率自動計算）」(`id='edit-actual-fee'`)
       - 「仕入れ原価（円・任意）」(`id='edit-cost-price'`)
     - プリセットチップをクリックした際、そのプリセットがストア（`isStore` または `storeId` 付き）なら:
       - `listedStores` にそのストアが未追加なら自動追加
       - 売却系ステータス中で `soldStore` が未選択なら自動選択
       - 手数料率・送料・経費を反映し、`actualFeeCost` 入力欄はクリア（`calcModalProfit` を再実行）
     - ステータスチップを `LISTED` 等から `SHIPPING`/`SOLD` に切り替えた際、`listedStores` に 2 件以上入っていて `soldStore` が空なら、成約ストア選択を促す（選択は任意で、未選択保存もエラーにしない）。
     - 一括編集モーダル (`batch-edit-modal`) に「売却日を変更」「出品ストアを変更」「成約ストアを変更」「仕入れ原価を変更」の個別 ON/OFF セクションを追加。
   - **Android (`ItemEditScreen.kt`, `ItemDetailScreen.kt`, `BatchEditDialog.kt`, `ItemQuickActionDialog.kt`, `FleaMarketViewModel.kt`)**:
     - `ItemEditScreen`:
       - `listedStores` 複数選択 `FilterChip` 群（ストアプリセット一覧から生成）
       - 売却系ステータス時: `DatePickerDialog`（Material 3 標準）による「売却日」変更ボタン＋時刻保持（当日/任意日付）、`soldStore` 単一選択 `FilterChip`、`actualFeeCost` 任意入力（空なら料率自動）、`externalOrderId` 任意入力、`costPrice` 任意入力。
       - プリセットチップ押下時、対応ストアを `listedStores` に自動追加し、`actualFeeCostText` をクリア。
     - `ItemQuickActionDialog` / `ItemListScreen`:
       - クイック操作で `SOLD` / `SHIPPING` に変更する際、`listedStores` が 2 件以上かつ `soldStore` が空の場合のみ「成約したストアを選択」ダイアログを挟む（0〜1 件なら即変更、1 件なら自動セット）。
     - `ItemDetailScreen`: 売却日・出品ストア・成約ストア・外部ID・原価（`> 0`時）・実績手数料（設定時）を表示。
     - `BatchEditDialog`: 「売却日」「出品ストア」「成約ストア」「原価」の一括変更オプションを追加。

---

## 4. Phase 2: 売上ダッシュボード強化・キーワード連動・確定申告 CSV

### Step 2-1: 共通集計ロジックと期間・キーワード・ストア連動
1. **PC Web (`tools/web/dashboard.html`)**
   - サイドバー「実績・売上分析」の上部にコンパクトなコントロールを追加:
     - **期間セレクト (`id='stat-range-select'`)**: `ALL_TIME`（全期間）/ `THIS_MONTH`（今月）/ `LAST_MONTH`（先月）/ `THIS_WEEK`（今週）/ `THIS_YEAR`（今年）/ `LAST_YEAR`（去年）/ `CUSTOM`（任意期間：開始日 `stat-date-from` 〜 終了日 `stat-date-to`）
     - **ストア絞り込み (`id='stat-store-select'`)**: `ALL`（全ストア）/ 登録済み各ストア / `__UNSET__`（未設定）
     - **対象ステータス切替 (`id='stat-include-shipping'`)**: チェックボックス「発送準備中 (`SHIPPING`) も売上に含める」（デフォルト ON で従来と一致、OFF にすれば `SOLD` のみ確定集計）
     - **検索キーワード連動 (`id='stat-link-search'`)**: デフォルト ON。`#search-input` に文字があるとき、`renderItems()` 末尾から `updateStats()` を呼び出し、**対象商品のタイトル・説明文（＋外部ID）が検索ワードに一致するものだけ**を集計対象にする。絞り込み中はサイドバーに **`🔍 "キーワード" で集計中`** バッジを表示し誤認を防止する（注：左側の `出品中` 等のステータスフィルタボタン `currentFilter` とは連動させない＝下書きタブを開いても売上 ¥0 にならない）。
   - **警告表示**: 選択条件内で売却系ステータスなのに `soldAt` が空（`<= 0`）の商品がある場合、**`⚠ 売却日未設定: X件`** ボタンを出し、クリックで未設定商品のみカード一覧に表示できるようにする。
   - **「月別・ストア別 詳細集計モーダル」 (`id='sales-breakdown-modal'`)**:
     - サイドバーに「📊 月別・サイト別集計表を開く」ボタンを設置。
     - モーダル内で以下 2 表を表示（すべて `tabular-nums`・マイナス赤字は赤字表示）:
       1. **月別サマリー表**（YYYY-MM ごと：件数 / 売上金額 / 販売手数料 / 送料 / 振込予定額＝売上−手数料−送料 / 梱包費 / 仕入れ原価 / 純利益 / 利益率）
       2. **ストア別集計表**（ストアごと：出品中件数 / 売却件数 / 売上 / 手数料 / 送料 / 振込予定額 / 梱包費 / 原価 / 純利益）
       3. さらに「月 × ストア」絞り込み選択で、特定ストアの特定月の明細行をその場で確認でき、サイト側の売上履歴と 1 円単位で突合可能。
   - **カード表示の拡張 (`renderItems()`)**:
     - 出品中カードに `listedStores` の色付きミニバッジを表示。
     - 売却済/発送準備中カードに `soldStore` バッジを表示（もし `listedStores` に `soldStore` 以外のストアが 2 つ以上残っている場合は **`他ストア取下げ確認`** の注意チップを表示）。
     - ストアフィルタ（ヘッダーまたは詳細絞り込みセレクト）を追加し、特定ストアの商品だけをカード一覧に抽出可能にする。

2. **Android (`ItemFilterSorter.kt`, `FleaMarketViewModel.kt`, `ItemListScreen.kt`, `SalesAnalysisScreen.kt`)**
   - `TimeRange` を拡張（`THIS_WEEK`, `THIS_MONTH`, `LAST_MONTH`, `THIS_YEAR`, `ALL_TIME`, `CUSTOM`）+ `customStartMs` / `customEndMs` 状態、`includeShippingInSales: Boolean = true`、`selectedStoreFilter: String = "ALL"`。
   - `ItemFilterSorter.matchesSearchQuery` 対象テキストに `item.externalOrderId` を追加。
   - `FleaMarketViewModel.periodSalesSummary`: `searchQuery` 連動トグルが ON のとき `matchesSearchQuery` を通して集計。
   - `SalesAnalysisScreen.kt`:
     - 期間チップ（横スクロール可）＋ 任意期間ピッカー、`SOLDのみ / 発送準備中含む` スイッチ、ストア別内訳カード、月別サマリーカード、キーワード連動インジケータ、`売却日未設定 X件` 警告カード（タップで編集候補表示または一覧へ戻る）を追加。
     - 注記 4 に従い `soldAt ?: createdAt` は使わず `soldAt != null` で期間集計する。

### Step 2-2: 確定申告向け売上台帳 CSV エクスポート
既存の管理用 CSV（`CsvExporter.generateCsvContent` / `downloadPcCsv()`）とは別に、以下仕様の **確定申告用 CSV** を追加する（Android `SalesAnalysisScreen` と PC サイドバーの両方に「確定申告用売上CSV出力」ボタンを設置）。

- **エンコード・改行・エスケープ**: UTF-8 BOM (`\uFEFF`) + CRLF (`\r\n`) + RFC4180 ダブルクォートエスケープ（Excel / やよい / freee / マネーフォワード / Googleスプレッドシート互換）。
- **出力対象と並び順**:
  - ゴミ箱（`deletedAt != null`）除外、まとめ子（`status == "MERGED" || mergedParentId > 0`）除外。
  - `SOLD`（および「発送準備中も含む」ON時は `SHIPPING`）のみ出力。
  - 現在画面で選択中の「期間」「ストア」「キーワード絞り込み」を反映するか「全期間の確定申告CSV」を選ぶダイアログ／トグルを用意（PC・Android共通で誤出力を防ぐ）。
  - 並び順：`soldAt` 昇順（`null` は末尾）→ `id` 昇順。
- **確定申告用 CSV 列構成（17列）**:
  1. `売却日` (`yyyy/MM/dd`、未設定時は `"未設定"`)
  2. `出品日` (`yyyy/MM/dd`)
  3. `管理ID` (`item.id`)
  4. `同期UUID` (`item.syncUuid`)
  5. `外部商品ID` (`item.externalOrderId`)
  6. `販売ストア` (`resolveStoreName(soldStore)`、未設定時は `"未設定"`)
  7. `品名` (`item.title`)
  8. `ステータス` (`売却済み` / `発送準備中`)
  9. `売上金額(税込)` (`basePrice`)
  10. `販売手数料` (`effectiveFee` — 実績手数料優先)
  11. `送料` (`effectiveShipping`)
  12. `振込対象額目安` (`basePrice - effectiveFee - effectiveShipping`)
  13. `梱包・資材経費` (`effectiveExpense`)
  14. `仕入れ原価` (`costPrice`)
  15. `差引純利益` (`basePrice - effectiveFee - effectiveShipping - effectiveExpense - costPrice` — マイナスもそのまま出力)
  16. `手数料計上区分` (`"実績固定"` if `actualFeeCost != null` else `"料率(${effectiveFeeRate}%)"`)
  17. `摘要・要確認メモ`（例：`"売却日未設定; 実売却額未入力(出品額流用); 販売ストア未設定; まとめ同梱: ..."` のように修正漏れ箇所を半角セミコロン区切りで自動出力）

---

## 5. Phase 3: Yahoo!フリマ等 公式 CSV 突き合わせ機能（PC Web ＋ C# API）

- 状態: **Phase 3 実装中（Build 10）**

### 実 CSV 形式（Yahoo!フリマ `saleslist_*.csv`、実ファイル検証済み）

- 列は **10 列**: `取扱内容,商品ID,取扱日,状態,売上,決済金額,落札システム利用料,販売手数料,送料,受取金額`（`落札システム利用料`・`受取金額` は通常 `"-"` で無視可）。
- 商品タイトル（`取扱内容`）の切り詰めは **42 文字**（旧記述の 40 文字は誤り）。
- **`売上` = 振込額 = `決済金額` − `販売手数料` − `送料`**（突き合わせ時の検算に使える。合わない行は要確認として扱える）。
- **`決済金額` が `soldPrice` の源泉**。`販売手数料` が `"-"` の行は手数料 **0 円**（`actualFeeCost = 0` として反映する。`null` ではない）。
- `状態 === '受取連絡待ち'` の行は決済金額・販売手数料・送料・受取金額が**全て `"-"`** で、`売上` 欄に価格が入る（確定前。`soldPrice` の源泉にはしない）。
- 行末の末尾カンマは**実ファイルには無い**（パーサーは末尾カンマ有無の両対応にする）。

### Step 3-1: C# 一括突合反映 API (`POST /api/items/batch-reconcile`)
`tools/FurimaServerNative.Core.cs` にルートを追加し、`FurimaServerNative.Items.cs` に `HandleBatchReconcileItems` を実装する。

- **入力 JSON**:
  ```json
  {
    "storeId": "yahoo_furima",
    "updates": [
      {
        "itemId": 123,
        "status": "SOLD",
        "soldAt": 1797473340000,
        "soldPrice": 1200,
        "actualFeeCost": 59,
        "shippingCost": 160,
        "externalOrderId": "z724736152",
        "soldStore": "yahoo_furima",
        "title": null
      }
    ],
    "creates": [
      {
        "title": "未登録商品タイトル",
        "status": "SOLD",
        "soldAt": 1797473340000,
        "price": 1200,
        "soldPrice": 1200,
        "actualFeeCost": 0,
        "shippingCost": 210,
        "expenseCost": 55,
        "costPrice": 0,
        "externalOrderId": "z727865006",
        "soldStore": "yahoo_furima",
        "listedStores": "yahoo_furima"
      }
    ]
  }
  ```
- **処理内容（`lock (lockObj)` 内で原子的に実行）**:
  - `updates` の各件に対し:
    - `itemsDb` から `id == itemId`（非ゴミ箱・非 `MERGED`）を取得。不在・ゴミ箱・`MERGED`・不正ステータスの件は全体を落とさずスキップ件数に数える。
    - `status`（`IsValidItemStatus` 検証）、`soldAt`、`soldPrice`、`actualFeeCost`（非null時 `>= 0` に丸めて更新）、`shippingCost`（非null時 `useCustomSettings = true` にして更新）、`soldStore`、`externalOrderId` を更新。**全フィールド共通で「キー無し / `null` = 変更なし」**（`actualFeeCost` の明示 `null` もリセットではなく既存実績値の維持。CSV 側未確定項目で実績を消さないため。単体編集 `HandleUpdateItem` の明示 null リセットとは意図的に異なる）。`soldStore` 未指定時はトップレベル `storeId` を補完する。
    - `listedStores` に `soldStore` が含まれていなければ追記（既存値維持）。
    - `profit` を再計算（`actualFeeCost` 反映）、`updatedAt = nowMs`、`syncedToPhone = false`、`EnsureItemSyncUuid(item)`、まとめ親なら子 `statusLabel` も連動、`title` が非nullかつ非空なら商品タイトルとフォルダ内 `商品情報_説明文.txt` も更新。
    - 非売却系ステータスで来た場合は注記 9 に従い `soldPrice = 0` / `soldAt = null` / `soldStore = ""` / `actualFeeCost = null` / `externalOrderId = ""` にクリアする（`listedStores`・`costPrice` は残す）。
  - `creates` の各件（アプリ未登録だった売却品を新規作成する場合）:
    - 新規 ID・UUID を採番して `itemsDb` へ追加、`createdAt = soldAt`（出品日不明のため売却日を初期値。`soldAt` 未指定なら `nowMs`）、`updatedAt = nowMs`、`syncedToPhone = false`。`listedStores` / `soldStore` 未指定時はトップレベル `storeId` を補完し、フォルダと `商品情報_説明文.txt` も作成する。不正ステータスの件はスキップ件数に数える。
  - 最後に `BumpDataRevision()` と `SaveItemsDbToDisk()` を 1 回だけ呼び（適用 0 件時は呼ばない）、`updatedCount` / `createdCount` / `skippedCount` / `affectedCount` / `createdIds` / `dataRevision` を返却。

### Step 3-2: PC Web CSV 突き合わせモーダル (`tools/web/dashboard.html`)
1. **文字コード自動判別 ＆ RFC4180 CSV パーサー（純 JS、外部ライブラリ不要）**
   - `<input type='file' accept='.csv,text/csv'>` から `file.arrayBuffer()` で読み込み:
     - 先頭 3 バイトが UTF-8 BOM (`EF BB BF`)、または `new TextDecoder('utf-8', { fatal: true }).decode(buf)` が成功したら UTF-8。
     - それ以外は `new TextDecoder('shift_jis').decode(buf)` でデコード（Yahoo!フリマの CP932 に対応）。
   - パーサーはクォート内改行・`""` エスケープを正しく処理し、行末の末尾カンマは実ファイルには無いが有無どちらでも処理できるようにする。
2. **Yahoo!フリマフォーマット正規化（`parseYahooFurimaCsvRows`）**
   - 必須ヘッダ検出：`取扱内容`, `商品ID`, `取扱日`, `状態`, `売上`, `決済金額`, `販売手数料`, `送料`（実ファイルは上記「実 CSV 形式」の 10 列。`落札システム利用料`・`受取金額` は通常 `"-"` で無視可。`商品ID` 列が無い他ストア形式が来た場合でも空文字として処理し、**エラーで落とさない**）。
   - 日時パース：`"2026年12月17日 11時09分"` → `YYYY年M月D日 H時M分` 正規表現でローカル時刻 (`Asia/Tokyo` 前提のブラウザ `new Date(y, m-1, d, hh, mm)`) の epoch ms に変換。`YYYY/MM/DD HH:mm` / `YYYY-MM-DD` 形式にも対応。
   - 数値パース：`"-"` や空文字やカンマ付き `"1,200"` を安全に処理（`販売手数料` が `"-"` なら 0 円＝`actualFeeCost = 0`、送料 `"-"` も `0`。`決済金額` が `soldPrice` の源泉で、`受取連絡待ち` 行は決済/手数料/送料/受取が全て `"-"`・`売上` 欄に価格が入るため `settlementAmount = null` とし、画面上で「確定前」と表示。確定行は `売上 = 決済金額 − 販売手数料 − 送料` の検算に使える）。
3. **マッチングアルゴリズム（安全重視・重複消費防止）**
   - 対象外の除外：ゴミ箱、`MERGED` 子商品は候補プールから除外。
   - 各 CSV 行について以下の順で最適候補を 1 つ割り当てる（同じアプリ内 `item.id` が複数の CSV 行に二重割り当てされないよう `usedItemIds = new Set()` で管理）：
     1. **Tier 1（確定一致）**: CSV の `商品ID` が非空かつ `item.externalOrderId === csv.externalOrderId` に一致（再インポート時も同じ商品に当たる）。
     2. **Tier 2（高精度候補）**: タイトル正規化文字列（全角英数・空白・記号除去・小文字化）の **先頭 35 文字が一致（CSV タイトルは 42 文字切り詰めのため先頭部分は残る）、またはアプリ側タイトルが CSV 側 42 文字タイトルを前方包含** し、かつ **決済金額 (`settlementAmount`) と `soldPrice` または `price` が一致**。売却系アイテムや日付の近いものを優先。
     3. **Tier 3（低精度候補・要確認）**: 上記に当てはまらない場合、タイトル類似（先頭12文字一致または主要単語一致）または価格一致のみを候補提示し、**デフォルトはチェック OFF** にしてユーザーがドロップダウンで正しい商品を選べるようにする。
     4. **未一致**: 「アプリ内未登録」として表示（必要ならチェックして新規 `SOLD` 作成を選べる、デフォルト OFF）。
   - **重要フィルタ**:
     - CSV 側で `状態 === '受取連絡待ち'` の行は、まだ決済金額・手数料・送料が確定していないため、**デフォルトチェック OFF（参考表示）** とし、`状態 === '売上金'` の行だけをデフォルト適用対象にする。
     - すでにアプリ側が `SOLD` かつ `externalOrderId`, `soldPrice`, `actualFeeCost`, `shippingCost`, `soldAt` が完全一致している行は「同期済み（変更なし）」と表示してデフォルトチェック OFF。
4. **プレビュー UI（`csv-reconcile-modal`）**
   - ストア選択ドロップダウン（デフォルトは `yahoo_furima`）。
   - オプション：「タイトルも CSV 表記に揃える（デフォルト OFF）」。
   - 各行に `[チェック]` / `CSV行（取扱日・状態・商品名・決済金額・手数料・送料・ID）` / `マッチ区分バッジ` / `アプリ内対象商品ドロップダウン（手動変更可）` / `変更プレビュー（例: 手数料 5%→¥0 / 売却日 変更）` を並べて一括反映ボタンで `POST /api/items/batch-reconcile` を叩く。

---

## 6. テスト計画 & 検証コマンド

実装時は各 Phase 完了ごとに以下テストを追加・実行して全件通過させること（CI: `.github/workflows/build-check.yml` 準拠）。

### 追加・更新するテスト
1. **Android 単体テスト (`app/src/test/java/com/example/`)**
   - `CsvExporterTest.kt`:
     - 既存の `generateCsvContent` テスト 2 件がそのまま通ること。
     - 新規 `generateTaxCsvContent` のテスト（`SOLD` のみ vs `SOLD + SHIPPING` 切替、`MERGED` 子とゴミ箱除外、`actualFeeCost = 0` や `59` の反映、`costPrice` 控除後の赤字マイナス出力、`soldAt == null` 時の「売却日未設定」メモ出力）。
   - `ItemFilterSorterTest.kt`:
     - `TimeRange`（`LAST_MONTH`, `THIS_YEAR`, `CUSTOM`）、`soldAt == null` が期間集計に混入しないこと、`searchQuery` 連動集計、`soldStore` フィルタ。
   - `Phase214TrashAndSyncTest.kt`（または新規 `StoreAndProfitSyncTest.kt`）:
     - `DefaultSettingsManager` / `normalizeFeePresets` の旧 JSON 互換（`isStore` が自動で `true` になること、`yupaket_mini` は `false` のままになること）。
     - `ItemEntity` の `actualFeeCost`・`costPrice` 計算、`duplicateItemForRelist` / `mergeItems` の引き継ぎ＆リセット仕様。
     - `ServerItemMergeEngine` で `updatedAt` 比較による `soldAt` / `soldStore` / `actualFeeCost` の競合解決。
   - **Room Migration テスト**（Robolectric で `AppDatabase` v6 → v7、または `MigrationTestHelper` が利用可能か確認の上 SQL 検証）。
2. **PC サーバー / Web テスト (`tools/tests/`)**
   - `FurimaServerTests.cs`:
     - `SyncStore` で `FeePresetConfig` の `isStore` / `storeId` / `storeColor` 保存・読込・旧データ自動補正のテスト。
     - `HandleUpdateItem` / `HandleBatchUpdateItems` / `HandleBatchReconcileItems` / `HandleSyncItems` における `soldAt` 手動更新、`actualFeeCost`（`0` 含む）による利益再計算、非売却系復帰時のリセット、未入力項目（`externalOrderId=""`, `soldStore=""`）でエラーにならないこと。
   - `dashboard-ui-phase6-16.test.mjs`:
     - 既存契約が壊れていないこと + inline `<script>` 構文チェック通過。
   - 新規 `csv-reconcile.test.mjs`（`node --test`）:
     - Yahoo!フリマ実フォーマット（Shift-JIS / 10 列 / 末尾カンマ無し（有無両対応） / `"-"` 値 / 42文字切り詰めタイトル / 重複タイトル＋異なる `商品ID` / 手数料 0 円・59 円）のパースとマッチングロジック検証（JS 関数をテスト可能な形で抽出または VM 評価）。

### 検証コマンド（CI 相当）
- **PC C# ビルド & テスト**（Windows / CI で実行）:
  - `tools/` 配下で `.github/workflows/build-check.yml` と同一の `csc.exe` コマンドを実行し、`furima-server-tests.exe` を通す。
- **JS テスト（Linux/Windows 共通）**:
  - `node --test tools/tests/claude-label.test.mjs tools/tests/dashboard-ui-phase6-16.test.mjs tools/tests/photo-sync-integrity-build17.test.mjs tools/tests/editor-workspace.test.mjs tools/tests/csv-reconcile.test.mjs`
- **Android ビルド & テスト**:
  - `./gradlew assembleDebug testDebugUnitTest`
