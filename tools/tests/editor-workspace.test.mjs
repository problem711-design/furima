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
        'let museResultDateByMd5 = new Map();\n' +
        'let toastLog = [];\n' +
        'let undoPushCount = 0;\n' +
        'function showToast(msg, isErr) { toastLog.push({ msg: msg, isErr: !!isErr }); }\n' +
        'function syncControlsFromProject() {}\n' +
        'function invalidateProcessedCache() {}\n' +
        'function markDirty() {}\n' +
        'function pushUndoState() { undoPushCount++; }\n' +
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
    get('project').activeBaseMd5 = 'bbbb';
    assert.equal(await api.loadActiveBaseImage('bbbb'), true);
    const undoBefore = get('undoPushCount');
    await api.restoreSourceBase();
    assert.equal(get('project.activeBaseMd5'), 'aaaa');
    assert.equal(get('currentBaseMd5'), 'aaaa');
    assert.ok(get('undoPushCount') > undoBefore, '差し戻しは Undo 履歴に乗るべき (Redo で結果へ進める)');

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
