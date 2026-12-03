# 「もう一度出品する」（商品複製）機能 実装計画

作成: 2026-12-03 / 対象バージョン: v1.7 Build 2（versionCode 1702）予定
状態: 設計確定（陛下の決定済み）→ 実装中

## 1. 目的

売却済み等の既存商品カードを丸ごと複製し、元の商品（売却データ含む）には一切触れずに、
同じ商品の在庫をもう一度出品できるようにする。

## 2. 確定した仕様（陛下の決定、2026-12-03）

1. 入り口は両方: スマホの商品詳細画面ボタン＋クイックアクション、PC ダッシュボードのボタン
2. 複製先の初期ステータスは「下書き済み」（DRAFT_DONE）
3. 複製後は新しい商品の編集画面へ移動する
4. 実装はスマホ・PC の両方
5. **まとめ商品（バンドル親）は複製不可**（入り口自体を表示しない）

## 3. 複製の内容（引き継ぐもの／リセットするもの）

引き継ぐ: タイトル、説明文、価格、送料・手数料・経費（個別費用設定フラグ含む）、写真（全件・並び順）
リセットする: 売却価格（0）、売却日時（null）、共有済みフラグ（false）、まとめ関連フィールド（全て初期値）、
同期 UUID（新規発行）、作成・更新日時（現在時刻）、未同期フラグ（true＝新規商品として同期対象）

写真の扱い:
- Android: 写真レコードを新規行として複製し、実ファイルは元商品と共有する（「まとめ」機能と同じ方式）。
  ただし同期状態は新規扱いにリセットする（syncStatus = PENDING、isPcSynced = false）。
  MD5 は継承する（内容が同一のため）。
- PC: 写真は MD5 で引く仕組み（/api/photos/{md5}）のため、複製先は同じ MD5 を参照する新レコードを作るだけ。
  実ファイルのコピーは不要。

複製不可の条件（両側とも）:
- まとめ商品（Android: mergedChildCount > 0 または bundleLevel > 0 / PC: 同フィールド）
- まとめの子商品（status = MERGED、mergedParentId あり）※通常一覧に出ないため実質対象外
- ゴミ箱内の商品

## 4. 実装フェーズ（小さい順）

### Phase 1: Android データ層
- `FleaMarketRepository.duplicateItemForRelist(sourceItemId: Int): Int?`
  - `withDbMutationTransaction` 内で実施。元商品が存在しない／ゴミ箱／まとめ親・子なら null を返す
  - 新 ItemEntity を insert（§3 の引き継ぎ・リセット規則どおり、status = "DRAFT_DONE"）
  - 写真は displayOrder 順に `copy(id = 0, itemId = 新ID, syncStatus = "PENDING", isPcSynced = false, createdAt/updatedAt = now)` で insert
  - 前例: `TrashAndMergeRepository` のまとめ作成（写真引き継ぎ）
- `FleaMarketViewModel.duplicateItemForRelist(itemId, onResult: (Int?) -> Unit)` 相当の橋渡し
- 単体テスト: リポジトリの複製（引き継ぎ・リセット・写真・不可条件）を Robolectric で検証

### Phase 2: Android UI
- 商品詳細画面（ItemDetailScreen）: ZIP 共有ボタンの下に全幅 OutlinedButton「もう一度出品する」を追加
  （まとめ商品では非表示）。testTag = `duplicate_relist_button`
  - 実行後は `onNavigateToEdit(新ID)` で編集画面へ。失敗時はトースト
- クイックアクション（ItemQuickActionDialog）: コールバック `onDuplicate: () -> Unit` を追加し、
  「商品情報を編集する」の次に QuickActionButton「もう一度出品する」を追加（まとめ商品では非表示）。
  testTag = `quick_action_duplicate`
  - 呼び出し側（ItemListScreen）: 複製 → 成功したら編集画面へ遷移
- 既存の UI テスト（A4DialogUiTest 等）の呼び出しシグネチャ追随

### Phase 3: PC サーバー
- ルート追加（FurimaServerNative.Core.cs）: `POST /api/items/{id}/duplicate`
  → `HandleDuplicateItem`（FurimaServerNative.Items.cs、HandleUnmergeItem の隣）
  - lock 内で元商品を検索（404／ゴミ箱・まとめは 400）
  - 新 ID = 既存最大 ID + 1、新 syncUuid 発行、status = "DRAFT_DONE" / statusLabel = "下書き済み"
  - 写真は元商品の photos から MD5 を引き継いだ新レコード群を構築（childItemId は付けない）
  - profit は価格・費用から再計算（merge ハンドラと同じ式）
  - 新商品フォルダ `<新ID>_<タイトル>` を作り「商品情報_説明文.txt」を書く（merge ハンドラと同形式）
  - `syncedToPhone = false`、`BumpDataRevision()`、`SaveItemsDbToDisk()`、応答に newItemId を含める
  - 旧コンパイラ C# の作法厳守: 文字列補間・`?.`・`nameof` 禁止

### Phase 4: PC ダッシュボード
- 商品カードのボタン列に「複製」ボタンを追加（まとめ商品では非表示、ゴミ箱表示でも非表示）
  - `guardedOp` 経由で POST し、成功したら一覧を再読込して新しい商品の編集モーダルを開く
  - 失敗時は notifyError
  - onclick 属性へ値を埋め込む箇所は既存の jsStr エスケープ規則に従う（今回は数値 ID のみ）
- node テスト: ボタンとエンドポイント呼び出しの存在を検証するケースを追加

### Phase 5: 仕上げ
- バージョン表記 4 か所を v1.7 (Build 2) / versionCode 1702 へ
- PROGRESS.md へ節追加、計画書をリポジトリへコミット（PLAN_UI_SKILLS_* と同じ置き方）
- Gemini（Hydrogen）レビュー → 検証・修正ループ → CI → push（陛下の承認）

## 5. リスクと注意点

- 写真ファイル共有: 元商品の写真を後から削除した場合の参照整合は、まとめ機能で実績のある
  既存の削除保護（編集中・未同期ファイルの保護、MD5 単位の墓石管理）の範囲で扱う。新規の仕組みは作らない
- 同期: 複製は「新しい商品の作成」として通常同期に乗る。PC で複製した商品は syncedToPhone = false で
  スマホへ届き、スマホで複製した商品は isDirty = true で PC へ届く
- 両側で同時に同じ商品を複製すると下書きが 2 件できるが、実害はないため排他はしない
