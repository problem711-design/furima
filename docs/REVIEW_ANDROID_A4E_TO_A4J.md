# Android UI改善 Batch A4e〜A4j コードレビュー結果 (`v1.6 Build 19〜24` 相当)

- **レビュー基準**: `origin/main` `568bf6b`（`v1.6 Build 18` / Batch A4d）および引き継ぎ差分ファイル（`android-a4-bulk` ステージング分、`Build 19〜24` / `versionCode 1619〜1624` 相当・未 push）
- **レビュー日**: 2026-12-02
- **注記**: 本コミットは `android-a4-bulk` 側の `PROGRESS.md` や移行対象 Kotlin ファイルとのコンフリクトを避けるため、レビュー結果ドキュメントのみを追加しています。実装担当にて以下を反映のうえ、`android-a4-bulk` から最終プッシュしてください。
- **総合所見**: 重大度「高」の指摘は **なし**。全バッチを通じて文字役割への移行は丁寧に行われていますが、**「背景つきピルへの `badge` 適用漏れ」「主価格への `metric` 適用漏れ」「拡大時の固定 `.height(...)` / 固定 `.width(...)` による見切れ・折り返しリスク」** が複数バッチで見つかりました。

---

## 是正対応サマリー（push 前対応推奨一覧）

### 重大度：中（要是正）
1. **Batch A4e (`PhotoPreviewDialog.kt`)**:
   - `photo_preview_quality_badge`（319行目周辺：「高画質原本」／「サムネイル表示」）と `photo_preview_claude_label`（387行目周辺：`claudeLabelText(activeLabelKey)`）は `Surface` 背景つきピルのため、`caption` ではなく **`FurimaTheme.textRoles.badge`** へ変更する。
   - 「PCから高画質原本を取得」ボタン（499行目）と Undo `TextButton`（575行目）の **`.height(48.dp)` 固定** を **`.heightIn(min = 48.dp)`** へ変更する。
2. **Batch A4e (`ItemQuickActionDialog.kt`)**:
   - ダイアログ上部の主価格（213行目周辺、元 `14.sp Bold`）を `body` ではなく **`FurimaTheme.textRoles.metric`**（＋ `FontWeight.Bold`）へ変更する。
3. **Batch A4f (`TrashScreen.kt`)**:
   - 「完全削除まであと X日」（476〜483行目、`Surface` 背景つきピル）を `caption` ではなく **`FurimaTheme.textRoles.badge`**（＋ `FontWeight.Bold`）へ変更する。
   - ゴミ箱商品カードの主価格（466〜471行目、元 `13.sp Bold`）を `body` ではなく **`FurimaTheme.textRoles.metric`**（＋ `FontWeight.Bold`）へ変更する。
4. **Batch A4h (`SettingsStorageScreen.kt`)**:
   - 「設定を保存する」ボタン（1030行目、`save_settings_button`）の **`.height(48.dp)` 固定** を **`.heightIn(min = 48.dp)`** へ変更する。
5. **Batch A4i (`SalesAnalysisScreen.kt`)**:
   - 「利益率: $overallProfitMargin%」（311〜323行目、`Box` 背景つきピル）を `caption` ではなく **`FurimaTheme.textRoles.badge`**（＋ `FontWeight.Bold`）へ変更する。
   - 「全売上データをCSVで出力 (Excel/共有)」ボタン（534行目、`export_csv_full_button`）の **`.height(50.dp)` 固定** を **`.heightIn(min = 50.dp)`** へ変更する。
6. **Batch A4j (`Camera2ProControls.kt` / `CameraXCaptureDialog.kt`)**:
   - `Camera2ProControls.kt`（113行目）：「Auto戻し」`TextButton` の **`.height(32.dp)` 固定** を **`.heightIn(min = 32.dp)`**（操作性向上の観点では `.heightIn(min = 48.dp)` または `minimumInteractiveComponentSize()` 推奨）へ変更する。
   - `1.3` 倍上限時（`hud 11sp` ≒ `14.3sp` 相当）の 2 行折り返し・見切れ防止のため、Slider 横ラベルの固定 **`.width(...)`** 3 箇所を **`.widthIn(min = ...)`** へ変更する（`CameraXCaptureDialog.kt` 879行目「明るさ」`width(44.dp)`・907行目 EV 表示 `width(58.dp)`、`Camera2ProControls.kt` 130行目 ISO 表示 `width(74.dp)`）。

### 重大度：低（任意・仕上げ整理／確認事項）
- **Batch A4e (`MergeItemsDialog.kt`:374)**：「確定純利益」の `metric + Bold`（13sp）と `ItemDetailScreen.kt:700`（`title + Bold` 16sp）の方針差を台帳ルールで意識・統一するか確認。
- **Batch A4g (`PcSyncScreen.kt`:369, 648, 79)**：`body` の `lineHeight = 18.sp` と `bodySmall` の `lineHeight = 17.sp` は `AppRoles.kt` 定義と同値で冗長なため削除可（`androidx.compose.ui.unit.sp` import も除去可能）。767行目ボタンの `maxLines = 1` は狭幅＋1.5倍時の挙動に留意。
- **Batch A4h (`SettingsStorageHelpers.kt`:88, 102)**：`ExposedDropdownMenuBox` 内テキストの `bodySmall` 揃え（`A4b` 準拠）は後続調整候補。
- **Batch A4i (`SalesAnalysisScreen.kt`:331, 337)**：総売上金額・総純利益額（`title + Bold`）には `tnum` が付かない点のみ把握（現行ロール制約上は妥当）。
- **Batch A4j (`CameraXCaptureDialog.kt` / `Camera2ProControls.kt`)**：カメラ重畳チップ類を `badge` でなく `hud` で統一する旨を `PROGRESS.md` または `AppRoles.kt` に一言明記推奨。なお `Camera2ProControlsPanel` は純 UI コンポーザブルのため、余力があれば `1.3f` / `1.5f` 表示テスト対象にできる。

---

## 1/6: Batch A4e（その他ダイアログ群）

### 指摘事項
1. **重大度：中 — `PhotoPreviewDialog.kt`（319行目・387行目周辺）**
   - **理由**：`photo_preview_quality_badge`（「高画質原本」／「サムネイル表示」、`Surface` 背景つきピル）と `photo_preview_claude_label`（`claudeLabelText(activeLabelKey)`、`Surface` 背景つきピル）がいずれも `caption` になっています。先行バッチの基準（「`badge` はピル型チップ（背景つき）用」）および A4c（`ItemDetailScreen.kt:771` の Muse ラベル＝`badge`）に合わせ、両箇所とも **`FurimaTheme.textRoles.badge`** にすべきです。
2. **重大度：中 — `ItemQuickActionDialog.kt`（213〜218行目）**
   - **理由**：ダイアログ上部の主価格表示（元 `14.sp Bold`）が `body` になっています。A4a（`CompactItemCard.kt:276`）や A4c（`ItemDetailScreen.kt:664`）ではカードの主価格に `tnum` 付きの **`FurimaTheme.textRoles.metric`**（＋ `FontWeight.Bold`）を使用しているため、`metric` に揃えるべきです。
3. **重大度：中 — `PhotoPreviewDialog.kt`（499行目・575行目）**
   - **理由**：同ファイル内の `photo_preview_claude_cancel_button`（411行目）や `photo_preview_send_claude_button`（456行目）は `.heightIn(min = 48.dp)` になっている一方、「PCから高画質原本を取得」ボタン（499行目）と Undo `TextButton`（575行目）が **`.height(48.dp)` 固定**のままです。フォント拡大 1.5 倍時や狭幅で折り返した場合に高さが伸びられず見切れる恐れがあるため、**`.heightIn(min = 48.dp)`** に統一すべきです。
4. **重大度：低 — `MergeItemsDialog.kt`（374〜379行目）**
   - **理由**：「確定純利益」が `18.sp → metric (13.sp) + Bold` で 5sp 縮小され、同じダイアログ内の通常見出し（13sp Bold）と同サイズになります。A4b（`ItemEditScreen.kt:1611` のシミュレーション枠＝`metric + Bold`）とは揃っていますが、A4c（`ItemDetailScreen.kt:700`＝`title + Bold`）とは方針が分かれています。カード内の主金額を強調し続けるなら `title + Bold`、シミュレーション枠同士を揃えるなら現行 `metric + Bold` で統一ルールを明記してください。

### 判断をお願いしたい点への回答
1. **題字 `18sp → title (16sp)`**：妥当です（A4d の送信系ダイアログ群と統一されており、本文 `13sp` との視覚階層も十分です）。
2. **「確定純利益」`18sp → metric + Bold`**：`tnum` 付与と `ItemEditScreen.kt:1611` との統一という観点では妥当ですが、同カード内のラベル（`12sp Bold`）との差が `1sp` まで縮まる点（上記指摘 4）のみ意識したうえで確定するのが良いです。
3. **機械変換の文脈整合性**：上記指摘 1（`PhotoPreviewDialog` のピル 2 箇所 → `badge`）と指摘 2（`ItemQuickActionDialog` 主価格 → `metric`）の 2 点が基準と不整合です。それ以外（`ItemQuickActionDialog.kt:227` の `badge` 含む）は妥当です。
4. **`A4OtherDialogUiTest`**：参照シンボル（`ListingValidationBanner`, `ListingWarning`, `MyApplicationTheme`）および確認文言はいずれも `ListingValidationBanner.kt` / `Theme.kt` の実コードと一致しており正確です。なお、ダイアログ実体自体は未検証のため（`ItemQuickActionDialog` はエンティティとコールバックのみで ViewModel 非依存で組めます）、余裕があれば後続で対象を広げてもよい構成です。

---

## 2/6: Batch A4f（ゴミ箱）

### 指摘事項
1. **重大度：中 — `TrashScreen.kt`（472〜483行目）**
   - **理由**：「完全削除まであと X日」は `Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(6.dp))` の背景つきピル型チップであり、先行基準に従い `caption` ではなく **`FurimaTheme.textRoles.badge`** にすべきです。
2. **重大度：中 — `TrashScreen.kt`（466〜471行目）**
   - **理由**：ゴミ箱商品カードの主価格（`formatter.format(displayPrice)`、元 `13.sp Bold`）が `body` になっています。`CompactItemCard.kt:276`（元 `13.sp Bold`）と同じ一覧カード主価格のため、`tnum` が効く **`FurimaTheme.textRoles.metric`**（＋ `FontWeight.Bold`）に揃えるべきです。

### 判断をお願いしたい点への回答
1. **機械変換の文脈不整合**：上記 2 点（期限ピル → `badge`、カード主価格 → `metric`）が不整合です。その他の割り当て、および A4c 準拠の `lineHeight = 16.sp` 残置（および対象外の `MaterialTheme.typography.titleMedium` 1 箇所）は問題ありません。
2. **新規 UI テスト未追加**：`TrashScreen` は `FleaMarketViewModel`（Room/DB）前提で切り離しが難しく、かつ本画面の主要ボタン類はいずれも `.minimumInteractiveComponentSize()` 等で固定高さを持たないため、理由つきで許容できます。

---

## 3/6: Batch A4g（PC連携）

### 指摘事項
1. **重大度：低 — `PcSyncScreen.kt`（369行目・648行目、および 79行目 `sp` import）**
   - **理由**：`AppRoles.kt` で既に `body` は `lineHeight = 18.sp`、`bodySmall` は `lineHeight = 17.sp` が定義済みです。そのため 369行目（`body` に `lineHeight = 18.sp`）と 648行目（`bodySmall` に `lineHeight = 17.sp`）の明示は役割定義と完全に同値で冗長です。この 2 箇所を削除すれば `import androidx.compose.ui.unit.sp` も除去でき、`.sp` 直接依存をゼロにできます。
2. **重大度：低 — `PcSyncScreen.kt`（763〜768行目）**
   - **理由**：「差分同期＆容量解放」ボタン（`weight(1.4f)`）が `body`（`13sp Bold`）＋ `maxLines = 1`（`overflow` 未指定）で、隣の「接続確認」（`weight(1f)`）と横並びになっています。360dp 端末で `1.5` 倍にした際に 1 行に収まらず末尾が切れる恐れがあるため、余力があれば `maxLines = 2`（または `TextOverflow.Ellipsis`）の検討余地があります（既存仕様の維持範囲なら経過観察可）。

### 判断をお願いしたい点への回答
1. **題字 `17sp`・カード見出し `16sp` → `title`、節見出し `15sp` → `body + Bold`**：妥当です（トップバー・第1カード・第2カードの視覚階層が保たれています）。
2. **機械変換の文脈整合性**：割り当て自体は適切です（500行目の「接続中／未接続」は背景なし＋8dpドット併記のため `caption` で基準通り）。上記 `lineHeight` 冗長指定のみ整理を推奨します。
3. **新規 UI テスト未追加**：`PcSyncScreen` も `FleaMarketViewModel` および権限・バーコードスキャナ依存が強いため、先行画面と同様の理由で許容できます。

---

## 4/6: Batch A4h（設定＆容量）

### 指摘事項
1. **重大度：中 — `SettingsStorageScreen.kt`（1030行目）**
   - **理由**：「設定を保存する」ボタン（`save_settings_button`）が `Modifier.fillMaxWidth().height(48.dp)` で高さ固定のままです。A4b レビュー是正（`ItemEditScreen` の保存・カメラボタンを `.heightIn(min = ...)` へ変更）と同様に、文字拡大 1.5 倍時や狭幅での折り返し時に文字切れを起こさないよう **`.heightIn(min = 48.dp)`** に変更すべきです。
2. **重大度：低 — `SettingsStorageHelpers.kt`（88行目・102行目）**
   - **理由**：`ExposedDropdownMenuBox` 内の `OutlinedTextField` / `DropdownMenuItem` は元から `fontSize` 未指定のため今回の移行対象外ですが、A4b で統一した `TemplateInsertDropdown`（`ItemEditHelpers.kt`）は `bodySmall` に揃えているため、後続で揃えると画面間の一貫性がより高まります。

### 判断をお願いしたい点への回答
1. **題字 `17sp`・ダイアログ `16sp` → `title`、節見出し `15sp` → `body + Bold`、「デフォルト」→ `badge`**：いずれも妥当です（「デフォルト」のみ背景つき `Surface` ピルのため `badge`、隣の「標準にする」`TextButton` は背景なしのため `caption` という線引きも基準通りです）。
2. **機械変換の文脈整合性**：文字役割の割り当てはすべて妥当です（実装上は上記 `save_settings_button` の固定 `.height(48.dp)` のみ是正推奨）。
3. **新規 UI テスト未追加**：`SettingsStorageScreen` 本体は ViewModel 前提のため許容できます（なお `SettingsStorageHelpers.kt` の `TemplateCategorySection` 自体は純UI部品なので、将来必要になったタイミングで単体テスト可能です）。

---

## 5/6: Batch A4i（売上分析）

### 指摘事項
1. **重大度：中 — `SalesAnalysisScreen.kt`（311〜323行目）**
   - **理由**：「利益率: $overallProfitMargin%」は `Box(modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primary).padding(horizontal = 8.dp, vertical = 3.dp))` の明確な**背景つきピル型バッジ**であり、先行基準どおり `caption` ではなく **`FurimaTheme.textRoles.badge`**（＋ `FontWeight.Bold`）を使うべきです。
2. **重大度：中 — `SalesAnalysisScreen.kt`（534行目）**
   - **理由**：「全売上データをCSVで出力 (Excel/共有)」ボタン（`export_csv_full_button`）が **`.height(50.dp)` 固定**のままです（本文相当の `body + Bold` でテキストも長め）。フォント拡大 1.5 倍時や狭幅で 2 行に折り返した際に上下が詰まって文字切れする恐れがあるため、**`.heightIn(min = 50.dp)`** に変更すべきです。
3. **重大度：低 — `SalesAnalysisScreen.kt`（331行目・337行目）**
   - **理由**：総売上金額・総純利益額に `title + Bold` を使うと、A4c と同じく `tnum`（等幅数字）が外れます。ロール定義の制約上やむを得ない扱いですが、数値専用の大ロールが必要になったら将来差し替える候補として把握しておくと良いです。

### 判断をお願いしたい点への回答
1. **総売上・総純利益 `20sp → title + Bold`**：現行 `AppTextRoles` に `16sp` 超のロールが無く、`metric (13sp)` に下げると画面主役の KPI が本文と同寸になってしまうため、A4c の純利益 `20sp` と揃えた `title + Bold` は妥当です。
2. **題字 `17sp → title`、節見出し `15sp → body + Bold`、機械変換の整合性**：上記「利益率」ピル（`caption → badge`）を除き、他の割り当ては文脈と整合しています。
3. **新規 UI テスト未追加**：`SalesAnalysisScreen` 本体は `FleaMarketViewModel` 前提のため許容できます（`InsightItemCard` や `SpeedTierRow` 等の切り出し部品は純 UI のため必要時に個別検証可能です）。

---

## 6/6: Batch A4j（カメラ＋拡大上限）

### 指摘事項
1. **重大度：中 — `Camera2ProControls.kt`（110〜116行目）**
   - **理由**：「Auto戻し」の `TextButton` が **`Modifier.height(32.dp)` 固定**かつ `contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)` になっています。`LocalDensity` を `1.3` 倍で頭打ちにしても `hud`（`11sp`、`lineHeight = 15sp`）の描画高さは約 `19.5dp` になり、端末フォントや Material3 最小高さとの兼ね合いで文字切れ・タップ領域不足（48dp 未満）の恐れがあります。固定 `.height(32.dp)` は **`.heightIn(min = 32.dp)`**（可能なら操作性向上のため `.heightIn(min = 48.dp)`、または `minimumInteractiveComponentSize()`）へ改めるべきです。
2. **重大度：中 — `CameraXCaptureDialog.kt`（879行目・907行目）・`Camera2ProControls.kt`（130行目）**
   - **理由**：`1.3` 倍上限の環境では `hud`（`11sp`）が実質 **`14.3sp`** 相当になりますが、以下の固定幅 `.width(...)` が残っており 2 行折り返し・見切れのリスクがあります。
     - `CameraXCaptureDialog.kt:879`：「明るさ」（3文字、`SemiBold`）に `Modifier.width(44.dp)`（`14.3sp × 3` で約 `43dp` 超になり「明る／さ」と折り返す危険）
     - `CameraXCaptureDialog.kt:907`：`"+2.0 EV"`（実質幅 `58dp - start 6dp = 52dp`、`Bold`）に `Modifier.width(58.dp)`
     - `Camera2ProControls.kt:130`：`"ISO: 3200"`（9文字）に `Modifier.width(74.dp)`
   - いずれも隣が `Slider(Modifier.weight(1f))` なので、固定 `.width(...)` ではなく **`.widthIn(min = ...)`** に変更すれば `1.3` 倍時にも折り返さず自然に Slider 側と幅を分け合えます。
3. **重大度：低 — カメラ画面内チップ類の `hud` 統一（`CameraXCaptureDialog.kt` 779/846/977行目、`Camera2ProControls.kt` 165/176/213行目）**
   - **理由**：`AppRoles.kt` 上、`hud` と `badge` は仕様が同一（`11sp / lineHeight 15sp / Medium`）のため描画上の実害はありませんが、A4a〜A4i の「背景つきピルは `badge`」と用語を区別していることを `PROGRESS.md` または `AppRoles.kt` コメントに一言明記しておくと、後続 A5 での色・調整時に迷いません。

### 判断をお願いしたい点への回答
1. **操作ラベル・チップ・数値をすべて `hud` とした点**：スペックが `badge` と同一であり、カメラプレビュー重畳 UI として一括調整可能に保つ意図から妥当です（上記「ルール明記」の低指摘のみ）。
2. **状態メッセージ `13sp`・「完了」ボタン → `body`、撮影エラー `12sp` → `bodySmall`**：妥当です。重要な状態通知・主要アクションが操作ラベルより一段大きく区別できています。
3. **拡大上限 `1.3` 倍と `LocalDensity` 差し替え方式**：
   - **上限 `1.3` 倍**：`hud (11sp)` ≒ `14.3sp`、`body (13sp)` ≒ `16.9sp` となり、可読性とプレビュー視認性のバランスとして妥当です（ただし上記指摘 1・2 の固定 `height(32.dp)` / `width(...)` は `1.3` 倍基準で見直しが必要です）。
   - **実装方式（入口ラッパー＋`CompositionLocalProvider`＋`CameraXCaptureDialogContent` 分離）**：Compose の `Dialog` / `AlertDialog` は親の `CompositionContext` を引き継ぐため、同じ配下にある `Camera2ProControlsPanel` や終了確認 `AlertDialog`（230行目）・直後プレビュー `PhotoPreviewDialog`（1145行目）にも `cappedDensity` が正しく効きます（なお、カメラ内から開いた `PhotoPreviewDialog` も上限 1.3 倍になる点は仕様上の自然な挙動として把握しておけば問題ありません）。
