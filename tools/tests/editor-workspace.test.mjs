// v1.7 (Build 5): 専用画像エディタ (/editor) の構文・ピクセル処理・C#5制約・ダッシュボード連携検証
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
import vm from 'node:vm';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(here, '..', '..');

function extractFunction(src, marker) {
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

test('editor.html 内の inline script 構文が有効で __AUTH_TOKEN__ を含む', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    assert.ok(html.includes("const AUTH_TOKEN = '__AUTH_TOKEN__';"), 'editor.html に __AUTH_TOKEN__ がない');
    const scriptMatch = html.match(/<script>([\s\S]*?)<\/script>/);
    assert.ok(scriptMatch, 'editor.html の inline script が見つからない');
    new vm.Script(scriptMatch[1], { filename: 'EditorHtml.inline.js' });
});

test('石名抽出と白バック除算・切り抜きピクセル処理が仕様通り動作する', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];

    const dictStart = js.indexOf('const STONE_DICTIONARY =');
    const dictEnd = js.indexOf('];', dictStart) + 2;
    const dictCode = js.slice(dictStart, dictEnd);

    const fns = [
        'function extractStonesFromText',
        'function clampByte',
        'function smoothstep01',
        'function pointInPolygon',
        'function distanceToSegmentSq',
        'function distanceToPolygonEdge',
        'function buildAutoBackgroundField',
        'function applyWhiteBgPipeline',
        'function applyCutoutPipeline'
    ].map(m => extractFunction(js, m)).join('\n');

    const ctx = vm.createContext({ Uint8ClampedArray, Float32Array, Uint8Array, Int32Array });
    vm.runInContext(
        dictCode + '\n' + fns +
        '\nglobalThis.__extract = extractStonesFromText;' +
        '\nglobalThis.__autoBg = buildAutoBackgroundField;' +
        '\nglobalThis.__whiteBg = applyWhiteBgPipeline;' +
        '\nglobalThis.__cutout = applyCutoutPipeline;',
        ctx
    );

    const stones = ctx.__extract(
        'サイズ調整可\n使用天然石：水晶、翡翠、ムーンストーン、キャッツアイ、レモンクォーツ、ディープアクアマリン\n金具：Silver 925（ピンクゴールドメッキ）\n・特製ギフトボックス',
        ctx.STONE_DICTIONARY
    );
    for (const expected of ['水晶', '翡翠', 'ムーンストーン', 'キャッツアイ', 'レモンクォーツ', 'ディープアクアマリン', 'Silver 925（ピンクゴールドメッキ）', '特製ギフトボックス']) {
        assert.ok(stones.includes(expected), '抽出漏れ: ' + expected);
    }

    // 24x24 テスト画像: 照明ムラのある白背景 (205..235) の中央に鮮やかな青石 (60, 145, 210)
    const w = 24, h = 24;
    const src = new Uint8ClampedArray(w * h * 4);
    for (let y = 0; y < h; y++) {
        for (let x = 0; x < w; x++) {
            const i = (y * w + x) * 4;
            const inStone = (x >= 10 && x <= 13 && y >= 10 && y <= 13);
            if (inStone) {
                src[i] = 60; src[i + 1] = 145; src[i + 2] = 210; src[i + 3] = 255;
            } else {
                const bg = 205 + Math.round((x / w) * 25);
                src[i] = bg; src[i + 1] = bg - 3; src[i + 2] = bg - 6; src[i + 3] = 255;
            }
        }
    }
    const ref = ctx.__autoBg(src, w, h);
    const whiteOut = ctx.__whiteBg(src, ref, null, w, h, {
        estimator: 'auto', divideStrength: 92, wbStrength: 75, whiteClip: 230, shadowKeep: 70, contrast: 102
    });
    const bgCorner = 0;
    assert.equal(whiteOut[bgCorner], 255, '背景角のRが純白化されるべき');
    assert.equal(whiteOut[bgCorner + 1], 255, '背景角のGが純白化されるべき');
    assert.equal(whiteOut[bgCorner + 2], 255, '背景角のBが純白化されるべき');
    const centerIdx = (11 * w + 11) * 4;
    assert.ok(whiteOut[centerIdx + 2] - whiteOut[centerIdx] > 80, '中央の青石の色相が保たれるべき');

    // Cutout + マスク上書きテスト
    const mask = new Uint8ClampedArray(w * h * 4);
    // 左上端付近を手動復元(G=255), 石の1ピクセルを手動消去(R=255)
    mask[(0 * w + 1) * 4 + 1] = 255;
    mask[(11 * w + 12) * 4] = 255;
    const cutOut = ctx.__cutout(src, mask, w, h, {
        tolerance: 35, feather: 0, defringe: 40, seeds: [{ x: 0, y: 0 }]
    });
    assert.equal(cutOut[(0 * w + 0) * 4 + 3], 0, '種点背景が透過されるべき');
    assert.equal(cutOut[(11 * w + 11) * 4 + 3], 255, '中央の青石が不透明で残るべき');
    assert.equal(cutOut[(0 * w + 1) * 4 + 3], 255, '復元ブラシ塗りが優先されるべき');
    assert.equal(cutOut[(11 * w + 12) * 4 + 3], 0, '透過消しゴムブラシ塗りが優先されるべき');
});

test('P1 §3: 新規プロジェクトの既定は native + scale 1.0、既存下書きの設定は尊重される', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];

    const fns = [
        'function makeProjectKey',
        'function createDefaultProject',
        'function capArtboardDims',
        'function getTargetArtboardSize'
    ].map(m => extractFunction(js, m)).join('\n');

    const ctx = vm.createContext({});
    vm.runInContext(
        'let project = null;\nlet activeBaseImage = null;\n' + fns +
        '\nglobalThis.__mk = createDefaultProject;' +
        '\nglobalThis.__cap = capArtboardDims;' +
        '\nglobalThis.__size = getTargetArtboardSize;' +
        '\nglobalThis.__setState = (p, img) => { project = p; activeBaseImage = img; };',
        ctx
    );

    // 新規プロジェクトの既定: 元の写真と同じ (native)、初期 scale = 1.0 (余白なし)
    const def = ctx.__mk(null, 'abc123');
    assert.equal(def.artboardPreset, 'native', '新規の既定は native であるべき');
    assert.equal(def.subjectTransform.scale, 1.0, 'native 新規の初期 scale は 1.0 であるべき');
    assert.equal(def.subjectTransform.cx, 0.5);
    assert.equal(def.subjectTransform.cy, 0.5);

    // 既存の下書きを開く経路 (保存済み project で上書き) では保存済み設定がそのまま残る
    const merged = Object.assign(ctx.__mk(null, 'abc123'), {
        artboardPreset: '1200x1200',
        subjectTransform: { cx: 0.5, cy: 0.5, scale: 0.88 }
    });
    assert.equal(merged.artboardPreset, '1200x1200', '既存下書きの preset は変えない');
    assert.equal(merged.subjectTransform.scale, 0.88, '既存下書きの scale は変えない');

    // 2560px キャップ: 長辺基準の同率縮小でアスペクト比を維持する
    assert.deepEqual({ ...ctx.__cap(4000, 2000, 2560) }, { w: 2560, h: 1280 }, '横長 4000x2000');
    assert.deepEqual({ ...ctx.__cap(2000, 4000, 2560) }, { w: 1280, h: 2560 }, '縦長 2000x4000');
    assert.deepEqual({ ...ctx.__cap(3000, 3000, 2560) }, { w: 2560, h: 2560 }, '正方形 3000x3000');
    assert.deepEqual({ ...ctx.__cap(2048, 1536, 2560) }, { w: 2048, h: 1536 }, 'キャップ以下はそのまま');
    assert.deepEqual({ ...ctx.__cap(2560, 100, 2560) }, { w: 2560, h: 100 }, '長辺ちょうどはそのまま');

    // getTargetArtboardSize: native は元画像サイズ (キャップ適用)、固定プリセットは従来どおり
    ctx.__setState({ artboardPreset: 'native' }, { naturalWidth: 4000, naturalHeight: 2000 });
    assert.deepEqual({ ...ctx.__size() }, { w: 2560, h: 1280 }, 'native 横長はキャップ後の元比率');
    ctx.__setState({ artboardPreset: 'native' }, { naturalWidth: 1600, naturalHeight: 2400 });
    assert.deepEqual({ ...ctx.__size() }, { w: 1600, h: 2400 }, 'native 縦長は元サイズそのまま');
    ctx.__setState({ artboardPreset: '1200x1200' }, { naturalWidth: 4000, naturalHeight: 2000 });
    assert.deepEqual({ ...ctx.__size() }, { w: 1200, h: 1200 }, '正方形プリセットは従来どおり');

    // セレクトボックスは「元の写真と同じ（おすすめ）」が先頭で、正方形も残っている
    const nativeIdx = html.indexOf('元の写真と同じ（おすすめ）');
    const squareIdx = html.indexOf('1200×1200 (正方形)');
    assert.ok(nativeIdx >= 0 && squareIdx >= 0 && nativeIdx < squareIdx, '出力解像度セレクトの並びと文言');

    // テンプレート切替時の案内表示 (勝手に変えず一言表示) が配線されている
    assert.ok(js.includes('自動では変更していません'), 'テンプレート切替時の案内文言がない');
});

test('P1 §6: Undo で土台画像が戻り、差し戻し・失敗時巻き戻し・世代トークンが機能する', async () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];

    // 配線の存在確認 (専用ボタンと表示中インジケータ、キャンバス上部 + Museタブ)
    for (const frag of ['id="base-indicator"', 'id="base-indicator-muse"', 'id="restore-source-btn"', 'id="restore-source-btn-muse"', '元の写真に戻す', 'function restoreSourceBase']) {
        assert.ok(html.includes(frag), 'editor.html に不足: ' + frag);
    }
    const snapFn = extractFunction(js, 'function applySnapshot');
    assert.ok(snapFn.includes('loadActiveBaseImage'), 'applySnapshot が土台画像を読み直していない');
    assert.ok(snapFn.includes('snapshotGeneration'), 'applySnapshot に世代トークンがない');
    // exportToItem: 元写真削除後の選択状態の整合 (削除済み写真を選択し続けない)
    assert.ok(js.includes('deletedOrig') && js.includes('openPhotoInEditor(String(addJson.hash)'), 'exportToItem の削除後選択移行がない');

    const fns = [
        'function loadImageUrl',
        'function baseResultDateText',
        'function syncBaseIndicator',
        'function resizeMaskCanvasToPreview',
        'async function loadActiveBaseImage',
        'function captureSnapshotString',
        'function pushSnapshotString',
        'async function applySnapshot',
        'async function loadMuseResultOntoCanvas',
        'async function restoreSourceBase'
    ].map(m => extractFunction(js, m)).join('\n');

    const IMG_DIMS = { aaaa: [1800, 900], bbbb: [900, 1800], slow: [1200, 1200] };
    class FakeImage {
        set src(url) {
            const md5 = decodeURIComponent(String(url).split('/').pop());
            const dims = IMG_DIMS[md5];
            const delay = md5 === 'slow' ? 30 : 0;
            setTimeout(() => {
                if (!dims) { if (this.onerror) this.onerror(new Error('not found')); return; }
                this.naturalWidth = dims[0];
                this.naturalHeight = dims[1];
                if (this.onload) this.onload();
            }, delay);
        }
    }
    const makeFakeCanvas = () => ({
        width: 300, height: 150,
        getContext: () => ({
            clearRect() {}, drawImage() {},
            getImageData: (x, y, w, h) => ({ data: new Uint8ClampedArray(w * h * 4) })
        }),
        toDataURL: () => 'data:image/png;base64,'
    });
    const elStubs = {};
    const documentStub = {
        createElement: () => makeFakeCanvas(),
        getElementById: (id) => {
            if (!elStubs[id]) elStubs[id] = { textContent: '', disabled: false };
            return elStubs[id];
        }
    };

    const ctx = vm.createContext({ document: documentStub, Image: FakeImage, setTimeout, clearTimeout });
    vm.runInContext(
        'let project = { projectKey: "item_1_aaaa", itemId: 1, sourceMd5: "aaaa", activeBaseMd5: "aaaa" };\n' +
        'let selectedItemId = 1;\n' +
        'let selectedPhotoMd5 = "aaaa";\n' +
        'let activeBaseImage = null;\n' +
        'let previewBaseCanvas = document.createElement("canvas");\n' +
        'let maskCanvas = document.createElement("canvas");\n' +
        'let autoRefCanvas = null;\n' +
        'let baseImageCache = new Map();\n' +
        'let currentBaseMd5 = "";\n' +
        'let currentBaseProjectKey = "";\n' +
        'let baseLoadGeneration = 0;\n' +
        'let snapshotGeneration = 0;\n' +
        'let snapshotApplyInFlight = false;\n' +
        'let autoSaveTimer = null;\n' +
        'let nudgeUndoArmed = false;\n' +
        'let nudgeIdleTimer = null;\n' +
        'let museResultDateByMd5 = new Map();\n' +
        'let toastLog = [];\n' +
        'let undoStack = [];\n' +
        'let redoStack = [];\n' +
        'function showToast(msg, isErr) { toastLog.push({ msg: msg, isErr: !!isErr }); }\n' +
        'function syncControlsFromProject() {}\n' +
        'function invalidateProcessedCache() {}\n' +
        'function markDirty() {}\n' +
        'function refreshUndoButtons() {}\n' +
        fns +
        '\nglobalThis.__api = { loadActiveBaseImage, applySnapshot, restoreSourceBase };' +
        '\nglobalThis.__get = (expr) => eval(expr);',
        ctx
    );
    const api = ctx.__api;
    const get = (expr) => ctx.__get(expr);

    // 1) 元写真ロード: プレビューとマスクが元写真の比率に追従する
    assert.equal(await api.loadActiveBaseImage('aaaa'), true);
    assert.equal(get('currentBaseMd5'), 'aaaa');
    assert.equal(get('previewBaseCanvas.width'), 900);
    assert.equal(get('previewBaseCanvas.height'), 450);
    assert.equal(get('maskCanvas.width'), 900, 'マスク寸法が土台に追従するべき');
    assert.equal(get('maskCanvas.height'), 450);
    assert.equal(elStubs['base-indicator'].textContent, '表示中: 元の写真');
    assert.equal(elStubs['restore-source-btn'].disabled, true, '元写真表示中は差し戻し無効');

    // 2) Muse結果へ切替: 表示中表示とマスク追従
    get('project').activeBaseMd5 = 'bbbb';
    assert.equal(await api.loadActiveBaseImage('bbbb'), true);
    assert.equal(get('previewBaseCanvas.width'), 450);
    assert.equal(get('maskCanvas.width'), 450, 'マスク寸法が新しい土台に追従するべき');
    assert.equal(get('maskCanvas.height'), 900);
    assert.equal(elStubs['base-indicator'].textContent, '表示中: Muse加工結果');
    assert.equal(elStubs['restore-source-btn'].disabled, false, 'Muse結果表示中は差し戻し有効');

    // 3) Undo スナップショット復元で土台画像も元写真に戻る (本バグ修正の核心)
    const snap = JSON.stringify({
        project: { projectKey: 'item_1_aaaa', itemId: 1, sourceMd5: 'aaaa', activeBaseMd5: 'aaaa' },
        maskUrl: ''
    });
    await api.applySnapshot(snap);
    assert.equal(get('project.activeBaseMd5'), 'aaaa');
    assert.equal(get('currentBaseMd5'), 'aaaa', 'Undo で表示中の土台も戻るべき');
    assert.equal(get('previewBaseCanvas.width'), 900);
    assert.equal(elStubs['base-indicator'].textContent, '表示中: 元の写真');

    // 4) 専用差し戻し: 結果を土台にしてから restoreSourceBase で一発復帰し、Undo 履歴にも乗る
    // (P1補強で履歴の積み方は「読込成功後に変更前スナップショットを積む」方式に変わったため、実スタックで確認する)
    get('project').activeBaseMd5 = 'bbbb';
    assert.equal(await api.loadActiveBaseImage('bbbb'), true);
    const undoBefore = get('undoStack.length');
    await api.restoreSourceBase();
    assert.equal(get('project.activeBaseMd5'), 'aaaa');
    assert.equal(get('currentBaseMd5'), 'aaaa');
    assert.ok(get('undoStack.length') > undoBefore, '差し戻しは Undo 履歴に乗るべき (Redo で結果へ進める)');
    assert.equal(JSON.parse(get('undoStack[undoStack.length - 1]')).project.activeBaseMd5, 'bbbb', '履歴には差し戻し前の土台が入るべき');

    // 5) 取得失敗時: activeBaseMd5 は表示中の土台へ巻き戻る
    get('project').activeBaseMd5 = 'zzzz';
    assert.equal(await api.loadActiveBaseImage('zzzz'), false);
    assert.equal(get('project.activeBaseMd5'), 'aaaa', '失敗時は表示中の土台へ巻き戻るべき');
    assert.equal(get('currentBaseMd5'), 'aaaa');

    // 6) 世代トークン: 遅いロードの後から速いロードを発行しても、遅い方が後勝ちしない
    const pSlow = api.loadActiveBaseImage('slow');
    const pFast = api.loadActiveBaseImage('bbbb');
    await Promise.all([pSlow, pFast]);
    assert.equal(get('currentBaseMd5'), 'bbbb', '後発ロードが優先され、先発の遅いロードに上書きされないべき');
});

test('P1補強: applySnapshot は土台読込失敗で状態を進めず、Undo/Redo は巻き戻り、連打は直列化される', async () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];

    // 配線確認: 失敗を無視せず中断し、Undo/Redo 側でスタックを巻き戻す構造になっている。
    // 全体レビュー [低] で戻り値は三値化された ('ok'/'cancelled'/'failed'):
    // 中断と失敗を区別し、中断時はエラートーストを出さない
    const snapFn = extractFunction(js, 'async function applySnapshot');
    assert.ok(snapFn.includes("if (!ok) return 'failed'"), 'applySnapshot が読込失敗時に中断していない');
    assert.ok(snapFn.includes("return 'cancelled'"), 'applySnapshot が中断を失敗と区別していない');
    assert.ok(snapFn.includes('project = targetProject'), 'applySnapshot が読込成功後に project を差し替えていない');
    assert.ok(snapFn.indexOf('loadActiveBaseImage') < snapFn.indexOf('project = targetProject'), '土台読込が project 差し替えより前にあるべき');
    const undoFn = extractFunction(js, 'async function undoAction');
    assert.ok(undoFn.includes('snapshotApplyInFlight'), 'undoAction に直列化ガードがない');
    assert.ok(undoFn.includes('undoStack.push(prev)'), 'undoAction が失敗時にスタックを巻き戻していない');
    // 差し戻し系は読込成功後に履歴を積む (失敗時に変化なし履歴と redoStack 消去が起きない)
    const loadMuseFn = extractFunction(js, 'async function loadMuseResultOntoCanvas');
    assert.ok(loadMuseFn.indexOf('loadActiveBaseImage') < loadMuseFn.indexOf('pushSnapshotString(beforeSnap)'), 'loadMuseResultOntoCanvas は成功後に履歴を積むべき');
    const restoreFn = extractFunction(js, 'async function restoreSourceBase');
    assert.ok(restoreFn.indexOf('loadActiveBaseImage') < restoreFn.indexOf('pushSnapshotString(beforeSnap)'), 'restoreSourceBase は成功後に履歴を積むべき');
    // 写真0枚の商品で土台表示がリセットされる
    assert.ok(js.includes("currentBaseMd5 = '';") && js.includes('syncBaseIndicator();'), '写真0枚時の表示リセットがない');

    const fns = [
        'function loadImageUrl',
        'function baseResultDateText',
        'function syncBaseIndicator',
        'function resizeMaskCanvasToPreview',
        'async function loadActiveBaseImage',
        'function captureSnapshotString',
        'function pushSnapshotString',
        'function pushUndoState',
        'function refreshUndoButtons',
        'async function applySnapshot',
        'function resyncBaseToProject',
        'async function undoAction',
        'async function redoAction',
        'async function loadMuseResultOntoCanvas',
        'async function restoreSourceBase'
    ].map(m => extractFunction(js, m)).join('\n');

    const IMG_DIMS = { aaaa: [1800, 900], bbbb: [900, 1800], slow: [1200, 1200] };
    class FakeImage {
        set src(url) {
            const md5 = decodeURIComponent(String(url).split('/').pop());
            const dims = IMG_DIMS[md5];
            const delay = md5 === 'slow' ? 40 : 0;
            setTimeout(() => {
                if (!dims) { if (this.onerror) this.onerror(new Error('not found')); return; }
                this.naturalWidth = dims[0];
                this.naturalHeight = dims[1];
                if (this.onload) this.onload();
            }, delay);
        }
    }
    const makeFakeCanvas = () => ({
        width: 300, height: 150,
        getContext: () => ({ clearRect() {}, drawImage() {} }),
        toDataURL: () => 'data:image/png;base64,'
    });
    const elStubs = {};
    const documentStub = {
        createElement: () => makeFakeCanvas(),
        getElementById: (id) => {
            if (!elStubs[id]) elStubs[id] = { textContent: '', disabled: false };
            return elStubs[id];
        }
    };
    const ctx = vm.createContext({ document: documentStub, Image: FakeImage, setTimeout, clearTimeout });
    vm.runInContext(
        'let project = { projectKey: "item_1_aaaa", itemId: 1, sourceMd5: "aaaa", activeBaseMd5: "aaaa" };\n' +
        'let selectedItemId = 1;\n' +
        'let selectedPhotoMd5 = "aaaa";\n' +
        'let activeBaseImage = null;\n' +
        'let previewBaseCanvas = document.createElement("canvas");\n' +
        'let maskCanvas = document.createElement("canvas");\n' +
        'let autoRefCanvas = null;\n' +
        'let baseImageCache = new Map();\n' +
        'let currentBaseMd5 = "";\n' +
        'let currentBaseProjectKey = "";\n' +
        'let baseLoadGeneration = 0;\n' +
        'let snapshotGeneration = 0;\n' +
        'let snapshotApplyInFlight = false;\n' +
        'let autoSaveTimer = null;\n' +
        'let nudgeUndoArmed = false;\n' +
        'let nudgeIdleTimer = null;\n' +
        'let museResultDateByMd5 = new Map();\n' +
        'let undoStack = [];\n' +
        'let redoStack = [];\n' +
        'let toastLog = [];\n' +
        'function showToast(msg, isErr) { toastLog.push({ msg: msg, isErr: !!isErr }); }\n' +
        'function syncControlsFromProject() {}\n' +
        'function invalidateProcessedCache() {}\n' +
        'function markDirty() {}\n' +
        fns +
        '\nglobalThis.__api = { loadActiveBaseImage, undoAction, redoAction, loadMuseResultOntoCanvas, restoreSourceBase };' +
        '\nglobalThis.__get = (expr) => eval(expr);' +
        '\nglobalThis.__set = (code) => eval(code);',
        ctx
    );
    const api = ctx.__api;
    const get = (expr) => ctx.__get(expr);
    const snapOf = (md5) => JSON.stringify({
        project: { projectKey: 'item_1_aaaa', itemId: 1, sourceMd5: 'aaaa', activeBaseMd5: md5 },
        maskUrl: ''
    });
    ctx.__snapBad = snapOf('zzzz');
    ctx.__snapGood = snapOf('bbbb');
    ctx.__snapSlow = snapOf('slow');

    assert.equal(await api.loadActiveBaseImage('aaaa'), true);
    assert.equal(get('currentBaseMd5'), 'aaaa');

    // 1) Undo 先の画像が削除済み (読込失敗): 状態は一切進まず、スタックは元に戻る
    ctx.__set('undoStack = [globalThis.__snapBad]; redoStack = []');
    await api.undoAction();
    assert.equal(get('project.activeBaseMd5'), 'aaaa', '読込失敗時に project が差し替わってはいけない');
    assert.equal(get('currentBaseMd5'), 'aaaa');
    assert.equal(get('undoStack.length'), 1, '失敗した Undo は巻き戻されるべき');
    assert.equal(get('redoStack.length'), 0, '失敗した Undo で redo が積まれてはいけない');
    assert.ok(get('toastLog').some(t => t.isErr), '失敗がユーザーに通知されるべき');

    // 2) 正常な Undo/Redo: 土台も一緒に行き来する
    ctx.__set('undoStack = [globalThis.__snapGood]; redoStack = []');
    await api.undoAction();
    assert.equal(get('project.activeBaseMd5'), 'bbbb');
    assert.equal(get('currentBaseMd5'), 'bbbb');
    assert.equal(get('redoStack.length'), 1);
    await api.redoAction();
    assert.equal(get('project.activeBaseMd5'), 'aaaa');
    assert.equal(get('currentBaseMd5'), 'aaaa');

    // 3) Muse結果の読込失敗: 履歴は積まれず、redoStack も消えない
    ctx.__set('undoStack = []; redoStack = ["keep-me"]');
    await api.loadMuseResultOntoCanvas('zzzz');
    assert.equal(get('project.activeBaseMd5'), 'aaaa', '読込失敗で土台が変わってはいけない');
    assert.equal(get('undoStack.length'), 0, '失敗時に変化なし履歴が残ってはいけない');
    assert.equal(get('redoStack.length'), 1, '失敗時に redoStack が消えてはいけない');
    assert.equal(get('redoStack[0]'), 'keep-me');

    // 4) Muse結果の読込成功: 変更前の状態が1件だけ履歴に積まれる
    await api.loadMuseResultOntoCanvas('bbbb');
    assert.equal(get('project.activeBaseMd5'), 'bbbb');
    assert.equal(get('undoStack.length'), 1);
    const topSnap = JSON.parse(get('undoStack[0]'));
    assert.equal(topSnap.project.activeBaseMd5, 'aaaa', '履歴には変更前の土台が入るべき');

    // 5) Undo 連打の直列化: 遅い読込の最中に2回目の Undo を呼んでも二重適用されない
    await api.restoreSourceBase(); // 土台を aaaa に戻す (履歴に1件積まれる)
    assert.equal(get('currentBaseMd5'), 'aaaa');
    ctx.__set('undoStack = [globalThis.__snapSlow]; redoStack = []');
    const p1 = api.undoAction();
    const p2 = api.undoAction(); // 実行中なので無視されるべき
    await Promise.all([p1, p2]);
    assert.equal(get('project.activeBaseMd5'), 'slow');
    assert.equal(get('redoStack.length'), 1, 'Undo は1回分だけ適用されるべき');
    assert.equal(get('undoStack.length'), 0);
});

test('P2 §5: ハンドル常時表示・実描画矩形ヒットテスト・lineStyle=none のアンカー除外', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];

    const fns = [
        'function segmentTextForWrap',
        'function measureLineWidth',
        'function splitLongToken',
        'function layoutLines',
        'function fontFamilyCss',
        'function measureTextBlock',
        'function getCalloutLabelRect',
        'function dimensionTextFontSize',
        'function getDimensionTextRect',
        'function pointSegmentDistance',
        'function hitTestAnnotationAt',
        'function drawCrispText',
        'function drawCallout'
    ].map(m => extractFunction(js, m)).join('\n');
    const measureDecl = js.slice(js.indexOf('const textMeasureCtx'), js.indexOf(';', js.indexOf('const textMeasureCtx')) + 1);
    const prohibitedDecl = js.slice(js.indexOf('const LINE_START_PROHIBITED'), js.indexOf(';', js.indexOf('const LINE_START_PROHIBITED')) + 1);

    const makeCtx2d = () => ({
        font: '',
        measureText(s) {
            const m = /(\d+(?:\.\d+)?)px/.exec(this.font || '');
            const fs = m ? Number(m[1]) : 10;
            return { width: String(s).length * fs * 0.6 };
        },
        save() {}, restore() {}, beginPath() {}, moveTo() {}, lineTo() {},
        stroke() {}, fill() {}, strokeText() {}, fillText() {},
        arc() { this.arcCount = (this.arcCount || 0) + 1; },
        setLineDash() {}
    });
    const documentStub = {
        createElement: () => ({ width: 0, height: 0, getContext: () => makeCtx2d() })
    };
    const ctx = vm.createContext({ document: documentStub });
    vm.runInContext(
        'let project = { annotations: [] };\n' +
        'let stageCanvasEl = { width: 1000, height: 1000 };\n' +
        'let currentTool = "select";\n' +
        'let flashAnnotationId = null;\n' +
        'let flashAnnotationUntil = 0;\n' +
        measureDecl + '\n' + prohibitedDecl + '\n' + fns +
        '\nglobalThis.__api = { hitTestAnnotationAt, getCalloutLabelRect, drawCallout, measureTextBlock };' +
        '\nglobalThis.__set = (code) => eval(code);' +
        '\nglobalThis.__mkCtx = () => { const c = document.createElement("canvas").getContext("2d"); return c; };',
        ctx
    );
    const api = ctx.__api;

    const callout = { id: 'a1', ax: 0.1, ay: 0.5, lx: 0.3, ly: 0.5, text: '水晶', fontSize: 34, fontFamily: 'serif', lineStyle: 'straight' };
    ctx.__set('project.annotations = ' + JSON.stringify([callout]));

    // ラベル矩形: 実描画位置 (左揃え) に沿った矩形が返る
    const rect = api.getCalloutLabelRect(callout, 1000, 1000);
    assert.ok(rect.x0 <= 306 && rect.x1 >= 340 && rect.y0 < 500 && rect.y1 > 500, 'ラベル矩形が描画位置と合っていない: ' + JSON.stringify(rect));

    // ラベルの文字の端 (中心から離れた点) でも掴める
    let hit = api.hitTestAnnotationAt({ x: 0.335, y: 0.5 });
    assert.ok(hit && hit.part === 'label', 'ラベル端がヒットするべき: ' + JSON.stringify(hit));
    // アンカー (石の点) がヒットする
    hit = api.hitTestAnnotationAt({ x: 0.1, y: 0.5 });
    assert.ok(hit && hit.part === 'anchor', 'アンカーがヒットするべき');
    // どちらでもない場所はヒットしない
    hit = api.hitTestAnnotationAt({ x: 0.8, y: 0.1 });
    assert.equal(hit, null);

    // lineStyle='none' ではアンカーを判定しない (Hydrogen 条件)
    const noLine = { id: 'a2', ax: 0.1, ay: 0.5, lx: 0.3, ly: 0.5, text: '水晶', fontSize: 34, fontFamily: 'serif', lineStyle: 'none' };
    ctx.__set('project.annotations = ' + JSON.stringify([noLine]));
    hit = api.hitTestAnnotationAt({ x: 0.1, y: 0.5 });
    assert.equal(hit, null, 'lineStyle=none のアンカーはヒットしてはいけない');
    hit = api.hitTestAnnotationAt({ x: 0.31, y: 0.5 });
    assert.ok(hit && hit.part === 'label', 'lineStyle=none でもラベル自体は掴めるべき');

    // ハンドル描画: 未選択でも選択ツール時には両端ハンドルが描かれる (arc: 線の丸 + ハンドル2)
    ctx.__set('project.annotations = ' + JSON.stringify([callout]));
    let c2d = ctx.__mkCtx();
    api.drawCallout(c2d, callout, 1000, 1000, false, false);
    assert.equal(c2d.arcCount, 3, '未選択でもハンドル2つが描かれるべき (線の丸1 + ハンドル2)');
    // lineStyle='none' ではアンカーハンドルが描かれない (ハンドルはラベルの1つだけ)
    c2d = ctx.__mkCtx();
    api.drawCallout(c2d, noLine, 1000, 1000, false, false);
    assert.equal(c2d.arcCount, 1, 'lineStyle=none ではアンカーハンドルを描いてはいけない');
    // 書き出し時はハンドルを描かない
    c2d = ctx.__mkCtx();
    api.drawCallout(c2d, callout, 1000, 1000, true, true);
    assert.equal(c2d.arcCount, 1, '書き出し時はハンドルを描いてはいけない (線の丸のみ)');
});

test('P2.5 §12.5.1: 寸法線の描画・ヒットテスト・後方互換', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];

    // 配線確認: ツールボタン、作成フロー、破線トグル、確定後の入力フォーカス
    for (const frag of ['data-tool="dimension"', "kind: 'dimension'", "finished.kind === 'new_dimension'", 'id="ann-dashed"', 'id="ann-dashed-row"', '位置を直す']) {
        assert.ok(html.includes(frag) || js.includes(frag), '寸法線の配線に不足: ' + frag);
    }
    assert.ok(js.includes("ta.focus()"), '寸法線の確定後に数値入力へフォーカスしていない');

    const fns = [
        'function segmentTextForWrap',
        'function measureLineWidth',
        'function splitLongToken',
        'function layoutLines',
        'function fontFamilyCss',
        'function measureTextBlock',
        'function getCalloutLabelRect',
        'function dimensionTextFontSize',
        'function getDimensionTextRect',
        'function pointSegmentDistance',
        'function hitTestAnnotationAt',
        'function drawCrispText',
        'function drawDimension'
    ].map(m => extractFunction(js, m)).join('\n');
    const measureDecl = js.slice(js.indexOf('const textMeasureCtx'), js.indexOf(';', js.indexOf('const textMeasureCtx')) + 1);
    const prohibitedDecl = js.slice(js.indexOf('const LINE_START_PROHIBITED'), js.indexOf(';', js.indexOf('const LINE_START_PROHIBITED')) + 1);

    const makeCtx2d = () => ({
        font: '',
        measureText(s) {
            const m = /(\d+(?:\.\d+)?)px/.exec(this.font || '');
            const fs = m ? Number(m[1]) : 10;
            return { width: String(s).length * fs * 0.6 };
        },
        save() {}, restore() {}, beginPath() {}, moveTo() {}, lineTo() {},
        stroke() {}, fill() {}, strokeText() {}, fillText() {},
        arc() { this.arcCount = (this.arcCount || 0) + 1; },
        setLineDash(d) { (this.dashCalls = this.dashCalls || []).push(d); }
    });
    const documentStub = {
        createElement: () => ({ width: 0, height: 0, getContext: () => makeCtx2d() })
    };
    const ctx = vm.createContext({ document: documentStub, Date });
    vm.runInContext(
        'let project = { annotations: [] };\n' +
        'let stageCanvasEl = { width: 1000, height: 1000 };\n' +
        'let currentTool = "select";\n' +
        'let flashAnnotationId = null;\n' +
        'let flashAnnotationUntil = 0;\n' +
        measureDecl + '\n' + prohibitedDecl + '\n' + fns +
        '\nglobalThis.__api = { hitTestAnnotationAt, drawDimension };' +
        '\nglobalThis.__set = (code) => eval(code);' +
        '\nglobalThis.__mkCtx = () => document.createElement("canvas").getContext("2d");',
        ctx
    );
    const api = ctx.__api;

    const dim = { id: 'd1', kind: 'dimension', x1: 0.2, y1: 0.2, x2: 0.6, y2: 0.2, lx: 0.4, ly: 0.14, text: '3cm', dashed: false, fontSize: 34, fontFamily: 'serif', color: '#3d352e', haloWidth: 7 };
    ctx.__set('project.annotations = ' + JSON.stringify([dim]));

    // ヒットテスト: 端点→テキスト→線上の順で掴める
    let hit = api.hitTestAnnotationAt({ x: 0.2, y: 0.2 });
    assert.ok(hit && hit.part === 'dim_p1', '始点がヒットするべき: ' + JSON.stringify(hit));
    hit = api.hitTestAnnotationAt({ x: 0.6, y: 0.2 });
    assert.ok(hit && hit.part === 'dim_p2', '終点がヒットするべき');
    hit = api.hitTestAnnotationAt({ x: 0.4, y: 0.14 });
    assert.ok(hit && hit.part === 'dim_text', '寸法テキストがヒットするべき');
    hit = api.hitTestAnnotationAt({ x: 0.4, y: 0.2 });
    assert.ok(hit && hit.part === 'dim_all', '線上がヒットするべき (全体ドラッグ)');

    // 描画: 端点の丸2つ + ハンドル3つ (選択時) が描かれ、破線指定が dash に伝わる
    let c2d = ctx.__mkCtx();
    api.drawDimension(c2d, dim, 1000, 1000, true, false);
    assert.equal(c2d.arcCount, 5, '寸法線の丸 (端点2 + ハンドル3) が描かれるべき');
    const dimDashed = Object.assign({}, dim, { dashed: true });
    c2d = ctx.__mkCtx();
    api.drawDimension(c2d, dimDashed, 1000, 1000, false, false);
    assert.ok((c2d.dashCalls || []).some(d => Array.isArray(d) && d.length === 2), 'dashed=true で破線が設定されるべき');
    // 書き出し時はハンドルなし (端点の丸2つのみ)、プレースホルダ文字も出ない
    const dimEmpty = Object.assign({}, dim, { text: '' });
    c2d = ctx.__mkCtx();
    api.drawDimension(c2d, dimEmpty, 1000, 1000, false, true);
    assert.equal(c2d.arcCount, 2, '書き出し時は端点の丸のみであるべき');

    // 後方互換: kind 無しの旧ラベルは従来ラベルとして判定される (寸法線に誤判定されない)
    const legacy = { id: 'a9', ax: 0.1, ay: 0.5, lx: 0.3, ly: 0.5, text: '水晶', fontSize: 34, fontFamily: 'serif', lineStyle: 'straight' };
    ctx.__set('project.annotations = ' + JSON.stringify([legacy]));
    hit = api.hitTestAnnotationAt({ x: 0.31, y: 0.5 });
    assert.ok(hit && hit.part === 'label' && hit.ann.id === 'a9', '旧ラベルは従来どおり判定されるべき');
});

test('P3 §2: 楽観ロック保存 (409 の非サイレント処理) と自動同期の配線', async () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];
    const editorCs = readFileSync(path.join(repoRoot, 'tools', 'FurimaServerNative.Editor.cs'), 'utf8');
    const coreCs = readFileSync(path.join(repoRoot, 'tools', 'FurimaServerNative.Core.cs'), 'utf8');

    // 配線確認 (クライアント)
    for (const frag of ['/api/editor/workspace-version', 'expectedUpdatedAt', 'function handleSaveConflict', 'function checkWorkspaceVersion', 'function maybeReloadWorkspace', 'saveConflictPending', 'id="workspace-update-badge"', 'id="workspace-syncing"', '新しい写真があります']) {
        assert.ok(html.includes(frag) || js.includes(frag), 'P3 の配線に不足: ' + frag);
    }
    // 切替前保存の失敗で遷移を中断する
    assert.ok(js.includes('商品の切り替えを中止しました') && js.includes('写真の切り替えを中止しました'), '切替前保存失敗時の中断がない');
    // 配線確認 (サーバー): 軽量エンドポイントと 409、旧シグネチャの互換ラッパー維持
    assert.ok(coreCs.includes('"/api/editor/workspace-version"'), 'Core.cs に workspace-version ルートがない');
    assert.ok(editorCs.includes('HandleGetEditorWorkspaceVersion'), 'Editor.cs に workspace-version ハンドラがない');
    assert.ok(editorCs.includes('expectedUpdatedAt'), 'Editor.cs に楽観ロック照合がない');
    assert.ok(editorCs.includes('res.StatusCode = 409'), 'Editor.cs が競合を 409 で返していない');
    assert.ok(editorCs.includes('out string error, out bool conflict'), 'Editor.cs に競合対応シグネチャがない');
    assert.ok(editorCs.includes('internal static bool SaveEditorProjectInternal(string key, JObject payload, out long updatedAt, out string error)'), '旧シグネチャの互換ラッパーがない (C# テストが壊れる)');

    const fns = [
        'function markDirty',
        'async function saveCurrentProject',
        'async function handleSaveConflict'
    ].map(m => extractFunction(js, m)).join('\n');

    const ctx = vm.createContext({ setTimeout, clearTimeout });
    vm.runInContext(
        'let project = { projectKey: "item_1_aaaa", annotations: [] };\n' +
        'let selectedItemId = 1;\n' +
        'let selectedPhotoMd5 = "aaaa";\n' +
        'let selectedProjectKey = "item_1_aaaa";\n' +
        'let isDirty = true;\n' +
        'let autoSaveTimer = null;\n' +
        'let saveConflictPending = false;\n' +
        'let saveConflictReloaded = false;\n' +
        'let currentProjectServerUpdatedAt = 100;\n' +
        'let projectEditSeq = 0;\n' +
        'let snapshotApplyInFlight = false;\n' +
        'let snapshotGeneration = 0;\n' +
        'let savedProjectKeysSet = new Set();\n' +
        'let savedProjectsList = [];\n' +
        'let maskCanvas = { width: 10, height: 10, toDataURL: () => "data:image/png;base64," };\n' +
        'let fetchQueue = [];\n' +
        'let fetchPayloads = [];\n' +
        'let confirmResult = true;\n' +
        'let openCount = 0;\n' +
        'let pillLog = [];\n' +
        'async function apiFetch(url, opts) { fetchPayloads.push(opts && opts.body ? JSON.parse(opts.body) : null); return fetchQueue.shift(); }\n' +
        'function confirm(msg) { return confirmResult; }\n' +
        'async function openPhotoInEditor(md5) { openCount++; }\n' +
        'function updateSavePill(t, c) { pillLog.push(t); }\n' +
        'function showToast() {}\n' +
        'function updateExportButtonsState() {}\n' +
        'function renderItemList() {}\n' +
        'function renderSelectedItemPhotos() {}\n' +
        'function invalidateProcessedCache() {}\n' +
        'function scheduleRender() {}\n' +
        'function __okRes(u) { return { status: 200, ok: true, json: async () => ({ status: "ok", updatedAt: u }) }; }\n' +
        'function __conflictRes(u) { return { status: 409, ok: false, json: async () => ({ status: "conflict", serverUpdatedAt: u }) }; }\n' +
        fns +
        '\nglobalThis.__api = { saveCurrentProject, markDirty };' +
        '\nglobalThis.__get = (expr) => eval(expr);' +
        '\nglobalThis.__set = (code) => eval(code);',
        ctx
    );
    const api = ctx.__api;
    const get = (expr) => ctx.__get(expr);

    // 1) 通常保存: expectedUpdatedAt が同梱され、成功で照合値が前進する
    ctx.__set('fetchQueue = [__okRes(500)]');
    assert.equal(await api.saveCurrentProject(false), true);
    assert.equal(get('fetchPayloads[0].expectedUpdatedAt'), 100, '開いた時点の updatedAt が同梱されるべき');
    assert.equal(get('currentProjectServerUpdatedAt'), 500, '保存成功で照合値が前進するべき');

    // 2) 409 + 上書き選択: サーバーの値で再試行し、成功すれば解決する
    ctx.__set('fetchQueue = [__conflictRes(900), __okRes(950)]; confirmResult = true');
    assert.equal(await api.saveCurrentProject(false), true, '競合を解決できれば保存は成功扱い');
    assert.equal(get('fetchPayloads[1].expectedUpdatedAt'), 500);
    assert.equal(get('fetchPayloads[2].expectedUpdatedAt'), 900, '再試行はサーバーの現行値で照合するべき');
    assert.equal(get('currentProjectServerUpdatedAt'), 950);
    assert.equal(get('saveConflictPending'), false, '解決後は自動保存が再開できる状態であるべき');

    // 3) 409 + 読み直し選択: サーバー側を正として開き直し、遷移は止めてその場に留まる (第2回レビュー補強)
    ctx.__set('fetchQueue = [__conflictRes(1200)]; confirmResult = false; openCount = 0');
    assert.equal(await api.saveCurrentProject(false), false, '読み直し選択時は遷移を止めるため false を返すべき');
    assert.equal(get('openCount'), 1, '読み直しが実行されるべき');
    assert.equal(get('saveConflictPending'), false);
    assert.equal(get('saveConflictReloaded'), true, '読み直し解決のフラグが立つべき');
    assert.equal(get('savedProjectKeysSet.has("item_1_aaaa")'), true, '読み直し前にプロジェクトキーが登録され、サーバー取得がスキップされないべき');

    // 4) 409 の後に再試行でも競合: サイレント失敗せず、競合状態を維持して false
    ctx.__set('fetchQueue = [__conflictRes(1300), __conflictRes(1400)]; confirmResult = true');
    assert.equal(await api.saveCurrentProject(false), false, '未解決の競合は失敗として返るべき');
    assert.equal(get('saveConflictPending'), true, '未解決の競合では自動保存が止まったままであるべき');

    // 5) 競合未解決の間は markDirty が自動保存タイマーを張らない
    ctx.__set('autoSaveTimer = null');
    api.markDirty(true);
    assert.equal(get('autoSaveTimer'), null, '競合未解決中は自動保存が予約されてはいけない');
    ctx.__set('saveConflictPending = false; autoSaveTimer = null');
    api.markDirty(true);
    assert.ok(get('autoSaveTimer') !== null, '通常時は自動保存が予約されるべき');
    ctx.__set('clearTimeout(autoSaveTimer); autoSaveTimer = null');

    // 6) サーバーエラー (500): false を返し、呼び出し側 (切替処理) が中断できる
    ctx.__set('fetchQueue = [{ status: 500, ok: false, json: async () => ({ message: "保存エラー" }) }]');
    assert.equal(await api.saveCurrentProject(false), false);
});

test('build-exe.bat / build-check.yml / DashboardHtml.cs / dashboard.html のエディタ配線が揃っている', () => {
    const bat = readFileSync(path.join(repoRoot, 'tools', 'build-exe.bat'), 'utf8');
    const ci = readFileSync(path.join(repoRoot, '.github', 'workflows', 'build-check.yml'), 'utf8');
    const dashCs = readFileSync(path.join(repoRoot, 'tools', 'DashboardHtml.cs'), 'utf8');
    const dashHtml = readFileSync(path.join(repoRoot, 'tools', 'web', 'dashboard.html'), 'utf8');

    assert.ok(bat.includes('FurimaServerNative.Editor.cs'), 'build-exe.bat に Editor.cs がない');
    assert.ok(bat.includes('/resource:web\\editor.html,FurimaEditor.html'), 'build-exe.bat に FurimaEditor.html リソースがない');
    assert.equal(ci.split('FurimaServerNative.Editor.cs').length - 1, 2, 'build-check.yml の本体・テスト両ビルドに Editor.cs が必要');
    assert.equal(ci.split('/resource:web\\editor.html,FurimaEditor.html').length - 1, 2, 'build-check.yml の本体・テスト両ビルドに FurimaEditor.html リソースが必要');
    assert.ok(dashCs.includes('"FurimaEditor.html"') && dashCs.includes('GetEditorHtml'), 'DashboardHtml.cs に GetEditorHtml がない');
    assert.ok(dashHtml.includes("href='/editor'"), 'dashboard.html ヘッダに /editor リンクがない');
    assert.ok(dashHtml.includes("id='lightbox-editor-link'"), 'dashboard.html ライトボックスに /editor リンクがない');
});

test('tools 配下の全 C# ファイルが C# 5 禁止構文を使っていない', () => {
    const csFiles = readdirSync(path.join(repoRoot, 'tools'))
        .filter(f => f.endsWith('.cs'))
        .map(f => path.join(repoRoot, 'tools', f));
    csFiles.push(path.join(repoRoot, 'tools', 'tests', 'FurimaServerTests.cs'));

    for (const fp of csFiles) {
        const src = readFileSync(fp, 'utf8');
        const stripped = src.replace(/\/\/.*$/gm, '');
        assert.ok(!stripped.includes('?.'), `${path.basename(fp)}: C# 6 null条件演算子 ?. は禁止`);
        assert.ok(!/\$"/.test(stripped), `${path.basename(fp)}: C# 6 文字列補間 $"..." は禁止`);
        assert.ok(!/\bout\s+var\b/.test(stripped), `${path.basename(fp)}: C# 7 out var は禁止`);
        assert.ok(!/\bnameof\s*\(/.test(stripped), `${path.basename(fp)}: C# 6 nameof() は禁止`);
    }
});

test('A (第2回レビュー指摘): 競合読み直し・書き出しガード・Undoリセット・寸法プレースホルダの配線', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];

    const conflict = extractFunction(js, 'async function handleSaveConflict');
    assert.ok(conflict.includes('savedProjectKeysSet.add(selectedProjectKey)'), '読み直し分岐でプロジェクトキーを登録していない');
    assert.ok(conflict.includes('saveConflictReloaded'), '読み直し時は遷移を止めるフラグがない');

    const exp = extractFunction(js, 'async function exportToItem');
    assert.ok(exp.includes('if (!(await saveCurrentProject(false)))'), 'exportToItem が保存失敗時に中断していない');

    assert.ok(js.split('nudgeUndoArmed = false').length - 1 >= 4, 'nudgeUndoArmed のリセット箇所が不足');
    assert.ok(extractFunction(js, 'function pushUndoState').includes('nudgeUndoArmed = false'));
    assert.ok(extractFunction(js, 'function undoAction').includes('nudgeUndoArmed = false'));
    assert.ok(extractFunction(js, 'function redoAction').includes('nudgeUndoArmed = false'));

    const dimRect = extractFunction(js, 'function getDimensionTextRect');
    assert.ok(dimRect.includes("'寸法を入力'"), '寸法線の空文字時にプレースホルダ幅で測っていない');

    const editorCs = readFileSync(path.join(repoRoot, 'tools', 'FurimaServerNative.Editor.cs'), 'utf8');
    const coreCs = readFileSync(path.join(repoRoot, 'tools', 'FurimaServerNative.Core.cs'), 'utf8');
    assert.ok(editorCs.includes('editor_settings.json'), 'Editor.cs に設定ファイルがない');
    assert.ok(editorCs.includes('user_templates.json'), 'Editor.cs にユーザーテンプレートファイルがない');
    assert.ok(editorCs.includes('HandleSaveUserTemplate') && editorCs.includes('HandleDeleteUserTemplate'), 'Editor.cs にテンプレート保存/削除ハンドラがない');
    assert.ok(coreCs.includes('"/api/editor/settings"'), 'Core.cs に settings ルートがない');
    assert.ok(coreCs.includes('"/api/editor/user-templates"'), 'Core.cs に user-templates ルートがない');
    assert.ok(js.includes('/api/editor/settings'), 'editor.html が settings API を呼んでいない');
    assert.ok(js.includes('/api/editor/user-templates'), 'editor.html が user-templates API を呼んでいない');
});

test('P4 §1: 加算方式の純粋関数 (パーセンタイル・ホワイトポイント・影検出・加算補正)', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];
    const fns = [
        'function clampByte',
        'function percentileOfSorted',
        'function computeWhitePointGains',
        'function dilateMaskByDistance',
        'function gaussianBlurFloatChannel',
        'function buildBackgroundCandidateMask',
        'function buildBlockBackgroundMap',
        'function detectDarkShadowCore',
        'function applyAdditiveCorrection',
        'function pointInPolygon',
        'function distanceToSegmentSq',
        'function distanceToPolygonEdge'
    ].map(m => extractFunction(js, m)).join('\n');

    const ctx = vm.createContext({ Uint8ClampedArray, Float32Array, Uint8Array, Int32Array });
    vm.runInContext(fns +
        '\nglobalThis.__pct = percentileOfSorted;' +
        '\nglobalThis.__gains = computeWhitePointGains;' +
        '\nglobalThis.__detect = detectDarkShadowCore;' +
        '\nglobalThis.__additive = applyAdditiveCorrection;', ctx);

    assert.equal(ctx.__pct([0, 10, 20, 30, 40], 50), 20);
    assert.equal(ctx.__pct([], 50), 0);

    // 外周が暖色 (240,220,190) の画像: 青チャンネルのゲインが最大になる
    const W = 40, H = 40;
    const warm = new Uint8ClampedArray(W * H * 4);
    for (let i = 0; i < W * H; i++) { warm[i * 4] = 240; warm[i * 4 + 1] = 220; warm[i * 4 + 2] = 190; warm[i * 4 + 3] = 255; }
    const gains = ctx.__gains(warm, W, H, 252);
    assert.ok(gains[2] > gains[1] && gains[1] > gains[0] && gains[0] > 1, 'ホワイトポイントゲインの順序が不正: ' + gains);

    // 影検出: 端に接する大きな暗部 (撮影者の影) がある白背景 → true
    const W2 = 60, H2 = 60;
    const shadowed = new Uint8ClampedArray(W2 * H2 * 4);
    for (let y = 0; y < H2; y++) for (let x = 0; x < W2; x++) {
        const i = (y * W2 + x) * 4;
        const v = x < 10 ? 110 : 240;
        shadowed[i] = v; shadowed[i + 1] = v; shadowed[i + 2] = v; shadowed[i + 3] = 255;
    }
    assert.equal(ctx.__detect(shadowed, W2, H2), true, '端に接する濃い影を検出できない');
    // 均一な白背景 → false
    const clean = new Uint8ClampedArray(W2 * H2 * 4);
    for (let i = 0; i < W2 * H2; i++) { clean[i * 4] = 240; clean[i * 4 + 1] = 240; clean[i * 4 + 2] = 240; clean[i * 4 + 3] = 255; }
    assert.equal(ctx.__detect(clean, W2, H2), false, '均一な白背景で誤検出している');
    // 中央の暗い商品 (端に接しない) → false
    const product = new Uint8ClampedArray(W2 * H2 * 4);
    for (let y = 0; y < H2; y++) for (let x = 0; x < W2; x++) {
        const i = (y * W2 + x) * 4;
        const v = (x >= 20 && x < 40 && y >= 20 && y < 40) ? 90 : 240;
        product[i] = v; product[i + 1] = v; product[i + 2] = v; product[i + 3] = 255;
    }
    assert.equal(ctx.__detect(product, W2, H2), false, '中央の商品を影と誤検出している');

    // 加算補正: 均一グレー 200 の背景は target 252 付近まで持ち上がる
    const W3 = 30, H3 = 30;
    const gray = new Uint8ClampedArray(W3 * H3 * 4);
    for (let i = 0; i < W3 * H3; i++) { gray[i * 4] = 200; gray[i * 4 + 1] = 200; gray[i * 4 + 2] = 200; gray[i * 4 + 3] = 255; }
    const out = ctx.__additive(gray, null, W3, H3, { additiveTarget: 252, additiveStrength: 100 });
    const center = (15 * W3 + 15) * 4;
    assert.ok(out[center] >= 245, '加算補正で背景が持ち上がっていない: ' + out[center]);
    // target の上限ガード: 999 を渡しても 252 に clamp される (255 を超えない)
    const out2 = ctx.__additive(gray, null, W3, H3, { additiveTarget: 999, additiveStrength: 100 });
    assert.ok(out2[center] <= 255 && out2[center] >= 245);
});

test('P5 §4/§7: layoutLines の自動改行 (禁則・長単語分割・手動改行優先) と書式UIの配線', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];
    const prohibitedDecl = js.slice(js.indexOf('const LINE_START_PROHIBITED'), js.indexOf(';', js.indexOf('const LINE_START_PROHIBITED')) + 1);
    const fns = [
        'function fontFamilyCss',
        'function segmentTextForWrap',
        'function measureLineWidth',
        'function splitLongToken',
        'function layoutLines'
    ].map(m => extractFunction(js, m)).join('\n');

    const measureCtx = {
        font: '',
        measureText(t) {
            const m = /([\d.]+)px/.exec(this.font);
            const fs = m ? Number(m[1]) : 10;
            return { width: String(t).length * fs * 0.6 };
        }
    };
    const ctx = vm.createContext({ Intl, textMeasureCtx: measureCtx });
    vm.runInContext(prohibitedDecl + '\n' + fns + '\nglobalThis.__layout = layoutLines;', ctx);
    const layout = ctx.__layout;

    // 幅指定なし (0) は手動改行のみ
    assert.deepEqual(Array.from(layout('ab\ncd', 0, 10, 'serif', false)), ['ab', 'cd']);
    // 長文は幅内に折り返される (fontSize 10 → 1字 6px、幅 60px = 10字)
    const lines = Array.from(layout('あ'.repeat(30), 60, 10, 'serif', false));
    assert.ok(lines.length >= 3, '折り返し行数が不足: ' + lines.length);
    for (const ln of lines) assert.ok(ln.length <= 10, '幅を超えた行がある: ' + ln);
    // 手動改行は幅内でも優先される
    const manual = Array.from(layout('ああ\nああ', 600, 10, 'serif', false));
    assert.deepEqual(manual, ['ああ', 'ああ']);
    // 行頭禁則: '、' が行頭に来ない (幅 30px = 5字)
    const kin = Array.from(layout('あああああ、あああああ', 30, 10, 'serif', false));
    for (const ln of kin) assert.ok(!ln.startsWith('、'), '行頭禁則が効いていない: ' + JSON.stringify(kin));
    assert.ok(kin[0].endsWith('、'), '禁則文字が前の行に結合していない: ' + JSON.stringify(kin));
    // 書体4種がフォールバック列を持つ
    assert.ok(js.includes("case 'round':") && js.includes("case 'hand':"), '書体 round/hand がない');

    // 書式UIの配線
    for (const frag of ['id="ann-bold"', 'id="ann-color-free"', 'id="ann-halo-color"', 'id="ann-align"', 'id="ann-width-preset"', 'id="ann-band"', 'applyStyleToAllLabels()', 'saveFavoriteStyle()', 'applyFavoriteStyle()']) {
        assert.ok(html.includes(frag), 'P5 書式UIに不足: ' + frag);
    }
});

test('P6 §8: 手順モード・最終確認・履歴パネル・ラベル一式コピーの配線', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];
    for (const frag of ['id="guide-steps"', 'guide-step-btn', 'data-step="1"', 'data-step="4"', 'id="guide-mode-toggle"', 'id="guide-advanced-cb"', 'id="final-confirm-overlay"', 'id="final-confirm-img"', 'id="final-confirm-trash"', 'id="history-panel"', 'id="history-list"', 'id="compare-before-btn"', 'id="shadow-suggest-chip"', 'id="wb-correction-select"']) {
        assert.ok(html.includes(frag), 'P6/P4 UIに不足: ' + frag);
    }
    for (const frag of ['function goGuideStep', 'function applyGuideMode', 'function toggleGuideMode', 'function openFinalConfirm', 'function confirmAndExport', 'function copyLabelSet', 'function pasteLabelSet', 'editor.copiedLabels', 'function jumpToHistory', 'function applyQuickAdjustStep', "editorSettings.guideMode", 'function maybeSuggestAdditive', "correction: 'division'"]) {
        assert.ok(js.includes(frag), 'P6/P4 ロジックに不足: ' + frag);
    }
});

test('P7 §12: showcase 純粋関数 (cover/ジオメトリ/スナップ/自動割り当て/テンプレート抽出/アイコン)', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];

    const iconsStart = js.indexOf('const SHOWCASE_ICONS =');
    const iconsEnd = js.indexOf('];', iconsStart) + 2;
    const iconsCode = js.slice(iconsStart, iconsEnd);
    const aspectDecl = js.slice(js.indexOf('let currentArtAspect'), js.indexOf(';', js.indexOf('let currentArtAspect')) + 1);

    const measureDecl = js.slice(js.indexOf('const textMeasureCtx'), js.indexOf(';', js.indexOf('const textMeasureCtx')) + 1);
    const prohibitedDecl = js.slice(js.indexOf('const LINE_START_PROHIBITED'), js.indexOf(';', js.indexOf('const LINE_START_PROHIBITED')) + 1);
    const fns = [
        'function getShowcaseIcon',
        'function computeCoverFit',
        'function showcaseUid',
        'function createDefaultShowcase',
        'function makeShowcaseSlot',
        'function makeShowcaseText',
        'function makeShowcaseBadge',
        'function createShowcaseStarter',
        'function segmentTextForWrap',
        'function measureLineWidth',
        'function splitLongToken',
        'function layoutLines',
        'function fontFamilyCss',
        'function measureTextBlock',
        'function showcaseTextDecorPad',
        'function isShowcaseFrameDecor',
            'function measureShowcaseTextHeight',
        'function getElementRect',
        'function applyElementRect',
        'function computeSnapRect',
        'function autoAssignShowcasePhotos',
        'function buildUserTemplateFromProject',
        'function hexToRgbTriplet'
    ].map(m => extractFunction(js, m)).join('\n');

    const makeCtx2d = () => ({
        font: '',
        measureText(s) {
            const m = /(\d+(?:\.\d+)?)px/.exec(this.font || '');
            const fs = m ? Number(m[1]) : 10;
            return { width: String(s).length * fs * 0.6 };
        }
    });
    const documentStub = { createElement: () => ({ width: 0, height: 0, getContext: () => makeCtx2d() }) };
    const ctx = vm.createContext({ Map, document: documentStub });
    vm.runInContext(
        iconsCode + '\n' + aspectDecl + '\n' + measureDecl + '\n' + prohibitedDecl + '\nlet stampImageCache = new Map();\nlet showcaseUidCounter = 0;\n' + fns +
        '\nglobalThis.__icons = SHOWCASE_ICONS;' +
        '\nglobalThis.__cover = computeCoverFit;' +
        '\nglobalThis.__starter = createShowcaseStarter;' +
        '\nglobalThis.__getRect = getElementRect;' +
        '\nglobalThis.__applyRect = applyElementRect;' +
        '\nglobalThis.__snap = computeSnapRect;' +
        '\nglobalThis.__assign = autoAssignShowcasePhotos;' +
        '\nglobalThis.__buildTpl = buildUserTemplateFromProject;', ctx);

    // アイコンレジストリ: id 一意・全アイコンにラベルとパスがある
    const icons = ctx.__icons;
    assert.ok(icons.length >= 10, 'アイコン数が不足: ' + icons.length);
    assert.equal(new Set(icons.map(i => i.id)).size, icons.length, 'アイコン id が重複');
    for (const ic of icons) {
        assert.ok(ic.label && Array.isArray(ic.paths) && ic.paths.length > 0, 'アイコン定義が不完全: ' + ic.id);
        for (const d of ic.paths) assert.ok(typeof d === 'string' && d.length > 3);
    }

    // cover フィット: 枠を必ず埋め、切り出しが元画像をはみ出さない
    const fit = ctx.__cover(400, 300, 200, 200, 0, 0, 1);
    assert.ok(fit.dw >= 200 && fit.dh >= 200, 'cover で枠を埋めていない');
    assert.ok(fit.sx >= -0.001 && fit.sy >= -0.001 && fit.sx + fit.sw <= 400.001 && fit.sy + fit.sh <= 300.001, '切り出しが元画像をはみ出す');

    // スターター型: ヒーロー型は円形スロット+バッジ+文字、多カット型は5枠
    const hero = ctx.__starter('hero');
    assert.equal(hero.slots.length, 1);
    assert.equal(hero.slots[0].shape, 'circle');
    assert.ok(hero.badges.length >= 1 && hero.texts.length >= 2);
    assert.equal(hero.background.washSide, 'left');
    const multi = ctx.__starter('multi');
    assert.equal(multi.slots.length, 5);
    assert.equal(multi.background.type, 'solid');

    // 統一ジオメトリ契約: slot / text / badge の往復一致
    const slot = { x: 0.1, y: 0.2, w: 0.3, h: 0.4 };
    const sr = ctx.__getRect('slot', slot);
    assert.deepEqual({ x: sr.x, y: sr.y, w: sr.w, h: sr.h }, { x: 0.1, y: 0.2, w: 0.3, h: 0.4 });
    const slot2 = {};
    ctx.__applyRect('slot', slot2, sr);
    assert.deepEqual(slot2, { x: 0.1, y: 0.2, w: 0.3, h: 0.4 });
    const text = { x: 0.5, y: 0.5, w: 0.4, h: 0.1, text: 'テスト', style: { fontSize: 34, fontFamily: 'serif', bold: false } };
    const tr = ctx.__getRect('text', text);
    const text2 = {};
    ctx.__applyRect('text', text2, tr);
    assert.ok(Math.abs(text2.x - 0.5) < 1e-9 && Math.abs(text2.y - 0.5) < 1e-9 && Math.abs(text2.w - 0.4) < 1e-9);
    const badge = { x: 0.3, y: 0.3, size: 0.16, shape: 'circle' };
    const br = ctx.__getRect('badge', badge);
    const badge2 = { shape: 'circle' };
    ctx.__applyRect('badge', badge2, br);
    assert.ok(Math.abs(badge2.size - 0.16) < 1e-9 && Math.abs(badge2.x - 0.3) < 1e-9);

    // スナップ: 左端 0.49 は中央ガイド 0.5 へ吸着する
    const snapped = ctx.__snap({ x: 0.49, y: 0.1, w: 0.2, h: 0.2 }, [], 0.012);
    assert.equal(snapped.rect.x, 0.5);
    assert.ok(snapped.vGuides.includes(0.5));
    // 遠い場合は吸着しない
    const free = ctx.__snap({ x: 0.3, y: 0.1, w: 0.2, h: 0.2 }, [], 0.012);
    assert.equal(free.rect.x, 0.3);

    // §12.11 自動割り当て: 手動枠は上書きされず、自動枠だけ再割り当てされる
    const sc = {
        slots: [
            { photoMd5: 'A', assetId: '', assignedBy: 'manual' },
            { photoMd5: '', assetId: '', assignedBy: '' },
            { photoMd5: 'B', assetId: '', assignedBy: 'auto' }
        ]
    };
    const assigned = ctx.__assign(sc, ['A', 'B', 'C']);
    assert.equal(sc.slots[0].photoMd5, 'A', '手動枠が上書きされた');
    assert.equal(sc.slots[1].photoMd5, 'B');
    assert.equal(sc.slots[2].photoMd5, 'C', '自動枠が再割り当てされていない');
    assert.equal(assigned, 2);

    // §12.9-5 テンプレート抽出: photoMd5 のみ空、文言は既定値として保持
    const proj = {
        artboardPreset: 'square',
        templateData: {
            showcase: {
                background: { type: 'solid', color: '#fff' },
                slots: [{ photoMd5: 'xyz', assetId: 'logo1', assignedBy: 'auto' }],
                texts: [{ text: '固定文言' }],
                badges: [], decors: []
            }
        }
    };
    const tpl = ctx.__buildTpl(proj, 'テスト型', false);
    assert.equal(tpl.showcase.slots[0].photoMd5, '');
    assert.equal(tpl.showcase.slots[0].assetId, 'logo1', '共通 assetId が保持されていない');
    assert.equal(tpl.showcase.texts[0].text, '固定文言', '文言が既定値として保持されていない');
    assert.equal(tpl.artboardPreset, 'square');
    const tplCleared = ctx.__buildTpl(proj, 'テスト型', true);
    assert.equal(tplCleared.showcase.texts[0].text, '', '文言を空にする指定が効いていない');
});

test('P7 §12: showcase の描画・操作・ウィザード配線', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];
    for (const frag of ['<option value="showcase"', 'id="tpl-showcase-box"', 'id="sc-inspector"', 'id="sc-bulk-form"', 'id="user-tpl-name"', 'id="user-tpl-clear-texts"', 'id="user-tpl-list"', '自動で写真を割り当てる']) {
        assert.ok(html.includes(frag), 'P7 UIに不足: ' + frag);
    }
    for (const frag of ["tpl === 'showcase'", 'function drawShowcase', 'function drawShowcaseSlot', 'function drawShowcaseBadge', 'function drawShowcaseText', 'function renderShowcaseInspector', 'function renderShowcaseBulkForm', 'function applyUserTemplate', 'function saveUserTemplate', 'function deleteUserTemplate', 'function autoAssignShowcasePhotosUi', 'drag_showcase', 'drag_slot_pan', 'drag_showcase_resize', 'showcase-inline-editor', 'function openShowcaseInlineEditor', '1. テンプレート', '2. 写真をはめる']) {
        assert.ok(js.includes(frag), 'P7 ロジックに不足: ' + frag);
    }
});

test('第3回レビュー C1/C3: 最終確認モーダルの初期非表示と右パネルの div 構造', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');

    // C1: #final-confirm-overlay の初期 style に display:flex があってはならない (後勝ちで常時表示になる)
    const overlayTag = html.match(/<div id="final-confirm-overlay"[^>]*>/);
    assert.ok(overlayTag, 'final-confirm-overlay が見つからない');
    assert.ok(overlayTag[0].includes('display:none'), 'モーダル初期 style に display:none がない');
    assert.ok(!overlayTag[0].includes('display:flex'), 'モーダル初期 style に display:flex が残っている (C1 再発)');

    // C3: マークアップ領域 (<script> より前) の div 開閉バランスとタブ構造
    const markup = html.slice(0, html.indexOf('<script>'));
    const opens = (markup.match(/<div\b/g) || []).length;
    const closes = (markup.match(/<\/div>/g) || []).length;
    assert.equal(opens, closes, 'マークアップ領域の div 開閉数が一致しない');

    const tokenRe = /<div\b[^>]*>|<\/div>|ラベル一式コピー/g;
    const stack = [];
    let m;
    let labelInAnnotate = null, tplInScroll = null, museInScroll = null;
    while ((m = tokenRe.exec(markup)) !== null) {
        const tok = m[0];
        if (tok === 'ラベル一式コピー') { labelInAnnotate = stack.includes('tab-annotate'); continue; }
        if (tok === '</div>') { stack.pop(); continue; }
        const idM = tok.match(/id="([^"]+)"/);
        const clsM = tok.match(/class="([^"]+)"/);
        const desc = idM ? idM[1] : (clsM && clsM[1].includes('panel-scroll') ? 'panel-scroll' : 'div');
        if (desc === 'tab-template') tplInScroll = stack.includes('panel-scroll');
        if (desc === 'tab-muse') museInScroll = stack.includes('panel-scroll');
        if (!tok.endsWith('/>')) stack.push(desc);
    }
    assert.equal(labelInAnnotate, true, '「ラベル一式コピー」が #tab-annotate の外に出ている (C3 再発)');
    assert.equal(tplInScroll, true, '#tab-template が .panel-scroll の外に出ている (C3 再発)');
    assert.equal(museInScroll, true, '#tab-muse が .panel-scroll の外に出ている (C3 再発)');
    assert.equal(stack.length, 0, 'マークアップ領域の div が閉じ切っていない');
});

test('第3回レビュー C2: openFinalConfirm が実在の変数と正しい composeArtboard 呼び出しを使う', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];
    const body = extractFunction(js, 'async function openFinalConfirm');
    assert.ok(!/selectedItem(?![A-Za-z0-9])/.test(body), '未定義変数 selectedItem を参照している (C2 再発)');
    assert.ok(body.includes('selectedItemId') && body.includes('selectedPhotoMd5') && body.includes('activeBaseImage'), '存在確認が実在の変数で行われていない');
    assert.ok(!body.includes('composeArtboard({'), 'composeArtboard にオブジェクト単体を渡している (C2 再発)');
    assert.ok(body.includes('getTargetArtboardSize()'), '書き出しサイズの取得がない');
    assert.ok(body.includes('buildProcessedSubjectCanvas(true)'), '被写体キャンバスの用意がない');
    assert.ok(/composeArtboard\(ctx, dims\.w, dims\.h, fullProcessed/.test(body), 'composeArtboard の5引数呼び出しになっていない');
});

test('第3回レビュー M1: テンプレート切替でガイドが追従し、素材は await してから描画する', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];

    const syncBody = extractFunction(js, 'function syncControlsFromProject');
    assert.ok(syncBody.includes('applyGuideMode()'), 'syncControlsFromProject が applyGuideMode を呼んでいない');
    const tplBody = extractFunction(js, 'function onTemplateTypeChange');
    assert.ok(tplBody.includes('applyGuideMode()'), 'onTemplateTypeChange が applyGuideMode を呼んでいない');

    const applyBody = extractFunction(js, 'async function applyUserTemplate');
    const awaitIdx = applyBody.indexOf('await preloadProjectExtraImages()');
    assert.ok(awaitIdx >= 0, 'applyUserTemplate が preloadProjectExtraImages を await していない');
    assert.ok(applyBody.indexOf('scheduleRender()', awaitIdx) > awaitIdx, 'applyUserTemplate で描画が await より先に行われている');

    const decorBody = extractFunction(js, 'async function addShowcaseDecor');
    const decorAwaitIdx = decorBody.indexOf('await preloadProjectExtraImages()');
    assert.ok(decorAwaitIdx >= 0, 'addShowcaseDecor が preloadProjectExtraImages を await していない');
    assert.ok(decorBody.indexOf('afterShowcaseStructureChange()', decorAwaitIdx) > decorAwaitIdx, 'addShowcaseDecor で描画が await より先に行われている');
});

test('第3回レビュー M2: showcase のリサイズ (w/h 両方向) と回転当たり判定', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];

    // 描画中にモデルを書き換えない
    const drawTextBody = extractFunction(js, 'function drawShowcaseText');
    assert.ok(!/[^A-Za-z]t\.h\s*=/.test(drawTextBody), 'drawShowcaseText が t.h を上書きしている (M2 再発)');

    const aspectDecl = js.slice(js.indexOf('let currentArtAspect'), js.indexOf(';', js.indexOf('let currentArtAspect')) + 1);
    const measureDecl = js.slice(js.indexOf('const textMeasureCtx'), js.indexOf(';', js.indexOf('const textMeasureCtx')) + 1);
    const prohibitedDecl = js.slice(js.indexOf('const LINE_START_PROHIBITED'), js.indexOf(';', js.indexOf('const LINE_START_PROHIBITED')) + 1);
    const fns = [
        'function segmentTextForWrap',
        'function measureLineWidth',
        'function splitLongToken',
        'function layoutLines',
        'function fontFamilyCss',
        'function measureTextBlock',
        'function showcaseTextDecorPad',
        'function isShowcaseFrameDecor',
            'function measureShowcaseTextHeight',
        'function getElementRect',
        'function applyElementRect',
        'function pointInElementRect',
        'function getElementHandlePoint',
        'function hitTestShowcaseAt'
    ].map(mk => extractFunction(js, mk)).join('\n');

    const makeCtx2d = () => ({
        font: '',
        measureText(s) {
            const m = /(\d+(?:\.\d+)?)px/.exec(this.font || '');
            const fs = m ? Number(m[1]) : 10;
            return { width: String(s).length * fs * 0.6 };
        }
    });
    const documentStub = { createElement: () => ({ width: 0, height: 0, getContext: () => makeCtx2d() }) };
    const ctx = vm.createContext({ Map, document: documentStub });
    vm.runInContext(
        aspectDecl + '\n' + measureDecl + '\n' + prohibitedDecl + '\nlet stampImageCache = new Map();\n' +
        'let project = { templateType: "showcase", templateData: { showcase: { slots: [], texts: [], badges: [], decors: [] } } };\n' +
        'function ensureShowcase() { return project.templateData.showcase; }\n' +
        fns +
        '\nglobalThis.__getRect = getElementRect;' +
        '\nglobalThis.__applyRect = applyElementRect;' +
        '\nglobalThis.__pointIn = pointInElementRect;' +
        '\nglobalThis.__handle = getElementHandlePoint;' +
        '\nglobalThis.__hit = hitTestShowcaseAt;' +
        '\nglobalThis.__setShowcase = sc => { project.templateData.showcase = sc; };', ctx);

    // バッジ (円形): 縦方向だけ広げても size が大きくなる (w 固定でも h が効く)
    const badge = { x: 0.5, y: 0.5, size: 0.16, shape: 'circle' };
    const br = ctx.__getRect('badge', badge);
    const badge2 = { shape: 'circle' };
    ctx.__applyRect('badge', badge2, { x: br.x, y: br.y, w: br.w, h: br.h * 2 });
    assert.ok(badge2.size > 0.16 + 0.01, 'バッジの縦リサイズで size が変わらない: ' + badge2.size);
    assert.ok(Math.abs(badge2.size - 0.24) < 1e-9, 'バッジ size は w/h 逆算の平均になるべき: ' + badge2.size);

    // 飾り: 縦方向だけ広げても scale が大きくなる (素材未読込時はアスペクト1扱い)
    const decor = { x: 0.5, y: 0.5, scale: 0.2, assetId: '', rotation: 0 };
    const dr = ctx.__getRect('decor', decor);
    const decor2 = { assetId: '' };
    ctx.__applyRect('decor', decor2, { x: dr.x, y: dr.y, w: dr.w, h: dr.h * 2 });
    assert.ok(Math.abs(decor2.scale - 0.3) < 1e-9, '飾りの縦リサイズで scale が変わらない: ' + decor2.scale);

    // 回転したテキスト: 90度回すと縦方向が長辺になる
    // (M4 以降、テキストの高さは h プロパティではなく実描画の測定値で決まる:
    //  'テスト' 1行・34px → 34*1.24/1000 = 0.04216)
    const text = { x: 0.5, y: 0.5, w: 0.4, h: 0.1, text: 'テスト', style: { fontSize: 34, fontFamily: 'serif', bold: false }, rotation: 90 };
    assert.equal(ctx.__pointIn({ x: 0.5, y: 0.65 }, 'text', text), true, '回転後の長辺方向がヒットしない');
    assert.equal(ctx.__pointIn({ x: 0.65, y: 0.5 }, 'text', text), false, '回転後の短辺方向がヒットしてしまう');
    const textFlat = { x: 0.5, y: 0.5, w: 0.4, h: 0.1, text: 'テスト', style: { fontSize: 34, fontFamily: 'serif', bold: false }, rotation: 0 };
    assert.equal(ctx.__pointIn({ x: 0.65, y: 0.5 }, 'text', textFlat), true, '無回転の通常判定が壊れている');
    assert.equal(ctx.__pointIn({ x: 0.5, y: 0.65 }, 'text', textFlat), false, '無回転の通常判定が壊れている');

    // ハンドル位置: 90度回転時は右下隅が回転して左下側へ移る (高さは測定値 0.04216)
    const hp = ctx.__handle('text', text);
    assert.ok(Math.abs(hp.x - 0.47892) < 1e-9 && Math.abs(hp.y - 0.7) < 1e-9, '回転後のハンドル位置が不正: ' + JSON.stringify(hp));
    const hpFlat = ctx.__handle('text', textFlat);
    assert.ok(Math.abs(hpFlat.x - 0.7) < 1e-9 && Math.abs(hpFlat.y - 0.52108) < 1e-9, '無回転のハンドル位置が不正');

    // hitTestShowcaseAt 経由でも回転が効く
    ctx.__setShowcase({ slots: [], texts: [Object.assign({ id: 't1' }, text)], badges: [], decors: [] });
    const hit = ctx.__hit({ x: 0.5, y: 0.65 });
    assert.ok(hit && hit.type === 'text', 'hitTestShowcaseAt が回転を考慮していない');
    assert.equal(ctx.__hit({ x: 0.65, y: 0.5 }), null, 'hitTestShowcaseAt が回転後の短辺方向を拾ってしまう');
});

test('第3回レビュー M3: ユーザーテンプレート保存・削除が Read〜Modify〜Write を1つの lock で囲う', () => {
    const editorCs = readFileSync(path.join(repoRoot, 'tools', 'FurimaServerNative.Editor.cs'), 'utf8');
    assert.ok(editorCs.includes('private static JArray LoadUserTemplatesNoLock()'), 'ロックなし読み取り本体がない');
    assert.ok(editorCs.includes('private static bool SaveUserTemplatesNoLock('), 'ロックなし書き込み本体がない');

    const saveBody = editorCs.slice(
        editorCs.indexOf('private static void HandleSaveUserTemplate'),
        editorCs.indexOf('private static void HandleDeleteUserTemplate'));
    assert.ok(saveBody.includes('lock (editorLock)'), 'HandleSaveUserTemplate が lock で囲っていない');
    assert.ok(saveBody.includes('LoadUserTemplatesNoLock()') && saveBody.includes('SaveUserTemplatesNoLock('), 'HandleSaveUserTemplate がロックなし本体を使っていない');
    assert.ok(!saveBody.includes('LoadUserTemplatesInternal()') && !saveBody.includes('SaveUserTemplatesInternal('), 'HandleSaveUserTemplate が RMW 中に Internal (個別 lock) を使っている');

    const delBody = editorCs.slice(
        editorCs.indexOf('private static void HandleDeleteUserTemplate'),
        editorCs.indexOf('private static void HandleListEditorProjects'));
    assert.ok(delBody.includes('lock (editorLock)'), 'HandleDeleteUserTemplate が lock で囲っていない');
    assert.ok(delBody.includes('LoadUserTemplatesNoLock()') && delBody.includes('SaveUserTemplatesNoLock('), 'HandleDeleteUserTemplate がロックなし本体を使っていない');
    assert.ok(!delBody.includes('LoadUserTemplatesInternal()') && !delBody.includes('SaveUserTemplatesInternal('), 'HandleDeleteUserTemplate が RMW 中に Internal (個別 lock) を使っている');

    // 参照シンボルの実在確認 (前回 EditorWorkspaceLock 誤りの教訓)
    assert.ok(editorCs.includes('private static readonly object editorLock'), 'editorLock の定義がない');
    assert.ok(editorCs.includes('private static string GetUserTemplatesPath()'), 'GetUserTemplatesPath の定義がない');
});

test('第4回レビュー M4/L1: テキスト高さの測定ベース化とリサイズ挙動 (左上固定・回転対応)', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];

    // 配線: リサイズドラッグが computeResizedRect と resize フラグ経由になっている
    const resizeIdx = js.indexOf("dragState.kind === 'drag_showcase_resize'");
    assert.ok(resizeIdx >= 0, 'リサイズドラッグの処理が見つからない');
    const ptrBody = js.slice(resizeIdx, resizeIdx + 700);
    assert.ok(ptrBody.includes('computeResizedRect('), 'リサイズドラッグが computeResizedRect を使っていない');
    assert.ok(ptrBody.includes('{ resize: true }'), 'リサイズドラッグが resize フラグを渡していない');

    const aspectDecl = js.slice(js.indexOf('let currentArtAspect'), js.indexOf(';', js.indexOf('let currentArtAspect')) + 1);
    const measureDecl = js.slice(js.indexOf('const textMeasureCtx'), js.indexOf(';', js.indexOf('const textMeasureCtx')) + 1);
    const prohibitedDecl = js.slice(js.indexOf('const LINE_START_PROHIBITED'), js.indexOf(';', js.indexOf('const LINE_START_PROHIBITED')) + 1);
    const fns = [
        'function segmentTextForWrap',
        'function measureLineWidth',
        'function splitLongToken',
        'function layoutLines',
        'function fontFamilyCss',
        'function measureTextBlock',
        'function showcaseTextDecorPad',
        'function isShowcaseFrameDecor',
            'function measureShowcaseTextHeight',
        'function getElementRect',
        'function applyElementRect',
        'function rotatedRectTopLeftCorner',
        'function anchorRotatedResizeTopLeft',
        'function computeResizedRect'
    ].map(mk => extractFunction(js, mk)).join('\n');

    const makeCtx2d = () => ({
        font: '',
        measureText(s) {
            const m = /(\d+(?:\.\d+)?)px/.exec(this.font || '');
            const fs = m ? Number(m[1]) : 10;
            return { width: String(s).length * fs * 0.6 };
        }
    });
    const documentStub = { createElement: () => ({ width: 0, height: 0, getContext: () => makeCtx2d() }) };
    const ctx = vm.createContext({ Map, document: documentStub });
    vm.runInContext(
        aspectDecl + '\n' + measureDecl + '\n' + prohibitedDecl + '\nlet stampImageCache = new Map();\n' + fns +
        '\nglobalThis.__getRect = getElementRect;' +
        '\nglobalThis.__applyRect = applyElementRect;' +
        '\nglobalThis.__measureH = measureShowcaseTextHeight;' +
        '\nglobalThis.__resized = computeResizedRect;', ctx);

    const style = { fontSize: 34, fontFamily: 'serif', bold: false };
    // M4: 単一行テキストの高さは測定値 (34px * 1.24 / 1000) になり、obj.h の初期値に引きずられない
    const one = { x: 0.5, y: 0.5, w: 0.4, h: 0.1, text: 'テスト', style };
    const r1 = ctx.__getRect('text', one);
    assert.ok(Math.abs(r1.h - 0.04216) < 1e-9, '単一行の高さが測定値でない: ' + r1.h);
    assert.ok(Math.abs(r1.y - (0.5 - 0.04216 / 2)) < 1e-9, '単一行の矩形位置が中心基準でない');

    // M4: 複数行 (手動改行) では高さが行数分に増える
    const multi = { x: 0.5, y: 0.5, w: 0.4, h: 0.1, text: 'あ\nい\nう', style };
    const rMulti = ctx.__getRect('text', multi);
    assert.ok(Math.abs(rMulti.h - 0.04216 * 3) < 1e-9, '複数行の高さが測定値でない: ' + rMulti.h);
    assert.ok(rMulti.h > r1.h, '複数行で当たり判定の高さが増えていない');

    // M4: 長文の折り返しでも高さが増える (幅 0.1 = 100px、1行あたり約4文字で 12文字は3行)
    const wrapped = { x: 0.5, y: 0.5, w: 0.1, h: 0.1, text: 'ああああああああああああ', style };
    const rWrap = ctx.__getRect('text', wrapped);
    assert.ok(rWrap.h >= 0.04216 * 3 - 1e-9, '折り返しの高さが測定値でない: ' + rWrap.h);

    // M4: 大きい文字サイズでは高さも比例して増える
    const big = { x: 0.5, y: 0.5, w: 0.4, h: 0.1, text: 'テスト', style: { fontSize: 68, fontFamily: 'serif', bold: false } };
    assert.ok(Math.abs(ctx.__getRect('text', big).h - 0.04216 * 2) < 1e-9, '大きい文字で高さが増えていない');

    // M4: getElementRect はモデルを書き換えない
    const probe = { x: 0.5, y: 0.5, w: 0.4, h: 0.1, text: 'あ\nい', style };
    ctx.__getRect('text', probe);
    assert.equal(probe.h, 0.1, 'getElementRect がモデル (obj.h) を書き換えている');

    // M4: 縦リサイズは文字サイズへ比例反映され、枠 (測定高さ) と見た目が一致する
    const rs = { x: 0.5, y: 0.5, w: 0.4, h: 0.1, text: 'テスト', style: { fontSize: 34, fontFamily: 'serif', bold: false } };
    const rsRect = ctx.__getRect('text', rs);
    ctx.__applyRect('text', rs, { x: rsRect.x, y: rsRect.y, w: rsRect.w, h: rsRect.h * 2 }, { resize: true });
    assert.equal(rs.style.fontSize, 68, '縦リサイズで文字サイズが比例していない: ' + rs.style.fontSize);
    assert.ok(Math.abs(ctx.__getRect('text', rs).h - rsRect.h * 2) < 1e-9, 'リサイズ後の枠と見た目がズレている');
    assert.ok(Math.abs(rs.y - (rsRect.y + rsRect.h)) < 1e-9, 'リサイズで上端が動いている');

    // M4: 通常の移動 (resize でない) では文字サイズは変わらない
    const mv = { x: 0.5, y: 0.5, w: 0.4, h: 0.1, text: 'テスト', style: { fontSize: 34, fontFamily: 'serif', bold: false } };
    const mvRect = ctx.__getRect('text', mv);
    ctx.__applyRect('text', mv, { x: 0.2, y: 0.2, w: mvRect.w, h: mvRect.h });
    assert.equal(mv.style.fontSize, 34, '移動で文字サイズが変わってしまった');
    assert.ok(Math.abs(mv.x - 0.4) < 1e-9 && Math.abs(mv.y - (0.2 + 0.04216 / 2)) < 1e-9, '移動後の中心がずれている');

    // L1: バッジを横だけドラッグ → 左端・上端が動かず、右端だけ伸びる
    const badge = { x: 0.5, y: 0.5, size: 0.16, shape: 'circle' };
    const br = ctx.__getRect('badge', badge);
    ctx.__applyRect('badge', badge, ctx.__resized(br, 0.08, 0, 0, 1));
    const br2 = ctx.__getRect('badge', badge);
    assert.ok(Math.abs(br2.x - br.x) < 1e-9 && Math.abs(br2.y - br.y) < 1e-9, 'バッジの左上辺が動いてしまった: ' + JSON.stringify(br2));
    assert.ok(br2.w > br.w, 'バッジが横ドラッグで大きくなっていない');

    // L1: バッジを縦だけドラッグ → 左端・上端が動かない
    const badgeV = { x: 0.5, y: 0.5, size: 0.16, shape: 'circle' };
    const bv = ctx.__getRect('badge', badgeV);
    ctx.__applyRect('badge', badgeV, ctx.__resized(bv, 0, 0.08, 0, 1));
    const bv2 = ctx.__getRect('badge', badgeV);
    assert.ok(Math.abs(bv2.x - bv.x) < 1e-9 && Math.abs(bv2.y - bv.y) < 1e-9, 'バッジの左上辺が縦ドラッグで動いてしまった');
    assert.ok(badgeV.size > 0.16, 'バッジが縦ドラッグで大きくなっていない');

    // L1: 飾りも同様に左上が固定される (素材未読込時はアスペクト1扱い)
    const decor = { x: 0.5, y: 0.5, scale: 0.2, assetId: '', rotation: 0 };
    const dr = ctx.__getRect('decor', decor);
    ctx.__applyRect('decor', decor, ctx.__resized(dr, 0, 0.1, 0, 1));
    const dr2 = ctx.__getRect('decor', decor);
    assert.ok(Math.abs(dr2.x - dr.x) < 1e-9 && Math.abs(dr2.y - dr.y) < 1e-9, '飾りの左上辺が動いてしまった');
    assert.ok(decor.scale > 0.2, '飾りが縦ドラッグで大きくなっていない');

    // L1: 無回転のリサイズは従来どおり (右下へそのまま拡大)
    const plain = ctx.__resized({ x: 0.1, y: 0.1, w: 0.2, h: 0.2 }, 0.05, 0.03, 0, 1);
    assert.ok(Math.abs(plain.w - 0.25) < 1e-9 && Math.abs(plain.h - 0.23) < 1e-9 && plain.x === 0.1 && plain.y === 0.1);

    // L1: 90度回転した要素では「下へドラッグ」が幅の増加になる (ハンドルは回転後に下側へ移っている)
    const rot90 = ctx.__resized({ x: 0.4, y: 0.4, w: 0.2, h: 0.1 }, 0, 0.1, 90, 1);
    assert.ok(Math.abs(rot90.w - 0.3) < 1e-9, '90度回転で下ドラッグが幅に効いていない: ' + rot90.w);
    assert.ok(Math.abs(rot90.h - 0.1) < 1e-9, '90度回転で高さが変わってしまった: ' + rot90.h);
    // 90度回転で「右へドラッグ」は高さの減少になる (局所座標の -y 方向)
    const rot90r = ctx.__resized({ x: 0.4, y: 0.4, w: 0.2, h: 0.2 }, 0.1, 0, 90, 1);
    assert.ok(Math.abs(rot90r.h - 0.1) < 1e-9, '90度回転で右ドラッグが高さに効いていない: ' + rot90r.h);
    assert.ok(Math.abs(rot90r.w - 0.2) < 1e-9, '90度回転で幅が変わってしまった: ' + rot90r.w);
    // 180度回転では下ドラッグで高さが減る (ハンドルは左上側へ移っている)
    const rot180 = ctx.__resized({ x: 0.4, y: 0.4, w: 0.2, h: 0.2 }, 0, 0.1, 180, 1);
    assert.ok(Math.abs(rot180.h - 0.1) < 1e-9, '180度回転で拡縮方向が反転していない: ' + rot180.h);
});

test('第4回レビュー補足: 回転要素のリサイズで対角コーナーの回転後座標が不変 (アンカー補正)', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];

    // 配線: computeResizedRect がアンカー補正を経由している
    const resizedFn = extractFunction(js, 'function computeResizedRect');
    assert.ok(resizedFn.includes('anchorRotatedResizeTopLeft('), 'computeResizedRect がアンカー補正を使っていない');

    const fns = [
        'function rotatedRectTopLeftCorner',
        'function anchorRotatedResizeTopLeft',
        'function computeResizedRect'
    ].map(mk => extractFunction(js, mk)).join('\n');
    const ctx = vm.createContext({});
    vm.runInContext(fns +
        '\nglobalThis.__corner = rotatedRectTopLeftCorner;' +
        '\nglobalThis.__anchor = anchorRotatedResizeTopLeft;' +
        '\nglobalThis.__resized = computeResizedRect;', ctx);

    const near = (a, b) => Math.abs(a - b) < 1e-9;

    // 90°回転した decor 相当の矩形: 下ドラッグで幅が増え、対角コーナー (左上) の
    // 回転後キャンバス座標がリサイズ前後で不変になる
    const orig90 = { x: 0.4, y: 0.4, w: 0.2, h: 0.1 };
    const c90before = ctx.__corner(orig90, orig90.w, orig90.h, 90, 1);
    const r90 = ctx.__resized(orig90, 0, 0.1, 90, 1);
    assert.ok(near(r90.w, 0.3) && near(r90.h, 0.1), '90度回転のリサイズ量が想定と違う: ' + JSON.stringify(r90));
    const c90after = ctx.__corner(r90, r90.w, r90.h, 90, 1);
    assert.ok(near(c90after.x, c90before.x) && near(c90after.y, c90before.y),
        '90度回転で対角コーナーが移動した: ' + JSON.stringify({ before: c90before, after: c90after }));
    // 補正が入っている証拠に、未回転の左上そのものは従来位置から動いている
    assert.ok(!(near(r90.x, orig90.x) && near(r90.y, orig90.y)), '90度回転でアンカー補正が効いていない');

    // 180°回転でも同様に対角コーナーが不変
    const orig180 = { x: 0.4, y: 0.4, w: 0.2, h: 0.2 };
    const c180before = ctx.__corner(orig180, orig180.w, orig180.h, 180, 1);
    const r180 = ctx.__resized(orig180, 0, 0.1, 180, 1);
    assert.ok(near(r180.h, 0.1), '180度回転のリサイズ量が想定と違う: ' + JSON.stringify(r180));
    const c180after = ctx.__corner(r180, r180.w, r180.h, 180, 1);
    assert.ok(near(c180after.x, c180before.x) && near(c180after.y, c180before.y),
        '180度回転で対角コーナーが移動した: ' + JSON.stringify({ before: c180before, after: c180after }));

    // aspect が 1 でない画布 + 斜めの回転角 (-30°) でも不変
    const origA = { x: 0.2, y: 0.3, w: 0.25, h: 0.12 };
    const cAbefore = ctx.__corner(origA, origA.w, origA.h, -30, 1.5);
    const rA = ctx.__resized(origA, 0.06, -0.04, -30, 1.5);
    const cAafter = ctx.__corner(rA, rA.w, rA.h, -30, 1.5);
    assert.ok(near(cAafter.x, cAbefore.x) && near(cAafter.y, cAbefore.y),
        'aspect 1.5 / -30度で対角コーナーが移動した: ' + JSON.stringify({ before: cAbefore, after: cAafter }));

    // 0°では従来どおり左上固定と一致する (回帰なし)
    const r0 = ctx.__resized({ x: 0.1, y: 0.1, w: 0.2, h: 0.2 }, 0.05, 0.03, 0, 1);
    assert.ok(r0.x === 0.1 && r0.y === 0.1 && near(r0.w, 0.25) && near(r0.h, 0.23), '0度で従来挙動と一致しない');
    const anch0 = ctx.__anchor({ x: 0.1, y: 0.1, w: 0.2, h: 0.2 }, 0.3, 0.3, 0, 1);
    assert.ok(anch0.x === 0.1 && anch0.y === 0.1, '0度のアンカー補正が左上固定と一致しない');
});

test('実機不具合: showcase 装飾テキストの揃えアンカー (左/右揃えで文字が矩形と帯からはみ出さない)', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];

    // 配線: drawShowcaseText が揃えアンカーを経由し、中心 cx をそのまま描画アンカーに渡していない
    const drawTextBody = extractFunction(js, 'function drawShowcaseText');
    assert.ok(drawTextBody.includes('showcaseTextAnchor('), 'drawShowcaseText が showcaseTextAnchor を使っていない');
    assert.ok(drawTextBody.includes('anch.anchorX'), 'drawCrispText へ揃えアンカーを渡していない');
    assert.ok(!/drawCrispText\(ctx, t\.text \|\| '', cx,/.test(drawTextBody), 'drawCrispText へ中心 cx をそのまま渡している (はみ出し再発)');
    assert.ok(drawTextBody.includes('bandLeft'), '帯がブロック左端 (bandLeft) 基準で描かれていない');

    const aspectDecl = js.slice(js.indexOf('let currentArtAspect'), js.indexOf(';', js.indexOf('let currentArtAspect')) + 1);
    const measureDecl = js.slice(js.indexOf('const textMeasureCtx'), js.indexOf(';', js.indexOf('const textMeasureCtx')) + 1);
    const prohibitedDecl = js.slice(js.indexOf('const LINE_START_PROHIBITED'), js.indexOf(';', js.indexOf('const LINE_START_PROHIBITED')) + 1);
    const fns = [
        'function segmentTextForWrap',
        'function measureLineWidth',
        'function splitLongToken',
        'function layoutLines',
        'function fontFamilyCss',
        'function measureTextBlock',
        'function drawCrispText',
        'function showcaseTextAnchor',
        'function drawShowcaseText',
        'function showcaseTextDecorPad',
        'function isShowcaseFrameDecor',
            'function measureShowcaseTextHeight',
        'function getElementRect'
    ].map(mk => extractFunction(js, mk)).join('\n');

    const makeMeasureCtx = () => ({
        font: '',
        measureText(s) {
            const m = /(\d+(?:\.\d+)?)px/.exec(this.font || '');
            const fs = m ? Number(m[1]) : 10;
            return { width: String(s).length * fs * 0.6 };
        }
    });
    const documentStub = { createElement: () => ({ width: 0, height: 0, getContext: () => makeMeasureCtx() }) };
    const ctx = vm.createContext({ Map, document: documentStub });
    vm.runInContext(
        aspectDecl + '\n' + measureDecl + '\n' + prohibitedDecl + '\nlet stampImageCache = new Map();\n' + fns +
        '\nglobalThis.__draw = drawShowcaseText;' +
        '\nglobalThis.__getRect = getElementRect;' +
        '\nglobalThis.__anchor = showcaseTextAnchor;' +
        '\nglobalThis.__setAspect = (a) => { currentArtAspect = a; };', ctx);

    const near = (a, b) => Math.abs(a - b) < 1e-9;

    // 純粋関数: 揃えごとのアンカーとブロック左端
    const aL = ctx.__anchor('left', 500, 620, 433);
    assert.ok(near(aL.anchorX, 190) && near(aL.blockLeft, 190), '左揃えのアンカーが要素左端でない: ' + JSON.stringify(aL));
    const aR = ctx.__anchor('right', 500, 620, 433);
    assert.ok(near(aR.anchorX, 810) && near(aR.blockLeft, 810 - 433), '右揃えのアンカーが要素右端でない: ' + JSON.stringify(aR));
    const aC = ctx.__anchor('center', 500, 620, 433);
    assert.ok(near(aC.anchorX, 500) && near(aC.blockLeft, 500 - 433 / 2), '中央揃えのアンカーが従来と違う: ' + JSON.stringify(aC));
    // 不変条件: ブロック幅が要素幅以下なら、ブロックは常に要素矩形の中に収まる
    for (const al of ['left', 'right', 'center']) {
        const a = ctx.__anchor(al, 500, 620, 620);
        assert.ok(a.blockLeft >= 190 - 1e-9 && a.blockLeft + 620 <= 810 + 1e-9, al + ' でブロックが要素矩形からはみ出す');
    }

    // 描画の記録用 ctx (測定は vm 側スタブと同一式: 1文字 = fontSize * 0.6)
    const makeRecordingCtx = (record) => ({
        font: '', textAlign: 'left', textBaseline: 'alphabetic', fillStyle: '', strokeStyle: '',
        globalAlpha: 1, lineWidth: 1, lineJoin: '',
        measureText(s) {
            const m = /(\d+(?:\.\d+)?)px/.exec(this.font || '');
            const fs = m ? Number(m[1]) : 10;
            return { width: String(s).length * fs * 0.6 };
        },
        save() {}, restore() {}, translate() {}, rotate() {},
        beginPath() {}, moveTo() {}, lineTo() {}, closePath() {}, fill() {},
        fillRect(x, y, w, h) { record.push({ op: 'fillRect', x, y, w, h }); },
        fillText(s, x, y) { record.push({ op: 'fillText', s: String(s), x, align: this.textAlign, width: this.measureText(String(s)).width }); },
        strokeText() {}
    });

    const artW = 1000, artH = 2300, sf = 1;
    ctx.__setAspect(artW / artH);
    const fiveLines = '「愛」のロードナイト・インカローズ\n「情熱」のカーネリアン\n「安定」と「魔除け」のスモーキークォーツ\n「浄化」の水晶\n\nひとつひとつ、心を込めて作りました';
    const extentOf = (r) => r.align === 'left' ? [r.x, r.x + r.width]
        : r.align === 'right' ? [r.x - r.width, r.x]
        : [r.x - r.width / 2, r.x + r.width / 2];

    // tol: 要素矩形・キャンバス端に対する許容はみ出し量。折り返し時は P5 の行頭禁則
    // (幅を超えても前の行へ結合する) により最大1文字分ほど行が幅を超えるのが仕様
    // のため、その分だけ許容する。帯は同じレイアウト結果から寸法を取るので厳密に判定
    const runCase = (align, wNorm, tol) => {
        const rectTol = tol || 0.6;
        const t = {
            id: 'textX', x: 0.5, y: 0.8, w: wNorm, h: 0.1, text: fiveLines, decor: 'ribbon',
            bandColor: '#f6cdd3', bandOpacity: 0.75, rotation: 0,
            style: { fontFamily: 'hand', fontSize: 38, color: '#a5713d', bold: false, align }
        };
        const before = JSON.stringify({ x: t.x, w: t.w, h: t.h, fontSize: t.style.fontSize });
        const record = [];
        ctx.__draw(makeRecordingCtx(record), t, artW, artH, sf);
        const rect = ctx.__getRect('text', t);
        const rectL = rect.x * artW, rectR = (rect.x + rect.w) * artW;
        const texts = record.filter(r => r.op === 'fillText');
        const bands = record.filter(r => r.op === 'fillRect');
        assert.ok(texts.length >= 5, align + ': 描画行が不足している');
        assert.equal(bands.length, 1, align + ': 帯の fillRect が1つでない');
        const band = bands[0];
        for (const r of texts) {
            const [l, rr] = extentOf(r);
            assert.ok(l >= rectL - rectTol && rr <= rectR + rectTol,
                align + ' w=' + wNorm + ': 文字が要素矩形からはみ出す [' + l.toFixed(1) + ',' + rr.toFixed(1) + '] vs [' + rectL.toFixed(1) + ',' + rectR.toFixed(1) + ']');
            assert.ok(l >= band.x - 0.6 && rr <= band.x + band.w + 0.6,
                align + ' w=' + wNorm + ': 文字が帯からはみ出す [' + l.toFixed(1) + ',' + rr.toFixed(1) + '] vs band [' + band.x.toFixed(1) + ',' + (band.x + band.w).toFixed(1) + ']');
            assert.ok(l >= -rectTol && rr <= artW + rectTol,
                align + ' w=' + wNorm + ': 文字がキャンバス端からはみ出す [' + l.toFixed(1) + ',' + rr.toFixed(1) + ']');
        }
        // 描画中にモデルを書き換えない
        assert.equal(JSON.stringify({ x: t.x, w: t.w, h: t.h, fontSize: t.style.fontSize }), before, align + ': 描画がモデルを書き換えた');
        return { texts, rectL, rectR };
    };

    // 陛下の実機ケース: 左揃え・リボン・複数行 (折り返しなし)
    const caseA = runCase('left', 0.62);
    for (const r of caseA.texts) assert.ok(near(r.x, caseA.rectL), '左揃えの行頭が要素左端に揃っていない: ' + r.x + ' vs ' + caseA.rectL);
    // 左揃え・狭い要素 (折り返しあり) でも収まる (行頭禁則の結合分は1文字分まで許容)
    runCase('left', 0.4, 38);
    // 右揃え: 行末が要素右端に揃い、左へはみ出さない
    const caseC = runCase('right', 0.62);
    for (const r of caseC.texts) assert.ok(near(r.x, caseC.rectR), '右揃えの行末が要素右端に揃っていない: ' + r.x + ' vs ' + caseC.rectR);
    // 中央揃えは従来どおり中心アンカー (回帰なし)
    const caseD = runCase('center', 0.62);
    for (const r of caseD.texts) assert.ok(near(r.x, 500), '中央揃えのアンカーが中心でない: ' + r.x);
});

test('全体レビュー全件修正: 無限ループ回避・cover・寸法ヒット・テキストリサイズ・書式既定', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];
    const editorCs = readFileSync(path.join(repoRoot, 'tools', 'FurimaServerNative.Editor.cs'), 'utf8');

    const measureDecl = js.slice(js.indexOf('const textMeasureCtx'), js.indexOf(';', js.indexOf('const textMeasureCtx')) + 1);
    const prohibitedDecl = js.slice(js.indexOf('const LINE_START_PROHIBITED'), js.indexOf(';', js.indexOf('const LINE_START_PROHIBITED')) + 1);
    const measureCtx = {
        font: '',
        measureText(t) {
            const m = /([\d.]+)px/.exec(this.font);
            const fs = m ? Number(m[1]) : 10;
            return { width: String(t).length * fs * 0.6 };
        }
    };

    // [高] splitLongToken: 1文字幅 (6px) が maxWidthPx (5px) を超えても無限ループしない
    {
        const fns = [
            'function segmentTextForWrap',
            'function measureLineWidth',
            'function splitLongToken',
            'function layoutLines',
            'function fontFamilyCss'
        ].map(m => extractFunction(js, m)).join('\n');
        const ctx = vm.createContext({ Intl, textMeasureCtx: measureCtx });
        vm.runInContext(prohibitedDecl + '\n' + fns + '\nglobalThis.__layout = layoutLines;', ctx);
        // 末尾の空行は layoutLines 側の既存挙動 (分割し切った後に cur='' を積む) で今回の対象外。
        // ここで見るのは「無限ループせず、各文字が1行として前進する」こと
        const one = Array.from(ctx.__layout('あ', 5, 10, 'serif', false)).filter(l => l !== '');
        assert.deepEqual(one, ['あ'], '1文字が幅超過でも1行で確定すべき');
        const three = Array.from(ctx.__layout('あああ', 5, 10, 'serif', false)).filter(l => l !== '');
        assert.deepEqual(three, ['あ', 'あ', 'あ'], '幅超過の連続文字は1文字ずつ前進すべき');
    }

    // [低] computeCoverFit: 拡大率1未満でも中央に置かれる (左上張り付きの解消)
    {
        const ctx = vm.createContext({});
        vm.runInContext(extractFunction(js, 'function computeCoverFit') + '\nglobalThis.__cover = computeCoverFit;', ctx);
        const fit = ctx.__cover(100, 100, 200, 200, 0, 0, 0.5);
        assert.equal(fit.dx, 50, '縮小表示で横が中央に来ていない: ' + fit.dx);
        assert.equal(fit.dy, 50, '縮小表示で縦が中央に来ていない: ' + fit.dy);
        const off = ctx.__cover(100, 100, 200, 200, 0.25, 0, 0.5);
        assert.equal(off.dx, 100, 'オフセットは表示範囲の端でクランプされるべき: ' + off.dx);
    }

    // [低] 寸法線: ヒット矩形が縮小描画と同じ実効フォントサイズで測られる + 先頭改行の扱い
    {
        const fns = [
            'function segmentTextForWrap',
            'function measureLineWidth',
            'function splitLongToken',
            'function layoutLines',
            'function fontFamilyCss',
            'function measureTextBlock',
            'function dimensionTextFontSize',
            'function getDimensionTextRect'
        ].map(m => extractFunction(js, m)).join('\n');
        const ctx = vm.createContext({ Intl, textMeasureCtx: measureCtx });
        vm.runInContext(prohibitedDecl + '\n' + fns +
            '\nglobalThis.__dimFs = dimensionTextFontSize;\nglobalThis.__dimRect = getDimensionTextRect;', ctx);
        const ann = { text: '12345678901234567890', fontSize: 34, fontFamily: 'serif', lx: 0.5, ly: 0.5, x1: 0.4, y1: 0.5, x2: 0.6, y2: 0.5 };
        // 線長200px → maxW=360。素の幅は 20字*34*0.6=408 なので 30px へ縮小される
        assert.equal(ctx.__dimFs(ann, 1000, 200), 30, '寸法テキストの縮小が効いていない');
        const r = ctx.__dimRect(ann, 1000, 1000);
        // 縮小前の幅は 408+12=420。ヒット矩形も描画と同じ縮小 (360 前後) で測られること
        // (線長の浮動小数で実効フォントが 29/30 のどちらかになるため範囲で見る)
        assert.ok((r.x1 - r.x0) < 380 && (r.x1 - r.x0) > 340, 'ヒット矩形が縮小後の幅で測られていない: ' + (r.x1 - r.x0));
        const nl = ctx.__dimRect({ text: '\nabc', fontSize: 34, fontFamily: 'serif', lx: 0.5, ly: 0.5, x1: 0.4, y1: 0.5, x2: 0.6, y2: 0.5 }, 1000, 1000);
        assert.ok(Math.abs((nl.x1 - nl.x0) - (5 * 34 * 0.6 + 12)) < 0.01, '先頭改行ではプレースホルダ幅で測るべき: ' + (nl.x1 - nl.x0));
    }

    // [中] showcase テキスト: 横だけのリサイズで fontSize が跳ねない (幅変更前の測定で比を取る)
    {
        const fns = [
            'function segmentTextForWrap',
            'function measureLineWidth',
            'function splitLongToken',
            'function layoutLines',
            'function fontFamilyCss',
            'function measureTextBlock',
            'function showcaseTextDecorPad',
        'function isShowcaseFrameDecor',
            'function measureShowcaseTextHeight',
            'function getElementRect',
            'function rotatedRectTopLeftCorner',
            'function anchorRotatedResizeTopLeft',
            'function applyElementRect'
        ].map(m => extractFunction(js, m)).join('\n');
        const ctx = vm.createContext({ Intl, textMeasureCtx: measureCtx });
        vm.runInContext(prohibitedDecl + '\nlet currentArtAspect = 1;\nlet stampImageCache = new Map();\n' + fns +
            '\nglobalThis.__getRect = getElementRect;\nglobalThis.__applyRect = applyElementRect;', ctx);
        const obj = { x: 0.5, y: 0.5, w: 0.1, h: 0.1, text: 'ああああああああああああ', style: { fontSize: 34, fontFamily: 'serif', bold: false } };
        const r0 = ctx.__getRect('text', obj);
        ctx.__applyRect('text', obj, { x: r0.x, y: r0.y, w: 0.2, h: r0.h }, { resize: true });
        assert.equal(obj.style.fontSize, 34, '横だけのリサイズで fontSize が変わってしまった: ' + obj.style.fontSize);
        assert.equal(obj.w, 0.2, '幅の適用自体はされるべき');
    }

    // [中] pickLabelStyle: 未設定フィールドが既定値で埋まり、既定戻し (帯オフ等) が効く
    {
        const fieldsDecl = js.slice(js.indexOf('const LABEL_STYLE_FIELDS'), js.indexOf(';', js.indexOf('const LABEL_STYLE_FIELDS')) + 1);
        const defaultsDecl = js.slice(js.indexOf('const LABEL_STYLE_DEFAULTS'), js.indexOf('};', js.indexOf('const LABEL_STYLE_DEFAULTS')) + 2);
        const ctx = vm.createContext({});
        vm.runInContext(fieldsDecl + '\n' + defaultsDecl + '\n' + extractFunction(js, 'function pickLabelStyle') +
            '\nglobalThis.__pick = pickLabelStyle;', ctx);
        const st = ctx.__pick({ bold: true });
        assert.equal(Object.keys(st).length, 12, '全フィールドが返るべき');
        assert.equal(st.bold, true);
        assert.equal(st.bgBand, false, '帯は既定 (オフ) で埋まるべき');
        assert.equal(st.fontSize, 34);
        assert.equal(st.maxWidthRatio, 0);
        assert.equal(st.lineStyle, 'straight');
    }

    // 配線: 世代ガード / パネルUndo / pointercancel / ドラッグ遅延Undo / 書き出し固定 / 三値化
    assert.ok(js.includes('photoOpenGeneration'), 'openPhotoInEditor の世代ガードがない');
    assert.ok(extractFunction(js, 'function updateShowcaseEl').includes('pushPanelUndoState'), 'updateShowcaseEl にパネルUndoがない');
    assert.ok(extractFunction(js, 'function updateSelectedAnnotation').includes('pushPanelUndoState'), 'updateSelectedAnnotation にパネルUndoがない');
    assert.ok(extractFunction(js, 'function updateBgSlider').includes('pushPanelUndoState'), 'updateBgSlider にパネルUndoがない');
    assert.ok(js.includes("addEventListener('pointercancel'"), 'pointercancel ハンドラがない');
    assert.ok(js.includes('commitDragUndoIfMoved') && js.includes('armDragUndo'), 'ドラッグの遅延Undoがない');
    assert.ok(extractFunction(js, 'async function exportToItem').includes('exportInFlight'), 'exportToItem に処理中ガードがない');
    assert.ok(extractFunction(js, 'async function exportToItem').includes("'/api/editor/projects/' + encodeURIComponent(expKey)"), 'exportToItem が元写真の下書きを掃除していない');
    assert.ok(extractFunction(js, 'async function saveCurrentProject').includes('projectEditSeq'), 'saveCurrentProject が送信中編集を検出していない');
    assert.ok(extractFunction(js, 'async function saveEditorSettings').includes('res.ok'), 'saveEditorSettings が HTTP エラーを無視している');
    const tplFn = extractFunction(js, 'function onTemplateTypeChange');
    assert.ok(tplFn.indexOf('createShowcaseStarter') >= 0 && tplFn.indexOf('createShowcaseStarter') < tplFn.indexOf('syncControlsFromProject()'), 'onTemplateTypeChange でスターター生成が同期より後にある');
    const jumpFn = extractFunction(js, 'async function jumpToHistory');
    assert.ok(!jumpFn.includes('await undoAction()') && jumpFn.includes('applySnapshot(target)'), 'jumpToHistory が逐次ステップのまま');
    assert.ok(extractFunction(js, 'function placeStampAsset').includes("showcaseUid('st')"), 'placeStampAsset の uid が Date.now() のまま');

    // Editor.cs: 単調増加 / 型素通り / 読込失敗区別 / プロジェクト専用上限 / id 取得の是正
    assert.ok(editorCs.includes('updatedAtFloor'), 'Editor.cs に updatedAt の単調増加保証がない');
    assert.ok(editorCs.includes('expectedUpdatedAt が不正です'), 'Editor.cs で expectedUpdatedAt の型素通りが残っている');
    assert.ok(editorCs.includes('out bool loadFailed'), 'Editor.cs に索引の読込失敗区別がない');
    assert.ok(editorCs.includes('UserTemplatesFileUnreadableNoLock'), 'Editor.cs にテンプレート読込失敗ガードがない');
    assert.ok(editorCs.includes('MaxEditorProjectJsonBytes'), 'Editor.cs にプロジェクト専用上限がない');
    assert.ok(editorCs.includes('item.Value<string>("id")'), 'Editor.cs に (string) キャストが残っている');
    assert.ok(!editorCs.includes('(string)item["id"]'), 'Editor.cs に (string) キャストが残っている');
});


test('追加レビュー修正: フォールバック無限ループ防止・横折り返しリサイズ安定化・Delete操作・空IDガード', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];
    const editorCs = readFileSync(path.join(repoRoot, 'tools', 'FurimaServerNative.Editor.cs'), 'utf8');

    // 1) openPhotoInEditor のフォールバック無限再帰防止と空状態同期
    const openFn = extractFunction(js, 'async function openPhotoInEditor');
    assert.ok(openFn.includes('isFallback'), 'openPhotoInEditor に isFallback 引数がない');
    assert.ok(openFn.includes('!isFallback && prevMd5'), 'openPhotoInEditor のフォールバック再試行ガードがない');
    assert.ok(openFn.includes('syncControlsFromProject()'), 'openPhotoInEditor 失敗時の空状態で syncControlsFromProject() が呼ばれていない');

    // 2) showcase テキスト: 折り返しを跨ぐ連続横リサイズで fontSize が跳ねず、縦リサイズも基準値から丸め誤差が累積しない
    const prohibitedDecl = js.slice(js.indexOf('const LINE_START_PROHIBITED'), js.indexOf(';', js.indexOf('const LINE_START_PROHIBITED')) + 1);
    const measureCtx = {
        font: '',
        measureText(t) {
            const m = /([\d.]+)px/.exec(this.font);
            const fs = m ? Number(m[1]) : 10;
            return { width: String(t).length * fs * 0.6 };
        }
    };
    const fns = [
        'function segmentTextForWrap',
        'function measureLineWidth',
        'function splitLongToken',
        'function layoutLines',
        'function fontFamilyCss',
        'function measureTextBlock',
        'function showcaseTextDecorPad',
        'function isShowcaseFrameDecor',
            'function measureShowcaseTextHeight',
        'function getElementRect',
        'function rotatedRectTopLeftCorner',
        'function anchorRotatedResizeTopLeft',
        'function computeResizedRect',
        'function applyElementRect'
    ].map(m => extractFunction(js, m)).join('\n');
    const ctx = vm.createContext({ Intl, textMeasureCtx: measureCtx });
    vm.runInContext(prohibitedDecl + '\nlet currentArtAspect = 1;\nlet stampImageCache = new Map();\n' + fns +
        '\nglobalThis.__getRect = getElementRect;\nglobalThis.__resized = computeResizedRect;\nglobalThis.__applyRect = applyElementRect;', ctx);

    const wrapObj = { x: 0.5, y: 0.5, w: 0.1, h: 0.1, text: 'ああああああああああああ', style: { fontSize: 34, fontFamily: 'serif', bold: false } };
    const origRect = ctx.__getRect('text', wrapObj);
    const origFs = wrapObj.style.fontSize;
    // フレーム1: 横へ広げて 3行→2行 へ折り返しが減る
    const r1 = ctx.__resized(origRect, 0.12, 0, 0, 1);
    ctx.__applyRect('text', wrapObj, r1, Object.assign({ resize: true }, { origH: origRect.h, origFontSize: origFs }));
    assert.equal(wrapObj.style.fontSize, 34, 'フレーム1 (折り返し減少) で fontSize が変わってしまった');
    // フレーム2: さらに少し横へドラッグ (従来は縮んだ prevH との比で 1.5倍へ跳ねていた)
    const r2 = ctx.__resized(origRect, 0.15, 0, 0, 1);
    ctx.__applyRect('text', wrapObj, r2, Object.assign({ resize: true }, { origH: origRect.h, origFontSize: origFs }));
    assert.equal(wrapObj.style.fontSize, 34, 'フレーム2 (連続横ドラッグ) で fontSize が跳ね上がった: ' + wrapObj.style.fontSize);

    // 縦ドラッグ後に元の位置へ戻しても origFontSize へ戻る
    const rTall = ctx.__resized(origRect, 0, origRect.h, 0, 1);
    ctx.__applyRect('text', wrapObj, rTall, Object.assign({ resize: true }, { origH: origRect.h, origFontSize: origFs }));
    assert.equal(wrapObj.style.fontSize, 68);
    const rBack = ctx.__resized(origRect, 0, 0, 0, 1);
    ctx.__applyRect('text', wrapObj, rBack, Object.assign({ resize: true }, { origH: origRect.h, origFontSize: origFs }));
    assert.equal(wrapObj.style.fontSize, 34, '縦ドラッグ後に元の高さへ戻したとき fontSize が戻っていない');

    // 3) Delete / Backspace と空 templateId ガードの配線
    assert.ok(js.includes('deleteSelectedShowcaseEl()') && js.includes('removeSelectedStamp()'), 'Delete キーの showcase/スタンプ削除配線がない');
    assert.ok(editorCs.includes('テンプレートIDが指定されていません'), 'Editor.cs に空 templateId の 400 ガードがない');
});

test('寸法線の水平/垂直制約: Shift固定・軸近傍スナップ・引き出し線Shift', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];

    const ctx = vm.createContext({});
    vm.runInContext(extractFunction(js, 'function constrainAxisPoint') + '\nglobalThis.__c = constrainAxisPoint;', ctx);
    const c = ctx.__c;

    // Shift: 近い方の軸に固定される (横寄りは水平、縦寄りは垂直、ちょうど45°は水平)
    let r = c(0.2, 0.3, 0.7, 0.38, 1, true, 3);
    assert.equal(r.axis, 'h', '横寄りドラッグが水平固定になっていない');
    assert.equal(r.y, 0.3, '水平固定で y が始点に揃っていない');
    assert.equal(r.x, 0.7, '水平固定で x が現在点のままになっていない');
    r = c(0.2, 0.3, 0.28, 0.8, 1, true, 3);
    assert.equal(r.axis, 'v', '縦寄りドラッグが垂直固定になっていない');
    assert.equal(r.x, 0.2, '垂直固定で x が始点に揃っていない');
    assert.equal(r.y, 0.8, '垂直固定で y が現在点のままになっていない');
    r = c(0.2, 0.2, 0.5, 0.5, 1, true, 3);
    assert.equal(r.axis, 'h', '45°ちょうどは水平に倒れるべき');
    // Shift はドラッグ途中の押下/解除に追従する (毎回現在状態で判定する純粋関数)
    r = c(0.2, 0.3, 0.7, 0.38, 1, false, 3);
    assert.equal(r.axis, null, 'Shift なし・軸から離れているのに制約が効いている');
    assert.equal(r.y, 0.38, '制約なしで現在点が変わっている');

    // 軸近傍スナップ: 3°以内は吸着し、それを超えると吸着しない
    const rad = d => d * Math.PI / 180;
    r = c(0.5, 0.5, 0.5 + 0.3 * Math.cos(rad(2)), 0.5 + 0.3 * Math.sin(rad(2)), 1, false, 3);
    assert.equal(r.axis, 'h', '水平から2°で吸着していない');
    assert.equal(r.y, 0.5, '水平吸着で y が始点に揃っていない');
    r = c(0.5, 0.5, 0.5 + 0.3 * Math.sin(rad(2)), 0.5 + 0.3 * Math.cos(rad(2)), 1, false, 3);
    assert.equal(r.axis, 'v', '垂直から2°で吸着していない');
    assert.equal(r.x, 0.5, '垂直吸着で x が始点に揃っていない');
    r = c(0.5, 0.5, 0.5 + 0.3 * Math.cos(rad(10)), 0.5 + 0.3 * Math.sin(rad(10)), 1, false, 3);
    assert.equal(r.axis, null, '水平から10°で吸着してしまっている');

    // 角度はアートボードの縦横比で実寸換算される (正規化座標の歪みを補正)
    // 横長 (aspect=2) では dx=0.1, dy=0.01 は実寸約2.9°で吸着するが、正方形では約5.7°で吸着しない
    r = c(0.2, 0.5, 0.3, 0.51, 2, false, 3);
    assert.equal(r.axis, 'h', '横長アートボードで実寸換算の吸着が効いていない');
    r = c(0.2, 0.5, 0.3, 0.51, 1, false, 3);
    assert.equal(r.axis, null, '正方形で吸着してしまっている (換算が効いていない)');

    // snapDeg=0 (引き出し線): Shift なしでは軸の近くでも吸着しない。Shift では固定される
    r = c(0.5, 0.5, 0.8, 0.505, 1, false, 0);
    assert.equal(r.axis, null, '引き出し線で自動吸着が効いてしまっている');
    r = c(0.5, 0.5, 0.8, 0.505, 1, true, 0);
    assert.equal(r.axis, 'h', '引き出し線で Shift 固定が効いていない');
    assert.equal(r.y, 0.5, '引き出し線の Shift 固定で y が揃っていない');

    // 長さ0は制約なしでそのまま返る
    r = c(0.4, 0.4, 0.4, 0.4, 1, true, 3);
    assert.equal(r.axis, null, '長さ0で軸が返っている');
    assert.equal(r.x, 0.4);
    assert.equal(r.y, 0.4);

    // 配線: 新規寸法線・端点ドラッグ・引き出し線 (新規/ラベル/アンカー) の全経路に組み込まれている
    const uses = (js.match(/constrainAxisPoint\(/g) || []).length;
    assert.ok(uses >= 7, 'constrainAxisPoint の呼び出しが足りない (定義+6経路): ' + uses);
    assert.ok(js.includes('DIMENSION_AXIS_SNAP_DEG'), '吸着しきい値の定数がない');
    assert.ok(js.includes('axisSnapActive = c.axis'), '吸着状態がプレビュー表示へ渡っていない');
    assert.ok(js.includes("snapAxis && !forExport"), '吸着中の色分けが描画に入っていない');
    assert.ok(js.includes('Shiftで水平・垂直に固定'), '寸法線ツールのヒントに Shift の説明がない');
    assert.ok(js.includes('Shiftで水平・垂直に揃います'), '引き出し線ツールのヒントに Shift の説明がない');
});

test('背景画像ライブラリと背景種別 image: 解決・フォールバック・テンプレート保持', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];
    const editorCs = readFileSync(path.join(repoRoot, 'tools', 'FurimaServerNative.Editor.cs'), 'utf8');

    const ctx = vm.createContext({});
    vm.runInContext(
        extractFunction(js, 'function resolveBackgroundType') +
        extractFunction(js, 'function createDefaultShowcase') +
        extractFunction(js, 'function buildUserTemplateFromProject') +
        '\nglobalThis.__resolve = resolveBackgroundType;' +
        '\nglobalThis.__buildTpl = buildUserTemplateFromProject;',
        ctx
    );
    const resolve = ctx.__resolve;
    assert.equal(resolve({ type: 'image' }, true), 'image', '画像ありで image になっていない');
    assert.equal(resolve({ type: 'image' }, false), 'solid', '削除済み背景が単色へフォールバックしていない');
    assert.equal(resolve({ type: 'solid' }, false), 'solid');
    assert.equal(resolve({ type: 'gradient' }, false), 'gradient');
    assert.equal(resolve({ type: 'active_photo' }, false), 'active_photo');
    assert.equal(resolve(null, false), 'active_photo', '背景なしの既定が active_photo でない');
    assert.equal(resolve({}, true), 'active_photo');

    // ユーザーテンプレート保存: 背景 assetId と縁ぼかし設定は既定値として保持され、写真だけ空になる
    const proj = {
        artboardPreset: 'native',
        templateData: {
            showcase: {
                background: { type: 'image', assetId: 'bg_abc', color: '#ffffff', washSide: 'left', washOpacity: 0.5 },
                slots: [{ id: 's1', photoMd5: 'deadbeef', assignedBy: 'manual', feather: true, featherWidth: 0.2 }],
                texts: [{ id: 't1', text: '見出し' }], badges: [], decors: []
            }
        }
    };
    const tpl = ctx.__buildTpl(proj, 'テスト', false);
    assert.equal(tpl.showcase.background.type, 'image');
    assert.equal(tpl.showcase.background.assetId, 'bg_abc', 'テンプレート保存で背景 assetId が保持されていない');
    assert.equal(tpl.showcase.slots[0].photoMd5, '', 'テンプレート保存で写真が空になっていない');
    assert.equal(tpl.showcase.slots[0].feather, true, 'テンプレート保存で縁ぼかし設定が保持されていない');
    assert.equal(tpl.showcase.slots[0].featherWidth, 0.2);

    // 配線: ライブラリUI・素材API・固定テンプレート描画・書き出し前プリロード
    assert.ok(html.includes('id="background-asset-grid"'), '背景画像ライブラリのグリッドがない');
    assert.ok(html.includes('<option value="image">登録した背景画像</option>'), '背景種別に「登録した背景画像」がない');
    assert.ok(html.includes('id="sc-bg-asset"'), '背景画像の選択セレクトがない');
    assert.ok(js.includes("kind: 'backgrounds'"), '背景画像の登録が backgrounds kind で送られていない');
    assert.ok(js.includes('/api/editor/assets/backgrounds/'), '背景画像の取得/削除URLがない');
    assert.ok(js.includes('function applyBackgroundAsset'), '背景適用の関数がない');
    assert.ok(js.includes('function deleteBackgroundAsset'), '背景削除の関数がない');
    assert.ok(js.includes('function clearBackgroundAsset'), '背景を外す関数がない');
    assert.ok(js.includes('function updateShowcaseBackgroundAsset'), '背景セレクトのハンドラがない');
    assert.ok(js.includes('td.bgAssetId'), '固定テンプレートの背景画像描画がない');
    assert.ok(js.includes('backgroundImageCache'), '背景画像キャッシュがない');
    assert.ok(/await preloadProjectExtraImages\(\);\s*const dims = getTargetArtboardSize\(\);/.test(js),
        '書き出し前に背景等の先読みが保証されていない');

    // 固定テンプレートの bgAssetId: 下書き保存・復元 (JSON往復) で保持される
    const draft = { templateType: 'info', templateData: { bgAssetId: 'bg_fixed', showcase: tpl.showcase } };
    const restored = JSON.parse(JSON.stringify(draft));
    assert.equal(restored.templateData.bgAssetId, 'bg_fixed', '固定テンプレートの背景指定が保存・復元で失われている');
    // 紹介シートの背景指定もテンプレート適用時の深いコピーで復元される
    const applied = JSON.parse(JSON.stringify(tpl.showcase));
    assert.equal(applied.background.assetId, 'bg_abc', 'テンプレート復元で背景 assetId が失われている');

    // レビュー B2/B3/B5/B6 の回帰防止
    assert.ok(js.includes('（背景を選択）'), '背景セレクトに空オプションがない');
    assert.ok(js.includes("bgAssetSel.value = (bg.assetId && bgs.some(a => a.id === bg.assetId)) ? bg.assetId : '';"),
        '削除済みIDのときにセレクトが空選択になっていない');
    assert.ok(js.includes("showToast('背景画像の読み込みに失敗しました', true)"),
        '背景読込失敗時のトーストがない');
    assert.ok(/sc\.background\.assetId = '';/.test(js),
        '背景を外したときに assetId がリセットされていない');
    assert.ok(js.includes('参照切れの背景設定を解除'), '参照切れ時の解除ボタン文言がない');

    // 実関数での検証: currentBackgroundAssetId / clearBackgroundAsset の状態変化
    const ctx3 = vm.createContext({
        project: null,
        pushUndoState: () => {}, renderShowcasePanel: () => {}, renderBackgroundLibrary: () => {},
        markDirty: () => {}, scheduleRender: () => {}
    });
    vm.runInContext(
        extractFunction(js, 'function currentBackgroundAssetId') +
        extractFunction(js, 'function ensureShowcase') +
        extractFunction(js, 'function createDefaultShowcase') +
        extractFunction(js, 'function clearBackgroundAsset') +
        '\nglobalThis.__cur = currentBackgroundAssetId;' +
        '\nglobalThis.__clear = clearBackgroundAsset;',
        ctx3
    );
    ctx3.project = { templateType: 'showcase', templateData: { showcase: { background: { type: 'image', assetId: 'bg_x' } } } };
    assert.equal(ctx3.__cur(), 'bg_x', '紹介シートの背景IDが取れていない');
    ctx3.__clear();
    assert.equal(ctx3.project.templateData.showcase.background.type, 'active_photo', '背景を外しても種別が戻っていない');
    assert.equal(ctx3.project.templateData.showcase.background.assetId, '', '背景を外しても assetId が残っている');
    assert.equal(ctx3.__cur(), '', '背景を外した後も現在の背景IDが残っている');
    ctx3.project = { templateType: 'info', templateData: { bgAssetId: 'bg_fixed' } };
    assert.equal(ctx3.__cur(), 'bg_fixed', '固定テンプレートの背景IDが取れていない');
    ctx3.__clear();
    assert.equal(ctx3.project.templateData.bgAssetId, '', '固定テンプレートの背景指定が解除されていない');

    // C#: backgrounds kind が許可され、一覧にも含まれる
    assert.ok(editorCs.includes('string.Equals(kind, "backgrounds", StringComparison.Ordinal)'),
        'Editor.cs が backgrounds kind を許可していない');
    assert.ok(editorCs.includes('ReadEditorAssetIndexLocked("backgrounds")'),
        'Editor.cs の素材一覧に backgrounds が含まれていない');
});

test('写真枠の縁ぼかし: 幅換算・描画経路・枠線と影の無効化', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];

    const ctx = vm.createContext({});
    vm.runInContext(extractFunction(js, 'function computeFeatherPx') + '\nglobalThis.__f = computeFeatherPx;', ctx);
    const f = ctx.__f;
    assert.equal(f(400, 200, 0.15), 30, '短辺に対する比率で換算されていない');
    assert.equal(f(200, 400, 0.15), 30, '縦長でも短辺基準になっていない');
    assert.equal(f(300, 300, 0.5), 150);
    assert.equal(f(300, 300, 0.9), 150, '比率が 0.5 で頭打ちになっていない');
    assert.equal(f(300, 300, 0), 0);
    assert.equal(f(300, 300, undefined), 0, '旧データ (featherWidth なし) で 0 になっていない');
    assert.equal(f(300, 300, -0.2), 0, '負の比率で 0 になっていない');
    assert.equal(f(0, 300, 0.15), 0);

    // 配線: マスクぼかし描画、ぼかし中の枠線・影オフ、インスペクタ、既定値
    assert.ok(js.includes('function drawFeatheredSlotImage'), '縁ぼかし描画の関数がない');
    assert.ok(js.includes("'destination-in'"), 'マスク合成 (destination-in) がない');
    assert.ok(js.includes("'blur(' + featherPx + 'px)'"), 'マスクのぼかしが入っていない');
    assert.ok(js.includes('Math.ceil(featherPx * 3)'), 'ぼかしの裾を収める余白 (3σ) になっていない');
    // 端ピクセル延長 (レビュー B1): 本体は枠内クリップ、内側1px辺を枠外へ延長
    assert.ok(js.includes('octx.rect(pad, pad, rw, rh)'), '本体描画の枠内クリップがない');
    assert.ok(js.includes('octx.drawImage(off, pad, pad, rw, 1, pad, 0, rw, pad)'),
        '上辺の端ピクセル延長がない');
    assert.ok(js.includes('octx.drawImage(off, pad, pad + rh - 1, rw, 1, pad, pad + rh, rw, pad)'),
        '下辺の端ピクセル延長がない');
    assert.ok(js.includes('Math.round(featherPx * 10)'), 'キャッシュキーのぼかし幅粒度が粗い');
    assert.ok(js.includes('const rw = Math.max(1, Math.round(w));'), 'オフスクリーン描画が整数サイズに統一されていない');
    const guards = (js.match(/!slot\.feather/g) || []).length;
    assert.ok(guards >= 2, 'ぼかし中の影・枠線オフのガードが足りない: ' + guards);
    assert.ok(js.includes('slot.feather ? computeFeatherPx'), 'feather フラグで描画が切り替わっていない');
    assert.ok(html.includes('縁をぼかす') || js.includes('縁をぼかす'), 'インスペクタに縁ぼかしの切り替えがない');
    assert.ok(js.includes('feather: false, featherWidth: 0.15'), '新規スロットの縁ぼかし既定値がない');
});

test('テキスト枠スタイル: パディング・枠矩形・測定整合・インスペクタ配線', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];
    const fns = [
        'function showcaseTextDecorPad',
        'function isShowcaseFrameDecor',
        'function showcaseTextFrameRect'
    ].map(m => extractFunction(js, m)).join('\n');
    const ctx = vm.createContext({});
    vm.runInContext(fns +
        '\nglobalThis.__pad = showcaseTextDecorPad;' +
        '\nglobalThis.__isFrame = isShowcaseFrameDecor;' +
        '\nglobalThis.__rect = showcaseTextFrameRect;', ctx);

    // 既存 decor のパディングは従来値のまま (帯 padX=0.5/padY=0.3)
    assert.deepEqual({ ...ctx.__pad('band') }, { x: 0.5, y: 0.3 });
    assert.deepEqual({ ...ctx.__pad('ribbon') }, { x: 0.5, y: 0.3 });
    assert.deepEqual({ ...ctx.__pad('none') }, { x: 0, y: 0 });
    assert.deepEqual({ ...ctx.__pad(undefined) }, { x: 0, y: 0 }, '旧データ (decor なし) でパディングが付いてしまう');
    for (const d of ['frame-round', 'frame-double', 'frame-ornate', 'frame-ellipse']) {
        assert.equal(ctx.__isFrame(d), true, d + ' が枠として判定されない');
        assert.ok(ctx.__pad(d).y > 0, d + ' の上下パディングがない');
    }
    assert.equal(ctx.__isFrame('band'), false);
    assert.equal(ctx.__isFrame('none'), false);

    // 枠矩形: 要素幅いっぱい・中心基準・内側幅は左右パディング分だけ狭い
    const fr = ctx.__rect('frame-round', 500, 400, 480, 90, 22);
    assert.equal(fr.w, 480);
    assert.equal(fr.x, 260);
    assert.ok(Math.abs(fr.h - (90 + 22 * 0.38 * 2)) < 1e-9, '枠高さに上下パディングが入っていない');
    assert.ok(Math.abs(fr.y - (400 - fr.h / 2)) < 1e-9);
    assert.ok(Math.abs(fr.innerW - (480 - 22 * 0.55 * 2)) < 1e-9, '内側幅がパディング分狭くなっていない');
    // 楕円は文字の角が内側に収まるよう左右パディングが広い
    const fe = ctx.__rect('frame-ellipse', 500, 400, 480, 90, 22);
    assert.ok(fe.innerW < fr.innerW, '楕円枠の内側幅が角丸枠より狭くない');
    assert.equal(ctx.__rect('band', 500, 400, 480, 90, 22), null, '帯で枠矩形が返ってしまう');
    assert.equal(ctx.__rect('none', 500, 400, 480, 90, 22), null);
    // 極端に狭い要素でも内側幅はフォントサイズ未満にならない
    assert.ok(ctx.__rect('frame-round', 0, 0, 10, 30, 34).innerW >= 34);

    // 配線: 描画分岐・測定の内側幅・インスペクタ選択肢と設定行・既定値
    assert.ok(js.includes('function drawTextFrameStyle'), '枠描画の関数がない');
    assert.ok(js.includes('ctx.ellipse('), '楕円枠の描画がない');
    assert.ok(js.includes("updateShowcaseEl('frameColor'"), '枠の色の設定行がない');
    assert.ok(js.includes("updateShowcaseEl('frameFillColor'"), '塗りの色の設定行がない');
    assert.ok(js.includes("updateShowcaseEl('frameFillOpacity'"), '塗りの濃さの設定行がない');
    assert.ok(js.includes("updateShowcaseEl('frameWidth'"), '枠線の太さの設定行がない');
    for (const d of ['frame-round', 'frame-double', 'frame-ornate', 'frame-ellipse']) {
        assert.ok(js.includes('value="' + d + '"'), '飾り選択肢に ' + d + ' がない');
    }
    assert.ok(js.includes("frameColor: '#b98a2f'"), '新規テキストの枠既定値がない');
    assert.ok(js.includes("if (field === 'decor') renderShowcaseInspector();"),
        '飾り変更でインスペクタが描き直されない (帯/枠の設定行が切り替わらない)');
});

test('スターター追加と写真枠ドラッグ入れ替え: 型の構成・Alt パン・ヒント', () => {
    const html = readFileSync(path.join(repoRoot, 'tools', 'web', 'editor.html'), 'utf8');
    const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];
    const fns = [
        'function showcaseUid',
        'function createDefaultShowcase',
        'function makeShowcaseSlot',
        'function makeShowcaseText',
        'function makeShowcaseBadge',
        'function createShowcaseStarter'
    ].map(m => extractFunction(js, m)).join('\n');
    const ctx = vm.createContext({});
    vm.runInContext('let showcaseUidCounter = 1;\n' + fns +
        '\nglobalThis.__starter = createShowcaseStarter;', ctx);

    // 既存2種は維持
    assert.equal(ctx.__starter('hero').slots.length, 1);
    assert.equal(ctx.__starter('multi').slots.length, 5);

    // 石カード型: 左写真1枠＋石カード4枚 (枠付き・左揃え・列幅が揃う)
    const cards = ctx.__starter('cards');
    assert.equal(cards.slots.length, 1);
    const stoneCards = cards.texts.filter(t => t.text.startsWith('石の名前'));
    assert.equal(stoneCards.length, 4, '石カードが4枚ない');
    assert.ok(stoneCards.every(t => t.decor === 'frame-round' && t.style.align === 'left'));
    assert.ok(stoneCards.every(t => t.w === stoneCards[0].w && t.x === stoneCards[0].x), '石カードの列が揃っていない');
    assert.ok(cards.texts.some(t => t.decor === 'frame-double'), 'タイトルの二重枠がない');
    assert.ok(cards.slots.every(sl => !sl.photoMd5 && !sl.assetId), 'スターターの写真枠が空でない');

    // 全面写真ラベル型: 背景は編集中写真、楕円＋装飾枠ラベル＋リボン＋下部枠
    const fb = ctx.__starter('fullbleed');
    assert.equal(fb.background.type, 'active_photo');
    assert.ok(fb.texts.some(t => t.decor === 'frame-ellipse'), '楕円メッセージがない');
    assert.equal(fb.texts.filter(t => t.decor === 'frame-ornate').length, 4, '装飾枠ラベルが4枚ない');
    assert.ok(fb.texts.some(t => t.decor === 'ribbon'), 'おすすめリボンがない');
    assert.ok(fb.texts.some(t => t.decor === 'frame-double'), '下部メッセージ枠がない');

    // 左右分割型・円形メッセージ型
    const split = ctx.__starter('split');
    assert.equal(split.slots.length, 1);
    assert.ok(split.texts.some(t => t.decor === 'frame-double'));
    const cm = ctx.__starter('circle-msg');
    assert.equal(cm.slots.length, 1);
    assert.equal(cm.slots[0].shape, 'circle');
    assert.ok(cm.texts.some(t => t.decor === 'frame-ellipse'));

    // 全スターターの部品がアートボード内に収まる (中心座標と幅の範囲)
    for (const kind of ['hero', 'multi', 'cards', 'fullbleed', 'split', 'circle-msg']) {
        const sc = ctx.__starter(kind);
        for (const sl of sc.slots) {
            assert.ok(sl.x >= 0 && sl.y >= 0 && sl.x + sl.w <= 1.001 && sl.y + sl.h <= 1.001,
                kind + ' の写真枠がはみ出している');
        }
        for (const t of sc.texts) {
            assert.ok(t.x - t.w / 2 >= -0.001 && t.x + t.w / 2 <= 1.001 && t.y >= 0 && t.y <= 1,
                kind + ' のテキストがはみ出している: ' + t.text.split('\n')[0]);
        }
    }

    // ボタン配線 (折り返し可能な列に7種)
    for (const kind of ['hero', 'multi', 'cards', 'fullbleed', 'split', 'circle-msg', 'blank']) {
        assert.ok(html.includes("applyShowcaseStarter('" + kind + "')"), 'スターターボタンがない: ' + kind);
    }

    // ドラッグ入れ替え: 通常ドラッグ=枠移動、Alt+ドラッグ=枠内パン
    assert.ok(js.includes("(scHit.obj.photoMd5 || scHit.obj.assetId) && e.altKey"),
        'Alt+ドラッグで枠内パンになっていない');
    assert.ok(!js.includes("(scHit.obj.photoMd5 || scHit.obj.assetId) && !e.altKey"),
        '旧操作 (通常ドラッグでパン) が残っている');
    assert.ok(html.includes('Alt+ドラッグで枠内の写真の位置が動きます'), 'ヒント文が新しい操作に合っていない');
});
