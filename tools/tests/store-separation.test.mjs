// ストア分離ステップ1 (Build 11): 独立 stores 基盤・マイグレーション・判定ヘルパーの検証。
// dashboard.html の inline script から対象範囲を抽出して VM 評価する。
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(here, '..', '..');
const htmlPath = path.join(repoRoot, 'tools', 'web', 'dashboard.html');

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

const DEFAULT_PRESETS = [
    { id: 'yahoo_furima', name: 'Yahoo!フリマ (基本)', feeRatePercent: 5, shippingCost: 210, expenseCost: 55, isStore: true, storeId: 'yahoo_furima', storeColor: '#EF4444', csvFormatHint: 'yahoo_furima' },
    { id: 'mercari', name: 'メルカリ (ネコポス/ゆうパケット)', feeRatePercent: 10, shippingCost: 210, expenseCost: 55, isStore: true, storeId: 'mercari', storeColor: '#DC2626', csvFormatHint: '' },
    { id: 'rakuma', name: '楽天ラクマ (かんたんラクマパック)', feeRatePercent: 10, shippingCost: 180, expenseCost: 55, isStore: true, storeId: 'rakuma', storeColor: '#2563EB', csvFormatHint: '' },
    { id: 'yupaket_mini', name: 'ゆうパケットポストmini', feeRatePercent: 5, shippingCost: 160, expenseCost: 20, isStore: false, storeId: 'yahoo_furima', storeColor: '', csvFormatHint: '' }
];

function storeContext() {
    const html = readFileSync(htmlPath, 'utf8');
    const script = html.match(/<script>([\s\S]*?)<\/script>/)[1];
    // normalizePresetsForUi から parseListedStores の手前まで (stores 基盤一式)
    const start = script.indexOf('function normalizePresetsForUi');
    const end = script.indexOf('function parseListedStores');
    assert.ok(start >= 0 && end > start, 'stores 基盤の範囲が見つからない');
    const region = script.slice(start, end);
    const parseListed = extractJsBlock(script, 'function parseListedStores');
    const ctx = vm.createContext({
        pcSettings: { presets: DEFAULT_PRESETS, stores: undefined }
    });
    vm.runInContext(region + '\n' + parseListed
        + '\nglobalThis.__migrate = migrateStoresFromPresets;'
        + '\nglobalThis.__normalizeStores = normalizeStoresForUi;'
        + '\nglobalThis.__normalizeSettings = normalizeSettingsStores;'
        + '\nglobalThis.__syncChanges = syncStoresWithPresetChanges;'
        + '\nglobalThis.__derive = deriveLegacyPresetStoreFields;'
        + '\nglobalThis.__matchesByStatus = matchesStoreSetByStatus;'
        + '\nglobalThis.__matchesSales = matchesSalesTargetStores;'
        + '\nglobalThis.__summaryLabel = storeFilterSummaryLabel;'
        + '\nglobalThis.__resolveName = resolveStoreName;'
        + '\nglobalThis.__searchScopes = SEARCH_SCOPES;', ctx);
    return { html, script, ctx };
}

test('ステップ1: 単一script・stores 基盤の存在・検索対象型', () => {
    const { html, script, ctx } = storeContext();
    new vm.Script(script, { filename: 'DashboardHtml.store-separation.js' });
    assert.equal((html.match(/<script>/g) || []).length, 1, 'inline script が1つでない');
    assert.deepEqual([...ctx.__searchScopes], ['ALL', 'TITLE', 'DESCRIPTION']);
    assert.ok(html.includes('stores: Array.isArray(data.stores)'), 'fetchSettings が stores を読んでいない');
    assert.ok(html.includes('syncStoresWithPresetChanges('), '保存時の stores 同期がない');
});

test('ステップ1: マイグレーションで既定3ストア名が整理され独自ストアは保持される', () => {
    const { ctx } = storeContext();
    const presets = [...DEFAULT_PRESETS, {
        id: 'custom_shop', name: '自前ショップ (送料込み)', feeRatePercent: 0, shippingCost: 0,
        expenseCost: 0, isStore: true, storeId: 'custom_shop', storeColor: '#123456', csvFormatHint: 'custom'
    }];
    const stores = ctx.__migrate(presets);
    assert.deepEqual([...stores.map(s => s.id)], ['yahoo_furima', 'mercari', 'rakuma', 'custom_shop']);
    assert.equal(stores[0].name, 'Yahoo!フリマ');
    assert.equal(stores[1].name, 'メルカリ');
    assert.equal(stores[2].name, '楽天ラクマ');
    assert.equal(stores[3].name, '自前ショップ (送料込み)');
    assert.equal(stores[3].storeColor, '#123456');
});

test('ステップ1: stores 欠落設定はマイグレーション復元され legacy が導出される', () => {
    const { ctx } = storeContext();
    const normalized = ctx.__normalizeSettings({ presets: DEFAULT_PRESETS });
    assert.deepEqual([...normalized.stores.map(s => s.id)], ['yahoo_furima', 'mercari', 'rakuma']);
    assert.equal(normalized.stores[0].name, 'Yahoo!フリマ');
    const yahoo = normalized.presets.find(p => p.id === 'yahoo_furima');
    assert.equal(yahoo.isStore, true);
    assert.equal(yahoo.storeColor, '#EF4444');
    const yupaket = normalized.presets.find(p => p.id === 'yupaket_mini');
    assert.equal(yupaket.isStore, false);
    assert.equal(yupaket.storeId, 'yahoo_furima');
});

test('ステップ1: stores 0件保護と重複除去', () => {
    const { ctx } = storeContext();
    const fallback = ctx.__normalizeStores([], []);
    assert.deepEqual([...fallback.map(s => s.id)], ['yahoo_furima', 'mercari', 'rakuma']);
    const deduped = ctx.__normalizeStores([
        { id: '', name: '空' },
        { id: 'mercari', name: 'メルカリ' },
        { id: 'mercari', name: '重複' }
    ], []);
    assert.deepEqual([...deduped.map(s => s.id)], ['mercari']);
    // 空白のみ ID は除去され、空白のみ名称は ID へフォールバックする
    const whitespace = ctx.__normalizeStores([
        { id: ' ', name: '空白ID' },
        { id: ' mercari ', name: ' ' }
    ], []);
    assert.deepEqual([...whitespace.map(s => s.id)], ['mercari']);
    assert.equal(whitespace[0].name, 'mercari');
});

test('ステップ1: stores 存在時は削除済みストアを復活させない', () => {
    const { ctx } = storeContext();
    // stores が存在する場合は stores を正とし、isStore プリセットが残っていても
    // 削除済みストア (rakuma 等) を補完しない
    const stores = ctx.__normalizeStores(
        [{ id: 'mercari', name: 'メルカリ', storeColor: '#DC2626', csvFormatHint: '' }],
        DEFAULT_PRESETS
    );
    assert.deepEqual([...stores.map(s => s.id)], ['mercari']);
    // legacy 導出で rakuma プリセットは発送プリセットへ戻る
    const derived = ctx.__derive(DEFAULT_PRESETS, stores);
    const rakuma = derived.find(p => p.id === 'rakuma');
    assert.equal(rakuma.isStore, false);
    assert.equal(rakuma.storeId, '');
    assert.equal(rakuma.storeColor, '');
    // stores が空のときだけマイグレーション復元する
    const restored = ctx.__normalizeStores([], DEFAULT_PRESETS);
    assert.deepEqual([...restored.map(s => s.id)], ['yahoo_furima', 'mercari', 'rakuma']);
    // プリセット未変更の保存でも復活しない
    const allStores = ctx.__migrate(DEFAULT_PRESETS);
    const withoutRakuma = allStores.filter(s => s.id !== 'rakuma');
    assert.deepEqual(
        [...ctx.__syncChanges(DEFAULT_PRESETS, DEFAULT_PRESETS, withoutRakuma).map(s => s.id)],
        ['yahoo_furima', 'mercari']
    );
});

test('ステップ1: プリセット新規追加は stores へ反映され、isStore 切替・削除ではストアは消えない', () => {
    const { ctx } = storeContext();
    const stores = ctx.__migrate(DEFAULT_PRESETS);
    // ステップ2で Android と統一: プリセット側の操作でストアは消えない
    // (ストア削除はストア管理 UI からのみ)
    const toggledOff = DEFAULT_PRESETS.map(p => p.id === 'mercari'
        ? { ...p, isStore: false, storeId: '', storeColor: '' } : p);
    assert.deepEqual(
        [...ctx.__syncChanges(DEFAULT_PRESETS, toggledOff, stores).map(s => s.id)],
        ['yahoo_furima', 'mercari', 'rakuma']
    );
    const deleted = DEFAULT_PRESETS.filter(p => p.id !== 'rakuma');
    assert.deepEqual(
        [...ctx.__syncChanges(DEFAULT_PRESETS, deleted, stores).map(s => s.id)],
        ['yahoo_furima', 'mercari', 'rakuma']
    );
    const added = [...DEFAULT_PRESETS, {
        id: 'custom_1', name: '新規ストア', feeRatePercent: 5, shippingCost: 200,
        expenseCost: 50, isStore: true, storeId: 'custom_1', storeColor: '#000000', csvFormatHint: ''
    }];
    assert.ok(ctx.__syncChanges(DEFAULT_PRESETS, added, stores)
        .some(s => s.id === 'custom_1' && s.name === '新規ストア'));
});

test('ステップ1: 独自ストアのリネームは stores へ追随し既定ストア名は保護される', () => {
    const { ctx } = storeContext();
    const custom = {
        id: 'custom_shop', name: '自前ショップ', feeRatePercent: 0, shippingCost: 0,
        expenseCost: 0, isStore: true, storeId: 'custom_shop', storeColor: '#123456', csvFormatHint: ''
    };
    const previous = [...DEFAULT_PRESETS, custom];
    const stores = ctx.__migrate(previous);
    const renamed = previous.map(p => {
        if (p.id === 'custom_shop') return { ...p, name: '自前ショップ改' };
        if (p.id === 'yahoo_furima') return { ...p, name: 'Yahoo!フリマ (改名)' };
        return p;
    });
    const after = ctx.__syncChanges(previous, renamed, stores);
    assert.equal(after.find(s => s.id === 'custom_shop').name, '自前ショップ改');
    assert.equal(after.find(s => s.id === 'yahoo_furima').name, 'Yahoo!フリマ');
});

test('ステップ1: 状態連動ストア判定と売上ストア判定', () => {
    const { ctx } = storeContext();
    const listed = { status: 'LISTED', listedStores: 'yahoo_furima,mercari', soldStore: '' };
    const sold = { status: 'SOLD', listedStores: 'yahoo_furima,mercari', soldStore: 'mercari' };
    const unsetListed = { status: 'LISTED', listedStores: '', soldStore: '' };
    const unsetSold = { status: 'SHIPPING', listedStores: 'yahoo_furima', soldStore: '' };

    assert.equal(ctx.__matchesByStatus(listed, 'LISTED', new Set()), true);
    assert.equal(ctx.__matchesByStatus(listed, 'LISTED', new Set(['mercari'])), true);
    assert.equal(ctx.__matchesByStatus(listed, 'LISTED', new Set(['rakuma'])), false);
    // SOLD は soldStore 基準 (listedStores にあっても成約先で判定)
    assert.equal(ctx.__matchesByStatus(sold, 'SOLD', new Set(['mercari'])), true);
    assert.equal(ctx.__matchesByStatus(sold, 'SOLD', new Set(['yahoo_furima'])), false);
    // ALL はアイテムのステータスで基準切替
    assert.equal(ctx.__matchesByStatus(listed, 'ALL', new Set(['yahoo_furima'])), true);
    assert.equal(ctx.__matchesByStatus(sold, 'ALL', new Set(['yahoo_furima'])), false);
    // 未設定
    assert.equal(ctx.__matchesByStatus(unsetListed, 'LISTED', new Set(['__UNSET__'])), true);
    assert.equal(ctx.__matchesByStatus(unsetListed, 'LISTED', new Set(['mercari'])), false);
    assert.equal(ctx.__matchesByStatus(unsetSold, 'SHIPPING', new Set(['__UNSET__'])), true);

    assert.equal(ctx.__matchesSales(sold, new Set()), true);
    assert.equal(ctx.__matchesSales(sold, new Set(['rakuma', 'mercari'])), true);
    assert.equal(ctx.__matchesSales(sold, new Set(['rakuma'])), false);
    assert.equal(ctx.__matchesSales(unsetSold, new Set(['__UNSET__'])), true);
});

test('ステップ1: 要約ラベル生成', () => {
    const { ctx } = storeContext();
    assert.equal(ctx.__summaryLabel(new Set()), '全ストア');
    assert.equal(ctx.__summaryLabel(new Set(['mercari'])), 'メルカリ');
    assert.equal(ctx.__summaryLabel(new Set(['yahoo_furima', 'mercari'])), 'Yahoo!フリマ・メルカリ');
    assert.equal(
        ctx.__summaryLabel(new Set(['yahoo_furima', 'mercari', 'rakuma'])),
        'Yahoo!フリマ ほか2件'
    );
    assert.equal(ctx.__summaryLabel(new Set(['__UNSET__'])), '未設定');
});

// ===== ストア分離ステップ2 (Build 12): PC UI 純粋関数・要素契約 =====
function step2Context() {
    const { html, script, ctx } = storeContext();
    const parts = [
        'function isItemTrashed',
        'function isSoldFamilyStatus',
        'function statRangeBounds',
        'function parseExternalOrderIds',
        'function getAllExternalOrderIds',
        'function matchesStatSearch',
        'function selectSalesItems'
    ].map(marker => extractJsBlock(script, marker));
    vm.runInContext(parts.join('\n')
        + '\nglobalThis.__matchesSearch = matchesSearchScope;'
        + '\nglobalThis.__toggle = toggleSelectedStoreFilter;'
        + '\nglobalThis.__deletedIds = collectDeletedStoreIds;'
        + '\nglobalThis.__cleanPresets = cleanPresetsAfterStoreDeletion;'
        + '\nglobalThis.__selectSales = selectSalesItems;', ctx);
    return { html, script, ctx };
}

test('ステップ2: 検索範囲 ALL/TITLE/DESCRIPTION', () => {
    const { ctx } = step2Context();
    const item = { title: 'ブレスレット 青', description: '天然石の説明', externalOrderId: 'z999' };
    assert.equal(ctx.__matchesSearch(item, 'ブレスレット', 'ALL'), true);
    assert.equal(ctx.__matchesSearch(item, '天然石', 'ALL'), true);
    assert.equal(ctx.__matchesSearch(item, 'z999', 'ALL'), true);
    assert.equal(ctx.__matchesSearch(item, '天然石', 'TITLE'), false);
    assert.equal(ctx.__matchesSearch(item, 'z999', 'TITLE'), false);
    assert.equal(ctx.__matchesSearch(item, 'ブレスレット', 'TITLE'), true);
    assert.equal(ctx.__matchesSearch(item, 'ブレスレット', 'DESCRIPTION'), false);
    assert.equal(ctx.__matchesSearch(item, '天然石', 'DESCRIPTION'), true);
    assert.equal(ctx.__matchesSearch(item, '', 'TITLE'), true);
    // 未知の範囲は ALL 扱い
    assert.equal(ctx.__matchesSearch(item, 'z999', 'UNKNOWN'), true);
});

test('ステップ2: 複数ストア選択トグルと全解除で全ストア復帰', () => {
    const { ctx } = step2Context();
    let set = ctx.__toggle(new Set(), 'mercari');
    assert.deepEqual([...set], ['mercari']);
    set = ctx.__toggle(set, 'rakuma');
    assert.deepEqual([...set], ['mercari', 'rakuma']);
    set = ctx.__toggle(set, '__UNSET__');
    assert.ok(set.has('__UNSET__'));
    set = ctx.__toggle(set, 'mercari');
    set = ctx.__toggle(set, 'rakuma');
    set = ctx.__toggle(set, '__UNSET__');
    assert.equal(set.size, 0, '全解除で空集合 (全ストア) にならない');
    assert.equal(ctx.__toggle(new Set(['mercari']), 'ALL').size, 0);
});

test('ステップ2: 削除済みストアID収集 (登録済み除外・出現順・重複除去)', () => {
    const { ctx } = step2Context();
    const items = [
        { listedStores: 'mercari,old_shop', soldStore: '' },
        { listedStores: 'yahoo_furima', soldStore: 'gone_store' },
        { listedStores: 'old_shop', soldStore: 'old_shop' },
        { listedStores: '', soldStore: '' }
    ];
    assert.deepEqual(
        [...ctx.__deletedIds(items, ['yahoo_furima', 'mercari', 'rakuma'])],
        ['old_shop', 'gone_store']);
});

test('ステップ2: ストア削除でプリセット legacy が掃除され同期で復活しない', () => {
    const { ctx } = step2Context();
    const stores = ctx.__migrate(DEFAULT_PRESETS);
    const withoutMercari = stores.filter(s => s.id !== 'mercari');
    const cleaned = ctx.__cleanPresets(DEFAULT_PRESETS, 'mercari');
    const mercariPreset = cleaned.find(p => p.id === 'mercari');
    assert.equal(mercariPreset.isStore, false);
    assert.equal(mercariPreset.storeId, '');
    assert.equal(mercariPreset.storeColor, '');
    // 親ストアが削除対象の子プリセットも未設定へ戻る
    const cleanedYahoo = ctx.__cleanPresets(DEFAULT_PRESETS, 'yahoo_furima');
    const yupaket = cleanedYahoo.find(p => p.id === 'yupaket_mini');
    assert.equal(yupaket.storeId, '');
    assert.equal(yupaket.isStore, false);
    // 保存経路 (syncStoresWithPresetChanges) でも削除ストアが復活しない
    const synced = ctx.__syncChanges(DEFAULT_PRESETS, cleaned, withoutMercari);
    assert.deepEqual([...synced.map(s => s.id)], ['yahoo_furima', 'rakuma']);
    const normalized = ctx.__normalizeSettings({ presets: cleaned, stores: withoutMercari });
    assert.deepEqual([...normalized.stores.map(s => s.id)], ['yahoo_furima', 'rakuma']);
    assert.equal(normalized.presets.find(p => p.id === 'mercari').isStore, false);
});

test('ステップ2: プリセット削除・isStore解除でストアは消えない (Androidと統一)', () => {
    const { ctx } = storeContext();
    const stores = ctx.__migrate(DEFAULT_PRESETS);
    // ストアプリセット (mercari) 自体を削除してもストアは残る
    const withoutMercariPreset = DEFAULT_PRESETS.filter(p => p.id !== 'mercari');
    const afterDelete = ctx.__syncChanges(DEFAULT_PRESETS, withoutMercariPreset, stores);
    assert.deepEqual([...afterDelete.map(s => s.id)], ['yahoo_furima', 'mercari', 'rakuma']);
    // isStore を外してもストアは残る
    const unsetStore = DEFAULT_PRESETS.map(p =>
        p.id === 'rakuma' ? { ...p, isStore: false, storeId: '' } : p);
    const afterUnset = ctx.__syncChanges(DEFAULT_PRESETS, unsetStore, stores);
    assert.deepEqual([...afterUnset.map(s => s.id)], ['yahoo_furima', 'mercari', 'rakuma']);
    // 最後の1件のストアプリセットを削除してもストアは残る
    const onlyShipping = DEFAULT_PRESETS.filter(p => !p.isStore);
    const afterAll = ctx.__syncChanges(DEFAULT_PRESETS, onlyShipping, stores);
    assert.deepEqual([...afterAll.map(s => s.id)], ['yahoo_furima', 'mercari', 'rakuma']);
});

test('ステップ2: selectSalesItems の複数ストア合算と検索範囲', () => {
    const { ctx } = step2Context();
    const dec = new Date(2026, 11, 10).getTime();
    const items = [
        { id: 1, status: 'SOLD', soldAt: dec, soldStore: 'yahoo_furima', title: '青ブレス', description: '天然石' },
        { id: 2, status: 'SOLD', soldAt: dec, soldStore: 'mercari', title: '赤ブレス', description: 'ガラス' },
        { id: 3, status: 'SOLD', soldAt: dec, soldStore: 'rakuma', title: '緑ブレス', description: '天然石' },
        { id: 4, status: 'SOLD', soldAt: dec, soldStore: '', title: '無地', description: '天然石' }
    ];
    const ids = (opts) => JSON.parse(JSON.stringify(ctx.__selectSales(items, opts).items.map(i => i.id)));
    // 複数ストア OR 合算 / 空集合 = 全ストア / 未設定混在
    assert.deepEqual(ids({ stores: new Set(['yahoo_furima', 'rakuma']) }), [1, 3]);
    assert.deepEqual(ids({ stores: new Set() }), [1, 2, 3, 4]);
    assert.deepEqual(ids({ stores: ['mercari', '__UNSET__'] }), [2, 4]);
    // 旧単一 store 文字列互換
    assert.deepEqual(ids({ store: 'mercari' }), [2]);
    assert.deepEqual(ids({ store: 'ALL' }), [1, 2, 3, 4]);
    // 検索範囲が集計検索にも効く
    assert.deepEqual(ids({ query: '天然石', searchScope: 'DESCRIPTION' }), [1, 3, 4]);
    assert.deepEqual(ids({ query: '天然石', searchScope: 'TITLE' }), []);
    assert.deepEqual(ids({ query: 'ブレス', searchScope: 'TITLE' }), [1, 2, 3]);
});

test('ステップ2: ヘッダー/売上/設定ドロップダウンの要素契約', () => {
    const { html } = step2Context();
    for (const id of ['header-store-filter-btn', 'header-store-filter-panel', 'header-store-filter-label',
        'search-scope-select', 'stat-store-filter-btn', 'stat-store-filter-panel',
        'sales-detail-store-btn', 'sales-detail-store-panel',
        'settings-store-select', 'setting-store-edit-id', 'setting-store-name',
        'setting-store-color', 'setting-store-csv-hint', 'setting-store-delete-btn',
        'setting-store-last-note', 'settings-preset-select',
        'settings-title-tpl-select', 'settings-desc-tpl-select', 'settings-prompt-tpl-select']) {
        assert.ok(html.includes("id='" + id + "'"), '#' + id + ' がない');
    }
    assert.ok(html.includes('すべて（制限なし）'), 'すべて（制限なし）行がない');
    assert.ok(html.includes('v1.7 (Build 13)'), 'バージョン表記が Build 13 でない');
    assert.ok(html.includes('matchesStoreSetByStatus(item, currentFilter, headerStoreSet)'),
        '一覧フィルタが状態連動判定を使っていない');
    assert.ok(html.includes('cleanPresetsAfterStoreDeletion(pcSettings.presets || [], editId)'),
        'ストア削除時のプリセット掃除がない');
    assert.ok(html.includes('最後の1件のストアは削除できません'),
        '最後のストア削除不可の理由明示がない');
});

// ===== ストア分離ステップ2+3 レビュー修正 (High 1): プリセットフォーム再同期 =====
test('レビューHigh1: ストア削除→同IDプリセット再保存で削除ストアが復活しない', () => {
    const { html, script, ctx } = step2Context();
    // DOM 契約: ストア保存・削除の成功時にプリセットフォーム再充填を強制する
    for (const fn of ['async function saveStoreFromForm', 'async function deleteStoreFromForm']) {
        const block = extractJsBlock(script, fn);
        assert.ok(block.includes("settingsLastFilledPresetId = '';"),
            fn + ' がプリセットフォーム再同期 (settingsLastFilledPresetId リセット) をしていない');
    }
    // 純粋関数経路: 削除で掃除されたプリセットをそのまま再保存しても復活しない
    const stores = ctx.__migrate(DEFAULT_PRESETS);
    const withoutMercari = stores.filter(s => s.id !== 'mercari');
    const cleaned = ctx.__cleanPresets(DEFAULT_PRESETS, 'mercari');
    const resaved = cleaned.map(p => ({ ...p })); // 再充填後のフォーム保存相当 (isStore=false)
    const synced = ctx.__syncChanges(cleaned, resaved, withoutMercari);
    assert.deepEqual([...synced.map(s => s.id)], ['yahoo_furima', 'rakuma']);
    assert.ok(html.includes('parentSel.value === editId'),
        '削除ストアを指す親ストア選択のクリアがない');
});

test('レビューHigh1: ストア色変更→プリセット再保存で色が巻き戻らない', () => {
    const { script, ctx } = step2Context();
    // DOM 契約: savePresetFromForm は非表示の色欄 DOM 値を読まず既存値を保持する
    const block = extractJsBlock(script, 'async function savePresetFromForm');
    assert.ok(!block.includes('setting-preset-store-color'),
        'savePresetFromForm が非表示の色欄 DOM 値を読んでいる');
    assert.ok(block.includes('existing.storeColor'),
        'savePresetFromForm が既存プリセットのストア色を保持していない');
    // 純粋関数経路: ストア側で色変更後、legacy 導出済みプリセットを再保存しても新色が残る
    const stores = ctx.__migrate(DEFAULT_PRESETS)
        .map(s => s.id === 'yahoo_furima' ? { ...s, storeColor: '#00AA55' } : s);
    const derived = ctx.__derive(DEFAULT_PRESETS, stores);
    assert.equal(derived.find(p => p.id === 'yahoo_furima').storeColor, '#00AA55');
    const synced = ctx.__syncChanges(DEFAULT_PRESETS, derived, stores);
    assert.equal(synced.find(s => s.id === 'yahoo_furima').storeColor, '#00AA55',
        'プリセット再保存でストア色が旧色へ巻き戻った');
});

// ===== ストア分離ステップ2+3 Hydrogen再レビュー修正 ([中]): プリセット切替時のカード再描画 =====
test('再レビュー中: プリセットドロップダウン切替で選択カードも再描画される', () => {
    const { script } = step2Context();
    // DOM 契約: 切替ハンドラはフォーム充填だけでなく選択状態を更新して再描画する
    // (再描画しないとカードの「標準にする」「削除」が旧プリセットに作用する)
    const block = extractJsBlock(script, 'function onSettingsPresetSelectChange');
    assert.ok(block.includes('settingsPresetFormNew = false;'),
        'onSettingsPresetSelectChange が新規フォーム状態を解除していない');
    assert.ok(block.includes('settingsSelectedPresetId = presetId;'),
        'onSettingsPresetSelectChange が選択プリセットIDを更新していない');
    assert.ok(block.includes("settingsLastFilledPresetId = '';"),
        'onSettingsPresetSelectChange がフォーム再充填を強制していない');
    assert.ok(block.includes('renderSettingsModalLists();'),
        'onSettingsPresetSelectChange が設定リストを再描画していない');
    // ストア側ハンドラと同じパターンであること
    const storeBlock = extractJsBlock(script, 'function onSettingsStoreSelectChange');
    assert.ok(storeBlock.includes('settingsSelectedStoreId = storeId;')
        && storeBlock.includes('renderSettingsStoreSection();'),
        'ストア側切替ハンドラのパターンが想定と違う');
});
