# UI 改善計画 最終再レビュー 引き継ぎ書（2026-12-03）

このドキュメントは、Android UI 改善計画（Batch A0〜A5）および PC ダッシュボード UI 改善（Batch 1〜5）の実装コード全体に対する最終再レビューの引き継ぎ書である。コミットを見た別の担当（エージェント）が、そのまま作業を引き継げるように書く。

## 1. 全体状況

- 現在のツリー: **v1.6 Build 31 / versionCode 1631**（Android UI 是正その5）。CI build-check **#105 成功**（全 56 単体テスト合格）。
- Android UI 改善計画は完了: A0（棚卸し）〜A5（色＋仕上げ）実装・push・CI 成功済み。**A6（動き）は実施しないことで確定**（2026-12-03、ユーザー決定。A0 棚卸しの推奨どおり）。
- ステータス／Muse ラベルチップの色（実測 3.2〜4.1:1、基準 4.5:1 未満のものがある件）は**現状維持で確定**（2026-12-03、ユーザー判断「特に違和感は無い」）。再提案しないこと。
- ダッシュボード UI 改善（Batch 1〜5）も完了・push・CI 成功済み。

## 2. この再レビューの目的と範囲

- 目的: UI 改善で変更したコード全体を、レビュアー（Gemini API、モデル gemini-4-hydrogen）で最終再レビューし、見落としを洗い出す。ユーザーの指示（2026-12-03）: 「各キーの上限まで、できるところまで回す。全部弾かれたら、その時点の引き継ぎ書をコミットする」。
- 対象は Build 31 ツリーの実ファイル全文。単位分割:
- Android 12 単位: 01_theme（テーマ基盤＋テスト）/ 02_list（一覧）/ 03_list_parts（カード・ヘッダー）/ 04_edit（編集）/ 05_edit_detail（編集ヘルパー・詳細）/ 06_claude_dialogs（送信系ダイアログ）/ 07_other_dialogs（その他ダイアログ）/ 08_photo_preview / 09_trash_pcsync / 10_settings / 11_sales_camera2 / 12_camera
- ブラウザ 7 単位: D1〜D6（tools/web/dashboard.html を 1000 行ずつ分割）/ D7_tests（ダッシュボード用 node テスト一式）
- 観点: テキスト役割の使い方、色（中性色の直書き・意味色）、操作性・a11y（48dp・height 固定）、import の過不足、テストの妥当性、その他不具合。

## 3. 進捗（2026-12-03 13:48 時点）

- **完了: Android 01〜07**（結果ファイルあり、下記 §4・§5 に要約）。
- **未完: Android 08〜12、ブラウザ D1〜D7**。理由: 2026-12-03 13:47 に Gemini の 3 本全キーが当日枠（無料枠、Hydrogen は 1 キー 1 日 20 リクエスト）を使い切り、429 で停止した。枠は **毎日 17:00 JST ごろにリセット**される。
- 再開の仕掛け: 2026-12-03 17:05 JST に再開用の一回限りジョブ（cron `furima-final-review-resume-1203`）を設定済み。Android の残り（08〜12）→ ブラウザ（D1〜D7）の順に自動で回る。19:30 JST の回収ジョブ（cron `furima-final-review-collect-1203`）が結果をまとめてユーザーへ報告する。
- 結果・プロンプト・状態の在りか（Muse の作業マシン上）:
- Android: `~/workspace/furima-work/android-final-review/`（`prompts/`、`results/<単位>.txt`、`status.txt`、`exhausted.txt`）
- ブラウザ: `~/workspace/furima-work/dashboard-final-review/`（同構成）
- 実行スクリプト: 各フォルダの `run_all.sh`。完了済み単位は自動スキップするので、そのまま再実行すれば残りから再開できる。

## 4. 高重大度の指摘（3 件、いずれもコードで裏取り済み・実在する）

1. **再同期ボタンがダイアログを閉じてしまい、結果表示の仕様と矛盾**
- `ui/screens/ItemListHeaderComponents.kt` の `SyncStatusDetailDialog`：「今すぐ再同期」ボタンの `onClick` が `onDismiss()` を先に呼ぶ。呼び出し元（`ItemListScreen.kt`）の `onDismiss` はダイアログを閉じ、かつ `syncRetryMessage` をクリアする。そのため Batch A3 で入れた「再同期の結果はダイアログ内に表示する」仕様が成立していない（同期自体は走るが結果が見えない）。
- 修正方針: 再同期ボタンの `onClick` から `onDismiss()` を外し、ダイアログを開いたまま結果を表示する。あわせて `A3FeedbackUiTest` に「押しても閉じない」検証を追加する。
2. **詳細画面のアクションボタン 3 件が `.height(48.dp)` 固定**
- `ui/screens/ItemDetailScreen.kt`（ZIP 共有 Button、2 列の OutlinedButton「ギャラリーに保存」「出品文をコピー」）。フォント拡大時にラベルが折り返すと上下が欠ける。他画面で是正済みの `.heightIn(min = 48.dp)` へ揃える。
3. **ItemQuickActionDialog の本文 Column に縦スクロールがない**
- `ui/components/ItemQuickActionDialog.kt` の `text` スロット内 `Column` に `verticalScroll` がなく、MergeItemsDialog / BatchEditDialog と作りが揃っていない。最大 5 つのアクションカード＋ステータスチップ列があるため、フォント拡大時や低丈端末で見切れるおそれがある。

## 5. 中・低の指摘（単位ごとの要約、全文は結果ファイル参照）

- **01_theme**（低 2）: 未使用 import。テストファイルのパッケージ配置がアプリ階層と不一致。
- **02_list**（中 1・低 4）: 中 = 期間トグル（今週/今月/全期間）のタップ領域が 48dp 未満。低 = 拡大時の横幅の取り合い、maxLines=1 に ellipsis なし、未使用 import 31 件、FilterChip 高さ検証の弱さ。
- **03_list_parts**（高 1・中 2・低 3）: 中 = 通常画面テキストへのハードコード色の残存、価格・利益 Row の幅制御不足。低 = 未使用パラメータ `onSelectToggle` と選択判定の不整合、未使用 import、NumberFormat の再生成。
- **04_edit**（中 3・低 4）: 中 = 承認待ちバナーのタップ領域とセマンティクス、写真選択 Checkbox のクリックノード二重化、「個別費用設定」行で Switch を圧迫しうるレイアウト。低 = 見出しの textRoles 適用漏れ（titleMedium 直指定）、未使用 import 5 件、書き込み専用変数 `cameraPhotoUri` の残存 等。
- **05_edit_detail**（高 1・中 3・低 1）: 中 = 加工ラベル取消オーバーレイのタップ領域 32dp（詳細側はセマンティクスも不足）、通常 UI への Color.White/Red・色コード直書き、textRoles 適用漏れと同一カード内の不統一。低 = UI テストが実コンポーザブルを呼んでおらず検知力が弱い。
- **06_claude_dialogs**（中 1・低 5）: 中 = 破壊的アクションボタンの背景色 `Color(0xFFE11D48)` 直書き（意味色トークン未使用）。低 = 本文への textRoles 未指定（AlertDialog 既定へフォールバック）、テンプレート名トグルのタップ領域、行セマンティクスの不足・重複、CancellationException の捕捉、ellipsis なし 等。
- **07_other_dialogs**（高 1・中 4・低 2）: 中 = textRoles 移行漏れ（bodySmall 直指定）、ステータス色・中性色のハードコード残存、重大警告の配色がライト前提で通常警告と不整合、テストがバナーのみでダイアログ群の拡大検証が漏れている。低 = 商品名 1 行テキストの ellipsis なし、未使用 import。

合計: 完了 7 単位で 高 3・中 14・低 21。

## 6. レビュー運用のルール（引き継ぐ担当へ）

- Gemini のキーは **3 本が上限**（ユーザーの決めた上限。これ以上増やさない）。接続は `custom.gemini-api` / `custom.gemini-api2` / `custom.gemini-api3`、呼び出しは各フォルダの `bin/gemini_call.py generate "<プロンプト>" --model gemini-4-hydrogen`。
- レビューモデルは Hydrogen が本命、最低でも gemini-3.8-flash。lite 系はレビューに使わない。
- 429（当日枠切れ）になったキーはその日使わない。503（混雑）は間隔を空けて再試行する（叩き続けない）。枠のリセットは毎日 17:00 JST ごろ。
- 成功判定: 出力に「重大度」か「指摘なし」が含まれること。
- 指摘は必ずコードで裏取りしてから扱う（誤検出も混ざる）。修正に進むかどうかはユーザーの判断を仰ぐこと。この引き継ぎ時点では**修正は未実施・未承認**。
- GitHub への push は原則ユーザーの承認が毎回必要。ただし本引き継ぎ書のコミットはユーザーの事前指示によるもの。

## 7. 次にやること

1. 17:00 JST の枠リセット後、残単位（Android 08〜12、ブラウザ D1〜D7）のレビューを完了させる（再開ジョブ設定済み。手動でやる場合は両 `run_all.sh` を Android → ブラウザの順に実行）。
2. 全単位の結果が出そろったら、高 3 件を含む指摘一覧をユーザーへ報告し、修正に進むか判断を仰ぐ。
3. 修正が承認されたら、従来どおり「実装 → Gemini レビュー → 裏取り・修正 → push 承認」の流れで別バッチとして進める。
