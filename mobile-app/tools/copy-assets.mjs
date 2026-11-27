#!/usr/bin/env node
/**
 * Extracts shared desktop assets from `browser/` into `mobile-app/app/src/main/assets/`:
 *   - signin/models.json   deterministic sign-in model definitions with origin placeholders
 *   - signin/SOURCE.json   SHA-256 digests of every source file used and generated output
 *   - compat/ie-shims.js   IE compatibility shims wrapped identically to desktop
 *
 * Usage:
 *   node mobile-app/tools/copy-assets.mjs          # generate assets
 *   node mobile-app/tools/copy-assets.mjs --check  # verify no drift (exits non-zero on mismatch)
 */
import { createHash } from 'node:crypto';
import { existsSync, mkdirSync, mkdtempSync, readdirSync, readFileSync, realpathSync, rmSync, statSync, writeFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
export const DEFAULT_REPO_ROOT = path.resolve(__dirname, '..', '..');

export const ORIGIN_SENTINEL = '__RP_ORIGIN__';
export const ORIGIN_PLACEHOLDER = JSON.stringify(ORIGIN_SENTINEL);
export const DEFAULT_VERIFY_TIMEOUT_MS = 10_000;

export const REL_MODELS_DIR = 'browser/src/main/signin/models';
export const REL_MODELS_ENTRY = 'browser/src/main/signin/models/index.ts';
export const REL_SHIM_INJECTOR = 'browser/src/main/shim-injector.ts';
export const REL_ROUTER_SHIMS = 'browser/src/shims/router-shims.ts';

export const REL_OUT_MODELS = 'mobile-app/app/src/main/assets/signin/models.json';
export const REL_OUT_SOURCE = 'mobile-app/app/src/main/assets/signin/SOURCE.json';
export const REL_OUT_SHIMS = 'mobile-app/app/src/main/assets/compat/ie-shims.js';

const SHIM_CHROME_TARGET = 'chrome108';

/** Normalises CRLF/CR to LF for cross-OS determinism. */
export function normalizeLf(text) {
  return String(text).replace(/\r\n?/g, '\n');
}

/** SHA-256 hex digest of a UTF-8 string or Buffer. */
export function sha256(content) {
  return createHash('sha256').update(content).digest('hex');
}

/** SHA-256 of a UTF-8 source text file after LF normalisation (consistent across Windows/Unix checkouts). */
function hashSourceFile(absPath) {
  return sha256(normalizeLf(readFileSync(absPath, 'utf8')));
}

function toPosixRel(repoRoot, absPath) {
  return path.relative(repoRoot, absPath).split(path.sep).join('/');
}

/** If `repoRoot/.git` is a gitfile (worktree), returns the main repo root; otherwise undefined. */
function findMainWorktreeRoot(repoRoot) {
  const dotGit = path.join(repoRoot, '.git');
  try {
    if (!existsSync(dotGit) || !statSync(dotGit).isFile()) return undefined;
    const match = readFileSync(dotGit, 'utf8').match(/^gitdir:\s*(.+)$/m);
    if (!match) return undefined;
    const gitDir = path.resolve(repoRoot, match[1].trim());
    const commonDirFile = path.join(gitDir, 'commondir');
    const commonGitDir = existsSync(commonDirFile)
      ? path.resolve(gitDir, readFileSync(commonDirFile, 'utf8').trim())
      : path.resolve(gitDir, '..', '..');
    return path.dirname(commonGitDir);
  } catch {
    return undefined;
  }
}

/** Resolves esbuild from `browser/node_modules` (falling back to the main worktree when running inside a git worktree). */
export function resolveEsbuild(repoRoot = DEFAULT_REPO_ROOT) {
  const searchRoots = [repoRoot];
  const mainOfRoot = findMainWorktreeRoot(repoRoot);
  if (mainOfRoot) searchRoots.push(mainOfRoot);
  if (path.resolve(repoRoot) !== path.resolve(DEFAULT_REPO_ROOT)) {
    searchRoots.push(DEFAULT_REPO_ROOT);
    const mainOfDefault = findMainWorktreeRoot(DEFAULT_REPO_ROOT);
    if (mainOfDefault) searchRoots.push(mainOfDefault);
  }

  const seen = new Set();
  for (const root of searchRoots) {
    const resolvedRoot = path.resolve(root);
    if (seen.has(resolvedRoot)) continue;
    seen.add(resolvedRoot);
    const pkgPath = path.join(resolvedRoot, 'browser', 'package.json');
    if (!existsSync(pkgPath)) continue;
    try {
      const req = createRequire(pkgPath);
      return req('esbuild');
    } catch {
      // try next candidate
    }
  }
  throw new Error(
    `Could not load "esbuild" from ${path.join(repoRoot, 'browser', 'node_modules')}. Run "npm ci" in browser/ first.`,
  );
}

/** Ensures a template script contains the JSON-stringified origin placeholder. */
function requirePlaceholder(script, label) {
  if (!script.includes(ORIGIN_PLACEHOLDER)) {
    throw new Error(`Expected ${label} to contain origin placeholder ${ORIGIN_PLACEHOLDER}`);
  }
  return script;
}

/** Returns a deterministic sorted-key plain object. */
function sortedRecord(entries) {
  const out = {};
  for (const [k, v] of [...entries].sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0))) {
    out[k] = v;
  }
  return out;
}

/**
 * Generates all mobile assets in memory from `repoRoot/browser/` without writing to the repo.
 * Returns `{ files: Record<relPosixPath, string>, modelsData, sourceData }`.
 */
export async function generateAssets({ repoRoot = DEFAULT_REPO_ROOT, esbuild = resolveEsbuild(repoRoot) } = {}) {
  const absRepoRoot = path.resolve(repoRoot);
  const modelsDirAbs = path.join(absRepoRoot, REL_MODELS_DIR);
  const modelsEntryAbs = path.join(absRepoRoot, REL_MODELS_ENTRY);
  const shimInjectorAbs = path.join(absRepoRoot, REL_SHIM_INJECTOR);
  const routerShimsAbs = path.join(absRepoRoot, REL_ROUTER_SHIMS);

  for (const reqPath of [modelsEntryAbs, shimInjectorAbs, routerShimsAbs]) {
    if (!existsSync(reqPath)) {
      throw new Error(`Required source file not found: ${reqPath}`);
    }
  }

  const tmpDir = mkdtempSync(path.join(os.tmpdir(), 'routerpage-copy-assets-'));
  try {
    const modelsOutFile = path.join(tmpDir, 'signin-models.mjs');
    const injectorOutFile = path.join(tmpDir, 'shim-injector.mjs');

    const [modelsBuild, injectorBuild, shimsBuild] = await Promise.all([
      esbuild.build({
        absWorkingDir: absRepoRoot,
        entryPoints: [REL_MODELS_ENTRY],
        outfile: modelsOutFile,
        bundle: true,
        format: 'esm',
        platform: 'node',
        target: 'node20',
        metafile: true,
        logLevel: 'silent',
      }),
      esbuild.build({
        absWorkingDir: absRepoRoot,
        entryPoints: [REL_SHIM_INJECTOR],
        outfile: injectorOutFile,
        bundle: true,
        format: 'esm',
        platform: 'node',
        target: 'node20',
        metafile: true,
        logLevel: 'silent',
      }),
      esbuild.build({
        absWorkingDir: absRepoRoot,
        entryPoints: [REL_ROUTER_SHIMS],
        bundle: true,
        write: false,
        format: 'iife',
        platform: 'browser',
        target: SHIM_CHROME_TARGET,
        sourcemap: false,
        legalComments: 'none',
        metafile: true,
        logLevel: 'silent',
      }),
    ]);

    const modelsMod = await import(pathToFileURL(modelsOutFile).href);
    const injectorMod = await import(pathToFileURL(injectorOutFile).href);

    const registry = modelsMod.SIGN_IN_MODELS;
    if (!Array.isArray(registry) || registry.length === 0) {
      throw new Error(`Expected non-empty SIGN_IN_MODELS export from ${REL_MODELS_ENTRY}`);
    }
    if (typeof injectorMod.buildShimSource !== 'function') {
      throw new Error(`Expected buildShimSource function export from ${REL_SHIM_INJECTOR}`);
    }

    const models = registry.map((m) => {
      if (typeof m?.id !== 'string' || !m.id) throw new Error('Sign-in model missing string id');
      if (typeof m.probeScript !== 'function') throw new Error(`Model "${m.id}" missing probeScript function`);
      if (typeof m.submitFunction !== 'string') throw new Error(`Model "${m.id}" missing submitFunction string`);
      if (typeof m.loginFormShownScript !== 'string') throw new Error(`Model "${m.id}" missing loginFormShownScript string`);

      const probeScript = requirePlaceholder(normalizeLf(m.probeScript(ORIGIN_SENTINEL)), `${m.id}.probeScript`);
      const observeScript =
        typeof m.observeScript === 'function'
          ? requirePlaceholder(normalizeLf(m.observeScript(ORIGIN_SENTINEL)), `${m.id}.observeScript`)
          : null;
      const verifyStateScript =
        typeof m.verifyStateScript === 'function'
          ? requirePlaceholder(normalizeLf(m.verifyStateScript(ORIGIN_SENTINEL)), `${m.id}.verifyStateScript`)
          : null;

      return {
        id: m.id,
        generic: Boolean(m.generic),
        probeScript,
        observeScript,
        verifyStateScript,
        submitFunction: normalizeLf(m.submitFunction),
        loginFormShownScript: normalizeLf(m.loginFormShownScript),
        verifyTimeoutMs: typeof m.verifyTimeoutMs === 'number' ? m.verifyTimeoutMs : DEFAULT_VERIFY_TIMEOUT_MS,
      };
    });

    const modelsData = {
      $comment:
        'Generated by mobile-app/tools/copy-assets.mjs from browser/src/main/signin/models/*.ts. Do not edit. Replace every occurrence of originPlaceholder (which includes its surrounding JSON quotes) with the JSON-encoded real origin string.',
      originPlaceholder: ORIGIN_PLACEHOLDER,
      models,
    };
    const modelsJson = JSON.stringify(modelsData, null, 2) + '\n';

    const rawShimJs = normalizeLf(shimsBuild.outputFiles[0].text).trimEnd();
    const wrappedShim = normalizeLf(injectorMod.buildShimSource(rawShimJs, { probe: false })).trimEnd();
    const ieShimsJs =
      '// GENERATED by mobile-app/tools/copy-assets.mjs from browser/src/shims/router-shims.ts and browser/src/main/shim-injector.ts. Do not edit.\n' +
      wrappedShim +
      '\n';

    // Collect every source file used (all *.ts in models/ including type-only files, plus esbuild metafile inputs).
    const sourceRelPaths = new Set([REL_SHIM_INJECTOR, REL_ROUTER_SHIMS]);
    for (const entry of readdirSync(modelsDirAbs, { withFileTypes: true })) {
      if (entry.isFile() && entry.name.endsWith('.ts')) {
        sourceRelPaths.add(`${REL_MODELS_DIR}/${entry.name}`);
      }
    }
    for (const meta of [modelsBuild.metafile, injectorBuild.metafile, shimsBuild.metafile]) {
      for (const inputPath of Object.keys(meta?.inputs ?? {})) {
        const absInput = path.resolve(absRepoRoot, inputPath);
        if (existsSync(absInput)) {
          sourceRelPaths.add(toPosixRel(absRepoRoot, absInput));
        }
      }
    }

    const sources = sortedRecord(
      [...sourceRelPaths].map((rel) => [rel, hashSourceFile(path.join(absRepoRoot, rel))]),
    );
    const outputs = sortedRecord([
      [REL_OUT_SHIMS, sha256(ieShimsJs)],
      [REL_OUT_MODELS, sha256(modelsJson)],
    ]);

    const sourceData = {
      generator: 'mobile-app/tools/copy-assets.mjs',
      hashNormalization: 'lf',
      sources,
      outputs,
    };
    const sourceJson = JSON.stringify(sourceData, null, 2) + '\n';

    return {
      files: {
        [REL_OUT_MODELS]: modelsJson,
        [REL_OUT_SOURCE]: sourceJson,
        [REL_OUT_SHIMS]: ieShimsJs,
      },
      modelsData,
      sourceData,
    };
  } finally {
    rmSync(tmpDir, { recursive: true, force: true });
  }
}

/** Writes all generated asset files to disk under `outRoot` (defaults to `repoRoot`). */
export async function writeAssets({ repoRoot = DEFAULT_REPO_ROOT, outRoot = repoRoot, esbuild } = {}) {
  const generated = await generateAssets({ repoRoot, esbuild });
  for (const [relPath, content] of Object.entries(generated.files)) {
    const absOut = path.join(outRoot, relPath);
    mkdirSync(path.dirname(absOut), { recursive: true });
    writeFileSync(absOut, content, 'utf8');
  }
  return generated;
}

/**
 * Checks whether existing files under `outRoot` match a fresh generation from `repoRoot`,
 * including every source file SHA-256 recorded in SOURCE.json.
 * Returns `{ ok: boolean, problems: string[] }`.
 */
export async function checkAssets({ repoRoot = DEFAULT_REPO_ROOT, outRoot = repoRoot, esbuild } = {}) {
  const generated = await generateAssets({ repoRoot, esbuild });
  const problems = [];

  const sourceAbs = path.join(outRoot, REL_OUT_SOURCE);
  if (!existsSync(sourceAbs)) {
    problems.push(`Missing ${REL_OUT_SOURCE}`);
  } else {
    try {
      const existingSource = JSON.parse(readFileSync(sourceAbs, 'utf8'));
      const recordedSources = existingSource?.sources ?? {};
      const currentSources = generated.sourceData.sources;
      const allSourceKeys = new Set([...Object.keys(recordedSources), ...Object.keys(currentSources)]);
      for (const key of [...allSourceKeys].sort()) {
        if (!(key in currentSources)) {
          problems.push(`Source removed since generation: ${key}`);
        } else if (!(key in recordedSources)) {
          problems.push(`New source file not recorded in SOURCE.json: ${key}`);
        } else if (recordedSources[key] !== currentSources[key]) {
          problems.push(`Source changed since generation: ${key}`);
        }
      }
    } catch (err) {
      problems.push(`Invalid JSON in ${REL_OUT_SOURCE}: ${err.message}`);
    }
  }

  for (const [relPath, expected] of Object.entries(generated.files)) {
    const absOut = path.join(outRoot, relPath);
    if (!existsSync(absOut)) {
      if (relPath !== REL_OUT_SOURCE) problems.push(`Missing generated asset: ${relPath}`);
      continue;
    }
    const actual = normalizeLf(readFileSync(absOut, 'utf8'));
    if (actual !== expected) {
      problems.push(`Generated asset differs from fresh generation: ${relPath}`);
    }
  }

  return { ok: problems.length === 0, problems };
}

async function main(argv) {
  const check = argv.includes('--check');
  const unknown = argv.filter((a) => a !== '--check');
  if (unknown.length > 0) {
    console.error(`Unknown argument(s): ${unknown.join(', ')}\nUsage: node mobile-app/tools/copy-assets.mjs [--check]`);
    process.exit(2);
  }

  if (check) {
    const result = await checkAssets();
    if (!result.ok) {
      console.error('Asset drift detected:');
      for (const p of result.problems) console.error(`  - ${p}`);
      console.error('Run `node mobile-app/tools/copy-assets.mjs` to regenerate.');
      process.exit(1);
    }
    console.log('copy-assets: OK (sources and generated assets are up to date)');
    return;
  }

  const { modelsData, sourceData } = await writeAssets();
  console.log(
    `copy-assets: wrote ${modelsData.models.length} sign-in models (${modelsData.models.map((m) => m.id).join(', ')}), ie-shims.js, and SOURCE.json (${Object.keys(sourceData.sources).length} sources hashed)`,
  );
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
  main(process.argv.slice(2)).catch((err) => {
    console.error(`copy-assets failed: ${err.message}`);
    process.exit(1);
  });
}
