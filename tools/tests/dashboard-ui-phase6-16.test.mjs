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

test('§52 項目2: 全 17 モーダル背景が bindSafeBackdropClose 経由となりドラッグアウトで閉じない', () => {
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
        'confirm-modal'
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
        'closeTemplateEditorModal', 'closeConfirmDialog'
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
    // 最後の1件のストアは削除ボタン非表示 + deletePresetByIndex でもブロック
    assert.ok(html.includes('const isLastStore = !!(p.isStore && presets.filter(x => x.isStore).length <= 1);'),
        'renderSettingsModalLists の最後のストア判定がない');
    assert.ok(html.includes('const isLastStore = !!(target.isStore && presets.filter(x => x.isStore).length <= 1);'),
        'deletePresetByIndex の最後のストア判定がない');
    assert.ok(html.includes('最後の1件のストアは削除できません'), '最後のストア削除ブロックの通知文言がない');
    // 非ストアでは色欄を隠し、保存時も storeColor を空にする
    assert.ok(html.includes("id='setting-preset-store-color-row'"), '#setting-preset-store-color-row がない');
    assert.ok(html.includes('storeColor: isStore ? storeColor : ""'), '編集保存時の storeColor クリアがない');
    assert.ok(html.includes('storeColor: isStoreInput ? storeColor : ""'), '新規保存時の storeColor クリアがない');
    // 新規追加モーダルの初期出品ストア (アクティブストア優先、無ければ最初のストア)
    assert.ok(html.includes('let initialStoreId = presetStoreId(activePreset);'), 'openAddModal の初期ストア決定がない');
    assert.ok(html.includes('listed: initialStoreId ? [initialStoreId] : []'), 'openAddModal の初期 listedStores 設定がない');
});
