# UI 改善計画 最終再レビュー 引き継ぎ書（2026-12-03）

このドキュメントは、Android UI 改善計画（Batch A0〜A5）および PC ダッシュボード UI 改善（Batch 1〜5）の実装コード全体に対する最終再レビューの引き継ぎ・結果報告書である。

## 1. 全体状況

- 現在のツリー: **v1.6 Build 31 / versionCode 1631**（Android UI 是正その5）。CI build-check **#105 成功**（全 56 単体テスト合格、ダッシュボード `node --test tools/tests/*.test.mjs` 全 21 件合格）。
- Android UI 改善計画は完了: A0（棚卸し）〜A5（色＋仕上げ）実装・push・CI 成功済み。**A6（動き）は実施しないことで確定**（2026-12-03、ユーザー決定。A0 棚卸しの推奨どおり）。
- ステータス／Muse ラベルチップの色（実測 3.2〜4.1:1、基準 4.5:1 未満のものがある件）は**現状維持で確定**（2026-12-03、ユーザー判断「特に違和感は無い」）。再提案しないこと。
- ダッシュボード UI 改善（Batch 1〜5）も完了・push・CI 成功済み。

## 1.5 ブラウザ側修正の実施と再レビュー依頼（2026-12-03 追加）

ユーザーの指示（2026-12-03「まずはブラウザ側から修正を始めてください」「修正と引き継ぎ書をコミットしてください。まずブラウザ側の再レビューを依頼します」）により、ブラウザ側の指摘（高 2・中 12・低 8）を **v1.6 Build 32** で修正し、本引き継ぎ書とあわせてコミットした。

### 実施内容（対象: `tools/web/dashboard.html`、`tools/tests/*.test.mjs`、バージョン表記、PROGRESS.md）

- **高 #5**: `#claude-custom-register-modal` に `role="dialog"` / `aria-modal` / `aria-label` を付与し、`initSafeModalBackdrops`・`initModalFocusManagement`・Escape チェーン（confirm の直後）へ登録。全 17 モーダルの登録漏れを検出する node テストを `dashboard-ui-phase6-16.test.mjs` に追加し、既存の §52 テストの対象も 16 モーダルへ拡張した。
- **高 #6**: 文字列リテラル化ヘルパー `jsStr`（`'` と `<` を unicode エスケープ化）を新設し、商品カードのコピーボタン 3 件へ適用。あわせて Muse ジョブ操作ボタン群（移動・取消・確認・エラー解消・カードへ移動）の ID 埋め込みも `jsStr` 化した（D5 低の是正を含む）。
- **中**: プリセット／定型文リストのアイコンボタンへ `aria-label` 追加。テンプレート選択行の `opacity-60` → `opacity-80`。参考画像ピッカーの入れ子ボタン解消（親の `role="button"` を外し実ボタン化、削除ボタンへ `aria-label`、img へ `alt`）。商品カード／ビューアー写真サムネイルへキーボード操作（Enter/Space）を追加。ギャラリー・写真ゴミ箱・フォルダ取込の失敗通知を `showToast` から `notifyError` へ変更。写真アップロード 3 経路（ビューアー／編集／新規登録）で全失敗・一部失敗を失敗として通知するよう変更。Muse ジョブ操作とまとめ作成／解除・削除・復元・完全削除・ゴミ箱空へ二重送信防止（`guardedOp` による実行中キーの再入抑止）を追加。
- **低**: 見出し `<label>` 5 件を `<span>` へ。ドロップゾーン 3 か所の file input ネスト解消と重複 inline `onclick` 削除。`py-0.2` → `py-px`。`scrollIntoView` の reduced-motion 対応。ライトボックス／写真ゴミ箱サムネイルの `src` エスケープと `alt` 追加。編集／追加モーダルの写真削除ボタンを 20px → 24px 化し `aria-label` 追加。テスト内の旧ファイル名表記を現行名へ整理。
- **見送り（低 1 件）**: `<button>` への一律 `type="button"` 付与は行わなかった。ダッシュボード内に `<form>` 要素が存在せず、submit として誤動作する経路がないため。
- 検証: node テスト **22/22 合格**（従来 21 件＋新規 1 件）。Kotlin 側の変更はバージョン表記のみのため、Android のコンパイル確認は CI に委ねる。

### 再レビュー依頼（レビュー担当エージェントへ）

- **対象**: Build 32 の差分（`tools/web/dashboard.html` と `tools/tests/` が中心。前バージョン Build 31 との差分を見てほしい）。
- **確認してほしい点**: (1) 上記の修正が §4 #5・#6 および §5 のブラウザ側指摘を正しく解消しているか。(2) 新たな不具合が入っていないか。特に `guardedOp` の再入抑止（早期 return・例外時にキーが残らないか）、`jsStr` のエスケープの正確さ、モーダル基盤登録によるフォーカス／Escape の優先順位の変化、参考画像ピッカーの構造変更（選択中バッジと削除ボタンの重なり・クリック範囲）。
- **結果の返し方**: この引き継ぎ書へ再レビュー結果を追記してコミットしてほしい（指摘があれば重大度と箇所、なければその旨）。
- Android 側（高 4・中 24・低 33）の修正はまだ着手していない。再レビューはブラウザ側を先にお願いしたい。

### Build 32 ブラウザ側再レビュー結果（2026-12-03 実施、コミット `66beecc` 差分監査）

- **検証**: `node --test tools/tests/*.test.mjs` **22/22 合格**。`66beecc` 全変更行および周辺コードの裏取りを完了（アプリコードは未変更）。
- **依頼 4 観点の確認結果**:
  1. **従来の高 2 件（§4 #5・#6）**: 解消済み（`#claude-custom-register-modal` の 3 基盤・`role="dialog"` 登録および商品カード／ジョブ操作の `jsStr` 化）。なおモーダル内カードに `event.stopPropagation()` は無いが、`bindSafeBackdropClose` が `e.target === el` を判定しているため内側クリックで閉じる不具合はない。
  2. **`guardedOp` の再入抑止**: 問題なし（`try { ... } finally { inFlightOps.delete(key); }` により `showConfirm` キャンセル等の早期 return・例外時も確実にキーが解放される）。
  3. **`jsStr` の正確さ**: `'`（`\u0027`）と `<`（`\u003c`）の対策は有効。ただし HTML 属性パーサー対策の `&` エスケープが未対応（下記 低 #1）。
  4. **モーダル基盤・参考画像ピッカー構造**: 問題なし（Escape は `confirm-modal` → `claude-custom-register-modal` → プレビュー系 → `photo-viewer-modal` の順で誤爆解消。ピッカーは親ボタンから実 `<button>` 化し `pointer-events-none` の「選択中」バッジ＋`z-10` 削除ボタンで重なり・操作性ともに正常）。

#### Build 32 再レビュー指摘（全 4 件: 高 1・中 1・低 2）

- **【高 1】`createItem` の写真アップロード失敗通知がデッドコード化**（`tools/web/dashboard.html:5844-5848`）
  - `closeAddModal()`（`L5777-5780`）が `clearPendingAddPhotos()` を呼んで `pendingAddPhotoFiles = []` にリセットした**後**で `if (pendingAddPhotoFiles.length > 0 && uploaded < pendingAddPhotoFiles.length)`（`L5846`）を判定しているため、`pendingAddPhotoFiles.length` が常に `0` になり `notifyError(...)` が絶対に発火しない。
  - 修正方針: `closeAddModal()` の前に `const expectedPhotos = pendingAddPhotoFiles.length;` を退避して判定に使う。
- **【中 1】Muse ジョブ操作・参考画像 API のエラー通知が自動消滅トーストのまま**（`tools/web/dashboard.html:3625, 3636, 3658, 3961, 4064, 4076, 4089, 4255`）
  - ギャラリー／写真ゴミ箱／フォルダ取込は `notifyError` へ移行済みだが、`dismissClaudeJobError`・`moveClaudeJob`・`ackClaudeJob`・`cancelClaudeJob`・`postViewerClaudeJob` および参考画像操作（`saveLightboxPhotoAsReference`・`deleteClaudeReference` 等）の失敗時は依然 `showToast('エラー: ' + e.message)` を使用しており不統一。
- **【低 1】`jsStr` が `&`（HTML 文字参照）を未エスケープ**（`tools/web/dashboard.html:3175-3177`）
  - `onclick='...'` 属性値は HTML パース時に文字参照がデコードされるため、タイトル等に `&quot;` 等の文字列リテラルが含まれると属性展開後に `"` となり JS 構文が破損する（`.replace(/&/g, '\\u0026')` 追加で防止可能）。
- **【低 2】一部サムネイルの `alt` 漏れとテスト網羅の軽微な不足**（`tools/web/dashboard.html:3115, 3585` / `tools/tests/dashboard-ui-phase6-16.test.mjs:123, 226`）
  - `renderItemCard`（`L3115`）と `renderClaudeReferencesGrid`（`L3585`）の `<img>` に `alt=''` が未設定。また `dashboard-ui-phase6-16.test.mjs:123` のテスト名が「全 16 モーダル」表記（実モーダル 17 個）、`L226` の Escape 検証も順序（`claude-custom-register-modal` が `photo-viewer-modal` より先か）までは未検証で、`notifyError`/`showConfirm`/`prefers-reduced-motion` のテストも引き続き未追加。

## 1.6 Build 32 再レビュー指摘への対応と再々レビュー依頼（2026-12-03 追加）

Build 32 の再レビュー（高 1・中 1・低 2）を受け、ユーザーの指示により **v1.6 Build 33** で是正し、本引き継ぎ書とあわせてコミットした。

### 対応内容

- **高（createItem の失敗通知デッドコード）**: 解消。`closeAddModal()` の前に `expectedPhotos` へ件数を退避し、判定と通知文に使うよう変更した（レビュー担当の指摘どおりの原因・方針）。
- **中（ジョブ操作・参考画像 API のエラー通知）**: `dismissClaudeJobError`・`moveClaudeJob`・`ackClaudeJob`・`cancelClaudeJob`・`postViewerClaudeJob`・`deleteClaudeReference`・`openClaudeReferenceFolder`・`saveLightboxPhotoAsReference` の失敗通知を `notifyError` へ統一した。
- **低 1（jsStr の & 未エスケープ）**: `jsStr` の先頭に `.replace(/&/g, '\\u0026')` を追加した。`&quot;` を含む文字列でも属性展開で構文が壊れないことをローカルで検証済み（往復復元も一致）。
- **低 2（alt 漏れ・テスト不足）**: 商品カードのサムネイルと参考画像一覧（管理グリッド）の img へ `alt=''` を追加。§52 テストは対象を全 17 モーダル（confirm-modal を追加）へ拡張しタイトルを「全 17 モーダル」へ是正。新規テストに Escape チェーンの処理順序（登録確認モーダルが写真ビューアーより先）の検証と `jsStr` の `&` エスケープの存在検証を追加した。
- 検証: node テスト **22/22 合格**（マージ済みツリーで確認）。

### 再々レビュー依頼（レビュー担当エージェントへ）

- **対象**: Build 33 の差分（Build 32 からの差分）。
- **確認してほしい点**: 上記 4 件が正しく解消しているか、特に `createItem` の退避タイミング（アップロードループ開始前に退避できているか）と、通知統一による副作用（成功通知まで変わっていないか）。新たな不具合があれば指摘してほしい。
- **結果の返し方**: 前回同様、この引き継ぎ書へ結果を追記してコミットしてほしい。
- Android 側の修正は未着手のまま。

### Build 33 ブラウザ側再々レビュー結果（2026-12-03 実施、コミット `311e05a` 差分監査）

- **判定: 指摘事項なし（ブラウザ側 UI 是正完了・OK）**
- **検証**: `node --test tools/tests/*.test.mjs` **22/22 合格**（アプリコード変更なし）。
- **依頼観点の確認結果**:
  1. **高（`createItem` の退避タイミング）**: `tools/web/dashboard.html:5823` でアップロードループ開始前かつ `closeAddModal()` 前に `const expectedPhotos = pendingAddPhotoFiles.length;` を退避し、`L5847` で `expectedPhotos` を使って `notifyError` 判定することを確認。解消済み。
  2. **中（8 関数の失敗通知統一と副作用）**: 変更 8 箇所（`L3625, 3636, 3658, 3961, 4064, 4076, 4089, 4255`）はいずれも `catch (e)` ブロック内のエラー通知のみであり、成功時の `showToast` 等への副作用なし。解消済み。
  3. **低 1（`jsStr` の `&` エスケープ）**: `.replace(/&/g, '\u0026')` を先頭に適用しており、HTML 属性パース時の文字参照デコード対策として妥当。解消済み。
  4. **低 2（`alt` 漏れ・テスト網羅）**: `L3115`・`L3585` の `alt=''` 追加、§52 テストの全 17 モーダル統一、Escape 処理順序（`regIdx < viewerIdx`）および `jsStr` の `&` エスケープ検証追加を確認。解消済み。

## 1.7 Android 側修正の実施とレビュー依頼（2026-12-03 追加）

ブラウザ側の完了後、ユーザーの指示（2026-12-03「android側の修正に入ってください」）により、Android 側の指摘（高 4・中 24・低 33）を **v1.6 Build 34** で是正した。本引き継ぎ書とあわせてコミットする（push はユーザーの承認を経て実施）。

### 対応内容（詳細は PROGRESS.md の Build 34 節）

- **高 4 件**: 全件是正。① 同期詳細ダイアログの再同期ボタンから `onDismiss()` を外し、`A3FeedbackUiTest` に「押しても閉じない（dismissCalls == 0）」検証を追加。② 詳細画面ボタン 3 件を `.heightIn(min = 48.dp)` 化。③ `ItemQuickActionDialog` 本文へ `verticalScroll` 追加。④ カメラ完了ボタンへ `disabledContentColor = Color.White` を追加し `.heightIn` 化＋ellipsis。
- **中 24 件**: 全件是正。タップ領域 48dp 化（期間トグルは視覚ピルを保ったまま外側で領域確保、PcSync の IconButton 3 件・アクセスログ TextButton、カメラ解像度ピル・EV リセット・EV/ISO スライダー、詳細の加工取消オーバーレイ 32→48dp）。クリック二重化の解消（編集・プレビュー・ゴミ箱の写真／カード選択を `toggleable` + `Role.Checkbox` 化、Checkbox は `onCheckedChange = null`。送信ダイアログの送り先は `selectable` + `Role.RadioButton`、番号／参考画像行は `toggleable` 化）。ハードコード色の移行（ステータスバッジ・同期ドット／文字・重大警告バナー・送信済みカードは意味色トークンへ、値はライトで同一。削除系は `colorScheme.error`、ジョブ取消は `claudeError` トークン、分析カードのアイコン色はテーマロール／トークンへ）。承認待ちバナーへの `minimumInteractiveComponentSize` と `Role.Button`。個別費用設定行の左カラム `weight(1f)` 化。プレビューの取得エラー文字を暗背景用の明赤 `0xFFFF8A80` へ（カメラ側と統一）。
- **低 33 件中 26 件**: 未使用 import 54 件削除（ItemListScreen 28、CameraXCaptureDialog 12、ItemEditScreen 4、SalesAnalysisScreen 4、ほか）。`onSelectToggle` 未使用パラメータ撤去（本体・呼び出し・テスト 3 ファイル）。`NumberFormat` の `remember` 化（2 ファイル）。ellipsis 追加、ダイアログ textRoles 適用、変数挿入行の FlowRow 化、`cameraPhotoUri` 撤去、売上分析への metric 適用、ゴミ箱の `lineHeight` 上書き撤去ほか。
- **見送り 7 件（理由）**: テストのパッケージ配置変更（実害なし・別種の機械的変更）、UI テスト強化 3 件（実コンポーザブル利用・FilterChip 高さ・ダイアログ拡大検証。テスト整備として別バッチが適切）、`ClaudeWorkflowController` の広域 catch（監視ループは CancellationException 再送出済み、残りは値取得フォールバックのため別途精査）、クイックアクション「まとめ解除」アイコン色 `0xFFE65100`（対応トークンがなく、新規トークン追加は設計判断のため現行維持）。

### レビュー依頼（レビュー担当エージェントへ）

- **対象**: Build 34 の差分（Android 29 ファイル。ブラウザ側はバージョン表記のみ）。
- **確認してほしい点**: (1) 高 4・中 24 の是正が正しいか。(2) 新たな不具合が入っていないか。特に `toggleable`/`selectable` 化した選択行のセマンティクスとクリック動作、期間トグルの二重 Box 化、PcSync の手動同期ボタン（直書き色を外し既定 primary に変更）の見た目、カメラ完了ボタンの無効時表示。(3) 見送り 7 件の判断が妥当か。
- **結果の返し方**: 従来どおり、この引き継ぎ書へ結果を追記してコミットしてほしい。
- ローカルでは Kotlin コンパイルができないため、コンパイルと単体テストは CI（build-check）の結果で確認する。

### Build 34 Android 側レビュー結果（2026-12-03 実施、コミット `397b505` 差分監査）

- **判定: 軽微〜中程度の要是正あり（高指摘 0 件 / 新規中 1 件〔4 箇所〕・既存中一部未完 1 件・低 4 件）**
- **検証**:
  - `git show 397b505` 全 31 ファイル（Android UI 22 / テーマ 1 / Web 関連 3 / テスト 4 / ドキュメント 1）の差分および関連ソースを突合監査。
  - `node --test tools/tests/*.test.mjs` **22/22 合格**（バージョン表記一致検証含む）。Android の全変更 `.kt` 26 ファイルに対し `import` 整合の静的点検を実施し、必須 `import` / `@OptIn` の欠落なしを確認（Kotlin 実コンパイル・Robolectric テストはローカル SDK 不在のため CI 確認対象）。
- **§1.7 確認観点ごとの検証結果**:
  1. **高 4・中 24（＋低 26）の是正妥当性**:
     - **高 4 件**: 全 4 件の是正を確認（解消）。
       - ① `ItemListHeaderComponents.kt:275-286` `SyncStatusDetailDialog` の再同期ボタンから `onDismiss()` 除去＋`A3FeedbackUiTest.kt:43-61` へ `dismissCalls == 0` 検証追加。
       - ② `ItemDetailScreen.kt:530-585` 下部アクションボタン 3 件（`share_photos_button` / `export_to_gallery_button` / `copy_listing_text_button`）を `.heightIn(min = 48.dp)` へ統一。
       - ③ `ItemQuickActionDialog.kt:241-244` 本文 `Column` へ `.verticalScroll(rememberScrollState())` 追加＋タイトル `maxLines = 1, overflow = TextOverflow.Ellipsis` 追加。
       - ④ `CameraXCaptureDialog.kt:1122-1146` 完了ボタンへ `disabledContentColor = Color.White`・`.heightIn(min = 48.dp)`・`overflow = TextOverflow.Ellipsis` 追加。
     - **中 24 件**: 23 件は解消（48dp タップ領域確保、`toggleable`/`selectable` 化による二重クリックノード解消、意味色トークン／`colorScheme.error` 移行、承認待ちバナー、個別費用行 `weight(1f)`、プレビューエラー文字の明赤 `0xFFFF8A80` 統一）。ただし **`05_edit_detail` 中 #3 の一部（`ItemDetailScreen.kt:668-688` サマリーカード内の未設定 `textRoles`）が未反映のまま残存**（下記参照）。
     - **低 26 件**: おおむね解消（ただし Build 34 編集による不要化分を含め未使用 import 13 件が残存）。
  2. **新規不具合・挙動点検**:
     - **`toggleable` / `selectable` 選択行（要修正・新規中指摘あり）**: `ItemEditScreen.kt:1182-1199, 1286-1304`（親 `Box(.size(48.dp))`）と `TrashScreen.kt:404-422`（`Card` 全体 88dp 超）は正常。一方、`PhotoPreviewDialog.kt:427-450` と `ClaudeSendDialog.kt:443-507` の 4 行は `Checkbox(onCheckedChange = null)` / `RadioButton(onClick = null)` 化したことで M3 内部の 48dp 領域付与が外れ、**親 `Row` に `.minimumInteractiveComponentSize()` / `.heightIn(min = 48.dp)` が無いためタップ領域が 48dp 未満へ縮小している**（詳細下記）。
     - **期間トグル二重 `Box`（`ItemListScreen.kt:438-468`）**: 外側 `Box(.minimumInteractiveComponentSize().clickable(role = Role.RadioButton).semantics { selected = isSelected })` と内側視覚ピル `Box` の分離は意図どおり機能。ただし 3 連 `48dp` 化で左ブロック最小幅が約 `152dp` へ広がったため、右側集計 `Row` との狭幅競合に注意が必要（低）。
     - **`PcSyncScreen.kt:748-764` 手動同期ボタン**: 直書き `0xFF4F46E5` を外し既定 `Button`（`primary` / `onPrimary`）へ変更。隣の「接続確認」（`OutlinedButton`）との視覚階層およびテーマ連動コントラストともに **問題なし**。
     - **`CameraXCaptureDialog.kt:1122-1126` カメラ完了ボタン無効時表示**: `disabledContentColor = Color.White` により暗背景で文字が沈む高指摘は解消済み。ただし完全不透明の白は活性テキストと同輝度のため、無効らしさの視認向上には半透明白（例: `alpha = 0.55f〜0.65f`）の検討余地あり（低）。
  3. **見送り 7 件の妥当性**:
     - テストのパッケージ配置変更（1 件）・UI テスト強化（3 件）・クイックアクション「まとめ解除」アイコン色 `0xFFE65100`（1 件）の切り離し判断はいずれも **妥当**。
     - `ClaudeWorkflowController.kt` の広域 `catch`（1 件）についても、監視ループ（`L523-525`）は `CancellationException` 再送出済みであり、UI 是正バッチから切り離して別バッチ精査とする判断は **妥当**（なお `resolveBundleUuids` `L319`・`L410` 等 `suspend` 内ループの `catch (_: Exception)` は残っているため後続精査対象として妥当）。

- **Build 34 残存・新規指摘一覧**:
  - **【中 1・新規回帰】`PhotoPreviewDialog.kt` / `ClaudeSendDialog.kt` の選択行 4 箇所でタップ領域が `48dp` 未満へ縮小**:
    - `PhotoPreviewDialog.kt:427-450`（「Muse に送る写真に含める」`Row.toggleable` + `Checkbox(onCheckedChange = null)`：高さ約 `20〜24dp` へ縮小）。
    - `ClaudeSendDialog.kt:443-458`（「送り先」`Row.selectable` + `RadioButton(onClick = null)` + `.padding(vertical = 2.dp)`：2 行テキストでも約 `40dp` 台前半で `48dp` 未満）。
    - `ClaudeSendDialog.kt:463-475`（「番号を振る」`Row.toggleable` + `Checkbox(onCheckedChange = null)` + `.padding(vertical = 2.dp)`：高さ約 `24dp` へ縮小）。
    - `ClaudeSendDialog.kt:488-507`（「参考画像を添付する」`Row.toggleable` + `Checkbox(onCheckedChange = null)` + `.padding(vertical = 2.dp)`：同上）。
    - **原因と対処**: Material 3 の `Checkbox` / `RadioButton` は `onCheckedChange` / `onClick` に `null` を渡すと内部の `.minimumInteractiveComponentSize()` が適用されない。これら 4 つの親 `Row` へ `.minimumInteractiveComponentSize()`（または `.heightIn(min = 48.dp)`）を付与すること。
  - **【中 2・既存未完】`ItemDetailScreen.kt:668-688` 売上・利益サマリーカード内の `textRoles` 不統一が残存（旧 `05_edit_detail` 中 #3 の一部）**:
    - 同カード内の「出品設定価格」（`L663-664`：`bodySmall` / `metric`）・「売却成立日時」（`L673-674`：`bodySmall`）と並びながら、「実際の売却価格」（`L668-669`）・「販売手数料」（`L679-680`）・「送料」（`L683-684`）・「梱包材・経費」（`L687-688`）のラベル／金額 `Text` 8 件が `style` 未指定のまま残っている（ラベル `FurimaTheme.textRoles.bodySmall`・金額 `FurimaTheme.textRoles.metric` へ統一が必要）。
  - **【低 1】`ItemListScreen.kt:430-494` 期間トグルと右側集計行の横幅競合**:
    - 左側期間トグルが `48dp × 3 + 4dp × 2 = 152dp` となり狭幅端末（360dp 等）・文字拡大時の余裕が減少。親 `Row`（`L430`）および右側集計 `Row`（`L472`）に `Modifier.weight(...)` がないため、「売上: ...」テキストが残り幅を占めると後続の利益額 `Text` が押し出されて見えなくなる恐れがある（右側 `Row` または「売上」側に `weight(1f, fill = false)` 等の配分、および `L438` への `.selectableGroup()` 追加が望ましい）。
  - **【低 2】`CameraXCaptureDialog.kt:1122-1126, 776-797` 無効ボタン表現と解像度ピル背景サイズ**:
    - 完了ボタン `disabledContentColor = Color.White` は可読性を回復したが、活性テキストと同明度のため無効らしさには `Color.White.copy(alpha = 0.55f〜0.65f)` 等の方が明瞭。また解像度ピル（`L779-789`）は `Surface` 自体へ `.minimumInteractiveComponentSize()` を付けたため背景塗りピル自体が高さ `48dp` に伸びる（機能上は問題なし）。
  - **【低 3】未使用 `import` の残存（10 ファイル計 13 件）**:
    - Build 34 の変更により不要化したものを含め以下が残存：`Camera2ProControls.kt:28`（`height`）、`CameraXCaptureDialog.kt:3,9,14`（`Context`, `Range`, `CameraSelector`）、`ClaudeJobCancelDialog.kt:14`（`Color`）、`ItemQuickActionDialog.kt:62`（`File`）、`ListingValidationBanner.kt:26`（`Color`）、`CompactItemCard.kt:40`（`sp`）、`ItemListHeaderComponents.kt:43`（`sp`）、`ItemListScreen.kt:42,90`（`Card`, `sp`）、`SettingsStorageScreen.kt:70`（`Color`）、`TrashScreen.kt:68`（`sp`）。
  - **【低 4】軽微なセマンティクス／スタイル補足**:
    - `ClaudeSendDialog.kt:442`（送り先 `RadioButton` 列）および `ItemListScreen.kt:438`（期間トグル `Row`）へ `.selectableGroup()` が未付与。`ItemDetailScreen.kt:446`（`TopAppBar` タイトル `Text(currentItem.title)`）は長文時の `maxLines = 1, overflow = TextOverflow.Ellipsis` / `textRoles.title` 未指定。

## 1.8 Build 34 レビュー指摘への対応と再レビュー依頼（2026-12-03 追加）

Build 34 のレビュー（高 0・中 2・低 4）を受け、**v1.6 Build 35** で是正した。本引き継ぎ書とあわせてコミットする（push はユーザーの承認を経て実施）。

### 対応内容

- **中 1（選択行 4 箇所のタップ領域縮小）**: 解消。`PhotoPreviewDialog` の選択行と `ClaudeSendDialog` の送り先／番号／参考画像の 3 行、親 Row へ `.minimumInteractiveComponentSize()` を付与した。
- **中 2（詳細サマリーカードの textRoles 未統一）**: 解消。「実際の売却価格」「販売手数料」「送料」「梱包材・経費」のラベル 4 件へ `textRoles.bodySmall`、金額 4 件へ `textRoles.metric` を適用し、同カード内の既存行と統一した。
- **低 1（期間トグルと集計行の横幅競合）**: 集計 Row へ `weight(1f, fill = false)` と右寄せ（`Arrangement.End`）・開始パディングを付与し、「 | 利益: 」にも `maxLines = 1` を追加した。
- **低 2（カメラ）**: 完了ボタンの `disabledContentColor` を `Color.White.copy(alpha = 0.6f)` へ変更。解像度ピルは `minimumInteractiveComponentSize` と `clickable` を外側の `Box` へ移し、背景ピル自体は元の高さに戻した（testTag は Box 側へ移設）。
- **低 3（未使用 import 13 件）**: 全件削除。削除前に単語境界での未使用を再確認済み（例: `CameraSelector` はローカル関数名 `buildCameraSelector` の部分一致のみ、`Color` は `containerColor` 等の部分一致のみ）。
- **低 4（セマンティクス補足）**: 期間トグル行と送信ダイアログの送り先リスト（`Column` で包んで付与）へ `.selectableGroup()` を追加。詳細画面 TopAppBar のタイトルへ `textRoles.title`・`maxLines = 1`・ellipsis を適用した。

### 再レビュー依頼（レビュー担当エージェントへ）

- **対象**: Build 35 の差分（Build 34 からの差分）。
- **確認してほしい点**: 中 2 件・低 4 件が解消しているか。特に解像度ピルの構造変更（Box 化）でクリックと testTag の参照が保たれているか、送り先リストを包んだ `Column` のレイアウト崩れがないか。
- **結果の返し方**: 従来どおり、この引き継ぎ書へ結果を追記してコミットしてほしい。
- ローカルでは Kotlin コンパイルができないため、コンパイルと単体テストは CI（build-check）の結果で確認する。

## 2. この再レビューの目的と範囲

- 目的: UI 改善で変更したコード全体を最終再レビューし、見落としを洗い出す。
- 対象は Build 31 ツリーの実ファイル全文。単位分割:
  - Android 12 単位: `01_theme`（テーマ基盤＋テスト）/ `02_list`（一覧）/ `03_list_parts`（カード・ヘッダー）/ `04_edit`（編集）/ `05_edit_detail`（編集ヘルパー・詳細）/ `06_claude_dialogs`（送信系ダイアログ）/ `07_other_dialogs`（その他ダイアログ）/ `08_photo_preview` / `09_trash_pcsync` / `10_settings` / `11_sales_camera2` / `12_camera`
  - ブラウザ 7 単位: `D1`〜`D6`（`tools/web/dashboard.html` を 1000 行ずつ分割）/ `D7_tests`（ダッシュボード用 node テスト一式）
- 観点: テキスト役割の使い方、色（中性色の直書き・意味色）、操作性・a11y（48dp・height 固定・キーボード／フォーカス管理）、import の過不足、テストの妥当性、その他不具合（XSS・二重送信・エラー通知等）。

## 3. 進捗（全 19 単位完了）

- **完了（先行 Gemini レビュー）: Android `01_theme`〜`07_other_dialogs`**（7 単位、コード裏取り済み）。
- **完了（引継エージェントによる実ファイル全行監査）: Android `08_photo_preview`〜`12_camera`（5 単位）および ブラウザ `D1`〜`D6`・`D7_tests`（7 単位）**。
  - Gemini 3 キー当日枠切れ後の引き継ぎ指示に基づき、`app/`・`tools/web/dashboard.html`（全 5,996 行）・`tools/tests/*.test.mjs` の実ファイル全文を直接精査し、`node --test tools/tests/*.test.mjs`（21/21 合格）および未使用 import 解析で裏取りした。
- 当初は**レビューのみ完了しており、アプリのコード修正は未実施・未承認**だったが、その後のユーザー指示によりブラウザ側の修正を実施した（§1.5 参照）。Android 側の修正は未実施。

## 4. 高重大度の指摘（全 6 件、いずれもコードで裏取り済み・実在する）

1. **【Android `03_list_parts`】再同期ボタンがダイアログを閉じてしまい、結果表示の仕様と矛盾**
   - `ui/screens/ItemListHeaderComponents.kt` の `SyncStatusDetailDialog`：「今すぐ再同期」ボタンの `onClick` が `onDismiss()` を先に呼ぶ。呼び出し元（`ItemListScreen.kt`）の `onDismiss` はダイアログを閉じ、かつ `syncRetryMessage` をクリアする。そのため Batch A3 で入れた「再同期の結果はダイアログ内に表示する」仕様が成立していない（同期自体は走るが結果が見えない）。
   - 修正方針: 再同期ボタンの `onClick` から `onDismiss()` を外し、ダイアログを開いたまま結果を表示する。あわせて `A3FeedbackUiTest` に「押しても閉じない」検証を追加する。

2. **【Android `05_edit_detail`】詳細画面のアクションボタン 3 件が `.height(48.dp)` 固定**
   - `ui/screens/ItemDetailScreen.kt`（ZIP 共有 Button、2 列の OutlinedButton「ギャラリーに保存」「出品文をコピー」）。フォント拡大時にラベルが折り返すと上下が欠ける。他画面で是正済みの `.heightIn(min = 48.dp)` へ揃える。

3. **【Android `07_other_dialogs`】ItemQuickActionDialog の本文 Column に縦スクロールがない**
   - `ui/components/ItemQuickActionDialog.kt` の `text` スロット内 `Column` に `verticalScroll` がなく、MergeItemsDialog / BatchEditDialog と作りが揃っていない。最大 5 つのアクションカード＋ステータスチップ列があるため、フォント拡大時や低丈端末で見切れるおそれがある。

4. **【Android `12_camera`】カメラ画面「完了」ボタンの無効時コントラスト欠落と `.height(48.dp)` 固定**
   - `ui/components/CameraXCaptureDialog.kt`（L1129-1138, `camerax_done_button`）：`disabledContainerColor = Color.White.copy(alpha = 0.16f)` を指定しつつ `disabledContentColor` が未指定のため、ライトテーマ時は暗い既定 `onSurface` 文字が黒背景に沈みほぼ読めない。加えて `.height(48.dp)` 固定＋`maxLines = 1`（`overflow` なし）となっており、他画面基準（`.heightIn(min = 48.dp)`）と不統一。

5. **【Browser `D2`（関連 HTML `D1`）】`#claude-custom-register-modal` のモーダル基盤漏れと Escape 誤爆**
   - `tools/web/dashboard.html`（L796, L1661-1685, L1821-1848）：17 個あるモーダルのうち `#claude-custom-register-modal` のみが `initSafeModalBackdrops()`・`initModalFocusManagement()`・グローバル `Escape` キーハンドラの 3 箇所から漏れている（`D1:796` でも `role="dialog"` / `aria-modal="true"` / `aria-label` が欠落）。
   - このモーダルは `photo-viewer-modal`（`z-50`）の上（`z-[60]`）に開くため、表示中に `Escape` を押すと **手前の登録確認モーダルが閉じず、背面の `#photo-viewer-modal` が閉じて取り残される**。Tab も背景へ抜け、フォーカス復元もされない。

6. **【Browser `D4`】商品カードコピーボタンの `onclick` シングルクォート未エスケープ**
   - `tools/web/dashboard.html`（L3123, L3126, L3129）：商品カードの「題名」「説明」「価格」コピーボタンが `onclick='copyText(${JSON.stringify(...)}, ...)'` とシングルクォート属性内に `'` 未エスケープで値を埋め込んでいる。商品名や説明文に `'`（アポストロフィ、例: `Men's`）が含まれると属性構文が途中で切れ、コピー不能および属性インジェクション（XSS）の原因になる。

## 5. 全 19 単位の指摘サマリ

### Android（12 単位: 高 4・中 24・低 33）

- **01_theme**（低 2）: 未使用 import。テストファイルのパッケージ配置がアプリ階層と不一致。
- **02_list**（中 1・低 4）: 中 = 期間トグル（今週/今月/全期間）のタップ領域が 48dp 未満。低 = 拡大時の横幅の取り合い、maxLines=1 に ellipsis なし、未使用 import 31 件、FilterChip 高さ検証の弱さ。
- **03_list_parts**（高 1・中 2・低 3）: 高 = §4 #1。中 = 通常画面テキストへのハードコード色の残存、価格・利益 Row の幅制御不足。低 = 未使用パラメータ `onSelectToggle` と選択判定の不整合、未使用 import、NumberFormat の再生成。
- **04_edit**（中 3・低 4）: 中 = 承認待ちバナーのタップ領域とセマンティクス、写真選択 Checkbox のクリックノード二重化、「個別費用設定」行で Switch を圧迫しうるレイアウト。低 = 見出しの textRoles 適用漏れ（titleMedium 直指定）、未使用 import 5 件、書き込み専用変数 `cameraPhotoUri` の残存 等。
- **05_edit_detail**（高 1・中 3・低 1）: 高 = §4 #2。中 = 加工ラベル取消オーバーレイのタップ領域 32dp（詳細側はセマンティクスも不足）、通常 UI への Color.White/Red・色コード直書き、textRoles 適用漏れと同一カード内の不統一。低 = UI テストが実コンポーザブルを呼んでおらず検知力が弱い。
- **06_claude_dialogs**（中 1・低 5）: 中 = 破壊的アクションボタンの背景色 `Color(0xFFE11D48)` 直書き（意味色トークン未使用）。低 = 本文への textRoles 未指定（AlertDialog 既定へフォールバック）、テンプレート名トグルのタップ領域、行セマンティクスの不足・重複、CancellationException の捕捉、ellipsis なし 等。
- **07_other_dialogs**（高 1・中 4・低 2）: 高 = §4 #3。中 = textRoles 移行漏れ（bodySmall 直指定）、ステータス色・中性色のハードコード残存、重大警告の配色がライト前提で通常警告と不整合、テストがバナーのみでダイアログ群の拡大検証が漏れている。低 = 商品名 1 行テキストの ellipsis なし、未使用 import。
- **08_photo_preview**（中 2・低 2）— `PhotoPreviewDialog.kt`（710 行）:
  - 中: (1) L425-448 写真選択行の `Row.clickable` と子 `Checkbox.onCheckedChange` によるクリック可能ノード二重化＋`Role.Checkbox` 未指定。(2) L204/352 (`Color.Red`)・L408 (`0xFFE11D48`) 直書き、および L523（`fetchErrorMessage`）が暗色背景（`Color.Black.copy(alpha = 0.55f)`）上で `MaterialTheme.colorScheme.error` をそのまま使い低コントラスト（`CameraXCaptureDialog.kt:942` の `0xFFFF8A80` と不統一）。
  - 低: (1) L414「ジョブを取り消す」・L463「選択中 N枚を Muse に送る」が `softWrap = false` のまま `maxLines`/`TextOverflow.Ellipsis` なし。(2) L205-206 削除確認 `AlertDialog` の `title`/`text` が `FurimaTheme.textRoles` 未指定。
- **09_trash_pcsync**（中 4・低 3）— `TrashScreen.kt`（598 行）・`PcSyncScreen.kt`（774 行）:
  - 中: (1) `PcSyncScreen.kt:297, 312, 602` の `IconButton` 3 件が `.size(32.dp)` / `.size(28.dp)` で `48.dp` 未満。(2) `PcSyncScreen.kt:349-360`「アクセスログを見る」`TextButton` が `contentPadding = PaddingValues(0.dp)` で `.minimumInteractiveComponentSize()` なし。(3) `PcSyncScreen.kt:234, 243, 494, 503, 580-628, 754` で `FurimaTheme.semanticColors` を使わず状態ドット／文字色（`0xFF10B981`, `0xFF94A3B8`, ダーク時低コントラストな `0xFF047857`）・`missingOriginalItems` カード（ライト前提 `0xFFF0F9FF`, `Color.White`, `0xFF075985`）・手動同期ボタン（`0xFF4F46E5`）を直書き。(4) `TrashScreen.kt:404-423` 選択モード時に `Card.clickable` と子 `Checkbox` が二重化＋`Role.Checkbox` 未指定。
  - 低: (1) `PcSyncScreen.kt:38` 未使用 import 1 件（`Icons.Default.Warning`）。(2) `PcSyncScreen.kt:762-766`「差分同期＆容量解放」が `maxLines = 1` で `overflow` なし。(3) `TrashScreen.kt:357` 空状態見出しの `MaterialTheme.typography.titleMedium` 直指定・`L333` `lineHeight = 16.sp` 上書き・`TrashScreen.kt:105, 152, 197, 232`／`PcSyncScreen.kt:107, 108, 141` の `AlertDialog`/`TopAppBar` で `textRoles` 未指定。
- **10_settings**（中 1・低 3）— `SettingsStorageScreen.kt`（1,062 行）・`SettingsStorageHelpers.kt`（165 行）:
  - 中: (1) `SettingsStorageScreen.kt:382, 561` プリセット／テンプレート削除 `AlertDialog` のアイコンに `Color.Red` 直書き、確認ボタン（`L386, L565`）も `MaterialTheme.colorScheme.error` ではなく既定の `primary` 色。
  - 低: (1) `SettingsStorageScreen.kt:57-59` 未使用 import 3 件（`DropdownMenuItem`, `ExposedDropdownMenuBox`, `ExposedDropdownMenuDefaults`）。(2) `SettingsStorageScreen.kt:521-539` 変数挿入行が水平 `Row`（`FlowRow` 未対応）＋ `L218, 304, 383, 562` `AlertDialog` の `textRoles` 未指定。(3) `SettingsStorageHelpers.kt:88-109` テンプレート選択ドロップダウンの `textRoles.bodySmall` 未適用。
- **11_sales_camera2**（中 2・低 2）— `SalesAnalysisScreen.kt`（601 行）・`Camera2ProControls.kt`（397 行）:
  - 中: (1) `Camera2ProControls.kt:144` ISO `Slider` が `.height(28.dp)` 固定で `48.dp` 未満。(2) `SalesAnalysisScreen.kt:394, 407, 420, 431` `InsightItemCard` の `iconTint` がライト前提の固定色（`0xFF7C3AED`, `0xFFE65100`, `0xFF2E7D32`, `0xFF1565C0`）直書きで `FurimaTheme.semanticColors` 未使用。
  - 低: (1) 未使用 import 計 5 件（`SalesAnalysisScreen.kt:21, 39, 40, 54` 4 件 + `Camera2ProControls.kt:30` 1 件）。(2) `SalesAnalysisScreen.kt:283-288, 364-366, 485-495, 596` 副次金額・件数テキストに `textRoles.metric`（`tnum`）未適用、期間 `FilterChip` ラベルに `maxLines`/`overflow` ガードなし。
- **12_camera**（高 1・中 1・低 2）— `CameraXCaptureDialog.kt`（1,196 行）※密度上限 `1.3f` と `textRoles.hud` は Build 24 確定仕様のため除外:
  - 高: §4 #4（L1129-1138「完了」ボタンの `disabledContentColor` 欠落＋`.height(48.dp)` 固定）。
  - 中: (1) L785-805 解像度トグルピル（縦 `padding(5.dp)` 約 25dp）・L925-932 `"0.0 EV"` リセット（`Text.clickable`・48dp 未満かつ `Role.Button` なし）・L917 EV `Slider`（`.height(32.dp)` 固定）の 3 箇所が `48.dp` タップ領域未満。
  - 低: (1) L3..75 未使用 import 15 件（Camera2 分離時の残骸等）。(2) L251-252 `showCloseConfirm` `AlertDialog` の `title`/`text` が `textRoles` 未指定。

### ブラウザ（7 単位: 高 2・中 12・低 8）

- **D1**（中 2・低 1）— `tools/web/dashboard.html` L1-1000:
  - 中: (1) L796 `#claude-custom-register-modal` のみ `role="dialog"` / `aria-modal="true"` / `aria-label` が欠落（アニメーション CSS とスクリーンリーダー対象から外れる）。(2) L564-569 `#photo-drop-zone`（`role="button"`）内に `<input type="file">` がネスト、また L915/949 等に入力要素を伴わない見出し `<label>` が残存。
  - 低: (1) L73, L81-86, L289, L292, L305-323, L579 等で `<button>` に `type="button"` が未指定。
- **D2**（高 1・低 1）— `tools/web/dashboard.html` L1001-2000:
  - 高: §4 #5（L1661-1685, L1821-1848 `#claude-custom-register-modal` がバックドロップ閉鎖・フォーカストラップ／復元・`Escape` 処理から全漏れし、`Escape` で背面ビューアーが閉じる）。
  - 低: (1) L1278 `sr-only` ラベルが旧称「信頼済みClaude IP」のまま。
- **D3**（中 2）— `tools/web/dashboard.html` L2001-3000:
  - 中: (1) L2209-2210（および L2183-2184）設定画面プリセット・定型文リストのアイコンのみボタン（編集・削除）に `aria-label` なし（L2209-2210 は `title` もなし）。(2) L2059, L2073 `#viewer-claude-picker` 未選択行の `opacity-60` により白背景上の文字コントラストが WCAG AA（4.5:1）未満。
- **D4**（高 1・中 2・低 2）— `tools/web/dashboard.html` L3001-4000:
  - 高: §4 #6（L3123, L3126, L3129 コピーボタンの `onclick` シングルクォート内未エスケープ）。
  - 中: (1) L3741-3747 `renderClaudeReferencePickerGrid` で `role="button"` の親 `<div>` 内に削除 `<button>` をネスト＋削除ボタン `aria-label` なし＋L3563/3743 `<img>` `alt` なし。(2) L3097 商品カードサムネイルがマウス専用のため、拡大ボタンのないゴミ箱タブ（`TRASH`）でキーボードから写真ビューアーを開けない＋L3132, L3148-3149 アイコンボタンに `aria-label` なし。
  - 低: (1) L3088-3092 無効な Tailwind クラス `py-0.2`。(2) L3912 `scrollIntoView({ behavior: 'smooth' })` が `prefers-reduced-motion` 未考慮。
- **D5**（中 2・低 1）— `tools/web/dashboard.html` L4001-5000:
  - 中: (1) L4317, L4388, L4399, L4606, L4884, L4911, L4940, L4983, L5001-5007 ギャラリー／写真ゴミ箱／アップロード失敗が `notifyError` ではなく自動消滅する `showToast` を使用し、`uploadPhotoFiles` は全失敗時も `'0枚の写真を追加しました！'` と通知する。(2) L4416-4417/4506/4752 `<img>` に `alt` なし（L4506 `pUrl` に `escapeHtml` なし・L4416 サムネイルはマウス専用）、また L4021-4023/4028-4067 の Muse ジョブ操作に二重押下防止なし。
  - 低: (1) L4014, L4021-4023 `onclick='...'` 内の UUID 等にクォートエスケープなし（実値は英数字・ハイフン中心）。
- **D6**（中 3・低 1）— `tools/web/dashboard.html` L5001-5996:
  - 中: (1) `submitMerge`（L5064-5110）・`unmergeItem`（L5112）・`deleteItem`/`restoreItem`/`permanentDeleteItem`/`emptyTrash`（L5558-5659）に実行中ボタン無効化／二重送信防止なし（確認なしの `restoreItem` 含む）。(2) `uploadEditPhotoFiles`（L5452-5459）が全失敗時でも `'0枚の写真を追加しました！'` トーストを出し、`createItem`（L5787-5809）も写真アップロード失敗を通知せず完了扱い。(3) L5413-5415, L5714-5716 `<img tabindex="0" role="button">` や `alt` 欠落、20px (`w-5 h-5`) 削除ボタンの `aria-label` 欠落・狭小タップ領域。
  - 低: (1) L5403-5406, L5706-5709 ドロップゾーン `<div>` 内に `<input type="file">` がネストし、HTML 側 `onclick` と `setupModalPhotoDropZone`（L5141）の `.onclick` 代入が重複。
- **D7_tests**（中 1・低 2）— `tools/tests/*.test.mjs`:
  - 中: (1) `dashboard-ui-phase6-16.test.mjs` が旧 §51/§52（15 モーダル等）のみの検証で、Batch 1〜5 改善項目（`notifyError`/`showConfirm`/`confirm-modal` フォーカス管理・`prefers-reduced-motion`）および全 17 モーダル（`#claude-custom-register-modal` の漏れ）の自動テストが欠落。
  - 低: (1) `claude-label.test.mjs:2`・`photo-sync-integrity-build17.test.mjs:2, 29, 88, 95` に旧ファイル名 `DashboardHtml.cs` の表記が残存（実読込先は `tools/web/dashboard.html`）。(2) 各テストの `extractBlock` / `extractJsBlock` が文字列・コメント内の `{` / `}` を無視しない簡易波括弧カウント。

### 総合計（全 19 単位）

- **Android 12 単位**: 高 4・中 24・低 33
- **ブラウザ 7 単位**: 高 2・中 12・低 8
- **全体合計**: **高 6・中 36・低 41**

## 6. レビュー運用のルール（経緯と維持事項）

- Gemini API 運用時（`custom.gemini-api`〜`3`、モデル `gemini-4-hydrogen` 等）の 3 キー上限・17:00 JST リセット・lite 不使用・429/503 制御ルールは引き続き有効。
- 指摘はコード裏取り必須とし、確認済み仕様（A6 不実施・ステータス／Muse チップ色現状維持・`CameraXCaptureDialog` の密度上限 `1.3f` / `hud` 役割）を除外して扱う。
- この引き継ぎ書更新時点では**修正は未実施・未承認**。修正着手の前に必ずユーザーの承認を仰ぐこと。
- GitHub への push は原則ユーザーの承認が毎回必要。ただし本引き継ぎ書の更新・コミットはユーザーの指示によるもの。

## 7. 次にやること

1. ブラウザ側（Build 33）: **再々レビュー完了・指摘なし（クローズ）**。
2. Android 側: Build 35 で Build 34 レビューの残存指摘（中 2・低 4）を是正済み。レビュー担当エージェントによる再レビュー待ち（§1.8 の依頼を参照）。見送り 7 件は別バッチ管理のまま。
