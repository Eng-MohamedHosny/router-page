// Runs test/ci-guard/sandbox-probe under a given Electron and returns its JSON result.
// CommonJS for the same reason as channels.cjs.
'use strict';
const { spawnSync } = require('node:child_process');
const { mkdtempSync, readFileSync, rmSync } = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { appDir, electronBinary } = require('./channels.cjs');

function runSandboxProbe(channelId, exe = electronBinary(channelId)) {
  if (!exe) return { ok: false, error: `electron binary not installed (run: node scripts/channel.mjs install ${channelId})` };
  const dir = mkdtempSync(path.join(os.tmpdir(), 'rp-gate-'));
  const out = path.join(dir, 'result.json');
  try {
    spawnSync(exe, [path.join(appDir, 'test', 'ci-guard', 'sandbox-probe')], {
      env: { ...process.env, PROBE_OUT: out, ELECTRON_ENABLE_LOGGING: '0' },
      timeout: 40000,
      stdio: 'ignore',
    });
    try {
      return JSON.parse(readFileSync(out, 'utf8'));
    } catch {
      return { ok: false, error: 'the probe produced no result (Electron failed to start or crashed)' };
    }
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
}

module.exports = { runSandboxProbe };
