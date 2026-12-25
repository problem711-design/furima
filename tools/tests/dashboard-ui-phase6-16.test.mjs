// フェーズ 6-16 (§51): PC 管理画面 UI/UX 改善・レイアウト不具合是正の契約検証
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(here, '..', '..');
const csPath = path.join(repoRoot, 'tools', 'DashboardHtml.cs');
const htmlPath = path.join(repoRoot, 'tools', 'web', 'dashboard.html');

test('DashboardHtml.cs が埋め込みリソース FurimaDashboard.html を読み込み __AUTH_TOKEN__ を置換する', () => {
    const cs = readFileSync(csPath, 'utf8');
    const html = readFileSync(htmlPath, 'utf8');
    assert.ok(cs.includes('"FurimaDashboard.html"'), '埋め込みリソース名 FurimaDashboard.html の参照がない');
    assert.ok(cs.includes('GetManifestResourceStream'), 'GetManifestResourceStream が使われていない');
    assert.ok(html.includes("const AUTH_TOKEN = '__AUTH_TOKEN__';"), 'dashboard.html に __AUTH_TOKEN__ プレースホルダがない');
});

test('§51 項目1: ヘッダーが 1 行＋狭幅時ドロップダウン選択へ切り替わる', () => {
    const html = readFileSync(htmlPath, 'utf8');
    const headerMatch = html.match(/<header[\s\S]*?<\/header>/);
    assert.ok(headerMatch, '<header> が見つからない');
    const header = headerMatch[0];
    assert.ok(header.includes("id='filter-select'"), '狭幅用 #filter-select がない');
    assert.ok(!header.includes('overflow-x-auto'), '左方向溢れの原因となる overflow-x-auto がヘッダーに残っている');
    assert.ok(html.includes("filterSelect.value = filter"), 'setFilter に #filter-select 同期がない');
    assert.ok(html.includes("['filter-opt-all'"), 'updateStats に <option> 件数同期がない');
});

test('§51 共通・項目2・3・4: 3 モーダルのスクロール枠分離とプレビュー・単品操作の契約を満たす', () => {
    const html = readFileSync(htmlPath, 'utf8');
    for (const id of ['claude-references-grid', 'claude-reference-picker-grid', 'photo-trash-grid']) {
        const line = html.split('\n').find(l => l.includes(`id='${id}'`));
        assert.ok(line, `${id} が見つからない`);
        assert.ok(!line.includes('flex-1'), `${id} 自体に flex-1 が残っている (スクロール潰れバグ再発リスク)`);
        assert.ok(!line.includes('overflow-y-auto'), `${id} 自体に overflow-y-auto が残っている`);
    }
    assert.ok(html.includes("id='claude-reference-preview-modal'"), '参考画像拡大プレビューモーダルがない');
    assert.ok(html.includes("id='photo-trash-preview-modal'"), '写真ゴミ箱拡大プレビューモーダルがない');
    assert.ok(html.includes("id='photo-trash-perm-count'"), '#photo-trash-perm-count がない');
    assert.ok(html.includes('function syncPhotoTrashCardVisual('), 'syncPhotoTrashCardVisual がない');
    assert.ok(html.includes('openClaudeReferencePreview(${idx}, "picker")'), 'ピッカーが案A(クリックで拡大プレビュー)になっていない');
    assert.ok(html.includes("id='viewer-claude-reference-thumb' src='' class='w-8 h-8 rounded object-contain"), '選択済みミニサムネイルが object-contain でない');

    // inline JS の構文検証
    const scriptMatch = html.match(/<script>([\s\S]*?)<\/script>/);
    assert.ok(scriptMatch, 'inline script が見つからない');
    new vm.Script(scriptMatch[1], { filename: 'DashboardHtml.phase6-16.js' });
});

function extractJsBlock(src, marker) {
    const start = src.indexOf(marker);
    assert.ok(start >= 0, 'marker が見つからない: ' + marker);
    const braceStart = src.indexOf('{', start);
    let depth = 0;
    for (let i = braceStart; i < src.length; i++) {
        const ch = src[i];
        if (ch === '{') depth++;
        else if (ch === '}') {
            depth--;
            if (depth === 0) return src.slice(start, i + 1);
        }
    }
    throw new Error('波括弧が閉じない: ' + marker);
}

test('§52 項目1: #toast が z-[200] 最前面で _hideTimer により連打時の早期消滅を防ぐ', () => {
    const html = readFileSync(htmlPath, 'utf8');
    const toastLine = html.split('\n').find(l => l.includes("id='toast'"));
    assert.ok(toastLine, '#toast が見つからない');
    assert.ok(toastLine.includes('z-[200]'), '#toast に z-[200] が設定されていない');
    assert.ok(!toastLine.includes('z-50'), '#toast に旧 z-50 が残っている');

    const script = html.match(/<script>([\s\S]*?)<\/script>/)[1];
    const showToastSrc = extractJsBlock(script, 'function showToast');
    assert.ok(showToastSrc.includes('_hideTimer'), 'showToast が _hideTimer を制御していない');

    const classSet = new Set(['translate-y-20', 'opacity-0']);
    const toastEl = {
        _hideTimer: null,
        classList: {
            add: (...cls) => cls.forEach(c => classSet.add(c)),
            remove: (...cls) => cls.forEach(c => classSet.delete(c)),
            contains: (c) => classSet.has(c)
        }
    };
    const msgEl = { innerText: '' };
    const timers = new Map();
    let nextTimerId = 1;
    const ctx = vm.createContext({
        document: {
            getElementById: (id) => (id === 'toast' ? toastEl : id === 'toast-msg' ? msgEl : null)
        },
        setTimeout: (fn, ms) => {
            const id = nextTimerId++;
            timers.set(id, { fn, ms });
            return id;
        },
        clearTimeout: (id) => {
            timers.delete(id);
        }
    });
    vm.runInContext(showToastSrc + '; globalThis.__showToast = showToast;', ctx);

    ctx.__showToast('1件目');
    assert.equal(timers.size, 1);
    const firstId = [...timers.keys()][0];
    ctx.__showToast('2件目');
    assert.equal(timers.has(firstId), false, '連続通知時に前回のタイマーが clearTimeout されていない');
    assert.equal(timers.size, 1);
    assert.equal(msgEl.innerText, '2件目');
    assert.ok(classSet.has('opacity-100'));

    const remaining = [...timers.values()][0];
    remaining.fn();
    assert.ok(classSet.has('opacity-0'));
    assert.ok(classSet.has('translate-y-20'));
});

test('§52 項目2: 全 20 モーダル背景が bindSafeBackdropClose 経由となりドラッグアウトで閉じない', () => {
    const html = readFileSync(htmlPath, 'utf8');
    const modalIds = [
        'batch-edit-modal',
        'merge-modal',
        'photo-viewer-modal',
        'photo-lightbox-modal',
        'claude-references-modal',
        'claude-reference-picker-modal',
        'claude-reference-preview-modal',
        'claude-custom-register-modal',
        'photo-trash-modal',
        'photo-trash-preview-modal',
        'claude-jobs-modal',
        'cleanup-modal',
        'add-modal',
        'edit-modal',
        'settings-modal',
        'template-editor-modal',
        'confirm-modal',
        'sales-breakdown-modal',
        'tax-csv-modal',
        'csv-reconcile-modal'
    ];
    for (const id of modalIds) {
        const line = html.split('\n').find(l => l.includes(`id='${id}'`));
        assert.ok(line, `${id} が見つからない`);
        assert.ok(!/onclick=['"]close/.test(line), `${id} 背景に inline onclick='close...()' が残っている`);
    }

    const script = html.match(/<script>([\s\S]*?)<\/script>/)[1];
    const bindSrc = extractJsBlock(script, 'function bindSafeBackdropClose');
    const initSrc = extractJsBlock(script, 'function initSafeModalBackdrops');
    for (const id of modalIds) {
        assert.ok(initSrc.includes(`'${id}'`), `initSafeModalBackdrops に ${id} が登録されていない`);
    }

    const els = new Map();
    const makeEl = (id) => {
        const listeners = {};
        return {
            id,
            addEventListener: (type, fn) => {
                (listeners[type] = listeners[type] || []).push(fn);
            },
            dispatch: (type, target) => {
                for (const fn of (listeners[type] || [])) fn({ target });
            }
        };
    };
    const stubNames = [
        'closeBatchEditModal', 'closeMergeModal', 'closePhotoViewer', 'closePhotoLightbox',
        'closeClaudeReferencesModal', 'closeClaudeReferencePicker', 'closeClaudeReferencePreview', 'closeClaudeCustomRegisterModal',
        'closePhotoTrashModal', 'closePhotoTrashPreview', 'closeClaudeJobsModal',
        'closeCleanupModal', 'closeAddModal', 'closeEditModal', 'closeSettingsModal',
        'closeTemplateEditorModal', 'closeConfirmDialog',
        'closeSalesBreakdownModal', 'closeTaxCsvModal', 'closeCsvReconcileModal'
    ];
    const sandbox = {
        document: {
            getElementById: (id) => {
                if (!els.has(id)) els.set(id, makeEl(id));
                return els.get(id);
            }
        },
        closedCount: {}
    };
    for (const fnName of stubNames) {
        sandbox.closedCount[fnName] = 0;
        sandbox[fnName] = () => { sandbox.closedCount[fnName]++; };
    }
    const ctx = vm.createContext(sandbox);
    vm.runInContext(bindSrc + '\n' + initSrc + '; initSafeModalBackdrops();', ctx);

    const editModal = els.get('edit-modal');
    assert.ok(editModal, 'edit-modal が登録されていない');
    const innerInput = { id: 'edit-title-input' };

    // 入力欄で mousedown -> 背景外へドラッグアウトして click が背景に発火 -> 閉じないこと
    editModal.dispatch('pointerdown', innerInput);
    editModal.dispatch('mousedown', innerInput);
    editModal.dispatch('click', editModal);
    assert.equal(ctx.closedCount.closeEditModal, 0, 'モーダル内からのドラッグアウトで閉じてしまった');

    // 背景を直接押して離した場合のみ閉じること
    editModal.dispatch('pointerdown', editModal);
    editModal.dispatch('mousedown', editModal);
    editModal.dispatch('click', editModal);
    assert.equal(ctx.closedCount.closeEditModal, 1, '背景直接クリックでモーダルが閉じなかった');
});

test('全モーダルが基盤 (backdrop / フォーカス管理 / ARIA / Escape) に登録されている', () => {
    const html = readFileSync(htmlPath, 'utf8');
    const modalIds = [...new Set([...html.matchAll(/id='([a-z0-9-]+-modal)'/g)].map((m) => m[1]))];
    assert.ok(modalIds.length >= 17, 'モーダルが 17 個未満しか見つからない: ' + modalIds.length);
    const backdropMatch = html.match(/function initSafeModalBackdrops\(\) \{[\s\S]*?\n        \}/);
    assert.ok(backdropMatch, 'initSafeModalBackdrops が見つからない');
    const focusMatch = html.match(/function initModalFocusManagement\(\) \{[\s\S]*?const focusableSel/);
    assert.ok(focusMatch, 'initModalFocusManagement が見つからない');
    for (const id of modalIds) {
        assert.ok(backdropMatch[0].includes("'" + id + "'"), 'backdrop 未登録: ' + id);
        assert.ok(focusMatch[0].includes("'" + id + "'"), 'フォーカス管理未登録: ' + id);
        const tagMatch = html.match(new RegExp("<div id='" + id + "'[^>]*>"));
        assert.ok(tagMatch && tagMatch[0].includes("role='dialog'"), 'role=dialog なし: ' + id);
        assert.ok(tagMatch && tagMatch[0].includes("aria-modal='true'"), 'aria-modal なし: ' + id);
    }
    const keydownMatch = html.match(/キーボードショートカット[\s\S]*?\n            \}\);/);
    assert.ok(keydownMatch, 'キーボードショートカットのハンドラが見つからない');
    assert.ok(keydownMatch[0].includes('claude-custom-register-modal'), 'Escape チェーンに登録確認モーダルがない');
    const regIdx = keydownMatch[0].indexOf('claude-custom-register-modal');
    const viewerIdx = keydownMatch[0].indexOf('photo-viewer-modal');
    assert.ok(regIdx >= 0 && viewerIdx >= 0 && regIdx < viewerIdx, 'Escape チェーンで登録確認モーダルが写真ビューアーより先に処理されていない');
    assert.ok(html.includes("replace(/&/g,"), 'jsStr に & のエスケープがない');
});

test('商品複製 (もう一度出品する): カードの複製ボタンと duplicate エンドポイント呼び出しがある', () => {
    const html = readFileSync(htmlPath, 'utf8');
    const csCore = readFileSync(path.join(repoRoot, 'tools', 'FurimaServerNative.Core.cs'), 'utf8');
    const csItems = readFileSync(path.join(repoRoot, 'tools', 'FurimaServerNative.Items.cs'), 'utf8');
    assert.ok(html.includes("onclick='duplicateItem(${item.id})'"), 'カードに複製ボタンがない');
    assert.ok(html.includes("'/duplicate'"), 'duplicate エンドポイントへの fetch がない');
    assert.ok(html.includes('async function duplicateItem(id)'), 'duplicateItem 関数がない');
    assert.ok(csCore.includes('"/duplicate"') && csCore.includes('HandleDuplicateItem'), 'サーバーのルート登録がない');
    assert.ok(csItems.includes('HandleDuplicateItem'), 'サーバーのハンドラがない');
    assert.ok(csItems.includes('"DRAFT_DONE"'), '複製先ステータスが DRAFT_DONE でない');
});

test('番号だけモード (stampOnly): 加工方法セレクトと送信分岐・サーバー側処理がある', () => {
    const html = readFileSync(htmlPath, 'utf8');
    const csClaude = readFileSync(path.join(repoRoot, 'tools', 'FurimaServerNative.Claude.cs'), 'utf8');
    const csDelivery = readFileSync(path.join(repoRoot, 'tools', 'FurimaServerNative.ClaudeDelivery.cs'), 'utf8');
    const csStore = readFileSync(path.join(repoRoot, 'tools', 'ClaudeJobStore.cs'), 'utf8');
    assert.ok(html.includes("id='viewer-claude-mode'"), '加工方法セレクトがない');
    assert.ok(html.includes("<option value='stamp'>番号だけ</option>"), '番号だけの選択肢がない');
    assert.ok(html.includes('function onViewerClaudeModeChange()'), 'モード切替ハンドラがない');
    assert.ok(html.includes("stampOnly: true"), 'stampOnly ペイロードがない');
    assert.ok(html.includes("番号を振りました"), '番号だけ完了時の文言がない');
    assert.ok(html.includes("job.stampOnly"), 'ジョブ一覧の番号だけバッジがない');
    assert.ok(csStore.includes('public bool stampOnly'), 'ClaudeJob に stampOnly フィールドがない');
    assert.ok(csClaude.includes('ProcessStampOnlyJob(created.jobId)'), '作成直後の即時処理呼び出しがない');
    assert.ok(csClaude.includes('"stampOnly"'), '公開ジョブ JSON に stampOnly がない');
    assert.ok(csDelivery.includes('private static void ProcessStampOnlyJob'), 'ProcessStampOnlyJob がない');
    assert.ok(csDelivery.includes('private static byte[] StampNumberOnImage'), 'StampNumberOnImage がない');
    assert.ok(csDelivery.includes('TryBuildClaudeDeliveryCopy(raw, out normalized'), '配達用コピー化の流用がない');
});

test('番号の統一 (Build 4): AI 側の番号チェック廃止と写真ごとの番号指定', () => {
    const html = readFileSync(htmlPath, 'utf8');
    const csClaude = readFileSync(path.join(repoRoot, 'tools', 'FurimaServerNative.Claude.cs'), 'utf8');
    const csDelivery = readFileSync(path.join(repoRoot, 'tools', 'FurimaServerNative.ClaudeDelivery.cs'), 'utf8');
    const csStore = readFileSync(path.join(repoRoot, 'tools', 'ClaudeJobStore.cs'), 'utf8');
    // ワーカー後付け番号の UI (ダッシュボードの番号チェック) は廃止
    assert.ok(!html.includes("id='viewer-claude-stamp-check'"), 'ダッシュボードの番号チェックが残っている');
    assert.ok(!html.includes('viewerStampChecked'), 'viewerStampChecked が残っている');
    assert.ok(!html.includes('payload.stampNumber'), 'stampNumber ペイロードが残っている');
    // 写真ごとの番号指定パネルと送信
    assert.ok(html.includes("id='viewer-claude-stamp-numbers'"), '番号指定パネルがない');
    assert.ok(html.includes('function renderViewerStampNumbers()'), '番号パネルの描画関数がない');
    assert.ok(html.includes('t.number = viewerStampNumberFor(t.md5, i + 1)'), '写真ごとの番号の割り当てがない');
    // サーバー側: ClaudeJobPhoto.number の保持と実効番号の決定
    assert.ok(csStore.includes('public int number'), 'ClaudeJobPhoto に number フィールドがない');
    assert.ok(csClaude.includes('obj["number"]'), '作成ハンドラが number を読んでいない');
    assert.ok(csClaude.includes('{ "number", ph.number }'), '公開ジョブ JSON に number がない');
    assert.ok(csDelivery.includes('photo.number >= 1 && photo.number <= 999'), '実効番号の決定がない');
    // listText は番号だけ分岐より前で宣言する (Build 3 の TDZ バグ是正)
    const sendFn = html.slice(html.indexOf('async function sendViewerPhotosToClaude()'));
    assert.ok(sendFn.indexOf('const listText') < sendFn.indexOf("modeSel.value === 'stamp'"), 'listText の宣言位置が番号だけ分岐より後になっている');
});

test('Phase 1b レビュー修正: 売却日入力の秒表示と最後のストア削除ガード等の契約', () => {
    const html = readFileSync(htmlPath, 'utf8');
    // 売却日 datetime-local 3箇所すべてに step='1' (秒まで表示・編集可能)
    for (const id of ['batch-sold-at', 'add-sold-at', 'edit-sold-at']) {
        const line = html.split('\n').find(l => l.includes(`id='${id}'`));
        assert.ok(line, `#${id} が見つからない`);
        assert.ok(line.includes("step='1'"), `#${id} に step='1' がない`);
    }
    // プリセット削除ではストアは消えない (Androidと統一)。ストア削除はストア管理からのみで、
    // 最後の1件ガードはストア管理側にある
    assert.ok(!html.includes('const isLastStore = !!(p.isStore && presets.filter(x => x.isStore).length <= 1);'),
        'プリセット一覧に旧・最後のストア削除ガードが残っている');
    assert.ok(!html.includes('const isLastStore = !!(target.isStore && presets.filter(x => x.isStore).length <= 1);'),
        'deletePresetByIndex に旧・最後のストア削除ガードが残っている');
    assert.ok(html.includes('プリセットを削除しても対応ストアは消えない'),
        'プリセット削除でストアが消えない旨の明示がない');
    assert.ok(html.includes('最後の1件のストアは削除できません'), 'ストア管理側の最後のストア削除ブロックの通知文言がない');
    // 非ストアでは色欄を隠し、保存時も storeColor を空にする。
    // ストア色はストア管理側が正のため、編集保存では既存色を保持し
    // 非表示の色欄 DOM 値は読まない (レビュー High 1: 色巻き戻り防止)
    assert.ok(html.includes("id='setting-preset-store-color-row'"), '#setting-preset-store-color-row がない');
    assert.ok(html.includes('storeColor: isStore ? (existing.storeColor || "") : ""'),
        '編集保存時の storeColor 保持/クリアがない');
    assert.ok(!html.includes('getElementById("setting-preset-store-color").value.trim()'),
        'プリセット保存が非表示の色欄 DOM 値を読んでいる');
    // 新規追加モーダルの初期出品ストア (アクティブストア優先、無ければ最初のストア)
    assert.ok(html.includes('let initialStoreId = presetStoreId(activePreset);'), 'openAddModal の初期ストア決定がない');
    assert.ok(html.includes('listed: initialStoreId ? [initialStoreId] : []'), 'openAddModal の初期 listedStores 設定がない');
});


// ===== Phase 2 (Build 9): 売上ダッシュボード・確定申告CSV 契約 =====
function phase2Context() {
    const html = readFileSync(htmlPath, 'utf8');
    const script = html.match(/<script>([\s\S]*?)<\/script>/)[1];
    const parts = [
        'function isItemTrashed',
        'function isSoldFamilyStatus',
        'function calcItemSalesFigures',
        'function formatYen',
        'function statRangeBounds',
        'function normalizeSelectedStoreFilters',
        'function matchesSalesTargetStores',
        'function parseExternalOrderIds',
        'function getAllExternalOrderIds',
        'function derivePrimaryExternalOrderId',
        'function matchesSearchScope',
        'function matchesStatSearch',
        'function matchesSoldStoreFilter',
        'function selectSalesItems',
        'function summarizeSalesItems',
        'function formatTaxCsvDate',
        'function selectTaxCsvItems',
        'function buildTaxCsvContent',
        'function csvEscape',
        'function checkIsBundle'
    ].map(marker => extractJsBlock(script, marker));
    const ctx = vm.createContext({
        pcSettings: { defaultFeeRatePercent: 5, defaultShippingCost: 210, defaultExpenseCost: 55 },
        resolveStoreName: (id) => ({ yahoo_furima: 'Yahoo!フリマ', mercari: 'メルカリ' }[id] || id)
    });
    vm.runInContext(parts.join('\n')
        + '\nglobalThis.__calc = calcItemSalesFigures;'
        + '\nglobalThis.__bounds = statRangeBounds;'
        + '\nglobalThis.__select = selectSalesItems;'
        + '\nglobalThis.__tax = buildTaxCsvContent;', ctx);
    return { html, script, ctx };
}

test('Phase 2: 集計コントロール・集計表モーダル・確定申告CSVボタンの要素契約', () => {
    const html = readFileSync(htmlPath, 'utf8');
    for (const id of ['stat-range-select', 'stat-store-select', 'stat-date-from', 'stat-date-to',
        'stat-include-shipping', 'stat-link-search', 'stat-search-badge', 'stat-unset-soldat-btn',
        'card-store-filter', 'stat-total-payout', 'stat-total-cost',
        'sales-breakdown-modal', 'sales-monthly-table', 'sales-store-table',
        'sales-detail-month', 'sales-detail-store', 'sales-detail-table',
        'tax-csv-modal', 'tax-csv-scope-summary']) {
        assert.ok(html.includes(`id='${id}'`), `#${id} がない`);
    }
    for (const value of ['ALL_TIME', 'THIS_MONTH', 'LAST_MONTH', 'THIS_WEEK', 'THIS_YEAR', 'LAST_YEAR', 'CUSTOM', '__UNSET__']) {
        assert.ok(html.includes(`value='${value}'`), `期間/ストア選択肢 ${value} がない`);
    }
    // 既定ON: 発送準備中含む・検索連動
    for (const id of ['stat-include-shipping', 'stat-link-search']) {
        const line = html.split('\n').find(l => l.includes(`id='${id}'`));
        assert.ok(line && line.includes('checked'), `#${id} が既定ONでない`);
    }
    assert.ok(html.includes('発送準備中 (SHIPPING) も売上に含める'), '発送準備中トグルの文言がない');
    assert.ok(html.includes('📊 月別・サイト別集計表を開く'), '集計表ボタンがない');
    assert.ok(html.includes('確定申告用売上CSV出力'), '確定申告CSVボタンがない');
    assert.ok(html.includes('function downloadTaxCsv('), 'downloadTaxCsv がない');
    assert.ok(html.includes('function downloadPcCsv()'), '既存 downloadPcCsv が消えている');
    assert.ok(html.includes('v1.7 (Build 13)'), 'バージョン表記が Build 13 でない');
    // カードのストアバッジ・取下げ確認チップ
    assert.ok(html.includes('data-store-badges='), 'カードのストアバッジ枠がない');
    assert.ok(html.includes('他ストア取下げ確認'), '他ストア取下げ確認チップがない');
    assert.ok(html.includes('function decorateItemCards('), 'decorateItemCards がない');
    // 検索連動バッジ文言と currentFilter 非連動
    assert.ok(html.includes('で集計中'), '検索連動バッジ文言がない');
    const script = html.match(/<script>([\s\S]*?)<\/script>/)[1];
    const updateStatsSrc = extractJsBlock(script, 'function updateStats');
    assert.ok(!updateStatsSrc.includes('currentFilter'), 'updateStats が currentFilter と連動している');
    const renderItemsSrc = extractJsBlock(script, 'function renderItems');
    assert.ok(renderItemsSrc.includes('updateStats()'), 'renderItems 末尾から updateStats を呼んでいない');
});

test('Phase 2: calcItemSalesFigures が注記1の raw 利益・実績手数料優先を守る', () => {
    const { ctx } = phase2Context();
    // 料率計算 + 原価控除でマイナス (クランプしない)
    const neg = ctx.__calc({ status: 'SOLD', price: 1000, soldPrice: 1000, useCustomSettings: false, costPrice: 900, actualFeeCost: null });
    assert.equal(neg.effectiveFee, 50);
    assert.equal(neg.grossProfitRaw, 1000 - 50 - 210 - 55);
    assert.equal(neg.netProfitRaw, 685 - 900);
    assert.equal(neg.payoutEstimateRaw, 1000 - 50 - 210);
    // 実績手数料 0 / 59 を優先 (null でないときだけ)
    assert.equal(ctx.__calc({ status: 'SOLD', price: 1200, soldPrice: 1200, actualFeeCost: 0 }).effectiveFee, 0);
    assert.equal(ctx.__calc({ status: 'SOLD', price: 1200, soldPrice: 1200, actualFeeCost: 59 }).effectiveFee, 59);
    assert.equal(ctx.__calc({ status: 'SOLD', price: 1200, soldPrice: 1200, actualFeeCost: 0 }).hasActualFee, true);
    // soldPrice 未入力は出品額流用 / カスタム設定OFFでは既定値
    const fallback = ctx.__calc({ status: 'SHIPPING', price: 2000, soldPrice: 0, useCustomSettings: false, feeRatePercent: 10, shippingCost: 999, expenseCost: 999 });
    assert.equal(fallback.basePrice, 2000);
    assert.equal(fallback.effectiveFee, 100);
    assert.equal(fallback.effectiveShipping, 210);
    // カスタム設定ONでは個別値
    const custom = ctx.__calc({ status: 'SOLD', price: 2000, soldPrice: 1800, useCustomSettings: true, feeRatePercent: 10, shippingCost: 160, expenseCost: 20, costPrice: 300 });
    assert.equal(custom.basePrice, 1800);
    assert.equal(custom.effectiveFee, 180);
    assert.equal(custom.netProfitRaw, 1800 - 180 - 160 - 20 - 300);
    // 新フィールド全空でもエラーにならない (注記8)
    const empty = ctx.__calc({ status: 'SOLD' });
    assert.equal(empty.basePrice, 0);
    assert.equal(empty.netProfitRaw, -210 - 55);
});

test('Phase 2: statRangeBounds の期間境界 (月曜始まりの今週・任意期間)', () => {
    const { ctx } = phase2Context();
    const now = new Date(2026, 11, 18, 12, 0, 0).getTime(); // 2026-12-18 (金)
    const thisMonth = ctx.__bounds('THIS_MONTH', '', '', now);
    assert.equal(thisMonth.startMs, new Date(2026, 11, 1).getTime());
    assert.equal(thisMonth.endMs, new Date(2027, 0, 1).getTime());
    const lastMonth = ctx.__bounds('LAST_MONTH', '', '', now);
    assert.equal(lastMonth.startMs, new Date(2026, 10, 1).getTime());
    assert.equal(lastMonth.endMs, new Date(2026, 11, 1).getTime());
    const thisWeek = ctx.__bounds('THIS_WEEK', '', '', now);
    assert.equal(new Date(thisWeek.startMs).getDay(), 1, '今週の開始が月曜でない');
    assert.equal(thisWeek.endMs - thisWeek.startMs, 7 * 24 * 60 * 60 * 1000);
    const custom = ctx.__bounds('CUSTOM', '2026-01-05', '2026-01-31', now);
    assert.equal(custom.startMs, new Date(2026, 0, 5).getTime());
    assert.equal(custom.endMs, new Date(2026, 1, 1).getTime());
    const all = ctx.__bounds('ALL_TIME', '', '', now);
    assert.equal(all.startMs, null);
    assert.equal(all.endMs, null);
});

test('Phase 2: selectSalesItems が注記4・ストア・検索・発送準備中トグルを守る', () => {
    const { ctx } = phase2Context();
    const dec = new Date(2026, 11, 10).getTime();
    const nov = new Date(2026, 10, 10).getTime();
    const items = [
        { id: 1, status: 'SOLD', soldAt: dec, soldStore: 'yahoo_furima', title: 'ブレスレット', externalOrderId: 'z111' },
        { id: 2, status: 'SOLD', soldAt: nov, soldStore: 'mercari', title: 'ピアス' },
        { id: 3, status: 'SHIPPING', soldAt: dec, soldStore: '', title: 'ブレスレット 青' },
        { id: 4, status: 'SOLD', soldAt: 0, soldStore: 'yahoo_furima', title: '売却日なし' },
        { id: 5, status: 'SOLD', soldAt: dec, soldStore: 'yahoo_furima', title: 'ゴミ箱', deletedAt: dec },
        { id: 6, status: 'MERGED', mergedParentId: 9, soldAt: dec, title: 'まとめ子' },
        { id: 7, status: 'LISTED', soldAt: dec, title: '出品中' }
    ];
    const now = new Date(2026, 11, 18).getTime();
    // 今月: 売却日未設定は集計外 + 警告対象、ゴミ箱/まとめ子/出品中は除外
    const thisMonth = ctx.__select(items, { range: 'THIS_MONTH', nowMs: now });
    assert.deepEqual(JSON.parse(JSON.stringify(thisMonth.items.map(i => i.id))), [1, 3]);
    assert.deepEqual(JSON.parse(JSON.stringify(thisMonth.unsetSoldAtItems.map(i => i.id))), [4]);
    // 全期間でも売却日未設定は集計外 + 警告対象 (注記4、Androidと統一)
    const allTime = ctx.__select(items, { range: 'ALL_TIME', nowMs: now });
    assert.deepEqual(JSON.parse(JSON.stringify(allTime.items.map(i => i.id))), [1, 2, 3]);
    assert.equal(allTime.unsetSoldAtItems.length, 1);
    // 確定申告CSV全期間出力用 includeUnsetSoldAt ではメモ付き包含対象になる
    const withUnset = ctx.__select(items, { range: 'ALL_TIME', includeUnsetSoldAt: true, nowMs: now });
    assert.deepEqual(JSON.parse(JSON.stringify(withUnset.items.map(i => i.id))), [1, 2, 3, 4]);
    // 発送準備中OFFで SOLD のみ
    const soldOnly = ctx.__select(items, { range: 'ALL_TIME', includeShipping: false, nowMs: now });
    assert.deepEqual(JSON.parse(JSON.stringify(soldOnly.items.map(i => i.id))), [1, 2]);
    // ストア絞り込み / 未設定
    assert.deepEqual(JSON.parse(JSON.stringify(ctx.__select(items, { store: 'mercari' }).items.map(i => i.id))), [2]);
    assert.deepEqual(JSON.parse(JSON.stringify(ctx.__select(items, { store: '__UNSET__' }).items.map(i => i.id))), [3]);
    // 検索連動: タイトル・外部ID
    assert.deepEqual(JSON.parse(JSON.stringify(ctx.__select(items, { query: 'ブレスレット' }).items.map(i => i.id))), [1, 3]);
    assert.deepEqual(JSON.parse(JSON.stringify(ctx.__select(items, { query: 'z111' }).items.map(i => i.id))), [1]);
});

test('Phase 2: 確定申告CSVが17列・BOM/CRLF・並び順・要確認メモを守る', () => {
    const { ctx } = phase2Context();
    const items = [
        { id: 2, status: 'SOLD', title: '後, "引用" あり', price: 1000, soldPrice: 0, soldAt: 0, createdAt: new Date(2026, 0, 2).getTime(), soldStore: '', syncUuid: 'uuid-2', externalOrderId: '', costPrice: 2000, actualFeeCost: null, mergedChildTitles: '子A、子B', mergedChildCount: 2 },
        { id: 1, status: 'SHIPPING', title: '先の商品', price: 1200, soldPrice: 1200, soldAt: new Date(2026, 11, 17).getTime(), createdAt: new Date(2026, 11, 1).getTime(), soldStore: 'yahoo_furima', syncUuid: 'uuid-1', externalOrderId: 'z732628626', costPrice: 0, actualFeeCost: 59 },
        { id: 3, status: 'SOLD', title: 'ゴミ箱', price: 500, soldPrice: 500, soldAt: new Date(2026, 11, 1).getTime(), deletedAt: 123 },
        { id: 4, status: 'MERGED', mergedParentId: 2, title: 'まとめ子', price: 500, soldPrice: 500, soldAt: new Date(2026, 11, 1).getTime() }
    ];
    const result = ctx.__tax(items, { scope: 'all', includeShipping: true });
    assert.equal(result.count, 2);
    assert.ok(result.content.startsWith('\uFEFF'), 'UTF-8 BOM がない');
    assert.ok(result.content.includes('\r\n'), 'CRLF でない');
    const lines = result.content.slice(1).split('\r\n').filter(l => l.length > 0);
    assert.equal(lines[0], '売却日,出品日,管理ID,同期UUID,外部商品ID,販売ストア,品名,ステータス,売上金額(税込),販売手数料,送料,振込対象額目安,梱包・資材経費,仕入れ原価,差引純利益,手数料計上区分,摘要・要確認メモ');
    assert.equal(lines[0].split(',').length, 17);
    // soldAt 昇順 (未設定は末尾): id=1 が先、id=2 が後
    assert.ok(lines[1].startsWith('2026/12/17,2026/12/01,1,'), '1行目の並び/日付が違う: ' + lines[1]);
    assert.ok(lines[1].includes('"z732628626"'), '外部商品IDがない');
    assert.ok(lines[1].includes('発送準備中'), 'ステータス表記がない');
    assert.ok(lines[1].includes(',1200,59,210,931,55,0,876,'), '実績手数料59円の金額列が違う: ' + lines[1]);
    assert.ok(lines[1].includes('"実績固定"'), '手数料計上区分が実績固定でない');
    assert.ok(lines[2].startsWith('未設定,2026/01/02,2,'), '売却日未設定行が違う: ' + lines[2]);
    assert.ok(lines[2].includes('"後, ""引用"" あり"'), 'RFC4180 エスケープが違う: ' + lines[2]);
    assert.ok(lines[2].includes('"料率(5%)"'), '手数料計上区分が料率でない');
    assert.ok(lines[2].includes('売却日未設定; 実売却額未入力(出品額流用); 販売ストア未設定; まとめ同梱: 子A、子B'), '要確認メモが違う: ' + lines[2]);
    // マイナス純利益がそのまま出る (1000 - 50 - 210 - 55 - 2000 = -1315)
    assert.ok(lines[2].includes(',-1315,'), 'マイナス純利益がクランプされている: ' + lines[2]);
    // 発送準備中OFFでは SHIPPING を除く
    assert.equal(ctx.__tax(items, { scope: 'all', includeShipping: false }).count, 1);
});

test('Phase 2 レビュー是正: 設定再描画・集計合計行の出品中件数・取下げチップ判定', () => {
    const html = readFileSync(htmlPath, 'utf8');
    const script = html.match(/<script>([\s\S]*?)<\/script>/)[1];
    // fetchSettings 完了時に集計・カードを再描画する (ストア選択肢/利益/バッジの陳腐化防止)
    const fetchSettingsSrc = extractJsBlock(script, 'async function fetchSettings');
    assert.ok(fetchSettingsSrc.includes('updateStats();'), 'fetchSettings が updateStats を呼んでいない');
    assert.ok(fetchSettingsSrc.includes('renderItems();'), 'fetchSettings が renderItems を呼んでいない');
    // 無限ループ防止: 再描画側から fetchSettings を呼ばない
    assert.ok(!extractJsBlock(script, 'function updateStats').includes('fetchSettings('),
        'updateStats が fetchSettings を呼んでいる (無限ループ)');
    assert.ok(!extractJsBlock(script, 'function renderItems').includes('fetchSettings('),
        'renderItems が fetchSettings を呼んでいる (無限ループ)');
    // savePcSettingsPayload 末尾でも再描画する
    const saveSrc = extractJsBlock(script, 'async function savePcSettingsPayload');
    assert.ok(saveSrc.includes('updateStats();') && saveSrc.includes('renderItems();'),
        'savePcSettingsPayload が再描画していない');
    // ストア別集計の合計行: 複数選択時は該当商品の実件数 (二重計上しない)
    const breakdownSrc = extractJsBlock(script, 'function renderSalesBreakdown');
    assert.ok(breakdownSrc.includes("selectedStoreSet.size === 0"),
        '合計行の出品中件数が複数ストア選択を反映していない');
    assert.ok(breakdownSrc.includes("matchesStoreSetByStatus(i, 'LISTED', selectedStoreSet)"),
        '合計行の出品中件数が状態連動判定を使っていない');
    assert.ok(!breakdownSrc.includes("{ text: activeListed.length + '件'"),
        '合計行が全ストア合算の出品中件数のまま');
    // 取下げ確認チップ: 成約ストア未選択の単一ストア出品では出さない
    const decorateSrc = extractJsBlock(script, 'function decorateItemCards');
    assert.ok(decorateSrc.includes('const needWithdrawCheck = item.soldStore ? otherStores.length > 0 : listed.length >= 2;'),
        'needWithdrawCheck の判定がレビュー是正通りでない');
    assert.ok(decorateSrc.includes('if (needWithdrawCheck)'),
        '取下げチップが needWithdrawCheck で判定されていない');
});
