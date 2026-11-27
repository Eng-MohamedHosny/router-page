import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { fileURLToPath } from 'node:url';

import {
  checkTokensFile,
  DEFAULT_REPO_ROOT,
  formatComposeColor,
  generateTokensKotlin,
  PACKAGE_NAME,
  parseColorToArgbHex,
  REL_OUT_KOTLIN,
  REL_TOKENS_JSON,
  renderTokensFile,
  writeTokensFile,
} from '../tokens-to-kotlin.mjs';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const TOKENS_CLI = path.resolve(__dirname, '..', 'tokens-to-kotlin.mjs');

function makeTempDir(prefix) {
  return mkdtempSync(path.join(os.tmpdir(), prefix));
}

test('colour parsing handles #RRGGBB, #RRGGBBAA, and rgba(r,g,b,a) edge cases accurately', () => {
  // #RRGGBB
  assert.equal(parseColorToArgbHex('#EDF3F9'), '0xFFEDF3F9');
  assert.equal(parseColorToArgbHex('#000000'), '0xFF000000');
  assert.equal(parseColorToArgbHex('#ffffff'), '0xFFFFFFFF');
  assert.equal(formatComposeColor('  #0a7cc2  '), 'Color(0xFF0A7CC2)');

  // #RRGGBBAA -> ARGB (alpha moved to front)
  assert.equal(parseColorToArgbHex('#11223300'), '0x00112233');
  assert.equal(parseColorToArgbHex('#11223380'), '0x80112233');
  assert.equal(parseColorToArgbHex('#aabbccff'), '0xFFAABBCC');
  assert.equal(formatComposeColor('#0F1B2A1F'), 'Color(0x1F0F1B2A)');

  // rgba(r,g,b,a) rounding and syntax variations
  assert.equal(parseColorToArgbHex('rgba(10,124,194,.10)'), '0x1A0A7CC2'); // 25.5 -> 26 = 0x1A
  assert.equal(parseColorToArgbHex('rgba(255,255,255,.8)'), '0xCCFFFFFF'); // 204 = 0xCC
  assert.equal(parseColorToArgbHex('rgba(0,0,0,.5)'), '0x80000000'); // 127.5 -> 128 = 0x80
  assert.equal(parseColorToArgbHex('rgba(0, 0, 0, 0)'), '0x00000000');
  assert.equal(parseColorToArgbHex('rgba( 255 , 128 , 64 , 1 )'), '0xFFFF8040');
  assert.equal(parseColorToArgbHex('rgba(255,255,255,.02)'), '0x05FFFFFF'); // 5.1 -> 5 = 0x05
  assert.equal(parseColorToArgbHex('rgba(26,29,35,.98)'), '0xFA1A1D23'); // 249.9 -> 250 = 0xFA
  assert.equal(parseColorToArgbHex('rgba(255,255,255,0.002)'), '0x01FFFFFF'); // 0.51 -> 1 = 0x01
  assert.equal(parseColorToArgbHex('rgba(255,255,255,0.001)'), '0x00FFFFFF'); // 0.255 -> 0 = 0x00
  assert.equal(parseColorToArgbHex('RGBA(15, 27, 42, 1.0)'), '0xFF0F1B2A');
  assert.equal(parseColorToArgbHex('rgba(15, 27, 42, 0.)'), '0x000F1B2A');

  // Invalid inputs must fail loudly
  for (const bad of [
    '#FFF',
    '#12345',
    '#GGGGGG',
    'rgb(10,20,30)',
    'rgba(256,0,0,1)',
    'rgba(-1,0,0,1)',
    'rgba(0,0,0,1.1)',
    'rgba(0,0,0,-0.1)',
    'red',
    '',
  ]) {
    assert.throws(() => parseColorToArgbHex(bad), `Expected "${bad}" to be rejected`);
  }
});

test('emits RpPalette, per-theme objects, RpThemes, and non-colour constants when present', () => {
  const sample = {
    $comment: 'test fixture',
    themes: {
      sky: {
        light: { bg: '#EDF3F9', soft: 'rgba(10,124,194,.10)', accentAlpha: '#0A7CC280' },
        dark: { bg: '#0F1115', soft: 'rgba(92,198,255,.12)', accentAlpha: '#5CC6FF40' },
      },
      'deep-ocean': {
        light: { bg: '#FFFFFF', soft: 'rgba(0,0,0,.5)', accentAlpha: '#000000FF' },
        dark: { bg: '#000000', soft: 'rgba(255,255,255,0)', accentAlpha: '#FFFFFF00' },
      },
    },
    radii: { card: 16, pill: '999dp', halfStep: '8.5dp' },
    sizes: { toolbarHeight: '56dp', iconSm: 18 },
    fonts: { sans: 'Plus Jakarta Sans', bodySp: '14sp', lineHeight: 1.5 },
  };

  const kt = generateTokensKotlin(sample, { sourceSha256: 'deadbeef' });
  assert.match(kt, /Do not edit by hand/);
  assert.match(kt, /Source SHA-256: deadbeef/);
  assert.match(kt, new RegExp(`package ${PACKAGE_NAME.replace(/\./g, '\\.')}`));
  assert.match(kt, /import androidx\.compose\.ui\.graphics\.Color/);
  assert.match(kt, /data class RpPalette\(/);
  assert.match(kt, /object SkyTheme : RpTheme \{/);
  assert.match(kt, /object DeepOceanTheme : RpTheme \{/);
  assert.match(kt, /soft = Color\(0x1A0A7CC2\)/);
  assert.match(kt, /accentAlpha = Color\(0x800A7CC2\)/);
  assert.match(kt, /object RpRadii \{[\s\S]*const val CARD: Int = 16[\s\S]*const val PILL: Int = 999[\s\S]*const val HALF_STEP: Float = 8\.5f/);
  assert.match(kt, /object RpSizes \{[\s\S]*const val TOOLBAR_HEIGHT: Int = 56[\s\S]*const val ICON_SM: Int = 18/);
  assert.match(kt, /object RpFonts \{[\s\S]*const val SANS: String = "Plus Jakarta Sans"[\s\S]*const val BODY_SP: Int = 14[\s\S]*const val LINE_HEIGHT: Float = 1\.5f/);
});

test('real tokens.json generation is deterministic with LF line endings and trailing newline', () => {
  const first = renderTokensFile();
  const second = renderTokensFile();

  assert.equal(first.kotlin, second.kotlin);
  assert.equal(first.kotlin.includes('\r'), false);
  assert.equal(first.kotlin.endsWith('\n'), true);
  assert.equal(first.themeCount, 3);
  assert.match(first.kotlin, /object SkyTheme : RpTheme/);
  assert.match(first.kotlin, /object MidnightTheme : RpTheme/);
  assert.match(first.kotlin, /object VioletTheme : RpTheme/);
});

test('--check detects modified Tokens.kt and modified tokens.json', () => {
  const tmpRoot = makeTempDir('rp-tokens-check-');
  try {
    const tokensPath = path.join(tmpRoot, 'tokens.json');
    const outPath = path.join(tmpRoot, 'Tokens.kt');
    const originalTokens = readFileSync(path.join(DEFAULT_REPO_ROOT, REL_TOKENS_JSON), 'utf8');
    writeFileSync(tokensPath, originalTokens, 'utf8');

    writeTokensFile({ tokensPath, outPath });
    assert.equal(checkTokensFile({ tokensPath, outPath }).ok, true);

    // 1. Modify generated Tokens.kt -> check must fail.
    const originalKt = readFileSync(outPath, 'utf8');
    writeFileSync(outPath, originalKt + '// hand edit\n', 'utf8');
    const tamperedKt = checkTokensFile({ tokensPath, outPath });
    assert.equal(tamperedKt.ok, false);
    assert.ok(tamperedKt.problems.some((p) => p.includes(REL_OUT_KOTLIN)));

    // Restore Tokens.kt.
    writeFileSync(outPath, originalKt, 'utf8');
    assert.equal(checkTokensFile({ tokensPath, outPath }).ok, true);

    // 2. Modify tokens.json -> check must fail.
    writeFileSync(tokensPath, originalTokens.replace('#EDF3F9', '#EDF3FA'), 'utf8');
    const driftedSource = checkTokensFile({ tokensPath, outPath });
    assert.equal(driftedSource.ok, false);
  } finally {
    rmSync(tmpRoot, { recursive: true, force: true });
  }
});

test('CLI --check passes on the committed Tokens.kt', () => {
  const out = execFileSync(process.execPath, [TOKENS_CLI, '--check'], {
    cwd: DEFAULT_REPO_ROOT,
    encoding: 'utf8',
  });
  assert.match(out, /tokens-to-kotlin: OK/);
});
