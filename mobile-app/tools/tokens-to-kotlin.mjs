#!/usr/bin/env node
/**
 * Generates Jetpack Compose colour and design tokens in Kotlin from `docs/design-handoff/tokens.json`.
 *
 * Output:
 *   mobile-app/app/src/main/java/io/github/engmohamedhosny/routerpage/ui/theme/Tokens.kt
 *
 * Usage:
 *   node mobile-app/tools/tokens-to-kotlin.mjs          # generate Tokens.kt
 *   node mobile-app/tools/tokens-to-kotlin.mjs --check  # verify no drift (exits non-zero on mismatch)
 */
import { createHash } from 'node:crypto';
import { existsSync, mkdirSync, readFileSync, realpathSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
export const DEFAULT_REPO_ROOT = path.resolve(__dirname, '..', '..');

export const PACKAGE_NAME = 'io.github.engmohamedhosny.routerpage.ui.theme';
export const REL_TOKENS_JSON = 'docs/design-handoff/tokens.json';
export const REL_OUT_KOTLIN =
  'mobile-app/app/src/main/java/io/github/engmohamedhosny/routerpage/ui/theme/Tokens.kt';

const HEX6_RE = /^#([0-9a-fA-F]{2})([0-9a-fA-F]{2})([0-9a-fA-F]{2})$/;
const HEX8_RE = /^#([0-9a-fA-F]{2})([0-9a-fA-F]{2})([0-9a-fA-F]{2})([0-9a-fA-F]{2})$/;
const RGBA_RE =
  /^rgba\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+(?:\.\d*)?|\.\d+)\s*\)$/i;
const UNIT_NUMBER_RE = /^\s*(-?\d+(?:\.\d+)?)\s*(?:dp|px|sp)\s*$/i;

function normalizeLf(text) {
  return String(text).replace(/\r\n?/g, '\n');
}

function sha256(text) {
  return createHash('sha256').update(text).digest('hex');
}

function toHexByte(n) {
  return n.toString(16).toUpperCase().padStart(2, '0');
}

/**
 * Parses a CSS colour string (`#RRGGBB`, `#RRGGBBAA`, or `rgba(r,g,b,a)`) into a
 * Compose ARGB literal string `0xAARRGGBB` (uppercase 8 hex digits).
 * Alpha in `rgba(...)` rounds to the nearest integer in 0..255.
 */
export function parseColorToArgbHex(raw) {
  if (typeof raw !== 'string') {
    throw new Error(`Expected colour string, got ${typeof raw}`);
  }
  const value = raw.trim();

  const m6 = value.match(HEX6_RE);
  if (m6) {
    return `0xFF${m6[1].toUpperCase()}${m6[2].toUpperCase()}${m6[3].toUpperCase()}`;
  }

  const m8 = value.match(HEX8_RE);
  if (m8) {
    // CSS #RRGGBBAA -> Compose 0xAARRGGBB
    return `0x${m8[4].toUpperCase()}${m8[1].toUpperCase()}${m8[2].toUpperCase()}${m8[3].toUpperCase()}`;
  }

  const mRgba = value.match(RGBA_RE);
  if (mRgba) {
    const r = Number(mRgba[1]);
    const g = Number(mRgba[2]);
    const b = Number(mRgba[3]);
    const a = Number(mRgba[4]);
    if (!Number.isInteger(r) || r < 0 || r > 255) throw new Error(`Invalid red channel in "${raw}"`);
    if (!Number.isInteger(g) || g < 0 || g > 255) throw new Error(`Invalid green channel in "${raw}"`);
    if (!Number.isInteger(b) || b < 0 || b > 255) throw new Error(`Invalid blue channel in "${raw}"`);
    if (!Number.isFinite(a) || a < 0 || a > 1) throw new Error(`Invalid alpha channel in "${raw}"`);
    // Avoid binary floating-point drift at exact .5 boundaries before rounding to 0..255.
    const alphaByte = Math.round(Number((a * 255).toPrecision(12)));
    return `0x${toHexByte(alphaByte)}${toHexByte(r)}${toHexByte(g)}${toHexByte(b)}`;
  }

  throw new Error(`Unsupported colour format "${raw}" (expected #RRGGBB, #RRGGBBAA, or rgba(r,g,b,a))`);
}

/** Formats a parsed colour as a Compose `Color(0xAARRGGBB)` expression. */
export function formatComposeColor(raw) {
  return `Color(${parseColorToArgbHex(raw)})`;
}

function splitWords(name) {
  return String(name)
    .replace(/([a-z0-9])([A-Z])/g, '$1_$2')
    .replace(/([A-Z]+)([A-Z][a-z])/g, '$1_$2')
    .split(/[^a-zA-Z0-9]+/)
    .filter(Boolean);
}

export function toPascalCase(name) {
  const words = splitWords(name);
  if (words.length === 0) throw new Error(`Cannot derive Kotlin identifier from "${name}"`);
  return words.map((w) => w[0].toUpperCase() + w.slice(1).toLowerCase()).join('');
}

export function toCamelCase(name) {
  const words = splitWords(name);
  if (words.length === 0) throw new Error(`Cannot derive Kotlin identifier from "${name}"`);
  return words
    .map((w, i) => (i === 0 ? w[0].toLowerCase() + w.slice(1) : w[0].toUpperCase() + w.slice(1)))
    .join('');
}

export function toUpperSnakeCase(name) {
  const words = splitWords(name);
  if (words.length === 0) throw new Error(`Cannot derive Kotlin constant name from "${name}"`);
  return words.map((w) => w.toUpperCase()).join('_');
}

function escapeKotlinString(value) {
  return String(value)
    .replace(/\\/g, '\\\\')
    .replace(/"/g, '\\"')
    .replace(/\$/g, '\\$')
    .replace(/\n/g, '\\n')
    .replace(/\r/g, '\\r')
    .replace(/\t/g, '\\t');
}

function formatKotlinFloat(num) {
  const str = String(num);
  return str.includes('.') ? `${str}f` : `${str}.0f`;
}

function emitNonColorConst(key, value, indent) {
  const constName = toUpperSnakeCase(key);
  if (typeof value === 'number') {
    if (!Number.isFinite(value)) throw new Error(`Non-finite numeric token "${key}"`);
    return Number.isInteger(value)
      ? `${indent}const val ${constName}: Int = ${value}`
      : `${indent}const val ${constName}: Float = ${formatKotlinFloat(value)}`;
  }
  if (typeof value === 'boolean') {
    return `${indent}const val ${constName}: Boolean = ${value}`;
  }
  if (typeof value === 'string') {
    const unitMatch = value.match(UNIT_NUMBER_RE);
    if (unitMatch) {
      const numStr = unitMatch[1];
      const num = Number(numStr);
      if (!Number.isFinite(num)) throw new Error(`Invalid numeric unit token "${key}": "${value}"`);
      return !numStr.includes('.') && Number.isInteger(num)
        ? `${indent}const val ${constName}: Int = ${num}`
        : `${indent}const val ${constName}: Float = ${formatKotlinFloat(num)}`;
    }
    return `${indent}const val ${constName}: String = "${escapeKotlinString(value)}"`;
  }
  throw new Error(`Unsupported token value for "${key}": ${JSON.stringify(value)}`);
}

function emitNonColorObject(objectName, obj, indent = '') {
  const lines = [`${indent}object ${objectName} {`];
  for (const [k, v] of Object.entries(obj)) {
    if (k.startsWith('$')) continue;
    if (v !== null && typeof v === 'object' && !Array.isArray(v)) {
      lines.push(...emitNonColorObject(toPascalCase(k), v, `${indent}    `));
    } else {
      lines.push(emitNonColorConst(k, v, `${indent}    `));
    }
  }
  lines.push(`${indent}}`);
  return lines;
}

/**
 * Generates the complete `Tokens.kt` source from parsed `tokens.json` data.
 * Pass `sourceSha256` to include the source digest in the generated header.
 */
export function generateTokensKotlin(tokensData, { sourceSha256 } = {}) {
  if (!tokensData || typeof tokensData !== 'object' || !tokensData.themes || typeof tokensData.themes !== 'object') {
    throw new Error('tokens.json must contain a top-level "themes" object');
  }

  const themeEntries = Object.entries(tokensData.themes).filter(([k]) => !k.startsWith('$'));
  if (themeEntries.length === 0) {
    throw new Error('tokens.json "themes" object must define at least one theme');
  }

  // Validate all themes expose `light` and `dark` with identical token key sets.
  let canonicalKeys = null;
  const parsedThemes = themeEntries.map(([themeId, modes]) => {
    if (!modes || typeof modes !== 'object' || !modes.light || !modes.dark) {
      throw new Error(`Theme "${themeId}" must define both "light" and "dark" palettes`);
    }
    const result = {
      id: themeId,
      objectName: `${toPascalCase(themeId)}Theme`,
      light: [],
      dark: [],
    };
    for (const mode of ['light', 'dark']) {
      const palette = modes[mode];
      const entries = Object.entries(palette).filter(([k]) => !k.startsWith('$'));
      const keys = entries.map(([k]) => k);
      if (canonicalKeys === null) {
        canonicalKeys = keys;
      } else {
        const expectedSet = new Set(canonicalKeys);
        const actualSet = new Set(keys);
        const missing = canonicalKeys.filter((k) => !actualSet.has(k));
        const extra = keys.filter((k) => !expectedSet.has(k));
        if (missing.length || extra.length) {
          throw new Error(
            `Theme "${themeId}.${mode}" key mismatch (missing: [${missing.join(', ')}], extra: [${extra.join(', ')}])`,
          );
        }
      }
      result[mode] = canonicalKeys.map((k) => ({
        propName: toCamelCase(k),
        colorExpr: formatComposeColor(palette[k]),
      }));
    }
    return result;
  });

  const propNames = canonicalKeys.map((k) => toCamelCase(k));

  const lines = [
    '// GENERATED by mobile-app/tools/tokens-to-kotlin.mjs from docs/design-handoff/tokens.json.',
    '// Do not edit by hand; rerun `node mobile-app/tools/tokens-to-kotlin.mjs` instead.',
  ];
  if (sourceSha256) {
    lines.push(`// Source SHA-256: ${sourceSha256}`);
  }
  lines.push(
    '',
    `package ${PACKAGE_NAME}`,
    '',
    'import androidx.compose.ui.graphics.Color',
    '',
    'data class RpPalette(',
    ...propNames.map((name) => `    val ${name}: Color,`),
    ')',
    '',
    'interface RpTheme {',
    '    val id: String',
    '    val light: RpPalette',
    '    val dark: RpPalette',
    '}',
  );

  for (const theme of parsedThemes) {
    lines.push(
      '',
      `object ${theme.objectName} : RpTheme {`,
      `    override val id: String = "${escapeKotlinString(theme.id)}"`,
      '',
      '    override val light: RpPalette = RpPalette(',
      ...theme.light.map((e) => `        ${e.propName} = ${e.colorExpr},`),
      '    )',
      '',
      '    override val dark: RpPalette = RpPalette(',
      ...theme.dark.map((e) => `        ${e.propName} = ${e.colorExpr},`),
      '    )',
      '}',
    );
  }

  lines.push(
    '',
    'object RpThemes {',
    `    val default: RpTheme = ${parsedThemes[0].objectName}`,
    '    val all: List<RpTheme> = listOf(',
    ...parsedThemes.map((t) => `        ${t.objectName},`),
    '    )',
    '',
    '    fun byId(id: String): RpTheme = all.firstOrNull { it.id == id } ?: default',
    '}',
  );

  // Emit any non-colour top-level token groups (e.g. radii, sizes, fonts) present in tokens.json.
  const extraSections = Object.entries(tokensData).filter(([k]) => k !== 'themes' && !k.startsWith('$'));
  for (const [sectionKey, sectionVal] of extraSections) {
    if (sectionVal !== null && typeof sectionVal === 'object' && !Array.isArray(sectionVal)) {
      const nonMetaKeys = Object.keys(sectionVal).filter((k) => !k.startsWith('$'));
      if (nonMetaKeys.length === 0) continue;
      lines.push('', ...emitNonColorObject(`Rp${toPascalCase(sectionKey)}`, sectionVal));
    } else if (sectionVal !== undefined && sectionVal !== null) {
      lines.push('', emitNonColorConst(sectionKey, sectionVal, ''));
    }
  }

  return lines.join('\n') + '\n';
}

/** Reads `tokens.json` from `repoRoot` and renders `Tokens.kt` in memory. */
export function renderTokensFile({ repoRoot = DEFAULT_REPO_ROOT, tokensPath } = {}) {
  const absTokens = tokensPath ? path.resolve(tokensPath) : path.join(repoRoot, REL_TOKENS_JSON);
  if (!existsSync(absTokens)) {
    throw new Error(`Tokens source not found: ${absTokens}`);
  }
  const rawText = normalizeLf(readFileSync(absTokens, 'utf8'));
  const sourceSha256 = sha256(rawText);
  const parsed = JSON.parse(rawText);
  const kotlin = generateTokensKotlin(parsed, { sourceSha256 });
  return { kotlin, sourceSha256, themeCount: Object.keys(parsed.themes).filter((k) => !k.startsWith('$')).length };
}

/** Generates and writes `Tokens.kt`. */
export function writeTokensFile({ repoRoot = DEFAULT_REPO_ROOT, outRoot = repoRoot, tokensPath, outPath } = {}) {
  const rendered = renderTokensFile({ repoRoot, tokensPath });
  const absOut = outPath ? path.resolve(outPath) : path.join(outRoot, REL_OUT_KOTLIN);
  mkdirSync(path.dirname(absOut), { recursive: true });
  writeFileSync(absOut, rendered.kotlin, 'utf8');
  return rendered;
}

/** Checks that `Tokens.kt` on disk matches a fresh generation from `tokens.json`. */
export function checkTokensFile({ repoRoot = DEFAULT_REPO_ROOT, outRoot = repoRoot, tokensPath, outPath } = {}) {
  const rendered = renderTokensFile({ repoRoot, tokensPath });
  const absOut = outPath ? path.resolve(outPath) : path.join(outRoot, REL_OUT_KOTLIN);
  const problems = [];
  if (!existsSync(absOut)) {
    problems.push(`Missing generated Kotlin tokens file: ${REL_OUT_KOTLIN}`);
  } else {
    const actual = normalizeLf(readFileSync(absOut, 'utf8'));
    if (actual !== rendered.kotlin) {
      problems.push(`Generated tokens file differs from fresh generation: ${REL_OUT_KOTLIN}`);
    }
  }
  return { ok: problems.length === 0, problems };
}

function main(argv) {
  const check = argv.includes('--check');
  const unknown = argv.filter((a) => a !== '--check');
  if (unknown.length > 0) {
    console.error(`Unknown argument(s): ${unknown.join(', ')}\nUsage: node mobile-app/tools/tokens-to-kotlin.mjs [--check]`);
    process.exit(2);
  }

  if (check) {
    const result = checkTokensFile();
    if (!result.ok) {
      console.error('Token drift detected:');
      for (const p of result.problems) console.error(`  - ${p}`);
      console.error('Run `node mobile-app/tools/tokens-to-kotlin.mjs` to regenerate.');
      process.exit(1);
    }
    console.log('tokens-to-kotlin: OK (Tokens.kt is up to date)');
    return;
  }

  const { themeCount } = writeTokensFile();
  console.log(`tokens-to-kotlin: wrote ${REL_OUT_KOTLIN} (${themeCount} themes x 2 modes)`);
}

function isExecutedDirectly() {
  if (!process.argv[1]) return false;
  try {
    const a = realpathSync(process.argv[1]);
    const b = realpathSync(__filename);
    return process.platform === 'win32' ? a.toLowerCase() === b.toLowerCase() : a === b;
  } catch {
    return path.resolve(process.argv[1]) === path.resolve(__filename);
  }
}

if (isExecutedDirectly()) {
  try {
    main(process.argv.slice(2));
  } catch (err) {
    console.error(`tokens-to-kotlin failed: ${err.message}`);
    process.exit(1);
  }
}
