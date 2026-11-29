#!/usr/bin/env node
// One CLI for everything channel-specific.   node scripts/channel.mjs <command> <modern|legacy> [-- extra args]
//
//   install   make sure the channel's Electron runtime is present (npm ci for legacy + explicit binary download)
//   build     typecheck + bundle to dist/<channel>/
//   start     build + run the app
//   unit      vitest on the system Node (ci-guard probes this channel's Electron)
//   smoke     CA + TLS ladder + proxy under this channel's Electron runtime (ELECTRON_RUN_AS_NODE)
//   gate      sandbox gate: a sandboxed window must start and its renderer must not crash
//   e2e       Playwright _electron against the mock router
//   shots     screenshots of the real app into docs/ui-build/screens/app
//   hg531     opt-in real-device smoke test (read-only)
//   test      typecheck + unit + smoke + gate + e2e
//   dist      build + gate + electron-builder (portable zip + NSIS installer) + size report
import { spawnSync } from 'node:child_process';
import { existsSync, mkdirSync, readdirSync, writeFileSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { appDir, channelOf, electronBinary, electronPackageDir, installedElectronVersion } from './lib/channels.cjs';

const [command, channelId, ...rest] = process.argv.slice(2);
const extra = rest[0] === '--' ? rest.slice(1) : rest;
if (!command || !channelId) {
  console.error('usage: node scripts/channel.mjs <command> <modern|legacy> [-- extra args]');
  process.exit(2);
}
const channel = channelOf(channelId);

/** Runs a command, inheriting stdio; returns its exit code. */
function run(cmd, args, env = {}, cwd = appDir) {
  const r = spawnSync(cmd, args, {
    cwd,
    stdio: 'inherit',
    shell: false,
    env: { ...process.env, ROUTERPAGE_CHANNEL: channelId, ...env },
  });
  if (r.error) throw r.error;
  return r.status ?? 1;
}
function must(code, what) {
  if (code !== 0) {
    console.error(`\n[channel:${channelId}] ${what} FAILED (exit ${code})`);
    process.exit(code);
  }
}
const node = (script, args = [], env = {}) => run(process.execPath, [script, ...args], env);
const npmCli = () => path.join(path.dirname(process.execPath), 'node_modules', 'npm', 'bin', 'npm-cli.js');
const bin = (pkg, rel) => path.join(appDir, 'node_modules', pkg, rel);

/**
 * npm 11 blocks dependency install scripts and Electron >= 42 has no postinstall at all, so the
 * runtime binary is fetched explicitly (and for the right arch: `npm_config_arch` / ELECTRON_INSTALL_ARCH).
 */
function ensureElectron() {
  const pkgDir = electronPackageDir(channelId);
  if (!existsSync(path.join(pkgDir, 'package.json'))) {
    if (channelId === 'modern') must(1, 'electron package missing: run `npm ci` in browser/ first');
    console.log(`[channel:${channelId}] installing the ${channel.electron} (${channel.arch}) package`);
    const lock = existsSync(path.join(appDir, channel.electronPackageDir, 'package-lock.json'));
    must(
      node(npmCli(), [lock ? 'ci' : 'install', '--prefix', channel.electronPackageDir, '--no-audit', '--no-fund'], {
        npm_config_arch: channel.arch,
        npm_config_platform: 'win32',
      }),
      'npm install of the channel electron package',
    );
  }
  if (electronBinary(channelId) && installedElectronVersion(channelId) === channel.electron) return;
  console.log(`[channel:${channelId}] downloading Electron ${channel.electron} ${channel.arch} ...`);
  must(
    node(path.join(pkgDir, 'install.js'), [], {
      npm_config_arch: channel.arch,
      npm_config_platform: 'win32',
      ELECTRON_INSTALL_ARCH: channel.arch,
      ELECTRON_INSTALL_PLATFORM: 'win32',
    }),
    'electron binary download',
  );
  if (!electronBinary(channelId)) extractCachedZip(pkgDir);
  if (!electronBinary(channelId)) must(1, 'electron binary still missing after download');
}

/**
 * electron@22's installer (extract-zip 2) silently stops after the first directory on Node >= 24,
 * leaving a half-extracted dist/. install.js has already downloaded the zip into the Electron cache,
 * so extract that with the OS's bsdtar and write path.txt ourselves.
 */
function extractCachedZip(pkgDir) {
  const cache = process.env.electron_config_cache || path.join(process.env.LOCALAPPDATA || path.join(os.homedir(), 'AppData', 'Local'), 'electron', 'Cache');
  const name = `electron-v${channel.electron}-win32-${channel.arch}.zip`;
  const zip = existsSync(cache)
    ? readdirSync(cache, { withFileTypes: true }).filter((d) => d.isDirectory()).map((d) => path.join(cache, d.name, name)).find((p) => existsSync(p))
    : undefined;
  if (!zip) return;
  console.log(`[channel:${channelId}] install.js left a partial dist/; extracting ${zip} with tar`);
  const dist = path.join(pkgDir, 'dist');
  mkdirSync(dist, { recursive: true });
  // Windows' own bsdtar (a GNU tar earlier on PATH, e.g. Git Bash, mistakes `C:` for a host name)
  const tar = process.platform === 'win32' ? path.join(process.env.SystemRoot || 'C:\\Windows', 'System32', 'tar.exe') : 'tar';
  must(run(tar, ['-xf', zip, '-C', dist]), 'tar extraction of the cached Electron zip');
  writeFileSync(path.join(pkgDir, 'path.txt'), 'electron.exe');
}

const typecheck = () => must(node(bin('typescript', 'bin/tsc'), ['--noEmit']), 'typecheck');
const build = (skipTypecheck = false, env = {}) => {
  if (!skipTypecheck) typecheck();
  must(node('esbuild.mjs', [channelId], env), 'esbuild');
};
/** Release builds point the updater at the public releases repo; dev/test builds keep it off (no network). */
const RELEASE_UPDATE_REPO = 'Eng-MohamedHosny/router-page-releases';
const vitest = (args) => node(bin('vitest', 'vitest.mjs'), ['run', ...args]);
const playwright = (args) => node(bin('@playwright/test', 'cli.js'), ['test', ...args]);

switch (command) {
  case 'install':
    ensureElectron();
    console.log(`[channel:${channelId}] ready: ${electronBinary(channelId)}`);
    break;
  case 'build':
    build(extra.includes('--no-typecheck'));
    break;
  case 'start':
    ensureElectron();
    build(true);
    must(run(electronBinary(channelId), [path.join('dist', channelId), ...extra]), 'app');
    break;
  case 'unit':
    ensureElectron();
    must(vitest(extra), 'unit tests');
    break;
  case 'smoke':
    ensureElectron();
    must(node('test/channel-smoke/run.ts', extra), 'channel smoke');
    break;
  case 'gate':
    ensureElectron();
    must(node('scripts/sandbox-gate.mjs', [channelId]), 'sandbox gate');
    break;
  case 'e2e':
    ensureElectron();
    build(true);
    must(playwright(extra), 'e2e');
    break;
  case 'shots':
    ensureElectron();
    build(true);
    must(playwright(['--config', 'playwright.shots.config.ts', ...extra]), 'screenshots');
    break;
  case 'hg531':
    ensureElectron();
    build(true);
    must(playwright(['--config', 'playwright.hg531.config.ts', ...extra]), 'hg531 smoke');
    break;
  case 'test':
    ensureElectron();
    build();
    must(vitest([]), 'unit tests');
    must(node('test/channel-smoke/run.ts'), 'channel smoke');
    must(node('scripts/sandbox-gate.mjs', [channelId]), 'sandbox gate');
    must(playwright([]), 'e2e');
    break;
  case 'dist':
    ensureElectron();
    build(false, { UPDATE_REPO: process.env.UPDATE_REPO ?? RELEASE_UPDATE_REPO });
    must(node('scripts/sandbox-gate.mjs', [channelId]), 'sandbox gate');
    must(
      node(bin('electron-builder', 'cli.js'), ['--config', 'electron-builder.config.cjs', '--win', 'zip', 'nsis', `--${channel.arch}`], {
        ROUTERPAGE_DIST_CHANNEL: channelId,
        CSC_IDENTITY_AUTO_DISCOVERY: 'false',
      }),
      'electron-builder',
    );
    must(node('scripts/size-report.mjs', [channelId]), 'size report');
    break;
  default:
    console.error(`unknown command "${command}"`);
    process.exit(2);
}
