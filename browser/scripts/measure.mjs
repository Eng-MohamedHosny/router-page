#!/usr/bin/env node
// RAM measurement: node scripts/measure.mjs <modern|legacy> [--packaged] [--runs=3] [--url=http://192.168.1.250/]
// Launches the app on the router's login page (read-only: it only LOADS the page) and reads the self-test log's
// app.getAppMetrics() line (summed working set + private bytes of every process) taken 12 s after start.
// Three configurations per channel: normal (low-resource off, GPU on), low-resource (GPU off, the default on
// legacy), low-resource with GPU forced on (the A/B for the Win7 box).
import { spawn, spawnSync } from 'node:child_process';
import { existsSync, mkdtempSync, readFileSync, rmSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { appDir, channelOf, distDir, electronBinary, releaseDir } from './lib/channels.cjs';

const args = process.argv.slice(2);
const id = args.find((a) => !a.startsWith('--'));
const ch = channelOf(id);
const packaged = args.includes('--packaged');
const runs = Number(args.find((a) => a.startsWith('--runs='))?.slice(7) ?? 3);
const url = args.find((a) => a.startsWith('--url='))?.slice(6) ?? 'http://192.168.1.250/';

const exe = packaged
  ? path.join(releaseDir(id), id === 'legacy' ? 'win-ia32-unpacked' : 'win-unpacked', 'RouterPage.exe')
  : electronBinary(id);
// --extra="--flag --flag2": extra Chromium switches for experiments (e.g. --in-process-gpu)
const extra = (args.find((a) => a.startsWith('--extra='))?.slice(8) ?? '').split(' ').filter(Boolean);
const only = args.find((a) => a.startsWith('--only='))?.slice(7);
const appArgs = packaged ? [...extra, url] : [distDir(id), ...extra, url];
if (!existsSync(exe)) throw new Error(`missing ${exe}`);

const configs = [
  { name: 'normal (low-resource off, GPU on)', env: { ROUTERPAGE_LOW_RESOURCE: '0', ROUTERPAGE_HWACCEL: '1' } },
  { name: 'low-resource (GPU off)', env: { ROUTERPAGE_LOW_RESOURCE: '1', ROUTERPAGE_HWACCEL: 'auto' } },
  { name: 'low-resource + GPU on', env: { ROUTERPAGE_LOW_RESOURCE: '1', ROUTERPAGE_HWACCEL: '1' } },
];

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const median = (a) => [...a].sort((x, y) => x - y)[Math.floor(a.length / 2)];

async function once(env) {
  const dir = mkdtempSync(path.join(os.tmpdir(), 'rp-measure-'));
  const log = path.join(dir, 'selftest.log');
  const child = spawn(exe, appArgs, {
    env: { ...process.env, ROUTERPAGE_USER_DATA: dir, ROUTERPAGE_SELFTEST_LOG: log, ROUTERPAGE_SELFTEST_DELAY_MS: '12000', ...env },
    stdio: 'ignore',
  });
  let text = '';
  for (let i = 0; i < 80; i++) {
    await sleep(500);
    try {
      text = readFileSync(log, 'utf8');
    } catch {
      continue;
    }
    if (/memory: \d+ processes/.test(text) && /^\s+Tab /m.test(text)) break;
  }
  spawnSync('taskkill', ['/PID', String(child.pid), '/T', '/F'], { stdio: 'ignore' });
  await sleep(800);
  rmSync(dir, { recursive: true, force: true });
  const m = /memory: (\d+) processes, working set ([\d.]+) MB, private ([\d.]+) MB/.exec(text);
  if (!m) throw new Error(`no memory line:\n${text}`);
  const hs = /router-handshake: (.*)/.exec(text)?.[1] ?? 'NO ROUTER HANDSHAKE (page not loaded?)';
  const rows = text.split('\n').filter((l) => /^\s{4}\S/.test(l)).map((l) => l.trim());
  return { processes: Number(m[1]), ws: Number(m[2]), priv: Number(m[3]), handshake: hs, rows };
}

console.log(`channel=${id} electron=${ch.electron} arch=${ch.arch} ${packaged ? 'packaged' : 'dev bundle'} url=${url} runs=${runs} extra=[${extra.join(' ')}] host=${os.type()} ${os.release()} ${Math.round(os.totalmem() / 1048576)} MB RAM`);
for (const c of configs.filter((c) => !only || c.name.startsWith(only))) {
  const res = [];
  for (let i = 0; i < runs; i++) res.push(await once(c.env));
  const last = res.at(-1);
  console.log(`\n[${c.name}]`);
  console.log(`  working set MB per run: ${res.map((r) => r.ws).join(', ')}  -> median ${median(res.map((r) => r.ws))}`);
  console.log(`  private MB per run:     ${res.map((r) => r.priv).join(', ')}  -> median ${median(res.map((r) => r.priv))}`);
  console.log(`  processes: ${last.processes}; handshake: ${last.handshake}`);
  for (const r of last.rows) console.log(`    ${r}`);
}
void appDir;
