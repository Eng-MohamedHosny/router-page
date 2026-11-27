import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { cpSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { fileURLToPath, pathToFileURL } from 'node:url';
import vm from 'node:vm';

import {
  checkAssets,
  DEFAULT_REPO_ROOT,
  generateAssets,
  ORIGIN_PLACEHOLDER,
  REL_MODELS_ENTRY,
  REL_OUT_MODELS,
  REL_OUT_SHIMS,
  REL_OUT_SOURCE,
  REL_ROUTER_SHIMS,
  resolveEsbuild,
  writeAssets,
} from '../copy-assets.mjs';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const COPY_ASSETS_CLI = path.resolve(__dirname, '..', 'copy-assets.mjs');

function makeTempDir(prefix) {
  return mkdtempSync(path.join(os.tmpdir(), prefix));
}

function copyBrowserSourcesTo(destRoot) {
  cpSync(
    path.join(DEFAULT_REPO_ROOT, 'browser', 'src', 'main', 'signin', 'models'),
    path.join(destRoot, 'browser', 'src', 'main', 'signin', 'models'),
    { recursive: true },
  );
  cpSync(
    path.join(DEFAULT_REPO_ROOT, 'browser', 'src', 'main', 'shim-injector.ts'),
    path.join(destRoot, 'browser', 'src', 'main', 'shim-injector.ts'),
  );
  cpSync(
    path.join(DEFAULT_REPO_ROOT, 'browser', 'src', 'shims', 'router-shims.ts'),
    path.join(destRoot, 'browser', 'src', 'shims', 'router-shims.ts'),
  );
}

test('generates models.json in registry order with generic last and valid origin placeholders', async () => {
  const { modelsData } = await generateAssets();
  assert.equal(modelsData.originPlaceholder, ORIGIN_PLACEHOLDER);
  assert.equal(modelsData.originPlaceholder, '"__RP_ORIGIN__"');
  assert.deepEqual(
    modelsData.models.map((m) => m.id),
    ['huawei-hg531', 'zyxel-spa', 'generic-form'],
  );
  assert.equal(modelsData.models[0].generic, false);
  assert.equal(modelsData.models[1].generic, false);
  assert.equal(modelsData.models[2].generic, true);
  assert.equal(modelsData.models[0].verifyTimeoutMs, 10_000);
  assert.equal(modelsData.models[1].verifyTimeoutMs, 20_000);
  assert.equal(modelsData.models[2].verifyTimeoutMs, 20_000);
});

test('origin placeholder substitution round-trips identically to calling the TS functions directly', async () => {
  const { modelsData } = await generateAssets();
  const esbuild = resolveEsbuild(DEFAULT_REPO_ROOT);
  const tmpDir = makeTempDir('rp-roundtrip-');
  try {
    const outFile = path.join(tmpDir, 'models.mjs');
    await esbuild.build({
      absWorkingDir: DEFAULT_REPO_ROOT,
      entryPoints: [REL_MODELS_ENTRY],
      outfile: outFile,
      bundle: true,
      format: 'esm',
      platform: 'node',
      target: 'node20',
      logLevel: 'silent',
    });
    const { SIGN_IN_MODELS } = await import(pathToFileURL(outFile).href);

    const testOrigins = [
      'http://192.168.1.1',
      'https://192.168.1.250',
      'http://192.168.1.1:8080',
      'https://router.local:8443',
    ];

    for (let i = 0; i < SIGN_IN_MODELS.length; i++) {
      const tsModel = SIGN_IN_MODELS[i];
      const jsonModel = modelsData.models[i];
      assert.equal(jsonModel.id, tsModel.id);

      for (const origin of testOrigins) {
        const encoded = JSON.stringify(origin);
        const substitutedProbe = jsonModel.probeScript.replaceAll(modelsData.originPlaceholder, encoded);
        assert.equal(substitutedProbe, tsModel.probeScript(origin).replace(/\r\n?/g, '\n'));

        if (tsModel.observeScript) {
          assert.ok(jsonModel.observeScript);
          const substitutedObserve = jsonModel.observeScript.replaceAll(modelsData.originPlaceholder, encoded);
          assert.equal(substitutedObserve, tsModel.observeScript(origin).replace(/\r\n?/g, '\n'));
        } else {
          assert.equal(jsonModel.observeScript, null);
        }

        if (tsModel.verifyStateScript) {
          assert.ok(jsonModel.verifyStateScript);
          const substitutedVerify = jsonModel.verifyStateScript.replaceAll(modelsData.originPlaceholder, encoded);
          assert.equal(substitutedVerify, tsModel.verifyStateScript(origin).replace(/\r\n?/g, '\n'));
        } else {
          assert.equal(jsonModel.verifyStateScript, null);
        }
      }
    }
  } finally {
    rmSync(tmpDir, { recursive: true, force: true });
  }
});

test('all generated JS scripts and submitFunctions parse cleanly without executing', async () => {
  const { files, modelsData } = await generateAssets();
  const realOriginEncoded = JSON.stringify('https://192.168.1.250');

  for (const model of modelsData.models) {
    const probe = model.probeScript.replaceAll(modelsData.originPlaceholder, realOriginEncoded);
    assert.doesNotThrow(() => new vm.Script(probe), `${model.id}.probeScript vm.Script`);
    assert.doesNotThrow(() => new Function(`return (${probe});`), `${model.id}.probeScript new Function`);

    if (model.observeScript) {
      const observe = model.observeScript.replaceAll(modelsData.originPlaceholder, realOriginEncoded);
      assert.doesNotThrow(() => new vm.Script(observe), `${model.id}.observeScript vm.Script`);
      assert.doesNotThrow(() => new Function(`return (${observe});`), `${model.id}.observeScript new Function`);
    }

    if (model.verifyStateScript) {
      const verify = model.verifyStateScript.replaceAll(modelsData.originPlaceholder, realOriginEncoded);
      assert.doesNotThrow(() => new vm.Script(verify), `${model.id}.verifyStateScript vm.Script`);
      assert.doesNotThrow(() => new Function(`return (${verify});`), `${model.id}.verifyStateScript new Function`);
    }

    assert.doesNotThrow(
      () => new vm.Script(`(${model.submitFunction})`),
      `${model.id}.submitFunction vm.Script`,
    );
    assert.doesNotThrow(
      () => new Function(`return (${model.submitFunction});`),
      `${model.id}.submitFunction new Function`,
    );

    assert.doesNotThrow(
      () => new vm.Script(model.loginFormShownScript),
      `${model.id}.loginFormShownScript vm.Script`,
    );
  }

  const ieShims = files[REL_OUT_SHIMS];
  assert.doesNotThrow(() => new vm.Script(ieShims), 'ie-shims.js vm.Script');
  assert.doesNotThrow(() => new Function(ieShims), 'ie-shims.js new Function');

  // Execute ie-shims.js inside an isolated sandbox and verify IE-shim invariants:
  // never make document.all truthy, never define ActiveXObject, and probe is disabled by default.
  const sandbox = {
    window: { addEventListener() {} },
    document: { all: undefined, documentElement: { setAttribute() {} } },
  };
  sandbox.globalThis = sandbox;
  vm.runInNewContext(ieShims, sandbox);
  assert.equal(Boolean(sandbox.document.all), false);
  assert.equal('ActiveXObject' in sandbox, false);
  assert.equal('ActiveXObject' in sandbox.window, false);
  assert.equal(sandbox.window.__rpShimProbe, undefined);
});

test('generation is byte-identical across repeated runs with LF endings and trailing newline', async () => {
  const first = await generateAssets();
  const second = await generateAssets();

  assert.deepEqual(Object.keys(first.files), Object.keys(second.files));
  for (const [relPath, content] of Object.entries(first.files)) {
    assert.equal(content, second.files[relPath], `${relPath} must be byte-identical`);
    assert.equal(content.includes('\r'), false, `${relPath} must use LF line endings`);
    assert.equal(content.endsWith('\n'), true, `${relPath} must end with a trailing newline`);
  }
});

test('--check detects modified generated output and modified source files', async () => {
  const tmpRoot = makeTempDir('rp-check-');
  try {
    copyBrowserSourcesTo(tmpRoot);
    await writeAssets({ repoRoot: tmpRoot, outRoot: tmpRoot });

    const clean = await checkAssets({ repoRoot: tmpRoot, outRoot: tmpRoot });
    assert.equal(clean.ok, true, `Expected clean check, got: ${clean.problems.join('; ')}`);

    // 1. Modify a generated output file -> check must fail.
    const modelsOutAbs = path.join(tmpRoot, REL_OUT_MODELS);
    const originalModels = readFileSync(modelsOutAbs, 'utf8');
    writeFileSync(modelsOutAbs, originalModels + '// tampered\n', 'utf8');
    const tamperedOut = await checkAssets({ repoRoot: tmpRoot, outRoot: tmpRoot });
    assert.equal(tamperedOut.ok, false);
    assert.ok(tamperedOut.problems.some((p) => p.includes(REL_OUT_MODELS)));

    // Restore output (including CRLF checkout tolerance for Windows core.autocrlf=true).
    writeFileSync(modelsOutAbs, originalModels.replace(/\n/g, '\r\n'), 'utf8');
    assert.equal((await checkAssets({ repoRoot: tmpRoot, outRoot: tmpRoot })).ok, true);
    writeFileSync(modelsOutAbs, originalModels, 'utf8');

    // 2. Modify a source file -> check must fail and name the changed source.
    const shimSrcAbs = path.join(tmpRoot, REL_ROUTER_SHIMS);
    writeFileSync(shimSrcAbs, readFileSync(shimSrcAbs, 'utf8') + '\n// source drift\n', 'utf8');
    const driftedSource = await checkAssets({ repoRoot: tmpRoot, outRoot: tmpRoot });
    assert.equal(driftedSource.ok, false);
    assert.ok(driftedSource.problems.some((p) => p.includes(REL_ROUTER_SHIMS)));

    // 3. Modify SOURCE.json directly -> check must fail.
    const sourceOutAbs = path.join(tmpRoot, REL_OUT_SOURCE);
    writeFileSync(sourceOutAbs, '{}\n', 'utf8');
    const brokenSource = await checkAssets({ repoRoot: tmpRoot, outRoot: tmpRoot });
    assert.equal(brokenSource.ok, false);
  } finally {
    rmSync(tmpRoot, { recursive: true, force: true });
  }
});

test('CLI --check passes on the committed repository outputs', () => {
  const out = execFileSync(process.execPath, [COPY_ASSETS_CLI, '--check'], {
    cwd: DEFAULT_REPO_ROOT,
    encoding: 'utf8',
  });
  assert.match(out, /copy-assets: OK/);
});
