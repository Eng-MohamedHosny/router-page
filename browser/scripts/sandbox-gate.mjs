#!/usr/bin/env node
// Sandbox gate: node scripts/sandbox-gate.mjs <modern|legacy>
// Launches the channel's Electron with a sandboxed window (test/ci-guard/sandbox-probe) and fails
// (exit 1) if the renderer crashes, is not sandboxed, or nothing answers within 40 s. Run by
// `npm run dist:*` and by CI before any release. Never passes --no-sandbox.
import { channelOf } from './lib/channels.cjs';
import { runSandboxProbe } from './lib/sandbox-probe.cjs';

const id = process.argv[2];
channelOf(id);
const r = runSandboxProbe(id);
console.log(`[sandbox-gate:${id}] ${r.ok ? 'PASS' : 'FAIL'} ${JSON.stringify(r)}`);
process.exit(r.ok ? 0 : 1);
