# 計画書: Muse送り「番号だけ」モード（stampOnly）

- 作成: 2026-12-04（陛下の要望「ミューズ送りで『番号をふる』だけの機能欲しいな」）
- 方針: **サーバー側だけの変更で良い**（PC サーバー C# ＋ PC ダッシュボードのみ。Android アプリは変更なし）
- バージョン: v1.7 Build 3 / versionCode 1703

## 1. 目的

AI 加工をせず、元写真に位置番号（§46 の番号スタンプ仕様）だけを振った結果写真を返すモード。
今まで番号スタンプは Muse の生成結果への後処理だったが、このモードでは
サーバー自身が即時に番号を振ってジョブを完了させる。承認も巡回も介さない。

## 2. 仕様

### 2.1 ジョブ

- 新フィールド `ClaudeJob.stampOnly` (bool, 既定 false。false が安全な既定値のため
  stampNumber のようなコンストラクタ初期化は不要)。
- 作成リクエスト `POST /api/claude/jobs` で `stampOnly: true` を受理する。
  - テンプレート / プロンプトは不要（指定が無くても作成可）。templateName は表示用に「番号だけ」、
    templateId は ""、promptText は "" とする。
  - 参考画像は受け付けない（指定されていたら 400）。
  - queue は dashboard から 'manual' を送る。サーバーは作成直後に同期処理して即完了させるため、
    承認待ち・承認・トークンの仕組みは一切通らない。
  - `stampNumber` は stampOnly ジョブでは無視する（番号を振ること自体が目的のため常に振る）。
- 作成ハンドラは `ClaudeJobStore.CreateJob` の直後に `ProcessStampOnlyJob(jobId)` を呼び、
  処理済みのジョブを再取得して応答に載せる（応答時点の status は done / done_with_errors）。
- 公開 JSON (`ToPublicClaudeJob`) に `stampOnly` を含める（ダッシュボードのバッジ表示用）。

### 2.2 サーバー側の処理 `ProcessStampOnlyJob(jobId)`（新規、ClaudeDelivery.cs）

写真をジョブの写真順（＝選択順・タップ順）に 1 枚ずつ処理し、番号はその位置（1 始まり）。
エラーになった写真には結果が無いので番号も付かない（＝§46 の「エラー写真は番号を飛ばさない」と同じ）。

1. `claudeResultWriteLock` 内で直列化する（結果投稿ハンドラと同じロック）。
2. 写真ごとに元ファイルを取得する（`hashToFilePathMap`、無ければ商品フォルダ＋fileName）。
3. `TryBuildClaudeDeliveryCopy` で配達用コピー化する（EXIF 正立化＋長辺 2048px キャップ。
   Muse へ渡す画像と同一の正規化を流用する）。
4. `StampNumberOnImage`（新規）で番号を描画する。仕様は `stamp_number.py` の移植:
   - 白い円（縁は濃いグレー (30,30,30)、線幅 max(3, w/300)）、半径 = 幅の 5.5%
   - 中心 = （左から幅の 4.5% ＋ r、上から高さの 3% ＋ r）
   - 数字は太字（GenericSansSerif Bold）、初期サイズ r×1.15、幅が r×1.45 に収まるまで ×0.9 で縮小、
     色 (30,30,30)、中心揃えで描画
   - JPEG 品質 92 で再エンコード（PIL 版と同一）
5. 結果ファイルは結果投稿ハンドラと同一の命名（`<base>_ai.jpg`、同名は `_ai2`…と連番）で
   商品フォルダへ保存し、md5 を計算して `MutateJob` で results へ追加、
   `CommitAutoImportedPhotosBatch` で商品の写真として登録する。
6. 失敗した写真は `MutateJob` で errors へ記録（メッセージ付き）。1 枚の失敗で全体は止めない。
7. 全写真の処理後、完了ハンドラと同一の完了処理:
   status = errors 有りなら done_with_errors、無ければ done、completedAt を設定、
   jobToken を消去、`MutateJobWithErrorSupersede`（バンドル UUID 集合は
   `CollectBundleUuidSetForItemUuid` で取得）、`BumpClaudeRevision()`、
   `SweepReferenceOrphans()`。

### 2.3 ダッシュボード（PC）

送信行（写真ビューア）に加工方法の選択を追加する:

- `<select id='viewer-claude-mode'>`: 「AIで加工する」(ai, 既定) / 「番号だけ」(stamp)。
- 「番号だけ」選択時:
  - テンプレート選択ボタン・送り先セレクト・参考画像バー・番号スタンプバーは無効化／非表示にする
    （参考画像・番号チェックはこのモードでは意味が無いため）。
  - 送信ボタンは写真選択さえあれば有効（テンプレート不要のため `promptReady` は true 扱い）。
  - 確認ダイアログは専用文言（「写真 N 枚に番号だけを振ります（AI 加工しません）。すぐに完了します」）。
  - ペイロードは `{ stampOnly: true }` ＋ queue 'manual'。送信成功時のメッセージは
    「番号を振りました（N 枚）」とし、承認待ちの文言は出さない。
- ジョブ一覧の行に、stampOnly ジョブであることが分かるバッジ「番号だけ」を出す
  （詳細行のテンプレート名「番号だけ」と併せて識別できるようにする）。

### 2.4 対象外

- Android アプリ: 変更なし。スマホから作られたジョブに stampOnly は付かない。
  stampOnly ジョブ自体はジョブ一覧・詳細の既存表示で done として見える（新フィールドは無視される）。
- 巡回フック: stampOnly ジョブは作成と同時に完了するため、巡回の対象にならない。
- 番号スタンプの仕様変更は無し（§46 の円・位置・色をそのまま C# へ移植する）。

## 3. 変更ファイル

| ファイル | 変更 |
|---|---|
| `tools/ClaudeJobStore.cs` | `stampOnly` フィールド追加＋ `CloneJob` へ複写 |
| `tools/FurimaServerNative.Claude.cs` | `ToPublicClaudeJob` に stampOnly 追加、作成ハンドラで stampOnly 受理・テンプレート免除・作成直後に `ProcessStampOnlyJob` 呼び出し |
| `tools/FurimaServerNative.ClaudeDelivery.cs` | `ProcessStampOnlyJob`・`StampNumberOnImage` 新規 |
| `tools/web/dashboard.html` | 加工方法セレクト追加、送信フロー分岐、ジョブ一覧バッジ、バージョン表記 |
| `tools/tests/dashboard-ui-phase6-16.test.mjs` | モードセレクト・stampOnly 分岐・サーバー側シンボルの存在テスト追加 |
| `app/build.gradle.kts` / `app/src/main/java/.../WebDashboardHtml.kt` / `tools/tests/photo-sync-integrity-build17.test.mjs` | バージョン 1703 へ |
| `PROGRESS.md` / 本計画書 | v1.7 Build 3 セクション追加・計画書コミット |

## 4. 検証

- node テスト（`node --test tools/tests/*.mjs`）: 追加テスト含め全合格
- ダッシュボード JS の `node --check`（抽出スクリプト）
- C# コンパイルは CI（build-check）で確認（ローカルに Gradle/C# コンパイル環境なし）
- Gemini (Hydrogen) レビュー → 指摘の検証・修正 → 再レビュー（従来の furima レビューループ）
- 実機確認は陛下側（ダッシュボードで「番号だけ」を送り、結果写真に番号が振られていること）

## 5. リスクと注意点

- 作成ハンドラ内で同期処理するため、写真が多いと応答が遅くなる（1 枚あたり画像読み込み＋
  描画＋保存。20 枚でも数秒程度の見込み。タイムアウトする量ではない）。
- `CreateJob` が一度 approval_pending で保存してから即 done へ遷移する短い窓があるが、
  同一リクエスト内の出来事であり、他スレッドから見えても次回ポーリングでは done になっている。
- GDI+ のフォントは GenericSansSerif Bold を使う（Windows 標準の Arial 相当）。
  PIL 版の DejaVuSans-Bold とは書体が異なるが、円・位置・太さの仕様は同一。
- 既存の番号スタンプ（Muse 生成結果への後処理）は変更しない。2 つの実装が並存するが、
  仕様の正本は §46（PIL スクリプト）で、C# 側はその移植であることをコメントに明記する。

## 6. Build 4 追補（2026-12-04、番号の統一と写真ごとの番号指定）

ユーザー指示により、番号の付け方を本モードへ統一した（§5 の「既存の番号スタンプは変更しない」は本節で置き換える）。

- ワーカー後付け番号（AI 結果への stamp_number.py 適用と、送信 UI の「番号を振る」チェック）は廃止。理由: AI 加工と番号をセットにすると、エラーにならないが使えない写真が混ざり実運用が滞ったため、番号は専用モードで後から振る
- 写真ごとの番号指定: 既定は選択順の連番（1 から）。ダッシュボードの番号入力欄で写真ごとに任意の番号（1..999）を指定できる。サーバーは `ClaudeJobPhoto.number` に保持し、未指定（0）は位置番号にフォールバックする
- Build 3 の是正: ダッシュボード送信処理の `listText` 宣言前参照（TDZ）を修正
