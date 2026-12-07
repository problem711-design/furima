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
