# Phase 2（売上集計ダッシュボード・確定申告 CSV / Build 9）コードレビュー結果

- **レビュー対象**: `origin/review/phase2-sales-dashboard` `5099db5`（`v1.7 Build 9` / `versionCode = 1709`）
- **比較基準**: `origin/main` `0e3b7e4`（`v1.7 Build 8`）および `PLAN_SALES_DASHBOARD_STORES_CSV.md`
- **レビュー日**: 2026-12-18
- **注記**: 本コミットは実装修正時のコンフリクトを避けるため、レビュー結果ドキュメントのみを追加しています。`review/phase2-sales-dashboard` ブランチにて以下を是正後、最終確認のうえ `main` へ統合してください。
- **総合所見**: 重大度「高」の指摘は **なし**。確定申告 CSV（17 列・UTF-8 BOM + CRLF + RFC4180・既存 18 列管理 CSV と分離）、未クランプ raw 利益計算、`soldAt == null` の期間集計除外＋警告カウント、`dashboard.html` 既存 ID 全保持（削除 0 件）・単一 `<script>`・`createElement` + `textContent` 徹底はいずれも良好です。一方で、**「PC 側 `fetchSettings()` 後の統計／ストア選択肢／カードバッジ未更新」「ストア絞り込み時の集計モーダル合計行『出品中』不整合」「Android / PC 間の今週（`THIS_WEEK`）開始曜日ズレ」** など中 3 件・低 4 件の是正候補が見つかりました。

---

## 検証結果サマリー

- **JS テスト (`node --test tools/tests/*.test.mjs`)**: **62 / 62 PASS**（Phase 2 契約テスト 5 件、`dashboard.html` インライン `<script>` の `vm.Script` 構文チェック、Build 9 / `1709` バージョン整合テスト含む）
- **`tools/web/dashboard.html` 既存 ID チェック**: 既存要素 ID の削除なし（0 件削除）
- **Android Kotlin 静的確認**: `CsvExporter.kt` / `ItemFilterSorter.kt` / `SalesAnalysisScreen.kt` / `FleaMarketViewModel.kt` / `ItemListScreen.kt` / `MainActivity.kt` / テストコードの仕様整合・シグネチャ確認済み（※コンテナ内グローバル Gradle バージョン制約により `./gradlew` 実行のみ未実施）

---

## 是正対応サマリー（`main` 統合前対応推奨一覧）

### 重大度：中（要是正）

1. **PC (`tools/web/dashboard.html`: `fetchSettings` L2352〜2372 / `savePcSettingsPayload` L2605〜2607 / `pollServerRevisions` L3303〜3306)**
   - **`fetchSettings()` 完了後に統計・ストア選択肢・カードバッジが更新されない**: `DOMContentLoaded` と `fetchItems()` では `fetchSettings()` を非同期並列起動しており、`fetchSettings()` 完了時は `renderTemplateSelects()` のみを呼んで `updateStats()`・`renderItems()` を呼んでいません。初期表示で `fetchSettings()` が `fetchItemsOnly()` より遅れて返った場合や、`pollServerRevisions()` で Android 側の設定変更同期を検知して `fetchSettings()` を呼んだ場合に、ストア選択肢（`#stat-store-select` / `#card-store-filter` / `#sales-detail-store`）、利益再計算、カードのストア名・色ドットが古いまま残ります（`savePcSettingsPayload()` も `renderItems()` を呼んでいないため保存直後のカードバッジ更新が遅延します）。
   - **修正案**: `fetchSettings()` で `pcSettings` 更新後に `updateStats(); renderItems();` を呼び、`savePcSettingsPayload()` 末尾にも `renderItems();` を追加する。

2. **PC (`tools/web/dashboard.html`: `renderSalesBreakdown` L3830〜3870 周辺)**
   - **ストア絞り込み時に「月別・サイト別集計表」ストア別表の合計「出品中」件数が不整合になる**: `#stat-store-select` で特定ストアや `__UNSET__` を選んでモーダルを開くと、ストア別集計テーブルのデータ行は選択ストア 1 行だけになりますが、末尾の「合計」行の `出品中` 列は `activeListed.length`（全ストア合算の出品中在庫数）をそのまま出力しています。同列の売上・売却件数列は `grand`（ストア絞り込み済み）であるため、1 つの合計行内で母集団が食い違います。
   - **修正案**: `state.store === 'ALL'` のときのみ `activeListed.length` を使い、特定ストア／`__UNSET__` 選択時は `storeRows[0].listedCount` を合計行の `出品中` に出力する。

3. **Android / PC 間 (`ItemFilterSorter.kt` `periodBounds` L183 周辺 vs `dashboard.html` `statRangeBounds` L3466 周辺)**
   - **「今週 (`THIS_WEEK`)」の開始曜日が食い違っている**: PC 側は `(now.getDay() + 6) % 7` による **月曜始まり** である一方、Android 側は `Calendar.getInstance()` の既定 `firstDayOfWeek` を使っているため `Locale.JAPAN` / `Locale.US` では **日曜始まり** になります。日曜日に「今週」を確認すると Android と PC で集計結果が一致しません。
   - **修正案**: Android 側の `TimeRange.THIS_WEEK` も `firstDayOfWeek = Calendar.MONDAY` として `set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)` で月曜始まりに統一し、`ItemFilterSorterTest.kt` に日曜日の境界テストを追加する。

### 重大度：低（任意・仕上げ整理）

1. **Android (`ItemListScreen.kt`: L458〜502 周辺)**
   - 売上分析画面で「先月 / 今年 / 任意期間」を選択すると一覧上部バーが 4 チップ（各 `minimumInteractiveComponentSize()` で幅 48dp 以上、計 204dp 超）になりますが、左側 `Row` に `weight(1f, fill = false)` や `horizontalScroll` が無いため、360dp 端末や文字拡大時に右側の「売上 / 利益」表示幅が極端に圧迫されます（また赤字時の利益色も `SalesAnalysisScreen`・PC と異なり `primary` のまま）。左側期間チップ `Row` に `Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState())` を追加すると改善します。

2. **PC (`tools/web/dashboard.html`: `decorateItemCards` L3707〜3715 周辺)**
   - `otherStores = listed.filter(sid => sid !== (item.soldStore || ''))` で `listed.length >= 2 || otherStores.length > 0` と判定しているため、1 ストアのみ出品（`listedStores = "yahoo_furima"`）かつ `soldStore` 未選択のまま売却にした商品でも「販売ストア未設定」と並んで「⚠ 他ストア取下げ確認」が出てしまいます。`const needWithdrawCheck = item.soldStore ? otherStores.length > 0 : listed.length >= 2;` とすると解消します。

3. **Android (`ItemFilterSorter.kt`: `TimeRange` L20〜27 / `computePeriodSalesSummary` L318〜323)**
   - PC 側にある「去年 (`LAST_YEAR`)」が Android `TimeRange` に無く（`CUSTOM` 指定のみ）、確定申告用途では Android にも `LAST_YEAR("去年")` を揃えると便利です。また `computePeriodSalesSummary.listedCount` だけ `item.createdAt` を期間で絞っており、`computeStoreBreakdown` や PC 側（現在の全出品中在庫・期間不問）と定義が異なります（現状 UI 未使用）。

4. **Android (`SalesAnalysisScreen.kt`: `missingSoldAtItems` 行 L803〜807 / `SalesBreakdownRowView` L962〜966)**
   - `missingSoldAtItems` の各商品行（`.clickable { ... }.padding(vertical = 6.dp)`）が高さ約 32dp 程度で最小タッチターゲット `48.dp` 未満のため、`.heightIn(min = 48.dp)`（または `minimumInteractiveComponentSize()`）の付与を推奨します。
