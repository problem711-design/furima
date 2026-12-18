# Phase 3（Yahoo!フリマ公式 CSV 突き合わせ / Build 10）コードレビュー結果

- **レビュー対象**: `origin/review/phase3-yahoo-csv` `8c7b54a`（`v1.7 Build 10` / `versionCode = 1710`）
- **比較基準**: `origin/main` `88149c7`（`v1.7 Build 9`）および `PLAN_SALES_DASHBOARD_STORES_CSV.md`
- **レビュー日**: 2026-12-18
- **注記**: 本コミットは実装修正時のコンフリクトを避けるため、レビュー結果ドキュメントのみを追加しています。`review/phase3-yahoo-csv` ブランチにて以下を是正後、最終確認のうえ `main` へ統合してください。
- **総合所見**: 重大度「高」の指摘は **なし**。`POST /api/items/batch-reconcile` のロック内原子的適用、`actualFeeCost: null` 維持、Tier 1→2→3 優先＆二重割り当て防止、実 Yahoo!フリマ CSV（Shift-JIS・14 行）の文字化けなしパース＆検算一致（確定 11 行すべて `payoutCheckOk === true`）、`createElement` + `textContent` 徹底、モーダル操作（Esc / 背景クリック閉じ / フォーカス管理）、C# 5 構文ルールはいずれも良好です。以下の中 2 件・低 3 件の是正を推奨します。

---

## 検証結果サマリー

- **JS テスト (`node --test tools/tests/*.test.mjs`)**: **77 / 77 PASS**（新規 `csv-reconcile.test.mjs`、C# 5 禁止構文チェック、`dashboard.html` インライン `<script>` 構文チェック、Build 10 / `1710` バージョン整合テスト含む）
- **実 CSV (`saleslist_5453e2ed.csv`) 検証**: Shift-JIS 自動判別・14 行パース（受取連絡待ち 3 件・売上金 11 件すべて検算一致）を確認済み

---

## 是正対応サマリー（`main` 統合前対応推奨一覧）

### 重大度：中（要是正）

1. **C# (`tools/FurimaServerNative.Items.cs`: `ApplyReconcileUpdateToItem` L1543〜1562 / `HandleBatchReconcileItems` L968 周辺)**
   - **`useCustomSettings == false` の商品へ CSV 送料を反映すると、古い料率・梱包費のままカスタム設定が固定化される**: 元々 `useCustomSettings == false` だった商品は `SyncStore.GetDefaultSettings()` の既定料率・既定梱包費で利益計算されていますが、`ApplyReconcileUpdateToItem` が `shippingCost` 指定により `useCustom = true` へ切り替える際、古い `item["feeRatePercent"]` / `item["expenseCost"]`（またはハードコード `5` / `55`）を維持してしまいます（`HandleBatchReconcileItems` 冒頭で `defaults` は既に取得済み）。
   - **修正案**: `ApplyReconcileUpdateToItem` に `defaults.defaultFeeRatePercent` / `defaults.defaultExpenseCost` を渡し、`!useCustom` から `useCustom = true` へ昇格する場合は `entry` 未指定の料率・梱包費に `defaults` の値を引き継ぐ。

2. **PC (`tools/web/dashboard.html`: `isCsvRowSyncedWithItem` L4313〜4325 / `buildCsvReconcilePreviewText` L4575〜4581 / `onCsvReconcileStoreChange` L4827 周辺)**
   - **`useCustomSettings === false` の実効送料比較漏れと、`soldStore` 未設定でも「同期済み」になる判定**:
     1. `isCsvRowSyncedWithItem` と `buildCsvReconcilePreviewText` が `item.shippingCost` を直接参照しているため、`useCustomSettings === false`（実効送料は `pcSettings.defaultShippingCost`）の商品でも古い `item.shippingCost` がたまたま CSV 送料と同額だと「変更なし（同期済み）」扱いになり既定 OFF でスキップされます。
     2. `isCsvRowSyncedWithItem` が `soldStore` を確認していないため、金額・日付・外部 ID が一致していれば `item.soldStore` が空（未設定）でも「同期済み」＆既定 OFF になります。
   - **修正案**: 送料の比較・プレビューには `calcItemSalesFigures(item).effectiveShipping` を使い、`isCsvRowSyncedWithItem(csvRow, item, storeId)` では `(!storeId || String(item.soldStore || '') === storeId)` も確認する（`onCsvReconcileStoreChange` 時にも再評価するとなお確実です）。

### 重大度：低（任意・仕上げ整理）

1. **C# (`tools/FurimaServerNative.Items.cs`: `ApplyReconcileUpdateToItem` L1566〜1568)**
   - `entry["soldStore"]` 未指定時に `else if (soldFamily && !string.IsNullOrWhiteSpace(fallbackStoreId))` で既存の `soldStore` を上書きするため、「キー無し / `null` = 変更なし」の契約に合わせて `else if (soldFamily && string.IsNullOrWhiteSpace(soldStore) && !string.IsNullOrWhiteSpace(fallbackStoreId))` にすると API 単体の安全性が高まります。

2. **PC (`tools/web/dashboard.html`: `renderCsvReconcileModal` L4808〜4820 周辺)**
   - 対象商品ドロップダウンを `""`（対象なし）へ変更しても行のチェックボックスが自動で外れず、「一括反映」押下時にバリデーションエラーになります。`select` の `change` リスナーで `if (!select.value) { entry.checked = false; checkbox.checked = false; }` とすると誤操作を防げます。

3. **PC (`tools/web/dashboard.html`: `handleCsvReconcileFileSelect` L4622 周辺)**
   - 初期 `storeId` を `'yahoo_furima'` 固定にしていますが、`getStorePresets().find(p => p.csvFormatHint === 'yahoo_furima')` を優先し無ければ `'yahoo_furima'` へフォールバックさせると、別 ID で Yahoo!フリマ用ストアを登録した場合にも対応できます。
