# Phase 1b（編集UI・設定UI / Build 8）コードレビュー結果

- **レビュー基準**: `origin/main` `75f5b73`（`v1.7 Build 7` / Phase 1a データ基盤）および引き継ぎ差分ファイル（`sales-phase1b` ステージング分、`v1.7 Build 8` / `versionCode = 1708`・未 push）
- **レビュー日**: 2026-12-18
- **注記**: 本コミットは `sales-phase1b` 側の `PROGRESS.md` や実装対象ファイル（Kotlin / HTML / テスト）とのコンフリクトを避けるため、レビュー結果ドキュメントのみを追加しています。実装担当にて以下の指摘を反映のうえ、最終検証・コミット／プッシュを行ってください。
- **総合所見**: 重大度「高」の指摘は **なし**。厳守ルール（全フィールド完全任意、`actualFeeCost` の `null` / `0` 区別、非売却系への戻し時の売却実績クリアと `listedStores` / `costPrice` 保持、手動プリセット適用時の `actualFeeCost` リセット、`updateActualFeeCost = true`、クイックアクションの成約ストア任意選択、Build 8 / `1708` の 4 か所統一、`dashboard.html` の単一インライン `<script>`・既存 ID 維持・`createElement` + `textContent` 利用）および Kotlin Compose BOM `2024.09.00` シグネチャ整合はいずれも概ね良好です。一方で、**「設定画面における最後のストアプリセットの削除ガード漏れ（Android / PC 双方）」** および **「Android で既存ストアの `isStore` OFF 切り替え時に自身の `storeId` が残留する不具合」** など、是正推奨箇所が見つかりました。

---

## 検証結果サマリー（一時適用環境にて実施）

- **JS テスト (`node --test tools/tests/*.test.mjs`)**: **56 / 56 PASS**（`dashboard.html` インライン `<script>` の `vm.Script` 構文チェック、Build 8 / `1708` バージョン整合テスト含む）
- **`tools/web/dashboard.html` 既存 ID チェック**: 既存要素 ID の削除・改変なし（0 件削除）
- **Kotlin / Compose BOM (`2024.09.00`) 静的確認**: `rememberDatePickerState` / `DatePickerDialog` / `DatePicker(state, showModeToggle = false)` / `Color(Long)` / `BatchEditSpec` 新規引数 / `internal` 可視性・import は整合（※コンテナ内グローバル Gradle 9.3.1 と AGP 9.5.1 要件 9.6.0 の差異によりローカル `./gradlew` 実行のみ未実施）

---

## 是正対応サマリー（push 前対応推奨一覧）

### 重大度：中（要是正）

1. **Android編 (`SettingsStorageScreen.kt`: L385 付近・L745 付近 / `sales-phase1b` 差分側 L400・L780 前後)**
   - **最後のストアプリセットが「削除」できてしまう（厳守ルール 3 の抜け）**: 編集ダイアログでは `isLastStore` により `isStore` スイッチ OFF を防いでいるが、一覧の削除アイコン表示条件および削除確認ダイアログでは `presetsList.size > 1` しか判定していない。「ストア 1 件 ＋ 配送プリセット（`yupaket_mini` 等）1 件以上」の構成では最後のストアを削除できてしまい、保存時正規化で全ストア消滅または意図しない別プリセットへの自動昇格が起きる。
   - **修正案**: `val isLastStore = preset.isStore && presetsList.none { it.isStore && it.id != preset.id }` を削除ボタンの表示条件・削除処理ガード双方に適用し、最後の 1 件のストアは削除不可とする。

2. **Android編 (`SettingsStorageScreen.kt`: L380 前後 / diff 側 L1489〜1496)**
   - **既存ストアプリセットの「ストア」を OFF に変更すると自身の ID が `storeId` に残る**: `target.isStore == true`（例: `storeId = "rakuma"`）を `editIsStore = false` に変更した場合、保存時の `else -> target.storeId.orEmpty()` により自身の `"rakuma"` が `storeId` に残留する。その結果、`ItemEditScreen` でそのプリセットチップをタップした際に `effectiveStoreIdOrEmpty()` が削除済み相当の `"rakuma"` を返して `listedStoresCsv` へ混入する（PC 側は `parentStore` となり `""` にクリアされるため挙動も不整合）。
   - **修正案**: もともと `!target.isStore` の配送プリセット（`yupaket_mini` 等）編集時のみ `target.storeId.orEmpty()` を維持し、`target.isStore == true` から `false` へ切り替えた場合は `storeId = ""`・`storeColor = ""` を設定する。

3. **PC編 (`tools/web/dashboard.html`: `renderSettingsModalLists` / `deletePresetByIndex`)**
   - **最後のストアプリセットが「削除」できてしまう（厳守ルール 3 の抜け）**: `updatePresetStoreFormState` と `savePresetFromForm` では最後のストアの `isStore` OFF 化を防いでいるが、プリセット一覧の削除ボタン表示条件（`presets.length > 1`）と `deletePresetByIndex`（`presets.length <= 1`）が全体件数しか見ていない。「ストア 1 件 ＋ 配送プリセット 1 件以上」の構成で最後のストアを削除可能になっており、保存時正規化で別プリセットが勝手にストア昇格する。
   - **修正案**: `const isLastStore = p.isStore && presets.filter(x => x.isStore).length <= 1;` を判定し、最後のストアでは削除ボタンを非表示にするとともに、`deletePresetByIndex` 冒頭でも同様にブロックしてエラー通知する。

### 重大度：低（任意・仕上げ整理）

1. **Android編 (`StoreSelectionComponents.kt`: `SoldStoreFilterChips` / `SoldStoreSelectDialog` L616〜672 付近)**
   - `SoldStoreSelectDialog` 側で `unknownCandidateIds` チップを描画している一方、内包する `SoldStoreFilterChips` 側でも `selectedStoreId !in presetStoreIds` 時に同じ未知ストアチップを描画するため、未知ストア ID 選択時にチップおよび `testTag("sold_store_select_chip_<id>")` が 2 つ重複表示される。`SoldStoreFilterChips` に `showUnknownSelectedChip: Boolean = true` 等を設けて `SoldStoreSelectDialog` から `false` を渡すか、`SoldStoreFilterChips` 側へ一本化すると解消する。

2. **Android編 (`ItemEditScreen.kt`: L1677 付近)**
   - プリセットチップ手動タップ時、PC 側 `applyPresetByIndex` は売却系かつ `soldStore` 未選択時に `soldStore` も補完するが、Android 側は `listedStoresCsv` への追加と `actualFeeCostText = ""` のみ（計画書記載の範囲どおりであり必須修正ではないが、PC 側と揃える場合は `if (isSoldFamilyStatus(status) && soldStore.isBlank()) soldStore = presetStoreId` を追加）。

3. **PC編 (`tools/web/dashboard.html`: `#batch-sold-at` / `#add-sold-at` / `#edit-sold-at`)**
   - `toDateTimeLocalValue(ms)` が `YYYY-MM-DDTHH:mm:ss` 形式で秒まで出力するのに対し、3 箇所の `<input type='datetime-local'>` に `step='1'` が無い。ブラウザ既定 `step=60` のため、秒が `00` 以外の `soldAt` を開くと `:invalid`（`validity.stepMismatch === true`）判定になり得るため、`step='1'` 付与を推奨。

4. **PC編 (`tools/web/dashboard.html`: `#setting-preset-store-color` / `updatePresetStoreFormState` / `savePresetFromForm`)**
   - 非ストア（`isStore` チェック OFF）編集時もストア色入力欄が表示され、そのまま色付きで保存され得る。`isStore` OFF 時は色欄を隠すか、保存時に `storeColor: isStore ? storeColor : ""` とすると意図が明確になる。

5. **PC編 (`tools/web/dashboard.html`: `openAddModal` ＆ `tools/tests/`)**
   - Android `ItemEditScreen` は新規作成時にアクティブストアを `listedStoresCsv` に初期選択するが、PC `openAddModal()` は `listed: []` で開く（計画書上の許容範囲だが揃える余地あり）。また、`tools/tests/` に Phase 1b で新設した JS ヘルパー（`normalizePresetsForUi` / `collectModalStoreFields` / `toDateTimeLocalValue` / 最後のストア削除ガード）の直接テストを追加すると回帰検知がさらに強固になる。

---

## 1本目: Android編 詳細レビュー

### 指摘事項

1. **`[中]` 最後のストアプリセットを「削除」できてしまい、ルール 3 が抜ける**
   - **該当箇所**: `app/src/main/java/com/example/myapplication/ui/screens/SettingsStorageScreen.kt`（L385 付近の削除ボタン条件、L745 付近の削除確認ダイアログ表示条件）
   - **問題の説明**: 編集ダイアログでは `isLastStore` によって `isStore` を OFF にできないよう制御しているが、プリセット一覧の削除アイコンおよび削除ダイアログでは `presetsList.size > 1` のみを条件にしている。「ストア 1 件 ＋ 配送プリセット（`yupaket_mini` や親ストア紐づけ済みプリセット）1 件」という実運用で自然な構成において最後のストアを削除できてしまい、保存時正規化でストア 0 件または別プリセットへの勝手な自動昇格が発生する。
   - **修正案**: 各プリセット行・削除ダイアログ側でも `val isLastStore = preset.isStore && presetsList.none { it.isStore && it.id != preset.id }` を評価し、`presetsList.size > 1 && !isLastStore` の場合のみ削除ボタン・削除操作を許可する。

2. **`[中]` 既存ストアプリセットの「ストア」を OFF に変更すると自身の ID が `storeId` に残る**
   - **該当箇所**: `app/src/main/java/com/example/myapplication/ui/screens/SettingsStorageScreen.kt`（編集ダイアログ保存処理、diff L1489〜1496 付近）
   - **問題の説明**: `target.isStore == true`（例: `id = "rakuma"`, `storeId = "rakuma"`）を `editIsStore = false` に切り替えて保存すると、`else -> target.storeId.orEmpty()` の分岐により `"rakuma"` がそのまま `storeId` に残る。その後 `ItemEditScreen` で当該プリセットチップをタップすると `effectiveStoreIdOrEmpty()` が `"rakuma"` を返し、`listedStoresCsv` にストア解除済みのはずの ID が入ってしまう（PC 側は `parentStore` を使うため `""` になる点とも不整合）。
   - **修正案**:
     ```kotlin
     storeId = when {
         editIsStore -> target.storeId.orEmpty().ifBlank { target.id }
         !target.isStore -> target.storeId.orEmpty()
         else -> ""
     },
     storeColor = if (editIsStore) editStoreColor else ""
     ```

3. **`[低]` `SoldStoreSelectDialog` でプリセット外のストア ID を選択するとチップが二重表示される**
   - **該当箇所**: `app/src/main/java/com/example/myapplication/ui/components/StoreSelectionComponents.kt`（`SoldStoreFilterChips` L616〜623 付近、`SoldStoreSelectDialog` L655〜672 付近）
   - **問題の説明**: `SoldStoreSelectDialog` 内で `unknownCandidateIds` 用のチップを描画し、直上の `SoldStoreFilterChips` 内でも `selectedStoreId.isNotBlank() && selectedStoreId !in presetStoreIds` 用のチップを描画しているため、プリセット外の未知ストア ID を選択すると同一のチップと同じ `Modifier.testTag("sold_store_select_chip_$storeId")` が 2 つ描画される。
   - **修正案**: `SoldStoreFilterChips` に `showUnknownSelectedChip: Boolean = true` を追加して `SoldStoreSelectDialog` 呼び出し時は `false` を渡すか、未知 ID 描画を `SoldStoreFilterChips` 側へ一本化する。

4. **`[低]` プリセット手動適用時の `soldStore` 自動選択（PC 側との軽微な差）**
   - **該当箇所**: `app/src/main/java/com/example/myapplication/ui/screens/ItemEditScreen.kt`（diff L1130〜1142 付近）
   - **問題の説明**: PC 側 `applyPresetByIndex` は売却系ステータスかつ `soldStore` 未選択時に `soldStore` も補完するが、Android 側は `listedStoresCsv` 追加と `actualFeeCostText = ""` のみ。仕様上必須ではないが、UX を揃えるなら条件付き補完を入れてもよい。
   - **修正案**: 揃える場合は `if (isSoldFamilyStatus(status) && soldStore.isBlank()) { soldStore = presetStoreId }` を追加する（現状維持でも仕様違反ではない）。

### 観点別確認結果（Android編）
- **厳守ルール 1・2・5・6**: すべて違反なし。`saveItem` へ `updateActualFeeCost = true` で渡し、空欄は `null`、`0` は `0` として維持される。`ItemQuickActionDialog` の成約ストア選択は任意かつ空選択でも進行可能。`versionCode = 1708` / `WebDashboardHtml.kt` の `Build 8` 表記も統一済み。
- **コンパイル妥当性**: `composeBom = "2024.09.00"` 下の `rememberDatePickerState` / `DatePickerDialog` / `DatePicker(showModeToggle = false)` / `Color(Long)` / `BatchEditSpec` 拡張 / テスト用 `internal` 可視性すべて問題なし。

---

## 2本目: PC編 詳細レビュー

### 指摘事項

1. **`[中]` 最後のストアプリセットを「削除」できてしまい、ルール 3 が抜ける**
   - **該当箇所**: `tools/web/dashboard.html`（`renderSettingsModalLists` diff L2227 付近、`deletePresetByIndex` L2433〜2435 付近）
   - **問題の説明**: フォーム側（`updatePresetStoreFormState` / `savePresetFromForm`）では最後の 1 件のストアを `isStore = false` にできないよう二重ガードしているが、一覧描画の削除ボタン条件（`presets.length > 1`）と `deletePresetByIndex`（`presets.length <= 1`）が総件数のみを見ている。「ストア 1 件 ＋ 配送プリセット（`yupaket_mini` 等）1 件以上」の構成で最後のストアを削除できてしまい、保存時正規化で意図しない別プリセットへの自動昇格が起きる。
   - **修正案**: `const isLastStore = !!(p.isStore && presets.filter(x => x.isStore).length <= 1);` を判定し、最後のストアには削除ボタンを出さない。`deletePresetByIndex(idx)` 冒頭でも同様に判定してエラー通知 (`showToast(..., 'error')` 等) を出して中断する。

2. **`[低]` `datetime-local` 入力欄に `step='1'` が無く、秒付き `soldAt` 表示時に `:invalid` になる**
   - **該当箇所**: `tools/web/dashboard.html`（`#batch-sold-at`, `#add-sold-at`, `#edit-sold-at`, `toDateTimeLocalValue`）
   - **問題の説明**: `toDateTimeLocalValue(ms)` は `YYYY-MM-DDTHH:mm:ss` の秒付き文字列を返すが、3 箇所の `<input type='datetime-local'>` に `step` 属性が無い。HTML 標準では `step` 未指定時の既定値が `60` 秒のため、秒が `:00` 以外の時刻を表示するとブラウザ上で `validity.stepMismatch === true`（`:invalid` 状態）になり得る。
   - **修正案**: `#batch-sold-at` / `#add-sold-at` / `#edit-sold-at` の 3 箇所すべてに `step='1'` を追加する。

3. **`[低]` 非ストア（`isStore` OFF）時もストア色欄が表示され、非ストアに色が保存され得る**
   - **該当箇所**: `tools/web/dashboard.html`（`#setting-preset-store-color` 周辺、`updatePresetStoreFormState`, `savePresetFromForm`）
   - **問題の説明**: 親ストア選択欄（`#setting-preset-parent-store-row`）は `isStore` 状態で表示・非表示を切り替える一方、ストア色欄は常時表示されており、非ストアにも `storeColor` が保存され得る。
   - **修正案**: `updatePresetStoreFormState` で `isStore` OFF のときは色欄を非表示にし、`savePresetFromForm` でも `storeColor: isStore ? storeColor : ""` とする。

4. **`[低]` 新規追加モーダルの初期出品ストア差（Android との軽微な差）および Phase 1b JS テストの追加余地**
   - **該当箇所**: `tools/web/dashboard.html`（`openAddModal`）、`tools/tests/`
   - **問題の説明**: Android `ItemEditScreen` は新規追加時にアクティブストアを `listedStoresCsv` へ初期選択するが、PC `openAddModal()` は未選択（`listed: []`）で開く。また、`tools/tests/` には Build 8 バージョン検査と `vm.Script` 構文検査はある一方、Phase 1b で新設した JS 関数群（`normalizePresetsForUi` / `collectModalStoreFields` / `toDateTimeLocalValue` / 最後のストア削除ガード）を直接叩く単体テストが未整備。
   - **修正案**: 新規追加時の初期選択は要件上問題なければ現状維持可。JS ヘルパー群の純ロジック検証テストを `tools/tests/` へ追加すると安心度が高まる。

### 観点別確認結果（PC編）
- **厳守ルール 1・2・4・6**: 違反なし。単一インライン `<script>`、既存 HTML ID 全保持（削除 0 件）、新規動的リストでの `createElement` + `textContent` 使用（`innerHTML` 埋め込みなし）、`collectModalStoreFields` での `actualFeeCost` の `null`（空欄）/`0`（無料）区別、`v1.7 (Build 8)` 表記整合、および `node --test` 全 56 件成功を確認済み。
