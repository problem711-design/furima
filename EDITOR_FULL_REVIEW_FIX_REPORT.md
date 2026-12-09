# 画像エディタ全体コードレビュー 全件修正報告書

対象: `tools/web/editor.html` / `tools/FurimaServerNative.Editor.cs` / `tools/tests/editor-workspace.test.mjs`
ベース: コミット `9f654ba`（v1.7 Build 5 + 改善計画 P1〜P7c + 実機不具合修正まで完了した状態）
修正コミット: `fix(editor): address full-review findings (high to low) with fix report`

---

## 1. レビューの経緯

完成版エディタ（計画 P1〜P7c 実装完了後）の全体コードレビューを、対象を7単位に分けて実施した。

| 単位 | 対象 | 主な範囲 |
|---|---|---|
| 単位1 | editor.html 前半 | マークアップ・CSS・土台まわり |
| 単位2 | editor.html 画像エンジン/状態 | 白背景・切り抜き・Undo/Redo |
| 単位3 | editor.html データ/注記 | 保存・書き出し・注記 |
| 単位4 | editor.html 紹介シート描画 | showcase 描画・幾何 |
| 単位5a | editor.html キャンバス操作 | ポインタ・キーボード・ドラッグ |
| 単位5b | editor.html 右パネル/初期化 | パネル編集・同期・設定 |
| 単位6 | FurimaServerNative.Editor.cs | サーバー側保存・索引・テンプレート |

レビューは Gemini API の3キーで分担した。

- キー1（Gemini-1）が単位1・2を完了した時点で 429（日次上限 20回/日）に到達し停止。主因は 503 混雑下でのリトライ消費。
- キー2（Gemini-2）が単位3・4・5aを完了（503 計16回。「503が2回続いたら以降のリトライは最短30分刻み」の運用ルールを適用）。単位5b の初回で 429 に到達し停止。
- キー3（Gemini-3）が単位5b・単位6を完了（503 累計3回、30分刻み適用、429なし）。

全体進捗は約3割 → 約8.5割 → 完走、と3キーで引き継いで全7単位を完了した。

各指摘は修正着手前に Muse がコードで裏取りし、「実在」「誤検出」「受容済み（対象外）」に分類した。本報告書の対応は裏取り結果に基づく。今回の修正作業自体には Gemini API を使っていない（再レビューは AI Studio で別途実施される前提）。

---

## 2. 指摘一覧と対応サマリー

合計42件（高3・中14・低25）。うち41件を修正し、1件（低・onclick 属性内 escapeHtml）は現状維持とした（理由は §5）。
裏取りで誤検出と確定した指摘が2件（うち1件は一部実在）、受容済みとして対象外とした範囲が1件ある（§5）。

### 高（3件・全件修正）

| # | 単位 | 指摘 | 対応 |
|---|---|---|---|
| H1 | 3 | `splitLongToken` の無限ループ（1文字幅 > maxWidthPx で `cut=0` になりフリーズ） | §3-1 |
| H2 | 3 | `openPhotoInEditor` の読込失敗で表示と編集対象が食い違う（未処理例外） | §3-2 |
| H3 | 3 | `openPhotoInEditor` の連打レース（世代ガードなし） | §3-2 |

### 中（14件・全件修正）

| # | 単位 | 指摘 | 対応 |
|---|---|---|---|
| M1 | 2 | Undo/Redo の画像読込中にユーザー操作と自動保存タイマーが割り込み、編集中の変更が消える | §3-3 |
| M2 | 2 | 切り抜きの輪郭ぼかし・縁色除去が固定ピクセルで解像度に比例しない | §3-4 |
| M3 | 3 | `saveCurrentProject` が完了時に isDirty を無条件で消し、台帳も現在のグローバル値で更新する競合 | §3-5 |
| M4 | 3 | `exportToItem` が処理中もグローバル参照を辿る／元写真削除後に下書きが残り「編集中」バッジが消えない | §3-6 |
| M5 | 4 | showcase テキストリサイズで幅を先に適用してから高さを測るため fontSize が急変する | §3-7 |
| M6 | 5a | stageCanvas に pointercancel がなく dragState が残る／Space キーの blur 解除なし | §3-8 |
| M7 | 5a | 移動を伴わないクリックでも pushUndoState と自動保存が走る | §3-9 |
| M8 | 5a/5b | 右パネル編集（紹介シート6関数＋同種のパネル編集全般）に pushUndoState がない | §3-10 |
| M9 | 5b | showcase 初回切替でスターターが適用されず空の構成になる（処理順） | §3-11 |
| M10 | 5b | project/templateData の null ガード不統一 | §3-12 |
| M11 | 5b | `pickLabelStyle` が未設定フィールドを除外し、書式の既定戻しが効かない | §3-13 |
| M12 | 5b | `placeStampAsset` の pushUndoState 位置と uid の Date.now() 衝突、`assignCharmSlotImage` の await 後無条件 markDirty | §3-14 |
| M13 | 6 | Editor.cs: updatedAt に単調増加保証がなく 409 をすり抜け得る | §3-15 |
| M14 | 6 | Editor.cs: アセット索引・ユーザーテンプレートの読込失敗時に空フォールバックし、次回保存で全上書きし得る | §3-16 |

### 低（25件・24件修正＋1件現状維持）

| # | 単位 | 指摘 | 対応 |
|---|---|---|---|
| L1 | 2 | Undo の中断と失敗の扱いが同じ（無関係なエラー表示・古い状態の積み戻し） | §3-3 |
| L2 | 2 | 履歴パネルの遠距離ジャンプが中間の削除済み参照で止まる | §3-17 |
| L3 | 1 | 上部バーが狭幅で右端ボタンが切れる（CSS） | §3-18 |
| L4 | 2 | 外周ぼかしの基準が横幅のみ／背景判定の面積しきい値が固定画素数 | §3-19 |
| L5 | 3 | `selectItem` の写真0枚分岐で状態リセット漏れ | §3-20 |
| L6 | 3 | `exportToItem` が競合読み直し後にエラートーストで上書きする | §3-6 |
| L7 | 3 | 寸法線のヒット矩形が縮小描画と不一致 | §3-21 |
| L8 | 3 | shadowOpacity / shadowBlur の 0 が `\|\|` で無視される | §3-22 |
| L9 | 3 | 白背景 ref の blur(6px) 固定でプレビューと書き出しの相対強度が変わる | §3-23 |
| L10 | 4 | `computeCoverFit` の拡大率1未満で左上張り付き | §3-24 |
| L11 | 4 | `currentArtAspect` の更新タイミング（描画内のみ） | §3-25 |
| L12 | 4 | 削除済み素材 decor のヒット判定が残る | §3-26 |
| L13 | 4 | テキスト幅フォールバック不一致（0.3 / 0.4） | §3-26 |
| L14 | 4 | バッジピルの長文はみ出し（maxWidth なし） | §3-26 |
| L15 | 5a | 空白クリックで選択解除してもインスペクタが残る | §3-27 |
| L16 | 5a | SELECT フォーカス時のキーガード欠落（Delete/Ctrl+Z/Y） | §3-27 |
| L17 | 5b | `maybeSuggestAdditive` の未描画時キャッシュ固定 | §3-28 |
| L18 | 5b | UI同期の不整合2件（幅プリセット残留／スタンプパネル未同期） | §3-28 |
| L19 | 5b | `saveEditorSettings` の HTTP エラー無視と成功トースト先行 | §3-29 |
| L20 | 5b | タブ復帰時のバージョンチェック二重発火 | §3-29 |
| L21 | 6 | Editor.cs: マスク保存の上限不整合（JSON 8MB vs アセット 15MB） | §3-30 |
| L22 | 6 | Editor.cs: テンプレート id の `(string)` キャスト（非文字列で例外） | §3-30 |
| L23 | 6 | Editor.cs: マスクとプロジェクトJSONの非原子更新 | §3-30 |
| L24 | 6 | Editor.cs: expectedUpdatedAt が Integer 以外だと照合を素通り | §3-30 |
| L25 | 3/5a/5b | onclick 属性内 escapeHtml の限界 | 現状維持（§5） |

---

## 3. 修正内容の詳細

対象ファイルは特記なき場合 `tools/web/editor.html`。

### 3-1. H1: splitLongToken の無限ループ（単位3・高）

`splitLongToken` で、トークンの1文字自体が `maxWidthPx` より広い場合に `cut` が 0 まで下がり、`rest` が減らないまま無限ループしてブラウザがフリーズしていた。
分割位置に下限を設け、最低1文字は必ず前進させるようにした（その1文字は幅超過のまま1行として確定する）。

### 3-2. H2/H3: openPhotoInEditor の失敗処理と世代ガード（単位3・高）

- モジュール変数 `photoOpenGeneration` を新設し、`openPhotoInEditor` の冒頭で世代を進める。各 `await`（下書き取得・土台読込・追加画像プリロード）の直後で世代を照合し、新しいオープンが始まっていたら古い処理は静かに打ち切る（連打レースの解消）。
- 土台読込 `loadActiveBaseImage` を try/catch で包み、例外・後発優先（false）のいずれも「読込失敗」として処理する。失敗時は直前の写真へ自動で戻り（トースト表示）、戻る先がない初回オープン等では土台なしの空状態として安全に開く。従来は未処理例外で「project は差し替え済み・表示は前の写真」という不整合が残った。
- あわせて書き出し中（後述の `exportInFlight`）は「別の写真への切替」だけを止め、同じ写真の読み直し（競合解決経路）は通すようにした。

### 3-3. M1/L1: Undo/Redo 適用中の割り込み遮断と、中断/失敗の三値化（単位2・中/低）

- `applySnapshot` の戻り値を `'ok' | 'cancelled' | 'failed'` に三値化した。中断（より新しい操作・編集が優先された）は失敗と区別され、Undo/Redo 側はスタックを復元するがエラートーストを出さない。失敗時のみ従来どおりトーストする。
- `pushUndoState` と `markDirty` は、スナップショット適用中（`snapshotApplyInFlight`）なら世代トークンを進めて進行中の適用をキャンセルする。適用側が古いスナップショットで編集中の変更を上書きする経路を遮断した（編集自体は現在の project に残る）。
- undoAction/redoAction の開始時に自動保存タイマーを止め、適用途中の状態が保存される経路を塞いだ。

### 3-4. M2: 切り抜きの解像度比例化（単位2・中）

`applyCutoutPipeline` に `resScale = Math.max(w, h) / 900` を導入した。

- 輪郭ぼかし半径: `min(4, round(feather))` → `max(1, min(round(4*resScale), round(feather*resScale)))`
- 縁色除去（defringe）の探索範囲: ±2 固定 → `max(1, round(2*resScale))`

プレビュー（長辺900）では従来と同一、書き出し（最大2560）では相対的な柔らかさがプレビューと揃う。

### 3-5. M3: saveCurrentProject の送信スナップショット化（単位3・中）

- 送信開始時点で itemId / md5 / projectKey / 編集通し番号 `projectEditSeq` を控える。`projectEditSeq` は `markDirty` のたびに増える新規カウンタ。
- 成功時の台帳（`savedProjectKeysSet` / `savedProjectsList`）更新は控えたキーで⾏う。
- `isDirty` と `currentProjectServerUpdatedAt` は、選択中プロジェクトが送信対象と同一で、かつ送信開始後に新たな編集が入っていない場合だけ更新する。送信中に編集が入っていた場合は自動保存タイマーを張り直して次の保存で送る。
- 409 が返った時点で写真が切り替わっていた場合は、現在のプロジェクトの話ではないため競合UI（handleSaveConflict）を出さず、トーストのみで失敗を返す。

### 3-6. M4/L6: exportToItem の対象固定と下書き掃除（単位3・中/低）

- 処理中フラグ `exportInFlight` を新設し、書き出し中は商品・写真の切替を止める（§3-2）。対象の itemId / md5 / projectKey は開始時点の値で固定し、全 await でそれを使う。
- 元写真を削除した場合は、その写真の下書きもサーバーから DELETE し、ローカルの台帳からも除去する。孤立下書きが残って「編集中」バッジが消えない問題を解消した。
- 保存失敗時、競合で読み直し済み（`saveConflictReloaded`）の場合は「読み直しました」側を優先し、中止トーストで上書きしない（selectItem 側の既存パターンに統一）。

### 3-7. M5: showcase テキストリサイズの測定順序（単位4・中）

`applyElementRect` の text 分岐で、高さ比を「幅を変える前」の測定値（`prevH`）で取るよう順序を入れ替えた。従来は `obj.w = w` を先に適用してから測るため、折り返し行数の変化で高さ比が跳ね、横ドラッグだけで fontSize が倍増・半減していた。
あわせて回転テキストでは、実効高さ `newH` が `rect.h` と異なる分だけ回転後の左上コーナーがずれるため、`anchorRotatedResizeTopLeft` で実効サイズのアンカーを取り直す（39afd9c で受容済みの decor 側の残差は対象外で変更していない）。

### 3-8. M6: pointercancel と Space の blur 解除（単位5a・中）

- stageCanvas に `pointercancel` リスナーを追加した。中断時は dragState を畳み、プレビュー中の新規ラベル/寸法線は確定させず、変更済みのドラッグだけ保存対象にする。
- `window` の `blur` で `spaceKeyDown = false` にする。Space を押したまま別ウィンドウへ移ると keyup が届かずパンモードが固まる問題への対処。

### 3-9. M7: ドラッグの遅延 Undo（単位5a・中）

ドラッグ系（注記・寸法線・showcase・スロットパン・スタンプ・被写体）は pointerdown では履歴に積まず、開始時点のスナップショットを保留（`armDragUndo`）し、実際に動いた初回の pointermove で1回だけ積む（`commitDragUndoIfMoved`、閾値 0.001）。pointerup で保留が残っている（= 一度も動いていない）場合は markDirty もしない。選択だけのクリックで履歴が汚れ、自動保存まで走る問題を解消した。ブラシ系と flood_seed は pointerdown で即変異するため従来どおり即時積み。

### 3-10. M8: 右パネル編集への Undo 付与（単位5a/5b・中）

連続入力（oninput のスライダー・テキスト）を1件に集約する `pushPanelUndoState(key)` を新設した（同一キーで900ms以内の再呼び出しは積まず、タイマーだけ延長する。通常の pushUndoState・Undo/Redo で集約キーはリセットされる）。
適用先: 紹介シートの `updateShowcaseBackground` / `setShowcaseSlotPhoto` / `updateShowcaseEl` / `resetSlotOffset` / `updateShowcaseTextById`（`setShowcaseSlotPhotoById` は委譲先で付与）、および同種のパネル編集 `updateSelectedAnnotation` / `updateTemplateField` / `updateCharmSlot` / `updateSelectedStamp` / `updateBgSlider` / `updateCutoutSlider` / `updateCutoutNumber` / `updateSubjectScale`。離散操作の `updateCharmGridLayout` / `assignCharmSlotImage` / `registerCurrentPhotoAsBgRef`（従来は Undo 自体が無かった）には通常の pushUndoState を入れた。

### 3-11. M9: showcase スターターの生成順序（単位5b・中）

裏取り結果: レビューの言う実行時エラーは起きない（renderShowcasePanel は ensureShowcase でガードされ空の既定構成を自動生成する）。実害は「初回切替でスターター生成より先に syncControlsFromProject が走り、空構成が作られた後は showcase が存在するためスターター生成分岐がデッドコードになる」機能不全だった。
`onTemplateTypeChange` で、showcase 未生成なら syncControlsFromProject の前に `createShowcaseStarter('hero')` を生成する順序へ入れ替えた。

### 3-12. M10: null ガードの統一（単位5b・中）

対象関数の冒頭に `if (!project) return;` と `project.templateData = project.templateData || {};` / `project.bgConfig = project.bgConfig || {};` の補完を統一して入れた（changeArtboardPreset、onBgModeChange、updateBgConfig、onTemplateTypeChange、updateTemplateField、updateCharmGridLayout、updateCharmSlot、assignCharmSlotImage）。

### 3-13. M11: pickLabelStyle の既定値埋め（単位5b・中）

書式12フィールドの既定値を `LABEL_STYLE_DEFAULTS` として定数化し（新規ラベルの生成値・描画側フォールバックと一致: fontFamily 'serif'、fontSize 34、color '#3d352e'、haloWidth 7、haloColor '#ffffff'、bold false、align 'auto'、bgBand false、bandColor '#ffffff'、bandOpacity 0.55、maxWidthRatio 0、lineStyle 'straight'）、`pickLabelStyle` が全フィールドを既定値で埋めて返すようにした。これにより、お気に入り書式・一括適用の Object.assign で「太字をやめる」「帯を消す」等の既定戻しが効くようになった。

### 3-14. M12: placeStampAsset / assignCharmSlotImage の await 後ガード（単位5b・中）

- `placeStampAsset`: 画像読込を先に行い、成功後に pushUndoState してから配置する（従来は読込失敗でも「変化なし」履歴が積まれた）。uid は `'st_' + Date.now()` から `showcaseUid('st')`（時刻+連番+乱数）へ変更し衝突を解消。開始時の project を控え、待機中に写真が切り替わっていたら配置しない。
- `assignCharmSlotImage` / `selectBgRefAsset` も同様に、await 後に project が変わっていたら markDirty しない。
- `loadMuseResultOntoCanvas` / `restoreSourceBase` は入口の排他チェックは元々あった（§5 参照）が、await 中に写真が切り替わると旧プロジェクトの控えを新プロジェクトの履歴へ積む経路が残っていたため、同一 project の場合だけ履歴へ積むガードを追加した。

### 3-15. M13: Editor.cs updatedAt の単調増加（単位6・中）

`SaveEditorProjectInternal` で、既存ファイルの updatedAt を（expected 照合の有無にかかわらず）読み取り、新しい updatedAt を `max(現在時刻, max(既存値, editorProjectsMaxUpdatedAt) + 1)` で底上げするようにした。同一ミリ秒の連続保存や時刻の巻き戻しで updatedAt が同値・減少し、楽観ロック照合をすり抜ける経路を塞いだ。

### 3-16. M14: Editor.cs 読込失敗と「ファイルなし」の区別（単位6・中）

- アセット索引: `ReadEditorAssetIndexLocked(kind, out bool loadFailed)` を追加し、従来シグネチャは委譲ラッパーとした。ファイルが無い場合は正常（loadFailed=false）、読込・パース失敗や空ファイルは loadFailed=true。書き込み経路（SaveEditorAssetInternal / DeleteEditorAssetInternal）は loadFailed 時に中止する（登録時は書いたファイルも消す）。
- ユーザーテンプレート: M3 の既存テスト制約（ハンドラ本体が `LoadUserTemplatesNoLock()` を使う形）を維持するため、シグネチャは変えず、判定専用の `UserTemplatesFileUnreadableNoLock()` を追加した。保存・削除ハンドラは読込失敗時に 500 で中止する。
- 読み取り専用経路（一覧取得等）は従来どおり空フォールバックのまま（表示が空になるだけで破壊はしないため）。

### 3-17. L2: jumpToHistory の直接適用化（単位2・低）

逐次ステップ方式（中間のスナップショットが削除済み画像を参照すると目標へ届かない）をやめ、目標スナップショットを直接1回だけ `applySnapshot` する方式へ書き換えた。前進・後退ともスタックの積み替えは pop 順 = 適用順になるよう並べ、失敗時はスタックを丸ごと復元する（中断時は無言、失敗時のみトースト）。

### 3-18. L3: 上部バーの折り返し（単位1・低）

`.topbar` を固定高さ48pxから `min-height: 48px` + `flex-wrap: wrap` へ変更した。狭幅では右端ボタンが画面外に切れず、2段目へ回る。

### 3-19. L4: ぼかし基準と面積しきい値の比例化（単位2・低）

- `applyWhiteBgPipeline` / `applyAdditiveCorrection` の polygonFeather 基準を横幅 `w/900` から長辺 `Math.max(w, h)/900` へ統一した。
- `buildBackgroundCandidateMask` の再分類しきい値 200px 固定を、画像面積比 `max(50, round(200 * (w*h) / (900*900)))` へ。
- `buildBlockBackgroundMap` のブロック内サンプル最小数 20 固定を、ブロック面積比 `max(4, round(20 * blockSize² / 48²))` へ。

いずれも 900px 基準では従来値と一致する。

### 3-20. L5: selectItem の写真0枚分岐のリセット追加（単位3・低）

既存のリセットに加え、`selectedProjectKey = ''`、`project` の新規既定化、`saveConflictPending = false`、`selectedPhotoMissing = false`、`selectedAnnotationId / selectedStampUid = null` を揃えた。

### 3-21. L7: 寸法線テキストの実効フォントサイズ共有（単位3・低）

長文を線の長さに合わせて縮小する計算を純粋関数 `dimensionTextFontSize(ann, artW, lineLenPx)` へ切り出し、描画（drawDimension）とヒット矩形（getDimensionTextRect）の両方が使うようにした。あわせて getDimensionTextRect の文字列選択を描画側に揃え、先頭が改行の場合はプレースホルダ「寸法を入力」の幅で測るようにした。

### 3-22. L8: shadow の 0 を有効値として扱う（単位3・低）

`drawSubjectWithShadow` の `(sc.shadowBlur || 16)` / `(sc.shadowOpacity || 26)` を `!= null` 判定へ変更し、既定値もプロジェクト生成時の値（shadowBlur 18 / shadowOpacity 26）に揃えた。shadowOpacity はスライダー min=0 で到達可能だった（shadowBlur は保存データ経由のみ）。

### 3-23. L9: 白背景 ref のぼかし比例化（単位3・低）

`buildProcessedSubjectCanvas` の基準空背景ぼかし `blur(6px)` 固定を、長辺比例 `max(1, round(6 * max(w,h) / 900))` へ変更した（900px で従来と一致）。

### 3-24. L10: computeCoverFit のクランプ是正（単位4・低）

拡大率1未満（dw < frameW）では従来のクランプ区間 `[frameW-dw, 0]` が反転して常に左上へ張り付いていた。区間を大小を揃えて（min/max）から使う形にし、切り出し範囲（sx/sy）も元画像内に収まるようクランプ（収まらない場合は中央）した。拡大率1以上では従来と同一の結果になる。

### 3-25. L11: currentArtAspect の更新位置（単位4・低）

`renderStageNow` でステージ寸法が決まった時点で `currentArtAspect = cw / ch` を設定するようにした。従来は描画（drawShowcase）の中でしか更新されず、プリセット変更直後のヒット判定が古い比で計算されていた。描画前のヒット判定は renderStageNow 経由の再描画が先行するため、これで揃う。

### 3-26. L12/L13/L14: showcase の細部（単位4・低）

- L12: `hitTestShowcaseAt` で、素材画像が無い decor（描画されない）をヒット対象から除外した。
- L13: `getElementRect` の text 幅フォールバックを 0.3 から描画・測定側の 0.4 へ統一した。
- L14: `drawShowcaseBadge` のピル型に、円形と同様の `maxWidth`（テキスト開始位置からピル右端までの幅）を head/sub へ渡すようにした。

### 3-27. L15/L16: 選択解除とキーガード（単位5a・低）

- L15: 空白クリックで showcase 要素の選択を解除した際に `renderShowcaseInspector()` を呼び、案内表示へ戻すようにした。注記・スタンプ選択時にも showcase 側の選択を外してパネルを同期する。
- L16: keydown の Delete/Backspace と Ctrl+Z / Ctrl+Y のガードを `/INPUT|TEXTAREA/` から `/INPUT|TEXTAREA|SELECT/` へ統一した（矢印キー側には元々含まれていた）。

### 3-28. L17/L18: 影チップと UI 同期（単位5b・低）

- L17: `maybeSuggestAdditive` は土台が未描画（previewBaseCanvas が 0 サイズ）の間は判定を保留し、キャッシュへ書かないようにした。従来は result:false がキー付きで固定され、描画後も再判定されなかった。
- L18: (a) `renderAnnotationControls` で幅プリセットに無い値のとき `ann-width-preset` を明示的に空へ戻す。(b) `focusAnnotationOnCanvas` でスタンプ選択を外した際に `renderStampControls()` も呼ぶ。

### 3-29. L19/L20: 設定保存とバージョンチェック（単位5b・低）

- L19: `saveEditorSettings` が `res.ok` を確認して成否を返すようにし、`saveFavoriteStyle` は結果に応じて成功/失敗トーストを出し分けるようにした（従来は HTTP エラー無視＋成功トースト先行）。他の呼び出し元は戻り値を無視するため影響なし。
- L20: `checkWorkspaceVersion` に実行中ガードを追加し、ゲート時刻（lastWorkspaceFetchAt）を開始時点で更新した。visibilitychange と window focus の近接発火による二重取得を防ぐ。

### 3-30. L21〜L24: Editor.cs の低4件（単位6・低）

- L21 上限不整合: プロジェクト保存専用の上限 `MaxEditorProjectJsonBytes = 24MB` を追加し、`HandleSaveEditorProject` の読み取りと 413 メッセージに使うようにした（共通上限 8MB は設定・テンプレート用に維持）。マスク（バイナリ約6MB→Base64 約8MB）を含む正当な下書きが常に 413 になる問題への対処。
- L22 id キャスト: 保存・削除ハンドラの `(string)item["id"]` を `item.Value<string>("id")` へ置換した（非文字列でも例外にならない）。
- L23 非原子更新: 保存前に既存マスクのバイト列を控え、JSON 文字列のシリアライズをファイル操作前に済ませ、JSON 書き込みが例外になったら既存マスクを復元（無かった場合は削除）してからエラーで返すようにした。
- L24 型素通り: §3-15 の変更に含む。expectedUpdatedAt が存在するのに Integer でなければ、競合ではなく通常エラー（「expectedUpdatedAt が不正です」）で返す。

---

## 4. テスト結果

`node --test tools/tests/editor-workspace.test.mjs` → **25件全パス**（従来24件＋新規1件）。C# 5 禁止構文の走査（テスト内包）も通過。editor.html のスクリプト全体は `node --check` で構文確認済み。

### 追加した回帰テスト（新規テスト1件に集約）

「全体レビュー全件修正: 無限ループ回避・cover・寸法ヒット・テキストリサイズ・書式既定」

- splitLongToken/layoutLines: 1文字幅が上限を超える入力でも無限ループせず、各文字が1行として前進すること（H1）
- computeCoverFit: 拡大率0.5で中央配置（dx=dy=50）になり、オフセットが端でクランプされること（L10）
- dimensionTextFontSize / getDimensionTextRect: 長文で実効フォントが縮小され（34→30）、ヒット矩形も縮小後の幅で測られること、先頭改行ではプレースホルダ幅になること（L7）
- applyElementRect: 横だけのリサイズで fontSize が変わらないこと（M5）
- pickLabelStyle: 全12フィールドが既定値で埋まること（M11）
- 配線チェック: 世代ガード、パネルUndo（3関数）、pointercancel、ドラッグ遅延Undo、exportInFlight と下書き掃除、projectEditSeq、saveEditorSettings の res.ok、onTemplateTypeChange の順序、jumpToHistory の直接適用、placeStampAsset の uid（H2/H3/M4/M6/M7/M8/M9/M12/L2/L19）
- Editor.cs の文字列チェック: updatedAtFloor、expectedUpdatedAt の型エラー、out bool loadFailed、UserTemplatesFileUnreadableNoLock、MaxEditorProjectJsonBytes、Value<string>("id") への置換と `(string)item["id"]` の不在（M13/M14/L21/L22/L24）

### 既存テストの追随修正（アサーションの意味は不変）

- P1補強テスト: `applySnapshot` の戻り値三値化に合わせ、文字列チェックを `return false` から `return 'failed'` / `return 'cancelled'` へ更新した（§3-3 の意図的な仕様変更）。
- P2 / P2.5 テスト: 抽出関数リストに `dimensionTextFontSize` を追加（getDimensionTextRect の依存先が増えたため）。
- P3 テスト・P1系テスト: VM スタブに新規グローバル（projectEditSeq / snapshotApplyInFlight / snapshotGeneration / autoSaveTimer / nudge 系）の宣言を追加した。

### コンパイルについて

C# のフルコンパイルは、この作業環境に System.Windows.Forms / System.Drawing の参照アセンブリが無くローカルでは実施できなかった。変更は C# 5 互換の基本構文のみで、テスト内の禁止構文走査は通過している。最終確認は CI（GitHub Actions の Windows ジョブ）のビルド結果で行うこと。

---

## 5. 未修正・対象外とした指摘と理由

### L25: onclick 属性内 escapeHtml の限界（単位3/5a/5b・低）→ 現状維持

onclick 属性内の JS 文字列リテラルへ escapeHtml 済みの値を差し込む箇所が複数ある。escapeHtml は `'` を `&#39;` に変換するため通常のブラウザでは属性値として安全に解釈されるが、原理的には万全ではない、という指摘。
現状維持とした理由: 差し込まれる値はすべて内部生成値のみで、外部入力は混ざらない。具体的には、写真 md5（サーバー発行の16進文字列）、注記 id（`ann_` + 時刻 + 乱数）、showcase 要素 id（showcaseUid）、素材 id（サーバー発行）、色（`<input type=color>` の値で常に #rrggbb 形式）、ユーザーテンプレート id（サーバー発行の GUID）。全箇所を data 属性＋イベント委譲へ置き換える改修はパネル全体に及ぶ大規模変更で、今回の修正範囲（重大度順の全件対応）に対して回帰リスクが見合わない。再レビューで優先度が上がる場合は、別計画として委譲方式への移行を検討する。

### 単位5a: flood_seed のキャッシュ無効化漏れ → 誤検出（対象外）

裏取りの結果、flood_seed の pointerdown ハンドラは markDirty を呼んでおり、markDirty 自体が invalidateProcessedCache と scheduleRender を実行するため、指摘された不整合は実在しなかった。変更なし。

### 単位5b: loadMuseResultOntoCanvas / restoreSourceBase の「排他フラグなし」 → 一部誤検出

両関数とも入口で `snapshotApplyInFlight` を見て早期 return しており、「排他なし」は誤りだった。ただし await 中の写真切替で旧プロジェクトの控えを新プロジェクトの履歴へ積む経路は実在したため、その分だけ §3-14 でガードを追加した。

### 単位4: 回転リサイズのアンカー残差 → 受容済みの範囲は対象外

39afd9c で受容済みの decor のアスペクト崩し起因の残差は変更していない。今回対象としたのは、テキスト測定高さのズレに起因する受容範囲を超える分のみ（§3-7）。

### 単位5b: nudgeUndoArmed と Ctrl+Z の競合／インライン編集の blur 順序 → 裏取り未確認のため対象外

裏取り段階で再現・確定できなかった2件。推測での変更は入れていない。

---

## 6. 変更ファイル一覧

| ファイル | 変更概要 |
|---|---|
| tools/web/editor.html | §3-1〜3-14、3-17〜3-29 の各修正（高3・中10・低20件分） |
| tools/FurimaServerNative.Editor.cs | §3-15、3-16、3-30（中2・低4件分） |
| tools/tests/editor-workspace.test.mjs | 新規回帰テスト1件追加、既存テストの追随修正 |
| EDITOR_FULL_REVIEW_FIX_REPORT.md | 本報告書（新規） |

Core.cs の変更はなし（エディタ関連ルートに変更不要だったため）。
