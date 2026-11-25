/**
 * Channel smoke (docs/platform-plan.md section 2): the CA, the TLS ladder and the proxy running under the
 * channel's own Electron runtime (ELECTRON_RUN_AS_NODE), i.e. Node 24 for Modern and Node 16.17.1 for Legacy.
 *   node test/channel-smoke/run.ts          (ROUTERPAGE_CHANNEL=modern|legacy, default modern)
 * The mock router runs here, on the system Node; child.ts is bundled with the channel's esbuild target.
 */
import { spawn } from 'node:child_process';
import { mkdirSync } from 'node:fs';
import path from 'node:path';
import { build } from 'esbuild';
import { startMockRouter } from '../mock-router/index.ts';
import { appDir, channelOf } from '../../scripts/lib/channels.cjs';
import { channelId, electronPath } from '../helpers/channel.ts';

const ch = channelOf(channelId);
const outDir = path.join(appDir, '.tmp', 'channel-smoke', channelId);
mkdirSync(outDir, { recursive: true });
const outfile = path.join(outDir, 'child.cjs');

await build({
  entryPoints: [path.join(appDir, 'test/channel-smoke/child.ts')],
  outfile,
  bundle: true,
  platform: 'node',
  format: 'cjs',
  target: ch.nodeTarget,
  logLevel: 'warning',
});

const mock = await startMockRouter();
let exitCode = 1;
try {
  // async spawn: the mock router lives in THIS process and must keep answering while the child runs
  const r = await new Promise<{ status: number | null; stdout: string; stderr: string }>((resolve) => {
    const child = spawn(electronPath(), [outfile, String(mock.tlsPort), String(mock.httpsPort)], {
      env: { ...process.env, ELECTRON_RUN_AS_NODE: '1' },
    });
    let stdout = '';
    let stderr = '';
    child.stdout.on('data', (d) => (stdout += d));
    child.stderr.on('data', (d) => (stderr += d));
    const timer = setTimeout(() => child.kill(), 120_000);
    child.on('close', (status) => {
      clearTimeout(timer);
      resolve({ status, stdout, stderr });
    });
  });
  const lines = r.stdout.split('\n').filter((l) => l.startsWith('{'));
  console.log(`[channel-smoke:${channelId}] electron ${ch.electron} ${ch.arch}`);
  let summary: { total: number; failed: number } | undefined;
  for (const l of lines) {
    const o = JSON.parse(l);
    if (o.summary) summary = o.summary;
    else console.log(`  ${o.ok ? 'PASS' : 'FAIL'}  ${o.name}${o.detail ? ` - ${o.detail.split('\n')[0]}` : ''}`);
  }
  if (!summary || summary.failed || r.status !== 0) {
    if (r.stderr) console.log(r.stderr.slice(0, 2000));
    for (const l of lines) {
      const o = JSON.parse(l);
      if (o.ok === false && o.detail) console.log(o.detail);
    }
    console.log(`[channel-smoke:${channelId}] FAILED (exit ${r.status}, summary ${JSON.stringify(summary)})`);
  } else {
    console.log(`[channel-smoke:${channelId}] PASS ${summary.total}/${summary.total}`);
    exitCode = 0;
  }
} finally {
  await mock.close();
}
process.exit(exitCode);
