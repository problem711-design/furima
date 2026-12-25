# 計画: 商品リスト全選択 / ストア別商品ID / CSV正本同期（改訂版 rev 2）

作成: 2026-12-25（先輩指示） / 改訂: 2026-12-25（レビュー指摘反映）
対象: furima v1.7 Build 12 以降

## 背景と前提
- 現在の出品は Yahoo!フリマ 1アカウントのみ。下書き・出品中・売却済み・ストア未登録を含め、全データがこのアカウント分。
- 別アカウント（Yahoo!フリマ2、3…）や他サイトへ広げる前に、ストア単位で商品を識別できる形へ移す。今なら既存IDの移行先が一意に決まるため競合・二重登録が起きない。
- CSV突き合わせ（Phase 3, Build 10）の現行挙動: 商品ID一致=確定一致、タイトル前方一致+決済金額一致=高精度候補、タイトル類似/価格一致=要確認候補、無一致=アプリ内未登録（チェックした行のみ新規追加）。更新時は売却日・成約価格・実績手数料・送料・商品ID・売却ストアをCSV値で上書き。タイトルはオプション「CSV表記に揃える」時のみ。

### rev 2 主な改訂点
- タイトル42文字切り詰め判定の手順（**生文字列のコードポイント数で42文字判定 → 比較時のみ空白除去**）を固定し、誤上書きを防止。
- `isCsvRowSyncedWithItem` にタイトル判定を含める要件と、`onCsvReconcileStoreChange` 時の再マッチング要件を明記。
- ストア別IDの保存形式・旧 `externalOrderId` との関係・LWW/キー有無契約・リセット規則変更の全対象箇所を整理。
- CSV出力列契約の誤記を修正（通常管理用CSV＝18列、確定申告向け売上台帳CSV＝17列）。
- Android 側の全選択有無（`ItemListScreen.kt` には未実装）および PC 側の非表示選択ガードを追記。

---

## 1. 商品リスト全選択

### PC ダッシュボード（`tools/web/dashboard.html`）
- 商品リストのツールバーに「表示中を全選択」ボタンを追加する。対象は現在のフィルタ・検索・ストア／ステータス絞り込み適用後の表示分のみ。
- 対象除外規則は既存 `toggleSelect` と揃える。
  - 通常表示: ゴミ箱外かつまとめ子（`MERGED` および `mergedParentId > 0`）を除外。
  - ゴミ箱表示（`TRASH`）: ゴミ箱内かつまとめ子を除外。
- 選択状態の扱い:
  - 既存 `selectedItemIds` へ表示分のIDを加える場合、検索語・ストア絞り込み変更後に画面外の選択が残って**意図せず一括編集される事故**を防ぐため、以下のいずれかを採用する。
    - 推奨: 検索語・ストア絞り込み変更時に `selectedItemIds` をクリアする（現行 `setFilter` の `dashboard.html:5889` と挙動を統一）。
    - 代替: 加算方式を維持し、選択バーに「うち非表示 N件」を表示・確認させる。
  - 解除は既存の「選択クリア」を使う。件数表示は既存の選択件数表示に寄せる。
- 注意点（仕様として維持）: 一括編集の出品ストアは**置き換え方式**。付けたいストアを全部選ぶ必要がある。全選択 → 一括編集の導線ではこの注意をモーダル内に一文表示する（現行の注意文を目立たせる形でも可）。

### Android（`app/src/main/java/com/example/myapplication/ui/screens/ItemListScreen.kt`）
- 現状確認結果: `TrashScreen.kt:281`（ゴミ箱）と `ItemDetailScreen.kt:296`（ギャラリー）には「全選択」があるが、メイン商品リスト **`ItemListScreen.kt:378` の選択モードには「全選択」が未実装**（現在は「選択中 (N件)」「完了」のみ）。
- 同等仕様（現在フィルタ適用後の表示分のみ選択）で選択モードの上部バーに「全選択」（全選択済み時は「全解除」など）を追加する。一括編集ダイアログ内にも出品ストア置き換えの注意文を入れる。

---

## 2. ストア別商品ID

### データモデル・保存形式
- 現行: `externalOrderId`（単一文字列、売却系項目。非売却へ戻すと消える）。
- 新規: ストアID → 商品ID の対応を持つ新フィールド（例: `externalOrderIdsJson` / 同期DTO名は実装時に統一）。
  - 保存形式は **JSONオブジェクト文字列**（例: `{"yahoo_furima":"z732628626"}`）を推奨。`listedStores` 型の区切り文字エンコードは商品IDに `,` や `:` が含まれた場合に破綻するため避ける。
  - 値はトリム後の非空文字列のみ保持（空文字のキーは削除して正規化）。キー順はソートして保存し、差分比較・テストの決定性を保つ。
  - 3シリアライザ（Android Moshi DTO `SyncDtos.kt` / Gson 設定 / PC Newtonsoft.Json）で同じJSON形式・キー名を完全一致させる。
- **旧 `externalOrderId` の扱い**:
  - **新マップを唯一の正本（Single Source of Truth）**とし、旧 `externalOrderId` は互換用・CSV出力用の**単方向派生値**（`soldStore` があればそのID、無ければ `yahoo_furima` → 先頭ストアの順）にする。双方向更新は行わない。
- **同期契約（LWW / キー有無の区別）**:
  - `externalOrderIds` キーが**未指定（旧アプリ／旧サーバーからのJSON）**: 既存値を維持する。
  - `externalOrderIds` キーが**明示的に指定（空オブジェクト `{}` を含む）**: `updatedAt` が新しい方（LWW）を勝者として反映する。
  - ※ 実装時、ストア別IDの編集と別端末での別ストアID編集が衝突するケースを想定し、全体LWWかストア単位マージかを確定する（当面の単一運用では全体LWW＋キー有無判定で十分）。
- **CSV出力の列契約（誤記修正）**:
  - 通常管理用CSV（`CsvExporter.kt` `generateCsvContent`）: **18列**を維持（変更しない）。
  - 確定申告向け売上台帳CSV（`CsvExporter.kt` `generateTaxCsvContent` / `dashboard.html:4882`）: **17列**を維持（外部商品ID列には `soldStore` 対応IDを優先出力）。
- **検索範囲 `ALL` への反映**:
  - Android `ItemFilterSorter.kt:116` および PC `tools/web/dashboard.html:2046` は `externalOrderId` を検索対象に含めているため、ストア別IDマップの**全値**を検索対象に追加する。

### 移行（Room v7 → v8 / PC `store.json`）
- Android（`AppDatabase.kt:10`, Room v7 → v8）および PC（`store.json` 読み込み時）の両方で初回移行を行う。
- 移行ルール: 既存の非空 `externalOrderId` を `yahoo_furima` キーへ紐付ける。
  - ストア未登録商品のIDも前提（全データが同一アカウント分）により `yahoo_furima` へ紐付ける。
  - 新マップが既に非空の場合は上書きしない（冪等）。
- 旧バージョン混在時の巻き戻り防止: 移行済みデータを送出する際は互換用に旧 `externalOrderId` も派生値として出力し、逆に新キーを持たない旧バージョンからの受信では新マップを消さない。

### 編集UI
- 下書き・出品中でも商品IDを編集可能にする（現行の売却時のみ制限を撤廃）。非売却へ戻してもIDは消さない。
- 出品ストア選択に連動し、選択ストアの数だけID入力欄を自動表示する（例: Yahoo1/2/3 選択 → 入力欄3つ）。
- ストアのチェックを外しても入力済みIDは保持する（再選択で復帰）。
- 売却時: 売却ストアに登録済みIDがあれば選択式で提示しつつ、誤登録修正・再出品に備えて**直接編集／別ID入力**の導線も残す。未登録ならそのまま入力欄を出す。
- ID未設定はエラーにしない。CSV突き合わせでは現行の予測候補（タイトル／価格）に回し、手動整理する。
- 同一ストア内での重複IDは、誤入力防止のため保存時またはCSV反映時に警告する（強制ブロックするかは `validateCsvReconcileSelection` と整合させる）。

### CSV突き合わせ（`tools/web/dashboard.html`）への反映
- 確定一致（Tier1）は「対象ストア（`storeId`）に紐付いたID」の一致で判定する。他ストアのIDとは一致させない。
- `hasDifferentExternalId`（`dashboard.html:5224`）をストア単位に拡張し、**対象ストアに別のIDが付いている商品**のみを Tier2/3 の自動候補から除外する。
- `validateCsvReconcileSelection`（`dashboard.html:5306`）の重複IDチェックもストア単位に更新する。
- **必須修正: ストア切替時の再マッチング**
  - 現行の `onCsvReconcileStoreChange()`（`dashboard.html:5701`）は `isCsvRowSyncedWithItem` の再評価のみを行っている。
  - ストア切替時は **`matchCsvReconcileRows` から再実行**して Tier1/2/3・選択候補・警告・チェック状態を再計算する。手動変更済みの行がある場合は確認ダイアログまたは上書き方針を決める。
- CSVに `商品ID` 列が無い場合: ストア別IDの照合をスキップし、タイトル／価格の予測候補に回す。
- 新規作成（`__CREATE__`）時: 選択中の `storeId` をキーにCSVの `商品ID` を格納する。
- 反映（update）時: 選択中の `storeId` のIDのみを追加・更新し、他ストアのIDは消さない。

### リセット規則の変更と対象箇所チェックリスト
既存コードでは「非売却系へ戻すと `externalOrderId` を空にする」処理が複数箇所に分散しているため、以下をすべて揃える。

- **非売却へ戻してもIDを保持する（クリア処理を削除・変更）**:
  - PC サーバー:
    - `tools/FurimaServerNative.Items.cs:162`（単体更新）
    - `tools/FurimaServerNative.Items.cs:845`（一括編集）
    - `tools/FurimaServerNative.Items.cs:1222`（新規作成）
    - `tools/FurimaServerNative.Items.cs:1622`（CSV突き合わせ更新 `ApplyReconcileUpdate`）
    - `tools/FurimaServerNative.Items.cs:1712`（CSV突き合わせ新規作成 `BuildReconcileCreatedItem`）
    - `tools/FurimaServerNative.Sync.cs:328`（スマホからの同期マージ）
  - PC フロント:
    - `tools/web/dashboard.html:2212`（追加・編集フォーム送信）
  - Android:
    - `app/src/main/java/com/example/myapplication/data/FleaMarketRepository.kt:675`（ステータス変更）
    - `app/src/main/java/com/example/myapplication/data/TrashAndMergeRepository.kt:259`（一括ステータス変更）
    - `app/src/main/java/com/example/myapplication/data/server/LocalWebServer.kt:327`（Web経由のステータス変更）
    - `app/src/main/java/com/example/myapplication/data/server/ServerItemMergeEngine.kt:327-328, 394`（PC同期マージ／新規受信）
  - ※ 売却価格・売却日・売却ストア・実績手数料のクリアは現行通り維持する。
- **引き続き空クリアする（新規出品・別取引のため）**:
  - 複製: `tools/FurimaServerNative.Items.cs:2162` / `FleaMarketRepository.kt:721`（`listedStores` / `costPrice` の継承は現行通り）
  - まとめ商品（merge）親: `tools/FurimaServerNative.Items.cs:1988` / `TrashAndMergeRepository.kt:81`

---

## 3. CSV正本同期（タイトル含む）

### 同期対象
- 売却日・成約価格・実績手数料・送料・（対象ストアの）商品ID・売却ストアは現行通りCSV正本。

### タイトル判定手順（順序固定）
誤って長い元タイトルを短いCSVタイトルで破壊しないよう、**生文字列の切り詰め判定を先に行う**。文字数は UTF-16 `.length` ではなくコードポイント数（JS: `Array.from(s).length`）で数える。

1. `csvRaw = String(csvRow.title || '').trim()`、`itemRaw = String(item.title || '').trim()`
2. 空白除去ヘルパー: `stripSpaces(s) = s.replace(/[ 　]+/g, '')`（半角／全角スペース除去。タブ・改行も含める場合は `/\s+/g` と定義を統一）
   - ※ マッチング用の `normalizeCsvTitleForMatch`（`dashboard.html:5144`、NFKC＋小文字化＋記号除去）は候補抽出専用とし、タイトル同期の完全一致／上書き判定には使わない（記号違いや全角半角違いまでスキップ／誤判定しないため）。
3. 判定ルール（上から順に評価）:

| 条件 | 判定 | 自動反映 | プレビュー表示・初期チェック |
| --- | --- | --- | --- |
| `csvRaw` が空 | スキップ | しない | 「CSVタイトル空（変更なし）」 |
| `stripSpaces(csvRaw) === stripSpaces(itemRaw)` | スキップ | しない | 「タイトル一致（変更なし）」 |
| `codePointLen(csvRaw) === 42` かつ `stripSpaces(itemRaw).startsWith(stripSpaces(csvRaw))` | スキップ | しない | 「42文字切り詰め一致（維持）」 |
| 上記以外で `codePointLen(itemRaw) <= 42` | 上書き | する | 「タイトル上書き: 旧 → 新」（行チェックON時に反映） |
| 上記以外で `codePointLen(itemRaw) > 42` | 要確認 | しない | 警告「⚠ 登録タイトルが42文字超のため自動変更しません」＋行ごとの上書きチェック（初期OFF） |

- ※ Yahoo!フリマ側で絵文字・結合文字の切り詰め上限がコードポイント数とずれる場合があるため、実装時は実データ（42文字タイトル・絵文字含むタイトル）で境界確認する。

### 既存ロジックとの統合
- **`isCsvRowSyncedWithItem`（`dashboard.html:5169`）の更新**:
  - 現行はタイトルを比較していないため、他項目が一致するとタイトル不一致（42文字以下）でも `同期済み`・既定OFFになり自動上書きが走らない。
  - タイトル判定が「上書き（≤42文字不一致）」または「要確認（>42文字不一致）」の場合は、`synced = false` として表示・操作可能にする（要確認のみの場合は行の既定チェックOFFを維持し、警告バッジを出す）。
- **既存チェックボックス「タイトルもCSV表記に揃える」の扱い**:
  - 行ごとの判定・上書きチェックと役割が重複するため、廃止して新ルールへ統一する（または「要確認行の上書きを一括ON/OFF」する補助操作へ整理する）。
- **ペイロード（`buildCsvReconcilePayload`）**:
  - 「上書き」判定かつ反映チェックONの行、および「要確認」で上書きチェックONの行のみ `update.title = csvRaw` を送る。

---

## 4. テスト観点（各段階で追加）
- **全選択**: フィルタ／検索／ストア絞り込み後の表示分のみ選択、`MERGED`子商品除外、`TRASH`表示時はゴミ箱内のみ、一括編集の置き換え注意文表示。
- **ストア別商品ID**:
  - 3シリアライザ往復（空 `{}`、複数ストア、記号含むID、旧キー無しJSON）。
  - Room v7→v8 / PC `store.json` 移行（既存ID→`yahoo_furima`、ストア未登録→`yahoo_furima`、再実行冪等）。
  - 非売却へ戻してもID保持（PC/Android/同期マージ全経路）、複製・まとめ親は空。
  - 同一タイトル・同一金額を2ストアに出品した状態で、Tier1・`hasDifferentExternalId`・ストア切替再マッチング・重複チェックがストア単位で動作すること。
- **CSV正本同期**:
  - 半角/全角スペース差のみ→スキップ。
  - 空白を含む42文字CSV切り詰め（空白除去後は42文字未満）＋前方一致→**スキップ（破壊しない）**。
  - 登録タイトル≤42文字で不一致（他項目一致済みでも）→`synced=false`・上書き対象。
  - 登録タイトル>42文字で不一致→自動変更なし・警告表示・初期OFF・手動ONで上書き可能。

---

## 5. 実装順序（案）
1. **全選択**（PC `dashboard.html` ＋ Android `ItemListScreen.kt`）。単独で小さく出す。
2. **ストア別商品ID**（データモデル＋移行＋編集UI＋検索範囲＋リセット規則変更＋突き合わせ反映＋ストア切替再マッチング）。Room v7 → v8。
3. **CSV正本同期**（タイトル判定手順＋`isCsvRowSyncedWithItem` 統合＋プレビュー表示＋既存チェックボックス整理）。

各段階で既存運用通り: 実装 → レビュー → 指摘修正 → 再レビュー → push 承認。バージョン表記は4か所＋`PROGRESS.md` を同時更新。

## 残確認事項
- PC 全選択: 検索・ストア絞り込み変更時に `selectedItemIds` をクリアする推奨案でよいか（それとも加算＋非表示件数表示か）。
- ストア別IDのLWW粒度: 当面は「フィールド全体LWW＋キー有無判定」でよいか。
- 「タイトルもCSV表記に揃える」チェックボックス: 廃止して新ルールへ一本化してよいか。
- 42文字超・不一致タイトルの警告文言と初期チェック状態（初期OFF想定）。
