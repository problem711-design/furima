// Phase 3 (Build 10): Yahoo!フリマ売上CSV突き合わせ (Step 3-2) の検証。
// dashboard.html の inline script から対象関数を抽出して VM 評価する
// (dashboard-ui-phase6-16.test.mjs と同じ流儀)。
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

function csvContext() {
    const html = readFileSync(htmlPath, 'utf8');
    const script = html.match(/<script>([\s\S]*?)<\/script>/)[1];
    const parts = [
        'function isItemTrashed',
        'function isSoldFamilyStatus',
        'function calcItemSalesFigures',
        'function formatYen',
        'function decodeCsvArrayBuffer',
        'function parseCsvText',
        'function parseCsvMoneyOrNull',
        'function isCsvDashCell',
        'function parseCsvDateTimeToMs',
        'function formatCsvReconcileDateTime',
        'function parseYahooFurimaCsvRows',
        'function normalizeCsvTitleForMatch',
        'function csvTitleCommonPrefixLength',
        'function isCsvReconcileCandidateItem',
        'function parseExternalOrderIds',
        'function serializeExternalOrderIds',
        'function getExternalOrderIdForStore',
        'function getAllExternalOrderIds',
        'function derivePrimaryExternalOrderId',
        'function stripCsvTitleSpaces',
        'function csvTitleCodePointLength',
        'function evaluateCsvTitleSync',
        'function isCsvNumericSyncedWithItem',
        'function isCsvRowSyncedWithItem',
        'function csvReconcileCandidateScore',
        'function matchCsvReconcileRows',
        'function validateCsvReconcileSelection',
        'function buildCsvReconcilePayload',
        'function buildCsvReconcilePreviewText'
    ].map(marker => extractJsBlock(script, marker));
    const ctx = vm.createContext({
        TextDecoder,
        pcSettings: { defaultFeeRatePercent: 5, defaultShippingCost: 210, defaultExpenseCost: 55 }
    });
    vm.runInContext(parts.join('\n')
        + '\nglobalThis.__decode = decodeCsvArrayBuffer;'
        + '\nglobalThis.__parseCsv = parseCsvText;'
        + '\nglobalThis.__parseRows = parseYahooFurimaCsvRows;'
        + '\nglobalThis.__parseDate = parseCsvDateTimeToMs;'
        + '\nglobalThis.__normalizeTitle = normalizeCsvTitleForMatch;'
        + '\nglobalThis.__match = matchCsvReconcileRows;'
        + '\nglobalThis.__validate = validateCsvReconcileSelection;'
        + '\nglobalThis.__payload = buildCsvReconcilePayload;'
        + '\nglobalThis.__evalTitle = evaluateCsvTitleSync;'
        + '\nglobalThis.__preview = buildCsvReconcilePreviewText;', ctx);
    return { html, script, ctx };
}

// 実Yahoo形式: 10列・末尾カンマ無しが基本形
const HEADER = '取扱内容,商品ID,取扱日,状態,売上,決済金額,落札システム利用料,販売手数料,送料,受取金額';
const SOLD_AT = new Date(2026, 11, 16, 7, 39).getTime();

function yahooCsv(lines) {
    return [HEADER, ...lines].join('\r\n') + '\r\n';
}

test('Phase 3: 入口UI・モーダル・単一script・バージョン表記の契約', () => {
    const { html, script } = csvContext();
    new vm.Script(script, { filename: 'DashboardHtml.csv-reconcile.js' });
    assert.equal((html.match(/<script>/g) || []).length, 1, 'inline script が1つでない');
    assert.ok(html.includes('売上CSV突き合わせ'), '入口ボタンがない');
    assert.ok(html.includes("id='csv-reconcile-file-input'"), 'ファイル入力がない');
    assert.ok(html.includes("accept='.csv,text/csv'"), 'accept 指定がない');
    for (const id of ['csv-reconcile-modal', 'csv-reconcile-summary', 'csv-reconcile-store-select',
        'csv-reconcile-rows', 'csv-reconcile-apply-btn']) {
        assert.ok(html.includes(`id='${id}'`), `#${id} がない`);
    }
    assert.ok(html.includes("'/api/items/batch-reconcile'"), 'batch-reconcile への fetch がない');
    assert.ok(!html.includes("id='csv-reconcile-align-title'"), '旧align-titleチェックボックスが残っている');
    assert.ok(html.includes("id='select-all-visible-btn'"), '表示中を全選択ボタンがない');
    assert.ok(html.includes('v1.7 (Build 13)'), 'バージョン表記が Build 13 でない');
    // CSV由来文字列は textContent 表示 (行描画に innerHTML 文字列埋め込みを使わない)
    const renderSrc = extractJsBlock(script, 'function renderCsvReconcileModal');
    assert.ok(renderSrc.includes('titleEl.textContent = csvRow.title'), 'CSVタイトルが textContent でない');
    assert.ok(renderSrc.includes('metaEl.textContent ='), 'CSVメタ情報が textContent でない');
    // 対象なし選択時はチェックを自動解除する
    assert.ok(renderSrc.includes('if (!select.value) { entry.checked = false; checkbox.checked = false; }'),
        '対象なしでチェック自動解除がない');
    // 初期ストアは csvFormatHint で判定し、ストア変更時は同期済みを再評価する
    const fileSelectSrc = extractJsBlock(script, 'async function handleCsvReconcileFileSelect');
    assert.ok(fileSelectSrc.includes("p.csvFormatHint === 'yahoo_furima'"), '初期ストアの csvFormatHint 判定がない');
    const storeChangeSrc = extractJsBlock(script, 'function onCsvReconcileStoreChange');
    assert.ok(storeChangeSrc.includes('matchCsvReconcileRows('),
        'ストア変更時の再マッチングがない');
});

test('Phase 3: 文字コード判定 (UTF-8 BOM / UTF-8 / Shift-JIS)', () => {
    const { ctx } = csvContext();
    const utf8 = new TextEncoder().encode('取扱内容,商品ID');
    assert.equal(ctx.__decode(utf8.buffer), '取扱内容,商品ID');
    const bom = new Uint8Array([0xEF, 0xBB, 0xBF, ...utf8]);
    assert.equal(ctx.__decode(bom.buffer), '取扱内容,商品ID');
    // CP932 の「あ」= 0x82 0xA0 は UTF-8 として不正なので Shift-JIS 判定になる
    const sjis = new Uint8Array([0x82, 0xA0]);
    assert.equal(ctx.__decode(sjis.buffer), 'あ');
});

test('Phase 3: RFC4180パーサ (クォート内改行・二重クォート・末尾カンマ・CRLF/LF)', () => {
    const { ctx } = csvContext();
    const rows = ctx.__parseCsv('a,"b\nc","d""e",\r\nf,g,h,i\n"j",k,,');
    assert.deepEqual(JSON.parse(JSON.stringify(rows)), [
        ['a', 'b\nc', 'd"e', ''],
        ['f', 'g', 'h', 'i'],
        ['j', 'k', '', '']
    ]);
    // 末尾改行で空行を作らない / 空入力は空
    assert.deepEqual(JSON.parse(JSON.stringify(ctx.__parseCsv('a,b\r\n'))), [['a', 'b']]);
    assert.deepEqual(JSON.parse(JSON.stringify(ctx.__parseCsv(''))), []);
});

test('Phase 3: Yahoo実形式の正規化 (10列・42文字・手数料ダッシュ=0・受取連絡待ち・末尾カンマ有無)', () => {
    const { ctx } = csvContext();
    const title42 = '天然石ブレスレット アメジスト 8mm パワーストーン 開運 お守り ハンドメイド品';
    assert.equal([...title42].length, 42, 'サンプルタイトルが42文字でない');
    const csv = yahooCsv([
        // 売上金・手数料ダッシュ=0円・決済1200-送料160=売上1040
        `${title42},z724736152,"2026年12月16日 07時39分",売上金,1040,1200,-,-,160,-`,
        // 売上金・手数料59円・末尾カンマ有り
        `水晶さざれ石 100g,z724736153,"2026年12月16日 08時00分",売上金,981,"1,200",-,59,160,-,`,
        // 受取連絡待ち: 決済/手数料/送料/受取が全てダッシュ、売上欄に価格
        `ローズクォーツ ブレスレット,z724736154,"2026年12月17日 11時09分",受取連絡待ち,1500,-,-,-,-,-`
    ]);
    const rows = ctx.__parseRows(csv);
    assert.equal(rows.length, 3);
    assert.equal(rows[0].title, title42);
    assert.equal(rows[0].externalOrderId, 'z724736152');
    assert.equal(rows[0].soldAtMs, SOLD_AT);
    assert.equal(rows[0].isSettled, true);
    assert.equal(rows[0].settlementAmount, 1200);
    assert.equal(rows[0].feeAmount, 0, '手数料ダッシュが0円でない');
    assert.equal(rows[0].shippingAmount, 160);
    assert.equal(rows[0].payoutCheckOk, true);
    assert.equal(rows[1].settlementAmount, 1200, 'カンマ付き金額が読めない');
    assert.equal(rows[1].feeAmount, 59);
    assert.equal(rows[1].payoutCheckOk, true);
    assert.equal(rows[2].isPendingReceipt, true);
    assert.equal(rows[2].settlementAmount, null, '受取連絡待ちの決済金額が null でない');
    assert.equal(rows[2].salesAmount, 1500);
    assert.equal(rows[2].priceHintAmount, 1500);
});

test('Phase 3: 日時形式・商品ID列なし・必須列不足', () => {
    const { ctx } = csvContext();
    assert.equal(ctx.__parseDate('2026年12月16日 07時39分'), SOLD_AT);
    assert.equal(ctx.__parseDate('2026/12/16 07:39'), SOLD_AT);
    assert.equal(ctx.__parseDate('2026-12-16'), new Date(2026, 11, 16).getTime());
    assert.equal(ctx.__parseDate('2026-12-16 07:39'), SOLD_AT);
    assert.equal(ctx.__parseDate('2026年13月40日 07時39分'), null);
    assert.equal(ctx.__parseDate(''), null);
    // 商品ID列が無い形式でもエラーで落とさず空文字扱い (注記8)
    const noIdCsv = '取扱内容,取扱日,状態,売上,決済金額,販売手数料,送料\n'
        + 'テスト商品,"2026年12月16日 07時39分",売上金,1040,1200,-,160\n';
    const rows = ctx.__parseRows(noIdCsv);
    assert.equal(rows.length, 1);
    assert.equal(rows[0].externalOrderId, '');
    assert.throws(() => ctx.__parseRows('a,b,c\n1,2,3\n'), /ヘッダー/);
    assert.throws(() => ctx.__parseRows('取扱内容,取扱日\nx,y\n'), /必要な列/);
});

test('Phase 3: タイトル正規化 (全角英数・空白・記号除去・小文字化)', () => {
    const { ctx } = csvContext();
    assert.equal(ctx.__normalizeTitle('ＡＢＣ １２３・テスト！'), 'abc123テスト');
    assert.equal(ctx.__normalizeTitle('天然石 ブレスレット（8mm）'), '天然石ブレスレット8mm');
});

test('Phase 3: Tier1 商品ID一致と同期済み判定・既定チェック', () => {
    const { ctx } = csvContext();
    const csv = yahooCsv([
        `同期済み商品タイトルです,z111111111,"2026年12月16日 07時39分",売上金,1040,1200,-,-,160,-`,
        `未同期の商品タイトルです,z222222222,"2026年12月16日 07時39分",売上金,981,1200,-,59,160,-`
    ]);
    const items = [
        {
            id: 1, title: '同期済み商品タイトルです', status: 'SOLD', price: 1200, soldPrice: 1200,
            actualFeeCost: 0, shippingCost: 160, useCustomSettings: true,
            soldStore: 'yahoo_furima', soldAt: SOLD_AT, externalOrderId: 'z111111111'
        },
        {
            id: 2, title: '全然違うタイトル', status: 'LISTED', price: 1200, soldPrice: 0,
            actualFeeCost: null, shippingCost: 210, soldAt: null, externalOrderId: 'z222222222'
        }
    ];
    const entries = ctx.__match(ctx.__parseRows(csv), items, { storeId: 'yahoo_furima' });
    assert.equal(entries[0].tier, 'TIER1');
    assert.equal(entries[0].itemId, 1);
    assert.equal(entries[0].synced, true);
    assert.equal(entries[0].badgeLabel, '同期済み');
    assert.equal(entries[0].checked, false, '同期済みが既定ONになっている');
    assert.equal(entries[1].tier, 'TIER1');
    assert.equal(entries[1].itemId, 2);
    assert.equal(entries[1].synced, false);
    assert.equal(entries[1].checked, true, '売上金のTier1が既定ONでない');
});

test('Phase 3: 同期済み判定は実効送料と販売ストアで見る', () => {
    const { ctx } = csvContext();
    // 送料210円の行: 非カスタム商品は保存値が何でも実効送料=既定210円で一致する
    const csv210 = yahooCsv([
        `実効送料で一致する商品です,z121212121,"2026年12月16日 07時39分",売上金,990,1200,-,-,210,-`
    ]);
    const base = {
        id: 5, title: '実効送料で一致する商品です', status: 'SOLD', price: 1200, soldPrice: 1200,
        actualFeeCost: 0, shippingCost: 999, useCustomSettings: false,
        soldStore: 'yahoo_furima', soldAt: SOLD_AT, externalOrderId: 'z121212121'
    };
    let entries = ctx.__match(ctx.__parseRows(csv210), [base], { storeId: 'yahoo_furima' });
    assert.equal(entries[0].synced, true, '実効送料一致なのに同期済みでない');
    assert.equal(entries[0].checked, false);

    // soldStore 未設定は同期済みにしない (既定ONで反映対象になる)
    entries = ctx.__match(ctx.__parseRows(csv210), [{ ...base, soldStore: '' }], { storeId: 'yahoo_furima' });
    assert.equal(entries[0].synced, false, 'soldStore未設定が同期済みになっている');
    assert.equal(entries[0].checked, true);

    // 別ストアが成約ストアなら同期済みにしない
    entries = ctx.__match(ctx.__parseRows(csv210), [{ ...base, soldStore: 'mercari' }], { storeId: 'yahoo_furima' });
    assert.equal(entries[0].synced, false, '別ストア成約が同期済みになっている');

    // 送料160円の行: 非カスタム商品の保存値160は実効送料210と食い違うので同期済みでない
    const csv160 = yahooCsv([
        `保存値だけ一致する商品です,z343434343,"2026年12月16日 07時39分",売上金,1040,1200,-,-,160,-`
    ]);
    const stale = {
        ...base, id: 6, title: '保存値だけ一致する商品です',
        shippingCost: 160, externalOrderId: 'z343434343'
    };
    entries = ctx.__match(ctx.__parseRows(csv160), [stale], { storeId: 'yahoo_furima' });
    assert.equal(entries[0].synced, false, '実効送料が違うのに同期済みになっている');
    assert.equal(entries[0].checked, true);

    // プレビューの送料表示も実効送料 (既定210円) を現在値として出す
    const text = ctx.__preview(entries[0], stale, {
        storeId: 'yahoo_furima', storeName: 'Yahoo!フリマ', alignTitle: false, defaultFeeRatePercent: 5
    });
    assert.match(text, /送料 ¥210 → ¥160/);
});

test('Phase 3: Tier2 タイトル前方包含＋決済金額一致 (42文字切り詰め・売却系/日付近接優先)', () => {
    const { ctx } = csvContext();
    const title42 = '天然石ブレスレット アメジスト 8mm パワーストーン 開運 お守り ハンドメイド品';
    const csv = yahooCsv([
        `${title42},z724736152,"2026年12月16日 07時39分",売上金,1040,1200,-,-,160,-`
    ]);
    const items = [
        // 同タイトル・同価格だが下書き (売却系を優先させる)
        { id: 10, title: title42 + ' 続きの説明文', status: 'DRAFT', price: 1200, soldPrice: 0, actualFeeCost: null, shippingCost: 210, soldAt: null, externalOrderId: '' },
        // アプリ側タイトルがCSV42文字を前方包含し、決済金額が price と一致
        { id: 11, title: title42 + ' 追加の長いタイトル部分', status: 'LISTED', price: 1200, soldPrice: 0, actualFeeCost: null, shippingCost: 210, soldAt: null, externalOrderId: '' },
        // タイトル一致だが価格不一致は Tier2 にならない
        { id: 12, title: title42 + ' 別価格', status: 'SOLD', price: 3000, soldPrice: 3000, actualFeeCost: 150, shippingCost: 210, soldAt: SOLD_AT, externalOrderId: '' }
    ];
    const entries = ctx.__match(ctx.__parseRows(csv), items);
    assert.equal(entries[0].tier, 'TIER2');
    assert.equal(entries[0].itemId, 11);
    assert.equal(entries[0].checked, true);
});

test('Phase 3: 重複タイトル＋異なる商品ID と usedItemIds 重複消費防止', () => {
    const { ctx } = csvContext();
    const title = '重複タイトルの天然石ブレスレット ハンドメイド';
    const csv = yahooCsv([
        `${title},z333333331,"2026年12月16日 07時39分",売上金,1040,1200,-,-,160,-`,
        `${title},z333333332,"2026年12月16日 08時39分",売上金,1040,1200,-,-,160,-`
    ]);
    const items = [
        { id: 20, title, status: 'SOLD', price: 1200, soldPrice: 1200, actualFeeCost: null, shippingCost: 210, soldAt: SOLD_AT, externalOrderId: 'z333333331' },
        { id: 21, title, status: 'LISTED', price: 1200, soldPrice: 0, actualFeeCost: null, shippingCost: 210, soldAt: null, externalOrderId: '' }
    ];
    const entries = ctx.__match(ctx.__parseRows(csv), items);
    assert.equal(entries[0].tier, 'TIER1');
    assert.equal(entries[0].itemId, 20);
    assert.equal(entries[1].tier, 'TIER2');
    assert.equal(entries[1].itemId, 21, '同じ商品が二重割り当てされている');

    // 候補が1件しか無い重複行: 2行目は同じ商品を再消費しない
    const single = ctx.__match(ctx.__parseRows(csv), [items[1]]);
    assert.equal(single[0].itemId, 21);
    assert.notEqual(single[1].itemId, 21);
    assert.equal(single[1].tier, 'NONE');
    assert.equal(single[1].selectedValue, '__CREATE__');
    assert.equal(single[1].checked, false, '未登録行が既定ONになっている');
});

test('Phase 3: Tier3 要確認候補・受取連絡待ち・未登録は既定OFF', () => {
    const { ctx } = csvContext();
    const csv = yahooCsv([
        // タイトル先頭12文字一致だが価格不一致 -> Tier3
        `天然石ブレスレット アメジスト 別価格の商品,z444444441,"2026年12月16日 07時39分",売上金,1900,2000,-,100,0,-`,
        // 受取連絡待ち: タイトル・価格が合っても既定OFF
        `ローズクォーツ ブレスレット 8mm,z444444442,"2026年12月17日 11時09分",受取連絡待ち,1500,-,-,-,-,-`,
        // 未登録
        `どこにも無い商品タイトルです,z444444443,"2026年12月16日 07時39分",売上金,500,600,-,30,70,-`
    ]);
    const items = [
        { id: 30, title: '天然石ブレスレット アメジスト 8mm', status: 'LISTED', price: 1200, soldPrice: 0, actualFeeCost: null, shippingCost: 210, soldAt: null, externalOrderId: '' },
        { id: 31, title: 'ローズクォーツ ブレスレット 8mm', status: 'LISTED', price: 1500, soldPrice: 0, actualFeeCost: null, shippingCost: 210, soldAt: null, externalOrderId: '' }
    ];
    const entries = ctx.__match(ctx.__parseRows(csv), items);
    assert.equal(entries[0].tier, 'TIER3');
    assert.equal(entries[0].itemId, 30);
    assert.equal(entries[0].checked, false, 'Tier3が既定ONになっている');
    assert.equal(entries[1].itemId, 31);
    assert.equal(entries[1].checked, false, '受取連絡待ちが既定ONになっている');
    assert.equal(entries[2].tier, 'NONE');
    assert.equal(entries[2].badgeLabel, 'アプリ内未登録');
    assert.equal(entries[2].checked, false);
});

test('Phase 3: ゴミ箱・MERGED子は候補除外、売上検算不一致は既定OFF', () => {
    const { ctx } = csvContext();
    const csv = yahooCsv([
        `ゴミ箱の商品タイトルです,z555555551,"2026年12月16日 07時39分",売上金,1040,1200,-,-,160,-`,
        `検算が合わない商品です,z555555552,"2026年12月16日 07時39分",売上金,9999,1200,-,59,160,-`
    ]);
    const items = [
        { id: 40, title: 'ゴミ箱の商品タイトルです', status: 'SOLD', price: 1200, soldPrice: 1200, actualFeeCost: 0, shippingCost: 160, soldAt: SOLD_AT, externalOrderId: 'z555555551', deletedAt: SOLD_AT },
        { id: 41, title: 'ゴミ箱の商品タイトルです', status: 'MERGED', price: 1200, soldPrice: 1200, actualFeeCost: 0, shippingCost: 160, soldAt: SOLD_AT, externalOrderId: 'z555555551', mergedParentId: 99 },
        { id: 42, title: '検算が合わない商品です', status: 'LISTED', price: 1200, soldPrice: 0, actualFeeCost: null, shippingCost: 210, soldAt: null, externalOrderId: '' }
    ];
    const rows = ctx.__parseRows(csv);
    assert.equal(rows[1].payoutCheckOk, false);
    const entries = ctx.__match(rows, items);
    assert.equal(entries[0].tier, 'NONE', 'ゴミ箱/MERGED子が候補になっている');
    assert.equal(entries[1].tier, 'TIER2');
    assert.equal(entries[1].checked, false, '検算不一致行が既定ONになっている');
});

test('Phase 3: ペイロード構築 (手数料0明示・受取連絡待ちは未確定項目を送らない・新規作成)', () => {
    const { ctx } = csvContext();
    const csv = yahooCsv([
        `手数料無料の商品タイトル,z666666661,"2026年12月16日 07時39分",売上金,1040,1200,-,-,160,-`,
        `受取連絡待ちの商品です,z666666662,"2026年12月17日 11時09分",受取連絡待ち,1500,-,-,-,-,-`,
        `未登録の新規作成商品です,z666666663,"2026年12月16日 07時39分",売上金,770,1000,-,50,180,-`,
        `未登録の確定前商品です,z666666664,"2026年12月17日 11時09分",受取連絡待ち,800,-,-,-,-,-`
    ]);
    const items = [
        { id: 50, title: '手数料無料の商品タイトル', status: 'LISTED', price: 1200, soldPrice: 0, actualFeeCost: null, shippingCost: 210, soldAt: null, externalOrderId: '' },
        { id: 51, title: '受取連絡待ちの商品です', status: 'LISTED', price: 1500, soldPrice: 0, actualFeeCost: 75, shippingCost: 210, soldAt: null, externalOrderId: '' }
    ];
    const entries = ctx.__match(ctx.__parseRows(csv), items);
    // 受取連絡待ち・未登録は手動でONにした場合を検証する
    entries.forEach(e => { e.checked = true; });
    const payload = JSON.parse(JSON.stringify(ctx.__payload(entries, {
        storeId: 'yahoo_furima', alignTitle: false, expenseCost: 55,
        itemById: new Map(items.map(i => [i.id, i]))
    })));
    assert.equal(payload.storeId, 'yahoo_furima');
    assert.equal(payload.updates.length, 2);
    assert.deepEqual(payload.updates[0], {
        itemId: 50, status: 'SOLD', soldAt: SOLD_AT, soldPrice: 1200,
        actualFeeCost: 0, shippingCost: 160,
        externalOrderIds: '{"yahoo_furima":"z666666661"}', externalOrderId: 'z666666661',
        soldStore: 'yahoo_furima'
    });
    // 確定前: soldPrice / actualFeeCost / shippingCost はキー自体を送らない (変更なし)
    assert.deepEqual(payload.updates[1], {
        itemId: 51, status: 'SOLD', soldAt: new Date(2026, 11, 17, 11, 9).getTime(),
        externalOrderIds: '{"yahoo_furima":"z666666662"}', externalOrderId: 'z666666662',
        soldStore: 'yahoo_furima'
    });
    assert.equal(payload.creates.length, 2);
    assert.deepEqual(payload.creates[0], {
        title: '未登録の新規作成商品です', status: 'SOLD', price: 1000, soldPrice: 1000,
        costPrice: 0, soldAt: SOLD_AT, actualFeeCost: 50, shippingCost: 180,
        expenseCost: 55, externalOrderIds: '{"yahoo_furima":"z666666663"}', externalOrderId: 'z666666663',
        soldStore: 'yahoo_furima', listedStores: 'yahoo_furima'
    });
    // 確定前の新規作成は売上欄の価格を使い、手数料・送料は送らない (既定値に委ねる)
    assert.equal(payload.creates[1].price, 800);
    assert.equal(payload.creates[1].soldPrice, 800);
    assert.ok(!('actualFeeCost' in payload.creates[1]));
    assert.ok(!('shippingCost' in payload.creates[1]));
});

test('Phase 3: タイトル正本同期と選択検証 (重複・既存IDの新規作成)', () => {
    const { ctx } = csvContext();
    const csv = yahooCsv([
        `CSV側のタイトル表記です,z777777771,"2026年12月16日 07時39分",売上金,1040,1200,-,-,160,-`
    ]);
    const items = [
        { id: 60, title: 'アプリ側の短いタイトル表記です（追加説明）', status: 'LISTED', price: 1200, soldPrice: 0, actualFeeCost: null, shippingCost: 210, soldAt: null, externalOrderId: '' }
    ];
    const entries = ctx.__match(ctx.__parseRows(csv), items, { storeId: 'yahoo_furima' });
    entries[0].checked = true;
    const itemById = new Map(items.map(i => [i.id, i]));
    // 登録タイトル42文字以下で不一致 → 自動でCSVタイトルに上書き
    const autoPayload = ctx.__payload(entries, { storeId: 'yahoo_furima', itemById });
    assert.equal(autoPayload.updates[0].title, 'CSV側のタイトル表記です');
    assert.equal(autoPayload.updates[0].externalOrderIds, '{"yahoo_furima":"z777777771"}');

    // 同じ商品を2行の対象にしたら検証エラー
    const dupEntries = [
        { checked: true, selectedValue: '60', csvRow: { externalOrderId: 'z1' } },
        { checked: true, selectedValue: '60', csvRow: { externalOrderId: 'z2' } }
    ];
    assert.match(ctx.__validate(dupEntries, items, 'yahoo_furima'), /同じ商品/);
    // 既存IDを新規作成しようとしたら検証エラー (対象ストア単位)
    const createDup = [{ checked: true, selectedValue: '__CREATE__', csvRow: { externalOrderId: 'z777777771' } }];
    const existing = [{ ...items[0], externalOrderIds: '{"yahoo_furima":"z777777771"}', externalOrderId: 'z777777771' }];
    assert.match(ctx.__validate(createDup, existing, 'yahoo_furima'), /既にアプリ内/);
    // 別ストアのIDとは衝突しない
    assert.equal(ctx.__validate(createDup, existing, 'mercari'), '');
    // 対象未選択でチェック済みもエラー、正常系は空文字
    assert.match(ctx.__validate([{ checked: true, selectedValue: '', csvRow: {} }], items, 'yahoo_furima'), /未選択/);
    assert.equal(ctx.__validate(entries, items, 'yahoo_furima'), '');
});

test('Build 13: タイトル42文字切り詰め判定・空白除去・同期済み判定・ストア別ID保持', () => {
    const { ctx } = csvContext();
    // 1. 半角/全角スペース差のみ → skip
    assert.equal(ctx.__evalTitle('天然石　ブレス レット', '天然石ブレスレット').action, 'skip');
    // 2. 生文字列が42文字 (空白を含むため空白除去後は42文字未満) かつ前方一致 → skip (破壊しない)
    const csv42WithSpaces = 'あいうえお かきくけこ　さしすせそ たちつてと なにぬねの はひふへほ まみむめもや';
    assert.equal(Array.from(csv42WithSpaces).length, 42);
    const fullItemTitle = csv42WithSpaces + ' 追加のテキストです';
    const truncEval = ctx.__evalTitle(csv42WithSpaces, fullItemTitle);
    assert.equal(truncEval.action, 'skip');
    assert.equal(truncEval.reason, 'truncated');
    // 3. 数値等が完全一致でも42文字以下でタイトル不一致なら synced=false・overwrite
    const shortDiffCsv = yahooCsv([
        `新CSVタイトル,z999999991,"2026年12月16日 07時39分",売上金,1040,1200,-,-,160,-`
    ]);
    const shortDiffItem = {
        id: 80, title: '旧アプリタイトル', status: 'SOLD', price: 1200, soldPrice: 1200,
        actualFeeCost: 0, shippingCost: 160, useCustomSettings: true, soldAt: SOLD_AT,
        soldStore: 'yahoo_furima', externalOrderIds: '{"yahoo_furima":"z999999991"}', externalOrderId: 'z999999991'
    };
    const shortEntries = ctx.__match(ctx.__parseRows(shortDiffCsv), [shortDiffItem], { storeId: 'yahoo_furima' });
    assert.equal(shortEntries[0].synced, false);
    assert.equal(shortEntries[0].checked, true);
    assert.equal(shortEntries[0].titleSync.action, 'overwrite');
    // 4. 42文字超で不一致 → warn・自動変更なし・初期OFF・手動ONで上書き可能
    const longItemTitle = 'あ'.repeat(45);
    const longItem = { ...shortDiffItem, id: 81, title: longItemTitle, externalOrderIds: '{"mercari":"m-1","yahoo_furima":"z999999991"}' };
    const longEntries = ctx.__match(ctx.__parseRows(shortDiffCsv), [longItem], { storeId: 'yahoo_furima' });
    assert.equal(longEntries[0].synced, false);
    assert.equal(longEntries[0].checked, false);
    assert.equal(longEntries[0].titleSync.action, 'warn');
    assert.equal(longEntries[0].overwriteTitle, false);
    const itemById = new Map([[81, longItem]]);
    longEntries[0].checked = true;
    const noTitleUpdate = ctx.__payload(longEntries, { storeId: 'yahoo_furima', itemById });
    assert.ok(!('title' in noTitleUpdate.updates[0]));
    // 他ストア(mercari)のIDが消えないこと
    assert.equal(noTitleUpdate.updates[0].externalOrderIds, '{"mercari":"m-1","yahoo_furima":"z999999991"}');
    longEntries[0].overwriteTitle = true;
    const withTitleUpdate = ctx.__payload(longEntries, { storeId: 'yahoo_furima', itemById });
    assert.equal(withTitleUpdate.updates[0].title, '新CSVタイトル');
    // 5. 他ストアのIDとは Tier1 一致しない
    const otherStoreEntries = ctx.__match(ctx.__parseRows(shortDiffCsv), [longItem], { storeId: 'mercari' });
    assert.equal(otherStoreEntries[0].tier === 'TIER1', false);
});

test('Phase 3: 変更プレビュー文言', () => {
    const { ctx } = csvContext();
    const csv = yahooCsv([
        `プレビュー対象の商品です,z888888881,"2026年12月16日 07時39分",売上金,1040,1200,-,-,160,-`
    ]);
    const item = {
        id: 70, title: 'プレビュー対象の商品です', status: 'LISTED', price: 1200, soldPrice: 0,
        actualFeeCost: null, shippingCost: 210, soldAt: null, externalOrderId: '', soldStore: ''
    };
    const entries = ctx.__match(ctx.__parseRows(csv), [item]);
    const text = ctx.__preview(entries[0], item, {
        storeId: 'yahoo_furima', storeName: 'Yahoo!フリマ', alignTitle: false, defaultFeeRatePercent: 5
    });
    assert.match(text, /ステータス LISTED → SOLD/);
    assert.match(text, /売却額 未設定 → ¥1,200/);
    assert.match(text, /手数料 料率5% → ¥0/);
    assert.match(text, /送料 ¥210 → ¥160/);
    assert.match(text, /商品ID\(Yahoo!フリマ\) 未設定 → z888888881/);
});
